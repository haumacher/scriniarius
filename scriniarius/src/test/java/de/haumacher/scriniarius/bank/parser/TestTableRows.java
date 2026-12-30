/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;

/**
 * Test of the table block {@link TableRows} and of {@link PageText#linesInRegion} on four layouts
 * (the fourth, the bank statement {@link ArtificialBankStatement}, for the separator of runs):
 * the table of the depot statement {@link ArtificialDepotStatement} (rows of several lines, on two
 * pages), the two tables of the holdings view {@link ArtificialHoldings} (label/value rows with
 * values of several lines; rows of one line with number and unit as separate runs), and the main
 * block of the buy settlement {@link ArtificialBuySettlement}.
 */
@SuppressWarnings("javadoc")
public class TestTableRows extends TestCase {

	private static Map<String, Number> columns(Object... namesAndEdges) {
		Map<String, Number> result = new LinkedHashMap<>();
		for (int n = 0; n < namesAndEdges.length; n += 2) {
			result.put((String) namesAndEdges[n], (Number) namesAndEdges[n + 1]);
		}
		return result;
	}

	private static PageRegion region(PageText page, String topAnchor, String bottomAnchor) {
		TextRun top = page.anchor(topAnchor);
		TextRun bottom = page.findFirst(text -> text.startsWith(bottomAnchor)).orElseThrow();
		return PageRegion.of(page, null, Double.valueOf(top.bottom() + 2), null, Double.valueOf(bottom.y() - 3));
	}

	private static Map<String, Number> statementColumns(PageText page) {
		return columns("quantity", Float.valueOf(page.anchor("Depotbestand").x() - 2), "info",
			Float.valueOf(page.anchor("Wertpapier-Informationen").x() - 2), "price",
			Float.valueOf(page.anchor("Kurs/Dev.kurs").x() - 25), "value",
			Float.valueOf(page.anchor("Kurs/Dev.kurs").right() + 5));
	}

	/**
	 * Rows of several lines: a row starts with each line that has a quantity.
	 */
	public void testMultiLineRows() throws IOException {
		DocumentText doc = DocumentText.load(ArtificialDepotStatement.TWO_PAGES.toPdf());
		assertEquals(2, doc.pages().size());

		PageText first = doc.page(0);
		List<Map<String, String>> rows =
			TableRows.rows(region(first, "Depotbestand", "Übertrag Kurswert"), statementColumns(first), "quantity");
		assertEquals(4, rows.size());
		assertEquals(Map.of("quantity", "40 Stück", "info",
			"ARTIFICIAL TECH FUND\nInhaber-Anteile\nISIN (WKN): XX000TEST010 (TEST01)", "price", "150,25 EUR", "value",
			"6.010,00 EUR"), rows.get(0));
		assertEquals(List.of("quantity", "info", "price", "value"), List.copyOf(rows.get(0).keySet()));
		assertEquals("106,25 Stück", rows.get(1).get("quantity"));
		assertEquals("0,051 EUR", rows.get(2).get("price"));
		assertEquals("3,32 EUR", rows.get(2).get("value"));
		// A row without price and value has no such cells; its name has three lines.
		assertEquals(Map.of("quantity", "12 Stück", "info",
			"Artificial Unlisted Corp.\nNamens-Aktien o.N.\n(nicht notiert)\nISIN (WKN): ZZ000TEST040 (TEST04)"),
			rows.get(3));

		// The table continues on the second page, at another height.
		PageText second = doc.page(1);
		rows = TableRows.rows(region(second, "Depotbestand", "Anzahl Posten:"), statementColumns(second), "quantity");
		assertEquals(List.of(Map.of("quantity", "34,4336 Stück", "info",
			"Artificial Health Fund\nInhaber-Anteile NC\nISIN (WKN): XX000TEST051 (TEST05)", "price", "212,03 EUR",
			"value", "7.300,96 EUR")), rows);

		// Without key column every line is a row.
		rows = TableRows.rows(region(second, "Depotbestand", "Anzahl Posten:"), statementColumns(second), null);
		assertEquals(3, rows.size());
		assertEquals(Map.of("info", "Inhaber-Anteile NC"), rows.get(1));

		// A region starting within a row: the line above the first quantity belongs to no row.
		PageRegion cut = PageRegion.of(first, null, Double.valueOf(first.anchor("40").bottom() + 2), null,
			Double.valueOf(first.anchor("Übertrag Kurswert").y() - 3));
		try {
			TableRows.rows(cut, statementColumns(first), "quantity");
			fail("Line without row.");
		} catch (ParseBlockException ex) {
			assertEquals("Table line above the first row with a cell in the column 'quantity': 'Inhaber-Anteile'",
				ex.getMessage());
		}
	}

	/**
	 * Label/value rows whose first value is printed slightly above its label and continues on
	 * further lines, and rows of one line with right-aligned numbers and their units as runs of
	 * their own.
	 */
	public void testHoldingsTables() throws IOException {
		for (ArtificialHoldings holdings : List.of(ArtificialHoldings.SINGLE, ArtificialHoldings.SHIFTED)) {
			PageText page = DocumentText.load(holdings.toPdf()).page(0);

			TextRun details = page.anchor("Details");
			TextRun isin = page.findFirst(text -> text.startsWith("ISIN ")).orElseThrow();
			PageRegion region = PageRegion.of(page, null, Double.valueOf(details.bottom() + 5), null,
				Double.valueOf(page.anchor("Umsätze").y() - 5));
			List<Map<String, String>> rows = TableRows.rows(region,
				columns("label", Float.valueOf(details.x() - 2), "value", Float.valueOf(isin.x() - 2)), "label");
			assertEquals(List.of("Wertpapier", "Bestand", "Altbestand", "Einstandskurs / Einstandswert",
				"Kurs / Kurswert", "Gewinn / Verlust"), rows.stream().map(row -> row.get("label")).toList());
			assertEquals(holdings.securityName() + "\n(https://www.example.org/Details.aspx?\nisin=" + holdings.isin()
				+ ")\nISIN " + holdings.isin() + " / WKN " + holdings.wkn(), rows.get(0).get("value"));
			assertEquals(holdings.quantity(), rows.get(1).get("value"));
			assertEquals(holdings.price() + "\nAktueller Preis Testhandel - 14:05 Uhr", rows.get(4).get("value"));
			// Two runs of a line.
			assertEquals(holdings.gain() + " " + holdings.gainPercent(), rows.get(5).get("value"));

			TextRun date = page.anchor("Datum");
			TextRun quantity = page.anchor("Stück / Nominale");
			PageRegion turnovers = region(page, "Datum", "*");
			rows = TableRows.rows(turnovers, columns("date", Float.valueOf(date.x() - 5), "type",
				Float.valueOf(page.anchor("Umsatzart").x() - 5), "quantity", Float.valueOf(quantity.x() - 21), "price",
				Float.valueOf(quantity.right() + 5), "total", Float.valueOf(page.anchor("Kurs").right() + 5)), null);
			assertEquals(holdings.turnovers().size(), rows.size());
			for (int n = 0; n < rows.size(); n++) {
				ArtificialHoldings.Turnover turnover = holdings.turnovers().get(n);
				assertEquals(Map.of("date", turnover.date(), "type", turnover.type(), "quantity",
					turnover.quantity() + " Stück", "price", turnover.price() + " EUR", "total",
					turnover.total() + " EUR"), rows.get(n));
			}

			// The columns in any order; runs left of the first column are no part of the table.
			rows = TableRows.rows(turnovers, columns("total", Float.valueOf(page.anchor("Kurs").right() + 5), "type",
				Float.valueOf(page.anchor("Umsatzart").x() - 5)), null);
			assertEquals(List.of("type", "total"), List.copyOf(rows.get(0).keySet()));
			assertTrue(rows.get(0).get("type").startsWith(holdings.turnovers().get(0).type()));
		}
	}

	/**
	 * The main block of the buy settlement as table of labels and values.
	 */
	public void testBuySettlementAsTable() throws IOException {
		ArtificialBuySettlement settlement = ArtificialBuySettlement.SINGLE_ORDER;
		PageText page = DocumentText.load(settlement.toPdf()).page(0);
		TextRun title = page.anchor("Wertpapierabrechnung");
		PageRegion region = PageRegion.of(page, null, Double.valueOf(title.y() - 5), null,
			Double.valueOf(page.anchor("Valuta").bottom() + 2));
		List<Map<String, String>> rows = TableRows.rows(region,
			columns("label", Float.valueOf(title.x() - 2), "value", Float.valueOf(page.anchor("Kauf").x() - 2)), "label");
		assertEquals(Map.of("label", "Wertpapierabrechnung", "value", "Kauf"), rows.get(0));
		assertEquals(Map.of("label", "Wertpapierbezeichnung", "value", String.join("\n", settlement.securityName())),
			rows.get(3));
		assertEquals(Map.of("label", "Kurs", "value", "EUR " + settlement.price()), rows.get(5));
		// A label of two runs.
		assertEquals("Ausführungstag / -zeit", rows.get(7).get("label"));
	}

	/**
	 * The runs of a line of a cell kept apart by a separator, on three layouts: quantity and unit of
	 * the depot statement, the two numbers of a value of the holdings view, and booking text and
	 * counterparty of the bank statement, whose purpose below is printed word by word.
	 */
	public void testRunSeparator() throws IOException {
		PageText depot = DocumentText.load(ArtificialDepotStatement.ONE_PAGE.toPdf()).page(0);
		PageRegion depotRegion = region(depot, "Depotbestand", "Anzahl Posten:");
		List<Map<String, String>> rows = TableRows.rows(depotRegion, statementColumns(depot), "quantity", "\t");
		assertEquals(3, rows.size());
		assertEquals(Map.of("quantity", "40\tStück", "info",
			"ARTIFICIAL TECH FUND\nInhaber-Anteile\nISIN (WKN):\tXX000TEST010 (TEST01)", "price", "150,25 EUR", "value",
			"6.010,00 EUR"), rows.get(0));
		// The separator may be any text; a space is the default.
		assertEquals("40 | Stück", TableRows.rows(depotRegion, statementColumns(depot), "quantity", " | ").get(0)
			.get("quantity"));
		assertEquals(TableRows.rows(depotRegion, statementColumns(depot), "quantity"),
			TableRows.rows(depotRegion, statementColumns(depot), "quantity", " "));

		ArtificialHoldings holdings = ArtificialHoldings.SINGLE;
		PageText page = DocumentText.load(holdings.toPdf()).page(0);
		TextRun details = page.anchor("Details");
		PageRegion region = PageRegion.of(page, null, Double.valueOf(details.bottom() + 5), null,
			Double.valueOf(page.anchor("Umsätze").y() - 5));
		rows = TableRows.rows(region, columns("label", Float.valueOf(details.x() - 2), "value",
			Float.valueOf(page.findFirst(text -> text.startsWith("ISIN ")).orElseThrow().x() - 2)), "label", "\t");
		assertEquals(holdings.gain() + "\t" + holdings.gainPercent(), rows.get(5).get("value"));

		PageText statement = DocumentText.load(ArtificialBankStatement.FIRST.toPdf()).page(0);
		TextRun header = statement.anchor("Valuta");
		PageRegion table = PageRegion.of(statement, null, Double.valueOf(header.bottom() + 2), null,
			Double.valueOf(statement.findFirstAfter(header.y(), "Neuer Saldo"::equals).orElseThrow().y() - 3));
		rows = TableRows.rows(table, columns("date", Float.valueOf(header.x() - 2), "text",
			Float.valueOf(statement.anchor("Vorgang").x() - 2), "amount",
			Float.valueOf(statement.anchor("Euro").x() - 50)), "date", "\t");
		assertEquals(4, rows.size());
		assertEquals(Map.of("date", "14.01.2031", "text",
			"Zins//Dividende WP\nZins/Dividende\tISIN\tXX000TEST010\tARTIF\tTECH", "amount", "12,50"), rows.get(0));
		assertEquals("Umbuchung\tErika Mustermann\nSparrate\tFebruar\taus\tdem\tHaushaltskonto\n"
			+ "zweite\tZeile\tdes\tVerwendungszwecks", rows.get(1).get("text"));
		assertEquals(Map.of("date", "31.03.2031", "text", "Abschluss", "amount", "3,21"), rows.get(3));

		for (String invalid : new String[] { null, "", "\n", " \r" }) {
			try {
				TableRows.rows(table, columns("date", Integer.valueOf(0)), null, invalid);
				fail("No separator.");
			} catch (ParseBlockException ex) {
				assertEquals("The separator of the runs of a line is a text without line break", ex.getMessage());
			}
		}
	}

	public void testLines() throws IOException {
		PageText page = DocumentText.load(ArtificialHoldings.SINGLE.toPdf()).page(0);
		TextRun label = page.anchor("Wertpapier");
		PageRegion region = PageRegion.of(page, null, Double.valueOf(label.y() - 10), null,
			Double.valueOf(label.bottom() + 10));
		// The name printed slightly above its label is on the line of the label, and behind it.
		List<List<TextRun>> lines = page.linesInRegion(region.area());
		assertEquals(1, lines.size());
		assertEquals(List.of("Wertpapier", "Artificial Europe Test ETF A"),
			lines.get(0).stream().map(TextRun::text).toList());
		assertEquals("Wertpapier Artificial Europe Test ETF A", region.text());
	}

	public void testInvalidColumns() throws IOException {
		PageText page = DocumentText.load(ArtificialHoldings.SINGLE.toPdf()).page(0);
		PageRegion region = region(page, "Datum", "*");
		try {
			TableRows.rows(region, Map.of(), null);
			fail("No columns.");
		} catch (ParseBlockException ex) {
			assertEquals("No columns given for the table", ex.getMessage());
		}
		try {
			TableRows.rows(region, columns("date", Integer.valueOf(0)), "amount");
			fail("No such key column.");
		} catch (ParseBlockException ex) {
			assertEquals("The key column 'amount' is none of the table columns [date]", ex.getMessage());
		}
	}
}
