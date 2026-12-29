/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * What a dossier with all below it has cost and brought in each year. Pure arithmetic without access to the archive.
 *
 * <p>
 * Each amount belongs to one dossier, and that to one row: the entry directly below the evaluated dossier it is in. What is in the evaluated dossier
 * itself makes a row of its own. The sums are those of the rows. Accounts with a balance that runs on over the years are not in here: what is booked
 * there is neither spent nor earned.
 * </p>
 *
 * <p>
 * A payment counts once, whatever leads to it:
 * </p>
 * <ul>
 * <li>What is booked on an account counts in the dossier of that account, by the posting. So each part of a split payment counts where it is booked, and
 * a part booked elsewhere does not count. A transfer between two accounts counts on both, in one with the opposite sign: together it is nothing.</li>
 * <li>A payment that is only linked, itself or by its invoice, counts with its whole amount in the dossier of the link, unless something else already
 * tells what it is here: one of its postings counts, or it is assigned to an account with a balance, as money that is lent or repaid. That it came
 * <em>from</em> an account with a balance tells nothing. So a payment linked in one row and booked in another counts in the one it is booked in, and one paid from the cash
 * of the same evaluation counts as taken from there and not again where it is linked.</li>
 * <li>If several dossiers link it, one of them has it: a link of the payment itself goes before that of its invoice, a lower dossier before one further up,
 * and of several the first one in the given order.</li>
 * <li>A refund is an amount with the opposite sign and reduces what the dossier has cost in its year.</li>
 * </ul>
 *
 * <p>
 * Whether a dossier costs or brings something is decided for all its years together: one that has brought more is an income in each of them. So a year with nothing
 * but a refund does not make an income of the electricity. A row with dossiers of both sorts is in both parts, with what belongs there.
 * </p>
 *
 * @param <D>
 *        The dossiers.
 * @param <P>
 *        The payments.
 * @param <L>
 *        What tells about an amount no payment stands behind.
 */
final class DossierYears<D, P, L> {

	/** What an amount is. */
	enum Part {
		EXPENSES, INCOME;

		/** The amount as it is read in this part: both what was spent and what came in are positive there. */
		long shown(long cents) {
			return this == INCOME ? -cents : cents;
		}
	}

	/**
	 * An amount that counts.
	 *
	 * @param payment
	 *        The payment, <code>null</code> if the amount is calculated: <code>line</code> tells about it then.
	 * @param cents
	 *        What was spent, negative for what came in.
	 */
	record Entry<D, P, L>(D dossier, String currency, P payment, L line, LocalDate day, long cents) {

		static <D, P, L> Entry<D, P, L> booked(D dossier, String currency, P payment, LocalDate day, long cents) {
			return new Entry<>(dossier, currency, payment, null, day, cents);
		}

		static <D, P, L> Entry<D, P, L> calculated(D dossier, String currency, L line, LocalDate day, long cents) {
			return new Entry<>(dossier, currency, null, line, day, cents);
		}

		boolean isCalculated() {
			return payment == null;
		}

	}

	/**
	 * A dossier a payment belongs to without an amount.
	 *
	 * @param isDirect
	 *        Whether the payment itself is in the dossier, and not only its invoice.
	 * @param depth
	 *        How far below the evaluated dossier it is.
	 * @param cents
	 *        The whole amount of the payment.
	 */
	record Link<D, P>(D dossier, String currency, P payment, boolean isDirect, int depth, LocalDate day, long cents) {

		private boolean isBefore(Link<D, P> other) {
			return other == null || (isDirect == other.isDirect ? depth > other.depth : isDirect);
		}

	}

	/** The dossiers that are decided together: their sort does not depend on where they are looked at. */
	private record Unit<D>(D dossier, String currency) {
		// Pure value.
	}

	private final Map<Unit<D>, List<Entry<D, P, L>>> _entries = new LinkedHashMap<>();

	private final Map<Unit<D>, Part> _parts = new HashMap<>();

	private final Function<D, D> _row;

	/**
	 * Decides what counts.
	 *
	 * @param booked
	 *        What is booked on the accounts below that show what was spent, and what is calculated for them.
	 * @param links
	 *        The payments linked with the dossiers, also those that are booked.
	 * @param settled
	 *        The payments that are assigned to an account with a balance below.
	 * @param row
	 *        The row a dossier belongs to.
	 */
	DossierYears(Collection<Entry<D, P, L>> booked, Collection<Link<D, P>> links, Set<P> settled, Function<D, D> row) {
		_row = row;
		Set<P> counted = new HashSet<>(settled);
		for (Entry<D, P, L> entry : booked) {
			add(entry);
			counted.add(entry.payment());
		}
		Map<P, Link<D, P>> chosen = new LinkedHashMap<>();
		for (Link<D, P> link : links) {
			if (!counted.contains(link.payment()) && link.isBefore(chosen.get(link.payment()))) {
				chosen.put(link.payment(), link);
			}
		}
		chosen.values().forEach(link -> add(Entry.booked(link.dossier(), link.currency(), link.payment(), link.day(), link.cents())));
		_entries.forEach((unit, entries) -> _parts.put(unit, sum(entries.stream()) < 0 ? Part.INCOME : Part.EXPENSES));
	}

	private void add(Entry<D, P, L> entry) {
		_entries.computeIfAbsent(new Unit<>(entry.dossier(), entry.currency()), x -> new ArrayList<>()).add(entry);
	}

	private static <D, P, L> long sum(Stream<Entry<D, P, L>> entries) {
		return entries.mapToLong(Entry::cents).sum();
	}

	/** All that counts, in no order. */
	Stream<Entry<D, P, L>> entries() {
		return _entries.values().stream().flatMap(List::stream);
	}

	/**
	 * What makes a number: that of a row, or with <code>null</code> of all rows, in one part, or with <code>null</code> in both, and in one year, or with
	 * <code>null</code> in all.
	 */
	List<Entry<D, P, L>> entries(Part part, String currency, D row, Integer year) {
		return _entries.entrySet().stream()
			.filter(unit -> unit.getKey().currency().equals(currency) && (part == null || _parts.get(unit.getKey()) == part)
				&& (row == null || row.equals(_row.apply(unit.getKey().dossier()))))
			.flatMap(unit -> unit.getValue().stream()).filter(entry -> year == null || entry.day().getYear() == year.intValue()).toList();
	}

	/** The rows of a part, in no order. */
	Set<D> rows(Part part, String currency) {
		Set<D> result = new HashSet<>();
		_parts.forEach((unit, own) -> {
			if (own == part && unit.currency().equals(currency)) {
				result.add(_row.apply(unit.dossier()));
			}
		});
		return result;
	}

	/** The number of a row, or with <code>null</code> of all rows, as it is read in its part. <code>null</code> if there is nothing. */
	Long amount(Part part, String currency, D row, int year) {
		List<Entry<D, P, L>> entries = entries(part, currency, row, Integer.valueOf(year));
		return entries.isEmpty() ? null : Long.valueOf(part.shown(sum(entries.stream())));
	}

	/** The part of {@link #amount} that is calculated. */
	long calculated(Part part, String currency, D row, int year) {
		return part.shown(sum(entries(part, currency, row, Integer.valueOf(year)).stream().filter(Entry::isCalculated)));
	}

}
