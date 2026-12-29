/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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

import de.haumacher.scriniarius.account.ContractMatching.Decision;

/**
 * Assigns open payments to the accounts they belong to, within the commit that brings the payment, changes the marks or a
 * contract, or brings or changes an invoice.
 *
 * <p>
 * Three things say where a payment belongs: an invoice ({@link PaymentInvoices}), what the contracts of its partner expect
 * around its day ({@link PaymentContracts}), and the marks of the dossiers ({@link PaymentMarks}), among which are the numbers
 * and partners of the contracts.
 * </p>
 *
 * <table>
 * <caption>The decision, the first line that holds</caption>
 * <tr><td>the bank states another account of the area</td><td>a transfer to it</td></tr>
 * <tr><td>an invoice fits: its amount, with its number or its payee</td><td>linked with it, on the account of its dossier. If that
 * is the one of a contract, the payment is not compared with the plan unless it is exactly what is due</td></tr>
 * <tr><td>several invoices fit, or the number of one with another amount</td><td>a person decides about the invoice</td></tr>
 * <tr><td>the amount is exactly what one or several contracts of the partner expect</td><td>on their accounts, split if there are
 * several. An unpaid bill of the partner with another amount is not asked about</td></tr>
 * <tr><td>an unpaid bill of the payee has another amount</td><td>a person decides about the invoice</td></tr>
 * <tr><td>several contracts of the partner may be meant, and the amount is not what they expect</td><td>a person splits it. If the
 * mark of a dossier fits that is no contract of the partner, it goes there</td></tr>
 * <tr><td>the marks fit exactly one dossier, also with a contract that is named alone</td><td>on its account. If the contract expects
 * another amount, that is a question of its own ({@link ContractPayments#differing})</td></tr>
 * <tr><td>the marks fit several dossiers</td><td>a person chooses, on the page of the payment</td></tr>
 * </table>
 *
 * <p>
 * What a person has decided about a payment stays: one that a person has assigned, split or taken off its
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
 * amounts of all postings. What is booked on contracts is read once for a commit, and only on those of the partners of open
 * payments, see {@link PaymentContracts}.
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

	/** Those among them that are asked only since an unpaid bill of their payee has another amount. */
	private final Set<TLObject> _doubtful = new HashSet<>();

	/** Where the open payments belong by the marks. */
	private final Map<TLObject, PaymentMarks.Match> _matches = new HashMap<>();

	private PaymentContracts _contracts = new PaymentContracts();

	/** Whether the payments that name one of several contracts were assigned already. */
	private boolean _namedAssigned;

	/** The contracts of the partners whose payments were looked at already. */
	private final Map<TLObject, List<TLObject>> _ofPartner = new HashMap<>();

	/** The payments that were taken off a contract to be compared again: no person has done that. */
	private final Set<TLObject> _released = new HashSet<>();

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
		if (payment.tValid() && isWaiting(payment)) {
			AutomaticAssignment assignment = in((TLObject) payment.tValueByName(Payments.AREA), commit);
			if (assignment.isUndecided(payment)) {
				assignment.assign(payment);
			}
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
		_compared.clear();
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
			payments.stream().filter(TLObject::tValid).forEach(payment -> bookLinked(payment, null, _commit));
			compareWaiting();
			// Joining the halves of a transfer deletes one of them.
			payments.stream().sorted(Comparator.comparing(payment -> (Date) payment.tValueByName(Payments.DATE), Comparator.nullsFirst(Comparator.naturalOrder())))
				.filter(payment -> payment.tValid() && isUndecided(payment)).forEach(this::assign);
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
			compareWithInvoices(payment);
			if (!payment.tValid() || !isWaiting(payment) || _asked.contains(payment) && !_doubtful.contains(payment)) {
				return;
			}
			boolean isAsked = _asked.contains(payment);
			// If the only contract is named, its mark says enough.
			boolean isExpected = isOfSeveral || !match.contracts().isEmpty() && (isAsked || named(match).isEmpty());
			Decision<TLObject> decision = isExpected ? decide(payment, match) : null;
			if (decision != null && decision.fits()) {
				parts = parts(decision);
				because = PaymentContracts.reason(decision);
			} else if (isAsked || decision != null && decision.isQuestion() && !isElsewhere(match)) {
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
		_doubtful.removeAll(payments);
		_invoices.decide(payments, invoices).forEach((found, decision) -> {
			switch (decision.kind()) {
				case NONE -> {
					// The marks decide.
				}
				case MATCH -> link(found, decision.candidates().get(0));
				default -> {
					_asked.add(found);
					if (isDoubtful(decision)) {
						_doubtful.add(found);
					}
				}
			}
		});
	}

	/** Whether all there is about an invoice is that the payee has written one, about another amount. */
	private static boolean isDoubtful(InvoiceMatching.Decision<TLObject> decision) {
		return decision.candidates().stream().allMatch(candidate -> candidate.number() == null && !candidate.fits());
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
	 * What a person is asked about open payments. A payment is in one of the two.
	 *
	 * @param invoices
	 *        Those that have invoices they may be for, with these.
	 * @param contracts
	 *        Those that may be for several contracts, with these.
	 */
	record Questions(Map<TLObject, InvoiceMatching.Decision<TLObject>> invoices, Map<TLObject, Decision<TLObject>> contracts) {
		// Pure value.
	}

	/**
	 * What a person is asked about the open payments of an area.
	 *
	 * <p>
	 * One whose decision is {@link InvoiceMatching.Kind#MATCH} or {@link ContractMatching.Kind#FITS} was there before the
	 * application compared payments with invoices or contracts.
	 * </p>
	 */
	static Questions questions(TLObject area) {
		PaymentMarks marks = PaymentMarks.of(area);
		List<TLObject> waiting = waiting(area, marks, AutomaticAssignment::isWaiting);
		Map<TLObject, InvoiceMatching.Decision<TLObject>> invoices = new PaymentInvoices(area).decide(waiting);
		invoices.values().removeIf(decision -> decision.kind() == InvoiceMatching.Kind.NONE);

		Map<TLObject, PaymentMarks.Match> matches = new LinkedHashMap<>();
		waiting.stream().filter(payment -> !invoices.containsKey(payment) || isDoubtful(invoices.get(payment)))
			.forEach(payment -> matches.put(payment, marks.match(payment)));
		PaymentContracts expected = new PaymentContracts();
		matches.forEach(expected::announce);
		Map<TLObject, Decision<TLObject>> contracts = new LinkedHashMap<>();
		matches.forEach((payment, match) -> {
			Decision<TLObject> decision = expected.decide(payment, match, Payments.open(payment));
			if (decision.fits()) {
				invoices.remove(payment);
			}
			if (decision.fits() || decision.isQuestion() && !isElsewhere(match) && !invoices.containsKey(payment)) {
				contracts.put(payment, decision);
			}
		});
		return new Questions(invoices, contracts);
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
			book(payment, Map.of(dossiers.get(0), Long.valueOf(Payments.open(payment))), (String) payment.tValueByName(BECAUSE), true, commit);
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
		List<TLObject> assigned = withTotals(OpenInvoices.settling(invoice)).stream()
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
			return invoices.stream().flatMap(invoice -> OpenInvoices.settling(invoice).stream()).collect(Collectors.toSet());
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

	/** Where the payment was assigned to before the running transaction, without what a settlement of a security has said: nobody decides about that. */
	private static Set<TLObject> committedAccounts(TLObject payment) {
		if (payment.tHandle().getState() == State.NEW) {
			return Set.of();
		}
		return PersistencyLayer.getKnowledgeBase().withoutModifications(
			() -> new LinkedHashSet<>(Payments.assigned(payment).stream().filter(posting -> !Portfolios.isOfSecurity(posting)).map(Payments::account).toList()));
	}

}
