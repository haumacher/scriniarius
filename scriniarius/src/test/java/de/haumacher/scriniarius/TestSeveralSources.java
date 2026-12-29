/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Tests how the lines of several documents become one booking each, and that nothing a document states is lost. The answers
 * of the parsers are made here, without a file.
 */
public class TestSeveralSources extends BasicTestCase {

	private static final LocalDate DAY = parse("10.03.");

	private static final LocalDate BOOKED = DAY.plusDays(1);

	private Person _anna;

	private TLObject _area;

	private TLObject _account;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("bank-test-anna");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Current account"));
		_account = (TLObject) change(_anna,
			"iban -> scriniariusAddAccount(all(`scriniarius:Dossier`).firstElement())..set(`scriniarius:Account#iban`, $iban)", IBAN);
	}

	private static ProposedTransaction line(String key, int number, LocalDate valueDate, LocalDate bookingDate, String amount, String counterparty,
			String purpose, Object... further) {
		Map<String, Object> attributes = new LinkedHashMap<>();
		attributes.put("valueDate", valueDate);
		attributes.put("bookingDate", bookingDate);
		attributes.put("counterparty", counterparty);
		attributes.put("purpose", purpose);
		for (int n = 0; n < further.length; n += 2) {
			attributes.put((String) further[n], further[n + 1]);
		}
		attributes.values().removeIf(value -> value == null);
		return new ProposedTransaction(bookingDate != null ? bookingDate : valueDate, null, counterparty, List.of(new ProposedPosting(
			new AccountRef.Iban(IBAN), new BigDecimal(amount), new BigDecimal(amount), null, key, Integer.valueOf(number), attributes)));
	}

	private static ProposedTransaction csv(String key, int number, String amount, String counterparty, String purpose) {
		return line("csv:" + key, number, DAY, BOOKED, amount, counterparty, purpose);
	}

	private static ProposedTransaction pdf(String key, int number, String amount, String counterparty, String purpose) {
		return line("pdf:" + key, number, DAY, null, amount, counterparty, purpose);
	}

	private static ParseResult result(List<ProposedTransaction> lines, CheckResult... checks) {
		return new ParseResult("TEST:Lines", "sha256:test", DocumentKind.ACCOUNT_STATEMENT, "Test Bank", new AccountRef.Iban(IBAN), null, null, null,
			Map.of(), lines, List.of(), List.of(checks));
	}

	private TLObject book(ProposedTransaction... lines) {
		TLObject document = document(_area, BinaryDataFactory.createBinaryData(new byte[] { 1 }, "application/octet-stream", "lines.dat"));
		book(document, lines);
		return document;
	}

	private void book(TLObject document, ProposedTransaction... lines) {
		change(_anna, "d -> r -> scriniariusImportBankDocument($d, $r)", document, result(List.of(lines)));
	}

	private static TLObject byKey(String key) {
		return (TLObject) eval(root(),
			"key -> all(`scriniarius:PostingSource`).filter(s -> $s.get(`scriniarius:PostingSource#rowKey`) == $key).singleElement().container()", key);
	}

	private static Object value(TLObject posting, String attribute) {
		return posting.tValueByName(attribute);
	}

	/** Two bookings of one amount and day, in both documents in another order: their texts tell which is which. */
	public void testTextsDecide() {
		book(csv("a", 1, "-20", "ALPHA HANDEL GMBH & CO KG M", "RECHNUNG 1"), csv("b", 2, "-20", "BETA MARKT", "EINKAUF"));
		TLObject second = book(pdf("1", 1, "-20.00", "Beta Markt", "Einkauf"), pdf("2", 2, "-20.00", "Alpha Handel GmbH & Co KG Musterstadt", "Rechnung 1"));
		assertEquals("booked", state(second));
		assertEquals(2, count("Posting"));
		assertSame(byKey("csv:a"), byKey("pdf:2"));
		assertSame(byKey("csv:b"), byKey("pdf:1"));
		assertEquals("Alpha Handel GmbH & Co KG Musterstadt", value(byKey("csv:a"), "counterparty"));
		assertNotNull("The payment follows.", payment("Alpha Handel GmbH & Co KG Musterstadt"));
		assertNotNull(value(byKey("pdf:1"), "bookingDate"));
	}

	/** Never fewer bookings than the document with the most equal lines states, and never more. */
	public void testEqualLines() {
		ProposedTransaction first = csv("a0", 1, "0.5", "TEST BANK", "BONUS");
		ProposedTransaction second = csv("a1", 2, "0.5", "TEST BANK", "BONUS");
		book(first, second);
		book(pdf("1", 1, "0.50", "Test Bank", "Bonus"), pdf("2", 2, "0.50", "Test Bank", "Bonus"), pdf("3", 3, "0.50", "Test Bank", "Bonus"));
		assertEquals(3, count("Posting"));
		assertSame(byKey("csv:a0"), byKey("pdf:1"));
		assertSame(byKey("csv:a1"), byKey("pdf:2"));

		TLObject document = document(_area, BinaryDataFactory.createBinaryData(new byte[] { 2 }, "application/octet-stream", "later.dat"));
		book(document, line("new:0", 1, DAY, BOOKED, "0.5", "TEST BANK", "BONUS"), line("new:1", 2, DAY, BOOKED, "0.5", "TEST BANK", "BONUS"));
		assertEquals("booked", state(document));
		assertEquals(3, count("Posting"));
	}

	/** One booking of the amount on the day is the same one, whatever the texts. The document read first keeps its word. */
	public void testSingleCandidate() {
		ProposedTransaction card = csv("a", 1, "-33.3", "CARD 4711", "TERMINAL 12");
		TLObject first = book(card);
		TLObject second = book(pdf("1", 1, "-33.30", "Gamma Service", "Terminal 12"));
		TLObject posting = byKey("csv:a");
		assertSame(posting, byKey("pdf:1"));
		assertEquals("CARD 4711", value(posting, "counterparty"));
		assertEquals("Terminal 12", value(posting, "purpose"));

		String books = books();
		book(second, pdf("1", 1, "-33.30", "Gamma Service", "Terminal 12"));
		book(first, card);
		assertEquals(books, books());

		book(first, csv("a", 1, "-33.3", "CARD 4712", "TERMINAL 12"));
		assertEquals("CARD 4712", value(posting, "counterparty"));
	}

	/** Another day or another amount is another booking. A single date may be the one or the other of two. */
	public void testOtherDayOrAmount() {
		book(csv("a", 1, "-33.3", "Alpha Trade", null));
		book(line("pdf:1", 1, DAY.plusDays(2), null, "-33.30", "Alpha Trade", null), pdf("2", 2, "-33.31", "Alpha Trade", null),
			line("pdf:3", 3, BOOKED, null, "-33.30", "Alpha Trade", null));
		assertEquals(3, count("Posting"));
		assertSame(byKey("csv:a"), byKey("pdf:3"));
	}

	/** Everything a bank may state about a line has an attribute of the posting, except what is about securities. */
	public void testNothingIsLost() {
		List<Object> further = new ArrayList<>();
		for (Map.Entry<String, Class<?>> attribute : ProposedPosting.BANK_ATTRIBUTES.entrySet()) {
			if (List.of("price", "tradingVenue", "statedGain", "valueDate", "bookingDate", "counterparty", "purpose").contains(attribute.getKey())) {
				continue;
			}
			further.add(attribute.getKey());
			further.add(attribute.getValue() == String.class ? "The " + attribute.getKey()
				: attribute.getValue() == BigDecimal.class ? new BigDecimal("1.2345") : DAY.atTime(14, 5));
		}
		book(line("a", 1, DAY, BOOKED, "-1", "Party\nof two lines", "A purpose\n   of several lines", further.toArray()));
		TLObject posting = byKey("a");
		for (int n = 0; n < further.size(); n += 2) {
			Object expected = further.get(n + 1);
			Object stored = value(posting, (String) further.get(n));
			assertNotNull((String) further.get(n), stored);
			if (expected instanceof String) {
				assertEquals(expected, stored);
			} else if (expected instanceof BigDecimal number) {
				assertEquals(number.doubleValue(), stored);
			}
		}
		assertEquals("A purpose\n   of several lines", value(posting, "purpose"));
		assertEquals("A purpose of several lines", value(posting.tContainer(), "purpose"));
		assertEquals("Party of two lines", value(posting.tContainer(), "payee"));
	}

	/** Within a day, the lines are in the order of the document, not in that of booking. */
	public void testOrderWithinDay() {
		book(csv("b", 2, "-2", "Second", null), csv("a", 1, "-1", "First", null), csv("c", 3, "-3", "Third", null));
		assertEquals("2031-03-11 First -1.00 = -1.00\n2031-03-11 Second -2.00 = -3.00\n2031-03-11 Third -3.00 = -6.00", lines(_account));
	}

	/** A document that fails when it is booked again leaves what is booked, and one that states less takes lines back. */
	public void testBookedAgain() {
		TLObject document = book(csv("a", 1, "-1", "First", null), csv("b", 2, "-2", "Second", null));
		String books = books();
		change(_anna, "d -> r -> scriniariusImportBankDocument($d, $r)", document,
			result(List.of(csv("a", 1, "-1", "First", null)), new CheckResult("amounts readable", false, "")));
		assertEquals("failed: The amount of a line cannot be read.", state(document));
		assertEquals(books, books());

		book(document, csv("a", 1, "-1", "First", null), csv("c", 2, "-4", "Third", null));
		assertEquals("booked", state(document));
		assertEquals("2031-03-11 First -1.00 = -1.00\n2031-03-11 Third -4.00 = -5.00", lines(_account));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestSeveralSources.class);
	}

}
