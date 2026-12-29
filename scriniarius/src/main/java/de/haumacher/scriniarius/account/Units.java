/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

/**
 * Units of securities. Funds are divided, so they are no whole numbers, and calculating with them leaves a rest.
 */
final class Units {

	/** What is less than this is nothing: banks print at most five decimals. */
	static final double TOLERANCE = 0.000005;

	private Units() {
		// Static utility.
	}

	static boolean isNone(double units) {
		return Math.abs(units) < TOLERANCE;
	}

	static boolean isSame(double units, double other) {
		return isNone(units - other);
	}

	/** The number without the rest of a calculation. */
	static double round(double units) {
		return Math.round(units * 1e6) / 1e6;
	}

	/** The units of a stored value, zero for none. */
	static double of(Object value) {
		return value instanceof Number number ? number.doubleValue() : 0;
	}

}
