/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.util.Set;

/**
 * Reference to an account by the identifiers a bank document gives, never by an application object.
 *
 * <p>
 * Resolving a reference to an account of the application is the job of the booking step.
 * </p>
 */
public sealed interface AccountRef {

	/**
	 * A cash account identified by its IBAN.
	 *
	 * @param iban
	 *        The IBAN without white space.
	 */
	record Iban(String iban) implements AccountRef {
		// Pure data.
	}

	/**
	 * A securities depot as a whole, identified by its number.
	 *
	 * @param depot
	 *        The depot number.
	 */
	record Depot(String depot) implements AccountRef {
		// Pure data.
	}

	/**
	 * The position of one security in a depot.
	 *
	 * @param depot
	 *        The depot number.
	 * @param isin
	 *        The ISIN of the security.
	 * @param wkn
	 *        The WKN of the security, <code>null</code> if the document gives none.
	 * @param name
	 *        The name of the security, <code>null</code> if the document gives none.
	 */
	record DepotPosition(String depot, String isin, String wkn, String name) implements AccountRef {
		// Pure data.
	}

	/**
	 * A category of income or expense that is no account of the bank, e.g. <code>fee</code> or
	 * <code>tax</code>.
	 *
	 * @param category
	 *        The category.
	 * @param label
	 *        The label of the amount in the document (e.g. <code>Provision</code>),
	 *        <code>null</code> if there is none.
	 * @param accountType
	 *        The type of the account of the category (one of {@link #ACCOUNT_TYPES}), used when the booking
	 *        step creates the account. <code>null</code> if the script does not say: the booking
	 *        step then decides by the category and the sign of the first posting.
	 */
	record Category(String category, String label, String accountType) implements AccountRef {

		/** The account types a script may state. */
		public static final Set<String> ACCOUNT_TYPES = Set.of("Asset", "Liability", "Income", "Expense", "Equity");

		/**
		 * Creates a {@link Category} that does not state the type of its account.
		 */
		public Category(String category, String label) {
			this(category, label, null);
		}
	}

	/**
	 * The account the document belongs to, for a document that does not name it (an export without
	 * any identity of its own account). Whoever books it has to know
	 * the account, e.g. because the user names it.
	 */
	record DocumentAccount() implements AccountRef {
		// Pure data.
	}
}
