/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * The title of a document: the one a person has written, otherwise the one by the pattern of its kind, otherwise the
 * one of the language model.
 */
public class TestTitles extends BasicTestCase {

	/** What the model calls every document. */
	private static final String READ = "Your bill of this month";

	private static final String HOSTING = "Rechnung Webhosting 08/2026 – Example Hosting GmbH";

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("titles-test-user");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		FilingFixture.kinds();
	}

	/** The documents of a series are called alike, whatever title the model gives them. */
	public void testByThePattern() {
		assertEquals(HOSTING, title(hosting()));
		assertEquals("Invoice Webhosting 08/2026 – Example Hosting GmbH", eval(Locale.ENGLISH, "d -> label($d)", hosting()));
		assertEquals("Bescheid Grundsteuer 2021 – Beispielstadt", title(read("Official notice", "Grundsteuer", "2021-01-01", "2021-12-31", "Beispielstadt")));
		assertEquals("Auszug Girokonto 12345 03/2026 – Example Bank",
			title(read("Statement", "Girokonto 12345", "2026-03-01", "2026-03-31", "Example Bank")));
		assertEquals("Gehaltsabrechnung 03/2026 – Example GmbH",
			title(read("Payslip", "Gehalt", "2026-03-01", "2026-03-31", "Example GmbH")));
		assertEquals("Standmitteilung Lebensversicherung 12345 2025 – Example Life",
			title(read("Insurance statement", "Lebensversicherung 12345", "2025-01-01", "2025-12-31", "Example Life")));
	}

	/** A value that is missing takes the separator before it along. */
	public void testMissingValues() {
		assertEquals("Rechnung Waschmaschine – Example Elektro", title(read("Invoice", "Waschmaschine", null, null, "Example Elektro")));
		assertEquals("Rechnung Strom 2021", title(read("Invoice", "Strom", "2021-01-01", "2021-12-31", null)));
		assertEquals("Rechnung Strom", title(read("Invoice", "Strom", null, null, null)));
	}

	/** Without a kind, a pattern or a subject the pattern asks for, the title of the model is shown. */
	public void testTitleOfTheModel() {
		assertEquals(READ, title(read(null, "Strom", null, null, "Example Power")));
		assertEquals(READ, title(read("Letter", "Strom", null, null, "Example Power")));
		for (String none : List.of("", "null", "x".repeat(101))) {
			TLObject document = read("Invoice", none, "2021-01-01", "2021-12-31", "Example Power");
			assertEquals(READ, title(document));
			assertNull(document.tValueByName("subject"));
		}
		assertEquals("x".repeat(100), read("Invoice", "x".repeat(100), null, null, null).tValueByName("subject"));
	}

	/** Everything but the placeholders is taken as it is. */
	public void testPatterns() {
		TLObject document = read("Invoice", "A$1 \\ (b)", null, null, "Example Power Inc.");
		assertPattern(document, "{kind} {subject} {period} – {correspondent}", "Rechnung A$1 \\ (b) – Example Power Inc.");
		assertPattern(document, "{correspondent} {period}", "Example Power Inc.");
		assertPattern(document, "{period} – {subject}", "A$1 \\ (b)");
		assertPattern(document, "{period}, {period} – {subject}", "A$1 \\ (b)");
		assertPattern(document, "{subject} ({period}) – {kind}", "A$1 \\ (b) – Rechnung");
		assertPattern(document, "({period}) {kind}", "Rechnung");
		assertPattern(document, "{kind} ({period}, {correspondent})", "Rechnung (Example Power Inc.)");
		assertPattern(document, "{kind} ({correspondent}, {period})", "Rechnung (Example Power Inc.)");
		assertPattern(document, "{kind}: {period}/{correspondent}", "Rechnung/Example Power Inc.");
		assertPattern(document, "No. 1 [x] {date} {kind}", "No. 1 [x] {date} Rechnung");
		for (String none : new String[] { null, "", " ", "{period}" }) {
			assertPattern(document, none, READ);
		}
	}

	private void assertPattern(TLObject document, String pattern, String expected) {
		change("d -> pattern -> $d.get(`scriniarius:Document#kind`).set(`scriniarius:Kind#titlePattern`, $pattern)", document, pattern);
		assertEquals(expected, title(document));
	}

	/** The period as text: years, a month, or its first and last month. */
	public void testPeriod() {
		assertEquals("2021", period("2021-01-01", "2021-12-31"));
		assertEquals("2020–2021", period("2020-01-01", "2021-12-31"));
		assertEquals("08/2026", period("2026-08-01", "2026-08-31"));
		assertEquals("08/2026", period("2026-08-03", "2026-08-03"));
		assertEquals("04/2024–03/2025", period("2024-04-01", "2025-03-31"));
		assertEquals("01/2021–11/2021", period("2021-01-01", "2021-11-30"));
		assertEquals("03/2026", period("01.03.2026", "31.03.2026"));
		assertNull(period("2021-01-01", null));
		assertNull(period(null, "2021-12-31"));
		assertNull(period("2021-01-01", "null"));
		assertNull(period("2021-01-01", "in December"));
		assertNull(period("2021-12-31", "2021-01-01"));
	}

	/** A period that cannot be read is none, and nobody is told. */
	public void testUnreadablePeriod() {
		TLObject document = read("Invoice", "Strom", "in January", "2021-12-31", "Example Power");
		assertNull(document.tValueByName("period"));
		assertNull(document.tValueByName("filingMessage"));
		assertEquals("Rechnung Strom – Example Power", title(document));
	}

	/** The model sees what the earlier documents of a sender are about, but not those of another area. */
	public void testEarlierSubjects() {
		Map<String, Integer> subjects = Map.of("Webhosting", 3, "Domain", 2, "Beratung", 1);
		subjects.forEach((subject, times) -> documents(FilingFixture.area(), "Example Hosting GmbH", subject, times.intValue()));
		documents(FilingFixture.area("Other"), "Example Hosting GmbH", "Secret", 4);
		documents(FilingFixture.area(), "Another One", "Unrelated", 1);

		hosting();

		String asked = ScriptedProvider.requests().get(1).messages().toString();
		assertTrue(asked, asked.contains("- Example Hosting GmbH\n  Subjects of its documents: \"Webhosting\", \"Domain\", \"Beratung\""));
		assertFalse(asked, asked.contains("Secret") || asked.contains("Unrelated"));
		assertFalse("The beginning is the same for all documents.", ScriptedProvider.requests().get(1).systemPrompt().contains("Webhosting\""));

		for (int n = 10; n < 21; n++) {
			documents(FilingFixture.area(), "Example Hosting GmbH", "Matter " + n, 1);
		}
		hosting();
		asked = ScriptedProvider.requests().get(1).messages().toString();
		String line = asked.lines().filter(entry -> entry.contains("Subjects of its documents")).findFirst().orElseThrow();
		assertEquals(line, 10 * 2, line.chars().filter(c -> c == '"').count());
		assertTrue(line, line.contains("Subjects of its documents: \"Webhosting\", "));
	}

	/** Only a limited number of the documents of a sender is looked at, the last ones. */
	public void testLimitOfEarlierDocuments() {
		documents(FilingFixture.area(), "Example Hosting GmbH", "Old", 1);
		documents(FilingFixture.area(), "Example Hosting GmbH", "New", 3);
		Object sender = eval(Locale.ENGLISH, "all(`scriniarius:Correspondent`).singleElement()");
		assertEquals(List.of("New"), subjects(sender, 3));
		assertEquals(List.of("New", "Old"), subjects(sender, 4));
	}

	private Object subjects(Object sender, int limit) {
		return FilingFixture.eval(_user, "sender -> limit -> scriniariusSubjects($sender, $limit, null)", sender, Integer.valueOf(limit));
	}

	/** Read again, a document does not find its own former subject among the known ones. */
	public void testReadAgain() {
		TLObject document = hosting();
		write(document, "Written");
		change("d -> $d.set(`scriniarius:Document#subject`, 'Wrong')", document);

		read(document, "Invoice", "Webhosting", "2026-08-01", "2026-08-31", "Example Hosting GmbH");

		assertFalse(ScriptedProvider.requests().get(1).messages().toString().contains("Wrong"));
		assertEquals("What a person has written is replaced.", HOSTING, title(document));
	}

	/** A title nobody has written follows whatever it is made of. */
	public void testFollows() {
		TLObject document = hosting();
		TLObject written = hosting();
		write(written, "Written");

		change("d -> $d.set(`scriniarius:Document#subject`, 'Domain')", document);
		assertEquals("Rechnung Domain 08/2026 – Example Hosting GmbH", title(document));
		change("d -> $d.set(`scriniarius:Document#period`, '2026')", document);
		assertEquals("Rechnung Domain 2026 – Example Hosting GmbH", title(document));
		change("all(`scriniarius:Correspondent`).singleElement().set(`scriniarius:Correspondent#name`, 'Example')");
		assertEquals("Rechnung Domain 2026 – Example", title(document));
		change("scriniariusKindNamed('Invoice').set(`scriniarius:Kind#titlePattern`, '{correspondent}: {subject}')");
		assertEquals("Example: Domain", title(document));
		change("d -> $d.set(`scriniarius:Document#kind`, scriniariusKindNamed('Payslip'))", document);
		assertEquals("Gehaltsabrechnung 2026 – Example", title(document));
		change("d -> $d.set(`scriniarius:Document#kind`, null)", document);
		assertEquals(READ, title(document));

		assertEquals("Written", title(written));
		write(written, null);
		assertEquals("Example: Webhosting", title(written));
	}

	/** An empty title is accepted if there is another one, and refused otherwise. */
	public void testEmptied() {
		TLObject added = document("Scan");
		assertEquals("Not read yet.", "Scan", title(added));
		try {
			write(added, null);
		} catch (RuntimeException ex) {
			HistoryUtils.updateSessionRevision();
			assertEquals("Scan", title(added));
			change("d -> $d.set(`scriniarius:Document#readTitle`, 'Read')", added);
			write(added, null);
			assertEquals("Read", title(added));
			return;
		}
		fail("A document has a title.");
	}

	/** A renamed file gives the document a title, unless only the date in the name is another one. */
	public void testRenamedFile() {
		TLObject document = hosting();
		String name = HOSTING.replace('/', '_');

		rename(document, "2026-09-02 " + name);
		assertEquals("2026-09-02", date(document));
		assertCalculated(document);
		rename(document, name);
		assertCalculated(document);
		// The file manager has shown it with a number, beside another document of the same name.
		rename(document, "2026-09-03 " + name + " (2)");
		assertEquals("2026-09-03", date(document));
		assertCalculated(document);

		rename(document, "2026-09-03 " + name + " (2)");
		assertEquals(name + " (2)", title(document));
		rename(document, "2026-09-04 Written");
		change("d -> $d.set(`scriniarius:Document#subject`, 'Domain')", document);
		assertEquals("Written", title(document));
	}

	/** With a pattern of the user that has the correspondent in front, too. */
	public void testRenamedFileWithOwnPattern() {
		TLObject document = read("Invoice", "Webhosting", "2026-08-01", "2026-08-31", "Example/Hosting");
		FilingFixture.change(_user, "scriniariusFileNamePatternSet('{date} {correspondent} - {title}')");
		try {
			change("d -> $d.set(`scriniarius:Document#documentDate`, today())", document);
			rename(document, "2026-09-02 Example_Hosting - Rechnung Webhosting 08_2026 – Example_Hosting");
			assertEquals("2026-09-02", date(document));
			assertNull(document.tValueByName("writtenTitle"));
		} finally {
			FilingFixture.change(_user, "scriniariusFileNamePatternSet(null)");
		}
	}

	/** What the title of a document without a date begins with is still taken from it when it is the date of the new name. */
	public void testDateInTheTitle() {
		TLObject document = document("2026-09-01 Letter");
		rename(document, "2026-09-02 Letter");
		assertEquals("Letter", title(document));
		assertEquals("2026-09-02", date(document));
	}

	private void assertCalculated(TLObject document) {
		assertNull(document.tValueByName("writtenTitle"));
		assertEquals(HOSTING, title(document));
	}

	/** The search finds a calculated title. */
	public void testSearch() {
		change("scriniariusKindNamed('Invoice').set(`scriniarius:Kind#titlePattern`, 'Quarzkieselgur {subject}')");
		hosting();
		FilingFixture.awaitIndex();
		assertEquals(List.of("Quarzkieselgur Webhosting"),
			eval(Locale.GERMAN, "area -> scriniariusSearch($area, 'Quarzkieselgur', 5).map(d -> label($d))", FilingFixture.area()));
		assertEquals("The title of the model is not shown.", List.of(),
			eval(Locale.GERMAN, "area -> scriniariusSearch($area, 'month', 5).map(d -> label($d))", FilingFixture.area()));
	}

	/** Deleted and restored, a document has the title it had, and a calculated one still follows. */
	public void testDeletedAndRestored() {
		TLObject calculated = hosting();
		write(hosting(), "Written");
		change("all(`scriniarius:Document`).delete()");
		assertEquals(List.of(HOSTING, "Written"), names("area -> scriniariusDeletedDocuments($area, 10)", "DeletedDocument"));
		assertFalse(calculated.tValid());

		change("area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10).firstElement())", FilingFixture.area());

		assertEquals(List.of(HOSTING, "Written"), names("area -> all(`scriniarius:Document`)", "Document"));
		change("all(`scriniarius:Document`).foreach(d -> $d.set(`scriniarius:Document#subject`, 'Domain'))");
		assertEquals(List.of("Rechnung Domain 08/2026 – Example Hosting GmbH", "Written"), names("area -> all(`scriniarius:Document`)", "Document"));
	}

	private List<String> names(String documents, String type) {
		List<String> result = new ArrayList<>();
		for (Object name : (Collection<?>) eval(Locale.GERMAN, "area -> (" + documents + ")($area).map(d -> $d.get(`scriniarius:" + type + "#name`)).toList()",
			FilingFixture.area())) {
			result.add((String) name);
		}
		Collections.sort(result);
		return result;
	}

	/** Assigned from its stored text in another area, a document keeps what a person has entered. */
	public void testMoved() {
		TLObject document = hosting();
		change("d -> $d..set(`scriniarius:Document#subject`, 'Domain')..set(`scriniarius:Document#period`, '2026')", document);
		TLObject written = hosting();
		write(written, "Written");

		for (TLObject moved : List.of(document, written)) {
			FilingFixture.change(_user, "d -> area -> scriniariusMove($d, $area)", moved, FilingFixture.area("Of " + title(moved)));
			HistoryUtils.updateSessionRevision();
			file(moved, "scriniariusReadStored", "Invoice", "Another", "2020-01-01", "2020-12-31", "Example Hosting GmbH");
		}
		assertEquals("Rechnung Domain 2026 – Example Hosting GmbH", title(document));
		assertTrue(ScriptedProvider.requests().get(0).messages().toString().contains("Title: Written\n"));
		assertEquals("Written", title(written));
		assertEquals("Webhosting", written.tValueByName("subject"));
	}

	private TLObject hosting() {
		return read("Invoice", "Webhosting", "2026-08-01", "2026-08-31", "Example Hosting GmbH");
	}

	private TLObject read(String kind, String subject, String from, String until, String sender) {
		return read(document("Scan"), kind, subject, from, until, sender);
	}

	private TLObject read(TLObject document, String kind, String subject, String from, String until, String sender) {
		return file(document, "scriniariusRead", kind, subject, from, until, sender);
	}

	private TLObject file(TLObject document, String read, String kind, String subject, String from, String until, String sender) {
		String description = "{\"readable\": true, \"title\": \"" + READ + "\", \"kind\": " + json(kind) + ", \"sender\": " + json(sender)
			+ ", \"periodFrom\": " + json(from) + ", \"periodUntil\": " + json(until) + ", \"numbers\": [], \"text\": \"Some text\"}";
		String assignment = "{\"correspondent\": " + json(sender) + ", \"subject\": " + json(subject) + ", \"tags\": [], \"persons\": []}";
		ScriptedProvider.install((request, turn) -> Reply.text(!request.tools().isEmpty() ? "It is decided."
			: request.messages().toString().contains("It is decided.") ? assignment : description));
		Object reading = TLContextManager.inPersonContext(_user, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(Locale.ENGLISH);
			return FilingFixture.runHere("d -> " + read + "($d)", document);
		});
		FilingFixture.change(_user, "d -> reading -> scriniariusFile($d, $reading)", document, reading);
		HistoryUtils.updateSessionRevision();
		return document;
	}

	private static String json(String value) {
		return value == null ? "null" : "\"" + value.replace("\\", "\\\\") + "\"";
	}

	private TLObject document(String title) {
		TLObject result = (TLObject) FilingFixture.change(_user, """
			area -> title -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, $title)
			  ..set(`scriniarius:Document#file`, binary(name: "scan.txt", data: "Some text", contentType: "text/plain", encoding: "utf-8"))
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)""", FilingFixture.area(), title);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	/** Adds documents of a sender about the same matter. */
	private void documents(TLObject area, String sender, String subject, int number) {
		change("""
			area -> sender -> subject -> number -> {
			  all = all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#area`) == $area && label($c) == $sender);
			  correspondent = if($all.isEmpty(), new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $sender), $all.firstElement());
			  count(0, $number).foreach(n -> new(`scriniarius:Document`)
			    ..set(`scriniarius:Document#area`, $area)
			    ..set(`scriniarius:Document#name`, "Earlier")
			    ..set(`scriniarius:Document#correspondent`, $correspondent)
			    ..set(`scriniarius:Document#subject`, $subject)
			    ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`));
			}""", area, sender, subject, Integer.valueOf(number));
	}

	private void write(TLObject document, String title) {
		change("d -> title -> $d.set(`scriniarius:Document#name`, $title)", document, title);
	}

	private void rename(TLObject document, String name) {
		// In the language the title was shown in.
		TLContextManager.inPersonContext(_user, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(Locale.GERMAN);
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				FilingFixture.runHere("d -> name -> scriniariusRename($d, $name)", document, name);
				tx.commit();
			}
			return null;
		});
		HistoryUtils.updateSessionRevision();
	}

	private String date(TLObject document) {
		return (String) eval(Locale.GERMAN, "d -> dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`))", document);
	}

	private String title(TLObject document) {
		return (String) eval(Locale.GERMAN, "d -> $d.get(`scriniarius:Document#name`)", document);
	}

	private String period(String from, String until) {
		return (String) eval(Locale.GERMAN, "from -> until -> scriniariusPeriod($from, $until)", from, until);
	}

	private Object eval(Locale language, String script, Object... arguments) {
		return TLContextManager.inPersonContext(_user, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(language);
			return FilingFixture.evalHere(script, arguments);
		});
	}

	private Object change(String script, Object... arguments) {
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestTitles.class);
	}
}
