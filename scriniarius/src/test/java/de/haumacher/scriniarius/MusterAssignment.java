/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import junit.framework.TestCase;

import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.MusterHousehold.Phase;
import de.haumacher.scriniarius.MusterHousehold.Step;

/**
 * Phase 3 of the Muster household: payments find their accounts and their invoices. The steps are in
 * <code>3-zuordnung/ablauf.md</code>.
 */
final class MusterAssignment implements Phase {

	private static final String FOLDER = "3-zuordnung";

	private static final String BANK = "Familienkonto";

	private static final String GROCERIES = "Lebensmittel";

	private static final String PURCHASES = "Anschaffungen";

	private static final String REPAIRS = "Reparaturen";

	private static final String ROOF = "Dach";

	private static final String HEATING = "Heizung";

	private static final String CASH = "Bargeld";

	private static final String PLANS = "Baupläne";

	private static final String GARDEN = "Garten";

	private static final String ROOFER = "Dachdeckerei Musterziegel GmbH";

	private final MusterHousehold _household;

	/** The two invoices of the electrician. */
	private TLObject _socket;

	private TLObject _lamp;

	MusterAssignment(MusterHousehold household) {
		_household = household;
	}

	@Override
	public String folder() {
		return FOLDER;
	}

	@Override
	public Map<String, Step> cases() {
		Map<String, Step> result = new LinkedHashMap<>();
		result.put("3.1", this::always);
		result.put("3.2", this::notAlways);
		result.put("3.3", this::invoiceFirst);
		result.put("3.4", this::paymentFirst);
		result.put("3.5", this::discount);
		result.put("3.6", this::partPayment);
		result.put("3.7", this::noAccount);
		result.put("3.8", this::twoDossiers);
		result.put("3.9", this::twoMarks);
		result.put("3.10", this::cash);
		result.put("3.11", this::equallyGood);
		return result;
	}

	@Override
	public void prepare() throws Exception {
		TLObject family = _household._family;
		_household.createDossier(family, null, GROCERIES, null, true, false);
		_household.createDossier(family, null, CASH, null, true, false);
		_household.createDossier(family, "Haus", PLANS, null, false, false);
		_household.createDossier(family, "Haus", GARDEN, null, false, false);

		TLObject electrician = correspondent("Elektro Musterstrom");
		_socket = upload("2025-04-15-Rechnung-E-2025-310", REPAIRS);
		_lamp = upload("2025-04-16-Rechnung-E-2025-311", REPAIRS);
		for (TLObject invoice : List.of(_socket, _lamp)) {
			_household.change("d -> c -> $d.set(`scriniarius:Document#correspondent`, $c)", invoice, electrician);
		}
		values(_socket, 89.25, "E-2025-310");
		values(_lamp, 89.25, "E-2025-311");
	}

	private void always() {
		TLObject first = payment("Supermarkt Musterkorb", "2024-12-06");
		TestCase.assertEquals("Supermarkt Musterkorb", _household.eval("p -> d -> scriniariusPayeeQuestion([$p], $d)['text']", first, _household.dossier(GROCERIES)));
		_household.change("p -> d -> { scriniariusMovePayments([$p], $d, null); scriniariusLearnPayee($d, 'Supermarkt Musterkorb'); }", first, _household.dossier(GROCERIES));
		_household.assertBalance(GROCERIES, 598.15);
		assertPayments(25);
	}

	private void notAlways() {
		for (String day : List.of("2025-01-08", "2025-03-19")) {
			TLObject payment = payment("Versandhaus Musterpaket", day);
			TestCase.assertEquals("Asked each time.", "Versandhaus Musterpaket",
				_household.eval("p -> d -> scriniariusPayeeQuestion([$p], $d)['text']", payment, _household.dossier(PURCHASES)));
			assign(payment, PURCHASES);
		}
		_household.assertBalance(PURCHASES, 124.89);
		assertPayments(23);
	}

	private void invoiceFirst() throws Exception {
		TLObject invoice = invoice("2025-04-02-Rechnung-D-2025-044", ROOF, 297.5, "D-2025-044");
		assertState("Offen", invoice);
		statement("girokonto-2025-04.pdf");
		assertState("Bezahlt am 11.04.2025", invoice);
		_household.assertBalance(BANK, 5426.16);
		_household.assertBalance(ROOF, 773.5);
		_household.assertBalance(GROCERIES, 759.9);
		assertPayments(33);
	}

	private void paymentFirst() throws Exception {
		TLObject invoice = invoice("2025-03-04-Rechnung-D-2025-031", ROOF, 345.1, "D-2025-031");
		assertState("Bezahlt am 12.03.2025", invoice);
		_household.assertBalance(ROOF, 1118.6);
		assertPayments(32);
	}

	private void discount() throws Exception {
		TLObject invoice = upload("2025-04-07-Rechnung-H-25-0188", HEATING);
		_household.change("""
			d -> $d
			  ..set(`scriniarius:Document#amount`, 100)
			  ..set(`scriniarius:Document#invoiceNumber`, "H-25-0188")
			  ..set(`scriniarius:Document#discountPercent`, 2)
			  ..set(`scriniarius:Document#discountUntil`, dateFormat("yyyy-MM-dd").parse("2025-04-17"))""", invoice);
		assertState("Bezahlt am 14.04.2025", invoice);
		_household.assertBalance(HEATING, 312.2);
		assertPayments(31);
	}

	private void partPayment() throws Exception {
		TLObject invoice = invoice("2025-04-10-Rechnung-M-2025-118", REPAIRS, 100, "M-2025-118");
		assertState("Offen", invoice);
		TestCase.assertEquals(Map.of("payment", 30, "paymentDiffers", 1, "noParser", 1), _household.openItems(_household._family));
		TLObject payment = payment("Malerbetrieb Musterpinsel", "2025-04-17");
		TestCase.assertEquals("Die Rechnung lautet auf 100,00 EUR, es fehlen also 40,00 EUR",
			_household.german("p -> toString(scriniariusPaymentInvoices($p)['invoices'][0]['text'])", payment));
		_household.change("p -> i -> scriniariusPayInvoice($p, $i, false)", payment, invoice);
		assertState("Rest offen: 40,00 EUR", invoice);
		_household.assertBalance(REPAIRS, 110);
		assertPayments(30);
	}

	private void noAccount() throws Exception {
		TLObject invoice = invoice("2025-04-09-Rechnung-V-2025-07", PLANS, 595, "V-2025-07");
		assertState("Bezahlt am 16.04.2025", invoice);
		assertPayments(30);
		TestCase.assertEquals(PLANS, _household.eval("p -> scriniariusInvoicePlace($p)['create'].map(d -> $d.get(`scriniarius:Dossier#name`)).join(', ')",
			payment("Vermessungsbüro Musterpunkt", "2025-04-16")));
		_household.change("i -> d -> scriniariusAssignTo($i, $d, [], [], false)", invoice, _household.dossier(REPAIRS));
		_household.assertBalance(REPAIRS, 705);
		assertPayments(29);
	}

	private void twoDossiers() throws Exception {
		TLObject invoice = upload("2025-04-14-Rechnung-D-2025-052", ROOF);
		_household.change("i -> d -> scriniariusAssignTo($i, $d, [], [], false)", invoice, _household.dossier(GARDEN));
		values(invoice, 238, "D-2025-052");
		assertState("Bezahlt am 22.04.2025", invoice);
		TestCase.assertEquals(List.of(invoice), _household.eval("d -> $d.get(`scriniarius:Dossier#documents`).toList()", _household.dossier(GARDEN)));
		_household.assertBalance(ROOF, 1356.6);
		assertPayments(28);
	}

	private void twoMarks() throws Exception {
		TLObject roofer = correspondent(ROOFER);
		for (String dossier : List.of(REPAIRS, ROOF)) {
			_household.change("""
				d -> c -> $d.add(`scriniarius:Dossier#marks`, new(`scriniarius:Mark`, $d)..set(`scriniarius:Mark#correspondent`, $c))""",
				_household.dossier(dossier), roofer);
		}
		assertPayments(28);
		statement("girokonto-2025-05.pdf");
		_household.assertBalance(BANK, 6379.41);
		_household.assertBalance(ROOF, 1506.6);
		_household.assertBalance(REPAIRS, 745);
		_household.assertBalance(GROCERIES, 906.65);
		TestCase.assertEquals("Automatisch zugeordnet: Dach, wegen Dachdeckerei Musterziegel GmbH",
			_household.german("p -> toString(scriniariusAssignedBecause($p))", payment(ROOFER, "2025-05-13")));
		assertPayments(33);
	}

	private void cash() throws Exception {
		assign(payment("Geldautomat Musterplatz", "2025-02-13"), CASH);
		_household.assertBalance(CASH, 200);
		assertPayments(32);

		TLObject invoice = invoice("2025-04-08-Rechnung-S-2025-90", HEATING, 45, "S-2025-90");
		TestCase.assertNull(_household.eval("i -> scriniariusLastCashAccount($i)", invoice));
		_household.change("""
			i -> d -> scriniariusPayInCash($i, $d.get(`scriniarius:Dossier#account`), scriniariusInvoiceState($i)["rest"], dateFormat("yyyy-MM-dd").parse("2025-04-10"))""",
			invoice, _household.dossier(CASH));
		assertState("Bezahlt am 10.04.2025", invoice);
		_household.assertBalance(CASH, 155);
		_household.assertBalance(HEATING, 357.2);
		assertPayments(32);
	}

	private void equallyGood() {
		TLObject payment = payment("Elektro Musterstrom", "2025-04-24");
		TestCase.assertEquals("Mehrere Rechnungen passen. Zu welcher gehört die Zahlung?", _household.german("p -> toString(scriniariusPaymentInvoices($p)['message'])", payment));
		TestCase.assertEquals("[Rechnung-E-2025-310, Rechnung-E-2025-311]",
			String.valueOf(_household.eval("p -> scriniariusPaymentInvoices($p)['invoices'].map(e -> label($e['invoice'])).sort()", payment)));
		_household.change("p -> i -> scriniariusPayInvoice($p, $i)", payment, _socket);
		assertState("Bezahlt am 24.04.2025", _socket);
		assertState("Offen", _lamp);
		_household.assertBalance(REPAIRS, 834.25);
		assertPayments(31);
	}

	private TLObject payment(String payee, String day) {
		return (TLObject) _household.eval("""
			payee -> day -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#payee`) == $payee
			  && dateFormat("yyyy-MM-dd").format($p.get(`scriniarius:Payment#date`)) == $day).singleElement()""", payee, day);
	}

	/** <i>Assign to an account</i>, without <i>Yes, always</i>. */
	private void assign(TLObject payment, String dossier) {
		_household.change("p -> d -> scriniariusMovePayments([$p], $d, null)", payment, _household.dossier(dossier));
	}

	private TLObject upload(String file, String dossier) throws Exception {
		return _household.upload(FOLDER + "/" + file + ".pdf", dossier, file.substring("2025-04-02-".length()));
	}

	/** <i>Upload</i> into a dossier, and what a person enters of the invoice. */
	private TLObject invoice(String file, String dossier, double amount, String number) throws Exception {
		TLObject result = upload(file, dossier);
		values(result, amount, number);
		return result;
	}

	private void values(TLObject invoice, double amount, String number) {
		_household.change("d -> amount -> number -> $d..set(`scriniarius:Document#amount`, $amount)..set(`scriniarius:Document#invoiceNumber`, $number)",
			invoice, amount, number);
	}

	private TLObject correspondent(String name) {
		return (TLObject) _household.change("""
			area -> name -> new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $name)""",
			_household._family, name);
	}

	private void statement(String file) throws Exception {
		TLObject document = _household.drop(_household._family, null, FOLDER + "/" + file);
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals(BANK, _household.dossiers(document));
	}

	private void assertState(String expected, TLObject invoice) {
		TestCase.assertEquals(expected, _household.german("d -> scriniariusInvoiceStatus($d)", invoice));
	}

	/** The number of open payments of the family. The unknown bank is still open from the phase before. */
	private void assertPayments(int expected) {
		TestCase.assertEquals(new TreeMap<>(Map.of("payment", expected, "noParser", 1)), _household.openItems(_household._family));
	}

}
