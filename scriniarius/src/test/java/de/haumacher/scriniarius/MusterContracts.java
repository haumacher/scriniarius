/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.TreeMap;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.MusterHousehold.Phase;
import de.haumacher.scriniarius.MusterHousehold.Step;

/**
 * Phase 4 of the Muster household: contracts, what they expect, their letters and bills, and the loan. The steps are in
 * <code>4-vertraege/ablauf.md</code>.
 */
final class MusterContracts implements Phase {

	private static final String FOLDER = "4-vertraege";

	private static final String BANK = "Familienkonto";

	private static final String POWER = "Strom";

	private static final String INSURANCES = "Versicherungen";

	private static final String UTILITY = "Stadtwerke Musterstadt";

	private static final String INSURER = "Musterschutz Versicherung AG";

	private static final String LENDER = "Beispielbank Baufinanzierung";

	private static final String NEW_UTILITY = "Ökostrom Musterwind GmbH";

	private static final String OLD_POWER = "Stadtwerke Musterstadt 4711";

	private static final String NEW_POWER = "Ökostrom Musterwind 88120";

	private static final String GARAGE = "Garagenhof Musterring";

	private static final String LOAN = "Beispielbank Baufinanzierung 990088";

	private static final String INTEREST = "Zinsen";

	private static final String TEETH = "Musterschutz ZZ 333";

	private static final String BUILDING = "Musterschutz WG 204";

	private static final String LIABILITY = "Musterschutz PH 118";

	private final MusterHousehold _household;

	MusterContracts(MusterHousehold household) {
		_household = household;
	}

	@Override
	public String folder() {
		return FOLDER;
	}

	@Override
	public Map<String, Step> cases() {
		Map<String, Step> result = new LinkedHashMap<>();
		result.put("4.1", this::policy);
		result.put("4.2", this::collective);
		result.put("4.4", this::yearly);
		result.put("4.5", this::premium);
		result.put("4.12", this::missing);
		result.put("4.10", this::loanAgrees);
		result.put("4.7", this::bill);
		result.put("4.3", this::unclear);
		result.put("4.6", this::newAmount);
		result.put("4.9", this::change);
		result.put("4.11", this::loanDiffers);
		result.put("4.8", this::credit);
		return result;
	}

	@Override
	public void prepare() throws Exception {
		TLObject family = _household._family;
		_household.createDossier(family, "Haus", POWER, null, false, false);
		_household.createDossier(family, null, INSURANCES, null, false, false);
		_household.change("p -> d -> { scriniariusMovePayments([$p], $d, null); scriniariusLearnPayee($d, 'Muster AG'); }", payment("Muster AG", "2025-05-28"),
			_household.dossier("Einkommen"));
		_household.assertBalance("Einkommen", -17500);
		assertOpen(25);

		contract(UTILITY, "2024-12-05", POWER, null, null, null);
		_household.assertBalance(OLD_POWER, 570);
		assertOpen(19);
		contract(GARAGE, "2024-12-16", "Haus", null, null, null);
		_household.assertBalance(GARAGE, 330);
		assertOpen(13);
		contract(LENDER, "2024-12-02", "Haus", 190000.0, "2024-12-31", 3.0);
		// 190,000.00 - 5 x 900.00 + 475.00 + 473.94 + 472.87 + 471.80 + 470.73
		_household.assertBalance(LOAN, -187864.34);
		_household.assertBalance(INTEREST, 2364.34);
		assertOpen(7);
		correspondent(INSURER);
	}

	private void policy() throws Exception {
		TLObject letter = letter("2022-01-03-Versicherungsschein-ZZ-333", INSURANCES, INSURER, "ZZ 333",
			Map.of("regularAmount", 60, "paymentInterval", interval("monthly"), "validFrom", day("2022-01-10")));
		assertOpen(7, "newContract");
		TestCase.assertFalse("Only proposed.", exists(TEETH));
		create(letter, TEETH);
		// It is the only contract so far that the debits name.
		assertOpen(1, "contractDiffers");
		_household.assertBalance(TEETH, 985);
		TestCase.assertEquals("Am 10.12.2024 wurden 160,00 EUR gezahlt. Laut Vertrag waren 60,00 EUR fällig.",
			_household.german("d -> toString(scriniariusContractDifference($d)['text'])", _household.dossier(TEETH)));
		assertDate("2025-06-01", TEETH, "10.06.2025 " + TEETH + " 60,00 Zahlung erwartet");
	}

	private void collective() throws Exception {
		TLObject house = letter("2022-01-03-Versicherungsschein-WG-204", INSURANCES, INSURER, "WG 204",
			Map.of("regularAmount", 100, "paymentInterval", interval("monthly"), "validFrom", day("2022-01-10")));
		assertOpen(1, "contractDiffers", "newContract");
		create(house, BUILDING);
		_household.assertBalance(BUILDING, 500);
		_household.assertBalance(TEETH, 300);
		assertOpen(2);
		TestCase.assertEquals("Zusammen fällig: 160,00 EUR. Gezahlt: 185,00 EUR, also 25,00 EUR mehr. Nennt die Zahlung einen Vertrag, der hier fehlt, legen Sie ihn an, dann zählt er mit.", summary(payment(INSURER, "2025-01-10")));

		create(letter("2022-01-03-Versicherungsschein-PH-118", INSURANCES, INSURER, "PH 118",
			Map.of("regularAmount", 25, "paymentInterval", interval("yearly"), "validFrom", day("2022-01-10"))), LIABILITY);
		assertOpen(1);
		assertParts("2025-01-10", "Musterschutz PH 118 25.00, Musterschutz WG 204 100.00, Musterschutz ZZ 333 60.00");
	}

	private void yearly() {
		assertParts("2025-02-10", "Musterschutz WG 204 100.00, Musterschutz ZZ 333 60.00");
		_household.assertBalance(BUILDING, 600);
		_household.assertBalance(TEETH, 360);
		_household.assertBalance(LIABILITY, 25);
		assertDates("2025-06-01", List.of("02.06.2025 " + LOAN + " 900,00 Zahlung erwartet", "05.06.2025 " + OLD_POWER + " 95,00 Zahlung erwartet",
			"10.06.2025 " + BUILDING + " 100,00 Zahlung erwartet", "10.06.2025 " + TEETH + " 60,00 Zahlung erwartet",
			"16.06.2025 " + GARAGE + " 55,00 Zahlung erwartet", "10.01.2026 " + LIABILITY + " 25,00 Zahlung erwartet"));
	}

	private void premium() throws Exception {
		statement("2025-06");
		_household.assertBalance(BANK, 6534.16);
		_household.assertBalance(TEETH, 420);
		assertOpen(2);
		letter("2025-06-12-Beitrag-ZZ-333", TEETH, INSURER, "ZZ 333",
			Map.of("regularAmount", 63, "paymentInterval", interval("monthly"), "validFrom", day("2025-07-01")));
		assertOpen(2, "contractChange");
		assertChange(TEETH, "Neuer Betrag ab 10.07.2025: 63,00 EUR im Monat. Bis dahin 60,00 EUR im Monat.");
		assertOpen(2);
		statement("2025-07");
		_household.assertBalance(BANK, 7663.56);
		assertParts("2025-06-10", "Musterschutz WG 204 100.00, Musterschutz ZZ 333 60.00");
		assertParts("2025-07-10", "Musterschutz WG 204 100.00, Musterschutz ZZ 333 63.00");
		_household.assertBalance(TEETH, 483);
		assertOpen(2);
	}

	private void missing() throws Exception {
		statement("2025-08");
		_household.assertBalance(BANK, 8814.71);
		assertDate("2025-10-01", GARAGE, "16.09.2025 " + GARAGE + " 55,00 Zahlung erwartet");
		statement("2025-09");
		_household.assertBalance(BANK, 10006.26);
		assertDate("2025-10-01", GARAGE, "16.09.2025 " + GARAGE + " 55,00 Zahlung ausgeblieben");
		_household.assertBalance(GARAGE, 495);
		assertOpen(2);
		statement("2025-10");
		_household.assertBalance(BANK, 11077.61);
		assertDate("2025-11-01", GARAGE, "16.11.2025 " + GARAGE + " 55,00 Zahlung erwartet");
		_household.assertBalance(GARAGE, 605);
		assertOpen(2);
	}

	private void loanAgrees() throws Exception {
		statement("2025-11");
		statement("2025-12");
		_household.assertBalance(BANK, 13294.71);
		_household.assertBalance(LOAN, -184829.29);
		_household.assertBalance(INTEREST, 5629.29);
		TestCase.assertEquals("2025: 5629.29, calculated 5629.29", years());
		TLObject statement = letter("2026-01-05-Jahresauszug-990088", LOAN, LENDER, "990088",
			Map.of("loanInterest", 5629.29, "remainingDebt", 184829.29, "period", "2025"));
		assertStatement("Zinsen und Restschuld stimmen mit der Berechnung überein. Die Zinsen sind gebucht.", statement);
		TestCase.assertEquals("2025: 5629.29, calculated 0", years());
		_household.assertBalance(LOAN, -184829.29);
		_household.assertBalance(INTEREST, 5629.29);
		assertOpen(2);
	}

	private void bill() throws Exception {
		TLObject bill = letter("2026-01-14-Jahresrechnung-4711", OLD_POWER, UTILITY, "4711",
			Map.of("invoiceTotal", 1200, "amount", 60, "period", "2025", "invoiceNumber", "SW-2026-0417"));
		assertAdvances("Abschläge 1.140,00 EUR, stimmt", bill);
		assertState("Offen", bill);
		TestCase.assertEquals(60.0, ((Number) _household.eval("d -> scriniariusInvoiceState($d)['rest']", bill)).doubleValue(), 0.0);
		assertOpen(2);
		statement("2026-01");
		_household.assertBalance(BANK, 14347.46);
		assertState("Bezahlt am 26.01.2026", bill);
		_household.assertBalance(OLD_POWER, 1390);
		assertOpen(3);
	}

	private void unclear() {
		TLObject payment = payment(INSURER, "2026-01-12");
		TestCase.assertEquals("Zusammen fällig: 188,00 EUR. Gezahlt: 190,00 EUR, also 2,00 EUR mehr. Nennt die Zahlung einen Vertrag, der hier fehlt, legen Sie ihn an, dann zählt er mit.", summary(payment));
		TestCase.assertEquals("[" + LIABILITY + " 25, " + BUILDING + " 100, " + TEETH + " 63]",
			String.valueOf(_household.eval("p -> scriniariusPaymentContracts($p)['contracts'].map(c -> label($c['dossier']) + ' ' + $c['amount'])", payment)));
		_household.change("p -> parts -> scriniariusSplitPayment($p, $parts)", payment, List.of(part(LIABILITY, 27), part(BUILDING, 100), part(TEETH, 63)));
		assertOpen(2, "contractDiffers");
		assertDifference(LIABILITY, "Am 12.01.2026 wurden 27,00 EUR gezahlt. Fällig waren am 10.01.2026 laut Vertrag 25,00 EUR.");
		assertOpen(2);
		_household.assertBalance(LIABILITY, 52);
		_household.assertBalance(BUILDING, 1400);
		_household.assertBalance(TEETH, 861);
	}

	private void newAmount() throws Exception {
		statement("2026-02");
		_household.assertBalance(BANK, 15470.61);
		_household.assertBalance(OLD_POWER, 1492);
		assertOpen(2, "contractDiffers");
		assertDifference(OLD_POWER, "Am 05.02.2026 wurden 102,00 EUR gezahlt. Laut Vertrag waren 95,00 EUR fällig.");
		assertOpen(2);
	}

	private void change() throws Exception {
		letter("2026-02-20-Kuendigung-4711", OLD_POWER, UTILITY, "4711", Map.of("contractEnd", day("2026-03-31")));
		assertOpen(2, "contractChange");
		assertChange(OLD_POWER, "Endet am 31.03.2026.");
		assertOpen(2);

		correspondent(NEW_UTILITY);
		TLObject letter = letter("2026-02-24-Vertrag-88120", POWER, NEW_UTILITY, "88120",
			Map.of("regularAmount", 90, "paymentInterval", interval("monthly"), "validFrom", day("2026-04-07")));
		assertOpen(2, "newContract");
		create(letter, NEW_POWER);
		assertOpen(2);

		statement("2026-03");
		_household.assertBalance(BANK, 16595.06);
		_household.assertBalance(OLD_POWER, 1594);
		_household.assertBalance(NEW_POWER, 0);
		TestCase.assertEquals("[" + OLD_POWER + ", " + NEW_POWER + "]", String.valueOf(_household.eval("""
			d -> all(`scriniarius:Dossier`).filter(x -> $x.get(`scriniarius:Dossier#parent`) == $d).map(x -> $x.get(`scriniarius:Dossier#name`)).sort()""",
			_household.dossier(POWER))));
		assertDate("2026-04-01", OLD_POWER);
		assertDate("2026-04-01", NEW_POWER, "07.04.2026 " + NEW_POWER + " 90,00 Zahlung erwartet");
		assertOpen(2);
	}

	private void loanDiffers() throws Exception {
		_household.assertBalance(LOAN, -183512.22);
		TLObject statement = letter("2026-04-10-Zwischenauszug-990088", LOAN, LENDER, "990088",
			Map.of("loanInterest", 1475.37, "remainingDebt", 183604.66, "period", "01/2026–03/2026"));
		assertOpen(2, "loanDiffers");
		TestCase.assertEquals("Zinsen: 1.475,37 EUR laut Bank, 1.382,93 EUR berechnet, Unterschied +92,44 EUR",
			_household.german("d -> scriniariusLoanStatement($d)['interestText']", statement));
		assertStatement("Die Bank nennt etwas anderes als berechnet: Zinsen 1.475,37 EUR statt 1.382,93 EUR, Restschuld 183.604,66 EUR statt 183.512,22 EUR.", statement);
		TestCase.assertEquals("Mit einem Zinssatz von 3,20 % statt 3,00 % würde beides stimmen.",
			_household.german("d -> scriniariusLoanStatement($d)['cause']", statement));
		_household.change("d -> day -> scriniariusAddAmount(dossier: $d, amount: 900, from: $day, rate: 3.2)", _household.dossier(LOAN), day("2026-01-02"));
		assertStatement("Zinsen und Restschuld stimmen mit der Berechnung überein. Die Zinsen sind gebucht.", statement);
		_household.assertBalance(LOAN, -183604.66);
		_household.assertBalance(INTEREST, 7104.66);
		assertOpen(2);
	}

	private void credit() throws Exception {
		TLObject bill = letter("2026-04-16-Schlussrechnung-4711", OLD_POWER, UTILITY, "4711",
			Map.of("invoiceTotal", 275, "amount", 24, "credit", true, "period", "01/2026–03/2026", "invoiceNumber", "SW-2026-0931"));
		assertAdvances("Abschläge 299,00 EUR, stimmt", bill);
		TestCase.assertNull("Nothing to pay.", _household.german("d -> scriniariusInvoiceStatus($d)", bill));
		assertOpen(2);
		statement("2026-04");
		_household.assertBalance(BANK, 17750.71);
		assertState("Erstattet am 28.04.2026", bill);
		// 14 x 95.00 + 60.00 + 2 x 102.00 - 24.00
		_household.assertBalance(OLD_POWER, 1570);
		_household.assertBalance(NEW_POWER, 90);
		TestCase.assertEquals("Stadtwerke Musterstadt · 4711 · 102,00 EUR im Monat · Beendet am 31.03.2026", _household.german(
			"d -> day -> scriniariusContractState($d, $day)['text']", _household.dossier(OLD_POWER), day("2026-05-04")));
		assertOpen(2);
	}

	private String summary(TLObject payment) {
		return (String) _household.german("p -> toString(scriniariusPaymentContracts($p)['summary'])", payment);
	}

	/** On which contracts a debit of the insurer is booked. */
	private void assertParts(String day, String expected) {
		TestCase.assertEquals(expected, ((List<?>) _household.eval("""
			p -> $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#assigned`))
			  .map(x -> [label($x.get(`scriniarius:Posting#account`)), $x.get(`scriniarius:Posting#amount`)]).toList()""", payment(INSURER, day))).stream()
			.map(part -> String.format(Locale.ROOT, "%s %.2f", ((List<?>) part).toArray())).sorted().collect(Collectors.joining(", ")));
	}

	/** <i>Apply</i> at the open item about a changed contract. */
	private void assertChange(String contract, String expected) {
		TestCase.assertEquals(expected, _household.german("d -> scriniariusContractChange($d)['text']", _household.dossier(contract)));
		_household.change("d -> scriniariusTakeContractChange($d)", _household.dossier(contract));
	}

	/** <i>New amount</i> at the open item about a payment that differs. */
	private void assertDifference(String contract, String expected) {
		TestCase.assertEquals(expected, _household.german("d -> toString(scriniariusContractDifference($d)['text'])", _household.dossier(contract)));
		_household.change("d -> scriniariusTakeNewAmount($d, scriniariusContractDifference($d)['payment'])", _household.dossier(contract));
	}

	private void assertStatement(String expected, TLObject statement) {
		TestCase.assertEquals(expected, _household.german("d -> scriniariusLoanStatement($d)['text']", statement));
	}

	private void assertAdvances(String expected, TLObject bill) {
		TestCase.assertEquals(expected, _household.german("d -> scriniariusBillAdvances($d)['text']", bill));
	}

	private void assertState(String expected, TLObject invoice) {
		TestCase.assertEquals(expected, _household.german("d -> scriniariusInvoiceStatus($d)", invoice));
	}

	/** The interest of the loan by year, and how much of it is only calculated. */
	private String years() {
		return ((List<?>) _household.eval("d -> scriniariusLoanYears($d).map(y -> $y['year'] + ': ' + $y['interest'] + ', calculated ' + $y['computed']).toList()",
			_household.dossier(LOAN))).stream().map(String::valueOf).collect(Collectors.joining("; "));
	}

	/** What "Dates" says of all contracts on a day. */
	private void assertDates(String today, List<String> expected) {
		TestCase.assertEquals(String.join("\n", expected), String.join("\n", _household.expectedPayments(today)));
	}

	/** What "Dates" says of one contract on a day. */
	private void assertDate(String today, String contract, String... expected) {
		TestCase.assertEquals(String.join("\n", expected),
			_household.expectedPayments(today).stream().filter(line -> line.contains(contract)).collect(Collectors.joining("\n")));
	}

	/** The open payments of the family, and the other kinds of open items. The unknown bank is still open from phase 2. */
	private void assertOpen(int payments, String... others) {
		Map<String, Integer> expected = new TreeMap<>(Map.of("payment", payments, "noParser", 1));
		for (String kind : others) {
			expected.merge(kind, Integer.valueOf(1), Integer::sum);
		}
		TestCase.assertEquals(expected, _household.openItems(_household._family));
	}

	private Map<String, Object> part(String contract, double amount) {
		return Map.of("account", _household.dossier(contract).tValueByName("account"), "amount", Double.valueOf(amount));
	}

	private boolean exists(String dossier) {
		return ((Boolean) _household.eval("name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).size() > 0", dossier)).booleanValue();
	}

	private Object day(String day) {
		return _household.eval("s -> dateFormat('yyyy-MM-dd').parse($s)", day);
	}

	private Object interval(String name) {
		return _household.eval("`scriniarius:PaymentInterval#" + name + "`");
	}

	/** <i>New contract</i> at an open payment, with what the dialog proposes. */
	private void contract(String payee, String day, String parent, Double debt, String debtDay, Double rate) {
		_household.change("""
			p -> area -> parent -> debt -> debtDay -> rate -> {
			  c = scriniariusContractProposal($p);
			  scriniariusCreateContract(area: $area, parent: $parent, name: $c['name'], partner: $c['partner'], number: $c['number'], amount: $c['amount'],
			    from: $c['date'], payment: $p, debt: $debt, debtDay: $debtDay, rate: $rate);
			}""", payment(payee, day), _household._family, _household.dossier(parent), debt, debtDay == null ? null : day(debtDay), rate);
	}

	/** <i>Create ...</i> at the open item about a letter, with what the dialog proposes. */
	private void create(TLObject letter, String name) {
		TLObject dossier = (TLObject) _household.change("""
			d -> {
			  c = scriniariusLetterContract($d);
			  scriniariusCreateContract(area: $d.get(`scriniarius:Document#area`), parent: $c['parent'], name: $c['name'], partner: $c['partner'], number: $c['number'],
			    amount: $c['amount'], interval: $c['interval'], from: $c['date'], end: $c['end'], document: $d);
			}""", letter);
		_household.change("d -> scriniariusFileForContract($d)", dossier);
		TestCase.assertEquals(name, _household.dossiers(letter));
	}

	/** <i>Upload</i> into a dossier, and what a person enters of the letter. */
	private TLObject letter(String file, String dossier, String partner, String number, Map<String, Object> values) throws Exception {
		TLObject result = _household.upload(FOLDER + "/" + file + ".pdf", dossier, file.substring("2022-01-03-".length()));
		Map<String, Object> all = new LinkedHashMap<>(values);
		all.put("correspondent", _household.eval("""
			area -> name -> all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#area`) == $area && $c.get(`scriniarius:Correspondent#name`) == $name).singleElement()""",
			_household._family, partner));
		all.put("contractNumber", number);
		StringBuilder script = new StringBuilder("d -> v -> $d");
		for (Entry<String, Object> value : all.entrySet()) {
			script.append("..set(`scriniarius:Document#").append(value.getKey()).append("`, $v['").append(value.getKey()).append("'])");
		}
		_household.change(script.toString(), result, all);
		return result;
	}

	private TLObject payment(String payee, String day) {
		return (TLObject) _household.eval("""
			payee -> day -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#payee`) == $payee
			  && dateFormat("yyyy-MM-dd").format($p.get(`scriniarius:Payment#date`)) == $day).singleElement()""", payee, day);
	}

	private void correspondent(String name) {
		_household.change("""
			area -> name -> new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $name)""",
			_household._family, name);
	}

	private void statement(String month) throws Exception {
		TLObject document = _household.drop(_household._family, null, FOLDER + "/girokonto-" + month + ".pdf");
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals(BANK, _household.dossiers(document));
	}

}
