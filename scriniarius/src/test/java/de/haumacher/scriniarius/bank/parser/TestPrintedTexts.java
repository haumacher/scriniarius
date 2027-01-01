/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Whether a document is booked by itself after another one of its parser was confirmed: only if it prints nothing new besides its values.
 */
@SuppressWarnings("javadoc")
public class TestPrintedTexts extends BasicTestCase {

	private static final List<String> PERSONS = List.of("Erika Beispiel", "Muster, Paul");

	private static final String[] HEAD = { "Testkasse Musterau", "Mitteilung an unsere Kundschaft", "Lager|4711 22" };

	private static final String TRADE = """
		bank: "Testkasse Musterau"
		portfolio: $doc.bankTextBeside("Lager")
		isin: $doc.bankTextBeside("Papier")
		security: $doc.bankTextBeside("Name")
		day: $doc.bankTextBeside("Tag")
		quantity: $doc.bankTextBeside("Menge")
		price: $doc.bankTextBeside("Satz")
		gross: $doc.bankLineAmount("Warenwert")
		charges: $doc.bankCharges({"Entgelt": "fee", "Kapitalertragsteuer": "tax"})
		net: $doc.bankLineAmount("Endbetrag")""";

	private static final String LINES = """
		bank: "Testkasse Musterau"
		from: $doc.bankTextBeside("Zeitraum")
		to: $doc.bankTextBeside("Zeitraum")
		lines: $doc.bankRows(["Tag", "Text", "Betrag"])
		lines.day: $row["Tag"]
		lines.amount: $row["Betrag"]
		lines.purpose: $row["Text"]""";

	private static WrittenParser parser(DocumentKind kind, String script, BinaryData file) {
		return new WrittenParser("Testkasse-Musterau:Beleg", kind, ("application/pdf".equals(file.getContentType()) ? "pdf" : "text") + "\nTestkasse Musterau\nMitteilung an\nLager", script);
	}

	/** Lets a document pass that has no other texts than the known ones. */
	static BankDocuments.Review review(Collection<String> persons, Set<String> known, boolean isFailing) {
		return new BankDocuments.Review() {
			@Override
			public Collection<String> persons() {
				return persons;
			}

			@Override
			public Set<String> known(ParseResult result) {
				return known;
			}

			@Override
			public ParseResult review(ParseResult result, List<String> unknown) {
				return unknown.isEmpty() && !isFailing ? result : result.withChecks(List.of(new CheckResult(BankDocuments.UNKNOWN_TEXTS, false, String.join("; ", unknown))));
			}
		};
	}

	/** The new texts of a document, empty if it is booked by itself. What a parser does not read is no matter of texts. */
	private static String asked(DocumentKind kind, String script, BinaryData confirmed, BinaryData later) {
		PrintedTexts texts = BankDocuments.texts(confirmed, parser(kind, script, confirmed), PERSONS);
		assertNotNull("It is not read.", texts);
		Set<String> known = new HashSet<>(texts.all(Set.of()));
		// As if another document on another security had been confirmed, too. See testNameWithOtherWord().
		known.addAll(List.of("\uE0001 : andere", "\uE0002 : gesellschaft"));
		ParseResult result = BankDocuments.read(later, List.of(parser(kind, script, later)), review(PERSONS, known, false), "test");
		assertNotNull("It is not read.", result);
		List<CheckResult> failed = result.failedChecks();
		assertTrue(failed.toString(), failed.stream().allMatch(check -> check.name().equals(BankDocuments.UNKNOWN_TEXTS)));
		return failed.stream().map(CheckResult::message).collect(Collectors.joining());
	}

	private static String asked(DocumentKind kind, String[] confirmed, String[] later) {
		return asked(kind, TRADE, pdf(confirmed), pdf(later));
	}

	private static BinaryData pdf(String... lines) {
		return OtherBanks.pdf(OtherBanks.lines(new ArtificialPdf(), both(HEAD, lines)), "x.pdf");
	}

	private static BinaryData text(String... lines) {
		String text = "Testkasse Musterau\nMitteilung an unsere Kundschaft\nLager;4711 22\n" + String.join("\n", lines) + "\n";
		return BinaryDataFactory.createBinaryData(text.getBytes(StandardCharsets.UTF_8), "text/csv", "x.csv");
	}

	private static String[] both(String[] first, String... second) {
		return Stream.concat(Stream.of(first), Stream.of(second)).toArray(String[]::new);
	}

	private static String[] trade(String title, String... more) {
		return both(new String[] { title, "Papier|XX000TEST010", "Name|Muster Handels AG", "Tag|07.05.2031", "Menge|4 Stück", "Satz|>21,50 EUR", "Warenwert|>86,00 EUR" }, both(more, "Endbetrag|>86,00 EUR"));
	}

	private static String[] other(String title, String... more) {
		return both(new String[] { title, "Papier|XX000TEST028", "Name|Verkauf Dividende Storno SE", "Tag|9. Juni 2032", "Menge|30 Stück", "Satz|>2,00 EUR", "Warenwert|>60,00 EUR" },
			both(more, "Endbetrag|>60,00 EUR"));
	}

	/** Another security, amount and day say nothing about what a document is. */
	public void testSameTexts() {
		for (String[] months : new String[][] { { "März 2031", "Juli 2032" }, { "Mrz. 2031", "Jul. 2032" }, { "3/2031", "07/2032" } }) {
			assertEquals("", asked(DocumentKind.PURCHASE, trade("Abrechnung Kauf", "Zeitraum|" + months[0]), other("Abrechnung Kauf", "Zeitraum|" + months[1])));
		}
		String[] more = { "Seite|1 / 2", "Auftrag 77120 vom 03.05.2031, 09:14 Uhr", "Den Betrag buchen wir am 09.05.2031 ab." };
		String[] others = { "Seite|1 / 3", "Auftrag 9 vom 1. Juni 2032, 17:02 Uhr", "Den Betrag buchen wir am 11.06.2032 ab." };
		assertEquals("", asked(DocumentKind.PURCHASE, trade("Abrechnung Kauf", more), other("Abrechnung Kauf", others)));
	}

	/** Whatever word a bank has for it, a document that is something else has another text. */
	public void testOtherTransaction() {
		String[] purchase = trade("Abrechnung", "Art|Kauf", "Wir haben für Sie gekauft.");
		assertEquals("", asked(DocumentKind.PURCHASE, purchase, other("Abrechnung", "Art|Kauf", "Wir haben für Sie gekauft.")));
		assertEquals("Wir haben für Sie veräußert.", asked(DocumentKind.PURCHASE, purchase, other("Abrechnung", "Art|Kauf", "Wir haben für Sie veräußert.")));
		for (String title : List.of("Rückbuchung", "Korrektur", "Veräußerung", "Glattstellung")) {
			assertEquals(title, asked(DocumentKind.PURCHASE, purchase, other(title, "Art|Kauf", "Wir haben für Sie gekauft.")));
			assertEquals(title, asked(DocumentKind.PURCHASE, purchase, other("Abrechnung", "Art|" + title, "Wir haben für Sie gekauft.")));
		}
		// A sentence over several lines is one, wherever a line ends.
		String[] sentence = { "Wir haben heute aus Ihrem Lager für", "Ihre Rechnung an der Börse verkauft." };
		String[] broken = { "Wir haben heute aus Ihrem Lager für Ihre", "Rechnung an der Börse verkauft." };
		assertEquals("", asked(DocumentKind.SALE, trade("Abrechnung", sentence), other("Abrechnung", broken)));
		assertEquals("Wir haben heute aus Ihrem Lager für Ihre Rechnung an der Börse verkauft.", asked(DocumentKind.PURCHASE, trade("Abrechnung"), other("Abrechnung", sentence)));
	}

	/** A known word at a known label may be new together. */
	public void testKnownWordElsewhere() {
		String[] purchase = trade("Abrechnung", "Art|Kauf", "Weitere Aufträge|Verkauf");
		assertEquals("Art: Verkauf", asked(DocumentKind.PURCHASE, purchase, other("Abrechnung", "Art|Verkauf", "Weitere Aufträge|Verkauf")));
	}

	/** What is right is never refused for a word it has: once confirmed, it is known. */
	public void testWordOfOtherKind() {
		String[] purchase = trade("Abrechnung Kauf", "Gewinne|Werden ausgezahlt");
		assertEquals("Gewinne: Werden ausgezahlt", asked(DocumentKind.PURCHASE, trade("Abrechnung Kauf", "Gewinne|Werden angelegt", "Hinweis|Werden ausgezahlt"), purchase));
		assertEquals("", asked(DocumentKind.PURCHASE, purchase, other("Abrechnung Kauf", "Gewinne|Werden ausgezahlt")));
	}

	/** The side an amount is booked on, and another currency, are printed beside it. */
	public void testMarkOfAmount() {
		String[] in = trade("Abrechnung", "Kurswert am Platz|>120,00 CHF");
		assertEquals("", asked(DocumentKind.PURCHASE, in, other("Abrechnung", "Kurswert am Platz|>90,10 CHF")));
		assertTrue(asked(DocumentKind.PURCHASE, in, other("Abrechnung", "Kurswert am Platz|>90,10 SEK")).contains("SEK"));
		assertEquals("Zu Gunsten Ihres Lagers … haben wir … Stück gebucht.", asked(DocumentKind.PURCHASE, trade("Abrechnung", "Zu Lasten Ihres Lagers 4711 22 haben wir 4 Stück gebucht."),
			other("Abrechnung", "Zu Gunsten Ihres Lagers 4711 22 haben wir 30 Stück gebucht.")));
	}

	/** To whom it is addressed is nothing the bank says. */
	public void testAddress() {
		ArtificialPdf first = OtherBanks.lines(new ArtificialPdf(), both(HEAD, trade("Abrechnung", "Guten Tag Frau Beispiel,")));
		first.text(60, 600, "Frau").text(60, 612, "Erika Beispiel").text(60, 624, "Musterweg 3").text(60, 636, "99999 Beispielstadt");
		ArtificialPdf second = OtherBanks.lines(new ArtificialPdf(), both(HEAD, other("Abrechnung", "Guten Tag Frau Beispiel,")));
		second.text(60, 600, "Frau").text(60, 612, "BEISPIEL ERIKA").text(60, 624, "Am Anger 12 b").text(60, 636, "88888 Neustadt");
		assertEquals("", asked(DocumentKind.PURCHASE, TRADE, OtherBanks.pdf(first, "x.pdf"), OtherBanks.pdf(second, "x.pdf")));
	}

	/** Only a block below the name that ends with a place is an address, and only its streets and the place are hidden. */
	public void testNoAddress() {
		for (String last : List.of("1500 Stück", "2500 STK", "7000 EUR", "30000 Stück", "30000 EUR", "88888 Neustadt")) {
			ArtificialPdf first = OtherBanks.lines(new ArtificialPdf(), both(HEAD, trade("Abrechnung")));
			first.text(60, 600, "Erika Beispiel").text(60, 612, "Am Anger 12").text(60, 624, last);
			ArtificialPdf second = OtherBanks.lines(new ArtificialPdf(), both(HEAD, other("Abrechnung")));
			second.text(60, 600, "Erika Beispiel").text(60, 612, "Verkauf").text(60, 624, last);
			String asked = asked(DocumentKind.PURCHASE, TRADE, OtherBanks.pdf(first, "x.pdf"), OtherBanks.pdf(second, "x.pdf"));
			assertTrue(last + ": " + asked, asked.contains("Verkauf"));
		}
		for (boolean isBeside : new boolean[] { true, false }) {
			ArtificialPdf first = OtherBanks.lines(new ArtificialPdf(), both(HEAD, trade("Abrechnung")));
			ArtificialPdf second = OtherBanks.lines(new ArtificialPdf(), both(HEAD, other("Abrechnung")));
			second.text(200, 600, "Erika Beispiel").text(200, 612, "Verkauf 12").text(200, isBeside ? 624 : 660, "88888 Neustadt");
			if (isBeside) {
				second.text(60, 600, "Inhaber").text(60, 612, "Auftrag").text(60, 624, "Ort");
			}
			String asked = asked(DocumentKind.PURCHASE, TRADE, OtherBanks.pdf(first, "x.pdf"), OtherBanks.pdf(second, "x.pdf"));
			assertTrue(asked, asked.contains("Verkauf"));
		}
	}

	/** A script may take a word before the name for a part of it. It is the same in the next document, and a name is not. */
	public void testNameWithOtherWord() {
		WrittenParser parser = parser(DocumentKind.PURCHASE, TRADE, pdf());
		Set<String> known = new HashSet<>();
		String[][] names = { { "Kauf Ahorn AG", "Kauf Ahorn AG" }, { "Kauf Birke SE", "Kauf Birke SE" }, { "Kauf Dritte Ahorn SE", "" }, { "Verkauf Ahorn AG", "Verkauf Ahorn AG" } };
		for (String[] name : names) {
			String[] lines = trade("Abrechnung");
			lines[2] = "Name|" + name[0];
			ParseResult result = BankDocuments.read(pdf(lines), List.of(parser), review(PERSONS, known, false), "test");
			String asked = result.failedChecks().stream().map(CheckResult::message).collect(Collectors.joining());
			assertTrue(name[0] + ": " + asked, name[1].isEmpty() ? asked.isEmpty() : asked.endsWith(name[1]));
			known.addAll(BankDocuments.texts(pdf(lines), parser, PERSONS).all(Set.of()));
		}
	}

	/** What is printed between two rows with a distance of its own belongs to none of them. */
	public void testSectionOnAPage() {
		ArtificialPdf first = OtherBanks.lines(new ArtificialPdf(), both(HEAD, "Zeitraum|01.05.2031 - 31.05.2031", "Tag|Text|>Betrag", "03.05.2031|Laden|>-12,30", "04.05.2031|Lohn|>40,00"));
		ArtificialPdf second = OtherBanks.lines(new ArtificialPdf(), both(HEAD, "Zeitraum|01.06.2031 - 30.06.2031", "Tag|Text|>Betrag", "03.06.2031|Laden|>-12,30", "", "|Noch nicht gebucht", "04.06.2031|Lohn|>40,00"));
		assertEquals("Noch nicht gebucht", asked(DocumentKind.ACCOUNT_EXPORT, LINES, OtherBanks.pdf(first, "x.pdf"), OtherBanks.pdf(second, "x.pdf")));
	}

	/** How long it takes does not depend on how many persons there are. */
	public void testManyPersons() {
		String[] lines = both(new String[] { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag" },
			IntStream.range(0, 20000).mapToObj(n -> "03.05.2031;Laden " + n + " Anna Muster" + n % 300 + ";-12,30").toArray(String[]::new));
		BinaryData export = text(lines);
		WrittenParser parser = parser(DocumentKind.ACCOUNT_EXPORT, LINES, export);
		List<String> persons = IntStream.range(0, 300).mapToObj(n -> "Anna Muster" + n).toList();
		BankDocuments.texts(export, parser, List.of());
		long alone = millis(() -> BankDocuments.texts(export, parser, List.of()));
		long all = millis(() -> BankDocuments.texts(export, parser, persons));
		assertTrue(alone + " ms without persons, " + all + " ms with 300", all < 2 * alone + 1000);
	}

	private static long millis(Runnable action) {
		long start = System.nanoTime();
		action.run();
		return (System.nanoTime() - start) / 1_000_000;
	}

	/** The name of a security may be on two lines, or cut off where it is repeated. */
	public void testNameOfSecurity() {
		String[] first = both(trade("Abrechnung"), "Wir haben Muster Handels AG gebucht.", "Muster Handels AG");
		String[] second = both(other("Abrechnung"), "Wir haben Verkauf Dividende Storno SE gebucht.", "Verkauf Dividende");
		assertEquals("", asked(DocumentKind.PURCHASE, first, second));
		// Its name does not hide the word elsewhere.
		assertEquals("Verkauf", asked(DocumentKind.PURCHASE, first, both(second, "Verkauf")));
	}

	// Lines

	private static String exported(String[] confirmed, String... later) {
		return asked(DocumentKind.ACCOUNT_EXPORT, LINES, text(confirmed), text(later));
	}

	/** The lines of an export say what they want, but not its headers and not what stands around the table. */
	public void testExport() {
		String[] export = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag", "03.05.2031;Laden;-12,30", "04.05.2031;Lohn;40,00" };
		assertEquals("", exported(export, "Zeitraum;01.06.2031 - 30.06.2031", "Tag;Text;Betrag", "03.06.2031;Storno der Miete;-75,10"));
		assertEquals("Noch nicht gebucht", exported(export, both(export, "Noch nicht gebucht")));
		assertEquals("Hinweis: vorläufig", exported(both(export, "Hinweis;endgültig", "Stand;vorläufig"), both(export, "Hinweis;vorläufig", "Stand;vorläufig")));
	}

	/** A column nothing is read from has the same text in each line, or not. */
	public void testColumnNotRead() {
		String[] header = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;In" };
		String[] euro = both(header, "03.05.2031;Laden;-12,30;Euro-Konto", "04.05.2031;Lohn;40,00;Euro-Konto");
		assertEquals("", exported(euro, both(header, "05.05.2031;Miete;-7,00;Euro-Konto")));
		assertEquals("In: US-Dollar", exported(euro, both(header, "05.05.2031;Miete;-7,00;US-Dollar")));
		String[] varying = both(header, "03.05.2031;Laden;-12,30;Bar", "04.05.2031;Lohn;40,00;Karte 17");
		assertEquals("", exported(varying, both(header, "05.05.2031;Miete;-7,00;Karte 23")));
		assertEquals("Few texts are known one by one.", "In: US-Dollar", exported(varying, both(header, "05.05.2031;Miete;-7,00;US-Dollar", "06.05.2031;Strom;-9,00;Bar")));
		String[] many = both(header, IntStream.range(0, 14).mapToObj(n -> "03.05.2031;Laden;-12,30;Filiale " + (char) ('A' + n)).toArray(String[]::new));
		assertEquals("It has another text in each document.", "", exported(many, both(header, "05.05.2031;Miete;-7,00;Scheck")));
		assertEquals("In: " + IntStream.range(0, 14).mapToObj(n -> "Filiale " + (char) ('A' + n)).collect(Collectors.joining(", ")), exported(euro, many));
	}

	/** When another parser reads a column for an entry that was compared before, what is new in it still is. */
	public void testColumnReadSince() {
		BinaryData confirmed = text("Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;Merkmal", "03.05.2031;Laden;-12,30;endgültig", "04.05.2031;Lohn;40,00;endgültig");
		BinaryData later = text("Zeitraum;01.06.2031 - 30.06.2031", "Tag;Text;Betrag;Merkmal", "03.06.2031;Laden;-12,30;gesperrt", "04.06.2031;Lohn;40,00;endgültig");
		WrittenParser former = parser(DocumentKind.ACCOUNT_EXPORT, LINES, confirmed);
		WrittenParser reading = parser(DocumentKind.ACCOUNT_EXPORT, LINES + "\nlines.bookingText: $row[\"Merkmal\"]", confirmed);
		PrintedTexts before = BankDocuments.texts(confirmed, former, PERSONS);
		Set<String> known = before.all(Set.of());
		PrintedTexts now = BankDocuments.texts(later, reading, PERSONS);
		assertEquals("What an entry is read from says what it wants.", List.of(), now.unknown(BankDocuments.texts(confirmed, reading, PERSONS).all(Set.of())));

		Set<String> takenOver = BankDocuments.texts(confirmed, reading, PERSONS).takenOver(before, known);
		assertEquals(List.of("Merkmal: gesperrt"), now.unknown(takenOver));
		assertEquals(List.of(), BankDocuments.texts(confirmed, reading, PERSONS).unknown(takenOver));
		// What is confirmed then is known, and the column still is compared.
		Set<String> all = new HashSet<>(takenOver);
		all.addAll(now.all(takenOver));
		assertEquals(List.of(), now.unknown(all));
		assertTrue(BankDocuments.texts(later, reading, PERSONS).all(now.all(takenOver)).containsAll(now.all(takenOver)));
	}

	/** One cell with a number, or with a text that is in the purpose, too, says nothing about the other ones of its column. */
	public void testCellsOfColumn() {
		String[] header = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;In" };
		String[] euro = both(header, "03.05.2031;Laden;-12,30;Euro-Konto", "04.05.2031;Lohn;40,00;Euro-Konto");
		assertEquals("In: US-Dollar", exported(euro, both(header, "05.05.2031;Miete;-7,00;US-Dollar", "06.05.2031;Strom;-9,00;4711")));
		assertEquals("In: US-Dollar", exported(euro, both(header, "05.05.2031;US-Dollar getauscht;-7,00;US-Dollar", "06.05.2031;Strom;-9,00;Euro-Konto")));
	}

	/** Words for a debit beside amounts without any sign. */
	public void testWordsForDebit() {
		String[] header = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;Art" };
		String[] in = both(header, "03.05.2031;Laden;12,30;Gutschrift", "04.05.2031;Lohn;40,00;Zinsen");
		assertEquals("", exported(in, both(header, "05.05.2031;Miete;7,00;Gutschrift")));
		assertEquals("Art: Abgang", exported(in, both(header, "05.05.2031;Miete;7,00;Gutschrift", "06.05.2031;Strom;7,00;Abgang")));
	}

	/** As long as no amount has a sign, the word of the bank may be the only thing that says where the money goes. */
	public void testBookingTextWithoutSigns() {
		String script = LINES.replace("\"Text\", \"Betrag\"", "\"Text\", \"Betrag\", \"Vorgang\"") + "\nlines.bookingText: $row[\"Vorgang\"]";
		String[] header = { "Zeitraum;01.05.2031 - 31.05.2031", "Tag;Text;Betrag;Vorgang" };
		BinaryData in = text(both(header, "03.05.2031;Laden;12,30;Zufluss", "04.05.2031;Lohn;40,00;Zufluss"));
		assertEquals("", asked(DocumentKind.ACCOUNT_EXPORT, script, in, text(both(header, "05.05.2031;Miete;7,00;Zufluss"))));
		assertEquals("Vorgang: Abbuchung", asked(DocumentKind.ACCOUNT_EXPORT, script, in, text(both(header, "05.05.2031;Miete;7,00;Abbuchung"))));
		// Whatever it is taken for, a column with the same words again and again says what the lines are.
		String purpose = script.replace("lines.bookingText: ", "lines.counterparty: ");
		assertEquals("Vorgang: Abbuchung", asked(DocumentKind.ACCOUNT_EXPORT, purpose, in, text(both(header, "05.05.2031;Miete;7,00;Abbuchung"))));
		BinaryData signed = text(both(header, "03.05.2031;Laden;-12,30;Karte", "04.05.2031;Lohn;40,00;Zufluss"));
		assertEquals("Here the amounts say it.", "", asked(DocumentKind.ACCOUNT_EXPORT, script, signed, text(both(header, "05.05.2031;Miete;-7,00;Abbuchung"))));
	}

	/** What a line says on several lines of a page is no text of the bank. */
	public void testLinesOfAPage() {
		String[] first = { "Zeitraum|01.05.2031 - 31.05.2031", "Tag|Text|>Betrag", "03.05.2031|Laden|>-12,30", "|Schuhe und Hemden" , "04.05.2031|Lohn|>40,00" };
		String[] second = { "Zeitraum|01.06.2031 - 30.06.2031", "Tag|Text|>Betrag", "03.06.2031|Stadtwerke|>-75,10", "|Storno der Abrechnung", "|Verkauf von Strom", "04.06.2031|Lohn|>40,00" };
		assertEquals("", asked(DocumentKind.ACCOUNT_EXPORT, LINES, pdf(first), pdf(second)));
	}

	/** The same for a script that returns a whole result, which does not say which columns it has read. */
	public void testExportOfFormerVersion() {
		String script = """
			doc -> {
			  csv = $doc.bankCsv("UTF-8", ";");
			  rows = $csv.bankCsvTable(["Tag", "Text", "Betrag", "In"]).bankKeyRows(["Tag", "Text", "Betrag"], "x").bankNumberRows(false);
			  {
			    "kind": "AccountExport", "bank": "Testkasse Musterau", "account": {"document": true}, "date": bankDate("31.05.2031"), "fields": {"x": 1},
			    "transactions": $rows.map(row -> { {"executedAt": bankDate($row["Tag"]), "description": $row["Text"], "postings": [
			      {"account": {"document": true}, "amount": $row["Betrag"].bankNumber(), "value": $row["Betrag"].bankNumber(), "counterparty": $row["Text"], "sourceLine": $row["rowNumber"], "sourceLineHash": $row["rowKey"]}]}
			    }),
			    "checks": [bankCheck("there are lines", $rows.size() > 0, "")]
			  }
			}""";
		String header = "Tag;Text;Betrag;In";
		BinaryData euro = text(header, "03.05.2031;Laden;-12,30;Euro-Konto", "04.05.2031;Lohn;40,00;Euro-Konto");
		assertEquals("", asked(null, script, euro, text(header, "05.05.2031;Miete;-7,00;Euro-Konto")));
		assertEquals("US-Dollar", asked(null, script, euro, text(header, "05.05.2031;Miete;-7,00;US-Dollar")));
	}

	/** Units that come and go, and what a portfolio has, are asked about, too. */
	public void testHoldings() {
		String moved = TRADE.replaceFirst("(?s)price: .*", "") + "movement: $doc.bankTextBeside(\"Vorgang\") == \"Zulauf\"";
		String[] in = { "Papier|XX000TEST010", "Name|Muster Handels AG", "Tag|07.05.2031", "Menge|4 Stück", "Vorgang|Zulauf" };
		String[] more = { "Papier|XX000TEST028", "Name|Zweite Muster SE", "Tag|9. Juni 2032", "Menge|30 Stück", "Vorgang|Zulauf" };
		assertEquals("", asked(DocumentKind.HOLDING_CHANGE, moved, pdf(in), pdf(more)));
		more[4] = "Vorgang|Zulauf, vorläufig";
		assertEquals("Zulauf, vorläufig", asked(DocumentKind.HOLDING_CHANGE, moved, pdf(in), pdf(more)));
		String held = """
			bank: "Testkasse Musterau"
			portfolio: $doc.bankTextBeside("Lager")
			day: $doc.bankTextBeside("Stand")
			total: $doc.bankLineAmount("Summe")
			positions: $doc.bankRows(["Papier", "Name", "Menge", "Wert"])
			positions.isin: $row["Papier"]
			positions.name: $row["Name"]
			positions.quantity: $row["Menge"]
			positions.value: $row["Wert"]""";
		String[] table = { "Stand|31.05.2031", "Papier|Name|Menge|>Wert", "XX000TEST010|Muster Handels AG|4|>86,00", "Summe|>86,00" };
		String[] later = { "Stand|30.06.2031", "Papier|Name|Menge|>Wert", "XX000TEST010|Muster Handels AG|4|>88,00", "XX000TEST028|Zweite Muster SE|30|>60,00", "Summe|>148,00" };
		assertEquals("", asked(DocumentKind.DEPOT_VALUATION, held, pdf(table), pdf(later)));
		assertEquals("Geplante Aufträge", asked(DocumentKind.DEPOT_VALUATION, held, pdf(table), pdf(both(new String[] { "Geplante Aufträge" }, later))));
	}

	/** Balances that prove the lines leave nothing to ask, whatever else the document prints. */
	public void testProvenStatement() {
		String script = LINES + "\nopeningBalance: $doc.bankLineAmount(\"Saldo alt\")\nclosingBalance: $doc.bankLineAmount(\"Saldo neu\")";
		String[] statement = { "Zeitraum|01.05.2031 - 31.05.2031", "Saldo alt|>100,00", "Tag|Text|>Betrag", "03.05.2031|Laden|>-12,30", "Saldo neu|>87,70" };
		assertEquals("", asked(DocumentKind.ACCOUNT_STATEMENT, script, pdf(statement), pdf(both(statement, "", "Neue Bedingungen ab Juli", "Kontomodell|Komfort"))));
		String[] empty = { "Zeitraum|01.05.2031 - 31.05.2031", "Saldo alt|>100,00", "Tag|Text|>Betrag", "Keine weiteren Angaben", "Saldo neu|>100,00" };
		assertEquals("Without a line, nothing is proven.", "Keine weiteren Angaben", asked(DocumentKind.ACCOUNT_STATEMENT, script, pdf(statement), pdf(empty)));
	}

	/** A script that returns a whole result does not say what it has read, but the result does. */
	public void testParserOfFormerVersion() {
		String script = """
			doc -> {
			  value = label -> $doc.bankPage(0).bankValue([$label]);
			  position = {"depot": "471122", "isin": $value("Papier")};
			  amount = $value("Endbetrag").bankNumber();
			  {
			    "kind": "Purchase", "bank": "Testkasse Musterau", "account": $position, "date": $value("Tag").bankDate(), "fields": {"net": $amount},
			    "transactions": [{"executedAt": $value("Tag").bankDate(), "postings": [
			      {"account": $position, "amount": bankNumberIn($value("Menge"), 1), "value": $amount, "instrument": {"isin": $value("Papier"), "name": $value("Name")}},
			      {"account": {"category": "Cash"}, "amount": -$amount, "value": -$amount}]}],
			    "checks": [bankCheck("the amount is there", $amount != null, $amount)]
			  }
			}""";
		String[] later = other("Abrechnung Kauf");
		later[3] = "Tag|09.06.2032";
		assertEquals("", asked(null, script, pdf(trade("Abrechnung Kauf")), pdf(later)));
		later[0] = "Rückbuchung";
		assertEquals("Rückbuchung", asked(null, script, pdf(trade("Abrechnung Kauf")), pdf(later)));
	}

	/** Two parsers with the same signature: the one is taken whose confirmed documents look like this one. */
	public void testSeveralParsers() {
		BinaryData purchase = pdf(trade("Abrechnung Kauf"));
		WrittenParser buy = new WrittenParser("Testkasse-Musterau:Kauf", DocumentKind.PURCHASE, parser(DocumentKind.PURCHASE, TRADE, purchase).signature(), TRADE);
		WrittenParser sell = new WrittenParser("Testkasse-Musterau:Verkauf", DocumentKind.SALE, buy.signature(), TRADE);
		PrintedTexts bought = BankDocuments.texts(pdf(other("Abrechnung Kauf")), buy, PERSONS);
		PrintedTexts sold = BankDocuments.texts(pdf(other("Abrechnung Verkauf")), sell, PERSONS);
		BankDocuments.Review review = new BankDocuments.Review() {
			@Override
			public Collection<String> persons() {
				return PERSONS;
			}

			@Override
			public Set<String> known(ParseResult result) {
				return (result.documentType().equals(buy.documentType()) ? bought : sold).all(Set.of());
			}

			@Override
			public ParseResult review(ParseResult result, List<String> unknown) {
				return result;
			}
		};
		assertEquals(buy.documentType(), BankDocuments.read(pdf(other("Abrechnung Kauf")), List.of(buy, sell), review, "test").documentType());
		assertEquals(sell.documentType(), BankDocuments.read(pdf(other("Abrechnung Verkauf")), List.of(buy, sell), review, "test").documentType());
		assertNull("Nobody knows which one is right.", BankDocuments.read(pdf(other("Korrektur")), List.of(buy, sell), review, "test"));
		assertFalse(BankDocuments.isLike(purchase, sell, PERSONS, sold));
		assertTrue(BankDocuments.isLike(pdf(other("Abrechnung Verkauf")), sell, PERSONS, sold));
	}

	public static Test suite() {
		return ParserTests.suite(TestPrintedTexts.class);
	}

}
