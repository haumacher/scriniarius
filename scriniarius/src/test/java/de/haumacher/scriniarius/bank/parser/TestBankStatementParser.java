/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

import static de.haumacher.scriniarius.bank.parser.ArtificialStatementLayout.*;

import de.haumacher.scriniarius.bank.parser.ArtificialBankStatement.Booking;

/**
 * Test of the parser script for <code>ING:Kontoauszug</code> shipped with the application, against
 * the artificial fixtures {@link ArtificialBankStatement}.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, and it
 * generates and parses about a hundred PDF files, which takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestBankStatementParser extends BasicTestCase {

	private static final String STATEMENT = "ING:Kontoauszug";

	private static final String BALANCE_CHECK = "opening balance + bookings = closing balance";

	private static final String TABLE_CHECK = "closing balance of the table = closing balance of the header";

	private static final String CLOSING_CHECK = "closing amount = closing bookings";

	private static final String CARRY_CHECK = "carry-over = running sum";

	private static final String PAGES_CHECK = "all pages present";

	private static final String READABLE_CHECK = "amounts readable";

	private static final String PERIOD_CHECK = "bookings within the period";

	private static final String[] CHECKS = { "amounts in EUR", "IBAN check digits", PAGES_CHECK, READABLE_CHECK,
		PERIOD_CHECK, BALANCE_CHECK, TABLE_CHECK, CARRY_CHECK, CLOSING_CHECK };

	private static final String PREFIX = "The document does not fit the parser for 'ING:Kontoauszug': ";

	private static final String NO_STATEMENT = PREFIX + "Not found: the opening balance of a statement "
		+ "(label 'Alter Saldo' / 'Saldo alt' / 'Anfangssaldo' / 'Alter Kontostand')";

	/** The IBAN of the account of the fixtures: invented, with computed check digits. */
	private static final String IBAN = ValueParsers.germanIban(ArtificialBankStatement.BANK_CODE, "2233445566");

	private static final AccountRef ACCOUNT = new AccountRef.Iban(IBAN);

	private static ParseResult parse(ArtificialBankStatement fixture) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(STATEMENT, fixture.toPdf()));
	}

	private static List<String> keys(ParseResult result) {
		return result.transactions().stream().map(tx -> tx.postings().get(0).sourceLineHash()).toList();
	}

	private static void assertTransaction(ProposedTransaction transaction, LocalDate date, String kind,
			String description, String amount, String bookingText) {
		assertEquals(date, transaction.executedAt());
		assertEquals(kind, transaction.kind());
		assertEquals(description, transaction.description());
		assertEquals(1, transaction.postings().size());
		ProposedPosting posting = transaction.postings().get(0);
		assertEquals(ACCOUNT, posting.account());
		assertNumber(amount, posting.amount());
		assertNumber(amount, posting.value());
		// The statement prints the value date only; the booking text is an entry of its own, no memo.
		assertEquals(date, posting.valueDate());
		assertNull(posting.bookingDate());
		assertNull(posting.memo());
		assertEquals(bookingText, posting.bookingText());
		// The title is counterparty and purpose; both are entries of the posting, the purpose verbatim.
		String counterparty = posting.counterparty() == null ? "" : posting.counterparty();
		String purpose = posting.purpose() == null ? "" : posting.purpose().replaceAll("\\s+", " ");
		assertEquals(description, counterparty + (counterparty.isEmpty() || purpose.isEmpty() ? "" : ": ") + purpose);
		assertNotNull(posting.sourceLineHash());
		assertEquals(64, posting.sourceLineHash().length());
		assertNotNull(posting.sourceLine());
	}

	private static void assertSnapshot(ProposedSnapshot snapshot, LocalDate date, String balance) {
		assertEquals(ACCOUNT, snapshot.account());
		assertEquals(date, snapshot.snapshotDate());
		assertNumber(balance, snapshot.totalValue());
		assertEquals(List.of(), snapshot.positions());
	}

	/**
	 * A statement with the section about the closing: bookings with and without counterparty, with
	 * a purpose of no, one and two lines, a negative amount.
	 */
	public void testStatement() throws DocumentParseException {
		assertTrue(ValueParsers.ibanValid(IBAN));
		ParseResult result = parse(ArtificialBankStatement.FIRST);

		assertEquals(STATEMENT, result.documentType());
		Map<String, Object> fields = result.fields();
		assertEquals(new TreeSet<>(List.of("statementDate", "statementNumber", "title", "accountType", "accountNumber",
			"bankCode", "iban", "ibanPrinted", "periodStart", "periodEnd", "openingBalance", "openingBalanceDate",
			"closingBalance", "closingBalanceDate", "closingAmount", "pageCount", "tablePages", "carryOvers", "rowCount",
			"bookings")), new TreeSet<>(fields.keySet()));
		assertEquals(LocalDate.of(2031, 3, 31), fields.get("statementDate"));
		assertEquals("1", fields.get("statementNumber"));
		assertNumber("1", fields.get("pageCount"));
		assertNumber("1", fields.get("tablePages"));
		assertEquals(List.of(), fields.get("carryOvers"));
		assertEquals(Boolean.FALSE, fields.get("ibanPrinted"));
		assertNull(fields.get("periodStart"));
		assertNull(fields.get("periodEnd"));
		assertEquals(LocalDate.of(2031, 3, 31), fields.get("closingBalanceDate"));
		// Each booking with its parts: the purpose verbatim, with its line break.
		Map<?, ?> saving = (Map<?, ?>) ((List<?>) fields.get("bookings")).get(1);
		assertEquals("Umbuchung", saving.get("bookingText"));
		assertEquals("Erika Mustermann", saving.get("counterparty"));
		assertEquals("Sparrate Februar aus dem Haushaltskonto\nzweite Zeile des Verwendungszwecks", saving.get("purpose"));
		assertEquals(LocalDate.of(2031, 2, 3), saving.get("valueDate"));
		assertNull(saving.get("bookingDate"));
		assertNull(saving.get("reference"));
		assertEquals("Quartals-Kontoauszug 2031", fields.get("title"));
		assertEquals("Extra-Konto", fields.get("accountType"));
		assertEquals("2233445566", fields.get("accountNumber"));
		assertEquals(ArtificialBankStatement.BANK_CODE, fields.get("bankCode"));
		assertEquals(IBAN, fields.get("iban"));
		assertNumber("1000", fields.get("openingBalance"));
		assertEquals(LocalDate.of(2031, 1, 13), fields.get("openingBalanceDate"));
		assertNumber("2165.71", fields.get("closingBalance"));
		assertNumber("3.21", fields.get("closingAmount"));
		assertNumber("4", fields.get("rowCount"));

		List<ProposedTransaction> transactions = result.transactions();
		assertEquals(4, transactions.size());
		assertTransaction(transactions.get(0), LocalDate.of(2031, 1, 14), null,
			"Zins/Dividende ISIN XX000TEST010 ARTIF TECH", "12.5", "Zins//Dividende WP");
		// The purpose of two lines is one text in the description.
		assertTransaction(transactions.get(1), LocalDate.of(2031, 2, 3), null,
			"Erika Mustermann: Sparrate Februar aus dem Haushaltskonto zweite Zeile des Verwendungszwecks", "1250",
			"Umbuchung");
		assertTransaction(transactions.get(2), LocalDate.of(2031, 2, 17), null, "Max Mustermann: Entnahme",
			"-100", "Umbuchung");
		assertTransaction(transactions.get(3), LocalDate.of(2031, 3, 31), "Interest", "", "3.21", "Abschluss");
		for (ProposedTransaction transaction : transactions) {
			assertFalse(transaction.balanced());
		}
		assertEquals(4, new HashSet<>(keys(result)).size());

		// Both balances frame the statement: the old one at the day before the earliest value date.
		assertEquals(2, result.snapshots().size());
		assertSnapshot(result.snapshots().get(0), LocalDate.of(2031, 1, 13), "1000");
		assertSnapshot(result.snapshots().get(1), LocalDate.of(2031, 3, 31), "2165.71");

		assertPassed(result, CHECKS);
		assertEquals("old balance + sum of 4 booking(s) = 2165.71 matches new balance = 2165.71 (tolerance 0.005)",
			result.check(BALANCE_CHECK).message());
		assertEquals("closing amount = 3.21 matches sum of 1 closing booking(s) = 3.21 (tolerance 0.005)",
			result.check(CLOSING_CHECK).message());
		assertEquals("IBAN " + IBAN + " (computed from bank code and account number)",
			result.check("IBAN check digits").message());
		assertEquals("page(s) 1 of 1", result.check(PAGES_CHECK).message());
		assertEquals("no period printed; 0 of 4 booking(s) after the date of the statement",
			result.check(PERIOD_CHECK).message());
		assertEquals("0 carry-over(s) with an amount", result.check(CARRY_CHECK).message());
	}

	/**
	 * The following statement: no section about the closing, the table at another height, a booking
	 * text of the export of the account, two bookings printed the same.
	 */
	public void testFollowingStatement() throws DocumentParseException {
		ParseResult result = parse(ArtificialBankStatement.SECOND);

		assertEquals("2", result.fields().get("statementNumber"));
		assertNull(result.fields().get("closingAmount"));
		List<ProposedTransaction> transactions = result.transactions();
		assertEquals(3, transactions.size());
		assertTransaction(transactions.get(0), LocalDate.of(2031, 5, 2), "Credit",
			"Artificial Test Bank AG: Kapitalrückzahlung aus WKN TEST01 i. H. v. 0,25 EUR/Anteil", "10.25", "Gutschrift");
		assertTransaction(transactions.get(1), LocalDate.of(2031, 5, 20), null, "Max Mustermann: Entnahme", "-50",
			"Umbuchung");
		assertTransaction(transactions.get(2), LocalDate.of(2031, 5, 20), null, "Max Mustermann: Entnahme", "-50",
			"Umbuchung");
		// Lines printed the same are different bookings with different keys.
		assertEquals(3, new HashSet<>(keys(result)).size());

		assertEquals(2, result.snapshots().size());
		assertSnapshot(result.snapshots().get(0), LocalDate.of(2031, 5, 1), "2165.71");
		assertSnapshot(result.snapshots().get(1), LocalDate.of(2031, 6, 30), "2075.96");
		assertPassed(result, CHECKS);
		assertEquals("no section about the closing of the account", result.check(CLOSING_CHECK).message());
	}

	/**
	 * A statement without bookings proposes its closing balance only: there is no day the opening
	 * balance could be dated at.
	 */
	public void testNoBookings() throws DocumentParseException {
		ParseResult result = parse(ArtificialBankStatement.EMPTY);

		String iban = ValueParsers.germanIban(ArtificialBankStatement.BANK_CODE, "77001234");
		assertEquals(iban, result.fields().get("iban"));
		assertNull(result.fields().get("openingBalanceDate"));
		assertEquals(List.of(), result.transactions());
		assertEquals(1, result.snapshots().size());
		assertEquals(new AccountRef.Iban(iban), result.snapshots().get(0).account());
		assertEquals(LocalDate.of(2032, 9, 30), result.snapshots().get(0).snapshotDate());
		assertNumber("415", result.snapshots().get(0).totalValue());
		assertPassed(result, CHECKS);
	}

	/**
	 * A closing balance that does not follow from the opening balance and the bookings is reported
	 * by the named check; the statement is parsed nevertheless.
	 */
	public void testWrongBalance() throws DocumentParseException {
		ParseResult result = parse(ArtificialBankStatement.WRONG_BALANCE);

		CheckResult check = assertFailed(result, BALANCE_CHECK);
		assertEquals("old balance + sum of 4 booking(s) = 2165.71 differs from new balance = 2265.71 (tolerance 0.005)",
			check.message());
		assertEquals(List.of(CHECKS), result.checks().stream().map(CheckResult::name).toList());
		assertEquals(4, result.transactions().size());
		assertNumber("2265.71", result.snapshots().get(1).totalValue());

		// A missing booking is the same failure.
		ArtificialBankStatement first = ArtificialBankStatement.FIRST;
		result = parse(first.withBookings(first.bookings().subList(0, 3)).withClosingAmount(null));
		assertFailed(result, BALANCE_CHECK);
	}

	/**
	 * The other checks: a balance below the table that is not the one of the header, a closing
	 * amount that is not the booking of the closing, a booking after the date of the statement,
	 * balances in another unit.
	 */
	public void testOtherChecks() throws DocumentParseException {
		ArtificialBankStatement first = ArtificialBankStatement.FIRST;

		ParseResult result = parse(first.withTableBalance("2.165,17"));
		assertEquals("new balance below the table = 2165.17 differs from new balance of the header = 2165.71 "
			+ "(tolerance 0.005)", assertFailed(result, TABLE_CHECK).message());

		result = parse(first.withClosingAmount("3,12"));
		assertEquals("closing amount = 3.12 differs from sum of 1 closing booking(s) = 3.21 (tolerance 0.005)",
			assertFailed(result, CLOSING_CHECK).message());

		result = parse(first.withDate("30.03.2031"));
		assertEquals("no period printed; 1 of 4 booking(s) after the date of the statement",
			assertFailed(result, PERIOD_CHECK).message());

		result = DocumentParser.getInstance().parse(STATEMENT,
			first.layout("USD", ArtificialBankStatement.BANK_CODE).toPdf());
		assertEquals("other currencies: USD", assertFailed(result, "amounts in EUR").message());
	}

	/**
	 * A statement that continues another one has other keys; a statement that repeats the last
	 * booking of the one before has the same key for it, so that the booking is booked once.
	 */
	public void testOverlappingStatements() throws DocumentParseException {
		List<String> first = keys(parse(ArtificialBankStatement.FIRST));
		List<String> second = keys(parse(ArtificialBankStatement.SECOND));
		List<String> overlapping = keys(parse(ArtificialBankStatement.SECOND_OVERLAPPING));

		List<String> all = new ArrayList<>(first);
		all.addAll(second);
		assertEquals(7, new HashSet<>(all).size());

		assertEquals(4, overlapping.size());
		assertEquals(first.get(3), overlapping.get(0));
		assertEquals(second, overlapping.subList(1, 4));

		// A further line printed like two others adds exactly one key.
		ArtificialBankStatement base = ArtificialBankStatement.SECOND;
		List<Booking> more = new ArrayList<>(base.bookings());
		more.add(ArtificialBankStatement.WITHDRAWAL_Q2);
		List<String> longer = keys(parse(base.withBookings(more)));
		assertEquals(second, longer.subList(0, 3));
		assertFalse(second.contains(longer.get(3)));

		// The key depends on the account.
		ArtificialBankStatement other = new ArtificialBankStatement(base.date(), base.number(), "77001234",
			base.oldBalance(), base.newBalance(), base.tableBalance(), base.bookings(), null, 0f);
		List<String> otherKeys = keys(parse(other));
		assertEquals(3, otherKeys.size());
		for (String key : otherKeys) {
			assertFalse(second.contains(key));
		}

		// The key does not depend on the position of the table on the page.
		ArtificialBankStatement moved = new ArtificialBankStatement(base.date(), base.number(), base.account(),
			base.oldBalance(), base.newBalance(), base.tableBalance(), base.bookings(), null, 0f);
		assertEquals(second, keys(parse(moved)));
	}

	public void testDeterministic() throws DocumentParseException {
		for (ArtificialBankStatement fixture : List.of(ArtificialBankStatement.FIRST, ArtificialBankStatement.SECOND,
			ArtificialBankStatement.WRONG_BALANCE, ArtificialBankStatement.EMPTY)) {
			ParseResult result = assertDeterministic(STATEMENT, fixture.toPdf(), null);
			// Another generation of the PDF has other bytes and the same result.
			assertEquals(result, parse(fixture));
		}
	}

	/**
	 * The document type is detected by trying every script: the script refuses the documents of the
	 * other types, and the scripts of the other types refuse a statement.
	 */
	public void testMutualRefusal() {
		Map<String, byte[]> others = Map.of(
			"buy settlement (savings plan)", ArtificialBuySettlement.SAVINGS_PLAN.toPdf(),
			"buy settlement (single order)", ArtificialBuySettlement.SINGLE_ORDER.toPdf(),
			"buy settlement (inconsistent)", ArtificialBuySettlement.INCONSISTENT.toPdf(),
			"holdings", ArtificialHoldings.SINGLE.toPdf(),
			"holdings (shifted)", ArtificialHoldings.SHIFTED.toPdf(),
			"holdings (inconsistent)", ArtificialHoldings.INCONSISTENT.toPdf(),
			"depot statement (two pages)", ArtificialDepotStatement.TWO_PAGES.toPdf(),
			"depot statement (one page)", ArtificialDepotStatement.ONE_PAGE.toPdf(),
			"depot statement (wrong total)", ArtificialDepotStatement.WRONG_TOTAL.toPdf());
		for (Map.Entry<String, byte[]> other : others.entrySet()) {
			DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT, other.getValue(), null);
			assertEquals(other.getKey(), NO_STATEMENT, ex.getMessage());
		}
		for (byte[] csv : List.of(ArtificialAccountCsv.EXPORT.toBytes(), ArtificialIbanAccountCsv.EXPORT.toBytes())) {
			assertFails(Reason.EVALUATION_FAILED, STATEMENT, csv, "Umsatzanzeige.csv");
		}

		List<String> types = ParserScripts.documentTypes();
		// Every script the application ships, whichever they are: none but its own accepts a statement.
		assertTrue(types.toString(), types.contains(STATEMENT));
		assertTrue(types.toString(), types.size() >= 5);
		for (ArtificialBankStatement fixture : List.of(ArtificialBankStatement.FIRST, ArtificialBankStatement.SECOND,
			ArtificialBankStatement.WRONG_BALANCE, ArtificialBankStatement.EMPTY)) {
			byte[] pdf = fixture.toPdf();
			for (String type : types) {
				if (!type.equals(STATEMENT)) {
					assertFails(Reason.EVALUATION_FAILED, type, pdf, "Kontoauszug.pdf");
				}
			}
		}
	}

	/**
	 * Only a document that is no statement of this kind does not fit; the message names what is
	 * missing.
	 */
	public void testDocumentDoesNotFit() {
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT,
			ArtificialDepotStatement.ONE_PAGE.toPdf(), "depot.pdf");
		assertEquals(NO_STATEMENT, ex.getMessage());

		// The header alone is no statement.
		ArtificialPdf headerOnly = new ArtificialPdf().text(311.7f, 171.3f, "Datum").text(500f, 171.3f, "31.03.2031")
			.text(311.7f, 183.0f, "Auszugsnummer").text(540f, 183.0f, "1").text(311.7f, 200.4f, "Alter Saldo")
			.text(500f, 200.4f, "1,00 Euro").text(311.7f, 212.4f, "Neuer Saldo").text(500f, 212.4f, "1,00 Euro")
			.text(311.7f, 229.8f, "Seite").text(520f, 229.8f, "1 von 1");
		ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT, headerOnly.toPdf(), null);
		assertEquals(PREFIX + "Not found: the header row of the table of a statement (a line with 'Buchung' / "
			+ "'Buchungstag' / 'Buchungsdatum' / 'Valuta' / 'Wertstellung', 'Buchung / Verwendungszweck' / 'Vorgang' / 'Buchungstext' / "
			+ "'Verwendungszweck' / 'Erläuterung' and 'Betrag (EUR)' / 'Euro' / 'EUR' / 'Betrag')", ex.getMessage());

		// A balance that is no amount.
		ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT,
			statement().balances("siehe unten", "1.000,00 Euro").page("1 von 1").toPdf(), null);
		assertEquals(PREFIX + "Amount (number with an optional sign or debit/credit marker and currency) expected: "
			+ "'siehe unten'", ex.getMessage());

		// No date at all.
		ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT, statement().date(null).page("1 von 1").toPdf(), null);
		assertEquals(PREFIX + "Not found: the date of the statement (label 'Auszugsdatum' / 'Datum', a date with the "
			+ "new balance, or a period)", ex.getMessage());

		// A text file.
		assertFails(Reason.EVALUATION_FAILED, STATEMENT, ArtificialAccountCsv.EXPORT.toBytes(), "export.csv");
	}

	// ---- The family of the layout: variants built with ArtificialStatementLayout ----

	private static ArtificialStatementLayout statement() {
		return new ArtificialStatementLayout();
	}

	private static ParseResult parse(ArtificialStatementLayout layout) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(STATEMENT, layout.toPdf()));
	}

	private static List<String> failed(ParseResult result) {
		return result.failedChecks().stream().map(CheckResult::name).toList();
	}

	private static List<?> bookings(ParseResult result) {
		return (List<?>) result.fields().get("bookings");
	}

	private static Object entry(ParseResult result, int index, String entry) {
		return ((Map<?, ?>) bookings(result).get(index)).get(entry);
	}

	/**
	 * The bookings of {@link ArtificialBankStatement#FIRST} on two pages: a carry-over line at the
	 * end of the first page and at the start of the second, the purpose of a booking continuing on
	 * the second page, whose table is shifted and stands below a repeated header block.
	 */
	private static ArtificialStatementLayout twoPages(String carryBottom, String carryBottomAmount, String carryTop,
			String carryTopAmount) {
		return statement().balances("1.000,00 Euro", "2.165,71 Euro").tableBalance("2.165,71").closing("3,21")
			.note("Fortsetzung auf der nächsten Seite")
			.page("1 von 2",
				booking("14.01.2031", "12,50", List.of("Zins//Dividende WP"), "Zins/Dividende ISIN XX000TEST010 ARTIF TECH"),
				booking("03.02.2031", "1.250,00", List.of("Umbuchung", "Erika Mustermann"),
					"Sparrate Februar aus dem Haushaltskonto"),
				carryOver(carryBottom, carryBottomAmount))
			.page("2 von 2",
				carryOver(carryTop, carryTopAmount),
				continuation("zweite Zeile des Verwendungszwecks"),
				booking("17.02.2031", "-100,00", List.of("Umbuchung", "Max Mustermann"), "Entnahme"),
				booking("31.03.2031", "3,21", List.of("Abschluss")))
			.shifted(30f, 12f).repeatedHeader();
	}

	private void assertFirstStatement(ParseResult result) {
		List<ProposedTransaction> transactions = result.transactions();
		assertEquals(4, transactions.size());
		assertTransaction(transactions.get(0), LocalDate.of(2031, 1, 14), null,
			"Zins/Dividende ISIN XX000TEST010 ARTIF TECH", "12.5", "Zins//Dividende WP");
		assertTransaction(transactions.get(1), LocalDate.of(2031, 2, 3), null,
			"Erika Mustermann: Sparrate Februar aus dem Haushaltskonto zweite Zeile des Verwendungszwecks", "1250",
			"Umbuchung");
		assertTransaction(transactions.get(2), LocalDate.of(2031, 2, 17), null, "Max Mustermann: Entnahme", "-100",
			"Umbuchung");
		assertTransaction(transactions.get(3), LocalDate.of(2031, 3, 31), "Interest", "", "3.21", "Abschluss");
		assertEquals("Sparrate Februar aus dem Haushaltskonto\nzweite Zeile des Verwendungszwecks",
			entry(result, 1, "purpose"));
		assertEquals(2, result.snapshots().size());
		assertSnapshot(result.snapshots().get(0), LocalDate.of(2031, 1, 13), "1000");
		assertSnapshot(result.snapshots().get(1), LocalDate.of(2031, 3, 31), "2165.71");
	}

	/**
	 * A table on two pages with carry-over lines that state the balance, or the sum of the bookings:
	 * the same bookings, snapshots and row keys as the statement on one page.
	 */
	public void testTwoPagesWithCarryOver() throws DocumentParseException {
		List<String> onePage = keys(parse(ArtificialBankStatement.FIRST));

		ParseResult result = parse(twoPages("Übertrag", "2.262,50", "Übertrag", "2.262,50"));
		assertFirstStatement(result);
		assertPassed(result, CHECKS);
		assertNumber("2", result.fields().get("pageCount"));
		assertNumber("2", result.fields().get("tablePages"));
		assertEquals(List.of("Übertrag", "Übertrag"), result.fields().get("carryOvers"));
		assertEquals("2 carry-over(s) with an amount", result.check(CARRY_CHECK).message());
		assertEquals("page(s) 1, 2 of 2", result.check(PAGES_CHECK).message());
		assertEquals(onePage, keys(result));

		// The sum of the bookings instead of the balance, other words, a carry-over on one page only.
		result = parse(twoPages("Zwischensumme", "1.262,50", "Saldo Übertrag", "2.262,50"));
		assertFirstStatement(result);
		assertPassed(result, CHECKS);
		assertEquals(onePage, keys(result));

		// A carry-over that is neither the sum nor the balance.
		result = parse(twoPages("Übertrag", "2.262,50", "Übertrag", "2.226,50"));
		assertEquals(List.of(CARRY_CHECK), failed(result));
		assertEquals("Übertrag 2.226,50, expected the sum or balance 2165.71", result.check(CARRY_CHECK).message());
		assertFirstStatement(result);
	}

	/**
	 * Carry-over lines without amount, the page number on the first page only, no closing line below
	 * the table and no section about the closing: the table of the last page ends with the note
	 * below it.
	 */
	public void testCarryOverWithoutAmount() throws DocumentParseException {
		ParseResult result = parse(statement().balances("1.000,00 Euro", "2.162,50 Euro")
			.page("1 von 2",
				booking("14.01.2031", "12,50", List.of("Zins//Dividende WP"), "Zins/Dividende ISIN XX000TEST010 ARTIF TECH"),
				carryOver("Übertrag auf Blatt 2", null))
			.page(null,
				carryOver("Übertrag von Blatt 1", null),
				booking("03.02.2031", "1.250,00", List.of("Umbuchung", "Erika Mustermann"), "Sparrate Februar",
					"Übertrag aus dem Haushaltskonto"),
				booking("17.02.2031", "-100,00", List.of("Umbuchung", "Max Mustermann"))));

		assertPassed(result, CHECKS);
		assertEquals(3, result.transactions().size());
		assertEquals(List.of("Übertrag auf Blatt 2", "Übertrag von Blatt 1"), result.fields().get("carryOvers"));
		assertEquals("0 carry-over(s) with an amount", result.check(CARRY_CHECK).message());
		assertEquals("page(s) 1 of 2", result.check(PAGES_CHECK).message());
		assertEquals("no closing balance below the table", result.check(TABLE_CHECK).message());
		// A purpose line that starts with the word of a carry-over, between two bookings.
		assertEquals("Sparrate Februar\nÜbertrag aus dem Haushaltskonto", entry(result, 1, "purpose"));
		assertTransaction(result.transactions().get(2), LocalDate.of(2031, 2, 17), null, "Max Mustermann", "-100",
			"Umbuchung");
		assertSnapshot(result.snapshots().get(0), LocalDate.of(2031, 1, 13), "1000");
		assertSnapshot(result.snapshots().get(1), LocalDate.of(2031, 3, 31), "2162.5");
	}

	private static ArtificialStatementLayout threePages(boolean withSecond) {
		ArtificialStatementLayout layout = statement().balances("1.000,00 Euro", "2.165,71 Euro").tableBalance("2.165,71")
			.page("1 von 3", booking("14.01.2031", "12,50", List.of("Zins//Dividende WP")),
				carryOver("Übertrag", "1.012,50"));
		if (withSecond) {
			layout.page("2 von 3", booking("03.02.2031", "1.250,00", List.of("Umbuchung", "Erika Mustermann")),
				carryOver("Übertrag", "2.262,50"));
		}
		return layout.page("3 von 3", booking("17.02.2031", "-100,00", List.of("Umbuchung", "Max Mustermann")),
			booking("31.03.2031", "3,21", List.of("Abschluss")));
	}

	/**
	 * A statement of three pages, and the same file without its second page: the page numbers and
	 * the balances tell.
	 */
	public void testMissingPage() throws DocumentParseException {
		ParseResult result = parse(threePages(true));
		assertPassed(result, CHECKS);
		assertEquals(4, result.transactions().size());
		assertNumber("3", result.fields().get("tablePages"));

		result = parse(threePages(false));
		assertEquals(List.of(PAGES_CHECK, BALANCE_CHECK), failed(result));
		assertEquals("missing page(s) 2 of 3", result.check(PAGES_CHECK).message());
		assertEquals(3, result.transactions().size());
	}

	/**
	 * Debits marked by a minus before or behind the number or by "S", credits unmarked or marked by a
	 * plus or "H", thousands separators; a debit printed as credit shows in the balances.
	 */
	public void testSigns() throws DocumentParseException {
		ParseResult result = parse(signs("100,00-"));
		assertPassed(result, CHECKS);
		List<String> amounts = List.of("12.5", "1250", "-100", "-50", "-25", "-10", "2347019.4");
		assertEquals(amounts.size(), result.transactions().size());
		for (int n = 0; n < amounts.size(); n++) {
			assertNumber(amounts.get(n), result.transactions().get(n).postings().get(0).amount());
		}
		assertNumber("2347846.4", result.snapshots().get(1).totalValue());
		assertNumber("-250.5", result.snapshots().get(0).totalValue());

		result = parse(signs("100,00"));
		assertEquals(List.of(BALANCE_CHECK), failed(result));
		assertEquals("old balance + sum of 7 booking(s) = 2348046.4 differs from new balance = 2347846.4 "
			+ "(tolerance 0.005)", result.check(BALANCE_CHECK).message());
	}

	private static ArtificialStatementLayout signs(String debit) {
		List<String> text = List.of("Umbuchung", "Max Mustermann");
		return statement().balances("250,50 S EUR", "2.347.846,40 H EUR").tableBalance("2.347.846,40 H")
			.page("1 von 1",
				booking("14.01.2031", "+12,50", text),
				booking("15.01.2031", "1.250,00 H", text),
				booking("16.01.2031", debit, text),
				booking("17.01.2031", "50,00 S", text),
				booking("18.01.2031", "S 25,00", text),
				booking("19.01.2031", "- 10,00", text),
				booking("20.01.2031", "2.347.019,40", text));
	}

	/**
	 * A booking whose amount is no amount, or that has none, is reported by a check and by the
	 * balances; it does not make the document unreadable.
	 */
	public void testUnreadableAmount() throws DocumentParseException {
		ParseResult result = parse(statement().balances("1.000,00 Euro", "1.012,50 Euro").tableBalance("1.012,50")
			.page("1 von 1",
				booking("14.01.2031", "siehe Anlage", List.of("Umbuchung", "Max Mustermann"), "Entnahme"),
				booking("15.01.2031", null, List.of("Abschluss"))));
		assertEquals(List.of(READABLE_CHECK, BALANCE_CHECK), failed(result));
		assertEquals("no amount read: Umbuchung Max Mustermann 'siehe Anlage'; Abschluss ''",
			result.check(READABLE_CHECK).message());
		assertEquals(2, result.transactions().size());
	}

	/**
	 * Statements without the optional parts: other titles, a free text as kind of account, no number
	 * of the statement, no page number, no bookings.
	 */
	public void testOptionalParts() throws DocumentParseException {
		String iban = ValueParsers.germanIban(ArtificialBankStatement.BANK_CODE, "77001234");
		for (String title : List.of("Kontoauszug März 2031", "Jahres-Kontoauszug 2031", "Kontoauszug")) {
			ParseResult result = parse(statement().title(title).number(null)
				.accountLine("Tagesgeld Plus Konto Nummer 77001234").balances("415,00 Euro", "415,00 Euro")
				.tableBalance("415,00").page(null));
			assertPassed(result, CHECKS);
			assertEquals(title, result.fields().get("title"));
			assertEquals("Tagesgeld Plus Konto", result.fields().get("accountType"));
			assertEquals("77001234", result.fields().get("accountNumber"));
			assertEquals("", result.fields().get("statementNumber"));
			assertNull(result.fields().get("pageCount"));
			assertEquals("no page numbers printed", result.check(PAGES_CHECK).message());
			assertEquals(List.of(), result.transactions());
			assertEquals(1, result.snapshots().size());
			assertEquals(new AccountRef.Iban(iban), result.snapshots().get(0).account());
			assertEquals(LocalDate.of(2031, 3, 31), result.snapshots().get(0).snapshotDate());
			assertNumber("415", result.snapshots().get(0).totalValue());
		}
	}

	private static String grouped(String iban) {
		return iban.replaceAll("(.{4})(?=.)", "$1 ");
	}

	private static ArtificialStatementLayout single() {
		return statement().balances("1.000,00 Euro", "1.012,50 Euro").tableBalance("1.012,50")
			.page("1 von 1", booking("14.01.2031", "12,50", List.of("Gutschrift", "Erika Mustermann"),
				"von IBAN " + grouped(ValueParsers.germanIban("80000011", "5550001")) + " Sparrate"));
	}

	/**
	 * The account: a printed IBAN wins over the bank code; the IBAN of a counterparty is not the
	 * account; a statement without identity does not fit.
	 */
	public void testAccountIdentity() throws DocumentParseException {
		String printed = ValueParsers.germanIban("70000099", "2233445566");

		// In the header, the bank code of the footer names another bank.
		ParseResult result = parse(single().headerLine("IBAN", grouped(printed)));
		assertPassed(result, CHECKS);
		assertEquals(printed, result.fields().get("iban"));
		assertEquals(Boolean.TRUE, result.fields().get("ibanPrinted"));
		assertEquals("IBAN " + printed + " (printed)", result.check("IBAN check digits").message());
		assertEquals(new AccountRef.Iban(printed), result.transactions().get(0).postings().get(0).account());
		assertEquals(new AccountRef.Iban(printed), result.snapshots().get(0).account());

		// In the footer, without spaces, no bank code.
		result = parse(single().bankCode(null).footerLine("IBAN " + printed + "   BIC TESTDEFFXXX"));
		assertPassed(result, CHECKS);
		assertEquals(printed, result.fields().get("iban"));
		assertEquals("", result.fields().get("bankCode"));

		// In the line of the account, which then names no number.
		result = parse(single().bankCode(null).accountLine("Extra-Konto IBAN " + grouped(printed)));
		assertPassed(result, CHECKS);
		assertEquals(printed, result.fields().get("iban"));
		assertEquals("", result.fields().get("accountNumber"));

		// Only the IBAN of the counterparty is printed: the account is computed from the bank code.
		result = parse(single());
		assertPassed(result, CHECKS);
		assertEquals(IBAN, result.fields().get("iban"));
		assertEquals(Boolean.FALSE, result.fields().get("ibanPrinted"));

		// A printed IBAN of the account with wrong check digits is reported, not replaced.
		String wrong = "DE00" + printed.substring(4);
		result = parse(single().headerLine("IBAN", grouped(wrong)));
		assertEquals(List.of("IBAN check digits"), failed(result));
		assertEquals(wrong, result.fields().get("iban"));

		// Neither IBAN nor bank code, or no account number to go with the bank code.
		String missing = PREFIX + "Not found: the identity of the account: an IBAN, or a bank code ('Bankleitzahl' / "
			+ "'BLZ') together with the account number ('<kind of account> Nummer <number>')";
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT, single().bankCode(null).toPdf(), null);
		assertEquals(missing, ex.getMessage());
		ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT, single().accountLine(null).toPdf(), null);
		assertEquals(missing, ex.getMessage());
		ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT,
			ArtificialBankStatement.FIRST.layout("Euro", "9000001").toPdf(), null);
		assertEquals(missing, ex.getMessage());
	}

	/**
	 * A column with the booking date and a printed period: the booking date is the date of the
	 * transaction, the old balance holds at the day before the period, the new one at its end.
	 */
	public void testBookingDatesAndPeriod() throws DocumentParseException {
		for (String period : List.of("Zeitraum 01.01.2031 - 31.03.2031", "vom 01.01.2031 bis 31.03.2031",
			"Zeitraum: 01.01. bis 31.03.2031", "01.01.31 – 31.03.31")) {
			ParseResult result = parse(withPeriod(period, "17.02.2031"));
			assertPassed(result, CHECKS);
			assertEquals(period, LocalDate.of(2031, 1, 1), result.fields().get("periodStart"));
			assertEquals(period, LocalDate.of(2031, 3, 31), result.fields().get("periodEnd"));
			assertEquals(LocalDate.of(2031, 4, 2), result.fields().get("statementDate"));
			ProposedTransaction first = result.transactions().get(0);
			assertEquals(LocalDate.of(2031, 1, 15), first.executedAt());
			assertEquals(LocalDate.of(2031, 1, 14), first.postings().get(0).valueDate());
			assertEquals(LocalDate.of(2031, 1, 15), first.postings().get(0).bookingDate());
			assertEquals(Integer.valueOf(1), first.postings().get(0).sourceLine());
			assertEquals(Integer.valueOf(2), result.transactions().get(1).postings().get(0).sourceLine());
			assertEquals("Erika Mustermann: Sparrate", first.description());
			assertEquals(LocalDate.of(2031, 2, 17), result.transactions().get(1).executedAt());
			assertEquals(LocalDate.of(2031, 2, 18), result.transactions().get(1).postings().get(0).valueDate());
			assertEquals("0 of 2 booking(s) outside the printed period", result.check(PERIOD_CHECK).message());
			assertSnapshot(result.snapshots().get(0), LocalDate.of(2030, 12, 31), "1000");
			assertSnapshot(result.snapshots().get(1), LocalDate.of(2031, 3, 31), "1150");
		}

		// A booking after the period.
		ParseResult result = parse(withPeriod("Zeitraum 01.01.2031 - 31.03.2031", "01.04.2031"));
		assertEquals(List.of(PERIOD_CHECK), failed(result));
		assertEquals("1 of 2 booking(s) outside the printed period", result.check(PERIOD_CHECK).message());

		// Dates printed with the balances are the dates of the snapshots.
		result = parse(statement().balances("vom 30.12.2030 1.000,00 Euro", "vom 28.03.2031 1.012,50 Euro")
			.tableBalance("1.012,50")
			.page("1 von 1", booking("14.01.2031", "12,50", List.of("Gutschrift", "Erika Mustermann"))));
		assertPassed(result, CHECKS);
		assertSnapshot(result.snapshots().get(0), LocalDate.of(2030, 12, 30), "1000");
		assertSnapshot(result.snapshots().get(1), LocalDate.of(2031, 3, 28), "1012.5");
	}

	private static ArtificialStatementLayout withPeriod(String period, String secondBookingDate) {
		return statement().date("02.04.2031").bookingDates().period(period).balances("1.000,00 Euro", "1.150,00 Euro")
			.tableBalance("1.150,00")
			.page("1 von 1",
				dated("15.01.2031", "14.01.2031", "250,00", List.of("Gutschrift", "Erika Mustermann"), "Sparrate"),
				dated(secondBookingDate, "18.02.2031", "-100,00", List.of("Umbuchung", "Max Mustermann"), "Entnahme"));
	}

	/**
	 * Years of two digits and dates without year: a statement of January reads its bookings of
	 * December in the year before; a statement of a whole year reads January in its own year. The
	 * same line in the statement of another year has another key.
	 */
	public void testShortDates() throws DocumentParseException {
		ParseResult result = parse(shortDates("05.01.32"));
		assertPassed(result, CHECKS);
		assertEquals(LocalDate.of(2032, 1, 5), result.fields().get("statementDate"));
		assertEquals(List.of(LocalDate.of(2031, 12, 28), LocalDate.of(2031, 12, 30), LocalDate.of(2032, 1, 2)),
			result.transactions().stream().map(ProposedTransaction::executedAt).toList());
		assertSnapshot(result.snapshots().get(0), LocalDate.of(2031, 12, 27), "1000");
		assertSnapshot(result.snapshots().get(1), LocalDate.of(2032, 1, 5), "1030");

		ParseResult nextYear = parse(shortDates("05.01.33"));
		assertEquals(LocalDate.of(2032, 12, 28), nextYear.transactions().get(0).executedAt());
		for (String key : keys(nextYear)) {
			assertFalse(keys(result).contains(key));
		}

		result = parse(statement().date("31.12.2031").title("Jahres-Kontoauszug 2031")
			.balances("1.000,00 Euro", "1.020,00 Euro").tableBalance("1.020,00")
			.page("1 von 1", booking("15.01.", "10,00", List.of("Gutschrift")), booking("20.12.", "10,00", List.of("Gutschrift"))));
		assertPassed(result, CHECKS);
		assertEquals(List.of(LocalDate.of(2031, 1, 15), LocalDate.of(2031, 12, 20)),
			result.transactions().stream().map(ProposedTransaction::executedAt).toList());
	}

	private static ArtificialStatementLayout shortDates(String date) {
		return statement().date(date).title("Kontoauszug").balances("1.000,00 Euro", "1.030,00 Euro")
			.tableBalance("1.030,00")
			.page("1 von 1", booking("28.12.", "10,00", List.of("Gutschrift")),
				booking("30.12." + (date.endsWith("32") ? "31" : "32"), "10,00", List.of("Gutschrift")),
				booking("2.1.", "10,00", List.of("Gutschrift")));
	}

	/**
	 * Labels with a colon, in upper case, printed word by word, other words for the balances and the
	 * columns: the same statement. With every text printed word by word, the first line of a booking
	 * is split at a known booking text, and is the booking text as a whole otherwise.
	 */
	public void testOtherPrinting() throws DocumentParseException {
		ArtificialStatementLayout plain = wording(statement());
		ParseResult expected = parse(plain);
		assertPassed(expected, CHECKS);
		assertEquals(3, expected.transactions().size());
		assertTransaction(expected.transactions().get(0), LocalDate.of(2031, 1, 14), "Credit",
			"Erika Mustermann: Sparrate Januar Mandat: M-TEST-1 Referenz: R 4711", "250", "Gutschrift");
		assertEquals("M-TEST-1", entry(expected, 0, "mandateReference"));
		assertEquals("R 4711", entry(expected, 0, "reference"));
		assertNull(entry(expected, 0, "creditorId"));
		assertTransaction(expected.transactions().get(1), LocalDate.of(2031, 2, 3), null,
			"Zins/Dividende ISIN XX000TEST010", "12.5", "Zins//Dividende WP");
		assertTransaction(expected.transactions().get(2), LocalDate.of(2031, 3, 31), null, "Mustermann", "-100",
			"Sonderfall");

		ParseResult colons = parse(wording(statement().colons()));
		assertPassed(colons, CHECKS);
		assertEquals(expected.transactions(), colons.transactions());
		assertEquals(expected.snapshots(), colons.snapshots());
		assertEquals("1", colons.fields().get("statementNumber"));

		ParseResult words = parse(wording(statement().colons().upperCase().wordwise()
			.balanceLabels("Saldo alt", "Saldo neu").headerRow("Valuta", "Buchungstext", "Betrag (EUR)")));
		assertPassed(words, CHECKS);
		assertEquals(expected.snapshots(), words.snapshots());
		assertEquals(expected.transactions().subList(0, 2), words.transactions().subList(0, 2));
		// No known booking text and no runs to go by: the line as a whole.
		assertTransaction(words.transactions().get(2), LocalDate.of(2031, 3, 31), null, "", "-100",
			"Sonderfall Mustermann");
		// The key of a line does not depend on how its first line is split.
		assertEquals(keys(expected), keys(words));

		// Another unit in the header of the amount column.
		ParseResult foreign = parse(wording(statement().headerRow("Valuta", "Vorgang", "Betrag (USD)")));
		assertEquals(List.of("amounts in EUR"), failed(foreign));
		assertEquals("other currencies: USD", foreign.check("amounts in EUR").message());
	}

	private static ArtificialStatementLayout wording(ArtificialStatementLayout layout) {
		return layout.balances("1.000,00 Euro", "1.162,50 Euro").tableBalance("1.162,50")
			.page("1 von 1",
				booking("14.01.2031", "250,00", List.of("Gutschrift", "Erika Mustermann"), "Sparrate Januar",
					"Mandat: M-TEST-1", "Referenz: R 4711"),
				booking("03.02.2031", "12,50", List.of("Zins//Dividende WP"), "Zins/Dividende ISIN XX000TEST010"),
				booking("31.03.2031", "-100,00", List.of("Sonderfall", "Mustermann")));
	}

	/** The statement of a current account: booking date and value date of a booking stand one below the other. */
	private static ArtificialStatementLayout currentAccount(ArtificialStatementLayout layout) {
		return layout.stacked().accountLine("Girokonto Nummer 2233445566").title("Kontoauszug März 2031").date("02.04.2031")
			.headerLine("IBAN", IBAN).bankCode(null)
			.balances("1.000,00 Euro", "1.390,06 Euro").tableBalance("1.390,06")
			.page("1 von 2",
				dated("03.03.2031", "01.03.2031", "-300,00", List.of("Dauerauftrag/Terminueberw.", "Example Dance School"), "Course of Erika"),
				// The purpose begins on the line of the value date and states amounts.
				dated("04.03.2031", "04.03.2031", "-109,94", List.of("Lastschrift", "Example Insurance"),
					"72000001.7 Kranken 27,60 Leben 82,34", "Mandat: M-TEST-1", "Referenz: R 4711"),
				dated("31.03.2031", "28.03.2031", "-10,00", List.of("Ueberweisung", "Max Mustermann"), "Übertrag"))
			.page("2 von 2",
				continuation("Fortsetzung"),
				dated("01.04.2031", "02.04.2031", "811,49", List.of("Gutschrift", "Example Works")),
				dated("02.04.2031", "31.03.2031", "-1,49", List.of("Entgelt", "Mustermann"), "GIROCARD", "(DEBITKARTE)"));
	}

	private static void assertCurrentAccount(ParseResult result) {
		assertPassed(result, CHECKS);
		assertEquals(LocalDate.of(2031, 4, 2), result.date());
		assertEquals(Boolean.TRUE, result.fields().get("ibanPrinted"));
		assertEquals("Girokonto", result.fields().get("accountType"));
		assertEquals("""
			2031-03-03 2031-03-01 StandingOrder Dauerauftrag/Terminueberw. | Example Dance School | Course of Erika | -300
			2031-03-04 2031-03-04 DirectDebit Lastschrift | Example Insurance | 72000001.7 Kranken 27,60 Leben 82,34 / Mandat: M-TEST-1 / Referenz: R 4711 | -109.94
			2031-03-31 2031-03-28 Transfer Ueberweisung | Max Mustermann | Übertrag / Fortsetzung | -10
			2031-04-01 2031-04-02 Credit Gutschrift | Example Works | - | 811.49
			2031-04-02 2031-03-31 Fee Entgelt | Mustermann | GIROCARD / (DEBITKARTE) | -1.49""",
			result.transactions().stream().map(TestBankStatementParser::line).collect(Collectors.joining("\n")));
	}

	private static String line(ProposedTransaction transaction) {
		ProposedPosting posting = transaction.postings().get(0);
		assertEquals(ACCOUNT, posting.account());
		String purpose = posting.purpose() == null || posting.purpose().isEmpty() ? "-" : posting.purpose().replace("\n", " / ");
		return posting.bookingDate() + " " + posting.valueDate() + " " + transaction.kind() + " " + posting.bookingText() + " | "
			+ posting.counterparty() + " | " + purpose + " | " + posting.amount().stripTrailingZeros().toPlainString();
	}

	/** The statement of a current account, printed in runs and word by word. */
	public void testCurrentAccount() throws DocumentParseException {
		ParseResult runs = parse(currentAccount(statement()));
		assertCurrentAccount(runs);
		ParseResult words = parse(currentAccount(statement().wordwise()));
		assertCurrentAccount(words);
		assertEquals(keys(runs), keys(words));
	}

	/** The page ends between the two dates of a booking. */
	public void testCurrentAccountDatesOnTwoPages() throws DocumentParseException {
		ParseResult result = parse(statement().stacked().balances("1.000,00 Euro", "940,00 Euro").tableBalance("940,00")
			.page("1 von 2", dated("03.03.2031", null, "-50,00", List.of("Lastschrift", "Example Shop")))
			.page("2 von 2", dated(null, "02.03.2031", null, List.of(), "Order 5"),
				dated("04.03.2031", "04.03.2031", "-10,00", List.of("Lastschrift", "Example Fuel"), "Fuel")));
		assertPassed(result, CHECKS);
		assertEquals("""
			2031-03-03 2031-03-02 DirectDebit Lastschrift | Example Shop | Order 5 | -50
			2031-03-04 2031-03-04 DirectDebit Lastschrift | Example Fuel | Fuel | -10""",
			result.transactions().stream().map(TestBankStatementParser::line).collect(Collectors.joining("\n")));
	}

	/** A statement that says more or less than its balances is not booked, whatever is wrong with a line. */
	public void testCurrentAccountIncomplete() throws DocumentParseException {
		ParseResult result = parse(statement().stacked().balances("1.000,00 Euro", "940,00 Euro").tableBalance("940,00")
			.page("1 von 1", dated("03.03.2031", "03.03.2031", "-50,00", List.of("Lastschrift", "Example Shop"), "Order 5")));
		assertEquals(List.of(BALANCE_CHECK), failed(result));
	}

	public static Test suite() {
		return ParserTests.suite(TestBankStatementParser.class);
	}
}
