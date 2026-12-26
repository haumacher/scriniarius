/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.BufferingProtocol;
import com.top_logic.basic.LogProtocol;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.db.schema.properties.DBProperties;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.element.model.DynamicModelService;
import com.top_logic.knowledge.service.KBUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.migration.MigrationConfig;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.model.TLObject;

/**
 * The migration to the accesses that belong to an area ({@code Access_of_scanner.migration.xml}): the
 * former accesses, which belonged to users, are deleted.
 */
public class TestSftpMigration extends BasicTestCase {

	private static final String VERSION = "Access_of_scanner";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/**
	 * The accesses are deleted with their type, with the hashes of their passwords and with their links;
	 * everything else stays. Without any access and without the type, there is nothing to do.
	 */
	public void testAccessesAreDeleted() throws Exception {
		TLObject area = FilingFixture.area();
		FilingFixture.tags(List.of("Stays"));
		FilingFixture.change(FilingFixture.root(), """
			area -> [1, 2].foreach(n -> new(`sftp:Access`)
			  ..set(`sftp:Access#name`, "scanner-" + toString($n))
			  ..set(`sftp:Access#target`, $area)
			  ..set(`sftp:Access#createdAt`, now()))""", area);

		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			int types = count(connection, TYPE);
			int objects = count(connection, "SELECT COUNT(*) FROM GENERIC_OBJECT");
			assertEquals(1, types);
			assertTrue(count(connection, NAMES) >= 2);

			String model = model(connection);

			migrate(connection);

			assertFalse("The type is created anew by the upgrade of the model.", model.equals(model(connection)));
			assertEquals(0, count(connection, TYPE));
			assertEquals(0, count(connection, NAMES));
			assertTrue(count(connection, "SELECT COUNT(*) FROM GENERIC_OBJECT") <= objects - 2);
			assertTrue("Other objects stay.", count(connection,
				"SELECT COUNT(*) FROM FLEX_DATA WHERE ATTR = 'name' AND VARCHAR_DATA = 'Stays'") >= 1);

			model = model(connection);
			migrate(connection);
			assertEquals("A repetition finds nothing.", model, model(connection));
		} finally {
			// The other tests need the type.
			connection.rollback();
			pool.releaseWriteConnection(connection);
		}
	}

	private static final String TYPE = "SELECT COUNT(*) FROM META_ELEMENT WHERE NAME = 'Access'";

	private static final String NAMES =
		"SELECT COUNT(*) FROM FLEX_DATA WHERE ATTR = 'name' AND VARCHAR_DATA LIKE 'scanner-%'";

	/** Runs the processors of the migration. */
	private static void migrate(PooledConnection connection) throws Exception {
		BufferingProtocol reading = new BufferingProtocol();
		MigrationConfig migration = MigrationUtil.readMigrations(reading, "scriniarius-sftp").stream()
			.filter(config -> config.getVersion().getName().equals(VERSION)).findFirst().orElseThrow();
		reading.checkErrors();
		LogProtocol log = new LogProtocol(TestSftpMigration.class);
		MigrationContext context = new MigrationContext(log, connection);
		for (PolymorphicConfiguration<? extends MigrationProcessor> config : migration.getProcessors()) {
			SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY.getInstance(config).doMigration(context, log, connection);
		}
		log.checkErrors();
	}

	/** The model as it was at the last start, which the upgrade of the model compares with. */
	private static String model(PooledConnection connection) throws SQLException {
		return DBProperties.getProperty(connection, DBProperties.GLOBAL_PROPERTY, DynamicModelService.APPLICATION_MODEL_PROPERTY);
	}

	private static int count(PooledConnection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
			result.next();
			return result.getInt(1);
		}
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestSftpMigration.class);
	}

}
