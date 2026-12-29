/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Comparison of the texts two sources state for a booking: the same booking arrives from different
 * formats of an account (two layouts of a CSV export, a PDF statement) with texts that differ in
 * case, umlauts, padding, line breaks and length, because a format cuts a text or writes it in
 * blocks of fixed width.
 *
 * <p>
 * Nothing here depends on a bank or a format. The rules:
 * </p>
 * <ul>
 * <li><b>Normal form</b> ({@link #normalize(String)}): umlauts and ß transliterated (ä &rarr; AE,
 * ß &rarr; SS), other accents removed, upper case, and only letters and digits kept. White space,
 * line breaks, punctuation and the padding of blocks vanish.</li>
 * <li><b>Agreement of two texts</b> ({@link #agree(String, String)}): their normal forms are equal,
 * or one contains the other (which covers a text cut at its end) and the shorter one has at least
 * {@link #MIN_CONTAINED} characters.</li>
 * <li><b>Agreement of two lines</b>
 * ({@link #compare(String, String, String, String)}): counterparty and purpose are compared together
 * as one text and each by itself, because formats split them differently.</li>
 * </ul>
 */
final class BookingTexts {

	/**
	 * The length of a normal form from which on it counts as agreement that another text contains
	 * it. Shorter texts agree only if they are equal.
	 */
	static final int MIN_CONTAINED = 4;

	/**
	 * What the texts of two lines say about them being the same booking.
	 */
	enum Agreement {
		/** The texts agree. */
		AGREE,

		/** One of the lines states no text, so the texts say nothing. */
		UNKNOWN,

		/** Both lines state texts and they do not agree. */
		CONFLICT
	}

	private BookingTexts() {
		// Static functions only.
	}

	/**
	 * The normal form of a text: see {@link BookingTexts}.
	 *
	 * @param text
	 *        A text, <code>null</code> for none.
	 * @return The normal form, empty for no text.
	 */
	static String normalize(String text) {
		if (text == null) {
			return "";
		}
		StringBuilder transliterated = new StringBuilder(text.length() + 8);
		for (int n = 0; n < text.length(); n++) {
			char ch = text.charAt(n);
			switch (ch) {
				case 'ä', 'Ä' -> transliterated.append("AE");
				case 'ö', 'Ö' -> transliterated.append("OE");
				case 'ü', 'Ü' -> transliterated.append("UE");
				case 'ß', 'ẞ' -> transliterated.append("SS");
				default -> transliterated.append(ch);
			}
		}
		String decomposed = Normalizer.normalize(transliterated, Normalizer.Form.NFD);
		StringBuilder result = new StringBuilder(decomposed.length());
		for (int n = 0; n < decomposed.length();) {
			int codePoint = decomposed.codePointAt(n);
			n += Character.charCount(codePoint);
			// A combining mark is no letter, so the accent of a decomposed letter is dropped here.
			if (Character.isLetterOrDigit(codePoint)) {
				result.appendCodePoint(codePoint);
			}
		}
		return result.toString().toUpperCase(Locale.ROOT);
	}

	/**
	 * Whether two texts agree: see {@link BookingTexts}.
	 *
	 * @return <code>false</code> also if one of them is no text.
	 */
	static boolean agree(String left, String right) {
		return normalAgree(normalize(left), normalize(right));
	}

	private static boolean normalAgree(String left, String right) {
		if (left.isEmpty() || right.isEmpty()) {
			return false;
		}
		if (left.equals(right)) {
			return true;
		}
		String shorter = left.length() <= right.length() ? left : right;
		String longer = shorter == left ? right : left;
		return shorter.length() >= MIN_CONTAINED && longer.contains(shorter);
	}

	/**
	 * Compares the texts of two lines of the same account, amount and day.
	 *
	 * <p>
	 * The lines agree, if
	 * </p>
	 * <ul>
	 * <li>counterparty and purpose joined to one text agree, or</li>
	 * <li>every text one line states (counterparty, purpose) agrees with the text of the same name
	 * of the other line or with its joined text. This covers a source that cuts the counterparty and
	 * one that writes counterparty and purpose into a single text.</li>
	 * </ul>
	 *
	 * @return {@link Agreement#UNKNOWN} if one line states neither counterparty nor purpose.
	 */
	static Agreement compare(String counterparty, String purpose, String otherCounterparty,
			String otherPurpose) {
		String party = normalize(counterparty);
		String text = normalize(purpose);
		String otherParty = normalize(otherCounterparty);
		String otherText = normalize(otherPurpose);
		String all = party + text;
		String otherAll = otherParty + otherText;
		if (all.isEmpty() || otherAll.isEmpty()) {
			return Agreement.UNKNOWN;
		}
		if (normalAgree(all, otherAll) || covered(party, text, otherParty, otherText, otherAll)
			|| covered(otherParty, otherText, party, text, all)) {
			return Agreement.AGREE;
		}
		return Agreement.CONFLICT;
	}

	/** Whether every text of the one line agrees with its counterpart or the joined text of the other. */
	private static boolean covered(String party, String text, String otherParty, String otherText, String otherAll) {
		return covered(party, otherParty, otherAll) && covered(text, otherText, otherAll);
	}

	private static boolean covered(String part, String otherPart, String otherAll) {
		return part.isEmpty() || normalAgree(part, otherPart) || normalAgree(part, otherAll);
	}

	/**
	 * The text to keep, when two sources state the same attribute of one booking.
	 *
	 * @param existing
	 *        The text the posting has.
	 * @param stated
	 *        The text another source states.
	 * @return The more complete of the two, if they {@link #agree(String, String) agree}: the one
	 *         with the longer normal form; of two with equal normal forms the one written in mixed
	 *         case and with its own letters (a format that writes upper case and transliterates
	 *         lost that), or else the existing one. <code>null</code>, if the texts do not agree:
	 *         a real conflict.
	 */
	static String moreComplete(String existing, String stated) {
		if (existing.equals(stated)) {
			return existing;
		}
		String left = normalize(existing);
		String right = normalize(stated);
		if (left.isEmpty() && right.isEmpty()) {
			return existing;
		}
		if (!normalAgree(left, right)) {
			return null;
		}
		if (left.length() != right.length()) {
			return left.length() > right.length() ? existing : stated;
		}
		return quality(stated) > quality(existing) ? stated : existing;
	}

	/** How much of the original writing a text shows: lower case letters, letters beyond ASCII. */
	private static int quality(String text) {
		int result = 0;
		if (!text.equals(text.toUpperCase(Locale.ROOT))) {
			result += 2;
		}
		if (text.chars().anyMatch(ch -> ch > 127 && Character.isLetter(ch))) {
			result += 1;
		}
		return result;
	}
}
