/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Calendar;
import java.util.Date;

import com.top_logic.basic.time.CalendarUtil;
import com.top_logic.util.Resources;

/**
 * Days as the parsers state them, and as the model stores them: as the time the day begins.
 */
final class Days {

	private Days() {
		// Static utility.
	}

	/** The day of a stored value, <code>null</code> without one. */
	static LocalDate of(Object stored) {
		if (!(stored instanceof Date date)) {
			return null;
		}
		Calendar calendar = CalendarUtil.createCalendar(date);
		return LocalDate.of(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH));
	}

	/** The time of a stored value, <code>null</code> without one. */
	static LocalDateTime timeOf(Object stored) {
		if (!(stored instanceof Date date)) {
			return null;
		}
		Calendar calendar = CalendarUtil.createCalendar(date);
		return of(date).atTime(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), calendar.get(Calendar.SECOND));
	}

	/** The day as the user reads it. A format of {@link Date}s would write it in the time zone of the server, where it may be the day before. */
	static String text(LocalDate day) {
		return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Resources.getInstance().getLocale()).format(day);
	}

	static Date stored(LocalDate day) {
		return day == null ? null : stored(day.atStartOfDay());
	}

	static Date stored(LocalDateTime time) {
		Calendar calendar = CalendarUtil.createCalendar();
		calendar.clear();
		calendar.set(time.getYear(), time.getMonthValue() - 1, time.getDayOfMonth(), time.getHour(), time.getMinute(), time.getSecond());
		return calendar.getTime();
	}

}
