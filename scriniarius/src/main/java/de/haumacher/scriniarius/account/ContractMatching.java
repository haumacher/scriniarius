/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import de.haumacher.scriniarius.account.PaymentPlan.Due;

/**
 * Decides which contracts of its partner a payment is for: one debit often pays several of them.
 *
 * <p>
 * Of each contract, the day it expects this payment on is known, if there is one ({@link ExpectedPayments#expected}). A day not
 * more than {@link #CLOSE_DAYS} days away is a day of this payment. One further away, as it occurs with contracts that are not
 * paid monthly, may be paid with it, but need not: the annual premium due in January counts for the debit of February only if
 * the amount says so.
 * </p>
 *
 * <table>
 * <caption>The decision, the first line that holds</caption>
 * <tr><td>one contract is named, and the amount is what it expects</td><td>that contract</td></tr>
 * <tr><td>several are named, and the amount is what those of them expect that are due</td><td>it is split</td></tr>
 * <tr><td>none is named, and the amount is what all that are due expect together, or what exactly one expects</td><td>it is split, or
 * goes to that one</td></tr>
 * <tr><td>the amount would fit with a contract that is not named</td><td>a person decides</td></tr>
 * <tr><td>the amount fits in several ways</td><td>a person decides</td></tr>
 * <tr><td>several are named, or none and the amount is similar to what all expect</td><td>a person decides, told the difference</td></tr>
 * <tr><td>otherwise</td><td>the plans say nothing about it</td></tr>
 * </table>
 *
 * <p>
 * A contract that is named without being due adds nothing: some write the numbers of all contracts on each debit. The last line
 * is also that of a single contract that is named while the amount differs. It is booked there by its mark, and the difference
 * is asked about ({@link ExpectedPayments.Result#differing()}).
 * </p>
 */
final class ContractMatching {

	/** Half a month: of the days of a monthly contract, one is always that close. */
	static final int CLOSE_DAYS = 15;

	/** More contracts whose day is further away are not tried out: some of the many sums would fit by chance. */
	private static final int MAX_OPTIONAL = 10;

	/**
	 * A contract of the partner.
	 *
	 * @param isNamed
	 *        Whether the payment names its number.
	 * @param due
	 *        The day it expects this payment on, <code>null</code> if it expects none.
	 */
	record Contract<C>(C object, boolean isNamed, Due due) {
		// Pure value.
	}

	enum Kind {

		/** The plans say nothing about the payment. */
		NONE,

		/** It is for these contracts, each with what it expects. */
		FITS,

		/** It would fit if a contract that it does not name was paid with it. */
		UNNAMED,

		/** It is for one of these contracts, each of which expects just this amount. */
		ONE_OF,

		/** It fits in several ways. */
		SEVERAL,

		/** It has another amount than these contracts expect together. */
		DIFFERS;

	}

	/**
	 * What was decided.
	 *
	 * @param contracts
	 *        Those it is about. All of them have a day.
	 */
	record Decision<C>(Kind kind, List<Contract<C>> contracts) {

		boolean fits() {
			return kind == Kind.FITS;
		}

		/** Whether a person has to split the payment. */
		boolean isQuestion() {
			return kind != Kind.NONE && kind != Kind.FITS;
		}

		/** What the contracts expect together. */
		long expected() {
			return sum(contracts);
		}

	}

	private ContractMatching() {
		// Static utility.
	}

	/**
	 * Decides about a payment.
	 *
	 * @param cents
	 *        What was spent, negative for money that came in.
	 * @param contracts
	 *        All contracts of the partner.
	 */
	static <C> Decision<C> decide(LocalDate day, long cents, List<Contract<C>> contracts) {
		if (cents <= 0) {
			return none();
		}
		List<Contract<C>> named = contracts.stream().filter(Contract::isNamed).toList();
		List<Contract<C>> asked = named.isEmpty() ? contracts : named;
		List<Contract<C>> close = asked.stream().filter(contract -> isClose(contract, day)).toList();
		List<Contract<C>> distant = asked.stream().filter(contract -> contract.due() != null && !isClose(contract, day)).toList();

		if (named.size() == 1) {
			return ofOne(day, cents, named.get(0), contracts);
		}

		List<List<Contract<C>>> found = new ArrayList<>();
		addSums(found, close, List.of(), cents);
		if (named.isEmpty()) {
			addSingle(found, close, cents);
		}
		if (found.isEmpty()) {
			addSums(found, close, distant, cents);
			if (named.isEmpty()) {
				addSingle(found, distant, cents);
			}
		}
		if (found.size() == 1) {
			return new Decision<>(Kind.FITS, found.get(0));
		}
		List<Contract<C>> due = close.isEmpty() ? distant : close;
		if (!found.isEmpty()) {
			return found.stream().allMatch(fitting -> fitting.size() == 1) ? new Decision<>(Kind.ONE_OF, found.stream().map(fitting -> fitting.get(0)).toList())
				: new Decision<>(Kind.SEVERAL, due);
		}
		if (due.isEmpty()) {
			return none();
		}
		if (!named.isEmpty()) {
			Decision<C> further = withUnnamed(day, cents, named, contracts);
			return further.kind() == Kind.NONE ? new Decision<>(Kind.DIFFERS, due) : further;
		}
		return due.size() > 1 && ExpectedPayments.isSimilar(cents, sum(due)) ? new Decision<>(Kind.DIFFERS, due) : none();
	}

	private static <C> Decision<C> ofOne(LocalDate day, long cents, Contract<C> named, List<Contract<C>> contracts) {
		if (named.due() == null) {
			return none();
		}
		return named.due().cents() == cents ? new Decision<>(Kind.FITS, List.of(named)) : withUnnamed(day, cents, List.of(named), contracts);
	}

	/** Whether the amount is right with contracts that are due, but not named. */
	private static <C> Decision<C> withUnnamed(LocalDate day, long cents, List<Contract<C>> named, List<Contract<C>> contracts) {
		List<Contract<C>> due = named.stream().filter(contract -> isClose(contract, day)).toList();
		List<List<Contract<C>>> found = new ArrayList<>();
		if (!due.isEmpty()) {
			addSums(found, due, contracts.stream().filter(contract -> contract.due() != null && !due.contains(contract)).toList(), cents);
		}
		return switch (found.size()) {
			case 0 -> none();
			case 1 -> new Decision<>(Kind.UNNAMED, found.get(0));
			default -> new Decision<>(Kind.SEVERAL, due);
		};
	}

	/** Adds the ways in which the required contracts, with any of the optional ones, make up the amount. */
	private static <C> void addSums(List<List<Contract<C>>> found, List<Contract<C>> required, List<Contract<C>> optional, long cents) {
		List<Contract<C>> tried = optional.size() > MAX_OPTIONAL ? List.of() : optional;
		for (int chosen = 0; chosen < 1 << tried.size(); chosen++) {
			int bits = chosen;
			List<Contract<C>> all = Stream.concat(required.stream(), tried.stream().filter(contract -> (bits >> tried.indexOf(contract) & 1) == 1)).toList();
			if (!all.isEmpty() && sum(all) == cents) {
				add(found, all);
			}
		}
	}

	private static <C> void addSingle(List<List<Contract<C>>> found, List<Contract<C>> contracts, long cents) {
		contracts.stream().filter(contract -> contract.due().cents() == cents).forEach(contract -> add(found, List.of(contract)));
	}

	private static <C> void add(List<List<Contract<C>>> found, List<Contract<C>> contracts) {
		if (!found.contains(contracts)) {
			found.add(contracts);
		}
	}

	private static boolean isClose(Contract<?> contract, LocalDate day) {
		return contract.due() != null && Math.abs(ChronoUnit.DAYS.between(contract.due().day(), day)) <= CLOSE_DAYS;
	}

	private static <C> long sum(List<Contract<C>> contracts) {
		return contracts.stream().mapToLong(contract -> contract.due().cents()).sum();
	}

	private static <C> Decision<C> none() {
		return new Decision<>(Kind.NONE, List.of());
	}

}
