/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.DraftException.Reason;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Draft;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Failure;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Order;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Problem;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Progress;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Sample;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Tries;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader.Form;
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

	/** What the model was asked before: what the documents are. */
	private final List<String> _sorted = new ArrayList<>();

	private List<String> _kinds = List.of("1: AccountStatement");

	/** What the rounds have told, and which kind before them. */
	private final List<String> _progress = new ArrayList<>();

	/** What a German user is told of each round. */
	private final List<String> _german = new ArrayList<>();

	private WrittenParser draft(BinaryData file, Order order, String... answers) {
		return draftOf(file, order, answers).parser();
	}

	/** Other documents a parser may fit. */
	private List<Sample> _archive = List.of();

	/** How many documents the model was shown, each time this has changed. */
	private final List<Integer> _shown = new ArrayList<>();

	private Tries tryOthers(WrittenParser parser, Collection<Sample> known) {
		List<Failure> failed = new ArrayList<>();
		int passed = 0;
		for (Sample sample : _archive) {
			if (!known.contains(sample) && BankDocuments.isRecognized(sample.file(), parser)) {
				List<Problem> problems = ParserDrafter.read(parser, sample.file(), ParserRequests::problems).problems();
				passed += problems.isEmpty() ? 1 : 0;
				if (!problems.isEmpty()) {
					failed.add(new Failure(sample, problems));
				}
			}
		}
		return new Tries(passed, failed);
	}

	private Draft draftOf(BinaryData file, Order order, String... answers) {
		List<String> remaining = new ArrayList<>(Arrays.asList(answers));
		return new ParserDrafter(messages -> {
			if (messages.toString().contains("You sort documents of banks.")) {
				_sorted.add(messages.toString());
				return _kinds.get(Math.min(_sorted.size(), _kinds.size()) - 1);
			}
			_asked.add(messages.toString());
			assertTrue("At most the last attempt is sent.", messages.size() <= 4);
			return remaining.size() > 1 ? remaining.remove(0) : remaining.get(0);
		}, parser -> _other, ParserRequests::problems, this::tryOthers).draft(file, order, new Progress() {
			@Override
			public void shown(int documents) {
				_shown.add(Integer.valueOf(documents));
			}

			@Override
			public void kind(DocumentKind kind) {
				_progress.add(kind.scriptName());
			}

			@Override
			public void round(int round) {
				assertEquals(_asked.size() + 1, round);
			}

			@Override
			public void tried(int round, WrittenParser parser, Collection<String> leftOut, List<ResKey> reasons) {
				assertTrue(leftOut.toString(), leftOut.isEmpty() ? _asked.size() == round || round < _asked.size() && reasons.isEmpty() : round <= _asked.size() && reasons.isEmpty());
				_german.add(reasons.stream().map(Resources.getInstance(Locale.GERMAN)::getString).collect(Collectors.joining(" ")));
				_progress.add((parser == null ? "nothing" : "parser") + (leftOut.isEmpty() ? "" : " without " + String.join(", ", leftOut)) + ": " + reasons.stream().map(Resources.getInstance(Locale.ENGLISH)::getString).collect(Collectors.joining(" ")));
			}
		});
	}

	private WrittenParser draft(String... answers) {
		return draft(MARCH, order(), answers);
	}

	private static Order order() {
		return new Order(List.of(ArtificialBank.HOLDER), Set.of(), null, null, List.of());
	}

	private static String answer(String script) {
		return ArtificialBank.answer(ArtificialBank.TYPE, ArtificialBank.SIGNATURE, script);
	}

	private static WrittenParser parser(String type, String signature, String script) {
		return new WrittenParser(type, DocumentKind.ACCOUNT_STATEMENT, signature, script);
	}

	/** The problems of a parser whose script or signature is another one. */
	private static String problems(String signature, String script, String... names) {
		return problems(parser(ArtificialBank.TYPE, signature, script), names);
	}

	/** The problems of a parser that returns a whole result. */
	private static String oldProblems(String text, String replacement) {
		assertTrue(text, ArtificialBank.OLD_SCRIPT.contains(text));
		return problems(new WrittenParser(ArtificialBank.TYPE, null, ArtificialBank.SIGNATURE, ArtificialBank.OLD_SCRIPT.replace(text, replacement)));
	}

	private static String problems(WrittenParser parser, String... names) {
		return String.join("\n", ParserDrafter.run(parser, MARCH, List.of(names), ParserRequests::problems).problems().stream().map(Problem::message).toList());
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
		assertTrue("The guide is sent.", asked.contains("bankRows(["));
		assertTrue("One example is sent.", asked.contains("Beispielbank") && asked.contains("closingBalance: $doc"));
		assertTrue(asked.contains("Mandatory: bank, to, openingBalance, closingBalance, lines."));
		for (String other : List.of("gross", "positions.", "bankCharges", "bankPage", "postings", "sourceLineHash", "snapshots")) {
			assertFalse("What this form does not need is not sent: " + other, asked.contains(other));
		}
		assertEquals("One question before.", 1, _sorted.size());
		assertFalse(_sorted.get(0).contains("bankRows"));
		assertEquals("[AccountStatement, parser: ]", _progress.toString());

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
			BankDocuments.read(file, List.of(new WrittenParser("Copy:Kontoauszug", null, "pdf\nKontoauszug", "doc -> 1"))).parserVersion());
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
		return new WrittenParser(type, null, "pdf\nKontoauszug", """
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
		WrittenParser parser = draft(answer(script("\"Stand am Ende\"", "\"Endstand\"")), ArtificialBank.answer());
		assertEquals(ArtificialBank.TYPE, parser.documentType());
		assertEquals(2, _asked.size());
		assertTrue(_asked.get(1), _asked.get(1).contains("- closingBalance: ERROR 'Endstand' is not printed"));
		assertTrue("What was right is said, too.", _asked.get(1).contains("- openingBalance: 1100.00"));
		assertEquals("parser: Not read correctly: Closing balance ('Endstand').", _progress.get(1));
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
		assertNone(Reason.NOT_PASSED, answer("doc -> { \"day\": $doc.bankPage(7) }"));
		assertEquals("Nothing gets better.", 1 + ParserDrafter.MAX_STUCK, _asked.size());
		assertTrue(_asked.get(1), _asked.get(1).contains("write one line for each entry"));
	}

	/** Three rounds without progress are the end, and the model is told what it has not tried. Each better round begins the count again. */
	public void testNoProgress() {
		String wrong = answer(script("\"Stand am Ende\"", "\"Endstand\""));
		assertNone(Reason.NOT_PASSED, wrong);
		assertEquals(1 + ParserDrafter.MAX_STUCK, _asked.size());
		assertFalse(_asked.get(1), _asked.get(1).contains("no better than an attempt before"));
		String advice = _asked.get(2);
		assertTrue(advice, advice.contains("This is no better than an attempt before. Do not give the same again.\n- closingBalance: the same expression as before; not tried yet: bankTextBeside, bankTextBelow, bankTextAfter, after, before, which\n"));
		assertFalse("What is right is not named.", advice.contains("- openingBalance: the same"));

		_asked.clear();
		String worse = answer(script("\"Stand am Ende\"", "\"Endstand\"").replace("\"Stand zu Beginn\"", "\"Anfangsstand\""));
		WrittenParser parser = draft(worse, worse, worse, wrong, wrong, worse, ArtificialBank.answer());
		assertNotNull(parser);
		assertEquals("The fourth round was better.", 7, _asked.size());

		_asked.clear();
		draft(wrong, wrong, answer(script("\"Stand am Ende\"", "\"Schluss\"")), ArtificialBank.answer());
		assertTrue(_asked.get(3), _asked.get(3).contains("- closingBalance: still wrong; not tried yet:"));
	}

	/** What the form does not need is left out by itself if the model does not find it, though it was told once what is wrong. */
	public void testUnreadEntryIsLeftOut() {
		String wrong = ArtificialBank.SCRIPT.replace("$doc.bankTextBeside(\"IBAN\")", "$doc.bankTextBeside(\"Inhaber\")") + "\naccountName: $name\nname: $doc.bankTextBeside(\"Nirgends\")\nlines.valueDay: $row[\"Art\"]";
		Draft draft = draftOf(MARCH, order(), answer(wrong));
		assertEquals("The model had its chance.", 2, _asked.size());
		assertEquals(Set.of("iban", "accountName", "lines.valueDay"), Set.copyOf(draft.leftOut()));
		assertEquals("Neither they nor what only they have used.", ArtificialBank.SCRIPT.lines().skip(1).filter(line -> !line.startsWith("iban")).toList(), draft.parser().script().lines().toList());
		assertTrue(_progress.toString(), _progress.get(1).startsWith("parser: Not read correctly: "));
		assertTrue(_progress.toString(), _progress.get(2).startsWith("parser without ") && _progress.get(2).endsWith(": "));
		assertEquals(3, _progress.size());
		assertTrue(ParserDrafter.run(draft.parser(), MARCH, List.of(), ParserRequests::problems).isPassed());

		// If it corrects them, nothing is left out.
		_asked.clear();
		_progress.clear();
		assertEquals(List.of(), List.copyOf(draftOf(MARCH, order(), answer(wrong), ArtificialBank.answer()).leftOut()));

		// What was nearly right is the result if nothing better comes.
		for (String later : new String[] { "", answer(script("\"Stand am Ende\"", "\"Endstand\"")) }) {
			_asked.clear();
			_progress.clear();
			String iban = ArtificialBank.SCRIPT.replace("$doc.bankTextBeside(\"IBAN\")", "$doc.bankTextBeside(\"Inhaber\")");
			assertEquals(List.of("iban"), List.copyOf(draftOf(MARCH, order(), answer(iban), later).leftOut()));
			assertEquals("parser without iban: ", _progress.get(_progress.size() - 1));
		}
	}

	/** An entry something is compared with is never left out, and neither is one that says what is booked. */
	public void testNeededEntryIsNotLeftOut() {
		// A day of the old balance says which lines are of the period.
		String opening = ArtificialBank.SCRIPT.replaceFirst("from: .*", "openingDay: \\$doc.bankTextBeside(\"Inhaber\")");
		for (String script : List.of(opening, ArtificialBank.SCRIPT + "\nlines.balance: $row[\"Wer\"]", script("$doc.bankRows([\"Buchungstag\", ", "$doc.bankRows([\"Tag\", "))) {
			_asked.clear();
			assertNone(Reason.NOT_PASSED, answer(script));
		}

		BinaryData file = income(TAXED);
		_kinds = List.of("1: Distribution");
		String script = ArtificialBank.INCOME_SCRIPT;
		for (String wrong : List.of("charges: $doc.bankCharges(\"Steuer\")", "price: $doc.bankTextBeside(\"Wertpapier\")", "quantity: $doc.bankTextBeside(\"Wertpapier\")",
			"reinvested: $doc.bankTextBeside(\"Wertpapier\")", "day: $doc.bankTextBeside(\"Wertpapier\")", "net: $doc.bankTextBeside(\"Wertpapier\")")) {
			String name = wrong.substring(0, wrong.indexOf(':'));
			String changed = script.lines().filter(line -> !line.startsWith(name + ":")).collect(Collectors.joining("\n")) + "\n" + wrong;
			_sorted.clear();
			_asked.clear();
			assertNone(Reason.NOT_PASSED, file, incomeAnswer(changed));
			assertTrue(wrong, _asked.get(1).contains("- " + name + ": ERROR"));
		}

		// Without taxes, the net amount is right also if nobody reads the charges.
		BinaryData untaxed = income("Bruttobetrag|20,00 EUR", "Auszahlungsbetrag|20,00 EUR");
		_sorted.clear();
		_asked.clear();
		assertNone(Reason.NOT_PASSED, untaxed, incomeAnswer(script.replaceFirst("charges: .*", "charges: \\$doc.bankCharges(\"Steuer\")")));
	}

	/** Which entries a parser can do without, of each form: each entry cannot be read once. */
	public void testEachEntryUnread() {
		assertOptional("iban lines.bookingText lines.counterparty", "AccountStatement", MARCH, ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT);
		assertOptional("portfolio security label iban", "Distribution", income(TAXED), ArtificialBank.INCOME_SIGNATURE, ArtificialBank.INCOME_SCRIPT);
		assertOptional("portfolio security label iban", "Purchase", ArtificialBank.purchase("03", "10", "50,00", "Kurswert|500,00 EUR", "Provision|4,00 EUR", "Zu Ihren Lasten|504,00 EUR"), ArtificialBank.PURCHASE_SIGNATURE, ArtificialBank.PURCHASE_SCRIPT);
		assertOptional("portfolio positions.name", "DepotStatement", ArtificialBank.holdings("03", "500,00", "10|Artificial Fund|XX000TEST010|50,00|500,00"), ArtificialBank.HOLDINGS_SIGNATURE, ArtificialBank.HOLDINGS_SCRIPT);
	}

	private void assertOptional(String expected, String kind, BinaryData file, String signature, String script) {
		_kinds = List.of("1: " + kind);
		List<String> optional = new ArrayList<>();
		for (String line : script.lines().filter(text -> !text.startsWith("//")).toList()) {
			String name = line.substring(0, line.indexOf(':'));
			_sorted.clear();
			_asked.clear();
			try {
				Draft draft = draftOf(file, order(), ArtificialBank.answer("Nordlicht:Beleg", signature, script.replace(line, name + ": nosuchfunction($doc)")));
				assertEquals(List.of(name), List.copyOf(draft.leftOut()));
				optional.add(name);
			} catch (DraftException ex) {
				assertEquals(name, Reason.NOT_PASSED, ex.getReason());
			}
		}
		assertEquals(kind, expected, String.join(" ", optional));
	}

	/** What the document is may be said behind a letter: the question has the beginning of each page. */
	public void testKindBehindALetter() {
		_kinds = List.of("1: None");
		assertNone(Reason.OTHER_KIND, OtherBanks.funds(), "");
		String question = _sorted.get(0);
		for (String part : List.of("Guten Tag, hier ist Ihr Bericht", "Vermögensbericht zum 30.06.2031", "Verlauf")) {
			assertTrue(part + " in " + question, question.contains(part));
		}
		assertTrue(question, question.length() < 12000);
	}

	/** The header of a column is no value, also if a line of the statement has the same word. Any other text of the lines is one. */
	public void testHeaderIsNoValue() {
		BinaryData file = ArtificialBank.statement("03", "1.100,00 1.270,50", "02.|Betrag|170,50");
		Trial trial = ParserDrafter.run(parser(ArtificialBank.TYPE, ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT), file, List.of(), ParserRequests::problems);
		assertTrue(trial.problems().toString(), trial.isPassed());
		assertTrue(trial.headers().toString(), trial.headers().contains("Betrag"));
		String title = ArtificialBank.SCRIPT.replaceFirst("bank: .*", "bank: \"Laden Beispiel\"");
		assertTrue(problems(ArtificialBank.SIGNATURE, title).contains("contains values of a document: 'Laden Beispiel'"));
	}

	public void testFitsOther() {
		_other = "Other:Kontoauszug";
		assertNone(Reason.NOT_PASSED, ArtificialBank.answer());
		assertTrue(_asked.get(1).contains("also fits a document of the type Other:Kontoauszug"));
	}

	public void testFormerParserAndRemark() {
		WrittenParser former = new WrittenParser(ArtificialBank.TYPE, null, ArtificialBank.SIGNATURE, "doc -> \"former\"");
		WrittenParser parser = draft(MARCH, new Order(List.of(), Set.of(ArtificialBank.TYPE), former, "Read the payee, too.", List.of()), ArtificialBank.answer());
		assertEquals("No two parsers have the same type.", ArtificialBank.TYPE + "-2", parser.documentType());
		assertTrue(_asked.get(0).contains("doc -> \"former\""));
		assertTrue("It returned something else.", _asked.get(0).contains("written in another form"));
		assertTrue(_asked.get(0).contains("Read the payee, too."));
		assertTrue(_sorted.get(0).contains("Read the payee, too."));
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
		_kinds = List.of("1: AccountExport");
		draft(ArtificialBank.export(lines.toArray(String[]::new)), order(),
			ArtificialBank.answer("Nordlicht:Umsatzliste", ArtificialBank.EXPORT_SIGNATURE, ArtificialBank.EXPORT_SCRIPT));
		assertTrue(_asked.get(0).contains("The document goes on."));
		assertFalse(_asked.get(0).contains("Example 2499"));
	}

	/** A script may not reach the archive, whatever it tries. */
	public void testForbidden() {
		for (String wrong : List.of("all(`scriniarius:Document`)", "new(`scriniarius:Area`)", "currentUser()", "$doc.delete()", "aiChat([\"x\"])",
			"scriniariusParsers()", "$doc.get(`scriniarius:Document#name`)", "now()", "throw(\"x\")", "configVariable(\"X\")")) {
			String script = ArtificialBank.SCRIPT + "\naccountName: " + wrong;
			assertFalse(wrong, problems(ArtificialBank.SIGNATURE, script).isEmpty() && ParserDrafter.run(parser(ArtificialBank.TYPE, ArtificialBank.SIGNATURE, script), MARCH, List.of(),
				ParserRequests::problems).isPassed());
			_asked.clear();
			WrittenParser parser = draft(answer(script));
			assertTrue(_asked.get(1), _asked.get(1).contains("accountName: ERROR"));
			assertEquals("The parser does without it.", ArtificialBank.SCRIPT.lines().skip(1).toList(), parser.script().strip().lines().toList());
		}
	}

	/** Nothing of the document may be in the parser, wherever it is written. */
	public void testValuesOfTheDocument() {
		String values = "contains values of a document";
		for (String wrong : new String[] { "\"" + ArtificialBank.IBAN + "\"", "\"DE67 9000 0017 2233 4455 77\"", "\"1.100,00\"", "1270.5", "250.5",
			"\"01.03.2031\"", "\"Erika\"", "\"Mustermann\"", "\"Laden Beispiel\"", "\"Beispiel Werke\"", "'beispiel werke'", "\"2233445577\"" }) {
			String script = ArtificialBank.SCRIPT + "\naccountName: " + wrong;
			String found = problems(ArtificialBank.SIGNATURE, script, ArtificialBank.HOLDER);
			assertTrue(wrong + ": " + found, found.contains(values));
		}
		assertTrue(problems(parser("Nordlicht:Mustermann", ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT), ArtificialBank.HOLDER).contains(values));
		assertTrue(problems(ArtificialBank.SIGNATURE + "\nLaden Beispiel", ArtificialBank.SCRIPT).contains(values));
		assertTrue(problems(ArtificialBank.SIGNATURE + "\n01.03.2031", ArtificialBank.SCRIPT).contains(values));
		assertEquals("", problems(ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT, ArtificialBank.HOLDER));

		_asked.clear();
		draft(answer(ArtificialBank.SCRIPT + "\naccountName: \"Erika Mustermann\""), ArtificialBank.answer());
		assertEquals(2, _asked.size());
	}

	public void testFixedPositions() {
		for (String wrong : List.of("$doc.bankPage(0).bankRegion(left: 60, top: 70, right: 200, bottom: 300).bankText()",
			"$doc.bankPage(0).bankAnchorPrefix(\"Auszug\").bankLeft() > 55 ? \"a\" : \"b\"")) {
			String found = problems(ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT + "\naccountName: " + wrong);
			assertTrue(wrong + ": " + found, found.contains("a fixed position in points: "));
		}
		assertTrue("It says which part of the script.", problems(ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT + "\naccountName: $doc.bankPage(0).bankRegion(left: 60).bankText()").contains("left: 60)"));
	}

	/** An entry that is made to fit is refused, whatever it gives: the checks would say nothing. */
	public void testConstructedEntries() {
		for (String[] wrong : new String[][] {
			{ "price", "round($gross / $quantity, 2)", "is calculated (round /)" },
			{ "price", "bankNumberIn($doc.bankTextBeside(\"Bestand\")) * 2", "is calculated (*)" },
			{ "net", "$gross - 1", "is calculated (-)" },
			{ "net", "-$gross", "is calculated (-)" },
			{ "gross", "[$net, 5].sum()", "is calculated (sum)" },
			{ "quantity", "1", "is a number of the script" },
			{ "quantity", "\"100\"", "is a number of the script" },
			{ "quantity", "$doc.bankHas(\"x\") ? $doc.bankTextBeside(\"Bestand\") : (1)", "is a number of the script" } }) {
			String script = ArtificialBank.INCOME_SCRIPT.replaceFirst("(?m)^" + wrong[0] + ": .*$", Matcher.quoteReplacement(wrong[0] + ": " + wrong[1]));
			String found = String.valueOf(constructed(DocumentKind.DISTRIBUTION, script));
			assertTrue(wrong[1] + ": " + found, found.startsWith("{" + wrong[0] + "=" + wrong[2]));
		}
		// What is no calculation: the index of a line, a minus or a digit in a text, a comparison.
		for (String right : List.of("$doc.bankTextBeside(\"Kurs 1 - 2\").bankLine(-1)", "bankNumberIn($doc.bankTextBeside(\"Kurs\"), -1)", "$doc.bankTextBeside([\"Kurs/Stück\"], lines: 2)",
			"bankNumberIn($gross) > 0 ? $gross : null")) {
			assertEquals(right, Map.of(), constructed(DocumentKind.DISTRIBUTION, ArtificialBank.INCOME_SCRIPT.replaceFirst("(?m)^price: .*$", Matcher.quoteReplacement("price: " + right))));
		}

		// One label for both amounts is right if there is no charge, but then the script has to look for one.
		String same = ArtificialBank.INCOME_SCRIPT.replaceFirst("(?m)^gross: .*$", "gross: \\$net");
		assertEquals(Map.of(), constructed(DocumentKind.DISTRIBUTION, same));
		String unseen = constructed(DocumentKind.DISTRIBUTION, same.replaceFirst("(?m)^charges: .*\n", "")).toString();
		assertTrue(unseen, unseen.startsWith("{gross=and net have the same expression"));

		String total = ArtificialBank.HOLDINGS_SCRIPT.replaceFirst("(?m)^total: .*$", "total: \\$positions[0][\"Wert\"]");
		assertTrue(total, constructed(DocumentKind.DEPOT_STATEMENT, total).toString().startsWith("{total=is taken from the positions"));
		assertEquals("A script of a former version calculates.", Map.of(), constructed(null, "doc -> 1 + 1"));

		// It does not pass though all its checks do, neither when it is written nor when it is released.
		_kinds = List.of("1: Distribution");
		String script = ArtificialBank.INCOME_SCRIPT.replaceFirst("(?m)^price: .*$", "price: round(bankNumberIn(\\$gross) / bankNumberIn(\\$quantity), 2)");
		assertNone(Reason.NOT_PASSED, income(TAXED), incomeAnswer(script));
		assertTrue(_asked.get(1), _asked.get(1).contains("- price is calculated (round /). Give it as it is printed"));
		WrittenParser parser = new WrittenParser("A:B", DocumentKind.DISTRIBUTION, ArtificialBank.INCOME_SIGNATURE, script);
		assertEquals(1, ParserDrafter.run(parser, income(TAXED), List.of(), ParserRequests::problems).problems().size());
	}

	private static Map<String, String> constructed(DocumentKind kind, String script) {
		return ScriptReview.constructed(new WrittenParser("A:B", kind, "pdf", script));
	}

	/** What a parser of a former version has to return besides what can be booked. */
	public void testOldParserIsIncomplete() {
		assertEquals("", oldProblems("page", "page"));
		assertTrue(oldProblems(", \"role\": \"opening\"", "").contains("balance before and after"));
		assertTrue(oldProblems("\"sourceLineHash\": $row[\"rowKey\"], ", "").contains("sourceLineHash"));
		assertTrue(oldProblems("bankCheck(\"IBAN check digits\"", "bankCheck(\"IBAN \" + $iban").contains("must be a fixed text"));
		assertTrue(oldProblems("\"amount\": $amount, \"value\": $amount", "\"amount\": -$amount, \"value\": -$amount").contains("give"));
	}

	/** What a form lacks is named by the entry, for the model and for a user. */
	public void testIncompleteForm() {
		assertNone(Reason.NOT_PASSED, answer(script("closingBalance: $doc.bankLineAmount(\"Stand am Ende\")\n", "")));
		assertEquals("parser: Not read correctly: Closing balance (missing).", _progress.get(1));
		assertTrue(_asked.get(1), _asked.get(1).contains("- closingBalance: ERROR missing"));

		assertTrue(problems(ArtificialBank.SIGNATURE, script("$row[\"Betrag\"]", "-bankNumberIn($row[\"Betrag\"])")).contains("opening balance + bookings = closing balance"));
		assertTrue("An unknown entry", problems(ArtificialBank.SIGNATURE, script("lines.bookingText", "lines.hash")).contains("'lines.hash' is no entry of this form"));
	}

	/** All that is wrong is said in one round, also if it has nothing to do with each other. */
	public void testAllErrorsInOneRound() {
		String wrong = ArtificialBank.SCRIPT.replace("\"IBAN\"", "\"Kontonummer\"").replace("$doc.bankLineAmount(\"Stand zu Beginn\")", "$doc.bankLineAmount(\"Stand zu Beginn\"")
			.replace("$doc.bankLineAmount(\"Stand am Ende\")", "$doc.bankTextBeside(\"Buchungstag\")").replace("$row[\"Betrag\"]", "$row[\"Summe\"]") + "\naccountName: \"Laden Beispiel\"";
		draft(ArtificialBank.answer(ArtificialBank.TYPE, "pdf\nBuchungstag\nBetrag", wrong), ArtificialBank.answer());
		assertEquals(2, _asked.size());
		String report = _asked.get(1).substring(_asked.get(1).indexOf("To correct:"));
		for (String part : List.of("at least 3 different lines", "must name the bank", "contains values of a document: 'Laden Beispiel'", "- iban: ERROR 'Kontonummer' is not printed",
			"- openingBalance: ERROR wrong expression: a bracket is not closed in $doc", "- closingBalance: ERROR no number in 'Art'", "lines.amount: ERROR all rows: the table has no header 'Summe'", "a $row has: Buchungstag, Art, Wer, Betrag", "1 | 2031-03-02 |")) {
			assertTrue(part + " in " + report, report.contains(part));
		}
		assertTrue(_progress.get(1), _progress.get(1).contains("Not read correctly: IBAN ('Kontonummer'), Opening balance, Closing balance ('Art'), Amount of a line ('Summe')."));
	}

	/** The author gets exact texts in English. A user is told in their language what is wrong, with what the document or the script has. */
	public void testReasonsForTheUser() {
		String wrong = ArtificialBank.SCRIPT.replace("\"IBAN\"", "\"Kontonummer\"").replace("$doc.bankLineAmount(\"Stand am Ende\")", "$doc.bankTextBeside(\"Buchungstag\")")
			.replace("lines.day: $row[\"Buchungstag\"]", "lines.day: $row[\"Wer\"]") + "\ntitle: \"x\"";
		draft(ArtificialBank.answer(ArtificialBank.TYPE, ArtificialBank.SIGNATURE + "\nListe der  Umsätze | Alle Umsätze", wrong),
			ArtificialBank.answer().replace("closingBalance: $doc.bankLineAmount(\"Stand am Ende\")\n", ""), ArtificialBank.answer());
		assertEquals(3, _asked.size());
		assertEquals("Der Parser erkennt das Dokument nicht, da diese Texte nicht an seinem Anfang stehen: 'Liste der  Umsätze | Alle Umsätze' Das Skript ist gescheitert: 'title'"
			+ " Nicht richtig gelesen: die IBAN ('Kontonummer'), der Endsaldo ('Art'), der Tag einer Zeile ('Beispiel Werke', 'Laden Beispiel').", _german.get(0));
		assertEquals("Nicht richtig gelesen: der Endsaldo (fehlt).", _german.get(1));
		assertTrue(_asked.get(1), _asked.get(1).contains("Liste der  Umsätze | Alle Umsätze") && _asked.get(1).contains("row 1: no day in the text: 'Beispiel Werke'"));
	}

	/** What does not depend on the document is said once, for the model and for a user. */
	public void testSaidOnce() {
		Order order = new Order(List.of(), Set.of(), null, null, List.of(new Sample(null, "April", ArtificialBank.statement("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-"))));
		_kinds = List.of("1: AccountStatement\n2: AccountStatement");
		draft(MARCH, order, ArtificialBank.answer(ArtificialBank.TYPE, "pdf\nBuchungstag\nBetrag\nStand zu Beginn",
			ArtificialBank.SCRIPT.replace("\"Buchungstag\", \"Art\"", "\"Tag\", \"Art\"") + "\naccountName: $doc.bankPage(0).bankRegion(left: 60).bankText()\ntitle: \"x\""), ArtificialBank.answer());
		String report = _asked.get(1);
		for (String once : List.of("must name the bank", "a fixed position in points", "'title' is no entry of this form", "no line has the headers")) {
			assertEquals(once + " in " + report, 2, report.split(java.util.regex.Pattern.quote(once), -1).length);
		}
		assertTrue(_progress.get(1), _progress.get(1).contains("names the bank"));
		assertFalse(_progress.get(1), _progress.get(1).contains("With document"));
	}

	/** A comment is not stored: it may say anything about the document, and no check reads it. */
	public void testComments() {
		WrittenParser parser = draft(answer(script("closingBalance:", "# The holder is " + ArtificialBank.HOLDER + "\nclosingBalance:") + "\n   # paid to Laden Beispiel"));
		assertEquals(1, _asked.size());
		assertFalse(parser.script(), parser.script().contains("#") || parser.script().contains("Laden Beispiel"));
		String text = "label: \"Statement\\n# 3\"";
		assertEquals("What is no comment stays.", text, ScriptReview.Source.of(text).text());
	}

	/** A bank may have the name of a person. It is no value of the document there, but everywhere else. */
	public void testBankNamedLikeThePerson() {
		BinaryData file = OtherBanks.pdf(OtherBanks.lines(new ArtificialPdf(), "Bankhaus Ostermoor", "Anna Ostermoor", "Seeweg 7", "Ihr Kauf", "Tag|04.03.2031", "Papier|XX000TEST010", "Zahl|4",
			"Wert|86,00 EUR", "Gebühr|2,00 EUR", "Gesamt|88,00 EUR"), "x.pdf");
		_kinds = List.of("1: Purchase");
		String script = """
			bank: "Bankhaus Ostermoor"
			isin: $doc.bankTextBeside("Papier")
			day: $doc.bankTextBeside("Tag")
			quantity: $doc.bankTextBeside("Zahl")
			gross: $doc.bankLineAmount("Wert")
			charges: $doc.bankCharges({"Gebühr": "fee"})
			net: $doc.bankLineAmount("Gesamt")""";
		String signature = "pdf\nBankhaus Ostermoor\nIhr Kauf\nGesamt";
		Order order = new Order(List.of("Anna Ostermoor"), Set.of(), null, null, List.of());
		assertNotNull(draft(file, order, ArtificialBank.answer("Ostermoor:Kauf", signature, script)));
		for (String wrong : List.of("Anna Ostermoor", "Frau Ostermoor", "Anna")) {
			_asked.clear();
			_progress.clear();
			draft(file, order, ArtificialBank.answer("Ostermoor:Kauf", signature, script + "\nlabel: \"" + wrong + "\""), ArtificialBank.answer("Ostermoor:Kauf", signature, script));
			assertEquals(wrong, 2, _asked.size());
			assertTrue(_progress.toString(), _progress.toString().contains("contains values of the document: '" + wrong + "'"));
		}
	}

	private static BinaryData income(String... more) {
		return ArtificialBank.income("03", "0,50", more);
	}

	private static final String[] TAXED = { "Bruttobetrag|20,00 EUR", "Kapitalertragsteuer|5,00 EUR", "Solidaritätszuschlag|0,27 EUR", "Auszahlungsbetrag|14,73 EUR" };

	private static final String[] CHURCH_TAXED = { "Bruttobetrag|20,00 EUR", "Kapitalertragsteuer|4,89 EUR", "Solidaritätszuschlag|0,26 EUR", "Kirchensteuer|0,44 EUR",
		"Auszahlungsbetrag|14,41 EUR" };

	private static String incomeAnswer(String script) {
		return ArtificialBank.answer("Nordlicht:Ausschuettung", ArtificialBank.INCOME_SIGNATURE, script);
	}

	/** Only the money that came is no reading of a distribution, whichever way it is written. */
	public void testOnlyTheMoney() {
		BinaryData file = income(TAXED);
		Trial old = ParserDrafter.run(new WrittenParser("Nordlicht:Ausschuettung", null, ArtificialBank.INCOME_SIGNATURE, ArtificialBank.OLD_INCOME_SCRIPT), file, List.of(), ParserRequests::problems);
		assertEquals("The document does not say which security it is about. What the document has to say for being booked is missing: Gross amount.", texts(old));

		_kinds = List.of("1: Distribution");
		String withoutGross = ArtificialBank.INCOME_SCRIPT.replace("gross: $doc.bankLineAmount(\"Bruttobetrag\")\n", "");
		WrittenParser parser = draft(file, order(), incomeAnswer(withoutGross), incomeAnswer(ArtificialBank.INCOME_SCRIPT));
		assertEquals(DocumentKind.DISTRIBUTION, parser.kind());
		assertEquals("[Distribution, parser: Not read correctly: Gross amount (missing)., parser: ]", _progress.toString());
		assertTrue(_asked.get(1).contains("- gross: ERROR missing"));
	}

	private static String texts(Trial trial) {
		return trial.reasons().stream().map(Resources.getInstance(Locale.ENGLISH)::getString).collect(Collectors.joining(" "));
	}

	/** A second document with one more tax: the parser has to read both, and the report names the one it fails with. */
	public void testSeveralDocuments() {
		BinaryData second = ArtificialBank.income("06", "0,50", "Bruttobetrag|20,00 EUR", "Kapitalertragsteuer|4,89 EUR", "Solidaritätszuschlag|0,26 EUR", "Kirchensteuer|0,44 EUR",
			"Auszahlungsbetrag|14,41 EUR");
		Order order = new Order(List.of(), Set.of(), null, null, List.of(new Sample(null, "June", second)));
		_kinds = List.of("1: Distribution\n2: Distribution");
		WrittenParser parser = draft(income(TAXED), order, incomeAnswer(ArtificialBank.INCOME_SCRIPT.replace(", \"Kirchensteuer\": \"tax\"", "")), incomeAnswer(ArtificialBank.INCOME_SCRIPT));
		assertNotNull(parser);
		assertTrue(_asked.get(0).contains("# Document 2"));
		assertTrue(_asked.get(0).contains("Kirchensteuer"));
		assertTrue(_asked.get(1), _asked.get(1).contains("- [2] Failed check"));
		assertFalse(_asked.get(1).contains("- [1] Failed check"));
		assertTrue(_progress.get(1), _progress.get(1).startsWith("parser: With document 2 of those the language model was shown: "));
		assertFalse("The model is not told how the user calls it.", _asked.toString().contains("June"));

		// One the model takes for something else does not count.
		_sorted.clear();
		_asked.clear();
		_kinds = List.of("1: Distribution\n2: None");
		draft(income(TAXED), order, incomeAnswer(ArtificialBank.INCOME_SCRIPT.replace(", \"Kirchensteuer\": \"tax\"", "")));
		assertFalse(_asked.get(0).contains("# Document 2"));
	}

	/** A parser that passes on what the model knows is tried with others, and the model gets one of those it does not read. */
	public void testFurtherDocuments() {
		Sample june = new Sample("june", "June", ArtificialBank.income("06", "0,50", CHURCH_TAXED));
		Sample may = new Sample("may", "May", ArtificialBank.income("05", "0,50", TAXED));
		_kinds = List.of("1: Distribution");
		_archive = List.of(may, june);
		String incomplete = incomeAnswer(ArtificialBank.INCOME_SCRIPT.replace(", \"Kirchensteuer\": \"tax\"", ""));
		Draft draft = draftOf(income(TAXED), order(), incomplete, incomeAnswer(ArtificialBank.INCOME_SCRIPT));
		assertTrue(draft.parser().script().contains("Kirchensteuer"));
		assertEquals(List.of(june), draft.shown());
		assertEquals(List.of(), draft.excluded());
		assertEquals(List.of(1, 2), _shown);
		assertEquals("The question what a document is, is not asked again.", 1, _sorted.size());
		assertFalse(_asked.get(0).contains("# Document 2"));
		String asked = _asked.get(1);
		String added = asked.substring(asked.indexOf("# Document 2"), asked.indexOf("The script has to read all"));
		assertTrue(added, added.contains("Kirchensteuer") && added.contains("14,41 EUR") && added.contains("printed the same in a document before"));
		assertFalse("What the first one has, too, is not sent twice.", added.contains("Artificial Fund") || added.contains("Nordlicht Testbank"));
		assertTrue(asked, asked.contains("it was also tried with document 2") && asked.contains("OTHER: 2") && asked.contains("- [2] Failed check"));
		assertFalse("The model is not told how the user calls it.", _asked.toString().contains("June"));
		assertTrue(_progress.toString(), _progress.get(1).startsWith("parser: The documents shown so far are read, but not another one of the area, which is shown to the language model now: "));
		assertEquals("parser: ", _progress.get(2));
		assertEquals(3, _progress.size());

		// If nothing better follows, the first one is not lost.
		clear();
		draft = draftOf(income(TAXED), order(), incomplete, "I do not know.");
		assertFalse(draft.parser().script().contains("Kirchensteuer"));
		assertEquals("It does not read the one that was shown later.", List.of(), draft.shown());
		assertEquals("parser: ", _progress.get(_progress.size() - 1));
		assertEquals("The model had some rounds for it.", 1 + ParserDrafter.MAX_GIVEN_UP, _asked.size());

		// Neither if the next one reads that document and fewer others.
		clear();
		_archive = List.of(june, may, new Sample("april", "April", ArtificialBank.income("04", "0,50", TAXED)), new Sample("july", "July", ArtificialBank.income("07", "0,50", TAXED)));
		String narrow = incomeAnswer(ArtificialBank.INCOME_SCRIPT).replace("Bruttobetrag\n", "Bruttobetrag\nKirchensteuer | Zahltag 15.03\n");
		draft = draftOf(income(TAXED), order(), incomplete, narrow);
		assertFalse(draft.parser().signature(), draft.parser().signature().contains("Kirchensteuer"));
	}

	/** With a parser at hand, a document the model finds no way for is not worth all rounds, and another one with the same problem none at all. */
	public void testGivenUpDocument() {
		Sample june = new Sample(1, "June", ArtificialBank.income("06", "0,50", CHURCH_TAXED));
		Sample july = new Sample(2, "July", ArtificialBank.income("07", "0,50", CHURCH_TAXED));
		Sample paid = new Sample(3, "Paid", income("Bruttobetrag|20,00 EUR", "Zahlbetrag|20,00 EUR"));
		_kinds = List.of("1: Distribution");
		_archive = List.of(june, july);
		String withTax = ArtificialBank.INCOME_SCRIPT;
		String incomplete = withTax.replace(", \"Kirchensteuer\": \"tax\"", "");
		Draft draft = draftOf(income(TAXED), order(), incomeAnswer(incomplete));
		assertFalse(draft.parser().script().contains("Kirchensteuer"));
		assertEquals("One round for the parser, two for June, none for July.", 3, _asked.size());
		assertEquals(List.of(1, 2), _shown);
		assertEquals(List.of(), draft.shown());
		assertTrue(_progress.toString(), _progress.get(3).endsWith("The document shown last is given up: the attempts for it bring nothing new."));
		assertFalse(_progress.toString(), _progress.get(2).contains("given up"));

		// More problems than before, or those of an attempt before once more, are no progress.
		clear();
		String worse = incomplete.replace("\"Zahltag\"", "\"Zahldatum\"");
		draftOf(income(TAXED), order(), incomeAnswer(incomplete), incomeAnswer(worse), incomeAnswer(incomplete), incomeAnswer(worse));
		assertEquals(3, _asked.size());

		// Others are: each of them gives the model more time.
		clear();
		String other = withTax.replace("\"Zahltag\"", "\"Zahldatum\"");
		draft = draftOf(income(TAXED), order(), incomeAnswer(incomplete), incomeAnswer(incomplete), incomeAnswer(other), incomeAnswer(other), incomeAnswer(withTax));
		assertEquals(5, _asked.size());
		assertTrue(draft.parser().script().contains("Kirchensteuer"));
		assertEquals(List.of(june), draft.shown());

		// One with another problem is worth a try, from the parser that passes.
		clear();
		_archive = List.of(june, july, paid);
		String withNet = incomplete.replace("\"Auszahlungsbetrag\"", "[\"Auszahlungsbetrag\", \"Zahlbetrag\"]");
		draft = draftOf(income(TAXED), order(), incomeAnswer(incomplete), incomeAnswer(worse), incomeAnswer(worse), incomeAnswer(withNet));
		assertEquals(4, _asked.size());
		assertEquals(List.of(1, 2, 3), _shown);
		assertEquals(List.of(paid), draft.shown());
		assertTrue(draft.parser().script().contains("Zahlbetrag"));
		String asked = _asked.get(3);
		assertTrue(asked, asked.contains("Zahlbetrag") && !asked.contains("14,41") && !asked.contains("Zahldatum"));
	}

	private void clear() {
		_asked.clear();
		_sorted.clear();
		_progress.clear();
		_shown.clear();
	}

	/** One that is something else does not change the script, but the signature. */
	public void testExcludedDocument() {
		Sample cancelled = new Sample("x", "Cancelled", income("Bruttobetrag|20,00 EUR", "Rückzahlung|20,00 EUR"));
		_kinds = List.of("1: Distribution");
		_archive = List.of(cancelled);
		String answer = incomeAnswer(ArtificialBank.INCOME_SCRIPT);
		String narrow = answer.replace("\nBruttobetrag\n", "\nBruttobetrag\nAuszahlungsbetrag\n");
		// The first answer says so and does not do it.
		Draft draft = draftOf(income(TAXED), order(), answer, "OTHER: 2\n" + answer, narrow);
		assertEquals(3, _asked.size());
		assertEquals(List.of(cancelled), draft.excluded());
		assertEquals(List.of(), draft.shown());
		assertFalse(BankDocuments.isRecognized(cancelled.file(), draft.parser()));
		assertTrue(_asked.get(2), _asked.get(2).contains("The signature still fits the document that is something else") && !_asked.get(2).contains("# Document 2") && !_asked.get(2).contains("OTHER"));
		assertTrue(_progress.toString(), _progress.get(2).contains("takes one of the documents it was shown for something else, but the parser still fits it"));

		// A document that was there from the beginning is not got rid of in this way.
		clear();
		_archive = List.of();
		assertNone(Reason.NOT_PASSED, income("Bruttobetrag|20,00 EUR", "Rückzahlung|20,00 EUR"), "OTHER: 1\n" + answer);
	}

	/** At most three are added, those with another problem first, and all rounds together are not more than for one document. */
	public void testNumberOfFurtherDocuments() {
		Sample june = new Sample(1, "June", ArtificialBank.income("06", "0,50", CHURCH_TAXED));
		Sample july = new Sample(2, "July", ArtificialBank.income("07", "0,50", CHURCH_TAXED));
		Sample fee = new Sample(3, "Fee", income("Bruttobetrag|20,00 EUR", "Fremdes Entgelt|1,00 EUR", "Zahlbetrag|19,00 EUR"));
		_kinds = List.of("1: Distribution");
		_archive = List.of(june, july, fee, new Sample(4, "August", ArtificialBank.income("08", "0,50", CHURCH_TAXED)));
		String script = ArtificialBank.INCOME_SCRIPT.replace(", \"Kirchensteuer\": \"tax\"", "");
		String withTax = ArtificialBank.INCOME_SCRIPT;
		String withFee = withTax.replace("\"Kirchensteuer\": \"tax\"", "\"Kirchensteuer\": \"tax\", \"Fremdes Entgelt\": \"fee\"").replace("\"Auszahlungsbetrag\"", "[\"Auszahlungsbetrag\", \"Zahlbetrag\"]");
		Draft draft = draftOf(income(TAXED), order(), incomeAnswer(script), incomeAnswer(withTax), incomeAnswer(withFee));
		assertEquals(3, _asked.size());
		assertEquals("July and August have taught nothing new.", List.of(june, fee), draft.shown());

		// A model that always corrects one document only.
		clear();
		String[] taxes = { "Abzug A", "Abzug B", "Abzug C", "Abzug D", "Abzug E" };
		_archive = java.util.stream.Stream.of(taxes).map(tax -> new Sample(tax, tax, income("Bruttobetrag|20,00 EUR", tax + "|1,00 EUR", "Auszahlungsbetrag|19,00 EUR"))).toList();
		List<String> answers = new ArrayList<>(List.of(incomeAnswer(withTax)));
		String charges = "";
		for (String tax : taxes) {
			charges += ", \"" + tax + "\": \"fee\"";
			answers.add(incomeAnswer(withTax.replace("\"Kirchensteuer\": \"tax\"", "\"Kirchensteuer\": \"tax\"" + charges)));
		}
		draft = draftOf(income(TAXED), order(), answers.toArray(String[]::new));
		assertEquals(1 + ParserDrafter.MAX_ADDED, _asked.size());
		assertEquals(List.of(1, 2, 3, 4), _shown);
		assertEquals(ParserDrafter.MAX_ADDED, draft.shown().size());
		assertFalse(draft.parser().script().contains("Abzug D"));
	}

	/** Without a form there is no script, and so nothing that costs. */
	public void testOtherKinds() {
		_kinds = List.of("1: None");
		assertNone(Reason.OTHER_KIND, "");
		_kinds = List.of("Document 1: **CostReport**");
		_sorted.clear();
		assertNone(Reason.NOTHING_TO_BOOK, "");
		_kinds = List.of("I cannot tell.", "It may be a Purchase or a Sale.");
		_sorted.clear();
		assertNone(Reason.NO_KIND, "");
		assertEquals("It is asked once more.", 2, _sorted.size());
		_kinds = List.of("");
		_sorted.clear();
		assertNone(Reason.NO_ANSWER, "");
		assertEquals(List.of(), _asked);
		assertEquals(List.of(), _progress);

		_kinds = List.of("", "This is an AccountStatement.");
		_sorted.clear();
		assertNotNull(draft(ArtificialBank.answer()));
	}

	/** The texts of all documents together have one limit, and the first one gets half of it at least. */
	public void testLengthOfTexts() {
		String filler = "x".repeat(ParserDrafter.MAX_TEXT);
		for (List<String> texts : List.of(List.of(filler), List.of(filler, "short"), List.of("short", filler, filler), List.of(filler, filler, filler))) {
			List<String> sent = ParserDrafter.texts(texts);
			int length = sent.stream().mapToInt(text -> text.lastIndexOf('\n') < 0 ? text.length() : text.lastIndexOf('\n')).sum();
			assertTrue(String.valueOf(length), length <= ParserDrafter.MAX_TEXT);
			assertTrue(sent.get(0).length() >= Math.min(texts.get(0).length(), ParserDrafter.MAX_TEXT / 2));
		}
	}

	/** Each request pays for what it says, so what is always the same stays short. */
	public void testLengthOfInstructions() {
		for (DocumentKind kind : DocumentKind.values()) {
			if (Form.of(kind) != null) {
				for (boolean isPdf : new boolean[] { true, false }) {
					String instructions = ParserDrafter.instructions(kind, isPdf);
					assertTrue(kind + ": " + instructions.length(), instructions.length() < 5500);
					assertFalse("Not for the model", instructions.contains(kind.scriptName() + "]"));
					// Nothing of other kinds.
					assertEquals(kind == DocumentKind.HOLDING_CHANGE, instructions.contains("- movement, split, about: "));
					assertEquals(List.of(DocumentKind.DIVIDEND, DocumentKind.DISTRIBUTION, DocumentKind.INTEREST).contains(kind), instructions.contains("- reinvested, reinvestedPrice: "));
					assertEquals(kind == DocumentKind.HOLDING, instructions.contains("There is one position and mostly no table"));
				}
			}
		}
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
		ParseResult result = BankDocuments.read(file, List.of(new WrittenParser("Nordlicht:Liste", DocumentKind.ACCOUNT_EXPORT, ArtificialBank.EXPORT_SIGNATURE, ArtificialBank.EXPORT_SCRIPT)));
		assertNotNull(result);
		assertEquals("The head names the currency.", List.of(), result.failedChecks());
		BinaryData foreign = BinaryDataFactory.createBinaryData("A;B\n05.03.2031;CHF\n".getBytes(StandardCharsets.UTF_8), "text/csv", "x.csv");
		ParseResult unknown = BankDocuments.read(foreign, List.of(new WrittenParser("X:Y", null, "text\nA;B", """
			doc -> { t = $doc.bankCsv("UTF-8", ";").bankCsvTable(["A", "B"]);
			  { "kind": "AccountExport", "bank": "X", "account": {"document": true}, "fields": {"rows": $t.size()}, "checks": [] } }""")));
		assertEquals(1, unknown.failedChecks().size());
	}

	public static Test suite() {
		return ParserTests.suite(TestParserDrafter.class);
	}

}
