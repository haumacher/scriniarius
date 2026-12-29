/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * The days of an account whose bookings are known for sure, since statements cover them.
 *
 * <p>
 * Statements that follow each other cover the time as a whole, also if only a weekend is between them. Any other day
 * between them is not known: something may be missing there.
 * </p>
 */
final class CoveredDays {

	/** The days from the first to the last one, both included. */
	record Period(LocalDate from, LocalDate to) {
		// Pure value.
	}

	private final List<Period> _periods = new ArrayList<>();

	CoveredDays(Collection<Period> periods) {
		for (Period period : periods.stream().filter(period -> !period.to().isBefore(period.from())).sorted(Comparator.comparing(Period::from)).toList()) {
			Period last = _periods.isEmpty() ? null : _periods.get(_periods.size() - 1);
			if (last == null || BankDays.onOrAfter(last.to().plusDays(1)).isBefore(period.from())) {
				_periods.add(period);
			} else if (period.to().isAfter(last.to())) {
				_periods.set(_periods.size() - 1, new Period(last.from(), period.to()));
			}
		}
	}

	boolean isEmpty() {
		return _periods.isEmpty();
	}

	/** The first day known. There has to be one. */
	LocalDate first() {
		return _periods.get(0).from();
	}

	/** The last day known. There has to be one. */
	LocalDate last() {
		return _periods.get(_periods.size() - 1).to();
	}

	/** Whether all days from the first to the last one are known. */
	boolean covers(LocalDate from, LocalDate to) {
		return _periods.stream().anyMatch(period -> !period.from().isAfter(from) && !period.to().isBefore(to));
	}

}
