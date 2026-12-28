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
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KBUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.migration.MigrationConfig;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLModel;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

/**
 * The migration that deletes the pictures a scan kept beside its file ({@code Pages_in_file.migration.xml}).
 */
public class TestPagesMigration extends BasicTestCase {

	private static final String OBJECTS = "SELECT COUNT(*) FROM GENERIC_OBJECT";

	private static final String TYPE = "SELECT COUNT(*) FROM META_ELEMENT WHERE NAME = 'Page'";

	private static final String DOCUMENTS =
		"SELECT COUNT(*) FROM FLEX_DATA WHERE ATTR = 'writtenTitle' AND VARCHAR_DATA = 'Stays'";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/** The pages are deleted with their type; documents and their files stay. A repetition finds nothing. */
	public void testPagesAreDeleted() throws Exception {
		formerType();
		FilingFixture.changeInFormerVersion("""
			{
			  file = binary(name: "page.txt", data: "Page", contentType: "text/plain", encoding: "utf-8");
			  new(`scriniarius:Page`)..set(`scriniarius:Page#image`, $file);
			  new(`scriniarius:Page`)..set(`scriniarius:Page#image`, $file);
			}""");
		FilingFixture.documents(List.of(Map.of("title", "Stays", "dossiers", List.of(), "tags", List.of())));

		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			assertEquals(1, count(connection, TYPE));
			int objects = count(connection, OBJECTS);
			int documents = count(connection, DOCUMENTS);
			assertTrue(documents >= 1);

			for (int n = 0; n < 2; n++) {
				migrate(connection);
				assertEquals(0, count(connection, TYPE));
				assertEquals("Two pages less.", objects - 2, count(connection, OBJECTS));
				assertEquals(documents, count(connection, DOCUMENTS));
			}
		} finally {
			// The knowledge base knows nothing of these changes.
			connection.rollback();
			pool.releaseWriteConnection(connection);
			deleteFormerType();
		}
	}

	/** The type of the pages, which the model does not have any more. */
	private static void formerType() {
		ThreadContext.inSystemContext(TestPagesMigration.class, () -> {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				TLModel model = ModelService.getApplicationModel();
				TLClass type = TLModelUtil.addClass(model.getModule("scriniarius"), "Page");
				type.getGeneralizations().add((TLClass) TLModelUtil.findType(model, "tl.model:TLObject"));
				TLModelUtil.addProperty(type, "image", TLModelUtil.findType(model, "tl.core:Binary"));
				tx.commit();
			}
		});
		HistoryUtils.updateSessionRevision();
	}

	private static void deleteFormerType() {
		FilingFixture.change(FilingFixture.root(), "all(`scriniarius:Page`).delete()");
		ThreadContext.inSystemContext(TestPagesMigration.class, () -> {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				ModelService.getApplicationModel().getModule("scriniarius").getType("Page").tDelete();
				tx.commit();
			}
		});
		HistoryUtils.updateSessionRevision();
	}

	/** Runs the processors of the migration. */
	private static void migrate(PooledConnection connection) throws Exception {
		BufferingProtocol reading = new BufferingProtocol();
		MigrationConfig migration = MigrationUtil.readMigrations(reading, "scriniarius").stream()
			.filter(config -> config.getVersion().getName().equals("Pages_in_file")).findFirst().orElseThrow();
		reading.checkErrors();
		LogProtocol log = new LogProtocol(TestPagesMigration.class);
		MigrationContext context = new MigrationContext(log, connection);
		for (PolymorphicConfiguration<? extends MigrationProcessor> config : migration.getProcessors()) {
			SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY.getInstance(config).doMigration(context, log, connection);
		}
		log.checkErrors();
	}

	private static int count(PooledConnection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
			result.next();
			return result.getInt(1);
		}
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestPagesMigration.class);
	}

}
