/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.AdvancePayments.Period;
import de.haumacher.scriniarius.account.ExpectedPayments.Payment;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;
import de.haumacher.scriniarius.account.PaymentPlan.Step;

/** What was paid in advance for a bill ({@link AdvancePayments}), without a database. */
public class TestAdvancePayments extends TestCase {

	/** 95 each month since the third of January 2024. */
	private static final PaymentPlan PLAN = new PaymentPlan(List.of(new Step(LocalDate.parse("2024-01-03"), 9500, Interval.MONTHLY)), null);

	/** A payment as "2025-01-03 95", with an invoice "2025-01-03 95!". */
	private static Payment<String> payment(String text) {
		String[] words = text.split(" ");
		return new Payment<>(text, LocalDate.parse(words[0]), Cents.of(Double.parseDouble(words[1].replace("!", ""))), text.endsWith("!"));
	}

	/** The payments of the months of 2025 and more. */
	private static List<Payment<String>> months(int from, int to, String... further) {
		return Stream.concat(IntStream.rangeClosed(from, to).mapToObj(month -> String.format("2025-%02d-03 95", Integer.valueOf(month))), Stream.of(further))
			.map(TestAdvancePayments::payment).toList();
	}

	private static void assertPaid(double expected, String period, double bill, List<Payment<String>> booked) {
		long paid = AdvancePayments.paid(ExpectedPayments.compare(PLAN, booked, List.of(), List.of(), LocalDate.parse("2026-03-10")), booked, Period.of(period), Cents.of(bill));
		assertEquals(period + " " + booked, Cents.of(expected), paid);
	}

	public void testPaid() {
		assertPaid(1140, "2025", 1140, months(1, 12));
		assertPaid(1045, "2025", 1140, months(1, 11));
		assertPaid(1140, "2025", 1045, months(1, 12));
		assertPaid(570, "01/2025\u201306/2025", 570, months(1, 12));
		// That of December comes in January, and is for December.
		assertPaid(1140, "2025", 1140, months(1, 11, "2026-01-05 95", "2026-01-06 95"));
		// The last one of the year before is late.
		assertPaid(1140, "2025", 1140, months(1, 12, "2025-01-02 95"));
		// One for two months.
		assertPaid(1140, "2025", 1140, months(1, 10, "2025-11-05 190"));
	}

	public void testFurther() {
		// An additional payment, and what paid an invoice.
		assertPaid(1190, "2025", 1190, months(1, 12, "2025-06-20 50"));
		assertPaid(1140, "2025", 1140, months(1, 12, "2025-06-20 60!"));
		// A debit that failed and was repeated.
		assertPaid(1140, "2025", 1140, months(1, 12, "2025-06-04 -95", "2025-06-20 95"));
		// The credit of the last bill.
		assertPaid(1140, "2025", 1140, months(1, 12, "2025-02-20 -40"));
	}

	/** From the middle of a month to the middle of the same month a year later, twelve payments are due and not thirteen. */
	public void testSplitMonth() {
		List<Payment<String>> booked = months(1, 12, "2026-01-03 95", "2026-02-03 95");
		assertPaid(1140, "02/2025\u201302/2026", 1140, booked);
		assertPaid(1235, "02/2025\u201302/2026", 1235, booked);
		assertPaid(1140, "02/2025\u201302/2026", 1000, booked);
	}

	public void testPeriod() {
		assertEquals("2025-01-01 2025-12-31", text("2025"));
		assertEquals("2024-01-01 2025-12-31", text("2024\u20132025"));
		assertEquals("2025-08-01 2025-08-31", text("08/2025"));
		assertEquals("2024-04-01 2025-03-31", text("04/2024\u201303/2025"));
		assertEquals("2024-04-01 2025-03-31", text(" 4/2024 - 3/2025 "));
		assertNull(Period.of(null));
		assertNull(Period.of("Winter 2025"));
		assertNull(Period.of("13/2025"));
		assertNull(Period.of("04/2025\u201303/2025"));
	}

	private static String text(String period) {
		Period found = Period.of(period);
		return found.first() + " " + found.last();
	}

}
