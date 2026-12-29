/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Currency;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that a currency is the code of one, since the currencies of the accounts of a payment are compared by it.
 */
public class CurrencyCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		if (object.tValue(attribute) instanceof String code) {
			try {
				Currency.getInstance(code);
			} catch (IllegalArgumentException ex) {
				return I18NConstants.ERROR_NO_CURRENCY__CODE.fill(code);
			}
		}
		return null;
	}

}
