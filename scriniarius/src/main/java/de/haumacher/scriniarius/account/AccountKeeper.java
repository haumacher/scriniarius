/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.List;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps accounts and their payments together, whoever changes an account.
 *
 * <ul>
 * <li>An account that is deleted, e.g. with its dossier, takes its postings along. The payments become open. One that
 * was booked on no other account is deleted: nothing would be left of it.</li>
 * <li>An account that is taken out of its dossier is deleted: nobody could see it any more.</li>
 * <li>The currency of an account stays once something is booked on it.</li>
 * </ul>
 */
public class AccountKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject account, CommitActions commitActions) {
		if (account.tContainer() == null) {
			throw new TopLogicException(I18NConstants.ERROR_ACCOUNT_ALONE);
		}
	}

	@Override
	public Modification deleting(TLObject account, CommitActions commitActions) {
		List<TLObject> payments = Payments.ofAccount(account).stream().map(TLObject::tContainer).filter(x -> x != null).distinct().toList();
		if (payments.isEmpty()) {
			return Modification.NONE;
		}
		return () -> payments.stream().filter(TLObject::tValid).forEach(Payments::settle);
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (attribute.getName().equals(Payments.CURRENCY)) {
			if (!Payments.ofAccount(object).isEmpty()) {
				throw new TopLogicException(I18NConstants.ERROR_CURRENCY_FIXED__ACCOUNT.fill(object));
			}
		} else if (oldValue instanceof TLObject account && account.tValid() && account.tContainer() == null) {
			account.tDelete();
		}
	}

}
