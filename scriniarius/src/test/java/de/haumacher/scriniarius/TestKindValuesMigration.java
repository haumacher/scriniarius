/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.TestKindsMigration.*;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.knowledge.service.HistoryUtils;

/**
 * The migration that gives the kinds of documents their values ({@code Values_of_kinds.migration.xml}).
 *
 * <p>
 * The values of a new installation are taken for the expected ones: those of the migration have to be the same.
 * </p>
 */
public class TestKindValuesMigration extends BasicTestCase {

	private static final String CURRENT = "9223372036854775807";

	private static final String OF_NAME = " IN (SELECT IDENTIFIER FROM META_ATTRIBUTE WHERE NAME = '%s')";

	/** Everything that is stored of the values of the kinds but their identifiers, in their order. */
	private static final String VALUES = "SELECT CAST(k.\"VALUE\" AS VARCHAR), l.SORT_ORDER, l.SOURCE_TYPE, l.DEST_TYPE, a.NAME, t.OBJECT_TYPE, t.LANG,"
		+ " t.\"VALUE\", y.SOURCE_TYPE, y.DEST_TYPE, y.SORT_ORDER, e.NAME, l.REV_MAX - o.REV_MAX, l.REV_MIN - o.REV_MIN, y.REV_MIN - o.REV_MIN, t.REV_MIN - o.REV_MIN"
		+ " FROM HAS_STRUCTURE_CHILD l"
		+ " JOIN I18N_ATTRIBUTE_STORAGE k ON k.OBJECT_ID = l.SOURCE_ID AND k.LANG = 'en' AND k.META_ATTRIBUTE_ID" + OF_NAME.formatted("name")
		+ " JOIN GENERIC_OBJECT o ON o.IDENTIFIER = l.DEST_ID AND o.T_TYPE_ID = (SELECT IDENTIFIER FROM META_ELEMENT WHERE NAME = 'KindValue' AND REV_MAX = " + CURRENT + ")"
		+ " LEFT JOIN I18N_ATTRIBUTE_STORAGE t ON t.OBJECT_ID = o.IDENTIFIER"
		+ " LEFT JOIN META_ATTRIBUTE a ON a.IDENTIFIER = t.META_ATTRIBUTE_ID"
		+ " LEFT JOIN HAS_WRAPPER_ATT_VALUE y ON y.SOURCE_ID = o.IDENTIFIER AND y.META_ATTRIBUTE_ID" + OF_NAME.formatted("type")
		+ " LEFT JOIN FAST_LIST_ELT e ON e.IDENTIFIER = y.DEST_ID"
		+ " WHERE l.META_ATTRIBUTE_ID" + OF_NAME.formatted("values") + " AND l.REV_MAX = " + CURRENT
		+ " ORDER BY 1, 2, 5, 7";

	/** All documents in all revisions. */
	private static final String DOCUMENTS = "SELECT * FROM GENERIC_OBJECT WHERE T_TYPE_ID = (SELECT IDENTIFIER FROM META_ELEMENT WHERE NAME = 'Document'"
		+ " AND REV_MAX = " + CURRENT + " AND MODULE_ID = (SELECT IDENTIFIER FROM TL_MODULE WHERE NAME = 'scriniarius')) ORDER BY 2, 3";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
		FilingFixture.kinds();
	}

	/** The kinds get the values of a new installation. No document changes, and a repetition changes nothing. */
	public void testFormerDatabase() throws Exception {
		FilingFixture.documents(List.of(Map.of("title", "Kept")));
		// A later migration has made it an attribute, see TestInvoicePayments.
		FilingFixture.change(FilingFixture.root(), "all(`scriniarius:Kind`).delete()");
		FilingFixture.formerKinds();
		HistoryUtils.updateSessionRevision();
		inFormer(connection -> {
			List<String> values = values(connection);
			assertEquals("Name and explanation in two languages.", 19 * 4, values.size());
			// There is nothing to do. The model is written as a migration does.
			migrate(connection);
			assertEquals(values, values(connection));
			List<String> model = model(connection);

			former(connection);
			assertFalse(model.equals(model(connection)));
			List<String> documents = rows(connection, DOCUMENTS);
			assertFalse(documents.isEmpty());

			for (int time = 0; time < 2; time++) {
				migrate(connection);
				assertEquals(values, values(connection));
				assertEquals("The upgrade of the model finds no difference.", model, model(connection));
				assertEquals(documents, rows(connection, DOCUMENTS));
			}
		});
	}

	/** A kind with another name gets no values, one that has values keeps them. */
	public void testOwnKinds() throws Exception {
		FilingFixture.change(FilingFixture.root(), """
			none -> {
			  all(`scriniarius:KindValue`).filter(v -> $v.container() != scriniariusKindNamed("Payslip")).delete();
			  scriniariusKindNamed("Invoice").set(`scriniarius:Kind#name`, "Bill"@en);
			  own = scriniariusKindNamed("Statement");
			  $own.set(`scriniarius:Kind#values`, [new(`scriniarius:KindValue`, $own)..set(`scriniarius:KindValue#name`, "Mine"@en)
			    ..set(`scriniarius:KindValue#type`, `scriniarius:ValueType#text`)]);
			}""", (Object) null);
		HistoryUtils.updateSessionRevision();

		inFormer(connection -> {
			List<String> before = values(connection);
			migrate(connection);
			List<String> after = values(connection);
			assertEquals(List.of(), after.stream().filter(row -> row.startsWith("Bill | ")).toList());
			assertEquals(1, after.stream().filter(row -> row.startsWith("Statement | ")).count());
			assertTrue(after.containsAll(before));
			assertEquals(before.size() + (7 + 5 + 1) * 4, after.size());
		});
	}

	private static List<String> values(PooledConnection connection) throws SQLException {
		return rows(connection, VALUES);
	}

	private static void migrate(PooledConnection connection) {
		TestKindsMigration.run(connection, migration("Values_of_kinds").getProcessors());
	}

	/** Makes a former database of this one: no kind has values, and no document. */
	static void former(PooledConnection connection) throws Exception {
		String objects = " IN (SELECT IDENTIFIER FROM GENERIC_OBJECT WHERE T_TYPE_ID IN (SELECT IDENTIFIER FROM META_ELEMENT WHERE NAME IN ('KindValue', 'DocumentValue')))";
		execute(connection, "DELETE FROM I18N_ATTRIBUTE_STORAGE WHERE OBJECT_ID" + objects);
		execute(connection, "DELETE FROM FLEX_DATA WHERE IDENTIFIER" + objects);
		execute(connection, "DELETE FROM HAS_STRUCTURE_CHILD WHERE DEST_ID" + objects);
		execute(connection, "DELETE FROM HAS_WRAPPER_ATT_VALUE WHERE SOURCE_ID" + objects);
		execute(connection, "DELETE FROM HAS_WRAPPER_DELETE_REFERER WHERE SOURCE_ID" + objects);
		execute(connection, "DELETE FROM GENERIC_OBJECT WHERE IDENTIFIER" + objects);
		TestKindsMigration.run(connection, processors("<delete-reference name=\"scriniarius:Document#values\"/><delete-reference name=\"scriniarius:Kind#values\"/>"
			+ "<delete-class name=\"scriniarius:DocumentValue\"/><delete-class name=\"scriniarius:KindValue\"/>"
			+ "<delete-enumeration name=\"scriniarius:ValueType\"/>"));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestKindValuesMigration.class);
	}

}
