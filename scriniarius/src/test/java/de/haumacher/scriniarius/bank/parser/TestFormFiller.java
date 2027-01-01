/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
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

	/** What the model was sent, for each call. */
	private final List<List<Map<String, Object>>> _asked = new ArrayList<>();

	private Filled fill(Order order, String... answers) {
		List<String> remaining = new ArrayList<>(Arrays.asList(answers));
		_asked.clear();
		return new FormFiller((messages, format) -> {
			_asked.add(messages);
			assertEquals("form", format.get("name"));
			return remaining.remove(0);
		}, ParserRequests::problems).fill(order, call -> assertEquals(_asked.size() + 1, call));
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
