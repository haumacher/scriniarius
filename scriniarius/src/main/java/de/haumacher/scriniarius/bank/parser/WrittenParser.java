/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.List;
import java.util.regex.Pattern;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * A parser that is not shipped with the application, but was written by a language model ({@link ParserDrafter}).
 *
 * @param documentType
 *        The document type, e.g. <code>Testbank:Kontoauszug</code>.
 * @param signature
 *        The text of its {@link DocumentSignature}.
 * @param script
 *        The text of its script.
 */
public record WrittenParser(String documentType, String signature, String script) {

	/** The check the shipped parsers have themselves: only amounts in EUR are booked. */
	private static final String CURRENCY = "amounts in EUR";

	private static final Pattern EURO = Pattern.compile("(?i)€|\\beuros?\\b|\\beur\\b");

	private static final Pattern FOREIGN = Pattern.compile(
		"[$£¥]|\\b(?:USD|CHF|GBP|JPY|SEK|NOK|DKK|PLN|CZK|HUF|RON|BGN|TRY|CAD|AUD|NZD|CNY|HKD|SGD|ZAR|INR|BRL|MXN|ISK|ILS|THB)\\b");

	/** The identifier of the version of the script, see {@link ParseResult#parserVersion()}. */
	public String version() {
		return DocumentParser.version(script);
	}

	/** The result with what an author who has seen only one document may not have thought of. */
	static ParseResult checked(DocumentText document, ParseResult result) {
		String text = text(document);
		if (result.check(CURRENCY) != null || EURO.matcher(text).find() || !FOREIGN.matcher(text).find()) {
			return result;
		}
		return result.withChecks(List.of(new CheckResult(CURRENCY, false, "The document names another currency, but not EUR.")));
	}

	/** All texts of the document, each run of a PDF in a line of its own. */
	static String text(DocumentText document) {
		if (!document.isPdf()) {
			String utf8 = document.findText("UTF-8");
			return utf8 == null ? document.text("ISO-8859-15") : utf8;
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
