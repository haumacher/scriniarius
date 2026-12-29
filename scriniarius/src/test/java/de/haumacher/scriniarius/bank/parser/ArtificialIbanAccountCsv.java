/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import de.haumacher.scriniarius.bank.parser.ArtificialAccountCsv.Row;

/**
 * Artificial fixtures for the second layout of the document type <code>ING:Umsatzanzeige</code>: the
 * export of a current account that states the IBAN and a running balance per line, built at test
 * time with invented values.
 *
 * <p>
 * The lines are those of {@link ArtificialAccountCsv}, so that the same bookings can be written in
 * both layouts. No value here comes from a real document.
 * </p>
 *
 * @param createdAt
 *        Date and time the file was created, as written.
 * @param iban
 *        The IBAN in printed groups.
 * @param period
 *        The exported period as written.
 * @param balance
 *        The balance as written.
 * @param currency
 *        The currency of the balance.
 * @param sorting
 *        The sorting as written.
 * @param lines
 *        The lines of the table in the order of the file.
 */
public record ArtificialIbanAccountCsv(String createdAt, String iban, String period, String balance, String currency,
		String sorting, List<Line> lines) {

	/** The charset of the export of the bank. */
	public static final Charset CHARSET = ArtificialAccountCsv.CHARSET;

	/** {@link ArtificialAccountCsv#IBAN} in printed groups. */
	public static final String PRINTED_IBAN = "DE70 5001 0517 1234 5678 90";

	/** The sorting with the newest line first. */
	public static final String DESCENDING = "Datum absteigend";

	/** The sorting with the oldest line first. */
	public static final String ASCENDING = "Datum aufsteigend";

	/** The columns of the table. */
	public static final List<String> COLUMNS = List.of("Buchung", "Wertstellungsdatum", "Auftraggeber/Empfänger",
		"Buchungstext", "Verwendungszweck", "Referenz", "Saldo", "Währung", "Betrag", "Währung");

	/**
	 * A line of the table: the columns both layouts have, the reference and the balance of the
	 * account after the line.
	 */
	public record Line(Row row, String reference, String runningBalance, String runningCurrency) {

		/** This line with another balance. */
		public Line withRunningBalance(String other) {
			return new Line(row, reference, other, runningCurrency);
		}
	}

	/**
	 * The bookings of {@link ArtificialAccountCsv#EXPORT} in this layout: five lines, two of them on
	 * the same day, the balances 500,00 / -2.000,00 / -765,44 / -850,12 / -849,62 from the oldest to
	 * the newest.
	 */
	public static final ArtificialIbanAccountCsv EXPORT = descending("18.12.2031 00:20", "23.03.2031 - 18.12.2031",
		"-849,62", ArtificialAccountCsv.EXPORT.rows());

	/**
	 * The bookings of {@link ArtificialAccountCsv#LATER_EXPORT} in this layout: it overlaps with
	 * {@link #EXPORT} in four lines and has two new ones.
	 */
	public static final ArtificialIbanAccountCsv LATER_EXPORT = descending("05.01.2032 07:30",
		"01.07.2031 - 05.01.2032", "-899,12", ArtificialAccountCsv.LATER_EXPORT.rows());

	/**
	 * An export with the newest line first.
	 *
	 * @param balance
	 *        The balance after the newest line; the balances of the lines are computed from it.
	 * @param rows
	 *        The lines, the newest first.
	 */
	public static ArtificialIbanAccountCsv descending(String createdAt, String period, String balance,
			List<Row> rows) {
		List<Line> lines = new ArrayList<>();
		BigDecimal running = decimal(balance);
		for (int n = 0; n < rows.size(); n++) {
			Row row = rows.get(n);
			// Every third line has a reference.
			lines.add(new Line(row, n % 3 == 1 ? "REF-TEST-" + n : "", format(running), "EUR"));
			running = running.subtract(decimal(row.amount()));
		}
		return new ArtificialIbanAccountCsv(createdAt, PRINTED_IBAN, period, balance, "EUR", DESCENDING, lines);
	}

	private static BigDecimal decimal(String german) {
		return new BigDecimal(german.replace(".", "").replace(',', '.'));
	}

	private static String format(BigDecimal value) {
		return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
	}

	/** This export with other lines. */
	public ArtificialIbanAccountCsv withLines(List<Line> other) {
		return new ArtificialIbanAccountCsv(createdAt, iban, period, balance, currency, sorting, other);
	}

	/** This export with another balance in its head. */
	public ArtificialIbanAccountCsv withBalance(String other) {
		return new ArtificialIbanAccountCsv(createdAt, iban, period, other, currency, sorting, lines);
	}

	/** This export with another period. */
	public ArtificialIbanAccountCsv withPeriod(String other) {
		return new ArtificialIbanAccountCsv(createdAt, iban, other, balance, currency, sorting, lines);
	}

	/** This export with another IBAN. */
	public ArtificialIbanAccountCsv withIban(String other) {
		return new ArtificialIbanAccountCsv(createdAt, other, period, balance, currency, sorting, lines);
	}

	/** This export stating another sorting, the lines unchanged. */
	public ArtificialIbanAccountCsv withSorting(String other) {
		return new ArtificialIbanAccountCsv(createdAt, iban, period, balance, currency, other, lines);
	}

	/** The same bookings with the oldest line first. */
	public ArtificialIbanAccountCsv ascending() {
		List<Line> reversed = new ArrayList<>(lines);
		Collections.reverse(reversed);
		return new ArtificialIbanAccountCsv(createdAt, iban, period, balance, currency, ASCENDING, reversed);
	}

	/**
	 * The text of the file as the bank writes it: semicolons, a cell in quotes only where it
	 * contains the separator, a quote or a line break, lines ending with CR LF.
	 */
	public String text() {
		return text(';', false);
	}

	/**
	 * The text of the file after a spreadsheet saved it: tabs, every line filled up to the width of
	 * the table.
	 */
	public String tabText() {
		return text('\t', true);
	}

	private String text(char separator, boolean filled) {
		StringBuilder out = new StringBuilder();
		line(out, separator, filled, "Umsatzanzeige", "Datei erstellt am: " + createdAt);
		line(out, separator, filled);
		line(out, separator, filled, "IBAN", iban);
		line(out, separator, filled, "Kontoname", "Testkonto");
		line(out, separator, filled, "Bank", "Artificial Test Bank");
		line(out, separator, filled, "Kunde", "Erika Mustermann");
		line(out, separator, filled, "Zeitraum", period);
		line(out, separator, filled, "Saldo", balance, currency);
		line(out, separator, filled);
		line(out, separator, filled, "Sortierung", sorting);
		line(out, separator, filled);
		line(out, separator, filled, "In der CSV-Datei finden Sie alle bereits gebuchten Umsätze. Die vorgemerkten "
			+ "Umsätze werden nicht aufgenommen, auch wenn sie in Ihrem Internetbanking angezeigt werden.");
		line(out, separator, filled);
		line(out, separator, filled, COLUMNS.toArray(String[]::new));
		for (Line line : lines) {
			Row row = line.row();
			line(out, separator, filled, row.booking(), row.valueDate(), row.counterparty(), row.bookingText(),
				row.purpose(), line.reference(), line.runningBalance(), line.runningCurrency(), row.amount(),
				row.currency());
		}
		return out.toString();
	}

	private static void line(StringBuilder out, char separator, boolean filled, String... cells) {
		int width = filled ? COLUMNS.size() : cells.length;
		for (int n = 0; n < width; n++) {
			if (n > 0) {
				out.append(separator);
			}
			String cell = n < cells.length ? cells[n] : "";
			if (cell.indexOf(separator) >= 0 || cell.indexOf('"') >= 0 || cell.indexOf('\n') >= 0) {
				out.append('"').append(cell.replace("\"", "\"\"")).append('"');
			} else {
				out.append(cell);
			}
		}
		out.append("\r\n");
	}

	/** The file as the bank writes it: {@link #text()} in ISO-8859-15. */
	public byte[] toBytes() {
		return text().getBytes(CHARSET);
	}

	/** The file after a spreadsheet saved it: {@link #tabText()} in UTF-8. */
	public byte[] toTabBytes() {
		return tabText().getBytes(StandardCharsets.UTF_8);
	}
}
