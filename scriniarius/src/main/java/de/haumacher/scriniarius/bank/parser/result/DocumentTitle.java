/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;

/**
 * The title of a document of a bank in the archive: what it is, and the security it is about or the
 * time it covers, e.g. <code>Kontoauszug Januar 2025</code>.
 *
 * <p>
 * Like the titles the archive makes by the pattern of a kind, it is in the language of the reader. The
 * parts it is made of are the ones such a pattern has, too: the kind, the
 * {@link ParseResult#subject() subject} and the {@link ParseResult#period() period}.
 * </p>
 */
public final class DocumentTitle {

	/**
	 * The most days at the end of a month without a banking day: Christmas or Easter with a weekend.
	 */
	private static final int DAYS_WITHOUT_BANKING = 5;

	private DocumentTitle() {
		// Static functions only.
	}

	/** The title in all languages of the application. */
	public static ResKey of(ParseResult result) {
		ResKey.Builder title = ResKey.builder();
		for (Locale locale : ResourcesModule.getInstance().getSupportedLocales()) {
			title.add(locale, text(result, locale));
		}
		return title.build();
	}

	/** The title in the given language. */
	public static String text(ParseResult result, Locale locale) {
		String name = ResourcesModule.getInstance().getBundle(locale).getString(result.kind().label());
		String detail = result.subject() != null ? result.subject() : time(result, locale);
		return detail == null ? name : name + " " + detail;
	}

	private static String time(ParseResult result, Locale locale) {
		Period period = result.period();
		if (period != null && period.from() != null) {
			return period(firstDay(result), period.to(), locale);
		}
		LocalDate day = period != null ? period.to() : result.date();
		return day == null ? null : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day);
	}

	/**
	 * The first day of the {@link ParseResult#period() period} for the title. A statement of April
	 * that gives its old balance as of the last banking day covers the last days of March, too, but nobody calls
	 * it the one of March and April.
	 */
	public static LocalDate firstDay(ParseResult result) {
		LocalDate from = result.period().from();
		LocalDate nextMonth = YearMonth.from(from).plusMonths(1).atDay(1);
		boolean derived = result.kind() == DocumentKind.ACCOUNT_STATEMENT && !result.period().stated();
		return derived && !from.plusDays(DAYS_WITHOUT_BANKING).isBefore(nextMonth)
			&& !nextMonth.isAfter(result.period().to()) ? nextMonth : from;
	}

	/** Whole years as years, everything else as months: what the days are is in the document. */
	private static String period(LocalDate from, LocalDate to, Locale locale) {
		if (from.getDayOfYear() == 1 && to.plusDays(1).getDayOfYear() == 1) {
			return from.getYear() == to.getYear() ? "" + to.getYear() : from.getYear() + "–" + to.getYear();
		}
		DateTimeFormatter month = DateTimeFormatter.ofPattern("MMMM yyyy", locale);
		if (YearMonth.from(from).equals(YearMonth.from(to))) {
			return month.format(to);
		}
		return from.getYear() == to.getYear()
			? DateTimeFormatter.ofPattern("MMMM", locale).format(from) + "–" + month.format(to)
			: month.format(from) + " – " + month.format(to);
	}
}
