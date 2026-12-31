/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ArtificialSettlementLayout.*;
import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of the parser script for <code>ING:Ertragsabrechnung</code> (dividends, distributions,
 * interest of a security), and of the gain a sale states in <code>ING:Wertpapierabrechnung</code>.
 *
 * <p>
 * Neither has a real sample: the fixtures are built with {@link ArtificialSettlementLayout} from
 * the layout of the settlement of an order, with invented values. They prove what the scripts read
 * of the family they assume, not that a document of the bank looks like that.
 * </p>
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestIncomeSettlementParser extends BasicTestCase {

	private static final String TYPE = "ING:Ertragsabrechnung";

	private static final String ORDER = "ING:Wertpapierabrechnung";

	private static final String SUM_CHECK = "gross amount - deductions = end amount";

	private static final String UNIT_CHECK = "quantity * income per unit = gross amount";

	private static final String[] CHECKS = { "amounts in EUR", UNIT_CHECK, SUM_CHECK };

	private static final ProposedPosting.Security SECURITY = new ProposedPosting.Security("YY0000TEST22", "TEST02",
		"Artificial Industries Corp. Reg.Shares (Test)/1 YY-,000001");

	/** A dividend of 25 shares at 0,82: 20,50 gross, three taxes, 15,09 paid. */
	static ArtificialSettlementLayout dividend() {
		return income("Dividendengutschrift", "25,00")
			.row("Zins-/Dividendensatz", "EUR", "0,82").row("Ex-Tag", "08.05.2033", null)
			.row("Zahltag", "12.05.2033", null).eur("Brutto", "20,50")
			.eur("Kapitalertragsteuer 25,00 %", "5,13").eur("Solidaritätszuschlag 5,50 %", "0,28")
			.end("Gesamtbetrag zu Ihren Gunsten", "15,09", "12.05.2033");
	}

	/** As the bank prints it: the number before its unit, and each tax once for each holder of the depot. */
	private static ArtificialSettlementLayout printed(String title, String quantity) {
		return new ArtificialSettlementLayout().row(title, null, null).row("ISIN (WKN)", "YY0000TEST22 (TEST02)", null)
			.row("Wertpapierbezeichnung", "Artificial Industries Corp.", null).row(null, "Reg.Shares (Test)/1 YY-,000001", null)
			.row("Nominale", quantity + " Stück", null);
	}

	private static ArtificialSettlementLayout taxes(ArtificialSettlementLayout layout, String tax, String church, String solidarity) {
		for (int holder = 0; holder < 2; holder++) {
			layout.row("KapSt anteilig 50,00 %", "24,51 % EUR", tax).row("Kirchensteuer", "8,00 % EUR", church)
				.row("Solidaritätszuschlag", "5,50 % EUR", solidarity);
		}
		return layout;
	}

	private static ParseResult parse(ArtificialSettlementLayout layout) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(TYPE, layout.toPdf()));
	}

	private static ProposedTransaction transaction(ParseResult result) {
		assertEquals(1, result.transactions().size());
		ProposedTransaction tx = result.transactions().get(0);
		for (ProposedPosting posting : tx.postings()) {
			// No posting on the position: the quantity does not change.
			assertFalse(posting.account().toString(), posting.account() instanceof AccountRef.DepotPosition);
		}
		return tx;
	}

	private static void assertCategory(ProposedPosting posting, String category, String label, String value) {
		AccountRef.Category account = (AccountRef.Category) posting.account();
		assertEquals(category, account.category());
		assertEquals(label, account.label());
		assertEquals(label, posting.memo());
		assertNumber(value, posting.value());
		assertNumber(value, posting.amount());
		assertEquals(SECURITY, posting.instrument());
	}

	private static void assertCash(ProposedTransaction tx, String value, LocalDate valueDate) {
		ProposedPosting cash = tx.postings().get(tx.postings().size() - 1);
		assertEquals(new AccountRef.Iban("DE43123456789012345678"), cash.account());
		assertNumber(value, cash.value());
		assertEquals(valueDate, cash.valueDate());
		assertNull(cash.instrument());
	}

	public void testDividendWithTaxes() throws DocumentParseException {
		ParseResult result = parse(dividend());

		assertPassed(result, CHECKS);
		assertEquals(new AccountRef.Depot("1234567890"), result.account());
		ProposedTransaction tx = transaction(result);
		assertTrue(tx.postings().toString(), tx.balanced());
		assertEquals("Dividend", tx.kind());
		assertEquals(LocalDate.of(2033, 5, 12), tx.executedAt());
		assertEquals("Dividendengutschrift Artificial Industries Corp. Reg.Shares (Test)/1 YY-,000001", tx.description());
		assertEquals(4, tx.postings().size());
		assertCategory(tx.postings().get(0), "dividend", "Dividendengutschrift", "-20.5");
		assertEquals("Income", ((AccountRef.Category) tx.postings().get(0).account()).accountType());
		assertCategory(tx.postings().get(1), "tax", "Kapitalertragsteuer 25,00 %", "5.13");
		assertCategory(tx.postings().get(2), "tax", "Solidaritätszuschlag 5,50 %", "0.28");
		assertCash(tx, "15.09", LocalDate.of(2033, 5, 12));

		assertNumber("25", result.fields().get("quantity"));
		assertNumber("0.82", result.fields().get("incomePerUnit"));
		assertEquals(LocalDate.of(2033, 5, 8), result.fields().get("exDate"));
		assertEquals(LocalDate.of(2033, 5, 12), result.fields().get("paymentDate"));
		assertEquals(LocalDate.of(2032, 11, 12), result.fields().get("documentDate"));
		assertEquals("YY0000TEST22", result.fields().get("isin"));
		assertEquals(List.of("Erika Mustermann", "Max Mustermann"), result.fields().get("depotHolders"));
		assertEquals("quantity * income per unit = 20.5 matches gross amount = 20.5 (tolerance 0.012)",
			result.check(UNIT_CHECK).message());
	}

	/**
	 * A distribution of a fund without taxes, quantity and income per unit printed the other way
	 * round, no payment day: the value date is the day of the transaction.
	 */
	public void testDistributionWithoutTaxes() throws DocumentParseException {
		ParseResult result = parse(new ArtificialSettlementLayout()
			.row("Ertragsgutschrift", null, null).row("ISIN (WKN)", "YY0000TEST22 (TEST02)", null)
			.row("Wertpapierbezeichnung", "Artificial Industries Corp.", null)
			.row(null, "Reg.Shares (Test)/1 YY-,000001", null).row("Nominale", "12,5 Stück", null)
			.row("Ausschüttung pro Stück", "0,40 EUR", null).eur("Bruttobetrag", "5,00")
			.end("Endbetrag zu Ihren Gunsten", "5,00", "03.02.2034").plainHeader("Depotnummer"));

		assertPassed(result, CHECKS);
		ProposedTransaction tx = transaction(result);
		assertTrue(tx.balanced());
		assertEquals("Distribution", tx.kind());
		assertEquals(LocalDate.of(2034, 2, 3), tx.executedAt());
		assertEquals(2, tx.postings().size());
		assertCategory(tx.postings().get(0), "distribution", "Ertragsgutschrift", "-5");
		assertCash(tx, "5", LocalDate.of(2034, 2, 3));
		assertNumber("12.5", result.fields().get("quantity"));
		assertNull(result.fields().get("paymentDate"));

		// "Ausschüttung" as title, without quantity and income per unit: nothing to compare.
		result = parse(new ArtificialSettlementLayout()
			.row("Ausschüttung", null, null).row("ISIN (WKN)", "YY0000TEST22 (TEST02)", null)
			.row("Wertpapierbezeichnung", "Artificial Industries Corp.", null)
			.row(null, "Reg.Shares (Test)/1 YY-,000001", null).eur("Brutto", "7,10")
			.eur("Kapitalertragsteuer", "- 1,78").end("Endbetrag zu Ihren Gunsten", "5,32").withoutFooter());
		assertPassed(result, CHECKS);
		assertEquals("Distribution", transaction(result).kind());
		// A deduction printed with its sign is an expense paid all the same.
		assertCategory(transaction(result).postings().get(1), "tax", "Kapitalertragsteuer", "1.78");
		assertTrue(result.check(UNIT_CHECK).message(), result.check(UNIT_CHECK).message().startsWith("not compared"));
	}

	/**
	 * A dividend in a foreign currency: the tax withheld abroad in that currency, the rate in
	 * parentheses on the line of the converted amount.
	 */
	public void testForeignCurrency() throws DocumentParseException {
		ParseResult result = parse(income("Dividendengutschrift", "25,00")
			.row("Zins-/Dividendensatz", "USD", "0,82").row("Zahltag", "14.05.2033", null)
			.row("Brutto", "USD", "20,50").row("QuSt 15,00 %", "USD", "3,08")
			.eur("Umg. z. Dev.-Kurs (1,083000)", "16,09").eur("Kapitalertragsteuer 10,00 %", "1,89")
			.end("Gesamtbetrag zu Ihren Gunsten", "14,20", "14.05.2033"));

		assertPassed(result, CHECKS);
		assertEquals("gross amount in USD, end amount in EUR, exchange rate 1.083", result.check("amounts in EUR").message());
		ProposedTransaction tx = transaction(result);
		assertTrue(tx.postings().toString(), tx.balanced());
		assertEquals(4, tx.postings().size());
		// 20,50 / 1,083 = 18,93; 3,08 / 1,083 = 2,84.
		assertCategory(tx.postings().get(0), "dividend", "Dividendengutschrift", "-18.93");
		assertNumber("20.5", (BigDecimal) tx.postings().get(0).bankAttributes().get("originalAmount"));
		assertEquals("USD", tx.postings().get(0).bankAttributes().get("originalCurrency"));
		assertNumber("1.083", (BigDecimal) tx.postings().get(0).bankAttributes().get("exchangeRate"));
		assertCategory(tx.postings().get(1), "tax", "QuSt 15,00 %", "2.84");
		assertCategory(tx.postings().get(2), "tax", "Kapitalertragsteuer 10,00 %", "1.89");
		assertCash(tx, "14.2", LocalDate.of(2033, 5, 14));

		// The converted amounts miss the end amount by a cent of rounding: the gross amount takes it.
		result = parse(income("Dividendengutschrift", "25,00")
			.row("Brutto", "USD", "20,50").row("QuSt 15,00 %", "USD", "3,08").row("Devisenkurs (EUR/USD)", null, "1,0830")
			.end("Gesamtbetrag zu Ihren Gunsten", "16,08", "14.05.2033"));
		assertPassed(result, CHECKS);
		assertTrue(transaction(result).balanced());
		assertCategory(transaction(result).postings().get(0), "dividend", "Dividendengutschrift", "-18.92");

		// The gross amount in EUR printed.
		result = parse(income("Dividendengutschrift", "25,00")
			.row("Brutto", "USD", "20,50").row("Devisenkurs", "USD", "1,0250").eur("Brutto in EUR", "20,00")
			.eur("Kapitalertragsteuer", "5,00").end("Gesamtbetrag zu Ihren Gunsten", "15,00", "14.05.2033"));
		assertPassed(result, CHECKS);
		assertCategory(transaction(result).postings().get(0), "dividend", "Dividendengutschrift", "-20");
		assertEquals(3, transaction(result).postings().size());

		// No exchange rate: nothing can be booked.
		result = parse(income("Dividendengutschrift", "25,00").row("Brutto", "USD", "20,50")
			.end("Gesamtbetrag zu Ihren Gunsten", "18,00", "14.05.2033"));
		assertEquals(List.of("amounts in EUR", SUM_CHECK), result.failedChecks().stream().map(CheckResult::name).toList());
	}

	/** A currency without cents: the gross amount is printed as a whole number of yen, whatever the income per unit gives. */
	public void testCurrencyWithoutCents() throws DocumentParseException {
		ParseResult result = parse(printed("Ertragsgutschrift", "200,00").row("Ertragsausschüttung per Stück", "38,436 JPY", null)
			.row("Zahltag", "14.05.2033", null).row("Brutto", "JPY", "7.687,00").row("Zwischensumme", "JPY", "7.687,00")
			.eur("Umg. z. Dev.-Kurs (160,000000)", "48,04").end("Gesamtbetrag zu Ihren Gunsten", "48,04", "14.05.2033"));
		assertPassed(result, CHECKS);
		assertCategory(transaction(result).postings().get(0), "distribution", "Ertragsgutschrift", "-48.04");

		// More than what rounding explains is still misread.
		assertEquals(List.of(UNIT_CHECK), parse(printed("Ertragsgutschrift", "200,00").row("Ertragsausschüttung per Stück", "38,436 JPY", null)
			.row("Brutto", "JPY", "7.689,00").eur("Umg. z. Dev.-Kurs (160,000000)", "48,06").end("Gesamtbetrag zu Ihren Gunsten", "48,06"))
				.failedChecks().stream().map(CheckResult::name).toList());
	}

	/** The interest of a bond: a nominal value, a rate in percent that is not compared. */
	public void testInterest() throws DocumentParseException {
		ParseResult result = parse(new ArtificialSettlementLayout()
			.row("Zinsgutschrift", null, null).row("ISIN (WKN)", "YY0000TEST22 (TEST02)", null)
			.row("Wertpapierbezeichnung", "Artificial Industries Corp.", null)
			.row(null, "Reg.Shares (Test)/1 YY-,000001", null).row("Nominale", "EUR", "2.000,00")
			.row("Zinssatz", "%", "3,50").eur("Brutto", "70,00").eur("Kapitalertragsteuer", "17,50")
			.eur("Solidaritätszuschlag", "0,96").eur("Zwischensumme", "51,54")
			.end("Endbetrag zu Ihren Gunsten", "51,54"));
		assertPassed(result, CHECKS);
		ProposedTransaction tx = transaction(result);
		assertEquals("Interest", tx.kind());
		assertEquals(4, tx.postings().size());
		assertCategory(tx.postings().get(0), "interest", "Zinsgutschrift", "-70");
		assertEquals("EUR", result.fields().get("quantityUnit"));
	}

	/** What is misread fails a named check instead of being booked. */
	public void testFailsSafely() throws DocumentParseException {
		// A tax that is not what the end amount says.
		ParseResult result = parse(income("Dividendengutschrift", "25,00").eur("Brutto", "20,50")
			.eur("Kapitalertragsteuer", "9,13").end("Gesamtbetrag zu Ihren Gunsten", "15,37"));
		CheckResult check = assertFailed(result, SUM_CHECK);
		assertEquals("gross amount - deductions = 11.37 differs from end amount = 15.37 (tolerance 0.011)", check.message());
		assertFalse(transaction(result).balanced());

		// An informational line with an amount that is no deduction.
		result = parse(income("Dividendengutschrift", "25,00").eur("Brutto", "20,50")
			.eur("Anrechenbare Steuer", "3,00").eur("Kapitalertragsteuer", "5,13")
			.end("Gesamtbetrag zu Ihren Gunsten", "15,37"));
		assertFailed(result, SUM_CHECK);

		// Quantity and income per unit do not give the gross amount.
		result = parse(income("Dividendengutschrift", "25,00").row("Zins-/Dividendensatz", "EUR", "0,90")
			.eur("Brutto", "20,50").end("Gesamtbetrag zu Ihren Gunsten", "20,50"));
		assertFailed(result, UNIT_CHECK);
	}

	/** A document that lacks what no result can do without does not fit, naming it. */
	public void testDoesNotFit() {
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, TYPE,
			income("Dividendengutschrift", "25,00").eur("Brutto", "20,50").toPdf(), null);
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Not found: the end of the main block (label 'Valuta')"));

		ex = assertFails(Reason.EVALUATION_FAILED, TYPE,
			income("Dividendengutschrift", "25,00").end("Gesamtbetrag zu Ihren Gunsten", "20,50").toPdf(), null);
		assertTrue(ex.getMessage(),
			ex.getMessage().endsWith("Not found: the gross amount (a line starting with 'Brutto')"));

		ex = assertFails(Reason.EVALUATION_FAILED, TYPE, income("Dividendengutschrift", "25,00").eur("Brutto", "20,50")
			.end("Gesamtbetrag zu Ihren Gunsten", "20,50").plainHeader("Kundennummer").toPdf(), null);
		assertTrue(ex.getMessage(),
			ex.getMessage().endsWith("Not found: the number of the depot (label 'Direkt-Depot Nr.')"));
	}

	/** The income settlement and the documents of the other types refuse each other. */
	public void testMutualRefusal() {
		byte[] dividend = dividend().toPdf();
		for (String type : new String[] { ORDER, "ING:Bestandsdetails", "ING:Jahresdepotauszug", "ING:Kontoauszug",
			"ING:Umsatzanzeige", "PayPal:Aktivitaeten" }) {
			assertFails(Reason.EVALUATION_FAILED, type, dividend, "ertrag.pdf");
		}

		byte[] sale = order("Verkauf", "Stück", "12,00", "EUR", "103,50").eur("Kurswert", "1.242,00")
			.eur("Provision", "6,90").end("Endbetrag zu Ihren Gunsten", "1.235,10")
			.note("Dividende und Ausschüttung sind in diesem Test nur Worte einer Anmerkung.").toPdf();
		assertFails(Reason.EVALUATION_FAILED, TYPE, sale, "verkauf.pdf");
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialBuySettlement.SINGLE_ORDER.toPdf(), "kauf.pdf");
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialBuySettlement.SAVINGS_PLAN.toPdf(), "sparplan.pdf");
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialHoldings.SINGLE.toPdf(), "bestand.pdf");
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialDepotStatement.ONE_PAGE.toPdf(), "depot.pdf");
		assertFails(Reason.EVALUATION_FAILED, TYPE, ArtificialBankStatement.FIRST.toPdf(), "auszug.pdf");
	}

	public void testDeterministic() throws DocumentParseException {
		assertDeterministic(TYPE, dividend().toPdf(), null);
	}

	// The gain a sale states.

	static ArtificialSettlementLayout sale() {
		return order("Verkauf", "Stück", "12,00", "EUR", "103,50").eur("Kurswert", "1.242,00")
			.eur("Provision", "6,90").end("Endbetrag zu Ihren Gunsten", "1.235,10");
	}

	private static BigDecimal statedGain(ArtificialSettlementLayout layout) throws DocumentParseException {
		ParseResult result = DocumentParser.getInstance().parse(ORDER, layout.toPdf());
		assertEquals(List.of(), result.failedChecks());
		ProposedTransaction tx = result.transactions().get(0);
		for (ProposedPosting posting : tx.postings().subList(1, tx.postings().size())) {
			assertNull(posting.statedGain());
		}
		return tx.postings().get(0).statedGain();
	}

	public void testStatedGain() throws DocumentParseException {
		// Nothing stated.
		assertNull(statedGain(sale()));
		assertNull(statedGain(sale().note("Wertpapiere zulasten Mustersammelverwahrung.")));

		assertNumber("240.5", statedGain(sale().note("Veräußerungsgewinn EUR 240,50")));
		assertNumber("1240.5", statedGain(sale().note("Ermittlung der steuerrelevanten Erträge")
			.note("Veräußerungsgewinn 1.240,50 EUR")));
		assertNumber("-35.2", statedGain(sale().note("Veräußerungsverlust EUR 35,20")));
		assertNumber("-35.2", statedGain(sale().note("Veräußerungsverlust EUR - 35,20")));
		assertNumber("-35.2", statedGain(sale().note("Gewinn/Verlust -35,20 EUR")));
		assertNumber("-35.2", statedGain(sale().note("Gewinn / Verlust EUR 35,20-")));
		assertNumber("12", statedGain(sale().note("Veräußerungsergebnis: 12,00")));

		// The same amount twice is one statement; two amounts are none.
		assertNumber("240.5", statedGain(sale().note("Veräußerungsgewinn EUR 240,50")
			.note("Veräußerungsgewinn nach Verlustverrechnung EUR 240,50")));
		assertNull(statedGain(sale().note("Veräußerungsgewinn EUR 240,50")
			.note("Veräußerungsgewinn nach Verlustverrechnung EUR 200,00")));
		// Another currency and a line without amount are not read.
		assertNull(statedGain(sale().note("Veräußerungsgewinn USD 240,50")));
		assertNull(statedGain(sale().note("Der Veräußerungsgewinn wird versteuert.")));

		// A buy states none, whatever its notes say.
		assertNull(statedGain(order("Kauf", "Stück", "12,00", "EUR", "103,50").eur("Kurswert", "1.242,00")
			.end("Endbetrag zu Ihren Lasten", "1.242,00").note("Veräußerungsgewinn EUR 240,50")));
	}

	/** A value printed slightly above its label was read before it, and the label was not found at the start of the line. */
	public void testValueAboveLabel() throws DocumentParseException {
		ParseResult income = parse(dividend().raisedValues());
		assertPassed(income, CHECKS);
		assertEquals(parse(dividend()).transactions(), income.transactions());

		ArtificialSettlementLayout order = order("Kauf", "Stück", "12,00", "EUR", "103,50").eur("Kurswert", "1.242,00")
			.end("Endbetrag zu Ihren Lasten", "1.242,00");
		List<ProposedTransaction> plain = DocumentParser.getInstance().parse(ORDER, order.toPdf()).transactions();
		assertEquals(plain, DocumentParser.getInstance().parse(ORDER, order.raisedValues().toPdf()).transactions());
	}

	/** A dividend in a foreign currency for a depot of two holders. */
	public void testPrintedDividend() throws DocumentParseException {
		ParseResult result = parse(taxes(printed("Dividendengutschrift", "112,50").row("Zins-/Dividendensatz", "0,80 USD", null)
			.row("Ex-Tag", "08.05.2033", null).row("Zahltag", "12.05.2033", null).row("Brutto", "USD", "90,00")
			.row("QuSt 15,00 %", "(EUR 12,27) USD", "13,50").row("Zwischensumme", "USD", "76,50")
			.row("Umg. z. Dev.-Kurs", "(1,100000) EUR", "69,55"), "3,01", "0,24", "0,16")
			.end("Gesamtbetrag zu Ihren Gunsten", "62,73", "12.05.2033").note("Jahressteuerbescheinigung folgt."));
		assertPassed(result, CHECKS);
		ProposedTransaction tx = transaction(result);
		assertTrue(tx.postings().toString(), tx.balanced());
		assertEquals("Dividend", tx.kind());
		assertNumber("-81.82", tx.postings().get(0).value());
		assertEquals(9, tx.postings().size());
		assertCash(tx, "62.73", LocalDate.of(2033, 5, 12));
	}

	/** A distribution of a fund, for a part of a share. */
	public void testPrintedDistribution() throws DocumentParseException {
		ParseResult result = parse(taxes(printed("Ertragsgutschrift", "250,12345").row("Ertragsausschüttung per Stück", "0,12 EUR", null)
			.row("Ausschüttung mit Teilfreist. per Stück", "0,084 EUR", null)
			.row("Ex-Tag", "08.05.2033", null).row("Zahltag", "12.05.2033", null).row("Brutto", "EUR", "30,01"), "1,80", "0,14", "0,09")
			.end("Gesamtbetrag zu Ihren Gunsten", "25,95", "12.05.2033").note("Keine Fondsausgangsquellensteuer"));
		assertPassed(result, CHECKS);
		ProposedTransaction tx = transaction(result);
		assertTrue(tx.postings().toString(), tx.balanced());
		assertEquals("Distribution", tx.kind());
		assertNumber("0.12", result.fields().get("incomePerUnit"));
		assertEquals(8, tx.postings().size());
		assertCash(tx, "25.95", LocalDate.of(2033, 5, 12));
	}

	public static Test suite() {
		return ParserTests.suite(TestIncomeSettlementParser.class);
	}
}
