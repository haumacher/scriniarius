/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import de.haumacher.scriniarius.account.ExpectedPayments.Day;
import de.haumacher.scriniarius.account.ExpectedPayments.Payment;
import de.haumacher.scriniarius.account.ExpectedPayments.Result;

/**
 * Compares the advance payments a bill deducts with what was paid on its contract in the period of the bill.
 *
 * <p>
 * A payment belongs to the period by the day of the plan it is for: the one of December may come in January. One that is for no day
 * belongs to it by its own day. A payment with an invoice is no advance payment.
 * </p>
 */
final class AdvancePayments {

	/** As <code>scriniariusPeriod</code> writes it. A person may write another dash. */
	private static final Pattern PERIOD = Pattern.compile("(?:(\\d{1,2})/)?(\\d{4})(?:\\s*[-\u2013\u2014]\\s*(?:(\\d{1,2})/)?(\\d{4}))?");

	private AdvancePayments() {
		// Static utility.
	}

	/** The months of a bill, both included. */
	record Period(YearMonth from, YearMonth to) {

		/** The period a text states, <code>null</code> if it is none. */
		static Period of(String text) {
			Matcher matcher = text == null ? null : PERIOD.matcher(text.strip());
			if (matcher == null || !matcher.matches()) {
				return null;
			}
			boolean isSingle = matcher.group(4) == null;
			YearMonth from = month(matcher.group(1), matcher.group(2), 1);
			YearMonth to = isSingle ? month(matcher.group(1), matcher.group(2), 12) : month(matcher.group(3), matcher.group(4), 12);
			return from == null || to == null || to.isBefore(from) ? null : new Period(from, to);
		}

		private static YearMonth month(String month, String year, int otherwise) {
			int number = month == null ? otherwise : Integer.parseInt(month);
			return number < 1 || number > 12 ? null : YearMonth.of(Integer.parseInt(year), number);
		}

		LocalDate first() {
			return from.atDay(1);
		}

		LocalDate last() {
			return to.atEndOfMonth();
		}

		private boolean contains(LocalDate day) {
			return !day.isBefore(first()) && !day.isAfter(last());
		}

		/**
		 * The periods that may be meant. One from the middle of March to the middle of the next March has thirteen months as it is
		 * written, but only twelve payments.
		 */
		private List<Period> possible() {
			boolean isSplit = to.isAfter(from) && to.getMonthValue() == from.getMonthValue();
			return isSplit ? List.of(new Period(from, to.minusMonths(1)), new Period(from.plusMonths(1), to), this) : List.of(this);
		}

	}

	/**
	 * What was paid in advance, in cents.
	 *
	 * @param expected
	 *        What the bill deducts.
	 * @return The sum that agrees with it, otherwise the one that is most likely.
	 */
	static <P> long paid(Result<P> compared, Collection<Payment<P>> booked, Period period, long expected) {
		List<Long> sums = new ArrayList<>();
		for (Period possible : period.possible()) {
			sums.addAll(sums(compared, booked, possible));
		}
		return sums.contains(Long.valueOf(expected)) ? expected : sums.get(0).longValue();
	}

	private static <P> Set<Long> sums(Result<P> compared, Collection<Payment<P>> booked, Period period) {
		Map<P, Payment<P>> byObject = booked.stream().collect(Collectors.toMap(Payment::object, Function.identity()));
		Map<P, Long> days = compared.days().stream().flatMap(day -> day.payments().stream()).collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
		long sum = 0;
		Set<P> counted = new HashSet<>();
		for (Day<P> day : compared.days()) {
			if (!period.contains(day.due().day())) {
				continue;
			}
			for (P payment : day.payments()) {
				if (days.get(payment).longValue() > 1) {
					// One for several days, which may be only partly in the period.
					sum += day.due().cents();
				} else if (counted.add(payment)) {
					sum += byObject.get(payment).cents();
				}
			}
		}
		List<Payment<P>> further = compared.further().stream().map(byObject::get).filter(payment -> !payment.isInvoiced() && period.contains(payment.day())).toList();
		long more = further.stream().mapToLong(Payment::cents).filter(cents -> cents > 0).sum();
		long back = further.stream().mapToLong(Payment::cents).filter(cents -> cents < 0).sum();
		// Money that came back is a debit that failed, or the credit of the last bill.
		return new LinkedHashSet<>(List.of(Long.valueOf(sum + more + back), Long.valueOf(sum + more)));
	}

}
