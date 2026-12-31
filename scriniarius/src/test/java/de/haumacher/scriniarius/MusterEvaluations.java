/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.MusterHousehold.Phase;
import de.haumacher.scriniarius.MusterHousehold.Step;

/**
 * Phase 6 of the Muster household: what the dossiers have cost in each year, and that everything fits together at the end. The steps are in
 * <code>6-auswertungen/ablauf.md</code>.
 */
final class MusterEvaluations implements Phase {

	private static final String FOLDER = "6-auswertungen";

	private static final String BANK = "Familienkonto";

	private static final String FORMER = "Girokonto";

	private static final String HOUSE = "Haus";

	private static final String POWER = "Strom";

	private static final String REPAIRS = "Reparaturen";

	private static final String GARDEN = "Garten";

	private static final String TAX_YEAR = "Steuerjahr 2025";

	private static final String WEALTH = "Vermögen";

	private static final String FRIEND = "Geliehen an Toni";

	private static final String LOAN = "Beispielbank Baufinanzierung 990088";

	private static final String HOLIDAYS = "Urlaub";

	/** The end of the table of the house until a statement of July is there. */
	private static final String LOAN_LINE = "Stand: " + LOAN + ": -182370.21 -184829.29 -190000.00";

	private final MusterHousehold _household;

	/** The area without accounts. */
	private TLObject _school;

	MusterEvaluations(MusterHousehold household) {
		_household = household;
	}

	@Override
	public String folder() {
		return FOLDER;
	}

	@Override
	public Map<String, Step> cases() {
		Map<String, Step> result = new LinkedHashMap<>();
		result.put("6.1", this::years);
		result.put("6.2", this::payments);
		result.put("6.3", this::ownPayments);
		result.put("6.4", this::withoutAccount);
		result.put("6.5", this::paymentAndInvoice);
		result.put("6.6", this::statementMissing);
		result.put("6.7", this::lent);
		result.put("6.8", this::assistant);
		result.put("6.9", this::areaWithoutAccounts);
		result.put("6.10", this::everything);
		return result;
	}

	@Override
	public void prepare() {
		assertOpen(0);
	}

	private void years() {
		assertEvaluation(HOUSE, "2026 bis 30.06.2026, 2025, 2024", """
			Zinsen (Beispielbank Baufinanzierung 990088): 2940.92 5629.29 -
			Garagenhof Musterring: 330.00 660.00 55.00
			Reparaturen: - 1957.85 740.20
			Strom: 605.00 1140.00 95.00
			Ausgaben: 3875.92 9387.14 890.20
			""" + LOAN_LINE);
		TestCase.assertEquals("[2026 davon 1.465,55 EUR berechnet]",
			String.valueOf(_household.german("d -> scriniariusEvaluation($d)['rows'].map(r -> $r['note']).filter(n -> $n != null).toList()", _household.dossier(HOUSE))));
	}

	private void payments() {
		String power = behind(HOUSE, POWER, 2025);
		TestCase.assertEquals(12, power.split("\n").length);
		TestCase.assertTrue(power, power.lines().allMatch(line -> line.matches("2025-.* Stadtwerke Musterstadt 95\\.00")));
		TestCase.assertEquals("""
			2024-12-16 Garagenhof Musterring 55.00
			2024-12-05 Stadtwerke Musterstadt 95.00
			2024-11-15 Heizungsbau Musterwarm GmbH 214.20
			2024-10-17 Dachdeckerei Musterziegel GmbH 476.00
			2024-10-05 Baumarkt Musterhof 50.00 of 80.00""", behind(HOUSE, null, 2024));
	}

	private void ownPayments() {
		assertEvaluation(REPAIRS, "2025, 2024", """
			Direkt in „Reparaturen“: 784.25 50.00
			Dach: 1030.60 476.00
			Heizung: 143.00 214.20
			Ausgaben: 1957.85 740.20""");
	}

	private void withoutAccount() {
		_household.createDossier(_household._family, null, TAX_YEAR, null, false, false);
		drop(TAX_YEAR, "Rechnung D-2025-044", "Rechnung H-25-0188 abzüglich 2 % Skonto", "Rechnung D-2025-052");
		assertLinked(TAX_YEAR, "[2025, 633.5]", "Rechnung D-2025-052", "Rechnung H-25-0188 abzüglich 2 % Skonto", "Rechnung D-2025-044");
		_household.assertBalance("Dach", 1506.60);
		_household.assertBalance("Heizung", 357.20);

		// The first one is there by its invoice.
		assertLinked(GARDEN, "[2025, 238.0]", "Rechnung D-2025-052");
		drop(GARDEN, "Bestellung 302-2954");
		assertGarden();
	}

	private void assertGarden() {
		assertLinked(GARDEN, "[2025, 292.9]", "Rechnung D-2025-052", "Bestellung 302-2954");
		// Booked elsewhere, so it counts in the garden. The other one is booked in the house already.
		assertEvaluation(HOUSE, "2026 bis 30.06.2026, 2025, 2024", """
			Zinsen (Beispielbank Baufinanzierung 990088): 2940.92 5629.29 -
			Garagenhof Musterring: 330.00 660.00 55.00
			Garten: - 54.90 -
			Reparaturen: - 1957.85 740.20
			Strom: 605.00 1140.00 95.00
			Ausgaben: 3875.92 9442.04 890.20
			""" + LOAN_LINE);
		_household.assertBalance("Anschaffungen", 124.89);
	}

	private void paymentAndInvoice() {
		TLObject payment = payment("Rechnung D-2025-052");
		_household.change("p -> d -> $p.set(`scriniarius:Payment#dossiers`, $d)", payment, List.of(_household.dossier(TAX_YEAR), _household.dossier(GARDEN)));
		TestCase.assertEquals(Boolean.TRUE,
			_household.eval("p -> d -> $p.get(`scriniarius:Payment#invoice`).get(`scriniarius:Document#dossiers`).containsElement($d)", payment, _household.dossier(GARDEN)));
		assertGarden();
	}

	private void statementMissing() throws Exception {
		_household.createDossier(_household._family, null, WEALTH, null, false, false);
		for (String each : List.of(BANK, FORMER, "Sparkonto")) {
			_household.change("d -> p -> $d.set(`scriniarius:Dossier#parent`, $p)", _household.dossier(each), _household.dossier(WEALTH));
		}
		assertEvaluation(WEALTH, "2026 bis 30.06.2026, 2025, 2024", "Stand: Familienkonto: 22036.69 13294.71 2884.25");

		statement("2026-08");
		_household.assertBalance(BANK, 23027.09);
		TestCase.assertEquals("[Auszug fehlt, 01.07.2026 bis 31.07.2026, -143.05]", String.valueOf(_household.german(
			"d -> scriniariusPaymentLines($d).filter(l -> $l['computed'] == 'missing').map(l -> [toString($l['text']), $l['amount']]).singleElement()",
			_household.dossier(BANK))));
		assertEvaluation(WEALTH, "2026 bis 31.08.2026, 2025, 2024", "Unerklärt: 143.05 - -\nStand: Familienkonto: 23027.09 13294.71 2884.25");
		TestCase.assertEquals("In no sum.", "[143.05, 0.0]", String.valueOf(
			_household.eval("d -> { y = scriniariusEvaluation($d, 2026)['years'].singleElement(); [$y['unexplained'], if($y['expenses'] == null, 0.0, $y['expenses'])]; }", _household.dossier(WEALTH))));
		assertOpen(0);

		statement("2026-07");
		_household.assertBalance(BANK, 23027.09);
		assertEvaluation(WEALTH, "2026 bis 31.08.2026, 2025, 2024", "Stand: Familienkonto: 23027.09 13294.71 2884.25");
		assertOpen(2);

		_household.createDossier(_household._family, null, HOLIDAYS, null, true, false);
		assign("Buchung 25.07. bis 08.08.2026", HOLIDAYS);
		_household.assertBalance(HOLIDAYS, 1480);
		assertOpen(1);
	}

	private void lent() {
		_household.createDossier(_household._family, WEALTH, FRIEND, null, true, true);
		_household.pay(FORMER, "Einkommen", -500, "2024-11-28", "Muster AG", "Weihnachtsgeld 2024", null);
		_household.pay(FORMER, FRIEND, 500, "2024-11-29", "Toni Beispiel", "Geliehen für den Umzug", null);
		_household.assertBalance(FORMER, 0);
		assertEvaluation(WEALTH, "2026 bis 31.08.2026, 2025, 2024", "Stand: Familienkonto: 23027.09 13294.71 2884.25\nStand: Geliehen an Toni: 500.00 500.00 500.00");
		assign("Erste Rate vom Umzug, danke", FRIEND);
		assertEvaluation(WEALTH, "2026 bis 31.08.2026, 2025, 2024", "Stand: Familienkonto: 23027.09 13294.71 2884.25\nStand: Geliehen an Toni: 300.00 500.00 500.00");
		assertOpen(0);
	}

	/** What Albert is told to ask for when somebody wants to know what was paid for electricity in 2025. */
	private void assistant() {
		TestCase.assertEquals("[1140.0, null]", String.valueOf(_household.eval("""
			name -> { year = scriniariusEvaluation(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement(), 2025)["years"].singleElement();
			  [$year["expenses"], $year["until"]]; }""", POWER)));
		assertEvaluation(POWER, "2026 bis 31.08.2026, 2025, 2024", """
			Stadtwerke Musterstadt 4711: 335.00 1140.00 95.00
			Ökostrom Musterwind 88120: 450.00 - -
			Ausgaben: 785.00 1140.00 95.00""");
	}

	private void areaWithoutAccounts() throws Exception {
		_school = FilingFixture.area("Lina Muster", _household._anna);
		_household.createDossier(_school, null, "Schule", null, false, false);
		_household.describe("Beginn des Schuljahrs", "letter");
		TLObject letter = _household.drop(_school, "Schule", FOLDER + "/2026-08-19-Elternbrief.pdf");
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals("Schule", _household.dossiers(letter));
		assertNoAccounts();
	}

	/** Nothing in the area tells of accounts: neither the navigation nor the page of its dossier nor "Dates". */
	private void assertNoAccounts() {
		TestCase.assertEquals("[true, 0, false, false, true, []]", String.valueOf(_household.eval("""
			area -> d -> [$area.referers(`scriniarius:Account#area`).isEmpty(), toString(scriniariusOpenItemCount($area)), scriniariusHasPayments($d),
			  scriniariusEvaluation($d)['below'], scriniariusEvaluation($d)['rows'].isEmpty(), scriniariusExpectedPayments($area, dateFormat("yyyy-MM-dd").parse("2026-09-01")).toList()]""",
			_school, _household.dossier("Schule"))));
		TestCase.assertEquals(Map.of(), _household.openItems(_school));
	}

	private void everything() throws Exception {
		// What the last statement of each account of a bank ends with.
		TestCase.assertEquals("[Familienkonto 23027,09 2026-08-31 23027,09, Vereinskonto 535,00 2025-01-31 535,00]", String.valueOf(_household.german("""
			areas -> all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#iban`) != null && $areas.containsElement($a.get(`scriniarius:Account#area`))).map(a -> {
			  last = all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#bankDocument`)).filter(b -> $b != null && $b.instanceOf(`scriniarius:AccountStatement`)).filter(b -> $b.get(`scriniarius:AccountStatement#account`) == $a
			    && $b.get(`scriniarius:AccountStatement#closingBalance`) != null).sort((b -> $b.get(`scriniarius:AccountStatement#closingDay`)).comparator()).lastElement();
			  $a.container().get(`scriniarius:Dossier#name`) + " " + numberFormat("0.00").format($last.get(`scriniarius:AccountStatement#closingBalance`)) + " "
			    + dateFormat("yyyy-MM-dd").format($last.get(`scriniarius:AccountStatement#closingDay`)) + " " + numberFormat("0.00").format(scriniariusAccountBalance($a));
			}).toList().sort()""", List.of(_household._family, _household._club))));
		// The lender has stated the debt at the end of March, the bank the units at the end of 2025.
		TestCase.assertEquals("[-183604.66]", String.valueOf(_household.eval("""
			d -> [scriniariusPaymentLines($d).filter(l -> dateFormat("yyyy-MM-dd").format($l["date"]) <= "2026-03-31").firstElement()["balance"]]""", _household.dossier(LOAN))));
		for (Map.Entry<String, String> security : Map.of("World ETF", "15.0", "ACME AG", "20.0").entrySet()) {
			TestCase.assertEquals(security.getKey(), security.getValue(), String.valueOf(_household.eval("""
				d -> scriniariusSecurityLines($d).filter(l -> dateFormat("yyyy-MM-dd").format($l["date"]) <= "2025-12-31").firstElement()["after"]""", _household.dossier(security.getKey()))));
		}
		assertOpen(0);
		TestCase.assertEquals("The only invoice that is not paid.", "[Rechnung-E-2025-311]", String.valueOf(_household.eval("""
			area -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#area`) == $area && { s = scriniariusInvoiceState($d); $s != null && $s['rest'] != null && $s['rest'] > 0; })
			  .map(d -> $d.get(`scriniarius:Document#name`)).toList()""", _household._family)));
		assertNoAccounts();
		String steps = MusterHousehold.steps(FOLDER);
		steps = steps.substring(steps.indexOf("## Endstand"));
		for (String dossier : List.of(HOUSE, WEALTH)) {
			String title = "Die Auswertung von „" + dossier + "“:\n\n";
			int start = steps.indexOf(title) + title.length();
			TestCase.assertEquals(dossier, table(dossier), steps.substring(start, steps.indexOf("\n\n", start) + 1));
		}
	}

	/** The evaluation as <code>ablauf.md</code> writes it. */
	private String table(String dossier) {
		StringBuilder result = new StringBuilder("| Wofür | " + headings(dossier).replace(", ", " | ") + " |\n|");
		result.append(" --- |".repeat(headings(dossier).split(", ").length + 1)).append("\n");
		for (Object row : rows(dossier)) {
			result.append("| ").append(((List<?>) row).get(0)).append(" |");
			((List<?>) ((List<?>) row).get(1)).forEach(amount -> result.append(amount == null ? " |" : String.format(Locale.GERMANY, " %,.2f |", amount)));
			result.append("\n");
		}
		return result.toString();
	}

	/**
	 * The years until 2026. What is kept by hand runs on, so there is a column for each later year until today. Its title is only the year.
	 */
	private String headings(String dossier) {
		return (String) _household.german("""
			d -> { years = scriniariusEvaluation($d)['years'];
			  if($years.filter(y -> $y['year'] > 2026 && $y['title'] != toString($y['year'])).isEmpty(), $years.filter(y -> $y['year'] <= 2026).map(y -> $y['title']).join(', '), 'later'); }""",
			_household.dossier(dossier));
	}

	/** The title of each line and its amounts until 2026. */
	private List<?> rows(String dossier) {
		return (List<?>) _household.german("""
			d -> scriniariusEvaluation($d)['rows'].map(r -> [if($r['part'] == 'balance', 'Stand: ', '') + $r['title'], $r['cells'].filter(c -> $c['year'] <= 2026).map(c -> $c['amount']).toList()]).toList()""",
			_household.dossier(dossier));
	}

	/** The page "Evaluation": its years, and its lines with a number for each of them. */
	private void assertEvaluation(String dossier, String years, String expected) {
		TestCase.assertEquals(dossier, years, headings(dossier));
		TestCase.assertEquals(dossier, expected, rows(dossier).stream().map(row -> ((List<?>) row).get(0) + ": " + ((List<?>) ((List<?>) row).get(1)).stream()
			.map(amount -> amount == null ? "-" : String.format(Locale.ROOT, "%.2f", amount)).collect(Collectors.joining(" "))).collect(Collectors.joining("\n")));
	}

	/** A click on the number of a year, for the line of a dossier or the sum of all expenses. */
	private String behind(String dossier, String row, int year) {
		return ((List<?>) _household.eval("""
			d -> r -> y -> scriniariusEvaluationPayments($d, 'expenses', $r, $y).map(l -> [dateFormat('yyyy-MM-dd').format($l['date']), $l['payment'].get(`scriniarius:Payment#payee`),
			  $l['amount'], $l['whole']]).toList()""", _household.dossier(dossier), row == null ? null : _household.dossier(row), Integer.valueOf(year))).stream().map(line -> {
				List<?> cells = (List<?>) line;
				return String.format(Locale.ROOT, "%s %s %.2f", cells.toArray()) + (cells.get(2).equals(cells.get(3)) ? "" : String.format(Locale.ROOT, " of %.2f", cells.get(3)));
			}).collect(Collectors.joining("\n"));
	}

	/** The payment of the family with the given purpose. */
	private TLObject payment(String purpose) {
		return (TLObject) _household.eval("""
			area -> text -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#area`) == $area && $p.get(`scriniarius:Payment#purpose`) == $text).singleElement()""",
			_household._family, purpose);
	}

	/** Payments of the account of the bank dropped on a dossier. */
	private void drop(String dossier, String... purposes) {
		_household.change("p -> d -> from -> scriniariusMovePayments($p, $d, $from)", List.of(purposes).stream().map(this::payment).toList(), _household.dossier(dossier), _household.dossier(BANK));
	}

	/** <i>Assign account</i> for an open payment. */
	private void assign(String purpose, String dossier) {
		_household.change("p -> d -> scriniariusMovePayments([$p], $d, null)", payment(purpose), _household.dossier(dossier));
	}

	/** The payments of a dossier without an account, by their purposes, and the sum of the year. */
	private void assertLinked(String dossier, String year, String... purposes) {
		TestCase.assertEquals(dossier, List.of(purposes),
			_household.eval("d -> scriniariusPaymentLines($d).map(l -> $l['payment'].get(`scriniarius:Payment#purpose`)).toList()", _household.dossier(dossier)));
		TestCase.assertEquals(dossier, "[" + year + "]",
			String.valueOf(_household.eval("d -> scriniariusPaymentYears($d).map(y -> [toString($y['year']), $y['amount']]).toList()", _household.dossier(dossier))));
	}

	/** <i>Upload</i> in the inbox. A parser reads it. */
	private void statement(String month) throws Exception {
		TLObject document = _household.drop(_household._family, null, FOLDER + "/girokonto-" + month + ".pdf");
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals(BANK, _household.dossiers(document));
	}

	/** The open payments of the family. The unknown bank is still open from phase 2. */
	private void assertOpen(int payments) {
		Map<String, Integer> expected = new TreeMap<>(Map.of("noParser", Integer.valueOf(1)));
		if (payments > 0) {
			expected.put("payment", Integer.valueOf(payments));
		}
		TestCase.assertEquals(expected, _household.openItems(_household._family));
	}

}
