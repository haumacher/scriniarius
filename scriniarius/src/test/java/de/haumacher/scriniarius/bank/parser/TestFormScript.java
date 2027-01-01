/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.time.LocalDate;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader.Form;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Scripts with one expression for each entry of a form, on documents with the layouts banks have.
 */
@SuppressWarnings("javadoc")
public class TestFormScript extends BasicTestCase {

	private static ParseResult read(WrittenParser parser, BinaryData file) {
		Trial trial = ParserDrafter.run(parser, file, List.of("Max Mustermann"), ParserRequests::problems);
		assertTrue(trial.problems() + "\n" + table(parser, file), trial.isPassed());
		return trial.result();
	}

	private static FormReading reading(WrittenParser parser, BinaryData file) {
		try {
			return FormScript.of(parser.script()).read(BankDocuments.open(file), parser.kind());
		} catch (java.io.IOException ex) {
			throw new AssertionError(ex);
		}
	}

	private static String table(WrittenParser parser, BinaryData... files) {
		return FormReading.table(List.of(files).stream().map(file -> reading(parser, file)).toList());
	}

	private static String values(ParseResult result) {
		return result.transactions().stream().flatMap(transaction -> transaction.postings().stream()).map(posting -> posting.value().toPlainString()).collect(Collectors.joining(" "));
	}

	public void testDistribution() {
		assertEquals("-11.25 11.25", values(read(OtherBanks.DISTRIBUTION, OtherBanks.A1)));
		assertEquals("-11.28 1.98 0.11 9.19", values(read(OtherBanks.DISTRIBUTION, OtherBanks.A2)));
		assertEquals("-1275.00 218.21 12.00 19.63 1025.16", values(read(OtherBanks.DISTRIBUTION, OtherBanks.A3)));
	}

	public void testStatement() {
		assertEquals("2000 -50 -700 -62.05", values(read(OtherBanks.STATEMENT, OtherBanks.B1)));
		assertEquals("-50 -3000", values(read(OtherBanks.STATEMENT, OtherBanks.B2)));
		assertEquals("500", values(read(OtherBanks.STATEMENT, OtherBanks.B3)));
	}

	/** Labels with a colon, values below their header, the total on the last page. */
	public void testPurchase() {
		for (boolean isByWord : new boolean[] { false, true }) {
			BinaryData file = OtherBanks.purchase(isByWord, "12,5", "EUR 80,40", "EUR 1.005,00", "EUR 1.016,40-", "Provision|EUR 9,90", "Handelsplatzgebühr|EUR 1,50", "Fremde Spesen|EUR 0,00");
			assertEquals("1005.00 9.90 1.50 -1016.40", values(read(OtherBanks.PURCHASE, file)));
		}
	}

	public void testHoldings() {
		for (boolean isByWord : new boolean[] { false, true }) {
			ParseResult result = read(OtherBanks.HOLDINGS, OtherBanks.holdings(isByWord));
			assertEquals(3, result.snapshots().get(0).positions().size());
			assertEquals("Fonds für Alles", result.snapshots().get(0).positions().get(2).name());
		}
	}

	public void testHoldingsByName() {
		for (boolean isByWord : new boolean[] { false, true }) {
			for (float rowGap : new float[] { 12, 18 }) {
				ParseResult result = read(OtherBanks.HOLDINGS_BY_NAME, OtherBanks.holdingsByName(isByWord, 12, rowGap));
				assertEquals("[Muster Maschinenbau AG, 1. Beispiel Fonds, Dritter Wert]", result.snapshots().get(0).positions().stream().map(position -> position.name()).toList().toString());
			}
		}
	}

	public void testSignBeforeTheAmount() {
		for (boolean isByWord : new boolean[] { false, true }) {
			assertEquals("-55.55 -1100 50", values(read(OtherBanks.STATEMENT_2, OtherBanks.statement2(isByWord))));
		}
	}

	public void testBondInPercent() {
		assertEquals("-4925.00 -53.08 12.50 -4.20 4969.78", values(read(OtherBanks.SALE, OtherBanks.sale())));
	}

	public void testForeignCurrency() {
		assertEquals("-16.00 2.40 1.60 12.00", values(read(OtherBanks.DIVIDEND, OtherBanks.dividend())));
	}

	private static BinaryData lines(String... lines) {
		return OtherBanks.pdf(OtherBanks.lines(new ArtificialPdf(), lines), "x.pdf");
	}

	/** What an entry gives: its value, or the problem. */
	private static String entry(BinaryData file, String entry) {
		boolean isStatement = List.of("openingBalance", "from", "to", "openingDay", "lines", "exportedAt").contains(entry.substring(0, entry.indexOf(':')));
		FormReading reading = reading(new WrittenParser("A:B", isStatement ? DocumentKind.ACCOUNT_STATEMENT : DocumentKind.PURCHASE, "pdf", entry), file);
		String name = entry.substring(0, entry.indexOf(':'));
		FormReading.Entry read = reading.entries().get(name);
		return read.value() != null ? read.value().toString() : (read.isError() ? "ERROR " : "") + read.problem();
	}

	/** Point 1: the text that is the label comes before one that only begins with it, wherever they are. */
	public void testWholeLabelFirst() {
		BinaryData file = lines("Ausschüttung Investmentfonds", "Fonds|A1", "Ausschüttung|>11,25 EUR", "Ausschüttung pro St.|>0,09 EUR");
		assertEquals("11.25", entry(file, "gross: $doc.bankTextBeside(\"Ausschüttung\")"));
		assertEquals("11.25", entry(file, "gross: $doc.bankLineAmount(\"Ausschüttung\")"));
		assertEquals("0.09", entry(file, "price: $doc.bankTextBeside(\"Ausschüttung pro St.\")"));
	}

	/** Point 2: whatever stands between the label and the amount at the end of the line. */
	public void testAmountAtTheEnd() {
		for (String[] line : new String[][] { { "Steuer 25 % auf 7,90 EUR|>1,98- EUR", "-1.98" }, { "Steuer vom 31.12.2030|>1.520,40 H", "1520.40" }, { "Steuer vom 31.12.2030|>1.520,40 S", "-1520.40" },
			{ "Steuer 25,00 % ........ EUR 1.234,56-", "-1234.56" }, { "Steuer|>-12,00 €", "-12.00" }, { "Steuer|>- 12,00", "-12.00" }, { "Steuer|EUR|>1'234.50", "1234.50" }, { "Steuer: +3,00 EUR", "3.00" },
			{ "Steuer 25 %|>Soll 4,00", "-4.00" }, { "Steuer|>0,00", "0.00" }, { "Steuer|>1.000,-- EUR", "1000" } }) {
			assertEquals(line[0], line[1], entry(lines("Text", line[0]), "openingBalance: $doc.bankLineAmount(\"Steuer\")"));
		}
		assertTrue(entry(lines("Steuer|>USD 5,00"), "net: $doc.bankLineAmount(\"Steuer\")").startsWith("ERROR this entry is an amount in EUR"));
		FormReading missing = reading(new WrittenParser("A:B", DocumentKind.PURCHASE, "pdf", "net: $doc.bankLineAmount(\"Steuern\")"), lines("Steuer|>5,00"));
		assertFalse("Another document may have it.", missing.entries().get("net").isError());
		assertTrue(missing.withoutUseless(List.of(missing)).entries().get("net").isError());
	}

	/** Two columns of labels, a currency in a column of its own, several charges on a line. */
	public void testNeighbours() {
		BinaryData file = lines("Kurswert|EUR|523,00", "Stück|10|Kurs|>52,30 EUR", "Provision|9,90 EUR|Spesen|>1,50 EUR");
		assertEquals("523.00", entry(file, "gross: $doc.bankTextBeside(\"Kurswert\")"));
		assertEquals("10", entry(file, "quantity: $doc.bankTextBeside(\"Stück\")"));
		assertEquals("[{kind=fee, label=Provision, amount=9.90, received=false}, {kind=fee, label=Spesen, amount=1.50, received=false}]",
			entry(file, "charges: $doc.bankCharges({\"Provision\": \"fee\", \"Spesen\": \"fee\", \"Steuer\": \"tax\"})"));
		String wrong = entry(file, "net: $doc.bankLineAmount(\"Provision\")");
		assertTrue(wrong, wrong.contains("use bankTextBeside"));
	}

	/** A price in percent or in another currency, a day in a header, both days in one cell. */
	public void testCells() {
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.DEPOT_STATEMENT, "pdf", """
			positions: $doc.bankRows(["Bestand", "Papier", "Kurs", "Wert"])
			positions.isin: $row["Papier"]
			positions.quantity: $row["Bestand"]
			positions.price: $row["Kurs"]
			positions.value: $row["Wert"]"""), lines("Bestand|Papier|Kurs am 30.12.2031|>Wert", "1.000|XX000TEST010|98,50 %|>985,00", "10|XX000TEST028|USD 5,00|>40,00"));
		assertEquals("[1000 0.9850 985.00, 10 null 40.00]", reading.rows("positions").stream().map(row -> row.get("quantity") + " " + row.get("price") + " " + row.get("value")).toList().toString());

		reading = reading(new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", """
			to: "31.01.2032"
			lines: $doc.bankRows(["Buchung/Wert", "Betrag"])
			lines.day: $row["Buchung/Wert"]
			lines.valueDay: $row["Buchung/Wert"]
			lines.amount: $row["Betrag"]"""), lines("Buchung/Wert|Text|>Betrag", "30.12./02.01.|A|>1,00 S", "05.01./05.01.|B|>2,00 H"));
		assertEquals("[2031-12-30 2032-01-02 -1.00, 2032-01-05 2032-01-05 2.00]", reading.rows("lines").stream().map(row -> row.get("day") + " " + row.get("valueDay") + " " + row.get("amount")).toList().toString());
	}

	/** Point 3: values within running text, also over the end of a line. */
	public void testRunningText() {
		BinaryData file = lines("Den Betrag buchen wir mit Wertstellung 21.02.2031 zu Gunsten des Kontos DE02 1203 0000 0000 2020 51 (BLZ 120 300 00).",
			"Der Betrag von 1.234,50 EUR wird am", "3. März 2031 gutgeschrieben.");
		assertEquals("2031-02-21", entry(file, "paymentDay: $doc.bankTextAfter(\"mit Wertstellung\")"));
		assertEquals("DE02120300000000202051", entry(file, "iban: $doc.bankTextAfter(\"zu Gunsten des Kontos\")"));
		assertEquals("2031-03-03", entry(file, "day: $doc.bankTextAfter(\"EUR wird am\")"));
		assertEquals("1234.50", entry(file, "net: $doc.bankTextAfter(\"Der Betrag von\", before: \"wird\")"));
		assertTrue(entry(file, "net: $doc.bankTextBeside(\"zu Gunsten\")"), entry(file, "net: $doc.bankTextBeside(\"zu Gunsten\")").contains("use bankTextAfter"));
	}

	/** Point 4: a value below its header, also if the headers are narrower than the values. */
	public void testBelowAHeader() {
		BinaryData file = lines("Nominale|Bezeichnung|ISIN", "Stück 125|BEISPIEL FONDS|XX000TEST010", "|ANTEILE");
		assertEquals("125", entry(file, "quantity: $doc.bankTextBelow(\"Nominale\")"));
		assertEquals("BEISPIEL FONDS", entry(file, "security: $doc.bankTextBelow(\"Bezeichnung\")"));
		assertEquals("XX000TEST010", entry(file, "isin: $doc.bankTextBelow(\"ISIN\")"));
		String wrong = entry(file, "isin: $doc.bankTextBeside(\"ISIN\")");
		assertTrue(wrong, wrong.contains("below it: 'XX000TEST010' (bankTextBelow)"));
	}

	/** Point 5, beside the statements of other banks: the columns stay where they are on a page without headers, and a row goes on over the end of a page. */
	public void testTableOverPages() {
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.text(60, 60, "Datum").text(110, 60, "Wert").text(160, 60, "Text").right(440, 60, "Belastung").right(540, 60, "Gutschrift");
		pdf.text(160, 80, "Alter Saldo").right(540, 80, "100,00");
		pdf.text(60, 100, "01.02.").text(110, 100, "02.02.").text(160, 100, "Laden Beispiel").right(440, 100, "10,00").text(160, 111, "Einkauf 5,00 und 5,00");
		pdf.text(60, 131, "03.02.").text(110, 131, "03.02.").text(160, 131, "Beispiel Werke").right(540, 131, "20,00");
		pdf.text(160, 151, "Übertrag").right(540, 151, "110,00");
		pdf.newPage().text(60, 60, "Datum").text(110, 60, "Wert").text(160, 60, "Text").right(440, 60, "Belastung").right(540, 60, "Gutschrift");
		pdf.text(160, 80, "Übertrag").right(540, 80, "110,00").text(160, 100, "Gehalt").text(60, 120, "04.02.").text(110, 120, "04.02.").text(160, 120, "Miete").right(440, 120, "30,00");
		pdf.newPage().text(60, 80, "05.02.").text(110, 80, "06.02.").text(160, 80, "Strom").right(440, 80, "1,00");
		BinaryData file = OtherBanks.pdf(pdf, "x.pdf");
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", """
			to: "28.02.2031"
			lines: $doc.bankRows(["Datum", "Wert", "Text", "Belastung", "Gutschrift"])
			lines.day: $row["Datum"]
			lines.valueDay: $row["Wert"]
			lines.amount: bankDebitOrCredit($row["Belastung"], $row["Gutschrift"])
			lines.purpose: $row["Text"]"""), file);
		assertEquals("[-10.0 2031-02-02 Laden Beispiel Einkauf 5,00 und 5,00, 20.0 2031-02-03 Beispiel Werke Gehalt, -30.0 2031-02-04 Miete, -1.0 2031-02-06 Strom]",
			reading.rows("lines").stream().map(row -> row.get("amount") + " " + row.get("valueDay") + " " + row.get("purpose")).toList().toString());
		assertEquals(3, reading.leftOut().size());
	}

	/** A label with two values is an error that names both places, and the script can say which one it means. */
	public void testNothingIsGuessed() {
		BinaryData file = lines("Kauf", "Summe|>10,00", "Verkauf", "Summe|>20,00", "Ende");
		String wrong = entry(file, "net: $doc.bankLineAmount(\"Summe\")");
		assertTrue(wrong, wrong.startsWith("ERROR 'Summe' is printed with different values") && wrong.contains("below 'Kauf'") && wrong.contains("below 'Verkauf'"));
		assertEquals("20.00", entry(file, "net: $doc.bankLineAmount(\"Summe\", after: \"Verkauf\")"));
		assertEquals("10.00", entry(file, "net: $doc.bankLineAmount(\"Summe\", before: \"Verkauf\")"));
		assertEquals("The same value twice is one.", "10.00", entry(lines("Summe|>10,00", "Text", "Summe|>10,00"), "net: $doc.bankLineAmount(\"Summe\")"));
		assertTrue(entry(lines("Datum|01.02.2031 03.02.2031"), "day: $doc.bankTextBeside(\"Datum\")").startsWith("ERROR several days"));
		assertTrue(entry(lines("Summe|10,00 20,00"), "net: $doc.bankTextBeside(\"Summe\")").startsWith("ERROR Several numbers"));
		assertTrue(entry(lines("Datum|01.02."), "day: $doc.bankTextBeside(\"Datum\")").startsWith("ERROR the day has no year"));
	}

	/** The year of a day follows from the end of the statement, also over the turn of the year. */
	public void testYears() {
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", """
			to: "31.01.2032"
			lines: $doc.bankRows(["Datum", "Wert", "Betrag"])
			lines.day: $row["Datum"]
			lines.valueDay: $row["Wert"]
			lines.amount: $row["Betrag"]"""), lines("Datum|Wert|>Betrag", "15.02.|15.02.|>1,00", "29.12.|02.01.|>2,00", "31.01.|01.02.|>3,00"));
		assertEquals("[2031-02-15 2031-02-15, 2031-12-29 2032-01-02, 2032-01-31 2032-02-01]", reading.rows("lines").stream().map(row -> row.get("day") + " " + row.get("valueDay")).toList().toString());
	}

	/** A statement of a time without any lines, with and without the table; the entries of a line may be indented. */
	public void testNoLines() {
		String script = """
			bank: "Testbank"
			iban: $doc.bankTextBeside("IBAN")
			to: $doc.bankTextAfter("Neuer Saldo vom")
			openingBalance: $doc.bankLineAmount("Alter Saldo")
			closingBalance: $doc.bankLineAmount("Neuer Saldo")
			lines: $doc.bankRows(["Datum", "Text", "Betrag"])
			  day: $row["Datum"]
			  amount: $row["Betrag"]
			  purpose: $row["Text"]""";
		WrittenParser parser = new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", script);
		String[] head = { "Testbank", "IBAN|DE02120300000000202051" };
		FormReading reading = reading(parser, lines(head[0], head[1], "Datum|Text|>Betrag", "|Alter Saldo|>100,00", "|Neuer Saldo vom 31.01.2031|>100,00"));
		assertEquals(Map.of(), reading.errors());
		assertEquals(List.of(), reading.rows("lines"));

		reading = reading(parser, lines(head[0], head[1], "Datum|Text|>Betrag", "|Alter Saldo|>100,00", "05.01.2031|Laden|>-20,00", "|Neuer Saldo vom 31.01.2031|>80,00"));
		assertEquals("[-20.00 Laden]", reading.rows("lines").stream().map(row -> row.get("amount") + " " + row.get("purpose")).toList().toString());
	}

	/** One entry that is wrong, however, does not touch the others. */
	public void testEntriesAreIndependent() {
		BinaryData file = lines("ISIN|XX000TEST010", "Tag|05.03.2031", "Menge|3");
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.PURCHASE, "pdf", """
			# a comment
			isin: $doc.bankTextBeside("ISIN")
			title = $doc.bankTextBeside("Menge")
			gross: $doc.bankLineAmount("Tag"
			net: $doc.all()
			day: $doc.bankTextBeside("Tag")
			price: $unknown
			wkn: $wkn
			quantity: $title
				.bankTextAfter("x")
			"label": "Kauf",
			reference: bankHas($doc, "Tag") ? "yes" : "no";
			other: 1"""), file);
		assertEquals("XX000TEST010 2031-03-05 Kauf yes", reading.value("isin") + " " + reading.value("day") + " " + reading.value("label") + " " + reading.value("reference"));
		assertTrue(reading.errors().get("gross").startsWith("wrong expression"));
		assertTrue(reading.errors().toString(), reading.errors().containsKey("net"));
		assertEquals("$unknown is not defined", reading.errors().get("price"));
		assertEquals("$wkn: it refers to itself", reading.errors().get("wkn"));
		assertEquals("What is not printed is no error.", null, reading.errors().get("quantity"));
		assertEquals("['other' is no entry of this form and no other entry uses it.]", reading.mistakes().toString());
	}

	/** Entries that could not be read do not keep the document from having a form, unless it is another document. */
	public void testPartOfAForm() throws Exception {
		String script = OtherBanks.DISTRIBUTION.script();
		WrittenParser parser = new WrittenParser("A:B", DocumentKind.DISTRIBUTION, OtherBanks.DISTRIBUTION.signature(), script.replace("\"Ausschüttung\")", "\"Betrag\")"));
		ParseResult result = BankDocuments.read(OtherBanks.A2, List.of(parser));
		assertEquals("[form: gross]", result.failedChecks().stream().map(check -> check.name()).toList().toString());
		assertEquals("DE0007164600", result.fields().get("isin"));

		String other = script.replace("Ausmachender", "Anderer").replace("Zahlbarkeitstag", "Tag").replace("\"Ausschüttung\")", "\"Betrag\")");
		assertNull(BankDocuments.read(OtherBanks.A2, List.of(new WrittenParser("A:B", DocumentKind.DISTRIBUTION, OtherBanks.DISTRIBUTION.signature(), other))));
	}

	/** Each settlement of a document is read by the same entries. What buys further units is no payment. */
	public void testParts() throws Exception {
		BinaryData file = OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID);
		ParseResult result = read(OtherBanks.BLOCKS, file);
		assertEquals(2, result.transactions().size());
		assertEquals("[PURCHASE XX000TEST010 0.200 null, INCOME XX000TEST028 40.000 8.84]", FormMapping.settlements(result).toString());
		assertEquals("In production, too.", 2, BankDocuments.read(file, List.of(OtherBanks.BLOCKS)).transactions().size());

		assertEquals("One part.", 1, read(OtherBanks.BLOCKS, OtherBanks.blocks(OtherBanks.PAID)).transactions().size());
		String third = OtherBanks.PAID.replace("TEST028", "TEST036");
		assertEquals("The third one is on another page.", 3, read(OtherBanks.BLOCKS, OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID, third)).transactions().size());
	}

	private static List<String> failed(ParseResult result) {
		return result.failedChecks().stream().map(CheckResult::name).distinct().toList();
	}

	/** A settlement that is not read is told, whether it is of another security or of the same one, when the parser is written as well as in use. */
	public void testNothingIsLeftOut() throws Exception {
		String script = OtherBanks.BLOCKS.script();
		// Only the last block, as a model wrote it that saw only one of them.
		WrittenParser last = new WrittenParser("A:B", DocumentKind.DISTRIBUTION, OtherBanks.BLOCKS.signature(), script.replaceFirst("parts: .*\n", "").replace("$part.", "$last.") + "\nlast: $doc.bankParts(\"ERTRAG DES FONDS\").lastElement()");
		BinaryData two = OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID);
		Trial trial = ParserDrafter.run(last, two, List.of(), ParserRequests::problems);
		assertFalse(trial.isPassed());
		assertTrue(trial.problems().toString(), trial.problems().toString().contains("XX000TEST010"));
		assertEquals(List.of(DocumentChecks.COMPLETE), failed(BankDocuments.read(two, List.of(last))));
		assertTrue("A document with one of them has nothing more.", ParserDrafter.run(last, OtherBanks.blocks(OtherBanks.PAID), List.of(), ParserRequests::problems).isPassed());

		BinaryData same = OtherBanks.blocks(OtherBanks.PAID, OtherBanks.PAID.replace("40,000", "80,000").replace("12,00|8,84", "24,00|20,84"));
		assertEquals("The same security twice.", 2, read(OtherBanks.BLOCKS, same).transactions().size());
		assertEquals(List.of(DocumentChecks.COMPLETE), failed(BankDocuments.read(same, List.of(last))));
	}

	/** Who only names a security in a sentence has no settlement of it. One that is printed apart has to be read, or to be named as what the document is about. */
	public void testMentionedSecurities() {
		BinaryData in = OtherBanks.moved("Zugang|7,5|BEISPIEL CHEMIE SE XX000TEST028");
		assertEquals("[7.5]", read(OtherBanks.MOVED, in).transactions().stream().map(transaction -> transaction.postings().get(0).amount()).toList().toString());
		BinaryData both = OtherBanks.moved("Abgang|6|MUSTER MASCHINENBAU AG XX000TEST010", "Zugang|5,5|BEISPIEL CHEMIE SE XX000TEST028");
		assertEquals("[-6, 5.5]", read(OtherBanks.MOVED, both).transactions().stream().map(transaction -> transaction.postings().get(0).amount()).toList().toString());

		WrittenParser without = new WrittenParser("A:B", DocumentKind.HOLDING_CHANGE, OtherBanks.MOVED.signature(), OtherBanks.MOVED.script().replaceFirst("about: .*\n", ""));
		Trial trial = ParserDrafter.run(without, in, List.of(), ParserRequests::problems);
		assertTrue(trial.problems().toString(), trial.problems().size() == 1 && trial.problems().toString().contains("add the line about:"));
		WrittenParser one = new WrittenParser("A:B", DocumentKind.HOLDING_CHANGE, OtherBanks.MOVED.signature(), OtherBanks.MOVED.script().replace("[\"Abgang\", \"Zugang\"]", "\"Zugang\""));
		assertFalse("What went out is about it, too, but was not read.", ParserDrafter.run(one, both, List.of(), ParserRequests::problems).isPassed());
	}

	/** Blocks instead of rows, one of them on two pages, below a letter and an overview that does not have the units. */
	public void testPositionsInParts() {
		ParseResult result = read(OtherBanks.FUNDS, OtherBanks.funds());
		assertEquals("[Muster Welt Fonds 12.500 1250.00, Muster Dividende 10.000 500.00]", result.snapshots().get(0).positions().stream()
			.map(position -> position.name() + " " + position.quantity() + " " + position.value().setScale(2)).toList().toString());
	}

	/** Headers of three lines with days in them, two of them printed as one text, and one close to another. The number of a register at the foot of a page is no row. */
	public void testHeadersOfSeveralLines() {
		String script = """
			bank: "Fondshaus Muster"
			day: $doc.bankTextAfter("Vermögensbericht zum")
			positions: $doc.bankRows(["ISIN", "Name des Fonds", "Wert"], before: "Anteile zum")
			positions.isin: $row["ISIN"]
			positions.name: $row["Name des Fonds"]
			positions.value: bankNumberIn($row["Wert"], 1)
			positions.quantity: $row["Teil-"]
			total: $doc.bankTextBeside("Alles zusammen EUR")""";
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.DEPOT_STATEMENT, "pdf", script), OtherBanks.funds());
		assertEquals(FormReading.table(List.of(reading)), "[XX000TEST010 Muster Welt Fonds 1250.0, XX000TEST028 Muster Dividende 500.0]",
			reading.rows("positions").stream().map(row -> row.get("isin") + " " + row.get("name") + " " + row.get("value")).toList().toString());
		Trial trial = ParserDrafter.run(new WrittenParser("A:B", DocumentKind.DEPOT_STATEMENT, OtherBanks.FUNDS.signature(), script), OtherBanks.funds(), List.of(), ParserRequests::problems);
		assertTrue("No units, but a value: " + trial.problems(), trial.problems().toString().contains("has a value, but no units"));
	}

	/** Titles between the rows, a number between two headers, and another table with a header of the same name below the total. */
	public void testTableEnds() {
		ParseResult result = read(OtherBanks.TWO_TABLES, OtherBanks.twoTables());
		assertEquals("[7 MUSTER MASCHINENBAU AG TEST01, 120 BEISPIEL CHEMIE SE TEST02, 25 FONDS FÜR ALLES TEST03]", result.snapshots().get(0).positions().stream()
			.map(position -> position.quantity() + " " + position.name() + " " + position.wkn()).toList().toString());
		assertEquals("The same day with different texts behind it.", "2031-12-31", result.date().toString());

		// Without a total, too.
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.DEPOT_STATEMENT, "pdf", """
			positions: $doc.bankRows(["Bestand", "Papier", "Wert"])
			positions.isin: $row["Papier"]
			positions.quantity: $row["Bestand"]"""), lines("Bestand|Papier|>Wert", "1|XX000TEST010|>5,00", "2|XX000TEST028|>6,00", "", "", "Anzahl|Art|>Wert", "3|Aktien|>11,00"));
		assertEquals("[1, 2]", reading.rows("positions").stream().map(row -> row.get("quantity")).toList().toString());
		assertEquals("[Anzahl  Art  Wert]", reading.leftOut().toString());
	}

	/** The first or the last of several places. */
	public void testFirstAndLast() {
		ParseResult result = read(OtherBanks.BALANCES, OtherBanks.balances());
		assertEquals("-150 0.33", values(result));
		BinaryData file = lines("Stand am 01.02.2031|>10,00", "Stand am 05.02.2031|>20,00", "Stand am 28.02.2031|>30,00");
		assertEquals("10.00", entry(file, "net: $doc.bankLineAmount(\"Stand am\", which: \"first\")"));
		assertEquals("30.00", entry(file, "net: $doc.bankLineAmount(\"Stand am\", which: \"last\")"));
		assertEquals("2031-02-28", entry(file, "day: $doc.bankTextAfter(\"Stand am\", which: \"last\")"));
		String wrong = entry(file, "net: $doc.bankLineAmount(\"Stand am\")");
		assertTrue(wrong, wrong.contains("which: \"first\" or \"last\""));
		assertTrue(entry(file, "net: $doc.bankLineAmount(\"Stand am\", which: \"second\")").startsWith("ERROR"));
	}

	/** A label ends at the end of a word, also if its texts were printed one by one. */
	public void testLabelEndsWithTheWord() {
		for (boolean isByWord : new boolean[] { false, true }) {
			ArtificialPdf pdf = new ArtificialPdf();
			String[] labels = { "Kapitalertragsteuerfrei sind|10,00", "Kapitalertragsteuer|2,50-", "Kapitalertragsteuerliche Grundlage|8,00" };
			for (int n = 0; n < labels.length; n++) {
				String[] of = labels[n].split("\\|");
				if (isByWord) {
					pdf.words(60, 60 + 14 * n, of[0]);
				} else {
					pdf.text(60, 60 + 14 * n, of[0]);
				}
				pdf.text(400, 60 + 14 * n, "EUR").right(540, 60 + 14 * n, of[1]);
			}
			BinaryData file = OtherBanks.pdf(pdf, "x.pdf");
			assertEquals("[{kind=tax, label=Kapitalertragsteuer, amount=-2.50, received=false}]", entry(file, "charges: $doc.bankCharges({\"Kapitalertragsteuer\": \"tax\"})"));
			assertEquals("-2.50", entry(file, "net: $doc.bankTextBeside(\"Kapitalertragsteuer\")"));
			assertEquals("-2.50", entry(file, "net: $doc.bankLineAmount(\"Kapitalertragsteuer\")"));
		}
	}

	/** What an entry reads counts, not the text around it. */
	public void testSameValueInOtherTexts() {
		assertEquals("2031-03-05", entry(lines("Tag|05.03.2031,"), "day: $doc.bankTextBeside(\"Tag\")"));
		assertEquals("2031-03-05", entry(lines("am 05.03.2031, um 12 Uhr"), "day: $doc.bankTextAfter(\"am\")"));
		assertEquals("2031-12-31", entry(lines("Datum|31.12.2031 Blatt 7", "Text", "Datum|31.12.2031 - weiter"), "day: $doc.bankTextBeside(\"Datum\")"));
		assertEquals("10.00", entry(lines("Summe|10,00 EUR", "Text", "Summe|EUR 10,00"), "net: $doc.bankTextBeside(\"Summe\")"));
		assertTrue(entry(lines("Datum|31.12.2031", "Text", "Datum|30.12.2031"), "day: $doc.bankTextBeside(\"Datum\")").startsWith("ERROR 'Datum' is printed with different values"));
		assertTrue("Another day beside the wrong one.", entry(lines("Datum|31.12.2031 30.12.2031", "Text", "Datum|31.12.2031"), "day: $doc.bankTextBeside(\"Datum\")").startsWith("ERROR"));
	}

	/** An IBAN that is not printed in full is none. */
	public void testMaskedIban() {
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.PURCHASE, "pdf", "iban: $doc.bankTextBeside(\"IBAN\")"), lines("Kauf", "IBAN|DExx xxxx 1234 xxxx xxxx 99"));
		assertNull(reading.value("iban"));
		assertEquals(Map.of(), reading.errors());
		assertEquals("If no document has a full one, it is no error either.", Map.of(), reading.withoutUseless(List.of(reading)).errors());
		assertTrue(entry(lines("IBAN|unbekannt"), "iban: $doc.bankTextBeside(\"IBAN\")").startsWith("ERROR"));
	}

	/** The currency of a price follows from the gross amount. If it does not, the author is told which line to add. */
	public void testPriceWithoutCurrency() {
		String script = OtherBanks.SALE.script();
		for (String[] variant : new String[][] { { "98,50 %", "true" }, { "98,50", "true" }, { "0,985", "true" }, { "97,50", "false" } }) {
			Trial trial = ParserDrafter.run(new WrittenParser("A:B", DocumentKind.SALE, OtherBanks.SALE.signature(), script), OtherBanks.sale(variant[0]), List.of(), ParserRequests::problems);
			assertEquals(variant[0] + ": " + trial.problems(), Boolean.parseBoolean(variant[1]), trial.isPassed());
			assertEquals(variant[0], !trial.isPassed(), trial.problems().toString().contains("Add the line priceCurrency: \"EUR\" to the script"));
		}
	}

	/** The day and the text of a line, one text of the PDF for both in some rows or in all. */
	public void testTextOverTwoColumns() {
		String rows = """
			lines: $doc.bankRows(["Tag", "Was", "Wer", "Summe"])
			lines.day: $row["Tag"]
			lines.bookingText: $row["Was"]
			lines.counterparty: $row["Wer"]
			lines.amount: $row["Summe"]""";
		String expected = "[2031-03-05 Einkauf Laden Beispiel -1.50, 2031-03-06 Gehalt Beispiel Werke 2.50, 2031-03-07 Miete Erika Beispiel -3.50]";
		ArtificialPdf metrics = new ArtificialPdf();
		// The columns far from each other, and so close that there is a blank between the texts and nothing else.
		for (float was : new float[] { 150, 60 + metrics.widthOf("05.03.2031 ") }) {
			for (int joined = 0; joined < 3 * 8; joined++) {
				// The text may begin a little beside the header.
				float header = was + 4 * (joined / 8 - 1);
				ArtificialPdf pdf = new ArtificialPdf().text(60, 60, "Tag").text(header, 60, "Was").text(300, 60, "Wer").right(540, 60, "Summe");
				float y = 80;
				int row = 0;
				for (String line : new String[] { "05.03.2031|Einkauf|Laden Beispiel|-1,50", "06.03.2031|Gehalt|Beispiel Werke|2,50", "07.03.2031|Miete|Erika Beispiel|-3,50" }) {
					String[] parts = line.split("\\|");
					if ((joined & 1 << row++) != 0) {
						pdf.joined(60, y, parts[0], was, parts[1]);
					} else {
						pdf.text(60, y, parts[0]).text(was, y, parts[1]);
					}
					pdf.text(300, y, parts[2]).right(540, y, parts[3]);
					y += 14;
				}
				FormReading reading = reading(new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", rows), OtherBanks.pdf(pdf, "x.pdf"));
				assertEquals(was + " " + joined, expected, reading.rows("lines").stream()
					.map(line -> line.get("day") + " " + line.get("bookingText") + " " + line.get("counterparty") + " " + line.get("amount")).toList().toString());
			}
		}
	}

	/** Two texts close to each other are divided if the rows have two of them, but a long one that reaches below an empty neighbour is not. */
	public void testLongTextStaysWhole() {
		String headers = "lines: $doc.bankRows([\"Tag\", \"Was\", \"Notiz\", \"Summe\"])\nlines.bookingText: $row[\"Was\"]\nlines.purpose: $row[\"Notiz\"]";
		WrittenParser parser = new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", headers);
		ArtificialPdf metrics = new ArtificialPdf();
		// By chance, one of its words begins where the neighbour does.
		String text = "Rechnung über die Lieferung vieler schöner Dinge";
		for (float notice : new float[] { 150 + metrics.widthOf("Rechnung über die "), 220 }) {
			for (boolean isByWord : new boolean[] { false, true }) {
				ArtificialPdf pdf = new ArtificialPdf().text(60, 60, "Tag").text(150, 60, "Was").text(notice, 60, "Notiz").right(540, 60, "Summe");
				pdf.text(60, 80, "05.03.2031").right(540, 80, "1,00").text(60, 94, "06.03.2031").text(150, 94, "Miete").right(540, 94, "2,00").text(60, 108, "07.03.2031").text(150, 108, "Eine andere Lieferung im April")
					.right(540, 108, "3,00");
				if (isByWord) {
					pdf.words(150, 80, text);
				} else {
					pdf.text(150, 80, text);
				}
				assertEquals("[" + text + " null, Miete null, Eine andere Lieferung im April null]", reading(parser, OtherBanks.pdf(pdf, "x.pdf")).rows("lines").stream()
					.map(line -> line.get("bookingText") + " " + line.get("purpose")).toList().toString());
			}
		}

		// Here, a second text begins in each row.
		ArtificialPdf pdf = new ArtificialPdf().text(60, 60, "Tag").text(150, 60, "Was").text(150 + metrics.widthOf("Kauf "), 60, "Notiz").right(540, 60, "Summe");
		pdf.text(60, 80, "05.03.2031").text(150, 80, "Kauf im Laden").right(540, 80, "1,00").text(60, 94, "06.03.2031").text(150, 94, "Kauf unterwegs").right(540, 94, "2,00");
		assertEquals("[Kauf im Laden, Kauf unterwegs]", reading(parser, OtherBanks.pdf(pdf, "x.pdf")).rows("lines").stream().map(line -> line.get("bookingText") + " " + line.get("purpose")).toList().toString());
	}

	/** In which order the headers are asked for says nothing about the table. */
	public void testOrderOfHeaders() {
		int tables = 0;
		Pattern rows = Pattern.compile("bankRows\\(\\[(.*?)\\]");
		Map<WrittenParser, BinaryData> all = new LinkedHashMap<>(OtherBanks.ALL);
		all.put(new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", """
			to: "31.03.2031"
			lines: $doc.bankRows(["Tag", "Text", "Summe"])
			lines.day: $row["Tag"]
			lines.amount: $row["Summe"]
			lines.purpose: $row["Text"]"""), lines("Tag|Text|>Summe", "|Alter Saldo|>100,00", "05.03.|Laden|>-20,00", "06.03.|Werke|>1,00", "|Neuer Saldo|>81,00"));
		// The amount is printed first.
		all.put(new WrittenParser("A:C", DocumentKind.ACCOUNT_STATEMENT, "pdf", """
			to: "31.03.2031"
			lines: $doc.bankRows(["Summe", "Tag", "Text"])
			lines.day: $row["Tag"]
			lines.amount: $row["Summe"]
			lines.purpose: $row["Text"]"""), lines("Summe|Tag|Text", "100,00||Alter Saldo", "-20,00|05.03.|Laden", "1,00|06.03.|Werke", "81,00||Neuer Saldo"));
		for (Map.Entry<WrittenParser, BinaryData> entry : all.entrySet()) {
			WrittenParser parser = entry.getKey();
			Matcher matcher = rows.matcher(parser.script());
			if (!matcher.find()) {
				continue;
			}
			tables++;
			String list = parser.kind() == DocumentKind.ACCOUNT_STATEMENT ? "lines" : "positions";
			String expected = null;
			for (List<String> headers : permutations(List.of(matcher.group(1).split(", ")))) {
				String script = parser.script().replace(matcher.group(1), String.join(", ", headers));
				FormReading reading = reading(new WrittenParser(parser.documentType(), parser.kind(), parser.signature(), script), entry.getValue());
				String found = reading.rows(list) + "\n" + reading.errors() + "\n" + reading.leftOut();
				if (expected == null) {
					expected = found;
					assertFalse(found, reading.rows(list).isEmpty());
					assertEquals(found, Map.of(), reading.errors());
				}
				assertEquals(parser.documentType() + " " + headers, expected, found);
			}
		}
		assertEquals(8, tables);
	}

	private static List<List<String>> permutations(List<String> all) {
		if (all.isEmpty()) {
			return List.of(List.of());
		}
		List<List<String>> result = new ArrayList<>();
		for (String first : all) {
			for (List<String> rest : permutations(all.stream().filter(other -> !other.equals(first)).toList())) {
				result.add(Stream.concat(Stream.of(first), rest.stream()).toList());
			}
		}
		return result;
	}

	/** A time in which nothing was booked has one balance, which is the first and the last one. */
	public void testEmptyPeriod() {
		String script = """
			bank: "Testbank"
			iban: $doc.bankTextBeside("IBAN")
			openingDay: $doc.bankTextAfter("Saldo per", which: "first")
			to: $doc.bankTextAfter("Saldo per", which: "last")
			openingBalance: $doc.bankLineAmount("Saldo per", which: "first")
			closingBalance: $doc.bankLineAmount("Saldo per", which: "last")
			lines: $doc.bankRows(["Tag", "Text", "Summe"])
			lines.day: $row["Tag"]
			lines.amount: $row["Summe"]
			lines.purpose: $row["Text"]""";
		WrittenParser parser = new WrittenParser("Testbank:Auszug", DocumentKind.ACCOUNT_STATEMENT, "pdf\nTestbank\nSaldo per\nIBAN", script);
		String[] head = { "Testbank", "IBAN|DE02120300000000202051", "Tag|Text|>Summe" };
		// With the headers of the table and without them.
		for (int count : new int[] { 3, 2 }) {
			String[] lines = Stream.concat(Stream.of(head).limit(count), Stream.of("|Saldo per 31.03.2031|>100,00")).toArray(String[]::new);
			ParseResult result = read(parser, lines(lines));
			assertEquals(0, result.transactions().size());
			assertEquals("100.00 100.00 " + LocalDate.of(2031, 3, 31), result.openingBalance().totalValue() + " " + result.closingBalance().totalValue() + " " + result.closingBalance().snapshotDate());
			assertNull("No first day is known.", result.period().from());
		}
		// With a line, there has to be a time before it.
		Trial trial = ParserDrafter.run(parser, lines(head[0], head[1], head[2], "31.03.2031|Laden|>0,00", "|Saldo per 31.03.2031|>100,00"), List.of(), ParserRequests::problems);
		assertTrue(trial.problems().toString(), trial.problems().toString().contains("before it begins"));
	}

	private static Trial trial(DocumentKind kind, String script, String... lines) {
		return ParserDrafter.run(new WrittenParser("Testbank:Beleg", kind, "pdf\nTestbank\nBeleg über\nZur Auszahlung", script), lines(lines), List.of(), ParserRequests::problems);
	}

	/** An income that is printed in another currency only: the exchange rate has to fit what is paid and what is kept back. */
	public void testGrossInOtherCurrencyOnly() {
		String script = """
			bank: "Testbank"
			isin: $doc.bankTextBeside("Papier")
			day: $doc.bankTextBeside("Tag")
			originalAmount: $doc.bankLineAmount("Rohertrag")
			exchangeRate: $doc.bankLineAmount("Umrechnung")
			charges: $doc.bankCharges({"Kapitalertragsteuer": "tax", "Entgelt": "fee"})
			net: $doc.bankLineAmount("Zur Auszahlung")""";
		String[] lines = { "Testbank", "Beleg über einen Ertrag", "Papier|XX000TEST010", "Tag|05.03.2031", "Rohertrag|>USD 50,00", "Umrechnung EUR/USD|>1,1000", "Grundlage der Steuer|>45,46 EUR",
			"Kapitalertragsteuer|>11,36- EUR", "Zur Auszahlung|>34,09 EUR" };
		Trial trial = trial(DocumentKind.DIVIDEND, script, lines);
		assertEquals(List.of(), trial.problems());
		assertEquals("-45.45 11.36 34.09", values(trial.result()));
		assertEquals("The check that compares nothing is not said to have passed.", List.of("original amount / exchange rate = gross amount"),
			trial.result().checks().stream().map(CheckResult::name).toList());

		// The amount the tax is taken from is another one, and the author is told so.
		String wrong = trial(DocumentKind.DIVIDEND, script + "\ngross: $doc.bankLineAmount(\"Grundlage der Steuer\")", lines).problems().toString();
		assertTrue(wrong, wrong.contains("net 34.09") && wrong.contains("give that one as gross"));

		// What is kept back is not complete, whichever amount is printed for it.
		wrong = trial(DocumentKind.DIVIDEND, script.replace("Kapitalertragsteuer", "Solidaritätszuschlag"), lines).problems().toString();
		assertTrue(wrong, wrong.contains("original amount / exchange rate = gross amount"));
		for (String tax : new String[] { "11,33", "11,39" }) {
			String[] others = lines.clone();
			others[7] = "Kapitalertragsteuer|>" + tax + "- EUR";
			assertFalse(tax, trial(DocumentKind.DIVIDEND, script, others).isPassed());
		}

		// A rate with few digits says less.
		String[] rough = lines.clone();
		rough[5] = "Umrechnung EUR/USD|>1,10";
		rough[7] = "Kapitalertragsteuer|>11,46- EUR";
		assertEquals(List.of(), trial(DocumentKind.DIVIDEND, script, rough).problems());
		rough[7] = "Kapitalertragsteuer|>11,96- EUR";
		assertFalse(trial(DocumentKind.DIVIDEND, script, rough).isPassed());

		// Without the rate, nothing can be compared.
		String text = table(new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script.replaceFirst("exchangeRate.*\n", "")), lines(lines));
		assertTrue(text, text.contains("- gross: ERROR missing") && text.contains("exchangeRate"));
		text = table(new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script), lines(lines));
		assertFalse(text, text.contains("gross: ERROR"));

		// What is paid for a purchase includes the fee.
		String[] purchase = { "Testbank", "Beleg über einen Kauf", "Papier|XX000TEST010", "Tag|05.03.2031", "Menge|5", "Rohertrag|>USD 50,00", "Umrechnung EUR/USD|>1,1000", "Entgelt|>1,00 EUR",
			"Zur Auszahlung|>-46,45 EUR" };
		trial = trial(DocumentKind.PURCHASE, script + "\nquantity: $doc.bankTextBeside(\"Menge\")", purchase);
		assertEquals(List.of(), trial.problems());
		assertEquals("45.45 1.00 -46.45", values(trial.result()));
	}

	/** One label for an amount in EUR in one document and in another currency in the next: one expression does for both. */
	public void testGrossInEitherCurrency() {
		String script = """
			bank: "Testbank"
			isin: $doc.bankTextBeside("Papier")
			day: $doc.bankTextBeside("Tag")
			gross: $doc.bankLineAmount("Rohertrag")
			exchangeRate: $doc.bankLineAmount("Umrechnung")
			charges: $doc.bankCharges({"Kapitalertragsteuer": "tax"})
			net: $doc.bankLineAmount("Zur Auszahlung")""";
		String[] inEur = { "Testbank", "Beleg über einen Ertrag", "Papier|XX000TEST010", "Tag|05.03.2031", "Rohertrag|>45,45 EUR", "Kapitalertragsteuer|>11,36 EUR", "Zur Auszahlung|>34,09 EUR" };
		String[] foreign = { "Testbank", "Beleg über einen Ertrag", "Papier|XX000TEST010", "Tag|05.03.2031", "Rohertrag|>50,00 USD", "Umrechnung EUR/USD|>1,1000", "Kapitalertragsteuer|>11,36 EUR",
			"Zur Auszahlung|>34,09 EUR" };
		for (String[] lines : List.of(inEur, foreign)) {
			Trial trial = trial(DocumentKind.DIVIDEND, script, lines);
			assertEquals(List.of(), trial.problems());
			assertEquals("-45.45 11.36 34.09", values(trial.result()));
			assertEquals(lines == foreign ? "50.00 USD" : "null null", trial.result().fields().get("originalAmount") + " " + trial.result().fields().get("originalCurrency"));
		}
		WrittenParser parser = new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script);
		String text = table(parser, lines(inEur), lines(foreign));
		assertTrue(text, text.contains("- gross: [1] 45.45 [2] calculated from net and charges") && text.contains("- originalAmount: [1] empty [2] 50.00"));

		// The rate has to fit, and there has to be one.
		String[] others = foreign.clone();
		others[5] = "Umrechnung EUR/USD|>1,2000";
		assertTrue(trial(DocumentKind.DIVIDEND, script, others).problems().toString().contains("original amount / exchange rate = gross amount"));
		text = table(new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script.replaceFirst("exchangeRate.*\n", "")), lines(foreign));
		assertTrue(text, text.contains("- gross: ERROR missing") && text.contains("exchangeRate"));

		// The script has read another original amount: nobody knows which one is meant.
		text = table(new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script + "\noriginalAmount: $doc.bankLineAmount(\"Umrechnung\")"), lines(foreign));
		assertTrue(text, text.contains("- gross: ERROR this entry is an amount in EUR"));
	}

	/** A charge that is printed in another currency only is what the printed rate makes of it. Nothing else than rounding is smoothed over. */
	public void testChargeInOtherCurrency() {
		String script = """
			bank: "Testbank"
			isin: $doc.bankTextBeside("Papier")
			day: $doc.bankTextBeside("Tag")
			gross: $doc.bankLineAmount("Rohertrag")
			exchangeRate: $doc.bankLineAmount("Umrechnung")
			charges: $doc.bankCharges({"Auslagen der Lagerstelle": "fee", "Kapitalertragsteuer": "tax"})
			net: $doc.bankLineAmount("Zur Auszahlung")""";
		String[] head = { "Testbank", "Beleg über einen Ertrag", "Papier|XX000TEST010", "Tag|05.03.2031" };
		// 50,00 USD are 45,45 EUR, and 1,09 USD are 0,99 EUR.
		for (String charge : List.of("Auslagen der Lagerstelle|>USD 1,09", "Auslagen der Lagerstelle|>1,09 USD", "Auslagen der Lagerstelle|USD|>1,09")) {
			for (String gross : List.of("Rohertrag|>50,00 USD", "Rohertrag|>45,45 EUR")) {
				Trial trial = trial(DocumentKind.DIVIDEND, script, all(head, gross, charge, "Umrechnung EUR/USD|>1,1000", "Kapitalertragsteuer|>11,36 EUR", "Zur Auszahlung|>33,10 EUR"));
				assertEquals(charge + gross, List.of(), trial.problems());
				assertEquals(charge + gross, "-45.45 0.99 11.36 33.10", values(trial.result()));
			}
		}
		// The currency stands in the label.
		String inLabel = script.replace("Auslagen der Lagerstelle", "Auslagen in USD").replace("Rohertrag", "Rohertrag USD");
		Trial trial = trial(DocumentKind.DIVIDEND, inLabel,
			all(head, "Rohertrag USD|>50,00", "Auslagen in USD|>1,09", "Umrechnung EUR/USD|>1,1000", "Kapitalertragsteuer|>11,36 EUR", "Zur Auszahlung|>33,10 EUR"));
		assertEquals(List.of(), trial.problems());
		assertEquals("-45.45 0.99 11.36 33.10", values(trial.result()));

		// What the bank has rounded otherwise is a cent of the charge, in a purchase as well.
		trial = trial(DocumentKind.DIVIDEND, script, all(head, "Rohertrag|>45,45 EUR", "Auslagen der Lagerstelle|>1,09 USD", "Umrechnung EUR/USD|>1,1000", "Zur Auszahlung|>44,45 EUR"));
		assertEquals(List.of(), trial.problems());
		assertEquals("-45.45 1.00 44.45", values(trial.result()));
		trial = trial(DocumentKind.PURCHASE, script + "\nquantity: $doc.bankTextBeside(\"Menge\")",
			all(new String[] { "Testbank", "Beleg über einen Kauf", "Papier|XX000TEST010", "Tag|05.03.2031" }, "Menge|5", "Rohertrag|>45,45 EUR", "Auslagen der Lagerstelle|>1,09 USD", "Umrechnung EUR/USD|>1,1000", "Zur Auszahlung|>46,43 EUR"));
		assertEquals(List.of(), trial.problems());
		assertEquals("45.45 0.98 -46.43", values(trial.result()));
		// More than that is an error.
		trial = trial(DocumentKind.DIVIDEND, script, all(head, "Rohertrag|>45,45 EUR", "Auslagen der Lagerstelle|>1,09 USD", "Umrechnung EUR/USD|>1,1000", "Zur Auszahlung|>44,42 EUR"));
		assertTrue(trial.problems().toString(), trial.problems().size() == 1 && trial.problems().toString().contains("gross amount - deductions = end amount"));

		// Without a rate, or with that of another currency, nobody knows what it is in EUR.
		String[] without = all(head, "Rohertrag|>45,45 EUR", "Auslagen der Lagerstelle|>1,09 USD", "Zur Auszahlung|>44,46 EUR");
		String text = table(new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script), lines(without));
		assertTrue(text, text.contains("- charges: ERROR 'Auslagen der Lagerstelle' is printed in USD and there is no exchangeRate to convert it"));
		text = table(new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script), lines(all(head, "Rohertrag|>50,00 CHF", "Auslagen der Lagerstelle|>1,09 USD", "Umrechnung EUR/CHF|>1,1000", "Zur Auszahlung|>44,46 EUR")));
		assertTrue(text, text.contains("- charges: ERROR 'Auslagen der Lagerstelle' is printed in USD and exchangeRate is that of CHF"));
		text = table(new WrittenParser("A:B", DocumentKind.DIVIDEND, "pdf", script), lines(all(head, "Rohertrag|>50,00 USD", "Auslagen der Lagerstelle|>1,09 USD", "Umrechnung EUR/USD|>1,1000", "Zur Auszahlung|>44,46 EUR")));
		assertTrue(text, text.contains("- charges: fee 'Auslagen der Lagerstelle' 0.99 (USD 1.09)"));
	}

	/** The bank takes its costs abroad off before it converts the rest. The same script reads that with and without the gross amount in EUR. */
	public void testChargeBeforeConversion() {
		String script = """
			bank: "Testbank"
			isin: $doc.bankTextBeside("Papier")
			day: $doc.bankTextBeside("Tag")
			gross: $doc.bankLineAmount("Rohertrag")
			exchangeRate: $doc.bankLineAmount("Umrechnung")
			charges: $doc.bankCharges({"Auslagen der Lagerstelle": "fee", "Kapitalertragsteuer": "tax", "Solidaritätszuschlag": "tax"})
			net: $doc.bankLineAmount("Zur Auszahlung")""";
		String[] head = { "Testbank", "Beleg über einen Ertrag", "Papier|XX000TEST010", "Tag|05.03.2031", "Rohertrag|>50,00 USD", "Auslagen der Lagerstelle|>1,09 USD" };
		String[] foot = { "Kapitalertragsteuer|>11,12 EUR", "Solidaritätszuschlag|>0,61 EUR", "Zur Auszahlung|>32,73 EUR" };
		// 48,91 USD are 44,46 EUR, and 50,00 USD are 45,45 EUR.
		for (String[] between : List.of(
			new String[] { "Umrechnung EUR/USD|>1,1000" },
			new String[] { "Umrechnung EUR/USD|>1,1000", "Ertrag in Euro|>45,45 EUR" },
			new String[] { "Zwischenbetrag|>48,91 USD", "Umrechnung EUR/USD|>1,1000", "Betrag nach Umrechnung|>44,46 EUR" })) {
			Trial trial = trial(DocumentKind.DIVIDEND, script, all(all(head, between), foot));
			assertEquals(List.of(), trial.problems());
			assertEquals("-45.45 0.99 11.12 0.61 32.73", values(trial.result()));
			assertEquals("50.00 USD", trial.result().fields().get("originalAmount") + " " + trial.result().fields().get("originalCurrency"));
		}
		// A script that does not name the costs is refused, and its author is told what is missing.
		Trial trial = trial(DocumentKind.DIVIDEND, script.replace("\"Auslagen der Lagerstelle\": \"fee\", ", ""), all(all(head, "Umrechnung EUR/USD|>1,1000"), foot));
		String problems = trial.problems().toString();
		assertTrue(problems, trial.problems().size() == 1 && problems.contains("50.00 / 1.1000 = 45.45, net and charges give 44.46. A charge of 0.99 may be missing, maybe one in the other currency"));
		// Both amounts are printed, and the one in EUR is without the costs: it is not the gross one.
		trial = trial(DocumentKind.DIVIDEND, script.replace("gross: $doc.bankLineAmount(\"Rohertrag\")", "gross: $doc.bankLineAmount(\"Betrag nach Umrechnung\")\noriginalAmount: $doc.bankLineAmount(\"Rohertrag\")"),
			all(all(head, "Umrechnung EUR/USD|>1,1000", "Betrag nach Umrechnung|>44,46 EUR"), foot));
		problems = trial.problems().toString();
		assertTrue(problems, problems.contains("It would be right with another gross amount. If it is printed in another currency only, give that one as gross"));
	}

	private static String[] all(String[] head, String... more) {
		return Stream.concat(Stream.of(head), Stream.of(more)).toArray(String[]::new);
	}

	/** A table below the last balance explains what was booked before, and is no part of it. */
	public void testTableBelowBalance() {
		String rows = "lines: $doc.bankRows([\"Tag\", \"Vorgang\", \"Betrag\"])\nlines.day: $row[\"Tag\"]\nlines.purpose: $row[\"Vorgang\"]\nlines.amount: $row[\"Betrag\"]";
		String[] head = { "Testbank", "Tag|Vorgang|>Betrag" };
		String[] booked = { "|Anfangssaldo|>10,00", "05.03.2031|Miete|>-7,00", "31.03.2031|Zinsen|>1,25", "|Endsaldo|>4,25" };
		String[] explained = { "01.03.2031|Habenzins 0,50 %|>0,75", "16.03.2031|Habenzins 0,60 %|>0,50" };
		assertEquals("[-7.00, 1.25]", amounts(rows, lines(all(head, all(booked, explained)))));
		assertEquals("With a title.", "[-7.00, 1.25]", amounts(rows, lines(all(head, all(all(booked, "", "So wurde gerechnet"), explained)))));
		// Whatever is below it: the amount is on another line than the day, a sum and a list follow, or there is no day at all.
		for (String[] below : List.of(
			new String[] { "", "Abrechnung Vertrag 4711", "01.01.2031 bis 30.06.2031", "|Habenzins 0,50 % p.a.|>0,75", "|Zinsen|>0,75", "Rahmen|>2.500,00" },
			new String[] { "01.01.2031 bis 30.06.2031", "|Habenzins|>0,75", "01.07.2031 bis 31.12.2031", "|Habenzins|>0,50" },
			new String[] { "01.01.2031", "|Die Zinsen sind steuerpflichtig" },
			new String[] { "|Habenzins|>0,75", "|Zinsen|>0,75" })) {
			assertEquals(List.of(below).toString(), "[-7.00, 1.25]", amounts(rows, lines(all(head, all(booked, below)))));
		}
		// The amounts of the rows are below their days as well.
		String[] stacked = { "|Anfangssaldo|>10,00", "05.03.2031|Miete", "|Musterweg|>-7,00", "31.03.2031|Zinsen", "|für März|>1,25", "|Endsaldo|>4,25", "01.03.2031 bis 31.03.2031", "|Habenzins|>1,25" };
		assertEquals("[-7.00, 1.25]", amounts(rows, lines(all(head, stacked))));
		// A later balance says that the rows go on, and so do headers.
		String[] goesOn = all(all(booked, explained), "|Endsaldo|>5,50");
		assertEquals("[-7.00, 1.25, 0.75, 0.50]", amounts(rows, lines(all(head, goesOn))));
		assertEquals("[-7.00, 1.25, 0.75, 0.50]", amounts(rows, lines(all(head, all(all(booked, "Tag|Vorgang|>Betrag"), explained)))));
		// The balance of each day, and none at the end.
		assertEquals("[-7.00, 1.25, 0.75, 0.50]", amounts(rows,
			lines(all(head, "05.03.2031|Miete|>-7,00", "|Tagessaldo|>3,00", "06.03.2031|Zinsen|>1,25", "|Tagessaldo|>4,25", "07.03.2031|Gutschrift|>0,75", "08.03.2031|Gutschrift|>0,50"))));
		// Nothing is before it.
		assertEquals("[0.75, 0.50]", amounts(rows, lines(all(head, all(new String[] { "|Anfangssaldo|>10,00" }, explained)))));
		// At the end or the beginning of a page, it is a carry-over.
		for (boolean isEnd : new boolean[] { true, false }) {
			ArtificialPdf pdf = OtherBanks.lines(new ArtificialPdf(), all(head, isEnd ? booked : new String[] { booked[0], booked[1], booked[2] }));
			OtherBanks.lines(pdf.newPage(), isEnd ? explained : all(new String[] { booked[3] }, explained));
			assertEquals("[-7.00, 1.25, 0.75, 0.50]", amounts(rows, OtherBanks.pdf(pdf, "x.pdf")));
		}
		// A day at the foot of the page is no row below it.
		ArtificialPdf pdf = OtherBanks.lines(new ArtificialPdf(), all(head, all(booked, "", "", "", "", "", "", "31.12.2031", "Testbank eG")));
		OtherBanks.lines(pdf.newPage(), explained);
		assertEquals("[-7.00, 1.25, 0.75, 0.50]", amounts(rows, OtherBanks.pdf(pdf, "x.pdf")));
	}

	private static String amounts(String rows, BinaryData file) {
		FormReading reading = reading(new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", rows), file);
		assertEquals(Map.of(), reading.errors());
		return reading.rows("lines").stream().map(row -> row.get("amount")).toList().toString();
	}

	/** What is booked in an account has cents. More decimals are something else that is printed behind the amount. */
	public void testDecimalsOfAnAccount() {
		String script = """
			bank: "Testbank"
			to: $doc.bankTextBeside("Bis")
			openingBalance: $doc.bankLineAmount("Anfang")
			closingBalance: $doc.bankLineAmount("Ende")
			lines: $doc.bankRows(["Tag", "Vorgang", "Betrag"])
			lines.day: $row["Tag"]
			lines.amount: $row["Betrag"]""";
		for (String debit : List.of("$row[\"Betrag\"]", "bankDebitOrCredit($row[\"Betrag\"], null)")) {
			String text = table(new WrittenParser("A:B", DocumentKind.ACCOUNT_STATEMENT, "pdf", script.replace("$row[\"Betrag\"]", debit)),
				lines("Testbank", "Bis|31.03.2031", "Anfang|>10,00", "Ende|>3.418,261", "Tag|Vorgang|>Betrag", "05.03.2031|Miete|>-7,00", "06.03.2031|Strom|>-412,601"));
			assertTrue(text, text.contains("- closingBalance: ERROR an amount in EUR has two decimals, and this one has 3: something printed behind it was read with it: '3.418,261'"));
			assertTrue(text, text.contains("lines.amount: ERROR row 2: an amount in EUR has two decimals, and this one has 3"));
		}
	}

	/** A name that goes on below its first line. What has a label of its own is something else. */
	public void testSeveralLines() {
		BinaryData file = lines("Papier|Muster Welt", "|Anteile A", "Menge|5", "Preis|7", "Kennung|Bezeichnung|Ort", "4711|Beispiel Fonds|Lager", "|Thesaurierend", "", "", "|Ende");
		assertEquals("Muster Welt", entry(file, "security: $doc.bankTextBeside(\"Papier\")"));
		assertEquals("Muster Welt Anteile A", entry(file, "security: $doc.bankTextBeside(\"Papier\", lines: 2)"));
		assertEquals("Muster Welt Anteile A", entry(file, "security: $doc.bankTextBeside(\"Papier\", lines: 4)"));
		assertEquals("5", entry(file, "security: $doc.bankTextBeside(\"Menge\", lines: 2)"));
		assertEquals("Beispiel Fonds Thesaurierend", entry(file, "security: $doc.bankTextBelow(\"Bezeichnung\", lines: 3)"));
		assertEquals("Anteile A", entry(file, "security: $doc.bankTextBeside(\"Papier\", lines: 2).bankLine(2)"));
		// Behind the label in the same text.
		float left = 60 + new ArtificialPdf().widthOf("Papier: ");
		assertEquals("Muster Welt Anteile A", entry(OtherBanks.pdf(new ArtificialPdf().text(60, 60, "Papier: Muster Welt").text(left, 72, "Anteile A").text(60, 84, "Menge: 5"), "x.pdf"),
			"security: $doc.bankTextBeside(\"Papier\", lines: 3)"));
	}

	/** What the guide does not tell about a kind is not recommended for it. */
	public void testAdviceOfTheKind() {
		BinaryData file = lines("Summe|>10,00", "Text", "Summe|>20,00");
		assertTrue(entry(file, "net: $doc.bankLineAmount(\"Summe\")").contains("or bankParts if"));
		String statement = entry(file, "openingBalance: $doc.bankLineAmount(\"Summe\")");
		assertTrue(statement, statement.startsWith("ERROR 'Summe' is printed with different values") && !statement.contains("bankParts"));
	}

	/** Each kind of a charge may be paid to the customer. A minus beside it says nothing, so the author is told which one is meant the wrong way round. */
	public void testChargeReceived() {
		String script = """
			bank: "Testbank"
			isin: $doc.bankTextBeside("Papier")
			day: $doc.bankTextBeside("Tag")
			quantity: $doc.bankTextBeside("Menge")
			gross: $doc.bankLineAmount("Warenwert")
			charges: $doc.bankCharges({"Entgelt": "fee", "Gutgeschrieben": "%s"})
			net: $doc.bankLineAmount("Zur Auszahlung")""";
		String[] lines = { "Testbank", "Beleg über einen Kauf", "Papier|XX000TEST010", "Tag|05.03.2031", "Menge|5", "Warenwert|>100,00 EUR", "Entgelt|>8,00 EUR", "Gutgeschrieben|>-3,00 EUR",
			"Zur Auszahlung|>105,00 EUR" };
		Trial trial = trial(DocumentKind.PURCHASE, script.formatted("fee received"), lines);
		assertEquals(List.of(), trial.problems());
		assertEquals("[fee 8.00, fee -3.00]", trial.result().transactions().get(0).postings().stream()
			.filter(posting -> posting.account() instanceof AccountRef.Category).map(posting -> ((AccountRef.Category) posting.account()).category() + " " + posting.value()).toList().toString());

		String wrong = trial(DocumentKind.PURCHASE, script.formatted("fee"), lines).problems().toString();
		assertTrue(wrong, wrong.contains("if 'Gutgeschrieben' were \"fee received\""));
		wrong = trial(DocumentKind.PURCHASE, script.replace("\"fee\"", "\"fee received\"").formatted("fee received"), lines).problems().toString();
		assertTrue(wrong, wrong.contains("if 'Entgelt' were \"fee\""));
		lines[8] = "Zur Auszahlung|>106,00 EUR";
		wrong = trial(DocumentKind.PURCHASE, script.formatted("fee"), lines).problems().toString();
		assertFalse("Otherwise, nobody knows.", wrong.contains("were"));
	}

	/** Whatever is missing or wrong in a script is a problem of this entry: for every kind, every entry and every two of them. */
	public void testNothingThrows() throws Exception {
		// Not there, not printed, wrong text, wrong function, a number, and a value that is no text.
		String[] others = { null, "$doc.bankTextBeside(\"Nirgends\")", "\"Unsinn\"", "$doc.bankPage(99)", "\"0\"", "[1, 2]" };
		int count = 0;
		for (Map.Entry<WrittenParser, BinaryData> entry : OtherBanks.ALL.entrySet()) {
			WrittenParser parser = entry.getKey();
			assertTrue(parser.documentType(), ParserDrafter.run(parser, entry.getValue(), List.of(), ParserRequests::problems).isPassed());
			List<String> lines = parser.script().lines().toList();
			for (DocumentKind kind : DocumentKind.values()) {
				if (Form.of(kind) == Form.of(parser.kind())) {
					count += tried(parser, kind, lines, entry.getValue());
				}
			}
			for (int first = 0; first < lines.size(); first++) {
				for (String other : others) {
					List<String> one = OtherBanks.with(lines, first, other);
					count += tried(parser, parser.kind(), one, entry.getValue());
				}
				for (int second = first + 1; second < lines.size(); second++) {
					count += tried(parser, parser.kind(), OtherBanks.with(OtherBanks.with(lines, second, null), first, null), entry.getValue());
					count += tried(parser, parser.kind(), OtherBanks.with(OtherBanks.with(lines, second, others[2]), first, others[1]), entry.getValue());
				}
			}
		}
		assertTrue(String.valueOf(count), count > 2500);
	}

	private static int tried(WrittenParser parser, DocumentKind kind, List<String> lines, BinaryData file) {
		String script = String.join("\n", lines);
		try {
			WrittenParser changed = new WrittenParser(parser.documentType(), kind, parser.signature(), script);
			ParseResult result = ParserDrafter.run(changed, file, List.of("Max Mustermann"), ParserRequests::problems).result();
			ParseResult inUse = BankDocuments.read(file, List.of(changed));
			for (ParseResult read : new ParseResult[] { result, inUse }) {
				if (read != null) {
					ParserRequests.problems(read);
					FormMapping.again(read);
				}
			}
			return 1;
		} catch (Exception ex) {
			throw new AssertionError(parser.documentType() + " as " + kind + "\n" + script, ex);
		}
	}

	/** A period that is printed as months goes from the first day to the last one. */
	public void testPeriodOfMonths() {
		for (String period : List.of("Februar 2032", "02/2032", "Feb 2032")) {
			BinaryData file = lines("Testkasse", "Zeitraum|" + period);
			assertEquals("2032-02-01", entry(file, "from: $doc.bankTextBeside(\"Zeitraum\")"));
			assertEquals("2032-02-29", entry(file, "to: $doc.bankTextBeside(\"Zeitraum\")"));
		}
		BinaryData file = lines("Testkasse", "Zeitraum|November bis Januar 2031", "Stand|Januar 2031");
		assertEquals("2030-11-01", entry(file, "from: $doc.bankTextBeside(\"Zeitraum\")"));
		assertEquals("2031-01-31", entry(file, "to: $doc.bankTextBeside(\"Zeitraum\")"));
		assertTrue("A balance is of a day.", entry(file, "openingDay: $doc.bankTextBeside(\"Stand\")").startsWith("ERROR no day in the text"));
		assertTrue(entry(lines("Auszug|Nr. 3/2031"), "to: $doc.bankTextBeside(\"Auszug\")").startsWith("ERROR no day in the text, and no month with its year"));
	}

	public static Test suite() {
		return ParserTests.suite(TestFormScript.class);
	}

	/** The work for a page does not grow with the number of pages. What is allocated does not depend on the speed of the machine. */
	public void testManyPages() throws Exception {
		com.sun.management.ThreadMXBean thread = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
		// The first one loads the classes.
		int[] pages = { 10, 10, 60 };
		long[] allocated = new long[pages.length];
		for (int n = 0; n < pages.length; n++) {
			DocumentText document = DocumentText.load(longStatement(pages[n]).toPdf());
			FormScript script = FormScript.of("""
				bank: "Testbank"
				to: $doc.bankTextBeside("Bis")
				openingBalance: $doc.bankTextBeside("Stand vorher")
				closingBalance: $doc.bankTextBeside("Stand nachher")
				lines: $doc.bankRows(["Tag", "Vorgang", "Betrag"])
				lines.day: $row["Tag"]
				lines.amount: $row["Betrag"]
				lines.purpose: $row["Vorgang"]""");
			document.lines();
			long before = thread.getThreadAllocatedBytes(Thread.currentThread().threadId());
			FormReading reading = script.read(document, DocumentKind.ACCOUNT_STATEMENT);
			allocated[n] = thread.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before;
			assertEquals(Map.of(), reading.errors());
			assertEquals(30 * pages[n], reading.rows("lines").size());
		}
		assertTrue("Six times as many pages need " + allocated[2] + " bytes instead of " + allocated[1], allocated[2] < 8 * allocated[1]);
	}

	/** The headers are printed again on each page. */
	private static ArtificialPdf longStatement(int pages) {
		ArtificialPdf pdf = new ArtificialPdf();
		for (int page = 0; page < pages; page++) {
			if (page > 0) {
				pdf.newPage();
			} else {
				pdf.text(60, 40, "Bis").text(200, 40, "31.03.2031").text(60, 52, "Stand vorher").text(200, 52, "0,00 EUR");
			}
			pdf.text(60, 80, "Tag").text(160, 80, "Vorgang").right(520, 80, "Betrag");
			for (int row = 0; row < 30; row++) {
				pdf.text(60, 100 + 20 * row, "%02d.03.2031".formatted(Integer.valueOf(1 + row))).text(160, 100 + 20 * row, "Karte Laden " + (char) ('A' + row % 20)).right(520, 100 + 20 * row, "1,0" + row % 10);
			}
		}
		pdf.text(60, 760, "Stand nachher").text(200, 760, "%d,%02d EUR".formatted(Integer.valueOf(pages * 3135 / 100), Integer.valueOf(pages * 3135 % 100)));
		return pdf;
	}

}
