/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.TestKindsMigration.*;

import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.sql.PooledConnection;

/**
 * The migrations that create the written parsers and the requests for them ({@code Written_parsers.migration.xml}) and the forms they fill in
 * ({@code Forms_of_written_parsers.migration.xml}, {@code Restart_of_parser_requests.migration.xml}, {@code Confirmed_documents.migration.xml}): they make of the former model the one a new installation has, and a repetition changes nothing.
 */
public class TestParserMigration extends BasicTestCase {

	private static final String TYPES = "Parser|ParserRequest|ParserRequestState|ParserReleaseState|ParserRound|ParserTrial|ParserConfirmation|ParserChange|BankDocument|Document";

	/** What the forms have added. */
	private static final String WITHOUT_FORMS = """
		<delete-reference name="scriniarius:Document#parserConfirmations"/>
		<delete-reference name="scriniarius:ParserConfirmation#parser"/>
		<delete-class name="scriniarius:ParserConfirmation"/>
		<delete-property name="scriniarius:ParserRequest#restarted"/>
		<delete-reference name="scriniarius:ParserRequest#kind"/>
		<delete-reference name="scriniarius:ParserRequest#rounds"/>
		<delete-reference name="scriniarius:ParserRequest#trials"/>
		<delete-reference name="scriniarius:ParserTrial#document"/>
		<delete-reference name="scriniarius:Parser#kind"/>
		<delete-reference name="scriniarius:Parser#replaces"/>
		<delete-class name="scriniarius:ParserRound"/>
		<delete-class name="scriniarius:ParserTrial"/>
		<delete-reference name="scriniarius:BankDocument#kept"/>
		<delete-property name="scriniarius:BankDocument#readFile"/>
		<delete-property name="scriniarius:BankDocument#toBook"/>
		<delete-property name="scriniarius:Document#readWithDeleted"/>
		<delete-enumeration name="scriniarius:KeptState"/>
		<delete-reference name="scriniarius:BankDocument#origin"/>
		<delete-property name="scriniarius:ParserRequest#forForm"/>
		<delete-enumeration name="scriniarius:FormOrigin"/>
		<delete-reference name="scriniarius:ParserChange#document"/>
		<delete-class name="scriniarius:ParserChange"/>""";

	private static final String FORMER = WITHOUT_FORMS + """
		<delete-reference name="scriniarius:Document#parserRequest"/>
		<delete-class name="scriniarius:ParserRequest"/>
		<delete-class name="scriniarius:Parser"/>
		<delete-enumeration name="scriniarius:ParserRequestState"/>
		<delete-enumeration name="scriniarius:ParserReleaseState"/>""";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/** The model of the migration is that of a new installation. */
	public void testFormerDatabase() throws Exception {
		inFormer(connection -> {
			migrate(connection);
			List<String> model = model(connection, TYPES);
			assertEquals(10, model.size());

			TestKindsMigration.run(connection, processors(FORMER));
			assertEquals(2, model(connection, TYPES).size());

			for (int time = 0; time < 2; time++) {
				migrate(connection);
				assertEquals("The upgrade of the model finds no difference.", String.join("\n", model), String.join("\n", model(connection, TYPES)));
			}
		});
	}

	/** A database with parsers whose scripts return a whole result. */
	public void testFormerParsers() throws Exception {
		inFormer(connection -> {
			migrate(connection);
			List<String> model = model(connection, TYPES);
			TestKindsMigration.run(connection, processors(WITHOUT_FORMS));
			assertEquals(6, model(connection, TYPES).size());
			for (int time = 0; time < 2; time++) {
				TestKindsMigration.run(connection, migration("Forms_of_written_parsers").getProcessors());
				TestKindsMigration.run(connection, migration("Restart_of_parser_requests").getProcessors());
				TestKindsMigration.run(connection, migration("Confirmed_documents").getProcessors());
				TestKindsMigration.run(connection, migration("Replaced_parsers").getProcessors());
				TestKindsMigration.run(connection, migration("Kept_documents").getProcessors());
				TestKindsMigration.run(connection, migration("Filled_forms").getProcessors());
				assertEquals("The upgrade of the model finds no difference.", String.join("\n", model), String.join("\n", model(connection, TYPES)));
			}
		});
	}

	private static void migrate(PooledConnection connection) {
		TestKindsMigration.run(connection, migration("Written_parsers").getProcessors());
		TestKindsMigration.run(connection, migration("Forms_of_written_parsers").getProcessors());
		TestKindsMigration.run(connection, migration("Restart_of_parser_requests").getProcessors());
		TestKindsMigration.run(connection, migration("Confirmed_documents").getProcessors());
		TestKindsMigration.run(connection, migration("Replaced_parsers").getProcessors());
		TestKindsMigration.run(connection, migration("Kept_documents").getProcessors());
		TestKindsMigration.run(connection, migration("Filled_forms").getProcessors());
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestParserMigration.class);
	}

}
