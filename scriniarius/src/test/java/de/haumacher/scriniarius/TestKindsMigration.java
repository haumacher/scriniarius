/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.BufferingProtocol;
import com.top_logic.basic.LogProtocol;
import com.top_logic.basic.config.ConfigurationDescriptor;
import com.top_logic.basic.config.ConfigurationReader;
import com.top_logic.basic.config.DefaultInstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.config.TypedConfiguration;
import com.top_logic.basic.db.schema.properties.DBProperties;
import com.top_logic.basic.io.character.CharacterContents;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.util.ResKeyUtil;
import com.top_logic.element.model.DynamicModelService;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KBUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.migration.MigrationConfig;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.kind.migration.ConstantsToKinds;
import de.haumacher.scriniarius.kind.migration.CreateKinds;

/**
 * The migration that makes objects of the kinds of documents ({@code Kinds_of_documents.migration.xml}).
 *
 * <p>
 * The kinds of a new installation are taken for the expected ones: those of the migration have to be the same.
 * </p>
 */
public class TestKindsMigration extends BasicTestCase {

	private static final List<String> CONSTANTS = List.of("invoice", "receipt", "contract", "policy", "statement", "payslip", "tax",
		"medical", "certificate", "identity", "manual", "letter", "other");

	private static final String KIND_TYPE = "(SELECT IDENTIFIER FROM META_ELEMENT WHERE NAME = 'Kind' AND REV_MAX = 9223372036854775807)";

	/** The reference of a document to its kind. */
	private static final String REFERENCE = "(SELECT IDENTIFIER FROM META_ATTRIBUTE WHERE NAME = 'kind' AND IMPL = 'reference'"
		+ " AND REV_MAX = 9223372036854775807 AND OWNER_ID IN (SELECT IDENTIFIER FROM META_ELEMENT WHERE NAME = 'Document'))";

	/** The enumeration, which the engine has another one of the same name of. */
	private static final String ENUMERATION = "FROM FAST_LIST WHERE NAME = 'DocumentKind' AND REV_MAX = 9223372036854775807"
		+ " AND MODULE_ID = (SELECT IDENTIFIER FROM TL_MODULE WHERE NAME = 'scriniarius')";

	private static final String CONSTANT = "(SELECT IDENTIFIER FROM FAST_LIST_ELT WHERE NAME = '%s' AND REV_MAX = 9223372036854775807"
		+ " AND OWNER_ID = (SELECT IDENTIFIER " + ENUMERATION + "))";

	/** Everything that is stored of the kinds but their identifiers. */
	private static final String KINDS = "SELECT n.\"VALUE\", a.NAME, t.LANG, t.\"VALUE\", f.VARCHAR_DATA, f.DATA_TYPE FROM GENERIC_OBJECT o"
		+ " LEFT JOIN I18N_ATTRIBUTE_STORAGE t ON t.OBJECT_ID = o.IDENTIFIER AND t.OBJECT_TYPE = 'GenericObject'"
		+ " LEFT JOIN META_ATTRIBUTE a ON a.IDENTIFIER = t.META_ATTRIBUTE_ID"
		+ " LEFT JOIN I18N_ATTRIBUTE_STORAGE n ON n.OBJECT_ID = o.IDENTIFIER AND n.LANG = 'en'"
		+ " AND n.META_ATTRIBUTE_ID IN (SELECT IDENTIFIER FROM META_ATTRIBUTE WHERE NAME = 'name')"
		+ " LEFT JOIN FLEX_DATA f ON f.IDENTIFIER = o.IDENTIFIER AND f.TYPE = 'GenericObject' AND f.ATTR = 'icon'"
		+ " WHERE o.T_TYPE_ID = " + KIND_TYPE + " AND o.REV_MAX = 9223372036854775807"
		+ " ORDER BY 1, 2, 3";

	/** The kind of each document in each revision, by its English name. */
	private static final String VALUES = "SELECT l.SOURCE_ID, l.REV_MIN, l.REV_MAX, l.DEST_TYPE, n.\"VALUE\" FROM HAS_WRAPPER_ATT_VALUE l"
		+ " LEFT JOIN I18N_ATTRIBUTE_STORAGE n ON n.OBJECT_ID = l.DEST_ID AND n.LANG = 'en'"
		+ " AND n.META_ATTRIBUTE_ID IN (SELECT IDENTIFIER FROM META_ATTRIBUTE WHERE NAME = 'name')"
		+ " WHERE l.META_ATTRIBUTE_ID = " + REFERENCE + " ORDER BY 1, 2";

	/** A kind there was no constant for. */
	private static final String OTHER = "Insurance statement";

	private static final String LOADED = "initial-data." + FilingFixture.KINDS;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
		FilingFixture.kinds();
	}

	/**
	 * Each document has the kind of its constant, now and in its history, and none if the constant was "other". The kinds
	 * are those of a new installation. A repetition changes nothing.
	 */
	public void testFormerDatabase() throws Exception {
		Map<String, String> names = names();
		for (String constant : CONSTANTS) {
			document(names.getOrDefault(constant, OTHER));
		}
		document(null);
		TLObject changed = document("Tax document");
		setKind(changed, "Contract");
		TLObject emptied = document("Receipt");
		setKind(emptied, null);
		TLObject deleted = document("Letter");
		FilingFixture.change(FilingFixture.root(), "document -> $document.delete()", deleted);

		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			List<String> kinds = rows(connection, KINDS);
			assertEquals("Name and explanation in two languages.", 15 * 4, kinds.size());
			List<String> values = kept(connection);
			assertEquals("The deleted ones and the former values are there, too.", 12 + 2 + 1 + 1, values.size());

			migrate(connection);
			assertEquals("There is no enumeration, so it has been done.", kinds, rows(connection, KINDS));
			assertEquals(values, kept(connection));
			List<String> model = model(connection);

			former(connection, names);
			DBProperties.setProperty(connection, DBProperties.GLOBAL_PROPERTY, LOADED, null);
			assertEquals(List.of(), rows(connection, KINDS));
			assertFalse(model.equals(model(connection)));

			migrate(connection);
			assertEquals(kinds, rows(connection, KINDS));
			assertEquals(values, rows(connection, VALUES));
			assertEquals("The file with the kinds is not read again.", "loaded",
				DBProperties.getProperty(connection, DBProperties.GLOBAL_PROPERTY, LOADED));
			assertEquals(List.of(), rows(connection, "SELECT NAME " + ENUMERATION));
			run(connection, migration("Titles_by_pattern").getProcessors());
			run(connection, migration("Values_of_kinds").getProcessors());
			assertEquals("The upgrade of the model finds no difference.", model, model(connection));

			migrate(connection);
			assertEquals(kinds, rows(connection, KINDS));
			assertEquals(values, rows(connection, VALUES));
		} finally {
			// The other tests need the model.
			connection.rollback();
			pool.releaseWriteConnection(connection);
		}
	}

	/** What is found of an interrupted migration is not created twice. */
	public void testInterrupted() throws Exception {
		Map<String, String> names = names();
		document("Letter");
		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			List<String> kinds = rows(connection, KINDS);
			List<String> values = kept(connection);
			former(connection, names);
			List<PolymorphicConfiguration<? extends MigrationProcessor>> processors = migration().getProcessors();
			int moved = index(processors) + 1;
			assertTrue(moved > 0);
			run(connection, processors.subList(0, moved));

			migrate(connection);

			assertEquals(kinds, rows(connection, KINDS));
			assertEquals(values, rows(connection, VALUES));
		} finally {
			connection.rollback();
			pool.releaseWriteConnection(connection);
		}
	}

	/** The kinds of the documents that have one but the new one, which stands for "other" here. */
	private static List<String> kept(PooledConnection connection) throws SQLException {
		return rows(connection, VALUES).stream().filter(row -> !row.contains(OTHER)).toList();
	}

	/** Makes a former database of this one: the kinds are constants again. */
	private static void former(PooledConnection connection, Map<String, String> names) throws Exception {
		TestKindValuesMigration.former(connection);
		StringBuilder create = new StringBuilder("<create-enumeration name=\"scriniarius:DocumentKind\"/>");
		CONSTANTS.forEach(constant -> create.append("<create-classifier name=\"scriniarius:DocumentKind#" + constant + "\"/>"));
		run(connection, processors(create.toString()));
		for (String constant : CONSTANTS) {
			String kind = names.getOrDefault(constant, OTHER);
			execute(connection, "UPDATE HAS_WRAPPER_ATT_VALUE SET DEST_TYPE = 'FastListElt', DEST_ID = " + CONSTANT.formatted(constant)
				+ " WHERE META_ATTRIBUTE_ID = " + REFERENCE + " AND DEST_ID IN (SELECT OBJECT_ID FROM I18N_ATTRIBUTE_STORAGE WHERE LANG = 'en'"
				+ " AND OBJECT_TYPE = 'GenericObject' AND CAST(\"VALUE\" AS VARCHAR) = '" + kind + "')");
		}
		execute(connection, "DELETE FROM I18N_ATTRIBUTE_STORAGE WHERE OBJECT_ID IN (SELECT IDENTIFIER FROM GENERIC_OBJECT WHERE T_TYPE_ID = " + KIND_TYPE + ")");
		execute(connection, "DELETE FROM FLEX_DATA WHERE IDENTIFIER IN (SELECT IDENTIFIER FROM GENERIC_OBJECT WHERE T_TYPE_ID = " + KIND_TYPE + ")");
		execute(connection, "DELETE FROM GENERIC_OBJECT WHERE T_TYPE_ID = " + KIND_TYPE);
		run(connection, processors("<update-reference name=\"scriniarius:Document#kind\" new-type=\"scriniarius:DocumentKind\"/>"
			+ "<delete-class name=\"scriniarius:Kind\"/>"));
	}

	/** The English names of the kinds by the constants they replace, as the migration has them. */
	private static Map<String, String> names() throws Exception {
		Map<String, String> result = new HashMap<>();
		for (ConstantsToKinds.KindConfig kind : constantsToKinds().getKinds()) {
			if (kind.getConstant() != null) {
				result.put(kind.getConstant(), ResKeyUtil.getTranslation(kind.getName(), Locale.ENGLISH));
			}
		}
		return result;
	}

	private static ConstantsToKinds.Config constantsToKinds() throws Exception {
		return (ConstantsToKinds.Config) migration().getProcessors().stream().filter(ConstantsToKinds.Config.class::isInstance)
			.findFirst().orElseThrow();
	}

	private static int index(List<PolymorphicConfiguration<? extends MigrationProcessor>> processors) {
		return processors.indexOf(processors.stream().filter(ConstantsToKinds.Config.class::isInstance).findFirst().orElseThrow());
	}

	private static TLObject document(String kind) {
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(), """
			area -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, "Document")
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)""", FilingFixture.area());
		setKind(document, kind);
		return document;
	}

	private static void setKind(TLObject document, String kind) {
		FilingFixture.change(FilingFixture.root(),
			"document -> kind -> $document.set(`scriniarius:Document#kind`, scriniariusKindNamed($kind))", document, kind);
		HistoryUtils.updateSessionRevision();
	}

	private static MigrationConfig migration() {
		return migration("Kinds_of_documents");
	}

	static MigrationConfig migration(String name) {
		BufferingProtocol reading = new BufferingProtocol();
		MigrationConfig result = MigrationUtil.readMigrations(reading, "scriniarius").stream()
			.filter(config -> config.getVersion().getName().equals(name)).findFirst().orElseThrow();
		reading.checkErrors();
		return result;
	}

	private static void migrate(PooledConnection connection) throws Exception {
		run(connection, migration().getProcessors());
		// The kinds of later versions.
		run(connection, migration("Reading_bank_documents").getProcessors().stream().filter(CreateKinds.Config.class::isInstance).toList());
	}

	static List<PolymorphicConfiguration<? extends MigrationProcessor>> processors(String xml) throws Exception {
		BufferingProtocol reading = new BufferingProtocol();
		ConfigurationDescriptor type = TypedConfiguration.getConfigurationDescriptor(MigrationConfig.class);
		MigrationConfig result = (MigrationConfig) new ConfigurationReader(new DefaultInstantiationContext(reading),
			Collections.singletonMap("migration", type)).setSource(CharacterContents.newContent(
				"<migration><version module=\"scriniarius\" name=\"Former\"/><processors>" + xml + "</processors></migration>")).read();
		reading.checkErrors();
		return result.getProcessors();
	}

	static void run(PooledConnection connection, List<PolymorphicConfiguration<? extends MigrationProcessor>> processors) {
		LogProtocol log = new LogProtocol(TestKindsMigration.class);
		MigrationContext context = new MigrationContext(log, connection);
		for (PolymorphicConfiguration<? extends MigrationProcessor> config : processors) {
			SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY.getInstance(config).doMigration(context, log, connection);
			log.checkErrors();
		}
	}

	/** What the upgrade of the model compares with: the types concerned, as they were at the last start. */
	static List<String> model(PooledConnection connection) throws SQLException {
		return model(connection, "Kind|KindValue|ValueType|DocumentKind|Document|DocumentValue");
	}

	/** As {@link #model(PooledConnection)}, for the types with the given names, separated by <code>|</code>. */
	static List<String> model(PooledConnection connection, String names) throws SQLException {
		String model = DBProperties.getProperty(connection, DBProperties.GLOBAL_PROPERTY, DynamicModelService.APPLICATION_MODEL_PROPERTY);
		String module = model.substring(model.indexOf("<module name=\"scriniarius\">")).replaceAll(" (abstract|final)=\"false\"", "")
			// A migration writes an interface as what it is to the engine, an abstract class.
			.replaceAll("<interface( name=\"[^\"]*\")", "<class$1 abstract=\"true\"").replace("</interface>", "</class>");
		Matcher types = Pattern.compile("(?s)<(class|enum) name=\"(" + names + ")\"[^>]*>.*?</\\1>")
			.matcher(module.substring(0, module.indexOf("</module>")));
		// The order of the elements does not matter, and a type without a generalization has TLObject.
		return types.results().map(MatchResult::group)
			.map(type -> Stream.of(type.split("(?=<)")).filter(element -> !element.contains("generalization")).sorted().toList().toString())
			.sorted().toList();
	}

	interface Check {
		void run(PooledConnection connection) throws Exception;
	}

	/** Nothing of what the check does is kept: the other tests need the model. */
	static void inFormer(Check check) throws Exception {
		ConnectionPool pool = KBUtils.getConnectionPool(PersistencyLayer.getKnowledgeBase());
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			check.run(connection);
		} finally {
			connection.rollback();
			pool.releaseWriteConnection(connection);
		}
	}

	static void execute(PooledConnection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.executeUpdate(sql);
		}
	}

	static List<String> rows(PooledConnection connection, String sql) throws SQLException {
		List<String> result = new ArrayList<>();
		try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
			while (rows.next()) {
				List<String> row = new ArrayList<>();
				for (int n = 1; n <= rows.getMetaData().getColumnCount(); n++) {
					row.add(rows.getString(n));
				}
				result.add(String.join(" | ", row.stream().map(String::valueOf).toList()));
			}
		}
		return result;
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestKindsMigration.class);
	}

}
