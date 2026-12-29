/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.List;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.SettlementMatching.Decision;
import de.haumacher.scriniarius.account.SettlementMatching.Money;
import de.haumacher.scriniarius.account.SettlementMatching.Settlement;

/**
 * Tests which line of a bank account is the money of a settlement, and the two notices of an exchange.
 */
public class TestSettlementMatching extends TestCase {

	private static final LocalDate DAY = LocalDate.of(2031, 6, 3);

	private static final String ISIN = "XX000TEST010";

	private static Settlement settlement(long cents) {
		return new Settlement(cents, DAY.minusDays(4), DAY, ISIN, "TEST01", "World ETF", "777888999.001", "ING");
	}

	private static Money line(int days, String party, String text) {
		return new Money(-98000, DAY.plusDays(days), party, text, true);
	}

	private static Decision decide(Money... lines) {
		return SettlementMatching.decide(List.of(settlement(-98000)), List.of(lines)).get(0);
	}

	private static void assertTaken(int line, Money... lines) {
		assertEquals(new Decision(line, List.of()), decide(lines));
	}

	private static void assertAsked(List<Integer> choices, Money... lines) {
		assertEquals(new Decision(-1, choices), decide(lines));
	}

	/** The line names the security, the ISIN, the order, or only the bank. */
	public void testNames() {
		assertTaken(0, line(0, "Wertpapierkauf", "World ETF 7 Anteile"));
		assertTaken(0, line(1, "Somebody", "ISIN XX000TEST010"));
		assertTaken(0, line(1, "Somebody", "Order 777888999.001"));
		assertTaken(0, line(2, "ING", "Abrechnung"));
		assertTaken(0, line(0, null, null));
	}

	/** Nothing far away, before the trade, of another amount or about another security. */
	public void testNotIt() {
		assertAsked(List.of(), line(6, "Wertpapierkauf", "World ETF"));
		assertAsked(List.of(), line(-5, "Wertpapierkauf", "World ETF"));
		assertAsked(List.of(), new Money(-98001, DAY, "Wertpapierkauf", "World ETF", true));
		assertAsked(List.of(), line(0, "Wertpapierkauf", "ISIN XX000TEST028"));
	}

	/** The better one wins, one that says nothing of securities is asked about. */
	public void testBetter() {
		assertTaken(1, line(0, "Wertpapierkauf", "Depot"), line(1, "Wertpapierkauf", "World ETF"));
		assertTaken(1, line(1, "Wertpapierkauf", "World ETF"), line(0, "Wertpapierkauf", "World ETF"));
		assertAsked(List.of(Integer.valueOf(0)), line(0, "Garage Beispiel", "Repair"));
		assertTaken(1, line(0, "Garage Beispiel", "Repair"), line(1, "Wertpapierkauf", ""));
	}

	/** Two that fit equally well and say different things are a question. */
	public void testTwo() {
		assertAsked(List.of(Integer.valueOf(0), Integer.valueOf(1)), line(1, "Wertpapierkauf", "Order A"), line(2, "Wertpapierkauf", "Order B"));
	}

	/** What a person has said something else about is asked for, and only if it looks like it. */
	public void testDecidedByAPerson() {
		assertAsked(List.of(Integer.valueOf(0)), new Money(-98000, DAY, "Wertpapierkauf", "World ETF", false));
		assertAsked(List.of(), new Money(-98000, DAY, "Garage Beispiel", "Repair", false));
	}

	/** Two equal settlements have two equal lines: which is which makes no difference. */
	public void testEqualOnes() {
		List<Decision> decided = SettlementMatching.decide(List.of(settlement(-98000), settlement(-98000)),
			List.of(line(0, "Wertpapierkauf", "World ETF"), line(0, "Wertpapierkauf", "World ETF")));
		assertEquals(2, decided.stream().map(Decision::line).filter(line -> line.intValue() >= 0).distinct().count());
	}

	/** Both settlements fit the one line, so nothing is guessed. */
	public void testOneLineForTwo() {
		Settlement other = new Settlement(-98000, DAY.minusDays(4), DAY, "XX000TEST028", "TEST02", "Health Fund", null, "ING");
		List<Decision> decided = SettlementMatching.decide(List.of(settlement(-98000), other), List.of(line(0, "Wertpapierkauf", "Depot")));
		assertEquals(List.of(new Decision(-1, List.of(Integer.valueOf(0))), new Decision(-1, List.of(Integer.valueOf(0)))), decided);
	}

	private static Exchanges.Side side(String isin, String wkn, double quantity, int days, String remarks) {
		return new Exchanges.Side(isin, wkn, quantity, DAY.plusDays(days), remarks);
	}

	public void testExchange() {
		Exchanges.Side out = side(ISIN, "TEST01", -20, 0, "Fondsfusion im Verh. 1:0,5 in WKN TEST02");
		Exchanges.Side in = side("XX000TEST028", "TEST02", 10, 3, "Fondsfusion");
		assertEquals(0, Exchanges.partner(out, List.of(in)));
		assertEquals(0, Exchanges.partner(in, List.of(out)));
		assertEquals("Several fit.", -1, Exchanges.partner(out, List.of(in, in)));
		assertEquals("Another ratio.", -1, Exchanges.partner(out, List.of(side("XX000TEST028", "TEST02", 20, 3, ""))));
		assertEquals("Too late.", -1, Exchanges.partner(out, List.of(side("XX000TEST028", "TEST02", 10, 11, ""))));
		assertEquals("Both came.", -1, Exchanges.partner(in, List.of(in)));
		assertEquals("Nothing names the other.", -1, Exchanges.partner(side(ISIN, "TEST01", -20, 0, "Fusion"), List.of(in)));
		assertEquals(0.5, Exchanges.ratio("im Verh. 1:0,5"), 0);
		assertTrue(Double.isNaN(Exchanges.ratio(null)));
	}

}
