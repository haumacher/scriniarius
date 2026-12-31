/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ArtificialDepotLetters.*;
import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of the parser scripts for the documents of a depot that are no settlement, and of the older
 * printing of statement and dividend, against {@link ArtificialDepotLetters}.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestDepotLetterParsers extends BasicTestCase {

	private static final String MOVEMENT = "ING:Bestandsveraenderung";

	private static final String ORDER = "ING:Orderstreichung";

	private static final String ACCEPTED = "ING:Auftragsbestaetigung";

	private static final String ADVANCE_TAX = "ING:Vorabpauschale";

	private static final String[] TAX_CHECKS = { "amounts in EUR", "taxes are known", "quantity * lump sum per unit = lump sum",
		"taxes = end amount" };

	private static final String COSTS = "ING:Kostenaufstellung";

	private static final String FEES = "ING:Entgeltaufstellung";

	private static final String VALUATION = "ING:Depotbewertung";

	private static final String STATEMENT = "ING:Jahresdepotauszug";

	private static final String INCOME = "ING:Ertragsabrechnung";

	private static ParseResult parse(String type, byte[] content) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(type, content, VALUATION.equals(type) ? "x.csv" : "x.pdf"));
	}

	private static ProposedPosting posting(ParseResult result) {
		assertEquals(1, result.transactions().size());
		ProposedTransaction tx = result.transactions().get(0);
		assertEquals(1, tx.postings().size());
		assertTrue(tx.incomplete());
		return tx.postings().get(0);
	}

	public void testTransferIn() throws DocumentParseException {
		ParseResult result = parse(MOVEMENT, transferIn("0001112223", "21,00 Stück", "04.03.2031"));
		assertPassed(result, "kind of movement is known", "direction", "one security", "ISIN check digit");
		assertEquals(new AccountRef.Depot(DEPOT), result.account());
		ProposedPosting posting = posting(result);
		assertEquals(new AccountRef.DepotPosition(DEPOT, ISIN, "TEST01", "Artificial Tech Fund Inhaber-Anteile"),
			posting.account());
		assertNumber("21", posting.amount());
		assertNumber("0", posting.value());
		assertEquals("ING:Bestandsveraenderung:0001112223", posting.sourceLineHash());
		assertEquals("Übertrag Eingang", posting.bankAttributes().get("bookingText"));
		assertEquals("Mustersammelverwahrung\nEingang aus Depotübertrag", posting.bankAttributes().get("purpose"));
		assertEquals("0001112223", posting.bankAttributes().get("reference"));
		assertEquals("Transfer", result.transactions().get(0).kind());
		assertEquals(LocalDate.of(2031, 3, 4), result.transactions().get(0).executedAt());
		assertEquals(LocalDate.of(2031, 3, 1), result.fields().get("tradeDate"));
	}

	public void testExchangeOutAndSplit() throws DocumentParseException {
		ParseResult out = parse(MOVEMENT, exchangeOut("1", "Stück 33,5", "05.03.2031"));
		assertEquals(List.of(), out.failedChecks());
		assertNumber("-33.5", posting(out).amount());
		assertEquals("Transfer", out.transactions().get(0).kind());
		assertTrue(((String) posting(out).bankAttributes().get("purpose")).endsWith("Fondsfusion im Verh. 1:0,5 in WKN TEST02"));

		ParseResult split = parse(MOVEMENT,
			movement("Aktiensplit", "gutgeschrieben", "2", ISIN, "30 Stück", "05.03.2031", "Split im Verhältnis 1:4"));
		assertEquals(List.of(), split.failedChecks());
		assertEquals("Split", split.transactions().get(0).kind());
		assertNumber("30", posting(split).amount());
	}

	/** What is not understood fails a check instead of being booked. */
	public void testMovementFailsSafely() throws DocumentParseException {
		assertFailed(parse(MOVEMENT,
			movement("Übertrag Eingang", "entnommen", "1", ISIN, "5 Stück", "05.03.2031", "Grund")), "direction");
		// A write-off is a loss, no transfer.
		assertFailed(parse(MOVEMENT,
			movement("Wertlose Ausbuchung", "entnommen", "1", ISIN, "5 Stück", "05.03.2031", "Insolvenz")),
			"kind of movement is known");
		assertFailed(parse(MOVEMENT,
			movement("Übertrag Eingang", "gutgeschrieben", "1", "XX000TEST011", "5 Stück", "05.03.2031", "Grund")),
			"ISIN check digit");
	}

	public void testOrderDeleted() throws DocumentParseException {
		ParseResult result = parse(ORDER, orderLetter("Ihre Order vom 16.02.2031 wurde auftragsgemäß gelöscht."));
		assertPassed(result, "order was deleted", "ISIN check digit");
		assertTrue(result.transactions().isEmpty() && result.snapshots().isEmpty());
		assertEquals(new AccountRef.Depot(DEPOT), result.account());
		assertEquals("0777888999", result.fields().get("orderNumber"));
		assertEquals(LocalDate.of(2031, 2, 16), result.fields().get("orderedAt"));
		assertEquals("Artificial Tech Fund Inhaber-Anteile", result.fields().get("securityName"));
		assertNumber("60", result.fields().get("quantity"));
		assertNumber("7.5", result.fields().get("limit"));

		assertFailed(parse(ORDER, orderLetter("Ihre Order vom 16.02.2031 wurde teilweise ausgeführt.")), "order was deleted");
	}

	/** An order that was accepted is no trade yet: nothing is booked. */
	public void testOrderAccepted() throws DocumentParseException {
		String sentence = "Ihren Auftrag vom 16.02.2031 haben wir wie folgt vorgemerkt:";
		ParseResult result = parse(ACCEPTED, orderAccepted("Verkauf", sentence, "7,50 EUR", true));
		assertPassed(result, "order was accepted", "ISIN check digit");
		assertEquals(DocumentKind.ORDER_CONFIRMATION, result.kind());
		assertTrue(result.transactions().isEmpty() && result.snapshots().isEmpty());
		assertEquals(new AccountRef.Depot(DEPOT), result.account());
		assertEquals("Order Anlage - Verkauf", result.fields().get("title"));
		assertEquals("0777888999", result.fields().get("orderNumber"));
		assertEquals(LocalDate.of(2031, 2, 16), result.fields().get("orderedAt"));
		assertEquals(LocalDate.of(2031, 3, 5), result.fields().get("acceptedAt"));
		assertEquals(LocalDate.of(2031, 3, 31), result.fields().get("validUntil"));
		assertEquals("Artificial Tech Fund Inhaber-Anteile", result.subject());
		assertNumber("60", result.fields().get("quantity"));
		assertNumber("7.5", result.fields().get("limit"));

		// The subscription of a new share.
		result = parse(ACCEPTED, orderAccepted("Kauf Zeichnung", sentence, "80,00 USD", false));
		assertEquals(List.of(), result.failedChecks());
		assertEquals("USD", result.fields().get("limitCurrency"));
		assertNull(result.fields().get("validUntil"));
		assertNull(result.fields().get("tradingVenue"));

		assertFailed(parse(ACCEPTED, orderAccepted("Kauf", "Ihre Order vom 16.02.2031 wurde abgelehnt.", "7,50 EUR", true)),
			"order was accepted");
	}

	/** The taxes on a fund that pays out nothing: they are booked, and the sum they are calculated from is not. */
	public void testAdvanceTax() throws DocumentParseException {
		ParseResult result = parse(ADVANCE_TAX, advanceTax("300,00", "- 58,44"));
		assertPassed(result, TAX_CHECKS);
		assertEquals(DocumentKind.ADVANCE_TAX, result.kind());
		assertEquals(new AccountRef.Depot(DEPOT), result.account());
		assertEquals("Artificial Tech Fund Inhaber-Anteile", result.subject());
		assertNumber("300", result.fields().get("lumpSum"));
		assertNumber("1.5", result.fields().get("lumpSumPerUnit"));
		assertEquals(1, result.transactions().size());
		ProposedTransaction tx = result.transactions().get(0);
		assertTrue(tx.postings().toString(), tx.balanced());
		assertEquals("Tax", tx.kind());
		assertEquals(LocalDate.of(2031, 1, 2), tx.executedAt());
		assertEquals(7, tx.postings().size());
		for (ProposedPosting tax : tx.postings().subList(0, 6)) {
			assertEquals("tax", ((AccountRef.Category) tax.account()).category());
			assertEquals(new ProposedPosting.Security(ISIN, "TEST01", "Artificial Tech Fund Inhaber-Anteile"), tax.instrument());
		}
		assertNumber("25.74", tx.postings().get(0).value());
		assertEquals("KapSt anteilig 50,00 % 24,51 %", ((AccountRef.Category) tx.postings().get(0).account()).label());
		assertEquals(new AccountRef.Iban("DE43123456789012345678"), tx.postings().get(6).account());
		assertNumber("-58.44", tx.postings().get(6).value());
		assertEquals(LocalDate.of(2031, 1, 3), tx.postings().get(6).valueDate());

		// A debited amount without its minus is the same.
		assertEquals(result.transactions(), parse(ADVANCE_TAX, advanceTax("300,00", "58,44")).transactions());
	}

	/** Units bought during the year: the lump sum is less than what the units give, but at least a twelfth of it. */
	public void testAdvanceTaxReduced() throws DocumentParseException {
		for (String lumpSum : new String[] { "300,00", "268,55", "25,00" }) {
			ParseResult result = parse(ADVANCE_TAX, advanceTaxReduced(lumpSum));
			assertPassed(result, TAX_CHECKS);
			assertEquals(1, result.transactions().size());
		}
		for (String lumpSum : new String[] { "300,10", "24,00" }) {
			assertFailed(parse(ADVANCE_TAX, advanceTaxReduced(lumpSum)), "quantity * lump sum per unit = lump sum");
		}
	}

	/** Nothing to be paid is nothing to be booked. */
	public void testAdvanceTaxOfNothing() throws DocumentParseException {
		for (boolean isAllowance : new boolean[] { true, false }) {
			ParseResult result = parse(ADVANCE_TAX, advanceTaxOfNothing(isAllowance));
			assertPassed(result, TAX_CHECKS);
			assertTrue(result.transactions().isEmpty() && result.snapshots().isEmpty());
			assertNumber("0", result.fields().get("netTotal"));
			assertNumber("200", result.fields().get("quantity"));
		}
	}

	public void testAdvanceTaxFailsSafely() throws DocumentParseException {
		assertFailed(parse(ADVANCE_TAX, advanceTax("300,00", "- 68,44")), "taxes = end amount");
		assertFailed(parse(ADVANCE_TAX, advanceTax("310,00", "- 58,44")), "quantity * lump sum per unit = lump sum");
	}

	public void testCostReport() throws DocumentParseException {
		ParseResult result = parse(COSTS, costReport("30,00 EUR"));
		assertPassed(result, "service costs + product costs = total costs", "costs per security add up",
			"securities = total costs");
		assertTrue(result.transactions().isEmpty() && result.snapshots().isEmpty());
		assertEquals(LocalDate.of(2030, 1, 1), result.fields().get("periodFrom"));
		assertEquals(LocalDate.of(2030, 12, 31), result.fields().get("periodTo"));
		List<?> securities = (List<?>) result.fields().get("securities");
		assertEquals(2, securities.size());
		Map<?, ?> second = (Map<?, ?>) securities.get(1);
		assertEquals("ARTIFICIAL BALANCED FUND", second.get("name"));
		assertEquals(OTHER, second.get("isin"));
		assertNumber("12", second.get("productCosts"));
		assertNumber("20", second.get("totalCosts"));

		assertEquals(2, parse(COSTS, costReport("31,00 EUR")).failedChecks().size());

		// A security in another currency.
		result = parse(COSTS, costReport("30,23 EUR", "0,23 EUR", "20,23 EUR"));
		assertPassed(result, "service costs + product costs = total costs", "costs per security add up", "securities = total costs");
		assertNumber("0.23", result.fields().get("currencyCosts"));
	}

	/** The fees of an account are in its statements already: nothing is booked. */
	public void testAccountFees() throws DocumentParseException {
		String iban = ValueParsers.germanIban("50010517", "2233445566");
		ParseResult result = parse(FEES, accountFees(iban, "17,88 EUR"));
		assertPassed(result, "IBAN check digits", "period stated", "totals readable");
		assertTrue(result.transactions().isEmpty() && result.snapshots().isEmpty());
		assertEquals(new AccountRef.Iban(iban), result.account());
		assertEquals(LocalDate.of(2031, 1, 5), result.date());
		assertEquals(LocalDate.of(2030, 1, 1), result.period().from());
		assertEquals(LocalDate.of(2030, 12, 31), result.period().to());
		assertNumber("17.88", result.fields().get("feesPaid"));
		assertNumber("1.2", result.fields().get("interestPaid"));
		assertNull(result.fields().get("interestReceived"));

		assertFailed(parse(FEES, accountFees(iban, "siehe unten")), "totals readable");
	}

	public void testValuation() throws DocumentParseException {
		ParseResult result = parse(VALUATION, valuation("1.250,00", WITH_COST, WITHOUT_COST));
		assertPassed(result, "amounts in EUR", "ISIN check digits", "all lines read", "quantity * price = value", "cost",
			"gain", "sum of position values = total value");
		assertEquals(LocalDate.of(2031, 12, 31), result.snapshots().get(0).snapshotDate());
		assertNumber("1250", result.snapshots().get(0).totalValue());
		List<ProposedSnapshotPosition> positions = result.snapshots().get(0).positions();
		assertEquals(2, positions.size());
		assertNumber("1500", positions.get(0).costValue());
		assertNumber("1000", positions.get(0).value());
		assertNumber("2.5", positions.get(1).quantity());
		assertNull(positions.get(1).costValue());

		// An empty depot.
		result = parse(VALUATION, valuation("0,00"));
		assertEquals(List.of(), result.failedChecks());
		assertEquals(List.of(), result.snapshots().get(0).positions());
	}

	public void testValuationFailsSafely() throws DocumentParseException {
		assertFailed(parse(VALUATION, valuation("1.251,00", WITH_COST, WITHOUT_COST)), "sum of position values = total value");
		assertFailed(parse(VALUATION, valuation("1.000,00", WITH_COST.replace("1.500,00", "1.400,00").replace("-500,00", "-400,00"))),
			"cost");
		assertFailed(parse(VALUATION, valuation("1.000,00", WITH_COST.replace("-500,00", "500,00"))), "gain");
		assertFailed(parse(VALUATION, valuation("1.000,00", WITH_COST, WITHOUT_COST.replace(OTHER, ""))), "all lines read");
		assertFailed(parse(VALUATION, valuation("1.000,00", WITH_COST.replace("\"1.000,00\";\"EUR\"", "\"1.000,00\";\"USD\""))),
			"amounts in EUR");
		// A price in another currency is no error: the value is in EUR, the snapshot has no price.
		ParseResult foreign = parse(VALUATION, valuation("1.000,00", WITH_COST.replace("\"100,00\";\"EUR\"", "\"117,00\";\"USD\"")));
		assertEquals(List.of(), foreign.failedChecks());
		assertNull(foreign.snapshots().get(0).positions().get(0).price());
	}

	public void testOlderStatement() throws DocumentParseException {
		ParseResult result = parse(STATEMENT, olderStatement("1,25"));
		assertEquals(List.of(), result.failedChecks());
		assertNumber("1400", result.snapshots().get(0).totalValue());
		List<ProposedSnapshotPosition> positions = result.snapshots().get(0).positions();
		assertEquals("Artificial Tech Fund Namens-Aktien o.N.", positions.get(0).name());
		assertNumber("100", positions.get(0).price());
		// 125 USD at 1,25 USD per EUR.
		assertNumber("100", positions.get(1).price());

		assertFailed(parse(STATEMENT, olderStatement("1,50")), "quantity * price = value");
	}

	/** A statement of a shorter period has another title; a date in the title is the one of the statement. */
	public void testStatementTitles() throws DocumentParseException {
		for (String title : List.of("Depotauszug", "Quartalsdepotauszug", "Depotauszug per 31.12.2030")) {
			ParseResult result = parse(STATEMENT, statement(title, "1,25"));
			assertEquals(title, List.of(), result.failedChecks());
			assertEquals(title, LocalDate.of(2030, 12, 31), result.snapshots().get(0).snapshotDate());
			assertEquals(title, 2, result.snapshots().get(0).positions().size());
		}
	}

	/** The newer printing has other column headers, a second header line and the kind of custody. */
	public void testNewerStatement() throws DocumentParseException {
		ParseResult result = parse(STATEMENT, newerStatement("14.005,55 EUR"));
		assertEquals(List.of(), result.failedChecks());
		assertEquals(LocalDate.of(2031, 6, 30), result.snapshots().get(0).snapshotDate());
		List<ProposedSnapshotPosition> positions = result.snapshots().get(0).positions();
		assertEquals(2, positions.size());
		assertEquals("Artificial Tech Fund Inhaber-Anteile", positions.get(0).name());
		assertNumber("10", positions.get(0).quantity());
		assertNumber("1100.555", positions.get(0).price());
		assertNumber("11005.55", positions.get(0).value());
		assertEquals("Artificial World ETF Inhaber-Anteile", positions.get(1).name());
		assertEquals(OTHER, positions.get(1).isin());
		assertNumber("1200", positions.get(1).quantity());
		assertNumber("3000", positions.get(1).value());

		assertFailed(parse(STATEMENT, newerStatement("14.105,55 EUR")), "sum of position values = total value");
	}

	/** The next printing nobody has seen yet: column headers and label of the total are unknown. */
	public void testStatementWithUnknownHeaders() throws DocumentParseException {
		String[] headers = { "Alpha", "Beta", "Gamma", "Delta", "Epsilon" };
		ParseResult known = parse(STATEMENT, newerStatement("14.005,55 EUR"));
		ParseResult unknown = parse(STATEMENT, newerStatement("14.005,55 EUR", "Zusammen", headers));
		assertEquals(List.of(), unknown.failedChecks());
		assertEquals(known.snapshots(), unknown.snapshots());

		// Without a number that is the sum of the positions there is no total, and no result.
		assertFails(Reason.EVALUATION_FAILED, STATEMENT, newerStatement("14.105,55 EUR", "Zusammen", headers), null);
	}

	public void testOlderDividend() throws DocumentParseException {
		String iban = ParserFunctions.germanIban("12345678", "1234567890");
		for (String label : List.of("BLZ:", "Bankleitzahl")) {
			ParseResult result = parse(INCOME, olderDividend(label));
			assertEquals(List.of(), result.failedChecks());
			ProposedTransaction tx = result.transactions().get(0);
			assertTrue(tx.balanced());
			assertEquals(new AccountRef.Iban(iban), tx.postings().get(1).account());
			assertEquals("Dividendengutschrift: Steuerfreie Leistung aus dem steuerlichen Einlagekonto §27 KStG.",
				tx.postings().get(0).memo());
		}
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, INCOME, olderDividend("Code"), "x.pdf");
		assertTrue(ex.getMessage(), ex.getMessage().contains("the bank code of the settlement account"));
	}

	/** Each document fits its own script only, among all scripts of the application. */
	public void testMutualRefusal() throws DocumentParseException {
		Map<String, byte[]> documents = new LinkedHashMap<>();
		documents.put(MOVEMENT, transferIn("1", "5 Stück", "05.03.2031"));
		documents.put(ORDER, orderLetter("Ihre Order vom 16.02.2031 wurde gelöscht."));
		documents.put(ACCEPTED, orderAccepted("Kauf", "Ihren Auftrag vom 16.02.2031 haben wir wie folgt vorgemerkt:", "7,50 EUR", true));
		documents.put(ADVANCE_TAX, advanceTax("300,00", "- 58,44"));
		documents.put(COSTS, costReport("30,00 EUR"));
		documents.put(FEES, accountFees(ValueParsers.germanIban("50010517", "2233445566"), "17,88 EUR"));
		documents.put(VALUATION, valuation("1.000,00", WITH_COST));
		documents.put(STATEMENT, olderStatement("1,25"));
		documents.put(INCOME, olderDividend("BLZ"));
		documents.put("ING:Wertpapierabrechnung", ArtificialBuySettlement.SINGLE_ORDER.toPdf());
		documents.put("ING:Bestandsdetails", ArtificialHoldings.SINGLE.toPdf());
		documents.put("ING:Kontoauszug", ArtificialBankStatement.FIRST.toPdf());
		documents.put("ING:Umsatzanzeige", ArtificialAccountCsv.EXPORT.toBytes());
		for (String type : documents.keySet()) {
			for (Map.Entry<String, byte[]> document : documents.entrySet()) {
				if (type.equals(document.getKey())) {
					assertNotNull(DocumentParser.getInstance().parse(type, document.getValue(), null));
				} else {
					assertFails(Reason.EVALUATION_FAILED, type, document.getValue(), null);
				}
			}
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestDepotLetterParsers.class);
	}
}
