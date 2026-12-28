/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.File;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.LogProtocol;
import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.config.TypedConfiguration;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KBUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.db2.InitialDataSetup;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.QualifiedPartName;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.model.search.providers.MigrationScript;

import de.haumacher.scriniarius.area.migration.CountMembers;

/**
 * The migration to the areas ({@code Areas.migration.xml}): what has no area goes to the area
 * "Archiv", what has one stays, and dossiers with members are counted.
 */
public class TestAreasMigration extends BasicTestCase {

	private static final File MIGRATION =
		new File("src/main/webapp/WEB-INF/kbase/migration/scriniarius/Areas.migration.xml");

	/** Takes the area from everything, which is how the migration finds a former archive. */
	private static final String FORGET_AREAS = """
		{
		  all(`scriniarius:Dossier`).foreach(x -> $x.set(`scriniarius:Dossier#area`, null));
		  all(`scriniarius:Document`).foreach(x -> $x.set(`scriniarius:Document#area`, null));
		  all(`scriniarius:Correspondent`).foreach(x -> $x.set(`scriniarius:Correspondent#area`, null));
		  all(`scriniarius:Tag`).foreach(x -> $x.set(`scriniarius:Tag#area`, null));
		}""";

	private static final String AREAS = """
		concat(
		  all(`scriniarius:Dossier`).map(x -> $x.get(`scriniarius:Dossier#name`) + ": " + label($x.get(`scriniarius:Dossier#area`))),
		  all(`scriniarius:Document`).map(x -> $x.get(`scriniarius:Document#name`) + ": " + label($x.get(`scriniarius:Document#area`))),
		  all(`scriniarius:Correspondent`).map(x -> $x.get(`scriniarius:Correspondent#name`) + ": " + label($x.get(`scriniarius:Correspondent#area`))),
		  all(`scriniarius:Tag`).map(x -> $x.get(`scriniarius:Tag#name`) + ": " + label($x.get(`scriniarius:Tag#area`)))
		).sort()""";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/** Everything goes to the area "Archiv", and running the script again changes nothing. */
	public void testEverythingGoesToTheArchive() throws Exception {
		FilingFixture.dossiers(List.of("Old / Below"));
		FilingFixture.correspondents(List.of("Old"));
		FilingFixture.tags(List.of("Old"));
		FilingFixture.documents(List.of(
			Map.of("title", "Filed", "dossiers", List.of("Old / Below"), "correspondent", "Old", "tags", List.of("Old")),
			Map.of("title", "Unfiled")));

		// Without an area, nothing can be committed any more: the script follows in the same transaction.
		migrate(FORGET_AREAS);

		assertEquals(List.of("Below: Archiv", "Filed: Archiv", "Old: Archiv", "Old: Archiv", "Old: Archiv", "Unfiled: Archiv"),
			FilingFixture.eval(FilingFixture.root(), AREAS));
		assertEquals("The document stays in its dossier.", List.of("Filed"), FilingFixture.eval(FilingFixture.root(), """
			all(`scriniarius:Document`).filter(d -> !$d.get(`scriniarius:Document#dossiers`).isEmpty()).map(d -> label($d))"""));

		assertNothingToDo();
	}

	/**
	 * A database that skips versions: the documents still name accounts as persons, and nothing has an
	 * area. All startup actions of the module run on the newest model, which takes no change of a
	 * document without an area, and each is committed for itself.
	 */
	public void testAllStartupActions() {
		Person account = FilingFixture.account("migration-test-chain");
		FilingFixture.change(FilingFixture.root(), "all(`scriniarius:Area`).delete()");
		FilingFixture.changeInFormerVersion("""
			{
			  dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#name`, "Old");
			  correspondent = new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#name`, "Old");
			  tag = new(`scriniarius:Tag`)..set(`scriniarius:Tag#name`, "Old");
			  new(`scriniarius:Document`)
			    ..set(`scriniarius:Document#name`, "Filed")
			    ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)
			    ..set(`scriniarius:Document#dossiers`, [$dossier])
			    ..set(`scriniarius:Document#correspondent`, $correspondent)
			    ..set(`scriniarius:Document#tags`, [$tag]);
			  new(`scriniarius:Document`)
			    ..set(`scriniarius:Document#name`, "Unfiled")
			    ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`);
			}""");
		for (Object document : objects("Document")) {
			FilingFixture.nameAccount((TLObject) document, account);
		}
		String times = "all(`scriniarius:Document`).toList().sort((d -> $d.get(`scriniarius:Document#name`)).comparator())"
			+ ".flatMap(d -> [$d.get(`scriniarius:Document#addedBefore`), $d.get(`scriniarius:Document#fileChanged`)])";
		FilingFixture.changeInFormerVersion("""
			all(`scriniarius:Document`).foreach(d -> {
			  $d.set(`scriniarius:Document#addedBefore`, null);
			  $d.set(`scriniarius:Document#fileChanged`, null);
			})""");
		assertEquals(Arrays.asList(null, null, null, null), FilingFixture.eval(FilingFixture.root(), times));
		Date added = new Date(HistoryUtils.getCreateRevision(((TLObject) objects("Document").iterator().next()).tHandle()).getDate());
		assertEquals("There is no area.", List.of(), List.copyOf(objects("Area")));
		assertEquals("The documents name the account.", Set.of(account), persons());

		FilingFixture.startupActions();

		assertEquals(List.of("Filed: Archiv", "Old: Archiv", "Old: Archiv", "Old: Archiv", "Unfiled: Archiv"),
			FilingFixture.eval(FilingFixture.root(), AREAS));
		assertEquals(Set.of(FilingFixture.eval(FilingFixture.root(), "account -> $account.get(`tl.accounts:Person#contact`)", account)),
			persons());

		List<?> known = (List<?>) FilingFixture.eval(FilingFixture.root(), times);
		assertEquals("Both have been created at once.", List.of(added, added), List.of(known.get(0), known.get(2)));
		assertTrue("Changed since then, by the above.", ((Date) known.get(1)).after(added));

		long revision = lastRevision();
		FilingFixture.startupActions();
		assertEquals("A repetition writes nothing.", revision, lastRevision());
	}

	private static Collection<?> objects(String type) {
		return (Collection<?>) FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:" + type + "`)");
	}

	/** The persons all documents name; every document has to name the same number. */
	private static Set<?> persons() {
		Set<Object> result = new HashSet<>();
		for (Object document : objects("Document")) {
			Collection<?> persons = (Collection<?>) FilingFixture.eval(FilingFixture.root(),
				"doc -> $doc.get(`scriniarius:Document#persons`)", document);
			assertEquals(1, persons.size());
			result.addAll(persons);
		}
		return result;
	}

	/** The area is created if it is not there, and what is in another one by then stays. */
	public void testAreaIsCreated() throws Exception {
		TLObject other = FilingFixture.area("Other");
		FilingFixture.change(FilingFixture.root(), "area -> $area.delete()", FilingFixture.area());
		FilingFixture.tags(other, List.of("New"));
		assertNothingToDo();

		FilingFixture.documents(other, List.of(Map.of("title", "Old")));
		migrate("all(`scriniarius:Document`).foreach(x -> $x.set(`scriniarius:Document#area`, null))");

		assertEquals(List.of("New: Other", "Old: Archiv"), FilingFixture.eval(FilingFixture.root(), AREAS));
		assertNothingToDo();
	}

	private static void assertNothingToDo() throws Exception {
		Object before = FilingFixture.eval(FilingFixture.root(), AREAS);
		long revision = lastRevision();
		migrate(null);
		assertEquals("Nothing is written.", revision, lastRevision());
		assertEquals(before, FilingFixture.eval(FilingFixture.root(), AREAS));
	}

	/** An archive without anything gets its first area as well, and once only. */
	public void testEmptyArchive() throws Exception {
		FilingFixture.change(FilingFixture.root(), "all(`scriniarius:Area`).delete()");
		migrate(null);
		assertEquals(List.of("Archiv"), FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:Area`).map(a -> label($a))"));
		assertNothingToDo();
	}

	/** The initial data creates the area of a new installation; the migration keeps it from doing so a second time. */
	public void testInitialDataIsNotLoadedAfterTheMigration() throws Exception {
		String property = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(MIGRATION)
			.getElementsByTagName("update-tl-properties").item(0).getAttributes().getNamedItem("property").getNodeValue();
		String prefix = "initial-data.";
		assertTrue(property, property.startsWith(prefix));
		assertTrue(property, new File("src/main/webapp" + InitialDataSetup.DATA_PATH, property.substring(prefix.length())).isFile());
	}

	/**
	 * The objects with members are counted, each once, and only as they are now. The dossiers have
	 * no members any more, so the reference of the areas stands in for theirs.
	 */
	public void testMembersAreCounted() throws Exception {
		Person anna = FilingFixture.account("migration-test-anna");
		Person ben = FilingFixture.account("migration-test-ben");
		assertEquals(0, countMembers());
		FilingFixture.area("One", anna);
		TLObject two = FilingFixture.area("Two", anna, ben);
		assertEquals(2, countMembers());
		FilingFixture.change(FilingFixture.root(), "area -> $area.set(`scriniarius:Area#members`, [])", two);
		assertEquals(1, countMembers());
	}

	private static int countMembers() throws Exception {
		QualifiedPartName reference = TypedConfiguration.newConfigItem(QualifiedPartName.class);
		reference.setName("scriniarius:Area#members");
		CountMembers.Config config = TypedConfiguration.newConfigItem(CountMembers.Config.class);
		config.update(config.descriptor().getProperty("reference"), reference);
		CountMembers count = new CountMembers(SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY, config);
		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowReadConnection();
		try {
			LogProtocol log = new LogProtocol(TestAreasMigration.class);
			int result = count.count(new Util(log, connection, false), connection);
			log.checkErrors();
			return result;
		} finally {
			pool.releaseReadConnection(connection);
		}
	}

	/** Runs the script of the migration as the start of the application does, after the given script. */
	private static void migrate(String before) throws Exception {
		String script = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(MIGRATION)
			.getElementsByTagName("script").item(0).getTextContent();
		ThreadContext.inSystemContext(TestAreasMigration.class, () -> {
			KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
			try (Transaction tx = kb.beginTransaction()) {
				if (before != null) {
					action(before).perform();
				}
				action(script).perform();
				tx.commit();
			}
		});
	}

	private static MigrationScript action(String script) {
		try {
			MigrationScript.Config config = TypedConfiguration.newConfigItem(MigrationScript.Config.class);
			config.update(config.descriptor().getProperty("script"), ExprFormat.INSTANCE.getValue("script", script));
			return new MigrationScript(SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY, config);
		} catch (ConfigurationException ex) {
			throw new AssertionError(ex);
		}
	}

	private static long lastRevision() {
		return HistoryUtils.getLastRevision().getCommitNumber();
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestAreasMigration.class);
	}

}
