/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.List;
import java.util.Set;

import junit.framework.TestCase;

/**
 * Test case for {@link MarkFunctions}.
 */
public class TestMarkFunctions extends TestCase {

	/** Senders print the same number with different separators. */
	public void testSeparators() {
		assertHas("Account: 7 4002 1234567\nObject: Mill Lane 1", "7 4002 1234567");
		assertHas("Account: 740021234567", "7 4002 1234567");
		assertHas("Account:\u00a07\u00a04002\u00a01234567", "740021234567");
		assertHas("Invoice V-RG-21-0815", "v rg 21 0815");
		assertHas("Invoice V\u2013RG\u201321\u20130815", "V-RG-21-0815");
	}

	/** Two numbers beside each other are found one by one. */
	public void testNumberBesideAnother() {
		String text = "Customer / meter no. 5550123 / 204711\n(please state)";
		assertHas(text, "5550123");
		assertHas(text, "204711");
		assertHasNot(text, "204712");
		assertHas("Meter no.:\n204711\nDate:\n12.04.22", "204711");
	}

	/** A part of a longer number is another number. */
	public void testPartOfALongerNumber() {
		assertHasNot("Mandate 740021234567001", "740021234567");
		assertHasNot("IBAN DE00204711", "204711");
		assertHasNot("Meter 2047110", "204711");
		assertHasNot("Meter A204711", "204711");
	}

	/** What stands on two lines is not one number. */
	public void testLineBreak() {
		assertHasNot("Floor 20\n4711 Sample Town", "204711");
	}

	/** An amount or a date is no number of a matter. */
	public void testAmount() {
		assertHasNot("Total 4711,50 EUR", "4711");
		assertHasNot("Total 1.4711 EUR", "4711");
		assertHasNot("Dated 20.47.11", "204711");
		assertHas("Your number is 204711.", "204711");
		assertHas("Numbers 204711, 204712", "204711");
	}

	/** A number written with dots is found as it is written, and also without them. */
	public void testNumberWithDots() {
		assertHas("Your reference 5.1234.056789.5\n(please state)", "5.1234.056789.5");
		assertHas("Reference: 5.1234.056789.5.", "5.1234.056789.5");
		assertHas("Mandate 512340567895", "5.1234.056789.5");
		assertHasNot("Mandate 512340567895001", "5.1234.056789.5");
		assertHasNot("Reference 5.1234.056789.51", "5.1234.056789.5");
		assertHasNot("Reference 5.1234.056789.5.1", "5.1234.056789.5");
		assertHasNot("Reference 7.5.1234.056789.5", "5.1234.056789.5");
		assertHasNot("Reference 5.1234.056789.5", "056789");
		assertHasNot("Total 16.355 EUR", "16355");
	}

	/** Nothing matches everything. */
	public void testEmpty() {
		assertHasNot("Any text", "");
		assertHasNot("Any text", " - ");
		assertHasNot("Any text", null);
		assertHasNot(null, "204711");
		assertHasNot("", "204711");
	}

	/** The characters of a number are no pattern. */
	public void testNoPattern() {
		assertHasNot("204711", "2.*1");
		assertHas("No. 20(47)11 and 2047 11", "204711");
	}

	/** All numbers are looked for at once: each that the text has is found, as it was given, and only once. */
	public void testSeveralNumbers() {
		String text = "Customer / meter no. 5550123 / 20 47 11, contract v-77. Total 8150,50 EUR";
		assertEquals(Set.of("204711", "V 77", "5550123", "555-0123"),
			MarkFunctions.numbersIn(text, List.of("204711", "V 77", "5550123", "555-0123", "8150", "204712", "", "204711")));
		assertEquals(Set.of(), MarkFunctions.numbersIn(text, List.of()));
		assertEquals(Set.of(), MarkFunctions.numbersIn(null, List.of("204711")));
	}

	/** Two numbers beginning alike, one of them the beginning of the other as it is written. */
	public void testNumbersBeginningAlike() {
		assertEquals(Set.of("7 4002", "7 4002 1234567"),
			MarkFunctions.numbersIn("Account: 7 4002 1234567", List.of("7 4002 1234567", "7 4002", "7 400")));
	}

	/** A sign like a superscript digit goes on with a number, too. */
	public void testSuperscript() {
		assertHasNot("Area 4711\u00b2", "4711");
		assertHasNot("\u00bd4711", "4711");
	}

	private static void assertHas(String text, String number) {
		assertTrue(number + " in: " + text, MarkFunctions.hasNumber(text, number));
	}

	private static void assertHasNot(String text, String number) {
		assertFalse(number + " in: " + text, MarkFunctions.hasNumber(text, number));
	}

}
