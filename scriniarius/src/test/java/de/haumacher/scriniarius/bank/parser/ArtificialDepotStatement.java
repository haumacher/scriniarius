/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.List;

/**
 * Artificial fixtures for the document type <code>ING:Jahresdepotauszug</code>: PDFs generated at
 * test time that reproduce the layout of the annual depot statement with invented values.
 *
 * <p>
 * No value here comes from a real document; persons, numbers, securities and amounts are made up.
 * </p>
 *
 * @param documentDate
 *        The date of the document as printed.
 * @param statementDate
 *        The date the statement is closed at, as printed.
 * @param depot
 *        The depot number.
 * @param holders
 *        The holders of the depot.
 * @param positions
 *        The positions of the depot.
 * @param firstPage
 *        The number of positions on the first page; the others are on a second page. With all
 *        positions on the first page, the statement has one page.
 * @param carryOver
 *        The carry-over at the end of the first page as printed, if there is a second page.
 * @param count
 *        The stated number of positions.
 * @param total
 *        The total value as printed.
 */
public record ArtificialDepotStatement(String documentDate, String statementDate, String depot, List<String> holders,
		List<Position> positions, int firstPage, String carryOver, String count, String total) {

	/**
	 * A position of the depot, the values as printed.
	 *
	 * @param quantity
	 *        The number of shares.
	 * @param name
	 *        The lines of the name.
	 * @param isin
	 *        The ISIN.
	 * @param wkn
	 *        The WKN.
	 * @param price
	 *        The price with currency, <code>null</code> for a position without price.
	 * @param value
	 *        The value with currency, <code>null</code> for a position without price.
	 */
	public record Position(String quantity, List<String> name, String isin, String wkn, String price, String value) {
		// Pure data.
	}

	private static final Position FUND =
		new Position("40", List.of("ARTIFICIAL TECH FUND", "Inhaber-Anteile"), "XX000TEST010", "TEST01", "150,25 EUR",
			"6.010,00 EUR");

	private static final Position FRACTION = new Position("106,25", List.of("Artificial Balanced Fund I",
		"Inhaber-Anteile LD"), "XX000TEST028", "TEST02", "140,32 EUR", "14.909,00 EUR");

	private static final Position PENNY = new Position("65", List.of("Artificial Holding N.V.",
		"Aandelen aan toonder B EO -,01"), "YY000TEST034", "TEST03", "0,051 EUR", "3,32 EUR");

	private static final Position UNPRICED = new Position("12", List.of("Artificial Unlisted Corp.",
		"Namens-Aktien o.N.", "(nicht notiert)"), "ZZ000TEST040", "TEST04", null, null);

	private static final Position LAST = new Position("34,4336", List.of("Artificial Health Fund",
		"Inhaber-Anteile NC"), "XX000TEST051", "TEST05", "212,03 EUR", "7.300,96 EUR");

	/**
	 * Two pages: four positions on the first page, one of them without price, the fifth on the
	 * second page. 6.010,00 + 14.909,00 + 3,32 + 7.300,96 = 28.223,28.
	 */
	public static final ArtificialDepotStatement TWO_PAGES = new ArtificialDepotStatement("09.01.2032", "31.12.2031",
		"1234567890", List.of("Erika Mustermann", "Max Mustermann"), List.of(FUND, FRACTION, PENNY, UNPRICED, LAST),
		4, "20.922,32 EUR", "5", "28.223,28 EUR");

	/**
	 * One page with three positions: 6.010,00 + 14.909,00 + 3,32 = 20.922,32.
	 */
	public static final ArtificialDepotStatement ONE_PAGE = new ArtificialDepotStatement("08.01.2033", "31.12.2032",
		"9876543210", List.of("Max Mustermann"), List.of(FUND, FRACTION, PENNY), 3, null, "3", "20.922,32 EUR");

	/**
	 * The statement {@link #TWO_PAGES} with a total that is not the sum of the positions.
	 */
	public static final ArtificialDepotStatement WRONG_TOTAL = new ArtificialDepotStatement("09.01.2032",
		"31.12.2031", "1234567890", List.of("Erika Mustermann", "Max Mustermann"),
		List.of(FUND, FRACTION, PENNY, UNPRICED, LAST), 4, "20.922,32 EUR", "5", "28.323,28 EUR");

	/**
	 * This statement with other positions.
	 */
	public ArtificialDepotStatement withPositions(List<Position> other) {
		return new ArtificialDepotStatement(documentDate, statementDate, depot, holders, other,
			Math.min(firstPage, other.size()), carryOver,
			count, total);
	}

	/**
	 * The layout of this statement.
	 */
	public ArtificialPdf layout() {
		boolean twoPages = firstPage < positions.size();
		ArtificialPdf pdf = new ArtificialPdf();

		// First page: address block, depot header, title and the paragraph with the statement date.
		pdf.size(5.5f).text(66.6f, 135.9f, "Artificial Test Bank AG   00000 Musterstadt");
		pdf.size(9f).text(66.6f, 186.9f, "Erika Mustermann").text(66.6f, 198.6f, "und Max Mustermann");
		pdf.text(66.6f, 210.6f, "Musterweg 1").text(66.6f, 222.3f, "12345 Musterstadt");
		depotHeader(pdf, twoPages ? "1 von 2" : "1 von 1");
		pdf.text(66.6f, 283.2f, "Jahresdepotauszug");
		pdf.words(66.6f, 306.3f, "Wir übersenden Ihnen hiermit die zum " + statementDate
			+ " abgeschlossene Aufstellung der für Sie verwahrten");
		pdf.words(66.6f, 318.9f, "Wertpapiere. Bitte prüfen Sie diese Aufstellung umgehend.");

		float y = table(pdf, 358.5f, positions.subList(0, firstPage));
		if (twoPages) {
			pdf.size(9f).text(348.9f, y + 14.1f, "Übertrag Kurswert").right(548.5f, y + 14.1f, carryOver);
			footer(pdf);

			pdf.newPage();
			depotHeader(pdf, "2 von 2");
			y = table(pdf, 293.4f, positions.subList(firstPage, positions.size()));
		}

		// The closing line and running text below it, which mentions words of the table.
		y += 19.8f;
		pdf.size(9f).text(66.6f, y, "Anzahl Posten: " + count).text(247.8f, y, "Gesamtkurswert");
		pdf.right(548.5f, y, total);
		pdf.words(66.6f, y + 23.1f, "Soweit Kursangaben fehlen, handelt es sich um Wertpapiere ohne Jahresschlusskurs.");
		pdf.words(66.6f, y + 46.8f, "Sie haben noch weitere Depots? Übertragen Sie Ihre Wertpapiere doch einfach in Ihr");
		pdf.words(66.6f, y + 59.1f, "kostenloses Depotbestand-Konto bei uns.");
		footer(pdf);
		return pdf;
	}

	private void depotHeader(ArtificialPdf pdf, String page) {
		pdf.size(9f).text(330f, 168.6f, "Depotinhaber:");
		float y = 168.6f;
		for (String holder : holders) {
			pdf.words(429.3f, y, holder);
			y += 12.3f;
		}
		pdf.text(330f, 194.1f, "Direkt-Depot Nr.:").text(429.3f, 194.1f, depot);
		pdf.text(330f, 206.7f, "Datum:").text(429.3f, 206.7f, documentDate);
		pdf.text(330f, 219.0f, "Seite:").text(429.3f, 219.0f, page);
	}

	/**
	 * Places the header row at the given position and the given positions below it.
	 *
	 * @return The vertical position of the empty line below the last position.
	 */
	private static float table(ArtificialPdf pdf, float top, List<Position> rows) {
		pdf.size(9f).text(66.6f, top, "Depotbestand").text(180f, top, "Wertpapier-Informationen");
		pdf.text(370.8f, top, "Kurs/Dev.kurs").text(506.1f, top, "Kurswert");
		pdf.size(8f);
		float y = top + 11.1f;
		for (Position position : rows) {
			// An empty line is a run with a space.
			pdf.text(66.6f, y, " ");
			y += 8.4f;
			pdf.text(66.6f, y, position.quantity()).text(151.5f, y, "Stück").text(180f, y, position.name().get(0));
			if (position.price() != null) {
				pdf.right(434.9f, y, position.price()).right(548.3f, y, position.value());
			}
			for (String line : position.name().subList(1, position.name().size())) {
				y += 10.8f;
				pdf.text(180f, y, line);
			}
			y += 10.8f;
			pdf.text(180f, y, "ISIN (WKN):").text(247.8f, y, position.isin() + " (" + position.wkn() + ")");
			y += 10.8f;
		}
		pdf.text(66.6f, y, " ");
		return y;
	}

	private static void footer(ArtificialPdf pdf) {
		pdf.size(5.5f).text(69.3f, 800.7f, "Artificial Test Bank AG   Musterallee 2   00000 Musterstadt   Bei Tests ausgedacht");
		pdf.size(9f);
	}

	/**
	 * The PDF file of this statement.
	 */
	public byte[] toPdf() {
		return layout().toPdf();
	}
}
