/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A reference balance of an account a parser script read from a document.
 *
 * @param account
 *        The account by its bank-side identifiers.
 * @param snapshotDate
 *        The day the balance is valid for.
 * @param totalValue
 *        The balance in EUR, <code>null</code> if the document gives none.
 * @param positions
 *        The holdings of a depot, empty for a cash account.
 * @param role
 *        Whether the document states it as the balance its period begins or ends with,
 *        <code>null</code> for any other one.
 */
public record ProposedSnapshot(AccountRef account, LocalDate snapshotDate, BigDecimal totalValue,
		List<ProposedSnapshotPosition> positions, Role role) {

	/**
	 * The balance of a statement of an account a snapshot is.
	 */
	public enum Role {
		/** The balance before the first line. */
		OPENING,

		/** The balance after the last line. */
		CLOSING
	}

	/**
	 * Creates a {@link ProposedSnapshot} without a role.
	 */
	public ProposedSnapshot(AccountRef account, LocalDate snapshotDate, BigDecimal totalValue,
			List<ProposedSnapshotPosition> positions) {
		this(account, snapshotDate, totalValue, positions, null);
	}
}
