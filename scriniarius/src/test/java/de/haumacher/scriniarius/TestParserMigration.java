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
 * The migration that creates the written parsers and the requests for them ({@code Written_parsers.migration.xml}): it makes
 * of the former model the one a new installation has, and a repetition changes nothing.
 */
public class TestParserMigration extends BasicTestCase {

	private static final String TYPES = "Parser|ParserRequest|ParserRequestState|ParserReleaseState|Document";

	private static final String FORMER = """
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
			assertEquals(5, model.size());

			TestKindsMigration.run(connection, processors(FORMER));
			assertEquals(1, model(connection, TYPES).size());

			for (int time = 0; time < 2; time++) {
				migrate(connection);
				assertEquals("The upgrade of the model finds no difference.", String.join("\n", model), String.join("\n", model(connection, TYPES)));
			}
		});
	}

	private static void migrate(PooledConnection connection) {
		TestKindsMigration.run(connection, migration("Written_parsers").getProcessors());
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestParserMigration.class);
	}

}
