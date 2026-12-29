/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds what looks like the number of a contract in the purpose of a payment, to propose it to a person.
 *
 * <p>
 * That is a word of at least three digits with up to four capital letters before it: "4711", "ZZ 333", "K-10-204711". Years,
 * dates and amounts are none, and neither is the number of an invoice, which is another one each time. One behind a word such
 * as "contract" goes first, and may be shorter.
 * </p>
 */
final class ContractNumbers {

	private static final Pattern NUMBER = Pattern.compile(
		"(?<![\\p{L}\\p{N}.,/-])(?:(\\p{Lu}{1,4})[ -]?)?(\\d+(?:[-/]\\d+)*)(?![\\p{L}\\p{N}]|[.,/-]\\d)");

	private static final Pattern NAMED = Pattern.compile("(?iu)(?:vertr[aä]ge?|vertragsn|police|versicherungs|kunde|mitglied|darlehen|contract|policy|customer|member)"
		+ "[\\p{L}-]*\\.?(?:[ -]*(?:nr|no|nummer|number)\\b\\.?)?[ :]*$");

	private static final Pattern INVOICE = Pattern.compile("(?iu)(?:rechnung|invoice|bestellung|order)[\\p{L}-]*\\.?(?:[ -]*(?:nr|no|nummer|number)\\b\\.?)?[ :]*$");

	private static final Pattern YEAR = Pattern.compile("(?:19|20)\\d\\d|\\d{1,2}/(?:19|20)?\\d\\d|(?:19|20)\\d\\d[-/]\\d{1,2}(?:[-/]\\d{1,2})?");

	/** What stands before a number without being a part of it. */
	private static final Set<String> NO_PART = Set.of("NR", "NO", "EUR", "KTO", "BLZ", "VNR", "KNR");

	private static final Set<String> OF_INVOICE = Set.of("RE", "RG", "RNR", "RGNR", "RENR", "INV");

	private static final int MIN_DIGITS = 3;

	private ContractNumbers() {
		// Static function only.
	}

	/** The number to propose, <code>null</code> if no word looks like one. */
	static String propose(String text) {
		if (text == null) {
			return null;
		}
		String first = null;
		for (Matcher matcher = NUMBER.matcher(text); matcher.find();) {
			String letters = matcher.group(1) == null ? "" : matcher.group(1).toUpperCase(Locale.ROOT);
			String digits = matcher.group(2);
			String before = text.substring(0, matcher.start());
			if (OF_INVOICE.contains(letters) || INVOICE.matcher(before).find() || letters.isEmpty() && YEAR.matcher(digits).matches()) {
				continue;
			}
			String number = NO_PART.contains(letters) ? digits : matcher.group();
			if (NAMED.matcher(before).find()) {
				return number;
			}
			if (first == null && digits.chars().filter(Character::isDigit).count() >= MIN_DIGITS) {
				first = number;
			}
		}
		return first;
	}

}
