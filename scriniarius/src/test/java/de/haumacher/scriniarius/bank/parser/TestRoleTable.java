/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

/**
 * Test of {@link de.haumacher.scriniarius.bank.parser.RoleTable} through
 * {@link ParserFunctions#roleTable(List, Map)}: tables with known headers, with unknown ones, and
 * those that must be refused.
 */
@SuppressWarnings("javadoc")
public class TestRoleTable extends TestCase {

	private static final Map<String, List<String>> HOLDINGS =
		Map.of("quantity", List.of(), "security", List.of(), "price", List.of(), "value", List.of());

	private static final String FUND = "XX000TEST010";

	private static final String OTHER = "XX000TEST028";

	/** The columns of a layout: left edge of quantity and name, right edge of price and value. */
	private record Layout(float quantity, float name, float price, float value, String... headers) {

		ArtificialPdf header(ArtificialPdf pdf, float y) {
			pdf.text(quantity, y, headers[0]).text(name, y, headers[1]);
			pdf.right(price, y, headers[2]);
			return pdf.right(value, y, headers[3]);
		}

		void row(ArtificialPdf pdf, float y, String shares, String title, String rate, String worth, String isin) {
			pdf.text(quantity, y, shares).text(name, y, title);
			if (rate != null) {
				pdf.right(price, y, rate).right(value, y, worth);
			}
			pdf.text(name, y + 11, "Inhaber-Anteile").text(name, y + 22, "ISIN " + isin);
		}
	}

	private static final Layout UNKNOWN = new Layout(60, 150, 400, 520, "Alpha", "Beta", "Gamma", "Delta");

	private static byte[] holdings(Layout layout) {
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.words(60, 60, "Aufstellung vom 31.12.2031 zu Auftrag 4711");
		layout.header(pdf, 100);
		layout.row(pdf, 120, "10", "Artificial Tech Fund", "100,00 EUR", "1.000,00 EUR", FUND);
		layout.row(pdf, 160, "12", "Artificial Unlisted Corp.", null, null, "ZZ000TEST040");
		pdf.newPage();
		layout.header(pdf, 100);
		layout.row(pdf, 120, "4,5", "Artificial World ETF", "1.200,10 EUR", "5.400,45 EUR", OTHER);
		pdf.text(60, 180, "Zusammen").right(layout.value(), 180, "6.400,45 EUR");
		return pdf.toPdf();
	}

	public void testKnownHeaders() throws Exception {
		Map<String, Object> table =
			read(HOLDINGS, holdings(new Layout(60, 150, 400, 520, "Stückzahl", "Gattung", "Einheitskurs", "Marktwert")));
		assertEquals(Boolean.FALSE, table.get("byContent"));
		assertHoldings(table);
	}

	/** Headers given by the script. */
	public void testOwnHeaders() throws Exception {
		Map<String, Object> table = read(Map.of("quantity", List.of("Alpha"), "security", List.of("Beta"), "price",
			List.of("Gamma"), "value", List.of("Delta")), holdings(UNKNOWN));
		assertEquals(Boolean.FALSE, table.get("byContent"));
		assertHoldings(table);
	}

	public void testUnknownHeaders() throws Exception {
		Map<String, Object> table = read(HOLDINGS, holdings(UNKNOWN));
		assertEquals(Boolean.TRUE, table.get("byContent"));
		assertHoldings(table);
	}

	/** The name first, then quantity, value and price. */
	public void testOtherOrder() throws Exception {
		for (String[] headers : new String[][] { { "Alpha", "Beta", "Gamma", "Delta" },
			{ "Anzahl", "Wertpapier", "Kurs", "Kurswert" } }) {
			ArtificialPdf pdf = new ArtificialPdf();
			pdf.text(60, 100, headers[1]).right(300, 100, headers[0]).right(400, 100, headers[3]).right(500, 100, headers[2]);
			float y = 120;
			for (String[] row : new String[][] { { "10", "100,00 EUR", "1.000,00 EUR", FUND },
				{ "3", "20,00 EUR", "60,00 EUR", OTHER } }) {
				pdf.text(60, y, "Artificial Fund").right(300, y, row[0]).right(400, y, row[2]).right(500, y, row[1]);
				pdf.text(60, y + 11, "ISIN " + row[3]);
				y += 40;
			}
			List<Map<?, ?>> rows = rows(read(HOLDINGS, pdf.toPdf()));
			assertEquals(2, rows.size());
			assertEquals(Map.of("quantity", "3", "security", "Artificial Fund\nISIN " + OTHER, "price", "20,00 EUR", "value",
				"60,00 EUR"), rows.get(1));
		}
	}

	/** A closing line with an unknown text below the names is no part of the last position. */
	public void testClosingLineBelowTheNames() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.text(60, 100, "Wertpapier").right(300, 100, "Anzahl").right(400, 100, "Kurs").right(500, 100, "Kurswert");
		pdf.text(60, 120, "Artificial Fund").right(300, 120, "3").right(400, 120, "20,00 EUR").right(500, 120, "60,00 EUR");
		pdf.text(60, 131, "ISIN " + FUND);
		pdf.text(60, 160, "Vermögen").right(500, 160, "60,00 EUR");
		Map<String, Object> table = read(HOLDINGS, pdf.toPdf());
		assertEquals(List.of(Map.of("quantity", "3", "security", "Artificial Fund\nISIN " + FUND, "price", "20,00 EUR",
			"value", "60,00 EUR")), rows(table));
		assertEquals("60,00 EUR", table.get("total"));
	}

	/** Market value and cost both are quantity * price: nobody knows which one is meant. */
	public void testAmbiguousContent() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf();
		float y = 120;
		for (String[] row : new String[][] { { "10", "100,00 EUR", "1.000,00 EUR", "90,00 EUR", "900,00 EUR", FUND },
			{ "3", "20,00 EUR", "60,00 EUR", "30,00 EUR", "90,00 EUR", OTHER } }) {
			pdf.text(60, y, row[0]).text(100, y, "Artificial Fund").right(280, y, row[1]).right(360, y, row[2]);
			pdf.right(440, y, row[3]).right(520, y, row[4]).text(100, y + 11, "ISIN " + row[5]);
			y += 40;
		}
		assertRefused("several columns have quantity * price = value", pdf.toPdf());
	}

	public void testNoTable() throws Exception {
		assertRefused("fewer than two securities", new ArtificialPdf().text(60, 100, "Ein Brief ohne Tabelle").toPdf());
		// One row proves nothing.
		ArtificialPdf single = new ArtificialPdf();
		UNKNOWN.row(single, 120, "10", "Artificial Tech Fund", "100,00 EUR", "1.000,00 EUR", FUND);
		assertRefused("fewer than two securities", single.toPdf());
	}

	/** Lines of an account, numbers and units as separate runs. */
	public void testTurnovers() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.text(60, 100, "Datum").text(150, 100, "Umsatzart").right(330, 100, "Stück / Nominale").right(420, 100, "Kurs")
			.right(520, 100, "Betrag");
		pdf.text(60, 120, "05.03.2031").text(150, 120, "Kauf").words(290, 120, "10 Stück").words(385, 120, "1,50 EUR")
			.words(480, 120, "15,00 EUR");
		List<Map<?, ?>> rows = rows(read(Map.of("date", List.of()), pdf.toPdf()));
		assertEquals(1, rows.size());
		Map<String, List<String>> roles = new LinkedHashMap<>();
		for (String role : List.of("date", "text", "quantity", "price", "value")) {
			roles.put(role, List.of());
		}
		assertEquals(List.of(Map.of("date", "05.03.2031", "text", "Kauf", "quantity", "10 Stück", "price", "1,50 EUR",
			"value", "15,00 EUR")), rows(read(roles, pdf.toPdf())));
	}

	private static void assertHoldings(Map<String, Object> table) {
		List<Map<?, ?>> rows = rows(table);
		assertEquals(3, rows.size());
		assertEquals(Map.of("quantity", "10", "security", "Artificial Tech Fund\nInhaber-Anteile\nISIN " + FUND, "price",
			"100,00 EUR", "value", "1.000,00 EUR"), rows.get(0));
		assertEquals(Map.of("quantity", "12", "security",
			"Artificial Unlisted Corp.\nInhaber-Anteile\nISIN ZZ000TEST040"), rows.get(1));
		assertEquals(Map.of("quantity", "4,5", "security", "Artificial World ETF\nInhaber-Anteile\nISIN " + OTHER, "price",
			"1.200,10 EUR", "value", "5.400,45 EUR"), rows.get(2));
		assertEquals("6.400,45 EUR", table.get("total"));
	}

	private static List<Map<?, ?>> rows(Map<String, Object> table) {
		List<Map<?, ?>> result = new ArrayList<>();
		for (Object row : (List<?>) table.get("rows")) {
			result.add((Map<?, ?>) row);
		}
		return result;
	}

	private static Map<String, Object> read(Map<String, List<String>> roles, byte[] pdf) throws Exception {
		Map<String, List<String>> ordered = new LinkedHashMap<>();
		if (roles.containsKey("quantity") && !roles.containsKey("date")) {
			// The role that starts a row comes first.
			ordered.put("quantity", roles.get("quantity"));
		}
		ordered.putAll(roles);
		return ParserFunctions.roleTable(DocumentText.load(pdf).pages(), ordered);
	}

	private static void assertRefused(String reason, byte[] pdf) throws Exception {
		try {
			fail("Read: " + read(HOLDINGS, pdf));
		} catch (ParseBlockException ex) {
			assertTrue(ex.getMessage(), ex.getMessage().contains(reason));
		}
		// A region works like a page.
		try {
			ParserFunctions.roleTable(List.of(PageRegion.of(DocumentText.load(pdf).page(0), null, null, null, null)), HOLDINGS);
			fail("Read");
		} catch (ParseBlockException ex) {
			assertTrue(ex.getMessage(), ex.getMessage().startsWith("Table not found"));
		}
	}
}
