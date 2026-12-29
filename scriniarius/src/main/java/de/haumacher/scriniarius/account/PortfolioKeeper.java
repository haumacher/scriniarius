/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.List;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps a portfolio together with its dossier, its securities and its documents, whoever changes it.
 *
 * <ul>
 * <li>When a portfolio comes or gets another number, the documents that wait for it are booked in the same change.</li>
 * <li>One that is taken out of its dossier is deleted: nobody could see it any more. It stays as long as it has securities.</li>
 * <li>When another dossier is chosen for the income, the fees or the taxes, what settlements have booked on the former one moves there.</li>
 * <li>When it goes, documents that state what it holds wait again.</li>
 * </ul>
 */
public class PortfolioKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject portfolio, CommitActions commitActions) {
		TLObject dossier = portfolio.tContainer();
		if (dossier == null) {
			throw new TopLogicException(I18NConstants.ERROR_PORTFOLIO_ALONE);
		}
		Contracts.checkAccount(dossier);
		trimNumber(portfolio);
		SecurityImport.bookWaiting(dossier);
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (attribute.getName().equals(Portfolios.PORTFOLIO)) {
			if (oldValue instanceof TLObject portfolio && portfolio.tValid() && portfolio.tContainer() == null) {
				portfolio.tDelete();
				if (newValue == null) {
					left(Portfolios.securitiesOfArea((TLObject) object.tValueByName(Payments.AREA)), Portfolios.documents(object));
				}
			}
		} else if (attribute.getName().equals(Portfolios.NUMBER)) {
			trimNumber(object);
			if (object.tContainer() != null) {
				SecurityImport.bookWaiting(object.tContainer());
			}
		} else if (oldValue instanceof TLObject former && former.tValid() && newValue instanceof TLObject chosen && object.tContainer() != null) {
			move(object.tContainer(), former, chosen);
		}
	}

	/** Moves what settlements of the portfolio have booked. One dossier may be for all three, and what is there of another stays. */
	private static void move(TLObject dossier, TLObject former, TLObject chosen) {
		TLObject account = Payments.accountOf(former);
		TLObject portfolio = Portfolios.portfolio(dossier);
		if (account == null || Portfolios.CATEGORIES.stream().anyMatch(name -> portfolio.tValueByName(name) == former)) {
			return;
		}
		TLObject target = Payments.accountOf(chosen) == null ? Payments.createAccount(chosen, Portfolios.CURRENCY) : Payments.accountOf(chosen);
		for (TLObject posting : Payments.ofAccount(account)) {
			TLObject security = Portfolios.securityOf(posting);
			if (security != null && Portfolios.above(security.tContainer()) == dossier) {
				posting.tUpdateByName(Payments.ACCOUNT, target);
			}
		}
	}

	@Override
	public Modification deleting(TLObject portfolio, CommitActions commitActions) {
		TLObject dossier = portfolio.tContainer();
		if (dossier == null) {
			return Modification.NONE;
		}
		List<TLObject> securities = Portfolios.securities(dossier);
		List<TLObject> documents = Portfolios.documents(dossier);
		return () -> left(securities, documents);
	}

	/** What is left of a portfolio that has gone: its securities need another one above it, its documents wait. */
	private static void left(List<TLObject> securities, List<TLObject> documents) {
		for (TLObject security : securities) {
			if (security.tValid() && Portfolios.above(security.tContainer()) == null) {
				throw new TopLogicException(I18NConstants.ERROR_PORTFOLIO_HAS_SECURITIES__DOSSIER.fill(security.tContainer()));
			}
		}
		for (TLObject part : documents) {
			if (part.tValid()) {
				BankRecords.update(part, Portfolios.PORTFOLIO, null);
				if (part.tValueByName(Payments.STATE) != BankRecords.state("nothingToBook")) {
					SecurityImport.lost(part);
				}
			}
		}
	}

	/** An empty number would be one that no document has. */
	private static void trimNumber(TLObject portfolio) {
		String number = (String) portfolio.tValueByName(Portfolios.NUMBER);
		BankRecords.update(portfolio, Portfolios.NUMBER, number == null || number.isBlank() ? null : number.strip());
	}

}
