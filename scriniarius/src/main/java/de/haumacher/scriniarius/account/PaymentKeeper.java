/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps the state of a payment and the place of its invoice right, whoever changes the payment, one of its postings or
 * the dossiers of the invoice: a form, a file manager, the filing or a script of the assistant. The rules are in
 * {@link Payments#settle(TLObject)}.
 */
public class PaymentKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject object, CommitActions commitActions) {
		if (Payments.isPayment(object)) {
			// One without postings is refused, since they are mandatory.
			if (!Payments.postings(object).isEmpty()) {
				Payments.settle(object);
			}
		} else if (object.tContainer() == null) {
			throw new TopLogicException(I18NConstants.ERROR_POSTING_ALONE);
		}
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (attribute.getName().equals(Payments.DOSSIERS)) {
			Payments.ofInvoice(object).forEach(Payments::settle);
			return;
		}
		if (attribute.getName().equals(Payments.POSTINGS)) {
			for (Object element : (Collection<?>) oldValue) {
				TLObject posting = (TLObject) element;
				// It would still count for its account, but nobody could see why.
				if (posting.tValid() && posting.tContainer() == null) {
					posting.tDelete();
				}
			}
		}
		TLObject payment = Payments.isPayment(object) ? object : object.tContainer();
		// Another handler may have deleted it since.
		if (payment != null && payment.tValid()) {
			Payments.settle(payment);
		}
	}

}
