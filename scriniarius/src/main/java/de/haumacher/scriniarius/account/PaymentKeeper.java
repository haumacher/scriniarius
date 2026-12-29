/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps the state of a payment and the place of its invoice right, whoever changes the payment, one of its postings or
 * the dossiers of the invoice: a form, a file manager, the filing or a script of the assistant. The rules are in
 * {@link Payments#settle(TLObject)}. What a bank states about an account stays as it is stated, see {@link Transfers}.
 * An open payment whose account is known by a mark is assigned to it, see {@link AutomaticAssignment}.
 */
public class PaymentKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject object, CommitActions commitActions) {
		if (Payments.isPayment(object)) {
			// One without postings is refused, since they are mandatory.
			if (!Payments.postings(object).isEmpty()) {
				Transfers.reserve(object);
				Transfers.join(object, true, commitActions);
				Payments.settle(object);
				if (object.tValid()) {
					AutomaticAssignment.remember(object);
					if (object.tValueByName(Payments.INVOICE) == null) {
						AutomaticAssignment.compare(object, commitActions);
					} else {
						AutomaticAssignment.invoiceChosen(object, null, commitActions);
					}
				}
			}
		} else if (object.tContainer() == null) {
			throw new TopLogicException(I18NConstants.ERROR_POSTING_ALONE);
		}
	}

	@Override
	public Modification deleting(TLObject object, CommitActions commitActions) {
		return Payments.isPayment(object) ? Modification.NONE : Transfers.keepLine(object);
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (!object.tValid()) {
			// Another handler has deleted it since, e.g. as the other half of a transfer.
			return;
		}
		if (attribute.getName().equals(Payments.DOSSIERS)) {
			for (TLObject payment : Payments.ofInvoice(object)) {
				if (!payment.tValid()) {
					// It was the other half of a transfer.
					continue;
				}
				boolean wasAssigned = !Payments.assigned(payment).isEmpty();
				Payments.settle(payment);
				// The document can be filed whatever its payments are.
				Transfers.join(payment, false, commitActions);
				if (payment.tValid()) {
					AutomaticAssignment.followed(payment, wasAssigned, commitActions);
				}
			}
			return;
		}
		if (oldValue instanceof TLObject former && !former.tValid()) {
			// It is handled where that was deleted.
			if (!Payments.isPayment(object)) {
				return;
			}
		} else if (oldValue != null && !Payments.isPayment(object) && Transfers.isStated(object)) {
			throw new TopLogicException(I18NConstants.ERROR_STATED__ACCOUNT.fill(attribute.getName().equals(Payments.ACCOUNT) ? oldValue : Payments.account(object)));
		}
		if (attribute.getName().equals(BankRecords.PAYEE) || attribute.getName().equals(BankRecords.PURPOSE)) {
			AutomaticAssignment.compare(object, commitActions);
			return;
		}
		TLObject payment = Payments.isPayment(object) ? object : object.tContainer();
		if (payment != null && payment.tValid()) {
			Loans.checkInterest(payment);
		}
		if (attribute.getName().equals(Payments.POSTINGS)) {
			for (Object element : (Collection<?>) oldValue) {
				TLObject posting = (TLObject) element;
				// It would still count for its account, but nobody could see why.
				if (posting.tValid() && posting.tContainer() == null) {
					if (Transfers.isStated(posting) && Portfolios.isOfSecurity(posting)) {
						// What a settlement states goes with its document only.
						throw Settlements.refused(BankRecords.sources(posting).get(0));
					}
					if (Transfers.isStated(posting)) {
						Transfers.separate(posting, payment);
					} else {
						posting.tDelete();
					}
				}
			}
		}
		if (attribute.getName().equals(Payments.INVOICE) && oldValue instanceof TLObject invoice && !invoice.tValid()) {
			// The invoice was deleted. The payment stays as it is, so that it gets the invoice back when that is restored.
			return;
		}
		// Another handler may have deleted it since.
		if (payment != null && payment.tValid()) {
			Settlements.check(payment);
			Transfers.reserve(payment);
			Transfers.join(payment, true, commitActions);
			Payments.settle(payment);
			if (payment.tValid()) {
				AutomaticAssignment.remember(payment);
				if (attribute.getName().equals(Payments.INVOICE)) {
					AutomaticAssignment.invoiceChosen(payment, (TLObject) oldValue, commitActions);
					// What is left of the invoice may fit another payment now.
					AutomaticAssignment.compareAll((TLObject) payment.tValueByName(Payments.AREA), commitActions);
				}
				AutomaticAssignment.compare(payment, commitActions);
			}
		}
	}

}
