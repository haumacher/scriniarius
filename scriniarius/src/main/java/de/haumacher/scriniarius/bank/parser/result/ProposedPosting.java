/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A posting a parser script proposes: a movement on one account with everything the document says
 * about it.
 *
 * <p>
 * Sign convention: a positive amount or value increases what the account holds (a debit: securities
 * or money received, an expense paid), a negative one decreases it (a credit: money paid, securities
 * delivered, a discount received).
 * </p>
 *
 * <p>
 * The {@link #bankAttributes() bank attributes} are what the bank states about the movement, each
 * under its name. Their names and
 * types are {@link #BANK_ATTRIBUTES}; an attribute the document does not state has no entry.
 * </p>
 *
 * @param account
 *        The account by its bank-side identifiers.
 * @param amount
 *        The amount in the commodity of the account: EUR for a cash or category account, the number
 *        of shares for a depot position.
 * @param value
 *        The value in EUR. The values of the postings of a transaction sum up to zero.
 * @param memo
 *        A remark, <code>null</code> for none.
 * @param sourceLineHash
 *        The stable identity of the line of the document the posting was read from: the same line has the same value in every export that
 *        contains it, so that it is booked once. <code>null</code> for a document that is imported
 *        as a whole.
 * @param sourceLine
 *        The position of the line in its document, counted from the oldest line (1) to the newest,
 *        whichever way the document is sorted. It gives the
 *        lines of one day an order and is comparable within one document only. <code>null</code>
 *        if the document has no lines.
 * @param bankAttributes
 *        What the bank states about the movement, by attribute name; without <code>null</code>
 *        values.
 * @param instrument
 *        The security a posting on another account than its position is for (the income of a
 *        dividend, its taxes); <code>null</code> for none.
 */
public record ProposedPosting(AccountRef account, BigDecimal amount, BigDecimal value, String memo,
		String sourceLineHash, Integer sourceLine, Map<String, Object> bankAttributes, Security instrument) {

	/**
	 * A security by its bank-side identifiers.
	 *
	 * @param isin
	 *        The ISIN.
	 * @param wkn
	 *        The WKN, <code>null</code> if not stated.
	 * @param name
	 *        The name, <code>null</code> if not stated.
	 */
	public record Security(String isin, String wkn, String name) {
		// Pure data.
	}

	/**
	 * The bank attributes of a posting, each with the type of its value in
	 * a result: {@link LocalDate}, {@link String}, {@link BigDecimal} or {@link LocalDateTime}.
	 */
	public static final Map<String, Class<?>> BANK_ATTRIBUTES;

	static {
		Map<String, Class<?>> attributes = new LinkedHashMap<>();
		attributes.put("bookingDate", LocalDate.class);
		attributes.put("valueDate", LocalDate.class);
		attributes.put("counterparty", String.class);
		attributes.put("counterpartyAccount", String.class);
		attributes.put("counterpartyBic", String.class);
		attributes.put("counterpartyEmail", String.class);
		attributes.put("purpose", String.class);
		attributes.put("bookingText", String.class);
		attributes.put("reference", String.class);
		attributes.put("relatedReference", String.class);
		attributes.put("invoiceNumber", String.class);
		attributes.put("endToEndReference", String.class);
		attributes.put("mandateReference", String.class);
		attributes.put("creditorId", String.class);
		attributes.put("statedBalance", BigDecimal.class);
		attributes.put("originalAmount", BigDecimal.class);
		attributes.put("originalCurrency", String.class);
		attributes.put("exchangeRate", BigDecimal.class);
		attributes.put("price", BigDecimal.class);
		attributes.put("tradingVenue", String.class);
		attributes.put("executionTime", LocalDateTime.class);
		attributes.put("statedGain", BigDecimal.class);
		BANK_ATTRIBUTES = Collections.unmodifiableMap(attributes);
	}

	/**
	 * Creates a {@link ProposedPosting}.
	 *
	 * @throws IllegalArgumentException
	 *         If an entry of the bank attributes has an unknown name or a value of another type than
	 *         {@link #BANK_ATTRIBUTES} says.
	 */
	public ProposedPosting {
		Map<String, Object> copy = new LinkedHashMap<>();
		for (String name : BANK_ATTRIBUTES.keySet()) {
			Object attribute = bankAttributes.get(name);
			if (attribute == null) {
				continue;
			}
			if (!BANK_ATTRIBUTES.get(name).isInstance(attribute)) {
				throw new IllegalArgumentException("Bank attribute '" + name + "' must be a "
					+ BANK_ATTRIBUTES.get(name).getSimpleName() + ", found " + attribute.getClass().getSimpleName());
			}
			copy.put(name, attribute);
		}
		for (String name : bankAttributes.keySet()) {
			if (!BANK_ATTRIBUTES.containsKey(name)) {
				throw new IllegalArgumentException("Unknown bank attribute '" + name + "'");
			}
		}
		bankAttributes = Collections.unmodifiableMap(copy);
	}

	/**
	 * Creates a {@link ProposedPosting} that names no security.
	 */
	public ProposedPosting(AccountRef account, BigDecimal amount, BigDecimal value, String memo, String sourceLineHash,
			Integer sourceLine, Map<String, Object> bankAttributes) {
		this(account, amount, value, memo, sourceLineHash, sourceLine, bankAttributes, null);
	}

	/**
	 * Creates a {@link ProposedPosting} without row key, position and bank attributes.
	 */
	public ProposedPosting(AccountRef account, BigDecimal amount, BigDecimal value, String memo) {
		this(account, amount, value, memo, null, null, Map.of(), null);
	}

	/**
	 * This posting for the given security.
	 */
	public ProposedPosting withInstrument(Security security) {
		return new ProposedPosting(account, amount, value, memo, sourceLineHash, sourceLine, bankAttributes, security);
	}

	/**
	 * This posting with the given bank attribute; <code>null</code> removes it.
	 */
	public ProposedPosting with(String name, Object attribute) {
		Map<String, Object> attributes = new LinkedHashMap<>(bankAttributes);
		attributes.put(name, attribute);
		return new ProposedPosting(account, amount, value, memo, sourceLineHash, sourceLine, attributes, instrument);
	}

	/**
	 * This posting with the given row key.
	 */
	public ProposedPosting withSourceLineHash(String rowKey) {
		return new ProposedPosting(account, amount, value, memo, rowKey, sourceLine, bankAttributes, instrument);
	}

	/**
	 * This posting with the given position in its document.
	 */
	public ProposedPosting withSourceLine(Integer line) {
		return new ProposedPosting(account, amount, value, memo, sourceLineHash, line, bankAttributes, instrument);
	}

	/** The day the bank booked the line on the account, <code>null</code> if not stated. */
	public LocalDate bookingDate() {
		return (LocalDate) bankAttributes.get("bookingDate");
	}

	/** The value date, <code>null</code> if not stated. */
	public LocalDate valueDate() {
		return (LocalDate) bankAttributes.get("valueDate");
	}

	/** The name of the payer or payee, <code>null</code> if not stated. */
	public String counterparty() {
		return (String) bankAttributes.get("counterparty");
	}

	/** The purpose text as the bank wrote it, <code>null</code> if not stated. */
	public String purpose() {
		return (String) bankAttributes.get("purpose");
	}

	/** The booking text of the bank, <code>null</code> if not stated. */
	public String bookingText() {
		return (String) bankAttributes.get("bookingText");
	}

	/** The reference of the bank or the number of the order, <code>null</code> if not stated. */
	public String reference() {
		return (String) bankAttributes.get("reference");
	}

	/** The balance of the account after the line as the bank states it, <code>null</code> if not stated. */
	public BigDecimal statedBalance() {
		return (BigDecimal) bankAttributes.get("statedBalance");
	}

	/** The price of a unit in EUR, <code>null</code> if not stated. */
	public BigDecimal price() {
		return (BigDecimal) bankAttributes.get("price");
	}

	/** The trading venue, <code>null</code> if not stated. */
	public String tradingVenue() {
		return (String) bankAttributes.get("tradingVenue");
	}

	/** The gain the settlement of a sale states, <code>null</code> if not stated. */
	public BigDecimal statedGain() {
		return (BigDecimal) bankAttributes.get("statedGain");
	}

	/** The time of the execution of a trade, <code>null</code> if not stated. */
	public LocalDateTime executionTime() {
		return (LocalDateTime) bankAttributes.get("executionTime");
	}
}
