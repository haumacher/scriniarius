/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.awt.geom.Rectangle2D;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;

/**
 * Builder for a rectangular region that is defined relative to anchors.
 *
 * <p>
 * Each method sets one of the four edges. A padding is an additional distance in points, positive
 * values move the edge outwards.
 * </p>
 *
 * <pre>
 * Region.builder().left(0).right(pageWidth).topOf(title, 5f).bottomOf(valueDate, 2f).build();
 * </pre>
 */
public final class Region {

	private Float _left, _right, _top, _bottom;

	private Region() {
		// Use builder().
	}

	/**
	 * Starts a region with no edge set.
	 */
	public static Region builder() {
		return new Region();
	}

	/** Sets the left edge. */
	public Region left(float x) {
		_left = Float.valueOf(x);
		return this;
	}

	/** Sets the right edge. */
	public Region right(float x) {
		_right = Float.valueOf(x);
		return this;
	}

	/** Sets the upper edge. */
	public Region top(float y) {
		_top = Float.valueOf(y);
		return this;
	}

	/** Sets the lower edge. */
	public Region bottom(float y) {
		_bottom = Float.valueOf(y);
		return this;
	}

	/** Left edge = left edge of the anchor - padding. */
	public Region leftOf(TextRun a, float padding) {
		return left(a.x() - padding);
	}

	/** Right edge = right edge of the anchor + padding. */
	public Region rightOf(TextRun a, float padding) {
		return right(a.right() + padding);
	}

	/** Upper edge = y of the anchor - padding. */
	public Region topOf(TextRun a, float padding) {
		return top(a.y() - padding);
	}

	/** Lower edge = lower edge of the anchor + padding. */
	public Region bottomOf(TextRun a, float padding) {
		return bottom(a.bottom() + padding);
	}

	/**
	 * The region as rectangle.
	 *
	 * @throws IllegalStateException
	 *         If an edge is not set.
	 */
	public Rectangle2D build() {
		if (_left == null || _right == null || _top == null || _bottom == null) {
			throw new IllegalStateException("Incomplete region: left=" + _left + " right=" + _right + " top=" + _top
				+ " bottom=" + _bottom);
		}
		float left = _left.floatValue();
		float top = _top.floatValue();
		return new Rectangle2D.Float(left, top, _right.floatValue() - left, _bottom.floatValue() - top);
	}
}
