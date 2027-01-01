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
 * Keeps the bookings of a document of a bank in step with the document, whoever changes that.
 *
 * <ul>
 * <li>One that is deleted takes along the payments it has brought, unless another document states them, too.</li>
 * <li>One that moves to another area takes its bookings back, and is booked there. The area has checked before
 * that the user may put it there.</li>
 * <li>One that does not name its account waits for being in a dossier with an account. Once it is booked, it does not
 * matter any more where it is.</li>
 * </ul>
 *
 * <p>
 * The last two book the document by its form, without reading the file again (BankImport).
 * </p>
 */
public class BankDocumentKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public Modification deleting(TLObject document, CommitActions commitActions) {
		// The statement of a lender is no document a parser reads, but its interest is booked like a line of one.
		Modification loss = BankRecords.part(document) == null && document.tValueByName(Loans.LOAN_STATEMENT) == null ? Modification.NONE : BankRecords.losing(document);
		if (!ParserReplacement.isAwaited(document)) {
			return loss;
		}
		Object area = document.tValueByName(Payments.AREA);
		return loss.andThen(() -> ParserReplacement.queueWaiting(area, document));
	}

	@Override
	public void changed(TLObject document, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		TLObject part = BankRecords.part(document);
		if (part == null) {
			return;
		}
		if (attribute.getName().equals(Payments.AREA)) {
			BankImport.moved(document);
			AutomaticAssignment.compareAgain((TLObject) document.tValueByName(Payments.AREA), commitActions);
		} else if (BankRecords.isWaiting(part) && part.tValueByName(BankRecords.STATED_ACCOUNT) == null) {
			BankImport.bookAgain(document);
			AutomaticAssignment.compareAgain((TLObject) document.tValueByName(Payments.AREA), commitActions);
		}
	}

}
