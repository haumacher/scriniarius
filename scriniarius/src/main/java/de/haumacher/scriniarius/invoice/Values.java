/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Objects;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.haumacher.scriniarius.invoice.Invoice.Period;

/**
 * Makes values of the texts in the data of an invoice. What cannot be read is <code>null</code>.
 */
final class Values {

	private static final DateTimeFormatter COMPACT = DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT);

	/** Without an exponent, which could make a number of any length. */
	private static final Pattern DECIMAL = Pattern.compile("[+-]?(\\d{1,18}(\\.\\d{0,18})?|\\.\\d{1,18})");

	/** A date of XML Schema, which may state a time zone. */
	private static final Pattern XML_DATE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})(T.*|Z|[+-]\\d{2}:\\d{2})?");

	/** A date up to which is to be paid, as "zahlbar bis zum 15.01.2027". */
	private static final Pattern PAY_UNTIL = Pattern.compile(
		"\\b(?:bis|spätestens|fällig|by|until|due)(?:\\s+(?:zum|am|spätestens|on|by|date))*[\\s:]*"
			+ "(?:(\\d{1,2})\\.\\s?(\\d{1,2})\\.\\s?(\\d{4})|(\\d{4})-(\\d{2})-(\\d{2}))(?!\\d)",
		Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	/** A discount as the XRechnung writes it, in a line of its own. */
	private static final Pattern STRUCTURED_DISCOUNT = Pattern.compile("#(SKONTO|VERZUG)#[^\\r\\n]*");

	/** Then a date may be the one until which the discount is granted. */
	private static final Pattern DISCOUNT = Pattern.compile("skonto|discount|%|prozent|percent", Pattern.CASE_INSENSITIVE);

	private Values() {
		// No instances.
	}

	/** An amount, a quantity or a rate. */
	static BigDecimal decimal(String text) {
		return text != null && DECIMAL.matcher(text).matches() ? new BigDecimal(text) : null;
	}

	/** A date as UBL writes it. */
	static LocalDate xmlDate(String text) {
		if (text == null) {
			return null;
		}
		Matcher matcher = XML_DATE.matcher(text);
		if (!matcher.matches()) {
			return null;
		}
		try {
			return LocalDate.parse(matcher.group(1));
		} catch (DateTimeException ex) {
			return null;
		}
	}

	/**
	 * A date as CII writes it.
	 *
	 * @param format
	 *        The code of the format by UNTDID 2379: 102 is a day, 203 and 204 add a time. The others stand
	 *        for a week, a month or a year, which is no date.
	 */
	static LocalDate codedDate(String text, String format) {
		if (text == null) {
			return null;
		}
		if (format == null) {
			return xmlDate(text);
		}
		int length = switch (format) {
			case "102" -> 8;
			case "203" -> 12;
			case "204" -> 14;
			default -> -1;
		};
		if (text.length() != length) {
			return null;
		}
		try {
			return LocalDate.parse(text.substring(0, 8), COMPACT);
		} catch (DateTimeException ex) {
			return null;
		}
	}

	/** The period, <code>null</code> if it has neither a start nor an end. */
	static Period period(LocalDate start, LocalDate end) {
		return start == null && end == null ? null : new Period(start, end);
	}

	/**
	 * When to pay: the earliest of the dates stated, else the one date up to which the terms ask to pay.
	 *
	 * @param stated
	 *        May contain <code>null</code>.
	 * @param terms
	 *        The terms of the payment as text.
	 */
	static LocalDate dueDate(List<LocalDate> stated, List<String> terms) {
		LocalDate earliest = stated.stream().filter(Objects::nonNull).min(LocalDate::compareTo).orElse(null);
		if (earliest != null) {
			return earliest;
		}
		String text = STRUCTURED_DISCOUNT.matcher(String.join("\n", terms)).replaceAll("");
		if (DISCOUNT.matcher(text).find()) {
			return null;
		}
		List<LocalDate> dates = PAY_UNTIL.matcher(text).results().map(Values::day).distinct().toList();
		return dates.size() == 1 ? dates.get(0) : null;
	}

	private static LocalDate day(MatchResult match) {
		int first = match.group(1) != null ? 1 : 6;
		int step = first == 1 ? 1 : -1;
		try {
			return LocalDate.of(Integer.parseInt(match.group(first + 2 * step)), Integer.parseInt(match.group(first + step)),
				Integer.parseInt(match.group(first)));
		} catch (DateTimeException ex) {
			// No day of the calendar.
			return null;
		}
	}

}
