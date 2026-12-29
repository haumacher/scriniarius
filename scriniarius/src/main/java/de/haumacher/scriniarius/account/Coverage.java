/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.Period;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;

/**
 * The time a document of an account covers, and the balances it states for the beginning and the end of it.
 *
 * <p>
 * A balance is that of the end of its day. What a document does not state itself follows from its lines, if it states any
 * balance at all: the one of the last line, or the one it began with. An export does not know what is booked later on the
 * day it was made. That day is therefore not complete, and the balance is the one of the day before.
 * </p>
 *
 * @param from
 *        The first day, <code>null</code> if the document does not tell it.
 * @param to
 *        The last day.
 * @param stated
 *        Whether the document prints where it begins. Otherwise another one may cover some days before it.
 * @param completeTo
 *        The last day nothing is missing of.
 * @param opening
 *        The balance at the beginning, <code>null</code> if it is not known.
 * @param closing
 *        The balance at the end, <code>null</code> if it is not known.
 */
record Coverage(LocalDate from, LocalDate to, boolean stated, LocalDate completeTo, Balance opening, Balance closing) {

	/**
	 * A balance at the end of a day.
	 */
	record Balance(LocalDate day, long cents) {
		// Pure value.
	}

	static Coverage of(ParseResult document) {
		List<BankLine> lines = BankLine.of(document);
		LocalDate first = lines.stream().map(BankLine::day).min(Comparator.naturalOrder()).orElse(null);
		LocalDate last = lines.stream().map(BankLine::day).max(Comparator.naturalOrder()).orElse(null);
		Period period = document.period();
		LocalDate from = period == null ? null : period.from();
		LocalDate to = period == null ? last : period.to();

		Balance closing = balance(document.closingBalance());
		if (closing == null && last != null) {
			BigDecimal stated = lines.get(lines.size() - 1).posting().statedBalance();
			closing = stated == null ? null : new Balance(last, Cents.round(stated.doubleValue()));
		}
		Balance opening = balance(document.openingBalance());
		boolean openingStated = opening != null;
		LocalDate begin = from != null ? from : first;
		if (opening == null && closing != null && begin != null) {
			opening = new Balance(begin.minusDays(1), closing.cents() - sum(lines));
		}

		LocalDate completeTo = to;
		if (document.kind() == DocumentKind.ACCOUNT_EXPORT && to != null) {
			LocalDate made = document.fields().get("exportedAt") instanceof LocalDateTime time ? time.toLocalDate() : last;
			if (made != null && !to.isBefore(made)) {
				completeTo = made.minusDays(1);
			}
			if (closing != null) {
				LocalDate end = completeTo;
				// Nothing else was booked until the end, or the export would have it.
				closing = new Balance(end, closing.cents() - sum(lines.stream().filter(line -> line.day().isAfter(end)).toList()));
			}
		}
		if (opening != null && closing != null && !closing.day().isAfter(opening.day())) {
			closing = null;
		}
		boolean stated = from != null && (period.stated() || openingStated);
		return new Coverage(from, to, stated, completeTo, opening, closing);
	}

	private static Balance balance(ProposedSnapshot snapshot) {
		return snapshot == null || snapshot.totalValue() == null ? null
			: new Balance(snapshot.snapshotDate(), Cents.round(snapshot.totalValue().doubleValue()));
	}

	private static long sum(List<BankLine> lines) {
		return lines.stream().mapToLong(BankLine::amount).sum();
	}

}
