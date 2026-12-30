/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.PortfolioSamples.*;
import static de.haumacher.scriniarius.TestAccounts.assertRefused;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.PortfolioCheck;
import de.haumacher.scriniarius.bank.parser.ArtificialDepotLetters;
import de.haumacher.scriniarius.bank.parser.ArtificialHoldings;

/**
 * Tests portfolios, from the documents of the bank to the units of each security: settlements and the lines of the bank account in both
 * orders, what is missing, and what becomes of the bookings when a document is deleted, restored or moved.
 */
public class TestPortfolios extends BasicTestCase {

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _current;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("portfolio-test-anna");
		_ben = account("portfolio-test-ben");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Current account", "Repairs"));
		change(root(), "d -> iban -> scriniariusSetAccount($d, true, 'EUR', true, [], $iban)", dossier("Current account"), IBAN);
		_current = (TLObject) dossier("Current account").tValueByName("account");
	}

	private static TLObject dossier(String name) {
		return (TLObject) eval(root(), "n -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $n).singleElement()", name);
	}

	private static TLObject dossier(Paper paper) {
		return ((TLObject) eval(root(), "n -> all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#isin`) == $n).singleElement()", paper.isin())).tContainer();
	}

	/** The documents print the class of the security behind its name. */
	private static String plain(String text) {
		return text.replaceAll(" (Reg\\.Shares \\(Test\\)|Inhaber-Anteile)", "");
	}

	private void portfolio() {
		change(_anna, "a -> n -> { d = new(`scriniarius:Dossier`); $d.set(`scriniarius:Dossier#area`, $a); $d.set(`scriniarius:Dossier#name`, 'Portfolio'); scriniariusSetPortfolio($d, $n); }",
			_area, NUMBER);
	}

	/** The lines of a security, the oldest first: day, what, units, price, amount, units after it. */
	private static String sheet(Paper paper) {
		List<Object> rows = new ArrayList<>((List<?>) english(root(), """
			d -> scriniariusSecurityLines($d)
			  .map(l -> [dateFormat("yyyy-MM-dd").format($l["date"]), $l["what"], $l["quantity"], $l["price"], $l["amount"], $l["after"], $l["cost"]])""", dossier(paper)));
		Collections.reverse(rows);
		return plain(rows.stream().map(row -> {
			List<?> cells = (List<?>) row;
			return cells.get(0) + " " + cells.get(1) + number(" %+.2f", cells.get(2)) + number(" @%.2f", cells.get(3)) + number(" %.2f EUR", cells.get(4)) + number(" = %.2f", cells.get(5))
				+ number(" cost %.2f", cells.get(6));
		}).collect(Collectors.joining("\n")));
	}

	private static String number(String format, Object value) {
		return value == null ? "" : String.format(Locale.ROOT, format, value);
	}

	/** The payments: the state, and each account with its amount and its units. */
	private static String payments() {
		return plain(((List<?>) eval(root(), """
			all(`scriniarius:Payment`).map(p -> [dateFormat("yyyy-MM-dd").format($p.get(`scriniarius:Payment#date`)), $p.get(`scriniarius:Payment#state`).get(`tl.model:TLClassifier#name`),
			  $p.get(`scriniarius:Payment#postings`).map(x -> [$x.get(`scriniarius:Posting#account`).container().get(`scriniarius:Dossier#name`), $x.get(`scriniarius:Posting#amount`),
			    $x.get(`scriniarius:Posting#quantity`)])]).toList()""")).stream().map(row -> {
			List<?> cells = (List<?>) row;
			return cells.get(0) + " " + cells.get(1) + ": " + ((List<?>) cells.get(2)).stream()
				.map(posting -> ((List<?>) posting).get(0) + number(" %.2f", ((List<?>) posting).get(1)) + number(" (%+.2f)", ((List<?>) posting).get(2))).sorted().collect(Collectors.joining(", "));
		}).sorted().collect(Collectors.joining("\n")));
	}

	private static BinaryData first() {
		return purchase(ETF, "3", "100", "01.03.2031", "03.03.2031");
	}

	private static BinaryData second() {
		return purchase(ETF, "5", "110", "01.09.2031", "03.09.2031");
	}

	private static BinaryData third() {
		return purchase(ETF, "7", "140", "30.10.2031", "03.11.2031");
	}

	/** The debits of the three purchases, which name the security, its ISIN and nothing. */
	private static BinaryData debits() {
		return statement("01.03.", "30.11.", "5000", line("03.03.", "Wertpapierkauf", "World ETF 3 Anteile", "-300"), line("20.06.", "Garage Beispiel", "Repair", "-300"),
			line("04.09.", "Wertpapierkauf", "ISIN " + ETF.isin(), "-550"), line("03.11.", "Wertpapierkauf", "Order", "-980"));
	}

	private static final String PURCHASES = """
		2031-03-01 Purchase +3.00 @100.00 -300.00 EUR = 3.00
		2031-09-01 Purchase +5.00 @110.00 -550.00 EUR = 8.00
		2031-10-30 Purchase +7.00 @140.00 -980.00 EUR = 15.00""";

	private static final String JOINED = """
		2031-03-03 assigned: Current account -300.00, World ETF 300.00 (+3.00)
		2031-06-20 open: Current account -300.00
		2031-09-04 assigned: Current account -550.00, World ETF 550.00 (+5.00)
		2031-11-03 assigned: Current account -980.00, World ETF 980.00 (+7.00)""";

	// Purchases

	/** The first document waits for its portfolio, and is booked when there is one with its number. */
	public void testFirstDocument() {
		TLObject document = add(_anna, _area, first());
		assertEquals("noAccount: No portfolio of this area has the number 1234567890. The document is booked as soon as one gets it.", state(document));
		assertEquals(0, count("Payment"));
		assertEquals("1234567890", map(eval(_anna, "d -> scriniariusPortfolioProposal($d)", document)).get("number"));

		portfolio();
		assertEquals("booked", state(document));
		assertEquals("2031-03-03 waiting: World ETF 300.00 (+3.00)", payments());
		assertEquals("2031-03-01 Purchase +3.00 @100.00 -300.00 EUR = 3.00", sheet(ETF));
		assertEquals("World ETF", plain((String) dossier(ETF).tValueByName("name")));
		assertSame(dossier("Portfolio"), dossier(ETF).tValueByName("parent"));
		assertNull("Nothing more is asked.", eval(_anna, "d -> scriniariusPortfolioProposal($d)", document));
		assertEquals("What waits for its statement is nothing to be done.", 0, ((List<?>) eval(_anna, "a -> scriniariusOpenPayments($a)", _area)).size());
	}

	/** The settlements come first. */
	public void testSettlementsThenStatement() {
		portfolio();
		add(_anna, _area, first());
		add(_anna, _area, second());
		add(_anna, _area, third());
		assertEquals(PURCHASES, sheet(ETF));
		add(_anna, _area, debits());
		assertEquals(JOINED, payments());
		assertEquals(PURCHASES, sheet(ETF));
		assertEquals(2870.0, eval(root(), "a -> scriniariusAccountBalance($a)", _current));
	}

	/** The statement comes first: the books are the same. */
	public void testStatementThenSettlements() {
		portfolio();
		add(_anna, _area, debits());
		add(_anna, _area, third());
		add(_anna, _area, first());
		add(_anna, _area, second());
		assertEquals(JOINED, payments());
		assertEquals(PURCHASES, sheet(ETF));
	}

	/** A savings plan pays the same each month: every settlement finds its own debit, in any order. */
	public void testSavingsPlan() {
		portfolio();
		List<BinaryData> settlements = new ArrayList<>();
		for (int month = 1; month <= 6; month++) {
			settlements.add(purchase(ETF, "2", "50", "0" + month + ".0" + month + ".2031", "0" + (month + 2) + ".0" + month + ".2031"));
		}
		add(_anna, _area, settlements.get(4));
		add(_anna, _area, settlements.get(1));
		add(_anna, _area, statement("01.01.", "30.06.", "5000", line("03.01.", "Sparplan", "World ETF", "-100"), line("04.02.", "Sparplan", "World ETF", "-100"),
			line("05.03.", "Sparplan", "World ETF", "-100"), line("06.04.", "Sparplan", "World ETF", "-100"), line("07.05.", "Sparplan", "World ETF", "-100"),
			line("08.06.", "Sparplan", "World ETF", "-100")));
		for (int index : new int[] {5, 0, 3, 2}) {
			add(_anna, _area, settlements.get(index));
		}
		String expected = List.of("01-03", "02-04", "03-05", "04-06", "05-07", "06-08").stream()
			.map(date -> "2031-" + date + " assigned: Current account -100.00, World ETF 100.00 (+2.00)").collect(Collectors.joining("\n"));
		assertEquals(expected, payments());
	}

	/** The statement of the year does not count yet what was bought two days before: nothing is missing. */
	public void testPurchaseAtTheEndOfTheYear() {
		portfolio();
		add(_anna, _area, purchase(ETF, "3", "100", "03.03.2031", "05.03.2031"));
		add(_anna, _area, purchase(ETF, "5", "110", "30.12.2031", "02.01.2032"));
		String before = sheet(ETF);
		add(_anna, _area, holdings("31.12.2031", position(ETF, "3", "120")));
		assertEquals(before, sheet(ETF));
		add(_anna, _area, holdings("31.12.2032", position(ETF, "8", "130")));
		assertEquals(before, sheet(ETF));
	}

	/** Two lines are possible: a person says which it is, in both orders. */
	public void testTwoDebits() {
		portfolio();
		BinaryData lines = statement("01.03.", "31.03.", "5000", line("03.03.", "Wertpapierkauf", "Order A", "-300"), line("04.03.", "Wertpapierkauf", "Order B", "-300"));
		TLObject settlement = add(_anna, _area, purchase(ETF, "3", "100", "28.02.2031", "02.03.2031"));
		add(_anna, _area, lines);
		assertEquals("undecided", state(settlement));
		assertEquals(3, count("Payment"));
		TLObject question = (TLObject) eval(root(), "all(`scriniarius:UndecidedLine`).singleElement()");
		change(_anna, "l -> scriniariusSameBooking($l, $l.get(`scriniarius:UndecidedLine#candidates`).filter(x -> $x.get(`scriniarius:Posting#purpose`) == 'Order B').singleElement())", question);
		assertEquals("booked", state(settlement));
		assertEquals("""
			2031-03-03 open: Current account -300.00
			2031-03-04 assigned: Current account -300.00, World ETF 300.00 (+3.00)""", payments());
	}

	/** Neither of the lines is it: the settlement goes on waiting and does not ask for them again. */
	public void testNoneOfTheDebits() {
		portfolio();
		add(_anna, _area, statement("01.03.", "31.03.", "5000", line("03.03.", "Garage Beispiel", "Repair", "-300")));
		TLObject settlement = add(_anna, _area, first());
		assertEquals("A line that says nothing of securities is asked about.", "undecided", state(settlement));
		change(_anna, "l -> scriniariusOtherBooking($l)", eval(root(), "all(`scriniarius:UndecidedLine`).singleElement()"));
		assertEquals("booked", state(settlement));
		book(_anna, settlement);
		assertEquals("booked", state(settlement));
		assertEquals("""
			2031-03-03 open: Current account -300.00
			2031-03-03 waiting: World ETF 300.00 (+3.00)""", payments());
	}

	/** Joined wrongly: both are payments of their own again and stay so. */
	public void testSeparate() {
		portfolio();
		TLObject settlement = add(_anna, _area, first());
		add(_anna, _area, debits());
		change(_anna, "p -> scriniariusSeparateSettlement($p)", payment("Wertpapierkauf", 300));
		String separated = "2031-03-03 open: Current account -300.00\n2031-03-03 waiting: World ETF 300.00 (+3.00)";
		assertContains(separated, payments());
		book(_anna, settlement);
		assertContains(separated, payments());
	}

	private static TLObject payment(String payee, double amount) {
		return (TLObject) eval(root(), "n -> x -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#payee`) == $n && $p.get(`scriniarius:Payment#postings`).filter(y -> $y.get(`scriniarius:Posting#amount`) == $x).size() > 0).singleElement()",
			payee, amount);
	}

	/** What the settlement says cannot be changed, whoever tries. */
	public void testSettledPaymentIsFixed() {
		portfolio();
		add(_anna, _area, first());
		add(_anna, _area, debits());
		TLObject payment = payment("Wertpapierkauf", 300);
		change(root(), "d -> scriniariusSetAccount($d, true, 'EUR', false, [], null)", dossier("Repairs"));
		String before = payments();
		assertRefused("says what this payment is for", () -> change(_anna, "p -> d -> scriniariusAssignPayment($p, $d.get(`scriniarius:Dossier#account`))", payment, dossier("Repairs")));
		assertRefused(null, () -> change(root(), "p -> $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).foreach(x -> $x.set(`scriniarius:Posting#quantity`, 4.0))", payment));
		assertEquals(before, payments());
		assertRefused("is a security", () -> change(_anna, "p -> d -> scriniariusAssignPayment($p, $d.get(`scriniarius:Dossier#account`))", payment("Garage Beispiel", -300), dossier(ETF)));
	}

	// Sales and income

	private static BinaryData sold() {
		return sale(ETF, "3", "150", "05.10.2031", "07.10.2031", "4.90", "25.10");
	}

	/** Fees and taxes are parts of the payment, on accounts the portfolio gets for it. */
	public void testSale() {
		portfolio();
		add(_anna, _area, first());
		add(_anna, _area, sold());
		add(_anna, _area, statement("01.10.", "31.10.", "100", line("07.10.", "Wertpapierverkauf", "World ETF", "420")));
		assertEquals("""
			2031-03-03 waiting: World ETF 300.00 (+3.00)
			2031-10-07 assigned: Current account 420.00, Gebühren 4.90, Steuern 25.10, World ETF -450.00 (-3.00)""", payments().replace("Fees", "Gebühren").replace("Taxes", "Steuern"));
		assertEquals("""
			2031-03-01 Purchase +3.00 @100.00 -300.00 EUR = 3.00
			2031-10-05 Sale -3.00 @150.00 420.00 EUR = 0.00""", sheet(ETF));
		assertEquals(Boolean.TRUE, eval(_anna, "d -> scriniariusIsSold($d)", dossier(ETF)));
		assertEquals(0, ((List<?>) eval(_anna, "d -> scriniariusHoldings($d, false)", dossier("Portfolio"))).size());
		assertEquals(1, ((List<?>) eval(_anna, "d -> scriniariusHoldings($d, true)", dossier("Portfolio"))).size());
	}

	/** The income is for its security, whose units stay. */
	public void testDividend() {
		portfolio();
		add(_anna, _area, statement("01.03.", "31.03.", "100", line("14.03.", "Zins/Dividende WP", "Example Works Dividende für 20 Aktien", "24")));
		add(_anna, _area, purchase(SHARE, "20", "50", "02.01.2031", "04.01.2031"));
		add(_anna, _area, dividend(SHARE, "20", "1.20", "14.03.2031"));
		assertContains("2031-03-14 assigned: Current account 24.00, ", payments());
		assertEquals("""
			2031-01-02 Purchase +20.00 @50.00 -1000.00 EUR = 20.00
			2031-03-14 Dividende 24.00 EUR = 20.00""", sheet(SHARE));
	}

	/** The taxes on a fund that pays out nothing are for the security, and find the debit of the bank account. */
	public void testAdvanceTax() {
		portfolio();
		change(_anna, "p -> n -> $p.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#number`, $n)", dossier("Portfolio"), ArtificialDepotLetters.DEPOT);
		add(_anna, _area, statement("01.01.", "31.01.", "100", line("03.01.", "Wertpapiere", "Vorabpauschale", "-58.44")));
		TLObject document = add(_anna, _area, BinaryDataFactory.createBinaryData(ArtificialDepotLetters.advanceTax("300,00", "- 58,44", IBAN), "application/pdf", "tax.pdf"));
		assertEquals("booked", state(document));
		assertContains("Current account -58.44", payments());
		assertContains("assigned", payments());
		assertEquals("advanceTax", eval(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:BankDocument#kind`).get(`tl.model:TLClassifier#name`)", document));

		for (boolean isAllowance : new boolean[] { true, false }) {
			TLObject nothing = add(_anna, _area, BinaryDataFactory.createBinaryData(ArtificialDepotLetters.advanceTaxOfNothing(isAllowance), "application/pdf", "none.pdf"));
			assertEquals("nothingToBook", state(nothing));
		}
		assertEquals(1, count("Payment"));
	}

	/** Another dossier for the income: what is booked moves there. */
	public void testOtherDossierForIncome() {
		portfolio();
		add(_anna, _area, dividend(SHARE, "20", "1.20", "14.03.2031"));
		change(_anna, "p -> d -> $p.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#income`, $d)", dossier("Portfolio"), dossier("Repairs"));
		assertEquals("2031-03-14 waiting: Repairs -24.00", payments());
		assertRefused("Choose another dossier", () -> change(_anna, "p -> d -> $p.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#income`, $d)", dossier("Portfolio"), dossier("Current account")));
	}

	// The same again

	/** Twice the same file, the document read again, another document with the same settlement. */
	public void testSameSettlementTwice() {
		portfolio();
		TLObject document = add(_anna, _area, first());
		TLObject statement = add(_anna, _area, debits());
		String before = payments();
		add(_anna, _area, first());
		book(_anna, document);
		book(_anna, statement);
		assertEquals(before, payments());
		// The first one goes: the second one still states it.
		change(_anna, "d -> $d.delete()", document);
		assertEquals(before, payments());
	}

	/** The settlement goes: the debit is open again. It comes back: they are one again. */
	public void testDeletedAndRestored() {
		portfolio();
		TLObject document = add(_anna, _area, first());
		add(_anna, _area, debits());
		String before = payments();
		change(_anna, "d -> $d.delete()", document);
		assertContains("2031-03-03 open: Current account -300.00", payments());
		assertEquals("", sheet(ETF));
		restore();
		assertEquals(before, payments());
	}

	/** The statement goes: the settlement waits again. */
	public void testStatementDeletedAndRestored() {
		portfolio();
		add(_anna, _area, first());
		TLObject statement = add(_anna, _area, debits());
		String before = payments();
		change(_anna, "d -> $d.delete()", statement);
		assertEquals("2031-03-03 waiting: World ETF 300.00 (+3.00)", payments());
		restore();
		assertEquals(before, payments());
	}

	private void restore() {
		change(_anna, "a -> scriniariusRestore(scriniariusDeletedDocuments($a, 10)[0])", _area);
	}

	/** In another area, the document waits for a portfolio there. */
	public void testMoved() {
		portfolio();
		TLObject document = add(_anna, _area, first());
		add(_anna, _area, debits());
		TLObject other = area("Work of Anna", _anna);
		change(_anna, "d -> a -> scriniariusMove($d, $a)", document, other);
		assertTrue(state(document), state(document).startsWith("noAccount"));
		assertContains("2031-03-03 open: Current account -300.00", payments());
		assertEquals("", sheet(ETF));
	}

	/** In another area, the documents belong to the portfolio of that area. */
	public void testMovedToAnotherPortfolio() {
		portfolio();
		TLObject settlement = add(_anna, _area, first());
		TLObject statement = add(_anna, _area, holdings("31.12.2031", position(ETF, "3", "145")));
		TLObject other = area("Work of Anna", _anna);
		change(_anna, "a -> n -> { d = new(`scriniarius:Dossier`); $d.set(`scriniarius:Dossier#area`, $a); $d.set(`scriniarius:Dossier#name`, 'Other portfolio'); scriniariusSetPortfolio($d, $n); }",
			other, NUMBER);
		change(_anna, "docs -> a -> $docs.map(d -> scriniariusMove($d, $a)).toList()", List.of(settlement, statement), other);
		assertEquals("booked", state(settlement));
		assertEquals("recorded", state(statement));
		assertEquals("[[World ETF, 3.0, 145.0]]", plain(eval(_anna, """
			scriniariusHoldings(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Other portfolio').singleElement(), true)
			  .map(h -> [$h['dossier'].get(`scriniarius:Dossier#name`), $h['quantity'], $h['price']]).toList()""").toString()));
		assertEquals("[[World ETF, 0.0, null]]", plain(eval(_anna, """
			d -> scriniariusHoldings($d, true).map(h -> [$h['dossier'].get(`scriniarius:Dossier#name`), $h['quantity'], $h['price']]).toList()""", dossier("Portfolio")).toString()));
	}

	/** What the dialog says that puts a document into a dossier, and what a new dossier for it is called. */
	public void testOffer() {
		TLObject document = add(_anna, _area, first());
		assertEquals("[ING portfolio, 1234567890]", english(_anna, "d -> { p = scriniariusPortfolioProposal($d); [$p['name'], $p['number']]; }", document).toString());
		String offer = "d -> t -> { o = scriniariusIbanOffer([$d], $t); [$o['number'], if($o['message'] == null, null, $o['message'].localize())]; }";
		assertEquals("[null, The dossier is no portfolio: what the document states is not booked.]", english(_anna, offer, document, dossier("Repairs")).toString());
		change(_anna, "d -> scriniariusSetPortfolio($d, null)", dossier("Repairs"));
		assertEquals("[1234567890, null]", english(_anna, offer, document, dossier("Repairs")).toString());
		change(_anna, "d -> scriniariusSetPortfolio($d, '99')", dossier("Repairs"));
		assertContains("The portfolio has the number 99, but the document is of 1234567890.", english(_anna, offer, document, dossier("Repairs")).toString());
	}

	// What is missing

	/** The settlement of 7 units is missing: they count from the statement on, until it comes. */
	public void testMissingSettlement() {
		portfolio();
		add(_anna, _area, first());
		add(_anna, _area, second());
		TLObject statement = add(_anna, _area, holdings("31.12.2031", position(ETF, "15", "145")));
		assertEquals("recorded", state(statement));
		assertEquals(PURCHASES.substring(0, PURCHASES.lastIndexOf('\n')) + "\n2031-12-31 Settlement missing +7.00 = 15.00", sheet(ETF));
		assertEquals(2, count("Payment"));
		assertEquals("15/145/2175/true", holding(ETF));

		add(_anna, _area, third());
		assertEquals(PURCHASES, sheet(ETF));
		assertEquals("15/145/2175/false", holding(ETF));
	}

	private static Object holding(Paper paper) {
		return eval(root(), "n -> { h = scriniariusHolding(all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#isin`) == $n).singleElement().container()); $h['quantity'] + '/' + $h['price'] + '/' + $h['value'] + '/' + $h['missing']; }",
			paper.isin());
	}

	/** The first document lists purchases older than all: nobody knows what they have cost. */
	public void testOpeningHolding() {
		portfolio();
		add(_anna, _area, holdings("31.12.2030", position(ETF, "8", "120"), position(SHARE, "20", "50")));
		assertEquals("2030-12-31 Opening holding +8.00 = 8.00", sheet(ETF));
		add(_anna, _area, third());
		assertContains("= 15.00", sheet(ETF));
		assertEquals(1, count("Payment"));
	}

	/** A valuation states the cost, and a security it does not list is not there any more. */
	public void testValuation() {
		portfolio();
		add(_anna, _area, purchase(SHARE, "20", "50", "02.01.2031", "04.01.2031"));
		add(_anna, _area, com.top_logic.basic.io.binary.BinaryDataFactory.createBinaryData(ArtificialDepotLetters.valuation("1.000,00", ArtificialDepotLetters.WITH_COST), "text/csv", "valuation.csv"));
		assertEquals("2031-12-31 Opening holding +10.00 = 10.00 cost 1500.00", sheet(ETF));
		assertContains("Settlement missing -20.00 = 0.00", sheet(SHARE));
		assertEquals("A missing settlement is to be seen.", Boolean.FALSE, eval(_anna, "d -> scriniariusIsSold($d)", dossier(SHARE)));
	}

	/** The detail view says nothing about other securities. */
	public void testHoldingView() {
		portfolio();
		add(_anna, _area, purchase(SHARE, "20", "50", "02.01.2031", "04.01.2031"));
		add(_anna, _area, letter(ArtificialHoldings.SINGLE.toPdf(), "holding"));
		assertEquals("2031-02-03 Opening holding +25.00 = 25.00 cost 2004.90", sheet(ETF));
		assertEquals("2031-01-02 Purchase +20.00 @50.00 -1000.00 EUR = 20.00", sheet(SHARE));
	}

	// Without a trade

	private static BinaryData split(String day) {
		return letter(ArtificialDepotLetters.movement("Aktiensplit", "gutgeschrieben", "2", ETF.isin(), "3 Stück", day, "Split im Verhältnis 1:2"), "split");
	}

	/** Twice the units, nothing is paid. */
	public void testSplit() {
		portfolio();
		add(_anna, _area, first());
		TLObject document = add(_anna, _area, split("05.05.2031"));
		assertEquals("booked", state(document));
		assertEquals("""
			2031-03-01 Purchase +3.00 @100.00 -300.00 EUR = 3.00
			2031-05-05 Split +3.00 = 6.00""", sheet(ETF));
		assertContains("2031-05-05 assigned: World ETF 0.00 (+3.00)", payments());
		// The last price is that of the purchase, and each unit is worth half of it now.
		assertEquals(Double.valueOf(50), eval(_anna, "d -> scriniariusHolding($d)['price']", dossier(ETF)));
		assertEquals(Double.valueOf(300), eval(_anna, "d -> scriniariusHolding($d)['value']", dossier(ETF)));
	}

	/** The two notices of an exchange are one, whichever comes first, and each can go. */
	public void testExchange() {
		portfolio();
		add(_anna, _area, purchase(ETF, "20", "10", "02.01.2031", "04.01.2031"));
		TLObject in = add(_anna, _area, letter(ArtificialDepotLetters.exchangeIn("8", "10 Stück", "07.03.2031"), "in"));
		add(_anna, _area, letter(ArtificialDepotLetters.exchangeOut("7", "20 Stück", "05.03.2031"), "out"));
		assertEquals(2, count("Payment"));
		assertContains("2031-03-05 Exchange into ", sheet(ETF));
		assertContains("2031-03-07 Exchange of World ETF +10.00 = 10.00", sheet(SHARE));
		assertEquals(Boolean.TRUE, eval(_anna, "d -> scriniariusIsSold($d)", dossier(ETF)));
		change(_anna, "d -> $d.delete()", in);
		assertContains("2031-03-05 Transfer out -20.00 = 0.00", sheet(ETF));
		assertEquals("", sheet(SHARE));
		restore();
		assertContains("2031-03-07 Exchange of World ETF +10.00 = 10.00", sheet(SHARE));
	}

	// By hand

	private TLObject security() {
		portfolio();
		return (TLObject) change(_anna, "p -> i -> scriniariusAddSecurity($p, 'World ETF', $i, 'TEST01')", dossier("Portfolio"), ETF.isin().toLowerCase(Locale.ROOT));
	}

	/** A purchase entered by hand; the settlement and the statement that come later are the same. */
	public void testTradeByHand() {
		TLObject security = security();
		change(_anna, "s -> a -> scriniariusAddTrade($s, 'purchase', 3, date(2031, 2, 1), 300, null, null, $a, null)", security, _current);
		assertEquals("2031-03-01 assigned: Current account -300.00, World ETF 300.00 (+3.00)", payments());
		add(_anna, _area, first());
		assertEquals("2031-03-01 assigned: Current account -300.00, World ETF 300.00 (+3.00)", payments());
		add(_anna, _area, debits());
		assertEquals("2031-03-01 Purchase +3.00 @100.00 -300.00 EUR = 3.00", sheet(ETF));
		assertEquals(4, count("Payment"));
	}

	/** A sale with costs for an open payment of the statement. */
	public void testSaleByHandForPayment() {
		TLObject security = security();
		add(_anna, _area, statement("01.10.", "31.10.", "100", line("07.10.", "Broker", "Sale", "420")));
		change(_anna, "s -> p -> scriniariusAddTrade($s, 'sale', 3, date(2031, 9, 5), null, 4.90, 25.10, null, $p)", security, payment("Broker", 420));
		assertContains("Current account 420.00", payments());
		assertContains("World ETF -450.00 (-3.00)", payments());
		assertContains("2031-10-05 Sale -3.00 @150.00 420.00 EUR = 0.00", sheet(ETF));
		assertRefused("Enter the number of units", () -> change(_anna, "s -> a -> scriniariusAddTrade($s, 'sale', 0, today(), 1, null, null, $a, null)", security, _current));
		assertRefused("Choose the account", () -> change(_anna, "s -> scriniariusAddTrade($s, 'sale', 1, today(), 1, null, null, null, null)", security));
		assertRefused(null, () -> change(_ben, "s -> a -> scriniariusAddTrade($s, 'sale', 1, today(), 1, null, null, $a, null)", security, _current));
	}

	public void testSplitByHand() {
		TLObject security = security();
		change(_anna, "s -> a -> scriniariusAddTrade($s, 'purchase', 3, date(2031, 2, 1), 300, null, null, $a, null)", security, _current);
		change(_anna, "s -> scriniariusAddTrade($s, 'split', 3, date(2031, 4, 5), null, null, null, null, null)", security);
		assertContains("2031-05-05 Split +3.00 = 6.00", sheet(ETF));
		// The notice of the bank comes later.
		add(_anna, _area, split("05.05.2031"));
		assertContains("2031-05-05 Split +3.00 = 6.00", sheet(ETF));
		assertEquals(2, count("Payment"));
	}

	// Rules of the area

	public void testRules() {
		TLObject security = security();
		assertRefused("no valid ISIN", () -> change(_anna, "p -> scriniariusAddSecurity($p, 'Other', 'XX000TEST011', null)", dossier("Portfolio")));
		assertRefused("already has the number", () -> change(_anna, "p -> i -> scriniariusAddSecurity($p, 'Other', $i, null)", dossier("Portfolio"), ETF.isin()));
		assertRefused("has to be below a portfolio", () -> change(_anna, "s -> $s.set(`scriniarius:Dossier#parent`, null)", security));
		assertRefused("stays a portfolio", () -> change(_anna, "p -> $p.set(`scriniarius:Dossier#portfolio`, null)", dossier("Portfolio")));
		assertRefused("already has the number", () -> change(_anna, "d -> n -> scriniariusSetPortfolio($d, $n)", dossier("Repairs"), NUMBER));
		assertRefused(null, () -> change(_ben, "d -> scriniariusSetPortfolio($d, '1')", dossier("Repairs")));
		assertNull(eval(_ben, "d -> scriniariusHolding($d)", security));
	}

	/** A dossier form checks the number of a portfolio that is not stored yet. */
	public void testNumberOfNewPortfolio() {
		portfolio();
		String create = """
			area -> n -> {
			  portfolio = new(`scriniarius:Portfolio`, transient: true)..set(`scriniarius:Portfolio#number`, $n);
			  new(`scriniarius:Dossier`, transient: true)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#portfolio`, $portfolio);
			  $portfolio;
			}""";
		TLStructuredTypePart number = (TLStructuredTypePart) TLModelUtil.findPart("scriniarius:Portfolio#number");
		String taken = String.valueOf(new PortfolioCheck().check((TLObject) eval(_anna, create, _area, NUMBER), number));
		assertTrue(taken, taken.contains("ERROR_PORTFOLIO_TAKEN"));
		assertNull(new PortfolioCheck().check((TLObject) eval(_anna, create, _area, "77"), number));
	}

	/** Without its account, the settlement is not booked, and the debit is open again. */
	public void testSecurityDeleted() {
		portfolio();
		TLObject document = add(_anna, _area, first());
		add(_anna, _area, debits());
		change(_anna, "d -> $d.get(`scriniarius:Dossier#account`).delete()", dossier(ETF));
		assertTrue(state(document), state(document).startsWith("failed: The account of its security"));
		assertContains("2031-03-03 open: Current account -300.00", payments());
		change(_anna, "d -> scriniariusImportBankDocument($d)", document);
		assertEquals("booked", state(document));
	}

	/** Everything goes with the area. */
	public void testAreaDeleted() {
		portfolio();
		add(_anna, _area, first());
		add(_anna, _area, debits());
		add(_anna, _area, holdings("31.12.2031", position(ETF, "15", "145")));
		change(root(), "area -> { $area.get(`scriniarius:Area#documents`).delete(); $area.get(`scriniarius:Area#dossiers`).delete(); $area.delete(); }", _area);
		assertEquals(0, count("Payment"));
		assertEquals(0, count("StatedPosition"));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestPortfolios.class);
	}

}
