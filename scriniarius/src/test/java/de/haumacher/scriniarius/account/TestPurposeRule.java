/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import junit.framework.TestCase;

/** Tests {@link PurposeRule}. */
public class TestPurposeRule extends TestCase {

	/** A text is found as it stands there, also with characters that mean something in an expression. */
	public void testText() {
		assertTrue(rule("gehalt").isIn("LOHN / GEHALT 03/31"));
		assertTrue(rule("Müller").isIn("MÜLLER"));
		assertTrue(rule("Miete (Garage)").isIn("miete\n(garage) 03/31"));
		assertTrue(rule("Lohn und Gehalt").isIn("Lohn\u00a0und\n Gehalt"));
		assertTrue(rule("Gehalt").isNotIn("Auslagen"));
		assertFalse(rule("Gehalt").isNotIn("Gehalt"));
	}

	public void testExpression() {
		assertTrue(rule("Gehalt|Bonus").isIn("Ein Bonus"));
		assertTrue(rule("^Gehalt \\d{2}/\\d{4}$").isIn("Gehalt  03/2031 "));
		assertTrue(rule("^Gehalt \\d{2}/\\d{4}$").isNotIn("Gehalt 03/2031 und Auslagen"));
		assertTrue(rule("^(?!.*Auslagen)").isIn("Gehalt"));
		assertFalse(rule("^(?!.*Auslagen)").isIn("Gehalt und Auslagen"));
	}

	public void testNothing() {
		assertNull(PurposeRule.of(null));
		assertNull(PurposeRule.of(" \n"));
		assertTrue("A payment without a purpose.", rule("Gehalt").isNotIn(null));
		assertTrue(rule("Gehalt").isSelective());
		assertFalse(rule(".*").isSelective());
		assertFalse(rule("^(?!.*Auslagen)").isSelective());
	}

	public void testProblem() {
		assertNull(PurposeRule.problem(null));
		assertNull(PurposeRule.problem("Miete (Garage)"));
		assertNotNull(PurposeRule.problem("Miete ("));
		assertNotNull(PurposeRule.problem("+"));
	}

	/** One that would take for ever is given up. Nothing is certain then, so the mark fits nothing. */
	public void testTooSlow() {
		for (String text : new String[] { "(a+)+$", "(.*)*(.*)*(.*)*x$" }) {
			PurposeRule rule = rule(text);
			long start = System.nanoTime();
			assertFalse(text, rule.isIn("a".repeat(500) + "!"));
			assertFalse(text, rule.isNotIn("a".repeat(500) + "!"));
			assertTrue(text, rule.isTooSlow());
			assertTrue(text, System.nanoTime() - start < 2_000_000_000L);
		}
		PurposeRule usual = rule("Gehalt.*\\d{2}/\\d{4}|Lohn|Bonus");
		assertTrue(usual.isNotIn("Rechnung 12345 ".repeat(70)));
		assertFalse(usual.isTooSlow());
	}

	private static PurposeRule rule(String text) {
		return PurposeRule.of(text);
	}

}
