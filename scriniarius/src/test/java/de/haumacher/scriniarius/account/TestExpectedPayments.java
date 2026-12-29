/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.CoveredDays.Period;
import de.haumacher.scriniarius.account.ExpectedPayments.Payment;
import de.haumacher.scriniarius.account.ExpectedPayments.Result;
import de.haumacher.scriniarius.account.PaymentPlan.Due;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;
import de.haumacher.scriniarius.account.PaymentPlan.Step;

/** The days of a {@link PaymentPlan}, and what {@link ExpectedPayments} says about them, without a database. */
public class TestExpectedPayments extends TestCase {

	/** A plan as "2025-01-02 95 monthly; 2025-07-02 102 monthly; end 2025-12-31". */
	private static PaymentPlan plan(String text) {
		List<Step> steps = new ArrayList<>();
		LocalDate end = null;
		for (String part : text.split("; ")) {
			String[] words = part.split(" ");
			if (words[0].equals("end")) {
				end = LocalDate.parse(words[1]);
			} else {
				steps.add(new Step(LocalDate.parse(words[0]), cents(words[1]), Interval.named(words[2])));
			}
		}
		return new PaymentPlan(steps, end);
	}

	private static long cents(String amount) {
		return Cents.of(Double.parseDouble(amount));
	}

	private static String days(List<Due> days) {
		return days.stream().map(due -> due.day() + " " + due.cents() / 100).collect(Collectors.joining(", "));
	}

	private static void assertDays(String expected, String plan, String until) {
		assertEquals(expected, days(plan(plan).until(LocalDate.parse(until))));
	}

	/** Without a statement if there is none, each account separated by "|", each period as "2025-01-01 2025-01-31". */
	private static List<CoveredDays> covered(String text) {
		if (text.isEmpty()) {
			return List.of();
		}
		return Stream.of(text.split(" \\| ")).map(account -> new CoveredDays(Stream.of(account.split(", "))
			.map(period -> period.split(" ")).map(days -> new Period(LocalDate.parse(days[0]), LocalDate.parse(days[1]))).toList())).toList();
	}

	private static Result<String> compare(String plan, String payments, String open, String covered, String today) {
		List<Payment<String>> booked = new ArrayList<>();
		for (String payment : payments.isEmpty() ? new String[0] : payments.split(", ")) {
			String[] words = payment.split(" ");
			booked.add(new Payment<>("p" + (booked.size() + 1), LocalDate.parse(words[0]), cents(words[1]), words.length > 2));
		}
		return ExpectedPayments.compare(plan(plan), booked, open.isEmpty() ? List.of() : List.of(LocalDate.parse(open)), covered(covered),
			LocalDate.parse(today));
	}

	/** Each day as "01-02 p1", "02-02 failed", and behind "+" what belongs to no day. */
	private static String text(Result<String> result) {
		String days = result.days().stream().map(day -> day.due().day().toString().substring(5) + " "
			+ (day.payments().isEmpty() ? day.state().scriptName() : String.join("+", day.payments()))).collect(Collectors.joining(", "));
		return result.further().isEmpty() ? days : days + " + " + String.join(", ", result.further());
	}

	private static void assertCompared(String expected, String plan, String payments, String covered, String today) {
		assertEquals(expected, text(compare(plan, payments, "", covered, today)));
	}

	private static final String MONTHLY = "2025-01-02 95 monthly";

	private static final String FIRST_HALF = "2025-01-01 2025-06-30";

	/** The days of a plan. */
	public void testPlan() {
		assertDays("2025-01-02 95, 2025-02-02 95, 2025-03-02 95", MONTHLY, "2025-04-01");
		assertDays("2025-01-02 95, 2025-02-02 95", MONTHLY, "2025-02-02");
		assertDays("", MONTHLY, "2025-01-01");
		assertDays("2025-01-31 95, 2025-02-28 95, 2025-03-31 95, 2025-04-30 95, 2025-05-31 95", "2025-01-31 95 monthly", "2025-06-01");
		assertDays("2024-01-30 95, 2024-02-29 95, 2024-03-30 95", "2024-01-30 95 monthly", "2024-04-01");
		assertDays("2024-02-29 60, 2025-02-28 60, 2026-02-28 60, 2027-02-28 60, 2028-02-29 60", "2024-02-29 60 yearly", "2028-12-31");
		assertDays("2025-01-15 30, 2025-04-15 30, 2025-07-15 30, 2025-10-15 30", "2025-01-15 30 quarterly", "2025-12-31");
		assertDays("2025-08-31 40, 2026-02-28 40, 2026-08-31 40", "2025-08-31 40 halfYearly", "2026-12-31");
		// The end.
		assertDays("2025-01-02 95, 2025-02-02 95", MONTHLY + "; end 2025-02-02", "2025-12-31");
		assertDays("2025-01-02 95", MONTHLY + "; end 2025-02-01", "2025-12-31");
		assertDays("", MONTHLY + "; end 2024-12-31", "2025-12-31");
		// A new amount, and another interval.
		assertDays("2025-05-02 95, 2025-06-02 95, 2025-07-02 102, 2025-08-02 102", "2025-05-02 95 monthly; 2025-07-02 102 monthly", "2025-08-31");
		assertDays("2025-05-02 95, 2025-06-02 95, 2025-07-01 102, 2025-08-01 102", "2025-05-02 95 monthly; 2025-07-01 102 monthly", "2025-08-31");
		assertDays("2025-05-02 95, 2025-06-02 95, 2025-06-15 300, 2026-06-15 300", "2025-05-02 95 monthly; 2025-06-15 300 yearly", "2026-12-31");
		assertDays("2025-05-02 95, 2025-07-02 102", "2025-07-02 102 monthly; 2025-05-02 95 quarterly", "2025-08-01");
	}

	/** The next day of a plan, and what is valid on a day. */
	public void testPlanAfter() {
		assertEquals("2025-02-02 95", days(List.of(plan(MONTHLY).after(LocalDate.parse("2025-01-02")))));
		assertEquals("2025-01-02 95", days(List.of(plan(MONTHLY).after(LocalDate.parse("2024-06-01")))));
		assertEquals("2025-07-02 102", days(List.of(plan("2025-05-02 95 monthly; 2025-07-02 102 monthly").after(LocalDate.parse("2025-06-02")))));
		assertNull(plan(MONTHLY + "; end 2025-02-02").after(LocalDate.parse("2025-02-02")));
		assertEquals(9500, plan("2025-05-02 95 monthly; 2025-07-02 102 monthly").stepOn(LocalDate.parse("2025-07-01")).cents());
		assertEquals(10200, plan("2025-05-02 95 monthly; 2025-07-02 102 monthly").stepOn(LocalDate.parse("2025-07-02")).cents());
		assertEquals(9500, plan("2025-05-02 95 monthly; 2025-07-02 102 monthly").stepOn(LocalDate.parse("2024-07-02")).cents());
	}

	/** The days of statements. */
	public void testCoveredDays() {
		CoveredDays days = covered("2025-02-01 2025-02-28, 2025-01-01 2025-01-31").get(0);
		assertTrue(days.covers(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-02-28")));
		assertFalse(days.covers(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-03-01")));
		assertFalse(days.covers(LocalDate.parse("2024-12-31"), LocalDate.parse("2025-01-10")));
		// Between them only the weekend of February 1 and 2, or also the Monday.
		assertTrue(covered("2025-01-01 2025-01-31, 2025-02-03 2025-02-28").get(0).covers(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-02-28")));
		assertFalse(covered("2025-01-01 2025-01-31, 2025-02-04 2025-02-28").get(0).covers(LocalDate.parse("2025-01-31"), LocalDate.parse("2025-02-04")));
		// One within another.
		assertTrue(covered("2025-01-01 2025-03-31, 2025-02-01 2025-02-28").get(0).covers(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-03-31")));
	}

	/** Paid as planned, and next. */
	public void testPaid() {
		assertCompared("01-02 p1, 02-02 p2, 03-02 expected", MONTHLY, "2025-01-02 95, 2025-02-03 95", "", "2025-02-10");
		// The order in which they are given does not matter.
		assertCompared("01-02 p2, 02-02 p1, 03-02 expected", MONTHLY, "2025-02-03 95, 2025-01-02 95", "", "2025-02-10");
		// On the day itself, it is still to come.
		assertCompared("01-02 p1, 02-02 expected", MONTHLY, "2025-01-02 95", "", "2025-02-02");
		// February 2 is a Sunday: booked before or after it.
		assertCompared("01-02 p1, 02-02 p2, 03-02 expected", MONTHLY, "2025-01-02 95, 2025-01-31 95", "", "2025-02-10");
		// Early in the month before, and always late in the month.
		assertCompared("01-02 p1, 02-02 p2, 03-02 p3, 04-02 expected", MONTHLY, "2025-01-02 95, 2025-01-28 95, 2025-03-03 95", "", "2025-03-10");
		assertCompared("01-02 p1, 02-02 p2, 03-02 p3, 04-02 expected", MONTHLY, "2025-01-20 95, 2025-02-20 95, 2025-03-20 95", "", "2025-03-25");
		// The next one is paid already.
		assertCompared("01-02 p1, 02-02 p2, 03-02 expected", MONTHLY, "2025-01-02 95, 2025-01-30 95", "", "2025-01-31");
		// The last day of the month.
		assertCompared("01-31 p1, 02-28 p2, 03-31 p3, 04-30 expected", "2025-01-31 95 monthly", "2025-01-31 95, 2025-02-28 95, 2025-03-31 95", "", "2025-04-01");
		assertCompared("02-29 p1, 02-28 p2, 02-28 expected", "2024-02-29 60 yearly", "2024-02-29 60, 2025-03-03 60", "", "2025-04-01");
	}

	/** More payments than days, and fewer. */
	public void testNumberOfPayments() {
		// Two on one day: the second one is too many, and no other day moves.
		assertCompared("01-02 p1, 02-02 p2, 03-02 expected + p3", MONTHLY, "2025-01-02 95, 2025-02-03 95, 2025-02-03 95", FIRST_HALF.replace("06-30", "02-28"),
			"2025-02-28");
		assertCompared("01-02 p1, 02-02 p2, 03-02 p4, 04-02 p5, 05-02 expected + p3", MONTHLY,
			"2025-01-02 95, 2025-02-03 95, 2025-02-04 95, 2025-03-03 95, 2025-04-02 95", "2025-01-01 2025-04-30", "2025-04-30");
		// One month skipped, then two at once, as two payments and as one.
		assertCompared("01-02 p1, 02-02 p3, 03-02 p2, 04-02 expected", MONTHLY, "2025-01-02 95, 2025-03-03 95, 2025-03-03 95", "2025-01-01 2025-03-31",
			"2025-03-31");
		assertCompared("01-02 p1, 02-02 p2, 03-02 p2, 04-02 expected", MONTHLY, "2025-01-02 95, 2025-03-03 190", "2025-01-01 2025-03-31", "2025-03-31");
		// Skipped, and not made up for.
		assertCompared("01-02 p1, 02-02 failed, 03-02 p2, 04-02 expected", MONTHLY, "2025-01-02 95, 2025-03-03 95", "2025-01-01 2025-03-31", "2025-03-31");
		// Made up for after half a year: that is not known to be for it.
		assertCompared("01-02 failed, 02-02 p1, 03-02 p2, 04-02 p3, 05-02 p4, 06-02 p5, 07-02 expected + p6", MONTHLY,
			"2025-02-03 95, 2025-03-03 95, 2025-04-02 95, 2025-05-02 95, 2025-06-02 95, 2025-06-02 95", FIRST_HALF, "2025-06-30");
	}

	/** Other amounts. */
	public void testAmounts() {
		// Two halves, and one half alone.
		assertCompared("01-02 p1+p2, 02-02 expected", MONTHLY, "2025-01-02 45, 2025-01-10 50", "", "2025-01-15");
		// A fee pays nothing, also in a month without payment.
		assertCompared("01-02 p1, 02-02 failed, 03-02 expected + p2", MONTHLY, "2025-01-02 95, 2025-02-03 5", "2025-01-01 2025-02-28", "2025-02-28");
		// A new amount nobody has told yet pays its day, but not one further away.
		assertCompared("01-02 p1, 02-02 p2, 03-02 expected", MONTHLY, "2025-01-02 95, 2025-02-03 102", "", "2025-02-28");
		assertCompared("01-02 failed, 02-02 p1, 03-02 expected", MONTHLY, "2025-02-03 102", "2025-01-01 2025-02-28", "2025-02-28");
		// The right amount goes first, though the other one is nearer.
		assertCompared("01-02 p2, 02-02 expected + p1", MONTHLY, "2025-01-02 60, 2025-01-07 95", "", "2025-01-15");
		// Money that came back.
		assertCompared("01-02 p1, 02-02 expected + p2", MONTHLY, "2025-01-02 95, 2025-01-04 -95", "", "2025-01-15");
		// The new amount in the middle, once paid too early with the old one.
		assertCompared("05-02 p1, 06-02 p2, 07-02 p3, 08-02 p4, 09-02 expected", "2025-05-02 95 monthly; 2025-07-02 102 monthly",
			"2025-05-02 95, 2025-06-02 95, 2025-07-02 95, 2025-08-04 102", "", "2025-08-10");
		// Once a year, with an annual bill between.
		assertCompared("01-10 p1, 01-10 p3, 01-10 expected + p2", "2024-01-10 25 yearly", "2024-01-10 25, 2024-07-01 99, 2025-01-10 25", "", "2025-02-01");
		assertCompared("01-10 p1, 01-10 expected", "2024-01-10 25 yearly", "2024-05-10 25", "", "2024-06-01");
	}

	/** Each day paid with another amount, as "02-02 95: p2 102". */
	private static void assertDiffering(String expected, String plan, String payments) {
		assertEquals(expected, compare(plan, payments, "", "", "2025-12-31").differing().stream()
			.map(difference -> difference.due().day().toString().substring(5) + " " + difference.due().cents() / 100 + ": " + difference.payment() + " "
				+ difference.cents() / 100)
			.collect(Collectors.joining(", ")));
	}

	/** What is asked about. */
	public void testDiffering() {
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-02-03 95");
		assertDiffering("02-02 95: p2 102", MONTHLY, "2025-01-02 95, 2025-02-03 102");
		assertDiffering("02-02 95: p2 102, 03-02 95: p3 102", MONTHLY, "2025-01-02 95, 2025-02-03 102, 2025-03-03 102");
		// The new amount answers all that follow.
		assertDiffering("", MONTHLY + "; 2025-02-02 102 monthly", "2025-01-02 95, 2025-02-03 102, 2025-03-03 102");
		// Two months at once, and one in two halves.
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-03-03 190");
		assertDiffering("", MONTHLY, "2025-01-02 45, 2025-01-10 50");
		// A fee, and money that came back.
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-02-03 5");
		// Much more, on the day: a debit for another contract, too. It is an additional payment further away, or if the day is paid.
		assertDiffering("02-02 95: p2 300", MONTHLY, "2025-01-02 95, 2025-02-03 300");
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-02-12 300");
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-01-27 5000");
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-02-03 5000, 2025-02-05 95");
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-01-04 -95");
		// An additional payment when the day is paid.
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-01-07 60");
		// Before the first day of the plan.
		assertDiffering("", MONTHLY, "2024-10-02 90, 2024-11-04 90, 2025-01-02 95");
		// With an invoice, which says why.
		assertDiffering("", MONTHLY, "2025-01-02 95, 2025-02-03 102 invoiced");
		assertCompared("01-02 p1, 02-02 p2, 03-02 expected", MONTHLY, "2025-01-02 95, 2025-02-03 95 invoiced", "", "2025-02-10");
	}

	private static void assertExpected(String expected, String plan, String payments, String day) {
		List<Payment<String>> booked = new ArrayList<>();
		for (String payment : payments.isEmpty() ? new String[0] : payments.split(", ")) {
			booked.add(new Payment<>(payment, LocalDate.parse(payment.split(" ")[0]), cents(payment.split(" ")[1]), false));
		}
		Due due = ExpectedPayments.expected(plan(plan), booked, LocalDate.parse(day));
		assertEquals(expected, due == null ? "" : days(List.of(due)));
	}

	/** The day a payment may be for. */
	public void testExpectedOnDay() {
		assertExpected("2025-02-02 95", MONTHLY, "2025-01-02 95", "2025-02-03");
		assertExpected("2025-02-02 95", MONTHLY, "2025-01-02 95", "2025-01-28");
		assertExpected("2025-02-02 95", MONTHLY, "", "2025-01-28");
		// Paid already, and the next one is far.
		assertExpected("", MONTHLY, "2025-01-02 95, 2025-02-03 95", "2025-02-05");
		assertExpected("2025-02-02 95", MONTHLY, "2025-01-02 95, 2025-03-03 95", "2025-02-05");
		assertExpected("2025-02-02 102", MONTHLY + "; 2025-02-02 102 monthly", "2025-01-02 95", "2025-02-05");
		// The later ones are paid already.
		assertExpected("2025-01-02 95", MONTHLY, "2025-02-03 95, 2025-03-03 95, 2025-04-02 95", "2025-01-02");
		// Before the plan and after its end.
		assertExpected("", MONTHLY, "", "2024-11-02");
		assertExpected("", MONTHLY + "; end 2025-01-31", "2025-01-02 95", "2025-02-03");
		// Once a year.
		assertExpected("2025-01-10 25", "2024-01-10 25 yearly", "2024-01-10 25", "2025-02-10");
		assertExpected("", "2024-01-10 25 yearly", "2024-01-10 25", "2025-05-10");
	}

	/** What did not come: only a statement tells. */
	public void testFailed() {
		assertCompared("01-02 p1, 02-02 expected, 03-02 expected, 04-02 expected", MONTHLY, "2025-01-02 95", "", "2025-03-20");
		assertCompared("01-02 p1, 02-02 expected, 03-02 expected, 04-02 expected", MONTHLY, "2025-01-02 95", "2025-01-01 2025-01-31", "2025-03-20");
		// A statement that ends on the day, that lacks one bank day, and that has them all: the Sunday counts as Monday.
		assertCompared("01-02 p1, 02-02 expected, 03-02 expected", MONTHLY, "2025-01-02 95", "2025-01-01 2025-02-02", "2025-02-20");
		assertCompared("01-02 p1, 02-02 expected, 03-02 expected", MONTHLY, "2025-01-02 95", "2025-01-01 2025-02-09", "2025-02-20");
		assertCompared("01-02 p1, 02-02 failed, 03-02 expected", MONTHLY, "2025-01-02 95", "2025-01-01 2025-02-10", "2025-02-20");
		// February is missing.
		assertCompared("01-02 p1, 02-02 expected, 03-02 p2, 04-02 expected", MONTHLY, "2025-01-02 95, 2025-03-03 95",
			"2025-01-01 2025-01-31, 2025-03-01 2025-03-31", "2025-03-31");
		// Never paid: each account has to tell.
		assertCompared("01-02 failed, 02-02 expected, 03-02 expected", MONTHLY, "", "2025-01-01 2025-02-28 | 2025-01-01 2025-01-31", "2025-02-20");
		// Known days in advance do not make up for a day that is still to come.
		assertCompared("01-02 failed, 02-02 expected", MONTHLY, "", "2025-01-01 2025-01-31", "2025-01-31");
	}

	/** An open payment may be the missing one. */
	public void testOpenPayment() {
		assertEquals("01-02 p1, 02-02 unclear, 03-02 expected",
			text(compare(MONTHLY, "2025-01-02 95", "2025-02-03", "2025-01-01 2025-02-28", "2025-02-28")));
		assertEquals("01-02 p1, 02-02 failed, 03-02 failed, 04-02 expected",
			text(compare(MONTHLY, "2025-01-02 95", "2025-01-15", "2025-01-01 2025-03-31", "2025-03-31")));
	}

	/** What was before anything is known, and what is after the end. */
	public void testBeginAndEnd() {
		// A contract from 2015.
		assertCompared("12-02 p1, 01-02 p2, 02-02 expected", "2015-03-02 95 monthly", "2024-12-02 95, 2025-01-02 95", "2024-12-01 2025-01-31", "2025-01-31");
		assertCompared("12-02 p1, 01-02 p2, 02-02 expected", "2015-03-02 95 monthly", "2024-12-02 95, 2025-01-02 95", "", "2025-01-31");
		assertCompared("02-02 expected", "2015-03-02 95 monthly", "", "", "2025-01-31");
		// Paid before the first statement: those between are not known.
		assertCompared("03-02 p1, 12-02 p2, 01-02 expected", "2015-03-02 95 monthly", "2015-03-02 95, 2024-12-02 95", "2024-12-01 2024-12-31", "2024-12-31");
		// The end on a due day, and what came after it.
		assertCompared("01-02 p1, 02-02 p2", MONTHLY + "; end 2025-02-02", "2025-01-02 95, 2025-02-03 95", FIRST_HALF, "2025-06-30");
		assertCompared("01-02 p1, 02-02 failed", MONTHLY + "; end 2025-02-02", "2025-01-02 95", FIRST_HALF, "2025-06-30");
		assertCompared("01-02 p1 + p2", MONTHLY + "; end 2025-02-01", "2025-01-02 95, 2025-02-03 95", FIRST_HALF, "2025-06-30");
		assertCompared("", MONTHLY + "; end 2025-02-01", "", "", "2025-06-30");
	}

	/** What "Dates" shows of a contract. */
	public void testNext() {
		Result<String> result = compare(MONTHLY, "2025-01-02 95, 2025-03-03 95", "", "2025-01-01 2025-01-31", "2025-06-10");
		assertEquals("The one after the last that was paid.", LocalDate.parse("2025-04-02"), result.next().due().day());
		assertTrue(result.failed().isEmpty());
		result = compare(MONTHLY, "2025-01-02 95, 2025-03-03 95", "", "2025-01-01 2025-04-30", "2025-04-30");
		assertEquals(LocalDate.parse("2025-05-02"), result.next().due().day());
		assertEquals("2025-02-02 95, 2025-04-02 95", days(result.failed().stream().map(ExpectedPayments.Day::due).toList()));
		assertNull(compare(MONTHLY + "; end 2025-01-31", "2025-01-02 95", "", "", "2025-06-10").next());
	}

	/** What looks like the number of a contract. */
	public void testNumber() {
		assertEquals("4711", ContractNumbers.propose("Vertrag 4711, Abschlag Strom Mai 2025"));
		assertEquals("4711", ContractNumbers.propose("Abschlag Strom 05/2025 4711"));
		assertEquals("WG 204", ContractNumbers.propose("Verträge WG 204, ZZ 333"));
		assertEquals("ZZ 333", ContractNumbers.propose("Beitrag Zahnzusatz ZZ 333 vom 01.05.2025"));
		assertEquals("990088", ContractNumbers.propose("Darlehen 990088, Rate Mai 2025"));
		assertEquals("20", ContractNumbers.propose("99887 Mitglied Nr. 20"));
		assertEquals("K-10-204711", ContractNumbers.propose("Kundennummer: K-10-204711 Mai"));
		assertEquals("204711", ContractNumbers.propose("KNR 204711"));
		assertNull(ContractNumbers.propose("Miete Stellplatz 12, Mai 2025"));
		assertNull(ContractNumbers.propose("Rechnung 20250117 vom 12.05.2025 über 119,00"));
		assertNull(ContractNumbers.propose("RE-2025-0117"));
		assertNull(ContractNumbers.propose("1.250 Punkte, 12.05."));
		assertNull(ContractNumbers.propose(null));
	}

}
