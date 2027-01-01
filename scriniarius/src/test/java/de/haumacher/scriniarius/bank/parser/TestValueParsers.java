/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.ValueParsers.IsinWkn;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Money;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Quantity;

/**
 * Test of {@link ValueParsers} with the texts of both artificial layouts of the buy settlement.
 */
@SuppressWarnings("javadoc")
public class TestValueParsers extends TestCase {

	private static final ArtificialBuySettlement PLAN = ArtificialBuySettlement.SAVINGS_PLAN;

	private static final ArtificialBuySettlement ORDER = ArtificialBuySettlement.SINGLE_ORDER;

	private interface Parser {
		Object parse(String text);
	}

	private static void assertFails(Parser parser, String... texts) {
		for (String text : texts) {
			try {
				Object result = parser.parse(text);
				fail("Must not be parsed: '" + text + "' -> " + result);
			} catch (ParseBlockException ex) {
				// Expected.
			}
		}
	}

	public void testDecimal() {
		assertEquals(new BigDecimal("2.50000"), ValueParsers.decimal(PLAN.quantity()));
		assertEquals(new BigDecimal("-5.31"), ValueParsers.decimal(PLAN.adjustment()));
		assertEquals(new BigDecimal("1242.00"), ValueParsers.decimal(ORDER.grossValue()));
		assertEquals(new BigDecimal("6.90"), ValueParsers.decimal(ORDER.adjustment()));
		assertEquals(new BigDecimal("1234567.5"), ValueParsers.decimal(" 1.234.567,5 "));
		assertEquals(new BigDecimal("1234567"), ValueParsers.decimal("1234567"));
		assertEquals(new BigDecimal("42"), ValueParsers.decimal("+42"));
		assertEquals(new BigDecimal("-0.5"), ValueParsers.decimal("-0,5"));

		// English notation and broken grouping are no German numbers.
		assertFails(ValueParsers::decimal, null, "", "abc", "1,234.56", "1.23", "12.34,5", "1,2,3", "5,31 -",
			"EUR 5");
	}

	public void testMoney() {
		assertEquals(new Money(new BigDecimal("40.12400"), "EUR"), ValueParsers.money("EUR " + PLAN.price()));
		assertEquals(new Money(new BigDecimal("-5.31"), "EUR"), ValueParsers.money("EUR " + PLAN.adjustment()));
		assertEquals(new Money(new BigDecimal("1248.90"), "EUR"), ValueParsers.money("EUR " + ORDER.netTotal()));
		assertEquals(new Money(new BigDecimal("3"), "USD"), ValueParsers.money("  USD   3 "));

		assertFails(ValueParsers::money, null, "", "12,00", "EUR", "eur 12,00", "12,00 EUR", "Stück 12,00",
			"EUR 12,00 x");
	}

	public void testQuantity() {
		assertEquals(new Quantity(new BigDecimal("2.50000"), "Stück"),
			ValueParsers.quantity("Stück " + PLAN.quantity()));
		assertEquals(new Quantity(new BigDecimal("12.00"), "Stück"),
			ValueParsers.quantity("Stück " + ORDER.quantity()));

		assertFails(ValueParsers::quantity, null, "", "12,00", "Stück", "Stück zwölf", "Stück 12,00 EUR");
	}

	public void testDate() {
		assertEquals(LocalDate.of(2031, 3, 5), ValueParsers.date(PLAN.documentDate()));
		assertEquals(LocalDate.of(2031, 3, 4), ValueParsers.date(PLAN.executionDate()));
		// The first date of a longer text.
		assertEquals(LocalDate.of(2032, 11, 11),
			ValueParsers.date(ORDER.executionDate() + " " + ORDER.executionTime()));
		assertEquals(LocalDate.of(2032, 2, 29), ValueParsers.date("vom 29.02.2032 bis 01.03.2032"));

		assertFails(ValueParsers::date, null, "", "2031-03-05", "5.3.2031", "31.02.2031", "00.01.2031",
			"05.13.2031");
	}

	public void testFindDateTime() {
		assertEquals(LocalDateTime.of(2032, 11, 11, 9, 15, 42),
			ValueParsers.findDateTime(ORDER.executionDate() + " " + ORDER.executionTime()));
		assertEquals(LocalDateTime.of(2032, 11, 11, 9, 15, 0), ValueParsers.findDateTime("11.11.2032 09:15"));
		// The layout without time.
		assertNull(ValueParsers.findDateTime(PLAN.executionDate()));
		// A time before the date does not belong to it.
		assertNull(ValueParsers.findDateTime("09:15 am 11.11.2032"));

		assertFails(ValueParsers::findDateTime, null, "", "um 09:15:42 Uhr", "11.11.2032 um 25:00:00 Uhr",
			"11.11.2032 um 09:61 Uhr");
	}

	public void testIsinWkn() {
		assertEquals(new IsinWkn(PLAN.isin(), PLAN.wkn()),
			ValueParsers.isinWkn(PLAN.isin() + " (" + PLAN.wkn() + ")"));
		assertEquals(new IsinWkn(ORDER.isin(), ORDER.wkn()),
			ValueParsers.isinWkn(" " + ORDER.isin() + "(" + ORDER.wkn() + ") "));

		assertFails(ValueParsers::isinWkn, null, "", PLAN.isin(), "(" + PLAN.wkn() + ")",
			"XX0000TEST1 (TEST01)", "xx0000test16 (TEST01)", "XX0000TEST16 (TEST)", "XX0000TEST1X (TEST01)");
	}

	/** A month with its year is a period. A day, an amount and the number of a statement are none. */
	public void testMonths() {
		for (String march : List.of("March 2031", "März 2031", "MÄRZ 2031", "Mrz. 2031", "Mar 2031", "3/2031", "03/2031", "03.2031", "3-2031", "2031-03", "Zeitraum: März 2031", "für März/2031")) {
			assertEquals(march, "[2031-03]", ValueParsers.monthsIn(march).toString());
		}
		assertEquals("[2031-01]", ValueParsers.monthsIn("Jänner 2031").toString());
		assertEquals("[2031-01, 2031-03]", ValueParsers.monthsIn("January to March 2031").toString());
		assertEquals("[2031-01, 2031-03]", ValueParsers.monthsIn("Jan. – Mrz. 2031").toString());
		assertEquals("[2030-11, 2031-01]", ValueParsers.monthsIn("November bis Januar 2031").toString());
		assertEquals("[2030-12, 2031-02]", ValueParsers.monthsIn("12/2030 - 02/2031").toString());
		assertEquals("[2030-12, 2031-02]", ValueParsers.monthsIn("12/2030-02/2031").toString());
		for (String none : List.of("31.03.2031", "31. März 2031", "2031-03-31", "13/2031", "0/2031", "März", "2031", "Nr. 3/2031", "No 3/2031", "Mara 2031", "1.3.2031,5", "EUR 12.2031,50", "01-03/2031", "4.03.2031")) {
			assertEquals(none, "[]", ValueParsers.monthsIn(none).toString());
		}
	}

	public void testIban() {
		assertEquals("DE43123456789012345678", ValueParsers.iban(PLAN.iban()));
		assertEquals("DE43123456789012345678", ValueParsers.iban("DE43123456789012345678"));
		assertEquals("XX11ABCD12345678901", ValueParsers.iban(" XX11 ABCD 1234 5678 901 "));

		assertFails(ValueParsers::iban, null, "", "1234 5678", "DE00 1234", "DEXX 1234 5678 9012 3456 78",
			"de00 1234 5678 9012 3456 78", "DE00-1234-5678-9012-3456-78");
	}
}
