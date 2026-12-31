/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;

import de.haumacher.scriniarius.account.ContractMatching.Decision;

/**
 * Assigns open payments to the accounts they belong to, and finds their invoices there, within the commit that brings the
 * payment, changes the marks or a contract, or brings or changes an invoice.
 *
 * <p>
 * First the dossier: the marks say where a payment belongs ({@link PaymentMarks}), among which are the numbers and partners of
 * the contracts, and between several contracts of a partner what they expect around its day ({@link PaymentContracts}). Then
 * the invoice, which is looked for in this dossier only ({@link PaymentInvoices}).
 * </p>
 *
 * <table>
 * <caption>Where a payment belongs, the first line that holds</caption>
 * <tr><td>the bank states another account of the area</td><td>a transfer to it</td></tr>
 * <tr><td>the amount is exactly what one or several contracts of the partner expect</td><td>on their accounts, split if there are
 * several</td></tr>
 * <tr><td>several contracts of the partner may be meant, and the amount is not what they expect</td><td>a person splits it. If the
 * mark of a dossier fits that is no contract of the partner, it goes there</td></tr>
 * <tr><td>the marks fit exactly one dossier, also with a contract that is named alone</td><td>on its account. If the contract expects
 * another amount, that is a question of its own ({@link ContractPayments#differing})</td></tr>
 * <tr><td>the marks fit several dossiers</td><td>a person chooses, on the page of the payment</td></tr>
 * </table>
 *
 * <p>
 * The invoice is looked for wherever the payment is booked, also if a person has assigned it. If the only dossier that fits has
 * no account, it is looked for there, and the payment is open with its invoice.
 * </p>
 *
 * <p>
 * What a person has decided about a payment stays: one that a person has assigned, split or taken off its
 * account is never assigned again ({@link #DECIDED}), also when that account is gone. An invoice a person has taken from a
 * payment is never found for it again.
 * </p>
 *
 * <p>
 * If a person names the invoice of an open payment, that says where it is booked: on the account of the dossier the invoice is
 * in. If there is none, or several, the payment is booked as soon as there is exactly one ({@link #bookLinked}).
 * </p>
 *
 * <p>
 * The cost: the marks of an area are read once for a commit. A new payment is compared with all of them, and after a change
 * of a mark every open payment of the area, never an assigned one. A changed invoice is compared with the payments on the
 * accounts of its dossiers that have none. What is booked on contracts is read once for a commit, and only on those of the
 * partners of open payments, see {@link PaymentContracts}.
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

	private PaymentInvoices _invoices = new PaymentInvoices();

	/** The open payments that are no transfers, <code>null</code> if not known yet. */
	private Set<TLObject> _waiting;

	/** Where the open payments belong by the marks. */
	private final Map<TLObject, PaymentMarks.Match> _matches = new HashMap<>();

	private PaymentContracts _contracts = new PaymentContracts();

	/** Whether the payments that name one of several contracts were assigned already. */
	private boolean _namedAssigned;

	/** The contracts of the partners whose payments were looked at already. */
	private final Map<TLObject, List<TLObject>> _ofPartner = new HashMap<>();

	/** The payments that were taken off a contract to be compared again: no person has done that. */
	private final Set<TLObject> _released = new HashSet<>();

	/** The dossiers whose payments have looked for their invoices. */
	private final Set<TLObject> _looked = new HashSet<>();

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

	/** Assigns the payment if it is open and exactly one account fits, and finds its invoice. To be called by a handler of the commit. */
	static void compare(TLObject payment, CommitActions commit) {
		if (payment.tValid()) {
			AutomaticAssignment assignment = in((TLObject) payment.tValueByName(Payments.AREA), commit);
			if (assignment.isUndecided(payment)) {
				assignment.assign(payment);
			}
			assignment.findInvoice(payment);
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
			assignment.reset();
			assignment.compareAll();
		}
	}

	/**
	 * As {@link #compareAgain}, after a contract has come or changed.
	 *
	 * <p>
	 * Who enters several contracts of a partner has only one of them at first. A debit for all of them that names it was booked
	 * there with a difference. Such payments are compared again with all contracts of the partner, too, so that it does not matter
	 * in which order contracts and statements come. What fits the plan stays, and so does what a person has decided.
	 * </p>
	 */
	static void contractChanged(TLObject dossier, CommitActions commit) {
		TLObject area = Contracts.area(dossier);
		if (area != null) {
			AutomaticAssignment assignment = in(area, commit);
			assignment.reset();
			assignment.releaseMisplaced(dossier);
			assignment.compareAll();
		}
	}

	private void reset() {
		_allCompared = false;
		_marks = null;
		_waiting = null;
		_invoices = new PaymentInvoices();
		_matches.clear();
		_contracts = new PaymentContracts();
		_namedAssigned = false;
	}

	/** Reads what is booked on the contracts of the partner, if there are several. */
	private void releaseMisplaced(TLObject changed) {
		TLObject partner = Contracts.contract(changed) == null ? null : Contracts.partner(Contracts.contract(changed));
		// One without an account has nothing booked.
		List<TLObject> dossiers = partner == null ? List.of() : Contracts.ofPartner(partner).stream().filter(dossier -> Payments.accountOf(dossier) != null).toList();
		// All changes of the transaction are there when the first of its contracts is compared. Only accounts may be created later.
		if (dossiers.size() < 2 || dossiers.equals(_ofPartner.put(partner, dossiers))) {
			return;
		}
		Map<TLObject, TLObject> booked = new LinkedHashMap<>();
		for (TLObject dossier : dossiers) {
			ContractPayments.notAsPlanned(dossier).stream().filter(payment -> isByItself(payment, dossier)).forEach(payment -> booked.put(payment, dossier));
		}
		booked.keySet().forEach(payment -> _contracts.announce(payment, match(payment)));
		// Decided before the first one is released: each of them counts as paid for the others.
		Map<TLObject, Decision<TLObject>> decisions = new LinkedHashMap<>();
		booked.forEach((payment, dossier) -> decisions.put(payment, _contracts.decide(payment, match(payment), Cents.sum(Payments.assigned(payment)))));
		decisions.forEach((payment, decision) -> {
			if (decision.isQuestion() || decision.fits() && !parts(decision).keySet().equals(Set.of(booked.get(payment)))) {
				release(payment);
			}
		});
		_contracts = new PaymentContracts();
	}

	/** Whether the application has booked all of the payment on the contract, and no person has said anything about it. */
	private static boolean isByItself(TLObject payment, TLObject dossier) {
		return payment.tValueByName(BECAUSE) != null && !Boolean.TRUE.equals(payment.tValueByName(DECIDED)) && Payments.assigned(payment).size() == 1
			&& Payments.open(payment) == 0 && !ContractPayments.isOnlyOnce(payment, dossier);
	}

	private void release(TLObject payment) {
		_released.add(payment);
		List<TLObject> assigned = Payments.assigned(payment);
		payment.tUpdateByName(Payments.POSTINGS, Payments.postings(payment).stream().filter(posting -> !assigned.contains(posting)).toList());
		assigned.forEach(TLObject::tDelete);
		payment.tUpdateByName(BECAUSE, null);
		Payments.settle(payment);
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
			payments.stream().filter(TLObject::tValid).forEach(payment -> bookLinked(payment, _commit));
			// Joining the halves of a transfer deletes one of them.
			payments.stream().sorted(Comparator.comparing(payment -> (Date) payment.tValueByName(Payments.DATE), Comparator.nullsFirst(Comparator.naturalOrder())))
				.filter(payment -> payment.tValid() && isUndecided(payment)).forEach(payment -> {
					assign(payment);
					findInvoice(payment);
				});
		}
	}

	private void assign(TLObject payment) {
		PaymentMarks.Match match = match(payment);
		Map<TLObject, Long> parts = null;
		String because = null;
		if (!match.isTransfer()) {
			boolean isOfSeveral = match.contracts().size() > 1;
			if (isOfSeveral && named(match).size() != 1) {
				assignNamed();
			}
			if (!payment.tValid() || !isWaiting(payment)) {
				return;
			}
			// If the only contract is named, its mark says enough.
			boolean isExpected = isOfSeveral || !match.contracts().isEmpty() && named(match).isEmpty();
			Decision<TLObject> decision = isExpected ? decide(payment, match) : null;
			if (decision != null && decision.fits()) {
				parts = parts(decision);
				because = PaymentContracts.reason(decision);
			} else if (decision != null && decision.isQuestion() && !isElsewhere(match)) {
				return;
			}
		}
		if (parts == null) {
			TLObject dossier = dossier(match);
			if (dossier == null) {
				return;
			}
			parts = Map.of(dossier, Long.valueOf(Payments.open(payment)));
			because = match.dossiers().get(dossier);
		}
		if (!book(payment, parts, because, false, _commit)) {
			return;
		}
		_contracts.add(payment, parts.keySet());
		if (match.further().size() == 1) {
			Set<TLObject> dossiers = new LinkedHashSet<>(Payments.objects(payment.tValueByName(Payments.DOSSIERS)));
			if (dossiers.addAll(match.further())) {
				payment.tUpdateByName(Payments.DOSSIERS, dossiers);
			}
		}
	}

	private PaymentMarks.Match match(TLObject payment) {
		if (_marks == null) {
			_marks = PaymentMarks.of(_area);
		}
		return _matches.computeIfAbsent(payment, _marks::match);
	}

	/** The contracts whose number the payment names. */
	private static List<TLObject> named(PaymentMarks.Match match) {
		return match.contracts().stream().filter(PaymentMarks.Contracted::isNamed).map(PaymentMarks.Contracted::dossier).toList();
	}

	/** The only dossier the marks fit. The contract that is named goes before others of the partner that have no number. */
	private static TLObject dossier(PaymentMarks.Match match) {
		List<TLObject> named = named(match);
		return named.size() == 1 && match.dossiers().containsKey(named.get(0)) && ofContracts(match).containsAll(match.dossiers().keySet()) ? named.get(0)
			: match.dossier();
	}

	private static List<TLObject> ofContracts(PaymentMarks.Match match) {
		return match.contracts().stream().map(PaymentMarks.Contracted::dossier).toList();
	}

	/** Whether the marks say that the payment belongs to a dossier that is no contract of the partner. */
	private static boolean isElsewhere(PaymentMarks.Match match) {
		return match.dossier() != null && !ofContracts(match).contains(match.dossier());
	}

	private Decision<TLObject> decide(TLObject payment, PaymentMarks.Match match) {
		// What is booked is read for all open payments at once.
		waiting().forEach(other -> _contracts.announce(other, match(other)));
		return _contracts.decide(payment, match, Payments.open(payment));
	}

	private static Map<TLObject, Long> parts(Decision<TLObject> decision) {
		Map<TLObject, Long> result = new LinkedHashMap<>();
		decision.contracts().forEach(contract -> result.put(contract.object(), Long.valueOf(contract.due().cents())));
		return result;
	}

	/**
	 * Assigns the payments first that name one of several contracts of their partner: then it is known what these contracts still
	 * expect, in whatever order the payments have come.
	 */
	private void assignNamed() {
		if (!_namedAssigned) {
			_namedAssigned = true;
			for (TLObject payment : waiting()) {
				if (payment.tValid() && match(payment).contracts().size() > 1 && named(match(payment)).size() == 1 && isUndecided(payment)) {
					assign(payment);
				}
			}
		}
	}

	/** Looks for the invoice of a payment that has none where it is booked. */
	private void findInvoice(TLObject payment) {
		if (!payment.tValid() || payment.tValueByName(Payments.INVOICE) != null) {
			return;
		}
		List<TLObject> dossiers = place(payment);
		TLObject invoice = dossiers.isEmpty() ? null : _invoices.find(payment, dossiers);
		if (invoice != null) {
			payment.tUpdateByName(Payments.INVOICE, invoice);
			// It may be in a further dossier, which has an account.
			bookLinked(payment, _commit);
		}
	}

	/** The dossiers a payment is booked on. If it is open, the one it belongs to that has no account. */
	private List<TLObject> place(TLObject payment) {
		List<TLObject> assigned = Payments.assigned(payment);
		if (assigned.isEmpty()) {
			PaymentMarks.Match match = isWaiting(payment) ? match(payment) : null;
			return match != null && match.dossiers().isEmpty() && match.further().size() == 1 ? match.further() : List.of();
		}
		if (assigned.stream().anyMatch(AutomaticAssignment::isOfOwnMoney) || Loans.isInterest(payment)) {
			return List.of();
		}
		return assigned.stream().map(posting -> Payments.account(posting).tContainer()).distinct().toList();
	}

	/** Whether money has moved between own accounts. */
	private static boolean isOfOwnMoney(TLObject posting) {
		return Payments.account(posting) == null || Transfers.isStated(posting) || Payments.account(posting).tValueByName(BankRecords.IBAN) != null;
	}

	/** The open payments of the area that may be assigned and are no transfers. */
	private List<TLObject> waiting() {
		if (_waiting == null) {
			if (_marks == null) {
				_marks = PaymentMarks.of(_area);
			}
			_waiting = new LinkedHashSet<>(waiting(_area, _marks, this::isUndecided));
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
	 * The open payments of an area that may be for several contracts, with these: a person is asked how they are split.
	 *
	 * <p>
	 * One whose decision is {@link ContractMatching.Kind#FITS} was there before the application compared payments with contracts.
	 * </p>
	 */
	static Map<TLObject, Decision<TLObject>> questions(TLObject area) {
		PaymentMarks marks = PaymentMarks.of(area);
		Map<TLObject, PaymentMarks.Match> matches = new LinkedHashMap<>();
		waiting(area, marks, AutomaticAssignment::isWaiting).forEach(payment -> matches.put(payment, marks.match(payment)));
		PaymentContracts expected = new PaymentContracts();
		matches.forEach(expected::announce);
		Map<TLObject, Decision<TLObject>> result = new LinkedHashMap<>();
		matches.forEach((payment, match) -> {
			Decision<TLObject> decision = expected.decide(payment, match, Payments.open(payment));
			if (decision.fits() || decision.isQuestion() && !isElsewhere(match)) {
				result.put(payment, decision);
			}
		});
		return result;
	}

	/**
	 * Books an open payment on the account of the dossier its invoice is in, if there is exactly one. What a person has left
	 * open stays open.
	 */
	static void bookLinked(TLObject payment, CommitActions commit) {
		TLObject invoice = (TLObject) payment.tValueByName(Payments.INVOICE);
		if (invoice == null || Boolean.TRUE.equals(payment.tValueByName(DECIDED)) || !Payments.assigned(payment).isEmpty() || Payments.open(payment) == 0
			|| invoice.tValueByName(Payments.AREA) != payment.tValueByName(Payments.AREA)) {
			return;
		}
		List<TLObject> dossiers = PaymentInvoices.dossiers(payment, invoice);
		if (dossiers.size() == 1) {
			book(payment, Map.of(dossiers.get(0), Long.valueOf(Payments.open(payment))), (String) payment.tValueByName(BECAUSE), true, commit);
		}
	}

	/**
	 * After an invoice has come or was changed: looks for its payments, which may be there already, and for those of another
	 * invoice in the dossiers it has left. That may be the only one with this number now.
	 */
	static void compareInvoice(TLObject document, CommitActions commit) {
		if (OpenInvoices.hasAmount(document)) {
			Stream.of(document.tValueByName(Payments.DOSSIERS), Payments.committed(document, Payments.DOSSIERS)).flatMap(dossiers -> Payments.objects(dossiers).stream())
				.filter(TLObject::tValid).distinct().forEach(dossier -> {
					AutomaticAssignment assignment = in((TLObject) dossier.tValueByName(Payments.AREA), commit);
					if (assignment._looked.add(dossier)) {
						assignment.findInvoices(dossier, Set.of());
					}
				});
		}
	}

	/**
	 * Before an invoice is deleted. Its own payments stay without one, so that they get it back when it is restored.
	 *
	 * @return What to do when it is gone.
	 */
	static Modification invoiceDeleted(TLObject document, CommitActions commit) {
		List<TLObject> dossiers = OpenInvoices.hasAmount(document) ? Payments.objects(document.tValueByName(Payments.DOSSIERS)) : List.of();
		if (dossiers.isEmpty()) {
			return Modification.NONE;
		}
		Set<TLObject> own = Set.copyOf(Payments.ofInvoice(document));
		return () -> dossiers.stream().filter(TLObject::tValid).forEach(dossier -> {
			AutomaticAssignment assignment = in((TLObject) dossier.tValueByName(Payments.AREA), commit);
			assignment._invoices = new PaymentInvoices();
			assignment.findInvoices(dossier, own);
		});
	}

	/** Looks for the invoices of the payments of the dossier that have none. */
	private void findInvoices(TLObject dossier, Set<TLObject> without) {
		TLObject account = Payments.accountOf(dossier);
		if (account == null) {
			waiting().stream().filter(payment -> !without.contains(payment) && place(payment).contains(dossier)).forEach(this::findInvoice);
			return;
		}
		if (account.tValueByName(BankRecords.IBAN) != null) {
			return;
		}
		List<TLObject> postings = Payments.ofAccount(account);
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, postings, Payments.ASSIGNED);
			List<TLObject> assigned = postings.stream().filter(posting -> posting.tValid() && Payments.isAssigned(posting)).toList();
			MetaElementUtil.reversePreloadAttribute(context, assigned, Payments.postingsPart());
			List<TLObject> payments = assigned.stream().map(TLObject::tContainer).filter(Objects::nonNull).filter(payment -> !without.contains(payment)).distinct().toList();
			PaymentInvoices.preload(context, payments);
			payments.forEach(this::findInvoice);
		}
	}

	/**
	 * Books an open payment on the accounts of the dossiers. If it is not clear which line is its other half, nothing changes.
	 *
	 * @param parts
	 *        What is for each dossier, in cents. All that is open together.
	 */
	private static boolean book(TLObject payment, Map<TLObject, Long> parts, String because, boolean byInvoice, CommitActions commit) {
		if (parts.keySet().stream().anyMatch(dossier -> Portfolios.isSecurity(Payments.accountOf(dossier)))) {
			// How many units it is for is not known.
			return false;
		}
		List<TLObject> before = Payments.postings(payment);
		List<TLObject> added = new ArrayList<>();
		parts.forEach((dossier, cents) -> {
			TLObject posting = BankRecords.create("Posting", payment);
			posting.tUpdateByName(Payments.ACCOUNT, Payments.accountOf(dossier));
			posting.tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(cents.longValue())));
			posting.tUpdateByName(Payments.ASSIGNED, Boolean.TRUE);
			added.add(posting);
		});
		List<TLObject> postings = new ArrayList<>(before);
		postings.addAll(added);
		payment.tUpdateByName(Payments.POSTINGS, postings);
		Transfers.reserve(payment);
		if (!Transfers.join(payment, false, commit)) {
			// Which line is the other half of the transfer is for a person to say. Booked now, it would be there twice.
			payment.tUpdateByName(Payments.POSTINGS, before);
			added.forEach(TLObject::tDelete);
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
	private boolean isUndecided(TLObject payment) {
		if (!isWaiting(payment)) {
			return false;
		}
		if (_released.contains(payment)) {
			return true;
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
		bookLinked(payment, commit);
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
		}
		if (before != null && before.tValid() && Payments.ofInvoice(before).isEmpty()) {
			// What a person has waived was the rest of this payment.
			BankRecords.update(before, OpenInvoices.WAIVED, null);
		}
		if (Payments.assigned(payment).isEmpty()) {
			if (invoice != null) {
				// Who names the invoice wants to have the payment booked there.
				BankRecords.update(payment, DECIDED, null);
			}
			BankRecords.update(payment, BECAUSE, null);
			bookLinked(payment, commit);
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

	/** Where the payment was assigned to before the running transaction, without what a settlement of a security has said: nobody decides about that. */
	private static Set<TLObject> committedAccounts(TLObject payment) {
		if (payment.tHandle().getState() == State.NEW) {
			return Set.of();
		}
		return PersistencyLayer.getKnowledgeBase().withoutModifications(
			() -> new LinkedHashSet<>(Payments.assigned(payment).stream().filter(posting -> !Portfolios.isOfSecurity(posting)).map(Payments::account).toList()));
	}

}
