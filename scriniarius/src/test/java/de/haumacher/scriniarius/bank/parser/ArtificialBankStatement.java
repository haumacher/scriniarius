/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * Artificial fixtures for the document type <code>ING:Kontoauszug</code>: PDFs generated at test
 * time that reproduce the layout of the periodic statement of a savings account with invented
 * values.
 *
 * <p>
 * No value here comes from a real document; persons, numbers, texts and amounts are made up. The
 * bank code in the footer is no bank's.
 * </p>
 *
 * @param date
 *        The date of the statement as printed.
 * @param number
 *        The number of the statement.
 * @param account
 *        The account number.
 * @param oldBalance
 *        The balance the statement starts with, as printed in the header (without the unit).
 * @param newBalance
 *        The balance the statement ends with, as printed in the header (without the unit).
 * @param tableBalance
 *        The balance printed below the table.
 * @param bookings
 *        The lines of the table.
 * @param closingAmount
 *        The amount of the section about the closing of the account below the table,
 *        <code>null</code> for a statement without that section.
 * @param dy
 *        Vertical shift of the table and everything below it.
 */
public record ArtificialBankStatement(String date, String number, String account, String oldBalance,
		String newBalance, String tableBalance, List<Booking> bookings, String closingAmount, float dy) {

	/** The bank code printed in the footer of the fixtures (invented). */
	public static final String BANK_CODE = "90000017";

	/**
	 * A line of the table, the values as printed.
	 *
	 * @param valueDate
	 *        The value date.
	 * @param bookingText
	 *        The kind of booking, printed as one run.
	 * @param counterparty
	 *        The other party, printed as one run behind the booking text; <code>null</code> for
	 *        none.
	 * @param purpose
	 *        The lines of the purpose below, each printed word by word.
	 * @param amount
	 *        The amount.
	 */
	public record Booking(String valueDate, String bookingText, String counterparty, List<String> purpose,
			String amount) {
		// Pure data.
	}

	/** A payout of a security: no counterparty, a purpose of one line. */
	public static final Booking PAYOUT = new Booking("14.01.2031", "Zins//Dividende WP", null,
		List.of("Zins/Dividende ISIN XX000TEST010 ARTIF TECH"), "12,50");

	/** A transfer to the account: counterparty and a purpose of two lines. */
	public static final Booking SAVING = new Booking("03.02.2031", "Umbuchung", "Erika Mustermann",
		List.of("Sparrate Februar aus dem Haushaltskonto", "zweite Zeile des Verwendungszwecks"), "1.250,00");

	/** A transfer from the account: a negative amount. */
	public static final Booking WITHDRAWAL =
		new Booking("17.02.2031", "Umbuchung", "Max Mustermann", List.of("Entnahme"), "-100,00");

	/** The closing of the account: neither counterparty nor purpose. */
	public static final Booking CLOSING = new Booking("31.03.2031", "Abschluss", null, List.of(), "3,21");

	/** A booking with a text the script maps to a kind as the export of the account does. */
	public static final Booking OTHER = new Booking("02.05.2031", "Gutschrift", "Artificial Test Bank AG",
		List.of("Kapitalrückzahlung aus WKN TEST01 i. H. v. 0,25 EUR/Anteil"), "10,25");

	/** A withdrawal that the second statement prints twice, in exactly the same way. */
	public static final Booking WITHDRAWAL_Q2 =
		new Booking("20.05.2031", "Umbuchung", "Max Mustermann", List.of("Entnahme"), "-50,00");

	/**
	 * The first statement of the year with the section about the closing:
	 * 1.000,00 + 12,50 + 1.250,00 - 100,00 + 3,21 = 2.165,71.
	 */
	public static final ArtificialBankStatement FIRST = new ArtificialBankStatement("31.03.2031", "1", "2233445566",
		"1.000,00", "2.165,71", "2.165,71", List.of(PAYOUT, SAVING, WITHDRAWAL, CLOSING), "3,21", 0f);

	/**
	 * The statement following {@link #FIRST}, without the section about the closing, the table at
	 * another height, two lines that are printed the same: 2.165,71 + 10,25 - 50,00 - 50,00 =
	 * 2.075,96.
	 */
	public static final ArtificialBankStatement SECOND = new ArtificialBankStatement("30.06.2031", "2", "2233445566",
		"2.165,71", "2.075,96", "2.075,96", List.of(OTHER, WITHDRAWAL_Q2, WITHDRAWAL_Q2), null, 23.5f);

	/**
	 * A statement like {@link #SECOND} that repeats the last line of {@link #FIRST}:
	 * 2.162,50 + 3,21 + 10,25 - 50,00 - 50,00 = 2.075,96.
	 */
	public static final ArtificialBankStatement SECOND_OVERLAPPING = new ArtificialBankStatement("30.06.2031", "2",
		"2233445566", "2.162,50", "2.075,96", "2.075,96", List.of(CLOSING, OTHER, WITHDRAWAL_Q2, WITHDRAWAL_Q2), null,
		23.5f);

	/**
	 * The statement {@link #FIRST} with a closing balance that does not follow from the opening
	 * balance and the lines.
	 */
	public static final ArtificialBankStatement WRONG_BALANCE = new ArtificialBankStatement("31.03.2031", "1",
		"2233445566", "1.000,00", "2.265,71", "2.265,71", List.of(PAYOUT, SAVING, WITHDRAWAL, CLOSING), "3,21", 0f);

	/**
	 * A statement of another account without any line.
	 */
	public static final ArtificialBankStatement EMPTY = new ArtificialBankStatement("30.09.2032", "3", "77001234",
		"415,00", "415,00", "415,00", List.of(), null, 0f);

	/**
	 * This statement with other lines.
	 */
	public ArtificialBankStatement withBookings(List<Booking> other) {
		return new ArtificialBankStatement(date, number, account, oldBalance, newBalance, tableBalance, other,
			closingAmount, dy);
	}

	/**
	 * This statement with another balance below the table.
	 */
	public ArtificialBankStatement withTableBalance(String other) {
		return new ArtificialBankStatement(date, number, account, oldBalance, newBalance, other, bookings,
			closingAmount, dy);
	}

	/**
	 * This statement with another amount in the section about the closing.
	 */
	public ArtificialBankStatement withClosingAmount(String other) {
		return new ArtificialBankStatement(date, number, account, oldBalance, newBalance, tableBalance, bookings, other,
			dy);
	}

	/**
	 * This statement with another date.
	 */
	public ArtificialBankStatement withDate(String other) {
		return new ArtificialBankStatement(other, number, account, oldBalance, newBalance, tableBalance, bookings,
			closingAmount, dy);
	}

	/**
	 * The layout of this statement: the page with the statement and a page of notes.
	 */
	public ArtificialPdf layout() {
		return layout("Euro", BANK_CODE);
	}

	/**
	 * The layout of this statement with another unit of the balances in the header and another bank
	 * code in the footer.
	 */
	public ArtificialPdf layout(String unit, String bankCode) {
		ArtificialPdf pdf = new ArtificialPdf();

		// A code above the address block, the address block and the header on the upper right.
		pdf.size(9f).text(65.1f, 28.2f, "00XXKO" + account);
		pdf.size(5.5f).text(70.8f, 135.9f, "Artificial Test Bank AG   00000 Musterstadt");
		pdf.size(9f).text(70.8f, 186.9f, "Erika Mustermann").text(70.8f, 198.3f, "und Max Mustermann");
		pdf.text(70.8f, 209.4f, "Musterweg 1").text(70.8f, 220.8f, "12345 Musterstadt");
		pdf.text(311.7f, 171.3f, "Datum").right(552.7f, 171.3f, date);
		pdf.text(311.7f, 183.0f, "Auszugsnummer").right(552.7f, 183.0f, number);
		pdf.text(311.7f, 200.4f, "Alter Saldo").right(552.7f, 200.4f, oldBalance + " " + unit);
		pdf.text(311.7f, 212.4f, "Neuer Saldo").right(552.7f, 212.4f, newBalance + " " + unit);
		pdf.text(311.7f, 229.8f, "Seite").right(552.7f, 229.8f, "1 von 1");

		// The account and the title, the table.
		float y = 311.7f + dy;
		pdf.text(70.8f, y, "Extra-Konto Nummer " + account);
		pdf.text(70.8f, y + 11.7f, "Quartals-Kontoauszug " + date.substring(6));
		y += 34.8f;
		pdf.text(70.8f, y, "Valuta").text(141.6f, y, "Vorgang").right(552.8f, y, "Euro");
		y += 20.4f;
		for (Booking booking : bookings) {
			pdf.text(70.8f, y, booking.valueDate()).text(141.6f, y, booking.bookingText());
			if (booking.counterparty() != null) {
				pdf.text(141.6f + pdf.widthOf(booking.bookingText()) + 3.4f, y, booking.counterparty());
			}
			pdf.right(552.8f, y, booking.amount());
			for (String line : booking.purpose()) {
				y += 11.4f;
				pdf.words(141.6f, y, line);
			}
			y += 17.1f;
		}
		y += 0.3f;
		pdf.text(141.6f, y, "Neuer Saldo").right(552.8f, y, tableBalance);

		// The section about the closing of the account, with amounts in the column of the table.
		if (closingAmount != null) {
			y += 26.4f;
			pdf.text(70.8f, y, "Abschluss für Konto " + account);
			y += 11.4f;
			pdf.text(70.8f, y, "Habenzins p.a.  1,25% vom 01.01." + date.substring(6) + " bis " + date);
			pdf.right(552.5f, y, closingAmount);
			y += 17.1f;
			pdf.text(70.8f, y, "Abschlussbetrag").right(552.5f, y, closingAmount);
			y += 11.7f;
			pdf.text(70.8f, y, "Kapitalerträge sind einkommensteuerpflichtig");
			y += 28.8f;
			pdf.text(70.8f, y, "Kunden-Information");
			y += 11.7f;
			pdf.text(70.8f, y, "Vorliegender Freistellungsauftrag").right(552.8f, y, "500,00");
			y += 11.1f;
			pdf.text(70.8f, y, "Verbrauchter Freibetrag").right(552.8f, y, "3,21");
		}
		y += 28.8f;
		pdf.text(70.8f, y, "Bitte beachten Sie auch die Hinweise auf der Folgeseite.");

		// The footer in four columns.
		pdf.size(5.5f);
		pdf.text(70.8f, 793.5f, "Artificial Test Bank AG").text(178.5f, 793.5f, "Bei Tests ausgedacht");
		pdf.text(348.6f, 793.5f, "Sitz: Musterstadt").text(476.1f, 793.5f, "Telefon").text(501.6f, 793.5f, "00000 / 00 00 00");
		pdf.text(70.8f, 801.9f, "Musterallee 2").text(476.1f, 801.9f, "Internet").text(501.6f, 801.9f, "www.example.org");
		pdf.text(70.8f, 810.3f, "00000 Musterstadt").text(476.1f, 810.3f, "E-Mail").text(501.6f, 810.3f, "info@example.org");
		pdf.text(476.1f, 818.7f, "Bankleitzahl " + grouped(bankCode));

		// The page of notes: running text that mentions words of the statement.
		pdf.newPage().size(11f);
		pdf.words(169.8f, 237.9f, "Bitte beachten Sie die nachstehenden Hinweise:");
		pdf.size(9f);
		pdf.words(169.8f, 279.9f, "Kontoauszug ohne Rechnungsabschluss (Kontoübersicht)");
		pdf.words(169.8f, 303.0f, "Wir bitten Sie, den Kontoauszug auf Vollständigkeit und Richtigkeit zu prüfen.");
		pdf.words(169.8f, 326.1f, "Der Neuer Saldo genannte Betrag gilt in Euro als von Ihnen anerkannt.");
		pdf.words(169.8f, 349.2f, "Valuta und Vorgang nennt jede Zeile.");
		return pdf;
	}

	private static String grouped(String bankCode) {
		List<String> groups = new ArrayList<>();
		for (int n = 0; n < bankCode.length(); n += 3) {
			groups.add(bankCode.substring(n, Math.min(bankCode.length(), n + 3)));
		}
		return String.join(" ", groups);
	}

	/**
	 * The PDF file of this statement.
	 */
	public byte[] toPdf() {
		return layout().toPdf();
	}
}
