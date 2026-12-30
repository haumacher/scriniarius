/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.List;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that no other portfolio of the area has the number, and that the dossiers for income, fees and taxes can have such an account:
 * they are none of a bank account, a contract, a security or a portfolio.
 */
public class PortfolioCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject portfolio, TLStructuredTypePart attribute) {
		Object value = portfolio.tValue(attribute);
		if (value == null || portfolio.tContainer() == null) {
			return null;
		}
		return attribute.getName().equals(Portfolios.NUMBER) ? checkNumber(portfolio, (String) value) : checkCategory((TLObject) value);
	}

	private static ResKey checkNumber(TLObject portfolio, String number) {
		TLObject area = Contracts.area(portfolio.tContainer());
		if (area == null || number.isBlank()) {
			return null;
		}
		TLObject stored = TLFormObjectBase.editedObject(portfolio);
		List<TLObject> others = Portfolios.withNumber(area, number).stream()
			.filter(dossier -> Portfolios.portfolio(dossier) != stored).toList();
		return others.isEmpty() ? null : I18NConstants.ERROR_PORTFOLIO_TAKEN__NUMBER_DOSSIER.fill(number, others.get(0));
	}

	private static ResKey checkCategory(TLObject dossier) {
		TLObject account = Payments.accountOf(dossier);
		boolean isOther = Portfolios.portfolio(dossier) != null || Contracts.contract(dossier) != null || account != null
			&& (account.tValueByName(BankRecords.IBAN) != null || Portfolios.isSecurity(account) || !Portfolios.CURRENCY.equals(account.tValueByName(Payments.CURRENCY)));
		return isOther ? I18NConstants.ERROR_NO_CATEGORY__DOSSIER.fill(dossier) : null;
	}

}
