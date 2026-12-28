/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions for the marks of a dossier, by which the filing finds its documents.
 */
@ScriptPrefix("scriniarius")
public class MarkFunctions extends TLScriptFunctions {

	/**
	 * Whether a text has the given number.
	 *
	 * <p>
	 * Only letters and digits count, whatever spaces, hyphens or slashes are written between them, and
	 * upper and lower case are the same. A dot may be written only where the number has one, since it
	 * separates the thousands of an amount as well. The number has to stand alone: it is not found in a
	 * longer one and not in an amount.
	 * </p>
	 *
	 * @param text
	 *        The text to look into. An empty one has no number.
	 * @param number
	 *        The number as it is written on a document; it may contain letters. An empty one is in no text.
	 */
	@Label("Whether a text has a number")
	@SideEffectFree
	public static boolean hasNumber(@Mandatory String text, @Mandatory String number) {
		return text != null && number != null && !numbersIn(text, List.of(number)).isEmpty();
	}

	/**
	 * Those of the given numbers that a text has, each as with <code>scriniariusHasNumber</code>.
	 *
	 * <p>
	 * The text is gone through once, however many numbers are looked for.
	 * </p>
	 *
	 * @param text
	 *        The text to look into. An empty one has no number.
	 * @param numbers
	 *        The numbers as they are written on a document.
	 */
	@Label("Numbers a text has")
	@SideEffectFree
	public static Set<String> numbersIn(@Mandatory String text, @Mandatory Collection<String> numbers) {
		Set<String> found = new LinkedHashSet<>();
		if (text == null || numbers == null) {
			return found;
		}
		Map<Integer, List<Number>> byFirst = new HashMap<>();
		for (String number : new LinkedHashSet<>(numbers)) {
			Number parsed = Number.parse(number);
			if (parsed != null) {
				byFirst.computeIfAbsent(parsed.first(), first -> new ArrayList<>()).add(parsed);
			}
		}
		int wanted = byFirst.values().stream().mapToInt(List::size).sum();
		int before = -1;
		for (int pos = 0; pos < text.length() && found.size() < wanted;) {
			int c = text.codePointAt(pos);
			if (!isWordPart(before) && Character.isLetterOrDigit(c) && !isAfterDigits(text, pos)) {
				for (Number number : byFirst.getOrDefault(fold(c), List.of())) {
					if (!found.contains(number.text()) && number.isAt(text, pos)) {
						found.add(number.text());
					}
				}
			}
			before = c;
			pos += Character.charCount(c);
		}
		return found;
	}

	/** Whether a dot or comma with a digit before it precedes the position: the integer digits of an amount. */
	private static boolean isAfterDigits(String text, int pos) {
		return pos > 1 && isPoint(text.charAt(pos - 1)) && isDigit(text.codePointBefore(pos - 1));
	}

	/** Whether a dot or comma with a digit behind it is at the position: the decimal places of an amount. */
	private static boolean isBeforeDigits(String text, int pos) {
		return pos + 1 < text.length() && isPoint(text.charAt(pos)) && isDigit(text.codePointAt(pos + 1));
	}

	private static boolean isPoint(char c) {
		return c == '.' || c == ',';
	}

	/** Whether a word or number goes on with the character, also with one like a superscript digit. */
	private static boolean isWordPart(int c) {
		return c >= 0 && (Character.isLetter(c) || isDigit(c));
	}

	private static boolean isDigit(int c) {
		return switch (Character.getType(c)) {
			case Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true;
			default -> false;
		};
	}

	/** Whether the character may be printed within a number, on one line: "5 8001 1660", "12-34/5". */
	private static boolean isSeparator(int c) {
		return c == '\t' || c == '/' || c == '-' || (c >= '\u2010' && c <= '\u2015')
			|| c == '\u180e' || Character.getType(c) == Character.SPACE_SEPARATOR;
	}

	private static int fold(int c) {
		return Character.toLowerCase(Character.toUpperCase(c));
	}

	/**
	 * A number to look for.
	 *
	 * @param text
	 *        The number as it was given.
	 * @param chars
	 *        Its letters and digits, without upper and lower case.
	 * @param dots
	 *        Whether the number has a dot before the character with the same index.
	 */
	private record Number(String text, int[] chars, boolean[] dots) {

		/** The given number, <code>null</code> if it has no letter or digit. */
		static Number parse(String text) {
			if (text == null) {
				return null;
			}
			int[] chars = new int[text.length()];
			boolean[] dots = new boolean[text.length()];
			int length = 0;
			boolean dot = false;
			for (int c : text.codePoints().toArray()) {
				if (Character.isLetterOrDigit(c)) {
					chars[length] = fold(c);
					dots[length++] = dot;
					dot = false;
				} else if (c == '.') {
					dot = true;
				}
			}
			return length == 0 ? null
				: new Number(text, Arrays.copyOf(chars, length), Arrays.copyOf(dots, length));
		}

		int first() {
			return chars[0];
		}

		/** Whether the number is written at the given start of a word, and ends where a word ends. */
		boolean isAt(String content, int start) {
			int pos = start;
			for (int n = 0; n < chars.length; n++) {
				if (n > 0) {
					while (pos < content.length()
						&& (isSeparator(content.charAt(pos)) || (dots[n] && content.charAt(pos) == '.'))) {
						pos++;
					}
				}
				if (pos >= content.length()) {
					return false;
				}
				int c = content.codePointAt(pos);
				if (fold(c) != chars[n]) {
					return false;
				}
				pos += Character.charCount(c);
			}
			return (pos >= content.length() || !isWordPart(content.codePointAt(pos))) && !isBeforeDigits(content, pos);
		}
	}

}
