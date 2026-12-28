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
import com.top_logic.basic.config.TypedConfiguration;
import com.top_logic.basic.db.schema.properties.DBProperties;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.element.model.DynamicModelService;
import com.top_logic.element.model.migration.model.DeleteTLPropertyProcessor;
import com.top_logic.knowledge.service.KBUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.migration.MigrationConfig;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.model.migration.data.QualifiedPartName;

/**
 * The migration that gives the documents a recipient ({@code Recipient_of_documents.migration.xml}).
 */
public class TestRecipientMigration extends BasicTestCase {

	private static final String RECIPIENT = "FROM META_ATTRIBUTE WHERE NAME = 'recipient'";

	/** On a database of a former version, the attribute is created as the model declares it; a repetition changes nothing. */
	public void testFormerDatabase() throws Exception {
		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			String annotations = annotations(connection);
			migrate(connection);
			assertEquals("The upgrade of the model has created it already.", 1, count(connection));
			String model = model(connection);

			forget(connection);
			assertEquals(0, count(connection));
			assertFalse(model.equals(model(connection)));

			migrate(connection);
			assertEquals(1, count(connection));
			assertEquals(annotations, annotations(connection));
			assertEquals("The upgrade of the model finds no difference.", model, model(connection));
		} finally {
			// The other tests need the model.
			connection.rollback();
			pool.releaseWriteConnection(connection);
		}
	}

	/** Takes the attribute from the model, which is how the migration finds a former database. */
	private static void forget(PooledConnection connection) throws Exception {
		QualifiedPartName name = TypedConfiguration.newConfigItem(QualifiedPartName.class);
		name.setName("scriniarius:Document#recipient");
		DeleteTLPropertyProcessor.Config config = TypedConfiguration.newConfigItem(DeleteTLPropertyProcessor.Config.class);
		config.setName(name);
		LogProtocol log = new LogProtocol(TestRecipientMigration.class);
		run(new MigrationContext(log, connection), log, connection, config);
	}

	/** Runs the processors of the migration. */
	private static void migrate(PooledConnection connection) throws Exception {
		BufferingProtocol reading = new BufferingProtocol();
		MigrationConfig migration = MigrationUtil.readMigrations(reading, "scriniarius").stream()
			.filter(config -> config.getVersion().getName().equals("Recipient_of_documents")).findFirst().orElseThrow();
		reading.checkErrors();
		LogProtocol log = new LogProtocol(TestRecipientMigration.class);
		MigrationContext context = new MigrationContext(log, connection);
		for (PolymorphicConfiguration<? extends MigrationProcessor> config : migration.getProcessors()) {
			run(context, log, connection, config);
		}
	}

	private static void run(MigrationContext context, LogProtocol log, PooledConnection connection,
			PolymorphicConfiguration<? extends MigrationProcessor> config) {
		SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY.getInstance(config).doMigration(context, log, connection);
		log.checkErrors();
	}

	/** The model as it was at the last start, which the upgrade of the model compares with. */
	private static String model(PooledConnection connection) throws SQLException {
		return DBProperties.getProperty(connection, DBProperties.GLOBAL_PROPERTY, DynamicModelService.APPLICATION_MODEL_PROPERTY);
	}

	private static int count(PooledConnection connection) throws SQLException {
		return Integer.parseInt(value(connection, "SELECT COUNT(*) " + RECIPIENT));
	}

	private static String annotations(PooledConnection connection) throws SQLException {
		return value(connection, "SELECT ANNOTATIONS " + RECIPIENT);
	}

	private static String value(PooledConnection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
			result.next();
			return result.getString(1);
		}
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestRecipientMigration.class);
	}

}
