/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;

/**
 * Lets an invoice look for its payments when it was read, or when what it is recognized by has changed, see
 * {@link AutomaticAssignment}. What happens to a payment it has already when its dossiers change is up to
 * {@link PaymentKeeper}.
 */
public class InvoiceKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject document, CommitActions commitActions) {
		AutomaticAssignment.compareInvoice(document, commitActions);
	}

	@Override
	public Modification deleting(TLObject document, CommitActions commitActions) {
		return AutomaticAssignment.invoiceDeleted(document, commitActions);
	}

	@Override
	public void changed(TLObject document, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (document.tValid()) {
			AutomaticAssignment.compareInvoice(document, commitActions);
		}
	}

}
