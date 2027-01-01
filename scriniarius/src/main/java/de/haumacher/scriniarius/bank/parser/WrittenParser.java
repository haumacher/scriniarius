/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.List;
import java.util.regex.Pattern;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * A parser that is not shipped with the application, but was written by a language model ({@link ParserDrafter}).
 *
 * @param documentType
 *        The document type, e.g. <code>Testbank:Kontoauszug</code>.
 * @param kind
 *        What the documents are: the script fills in the form of this kind ({@link de.haumacher.scriniarius.bank.parser.result.FormReader}). <code>null</code> for one that was written
 *        before there were forms, and that returns a whole result as a shipped one does.
 * @param signature
 *        The text of its {@link DocumentSignature}.
 * @param script
 *        The text of its script.
 */
public record WrittenParser(String documentType, DocumentKind kind, String signature, String script) implements DocumentParser.ScriptSource {

	/** The check the shipped parsers have themselves: only amounts in EUR are booked. */
	private static final String CURRENCY = "amounts in EUR";

	private static final Pattern EURO = Pattern.compile("(?i)€|\\beuros?\\b|\\beur\\b");

	private static final Pattern FOREIGN = Pattern.compile(
		"[$£¥]|\\b(?:USD|CHF|GBP|JPY|SEK|NOK|DKK|PLN|CZK|HUF|RON|BGN|TRY|CAD|AUD|NZD|CNY|HKD|SGD|ZAR|INR|BRL|MXN|ISK|ILS|THB)\\b");

	@Override
	public String script(String type) {
		return documentType.equals(type) ? script : null;
	}

	@Override
	public DocumentKind form(String type) {
		return kind;
	}

	/** The identifier of the version of the script, see {@link ParseResult#parserVersion()}. */
	public String version() {
		return DocumentParser.version(script);
	}

	/**
	 * The result with what an author who has seen only one document may not have thought of.
	 *
	 * @param form
	 *        See {@link #kind()}. A parser without one cannot say why a document names a security none of whose units is moved.
	 */
	static ParseResult checked(DocumentText document, DocumentKind form, ParseResult result) {
		boolean isChecked = form != null || result.kind() != DocumentKind.HOLDING_CHANGE;
		ParseResult checked = form == null ? result.withChecks(DocumentChecks.otherKind(document, result)) : result;
		return currency(document, isChecked ? checked.withChecks(DocumentChecks.leftBehind(document, checked)) : checked);
	}

	private static ParseResult currency(DocumentText document, ParseResult result) {
		String text = text(document);
		if (result.check(CURRENCY) != null || EURO.matcher(text).find() || !FOREIGN.matcher(text).find()) {
			return result;
		}
		return result.withChecks(List.of(new CheckResult(CURRENCY, false, "The document names another currency, but not EUR.")));
	}

	/** All texts of the document, each run of a PDF in a line of its own. */
	static String text(DocumentText document) {
		if (!document.isPdf()) {
			return document.text();
		}
		StringBuilder result = new StringBuilder();
		for (PageText page : document.pages()) {
			for (TextRun run : page.runs()) {
				result.append(run.text()).append('\n');
			}
		}
		return result.toString();
	}

}
