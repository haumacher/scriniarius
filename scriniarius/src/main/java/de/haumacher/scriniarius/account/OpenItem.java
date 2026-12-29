/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Date;
import java.util.List;

import com.top_logic.model.TLObject;

/**
 * What the list of open items shows of one of them.
 *
 * @param object
 *        What is open.
 * @param text
 *        Whom or what it is about: a payee, the title of a document.
 * @param details
 *        More about it: the purpose, the reason. May be <code>null</code>.
 * @param choices
 *        For a payment, the dossiers with an account it belongs to by their marks, if there are several. Otherwise empty.
 * @param cents
 *        The amount in question, negative for what was spent. May be <code>null</code>.
 * @param account
 *        The account it is about. May be <code>null</code>.
 * @param document
 *        The document it comes from. May be <code>null</code>.
 * @param payment
 *        If the object is a contract, the payment in question.
 */
record OpenItem(OpenItemKind kind, TLObject object, String text, String details, List<TLObject> choices, Long cents, TLObject account, Date date, TLObject document,
	TLObject payment) {

	/** An item that is no question about a payment of another object. */
	OpenItem(OpenItemKind kind, TLObject object, String text, String details, List<TLObject> choices, Long cents, TLObject account, Date date, TLObject document) {
		this(kind, object, text, details, choices, cents, account, date, document, null);
	}

}
