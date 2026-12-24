/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scriniarius;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;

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
	 * A dossier is found by its name, but not the documents in it: a document may lie in a further
	 * dossier the reader must not know of.
	 */
	public void testDocumentIsNotFoundByItsDossier() {
		FilingFixture.dossiers(List.of("Zeppelin"));
		FilingFixture.documents(List.of(
			Map.of("title", "Paper", "dossiers", List.of("Zeppelin")),
			Map.of("title", "Zeppelin ticket", "dossiers", List.of("Zeppelin"))));
		FilingFixture.awaitIndex();

		assertEquals(Set.of("Zeppelin", "Zeppelin ticket"), found("zeppelin"));
	}

	/** Correspondents and tags are no results of their own. */
	public void testOnlyDocumentsAndDossiersAreFound() {
		FilingFixture.correspondents(List.of("Quokka Ltd."));
		FilingFixture.tags(List.of("quokka"));
		FilingFixture.dossiers(List.of("Quokka care"));
		FilingFixture.awaitIndex();

		assertEquals(Set.of("Quokka care"), found("quokka"));
	}

	private Set<?> found(String query) {
		return new HashSet<>((List<?>) FilingFixture.eval(_user, "query -> searchIndex($query).map(x -> label($x))", query));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestSearchScope.class);
	}

}
