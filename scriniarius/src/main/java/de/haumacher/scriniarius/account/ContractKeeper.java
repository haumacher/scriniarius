/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Comparator;
import java.util.Date;
import java.util.List;

import com.top_logic.knowledge.service.CommitActions;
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
			default -> {
				trimNumber(object);
				compare(object.tContainer(), commitActions);
			}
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
