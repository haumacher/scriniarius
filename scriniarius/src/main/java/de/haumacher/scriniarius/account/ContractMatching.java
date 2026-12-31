/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import de.haumacher.scriniarius.account.PaymentPlan.Due;

/**
 * Says how a payment is split over the contracts it is for. It knows nothing of the model.
 *
 * <p>
 * Which contracts these are, the marks have said before ({@link PaymentMarks}): the amount never decides that. Those of them that
 * are due around the day of the payment share it if it is exactly what they expect together. Otherwise, a person splits it,
 * starting with what each of them expects. An insurer that names the numbers of all contracts on each debit names the annual one,
 * too: it counts only in the month it is due.
 * </p>
 */
final class ContractMatching {

	/** Half a month: of the days of a monthly contract, one is always that close. */
	static final int CLOSE_DAYS = 15;

	/**
	 * A contract the payment is for.
	 *
	 * @param due
	 *        The day it expects this payment on, <code>null</code> if it expects none.
	 */
	record Contract<C>(C object, Due due) {
		// Pure value.
	}

	/**
	 * What was decided.
	 *
	 * @param fits
	 *        Whether the payment is exactly what the contracts expect.
	 * @param contracts
	 *        Those that are due. If there is none, the plans say nothing about the payment.
	 */
	record Decision<C>(boolean fits, List<Contract<C>> contracts) {

		/** Whether a person has to split the payment. */
		boolean isQuestion() {
			return !fits && !contracts.isEmpty();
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
	 *        The contracts it is for.
	 */
	static <C> Decision<C> decide(LocalDate day, long cents, List<Contract<C>> contracts) {
		List<Contract<C>> due = cents <= 0 ? List.of() : contracts.stream().filter(contract -> isClose(contract, day)).toList();
		return new Decision<>(!due.isEmpty() && sum(due) == cents, due);
	}

	private static boolean isClose(Contract<?> contract, LocalDate day) {
		return contract.due() != null && Math.abs(ChronoUnit.DAYS.between(contract.due().day(), day)) <= CLOSE_DAYS;
	}

	private static <C> long sum(List<Contract<C>> contracts) {
		return contracts.stream().mapToLong(contract -> contract.due().cents()).sum();
	}

}
