/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Blocks converting the texts of German bank documents to values.
 */
public final class ValueParsers {

	private static final String NUMBER = "[+\\-]?\\s*(?:\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,\\d+)?";

	private static final Pattern DECIMAL = Pattern.compile("^" + NUMBER + "$");

	private static final Pattern MONEY = Pattern.compile("^([A-Z]{3})\\s+(" + NUMBER + ")$");

	private static final Pattern QUANTITY = Pattern.compile("^(\\S+)\\s+(" + NUMBER + ")$");

	private static final Pattern DATE = Pattern.compile("(\\d{2})\\.(\\d{2})\\.(\\d{4})");

	private static final Pattern TIME = Pattern.compile("(\\d{2}):(\\d{2})(?::(\\d{2}))?");

	private static final Pattern ISIN_WKN = Pattern.compile("^([A-Z]{2}[A-Z0-9]{9}\\d)\\s*\\(([A-Z0-9]{6})\\)$");

	private static final Pattern ISIN_WKN_LABELLED =
		Pattern.compile("^ISIN\\s+([A-Z]{2}[A-Z0-9]{9}\\d)\\s*/\\s*WKN\\s+([A-Z0-9]{6})$");

	private static final Pattern AMOUNT_UNIT = Pattern.compile("^(" + NUMBER + ")\\s*([^\\s\\d.,+\\-]\\S*)$");

	private static final Pattern ISIN = Pattern.compile("^[A-Z]{2}[A-Z0-9]{9}\\d$");

	private static final Pattern IBAN = Pattern.compile("^[A-Z]{2}\\d{2}[A-Z0-9]{11,30}$");

	private static final Pattern ISIN_IN_TEXT =
		Pattern.compile("(?<![A-Z0-9])[A-Z]{2}[A-Z0-9]{9}\\d(?![A-Z0-9])");

	/** Sign, number, sign; before and behind them a unit without digits. */
	private static final Pattern ONE_NUMBER = Pattern.compile("(?:[\\p{L}€$£%.]+\\s+|[€$£])?([+\\-\u2212])?\\s*"
		+ "((?:\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,\\d+)?)\\s*([+\\-\u2212])?(?:\\s*[\\p{L}€$£%*][\\p{L}€$£%*.]*)*");

	private static final Pattern UNSIGNED = Pattern.compile("(?:\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,\\d+)?");

	private static final Pattern AMOUNT_TOKEN = Pattern.compile("[+\\-\u2212]|[^\\s+\\-\u2212]+");

	private static final Pattern CURRENCY_TOKEN = Pattern.compile("\\p{L}{1,5}|[\u20AC$\u00A3]");

	private static final Pattern ANY_DATE =
		Pattern.compile("(?<![\\d.,])(\\d{1,2})\\.(\\d{1,2})\\.(?:(\\d{4}|\\d{2})(?!\\d|\\.\\d))?(?![\\d,])");

	private static final Pattern IBAN_IN_TEXT = Pattern.compile(
		"(?<![A-Za-z0-9])[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,3})?(?![A-Za-z0-9])");

	/**
	 * An amount of a bank statement with the currency or unit printed with it.
	 *
	 * @param amount
	 *        The amount, negative for a debit.
	 * @param currency
	 *        The currency or unit as printed (<code>EUR</code>, <code>Euro</code>, a symbol),
	 *        <code>null</code> if none is printed.
	 */
	public record BankAmount(BigDecimal amount, String currency) {
		// Pure data.
	}

	/**
	 * An amount with its ISO currency code.
	 */
	public record Money(BigDecimal amount, String currency) {
		// Pure data.
	}

	/**
	 * An amount with its unit, e.g. a number of shares.
	 */
	public record Quantity(BigDecimal amount, String unit) {
		// Pure data.
	}

	/**
	 * An ISIN with the WKN given with it.
	 */
	public record IsinWkn(String isin, String wkn) {
		// Pure data.
	}

	private ValueParsers() {
		// Static functions only.
	}

	/**
	 * Parses a German decimal number: <code>1.267,10</code>, <code>87,67325</code>,
	 * <code>- 7,87</code>.
	 *
	 * @throws ParseBlockException
	 *         If the text is no such number.
	 */
	public static BigDecimal decimal(String text) {
		String value = required(text, "Decimal number");
		if (!DECIMAL.matcher(value).matches()) {
			throw new ParseBlockException("Decimal number expected", text);
		}
		return new BigDecimal(value.replaceAll("\\s", "").replace(".", "").replace(",", "."));
	}

	/**
	 * Parses an amount of money written as currency code followed by a German decimal number:
	 * <code>EUR 1.267,10</code>, <code>EUR - 7,87</code>.
	 *
	 * @throws ParseBlockException
	 *         If the text has another form.
	 */
	public static Money money(String text) {
		Matcher matcher = MONEY.matcher(required(text, "Money"));
		if (!matcher.matches()) {
			throw new ParseBlockException("Money (currency and amount) expected", text);
		}
		return new Money(decimal(matcher.group(2)), matcher.group(1));
	}

	/**
	 * Parses a quantity written as unit followed by a German decimal number:
	 * <code>Stück 1,80072</code>.
	 *
	 * @throws ParseBlockException
	 *         If the text has another form.
	 */
	public static Quantity quantity(String text) {
		Matcher matcher = QUANTITY.matcher(required(text, "Quantity"));
		if (!matcher.matches()) {
			throw new ParseBlockException("Quantity (unit and amount) expected", text);
		}
		return new Quantity(decimal(matcher.group(2)), matcher.group(1));
	}

	/**
	 * Parses an amount written as German decimal number followed by its unit or currency:
	 * <code>20 Stück</code>, <code>297,55 EUR</code>, <code>+1.267,10 EUR</code>. This is the order
	 * of tables and web views; {@link #money(String)} and {@link #quantity(String)} read the order of
	 * forms (unit first).
	 *
	 * @throws ParseBlockException
	 *         If the text has another form.
	 */
	public static Quantity amountUnit(String text) {
		Matcher matcher = AMOUNT_UNIT.matcher(required(text, "Amount with unit"));
		if (!matcher.matches()) {
			throw new ParseBlockException("Amount followed by its unit expected", text);
		}
		return new Quantity(decimal(matcher.group(1)), matcher.group(2));
	}

	/**
	 * Parses the first German date (<code>dd.MM.yyyy</code>) in the given text.
	 *
	 * @throws ParseBlockException
	 *         If the text contains no valid date.
	 */
	public static LocalDate date(String text) {
		Matcher matcher = DATE.matcher(required(text, "Date"));
		if (!matcher.find()) {
			throw new ParseBlockException("Date (dd.MM.yyyy) expected", text);
		}
		try {
			return LocalDate.of(Integer.parseInt(matcher.group(3)), Integer.parseInt(matcher.group(2)),
				Integer.parseInt(matcher.group(1)));
		} catch (DateTimeException ex) {
			throw new ParseBlockException("Invalid date", text, ex);
		}
	}

	/**
	 * Parses the first German date in the given text together with the first time of day
	 * (<code>HH:mm</code> or <code>HH:mm:ss</code>) following it:
	 * <code>15.04.2026 um 09:04:11 Uhr</code>.
	 *
	 * @return The date and time, <code>null</code> if no time of day follows the date.
	 * @throws ParseBlockException
	 *         If the text contains no valid date, or an invalid time.
	 */
	public static LocalDateTime findDateTime(String text) {
		LocalDate date = date(text);
		Matcher dateMatcher = DATE.matcher(text);
		dateMatcher.find();
		Matcher matcher = TIME.matcher(text);
		if (!matcher.find(dateMatcher.end())) {
			return null;
		}
		try {
			String seconds = matcher.group(3);
			return date.atTime(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
				seconds == null ? 0 : Integer.parseInt(seconds));
		} catch (DateTimeException ex) {
			throw new ParseBlockException("Invalid time", text, ex);
		}
	}

	/**
	 * Splits the text <code>ISIN (WKN)</code> or <code>ISIN &lt;isin&gt; / WKN &lt;wkn&gt;</code>.
	 *
	 * @throws ParseBlockException
	 *         If the text is not a syntactically valid ISIN (two letters, nine letters or digits, a
	 *         digit) with a WKN (six letters or digits) in one of the two forms. The check digit is
	 *         not verified, see {@link #isinValid(String)}.
	 */
	public static IsinWkn isinWkn(String text) {
		String value = required(text, "ISIN (WKN)");
		Matcher matcher = ISIN_WKN.matcher(value);
		if (!matcher.matches()) {
			matcher = ISIN_WKN_LABELLED.matcher(value);
			if (!matcher.matches()) {
				throw new ParseBlockException("ISIN (WKN) expected", text);
			}
		}
		return new IsinWkn(matcher.group(1), matcher.group(2));
	}

	/**
	 * The first ISIN with a correct check digit in the given text, <code>null</code> if there is none.
	 */
	public static String findIsin(String text) {
		if (text != null) {
			Matcher matcher = ISIN_IN_TEXT.matcher(text);
			while (matcher.find()) {
				if (isinValid(matcher.group())) {
					return matcher.group();
				}
			}
		}
		return null;
	}

	/**
	 * The one number in the given text, with a unit or a currency and a sign before or behind it.
	 *
	 * @throws ParseBlockException
	 *         If the text has no number or several ones, e.g. a date.
	 */
	public static BigDecimal number(String text) {
		String value = required(text, "Number");
		Matcher matcher = ONE_NUMBER.matcher(value);
		if (!matcher.matches() || matcher.group(1) != null && matcher.group(3) != null) {
			throw new ParseBlockException("One number expected, with at most a unit: '" + text + "'");
		}
		BigDecimal number = new BigDecimal(matcher.group(2).replace(".", "").replace(',', '.'));
		String sign = matcher.group(1) != null ? matcher.group(1) : matcher.group(3);
		return sign == null || sign.equals("+") ? number : number.negate();
	}

	/**
	 * Whether the given text is an ISIN with a correct check digit (ISO 6166: the letters are
	 * replaced by the numbers 10 to 35, the resulting digits fulfill the Luhn formula).
	 *
	 * @return <code>false</code> also for <code>null</code> and for a text that has not the form of
	 *         an ISIN.
	 */
	public static boolean isinValid(String text) {
		if (text == null || !ISIN.matcher(text).matches()) {
			return false;
		}
		String digits = digits(text);
		int sum = 0;
		boolean twice = false;
		for (int n = digits.length() - 1; n >= 0; n--) {
			int digit = digits.charAt(n) - '0';
			if (twice) {
				digit *= 2;
				if (digit > 9) {
					digit -= 9;
				}
			}
			sum += digit;
			twice = !twice;
		}
		return sum % 10 == 0;
	}

	/**
	 * Whether the given text is an IBAN (without white space) with correct check digits (ISO 13616:
	 * the first four characters moved to the end, letters replaced by the numbers 10 to 35, the
	 * number modulo 97 is 1).
	 *
	 * @return <code>false</code> also for <code>null</code> and for a text that has not the form of
	 *         an IBAN.
	 */
	public static boolean ibanValid(String text) {
		if (text == null || !IBAN.matcher(text).matches()) {
			return false;
		}
		return mod97(digits(text.substring(4) + text.substring(0, 4))) == 1;
	}

	/**
	 * The IBAN of a German account computed from the bank code and the account number by the
	 * standard rule: <code>DE</code>, two check digits, the bank code (8 digits) and the account
	 * number filled with leading zeros to 10 digits.
	 *
	 * <p>
	 * Some banks deviate from the standard rule for some of their accounts; a parser script uses this
	 * block only for a bank that follows it.
	 * </p>
	 *
	 * @throws ParseBlockException
	 *         If the bank code has not 8 digits or the account number not 1 to 10 digits.
	 */
	public static String germanIban(String bankCode, String accountNumber) {
		String bank = required(bankCode, "Bank code").replaceAll("\\s", "");
		String account = required(accountNumber, "Account number").replaceAll("\\s", "");
		if (!bank.matches("\\d{8}")) {
			throw new ParseBlockException("Bank code (8 digits) expected", bankCode);
		}
		if (!account.matches("\\d{1,10}")) {
			throw new ParseBlockException("Account number (up to 10 digits) expected", accountNumber);
		}
		String bban = bank + "0".repeat(10 - account.length()) + account;
		int check = 98 - mod97(digits(bban + "DE00"));
		return "DE" + (check < 10 ? "0" : "") + check + bban;
	}

	/** Replaces the letters A to Z by the numbers 10 to 35. */
	private static String digits(String text) {
		StringBuilder result = new StringBuilder();
		for (int n = 0; n < text.length(); n++) {
			char ch = text.charAt(n);
			if (ch >= '0' && ch <= '9') {
				result.append(ch);
			} else {
				result.append(ch - 'A' + 10);
			}
		}
		return result.toString();
	}

	private static int mod97(String digits) {
		int result = 0;
		for (int n = 0; n < digits.length(); n++) {
			result = (result * 10 + (digits.charAt(n) - '0')) % 97;
		}
		return result;
	}

	/**
	 * Normalizes an IBAN: removes the white space of the printed groups.
	 *
	 * @throws ParseBlockException
	 *         If the text has not the form of an IBAN (country code, two check digits, 11 to 30
	 *         letters or digits). The check digits are not verified, see {@link #ibanValid(String)}.
	 */
	public static String iban(String text) {
		String value = required(text, "IBAN").replaceAll("\\s", "");
		if (!IBAN.matcher(value).matches()) {
			throw new ParseBlockException("IBAN expected", text);
		}
		return value;
	}

	/**
	 * Parses an amount as bank statements print it: a German decimal number, a debit marked by a
	 * minus before or behind the number or by <code>S</code> / <code>Soll</code>, a credit unmarked
	 * or marked by a plus or by <code>H</code> / <code>Haben</code>, optionally with a currency or
	 * unit before or behind: <code>12,34</code>, <code>-12,34</code>, <code>12,34-</code>,
	 * <code>1.234,56 S</code>, <code>H 12,34</code>, <code>+12,34</code>, <code>12,34- EUR</code>,
	 * <code>1.000,00 Euro</code>.
	 *
	 * @throws ParseBlockException
	 *         If the text has another form.
	 */
	public static BankAmount bankAmount(String text) {
		BankAmount result = findBankAmount(text);
		if (result == null) {
			throw new ParseBlockException(
				"Amount (number with an optional sign or debit/credit marker and currency) expected", text);
		}
		return result;
	}

	/**
	 * Parses an amount as {@link #bankAmount(String)} does.
	 *
	 * @return The amount, <code>null</code> if the text has another form: no number or more than one,
	 *         more than one sign or marker, more than one currency, or anything else.
	 */
	public static BankAmount findBankAmount(String text) {
		if (text == null) {
			return null;
		}
		String value = text.strip();
		Matcher number = UNSIGNED.matcher(value);
		if (!number.find()) {
			return null;
		}
		String digits = number.group();
		String rest = value.substring(0, number.start()) + " " + value.substring(number.end());
		if (UNSIGNED.matcher(rest).find()) {
			return null;
		}
		Boolean debit = null;
		String currency = null;
		Matcher tokens = AMOUNT_TOKEN.matcher(rest);
		while (tokens.find()) {
			String token = tokens.group();
			Boolean marker = switch (token) {
				case "-", "\u2212", "S", "Soll" -> Boolean.TRUE;
				case "+", "H", "Haben" -> Boolean.FALSE;
				default -> null;
			};
			if (marker != null) {
				if (debit != null) {
					return null;
				}
				debit = marker;
			} else if (currency == null && CURRENCY_TOKEN.matcher(token).matches()) {
				currency = token;
			} else {
				return null;
			}
		}
		BigDecimal amount = new BigDecimal(digits.replace(".", "").replace(",", "."));
		return new BankAmount(debit != null && debit.booleanValue() ? amount.negate() : amount, currency);
	}

	/**
	 * All dates in a text, in the forms <code>dd.MM.yyyy</code>, <code>dd.MM.yy</code> and
	 * <code>dd.MM.</code> (day and month may have one digit).
	 *
	 * <p>
	 * A year of two digits is the year with these digits closest to the year of the reference date;
	 * without reference date, 00 to 69 are years of the 21st century and 70 to 99 years of the 20th.
	 * A date without year is the day closest to the reference date (so that a statement of January
	 * reads its bookings of December in the year before); without reference date it is no date.
	 * </p>
	 *
	 * @param text
	 *        The text, <code>null</code> for none.
	 * @param reference
	 *        A date near the dates of the text, e.g. the date of the statement; <code>null</code>
	 *        for none.
	 * @return The dates in the order of the text. Texts of the form of a date that are no day of the
	 *         calendar are skipped.
	 */
	public static List<LocalDate> dates(String text, LocalDate reference) {
		List<LocalDate> result = new ArrayList<>();
		if (text != null) {
			Matcher matcher = ANY_DATE.matcher(text);
			while (matcher.find()) {
				LocalDate date = resolve(matcher, reference);
				if (date != null) {
					result.add(date);
				}
			}
		}
		return result;
	}

	/**
	 * Reads a text that is a date and nothing else, in the forms of {@link #dates(String, LocalDate)}.
	 *
	 * @return The date, <code>null</code> if the text is no date.
	 */
	public static LocalDate findDate(String text, LocalDate reference) {
		if (text == null) {
			return null;
		}
		Matcher matcher = ANY_DATE.matcher(text.strip());
		return matcher.matches() ? resolve(matcher, reference) : null;
	}

	private static LocalDate resolve(Matcher matcher, LocalDate reference) {
		int day = Integer.parseInt(matcher.group(1));
		int month = Integer.parseInt(matcher.group(2));
		String year = matcher.group(3);
		if (year != null && year.length() == 4) {
			return dayOf(Integer.parseInt(year), month, day);
		}
		if (year != null) {
			int digits = Integer.parseInt(year);
			if (reference == null) {
				return dayOf((digits < 70 ? 2000 : 1900) + digits, month, day);
			}
			int century = reference.getYear() / 100 * 100;
			int best = century + digits;
			for (int candidate : new int[] { century - 100 + digits, century + 100 + digits }) {
				if (Math.abs(candidate - reference.getYear()) < Math.abs(best - reference.getYear())) {
					best = candidate;
				}
			}
			return dayOf(best, month, day);
		}
		if (reference == null) {
			return null;
		}
		LocalDate best = null;
		for (int candidate = reference.getYear() - 1; candidate <= reference.getYear() + 1; candidate++) {
			LocalDate date = dayOf(candidate, month, day);
			if (date != null && (best == null || Math.abs(ChronoUnit.DAYS.between(reference, date)) < Math
				.abs(ChronoUnit.DAYS.between(reference, best)))) {
				best = date;
			}
		}
		return best;
	}

	private static LocalDate dayOf(int year, int month, int day) {
		try {
			return LocalDate.of(year, month, day);
		} catch (DateTimeException ex) {
			return null;
		}
	}

	/**
	 * All texts of the form of an IBAN in a text, without the spaces of their printed groups, in the
	 * order of the text. Checks the form only, see {@link #ibanValid(String)}.
	 *
	 * @param text
	 *        The text, <code>null</code> for none.
	 */
	public static List<String> ibans(String text) {
		List<String> result = new ArrayList<>();
		if (text != null) {
			Matcher matcher = IBAN_IN_TEXT.matcher(text);
			while (matcher.find()) {
				String iban = matcher.group().replace(" ", "");
				if (IBAN.matcher(iban).matches()) {
					result.add(iban);
				}
			}
		}
		return result;
	}

	// Values anywhere in a text

	/**
	 * A number as it is printed within a text.
	 *
	 * @param value
	 *        The number, negative for a minus or <code>S</code> / <code>Soll</code> before or behind it.
	 * @param isPercent
	 *        Whether it is followed by a percent sign.
	 * @param mark
	 *        What says whether it is a debit or a credit: a sign or a letter, <code>null</code> if there is none.
	 * @param currency
	 *        The code of its currency, <code>null</code> if none is printed beside it.
	 * @param text
	 *        The number as it is printed, with everything that belongs to it.
	 */
	public record Printed(BigDecimal value, boolean isPercent, String mark, String currency, String text) {

		/** Whether something says that this is an amount of money. */
		boolean isMoney() {
			return !isPercent && (mark != null || currency != null || value.scale() == 2);
		}
	}

	private static final String AMOUNT_DIGITS = "(\\d{1,3}(?:['\u2019]\\d{3})+(?:[.,]\\d+)?|\\d{1,3}(?:,\\d{3})+\\.\\d+|\\d{1,3}(?:\\.\\d{3})+(?:,(?:\\d+|-{1,2}|\u2013))?"
		+ "|\\d{1,3}(?:[ \u00a0\u202f]\\d{3})+,\\d{2}(?!\\d)|\\d+(?:,(?:\\d+|-{1,2}|\u2013))?|\\d+\\.\\d+)";

	/** What may follow a number without a blank. */
	private static final String UNIT_AT_ONCE = "(?:[SH]|[A-Z]{3}|Euro?|Soll|Haben|St(?:k|\u00fcck)?)(?![\\p{L}\\d])";

	private static final String AMOUNT_CURRENCY = "([A-Z]{3}(?![\\p{L}\\p{N}])|Euro?(?!\\p{L})|[\u20AC$\u00A3%])";

	private static final Pattern AMOUNT_IN_TEXT = Pattern.compile("(?<![\\p{L}\\d.,/:'])(?:(S|H|Soll|Haben)\\s+)?(?:([A-Z]{3}|Euro?|[\u20AC$\u00A3])\\s*)?(?:([+\\-\u2212])\\s?)?"
		+ AMOUNT_DIGITS + "(?!\\d|[.,/:']\\d|(?!" + UNIT_AT_ONCE + ")\\p{L})(?:\\s?([+\\-\u2212])(?!\\s*\\d))?(?:\\s*" + AMOUNT_CURRENCY
		+ ")?(?:\\s?([+\\-\u2212])(?!\\s*\\d))?(?:(?<!%)\\s*(S|H|Soll|Haben)(?![\\p{L}\\d]))?");

	/** What has digits and is no number: times, and words with letters and digits. Dates and IBANs have patterns of their own. */
	private static final Pattern NO_AMOUNT = Pattern.compile("\\d{1,2}:\\d{2}(?::\\d{2})?|(?<![\\p{L}\\d.,])(?=[\\p{L}\\d]*\\d)(?=[\\p{L}\\d]*\\p{L})(?!EUR\\d|\\d+" + UNIT_AT_ONCE + ")[\\p{L}\\d]+");

	private static final Set<String> CURRENCIES = Currency.getAvailableCurrencies().stream().map(Currency::getCurrencyCode).collect(Collectors.toUnmodifiableSet());

	private static final Pattern CURRENCY_AT_END = Pattern.compile("(?<=[\\s(])([A-Z]{3})\\)?[\\s:]*$");

	private static final List<String> MONTHS = List.of("jan", "feb", "m\u00e4r|mar|mrz", "apr", "mai|may", "jun", "jul", "aug", "sep", "okt|oct", "nov", "dez|dec");

	private static final Pattern DAY_IN_TEXT = Pattern.compile("(?<![\\d.,])(?:(?<iso>\\d{4}-\\d{2}-\\d{2})(?!\\d)"
		+ "|(?<day>\\d{1,2})(?:\\.\\s?(?<month>\\d{1,2})\\.(?:(?:\\s?(?=\\d{4}))?(?<year>\\d{4}|\\d{2})(?!\\d|\\.\\d|,\\d))?(?!\\d|,\\d)"
		+ "|[/-](?<month2>\\d{1,2})[/-](?<year2>\\d{4})(?!\\d)"
		+ "|\\.?\\s?(?<name>(?i:jan|feb|m\u00e4r|mar|mrz|apr|mai|may|jun|jul|aug|sep|okt|oct|nov|dez|dec)\\p{L}*)\\.?\\s(?<year3>\\d{4})(?!\\d)))");

	/** A month as a word, with or without its year. */
	private static final String MONTH_NAME = "(?<![\\p{L}\\d])(?<name>(?iu:j\u00e4nner|januar|january|jan|feber|februar|february|feb|m\u00e4rz|m\u00e4r|march|mar|mrz|april|apr|mai|may|juni|june|jun"
		+ "|juli|july|jul|august|aug|september|sept|sep|oktober|october|okt|oct|november|nov|dezember|december|dez|dec))(?!\\p{L})\\.?(?:[\\s/-]*(?<year>\\d{4})(?![\\d-]|[.,]\\d))?";

	/** A month in a text that has no day: as a word, or as a number with its year. The one that begins behind the year of another one ends a period. */
	private static final Pattern MONTH_IN_TEXT = Pattern.compile(MONTH_NAME + "|(?<![\\d.,/])(?<!(?<!\\d{4})[-\u2013])(?<month>0?[1-9]|1[0-2])\\s?[/.-]\\s?(?<year2>(?:19|20)\\d{2})(?!\\d|[.,/]\\d)"
		+ "|(?<![\\d.,/-])(?<year3>(?:19|20)\\d{2})-(?<month2>0[1-9]|1[0-2])(?![\\d-])");

	/** What may stand between the first and the last month of a period. */
	private static final Pattern TO_MONTH = Pattern.compile("\\s*(?:[-\u2013/]|bis|to|until|und|and)\\s*");

	/** What says that the number behind it counts documents: no. 3/2031 is no month. */
	private static final Pattern COUNTED = Pattern.compile("(?iu)(?:(?<!\\p{L})(?:nr|no|nummer|number)\\s*[.:]?|#)\\s*$");

	private static final Pattern WKN_IN_TEXT = Pattern.compile("(?<![\\p{L}\\d])(?=[A-Z0-9]*\\d)[A-HJ-NP-Z0-9]{6}(?![\\p{L}\\d])");

	private static final Pattern IBAN_START = Pattern.compile("(?<![A-Za-z0-9])[A-Z]{2}\\d{2}(?=[ \u00a0]?[A-Z0-9])");

	/** The length of the IBANs of some countries. */
	private static final Map<String, Integer> IBAN_LENGTHS = Map.ofEntries(Map.entry("DE", 22), Map.entry("AT", 20), Map.entry("CH", 21), Map.entry("LI", 21),
		Map.entry("LU", 20), Map.entry("FR", 27), Map.entry("NL", 18), Map.entry("BE", 16), Map.entry("IT", 27), Map.entry("ES", 24), Map.entry("GB", 22),
		Map.entry("IE", 22), Map.entry("DK", 18), Map.entry("PL", 28), Map.entry("CZ", 24), Map.entry("LT", 20), Map.entry("EE", 20));

	/**
	 * All numbers in a text, in the order they are printed. Days, times, identifiers and numbers that are part of a word are none.
	 */
	public static List<Printed> printed(String text) {
		if (text == null) {
			return List.of();
		}
		String rest = text;
		for (Pattern other : List.of(DAY_IN_TEXT, IBAN_IN_TEXT, NO_AMOUNT)) {
			// Something that is neither a digit nor a blank, so that nothing grows together.
			rest = other.matcher(rest).replaceAll(found -> "#".repeat(found.group().length()));
		}
		List<Printed> result = new ArrayList<>();
		Matcher matcher = AMOUNT_IN_TEXT.matcher(rest);
		while (matcher.find()) {
			String before = matcher.group(2) == null || isCurrency(matcher.group(2)) ? matcher.group(2) : null;
			String behind = matcher.group(6) == null || isCurrency(matcher.group(6)) ? matcher.group(6) : null;
			String mark = Stream.of(1, 3, 5, 7, 8).map(matcher::group).filter(Objects::nonNull).findFirst().orElse(null);
			boolean isDebit = Stream.of(1, 3, 5, 7, 8).map(matcher::group).anyMatch(part -> part != null && List.of("-", "\u2212", "S", "Soll").contains(part));
			boolean isPercent = "%".equals(behind);
			BigDecimal value = printedNumber(matcher.group(4));
			String currency = before != null ? before : isPercent ? null : behind;
			result.add(new Printed(isDebit ? value.negate() : value, isPercent, mark, currency == null ? null : currencyCode(currency), matcher.group().strip()));
		}
		return result;
	}

	/** The code of the currency a text ends with, <code>null</code> if it ends with something else. */
	static String currencyAtEnd(String text) {
		Matcher matcher = CURRENCY_AT_END.matcher(text);
		return matcher.find() && CURRENCIES.contains(matcher.group(1)) ? matcher.group(1) : null;
	}

	private static final Pattern SYMBOL = Pattern.compile("[\u20AC$\u00A3]|Euro?");

	/** The code of the currency a text names and nothing else, <code>null</code> if it is none. */
	static String currencyOf(String text) {
		String name = text.strip();
		return CURRENCIES.contains(name) || SYMBOL.matcher(name).matches() ? currencyCode(name) : null;
	}

	private static final Pattern IN_EUR = Pattern.compile("(?i)\u20AC|(?<!\\p{L})(?:EUR|Euro)(?!\\p{L})");

	/** Whether the text names EUR. */
	static boolean isInEur(String text) {
		return IN_EUR.matcher(text).find();
	}

	private static final Set<String> DEBITS = Set.of("-", "\u2212", "s", "soll", "d", "dr", "debit", "belastung", "lastschrift", "ausgang");

	private static final Set<String> CREDITS = Set.of("+", "h", "haben", "c", "cr", "credit", "gutschrift", "eingang");

	/** Whether a text that names one of both and nothing else says that an amount is a debit, <code>null</code> if it says something else. */
	static Boolean isDebit(String text) {
		String name = text.strip().toLowerCase(Locale.ROOT);
		return DEBITS.contains(name) ? Boolean.TRUE : CREDITS.contains(name) ? Boolean.FALSE : null;
	}

	private static final Set<String> MARKS = Set.of("+", "-", "\u2212", "s", "h", "soll", "haben", "d", "c", "dr", "cr", "debit", "credit");

	/** Whether a text that is no word of a payment says that an amount is a debit or a credit. */
	static boolean isMark(String text) {
		return MARKS.contains(text.strip().toLowerCase(Locale.ROOT));
	}

	/** Whether the text is a dash, which may stand for nothing. */
	static boolean isDash(String text) {
		return text.strip().matches("[-\u2212\u2013]");
	}

	private static final Pattern OF_UNITS = Pattern.compile("(?i)(?:st(?:\u00fcck|k|\u00fccke)?|ant(?:eile?)?|nom(?:inal)?|shares?)\\.?|%");

	/** Whether the text says that units or percents are counted. */
	static boolean isOfUnits(String text) {
		return OF_UNITS.matcher(text).matches();
	}

	/** Whether the text is a currency, says that units are counted, or has a number of its own. */
	static boolean isCurrencyOrUnit(String text) {
		return isDash(text) || currencyOf(text) != null || OF_UNITS.matcher(text.strip()).matches() || isNumber(text);
	}

	private static boolean isCurrency(String text) {
		return text.length() != 3 || CURRENCIES.contains(text);
	}

	private static String currencyCode(String printed) {
		return switch (printed) {
			case "\u20AC", "Euro", "Eur" -> "EUR";
			case "$" -> "USD";
			case "\u00A3" -> "GBP";
			default -> printed;
		};
	}

	private static BigDecimal printedNumber(String text) {
		String digits = text.replaceAll("[ \u00a0\u202f'\u2019]", "").replaceAll(",(?:-{1,2}|\u2013)$", "");
		int comma = digits.lastIndexOf(',');
		int dot = digits.lastIndexOf('.');
		if (comma > dot) {
			return new BigDecimal(digits.replace(".", "").replace(',', '.'));
		}
		if (comma >= 0) {
			return new BigDecimal(digits.replace(",", ""));
		}
		// Dots before groups of three digits, unless there is nothing to group: 0.125.
		boolean isGrouped = dot >= 0 && !digits.startsWith("0") && digits.matches("\\d{1,3}(?:\\.\\d{3})+");
		return new BigDecimal(isGrouped ? digits.replace(".", "") : digits);
	}

	/**
	 * The one number in a text, whatever is printed around it. Of several, it is the one that is an amount of money: with a currency, a
	 * sign or two decimals.
	 *
	 * @throws ParseBlockException
	 *         If the text has no number, or several ones that differ.
	 */
	public static Printed amountIn(String text) {
		List<Printed> all = printed(required(text, "Number"));
		List<Printed> numbers = all.stream().filter(number -> !number.isPercent()).toList();
		if (numbers.isEmpty()) {
			numbers = all;
		}
		if (values(numbers) > 1 && numbers.stream().anyMatch(Printed::isMoney)) {
			numbers = numbers.stream().filter(Printed::isMoney).toList();
		}
		if (numbers.isEmpty()) {
			throw new ParseBlockException("No number in the text", text);
		}
		if (values(numbers) > 1) {
			throw new ParseBlockException("Several numbers in the text", text);
		}
		return numbers.get(0);
	}

	private static long values(List<Printed> numbers) {
		return numbers.stream().map(number -> number.value().stripTrailingZeros()).distinct().count();
	}

	/**
	 * All days in a text, in the order they are printed: <code>21.02.2031</code>, <code>21.02.31</code>, <code>21.02.</code>,
	 * <code>21. Februar 2031</code>, <code>2031-02-21</code>, <code>21/02/2031</code>.
	 *
	 * @param near
	 *        The year of a day without one is chosen so that it is as near as possible to this day. Without it, to the next day in the text
	 *        that has a year, and if there is none, the day is left out.
	 */
	public static List<LocalDate> daysIn(String text, LocalDate near) {
		List<LocalDate> result = new ArrayList<>();
		if (text == null) {
			return result;
		}
		LocalDate reference = near;
		if (reference == null) {
			Matcher matcher = DAY_IN_TEXT.matcher(text);
			while (reference == null && matcher.find()) {
				reference = day(matcher, null);
			}
		}
		Matcher matcher = DAY_IN_TEXT.matcher(text);
		while (matcher.find()) {
			LocalDate day = day(matcher, reference);
			if (day != null) {
				result.add(day);
			}
		}
		return result;
	}

	/**
	 * All months in a text that are printed with their year, in the order they are printed: <code>March 2031</code>, <code>Mrz. 2031</code>, <code>3/2031</code>,
	 * <code>2031-03</code>. The first one of a period may have that of the last one: <code>January to March 2031</code>. A day names no month, and the number of a statement
	 * is none.
	 */
	public static List<YearMonth> monthsIn(String text) {
		List<YearMonth> result = new ArrayList<>();
		if (text == null) {
			return result;
		}
		// Something that is no month and keeps the texts around it apart.
		String rest = withoutDays(text, "#");
		Integer open = null;
		int end = 0;
		Matcher matcher = MONTH_IN_TEXT.matcher(rest);
		while (matcher.find()) {
			YearMonth month = null;
			Integer named = null;
			if (matcher.group("name") != null) {
				named = Integer.valueOf(numberOf(matcher.group("name")));
				month = matcher.group("year") == null ? null : YearMonth.of(Integer.parseInt(matcher.group("year")), named.intValue());
			} else if (!COUNTED.matcher(rest.substring(0, matcher.start())).find()) {
				boolean isYearFirst = matcher.group("year3") != null;
				month = YearMonth.of(Integer.parseInt(matcher.group(isYearFirst ? "year3" : "year2")), Integer.parseInt(matcher.group(isYearFirst ? "month2" : "month")));
			}
			if (month != null) {
				if (open != null && TO_MONTH.matcher(rest.substring(end, matcher.start())).matches()) {
					result.add(YearMonth.of(open.intValue() > month.getMonthValue() ? month.getYear() - 1 : month.getYear(), open.intValue()));
				}
				result.add(month);
			}
			open = month == null ? named : null;
			end = matcher.end();
		}
		return result;
	}

	/** The text with something else in the place of each month that has a year. */
	static String withoutMonths(String text, String mark) {
		return MONTH_IN_TEXT.matcher(text).replaceAll(found -> Matcher.quoteReplacement(found.group("name") != null && found.group("year") == null ? found.group() : mark));
	}

	private static int numberOf(String month) {
		String name = month.toLowerCase(Locale.ROOT);
		// Of Austria.
		if (name.startsWith("j\u00e4n")) {
			return 1;
		}
		return 1 + IntStream.range(0, MONTHS.size()).filter(n -> Stream.of(MONTHS.get(n).split("\\|")).anyMatch(name::startsWith)).findFirst().orElseThrow();
	}

	/** The text with something else in the place of each day. */
	static String withoutDays(String text, String mark) {
		return DAY_IN_TEXT.matcher(text).replaceAll(Matcher.quoteReplacement(mark));
	}

	/** Whether the text begins with a day, or is one if it is a whole cell. */
	static boolean beginsWithDay(String text) {
		return DAY_IN_TEXT.matcher(text.strip()).lookingAt();
	}

	/** Whether a day is printed without its year. */
	static boolean isWithoutYear(String text) {
		Matcher matcher = DAY_IN_TEXT.matcher(text);
		return matcher.find() && matcher.group("month") != null && matcher.group("year") == null;
	}

	private static LocalDate day(Matcher matcher, LocalDate reference) {
		if (matcher.group("iso") != null) {
			String[] parts = matcher.group("iso").split("-");
			return dayOf(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
		}
		int day = Integer.parseInt(matcher.group("day"));
		if (matcher.group("month") != null) {
			String year = matcher.group("year");
			// The same rules for a year with two digits or none as for the other dates.
			Matcher printed = ANY_DATE.matcher(day + "." + matcher.group("month") + "." + (year == null ? "" : year));
			return printed.matches() ? resolve(printed, reference) : null;
		}
		if (matcher.group("month2") != null) {
			return dayOf(Integer.parseInt(matcher.group("year2")), Integer.parseInt(matcher.group("month2")), day);
		}
		return dayOf(Integer.parseInt(matcher.group("year3")), numberOf(matcher.group("name")), day);
	}

	/** The first IBAN in a text, without the spaces of its groups; one with correct check digits before others. <code>null</code> if there is none. */
	public static String findIban(String text) {
		if (text == null) {
			return null;
		}
		String result = null;
		Matcher matcher = IBAN_START.matcher(text);
		while (matcher.find()) {
			Integer length = IBAN_LENGTHS.get(text.substring(matcher.start(), matcher.start() + 2));
			String rest = text.substring(matcher.start());
			String found = length == null ? ibans(rest).stream().findFirst().orElse(null) : begin(rest, length.intValue());
			if (found != null && IBAN.matcher(found).matches()) {
				if (ibanValid(found)) {
					return found;
				}
				result = result == null ? found : result;
			}
		}
		return result;
	}

	/** So many letters and digits at the beginning of the text, <code>null</code> if there are fewer. */
	private static String begin(String text, int length) {
		StringBuilder result = new StringBuilder();
		for (char c : text.toCharArray()) {
			if (result.length() == length) {
				return Character.isLetterOrDigit(c) ? null : result.toString();
			}
			if (Character.isLetterOrDigit(c)) {
				result.append(c);
			} else if (!Character.isWhitespace(c) && c != '\u00a0') {
				return null;
			}
		}
		return result.length() == length ? result.toString() : null;
	}

	/** The first WKN in a text, <code>null</code> if there is none. One in brackets or behind the letters WKN comes before others. */
	public static String findWkn(String text) {
		if (text == null) {
			return null;
		}
		Matcher named = Pattern.compile("(?:WKN[\\s:.)]*|\\()(" + WKN_IN_TEXT.pattern() + ")").matcher(text);
		if (named.find()) {
			return named.group(1);
		}
		Matcher matcher = WKN_IN_TEXT.matcher(text);
		return matcher.find() ? matcher.group() : null;
	}

	/** Whether the text has a number that is no day. */
	static boolean isNumber(String text) {
		return !printed(text).isEmpty();
	}

	/** Whether the text consists of numbers and days only, with a unit or a currency. */
	static boolean isNumeric(String text) {
		if (text.chars().noneMatch(Character::isDigit)) {
			return false;
		}
		String rest = DAY_IN_TEXT.matcher(text).replaceAll(" ");
		Matcher matcher = AMOUNT_IN_TEXT.matcher(rest);
		rest = matcher.replaceAll(" ").strip();
		return rest.isEmpty() || rest.length() <= 7 && UNIT_ONLY.matcher(rest).matches();
	}

	private static final Pattern UNIT_ONLY = Pattern.compile("(?i)(?:st(?:\u00fcck|k|\u00fccke)?|ant(?:eile?)?|nom(?:inal)?|shares?|[a-z]{3}|[%\u20ac*-])\\.?");

	private static String required(String text, String what) {
		if (text == null) {
			throw new ParseBlockException(what + " expected, but there is no text");
		}
		return text.strip();
	}
}
