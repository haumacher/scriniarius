/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;
import java.util.List;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that the accounts of a payment are of its area and have the same currency.
 *
 * <p>
 * It is a check of the postings of a payment and of the account of a posting: a commit checks the object that has
 * changed only, which is the one or the other.
 * </p>
 */
public class PostingCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		boolean ofPayment = object.tValue(attribute) instanceof Collection<?>;
		TLObject payment = ofPayment ? object : object.tContainer();
		if (payment == null) {
			return null;
		}
		Object area = payment.tValueByName(Payments.AREA);
		List<TLObject> accounts = Payments.postings(payment).stream().map(Payments::account).filter(x -> x != null).toList();
		for (TLObject account : accounts) {
			Object other = account.tValueByName(Payments.AREA);
			// What has no area yet is reported for the missing area.
			if (area != null && other != null && other != area) {
				return de.haumacher.scriniarius.area.I18NConstants.ERROR_OTHER_AREA__OBJECT.fill(account);
			}
		}
		if (accounts.stream().map(account -> account.tValueByName(Payments.CURRENCY)).distinct().count() > 1) {
			return I18NConstants.ERROR_CURRENCIES;
		}
		return null;
	}

}
