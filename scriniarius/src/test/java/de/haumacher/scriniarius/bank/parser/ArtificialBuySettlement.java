/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.List;

/**
 * Artificial fixtures for the document type <code>ING:Wertpapierabrechnung</code> (buy): PDFs
 * generated at test time that reproduce the two known layouts with invented values.
 *
 * <p>
 * No value here comes from a real document; persons, numbers, securities and amounts are made up.
 * </p>
 *
 * @param savingsPlan
 *        The layout variant: <code>true</code> for the settlement of a savings plan (execution day
 *        without time, a discount with negative amount and a subtotal), <code>false</code> for a
 *        single order (execution day with time, a commission, no subtotal).
 * @param documentDate
 *        The date of the document as printed.
 * @param orderType
 *        The text right of the title.
 * @param orderNumber
 *        The order number.
 * @param isin
 *        The ISIN.
 * @param wkn
 *        The WKN.
 * @param securityName
 *        The two lines of the name of the security.
 * @param quantity
 *        The number of shares as printed.
 * @param price
 *        The price as printed.
 * @param tradingVenue
 *        The trading venue.
 * @param executionDate
 *        The execution day as printed.
 * @param executionTime
 *        The execution time as printed, only used for a single order.
 * @param grossValue
 *        The gross value as printed.
 * @param adjustment
 *        The discount (savings plan) or commission (single order) as printed.
 * @param netTotal
 *        The end amount as printed.
 * @param iban
 *        The IBAN of the settlement account in printed groups.
 * @param valueDate
 *        The value date as printed.
 * @param depot
 *        The depot number.
 * @param holders
 *        The holders of the depot, one per line.
 * @param notes
 *        The lines of free text below the main block.
 */
public record ArtificialBuySettlement(boolean savingsPlan, String documentDate, String orderType,
		String orderNumber, String isin, String wkn, List<String> securityName, String quantity, String price,
		String tradingVenue, String executionDate, String executionTime, String grossValue, String adjustment,
		String netTotal, String iban, String valueDate, String depot, List<String> holders, List<String> notes) {

	/** Left edge of the label column. */
	private static final float LABEL = 66.6f;

	/** Left edge of the value column. */
	private static final float VALUE = 236.7f;

	/** Right edge of the right-aligned numbers. */
	private static final float NUMBER_RIGHT = 401f;

	/** Left edge of the labels of the depot header. */
	private static final float HEADER_LABEL = 330f;

	/** Left edge of the values of the depot header. */
	private static final float HEADER_VALUE = 429.3f;

	/**
	 * The savings plan layout: 2,5 shares at 40,124 = 100,31; discount 5,31; end amount 95,00.
	 */
	public static final ArtificialBuySettlement SAVINGS_PLAN = new ArtificialBuySettlement(true, "05.03.2031",
		"Kauf aus Sparplan", "111222333.001", "XX0000TEST16", "TEST01",
		List.of("Artificial Global Fund", "Reg.Shares A (Test) o.N."), "2,50000", "40,12400", "Testbörse Ausl.",
		"04.03.2031", null, "100,31", "- 5,31", "95,00", "DE43 1234 5678 9012 3456 78", "06.03.2031",
		"1234567890", List.of("Erika Mustermann", "Max Mustermann"),
		List.of("Wertpapiere zugunsten Musterverwahrung Ausland.",
			"Der reguläre Ausgabeaufschlag von 5,000% ist im Kurs enthalten."));

	/**
	 * The single order layout: 12 shares at 103,50 = 1.242,00; commission 6,90; end amount 1.248,90.
	 */
	public static final ArtificialBuySettlement SINGLE_ORDER = new ArtificialBuySettlement(false, "12.11.2032",
		"Kauf", "444555666.001", "YY0000TEST22", "TEST02",
		List.of("Artificial Industries Corp.", "Reg.Shares (Test)/1 YY-,000001"), "12,00", "103,50", "Testhandel",
		"11.11.2032", "um 09:15:42 Uhr", "1.242,00", "6,90", "1.248,90", "DE43 1234 5678 9012 3456 78",
		"13.11.2032", "1234567890", List.of("Erika Mustermann", "Max Mustermann"),
		List.of("Wertpapiere zugunsten Mustersammelverwahrung.",
			"Diese Order wurde mit folgendem Limit / -typ erteilt: 104,00 EUR",
			"Auftraggeber war Erika Mustermann."));

	/**
	 * A single order whose numbers do not fit: 12 shares at 103,50 are not 1.300,00. The end amount
	 * is consistent with the wrong gross value.
	 */
	public static final ArtificialBuySettlement INCONSISTENT = new ArtificialBuySettlement(false, "12.11.2032",
		"Kauf", "444555666.002", "YY0000TEST22", "TEST02",
		List.of("Artificial Industries Corp.", "Reg.Shares (Test)/1 YY-,000001"), "12,00", "103,50", "Testhandel",
		"11.11.2032", "um 09:15:42 Uhr", "1.300,00", "6,90", "1.306,90", "DE43 1234 5678 9012 3456 78",
		"13.11.2032", "1234567890", List.of("Erika Mustermann", "Max Mustermann"),
		List.of("Wertpapiere zugunsten Mustersammelverwahrung."));

	/**
	 * The layout of this settlement.
	 */
	public ArtificialPdf layout() {
		ArtificialPdf pdf = new ArtificialPdf();

		// Sender line, address block on the left, depot header on the right: both blocks share
		// the vertical range, but not the lines.
		pdf.text(69.3f, 138.9f, "Artificial Test Bank AG · 00000 Musterstadt");
		pdf.text(HEADER_LABEL, 168.6f, "Depotinhaber:");
		float y = 168.6f;
		for (String holder : holders) {
			pdf.words(HEADER_VALUE, y, holder);
			y += 12.3f;
		}
		pdf.text(LABEL, 186.9f, "Erika Mustermann");
		pdf.text(LABEL, 198.6f, "und Max Mustermann");
		pdf.text(HEADER_LABEL, 194.1f, "Direkt-Depot Nr.:").text(HEADER_VALUE, 194.1f, depot);
		pdf.text(LABEL, 210.6f, "Musterweg 1");
		pdf.text(HEADER_LABEL, 206.7f, "Datum:").text(HEADER_VALUE, 206.7f, documentDate);
		pdf.text(LABEL, 222.3f, "12345 Musterstadt");
		pdf.text(HEADER_LABEL, 219.0f, "Seite:").text(HEADER_VALUE, 219.0f, "1 von 1");

		// Main block: label, value, and for amounts the right-aligned number as a run of its own.
		pdf.text(LABEL, 296.1f, "Wertpapierabrechnung").text(VALUE, 296.1f, orderType);
		pdf.text(LABEL, 308.7f, "Ordernummer").text(VALUE, 308.7f, orderNumber);
		pdf.text(LABEL, 325.8f, "ISIN (WKN)").text(VALUE, 325.8f, isin + " (" + wkn + ")");
		pdf.text(LABEL, 337.5f, "Wertpapierbezeichnung").text(VALUE, 337.5f, securityName.get(0));
		pdf.text(VALUE, 349.5f, securityName.get(1));
		pdf.text(LABEL, 369.9f, "Nominale").text(VALUE, 369.9f, "Stück").right(NUMBER_RIGHT, 369.9f, quantity);
		pdf.text(LABEL, 381.9f, "Kurs").text(VALUE, 381.9f, "EUR").right(NUMBER_RIGHT, 381.9f, price);
		pdf.text(LABEL, 393.6f, "Handelsplatz").text(VALUE, 393.6f, tradingVenue);
		if (savingsPlan) {
			pdf.text(LABEL, 405.3f, "Ausführungstag").text(VALUE, 405.3f, executionDate);
		} else {
			pdf.text(LABEL, 405.3f, "Ausführungstag").text(142.2f, 405.3f, "/ -zeit");
			pdf.text(VALUE, 405.3f, executionDate).text(290.7f, 405.3f, executionTime);
		}
		pdf.text(LABEL, 421.8f, "Kurswert").text(VALUE, 421.8f, "EUR").right(NUMBER_RIGHT, 421.8f, grossValue);
		if (savingsPlan) {
			pdf.text(LABEL, 433.5f, "Rabatt").text(VALUE, 433.5f, "EUR").right(NUMBER_RIGHT, 433.5f, adjustment);
			pdf.text(LABEL, 445.2f, "Zwischensumme").text(VALUE, 445.2f, "EUR")
				.right(NUMBER_RIGHT, 445.2f, netTotal);
			y = 464.7f;
		} else {
			pdf.text(LABEL, 433.5f, "Provision").text(VALUE, 433.5f, "EUR")
				.right(NUMBER_RIGHT, 433.5f, adjustment);
			y = 453.0f;
		}
		pdf.text(LABEL, y, "Endbetrag zu Ihren Lasten").text(VALUE, y, "EUR").right(NUMBER_RIGHT, y, netTotal);
		y += 20.7f;
		pdf.text(LABEL, y, "Abrechnungs-IBAN").text(VALUE, y, iban);
		y += 11.7f;
		pdf.text(LABEL, y, "Valuta").text(VALUE, y, valueDate);

		// Notes: the first one a single run, further ones word by word or as a single run.
		y += 16.5f;
		pdf.text(LABEL, y, notes.get(0));
		y += 13.5f;
		for (String note : notes.subList(1, notes.size())) {
			if (savingsPlan) {
				pdf.words(LABEL, y, note);
			} else {
				pdf.text(LABEL, y, note);
			}
			y += 12f;
		}

		// Footer.
		pdf.words(LABEL, 743.4f, "Bei Fragen besuchen Sie uns einfach unter www.example.org - dort gibt es");
		pdf.text(LABEL, 755.7f, "Antworten.");
		pdf.text(69.3f, 800.7f, "Artificial Test Bank AG · Musterallee 2 · 00000 Musterstadt · Bei Tests ausgedacht");
		return pdf;
	}

	/**
	 * The PDF file of this settlement.
	 */
	public byte[] toPdf() {
		return layout().toPdf();
	}
}
