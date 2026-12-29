/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that an amount has at most two decimals.
 */
public class AmountCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		if (object.tValue(attribute) instanceof Number amount && !Cents.isExact(amount.doubleValue())) {
			return I18NConstants.ERROR_NO_CENTS__AMOUNT.fill(amount);
		}
		return null;
	}

}
