/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ArtificialSettlementLayout.*;
import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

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
 * Test of the parser script for <code>ING:Wertpapierabrechnung</code> against the family of its
 * layout, built with {@link ArtificialSettlementLayout}: sells with taxes, lines with unknown
 * labels, bonds with accrued interest, foreign currencies, a main block on two pages, settlements
 * without notes and footer.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestSettlementVariants extends BasicTestCase {

	private static final String TYPE = "ING:Wertpapierabrechnung";

	private static final String SUM_CHECK = "gross value + adjustments = end amount";

	private static final String[] CHECKS = { "order type is known", "amounts in EUR", "quantity * price = gross value",
		SUM_CHECK };

	private static ParseResult parse(ArtificialSettlementLayout layout) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(TYPE, layout.toPdf()));
	}

	private static ProposedTransaction transaction(ParseResult result) {
		assertEquals(1, result.transactions().size());
		return result.transactions().get(0);
	}

	private static void assertPosting(ProposedPosting posting, String category, String label, String value) {
		assertTrue(posting.account().toString(), posting.account() instanceof AccountRef.Category);
		AccountRef.Category account = (AccountRef.Category) posting.account();
		assertEquals(category, account.category());
		assertEquals(label, account.label());
		assertEquals(label, posting.memo());
		assertNumber(value, posting.value());
		assertNumber(value, posting.amount());
	}

	private static void assertBalanced(ParseResult result, String quantity, String securityValue, String cash) {
		ProposedTransaction tx = transaction(result);
		assertTrue(tx.postings().toString(), tx.balanced());
		assertEquals(0, BigDecimal.ZERO.compareTo(tx.valueSum()));
		ProposedPosting security = tx.postings().get(0);
		assertEquals(new AccountRef.DepotPosition("1234567890", "YY0000TEST22", "TEST02",
			"Artificial Industries Corp. Reg.Shares (Test)/1 YY-,000001"), security.account());
		assertNumber(quantity, security.amount());
		assertNumber(securityValue, security.value());
		ProposedPosting settlement = tx.postings().get(tx.postings().size() - 1);
		assertEquals(new AccountRef.Iban("DE43123456789012345678"), settlement.account());
		assertNumber(cash, settlement.value());
		assertEquals(LocalDate.of(2032, 11, 13), settlement.valueDate());
	}

	/**
	 * A sell with commission and taxes printed unsigned: the security leaves the depot, the end
	 * amount is credited, fees and taxes are expenses of their categories.
	 */
	public void testSellWithTaxes() throws DocumentParseException {
		ParseResult result = parse(order("Verkauf", "Stück", "12,00", "EUR", "103,50")
			.eur("Kurswert", "1.242,00").eur("Provision", "6,90").eur("Kapitalertragsteuer", "25,00")
			.eur("Solidaritätszuschlag", "1,37").eur("Kirchensteuer", "2,00")
			.end("Endbetrag zu Ihren Gunsten", "1.206,73").note("Wertpapiere zulasten Mustersammelverwahrung."));

		assertPassed(result, CHECKS);
		assertEquals("gross value - adjustments = 1206.73 matches end amount = 1206.73 (tolerance 0.01)",
			result.check(SUM_CHECK).message());
		ProposedTransaction tx = transaction(result);
		assertEquals("Sell", tx.kind());
		assertEquals("Verkauf Artificial Industries Corp. Reg.Shares (Test)/1 YY-,000001", tx.description());
		assertEquals(6, tx.postings().size());
		assertBalanced(result, "-12", "-1242", "1206.73");
		assertPosting(tx.postings().get(1), "fee", "Provision", "6.9");
		assertPosting(tx.postings().get(2), "tax", "Kapitalertragsteuer", "25");
		assertPosting(tx.postings().get(3), "tax", "Solidaritätszuschlag", "1.37");
		assertPosting(tx.postings().get(4), "tax", "Kirchensteuer", "2");
		assertNumber("103.5", tx.postings().get(0).price());
		assertEquals("Gunsten", result.fields().get("netDirection"));
		assertEquals(List.of("Wertpapiere zulasten Mustersammelverwahrung."), result.fields().get("notes"));

		// The same sell with the deductions printed with their sign, and a tax refund.
		result = parse(order("Verkauf aus Auszahlplan", "Stück", "12,00", "EUR", "103,50")
			.eur("Kurswert", "1.242,00").eur("Provision", "- 6,90").eur("Kapitalertragsteuer", "- 25,00")
			.eur("Solidaritätszuschlag", "1,37").end("Endbetrag zu Ihren Gunsten", "1.211,47"));
		assertPassed(result, CHECKS);
		assertBalanced(result, "-12", "-1242", "1211.47");
		assertPosting(transaction(result).postings().get(1), "fee", "Provision", "6.9");
		assertPosting(transaction(result).postings().get(2), "tax", "Kapitalertragsteuer", "25");
		assertPosting(transaction(result).postings().get(3), "tax", "Solidaritätszuschlag", "-1.37");

		// A tax that is not what the end amount says: the check fails, the proposal does not balance.
		result = parse(order("Verkauf", "Stück", "12,00", "EUR", "103,50")
			.eur("Kurswert", "1.242,00").eur("Provision", "6,90").eur("Kapitalertragsteuer", "52,00")
			.end("Endbetrag zu Ihren Gunsten", "1.210,10"));
		CheckResult check = assertFailed(result, SUM_CHECK);
		assertEquals("gross value - adjustments = 1183.1 differs from end amount = 1210.1 (tolerance 0.01)",
			check.message());
		assertFalse(transaction(result).balanced());
	}

	/**
	 * A tax is one under each name ING has for it, in all scripts that read a settlement: the sums are right as well if it is taken for a
	 * fee, so no check notices.
	 */
	public void testNamesOfTaxes() throws DocumentParseException {
		List<String> taxes = List.of("Kapitalertragsteuer", "Kapitalertragssteuer", "KapSt", "Abgeltungsteuer", "Abgeltungssteuer", "Solidaritätszuschlag", "SolZ", "Kirchensteuer", "KiSt");
		List<String> sourceTaxes = List.of("Quellensteuer", "QuSt", "Ausländische Quellensteuer", "Einbehaltene Quellensteuer");
		for (String label : Stream.concat(taxes.stream(), sourceTaxes.stream()).toList()) {
			for (String printed : List.of(label, label + " 25,00 %", label.toUpperCase())) {
				ParseResult sale = parse(order("Verkauf", "Stück", "12,00", "EUR", "103,50").eur("Kurswert", "1.242,00").eur("Provision", "6,90").eur(printed, "25,10")
					.end("Endbetrag zu Ihren Gunsten", "1.210,00"));
				assertPassed(sale, CHECKS);
				assertPosting(transaction(sale).postings().get(1), "fee", "Provision", "6.9");
				assertPosting(transaction(sale).postings().get(2), "tax", printed, "25.1");

				ParseResult income = FormMapping.kept(DocumentParser.getInstance().parse("ING:Ertragsabrechnung", ArtificialSettlementLayout.income("Dividendengutschrift", "25,00")
					.row("Zins-/Dividendensatz", "EUR", "4,00").eur("Brutto", "100,00").eur(printed, "25,10").end("Gesamtbetrag zu Ihren Gunsten", "74,90").toPdf()));
				assertEquals(List.of(), income.failedChecks());
				assertPosting(transaction(income).postings().get(1), "tax", printed, "25.1");
			}
			ParseResult advance = DocumentParser.getInstance().parse("ING:Vorabpauschale", ArtificialDepotLetters.advanceTaxNamed(label));
			assertEquals(label, taxes.contains(label) ? List.of() : List.of("taxes are known"), advance.failedChecks().stream().map(CheckResult::name).toList());
		}
	}

	/**
	 * A buy with lines the script has no word for, without notes and footer: every line with an
	 * amount is a posting, an unknown label a fee with that label.
	 */
	public void testUnknownLinesWithoutNotes() throws DocumentParseException {
		ParseResult result = parse(order("Kauf", "Stück", "0,5", "EUR", "103,50")
			.eur("Kurswert", "51,75").eur("Provision", "4,90").eur("Handelsplatzgebühr", "2,05")
			.eur("Fremde Spesen", "0,30").eur("Rabatt", "- 1,00").eur("Zwischensumme", "58,00")
			.end("Endbetrag zu Ihren Lasten", "58,00").withoutFooter());

		assertPassed(result, CHECKS);
		ProposedTransaction tx = transaction(result);
		assertEquals("Buy", tx.kind());
		assertEquals(6, tx.postings().size());
		assertBalanced(result, "0.5", "51.75", "-58");
		assertPosting(tx.postings().get(1), "fee", "Provision", "4.9");
		assertPosting(tx.postings().get(2), "fee", "Handelsplatzgebühr", "2.05");
		assertPosting(tx.postings().get(3), "fee", "Fremde Spesen", "0.3");
		assertPosting(tx.postings().get(4), "fee", "Rabatt", "-1");
		assertEquals(List.of(), result.fields().get("notes"));

		// Notes without the footer sentence are read to the end of the page.
		result = parse(order("Kauf", "Stück", "0,5", "EUR", "103,50").eur("Kurswert", "51,75")
			.end("Endbetrag zu Ihren Lasten", "51,75").note("Auftraggeber war Erika Mustermann.").withoutFooter());
		assertPassed(result, CHECKS);
		assertEquals(List.of("Auftraggeber war Erika Mustermann."), result.fields().get("notes"));
		assertEquals(2, transaction(result).postings().size());
	}

	/**
	 * A bond: the nominal value in a currency, the price in percent, accrued interest paid by the
	 * buyer and received by the seller.
	 */
	public void testBondWithAccruedInterest() throws DocumentParseException {
		ParseResult result = parse(order("Kauf", "EUR", "2.000,00", "%", "99,50")
			.eur("Kurswert", "1.990,00").eur("Stückzinsen für 45 Tage", "12,33").eur("Provision", "9,90")
			.end("Endbetrag zu Ihren Lasten", "2.012,23"));
		assertPassed(result, CHECKS);
		assertBalanced(result, "2000", "1990", "-2012.23");
		assertPosting(transaction(result).postings().get(1), "interest", "Stückzinsen für 45 Tage", "12.33");
		assertNull(transaction(result).postings().get(0).price());
		assertEquals("%", result.fields().get("priceCurrency"));
		assertEquals("EUR", result.fields().get("quantityUnit"));

		result = parse(order("Verkauf", "EUR", "2.000,00", "%", "99,50")
			.eur("Kurswert", "1.990,00").eur("Stückzinsen", "12,33").eur("Provision", "9,90")
			.end("Endbetrag zu Ihren Gunsten", "1.992,43"));
		assertPassed(result, CHECKS);
		assertBalanced(result, "-2000", "-1990", "1992.43");
		assertPosting(transaction(result).postings().get(1), "interest", "Stückzinsen", "-12.33");
		assertPosting(transaction(result).postings().get(2), "fee", "Provision", "9.9");
	}

	/**
	 * A trade in a foreign currency: the end amount in EUR is booked, the security keeps the original
	 * amount and the exchange rate. With the gross value in EUR printed, and computed from the rate.
	 */
	public void testForeignCurrency() throws DocumentParseException {
		ParseResult result = parse(order("Kauf", "Stück", "10,00", "USD", "108,50")
			.row("Kurswert", "USD", "1.085,00").row("Devisenkurs (EUR/USD)", "", "1,0850")
			.eur("Kurswert in EUR", "1.000,00").eur("Provision", "9,90")
			.end("Endbetrag zu Ihren Lasten", "1.009,90"));
		assertPassed(result, CHECKS);
		assertEquals("price in USD, gross value in USD, end amount in EUR, exchange rate 1.085",
			result.check("amounts in EUR").message());
		assertBalanced(result, "10", "1000", "-1009.9");
		ProposedPosting security = transaction(result).postings().get(0);
		assertNumber("1085", (BigDecimal) security.bankAttributes().get("originalAmount"));
		assertEquals("USD", security.bankAttributes().get("originalCurrency"));
		assertNumber("1.085", (BigDecimal) security.bankAttributes().get("exchangeRate"));
		assertNull(security.price());
		assertNumber("1085", result.fields().get("grossValue"));
		assertEquals(3, transaction(result).postings().size());

		// Without the gross value in EUR: by the rate; a fee in the foreign currency likewise.
		result = parse(order("Verkauf", "Stück", "10,00", "USD", "108,50")
			.row("Kurswert", "USD", "1.085,00").row("Fremde Spesen", "USD", "2,17")
			.row("Umrechnungskurs", "USD", "1,0850").eur("Provision", "9,90")
			.end("Endbetrag zu Ihren Gunsten", "988,10"));
		assertPassed(result, CHECKS);
		assertBalanced(result, "-10", "-1000", "988.1");
		assertPosting(transaction(result).postings().get(1), "fee", "Fremde Spesen", "2");
		assertPosting(transaction(result).postings().get(2), "fee", "Provision", "9.9");

		// No exchange rate and no gross value in EUR: nothing can be booked.
		result = parse(order("Kauf", "Stück", "10,00", "USD", "108,50").row("Kurswert", "USD", "1.085,00")
			.end("Endbetrag zu Ihren Lasten", "1.000,00"));
		assertEquals(List.of("amounts in EUR", SUM_CHECK), result.failedChecks().stream().map(CheckResult::name).toList());
		assertEquals("price in USD, gross value in USD, end amount in EUR, no exchange rate",
			result.check("amounts in EUR").message());
	}

	/** Shares of a new issue, subscribed in a foreign currency: the rate and the converted value are on one line, without a space. */
	public void testSubscription() throws DocumentParseException {
		ParseResult result = parse(new ArtificialSettlementLayout().row("Wertpapierabrechnung", "Kauf Zeichnung", null)
			.row("Ordernummer", "777888999.001", null).row("ISIN (WKN)", "YY0000TEST22 (TEST02)", null)
			.row("Wertpapierbezeichnung", "Artificial Industries Corp.", null).row(null, "Reg.Shares (Test)/1 YY-,000001", null)
			.row("Nominale", "Stück", "5,25").row("Kurs", "USD", "120,00")
			.row("Ausführungstag / -zeit", "11.11.2032 um 12:21:28 Uhr", null).row("Kurswert", "USD", "630,00")
			.row("Zwischensumme", "USD", "630,00").row("umger. zum Devisenkurs", "(USD = 1,125000)EUR", "560,00")
			.eur("Provision", "6,40").end("Endbetrag zu Ihren Lasten", "566,40"));
		assertPassed(result, CHECKS);
		assertBalanced(result, "5.25", "560", "-566.4");
		assertEquals(3, transaction(result).postings().size());
		assertNumber("1.125", (BigDecimal) transaction(result).postings().get(0).bankAttributes().get("exchangeRate"));
	}

	/**
	 * The main block continues on a second page below a repeated depot header; the labels of the
	 * header have no colon and the depot number another label.
	 */
	public void testTwoPagesAndPlainHeader() throws DocumentParseException {
		ArtificialSettlementLayout layout = order("Kauf", "Stück", "12,00", "EUR", "103,50")
			.eur("Kurswert", "1.242,00").pageBreak().eur("Provision", "6,90").eur("Börsenentgelt", "1,10")
			.end("Endbetrag zu Ihren Lasten", "1.250,00").note("Auftraggeber war Erika Mustermann.");
		ParseResult result = parse(layout);
		assertPassed(result, CHECKS);
		assertBalanced(result, "12", "1242", "-1250");
		assertEquals(4, transaction(result).postings().size());
		assertPosting(transaction(result).postings().get(2), "fee", "Börsenentgelt", "1.1");
		assertEquals(List.of("Auftraggeber war Erika Mustermann."), result.fields().get("notes"));
		assertEquals(LocalDate.of(2032, 11, 12), result.fields().get("documentDate"));

		ParseResult plain = parse(layout.plainHeader("Depotnummer"));
		assertPassed(plain, CHECKS);
		assertEquals(result.transactions(), plain.transactions());
		assertEquals(result.fields(), plain.fields());
		assertEquals(List.of("Erika Mustermann", "Max Mustermann"), plain.fields().get("depotHolders"));
	}

	/**
	 * What still does not fit: a settlement whose main block does not end, or that names no depot.
	 */
	public void testDoesNotFit() {
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, TYPE,
			order("Kauf", "Stück", "12,00", "EUR", "103,50").eur("Kurswert", "1.242,00").toPdf(), null);
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Not found: the end of the main block (label 'Valuta')"));

		ex = assertFails(Reason.EVALUATION_FAILED, TYPE, order("Kauf", "Stück", "12,00", "EUR", "103,50")
			.eur("Kurswert", "1.242,00").end("Endbetrag zu Ihren Lasten", "1.242,00").plainHeader("Kundennummer").toPdf(),
			null);
		assertTrue(ex.getMessage(),
			ex.getMessage().endsWith("Not found: the number of the depot (label 'Direkt-Depot Nr.')"));
	}

	public void testDeterministic() throws DocumentParseException {
		assertDeterministic(TYPE, order("Verkauf", "Stück", "12,00", "EUR", "103,50").eur("Kurswert", "1.242,00")
			.eur("Provision", "6,90").end("Endbetrag zu Ihren Gunsten", "1.235,10").toPdf(), null);
	}

	public static Test suite() {
		return ParserTests.suite(TestSettlementVariants.class);
	}
}
