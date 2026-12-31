/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;


import com.top_logic.basic.FileManager;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Test of the examples for authors of a parser (<code>EXAMPLES.md</code>): each
 * one reads its document and passes; and of the blocks they use.
 */
@SuppressWarnings("javadoc")
public class TestExamples extends BasicTestCase {

	private static final String IBAN = "DE43123456789012345678";

	private static List<String> examples() throws Exception {
		List<String> result = new ArrayList<>();
		try (InputStream in = FileManager.getInstance().getStream(ParserScripts.FOLDER + "EXAMPLES.md")) {
			Matcher matcher = Pattern.compile("```\\n(.*?)```", Pattern.DOTALL)
				.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			while (matcher.find()) {
				result.add(matcher.group(1));
			}
		}
		assertEquals(3, result.size());
		return result;
	}

	private static ParseResult run(int example, ArtificialPdf pdf) throws Exception {
		String script = examples().get(example);
		ParseResult result = FormMapping.kept(new DocumentParser(type -> script).parse("Beispielbank:Test", pdf.toPdf(), "x.pdf"));
		assertEquals(List.of(), result.failedChecks());
		return result;
	}

	public void testDepot() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 80, "Depotübersicht per 30.06.2031");
		pdf.text(60, 100, "Depot-Nr.").text(140, 100, "12 345678").text(300, 100, "Inhaber").words(360, 100, "Erika Mustermann");
		pdf.text(60, 130, "Bestand").text(140, 130, "Papier").right(400, 130, "Kurs").right(520, 130, "Wert");
		pdf.text(60, 150, "2,5").text(140, 150, "Artificial Fund").right(400, 150, "10,00 EUR").right(520, 150, "25,00 EUR");
		pdf.text(140, 161, "XX000TEST010").text(60, 180, "Alles").right(520, 180, "25,00 EUR");
		ParseResult result = run(0, pdf);
		assertEquals("12 345678", result.fields().get("depotId"));
		assertEquals("Erika Mustermann", result.fields().get("holder"));
		assertEquals(1, result.snapshots().get(0).positions().size());
	}

	public void testSettlement() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 80, "Abrechnung Wertpapierkauf");
		float y = 100;
		for (String[] row : new String[][] { { "Depot-Nr.", "12345678" }, { "ISIN", "XX000TEST010" }, { "Papier", "Artificial Fund" },
			{ "Handelstag", "05.03.2031" }, { "Menge", "4 Stück" }, { "Ausführungskurs", "EUR 25,00" }, { "Summe", "100,00 EUR" },
			{ "Gebühr", "1,50 EUR" }, { "Zu Ihren Lasten", "101,50 EUR" }, { "Konto", IBAN }, { "Valuta", "07.03.2031" } }) {
			pdf.text(60, y, row[0]).text(200, y, row[1]);
			y += 14;
		}
		ParseResult result = run(1, pdf);
		assertTrue(result.transactions().get(0).balanced());
		assertEquals(3, result.transactions().get(0).postings().size());
	}

	public void testAccount() throws Exception {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 80, "Auszug für die Zeit vom 01.03.2031 bis 31.03.2031");
		pdf.text(60, 100, "IBAN").words(140, 100, IBAN).text(60, 120, "Stand zu Beginn").right(520, 120, "100,00");
		pdf.text(60, 140, "Buchungstag").text(140, 140, "Art").text(240, 140, "Wer").right(520, 140, "Betrag");
		pdf.text(60, 160, "01.03.2031").text(140, 160, "Eingang").text(240, 160, "Beispiel AG").right(520, 160, "50,00");
		pdf.text(60, 175, "05.03.2031").text(140, 175, "Ausgang").text(240, 175, "Laden Beispiel").right(520, 175, "30,00-");
		pdf.text(60, 200, "Stand am Ende").right(520, 200, "120,00");
		ParseResult result = run(2, pdf);
		assertEquals(2, result.transactions().size());
		assertEquals("2031-02-28", result.snapshots().get(0).snapshotDate().toString());
	}

	public void testValueBehindALabel() throws Exception {
		PageText page = DocumentText.load(new ArtificialPdf().text(60, 100, "Depotkonto").text(150, 100, "5566778899")
			.text(330, 100, "Erstellt am").text(430, 100, "02.10.2031").text(60, 120, "Datum: 05.03.2031")
			.words(60, 140, "Konto DE43 1234 5678").text(60, 160, "Leer").toPdf()).page(0);
		assertEquals("5566778899", ParserFunctions.value(page, "Depotkonto"));
		assertEquals("02.10.2031", ParserFunctions.value(page, List.of("Datum der Erstellung", "Erstellt am")));
		assertEquals("05.03.2031", ParserFunctions.value(page, "Datum"));
		assertEquals("DE43 1234 5678", ParserFunctions.value(page, "Konto"));
		for (String wrong : new String[] { "Leer", "Fehlt" }) {
			try {
				fail(ParserFunctions.value(page, wrong));
			} catch (ParseBlockException ex) {
				assertTrue(ex.getMessage(), ex.getMessage().contains(wrong));
			}
		}
	}

	public void testNumberAndIsin() {
		for (String[] pair : new String[][] { { "12,5", "12.5" }, { "40 Stück", "40" }, { "1.234,56 EUR", "1234.56" },
			{ "EUR 25,10", "25.1" }, { "85,40-", "-85.4" }, { "- 7,87", "-7.87" }, { "−3,00 €", "-3" }, { "+1.000", "1000" },
			{ "EUR - 7,87", "-7.87" } }) {
			assertEquals(pair[0], Double.parseDouble(pair[1]), ParserFunctions.number(pair[0]), 0.0);
		}
		for (String wrong : new String[] { "", "EUR", "05.03.2031", "10 Stück zu 25,10", "A4711", "-5,00-", "1,2,3" }) {
			try {
				fail(wrong + " = " + ParserFunctions.number(wrong));
			} catch (ParseBlockException ex) {
				// Expected.
			}
		}
		assertEquals("XX000TEST010", ParserFunctions.findIsin("Artificial Fund\nISIN (WKN): XX000TEST010 (TEST01)"));
		assertNull(ParserFunctions.findIsin("XX000TEST011 AXX000TEST010"));
	}

	public static Test suite() {
		return ParserTests.suite(TestExamples.class);
	}
}
