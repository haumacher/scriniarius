/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.util.List;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;

/**
 * Test of the page blocks {@link DocumentText}, {@link PageText}, {@link Region} and
 * {@link PageRegion} on both artificial layouts of the buy settlement.
 */
@SuppressWarnings("javadoc")
public class TestPageText extends TestCase {

	private static final List<ArtificialBuySettlement> LAYOUTS =
		List.of(ArtificialBuySettlement.SAVINGS_PLAN, ArtificialBuySettlement.SINGLE_ORDER);

	static PageText page(ArtificialBuySettlement settlement) throws IOException {
		return DocumentText.load(settlement.toPdf()).page(0);
	}

	public void testLoad() throws IOException {
		for (ArtificialBuySettlement layout : LAYOUTS) {
			DocumentText doc = DocumentText.load(layout.toPdf());
			assertEquals(1, doc.pages().size());
			PageText page = doc.page(0);
			assertEquals(ArtificialPdf.WIDTH, page.width(), 0.01f);
			assertEquals(ArtificialPdf.HEIGHT, page.height(), 0.01f);
			try {
				doc.page(1);
				fail("Page does not exist.");
			} catch (ParseBlockException ex) {
				assertTrue(ex.getMessage(), ex.getMessage().contains("1 page(s)"));
			}
		}
	}

	public void testNoPdf() {
		try {
			DocumentText.load("This is no PDF.".getBytes());
			fail("Not a PDF.");
		} catch (IOException ex) {
			// Expected.
		}
	}

	/** A program may print the space before a value at the left margin and lower: the value is behind its label nevertheless. */
	public void testSpaceFarFromItsText() throws IOException {
		byte[] pdf = new ArtificialPdf().text(71, 156, " ").text(356, 151, "Depotnummer").text(441, 153, "4711").text(71, 170, "Datum")
			.text(140, 170, "21.02.2031").text(500, 170, " ").toPdf();
		PageText page = DocumentText.load(pdf).page(0);

		TextRun value = page.anchor("4711");
		assertEquals(441, value.x(), 0.1f);
		assertEquals(153, value.y(), 0.1f);
		assertEquals("4711", ParserFunctions.value(page, "Depotnummer"));
		TextRun day = page.anchor("21.02.2031");
		assertTrue("The space behind it does not count.", day.right() < 200);
	}

	private static List<String> texts(ArtificialPdf pdf) throws IOException {
		return DocumentText.load(pdf.toPdf()).page(0).runs().stream().map(TextRun::text).filter(text -> !text.isBlank()).toList();
	}

	/** A blank the next letter is printed over is not to be seen, whatever it has come from. */
	public void testHiddenBlank() throws IOException {
		for (String text : List.of("27.04.2031", "1.250,00", "Dauerauftrag", "DE02120300000000202051")) {
			for (int n = 1; n < text.length(); n++) {
				ArtificialPdf pdf = new ArtificialPdf().text(60, 60, text);
				// From another text that lies over this one, and from a file that goes back behind it.
				float left = 60 + pdf.widthOf(text.substring(0, n));
				assertEquals(List.of(text), texts(new ArtificialPdf().text(60, 60, text).text(left - 1, 60, " ")));
				assertEquals(List.of(text), texts(new ArtificialPdf().joined(60, 60, text.substring(0, n), left, text.substring(n))));
				assertEquals("A gap as between two letters.", List.of(text), texts(new ArtificialPdf().joined(60, 60, text.substring(0, n), left + 0.5f, text.substring(n))));
			}
		}
		// One over another is one, and two beside each other are two.
		for (float beside : new float[] { -1.5f, -1, 0.5f, 1, 1.5f }) {
			assertEquals(List.of("Alter Text"), texts(new ArtificialPdf().text(60, 60, "Alter Text").text(60 + beside + new ArtificialPdf().widthOf("Alter"), 60, " ")));
		}
		assertEquals(List.of("Alter  Text"), texts(new ArtificialPdf().text(60, 60, "Alter  Text")));
		// One that is to be seen stays, also a narrow one.
		assertEquals(List.of("1 250,00 EUR"), texts(new ArtificialPdf().text(60, 60, "1 250,00 EUR")));
		ArtificialPdf pdf = new ArtificialPdf();
		assertEquals(List.of("1 250,00"), texts(new ArtificialPdf().joined(60, 60, "1", 60 + pdf.widthOf("1") + 1.5f, "250,00")));
		// The letters are still where they are printed.
		TextRun run = DocumentText.load(new ArtificialPdf().text(60, 60, "27.04.2031").text(63, 60, " ").toPdf()).page(0).runs().get(0);
		assertEquals(10, run.letters().size());
		assertEquals(60 + pdf.widthOf("1"), run.letters().get(1).left(), 0.1f);
		assertEquals(2, run.letters().get(1).end());
	}

	/** Spaced letters have gaps of their own, and the blanks between them are wider. */
	public void testSpacedLetters() throws IOException {
		assertEquals("Ein Text 1 250,00", PrintedLines.of(DocumentText.load(new ArtificialPdf().spaced(1).text(60, 60, "Ein Text 1 250,00").toPdf())).lines().get(0).text());
		assertEquals(List.of("27.04.2031"), texts(new ArtificialPdf().spaced(1).joined(60, 60, "2", 60 + new ArtificialPdf().widthOf("2") + 1, "7.04.2031")));
	}

	/** In a font with a blank of almost no width, PDFBox takes each gap for one. */
	public void testFontWithNarrowBlank() throws IOException {
		assertEquals(List.of("27.04.2031"), texts(new ArtificialPdf().narrowBlank().joined(60, 60, "2", 60 + new ArtificialPdf().widthOf("2") + 0.3f, "7.04.2031")));
		assertEquals(List.of("27.04.2031"), texts(new ArtificialPdf().narrowBlank().text(60, 60, "2").text(60 + new ArtificialPdf().widthOf("2") + 0.3f, 60, "7.04.2031")));
	}

	/** The mark of a footnote is no digit of the number it stands at. */
	public void testFootnoteMark() throws IOException {
		for (String number : List.of("-412,00", "1.412,00 S", "412,00-", "12,50 EUR", "27.04.2031", "27.04.")) {
			for (String mark : List.of("1", "12", "1)", "*", "a", "1,2")) {
				for (float up : new float[] { 2, 3.5f, 6 }) {
					float right = 60 + new ArtificialPdf().widthOf(number);
					assertEquals(List.of(number), texts(new ArtificialPdf().text(60, 60, number).size(5).text(right + 0.2f, 60 - up, mark)));
				}
			}
		}
		float right = 60 + new ArtificialPdf().widthOf("412,00");
		assertEquals("The sign stands behind it.", "412,00 S", PrintedLines.of(DocumentText.load(new ArtificialPdf().text(60, 60, "412,00").size(5).text(right, 56.5f, "1").size(9).text(right + 5, 60, "S").toPdf()))
			.lines().get(0).text());
		assertEquals("Before the number.", List.of("412,00"), texts(new ArtificialPdf().text(60, 60, "412,00").size(5).text(57, 56.5f, "1")));
		// What may be the decimals of the number is not thrown away, and is no part of its digits either.
		for (String number : List.of("412", "1.412", "1,412")) {
			right = 60 + new ArtificialPdf().widthOf(number);
			assertEquals(List.of(number, "50"), texts(new ArtificialPdf().text(60, 60, number).size(5).text(right, 56.5f, "50")));
		}
		// On the same base line, or in the same size, it is no mark.
		right = 60 + new ArtificialPdf().widthOf("412,00");
		assertEquals(List.of("412,001"), texts(new ArtificialPdf().text(60, 60, "412,00").size(5).text(right, 60, "1")));
		assertEquals(List.of("412,00", "7"), texts(new ArtificialPdf().text(60, 60, "412,00").text(right + 30, 60, "7")));
	}

	/**
	 * A text written with real spaces is one run, running text is a run per word, and a run has the
	 * position it was placed at.
	 */
	public void testRuns() throws IOException {
		for (ArtificialBuySettlement layout : LAYOUTS) {
			PageText page = page(layout);

			TextRun title = page.anchor("Wertpapierabrechnung");
			assertEquals(66.6f, title.x(), 0.1f);
			assertEquals(296.1f, title.y(), 0.1f);
			assertTrue(title.w() > 50);
			assertTrue(title.h() > 3);
			assertEquals(title.x() + title.w(), title.right(), 0.001f);
			assertEquals(title.y() + title.h(), title.bottom(), 0.001f);

			// One run with spaces.
			assertEquals(236.7f, page.anchor(layout.orderType()).x(), 0.1f);
			assertEquals(236.7f, page.anchor(layout.iban()).x(), 0.1f);
			// One run per word.
			assertEquals(66.6f, page.anchor("Bei").x(), 0.1f);
			assertTrue(page.anchor("Fragen").x() > page.anchor("Bei").right());
			// The right-aligned number is a run of its own.
			assertEquals(401f, page.anchor(layout.grossValue()).right(), 0.5f);
		}
	}

	public void testAnchorSearch() throws IOException {
		for (ArtificialBuySettlement layout : LAYOUTS) {
			PageText page = page(layout);

			TextRun title = page.anchor("Wertpapierabrechnung");
			assertSame(title, page.findFirst(text -> text.startsWith("Wertpapierabr")).get());
			assertTrue(page.findFirst("Verkauf"::equals).isEmpty());

			// "EUR" occurs several times: the first one is the price, the first one below the
			// gross value label is the gross value itself (the same line does not count as below).
			TextRun priceLabel = page.anchor("Kurs");
			TextRun grossLabel = page.anchor("Kurswert");
			TextRun firstCurrency = page.anchor("EUR");
			assertEquals(priceLabel.y(), firstCurrency.y(), 0.01f);
			TextRun afterPrice = page.anchorAfter(priceLabel.y(), "EUR"::equals, "EUR");
			assertEquals(grossLabel.y(), afterPrice.y(), 0.01f);
			assertTrue(page.findFirstAfter(page.anchor("Antworten.").y(), "EUR"::equals).isEmpty());

			try {
				page.anchor("Verkauf");
				fail("No such anchor.");
			} catch (ParseBlockException ex) {
				assertEquals("Anchor not found: 'Verkauf'", ex.getMessage());
			}
			try {
				page.anchorAfter(grossLabel.y(), "Nominale"::equals, "'Nominale'");
				fail("No such anchor below.");
			} catch (ParseBlockException ex) {
				assertTrue(ex.getMessage(), ex.getMessage().contains("'Nominale'"));
			}
		}
	}

	/**
	 * The header on the right and the address block on the left share the vertical range: a region
	 * starting left of the header label does not contain the address.
	 */
	public void testRegionText() throws IOException {
		for (ArtificialBuySettlement layout : LAYOUTS) {
			PageText page = page(layout);
			TextRun holder = page.anchor("Depotinhaber:");
			TextRun title = page.anchor("Wertpapierabrechnung");

			String header = page.textInRegion(Region.builder()
				.leftOf(holder, 5f).right(page.width()).topOf(holder, 5f).bottom(title.y() - 10f).build());
			assertEquals("Depotinhaber: Erika Mustermann\n"
				+ "Max Mustermann\n"
				+ "Direkt-Depot Nr.: 1234567890\n"
				+ "Datum: " + layout.documentDate() + "\n"
				+ "Seite: 1 von 1", header);

			String fullWidth = page.textInRegion(Region.builder()
				.left(0).right(page.width()).topOf(holder, 5f).bottom(title.y() - 10f).build());
			assertTrue(fullWidth, fullWidth.contains("Musterweg 1"));

			// The line of an anchor: label, unit and number joined by spaces.
			TextRun quantity = page.anchor("Nominale");
			assertEquals("Nominale Stück " + layout.quantity(), page.textInRegion(Region.builder()
				.left(0).right(page.width()).topOf(quantity, 2f).bottomOf(quantity, 2f).build()));

			// Running text is put together again.
			TextRun footer = page.anchor("Bei");
			assertEquals("Bei Fragen besuchen Sie uns einfach unter www.example.org - dort gibt es\nAntworten.",
				page.textInRegion(Region.builder()
					.left(0).right(page.width()).topOf(footer, 2f).bottomOf(page.anchor("Antworten."), 2f).build()));
		}
	}

	public void testRegionBuilder() throws IOException {
		for (ArtificialBuySettlement layout : LAYOUTS) {
			TextRun anchor = page(layout).anchor("Valuta");
			java.awt.geom.Rectangle2D area =
				Region.builder().leftOf(anchor, 1f).rightOf(anchor, 2f).topOf(anchor, 3f).bottomOf(anchor, 4f).build();
			assertEquals(anchor.x() - 1, area.getMinX(), 0.001);
			assertEquals(anchor.right() + 2, area.getMaxX(), 0.001);
			assertEquals(anchor.y() - 3, area.getMinY(), 0.001);
			assertEquals(anchor.bottom() + 4, area.getMaxY(), 0.001);
		}
		try {
			Region.builder().left(0).top(0).right(10).build();
			fail("Lower edge is missing.");
		} catch (IllegalStateException ex) {
			assertTrue(ex.getMessage(), ex.getMessage().contains("bottom=null"));
		}
	}

	/**
	 * A column of the main block: left of the value column only the labels, from the value column
	 * on only the values.
	 */
	public void testColumn() throws IOException {
		for (ArtificialBuySettlement layout : LAYOUTS) {
			PageText page = page(layout);
			TextRun title = page.anchor("Wertpapierabrechnung");
			TextRun valuta = page.anchor("Valuta");
			TextRun firstValue = page.anchor(layout.orderType());

			PageRegion main = PageRegion.of(page, null, Double.valueOf(title.y() - 5), null,
				Double.valueOf(valuta.bottom() + 2));
			assertEquals(0, main.area().getMinX(), 0.001);
			assertEquals(page.width(), main.area().getMaxX(), 0.001);

			PageRegion labels = main.column(null, Double.valueOf(firstValue.x() - 2));
			List<String> labelLines = List.of(labels.text().split("\n"));
			assertEquals("Wertpapierabrechnung", labelLines.get(0));
			assertEquals("Valuta", labelLines.get(labelLines.size() - 1));
			assertTrue(labelLines.contains(layout.savingsPlan() ? "Ausführungstag" : "Ausführungstag / -zeit"));
			assertEquals(main.area().getMinY(), labels.area().getMinY(), 0.001);
			assertEquals(main.area().getMaxY(), labels.area().getMaxY(), 0.001);

			PageRegion values = main.column(Double.valueOf(firstValue.x() - 2), null);
			List<String> valueLines = List.of(values.text().split("\n"));
			assertEquals(layout.orderType(), valueLines.get(0));
			assertEquals(layout.valueDate(), valueLines.get(valueLines.size() - 1));
			assertTrue(valueLines.contains("EUR " + layout.grossValue()));
			// One line more than labels: the second line of the name of the security.
			assertEquals(labelLines.size() + 1, valueLines.size());
		}
	}

	public void testEmptyRegion() throws IOException {
		PageText page = page(ArtificialBuySettlement.SAVINGS_PLAN);
		try {
			PageRegion.of(page, null, Double.valueOf(500), null, Double.valueOf(400));
			fail("Lower edge above upper edge.");
		} catch (ParseBlockException ex) {
			assertTrue(ex.getMessage(), ex.getMessage().startsWith("Empty region"));
		}
	}
}
