/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.MalformedResultException;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResultReader;
import de.haumacher.scriniarius.bank.parser.result.Period;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of the validation of a script value against the result structure by
 * {@link ParseResultReader}.
 */
@SuppressWarnings("javadoc")
public class TestParseResultReader extends TestCase {

	private static final LocalDate DAY = LocalDate.of(2031, 3, 4);

	/** A dictionary as a script creates it: mutable, in insertion order. */
	private static Map<String, Object> dict(Object... keysAndValues) {
		Map<String, Object> result = new LinkedHashMap<>();
		for (int n = 0; n < keysAndValues.length; n += 2) {
			result.put((String) keysAndValues[n], keysAndValues[n + 1]);
		}
		return result;
	}

	private static List<Object> list(Object... values) {
		return new ArrayList<>(List.of(values));
	}

	private static Map<String, Object> posting(Map<String, Object> account, double amount, double value) {
		return dict("account", account, "amount", Double.valueOf(amount), "value", Double.valueOf(value));
	}

	/** A complete valid result; the tests break it at one place each. */
	private static Map<String, Object> valid() {
		return dict(
			"kind", "Purchase",
			"bank", "Test",
			"account", dict("depot", "1234567890"),
			"subject", "Artificial Global Fund",
			"date", DAY,
			"period", dict("from", DAY.minusDays(3), "to", DAY, "stated", Boolean.TRUE),
			"fields", dict("text", "abc", "number", Double.valueOf(100.31), "flag", Boolean.TRUE, "day", DAY,
				"time", LocalDateTime.of(2031, 3, 4, 9, 15), "nothing", null, "integer", Long.valueOf(3),
				"list", list("a", dict("label", "Rabatt", "amount", Double.valueOf(-5.31)))),
			"transactions", list(dict(
				"executedAt", DAY,
				"kind", "Buy",
				"description", "Kauf Artificial Global Fund",
				"postings", list(
					posting(dict("depot", "1234567890", "isin", "XX0000TEST16", "wkn", "TEST01", "name", "Fund"),
						2.5, 100.31),
					posting(dict("category", "fee", "label", "Rabatt"), -5.31, -5.31),
					posting(dict("iban", "DE43123456789012345678"), -95, -95)))),
			"snapshots", list(dict(
				"account", dict("depot", "1234567890"),
				"snapshotDate", DAY,
				"totalValue", Double.valueOf(100.31),
				"positions", list(dict("isin", "XX0000TEST16", "quantity", Double.valueOf(2.5))))),
			"checks", list(
				dict("name", "first", "passed", Boolean.TRUE, "message", "1 = 1"),
				dict("name", "second", "passed", Boolean.FALSE)));
	}

	private static Map<String, Object> minimal() {
		return dict("kind", "AccountExport", "bank", "Test", "account", dict("document", Boolean.TRUE), "fields", dict(),
			"checks", list());
	}

	@SuppressWarnings("unchecked")
	private static <T> T at(Object value, Object... path) {
		Object current = value;
		for (Object step : path) {
			current = step instanceof Integer index ? ((List<Object>) current).get(index.intValue())
				: ((Map<String, Object>) current).get(step);
		}
		return (T) current;
	}

	private static void assertMalformed(String expectedMessage, Object value) {
		try {
			ParseResultReader.read("TEST:Type", "v1", value);
			fail("Malformed result accepted, expected: " + expectedMessage);
		} catch (MalformedResultException ex) {
			assertEquals(expectedMessage, ex.getMessage());
		}
	}

	public void testValid() throws MalformedResultException {
		ParseResult result = ParseResultReader.read("TEST:Type", "v1", valid());

		assertEquals("TEST:Type", result.documentType());
		assertEquals("v1", result.parserVersion());
		assertEquals(DocumentKind.PURCHASE, result.kind());
		assertEquals("Test", result.bank());
		assertEquals(new AccountRef.Depot("1234567890"), result.account());
		assertEquals("Artificial Global Fund", result.subject());
		assertEquals(DAY, result.date());
		assertEquals(new Period(DAY.minusDays(3), DAY, true), result.period());

		Map<String, Object> fields = result.fields();
		assertEquals("abc", fields.get("text"));
		assertEquals(new BigDecimal("100.31"), fields.get("number"));
		assertEquals(new BigDecimal("3"), fields.get("integer"));
		assertEquals(Boolean.TRUE, fields.get("flag"));
		assertEquals(DAY, fields.get("day"));
		assertEquals(LocalDateTime.of(2031, 3, 4, 9, 15), fields.get("time"));
		assertTrue(fields.containsKey("nothing"));
		assertNull(fields.get("nothing"));
		assertEquals(List.of("a", Map.of("label", "Rabatt", "amount", new BigDecimal("-5.31"))), fields.get("list"));

		assertEquals(1, result.transactions().size());
		ProposedTransaction transaction = result.transactions().get(0);
		assertEquals(DAY, transaction.executedAt());
		assertEquals("Buy", transaction.kind());
		assertEquals("Kauf Artificial Global Fund", transaction.description());
		assertEquals(List.of(
			new ProposedPosting(new AccountRef.DepotPosition("1234567890", "XX0000TEST16", "TEST01", "Fund"),
				new BigDecimal("2.5"), new BigDecimal("100.31"), null),
			new ProposedPosting(new AccountRef.Category("fee", "Rabatt"), new BigDecimal("-5.31"),
				new BigDecimal("-5.31"), null),
			new ProposedPosting(new AccountRef.Iban("DE43123456789012345678"), new BigDecimal("-95.0"),
				new BigDecimal("-95.0"), null)),
			transaction.postings());
		assertEquals(0, transaction.valueSum().signum());
		assertTrue(transaction.balanced());

		assertEquals(List.of(new ProposedSnapshot(new AccountRef.Depot("1234567890"), DAY, new BigDecimal("100.31"),
			List.of(new ProposedSnapshotPosition("XX0000TEST16", null, null, new BigDecimal("2.5"), null, null)))),
			result.snapshots());

		assertEquals(List.of(new CheckResult("first", true, "1 = 1"), new CheckResult("second", false, "")),
			result.checks());
		assertFalse(result.allChecksPassed());
		assertEquals(List.of(new CheckResult("second", false, "")), result.failedChecks());
		assertEquals(new CheckResult("first", true, "1 = 1"), result.check("first"));
		assertNull(result.check("third"));
	}

	/**
	 * What the document is, its bank and account, the fields and the checks are mandatory.
	 */
	public void testMinimal() throws MalformedResultException {
		ParseResult result = ParseResultReader.read("TEST:Type", "v1", minimal());
		assertEquals(DocumentKind.ACCOUNT_EXPORT, result.kind());
		assertEquals(new AccountRef.DocumentAccount(), result.account());
		assertNull(result.subject());
		assertNull(result.date());
		assertNull(result.period());
		assertNull(result.openingBalance());
		assertNull(result.closingBalance());
		assertEquals(Map.of(), result.fields());
		assertEquals(List.of(), result.transactions());
		assertEquals(List.of(), result.snapshots());
		assertEquals(List.of(), result.checks());
		assertTrue(result.allChecksPassed());
	}

	public void testUnbalanced() throws MalformedResultException {
		Map<String, Object> value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 2).put("value", Double.valueOf(-95.01));
		ProposedTransaction transaction = ParseResultReader.read("TEST:Type", "v1", value).transactions().get(0);
		assertEquals(new BigDecimal("-0.01"), transaction.valueSum());
		assertFalse(transaction.balanced());
	}

	public void testNoDictionary() {
		assertMalformed("result: dictionary expected, found text", "done");
		assertMalformed("result: dictionary expected, found nothing", null);
		assertMalformed("result: dictionary expected, found list", list());
		assertMalformed("result: dictionary expected, found number", Double.valueOf(1));
	}

	public void testMissingParts() {
		Map<String, Object> value = valid();
		value.remove("checks");
		assertMalformed("checks: missing", value);

		value = valid();
		value.remove("fields");
		assertMalformed("fields: missing", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0).remove("executedAt");
		assertMalformed("transactions[0].executedAt: missing", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 1).remove("value");
		assertMalformed("transactions[0].postings[1].value: missing", value);

		value = valid();
		this.<List<Object>> at(value, "transactions", 0, "postings").clear();
		assertMalformed("transactions[0].postings: a transaction needs at least one posting", value);

		value = valid();
		this.<Map<String, Object>> at(value, "snapshots", 0, "positions", 0).remove("quantity");
		assertMalformed("snapshots[0].positions[0].quantity: missing", value);

		value = valid();
		this.<Map<String, Object>> at(value, "checks", 1).remove("passed");
		assertMalformed("checks[1].passed: missing", value);
	}

	public void testWrongTypes() {
		Map<String, Object> value = valid();
		value.put("checks", "none");
		assertMalformed("checks: list expected, found text", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 0).put("amount", "2,5");
		assertMalformed("transactions[0].postings[0].amount: number expected, found text", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 0).put("value", Double.valueOf(Double.NaN));
		assertMalformed("transactions[0].postings[0].value: not a finite number: NaN", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0).put("executedAt", "04.03.2031");
		assertMalformed("transactions[0].executedAt: date (as bankDate() returns it) expected, found text", value);

		value = valid();
		this.<Map<String, Object>> at(value, "checks", 0).put("passed", "yes");
		assertMalformed("checks[0].passed: boolean expected, found text", value);

		value = valid();
		this.<Map<String, Object>> at(value, "fields").put("object", new Date(0));
		assertMalformed(
			"fields.object: plain data (text, number, boolean, date, list or dictionary) expected, found Date",
			value);

		value = valid();
		this.<List<Object>> at(value, "fields", "list").add(new Object());
		assertMalformed(
			"fields.list[2]: plain data (text, number, boolean, date, list or dictionary) expected, found Object",
			value);
	}

	/**
	 * A typo in a key must not silently drop a value.
	 */
	public void testUnknownEntries() {
		Map<String, Object> value = valid();
		value.put("postings", list());
		assertMalformed("result: unknown entry 'postings', expected one of [kind, bank, account, subject, date, period, fields, transactions, snapshots, checks]",
			value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 0).put("note", "x");
		assertMalformed(
			"transactions[0].postings[0]: unknown entry 'note', expected one of [account, amount, value, memo, sourceLineHash, sourceLine, instrument, "
				+ String.join(", ", ProposedPosting.BANK_ATTRIBUTES.keySet()) + "]",
			value);

		value = valid();
		this.<Map<String, Object>> at(value, "checks", 0).put("ok", Boolean.TRUE);
		assertMalformed("checks[0]: unknown entry 'ok', expected one of [name, passed, message]", value);
	}

	public void testAccountReferences() {
		Map<String, Object> value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 2).put("account", dict("number", "1"));
		assertMalformed("transactions[0].postings[2].account: an account reference needs one of the entries"
			+ " 'iban', 'depot', 'category' or 'document', found [number]", value);

		// An application object or its name is no account reference.
		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 2).put("account", "Girokonto");
		assertMalformed("transactions[0].postings[2].account: dictionary expected, found text", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 2).put("account",
			dict("iban", "DE43123456789012345678", "depot", "1234567890"));
		assertMalformed("transactions[0].postings[2].account: unknown entry 'depot', expected one of [iban]", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 2).put("account", dict("iban", " "));
		assertMalformed("transactions[0].postings[2].account.iban: must not be empty", value);

		value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0, "postings", 0).put("account",
			dict("depot", "1234567890", "isin", null));
		assertMalformed("transactions[0].postings[0].account.isin: missing", value);
	}

	public void testDuplicateCheck() {
		Map<String, Object> value = valid();
		this.<Map<String, Object>> at(value, "checks", 1).put("name", "first");
		assertMalformed("checks[1].name: duplicate check name 'first'", value);
	}

	private static Map<String, Object> with(String name, Object entry) {
		Map<String, Object> value = minimal();
		value.put(name, entry);
		return value;
	}

	public void testDocument() {
		for (String name : new String[] { "kind", "bank", "account" }) {
			assertMalformed(name + ": missing", with(name, null));
		}
		assertMalformed("kind: one of " + DocumentKind.scriptNames() + " expected, found 'Letter'", with("kind", "Letter"));
		assertMalformed("account: the account of a document is no category", with("account", dict("category", "fee")));
		assertMalformed("period.to: missing", with("period", dict("from", DAY, "stated", Boolean.TRUE)));
		assertMalformed("period.stated: missing", with("period", dict("from", DAY, "to", DAY)));
		assertMalformed("period: it ends on " + DAY + " before it begins on " + DAY.plusDays(1),
			with("period", dict("from", DAY.plusDays(1), "to", DAY, "stated", Boolean.TRUE)));

		Map<String, Object> value = valid();
		this.<Map<String, Object>> at(value, "transactions", 0).put("kind", "Purchase");
		assertMalformed("transactions[0].kind: one of " + new java.util.TreeSet<>(ProposedTransaction.KINDS)
			+ " expected, found 'Purchase'", value);
	}

	private static Map<String, Object> balance(String role, double amount) {
		return dict("account", dict("document", Boolean.TRUE), "snapshotDate", DAY, "totalValue", Double.valueOf(amount),
			"role", role);
	}

	public void testBalances() throws MalformedResultException {
		ParseResult result = ParseResultReader.read("TEST:Type", "v1",
			with("snapshots", list(balance("opening", 1), balance(null, 2), balance("closing", 3))));
		assertEquals(new BigDecimal("1.0"), result.openingBalance().totalValue());
		assertEquals(new BigDecimal("3.0"), result.closingBalance().totalValue());

		assertMalformed("snapshots[1].role: only one snapshot can have this role",
			with("snapshots", list(balance("closing", 1), balance("closing", 2))));
		assertMalformed("snapshots[0].role: one of [closing, opening] expected, found 'first'",
			with("snapshots", list(balance("first", 1))));
		Map<String, Object> value = valid();
		this.<Map<String, Object>> at(value, "snapshots", 0).put("role", "closing");
		assertMalformed("snapshots[0].role: only a balance of a cash account can have a role", value);
	}
}
