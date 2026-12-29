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
 * The migration that creates accounts and payments ({@code Accounts_and_payments.migration.xml}): it makes of the former
 * model the one a new installation has, and a repetition changes nothing.
 */
public class TestAccountsMigration extends BasicTestCase {

	private static final String TYPES = "Account|Payment|Posting|PaymentState|Dossier|Document";

	private static final String FORMER = """
		<delete-reference name="scriniarius:Dossier#account"/>
		<delete-reference name="scriniarius:Payment#postings"/>
		<delete-reference name="scriniarius:Posting#account"/>
		<delete-class name="scriniarius:Posting"/>
		<delete-class name="scriniarius:Payment"/>
		<delete-class name="scriniarius:Account"/>
		<delete-enumeration name="scriniarius:PaymentState"/>
		<add-annotations name="scriniarius:Document#dossiers">
			<annotations>
				<change-handlers>
					<handler changed="document -> attribute -> before -> now -> null" without-security="true"/>
				</change-handlers>
			</annotations>
		</add-annotations>""";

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
			assertEquals(6, model.size());

			TestKindsMigration.run(connection, processors(FORMER));
			assertEquals(2, model(connection, TYPES).size());

			for (int time = 0; time < 2; time++) {
				migrate(connection);
				assertEquals("The upgrade of the model finds no difference.", String.join("\n", model), String.join("\n", model(connection, TYPES)));
			}
		});
	}

	private static void migrate(PooledConnection connection) {
		TestKindsMigration.run(connection, migration("Accounts_and_payments").getProcessors());
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestAccountsMigration.class);
	}

}
