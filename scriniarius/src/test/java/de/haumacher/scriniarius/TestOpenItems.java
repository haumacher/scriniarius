/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.filing.ReadingService;

/**
 * The open items of an area: what is one, what settles it, and who sees it.
 */
public class TestOpenItems extends BasicTestCase {

	private static final Line RENT = line("03.01.", "Example Housing", "Rent January", "-800.00");

	private static final Line PAY = line("28.01.", "Example Works", "Pay January", "2500.00");

	private static final String QUERY = "model-query.query";

	private static final String CHANGE = "script-exec.changeData";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	/** The kind of document the language model names. */
	private volatile String _kind;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		stopReading();
		HistoryUtils.updateSessionRevision();
		clearArchive();
		kinds();
		_anna = account("open-items-anna");
		_ben = account("open-items-ben");
		_area = area("Home of Anna", _anna);
		_kind = "Statement";
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"" + _kind + "\", \"numbers\": [], \"text\": \"Some text\"}"
			: "{\"tags\": [], \"persons\": []}"));
	}

	@Override
	protected void tearDown() throws Exception {
		stopReading();
		super.tearDown();
	}

	private static BinaryData file(String name, String text) {
		return name.endsWith(".pdf") ? BinaryDataFactory.createBinaryData(pdf(text), "application/pdf", name)
			: BinaryDataFactory.createBinaryData(text.getBytes(), name.endsWith(".csv") ? "text/csv" : "application/octet-stream", name);
	}

	private TLObject upload(BinaryData file) {
		return (TLObject) change(_anna, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", _area, file);
	}

	private TLObject bankAccount(TLObject area, String name, String iban) {
		return (TLObject) change(root(), """
			area -> name -> iban -> {
			  dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, $name);
			  scriniariusAddAccount($dossier, "EUR", true, [], $iban);
			}""", area, name, iban);
	}

	private void read() throws Exception {
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
	}

	/** The items of the area as Anna sees them: kind, text, details, amount, account. */
	private String items() {
		return items(_anna, _area);
	}

	private static String items(Person person, TLObject area) {
		String result = ((List<?>) english(person, """
			area -> scriniariusOpenItems($area).map(i -> [$i["kind"], $i["text"], $i["details"], $i["amount"], if($i["account"] == null, null, label($i["account"]))])""", area)).stream()
			.map(row -> ((List<?>) row).stream().map(String::valueOf).collect(Collectors.joining(" | "))).collect(Collectors.joining("\n"));
		assertEquals("The number is that of the list.", result.isEmpty() ? 0 : result.split("\n").length,
			((Number) eval(person, "area -> scriniariusOpenItemCount($area)", area)).intValue());
		return result;
	}

	/** What is open is the payment itself: whatever assigns it settles the item. */
	public void testPayments() {
		bankAccount(_area, "Giro", IBAN);
		TLObject house = bankAccount(_area, "House", null);
		add(_anna, _area, statement("01.01.", "31.01.", "100.00", RENT, PAY));
		assertEquals("The newest first, what was spent negative.", """
			payment | Example Works | Pay January | 2500.0 | Giro
			payment | Example Housing | Rent January | -800.0 | Giro""", items());

		TLObject rent = payment("Example Housing");
		change(_anna, "p -> a -> scriniariusSplitPayment($p, [{'account': $a, 'amount': 800}])", rent, house);
		assertEquals("payment | Example Works | Pay January | 2500.0 | Giro", items());

		change(_anna, "p -> scriniariusUnassignPayment($p)", rent);
		change(_anna, "payments -> a -> scriniariusAssignPayments($payments, $a)", List.of(rent, payment("Example Works")), house);
		assertEquals("", items());
	}

	/** Both halves of a transfer are settled at once. What was assigned to an account that is deleted is open again. */
	public void testTransferAndDeletedAccount() {
		TLObject giro = bankAccount(_area, "Giro", IBAN);
		TLObject savings = bankAccount(_area, "Savings", BankSamples.OTHER_IBAN);
		TLObject house = bankAccount(_area, "House", null);
		add(_anna, _area, statement("01.01.", "31.01.", "1000.00", RENT, line("10.01.", "Erika Mustermann", "Saving", "-200.00")));
		TLObject half = payment("Erika Mustermann");
		add(_anna, _area, BankSamples.pdf("2233445577", "01.01.", "31.01.", "0", "200", line("11.01.", "Erika Mustermann", "Saving", "200.00")));
		assertEquals(3, items().split("\n").length);

		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", half, savings);
		assertEquals("payment | Example Housing | Rent January | -800.0 | Giro", items());
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Example Housing"), house);
		assertEquals("", items());

		change(_anna, "a -> $a.delete()", house);
		assertEquals("payment | Example Housing | Rent January | -800.0 | Giro", items());
		change(_anna, "a -> $a.delete()", giro);
		assertEquals("The bank states the other half on the savings account.", "payment | Erika Mustermann | Saving | 200.0 | Savings", items());
	}

	/** What a transaction has settled is gone within it already, though the answer is kept for all others. */
	public void testUncommitted() {
		TLObject giro = bankAccount(_area, "Giro", null);
		change(_anna, "from -> scriniariusAddPayment(from: $from, amount: 80, date: today(), payee: \"Hammer Ltd.\")", giro);
		assertEquals("payment | Hammer Ltd. | null | -80.0 | Giro", items());
		assertEquals("[1, 0]", numbers(change(_anna, """
			area -> {
			  before = scriniariusOpenItemCount($area);
			  scriniariusOpenItems($area)[0]["object"].delete();
			  [$before, scriniariusOpenItemCount($area)];
			}""", _area)));
		assertEquals("", items());
	}

	private static String numbers(Object list) {
		return ((List<?>) list).stream().map(number -> Integer.valueOf(((Number) number).intValue())).toList().toString();
	}

	/** Lines that fit several payments: one is found again, the other is a payment of its own. */
	public void testUndecidedLine() {
		TLObject giro = bankAccount(_area, "Giro", IBAN);
		TLObject house = bankAccount(_area, "House", null);
		for (String payee : List.of("Landlord", "Hotel")) {
			change(_anna, """
				from -> to -> payee -> scriniariusAddPayment(from: $from, to: $to, amount: 800, date: dateFormat("yyyy-MM-dd").parse("2031-01-03"), payee: $payee)""",
				giro, house, payee);
		}
		add(_anna, _area, statement("01.01.", "31.01.", "100.00", RENT));
		assertEquals("undecidedLine | Example Housing | Rent January | -800.0 | Giro", items());

		change(_anna, "area -> scriniariusOtherBooking(scriniariusOpenItems($area)[0]['object'])", _area);
		assertEquals("payment | Example Housing | Rent January | -800.0 | Giro", items());
	}

	/** A statement whose sums do not add up is open until it is read with another result. */
	public void testFailedDocument() throws Exception {
		bankAccount(_area, "Giro", IBAN);
		TLObject document = upload(BankSamples.pdf("2233445566", "01.01.", "31.01.", "100.00", "5000.00", RENT, PAY));
		read();
		String items = items();
		assertTrue(items, items.startsWith("failedDocument | Kontoauszug Januar 2031 | "));
		assertTrue("The reason has the numbers: " + items, items.contains("5,000.00"));

		stopReading();
		change(_anna, "d -> scriniariusReadAgain($d)", document);
		assertEquals("What is to be read is not asked for.", "", items());
		read();
		assertEquals("It still does not add up.", items, items());

		change(_anna, "d -> file -> scriniariusReplaceFile($d, $file)", document, statement("01.01.", "31.01.", "100.00", RENT));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("payment | Example Housing | Rent January | -800.0 | Giro", items());
	}

	/** A table no parser fits is asked for until somebody says no, and again with another file. */
	public void testTableWithoutParser() throws Exception {
		TLObject table = upload(file("Umsaetze.csv", "a;b\n1;2\n"));
		TLObject other = upload(file("Drawing.dwg", "AC1027"));
		assertNotNull(other);
		read();
		assertEquals("noParser | Umsaetze | null | null | null", items());

		change(_anna, "d -> scriniariusNoParser($d)", table);
		assertEquals("", items());
		assertRefused("not asked", () -> change(_anna, "d -> scriniariusNoParser($d)", table));

		change(_anna, "d -> scriniariusReadAgain($d)", table);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("Reading it again asks anew.", "noParser | Umsaetze | null | null | null", items());

		change(_anna, "d -> scriniariusNoParser($d)", table);
		change(_anna, "d -> file -> scriniariusReplaceFile($d, $file)", table, file("Umsaetze.csv", "a;b\n3;4\n"));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("Another file asks anew.", "noParser | Umsaetze | null | null | null", items());
	}

	/** The kind the model names decides for other files. A person who corrects the kind settles the item. */
	public void testStatementWithoutParser() throws Exception {
		TLObject statement = upload(file("scan.pdf", "Some bank"));
		read();
		assertEquals("noParser | Read by the model | null | null | null", items());

		change(_anna, "d -> k -> $d.set(`scriniarius:Document#kind`, $k)", statement, kind("Invoice"));
		assertEquals("", items());
		change(_anna, "d -> k -> $d.set(`scriniarius:Document#kind`, $k)", statement, kind("Securities settlement"));
		assertEquals(1, items().split("\n").length);

		_kind = "Invoice";
		upload(file("bill.pdf", "Some bill"));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("noParser | Read by the model | null | null | null", items());
	}

	/** What was read before there were open items is none, whatever its kind. */
	public void testFormerDocuments() throws Exception {
		TLObject document = upload(file("scan.pdf", "Some bank"));
		TLObject table = upload(file("Umsaetze.csv", "a;b\n1;2\n"));
		read();
		change(root(), "documents -> $documents.foreach(d -> $d.set(`scriniarius:Document#parserState`, null))", List.of(document, table));
		assertEquals("", items());
		change(_anna, "d -> $d.set(`scriniarius:Document#documentDate`, today())", document);
		assertEquals("", items());
	}

	/** The answer goes along when a document is moved, and comes back when it is restored. */
	public void testMovedAndRestored() throws Exception {
		TLObject other = area("Work of Anna", _anna);
		TLObject answered = upload(file("answered.csv", "a;b\n1;2\n"));
		TLObject open = upload(file("scan.pdf", "Some bank"));
		read();
		change(_anna, "d -> scriniariusNoParser($d)", answered);

		for (TLObject document : List.of(answered, open)) {
			change(_anna, "d -> area -> scriniariusMove($d, $area)", document, other);
		}
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("", items());
		assertEquals("noParser | Read by the model | null | null | null", items(_anna, other));

		for (TLObject document : List.of(answered, open)) {
			change(_anna, "d -> $d.delete()", document);
		}
		assertEquals("", items(_anna, other));
		for (int n = 0; n < 2; n++) {
			change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", other);
		}
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("noParser | Read by the model | null | null | null", items(_anna, other));
	}

	/** Each area has its own items, and whoever has no access to an area learns nothing of them, by a script or by a tool. */
	public void testAreas() throws Exception {
		TLObject bens = area("Home of Ben", _ben);
		bankAccount(_area, "Giro", IBAN);
		bankAccount(bens, "Giro", IBAN);
		add(_anna, _area, statement("01.01.", "31.01.", "100.00", RENT, PAY));
		add(_ben, bens, statement("01.02.", "28.02.", "100.00", line("03.02.", "Bakery", "Bread", "-5.00")));
		TLObject table = upload(file("Umsaetze.csv", "a;b\n1;2\n"));
		read();

		assertEquals(3, items().split("\n").length);
		assertEquals("payment | Bakery | Bread | -5.0 | Giro", items(_ben, bens));
		assertEquals("", items(_ben, _area));
		assertEquals("", items(_anna, bens));
		assertRefused(null, () -> change(_ben, "d -> scriniariusNoParser($d)", table));
		assertRefused(null, () -> change(_ben, "d -> $d.set(`scriniarius:Document#parserState`, `scriniarius:ParserState#declined`)", table));

		String list = "scriniariusOpenItems(\"" + id(_area) + "\".objectResolveKey()).map(i -> $i[\"text\"])";
		String answer = tool(_anna, QUERY, list);
		assertTrue(answer, answer.contains("Example Housing") && answer.contains("Umsaetze") && !answer.contains("Bakery"));
		answer = tool(_ben, QUERY, list);
		assertFalse(answer, answer.contains("Example") || answer.contains("Umsaetze"));
		tool(_ben, CHANGE, "scriniariusNoParser(\"" + id(table) + "\".objectResolveKey())");
		assertEquals(3, items().split("\n").length);

		tool(_anna, CHANGE, "scriniariusNoParser(\"" + id(table) + "\".objectResolveKey())");
		assertEquals(2, items().split("\n").length);
	}

	/** What a client of the MCP endpoint and Albert get for a script. */
	private static String tool(Person person, String tool, String script) {
		String answer;
		try {
			answer = String.valueOf(FilingFixture.run(person, "tool -> arguments -> aiCallTool($tool, $arguments)", tool, new HashMap<>(Map.of(tool == QUERY ? "expression" : "script", script))));
		} catch (RuntimeException ex) {
			answer = ex.toString();
		}
		HistoryUtils.updateSessionRevision();
		return answer;
	}

	private static String id(TLObject object) {
		return object.tTable().getName() + ":" + IdentifierUtil.toExternalForm(object.tIdLocal());
	}

	/** After an answer, the next item in the order of the list is selected. */
	public void testNextItem() {
		String script = "selection -> former -> rows -> scriniariusStillOpen($selection, $former, $rows)";
		List<String> former = List.of("a", "b", "c", "d");
		assertEquals("c", eval(_anna, script, "b", former, List.of("a", "c", "d")));
		assertEquals("The last one is followed by the one before.", "c", eval(_anna, script, "d", former, List.of("a", "b", "c")));
		assertEquals("b", eval(_anna, script, "b", former, List.of("d", "b")));
		assertEquals("d", eval(_anna, script, new LinkedHashSet<>(List.of("c", "a")), former, List.of("b", "d")));
		assertEquals("What is left of several stays.", "c", eval(_anna, script, new LinkedHashSet<>(List.of("c", "a")), former, List.of("b", "c", "d")));
		assertNull(eval(_anna, script, "a", former, List.of()));
		assertNull(eval(_anna, script, null, former, List.of("a")));
		assertNull("Another area has another list.", eval(_anna, script, "a", former, List.of("x")));
	}

	private static void assertRefused(String message, Runnable action) {
		try {
			action.run();
		} catch (RuntimeException ex) {
			StringBuilder all = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				all.append(cause.getMessage()).append('\n');
			}
			assertTrue(all.toString(), message == null || all.toString().contains(message));
			return;
		}
		fail("Not refused.");
	}

	/** The services of the filing, with the reading, which each test starts itself. */
	public static Test suite() {
		return FilingFixture.suite(TestOpenItems.class, ReadingService.Module.INSTANCE, AgentExecutionStore.Module.INSTANCE, ResourcesModule.Module.INSTANCE);
	}

}
