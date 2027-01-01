/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.FileManager;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader.Form;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Test of what the language model is told about writing a parser (<code>FORMS.md</code>): each example reads its document and passes, and
 * the entries are those the application reads; and of the blocks for values.
 */
@SuppressWarnings("javadoc")
public class TestExamples extends BasicTestCase {

	private static final String IBAN = "DE43123456789012345678";

	private static String guide() throws Exception {
		try (InputStream in = FileManager.getInstance().getStream(ParserScripts.FOLDER + "FORMS.md")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String section(String heading) throws Exception {
		String guide = guide();
		int begin = guide.indexOf("\n## " + heading + "\n");
		assertTrue(heading, begin >= 0);
		int end = guide.indexOf("\n## ", begin + 1);
		return guide.substring(begin, end < 0 ? guide.length() : end);
	}

	private static ParseResult run(String example, DocumentKind kind, BinaryData file) throws Exception {
		Matcher script = Pattern.compile("```\\n(.*?)```", Pattern.DOTALL).matcher(section("Example of " + example));
		assertTrue(script.find());
		String signature = (example.endsWith("PDF") ? "pdf" : "text") + "\nBeispielbank\nUnbekannt\nMuster";
		WrittenParser parser = new WrittenParser("Beispielbank:Liste", kind, signature, script.group(1));
		Trial trial = ParserDrafter.read(parser, file, ParserRequests::problems);
		assertEquals(List.of(), trial.problems());
		assertEquals("Nothing in it is a value of the document.", Set.of(), ScriptReview.values(parser, BankDocuments.open(file), trial.result(), List.of(), trial.headers()));
		assertEquals(List.of(), ScriptReview.ofScript(parser));
		assertEquals(kind, trial.result().kind());
		return FormMapping.kept(trial.result());
	}

	private static BinaryData pdf(ArtificialPdf pdf) {
		return BinaryDataFactory.createBinaryData(pdf.toPdf(), "application/pdf", "x.pdf");
	}

	private static BinaryData text(String text) {
		return BinaryDataFactory.createBinaryData(text.getBytes(StandardCharsets.UTF_8), "text/csv", "x.csv");
	}

	private static ArtificialPdf rows(String title, String... rows) {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 80, title);
		float y = 100;
		for (String row : rows) {
			pdf.text(60, y, row.split("\\|")[0]).text(200, y, row.split("\\|")[1]);
			y += 14;
		}
		return pdf;
	}

	/** Everything the application reads is explained, and nothing else. */
	public void testEntries() throws Exception {
		for (Map.Entry<Form, String> form : Map.of(Form.SETTLEMENT, "a settlement", Form.STATEMENT, "a statement", Form.HOLDINGS, "holdings").entrySet()) {
			Set<String> explained = new TreeSet<>();
			for (String line : section("Form of " + form.getValue()).split("\n")) {
				if (line.startsWith("- ")) {
					Matcher name = Pattern.compile("(\\w+)(?:\\.\\w+)?").matcher(line.replaceFirst(":.*", ""));
					while (name.find()) {
						explained.add(name.group(1));
					}
				}
			}
			assertEquals(new TreeSet<>(form.getKey().entries()), explained);
		}
		Set<String> kinds = new TreeSet<>();
		Matcher kind = Pattern.compile("(?m)^- (\\w+): ").matcher(section("Kinds"));
		while (kind.find()) {
			kinds.add(kind.group(1));
		}
		Set<String> known = new TreeSet<>(DocumentKind.scriptNames());
		known.add("None");
		assertEquals(known, kinds);
	}

	/** Each function that is named may be called. */
	public void testFunctions() throws Exception {
		String text = section("Expressions") + section("Expressions of a settlement") + section("Expressions of a table") + section("Expressions of a text file");
		Matcher function = Pattern.compile("\\b(bank[A-Z]\\w*)").matcher(text);
		Set<String> named = new TreeSet<>();
		while (function.find()) {
			named.add(function.group(1));
		}
		assertTrue(named.toString(), named.size() > 10);
		Set<String> known = Stream.of(ParserFunctions.class.getMethods()).map(method -> "bank" + method.getName().substring(0, 1).toUpperCase() + method.getName().substring(1))
			.collect(Collectors.toSet());
		String guide = new String(FileManager.getInstance().getStream(ParserScripts.FOLDER + "README.md").readAllBytes(), StandardCharsets.UTF_8);
		for (String name : named) {
			assertTrue(name, known.contains(name));
			assertTrue(name, guide.contains("`" + name + "("));
		}
	}

	public void testSettlement() throws Exception {
		String[] rows = { "Depot-Nr.|12345678", "ISIN|XX000TEST010", "Papier|Artificial Fund", "Zahltag|05.03.2031", "Menge|40 Stück", "Satz|EUR 0,50", "Ertrag brutto|20,00 EUR",
			"Kapitalertragsteuer|5,00 EUR", "Solidaritätszuschlag|0,27 EUR", "Auszuzahlen|14,73 EUR", "Konto|" + IBAN, "Wert vom 07.03.2031| " };
		ParseResult result = run("a settlement as PDF", DocumentKind.DISTRIBUTION, pdf(rows("Mitteilung über einen Ertrag", rows)));
		assertEquals("[-20.00, 5.00, 0.27, 14.73]", result.transactions().get(0).postings().stream().map(posting -> posting.value().setScale(2).toPlainString()).toList().toString());

		result = run("a settlement as text file", DocumentKind.PURCHASE, text("Beispielbank\nIhr Kauf\nDepot;12345678\nISIN;XX000TEST010\nPapier;Artificial Fund\nAusgeführt;05.03.2031\n"
			+ "Menge;4\nWarenwert;100,00\nEntgelt;1,50\nSie zahlen;101,50\nKonto;" + IBAN + "\n"));
		assertEquals("[100.00, 1.50, -101.50]", result.transactions().get(0).postings().stream().map(posting -> posting.value().setScale(2).toPlainString()).toList().toString());
	}

	public void testAccount() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 80, "Auszug für die Zeit vom 01.03.2031 bis 31.03.2031");
		pdf.text(60, 100, "IBAN").words(140, 100, IBAN).text(60, 120, "Stand zu Beginn").right(520, 120, "100,00");
		pdf.text(60, 140, "Buchungstag").text(140, 140, "Was").right(520, 140, "Betrag");
		pdf.text(60, 160, "01.03.2031").text(140, 160, "Beispiel AG").right(520, 160, "50,00").text(140, 171, "Rechnung");
		pdf.text(60, 190, "05.03.2031").text(140, 190, "Laden Beispiel").right(520, 190, "30,00-");
		pdf.text(60, 220, "Stand am Ende").right(520, 220, "120,00");
		ParseResult result = run("a statement as PDF", DocumentKind.ACCOUNT_STATEMENT, pdf(pdf));
		assertEquals(2, result.transactions().size());
		assertEquals("2031-02-28", result.snapshots().get(0).snapshotDate().toString());

		result = run("a statement as text file", DocumentKind.ACCOUNT_EXPORT, text("Beispielbank\nKonto;" + IBAN + "\nStand;08.03.2031\nSaldo;120,00\n\nBuchung;Name;Zweck;Betrag\n"
			+ "05.03.2031;Laden Beispiel;Einkauf;-30,00\n01.03.2031;Beispiel AG;Rechnung;50,00\n"));
		assertEquals("The oldest first.", "2031-03-01", result.transactions().get(0).executedAt().toString());
	}

	public void testHoldings() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 80, "Vermögen im Depot, Stand 30.06.2031");
		pdf.text(60, 100, "Depot-Nr.").text(140, 100, "12 345678");
		pdf.text(60, 130, "Menge").text(140, 130, "Papier").right(400, 130, "Einzelpreis").right(520, 130, "Wert");
		pdf.text(60, 150, "2,5").text(140, 150, "Artificial Fund").right(400, 150, "10,00 EUR").right(520, 150, "25,00 EUR");
		pdf.text(140, 161, "XX000TEST010").text(60, 180, "Vermögen gesamt").right(520, 180, "25,00 EUR");
		ParseResult result = run("holdings as PDF", DocumentKind.DEPOT_STATEMENT, pdf(pdf));
		assertEquals(1, result.snapshots().get(0).positions().size());
		assertEquals("Artificial Fund", result.snapshots().get(0).positions().get(0).name());

		result = run("holdings as text file", DocumentKind.DEPOT_VALUATION, text("Beispielbank\nDepot;12 345678\nStand;30.06.2031\nSumme;25,00\n\nISIN;Name;Menge;Wert\n"
			+ "XX000TEST010;Artificial Fund;2,5;25,00\n"));
		assertEquals("25.00", result.snapshots().get(0).totalValue().setScale(2).toPlainString());
	}

	public void testValueBehindALabel() throws Exception {
		PageText page = DocumentText.load(new ArtificialPdf().text(60, 100, "Depotkonto").text(150, 100, "5566778899")
			.text(330, 100, "Erstellt am").text(430, 100, "02.10.2031").text(60, 120, "Datum: 05.03.2031")
			.words(60, 140, "Konto DE43 1234 5678").text(60, 160, "Leer").toPdf()).page(0);
		assertEquals("5566778899", ParserFunctions.value(page, "Depotkonto"));
		assertEquals("02.10.2031", ParserFunctions.value(page, List.of("Datum der Erstellung", "Erstellt am")));
		assertEquals("05.03.2031", ParserFunctions.value(page, "Datum"));
		assertEquals("DE43 1234 5678", ParserFunctions.value(page, "Konto"));
		for (String wrong : new String[] { "Leer", "Fehlt" }) {
			try {
				fail(ParserFunctions.value(page, wrong));
			} catch (ParseBlockException ex) {
				assertTrue(ex.getMessage(), ex.getMessage().contains(wrong));
			}
		}
	}

	public void testNumberAndIsin() {
		for (String[] pair : new String[][] { { "12,5", "12.5" }, { "40 Stück", "40" }, { "1.234,56 EUR", "1234.56" },
			{ "EUR 25,10", "25.1" }, { "85,40-", "-85.4" }, { "- 7,87", "-7.87" }, { "−3,00 €", "-3" }, { "+1.000", "1000" },
			{ "EUR - 7,87", "-7.87" } }) {
			assertEquals(pair[0], Double.parseDouble(pair[1]), ParserFunctions.number(pair[0]), 0.0);
		}
		for (String wrong : new String[] { "", "EUR", "05.03.2031", "10 Stück zu 25,10", "A4711", "-5,00-", "1,2,3" }) {
			try {
				fail(wrong + " = " + ParserFunctions.number(wrong));
			} catch (ParseBlockException ex) {
				// Expected.
			}
		}
		assertEquals("XX000TEST010", ParserFunctions.findIsin("Artificial Fund\nISIN (WKN): XX000TEST010 (TEST01)"));
		assertNull(ParserFunctions.findIsin("XX000TEST011 AXX000TEST010"));
	}

	public static Test suite() {
		return ParserTests.suite(TestExamples.class);
	}
}
