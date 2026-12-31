/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.account.ContractMatching.Decision;

/**
 * What a person is asked about the open payments of an area: how they are to be split over contracts
 * ({@link AutomaticAssignment#questions}). Nothing of it is stored: a question is gone when a contract or a payment changes so
 * that it does not arise any more.
 */
final class PaymentQuestions {

	/** What was found since the last commit, by area. */
	private static volatile Found _found;

	private record Found(KnowledgeBase kb, long revision, Map<TLObject, Map<TLObject, Decision<TLObject>>> byArea) {
		// Pure value.
	}

	private PaymentQuestions() {
		// Static utility.
	}

	/** The open payments a person is asked about. They are compared once after each commit, for all users. */
	private static Map<TLObject, Decision<TLObject>> of(TLObject area) {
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
		Map<TLObject, Decision<TLObject>> result = found.byArea().get(area);
		if (result == null) {
			result = AutomaticAssignment.questions(area);
			found.byArea().put(area, result);
		}
		return result;
	}

	/** The contracts the open payment is to be split over, <code>null</code> if nothing is asked about them. */
	static Decision<TLObject> ofContracts(TLObject payment) {
		return of((TLObject) payment.tValueByName(Payments.AREA)).get(payment);
	}

}
