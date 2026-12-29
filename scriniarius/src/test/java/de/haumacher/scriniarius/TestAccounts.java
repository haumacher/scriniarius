/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.FilingFixture.*;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Tests the accounts of dossiers and the payments booked on them: entering, assigning and splitting a payment, a payment
 * that goes along with its invoice, and what a script, a user without access or a file manager must not do.
 */
public class TestAccounts extends BasicTestCase {

	private static final String BOOKINGS =
		"payment -> $payment.get(`scriniarius:Payment#postings`).map(p -> [label($p), $p.get(`scriniarius:Posting#amount`)])";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _current;

	private TLObject _repairs;

	private TLObject _groceries;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("accounts-test-anna");
		_ben = account("accounts-test-ben");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Current account", "House / Repairs", "Groceries", "Plain"));
		_current = accountOf("Current account");
		_repairs = accountOf("Repairs");
		_groceries = accountOf("Groceries");
	}

	// Entering, assigning and splitting

	/** Case 1.1: a payment between two accounts changes both. */
	public void testPayment() {
		TLObject payment = pay(80, _repairs);

		assertBookings("Current account -80.00; Repairs 80.00", payment);
		assertState("assigned", 0, payment);
		assertEquals(-80.0, balance(_current));
		assertEquals(80.0, balance(_repairs));
		assertEquals("Hammer Ltd.", change(_anna, "x -> label($x)", payment));
		assertEquals(List.of(), open());
	}

	/** A payment without the other account is open until it is assigned. Of money that came in, the signs are reversed. */
	public void testOpenPayment() {
		TLObject payment = pay(80, null);
		TLObject income = pay(-12.5, null);
		assertBookings("Current account -80.00", payment);
		assertState("open", 80, payment);
		assertState("open", -12.5, income);
		assertEquals(List.of(payment, income), open());

		assign(payment, _repairs);
		assertBookings("Current account -80.00; Repairs 80.00", payment);
		assertEquals(List.of(income), open());

		assign(payment, _groceries);
		assertBookings("Current account -80.00; Groceries 80.00", payment);

		change(_anna, "p -> scriniariusUnassignPayment($p)", payment);
		assertBookings("Current account -80.00", payment);
		assertState("open", 80, payment);
		assertRefused("not assigned", () -> change(_anna, "p -> scriniariusUnassignPayment($p)", payment));
		assertRefused("comes from this account", () -> assign(payment, _current));
		assertRefused("Enter an amount", () -> pay(0, _repairs));
	}

	/** Cases 1.2 to 1.4: the parts of a split have to add up, and the account the money came from keeps its line. */
	public void testSplit() {
		TLObject payment = pay(80, _repairs);
		assertRefused("The difference is 10", () -> split(payment, _repairs, 40, _groceries, 30));
		assertRefused("The difference is -0", () -> split(payment, _repairs, 50, _groceries, 30.01));
		assertBookings("Current account -80.00; Repairs 80.00", payment);

		split(payment, _repairs, 50, _groceries, 30);
		assertBookings("Current account -80.00; Repairs 50.00; Groceries 30.00", payment);
		assertState("assigned", 0, payment);
		assertEquals(-80.0, balance(_current));
		assertEquals(1, lines(_current).size());

		split(payment, _groceries, 79.99, _repairs, 0.01);
		assertBookings("Current account -80.00; Groceries 79.99; Repairs 0.01", payment);

		change(_anna, "p -> to -> scriniariusUndoSplit($p, $to)", payment, _repairs);
		assertBookings("Current account -80.00; Repairs 80.00", payment);
		assertEquals("No posting is left over.", 2.0, eval(root(), "all(`scriniarius:Posting`).size()"));
		assertRefused("not split", () -> change(_anna, "p -> scriniariusUndoSplit($p)", payment));
	}

	/** Amounts are compared in cents, and one with three decimals is refused, also by a direct script. */
	public void testCents() {
		TLObject payment = pay(0.3, null);
		split(payment, _repairs, 0.1, _groceries, 0.2);
		assertState("assigned", 0, payment);
		assertEquals(0.3, eval(_anna, "scriniariusSumOfAmounts([0.1, 0.2])"));

		assertRefused("ERROR_NO_CENTS", () -> pay(1.005, null));
		assertRefused("ERROR_NO_CENTS", () -> split(payment, _repairs, 0.105, _groceries, 0.195));
		assertRefused("ERROR_NO_CENTS", () -> change(_anna,
			"p -> $p.get(`scriniarius:Payment#postings`).firstElement().set(`scriniarius:Posting#amount`, 0.301)", payment));
	}

	/** The state follows the postings, whoever changes them, and is not to be set otherwise. */
	public void testStateFollowsPostings() {
		TLObject payment = pay(80, _repairs);
		change(_anna, "p -> $p.get(`scriniarius:Payment#postings`).lastElement().set(`scriniarius:Posting#amount`, 70)", payment);
		assertState("open", 10, payment);
		assign(payment, _repairs);
		assertBookings("Current account -80.00; Repairs 80.00", payment);

		change(_anna, "p -> $p.set(`scriniarius:Payment#state`, `scriniarius:PaymentState#open`)", payment);
		assertState("assigned", 0, payment);

		change(_anna, "p -> $p.set(`scriniarius:Payment#postings`, [$p.get(`scriniarius:Payment#postings`).firstElement()])", payment);
		assertState("open", 80, payment);
		assertEquals("The posting taken out is gone.", 0.0, balance(_repairs));

		// Made without the functions: the first posting is the account the money came from.
		TLObject direct = (TLObject) change(_anna, """
			from -> to -> {
			  p = new(`scriniarius:Payment`)..set(`scriniarius:Payment#area`, $from.get(`scriniarius:Account#area`))..set(`scriniarius:Payment#date`, today());
			  $p.set(`scriniarius:Payment#postings`, [
			    new(`scriniarius:Posting`, $p)..set(`scriniarius:Posting#account`, $from)..set(`scriniarius:Posting#amount`, -5),
			    new(`scriniarius:Posting`, $p)..set(`scriniarius:Posting#account`, $to)..set(`scriniarius:Posting#amount`, 5)]);
			  $p;
			}""", _current, _repairs);
		assertState("assigned", 0, direct);
		assign(direct, _groceries);
		assertBookings("Current account -5.00; Groceries 5.00", direct);

		assertRefused("ERROR_POSTING_ALONE", () -> change(root(),
			"a -> new(`scriniarius:Posting`)..set(`scriniarius:Posting#account`, $a)..set(`scriniarius:Posting#amount`, 1)", _repairs));
	}

	/** Several payments are assigned at once, or none and the refusal names the payment. */
	public void testSeveralPayments() {
		TLObject first = pay(80, _repairs);
		TLObject second = pay(20, null);
		TLObject third = pay(100, null);
		split(third, _repairs, 60, _groceries, 40);
		TLObject roof = accountOf("Plain");

		String all = "payments -> to -> leaving -> scriniariusAssignPayments($payments, $to, $leaving)";
		assertRefused("is not assigned to the account \"Repairs\"", () -> change(_anna, all, List.of(first, second), roof, _repairs));
		assertRefused("\"Hammer Ltd.\":", () -> change(_anna, all, List.of(first, second), _current, null));
		assertBookings("Current account -80.00; Repairs 80.00", first);

		assertEquals(2.0, change(_anna, all, List.of(first, third), roof, _repairs));
		assertBookings("Current account -80.00; Plain 80.00", first);
		assertBookings("Current account -100.00; Plain 60.00; Groceries 40.00", third);
		assertEquals(0.0, balance(_repairs));
		assertEquals(140.0, balance(roof));
	}

	/** The lines are in the order of the days, those of one day in the order entered, each with the balance after it. */
	public void testLines() {
		pay(80, _repairs, "2026-03-05", null);
		pay(-100, null, "2026-03-01", null);
		pay(0.1, _groceries, "2026-03-05", null);

		assertEquals(List.of("100.00 100.00", "-80.00 20.00", "-0.10 19.90"), lines(_current));
		assertEquals(19.9, balance(_current));
	}

	/** An account is one of its dossier, with one currency that stays once something is booked. */
	public void testAccount() {
		assertRefused("already has an account", () -> change(_anna, "d -> scriniariusAddAccount($d)", dossier("Repairs")));
		assertRefused("ERROR_NO_CURRENCY", () -> change(_anna, "d -> scriniariusAddAccount($d, 'Euro')", dossier("Plain")));
		assertRefused("ERROR_ACCOUNT_ALONE", () -> change(root(),
			"area -> new(`scriniarius:Account`)..set(`scriniarius:Account#area`, $area)..set(`scriniarius:Account#currency`, 'EUR')", _area));

		TLObject dollars = (TLObject) change(_anna, "d -> me -> scriniariusAddAccount($d, 'USD', true, [$me])", dossier("Plain"), _anna);
		assertEquals(List.of("USD", true, _area), eval(_anna,
			"a -> [$a.get(`scriniarius:Account#currency`), $a.get(`scriniarius:Account#hasBalance`), $a.get(`scriniarius:Account#area`)]", dollars));
		assertRefused("ERROR_CURRENCIES", () -> pay(1, dollars));

		change(_anna, "a -> $a.set(`scriniarius:Account#currency`, 'EUR')", dollars);
		pay(1, dollars);
		assertRefused("ERROR_CURRENCY_FIXED", () -> change(_anna, "a -> $a.set(`scriniarius:Account#currency`, 'USD')", dollars));
	}

	// Areas

	/** Case 1.6: nothing of a payment belongs to another area, also if a script writes the postings. */
	public void testNothingAcrossAreas() {
		TLObject shared = area();
		dossiers(shared, List.of("Elsewhere"));
		TLObject elsewhere = accountOf("Elsewhere");
		TLObject payment = pay(80, _repairs);

		assertRefused("ERROR_OTHER_AREA", () -> pay(80, elsewhere));
		assertRefused("another area", () -> assign(payment, elsewhere));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna,
			"p -> to -> $p.get(`scriniarius:Payment#postings`).lastElement().set(`scriniarius:Posting#account`, $to)", payment, elsewhere));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna,
			"p -> to -> $p.add(`scriniarius:Payment#postings`, scriniariusNewPosting($p, $to, 1, true))", payment, elsewhere));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, "p -> d -> $p.set(`scriniarius:Payment#dossiers`, [$d])", payment, dossier("Elsewhere")));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, "p -> d -> $p.set(`scriniarius:Payment#invoice`, $d)", payment,
			document(shared, "Foreign", "Elsewhere")));
		assertRefused("ERROR_AREA_FIXED", () -> change(_anna, "p -> area -> $p.set(`scriniarius:Payment#area`, $area)", payment, shared));
		assertRefused("ERROR_AREA_FIXED", () -> change(_anna, "a -> area -> $a.set(`scriniarius:Account#area`, $area)", _repairs, shared));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna,
			"d -> a -> $d.set(`scriniarius:Dossier#account`, $a)", dossier("Elsewhere"), _repairs));
		assertBookings("Current account -80.00; Repairs 80.00", payment);
	}

	/** Case 1.7: who has no access to the area sees neither its accounts nor its payments, and changes none. */
	public void testNoAccess() {
		TLObject payment = pay(80, null);
		for (String type : List.of("Account", "Payment", "Posting")) {
			String count = "all(`scriniarius:" + type + "`).size()";
			assertEquals(type, 0.0, eval(_ben, count));
			assertTrue(type, ((Number) eval(_anna, count)).intValue() > 0);
		}
		assertNull(eval(_ben, "a -> scriniariusAccountBalance($a)", _current));
		assertEquals(List.of(), eval(_ben, "a -> scriniariusAccountLines($a)", _current));
		assertEquals(List.of(), eval(_ben, "a -> scriniariusOpenPayments($a)", _area));
		assertRefused(null, () -> eval(_ben, "p -> $p.get(`scriniarius:Payment#payee`)", payment));
		assertRefused(null, () -> change(_ben, "p -> a -> scriniariusAssignPayment($p, $a)", payment, _repairs));
		assertRefused(null, () -> change(_ben, "a -> scriniariusAddPayment(from: $a, amount: 1, date: today())", _current));
		assertRefused(null, () -> change(_ben, "a -> $a.delete()", _current));
		assertRefused(null, () -> change(_ben, "d -> scriniariusAddAccount($d)", dossier("Plain")));
	}

	// Payments with an invoice

	/** Case 1.5: a dossier is split by moving its invoices. Their payments go along, and the total stays. */
	public void testSplitDossier() {
		dossiers(_area, List.of("House / Repairs / Roof", "House / Repairs / Heating"));
		TLObject tiles = document(_area, "Tiles", "Repairs");
		TLObject boiler = document(_area, "Boiler", "Repairs");
		TLObject forTiles = pay(80, _repairs, "2026-03-05", tiles);
		TLObject forBoiler = pay(120, _repairs, "2026-03-06", boiler);
		TLObject without = pay(7, _repairs);

		change(_anna, "d -> to -> from -> scriniariusAssignAll([$d], $to, [$from])", tiles, dossier("Roof"), dossier("Repairs"));
		move(boiler, "Heating");

		assertBookings("Current account -80.00; Roof 80.00", forTiles);
		assertBookings("Current account -120.00; Heating 120.00", forBoiler);
		assertBookings("Current account -7.00; Repairs 7.00", without);
		assertEquals(List.of(80.0, 120.0, 7.0), List.of(balance(existing("Roof")), balance(existing("Heating")), balance(_repairs)));
		assertEquals(_area, eval(_anna, "a -> $a.get(`scriniarius:Account#area`)", existing("Roof")));

		// To a dossier elsewhere in the tree that has no account, the payment does not go.
		move(tiles, "Plain");
		assertBookings("Current account -80.00", forTiles);
		assertState("open", 80, forTiles);
		assertNull(existing("Plain"));
	}

	/** Two part payments and a refund of one invoice go along with it, there and back, also up to the dossier above. */
	public void testSeveralPaymentsOfInvoice() {
		TLObject invoice = document(_area, "Bill", "Repairs");
		TLObject first = pay(60, _repairs, "2026-03-01", invoice);
		TLObject second = pay(40, _repairs, "2026-03-08", invoice);
		TLObject refund = pay(-15, _repairs, "2026-03-20", invoice);
		TLObject other = pay(7, _repairs);
		TLObject roof = accountOf("Plain");
		assertEquals(92.0, balance(_repairs));

		move(invoice, "Plain");
		assertEquals(85.0, balance(roof));
		assertEquals(7.0, balance(_repairs));
		for (TLObject payment : List.of(first, second, refund, other)) {
			assertState("assigned", 0, payment);
		}
		assertEquals(-92.0, balance(_current));

		move(invoice, "Repairs");
		assertEquals(0.0, balance(roof));
		assertEquals(92.0, balance(_repairs));
		assertEquals(List.of(), open());
	}

	/** Moving a dossier within the tree changes no booking, and a payment stays with its account when a dossier is renamed. */
	public void testMovedDossier() {
		TLObject payment = pay(80, _repairs);
		change(_anna, "d -> to -> $d.set(`scriniarius:Dossier#parent`, $to)", dossier("Repairs"), dossier("Plain"));
		change(_anna, "d -> $d.set(`scriniarius:Dossier#name`, 'Upkeep')", dossier("Repairs"));
		assertBookings("Current account -80.00; Upkeep 80.00", payment);
		assertEquals(80.0, balance(_repairs));
	}

	/** An invoice taken out of its dossier leaves the payment open, and assigning it puts the invoice back into one. */
	public void testInvoiceTakenOut() {
		TLObject invoice = document(_area, "Tiles", "Repairs");
		TLObject payment = pay(80, _repairs, "2026-03-05", invoice);

		change(_anna, "d -> scriniariusTakeOutAll([$d])", invoice);
		assertState("open", 80, payment);
		assertEquals(List.of(), dossiersOf(invoice));

		assign(payment, _groceries);
		assertEquals(List.of("Groceries"), dossiersOf(invoice));
		assertEquals("filed", eval(_anna, "d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", invoice));
	}

	/** An invoice in two dossiers with accounts: the booking stays as long as the invoice is in its dossier. */
	public void testInvoiceInTwoDossiers() {
		TLObject invoice = document(_area, "Tiles", "Repairs");
		TLObject payment = pay(80, _repairs, "2026-03-05", invoice);

		move(invoice, "Repairs", "Groceries");
		assertBookings("Current account -80.00; Repairs 80.00", payment);
		move(invoice, "Groceries");
		assertBookings("Current account -80.00; Groceries 80.00", payment);

		// Which of two new ones is meant is not known.
		accountOf("Plain");
		move(invoice, "Repairs", "Plain");
		assertBookings("Current account -80.00", payment);
	}

	/** Of a split payment, the part in the dossier the invoice leaves goes along. */
	public void testInvoiceOfSplitPayment() {
		TLObject plain = accountOf("Plain");
		TLObject invoice = document(_area, "Tiles", "Repairs");
		TLObject payment = pay(80, _repairs, "2026-03-05", invoice);
		split(payment, _repairs, 50, _groceries, 30);
		assertEquals(List.of("Repairs"), dossiersOf(invoice));

		move(invoice, "Plain");
		assertBookings("Current account -80.00; Plain 50.00; Groceries 30.00", payment);

		// Into the dossier of the other part: the parts become one.
		move(invoice, "Groceries");
		assertBookings("Current account -80.00; Groceries 80.00", payment);
		assertEquals(0.0, balance(plain));
	}

	/** A payment assigned by hand takes its invoice along into the dossier; the invoice stays where it was, too. */
	public void testAssignedPaymentBringsInvoice() {
		TLObject invoice = document(_area, "Tiles", "Repairs");
		TLObject payment = pay(80, _groceries, "2026-03-05", invoice);
		assertEquals(List.of("Groceries", "Repairs"), dossiersOf(invoice));
		assertBookings("Current account -80.00; Groceries 80.00", payment);
	}

	/** An invoice that is deleted or moves to another area leaves the payment as it is booked. */
	public void testInvoiceGone() {
		TLObject invoice = document(_area, "Tiles", "Repairs");
		TLObject payment = pay(80, _repairs, "2026-03-05", invoice);
		change(_anna, "d -> $d.delete()", invoice);
		assertBookings("Current account -80.00; Repairs 80.00", payment);
		assertNull(invoiceOf(payment));

		change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
		TLObject restored = (TLObject) eval(_anna, "all(`scriniarius:Document`).firstElement()");
		assertEquals(List.of("Repairs"), dossiersOf(restored));
		assertBookings("Current account -80.00; Repairs 80.00", payment);

		change(_anna, "p -> d -> $p.set(`scriniarius:Payment#invoice`, $d)", payment, restored);
		change(_anna, "d -> area -> scriniariusMove($d, $area)", restored, area());
		assertNull(invoiceOf(payment));
		assertBookings("Current account -80.00; Repairs 80.00", payment);
		assertState("assigned", 0, payment);
	}

	// Deleting

	/** Case 1.8: the payments of a deleted account become open, and the question before tells how many. */
	public void testDeleteAccount() {
		TLObject payment = pay(80, _repairs);
		TLObject split = pay(100, null);
		split(split, _repairs, 60, _groceries, 40);
		String question = (String) question(dossier("Repairs"));
		assertContains("open then: 2", question);
		assertFalse(question, question.contains("deleted as well"));
		assertContains("open then: 2", (String) question(_repairs));

		change(_anna, "a -> $a.delete()", _repairs);
		assertState("open", 80, payment);
		assertBookings("Current account -100.00; Groceries 40.00", split);
		assertNotNull(dossier("Repairs"));
		assertNull(existing("Repairs"));

		// The rest of the payment is booked on the current account only and would be nothing without it.
		assertContains("deleted as well: 1", (String) question(dossier("Current account")));
		assertContains("open then: 1", (String) question(dossier("Current account")));
		change(_anna, "d -> $d.delete()", dossier("Current account"));
		assertEquals(List.of(split), eval(_anna, "all(`scriniarius:Payment`).toList()"));
		assertBookings("Groceries 40.00", split);
		assertState("open", -40, split);
		assertRefused("nothing would be left", () -> change(_anna, "p -> scriniariusUnassignPayment($p)", split));
		TLObject other = accountOf("Plain");
		assign(split, other);
		assertBookings("Plain -40.00; Groceries 40.00", split);
	}

	/** An account taken out of its dossier is deleted with what is booked on it. */
	public void testAccountTakenOut() {
		TLObject payment = pay(80, _repairs);
		change(_anna, "d -> $d.set(`scriniarius:Dossier#account`, null)", dossier("Repairs"));
		assertState("open", 80, payment);
		assertEquals(2.0, eval(root(), "all(`scriniarius:Account`).size()"));
	}

	/** Deleting all dossiers of an area leaves nothing of its payments, and the area can be deleted. */
	public void testDeleteTree() {
		pay(80, _repairs, "2026-03-05", document(_area, "Tiles", "Repairs"));
		pay(20, null);
		change(_anna, "area -> $area.get(`scriniarius:Area#dossiers`).delete()", _area);
		assertEquals(List.of(0.0, 0.0, 0.0), eval(root(),
			"[all(`scriniarius:Account`).size(), all(`scriniarius:Payment`).size(), all(`scriniarius:Posting`).size()]"));
		change(root(), "area -> { $area.get(`scriniarius:Area#documents`).delete(); $area.delete(); }", _area);
	}

	/** A file manager cannot ask: it does not delete a dossier with payments. */
	public void testFileManagerKeepsPayments() {
		TLObject payment = pay(80, _repairs);
		assertRefused("Payments are booked", () -> deleteFolder("Repairs"));
		change(_anna, "p -> $p.delete()", payment);
		deleteFolder("Repairs");
		assertNull(dossier("Repairs"));
	}

	private void deleteFolder(String name) {
		TLContextManager.inPersonContext(_anna, () -> {
			HistoryUtils.updateSessionRevision();
			WebDavService service = WebDavService.getInstance();
			service.delete(service.resolve(List.of("Home of Anna", "dossiers", "House", name)), service.resolve(List.of("Home of Anna", "dossiers", "House")));
		});
	}

	// Helpers

	private TLObject pay(double amount, TLObject to) {
		return pay(amount, to, "2026-03-07", null);
	}

	private TLObject pay(double amount, TLObject to, String date, TLObject invoice) {
		return (TLObject) change(_anna, """
			from -> to -> amount -> date -> invoice -> scriniariusAddPayment(from: $from, to: $to, amount: $amount,
			  date: dateFormat("yyyy-MM-dd").parse($date), payee: "Hammer Ltd.", purpose: "Nails", invoice: $invoice)""",
			_current, to, amount, date, invoice);
	}

	private Object assign(TLObject payment, TLObject account) {
		return change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", payment, account);
	}

	private Object split(TLObject payment, TLObject first, double amount, TLObject second, double rest) {
		return change(_anna, "p -> parts -> scriniariusSplitPayment($p, $parts)", payment,
			List.of(Map.of("account", first, "amount", amount), Map.of("account", second, "amount", rest)));
	}

	private Object move(TLObject document, String... dossiers) {
		return change(_anna, "d -> to -> $d.set(`scriniarius:Document#dossiers`, $to)", document,
			List.of(dossiers).stream().map(this::dossier).toList());
	}

	private TLObject document(TLObject area, String title, String dossier) {
		return (TLObject) change(root(), """
			area -> title -> dossier -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#writtenTitle`, $title)..set(`scriniarius:Document#dossiers`, [$dossier])
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)""", area, title, dossier(dossier));
	}

	private TLObject dossier(String name) {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).firstElement()", name);
	}

	/** Gives the dossier an account. */
	private TLObject accountOf(String dossier) {
		return (TLObject) change(_anna, "d -> scriniariusAddAccount($d)", dossier(dossier));
	}

	private TLObject existing(String dossier) {
		return (TLObject) eval(root(), "d -> $d.get(`scriniarius:Dossier#account`)", dossier(dossier));
	}

	private Object dossiersOf(TLObject document) {
		return eval(root(), "d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).toList().sort()", document);
	}

	private Object invoiceOf(TLObject payment) {
		return eval(root(), "p -> $p.get(`scriniarius:Payment#invoice`)", payment);
	}

	private Object balance(TLObject account) {
		return eval(_anna, "a -> scriniariusAccountBalance($a)", account);
	}

	private List<?> lines(TLObject account) {
		return ((List<?>) eval(_anna, "a -> scriniariusAccountLines($a).map(l -> [$l['amount'], $l['balance']])", account)).stream()
			.map(line -> String.format(Locale.ROOT, "%.2f %.2f", ((List<?>) line).toArray())).toList();
	}

	private Object open() {
		return eval(_anna, "area -> scriniariusOpenPayments($area)", _area);
	}

	private Object question(TLObject object) {
		return TLContextManager.inPersonContext(_anna, () -> {
			TLContext.getContext().setCurrentLocale(Locale.ENGLISH);
			return evalHere("x -> scriniariusDeleteQuestion($x)", object);
		});
	}

	private void assertBookings(String expected, TLObject payment) {
		assertEquals(expected, ((List<?>) eval(_anna, BOOKINGS, payment)).stream()
			.map(posting -> String.format(Locale.ROOT, "%s %.2f", ((List<?>) posting).toArray())).collect(Collectors.joining("; ")));
	}

	private void assertState(String state, double open, TLObject payment) {
		assertEquals(List.of(state, open), eval(_anna,
			"p -> [$p.get(`scriniarius:Payment#state`).get(`tl.model:TLClassifier#name`), $p.get(`scriniarius:Payment#openAmount`)]", payment));
	}

	/** Checks that the change is refused for the given reason: a part of the English message or of its key. */
	private static void assertRefused(String reason, Runnable change) {
		try {
			change.run();
		} catch (RuntimeException ex) {
			StringBuilder text = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				text.append(cause).append('\n');
				if (cause instanceof TopLogicException failure && failure.getDetails() != null) {
					text.append(failure.getDetails()).append('\n');
				}
				if (cause instanceof I18NFailure failure) {
					text.append(Resources.getInstance("en").getString(failure.getErrorKey())).append('\n');
				}
			}
			if (reason != null) {
				assertContains(reason, text.toString());
			}
			return;
		}
		fail("Not refused.");
	}

	/** The tests on the services of the filing and the file access. */
	public static Test suite() {
		return FilingFixture.suite(TestAccounts.class, WebDavService.Module.INSTANCE);
	}

}
