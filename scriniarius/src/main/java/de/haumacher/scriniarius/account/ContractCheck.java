/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks what must hold for a contract: it does not end before it begins, its amounts are above zero and have at most two
 * decimals, and no two of them begin on the same day. A loan has a remaining debt with its day and an interest rate, and the dossier
 * for its interest has an account that is neither a contract nor a bank account.
 */
public class ContractCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		return switch (attribute.getName()) {
			case Contracts.START, Contracts.END -> checkEnd(object);
			case Contracts.AMOUNT -> checkAmount(object.tValue(attribute));
			case Contracts.NUMBER, Contracts.PARTNER -> checkPartner(object);
			case Loans.REMAINING_DEBT, Loans.DEBT_DAY -> checkLoan(object);
			case Loans.INTEREST -> checkInterest(object);
			case Loans.INTEREST_RATE -> checkRate(object);
			case Contracts.FROM -> object.tContainer() == null ? null : checkDays(object.tContainer());
			default -> {
				ResKey problem = checkDays(object);
				yield problem == null ? checkRates(object) : problem;
			}
		};
	}

	private static ResKey checkLoan(TLObject contract) {
		Object debt = contract.tValueByName(Loans.REMAINING_DEBT);
		if (debt == null && contract.tValueByName(Loans.DEBT_DAY) == null) {
			return null;
		}
		if (!(debt instanceof Number amount) || contract.tValueByName(Loans.DEBT_DAY) == null) {
			return I18NConstants.ERROR_LOAN_DEBT_AND_DAY;
		}
		if (!Cents.isExact(amount.doubleValue())) {
			return I18NConstants.ERROR_NO_CENTS__AMOUNT.fill(amount);
		}
		return amount.doubleValue() <= 0 ? I18NConstants.ERROR_LOAN_DEBT : checkRates(contract);
	}

	/** The interest is calculated from the day of the debt on, so the first amount needs a rate. */
	private static ResKey checkRates(TLObject contract) {
		List<TLObject> steps = Contracts.steps(contract);
		return contract.tValueByName(Loans.REMAINING_DEBT) != null && !steps.isEmpty() && steps.get(0).tValueByName(Loans.INTEREST_RATE) == null ? I18NConstants.ERROR_LOAN_RATE : null;
	}

	private static ResKey checkRate(TLObject step) {
		if (!(step.tValueByName(Loans.INTEREST_RATE) instanceof Number rate)) {
			return step.tContainer() == null ? null : checkRates(step.tContainer());
		}
		return rate.doubleValue() < 0 || rate.doubleValue() > Loans.HIGHEST_RATE ? I18NConstants.ERROR_NO_RATE : null;
	}

	private static ResKey checkInterest(TLObject contract) {
		TLObject interest = (TLObject) contract.tValueByName(Loans.INTEREST);
		TLObject dossier = contract.tContainer();
		if (interest == null || dossier == null) {
			return null;
		}
		TLObject account = Payments.accountOf(interest);
		if (Contracts.contract(interest) != null || account != null && account.tValueByName(BankRecords.IBAN) != null) {
			return I18NConstants.ERROR_LOAN_INTEREST_PLACE__DOSSIER.fill(interest);
		}
		TLObject own = Payments.accountOf(dossier);
		return account != null && own != null && !Objects.equals(account.tValueByName(Payments.CURRENCY), own.tValueByName(Payments.CURRENCY)) ? I18NConstants.ERROR_CURRENCIES : null;
	}

	private static ResKey checkEnd(TLObject contract) {
		return contract.tValueByName(Contracts.START) instanceof Date start && contract.tValueByName(Contracts.END) instanceof Date end && end.before(start)
			? I18NConstants.ERROR_END_BEFORE_START
			: null;
	}

	/** By a short name alone, payments to somebody else would be booked on the contract. */
	private static ResKey checkPartner(TLObject contract) {
		TLObject partner = Contracts.partner(contract);
		String number = (String) contract.tValueByName(Contracts.NUMBER);
		return partner != null && (number == null || number.isBlank()) && PaymentMarks.names(partner).stream().map(PayeeNames::name).allMatch(PayeeNames::isShort)
			? I18NConstants.ERROR_PARTNER_NEEDS_NUMBER
			: null;
	}

	private static ResKey checkAmount(Object value) {
		if (!(value instanceof Number amount)) {
			// A missing amount is reported as every missing mandatory value.
			return null;
		}
		if (!Cents.isExact(amount.doubleValue())) {
			return I18NConstants.ERROR_NO_CENTS__AMOUNT.fill(amount);
		}
		return amount.doubleValue() > 0 ? null : I18NConstants.ERROR_CONTRACT_AMOUNT;
	}

	private static ResKey checkDays(TLObject contract) {
		List<TLObject> steps = Contracts.steps(contract);
		Set<Object> days = new HashSet<>();
		return steps.stream().map(step -> step.tValueByName(Contracts.FROM)).filter(day -> day != null).allMatch(days::add) ? null
			: I18NConstants.ERROR_SAME_DAY;
	}

}
