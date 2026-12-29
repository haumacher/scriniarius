/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.LoanSheet.Answer;
import de.haumacher.scriniarius.account.LoanSheet.Change;
import de.haumacher.scriniarius.account.LoanSheet.Compared;
import de.haumacher.scriniarius.account.LoanSheet.Known;
import de.haumacher.scriniarius.account.LoanSheet.Loan;
import de.haumacher.scriniarius.account.LoanSheet.Method;
import de.haumacher.scriniarius.account.LoanSheet.Movement;
import de.haumacher.scriniarius.account.LoanSheet.Outcome;
import de.haumacher.scriniarius.account.LoanSheet.Rate;
import de.haumacher.scriniarius.account.LoanSheet.Statement;
import de.haumacher.scriniarius.account.PaymentPlan.Due;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;
import de.haumacher.scriniarius.account.PaymentPlan.Step;

/**
 * The arithmetic of loans ({@link LoanSheet}), without a database.
 *
 * <p>
 * Unless something else is said, 150,000.00 are owed at the end of 2023, at 3.6 percent, which is 0.3 percent in a month, and
 * 900.00 are paid on the 3rd of each month.
 * </p>
 */
public class TestLoanSheet extends TestCase {

	private static final PaymentPlan PLAN = new PaymentPlan(List.of(new Step(day("2024-01-03"), 90000, Interval.MONTHLY)), null);

	private static LocalDate day(String day) {
		return LocalDate.parse(day);
	}

	private static long cents(String amount) {
		return new BigDecimal(amount).movePointRight(2).longValueExact();
	}

	private static String amount(long cents) {
		return BigDecimal.valueOf(cents, 2).toPlainString();
	}

	/** Rates as "2024-01-01 3.6". */
	private static Loan loan(String day, String debt, String... rates) {
		return new Loan(day(day), cents(debt), Arrays.stream(rates).map(rate -> rate.split(" ")).map(rate -> new Rate(day(rate[0]), new BigDecimal(rate[1]))).toList(), 900);
	}

	private static Loan loan() {
		return loan("2023-12-31", "150000.00", "2024-01-03 3.6");
	}

	/** Payments as "2024-01-03 900.00". */
	private static List<Movement> paid(String... payments) {
		return Arrays.stream(payments).map(payment -> payment.split(" ")).map(payment -> new Movement(day(payment[0]), cents(payment[1]))).toList();
	}

	/** 900.00 in each month since January 2024, and more. */
	private static List<Movement> months(int number, String... further) {
		return Stream.concat(IntStream.range(0, number).mapToObj(n -> new Movement(day("2024-01-03").plusMonths(n), 90000)), paid(further).stream()).toList();
	}

	/** All days are known until the given one. */
	private static Known until(String last) {
		return known("1900-01-01", last);
	}

	private static Known known(String first, String last) {
		return new Known() {
			@Override
			public LocalDate last() {
				return last == null ? null : day(last);
			}

			@Override
			public boolean covers(LocalDate from, LocalDate to) {
				return last != null && !from.isBefore(day(first)) && !to.isAfter(last());
			}
		};
	}

	/** A statement as "A 2024-01-01 2024-12-31 5310.02 144510.02", with an answer at the end. */
	private static Statement<String> statement(String text) {
		String[] words = text.split(" ");
		return new Statement<>(words[0], day(words[1]), day(words[2]), cents(words[3]), cents(words[4]), words.length > 5 ? Answer.valueOf(words[5]) : Answer.NONE);
	}

	private static LoanSheet<String> sheet(Loan loan, List<Movement> paid, Known known, String... statements) {
		return new LoanSheet<>(loan, paid, Arrays.stream(statements).map(TestLoanSheet::statement).toList(), known);
	}

	/** What is not booked, as "2024-01-31 450.00", a correction with an exclamation mark. */
	private static String changes(LoanSheet<String> sheet) {
		return sheet.changes().stream().map(change -> change.day() + " " + amount(change.cents()) + (change.kind() == LoanSheet.Kind.CORRECTION ? "!" : "")).collect(Collectors.joining(", "));
	}

	private static long interest(LoanSheet<String> sheet) {
		return sheet.changes().stream().filter(change -> change.kind() == LoanSheet.Kind.INTEREST).mapToLong(Change::cents).sum();
	}

	/** The outcomes, as "A BOOKED 5310.02 5310.02/144510.02": what is booked, and what was calculated. */
	private static String outcomes(LoanSheet<String> sheet) {
		return sheet.compared().stream().map(compared -> compared.statement().document() + " " + compared.outcome()
			+ (compared.outcome() == Outcome.BOOKED ? " " + amount(compared.booked()) : "")
			+ (compared.debt() == null ? "" : " " + (compared.interest() == null ? "-" : amount(compared.interest().longValue())) + "/" + amount(compared.debt().longValue()))
			+ (compared.other() == null ? "" : " by " + compared.other())).collect(Collectors.joining(", "));
	}

	private static String debt(LoanSheet<String> sheet, String day) {
		return amount(sheet.debt(day(day)));
	}

	/** Two years, month by month, calculated by hand: a month has 0.3 percent of the debt at its beginning. */
	public void testTwoYears() {
		String[] expected = { "450.00 149550.00", "448.65 149098.65", "447.30 148645.95", "445.94 148191.89", "444.58 147736.47", "443.21 147279.68", "441.84 146821.52",
			"440.46 146361.98", "439.09 145901.07", "437.70 145438.77", "436.32 144975.09", "434.93 144510.02", "433.53 144043.55", "432.13 143575.68", "430.73 143106.41",
			"429.32 142635.73", "427.91 142163.64", "426.49 141690.13", "425.07 141215.20", "423.65 140738.85", "422.22 140261.07", "420.78 139781.85", "419.35 139301.20",
			"417.90 138819.10" };
		LoanSheet<String> sheet = sheet(loan(), months(24), until("2025-12-31"));
		List<String> found = new ArrayList<>();
		for (Change change : sheet.changes()) {
			assertTrue(LoanSheet.isMonthEnd(change.day()));
			found.add(amount(change.cents()) + " " + amount(sheet.debt(change.day())));
		}
		assertEquals(List.of(expected), found);
	}

	public void testKnownDays() {
		assertEquals("Nothing is known.", "", changes(sheet(loan(), List.of(), until(null))));
		assertEquals("Only whole months.", "2024-01-31 450.00", changes(sheet(loan(), months(2), until("2024-02-28"))));
		assertEquals("2024-01-31 450.00, 2024-02-29 448.65", changes(sheet(loan(), months(2), until("2024-02-29"))));
		assertEquals("Known only before the debt.", "", changes(sheet(loan(), months(2), until("2023-11-30"))));
	}

	public void testBeginning() {
		// 16 of 30 days: 150000 * 3.6 % * 15 / 360 = 225.00.
		assertEquals("2024-01-31 225.00, 2024-02-29 450.68", changes(sheet(loan("2024-01-15", "150000", "2024-01-03 3.6"), List.of(), until("2024-02-29"))));
		assertEquals("The last day of a short month.", "2024-03-31 450.00", changes(sheet(loan("2024-02-29", "150000", "2024-01-03 3.6"), List.of(), until("2024-03-31"))));
		assertEquals("The last day but one of a long month.", "2024-02-29 450.00", changes(sheet(loan("2024-01-30", "150000", "2024-01-03 3.6"), List.of(), until("2024-02-29"))));
		// What was paid until that day is no part of it.
		assertEquals("149550.00", debt(sheet(loan(), months(1, "2023-12-31 900", "2023-12-03 900"), until("2024-01-31")), "2024-01-31"));
	}

	public void testRates() {
		Loan loan = loan("2023-12-31", "150000", "2023-05-03 3.6", "2024-03-15 1.2");
		assertEquals("From the month of its day on.", "2024-01-31 450.00, 2024-02-29 451.35, 2024-03-31 150.90", changes(sheet(loan, List.of(), until("2024-03-31"))));
		assertEquals("The first one also holds before its day.", "2024-01-31 450.00", changes(sheet(loan("2023-12-31", "150000", "2024-06-03 3.6"), List.of(), until("2024-01-31"))));
		assertEquals("Without interest.", "", changes(sheet(loan("2023-12-31", "150000", "2024-06-03 0"), months(1), until("2024-01-31"))));
		// 1000.00 * 1.8 % / 12 = 1.50, 1001.50 * 0.15 % = 1.50225; 1003.00 * 0.15 % = 1.5045: 1.50.
		assertEquals("2024-01-31 1.50, 2024-02-29 1.50, 2024-03-31 1.50", changes(sheet(loan("2023-12-31", "1000", "2024-06-03 1.8"), List.of(), until("2024-03-31"))));
		// Half a cent is rounded up: 100.00 * 0.6 % / 12 = 0.05, 110.00 * 0.6 % / 12 = 0.055.
		assertEquals("2024-01-31 0.06", changes(sheet(loan("2023-12-31", "110", "2024-06-03 0.6"), List.of(), until("2024-01-31"))));
	}

	public void testMovements() {
		// An additional repayment counts from the next month on.
		LoanSheet<String> additional = sheet(loan(), months(12, "2024-06-20 5000"), until("2024-12-31"));
		assertEquals("5219.35", amount(interest(additional)));
		assertEquals("139419.35", debt(additional, "2024-12-31"));
		// Money that came back increases the debt.
		LoanSheet<String> failed = sheet(loan(), months(12, "2024-06-05 -900"), until("2024-12-31"));
		assertEquals("5326.34", amount(interest(failed)));
		assertEquals("145426.34", debt(failed, "2024-12-31"));
	}

	private static String method(Method method, String before, String last, String... payments) {
		return amount(method.interest(day(before), day(last), cents("150000"), paid(payments), new BigDecimal("3.6")));
	}

	public void testMethods() {
		assertEquals("450.00", method(Method.MONTHLY, "2023-12-31", "2024-01-31", "2024-01-03 900"));
		// 150000 for 2 days and 149100 for 28.
		assertEquals("447.48", method(Method.DAILY, "2023-12-31", "2024-01-31", "2024-01-03 900"));
		assertEquals("456.06", method(Method.ACTUAL_365, "2023-12-31", "2024-01-31", "2024-01-03 900"));
		assertEquals("462.39", method(Method.ACTUAL_360, "2023-12-31", "2024-01-31", "2024-01-03 900"));
		assertEquals("A payment on the 31st counts for the last day.", "449.91", method(Method.DAILY, "2023-12-31", "2024-01-31", "2024-01-31 900"));
		assertEquals("447.30", method(Method.DAILY, "2023-12-31", "2024-01-31", "2024-01-01 900"));
		assertEquals("February has 30 days, too.", "450.00", method(Method.DAILY, "2024-01-31", "2024-02-29"));
		assertEquals("435.00", method(Method.ACTUAL_360, "2024-01-31", "2024-02-29"));
		assertEquals("Within a month.", "150.00", method(Method.MONTHLY, "2024-01-10", "2024-01-20"));
		assertEquals("149.55", method(Method.DAILY, "2024-01-10", "2024-01-20", "2024-01-16 1000", "2024-01-20 -500"));
		assertEquals("A credit bears no interest.", "30.00", method(Method.DAILY, "2023-12-31", "2024-01-31", "2024-01-03 160000"));
	}

	public void testAgrees() {
		LoanSheet<String> sheet = sheet(loan(), months(14), until("2025-02-28"), "A 2024-01-01 2024-12-31 5310.02 144510.02");
		assertEquals("A BOOKED 5310.02 5310.02/144510.02", outcomes(sheet));
		assertEquals("The interest after it is calculated.", "2025-01-31 433.53, 2025-02-28 432.13", changes(sheet));
		assertEquals("143575.68", debt(sheet, "2025-02-28"));
		assertNull(sheet.asked());

		// One cent for each month.
		LoanSheet<String> rounded = sheet(loan(), months(13), until("2025-01-31"), "A 2024-01-01 2024-12-31 5309.90 144509.90");
		assertEquals("A BOOKED 5309.90 5310.02/144510.02", outcomes(rounded));
		assertEquals("2025-01-31 433.53", changes(rounded));
		assertEquals("A DIFFERS 5310.02/144510.02", outcomes(sheet(loan(), months(13), until("2025-01-31"), "A 2024-01-01 2024-12-31 5309.89 144509.89")));
		// The interest agrees, but the debt does not add up: the difference is visible.
		assertEquals("2024-12-31 -0.05!", changes(sheet(loan(), months(12), until("2024-12-31"), "A 2024-01-01 2024-12-31 5310.02 144509.97")));
	}

	public void testOtherMethods() {
		LoanSheet<String> daily = sheet(loan(), months(13), until("2025-01-31"), "A 2024-01-01 2024-12-31 5279.25 144479.25");
		assertEquals("A BOOKED 5279.25 5279.25/144479.25", outcomes(daily));
		assertEquals(Method.DAILY, daily.method());
		// It is used from then on: 0.01 % a day of 144479.25 for 2 days and 143579.25 for 28.
		assertEquals("2025-01-31 430.92", changes(daily));
		assertEquals(Method.ACTUAL_365, sheet(loan(), months(12), until("2024-12-31"), "A 2024-01-01 2024-12-31 5293.47 144493.47").method());
		assertEquals(Method.ACTUAL_360, sheet(loan(), months(12), until("2024-12-31"), "A 2024-01-01 2024-12-31 5368.25 144568.25").method());
		assertEquals("Before a statement agrees.", Method.MONTHLY, sheet(loan(), months(12), until("2024-12-31"), "A 2024-01-01 2024-12-31 5000 144200").method());
	}

	public void testWaits() {
		assertEquals("A WAITS", outcomes(sheet(loan(), months(11), until("2024-11-30"), "A 2024-01-01 2024-12-31 5310.02 144510.02")));
		assertEquals("A WAITS", outcomes(sheet(loan(), months(12), known("2024-03-01", "2024-12-31"), "A 2024-01-01 2024-12-31 1 2")));
		assertEquals("A WAITS", outcomes(sheet(loan(), months(12), until(null), "A 2024-01-01 2024-12-31 5310.02 144510.02")));
		assertEquals("A BEFORE -/150000.00", outcomes(sheet(loan(), months(12), until("2024-12-31"), "A 2023-01-01 2023-12-31 5310.02 150000")));
		assertEquals("A BEFORE", outcomes(sheet(loan(), months(12), until("2024-12-31"), "A 2022-01-01 2022-12-31 5310.02 150000")));
	}

	private static String cause(String statement, List<Movement> paid) {
		Compared<String> compared = sheet(loan(), paid, until("2024-12-31"), statement).asked();
		return (compared.paidMore() == null ? "-" : amount(compared.paidMore().longValue())) + " " + (compared.rate() == null ? "-" : compared.rate().toPlainString());
	}

	public void testCauses() {
		assertEquals("The payment of June is missing in the books.", "900.00 -", cause("A 2024-01-01 2024-12-31 5310.02 144510.02", months(12, "2024-06-05 -900")));
		assertEquals("The lender has not got it.", "-900.00 -", cause("A 2024-01-01 2024-12-31 5326.34 145426.34", months(12)));
		assertEquals("An additional repayment.", "5000.00 -", cause("A 2024-01-01 2024-12-31 5219.35 139419.35", months(12)));
		assertEquals("Another rate.", "0.00 3.3", cause("A 2024-01-01 2024-12-31 4860.72 144060.72", months(12)));
		assertEquals("Without interest.", "0.00 0", cause("A 2024-01-01 2024-12-31 0 139200", months(12)));
		assertEquals("More than the rounding of an interest that is calculated in another way.", "0.00 3.305", cause("A 2024-01-01 2024-12-31 4868.10 144068.10", months(12)));
	}

	public void testAnswers() {
		String[] different = { "A 2024-01-01 2024-12-31 4860.72 143160.72" };
		assertEquals("A DIFFERS 5310.02/144510.02", outcomes(sheet(loan(), months(13), until("2025-01-31"), different)));
		LoanSheet<String> taken = sheet(loan(), months(13), until("2025-01-31"), different[0] + " TAKEN");
		assertEquals("A BOOKED 4860.72 5310.02/144510.02", outcomes(taken));
		// The debt lacks 900, and January has 0.3 percent of 143160.72.
		assertEquals("2024-12-31 -900.00!, 2025-01-31 429.48", changes(taken));
		assertEquals("142690.20", debt(taken, "2025-01-31"));
		LoanSheet<String> left = sheet(loan(), months(13), until("2025-01-31"), different[0] + " LEFT");
		assertEquals("A DIFFERS 5310.02/144510.02", outcomes(left));
		assertNull(left.asked());
		assertEquals("144043.55", debt(left, "2025-01-31"));
		assertEquals("What agrees is booked whatever was said.", "A BOOKED 5310.02 5310.02/144510.02",
			outcomes(sheet(loan(), months(13), until("2025-01-31"), "A 2024-01-01 2024-12-31 5310.02 144510.02 LEFT")));
	}

	public void testSeveral() {
		String first = "A 2024-01-01 2024-12-31 5310.02 144510.02";
		String second = "B 2025-01-01 2025-12-31 5109.08 138819.10";
		for (String[] order : List.of(new String[] { first, second }, new String[] { second, first })) {
			assertEquals("A BOOKED 5310.02 5310.02/144510.02, B BOOKED 5109.08 5109.08/138819.10", outcomes(sheet(loan(), months(24), until("2025-12-31"), order)));
		}
		// Without the first one, its time stays calculated.
		LoanSheet<String> gap = sheet(loan(), months(24), until("2025-12-31"), second);
		assertEquals("B BOOKED 5109.08 5109.08/138819.10", outcomes(gap));
		assertEquals("5310.02", amount(interest(gap)));
		assertEquals("138819.10", debt(gap, "2025-12-31"));

		// The same time twice: the newest document holds.
		assertEquals("B BOOKED 5310.02 5310.02/144510.02, A COVERED by B", outcomes(sheet(loan(), months(12), until("2024-12-31"), "B 2024-01-01 2024-12-31 5310.02 144510.02", first)));
		assertEquals("B DIFFERS 5310.02/144510.02, A COVERED by B", outcomes(sheet(loan(), months(12), until("2024-12-31"), "B 2024-01-01 2024-12-31 5000 144510.02", first)));

		// Half a year, and then the whole one: the rest is booked. 450.00 + 448.65 + 447.30 + 445.94 + 444.58 + 443.21 = 2679.68.
		LoanSheet<String> half = sheet(loan(), months(12), until("2024-12-31"), first, "H 2024-01-01 2024-06-30 2679.68 147279.68");
		assertEquals("H BOOKED 2679.68 2679.68/147279.68, A BOOKED 2630.34 2630.34/144510.02", outcomes(half));
		assertEquals("", changes(half));
		assertEquals("A BOOKED 5310.02 5310.02/144510.02, Q COVERED by A",
			outcomes(sheet(loan(), months(12), until("2024-12-31"), "Q 2024-10-01 2024-12-31 1308.95 144510.02", first)));
	}

	public void testOtherPeriods() {
		// The debt is entered for the end of March. The interest until then is not known, so only the debt is compared.
		Loan loan = loan("2024-03-31", "148645.95", "2024-01-03 3.6");
		assertEquals("A BOOKED 3964.07 -/144510.02", outcomes(sheet(loan, months(12), until("2024-12-31"), "A 2024-01-01 2024-12-31 5310.02 144510.02")));
		assertEquals("A DIFFERS -/144510.02", outcomes(sheet(loan, months(12), until("2024-12-31"), "A 2024-01-01 2024-12-31 5310.02 143610.02")));
		// Taken over, what was calculated is booked, and the rest is a correction.
		LoanSheet<String> taken = sheet(loan, months(12), until("2024-12-31"), "A 2024-01-01 2024-12-31 5310.02 143610.02 TAKEN");
		assertEquals("A BOOKED 3964.07 -/144510.02", outcomes(taken));
		assertEquals("2024-12-31 -900.00!", changes(taken));

		// From the middle of a month to that of another one. 145901.07 * 0.3 % / 2 = 218.85 until 15 October.
		LoanSheet<String> middle = sheet(loan(), months(12), until("2024-12-31"), "A 2024-01-01 2024-10-15 4219.92 145219.92");
		assertEquals("A BOOKED 4219.92 4219.92/145219.92", outcomes(middle));
		assertEquals("2024-10-31 217.83, 2024-11-30 436.31, 2024-12-31 434.92", changes(middle));
	}

	/** The last payment, as "2024-03-03 714.46". */
	private static String last(Loan loan, List<Movement> paid, Known known, String... statements) {
		Due due = sheet(loan, paid, known, statements).lastDue(PLAN, 25);
		return due == null ? null : due.day() + " " + amount(due.cents());
	}

	public void testEnd() {
		// 2500.00 + 7.50 - 900.00 = 1607.50; + 4.82 - 900.00 = 712.32; + 2.14.
		Loan loan = loan("2023-12-31", "2500", "2024-01-03 3.6");
		assertEquals("2024-03-03 714.46", last(loan, List.of(), until(null)));
		assertEquals("2024-03-03 714.46", last(loan, months(1), until("2024-01-10")));
		assertEquals("2024-03-03 714.46", last(loan, months(1), until("2024-01-31")));
		assertEquals("2024-03-03 714.46", last(loan, months(2), until("2024-02-10")));
		assertEquals("2024-03-03 714.46", last(loan, months(2), until("2024-03-01")));
		String[] paid = { "2024-01-03 900", "2024-02-03 900", "2024-03-04 714.46" };
		assertEquals("2024-03-03 714.46", last(loan, paid(paid), until("2024-03-10")));
		assertEquals("2024-03-03 714.46", last(loan, paid(paid), until("2024-09-30")));
		assertEquals("0.00", debt(sheet(loan, paid(paid), until("2024-09-30")), "2024-09-30"));
		// The lender counts the days of the last month: nobody is asked about two euros.
		assertEquals("2024-03-03 712.52", last(loan, paid(paid[0], paid[1], "2024-03-04 712.52"), until("2024-09-30")));
		// Paid off by an additional payment.
		assertEquals("2024-02-03 900.00", last(loan, paid(paid[0], paid[1], "2024-02-20 714"), until("2024-09-30")));
		assertEquals("An additional repayment brings the end nearer.", "2024-02-03 609.32", last(loan, months(1, "2024-01-20 1000"), until("2024-01-31")));
		assertNull("Too far away.", last(loan(), months(12), until("2024-12-31")));
	}

	/** 360 months, more than any loan has: that they are calculated once is a matter of {@link Loans}. */
	public void testLong() {
		long start = System.nanoTime();
		LoanSheet<String> sheet = sheet(loan(), months(360), until("2053-12-31"));
		assertTrue(sheet.changes().size() > 200);
		assertNotNull(sheet.lastDue(PLAN, 25));
		assertTrue("Milliseconds, not seconds.", System.nanoTime() - start < 2_000_000_000L);
	}

}
