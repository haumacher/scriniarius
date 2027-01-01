/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.bank.parser.BankDocuments;
import de.haumacher.scriniarius.bank.parser.CamtReader;
import de.haumacher.scriniarius.bank.parser.DocumentChecks;
import de.haumacher.scriniarius.bank.parser.FormReading;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Problem;
import de.haumacher.scriniarius.bank.parser.PrintedTexts;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Why a document of a bank is not booked, for a reader of any language.
 *
 * <p>
 * The parsers name their checks in English, for those who write them. Here, each has a text a user understands.
 * </p>
 */
final class BankProblems {

	/** The check of a statement that compares its balances with its lines. */
	private static final String SUM = "opening balance + bookings = closing balance";

	/** The texts of the checks by the names the shipped parsers and {@link DocumentChecks} give them. */
	static final Map<String, ResKey> CHECKS = Map.ofEntries(
		Map.entry(SUM, I18NConstants.CHECK_BALANCES),
		Map.entry("running balance", I18NConstants.CHECK_BALANCES),
		Map.entry("balance of the newest line", I18NConstants.CHECK_BALANCES),
		Map.entry("closing balance of the table = closing balance of the header", I18NConstants.CHECK_BALANCES),
		Map.entry("carry-over = running sum", I18NConstants.CHECK_BALANCES),
		Map.entry("closing amount = closing bookings", I18NConstants.CHECK_BALANCES),
		Map.entry(DocumentChecks.BALANCES, I18NConstants.CHECK_BALANCES),
		Map.entry(DocumentChecks.SNAPSHOTS, I18NConstants.CHECK_POSITIONS),
		Map.entry(Parsers.KIND_CHECK, I18NConstants.CHECK_KIND),
		Map.entry(BankDocuments.UNKNOWN_TEXTS, I18NConstants.CHECK_NEW_TEXTS),
		Map.entry("amounts in EUR", I18NConstants.CHECK_CURRENCY),
		Map.entry("foreign currency lines converted", I18NConstants.CHECK_CONVERSION),
		Map.entry(FormReader.CONVERSION, I18NConstants.CHECK_RATE),
		Map.entry("amounts readable", I18NConstants.CHECK_READABLE),
		Map.entry(DocumentChecks.NUMBERS, I18NConstants.CHECK_NUMBERS),
		Map.entry(DocumentChecks.COMPLETE, I18NConstants.CHECK_COMPLETE),
		Map.entry(DocumentChecks.ONE_ACCOUNT, I18NConstants.CHECK_SEVERAL_ACCOUNTS),
		Map.entry(CamtReader.READABLE, I18NConstants.CHECK_FILE),
		Map.entry(CamtReader.ONE_ACCOUNT, I18NConstants.CHECK_ONE_ACCOUNT),
		Map.entry(CamtReader.LINES, I18NConstants.CHECK_LINES),
		Map.entry(CamtReader.REPEATED, I18NConstants.CHECK_REPEATED),
		Map.entry("IBAN check digits", I18NConstants.CHECK_IDENTIFIERS),
		Map.entry(DocumentChecks.IDENTIFIERS, I18NConstants.CHECK_IDENTIFIERS),
		Map.entry("all pages present", I18NConstants.CHECK_PAGES),
		Map.entry("bookings within the period", I18NConstants.CHECK_PERIOD),
		Map.entry("sorting", I18NConstants.CHECK_ORDER),
		Map.entry("lines in order of time", I18NConstants.CHECK_ORDER),
		Map.entry("transaction codes unique", I18NConstants.CHECK_CODES),
		Map.entry("quantity * price = gross value", I18NConstants.CHECK_SETTLEMENT),
		Map.entry("gross value + adjustments = end amount", I18NConstants.CHECK_SETTLEMENT),
		Map.entry("quantity * income per unit = gross amount", I18NConstants.CHECK_SETTLEMENT),
		Map.entry("gross amount - deductions = end amount", I18NConstants.CHECK_SETTLEMENT),
		Map.entry("costs per security add up", I18NConstants.CHECK_COSTS),
		Map.entry("securities = total costs", I18NConstants.CHECK_COSTS),
		Map.entry("service costs + product costs = total costs", I18NConstants.CHECK_COSTS),
		Map.entry("quantity * price = value", I18NConstants.CHECK_POSITIONS),
		Map.entry("sum of position values = total value", I18NConstants.CHECK_POSITIONS),
		Map.entry("number of positions = stated number", I18NConstants.CHECK_POSITIONS),
		Map.entry("position value within depot total", I18NConstants.CHECK_POSITIONS),
		Map.entry("all lines read", I18NConstants.CHECK_POSITIONS),
		Map.entry("quantity * cost price = cost value", I18NConstants.CHECK_POSITIONS),
		Map.entry("value - cost value = gain", I18NConstants.CHECK_POSITIONS),
		Map.entry("cost", I18NConstants.CHECK_POSITIONS),
		Map.entry("gain", I18NConstants.CHECK_POSITIONS),
		Map.entry("kind of movement is known", I18NConstants.CHECK_MOVEMENT),
		Map.entry("order type is known", I18NConstants.CHECK_MOVEMENT),
		Map.entry("direction", I18NConstants.CHECK_MOVEMENT),
		Map.entry("order was deleted", I18NConstants.CHECK_MOVEMENT),
		Map.entry("one security", I18NConstants.CHECK_MOVEMENT),
		Map.entry("ISIN check digit", I18NConstants.CHECK_IDENTIFIERS),
		Map.entry("ISIN check digits", I18NConstants.CHECK_IDENTIFIERS),
		Map.entry("gross, fee and net", I18NConstants.CHECK_FEES),
		Map.entry(FormReader.MISSING + FormReader.SECURITY, I18NConstants.NOT_BOOKED_NO_SECURITY),
		Map.entry(FormReader.MISSING + FormReader.MOVEMENT, I18NConstants.CHECK_MOVEMENT));

	/** The names of the entries of the forms. One of a list is there without the list. */
	private static final Map<String, ResKey> FIELDS = Map.ofEntries(
		Map.entry("bank", I18NConstants.FIELD_BANK),
		Map.entry("portfolio", I18NConstants.FIELD_PORTFOLIO),
		Map.entry("isin", I18NConstants.FIELD_ISIN),
		Map.entry("wkn", I18NConstants.FIELD_WKN),
		Map.entry("security", I18NConstants.FIELD_SECURITY),
		Map.entry("name", I18NConstants.FIELD_SECURITY),
		Map.entry(FormReader.SECURITY, I18NConstants.FIELD_ISIN),
		Map.entry(FormReader.DAY, I18NConstants.FIELD_DAY),
		Map.entry(FormReader.QUANTITY, I18NConstants.FIELD_QUANTITY),
		Map.entry("price", I18NConstants.FIELD_PRICE),
		Map.entry("priceCurrency", I18NConstants.FIELD_PRICE_CURRENCY),
		Map.entry(FormReader.GROSS, I18NConstants.FIELD_GROSS),
		Map.entry("originalAmount", I18NConstants.FIELD_ORIGINAL_AMOUNT),
		Map.entry("originalCurrency", I18NConstants.FIELD_ORIGINAL_CURRENCY),
		Map.entry("exchangeRate", I18NConstants.FIELD_EXCHANGE_RATE),
		Map.entry(FormReader.CHARGES, I18NConstants.FIELD_CHARGES),
		Map.entry(FormReader.NET, I18NConstants.FIELD_NET),
		Map.entry("paymentDay", I18NConstants.FIELD_PAYMENT_DAY),
		Map.entry("iban", I18NConstants.FIELD_IBAN),
		Map.entry("label", I18NConstants.FIELD_LABEL),
		Map.entry("reference", I18NConstants.FIELD_REFERENCE),
		Map.entry("executionTime", I18NConstants.FIELD_EXECUTION_TIME),
		Map.entry(FormReader.MOVEMENT, I18NConstants.FIELD_MOVEMENT),
		Map.entry("split", I18NConstants.FIELD_SPLIT),
		Map.entry(FormReader.REINVESTED, I18NConstants.FIELD_REINVESTED),
		Map.entry("reinvestedPrice", I18NConstants.FIELD_REINVESTED_PRICE),
		Map.entry(FormReader.ABOUT, I18NConstants.FIELD_ABOUT),
		Map.entry(FormReader.PARTS, I18NConstants.FIELD_PARTS),
		Map.entry("accountName", I18NConstants.FIELD_ACCOUNT_NAME),
		Map.entry("from", I18NConstants.FIELD_FROM),
		Map.entry(FormReader.TO, I18NConstants.FIELD_PERIOD),
		Map.entry("openingDay", I18NConstants.FIELD_OPENING_DAY),
		Map.entry(FormReader.OPENING, I18NConstants.FIELD_OPENING),
		Map.entry(FormReader.CLOSING, I18NConstants.FIELD_CLOSING),
		Map.entry("exportedAt", I18NConstants.FIELD_EXPORTED_AT),
		Map.entry(FormReader.LINES, I18NConstants.FIELD_LINES),
		Map.entry(FormReader.POSITIONS, I18NConstants.FIELD_POSITIONS),
		Map.entry(FormReader.TOTAL, I18NConstants.FIELD_TOTAL),
		Map.entry("amount", I18NConstants.FIELD_AMOUNT),
		Map.entry("valueDay", I18NConstants.FIELD_VALUE_DAY),
		Map.entry("counterparty", I18NConstants.FIELD_COUNTERPARTY),
		Map.entry("counterpartyAccount", I18NConstants.FIELD_COUNTERPARTY_ACCOUNT),
		Map.entry("counterpartyBic", I18NConstants.FIELD_COUNTERPARTY_BIC),
		Map.entry("purpose", I18NConstants.FIELD_PURPOSE),
		Map.entry("bookingText", I18NConstants.FIELD_BOOKING_TEXT),
		Map.entry("balance", I18NConstants.FIELD_BALANCE),
		Map.entry("endToEndReference", I18NConstants.FIELD_END_TO_END),
		Map.entry("mandateReference", I18NConstants.FIELD_MANDATE),
		Map.entry("creditorId", I18NConstants.FIELD_CREDITOR),
		Map.entry("value", I18NConstants.FIELD_VALUE),
		Map.entry("cost", I18NConstants.FIELD_COST));

	/** What a check says if it passed, by what it says if it failed. */
	private static final Map<ResKey, ResKey> PASSED = Map.ofEntries(
		Map.entry(I18NConstants.CHECK_BALANCES, I18NConstants.PASSED_BALANCES),
		Map.entry(I18NConstants.CHECK_CURRENCY, I18NConstants.PASSED_CURRENCY),
		Map.entry(I18NConstants.CHECK_CONVERSION, I18NConstants.PASSED_CONVERSION),
		Map.entry(I18NConstants.CHECK_RATE, I18NConstants.PASSED_RATE),
		Map.entry(I18NConstants.CHECK_NUMBERS, I18NConstants.PASSED_NUMBERS),
		Map.entry(I18NConstants.CHECK_READABLE, I18NConstants.PASSED_READABLE),
		Map.entry(I18NConstants.CHECK_FILE, I18NConstants.PASSED_FILE),
		Map.entry(I18NConstants.CHECK_ONE_ACCOUNT, I18NConstants.PASSED_ONE_ACCOUNT),
		Map.entry(I18NConstants.CHECK_LINES, I18NConstants.PASSED_LINES),
		Map.entry(I18NConstants.CHECK_REPEATED, I18NConstants.PASSED_REPEATED),
		Map.entry(I18NConstants.CHECK_IDENTIFIERS, I18NConstants.PASSED_IDENTIFIERS),
		Map.entry(I18NConstants.CHECK_PAGES, I18NConstants.PASSED_PAGES),
		Map.entry(I18NConstants.CHECK_PERIOD, I18NConstants.PASSED_PERIOD),
		Map.entry(I18NConstants.CHECK_ORDER, I18NConstants.PASSED_ORDER),
		Map.entry(I18NConstants.CHECK_CODES, I18NConstants.PASSED_CODES),
		Map.entry(I18NConstants.CHECK_SETTLEMENT, I18NConstants.PASSED_SETTLEMENT),
		Map.entry(I18NConstants.CHECK_COSTS, I18NConstants.PASSED_COSTS),
		Map.entry(I18NConstants.CHECK_POSITIONS, I18NConstants.PASSED_POSITIONS),
		Map.entry(I18NConstants.CHECK_MOVEMENT, I18NConstants.PASSED_MOVEMENT),
		Map.entry(I18NConstants.CHECK_FEES, I18NConstants.PASSED_FEES));

	private static final ResKey MISSING = I18NConstants.CHECK_MISSING__FIELD.fill(null).plain();

	private static final ResKey NOT_READ = I18NConstants.CHECK_NOT_READ__FIELDS.fill(null).plain();

	private static final ResKey NOT_READ_DETAILS = I18NConstants.CHECK_NOT_READ__FIELDS_DETAILS.fill(null, null).plain();

	private static final ResKey NEW_TEXTS = I18NConstants.CHECK_NEW_TEXTS__NUMBER_TEXTS.fill(null, null).plain();

	/** What gives the numbers or texts of the document, with what says the same without them. */
	private static final Map<ResKey, ResKey> DETAILED = Map.of(
		NEW_TEXTS, I18NConstants.CHECK_NEW_TEXTS,
		I18NConstants.CHECK_SUM__OPENING_LINES_SUM_CLOSING.fill(null, null, null, null).plain(), I18NConstants.CHECK_BALANCES,
		I18NConstants.CHECK_NET__GROSS_CHARGES_EXPECTED_NET.fill(null, null, null, null).plain(), I18NConstants.CHECK_SETTLEMENT,
		I18NConstants.CHECK_GROSS__QUANTITY_PRICE_PRODUCT_GROSS.fill(null, null, null, null).plain(), I18NConstants.CHECK_SETTLEMENT);

	private BankProblems() {
		// Static utility.
	}

	/** The name of an entry of a form, as {@link FormReading#errors()} names it. */
	static ResKey field(String entry) {
		int dot = entry.indexOf('.');
		ResKey field = FIELDS.get(entry.substring(dot + 1));
		return dot < 0 ? field
			: entry.startsWith(FormReader.LINES) ? I18NConstants.FIELD_OF_LINE__FIELD.fill(field) : I18NConstants.FIELD_OF_POSITION__FIELD.fill(field);
	}

	/** The entry the check is about, <code>null</code> if it is about something else. */
	private static String entry(CheckResult check) {
		return Stream.of(FormReader.UNREAD, FormReader.MISSING).filter(check.name()::startsWith).map(prefix -> check.name().substring(prefix.length())).findFirst()
			.orElse(null);
	}

	/** The names of all entries that could not be read, in one text. */
	private static ResKey fields(List<CheckResult> checks) {
		return inOne(checks.stream().map(check -> isWithMinus(check) ? I18NConstants.FIELD_WITH_MINUS__FIELD.fill(field(entry(check))) : field(entry(check))).toList());
	}

	private static boolean isWithMinus(CheckResult check) {
		return check.message() != null && check.message().contains(FormReader.WITH_MINUS);
	}

	/** The entry with what was found for it. What its check says is for the author of the parser, and in the language of the model. */
	private static ResKey detailed(CheckResult check) {
		ResKey field = field(entry(check));
		if (isWithMinus(check)) {
			return I18NConstants.FIELD_WITH_MINUS__FIELD.fill(field);
		}
		if (check.name().startsWith(FormReader.MISSING)) {
			return I18NConstants.FIELD_MISSING__FIELD.fill(field);
		}
		String found = check.message() == null ? "" : ParserDrafter.inLine(ParserDrafter.quoted(check.message()));
		return found.isEmpty() ? field : I18NConstants.FIELD_FOUND__FIELD_TEXTS.fill(field, found);
	}

	/** The names of the entries in one text. */
	static ResKey fields(Collection<String> entries) {
		return inOne(entries.stream().map(BankProblems::field).toList());
	}

	private static ResKey inOne(List<ResKey> fields) {
		return inOne(fields, ", ");
	}

	/** Several sentences in one text. */
	static ResKey sentences(Collection<ResKey> sentences) {
		return inOne(sentences, " ");
	}

	private static ResKey inOne(Collection<ResKey> texts, String separator) {
		ResKey.Builder result = ResKey.builder();
		ResourcesModule.getInstance().getSupportedLocales().forEach(locale -> result.add(locale,
			texts.stream().map(Resources.getInstance(locale)::getString).distinct().collect(Collectors.joining(separator))));
		return result.build();
	}

	/**
	 * The names of checks that passed, one in each line, in the language of the reader. What a written parser calls its own
	 * checks stays as it is.
	 */
	static String passed(String names) {
		return names == null ? null : Stream.of(names.split("\n")).map(name -> {
			ResKey text = passedCheck(name);
			return text == null ? name : Resources.getInstance().getString(text);
		}).distinct().collect(Collectors.joining("\n"));
	}

	/** What the check says if it passed, <code>null</code> for one of a written parser. */
	static ResKey passedCheck(String name) {
		ResKey failed = CHECKS.get(name);
		return failed == null ? null : PASSED.get(failed);
	}

	/** The checks of the parser and of what it has read that the document has failed. */
	static List<ResKey> of(ParseResult document) {
		List<CheckResult> unread = document.failedChecks().stream().filter(check -> check.name().startsWith(FormReader.UNREAD) && !CHECKS.containsKey(check.name())).toList();
		Stream<ResKey> others = document.failedChecks().stream().filter(check -> !unread.contains(check)).map(check -> of(document, check));
		return Stream.concat(unread.isEmpty() ? Stream.of() : Stream.of(I18NConstants.CHECK_NOT_READ__FIELDS.fill(fields(unread))), others).distinct().toList();
	}

	private static ResKey of(ParseResult document, CheckResult check) {
		return check.name().equals(SUM) ? sum(document)
			: check.name().equals(BankDocuments.UNKNOWN_TEXTS) ? newTexts(PrintedTexts.apart(check.message()), check.message()) : text(check);
	}

	/**
	 * What speaks against booking the document by the checks of its parser and by further reasons, for the author of the parser and for
	 * a user. All entries that were not read are one problem, and the author is not told: the values of the entries say it.
	 */
	static List<Problem> problems(ParseResult document, List<ResKey> further) {
		List<CheckResult> entries = document.failedChecks().stream().filter(check -> entry(check) != null).toList();
		List<CheckResult> checks = document.failedChecks().stream().filter(check -> entry(check) == null).toList();
		List<ResKey> all = together(checks.stream().map(check -> of(document, check)).distinct().toList(), further);
		List<Problem> result = new ArrayList<>();
		if (!entries.isEmpty()) {
			// The first argument is not shown: it says the same without quoting the document, see general().
			ResKey fields = fields(entries);
			result.add(new Problem(null, I18NConstants.CHECK_NOT_READ__FIELDS_DETAILS.fill(fields, inOne(entries.stream().map(BankProblems::detailed).toList())),
				I18NConstants.CHECK_NOT_READ__FIELDS.fill(fields)));
		}
		Set<String> said = new HashSet<>();
		for (CheckResult check : checks) {
			ResKey reason = of(document, check);
			// With the numbers, if somebody gives them.
			ResKey detailed = all.stream().filter(text -> reason.equals(DETAILED.get(text.plain()))).findFirst().orElse(reason);
			said.add(ResKey.encode(detailed));
			result.add(new Problem("Failed check '" + check.name() + "': " + check.message(), detailed, general(detailed)));
		}
		Resources english = Resources.getInstance(Locale.ENGLISH);
		all.stream().filter(reason -> !said.contains(ResKey.encode(reason))).forEach(reason -> result.add(new Problem(english.getString(reason), reason, general(reason))));
		return result;
	}

	/** The reason without the values of the document, if there is such a text. */
	private static ResKey general(ResKey reason) {
		return reason.plain().equals(NOT_READ_DETAILS) ? I18NConstants.CHECK_NOT_READ__FIELDS.fill(reason.arguments()[0]) : DETAILED.getOrDefault(reason.plain(), reason);
	}

	/** What can be said of the reasons without quoting the document, in one text. <code>null</code> if there is nothing. */
	static ResKey withoutValues(List<ResKey> reasons) {
		Set<ResKey> plain = new LinkedHashSet<>();
		for (ResKey reason : reasons) {
			ResKey general = general(reason);
			if (general.plain().equals(general) || general.plain().equals(MISSING) || general.plain().equals(NOT_READ)) {
				plain.add(general);
			}
		}
		if (plain.isEmpty()) {
			return null;
		}
		return sentences(plain);
	}

	/** What a user is told of a failed check. */
	static ResKey text(CheckResult check) {
		ResKey text = CHECKS.get(check.name());
		if (text == null && entry(check) != null) {
			return I18NConstants.CHECK_MISSING__FIELD.fill(field(entry(check)));
		}
		return text == null ? I18NConstants.CHECK_FAILED__NAME.fill(check.name()) : text;
	}

	/**
	 * All of them once. The same is checked in several ways: of those that give the numbers, the first is enough, and the text
	 * without them says no more.
	 */
	static List<ResKey> together(List<ResKey> first, List<ResKey> second) {
		Map<String, ResKey> all = new LinkedHashMap<>();
		List<ResKey> said = first.stream().map(ResKey::plain).toList();
		Stream.concat(first.stream(), second.stream().filter(text -> !said.contains(text.plain()))).forEach(text -> all.putIfAbsent(ResKey.encode(text), text));
		List.copyOf(all.values()).stream().map(ResKey::plain).filter(DETAILED::containsKey).forEach(text -> all.remove(ResKey.encode(DETAILED.get(text))));
		return List.copyOf(all.values());
	}

	private static ResKey sum(ParseResult document) {
		if (document.openingBalance() == null || document.closingBalance() == null) {
			return I18NConstants.CHECK_BALANCES;
		}
		long opening = Cents.round(document.openingBalance().totalValue().doubleValue());
		long lines = BankLine.of(document).stream().mapToLong(BankLine::amount).sum();
		return sum(opening, lines, Cents.round(document.closingBalance().totalValue().doubleValue()));
	}

	/** That the balances of a statement do not fit its lines. All amounts in cents. */
	static ResKey sum(long opening, long lines, long closing) {
		return I18NConstants.CHECK_SUM__OPENING_LINES_SUM_CLOSING.fill(money(opening), money(lines), money(opening + lines), money(closing));
	}

	/** The amount as the reader writes it. */
	static ResKey money(long cents) {
		ResKey.Builder result = ResKey.builder();
		ResourcesModule.getInstance().getSupportedLocales().forEach(locale -> result.add(locale,
			new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(locale)).format(Cents.toAmount(cents))));
		return result.build();
	}

	/** The form the reasons are stored in. */
	static String stored(List<ResKey> problems) {
		return problems.isEmpty() ? null : problems.stream().map(ResKey::encode).collect(Collectors.joining("\n"));
	}

	/** The reasons {@link #stored(List)} has given that form. */
	static List<ResKey> restored(String stored) {
		return stored == null ? List.of() : Stream.of(stored.split("\n")).map(ResKey::decode).toList();
	}

	/** Whether the reason is one of the stored ones. */
	static boolean names(String stored, ResKey reason) {
		return stored != null && Stream.of(stored.split("\n")).anyMatch(ResKey.encode(reason)::equals);
	}

	/** Whether the stored reasons only say that nobody has confirmed yet that the document is what its parser takes it for. */
	static boolean isUnconfirmed(String stored) {
		return stored != null && restored(stored).stream().map(ResKey::plain).allMatch(reason -> reason.equals(I18NConstants.CHECK_KIND) || reason.equals(NEW_TEXTS));
	}

	/** The stored reasons in the language of the reader. Of many new texts, it names some, see {@link #newTexts(String)}. */
	static String text(String stored) {
		Resources resources = Resources.getInstance();
		return stored == null ? null : restored(stored).stream().map(reason -> {
			List<String> texts = newTexts(reason);
			return texts.isEmpty() ? reason : newTexts(texts, PrintedTexts.inOne(texts));
		}).map(resources::getString).collect(Collectors.joining("\n"));
	}

	private static ResKey newTexts(List<String> texts, String shown) {
		return I18NConstants.CHECK_NEW_TEXTS__NUMBER_TEXTS.fill(Integer.valueOf(texts.size()), shown);
	}

	/** All texts the stored reasons say are in no confirmed document, as they are printed. */
	static List<String> newTexts(String stored) {
		return restored(stored).stream().map(BankProblems::newTexts).flatMap(List::stream).toList();
	}

	private static List<String> newTexts(ResKey reason) {
		return reason.plain().equals(NEW_TEXTS) ? PrintedTexts.apart((String) reason.arguments()[1]) : List.of();
	}

}
