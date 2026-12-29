/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Arrays;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.BookingTexts.Agreement;

/**
 * Test of {@link LineMatching}: the decision table for lines that another source may have booked
 * already. A table is written as one text per line with a letter per candidate: <code>A</code> the
 * texts agree, <code>C</code> they conflict, <code>U</code> one side has no text, <code>-</code> not
 * comparable (another day).
 */
@SuppressWarnings("javadoc")
public class TestLineMatching extends TestCase {

	private static final int NEW = LineMatching.NEW;

	private static final int OPEN = LineMatching.UNDECIDED;

	private static void assertDecision(String expected, String... rows) {
		Agreement[][] table = new Agreement[rows.length][];
		for (int n = 0; n < rows.length; n++) {
			table[n] = new Agreement[rows[n].length()];
			for (int m = 0; m < rows[n].length(); m++) {
				table[n][m] = switch (rows[n].charAt(m)) {
					case 'A' -> Agreement.AGREE;
					case 'C' -> Agreement.CONFLICT;
					case 'U' -> Agreement.UNKNOWN;
					default -> null;
				};
			}
		}
		assertEquals(String.join("/", rows), expected, Arrays.toString(LineMatching.assign(table)));
	}

	private static String result(int... decisions) {
		return Arrays.toString(decisions);
	}

	public void testNoCandidates() {
		assertDecision(result());
		assertDecision(result(NEW, NEW), "", "");
		assertDecision(result(NEW), "--");
	}

	public void testSingleCandidateIsTheSameBookingWhateverTheTexts() {
		assertDecision(result(0), "A");
		assertDecision(result(0), "C");
		assertDecision(result(0), "U");
	}

	public void testTextsDecideAmongSeveralCandidates() {
		assertDecision(result(1), "CA");
		assertDecision(result(1, 0), "CA", "AC");
		// The second line fits only the first candidate, so the first line takes the second one.
		assertDecision(result(1, 0), "AA", "AC");
	}

	public void testIdenticalLinesArePairedInOrder() {
		assertDecision(result(0, 1), "AA", "AA");
		// Three equal lines against two: the third is a new booking.
		assertDecision(result(0, 1, NEW), "AA", "AA", "AA");
		// Two equal lines against three: one candidate stays as it is.
		assertDecision(result(0, 1), "AAA", "AAA");
	}

	public void testLeftoverWithOneCandidateEach() {
		// One pair by text; one line and one candidate remain: the same booking.
		assertDecision(result(0, 1), "AC", "CC");
		// As many lines as candidates, no text agrees: the same bookings in their order.
		assertDecision(result(0, 1), "CC", "CC");
	}

	public void testUndecided() {
		// One line, two candidates, no text agrees.
		assertDecision(result(OPEN), "CC");
		// Two lines, one candidate.
		assertDecision(result(OPEN, OPEN), "C", "C");
		// The pair by text is kept, the rest is open.
		assertDecision(result(0, OPEN), "ACC", "CCC");
		assertDecision(result(OPEN), "CU");
	}

	public void testLinesWithoutTextAreInterchangeable() {
		assertDecision(result(0, 1, NEW), "UU", "UU", "UU");
		assertDecision(result(0), "UU");
	}

	public void testDaysSeparateGroups() {
		// Two groups, each with one line and one candidate.
		assertDecision(result(0, 1), "C-", "-C");
		// The first group is open, the second one is decided.
		assertDecision(result(OPEN, 2), "CC-", "--C");
		// A candidate of another day is never taken.
		assertDecision(result(NEW, 0), "-", "C");
		// Equal numbers, but the days do not let both lines find a candidate.
		assertDecision(result(0, OPEN, NEW), "CC", "C-", "--");
	}
}
