/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of the parser script for <code>ING:Umsatzanzeige</code> shipped with the application, against
 * the artificial fixtures of its two layouts, {@link ArtificialAccountCsv} and
 * {@link ArtificialIbanAccountCsv}.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestAccountStatementParser extends BasicTestCase {

	private static final String EXPORT = "ING:Umsatzanzeige";

	private static final AccountRef ACCOUNT = new AccountRef.Iban(ArtificialAccountCsv.IBAN);

	private static final String[] CHECKS = { "amounts in EUR", "bookings within the period" };

	private static final String[] IBAN_CHECKS = { "amounts in EUR", "bookings within the period", "IBAN check digits",
		"sorting", "running balance", "balance of the newest line" };

	/**
	 * The row keys of {@link ArtificialAccountCsv#EXPORT} as the script computed them when it knew the
	 * first layout only (recorded from a run of that version).
	 */
	private static final List<String> PINNED_KEYS = List.of(
		"da547c3205256b766d0a8a106ae2b5fc7b4290dbf41db91ad037c406a6e07502",
		"1442038c556a2bb83a212d0ac34efe3e58d302151db52e1dacd153597b3254ef",
		"c133b79e4e5d34f3b01fab9ed72427e8b956f902f733b202917737f0d849698c",
		"cf0aac54fe295fdec2dd0275735af14ec034c210b679bf039fe501ee09db3f63",
		"67101544dc37bf753a94343cfdf2622e2549b8b7fa195cdb8b5394e22eb934fb");

	private static ParseResult parseIban(ArtificialIbanAccountCsv fixture) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(EXPORT, fixture.toBytes(), "Umsatzanzeige.csv"));
	}

	private static ParseResult parse(ArtificialAccountCsv fixture) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(EXPORT, fixture.toBytes(), "Umsatzanzeige.csv"));
	}

	private static List<String> keys(ParseResult result) {
		return result.transactions().stream().map(t -> t.postings().get(0).sourceLineHash()).toList();
	}

	private static void assertTransaction(ProposedTransaction transaction, LocalDate executedAt, LocalDate valueDate,
			String kind, String description, String amount, String bookingText) {
		assertEquals(executedAt, transaction.executedAt());
		assertEquals(kind, transaction.kind());
		assertEquals(description, transaction.description());
		// One posting on the current account; the other side is not proposed.
		assertEquals(1, transaction.postings().size());
		ProposedPosting posting = transaction.postings().get(0);
		assertEquals(ACCOUNT, posting.account());
		assertNumber(amount, posting.amount());
		assertNumber(amount, posting.value());
		// The line belongs to the posting: its dates, its booking text and its key. The memo is a
		// text of the user.
		assertEquals(executedAt, posting.bookingDate());
		assertEquals(valueDate, posting.valueDate());
		assertEquals(bookingText, posting.bookingText());
		assertNull(posting.memo());
		assertFalse(transaction.balanced());
		assertTrue(posting.sourceLineHash(), posting.sourceLineHash().matches("[0-9a-f]{64}"));
	}

	public void testExport() throws DocumentParseException {
		ParseResult result = parse(ArtificialAccountCsv.EXPORT);

		assertEquals(EXPORT, result.documentType());
		Map<String, Object> fields = result.fields();
		assertEquals(new TreeSet<>(List.of("exportedAt", "customer", "accountType", "accountNumber", "iban",
			"periodStart", "periodEnd", "balance", "balanceCurrency", "balanceDate", "rowCount")),
			new TreeSet<>(fields.keySet()));
		assertEquals(LocalDateTime.of(2031, 12, 18, 0, 20), fields.get("exportedAt"));
		assertEquals("Erika Mustermann", fields.get("customer"));
		assertEquals("Girokonto", fields.get("accountType"));
		assertEquals("1234567890", fields.get("accountNumber"));
		assertEquals("DE70500105171234567890", fields.get("iban"));
		assertEquals(LocalDate.of(2031, 3, 23), fields.get("periodStart"));
		assertEquals(LocalDate.of(2031, 12, 18), fields.get("periodEnd"));
		assertNumber("-849.62", fields.get("balance"));
		assertEquals("EUR", fields.get("balanceCurrency"));
		assertEquals(LocalDate.of(2031, 12, 18), fields.get("balanceDate"));
		assertNumber("5", fields.get("rowCount"));

		// A transaction per line, in the order of the file.
		List<ProposedTransaction> transactions = result.transactions();
		assertEquals(5, transactions.size());
		assertTransaction(transactions.get(0), LocalDate.of(2031, 9, 12), LocalDate.of(2031, 9, 11), "Credit",
			"ARTIFICIAL TEST BANK: TAGESSUMME TESTBONUS", "0.5", "Gutschrift");
		// The lines of the purpose are joined, the money leaves the account.
		assertTransaction(transactions.get(1), LocalDate.of(2031, 9, 12), LocalDate.of(2031, 9, 10), "DirectDebit",
			"VISA TESTMARKT MUSTERSTADT: NR000000000 MUSTERSTADT KAUFUMSATZ 08.09 20.43 UHR", "-84.68",
			"Lastschrifteinzug");
		// Umlauts, the separator inside a quoted cell, a thousands separator, an unmapped booking text.
		assertTransaction(transactions.get(2), LocalDate.of(2031, 8, 29), LocalDate.of(2031, 8, 29), null,
			"Müller & Söhne GmbH: Lohn August; Prämie für Überstunden", "1234.56", "Gehalt/Rente");
		// A quote inside a quoted cell.
		assertTransaction(transactions.get(3), LocalDate.of(2031, 8, 1), LocalDate.of(2031, 8, 1), "Transfer",
			"Mustermann, Erika: Miete \"Musterweg 1\" Größe 80 m²", "-2500", "Überweisung");
		// No purpose.
		assertTransaction(transactions.get(4), LocalDate.of(2031, 6, 9), LocalDate.of(2031, 6, 9), "Credit",
			"MUSTERMANN, MAX", "500", "Gutschrift");

		// The balance at the day of the export.
		assertEquals(List.of(new ProposedSnapshot(ACCOUNT, LocalDate.of(2031, 12, 18), num("-849.62"), List.of(), ProposedSnapshot.Role.CLOSING)),
			result.snapshots());

		assertPassed(result, CHECKS);
	}

	/**
	 * A line has the same key in every export that contains it: the same file read twice, and a later
	 * export with new lines and without the oldest one.
	 */
	public void testKeysAcrossExports() throws DocumentParseException {
		List<String> keys = keys(parse(ArtificialAccountCsv.EXPORT));
		assertEquals(5, new HashSet<>(keys).size());
		assertEquals(keys, keys(parse(ArtificialAccountCsv.EXPORT)));

		ParseResult later = parse(ArtificialAccountCsv.LATER_EXPORT);
		List<String> laterKeys = keys(later);
		assertEquals(6, laterKeys.size());
		assertEquals(6, new HashSet<>(laterKeys).size());
		// The four lines both exports have, at other places of the file.
		assertEquals(keys.subList(0, 4), laterKeys.subList(2, 6));
		// The new lines are new, also the credit that differs from an old one by its dates only.
		assertFalse(keys.contains(laterKeys.get(0)));
		assertFalse(keys.contains(laterKeys.get(1)));
		// The oldest line is not part of the later export.
		assertFalse(laterKeys.contains(keys.get(4)));

		assertNumber("-899.12", later.snapshots().get(0).totalValue());
		assertEquals(LocalDate.of(2032, 1, 5), later.snapshots().get(0).snapshotDate());
		assertPassed(later, CHECKS);

		// The padding and the line ends of the export do not matter.
		String compact = ArtificialAccountCsv.EXPORT.text().replaceAll(" +\"(;|\r)", "\"$1").replace("\r\n", "\n");
		assertEquals(keys, keys(DocumentParser.getInstance().parse(EXPORT,
			compact.getBytes(ArtificialAccountCsv.CHARSET), null)));

		// The same lines of another account are other lines.
		ArtificialAccountCsv export = ArtificialAccountCsv.EXPORT;
		ParseResult other = parse(new ArtificialAccountCsv(export.exportedAt(), "42", export.period(),
			export.balance(), export.currency(), export.rows()));
		assertEquals(new AccountRef.Iban("DE57500105170000000042"), other.transactions().get(0).postings().get(0).account());
		for (String key : keys(other)) {
			assertFalse(keys.contains(key));
		}
	}

	/**
	 * Lines that are equal in every column are different bookings: they get different keys, the
	 * same ones in every export that has all of them, and an export with a further equal line adds
	 * one key.
	 */
	public void testEqualLines() throws DocumentParseException {
		ArtificialAccountCsv.Row bonus = ArtificialAccountCsv.BONUS;
		ArtificialAccountCsv.Row card = ArtificialAccountCsv.CARD;
		ArtificialAccountCsv export = ArtificialAccountCsv.EXPORT;

		List<String> single = keys(parse(export.withRows(List.of(bonus, card))));
		List<String> twice = keys(parse(export.withRows(List.of(bonus, card, bonus))));
		assertEquals(3, new HashSet<>(twice).size());
		// The first of the equal lines has the key of the line when it is alone.
		assertEquals(single, twice.subList(0, 2));

		// The same lines in another order: the same keys for the equal lines, in the order of the file.
		List<String> reordered = keys(parse(export.withRows(List.of(bonus, bonus, card))));
		assertEquals(List.of(twice.get(0), twice.get(2), twice.get(1)), reordered);
		assertEquals(new HashSet<>(twice), new HashSet<>(reordered));

		// A third equal line adds one key and keeps the others.
		List<String> thrice = keys(parse(export.withRows(List.of(bonus, bonus, card, bonus))));
		assertEquals(4, new HashSet<>(thrice).size());
		assertTrue(thrice.containsAll(twice));
	}

	/**
	 * An export of an earlier period states the balance of the day of the export: it is no balance
	 * of the last day of the period and therefore no snapshot.
	 */
	public void testEarlierPeriod() throws DocumentParseException {
		ArtificialAccountCsv export = ArtificialAccountCsv.EXPORT;
		ParseResult result = parse(new ArtificialAccountCsv(export.exportedAt(), export.accountNumber(),
			"01.06.2031 - 30.09.2031", "17,00", export.currency(), export.rows()));
		assertEquals(List.of(), result.snapshots());
		assertNumber("17", result.fields().get("balance"));
		assertEquals(LocalDate.of(2031, 12, 18), result.fields().get("balanceDate"));
		assertEquals(5, result.transactions().size());
		assertPassed(result, CHECKS);
	}

	public void testFailedChecks() throws DocumentParseException {
		ArtificialAccountCsv export = ArtificialAccountCsv.EXPORT;

		// A line before the exported period.
		ParseResult result = parse(new ArtificialAccountCsv(export.exportedAt(), export.accountNumber(),
			"01.07.2031 - 18.12.2031", export.balance(), export.currency(), export.rows()));
		assertEquals("1 of 5 booking(s) outside 01.07.2031 - 18.12.2031",
			assertFailed(result, "bookings within the period").message());
		assertEquals(5, result.transactions().size());

		// A line in another currency.
		ArtificialAccountCsv.Row card = ArtificialAccountCsv.CARD;
		result = parse(export.withRows(List.of(ArtificialAccountCsv.BONUS, new ArtificialAccountCsv.Row(card.booking(),
			card.valueDate(), card.counterparty(), card.bookingText(), card.purpose(), card.amount(), "USD"))));
		assertEquals("other currencies: USD", assertFailed(result, "amounts in EUR").message());
	}

	public void testDocumentDoesNotFit() {
		// Another CSV file.
		byte[] other = "\"Datum\";\"Text\";\"Betrag\"\r\n\"01.02.2031\";\"Test\";\"1,00\"\r\n"
			.getBytes(ArtificialAccountCsv.CHARSET);
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, EXPORT, other, "other.csv");
		assertEquals("The document does not fit the parser for 'ING:Umsatzanzeige': Table header not found: "
			+ "no line has the columns of one of the layouts 'Konto' [Buchung, Valuta, Auftraggeber/Empfänger, "
			+ "Buchungstext, Verwendungszweck, Betrag, Währung], 'IBAN' [Buchung, Wertstellungsdatum, "
			+ "Auftraggeber/Empfänger, Buchungstext, Verwendungszweck, Referenz, Saldo, Währung, Betrag]; "
			+ "read as UTF-8 separated by ';', tab, ','", ex.getMessage());

		// The second layout without the lines before its table, and with a line too short.
		String ibanText = ArtificialIbanAccountCsv.EXPORT.text();
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT,
			ibanText.substring(ibanText.indexOf("Buchung;")).getBytes(ArtificialAccountCsv.CHARSET), "table.csv");
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Field not found: 'Umsatzanzeige'"));
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT,
			ibanText.replace(";0,5;EUR", ";0,5").getBytes(ArtificialAccountCsv.CHARSET), "short.csv");
		assertTrue(ex.getMessage(), ex.getMessage().contains("Table row 1 has 9 cell(s), the header row has 10"));
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT,
			ibanText.replace(ArtificialIbanAccountCsv.PRINTED_IBAN, "unknown").getBytes(ArtificialAccountCsv.CHARSET), "iban.csv");
		assertTrue(ex.getMessage(), ex.getMessage().contains("IBAN"));

		// The table without the lines before it.
		String text = ArtificialAccountCsv.EXPORT.text();
		byte[] tableOnly = text.substring(text.indexOf("\"Buchung\"")).getBytes(ArtificialAccountCsv.CHARSET);
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT, tableOnly, "table.csv");
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Field not found: 'Umsatzanzeige vom'"));

		// An amount that is no number.
		byte[] broken = text.replace("\"-84,68\"", "\"84.68-\"").getBytes(ArtificialAccountCsv.CHARSET);
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT, broken, "broken.csv");
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Decimal number expected: '84.68-'"));

		// A line with a cell too few.
		byte[] shortLine = text.replace(";\"0,5\";\"EUR\"", ";\"0,5\"").getBytes(ArtificialAccountCsv.CHARSET);
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT, shortLine, "short.csv");
		assertTrue(ex.getMessage(), ex.getMessage().contains("Table row 1 has 6 cell(s), the header row has 7"));

		// A file whose umlauts were destroyed: the header row is not found, nothing is repaired.
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT,
			text.replace('ä', '?').replace('ü', '?').getBytes(StandardCharsets.UTF_8), "damaged.csv");
		assertTrue(ex.getMessage(), ex.getMessage().contains("Table header not found"));
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("read as UTF-8 separated by ';', tab, ','"));

		// A PDF is no text file, whatever the API is told.
		ex = assertFails(Reason.EVALUATION_FAILED, EXPORT, ArtificialHoldings.SINGLE.toPdf(), "Umsatzanzeige.csv");
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("The document is a PDF, no text file"));
		try {
			DocumentParser.getInstance().parse(EXPORT, ArtificialAccountCsv.EXPORT.toBytes());
			fail("The API for PDFs reads no text file.");
		} catch (DocumentParseException problem) {
			assertEquals(Reason.UNREADABLE_DOCUMENT, problem.getReason());
		}
	}

	/**
	 * The blocks for text files called from a script on a second layout: a comma-separated UTF-8
	 * file without lines before the table; and the blocks the shipped scripts do not use.
	 */
	public void testBlocksFromScript() throws DocumentParseException {
		String script = """
			doc -> {
				csv = $doc.bankCsv("UTF-8", ",", "'");
				rows = $csv.bankCsvTable(["Date", "Amount"]).bankKeyRows(["Date", "Text", "Amount"]);
				{
					"kind": "AccountExport", "bank": "Test", "account": {"document": true},
					"fields": {
						"header": $csv.bankCsvFields(["Date"]),
						"all": $csv.bankCsvFields().keySet().size(),
						"texts": $rows.map(row -> $row["Text"]),
						"sum": $rows.map(row -> $row["Amount"].bankDecimal()).sum(),
						"keys": $rows.map(row -> $row["rowKey"]),
						"numbers": $rows.bankNumberRows(false).map(row -> $row["rowNumber"]),
						"numbersNewestFirst": $rows.bankNumberRows(true).map(row -> $row["rowNumber"]),
						"days": bankDays(bankDate("28.02.2032"), bankDate("01.03.2032")),
						"daysBack": bankDays(bankDate("01.03.2032"), bankDate("28.02.2032")),
						"iban": $csv.bankCsvFields(["Date"]).bankField("IBAN").firstElement().bankIban().bankIbanValid(),
						"noIban": "DE00123456789012345678".bankIbanValid(),
						"isin": "XX1234567899".bankIsinValid()
					},
					"checks": []
				}
			}
			""";
		DocumentParser parser = new DocumentParser(type -> "TEST:Csv".equals(type) ? script : null);
		byte[] file = ("IBAN,DE51 9000 0017 0532 0130 00\n\nDate,Text,Amount\n01.02.2031,'Müller, Erika','-12,50'\n"
			+ "02.02.2031,\"Test\",'1.000,00'\n02.02.2031,\"Test\",'1.000,00'\n").getBytes(StandardCharsets.UTF_8);
		Map<String, Object> fields = parser.parse("TEST:Csv", file, "test.csv").fields();
		assertEquals(Map.of("IBAN", List.of("DE51 9000 0017 0532 0130 00")), fields.get("header"));
		// The first line of a key wins: two lines start with the same date.
		assertNumber("4", fields.get("all"));
		// The double quote is no quote of this file.
		assertEquals(List.of("Müller, Erika", "\"Test\"", "\"Test\""), fields.get("texts"));
		assertNumber("1987.5", fields.get("sum"));
		assertEquals(List.of(1, 2, 3), ((List<?>) fields.get("numbers")).stream()
			.map(number -> Integer.valueOf(((Number) number).intValue())).toList());
		assertEquals(List.of(3, 2, 1), ((List<?>) fields.get("numbersNewestFirst")).stream()
			.map(number -> Integer.valueOf(((Number) number).intValue())).toList());
		List<?> rowKeys = (List<?>) fields.get("keys");
		assertEquals(3, new HashSet<>(rowKeys).size());
		assertNumber("2", fields.get("days"));
		assertNumber("-2", fields.get("daysBack"));
		assertEquals(Boolean.TRUE, fields.get("iban"));
		assertEquals(Boolean.FALSE, fields.get("noIban"));
		assertEquals(Boolean.TRUE, fields.get("isin"));

		// A separator of more than one character.
		DocumentParser broken = new DocumentParser(
			type -> "doc -> {" + ParserTests.HEAD + "\"fields\": {\"n\": $doc.bankCsv('UTF-8', ';;').bankCsvFields().size()}, \"checks\": []}");
		try {
			broken.parse("TEST:Csv", file, "test.csv");
			fail("No separator.");
		} catch (DocumentParseException ex) {
			assertEquals(Reason.EVALUATION_FAILED, ex.getReason());
			assertTrue(ex.getMessage(), ex.getMessage().endsWith("One character expected as separator: ';;'"));
		}
	}

	/**
	 * The row keys of the first layout are those of the version of the script that knew this layout
	 * only: transactions booked with these keys are recognized when their export is imported again.
	 */
	public void testPinnedKeys() throws DocumentParseException {
		assertEquals(PINNED_KEYS, keys(parse(ArtificialAccountCsv.EXPORT)));
	}

	private static void assertIbanExport(ParseResult result) {
		assertEquals(EXPORT, result.documentType());
		Map<String, Object> fields = result.fields();
		assertEquals(new TreeSet<>(List.of("exportedAt", "customer", "accountName", "bank", "sorting", "iban",
			"periodStart", "periodEnd", "balance", "balanceCurrency", "balanceDate", "rowCount")),
			new TreeSet<>(fields.keySet()));
		assertEquals(LocalDateTime.of(2031, 12, 18, 0, 20), fields.get("exportedAt"));
		assertEquals("Erika Mustermann", fields.get("customer"));
		assertEquals("Testkonto", fields.get("accountName"));
		assertEquals("Artificial Test Bank", fields.get("bank"));
		assertEquals("Datum absteigend", fields.get("sorting"));
		assertEquals(ArtificialAccountCsv.IBAN, fields.get("iban"));
		assertEquals(LocalDate.of(2031, 3, 23), fields.get("periodStart"));
		assertEquals(LocalDate.of(2031, 12, 18), fields.get("periodEnd"));
		assertNumber("-849.62", fields.get("balance"));
		assertEquals("EUR", fields.get("balanceCurrency"));
		assertEquals(LocalDate.of(2031, 12, 18), fields.get("balanceDate"));
		assertNumber("5", fields.get("rowCount"));

		// A transaction per line, in the order of the file.
		List<ProposedTransaction> transactions = result.transactions();
		assertEquals(5, transactions.size());
		// Two lines of the same day.
		assertTransaction(transactions.get(0), LocalDate.of(2031, 9, 12), LocalDate.of(2031, 9, 11), "Credit",
			"ARTIFICIAL TEST BANK: TAGESSUMME TESTBONUS", "0.5", "Gutschrift");
		assertTransaction(transactions.get(1), LocalDate.of(2031, 9, 12), LocalDate.of(2031, 9, 10), "DirectDebit",
			"VISA TESTMARKT MUSTERSTADT: NR000000000 MUSTERSTADT KAUFUMSATZ 08.09 20.43 UHR", "-84.68",
			"Lastschrifteinzug");
		// Umlauts, the separator inside a quoted cell, a thousands separator.
		assertTransaction(transactions.get(2), LocalDate.of(2031, 8, 29), LocalDate.of(2031, 8, 29), null,
			"Müller & Söhne GmbH: Lohn August; Prämie für Überstunden", "1234.56", "Gehalt/Rente");
		assertTransaction(transactions.get(3), LocalDate.of(2031, 8, 1), LocalDate.of(2031, 8, 1), "Transfer",
			"Mustermann, Erika: Miete \"Musterweg 1\" Größe 80 m²", "-2500", "Überweisung");
		assertTransaction(transactions.get(4), LocalDate.of(2031, 6, 9), LocalDate.of(2031, 6, 9), "Credit",
			"MUSTERMANN, MAX", "500", "Gutschrift");

		// The balance at the day the file was created: the same rule as in the first layout.
		assertEquals(List.of(new ProposedSnapshot(ACCOUNT, LocalDate.of(2031, 12, 18), num("-849.62"), List.of(), ProposedSnapshot.Role.CLOSING)),
			result.snapshots());

		assertPassed(result, IBAN_CHECKS);
		assertEquals("IBAN " + ArtificialAccountCsv.IBAN, result.check("IBAN check digits").message());
		assertEquals("the balance of 5 line(s) follows from the line before",
			result.check("running balance").message());
	}

	private static LocalDate day(String german) {
		return LocalDate.of(Integer.parseInt(german.substring(6)), Integer.parseInt(german.substring(3, 5)),
			Integer.parseInt(german.substring(0, 2)));
	}

	private static String german(String number) {
		return number.replace(".", "").replace(',', '.');
	}

	/** The text of a cell as a bank attribute: an empty cell is no value. */
	private static String cell(String text) {
		return text.isEmpty() ? null : text;
	}

	/** Every column the layouts share is found verbatim in the named entry of the posting. */
	private static void assertLine(ArtificialAccountCsv.Row row, ProposedTransaction transaction) {
		ProposedPosting posting = transaction.postings().get(0);
		assertEquals(day(row.booking()), posting.bookingDate());
		assertEquals(day(row.valueDate()), posting.valueDate());
		assertEquals(cell(row.counterparty()), posting.counterparty());
		assertEquals(cell(row.bookingText()), posting.bookingText());
		assertEquals(cell(row.purpose()), posting.purpose());
		assertNumber(german(row.amount()), posting.amount());
		assertNumber(german(row.amount()), posting.value());
		assertEquals(day(row.booking()), transaction.executedAt());
		// The description is a title made of these values; no column is in it alone.
		String title = String.join(": ", List.of(row.counterparty(), row.purpose().replaceAll("\\s+", " ")).stream()
			.filter(text -> !text.isEmpty()).toList());
		assertEquals(title, transaction.description());
	}

	/** A purpose of several lines with inner spacing, as a bank writes a quoted cell. */
	private static final ArtificialAccountCsv.Row LINES = new ArtificialAccountCsv.Row("15.09.2031", "16.09.2031",
		"Erfundener  Verein e.V.", "Lastschrift", "Beitrag 2031\nMitglied   Nr. 4711\n  Danke", "-12,34");

	/**
	 * Lossless, the layout with the account number: every column of every line is an entry of its
	 * posting with the text of its cell, the purpose with its line breaks and inner spacing. This
	 * layout states neither a reference nor a balance per line.
	 */
	public void testEveryColumnIsAPostingEntry() throws DocumentParseException {
		List<ArtificialAccountCsv.Row> rows = new ArrayList<>(ArtificialAccountCsv.EXPORT.rows());
		rows.add(0, LINES);
		ParseResult result = parse(ArtificialAccountCsv.EXPORT.withRows(rows));

		assertEquals(rows.size(), result.transactions().size());
		for (int n = 0; n < rows.size(); n++) {
			assertLine(rows.get(n), result.transactions().get(n));
			ProposedPosting posting = result.transactions().get(n).postings().get(0);
			assertNull(posting.reference());
			assertNull(posting.statedBalance());
			assertEquals(new TreeSet<>(posting.bankAttributes().keySet()).toString(),
				rows.get(n).purpose().isEmpty() ? 4 : 5, posting.bankAttributes().size());
			// The newest line first: the oldest line is line 1 of the document.
			assertEquals(Integer.valueOf(rows.size() - n), posting.sourceLine());
		}
		ProposedTransaction lines = result.transactions().get(0);
		assertEquals("Beitrag 2031\nMitglied   Nr. 4711\n  Danke", lines.postings().get(0).purpose());
		assertEquals("Erfundener  Verein e.V.", lines.postings().get(0).counterparty());
		assertEquals("Erfundener  Verein e.V.: Beitrag 2031 Mitglied Nr. 4711 Danke", lines.description());
		// The card payment: lines of fixed width in one cell.
		assertEquals(ArtificialAccountCsv.CARD.purpose(), result.transactions().get(2).postings().get(0).purpose());
		assertTrue(ArtificialAccountCsv.CARD.purpose().contains("   "));
	}

	/**
	 * Lossless, the layout with the IBAN: as {@link #testEveryColumnIsAPostingEntry()}, and the
	 * reference and the balance after the line are entries of the posting as well.
	 */
	public void testEveryColumnIsAPostingEntryIbanLayout() throws DocumentParseException {
		List<ArtificialAccountCsv.Row> rows = new ArrayList<>(ArtificialAccountCsv.EXPORT.rows());
		rows.add(0, LINES);
		ArtificialIbanAccountCsv export = ArtificialIbanAccountCsv.descending("18.12.2031 00:20",
			"23.03.2031 - 18.12.2031", "-861,96", rows);
		ParseResult result = parseIban(export);

		assertPassed(result, IBAN_CHECKS);
		assertEquals(rows.size(), result.transactions().size());
		int references = 0;
		for (int n = 0; n < rows.size(); n++) {
			ArtificialIbanAccountCsv.Line line = export.lines().get(n);
			assertLine(line.row(), result.transactions().get(n));
			ProposedPosting posting = result.transactions().get(n).postings().get(0);
			assertEquals(cell(line.reference()), posting.reference());
			assertNumber(german(line.runningBalance()), posting.statedBalance());
			references += posting.reference() == null ? 0 : 1;
			assertEquals(Integer.valueOf(rows.size() - n), posting.sourceLine());
		}
		// The same file with the oldest line first, as its head says: the same positions.
		List<ProposedTransaction> ascending = parseIban(export.ascending()).transactions();
		for (int n = 0; n < rows.size(); n++) {
			ProposedPosting posting = ascending.get(n).postings().get(0);
			assertEquals(Integer.valueOf(n + 1), posting.sourceLine());
			assertEquals(result.transactions().get(rows.size() - 1 - n).postings().get(0), posting);
		}
		assertEquals("Some lines have a reference, most have none.", 2, references);
		assertEquals("Beitrag 2031\nMitglied   Nr. 4711\n  Danke", result.transactions().get(0).postings().get(0).purpose());
		assertNumber("-861.96", result.transactions().get(0).postings().get(0).statedBalance());

		// The same line in the other layout: the same key, the same entries but those two.
		ParseResult other = parse(ArtificialAccountCsv.EXPORT.withRows(rows));
		assertEquals(keys(other), keys(result));
		for (int n = 0; n < rows.size(); n++) {
			ProposedPosting posting = result.transactions().get(n).postings().get(0);
			assertEquals(other.transactions().get(n).postings().get(0),
				posting.with("reference", null).with("statedBalance", null));
			assertEquals(other.transactions().get(n).description(), result.transactions().get(n).description());
		}
	}

	/** The second layout as the bank writes it: semicolons, ISO-8859-15, a cell quoted where needed. */
	public void testIbanLayout() throws DocumentParseException {
		String text = ArtificialIbanAccountCsv.EXPORT.text();
		assertTrue(text.contains(";\"Lohn August; Prämie für Überstunden\";"));
		assertTrue(text.contains(";-2.000,00;EUR;-2.500;EUR\r\n"));
		assertIbanExport(parseIban(ArtificialIbanAccountCsv.EXPORT));
	}

	/**
	 * The second layout after a spreadsheet saved it: tabs, UTF-8, every line filled with empty
	 * cells. The same transactions with the same keys.
	 */
	public void testIbanLayoutTabSeparated() throws DocumentParseException {
		ArtificialIbanAccountCsv export = ArtificialIbanAccountCsv.EXPORT;
		assertTrue(export.tabText().contains("\r\n\t\t\t\t\t\t\t\t\t\r\nIBAN\t"));
		ParseResult tabs = DocumentParser.getInstance().parse(EXPORT, export.toTabBytes(), "Umsatzanzeige.csv");
		assertIbanExport(tabs);

		ParseResult semicolons = parseIban(export);
		assertEquals(semicolons.transactions(), tabs.transactions());
		assertEquals(keys(semicolons), keys(tabs));
		assertEquals(semicolons, tabs);

		// The tab-separated file in the charset of the bank: charset and separator are independent.
		ParseResult latin = DocumentParser.getInstance().parse(EXPORT,
			export.tabText().getBytes(ArtificialAccountCsv.CHARSET), "latin-tabs.csv");
		assertEquals(semicolons, latin);
	}

	/**
	 * The same bookings exported once in each layout have the same keys, so that a line is booked
	 * once: the whole export, and overlapping exports of the two layouts.
	 */
	public void testKeysAcrossLayouts() throws DocumentParseException {
		List<String> first = keys(parse(ArtificialAccountCsv.EXPORT));
		List<String> second = keys(parseIban(ArtificialIbanAccountCsv.EXPORT));
		assertEquals(PINNED_KEYS, first);
		assertEquals(first, second);

		// A later export in the second layout shares four lines with the earlier one in the first.
		ParseResult later = parseIban(ArtificialIbanAccountCsv.LATER_EXPORT);
		List<String> laterKeys = keys(later);
		assertEquals(6, new HashSet<>(laterKeys).size());
		assertEquals(first.subList(0, 4), laterKeys.subList(2, 6));
		assertFalse(first.contains(laterKeys.get(0)));
		assertFalse(first.contains(laterKeys.get(1)));
		assertEquals(keys(parse(ArtificialAccountCsv.LATER_EXPORT)), laterKeys);
		assertPassed(later, IBAN_CHECKS);
		assertNumber("-899.12", later.snapshots().get(0).totalValue());

		// Neither the reference nor the running balance is part of the key.
		ArtificialIbanAccountCsv export = ArtificialIbanAccountCsv.EXPORT;
		List<ArtificialIbanAccountCsv.Line> changed = export.lines().stream()
			.map(line -> new ArtificialIbanAccountCsv.Line(line.row(), "OTHER-REF", "1,00", "EUR")).toList();
		assertEquals(first, keys(parseIban(export.withLines(changed))));

		// The same lines of another account are other lines.
		ParseResult other = parseIban(export.withIban("DE57 5001 0517 0000 0000 42"));
		assertEquals(new AccountRef.Iban("DE57500105170000000042"), other.transactions().get(0).postings().get(0).account());
		assertPassed(other, IBAN_CHECKS);
		for (String key : keys(other)) {
			assertFalse(first.contains(key));
		}
	}

	/** The balances of the lines and of the head of the second layout are checked, as data. */
	public void testBalanceChecks() throws DocumentParseException {
		ArtificialIbanAccountCsv export = ArtificialIbanAccountCsv.EXPORT;

		// The balance of the middle line is wrong: it does not follow from the older line, and the
		// newer line does not follow from it.
		List<ArtificialIbanAccountCsv.Line> lines = new ArrayList<>(export.lines());
		lines.set(2, lines.get(2).withRunningBalance("-765,40"));
		ParseResult result = parseIban(export.withLines(lines));
		assertEquals("29.08.2031: balance -765.4, expected -765.44; 12.09.2031: balance -850.12, expected -850.08",
			assertFailed(result, "running balance").message());
		assertEquals(5, result.transactions().size());

		// The second of two lines of a day is the older one: its balance is the one before the first.
		lines = new ArrayList<>(export.lines());
		lines.set(0, export.lines().get(0).withRunningBalance("-850,12"));
		lines.set(1, export.lines().get(1).withRunningBalance("-849,62"));
		result = parseIban(export.withLines(lines));
		assertEquals(List.of("running balance", "balance of the newest line"),
			result.failedChecks().stream().map(check -> check.name()).toList());

		// The balance in the head is not the one of the newest line.
		result = parseIban(export.withBalance("-849,60"));
		assertEquals("Saldo = -849.6 differs from balance of the line of 12.09.2031 = -849.62 (tolerance 0.005)",
			assertFailed(result, "balance of the newest line").message());

		// A balance in another currency.
		lines = new ArrayList<>(export.lines());
		lines.set(4, new ArtificialIbanAccountCsv.Line(lines.get(4).row(), "", "500,00", "CHF"));
		assertEquals("other currencies: CHF",
			assertFailed(parseIban(export.withLines(lines)), "amounts in EUR").message());

		// A line after the exported period: the balance is not the one of the day of the export, but the
		// one of the day of the newest line, whose running balance it is.
		result = parseIban(export.withPeriod("23.03.2031 - 31.08.2031"));
		assertEquals("2 of 5 booking(s) outside 23.03.2031 - 31.08.2031",
			assertFailed(result, "bookings within the period").message());
		assertEquals(LocalDate.of(2031, 9, 12), result.snapshots().get(0).snapshotDate());

		// An IBAN with wrong check digits.
		result = parseIban(export.withIban("DE71 5001 0517 1234 5678 90"));
		assertEquals("IBAN DE71500105171234567890", assertFailed(result, "IBAN check digits").message());

		// An export of an earlier period: all checks pass. The stated balance is the running balance of
		// the newest line, so it is the balance of the day of that line.
		List<ArtificialAccountCsv.Row> rows = ArtificialAccountCsv.EXPORT.rows();
		result = parseIban(ArtificialIbanAccountCsv.descending("18.12.2031 00:20", "01.06.2031 - 30.09.2031",
			"-849,62", rows));
		assertPassed(result, IBAN_CHECKS);
		assertEquals(1, result.snapshots().size());
		assertEquals(LocalDate.of(2031, 9, 12), result.snapshots().get(0).snapshotDate());
		assertNumber("-849.62", result.snapshots().get(0).totalValue());
		assertEquals(LocalDate.of(2031, 9, 12), result.fields().get("balanceDate"));
		assertNumber("-849.62", result.fields().get("balance"));

		// No line at all.
		result = parseIban(export.withLines(List.of()));
		assertPassed(result, IBAN_CHECKS);
		assertEquals(0, result.transactions().size());
	}

	/** The sorting stated in the head says which line is the older one. */
	public void testSorting() throws DocumentParseException {
		ArtificialIbanAccountCsv export = ArtificialIbanAccountCsv.EXPORT;
		ParseResult descending = parseIban(export);

		// The oldest line first: the same transactions in the opposite order, with the same keys.
		ParseResult ascending = parseIban(export.ascending());
		assertPassed(ascending, IBAN_CHECKS);
		assertEquals("Datum aufsteigend", ascending.fields().get("sorting"));
		List<ProposedTransaction> reversed = new ArrayList<>(ascending.transactions());
		Collections.reverse(reversed);
		assertEquals(descending.transactions(), reversed);
		assertEquals(descending.snapshots(), ascending.snapshots());

		// The lines in the other order than stated: the dates of the lines decide, the label is a hint.
		ParseResult wrong = parseIban(export.ascending().withSorting(ArtificialIbanAccountCsv.DESCENDING));
		assertPassed(wrong, IBAN_CHECKS);
		assertEquals(ascending.transactions(), wrong.transactions());
		assertEquals("oldest line first (by the dates of the lines); the file says 'Datum absteigend'",
			wrong.check("sorting").message());
		assertEquals("newest line first (by the dates of the lines); the file says 'Datum absteigend'",
			descending.check("sorting").message());

		// A sorting the script does not know does not block the file.
		ParseResult unknown = parseIban(export.withSorting("Betrag absteigend"));
		assertPassed(unknown, IBAN_CHECKS);
		assertEquals(descending.transactions(), unknown.transactions());
		assertEquals("newest line first (by the dates of the lines); the file says 'Betrag absteigend'",
			unknown.check("sorting").message());

		// Lines that are not sorted by date at all.
		List<ArtificialIbanAccountCsv.Line> mixed = new ArrayList<>(export.lines());
		Collections.swap(mixed, 1, 3);
		ParseResult unsorted = parseIban(export.withLines(mixed));
		assertFalse(unsorted.check("sorting").passed());
		assertTrue(unsorted.check("sorting").message(),
			unsorted.check("sorting").message().startsWith("the lines are not sorted by date: "));

		// The lines of one day only: the running balance says which one is the older one, whatever
		// the file states; the numbers of the lines follow.
		List<ArtificialIbanAccountCsv.Line> day = export.lines().subList(0, 2);
		for (String stated : List.of(ArtificialIbanAccountCsv.DESCENDING, "Datum aufsteigend", "unbekannt")) {
			ParseResult newestFirst = parseIban(export.withLines(day).withSorting(stated));
			assertEquals(newestFirst.failedChecks().toString(), List.of(), newestFirst.failedChecks().stream()
				.filter(check -> !check.name().equals("bookings within the period")).toList());
			assertEquals("newest line first (by the running balance); the file says '" + stated + "'",
				newestFirst.check("sorting").message());
			assertEquals(List.of(Integer.valueOf(2), Integer.valueOf(1)), newestFirst.transactions().stream()
				.map(tx -> tx.postings().get(0).sourceLine()).toList());

			List<ArtificialIbanAccountCsv.Line> turned = new ArrayList<>(day);
			Collections.reverse(turned);
			ParseResult oldestFirst = parseIban(export.withLines(turned).withSorting(stated));
			assertEquals("oldest line first (by the running balance); the file says '" + stated + "'",
				oldestFirst.check("sorting").message());
			assertEquals(List.of(Integer.valueOf(1), Integer.valueOf(2)), oldestFirst.transactions().stream()
				.map(tx -> tx.postings().get(0).sourceLine()).toList());
			assertTrue(oldestFirst.check("running balance").passed());
			assertTrue(oldestFirst.check("balance of the newest line").passed());
		}
	}

	/**
	 * Charset and separator are found out from the file: the export saved as UTF-8 with and without
	 * byte order mark, separated by semicolons, tabs or commas, has the same result.
	 */
	public void testCharsetAndSeparator() throws DocumentParseException {
		String text = ArtificialAccountCsv.EXPORT.text();
		ParseResult expected = parse(ArtificialAccountCsv.EXPORT);
		ParseResult ibanExpected = parseIban(ArtificialIbanAccountCsv.EXPORT);
		String ibanText = ArtificialIbanAccountCsv.EXPORT.text();

		List<byte[]> files = List.of(
			text.getBytes(StandardCharsets.UTF_8),
			("\uFEFF" + text).getBytes(StandardCharsets.UTF_8),
			text.replace("\";\"", "\",\"").getBytes(StandardCharsets.UTF_8),
			text.replace("\";\"", "\",\"").getBytes(ArtificialAccountCsv.CHARSET),
			text.replace("\";\"", "\"\t\"").getBytes(ArtificialAccountCsv.CHARSET));
		for (byte[] file : files) {
			ParseResult result = DocumentParser.getInstance().parse(EXPORT, file, "Umsatzanzeige.csv");
			assertPassed(result, CHECKS);
			assertEquals(expected.transactions(), result.transactions());
			assertEquals(expected.snapshots(), result.snapshots());
			assertEquals(expected.fields(), result.fields());
		}
		assertEquals(PINNED_KEYS, keys(DocumentParser.getInstance().parse(EXPORT, files.get(2), "Umsatzanzeige.csv")));

		for (byte[] file : List.of(ibanText.getBytes(StandardCharsets.UTF_8),
			("\uFEFF" + ibanText).getBytes(StandardCharsets.UTF_8))) {
			ParseResult result = DocumentParser.getInstance().parse(EXPORT, file, "Umsatzanzeige.csv");
			assertPassed(result, IBAN_CHECKS);
			assertEquals(ibanExpected.transactions(), result.transactions());
			assertEquals(ibanExpected.snapshots(), result.snapshots());
		}
	}

	/**
	 * The booking text names the kind tolerant of its spelling; a text that goes on behind a known
	 * one has its kind.
	 */
	public void testKinds() throws DocumentParseException {
		ArtificialAccountCsv export = ArtificialAccountCsv.EXPORT;
		ArtificialAccountCsv.Row bonus = ArtificialAccountCsv.BONUS;
		List<String> texts = List.of("Gutschrift", "GUTSCHRIFT", "Gutschrift aus Dauerauftrag",
			"Gutschrift Echtzeitüberweisung", "Lastschrift", "Lastschrifteinzug", "Echtzeitüberweisung", "Dauerauftrag",
			"Entgelt", "Abschluss", "Zinsen", "Gehalt/Rente", "Zins / Dividende WP", "Wertpapierkauf", "Gutschriften");
		List<String> kinds = Arrays.asList("Credit", "Credit", "Credit", "Credit", "DirectDebit", "DirectDebit",
			"Transfer", "StandingOrder", "Fee", "Interest", "Interest", null, null, null, null);
		List<ArtificialAccountCsv.Row> rows = new ArrayList<>();
		for (String text : texts) {
			rows.add(new ArtificialAccountCsv.Row(bonus.booking(), bonus.valueDate(), bonus.counterparty(), text,
				bonus.purpose(), bonus.amount(), bonus.currency()));
		}
		ParseResult result = parse(export.withRows(rows));
		assertEquals(kinds, result.transactions().stream().map(ProposedTransaction::kind).toList());
	}

	public void testDeterministic() throws DocumentParseException {
		for (ArtificialAccountCsv fixture : List.of(ArtificialAccountCsv.EXPORT, ArtificialAccountCsv.LATER_EXPORT)) {
			assertDeterministic(EXPORT, fixture.toBytes(), "Umsatzanzeige.csv");
		}
		assertDeterministic(EXPORT, ArtificialIbanAccountCsv.EXPORT.toBytes(), "Umsatzanzeige.csv");
		assertDeterministic(EXPORT, ArtificialIbanAccountCsv.EXPORT.toTabBytes(), "Umsatzanzeige.csv");
	}

	public static Test suite() {
		return ParserTests.suite(TestAccountStatementParser.class);
	}
}
