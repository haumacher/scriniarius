/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.PortfolioSamples.*;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.ArtificialDepotLetters;

/**
 * Tests what portfolios and securities have gained, from the documents of the bank to the functions the page, the assistant and other programs call. The
 * arithmetic itself is tested by {@link de.haumacher.scriniarius.account.TestYearlyGains}.
 */
public class TestPortfolioGains extends BasicTestCase {

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("gains-test-anna");
		_ben = account("gains-test-ben");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Current account"));
		change(root(), "d -> iban -> scriniariusSetAccount($d, true, 'EUR', true, [], $iban)", dossier("Current account"), IBAN);
		change(_anna, "a -> n -> { d = new(`scriniarius:Dossier`); $d.set(`scriniarius:Dossier#area`, $a); $d.set(`scriniarius:Dossier#name`, 'Portfolio'); scriniariusSetPortfolio($d, $n); }",
			_area, NUMBER);
	}

	private static TLObject dossier(String name) {
		return (TLObject) eval(root(), "n -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $n).singleElement()", name);
	}

	private static TLObject dossier(Paper paper) {
		return ((TLObject) eval(root(), "n -> all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#isin`) == $n).singleElement()", paper.isin())).tContainer();
	}

	private static TLObject portfolio() {
		return dossier("Portfolio");
	}

	private TLObject add(BinaryData data) {
		return BankSamples.add(_anna, _area, data);
	}

	/** The purchases of 3, 5 and 7 units, and what the statements of the years say. */
	private void purchases() {
		add(purchase(ETF, "3", "100", "01.03.2031", "03.03.2031"));
		add(purchase(ETF, "5", "110", "01.09.2031", "03.09.2031"));
		add(purchase(ETF, "7", "140", "02.05.2033", "04.05.2033"));
	}

	private void statements() {
		add(holdings("31.12.2031", position(ETF, "8", "120")));
		add(holdings("31.12.2032", position(ETF, "8", "135")));
		add(holdings("31.12.2033", position(ETF, "15", "150")));
	}

	private static String cells(Object row) {
		return ((List<?>) row).stream().map(cell -> cell == null ? "?" : cell instanceof Number number ? String.format(Locale.ROOT, "%.2f", Double.valueOf(number.doubleValue())) : cell.toString())
			.collect(Collectors.joining(" "));
	}

	private static String rows(Object rows) {
		return ((List<?>) rows).stream().map(TestPortfolioGains::cells).collect(Collectors.joining("\n"));
	}

	private static final String YEAR = "y -> [toString($y['year']), $y['start'], $y['paidIn'], $y['takenOut'], $y['income'], $y['end'], '=', $y['gain'], if($y['rate'] == null, '-', $y['rate'] * 100), if($y['note'] == null, '', $y['note'])]";

	private String years(TLObject dossier) {
		return rows(english(_anna, "d -> scriniariusYearlyGains($d).map(" + YEAR + ")", dossier)).replaceAll(" (?=\n|$)", "");
	}

	private String gains(TLObject dossier) {
		return ((List<?>) eval(_anna, "d -> scriniariusYearlyGains($d).map(y -> [toString($y['year']), $y['gain']])", dossier)).stream().map(TestPortfolioGains::cells).collect(Collectors.joining(", "));
	}

	private String lots(TLObject dossier) {
		return rows(english(_anna, "d -> scriniariusSecurityLots($d).map(l -> [dateFormat('yyyy-MM-dd').format($l['date']), $l['what'], $l['bought'], $l['quantity'], $l['unitCost'], $l['cost'], $l['value'], $l['difference']])", dossier));
	}

	private String sales(TLObject dossier) {
		return rows(english(_anna, "d -> scriniariusSecuritySales($d).map(l -> [dateFormat('yyyy-MM-dd').format($l['date']), $l['quantity'], $l['proceeds'], $l['cost'], $l['gain'], 'fees', $l['fees']])", dossier));
	}

	private static final String PLAN = """
		2031 0.00 850.00 0.00 0.00 960.00 = 110.00 25.40
		2032 960.00 0.00 0.00 0.00 1080.00 = 120.00 12.50
		2033 1080.00 980.00 0.00 0.00 2250.00 = 190.00 10.97""";

	/** The statements of three years, for the security, for the portfolio and all together. */
	public void testYears() {
		purchases();
		statements();
		// 980 for 243 of 365 days: 1080 + 652.44 = 1732.44, and 190 / 1732.44 = 10.97 %.
		assertEquals(PLAN, years(dossier(ETF)));
		assertEquals(years(dossier(ETF)), years(portfolio()));
		assertEquals("2031 0.00 1830.00 0.00 0.00 2250.00 = 420.00", cells(english(_anna, "d -> { y = scriniariusTotalGain($d); [toString($y['year']), $y['start'], $y['paidIn'], $y['takenOut'], $y['income'], $y['end'], '=', $y['gain']]; }", portfolio())));
		assertEquals("""
			2031-03-01 Purchase 3.00 3.00 100.00 300.00 450.00 150.00
			2031-09-01 Purchase 5.00 5.00 110.00 550.00 750.00 200.00
			2033-05-02 Purchase 7.00 7.00 140.00 980.00 1050.00 70.00""", lots(dossier(ETF)));
		assertEquals("", sales(dossier(ETF)));
	}

	/** Without the statement of a year, it and the next one are empty and say why, in both languages. They are back when it is added. */
	public void testMissingStatement() {
		purchases();
		statements();
		TLObject statement = (TLObject) eval(root(), "all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`).stringContains('31.12.2032')).singleElement()");
		String before = years(portfolio());
		change(_anna, "d -> $d.delete()", statement);
		assertEquals("2031 110.00, 2032 ?, 2033 ?", gains(portfolio()));
		assertContains("No price for the end of 2032: World ETF", years(portfolio()));
		assertContains("Kein Kurs für das Ende von 2032: World ETF", String.valueOf(german(_anna, "d -> scriniariusYearlyGains($d)[1]['note']", portfolio())));
		assertEquals("Kein Kurs für das Ende von 2032", german(_anna, "d -> scriniariusYearlyGains($d)[1]['note']", dossier(ETF)));
		change(_anna, "d -> $d.delete()", eval(root(), "all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`).stringContains('31.12.2031')).singleElement()"));
		assertEquals("Said once for all years.", "No price for the end of 2031, 2032: World ETF", plain((String) english(_anna, "d -> scriniariusTotalGain($d)['missing']", portfolio())));
		add(holdings("31.12.2031", position(ETF, "8", "120")));
		add(holdings("31.12.2032", position(ETF, "8", "135")));
		assertEquals(before, years(portfolio()));
		assertNull(eval(_anna, "d -> scriniariusTotalGain($d)['missing']", portfolio()));
	}

	private static String plain(String text) {
		return text.replaceAll(" (Reg\\.Shares \\(Test\\)|Inhaber-Anteile)", "");
	}

	/** Bought two days before the end of the year and not yet in its statement: the units count in the year with its price. */
	public void testPurchaseAtTheEndOfTheYear() {
		add(purchase(ETF, "3", "100", "01.03.2031", "03.03.2031"));
		add(purchase(ETF, "5", "110", "30.12.2031", "02.01.2032"));
		add(holdings("31.12.2031", position(ETF, "3", "120")));
		add(holdings("31.12.2032", position(ETF, "8", "130")));
		assertEquals("2031 110.00, 2032 80.00", gains(portfolio()));
	}

	/** Six are sold: those bought first, and nine are left. */
	public void testSale() {
		purchases();
		statements();
		add(sale(ETF, "6", "150", "02.03.2034", "06.03.2034", "0", "0"));
		assertEquals("2034-03-02 6.00 900.00 630.00 270.00 fees 0.00", sales(dossier(ETF)));
		assertEquals("""
			2031-09-01 Purchase 5.00 2.00 110.00 220.00 300.00 80.00
			2033-05-02 Purchase 7.00 7.00 140.00 980.00 1050.00 70.00""", lots(dossier(ETF)));
		assertEquals("2031 110.00, 2032 120.00, 2033 190.00, 2034 0.00", gains(portfolio()));
	}

	/** The fees make the purchase dearer and the sale worse, each once. The taxes are on their account and no part of the gain. */
	public void testFeesAndTaxes() {
		add(purchase(SHARE, "10", "50", "03.03.2031", "05.03.2031", "10"));
		add(sale(SHARE, "10", "60", "02.06.2031", "04.06.2031", "4.90", "25.10"));
		assertEquals("2031-06-02 10.00 595.10 510.00 85.10 fees 4.90", sales(dossier(SHARE)));
		assertContains("2031 0.00 510.00 595.10 0.00 0.00 = 85.10", years(portfolio()));
		assertEquals(Double.valueOf(25.10), eval(root(), "p -> scriniariusAccountBalance($p.get(`scriniarius:Dossier#portfolio`).get(`scriniarius:Portfolio#taxes`).get(`scriniarius:Dossier#account`))", portfolio()));
	}

	/** The dividend counts before taxes, also when all is sold, and a sold security counts for its portfolio. */
	public void testDividendAndSold() {
		add(purchase(SHARE, "20", "50", "02.01.2031", "04.01.2031"));
		add(dividend(SHARE, "20", "1.20", "14.03.2031"));
		add(holdings("31.12.2031", position(SHARE, "20", "55")));
		assertContains("2031 0.00 1000.00 0.00 24.00 1100.00 = 124.00", years(dossier(SHARE)));
		add(sale(SHARE, "20", "60", "01.07.2032", "03.07.2032", "0", "0"));
		assertEquals(Boolean.TRUE, eval(_anna, "d -> scriniariusIsSold($d)", dossier(SHARE)));
		add(dividend(SHARE, "20", "1.00", "20.07.2032"));
		assertContains("2032 1100.00 0.00 1200.00 20.00 0.00 = 120.00", years(portfolio()));
		assertEquals("", lots(dossier(SHARE)));
	}

	/** Twice the units for the same money. */
	public void testSplit() {
		add(purchase(ETF, "3", "100", "01.03.2031", "03.03.2031"));
		add(holdings("31.12.2031", position(ETF, "3", "120")));
		add(letter(ArtificialDepotLetters.movement("Aktiensplit", "gutgeschrieben", "2", ETF.isin(), "3 Stück", "05.05.2032", "Split im Verhältnis 1:2"), "split"));
		add(holdings("31.12.2032", position(ETF, "6", "60")));
		assertEquals("2031 60.00, 2032 0.00", gains(portfolio()));
		assertEquals("2031-03-01 Purchase 6.00 6.00 50.00 300.00 360.00 60.00", lots(dossier(ETF)));
	}

	/** An exchange is no gain for the portfolio, and the new security has the purchases of the old one. */
	public void testExchange() {
		add(purchase(ETF, "20", "10", "02.01.2031", "04.01.2031"));
		add(letter(ArtificialDepotLetters.exchangeIn("8", "10 Stück", "07.03.2031"), "in"));
		add(letter(ArtificialDepotLetters.exchangeOut("7", "20 Stück", "05.03.2031"), "out"));
		add(holdings("31.12.2031", position(SHARE, "10", "25")));
		assertEquals("2031 50.00", gains(portfolio()));
		assertEquals("2031 ?", gains(dossier(SHARE)));
		assertEquals("", lots(dossier(ETF)));
		assertContains("10.00 10.00 20.00 200.00 250.00 50.00", lots(dossier(SHARE)));
	}

	/** Seven units of which nobody knows when they were bought: no gain for the years they may be from. */
	public void testMissingSettlement() {
		add(purchase(ETF, "8", "100", "01.03.2031", "03.03.2031"));
		statements();
		assertEquals("2031 160.00, 2032 120.00, 2033 ?", gains(portfolio()));
		assertContains("Settlement missing: World ETF", years(portfolio()));
		assertContains("Settlement missing 7.00 7.00 ? ? 1050.00 ?", lots(dossier(ETF)));
	}

	/** Nobody else learns anything, and a dossier that is no portfolio has nothing. */
	public void testRights() {
		purchases();
		statements();
		for (TLObject dossier : List.of(portfolio(), dossier(ETF))) {
			assertEquals(List.of(), eval(_ben, "d -> scriniariusYearlyGains($d)", dossier));
			assertNull(eval(_ben, "d -> scriniariusTotalGain($d)", dossier));
			assertEquals(List.of(), eval(_ben, "d -> scriniariusSecurityLots($d)", dossier));
			assertEquals(List.of(), eval(_ben, "d -> scriniariusSecuritySales($d)", dossier));
		}
		assertEquals(List.of(), eval(_anna, "d -> scriniariusYearlyGains($d)", dossier("Current account")));
		assertEquals(List.of(), eval(_anna, "d -> scriniariusSecurityLots($d)", dossier("Current account")));
	}

	// Money that moved before the first statement

	private Object moneyMissing(TLObject dossier) {
		return eval(_anna, "d -> scriniariusSecurityLines($d).map(l -> $l['moneyMissing'])", dossier);
	}

	private Object isBefore() {
		return eval(_anna, "scriniariusIsMoneyBeforeStatements(all(`scriniarius:Payment`).filter(p -> !$p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).isEmpty()).singleElement())");
	}

	/** No statement there is can bring the money of a purchase that is older than all of them. Once an older one is added, it does. */
	public void testMoneyBeforeStatements() {
		add(purchase(ETF, "3", "100", "01.03.2031", "03.03.2031"));
		assertEquals("Without any statement, the first one may bring it.", List.of(Boolean.TRUE), moneyMissing(dossier(ETF)));
		assertEquals(Boolean.FALSE, isBefore());

		add(statement("01.06.", "30.06.", "5000", line("20.06.", "Garage Beispiel", "Repair", "-300")));
		assertEquals(List.of(Boolean.FALSE), moneyMissing(dossier(ETF)));
		assertEquals(Boolean.TRUE, isBefore());
		assertEquals("Only what is shown is different.", "waiting", eval(root(), "all(`scriniarius:Payment`).filter(p -> !$p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).isEmpty()).singleElement().get(`scriniarius:Payment#state`).get(`tl.model:TLClassifier#name`)"));

		add(statement("01.03.", "31.03.", "5300", line("03.03.", "Wertpapierkauf", "World ETF", "-300")));
		assertEquals("It has found its money.", "assigned", eval(root(), "all(`scriniarius:Payment`).filter(p -> !$p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).isEmpty()).singleElement().get(`scriniarius:Payment#state`).get(`tl.model:TLClassifier#name`)"));
		assertEquals(Boolean.FALSE, isBefore());
		assertEquals(List.of(Boolean.FALSE), moneyMissing(dossier(ETF)));
	}

	/** The accounts for the income and the costs do not call a payment open that waits for its money. */
	public void testWaitingIsNotOpen() {
		add(dividend(SHARE, "20", "1.20", "14.03.2031"));
		assertEquals(List.of(Boolean.FALSE), eval(_anna, "p -> scriniariusPaymentLines($p.get(`scriniarius:Dossier#portfolio`).get(`scriniarius:Portfolio#income`), today()).map(l -> $l['open'])", portfolio()));
	}

	/** A gap between the statements, or the days after the last one: a statement is still to come. */
	public void testMoneyAfterFirstStatement() {
		add(statement("01.02.", "28.02.", "5000", line("20.02.", "Garage Beispiel", "Repair", "-30")));
		add(purchase(ETF, "3", "100", "01.03.2031", "03.03.2031"));
		assertEquals(List.of(Boolean.TRUE), moneyMissing(dossier(ETF)));
		assertEquals(Boolean.FALSE, isBefore());
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestPortfolioGains.class);
	}

}
