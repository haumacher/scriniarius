/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;

/**
 * Assigns open payments to the account they belong to ({@link PaymentMarks}), within the commit that brings the payment or
 * changes the marks.
 *
 * <p>
 * Nothing is asked: if exactly one account fits, the payment is booked there. If several do, it stays open, and its page
 * offers them. What a person has decided about a payment stays: one that a person has assigned, split or taken off its
 * account is never assigned again ({@link #DECIDED}), also when that account is gone. One that has an invoice is left to the
 * person, too: where that is tells more than any mark.
 * </p>
 *
 * <p>
 * The cost: the marks of an area are read once for a commit. A new payment is compared with all of them, and after a change
 * of a mark every open payment of the area, never an assigned one.
 * </p>
 */
final class AutomaticAssignment {

	/** By what the application has assigned a payment. */
	static final String BECAUSE = "assignedBecause";

	/** Whether a person has decided what a payment is for, or that it is not what the application took it for. */
	static final String DECIDED = "decided";

	private static final Map<CommitActions, Map<TLObject, AutomaticAssignment>> BY_COMMIT = Collections.synchronizedMap(new WeakHashMap<>());

	private final TLObject _area;

	private final CommitActions _commit;

	private PaymentMarks _marks;

	private boolean _allCompared;

	private AutomaticAssignment(TLObject area, CommitActions commit) {
		_area = area;
		_commit = commit;
	}

	private static AutomaticAssignment in(TLObject area, CommitActions commit) {
		return BY_COMMIT.computeIfAbsent(commit, x -> {
			commit.afterCommit(event -> BY_COMMIT.remove(commit));
			return new HashMap<>();
		}).computeIfAbsent(area, x -> new AutomaticAssignment(area, commit));
	}

	/** Assigns the payment if it is open and exactly one account fits. To be called by a handler of the commit. */
	static void compare(TLObject payment, CommitActions commit) {
		if (payment.tValid() && isUndecided(payment)) {
			in((TLObject) payment.tValueByName(Payments.AREA), commit).assign(payment);
		}
	}

	/**
	 * Compares all open payments of the area again, once for a commit: whoever changes one mark after the other in a
	 * transaction, all changes are there when the first handler is called.
	 */
	static void compareAll(TLObject area, CommitActions commit) {
		if (area != null) {
			in(area, commit).compareAll();
		}
	}

	/** As {@link #compareAll(TLObject, CommitActions)}, after a handler has brought payments into the area or changed its accounts. */
	static void compareAgain(TLObject area, CommitActions commit) {
		if (area != null) {
			AutomaticAssignment assignment = in(area, commit);
			assignment._allCompared = false;
			assignment._marks = null;
			assignment.compareAll();
		}
	}

	private void compareAll() {
		if (_allCompared) {
			return;
		}
		_allCompared = true;
		List<TLObject> open = Payments.allOpen();
		if (open.isEmpty()) {
			return;
		}
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, open, Payments.AREA);
			List<TLObject> payments = open.stream().filter(payment -> payment.tValueByName(Payments.AREA) == _area).toList();
			PaymentMarks.preload(context, payments);
			// Joining the halves of a transfer deletes one of them.
			payments.stream().filter(payment -> payment.tValid() && isUndecided(payment)).forEach(this::assign);
		}
	}

	private void assign(TLObject payment) {
		if (_marks == null) {
			_marks = PaymentMarks.of(_area);
		}
		PaymentMarks.Match match = _marks.match(payment);
		TLObject dossier = match.dossier();
		if (dossier == null) {
			return;
		}
		List<TLObject> before = Payments.postings(payment);
		TLObject posting = BankRecords.create("Posting", payment);
		posting.tUpdateByName(Payments.ACCOUNT, Payments.accountOf(dossier));
		posting.tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(Payments.open(payment))));
		posting.tUpdateByName(Payments.ASSIGNED, Boolean.TRUE);
		List<TLObject> postings = new ArrayList<>(before);
		postings.add(posting);
		payment.tUpdateByName(Payments.POSTINGS, postings);
		Transfers.reserve(payment);
		if (!Transfers.join(payment, false, _commit)) {
			// Which line is the other half of the transfer is for a person to say. Booked now, it would be there twice.
			payment.tUpdateByName(Payments.POSTINGS, before);
			posting.tDelete();
			return;
		}
		payment.tUpdateByName(BECAUSE, match.dossiers().get(dossier));
		if (match.further().size() == 1) {
			Set<TLObject> dossiers = new LinkedHashSet<>(Payments.objects(payment.tValueByName(Payments.DOSSIERS)));
			if (dossiers.addAll(match.further())) {
				payment.tUpdateByName(Payments.DOSSIERS, dossiers);
			}
		}
		Payments.settle(payment);
	}

	/** Whether the application may assign the payment as it is now: it is open as a whole, and nobody has decided about it. */
	static boolean isWaiting(TLObject payment) {
		return !Boolean.TRUE.equals(payment.tValueByName(DECIDED)) && Payments.assigned(payment).isEmpty() && Payments.open(payment) != 0
			&& payment.tValueByName(Payments.INVOICE) == null;
	}

	/** As {@link #isWaiting(TLObject)}, also if a person has just taken it off its account. */
	private static boolean isUndecided(TLObject payment) {
		if (!isWaiting(payment)) {
			return false;
		}
		remember(payment);
		return isWaiting(payment);
	}

	/**
	 * Remembers that a person has decided about the payment if the running transaction has assigned it to an account or taken
	 * it off one. An account that is deleted is no decision. It may be called several times in a commit.
	 */
	static void remember(TLObject payment) {
		Object because = payment.tValueByName(BECAUSE);
		if (because != null && !because.equals(Payments.committed(payment, BECAUSE))) {
			// The application has assigned it in this very commit.
			return;
		}
		Set<TLObject> before = committedAccounts(payment);
		List<TLObject> assigned = Payments.assigned(payment);
		Set<TLObject> now = new LinkedHashSet<>(assigned.stream().map(Payments::account).toList());
		if (before.stream().anyMatch(account -> account.tValid() && !now.contains(account))
			|| assigned.stream().anyMatch(posting -> !before.contains(Payments.account(posting)) && !Transfers.isStated(posting))) {
			decide(payment);
		}
	}

	/** Takes the payment as decided by a person. */
	static void decide(TLObject payment) {
		BankRecords.update(payment, DECIDED, Boolean.TRUE);
		BankRecords.update(payment, BECAUSE, null);
	}

	/**
	 * After an account the payment was booked on was deleted: what a person has assigned stays open until a person assigns
	 * it, what the application has assigned may be assigned again.
	 */
	static void accountLost(TLObject payment, boolean wasAssigned) {
		if (wasAssigned && Payments.assigned(payment).isEmpty()) {
			if (payment.tValueByName(BECAUSE) == null) {
				decide(payment);
			} else {
				payment.tUpdateByName(BECAUSE, null);
			}
		}
	}

	private static Set<TLObject> committedAccounts(TLObject payment) {
		if (payment.tHandle().getState() == State.NEW) {
			return Set.of();
		}
		return PersistencyLayer.getKnowledgeBase().withoutModifications(() -> new LinkedHashSet<>(Payments.assigned(payment).stream().map(Payments::account).toList()));
	}

}
