/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.List;
import java.util.Objects;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;

/**
 * Keeps whether a person is to be asked about what a document says of a contract ({@link ContractDocuments}), whoever changes the
 * document: the reading, a form, a script or the assistant.
 *
 * <p>
 * A document that says something new is compared with the contracts, also if somebody has answered what it said before. One that
 * is read again and says the same stays answered. A state that is written together with the values holds: that of a restored
 * document, and what an update of the application says about the documents there are.
 * </p>
 *
 * <p>
 * The amount of a document is never negative: what is written like that is a credit.
 * </p>
 *
 * <p>
 * What a lender states about a loan is compared by {@link Loans}. A document that states nothing about it any more loses its booking.
 * </p>
 */
public class LetterKeeper implements TLLifecycleHandler, TLChangeHandler {

	private static final List<String> TERMS = List.of(ContractDocuments.CONTRACT_NUMBER, ContractDocuments.REGULAR_AMOUNT, ContractDocuments.PAYMENT_INTERVAL,
		ContractDocuments.VALID_FROM, ContractDocuments.CONTRACT_END);

	@Override
	public void created(TLObject document, CommitActions commitActions) {
		check(document);
	}

	@Override
	public void changed(TLObject document, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (document.tValid()) {
			check(document);
		}
	}

	private static void check(TLObject document) {
		if (document.tValueByName(OpenInvoices.AMOUNT) instanceof Number amount && amount.doubleValue() < 0) {
			document.tUpdateByName(OpenInvoices.AMOUNT, Double.valueOf(-amount.doubleValue()));
			document.tUpdateByName(OpenInvoices.CREDIT, Boolean.TRUE);
		}
		statementChanged(document);
		boolean isLetter = document.tValueByName(ContractDocuments.REGULAR_AMOUNT) != null || document.tValueByName(ContractDocuments.CONTRACT_END) != null;
		boolean isUnwanted = document.tValueByName(ContractDocuments.CONTRACT_LETTER) == ContractDocuments.state(ContractDocuments.DECLINED)
			&& !isChanged(document, ContractDocuments.CONTRACT_NUMBER);
		if (!isUnwanted && TERMS.stream().anyMatch(term -> isChanged(document, term))) {
			ask(document, ContractDocuments.CONTRACT_LETTER, isLetter);
		}
		Object state = document.tValueByName(ContractDocuments.ADVANCE_PAYMENTS);
		// Another amount alone does not make an old bill one to ask about.
		boolean isCorrected = state != null && state != ContractDocuments.state(ContractDocuments.FORMER) && isChanged(document, OpenInvoices.AMOUNT);
		if (isChanged(document, ContractDocuments.INVOICE_TOTAL) || isCorrected) {
			ask(document, ContractDocuments.ADVANCE_PAYMENTS, document.tValueByName(ContractDocuments.INVOICE_TOTAL) != null);
		}
	}

	/** Lenders write what is owed with a minus sign or without one. */
	private static void statementChanged(TLObject document) {
		for (String attribute : List.of(Loans.LOAN_INTEREST, Loans.REMAINING_DEBT)) {
			if (document.tValueByName(attribute) instanceof Number amount && amount.doubleValue() < 0) {
				document.tUpdateByName(attribute, Double.valueOf(-amount.doubleValue()));
			}
		}
		if (List.of(Loans.LOAN_INTEREST, Loans.REMAINING_DEBT, Loans.PERIOD, ContractDocuments.CONTRACT_NUMBER).stream().anyMatch(term -> isChanged(document, term))) {
			ask(document, Loans.LOAN_STATEMENT, document.tValueByName(Loans.LOAN_INTEREST) != null || document.tValueByName(Loans.REMAINING_DEBT) != null);
		}
		if (document.tValueByName(Loans.LOAN_STATEMENT) == null && Payments.committed(document, Loans.LOAN_STATEMENT) != null) {
			Loans.withdraw(document);
		}
	}

	private static void ask(TLObject document, String state, boolean isAsked) {
		if (!isChanged(document, state)) {
			document.tUpdateByName(state, isAsked ? ContractDocuments.state(ContractDocuments.COMPARED) : null);
		}
	}

	/** Whether the running transaction has given the document another value. */
	private static boolean isChanged(TLObject document, String attribute) {
		return !Objects.equals(document.tValueByName(attribute), Payments.committed(document, attribute));
	}

}
