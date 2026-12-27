/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * The values of an electronic invoice, as its data states them.
 *
 * <p>
 * Whatever is missing in the data or cannot be read is <code>null</code>, or not in its list. Nothing is
 * computed or checked. The numbers in the comments are those of the terms in EN 16931.
 * </p>
 *
 * @param creditNote
 *        Whether it is a credit note. Its amounts are positive nevertheless, as the standard has it.
 * @param selfBilled
 *        Whether the buyer has issued it in the name of the seller.
 * @param typeCode
 *        The kind of invoice by UNTDID 1001 (BT-3).
 * @param number
 *        BT-1.
 * @param issueDate
 *        BT-2.
 * @param currency
 *        The currency of all amounts, by ISO 4217 (BT-5).
 * @param buyerReference
 *        By what the buyer assigns the invoice, for an authority the "Leitweg-ID" (BT-10).
 * @param references
 *        The numbers of what the invoice refers to.
 * @param seller
 *        BG-4.
 * @param buyer
 *        BG-7.
 * @param payee
 *        Who gets the money, if it is not the seller (BG-10).
 * @param deliveryDate
 *        BT-72.
 * @param period
 *        The period the invoice is for (BG-14).
 * @param lines
 *        BG-25. A profile such as MINIMUM has none.
 * @param allowances
 *        The allowances and charges on the whole invoice (BG-20, BG-21).
 * @param taxes
 *        BG-23.
 * @param totals
 *        BG-22.
 * @param payment
 *        How and when to pay.
 * @param notes
 *        BT-22.
 * @param attachments
 *        The files that belong to the invoice (BG-24).
 */
public record Invoice(
		boolean creditNote,
		boolean selfBilled,
		String typeCode,
		String number,
		LocalDate issueDate,
		String currency,
		String buyerReference,
		List<Reference> references,
		Party seller,
		Party buyer,
		Party payee,
		LocalDate deliveryDate,
		Period period,
		List<Line> lines,
		List<Allowance> allowances,
		List<Tax> taxes,
		Totals totals,
		Payment payment,
		List<String> notes,
		List<Attachment> attachments) {

	private static final Set<String> CREDIT_NOTES = Set.of("81", "83", "261", "262", "296", "308", "381", "396", "420", "458", "532");

	private static final Set<String> SELF_BILLED = Set.of("261", "389", "527");

	/** Whether the type code stands for a credit note. */
	static boolean isCreditNote(String typeCode) {
		return typeCode != null && CREDIT_NOTES.contains(typeCode);
	}

	/** Whether the type code stands for an invoice the buyer has issued. */
	static boolean isSelfBilled(String typeCode) {
		return typeCode != null && SELF_BILLED.contains(typeCode);
	}

	/** What a {@link Reference} is the number of. */
	public enum ReferenceKind {
		/** The order of the buyer (BT-13). */
		ORDER,

		/** The order as the seller has confirmed it (BT-14). */
		SALES_ORDER,

		/** BT-12. */
		CONTRACT,

		/** BT-11. */
		PROJECT,

		/** BT-16. */
		DELIVERY_NOTE,

		/** The former invoice a credit note or correction is about (BT-25). */
		INVOICE;
	}

	/**
	 * Something the invoice refers to.
	 */
	public record Reference(ReferenceKind kind, String number, LocalDate date) {
		// Pure data.
	}

	/**
	 * Someone taking part in the invoice.
	 *
	 * @param name
	 *        The full name (BT-27, BT-44).
	 * @param tradingName
	 *        Another name it is known by (BT-28, BT-45).
	 * @param number
	 *        By what the other party knows it (BT-29, BT-46): of the buyer, mostly the customer number.
	 *        <code>null</code> for a number of a public register such as the GLN.
	 * @param legalForm
	 *        What the seller has to state about itself (BT-33).
	 * @param registration
	 *        The number in a commercial register (BT-30, BT-47).
	 * @param vatNumber
	 *        BT-31, BT-48.
	 * @param taxNumber
	 *        BT-32.
	 */
	public record Party(String name, String tradingName, String number, Address address, String legalForm,
			String registration, String vatNumber, String taxNumber, String contact, String phone, String email) {
		// Pure data.
	}

	/**
	 * A postal address.
	 *
	 * @param lines
	 *        Street or post office box and what is added to them.
	 * @param country
	 *        By ISO 3166-1, two letters.
	 */
	public record Address(List<String> lines, String postcode, String city, String region, String country) {
		// Pure data.
	}

	/** A period of time. Either end may be missing. */
	public record Period(LocalDate start, LocalDate end) {
		// Pure data.
	}

	/**
	 * An item of the invoice.
	 *
	 * @param articleNumber
	 *        By which the seller knows it (BT-155).
	 * @param unit
	 *        The code of the unit by UN/ECE Recommendation 20 (BT-130).
	 * @param price
	 *        Without tax (BT-146).
	 * @param priceQuantity
	 *        How many units the price is for (BT-149).
	 * @param taxRate
	 *        In percent (BT-152).
	 * @param amount
	 *        Without tax (BT-131).
	 */
	public record Line(String number, String name, String description, String note, String articleNumber, Period period,
			BigDecimal quantity, String unit, BigDecimal price, BigDecimal priceQuantity, BigDecimal taxRate,
			BigDecimal amount) {
		// Pure data.
	}

	/**
	 * An amount taken off or added.
	 *
	 * @param charge
	 *        Whether it is added.
	 */
	public record Allowance(boolean charge, String reason, BigDecimal amount, BigDecimal taxRate) {
		// Pure data.
	}

	/**
	 * The tax of one rate.
	 *
	 * @param category
	 *        By UNTDID 5305 (BT-118).
	 * @param rate
	 *        In percent (BT-119).
	 * @param base
	 *        What is taxed (BT-116).
	 * @param exemption
	 *        Why there is no tax (BT-120).
	 */
	public record Tax(String category, BigDecimal rate, BigDecimal base, BigDecimal amount, String exemption) {
		// Pure data.
	}

	/**
	 * The sums.
	 *
	 * @param lines
	 *        BT-106.
	 * @param allowances
	 *        BT-107.
	 * @param charges
	 *        BT-108.
	 * @param net
	 *        Without tax (BT-109).
	 * @param tax
	 *        BT-110.
	 * @param gross
	 *        With tax (BT-112).
	 * @param paid
	 *        What was paid before (BT-113).
	 * @param rounding
	 *        BT-114.
	 * @param due
	 *        What is still to be paid (BT-115).
	 */
	public record Totals(BigDecimal lines, BigDecimal allowances, BigDecimal charges, BigDecimal net, BigDecimal tax,
			BigDecimal gross, BigDecimal paid, BigDecimal rounding, BigDecimal due) {
		// Pure data.
	}

	/**
	 * How and when to pay.
	 *
	 * @param dueDate
	 *        BT-9.
	 * @param terms
	 *        BT-20.
	 * @param reference
	 *        What to state with the payment (BT-83).
	 * @param creditorId
	 *        The number of the creditor for direct debits (BT-90).
	 */
	public record Payment(LocalDate dueDate, List<String> terms, String reference, String creditorId, List<Means> means) {
		// Pure data.
	}

	/**
	 * A way to pay.
	 *
	 * @param code
	 *        By UNTDID 4461 (BT-81).
	 * @param account
	 *        The IBAN, or another number of the account to pay to (BT-84).
	 * @param holder
	 *        BT-85.
	 * @param bic
	 *        BT-86.
	 * @param card
	 *        The end of the number of the card that is charged (BT-87).
	 * @param mandate
	 *        Of a direct debit (BT-89).
	 * @param debitedAccount
	 *        BT-91.
	 */
	public record Means(String code, String text, String account, String holder, String bic, String card,
			String mandate, String debitedAccount) {
		// Pure data.
	}

	/**
	 * A file that belongs to the invoice.
	 *
	 * @param address
	 *        Where it is, if it is not in the data (BT-124).
	 */
	public record Attachment(String name, String description, String address) {
		// Pure data.
	}

}
