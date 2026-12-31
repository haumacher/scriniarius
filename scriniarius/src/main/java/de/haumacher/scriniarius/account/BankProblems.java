/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.bank.parser.CamtReader;
import de.haumacher.scriniarius.bank.parser.DocumentChecks;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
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
		Map.entry("amounts in EUR", I18NConstants.CHECK_CURRENCY),
		Map.entry("foreign currency lines converted", I18NConstants.CHECK_CONVERSION),
		Map.entry("amounts readable", I18NConstants.CHECK_READABLE),
		Map.entry(DocumentChecks.NUMBERS, I18NConstants.CHECK_NUMBERS),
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
		Map.entry("gross, fee and net", I18NConstants.CHECK_FEES));

	/** What a check says if it passed, by what it says if it failed. */
	private static final Map<ResKey, ResKey> PASSED = Map.ofEntries(
		Map.entry(I18NConstants.CHECK_BALANCES, I18NConstants.PASSED_BALANCES),
		Map.entry(I18NConstants.CHECK_CURRENCY, I18NConstants.PASSED_CURRENCY),
		Map.entry(I18NConstants.CHECK_CONVERSION, I18NConstants.PASSED_CONVERSION),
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

	/** What gives the numbers, with what says the same without them. */
	private static final Map<ResKey, ResKey> DETAILED = Map.of(
		I18NConstants.CHECK_SUM__OPENING_LINES_SUM_CLOSING.fill(null, null, null, null).plain(), I18NConstants.CHECK_BALANCES,
		I18NConstants.CHECK_NET__GROSS_CHARGES_EXPECTED_NET.fill(null, null, null, null).plain(), I18NConstants.CHECK_SETTLEMENT,
		I18NConstants.CHECK_GROSS__QUANTITY_PRICE_PRODUCT_GROSS.fill(null, null, null, null).plain(), I18NConstants.CHECK_SETTLEMENT);

	private BankProblems() {
		// Static utility.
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
		return document.failedChecks().stream().map(check -> check.name().equals(SUM) ? sum(document) : text(check)).distinct().toList();
	}

	/** What a user is told of a failed check. */
	static ResKey text(CheckResult check) {
		ResKey text = CHECKS.get(check.name());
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

	/** The stored reasons in the language of the reader. */
	static String text(String stored) {
		Resources resources = Resources.getInstance();
		return stored == null ? null : restored(stored).stream().map(resources::getString).collect(Collectors.joining("\n"));
	}

}
