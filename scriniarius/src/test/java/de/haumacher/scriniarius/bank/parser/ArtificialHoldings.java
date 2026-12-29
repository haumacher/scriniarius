/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.List;

/**
 * Artificial fixtures for the document type <code>ING:Bestandsdetails</code>: PDFs generated at test
 * time that reproduce the layout of the detail view of one security of a depot with invented
 * values.
 *
 * <p>
 * No value here comes from a real document; persons, numbers, securities and amounts are made up.
 * </p>
 *
 * @param dx
 *        Horizontal shift of the whole layout.
 * @param dy
 *        Vertical shift of the whole layout.
 * @param holder
 *        The holder printed below the title.
 * @param viewedAt
 *        Date and time of the view as printed.
 * @param depotType
 *        The kind of depot.
 * @param depot
 *        The depot number.
 * @param depotTotal
 *        The total value of the depot as printed, with currency.
 * @param securityName
 *        The name of the security.
 * @param isin
 *        The ISIN.
 * @param wkn
 *        The WKN.
 * @param quantity
 *        The holding as printed, with unit.
 * @param oldQuantity
 *        The old holding as printed, with unit.
 * @param cost
 *        Cost price and cost value as printed.
 * @param price
 *        Price and market value as printed.
 * @param gain
 *        The gain as printed, with currency.
 * @param gainPercent
 *        The gain in percent as printed, in parentheses.
 * @param turnovers
 *        The lines of the table of turnovers.
 */
public record ArtificialHoldings(float dx, float dy, String holder, String viewedAt, String depotType,
		String depot, String depotTotal, String securityName, String isin, String wkn, String quantity,
		String oldQuantity, String cost, String price, String gain, String gainPercent, List<Turnover> turnovers) {

	/**
	 * A line of the table of turnovers, the values as printed.
	 */
	public record Turnover(String date, String type, String quantity, String price, String total) {
		// Pure data.
	}

	/**
	 * 25 shares bought at 80,00 (2.004,90 including fees, 80,196 per share), now at 101,50 =
	 * 2.537,50; gain 532,60; the depot is worth 12.345,67.
	 */
	public static final ArtificialHoldings SINGLE = new ArtificialHoldings(0f, 0f, "Erika Mustermann",
		"03.02.2031 14:05 Uhr", "Direkt-Depot", "1234567890", "12.345,67 EUR", "Artificial Europe Test ETF A",
		"XX000TEST010", "TEST01", "25 Stück", "0 Stück", "80,196 EUR / 2.004,90 EUR", "101,50 EUR / 2.537,50 EUR",
		"+532,60 EUR", "(+26,56 %)", List.of(new Turnover("17.11.2029", "Kauf", "25", "80,00", "2.004,90")));

	/**
	 * The same layout shifted on the page, a fractional holding built by two purchases, and a
	 * loss: 7,5 shares at 96,40 = 723,00; cost 100,254 per share = 751,90; loss 28,90.
	 */
	public static final ArtificialHoldings SHIFTED = new ArtificialHoldings(12f, 31f, "Max Mustermann",
		"28.02.2032 09:41 Uhr", "Test-Depot", "9876543210", "723,00 EUR", "Artificial World Fund Thesaurierend",
		"YY000TEST034", "TEST03", "7,5 Stück", "0 Stück", "100,254 EUR / 751,90 EUR", "96,40 EUR / 723,00 EUR",
		"-28,90 EUR", "(-3,84 %)", List.of(new Turnover("02.01.2032", "Kauf aus Sparplan", "2,5", "101,00", "252,50"),
			new Turnover("01.12.2031", "Kauf", "5", "99,00", "499,40")));

	/**
	 * A view whose numbers do not fit: 25 shares at 101,50 are not 2.600,00. The gain is consistent
	 * with the wrong value.
	 */
	public static final ArtificialHoldings INCONSISTENT = new ArtificialHoldings(0f, 0f, "Erika Mustermann",
		"03.02.2031 14:05 Uhr", "Direkt-Depot", "1234567890", "12.345,67 EUR", "Artificial Europe Test ETF A",
		"XX000TEST010", "TEST01", "25 Stück", "0 Stück", "80,196 EUR / 2.004,90 EUR", "101,50 EUR / 2.600,00 EUR",
		"+595,10 EUR", "(+29,68 %)", List.of(new Turnover("17.11.2029", "Kauf", "25", "80,00", "2.004,90")));

	/**
	 * This fixture with another ISIN.
	 */
	public ArtificialHoldings withIsin(String other) {
		return new ArtificialHoldings(dx, dy, holder, viewedAt, depotType, depot, depotTotal, securityName, other, wkn,
			quantity, oldQuantity, cost, price, gain, gainPercent, turnovers);
	}

	/**
	 * The layout of this view.
	 */
	public ArtificialPdf layout() {
		float label = 94.7f + dx;
		float value = 266.4f + dx;
		ArtificialPdf pdf = new ArtificialPdf();

		// Title in a large font, holder and time of the view below it.
		pdf.size(18f).text(94.8f + dx, 55.5f + dy, "Bestandsdetails");
		pdf.size(7f).text(label, 108.6f + dy, holder).text(label, 119.2f + dy, viewedAt);

		// The depot: kind and "Gesamtwert" on one line, number and right-aligned value below.
		pdf.size(9f).text(136.7f + dx, 157.4f + dy, depotType);
		pdf.size(8f).text(474.9f + dx, 157.1f + dy, "Gesamtwert");
		pdf.size(9f).text(136.7f + dx, 172.7f + dy, depot).right(524f + dx, 174.6f + dy, depotTotal);

		// Details: labels left, values right; the name is printed slightly above its label, in a
		// larger font, followed by the lines of a link and the line with ISIN and WKN.
		pdf.size(13f).text(label, 240.6f + dy, "Details");
		pdf.size(9f).text(label, 272.7f + dy, "Wertpapier");
		pdf.size(10.5f).text(value, 270.3f + dy, securityName);
		pdf.size(7f).text(value, 291.3f + dy, "(https://www.example.org/Details.aspx?");
		pdf.text(value, 313.8f + dy, "isin=" + isin + ")");
		pdf.size(9f).text(value, 342.5f + dy, "ISIN " + isin + " / WKN " + wkn);
		pdf.text(label, 372.0f + dy, "Bestand").text(value, 372.0f + dy, quantity);
		pdf.text(label, 398.6f + dy, "Altbestand").text(value, 398.6f + dy, oldQuantity);
		pdf.text(label, 428.9f + dy, "Einstandskurs / Einstandswert").text(value, 428.9f + dy, cost);
		pdf.text(label, 455.4f + dy, "Kurs / Kurswert").text(value, 455.4f + dy, price);
		pdf.size(6.5f).text(value, 470.7f + dy, "Aktueller Preis Testhandel - 14:05 Uhr");
		pdf.size(9f).text(label, 495.9f + dy, "Gewinn / Verlust").text(value, 495.9f + dy, gain);
		pdf.text(336.8f + dx, 495.9f + dy, gainPercent);

		// Turnovers: header row, then a line per turnover with number and unit as separate runs,
		// the numbers right-aligned.
		pdf.size(13f).text(label, 534.5f + dy, "Umsätze");
		float y = 567.0f + dy;
		pdf.size(7f).text(102.7f + dx, y, "Datum").text(179.8f + dx, y, "Umsatzart");
		pdf.text(283.3f + dx, y, "Stück / Nominale").text(414.3f + dx, y, "Kurs").text(473.3f + dx, y, "Gegenwert*");
		for (Turnover turnover : turnovers) {
			y += 31.3f;
			pdf.text(102.2f + dx, y, turnover.date()).text(179.4f + dx, y, turnover.type());
			pdf.right(323.3f + dx, y, turnover.quantity()).text(325.3f + dx, y, "Stück");
			pdf.right(414.4f + dx, y, turnover.price()).text(416.4f + dx, y, "EUR");
			pdf.right(500.2f + dx, y, turnover.total()).text(502.2f + dx, y, "EUR");
		}
		y += 36.7f;
		pdf.size(8f).text(328.7f + dx, y, "*inkl. Orderprovision, Courtage, Stückzinsen u.ä.");
		pdf.size(7f).text(201.2f + dx, 780f, "© Artificial Test Bank AG. Musterstadt. Bei Tests ausgedacht.");
		return pdf;
	}

	/**
	 * The PDF file of this view.
	 */
	public byte[] toPdf() {
		return layout().toPdf();
	}
}
