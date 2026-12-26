/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.BufferingProtocol;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.element.meta.AssociationStorage;
import com.top_logic.element.meta.AttributeOperations;
import com.top_logic.element.meta.kbbased.WrapperMetaAttributeUtil;
import com.top_logic.knowledge.objects.KnowledgeAssociation;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.migration.MigrationConfig;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.knowledge.service.migration.StartupAction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;

/**
 * The migration <code>Persons_are_contacts</code>: a document that names accounts as its persons names
 * the contacts of these accounts afterwards.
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
			ThreadContext.inSystemContext(TestPersonsAreContacts.class, TestPersonsAreContacts::migrate);

			assertEquals(Set.of(contact, rootContact), persons(accounts));
			assertEquals(Set.of(contact, rootContact), persons(mixed));
			assertEquals(Set.of(contact), persons(both));
			assertEquals(Set.of(), persons(none));
		}
	}

	/** Runs the actions of the migration as the start of the application does. */
	private static void migrate() {
		MigrationConfig migration = MigrationUtil.readMigrations(new BufferingProtocol(), "scriniarius").stream()
			.filter(config -> config.getVersion().getName().equals("Persons_are_contacts"))
			.findFirst().orElseThrow();
		assertEquals(1, migration.getStartupActions().size());
		for (var config : migration.getStartupActions()) {
			StartupAction action = SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY.getInstance(config);
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				action.perform();
				tx.commit();
			}
		}
	}

	/**
	 * A document that names the given persons. An account is stored as the former version did: the
	 * reference does not take it any more, so its link is created in the knowledge base.
	 */
	private static TLObject document(List<? extends TLObject> persons) {
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(), """
			persons -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#name`, "Letter")
			  ..set(`scriniarius:Document#persons`, $persons.filter(p -> $p.instanceOf(`Contacts:PersonContact`)))
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)""", persons);
		ThreadContext.inSystemContext(TestPersonsAreContacts.class, () -> {
			TLStructuredTypePart reference = document.tType().getPart("persons");
			KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
			try (Transaction tx = kb.beginTransaction()) {
				for (TLObject person : persons) {
					if (person instanceof Person) {
						KnowledgeAssociation link = kb.createAssociation(document.tHandle(), person.tHandle(),
							((AssociationStorage) AttributeOperations.getStorageImplementation(reference)).getTable());
						link.setAttributeValue(WrapperMetaAttributeUtil.META_ATTRIBUTE_ATTR, reference.tHandle());
					}
				}
				tx.commit();
			}
		});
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
