/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.InvoiceBalance.Part;

/**
 * Functions for TL-Script about invoices and their payments: what is paid and what is open ({@link InvoiceBalance}), and
 * which invoice a payment may be for ({@link PaymentInvoices}).
 */
@ScriptPrefix("scriniarius")
public class InvoicePaymentFunctions extends TLScriptFunctions {

	/** What is known about the payment of a document. */
	private record State(String name, ResKey text, long rest, LocalDate day, InvoiceBalance balance) {

		boolean isOpen() {
			return OPEN.contains(name);
		}

	}

	private static final Set<String> OPEN = Set.of("open", "partlyPaid", "directDebit");

	/**
	 * Whether an invoice is paid. It follows from the payments that have it as their invoice.
	 *
	 * <p>
	 * A dictionary. <code>state</code> is <code>"open"</code>, <code>"directDebit"</code> if it will be debited,
	 * <code>"partlyPaid"</code>, <code>"paid"</code>, <code>"overpaid"</code> if more was paid than it asks for,
	 * <code>"alreadyPaid"</code> if the invoice itself says so, or <code>"markedPaid"</code> if a person has said so. A credit is
	 * <code>"refunded"</code> or <code>"partlyRefunded"</code> as soon as money has come in for it.
	 * <code>text</code> says it in the language of the user. <code>rest</code> is what is left to pay, <code>paid</code> what
	 * was paid, <code>date</code> the day of the last payment and <code>payments</code> are the payments.
	 * </p>
	 *
	 * <p>
	 * There is no answer for a document nobody has to pay: one without an amount, a credit nothing came in for yet, a
	 * duplicate, and one that names neither a due date, a number of the invoice nor how to pay.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Payment of an invoice")
	@SideEffectFree
	public static Map<String, Object> invoiceState(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity)) {
			return null;
		}
		State state = state(document);
		return state == null ? null : toMap(document, state);
	}

	private static Map<String, Object> toMap(TLObject document, State state) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("document", document);
		result.put("state", state.name());
		result.put("text", Resources.getInstance().getString(state.text()));
		result.put("amount", amount(state.balance().amount()));
		result.put("rest", amount(state.rest()));
		result.put("paid", amount(state.balance().paid()));
		result.put("currency", OpenInvoices.currency(document));
		result.put("due", document.tValueByName(OpenInvoices.DUE_DATE));
		result.put("date", Days.stored(state.day()));
		result.put("payments", Payments.ofInvoice(document));
		return result;
	}

	private static Double amount(long cents) {
		return Double.valueOf(Cents.toAmount(cents));
	}

	/** <code>null</code> for a document nobody has to pay. */
	private static State state(TLObject document) {
		// A duplicate keeps the payments it has.
		if (!OpenInvoices.isInvoice(document, (TLObject) document.tValueByName(Payments.AREA))
			&& (!(document.tValueByName(OpenInvoices.AMOUNT) instanceof Number amount && amount.doubleValue() > 0) || Payments.ofInvoice(document).isEmpty())) {
			return null;
		}
		InvoiceBalance balance = OpenInvoices.balance(document);
		if (OpenInvoices.isCredit(document)) {
			LocalDate last = balance.lastDay();
			// Nothing is to be done about it: it is no open invoice.
			return balance.paid() <= 0 ? null
				: balance.paid() >= balance.amount() ? new State("refunded", I18NConstants.INVOICE_REFUNDED__DAY.fill(Days.text(last)), 0, last, balance)
					: new State("partlyRefunded", I18NConstants.INVOICE_PARTLY_REFUNDED__REST.fill(money(document, balance.rest())), balance.rest(), last, balance);
		}
		if (balance.paid() > 0) {
			LocalDate day = balance.lastDay();
			if (balance.over() > 0) {
				return new State("overpaid", I18NConstants.INVOICE_OVERPAID__AMOUNT.fill(money(document, balance.over())), 0, day, balance);
			}
			return balance.isPaid() ? new State("paid", I18NConstants.INVOICE_PAID__DAY.fill(Days.text(day)), 0, day, balance)
				: new State("partlyPaid", I18NConstants.INVOICE_PARTLY_PAID__REST.fill(money(document, balance.rest())), balance.rest(), day, balance);
		}
		if (balance.marked()) {
			return new State("markedPaid", I18NConstants.INVOICE_MARKED_PAID, 0, null, balance);
		}
		if (OpenInvoices.isMethod(document, "alreadyPaid")) {
			return new State("alreadyPaid", I18NConstants.INVOICE_ALREADY_PAID, 0, null, balance);
		}
		if (OpenInvoices.isMethod(document, "directDebit")) {
			return new State("directDebit", I18NConstants.INVOICE_DEBITED, balance.rest(), null, balance);
		}
		return OpenInvoices.isExpected(document) ? new State("open", I18NConstants.INVOICE_OPEN, balance.rest(), null, balance) : null;
	}

	private static String money(TLObject document, long cents) {
		return Resources.getInstance().getString(BankProblems.money(cents)) + " " + OpenInvoices.currency(document);
	}

	/**
	 * The <code>text</code> of <code>scriniariusInvoiceState</code>, e.g. "Paid on Mar 3, 2026". Nothing for a document nobody
	 * has to pay. The value of <code>Document#paymentStatus</code>.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Payment of an invoice as text")
	@SideEffectFree
	public static String invoiceStatus(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity)) {
			return null;
		}
		State state = state(document);
		return state == null ? null : Resources.getInstance().getString(state.text());
	}

	/**
	 * The invoices of an area that are not paid, or not completely, those due first at the beginning. Those without a due date
	 * come last.
	 *
	 * <p>
	 * Each entry is the dictionary of <code>scriniariusInvoiceState</code>, with the invoice as <code>document</code>. Its
	 * <code>state</code> tells those somebody has to pay (<code>"open"</code>, <code>"partlyPaid"</code>) from those that will be
	 * debited (<code>"directDebit"</code>).
	 * </p>
	 *
	 * @param area
	 *        The area to look in. Without one, there are no invoices.
	 */
	@Label("Unpaid invoices of an area")
	@SideEffectFree
	public static List<Map<String, Object>> unpaidInvoices(@Mandatory TLObject area, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(area, usesSecurity)) {
			return List.of();
		}
		List<Map<String, Object>> result = new ArrayList<>();
		List<TLObject> documents = OpenInvoices.find(area, null, null);
		try (PreloadContext context = new PreloadContext()) {
			OpenInvoices.preload(context, documents);
			OpenInvoices.preloadPayments(context, documents);
			for (TLObject document : documents) {
				State state = state(document);
				if (state != null && state.isOpen() && document.tValueByName(Payments.AREA) == area && !BankFunctions.isHidden(document, usesSecurity)) {
					result.add(toMap(document, state));
				}
			}
		}
		result.sort(Comparator.comparing(entry -> (Date) entry.get("due"), Comparator.nullsLast(Comparator.naturalOrder())));
		return result;
	}

	/**
	 * Whether the due date of a document is something to do: somebody has to pay it, and it is not paid yet. An amount that is
	 * debited, or that was paid when the invoice was written, is nothing to do.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Whether a due date is to be observed")
	@SideEffectFree
	public static boolean isToBePaid(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity) || OpenInvoices.isMethod(document, "directDebit") || OpenInvoices.isMethod(document, "alreadyPaid")) {
			return false;
		}
		if (OpenInvoices.isCredit(document)) {
			return false;
		}
		// What has no amount may still have to be answered until that day.
		return !(document.tValueByName(OpenInvoices.AMOUNT) instanceof Number amount && amount.doubleValue() > 0) || !OpenInvoices.balance(document).isPaid();
	}

	/**
	 * The invoices an open payment may be for, if a person has to decide that, with the question about them.
	 *
	 * <p>
	 * A dictionary. <code>message</code> is the question, <code>differs</code> tells whether it is about another amount.
	 * <code>invoices</code> has a dictionary for each invoice: <code>invoice</code>, <code>because</code> - the name or the number
	 * it was recognized by -, <code>fits</code> - whether the amount is right -, <code>rest</code> - what would be left to pay,
	 * negative if more was paid -, and <code>text</code>, which says so. There is no answer if nothing is to be decided.
	 * </p>
	 *
	 * <p>
	 * The answers are <code>scriniariusPayInvoice</code> and <code>scriniariusRejectInvoice</code>.
	 * </p>
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Invoices a payment may be for")
	@SideEffectFree
	public static Map<String, Object> paymentInvoices(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(payment, usesSecurity) || !AutomaticAssignment.isWaiting(payment)) {
			return null;
		}
		InvoiceMatching.Decision<TLObject> decision = PaymentQuestions.ofInvoices(payment);
		if (decision == null) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("message", PaymentQuestions.question(decision));
		result.put("differs", Boolean.valueOf(PaymentQuestions.isDifferent(decision)));
		result.put("invoices", decision.candidates().stream().filter(candidate -> !BankFunctions.isHidden(candidate.invoice(), usesSecurity))
			.map(candidate -> toMap(payment, candidate)).toList());
		return result;
	}

	private static Map<String, Object> toMap(TLObject payment, InvoiceMatching.Candidate<TLObject> candidate) {
		TLObject invoice = candidate.invoice();
		long left = candidate.fits() ? 0 : left(payment, invoice);
		String asked = money(invoice, OpenInvoices.balance(invoice).amount());
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("invoice", invoice);
		result.put("because", PaymentInvoices.reason(candidate));
		result.put("fits", Boolean.valueOf(candidate.fits()));
		result.put("rest", amount(left));
		result.put("text", left == 0 ? I18NConstants.INVOICE_FITS__AMOUNT.fill(asked)
			: left > 0 ? I18NConstants.INVOICE_LESS__AMOUNT_REST.fill(asked, money(invoice, left))
				: I18NConstants.INVOICE_MORE__AMOUNT_OVER.fill(asked, money(invoice, -left)));
		return result;
	}

	/** What is left to pay after the payment, negative if it is more than is asked for. What was waived is not deducted. */
	private static long left(TLObject payment, TLObject invoice) {
		InvoiceBalance balance = OpenInvoices.balance(invoice);
		if (payment.tValueByName(Payments.INVOICE) != invoice) {
			balance = balance.with(new Part(Days.of(payment.tValueByName(Payments.DATE)), OpenInvoices.signed(invoice, Payments.total(payment))));
		}
		return balance.isPaid() && balance.over() == 0 && balance.waived() == 0 && !balance.marked() ? 0 : balance.amount() - balance.paid();
	}

	/**
	 * What is left to pay of an invoice if the payment is for it, whatever was waived before. Nothing is left if it is less by
	 * the discount and in time. A negative amount was paid too much.
	 *
	 * @param payment
	 *        The payment, whether it has the invoice already or not.
	 * @param invoice
	 *        The invoice.
	 */
	@Label("Rest of an invoice after a payment")
	@SideEffectFree
	public static Double restAfterPayment(@Mandatory TLObject payment, @Mandatory TLObject invoice, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(payment, usesSecurity) || BankFunctions.isHidden(invoice, usesSecurity) ? null : amount(left(payment, invoice));
	}

	/**
	 * The dossier whose account has paid an invoice last that was not paid from a bank account: the one to suggest for paying
	 * the next one in cash.
	 *
	 * <p>
	 * It is taken from the payments. Nothing says of an account that it is the cash. There is no answer if there is no such
	 * payment in the area of the invoice yet, in its currency.
	 * </p>
	 *
	 * @param document
	 *        The invoice to pay.
	 */
	@Label("Account that has paid an invoice in cash last")
	@SideEffectFree
	public static TLObject lastCashAccount(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity)) {
			return null;
		}
		TLObject area = (TLObject) document.tValueByName(Payments.AREA);
		return area == null ? null : Payments.lastSpending(area, OpenInvoices.currency(document))
			.map(TLObject::tContainer).filter(dossier -> !BankFunctions.isHidden(dossier, usesSecurity)).orElse(null);
	}

	/**
	 * Why a payment with an invoice is not booked, and where it could be.
	 *
	 * <p>
	 * A dictionary: <code>invoice</code>, <code>message</code> with the reason, <code>book</code> with the dossiers of the invoice
	 * on whose account it can be booked, and <code>create</code> with its dossiers that could get an account, if none has one.
	 * There is no answer for a payment that is assigned or has no invoice.
	 * </p>
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Where a payment with an invoice can be booked")
	@SideEffectFree
	public static Map<String, Object> invoicePlace(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(payment, usesSecurity)) {
			return null;
		}
		Place place = place(payment);
		if (place == null) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("invoice", place.invoice());
		result.put("message", place.message());
		result.put("book", place.book());
		result.put("create", place.create());
		return result;
	}

	/** Where a payment with an invoice can be booked. */
	record Place(TLObject invoice, ResKey message, List<TLObject> book, List<TLObject> create) {
		// Pure value.
	}

	static Place place(TLObject payment) {
		TLObject invoice = (TLObject) payment.tValueByName(Payments.INVOICE);
		if (invoice == null || !Payments.assigned(payment).isEmpty() || Payments.open(payment) == 0) {
			return null;
		}
		String label = MetaLabelProvider.INSTANCE.getLabel(invoice);
		List<TLObject> dossiers = PaymentMarkFunctions.byPath(Payments.objects(invoice.tValueByName(Payments.DOSSIERS)));
		List<TLObject> book = PaymentMarkFunctions.byPath(PaymentInvoices.dossiers(payment, invoice));
		List<TLObject> create = book.isEmpty() ? dossiers.stream().filter(dossier -> Payments.accountOf(dossier) == null).toList() : List.of();
		ResKey message = dossiers.isEmpty() ? I18NConstants.INVOICE_NOT_FILED__INVOICE.fill(label)
			: book.isEmpty() ? I18NConstants.INVOICE_WITHOUT_ACCOUNT__INVOICE_DOSSIERS.fill(label, names(dossiers))
				: book.size() == 1 ? I18NConstants.INVOICE_IN__INVOICE_DOSSIERS.fill(label, names(book))
					: I18NConstants.INVOICE_SEVERAL_ACCOUNTS__INVOICE_DOSSIERS.fill(label, names(book));
		return new Place(invoice, message, book, create);
	}

	private static String names(List<TLObject> dossiers) {
		return dossiers.stream().map(MetaLabelProvider.INSTANCE::getLabel).collect(Collectors.joining(", "));
	}

	/**
	 * What becomes of payments when documents leave dossiers: how many are booked there and have no account then. They are
	 * open again.
	 *
	 * @param documents
	 *        The documents, before they are changed.
	 * @param leaving
	 *        The dossiers they leave.
	 * @param entering
	 *        The dossiers they enter at the same time.
	 */
	@Label("Payments that are open when their invoice leaves a dossier")
	@SideEffectFree
	public static double paymentsOpened(@Mandatory Collection<TLObject> documents, @Mandatory Collection<TLObject> leaving,
		Collection<TLObject> entering, @UsesSecurity boolean usesSecurity) {
		return documents.stream().distinct().filter(document -> !BankFunctions.isHidden(document, usesSecurity)).flatMap(document -> {
			List<TLObject> before = Payments.objects(document.tValueByName(Payments.DOSSIERS));
			List<TLObject> after = new ArrayList<>(before);
			after.removeAll(leaving);
			if (entering != null) {
				after.addAll(entering);
			}
			return Payments.ofInvoice(document).stream().filter(payment -> Payments.opensWith(payment, before, after));
		}).count();
	}

}
