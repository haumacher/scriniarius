/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.ArtificialPayPalCsv.Line;

import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of the parser script for <code>PayPal:Aktivitaeten</code> shipped with the application,
 * against the artificial fixture {@link ArtificialPayPalCsv}.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestPayPalParser extends BasicTestCase {

	private static final String TYPE = ArtificialPayPalCsv.TYPE;

	private static final String[] CHECKS = { "transaction codes unique", "gross, fee and net", "running balance",
		"lines in order of time", "foreign currency lines converted" };

	private static ParseResult parse(byte[] content) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(TYPE, content, "Download.CSV"));
	}

	private static ProposedPosting main(ProposedTransaction transaction) {
		return transaction.postings().get(0);
	}

	public void testExport() throws DocumentParseException {
		ParseResult result = assertDeterministic(TYPE, ArtificialPayPalCsv.EXPORT.toBytes(), "Download.CSV");

		assertPassed(result, CHECKS);
		assertEquals("UTF-8", result.fields().get("charset"));
		assertEquals(",", result.fields().get("separator"));
		assertNumber("4", result.fields().get("rowCount"));
		assertNumber("4", result.fields().get("bookedRows"));
		assertEquals(List.of("EUR"), result.fields().get("currencies"));
		assertEquals(List.of("Europe/Berlin"), result.fields().get("timeZones"));
		assertEquals(Boolean.FALSE, result.fields().get("newestFirst"));
		assertEquals(LocalDate.of(2032, 5, 3), result.fields().get("periodStart"));
		assertEquals(LocalDate.of(2032, 5, 9), result.fields().get("periodEnd"));
		assertNumber("117.51", result.fields().get("balance"));
		assertEquals("The file does not name its account.", new AccountRef.DocumentAccount(), result.account());
		assertEquals(0, result.snapshots().size());
		assertEquals(4, result.transactions().size());

		// A purchase: every column is an entry of the posting.
		ProposedTransaction purchase = result.transactions().get(0);
		assertEquals(LocalDate.of(2032, 5, 3), purchase.executedAt());
		assertEquals("Erfundener Versand GmbH", purchase.description());
		assertNull(purchase.kind());
		assertTrue(purchase.incomplete());
		assertEquals(1, purchase.postings().size());
		ProposedPosting posting = main(purchase);
		assertEquals(new AccountRef.DocumentAccount(), posting.account());
		assertNumber("-59.90", posting.amount());
		assertNumber("-59.90", posting.value());
		assertEquals(LocalDate.of(2032, 5, 3), posting.bookingDate());
		assertNull(posting.valueDate());
		assertEquals(LocalDateTime.of(2032, 5, 3, 10, 15, 0), posting.executionTime());
		assertEquals("Erfundener Versand GmbH", posting.counterparty());
		assertEquals("shop@beispiel.test", posting.bankAttributes().get("counterpartyEmail"));
		assertEquals("PayPal Express-Zahlung", posting.bookingText());
		assertEquals("1AA00000TEST00001", posting.reference());
		assertNull(posting.bankAttributes().get("relatedReference"));
		assertEquals("R-1001", posting.bankAttributes().get("invoiceNumber"));
		assertNumber("-59.90", posting.statedBalance());
		// Shipping that is not zero has no attribute of its own.
		assertEquals("Versand- und Bearbeitungsgebühr: 4,90", posting.purpose());
		assertNull(posting.memo());
		// The key is the transaction code, apart from the hashed keys of other formats.
		assertEquals("PayPal:1AA00000TEST00001", posting.sourceLineHash());
		assertEquals(Integer.valueOf(1), posting.sourceLine());

		// The funding from the bank account, in the same second: the second line.
		ProposedTransaction funding = result.transactions().get(1);
		assertEquals("Transfer", funding.kind());
		assertEquals("Bankgutschrift auf PayPal-Konto", funding.description());
		assertNull(main(funding).counterparty());
		assertEquals("7890", main(funding).bankAttributes().get("counterpartyAccount"));
		assertEquals("Artificial Test Bank", main(funding).purpose());
		assertEquals("1AA00000TEST00001", main(funding).bankAttributes().get("relatedReference"));
		assertNumber("0", main(funding).statedBalance());
		assertEquals(Integer.valueOf(2), main(funding).sourceLine());
		assertEquals(main(purchase).executionTime(), main(funding).executionTime());

		// A payment received with a fee: the net amount on the account, the fee as a posting of
		// its own, the gross amount open.
		ProposedTransaction received = result.transactions().get(2);
		assertTrue(received.incomplete());
		assertEquals(2, received.postings().size());
		assertNumber("97.51", main(received).value());
		assertNumber("97.51", main(received).statedBalance());
		ProposedPosting fee = received.postings().get(1);
		assertEquals(new AccountRef.Category("fee", "Entgelt", "Expense"), fee.account());
		assertNumber("2.49", fee.value());
		assertNumber("2.49", fee.amount());
		assertNull(fee.sourceLineHash());
		assertNumber("100", received.valueSum());

		// A refund names the purchase.
		ProposedTransaction refund = result.transactions().get(3);
		assertNumber("20", main(refund).value());
		assertEquals("1AA00000TEST00001", main(refund).bankAttributes().get("relatedReference"));
		assertEquals("Rückzahlung", main(refund).bookingText());
		assertEquals(Integer.valueOf(4), main(refund).sourceLine());
	}

	/** The newest line first: the same lines, the same positions, the same keys. */
	public void testNewestFirst() throws DocumentParseException {
		ParseResult ascending = parse(ArtificialPayPalCsv.EXPORT.toBytes());
		ParseResult result = parse(ArtificialPayPalCsv.EXPORT.descending().toBytes());

		assertPassed(result, CHECKS);
		assertEquals(Boolean.TRUE, result.fields().get("newestFirst"));
		assertNumber("117.51", result.fields().get("balance"));
		// The transactions are proposed from the oldest to the newest.
		assertEquals(ascending.transactions(), result.transactions());
	}

	/** All lines in the same second: the balances say which way the file is sorted. */
	public void testOrderFromTheBalances() throws DocumentParseException {
		Line first = Line.of("07.05.2032", "18:02:11", "Allgemeine Zahlung", "97,51", "97,51", "1AA00000TEST00003",
			"Max Mustermann");
		Line second = Line.of("07.05.2032", "18:02:11", "Allgemeine Zahlung", "20,00", "117,51", "1AA00000TEST00004",
			"Erika Beispiel");
		ArtificialPayPalCsv twoLines = new ArtificialPayPalCsv(List.of(first, second));

		assertEquals(Boolean.FALSE, parse(twoLines.toBytes()).fields().get("newestFirst"));
		ParseResult descending = parse(twoLines.descending().toBytes());
		assertPassed(descending, CHECKS);
		assertEquals(Boolean.TRUE, descending.fields().get("newestFirst"));
		assertEquals(Integer.valueOf(1), main(descending.transactions().get(0)).sourceLine());
		assertEquals("1AA00000TEST00003", main(descending.transactions().get(0)).reference());

		// A purchase and its funding in the same second fit both ways: the file is taken as it is.
		ArtificialPayPalCsv pair =
			new ArtificialPayPalCsv(List.of(ArtificialPayPalCsv.PURCHASE, ArtificialPayPalCsv.FUNDING));
		assertPassed(parse(pair.toBytes()), CHECKS);
		assertPassed(parse(pair.descending().toBytes()), CHECKS);
		assertEquals(Boolean.FALSE, parse(pair.descending().toBytes()).fields().get("newestFirst"));
	}

	/** Separator, charset and the selection of columns vary; the columns are read by their names. */
	public void testOtherWritingsAndColumns() throws DocumentParseException {
		ParseResult reference = parse(ArtificialPayPalCsv.EXPORT.toBytes());
		for (char separator : new char[] { ',', ';', '\t' }) {
			for (Charset charset : List.of(StandardCharsets.UTF_8, Charset.forName("ISO-8859-15"))) {
				ParseResult result =
					parse(ArtificialPayPalCsv.EXPORT.toBytes(separator, charset, ArtificialPayPalCsv.COLUMNS));
				assertEquals(separator + " " + charset, reference.transactions(), result.transactions());
				assertEquals(charset.name(), result.fields().get("charset"));
			}
		}

		// The columns in another order.
		List<String> reordered = new ArrayList<>(ArtificialPayPalCsv.COLUMNS);
		java.util.Collections.reverse(reordered);
		assertEquals(reference.transactions(),
			parse(ArtificialPayPalCsv.EXPORT.toBytes(',', StandardCharsets.UTF_8, reordered)).transactions());

		// The required columns only: the lines with their net amounts, nothing else.
		ParseResult minimal = parse(ArtificialPayPalCsv.EXPORT.toBytes(',', StandardCharsets.UTF_8,
			List.of("Datum", "Währung", "Netto", "Transaktionscode")));
		assertPassed(minimal, CHECKS);
		assertEquals(4, minimal.transactions().size());
		ProposedTransaction received = minimal.transactions().get(2);
		assertEquals(1, received.postings().size());
		assertNumber("97.51", main(received).value());
		assertNull(main(received).statedBalance());
		assertNull(main(received).executionTime());
		assertNull(main(received).counterparty());
		assertEquals("PayPal:1AA00000TEST00003", main(received).sourceLineHash());

		// Without the gross amount: the fee is the one the file states.
		List<String> withoutGross = new ArrayList<>(ArtificialPayPalCsv.COLUMNS);
		withoutGross.remove("Brutto");
		ParseResult result = parse(ArtificialPayPalCsv.EXPORT.toBytes(',', StandardCharsets.UTF_8, withoutGross));
		assertNumber("2.49", result.transactions().get(2).postings().get(1).value());
	}

	public void testBrokenRunningBalanceFailsItsCheck() throws DocumentParseException {
		ParseResult result = parse(ArtificialPayPalCsv.EXPORT
			.with(2, ArtificialPayPalCsv.RECEIVED.withBalance("99,51")).toBytes());

		// The wrong line does not follow its predecessor, and its successor does not follow it.
		CheckResult check = assertFailed(result, "running balance");
		assertEquals("07.05.2032 18:02:11: balance 99.51 EUR, expected 97.51; "
			+ "09.05.2032 08:30:45: balance 117.51 EUR, expected 119.51", check.message());
		// The check is data: the lines are still proposed.
		assertEquals(4, result.transactions().size());
	}

	public void testOtherChecks() throws DocumentParseException {
		CheckResult duplicate = assertFailed(parse(ArtificialPayPalCsv.EXPORT
			.with(3, ArtificialPayPalCsv.REFUND.withCode("1AA00000TEST00003")).toBytes()), "transaction codes unique");
		assertEquals("1 code(s) occur several times, 0 line(s) have none", duplicate.message());

		CheckResult amounts = assertFailed(parse(ArtificialPayPalCsv.EXPORT
			.with(2, ArtificialPayPalCsv.RECEIVED.withFee("100,00", "-3,00")).toBytes()), "gross, fee and net");
		assertEquals("07.05.2032: Brutto 100, Entgelt -3, Netto 97.51", amounts.message());

		// A fee written as positive amount is read as well.
		assertPassed(parse(ArtificialPayPalCsv.EXPORT
			.with(2, ArtificialPayPalCsv.RECEIVED.withFee("100,00", "2,49")).toBytes()), CHECKS);

		// A line out of the order of time breaks the balances as well.
		ParseResult disordered = parse(new ArtificialPayPalCsv(List.of(ArtificialPayPalCsv.PURCHASE,
			ArtificialPayPalCsv.FUNDING, ArtificialPayPalCsv.REFUND, ArtificialPayPalCsv.RECEIVED,
			ArtificialPayPalCsv.PAYMENT)).toBytes());
		assertEquals(List.of("running balance", "lines in order of time"),
			disordered.failedChecks().stream().map(CheckResult::name).toList());
		assertEquals("07.05.2032 18:02:11 follows 09.05.2032 08:30:45",
			disordered.check("lines in order of time").message());
	}

	/** A payment in another currency: the conversion line in EUR is booked with the original amount. */
	public void testConversion() throws DocumentParseException {
		ParseResult result = parse(ArtificialPayPalCsv.WITH_CONVERSION.toBytes());

		assertPassed(result, CHECKS);
		assertEquals("2 line(s) in USD, each converted to EUR by a conversion line",
			result.check("foreign currency lines converted").message());
		assertNumber("7", result.fields().get("rowCount"));
		assertNumber("5", result.fields().get("bookedRows"));
		assertEquals(5, result.transactions().size());
		ProposedTransaction converted = result.transactions().get(4);
		ProposedPosting posting = main(converted);
		assertNumber("-9.20", posting.value());
		assertNumber("108.31", posting.statedBalance());
		assertNumber("-10", posting.bankAttributes().get("originalAmount"));
		assertEquals("USD", posting.bankAttributes().get("originalCurrency"));
		assertNumber("0.92", posting.bankAttributes().get("exchangeRate"));
		// What the payment says about the other side.
		assertEquals("Invented Store Inc.", posting.counterparty());
		assertEquals("Invented Store Inc.", converted.description());
		assertEquals("store@example.test", posting.bankAttributes().get("counterpartyEmail"));
		assertEquals("INV-7", posting.bankAttributes().get("invoiceNumber"));
		assertEquals("Allgemeine Währungsumrechnung", posting.bookingText());
		assertEquals("1AA00000TEST00010", posting.bankAttributes().get("relatedReference"));
		assertEquals("PayPal:1AA00000TEST00012", posting.sourceLineHash());
	}

	/** A balance held in another currency cannot be valued in EUR: the check fails. */
	public void testUnconvertedForeignLine() throws DocumentParseException {
		List<Line> lines = new ArrayList<>(ArtificialPayPalCsv.EXPORT.lines());
		lines.add(Line.of("10.05.2032", "12:00:00", "Allgemeine Zahlung", "25,00", "25,00", "1AA00000TEST00020",
			"Invented Store Inc.").withCurrency("USD"));

		CheckResult check =
			assertFailed(parse(new ArtificialPayPalCsv(lines).toBytes()), "foreign currency lines converted");
		assertEquals("1 line(s) in USD without a conversion line in EUR, 0 conversion(s) that do not settle the "
			+ "foreign amount; the account is kept in EUR, so nothing was booked", check.message());
	}

	/** The script reads its own export only: the exports of the bank do not fit, and vice versa. */
	public void testMutualRefusal() {
		DocumentParseException old = assertFails(Reason.EVALUATION_FAILED, TYPE,
			ArtificialAccountCsv.EXPORT.toBytes(), "Umsatzanzeige.csv");
		assertTrue(old.getMessage(), old.getMessage().contains(
			"no line has the columns of one of the layouts 'Aktivitaeten' [Datum, Währung, Netto, Transaktionscode]"));
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialIbanAccountCsv.EXPORT.toBytes(), "Umsatzanzeige.csv");
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialIbanAccountCsv.EXPORT.toTabBytes(), "Umsatzanzeige.csv");
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialBuySettlement.SINGLE_ORDER.toPdf(), "order.pdf");

		assertFails(Reason.EVALUATION_FAILED, "ING:Umsatzanzeige", ArtificialPayPalCsv.EXPORT.toBytes(),
			"Download.CSV");
		assertFails(Reason.EVALUATION_FAILED, "ING:Umsatzanzeige", ArtificialPayPalCsv.EXPORT.toBytes(';',
			Charset.forName("ISO-8859-15"), ArtificialPayPalCsv.COLUMNS), "Download.CSV");

		// An export without a required column names what is expected.
		List<String> columns = new ArrayList<>(ArtificialPayPalCsv.COLUMNS);
		columns.remove("Transaktionscode");
		DocumentParseException missing = assertFails(Reason.EVALUATION_FAILED, TYPE,
			ArtificialPayPalCsv.EXPORT.toBytes(',', StandardCharsets.UTF_8, columns), "Download.CSV");
		assertTrue(missing.getMessage(), missing.getMessage().contains("[Datum, Währung, Netto, Transaktionscode]"));
	}

	public void testEmptyExport() throws DocumentParseException {
		ParseResult result = parse(new ArtificialPayPalCsv(List.of()).toBytes());

		assertPassed(result, CHECKS);
		assertEquals(0, result.transactions().size());
		assertNull(result.fields().get("balance"));
	}

	public static Test suite() {
		return ParserTests.suite(TestPayPalParser.class);
	}
}
