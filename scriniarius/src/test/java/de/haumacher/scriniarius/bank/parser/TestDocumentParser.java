/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;

import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.model.search.expr.GenericMethod;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.SearchExpressionFactory;
import com.top_logic.model.search.expr.config.SearchBuilder;
import com.top_logic.model.search.expr.config.operations.MethodBuilder;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of the parse API {@link DocumentParser}, of the parser blocks as TL-Script functions
 * ({@link ParserFunctions}) and of the parser script for <code>ING:Wertpapierabrechnung</code> shipped
 * with the application, against the artificial fixtures {@link ArtificialBuySettlement}.
 *
 * <p>
 * The test evaluates TL-Script and therefore starts the knowledge base and the model service, which
 * takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestDocumentParser extends BasicTestCase {

	private static final String BUY = "ING:Wertpapierabrechnung";

	private static final String TEST_TYPE = "TEST:Script";

	/** A script returning the given fields and nothing else. */
	private static String fieldsScript(String fields) {
		return "doc -> { page = $doc.bankPage(0); {" + ParserTests.HEAD + "\"fields\": " + fields + ", \"checks\": []} }";
	}

	private static DocumentParser parserFor(String script) {
		return new DocumentParser(type -> TEST_TYPE.equals(type) ? script : null);
	}

	private static BigDecimal num(String value) {
		return new BigDecimal(value);
	}

	private static void assertNumber(String expected, Object actual) {
		assertTrue("Expected " + expected + ", found " + actual,
			actual instanceof BigDecimal && num(expected).compareTo((BigDecimal) actual) == 0);
	}

	private static DocumentParseException assertFails(Reason reason, DocumentParser parser, String type, byte[] pdf) {
		try {
			ParseResult result = parser.parse(type, pdf);
			fail("Expected failure " + reason + ", got " + result);
			return null;
		} catch (DocumentParseException ex) {
			assertEquals(ex.getMessage(), reason, ex.getReason());
			assertEquals(type, ex.getDocumentType());
			return ex;
		}
	}

	private static void assertInvalidScript(String expectedInMessage, String script) {
		DocumentParseException ex = assertFails(Reason.INVALID_SCRIPT, parserFor(script), TEST_TYPE,
			ArtificialBuySettlement.SAVINGS_PLAN.toPdf());
		assertTrue(ex.getMessage(), ex.getMessage().contains(expectedInMessage));
	}

	private static void assertPassed(ParseResult result, String... checkNames) {
		assertEquals(List.of(checkNames), result.checks().stream().map(CheckResult::name).toList());
		assertEquals(List.of(), result.failedChecks());
		assertTrue(result.allChecksPassed());
	}

	private static final String[] BUY_CHECKS = { "order type is known", "amounts in EUR",
		"quantity * price = gross value", "gross value + adjustments = end amount" };

	public void testSavingsPlan() throws DocumentParseException {
		ParseResult result = DocumentParser.getInstance().parse(BUY, ArtificialBuySettlement.SAVINGS_PLAN.toPdf());

		assertEquals(BUY, result.documentType());
		Map<String, Object> fields = result.fields();
		assertEquals(new TreeSet<>(List.of("documentDate", "orderType", "orderNumber", "isin", "wkn", "securityName",
			"quantity", "quantityUnit", "price", "priceCurrency", "tradingVenue", "executionDate", "executionTime",
			"grossValue", "netTotal", "netDirection", "settlementIban", "valueDate", "depotId", "depotHolders",
			"adjustments", "notes")), new TreeSet<>(fields.keySet()));
		assertEquals(LocalDate.of(2031, 3, 5), fields.get("documentDate"));
		assertEquals("Kauf aus Sparplan", fields.get("orderType"));
		assertEquals("111222333.001", fields.get("orderNumber"));
		assertEquals("XX0000TEST16", fields.get("isin"));
		assertEquals("TEST01", fields.get("wkn"));
		assertEquals("Artificial Global Fund Reg.Shares A (Test) o.N.", fields.get("securityName"));
		assertNumber("2.5", fields.get("quantity"));
		assertEquals("Stück", fields.get("quantityUnit"));
		assertNumber("40.124", fields.get("price"));
		assertEquals("EUR", fields.get("priceCurrency"));
		assertEquals("Testbörse Ausl.", fields.get("tradingVenue"));
		assertEquals(LocalDate.of(2031, 3, 4), fields.get("executionDate"));
		assertNull(fields.get("executionTime"));
		assertNumber("100.31", fields.get("grossValue"));
		assertNumber("95", fields.get("netTotal"));
		assertEquals("Lasten", fields.get("netDirection"));
		assertEquals("DE43123456789012345678", fields.get("settlementIban"));
		assertEquals(LocalDate.of(2031, 3, 6), fields.get("valueDate"));
		assertEquals("1234567890", fields.get("depotId"));
		assertEquals(List.of("Erika Mustermann", "Max Mustermann"), fields.get("depotHolders"));
		assertEquals(List.of(Map.of("label", "Rabatt", "amount", num("-5.31"))), fields.get("adjustments"));
		assertEquals(List.of("Wertpapiere zugunsten Musterverwahrung Ausland.",
			"Der reguläre Ausgabeaufschlag von 5,000% ist im Kurs enthalten."), fields.get("notes"));

		assertEquals(1, result.transactions().size());
		ProposedTransaction transaction = result.transactions().get(0);
		assertEquals(LocalDate.of(2031, 3, 4), transaction.executedAt());
		assertEquals("Buy", transaction.kind());
		assertEquals("Kauf aus Sparplan Artificial Global Fund Reg.Shares A (Test) o.N.", transaction.description());

		List<ProposedPosting> postings = transaction.postings();
		assertEquals(3, postings.size());
		// The security: amount = shares, value = gross value in EUR, both positive (received).
		ProposedPosting security = postings.get(0);
		assertEquals(new AccountRef.DepotPosition("1234567890", "XX0000TEST16", "TEST01",
			"Artificial Global Fund Reg.Shares A (Test) o.N."), security.account());
		assertNumber("2.5", security.amount());
		assertNumber("100.31", security.value());
		// The discount reduces the fees.
		ProposedPosting discount = postings.get(1);
		assertEquals(new AccountRef.Category("fee", "Rabatt"), discount.account());
		assertNumber("-5.31", discount.amount());
		assertNumber("-5.31", discount.value());
		// The money leaves the settlement account.
		ProposedPosting cash = postings.get(2);
		assertEquals(new AccountRef.Iban("DE43123456789012345678"), cash.account());
		assertNumber("-95", cash.amount());
		assertNumber("-95", cash.value());

		// What the document says about the trade is on the security, the value date on the money.
		assertEquals("111222333.001", security.reference());
		assertNumber("40.124", security.price());
		assertEquals(fields.get("tradingVenue"), security.tradingVenue());
		assertNull("A savings plan prints no time.", security.executionTime());
		assertNull(security.valueDate());
		assertEquals(LocalDate.of(2031, 3, 6), cash.valueDate());
		assertEquals(Map.of("valueDate", LocalDate.of(2031, 3, 6)), cash.bankAttributes());
		assertEquals(Map.of(), discount.bankAttributes());
		assertEquals("Rabatt", discount.memo());
		for (ProposedPosting posting : postings) {
			assertNull(posting.sourceLineHash());
		}

		assertEquals(0, transaction.valueSum().signum());
		assertTrue(transaction.balanced());

		assertEquals(List.of(), result.snapshots());
		assertPassed(result, BUY_CHECKS);
	}

	public void testSingleOrder() throws DocumentParseException {
		ParseResult result = DocumentParser.getInstance().parse(BUY, ArtificialBuySettlement.SINGLE_ORDER.toPdf());

		Map<String, Object> fields = result.fields();
		assertEquals(LocalDate.of(2032, 11, 12), fields.get("documentDate"));
		assertEquals("Kauf", fields.get("orderType"));
		assertEquals("444555666.001", fields.get("orderNumber"));
		assertEquals("YY0000TEST22", fields.get("isin"));
		assertEquals("TEST02", fields.get("wkn"));
		assertEquals("Artificial Industries Corp. Reg.Shares (Test)/1 YY-,000001", fields.get("securityName"));
		assertNumber("12", fields.get("quantity"));
		assertEquals("Stück", fields.get("quantityUnit"));
		assertNumber("103.5", fields.get("price"));
		assertEquals("EUR", fields.get("priceCurrency"));
		assertEquals("Testhandel", fields.get("tradingVenue"));
		assertEquals(LocalDate.of(2032, 11, 11), fields.get("executionDate"));
		assertEquals(LocalDateTime.of(2032, 11, 11, 9, 15, 42), fields.get("executionTime"));
		assertNumber("1242", fields.get("grossValue"));
		assertNumber("1248.9", fields.get("netTotal"));
		assertEquals("Lasten", fields.get("netDirection"));
		assertEquals("DE43123456789012345678", fields.get("settlementIban"));
		assertEquals(LocalDate.of(2032, 11, 13), fields.get("valueDate"));
		assertEquals("1234567890", fields.get("depotId"));
		assertEquals(List.of("Erika Mustermann", "Max Mustermann"), fields.get("depotHolders"));
		assertEquals(List.of(Map.of("label", "Provision", "amount", num("6.9"))), fields.get("adjustments"));
		assertEquals(List.of("Wertpapiere zugunsten Mustersammelverwahrung.",
			"Diese Order wurde mit folgendem Limit / -typ erteilt: 104,00 EUR",
			"Auftraggeber war Erika Mustermann."), fields.get("notes"));
		assertEquals(22, fields.size());

		ProposedTransaction transaction = result.transactions().get(0);
		assertEquals(LocalDate.of(2032, 11, 11), transaction.executedAt());
		List<ProposedPosting> postings = transaction.postings();
		assertEquals(3, postings.size());
		assertEquals(new AccountRef.DepotPosition("1234567890", "YY0000TEST22", "TEST02",
			"Artificial Industries Corp. Reg.Shares (Test)/1 YY-,000001"), postings.get(0).account());
		assertNumber("12", postings.get(0).amount());
		assertNumber("1242", postings.get(0).value());
		// The commission is an expense.
		assertEquals(new AccountRef.Category("fee", "Provision"), postings.get(1).account());
		assertNumber("6.9", postings.get(1).value());
		assertEquals("Provision", postings.get(1).memo());
		assertEquals(new AccountRef.Iban("DE43123456789012345678"), postings.get(2).account());
		assertNumber("-1248.9", postings.get(2).amount());
		assertNumber("-1248.9", postings.get(2).value());
		assertEquals(0, transaction.valueSum().signum());
		// Order number, price, venue and execution time on the security; the value date on the money.
		assertEquals(fields.get("orderNumber"), postings.get(0).reference());
		assertNumber("103.5", postings.get(0).price());
		assertEquals(fields.get("tradingVenue"), postings.get(0).tradingVenue());
		assertEquals(LocalDateTime.of(2032, 11, 11, 9, 15, 42), postings.get(0).executionTime());
		assertEquals(4, postings.get(0).bankAttributes().size());
		assertEquals(Map.of(), postings.get(1).bankAttributes());
		assertEquals(Map.of("valueDate", LocalDate.of(2032, 11, 13)), postings.get(2).bankAttributes());

		assertPassed(result, BUY_CHECKS);
	}

	/**
	 * A document whose numbers do not fit is parsed: the failed check is data of the result.
	 */
	public void testFailedCheck() throws DocumentParseException {
		ParseResult result = DocumentParser.getInstance().parse(BUY, ArtificialBuySettlement.INCONSISTENT.toPdf());

		assertFalse(result.allChecksPassed());
		assertEquals(List.of(new CheckResult("quantity * price = gross value", false,
			"quantity * price = 1242.0 differs from gross value = 1300.0 (tolerance 0.01)")), result.failedChecks());
		assertEquals(List.of(BUY_CHECKS), result.checks().stream().map(CheckResult::name).toList());
		CheckResult sum = result.check("gross value + adjustments = end amount");
		assertTrue(sum.passed());
		assertEquals("gross value + adjustments = 1306.9 matches end amount = 1306.9 (tolerance 0.01)", sum.message());

		// The values are extracted as printed.
		assertNumber("1300", result.fields().get("grossValue"));
		assertNumber("1300", result.transactions().get(0).postings().get(0).value());
	}

	public void testUnknownDocumentType() {
		byte[] pdf = ArtificialBuySettlement.SAVINGS_PLAN.toPdf();
		for (String type : new String[] { "ING:Unbekannt", "TEST:Wertpapierabrechnung", "Wertpapierabrechnung",
			"ING:../ING/Wertpapierabrechnung", "ING/Wertpapierabrechnung", "", null }) {
			DocumentParseException ex = assertFails(Reason.UNKNOWN_DOCUMENT_TYPE, DocumentParser.getInstance(), type, pdf);
			assertEquals("There is no parser for the document type '" + type + "'.", ex.getMessage());
			try {
				DocumentParser.getInstance().parserVersion(type);
				fail("No parser, no version.");
			} catch (DocumentParseException versionProblem) {
				assertEquals(Reason.UNKNOWN_DOCUMENT_TYPE, versionProblem.getReason());
			}
		}
	}

	public void testScriptLocation() throws DocumentParseException {
		assertEquals("/WEB-INF/parsers/ING/Wertpapierabrechnung.tlscript", ParserScripts.resourceName(BUY));
		assertNull(ParserScripts.resourceName("ING"));
		assertNull(ParserScripts.resourceName("ING:a:b"));
		assertNull(ParserScripts.resourceName("ING:a..b"));
		assertTrue(DocumentParser.getInstance().hasParser(BUY));
		assertFalse(DocumentParser.getInstance().hasParser("ING:Unbekannt"));
	}

	public void testMalformedResult() {
		byte[] pdf = ArtificialBuySettlement.SAVINGS_PLAN.toPdf();

		DocumentParseException ex = assertFails(Reason.MALFORMED_RESULT, parserFor("doc -> 'done'"), TEST_TYPE, pdf);
		assertEquals("The parser for 'TEST:Script' returned a malformed result: result: dictionary expected, found text",
			ex.getMessage());

		ex = assertFails(Reason.MALFORMED_RESULT, parserFor("doc -> {" + ParserTests.HEAD + "\"fields\": {\"pages\": $doc.bankPageCount()}}"),
			TEST_TYPE, pdf);
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("checks: missing"));

		ex = assertFails(Reason.MALFORMED_RESULT, parserFor("doc -> {" + ParserTests.HEAD + "\"fields\": {\"n\": 1}, \"checks\": [], "
			+ "\"transactions\": [{\"executedAt\": bankDate('01.02.2031'), \"postings\": ["
			+ "{\"account\": {\"iban\": 'DE43123456789012345678'}, \"amount\": 1, \"value\": 'one'}]}]}"),
			TEST_TYPE, pdf);
		assertTrue(ex.getMessage(),
			ex.getMessage().endsWith("transactions[0].postings[0].value: number expected, found text"));

		// A script expecting more than the document evaluates to a function.
		ex = assertFails(Reason.MALFORMED_RESULT, parserFor("doc -> other -> {\"fields\": {\"n\": 1}, \"checks\": []}"),
			TEST_TYPE, pdf);
		assertTrue(ex.getMessage(), ex.getMessage().contains("result: dictionary expected"));

		// A page is no plain data.
		ex = assertFails(Reason.MALFORMED_RESULT, parserFor(fieldsScript("{\"page\": $page}")), TEST_TYPE, pdf);
		assertTrue(ex.getMessage(), ex.getMessage().contains("fields.page: plain data"));
	}

	public void testInvalidScript() {
		assertInvalidScript("The parser for 'TEST:Script' is invalid", "doc -> {\"fields\": ");
		assertInvalidScript("The parser for 'TEST:Script' is invalid", "doc -> $doc.bankNoSuchBlock()");
		assertInvalidScript("the script is empty", "  ");
	}

	/**
	 * A parser script cannot call anything that creates, changes or looks up objects, or that
	 * depends on something else than the document.
	 */
	public void testNoSideEffects() throws DocumentParseException {
		String prefix = "a parser script only reads the document, it must not use: ";
		assertInvalidScript(prefix + "function 'new'", fieldsScript("{\"x\": new(`tl.accounts:Group`)}"));
		assertInvalidScript(prefix + "a search for objects ('all')", fieldsScript("{\"x\": all(`tl.accounts:Group`).size()}"));
		assertInvalidScript(prefix + "function 'now'", fieldsScript("{\"x\": now()}"));
		assertInvalidScript(prefix + "function 'mathRandom'", fieldsScript("{\"x\": mathRandom()}"));
		assertInvalidScript(prefix + "function 'currentUser'", fieldsScript("{\"x\": currentUser()}"));
		assertInvalidScript(prefix + "function 'log'", fieldsScript("{\"x\": log('text')}"));
		assertInvalidScript(prefix + "function 'throw'", fieldsScript("{\"x\": throw('text')}"));
		// Also inside a function and a block.
		assertInvalidScript(prefix + "function 'storeInSession'",
			fieldsScript("{\"x\": [1, 2].map(n -> { storeInSession('key', $n); $n })}"));
		assertInvalidScript(prefix + "function 'delete', function 'now'",
			fieldsScript("{\"x\": [1].filter(n -> $n.delete() == null || now() == null)}"));

		// Parsing changes nothing in the database.
		long before = PersistencyLayer.getKnowledgeBase().getHistoryManager().getLastRevision();
		DocumentParser.getInstance().parse(BUY, ArtificialBuySettlement.SINGLE_ORDER.toPdf());
		assertEquals(before, PersistencyLayer.getKnowledgeBase().getHistoryManager().getLastRevision());
	}

	/**
	 * Every parser block is registered as TL-Script function with the common prefix and declared
	 * free of side effects.
	 */
	public void testFunctionsRegistered() throws Exception {
		int count = 0;
		for (Method method : ParserFunctions.class.getDeclaredMethods()) {
			if (!Modifier.isPublic(method.getModifiers()) || !Modifier.isStatic(method.getModifiers())) {
				continue;
			}
			String name = method.getName();
			String function = ParserFunctions.PREFIX + Character.toUpperCase(name.charAt(0)) + name.substring(1);
			MethodBuilder<?> builder = SearchBuilder.getInstance().getBuilder(function);
			assertNotNull("Not registered: " + function, builder);
			SearchExpression[] arguments = new SearchExpression[method.getParameterCount()];
			for (int n = 0; n < arguments.length; n++) {
				arguments[n] = SearchExpressionFactory.literal(null);
			}
			GenericMethod call = (GenericMethod) builder.build(null, arguments);
			assertEquals(method, call.getId());
			assertTrue("Not declared side-effect free: " + function, call.isSideEffectFree());
			count++;
		}
		assertEquals(59, count);
	}

	/**
	 * A document that does not have the expected layout is a failure of its own kind, naming what
	 * was not found.
	 */
	public void testDocumentDoesNotFit() {
		byte[] other = new ArtificialPdf().text(66.6f, 100f, "Kontoauszug").text(66.6f, 120f, "Valuta").toPdf();
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED, DocumentParser.getInstance(), BUY, other);
		assertEquals("The document does not fit the parser for 'ING:Wertpapierabrechnung': "
			+ "Anchor not found: 'Wertpapierabrechnung'", ex.getMessage());

		// The title is there, but the number is none.
		ArtificialBuySettlement plan = ArtificialBuySettlement.SAVINGS_PLAN;
		ArtificialBuySettlement broken = new ArtificialBuySettlement(true, plan.documentDate(), plan.orderType(),
			plan.orderNumber(), plan.isin(), plan.wkn(), plan.securityName(), "zwei", plan.price(),
			plan.tradingVenue(), plan.executionDate(), null, plan.grossValue(), plan.adjustment(), plan.netTotal(),
			plan.iban(), plan.valueDate(), plan.depot(), plan.holders(), plan.notes());
		ex = assertFails(Reason.EVALUATION_FAILED, DocumentParser.getInstance(), BUY, broken.toPdf());
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Quantity (unit and amount) expected: 'Stück zwei'"));
	}

	public void testNoPdf() {
		DocumentParseException ex =
			assertFails(Reason.UNREADABLE_DOCUMENT, DocumentParser.getInstance(), BUY, "no PDF".getBytes());
		assertTrue(ex.getMessage(), ex.getMessage().startsWith("The document is no readable PDF"));
	}

	public void testDeterministic() throws DocumentParseException {
		for (ArtificialBuySettlement fixture : List.of(ArtificialBuySettlement.SAVINGS_PLAN,
			ArtificialBuySettlement.SINGLE_ORDER, ArtificialBuySettlement.INCONSISTENT)) {
			byte[] pdf = fixture.toPdf();
			ParseResult first = DocumentParser.getInstance().parse(BUY, pdf);
			ParseResult second = DocumentParser.getInstance().parse(BUY, pdf);
			assertEquals(first, second);
			assertEquals(first.toString(), second.toString());
			assertEquals(first.hashCode(), second.hashCode());
			// Also for a file created anew.
			assertEquals(first, DocumentParser.getInstance().parse(BUY, fixture.toPdf()));
		}
	}

	public void testParserVersion() throws DocumentParseException {
		String version = DocumentParser.getInstance().parserVersion(BUY);
		assertTrue(version, version.matches("sha256:[0-9a-f]{64}"));
		assertEquals(version, DocumentParser.getInstance().parserVersion(BUY));
		assertEquals(version,
			DocumentParser.getInstance().parse(BUY, ArtificialBuySettlement.SAVINGS_PLAN.toPdf()).parserVersion());

		Map<String, String> scripts = new HashMap<>();
		DocumentParser parser = new DocumentParser(scripts::get);
		String script = "doc -> {" + ParserTests.HEAD + "\n\t\"fields\": {\"pages\": $doc.bankPageCount()},\n\t\"checks\": []\n}";
		scripts.put(TEST_TYPE, script);
		String original = parser.parserVersion(TEST_TYPE);
		assertEquals(original, parser.parserVersion(TEST_TYPE));
		assertFalse(original.equals(version));
		byte[] pdf = ArtificialBuySettlement.SAVINGS_PLAN.toPdf();
		assertEquals(original, parser.parse(TEST_TYPE, pdf).parserVersion());

		// The same script checked out with other line separators is the same version.
		scripts.put(TEST_TYPE, script.replace("\n", "\r\n"));
		assertEquals(original, parser.parserVersion(TEST_TYPE));

		// Any change of the text is another version, also one that does not change the result.
		scripts.put(TEST_TYPE, script + " ");
		String changed = parser.parserVersion(TEST_TYPE);
		assertFalse(original.equals(changed));
		assertEquals(changed, parser.parse(TEST_TYPE, pdf).parserVersion());
		scripts.put(TEST_TYPE, script.replace("pages", "pageCount"));
		assertFalse(original.equals(parser.parserVersion(TEST_TYPE)));
		assertFalse(changed.equals(parser.parserVersion(TEST_TYPE)));
	}

	/**
	 * The blocks the buy settlement script does not use, called from a script on both layouts.
	 */
	public void testBlocksFromScript() throws DocumentParseException {
		String script = fieldsScript("""
			{
				"pages": $doc.bankPageCount(),
				"width": $page.bankPageWidth(),
				"height": $page.bankPageHeight(),
				"missing": $page.bankFindAnchor("Verkauf") == null,
				"found": $page.bankFindAnchor("Valuta") != null,
				"belowTitle": $page.bankFindAnchor("Depotinhaber:", $page.bankAnchor("Wertpapierabrechnung")) == null,
				"valueColumn": $page
					.bankRegion(top: $page.bankAnchor("Kurs").bankTop() - 2, bottom: $page.bankAnchor("Kurs").bankBottom() + 2)
					.bankColumn(left: $page.bankAnchor("Kurs").bankRight() + 20)
					.bankText(),
				"number": $page
					.bankRegion(top: $page.bankAnchor("Kurs").bankTop() - 2, bottom: $page.bankAnchor("Kurs").bankBottom() + 2)
					.bankColumn($page.bankAnchor("EUR").bankRight() + 2, 410)
					.bankText()
					.bankDecimal(),
				"optional": {"a": "1"}["b"] == null,
				"check": bankCheck("named", 1 < 2, "one is less than two")
			}
			""");
		for (ArtificialBuySettlement fixture : List.of(ArtificialBuySettlement.SAVINGS_PLAN,
			ArtificialBuySettlement.SINGLE_ORDER)) {
			Map<String, Object> fields = parserFor(script).parse(TEST_TYPE, fixture.toPdf()).fields();
			assertNumber("1", fields.get("pages"));
			assertNumber("595.2", ((BigDecimal) fields.get("width")).setScale(1, java.math.RoundingMode.HALF_UP));
			assertNumber("841.8", ((BigDecimal) fields.get("height")).setScale(1, java.math.RoundingMode.HALF_UP));
			assertEquals(Boolean.TRUE, fields.get("missing"));
			assertEquals(Boolean.TRUE, fields.get("found"));
			assertEquals(Boolean.TRUE, fields.get("belowTitle"));
			assertEquals("EUR " + fixture.price(), fields.get("valueColumn"));
			assertNumber(fixture.price().replace(',', '.'), fields.get("number"));
			assertEquals(Boolean.TRUE, fields.get("optional"));
			assertEquals(Map.of("name", "named", "passed", Boolean.TRUE, "message", "one is less than two"),
				fields.get("check"));
		}

		// A mandatory field that is missing names its label.
		DocumentParseException ex = assertFails(Reason.EVALUATION_FAILED,
			parserFor(fieldsScript("{\"x\": \"A: 1\".bankFields([\"A:\", \"B:\"]).bankField(\"B:\")}")), TEST_TYPE,
			ArtificialBuySettlement.SAVINGS_PLAN.toPdf());
		assertTrue(ex.getMessage(), ex.getMessage().endsWith("Field not found: 'B:'"));
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(TestDocumentParser.class, ServiceTestSetup.createStarterFactoryForModules(
			SearchBuilder.Module.INSTANCE, ModelService.Module.INSTANCE));
	}
}
