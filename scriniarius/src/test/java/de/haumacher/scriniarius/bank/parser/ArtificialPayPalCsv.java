/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Artificial fixtures for the document type <code>PayPal:Aktivitaeten</code>: CSV files built at
 * test time that reproduce the layout of the export of the activities of a PayPal account with
 * invented values.
 *
 * <p>
 * No value here comes from a real document; persons, shops, addresses, codes and amounts are made
 * up.
 * </p>
 *
 * @param lines
 *        The lines of the table in the order of the file.
 */
public record ArtificialPayPalCsv(List<Line> lines) {

	/** The document type of the export. */
	public static final String TYPE = "PayPal:Aktivitaeten";

	/** The columns of the export in its order. */
	public static final List<String> COLUMNS = List.of("Datum", "Uhrzeit", "Zeitzone", "Beschreibung", "Währung",
		"Brutto", "Entgelt", "Netto", "Guthaben", "Transaktionscode", "Absender E-Mail-Adresse", "Name",
		"Name der Bank", "Bankkonto", "Versand- und Bearbeitungsgebühr", "Umsatzsteuer", "Rechnungsnummer",
		"Zugehöriger Transaktionscode");

	/**
	 * A line of the table, the values as written.
	 */
	public record Line(String date, String time, String description, String currency, String gross, String fee,
			String net, String balance, String code, String email, String name, String bank, String bankAccount,
			String shipping, String vat, String invoice, String related) {

		/** A line in EUR without fee, shipping and tax. */
		public static Line of(String date, String time, String description, String amount, String balance, String code,
				String name) {
			return new Line(date, time, description, "EUR", amount, "0,00", amount, balance, code, "", name, "", "",
				"0,00", "0,00", "", "");
		}

		public Line withFee(String otherGross, String otherFee) {
			return new Line(date, time, description, currency, otherGross, otherFee, net, balance, code, email, name,
				bank, bankAccount, shipping, vat, invoice, related);
		}

		public Line withCounterparty(String otherEmail, String otherInvoice) {
			return new Line(date, time, description, currency, gross, fee, net, balance, code, otherEmail, name, bank,
				bankAccount, shipping, vat, otherInvoice, related);
		}

		public Line withBank(String otherBank, String otherAccount) {
			return new Line(date, time, description, currency, gross, fee, net, balance, code, email, name, otherBank,
				otherAccount, shipping, vat, invoice, related);
		}

		public Line withRelated(String other) {
			return new Line(date, time, description, currency, gross, fee, net, balance, code, email, name, bank,
				bankAccount, shipping, vat, invoice, other);
		}

		public Line withShipping(String otherShipping, String otherVat) {
			return new Line(date, time, description, currency, gross, fee, net, balance, code, email, name, bank,
				bankAccount, otherShipping, otherVat, invoice, related);
		}

		public Line withBalance(String other) {
			return new Line(date, time, description, currency, gross, fee, net, other, code, email, name, bank,
				bankAccount, shipping, vat, invoice, related);
		}

		public Line withCurrency(String other) {
			return new Line(date, time, description, other, gross, fee, net, balance, code, email, name, bank,
				bankAccount, shipping, vat, invoice, related);
		}

		public Line withCode(String other) {
			return new Line(date, time, description, currency, gross, fee, net, balance, other, email, name, bank,
				bankAccount, shipping, vat, invoice, related);
		}

		List<String> cells() {
			return List.of(date, time, "Europe/Berlin", description, currency, gross, fee, net, balance, code, email,
				name, bank, bankAccount, shipping, vat, invoice, related);
		}
	}

	/** A purchase that is paid from the bank account: the balance goes below zero for a moment. */
	public static final Line PURCHASE =
		Line.of("03.05.2032", "10:15:00", "PayPal Express-Zahlung", "-59,90", "-59,90", "1AA00000TEST00001",
			"Erfundener Versand GmbH").withCounterparty("shop@beispiel.test", "R-1001").withShipping("4,90", "0,00");

	/** The funding of the purchase from the bank account, in the same second. */
	public static final Line FUNDING =
		Line.of("03.05.2032", "10:15:00", "Bankgutschrift auf PayPal-Konto", "59,90", "0,00", "1AA00000TEST00002", "")
			.withBank("Artificial Test Bank", "7890").withRelated("1AA00000TEST00001");

	/** A payment received, with a fee: 100,00 gross, 2,49 fee, 97,51 net. */
	public static final Line RECEIVED =
		Line.of("07.05.2032", "18:02:11", "Allgemeine Zahlung", "97,51", "97,51", "1AA00000TEST00003",
			"Max Mustermann").withFee("100,00", "-2,49").withCounterparty("kunde@beispiel.test", "");

	/** A partial refund of the purchase. */
	public static final Line REFUND =
		Line.of("09.05.2032", "08:30:45", "Rückzahlung", "20,00", "117,51", "1AA00000TEST00004",
			"Erfundener Versand GmbH").withCounterparty("shop@beispiel.test", "R-1001")
			.withRelated("1AA00000TEST00001");

	/** A later payment from the balance. */
	public static final Line PAYMENT =
		Line.of("12.05.2032", "21:40:03", "Allgemeine Zahlung", "-17,51", "100,00", "1AA00000TEST00005",
			"Erika Beispiel").withCounterparty("erika@beispiel.test", "");

	/** An export with the oldest line first: four lines, two of them in the same second. */
	public static final ArtificialPayPalCsv EXPORT =
		new ArtificialPayPalCsv(List.of(PURCHASE, FUNDING, RECEIVED, REFUND));

	/** A later export that overlaps with {@link #EXPORT}: two known lines and a new one. */
	public static final ArtificialPayPalCsv LATER_EXPORT =
		new ArtificialPayPalCsv(List.of(RECEIVED, REFUND, PAYMENT));

	/**
	 * A payment in another currency after {@link #EXPORT}: the payment of 10,00 USD, the conversion
	 * line in USD that settles it and the conversion line in EUR over 9,20.
	 */
	public static final ArtificialPayPalCsv WITH_CONVERSION = new ArtificialPayPalCsv(List.of(
		PURCHASE, FUNDING, RECEIVED, REFUND,
		Line.of("10.05.2032", "12:00:00", "Allgemeine Zahlung", "-10,00", "-10,00", "1AA00000TEST00010",
			"Invented Store Inc.").withCurrency("USD").withCounterparty("store@example.test", "INV-7"),
		Line.of("10.05.2032", "12:00:00", "Allgemeine Währungsumrechnung", "10,00", "0,00", "1AA00000TEST00011", "")
			.withCurrency("USD").withRelated("1AA00000TEST00010"),
		Line.of("10.05.2032", "12:00:00", "Allgemeine Währungsumrechnung", "-9,20", "108,31", "1AA00000TEST00012", "")
			.withRelated("1AA00000TEST00010")));

	/** The same lines with the newest first. */
	public ArtificialPayPalCsv descending() {
		List<Line> reversed = new ArrayList<>(lines);
		Collections.reverse(reversed);
		return new ArtificialPayPalCsv(reversed);
	}

	/** This export with another line at the given position. */
	public ArtificialPayPalCsv with(int index, Line line) {
		List<Line> other = new ArrayList<>(lines);
		other.set(index, line);
		return new ArtificialPayPalCsv(other);
	}

	/**
	 * The text of the file with the given columns: every cell in quotes, lines ending with LF.
	 */
	public String text(char separator, List<String> columns) {
		StringBuilder out = new StringBuilder();
		line(out, separator, columns);
		for (Line line : lines) {
			List<String> cells = line.cells();
			line(out, separator, columns.stream().map(column -> cells.get(COLUMNS.indexOf(column))).toList());
		}
		return out.toString();
	}

	private static void line(StringBuilder out, char separator, List<String> cells) {
		for (int n = 0; n < cells.size(); n++) {
			if (n > 0) {
				out.append(separator);
			}
			out.append('"').append(cells.get(n).replace("\"", "\"\"")).append('"');
		}
		out.append('\n');
	}

	/** The file as the site writes it: commas, all columns, UTF-8 with a byte order mark. */
	public byte[] toBytes() {
		return ("﻿" + text(',', COLUMNS)).getBytes(StandardCharsets.UTF_8);
	}

	/** The file with another separator, charset and selection of columns, without byte order mark. */
	public byte[] toBytes(char separator, Charset charset, List<String> columns) {
		return text(separator, columns).getBytes(charset);
	}
}
