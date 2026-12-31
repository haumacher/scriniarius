/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.time.LocalDate;
import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;

/**
 * Test of the parser script for <code>ING:Jahresdepotauszug</code> against the family of its layout:
 * a position split by a page break, a statement with one position and with none, labels without
 * colon and in other spelling, a page without carry-over line, a statement that states no number of
 * positions. The layouts are those of {@link ArtificialDepotStatement} with invented values.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestDepotStatementVariants extends BasicTestCase {

	private static final String TYPE = "ING:Jahresdepotauszug";

	private static final String[] CHECKS = { "amounts in EUR", "ISIN check digits",
		"number of positions = stated number", "quantity * price = value", "sum of position values = total value" };

	/** Options of the layout. */
	private record Printing(boolean colons, boolean spaced, boolean carryOver, boolean count) {

		static final Printing USUAL = new Printing(true, false, true, true);

		String label(String text) {
			return colons ? text : text.replace(":", "");
		}
	}

	private static void header(ArtificialPdf pdf, Printing printing, String page) {
		pdf.size(9f).text(330f, 168.6f, printing.label("Depotinhaber:")).words(429.3f, 168.6f, "Erika Mustermann");
		pdf.text(330f, 194.1f, printing.label("Direkt-Depot Nr.:")).text(429.3f, 194.1f, "1234567890");
		pdf.text(330f, 206.7f, printing.label("Datum:")).text(429.3f, 206.7f, "09.01.2032");
		pdf.text(330f, 219.0f, printing.label("Seite:")).text(429.3f, 219.0f, page);
	}

	private static void tableHeader(ArtificialPdf pdf, Printing printing, float y, float dx) {
		pdf.size(9f).text(66.6f + dx, y, printing.label("Depotbestand"))
			.text(180f + dx, y, printing.label("Wertpapier-Informationen"));
		pdf.text(370.8f + dx, y, printing.label("Kurs/Dev.kurs")).text(506.1f + dx, y, printing.label("Kurswert"));
		pdf.size(8f);
	}

	private static void footer(ArtificialPdf pdf) {
		pdf.size(5.5f).text(69.3f, 800.7f, "Artificial Test Bank AG   Musterallee 2   00000 Musterstadt");
		pdf.size(9f);
	}

	private static void firstPage(ArtificialPdf pdf, Printing printing, String page) {
		pdf.size(9f).text(66.6f, 186.9f, "Erika Mustermann").text(66.6f, 210.6f, "Musterweg 1");
		header(pdf, printing, page);
		pdf.text(66.6f, 283.2f, printing.spaced() ? "Jahresdepotauszug " : "Jahresdepotauszug");
		pdf.words(66.6f, 306.3f, "Wir übersenden Ihnen hiermit die zum 31.12.2031 abgeschlossene Aufstellung der Wertpapiere.");
		tableHeader(pdf, printing, 358.5f, 0f);
	}

	private static void closing(ArtificialPdf pdf, Printing printing, float y, String count, String total) {
		pdf.size(9f);
		if (printing.count()) {
			pdf.text(66.6f, y, printing.label("Anzahl Posten:") + " " + count);
		}
		pdf.text(247.8f, y, printing.label("Gesamtkurswert")).right(548.5f, y, total);
		pdf.words(66.6f, y + 23.1f, "Soweit Kursangaben fehlen, handelt es sich um Wertpapiere ohne Jahresschlusskurs.");
		footer(pdf);
	}

	/**
	 * Two positions; the second one starts on the first page (quantity, first line of the name, price
	 * and value) and goes on with the rest of its name and its ISIN on the second page, whose table
	 * is shifted.
	 */
	private static byte[] splitPosition(Printing printing) {
		ArtificialPdf pdf = new ArtificialPdf();
		firstPage(pdf, printing, "1 von 2");
		pdf.text(66.6f, 378f, "40").text(151.5f, 378f, "Stück").text(180f, 378f, "ARTIFICIAL TECH FUND");
		pdf.right(434.9f, 378f, "150,25 EUR").right(548.3f, 378f, "6.010,00 EUR");
		pdf.text(180f, 388.8f, "Inhaber-Anteile");
		pdf.text(180f, 399.6f, printing.label("ISIN (WKN):")).text(247.8f, 399.6f, "XX000TEST010 (TEST01)");
		pdf.text(66.6f, 418.8f, "106,25").text(151.5f, 418.8f, "Stück").text(180f, 418.8f, "Artificial Balanced Fund I");
		pdf.right(434.9f, 418.8f, "140,32 EUR").right(548.3f, 418.8f, "14.909,00 EUR");
		if (printing.carryOver()) {
			pdf.size(9f).text(348.9f, 440f, "Übertrag Kurswert").right(548.5f, 440f, "20.919,00 EUR");
		}
		footer(pdf);

		pdf.newPage();
		header(pdf, printing, "2 von 2");
		tableHeader(pdf, printing, 293.4f, 20f);
		pdf.text(200f, 312.9f, "Inhaber-Anteile LD");
		pdf.text(200f, 323.7f, printing.label("ISIN (WKN):")).text(267.8f, 323.7f, "XX000TEST028 (TEST02)");
		closing(pdf, printing, 354f, "2", "20.919,00 EUR");
		return pdf.toPdf();
	}

	private static byte[] positions(Printing printing, boolean one) {
		ArtificialPdf pdf = new ArtificialPdf();
		firstPage(pdf, printing, "1 von 1");
		float y = 378f;
		if (one) {
			pdf.text(66.6f, y, "0,5").text(151.5f, y, "Stück").text(180f, y, "ARTIFICIAL TECH FUND");
			pdf.right(434.9f, y, "150,24 EUR").right(548.3f, y, "75,12 EUR");
			pdf.text(180f, y + 10.8f, printing.label("ISIN (WKN):")).text(247.8f, y + 10.8f, "XX000TEST010 (TEST01)");
			y += 30f;
		}
		closing(pdf, printing, y + 10f, one ? "1" : "0", one ? "75,12 EUR" : "0,00 EUR");
		return pdf.toPdf();
	}

	private static ParseResult parse(byte[] pdf) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(TYPE, pdf));
	}

	private static void assertSplit(ParseResult result) {
		assertPassed(result, CHECKS);
		ProposedSnapshot snapshot = result.snapshots().get(0);
		assertEquals(new AccountRef.Depot("1234567890"), snapshot.account());
		assertEquals(LocalDate.of(2031, 12, 31), snapshot.snapshotDate());
		assertNumber("20919", snapshot.totalValue());
		assertEquals(2, snapshot.positions().size());
		ProposedSnapshotPosition split = snapshot.positions().get(1);
		assertEquals("XX000TEST028", split.isin());
		assertEquals("TEST02", split.wkn());
		assertEquals("Artificial Balanced Fund I Inhaber-Anteile LD", split.name());
		assertNumber("106.25", split.quantity());
		assertNumber("140.32", split.price());
		assertNumber("14909", split.value());
		assertEquals("ARTIFICIAL TECH FUND Inhaber-Anteile", snapshot.positions().get(0).name());
		assertEquals(List.of("Erika Mustermann"), result.fields().get("depotHolders"));
		assertEquals(LocalDate.of(2032, 1, 9), result.fields().get("documentDate"));
	}

	public void testPositionSplitByPageBreak() throws DocumentParseException {
		ParseResult usual = parse(splitPosition(Printing.USUAL));
		assertSplit(usual);

		// No carry-over line: the table of the first page ends with the small print of the footer.
		ParseResult withoutCarryOver = parse(splitPosition(new Printing(true, false, false, true)));
		assertSplit(withoutCarryOver);
		assertEquals(usual.snapshots(), withoutCarryOver.snapshots());
	}

	public void testOtherPrinting() throws DocumentParseException {
		ParseResult usual = parse(splitPosition(Printing.USUAL));

		// Labels without colon, no stated number of positions, no carry-over line.
		for (Printing printing : List.of(new Printing(false, false, true, true), new Printing(true, false, true, false),
			new Printing(false, false, false, false))) {
			ParseResult result = parse(splitPosition(printing));
			assertSplit(result);
			assertEquals(usual.snapshots(), result.snapshots());
		}
	}

	public void testOnePositionAndNone() throws DocumentParseException {
		ParseResult one = parse(positions(Printing.USUAL, true));
		assertPassed(one, CHECKS);
		assertEquals(1, one.snapshots().get(0).positions().size());
		assertNumber("0.5", one.snapshots().get(0).positions().get(0).quantity());
		assertNumber("75.12", one.snapshots().get(0).totalValue());

		for (Printing printing : List.of(Printing.USUAL, new Printing(false, false, true, false))) {
			ParseResult none = parse(positions(printing, false));
			assertPassed(none, CHECKS);
			assertEquals(1, none.snapshots().size());
			assertEquals(List.of(), none.snapshots().get(0).positions());
			assertNumber("0", none.snapshots().get(0).totalValue());
			assertEquals(LocalDate.of(2031, 12, 31), none.snapshots().get(0).snapshotDate());
			assertNumber("0", none.fields().get("positionCount"));
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestDepotStatementVariants.class);
	}
}
