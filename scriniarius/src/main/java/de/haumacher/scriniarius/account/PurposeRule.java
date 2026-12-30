/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.top_logic.basic.Logger;
import com.top_logic.basic.util.ResKey;

/**
 * What the purpose of a payment has to contain, or must not contain, to fit a mark: a text, or a regular expression that is
 * found in it. Case and the kind of white space do not matter.
 *
 * <p>
 * The expression is written by a user and compared with every open payment. One that takes too long for a purpose is given up, and
 * its mark then fits nothing: the payment stays open.
 * </p>
 */
final class PurposeRule {

	/** How often an expression may look at a character of one purpose. Usual ones need a few per character. */
	private static final int MAX_STEPS = 200_000;

	private final String _text;

	/** <code>null</code> if the text is no expression. */
	private final Pattern _pattern;

	private boolean _tooSlow;

	private PurposeRule(String text) {
		_text = text;
		_pattern = compile(text);
	}

	/** <code>null</code> without a text. */
	static PurposeRule of(Object text) {
		return text == null || text.toString().isBlank() ? null : new PurposeRule(text.toString().strip());
	}

	/** Why a text is not possible, or <code>null</code>. */
	static ResKey problem(Object text) {
		PurposeRule rule = of(text);
		return rule == null || rule._pattern != null ? null : I18NConstants.ERROR_NO_EXPRESSION__TEXT.fill(rule._text);
	}

	private static Pattern compile(String text) {
		try {
			return Pattern.compile(text, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
		} catch (PatternSyntaxException ex) {
			return null;
		}
	}

	/** Whether it is certain that the purpose contains it. */
	boolean isIn(String purpose) {
		return Boolean.TRUE.equals(find(purpose));
	}

	/** Whether it is certain that the purpose does not contain it. */
	boolean isNotIn(String purpose) {
		return Boolean.FALSE.equals(find(purpose));
	}

	/** Whether it says something about a purpose: an expression as <code>.*</code> is in every one, also in none. */
	boolean isSelective() {
		return !isIn("");
	}

	/** Whether it was given up. */
	boolean isTooSlow() {
		return _tooSlow;
	}

	/** <code>null</code> if that takes too long. */
	private Boolean find(String purpose) {
		String text = purpose == null ? "" : normalize(purpose);
		// A text with a parenthesis or a dot is meant as it stands there, too.
		if (text.toLowerCase(Locale.ROOT).contains(normalize(_text).toLowerCase(Locale.ROOT))) {
			return Boolean.TRUE;
		}
		if (_pattern == null) {
			return Boolean.FALSE;
		}
		if (_tooSlow) {
			return null;
		}
		try {
			return Boolean.valueOf(_pattern.matcher(new Limited(text, new int[] { MAX_STEPS })).find());
		} catch (TooSlow | StackOverflowError ex) {
			_tooSlow = true;
			Logger.warn("The regular expression of a mark takes too long and is not compared with payments: " + _text, PurposeRule.class);
			return null;
		}
	}

	private static String normalize(String text) {
		return text.replaceAll("[\\s\\u00a0]+", " ").strip();
	}

	@Override
	public String toString() {
		return _text;
	}

	/** Too many steps. */
	private static final class TooSlow extends RuntimeException {

		TooSlow() {
			super(null, null, false, false);
		}

	}

	/** A text whose characters can be read only so often. */
	private record Limited(String text, int[] left) implements CharSequence {

		@Override
		public char charAt(int index) {
			if (--left[0] < 0) {
				throw new TooSlow();
			}
			return text.charAt(index);
		}

		@Override
		public int length() {
			return text.length();
		}

		@Override
		public CharSequence subSequence(int start, int end) {
			return new Limited(text.substring(start, end), left);
		}

		@Override
		public String toString() {
			return text;
		}

	}

}
