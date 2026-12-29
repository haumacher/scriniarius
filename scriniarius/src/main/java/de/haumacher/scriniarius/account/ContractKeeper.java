/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Comparator;
import java.util.Date;
import java.util.List;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps a contract together with its dossier and its payments, whoever changes it.
 *
 * <ul>
 * <li>A contract has an account: if its dossier has none, it gets one with the contract. {@link AccountKeeper} keeps it as long
 * as the contract is there. The account of a bank is none of a contract.</li>
 * <li>A contract that is taken out of its dossier is deleted: nobody could see it any more. The account and what is booked on
 * it stays.</li>
 * <li>Its amounts are in the order of their days.</li>
 * <li>A contract that becomes a loan by its remaining debt shows it as the balance of its account, and gets a dossier below its own
 * for the interest, unless one is chosen. One that stops being a loan, or that is no contract any more, has neither; the dossier for
 * the interest stays.</li>
 * <li>When a contract comes or goes, or its partner, its number, its end or what is to be paid change, the open payments of the
 * area are compared with it, as with a mark, and those booked on other contracts of the partner that do not fit there, see
 * {@link AutomaticAssignment#contractChanged}.</li>
 * </ul>
 */
public class ContractKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject contract, CommitActions commitActions) {
		TLObject dossier = contract.tContainer();
		if (dossier == null) {
			throw new TopLogicException(I18NConstants.ERROR_CONTRACT_ALONE);
		}
		if (Payments.accountOf(dossier) == null) {
			Payments.createAccount(dossier, "EUR");
		}
		Contracts.checkAccount(dossier);
		trimNumber(contract);
		sort(contract);
		loanChanged(contract);
		compare(dossier, commitActions);
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		switch (attribute.getName()) {
			case Contracts.CONTRACT -> {
				if (oldValue instanceof TLObject contract && contract.tValid() && contract.tContainer() == null) {
					contract.tDelete();
				}
				compare(object, commitActions);
			}
			case Contracts.STEPS -> {
				sort(object);
				compare(object.tContainer(), commitActions);
			}
			case Contracts.FROM, Contracts.AMOUNT, Contracts.INTERVAL -> {
				if (object.tContainer() != null) {
					sort(object.tContainer());
					compare(object.tContainer().tContainer(), commitActions);
				}
			}
			case Loans.INTEREST_RATE -> {
				// What is owed is calculated again at the end of the commit, see LoanStatements.
			}
			case Loans.REMAINING_DEBT, Loans.DEBT_DAY, Loans.INTEREST -> loanChanged(object);
			default -> {
				trimNumber(object);
				compare(object.tContainer(), commitActions);
			}
		}
	}

	@Override
	public Modification deleting(TLObject contract, CommitActions commitActions) {
		TLObject account = Loans.isLoan(contract.tContainer()) ? Payments.accountOf(contract.tContainer()) : null;
		// What is left on the account is no debt any more, but what was paid.
		return account == null ? Modification.NONE : () -> {
			if (account.tValid()) {
				BankRecords.update(account, Loans.HAS_BALANCE, Boolean.FALSE);
			}
		};
	}

	private static void loanChanged(TLObject contract) {
		TLObject dossier = contract.tValid() ? contract.tContainer() : null;
		if (dossier == null || !dossier.tValid() || Payments.accountOf(dossier) == null) {
			return;
		}
		boolean wasLoan = Payments.committed(contract, Loans.REMAINING_DEBT) != null && Payments.committed(contract, Loans.DEBT_DAY) != null;
		if (Loans.isLoan(dossier)) {
			BankRecords.update(Payments.accountOf(dossier), Loans.HAS_BALANCE, Boolean.TRUE);
			TLObject interest = (TLObject) contract.tValueByName(Loans.INTEREST);
			// Whoever deletes the dossier or takes it out does not want to have another one.
			if (interest == null && !wasLoan) {
				interest = Loans.createInterestDossier(dossier);
				contract.tUpdateByName(Loans.INTEREST, interest);
			}
			if (interest != null && Payments.accountOf(interest) == null) {
				Payments.createAccount(interest, Payments.accountOf(dossier).tValueByName(Payments.CURRENCY));
			}
		} else if (wasLoan) {
			BankRecords.update(Payments.accountOf(dossier), Loans.HAS_BALANCE, Boolean.FALSE);
			BankRecords.update(contract, Loans.INTEREST, null);
		}
	}

	private static void compare(TLObject dossier, CommitActions commit) {
		if (dossier != null && dossier.tValid()) {
			AutomaticAssignment.contractChanged(dossier, commit);
		}
	}

	/** An empty number would be one that no text has. */
	private static void trimNumber(TLObject contract) {
		String number = (String) contract.tValueByName(Contracts.NUMBER);
		BankRecords.update(contract, Contracts.NUMBER, number == null || number.isBlank() ? null : number.strip());
	}

	private static void sort(TLObject contract) {
		if (contract == null || !contract.tValid()) {
			return;
		}
		List<TLObject> steps = Contracts.steps(contract);
		List<TLObject> sorted = steps.stream()
			.sorted(Comparator.comparing(step -> (Date) step.tValueByName(Contracts.FROM), Comparator.nullsLast(Comparator.naturalOrder()))).toList();
		if (!sorted.equals(steps)) {
			contract.tUpdateByName(Contracts.STEPS, sorted);
		}
	}

}
