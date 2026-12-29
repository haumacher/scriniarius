/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.BookingTexts.Agreement;

/**
 * Test of {@link BookingTexts}: the normal form of a text and the comparison of the texts two
 * sources state for a booking. All texts are invented.
 */
@SuppressWarnings("javadoc")
public class TestBookingTexts extends TestCase {

	public void testNormalize() {
		assertEquals("", BookingTexts.normalize(null));
		assertEquals("", BookingTexts.normalize("  - / . \n"));
		assertEquals("MUELLERSOEHNEGMBH", BookingTexts.normalize("Müller & Söhne GmbH"));
		assertEquals("MUELLERSOEHNEGMBH", BookingTexts.normalize("MUELLER & SOEHNE GMBH"));
		assertEquals("GROSSEUEBERAERGEROEL", BookingTexts.normalize("Große Über-Ärger Öl"));
		assertEquals("CAFERENEE", BookingTexts.normalize("Café René E."));
		assertEquals("RECHNUNG4711VOM0109", BookingTexts.normalize("Rechnung 4711\n  vom 01.09."));
		assertEquals("STRASSE", BookingTexts.normalize("STRAẞE"));
	}

	public void testAgree() {
		assertTrue(BookingTexts.agree("Müller & Söhne GmbH", "MUELLER & SOEHNE GMBH"));
		// A text cut at its end.
		assertTrue(BookingTexts.agree("BAECKEREI MUELLER & SOEHNE G", "Bäckerei Müller & Söhne Großhandel GmbH"));
		// A text written in blocks of fixed width.
		assertTrue(BookingTexts.agree("RECHNUNG 4711 VOM 01.09. KU   NDENNUMMER 123456",
			"Rechnung 4711 vom 01.09. Kundennummer 123456"));
		// Contained, not only a prefix.
		assertTrue(BookingTexts.agree("Kundennummer 123456", "Rechnung 4711 Kundennummer 123456 Danke"));
		assertFalse(BookingTexts.agree("Alpha Handel", "Beta Markt"));
		assertFalse(BookingTexts.agree(null, "Beta Markt"));
		assertFalse(BookingTexts.agree("", ""));
		// A very short text agrees only if it is equal.
		assertTrue(BookingTexts.agree("AB 1", "ab1"));
		assertFalse(BookingTexts.agree("AB1", "AB12 Handel"));
		assertTrue(BookingTexts.agree("AB12", "AB12 Handel"));
	}

	public void testCompareLines() {
		// Cut counterparty, purpose in blocks: both agree by themselves, the joined texts do not.
		assertEquals(Agreement.AGREE, BookingTexts.compare("BAECKEREI MUELLER & SOEHNE G", "RECHNUNG 4711   SEPTEMBER",
			"Bäckerei Müller & Söhne Großhandel GmbH", "Rechnung 4711 September"));
		// A format that writes counterparty and purpose into one text.
		assertEquals(Agreement.AGREE, BookingTexts.compare("BAECKEREI MUELLER & SOEHNE G", "RECHNUNG 4711 SEPTEMBER",
			null, "Bäckerei Müller & Söhne Großhandel GmbH Rechnung 4711 September"));
		assertEquals(Agreement.AGREE, BookingTexts.compare(null,
			"Bäckerei Müller & Söhne Großhandel GmbH Rechnung 4711 September", "BAECKEREI MUELLER & SOEHNE G",
			"RECHNUNG 4711 SEPTEMBER"));
		// One side states the counterparty only.
		assertEquals(Agreement.AGREE, BookingTexts.compare("Alpha Handel", null, "ALPHA HANDEL", "RECHNUNG 1"));
		// The same counterparty with another purpose is another booking.
		assertEquals(Agreement.CONFLICT,
			BookingTexts.compare("Alpha Handel", "Rechnung 1001", "ALPHA HANDEL", "RECHNUNG 2002"));
		assertEquals(Agreement.CONFLICT, BookingTexts.compare("Alpha Handel", "Rechnung", "Beta Markt", "Rechnung"));
		assertEquals(Agreement.CONFLICT, BookingTexts.compare("Alpha Handel", null, null, "Beta Markt"));
		// No text says nothing.
		assertEquals(Agreement.UNKNOWN, BookingTexts.compare(null, " ", "Beta Markt", "Rechnung"));
		assertEquals(Agreement.UNKNOWN, BookingTexts.compare("Alpha", "x", null, null));
		assertEquals(Agreement.UNKNOWN, BookingTexts.compare(null, null, null, null));
	}

	public void testMoreComplete() {
		// The longer text, whichever side has it.
		assertEquals("Bäckerei Müller & Söhne Großhandel GmbH",
			BookingTexts.moreComplete("BAECKEREI MUELLER & SOEHNE G", "Bäckerei Müller & Söhne Großhandel GmbH"));
		assertEquals("Bäckerei Müller & Söhne Großhandel GmbH",
			BookingTexts.moreComplete("Bäckerei Müller & Söhne Großhandel GmbH", "BAECKEREI MUELLER & SOEHNE G"));
		// Equal normal forms: the original writing.
		assertEquals("Müller & Söhne", BookingTexts.moreComplete("MUELLER & SOEHNE", "Müller & Söhne"));
		assertEquals("Müller & Söhne", BookingTexts.moreComplete("Müller & Söhne", "MUELLER & SOEHNE"));
		assertEquals("Mueller Handel", BookingTexts.moreComplete("MUELLER HANDEL", "Mueller Handel"));
		// Nothing to choose by: the existing one stays.
		assertEquals("Zeile 1\nZeile 2", BookingTexts.moreComplete("Zeile 1\nZeile 2", "Zeile 1 Zeile 2"));
		assertEquals("same", BookingTexts.moreComplete("same", "same"));
		// A real conflict.
		assertNull(BookingTexts.moreComplete("Alpha Handel", "Beta Markt"));
		assertNull(BookingTexts.moreComplete("REF-1", "REF-2"));
	}
}
