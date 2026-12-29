/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.InvoiceBalance.Discount;
import de.haumacher.scriniarius.account.InvoiceBalance.Part;
import de.haumacher.scriniarius.account.InvoiceMatching.Decision;
import de.haumacher.scriniarius.account.InvoiceMatching.Invoice;
import de.haumacher.scriniarius.account.InvoiceMatching.Payment;

/** The decisions of {@link InvoiceMatching} and what {@link InvoiceBalance} calculates, without a database. */
public class TestInvoiceMatching extends TestCase {

	private static final String ROOFER = "Dachdeckerei Muster GmbH";

	private final List<Invoice<String>> _invoices = new ArrayList<>();

	private final List<Payment<String, String>> _payments = new ArrayList<>();

	private static LocalDate day(String day) {
		return LocalDate.parse(day);
	}

	/** An invoice of March 2, 2026, due on March 16. */
	private final class Sample {

		LocalDate _day = LocalDate.parse("2026-03-02");

		LocalDate _due = LocalDate.parse("2026-03-16");

		String _number = "RE-2026-0117";

		String _name = ROOFER;

		boolean _isDebited;

		boolean _isExpected = true;

		boolean _isCredit;

		long _amount = 12000;

		Discount _discount;

		long _waived;

		boolean _marked;

		List<Part> _parts = List.of();

		Sample day(String day, String due) {
			_day = TestInvoiceMatching.day(day);
			_due = due == null ? null : TestInvoiceMatching.day(due);
			return this;
		}

		Sample number(String number) {
			_number = number;
			return this;
		}

		Sample of(String name) {
			_name = name;
			return this;
		}

		Sample amount(long amount) {
			_amount = amount;
			return this;
		}

		Sample discount(double percent, String until) {
			_discount = new Discount(percent, TestInvoiceMatching.day(until));
			return this;
		}

		Sample paid(String day, long... cents) {
			_parts = Arrays.stream(cents).mapToObj(part -> new Part(TestInvoiceMatching.day(day), part)).toList();
			return this;
		}

		Sample waived(long cents) {
			_waived = cents;
			return this;
		}

		Sample marked() {
			_marked = true;
			_isExpected = false;
			return this;
		}

		Sample debited() {
			_isDebited = true;
			return this;
		}

		Sample credit() {
			_isCredit = true;
			_isExpected = false;
			return this;
		}

		Sample receipt() {
			_isExpected = false;
			return this;
		}

		void as(String name) {
			InvoiceBalance balance = new InvoiceBalance(_amount, _parts, _discount, _waived, _marked);
			_invoices.add(new Invoice<>(name, _day, _due, _number == null ? List.of() : List.of(_number), _name == null ? List.of() : List.of(PayeeNames.name(_name)),
				_isDebited, _isExpected, _isCredit, () -> balance));
		}

	}

	private Sample invoice() {
		return new Sample();
	}

	private void payment(String name, String day, long cents, String payee, String purpose, String... rejected) {
		_payments.add(new Payment<>(name, day(day), cents, payee, purpose, Set.of(rejected)));
	}

	/** Checks what is decided about the payments, and starts over. */
	private void check(String... expected) {
		Map<String, Decision<String>> decisions = new InvoiceMatching<String, String>(_invoices).decide(_payments);
		assertEquals(List.of(expected), decisions.entrySet().stream().map(entry -> entry.getKey() + " " + text(entry.getValue())).toList());
		_invoices.clear();
		_payments.clear();
	}

	private static String text(Decision<String> decision) {
		return (decision.kind() + " " + decision.candidates().stream().map(candidate -> candidate.invoice()).sorted().collect(Collectors.joining(","))).strip();
	}

	public void testNumber() {
		invoice().as("a");
		payment("number and amount", "2026-03-10", 12000, "M. Muster", "Rechnung RE-2026-0117");
		check("number and amount MATCH a");

		invoice().as("a");
		payment("other separators", "2026-03-10", 12000, "M. Muster", "Rechnung RE 2026/0117");
		check("other separators MATCH a");

		invoice().as("a");
		payment("no separators", "2026-03-10", 12000, "M. Muster", "RE20260117 Dach");
		check("no separators MATCH a");

		invoice().number("0004711/26").as("a");
		payment("without leading zeros", "2026-03-10", 12000, "M. Muster", "RG 4711/26");
		check("without leading zeros MATCH a");

		invoice().number("471126").as("a");
		payment("with leading zeros", "2026-03-10", 12000, "M. Muster", "RG 00471126");
		check("with leading zeros MATCH a");

		invoice().as("a");
		payment("part of another number", "2026-03-10", 12000, "M. Muster", "RE-2026-01179");
		check("part of another number NONE");

		invoice().as("a");
		payment("number, other amount", "2026-03-10", 8000, "M. Muster", "RE-2026-0117");
		check("number, other amount DIFFERS a");

		invoice().as("a");
		payment("after a reminder", "2026-10-10", 12000, "M. Muster", "RE-2026-0117");
		check("after a reminder MATCH a");

		invoice().as("a");
		payment("the number of years ago", "2028-03-10", 12000, "M. Muster", "RE-2026-0117");
		check("the number of years ago NONE");

		invoice().as("a");
		invoice().number("RE-2026-0118").as("b");
		payment("two of the same amount", "2026-03-10", 12000, ROOFER, "RE-2026-0118");
		check("two of the same amount MATCH b");

		invoice().as("a");
		invoice().number("RE-2026-0118").as("b");
		payment("both numbers", "2026-03-10", 24000, ROOFER, "RE-2026-0117 RE-2026-0118");
		check("both numbers SEVERAL a,b");

		invoice().of("Malerbetrieb Beispiel").as("a");
		invoice().as("b");
		payment("one number, two senders", "2026-03-10", 12000, ROOFER, "RE-2026-0117");
		check("one number, two senders MATCH b");
	}

	/** Money that comes in is for a credit, and only for one. */
	public void testCredit() {
		invoice().credit().as("a");
		payment("number and amount", "2026-03-10", -12000, ROOFER, "Erstattung RE-2026-0117");
		payment("spent", "2026-03-10", 12000, ROOFER, "RE-2026-0117");
		check("number and amount MATCH a", "spent NONE");

		invoice().credit().as("a");
		payment("payee and amount", "2026-03-10", -12000, ROOFER, "Erstattung");
		check("payee and amount MATCH a");

		invoice().credit().as("a");
		payment("number, other amount", "2026-03-10", -8000, ROOFER, "RE-2026-0117");
		check("number, other amount DIFFERS a");

		invoice().credit().as("a");
		payment("payee, other amount", "2026-03-10", -8000, ROOFER, "Erstattung");
		check("payee, other amount NONE");

		invoice().as("a");
		payment("came in for an invoice", "2026-03-10", -12000, ROOFER, "RE-2026-0117");
		check("came in for an invoice NONE");

		invoice().credit().as("a");
		invoice().number("RE-2026-0118").as("b");
		payment("both", "2026-03-10", -12000, ROOFER, "RE-2026-0117 RE-2026-0118");
		check("both MATCH a");
	}

	public void testShortNumber() {
		invoice().number("12").as("a");
		payment("two digits", "2026-03-10", 12000, "M. Muster", "Miete 12");
		check("two digits NONE");

		invoice().number("12").as("a");
		payment("two digits of the payee", "2026-03-10", 7000, ROOFER, "Kunde 12");
		// By the payee alone.
		check("two digits of the payee DIFFERS a");

		invoice().number("117").of(null).as("a");
		payment("short, alone", "2026-03-10", 12000, "M. Muster", "Zimmer 117");
		check("short, alone NONE");

		invoice().number("117").as("a");
		invoice().number("118").as("b");
		payment("short, of the payee", "2026-03-10", 12000, ROOFER, "Rechnung 118");
		check("short, of the payee MATCH b");
	}

	public void testPayee() {
		invoice().number(null).as("a");
		payment("payee and amount", "2026-03-10", 12000, ROOFER, "Danke");
		check("payee and amount MATCH a");

		invoice().number(null).as("a");
		payment("amount alone", "2026-03-10", 12000, "Malerbetrieb Beispiel", "Danke");
		check("amount alone NONE");

		invoice().number(null).as("a");
		invoice().number(null).day("2026-03-05", "2026-03-19").as("b");
		payment("two equal invoices", "2026-03-10", 12000, ROOFER, "Danke");
		check("two equal invoices SEVERAL a,b");

		invoice().number(null).as("a");
		payment("paid early", "2026-02-25", 12000, ROOFER, "Danke");
		payment("long before", "2026-02-10", 12000, ROOFER, "Danke");
		payment("long after", "2026-06-30", 12000, ROOFER, "Danke");
		check("long before NONE", "paid early MATCH a", "long after NONE");

		invoice().number(null).as("a");
		payment("other amount", "2026-03-10", 11000, ROOFER, "Danke");
		check("other amount DIFFERS a");

		invoice().number(null).as("a");
		invoice().number(null).amount(5000).as("b");
		payment("other amount, two unpaid", "2026-03-10", 11000, ROOFER, "Danke");
		check("other amount, two unpaid NONE");

		invoice().number(null).day("2026-03-02", null).receipt().as("a");
		payment("another purchase in the shop", "2026-03-10", 4200, ROOFER, "Danke");
		check("another purchase in the shop NONE");

		invoice().number(null).day("2026-03-02", null).receipt().as("a");
		payment("the receipt itself", "2026-03-03", 12000, ROOFER, "Danke");
		check("the receipt itself MATCH a");

		invoice().number(null).paid("2026-03-05", 12000).as("a");
		payment("paid already", "2026-03-10", 12000, ROOFER, "Danke");
		check("paid already NONE");

		invoice().number(null).marked().as("a");
		payment("marked as paid", "2026-03-10", 12000, ROOFER, "Danke");
		check("marked as paid MATCH a");
	}

	public void testNeverByItself() {
		invoice().as("a");
		payment("refund", "2026-03-10", -12000, ROOFER, "RE-2026-0117");
		check("refund NONE");

		invoice().as("a");
		payment("rejected", "2026-03-10", 12000, ROOFER, "RE-2026-0117", "a");
		check("rejected NONE");

		invoice().number(null).as("a");
		invoice().number(null).day("2026-03-05", "2026-03-19").as("b");
		payment("one of two rejected", "2026-03-10", 12000, ROOFER, "Danke", "a");
		check("one of two rejected MATCH b");

		invoice().paid("2026-03-05", 12000).as("a");
		payment("paid twice", "2026-03-10", 12000, ROOFER, "RE-2026-0117");
		check("paid twice DIFFERS a");
	}

	public void testSeveralPayments() {
		invoice().as("a");
		payment("first", "2026-03-10", 12000, ROOFER, "Danke");
		payment("second", "2026-03-11", 12000, ROOFER, "Danke");
		check("first SHARED a", "second SHARED a");

		invoice().as("a");
		payment("payee", "2026-03-10", 12000, ROOFER, "Danke");
		payment("number", "2026-03-11", 12000, ROOFER, "RE-2026-0117");
		check("payee NONE", "number MATCH a");

		invoice().as("a");
		payment("half", "2026-03-10", 6000, ROOFER, "RE-2026-0117 1/2");
		payment("other half", "2026-03-10", 6000, ROOFER, "RE-2026-0117 2/2");
		check("half DIFFERS a", "other half DIFFERS a");

		invoice().paid("2026-03-10", 6000).as("a");
		payment("the other half later", "2026-03-10", 6000, ROOFER, "Danke");
		check("the other half later MATCH a");

		// Each month the same amount: by a payee alone, the time tells them apart.
		invoice().number(null).day("2026-01-02", "2026-01-10").debited().as("jan");
		invoice().number(null).day("2026-02-02", "2026-02-10").debited().as("feb");
		invoice().number(null).day("2026-03-02", "2026-03-10").debited().as("mar");
		payment("p1", "2026-01-12", 12000, ROOFER, "Abschlag");
		payment("p2", "2026-02-10", 12000, ROOFER, "Abschlag");
		payment("p3", "2026-03-10", 12000, ROOFER, "Abschlag");
		check("p1 MATCH jan", "p2 MATCH feb", "p3 MATCH mar");

		invoice().number(null).day("2026-01-02", "2026-01-16").as("jan");
		invoice().number(null).day("2026-02-02", "2026-02-16").as("feb");
		payment("only the first is there yet", "2026-01-12", 12000, ROOFER, "Abschlag");
		payment("then the other one", "2026-02-12", 12000, ROOFER, "Abschlag");
		check("only the first is there yet MATCH jan", "then the other one MATCH feb");
	}

	public void testDiscount() {
		// March 12, 2026 is a Thursday, March 13 a Friday.
		invoice().discount(2, "2026-03-12").as("a");
		payment("discount in time", "2026-03-12", 11760, ROOFER, "RE-2026-0117");
		check("discount in time MATCH a");

		invoice().discount(2, "2026-03-12").as("a");
		payment("booked on the next day", "2026-03-13", 11760, ROOFER, "RE-2026-0117");
		check("booked on the next day MATCH a");

		invoice().discount(2, "2026-03-13").as("a");
		payment("booked after the weekend", "2026-03-16", 11760, ROOFER, "RE-2026-0117");
		check("booked after the weekend MATCH a");

		invoice().discount(2, "2026-03-11").as("a");
		payment("a day late", "2026-03-13", 11760, ROOFER, "RE-2026-0117");
		check("a day late DIFFERS a");

		invoice().discount(3, "2026-03-12").as("a");
		payment("another discount", "2026-03-12", 11760, ROOFER, "RE-2026-0117");
		check("another discount DIFFERS a");

		// 2 % of 99,99 leave 97,9902.
		for (long cents : new long[] { 9799, 9800 }) {
			invoice().amount(9999).discount(2, "2026-03-12").as("a");
			payment("rounded", "2026-03-12", cents, ROOFER, "Danke");
			check("rounded MATCH a");
		}
		assertNull(Discount.of(Double.valueOf(100), day("2026-03-12")));
		assertNull(Discount.of(Double.valueOf(2), null));
		assertEquals(9800, new Discount(2, day("2026-03-12")).least(10000));
		assertEquals(9800, new Discount(2, day("2026-03-12")).most(10000));
	}

	public void testBalance() {
		Map<String, InvoiceBalance> cases = new LinkedHashMap<>();
		List<Part> forty = List.of(new Part(day("2026-03-10"), 8000));
		Discount discount = new Discount(2, day("2026-03-12"));
		cases.put("nothing paid", new InvoiceBalance(12000, List.of(), discount, 0, false));
		cases.put("part", new InvoiceBalance(12000, forty, null, 0, false));
		cases.put("rest waived", new InvoiceBalance(12000, forty, null, 4000, false));
		cases.put("waived, but no payment left", new InvoiceBalance(12000, List.of(), null, 4000, false));
		cases.put("marked", new InvoiceBalance(12000, List.of(), null, 0, true));
		cases.put("too much", new InvoiceBalance(7000, forty, null, 0, false));
		cases.put("with discount", new InvoiceBalance(12000, List.of(new Part(day("2026-03-12"), 11760)), discount, 0, false));
		cases.put("discount in two parts", new InvoiceBalance(12000, List.of(new Part(day("2026-03-10"), 5880), new Part(day("2026-03-11"), 5880)), discount, 0, false));
		cases.put("came back", new InvoiceBalance(12000, List.of(new Part(day("2026-03-10"), 12000), new Part(day("2026-03-12"), -12000)), null, 0, false));
		cases.put("read again with a higher amount", new InvoiceBalance(13000, List.of(new Part(day("2026-03-10"), 12000)), null, 0, false));

		Map<String, String> actual = new HashMap<>();
		cases.forEach((name, balance) -> actual.put(name, balance.rest() + "/" + balance.over()));
		assertEquals(Map.of("nothing paid", "12000/0", "part", "4000/0", "rest waived", "0/0", "waived, but no payment left", "12000/0", "marked", "0/0",
			"too much", "0/1000", "with discount", "0/0", "discount in two parts", "0/0", "came back", "12000/0", "read again with a higher amount", "1000/0"), actual);
	}

}
