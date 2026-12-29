/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;

/**
 * What a parser script extracted from a document.
 *
 * <p>
 * A result is a proposal: nothing is booked. A result with a failed check must not be booked.
 * </p>
 *
 * @param documentType
 *        The document type the document was parsed as.
 * @param parserVersion
 *        The version identifier of the script that produced the result.
 * @param kind
 *        What the document is.
 * @param bank
 *        The name of the bank, e.g. <code>ING</code>.
 * @param account
 *        The account the document belongs to, as the document names it: the account of a statement, the
 *        depot of a settlement. {@link AccountRef.DocumentAccount} if the document does not name it.
 * @param subject
 *        The security the document is about, <code>null</code> if it is about an account.
 * @param date
 *        The date of the document: the last day of the period of a statement, the day the bank has written
 *        a letter, the day the positions of a depot are of. <code>null</code> if there is none.
 * @param period
 *        The time the document covers, <code>null</code> if it is about a single day or event.
 * @param fields
 *        The extracted fields by name. The values are plain data: <code>null</code>, strings,
 *        booleans, {@link java.math.BigDecimal numbers}, {@link java.time.LocalDate dates},
 *        {@link java.time.LocalDateTime date-times}, and lists and string-keyed maps of them.
 * @param transactions
 *        The proposed transactions.
 * @param snapshots
 *        The reference balances read from the document.
 * @param checks
 *        The results of the plausibility checks of the script and of the application.
 */
public record ParseResult(String documentType, String parserVersion, DocumentKind kind, String bank, AccountRef account,
		String subject, LocalDate date, Period period, Map<String, Object> fields,
		List<ProposedTransaction> transactions, List<ProposedSnapshot> snapshots, List<CheckResult> checks) {

	/**
	 * The title of the document in the archive.
	 */
	public ResKey title() {
		return DocumentTitle.of(this);
	}

	/**
	 * The balance the period of a statement begins with, <code>null</code> if the document states none.
	 */
	public ProposedSnapshot openingBalance() {
		return balance(ProposedSnapshot.Role.OPENING);
	}

	/**
	 * The balance the period of a statement ends with, <code>null</code> if the document states none.
	 */
	public ProposedSnapshot closingBalance() {
		return balance(ProposedSnapshot.Role.CLOSING);
	}

	private ProposedSnapshot balance(ProposedSnapshot.Role role) {
		return snapshots.stream().filter(snapshot -> snapshot.role() == role).findFirst().orElse(null);
	}

	/**
	 * This result with the given checks in addition to its own.
	 */
	public ParseResult withChecks(List<CheckResult> additional) {
		if (additional.isEmpty()) {
			return this;
		}
		return new ParseResult(documentType, parserVersion, kind, bank, account, subject, date, period, fields,
			transactions, snapshots, Stream.concat(checks.stream(), additional.stream()).toList());
	}

	/**
	 * Whether all {@link #checks()} passed.
	 */
	public boolean allChecksPassed() {
		return failedChecks().isEmpty();
	}

	/**
	 * The checks that failed.
	 */
	public List<CheckResult> failedChecks() {
		return checks.stream().filter(c -> !c.passed()).toList();
	}

	/**
	 * The check with the given name, <code>null</code> if the script reported none.
	 */
	public CheckResult check(String name) {
		return checks.stream().filter(c -> c.name().equals(name)).findFirst().orElse(null);
	}
}
