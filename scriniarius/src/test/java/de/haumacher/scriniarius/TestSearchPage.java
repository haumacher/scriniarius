/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * What the page "Search" shows: the documents of one area by their content, the best first.
 */
public class TestSearchPage extends BasicTestCase {

	/** The hits the page asks for: one more than it shows. */
	private static final int LIMIT = 201;

	private Person _user;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("search-page-test-user");
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
	}

	/** A word that is in the full text only finds the document, and none of another area. */
	public void testFullTextOfTheArea() {
		TLObject other = FilingFixture.area("Other");
		documents(_area, "Rent", 1, "The walrus pays the rent.");
		documents(_area, "Heating", 1, "The bill for heating.");
		documents(other, "Elsewhere", 1, "The walrus lives elsewhere.");
		FilingFixture.dossiers(List.of("Walrus"));
		FilingFixture.awaitIndex();

		assertEquals(List.of("Rent 0"), search(_area, "walrus"));
		assertEquals(List.of("Elsewhere 0"), search(other, "walrus"));
	}

	/**
	 * The area and the rights of the user narrow the search before the hits are counted: better hits
	 * elsewhere, more than the page asks for, do not push out those of the area.
	 */
	public void testBetterHitsElsewhere() {
		TLObject open = FilingFixture.area("Open");
		TLObject closed = FilingFixture.area("Closed", FilingFixture.account("search-page-test-member"));
		documents(open, "Walrus", LIMIT + 20, "walrus walrus walrus");
		documents(closed, "Walrus", LIMIT + 20, "walrus walrus walrus");
		documents(_area, "Rent", 3, "A long text about the rent of a house, the garden and the shed, in which a walrus occurs.");
		FilingFixture.awaitIndex();

		assertEquals("Without the area, they would push them out.", 0L,
			((List<?>) FilingFixture.eval(_user, "searchIndex('walrus', limit: 201).map(d -> label($d))")).stream()
				.filter(name -> ((String) name).startsWith("Rent")).count());
		assertEquals(3, search(_area, "walrus").size());
		assertEquals("There are more.", LIMIT, search(open, "walrus").size());
		assertEquals("The user has no access.", List.of(), search(closed, "walrus"));
	}

	/** The best hit comes first, whatever the order in which the documents were added. */
	public void testBestFirst() {
		documents(_area, "Weak", 1, "A long text about the rent of a house, the garden and the shed, in which a walrus occurs.");
		documents(_area, "Walrus", 1, "walrus walrus");
		documents(_area, "Middle", 1, "walrus");
		FilingFixture.awaitIndex();

		assertEquals(List.of("Walrus 0", "Middle 0", "Weak 0"), search(_area, "walrus"));
	}

	/** Without a text, nothing is found, and neither without an area. */
	public void testNothingToSearchFor() {
		documents(_area, "Rent", 1, "text");
		FilingFixture.awaitIndex();

		assertEquals(List.of(), search(_area, null));
		assertEquals(List.of(), search(_area, "  "));
		assertEquals(List.of(), search(null, "text"));
	}

	/** A document that has left the area is no hit there, even before the index has noticed. */
	public void testMovedDocument() {
		TLObject other = FilingFixture.area("Other");
		documents(_area, "Rent", 1, "walrus");
		FilingFixture.awaitIndex();
		assertEquals(1, search(_area, "walrus").size());

		FilingFixture.change(_user, "area -> all(`scriniarius:Document`).foreach(d -> scriniariusMove($d, $area))", other);
		assertEquals(List.of(), search(_area, "walrus"));
		FilingFixture.awaitIndex();
		assertEquals(List.of(), search(_area, "walrus"));
		assertEquals(List.of("Rent 0"), search(other, "walrus"));
	}

	/** The page searches while the user types: an unfinished text or one with special characters is no error. */
	public void testUnfinishedText() {
		documents(_area, "Rent", 1, "The walrus pays the rent of 12.50 to C++ & Sons (Ltd.), see INV-2026/11.");
		FilingFixture.awaitIndex();

		for (String text : List.of("\"", "\"walrus", "\"walrus pays\"", "(walrus", "walrus)", "walrus AND", "NOT", "*", "?", "wal*", "~",
			"walrus~", "[walrus", "{", "fullText:", "area:walrus", "\\", "walrus\\", "/", "INV-2026/11", "C++ & Sons", "+", "-", "!", "^",
			"walrus^", "'", "%", "$area", "`", "x".repeat(200), "walrus ".repeat(50))) {
			List<?> hits = search(_area, text);
			assertTrue(text, hits.size() <= 1);
		}
		for (String text : List.of("\"walrus", "(walrus", "walrus)", "[walrus", "\"walrus pays\"", "INV-2026/11")) {
			assertEquals(text, List.of("Rent 0"), search(_area, text));
		}
		assertEquals("A phrase is found as such.", List.of(), search(_area, "\"pays walrus\""));
	}

	private List<?> search(TLObject area, String text) {
		return new ArrayList<>((List<?>) FilingFixture.eval(_user,
			"area -> text -> limit -> scriniariusSearch($area, $text, $limit).map(d -> $d.get(`scriniarius:Document#name`))",
			area, text, LIMIT));
	}

	private static void documents(TLObject area, String title, int number, String text) {
		FilingFixture.change(FilingFixture.root(), """
			area -> title -> number -> text -> count(0, $number).foreach(n -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, $title + " " + $n)
			  ..set(`scriniarius:Document#fullText`, $text))""", area, title, number, text);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestSearchPage.class);
	}

}
