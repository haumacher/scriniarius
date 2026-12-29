/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.awt.geom.Rectangle2D;

/**
 * A rectangular region of a page.
 *
 * @param page
 *        The page.
 * @param area
 *        The rectangle in the coordinates of {@link PageText}.
 */
public record PageRegion(PageText page, Rectangle2D area) {

	/**
	 * The region of the given page with the given edges.
	 *
	 * @param left
	 *        The left edge, <code>null</code> for the left edge of the page.
	 * @param top
	 *        The upper edge, <code>null</code> for the upper edge of the page.
	 * @param right
	 *        The right edge, <code>null</code> for the right edge of the page.
	 * @param bottom
	 *        The lower edge, <code>null</code> for the lower edge of the page.
	 * @throws ParseBlockException
	 *         If the region is empty (an edge lies beyond the opposite one), which means that the
	 *         anchors it was computed from are not arranged as expected.
	 */
	public static PageRegion of(PageText page, Double left, Double top, Double right, Double bottom) {
		float l = left == null ? 0f : left.floatValue();
		float t = top == null ? 0f : top.floatValue();
		float r = right == null ? page.width() : right.floatValue();
		float b = bottom == null ? page.height() : bottom.floatValue();
		if (r <= l || b <= t) {
			throw new ParseBlockException(
				"Empty region: left=" + l + " top=" + t + " right=" + r + " bottom=" + b);
		}
		return new PageRegion(page, Region.builder().left(l).top(t).right(r).bottom(b).build());
	}

	/**
	 * The column of this region between the given horizontal positions: same vertical extent,
	 * narrowed to the given edges.
	 *
	 * @param left
	 *        The left edge, <code>null</code> to keep the one of this region.
	 * @param right
	 *        The right edge, <code>null</code> to keep the one of this region.
	 */
	public PageRegion column(Double left, Double right) {
		return of(page,
			Double.valueOf(left == null ? area.getMinX() : Math.max(area.getMinX(), left.doubleValue())),
			Double.valueOf(area.getMinY()),
			Double.valueOf(right == null ? area.getMaxX() : Math.min(area.getMaxX(), right.doubleValue())),
			Double.valueOf(area.getMaxY()));
	}

	/**
	 * The text of the region, see {@link PageText#textInRegion(Rectangle2D)}.
	 */
	public String text() {
		return page.textInRegion(area);
	}
}
