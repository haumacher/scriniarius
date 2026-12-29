/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

/**
 * Test of {@link FieldExtractor} on both artificial layouts of the buy settlement.
 */
@SuppressWarnings("javadoc")
public class TestFieldExtractor extends TestCase {

	private static final List<String> LABELS = List.of("Wertpapierabrechnung", "Ordernummer", "ISIN (WKN)",
		"Wertpapierbezeichnung", "Nominale", "Kurs", "Handelsplatz", "Ausführungstag", "Ausführungstag / -zeit",
		"Kurswert", "Rabatt", "Provision", "Zwischensumme", "Endbetrag zu Ihren Lasten", "Abrechnungs-IBAN",
		"Valuta");

	private static Map<String, String> mainFields(ArtificialBuySettlement layout) throws IOException {
		PageText page = TestPageText.page(layout);
		PageRegion main = PageRegion.of(page, null, Double.valueOf(page.anchor("Wertpapierabrechnung").y() - 5),
			null, Double.valueOf(page.anchor("Valuta").bottom() + 2));
		return FieldExtractor.fields(main.text(), LABELS, List.of("Wertpapierbezeichnung"));
	}

	public void testSavingsPlan() throws IOException {
		ArtificialBuySettlement layout = ArtificialBuySettlement.SAVINGS_PLAN;
		Map<String, String> fields = mainFields(layout);

		assertEquals("Kauf aus Sparplan", fields.get("Wertpapierabrechnung"));
		assertEquals("XX0000TEST16 (TEST01)", fields.get("ISIN (WKN)"));
		assertEquals("Artificial Global Fund\nReg.Shares A (Test) o.N.", fields.get("Wertpapierbezeichnung"));
		assertEquals("Stück 2,50000", fields.get("Nominale"));
		// The longest label wins: "Kurswert" is not the field "Kurs" with the value "wert ...".
		assertEquals("EUR 40,12400", fields.get("Kurs"));
		assertEquals("EUR 100,31", fields.get("Kurswert"));
		assertEquals("04.03.2031", fields.get("Ausführungstag"));
		assertFalse(fields.containsKey("Ausführungstag / -zeit"));
		assertEquals("EUR - 5,31", fields.get("Rabatt"));
		assertEquals("EUR 95,00", fields.get("Zwischensumme"));
		assertFalse(fields.containsKey("Provision"));
		assertEquals("EUR 95,00", fields.get("Endbetrag zu Ihren Lasten"));
		assertEquals("06.03.2031", fields.get("Valuta"));
		assertEquals("Wertpapierabrechnung", fields.keySet().iterator().next());
	}

	public void testSingleOrder() throws IOException {
		ArtificialBuySettlement layout = ArtificialBuySettlement.SINGLE_ORDER;
		Map<String, String> fields = mainFields(layout);

		assertEquals("Kauf", fields.get("Wertpapierabrechnung"));
		assertEquals("Artificial Industries Corp.\nReg.Shares (Test)/1 YY-,000001",
			fields.get("Wertpapierbezeichnung"));
		assertEquals("Stück 12,00", fields.get("Nominale"));
		// The longer label of the variant with time, not "Ausführungstag" with the value "/ -zeit ...".
		assertEquals("11.11.2032 um 09:15:42 Uhr", fields.get("Ausführungstag / -zeit"));
		assertFalse(fields.containsKey("Ausführungstag"));
		assertEquals("EUR 1.242,00", fields.get("Kurswert"));
		assertEquals("EUR 6,90", fields.get("Provision"));
		assertFalse(fields.containsKey("Rabatt"));
		assertFalse(fields.containsKey("Zwischensumme"));
		assertEquals("DE43 1234 5678 9012 3456 78", fields.get("Abrechnungs-IBAN"));
	}

	/**
	 * A line without label continues a multi-line field only; after another field it is ignored.
	 */
	public void testContinuationLines() {
		String text = "Name: first\nsecond\n\n  third  \nCity: Musterstadt\nnot a field\nEmpty:";
		Map<String, String> fields = FieldExtractor.fields(text, List.of("Name:", "City:", "Empty:", "Missing:"),
			List.of("Name:"));
		assertEquals(Map.of("Name:", "first\nsecond\nthird", "City:", "Musterstadt", "Empty:", ""), fields);

		assertEquals("first", FieldExtractor.fields(text, List.of("Name:"), List.of()).get("Name:"));
	}

	public void testLines() {
		assertEquals(List.of("a", "b c", "d"), FieldExtractor.lines(" a \r\n\nb c\n   \nd"));
		assertEquals(List.of(), FieldExtractor.lines(""));
		assertEquals(List.of(), FieldExtractor.lines(null));
	}
}
