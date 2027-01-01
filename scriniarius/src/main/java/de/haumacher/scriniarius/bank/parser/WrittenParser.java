/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Cell;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Line;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Printed;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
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

	private static final String FOREIGN_CODE = "\\b(?:USD|CHF|GBP|JPY|SEK|NOK|DKK|PLN|CZK|HUF|RON|BGN|TRY|CAD|AUD|NZD|CNY|HKD|SGD|ZAR|INR|BRL|MXN|ISK|ILS|THB)\\b";

	private static final Pattern FOREIGN = Pattern.compile("[$£¥]|" + FOREIGN_CODE);

	private static final String CURRENCY_NAME = "(?:[$\u00a3\u00a5]|" + FOREIGN_CODE + "|(?:US-)?Dollar|(?:Schweizer )?Franken|Pfund(?: Sterling)?|Yen|Kronen|Zloty|Forint)";

	/** A label whose value is a currency, or only the value. */
	private static final Pattern IS_FOREIGN = Pattern.compile("(?:.*[:(]\\s*)?" + CURRENCY_NAME + "\\)?");

	private static final Pattern FOREIGN_NAME = Pattern.compile("(?<![\\p{L}\\d])" + CURRENCY_NAME + "(?!\\p{L})");

	/** An account with what it is called, in German and English. */
	private static final Pattern ACCOUNT = Pattern.compile("(?iu)(?:konto|account)(?!\\p{L})");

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
	 *        What was read for each entry, <code>null</code> for a parser without a {@link #kind()}. That one cannot say why a document names a
	 *        security none of whose units is moved.
	 */
	static ParseResult checked(DocumentText document, FormReading form, ParseResult result) {
		boolean isChecked = form != null || result.kind() != DocumentKind.HOLDING_CHANGE;
		return currency(document, form, isChecked ? result.withChecks(DocumentChecks.leftBehind(document, result)) : result);
	}

	private static ParseResult currency(DocumentText document, FormReading form, ParseResult result) {
		if (result.check(CURRENCY) != null) {
			return result;
		}
		String text = text(document);
		if (!EURO.matcher(text).find() && FOREIGN.matcher(text).find()) {
			return result.withChecks(List.of(new CheckResult(CURRENCY, false, "The document names another currency, but not EUR.")));
		}
		String foreign = ofAccount(document, form, result);
		return foreign == null ? result
			: result.withChecks(List.of(new CheckResult(CURRENCY, false, "The account is kept in another currency than EUR: '" + foreign + "'.")));
	}

	/**
	 * What says that a statement is about an account in another currency: a currency as the value of a label, one in a header of the table or
	 * beside a balance or the account. The balances prove its lines nevertheless. <code>null</code> if nothing does. What is printed in a line of the
	 * account may be in any currency, and so may what is printed together with EUR, or with a rate or a price.
	 */
	private static String ofAccount(DocumentText document, FormReading form, ParseResult result) {
		if (result.kind() != DocumentKind.ACCOUNT_STATEMENT && result.kind() != DocumentKind.ACCOUNT_EXPORT) {
			return null;
		}
		List<Line> lines = document.lines().lines();
		Collection<Line> rows = form == null ? PrintedTable.bookings(lines, true) : form.table().rows();
		List<BigDecimal> balances = Stream.of(result.openingBalance(), result.closingBalance()).filter(Objects::nonNull).map(balance -> balance.totalValue().abs()).toList();
		List<String> headers = form == null ? List.of() : form.columns();
		String account = result.account() instanceof AccountRef.Iban own ? own.iban() : null;
		for (Line line : lines) {
			String text = line.text();
			if (!FOREIGN_NAME.matcher(text).find() || rows.contains(line)) {
				continue;
			}
			boolean isWithEuro = EURO.matcher(text).find();
			List<Printed> numbers = line.cells().stream().flatMap(cell -> ValueParsers.printed(cell.text()).stream()).toList();
			boolean isOfBalance = numbers.stream().filter(number -> number.currency() == null ? !isWithEuro : !number.currency().equals("EUR"))
				.anyMatch(number -> balances.stream().anyMatch(balance -> balance.compareTo(number.value().abs()) == 0));
			if (isOfBalance) {
				return ParserDrafter.inLine(text);
			}
			if (isWithEuro || numbers.stream().anyMatch(number -> number.isPercent() || number.value().scale() > 0)) {
				continue;
			}
			boolean isOfAccount = !PrintedLines.isSentence(text) && (ACCOUNT.matcher(text).find() || account != null && text.replaceAll("\\s", "").contains(account));
			boolean isNamed = line.cells().stream().map(Cell::text).anyMatch(cell -> IS_FOREIGN.matcher(cell).matches()
				|| FOREIGN_NAME.matcher(cell).find() && headers.stream().anyMatch(header -> !header.isBlank() && cell.startsWith(header)));
			if (isOfAccount || isNamed) {
				return ParserDrafter.inLine(text);
			}
		}
		return null;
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
