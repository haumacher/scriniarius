/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Documents a script reads without an error though they say something else than it takes them for: they are refused when the parser is
 * written as well as in use. Beside each of them stands one that looks like it and is right.
 */
@SuppressWarnings("javadoc")
public class TestRefusedDocuments extends BasicTestCase {

	private static final String[] HEAD = { "Testkasse Musterau", "Mitteilung an unsere Kundschaft", "Lager|4711 22" };

	private static final String SIGNATURE = "\nTestkasse Musterau\nMitteilung an\nLager";

	/** What a trade is read by, whatever it is. */
	private static final String TRADE = """
		bank: "Testkasse Musterau"
		portfolio: $doc.bankTextBeside("Lager")
		isin: $doc.bankTextBeside("Papier")
		day: $doc.bankTextBeside("Tag")
		quantity: $doc.bankTextBeside("Menge")
		price: $doc.bankTextBeside("Satz")
		gross: $doc.bankLineAmount("Warenwert")
		charges: $doc.bankCharges({"Entgelt": "fee", "Kapitalertragsteuer": "tax"})
		net: $doc.bankLineAmount("Endbetrag")""";

	private static final String INCOME = TRADE.replaceFirst("price: .*\n", "");

	private static final String LINES = """
		bank: "Testkasse Musterau"
		from: $doc.bankTextBeside("Zeitraum")
		to: $doc.bankTextBeside("Zeitraum")
		openingBalance: $doc.bankLineAmount("Saldo alt")
		closingBalance: $doc.bankLineAmount("Saldo neu")
		lines: $doc.bankRows(["Tag", "Text", "Betrag"])
		lines.day: $row["Tag"]
		lines.amount: $row["Betrag"]
		lines.purpose: $row["Text"]""";

	private static WrittenParser parser(DocumentKind kind, String script, boolean isPdf) {
		return new WrittenParser("Testkasse-Musterau:Beleg", kind, (isPdf ? "pdf" : "text") + SIGNATURE, script);
	}

	/** The values that are booked, or why nothing is. What is said when the parser is written has to be the same as in use. */
	private static String booked(DocumentKind kind, String script, BinaryData file, boolean isPdf) {
		WrittenParser parser = parser(kind, script, isPdf);
		Trial trial = ParserDrafter.run(parser, file, List.of(), ParserRequests::problems);
		ParseResult inUse = BankDocuments.read(file, List.of(parser));
		boolean isUsed = inUse != null && inUse.allChecksPassed();
		if (trial.isPassed()) {
			assertTrue("In use: " + (inUse == null ? "no parser" : inUse.failedChecks()), isUsed);
			return inUse.transactions().stream().flatMap(transaction -> transaction.postings().stream())
				.map(posting -> posting.value().signum() == 0 ? posting.amount().toPlainString() + " units" : posting.value().setScale(2).toPlainString()).collect(Collectors.joining(" "));
		}
		if (!isUsed) {
			return "REFUSED: " + trial.problems() + " " + (inUse == null ? "no parser" : inUse.failedChecks().stream().map(check -> check.name() + ": " + check.message()).toList());
		}
		// What only says something about the script stops it before it is used.
		return "NOT RELEASED: " + trial.problems();
	}

	private static String booked(DocumentKind kind, String script, String... lines) {
		return booked(kind, script, pdf(lines), true);
	}

	private static BinaryData pdf(String... lines) {
		return OtherBanks.pdf(OtherBanks.lines(new ArtificialPdf(), Stream.concat(Stream.of(HEAD), Stream.of(lines)).toArray(String[]::new)), "x.pdf");
	}

	private static BinaryData text(String... lines) {
		String text = "Testkasse Musterau\nMitteilung an unsere Kundschaft\nLager;4711 22\n" + String.join("\n", lines) + "\n";
		return BinaryDataFactory.createBinaryData(text.getBytes(StandardCharsets.UTF_8), "text/csv", "x.csv");
	}

	private static void assertRefused(String expected, String booked) {
		assertTrue(booked, booked.startsWith("REFUSED: ") && booked.contains(expected));
	}

	private static String[] trade(String title, String... more) {
		return Stream.concat(Stream.of(title, "Papier|XX000TEST010", "Tag|07.05.2031", "Menge|4 Stück", "Satz|>21,50 EUR", "Warenwert|>86,00 EUR"), Stream.of(more)).toArray(String[]::new);
	}

	private static void assertRefused(String message, String expected, String booked) {
		assertTrue(message + " " + booked, booked.startsWith("REFUSED: ") && booked.contains(expected));
	}

	private static String[] both(String[] first, String[] second) {
		return Stream.concat(Stream.of(first), Stream.of(second)).toArray(String[]::new);
	}

	// Signs and cancellations

	/** A cancelled income goes back. What a bank only says in words, TestPrintedTexts looks for. */
	public void testCancellation() {
		String[] right = { "Gutschrift einer Dividende", "Papier|XX000TEST010", "Tag|07.05.2031", "Warenwert|>62,40 EUR", "Kapitalertragsteuer|>15,60- EUR", "Endbetrag|>46,80 EUR" };
		assertEquals("-62.40 15.60 46.80", booked(DocumentKind.DIVIDEND, INCOME, right));
		String[] minus = right.clone();
		minus[3] = "Warenwert|>62,40- EUR";
		minus[4] = "Kapitalertragsteuer|>15,60 EUR";
		minus[5] = "Endbetrag|>46,80- EUR";
		assertRefused("minus", booked(DocumentKind.DIVIDEND, INCOME, minus));
		String[] net = right.clone();
		net[5] = "Endbetrag|>46,80- EUR";
		assertRefused("minus", booked(DocumentKind.DIVIDEND, INCOME, net));
	}

	/** One bank prints what is paid as negative, another one as positive. Money that comes is no purchase. */
	public void testSignOfTrade() {
		for (String[] amounts : new String[][] { { "86,00 EUR", "88,50 EUR" }, { "86,00 EUR", "88,50- EUR" }, { "-86,00 EUR", "-88,50 EUR" }, { "86,00 EUR", "88,50 S" } }) {
			String[] lines = trade("Kauf", "Entgelt|>2,50 EUR", "Endbetrag|>" + amounts[1]);
			lines[5] = "Warenwert|>" + amounts[0];
			assertEquals(amounts[1], "86.00 2.50 -88.50", booked(DocumentKind.PURCHASE, TRADE, lines));
		}
		assertRefused("net", booked(DocumentKind.PURCHASE, TRADE, trade("Kauf", "Entgelt|>2,50 EUR", "Endbetrag|>88,50 H")));
		String[] odd = trade("Kauf", "Entgelt|>2,50 EUR", "Endbetrag|>88,50 EUR");
		odd[5] = "Warenwert|>-86,00 EUR";
		assertRefused("gross", booked(DocumentKind.PURCHASE, TRADE, odd));
		assertRefused("minus", booked(DocumentKind.SALE, TRADE, trade("Verkauf", "Entgelt|>2,50 EUR", "Endbetrag|>-83,50 EUR")));
		assertRefused("minus", booked(DocumentKind.SALE, TRADE, trade("Verkauf", "Entgelt|>2,50 EUR", "Endbetrag|>83,50 S")));
		String[] units = trade("Verkauf", "Entgelt|>2,50 EUR", "Endbetrag|>83,50 EUR");
		units[3] = "Menge|-4 Stück";
		assertEquals("The units go.", "-86.00 2.50 83.50", booked(DocumentKind.SALE, TRADE, units));
	}

	// Units that come or go

	private static final String MOVED = """
		bank: "Testkasse Musterau"
		portfolio: $doc.bankTextBeside("Lager")
		isin: $doc.bankTextBeside("Papier")
		day: $doc.bankTextBeside("Tag")
		quantity: $doc.bankTextBeside("Menge")
		movement: """;

	/** Whether units come or go is printed, or follows from the sign beside their number. */
	public void testMovement() {
		String[] in = { "Umbuchung", "Vorgang|Eingang", "Papier|XX000TEST010", "Tag|07.05.2031", "Menge|4 Stück" };
		String[] out = { "Umbuchung", "Vorgang|Ausgang", "Papier|XX000TEST010", "Tag|07.05.2031", "Menge|4 Stück" };
		String read = MOVED + "$doc.bankTextBeside(\"Vorgang\")";
		assertEquals("4 units", booked(DocumentKind.HOLDING_CHANGE, read, in));
		assertEquals("-4 units", booked(DocumentKind.HOLDING_CHANGE, read, out));
		for (String constant : List.of("\"in\"", "[\"in\"].firstElement()", "$doc.bankHas(\"Ausgabe\") ? \"out\" : \"in\"", "true", "[true].firstElement()",
			"$doc.bankHas(\"Vorgang\") ? true : false")) {
			String result = booked(DocumentKind.HOLDING_CHANGE, MOVED + constant, out);
			assertTrue(result, !result.endsWith("units") && result.contains("movement"));
		}
		in[1] = "Vorgang|Zulauf";
		out[1] = "Vorgang|Ablauf";
		String compared = MOVED + "$doc.bankTextBeside(\"Vorgang\") == \"Zulauf\"";
		assertEquals("4 units", booked(DocumentKind.HOLDING_CHANGE, compared, in));
		assertEquals("-4 units", booked(DocumentKind.HOLDING_CHANGE, compared, out));
		assertRefused("Nobody knows the words of each bank.", "movement", booked(DocumentKind.HOLDING_CHANGE, read, out));
		in[1] = "Vorgang|Eingang";
		out[1] = "Vorgang|Ausgang";
		out[4] = "Menge|-4 Stück";
		assertEquals("-4 units", booked(DocumentKind.HOLDING_CHANGE, read, out));
		in[4] = "Menge|4- Stück";
		assertRefused("quantity", booked(DocumentKind.HOLDING_CHANGE, read, in));
		in[1] = "Vorgang|Sonstiges";
		assertRefused("movement", booked(DocumentKind.HOLDING_CHANGE, read, in));
		assertEquals("-4 units", booked(DocumentKind.HOLDING_CHANGE, MOVED + "$doc.bankTextBeside(\"Menge\")", in));
		in[4] = "Menge|4 Stück";
		assertRefused("movement", booked(DocumentKind.HOLDING_CHANGE, MOVED + "$doc.bankTextBeside(\"Menge\")", in));
	}

	// Parts of several accounts

	public void testPartsOfSeveralAccounts() {
		String script = TRADE.replace("$doc.", "$part.").replace("Lager", "Fach") + "\niban: $part.bankTextBeside(\"Konto\")\nparts: $doc.bankParts(\"Posten\")";
		String first = "Konto|DE02120300000000202051";
		String second = "Konto|DE89370400440532013000";
		String[] one = trade("Posten 1: Kauf", "Endbetrag|>86,00 EUR", "Fach|815 01", first);
		assertEquals("86.00 -86.00 86.00 -86.00", booked(DocumentKind.PURCHASE, script, both(one, trade("Posten 2: Kauf", "Endbetrag|>86,00 EUR", "Fach|815 01", first))));
		assertRefused("several", booked(DocumentKind.PURCHASE, script, both(one, trade("Posten 2: Kauf", "Endbetrag|>86,00 EUR", "Fach|815 02", first))));
		assertRefused("several", booked(DocumentKind.PURCHASE, script, both(one, trade("Posten 2: Kauf", "Endbetrag|>86,00 EUR", "Fach|815 01", second))));
		// One that does not say where it belongs is not booked where the other one does.
		for (String konto : List.of("Konto|DE12 3456 XXXX XXXX XXXX 00", "Konto|DE** **** **** **** 2051", "Hinweis|ohne")) {
			for (boolean isFirst : new boolean[] { true, false }) {
				String[] masked = trade("Posten 2: Kauf", "Endbetrag|>86,00 EUR", "Fach|815 01", konto);
				assertRefused("not read", booked(DocumentKind.PURCHASE, script, isFirst ? both(masked, one) : both(one, masked)));
			}
		}
		assertRefused("not read", booked(DocumentKind.PURCHASE, script, both(one, trade("Posten 2: Kauf", "Endbetrag|>86,00 EUR", first))));
		String[] neither = trade("Posten 1: Kauf", "Endbetrag|>86,00 EUR", "Fach|815 01");
		assertEquals("None says it, so a person does.", "86.00 -86.00 86.00 -86.00", booked(DocumentKind.PURCHASE, script, both(neither, trade("Posten 2: Kauf", "Endbetrag|>86,00 EUR", "Fach|815 01"))));
	}

	// Lines

	private static String[] statement(String opening, String closing, String... lines) {
		return both(new String[] { "Zeitraum|01.05.2031 - 31.05.2031", "Saldo alt|>" + opening, "Tag|Text|>Betrag" }, both(lines, new String[] { "Saldo neu|>" + closing }));
	}

	private static String[] export(String... lines) {
		return both(new String[] { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag" }, lines);
	}

	private static String exported(String script, String... lines) {
		return booked(DocumentKind.ACCOUNT_EXPORT, script.replaceFirst("openingBalance: .*\n", "").replaceFirst("closingBalance: .*\n", ""), text(lines), false);
	}

	/** A line below the table that cannot be taken apart is one of its rows, unless it is a balance or a sentence. */
	public void testLineOfAFileLeftOut() {
		assertEquals("-12.30 40.00", exported(LINES, export("03.05.2031;Laden;-12,30", "04.05.2031;Lohn;40,00")));
		assertEquals("-12.30", exported(LINES, export("03.05.2031;Laden;-12,30", "Saldo;27,70", "Alle Angaben ohne Gewähr.")));
		assertRefused("04.05.2031", exported(LINES, export("03.05.2031;Laden;-12,30", "04.05.2031;Lohn; Mai;40,00")));
		assertRefused("04.05.2031", exported(LINES, export("03.05.2031;Laden;-12,30", "04.05.2031;Lohn")));
		String[] hidden = both(new String[] { "Saldo alt;100,00", "Saldo neu;87,70" }, export("03.05.2031;Laden;-12,30", "04.05.2031;Lohn; Mai;40,00", "05.05.2031;Miete; Mai;-40,00"));
		assertRefused("Two lines that cancel each other.", "04.05.2031", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, text(hidden), false));
		assertRefused("99,00", exported(LINES, export("03.05.2031;Laden;-12,30", "Nachtrag;99,00")));
	}

	/** The day may be in any column, and be written in words. */
	public void testDayOfALineLeftOut() {
		String script = LINES.replace("\"Tag\", \"Text\", \"Betrag\"", "\"Text\", \"Tag\", \"Betrag\"");
		String[] table = { "Zeitraum;01.05.2031 - 31.05.2031", "Text;Tag;Betrag", "Laden;03.05.2031;-12,30" };
		assertEquals("-12.30", exported(script, table));
		assertRefused("Lohn", exported(script, both(table, new String[] { "", "Nr.;Name;Tag;Umsatz", "6;Lohn;04.05.2031;40,00" })));
		assertRefused("Lohn", exported(script, both(table, new String[] { "", "Nr.;Name;Tag;Umsatz", "Nr. 5;Lohn;4. Mai 2031;40,00" })));
		assertRefused("4. Mai", exported(LINES, both(export("03.05.2031;Laden;-12,30"), new String[] { "", "Tag;Nr.;Name;Umsatz", "4. Mai 2031;6;Lohn;40,00" })));
		String onPage = script.replaceFirst("openingBalance: .*\n", "").replaceFirst("closingBalance: .*\n", "");
		String[] page = { "Zeitraum|01.05.2031 - 31.05.2031", "Text|Tag|>Betrag", "Laden|03.05.2031|>-12,30" };
		assertEquals("-12.30", booked(DocumentKind.ACCOUNT_EXPORT, onPage, page));
		assertRefused("Lohn", booked(DocumentKind.ACCOUNT_EXPORT, onPage.replace("\"Tag\", \"Betrag\"]", "\"Tag\", \"Betrag\"], before: \"Vorgemerkt\""), both(page, new String[] { "", "", "Vorgemerkt", "Lohn|4. Mai 2031|>40,00" })));
	}

	/** The same on a page. Two lines that cancel each other leave the balances right. */
	public void testLineOfAPageLeftOut() {
		String script = LINES.replace("[\"Tag\", \"Text\", \"Betrag\"]", "[\"Tag\", \"Text\", \"Betrag\"], before: \"Weitere\"");
		assertEquals("-12.30", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, statement("100,00", "87,70", "03.05.2031|Laden|>-12,30")));
		String[] more = { "03.05.2031|Laden|>-12,30", "Weitere Umsätze", "05.05.2031|Lohn|>40,00", "06.05.2031|Miete|>-40,00" };
		assertRefused("05.05.2031", booked(DocumentKind.ACCOUNT_EXPORT, script.replaceFirst("openingBalance: .*\n", "").replaceFirst("closingBalance: .*\n", ""), statement("100,00", "87,70", more)));
		assertEquals("What explains the interest stands below the last balance.", "-12.30",
			booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(statement("100,00", "87,70", "03.05.2031|Laden|>-12,30"), new String[] { "", "", "Tag|Zinssatz|>Betrag", "04.05.2031|2,00 %|>87,70" })));
	}

	/** A table that is not found is none without rows. */
	public void testTableNotFound() {
		String[] lines = statement("100,00", "100,00", "05.05.2031|Lohn|>40,00", "06.05.2031|Miete|>-40,00");
		assertEquals("40.00 -40.00", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, lines));
		lines[2] = "Datum|Vorgang|>Umsatz";
		assertRefused("lines", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, lines));
		assertEquals("The headers, and no rows.", "", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, statement("100,00", "100,00")));
		assertEquals("No table.", "", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, "Zeitraum|01.05.2031 - 31.05.2031", "Saldo alt|>100,00", "Saldo neu|>100,00", "31.05.2031|Saldo|>100,00"));
	}

	/** What a column of its own says about the amount has to agree with what is read, whether the script uses it or not. */
	public void testColumnsOfCurrencyAndSign() {
		String header = "Tag;Text;Betrag;Währung";
		assertEquals("12.30 40.00", exported(LINES, "Zeitraum;01.05.2031 - 31.05.2031", header, "03.05.2031;Laden;12,30;EUR", "04.05.2031;Lohn;40,00;EUR"));
		assertRefused("SEK", exported(LINES, "Zeitraum;01.05.2031 - 31.05.2031", header, "03.05.2031;Laden;12,30;EUR", "04.05.2031;Lohn;40,00;SEK"));
		assertEquals("The amount that was converted beside the one that is booked.", "12.30",
			exported(LINES, "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;Währung;Ursprung;Währung", "03.05.2031;Laden;12,30;EUR;140,10;SEK"));

		String signs = "Tag;Text;Betrag;S/H";
		String[] rows = { "Zeitraum;01.05.2031 - 31.05.2031", signs, "03.05.2031;Laden;12,30;S", "04.05.2031;Lohn;40,00;H" };
		assertRefused("S/H", exported(LINES, rows));
		assertEquals("-12.30 40.00", exported(LINES.replace("$row[\"Betrag\"]",
			"bankDebitOrCredit($row[\"S/H\"] == \"S\" ? $row[\"Betrag\"] : null, $row[\"S/H\"] == \"H\" ? $row[\"Betrag\"] : null)"), rows));
		assertRefused("Also if there is only one of them.", "S/H", exported(LINES, rows[0], rows[1], rows[2]));
		rows[2] = "03.05.2031;Laden;-12,30;S";
		assertEquals("Both say the same.", "-12.30 40.00", exported(LINES, rows));
	}

	/** The balances prove the lines of an account in another currency, too, and EUR may be printed anywhere. */
	public void testAccountInOtherCurrency() {
		String[] lines = { "03.05.2031|Laden|>-12,30", "04.05.2031|Lohn|>40,00" };
		String[] note = { "", "", "Umrechnung in EUR auf Anfrage", "SEK|>11,4021" };
		assertEquals("A rate says nothing of the account.", "-12.30 40.00", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(statement("100,00", "127,70", lines), note)));
		assertEquals("Neither does what a line was paid in.", "-12.30",
			booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(statement("100,00", "87,70", "03.05.2031|Laden 140,10 SEK|>-12,30"), note)));
		assertRefused("SEK", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(new String[] { "Geführt in|SEK" }, both(statement("100,00", "127,70", lines), note))));
		assertRefused("SEK", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(new String[] { "Konto 4711 in SEK" }, both(statement("100,00", "127,70", lines), note))));
		assertRefused("SEK", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(statement("100,00 SEK", "127,70 SEK", lines), note)));
		assertRefused("SEK", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(statement("100,00", "127,70", lines), new String[] { "Stand 31.05.2031|127,70 SEK|>11,20 EUR" })));
		String[] headed = statement("100,00", "127,70", lines);
		headed[2] = "Tag|Text|>Betrag SEK";
		assertRefused("SEK", booked(DocumentKind.ACCOUNT_STATEMENT, LINES, both(headed, note)));
		assertRefused("SEK", exported(LINES, both(new String[] { "Alle Kurse in EUR", "Währung;SEK" }, export("03.05.2031;Laden;-12,30"))));
	}

	/** The same on a page, where a column has to be recognized by what is below its header. */
	public void testColumnsOfAPage() {
		String script = LINES.replaceFirst("openingBalance: .*\n", "").replaceFirst("closingBalance: .*\n", "");
		for (String[] column : new String[][] { { "Währung", "EUR", "SEK", "SEK" }, { "S/H", "H", "S", "S/H" }, { "Art", "Haben", "Soll", "Soll" }, { null, "EUR", "SEK", "SEK" }, { null, "H", "S", "S" } }) {
			for (boolean isLast : new boolean[] { true, false }) {
				String booked = booked(DocumentKind.ACCOUNT_EXPORT, script, table(column[0], isLast, column[1], column[2]), true);
				// A sign beside the amount may also be read with it, which is right, too. A currency never.
				if (column[3].equals("SEK") || !booked.equals("12.30 -40.00")) {
					assertRefused(column[3], booked);
				}
				assertEquals("12.30 40.00", booked(DocumentKind.ACCOUNT_EXPORT, script, table(column[0], isLast, column[1], column[1]), true));
			}
		}
	}

	/** In a column that has a known currency or sign, one that is not known is not passed over. */
	public void testUnknownTextInColumn() {
		for (String[] column : new String[][] { { "Währung", "EUR", "Franken" }, { "S/H", "H", "B" }, { "S/H", "+", "x" } }) {
			String[] rows = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;" + column[0], "03.05.2031;Laden;12,30;" + column[1], "04.05.2031;Lohn;40,00;" + column[2] };
			assertRefused(column[2], exported(LINES, rows));
			rows[3] = "04.05.2031;Lohn;40,00;";
			assertEquals("An empty cell says nothing.", "12.30 40.00", exported(LINES, rows));
		}
		String[] none = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;Hinweis", "03.05.2031;Laden;12,30;-", "04.05.2031;Lohn;40,00;-" };
		assertEquals("A dash in each row stands for nothing.", "12.30 40.00", exported(LINES, none));
		String[] words = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;Art", "03.05.2031;Laden;-12,30;Lastschrift", "04.05.2031;Lohn;40,00;Dauerauftrag" };
		assertEquals("The word is what the bank calls the line.", "-12.30 40.00", exported(LINES, words));
	}

	private static BinaryData table(String header, boolean isLast, String... cells) {
		ArtificialPdf pdf = OtherBanks.lines(new ArtificialPdf(), HEAD).text(60, 200, "Zeitraum").text(200, 200, "01.05.2031 - 31.05.2031");
		float x = isLast ? 500 : 380;
		float right = isLast ? 470 : 530;
		pdf.text(60, 230, "Tag").text(160, 230, "Text").right(right, 230, "Betrag");
		if (header != null) {
			pdf.text(x, 230, header);
		}
		pdf.text(60, 250, "03.05.2031").text(160, 250, "Laden").right(right, 250, "12,30").text(x, 250, cells[0]);
		pdf.text(60, 270, "04.05.2031").text(160, 270, "Lohn").right(right, 270, "40,00").text(x, 270, cells[1]);
		return OtherBanks.pdf(pdf, "x.pdf");
	}

	// One amount that is compared with itself

	/** Whatever the expressions look like, an amount is not confirmed by the same print on the page. */
	public void testSamePlace() {
		String[] lines = trade("Kauf", "Endbetrag|>86,00 EUR", "Courtage|>2,50 EUR", "Abzubuchen|>88,50 EUR");
		String script = TRADE.replace("$doc.bankLineAmount(\"Endbetrag\")", "%s").replace("$doc.bankLineAmount(\"Warenwert\")", "$doc.bankLineAmount(\"Endbetrag\")");
		for (String net : List.of("$doc.bankLineAmount(\"Endbetrag\")", "$doc.bankLineAmount([\"Endbetrag\"])", "$gross", "$doc.bankTextBeside(\"Endbetrag\")", "$doc.bankTextAfter(\"Endbetrag\")",
			"$doc.bankLineAmount([\"Endbetrag\", \"Betrag\"])")) {
			assertRefused(net, "net", booked(DocumentKind.PURCHASE, script.replace("%s", net), lines));
		}
		assertEquals("86.00 2.50 -88.50", booked(DocumentKind.PURCHASE, TRADE.replace("Endbetrag", "Abzubuchen").replace("Entgelt", "Courtage"), lines));
		// A document with one amount only has no charge, if the units and their price give it.
		String[] one = trade("Kauf");
		String single = TRADE.replace("Endbetrag", "Warenwert");
		assertEquals("86.00 -86.00", booked(DocumentKind.PURCHASE, single, one));
		assertEquals("An amount that has nothing to do with it.", "86.00 -86.00", booked(DocumentKind.PURCHASE, single, trade("Kauf", "Jahresgrenze|>640,00 EUR")));
		assertRefused("net", booked(DocumentKind.PURCHASE, single, trade("Kauf", "Courtage|>2,50 EUR", "Abzubuchen|>88,50 EUR")));
		assertRefused("net", booked(DocumentKind.PURCHASE, single, trade("Kauf", "Courtage|>2,50 EUR", "Börse|>1,20 EUR", "Abzubuchen|>89,70 EUR", "Jahresgrenze|>640,00 EUR")));
	}

	/** A number the script gives itself is none of the document, whatever it is called. */
	public void testConstantByAnotherName() {
		String[] lines = trade("Kauf", "Endbetrag|>86,00 EUR");
		for (String more : List.of("\nx: \"4\"", "\nx: $y\ny: [\"4\"].firstElement()", "\nx: \"4 Stück\".bankLine(1)")) {
			String result = booked(DocumentKind.PURCHASE, TRADE.replace("$doc.bankTextBeside(\"Menge\")", "$x") + more, lines);
			assertTrue(result, result.contains("of the script"));
		}
	}

	/** No text or number of the script becomes a value, whatever it has gone through. */
	public void testConstantByAFunction() {
		String[] lines = trade("Kauf", "Endbetrag|>86,00 EUR");
		for (String constant : List.of("ifElse($doc.bankHas(\"Kauf\"), \"7\", null)", "$doc.bankHas(\"Kauf\").ifElse(\"7\", null)", "regex(\"^.*$\").regexReplace($doc.bankTextBeside(\"Menge\"), \"7\")", "regex(\"x\").regexReplace(\"7\", \"\")",
			"{\"a\": \"7\"}.bankFindEntry(\"a\")", "[7, 8][0]", "$doc.bankHas(\"Kauf\") ? 7 : 8", "list(\"7\").firstElement()", "{x = \"7\"; $x}", "bankNumberIn(\"7 Stück\", 1)")) {
			for (String entry : List.of("quantity", "price", "gross", "net", "day", "isin", "paymentDay", "reference", "security")) {
				String script = TRADE.replaceFirst("(?m)^" + entry + ": .*$", "") + "\n" + entry + ": " + constant;
				String result = booked(DocumentKind.PURCHASE, script, lines);
				assertTrue(entry + ": " + constant + ": " + result, !result.startsWith("86") && result.contains("of the script"));
			}
		}
		for (String read : List.of("$doc.bankTextBeside(\"Art\") == \"Probe\" ? null : $doc.bankTextBeside(\"Menge\")", "regex(\"Stück|Anteile\").regexReplace($doc.bankTextBeside(\"Menge\"), \"\")",
			"$doc.bankTextBeside(\"Menge\").split(\" \")[0]", "$doc.bankHas(\"Anteile\") ? $doc.bankTextBeside(\"Anteile\") : $doc.bankTextBeside([\"Menge\", \"Zahl\"])",
			"[\"Kauf\", \"Zukauf\"].containsElement($doc.bankTextBeside(\"Art\")) ? null : $doc.bankTextBeside(\"Menge\")")) {
			assertEquals(read, "86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE.replaceFirst("quantity: .*", Matcher.quoteReplacement("quantity: " + read)), trade("Kauf", "Art|Order", "Endbetrag|>86,00 EUR")));
		}
		String unsigned = booked(DocumentKind.PURCHASE, TRADE.replace("$doc.bankLineAmount(\"Warenwert\")", "regex(\"[^0-9,]\").regexReplace($doc.bankLineAmount(\"Warenwert\"), \"\")"), lines);
		assertTrue(unsigned, unsigned.contains("loses the sign"));
	}

	public static Test suite() {
		return ParserTests.suite(TestRefusedDocuments.class);
	}

}
