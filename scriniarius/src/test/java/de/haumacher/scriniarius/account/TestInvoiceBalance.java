/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.InvoiceBalance.Discount;
import de.haumacher.scriniarius.account.InvoiceBalance.Part;

/**
 * Tests what is left to pay of an invoice, or was paid too much.
 */
public class TestInvoiceBalance extends TestCase {

	/** The discount counts for a payment in time, that is booked on the next working day. March 12, 2026 is a Thursday. */
	public void testDiscount() {
		assertEquals("in time", 0, rest(2, "2026-03-12", "2026-03-12", 12000, 11760));
		assertEquals("booked on the next day", 0, rest(2, "2026-03-12", "2026-03-13", 12000, 11760));
		assertEquals("booked after the weekend", 0, rest(2, "2026-03-13", "2026-03-16", 12000, 11760));
		assertEquals("a day late", 240, rest(2, "2026-03-11", "2026-03-13", 12000, 11760));
		// 2 % of 99,99 leave 97,9902.
		assertEquals("rounded down", 0, rest(2, "2026-03-12", "2026-03-12", 9999, 9799));
		assertEquals("rounded up", 0, rest(2, "2026-03-12", "2026-03-12", 9999, 9800));

		assertNull(Discount.of(Double.valueOf(100), day("2026-03-12")));
		assertNull(Discount.of(Double.valueOf(2), null));
		assertEquals(9800, new Discount(2, day("2026-03-12")).least(10000));
		assertEquals(9800, new Discount(2, day("2026-03-12")).most(10000));
	}

	private static long rest(int percent, String until, String paid, long amount, long part) {
		return new InvoiceBalance(amount, List.of(new Part(day(paid), part)), new Discount(percent, day(until)), 0, false).rest();
	}

	public void testBalance() {
		Map<String, InvoiceBalance> cases = new LinkedHashMap<>();
		List<Part> forty = List.of(new Part(day("2026-03-10"), 8000));
		Discount discount = new Discount(2, day("2026-03-12"));
		cases.put("nothing paid", new InvoiceBalance(12000, List.of(), discount, 0, false));
		cases.put("part", new InvoiceBalance(12000, forty, null, 0, false));
		cases.put("rest waived", new InvoiceBalance(12000, forty, null, 4000, false));
		cases.put("waived, but no payment left", new InvoiceBalance(12000, List.of(), null, 4000, false));
		cases.put("marked", new InvoiceBalance(12000, List.of(), null, 0, true));
		cases.put("too much", new InvoiceBalance(7000, forty, null, 0, false));
		cases.put("with discount", new InvoiceBalance(12000, List.of(new Part(day("2026-03-12"), 11760)), discount, 0, false));
		cases.put("discount in two parts", new InvoiceBalance(12000, List.of(new Part(day("2026-03-10"), 5880), new Part(day("2026-03-11"), 5880)), discount, 0, false));
		cases.put("came back", new InvoiceBalance(12000, List.of(new Part(day("2026-03-10"), 12000), new Part(day("2026-03-12"), -12000)), null, 0, false));
		cases.put("read again with a higher amount", new InvoiceBalance(13000, List.of(new Part(day("2026-03-10"), 12000)), null, 0, false));

		Map<String, String> actual = new HashMap<>();
		cases.forEach((name, balance) -> actual.put(name, balance.rest() + "/" + balance.over()));
		assertEquals(Map.of("nothing paid", "12000/0", "part", "4000/0", "rest waived", "0/0", "waived, but no payment left", "12000/0", "marked", "0/0",
			"too much", "0/1000", "with discount", "0/0", "discount in two parts", "0/0", "came back", "12000/0", "read again with a higher amount", "1000/0"), actual);
	}

	private static LocalDate day(String day) {
		return LocalDate.parse(day);
	}

}
