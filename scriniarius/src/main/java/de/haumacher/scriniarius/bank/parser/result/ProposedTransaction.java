/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * A transaction a parser script proposes.
 *
 * <p>
 * What a document says about a movement on one account (value date, counterparty, row key, ...)
 * belongs to the {@link ProposedPosting} of that account, not to the transaction.
 * </p>
 *
 * @param executedAt
 *        The day of the transaction.
 * @param kind
 *        The kind of transaction, one of {@link #KINDS}; <code>null</code> if unknown.
 * @param description
 *        A title, <code>null</code> for none. It is stored when the transaction is created and
 *        never written again.
 * @param postings
 *        The postings, at least one.
 * @param incomplete
 *        Whether the script proposes only a part of the transaction on purpose, e.g. a statement
 *        line with its fee, whose other side the statement does not know. Such a transaction is
 *        booked although its values do not sum up to zero. See {@link #incompleteByDesign()}.
 */
public record ProposedTransaction(LocalDate executedAt, String kind, String description,
		List<ProposedPosting> postings, boolean incomplete) {

	/** The kinds of transactions a script may state. */
	public static final Set<String> KINDS = Set.of("Buy", "Sell", "Distribution", "Dividend", "Reinvestment", "Split",
		"Credit", "DirectDebit", "Transfer", "StandingOrder", "Salary", "Cash", "Fee", "Interest", "Tax");

	/**
	 * Creates a {@link ProposedTransaction} that is not marked as incomplete.
	 */
	public ProposedTransaction(LocalDate executedAt, String kind, String description,
			List<ProposedPosting> postings) {
		this(executedAt, kind, description, postings, false);
	}

	/**
	 * Whether the transaction is one-sided on purpose and is booked without being balanced: the
	 * script marked it as {@link #incomplete()}, or it has a single posting (a line of a statement;
	 * the rule of the scripts written before the mark existed).
	 */
	public boolean incompleteByDesign() {
		return incomplete || postings.size() == 1;
	}

	/**
	 * The sum of the {@link ProposedPosting#value() values} of the postings. A transaction that can
	 * be booked has the sum zero.
	 */
	public BigDecimal valueSum() {
		BigDecimal sum = BigDecimal.ZERO;
		for (ProposedPosting posting : postings) {
			sum = sum.add(posting.value());
		}
		return sum;
	}

	/**
	 * Whether the {@link #valueSum()} is exactly zero.
	 */
	public boolean balanced() {
		return valueSum().signum() == 0;
	}
}
