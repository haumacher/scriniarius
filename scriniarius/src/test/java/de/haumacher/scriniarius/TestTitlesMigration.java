/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.TestKindsMigration.*;

import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KBUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.filing.migration.MoveValues;

/**
 * The migration that makes the titles of the documents written ones and gives the kinds their patterns
 * ({@code Titles_by_pattern.migration.xml}).
 */
public class TestTitlesMigration extends BasicTestCase {

	/** The titles of all documents in all revisions, with the attribute they are stored for. */
	private static final String TITLES = "SELECT ATTR, VARCHAR_DATA, IDENTIFIER, REV_MIN, REV_MAX FROM FLEX_DATA WHERE TYPE = 'GenericObject'"
		+ " AND ATTR IN ('name', 'writtenTitle', 'readTitle') AND IDENTIFIER IN (SELECT IDENTIFIER FROM GENERIC_OBJECT WHERE T_TYPE_ID ="
		+ " (SELECT IDENTIFIER FROM META_ELEMENT WHERE NAME = 'Document' AND REV_MAX = 9223372036854775807"
		+ " AND MODULE_ID = (SELECT IDENTIFIER FROM TL_MODULE WHERE NAME = 'scriniarius'))) ORDER BY 3, 4";

	/** The patterns with the English names of their kinds. */
	private static final String PATTERNS = "SELECT CAST(n.\"VALUE\" AS VARCHAR), f.VARCHAR_DATA FROM FLEX_DATA f"
		+ " JOIN I18N_ATTRIBUTE_STORAGE n ON n.OBJECT_ID = f.IDENTIFIER AND n.LANG = 'en'"
		+ " AND n.META_ATTRIBUTE_ID IN (SELECT IDENTIFIER FROM META_ATTRIBUTE WHERE NAME = 'name')"
		+ " WHERE f.ATTR = 'titlePattern' AND f.REV_MAX = 9223372036854775807 ORDER BY 1";

	private static final String FOUR = "{kind} {subject} {period} – {correspondent}";

	private static final List<String> DELIVERED = List.of("Insurance statement | " + FOUR, "Invoice | " + FOUR,
		"Official notice | " + FOUR, "Payslip | {kind} {period} – {correspondent}", "Statement | " + FOUR);

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
		FilingFixture.kinds();
	}

	/** Every title is a written one, in the history, too. The kinds are those of a new installation. */
	public void testFormerDatabase() throws Exception {
		document("Kept");
		TLObject changed = document("Before");
		FilingFixture.change(FilingFixture.root(), "document -> $document.set(`scriniarius:Document#name`, 'After')", changed);
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "document -> $document.delete()", document("Deleted"));

		inFormer(connection -> {
			List<String> titles = rows(connection, TITLES);
			List<String> patterns = rows(connection, PATTERNS);
			// There is nothing to do. The model is written as a migration does.
			TestKindsMigration.run(connection, processors());
			assertEquals(titles, rows(connection, TITLES));
			List<String> model = model(connection);
			assertEquals(List.of("Kept", "Before", "After", "Deleted"), titles.stream().map(row -> row.split(" \\| ")[1]).toList());
			assertEquals(DELIVERED, patterns);

			former(connection);
			assertEquals(titles.stream().map(row -> row.replace("writtenTitle", "name")).toList(), rows(connection, TITLES));
			assertFalse(model.equals(model(connection)));

			for (int time = 0; time < 2; time++) {
				TestKindsMigration.run(connection, processors());
				assertEquals(titles, rows(connection, TITLES));
				assertEquals(patterns, rows(connection, PATTERNS));
				assertEquals("The upgrade of the model finds no difference.", model, model(connection));
			}
		});
	}

	/** A kind with another name gets no pattern, one that has a pattern keeps it. */
	public void testOwnKinds() throws Exception {
		FilingFixture.change(FilingFixture.root(), """
			none -> {
			  scriniariusKindNamed("Invoice").set(`scriniarius:Kind#name`, "Bill"@en);
			  scriniariusKindNamed("Statement").set(`scriniarius:Kind#titlePattern`, "{subject}");
			}""", (Object) null);
		HistoryUtils.updateSessionRevision();

		inFormer(connection -> {
			execute(connection, "DELETE FROM FLEX_DATA WHERE ATTR = 'titlePattern' AND VARCHAR_DATA <> '{subject}'");
			TestKindsMigration.run(connection, processors());
			assertEquals(List.of(DELIVERED.get(0), DELIVERED.get(2), DELIVERED.get(3), "Statement | {subject}"), rows(connection, PATTERNS));
		});
	}

	/** An interrupted migration is completed by the next one. */
	public void testInterrupted() throws Exception {
		document("Kept");
		inFormer(connection -> {
			List<String> titles = rows(connection, TITLES);
			TestKindsMigration.run(connection, processors());
			List<String> model = model(connection);
			former(connection);
			List<PolymorphicConfiguration<? extends MigrationProcessor>> processors = processors();
			int moved = processors.indexOf(processors.stream().filter(MoveValues.Config.class::isInstance).findFirst().orElseThrow());
			TestKindsMigration.run(connection, processors.subList(0, moved + 1));

			TestKindsMigration.run(connection, processors);

			assertEquals(titles, rows(connection, TITLES));
			assertEquals(DELIVERED, rows(connection, PATTERNS));
			assertEquals(model, model(connection));
		});
	}

	private interface Check {
		void run(PooledConnection connection) throws Exception;
	}

	/** Nothing of what the check does is kept: the other tests need the model. */
	private static void inFormer(Check check) throws Exception {
		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			check.run(connection);
		} finally {
			connection.rollback();
			pool.releaseWriteConnection(connection);
		}
	}

	/** Makes a former database of this one: the titles are stored as such, and there are no patterns. */
	private static void former(PooledConnection connection) throws Exception {
		execute(connection, "UPDATE FLEX_DATA SET ATTR = 'name' WHERE ATTR = 'writtenTitle'");
		execute(connection, "DELETE FROM FLEX_DATA WHERE ATTR = 'titlePattern'");
		TestKindsMigration.run(connection, TestKindsMigration.processors(
			"<remove-annotations name=\"scriniarius:Document#name\"><annotation class=\"com.top_logic.element.config.annotation.TLStorage\"/></remove-annotations>"
				+ List.of("Document#writtenTitle", "Document#readTitle", "Document#calculatedTitle", "Document#subject", "Document#period",
					"Kind#titlePattern").stream().map(name -> "<delete-property name=\"scriniarius:" + name + "\"/>").reduce("", String::concat)));
	}

	private static List<PolymorphicConfiguration<? extends MigrationProcessor>> processors() {
		return migration("Titles_by_pattern").getProcessors();
	}

	private static TLObject document(String title) {
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(), """
			area -> title -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, $title)
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)""", FilingFixture.area(), title);
		HistoryUtils.updateSessionRevision();
		return document;
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestTitlesMigration.class);
	}

}
