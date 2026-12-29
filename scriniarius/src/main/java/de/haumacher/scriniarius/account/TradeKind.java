/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import com.top_logic.basic.util.ResKey;

/**
 * What a posting does to the units of a security.
 */
enum TradeKind {

	PURCHASE("purchase", I18NConstants.TRADE_PURCHASE),

	SALE("sale", I18NConstants.TRADE_SALE),

	SPLIT("split", I18NConstants.TRADE_SPLIT),

	TRANSFER_IN("transferIn", I18NConstants.TRADE_TRANSFER_IN),

	TRANSFER_OUT("transferOut", I18NConstants.TRADE_TRANSFER_OUT);

	private final String _scriptName;

	private final ResKey _label;

	TradeKind(String scriptName, ResKey label) {
		_scriptName = scriptName;
		_label = label;
	}

	/** The name scripts know it by. */
	String scriptName() {
		return _scriptName;
	}

	ResKey label() {
		return _label;
	}

	/** The kind of a posting with the units and the movement as it is stored. */
	static TradeKind of(double quantity, String movement) {
		if (Portfolios.SPLIT.equals(movement)) {
			return SPLIT;
		}
		if (Portfolios.TRANSFER.equals(movement)) {
			return quantity < 0 ? TRANSFER_OUT : TRANSFER_IN;
		}
		return quantity < 0 ? SALE : PURCHASE;
	}

	/** The kind with the name scripts use, <code>null</code> if there is none. */
	static TradeKind named(String name) {
		for (TradeKind kind : values()) {
			if (kind.scriptName().equals(name)) {
				return kind;
			}
		}
		return null;
	}

}
