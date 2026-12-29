/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.account.AutomaticAssignment.Questions;
import de.haumacher.scriniarius.account.InvoiceMatching.Decision;
import de.haumacher.scriniarius.account.InvoiceMatching.Kind;

/**
 * What a person is asked about the open payments of an area: which invoice they are for, or how they are to be split over
 * contracts ({@link AutomaticAssignment#questions}). Nothing of it is stored: a question is gone when an invoice, a contract or
 * a payment changes so that it does not arise any more.
 */
final class PaymentQuestions {

	/** What was found since the last commit, by area. */
	private static volatile Found _found;

	private record Found(KnowledgeBase kb, long revision, Map<TLObject, Questions> byArea) {
		// Pure value.
	}

	private PaymentQuestions() {
		// Static utility.
	}

	/** The open payments a person is asked about. They are compared once after each commit, for all users. */
	private static Questions of(TLObject area) {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return AutomaticAssignment.questions(area);
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Found found = _found;
		if (found == null || found.kb() != kb || found.revision() != revision) {
			found = new Found(kb, revision, new ConcurrentHashMap<>());
			_found = found;
		}
		Questions result = found.byArea().get(area);
		if (result == null) {
			result = AutomaticAssignment.questions(area);
			found.byArea().put(area, result);
		}
		return result;
	}

	/** The invoices the open payment may be for, <code>null</code> if nothing is asked about them. */
	static Decision<TLObject> ofInvoices(TLObject payment) {
		return of((TLObject) payment.tValueByName(Payments.AREA)).invoices().get(payment);
	}

	/** The contracts the open payment may be for, <code>null</code> if nothing is asked about them. */
	static ContractMatching.Decision<TLObject> ofContracts(TLObject payment) {
		return of((TLObject) payment.tValueByName(Payments.AREA)).contracts().get(payment);
	}

	/** Whether the question is about the amount. */
	static boolean isDifferent(Decision<TLObject> decision) {
		return decision.candidates().stream().noneMatch(InvoiceMatching.Candidate::fits);
	}

	static ResKey question(Decision<TLObject> decision) {
		if (isDifferent(decision)) {
			return decision.candidates().size() == 1 ? I18NConstants.ASK_INVOICE_DIFFERS : I18NConstants.ASK_INVOICES_DIFFER;
		}
		return decision.kind() == Kind.SHARED ? I18NConstants.ASK_INVOICE_SHARED
			: decision.kind() == Kind.MATCH ? I18NConstants.ASK_INVOICE : I18NConstants.ASK_WHICH_INVOICE;
	}

}
