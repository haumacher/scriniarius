/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.util.List;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;

/**
 * What a document of a bank is, whichever bank it comes from.
 *
 * <p>
 * A parser script names it by the {@link #scriptName()}. What of the document is to be booked does not
 * follow from the kind but from the result itself.
 * </p>
 */
public enum DocumentKind {

	/** The periodic statement of an account, with its old and its new balance. */
	ACCOUNT_STATEMENT("AccountStatement", I18NConstants.ACCOUNT_STATEMENT),

	/** The lines of an account over a time the user has chosen. */
	ACCOUNT_EXPORT("AccountExport", I18NConstants.ACCOUNT_EXPORT),

	/** The periodic statement of a depot with all its positions. */
	DEPOT_STATEMENT("DepotStatement", I18NConstants.DEPOT_STATEMENT),

	/** All positions of a depot on a day the user has chosen. */
	DEPOT_VALUATION("DepotValuation", I18NConstants.DEPOT_VALUATION),

	/** A single position of a depot. */
	HOLDING("Holding", I18NConstants.HOLDING),

	/** The settlement of a purchase of a security. */
	PURCHASE("Purchase", I18NConstants.PURCHASE),

	/** The settlement of a sale of a security. */
	SALE("Sale", I18NConstants.SALE),

	/** The credit of a dividend. */
	DIVIDEND("Dividend", I18NConstants.DIVIDEND),

	/** The credit of what a fund pays out. */
	DISTRIBUTION("Distribution", I18NConstants.DISTRIBUTION),

	/** The credit of the interest of a security. */
	INTEREST("Interest", I18NConstants.INTEREST),

	/** The settlement of the taxes that are due before a fund pays out anything. */
	ADVANCE_TAX("AdvanceTax", I18NConstants.ADVANCE_TAX),

	/** The notice of shares that came or went without a trade. */
	HOLDING_CHANGE("HoldingChange", I18NConstants.HOLDING_CHANGE),

	/** The report on the costs of a depot or of an account. */
	COST_REPORT("CostReport", I18NConstants.COST_REPORT),

	/** The confirmation that an order was accepted. What is executed of it has a settlement. */
	ORDER_CONFIRMATION("OrderConfirmation", I18NConstants.ORDER_CONFIRMATION),

	/** The confirmation that an order was deleted. */
	ORDER_CANCELLATION("OrderCancellation", I18NConstants.ORDER_CANCELLATION);

	private final String _scriptName;

	private final ResKey _label;

	DocumentKind(String scriptName, ResKey label) {
		_scriptName = scriptName;
		_label = label;
	}

	/** The name of the kind in the result of a parser script. */
	public String scriptName() {
		return _scriptName;
	}

	/** What a title calls such a document. */
	public ResKey label() {
		return _label;
	}

	/** The kind with the given {@link #scriptName()}, <code>null</code> if there is none. */
	public static DocumentKind byScriptName(String name) {
		return Stream.of(values()).filter(kind -> kind.scriptName().equals(name)).findFirst().orElse(null);
	}

	/** The names of all kinds. */
	public static List<String> scriptNames() {
		return Stream.of(values()).map(DocumentKind::scriptName).toList();
	}
}
