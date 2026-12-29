/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.account.InvoiceMatching.Decision;
import de.haumacher.scriniarius.account.InvoiceMatching.Payment;

/**
 * Finds the invoices of payments of an area ({@link InvoiceMatching}).
 *
 * <p>
 * The cost: the invoices of the time of the payments are read once, however many payments are compared with them. What was
 * paid for an invoice is read only if it may be the one of a payment.
 * </p>
 */
final class PaymentInvoices {

	/** How long before a payment its invoice may have been written: {@link InvoiceMatching#LATE_DAYS_NUMBER} after a due date of a month. */
	private static final int OLDEST_DAYS = InvoiceMatching.LATE_DAYS_NUMBER + 35;

	private static final int MARGIN_DAYS = 100;

	private final TLObject _area;

	/** The invoices the running transaction has changed. The database does not find them. */
	private final Set<TLObject> _changed = new LinkedHashSet<>();

	private final Map<TLObject, Payment<TLObject, TLObject>> _facts = new HashMap<>();

	private final Map<TLObject, Object> _currencies = new HashMap<>();

	private LocalDate _from;

	private LocalDate _until;

	private Set<TLObject> _found;

	/** All invoices by currency, to recognize them. What was paid for them is not asked, it changes with each payment. */
	private final Map<Object, InvoiceMatching<TLObject, TLObject>> _all = new HashMap<>();

	PaymentInvoices(TLObject area) {
		_area = area;
	}

	/** Takes a changed document into account. */
	void add(TLObject document) {
		// The facts of those the database has found are the ones after the change: all changes are there when the first handler runs.
		if (_changed.add(document) && _found != null && !_found.contains(document)) {
			_all.clear();
		}
	}

	/** Reads the payment again when it is compared next. */
	void forget(TLObject payment) {
		_facts.remove(payment);
	}

	/**
	 * Payments and the invoices they may be for.
	 *
	 * @param payments
	 *        All that name an invoice of the group, or are to its payee.
	 */
	record Group(Set<TLObject> payments, Set<TLObject> invoices) {
		// Pure value.
	}

	/**
	 * What decides about a payment: the invoices it may be for, the other payments that may be for one of these, and so on.
	 * No other payment and no other invoice makes a difference.
	 *
	 * @param payments
	 *        All open payments. Asked for only if an invoice is recognized.
	 */
	Group related(Supplier<List<TLObject>> payments, TLObject payment) {
		Set<TLObject> related = new LinkedHashSet<>(Set.of(payment));
		Set<TLObject> invoices = new LinkedHashSet<>();
		Object currency = knownCurrency(payment);
		if (currency != null) {
			List<TLObject> comparable = null;
			List<Payment<TLObject, TLObject>> next = List.of(known(payment));
			while (!next.isEmpty()) {
				InvoiceMatching<TLObject, TLObject> all = all(currency, next);
				Set<TLObject> found = next.stream().flatMap(other -> all.recognized(other).stream()).filter(invoice -> !invoices.contains(invoice))
					.collect(Collectors.toCollection(LinkedHashSet::new));
				if (found.isEmpty()) {
					break;
				}
				invoices.addAll(found);
				comparable = comparable == null ? payments.get() : comparable;
				InvoiceMatching<TLObject, TLObject> further = new InvoiceMatching<>(OpenInvoices.facts(found, _area, currency));
				next = comparable.stream().filter(other -> !related.contains(other) && currency.equals(knownCurrency(other))).map(this::known)
					.filter(other -> !further.recognized(other).isEmpty()).toList();
				next.forEach(other -> related.add(other.object()));
			}
		}
		return new Group(related, invoices);
	}

	/** Those of the payments that name the invoice, or are to its payee. */
	List<TLObject> recognizing(Collection<TLObject> payments, TLObject invoice) {
		Object currency = OpenInvoices.currency(invoice);
		InvoiceMatching<TLObject, TLObject> matching = new InvoiceMatching<>(OpenInvoices.facts(List.of(invoice), _area, currency));
		return payments.stream().filter(payment -> currency.equals(knownCurrency(payment)) && !matching.recognized(known(payment)).isEmpty()).toList();
	}

	private InvoiceMatching<TLObject, TLObject> all(Object currency, List<Payment<TLObject, TLObject>> payments) {
		Collection<TLObject> documents = load(payments);
		return _all.computeIfAbsent(currency, x -> {
			try (PreloadContext context = new PreloadContext()) {
				OpenInvoices.preload(context, documents);
				return new InvoiceMatching<>(OpenInvoices.facts(documents, _area, currency));
			}
		});
	}

	/** That of a payment that can be compared, otherwise <code>null</code>. */
	private Object knownCurrency(TLObject payment) {
		return _currencies.computeIfAbsent(payment, x -> payment.tValueByName(Payments.DATE) == null ? null : currency(payment));
	}

	private Payment<TLObject, TLObject> known(TLObject payment) {
		return _facts.computeIfAbsent(payment, PaymentInvoices::facts);
	}

	/** Decides about all payments together. */
	Map<TLObject, Decision<TLObject>> decide(Collection<TLObject> payments) {
		return decide(payments, null);
	}

	/**
	 * Decides about the payments.
	 *
	 * @param invoices
	 *        The only documents to look at, <code>null</code> for all of the area.
	 */
	Map<TLObject, Decision<TLObject>> decide(Collection<TLObject> payments, Collection<TLObject> invoices) {
		Map<TLObject, Decision<TLObject>> result = new LinkedHashMap<>();
		Map<Object, List<TLObject>> byCurrency = payments.stream().filter(payment -> knownCurrency(payment) != null)
			.collect(Collectors.groupingBy(this::knownCurrency, LinkedHashMap::new, Collectors.toList()));
		byCurrency.forEach((currency, same) -> {
			List<Payment<TLObject, TLObject>> facts = same.stream().map(this::known).toList();
			try (PreloadContext context = new PreloadContext()) {
				Collection<TLObject> documents = invoices == null ? load(facts) : invoices;
				OpenInvoices.preload(context, documents);
				result.putAll(new InvoiceMatching<TLObject, TLObject>(OpenInvoices.facts(documents, _area, currency)).decide(facts));
			}
		});
		return result;
	}

	private Collection<TLObject> load(List<Payment<TLObject, TLObject>> payments) {
		LocalDate from = payments.stream().map(Payment::day).min(Comparator.naturalOrder()).orElseThrow().minusDays(OLDEST_DAYS);
		LocalDate until = payments.stream().map(Payment::day).max(Comparator.naturalOrder()).orElseThrow().plusDays(InvoiceMatching.EARLY_DAYS);
		if (_found == null || from.isBefore(_from) || until.isAfter(_until)) {
			// Some more at once: payments are compared one after the other, each may be a few days earlier or later.
			_from = _found == null || from.isBefore(_from) ? from.minusDays(MARGIN_DAYS) : _from;
			_until = _found == null || until.isAfter(_until) ? until.plusDays(MARGIN_DAYS) : _until;
			_found = new LinkedHashSet<>(OpenInvoices.find(_area, _from, _until));
			_all.clear();
		}
		Set<TLObject> result = new LinkedHashSet<>(_found);
		result.addAll(_changed);
		result.removeIf(document -> !document.tValid());
		return result;
	}

	private static Payment<TLObject, TLObject> facts(TLObject payment) {
		return new Payment<>(payment, Days.of(payment.tValueByName(Payments.DATE)), Payments.total(payment), (String) payment.tValueByName(BankRecords.PAYEE),
			PaymentMarks.text(payment), new HashSet<>(Payments.objects(payment.tValueByName(Payments.NOT_INVOICES))));
	}

	/** That of the account the money comes from. */
	static Object currency(TLObject payment) {
		return Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting)).map(Payments::account).filter(Objects::nonNull)
			.map(account -> account.tValueByName(Payments.CURRENCY)).findFirst().orElse(null);
	}

	/** Loads at once what this class asks the payments for. */
	static void preload(PreloadContext context, List<TLObject> payments) {
		PaymentMarks.preload(context, payments);
		for (String attribute : List.of(Payments.DATE, Payments.NOT_INVOICES)) {
			MetaElementUtil.preloadAttribute(context, payments, attribute);
		}
	}

	/** The dossiers of the invoice on whose account the payment can be booked. */
	static List<TLObject> dossiers(TLObject payment, TLObject invoice) {
		Set<TLObject> sources = Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting)).map(Payments::account).collect(Collectors.toSet());
		Object currency = currency(payment);
		return Payments.objects(invoice.tValueByName(Payments.DOSSIERS)).stream().filter(dossier -> {
			TLObject account = Payments.accountOf(dossier);
			return account != null && !sources.contains(account) && Objects.equals(currency, account.tValueByName(Payments.CURRENCY));
		}).toList();
	}

	/** By what the invoice was recognized, as the reason of a mark is written. */
	static String reason(InvoiceMatching.Candidate<TLObject> candidate) {
		TLObject correspondent = (TLObject) candidate.invoice().tValueByName(PaymentMarks.CORRESPONDENT);
		String name = candidate.isPayee() && correspondent != null ? PaymentMarks.names(correspondent).get(0) : null;
		return Stream.of(name, candidate.number()).filter(Objects::nonNull).collect(Collectors.joining(", "));
	}

}
