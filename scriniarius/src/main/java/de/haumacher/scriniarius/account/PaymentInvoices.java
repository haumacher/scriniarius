/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;

import de.haumacher.scriniarius.filing.MarkFunctions;

/**
 * Finds the invoice of a payment in the dossiers the payment belongs to.
 *
 * <p>
 * The number of an invoice is unique for whoever has written it, not in an archive. So the dossier comes first
 * ({@link PaymentMarks}), and only its documents are looked at:
 * </p>
 *
 * <ul>
 * <li>The payment is for the invoice whose number it names.</li>
 * <li>A letter that announces a direct debit without a number of an invoice is recognized by the mandate and the day, if there
 * is no other debit with the same mandate on that day.</li>
 * <li>If that is not exactly one document, it is none.</li>
 * </ul>
 *
 * <p>
 * The amount never decides. It says how much of the invoice is paid ({@link InvoiceBalance}). Only its direction counts: money
 * that came in pays no invoice, but may be what a credit promises.
 * </p>
 *
 * <p>
 * This is for one commit: the invoices of a dossier are read once, and so are the debits of a bank account, if there is a letter
 * that needs them.
 * </p>
 */
final class PaymentInvoices {

	private static final String MANDATE = "mandateReference";

	private static final String FULL_TEXT = "fullText";

	private static final Pattern LEADING_ZEROS = Pattern.compile("(?<![\\p{N}.,])0+(?=\\p{N})");

	/**
	 * What an invoice is recognized by.
	 *
	 * @param numbers
	 *        How it is called. Usually one.
	 */
	private record Invoice(TLObject document, Object currency, boolean isCredit, LocalDate due, List<String> numbers) {

		boolean isNamedIn(String text) {
			return numbers.stream().anyMatch(number -> hasNumber(text, number));
		}

	}

	/** A mandate and the day something was debited with it. */
	private record Debit(String mandate, LocalDate day) {
		// Pure value.
	}

	private final Map<TLObject, List<Invoice>> _byDossier = new HashMap<>();

	private final Map<TLObject, Map<Debit, Set<TLObject>>> _byAccount = new HashMap<>();

	/** The invoice among the documents of the dossiers, <code>null</code> if there is not exactly one, or if a person has said that it is not for it. */
	TLObject find(TLObject payment, Collection<TLObject> dossiers) {
		long spent = Payments.total(payment);
		Object currency = currency(payment);
		if (spent == 0 || currency == null) {
			return null;
		}
		List<Invoice> invoices = dossiers.stream().flatMap(dossier -> invoices(dossier).stream()).distinct()
			.filter(invoice -> invoice.isCredit() == spent < 0 && currency.equals(invoice.currency())).toList();
		if (invoices.isEmpty()) {
			return null;
		}
		String text = PaymentMarks.text(payment);
		List<Invoice> found = invoices.stream().filter(invoice -> invoice.isNamedIn(text)).toList();
		if (found.isEmpty()) {
			found = announcing(payment, invoices);
		}
		return found.size() != 1 || Payments.objects(payment.tValueByName(Payments.NOT_INVOICES)).contains(found.get(0).document()) ? null : found.get(0).document();
	}

	/** The letters that say this debit will come. */
	private List<Invoice> announcing(TLObject payment, List<Invoice> invoices) {
		LocalDate day = Days.of(payment.tValueByName(Payments.DATE));
		List<Invoice> ofDay = invoices.stream().filter(invoice -> invoice.numbers().isEmpty() && invoice.due() != null && invoice.due().equals(day)).toList();
		if (ofDay.isEmpty()) {
			return List.of();
		}
		return PaymentMarks.sources(payment).stream().filter(posting -> mandate(posting) != null)
			.filter(posting -> debits(Payments.account(posting)).getOrDefault(new Debit(mandate(posting), day), Set.of()).size() < 2)
			.flatMap(posting -> ofDay.stream().filter(invoice -> states(invoice.document(), mandate(posting)))).distinct().toList();
	}

	/** Whether the document has the number, in its text or among its numbers. */
	private static boolean states(TLObject document, String number) {
		return Stream.concat(Stream.of(document.tValueByName(FULL_TEXT)),
			Payments.objects(document.tValueByName(OpenInvoices.NUMBERS)).stream().map(stated -> stated.tValueByName(PaymentMarks.NUMBER)))
			.anyMatch(text -> MarkFunctions.hasNumber((String) text, number));
	}

	/** Some write "000117", others "117". */
	private static boolean hasNumber(String text, String number) {
		return MarkFunctions.hasNumber(text, number) || MarkFunctions.hasNumber(withoutZeros(text), withoutZeros(number));
	}

	private static String withoutZeros(String text) {
		return LEADING_ZEROS.matcher(text).replaceAll("");
	}

	private List<Invoice> invoices(TLObject dossier) {
		return _byDossier.computeIfAbsent(dossier, x -> {
			TLObject area = (TLObject) dossier.tValueByName(Payments.AREA);
			List<TLObject> documents = Payments.objects(dossier.tValueByName("documents"));
			try (PreloadContext context = new PreloadContext()) {
				OpenInvoices.preload(context, documents);
				return documents.stream().filter(document -> OpenInvoices.isInvoice(document, area))
					.map(document -> new Invoice(document, OpenInvoices.currency(document), OpenInvoices.isCredit(document),
						Days.of(document.tValueByName(OpenInvoices.DUE_DATE)), OpenInvoices.numbers(document)))
					.toList();
			}
		});
	}

	private Map<Debit, Set<TLObject>> debits(TLObject account) {
		return _byAccount.computeIfAbsent(account, x -> {
			List<TLObject> postings = Payments.ofAccount(account);
			Map<Debit, Set<TLObject>> result = new HashMap<>();
			try (PreloadContext context = new PreloadContext()) {
				MetaElementUtil.preloadAttribute(context, postings, MANDATE);
				List<TLObject> debited = postings.stream().filter(posting -> mandate(posting) != null).toList();
				MetaElementUtil.reversePreloadAttribute(context, debited, Payments.postingsPart());
				MetaElementUtil.preloadAttribute(context, debited.stream().map(TLObject::tContainer).filter(Objects::nonNull).toList(), Payments.DATE);
				for (TLObject posting : debited) {
					TLObject payment = posting.tContainer();
					if (payment != null) {
						result.computeIfAbsent(new Debit(mandate(posting), Days.of(payment.tValueByName(Payments.DATE))), key -> new HashSet<>()).add(payment);
					}
				}
			}
			return result;
		});
	}

	private static String mandate(TLObject posting) {
		return (String) posting.tValueByName(MANDATE);
	}

	/** The mandates the money was debited with, usually one. */
	static Set<String> mandates(TLObject payment) {
		return PaymentMarks.sources(payment).stream().map(PaymentInvoices::mandate).filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** The mandates of all debits on the accounts the payment comes from, one for each debit. */
	static List<String> mandatesOfAccounts(TLObject payment) {
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> postings = PaymentMarks.sources(payment).stream().map(Payments::account).distinct().flatMap(account -> Payments.ofAccount(account).stream()).toList();
			MetaElementUtil.preloadAttribute(context, postings, MANDATE);
			return postings.stream().map(PaymentInvoices::mandate).filter(Objects::nonNull).toList();
		}
	}

	/** That of the account the money comes from. */
	static Object currency(TLObject payment) {
		return Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting)).map(Payments::account).filter(Objects::nonNull)
			.map(account -> account.tValueByName(Payments.CURRENCY)).findFirst().orElse(null);
	}

	/** Loads at once what this class asks the payments for. */
	static void preload(PreloadContext context, List<TLObject> payments) {
		PaymentMarks.preload(context, payments);
		for (String attribute : List.of(Payments.INVOICE, Payments.NOT_INVOICES)) {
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

}
