/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;

/**
 * What the titles call the documents of a bank. Behind the name comes the security or the time, see
 * {@link DocumentTitle}.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Account statement
	 * @de Kontoauszug
	 */
	public static ResKey ACCOUNT_STATEMENT;

	/**
	 * @en Account transactions
	 * @de Kontoumsätze
	 */
	public static ResKey ACCOUNT_EXPORT;

	/**
	 * @en Securities account statement
	 * @de Depotauszug
	 */
	public static ResKey DEPOT_STATEMENT;

	/**
	 * @en Securities account valuation
	 * @de Depotbewertung
	 */
	public static ResKey DEPOT_VALUATION;

	/**
	 * @en Holding
	 * @de Bestandsdetails
	 */
	public static ResKey HOLDING;

	/**
	 * @en Securities purchase
	 * @de Wertpapierkauf
	 */
	public static ResKey PURCHASE;

	/**
	 * @en Securities sale
	 * @de Wertpapierverkauf
	 */
	public static ResKey SALE;

	/**
	 * @en Dividend
	 * @de Dividende
	 */
	public static ResKey DIVIDEND;

	/**
	 * @en Distribution
	 * @de Ausschüttung
	 */
	public static ResKey DISTRIBUTION;

	/**
	 * @en Interest
	 * @de Zinsen
	 */
	public static ResKey INTEREST;

	/**
	 * @en Advance tax of a fund
	 * @de Vorabpauschale
	 */
	public static ResKey ADVANCE_TAX;

	/**
	 * @en Change of holdings
	 * @de Bestandsveränderung
	 */
	public static ResKey HOLDING_CHANGE;

	/**
	 * @en Cost report
	 * @de Kosteninformation
	 */
	public static ResKey COST_REPORT;

	/**
	 * @en Order confirmation
	 * @de Auftragsbestätigung
	 */
	public static ResKey ORDER_CONFIRMATION;

	/**
	 * @en Cancelled order
	 * @de Orderstreichung
	 */
	public static ResKey ORDER_CANCELLATION;

	static {
		initConstants(I18NConstants.class);
	}
}
