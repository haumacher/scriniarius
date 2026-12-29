/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import com.top_logic.dob.attr.MOPrimitive;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.search.SetExpression;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredType;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.InvoiceBalance.Discount;
import de.haumacher.scriniarius.account.InvoiceBalance.Part;
import de.haumacher.scriniarius.account.InvoiceMatching.Invoice;
import de.haumacher.scriniarius.filing.TypeQueries;

/**
 * What the documents of an archive say as invoices: anything with an amount to pay may be one, whatever its kind is called. A
 * credit is one whose amount is to come in.
 */
final class OpenInvoices {

	static final String AMOUNT = "amount";

	static final String CURRENCY = "currency";

	static final String DOCUMENT_DATE = "documentDate";

	static final String DUE_DATE = "dueDate";

	static final String INVOICE_NUMBER = "invoiceNumber";

	static final String METHOD = "paymentMethod";

	static final String DISCOUNT_PERCENT = "discountPercent";

	static final String DISCOUNT_UNTIL = "discountUntil";

	static final String MARKED_PAID = "markedPaid";

	static final String WAIVED = "waived";

	static final String CREDIT = "credit";

	private static final String CORRESPONDENT = "correspondent";

	private static final String FILING_STATE = "filingState";

	private static final String NUMBERS = "numbers";

	/** What is read of each document of a query. */
	private static final List<String> VALUES = List.of(Payments.AREA, AMOUNT, CURRENCY, DOCUMENT_DATE, DUE_DATE, INVOICE_NUMBER, METHOD, DISCOUNT_PERCENT,
		DISCOUNT_UNTIL, MARKED_PAID, WAIVED, CORRESPONDENT, FILING_STATE, CREDIT, NUMBERS);

	/** How the number of an invoice is called on a document of a former version, as in <code>scriniariusWithInvoice</code>. */
	private static final Pattern CALLED_INVOICE =
		Pattern.compile("^((rechnungs?|invoice|re?)[-. ]*(nr|no|nummer|number)\\b.*|rechnung|invoice)$", Pattern.CASE_INSENSITIVE);

	private OpenInvoices() {
		// Static utility.
	}

	/**
	 * The documents of the area that ask for money or promise it and are of the given time.
	 *
	 * <p>
	 * The database selects them by area, amount and date. It does not know what the running transaction has created or
	 * changed.
	 * </p>
	 *
	 * @param from
	 *        The first day of interest, <code>null</code> for the beginning.
	 * @param until
	 *        The last one, <code>null</code> for no end.
	 */
	static List<TLObject> find(TLObject area, LocalDate from, LocalDate until) {
		TLClass type = (TLClass) TLModelUtil.findType("scriniarius:Document");
		SetExpression found = filter(intersection(TypeQueries.allOfType(type), TypeQueries.sources(type.getPartOrFail(Payments.AREA), area)),
			gt(flex(MOPrimitive.DOUBLE, AMOUNT), literal(Double.valueOf(0))));
		// A date is stored as number.
		if (from != null) {
			found = filter(found, ge(flex(MOPrimitive.LONG, DOCUMENT_DATE), literal(Long.valueOf(Days.stored(from).getTime()))));
		}
		if (until != null) {
			found = filter(found, le(flex(MOPrimitive.LONG, DOCUMENT_DATE), literal(Long.valueOf(Days.stored(until).getTime()))));
		}
		return PersistencyLayer.getKnowledgeBase().search(queryResolved(found, TLObject.class)).stream().filter(TLObject::tValid).toList();
	}

	/** Loads at once what this class asks the documents for, without their payments. */
	static void preload(PreloadContext context, Collection<TLObject> documents) {
		List<TLObject> all = List.copyOf(documents);
		for (String attribute : VALUES) {
			MetaElementUtil.preloadAttribute(context, all, attribute);
		}
		List<TLObject> numbers = all.stream().filter(document -> document.tValueByName(INVOICE_NUMBER) == null)
			.flatMap(document -> Payments.objects(document.tValueByName(NUMBERS)).stream()).toList();
		for (String attribute : List.of(PaymentMarks.LABEL, PaymentMarks.NUMBER)) {
			MetaElementUtil.preloadAttribute(context, numbers, attribute);
		}
		List<TLObject> correspondents = all.stream().map(document -> (TLObject) document.tValueByName(CORRESPONDENT)).filter(Objects::nonNull).distinct().toList();
		MetaElementUtil.preloadAttribute(context, correspondents, "otherNames");
	}

	/** Loads at once what the payments of the documents say. */
	static void preloadPayments(PreloadContext context, Collection<TLObject> documents) {
		MetaElementUtil.reversePreloadAttribute(context, List.copyOf(documents), Payments.invoicePart());
		List<TLObject> payments = documents.stream().flatMap(document -> Payments.ofInvoice(document).stream()).toList();
		MetaElementUtil.preloadAttribute(context, payments, Payments.DATE);
		MetaElementUtil.preloadAttribute(context, payments, Payments.POSTINGS);
		List<TLObject> postings = payments.stream().flatMap(payment -> Payments.postings(payment).stream()).toList();
		for (String attribute : List.of(Payments.ACCOUNT, Payments.AMOUNT, Payments.ASSIGNED)) {
			MetaElementUtil.preloadAttribute(context, postings, attribute);
		}
	}

	static boolean isDocument(TLObject object) {
		TLStructuredType type = object.tType();
		return type != null && type.getName().equals("Document") && type.getModule().getName().equals("scriniarius");
	}

	/**
	 * Whether the document asks for money or promises it, as far as that is known: a duplicate does not. One that waits for the reading does as
	 * soon as somebody has entered its amount. Without a language model it waits forever.
	 */
	static boolean isInvoice(TLObject document, TLObject area) {
		return document.tValid() && document.tValueByName(Payments.AREA) == area && document.tValueByName(AMOUNT) instanceof Number amount
			&& amount.doubleValue() > 0 && document.tValueByName(FILING_STATE) != state("duplicate");
	}

	/** Whether the amount is money for the recipient of the document. */
	static boolean isCredit(TLObject document) {
		return Boolean.TRUE.equals(document.tValueByName(CREDIT));
	}

	private static Object state(String name) {
		return TLModelUtil.resolveQualifiedName("scriniarius:FilingState#" + name);
	}

	/** What the invoice says to one that looks for its payment, in the currency of the payments. Without a date, nothing. */
	static List<Invoice<TLObject>> facts(Collection<TLObject> documents, TLObject area, Object currency) {
		Map<TLObject, List<PayeeNames.Name>> names = new HashMap<>();
		List<Invoice<TLObject>> result = new ArrayList<>();
		for (TLObject document : new LinkedHashSet<>(documents)) {
			if (!isInvoice(document, area) || !currency.equals(currency(document)) || document.tValueByName(DOCUMENT_DATE) == null) {
				continue;
			}
			TLObject correspondent = (TLObject) document.tValueByName(CORRESPONDENT);
			result.add(new Invoice<>(document, Days.of(document.tValueByName(DOCUMENT_DATE)), Days.of(document.tValueByName(DUE_DATE)), numbers(document),
				correspondent == null ? List.of()
					: names.computeIfAbsent(correspondent, key -> PaymentMarks.names(key).stream().map(PayeeNames::name).toList()),
				!isCredit(document) && isMethod(document, "directDebit"), !isCredit(document) && isExpected(document), isCredit(document), () -> balance(document)));
		}
		return result;
	}

	/** The one a document does not state is that of the country. */
	static Object currency(TLObject document) {
		Object currency = document.tValueByName(CURRENCY);
		return currency == null ? "EUR" : currency;
	}

	static List<String> numbers(TLObject document) {
		if (document.tValueByName(INVOICE_NUMBER) instanceof String number) {
			return List.of(number);
		}
		return Payments.objects(document.tValueByName(NUMBERS)).stream()
			.filter(number -> number.tValueByName(PaymentMarks.LABEL) instanceof String label && CALLED_INVOICE.matcher(label.strip()).matches())
			.map(number -> (String) number.tValueByName(PaymentMarks.NUMBER)).filter(Objects::nonNull).toList();
	}

	static boolean isMethod(TLObject document, String name) {
		return document.tValueByName(METHOD) == TLModelUtil.resolveQualifiedName("scriniarius:PaymentMethod#" + name);
	}

	/** Whether the document says that it is to be paid. A receipt and a contract may have an amount, too. */
	static boolean isExpected(TLObject document) {
		return !isMethod(document, "alreadyPaid") && !Boolean.TRUE.equals(document.tValueByName(MARKED_PAID))
			&& (document.tValueByName(METHOD) != null || document.tValueByName(DUE_DATE) != null || !numbers(document).isEmpty());
	}

	/** What was paid for the invoice, or came in for the credit. */
	static InvoiceBalance balance(TLObject document) {
		long amount = cents(document.tValueByName(AMOUNT));
		List<Part> parts = Payments.ofInvoice(document).stream().filter(TLObject::tValid)
			.map(payment -> new Part(Days.of(payment.tValueByName(Payments.DATE)), paidBy(payment, document, amount))).toList();
		return new InvoiceBalance(amount, parts,
			Discount.of((Number) document.tValueByName(DISCOUNT_PERCENT), Days.of((Date) document.tValueByName(DISCOUNT_UNTIL))),
			cents(document.tValueByName(WAIVED)), Boolean.TRUE.equals(document.tValueByName(MARKED_PAID)));
	}

	private static long cents(Object amount) {
		// A language model may have read more decimals.
		return amount instanceof Number number ? Cents.round(number.doubleValue()) : 0;
	}

	/** The totals of a payment that settles the invoice, negative for a credit. */
	static List<Long> settling(TLObject document) {
		return balance(document).settling().stream().filter(cents -> cents.longValue() > 0).map(cents -> Long.valueOf(signed(document, cents.longValue()))).toList();
	}

	/** What a payment pays of the document: money that comes in pays a credit. */
	static long signed(TLObject document, long spent) {
		return isCredit(document) ? -spent : spent;
	}

	/** What the payment pays of the invoice: of one that is split and more than the invoice, the part in its dossiers. */
	private static long paidBy(TLObject payment, TLObject document, long amount) {
		long total = signed(document, Payments.total(payment));
		if (total <= amount || Payments.assigned(payment).size() < 2) {
			return total;
		}
		Set<TLObject> dossiers = Set.copyOf(Payments.objects(document.tValueByName(Payments.DOSSIERS)));
		long part = Payments.assigned(payment).stream()
			.filter(posting -> Payments.account(posting) != null && dossiers.contains(Payments.account(posting).tContainer())).mapToLong(Cents::ofPosting).sum();
		return part == 0 ? total : signed(document, part);
	}

}
