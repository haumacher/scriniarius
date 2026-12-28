/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * What the lists of documents show on a phone: which documents, in which order, and the texts of an
 * entry.
 */
public class TestDocumentEntries extends BasicTestCase {

	private Person _user;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("entries-test-user");
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
	}

	/** The inbox, the dossiers, the correspondents and the tags show the oldest document first, whatever the order given or that of adding them. */
	public void testOldestFirst() {
		documents("Middle", "Late", "Early");
		dated("Middle", "2025-06-30");
		dated("Late", "2026-01-02");
		dated("Early", "2019-12-31");
		for (String list : List.of("inbox", "dossier", "correspondent", "tag")) {
			assertEquals(List.of("Early", "Middle", "Late"), entries(list, 10, "Late", "Early", "Middle"));
		}
	}

	/** Documents without a date come last, and are the first the limit leaves out; those of the same date keep their order. */
	public void testWithoutDate() {
		documents("None", "B", "A", "Early", "Nothing");
		dated("B", "2026-03-01");
		dated("A", "2026-03-01");
		dated("Early", "2026-02-28");
		for (String list : List.of("inbox", "dossier", "correspondent", "tag")) {
			assertEquals(List.of("Early", "B", "A", "None", "Nothing"), entries(list, 10, "None", "B", "Early", "Nothing", "A"));
			assertEquals(List.of("Early", "A", "B"), entries(list, 3, "None", "A", "B", "Nothing", "Early"));
		}
	}

	/** The page "Dates" shows the nearest date first. */
	public void testNearestDateFirst() {
		documents("Later", "Soon", "Today", "Between");
		dueIn("Later", 40);
		dueIn("Soon", 1);
		dueIn("Today", 0);
		dueIn("Between", 7);

		assertEquals(List.of("Today", "Soon", "Between", "Later"), entries("dates", 10, "Later", "Soon", "Today", "Between"));
	}

	/** With "Just added", the document added last comes first, whatever its date; the limit leaves out the earliest. */
	public void testLastAddedFirst() {
		documents("First", "Second", "Third");
		dated("First", "2026-03-01");
		dated("Third", "2019-12-31");

		assertEquals(List.of("Third", "Second", "First"), entries("added", 10, "Second", "First", "Third"));
		assertEquals(List.of("Third", "Second"), entries("added", 2, "First", "Second", "Third"));
	}

	/** The search keeps the order of the hits. */
	public void testOrderOfTheHits() {
		documents("A", "B", "C");

		assertEquals(List.of("B", "A", "C"), entries("search", 10, "B", "A", "C"));
	}

	/** The limit leaves out the end of the ordered documents, not of the given ones. */
	public void testLimit() {
		documents("A", "B", "C");
		dated("A", "2026-03-03");
		dated("B", "2026-03-02");
		dated("C", "2026-03-01");

		assertEquals(List.of("C", "B"), entries("inbox", 2, "A", "B", "C"));
		assertEquals(List.of("C", "B", "A"), entries("inbox", 3, "A", "B", "C"));
		assertEquals(List.of("A", "B"), entries("search", 2, "A", "B", "C"));
	}

	/** The views can be loaded: the application does so only in a narrow window. */
	public void testViews() throws Exception {
		for (String view : List.of("document-entries", "deadline-entries", "document-list", "document-table", "first-steps", "search", "deadlines", "inbox", "dossiers", "correspondents", "correspondent", "tags", "tag")) {
			assertNotNull(ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + "scriniarius/" + view + ".view.xml"));
		}
	}

	/** Without documents, there are no entries. */
	public void testNoDocuments() {
		for (String list : List.of("inbox", "added", "dossier", "correspondent", "tag", "dates", "search")) {
			assertEquals(List.of(), entries(list, 200));
		}
	}

	/** Before a page has computed its documents, there are no entries either. */
	public void testNothingComputed() {
		for (String list : List.of("inbox", "added", "dossier", "correspondent", "tag", "dates", "search")) {
			assertEquals(List.of(), new ArrayList<>((List<?>) FilingFixture.eval(_user,
				"list -> scriniariusEntries(null, $list, 200).map(d -> $d)", list)));
		}
	}

	/** The pages "Dates" and "Inbox" as their views compute them: a date in the past is no entry, the limit keeps the nearest. */
	public void testEntriesOfThePages() {
		documents("Past", "Far", "Near", "Undated");
		dueIn("Past", -1);
		dueIn("Far", 300);
		dueIn("Near", 2);
		dated("Past", "2026-01-03");
		dated("Far", "2026-01-02");
		dated("Near", "2026-01-01");

		String titles = ".map(d -> $d.get(`scriniarius:Document#name`))";
		assertEquals(List.of("Near", "Far"), new ArrayList<>((List<?>) FilingFixture.eval(_user,
			"area -> scriniariusEntries(scriniariusDatesAhead($area, today()), \"dates\", 200)" + titles, _area)));
		assertEquals(List.of("Near"), new ArrayList<>((List<?>) FilingFixture.eval(_user,
			"area -> scriniariusEntries(scriniariusDatesAhead($area, today()), \"dates\", 1)" + titles, _area)));
		assertEquals(List.of("Near", "Far", "Past", "Undated"), new ArrayList<>((List<?>) FilingFixture.eval(_user,
			"area -> scriniariusEntries(scriniariusInbox($area), \"inbox\", 200)" + titles, _area)));
	}

	/** Date and correspondent, in the format of the language; a missing one leaves no separator. */
	public void testLine() {
		FilingFixture.correspondents(List.of("Stadtwerke"));

		assertEquals("05.11.2026 · Stadtwerke", line(Locale.GERMAN, "Stadtwerke", true));
		assertEquals("Nov 5, 2026 · Stadtwerke", line(Locale.ENGLISH, "Stadtwerke", true));
		assertEquals("Stadtwerke", line(Locale.GERMAN, "Stadtwerke", false));
		assertEquals("05.11.2026", line(Locale.GERMAN, null, true));
		assertEquals("", line(Locale.GERMAN, null, false));
	}

	/** The amount with its currency, in the format of the language; nothing for a currency alone. */
	public void testAmount() {
		assertEquals("1.234,50 EUR", amount(Locale.GERMAN, Double.valueOf(1234.5), "EUR"));
		assertEquals("1,234.50 EUR", amount(Locale.ENGLISH, Double.valueOf(1234.5), "EUR"));
		assertEquals("12,00", amount(Locale.GERMAN, Double.valueOf(12), null));
		assertEquals("12,00", amount(Locale.GERMAN, Double.valueOf(12), " "));
		assertEquals("0,00 EUR", amount(Locale.GERMAN, Double.valueOf(0), "EUR"));
		assertEquals("-3,20 EUR", amount(Locale.GERMAN, Double.valueOf(-3.2), "EUR"));
		assertNull(amount(Locale.GERMAN, null, "EUR"));
		assertNull(amount(Locale.GERMAN, null, null));
	}

	/** The titles of the entries for the documents with the given titles, given in this order. */
	private List<?> entries(String list, int limit, String... titles) {
		return new ArrayList<>((List<?>) FilingFixture.eval(_user, """
			titles -> list -> limit -> {
			  documents = $titles.map(title -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $title).singleElement());
			  scriniariusEntries($documents, $list, $limit).map(d -> $d.get(`scriniarius:Document#name`));
			}""", List.of(titles), list, Integer.valueOf(limit)));
	}

	private Object line(Locale language, String correspondent, boolean dated) {
		return inLanguage(language, """
			area -> correspondent -> dated -> {
			  document = new(`scriniarius:Document`, transient: true);
			  $document.set(`scriniarius:Document#correspondent`, all(`scriniarius:Correspondent`)
			    .filter(c -> $c.get(`scriniarius:Correspondent#name`) == $correspondent).firstElement());
			  scriniariusEntryLine($document, if($dated, dateFormat("yyyy-MM-dd").parse("2026-11-05"), null));
			}""", _area, correspondent, Boolean.valueOf(dated));
	}

	private Object amount(Locale language, Double amount, String currency) {
		return inLanguage(language, """
			amount -> currency -> scriniariusAmount(new(`scriniarius:Document`, transient: true)
			  ..set(`scriniarius:Document#amount`, $amount)
			  ..set(`scriniarius:Document#currency`, $currency))""", amount, currency);
	}

	private Object inLanguage(Locale language, String script, Object... arguments) {
		return TLContextManager.inPersonContext(_user, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(language);
			return FilingFixture.evalHere(script, arguments);
		});
	}

	/** Adds documents one after the other. */
	private void documents(String... titles) {
		for (String title : titles) {
			FilingFixture.change(_user, """
				area -> title -> new(`scriniarius:Document`)
				  ..set(`scriniarius:Document#area`, $area)
				  ..set(`scriniarius:Document#name`, $title)""", _area, title);
			FilingFixture.pause();
		}
	}

	private void dated(String title, String date) {
		FilingFixture.change(_user, """
			title -> date -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $title).singleElement()
			  .set(`scriniarius:Document#documentDate`, dateFormat("yyyy-MM-dd").parse($date))""", title, date);
	}

	private void dueIn(String title, int days) {
		FilingFixture.change(_user, """
			title -> days -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $title).singleElement()
			  .set(`scriniarius:Document#dueDate`, today().toSystemCalendar().withDayAdded($days).toDate())""", title, Integer.valueOf(days));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestDocumentEntries.class);
	}

}
