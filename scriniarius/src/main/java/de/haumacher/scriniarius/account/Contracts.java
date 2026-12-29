/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.PaymentPlan.Interval;
import de.haumacher.scriniarius.account.PaymentPlan.Step;

/**
 * What is stored about a contract. The rules are kept by {@link ContractKeeper}, {@link ContractCheck} and
 * {@link AccountKeeper}.
 */
final class Contracts {

	static final String CONTRACT = "contract";

	static final String PARTNER = "partner";

	static final String NUMBER = "number";

	static final String START = "start";

	static final String END = "end";

	static final String STEPS = "steps";

	/** The attributes of a step. */
	static final String FROM = "from";

	static final String AMOUNT = "amount";

	static final String INTERVAL = "interval";

	/**
	 * How many days after its end a contract still takes payments. The last debit may be late: it is waited for as long as for
	 * any other ({@link ExpectedPayments#LATE_BANK_DAYS}), which are up to ten days with two weekends, and holidays come on top.
	 * It is less than half a month, so that a debit that should not have been made any more, a month later, is not taken for
	 * the last one.
	 */
	static final int DAYS_AFTER_END = 14;

	private Contracts() {
		// Static utility.
	}

	/** The contract of the dossier, <code>null</code> if it is none. */
	static TLObject contract(TLObject dossier) {
		return (TLObject) dossier.tValueByName(CONTRACT);
	}

	static TLObject partner(TLObject contract) {
		return (TLObject) contract.tValueByName(PARTNER);
	}

	/** The dossiers of the contracts with this partner. */
	static List<TLObject> ofPartner(TLObject partner) {
		return Payments.referers(partner, Payments.part("scriniarius:Contract", PARTNER)).stream().map(TLObject::tContainer).filter(Objects::nonNull).toList();
	}

	static List<TLObject> steps(TLObject contract) {
		return Payments.objects(contract.tValueByName(STEPS));
	}

	static PaymentPlan plan(TLObject contract) {
		return new PaymentPlan(steps(contract).stream().map(step -> new Step(Days.of(step.tValueByName(FROM)),
			Cents.round(((Number) step.tValueByName(AMOUNT)).doubleValue()), Interval.named(((TLClassifier) step.tValueByName(INTERVAL)).getName()))).toList(),
			Days.of(contract.tValueByName(END)));
	}

	/** Refuses a contract on the account of a bank, and one or an IBAN on that of the interest of a loan. */
	static void checkAccount(TLObject dossier) {
		TLObject account = Payments.accountOf(dossier);
		if (contract(dossier) != null && (Portfolios.portfolio(dossier) != null || Portfolios.isSecurity(account))) {
			throw new TopLogicException(I18NConstants.ERROR_CONTRACT_AND_PORTFOLIO__DOSSIER.fill(dossier));
		}
		if (contract(dossier) != null && account != null && account.tValueByName(BankRecords.IBAN) != null) {
			throw new TopLogicException(I18NConstants.ERROR_CONTRACT_WITH_IBAN__DOSSIER.fill(dossier));
		}
		if ((contract(dossier) != null || account != null && account.tValueByName(BankRecords.IBAN) != null) && !Loans.withInterestOn(dossier).isEmpty()) {
			throw new TopLogicException(I18NConstants.ERROR_HAS_LOAN_INTEREST__DOSSIER.fill(dossier));
		}
	}

	/** The area of the dossier. One that is created together with those above it may still be without. */
	static TLObject area(TLObject dossier) {
		Set<TLObject> seen = new HashSet<>();
		for (TLObject above = dossier; above != null && seen.add(above); above = (TLObject) above.tValueByName("parent")) {
			if (above.tValueByName(Payments.AREA) != null) {
				return (TLObject) above.tValueByName(Payments.AREA);
			}
		}
		return null;
	}

}
