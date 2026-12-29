/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.haumacher.scriniarius.account.PaymentPlan.Due;

/**
 * Compares the plan of a contract with what was paid: which day was paid by which payment, which one is still expected, and
 * on which one the payment did not come. Nothing of it is stored.
 *
 * <p>
 * A payment is for the day next to it. It may be up to half an interval early, at most {@link #MAX_EARLY_DAYS} days, and as
 * many days late as an interval has, at least {@link #MIN_LATE_MONTHS} months: who has skipped a month may pay two at once.
 * A day early counts as two late ones, since payments are late more often. The nearest pairs are found first. So one payment
 * too many does not shift all the others by a month, as it would if every day had to get one.
 * </p>
 * <p>
 * The amounts decide in this order:
 * </p>
 * <ol>
 * <li>A payment of the amount that is due pays one day, whatever others there are.</li>
 * <li>One of the sum of several unpaid days that follow each other pays them all.</li>
 * <li>Several payments near an unpaid day that add up to its amount pay it together.</li>
 * <li>A payment of another amount pays a day only if it is near, and neither less than half nor more than twice of what is
 * due: a new amount is like that, a fee is not. One that has an invoice does not: the invoice says why the amount is what it
 * is.</li>
 * <li>More than twice of what is due pays a day only if it was paid about then, {@link #LARGE_DAYS_EARLY} days before to
 * {@link #LARGE_DAYS_LATE} days after it: it is a debit that is for another contract, too. At any other time, it is an additional
 * payment.</li>
 * </ol>
 * <p>
 * All other payments belong to no day, e.g. money that came back.
 * </p>
 *
 * <p>
 * A payment has not come only if statements cover its day and the {@link #LATE_BANK_DAYS} bank days after it. That is more
 * than a debit takes that is due on a weekend, with a holiday behind it. Until then it is expected, however old the day is.
 * </p>
 *
 * @param <P>
 *        The type of a payment.
 */
final class ExpectedPayments<P> {

	static final int MAX_EARLY_DAYS = 45;

	static final int MIN_LATE_MONTHS = 3;

	/** How many days before its day much more than what is due may be paid for it. */
	static final int LARGE_DAYS_EARLY = 3;

	/** How many days after its day much more than what is due may be paid for it. */
	static final int LARGE_DAYS_LATE = 7;

	/** How many bank days after its day a payment is waited for. */
	static final int LATE_BANK_DAYS = 5;

	enum State {

		PAID("paid"),

		/** Not paid, as far as is known. */
		EXPECTED("expected"),

		/** Not on the account, but an open payment may be it. */
		UNCLEAR("unclear"),

		/** Not paid, and statements show that. */
		FAILED("failed");

		private final String _name;

		State(String name) {
			_name = name;
		}

		/** The name in the result of a script. */
		String scriptName() {
			return _name;
		}

	}

	/**
	 * Money that was paid.
	 *
	 * @param isInvoiced
	 *        Whether it pays an invoice.
	 */
	record Payment<P>(P object, LocalDate day, long cents, boolean isInvoiced) {
		// Pure value.
	}

	/**
	 * A day of the plan that was paid with another amount.
	 *
	 * @param cents
	 *        What was paid.
	 */
	record Difference<P>(Due due, P payment, long cents) {
		// Pure value.
	}

	/**
	 * A day of the plan.
	 *
	 * @param payments
	 *        What it was paid by. A payment for several days is with each of them.
	 */
	record Day<P>(Due due, State state, List<P> payments) {
		// Pure value.
	}

	/**
	 * The days of the plan in their order, up to the next one that is to come.
	 *
	 * @param further
	 *        The payments that belong to no day.
	 * @param differing
	 *        The days paid with another amount, in their order.
	 */
	record Result<P>(List<Day<P>> days, List<P> further, List<Difference<P>> differing) {

		/** The next payment that is expected after the last one that was paid, <code>null</code> if there is none. */
		Day<P> next() {
			Day<P> result = null;
			for (Day<P> day : days) {
				if (day.state() == State.PAID) {
					result = null;
				} else if (result == null && day.state() != State.FAILED) {
					result = day;
				}
			}
			return result;
		}

		/** The payments that did not come. */
		List<Day<P>> failed() {
			return days.stream().filter(day -> day.state() == State.FAILED).toList();
		}

	}

	private record Pair<P>(Due due, Payment<P> payment, long distance) {
		// Pure value.
	}

	private final List<Due> _days;

	/** What is left, in the order of the days. */
	private final Set<Payment<P>> _left;

	private final Map<Due, List<P>> _paid = new HashMap<>();

	private final List<Difference<P>> _differing = new ArrayList<>();

	private ExpectedPayments(List<Due> days, Collection<Payment<P>> payments) {
		_days = days;
		_left = new LinkedHashSet<>(payments);
	}

	/**
	 * Compares a plan with payments.
	 *
	 * @param booked
	 *        What was paid on the contract.
	 * @param open
	 *        The days of open payments that name the partner. One of them may be what is missing.
	 * @param accounts
	 *        The days known of each account the money may come from.
	 */
	static <P> Result<P> compare(PaymentPlan plan, Collection<Payment<P>> booked, Collection<LocalDate> open, Collection<CoveredDays> accounts,
			LocalDate today) {
		List<Payment<P>> payments = booked.stream().sorted(Comparator.comparing(Payment::day)).toList();
		LocalDate last = payments.isEmpty() || payments.get(payments.size() - 1).day().isBefore(today) ? today : payments.get(payments.size() - 1).day();
		List<Due> days = new ArrayList<>(plan.until(last.plusDays(MAX_EARLY_DAYS)));
		Due after = plan.after(last.plusDays(MAX_EARLY_DAYS));
		if (after != null) {
			days.add(after);
		}

		ExpectedPayments<P> comparison = new ExpectedPayments<>(days, payments);
		comparison.assign();

		LocalDate begin = begin(payments, accounts, today);
		List<Day<P>> result = new ArrayList<>();
		boolean ahead = false;
		for (Due due : days) {
			List<P> paidBy = comparison._paid.get(due);
			if (paidBy != null) {
				result.add(new Day<>(due, State.PAID, paidBy));
			} else if (!ahead && !due.day().isBefore(begin)) {
				result.add(new Day<>(due, state(due, open, accounts), List.of()));
				// One day ahead is enough.
				ahead = !due.day().isBefore(today);
			}
		}
		return new Result<>(result, comparison._left.stream().map(Payment::object).toList(),
			comparison._differing.stream().sorted(Comparator.comparing(difference -> difference.due().day())).toList());
	}

	/**
	 * The day of the plan a payment on the given day would be for, whatever its amount: the nearest one that is not paid yet, if
	 * it is near.
	 *
	 * @param booked
	 *        What was paid on the contract besides, at least around that day.
	 * @return <code>null</code> if nothing is due then.
	 */
	static <P> Due expected(PaymentPlan plan, Collection<Payment<P>> booked, LocalDate day) {
		// Later payments need their own days, too. Otherwise they would be taken for this one, only late.
		LocalDate last = booked.stream().map(Payment::day).filter(day::isBefore).max(Comparator.naturalOrder()).orElse(day);
		ExpectedPayments<P> comparison =
			new ExpectedPayments<>(plan.until(last.plusDays(MAX_EARLY_DAYS)), booked.stream().sorted(Comparator.comparing(Payment::day)).toList());
		comparison.assign();
		return comparison.unpaid().stream().filter(due -> isNear(due, day)).min(Comparator.comparingLong(due -> distance(due, day))).orElse(null);
	}

	/**
	 * The first day of interest: a contract may be much older than what is known of the accounts. If each of several accounts
	 * has to tell that a payment did not come, that is the first day of the last one.
	 */
	private static <P> LocalDate begin(List<Payment<P>> payments, Collection<CoveredDays> accounts, LocalDate today) {
		LocalDate covered = accounts.stream().filter(account -> !account.isEmpty()).map(CoveredDays::first).max(Comparator.naturalOrder()).orElse(null);
		if (covered != null) {
			return covered;
		}
		return payments.isEmpty() || payments.get(0).day().isAfter(today) ? today : payments.get(0).day();
	}

	private static State state(Due due, Collection<LocalDate> open, Collection<CoveredDays> accounts) {
		LocalDate from = BankDays.onOrBefore(due.day());
		LocalDate to = BankDays.plus(due.day(), LATE_BANK_DAYS);
		if (accounts.isEmpty() || !accounts.stream().allMatch(account -> account.covers(from, to))) {
			return State.EXPECTED;
		}
		return open.stream().anyMatch(day -> isNear(due, day)) ? State.UNCLEAR : State.FAILED;
	}

	private void assign() {
		pair((due, payment) -> due.cents() == payment.cents() && isInTime(due, payment.day()));
		paySeveral();
		payTogether();
		pair((due, payment) -> !payment.isInvoiced() && isSimilar(payment.cents(), due.cents()) && isNear(due, payment.day()));
		pair((due, payment) -> !payment.isInvoiced() && payment.cents() > due.cents() * 2 && isNear(due, payment.day())
			&& !payment.day().isBefore(due.day().minusDays(LARGE_DAYS_EARLY)) && !payment.day().isAfter(due.day().plusDays(LARGE_DAYS_LATE)));
	}

	/** Whether it may be the same with another amount: neither less than half nor more than twice. */
	static boolean isSimilar(long paid, long due) {
		return paid * 2 >= due && paid <= due * 2;
	}

	private interface Fit<P> {
		boolean test(Due due, Payment<P> payment);
	}

	/** Finds one payment for each day, the nearest first, of equally near ones the first. */
	private void pair(Fit<P> fit) {
		List<Pair<P>> pairs = new ArrayList<>();
		for (Due due : unpaid()) {
			for (Payment<P> payment : _left) {
				if (fit.test(due, payment)) {
					pairs.add(new Pair<>(due, payment, distance(due, payment.day())));
				}
			}
		}
		pairs.sort(Comparator.comparingLong(Pair::distance));
		for (Pair<P> pair : pairs) {
			if (!_paid.containsKey(pair.due()) && _left.remove(pair.payment())) {
				_paid.put(pair.due(), List.of(pair.payment().object()));
				if (pair.payment().cents() != pair.due().cents()) {
					_differing.add(new Difference<>(pair.due(), pair.payment().object(), pair.payment().cents()));
				}
			}
		}
	}

	private void paySeveral() {
		for (Payment<P> payment : List.copyOf(_left)) {
			List<Due> unpaid = unpaid().stream().filter(due -> isInTime(due, payment.day())).toList();
			List<Due> best = null;
			for (int start = 0; start < unpaid.size(); start++) {
				long sum = 0;
				for (int end = start; end < unpaid.size() && sum < payment.cents(); end++) {
					sum += unpaid.get(end).cents();
					// The last days that fit: what is nearest to the payment.
					if (sum == payment.cents() && end > start) {
						best = unpaid.subList(start, end + 1);
					}
				}
			}
			if (best != null) {
				best.forEach(due -> _paid.put(due, List.of(payment.object())));
				_left.remove(payment);
			}
		}
	}

	private void payTogether() {
		for (Due due : unpaid()) {
			List<Payment<P>> near = _left.stream().filter(payment -> payment.cents() > 0 && isNear(due, payment.day())).toList();
			if (near.size() > 1 && near.stream().mapToLong(Payment::cents).sum() == due.cents()) {
				near.forEach(_left::remove);
				_paid.put(due, near.stream().map(Payment::object).toList());
			}
		}
	}

	private List<Due> unpaid() {
		return _days.stream().filter(due -> !_paid.containsKey(due)).toList();
	}

	/** Whether a payment on the day may be for the due day at all. */
	private static boolean isInTime(Due due, LocalDate day) {
		return !day.isBefore(due.day().minusDays(early(due))) && day.isBefore(due.day().plusMonths(lateMonths(due.interval())));
	}

	/** Within how many months after its day a payment may still be for it. */
	static int lateMonths(PaymentPlan.Interval interval) {
		return Math.max(MIN_LATE_MONTHS, interval.months());
	}

	/** As {@link #lateMonths(PaymentPlan.Interval)}, for each payment of the plan. */
	static int lateMonths(PaymentPlan plan) {
		return plan.steps().stream().mapToInt(step -> lateMonths(step.interval())).max().orElse(MIN_LATE_MONTHS);
	}

	/** Whether the day is next to the due day, and not to one before or after it. */
	private static boolean isNear(Due due, LocalDate day) {
		return Math.abs(ChronoUnit.DAYS.between(due.day(), day)) <= early(due);
	}

	private static int early(Due due) {
		return Math.min(due.interval().months() * 15, MAX_EARLY_DAYS);
	}

	private static long distance(Due due, LocalDate day) {
		long days = ChronoUnit.DAYS.between(due.day(), day);
		return days < 0 ? -2 * days : days;
	}

}
