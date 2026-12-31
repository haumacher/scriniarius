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
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;

/**
 * Test of the parser script for <code>ING:Bestandsdetails</code> against variants of its view: the
 * layout of {@link ArtificialHoldings} with labels printed with a colon, without the optional rows
 * of the details, without the table of the turnovers and without the footnote below it. All values
 * are invented.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestHoldingsVariants extends BasicTestCase {

	private static final String TYPE = "ING:Bestandsdetails";

	private static final String[] CHECKS = { "amounts in EUR", "ISIN check digit", "quantity * price = value",
		"quantity * cost price = cost value", "value - cost value = gain", "position value within depot total" };

	private static byte[] view(String colon, boolean optionalRows, int turnovers, boolean footnote) {
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.size(18f).text(94.8f, 55.5f, "Bestandsdetails");
		pdf.size(7f).text(94.7f, 108.6f, "Erika Mustermann").text(94.7f, 119.2f, "Stand: 14.05.2031 um 14:07:32 Uhr");
		pdf.size(9f).text(136.7f, 157.4f, "Direkt-Depot");
		pdf.size(8f).text(474.9f, 157.1f, "Gesamtwert" + colon);
		pdf.size(9f).text(136.7f, 172.7f, "1234567890").right(524f, 174.6f, "12.345,67 EUR");
		pdf.size(13f).text(94.7f, 240.6f, "Details");
		pdf.size(9f).text(94.7f, 272.7f, "Wertpapier" + colon);
		pdf.size(10.5f).text(266.4f, 270.3f, "Artificial Europe Test ETF A");
		pdf.size(9f).text(266.4f, 342.5f, "ISIN XX000TEST010 / WKN TEST01");
		pdf.text(94.7f, 372.0f, "Bestand" + colon).text(266.4f, 372.0f, "25 Stück");
		if (optionalRows) {
			pdf.text(94.7f, 398.6f, "Altbestand" + colon).text(266.4f, 398.6f, "0 Stück");
			pdf.text(94.7f, 428.9f, "Einstandskurs / Einstandswert" + colon).text(266.4f, 428.9f, "80,196 EUR / 2.004,90 EUR");
		}
		pdf.text(94.7f, 455.4f, "Kurs / Kurswert" + colon).text(266.4f, 455.4f, "101,50 EUR / 2.537,50 EUR");
		if (optionalRows) {
			pdf.text(94.7f, 495.9f, "Gewinn / Verlust" + colon).text(266.4f, 495.9f, "532,60 EUR");
		}
		if (turnovers >= 0) {
			pdf.size(13f).text(94.7f, 534.5f, "Umsätze");
			float y = 567.0f;
			pdf.size(7f).text(102.7f, y, "Datum").text(179.8f, y, "Umsatzart");
			pdf.text(283.3f, y, "Stück / Nominale").text(414.3f, y, "Kurs").text(473.3f, y, "Gegenwert*");
			for (int n = 0; n < turnovers; n++) {
				y += 31.3f;
				pdf.text(102.2f, y, "0" + (n + 1) + ".02.2031").text(179.4f, y, "Kauf");
				pdf.right(323.3f, y, "12,5").text(325.3f, y, "Stück");
				pdf.right(414.4f, y, "80,00").text(416.4f, y, "EUR");
				pdf.right(500.2f, y, "1.002,45").text(502.2f, y, "EUR");
			}
			if (footnote) {
				pdf.size(8f).text(328.7f, y + 36.7f, "*inkl. Orderprovision, Courtage, Stückzinsen u.ä.");
			}
		}
		pdf.size(7f).text(201.2f, 780f, "© Artificial Test Bank AG. Musterstadt. Bei Tests ausgedacht.");
		return pdf.toPdf();
	}

	private static ParseResult parse(byte[] pdf) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(TYPE, pdf));
	}

	private static void assertPosition(ParseResult result) {
		assertPassed(result, CHECKS);
		ProposedSnapshot snapshot = result.snapshots().get(0);
		assertEquals(LocalDate.of(2031, 5, 14), snapshot.snapshotDate());
		assertNumber("2537.5", snapshot.totalValue());
		assertEquals(1, snapshot.positions().size());
		assertEquals("XX000TEST010", snapshot.positions().get(0).isin());
		assertEquals("Artificial Europe Test ETF A", snapshot.positions().get(0).name());
		assertNumber("25", snapshot.positions().get(0).quantity());
		assertNumber("101.5", snapshot.positions().get(0).price());
	}

	public void testVariants() throws DocumentParseException {
		ParseResult full = parse(view("", true, 2, true));
		assertPosition(full);
		assertNumber("2004.9", full.snapshots().get(0).positions().get(0).costValue());
		assertEquals(2, ((List<?>) full.fields().get("turnovers")).size());
		assertNumber("532.6", full.fields().get("gain"));
		assertNull(full.fields().get("gainPercent"));

		// Labels with a colon; no footnote below the turnovers; no turnover at all; no such table.
		for (byte[] pdf : List.of(view(":", true, 2, true), view("", true, 2, false), view("", true, 0, true),
			view(":", true, -1, false))) {
			ParseResult result = parse(pdf);
			assertPosition(result);
			assertEquals(full.snapshots(), result.snapshots());
			assertNumber("2004.9", result.fields().get("costValue"));
		}
		assertEquals(List.of(), parse(view("", true, -1, false)).fields().get("turnovers"));
		assertEquals(2, ((List<?>) parse(view("", true, 2, false)).fields().get("turnovers")).size());

		// Without the old quantity, the cost and the gain.
		ParseResult bare = parse(view("", false, 1, true));
		assertPosition(bare);
		assertNull(bare.snapshots().get(0).positions().get(0).costValue());
		assertNull(bare.fields().get("costValue"));
		assertNull(bare.fields().get("oldQuantity"));
		assertNull(bare.fields().get("gain"));
		assertEquals("no cost stated", bare.check("quantity * cost price = cost value").message());
		assertEquals(full.fields().keySet(), bare.fields().keySet());
	}

	public static Test suite() {
		return ParserTests.suite(TestHoldingsVariants.class);
	}
}
