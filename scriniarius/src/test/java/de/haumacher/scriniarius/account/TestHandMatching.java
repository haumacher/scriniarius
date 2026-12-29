/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.HandMatching.Entry;

/**
 * Test of {@link HandMatching}. A line and a booking are written as <code>"day party"</code>.
 */
public class TestHandMatching extends TestCase {

	private static final String NEW = String.valueOf(LineMatching.NEW);

	private static final String OPEN = String.valueOf(LineMatching.UNDECIDED);

	private static void assertDecision(String expected, String lines, String bookings) {
		assertEquals("[" + expected + "]", Arrays.toString(HandMatching.assign(entries(lines), entries(bookings))));
	}

	private static List<Entry> entries(String text) {
		return text.isEmpty() ? List.of() : Stream.of(text.split(", ")).map(entry -> {
			String[] parts = entry.split(" ", 2);
			return new Entry(Long.parseLong(parts[0]), HandMatching.MAX_DISTANCE, parts[1], null, parts[1]);
		}).toList();
	}

	/** Up to three days apart, whatever the texts. */
	public void testDistance() {
		assertDecision("0", "10 Shop", "13 Else");
		assertDecision("0", "10 Shop", "7 Else");
		assertDecision(NEW, "10 Shop", "14 Shop");
		assertDecision(NEW, "10 Shop", "");
	}

	/** The nearest day wins, then the text. */
	public void testNearest() {
		assertDecision("1", "10 Shop", "8 Shop, 11 Else");
		assertDecision("1", "10 Shop", "11 Else, 9 Shop");
		assertDecision("1, 0", "10 Shop, 12 Shop", "12 Shop, 10 Shop");
	}

	/** Each booking is one line only; the other one is new. */
	public void testOneToOne() {
		assertDecision("0, " + NEW, "10 Shop, 11 Shop", "10 Shop");
		assertDecision(NEW + ", 0", "9 Shop, 11 Shop", "11 Shop");
		assertDecision("0, 1", "10 Shop, 10 Shop", "10 Shop, 10 Shop");
		assertDecision("0, " + NEW, "10 Shop, 10 Shop", "10 Shop");
	}

	/** A tie is not guessed, unless it makes no difference. */
	public void testTie() {
		assertDecision(OPEN, "10 Shop", "9 Else, 11 Other");
		assertDecision("0", "10 Shop", "9 Else, 11 Else");
		assertDecision(OPEN + ", " + OPEN, "10 Shop, 10 Market", "10 Else");
	}

}
