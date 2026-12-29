/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The days on which a contract asks for money, and how much.
 *
 * <p>
 * The days of a step are counted from its first one, so that a payment on the 31st is due on the last day of a shorter month
 * and on the 31st again after it. A step ends where the next one begins, and all end with the contract: a payment on its last
 * day is still due.
 * </p>
 *
 * @param steps
 *        The steps in their order.
 * @param end
 *        The last day of the contract, <code>null</code> without one.
 */
record PaymentPlan(List<Step> steps, LocalDate end) {

	/** How often money is due. The names are those of the classifiers of the model. */
	enum Interval {

		MONTHLY("monthly", 1), QUARTERLY("quarterly", 3), HALF_YEARLY("halfYearly", 6), YEARLY("yearly", 12);

		private final String _name;

		private final int _months;

		Interval(String name, int months) {
			_name = name;
			_months = months;
		}

		int months() {
			return _months;
		}

		String modelName() {
			return _name;
		}

		static Interval named(String name) {
			for (Interval interval : values()) {
				if (interval._name.equals(name)) {
					return interval;
				}
			}
			throw new IllegalArgumentException("No interval: " + name);
		}

	}

	/**
	 * What is asked for from a day on.
	 *
	 * @param from
	 *        The day of the first payment.
	 */
	record Step(LocalDate from, long cents, Interval interval) {
		// Pure value.
	}

	/** A day money is due on. */
	record Due(LocalDate day, long cents, Interval interval) {
		// Pure value.
	}

	PaymentPlan {
		steps = steps.stream().sorted(Comparator.comparing(Step::from)).toList();
	}

	/** The days until the given one, that included. */
	List<Due> until(LocalDate last) {
		List<Due> result = new ArrayList<>();
		for (int n = 0; n < steps.size(); n++) {
			Step step = steps.get(n);
			LocalDate next = n + 1 < steps.size() ? steps.get(n + 1).from() : null;
			for (int count = 0;; count++) {
				LocalDate day = day(step, count);
				if (day.isAfter(last) || end != null && day.isAfter(end) || next != null && !day.isBefore(next)) {
					break;
				}
				result.add(new Due(day, step.cents(), step.interval()));
			}
		}
		return result;
	}

	/** The first day after the given one, <code>null</code> if nothing is due any more. */
	Due after(LocalDate day) {
		for (int n = 0; n < steps.size(); n++) {
			Step step = steps.get(n);
			LocalDate next = n + 1 < steps.size() ? steps.get(n + 1).from() : null;
			int count = 0;
			while (!day(step, count).isAfter(day)) {
				count++;
			}
			LocalDate found = day(step, count);
			if (next == null || found.isBefore(next)) {
				return end != null && found.isAfter(end) ? null : new Due(found, step.cents(), step.interval());
			}
		}
		return null;
	}

	/** What is valid on the given day: the last step that has begun, or the first one before that. */
	Step stepOn(LocalDate day) {
		Step result = null;
		for (Step step : steps) {
			if (result == null || !step.from().isAfter(day)) {
				result = step;
			}
		}
		return result;
	}

	private static LocalDate day(Step step, int count) {
		return step.from().plusMonths((long) count * step.interval().months());
	}

}
