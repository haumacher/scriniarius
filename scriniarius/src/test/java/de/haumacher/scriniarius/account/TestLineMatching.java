/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.BankForm.Settlement;
import de.haumacher.scriniarius.account.BookingTexts.Agreement;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;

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

	/** Lines are the same only if nothing else is possible. */
	public void testSameLines() {
		BankLine rent = line("03-01", "Example Housing", 500, 1);
		BankLine shop = line("03-02", "Example Shop", 20, 2);
		BankLine named = line("03-01", "Housing", 500, 1);
		assertEquals("The only one of this day.", Map.of(rent.key(), named.key(), shop.key(), shop.key()), BankImport.keys(List.of(rent, shop), List.of(named, shop), true));
		BankLine april = line("04-01", "Example Housing", 500, 2);
		BankLine aprilNamed = line("04-01", "Housing", 500, 2);
		assertEquals(Map.of(rent.key(), named.key(), april.key(), aprilNamed.key()), BankImport.keys(List.of(rent, april), List.of(named, aprilNamed), true));
		BankLine may = line("05-01", "Somebody else", 500, 2);
		assertEquals("One is gone, and another one of the same amount was found.", Map.of(rent.key(), named.key()), BankImport.keys(List.of(rent, april), List.of(named, may), true));
		assertEquals("Nothing is common.", Map.of(shop.key(), shop.key()), BankImport.keys(List.of(rent, shop), List.of(may, shop, line("05-02", "Example Works", 7, 3)), true));
		// All days were wrong. The amounts tell which line is which, unless they are the same read from both ends.
		BankLine first = line("06-01", "Example Housing", 500, 1);
		BankLine second = line("06-02", "Example Shop", 20, 2);
		assertEquals(Map.of(rent.key(), first.key(), shop.key(), second.key()), BankImport.keys(List.of(rent, shop), List.of(first, second), true));
		assertEquals("In another file, the rent of another month is another line.", Map.of(shop.key(), shop.key()), BankImport.keys(List.of(rent, shop), List.of(shop, april), false));
		assertEquals("A payee read otherwise is none.", Map.of(rent.key(), named.key()), BankImport.keys(List.of(rent, april), List.of(named, may), false));
		BankLine last = line("06-03", "Example Housing", 500, 2);
		assertEquals(Map.of(), BankImport.keys(List.of(rent, april), List.of(first, last), true));
	}

	/** The place alone does not tell which settlement is which: one before it may be gone. */
	public void testSameSettlements() {
		String one = "Artificial Fund";
		String other = "Other Fund";
		assertSame(Map.of(1, 0), true, List.of(purchase(one, 10, 1), purchase(one, 20, 2)), purchase(one, 20, 2));
		assertSame(Map.of(0, 0, 1, 1), true, List.of(purchase(one, 10, 1), purchase(other, 5, 1)), purchase(one, 12, 1), purchase(other, 5, 3));
		assertSame(Map.of(0, 1, 1, 0), true, List.of(purchase(one, 10, 1), purchase(other, 5, 1)), purchase(other, 6, 1), purchase(one, 12, 1));
		assertSame(Map.of(0, 0, 1, 1), true, List.of(purchase(one, 10, 1), purchase(one, 20, 2)), purchase(one, 12, 1), purchase(one, 22, 2));
		assertSame(Map.of(0, 0, 1, 1), true, List.of(purchase(one, 10, 1), purchase(one, 10, 1)), purchase(one, 10, 3), purchase(one, 10, 3));
		assertSame(Map.of(1, 0), true, List.of(purchase(one, 10, 1), purchase(other, 5, 1)), purchase(other, 5, 1), purchase("Third Fund", 7, 1));
		assertSame("Only the security was wrong.", Map.of(0, 0), true, List.of(purchase(one, 10, 1)), purchase(other, 10, 1));
		// The same purchase each month.
		assertSame(Map.of(), false, List.of(purchase(one, 10, 1)), purchase(one, 10, 2));
		assertSame(Map.of(0, 0), false, List.of(purchase(one, 10, 1)), purchase(one, 10, 1));
	}

	private static void assertSame(Map<Integer, Integer> expected, boolean isSameFile, List<Settlement> before, Settlement... now) {
		assertSame(null, expected, isSameFile, before, now);
	}

	private static void assertSame(String message, Map<Integer, Integer> expected, boolean isSameFile, List<Settlement> before, Settlement... now) {
		assertEquals(message, expected, SecurityImport.same(form(before), form(List.of(now)), isSameFile));
	}

	private static BankForm form(List<Settlement> settlements) {
		return new BankForm(BankForm.Type.SECURITIES, null, null, null, null, null, null, null, null, List.of(), null, settlements, List.of(), null);
	}

	private static Settlement purchase(String security, int units, int day) {
		BigDecimal value = BigDecimal.valueOf(units * 10);
		return new Settlement(BankForm.SettlementKind.PURCHASE, null, null, LocalDate.of(2031, 1, day),
			new BankForm.Units(new ProposedPosting.Security(null, null, security), BigDecimal.valueOf(units), null, null, value, null, Map.of()), List.of(), List.of(), value.negate(), null);
	}

	private static BankLine line(String day, String payee, int amount, int number) {
		LocalDate date = LocalDate.parse("2031-" + day);
		BigDecimal value = BigDecimal.valueOf(amount);
		return new BankLine(new ProposedPosting(new AccountRef.DocumentAccount(), value, value, null, day + payee + amount, Integer.valueOf(number), Map.of("bookingDate", date, "counterparty", payee)), date, null);
	}

}
