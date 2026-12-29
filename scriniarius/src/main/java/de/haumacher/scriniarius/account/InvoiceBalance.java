/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * What an invoice asks for and what was paid for it, in cents. Whether it is paid follows from that and is not stored.
 *
 * @param parts
 *        The payments for it. One that came back is negative.
 * @param discount
 *        What it grants for paying early, <code>null</code> for nothing.
 * @param waived
 *        What a person has said need not be paid besides the payments. It counts only if there is a payment.
 * @param marked
 *        Whether a person has said that it is paid, whatever the payments are.
 */
record InvoiceBalance(long amount, List<Part> parts, Discount discount, long waived, boolean marked) {

	/** What one payment has paid of the invoice, and when. */
	record Part(LocalDate day, long cents) {
		// Pure value.
	}

	/**
	 * A discount for paying until a day.
	 *
	 * @param percent
	 *        As the invoice states it, e.g. 2.
	 */
	record Discount(double percent, LocalDate until) {

		/** <code>null</code> if the invoice does not state both, or no sensible percentage. */
		static Discount of(Number percent, LocalDate until) {
			return percent == null || until == null || !(percent.doubleValue() > 0 && percent.doubleValue() < 100) ? null
				: new Discount(percent.doubleValue(), until);
		}

		/** The least amount that is accepted: a payer may round the fraction of a cent up or down. */
		long least(long amount) {
			// The percentage has few decimals: what is below a millionth of a cent comes from the floating point number.
			return (long) Math.floor(exact(amount) + 1e-6);
		}

		long most(long amount) {
			return (long) Math.ceil(exact(amount) - 1e-6);
		}

		private double exact(long amount) {
			return amount * (100 - percent) / 100;
		}

		/**
		 * The last day a payment in time can be on a statement: who pays on the last day is in time, but a bank carries it out
		 * on the next day it works. Public holidays are not known here.
		 */
		LocalDate lastBooking() {
			return bankDay(bankDay(until).plusDays(1));
		}

		private static LocalDate bankDay(LocalDate day) {
			LocalDate result = day;
			while (result.getDayOfWeek() == DayOfWeek.SATURDAY || result.getDayOfWeek() == DayOfWeek.SUNDAY) {
				result = result.plusDays(1);
			}
			return result;
		}

		boolean fits(long amount, long paid, LocalDate day) {
			return paid >= least(amount) && paid <= most(amount) && !day.isAfter(lastBooking());
		}

	}

	/** What was paid in all. */
	long paid() {
		return parts.stream().mapToLong(Part::cents).sum();
	}

	/** The day of the last payment, <code>null</code> without any. */
	LocalDate lastDay() {
		return parts.stream().map(Part::day).max(Comparator.naturalOrder()).orElse(null);
	}

	/** What is left to pay. */
	long rest() {
		long paid = paid();
		if (marked || paid > 0 && discount != null && discount.fits(amount, paid, lastDay())) {
			return 0;
		}
		return Math.max(0, amount - Math.max(0, paid) - (paid > 0 ? waived : 0));
	}

	/** What was paid more than the invoice asks for. */
	long over() {
		return Math.max(0, paid() - amount);
	}

	boolean isPaid() {
		return rest() == 0;
	}

	/** Whether a further payment of this amount settles the invoice exactly. */
	boolean isSettledBy(long cents, LocalDate day) {
		if (cents <= 0) {
			return false;
		}
		long paid = paid();
		// One that is marked as paid still finds its payment when the statement comes.
		if (paid > 0) {
			return cents == amount - paid - waived && !isPaid();
		}
		return cents == amount || waived > 0 && cents == amount - waived || discount != null && discount.fits(amount, cents, day);
	}

	/** The amounts a payment may have that settles the invoice, whatever its day. */
	List<Long> settling() {
		long paid = paid();
		if (paid > 0) {
			return List.of(Long.valueOf(amount - paid - waived));
		}
		return Stream.of(amount, waived > 0 ? amount - waived : amount, discount == null ? amount : discount.least(amount),
			discount == null ? amount : discount.most(amount)).distinct().toList();
	}

	/** This invoice after a further payment. */
	InvoiceBalance with(Part part) {
		return new InvoiceBalance(amount, Stream.concat(parts.stream(), Stream.of(part)).toList(), discount, waived, marked);
	}

}
