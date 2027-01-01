/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.impl.TransientObjectFactory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.ParserReplacement.Extent;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.ParserScripts;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.filing.FilingFunctions;

/**
 * Functions for TL-Script about parsers the language model writes for documents of banks ({@link Parsers}).
 *
 * <p>
 * The parsers themselves are visible to administrators only. What a user learns about one is told here, and only to
 * somebody who may see the document.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class WrittenParserFunctions extends TLScriptFunctions {

	/**
	 * Why the language model cannot write a parser for a document.
	 *
	 * @param document
	 *        The document.
	 * @return The reason in the language of the user, nothing if it can.
	 */
	@Label("Why no parser can be written")
	@SideEffectFree
	public static String parserRefusal(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? null : Parsers.text(ParserRequests.refusal(document));
	}

	/**
	 * The checks that passed when a written parser was run on the document it was written for, one in each line, in the
	 * language of the user. What the parser calls its own checks stays as it is.
	 *
	 * @param parser
	 *        The parser.
	 */
	@Label("Passed checks of a parser")
	@SideEffectFree
	public static String parserChecks(@Mandatory TLObject parser, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(parser, usesSecurity) ? null : BankProblems.passed((String) parser.tValueByName(Parsers.CHECKS));
	}

	/**
	 * Has the language model write a parser for a document of a bank that no parser can read, or for an administrator a better
	 * one.
	 *
	 * <p>
	 * This is done in the background after the commit and may take several minutes; <code>scriniariusParserProgress</code>
	 * tells how far it is. The parser is a draft: it is used for nothing until an administrator releases it. Then the
	 * document is read again, and with it all others the parser fits. The call fails with a message if no parser can be
	 * written (<code>scriniariusParserRefusal</code>).
	 * </p>
	 *
	 * @param document
	 *        The document.
	 * @param remark
	 *        What the language model is to do better than in the former parser for the document.
	 */
	@Label("Have a parser written")
	public static void writeParser(@Mandatory TLObject document, String remark, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		var refusal = ParserRequests.refusal(document);
		if (refusal != null) {
			throw new TopLogicException(refusal);
		}
		ParserRequests.create(document, remark);
	}

	/**
	 * Whether the current user can have the assistant correct the parser that has read a document: the language model has written it, and there is
	 * one that answers.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Whether the parser of a document can be corrected")
	@SideEffectFree
	public static boolean canCorrectParser(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return !BankFunctions.isHidden(document, usesSecurity) && BankFunctions.mayChange(document, usesSecurity) && FilingFunctions.hasModel() && Corrections.isPossible(document);
	}

	/**
	 * How the written parser of a document reads it: the expression of each entry, what it finds, what is wrong, the text of the document, and
	 * how an expression is written.
	 *
	 * <p>
	 * The text is for the assistant that corrects the parser with <code>scriniariusTryParser</code> and <code>scriniariusCorrectParser</code>.
	 * </p>
	 *
	 * @param document
	 *        The document. Its parser is the one that waits for its release, or the one that has read it.
	 * @return An English text, also if there is no such parser or none that can be corrected.
	 */
	@Label("How a parser reads a document")
	@SideEffectFree
	public static String parserEntries(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity)) {
			return null;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		return Corrections.describe(document);
	}

	/**
	 * What the written parser of a document would read with other expressions for some entries, there and in other documents it has read.
	 * Nothing is stored.
	 *
	 * @param document
	 *        The document.
	 * @param entries
	 *        The entries to change or to add, as in the script of the parser: the name, a colon and the expression. Entries that are not
	 *        named stay.
	 * @param leaveOut
	 *        The names of the entries the parser is to do without, separated by commas.
	 * @return An English text with the changed values, the problems, and why this could not be saved.
	 */
	@Label("Try a correction of a parser")
	@SideEffectFree
	public static String tryParser(@Mandatory TLObject document, String entries, String leaveOut, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity)) {
			return null;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		return Corrections.tryOut(document, entries, leaveOut);
	}

	/**
	 * Saves a correction of the written parser of a document. It is a draft: the parser stays in use as it is until an administrator releases the
	 * corrected one.
	 *
	 * <p>
	 * It is not saved if a check fails, if an expression has a value of the document in it, or if a document is not read any more that was read
	 * before.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 * @param entries
	 *        As for <code>scriniariusTryParser</code>.
	 * @param leaveOut
	 *        As for <code>scriniariusTryParser</code>.
	 * @return A dictionary that says whether it was <code>saved</code>, with an English <code>text</code> that says what has changed or why it
	 *         was not.
	 */
	@Label("Save a correction of a parser")
	public static Map<String, Object> correctParser(@Mandatory TLObject document, String entries, String leaveOut, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return null;
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		return Corrections.save(document, entries, leaveOut);
	}

	/**
	 * What the release of a parser changes that is used instead of another one.
	 *
	 * <p>
	 * For this, the newest documents the other one has read are read with both. Nothing is stored.
	 * </p>
	 *
	 * @param parser
	 *        A parser that waits for its release, or is switched off and may be released again.
	 * @return A dictionary with a <code>text</code> in the language of the user and the <code>changes</code>: for each value that is another one a
	 *         <code>scriniarius:ParserChange</code>, of the documents the user has access to. Nothing if no other parser is concerned, and for anybody but administrators.
	 */
	@Label("What the release of a parser changes")
	@SideEffectFree
	public static Map<String, Object> parserReplacement(@Mandatory TLObject parser) {
		Extent extent = parser == null || parser.tTransient() || !Parsers.isKeeper() ? null : ParserReplacement.extent(parser);
		return extent == null ? null : Map.of("text", Parsers.text(extent.text()), "changes", extent.changes());
	}

	/**
	 * Why a document of a bank stays as it was booked, although it is read otherwise now, or that it was read by a parser that does not take the place of the former one.
	 *
	 * @param document
	 *        The document.
	 * @return The reason in the language of the user. Nothing if it follows its parser.
	 */
	@Label("Why a document does not follow its parser")
	@SideEffectFree
	public static String keptReason(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		Object reason = isUnknown(document, usesSecurity) ? null : BankRecords.part(document).tValueByName(ParserReplacement.KEPT);
		return reason == null ? null : ParserReplacement.isElsewhere(reason) ? Parsers.text(I18NConstants.READ_ELSEWHERE__TYPE.fill(BankRecords.part(document).tValueByName(Parsers.DOCUMENT_TYPE)))
			: MetaLabelProvider.INSTANCE.getLabel(reason);
	}

	/**
	 * What the parser in use reads otherwise in a document that stays as a former one has read it. The file is read for that, and nothing is stored.
	 *
	 * @param document
	 *        The document.
	 * @return A <code>scriniarius:ParserChange</code> for each value that is another one. Nothing if the document follows its parser.
	 */
	@Label("What a parser reads differently in a document")
	@SideEffectFree
	public static List<TLObject> readDifferences(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return isUnknown(document, usesSecurity) ? List.of() : ParserReplacement.differences(document);
	}

	/**
	 * What a user is asked before a document is booked again (<code>scriniariusBookAgain</code>): what somebody has added to its payments and is lost, and what may be booked
	 * twice then.
	 *
	 * @param document
	 *        A document that is an open item since it is read differently.
	 */
	@Label("Question before a document is booked again")
	@SideEffectFree
	public static String bookAgainQuestion(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return isUnknown(document, usesSecurity) ? null : ParserReplacement.question(document);
	}

	/**
	 * Books a document as the parser in use reads it instead of a former one. What only this document has brought and is read differently is taken back. To be called by
	 * <code>scriniariusBookAgain</code>, which also changes what the document itself shows.
	 *
	 * @param document
	 *        The document.
	 * @return A dictionary with what was read <code>before</code> and <code>now</code>.
	 */
	@Label("Book a document as its parser reads it now")
	public static Map<String, Object> bookAsRead(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		BankFunctions.checkMayChange(document, usesSecurity);
		ParserReplacement.Reading reading = ParserReplacement.replace(document);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("before", reading.before());
		result.put("now", reading.now());
		return result;
	}

	/** Whether the document is none of a bank, or the user may not see it. */
	private static boolean isUnknown(TLObject document, boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) || BankRecords.part(document) == null;
	}

	/**
	 * What has become of the parser somebody has asked for, or of the form the language model is to fill in itself (<code>scriniariusFillForm</code>).
	 *
	 * @param document
	 *        The document.
	 * @return Nothing if nobody has asked for one. Otherwise a dictionary with the <code>text</code> that says it in the
	 *         language of the user, whether it is about the <code>form</code> and not about a parser, whether it is <code>running</code>, whether it has <code>failed</code>, whether there is a
	 *         parser that <code>waits</code> for its release, and for an administrator this <code>parser</code>.
	 */
	@Label("Progress of a parser")
	@SideEffectFree
	public static Map<String, Object> parserProgress(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		String text = BankFunctions.isHidden(document, usesSecurity) ? null : ParserRequests.progress(document);
		if (text == null) {
			return null;
		}
		TLObject request = ParserRequests.of(document);
		TLObject draft = ParserRequests.isRunning(request) ? null : Parsers.draftOf(document);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("text", text);
		result.put("form", Boolean.valueOf(ParserRequests.isForForm(request)));
		result.put("running", Boolean.valueOf(ParserRequests.isRunning(request)));
		result.put("failed", Boolean.valueOf(ParserRequests.isFailed(request)));
		result.put("waits", Boolean.valueOf(draft != null && !ParserRequests.isFailed(request)));
		result.put("parser", draft != null && Parsers.isKeeper() ? draft : null);
		return result;
	}

	/**
	 * What a written parser reads in the document it was written for. Nothing is stored of it.
	 *
	 * @param document
	 *        The document.
	 * @param parser
	 *        The parser. Without one, it is the one that waits for its release. Only administrators can name one.
	 * @return Nothing for a document the current user may not see, without such a parser, and if the parser does not fit it
	 *         any more. Otherwise a dictionary with the <code>problems</code> that keep the parser from being released, a text, and
	 *         with <code>kind</code>, <code>bank</code>, the <code>account</code> as stated, the period <code>from</code> and
	 *         <code>to</code>, the balances <code>opening</code> and <code>closing</code>. The <code>form</code> it fills in is a
	 *         transient <code>scriniarius:BankDocument</code>, with the <code>lines</code> of an account, the
	 *         <code>settlements</code> and the <code>positions</code> of a portfolio also on their own. If the script fails, there
	 *         are only the problems.
	 */
	@Label("What a parser reads")
	@SideEffectFree
	public static Map<String, Object> parserResult(@Mandatory TLObject document, TLObject parser, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity) || parser != null && !Parsers.isKeeper()) {
			return null;
		}
		TLObject read = parser == null ? Parsers.draftOf(document) : parser;
		Trial trial = read == null || read.tTransient() ? null : ParserRequests.result(document, read);
		if (trial == null) {
			return null;
		}
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("problems", BankProblems.text(BankProblems.stored(trial.reasons())));
		String leftOut = (String) read.tValueByName(Parsers.LEFT_OUT);
		values.put("leftOut", leftOut == null ? null : Parsers.text(BankProblems.fields(List.of(leftOut.split("\n")))));
		ParseResult result = trial.result();
		if (result == null) {
			return values;
		}
		Coverage coverage = Coverage.of(result);
		BankForm stated = BankForm.of(result);
		TLObject form = BankForms.preview(stated);
		values.put("kind", Parsers.text(result.kind().label()));
		values.put("bank", result.bank());
		values.put("account", BankImport.stated(result.account()));
		values.put("from", Days.stored(coverage.from()));
		values.put("to", Days.stored(stated.day()));
		values.put("opening", amount(coverage.opening()));
		values.put("closing", amount(coverage.closing()));
		values.put("form", form);
		values.put(BankForms.LINES, parts(form, BankForms.LINES));
		values.put(BankForms.SETTLEMENTS, parts(form, BankForms.SETTLEMENTS));
		values.put(SecurityImport.POSITIONS, parts(form, SecurityImport.POSITIONS));
		return values;
	}

	private static Double amount(Coverage.Balance balance) {
		return balance == null ? null : Double.valueOf(Cents.toAmount(balance.cents()));
	}

	/** The parts of a form, none if a form of this type has no such parts. */
	private static List<TLObject> parts(TLObject form, String reference) {
		return form.tType().getPart(reference) == null ? List.of() : List.copyOf(Payments.objects(form.tValueByName(reference)));
	}

	/**
	 * How a parser written for a document does with the other documents of the area it fits.
	 *
	 * @param document
	 *        The document.
	 * @return A sentence with their number, and how many of them are read completely. Nothing if there are no others.
	 */
	@Label("Other documents a written parser fits")
	@SideEffectFree
	public static String parserTrials(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(document, usesSecurity) ? null : ParserRequests.trials(document);
	}

	/**
	 * What came out when a written parser was tried.
	 *
	 * @param tried
	 *        An attempt of the language model (<code>scriniarius:ParserRound</code>), or another document the parser fits
	 *        (<code>scriniarius:ParserTrial</code>).
	 * @return Why the parser cannot be used for that, or that it can, in the language of the user.
	 */
	@Label("Result of trying a parser")
	@SideEffectFree
	public static String parserReason(@Mandatory TLObject tried, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(tried, usesSecurity) ? null : ParserRequests.reason(tried);
	}

	/**
	 * The parsers for documents of banks: those of the application and those the language model has written.
	 *
	 * @return Objects of the type <code>scriniarius:Parser</code>, transient ones without a script for those of the
	 *         application. Nothing for anybody but administrators.
	 */
	@Label("Parsers")
	@SideEffectFree
	public static List<TLObject> parsers() {
		if (!Parsers.isKeeper()) {
			return List.of();
		}
		List<TLObject> result = new ArrayList<>(Parsers.all());
		for (String type : ParserScripts.documentTypes()) {
			result.add(shipped(type));
		}
		return result;
	}

	private static TLObject shipped(String type) {
		TLObject shipped = TransientObjectFactory.INSTANCE.createObject((TLClass) TLModelUtil.findType(Parsers.TYPE));
		shipped.tUpdateByName(Parsers.DOCUMENT_TYPE, type);
		shipped.tUpdateByName(Parsers.STATE, Parsers.state(Parsers.ACTIVE));
		return shipped;
	}

	/**
	 * A parser of the application with its script and with what it knows a document by.
	 *
	 * @param parser
	 *        One of <code>scriniariusParsers</code>.
	 * @return A transient object of the type <code>scriniarius:Parser</code>. Nothing for a written parser, and for anybody
	 *         but administrators.
	 */
	@Label("Parser of the application with its script")
	@SideEffectFree
	public static TLObject shippedParser(@Mandatory TLObject parser) throws IOException {
		if (!Parsers.isKeeper() || !isShippedParser(parser)) {
			return null;
		}
		String type = (String) parser.tValueByName(Parsers.DOCUMENT_TYPE);
		if (!ParserScripts.documentTypes().contains(type)) {
			return null;
		}
		TLObject result = shipped(type);
		result.tUpdateByName(Parsers.SIGNATURE, ParserScripts.INSTANCE.signatureText(type));
		result.tUpdateByName(Parsers.SCRIPT, ParserScripts.INSTANCE.script(type));
		return result;
	}

	/**
	 * Whether a parser comes with the application, so that nobody can change anything about it.
	 *
	 * @param parser
	 *        One of <code>scriniariusParsers</code>.
	 */
	@Label("Whether a parser comes with the application")
	@SideEffectFree
	public static boolean isShippedParser(@Mandatory TLObject parser) {
		return parser != null && parser.tTransient();
	}

	/**
	 * The parser of the application that reads the document, too, for which another parser was written.
	 *
	 * @param parser
	 *        The written parser.
	 * @return Nothing if there is none, if the document is not there any more, and for anybody but administrators. Otherwise a
	 *         dictionary with the <code>documentType</code> of the parser of the application, and whether all its checks
	 *         <code>passed</code>.
	 */
	@Label("Parser of the application for the same document")
	@SideEffectFree
	public static Map<String, Object> shippedAlternative(@Mandatory TLObject parser) {
		ParseResult result = parser == null || parser.tTransient() || !Parsers.isKeeper() ? null : Parsers.shippedFor(parser);
		return result == null ? null
			: Map.of("documentType", result.documentType(), "passed", Boolean.valueOf(result.failedChecks().isEmpty()));
	}

	/**
	 * Whether a document is not booked for the only reason that an administrator has not confirmed it for the parser that has read it: no
	 * document of its kind was released, or it has texts that are in no confirmed one.
	 *
	 * @param document
	 *        The document.
	 * @return <code>true</code> only for a user who can confirm it with <code>scriniariusReleaseKind</code>.
	 */
	@Label("Whether a document can be confirmed for its parser")
	@SideEffectFree
	public static boolean canReleaseKind(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return !BankFunctions.isHidden(document, usesSecurity) && Parsers.isKeeper() && Parsers.unreleased(document) != null;
	}

	/**
	 * The texts of a document that are in no confirmed document of its parser, all of them as they are printed. They are the reason why it is not
	 * booked.
	 *
	 * @param document
	 *        The document.
	 * @return The texts in the order of the document, empty if there are none.
	 */
	@Label("New texts of a document")
	@SideEffectFree
	public static List<String> newTexts(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		TLObject part = BankFunctions.isHidden(document, usesSecurity) ? null : BankRecords.part(document);
		return part == null ? List.of() : BankProblems.newTexts((String) part.tValueByName("problem"));
	}

	/**
	 * Confirms that a document is what the parser that has read it takes it for. This releases its kind, and its texts count as known. The
	 * document is read again and booked, and so are others that waited for the same. Only administrators can do that.
	 *
	 * @param document
	 *        A document that is not booked since its kind is not released or it has new texts.
	 */
	@Label("Confirm a document for its parser")
	public static void releaseKind(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (!Parsers.isKeeper()) {
			throw new TopLogicException(I18NConstants.ERROR_PARSER_ADMINISTRATORS);
		}
		BankFunctions.checkMayChange(document, usesSecurity);
		TLObject parser = Parsers.unreleased(document);
		ParseResult result = parser == null ? null : BankImport.read(document);
		if (result != null && !newTexts(document, usesSecurity).containsAll(BankProblems.newTexts(BankProblems.stored(BankProblems.of(result))))) {
			throw new TopLogicException(I18NConstants.ERROR_NEW_TEXTS);
		}
		if (result == null || !Parsers.confirm(parser, document)) {
			throw new TopLogicException(I18NConstants.ERROR_KIND_RELEASED);
		}
		Parsers.releaseKinds(parser, result);
		Parsers.queueFailed(parser);
	}

	/**
	 * Notes that a parser has read a document: it needs none any more, and a request for one goes.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("A parser has read the document")
	public static void parserFound(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		BankFunctions.checkMayChange(document, usesSecurity);
		ParserRequests.settle(document);
	}

	/**
	 * Takes back the request for a parser, also while it is being written.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Take back the request for a parser")
	public static void withdrawParser(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		BankFunctions.checkMayChange(document, usesSecurity);
		TLObject request = ParserRequests.of(document);
		if (request != null) {
			ParserRequests.remove(request);
		}
	}

}
