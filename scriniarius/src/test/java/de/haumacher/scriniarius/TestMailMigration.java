/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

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

/**
 * The migration to the mailboxes that say which files they take ({@code Files_taken.migration.xml}).
 */
public class TestMailMigration extends BasicTestCase {

	private static final String VERSION = "Files_taken";

	/** On a model that has the types already, the migration changes nothing. */
	public void testRepetition() throws Exception {
		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			int parts = count(connection, PARTS);
			assertTrue(parts > 0);
			migrate(connection);
			assertEquals("The upgrade of the model has created them already.", parts, count(connection, PARTS));
			String model = model(connection);

			migrate(connection);
			assertEquals(model, model(connection));
			assertEquals(parts, count(connection, PARTS));
		} finally {
			// The other tests need the model.
			connection.rollback();
			pool.releaseWriteConnection(connection);
		}
	}

	private static final String PARTS = "SELECT COUNT(*) FROM META_ATTRIBUTE WHERE NAME = 'fileKinds'";

	/** Runs the processors of the migration. */
	private static void migrate(PooledConnection connection) throws Exception {
		BufferingProtocol reading = new BufferingProtocol();
		MigrationConfig migration = MigrationUtil.readMigrations(reading, "scriniarius-mail").stream()
			.filter(config -> config.getVersion().getName().equals(VERSION)).findFirst().orElseThrow();
		reading.checkErrors();
		LogProtocol log = new LogProtocol(TestMailMigration.class);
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
		return FilingFixture.suite(TestMailMigration.class);
	}

}
