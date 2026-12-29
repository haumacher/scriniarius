/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps the lines a bank states when payments are assigned: a transfer between two accounts of an area is one payment, also
 * if the bank states it on both.
 *
 * <ul>
 * <li>Each statement brings its half of a transfer as an open payment. Assigning the one half to the account of the other
 * makes them one payment ({@link #join}): it is booked on the lines the bank states, and nothing is booked twice.</li>
 * <li>A line the bank states does not go away with an assignment. Taken out of its payment, it is an open payment of its
 * own again ({@link #separate}).</li>
 * </ul>
 */
final class Transfers {

	/** How many days the two halves of a transfer may be apart: the accounts may be at different banks. */
	static final int MAX_DAYS = 5;

	private static final String NOTES = "notes";

	private static final String INVOICE = "invoice";

	private Transfers() {
		// Static utility.
	}

	/** Whether a document of a bank states the posting. */
	static boolean isStated(TLObject posting) {
		return !BankRecords.sources(posting).isEmpty();
	}

	/**
	 * Makes a posting that was taken out of its payment an open payment of its own, with what the bank states.
	 *
	 * @param former
	 *        The payment it was taken out of.
	 */
	static void separate(TLObject posting, TLObject former) {
		TLObject payment = BankRecords.create("Payment", null);
		payment.tUpdateByName(Payments.AREA, former.tValueByName(Payments.AREA));
		payment.tUpdateByName(BankRecords.FROM_DOCUMENT, Boolean.TRUE);
		// Who has taken it out does not want to have it assigned there again.
		payment.tUpdateByName(AutomaticAssignment.DECIDED, Boolean.TRUE);
		BankRecords.update(posting, Payments.ASSIGNED, Boolean.FALSE);
		payment.tUpdateByName(Payments.POSTINGS, List.of(posting));
		BankValues.takeOver(payment, posting, former.tValueByName(Payments.DATE));
		// No handler is called for what a handler creates.
		Payments.settle(payment);
	}

	/** What a source of a deleted posting was. */
	private record Source(TLObject document, String key, Object line) {
		// Pure value.
	}

	/**
	 * Keeps the line of a posting that is deleted, unless its payment, its account or the documents that state it go, too.
	 * To be called before the deletion. The result is to be done after it.
	 */
	static Modification keepLine(TLObject posting) {
		TLObject payment = posting.tContainer();
		TLObject account = Payments.account(posting);
		if (payment == null || account == null || !isStated(posting)) {
			return Modification.NONE;
		}
		boolean isOfSecurity = Portfolios.isOfSecurity(posting);
		Object amount = posting.tValueByName(Payments.AMOUNT);
		List<Object> values = new ArrayList<>();
		BankValues.ATTRIBUTES.forEach(name -> values.add(posting.tValueByName(name)));
		List<Source> sources = BankRecords.sources(posting).stream()
			.map(source -> new Source(BankRecords.document(source), BankRecords.key(source), source.tValueByName(BankRecords.LINE))).toList();
		return () -> {
			List<Source> remaining = sources.stream().filter(source -> source.document().tValid()).toList();
			if (remaining.isEmpty() || !payment.tValid() || !account.tValid()) {
				return;
			}
			if (isOfSecurity) {
				// A part of a settlement alone would say nothing.
				throw new TopLogicException(I18NConstants.ERROR_SETTLED__DOCUMENT.fill(remaining.get(0).document()));
			}
			TLObject copy = BankRecords.create("Posting", payment);
			copy.tUpdateByName(Payments.ACCOUNT, account);
			copy.tUpdateByName(Payments.AMOUNT, amount);
			for (int n = 0; n < values.size(); n++) {
				BankRecords.update(copy, BankValues.ATTRIBUTES.get(n), values.get(n));
			}
			remaining.forEach(source -> BankRecords.addSource(copy, source.document(), source.key(), (Integer) source.line()));
			separate(copy, payment);
		};
	}

	/**
	 * Marks the accounts the running transaction books the payment on as changed. A document that is booked on one of them at
	 * the same time has not seen the payment: the second of the two commits fails, see {@link BankImport}.
	 */
	static void reserve(TLObject payment) {
		Payments.postings(payment).stream().filter(Transfers::isNew).map(Payments::account).filter(account -> account != null)
			.forEach(TLObject::tTouch);
	}

	/**
	 * Joins the payment with the other half of the transfer, for each account it was assigned to in the running transaction.
	 *
	 * <p>
	 * The other half is an open payment with nothing but a line of that account a document states, of exactly the assigned
	 * amount and not more than {@link #MAX_DAYS} days away. It may also be assigned to the account of this payment, but not
	 * be found there: then somebody has assigned both halves to each other. Of several, the nearest day wins, then the
	 * texts, for all payments assigned in the transaction together ({@link HandMatching}).
	 * </p>
	 *
	 * @param mayRefuse
	 *        Whether to refuse the change if it is not clear which one is the other half. Otherwise, nothing is joined then.
	 * @param commit
	 *        The commit that calls the handler, see {@link Candidates}.
	 * @return Whether that was clear for each account.
	 */
	static boolean join(TLObject payment, boolean mayRefuse, CommitActions commit) {
		boolean isClear = true;
		for (TLObject assigned : Payments.assigned(payment)) {
			TLObject account = Payments.account(assigned);
			if (!isNew(assigned)) {
				continue;
			}
			List<TLObject> same = Candidates.of(commit, account).like(assigned);
			List<TLObject> halves = same.stream().filter(posting -> isOtherHalf(posting, payment)).toList();
			if (halves.isEmpty()) {
				continue;
			}
			List<TLObject> made = same.stream().filter(posting -> Payments.isAssigned(posting) && isNew(posting)).toList();
			int decision = HandMatching.assign(entries(made), entries(halves))[made.indexOf(assigned)];
			if (decision >= 0) {
				join(payment, assigned, halves.get(decision));
			} else if (decision == LineMatching.UNDECIDED) {
				if (!mayRefuse) {
					isClear = false;
					continue;
				}
				throw new TopLogicException(I18NConstants.ERROR_WHICH_HALF__ACCOUNT_PAYMENT_CHOICES_FROM.fill(account, payment,
					halves.stream().map(Transfers::describe).collect(Collectors.joining(", ")), origin(payment)));
			}
		}
		return isClear;
	}

	/**
	 * The postings of an account that may be a half of a transfer, found once for a commit: assigning many payments at once
	 * does not search the account for each of them.
	 */
	private static final class Candidates {

		private static final Map<CommitActions, Map<TLObject, Candidates>> BY_COMMIT = Collections.synchronizedMap(new WeakHashMap<>());

		private final TLObject _account;

		/** Whether a document of a bank is booked on the account. Without one, the bank has stated no other half. */
		private final boolean _isStated;

		/** The created ones. The database does not know them. */
		private final List<TLObject> _created;

		private final Map<Object, List<TLObject>> _stored = new HashMap<>();

		private Candidates(TLObject account) {
			_account = account;
			_isStated = !BankRecords.bookedOn(account).isEmpty();
			_created = _isStated ? Payments.ofAccount(account).stream().filter(posting -> posting.tHandle().getState() == State.NEW).toList() : List.of();
			if (_isStated) {
				search(_created.stream().map(posting -> (Double) posting.tValueByName(Payments.AMOUNT)).collect(Collectors.toSet()));
			}
		}

		static Candidates of(CommitActions commit, TLObject account) {
			return BY_COMMIT.computeIfAbsent(commit, x -> {
				commit.afterCommit(event -> BY_COMMIT.remove(commit));
				return new HashMap<>();
			}).computeIfAbsent(account, Candidates::new);
		}

		private void search(Set<Double> amounts) {
			amounts.forEach(amount -> _stored.put(amount, new ArrayList<>()));
			BankRecords.withAmounts(_account, amounts, false).forEach(posting -> _stored.get(posting.tValueByName(Payments.AMOUNT)).add(posting));
		}

		/** The posting itself and the others with its amount, in the order they were created. */
		List<TLObject> like(TLObject assigned) {
			if (!_isStated) {
				return List.of();
			}
			Double amount = (Double) assigned.tValueByName(Payments.AMOUNT);
			if (!_stored.containsKey(amount)) {
				search(Set.of(amount));
			}
			return Stream.of(_stored.get(amount), _created, List.of(assigned)).flatMap(List::stream).distinct()
				.filter(posting -> posting.tValid() && posting.tContainer() != null && Payments.account(posting) == _account
					&& amount.equals(posting.tValueByName(Payments.AMOUNT)))
				.sorted((a, b) -> a.tIdLocal().compareTo(b.tIdLocal())).toList();
		}

	}

	/** Whether the booking was made in the running transaction, and no document states it yet. */
	private static boolean isNew(TLObject posting) {
		return !isStated(posting) && (Payments.committed(posting, Payments.ACCOUNT) != Payments.account(posting)
			|| !posting.tValueByName(Payments.AMOUNT).equals(Payments.committed(posting, Payments.AMOUNT)));
	}

	private static boolean isOtherHalf(TLObject posting, TLObject payment) {
		TLObject other = posting.tContainer();
		if (!isStated(posting) || other == payment) {
			return false;
		}
		List<TLObject> rest = Payments.postings(other).stream().filter(part -> part != posting).toList();
		return rest.isEmpty() || rest.size() == 1 && !isStated(rest.get(0)) && Payments.postings(payment).stream()
			.anyMatch(part -> Payments.account(part) == Payments.account(rest.get(0)) && Cents.ofPosting(part) == Cents.ofPosting(rest.get(0)));
	}

	private static List<HandMatching.Entry> entries(Collection<TLObject> postings) {
		return postings.stream().map(posting -> {
			TLObject payment = posting.tContainer();
			String payee = (String) payment.tValueByName(BankRecords.PAYEE);
			String purpose = (String) payment.tValueByName(BankRecords.PURPOSE);
			long day = Days.of(payment.tValueByName(Payments.DATE)).toEpochDay();
			String others = Payments.postings(payment).stream().filter(other -> other != posting)
				.map(other -> Payments.account(other).tIdLocal() + "/" + Cents.ofPosting(other)).collect(Collectors.joining("/"));
			return new HandMatching.Entry(day, MAX_DAYS, payee, purpose, String.join("/", String.valueOf(day), BookingTexts.normalize(payee),
				BookingTexts.normalize(purpose), String.valueOf(payment.tValueByName(NOTES)), others));
		}).toList();
	}

	private static String describe(TLObject posting) {
		TLObject payment = posting.tContainer();
		return "\"" + MetaLabelProvider.INSTANCE.getLabel(payment) + "\" ("
			+ Days.text(Days.of(payment.tValueByName(Payments.DATE))) + ")";
	}

	private static TLObject origin(TLObject payment) {
		return Payments.account(Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting)).findFirst()
			.orElse(Payments.postings(payment).get(0)));
	}

	/** Puts the line of the other half into the place of the assigned posting. What the payment says itself wins. */
	private static void join(TLObject payment, TLObject assigned, TLObject line) {
		TLObject other = line.tContainer();
		List<TLObject> rest = Payments.postings(other).stream().filter(posting -> posting != line).toList();
		other.tUpdateByName(Payments.POSTINGS, rest);
		payment.tUpdateByName(Payments.POSTINGS, Payments.postings(payment).stream().map(posting -> posting == assigned ? line : posting).toList());
		line.tUpdateByName(Payments.ASSIGNED, Boolean.TRUE);
		assigned.tDelete();

		for (String name : List.of(BankRecords.PAYEE, BankRecords.PURPOSE, INVOICE)) {
			if (payment.tValueByName(name) == null) {
				BankRecords.update(payment, name, other.tValueByName(name));
			}
		}
		String notes = (String) payment.tValueByName(NOTES);
		String further = (String) other.tValueByName(NOTES);
		if (further != null && !further.isBlank() && !further.equals(notes)) {
			payment.tUpdateByName(NOTES, notes == null || notes.isBlank() ? further : notes + "\n" + further);
		}
		Set<TLObject> dossiers = new LinkedHashSet<>(Payments.objects(payment.tValueByName(Payments.DOSSIERS)));
		if (dossiers.addAll(Payments.objects(other.tValueByName(Payments.DOSSIERS)))) {
			payment.tUpdateByName(Payments.DOSSIERS, dossiers);
		}
		for (TLObject source : BankRecords.formerSources(other)) {
			BankRecords.append(payment, BankRecords.FORMER_SOURCES,
				BankRecords.createSource(payment, BankRecords.document(source), BankRecords.key(source)));
		}
		if (BankRecords.isFromDocument(payment) && !BankRecords.isFromDocument(other)) {
			// Somebody has entered it by hand: it stays without a document, too.
			payment.tUpdateByName(BankRecords.FROM_DOCUMENT, Boolean.FALSE);
		}
		other.tDelete();
	}

}
