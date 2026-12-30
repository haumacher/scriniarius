/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Locale;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

import de.haumacher.scriniarius.bank.parser.ValueParsers;

/**
 * Checks that an IBAN is one, and that no other account of the area has it: a statement is booked on the account whose IBAN
 * it states.
 */
public class IbanCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject account, TLStructuredTypePart attribute) {
		// A change may be checked before the handler has brought it into this form.
		String iban = normalize(account.tValue(attribute));
		if (iban == null) {
			return null;
		}
		if (!ValueParsers.ibanValid(iban)) {
			return I18NConstants.ERROR_NO_IBAN__IBAN.fill(iban);
		}
		TLObject area = (TLObject) account.tValueByName(Payments.AREA);
		if (area != null) {
			TLObject stored = TLFormObjectBase.editedObject(account);
			for (TLObject other : BankRecords.withIban(area, iban)) {
				if (other != stored) {
					return I18NConstants.ERROR_IBAN_TAKEN__IBAN_ACCOUNT.fill(iban, other);
				}
			}
		}
		return null;
	}

	/** The IBAN in capitals without blanks, as the documents state it; <code>null</code> without one. */
	static String normalize(Object iban) {
		String result = iban == null ? "" : iban.toString().replaceAll("[\\s\\u00a0]+", "").toUpperCase(Locale.ROOT);
		return result.isEmpty() ? null : result;
	}

}
