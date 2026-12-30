/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * What a mark says about the purpose is a text or a regular expression, and the mark asks for something: with nothing but what must
 * not be there, it would fit almost every payment.
 */
public class MarkCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject mark, TLStructuredTypePart attribute) {
		Object text = mark.tValue(attribute);
		if (PurposeRule.of(text) == null) {
			return null;
		}
		ResKey problem = PurposeRule.problem(text);
		return problem != null ? problem : PaymentMarks.asksForNothing(mark) ? I18NConstants.ERROR_MARK_FITS_ALL : null;
	}

}
