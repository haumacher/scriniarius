/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * Builder for artificial settlements of securities orders of the family the document type
 * <code>ING:Wertpapierabrechnung</code> reads: the layout of {@link ArtificialBuySettlement} with a
 * free sequence of lines in the main block (sells, taxes, unknown fees, foreign currencies, bonds),
 * optional notes and footer, a main block that continues on a second page, and header labels with
 * or without colon.
 *
 * <p>
 * No value here comes from a real document; persons, numbers, securities and amounts are made up.
 * </p>
 */
public class ArtificialSettlementLayout {

	private record Row(String label, String value, String number) {
		// Pure data.
	}

	private final List<Row> _rows = new ArrayList<>();

	private final List<String> _notes = new ArrayList<>();

	private int _firstPage = Integer.MAX_VALUE;

	private boolean _colons = true;

	private boolean _footer = true;

	private boolean _marginCode;

	private String _depotLabel = "Direkt-Depot Nr.";

	private String _depot = "1234567890";

	/**
	 * Starts a settlement with the lines every settlement has, up to the trading venue.
	 */
	public static ArtificialSettlementLayout order(String orderType, String unit, String quantity, String priceUnit,
			String price) {
		return order(orderType, unit, quantity, priceUnit, price, "11.11.2032");
	}

	/**
	 * Starts a settlement executed at the given day.
	 */
	public static ArtificialSettlementLayout order(String orderType, String unit, String quantity, String priceUnit,
			String price, String executionDay) {
		return new ArtificialSettlementLayout()
			.row("Wertpapierabrechnung", orderType, null)
			.row("Ordernummer", "777888999.001", null)
			.row("ISIN (WKN)", "YY0000TEST22 (TEST02)", null)
			.row("Wertpapierbezeichnung", "Artificial Industries Corp.", null)
			.row(null, "Reg.Shares (Test)/1 YY-,000001", null)
			.row("Nominale", unit, quantity)
			.row("Kurs", priceUnit, price)
			.row("Handelsplatz", "Testhandel", null)
			.row("Ausführungstag", executionDay, null);
	}

	/**
	 * Starts the settlement of an income of the security of {@link #order}: the title alone on its
	 * line, the security and the quantity held.
	 */
	public static ArtificialSettlementLayout income(String title, String quantity) {
		return new ArtificialSettlementLayout()
			.row(title, null, null)
			.row("ISIN (WKN)", "YY0000TEST22 (TEST02)", null)
			.row("Wertpapierbezeichnung", "Artificial Industries Corp.", null)
			.row(null, "Reg.Shares (Test)/1 YY-,000001", null)
			.row("Nominale", "Stück", quantity);
	}

	/**
	 * Another security than the one {@link #order} and {@link #income} print.
	 */
	public ArtificialSettlementLayout security(String isin, String wkn, String name) {
		for (int n = 0; n < _rows.size(); n++) {
			if ("ISIN (WKN)".equals(_rows.get(n).label())) {
				_rows.set(n, new Row("ISIN (WKN)", isin + " (" + wkn + ")", null));
			} else if ("Wertpapierbezeichnung".equals(_rows.get(n).label())) {
				_rows.set(n, new Row("Wertpapierbezeichnung", name, null));
				// The second line of the name of the standard security.
				_rows.set(n + 1, new Row(null, "Reg.Shares (Test)", null));
			}
		}
		return this;
	}

	/**
	 * Another depot and settlement account than the standard ones; called after {@link #end}.
	 */
	public ArtificialSettlementLayout accounts(String depot, String iban) {
		_depot = depot;
		for (int n = 0; n < _rows.size(); n++) {
			if ("Abrechnungs-IBAN".equals(_rows.get(n).label())) {
				_rows.set(n, new Row("Abrechnungs-IBAN", iban, null));
			}
		}
		return this;
	}

	/** A line of the main block: label, value and, for an amount, the right-aligned number. */
	public ArtificialSettlementLayout row(String label, String value, String number) {
		_rows.add(new Row(label, value, number));
		return this;
	}

	/** An amount line in EUR. */
	public ArtificialSettlementLayout eur(String label, String number) {
		return row(label, "EUR", number);
	}

	/** The end amount and the lines below it. */
	public ArtificialSettlementLayout end(String label, String number) {
		return end(label, number, "13.11.2032");
	}

	/** The end amount and the lines below it, with the given value date. */
	public ArtificialSettlementLayout end(String label, String number, String valueDay) {
		return eur(label, number).row("Abrechnungs-IBAN", "DE43 1234 5678 9012 3456 78", null)
			.row("Valuta", valueDay, null);
	}

	/** Continues the main block on a second page from the line added next. */
	public ArtificialSettlementLayout pageBreak() {
		_firstPage = _rows.size();
		return this;
	}

	/** A line of free text below the main block. */
	public ArtificialSettlementLayout note(String note) {
		_notes.add(note);
		return this;
	}

	/** No footer sentence below the notes. */
	public ArtificialSettlementLayout withoutFooter() {
		_footer = false;
		return this;
	}

	/** A code of the print shop runs down the left margin, so that some of its characters stand beside the lines. */
	public ArtificialSettlementLayout marginCode() {
		_marginCode = true;
		return this;
	}

	/** The labels of the depot header without colon, and another label for the depot number. */
	public ArtificialSettlementLayout plainHeader(String depotLabel) {
		_colons = false;
		_depotLabel = depotLabel;
		return this;
	}

	private void header(ArtificialPdf pdf, String page) {
		String colon = _colons ? ":" : "";
		pdf.text(330f, 168.6f, "Depotinhaber" + colon).words(429.3f, 168.6f, "Erika Mustermann");
		pdf.words(429.3f, 180.9f, "Max Mustermann");
		pdf.text(330f, 194.1f, _depotLabel + colon).text(429.3f, 194.1f, _depot);
		pdf.text(330f, 206.7f, "Datum" + colon).text(429.3f, 206.7f, "12.11.2032");
		pdf.text(330f, 219.0f, "Seite" + colon).text(429.3f, 219.0f, page);
	}

	/**
	 * The layout of the settlement.
	 */
	public ArtificialPdf layout() {
		boolean twoPages = _firstPage < _rows.size();
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.text(69.3f, 138.9f, "Artificial Test Bank AG · 00000 Musterstadt");
		pdf.text(66.6f, 186.9f, "Erika Mustermann").text(66.6f, 198.6f, "und Max Mustermann");
		pdf.text(66.6f, 210.6f, "Musterweg 1").text(66.6f, 222.3f, "12345 Musterstadt");
		header(pdf, twoPages ? "1 von 2" : "1 von 1");

		float y = 296.1f;
		for (int n = 0; n < _rows.size(); n++) {
			if (n == _firstPage) {
				pdf.text(69.3f, 800.7f, "Artificial Test Bank AG · Musterallee 2 · 00000 Musterstadt");
				pdf.newPage();
				header(pdf, "2 von 2");
				y = 260f;
			}
			Row row = _rows.get(n);
			if (row.label() != null) {
				pdf.text(66.6f, y, row.label());
			}
			if (row.value() != null && !row.value().isEmpty()) {
				pdf.text(236.7f, y, row.value());
			}
			if (row.number() != null) {
				pdf.right(401f, y, row.number());
			}
			y += 12f;
		}
		if (_marginCode) {
			for (int n = 0; n < 60; n++) {
				pdf.text(20f, 280f + 6f * n, String.valueOf(n % 10));
			}
		}
		y += 4.5f;
		for (String note : _notes) {
			pdf.words(66.6f, y, note);
			y += 12f;
		}
		if (_footer) {
			pdf.words(66.6f, 743.4f, "Bei Fragen besuchen Sie uns einfach unter www.example.org - dort gibt es");
			pdf.text(66.6f, 755.7f, "Antworten.");
		}
		return pdf;
	}

	/**
	 * The PDF file of the settlement.
	 */
	public byte[] toPdf() {
		return layout().toPdf();
	}
}
