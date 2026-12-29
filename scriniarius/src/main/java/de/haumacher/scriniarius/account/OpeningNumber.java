/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

/**
 * A number of a table that knows what it opens, see {@link NumberButton}. For the table, it is a number like any other: it is aligned, filtered and exported as one.
 */
final class OpeningNumber extends Number {

	private static final long serialVersionUID = 1L;

	private final double _value;

	private final String _tooltip;

	private final transient Object _opens;

	OpeningNumber(double value, String tooltip, Object opens) {
		_value = value;
		_tooltip = tooltip;
		_opens = opens;
	}

	/** What a click opens. */
	Object opens() {
		return _opens;
	}

	/** What is to be said about the number, <code>null</code> for nothing. */
	String tooltip() {
		return _tooltip;
	}

	@Override
	public double doubleValue() {
		return _value;
	}

	@Override
	public float floatValue() {
		return (float) _value;
	}

	@Override
	public long longValue() {
		return (long) _value;
	}

	@Override
	public int intValue() {
		return (int) _value;
	}

	@Override
	public String toString() {
		return Double.toString(_value);
	}

}
