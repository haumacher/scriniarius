/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * Days on which banks book. Only weekends are left out: which days are holidays differs from place to place, so what depends
 * on them has to allow for some more days.
 */
final class BankDays {

	private BankDays() {
		// Static utility.
	}

	static boolean isBankDay(LocalDate day) {
		return day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY;
	}

	/** The day itself or the next one on which banks book. */
	static LocalDate onOrAfter(LocalDate day) {
		LocalDate result = day;
		while (!isBankDay(result)) {
			result = result.plusDays(1);
		}
		return result;
	}

	/** The day itself or the last one on which banks book. */
	static LocalDate onOrBefore(LocalDate day) {
		LocalDate result = day;
		while (!isBankDay(result)) {
			result = result.minusDays(1);
		}
		return result;
	}

	/** The day the given number of bank days before the given one. */
	static LocalDate minus(LocalDate day, int number) {
		LocalDate result = onOrBefore(day);
		for (int n = 0; n < number; n++) {
			result = onOrBefore(result.minusDays(1));
		}
		return result;
	}

	/** The day the given number of bank days after the given one. */
	static LocalDate plus(LocalDate day, int number) {
		LocalDate result = onOrAfter(day);
		for (int n = 0; n < number; n++) {
			result = onOrAfter(result.plusDays(1));
		}
		return result;
	}

}
