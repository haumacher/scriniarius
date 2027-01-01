/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.LinkedHashMap;
import java.util.Map;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.util.error.TopLogicException;

/**
 * TL-Script functions around the forms of bank documents that a language model fills in itself ({@link FilledForms}).
 */
@ScriptPrefix("scriniarius")
public class FilledFormFunctions extends TLScriptFunctions {

	/**
	 * Whether the language model could fill in the form of a document: it is a statement of a bank or the settlement of something about securities by its kind, and no parser
	 * reads it.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Whether the form of a document can be filled in")
	@SideEffectFree
	public static boolean hasForm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return !BankFunctions.isHidden(document, usesSecurity) && FilledForms.hasForm(document);
	}

	/**
	 * Why the language model cannot fill in the form of a document.
	 *
	 * @param document
	 *        The document.
	 * @return The reason in the language of the user, nothing if it can.
	 */
	@Label("Why the form of a document cannot be filled in")
	@SideEffectFree
	public static String formRefusal(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? null : Parsers.text(FilledForms.refusal(document));
	}

	/**
	 * Has the language model fill in the form of a document of a bank that no parser can read.
	 *
	 * <p>
	 * This costs something for each document and is only for one that no parser is worth it for: a parser (<code>scriniariusWriteParser</code>) is paid once. To be called only if
	 * a user has asked for it. It is done in the background after the commit; <code>scriniariusParserProgress</code> tells how far it is. Nothing is booked until somebody has
	 * confirmed the form (<code>scriniariusConfirmForm</code>). The call fails with a message if the form cannot be filled in (<code>scriniariusFormRefusal</code>).
	 * </p>
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Have the form filled in")
	public static void fillForm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		ResKey refusal = FilledForms.refusal(document);
		if (refusal != null) {
			throw new TopLogicException(refusal);
		}
		ParserRequests.createForForm(document);
	}

	/**
	 * What somebody has to know before a form is confirmed that the language model has filled in.
	 *
	 * @param document
	 *        The document.
	 * @return Nothing if no such form waits. Otherwise a dictionary with texts in the language of the user: the <code>problems</code> that keep the form from being booked as it is
	 *         now, and the <code>remarks</code> about what the document does not confirm.
	 */
	@Label("State of a form that is to be confirmed")
	@SideEffectFree
	public static Map<String, Object> formToConfirm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity) || !FilledForms.isProposed(BankRecords.part(document))) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("problems", FilledForms.problems(document));
		result.put("remarks", FilledForms.remarks(document));
		return result;
	}

	/**
	 * Confirms the form a language model has filled in, with what was corrected in it, and books it. To be called only for a user who has compared it with the document.
	 *
	 * <p>
	 * From now on, the form is the decision of a person: reading the same file again does not change it. The call fails with a message if the values are not complete or contradict
	 * each other.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Confirm the form of a document")
	public static void confirmForm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		FilledForms.confirm(document);
	}

	/**
	 * Removes a form that a language model has filled in and nobody has confirmed. The document is as it was before.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Discard the form of a document")
	public static void discardForm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		FilledForms.discard(document);
	}

}
