/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.ContractMatching.Contract;
import de.haumacher.scriniarius.account.ContractMatching.Decision;
import de.haumacher.scriniarius.account.ContractMatching.Kind;
import de.haumacher.scriniarius.account.ExpectedPayments.Difference;

/**
 * Functions for TL-Script that say what a person is asked about payments and contracts: how a payment for several contracts is to
 * be split ({@link ContractMatching}), and whether another amount than expected is a new one ({@link ContractPayments#differing}).
 *
 * <p>
 * The answers are scripts, see <code>scriniarius.contracts.config.xml</code>.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class PaymentContractFunctions extends TLScriptFunctions {

	/**
	 * The contracts an open payment may be for, if a person has to decide how it is to be split over them.
	 *
	 * <p>
	 * A dictionary. <code>message</code> is the question. <code>contracts</code> has a dictionary for each contract that expects a
	 * payment around that day: <code>dossier</code>, <code>date</code> and <code>amount</code> of what it expects,
	 * <code>named</code> - whether the payment names its number -, and <code>text</code>, which says so. <code>expected</code> is
	 * what they expect together, <code>difference</code> how much more was paid, negative for less, and <code>summary</code> says
	 * that in the language of the user. If the payment is for one of these contracts and not for all, <code>choices</code> has their
	 * dossiers. There is no answer if nothing is to be decided.
	 * </p>
	 *
	 * <p>
	 * The answer is <code>scriniariusSplitPayment</code>, or <code>scriniariusAssignPayment</code> for a single one.
	 * </p>
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Contracts a payment may be for")
	@SideEffectFree
	public static Map<String, Object> paymentContracts(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(payment, usesSecurity) || !AutomaticAssignment.isWaiting(payment)) {
			return null;
		}
		Decision<TLObject> decision = PaymentQuestions.ofContracts(payment);
		if (decision == null) {
			return null;
		}
		long paid = Payments.open(payment);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("message", question(decision));
		result.put("contracts", decision.contracts().stream().map(contract -> toMap(contract, decision.kind() == Kind.UNNAMED)).toList());
		result.put("choices", choices(decision));
		result.put("expected", amount(decision.expected()));
		result.put("difference", amount(paid - decision.expected()));
		result.put("summary", choices(decision).isEmpty() ? compared(paid, decision) : null);
		return result;
	}

	private static Map<String, Object> toMap(Contract<TLObject> contract, boolean isNamedOnly) {
		String amount = money(contract.due().cents(), contract.object());
		String day = Days.text(contract.due().day());
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dossier", contract.object());
		result.put("date", Days.stored(contract.due().day()));
		result.put("amount", amount(contract.due().cents()));
		result.put("named", Boolean.valueOf(contract.isNamed()));
		result.put("text", isNamedOnly && !contract.isNamed() ? I18NConstants.EXPECTED_UNNAMED__AMOUNT_DAY.fill(amount, day)
			: I18NConstants.EXPECTED_ON__AMOUNT_DAY.fill(amount, day));
		return result;
	}

	private static ResKey question(Decision<TLObject> decision) {
		return switch (decision.kind()) {
			case FITS -> decision.contracts().size() == 1 ? I18NConstants.ASK_CONTRACT_FITS : I18NConstants.ASK_CONTRACTS_FIT;
			case UNNAMED -> I18NConstants.ASK_CONTRACT_UNNAMED;
			case ONE_OF -> I18NConstants.ASK_WHICH_CONTRACT;
			case SEVERAL -> I18NConstants.ASK_CONTRACTS_SEVERAL;
			default -> I18NConstants.ASK_CONTRACTS_DIFFER;
		};
	}

	private static ResKey compared(long paid, Decision<TLObject> decision) {
		TLObject dossier = decision.contracts().get(0).object();
		long over = paid - decision.expected();
		String expected = money(decision.expected(), dossier);
		String spent = money(paid, dossier);
		return over == 0 ? null : over > 0 ? I18NConstants.CONTRACTS_MORE__EXPECTED_PAID_OVER.fill(expected, spent, money(over, dossier))
			: I18NConstants.CONTRACTS_LESS__EXPECTED_PAID_REST.fill(expected, spent, money(-over, dossier));
	}

	/** What the list of open items says about it. */
	static ResKey summary(TLObject payment, Decision<TLObject> decision) {
		if (decision.kind() != Kind.DIFFERS) {
			return question(decision);
		}
		TLObject dossier = decision.contracts().get(0).object();
		long over = Payments.open(payment) - decision.expected();
		return over > 0 ? I18NConstants.CONTRACTS_MORE__OVER.fill(money(over, dossier)) : I18NConstants.CONTRACTS_LESS__REST.fill(money(-over, dossier));
	}

	/** The dossiers one of which is right, if the payment is not to be split. */
	static List<TLObject> choices(Decision<TLObject> decision) {
		return decision.kind() == Kind.ONE_OF ? decision.contracts().stream().map(Contract::object).toList() : List.of();
	}

	/**
	 * That a contract was paid with another amount than it expects.
	 *
	 * <p>
	 * A dictionary with the <code>dossier</code> of the contract, the <code>payment</code>, its <code>date</code> and its
	 * <code>amount</code>, with the day <code>due</code> on which the contract expected it and the amount <code>expected</code>, the
	 * <code>currency</code>, and <code>text</code>, which says so. <code>onlyOnce</code> tells whether a person has said that the
	 * amount is another one only this time. There is no answer if nothing differs.
	 * </p>
	 *
	 * <p>
	 * The answers are <code>scriniariusTakeNewAmount</code> and <code>scriniariusKeepAmount</code>.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier of the contract.
	 * @param payment
	 *        The payment. Without one, the one that is asked about: the first of the last half year, or of the last two years with
	 *        a yearly contract, that nobody has answered yet.
	 */
	@Label("Other amount than a contract expects")
	@SideEffectFree
	public static Map<String, Object> contractDifference(@Mandatory TLObject dossier, TLObject payment, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || Contracts.contract(dossier) == null) {
			return null;
		}
		Difference<TLObject> difference = payment == null ? ContractPayments.differing(Contracts.area(dossier), Days.of(new Date())).get(dossier)
			: ContractPayments.of(dossier, Days.of(new Date())).differing().stream().filter(other -> other.payment() == payment).findFirst().orElse(null);
		if (difference == null) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dossier", dossier);
		result.put("payment", difference.payment());
		result.put("date", difference.payment().tValueByName(Payments.DATE));
		result.put("amount", amount(difference.cents()));
		result.put("due", Days.stored(difference.due().day()));
		result.put("expected", amount(difference.due().cents()));
		result.put("currency", currency(dossier));
		result.put("onlyOnce", Boolean.valueOf(ContractPayments.isOnlyOnce(difference.payment(), dossier)));
		LocalDate day = Days.of(difference.payment().tValueByName(Payments.DATE));
		String paid = money(difference.cents(), dossier);
		String expected = money(difference.due().cents(), dossier);
		result.put("text", difference.due().day().equals(day) ? I18NConstants.AMOUNT_DIFFERS__DAY_PAID_EXPECTED.fill(Days.text(day), paid, expected)
			: I18NConstants.AMOUNT_DIFFERS__DAY_PAID_DUE_EXPECTED.fill(Days.text(day), paid, Days.text(difference.due().day()), expected));
		return result;
	}

	private static Double amount(long cents) {
		return Double.valueOf(Cents.toAmount(cents));
	}

	/** An amount in the currency of the contract. */
	static String money(long cents, TLObject dossier) {
		return Resources.getInstance().getString(BankProblems.money(cents)) + " " + currency(dossier);
	}

	private static Object currency(TLObject dossier) {
		return Payments.accountOf(dossier).tValueByName(Payments.CURRENCY);
	}

}
