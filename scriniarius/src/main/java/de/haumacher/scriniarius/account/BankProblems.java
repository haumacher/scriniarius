/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.util.Resources;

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

	/** The texts of the checks by the names the parsers of accounts and {@link DocumentChecks} give them. */
	static final Map<String, ResKey> CHECKS = Map.ofEntries(
		Map.entry(SUM, I18NConstants.CHECK_BALANCES),
		Map.entry("running balance", I18NConstants.CHECK_BALANCES),
		Map.entry("balance of the newest line", I18NConstants.CHECK_BALANCES),
		Map.entry("closing balance of the table = closing balance of the header", I18NConstants.CHECK_BALANCES),
		Map.entry("carry-over = running sum", I18NConstants.CHECK_BALANCES),
		Map.entry("closing amount = closing bookings", I18NConstants.CHECK_BALANCES),
		Map.entry(DocumentChecks.BALANCES, I18NConstants.CHECK_BALANCES),
		Map.entry(DocumentChecks.SNAPSHOTS, I18NConstants.CHECK_BALANCES),
		Map.entry(Parsers.KIND_CHECK, I18NConstants.CHECK_KIND),
		Map.entry("amounts in EUR", I18NConstants.CHECK_CURRENCY),
		Map.entry("foreign currency lines converted", I18NConstants.CHECK_CONVERSION),
		Map.entry("amounts readable", I18NConstants.CHECK_READABLE),
		Map.entry(DocumentChecks.NUMBERS, I18NConstants.CHECK_NUMBERS),
		Map.entry("IBAN check digits", I18NConstants.CHECK_IDENTIFIERS),
		Map.entry(DocumentChecks.IDENTIFIERS, I18NConstants.CHECK_IDENTIFIERS),
		Map.entry("all pages present", I18NConstants.CHECK_PAGES),
		Map.entry("bookings within the period", I18NConstants.CHECK_PERIOD),
		Map.entry("sorting", I18NConstants.CHECK_ORDER),
		Map.entry("lines in order of time", I18NConstants.CHECK_ORDER),
		Map.entry("transaction codes unique", I18NConstants.CHECK_CODES),
		Map.entry("gross, fee and net", I18NConstants.CHECK_FEES));

	private BankProblems() {
		// Static utility.
	}

	/** The failed checks of the document. */
	static List<ResKey> of(ParseResult document) {
		List<ResKey> result = new ArrayList<>();
		for (CheckResult check : document.failedChecks()) {
			ResKey text = check.name().equals(SUM) ? sum(document) : CHECKS.get(check.name());
			result.add(text == null ? I18NConstants.CHECK_FAILED__NAME.fill(check.name()) : text);
		}
		// The balances are checked in several ways, one of which gives the numbers.
		boolean numbers = document.failedChecks().stream().anyMatch(check -> check.name().equals(SUM));
		return result.stream().filter(text -> !numbers || text != I18NConstants.CHECK_BALANCES).distinct().toList();
	}

	private static ResKey sum(ParseResult document) {
		if (document.openingBalance() == null || document.closingBalance() == null) {
			return I18NConstants.CHECK_BALANCES;
		}
		long opening = Cents.round(document.openingBalance().totalValue().doubleValue());
		long lines = BankLine.of(document).stream().mapToLong(BankLine::amount).sum();
		long closing = Cents.round(document.closingBalance().totalValue().doubleValue());
		return I18NConstants.CHECK_SUM__OPENING_LINES_SUM_CLOSING.fill(money(opening), money(lines), money(opening + lines), money(closing));
	}

	/** The amount as the reader writes it. */
	private static ResKey money(long cents) {
		ResKey.Builder result = ResKey.builder();
		ResourcesModule.getInstance().getSupportedLocales().forEach(locale -> result.add(locale,
			new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(locale)).format(Cents.toAmount(cents))));
		return result.build();
	}

	/** The form the reasons are stored in. */
	static String stored(List<ResKey> problems) {
		return problems.isEmpty() ? null : problems.stream().map(ResKey::encode).collect(Collectors.joining("\n"));
	}

	/** Whether the reason is one of the stored ones. */
	static boolean names(String stored, ResKey reason) {
		return stored != null && Stream.of(stored.split("\n")).anyMatch(ResKey.encode(reason)::equals);
	}

	/** The stored reasons in the language of the reader. */
	static String text(String stored) {
		Resources resources = Resources.getInstance();
		return stored == null ? null : Stream.of(stored.split("\n")).map(ResKey::decode).map(resources::getString).collect(Collectors.joining("\n"));
	}

}
