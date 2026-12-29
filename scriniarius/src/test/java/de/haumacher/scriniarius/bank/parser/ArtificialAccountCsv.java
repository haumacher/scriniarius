/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.Charset;
import java.util.List;

/**
 * Artificial fixtures for the document type <code>ING:Umsatzanzeige</code>: CSV files built at test
 * time that reproduce the layout of the export of a current account with invented values.
 *
 * <p>
 * No value here comes from a real document; persons, numbers, counterparties and amounts are made
 * up.
 * </p>
 *
 * @param exportedAt
 *        Date and time of the export as written.
 * @param accountNumber
 *        The account number.
 * @param period
 *        The exported period as written.
 * @param balance
 *        The balance as written.
 * @param currency
 *        The currency of the balance.
 * @param rows
 *        The lines of the table, the newest first.
 */
public record ArtificialAccountCsv(String exportedAt, String accountNumber, String period, String balance,
		String currency, List<Row> rows) {

	/** The charset of the export. */
	public static final Charset CHARSET = Charset.forName("ISO-8859-15");

	/** The IBAN of the account 1234567890 at the bank code 50010517. */
	public static final String IBAN = "DE70500105171234567890";

	/**
	 * A line of the table, the values as written (without the padding).
	 */
	public record Row(String booking, String valueDate, String counterparty, String bookingText, String purpose,
			String amount, String currency) {

		/** A line in EUR. */
		public Row(String booking, String valueDate, String counterparty, String bookingText, String purpose,
				String amount) {
			this(booking, valueDate, counterparty, bookingText, purpose, amount, "EUR");
		}
	}

	/** A card payment: a purpose of three lines of fixed width. */
	public static final Row CARD = new Row("12.09.2031", "10.09.2031", "VISA TESTMARKT MUSTERSTADT", "Lastschrifteinzug",
		"NR000000000 MUSTERSTADT                                   KAUFUMSATZ                   08.09 20.43 UHR",
		"-84,68");

	/** A small credit that occurs again and again. */
	public static final Row BONUS = new Row("12.09.2031", "11.09.2031", "ARTIFICIAL TEST BANK", "Gutschrift",
		"TAGESSUMME TESTBONUS", "0,5");

	/** A salary with a thousands separator and a booking text that is no transaction kind. */
	public static final Row SALARY = new Row("29.08.2031", "29.08.2031", "Müller & Söhne GmbH", "Gehalt/Rente",
		"Lohn August; Prämie für Überstunden", "1.234,56");

	/** A transfer with a quote in the purpose and a large amount without decimals. */
	public static final Row RENT = new Row("01.08.2031", "01.08.2031", "Mustermann, Erika", "Überweisung",
		"Miete \"Musterweg 1\" Größe 80 m²", "-2.500");

	/** A credit without purpose. */
	public static final Row OPENING = new Row("09.06.2031", "09.06.2031", "MUSTERMANN, MAX", "Gutschrift", "", "500");

	/**
	 * An export of the whole period up to the day of the export: five lines, the sum of the amounts
	 * is the balance (0,5 - 84,68 + 1.234,56 - 2.500 + 500 = -849,62).
	 */
	public static final ArtificialAccountCsv EXPORT = new ArtificialAccountCsv("18.12.2031 00:20", "1234567890",
		"23.03.2031 - 18.12.2031", "-849,62", "EUR", List.of(BONUS, CARD, SALARY, RENT, OPENING));

	/**
	 * A later export that overlaps with {@link #EXPORT}: two new lines at the top, the oldest line
	 * is no longer part of the period.
	 */
	public static final ArtificialAccountCsv LATER_EXPORT = new ArtificialAccountCsv("05.01.2032 07:30", "1234567890",
		"01.07.2031 - 05.01.2032", "-899,12", "EUR",
		List.of(new Row("02.01.2032", "02.01.2032", "Stadtwerke Musterstadt", "Lastschrift", "Abschlag Strom", "-50"),
			new Row("19.12.2031", "19.12.2031", "ARTIFICIAL TEST BANK", "Gutschrift", "TAGESSUMME TESTBONUS", "0,5"),
			BONUS, CARD, SALARY, RENT));

	/**
	 * This export with other lines.
	 */
	public ArtificialAccountCsv withRows(List<Row> other) {
		return new ArtificialAccountCsv(exportedAt, accountNumber, period, balance, currency, other);
	}

	/**
	 * The text of the file: every cell in quotes, the texts padded with spaces, lines ending with
	 * CR LF.
	 */
	public String text() {
		StringBuilder out = new StringBuilder();
		line(out, "Umsatzanzeige vom ", exportedAt);
		line(out, "Kunde", "Erika Mustermann");
		line(out);
		line(out, "Konto", "Girokonto: " + accountNumber);
		line(out, "Zeitraum: " + period);
		line(out, "Kontosaldo", balance, currency);
		line(out);
		line(out, "Buchung", "Valuta", "Auftraggeber/Empfänger", "Buchungstext", "Verwendungszweck", "Betrag",
			"Währung");
		for (Row row : rows) {
			line(out, row.booking(), row.valueDate(), pad(row.counterparty(), 27), row.bookingText(),
				pad(row.purpose(), 29), row.amount(), row.currency());
		}
		return out.toString();
	}

	private static String pad(String text, int width) {
		return text + " ".repeat(Math.max(0, width - text.length()));
	}

	private static void line(StringBuilder out, String... cells) {
		for (int n = 0; n < cells.length; n++) {
			if (n > 0) {
				out.append(';');
			}
			out.append('"').append(cells[n].replace("\"", "\"\"")).append('"');
		}
		out.append("\r\n");
	}

	/**
	 * The file in the charset of the bank.
	 */
	public byte[] toBytes() {
		return text().getBytes(CHARSET);
	}
}
