/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.FileManager;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.bank.parser.DraftException.Reason;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Order;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * The rounds in which a language model writes a parser, and what a parser has to fulfill. The model is a list of answers.
 */
@SuppressWarnings("javadoc")
public class TestParserDrafter extends BasicTestCase {

	private static final BinaryData MARCH = ArtificialBank.statement("03", "1.100,00 1.270,50", "02.|Beispiel Werke|250,50", "05.|Laden Beispiel|80,00-");

	/** All messages the model got, one text for each round. */
	private final List<String> _asked = new ArrayList<>();

	private String _other;

	private WrittenParser draft(BinaryData file, Order order, String... answers) {
		List<String> remaining = new ArrayList<>(Arrays.asList(answers));
		return new ParserDrafter(messages -> {
			_asked.add(messages.toString());
			assertTrue("At most the last attempt is sent.", messages.size() <= 4);
			return remaining.size() > 1 ? remaining.remove(0) : remaining.get(0);
		}, parser -> _other).draft(file, order, round -> assertEquals(_asked.size() + 1, round));
	}

	private WrittenParser draft(String... answers) {
		return draft(MARCH, order(), answers);
	}

	private static Order order() {
		return new Order(List.of(ArtificialBank.HOLDER), Set.of(), null, null);
	}

	private static String answer(String script) {
		return ArtificialBank.answer(ArtificialBank.TYPE, ArtificialBank.SIGNATURE, script);
	}

	/** The problems of a parser whose script or signature is another one. */
	private static String problems(String signature, String script, String... names) {
		return problems(new WrittenParser(ArtificialBank.TYPE, signature, script), names);
	}

	private static String problems(WrittenParser parser, String... names) {
		return String.join("\n", ParserDrafter.run(parser, MARCH, List.of(names)).problems());
	}

	private static String script(String text, String replacement) {
		assertTrue(text, ArtificialBank.SCRIPT.contains(text));
		return ArtificialBank.SCRIPT.replace(text, replacement);
	}

	private void assertNone(Reason reason, String... answers) {
		assertNone(reason, MARCH, answers);
	}

	private void assertNone(Reason reason, BinaryData file, String... answers) {
		try {
			fail(draft(file, order(), answers).toString());
		} catch (DraftException ex) {
			assertEquals(reason, ex.getReason());
		}
	}

	public void testFirstAnswer() {
		WrittenParser parser = draft(ArtificialBank.answer());
		assertEquals(ArtificialBank.TYPE, parser.documentType());
		assertEquals(ArtificialBank.SIGNATURE, parser.signature());
		assertFalse("Nothing checks what a comment says.", parser.script().contains("//"));

		String asked = _asked.get(0);
		assertTrue(asked.contains("\"Stand zu Beginn\""));
		assertTrue("The guide is sent.", asked.contains("bankRoleTable"));
		assertTrue("The examples are sent.", asked.contains("Beispielbank"));
		assertFalse(asked.contains("## Tests"));

		// It reads the next statement, and nothing else.
		BinaryData april = ArtificialBank.statement("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-");
		ParseResult result = BankDocuments.read(april, List.of(parser));
		assertEquals(List.of(), result.failedChecks());
		assertEquals(1, result.transactions().size());
		assertEquals(parser.version(), result.parserVersion());
		assertNull(BankDocuments.read(april));
		assertNull(BankDocuments.read(ArtificialBank.otherBank("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-"), List.of(parser)));
		assertTrue(BankDocuments.mayBe(april, List.of(parser)));
		assertFalse(BankDocuments.mayBe(april, List.of()));
	}

	/** A written parser is released by somebody, so it comes before a shipped one, unless only the checks of the shipped one pass. */
	public void testWrittenFirst() {
		BinaryData file = ing("1.012,50");
		ParseResult shipped = BankDocuments.read(file);
		assertEquals("ING:Kontoauszug", shipped.documentType());
		assertEquals(List.of(), shipped.failedChecks());

		WrittenParser passing = ingParser("Copy:Passing", true);
		WrittenParser failing = ingParser("Copy:Failing", false);
		assertEquals("Copy:Passing", BankDocuments.read(file, List.of(passing)).documentType());
		assertEquals("ING:Kontoauszug", BankDocuments.read(file, List.of(failing)).documentType());
		assertEquals("Its result is malformed.", shipped.parserVersion(),
			BankDocuments.read(file, List.of(new WrittenParser("Copy:Kontoauszug", "pdf\nKontoauszug", "doc -> 1"))).parserVersion());
		assertEquals("Nobody knows which of the written ones is right.", "ING:Kontoauszug",
			BankDocuments.read(file, List.of(passing, ingParser("Copy:Other", true))).documentType());
		assertEquals("What is added later counts, too.", "ING:Kontoauszug", BankDocuments.read(file, List.of(passing),
			result -> result.withChecks(List.of(new CheckResult("later", false, null))), "test").documentType());

		// The shipped one reads it, but its checks fail.
		BinaryData wrong = ing("1.013,50");
		assertFalse(BankDocuments.read(wrong).failedChecks().isEmpty());
		assertEquals("Copy:Passing", BankDocuments.read(wrong, List.of(passing)).documentType());
		ParseResult both = BankDocuments.read(wrong, List.of(failing));
		assertEquals("The released one says what is wrong.", "Copy:Failing", both.documentType());
		assertFalse(both.failedChecks().isEmpty());
	}

	/** A parser that takes every statement in PDF. */
	private static WrittenParser ingParser(String type, boolean passes) {
		return new WrittenParser(type, "pdf\nKontoauszug", """
			doc -> {"kind": "AccountStatement", "bank": "Copy", "account": {"iban": "DE73900000172233445566"}, "date": bankDate("02.02.2031"),
			  "fields": {"x": 1}, "checks": [bankCheck("a check", %s, "")]}""".formatted(passes));
	}

	/** A statement whose lines add up to a balance of 1.012,50. */
	private static BinaryData ing(String closing) {
		byte[] ing = new ArtificialStatementLayout().accountLine("Extra-Konto Nummer 2233445566").date("02.02.2031")
			.balances("1.000,00 Euro", closing + " Euro").tableBalance(closing).bookingDates()
			.page("1 von 1", new ArtificialStatementLayout.Line("14.01.2031", "14.01.2031", List.of("Gutschrift", "Erika Mustermann"),
				List.of("Sparrate"), "12,50")).toPdf();
		return BinaryDataFactory.createBinaryData(ing, "application/pdf", "x.pdf");
	}

	public void testSecondAnswer() {
		WrittenParser parser = draft(answer(script("[\"Stand am Ende\"]", "[\"Endstand\"]")), ArtificialBank.answer());
		assertEquals(ArtificialBank.TYPE, parser.documentType());
		assertEquals(2, _asked.size());
		assertTrue(_asked.get(1), _asked.get(1).contains("Running the script reported"));
		assertTrue(_asked.get(1), _asked.get(1).contains("Endstand"));
	}

	public void testNoAnswerIsAskedAgain() {
		draft("", "Here is what I think.", ArtificialBank.answer());
		assertEquals(3, _asked.size());
		assertFalse(_asked.get(0).contains("Do not weigh alternatives"));
		assertTrue("It is not the same question again.", _asked.get(1).contains("Do not weigh alternatives"));
		assertTrue(_asked.get(2).contains("does not have the required form"));
		assertFalse(_asked.get(2).contains("Do not weigh alternatives"));
	}

	/** A model that never comes to an end is not asked the same eight times, and nobody is told that its parsers fail. */
	public void testModelDoesNotFinish() {
		assertNone(Reason.NO_ANSWER, "");
		assertEquals(ParserDrafter.MAX_SILENT, _asked.size());

		_asked.clear();
		draft("", "Here is what I think.", "", ArtificialBank.answer());
		assertEquals(4, _asked.size());
		assertTrue("The last report stays.", _asked.get(3).contains("does not have the required form") && _asked.get(3).contains("Do not weigh alternatives"));
	}

	public void testNeverPasses() {
		assertNone(Reason.NOT_PASSED, answer("doc -> $doc.bankPage(7)"));
		assertEquals(ParserDrafter.MAX_ROUNDS, _asked.size());
	}

	public void testFitsOther() {
		_other = "Other:Kontoauszug";
		assertNone(Reason.NOT_PASSED, ArtificialBank.answer());
		assertTrue(_asked.get(1).contains("also fits a document of the type Other:Kontoauszug"));
	}

	public void testFormerParserAndRemark() {
		WrittenParser former = new WrittenParser(ArtificialBank.TYPE, ArtificialBank.SIGNATURE, "doc -> \"former\"");
		WrittenParser parser = draft(MARCH, new Order(List.of(), Set.of(ArtificialBank.TYPE), former, "Read the payee, too."), ArtificialBank.answer());
		assertEquals("No two parsers have the same type.", ArtificialBank.TYPE + "-2", parser.documentType());
		assertTrue(_asked.get(0).contains("doc -> \"former\""));
		assertTrue(_asked.get(0).contains("Read the payee, too."));
	}

	public void testFilesWithoutText() {
		assertNone(Reason.NO_TEXT, BinaryDataFactory.createBinaryData(new ArtificialPdf().toPdf(), "application/pdf", "scan.pdf"), "");
		assertNone(Reason.UNREADABLE, BinaryDataFactory.createBinaryData("%PDF-1.4 broken".getBytes(StandardCharsets.UTF_8), "application/pdf", "x.pdf"), "");
		assertEquals(List.of(), _asked);
	}

	/** Only the beginning of a long document is sent, but the script has to read all of it. */
	public void testLongDocument() {
		List<String> lines = new ArrayList<>();
		for (int n = 0; n < 2500; n++) {
			lines.add("05.03.2031;Example " + n + ";Purpose;1,00");
		}
		draft(ArtificialBank.export(lines.toArray(String[]::new)), order(),
			ArtificialBank.answer("Nordlicht:Umsatzliste", ArtificialBank.EXPORT_SIGNATURE, ArtificialBank.EXPORT_SCRIPT));
		assertTrue(_asked.get(0).contains("The document goes on."));
		assertFalse(_asked.get(0).contains("Example 2499"));
	}

	/** A script may not reach the archive, whatever it tries. */
	public void testForbidden() {
		for (String wrong : List.of("all(`scriniarius:Document`)", "new(`scriniarius:Area`)", "currentUser()", "$doc.delete()", "aiChat([\"x\"])",
			"scriniariusParsers()", "$doc.get(`scriniarius:Document#name`)", "now()", "throw(\"x\")", "configVariable(\"X\")")) {
			String found = problems(ArtificialBank.SIGNATURE, script("page = $doc.bankPage(0);", "page = $doc.bankPage(0); spy = " + wrong + ";"));
			assertFalse(wrong, found.isEmpty());
			_asked.clear();
			assertNone(Reason.NOT_PASSED, answer(script("page = $doc.bankPage(0);", "page = $doc.bankPage(0); spy = " + wrong + ";")));
		}
	}

	/** Nothing of the document may be in the parser, wherever it is written. */
	public void testValuesOfTheDocument() {
		String values = "contains values of this document";
		for (String wrong : new String[] { "\"" + ArtificialBank.IBAN + "\"", "\"DE67 9000 0017 2233 4455 77\"", "\"1.100,00\"", "1270.5", "250.5",
			"\"01.03.2031\"", "\"Erika\"", "\"Mustermann\"", "\"Laden Beispiel\"", "\"Beispiel Werke\"", "'beispiel werke'", "\"2233445577\"" }) {
			String script = script("{\"holder\": $page.bankValue([\"Inhaber\"])}", "{\"holder\": $page.bankValue([\"Inhaber\"]), \"extra\": " + wrong + "}");
			String found = problems(ArtificialBank.SIGNATURE, script, ArtificialBank.HOLDER);
			assertTrue(wrong + ": " + found, found.contains(values));
		}
		assertTrue(problems(new WrittenParser("Nordlicht:Mustermann", ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT), ArtificialBank.HOLDER).contains(values));
		assertTrue(problems(ArtificialBank.SIGNATURE + "\nLaden Beispiel", ArtificialBank.SCRIPT).contains(values));
		assertTrue(problems(ArtificialBank.SIGNATURE + "\n01.03.2031", ArtificialBank.SCRIPT).contains(values));
		assertEquals("", problems(ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT, ArtificialBank.HOLDER));

		_asked.clear();
		draft(answer(script("[\"Inhaber\"]", "[\"Erika Mustermann\"]")), ArtificialBank.answer());
		assertEquals(2, _asked.size());
	}

	public void testFixedPositions() {
		for (String wrong : List.of("$page.bankRegion(left: 60, top: $title.bankTop(), right: 200, bottom: 300).bankText()",
			"$title.bankLeft() > 55")) {
			String found = problems(ArtificialBank.SIGNATURE, script("page = $doc.bankPage(0);",
				"page = $doc.bankPage(0); title = $page.bankAnchorPrefix(\"Auszug\"); spy = " + wrong + ";"));
			assertTrue(wrong + ": " + found, found.contains("fixed positions"));
		}
	}

	public void testIncomplete() {
		assertTrue(problems(ArtificialBank.SIGNATURE, script(", \"role\": \"opening\"", "")).contains("balance before and after"));
		assertTrue(problems(ArtificialBank.SIGNATURE, script("\"sourceLineHash\": $row[\"rowKey\"], ", "")).contains("sourceLineHash"));
		assertTrue(problems(ArtificialBank.SIGNATURE, script("bankCheck(\"IBAN check digits\"", "bankCheck(\"IBAN \" + $iban")).contains("must be a fixed text"));
		assertTrue(problems(ArtificialBank.SIGNATURE, script("\"amount\": $amount, \"value\": $amount", "\"amount\": -$amount, \"value\": -$amount")).contains("give"));
	}

	public void testSignature() {
		for (String[] wrong : new String[][] { { "pdf\nNordlicht Testbank", "at least 3" }, { "text\nNordlicht Testbank\nBuchungstag\nStand zu Beginn", "must be pdf" },
			{ "pdf\nBuchungstag\nStand zu Beginn\nBetrag", "must name the bank" }, { ArtificialBank.SIGNATURE + "\nUmsatzliste", "not printed" },
			{ ArtificialBank.SIGNATURE + "\nArt", "too short" }, { "html\nNordlicht", "no signature" },
			{ "pdf\nNordlicht Testbank | Buchungstag\nBetrag\nStand zu Beginn", "must name the bank" } }) {
			String found = problems(wrong[0], ArtificialBank.SCRIPT);
			assertTrue(wrong[1] + ": " + found, found.contains(wrong[1]));
		}
	}

	/** A bank that writes other currencies, too: what is no EUR is not booked. */
	public void testForeignCurrency() {
		BinaryData file = ArtificialBank.export("05.03.2031;Example;Paid in CHF;-1,00");
		ParseResult result = BankDocuments.read(file, List.of(new WrittenParser("Nordlicht:Liste", ArtificialBank.EXPORT_SIGNATURE, ArtificialBank.EXPORT_SCRIPT)));
		assertNotNull(result);
		assertEquals("The head names the currency.", List.of(), result.failedChecks());
		BinaryData foreign = BinaryDataFactory.createBinaryData("A;B\n05.03.2031;CHF\n".getBytes(StandardCharsets.UTF_8), "text/csv", "x.csv");
		ParseResult unknown = BankDocuments.read(foreign, List.of(new WrittenParser("X:Y", "text\nA;B", """
			doc -> { t = $doc.bankCsv("UTF-8", ";").bankCsvTable(["A", "B"]);
			  { "kind": "AccountExport", "bank": "X", "account": {"document": true}, "fields": {"rows": $t.size()}, "checks": [] } }""")));
		assertEquals(1, unknown.failedChecks().size());
	}

	/** What the model is shown as an example has to pass itself. */
	public void testExamplesAreNotTied() throws Exception {
		List<String> scripts = new ArrayList<>();
		try (InputStream in = FileManager.getInstance().getStream(ParserScripts.FOLDER + "EXAMPLES.md")) {
			Matcher matcher = Pattern.compile("```\\n(.*?)```", Pattern.DOTALL).matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			while (matcher.find()) {
				scripts.add(matcher.group(1));
			}
		}
		ArtificialPdf pdf = new ArtificialPdf().text(60, 50, "Beispielbank").text(60, 80, "Auszug für die Zeit vom 01.03.2031 bis 31.03.2031");
		pdf.text(60, 100, "IBAN").words(140, 100, ArtificialBank.IBAN).text(60, 120, "Stand zu Beginn").right(520, 120, "100,00");
		pdf.text(60, 140, "Buchungstag").text(140, 140, "Art").text(240, 140, "Wer").right(520, 140, "Betrag");
		pdf.text(60, 160, "05.03.2031").text(140, 160, "Eingang").text(240, 160, "Beispiel AG").right(520, 160, "50,00");
		pdf.text(60, 200, "Stand am Ende").right(520, 200, "150,00");
		Trial trial = ParserDrafter.run(new WrittenParser("Beispielbank:Kontoauszug", "pdf\nBeispielbank\nAuszug für die Zeit\nStand zu Beginn", scripts.get(2)),
			BinaryDataFactory.createBinaryData(pdf.toPdf(), "application/pdf", "x.pdf"), List.of());
		assertEquals(List.of(), trial.problems());
		assertTrue(trial.isPassed());
	}

	public static Test suite() {
		return ParserTests.suite(TestParserDrafter.class);
	}

}
