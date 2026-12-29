/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
			throw new ParseBlockException("Decimal number expected: '" + text + "'");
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
			throw new ParseBlockException("Money (currency and amount) expected: '" + text + "'");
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
			throw new ParseBlockException("Quantity (unit and amount) expected: '" + text + "'");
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
			throw new ParseBlockException("Amount followed by its unit expected: '" + text + "'");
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
			throw new ParseBlockException("Date (dd.MM.yyyy) expected: '" + text + "'");
		}
		try {
			return LocalDate.of(Integer.parseInt(matcher.group(3)), Integer.parseInt(matcher.group(2)),
				Integer.parseInt(matcher.group(1)));
		} catch (DateTimeException ex) {
			throw new ParseBlockException("Invalid date: '" + text + "'", ex);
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
			throw new ParseBlockException("Invalid time: '" + text + "'", ex);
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
				throw new ParseBlockException("ISIN (WKN) expected: '" + text + "'");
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
			throw new ParseBlockException("Bank code (8 digits) expected: '" + bankCode + "'");
		}
		if (!account.matches("\\d{1,10}")) {
			throw new ParseBlockException("Account number (up to 10 digits) expected: '" + accountNumber + "'");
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
			throw new ParseBlockException("IBAN expected: '" + text + "'");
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
				"Amount (number with an optional sign or debit/credit marker and currency) expected: '" + text + "'");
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

	private static String required(String text, String what) {
		if (text == null) {
			throw new ParseBlockException(what + " expected, but there is no text");
		}
		return text.strip();
	}
}
