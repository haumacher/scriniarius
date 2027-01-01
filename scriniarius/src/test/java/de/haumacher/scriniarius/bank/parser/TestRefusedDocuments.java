/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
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

	/** A parser of a former version makes the whole result, and its checks say nothing about what the document calls itself. */
	public void testParserOfFormerVersion() {
		String script = """
			doc -> {
			  value = label -> $doc.bankPage(0).bankValue([$label]);
			  position = {"depot": "471122", "isin": $value("Papier")};
			  amount = $value("Endbetrag").bankNumber();
			  {
			    "kind": "Purchase", "bank": "Testkasse Musterau", "account": $position, "date": $value("Tag").bankDate(), "fields": {"net": $amount},
			    "transactions": [{"executedAt": $value("Tag").bankDate(), "postings": [
			      {"account": $position, "amount": 4, "value": $amount, "instrument": {"isin": $value("Papier"), "name": "Fund"}},
			      {"account": {"category": "Cash"}, "amount": -$amount, "value": -$amount}]}],
			    "checks": [bankCheck("the amount is there", $amount != null, $amount)]
			  }
			}""";
		WrittenParser parser = parser(null, script, true);
		for (Map.Entry<String, String> title : Map.of("Abrechnung Kauf", "", "Umsatz", "", "Abrechnung Verkauf", "the document says a sale", "Storno Kauf", "cancel", "Dividende", "the document says").entrySet()) {
			ParseResult result = BankDocuments.read(pdf(trade(title.getKey(), "Endbetrag|86,00")), List.of(parser));
			assertNotNull(title.toString(), result);
			String failed = result.failedChecks().stream().map(check -> check.name() + ": " + check.message()).collect(Collectors.joining("\n"));
			assertTrue(title + ": " + failed, title.getValue().isEmpty() ? failed.isEmpty() : failed.startsWith(DocumentChecks.KIND) && failed.contains(title.getValue()));
		}
	}

	private static void assertRefused(String expected, String booked) {
		assertTrue(booked, booked.startsWith("REFUSED: ") && booked.contains(expected));
	}

	private static String[] trade(String title, String... more) {
		return Stream.concat(Stream.of(title, "Papier|XX000TEST010", "Tag|07.05.2031", "Menge|4 Stück", "Satz|>21,50 EUR", "Warenwert|>86,00 EUR"), Stream.of(more)).toArray(String[]::new);
	}

	// What the document calls itself

	/** A parser for purchases that is given a sale, and the other way round. Without charges, no amount says which one it is. */
	public void testDirection() {
		assertEquals("86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE, trade("Abrechnung über einen Kauf", "Endbetrag|>86,00 EUR")));
		assertEquals("-86.00 86.00", booked(DocumentKind.SALE, TRADE, trade("Abrechnung: Verkauf", "Endbetrag|>86,00 EUR")));
		for (String title : List.of("Abrechnung Verkauf", "Wertpapierverkauf", "Verkaufsabrechnung", "Settlement of a sale", "Rückzahlung")) {
			assertRefused("no parser", booked(DocumentKind.PURCHASE, TRADE, trade(title, "Endbetrag|>86,00 EUR")));
			assertEquals(title, "-86.00 86.00", booked(DocumentKind.SALE, TRADE, trade(title, "Endbetrag|>86,00 EUR")));
		}
		for (String title : List.of("Abrechnung Kauf", "Wertpapierkauf", "Kaufabrechnung", "Purchase")) {
			assertRefused("no parser", booked(DocumentKind.SALE, TRADE, trade(title, "Endbetrag|>86,00 EUR")));
			assertRefused("no parser", booked(DocumentKind.DIVIDEND, INCOME, trade(title, "Endbetrag|>86,00 EUR")));
			assertEquals(title, "86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE, trade(title, "Endbetrag|>86,00 EUR")));
		}
		for (String title : List.of("Dividende", "Ausschüttung", "Ertragsgutschrift", "Zinsgutschrift", "Dividend payment")) {
			assertRefused("no parser", booked(DocumentKind.PURCHASE, TRADE, trade(title, "Endbetrag|>86,00 EUR")));
			assertEquals(title, "-86.00 86.00", booked(DocumentKind.DIVIDEND, INCOME, trade(title, "Endbetrag|>86,00 EUR")));
		}
		// A buyer pays the interest, too.
		assertEquals("-86.00 86.00", booked(DocumentKind.INTEREST, INCOME, trade("Zinsen", "Endbetrag|>86,00 EUR")));
		assertEquals("86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE, trade("Kauf", "Endbetrag|>86,00 EUR", "Zinsen|>0,00 EUR")));
	}

	/** Both, or nothing that can be told apart. The script can say where the document says it, but not what. */
	public void testDirectionIsNotClear() {
		assertRefused("transaction", booked(DocumentKind.PURCHASE, TRADE, trade("Abrechnung", "Endbetrag|>86,00 EUR")));
		assertRefused("transaction", booked(DocumentKind.PURCHASE, TRADE, trade("Abrechnung Kauf / Verkauf", "Endbetrag|>86,00 EUR")));
		String[] both = trade("Abrechnung", "Art|Kauf", "Endbetrag|>86,00 EUR", "Früherer Auftrag|Verkauf");
		assertRefused("transaction", booked(DocumentKind.PURCHASE, TRADE, both));
		assertEquals("86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE + "\ntransaction: $doc.bankTextBeside(\"Art\")", both));
		assertRefused("transaction", booked(DocumentKind.SALE, TRADE + "\ntransaction: $doc.bankTextBeside(\"Art\")", both));
		// It is not for the script to say so.
		for (String constant : List.of("\"Kauf\"", "$doc.bankHas(\"Abrechnung\") ? \"Kauf\" : null")) {
			String result = booked(DocumentKind.PURCHASE, TRADE + "\ntransaction: " + constant, both);
			assertTrue(result, !result.startsWith("86") && result.contains("transaction"));
		}
		// In a sentence it is no title, and neither is a part of another word.
		assertEquals("86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE,
			trade("Abrechnung Kauf", "Endbetrag|>86,00 EUR", "Bei einem späteren Verkauf der Papiere fallen weitere Kosten an.", "Verkaufsprospekt|erhalten")));
		// Where the money goes says it, too, if there is no other word.
		assertEquals("86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE, trade("Abrechnung", "Endbetrag zu Ihren Lasten|>86,00 EUR")));
		assertRefused("transaction", booked(DocumentKind.PURCHASE, TRADE, trade("Abrechnung", "Endbetrag zu Ihren Gunsten|>86,00 EUR")));
		assertRefused("An income is not told from a sale.", "transaction", booked(DocumentKind.DIVIDEND, INCOME, trade("Abrechnung", "Endbetrag zu Ihren Gunsten|>86,00 EUR")));
	}

	/** A title in larger letters says more than what the page mentions, such as when the units were bought that are sold now. */
	public void testTitleInLargerLetters() {
		String[] lines = trade("Ihre Abrechnung", "Endbetrag|>86,00 EUR", "Kauf|03.02.2029");
		for (String title : List.of("Verkauf", "Kauf")) {
			ArtificialPdf pdf = OtherBanks.lines(new ArtificialPdf(), both(HEAD, lines)).size(14).text(60, 30, title);
			BinaryData file = OtherBanks.pdf(pdf, "x.pdf");
			String sale = booked(DocumentKind.SALE, TRADE, file, true);
			String purchase = booked(DocumentKind.PURCHASE, TRADE, file, true);
			assertEquals(title, title.equals("Kauf") ? "86.00 -86.00" : "-86.00 86.00", title.equals("Kauf") ? purchase : sale);
			assertRefused("no parser", title.equals("Kauf") ? sale : purchase);
		}
	}

	/** A security may be called anything. */
	public void testNameOfSecurity() {
		String script = TRADE + "\nsecurity: $doc.bankTextBeside(\"Name\")";
		for (String name : List.of("Muster Verkauf Handels AG", "Welt Dividende", "Storno Software SE")) {
			assertEquals(name, "86.00 -86.00", booked(DocumentKind.PURCHASE, script, trade("Kauf", "Name|" + name, "Endbetrag|>86,00 EUR")));
		}
	}

	private static void assertRefused(String message, String expected, String booked) {
		assertTrue(message + " " + booked, booked.startsWith("REFUSED: ") && booked.contains(expected));
	}

	/** Each part says itself what it is. */
	public void testDirectionOfParts() {
		String script = TRADE.replace("$doc.", "$part.").replace("$part.bankTextBeside(\"Lager\")", "$doc.bankTextBeside(\"Lager\")") + "\nparts: $doc.bankParts(\"Posten\")";
		String[] buy = trade("Posten 1: Kauf", "Endbetrag|>86,00 EUR");
		String[] sell = trade("Posten 2: Verkauf", "Endbetrag|>86,00 EUR");
		String[] again = trade("Posten 2: Kauf", "Endbetrag|>86,00 EUR");
		String[] bare = trade("Posten 2", "Endbetrag|>86,00 EUR");
		assertEquals("86.00 -86.00 86.00 -86.00", booked(DocumentKind.PURCHASE, script, both(buy, again)));
		assertRefused("transaction", booked(DocumentKind.PURCHASE, script, both(buy, sell)));
		assertRefused("The first part says nothing about the second.", "transaction", booked(DocumentKind.PURCHASE, script, both(buy, bare)));
		assertEquals("What is above all of them is about all.", "86.00 -86.00 86.00 -86.00",
			booked(DocumentKind.PURCHASE, script, both(new String[] { "Sammelabrechnung", "Ihre Käufe" }, both(trade("Posten 1", "Endbetrag|>86,00 EUR"), bare))));
	}

	private static String[] both(String[] first, String[] second) {
		return Stream.concat(Stream.of(first), Stream.of(second)).toArray(String[]::new);
	}

	// Signs and cancellations

	/** A cancelled income goes back. A bank may print it with a minus, or only say so. */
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
		for (String title : List.of("Storno einer Dividende", "Dividende - Stornierung", "Stornoabrechnung", "Cancellation of a dividend")) {
			String[] said = right.clone();
			said[0] = title;
			assertRefused("cancel", booked(DocumentKind.DIVIDEND, INCOME, said));
		}
		assertRefused("cancel", booked(DocumentKind.DIVIDEND, INCOME, both(right, new String[] { "Die Gutschrift vom 02.05.2031 haben wir hiermit storniert." })));
		assertEquals("What is possible has not happened.", "-62.40 15.60 46.80",
			booked(DocumentKind.DIVIDEND, INCOME, both(right, new String[] { "Der Auftrag kann nach der Ausführung nicht mehr storniert werden." })));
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
		for (String constant : List.of("\"in\"", "[\"in\"].firstElement()", "$doc.bankHas(\"Ausgabe\") ? \"out\" : \"in\"")) {
			assertRefused("movement", booked(DocumentKind.HOLDING_CHANGE, MOVED + constant, out));
		}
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
		assertEquals("86.00 -86.00", booked(DocumentKind.PURCHASE, TRADE.replace("Endbetrag", "Warenwert"), one));
	}

	/** A number the script gives itself is none of the document, whatever it is called. */
	public void testConstantByAnotherName() {
		String[] lines = trade("Kauf", "Endbetrag|>86,00 EUR");
		for (String more : List.of("\nx: \"4\"", "\nx: $y\ny: [\"4\"].firstElement()", "\nx: \"4 Stück\".bankLine(1)")) {
			String result = booked(DocumentKind.PURCHASE, TRADE.replace("$doc.bankTextBeside(\"Menge\")", "$x") + more, lines);
			assertTrue(result, result.contains("is a number of the script"));
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestRefusedDocuments.class);
	}

}
