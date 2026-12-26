/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * The migration <code>Persons_are_contacts</code>, whose data the startup action of <code>Areas</code>
 * migrates: a document that names accounts as its persons names the contacts of these accounts
 * afterwards.
 */
public class TestPersonsAreContacts extends BasicTestCase {

	public void testAccountsBecomeContacts() {
		Person account = FilingFixture.account("contacts-test-user");
		TLObject contact = contact(account);
		TLObject rootContact = contact(FilingFixture.root());
		FilingFixture.clearArchive();
		TLObject accounts = document(List.of(account, FilingFixture.root()));
		TLObject mixed = document(List.of(account, rootContact));
		TLObject both = document(List.of(account, contact));
		TLObject none = document(List.of());

		// A repetition changes nothing.
		for (int n = 0; n < 2; n++) {
			FilingFixture.startupActions();

			assertEquals(Set.of(contact, rootContact), persons(accounts));
			assertEquals(Set.of(contact, rootContact), persons(mixed));
			assertEquals(Set.of(contact), persons(both));
			assertEquals(Set.of(), persons(none));
		}
	}

	/**
	 * A document that names the given persons, an account as the former version stored it.
	 */
	private static TLObject document(List<? extends TLObject> persons) {
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(), """
			persons -> area -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, "Letter")
			  ..set(`scriniarius:Document#persons`, $persons.filter(p -> $p.instanceOf(`Contacts:PersonContact`)))
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)""", persons, FilingFixture.area());
		for (TLObject person : persons) {
			if (person instanceof Person account) {
				FilingFixture.nameAccount(document, account);
			}
		}
		assertEquals("The former persons are stored.", Set.copyOf(persons), persons(document));
		return document;
	}

	private static Set<?> persons(TLObject document) {
		return Set.copyOf((Collection<?>) FilingFixture.eval(FilingFixture.root(),
			"doc -> $doc.get(`scriniarius:Document#persons`)", document));
	}

	private static TLObject contact(Person account) {
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"account -> $account.get(`tl.accounts:Person#contact`)", account);
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestPersonsAreContacts.class);
	}
}
