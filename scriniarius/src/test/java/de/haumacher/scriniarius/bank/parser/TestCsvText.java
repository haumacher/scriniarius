/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

/**
 * Test of the blocks for text files: {@link DocumentText} for a file that is no PDF and
 * {@link CsvText}, on two layouts: the export {@link ArtificialAccountCsv} (semicolons, every cell
 * quoted and padded, ISO-8859-15, CR LF, key/value lines before the table) and a comma-separated
 * UTF-8 file with a byte order mark, quotes only where needed and a repeated column name.
 */
@SuppressWarnings("javadoc")
public class TestCsvText extends TestCase {

	private static final List<String> COLUMNS = List.of("Buchung", "Valuta", "Auftraggeber/Empfänger",
		"Buchungstext", "Verwendungszweck", "Betrag", "Währung");

	/** The second layout. */
	private static final String COMMA_FILE = "﻿Statement,Test Account\n"
		+ "IBAN: DE51900000170532013000\n"
		+ "\n"
		+ "Date,Text,Amount,Currency,Balance,Currency\n"
		+ "2031-02-01,\"Müller, Erika\",-12.50,EUR,87.50,EUR\n"
		+ "2031-02-02,\"a \"\"quoted\"\" word\nand a second line\",,EUR,87.50,EUR\n"
		+ "\n"
		+ "2031-02-03,last line without line end,1,EUR,88.50,EUR";

	private static void assertFails(String expectedMessage, Runnable block) {
		try {
			block.run();
			fail("Expected failure: " + expectedMessage);
		} catch (ParseBlockException ex) {
			assertEquals(expectedMessage, ex.getMessage());
		}
	}

	private static CsvText export() {
		DocumentText doc = DocumentText.ofText(ArtificialAccountCsv.EXPORT.toBytes());
		return CsvText.parse(doc.text("ISO-8859-15"), ';', '"');
	}

	private static CsvText commaFile() {
		DocumentText doc = DocumentText.ofText(COMMA_FILE.getBytes(StandardCharsets.UTF_8));
		return CsvText.parse(doc.text("UTF-8"), ',', '"');
	}

	public void testTextDocument() throws IOException {
		byte[] bytes = ArtificialAccountCsv.EXPORT.toBytes();
		DocumentText doc = DocumentText.read(bytes, "Umsatzanzeige.csv");
		assertFalse(doc.isPdf());
		assertEquals(List.of(), doc.pages());
		assertEquals(ArtificialAccountCsv.EXPORT.text(), doc.text("ISO-8859-15"));
		// The other charset of the family reads the same umlauts.
		assertEquals(ArtificialAccountCsv.EXPORT.text(), doc.text("ISO-8859-1"));
		// The byte order mark is no part of the text.
		assertTrue(DocumentText.ofText(COMMA_FILE.getBytes(StandardCharsets.UTF_8)).text("UTF-8")
			.startsWith("Statement,"));

		assertFails("The document is a text file, no PDF: it has no pages", () -> doc.page(0));
		// An umlaut of ISO-8859-15 is no valid UTF-8.
		assertFails("The document is no text in the charset UTF-8", () -> doc.text("UTF-8"));
		assertFails("Unknown charset: 'no-such-charset'", () -> doc.text("no-such-charset"));

		// The document does not share the array it was created from.
		bytes[0] = 'X';
		assertEquals(ArtificialAccountCsv.EXPORT.text(), doc.text("ISO-8859-15"));
	}

	public void testFormatDetection() throws IOException {
		byte[] pdf = ArtificialHoldings.SINGLE.toPdf();
		byte[] csv = ArtificialAccountCsv.EXPORT.toBytes();
		assertTrue(DocumentText.looksLikePdf(pdf, null));
		assertTrue(DocumentText.looksLikePdf(pdf, "export.csv"));
		assertFalse(DocumentText.looksLikePdf(csv, null));
		assertFalse(DocumentText.looksLikePdf(csv, "export.csv"));
		assertFalse(DocumentText.looksLikePdf(new byte[0], null));
		// The name decides for a content that does not tell.
		assertTrue(DocumentText.looksLikePdf(csv, "Export.PDF"));

		DocumentText doc = DocumentText.read(pdf, "bestand.pdf");
		assertTrue(doc.isPdf());
		assertEquals(1, doc.pages().size());
		assertFails("The document is a PDF, no text file", () -> doc.text("UTF-8"));
		try {
			DocumentText.read(csv, "export.pdf");
			fail("No PDF.");
		} catch (IOException ex) {
			// Expected.
		}
	}

	public void testRecords() {
		List<List<String>> records = export().records();
		assertEquals(13, records.size());
		// The cells as written, with their padding.
		assertEquals(List.of("Umsatzanzeige vom ", "18.12.2031 00:20"), records.get(0));
		assertEquals(List.of(), records.get(2));
		assertEquals(List.of("Zeitraum: 23.03.2031 - 18.12.2031"), records.get(4));
		assertEquals(COLUMNS, records.get(7));
		assertEquals(7, records.get(8).size());
		assertEquals("ARTIFICIAL TEST BANK       ", records.get(8).get(2));
		// The separator and the quote inside quoted cells.
		assertEquals("Lohn August; Prämie für Überstunden", records.get(10).get(4));
		assertEquals("Miete \"Musterweg 1\" Größe 80 m²", records.get(11).get(4).strip());
		assertEquals("", records.get(12).get(4).strip());

		records = commaFile().records();
		assertEquals(8, records.size());
		assertEquals(List.of("Statement", "Test Account"), records.get(0));
		assertEquals(List.of("2031-02-01", "Müller, Erika", "-12.50", "EUR", "87.50", "EUR"), records.get(4));
		// A line break inside a quoted cell, an empty cell.
		assertEquals(List.of("2031-02-02", "a \"quoted\" word\nand a second line", "", "EUR", "87.50", "EUR"),
			records.get(5));
		assertEquals(List.of(), records.get(6));
		assertEquals("88.50", records.get(7).get(4));

		// Empty cells at the ends of a line, a single empty quoted cell, old line ends.
		assertEquals(List.of(List.of("", "a", ""), List.of(""), List.of(), List.of("b")),
			CsvText.parse(";a;\r\"\"\r\rb\r", ';', '"').records());
		assertEquals(List.of(), CsvText.parse("", ';', '"').records());
		// Another quote character.
		assertEquals(List.of(List.of("a;b", "c\"")), CsvText.parse("'a;b';c\"", ';', '\'').records());

		assertFails("Quoted cell starting in line 2 is not closed", () -> CsvText.parse("a;b\n\"c;d\ne", ';', '"'));
	}

	public void testFields() {
		Map<String, List<String>> fields = export().fields(COLUMNS);
		assertEquals(List.of("Umsatzanzeige vom", "Kunde", "Konto", "Zeitraum", "Kontosaldo"),
			List.copyOf(fields.keySet()));
		assertEquals(List.of("18.12.2031 00:20"), fields.get("Umsatzanzeige vom"));
		assertEquals(List.of("Girokonto: 1234567890"), fields.get("Konto"));
		// A line of one cell with key and value.
		assertEquals(List.of("23.03.2031 - 18.12.2031"), fields.get("Zeitraum"));
		assertEquals(List.of("-849,62", "EUR"), fields.get("Kontosaldo"));

		fields = commaFile().fields(List.of("Date", "Amount"));
		assertEquals(Map.of("Statement", List.of("Test Account"), "IBAN", List.of("DE51900000170532013000")), fields);

		// Without table, all lines are read; the first line of a key wins.
		fields = commaFile().fields(null);
		assertEquals(6, fields.size());
		assertEquals(List.of("Text", "Amount", "Currency", "Balance", "Currency"), fields.get("Date"));
		assertEquals(List.of("Müller, Erika", "-12.50", "EUR", "87.50", "EUR"), fields.get("2031-02-01"));

		assertFails("Table header not found: no line has the columns [Date, Betrag]",
			() -> commaFile().fields(List.of("Date", "Betrag")));
	}

	public void testTable() {
		List<Map<String, String>> rows = export().table(COLUMNS);
		assertEquals(5, rows.size());
		assertEquals(COLUMNS, List.copyOf(rows.get(0).keySet()));
		// The cells without their padding.
		assertEquals(Map.of("Buchung", "12.09.2031", "Valuta", "11.09.2031", "Auftraggeber/Empfänger",
			"ARTIFICIAL TEST BANK", "Buchungstext", "Gutschrift", "Verwendungszweck", "TAGESSUMME TESTBONUS", "Betrag",
			"0,5", "Währung", "EUR"), rows.get(0));
		assertEquals("1.234,56", rows.get(2).get("Betrag"));
		assertEquals("", rows.get(4).get("Verwendungszweck"));
		// Some columns are enough to find the table.
		assertEquals(rows, export().table(List.of("Betrag", "Buchung")));

		rows = commaFile().table(List.of("Date", "Amount"));
		assertEquals(3, rows.size());
		// The second column of a name.
		assertEquals(List.of("Date", "Text", "Amount", "Currency", "Balance", "Currency#2"),
			List.copyOf(rows.get(0).keySet()));
		assertEquals("Müller, Erika", rows.get(0).get("Text"));
		assertEquals("", rows.get(1).get("Amount"));
		// The empty line is no row.
		assertEquals("2031-02-03", rows.get(2).get("Date"));

		assertFails("Table header not found: no line has the columns [Buchung, Saldo]",
			() -> export().table(List.of("Buchung", "Saldo")));
		assertFails("No columns given to find the header row of the table", () -> export().table(List.of()));
		assertFails("Table row 2 has 2 cell(s), the header row has 3: [a, b, c]",
			() -> CsvText.parse("a;b;c\n1;2;3\n4;5\n", ';', '"').table(List.of("a")));
	}
	/** A line of empty cells, as a spreadsheet fills it up, is an empty line of the table. */
	public void testFilledEmptyLines() {
		CsvText csv = CsvText.parse("Key\tValue\t\n\t\t\nDate\tText\tAmount\n\t\t\n01.02.2031\tTest\t1\n \t\t \n", '\t',
			'"');
		assertEquals(List.of(Map.of("Date", "01.02.2031", "Text", "Test", "Amount", "1")),
			csv.table(List.of("Date", "Amount")));
		assertEquals(Map.of("Key", List.of("Value", "")), csv.fields(List.of("Date")));
		assertTrue(csv.hasTable(List.of("Amount", "Date")));
		assertFalse(csv.hasTable(List.of("Date", "Betrag")));
		assertTrue(export().hasTable(COLUMNS));
		assertFalse(export().hasTable(List.of("Date")));
		assertTrue(commaFile().hasTable(List.of("Balance", "Currency")));
	}

	/**
	 * Choosing the reading and the layout of a file by its header row, on the two layouts of this
	 * test and the two of the export of a current account.
	 */
	public void testLayout() {
		List<Map<String, String>> readings = List.of(Map.of("charset", "ISO-8859-15", "separator", ";"),
			Map.of("charset", "UTF-8", "separator", ","), Map.of("charset", "UTF-8", "separator", "\t"));
		Map<String, List<String>> layouts = new LinkedHashMap<>();
		layouts.put("export", COLUMNS);
		layouts.put("iban", ArtificialIbanAccountCsv.COLUMNS);
		layouts.put("comma", List.of("Date", "Text", "Balance"));

		Map<String, Object> found = ParserFunctions.csvLayout(
			DocumentText.ofText(ArtificialAccountCsv.EXPORT.toBytes()), readings, layouts, null);
		assertEquals("export", found.get("layout"));
		assertEquals("ISO-8859-15", found.get("charset"));
		assertEquals(";", found.get("separator"));
		assertEquals(export().records(), ((CsvText) found.get("csv")).records());

		found = ParserFunctions.csvLayout(DocumentText.ofText(ArtificialIbanAccountCsv.EXPORT.toBytes()), readings,
			layouts, null);
		assertEquals("iban", found.get("layout"));
		assertEquals(";", found.get("separator"));
		assertEquals(5, ((CsvText) found.get("csv")).table(ArtificialIbanAccountCsv.COLUMNS).size());

		// The same file written with tabs in UTF-8: no text in the first charset tried.
		found = ParserFunctions.csvLayout(DocumentText.ofText(ArtificialIbanAccountCsv.EXPORT.toTabBytes()),
			List.of(Map.of("charset", "US-ASCII", "separator", ";"), readings.get(0), readings.get(2)), layouts, null);
		assertEquals("iban", found.get("layout"));
		assertEquals("UTF-8", found.get("charset"));
		assertEquals("\t", found.get("separator"));

		// The file with commas is text in ISO-8859-15, too, but has no header row there.
		found = ParserFunctions.csvLayout(DocumentText.ofText(COMMA_FILE.getBytes(StandardCharsets.UTF_8)), readings,
			layouts, null);
		assertEquals("comma", found.get("layout"));
		assertEquals(",", found.get("separator"));
		assertEquals(commaFile().records(), ((CsvText) found.get("csv")).records());

		// Another quote.
		found = ParserFunctions.csvLayout(DocumentText.ofText("Date,'Text, long',Balance\n".getBytes(StandardCharsets.UTF_8)),
			readings, Map.of("quoted", List.of("Text, long")), "'");
		assertEquals("quoted", found.get("layout"));

		DocumentText other = DocumentText.ofText("Datum;Text\n01.02.2031;Größe\n".getBytes(StandardCharsets.ISO_8859_1));
		assertFails("Table header not found: no line has the columns of one of the layouts 'a' [Date], 'b' [Text, Betrag]; "
			+ "read as ISO-8859-15 separated by ';', UTF-8 separated by ',' (no text in this charset), "
			+ "UTF-8 separated by tab (no text in this charset)",
			() -> ParserFunctions.csvLayout(other, readings, layouts("a", List.of("Date"), "b", List.of("Text", "Betrag")),
				null));
		assertFails("No readings or no layouts given to read the file",
			() -> ParserFunctions.csvLayout(other, List.of(), layouts, null));
		assertFails("A reading is a dictionary with the texts 'charset' and 'separator', found {charset=UTF-8}",
			() -> ParserFunctions.csvLayout(other, List.of(Map.of("charset", "UTF-8")), layouts, null));
		assertFails("The columns of a layout are a list of names, found Date",
			() -> ParserFunctions.csvLayout(other, readings, Map.of("a", "Date"), null));
		assertFails("Unknown charset: 'no-charset'", () -> ParserFunctions.csvLayout(other,
			List.of(Map.of("charset", "no-charset", "separator", ";")), layouts, null));
	}

	private static Map<String, List<String>> layouts(String first, List<String> firstColumns, String second,
			List<String> secondColumns) {
		Map<String, List<String>> result = new LinkedHashMap<>();
		result.put(first, firstColumns);
		result.put(second, secondColumns);
		return result;
	}

	/** Neighbours of a list, on the rows of both layouts and on plain values. */
	public void testPairs() {
		assertEquals(List.of(), ParserFunctions.pairs(null));
		assertEquals(List.of(), ParserFunctions.pairs(List.of()));
		assertEquals(List.of(), ParserFunctions.pairs(List.of("a")));
		assertEquals(List.of(List.of("a", "b"), List.of("b", "c")), ParserFunctions.pairs(List.of("a", "b", "c")));

		List<Map<String, String>> rows = export().table(COLUMNS);
		List<List<Object>> pairs = ParserFunctions.pairs(rows);
		assertEquals(4, pairs.size());
		assertSame(rows.get(0), pairs.get(0).get(0));
		assertSame(rows.get(4), pairs.get(3).get(1));

		List<Map<String, String>> commaRows = commaFile().table(List.of("Date"));
		assertEquals(List.of(List.of(commaRows.get(0), commaRows.get(1)), List.of(commaRows.get(1), commaRows.get(2))),
			ParserFunctions.pairs(commaRows));
	}
}
