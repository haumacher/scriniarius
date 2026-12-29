/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks what must hold for a contract: it does not end before it begins, its amounts are above zero and have at most two
 * decimals, and no two of them begin on the same day.
 */
public class ContractCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		return switch (attribute.getName()) {
			case Contracts.START, Contracts.END -> checkEnd(object);
			case Contracts.AMOUNT -> checkAmount(object.tValue(attribute));
			case Contracts.NUMBER, Contracts.PARTNER -> checkPartner(object);
			case Contracts.FROM -> object.tContainer() == null ? null : checkDays(object.tContainer());
			default -> checkDays(object);
		};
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
