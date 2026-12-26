/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * What {@code scriniariusFile} does with a document it takes for a duplicate of an earlier one, and with
 * the decision of a person that it is none.
 */
public class TestDuplicates extends BasicTestCase {

	private static final String BILL = "INV-4711";

	private Person _user;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("duplicate-test-user");
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
		FilingFixture.dossiers(List.of("Home"));
		FilingFixture.mark("Home", "Customer 5550123", null);
	}

	/** A duplicate is described, but stays in the inbox, and no dossier is created for it. */
	public void testDuplicateWaitsInTheInbox() {
		TLObject original = filed("Bill");
		TLObject second = filed("Bill once more");

		assertEquals("duplicate", state(second));
		assertEquals(original, get(second, "duplicateOf"));
		assertEquals(List.of(), dossiers(second));
		assertEquals(List.of("Home"), eval("all(`scriniarius:Dossier`).map(d -> label($d))"));
		assertEquals(List.of("Bill once more"), eval("area -> scriniariusInbox($area).map(d -> label($d))", _area));

		assertEquals("Bill once more", get(second, "name"));
		assertEquals("Power Ltd.", eval("d -> label($d.get(`scriniarius:Document#correspondent`))", second));
		assertEquals(List.of("energy"), eval("d -> $d.get(`scriniarius:Document#tags`).map(t -> label($t))", second));
		assertEquals("The bill for power.", get(second, "summary"));
		assertEquals("The one of the original.", 1.0, eval("all(`scriniarius:Correspondent`).size()"));

		assertEquals("The original is filed.", "filed", state(original));
		assertEquals(List.of("Home"), dossiers(original));
	}

	/** The number of the bill does not count, the date and the amount do. */
	public void testSameDateAndAmount() {
		TLObject original = document();
		file(original, reading("Receipt", null));
		TLObject second = document();
		file(second, reading("Receipt", BILL));
		assertEquals("duplicate", state(second));
		assertEquals(original, get(second, "duplicateOf"));

		for (Map.Entry<String, Object> difference : Map.<String, Object> of("amount", 1.5, "documentDate", "2026-11-28").entrySet()) {
			TLObject other = document();
			Map<String, Object> reading = reading("Receipt", null);
			reading.put(difference.getKey(), difference.getValue());
			file(other, reading);
			assertEquals(difference.toString(), "filed", state(other));
		}
	}

	/** The decision of a person that a document is no duplicate holds for every later filing. */
	public void testNotADuplicate() {
		TLObject original = filed("Bill");
		TLObject second = filed("Another bill");
		assertEquals("duplicate", state(second));

		notDuplicate(second);
		assertEquals("The decision files it, without a reading.", "filed", state(second));
		assertNull(get(second, "duplicateOf"));
		assertEquals(List.of("Home"), dossiers(second));

		for (int n = 0; n < 2; n++) {
			file(second, reading("Another bill", BILL));
			assertEquals("filed", state(second));
			assertNull(get(second, "duplicateOf"));
			assertEquals(List.of("Home"), dossiers(second));
		}

		// Neither does the decision turn the comparison around, nor does it hold for a third document.
		file(original, reading("Bill", BILL));
		assertEquals("filed", state(original));
		assertNull(get(original, "duplicateOf"));
		assertEquals(List.of("Home"), dossiers(original));
		assertEquals(original, get(filed("Third bill"), "duplicateOf"));
	}

	/** Filing the earlier document again does not make it a duplicate of the later one. */
	public void testEarlierDocumentIsNoDuplicate() {
		TLObject original = filed("Bill");
		TLObject second = filed("Bill once more");

		file(original, reading("Bill", BILL));

		assertEquals("filed", state(original));
		assertNull(get(original, "duplicateOf"));
		assertEquals("duplicate", state(second));
	}

	/** What a person put into a dossier stays there, also as a duplicate, and is filed. */
	public void testDuplicateInADossierOfAPerson() {
		TLObject original = filed("Bill");
		FilingFixture.dossiers(List.of("By hand"));
		TLObject second = document();
		putInto(second, "By hand");

		file(second, reading("Bill once more", BILL));

		assertEquals("filed", state(second));
		assertEquals(original, get(second, "duplicateOf"));
		assertEquals(List.of("By hand"), dossiers(second));

		TLObject third = filed("Bill, third time");
		assertEquals("duplicate", state(third));
		putInto(third, "By hand");
		file(third, reading("Bill, third time", BILL));
		assertEquals("filed", state(third));
		assertEquals(List.of("By hand"), dossiers(third));
	}

	/**
	 * The dossiers of an earlier filing are replaced by every filing. So a duplicate that a former version
	 * filed goes to the inbox if it is filed again, and not before.
	 */
	public void testDuplicateOfAFormerVersion() {
		TLObject original = filed("Bill");
		TLObject second = document();
		Map<String, Object> other = reading("Bill once more", BILL);
		other.put("amount", null);
		file(second, other);
		change("d -> original -> $d.set(`scriniarius:Document#duplicateOf`, $original)", second, original);
		assertEquals(List.of("Home"), dossiers(second));

		file(second, reading("Bill once more", BILL));

		assertEquals("duplicate", state(second));
		assertEquals(List.of(), dossiers(second));
	}

	/** A reading that fails marks a possible duplicate as failed as any other document. */
	public void testFailedReading() {
		filed("Bill");
		TLObject second = filed("Bill once more");
		Map<String, Object> failure = Map.of("error", "No answer");

		file(second, failure);
		assertEquals("failed", state(second));
		assertEquals(List.of(), dossiers(second));

		change("d -> $d.set(`scriniarius:Document#notDuplicate`, true)", second);
		file(second, failure);
		assertEquals("failed", state(second));
		file(second, reading("Another bill", BILL));
		assertEquals("The decision outlives the failure.", "filed", state(second));
	}

	/** Without its original, a possible duplicate still waits for a decision, and is filed as any other. */
	public void testOriginalIsDeleted() {
		TLObject original = filed("Bill");
		TLObject second = filed("Bill once more");

		change("d -> $d.delete()", original);
		assertEquals("duplicate", state(second));
		assertNull(get(second, "duplicateOf"));

		file(second, reading("Bill once more", BILL));
		assertEquals("filed", state(second));
		assertEquals(List.of("Home"), dossiers(second));
	}

	/** The original belongs to the former area and is compared anew in the other one; the decision goes along. */
	public void testMoveToAnotherArea() {
		TLObject other = FilingFixture.area("Other");
		FilingFixture.dossiers(other, List.of("There"));
		FilingFixture.mark(other, "There", "5550123", null);
		TLObject there = document(other);
		file(there, reading("Bill there", BILL));
		filed("Bill");
		TLObject undecided = filed("Undecided");
		TLObject decided = filed("Decided");
		notDuplicate(decided);

		for (TLObject document : List.of(undecided, decided)) {
			change("d -> area -> scriniariusMove($d, $area)", document, other);
			assertEquals("pending", state(document));
			assertNull(get(document, "duplicateOf"));
			file(document, reading("Moved", BILL));
		}

		assertEquals("duplicate", state(undecided));
		assertEquals(there, get(undecided, "duplicateOf"));
		assertEquals("filed", state(decided));
		assertEquals(List.of("There"), dossiers(decided));
	}

	/** Who has no access to the area decides nothing about its documents. */
	public void testDecisionInAForeignArea() {
		filed("Bill");
		TLObject second = filed("Bill once more");
		Person member = FilingFixture.account("duplicate-test-member");
		FilingFixture.change(FilingFixture.root(), "area -> member -> $area.set(`scriniarius:Area#members`, [$member])", _area, member);
		try {
			notDuplicate(second);
			fail("Not refused.");
		} catch (RuntimeException ex) {
			// Expected.
		}
		assertEquals("duplicate", FilingFixture.eval(member,
			"d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", second));
	}

	private TLObject filed(String title) {
		TLObject document = document();
		file(document, reading(title, BILL));
		return document;
	}

	private TLObject document() {
		return document(_area);
	}

	private TLObject document(TLObject area) {
		TLObject result = (TLObject) change("""
			area -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, "Scan")
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)""", area);
		FilingFixture.pause();
		return result;
	}

	private static Map<String, Object> reading(String title, String number) {
		Map<String, Object> result = new HashMap<>(Map.of("title", title, "kind", "invoice", "documentDate", "2026-11-27",
			"amount", 84.5, "correspondent", "Power Ltd.", "tags", List.of("energy"), "persons", List.of(),
			"summary", "The bill for power.", "text", "Customer 5550123"));
		result.put("numbers", number == null ? List.of() : List.of(Map.of("label", "Bill", "number", number)));
		return result;
	}

	private void file(TLObject document, Map<String, Object> reading) {
		change("document -> reading -> scriniariusFile($document, $reading)", document, reading);
	}

	private void notDuplicate(TLObject document) {
		change("document -> scriniariusNotDuplicate($document)", document);
	}

	private void putInto(TLObject document, String dossier) {
		change("""
			document -> name -> $document.set(`scriniarius:Document#dossiers`,
			  all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name))""", document, dossier);
	}

	private Object dossiers(TLObject document) {
		return eval("d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#path`))", document);
	}

	private Object state(TLObject document) {
		return eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private Object get(TLObject document, String attribute) {
		return eval("d -> $d.get(`scriniarius:Document#" + attribute + "`)", document);
	}

	private Object eval(String script, Object... arguments) {
		return FilingFixture.eval(_user, script, arguments);
	}

	private Object change(String script, Object... arguments) {
		return FilingFixture.change(_user, script, arguments);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestDuplicates.class);
	}

}
