/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.FilingFixture.*;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.layout.view.channel.ObservingChannel;
import com.top_logic.layout.view.channel.ViewChannel;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;

/**
 * Tests what the pages for accounts and payments compute: the lines of a dossier, the dialog that splits a payment, the
 * choices, and why something is not possible. The rules of the model are tested by {@link TestAccounts}.
 */
public class TestPayments extends BasicTestCase {

	private Person _anna;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("payments-test-anna");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Current account", "House / Repairs", "Groceries", "Plain"));
		for (String name : List.of("Current account", "Repairs", "Groceries")) {
			change(_anna, "d -> scriniariusAddAccount($d)", dossier(name));
		}
	}

	// The lines of a dossier

	/** The last payment comes first, and each line has the balance after it, also if payments are entered out of order. */
	public void testLines() {
		pay(80, "Repairs", "2026-03-14");
		pay(20, null, "2026-03-02");
		pay(-100.5, "Groceries", "2026-03-10");
		pay(5, null, "2026-03-14");

		assertLines("Current account", "2026-03-14 -5.00 -4.50 [] open", "2026-03-14 -80.00 0.50 [Repairs]",
			"2026-03-10 100.50 80.50 [Groceries]", "2026-03-02 -20.00 -20.00 [] open");
		assertLines("Repairs", "2026-03-14 80.00 80.00 [Current account]");
		assertLines("Plain");
		assertLines("House");
	}

	/** Part of a split payment is shown with the whole amount, the account the money came from keeps its one line. */
	public void testSplitLines() {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		split(payment, "Repairs", 50.0, "Groceries", 30.0);

		assertLines("Repairs", "2026-03-14 50.00 of 80.00 50.00 [Current account, Groceries]");
		assertLines("Groceries", "2026-03-14 30.00 of 80.00 30.00 [Current account, Repairs]");
		assertLines("Current account", "2026-03-14 -80.00 -80.00 [Repairs, Groceries]");

		change(_anna, "d -> $d.get(`scriniarius:Dossier#account`).delete()", dossier("Groceries"));
		assertLines("Repairs", "2026-03-14 50.00 of 80.00 50.00 [Current account] open");
	}

	/** A payment that is only in a dossier has its whole amount there, but does not change the balance. */
	public void testLinesWithoutBooking() {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		pay(7, "Groceries", "2026-03-15");
		move("Plain", null, payment);
		assertLines("Plain", "2026-03-14 80.00 - [Current account, Repairs]");

		change(_anna, "p -> d -> $p.add(`scriniarius:Payment#dossiers`, $d)", payment, dossier("Groceries"));
		assertLines("Groceries", "2026-03-15 7.00 7.00 [Current account]", "2026-03-14 80.00 - [Current account, Repairs]");
	}

	/** A transfer between two bank accounts, of which a part is a fee, and what remains of it when either one is deleted. */
	public void testTransfer() {
		addAccount("Plain");
		TLObject transfer = pay(500, "Plain", "2026-04-01");
		TLObject back = pay(-200, "Plain", "2026-04-02");
		split(transfer, "Plain", 498.5, "Groceries", 1.5);
		assertLines("Current account", "2026-04-02 200.00 -300.00 [Plain]", "2026-04-01 -500.00 -500.00 [Plain, Groceries]");
		assertLines("Plain", "2026-04-02 -200.00 298.50 [Current account]", "2026-04-01 498.50 of 500.00 498.50 [Current account, Groceries]");

		// Put into the dossier it is booked on, a payment still has one line with its booked amount.
		change(_anna, "p -> d -> $p.add(`scriniarius:Payment#dossiers`, $d)", transfer, dossier("Plain"));
		assertLines("Plain", "2026-04-02 -200.00 298.50 [Current account]", "2026-04-01 498.50 of 500.00 498.50 [Current account, Groceries]");

		change(_anna, "d -> $d.get(`scriniarius:Dossier#account`).delete()", dossier("Current account"));
		assertLines("Plain", "2026-04-02 -200.00 298.50 [] open", "2026-04-01 498.50 of 500.00 498.50 [Groceries] open");
		amount(back, 210.0, true);
		assertBookings("Plain -210.00", back);
	}

	/** Who has no access to the area gets no lines. */
	public void testNoAccess() {
		pay(80, "Repairs", "2026-03-14");
		Person ben = account("payments-test-ben");
		assertEquals(List.of(), eval(ben, "d -> scriniariusPaymentLines($d)", dossier("Repairs")));
		assertEquals(List.of(), eval(_anna, "scriniariusPaymentLines(null)"));
	}

	// Putting into a dossier and taking out

	/** On the page of an account, only the part on it moves; on that of the source, the whole payment. */
	public void testMove() {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		split(payment, "Repairs", 50.0, "Groceries", 30.0);
		addAccount("House");

		assertNull(splitsLost("Repairs", payment));
		move("House", "Repairs", payment);
		assertBookings("Current account -80.00; House 50.00; Groceries 30.00", payment);

		assertContains("lose their split: 1", splitsLost("Current account", payment));
		move("Repairs", "Current account", payment);
		assertBookings("Current account -80.00; Repairs 80.00", payment);
		assertNull(splitsLost("Current account", payment));
	}

	/** All payments move or none, and the reason names the one that cannot. */
	public void testMoveRefused() {
		TLObject first = pay(80, "Repairs", "2026-03-14");
		TLObject second = pay(20, null, "2026-03-15");
		assertEquals("Choose an account.", moveRefusal(null, null, first));
		assertContains("Select payments", moveRefusal("Repairs", null));
		assertContains("comes from this account", moveRefusal("Current account", null, second));
		assertEquals("The payment is assigned to this account already.", moveRefusal("Repairs", "Current account", first));
		assertContains("\"Hammer Ltd.\": The payment is assigned", moveRefusal("Repairs", "Current account", second, first));
		assertNull(moveRefusal("Groceries", "Current account", first, second));

		move("Plain", null, first);
		assertContains("in this dossier already", moveRefusal("Plain", null, first));

		TLObject other = area("Other", _anna);
		dossiers(other, List.of("Elsewhere", "Elsewhere account"));
		addAccount("Elsewhere account");
		assertContains("another area", moveRefusal("Elsewhere", null, first));
		assertContains("another area", moveRefusal("Elsewhere account", null, first));
	}

	/** On the page of an account, its part is open again and the others stay. */
	public void testRelease() {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		split(payment, "Repairs", 50.0, "Groceries", 30.0);
		move("Plain", null, payment);

		release("Repairs", payment);
		assertBookings("Current account -80.00; Groceries 30.00", payment);
		release("Plain", payment);
		assertLines("Plain");
		assertBookings("Current account -80.00; Groceries 30.00", payment);

		release("Current account", payment);
		assertBookings("Current account -80.00", payment);
		assertContains("not assigned", releaseRefusal("Current account", payment));

		move("Repairs", "Current account", payment);
		change(_anna, "d -> $d.get(`scriniarius:Dossier#account`).delete()", dossier("Current account"));
		assertContains("nothing would be left", releaseRefusal("Repairs", payment));
	}

	// The dialog that splits a payment

	/** Cases 1.2 to 1.4 in the dialog. */
	public void testSplitDialog() {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		Object rows = eval(_anna, "p -> scriniariusSplitRows($p)", payment);
		assertRows("1 Repairs 80.0", rows);
		assertRest(0.0, null, rows, 80);

		rows = set(rows, 1, "amount", 50.0);
		assertRest(30.0, "30.00 are left", rows, 80);
		rows = eval(_anna, "rows -> scriniariusSplitAdd($rows, 80)", rows);
		assertRows("1 Repairs 50.0; 2 null 30.0", rows);
		assertRest(0.0, "Choose an account in each row", rows, 80);
		rows = set(rows, 2, "dossier", dossier("Groceries"));
		assertRest(0.0, null, rows, 80);

		// Case 1.3
		rows = set(rows, 2, "amount", 20.0);
		assertRest(10.0, "10.00 are left", rows, 80);
		Object incomplete = rows;
		TestAccounts.assertRefused("left to assign", () -> apply(payment, incomplete));
		assertRest(-0.01, "0.01 more", set(rows, 2, "amount", 30.01), 80);
		assertRest(null, "two decimals", set(rows, 2, "amount", 30.001), 80);
		assertRest(30.0, "left to assign", set(rows, 2, "amount", null), 80);
		assertRest(0.0, "an amount in each row", set(set(rows, 1, "amount", 80.0), 2, "amount", null), 80);

		apply(payment, set(rows, 2, "amount", 30.0));
		assertBookings("Current account -80.00; Repairs 50.00; Groceries 30.00", payment);

		// Case 1.4: the row that is left has the whole amount again.
		rows = eval(_anna, "p -> scriniariusSplitRows($p)", payment);
		assertRows("1 Repairs 50.0; 2 Groceries 30.0", rows);
		rows = eval(_anna, "rows -> scriniariusSplitRemove($rows, 2, 80)", rows);
		assertRows("1 Repairs 80.0", rows);
		assertRows("The only row stays.", "1 Repairs 80.0", eval(_anna, "rows -> scriniariusSplitRemove($rows, 1, 80)", rows));
		apply(payment, rows);
		assertBookings("Current account -80.00; Repairs 80.00", payment);
	}

	/** The amounts of cents add up, and a further row has no amount if nothing is left. */
	public void testSplitCents() {
		TLObject payment = pay(0.3, null, "2026-03-14");
		Object rows = eval(_anna, "p -> scriniariusSplitRows($p)", payment);
		assertRows("1 null 0.3", rows);
		assertRows("1 null 0.3; 2 null null", eval(_anna, "rows -> scriniariusSplitAdd($rows, 0.3)", rows));
		rows = eval(_anna, "rows -> scriniariusSplitAdd(scriniariusSplitChange($rows, 1, 'amount', 0.1), 0.3)", rows);
		assertRows("1 null 0.1; 2 null 0.2", rows);
		rows = eval(_anna, "rows -> scriniariusSplitAdd(scriniariusSplitRemove(scriniariusSplitAdd($rows, 0.3), 1, 0.3), 0.3)", rows);
		assertRows("The numbers of the rows stay different.", "2 null 0.2; 3 null null; 4 null 0.1", rows);
	}

	/** Money that came in is split without signs, too, and a part may be a deduction. */
	public void testSplitReceived() {
		TLObject payment = pay(-80, "Repairs", "2026-03-14");
		Object rows = eval(_anna, "p -> scriniariusSplitRows($p)", payment);
		assertRows("1 Repairs 80.0", rows);
		rows = eval(_anna, "rows -> d -> scriniariusSplitChange(scriniariusSplitAdd(scriniariusSplitChange($rows, 1, 'amount', 100), 80), 2, 'dossier', $d)",
			rows, dossier("Groceries"));
		assertRows("1 Repairs 100.0; 2 Groceries -20.0", rows);
		apply(payment, rows);
		assertBookings("Current account 80.00; Repairs -100.00; Groceries 20.00", payment);
		assertRows("1 Repairs 100.0; 2 Groceries -20.0", eval(_anna, "p -> scriniariusSplitRows($p)", payment));
	}

	/** What is typed into a row of the dialog is in the list of the rows at once, with what is left to assign. */
	public void testSplitViews() throws Exception {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		ViewContext dialog = TestSubDossiers.context();
		inContext(() -> {
			TestSubDossiers.open(dialog, "split-payment");
			channel(dialog, "payment").set(payment);
			assertRows("1 Repairs 80.0", channel(dialog, "rows").get());

			ViewContext row = TestSubDossiers.context();
			for (String name : List.of("rows", "total", "choices")) {
				row.registerChannel(name, channel(dialog, name));
			}
			TestSubDossiers.open(row, "split-row");
			channel(row, "id").set(1);
			assertEquals(dossier("Repairs"), channel(row, "dossier").get());
			channel(row, "amount").set(50.0);
			assertRows("1 Repairs 50.0", channel(dialog, "rows").get());
			assertEquals(30.0, channel(dialog, "rest").get());
			assertContains("left to assign", text(channel(dialog, "problem").get()));
			assertEquals("Without the account the money came from.", List.of("Groceries", "Repairs"), names(channel(dialog, "choices").get()));
			return null;
		});
	}

	// Amounts and choices

	/** The amount of a payment is corrected on both accounts. Parts of a split stay, and the difference is open. */
	public void testChangeAmount() {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		amount(payment, 8.8, false);
		assertBookings("Current account -8.80; Repairs 8.80", payment);
		amount(payment, 80.0, true);
		assertBookings("Current account 80.00; Repairs -80.00", payment);
		amount(payment, 80.0, false);

		split(payment, "Repairs", 50.0, "Groceries", 30.0);
		amount(payment, 90.0, false);
		assertBookings("Current account -90.00; Repairs 50.00; Groceries 30.00", payment);
		assertEquals(10.0, eval(_anna, "p -> scriniariusOpenAmount($p)", payment));

		TLObject open = pay(5, null, "2026-03-15");
		amount(open, 6.0, false);
		assertBookings("Current account -6.00", open);
		TestAccounts.assertRefused("above zero", () -> amount(open, -6.0, false));
		TestAccounts.assertRefused("Enter an amount", () -> amount(open, null, false));

		change(_anna, "d -> $d.get(`scriniarius:Dossier#account`).delete()", dossier("Current account"));
		TestAccounts.assertRefused("only the parts tell", () -> amount(payment, 70.0, false));
	}

	/** The choices are of the area only, and what is offered as invoice is not all of its documents. */
	public void testChoices() {
		TLObject other = area("Other", _anna);
		dossiers(other, List.of("Elsewhere"));
		addAccount("Elsewhere");
		assertEquals(List.of("Current account", "Groceries", "Repairs"), names(eval(_anna, "area -> scriniariusAccountDossiers($area)", _area)));
		assertEquals(List.of("Elsewhere"), names(eval(_anna, "area -> scriniariusAccountDossiers($area)", other)));

		TLObject recent = document(_area, "Recent", "Plain", "0");
		TLObject old = document(_area, "Old", "Plain", "24");
		TLObject oldInvoice = document(_area, "Old invoice", "Repairs", "24");
		document(other, "Foreign", "Elsewhere", "0");
		String choices = "area -> d -> scriniariusInvoiceChoices($area, [$d])";
		assertEquals(List.of(recent), eval(_anna, choices, _area, null));
		assertEquals(Set.of(recent, oldInvoice), Set.copyOf((Collection<?>) eval(_anna, choices, _area, dossier("Repairs"))));
		assertFalse(((Collection<?>) eval(_anna, choices, _area, dossier("Repairs"))).contains(old));
	}

	/** The check box "With account" of a dossier. */
	public void testSetAccount() {
		String script = "d -> with -> scriniariusSetAccount($d, $with, 'CHF', true, [])";
		change(_anna, script, dossier("Plain"), true);
		assertEquals(List.of("CHF", true), eval(_anna,
			"d -> [$d.get(`scriniarius:Dossier#account`).get(`scriniarius:Account#currency`), $d.get(`scriniarius:Dossier#account`).get(`scriniarius:Account#hasBalance`)]",
			dossier("Plain")));
		Object account = eval(_anna, "d -> $d.get(`scriniarius:Dossier#account`)", dossier("Plain"));
		change(_anna, script, dossier("Plain"), true);
		assertEquals(account, eval(_anna, "d -> $d.get(`scriniarius:Dossier#account`)", dossier("Plain")));
		change(_anna, script, dossier("Plain"), false);
		assertNull(eval(_anna, "d -> $d.get(`scriniarius:Dossier#account`)", dossier("Plain")));
		change(_anna, script, dossier("Plain"), false);
	}

	/** Deleting a payment asks, and deletes its postings. */
	public void testDeletePayment() {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		String question = text(evalEnglish("p -> scriniariusDeleteQuestion($p)", payment));
		assertContains("Delete the payment \"Hammer Ltd.\"?", question);
		assertContains("Accounts it leaves: 2", question);
		assertFalse(question, question.contains("invoice"));
		change(_anna, "p -> $p.delete()", payment);
		assertLines("Repairs");
		assertEquals(0.0, eval(root(), "all(`scriniarius:Posting`).size()"));
	}

	// The page

	/** Payments are offered for a dossier with an account or with payments in it only. The others look as they did. */
	public void testPage() throws Exception {
		TLObject payment = pay(80, "Repairs", "2026-03-14");
		ViewContext page = TestSubDossiers.context();
		inContext(() -> {
			TestSubDossiers.open(page, "dossiers");
			channel(page, "area").set(_area);
			channel(page, "selected").set(dossier("Plain"));
			assertEquals("documents", channel(page, "content").get());
			channel(page, "selected").set(_area);
			assertEquals("documents", channel(page, "content").get());
			channel(page, "selected").set(dossier("Repairs"));
			assertEquals("payments", channel(page, "content").get());
			channel(page, "openedPayment").set(payment);

			channel(page, "shown").set("documents");
			assertEquals("documents", channel(page, "content").get());
			assertNull(channel(page, "openedPayment").get());
			channel(page, "selected").set(dossier("Groceries"));
			assertEquals("The choice stays.", "documents", channel(page, "content").get());
			channel(page, "shown").set("payments");
			channel(page, "selected").set(dossier("Plain"));
			return null;
		});
		move("Plain", null, payment);
		HistoryUtils.updateSessionRevision();
		inContext(() -> {
			ObservingChannel has = (ObservingChannel) channel(page, "hasPayments");
			has.attach(null);
			has.detach();
			assertEquals("payments", channel(page, "content").get());
			return null;
		});
	}

	// Helpers

	private TLObject pay(double amount, String to, String date) {
		return (TLObject) change(_anna, """
			from -> to -> amount -> date -> scriniariusAddPayment(from: $from.get(`scriniarius:Dossier#account`), to: $to.get(`scriniarius:Dossier#account`),
			  amount: $amount, date: dateFormat("yyyy-MM-dd").parse($date), payee: "Hammer Ltd.", purpose: "Nails")""",
			dossier("Current account"), to == null ? null : dossier(to), amount, date);
	}

	private void split(TLObject payment, String first, Double amount, String second, Double rest) {
		apply(payment, List.of(Map.of("id", 1, "dossier", dossier(first), "amount", amount), Map.of("id", 2, "dossier", dossier(second), "amount", rest)));
	}

	private void apply(TLObject payment, Object rows) {
		change(_anna, "p -> rows -> scriniariusSplitApply($p, $rows)", payment, rows);
	}

	private Object set(Object rows, int id, String key, Object value) {
		return eval(_anna, "rows -> id -> key -> value -> scriniariusSplitChange($rows, $id, $key, $value)", rows, id, key, value);
	}

	private void amount(TLObject payment, Double amount, boolean received) {
		change(_anna, "p -> amount -> received -> scriniariusChangePayment($p, $amount, $received)", payment, amount, received);
	}

	private void addAccount(String dossier) {
		change(_anna, "d -> scriniariusAddAccount($d)", dossier(dossier));
	}

	private void move(String to, String from, TLObject... payments) {
		change(_anna, "payments -> to -> from -> scriniariusMovePayments($payments, $to, $from)", List.of(payments), dossier(to), dossier(from));
	}

	private String moveRefusal(String to, String from, TLObject... payments) {
		return text(evalEnglish("payments -> to -> from -> scriniariusMovePaymentsRefusal($payments, $to, $from)", List.of(payments), dossier(to), dossier(from)));
	}

	private String splitsLost(String from, TLObject... payments) {
		return text(evalEnglish("payments -> from -> scriniariusSplitsLost($payments, $from)", List.of(payments), dossier(from)));
	}

	private void release(String dossier, TLObject... payments) {
		change(_anna, "payments -> d -> scriniariusReleasePayments($payments, $d)", List.of(payments), dossier(dossier));
	}

	private String releaseRefusal(String dossier, TLObject... payments) {
		return text(evalEnglish("payments -> d -> scriniariusReleasePaymentsRefusal($payments, $d)", List.of(payments), dossier(dossier)));
	}

	private TLObject dossier(String name) {
		return name == null ? null : (TLObject) eval(root(),
			"name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).firstElement()", name);
	}

	private TLObject document(TLObject area, String title, String dossier, String monthsAgo) {
		return (TLObject) change(root(), """
			area -> title -> dossier -> months -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#writtenTitle`, $title)..set(`scriniarius:Document#dossiers`, [$dossier])
			  ..set(`scriniarius:Document#addedBefore`, now().toSystemCalendar().withMonthAdded(-$months).toDate())
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)""", area, title, dossier(dossier), Integer.valueOf(monthsAgo));
	}

	private void assertLines(String dossier, String... expected) {
		assertEquals(List.of(expected), ((List<?>) eval(_anna, """
			d -> scriniariusPaymentLines($d).map(l -> [dateFormat("yyyy-MM-dd").format($l["date"]), $l["amount"], $l["whole"], $l["balance"],
			  $l["accounts"].map(a -> label($a)), $l["open"]])""", dossier(dossier))).stream().map(line -> {
				List<?> values = (List<?>) line;
				String whole = values.get(1).equals(values.get(2)) ? "" : String.format(Locale.ROOT, " of %.2f", values.get(2));
				String balance = values.get(3) == null ? "-" : String.format(Locale.ROOT, "%.2f", values.get(3));
				return String.format(Locale.ROOT, "%s %.2f", values.get(0), values.get(1)) + whole + " " + balance + " " + values.get(4)
					+ (Boolean.TRUE.equals(values.get(5)) ? " open" : "");
			}).toList());
	}

	private void assertBookings(String expected, TLObject payment) {
		assertEquals(expected, ((List<?>) eval(_anna,
			"payment -> $payment.get(`scriniarius:Payment#postings`).map(p -> [label($p), $p.get(`scriniarius:Posting#amount`)])", payment)).stream()
			.map(posting -> String.format(Locale.ROOT, "%s %.2f", ((List<?>) posting).toArray())).collect(Collectors.joining("; ")));
	}

	private static void assertRows(String expected, Object rows) {
		assertRows(null, expected, rows);
	}

	private static void assertRows(String message, String expected, Object rows) {
		assertEquals(message, expected, ((Collection<?>) rows).stream().map(row -> {
			Map<?, ?> values = (Map<?, ?>) row;
			TLObject dossier = (TLObject) values.get("dossier");
			Number amount = (Number) values.get("amount");
			return ((Number) values.get("id")).intValue() + " " + (dossier == null ? null : dossier.tValueByName("name")) + " "
				+ (amount == null ? null : amount.doubleValue());
		}).collect(Collectors.joining("; ")));
	}

	private void assertRest(Double rest, String problem, Object rows, double total) {
		assertEquals(rest, eval(_anna, "rows -> total -> scriniariusSplitRest($rows, $total)", rows, total));
		String actual = text(evalEnglish("rows -> total -> scriniariusSplitProblem($rows, $total)", rows, total));
		if (problem == null) {
			assertNull(actual);
		} else {
			assertContains(problem, actual);
		}
	}

	private static List<String> names(Object dossiers) {
		return ((Collection<?>) dossiers).stream().map(d -> (String) ((TLObject) d).tValueByName("name")).sorted().toList();
	}

	private static ViewChannel channel(ViewContext context, String name) {
		return context.resolveChannel(ChannelRef.parse(name));
	}

	private Object evalEnglish(String script, Object... arguments) {
		return TLContextManager.inPersonContext(_anna, () -> {
			TLContext.getContext().setCurrentLocale(Locale.ENGLISH);
			return evalHere(script, arguments);
		});
	}

	/** The English text of a message. */
	private static String text(Object message) {
		return message instanceof ResKey key ? Resources.getInstance("en").getString(key) : (String) message;
	}

	private <T> T inContext(Callable<T> action) throws Exception {
		HistoryUtils.updateSessionRevision();
		return TLContextManager.inPersonContext(_anna, action::call);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestPayments.class);
	}

}
