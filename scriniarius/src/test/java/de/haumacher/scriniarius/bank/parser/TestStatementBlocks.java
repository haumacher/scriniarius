/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ArtificialStatementLayout.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.ValueParsers.BankAmount;

/**
 * Test of the general blocks added for statements printed as PDF: amounts with the signs and
 * debit/credit markers of bank statements, dates with short or missing years, IBANs in a text,
 * labels found tolerant of their printing, left-aligned table columns, rows merged over several
 * pages, the small print below a table, and a required value. Each on at least two layouts or
 * forms: {@link ArtificialBankStatement}, {@link ArtificialStatementLayout} in several printings,
 * {@link ArtificialDepotStatement} and {@link ArtificialHoldings}.
 */
@SuppressWarnings("javadoc")
public class TestStatementBlocks extends TestCase {

	private static void assertAmount(String expected, String currency, String text) {
		BankAmount amount = ValueParsers.bankAmount(text);
		assertEquals(text, 0, new BigDecimal(expected).compareTo(amount.amount()));
		assertEquals(text, currency, amount.currency());
		assertEquals(amount, ValueParsers.findBankAmount(text));
	}

	public void testBankAmount() {
		// Credits: unmarked, a plus, H.
		assertAmount("12.34", null, "12,34");
		assertAmount("12.34", null, "+12,34");
		assertAmount("12.34", null, "12,34+");
		assertAmount("12.34", null, "12,34 H");
		assertAmount("12.34", null, "H 12,34");
		assertAmount("12.34", null, "12,34 Haben");
		assertAmount("0.43", null, "0,43");
		assertAmount("12", null, "12");
		// Debits: a minus before or behind the number, S.
		assertAmount("-12.34", null, "-12,34");
		assertAmount("-12.34", null, "- 12,34");
		assertAmount("-12.34", null, "12,34-");
		assertAmount("-12.34", null, "12,34 -");
		assertAmount("-12.34", null, "−12,34");
		assertAmount("-12.34", null, "12,34 S");
		assertAmount("-12.34", null, "12,34S");
		assertAmount("-12.34", null, "S 12,34");
		assertAmount("-12.34", null, "12,34 Soll");
		// Thousands separators and currencies.
		assertAmount("1234567.89", null, "1.234.567,89");
		assertAmount("-1234.5", null, "1.234,50-");
		assertAmount("1000", "Euro", "1.000,00 Euro");
		assertAmount("1000", "EUR", "EUR 1.000,00");
		assertAmount("-250.5", "EUR", "250,50 S EUR");
		assertAmount("-250.5", "EUR", "250,50- EUR");
		assertAmount("-250.5", "EUR", "EUR -250,50");
		assertAmount("86.91", "€", "86,91 €");
		assertAmount("5", "USD", "5,00 USD H");

		for (String text : new String[] { null, "", "Euro", "siehe Anlage", "-12,34-", "12,34- S", "+12,34 H", "12.34",
			"1.23,45", "12,34 56,78", "12,34 EUR USD", "12,34 (EUR)", "12,34 Euro12", "14.01.2031", "S" }) {
			assertNull(text, ValueParsers.findBankAmount(text));
			try {
				ValueParsers.bankAmount(text);
				fail("No amount: " + text);
			} catch (ParseBlockException ex) {
				assertEquals("Amount (number with an optional sign or debit/credit marker and currency) expected: '" + text
					+ "'", ex.getMessage());
			}
		}
		assertEquals(Double.valueOf(-12.34), ParserFunctions.signedAmount("12,34-").get("amount"));
		assertNull(ParserFunctions.signedAmount("12,34-").get("currency"));
		assertNull(ParserFunctions.findSignedAmount("12,34--"));
	}

	public void testDates() {
		LocalDate statement = LocalDate.of(2032, 1, 5);

		// Full dates need no reference.
		assertEquals(LocalDate.of(2031, 3, 31), ValueParsers.findDate("31.03.2031", null));
		assertEquals(LocalDate.of(2031, 3, 1), ValueParsers.findDate(" 1.3.2031 ", statement));
		// Two digits: the year closest to the reference; without reference 2000 to 2069, 1970 to 1999.
		assertEquals(LocalDate.of(2031, 12, 30), ValueParsers.findDate("30.12.31", statement));
		assertEquals(LocalDate.of(1999, 12, 30), ValueParsers.findDate("30.12.99", LocalDate.of(2001, 1, 5)));
		assertEquals(LocalDate.of(2001, 1, 2), ValueParsers.findDate("02.01.01", LocalDate.of(1999, 12, 31)));
		assertEquals(LocalDate.of(2031, 12, 30), ValueParsers.findDate("30.12.31", null));
		assertEquals(LocalDate.of(1999, 12, 30), ValueParsers.findDate("30.12.99", null));
		// No year: the day closest to the reference, also across the turn of the year.
		assertEquals(LocalDate.of(2031, 12, 28), ValueParsers.findDate("28.12.", statement));
		assertEquals(LocalDate.of(2032, 1, 2), ValueParsers.findDate("02.01.", statement));
		assertEquals(LocalDate.of(2032, 1, 2), ValueParsers.findDate("2.1.", LocalDate.of(2031, 12, 30)));
		assertEquals(LocalDate.of(2032, 2, 29), ValueParsers.findDate("29.02.", LocalDate.of(2031, 6, 1)));
		assertNull(ValueParsers.findDate("28.12.", null));
		// No dates.
		for (String text : new String[] { null, "", "31.02.2031", "32.01.2031", "1.250,00", "12.34", "Abschluss",
			"31.03.2031 Abschluss", "31.03.20311", "31.03.203" }) {
			assertNull(text, ValueParsers.findDate(text, statement));
		}

		// All dates of a text: a period, a balance with its date, running text.
		assertEquals(List.of(LocalDate.of(2031, 1, 1), LocalDate.of(2031, 3, 31)),
			ValueParsers.dates("Zeitraum vom 01.01.2031 bis 31.03.2031.", null));
		assertEquals(List.of(LocalDate.of(2031, 3, 31)), ValueParsers.dates("Zeitraum vom 01.01. bis 31.03.2031", null));
		assertEquals(List.of(LocalDate.of(2031, 1, 1), LocalDate.of(2031, 3, 31)),
			ValueParsers.dates("01.01. - 31.03.31", LocalDate.of(2031, 4, 2)));
		assertEquals(List.of(LocalDate.of(2030, 12, 31)), ValueParsers.dates("vom 31.12.2030 1.000,00 Euro", null));
		assertEquals(List.of(), ValueParsers.dates("1.234.567,89 und 12,5 i. H. v. 0,25 um 08.09 Uhr", statement));
		assertEquals(List.of(), ValueParsers.dates(null, statement));
		assertEquals(ValueParsers.dates("28.12. und 02.01.", statement), ParserFunctions.dates("28.12. und 02.01.", statement));
		assertEquals(LocalDate.of(2031, 12, 28), ParserFunctions.findDate("28.12.", statement));
	}

	public void testIbans() {
		String first = ValueParsers.germanIban("70000099", "2233445566");
		String second = ValueParsers.germanIban("80000011", "5550001");
		String grouped = first.replaceAll("(.{4})(?=.)", "$1 ");

		assertEquals(List.of(first), ValueParsers.ibans("IBAN " + grouped));
		assertEquals(List.of(first), ValueParsers.ibans("IBAN: " + first + "   BIC TESTDEFFXXX"));
		assertEquals(List.of(second, first), ValueParsers.ibans("von " + second + " an\n" + grouped + " Sparrate"));
		// The form only: wrong check digits are an IBAN here.
		assertEquals(List.of("DE00" + first.substring(4)), ValueParsers.ibans("DE00" + first.substring(4)));
		// A foreign IBAN in groups.
		assertEquals(List.of("NL91ABNA0417164300"), ValueParsers.ibans("NL91 ABNA 0417 1643 00"));
		for (String text : new String[] { null, "", "DEUTSCHLAND 2031", "ISIN XX000TEST010", "Konto 2233445566",
			"x" + first, first.toLowerCase() }) {
			assertEquals(text, List.of(), ValueParsers.ibans(text));
		}
		assertEquals(List.of(first), ParserFunctions.ibans(grouped));
	}

	private static PageRegion whole(PageText page) {
		return PageRegion.of(page, null, null, null, null);
	}

	private static List<String> texts(List<TextRun> runs) {
		return runs.stream().map(TextRun::text).toList();
	}

	/**
	 * Labels printed as one run, word by word, in upper case, with a colon, and at the start of a
	 * run that goes on with the value.
	 */
	public void testLabels() throws IOException {
		// One run per label: the header, and the closing line of the table.
		PageText plain = DocumentText.load(ArtificialBankStatement.FIRST.toPdf()).page(0);
		List<TextRun> found = ParserFunctions.labels(whole(plain), "Neuer Saldo");
		assertEquals(List.of("Neuer Saldo", "Neuer Saldo"), texts(found));
		assertTrue(found.get(0).y() < found.get(1).y());
		assertEquals(plain.anchor("Neuer Saldo"), found.get(0));
		assertEquals(found.get(0), ParserFunctions.label(whole(plain), List.of("Saldo neu", "Neuer Saldo")));
		// Alternatives in reading order; the label is no part of another word.
		assertEquals(List.of("Datum", "Auszugsnummer"), texts(ParserFunctions.labels(whole(plain), List.of("Auszugsnummer",
			"Datum", "Auszug", "Konto"))));
		assertNull(ParserFunctions.findLabel(whole(plain), "Saldo"));
		// In a region.
		PageRegion below = PageRegion.of(plain, null, Double.valueOf(plain.anchor("Valuta").bottom()), null, null);
		assertEquals(found.get(1), ParserFunctions.findLabel(below, "neuer  saldo:"));

		// Word by word, upper case, colons.
		PageText words = DocumentText.load(new ArtificialStatementLayout().colons().upperCase().wordwise()
			.headerRow("Valuta", "Buchungstext", "Betrag (EUR)").tableBalance("1.000,00").page("1 von 1").toPdf()).page(0);
		found = ParserFunctions.labels(whole(words), List.of("Neuer Saldo"));
		assertEquals(List.of("NEUER SALDO:", "NEUER SALDO"), texts(found));
		TextRun first = words.anchor("NEUER");
		assertEquals(first.x(), found.get(0).x());
		assertEquals(first.y(), found.get(0).y());
		assertEquals(words.findFirstAfter(first.y() - 1, "SALDO:"::equals).orElseThrow().right(), found.get(0).right());
		assertEquals("AUSZUGSNUMMER:", ParserFunctions.label(whole(words), "Auszugsnummer").text());
		// At the start of a run that goes on: the share of the label.
		TextRun amount = ParserFunctions.label(whole(words), List.of("Euro", "Betrag"));
		TextRun run = words.anchor("BETRAG (EUR)");
		assertEquals("BETRAG", amount.text());
		assertEquals(run.x(), amount.x());
		assertEquals(run.w() / 2, amount.w(), 0.01);
		// The words of the running text of the page of notes are no label of several words.
		PageText notes = DocumentText.load(ArtificialBankStatement.FIRST.toPdf()).page(1);
		assertEquals(List.of("Neuer Saldo"), texts(ParserFunctions.labels(whole(notes), "Neuer Saldo")));
		assertNull(ParserFunctions.findLabel(whole(notes), "Alter Saldo"));

		// Another kind of document.
		PageText depot = DocumentText.load(ArtificialDepotStatement.ONE_PAGE.toPdf()).page(0);
		assertEquals(List.of("Depotinhaber:", "Direkt-Depot Nr.:", "Datum:", "Seite:"), texts(ParserFunctions.labels(
			whole(depot), List.of("Seite", "Datum", "Depotinhaber", "Direkt-Depot Nr."))));
		assertEquals(depot.anchor("ISIN (WKN):"), ParserFunctions.findLabel(whole(depot), "isin (wkn)"));

		try {
			ParserFunctions.label(whole(depot), List.of("Alter Saldo", "Saldo alt"));
			fail("No such label.");
		} catch (ParseBlockException ex) {
			assertEquals("Label not found: 'Alter Saldo' / 'Saldo alt'", ex.getMessage());
		}
		for (Object none : new Object[] { List.of(), "", List.of("Saldo", " : ") }) {
			try {
				ParserFunctions.labels(whole(depot), none);
				fail("No label.");
			} catch (ParseBlockException ex) {
				// Expected.
			}
		}
	}

	private static Map<String, Number> columns(Object... namesAndEdges) {
		Map<String, Number> result = new LinkedHashMap<>();
		for (int n = 0; n < namesAndEdges.length; n += 2) {
			result.put((String) namesAndEdges[n], (Number) namesAndEdges[n + 1]);
		}
		return result;
	}

	/**
	 * A long text that starts in a narrow left-aligned column is a cell of that column.
	 */
	public void testLeftAlignedColumns() throws IOException {
		// The statement: a note starting in the date column below the bookings.
		PageText page = DocumentText.load(new ArtificialStatementLayout().note("Fortsetzung auf der nächsten Seite")
			.page("1 von 2", booking("14.01.2031", "12,50", List.of("Gutschrift", "Erika Mustermann"), "Sparrate"))
			.page("2 von 2").toPdf()).page(0);
		TextRun header = page.anchor("Valuta");
		PageRegion region = PageRegion.of(page, null, Double.valueOf(header.bottom() + 2), null,
			Double.valueOf(page.anchor("Artificial Test Bank AG").y() - 1));
		Map<String, Number> columns = columns("date", Float.valueOf(header.x() - 2), "text",
			Float.valueOf(page.anchor("Vorgang").x() - 2), "amount", Float.valueOf(page.anchor("Euro").right() - 100));
		List<Map<String, String>> byCenter = TableRows.rows(region, columns, null, " ");
		assertEquals(List.of(Map.of("date", "14.01.2031", "text", "Gutschrift Erika Mustermann", "amount", "12,50"),
			Map.of("text", "Sparrate"), Map.of("text", "Fortsetzung auf der nächsten Seite")), byCenter);
		List<Map<String, String>> byStart = TableRows.rows(region, columns, null, " ", List.of("date", "text"));
		assertEquals(byCenter.subList(0, 2), byStart.subList(0, 2));
		assertEquals(Map.of("date", "Fortsetzung auf der nächsten Seite"), byStart.get(2));
		assertEquals(byStart, ParserFunctions.table(region, columns, null, null, List.of("date", "text")));
		assertEquals(byCenter, ParserFunctions.table(region, columns, null, null, null));

		// The depot statement: with a narrow first column, the name of a security starting in it.
		PageText depot = DocumentText.load(ArtificialDepotStatement.ONE_PAGE.toPdf()).page(0);
		TextRun info = depot.anchor("Wertpapier-Informationen");
		PageRegion table = PageRegion.of(depot, null, Double.valueOf(info.bottom() + 2), null,
			Double.valueOf(depot.findFirst(text -> text.startsWith("Anzahl Posten:")).orElseThrow().y() - 3));
		Map<String, Number> narrow = columns("info", Float.valueOf(info.x() - 2), "rest", Float.valueOf(info.x() + 20));
		assertEquals("ARTIFICIAL TECH FUND",
			TableRows.rows(table, narrow, null, " ", List.of("info")).get(0).get("info"));
		assertNull(TableRows.rows(table, narrow, null, " ").get(0).get("info"));

		try {
			TableRows.rows(table, narrow, null, " ", List.of("other"));
			fail("No such column.");
		} catch (ParseBlockException ex) {
			assertEquals("The left-aligned column 'other' is none of the table columns [info, rest]", ex.getMessage());
		}
	}

	private static Map<String, Object> row(Object... entries) {
		Map<String, Object> result = new LinkedHashMap<>();
		for (int n = 0; n < entries.length; n += 2) {
			result.put((String) entries[n], entries[n + 1]);
		}
		return result;
	}

	/**
	 * Rows read line by line are merged to the rows of the table: the lines of a statement on two
	 * pages, and the lines of the depot statement.
	 */
	public void testMergeRows() throws IOException {
		List<Map<String, Object>> lines = Arrays.asList(
			row("page", Integer.valueOf(0), "date", null, "text", "Fortsetzung"),
			row("page", Integer.valueOf(0), "text", "von oben"),
			row("page", Integer.valueOf(0), "date", "14.01.", "text", "Gutschrift", "amount", "12,50"),
			row("page", Integer.valueOf(0), "date", " ", "text", "Sparrate", "amount", null),
			row("page", Integer.valueOf(1), "text", "zweite Zeile", "amount", ""),
			row("page", Integer.valueOf(1), "date", "15.01.", "text", null, "amount", "3,21"),
			row("page", Integer.valueOf(1), "text", "Abschluss", "amount", "0,00"));
		List<Map<String, Object>> merged = ParserFunctions.mergeRows(lines, "date");
		assertEquals(3, merged.size());
		assertEquals(row("page", Integer.valueOf(0), "date", null, "text", "Fortsetzung\nvon oben"), merged.get(0));
		assertEquals(row("page", Integer.valueOf(0), "date", "14.01.", "text", "Gutschrift\nSparrate\nzweite Zeile",
			"amount", "12,50"), merged.get(1));
		assertEquals(row("page", Integer.valueOf(1), "date", "15.01.", "text", "Abschluss", "amount", "3,21\n0,00"),
			merged.get(2));
		// Merging again changes nothing.
		assertEquals(merged, ParserFunctions.mergeRows(merged, "date"));
		assertEquals(List.of(), ParserFunctions.mergeRows(List.of(), "date"));

		// The depot statement read line by line and merged is the table read with a key column.
		PageText depot = DocumentText.load(ArtificialDepotStatement.ONE_PAGE.toPdf()).page(0);
		PageRegion table = PageRegion.of(depot, null, Double.valueOf(depot.anchor("Depotbestand").bottom() + 2), null,
			Double.valueOf(depot.findFirst(text -> text.startsWith("Anzahl Posten:")).orElseThrow().y() - 3));
		Map<String, Number> columns = columns("quantity", Float.valueOf(depot.anchor("Depotbestand").x() - 2), "info",
			Float.valueOf(depot.anchor("Wertpapier-Informationen").x() - 2), "price",
			Float.valueOf(depot.anchor("Kurs/Dev.kurs").x() - 25), "value",
			Float.valueOf(depot.anchor("Kurs/Dev.kurs").right() + 5));
		assertEquals(TableRows.rows(table, columns, "quantity"),
			ParserFunctions.mergeRows(TableRows.rows(table, columns, null), "quantity"));

		try {
			ParserFunctions.mergeRows(List.of("no row"), "date");
			fail("No rows.");
		} catch (ParseBlockException ex) {
			assertEquals("Rows are dictionaries, found no row", ex.getMessage());
		}
	}

	/**
	 * The small print below a table: the footer of the statement and of the depot statement.
	 */
	public void testSmallPrint() throws IOException {
		PageText page = DocumentText.load(ArtificialBankStatement.FIRST.toPdf()).page(0);
		TextRun header = page.anchor("Valuta");
		PageRegion below = PageRegion.of(page, null, Double.valueOf(header.bottom()), null, null);
		TextRun small = ParserFunctions.findSmallRun(below, header.h() * 0.8);
		assertEquals(page.findFirstAfter(header.y(), "Artificial Test Bank AG"::equals).orElseThrow(), small);
		assertNull(ParserFunctions.findSmallRun(below, header.h() * 0.5));
		// Above the table, the sender line of the address block is small print.
		assertEquals("Artificial Test Bank AG   00000 Musterstadt",
			ParserFunctions.findSmallRun(whole(page), header.h() * 0.8).text());

		PageText depot = DocumentText.load(ArtificialDepotStatement.TWO_PAGES.toPdf()).page(1);
		TextRun label = depot.anchor("Gesamtkurswert");
		TextRun footer = ParserFunctions.findSmallRun(PageRegion.of(depot, null, Double.valueOf(label.bottom()), null,
			null), label.h() * 0.8);
		assertTrue(footer.text().startsWith("Artificial Test Bank AG"));
	}

	/**
	 * A table of texts of a bank, looked up tolerant of spelling: the booking texts of the export of an
	 * account and of the printed statement.
	 */
	public void testFindEntry() {
		Map<String, Object> kinds = row("Gutschrift", "Credit", "Lastschrift", "DirectDebit", "Lastschrifteinzug",
			"Debit", "Zins / Dividende WP", "Payout", "Gutschrift aus Dauerauftrag", "Standing");
		// The texts of the export.
		assertEquals("Credit", ParserFunctions.findEntry(kinds, "Gutschrift"));
		assertEquals("Credit", ParserFunctions.findEntry(kinds, " GUTSCHRIFT "));
		assertEquals("Credit", ParserFunctions.findEntry(kinds, "Gutschrift Echtzeitüberweisung"));
		assertEquals("Standing", ParserFunctions.findEntry(kinds, "Gutschrift aus Dauerauftrag"));
		assertEquals("Standing", ParserFunctions.findEntry(kinds, "Gutschrift  aus Dauerauftrag (SEPA)"));
		assertEquals("Debit", ParserFunctions.findEntry(kinds, "Lastschrifteinzug"));
		assertEquals("DirectDebit", ParserFunctions.findEntry(kinds, "Lastschrift"));
		assertEquals("Payout", ParserFunctions.findEntry(kinds, "Zins / Dividende WP"));
		// The same text as the statement prints it.
		assertEquals("Payout", ParserFunctions.findEntry(kinds, "Zins//Dividende WP"));
		assertEquals("Payout", ParserFunctions.findEntry(kinds, "Zins/Dividende WP 2031"));
		// A longer word is another word.
		for (String text : new String[] { null, "", " / ", "Gutschriften", "Sammelgutschrift", "Zins", "Zins Dividende",
			"Umbuchung" }) {
			assertNull(text, ParserFunctions.findEntry(kinds, text));
		}
		assertNull(ParserFunctions.findEntry(Map.of(), "Gutschrift"));
	}

	/**
	 * Charset and separator of a file of separated values are found out from its content: the two
	 * layouts of the export, written in several ways.
	 */
	public void testCsvDetect() {
		Map<String, Object> layouts = row("Konto", List.of("Buchung", "Valuta", "Währung"), "IBAN",
			List.of("Buchung", "Wertstellungsdatum", "Währung"));
		String konto = ArtificialAccountCsv.EXPORT.text();
		String iban = ArtificialIbanAccountCsv.EXPORT.text();
		Object[][] files = {
			{ konto.getBytes(ArtificialAccountCsv.CHARSET), "Konto", "ISO-8859-15", ";" },
			{ konto.getBytes(java.nio.charset.StandardCharsets.UTF_8), "Konto", "UTF-8", ";" },
			{ ("\uFEFF" + konto).getBytes(java.nio.charset.StandardCharsets.UTF_8), "Konto", "UTF-8", ";" },
			{ konto.replace("\";\"", "\",\"").getBytes(ArtificialAccountCsv.CHARSET), "Konto", "ISO-8859-15", "," },
			{ iban.getBytes(ArtificialAccountCsv.CHARSET), "IBAN", "ISO-8859-15", ";" },
			{ ArtificialIbanAccountCsv.EXPORT.toTabBytes(), "IBAN", "UTF-8", "\t" },
			{ ArtificialIbanAccountCsv.EXPORT.tabText().getBytes(ArtificialAccountCsv.CHARSET), "IBAN", "ISO-8859-15",
				"\t" } };
		for (Object[] file : files) {
			Map<String, Object> found =
				ParserFunctions.csvDetect(DocumentText.ofText((byte[]) file[0]), layouts, null, null, null);
			assertEquals(file[1], found.get("layout"));
			assertEquals(file[2], found.get("charset"));
			assertEquals(file[3], found.get("separator"));
			assertEquals(5, ParserFunctions.csvTable((de.haumacher.scriniarius.bank.parser.CsvText) found.get("csv"),
				List.of("Buchung", "Währung")).size());
		}
		// Only the given separators, and the given charset for a file that is no UTF-8.
		try {
			ParserFunctions.csvDetect(DocumentText.ofText((byte[]) files[0][0]), layouts, List.of(",", "\t"), "ISO-8859-1",
				null);
			fail("Not separated by comma or tab.");
		} catch (ParseBlockException ex) {
			assertEquals("Table header not found: no line has the columns of one of the layouts 'Konto' [Buchung, "
				+ "Valuta, Währung], 'IBAN' [Buchung, Wertstellungsdatum, Währung]; read as ISO-8859-1 separated by ',', "
				+ "tab", ex.getMessage());
		}
	}

	public void testRequire() {
		assertEquals("x", ParserFunctions.require("x", "a text"));
		assertEquals(Integer.valueOf(0), ParserFunctions.require(Integer.valueOf(0), "a number"));
		assertEquals(List.of(1), ParserFunctions.require(List.of(1), "a list"));
		for (Object missing : new Object[] { null, "", "  ", List.of() }) {
			try {
				ParserFunctions.require(missing, "the identity of the account");
				fail("Nothing.");
			} catch (ParseBlockException ex) {
				assertEquals("Not found: the identity of the account", ex.getMessage());
			}
		}
	}
}
