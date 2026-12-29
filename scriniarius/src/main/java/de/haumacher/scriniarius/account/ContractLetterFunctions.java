/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.ContractLetters.Change;
import de.haumacher.scriniarius.account.ContractLetters.Letter;
import de.haumacher.scriniarius.account.ContractLetters.Missing;
import de.haumacher.scriniarius.account.ContractPayments.Advance;
import de.haumacher.scriniarius.account.LoanSheet.Statement;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;

/**
 * Functions for TL-Script that say what documents tell about contracts ({@link ContractDocuments}): one that is not entered, one
 * that changes, and what was paid in advance for a bill.
 *
 * <p>
 * The answers are scripts, see <code>scriniarius.contracts.config.xml</code>.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class ContractLetterFunctions extends TLScriptFunctions {

	/** How the number of a contract is called on a document read before it had a place of its own. */
	private static final Pattern CALLED_CONTRACT =
		Pattern.compile("^(vertrags?|versicherungs(schein)?|policen?|contract|policy)[-. ]*(konto)?[-. ]*(nr|no|nummer|number)\\b.*|^(vertrag|police|contract|policy)$", Pattern.CASE_INSENSITIVE);

	/**
	 * The contract a document is about, to be entered.
	 *
	 * <p>
	 * A dictionary with the name of the <code>partner</code>, the <code>number</code>, the <code>amount</code> in
	 * <code>currency</code>, the <code>interval</code>, the <code>date</code> of the first payment, the <code>end</code>, and the
	 * <code>name</code> and the <code>parent</code> of the dossier. What the document does not say is missing. The first payment is
	 * the earliest open one with this amount to the partner, if it is before the day the document states.
	 * If the document is the statement of a loan, <code>debt</code> is what is owed on the day <code>debtDay</code>.
	 * <code>documents</code> are all letters about this contract, the newest first. <code>asked</code> tells whether it is an open
	 * item. If there is such a contract already, <code>contract</code> is its dossier.
	 * </p>
	 *
	 * <p>
	 * The answers are <code>scriniariusCreateContract</code> with this document, and <code>scriniariusNoContract</code>.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Contract a document is about")
	@SideEffectFree
	public static Map<String, Object> letterContract(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		TLObject area = BankFunctions.isHidden(document, usesSecurity) ? null : (TLObject) document.tValueByName(Payments.AREA);
		if (area == null) {
			return null;
		}
		ContractDocuments.Found found = ContractDocuments.of(area);
		Missing<TLObject> missing = found.missingOf(document);
		Letter<TLObject> letter = missing == null ? ContractDocuments.letter(document) : missing.letter();
		TLObject source = letter.document();
		String number = missing != null && missing.number() != null ? missing.number() : letter.number() != null ? letter.number() : number(source);
		// A document that was read before letters were looked at has only the amount to pay.
		Long cents = letter.cents() != null ? letter.cents()
			: source.tValueByName(OpenInvoices.AMOUNT) instanceof Number amount && amount.doubleValue() > 0 && !OpenInvoices.isCredit(source)
				? Long.valueOf(Cents.round(amount.doubleValue())) : null;
		TLObject correspondent = letter.partner();
		String partner = correspondent == null ? null : PaymentMarks.names(correspondent).get(0);
		LocalDate stated = letter.from();
		LocalDate paid = cents == null ? null
			: ContractFunctions.first(area, cents.longValue(), partner, number).map(payment -> Days.of(payment.tValueByName(Payments.DATE))).orElse(null);
		LocalDate from = stated == null ? paid : paid == null || stated.isBefore(paid) ? stated : paid;

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("partner", partner);
		result.put("number", number);
		result.put("amount", cents == null ? null : amount(cents.longValue()));
		result.put("currency", OpenInvoices.currency(source));
		result.put("interval", letter.interval() == null ? null : interval(letter.interval()));
		result.put("date", Days.stored(from == null ? letter.day() : from));
		Statement<TLObject> statement = Loans.statement(source);
		result.put("debt", statement == null ? null : amount(statement.debt()));
		result.put("debtDay", statement == null ? null : Days.stored(statement.to()));
		result.put("end", Days.stored(missing == null ? letter.end() : missing.end()));
		result.put("name", ContractFunctions.contractName(partner, number));
		result.put("parent", Payments.objects(document.tValueByName(Payments.DOSSIERS)).stream().filter(dossier -> Contracts.contract(dossier) == null)
			.filter(dossier -> !BankFunctions.isHidden(dossier, usesSecurity)).findFirst().orElse(null));
		result.put("documents", visible(missing == null ? List.of(document) : missing.letters(), usesSecurity));
		result.put("asked", Boolean.valueOf(missing != null));
		result.put("contract", missing != null ? null : contract(found, document, correspondent, number));
		return result;
	}

	private static TLObject contract(ContractDocuments.Found found, TLObject document, TLObject partner, String number) {
		TLObject result = found.letters().contract(document);
		if (result != null || partner == null) {
			return result;
		}
		String wanted = ContractLetters.plain(number);
		return Contracts.ofPartner(partner).stream()
			.filter(dossier -> Objects.equals(wanted, ContractLetters.plain((String) Contracts.contract(dossier).tValueByName(Contracts.NUMBER)))).findFirst().orElse(null);
	}

	private static String number(TLObject document) {
		return Payments.objects(document.tValueByName("numbers")).stream()
			.filter(number -> number.tValueByName(PaymentMarks.LABEL) instanceof String label && CALLED_CONTRACT.matcher(label.strip()).matches())
			.map(number -> (String) number.tValueByName(PaymentMarks.NUMBER)).filter(Objects::nonNull).findFirst().orElse(null);
	}

	private static List<TLObject> visible(List<TLObject> documents, boolean usesSecurity) {
		return documents.stream().filter(document -> !BankFunctions.isHidden(document, usesSecurity)).toList();
	}

	/** What the list of open items says about a contract that is not entered. */
	static String summary(Missing<TLObject> missing) {
		Letter<TLObject> letter = missing.letter();
		String amount = string(BankProblems.money(letter.cents().longValue())) + " " + OpenInvoices.currency(letter.document());
		return Stream.of(string(ContractFunctions.interval(letter.interval()).fill(amount)), missing.number(), (String) letter.document().tValueByName("name"))
			.filter(Objects::nonNull).collect(Collectors.joining(" \u00b7 "));
	}

	/**
	 * What letters say about a contract that is entered differently: another amount from a day on, or its end.
	 *
	 * <p>
	 * A dictionary. With a new amount, <code>amount</code> and <code>interval</code> say what is to be paid from the day
	 * <code>due</code> on, and <code>expected</code> what the contract expects on that day by now. <code>end</code> is the new last
	 * day, if there is one. <code>documents</code> are the letters that say so, <code>currency</code> is that of the contract, and
	 * <code>text</code> says all in the language of the user. If the contract was paid with the new amount already,
	 * <code>payment</code> is the first of these payments. There is no answer if the letters say nothing new.
	 * </p>
	 *
	 * <p>
	 * The answers are <code>scriniariusTakeContractChange</code> and <code>scriniariusKeepContract</code>.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier of the contract.
	 */
	@Label("Change of a contract")
	@SideEffectFree
	public static Map<String, Object> contractChange(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || Contracts.contract(dossier) == null || Contracts.area(dossier) == null) {
			return null;
		}
		Change<TLObject> change = ContractDocuments.of(Contracts.area(dossier)).changes().get(dossier);
		if (change == null) {
			return null;
		}
		TLObject payment = payment(dossier, change);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dossier", dossier);
		result.put("due", change.due() == null ? null : Days.stored(change.due().day()));
		result.put("amount", change.due() == null ? null : amount(change.due().cents()));
		result.put("interval", change.due() == null ? null : interval(change.due().interval()));
		result.put("expected", change.due() == null ? null : amount(change.planned().cents()));
		result.put("end", Days.stored(change.end()));
		result.put("currency", Payments.accountOf(dossier).tValueByName(Payments.CURRENCY));
		result.put("documents", visible(change.letters(), usesSecurity));
		result.put("payment", payment);
		result.put("text", text(dossier, change));
		return result;
	}

	/** The payment a person would be asked about without the letter, if it has the amount of the letter. */
	private static TLObject payment(TLObject dossier, Change<TLObject> change) {
		if (change.due() == null) {
			return null;
		}
		ExpectedPayments.Difference<TLObject> difference = ContractPayments.differing(Contracts.area(dossier), Days.of(new Date())).get(dossier);
		return difference != null && difference.cents() == change.due().cents() && !difference.due().day().isBefore(change.due().day()) ? difference.payment() : null;
	}

	static String text(TLObject dossier, Change<TLObject> change) {
		List<ResKey> parts = new ArrayList<>();
		if (change.due() != null) {
			parts.add(I18NConstants.CONTRACT_NEW_AMOUNT__DAY_AMOUNT_PLANNED.fill(Days.text(change.due().day()), money(dossier, change.due()), money(dossier, change.planned())));
		}
		if (change.end() != null) {
			parts.add(I18NConstants.CONTRACT_NEW_END__DAY.fill(Days.text(change.end())));
		}
		TLObject payment = payment(dossier, change);
		if (payment != null) {
			parts.add(I18NConstants.CONTRACT_PAID_ALREADY__DAY_AMOUNT.fill(Days.text(Days.of(payment.tValueByName(Payments.DATE))),
				PaymentContractFunctions.money(change.due().cents(), dossier)));
		}
		return parts.stream().map(ContractLetterFunctions::string).collect(Collectors.joining(" "));
	}

	private static String money(TLObject dossier, PaymentPlan.Due due) {
		return string(ContractFunctions.interval(due.interval()).fill(PaymentContractFunctions.money(due.cents(), dossier)));
	}

	/**
	 * What was paid in advance for a bill, according to the account of its contract.
	 *
	 * <p>
	 * A dictionary. <code>dossier</code> is that of the contract, <code>amount</code> what the bill deducts, <code>paid</code> what was
	 * paid on the contract in the period of the bill, <code>agrees</code> whether that is the same, <code>known</code> whether
	 * statements tell of all payments of that time, and <code>asked</code> whether it is an open item. <code>text</code> says it in
	 * the language of the user. There is no answer if the document deducts nothing, has no period, or does not lie in the dossier
	 * of a contract with its sender.
	 * </p>
	 *
	 * <p>
	 * The answer to an open item is <code>scriniariusSettleBill</code>.
	 * </p>
	 *
	 * @param document
	 *        The bill.
	 */
	@Label("Advance payments for a bill")
	@SideEffectFree
	public static Map<String, Object> billAdvances(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		Advance advance = BankFunctions.isHidden(document, usesSecurity) || document.tValueByName(Payments.AREA) == null ? null : ContractDocuments.advance(document);
		if (advance == null) {
			return null;
		}
		TLObject dossier = advance.bill().dossier();
		String stated = PaymentContractFunctions.money(advance.bill().cents(), dossier);
		String paid = PaymentContractFunctions.money(advance.paid(), dossier);
		String difference = PaymentContractFunctions.money(Math.abs(advance.paid() - advance.bill().cents()), dossier);
		List<ResKey> text = new ArrayList<>();
		text.add(advance.agrees() ? I18NConstants.ADVANCE_AGREES__AMOUNT.fill(stated)
			: advance.paid() < advance.bill().cents() ? I18NConstants.ADVANCE_LESS__AMOUNT_PAID_REST.fill(stated, paid, difference)
				: I18NConstants.ADVANCE_MORE__AMOUNT_PAID_OVER.fill(stated, paid, difference));
		if (!advance.agrees() && !advance.isKnown()) {
			text.add(I18NConstants.ADVANCE_WAITING__PERIOD.fill(document.tValueByName("period")));
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dossier", dossier);
		result.put("amount", amount(advance.bill().cents()));
		result.put("paid", amount(advance.paid()));
		result.put("agrees", Boolean.valueOf(advance.agrees()));
		result.put("known", Boolean.valueOf(advance.isKnown()));
		result.put("asked", Boolean.valueOf(ContractDocuments.differing((TLObject) document.tValueByName(Payments.AREA)).containsKey(document)));
		result.put("text", text.stream().map(ContractLetterFunctions::string).collect(Collectors.joining(" ")));
		return result;
	}

	private static Object interval(Interval interval) {
		return TLModelUtil.resolveQualifiedName("scriniarius:PaymentInterval#" + interval.modelName());
	}

	private static Double amount(long cents) {
		return Double.valueOf(Cents.toAmount(cents));
	}

	private static String string(ResKey text) {
		return Resources.getInstance().getString(text);
	}

}
