/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.bank.parser.ParserScripts;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.DocumentTitle;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * What the archive shows of a document of a bank, in the language of the user.
 */
final class BankDescription {

	/** The English names of the kinds of documents, which administrators may have renamed or deleted. */
	private static final String STATEMENT = "Statement";

	private static final String SETTLEMENT = "Securities settlement";

	private static final String LETTER = "Letter";

	private BankDescription() {
		// Static utility.
	}

	static Map<String, Object> of(ParseResult document) {
		LocalDate until = document.period() == null || document.period().from() == null ? null : document.period().to();
		boolean isAccount = isAccount(document.kind());
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("title", DocumentTitle.text(document, Resources.getInstance().getLocale()));
		result.put("date", text(document.date()));
		result.put("from", until == null ? null : text(DocumentTitle.firstDay(document)));
		result.put("until", text(until));
		result.put("kind", isAccountFees(document) ? LETTER : kind(document.kind()));
		result.put("bank", document.bank());
		result.put("bankOtherNames", ParserScripts.otherNames(document.documentType()));
		result.put("numbers", numbers(document.account()));
		result.put("iban", document.account() instanceof AccountRef.Iban iban ? iban.iban() : null);
		result.put("depot", document.account() instanceof AccountRef.Depot depot ? depot.depot() : document.account() instanceof AccountRef.DepotPosition position ? position.depot() : null);
		result.put("isAccount", Boolean.valueOf(isAccount));
		result.put("accountName", isAccount ? accountName(document) : null);
		return result;
	}

	/** The fees of an account in a year: unlike a statement, that is not its state. */
	private static boolean isAccountFees(ParseResult document) {
		return document.kind() == DocumentKind.COST_REPORT && document.account() instanceof AccountRef.Iban;
	}

	static boolean isAccount(DocumentKind kind) {
		return kind == DocumentKind.ACCOUNT_STATEMENT || kind == DocumentKind.ACCOUNT_EXPORT;
	}

	private static String text(LocalDate day) {
		return day == null ? null : day.toString();
	}

	private static String kind(DocumentKind kind) {
		return switch (kind) {
			case ACCOUNT_STATEMENT, ACCOUNT_EXPORT, DEPOT_STATEMENT, DEPOT_VALUATION, HOLDING, COST_REPORT -> STATEMENT;
			case PURCHASE, SALE, DIVIDEND, DISTRIBUTION, INTEREST, ADVANCE_TAX, HOLDING_CHANGE, ORDER_CONFIRMATION, ORDER_CANCELLATION -> SETTLEMENT;
		};
	}

	/** The bank and what it calls the kind of the account, e.g. "ING Girokonto". */
	private static String accountName(ParseResult document) {
		return Stream.of(document.bank(), accountType(document)).filter(Objects::nonNull).reduce((bank, name) -> bank + " " + name).orElse(null);
	}

	/** What the bank calls the account or its kind, <code>null</code> if it does not say. */
	static String accountType(ParseResult document) {
		return Stream.of("accountType", "accountName").map(document.fields()::get).filter(String.class::isInstance).map(String.class::cast)
			.map(String::strip).filter(name -> !name.isEmpty()).findFirst().orElse(null);
	}

	private static List<Map<String, Object>> numbers(AccountRef account) {
		List<Map<String, Object>> result = new ArrayList<>();
		switch (account) {
			case AccountRef.Iban stated -> {
				String iban = stated.iban();
				result.add(number(I18NConstants.NUMBER_IBAN, iban));
				if (iban.startsWith("DE") && iban.length() == 22) {
					// Letters of the bank and direct debits often name the account by its number only.
					String number = iban.substring(12).replaceFirst("^0+", "");
					if (!number.isEmpty()) {
						result.add(number(I18NConstants.NUMBER_ACCOUNT, number));
					}
				}
			}
			case AccountRef.Depot depot -> result.add(number(I18NConstants.NUMBER_DEPOT, depot.depot()));
			case AccountRef.DepotPosition position -> result.add(number(I18NConstants.NUMBER_DEPOT, position.depot()));
			case null, default -> {
				// The document names none.
			}
		}
		return result;
	}

	private static Map<String, Object> number(ResKey label, String number) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("label", Resources.getInstance().getString(label));
		result.put("number", number);
		return result;
	}

}
