/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.ConnectionPoolRegistry;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * What needs a few documents finds the right ones, and lets the database select them
 * ({@code DocumentQueries} and the functions, views and tools using it).
 */
public class TestDocumentQueries extends BasicTestCase {

	/** More documents than any answer in these tests has. */
	private static final int MANY = 130;

	private Person _anna;

	private Person _ben;

	private TLObject _shared;

	private TLObject _annas;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("query-test-anna");
		_ben = FilingFixture.account("query-test-ben");
		FilingFixture.clearArchive();
		_shared = FilingFixture.area();
		_annas = FilingFixture.area("Home of Anna", _anna);
		for (TLObject area : List.of(_shared, _annas)) {
			FilingFixture.dossiers(area, List.of("Home", "Work"));
		}
	}

	// Inbox

	/** The inbox has the documents of the area in no dossier, as far as the user may see them. */
	public void testInbox() {
		document(_shared, "Loose");
		document(_shared, "Filed", "Home");
		document(_shared, "Filed twice", "Home", "Work");
		document(_annas, "Loose of Anna");
		document(_annas, "Filed of Anna", "Home");

		assertEquals(Set.of("Loose"), names(_anna, "scriniariusInbox($area)", _shared));
		assertEquals(Set.of("Loose of Anna"), names(_anna, "scriniariusInbox($area)", _annas));
		assertEquals(Set.of("Loose"), names(_ben, "scriniariusInbox($area)", _shared));
		assertEquals("Ben has no access.", Set.of(), names(_ben, "scriniariusInbox($area)", _annas));
		assertEquals("The administrator sees all, also in a background run.", Set.of("Loose of Anna"),
			names(FilingFixture.root(), "scriniariusInbox($area)", _annas));
		assertEquals("Without an area, there is nothing.", List.of(), FilingFixture.eval(_anna, "scriniariusInbox(null)"));
	}

	/** Other links of a document do not count as a dossier, nor does their absence. */
	public void testInboxLooksAtDossiersOnly() {
		FilingFixture.tags(List.of("energy"));
		FilingFixture.correspondents(List.of("Power Ltd."));
		FilingFixture.documents(List.of(
			Map.of("title", "Loose", "correspondent", "Power Ltd.", "tags", List.of("energy")),
			Map.of("title", "Filed", "correspondent", "Power Ltd.", "tags", List.of("energy"), "dossiers", List.of("Home"))));
		document(_shared, "Bare");
		document(_shared, "Bare but filed", "Home");

		assertEquals(Set.of("Loose", "Bare"), names(_anna, "scriniariusInbox($area)", _shared));
	}

	/** The inbox follows a document that enters or leaves its dossiers. */
	public void testInboxFollowsChanges() {
		TLObject document = document(_shared, "Wandering", "Home", "Work");
		assertEquals(Set.of(), names(_anna, "scriniariusInbox($area)", _shared));

		file(document, "Work");
		assertEquals(Set.of(), names(_anna, "scriniariusInbox($area)", _shared));
		file(document);
		assertEquals(Set.of("Wandering"), names(_anna, "scriniariusInbox($area)", _shared));
		file(document, "Home");
		assertEquals(Set.of(), names(_anna, "scriniariusInbox($area)", _shared));

		FilingFixture.change(_anna, "area -> $area.get(`scriniarius:Area#dossiers`).delete()", _shared);
		assertEquals("Its dossier is deleted.", Set.of("Wandering"), names(_anna, "scriniariusInbox($area)", _shared));

		FilingFixture.change(_anna, "document -> area -> $document.set(`scriniarius:Document#area`, $area)", document, _annas);
		assertEquals(Set.of(), names(_anna, "scriniariusInbox($area)", _shared));
		assertEquals(Set.of("Wandering"), names(_anna, "scriniariusInbox($area)", _annas));
	}

	/**
	 * In a transaction, what no longer belongs to the inbox is left out at once; what comes into it is
	 * there after the commit, as with <code>all(...)</code>.
	 */
	public void testInboxInTransaction() {
		TLObject loose = document(_shared, "Loose");
		TLObject deleted = document(_shared, "Deleted");
		TLObject moved = document(_shared, "Moved");
		TLObject filed = document(_shared, "Filed", "Home");

		Object inTransaction = FilingFixture.change(_anna, """
			area -> other -> loose -> deleted -> moved -> filed -> {
			  $loose.set(`scriniarius:Document#dossiers`, $filed.get(`scriniarius:Document#dossiers`));
			  $deleted.delete();
			  $moved.set(`scriniarius:Document#area`, $other);
			  $filed.set(`scriniarius:Document#dossiers`, []);
			  new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, "New");
			  scriniariusInbox($area).map(d -> $d.get(`scriniarius:Document#name`));
			}""", _shared, _annas, loose, deleted, moved, filed);

		assertFalse("What left the inbox: " + inTransaction, ((Collection<?>) inTransaction).stream()
			.anyMatch(name -> Set.of("Loose", "Deleted", "Moved").contains(name)));
		assertEquals(Set.of("New", "Filed"), names(_anna, "scriniariusInbox($area)", _shared));
	}

	// Dates

	/** Any one of the four dates counts, today does, and a past one does not. */
	public void testDatesAhead() {
		List<String> dates = List.of("dueDate", "cancellationDate", "expiryDate", "keepUntil");
		for (String date : dates) {
			dated(_shared, date + " tomorrow", Map.of(date, 1));
			dated(_shared, date + " today", Map.of(date, 0));
			dated(_shared, date + " yesterday", Map.of(date, -1));
		}
		dated(_shared, "past and ahead", Map.of("dueDate", -30, "keepUntil", 3000));
		dated(_shared, "two ahead", Map.of("dueDate", 3, "expiryDate", 5));
		dated(_shared, "all past", Map.of("dueDate", -400, "cancellationDate", -3, "expiryDate", -2, "keepUntil", -1));
		dated(_shared, "none", Map.of());
		dated(_annas, "of Anna", Map.of("dueDate", 1));

		Set<String> expected = new HashSet<>(Set.of("past and ahead", "two ahead"));
		for (String date : dates) {
			expected.add(date + " tomorrow");
			expected.add(date + " today");
		}
		assertEquals(expected, names(_anna, "scriniariusDatesAhead($area, today())", _shared));
		assertEquals("The same as those with a next date.", expected, names(_anna,
			"$area.get(`scriniarius:Area#documents`).filter(d -> $d.get(`scriniarius:Document#nextDate`) != null)", _shared));
		assertEquals("Each document once.", Double.valueOf(expected.size()),
			FilingFixture.eval(_anna, "area -> scriniariusDatesAhead($area, today()).size()", _shared));
		assertEquals(Set.of("of Anna"), names(_anna, "scriniariusDatesAhead($area, today())", _annas));
		assertEquals("Ben has no access.", Set.of(), names(_ben, "scriniariusDatesAhead($area, today())", _annas));
	}

	/** Former values of a document do not count, whatever its history. */
	public void testFormerValues() {
		dated(_shared, "Paid", Map.of("dueDate", 5));
		dated(_shared, "Postponed", Map.of("dueDate", -5));
		dated(_shared, "Moved", Map.of("dueDate", 5));
		String dates = "scriniariusDatesAhead($area, today())";
		assertEquals(Set.of("Paid", "Moved"), names(_anna, dates, _shared));

		String named = "all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == '%s').singleElement()";
		FilingFixture.change(_anna, named.formatted("Paid") + ".set(`scriniarius:Document#dueDate`, null)");
		FilingFixture.change(_anna, named.formatted("Postponed")
			+ ".set(`scriniarius:Document#dueDate`, today().toSystemCalendar().withDayAdded(5).toDate())");
		FilingFixture.change(_anna, "area -> " + named.formatted("Moved")
			+ "..set(`scriniarius:Document#dossiers`, [])..set(`scriniarius:Document#area`, $area)", _annas);

		assertEquals(Set.of("Postponed"), names(_anna, dates, _shared));
		assertEquals(Set.of("Moved"), names(_anna, dates, _annas));
		assertEquals(Set.of("Moved"), names(_anna, "scriniariusInbox($area)", _annas));
		assertEquals(Set.of(), names(_anna, "scriniariusInbox($area)", _shared));
	}

	/** The other questions tell nothing about an area the user has no access to either. */
	public void testNothingAboutForeignAreas() {
		TLObject secret = document(_annas, "Secret");
		FilingFixture.change(_anna, "document -> $document.set(`scriniarius:Document#fingerprint`, 'abc')", secret);
		String same = "scriniariusWithFingerprint($area, 'abc')";
		assertEquals(Set.of("Secret"), names(_anna, same, _annas));
		assertEquals(Set.of(), names(_anna, same, _shared));
		assertEquals(Set.of(), names(_ben, same, _annas));
		assertEquals(Set.of(), names(_ben, "scriniariusAddedSince($area, today())", _annas));
		assertEquals(Double.valueOf(1), FilingFixture.eval(_anna, "area -> scriniariusDocumentCount($area, 10)", _annas));
		assertEquals(Double.valueOf(0), FilingFixture.eval(_ben, "area -> scriniariusDocumentCount($area, 10)", _annas));
	}

	// Filing

	/**
	 * A correspondent used recently comes before one used two years ago, and that one is as good as
	 * never used: among those, the name decides.
	 */
	public void testFilingContextForgetsAfterAYear() throws SQLException {
		String never = "A never used, with a name of some length Ltd.";
		String recently = "Y used recently, with a name of some length Ltd.";
		String longAgo = "Z used long ago, with a name of some length Ltd.";
		FilingFixture.correspondents(List.of(never, recently, longAgo));
		FilingFixture.documents(List.of(Map.of("title", "Old", "correspondent", longAgo)));
		twoYearsAgo();
		FilingFixture.documents(List.of(Map.of("title", "Recent", "correspondent", recently)));

		// Room for one correspondent, then for two.
		assertListed(110, List.of(recently), List.of(never, longAgo));
		assertListed(160, List.of(recently, never), List.of(longAgo));
	}

	private void assertListed(int budget, List<String> listed, List<String> missing) {
		List<String> lines = List.of(FilingFixture.filingContext(_anna, budget).split("\n"));
		for (String name : listed) {
			assertTrue(name + " is listed: " + lines, lines.contains(name));
		}
		for (String name : missing) {
			assertFalse(name + " is not: " + lines, lines.contains(name));
		}
	}

	/** Documents are found by the time they were added, that time included. */
	public void testAddedSince() {
		document(_shared, "Before");
		FilingFixture.pause();
		TLObject second = document(_shared, "Then");
		FilingFixture.pause();
		document(_shared, "After");
		document(_annas, "Elsewhere");

		assertEquals(Set.of("Then", "After"), names(_anna,
			"scriniariusAddedSince($area, $argument.get(`scriniarius:Document#added`))", _shared, second));
	}

	// The database selects

	/** No statement answers all documents where only some are needed. */
	public void testDatabaseSelects() throws SQLException {
		FilingFixture.correspondents(List.of("Power Ltd.", "Other Ltd."));
		List<Map<String, Object>> documents = new ArrayList<>();
		for (int n = 0; n < MANY; n++) {
			documents.add(Map.of("title", "Filed " + n, "dossiers", List.of("Work"), "correspondent", "Other Ltd."));
		}
		FilingFixture.documents(documents);
		twoYearsAgo();
		FilingFixture.documents(List.of(Map.of("title", "Earlier", "dossiers", List.of("Home"), "correspondent", "Power Ltd.")));
		TLObject loose = document(_shared, "Loose");
		dated(_shared, "Dated", Map.of("dueDate", 1));

		assertTrue("The measure notices a statement answering all documents.", MANY <= largestAnswer(
			"area -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#area`) == $area)"
				+ ".filter(d -> $d.get(`scriniarius:Document#fingerprint`) == 'x')", _shared).rows());

		// Not the inbox: for it, the database answers all documents until engine ticket #31015 is fixed.
		assertFew("area -> scriniariusDatesAhead($area, today())", _shared);
		assertFew("area -> scriniariusAddedSince($area, scriniariusStartOfYesterday(now()))", _shared);
		assertFew("area -> scriniariusFilingContext($area, 12000)", _shared);
		assertFew("area -> scriniariusExisting($area, binary(name: 'x.pdf', data: 'x', contentType: 'text/plain', encoding: 'utf-8'))",
			_shared);
		assertFew("area -> scriniariusAreaInUse($area)", _shared);
		assertFew("""
			document -> {
			  scriniariusFile($document, { "title": "Bill", "kind": "invoice", "correspondent": "Power Ltd.", "numbers": [{"label": "Bill", "number": "4711"}],
			    "tags": [], "persons": [], "dossiers": ["Home"] });
			}""", loose);
	}

	/** Beyond a hundred documents, their number is not counted to say that an area is in use. */
	public void testAreaInUse() {
		document(_shared, "One");
		document(_shared, "Two");
		String reason = "area -> scriniariusAreaInUse($area).localize('en')";
		assertContains("documents (2) or dossiers (2)", text(reason, _shared));

		List<Map<String, Object>> documents = new ArrayList<>();
		for (int n = 0; n < MANY; n++) {
			documents.add(Map.of("title", "Document " + n));
		}
		FilingFixture.documents(documents);
		assertContains("documents (> 100) or dossiers (2)", text(reason, _shared));

		// What a transaction deletes does not keep the area, however much it is.
		FilingFixture.change(FilingFixture.root(), """
			area -> {
			  $area.get(`scriniarius:Area#documents`).delete();
			  $area.get(`scriniarius:Area#dossiers`).delete();
			  $area.delete();
			}""", _shared);
		assertEquals(Double.valueOf(1), FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:Area`).size()"));
	}

	private static String text(String script, Object... arguments) {
		return String.valueOf(FilingFixture.eval(FilingFixture.root(), script, arguments));
	}

	private void assertFew(String script, TLObject argument) throws SQLException {
		Statistics largest = largestAnswer(script, argument);
		assertTrue(script + " reads " + largest, largest.rows() < MANY);
	}

	/** The number of rows a statement answered at most. */
	private record Statistics(int rows, String sql) {
		// Pure data.
	}

	/**
	 * Evaluates the script, and tells the statement that answered the most rows.
	 *
	 * @implNote H2 keeps the statistics for the whole database, so the search index must have read
	 *           the documents before. Switching the statistics on starts them over.
	 */
	private Statistics largestAnswer(String script, TLObject argument) throws SQLException {
		FilingFixture.awaitIndex();
		ConnectionPool pool = ConnectionPoolRegistry.getDefaultConnectionPool();
		PooledConnection connection = pool.borrowWriteConnection();
		try (Statement statement = connection.createStatement()) {
			statement.execute("SET QUERY_STATISTICS FALSE");
			statement.execute("SET QUERY_STATISTICS TRUE");
			FilingFixture.change(_anna, script, argument);
			try (ResultSet result = statement.executeQuery("SELECT MAX_ROW_COUNT, SQL_STATEMENT"
				+ " FROM INFORMATION_SCHEMA.QUERY_STATISTICS ORDER BY MAX_ROW_COUNT DESC LIMIT 1")) {
				assertTrue(result.next());
				return new Statistics(result.getInt(1), result.getString(2));
			} finally {
				statement.execute("SET QUERY_STATISTICS FALSE");
			}
		} finally {
			pool.releaseWriteConnection(connection);
		}
	}

	// Helpers

	/** Makes everything that was committed so far two years older, the time the documents were added included. */
	private static void twoYearsAgo() throws SQLException {
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Document`).foreach(d -> $d.set(`scriniarius:Document#addedBefore`,
			  $d.get(`scriniarius:Document#addedBefore`).toSystemCalendar().withYearAdded(-2).toDate()))""");
		long present = HistoryUtils.getLastRevision().getCommitNumber();
		ConnectionPool pool = ConnectionPoolRegistry.getDefaultConnectionPool();
		PooledConnection connection = pool.borrowWriteConnection();
		try (Statement statement = connection.createStatement()) {
			long twoYears = 2 * 366 * 24 * 60 * 60 * 1000L;
			statement.executeUpdate("UPDATE \"REVISION\" SET \"date\" = \"date\" - " + twoYears + " WHERE \"rev\" <= " + present);
			connection.commit();
		} finally {
			pool.releaseWriteConnection(connection);
		}
	}

	/** Creates a document in the given dossiers. */
	private TLObject document(TLObject area, String name, String... dossiers) {
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(), """
			area -> name -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, $name)""", area, name);
		if (dossiers.length > 0) {
			file(document, dossiers);
		}
		return document;
	}

	/** Puts a document into the given dossiers and no other. */
	private static void file(TLObject document, String... dossiers) {
		FilingFixture.change(FilingFixture.root(), """
			document -> names -> $document.set(`scriniarius:Document#dossiers`,
			  $document.get(`scriniarius:Document#area`).get(`scriniarius:Area#dossiers`)
			    .filter(d -> $names.containsElement($d.get(`scriniarius:Dossier#name`))))""", document, Arrays.asList(dossiers));
	}

	/** Creates a document with dates, each given by its number of days from today. */
	private void dated(TLObject area, String name, Map<String, Integer> dates) {
		Map<String, Object> days = new HashMap<>(dates);
		FilingFixture.change(FilingFixture.root(), """
			document -> days -> {
			  day = name -> if($days[$name] == null, null, today().toSystemCalendar().withDayAdded($days[$name]).toDate());
			  $document.set(`scriniarius:Document#dueDate`, $day("dueDate"));
			  $document.set(`scriniarius:Document#cancellationDate`, $day("cancellationDate"));
			  $document.set(`scriniarius:Document#expiryDate`, $day("expiryDate"));
			  $document.set(`scriniarius:Document#keepUntil`, $day("keepUntil"));
			}""", document(area, name, "Home"), days);
	}

	/** The names of the documents the expression finds in the area, for the given account. */
	private static Set<String> names(Person account, String expression, TLObject area, Object... argument) {
		Collection<?> names = (Collection<?>) FilingFixture.eval(account, "area -> argument -> " + expression
			+ ".map(d -> $d.get(`scriniarius:Document#name`))", area, argument.length == 0 ? null : argument[0]);
		Set<String> result = new HashSet<>();
		names.forEach(name -> result.add((String) name));
		return result;
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestDocumentQueries.class);
	}

}
