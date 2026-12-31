/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.time.TimeZones;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.ArtificialCamt;

/**
 * Tests that payments find their invoices in the dossier they belong to and invoices their payments there, whichever comes
 * first, and what follows for the invoice. What a payment pays of an invoice is tested by <code>TestInvoiceBalance</code>.
 */
public class TestInvoicePayments extends BasicTestCase {

	private static final String ROOFER = "Dachdeckerei Muster GmbH";

	private static final Line ROOF = line("10.01.", ROOFER, "Rechnung RE-2031-0117", "-120");

	private static final Line LESS = line("10.01.", ROOFER, "Rechnung RE-2031-0117", "-80");

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _statement;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("invoice-test-anna");
		_ben = account("invoice-test-ben");
		clear();
	}

	private void clear() {
		clearArchive();
		change(root(), "all(`scriniarius:Mark`).delete()");
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Giro", "Repairs", "Garden", "Contracts", "Papers"));
		correspondents(_area, List.of(ROOFER));
		accountAt("Giro", IBAN);
		accountAt("Repairs", null);
		accountAt("Garden", null);
		mark(_area, "Repairs", null, ROOFER);
	}

	/** The payments to the roofer belong to this dossier instead, or to none. */
	private void belongTo(String... dossiers) {
		change(root(), "all(`scriniarius:Mark`).delete()");
		for (String dossier : dossiers) {
			mark(_area, dossier, null, ROOFER);
		}
	}

	/** Runs the steps in the given order and in the other one, each time in a new archive. */
	private void bothOrders(Runnable invoice, Runnable payment, Runnable check) {
		bothOrders(List.of("Repairs"), invoice, payment, check);
	}

	/** As {@link #bothOrders(Runnable, Runnable, Runnable)}, if the payments to the roofer belong to other dossiers. */
	private void bothOrders(List<String> places, Runnable invoice, Runnable payment, Runnable check) {
		for (List<Runnable> steps : List.of(List.of(invoice, payment), List.of(payment, invoice))) {
			clear();
			belongTo(places.toArray(String[]::new));
			steps.forEach(Runnable::run);
			check.run();
		}
	}

	/** Case 3.3: the mark says where it belongs, the number which invoice of this dossier it is. */
	public void testPaid() {
		bothOrders(() -> invoice("Roof", 120, "Repairs"), () -> pay(ROOF), () -> {
			assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
			assertState("Roof: paid 0 Paid on Jan 10, 2031");
			assertEquals("Automatically assigned: Repairs, because of Dachdeckerei Muster GmbH", because());
			assertOpen("");
			assertEquals(120.0, balance("Repairs"));
			assertEquals("[]", names("scriniariusUnpaidInvoices($a).map(e -> $e['document'])"));
		});
	}

	/** The day is the one of the payment, also on a server whose time zone is behind the one of the application. */
	public void testDayInOtherTimeZone() {
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		TimeZone before = TimeZone.getDefault();
		TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
		try {
			assertState("Roof: paid 0 Paid on Jan 10, 2031");
		} finally {
			TimeZone.setDefault(before);
		}
	}

	/** The payee and the amount say nothing about the invoice. */
	public void testWithoutNumber() {
		bothOrders(() -> invoice("Roof", 120, "Repairs"), () -> pay(line("10.01.", ROOFER, "Danke", "-120")), () -> {
			assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
			assertState("Roof: open 120 Open");
			assertOpen("");
		});
	}

	/** Written without separators or zeros it is the same number, as a part of another one it is not. */
	public void testNumbers() {
		for (String text : List.of("RE 2031 0117", "re20310117", "Rechnung RE/2031/0117 vom 2.1.")) {
			assertLinked(text, "RE-2031-0117", true);
		}
		assertLinked("Rechnung RE-2031-01171", "RE-2031-0117", false);
		assertLinked("Rechnung RE-2031-0117", "31-01", false);
		assertLinked("RNr 117", "000117", true);
		assertLinked("RNr 000117", "117", true);
		assertLinked("RNr 1170", "000117", false);
		assertLinked("Betrag 20.117,00", "117", false);
	}

	private void assertLinked(String purpose, String number, boolean isLinked) {
		clear();
		number(invoice("Roof", 120, "Repairs"), number);
		pay(line("10.01.", ROOFER, purpose, "-120"));
		assertPayments("10 120: Repairs" + (isLinked ? " for Roof" : "") + " (Dachdeckerei Muster GmbH)");
	}

	/** Both are named: nobody knows how it is split. */
	public void testTwoNumbers() {
		number(invoice("Gutter", 50, "Repairs"), "RE-2031-0118");
		invoice("Roof", 70, "Repairs");
		pay(line("10.01.", ROOFER, "RE-2031-0117 und RE-2031-0118", "-120"));
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
	}

	/** What comes in is for a credit, what goes out is not. */
	public void testCredit() {
		change(_anna, "d -> $d.set(`scriniarius:Document#credit`, true)", invoice("Credit", 120, "Repairs"));
		pay(ROOF, line("12.01.", ROOFER, "Gutschrift RE-2031-0117", "120"));
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)\n12 -120: Repairs for Credit (Dachdeckerei Muster GmbH)");
	}

	/** In another currency, it is not this invoice. */
	public void testCurrency() {
		change(_anna, "d -> $d.set(`scriniarius:Document#currency`, 'CHF')", invoice("Roof", 120, "Repairs"));
		pay(ROOF);
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
	}

	/** A letter that announces a debit has no number of an invoice, but the mandate and the day. */
	public void testAnnounced() {
		for (boolean inNumbers : List.of(Boolean.TRUE, Boolean.FALSE)) {
			bothOrders(() -> {
				announcement("January", "2031-01-10", "M-4711", inNumbers);
				announcement("February", "2031-02-10", "M-4711", inNumbers);
				announcement("Other contract", "2031-01-10", "M-4712", inNumbers);
			}, () -> debit(new Debit("2031-01-10", "M-4711"), new Debit("2031-01-20", "M-4711")), () -> {
				assertPayments("10 20: Repairs for January (Dachdeckerei Muster GmbH)\n20 20: Repairs (Dachdeckerei Muster GmbH)");
				assertState("January: paid 0 Paid on Jan 10, 2031");
			});
		}
	}

	/** Which of two debits of a day is meant cannot be known, and neither which of two letters. */
	public void testAnnouncedUnclear() {
		bothOrders(() -> announcement("January", "2031-01-10", "M-4711", true), () -> debit(new Debit("2031-01-10", "M-4711"), new Debit("2031-01-10", "M-4711")),
			() -> assertPayments("10 20: Repairs (Dachdeckerei Muster GmbH)\n10 20: Repairs (Dachdeckerei Muster GmbH)"));
		clear();
		announcement("January", "2031-01-10", "M-4711", true);
		announcement("Again", "2031-01-10", "M-4711", true);
		debit(new Debit("2031-01-10", "M-4711"));
		assertPayments("10 20: Repairs (Dachdeckerei Muster GmbH)");
		// Once one of them is gone, it is clear.
		change(_anna, "d -> $d.delete()", document("Again"));
		assertPayments("10 20: Repairs for January (Dachdeckerei Muster GmbH)");
		// A letter with the number of an invoice is known by that only.
		clear();
		change(_anna, "d -> $d.set(`scriniarius:Document#invoiceNumber`, 'RE-1')", announcement("January", "2031-01-10", "M-4711", true));
		debit(new Debit("2031-01-10", "M-4711"));
		assertPayments("10 20: Repairs (Dachdeckerei Muster GmbH)");
	}

	/** Case 3.4: the invoice is looked for only where the payment belongs. If a person assigns it, that is there. */
	public void testOnlyInDossier() {
		bothOrders(() -> invoice("Roof", 120, "Garden"), () -> pay(ROOF), () -> {
			assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
			assertState("Roof: open 120 Open");
		});
		assign("Garden");
		assertPayments("10 120: Garden for Roof");
		assertState("Roof: paid 0 Paid on Jan 10, 2031");

		clear();
		pay(ROOF);
		assign("Garden");
		invoice("Roof", 120, "Repairs");
		assertPayments("10 120: Garden");
		invoice("Gutter", 120, "Garden");
		assertPayments("10 120: Garden for Gutter");

		// Without a mark, nothing is looked for: the number may be one of somebody else.
		clear();
		belongTo();
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		assertPayments("10 120: open");
		assertOpen("payment Rechnung RE-2031-0117");
		mark(_area, "Repairs", null, ROOFER);
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");

		// Several dossiers fit: a person decides, and then it is found.
		clear();
		belongTo("Repairs", "Garden");
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		assertPayments("10 120: open");
		assign("Repairs");
		assertPayments("10 120: Repairs for Roof");
	}

	/** Split by a person, all its dossiers are looked in. */
	public void testSplit() {
		pay(ROOF);
		change(_anna, "p -> a -> b -> scriniariusSplitPayment($p, [{ 'account': $a.get(`scriniarius:Dossier#account`), 'amount': 70 }, { 'account': $b.get(`scriniarius:Dossier#account`), 'amount': 50 }])",
			payment(), dossier("Garden"), dossier("Repairs"));
		invoice("Roof", 50, "Repairs");
		assertState("Roof: paid 0 Paid on Jan 10, 2031");
	}

	/** Case 3.5: with the discount, in time. A day late, the discount is still open. */
	public void testDiscount() {
		Runnable invoice = () -> {
			TLObject roof = invoice("Roof", 120, "Repairs");
			change(_anna, "d -> { $d.set(`scriniarius:Document#discountPercent`, 2); $d.set(`scriniarius:Document#discountUntil`, dateFormat('yyyy-MM-dd').parse('2031-01-09')); }", roof);
		};
		bothOrders(invoice, () -> pay(line("09.01.", ROOFER, "RE-2031-0117", "-117.60")), () -> {
			assertPayments("09 117,6: Repairs for Roof (Dachdeckerei Muster GmbH)");
			assertState("Roof: paid 0 Paid on Jan 9, 2031");
		});
		bothOrders(invoice, () -> pay(line("16.01.", ROOFER, "RE-2031-0117", "-117.60")), () -> {
			assertPayments("16 117,6: Repairs for Roof (Dachdeckerei Muster GmbH)");
			assertState("Roof: partlyPaid 2.4 Rest open: 2.40 EUR");
			assertOpen("");
		});
	}

	/** Case 3.6: the amount does not say which invoice it is, but how much of it is paid. */
	public void testPart() {
		bothOrders(() -> invoice("Roof", 120, "Repairs"), () -> pay(LESS), () -> {
			assertPayments("10 80: Repairs for Roof (Dachdeckerei Muster GmbH)");
			assertState("Roof: partlyPaid 40 Rest open: 40.00 EUR");
			assertEquals("[Roof]", names("scriniariusUnpaidInvoices($a).map(e -> $e['document'])"));
			assertOpen("");
		});
		// The rest comes.
		add(_anna, _area, statement("01.02.", "28.02.", "920", line("05.02.", ROOFER, "Rest RE-2031-0117", "-40")));
		assertState("Roof: paid 0 Paid on Feb 5, 2031");
		assertEquals(120.0, balance("Repairs"));

		// Or it need not be paid.
		clear();
		invoice("Roof", 120, "Repairs");
		pay(LESS);
		change(_anna, "d -> scriniariusMarkInvoicePaid($d, true)", document("Roof"));
		assertEquals("[]", names("scriniariusUnpaidInvoices($a).map(e -> $e['document'])"));
		assertEquals(80.0, balance("Repairs"));
		change(_anna, "d -> scriniariusMarkInvoicePaid($d, false)", document("Roof"));
		assertState("Roof: partlyPaid 40 Rest open: 40.00 EUR");
	}

	/** A person has taken the invoice from the payment: it is never found again, whatever changes, unless a person names it. */
	public void testNotThisInvoice() {
		invoice("Roof", 120, "Repairs");
		pay(LESS);
		answer("$p.set(`scriniarius:Payment#invoice`, null)");
		assertPayments("10 80: Repairs (Dachdeckerei Muster GmbH)");
		change(_anna, "d -> $d.set(`scriniarius:Document#amount`, 80)", document("Roof"));
		assertPayments("10 80: Repairs (Dachdeckerei Muster GmbH)");
		assertState("Roof: open 80 Open");
		answer("$p.set(`scriniarius:Payment#invoice`, $i)");
		assertPayments("10 80: Repairs for Roof (Dachdeckerei Muster GmbH)");
		assertEquals("[]", String.valueOf(eval(root(), "all(`scriniarius:Payment`).singleElement().get(`scriniarius:Payment#notInvoices`).toList()")));
	}

	/** More than the invoice asks for, and paid once more. */
	public void testTooMuch() {
		invoice("Roof", 120, "Repairs");
		pay(line("10.01.", ROOFER, "RE-2031-0117", "-130"));
		assertState("Roof: overpaid 0 Paid, 10.00 EUR too much");
		add(_anna, _area, statement("01.02.", "28.02.", "870", line("05.02.", ROOFER, "RE-2031-0117", "-120")));
		assertState("Roof: overpaid 0 Paid, 130.00 EUR too much");
		assertOpen("");
	}

	/** Case 3.7: the dossier the payment belongs to has no account. */
	public void testNoAccount() {
		bothOrders(List.of("Papers"), () -> invoice("Roof", 120, "Papers"), () -> pay(ROOF), () -> {
			assertPayments("10 120: open for Roof");
			assertState("Roof: paid 0 Paid on Jan 10, 2031");
			assertOpen("payment It is for the invoice \"Roof\". There is no account for it in the dossier: Papers. · Rechnung RE-2031-0117");
			assertEquals("[Papers]", names("scriniariusInvoicePlace(all(`scriniarius:Payment`).singleElement())['create']"));
		});
		change(_anna, "p -> d -> scriniariusAddAccountFor($p, $d)", payment(), dossier("Papers"));
		assertPayments("10 120: Papers for Roof");

		clear();
		belongTo("Papers");
		invoice("Roof", 120, "Papers");
		pay(ROOF);
		change(_anna, "i -> d -> scriniariusAssignTo($i, $d, [], [], false)", document("Roof"), dossier("Repairs"));
		assertPayments("10 120: Repairs for Roof");
	}

	/** Case 3.10: from the account a withdrawal was assigned to, with the payment that says so afterwards. */
	public void testCash() {
		dossiers(_area, List.of("Cash"));
		accountAt("Cash", null);
		pay(line("08.01.", "Geldautomat Musterplatz", "Auszahlung mit Karte", "-200"));
		change(_anna, "p -> d -> { scriniariusMovePayments([$p], $d, null); scriniariusLearnPayee($d, 'Geldautomat'); }", payment(), dossier("Cash"));
		add(_anna, _area, statement("01.02.", "28.02.", "780", line("05.02.", "GELDAUTOMAT BEISPIELALLEE", "Auszahlung mit Karte", "-20")));
		assertEquals(220.0, balance("Cash"));

		invoice("Roof", 45, "Repairs");
		assertEquals("[]", names("[scriniariusLastCashAccount(all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Roof').singleElement())].filter(d -> $d != null)"));
		assertEquals("[Cash, Garden, Giro]", names("scriniariusCashChoices(all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Roof').singleElement())"));
		cash("Roof", "Cash", null, "2031-01-20");
		assertState("Roof: paid 0 Paid on Jan 20, 2031");
		assertEquals(175.0, balance("Cash"));
		assertEquals(45.0, balance("Repairs"));
		assertOpen("");
		// Suggested the next time.
		invoice("Gutter", 30, "Garden");
		assertSame(dossier("Cash"), eval(_anna, "i -> scriniariusLastCashAccount($i)", document("Gutter")));
		assertEquals("Nothing is left to pay of the invoice: Paid on Jan 20, 2031",
			english(_anna, "i -> d -> toString(scriniariusPayInCashRefusal($i, $d.get(`scriniarius:Dossier#account`)))", document("Roof"), dossier("Cash")));

		// It is not for the invoice after all, and then it is.
		change(_anna, "i -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#invoice`) == $i).singleElement().set(`scriniarius:Payment#invoice`, null)", document("Roof"));
		assertState("Roof: open 45 Open");
		assertEquals(45.0, balance("Repairs"));
		change(_anna, "i -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#purpose`) == 'RE-2031-0117').singleElement().set(`scriniarius:Payment#invoice`, $i)", document("Roof"));
		assertState("Roof: paid 0 Paid on Jan 20, 2031");
		// Deleted, the cash is back.
		change(_anna, "i -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#invoice`) == $i).delete()", document("Roof"));
		assertState("Roof: open 45 Open");
		assertEquals(220.0, balance("Cash"));
		assertEquals(0.0, balance("Repairs"));
	}

	/** The bank pays the invoice, too: that is too much. Without its number, the payment has nothing to do with it. */
	public void testCashAndStatement() {
		dossiers(_area, List.of("Cash"));
		accountAt("Cash", null);
		invoice("Roof", 120, "Repairs");
		cash("Roof", "Cash", null, "2031-01-05");
		pay(ROOF, line("12.01.", ROOFER, "Danke", "-120"));
		assertPayments("05 120: Repairs for Roof\n10 120: Repairs for Roof (Dachdeckerei Muster GmbH)\n12 120: Repairs (Dachdeckerei Muster GmbH)");
		assertState("Roof: overpaid 0 Paid, 120.00 EUR too much");
		assertOpen("");
	}

	/** A part, the discount, and what is refused. */
	public void testCashAmounts() {
		dossiers(_area, List.of("Cash"));
		accountAt("Cash", null);
		TLObject roof = invoice("Roof", 120, "Repairs");
		cash("Roof", "Cash", Double.valueOf(80), "2031-01-05");
		assertState("Roof: partlyPaid 40 Rest open: 40.00 EUR");
		assertOpen("");
		cash("Roof", "Cash", null, "2031-01-06");
		assertState("Roof: paid 0 Paid on Jan 6, 2031");

		TLObject gutter = invoice("Gutter", 100, "Garden");
		change(_anna, "d -> { $d.set(`scriniarius:Document#discountPercent`, 2); $d.set(`scriniarius:Document#discountUntil`, dateFormat('yyyy-MM-dd').parse('2031-01-09')); }", gutter);
		cash("Gutter", "Cash", Double.valueOf(98), "2031-01-09");
		assertState("Gutter: paid 0 Paid on Jan 9, 2031");
		assertEquals(218.0, -balance("Cash"));

		TLObject last = invoice("Last", 10, "Garden");
		// Its day is still to come.
		assertEquals(Boolean.TRUE, eval(_anna, "i -> scriniariusCashDay($i) == $i.get(`scriniarius:Document#documentDate`)", last));
		change(_anna, "i -> $i.set(`scriniarius:Document#documentDate`, dateFormat('yyyy-MM-dd').parse('2020-01-02'))", last);
		assertEquals(Boolean.TRUE, eval(_anna, "i -> scriniariusCashDay($i) == today()", last));
		assertEquals("The invoice is in the dossier of this account. Choose the one the cash comes from.", cashRefusal(last, "Garden"));
		assertEquals("Choose the account the cash comes from.", english(_anna, "i -> toString(scriniariusPayInCashRefusal($i, null))", last));
		change(_anna, "i -> $i.set(`scriniarius:Document#currency`, 'CHF')", last);
		assertEquals("The account is kept in EUR, the invoice in CHF.", cashRefusal(last, "Cash"));
		assertNull(eval(_anna, "i -> scriniariusLastCashAccount($i)", last));

		TLObject club = area("Club", _anna);
		dossiers(club, List.of("Fees"));
		TLObject fees = invoice(club, "Fees", 10, "Fees");
		assertEquals("The account belongs to another area.", cashRefusal(fees, "Cash"));
		assertNull(eval(_anna, "i -> scriniariusLastCashAccount($i)", fees));
		assertNull(eval(_ben, "i -> scriniariusLastCashAccount($i)", roof));
	}

	/** In the inbox, or without an account in its dossier: the payment waits as one of a statement does. */
	public void testCashWaits() {
		dossiers(_area, List.of("Cash"));
		accountAt("Cash", null);
		invoice("Roof", 120);
		cash("Roof", "Cash", null, "2031-01-05");
		assertState("Roof: paid 0 Paid on Jan 5, 2031");
		assertPayments("05 120: open for Roof");
		assertOpen("payment It is for the invoice \"Roof\". It is booked as soon as that is in a dossier with an account. · RE-2031-0117");
		file("Roof", "Repairs", "Garden");
		assertOpen("payment Garden or Repairs? · RE-2031-0117");
		file("Roof", "Repairs");
		assertPayments("05 120: Repairs for Roof");
	}

	/** Without a language model, the document waits forever. What a person enters counts all the same. */
	public void testNotRead() {
		bothOrders(() -> {
			TLObject roof = invoice("Roof", 120, "Repairs");
			change(_anna, "i -> $i.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", roof);
		}, () -> pay(ROOF), () -> assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)"));
	}

	/** Several invoices filed in one commit find what is booked in their dossier already. */
	public void testChangedTogether() {
		TLObject roof = invoice("Roof", 120);
		TLObject gutter = number(invoice("Gutter", 130), "RE-2031-0118");
		pay(ROOF, line("11.01.", ROOFER, "RE-2031-0118", "-130"));
		change(_anna, "a -> b -> d -> [$a, $b].foreach(i -> $i.add(`scriniarius:Document#dossiers`, $d))", roof, gutter, dossier("Repairs"));
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)\n11 130: Repairs for Gutter (Dachdeckerei Muster GmbH)");
	}

	/** Two invoices, one paid in cash and one by the bank, change together: out of their dossier and back, deleted and restored. */
	public void testCashAndBankTogether() {
		dossiers(_area, List.of("Cash"));
		accountAt("Cash", null);
		TLObject roof = invoice("Roof", 120, "Repairs");
		TLObject gutter = number(invoice("Gutter", 130, "Repairs"), "RE-2031-0118");
		cash("Gutter", "Cash", null, "2031-01-05");
		pay(ROOF);
		String booked = "05 130: Repairs for Gutter\n10 120: Repairs for Roof (Dachdeckerei Muster GmbH)";
		assertPayments(booked);

		change(_anna, "a -> b -> [$a, $b].foreach(i -> $i.set(`scriniarius:Document#dossiers`, [].toSet()))", roof, gutter);
		assertEquals(0.0, balance("Repairs"));
		assertEquals(-130.0, balance("Cash"));
		assertState("Gutter: paid 0 Paid on Jan 5, 2031");
		change(_anna, "a -> b -> d -> [$a, $b].foreach(i -> $i.add(`scriniarius:Document#dossiers`, $d))", roof, gutter, dossier("Repairs"));
		assertPayments(booked);
		assertEquals(250.0, balance("Repairs"));

		change(_anna, "a -> b -> [$a, $b].delete()", roof, gutter);
		assertEquals(-130.0, balance("Cash"));
		restore();
		assertState("Roof: paid 0 Paid on Jan 10, 2031");
		assertState("Gutter: paid 0 Paid on Jan 5, 2031");
		assertEquals(250.0, balance("Repairs"));
		assertOpen("");
	}

	/** An invoice in the inbox: found as soon as it is filed. */
	public void testInbox() {
		bothOrders(() -> invoice("Roof", 120), () -> pay(ROOF), () -> {
			assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
			file("Roof", "Repairs");
			assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
			assertOpen("");
		});
	}

	/** Case 3.8: an invoice in several dossiers, one or two of them with an account. The mark says where the payment is booked. */
	public void testSeveralDossiers() {
		for (String further : List.of("Papers", "Garden")) {
			bothOrders(() -> invoice("Roof", 120, "Repairs", further), () -> pay(ROOF), () -> assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)"));
		}
		assign("Garden");
		assertPayments("10 120: Garden for Roof");
		assertEquals("[Garden, Repairs]", names("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Roof').singleElement().get(`scriniarius:Document#dossiers`)"));

		// It belongs to a dossier without an account. The invoice found there is in others that have one.
		bothOrders(List.of("Papers"), () -> invoice("Roof", 120, "Repairs", "Papers"), () -> pay(ROOF), () -> assertPayments("10 120: Repairs for Roof"));
		bothOrders(List.of("Papers"), () -> invoice("Roof", 120, "Repairs", "Garden", "Papers"), () -> pay(ROOF), () -> {
			assertPayments("10 120: open for Roof");
			assertOpen("payment Garden or Repairs? · Rechnung RE-2031-0117");
		});
	}

	/** Case 3.11: two invoices with the same number in the dossier. As soon as one is not there any more, the other one is it. */
	public void testSameNumber() {
		for (String change : List.of("$d.set(`scriniarius:Document#dossiers`, [].toSet())", "$d.set(`scriniarius:Document#invoiceNumber`, 'RE-2031-0118')", "$d.delete()")) {
			clear();
			invoice("Roof", 120, "Repairs");
			invoice("Gutter", 120, "Repairs");
			pay(ROOF);
			assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
			change(_anna, "d -> " + change, document("Gutter"));
			assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
		}
	}

	/** A statement that is deleted and restored finds the invoice again. */
	public void testStatementRestored() {
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		change(_anna, "d -> $d.delete()", _statement);
		assertEquals(0.0, balance("Repairs"));
		restore();
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
		assertState("Roof: paid 0 Paid on Jan 10, 2031");
		assertEquals(120.0, balance("Repairs"));
	}

	/** The dossiers of the invoice change: the payment goes along. */
	public void testMovedInvoice() {
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		assertEquals(1.0, eval(_anna, "i -> d -> scriniariusPaymentsOpened([$i], [$d], [])", document("Roof"), dossier("Repairs")));
		assertEquals(0.0, eval(_anna, "i -> d -> e -> scriniariusPaymentsOpened([$i], [$d], [$e])", document("Roof"), dossier("Repairs"), dossier("Garden")));

		file("Roof", "Garden");
		assertPayments("10 120: Garden for Roof (Dachdeckerei Muster GmbH)");
		assertEquals(0.0, balance("Repairs"));

		file("Roof");
		assertPayments("10 120: open for Roof (Dachdeckerei Muster GmbH)");
		assertState("Roof: paid 0 Paid on Jan 10, 2031");
		file("Roof", "Repairs");
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
	}

	/** Taking documents out says before how many payments that opens. */
	public void testTakeOut() {
		invoice("Roof", 120, "Repairs");
		String message = "d -> toString(scriniariusTakeOutMessage([$d]))";
		assertEquals("null", String.valueOf(english(_anna, "d -> scriniariusTakeOutMessage([$d])", document("Roof"))));
		pay(ROOF);
		assertEquals("1 payment of it is booked there. It is open again then and keeps its invoice.", english(_anna, message, document("Roof")));
		change(_anna, "d -> scriniariusTakeOutAll([$d])", document("Roof"));
		assertPayments("10 120: open for Roof (Dachdeckerei Muster GmbH)");
	}

	/** Also what a person has assigned follows the invoice. */
	public void testMovedInvoiceOfPerson() {
		invoice("Roof", 120, "Garden");
		pay(LESS);
		assign("Garden");
		file("Roof");
		assertPayments("10 80: open for Roof");
		file("Roof", "Repairs");
		assertPayments("10 80: Repairs for Roof");
	}

	/** Taken off its account by a person, it stays open. */
	public void testUndo() {
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		change(_anna, "p -> scriniariusUnassignPayment($p)", payment());
		assertPayments("10 120: open for Roof");
		change(_anna, "d -> $d.set(`scriniarius:Document#dueDate`, null)", document("Roof"));
		book(_anna, _statement);
		assertPayments("10 120: open for Roof");

		// Without the invoice, too.
		change(_anna, "p -> $p.set(`scriniarius:Payment#invoice`, null)", payment());
		assertPayments("10 120: open");
		assertState("Roof: open 120 Open");
	}

	/** The invoice is corrected: before its payment was found, and afterwards. */
	public void testCorrected() {
		TLObject roof = invoice("Roof", 210, "Repairs");
		change(_anna, "d -> $d.set(`scriniarius:Document#invoiceNumber`, 'RE-2031-0171')", roof);
		pay(ROOF);
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
		change(_anna, "d -> { $d.set(`scriniarius:Document#invoiceNumber`, 'RE-2031-0117'); $d.set(`scriniarius:Document#amount`, 120); }", roof);
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");

		// Another amount leaves the payment what it is, and says what is left.
		change(_anna, "d -> $d.set(`scriniarius:Document#amount`, 150)", roof);
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
		assertState("Roof: partlyPaid 30 Rest open: 30.00 EUR");
		change(_anna, "d -> $d.set(`scriniarius:Document#amount`, 100)", roof);
		assertState("Roof: overpaid 0 Paid, 20.00 EUR too much");
	}

	/** Deleted and restored: the payment stays booked, and the invoice has it again. */
	public void testInvoiceDeleted() {
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		assertTrue(String.valueOf(english(_anna, "d -> scriniariusDeleteQuestion($d)", document("Roof"))).contains(
			"1 payment for it stays where it is booked, and loses its invoice until that is restored."));
		change(_anna, "d -> $d.delete()", document("Roof"));
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
		restore();
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
		assertState("Roof: paid 0 Paid on Jan 10, 2031");
	}

	/** The statement goes and comes back: the invoice is open in between. */
	public void testStatementDeleted() {
		invoice("Roof", 120, "Repairs");
		pay(ROOF);
		change(_anna, "d -> $d.delete()", _statement);
		assertPayments("");
		assertState("Roof: open 120 Open");
		restore();
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
	}

	/** A duplicate is not paid. If it is none, the payment stays with the first one. */
	public void testDuplicate() {
		invoice("Roof", 120, "Repairs");
		TLObject copy = invoice("Copy", 120, "Repairs");
		change(root(), "d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#duplicate`)", copy);
		pay(ROOF);
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
		assertNull(state("Copy"));
		change(root(), "d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)", copy);
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
		assertEquals("Copy: open 120 Open", state("Copy"));
	}

	/** Another area has the same invoice, and the invoice moves there. */
	public void testAreas() {
		TLObject other = area("Club", _anna, _ben);
		dossiers(other, List.of("Club house"));
		invoice(other, "Theirs", 120, "Club house");
		pay(ROOF);
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");

		invoice("Roof", 120, "Repairs");
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
		assertEquals("1 payment for it stays here where it is booked, and loses its invoice.", english(_anna, "d -> scriniariusPaymentsGoing([$d], true)", document("Roof")));
		change(_anna, "d -> a -> scriniariusMove($d, $a)", document("Roof"), other);
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
		change(_anna, "d -> a -> scriniariusMove($d, $a)", document("Roof"), _area);
		assertPayments("10 120: Repairs (Dachdeckerei Muster GmbH)");
		// Filed there as the background service does.
		change(root(), "d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", document("Roof"));
		file("Roof", "Repairs");
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");

		assertNull(eval(_ben, "d -> scriniariusInvoiceState($d)", document("Roof")));
		assertEquals("[]", String.valueOf(eval(_ben, "a -> scriniariusUnpaidInvoices($a)", _area)));
	}

	/** What nobody has to do is not among the dates. */
	public void testDates() {
		change(_anna, "d -> $d.set(`scriniarius:Document#dueDate`, today().toSystemCalendar().withDayAdded(5).toDate())", invoice("Roof", 120, "Repairs"));
		String dates = "scriniariusDatesAhead($a, today()).filter(d -> $d.get(`scriniarius:Document#nextDate`) != null)";
		assertEquals("[Roof]", names(dates));
		for (String method : List.of("directDebit", "alreadyPaid")) {
			change(_anna, "d -> m -> $d.set(`scriniarius:Document#paymentMethod`, `scriniarius:PaymentMethod`.get(`tl.model:TLEnumeration#classifiers`).filter(c -> $c.get(`tl.model:TLClassifier#name`) == $m).singleElement())", document("Roof"), method);
			assertEquals("[]", names(dates));
			assertEquals("[]", names("scriniariusDatesAhead($a, today())"));
		}
		assertState("Roof: alreadyPaid 0 Paid, as the invoice says");
		change(_anna, "d -> $d.set(`scriniarius:Document#paymentMethod`, `scriniarius:PaymentMethod#transfer`)", document("Roof"));
		assertEquals("[Roof]", names(dates));

		change(_anna, "d -> scriniariusMarkInvoicePaid($d, true)", document("Roof"));
		assertEquals("[]", names("scriniariusDatesAhead($a, today())"));
		assertState("Roof: markedPaid 0 Marked as paid");
		change(_anna, "d -> scriniariusMarkInvoicePaid($d, false)", document("Roof"));
		assertState("Roof: open 120 Open");
	}

	/** An invoice of a former version has its number among its numbers. */
	public void testFormerInvoice() {
		TLObject roof = invoice("Roof", 120, "Repairs");
		change(_anna, """
			d -> {
			  $d.set(`scriniarius:Document#invoiceNumber`, null);
			  $d.set(`scriniarius:Document#correspondent`, null);
			  number = new(`scriniarius:DocumentNumber`, $d);
			  $number.set(`scriniarius:DocumentNumber#label`, 'Rechnungs-Nr.');
			  $number.set(`scriniarius:DocumentNumber#number`, 'RE-2031-0117');
			  $d.set(`scriniarius:Document#numbers`, [$number]);
			}""", roof);
		pay(ROOF);
		assertPayments("10 120: Repairs for Roof (Dachdeckerei Muster GmbH)");
	}

	/**
	 * The total was a value of the kind "Invoice" in a former version. An administrator's own value of this name, or one in
	 * another currency, stays.
	 */
	public void testFormerTotal() {
		formerKinds();
		TLObject euro = invoice("Roof", 120, "Repairs");
		TLObject value = (TLObject) change(root(), """
			d -> {
			  total = scriniariusValueNamed(scriniariusKindNamed("Invoice"), "Invoice total");
			  own = scriniariusKindNamed("Receipt");
			  $own.add(`scriniarius:Kind#values`, new(`scriniarius:KindValue`, $own)..set(`scriniarius:KindValue#name`, #('Rechnungssumme'@de))
			    ..set(`scriniarius:KindValue#type`, `scriniarius:ValueType#money`));
			  $d.add(`scriniarius:Document#values`, new(`scriniarius:DocumentValue`, $d)..set(`scriniarius:DocumentValue#definition`, $total)
			    ..set(`scriniarius:DocumentValue#number`, 312.5)..set(`scriniarius:DocumentValue#unit`, "EUR"));
			  $total;
			}""", euro);
		for (int time = 0; time < 2; time++) {
			startupActions();
			assertEquals(312.5, euro.tValueByName("invoiceTotal"));
			assertFalse(value.tValid());
			assertEquals("[]", euro.tValueByName("values").toString());
			assertNotNull(eval(root(), "scriniariusValueNamed(scriniariusKindNamed('Receipt'), 'Rechnungssumme')"));
		}
	}

	/** What the model says is taken only if the text states it. Of a number of days, the application calculates the day. */
	public void testStatedPayment() {
		String text = "Rechnung RE-2031-0117, Summe 350,00 EUR, zu zahlen 120,00 EUR, 2 % Skonto innerhalb von 10 Tagen";
		assertEquals("[350, RE-2031-0117, transfer, 2, 2031-01-12]",
			stated(text, "\"invoiceNumber\": \"RE-2031-0117\", \"invoiceTotal\": 350, \"paymentMethod\": \"transfer\", \"discountPercent\": 2, \"discountDays\": 10"));
		assertEquals("[null, null, null, 2, 2031-01-09]",
			stated(text, "\"invoiceNumber\": \"RE-2031-0118\", \"invoiceTotal\": 120, \"paymentMethod\": \"null\", \"discountPercent\": 2, \"discountUntil\": \"09.01.2031\", \"discountDays\": 10"));
		assertEquals("Neither a percentage that is not there nor one without a day.", "[null, null, directDebit, null, null]",
			stated(text, "\"invoiceTotal\": 351, \"paymentMethod\": \"directDebit\", \"discountPercent\": 3, \"discountDays\": 10"));
		assertEquals("[null, null, alreadyPaid, null, null]", stated(text, "\"paymentMethod\": \"alreadyPaid\", \"discountPercent\": 2"));
	}

	private static String stated(String text, String answer) {
		return String.valueOf(eval(root(), """
			text -> answer -> {
			  p = scriniariusStatedPayment($text, parseJson($answer), "2031-01-02");
			  number = x -> if($x == null, null, numberFormat("0.##").format($x));
			  [$number($p["invoiceTotal"]), $p["invoiceNumber"], $p["paymentMethod"], $number($p["discountPercent"]), $p["discountUntil"]];
			}""", text, "{\"amount\": 120, " + answer + "}"));
	}

	/** The same from the data of an electronic invoice. */
	public void testElectronicPayment() {
		assertEquals("[312.5, 0815, transfer, 2.0, 2031-01-12]", electronic("100", "'58'", "'#SKONTO#TAGE=10#PROZENT=2.00#\\n#SKONTO#TAGE=20#PROZENT=1.00#'"));
		assertEquals("[null, 0815, directDebit, null, null]", electronic("312.5", "'59'", ""));
		assertEquals("[null, 0815, alreadyPaid, null, null]", electronic("0", "'48'", "'Thank you'"));
		assertEquals("[null, 0815, null, null, null]", electronic("null", "", ""));
	}

	private static String electronic(String due, String codes, String terms) {
		return String.valueOf(eval(root(), """
			scriniariusInvoicePayment({ "number": "0815", "issueDate": "2031-01-02", "totals": { "due": %s, "gross": 312.5 },
			  "payment": { "means": [%s].map(code -> { "code": $code }), "terms": [%s] } }).values().toList()""".formatted(due, codes, terms)));
	}

	/** Who may not write in the area cannot answer. */
	public void testAccess() {
		invoice("Roof", 120, "Repairs");
		pay(LESS);
		for (String script : List.of("$p.set(`scriniarius:Payment#invoice`, null)", "scriniariusMarkInvoicePaid($i, true)")) {
			try {
				change(_ben, "p -> i -> " + script, payment(), document("Roof"));
			} catch (RuntimeException ex) {
				continue;
			}
			fail("Expected a refusal.");
		}
		assertPayments("10 80: Repairs for Roof (Dachdeckerei Muster GmbH)");
	}

	// What the tests ask for

	private TLObject invoice(String name, double amount, String... dossiers) {
		return invoice(_area, name, amount, dossiers);
	}

	/** An invoice of January 2, 2031, due on January 16. */
	private TLObject invoice(TLObject area, String name, double amount, String... dossiers) {
		return (TLObject) change(_anna, """
			area -> name -> amount -> dossiers -> sender -> {
			  day = text -> dateFormat("yyyy-MM-dd").parse($text);
			  d = new(`scriniarius:Document`);
			  $d.set(`scriniarius:Document#area`, $area);
			  $d.set(`scriniarius:Document#name`, $name);
			  $d.set(`scriniarius:Document#amount`, $amount);
			  $d.set(`scriniarius:Document#currency`, "EUR");
			  $d.set(`scriniarius:Document#invoiceNumber`, "RE-2031-0117");
			  $d.set(`scriniarius:Document#documentDate`, $day("2031-01-02"));
			  $d.set(`scriniarius:Document#dueDate`, $day("2031-01-16"));
			  $d.set(`scriniarius:Document#correspondent`, all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $sender && $c.get(`scriniarius:Correspondent#area`) == $area).firstElement());
			  $d.set(`scriniarius:Document#dossiers`, $dossiers.toSet());
			  $d.set(`scriniarius:Document#filingState`, if($dossiers.isEmpty(), `scriniarius:FilingState#unmatched`, `scriniarius:FilingState#filed`));
			  $d;
			}""", area, name, Double.valueOf(amount), Arrays.stream(dossiers).map(TestInvoicePayments::dossier).toList(), ROOFER);
	}

	private TLObject number(TLObject invoice, String number) {
		return (TLObject) change(_anna, "d -> number -> { $d.set(`scriniarius:Document#invoiceNumber`, $number); $d; }", invoice, number);
	}

	/** A letter that says when 20 euros are debited, without the number of an invoice. The mandate is one of its numbers, or in the text only. */
	private TLObject announcement(String name, String day, String mandate, boolean inNumbers) {
		return (TLObject) change(_anna, """
			d -> day -> mandate -> inNumbers -> {
			  $d.set(`scriniarius:Document#invoiceNumber`, null);
			  $d.set(`scriniarius:Document#dueDate`, dateFormat("yyyy-MM-dd").parse($day));
			  if($inNumbers,
			    $d.set(`scriniarius:Document#numbers`, [new(`scriniarius:DocumentNumber`, $d)..set(`scriniarius:DocumentNumber#label`, "Mandate")..set(`scriniarius:DocumentNumber#number`, $mandate)]),
			    $d.set(`scriniarius:Document#fullText`, "We debit 20.00 EUR with the mandate " + $mandate + "."));
			  $d;
			}""", invoice(name, 20, "Repairs"), day, mandate, inNumbers);
	}

	private record Debit(String day, String mandate) {
		// Pure data.
	}

	/** Debits of the roofer of 20 euros each, from a file that states their mandates. */
	private void debit(Debit... debits) {
		_statement = add(_anna, _area, xml(ArtificialCamt.message("053", 8, "2031-01-31T20:00:00").withBalance("PRCD", "2031-01-01", "1000")
			.withBalance("CLBD", "2031-01-31", String.valueOf(1000 - 20 * debits.length))
			.with(Arrays.stream(debits).map(debit -> new ArtificialCamt.Entry("-20", debit.day(), "LASTSCHRIFT",
				new ArtificialCamt.Detail("NOTPROVIDED", debit.mandate(), null, null, null, null, new ArtificialCamt.Party(ROOFER, null, null), "Abbuchung", ""))).toList())));
		assertEquals("booked", BankSamples.state(_statement));
	}

	private void pay(Line... lines) {
		_statement = add(_anna, _area, january(lines));
	}

	private static BinaryData january(Line... lines) {
		return statement("01.01.", "31.01.", "1000", lines);
	}

	private void answer(String script) {
		change(_anna, "p -> i -> " + script, payment(), document("Roof"));
	}

	private void assign(String dossier) {
		change(_anna, "p -> d -> scriniariusMovePayments([$p], $d, null)", payment(), dossier(dossier));
	}

	private void cash(String document, String from, Double amount, String day) {
		change(_anna, "i -> d -> amount -> day -> scriniariusPayInCash($i, $d.get(`scriniarius:Dossier#account`), $amount, dateFormat('yyyy-MM-dd').parse($day))",
			document(document), dossier(from), amount, day);
	}

	private String cashRefusal(TLObject invoice, String from) {
		return (String) english(_anna, "i -> d -> toString(scriniariusPayInCashRefusal($i, $d.get(`scriniarius:Dossier#account`)))", invoice, dossier(from));
	}

	private void file(String document, String... dossiers) {
		change(_anna, "d -> to -> $d.set(`scriniarius:Document#dossiers`, $to.toSet())", document(document), Arrays.stream(dossiers).map(TestInvoicePayments::dossier).toList());
	}

	private void restore() {
		change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
	}

	private static TLObject payment() {
		return (TLObject) eval(root(), "all(`scriniarius:Payment`).singleElement()");
	}

	private static TLObject document(String name) {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).singleElement()", name);
	}

	private String because() {
		return (String) english(_anna, "p -> toString(scriniariusAssignedBecause($p))", payment());
	}

	private String names(String script) {
		return ((List<?>) eval(_anna, "a -> " + script + ".map(x -> label($x)).toList()", _area)).stream().map(String::valueOf).sorted().toList().toString();
	}

	private void assertState(String expected) {
		assertEquals(expected, state(expected.substring(0, expected.indexOf(':'))));
	}

	private String state(String name) {
		return (String) english(_anna, "d -> { s = scriniariusInvoiceState($d); if($s == null, null, label($d) + ': ' + $s['state'] + ' ' + $s['rest'] + ' ' + $s['text']); }", document(name));
	}

	private void assertOpen(String expected) {
		assertEquals(expected, ((List<?>) english(_anna, "a -> scriniariusOpenItems($a).map(i -> $i['kind'] + ' ' + $i['details'])", _area)).stream().map(String::valueOf)
			.collect(Collectors.joining("\n")));
	}

	private void assertPayments(String expected) {
		assertEquals(expected, payments());
	}

	/**
	 * Each payment: day, amount, accounts, its invoice, and by what the application has assigned it. The day is read in the time zone of the application, in which it is stored: the accounts
	 * of the test have the one of the computer.
	 */
	private static String payments() {
		return ((List<?>) eval(root(), """
			zone -> all(`scriniarius:Payment`).map(p -> {
			  assigned = $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#assigned`) == true).map(x -> label($x.get(`scriniarius:Posting#account`)));
			  because = $p.get(`scriniarius:Payment#assignedBecause`);
			  invoice = $p.get(`scriniarius:Payment#invoice`);
			  dateFormat("dd", $zone).format($p.get(`scriniarius:Payment#date`)) + " " + numberFormat("0.##").format(scriniariusPaymentTotal($p)) + ": "
			    + if(scriniariusOpenAmount($p) != 0, "open", $assigned.join(", ")) + if($invoice == null, "", " for " + label($invoice)) + if($because == null, "", " (" + $because + ")");
			}).toList()""", TimeZones.systemTimeZone())).stream().map(String::valueOf).sorted().collect(Collectors.joining("\n"));
	}

	private static double balance(String dossier) {
		return ((Number) eval(root(), "d -> scriniariusAccountBalance($d.get(`scriniarius:Dossier#account`))", dossier(dossier))).doubleValue();
	}

	private static TLObject dossier(String path) {
		return (TLObject) eval(root(), "path -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#path`) == $path).singleElement()", path);
	}

	private void accountAt(String path, String iban) {
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', $iban != null, [], $iban)", dossier(path), iban);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestInvoicePayments.class, TimeZones.Module.INSTANCE);
	}

}
