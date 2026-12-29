/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of {@link DocumentChecks}: results as a wrong parser script would return them, with no check
 * of its own.
 */
@SuppressWarnings("javadoc")
public class TestDocumentChecks extends TestCase {

	private static final LocalDate DAY = LocalDate.of(2031, 3, 5);

	private static final AccountRef GIRO = new AccountRef.Iban(ArtificialAccountCsv.IBAN);

	private static final AccountRef FEE = new AccountRef.Category("fee", "Entgelt");

	private static final AccountRef DEPOT = new AccountRef.Depot("1234567890");

	private static final String ISIN = "XX000TEST010";

	private static final String OTHER = "XX000TEST028";

	public void testNumbersArePrinted() throws Exception {
		DocumentText text = text("Betrag 1.234,56 EUR\nMenge 12 Stück\nBetrag -7,50-\nBalance 2,345.60 USD");
		assertPassed(text, transaction(line(GIRO, "-1234.56")));
		assertPassed(text, transaction(line(GIRO, "7.5")));
		assertPassed(text, transaction(line(GIRO, "2345.6")));
		assertPassed(text, transaction(line(GIRO, "0")));
		assertFails(DocumentChecks.NUMBERS, text, transaction(line(GIRO, "1234.65")));
		// A part of a number, a number within a word, and a date are no numbers of the document.
		assertFails(DocumentChecks.NUMBERS, text, transaction(line(GIRO, "234.56")));
		assertFails(DocumentChecks.NUMBERS, text("Auftrag A4711 vom 05.03.2031"), transaction(line(GIRO, "4711")));
		assertFails(DocumentChecks.NUMBERS, text("Auftrag A4711 vom 05.03.2031"), transaction(line(GIRO, "5.03")));
	}

	public void testNumbersOfAPdf() throws Exception {
		DocumentText pdf = DocumentText.load(new ArtificialPdf().text(70, 100, "Betrag").text(150, 100, "1.234,56 EUR").toPdf());
		assertPassed(pdf, transaction(line(GIRO, "1234.56")));
		assertFails(DocumentChecks.NUMBERS, pdf, transaction(line(GIRO, "1234.57")));
	}

	public void testOneValueMayFollow() throws Exception {
		DocumentText text = text("Brutto 100,00 Netto 97,50");
		// The fee between two printed numbers, and the one that closes a balanced transaction.
		assertPassed(text, transaction(line(GIRO, "97.5"), line(FEE, "2.5")));
		assertPassed(text, transaction(line(GIRO, "97.5"), line(DEPOT, "-100"), line(FEE, "2.5")));
		assertFails(DocumentChecks.NUMBERS, text, transaction(line(GIRO, "97.5"), line(FEE, "2.4")));
		// Two invented values balance each other.
		assertFails(DocumentChecks.NUMBERS, text, transaction(line(GIRO, "42"), line(FEE, "-42")));
	}

	public void testExchangeRate() throws Exception {
		DocumentText text = text("125,00 USD Devisenkurs 1,25");
		assertPassed(text, transaction(posting(GIRO, "100", null, Map.of("exchangeRate", num("1.25")))));
		assertFails(DocumentChecks.NUMBERS, text, transaction(line(GIRO, "100")));
		// An invented rate derives nothing.
		assertFails(DocumentChecks.NUMBERS, text,
			transaction(posting(GIRO, "62.5", null, Map.of("exchangeRate", num("2")))));
	}

	public void testIdentifiers() throws Exception {
		DocumentText text = text("1,00");
		assertFails(DocumentChecks.IDENTIFIERS, text,
			transaction(line(new AccountRef.Iban("DE00123456789012345678"), "1")));
		assertFails(DocumentChecks.IDENTIFIERS, text,
			transaction(line(new AccountRef.DepotPosition("1", "XX000TEST011", null, null), "1")));
		// More than the number was read from its line.
		for (String wrong : new String[] { "1234567890 Datum 05.03.2031", "1234567890 05.03.2031", "Musterstadt" }) {
			assertFails(DocumentChecks.IDENTIFIERS, text, transaction(line(new AccountRef.Depot(wrong), "1")));
		}
		assertPassed(text, transaction(line(new AccountRef.Depot("123 456/78"), "1")));
	}

	public void testSnapshots() throws Exception {
		DocumentText text = text("10 100,00 1.000,00 4 125,00 400,00 500,00 1.400,00 1.500,00");
		assertPassed(text, snapshot("1400", position(ISIN, "10", "100", "1000"), position(OTHER, "4", "100", "400")));
		// A position without value: the sum says nothing.
		assertPassed(text, snapshot("1500", position(ISIN, "10", "100", "1000"), position(OTHER, "4", null, null)));
		assertFails(DocumentChecks.SNAPSHOTS, text,
			snapshot("1500", position(ISIN, "10", "100", "1000"), position(OTHER, "4", "100", "400")));
		assertFails(DocumentChecks.SNAPSHOTS, text,
			snapshot("1400", position(ISIN, "10", "100", "1000"), position(OTHER, "4", "125", "400")));
		assertFails(DocumentChecks.NUMBERS, text, snapshot(null, position(ISIN, "11", null, null)));
	}

	public void testBalances() throws Exception {
		DocumentText text = text("10,00 20,00 110,00 130,00 140,00");
		assertPassed(text, transaction(balance(1, "10", "110")), transaction(balance(2, "20", "130")));
		// Newest line first.
		assertPassed(text, transaction(balance(2, "20", "130")), transaction(balance(1, "10", "110")));
		assertFails(DocumentChecks.BALANCES, text,
			transaction(balance(1, "10", "110")), transaction(balance(2, "20", "140")));
		// A line in between is not booked.
		assertPassed(text, transaction(balance(1, "10", "110")), transaction(balance(3, "20", "140")));
	}

	private static void assertPassed(DocumentText text, Object... parts) {
		assertEquals(List.of(), DocumentChecks.failures(text, result(parts)));
	}

	private static void assertFails(String check, DocumentText text, Object... parts) {
		assertEquals(List.of(check),
			DocumentChecks.failures(text, result(parts)).stream().map(CheckResult::name).toList());
	}

	private static ParseResult result(Object... parts) {
		return new ParseResult("TEST:Manual", "sha256:test", DocumentKind.ACCOUNT_EXPORT, "Test",
			new AccountRef.DocumentAccount(), null, null, null, Map.of(),
			List.of(parts).stream().filter(ProposedTransaction.class::isInstance).map(ProposedTransaction.class::cast).toList(),
			List.of(parts).stream().filter(ProposedSnapshot.class::isInstance).map(ProposedSnapshot.class::cast).toList(),
			List.of());
	}

	private static DocumentText text(String text) {
		return DocumentText.ofText(text.getBytes(ArtificialAccountCsv.CHARSET));
	}

	private static BigDecimal num(String number) {
		return new BigDecimal(number);
	}

	private static ProposedTransaction transaction(ProposedPosting... postings) {
		return new ProposedTransaction(DAY, null, null, List.of(postings), true);
	}

	private static ProposedPosting line(AccountRef account, String value) {
		return posting(account, value, null, Map.of());
	}

	private static ProposedPosting balance(int line, String value, String balance) {
		return posting(GIRO, value, Integer.valueOf(line), Map.of("statedBalance", num(balance)));
	}

	private static ProposedPosting posting(AccountRef account, String value, Integer line, Map<String, Object> attributes) {
		return new ProposedPosting(account, num(value), num(value), null, null, line, attributes);
	}

	private static ProposedSnapshot snapshot(String total, ProposedSnapshotPosition... positions) {
		return new ProposedSnapshot(DEPOT, DAY, total == null ? null : num(total), List.of(positions));
	}

	private static ProposedSnapshotPosition position(String isin, String quantity, String price, String value) {
		return new ProposedSnapshotPosition(isin, null, null, num(quantity), price == null ? null : num(price),
			value == null ? null : num(value));
	}
}
