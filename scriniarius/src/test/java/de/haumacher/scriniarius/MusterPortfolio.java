/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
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
 * Phase 5 of the Muster household: the portfolio with an ETF and a share, from the first purchase to the sales of 2026. The steps are in
 * <code>5-depot/ablauf.md</code>.
 */
final class MusterPortfolio implements Phase {

	private static final String FOLDER = "5-depot";

	private static final String BANK = "Familienkonto";

	private static final String PORTFOLIO = "Depot";

	private static final String ETF = "World ETF";

	private static final String SHARE = "ACME AG";

	private static final String FEES = "Gebühren";

	private static final String TAXES = "Steuern";

	private static final String INCOME = "Erträge";

	private static final String THIRD_PURCHASE = "2025-05-30-Kauf-World-ETF";

	private static final String FIRST_TWO = """
		2023-03-01 Kauf +3 @100.00 -300.00 = 3
		2023-09-01 Kauf +5 @110.00 -550.00 = 8
		""";

	private static final String PURCHASES = FIRST_TWO + "2025-05-30 Kauf +7 @140.00 -980.00 = 15\n";

	private static final String SHARE_BOUGHT = """
		2023-06-15 Kauf +20 @45.00 -904.90 = 20
		2025-03-14 Dividende 24.00 = 20
		""";

	/** The last year of the household is only over from here on. */
	private static final int NEXT_YEAR = 2027;

	private final MusterHousehold _household;

	MusterPortfolio(MusterHousehold household) {
		_household = household;
	}

	@Override
	public String folder() {
		return FOLDER;
	}

	@Override
	public Map<String, Step> cases() {
		Map<String, Step> result = new LinkedHashMap<>();
		result.put("5.1", this::firstSettlement);
		result.put("5.8", this::settlementMissing);
		result.put("5.2", this::purchases);
		result.put("5.11", this::sameSettlement);
		result.put("5.4", this::yearMissing);
		result.put("5.3", this::years);
		result.put("5.7", this::dividend);
		result.put("5.9", this::split);
		result.put("5.5", this::sale);
		result.put("5.6", this::saleWithCosts);
		result.put("5.10", this::closed);
		return result;
	}

	@Override
	public void prepare() {
		assertOpen(2);
	}

	private void firstSettlement() throws Exception {
		TLObject document = add("2023-03-01-Kauf-World-ETF", "Wertpapierkauf World ETF");
		TestCase.assertEquals("", _household.dossiers(document));
		TestCase.assertEquals("noAccount: No portfolio of this area has the number 9990020050. The document is booked as soon as one gets it.", BankSamples.state(document));
		TestCase.assertEquals("{name=ING Depot, number=9990020050}", String.valueOf(_household.german("d -> scriniariusPortfolioProposal($d)", document)));
		assertOpen(2);

		// "New dossier" with another name.
		TLObject portfolio = (TLObject) _household.change("d -> name -> scriniariusSetPortfolio(scriniariusDossierFor($d, $name, null, [], false), scriniariusPortfolioProposal($d)['number'])",
			document, PORTFOLIO);
		_household.change("a -> scriniariusPlaceAll(scriniariusInbox($a))", _household._family);
		// In the dossier made from it, and in the one of the security.
		TestCase.assertEquals("Depot, World ETF", _household.dossiers(document));
		TestCase.assertSame(portfolio, _household.dossier(ETF).tValueByName("parent"));
		assertSheet(ETF, "2023-03-01 Kauf +3 @100.00 -300.00 = 3\n");
		assertOpen(2);
	}

	private void settlementMissing() throws Exception {
		file("2023-09-01-Kauf-World-ETF", "Wertpapierkauf World ETF", ETF);
		assertSheet(ETF, FIRST_TWO);
		file("2026-01-05-Depotauszug-2025", "Depotauszug 31.12.2025", PORTFOLIO);
		assertSheet(ETF, FIRST_TWO + "2025-12-31 Abrechnung fehlt +7 = 15\n");
		assertSheet(SHARE, "2025-12-31 Anfangsbestand +20 = 20\n");
		assertHoldings("ACME AG 20 56.00 31.12.2025 1120.00\nWorld ETF 15 150.00 31.12.2025 2250.00 missing");
		// Nothing of it is an open item.
		assertOpen(2);
	}

	private void purchases() throws Exception {
		file(THIRD_PURCHASE, "Wertpapierkauf World ETF", ETF);
		assertSheet(ETF, PURCHASES);
		assertHoldings("ACME AG 20 56.00 31.12.2025 1120.00\nWorld ETF 15 150.00 31.12.2025 2250.00");
		assertLots(ETF, "2023-03-01 3 of 3 for 300.00, 2023-09-01 5 of 5 for 550.00, 2025-05-30 7 of 7 for 980.00");
		TestCase.assertEquals("Familienkonto -980.00, World ETF 980.00", accounts(ETF, "2025-06-03"));
		_household.assertBalance(BANK, 17750.71);
		assertOpen(1);
	}

	private void sameSettlement() throws Exception {
		String before = bookings();
		TestAccounts.assertRefused("already has this file: ", () -> _household.drop(_household._family, null, path(THIRD_PURCHASE)));
		TLObject copy = file("2025-06-10-Zweitschrift-Kauf-World-ETF", "Wertpapierkauf World ETF", ETF);
		TestCase.assertEquals("booked", BankSamples.state(copy));
		TestCase.assertEquals(before, bookings());
		assertSheet(ETF, PURCHASES);
		assertOpen(1);
	}

	/** What is booked, without the documents that state it. */
	private String bookings() {
		return String.valueOf(_household.eval("""
			all(`scriniarius:Payment`).map(p -> [$p.get(`scriniarius:Payment#date`), $p.get(`scriniarius:Payment#payee`),
			  $p.get(`scriniarius:Payment#postings`).map(x -> [label($x.get(`scriniarius:Posting#account`)), $x.get(`scriniarius:Posting#amount`), $x.get(`scriniarius:Posting#quantity`)])])
			  .map(x -> toString($x)).sort().join('\n')"""));
	}

	private void yearMissing() throws Exception {
		file("2024-01-05-Depotauszug-2023", "Depotauszug 31.12.2023", PORTFOLIO);
		assertSheet(SHARE, "2023-12-31 Anfangsbestand +20 = 20\n");
		assertYears(ETF, "2023 110.00 25.4", "2024 ? Kein Kurs für das Ende von 2024", "2025 ? Kein Kurs für das Ende von 2024");
	}

	private void years() throws Exception {
		file("2025-01-06-Depotauszug-2024", "Depotauszug 31.12.2024", PORTFOLIO);
		assertYears(ETF, "2023 110.00 25.4", "2024 120.00 12.5", "2025 190.00 11.5");
		TestCase.assertEquals("What the README calculates.", "[[2023, 0.0, 850.0, 960.0], [2024, 960.0, 0.0, 1080.0], [2025, 1080.0, 980.0, 2250.0]]", String.valueOf(
			_household.eval("d -> scriniariusYearlyGains($d).filter(y -> $y['year'] < 2026).map(y -> [toString($y['year']), $y['start'], $y['paidIn'], $y['end']]).toList()", _household.dossier(ETF))));
	}

	private void dividend() throws Exception {
		assertYears(SHARE, "2024 40.00 4.2", "2025 120.00 12.0");
		file("2025-03-14-Dividende-ACME-AG", "Dividende ACME AG", SHARE);
		assertSheet(SHARE, "2023-12-31 Anfangsbestand +20 = 20\n2025-03-14 Dividende 24.00 = 20\n");
		assertYears(SHARE, "2024 40.00 4.2", "2025 144.00 14.4");
		_household.assertBalance(INCOME, -24);
		assertOpen(0);

		file("2023-06-15-Kauf-ACME-AG", "Wertpapierkauf ACME AG", SHARE);
		assertSheet(SHARE, SHARE_BOUGHT);
		assertYears(SHARE, "2023 55.10 11.2", "2024 40.00 4.2", "2025 144.00 14.4");
		_household.assertBalance(FEES, 4.90);
		assertOpen(0);
	}

	private void split() throws Exception {
		file("2026-02-16-Split-ACME-AG", "Bestandsveränderung ACME AG", SHARE);
		assertSheet(SHARE, SHARE_BOUGHT + "2026-02-16 Split +20 = 40\n");
		assertHoldings("ACME AG 40 28.00 31.12.2025 1120.00\nWorld ETF 15 150.00 31.12.2025 2250.00");
		assertLots(SHARE, "2023-06-15 40 of 40 for 904.90");
		assertYears(SHARE, "2023 55.10 11.2", "2024 40.00 4.2", "2025 144.00 14.4");
	}

	private void sale() throws Exception {
		file("2026-05-06-Verkauf-World-ETF", "Wertpapierverkauf World ETF", ETF);
		assertSheet(ETF, PURCHASES + "2026-05-06 Verkauf -6 @150.00 900.00 = 9 waiting\n");
		assertSales(ETF, "2026-05-06 6 for 900.00 - 630.00 = 270.00");
		assertLots(ETF, "2023-09-01 2 of 5 for 220.00, 2025-05-30 7 of 7 for 980.00");
		assertOpen(0);

		file("girokonto-2026-05", "Kontoauszug Mai 2026", BANK);
		_household.assertBalance(BANK, 19781.56);
		assertSheet(ETF, PURCHASES + "2026-05-06 Verkauf -6 @150.00 900.00 = 9\n");
		assertHoldings("ACME AG 40 28.00 31.12.2025 1120.00\nWorld ETF 9 150.00 06.05.2026 1350.00");
		assertOpen(0);
	}

	private void saleWithCosts() throws Exception {
		file("girokonto-2026-06", "Kontoauszug Juni 2026", BANK);
		_household.assertBalance(BANK, 22036.69);
		assertOpen(1);
		file("2026-06-10-Verkauf-ACME-AG", "Wertpapierverkauf ACME AG", SHARE);
		assertSheet(SHARE, SHARE_BOUGHT + "2026-02-16 Split +20 = 40\n2026-06-10 Verkauf -40 @30.00 1114.88 = 0\n");
		TestCase.assertEquals("ACME AG -1200.00, Familienkonto 1114.88, Gebühren 9.90, Steuern 3.92, Steuern 71.30", accounts(SHARE, "2026-06-12"));
		_household.assertBalance(FEES, 14.80);
		_household.assertBalance(TAXES, 75.22);
		// 1,200.00 - 9.90 - 904.90
		assertSales(SHARE, "2026-06-10 40 for 1190.10 - 904.90 = 285.20, bank 285.20");
		_household.assertBalance(BANK, 22036.69);
		assertOpen(0);
	}

	private void closed() throws Exception {
		TestCase.assertEquals(Boolean.TRUE, _household.eval("d -> scriniariusIsSold($d)", _household.dossier(SHARE)));
		assertHoldings("World ETF 9 150.00 06.05.2026 1350.00");
		assertYears(PORTFOLIO, "2023 165.10 17.8", "2024 160.00 8.3", "2025 334.00 12.6");
		assertTables();
		assertLastYear(SHARE, "70.10", null);
		if (LocalDate.now().getYear() < NEXT_YEAR) {
			assertLastYear(ETF, "0.00", "Bis 06.05.2026");
			// The sales have brought 270.00 and 285.20, the dividend 24.00, and the units left are worth 150.00 more than they have cost.
			assertLastYear(PORTFOLIO, "70.10", "Kurse vom 06.05.2026 bis 10.06.2026");
		} else {
			// The year is over, and the statement of the bank is not there.
			assertLastYear(ETF, "?", "Kein Kurs für das Ende von 2026");
			assertLastYear(PORTFOLIO, "?", "Kein Kurs für das Ende von 2026: World ETF");
		}
		// All years go until the last known price, whenever that was.
		TestCase.assertEquals(729.20, ((Number) _household.eval("d -> scriniariusTotalGain($d)['gain']", _household.dossier(PORTFOLIO))).doubleValue(), 0.001);
	}

	/** The tables of the securities at the end of <code>ablauf.md</code>. */
	private void assertTables() throws Exception {
		StringBuilder expected = new StringBuilder("| Akte | Stück | Letzter Kurs | Kurs vom | Wert |\n| --- | --- | --- | --- | --- |\n");
		for (Object row : (List<?>) _household.eval("""
			d -> scriniariusHoldings($d, true).map(h -> [$h['dossier'].get(`scriniarius:Dossier#name`), $h['quantity'], $h['price'], dateFormat('dd.MM.yyyy').format($h['day']),
			  $h['value']]).toList()""", _household.dossier(PORTFOLIO))) {
			expected.append(String.format(Locale.GERMANY, "| %s | %.0f | %,.2f | %s | %,.2f |%n", ((List<?>) row).toArray()));
		}
		expected.append("\n| Jahr | Gewinn World ETF | Gewinn ACME AG | Gewinn Depot | Rendite Depot |\n| --- | --- | --- | --- | --- |\n");
		Map<Integer, List<?>> etf = years(ETF);
		Map<Integer, List<?>> share = years(SHARE);
		years(PORTFOLIO).forEach((year, all) -> {
			if (year.intValue() < NEXT_YEAR - 1) {
				expected.append(String.format(Locale.GERMANY, "| %d | %.2f | %.2f | %.2f | %.1f %% |%n", year, etf.get(year).get(0), share.get(year).get(0), all.get(0),
					Double.valueOf(100 * ((Number) all.get(1)).doubleValue())));
			}
		});
		String steps = MusterHousehold.steps(FOLDER);
		int start = steps.indexOf("| Akte | Stück |");
		TestCase.assertEquals(expected.toString(), steps.substring(start, Math.min(steps.length(), start + expected.length())));
	}

	/** <i>Upload</i> in the inbox, and the reading by a parser. */
	private TLObject add(String file, String title) throws Exception {
		TLObject document = _household.drop(_household._family, null, path(file));
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals(title, document.tValueByName("name"));
		return document;
	}

	private static String path(String file) {
		return FOLDER + "/" + file + ".pdf";
	}

	/** As {@link #add(String, String)}, for a document that finds its dossier. */
	private TLObject file(String file, String title, String dossier) throws Exception {
		TLObject document = add(file, title);
		TestCase.assertEquals("Where " + file + " is.", dossier, _household.dossiers(document));
		return document;
	}

	/** The open payments of the family. The unknown bank is still open from phase 2. */
	private void assertOpen(int payments) {
		Map<String, Integer> expected = new TreeMap<>(Map.of("noParser", Integer.valueOf(1)));
		if (payments > 0) {
			expected.put("payment", Integer.valueOf(payments));
		}
		TestCase.assertEquals(expected, _household.openItems(_household._family));
	}

	/** The page of a security, the oldest line first: day, what, units, price, money, units after it, and whether the money is still missing. */
	private void assertSheet(String security, String expected) {
		List<?> rows = new ArrayList<>((List<?>) _household.german("""
			d -> scriniariusSecurityLines($d).map(l -> [dateFormat('yyyy-MM-dd').format($l['date']), $l['what'], $l['quantity'], $l['price'], $l['amount'], $l['after'],
			  $l['moneyMissing']]).toList()""", _household.dossier(security)));
		Collections.reverse(rows);
		TestCase.assertEquals(security, expected, rows.stream().map(row -> line((List<?>) row)).collect(Collectors.joining()));
	}

	private static String line(List<?> cells) {
		return cells.get(0) + " " + cells.get(1) + number(" %+.0f", cells.get(2)) + number(" @%.2f", cells.get(3)) + number(" %.2f", cells.get(4))
			+ number(" = %.0f", cells.get(5)) + (Boolean.TRUE.equals(cells.get(6)) ? " waiting" : "") + "\n";
	}

	/** The number, nothing if there is none. */
	private static String number(String format, Object number) {
		return number == null ? "" : String.format(Locale.ROOT, format, number);
	}

	/** The page of the portfolio without those that are sold: security, units, price, its day, value. */
	private void assertHoldings(String expected) {
		TestCase.assertEquals(expected, ((List<?>) _household.eval("""
			d -> scriniariusHoldings($d, false).map(h -> [$h['dossier'].get(`scriniarius:Dossier#name`), $h['quantity'], $h['price'], dateFormat('dd.MM.yyyy').format($h['day']),
			  $h['value'], if($h['missing'], ' missing', '')]).toList()""", _household.dossier(PORTFOLIO))).stream()
			.map(row -> String.format(Locale.ROOT, "%s %.0f %.2f %s %.2f%s", ((List<?>) row).toArray())).collect(Collectors.joining("\n")));
	}

	/** The purchases the units come from. */
	private void assertLots(String security, String expected) {
		TestCase.assertEquals(expected, ((List<?>) _household.eval("""
			d -> scriniariusSecurityLots($d).map(l -> [dateFormat('yyyy-MM-dd').format($l['date']), $l['quantity'], $l['bought'], $l['cost']]).toList()""",
			_household.dossier(security))).stream().map(row -> String.format(Locale.ROOT, "%s %.0f of %.0f for %.2f", ((List<?>) row).toArray())).collect(Collectors.joining(", ")));
	}

	/** What the sales have brought: after the fees, minus the cost, and the gain the bank states. */
	private void assertSales(String security, String expected) {
		TestCase.assertEquals(expected, ((List<?>) _household.eval("""
			d -> scriniariusSecuritySales($d).map(s -> [dateFormat('yyyy-MM-dd').format($s['date']), $s['quantity'], $s['proceeds'], $s['cost'], $s['gain'], $s['statedGain']]).toList()""",
			_household.dossier(security))).stream().map(row -> {
				List<?> cells = (List<?>) row;
				return String.format(Locale.ROOT, "%s %.0f for %.2f - %.2f = %.2f", cells.toArray()) + (cells.get(5) == null ? "" : String.format(Locale.ROOT, ", bank %.2f", cells.get(5)));
			}).collect(Collectors.joining(", ")));
	}

	/** The gain of the years that are over whenever this runs: the gain and the return in percent, or why there is none. */
	private void assertYears(String dossier, String... expected) {
		TestCase.assertEquals(dossier, String.join("\n", expected), years(dossier).entrySet().stream().filter(year -> year.getKey().intValue() < NEXT_YEAR - 1)
			.map(year -> year.getKey() + " " + gain(year.getValue()) + " " + (year.getValue().get(1) == null ? year.getValue().get(2) : percent(year.getValue())))
			.collect(Collectors.joining("\n")));
	}

	/** The year of the sales. Its return, and for what is still there its gain, depend on whether it is over. */
	private void assertLastYear(String dossier, String gain, String note) {
		List<?> year = years(dossier).get(Integer.valueOf(NEXT_YEAR - 1));
		TestCase.assertEquals(dossier, gain, gain(year));
		if (note != null) {
			TestCase.assertEquals(dossier, note, year.get(2));
		}
	}

	private static String gain(List<?> year) {
		return year.get(0) == null ? "?" : String.format(Locale.ROOT, "%.2f", year.get(0));
	}

	private static String percent(List<?> year) {
		return String.format(Locale.ROOT, "%.1f", Double.valueOf(100 * ((Number) year.get(1)).doubleValue()));
	}

	private Map<Integer, List<?>> years(String dossier) {
		Map<Integer, List<?>> result = new TreeMap<>();
		for (Object row : (List<?>) _household.german("d -> scriniariusYearlyGains($d).map(y -> [$y['year'], $y['gain'], $y['rate'], $y['note']]).toList()", _household.dossier(dossier))) {
			List<?> cells = (List<?>) row;
			result.put(Integer.valueOf(((Number) cells.get(0)).intValue()), cells.subList(1, 4));
		}
		return result;
	}

	/** The accounts the payment of a security on a day is booked on, with their amounts. */
	private String accounts(String security, String day) {
		return ((List<?>) _household.eval("""
			d -> day -> all(`scriniarius:Payment`).filter(p -> dateFormat('yyyy-MM-dd').format($p.get(`scriniarius:Payment#date`)) == $day
			    && !$p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#account`) == $d.get(`scriniarius:Dossier#account`)).isEmpty()).singleElement()
			  .get(`scriniarius:Payment#postings`).map(x -> [$x.get(`scriniarius:Posting#account`).container().get(`scriniarius:Dossier#name`), $x.get(`scriniarius:Posting#amount`)]).toList()""",
			_household.dossier(security), day)).stream().map(row -> String.format(Locale.ROOT, "%s %.2f", ((List<?>) row).toArray())).sorted().collect(Collectors.joining(", "));
	}

}
