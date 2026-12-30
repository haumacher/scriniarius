/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

import de.haumacher.scriniarius.bank.parser.ValueParsers;

/**
 * Checks what makes an account one of a security: the ISIN has valid check digits, the account is below a portfolio, in EUR and none of
 * a bank account or a contract, and no other security of the portfolio has the number. An account with postings neither becomes a
 * security nor stops being one, see {@link PostingCheck}.
 */
public class SecurityCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject account, TLStructuredTypePart attribute) {
		// A change may be checked before the handler has brought it into this form.
		String number = Portfolios.normalize(account.tValue(attribute));
		TLObject dossier = account.tContainer();
		if (dossier == null) {
			return null;
		}
		if (!Portfolios.isSecurity(account) || number.isEmpty()) {
			boolean hasUnits = !Portfolios.isSecurity(account)
				&& Payments.ofAccount(account).stream().anyMatch(posting -> posting.tValueByName(Portfolios.QUANTITY) != null);
			return hasUnits ? I18NConstants.ERROR_NEEDS_ISIN__DOSSIER.fill(dossier) : null;
		}
		if (attribute.getName().equals(Portfolios.ISIN) && !ValueParsers.isinValid(number)) {
			return I18NConstants.ERROR_NO_ISIN__ISIN.fill(number);
		}
		if (account.tValueByName(BankRecords.IBAN) != null || Contracts.contract(dossier) != null || !Portfolios.CURRENCY.equals(account.tValueByName(Payments.CURRENCY))) {
			return I18NConstants.ERROR_CANNOT_BE_SECURITY__DOSSIER.fill(dossier);
		}
		if (Payments.ofAccount(account).stream().anyMatch(posting -> posting.tValueByName(Portfolios.QUANTITY) == null)) {
			return I18NConstants.ERROR_HAS_PAYMENTS__DOSSIER.fill(dossier);
		}
		TLObject portfolio = Portfolios.above(dossier);
		if (portfolio == null) {
			return I18NConstants.ERROR_SECURITY_WITHOUT_PORTFOLIO__DOSSIER.fill(dossier);
		}
		TLObject stored = TLFormObjectBase.editedObject(account);
		return Portfolios.securities(portfolio).stream()
			.filter(other -> other != stored && number.equals(Portfolios.normalize(other.tValue(attribute)))).findFirst()
			.map(other -> (ResKey) I18NConstants.ERROR_SECURITY_TAKEN__NUMBER_DOSSIER.fill(number, other.tContainer())).orElse(null);
	}

}
