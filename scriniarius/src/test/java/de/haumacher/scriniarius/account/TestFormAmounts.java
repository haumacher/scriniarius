/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import de.haumacher.scriniarius.account.BankForm.Charge;
import de.haumacher.scriniarius.account.BankForm.ChargeKind;
import de.haumacher.scriniarius.account.BankForm.Settlement;
import de.haumacher.scriniarius.account.BankForm.SettlementKind;
import de.haumacher.scriniarius.account.BankForm.Type;
import de.haumacher.scriniarius.account.BankForm.Units;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;

import junit.framework.TestCase;

/**
 * Tests {@link FormAmounts}.
 */
@SuppressWarnings("javadoc")
public class TestFormAmounts extends TestCase {

	private static BigDecimal number(String text) {
		return new BigDecimal(text);
	}

	private static Charge tax(String label, String amount) {
		return new Charge(ChargeKind.TAX, label, number(amount), label);
	}

	private static Settlement income(String gross, String net, Map<String, Object> stated, Charge... charges) {
		return new Settlement(SettlementKind.INCOME, null, null, null, new Units(null, null, null, null, number(gross), "units", stated), List.of(), List.of(charges), number(net), null);
	}

	private static BankForm form(List<Settlement> settlements, List<ProposedSnapshotPosition> positions, String total) {
		return new BankForm(settlements.isEmpty() ? Type.PORTFOLIO : Type.SECURITIES, null, null, null, null, null, null, null, null, List.of(), null, settlements, positions,
			total == null ? null : number(total));
	}

	private static void assertContains(FormAmounts amounts, String... numbers) {
		for (String number : numbers) {
			assertTrue(number, amounts.contains(number(number)));
		}
	}

	private static void assertMissing(FormAmounts amounts, String... numbers) {
		for (String number : numbers) {
			assertFalse(number, amounts.contains(number(number)));
		}
	}

	public void testSums() {
		FormAmounts amounts = FormAmounts.of(form(List.of(income("-100.00", "73.50", Map.of(), tax("A", "25.00"), tax("B", "1.50"))), List.of(), null));
		assertContains(amounts, "100.00", "73.50", "25.00", "1.50");
		// All taxes, and what is left after the first one.
		assertContains(amounts, "26.50", "75.00");
		assertMissing(amounts, "2.00", "98.00", "75.01");
	}

	public void testSeveral() {
		FormAmounts amounts = FormAmounts.of(form(List.of(income("-100.00", "75.00", Map.of(), tax("A", "25.00")), income("-10.00", "8.00", Map.of(), tax("A", "2.00"))), List.of(), null));
		assertContains(amounts, "110.00", "83.00", "27.00");
		assertMissing(amounts, "85.00");
	}

	public void testOtherCurrency() {
		FormAmounts amounts = FormAmounts
			.of(form(List.of(income("-100.00", "75.00", Map.of("originalAmount", number("125.00"), "exchangeRate", number("1.25")), tax("A", "25.00"))), List.of(), null));
		// The tax and the net amount in the other currency.
		assertContains(amounts, "125.00", "31.25", "93.75", "93.74");
		assertMissing(amounts, "93.70", "41.00");
	}

	public void testPositions() {
		FormAmounts amounts = FormAmounts.of(form(List.of(), List.of(new ProposedSnapshotPosition(null, null, "A", number("10"), number("12.00"), number("120.00"), number("100.00")),
			new ProposedSnapshotPosition(null, null, "B", number("1"), number("30.00"), number("30.00"), number("35.00"))), "150.00"));
		assertContains(amounts, "150.00", "135.00", "15.00", "20.00", "5.00", "12.00");
		assertMissing(amounts, "149.00");
	}

}
