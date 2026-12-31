/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;

/**
 * Test of the parser script for <code>ING:Bestandsdetails</code> shipped with the application,
 * against the artificial fixtures {@link ArtificialHoldings}.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestHoldingsParser extends BasicTestCase {

	private static final String HOLDINGS = "ING:Bestandsdetails";

	private static final String[] CHECKS = { "amounts in EUR", "ISIN check digit", "quantity * price = value",
		"quantity * cost price = cost value", "value - cost value = gain", "position value within depot total" };

	private static ParseResult parse(ArtificialHoldings fixture) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(HOLDINGS, fixture.toPdf()));
	}

	public void testSinglePosition() throws DocumentParseException {
		ParseResult result = parse(ArtificialHoldings.SINGLE);

		assertEquals(HOLDINGS, result.documentType());
		Map<String, Object> fields = result.fields();
		assertEquals(new TreeSet<>(List.of("holder", "snapshotAt", "depotType", "depotId", "depotTotalValue", "isin",
			"wkn", "securityName", "quantity", "quantityUnit", "oldQuantity", "costPrice", "costValue", "price",
			"priceSource", "value", "gain", "gainPercent", "turnovers")), new TreeSet<>(fields.keySet()));
		assertEquals("Erika Mustermann", fields.get("holder"));
		assertEquals(LocalDateTime.of(2031, 2, 3, 14, 5), fields.get("snapshotAt"));
		assertEquals("Direkt-Depot", fields.get("depotType"));
		assertEquals("1234567890", fields.get("depotId"));
		assertNumber("12345.67", fields.get("depotTotalValue"));
		assertEquals("XX000TEST010", fields.get("isin"));
		assertEquals("TEST01", fields.get("wkn"));
		assertEquals("Artificial Europe Test ETF A", fields.get("securityName"));
		assertNumber("25", fields.get("quantity"));
		assertEquals("Stück", fields.get("quantityUnit"));
		assertNumber("0", fields.get("oldQuantity"));
		assertNumber("80.196", fields.get("costPrice"));
		assertNumber("2004.9", fields.get("costValue"));
		assertNumber("101.5", fields.get("price"));
		assertEquals("Aktueller Preis Testhandel - 14:05 Uhr", fields.get("priceSource"));
		assertNumber("2537.5", fields.get("value"));
		assertNumber("532.6", fields.get("gain"));
		assertNumber("26.56", fields.get("gainPercent"));
		// The turnovers are data only.
		assertEquals(List.of(Map.of("date", LocalDate.of(2029, 11, 17), "type", "Kauf", "quantity", num("25.0"),
			"quantityUnit", "Stück", "price", num("80.0"), "priceCurrency", "EUR", "total", num("2004.9"),
			"totalCurrency", "EUR")), fields.get("turnovers"));
		assertEquals(List.of(), result.transactions());

		// The snapshot of the position of the security in the depot.
		assertEquals(1, result.snapshots().size());
		ProposedSnapshot snapshot = result.snapshots().get(0);
		assertEquals(new AccountRef.DepotPosition("1234567890", "XX000TEST010", "TEST01",
			"Artificial Europe Test ETF A"), snapshot.account());
		assertEquals(LocalDate.of(2031, 2, 3), snapshot.snapshotDate());
		assertNumber("2537.5", snapshot.totalValue());
		assertEquals(1, snapshot.positions().size());
		ProposedSnapshotPosition position = snapshot.positions().get(0);
		assertEquals("XX000TEST010", position.isin());
		assertEquals("TEST01", position.wkn());
		assertEquals("Artificial Europe Test ETF A", position.name());
		assertNumber("25", position.quantity());
		assertNumber("101.5", position.price());
		assertNumber("2537.5", position.value());

		assertPassed(result, CHECKS);
	}

	/**
	 * The layout at another place of the page, with a fractional holding, a loss and two turnovers,
	 * one with a type of several words.
	 */
	public void testShiftedLayout() throws DocumentParseException {
		ParseResult result = parse(ArtificialHoldings.SHIFTED);

		Map<String, Object> fields = result.fields();
		assertEquals("Max Mustermann", fields.get("holder"));
		assertEquals(LocalDateTime.of(2032, 2, 28, 9, 41), fields.get("snapshotAt"));
		assertEquals("Test-Depot", fields.get("depotType"));
		assertEquals("9876543210", fields.get("depotId"));
		assertNumber("723", fields.get("depotTotalValue"));
		assertEquals("Artificial World Fund Thesaurierend", fields.get("securityName"));
		assertNumber("7.5", fields.get("quantity"));
		assertNumber("100.254", fields.get("costPrice"));
		assertNumber("751.9", fields.get("costValue"));
		assertNumber("-28.9", fields.get("gain"));
		assertNumber("-3.84", fields.get("gainPercent"));
		List<?> turnovers = (List<?>) fields.get("turnovers");
		assertEquals(2, turnovers.size());
		assertEquals(Map.of("date", LocalDate.of(2032, 1, 2), "type", "Kauf aus Sparplan", "quantity", num("2.5"),
			"quantityUnit", "Stück", "price", num("101.0"), "priceCurrency", "EUR", "total", num("252.5"),
			"totalCurrency", "EUR"), turnovers.get(0));
		assertEquals(LocalDate.of(2031, 12, 1), ((Map<?, ?>) turnovers.get(1)).get("date"));
		assertNumber("499.4", ((Map<?, ?>) turnovers.get(1)).get("total"));

		ProposedSnapshot snapshot = result.snapshots().get(0);
		assertEquals(new AccountRef.DepotPosition("9876543210", "YY000TEST034", "TEST03",
			"Artificial World Fund Thesaurierend"), snapshot.account());
		assertEquals(LocalDate.of(2032, 2, 28), snapshot.snapshotDate());
		assertNumber("723", snapshot.totalValue());
		assertNumber("7.5", snapshot.positions().get(0).quantity());
		assertNumber("96.4", snapshot.positions().get(0).price());
		assertNumber("723", snapshot.positions().get(0).value());

		assertPassed(result, CHECKS);
	}

	/**
	 * A view whose numbers do not fit is parsed: the failed check is data of the result.
	 */
	public void testFailedCheck() throws DocumentParseException {
		ParseResult result = parse(ArtificialHoldings.INCONSISTENT);

		CheckResult check = assertFailed(result, "quantity * price = value");
		assertEquals("quantity * price = 2537.5 differs from value = 2600.0 (tolerance 0.01)", check.message());
		assertEquals(List.of(CHECKS), result.checks().stream().map(CheckResult::name).toList());
		// The value is extracted as printed.
		assertNumber("2600", result.snapshots().get(0).positions().get(0).value());
	}

	/**
	 * An ISIN with a wrong check digit is reported by a check.
	 */
	public void testInvalidIsin() throws DocumentParseException {
		ParseResult result = parse(ArtificialHoldings.SINGLE.withIsin("XX000TEST011"));
		assertEquals("ISIN XX000TEST011", assertFailed(result, "ISIN check digit").message());
	}

	public void testDocumentDoesNotFit() {
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, HOLDINGS,
			ArtificialBuySettlement.SINGLE_ORDER.toPdf(), "kauf.pdf");
		assertEquals("The document does not fit the parser for 'ING:Bestandsdetails': "
			+ "Anchor not found: 'Bestandsdetails'", ex.getMessage());

		ex = assertFails(Reason.EVALUATION_FAILED, HOLDINGS, ArtificialDepotStatement.ONE_PAGE.toPdf(), null);
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Anchor not found: 'Bestandsdetails'"));

		// A text file has no pages.
		ex = assertFails(Reason.EVALUATION_FAILED, HOLDINGS, ArtificialAccountCsv.EXPORT.toBytes(), "export.csv");
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("The document is a text file, no PDF: it has no pages"));
	}

	public void testDeterministic() throws DocumentParseException {
		for (ArtificialHoldings fixture : List.of(ArtificialHoldings.SINGLE, ArtificialHoldings.SHIFTED,
			ArtificialHoldings.INCONSISTENT)) {
			ParseResult result = assertDeterministic(HOLDINGS, fixture.toPdf(), "bestand.pdf");
			// Also for a file created anew, and through the API for PDFs.
			assertEquals(result, parse(fixture));
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestHoldingsParser.class);
	}
}
