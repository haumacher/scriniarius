/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.time.LocalDate;
import java.util.ArrayList;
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
 * Test of the parser script for <code>ING:Jahresdepotauszug</code> shipped with the application,
 * against the artificial fixtures {@link ArtificialDepotStatement}.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestDepotStatementParser extends BasicTestCase {

	private static final String STATEMENT = "ING:Jahresdepotauszug";

	private static final String[] CHECKS = { "amounts in EUR", "ISIN check digits",
		"number of positions = stated number", "quantity * price = value", "sum of position values = total value" };

	private static ParseResult parse(ArtificialDepotStatement fixture) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(STATEMENT, fixture.toPdf()));
	}

	private static void assertPosition(ProposedSnapshotPosition position, String isin, String wkn, String name,
			String quantity, String price, String value) {
		assertEquals(isin, position.isin());
		assertEquals(wkn, position.wkn());
		assertEquals(name, position.name());
		assertNumber(quantity, position.quantity());
		if (price == null) {
			assertNull(position.price());
			assertNull(position.value());
		} else {
			assertNumber(price, position.price());
			assertNumber(value, position.value());
		}
	}

	/**
	 * A statement whose table continues on a second page, with a position without price.
	 */
	public void testTwoPages() throws DocumentParseException {
		ParseResult result = parse(ArtificialDepotStatement.TWO_PAGES);

		assertEquals(STATEMENT, result.documentType());
		Map<String, Object> fields = result.fields();
		assertEquals(new TreeSet<>(List.of("documentDate", "statementDate", "depotId", "depotHolders", "positionCount",
			"totalValue", "positions")), new TreeSet<>(fields.keySet()));
		assertEquals(LocalDate.of(2032, 1, 9), fields.get("documentDate"));
		assertEquals(LocalDate.of(2031, 12, 31), fields.get("statementDate"));
		assertEquals("1234567890", fields.get("depotId"));
		assertEquals(List.of("Erika Mustermann", "Max Mustermann"), fields.get("depotHolders"));
		assertNumber("5", fields.get("positionCount"));
		assertNumber("28223.28", fields.get("totalValue"));
		List<?> fieldPositions = (List<?>) fields.get("positions");
		assertEquals(5, fieldPositions.size());
		Map<?, ?> first = (Map<?, ?>) fieldPositions.get(0);
		assertEquals("Stück", first.get("quantityUnit"));
		assertEquals("EUR", first.get("priceCurrency"));
		assertEquals("EUR", first.get("valueCurrency"));
		assertNull(((Map<?, ?>) fieldPositions.get(3)).get("valueCurrency"));
		assertEquals(List.of(), result.transactions());

		assertEquals(1, result.snapshots().size());
		ProposedSnapshot snapshot = result.snapshots().get(0);
		assertEquals(new AccountRef.Depot("1234567890"), snapshot.account());
		assertEquals(LocalDate.of(2031, 12, 31), snapshot.snapshotDate());
		assertNumber("28223.28", snapshot.totalValue());
		List<ProposedSnapshotPosition> positions = snapshot.positions();
		assertEquals(5, positions.size());
		assertPosition(positions.get(0), "XX000TEST010", "TEST01", "ARTIFICIAL TECH FUND Inhaber-Anteile", "40",
			"150.25", "6010");
		assertPosition(positions.get(1), "XX000TEST028", "TEST02", "Artificial Balanced Fund I Inhaber-Anteile LD",
			"106.25", "140.32", "14909");
		assertPosition(positions.get(2), "YY000TEST034", "TEST03",
			"Artificial Holding N.V. Aandelen aan toonder B EO -,01", "65", "0.051", "3.32");
		assertPosition(positions.get(3), "ZZ000TEST040", "TEST04",
			"Artificial Unlisted Corp. Namens-Aktien o.N. (nicht notiert)", "12", null, null);
		// The position on the second page.
		assertPosition(positions.get(4), "XX000TEST051", "TEST05", "Artificial Health Fund Inhaber-Anteile NC",
			"34.4336", "212.03", "7300.96");

		assertPassed(result, CHECKS);
		assertEquals("sum of position values = 28223.28 matches total value = 28223.28 (tolerance 0.01)",
			result.check("sum of position values = total value").message());
	}

	/**
	 * A statement of one page: no carry-over, the closing line directly below the table.
	 */
	public void testOnePage() throws DocumentParseException {
		ParseResult result = parse(ArtificialDepotStatement.ONE_PAGE);

		assertEquals(LocalDate.of(2033, 1, 8), result.fields().get("documentDate"));
		assertEquals(List.of("Max Mustermann"), result.fields().get("depotHolders"));
		ProposedSnapshot snapshot = result.snapshots().get(0);
		assertEquals(new AccountRef.Depot("9876543210"), snapshot.account());
		assertEquals(LocalDate.of(2032, 12, 31), snapshot.snapshotDate());
		assertNumber("20922.32", snapshot.totalValue());
		assertEquals(List.of("XX000TEST010", "XX000TEST028", "YY000TEST034"),
			snapshot.positions().stream().map(ProposedSnapshotPosition::isin).toList());
		assertNumber("3.32", snapshot.positions().get(2).value());
		assertPassed(result, CHECKS);
	}

	/**
	 * A total that is not the sum of the positions is reported by the named check; the statement is
	 * parsed nevertheless.
	 */
	public void testWrongTotal() throws DocumentParseException {
		ParseResult result = parse(ArtificialDepotStatement.WRONG_TOTAL);

		CheckResult check = assertFailed(result, "sum of position values = total value");
		assertEquals("sum of position values = 28223.28 differs from total value = 28323.28 (tolerance 0.01)",
			check.message());
		assertEquals(List.of(CHECKS), result.checks().stream().map(CheckResult::name).toList());
		assertNumber("28323.28", result.snapshots().get(0).totalValue());
		assertEquals(5, result.snapshots().get(0).positions().size());
	}

	/**
	 * A position that is missing, a value that is not quantity * price and a wrong ISIN are each
	 * reported by their check.
	 */
	public void testOtherChecks() throws DocumentParseException {
		ArtificialDepotStatement statement = ArtificialDepotStatement.ONE_PAGE;
		List<ArtificialDepotStatement.Position> positions = statement.positions();

		ParseResult result = parse(statement.withPositions(positions.subList(0, 2)));
		assertEquals(List.of("number of positions = stated number", "sum of position values = total value"),
			result.failedChecks().stream().map(CheckResult::name).toList());
		assertEquals("positions read = 2.0 differs from stated number = 3.0 (tolerance 0.0)",
			result.check("number of positions = stated number").message());

		ArtificialDepotStatement.Position fund = positions.get(0);
		List<ArtificialDepotStatement.Position> changed = new ArrayList<>(positions);
		changed.set(0, new ArtificialDepotStatement.Position(fund.quantity(), fund.name(), "XX000TEST011", fund.wkn(),
			"150,00 EUR", fund.value()));
		result = parse(statement.withPositions(changed));
		assertEquals(List.of("ISIN check digits", "quantity * price = value"),
			result.failedChecks().stream().map(CheckResult::name).toList());
		assertEquals("invalid: XX000TEST011", result.check("ISIN check digits").message());
		assertEquals("differing by more than 0.01: XX000TEST011 (-10)",
			result.check("quantity * price = value").message());
	}

	public void testDocumentDoesNotFit() {
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT,
			ArtificialBuySettlement.SINGLE_ORDER.toPdf(), "kauf.pdf");
		assertEquals("The document does not fit the parser for 'ING:Jahresdepotauszug': "
			+ "Anchor not found: 'Jahresdepotauszug'", ex.getMessage());

		ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT, ArtificialHoldings.SINGLE.toPdf(), null);
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Anchor not found: 'Jahresdepotauszug'"));

		// The title alone is no statement.
		byte[] titleOnly = new ArtificialPdf().text(330f, 168.6f, "Depotinhaber:")
			.text(66.6f, 283.2f, "Jahresdepotauszug").toPdf();
		ex = assertFails(Reason.EVALUATION_FAILED, STATEMENT, titleOnly, null);
		assertTrue(ex.getMessage(), ex.getMessage().endsWith(
			"Not found: the number of the depot (label 'Direkt-Depot Nr.')"));
	}

	public void testDeterministic() throws DocumentParseException {
		for (ArtificialDepotStatement fixture : List.of(ArtificialDepotStatement.TWO_PAGES,
			ArtificialDepotStatement.ONE_PAGE, ArtificialDepotStatement.WRONG_TOTAL)) {
			ParseResult result = assertDeterministic(STATEMENT, fixture.toPdf(), null);
			assertEquals(result, parse(fixture));
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestDepotStatementParser.class);
	}
}
