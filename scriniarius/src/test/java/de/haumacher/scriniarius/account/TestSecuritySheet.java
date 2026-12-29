/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.SecuritySheet.Event;
import de.haumacher.scriniarius.account.SecuritySheet.Line;
import de.haumacher.scriniarius.account.SecuritySheet.Movement;
import de.haumacher.scriniarius.account.SecuritySheet.Point;

/**
 * Tests the units of a security after each booking, and what is calculated from the holdings documents state.
 */
public class TestSecuritySheet extends TestCase {

	private static final double UNKNOWN = Double.NaN;

	private static LocalDate day(int month, int day) {
		return LocalDate.of(2031, month, day);
	}

	private static Event<String> trade(int month, int day, double quantity, double cost) {
		return new Event<>("trade", day(month, day), Movement.TRADE, quantity, cost);
	}

	private static Event<String> split(int month, int day, double quantity) {
		return new Event<>("split", day(month, day), Movement.SPLIT, quantity, 0);
	}

	private static Point point(int month, int day, double quantity, double cost) {
		return new Point(day(month, day), quantity, cost);
	}

	private static String lines(List<Event<String>> events, Point... points) {
		return SecuritySheet.lines(events, List.of(points)).stream().map(line -> String.format(Locale.ROOT, "%s %s %+.4f = %.4f%s", line.day(),
			line.event() == null ? line.kind() : line.event().key(), line.quantity(), line.after(), Double.isNaN(line.cost()) ? "" : String.format(Locale.ROOT, " (%.2f)", line.cost())))
			.collect(Collectors.joining("\n"));
	}

	private static boolean isClosed(List<Event<String>> events, Point... points) {
		List<Line<String>> lines = SecuritySheet.lines(events, List.of(points));
		return SecuritySheet.isClosed(lines);
	}

	/** The purchases of the plan: 3, 5 and 7 units. */
	public void testPurchases() {
		assertEquals("""
			2031-03-01 trade +3.0000 = 3.0000
			2031-09-01 trade +5.0000 = 8.0000
			2031-11-01 trade +7.0000 = 15.0000""", lines(List.of(trade(11, 1, 7, 980), trade(3, 1, 3, 300), trade(9, 1, 5, 550))));
	}

	/** A price from before a split is one of units that were worth more. */
	public void testPriceAfterSplit() {
		List<Line<String>> lines = SecuritySheet.lines(List.of(trade(1, 1, 20, 1000), split(5, 5, 20), split(8, 8, -30)), List.of());
		assertEquals(2.0, SecuritySheet.splitSince(lines, day(5, 1)), 0.0001);
		assertEquals(4.0, SecuritySheet.splitSince(lines, day(5, 5)), 0.0001);
		assertEquals(1.0, SecuritySheet.splitSince(lines, day(8, 8)), 0.0001);
		assertEquals(1.0, SecuritySheet.splitSince(List.of(), day(1, 1)), 0.0001);
	}

	public void testNothing() {
		assertEquals("", lines(List.of()));
		assertFalse("One that never had units is not sold.", isClosed(List.of()));
	}

	/** A fitting document changes nothing, a second one of the day neither. */
	public void testFittingDocument() {
		List<Event<String>> events = List.of(trade(3, 1, 3, 300), trade(9, 1, 5, 550));
		assertEquals(lines(events), lines(events, point(6, 30, 3, UNKNOWN), point(12, 31, 8, 850), point(12, 31, 8, 850)));
	}

	/** The settlement of 7 units is missing: they count from the document on, and the line goes when it arrives. */
	public void testMissing() {
		assertEquals("""
			2031-03-01 trade +8.0000 = 8.0000
			2031-06-30 MISSING +7.0000 = 15.0000
			2031-09-01 trade -1.0000 = 14.0000""", lines(List.of(trade(3, 1, 8, 850), trade(9, 1, -1, -150)), point(6, 30, 15, UNKNOWN)));
		assertEquals("""
			2031-03-01 trade +8.0000 = 8.0000
			2031-05-30 trade +7.0000 = 15.0000
			2031-09-01 trade -1.0000 = 14.0000""", lines(List.of(trade(3, 1, 8, 850), trade(9, 1, -1, -150), trade(5, 30, 7, 980)), point(6, 30, 15, UNKNOWN)));
	}

	/** Traded days before the document, which does not know it yet. Longer before, it is a difference. */
	public void testTradeStillSettling() {
		List<Event<String>> events = List.of(trade(3, 1, 8, 850), trade(6, 27, 5, 600), trade(6, 28, -2, -250));
		assertEquals(lines(events), lines(events, point(6, 30, 8, UNKNOWN)));
		assertEquals(lines(events), lines(events, point(6, 30, 13, UNKNOWN)));
		assertEquals(lines(events), lines(events, point(6, 30, 8, UNKNOWN), point(7, 31, 11, UNKNOWN)));
		assertTrue(lines(events, point(6, 30, 7, UNKNOWN)).contains("MISSING -4.0000 = 7.0000"));
		assertTrue(lines(events, point(7, 31, 8, UNKNOWN)).contains("MISSING -3.0000 = 8.0000"));
	}

	/** What the missing units have cost follows from the cost of all, if the bank states that. */
	public void testMissingWithCost() {
		assertEquals("""
			2031-03-01 trade +8.0000 = 8.0000
			2031-06-30 MISSING +7.0000 = 15.0000 (980.00)""", lines(List.of(trade(3, 1, 8, 850)), point(6, 30, 15, 1830)));
	}

	/** Missing sales are calculated, too. A security with one is not done with. */
	public void testMissingSale() {
		assertEquals("""
			2031-03-01 trade +8.0000 = 8.0000
			2031-06-30 MISSING -8.0000 = 0.0000""", lines(List.of(trade(3, 1, 8, 850)), point(6, 30, 0, UNKNOWN)));
		assertFalse(isClosed(List.of(trade(3, 1, 8, 850)), point(6, 30, 0, UNKNOWN)));
	}

	/** The first document of a portfolio whose purchases are older than all documents, also with a split in between. */
	public void testOpening() {
		assertEquals("2031-06-30 OPENING +15.0000 = 15.0000", lines(List.of(), point(6, 30, 15, UNKNOWN)));
		assertEquals("2031-06-30 OPENING +15.0000 = 15.0000 (1830.00)", lines(List.of(), point(6, 30, 15, 1830)));
		assertEquals("""
			2031-04-01 OPENING +10.0000 = 10.0000 (1830.00)
			2031-04-01 split +10.0000 = 20.0000""", lines(List.of(split(4, 1, 10)), point(6, 30, 20, 1830)));
	}

	/** What was sold before is part of what was there, but nobody knows what it had cost. */
	public void testOpeningWithSale() {
		assertEquals("""
			2031-03-01 OPENING +20.0000 = 20.0000
			2031-03-01 trade -5.0000 = 15.0000""", lines(List.of(trade(3, 1, -5, -700)), point(6, 30, 15, 1830)));
		assertEquals("""
			2031-03-01 OPENING +5.0000 = 5.0000
			2031-03-01 trade -5.0000 = 0.0000""", lines(List.of(trade(3, 1, -5, -700))));
		assertTrue("The opening holding is nothing that is missing.", isClosed(List.of(trade(3, 1, -5, -700))));
	}

	/** Less than was sold after a document. */
	public void testSoldMoreThanThere() {
		assertEquals("""
			2031-06-30 OPENING +3.0000 = 3.0000
			2031-07-01 MISSING +2.0000 = 5.0000
			2031-07-01 trade -5.0000 = 0.0000""", lines(List.of(trade(7, 1, -5, -700)), point(6, 30, 3, UNKNOWN)));
	}

	/** A split doubles the units, the cost stays: what is missing after it costs the rest. */
	public void testSplit() {
		assertEquals("""
			2031-03-01 trade +10.0000 = 10.0000
			2031-04-01 split +10.0000 = 20.0000
			2031-06-30 MISSING +5.0000 = 25.0000 (100.00)""", lines(List.of(trade(3, 1, 10, 500), split(4, 1, 10)), point(6, 30, 25, 600)));
	}

	/** Of one day, purchases come first, and a document states the end of its day. */
	public void testSameDay() {
		assertEquals("""
			2031-06-30 trade +5.0000 = 5.0000
			2031-06-30 trade -5.0000 = 0.0000""", lines(List.of(trade(6, 30, -5, -60), trade(6, 30, 5, 50)), point(6, 30, 0, UNKNOWN)));
		assertTrue(isClosed(List.of(trade(6, 30, -5, -60), trade(6, 30, 5, 50)), point(6, 30, 0, UNKNOWN)));
	}

	/** Fractions leave no rest. */
	public void testFractions() {
		assertTrue(isClosed(List.of(trade(1, 1, 0.1, 1), trade(1, 2, 0.2, 2), trade(1, 3, -0.3, -4))));
		assertFalse(isClosed(List.of(trade(1, 1, 0.1, 1), trade(1, 2, 0.2, 2), trade(1, 3, -0.2999, -4))));
	}

}
