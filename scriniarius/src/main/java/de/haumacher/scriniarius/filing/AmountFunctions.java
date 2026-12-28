/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.math.BigDecimal;
import java.util.regex.Pattern;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions for the amounts and quantities in the text of a document.
 */
@ScriptPrefix("scriniarius")
public class AmountFunctions extends TLScriptFunctions {

	/** What may separate the thousands. An ordinary space is one, but also stands between two numbers. */
	private static final String GROUPING = "[., '\u2019\u00a0\u202f\u2009]";

	/** What goes on with a number if a digit is next to it. */
	private static final String WITHIN = "[.,'\u2019\u00a0\u202f\u2009]";

	/**
	 * Whether a text states the given amount or quantity, however it is written.
	 *
	 * <p>
	 * 2698.75 is stated by "2.698,75", "2698,75" and "2,698.75", and 69 by "69,00" and "69,-". Where a notation can be read
	 * in two ways, both count: "1.234" states 1234 and 1.234. The number has to stand alone: 12 is not stated by "312,50".
	 * Its sign does not matter.
	 * </p>
	 *
	 * @param text
	 *        The text to look into. An empty one states nothing.
	 * @param amount
	 *        The amount or quantity.
	 */
	@Label("Whether a text states an amount")
	@SideEffectFree
	public static boolean hasAmount(@Mandatory String text, @Mandatory Double amount) {
		if (text == null || amount == null) {
			return false;
		}
		String[] parts = BigDecimal.valueOf(Math.abs(amount.doubleValue())).stripTrailingZeros().toPlainString().split("\\.");
		String number = "(?:" + parts[0] + grouped(parts[0]) + ")"
			+ (parts.length > 1 ? "(?!\\1)[.,]" + parts[1] + "0*" : "(?:(?!\\1)[.,](?:0+|[-\u2013\u2014]+))?");
		return Pattern.compile("(?<![0-9])(?<![0-9]" + WITHIN + ")" + number + "(?!" + WITHIN + "?[0-9])").matcher(text).find();
	}

	/** The alternative with separated thousands, the separator being the first group. */
	private static String grouped(String digits) {
		if (digits.length() <= 3) {
			// Refers to no separator then.
			return "|(?!)()";
		}
		int first = (digits.length() - 1) % 3 + 1;
		StringBuilder result = new StringBuilder("|").append(digits, 0, first);
		for (int pos = first; pos < digits.length(); pos += 3) {
			result.append(pos == first ? "(" + GROUPING + ")" : "\\1").append(digits, pos, pos + 3);
		}
		return result.toString();
	}

}
