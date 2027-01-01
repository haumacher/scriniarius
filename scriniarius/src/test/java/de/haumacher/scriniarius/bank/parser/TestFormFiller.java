/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.json.JSON;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.DraftException.Reason;
import de.haumacher.scriniarius.bank.parser.FormFiller.Filled;
import de.haumacher.scriniarius.bank.parser.FormFiller.Order;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;

/**
 * A language model that fills in a form itself: what it is told, which of its values are taken, and how often it is asked. The model is a list of answers.
 */
@SuppressWarnings("javadoc")
public class TestFormFiller extends BasicTestCase {

	private static final List<DocumentKind> STATEMENTS = List.of(DocumentKind.ACCOUNT_STATEMENT, DocumentKind.ACCOUNT_EXPORT, DocumentKind.DEPOT_STATEMENT);

	private static final List<DocumentKind> SETTLEMENTS = List.of(DocumentKind.PURCHASE, DocumentKind.SALE, DocumentKind.DISTRIBUTION, DocumentKind.HOLDING_CHANGE);

	private static final String[] LINES = { "02.|Beispiel Werke|250,50", "05.|Laden Beispiel|80,00-" };

	private static final BinaryData MARCH = ArtificialBank.statement("03", "1.100,00 1.270,50", LINES);

	private static final String FILLED = ArtificialBank.filledStatement("03", "1.100,00 1.270,50", LINES);

	private static final String[] ROWS = { "Kurswert|EUR 200,00", "Provision|EUR 4,50", "Zu Ihren Lasten|EUR 204,50" };

	private static final BinaryData PURCHASE = ArtificialBank.purchase("03", "10", "20,00", ROWS);

	private static final String FILLED_PURCHASE = ArtificialBank.filledPurchase("03", "10", "20,00", ROWS);

	/** Instead of an answer: the provider refuses the request. */
	private static final String FAILURE = "failure";

	/** What the model was sent, for each call. */
	private final List<List<Map<String, Object>>> _asked = new ArrayList<>();

	private Filled fill(Order order, String... answers) {
		return fill(order, 0, answers);
	}

	private Filled fill(Order order, int calls, String... answers) {
		List<String> remaining = new ArrayList<>(Arrays.asList(answers));
		_asked.clear();
		return new FormFiller((messages, format) -> {
			_asked.add(messages);
			assertEquals("form", format.get("name"));
			String answer = remaining.remove(0);
			if (answer.equals(FAILURE)) {
				throw new DraftException(Reason.NO_MODEL);
			}
			return answer;
		}, ParserRequests::problems).fill(order, calls, call -> assertEquals(calls + _asked.size() + 1, call));
	}

	private Filled statement(String... answers) {
		return fill(new Order(MARCH, STATEMENTS, null), answers);
	}

	private Filled purchase(String... answers) {
		return fill(new Order(PURCHASE, SETTLEMENTS, null), answers);
	}

	private String said(int call) {
		return String.valueOf(_asked.get(call - 1).get(_asked.get(call - 1).size() - 1).get("content"));
	}

	private static String texts(Filled filled) {
		return filled.problems().stream().map(problem -> Resources.getInstance(Locale.ENGLISH).getString(problem.reason())).collect(Collectors.joining(" "));
	}

	private void assertFails(Reason expected, Order order, String... answers) {
		try {
			fill(order, answers);
		} catch (DraftException ex) {
			assertEquals(expected, ex.getReason());
			return;
		}
		fail("Has to fail: " + expected);
	}

	public void testStatement() {
		Filled filled = statement(FILLED);
		assertEquals("", texts(filled));
		assertTrue(filled.leftOut().isEmpty());
		assertEquals(1, _asked.size());
		assertEquals(DocumentKind.ACCOUNT_STATEMENT, filled.result().kind());
		assertNull(filled.result().documentType());
		assertNull(filled.result().parserVersion());
		assertEquals("Nordlicht Testbank", filled.result().bank());
		assertEquals(List.of("250.5", "-80"), filled.result().transactions().stream().map(line -> line.postings().get(0).amount().toPlainString()).toList());
		assertEquals("1270.5", filled.result().closingBalance().totalValue().stripTrailingZeros().toPlainString());
	}

	public void testSettlement() {
		Filled filled = purchase(FILLED_PURCHASE);
		assertEquals("", texts(filled));
		assertTrue(filled.leftOut().toString(), filled.leftOut().isEmpty());
		assertEquals(1, _asked.size());
		assertEquals(DocumentKind.PURCHASE, filled.result().kind());
	}

	/** What is not printed is told to the model once. Then it is left out. */
	public void testNotPrinted() {
		String wrong = FILLED_PURCHASE.replace("Artificial Fund", "Invented Fund").replace("07.03.2031", "08.03.2031");
		Filled filled = purchase(wrong, FILLED_PURCHASE);
		assertTrue(said(2), said(2).contains("security: 'Invented' is not printed in the document"));
		assertTrue(said(2), said(2).contains("paymentDay: '2031-03-08' is not printed in the document"));
		assertTrue(filled.leftOut().isEmpty());
		assertEquals("", texts(filled));

		filled = purchase(wrong, wrong);
		assertEquals(2, _asked.size());
		assertEquals(List.of("paymentDay", "security"), filled.leftOut().stream().sorted().toList());
		assertFalse(filled.result().toString(), filled.result().toString().contains("Invented"));
		assertFalse(filled.result().toString(), filled.result().toString().contains("2031-03-08"));
	}

	/** A model that changes a number so that the sums are right is not believed. */
	public void testInventedAmount() {
		String wrong = FILLED_PURCHASE.replace("EUR 4,50", "EUR 5,00").replace("EUR 204,50", "EUR 205,00");
		Filled filled = purchase(wrong, wrong);
		assertTrue(said(2), said(2).contains("net: '205.00' is not printed"));
		assertTrue(said(2), said(2).contains("charges: '5.00' is not printed"));
		assertEquals(List.of("charges", "net"), filled.leftOut().stream().sorted().toList());
		assertFalse("Somebody has to complete it.", filled.problems().isEmpty());
	}

	/** The better one of two answers is taken. */
	public void testSecondAnswerIsWorse() {
		Filled filled = purchase(FILLED_PURCHASE.replace("07.03.2031", "08.03.2031"), FILLED_PURCHASE.replace("07.03.2031", "08.03.2031").replace("EUR 204,50", "EUR 999,00"));
		assertEquals(List.of("paymentDay"), List.copyOf(filled.leftOut()));
	}

	/** A line that is left out is found by the balances. */
	public void testMissingLine() {
		String wrong = ArtificialBank.filledStatement("03", "1.100,00 1.270,50", LINES[0]);
		Filled filled = statement(wrong, wrong);
		assertEquals(2, _asked.size());
		assertFalse(filled.problems().isEmpty());
		assertEquals("", texts(statement(wrong, FILLED)));
	}

	/** The name of a bank may be a picture. Nobody is asked again for it. */
	public void testBankIsPicture() {
		Filled filled = statement(FILLED.replace("Nordlicht Testbank", "Southern Bank"));
		assertEquals(1, _asked.size());
		assertNull(filled.result().bank());
		assertEquals("", texts(filled));
	}

	public void testNoAnswer() {
		assertFails(Reason.NO_ANSWER, new Order(MARCH, STATEMENTS, null), "", " ");
		assertEquals(2, _asked.size());
		assertEquals("", texts(statement("", FILLED)));
	}

	public void testNoForm() {
		assertFails(Reason.NOT_PASSED, new Order(MARCH, STATEMENTS, null), "I cannot do this.", "{\"kind\":");
		assertFails(Reason.NOT_PASSED, new Order(MARCH, STATEMENTS, null), "{\"kind\":\"AccountStatement\"}", "{\"kind\":\"AccountStatement\"}");
		assertEquals("", texts(statement("```json\n" + FILLED + "\n```")));
	}

	/** If it is something else, nobody is asked again. */
	public void testOtherKind() {
		assertFails(Reason.OTHER_KIND, new Order(MARCH, STATEMENTS, null), "{\"kind\":\"None\"}");
		assertEquals(1, _asked.size());
	}

	/** The model sees the pages of a scan, and the values are searched in what was read from them before. */
	public void testScan() {
		BinaryData scan = BinaryDataFactory.createBinaryData(new byte[] { 1, 2, 3 }, "image/png", "scan.png");
		String read = "Nordlicht Testbank\nAuszug für die Zeit vom 01.03.2031 bis 28.03.2031\nIBAN " + ArtificialBank.IBAN
			+ "\nStand zu Beginn 1.100,00\n02.03.2031 Eingang Beispiel Werke 250,50\n05.03.2031 Ausgang Laden Beispiel 80,00-\nStand am Ende 1.270,50";
		Filled filled = fill(new Order(scan, STATEMENTS, read), FILLED);
		assertEquals("", texts(filled));
		assertSame(scan, _asked.get(0).get(1).get("content"));
		assertFalse("What was read before could repeat a mistake.", _asked.get(0).toString().contains("Beispiel Werke"));

		filled = fill(new Order(scan, STATEMENTS, read.replace("Laden", "Lager")), FILLED, FILLED);
		assertEquals(List.of("lines.counterparty"), filled.leftOut().stream().map(name -> name.contains(".") ? name : "lines." + name).toList());
		assertFails(Reason.NO_TEXT, new Order(scan, STATEMENTS, " "));
	}

	public void testTextFile() {
		BinaryData export = ArtificialBank.export("02.03.2031;Beispiel Werke;Lohn;250,50");
		fill(new Order(export, STATEMENTS, null), "{\"kind\":\"AccountExport\",\"iban\":\"" + ArtificialBank.IBAN + "\",\"lines\":[{\"day\":\"02.03.2031\",\"amount\":\"250,50\",\"counterparty\":\"Beispiel Werke\"}]}");
		assertTrue(said(1), said(1).contains("Beispiel Werke;Lohn"));
	}

	public void testTooLong() {
		BinaryData file = BinaryDataFactory.createBinaryData("Beispiel;1,00\n".repeat(FormFiller.MAX_TEXT / 10).getBytes(StandardCharsets.UTF_8), "text/csv", "long.csv");
		assertFails(Reason.TOO_LONG, new Order(file, STATEMENTS, null));
		assertTrue(_asked.isEmpty());
	}

	/** A first answer that is of use is not lost if the provider refuses the second call. */
	public void testSecondCallFails() {
		Filled filled = purchase(FILLED_PURCHASE.replace("07.03.2031", "08.03.2031"), FAILURE);
		assertEquals(List.of("paymentDay"), List.copyOf(filled.leftOut()));
		assertEquals("2031-03-05", String.valueOf(filled.result().date()));
		assertFails(Reason.NO_MODEL, new Order(PURCHASE, SETTLEMENTS, null), FAILURE);
		assertFails(Reason.NO_MODEL, new Order(PURCHASE, SETTLEMENTS, null), "{\"kind\":\"Purchase\"}", FAILURE);
	}

	/** A call made before the work was cut off counts. */
	public void testCallsLeft() {
		String wrong = FILLED_PURCHASE.replace("07.03.2031", "08.03.2031");
		assertEquals(List.of("paymentDay"), List.copyOf(fill(new Order(PURCHASE, SETTLEMENTS, null), 1, wrong).leftOut()));
		assertEquals(1, _asked.size());
	}

	/** The structure has one type for each entry, and none may be left out: providers allow few of both. */
	public void testFormat() {
		for (List<DocumentKind> kinds : List.of(STATEMENTS, SETTLEMENTS)) {
			check((Map<?, ?>) FormFiller.format(kinds).get("schema"));
		}
	}

	private static void check(Map<?, ?> schema) {
		assertTrue(schema.toString(), schema.get("type") instanceof String);
		if (schema.get("type").equals("object")) {
			Map<?, ?> properties = (Map<?, ?>) schema.get("properties");
			assertEquals(properties.keySet(), new LinkedHashSet<>((List<?>) schema.get("required")));
			properties.values().forEach(entry -> check((Map<?, ?>) entry));
		} else if (schema.get("type").equals("array")) {
			check((Map<?, ?>) schema.get("items"));
		}
	}

	/** An empty text says the same as an entry that is left out. */
	public void testEmptyEntries() {
		String empty = "{\"kind\":\"AccountStatement\",\"accountName\":\"\",\"openingDay\":\"\",\"exportedAt\":\"\"," + FILLED.substring(FILLED.indexOf("\"bank\"")).replace("\"day\":", "\"valueDay\":\"\",\"balance\":\"\",\"mandateReference\":\"\",\"day\":");
		Filled filled = statement(empty);
		assertEquals("", texts(filled));
		assertTrue(filled.leftOut().isEmpty());
		assertEquals(statement(FILLED).result().transactions(), filled.result().transactions());
		purchase(FILLED_PURCHASE.replace("\"movement\":\"\"", "\"movement\":\"\",\"split\":false,\"about\":\"\",\"executionTime\":\"\",\"exchangeRate\":\"\""));
		assertEquals(1, _asked.size());
	}

	/** A period that is printed as a month takes one call, as one with two days. */
	public void testMonth() {
		for (String period : List.of("März 2031", "3/2031")) {
			BinaryData file = OtherBanks.pdf(OtherBanks.lines(new ArtificialPdf(), "Nordlicht Testbank", "Abrechnungsmonat|" + period, "IBAN|" + ArtificialBank.IBAN, "Vorher|>1.100,00",
				"02.03.2031|Eingang Beispiel Werke|>250,50", "05.03.2031|Ausgang Laden Beispiel|>80,00-", "Nachher|>1.270,50"), "month.pdf");
			for (String[] given : new String[][] { { period, period }, { "01.03.2031", "31.03.2031" } }) {
				Filled filled = fill(new Order(file, STATEMENTS, null), FILLED.replace("01.03.2031", given[0]).replace("28.03.2031", given[1]));
				assertEquals("", texts(filled));
				assertEquals(1, _asked.size());
				assertTrue(filled.leftOut().toString(), filled.leftOut().isEmpty());
				assertEquals("2031-03-01", String.valueOf(filled.result().period().from()));
				assertEquals("2031-03-31", String.valueOf(filled.result().period().to()));
			}
			String wrong = FILLED.replace("01.03.2031", "01.02.2031").replace("28.03.2031", "31.03.2031");
			fill(new Order(file, STATEMENTS, null), wrong, wrong);
			assertTrue(said(2), said(2).contains("from: '2031-02-01' is not printed"));
		}
	}

	private static String row(String day, String amount, String... texts) {
		StringBuilder result = new StringBuilder("{\"day\":\"" + day + "\",\"amount\":\"" + amount + "\"");
		for (int n = 0; n < texts.length; n += 2) {
			result.append(",\"" + texts[n] + "\":\"" + texts[n + 1] + "\"");
		}
		return result + "}";
	}

	private static String rows(String... rows) {
		return FILLED.substring(0, FILLED.indexOf("\"lines\":")) + "\"lines\":[" + String.join(",", rows) + "]}";
	}

	private static final String[] HEAD = { "Nordlicht Testbank", "Auszug für die Zeit vom 01.03.2031 bis 28.03.2031", "IBAN|" + ArtificialBank.IBAN, "Vorher|>1.100,00" };

	/** The texts of four lines: who it is, and two more rows. A text may begin with the day of the next line. Two amounts in a row are the same. */
	private static final String[][] ENTRIES = { { "Beispiel Werke", "05.03. bis 07.03.2031 Lohn", "Kunde AB-771", "250,50" },
		{ "Laden Beispiel", "08.03. bis 10.03.2031 Rechnung über 20,00", "Mandat MX-4410", "80,00-" }, { "Verein Muster", "11.03. bis 14.03.2031 Beitrag", "Mandat VM-9023", "80,00-" },
		{ "Kiosk Beispiel", "Zeitung", "Mandat KB-5151", "20,00-" } };

	private static final String[] DAYS = { "02.03.", "05.03.", "08.03.", "11.03." };

	/** What a model gives for the {@link #ENTRIES} if it puts each mandate where the given number of the line says. */
	private static String entries(int... mandates) {
		List<String> rows = new ArrayList<>();
		for (int n = 0; n < ENTRIES.length; n++) {
			String mandate = mandates[n] == 0 ? "" : ENTRIES[mandates[n]][2].substring("Mandat ".length());
			rows.add(row(DAYS[n], ENTRIES[n][3], "counterparty", ENTRIES[n][0], "purpose", ENTRIES[n][1], "reference", n == 0 ? "AB-771" : "", "mandateReference", mandate));
		}
		return rows(rows.toArray(String[]::new)).replace("1.270,50", "1.170,50");
	}

	/** The {@link #ENTRIES} with the amount in the given row of each, and the value date below the day of booking. */
	private static BinaryData entriesFile(int amountRow, int pageBreakInside) {
		return entriesFile(amountRow, pageBreakInside, null, true);
	}

	/** The same with another text in the second row of the first line and of the last one. The value date of a line is the day of booking of the next one. */
	private static BinaryData entriesFile(int amountRow, int pageBreakInside, String text, boolean hasValueDate) {
		ArtificialPdf pdf = OtherBanks.lines(new ArtificialPdf(), HEAD);
		float y = 130;
		for (int n = 0; n < ENTRIES.length; n++) {
			for (int row = 0; row < 3; row++) {
				if (n == pageBreakInside && row == 1) {
					OtherBanks.lines(pdf.newPage(), "Nordlicht Testbank|Seite 2");
					y = 90;
				}
				boolean isBelow = row > 0 && !hasValueDate;
				if (row == 0 || row == 1 && hasValueDate) {
					pdf.text(60, y, row == 0 ? DAYS[n] : n + 1 < DAYS.length ? DAYS[n + 1] : "14.03.");
				}
				pdf.text(isBelow ? 60 : 200, y, text != null && row == 1 && n % 3 == 0 ? text : ENTRIES[n][row]);
				if (row == amountRow) {
					pdf.right(540, y, ENTRIES[n][3]);
				}
				y += 14;
			}
		}
		pdf.text(60, y, "Nachher").right(540, y, "1.170,50");
		return OtherBanks.pdf(pdf, "entries.pdf");
	}

	private static List<Set<String>> elsewhere(BinaryData file, String answer) {
		DocumentText document = new Order(file, STATEMENTS, null).document();
		Map<String, Object> form = new LinkedHashMap<>();
		try {
			((Map<?, ?>) JSON.fromString(answer)).forEach((name, value) -> form.put((String) name, value));
		} catch (JSON.ParseException ex) {
			throw new AssertionError(ex);
		}
		return FormFiller.elsewhere(document, FormScript.filled(document, DocumentKind.ACCOUNT_STATEMENT, form));
	}

	/** All values are right: one call, and nothing is left out or named, wherever the amount of a line stands. */
	public void testTextsOfLines() {
		for (int layout = 0; layout < 18; layout++) {
			int amountRow = layout % 3;
			int pageBreakInside = layout / 3 % 3;
			boolean hasValueDate = layout < 9;
			String message = "Amount in row " + amountRow + ", page break in " + pageBreakInside + ", value date " + hasValueDate;
			BinaryData file = entriesFile(amountRow, pageBreakInside, null, hasValueDate);
			Filled filled = fill(new Order(file, STATEMENTS, null), entries(0, 1, 2, 3));
			assertEquals(message, "", texts(filled));
			assertEquals(message, List.of(), List.copyOf(filled.leftOut()));
			assertEquals(message, 1, _asked.size());
			assertEquals(message, "[[], [], [], []]", elsewhere(file, entries(0, 1, 2, 3)).toString());
		}
	}

	/** A mandate that is printed at another line decides where the payment is assigned. It is named, but it stays, and nobody is asked again. */
	public void testTextOfOtherLine() {
		for (int amountRow = 0; amountRow < 3; amountRow++) {
			BinaryData file = entriesFile(amountRow, 2);
			// The line after next, and the one before the last.
			String wrong = entries(2, 3, 0, 1);
			assertEquals("[[mandateReference], [mandateReference], [], [mandateReference]]", elsewhere(file, wrong).toString());
			Filled filled = fill(new Order(file, STATEMENTS, null), wrong);
			assertEquals("", texts(filled));
			assertEquals(1, _asked.size());
			assertTrue(filled.leftOut().toString(), filled.leftOut().isEmpty());
			assertTrue(filled.result().toString(), filled.result().transactions().get(0).toString().contains("VM-9023"));
			// Nobody knows whether a row between two amounts belongs to the one or the other. Behind the amount of the next line, it is none of this one.
			assertEquals(amountRow == 2 ? "[[], [], [], []]" : "[[], [mandateReference], [], []]", elsewhere(file, entries(0, 2, 1, 0)).toString());
			// What is printed nowhere is not printed elsewhere. It is left out.
			String invented = entries(0, 1, 2, 3).replace("VM-9023", "ZZ-9999");
			assertEquals("[[], [], [], []]", elsewhere(file, invented).toString());
			assertEquals(List.of("lines.mandateReference"), List.copyOf(fill(new Order(file, STATEMENTS, null), invented, invented).leftOut()));
			assertEquals(2, _asked.size());
			// Without the amounts, nobody knows where a line begins.
			assertEquals("[[], [], [], []]", elsewhere(file, wrong.replace("250,50", "250,51")).toString());
			assertEquals("[[], [], [], []]", elsewhere(file, wrong.replace("\"amount\":\"250,50\"", "\"amount\":\"\"")).toString());
		}
	}

	/** A long word goes on in the next row, with a text of another column between. Two parts that only happen to be there are no word. */
	public void testBrokenWord() {
		String[] lines = { "02.03.|Muster Werke, Auf-|>250,50", "03.03.|trag Nordwind", "05.03.|Laden Beispiel|>80,00-", "06.03.|Zeitung", "08.03.|Verein Muster|>20,00-", "|Ende" };
		ArtificialPdf pdf = OtherBanks.lines(new ArtificialPdf(), java.util.stream.Stream.of(HEAD, lines, new String[] { "Nachher|>1.250,50" }).flatMap(java.util.stream.Stream::of).toArray(String[]::new));
		BinaryData file = OtherBanks.pdf(pdf, "broken.pdf");
		String last = row("08.03.", "20,00-", "counterparty", "Verein Muster");
		String second = row("05.03.", "80,00-", "counterparty", "Laden Beispiel", "purpose", "Zeitung");
		String right = rows(row("02.03.", "250,50", "purpose", "Auftrag Nordwind"), second, last).replace("1.270,50", "1.250,50");
		assertEquals("[[], [], []]", elsewhere(file, right).toString());
		assertEquals(List.of(), List.copyOf(fill(new Order(file, STATEMENTS, null), right).leftOut()));
		assertEquals(1, _asked.size());
		// "En" and "de" are in "Laden" and in the IBAN.
		assertEquals("[[purpose], [], []]", elsewhere(file, rows(row("02.03.", "250,50", "purpose", "Ende"), second, last)).toString());
	}

	/** An amount that is printed in the text of another line, too, may stand at both places. So less is named, but nothing that is right. */
	public void testAmountInText() {
		for (int amountRow = 0; amountRow < 3; amountRow++) {
			String text = "Rest von 80,00 und 250,50";
			BinaryData file = entriesFile(amountRow, -1, text, true);
			assertEquals("[[], [], [], []]", elsewhere(file, entries(0, 1, 2, 3).replace(ENTRIES[0][1], text).replace("Zeitung", text)).toString());
		}
	}

	/** The model is told only of the forms its document may have, and nothing of expressions. */
	public void testInstructions() {
		String statements = FormFiller.instructions(STATEMENTS);
		assertTrue(statements, statements.contains("Form of a statement:") && statements.contains("Form of holdings:") && statements.contains("- None:"));
		assertFalse(statements, statements.contains("Form of a settlement:") || statements.contains("- Purchase:") || statements.contains("settlements:"));
		String settlements = FormFiller.instructions(SETTLEMENTS);
		assertTrue(settlements, settlements.contains("- settlements:") && settlements.contains("- movement:"));
		assertFalse(settlements, settlements.contains("Form of a statement:") || settlements.contains("lines.amount"));
		for (String instructions : List.of(statements, settlements)) {
			assertFalse(instructions, instructions.contains("$") || instructions.contains("[Settlement]") || instructions.contains("[Statement]") || instructions.contains("parts:"));
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestFormFiller.class);
	}

}
