/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the two notices of an exchange of securities, e.g. a merger of funds: the bank sends one for the units that go and one for
 * those that come.
 *
 * <p>
 * They belong together if they are not more than {@link #WINDOW_DAYS} days apart, one of them names the other security in its
 * remarks, and the numbers of units have the ratio that is stated, if one is. Only a single one that fits is taken.
 * </p>
 */
final class Exchanges {

	/** The two may be booked some days apart. */
	static final int WINDOW_DAYS = 10;

	private static final Pattern RATIO =
		Pattern.compile("(?i)verh(?:\\.|ältnis|aeltnis)?\\s*:?\\s*(\\d+(?:,\\d+)?)\\s*:\\s*(\\d+(?:,\\d+)?)");

	private Exchanges() {
		// Static utility.
	}

	/**
	 * A notice.
	 *
	 * @param quantity
	 *        The units that came, or went if negative.
	 * @param remarks
	 *        What the bank writes about it.
	 */
	record Side(String isin, String wkn, double quantity, LocalDate day, String remarks) {
		// Pure value.
	}

	/** The index of the notice that belongs to the given one, <code>-1</code> if none or several fit. */
	static int partner(Side side, List<Side> others) {
		int found = -1;
		for (int n = 0; n < others.size(); n++) {
			if (fits(side, others.get(n))) {
				if (found >= 0) {
					return -1;
				}
				found = n;
			}
		}
		return found;
	}

	private static boolean fits(Side side, Side other) {
		if (side.quantity() * other.quantity() >= 0 || Math.abs(side.day().toEpochDay() - other.day().toEpochDay()) > WINDOW_DAYS) {
			return false;
		}
		Side out = side.quantity() < 0 ? side : other;
		Side in = out == side ? other : side;
		if (!names(out, in) && !names(in, out)) {
			return false;
		}
		double ratio = ratio(out.remarks());
		double expected = -out.quantity() * ratio;
		// Fractions are rounded, and the printed ratio is, too.
		return Double.isNaN(ratio) || Math.abs(expected - in.quantity()) <= Math.max(0.01, expected * 0.001);
	}

	private static boolean names(Side side, Side other) {
		String remarks = side.remarks() == null ? "" : side.remarks().toUpperCase(Locale.ROOT);
		return SettlementMatching.hasWord(remarks, other.isin()) || SettlementMatching.hasWord(remarks, other.wkn());
	}

	/** How many units there are for one, {@link Double#NaN} if the remarks do not say so. */
	static double ratio(String remarks) {
		Matcher matcher = RATIO.matcher(remarks == null ? "" : remarks);
		if (!matcher.find()) {
			return Double.NaN;
		}
		double before = Double.parseDouble(matcher.group(1).replace(',', '.'));
		double after = Double.parseDouble(matcher.group(2).replace(',', '.'));
		return before == 0 || after == 0 ? Double.NaN : after / before;
	}

}
