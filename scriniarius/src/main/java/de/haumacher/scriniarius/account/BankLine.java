/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * A line of an account a document of a bank states.
 *
 * @param posting
 *        What the document says about it.
 * @param executedAt
 *        The day of the movement.
 * @param fee
 *        What was kept back as a fee, <code>null</code> for nothing. The amount is without it.
 */
record BankLine(ProposedPosting posting, LocalDate executedAt, BigDecimal fee) {

	/** The lines of the document, the oldest first. */
	static List<BankLine> of(ParseResult document) {
		List<BankLine> result = new ArrayList<>();
		for (ProposedTransaction transaction : document.transactions()) {
			BigDecimal fee = transaction.postings().stream().filter(posting -> posting.account() instanceof AccountRef.Category)
				.map(ProposedPosting::amount).reduce(BigDecimal::add).orElse(null);
			transaction.postings().stream().filter(posting -> !(posting.account() instanceof AccountRef.Category))
				.map(posting -> new BankLine(posting, transaction.executedAt(), fee)).forEach(result::add);
		}
		result.sort(Comparator.comparing(BankLine::number, Comparator.nullsLast(Comparator.naturalOrder())));
		return result;
	}

	/** What a parser would have read for this line alone. */
	ProposedTransaction transaction() {
		List<ProposedPosting> postings = new ArrayList<>(List.of(posting));
		if (fee != null) {
			postings.add(new ProposedPosting(new AccountRef.Category("fee", null), fee, fee, null));
		}
		return new ProposedTransaction(executedAt, null, null, postings, true);
	}

	/** The position in the document. */
	Integer number() {
		return posting.sourceLine();
	}

	/** What tells the line from all others in every document of this kind. */
	String key() {
		return posting.sourceLineHash() == null ? "line " + number() : posting.sourceLineHash();
	}

	/** The amount in cents. */
	long amount() {
		return Cents.round(posting.amount().doubleValue());
	}

	/** Whether both have the same numbers. */
	boolean hasSameFigures(BankLine other) {
		return amount() == other.amount() && Objects.equals(BankForm.figure(fee), BankForm.figure(other.fee))
			&& BankForm.figures(posting.bankAttributes()).equals(BankForm.figures(other.posting.bankAttributes()));
	}

	/** The day the line counts for the balance of the account. */
	LocalDate day() {
		return posting.bookingDate() != null ? posting.bookingDate() : posting.valueDate() != null ? posting.valueDate() : executedAt;
	}

}
