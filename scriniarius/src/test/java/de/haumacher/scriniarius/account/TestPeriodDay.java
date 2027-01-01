/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import static de.haumacher.scriniarius.account.PeriodDayControlProvider.*;

import junit.framework.TestCase;

/**
 * Tests {@link PeriodDayControlProvider}.
 */
@SuppressWarnings("javadoc")
public class TestPeriodDay extends TestCase {

	public void testMonth() {
		assertEquals("2031-03-01", dayOf("March 2031", false));
		assertEquals("2031-03-31", dayOf("März 2031", true));
		assertEquals("2032-02-29", dayOf("2/2032", true));
	}

	/** The field reads these itself. */
	public void testOther() {
		for (String text : new String[] { "", "2031-03-02", "02.03.2031", "3/2/31", "Something" }) {
			assertEquals(text, dayOf(text, true));
		}
	}

}
