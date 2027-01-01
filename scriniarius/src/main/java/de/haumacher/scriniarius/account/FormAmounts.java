/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import de.haumacher.scriniarius.account.BankForm.Charge;
import de.haumacher.scriniarius.account.BankForm.ChargeKind;
import de.haumacher.scriniarius.account.BankForm.Settlement;
import de.haumacher.scriniarius.account.BankForm.Units;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;

/**
 * The numbers of a form on securities, with those that follow from them and that a document may print as well: sums, what is left after each charge, gains, and the amounts in the
 * other currency. Signs do not matter.
 */
final class FormAmounts {

	private static final BigDecimal CENT = new BigDecimal("0.01");

	private final Set<BigDecimal> _exact = new HashSet<>();

	/** What was calculated with a rate or a price, and may be rounded otherwise. */
	private final List<BigDecimal> _rounded = new ArrayList<>();

	private FormAmounts() {
		// See of().
	}

	static FormAmounts of(BankForm form) {
		FormAmounts result = new FormAmounts();
		form.settlements().forEach(result::add);
		result.addSums(form.settlements());
		result.addPositions(form);
		result.convert(form.settlements().stream().flatMap(settlement -> units(settlement)).map(units -> units.stated().get("exchangeRate")).filter(BigDecimal.class::isInstance)
			.map(BigDecimal.class::cast).filter(rate -> rate.signum() != 0).distinct().toList());
		return result;
	}

	/** Whether the form has the amount, or it follows from what the form has. */
	boolean contains(BigDecimal amount) {
		return _exact.contains(key(amount)) || _rounded.stream().anyMatch(other -> other.subtract(amount.abs()).abs().compareTo(CENT) <= 0);
	}

	private static Stream<Units> units(Settlement settlement) {
		return Stream.concat(Stream.of(settlement.units()), settlement.executions().stream());
	}

	private void add(Settlement settlement) {
		units(settlement).forEach(units -> {
			add(units.quantity());
			add(units.price());
			add(units.gross());
			units.stated().values().stream().filter(BigDecimal.class::isInstance).forEach(number -> add((BigDecimal) number));
			if (units.quantity() != null && units.price() != null) {
				_rounded.add(units.quantity().multiply(units.price()).abs());
			}
		});
		BigDecimal gross = sum(units(settlement).map(Units::gross));
		add(gross);
		add(settlement.net());
		List<BigDecimal> charged = new ArrayList<>();
		for (ChargeKind kind : ChargeKind.values()) {
			charged.add(sum(settlement.charges().stream().filter(charge -> charge.kind() == kind).map(Charge::amount)));
		}
		BigDecimal sum = BigDecimal.ZERO;
		for (Charge charge : settlement.charges()) {
			add(charge.amount());
			sum = sum.add(Objects.requireNonNullElse(charge.amount(), BigDecimal.ZERO));
			charged.add(sum);
		}
		for (BigDecimal part : charged) {
			add(part);
			for (BigDecimal whole : Stream.of(gross, settlement.net()).filter(Objects::nonNull).toList()) {
				// What is left after it, or was there before it.
				add(whole.abs().subtract(part));
				add(whole.abs().add(part));
			}
		}
	}

	/** What several settlements give together. */
	private void addSums(List<Settlement> settlements) {
		add(sum(settlements.stream().flatMap(FormAmounts::units).map(Units::gross)));
		add(sum(settlements.stream().map(Settlement::net)));
		add(sum(settlements.stream().map(settlement -> settlement.net() == null ? null : settlement.net().abs())));
		for (ChargeKind kind : ChargeKind.values()) {
			add(sum(settlements.stream().flatMap(settlement -> settlement.charges().stream()).filter(charge -> charge.kind() == kind).map(Charge::amount)));
		}
		add(sum(settlements.stream().flatMap(settlement -> settlement.charges().stream()).map(Charge::amount)));
	}

	private void addPositions(BankForm form) {
		for (ProposedSnapshotPosition position : form.positions()) {
			Stream.of(position.quantity(), position.price(), position.value(), position.costValue()).forEach(this::add);
			if (position.value() != null && position.costValue() != null) {
				add(position.value().subtract(position.costValue()));
			}
		}
		BigDecimal value = sum(form.positions().stream().map(ProposedSnapshotPosition::value));
		BigDecimal cost = sum(form.positions().stream().map(ProposedSnapshotPosition::costValue));
		add(form.totalValue());
		add(value);
		add(cost);
		add(value.subtract(cost));
	}

	/** Adds all amounts in the other currencies. Nobody knows which way a rate is stated. */
	private void convert(List<BigDecimal> rates) {
		List<BigDecimal> amounts = Stream.concat(_exact.stream(), List.copyOf(_rounded).stream()).toList();
		for (BigDecimal rate : rates) {
			for (BigDecimal amount : amounts) {
				_rounded.add(amount.multiply(rate).abs());
				_rounded.add(amount.divide(rate, 6, RoundingMode.HALF_UP).abs());
			}
		}
	}

	private static BigDecimal sum(Stream<BigDecimal> amounts) {
		return amounts.filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private void add(BigDecimal number) {
		if (number != null && number.signum() != 0) {
			_exact.add(key(number));
		}
	}

	private static BigDecimal key(BigDecimal number) {
		return number.abs().stripTrailingZeros();
	}

}
