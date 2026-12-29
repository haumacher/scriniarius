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

import de.haumacher.scriniarius.account.InvoiceMatching.Decision;
import de.haumacher.scriniarius.account.InvoiceMatching.Kind;

/**
 * What a person is asked about the open payments of an area and their invoices ({@link AutomaticAssignment#proposals}).
 * Nothing of it is stored: a question is gone when an invoice or a payment changes so that it does not arise any more.
 */
final class InvoiceProposals {

	/** What was found since the last commit, by area. */
	private static volatile Found _found;

	private record Found(KnowledgeBase kb, long revision, Map<TLObject, Map<TLObject, Decision<TLObject>>> byArea) {
		// Pure value.
	}

	private InvoiceProposals() {
		// Static utility.
	}

	/** The open payments a person is asked about. They are compared once after each commit, for all users. */
	static Map<TLObject, Decision<TLObject>> of(TLObject area) {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return find(area);
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Found found = _found;
		if (found == null || found.kb() != kb || found.revision() != revision) {
			found = new Found(kb, revision, new ConcurrentHashMap<>());
			_found = found;
		}
		Map<TLObject, Decision<TLObject>> result = found.byArea().get(area);
		if (result == null) {
			result = find(area);
			found.byArea().put(area, result);
		}
		return result;
	}

	private static Map<TLObject, Decision<TLObject>> find(TLObject area) {
		return AutomaticAssignment.proposals(area, PaymentMarks.of(area));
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
