/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import de.haumacher.scriniarius.account.InvoiceBalance.Part;
import de.haumacher.scriniarius.filing.MarkFunctions;

/**
 * Decides which payment is for which invoice.
 *
 * <p>
 * An invoice is recognized by its number in what the bank states about the payment, or by its correspondent as the payee. A
 * short number may stand there by chance and counts only together with the payee. The amount alone says nothing.
 * </p>
 *
 * <table>
 * <caption>The decision about a payment, the first line that holds</caption>
 * <tr><td>number and amount fit</td><td>the invoice; of several, those whose correspondent fits, too</td></tr>
 * <tr><td>number fits, amount differs</td><td>a person decides; one of the payee whose amount fits is offered as well</td></tr>
 * <tr><td>payee and amount fit</td><td>the invoice; of several, a person decides</td></tr>
 * <tr><td>payee fits, amount differs, one unpaid invoice</td><td>a person decides</td></tr>
 * <tr><td>otherwise</td><td>no invoice</td></tr>
 * </table>
 *
 * <p>
 * If two payments fit one invoice and no other, a person decides, too.
 * </p>
 *
 * <p>
 * Money that came in never pays an invoice, but may be what a credit promises, and money that was spent never is. Whether a
 * credit was paid out with another amount is asked only if its number is named: whoever sends credits may send other money, too.
 * </p>
 *
 * @param <P>
 *        What stands for a payment.
 * @param <I>
 *        What stands for an invoice.
 */
final class InvoiceMatching<P, I> {

	/** Somebody pays an order before the invoice is written, or its date is that of the next day. */
	static final int EARLY_DAYS = 7;

	/** Until when a payee is enough: a due date of a month, three reminders, and some weeks. Later, it is rather another matter. */
	static final int LATE_DAYS = 90;

	/** Until when a number is enough: it is not used twice within a year. */
	static final int LATE_DAYS_NUMBER = 365;

	/** How far a direct debit is from the due date: a bank carries it out on the first day it works, or a retry a week later. */
	static final int DEBIT_EARLY = 3;

	static final int DEBIT_LATE = 10;

	/** From this length on, letters and digits together, a number does not occur by chance. */
	static final int MIN_NUMBER = 6;

	/** A shorter number says nothing, also together with the payee: "12" may be a branch or a week. */
	static final int MIN_NUMBER_OF_PAYEE = 3;

	/** Of how many groups of letters and digits a number may be made. */
	private static final int MAX_GROUPS = 8;

	private static final Pattern GROUP = Pattern.compile("[^\\p{L}\\p{N}]+");

	private static final Pattern LEADING_ZEROS = Pattern.compile("(?<![\\p{N}.,])0+(?=\\p{N})");

	/**
	 * A payment that is looked at.
	 *
	 * @param cents
	 *        What was spent, negative for money that came in.
	 * @param text
	 *        Everything a number may stand in, in lines.
	 * @param rejected
	 *        The invoices a person has said it does not pay.
	 * @param words
	 *        Those of the payee.
	 * @param keys
	 *        What may be a number in the text: groups that follow each other, joined.
	 */
	record Payment<P, I>(P object, LocalDate day, long cents, String payee, String text, Set<I> rejected, List<String> words, Set<String> keys) {

		Payment(P object, LocalDate day, long cents, String payee, String text, Set<I> rejected) {
			this(object, day, cents, payee, text, rejected, PayeeNames.words(payee), InvoiceMatching.keys(text));
		}

	}

	/**
	 * An invoice that is looked at.
	 *
	 * @param due
	 *        May be <code>null</code>.
	 * @param numbers
	 *        How the invoice is called. Usually one.
	 * @param names
	 *        The names of its correspondent.
	 * @param isDebited
	 *        Whether it says that the amount is debited: then the day of that is known.
	 * @param isExpected
	 *        Whether it says that somebody still has to pay it. A till receipt does not: another payment to the same shop is
	 *        no reason to ask.
	 * @param isCredit
	 *        Whether its amount is money that is to come in.
	 * @param balance
	 *        What was paid for it, of a credit what came in. Asked for only if something else fits.
	 */
	record Invoice<I>(I object, LocalDate day, LocalDate due, List<String> numbers, List<PayeeNames.Name> names, boolean isDebited,
		boolean isExpected, boolean isCredit, Supplier<InvoiceBalance> balance) {
		// Pure value.
	}

	enum Kind {

		/** No invoice fits. */
		NONE,

		/** It pays this invoice. */
		MATCH,

		/** It may pay one of several invoices. */
		SEVERAL,

		/** Another payment fits the same invoice. */
		SHARED,

		/** It is for this invoice, but the amount is another one. */
		DIFFERS;

	}

	/**
	 * An invoice a payment may be for.
	 *
	 * @param number
	 *        The number that was found, <code>null</code> for none.
	 * @param isPayee
	 *        Whether the correspondent is the payee.
	 * @param fits
	 *        Whether the invoice is paid with it exactly.
	 */
	record Candidate<I>(I invoice, String number, boolean isPayee, boolean fits) {
		// Pure value.
	}

	record Decision<I>(Kind kind, List<Candidate<I>> candidates) {
		// Pure value.
	}

	private static final class Slot<I> {

		final Invoice<I> _invoice;

		private InvoiceBalance _balance;

		Slot(Invoice<I> invoice) {
			_invoice = invoice;
		}

		InvoiceBalance balance() {
			if (_balance == null) {
				_balance = _invoice.balance().get();
			}
			return _balance;
		}

		void pay(Payment<?, I> payment) {
			_balance = balance().with(new Part(payment.day(), Math.abs(payment.cents())));
		}

	}

	private final List<Slot<I>> _slots;

	private final Map<String, List<Slot<I>>> _byNumber = new HashMap<>();

	/** The invoices of a correspondent have the same names. */
	private final Map<List<PayeeNames.Name>, List<Slot<I>>> _byNames = new LinkedHashMap<>();

	InvoiceMatching(Collection<Invoice<I>> invoices) {
		_slots = invoices.stream().map(Slot::new).toList();
		for (Slot<I> slot : _slots) {
			for (String number : slot._invoice.numbers()) {
				for (String key : new LinkedHashSet<>(List.of(joined(number), joined(withoutZeros(number))))) {
					if (isNumber(key)) {
						_byNumber.computeIfAbsent(key, x -> new ArrayList<>()).add(slot);
					}
				}
			}
			if (!slot._invoice.names().isEmpty()) {
				_byNames.computeIfAbsent(slot._invoice.names(), x -> new ArrayList<>()).add(slot);
			}
		}
	}

	private static boolean isNumber(String key) {
		return key.length() >= MIN_NUMBER_OF_PAYEE && key.chars().anyMatch(Character::isDigit);
	}

	private static String joined(String text) {
		return GROUP.matcher(text).replaceAll("").toLowerCase();
	}

	/** Some write "000117", others "117". */
	private static String withoutZeros(String text) {
		return LEADING_ZEROS.matcher(text).replaceAll("");
	}

	/** Decides about all payments together: each invoice is paid once, and what one payment pays is no longer open for the next. */
	Map<P, Decision<I>> decide(Collection<Payment<P, I>> payments) {
		List<Payment<P, I>> open = payments.stream().sorted(Comparator.comparing(Payment::day)).toList();
		Map<P, Decision<I>> result = new LinkedHashMap<>();
		open.forEach(payment -> result.put(payment.object(), decide(payment)));
		Set<P> settled = new HashSet<>();
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Payment<P, I> payment : open) {
				Decision<I> decision = result.get(payment.object());
				if (settled.contains(payment.object()) || decision.kind() != Kind.MATCH) {
					continue;
				}
				Candidate<I> candidate = decision.candidates().get(0);
				boolean isShared = open.stream().anyMatch(other -> other != payment && !settled.contains(other.object())
					&& isRival(result.get(other.object()), candidate));
				if (isShared) {
					continue;
				}
				settled.add(payment.object());
				_slots.stream().filter(slot -> slot._invoice.object().equals(candidate.invoice())).forEach(slot -> slot.pay(payment));
				for (Payment<P, I> other : open) {
					if (!settled.contains(other.object())
						&& result.get(other.object()).candidates().stream().anyMatch(further -> further.invoice().equals(candidate.invoice()))) {
						result.put(other.object(), decide(other));
						changed = true;
					}
				}
			}
		}
		for (Payment<P, I> payment : open) {
			Decision<I> decision = result.get(payment.object());
			if (decision.kind() == Kind.MATCH && !settled.contains(payment.object())) {
				result.put(payment.object(), new Decision<>(Kind.SHARED, decision.candidates()));
			}
		}
		return result;
	}

	/** Whether another payment fits this invoice and no other, and at least as well. */
	private static <I> boolean isRival(Decision<I> other, Candidate<I> candidate) {
		if (other.kind() != Kind.MATCH) {
			return false;
		}
		Candidate<I> rival = other.candidates().get(0);
		return rival.invoice().equals(candidate.invoice()) && (rival.number() != null || candidate.number() == null);
	}

	private Decision<I> decide(Payment<P, I> payment) {
		if (payment.cents() == 0) {
			return none();
		}
		List<Candidate<I>> candidates = candidates(payment);
		List<Candidate<I>> byNumber = candidates.stream().filter(candidate -> candidate.number() != null).toList();
		List<Candidate<I>> byPayee = candidates.stream().filter(candidate -> candidate.number() == null).toList();
		List<Candidate<I>> exact = fitting(byNumber);
		if (exact.size() > 1 && exact.stream().anyMatch(Candidate::isPayee)) {
			exact = exact.stream().filter(Candidate::isPayee).toList();
		}
		if (!exact.isEmpty()) {
			return one(Kind.MATCH, exact);
		}
		List<Candidate<I>> ofPayee = fitting(byPayee);
		if (!byNumber.isEmpty()) {
			List<Candidate<I>> all = new ArrayList<>(byNumber);
			all.addAll(ofPayee);
			return one(Kind.DIFFERS, all);
		}
		if (!ofPayee.isEmpty()) {
			return one(Kind.MATCH, ofPayee);
		}
		return byPayee.size() == 1 ? one(Kind.DIFFERS, byPayee) : none();
	}

	private static <I> Decision<I> none() {
		return new Decision<>(Kind.NONE, List.of());
	}

	private static <I> Decision<I> one(Kind kind, List<Candidate<I>> candidates) {
		return new Decision<>(candidates.size() == 1 ? kind : Kind.SEVERAL, candidates);
	}

	private static <I> List<Candidate<I>> fitting(List<Candidate<I>> candidates) {
		return candidates.stream().filter(Candidate::fits).toList();
	}

	/** The invoices whose number the payment names, or whose correspondent is its payee, whatever was paid for them. */
	Set<I> recognized(Payment<P, I> payment) {
		return payment.cents() == 0 ? Set.of()
			: recognize(payment).stream().map(recognized -> recognized.slot()._invoice.object()).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	private record Recognized<I>(Slot<I> slot, String number, boolean isPayee) {
		// Pure value.
	}

	private List<Recognized<I>> recognize(Payment<P, I> payment) {
		Map<Slot<I>, String> numbers = numbers(payment);
		Set<Slot<I>> ofPayee = new LinkedHashSet<>();
		boolean isCut = PayeeNames.mayBeCut(payment.payee());
		_byNames.forEach((names, slots) -> {
			if (names.stream().anyMatch(name -> PayeeNames.occurs(name, payment.words(), isCut))) {
				ofPayee.addAll(slots);
			}
		});
		Set<Slot<I>> found = new LinkedHashSet<>(ofPayee);
		found.addAll(numbers.keySet());

		List<Recognized<I>> result = new ArrayList<>();
		for (Slot<I> slot : found) {
			Invoice<I> invoice = slot._invoice;
			if (invoice.isCredit() != payment.cents() < 0 || payment.rejected().contains(invoice.object())) {
				continue;
			}
			boolean isPayee = ofPayee.contains(slot);
			String number = numbers.get(slot);
			if (number != null && (joined(withoutZeros(number)).length() < MIN_NUMBER && !isPayee || !isInTime(payment, invoice, LATE_DAYS_NUMBER))) {
				number = null;
			}
			if (number != null || isPayee && isInTimeOfPayee(payment, invoice)) {
				result.add(new Recognized<>(slot, number, isPayee));
			}
		}
		return result;
	}

	/** The invoices the payment may be for, those that are paid already only if it names their number. */
	private List<Candidate<I>> candidates(Payment<P, I> payment) {
		List<Candidate<I>> result = new ArrayList<>();
		for (Recognized<I> recognized : recognize(payment)) {
			Slot<I> slot = recognized.slot();
			Invoice<I> invoice = slot._invoice;
			boolean fits = slot.balance().isSettledBy(Math.abs(payment.cents()), payment.day());
			if (recognized.number() != null || fits || invoice.isExpected() && !slot.balance().isPaid() && !payment.day().isBefore(invoice.day())) {
				result.add(new Candidate<>(invoice.object(), recognized.number(), recognized.isPayee(), fits));
			}
		}
		return result;
	}

	private static <I> boolean isInTimeOfPayee(Payment<?, I> payment, Invoice<I> invoice) {
		if (invoice.isDebited() && invoice.due() != null) {
			return !payment.day().isBefore(invoice.due().minusDays(DEBIT_EARLY)) && !payment.day().isAfter(invoice.due().plusDays(DEBIT_LATE));
		}
		return isInTime(payment, invoice, LATE_DAYS);
	}

	private static <I> boolean isInTime(Payment<?, I> payment, Invoice<I> invoice, int late) {
		LocalDate last = invoice.due() == null || invoice.due().isBefore(invoice.day()) ? invoice.day() : invoice.due();
		return !payment.day().isBefore(invoice.day().minusDays(EARLY_DAYS)) && !payment.day().isAfter(last.plusDays(late));
	}

	private static Set<String> keys(String text) {
		if (text == null) {
			return Set.of();
		}
		Set<String> result = new LinkedHashSet<>();
		String shortened = withoutZeros(text);
		for (String written : text.equals(shortened) ? List.of(text) : List.of(text, shortened)) {
			for (String line : written.split("\n")) {
				String[] groups = GROUP.split(line.toLowerCase());
				for (int start = 0; start < groups.length; start++) {
					StringBuilder key = new StringBuilder();
					for (int end = start; end < Math.min(groups.length, start + MAX_GROUPS); end++) {
						key.append(groups[end]);
						if (isNumber(key.toString())) {
							result.add(key.toString());
						}
					}
				}
			}
		}
		return result;
	}

	/** The invoices whose number stands in the text, each with that number. */
	private Map<Slot<I>, String> numbers(Payment<P, I> payment) {
		Map<Slot<I>, String> result = new LinkedHashMap<>();
		for (String key : payment.keys()) {
			for (Slot<I> slot : _byNumber.getOrDefault(key, List.of())) {
				// The groups may be those of an amount.
				String shortened = withoutZeros(payment.text());
				slot._invoice.numbers().stream().filter(number -> MarkFunctions.hasNumber(payment.text(), number)
					|| MarkFunctions.hasNumber(shortened, withoutZeros(number))).findFirst().ifPresent(number -> result.putIfAbsent(slot, number));
			}
		}
		return result;
	}

}
