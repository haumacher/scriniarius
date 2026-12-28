/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * What the search over the archive finds, as the annotations of the model decide it: documents and
 * dossiers by their own texts.
 */
public class TestSearchScope extends BasicTestCase {

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("search-test-user");
		FilingFixture.clearArchive();
	}

	/**
	 * A dossier is found by its name, but not the documents in it: whoever searches for the dossier wants
	 * the dossier, not every paper in it.
	 */
	public void testDocumentIsNotFoundByItsDossier() {
		FilingFixture.dossiers(List.of("Zeppelin"));
		FilingFixture.documents(List.of(
			Map.of("title", "Paper", "dossiers", List.of("Zeppelin")),
			Map.of("title", "Zeppelin ticket", "dossiers", List.of("Zeppelin"))));
		FilingFixture.awaitIndex();

		assertEquals(Set.of("Zeppelin", "Zeppelin ticket"), found("zeppelin"));
	}

	/** A document is found by the name it is addressed to. */
	public void testRecipient() {
		FilingFixture.documents(List.of(Map.of("title", "Letter"), Map.of("title", "Other letter")));
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == "Letter")
			  .foreach(d -> $d.set(`scriniarius:Document#recipient`, "Erika Wombat"))""");
		FilingFixture.awaitIndex();

		assertEquals(Set.of("Letter"), found("wombat"));
	}

	/** Correspondents and tags are no results of their own. */
	public void testOnlyDocumentsAndDossiersAreFound() {
		FilingFixture.correspondents(List.of("Quokka Ltd."));
		FilingFixture.tags(List.of("quokka"));
		FilingFixture.dossiers(List.of("Quokka care"));
		FilingFixture.awaitIndex();

		assertEquals(Set.of("Quokka care"), found("quokka"));
	}

	/** The search finds nothing of an area the user has no access to, and filters by area. */
	public void testSearchKeepsToTheAreas() {
		TLObject closed = FilingFixture.area("Closed", FilingFixture.account("search-test-member"));
		TLObject open = FilingFixture.area("Open");
		FilingFixture.dossiers(closed, List.of("Narwhal closed"));
		FilingFixture.documents(closed, List.of(Map.of("title", "Narwhal closed paper")));
		FilingFixture.dossiers(open, List.of("Narwhal open"));
		FilingFixture.dossiers(List.of("Narwhal"));
		FilingFixture.awaitIndex();

		assertEquals(Set.of("Narwhal", "Narwhal open"), found("narwhal"));
		assertEquals(List.of("Narwhal open"), FilingFixture.eval(_user,
			"area -> searchIndex(\"narwhal\", filters: { \"area\": $area }).map(x -> label($x))", open));
		assertEquals(List.of(), FilingFixture.eval(_user,
			"area -> searchIndex(\"narwhal\", filters: { \"area\": $area }).map(x -> label($x))", closed));
	}

	private Set<?> found(String query) {
		return new HashSet<>((List<?>) FilingFixture.eval(_user, "query -> searchIndex($query).map(x -> label($x))", query));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestSearchScope.class);
	}

}
