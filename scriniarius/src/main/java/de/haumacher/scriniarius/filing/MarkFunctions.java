/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.regex.Pattern;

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

	/** What may be printed between the characters of a number, on one line: "5 8001 1660", "12-34/5". */
	private static final String SEPARATORS = "[\\h/\\-\u2010-\u2015]*";

	/** The {@link #SEPARATORS} where the number itself has a dot: "5.1234.056789.5". */
	private static final String SEPARATORS_OR_DOT = "[\\h/\\-\u2010-\u2015.]*";

	/** Neither a longer word or number goes on before, nor the integer digits of an amount. */
	private static final String START = "(?<![\\p{L}\\p{N}])(?<!\\p{N}[.,])";

	/** Neither a longer word or number goes on behind, nor the decimal places of an amount. */
	private static final String END = "(?![\\p{L}\\p{N}])(?![.,]\\p{N})";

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
		if (text == null || number == null) {
			return false;
		}
		StringBuilder pattern = new StringBuilder();
		boolean dot = false;
		for (int c : number.codePoints().toArray()) {
			if (Character.isLetterOrDigit(c)) {
				if (!pattern.isEmpty()) {
					pattern.append(dot ? SEPARATORS_OR_DOT : SEPARATORS);
				}
				pattern.append(Pattern.quote(Character.toString(c)));
				dot = false;
			} else if (c == '.') {
				dot = true;
			}
		}
		if (pattern.isEmpty()) {
			return false;
		}
		return Pattern.compile(START + pattern + END, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
			.matcher(text).find();
	}

}
