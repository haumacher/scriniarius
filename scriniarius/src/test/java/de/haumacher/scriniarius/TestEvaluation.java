/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.PortfolioSamples.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * Tests what dossiers have cost in each year, from the bookings to the functions the page, the assistant and other programs call. What counts and what does not is tested by
 * {@link de.haumacher.scriniarius.account.TestDossierYears}.
 */
public class TestEvaluation extends BasicTestCase {

	private static final String LENDER = "Musterbank Darlehen";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("evaluation-test-anna");
		_ben = account("evaluation-test-ben");
		clearArchive();
		_area = area("Home of Anna", _anna);
	}

	// Helpers

	private static TLObject dossier(String path) {
		TLObject result = null;
		for (String name : path.split(" / ")) {
			result = (TLObject) eval(root(), "n -> p -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $n && $d.get(`scriniarius:Dossier#parent`) == $p).singleElement()", name, result);
		}
		return result;
	}

	/** A household: accounts for what is spent, and one of the bank the payments come from. */
	private void house() {
		dossiers(_area, List.of("Giro", "House / Repairs / Roof", "House / Power", "House / Plans", "Food", "House / Garden"));
		accounts("House / Repairs", "House / Repairs / Roof", "House / Power", "Food");
		change(_anna, "d -> scriniariusAddAccount($d, 'EUR', true, [])", dossier("Giro"));
	}

	private void accounts(String... paths) {
		for (String path : paths) {
			change(_anna, "d -> scriniariusAddAccount($d, 'EUR', false, [])", dossier(path));
		}
	}

	private void bank() {
		dossiers(_area, List.of("Bank"));
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", dossier("Bank"), IBAN);
	}

	private TLObject pay(String from, String to, double amount, String day, String payee) {
		return (TLObject) change(_anna, "f -> t -> a -> d -> p -> scriniariusAddPayment(from: $f.get(`scriniarius:Dossier#account`), to: if($t == null, null, $t.get(`scriniarius:Dossier#account`)), amount: $a, date: dateFormat('yyyy-MM-dd').parse($d), payee: $p)",
			dossier(from), to == null ? null : dossier(to), Double.valueOf(amount), day, payee);
	}

	private void link(TLObject payment, String... paths) {
		change(_anna, "p -> d -> $p.set(`scriniarius:Payment#dossiers`, $d)", payment, List.of(paths).stream().map(TestEvaluation::dossier).toList());
	}

	private void invoice(TLObject payment, String path) {
		change(root(), "p -> d -> a -> { i = new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $a)..set(`scriniarius:Document#name`, 'Invoice')..set(`scriniarius:Document#dossiers`, [$d]); $p.set(`scriniarius:Payment#invoice`, $i); }",
			payment, dossier(path), _area);
	}

	private static String number(Object amount) {
		return amount == null ? "-" : String.format(Locale.ROOT, "%.2f", Double.valueOf(((Number) amount).doubleValue()));
	}

	/** The lines of the page, each with its numbers. */
	private static String rows(Object evaluation) {
		return ((List<?>) map(evaluation).get("rows")).stream().map(row -> map(row).get("part") + (Boolean.TRUE.equals(map(row).get("total")) ? "*" : "") + " " + map(row).get("title") + ": "
			+ ((List<?>) map(row).get("cells")).stream().map(cell -> number(map(cell).get("amount"))).collect(Collectors.joining(" "))
			+ (map(row).get("note") == null ? "" : " (" + map(row).get("note") + ")")).collect(Collectors.joining("\n"));
	}

	private String rows(String path) {
		String result = rows(english(_anna, "d -> scriniariusEvaluation($d)", dossier(path)));
		assertNumbers(dossier(path));
		return result;
	}

	private String years(String path) {
		return ((List<?>) english(_anna, "d -> scriniariusEvaluation($d)['years'].map(y -> toString($y['year']) + if($y['until'] == null, '', ' until ' + dateFormat('yyyy-MM-dd').format($y['until'])))", dossier(path)))
			.stream().map(String::valueOf).collect(Collectors.joining(", "));
	}

	/** Behind each number are payments that add up to it. */
	private void assertNumbers(TLObject dossier) {
		for (Object row : (List<?>) map(eval(_anna, "d -> scriniariusEvaluation($d)", dossier)).get("rows")) {
			if (map(row).get("part").equals("balance")) {
				continue;
			}
			for (Object cell : (List<?>) map(row).get("cells")) {
				List<?> payments = payments(dossier, map(row), map(cell));
				double sum = payments.stream().mapToDouble(line -> ((Number) map(line).get("amount")).doubleValue()).sum();
				Object amount = map(cell).get("amount");
				assertEquals(map(row).get("title") + " " + map(cell).get("year"), amount == null ? 0 : ((Number) amount).doubleValue(), sum, 0.001);
				assertEquals(amount == null, payments.isEmpty());
			}
		}
	}

	private List<?> payments(TLObject dossier, Map<?, ?> row, Map<?, ?> cell) {
		return (List<?>) eval(_anna, "d -> part -> row -> year -> currency -> scriniariusEvaluationPayments($d, $part, $row, $year, $currency)", dossier, row.get("part"), row.get("dossier"), cell.get("year"),
			row.get("currency"));
	}

	private String payments(String path, String part, String row, Integer year) {
		return ((List<?>) english(_anna, """
			d -> part -> row -> year -> scriniariusEvaluationPayments($d, $part, $row, $year).map(l -> [dateFormat("yyyy-MM-dd").format($l["date"]),
			  if($l["payment"] == null, $l["text"], $l["payment"].get(`scriniarius:Payment#payee`)), $l["amount"], $l["dossier"].get(`scriniarius:Dossier#name`)])""", dossier(path), part, row == null ? null : dossier(row), year))
			.stream().map(line -> String.format(Locale.ROOT, "%s %s %.2f in %s", ((List<?>) line).toArray())).collect(Collectors.joining("\n"));
	}

	private boolean hasEvaluation(String path) {
		return Boolean.TRUE.equals(eval(_anna, "d -> scriniariusEvaluation($d)['below']", dossier(path)));
	}

	private boolean hasPayments(String path) {
		return Boolean.TRUE.equals(eval(_anna, "d -> scriniariusHasPayments($d)", dossier(path)));
	}

	// Tests

	/** A row for each dossier below with all it contains, a column for each year, and the sum. */
	public void testYears() {
		house();
		pay("Giro", "House / Power", 95, "2024-11-04", "Power");
		pay("Giro", "House / Power", 100, "2025-03-04", "Power");
		pay("Giro", "House / Repairs", 50, "2024-05-02", "Store");
		pay("Giro", "House / Repairs / Roof", 476, "2024-07-01", "Roofer");
		pay("Giro", "House / Repairs / Roof", -76, "2025-07-01", "Roofer");
		pay("Giro", "Food", 33, "2025-01-02", "Market");
		assertEquals("""
			expenses Power: 100.00 95.00
			expenses Repairs: -76.00 526.00
			expenses* Expenses: 24.00 621.00""", rows("House"));
		assertEquals("2025, 2024", years("House"));
		// It has payments of its own and others below.
		assertEquals("""
			expenses Directly in "Repairs": - 50.00
			expenses Roof: -76.00 476.00
			expenses* Expenses: -76.00 526.00""", rows("House / Repairs"));
		assertTrue(rows(german(_anna, "d -> scriniariusEvaluation($d)", dossier("House / Repairs"))).startsWith("expenses Direkt in „Repairs“: - 50.00\n"));
		assertEquals("A year that is asked for is told of, even if nothing is known.", "expenses Power: -\nexpenses Repairs: -\nexpenses* Expenses: -",
			rows(english(_anna, "d -> scriniariusEvaluation($d, 2019)", dossier("House"))));
		assertEquals(Double.valueOf(24), eval(_anna, "d -> scriniariusEvaluation($d, 2025)['years'][0]['expenses']", dossier("House")));
		assertTrue(hasEvaluation("House"));
		assertTrue(hasEvaluation("House / Repairs"));
		assertFalse(hasEvaluation("House / Power"));
	}

	/** From a number to the payments. */
	public void testPayments() {
		house();
		pay("Giro", "House / Repairs", 50, "2024-05-02", "Store");
		pay("Giro", "House / Repairs / Roof", 476, "2024-07-01", "Roofer");
		pay("Giro", "House / Power", 95, "2024-11-04", "Power");
		assertEquals("2024-07-01 Roofer 476.00 in Roof\n2024-05-02 Store 50.00 in Repairs", payments("House", "expenses", "House / Repairs", Integer.valueOf(2024)));
		assertEquals("2024-11-04 Power 95.00 in Power\n2024-07-01 Roofer 476.00 in Roof\n2024-05-02 Store 50.00 in Repairs", payments("House", "expenses", null, null));
		assertEquals("", payments("House", "income", null, null));
	}

	/** A split payment counts with the parts booked here, a transfer between two dossiers moves an amount, and a dossier that moves takes its payments along. */
	public void testSplitTransferAndMove() {
		house();
		TLObject split = pay("Giro", "House / Repairs", 100, "2025-03-01", "Store");
		change(_anna, "p -> r -> f -> scriniariusSplitPayment($p, [{'account': $r.get(`scriniarius:Dossier#account`), 'amount': 60}, {'account': $f.get(`scriniarius:Dossier#account`), 'amount': 40}])",
			split, dossier("House / Repairs"), dossier("Food"));
		link(split, "House / Garden");
		pay("House / Repairs", "House / Power", 20, "2025-04-01", "Mistake");
		pay("House / Repairs / Roof", "Food", 5, "2025-04-02", "Mistake");
		String rows = rows("House");
		assertTrue(rows, rows.contains("expenses Power: 20.00") && rows.contains("expenses Repairs: 40.00") && rows.contains("income Repairs: 5.00"));
		assertEquals(Double.valueOf(55), eval(_anna, "d -> scriniariusEvaluation($d, 2025)['years'][0]['difference'] * -1", dossier("House")));
		assertEquals(Double.valueOf(20), eval(_anna, "d -> scriniariusEvaluation($d, 2025)['years'][0]['expenses']", dossier("House / Power")));
		assertEquals("The whole payment belongs to the garden, wherever it is booked.", "[[2025, 100.0]]", paymentYears("House / Garden"));

		change(_anna, "d -> f -> $d.set(`scriniarius:Dossier#parent`, $f)", dossier("House / Power"), dossier("Food"));
		assertFalse(rows("House"), rows("House").contains("Power"));
		assertTrue(rows("Food"), rows("Food").contains("expenses Power: 20.00") && rows("Food").contains("expenses Directly in \"Food\": 45.00"));
		change(_anna, "p -> $p.delete()", split);
		assertTrue(rows("Food"), rows("Food").contains("expenses Power: 20.00") && rows("Food").contains("expenses Directly in \"Food\": 5.00"));
	}

	/** Income has its own part, and what is lent, owed or on an account is a balance and never an expense. */
	public void testIncomeAndBalance() {
		house();
		dossiers(_area, List.of("House / Rent", "House / Lent"));
		accounts("House / Rent");
		change(_anna, "d -> scriniariusAddAccount($d, 'EUR', true, [])", dossier("House / Lent"));
		pay("Giro", "House / Power", 95, "2025-11-04", "Power");
		pay("Giro", "House / Rent", -600, "2025-11-05", "Tenant");
		link(pay("Giro", "House / Lent", 250, "2025-05-05", "Friend"), "House / Garden");
		String rows = rows(english(_anna, "d -> scriniariusEvaluation($d, 2025)", dossier("House")));
		assertEquals("""
			expenses Power: 95.00
			expenses* Expenses: 95.00
			income Rent: 600.00
			income* Income: 600.00
			difference* Income minus expenses: 505.00
			balance Lent: 250.00""", rows);
		assertNumbers(dossier("House"));
		assertEquals("2025-11-05 Tenant 600.00 in Rent\n2025-11-04 Power -95.00 in Power", payments("House", "difference", null, Integer.valueOf(2025)));
	}

	/** Linked itself, by its invoice, in two rows, and booked in another: it counts once. */
	public void testLinked() {
		house();
		TLObject both = pay("Giro", "Food", 40, "2025-04-01", "Nursery");
		link(both, "House / Garden", "House / Plans");
		invoice(both, "House / Power");
		invoice(pay("Giro", null, 700, "2025-04-02", "Architect"), "House / Plans");
		TLObject booked = pay("Giro", "House / Repairs", 60, "2025-04-03", "Store");
		link(booked, "House / Garden");
		assertEquals("""
			expenses Garden: 40.00
			expenses Plans: 700.00
			expenses Repairs: 60.00
			expenses* Expenses: 800.00""", rows("House"));
		assertEquals("It is in both dossiers.", "[[2025, 100.0]]", paymentYears("House / Garden"));
	}

	private String paymentYears(String path) {
		return String.valueOf(eval(_anna, "d -> scriniariusPaymentYears($d).map(y -> [toString($y['year']), $y['amount']])", dossier(path)));
	}

	/** A dossier without an account shows the payments that belong to it, also by their invoice, and the sum of each year. */
	public void testWithoutAccounts() {
		house();
		assertFalse(hasPayments("House / Garden"));
		link(pay("Giro", "Food", 40, "2025-04-01", "Nursery"), "House / Garden");
		invoice(pay("Giro", null, 700, "2025-04-02", "Gardener"), "House / Garden");
		link(pay("Giro", "Food", 15, "2024-04-01", "Nursery"), "House / Garden");
		assertTrue(hasPayments("House / Garden"));
		assertFalse(hasPayments("House / Plans"));
		assertFalse(hasEvaluation("House / Garden"));
		assertEquals("[[2025, 740.0], [2024, 15.0]]", paymentYears("House / Garden"));
		assertEquals("[700.0, 40.0, 15.0]", String.valueOf(eval(_anna, "d -> scriniariusPaymentLines($d).map(l -> $l['amount'])", dossier("House / Garden"))));
		assertEquals("An account with a balance is not summed up.", "[]", paymentYears("Giro"));
	}

	/** Without accounts, nothing is there. */
	public void testNoAccounts() {
		dossiers(_area, List.of("House / Power"));
		assertFalse(hasEvaluation("House"));
		assertFalse(hasPayments("House"));
		assertEquals("[]", paymentYears("House"));
		assertEquals("", rows("House"));
	}

	/** Changes show at once, also within the transaction that makes them. */
	public void testChange() {
		house();
		TLObject payment = pay("Giro", "House / Power", 95, "2025-11-04", "Power");
		assertEquals("expenses Power: 95.00\nexpenses* Expenses: 95.00", rows("House"));
		assertEquals("[-, 95]", String.valueOf(change(_anna, """
			p -> h -> f -> { scriniariusAssignPayment($p, $f.get(`scriniarius:Dossier#account`));
			  [if(scriniariusEvaluation($h)['rows'].isEmpty(), '-', 'some'), toString(scriniariusEvaluation($f, 2025)['years'][0]['expenses'])]; }""", payment, dossier("House"), dossier("Food"))));
		assertEquals("", rows("House"));
	}

	/** The computed interest of a loan is an expense, its instalments are none, and the debt is a balance. */
	public void testLoan() {
		bank();
		dossiers(_area, List.of("House"));
		change(_anna, """
			a -> partner -> h -> { d = scriniariusCreateContract(area: $a, name: "Loan", partner: $partner, number: "D 4711", amount: 900, from: dateFormat("yyyy-MM-dd").parse("2031-01-03"),
			    debt: 12000, debtDay: dateFormat("yyyy-MM-dd").parse("2030-12-31"), rate: 6); }""", _area, LENDER, dossier("House"));
		change(root(), "d -> h -> $d.set(`scriniarius:Dossier#parent`, $h)", dossier("Loan"), dossier("House"));
		add(_anna, _area, statement("01.01.", "31.01.", "5000", line("03.01.", LENDER, "Rate D 4711", "-900")));
		add(_anna, _area, statement("01.02.", "28.02.", "4100", line("03.02.", LENDER, "Rate D 4711", "-900")));
		assertEquals("""
			expenses Zinsen (Loan): 115.80 - (2031 calculated)
			expenses* Expenses: 115.80 -
			balance Loan: -10315.80 -12000.00""", rows("House"));
		assertEquals("2031 until 2031-02-28, 2030", years("House"));
		assertEquals("""
			2031-02-28 Interest, calculated, Loan, Feb 1, 2031 to Feb 28, 2031 55.80 in Zinsen
			2031-01-31 Interest, calculated, Loan, Jan 1, 2031 to Jan 31, 2031 60.00 in Zinsen""", payments("House", "expenses", null, Integer.valueOf(2031)));
	}

	/** What a missing statement leaves unexplained is a line where the account is, in no sum, and is gone when the statement comes. */
	public void testUnexplained() {
		dossiers(_area, List.of("Money / Bank", "Money / Power", "House / Power"));
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", dossier("Money / Bank"), IBAN);
		accounts("Money / Power", "House / Power");
		add(_anna, _area, statement("01.01.", "31.01.", "1000", line("03.01.", "Power", "January", "-100")));
		add(_anna, _area, statement("01.03.", "31.03.", "650", line("03.03.", "Power", "March", "-100")));
		for (Object payment : (List<?>) eval(root(), "all(`scriniarius:Payment`).toList()")) {
			change(_anna, "p -> d -> scriniariusAssignPayment($p, $d.get(`scriniarius:Dossier#account`))", payment, dossier("Money / Power"));
		}
		assertEquals("""
			expenses Power: 200.00 -
			expenses* Expenses: 200.00 -
			unexplained* Unexplained: 250.00 - (Statement missing)
			balance Bank: 550.00 1000.00""", rows("Money"));
		assertEquals("", rows("House"));
		assertEquals("2031 until 2031-03-31, 2030", years("Money"));
		assertEquals(Double.valueOf(250), eval(_anna, "d -> scriniariusEvaluation($d, 2031)['years'][0]['unexplained']", dossier("Money")));
		assertTrue(rows(german(_anna, "d -> scriniariusEvaluation($d)", dossier("Money"))).contains("Unerklärt: 250.00 - (Auszug fehlt)"));
		add(_anna, _area, statement("01.02.", "28.02.", "900", line("03.02.", "Power", "February", "-250")));
		assertFalse(rows("Money"), rows("Money").contains("unexplained"));
	}

	/** What was lent runs on into years no statement tells of yet. Their column does not name the last day of an earlier one. */
	public void testBalanceAfterLastStatement() {
		dossiers(_area, List.of("Money / Bank", "Money / Lent"));
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", dossier("Money / Bank"), IBAN);
		change(_anna, "d -> scriniariusAddAccount($d, 'EUR', true, [])", dossier("Money / Lent"));
		int now = LocalDate.now().getYear();
		add(_anna, _area, statement("01.01." + (now - 1), "31.03." + (now - 1), "1000", line("03.01." + (now - 1), "Friend", "Moving", "-100")));
		change(_anna, "p -> d -> scriniariusAssignPayment($p, $d.get(`scriniarius:Dossier#account`))", eval(root(), "all(`scriniarius:Payment`).singleElement()"), dossier("Money / Lent"));
		assertEquals("balance Bank: - 900.00 1000.00\nbalance Lent: 100.00 100.00 -", rows("Money"));
		assertEquals(now + ", " + (now - 1) + " until " + (now - 1) + "-03-31, " + (now - 2), years("Money"));
	}

	/** Securities with a known price only, and with the reason otherwise. */
	public void testSecurities() {
		bank();
		dossiers(_area, List.of("Savings"));
		change(_anna, "a -> h -> n -> { d = new(`scriniarius:Dossier`); $d.set(`scriniarius:Dossier#parent`, $h); $d.set(`scriniarius:Dossier#name`, 'Portfolio'); scriniariusSetPortfolio($d, $n); }",
			_area, dossier("Savings"), NUMBER);
		add(_anna, _area, purchase(ETF, "3", "100", "01.03.2031", "03.03.2031"));
		add(_anna, _area, holdings("31.12.2032", position(ETF, "3", "135")));
		assertEquals("balance Portfolio: 405.00 - (No price for the end of 2031: World ETF Reg.Shares (Test))", rows("Savings"));
		assertEquals("balance World ETF Reg.Shares (Test): 405.00 - (No price for the end of 2031)", rows("Savings / Portfolio"));
	}

	/** Who has no access to the area is told nothing, neither of a dossier nor of the payments behind a number. */
	public void testAccess() {
		house();
		link(pay("Giro", "House / Power", 95, "2025-11-04", "Power"), "House / Garden");
		TLObject house = dossier("House");
		assertNull(eval(_ben, "d -> scriniariusEvaluation($d)", house));
		assertEquals(List.of(), eval(_ben, "d -> scriniariusEvaluationPayments($d, 'expenses', null, 2025)", house));
		assertEquals(List.of(), eval(_ben, "d -> scriniariusPaymentYears($d)", dossier("House / Garden")));
		assertEquals(Boolean.FALSE, eval(_ben, "d -> scriniariusHasPayments($d)", dossier("House / Garden")));
		assertNotNull(eval(_anna, "d -> scriniariusEvaluation($d)", house));
	}

	/** Test suite with the services required. */
	public static Test suite() {
		return FilingFixture.suite(TestEvaluation.class);
	}

}
