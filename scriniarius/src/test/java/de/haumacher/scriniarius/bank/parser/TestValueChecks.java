/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.time.LocalDate;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.ValueParsers.IsinWkn;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Quantity;

/**
 * Test of the value blocks of {@link ValueParsers} added for the holdings view, the depot statement
 * and the account export: amounts followed by their unit, the second form of ISIN and WKN, and the
 * check digits of ISIN and IBAN. The texts are those of {@link ArtificialHoldings},
 * {@link ArtificialDepotStatement} and {@link ArtificialAccountCsv}.
 */
@SuppressWarnings("javadoc")
public class TestValueChecks extends TestCase {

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

	/**
	 * The day before the first booking of a statement, for the two statements of
	 * {@link ArtificialBankStatement}, and the general cases.
	 */
	public void testAddDays() {
		LocalDate first = ValueParsers.date(ArtificialBankStatement.FIRST.bookings().get(0).valueDate());
		assertEquals(LocalDate.of(2031, 1, 13), ParserFunctions.addDays(first, -1));
		LocalDate second = ValueParsers.date(ArtificialBankStatement.SECOND.bookings().get(0).valueDate());
		assertEquals(LocalDate.of(2031, 5, 1), ParserFunctions.addDays(second, -1));

		// Across a month, a year and a leap day; the inverse of the number of days between dates.
		assertEquals(LocalDate.of(2031, 12, 31), ParserFunctions.addDays(LocalDate.of(2032, 1, 1), -1));
		assertEquals(LocalDate.of(2032, 2, 29), ParserFunctions.addDays(LocalDate.of(2032, 2, 28), 1));
		assertEquals(LocalDate.of(2032, 3, 1), ParserFunctions.addDays(LocalDate.of(2032, 2, 28), 2));
		assertEquals(first, ParserFunctions.addDays(first, 0));
		assertEquals(second, ParserFunctions.addDays(first, (long) ParserFunctions.days(first, second)));
	}

	public void testAmountUnit() {
		// The holdings view.
		assertEquals(new Quantity(new BigDecimal("25"), "Stück"),
			ValueParsers.amountUnit(ArtificialHoldings.SINGLE.quantity()));
		assertEquals(new Quantity(new BigDecimal("7.5"), "Stück"),
			ValueParsers.amountUnit(ArtificialHoldings.SHIFTED.quantity()));
		assertEquals(new Quantity(new BigDecimal("12345.67"), "EUR"),
			ValueParsers.amountUnit(ArtificialHoldings.SINGLE.depotTotal()));
		assertEquals(new Quantity(new BigDecimal("532.60"), "EUR"),
			ValueParsers.amountUnit(ArtificialHoldings.SINGLE.gain()));
		assertEquals(new Quantity(new BigDecimal("-28.90"), "EUR"),
			ValueParsers.amountUnit(ArtificialHoldings.SHIFTED.gain()));
		// The depot statement.
		assertEquals(new Quantity(new BigDecimal("28223.28"), "EUR"),
			ValueParsers.amountUnit(ArtificialDepotStatement.TWO_PAGES.total()));
		assertEquals(new Quantity(new BigDecimal("0.051"), "EUR"),
			ValueParsers.amountUnit(ArtificialDepotStatement.ONE_PAGE.positions().get(2).price()));
		// Without space, as some text extractions deliver it.
		assertEquals(new Quantity(new BigDecimal("80.00"), "EUR"), ValueParsers.amountUnit(" 80,00EUR "));
		assertEquals(new Quantity(new BigDecimal("3.84"), "%"), ValueParsers.amountUnit("3,84 %"));

		assertFails(ValueParsers::amountUnit, null, "", "25", "Stück", "Stück 25", "EUR 80,00", "25 Stück 3",
			"1,234.5 EUR", "25 5");
	}

	public void testIsinWknForms() {
		ArtificialHoldings holdings = ArtificialHoldings.SINGLE;
		IsinWkn expected = new IsinWkn(holdings.isin(), holdings.wkn());
		assertEquals(expected, ValueParsers.isinWkn("ISIN " + holdings.isin() + " / WKN " + holdings.wkn()));
		assertEquals(expected, ValueParsers.isinWkn(" ISIN  " + holdings.isin() + "/WKN " + holdings.wkn() + " "));
		ArtificialDepotStatement.Position position = ArtificialDepotStatement.ONE_PAGE.positions().get(0);
		assertEquals(expected, ValueParsers.isinWkn(position.isin() + " (" + position.wkn() + ")"));

		assertFails(ValueParsers::isinWkn, "ISIN " + holdings.isin(), "ISIN " + holdings.isin() + " / WKN",
			"ISIN " + holdings.isin() + " / " + holdings.wkn(), holdings.isin() + " / WKN " + holdings.wkn(),
			"ISIN XX000TEST01 / WKN TEST01");
	}

	public void testIsinCheckDigit() {
		// The invented ISINs of the fixtures have correct check digits.
		assertTrue(ValueParsers.isinValid(ArtificialHoldings.SINGLE.isin()));
		assertTrue(ValueParsers.isinValid(ArtificialHoldings.SHIFTED.isin()));
		for (ArtificialDepotStatement.Position position : ArtificialDepotStatement.TWO_PAGES.positions()) {
			assertTrue(position.isin(), ValueParsers.isinValid(position.isin()));
		}
		// Digits behind the country code.
		assertTrue(ValueParsers.isinValid("XX1234567899"));

		// A changed digit, swapped digits, another form.
		for (String invalid : new String[] { "XX000TEST011", "XX1234567898", "XX1234657899",
			"XX123456789", "XX12345678990", "xx1234567899", "XX 1234567899", "", null,
			// Syntactically correct only.
			"YY0000TEST25" }) {
			assertFalse(invalid, ValueParsers.isinValid(invalid));
		}
	}

	public void testIbanCheckDigits() {
		assertTrue(ValueParsers.ibanValid(ArtificialAccountCsv.IBAN));
		// Also with letters in the account part, the example of the standard.
		assertTrue(ValueParsers.ibanValid("DE51900000170532013000"));
		assertTrue(ValueParsers.ibanValid("GB82WEST12345698765432"));

		for (String invalid : new String[] { "DE51900000170532013001", "DE15900000170532013000",
			"DE51900000170523013000", "DE51 9000 0017 0532 0130 00", "de51900000170532013000", "DE51", "", null,
			// Syntactically correct only.
			"DE00123456789012345678" }) {
			assertFalse(invalid, ValueParsers.ibanValid(invalid));
		}
	}

	public void testGermanIban() {
		assertEquals(ArtificialAccountCsv.IBAN,
			ValueParsers.germanIban("50010517", ArtificialAccountCsv.EXPORT.accountNumber()));
		// The account number is filled with zeros.
		assertEquals("DE51900000170532013000", ValueParsers.germanIban("90000017", "532013000"));
		assertEquals("DE51900000170532013000", ValueParsers.germanIban(" 900 000 17 ", "0532013000"));
		// Check digits below 10.
		assertEquals("DE23999999990000202051", ValueParsers.germanIban("99999999", "202051"));
		assertTrue(ValueParsers.ibanValid(ValueParsers.germanIban("50010517", "42")));

		assertFails(text -> ValueParsers.germanIban(text, "42"), null, "", "5001051", "500105170", "5001051X");
		assertFails(text -> ValueParsers.germanIban("50010517", text), null, "", "12345678901", "12A", "-1");
	}
}
