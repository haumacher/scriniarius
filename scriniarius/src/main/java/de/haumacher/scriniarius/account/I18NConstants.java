/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;

/**
 * Messages about accounts and payments.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en An amount has at most two decimals: {0}
	 * @de Ein Betrag hat höchstens zwei Nachkommastellen: {0}
	 */
	public static ResKey1 ERROR_NO_CENTS__AMOUNT;

	/**
	 * @en "{0}" is not the code of a currency, e.g. EUR.
	 * @de „{0}“ ist kein Währungskürzel wie zum Beispiel EUR.
	 */
	public static ResKey1 ERROR_NO_CURRENCY__CODE;

	/**
	 * @en The accounts of a payment must have the same currency.
	 * @de Die Konten einer Zahlung müssen dieselbe Währung haben.
	 */
	public static ResKey ERROR_CURRENCIES;

	/**
	 * @en The currency of the account "{0}" cannot be changed any more, since payments are booked on it.
	 * @de Die Währung des Kontos „{0}“ lässt sich nicht mehr ändern, weil Zahlungen darauf gebucht sind.
	 */
	public static ResKey1 ERROR_CURRENCY_FIXED__ACCOUNT;

	/**
	 * @en An account must belong to a dossier.
	 * @de Ein Konto muss zu einer Akte gehören.
	 */
	public static ResKey ERROR_ACCOUNT_ALONE;

	/**
	 * @en A posting must belong to a payment.
	 * @de Eine Buchung muss zu einer Zahlung gehören.
	 */
	public static ResKey ERROR_POSTING_ALONE;

	static {
		initConstants(I18NConstants.class);
	}

}
