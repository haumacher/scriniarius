/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;

/**
 * Assigns open payments to the account they belong to, within the commit that brings the payment, changes the marks, or
 * brings or changes an invoice.
 *
 * <p>
 * An invoice comes first ({@link PaymentInvoices}): the payment is linked with it and booked on the account of its dossier.
 * Without one, the marks of the dossiers decide ({@link PaymentMarks}). A transfer to another account of the area is
 * neither.
 * </p>
 *
 * <p>
 * Nothing is asked: if exactly one account fits, the payment is booked there. If several do, it stays open, and its page
 * offers them. What a person has decided about a payment stays: one that a person has assigned, split or taken off its
 * account is never assigned again ({@link #DECIDED}), also when that account is gone. It may still be linked with its invoice if
 * that is in the dossier of its account. A payment with an invoice is never booked by a mark: where that is tells more.
 * </p>
 *
 * <p>
 * An invoice that is in no dossier with an account, or in several, leaves its payment open. It is booked as soon as there
 * is exactly one ({@link #bookLinked}).
 * </p>
 *
 * <p>
 * The cost: the marks of an area are read once for a commit. A new payment is compared with all of them, and after a change
 * of a mark every open payment of the area, never an assigned one. The open payments are compared with the invoices of
 * their time once for a commit. A changed invoice is compared with the open payments, and with those of its amount that are
 * assigned already: these are looked up at once for all invoices the commit changes, since each query looks through the
 * amounts of all postings.
 * </p>
 */
final class AutomaticAssignment {

	/** By what the application has assigned a payment. */
	static final String BECAUSE = "assignedBecause";

	/** Whether a person has decided what a payment is for, or that it is not what the application took it for. */
	static final String DECIDED = "decided";

	/** Whether the application has booked it where its invoice is. */
	static final String BY_INVOICE = "byInvoice";

	private static final Map<CommitActions, Map<TLObject, AutomaticAssignment>> BY_COMMIT = Collections.synchronizedMap(new WeakHashMap<>());

	private final TLObject _area;

	private final CommitActions _commit;

	private PaymentMarks _marks;

	private boolean _allCompared;

	private final PaymentInvoices _invoices;

	/** The open payments that are no transfers, <code>null</code> if not known yet. */
	private Set<TLObject> _waiting;

	/** The payments that were compared with the invoices as they are now. */
	private final Set<TLObject> _compared = new HashSet<>();

	/** The payments a person has to say the invoice of: the marks do not decide about them. */
	private final Set<TLObject> _asked = new HashSet<>();

	/** The invoices that have looked for their payments. */
	private final Set<TLObject> _looked = new HashSet<>();

	/** The stored payments by what they have spent, for each amount that was looked up. */
	private final Map<Long, List<TLObject>> _withTotal = new HashMap<>();

	private AutomaticAssignment(TLObject area, CommitActions commit) {
		_area = area;
		_commit = commit;
		_invoices = new PaymentInvoices(area);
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
			assignment._waiting = null;
			assignment._compared.clear();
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
			PaymentInvoices.preload(context, payments);
			// Their invoice may have got an account.
			payments.stream().filter(TLObject::tValid).forEach(payment -> bookLinked(payment, null, _commit));
			compareWaiting();
			// Joining the halves of a transfer deletes one of them.
			payments.stream().filter(payment -> payment.tValid() && isUndecided(payment)).forEach(this::assign);
		}
	}

	private void assign(TLObject payment) {
		if (_marks == null) {
			_marks = PaymentMarks.of(_area);
		}
		PaymentMarks.Match match = _marks.match(payment);
		if (!match.isTransfer()) {
			compareWithInvoices(payment);
			if (!payment.tValid() || !isWaiting(payment) || _asked.contains(payment)) {
				return;
			}
		}
		TLObject dossier = match.dossier();
		if (dossier == null || !book(payment, dossier, match.dossiers().get(dossier), false, _commit)) {
			return;
		}
		if (match.further().size() == 1) {
			Set<TLObject> dossiers = new LinkedHashSet<>(Payments.objects(payment.tValueByName(Payments.DOSSIERS)));
			if (dossiers.addAll(match.further())) {
				payment.tUpdateByName(Payments.DOSSIERS, dossiers);
			}
		}
	}

	/** Looks for the invoice of the payment, and for those of the payments that may be for the same ones, unless that was done. */
	private void compareWithInvoices(TLObject payment) {
		if (!_compared.contains(payment)) {
			if (_waiting != null) {
				// It may have come into the area after the list was made.
				_waiting.add(payment);
			}
			PaymentInvoices.Group group = _invoices.related(this::waiting, payment);
			compared(group.payments(), group.invoices());
		}
	}

	/** Looks for the invoices of all open payments. */
	private void compareWaiting() {
		List<TLObject> waiting = waiting().stream().filter(payment -> !_compared.contains(payment)).toList();
		if (!waiting.isEmpty()) {
			compared(waiting(), null);
		}
	}

	private void compared(Collection<TLObject> payments, Collection<TLObject> invoices) {
		_compared.addAll(payments);
		_asked.removeAll(payments);
		_invoices.decide(payments, invoices).forEach((found, decision) -> {
			switch (decision.kind()) {
				case NONE -> {
					// The marks decide.
				}
				case MATCH -> link(found, decision.candidates().get(0));
				default -> _asked.add(found);
			}
		});
	}

	/** The open payments of the area that may be assigned and are no transfers. */
	private List<TLObject> waiting() {
		if (_waiting == null) {
			if (_marks == null) {
				_marks = PaymentMarks.of(_area);
			}
			_waiting = new LinkedHashSet<>(waiting(_area, _marks, AutomaticAssignment::isUndecided));
		}
		return _waiting.stream().filter(payment -> payment.tValid() && isWaiting(payment)).toList();
	}

	private static List<TLObject> waiting(TLObject area, PaymentMarks marks, Predicate<TLObject> isWaiting) {
		List<TLObject> open = Payments.allOpen();
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, open, Payments.AREA);
			List<TLObject> payments = open.stream().filter(payment -> payment.tValueByName(Payments.AREA) == area).toList();
			PaymentInvoices.preload(context, payments);
			return payments.stream().filter(payment -> isWaiting.test(payment) && !marks.match(payment).isTransfer()).toList();
		}
	}

	/**
	 * What a person is asked about the open payments of an area: those that have invoices they may be for, with these.
	 *
	 * <p>
	 * One whose decision is {@link InvoiceMatching.Kind#MATCH} was there before the application compared payments with
	 * invoices.
	 * </p>
	 */
	static Map<TLObject, InvoiceMatching.Decision<TLObject>> proposals(TLObject area, PaymentMarks marks) {
		List<TLObject> waiting = waiting(area, marks, AutomaticAssignment::isWaiting);
		Map<TLObject, InvoiceMatching.Decision<TLObject>> result = new PaymentInvoices(area).decide(waiting);
		result.values().removeIf(decision -> decision.kind() == InvoiceMatching.Kind.NONE);
		return result;
	}

	private void link(TLObject payment, InvoiceMatching.Candidate<TLObject> candidate) {
		payment.tUpdateByName(Payments.INVOICE, candidate.invoice());
		bookLinked(payment, PaymentInvoices.reason(candidate), _commit);
	}

	/**
	 * Books an open payment on the account of the dossier its invoice is in, if there is exactly one. What a person has left
	 * open stays open.
	 *
	 * @param because
	 *        By what the invoice was found, <code>null</code> if that is known already or a person has named it.
	 */
	static void bookLinked(TLObject payment, String because, CommitActions commit) {
		TLObject invoice = (TLObject) payment.tValueByName(Payments.INVOICE);
		if (invoice == null || Boolean.TRUE.equals(payment.tValueByName(DECIDED)) || !Payments.assigned(payment).isEmpty() || Payments.open(payment) == 0
			|| invoice.tValueByName(Payments.AREA) != payment.tValueByName(Payments.AREA)) {
			return;
		}
		if (because != null) {
			payment.tUpdateByName(BECAUSE, because);
		}
		List<TLObject> dossiers = PaymentInvoices.dossiers(payment, invoice);
		if (dossiers.size() == 1) {
			book(payment, dossiers.get(0), (String) payment.tValueByName(BECAUSE), true, commit);
		}
	}

	/**
	 * After an invoice has come or was changed: looks for its payment.
	 *
	 * <p>
	 * Its payment may be assigned already. One a mark has booked is moved to the dossier of the invoice, which is the better
	 * reason. One a person has assigned stays where it is, and is linked only if the invoice is there, too.
	 * </p>
	 */
	static void compareInvoice(TLObject document, CommitActions commit) {
		TLObject area = (TLObject) document.tValueByName(Payments.AREA);
		// Without an account, there are no payments.
		if (area != null && OpenInvoices.isInvoice(document, area) && !area.tReferers(Payments.accountArea()).isEmpty()) {
			AutomaticAssignment assignment = in(area, commit);
			if (assignment._looked.add(document)) {
				assignment.findPayment(document);
			}
		}
	}

	private void findPayment(TLObject invoice) {
		_invoices.add(invoice);
		// All that may be for this invoice are related to the first one.
		_invoices.recognizing(waiting(), invoice).stream().findFirst().ifPresent(payment -> {
			_compared.remove(payment);
			compareWithInvoices(payment);
		});
		InvoiceBalance balance = OpenInvoices.balance(invoice);
		if (balance.isPaid() && !balance.marked()) {
			return;
		}
		List<TLObject> assigned = withTotals(balance.settling()).stream()
			.filter(payment -> payment.tValueByName(Payments.AREA) == _area && payment.tValueByName(Payments.INVOICE) == null && !Payments.assigned(payment).isEmpty()
				&& Payments.open(payment) == 0)
			.toList();
		if (_invoices.decide(assigned, List.of(invoice)).values().stream().allMatch(decision -> decision.kind() == InvoiceMatching.Kind.NONE)) {
			return;
		}
		_invoices.decide(assigned).forEach((payment, decision) -> {
			if (decision.kind() == InvoiceMatching.Kind.MATCH && decision.candidates().get(0).invoice() == invoice) {
				linkAssigned(payment, decision.candidates().get(0));
			}
		});
	}

	/** The payments that have spent one of the amounts. */
	private List<TLObject> withTotals(List<Long> cents) {
		if (!_withTotal.keySet().containsAll(cents)) {
			Set<Long> wanted = new LinkedHashSet<>(cents);
			if (_withTotal.isEmpty()) {
				wanted.addAll(amountsOfChanged());
			}
			wanted.removeAll(_withTotal.keySet());
			wanted.forEach(amount -> _withTotal.put(amount, new ArrayList<>()));
			BankRecords.withTotals(wanted).forEach(payment -> _withTotal.get(Long.valueOf(Payments.total(payment))).add(payment));
		}
		return cents.stream().distinct().flatMap(amount -> _withTotal.get(amount).stream()
			.filter(payment -> payment.tValid() && Payments.total(payment) == amount.longValue())).toList();
	}

	/** What the payments of all invoices the transaction has changed may have spent. */
	private Set<Long> amountsOfChanged() {
		List<TLObject> invoices = ChangedDocuments.of(_commit).stream().filter(document -> OpenInvoices.isInvoice(document, _area)).toList();
		try (PreloadContext context = new PreloadContext()) {
			OpenInvoices.preload(context, invoices);
			OpenInvoices.preloadPayments(context, invoices);
			return invoices.stream().flatMap(invoice -> OpenInvoices.balance(invoice).settling().stream()).collect(Collectors.toSet());
		}
	}

	private void linkAssigned(TLObject payment, InvoiceMatching.Candidate<TLObject> candidate) {
		TLObject invoice = candidate.invoice();
		List<TLObject> assigned = Payments.assigned(payment);
		if (assigned.stream().anyMatch(posting -> Transfers.isStated(posting) || Payments.account(posting).tValueByName(BankRecords.IBAN) != null)) {
			// Money that moved between own accounts.
			return;
		}
		List<TLObject> dossiers = PaymentInvoices.dossiers(payment, invoice);
		if (assigned.stream().anyMatch(posting -> dossiers.contains(Payments.account(posting).tContainer()))) {
			payment.tUpdateByName(Payments.INVOICE, invoice);
		} else if (dossiers.size() == 1 && payment.tValueByName(BECAUSE) != null && !Boolean.TRUE.equals(payment.tValueByName(DECIDED))) {
			payment.tUpdateByName(Payments.INVOICE, invoice);
			payment.tUpdateByName(Payments.POSTINGS, Payments.postings(payment).stream().filter(posting -> !assigned.contains(posting)).toList());
			assigned.forEach(TLObject::tDelete);
			bookLinked(payment, PaymentInvoices.reason(candidate), _commit);
		}
	}

	/** Books an open payment on the account of the dossier. If it is not clear which line is its other half, nothing changes. */
	private static boolean book(TLObject payment, TLObject dossier, String because, boolean byInvoice, CommitActions commit) {
		List<TLObject> before = Payments.postings(payment);
		TLObject posting = BankRecords.create("Posting", payment);
		posting.tUpdateByName(Payments.ACCOUNT, Payments.accountOf(dossier));
		posting.tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(Payments.open(payment))));
		posting.tUpdateByName(Payments.ASSIGNED, Boolean.TRUE);
		List<TLObject> postings = new ArrayList<>(before);
		postings.add(posting);
		payment.tUpdateByName(Payments.POSTINGS, postings);
		Transfers.reserve(payment);
		if (!Transfers.join(payment, false, commit)) {
			// Which line is the other half of the transfer is for a person to say. Booked now, it would be there twice.
			payment.tUpdateByName(Payments.POSTINGS, before);
			posting.tDelete();
			return false;
		}
		payment.tUpdateByName(BECAUSE, because);
		payment.tUpdateByName(BY_INVOICE, byInvoice ? Boolean.TRUE : null);
		Payments.settle(payment);
		return true;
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
		boolean booked = Boolean.TRUE.equals(payment.tValueByName(BY_INVOICE)) && !Payments.assigned(payment).isEmpty()
			&& (Payments.committed(payment, BY_INVOICE) == null || Payments.committed(payment, Payments.INVOICE) != payment.tValueByName(Payments.INVOICE));
		if (booked || because != null && !because.equals(Payments.committed(payment, BECAUSE))) {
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
		BankRecords.update(payment, BY_INVOICE, null);
	}

	/**
	 * After the invoice of a payment was put into other dossiers: a payment that was taken off its account with it is booked
	 * again as soon as the invoice is in a dossier with an account. That is no decision about the payment.
	 */
	static void followed(TLObject payment, boolean wasAssigned, CommitActions commit) {
		if (wasAssigned && Payments.assigned(payment).isEmpty()) {
			BankRecords.update(payment, DECIDED, null);
			BankRecords.update(payment, BY_INVOICE, Boolean.TRUE);
		}
		bookLinked(payment, null, commit);
	}

	/**
	 * After a person has given the payment another invoice or none.
	 *
	 * @param before
	 *        The former invoice, <code>null</code> for none.
	 */
	static void invoiceChosen(TLObject payment, TLObject before, CommitActions commit) {
		TLObject invoice = (TLObject) payment.tValueByName(Payments.INVOICE);
		Set<TLObject> rejected = new LinkedHashSet<>(Payments.objects(payment.tValueByName(Payments.NOT_INVOICES)));
		boolean changed = invoice != null && rejected.remove(invoice);
		if (before != null && before.tValid() && before.tValueByName(Payments.AREA) == payment.tValueByName(Payments.AREA)) {
			changed |= rejected.add(before);
		}
		if (changed) {
			payment.tUpdateByName(Payments.NOT_INVOICES, rejected);
			in((TLObject) payment.tValueByName(Payments.AREA), commit)._invoices.forget(payment);
		}
		if (before != null && before.tValid() && Payments.ofInvoice(before).isEmpty()) {
			// What a person has waived was the rest of this payment.
			BankRecords.update(before, OpenInvoices.WAIVED, null);
		}
		if (Payments.assigned(payment).isEmpty()) {
			// Who names the invoice wants to have the payment booked there.
			BankRecords.update(payment, DECIDED, null);
			BankRecords.update(payment, BECAUSE, null);
			bookLinked(payment, null, commit);
		} else if (Boolean.TRUE.equals(payment.tValueByName(BY_INVOICE)) && before != null) {
			// It stays where it is, but no longer because of the invoice.
			decide(payment);
		}
	}

	/**
	 * After an account the payment was booked on was deleted: what a person has assigned stays open until a person assigns
	 * it, what the application has assigned may be assigned again.
	 */
	static void accountLost(TLObject payment, boolean wasAssigned) {
		if (wasAssigned && Payments.assigned(payment).isEmpty()) {
			if (payment.tValueByName(BECAUSE) == null && !Boolean.TRUE.equals(payment.tValueByName(BY_INVOICE))) {
				decide(payment);
			} else {
				payment.tUpdateByName(BECAUSE, null);
				BankRecords.update(payment, BY_INVOICE, null);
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
