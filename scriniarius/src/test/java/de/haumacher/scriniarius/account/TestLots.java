/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.List;

import junit.framework.TestCase;

/**
 * Tests the lots of a security, "first in, first out", with fractions of units as a savings plan brings them.
 */
public class TestLots extends TestCase {

	private static final LocalDate DAY = LocalDate.of(2031, 1, 1);

	private static Lots plan() {
		Lots lots = new Lots();
		lots.open("a", DAY, 2.5, 100.00);
		lots.open("b", DAY.plusMonths(1), 2.5, 110.00);
		lots.open("c", DAY.plusMonths(2), 1.25, 60.00);
		return lots;
	}

	public void testSaleEndingInsideALot() {
		Lots lots = plan();
		// 3 units: the whole first lot (100) and 0.5 of the second (22).
		Lots.Disposal sale = lots.sell("s", DAY.plusMonths(3), 3, 150.00);
		assertEquals(28.0, sale.gain(), 1e-9);
		assertEquals(3.25, lots.quantity(), 1e-9);
		assertEquals(88.0 + 60.0, lots.costBasis(), 1e-9);
		assertEquals(0.0, lots.uncovered(), 0.0);
		assertEquals(List.of(new Lots.Slice(DAY, 2.5, 100), new Lots.Slice(DAY.plusMonths(1), 0.5, 22)), lots.slices("s"));
	}

	public void testPiecesGainTheSameAsTheWhole() {
		Lots whole = plan();
		double atOnce = whole.sell("s", DAY.plusMonths(3), 3, 150.00).gain();
		Lots pieces = plan();
		double first = pieces.sell("s1", DAY.plusMonths(3), 1, 50.00).gain();
		double second = pieces.sell("s2", DAY.plusMonths(3), 2, 100.00).gain();
		assertEquals(atOnce, first + second, 1e-9);
		assertEquals(whole.costBasis(), pieces.costBasis(), 1e-9);
	}

	/** A split changes the units only; after all is sold, the gain is what came in minus what was paid. */
	public void testSplitThenSellEverything() {
		Lots lots = plan();
		double gains = lots.sell("s", DAY.plusMonths(3), 3, 150.00).gain();
		assertTrue(lots.split("x", DAY.plusMonths(4), 3.25));
		assertEquals(6.5, lots.quantity(), 1e-9);
		assertEquals(148.0, lots.costBasis(), 1e-9);
		gains += lots.sell("t", DAY.plusMonths(5), 6.5, 200.00).gain();
		assertEquals(0.0, lots.quantity(), 1e-9);
		assertEquals(0.0, lots.costBasis(), 1e-9);
		assertEquals(150.0 + 200.0 - 270.0, gains, 1e-9);
		assertEquals(0.0, lots.uncovered(), 0.0);
	}

	/** Units given away take their cost with them, and those that come for them have their days and their cost. */
	public void testExchange() {
		Lots given = plan();
		assertEquals(0.0, given.transferOut("out", DAY.plusMonths(3), 6.25, 0).gain(), 0.0);
		Lots received = new Lots();
		received.open("later", DAY.plusMonths(2), 1, 7);
		received.inherit("in", 3.125, given.slices("out"), 0);
		assertEquals(4.125, received.quantity(), 1e-9);
		assertEquals(277.0, received.costBasis(), 1e-9);
		assertEquals(DAY, received.lots().get(0).day());
		assertEquals(1.25, received.lots().get(0).remaining(), 1e-9);
	}

	/** More is sold than there is: that is told, not refused. */
	public void testUncovered() {
		Lots lots = new Lots();
		lots.open("a", DAY, 1, 10);
		Lots.Disposal sale = lots.sell("s", DAY, 3, 60);
		assertEquals(50.0, sale.gain(), 1e-9);
		assertEquals(2.0, sale.uncovered(), 1e-9);
		assertEquals(2.0, lots.uncovered(), 1e-9);
	}

	/** A cost nobody knows stays unknown wherever it matters, and only there. */
	public void testUnknownCost() {
		Lots lots = new Lots();
		lots.open("a", DAY, 2, Double.NaN);
		lots.open("b", DAY.plusDays(1), 2, 30);
		assertTrue(Double.isNaN(lots.costBasis()));
		assertTrue(Double.isNaN(lots.sell("s", DAY.plusDays(2), 2, 50).gain()));
		assertEquals(30.0, lots.costBasis(), 1e-9);
		assertEquals(5.0, lots.sell("t", DAY.plusDays(3), 1, 20).gain(), 1e-9);
	}

	public void testAdjustment() {
		Lots lots = plan();
		lots.adjust("r", DAY.plusMonths(3), -62.5);
		assertEquals(207.5, lots.costBasis(), 1e-9);
		assertEquals(75.0, lots.lots().get(0).remainingCost(), 1e-9);
	}

}
