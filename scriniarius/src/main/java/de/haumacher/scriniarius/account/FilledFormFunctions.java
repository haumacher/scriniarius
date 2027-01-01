/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryDataSource;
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
	 *         now, and the <code>remarks</code> about what the document does not confirm. Besides, the <code>form</code> itself (<code>scriniarius:BankDocument</code>), whether it
	 *         is to take the place of one that is <code>booked</code>, and whether the document has got another file since (<code>fileChanged</code>).
	 */
	@Label("State of a form that is to be confirmed")
	@SideEffectFree
	public static Map<String, Object> formToConfirm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		TLObject form = BankFunctions.isHidden(document, usesSecurity) ? null : FilledForms.waiting(document);
		if (form == null) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("form", form);
		result.put("booked", Boolean.valueOf(FilledForms.newForm(document) != null));
		result.put("fileChanged", Boolean.valueOf(FilledForms.isOfFormerFile(document)));
		result.put("problems", FilledForms.problems(document));
		result.put("remarks", FilledForms.remarks(document));
		return result;
	}

	/**
	 * The amounts that are printed in a document and that the form to be confirmed does not have: a tax that is missing in it, perhaps, or something that is not to be booked.
	 *
	 * <p>
	 * These are numbers with a currency beside them or with two decimals. What follows from the form is left out, such as a sum or an amount in the other currency. The file is read
	 * for that, and nothing is stored.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 * @return A dictionary for each amount: the <code>amount</code> as it is printed, and the <code>line</code> it stands in. Nothing for a statement of an account, whose balances
	 *         prove its lines, and if no form waits.
	 */
	@Label("Amounts that are not in the form of a document")
	@SideEffectFree
	public static List<Map<String, Object>> furtherAmounts(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? List.of()
			: FilledForms.furtherAmounts(document).stream().map(amount -> Map.<String, Object>of("amount", amount.text(), "line", amount.line())).toList();
	}

	/**
	 * The values in the lines of a form to be confirmed that are printed in the document, but at another line: the number of a mandate, perhaps, by which the payment would be assigned
	 * to the wrong dossier.
	 *
	 * <p>
	 * A text that is printed at the line directly before or after its own may go unnoticed. The file is read for that, and nothing is stored.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 * @return An index: for each such line (<code>scriniarius:StatementLine</code>) the names of these values, in the language of the user. Empty if there are none, if the document is
	 *         a scan or no statement of an account, and if no form waits.
	 */
	@Label("Values of a form that are printed at another line")
	@SideEffectFree
	public static Map<TLObject, String> textsElsewhere(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? Map.of() : FilledForms.textsElsewhere(document);
	}

	/**
	 * What a user is asked before a form is confirmed (<code>scriniariusConfirmForm</code>) that takes the place of one that was confirmed before: what somebody has added to its
	 * payments and is lost, and what may be booked twice then.
	 *
	 * @param document
	 *        The document.
	 * @return The question in the language of the user. Nothing if nothing that is booked is taken back.
	 */
	@Label("Question before a form is confirmed")
	@SideEffectFree
	public static String confirmQuestion(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? null : FilledForms.confirmQuestion(document);
	}

	/**
	 * Confirms the form a language model has filled in, with what was corrected in it, and books it. To be called only for a user who has compared it with the document and has
	 * answered the question of <code>scriniariusConfirmQuestion</code>, if there is one.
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
	 * Removes a form that a language model has filled in and nobody has confirmed. The document is as it was before. If another form of it was confirmed, this one stays, and what is
	 * booked from it.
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

	/**
	 * Why the form of a document that somebody has confirmed cannot be corrected or taken back now.
	 *
	 * @param document
	 *        The document.
	 * @return The reason in the language of the user, nothing if it can.
	 */
	@Label("Why a confirmed form cannot be changed")
	@SideEffectFree
	public static String confirmedFormRefusal(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? null : Parsers.text(FilledForms.changeRefusal(document));
	}

	/**
	 * Makes a form that somebody has confirmed editable again, with the values it has. No language model is asked.
	 *
	 * <p>
	 * It waits for its confirmation then (<code>scriniariusFormToConfirm</code>). What is booked stays until somebody confirms it again.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Correct the confirmed form of a document")
	public static void correctForm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		FilledForms.correct(document);
	}

	/**
	 * Leaves a form that somebody has confirmed as it is, and what is booked from it, though the document has got another file since. That settles the open item
	 * <code>"changedFile"</code> of <code>scriniariusOpenItems</code>.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Keep the confirmed form for the new file")
	public static void leaveForm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		FilledForms.leave(document);
	}

	/**
	 * What a user is asked before a confirmed form is taken back (<code>scriniariusTakeBackForm</code>): how many payments go with it, and what somebody has added to them and is lost.
	 *
	 * @param document
	 *        The document.
	 * @return The question in the language of the user. Nothing if the document has no confirmed form.
	 */
	@Label("Question before a form is taken back")
	@SideEffectFree
	public static String takeBackQuestion(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? null : FilledForms.takeBackQuestion(document);
	}

	/**
	 * Removes a form that somebody has confirmed, and takes back what is booked from it. What other documents state, too, stays. To be called only for a user who has answered the
	 * question of <code>scriniariusTakeBackQuestion</code>.
	 *
	 * @param document
	 *        The document. It is again one that no parser can read.
	 */
	@Label("Take back the confirmed form of a document")
	public static void takeBackForm(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		FilledForms.takeBack(document);
	}

	/**
	 * Notes that a document has got another file. If both show the same pages, a form that a language model has filled in holds for the new one, too.
	 *
	 * @param document
	 *        The document, which has the new file already.
	 * @param before
	 *        The former file.
	 */
	@Label("A document with a filled-in form has another file")
	public static void formFileReplaced(@Mandatory TLObject document, BinaryDataSource before, @UsesSecurity boolean usesSecurity) {
		if (document == null || before == null || BankRecords.part(document) == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		BankImport.fileReplaced(document, before.toData());
	}

}
