/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.result.MalformedResultException;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResultReader;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of the row identity {@link RowKeys} on the rows of two layouts (the export
 * {@link ArtificialAccountCsv} and rows of another shape), and of the entry
 * <code>sourceLineHash</code> of a proposed transaction, which carries it.
 */
@SuppressWarnings("javadoc")
public class TestRowKeys extends TestCase {

	private static final List<String> COLUMNS = List.of("Buchung", "Valuta", "Auftraggeber/Empfänger",
		"Buchungstext", "Verwendungszweck", "Betrag", "Währung");

	private static List<Map<String, String>> rows(ArtificialAccountCsv export) {
		return CsvText.parse(export.text(), ';', '"').table(COLUMNS);
	}

	public void testKeys() {
		List<String> keys = RowKeys.keys("account", rows(ArtificialAccountCsv.EXPORT), COLUMNS);
		assertEquals(5, keys.size());
		assertEquals(5, new HashSet<>(keys).size());
		for (String key : keys) {
			assertTrue(key, key.matches("[0-9a-f]{64}"));
		}
		assertEquals(keys, RowKeys.keys("account", rows(ArtificialAccountCsv.EXPORT), COLUMNS));

		// A row has its key wherever it stands and whatever the other rows are.
		List<String> later = RowKeys.keys("account", rows(ArtificialAccountCsv.LATER_EXPORT), COLUMNS);
		assertEquals(keys.subList(0, 4), later.subList(2, 6));

		// The scope and the defining columns are part of the identity.
		assertFalse(keys.equals(RowKeys.keys("other", rows(ArtificialAccountCsv.EXPORT), COLUMNS)));
		assertFalse(keys.equals(RowKeys.keys(null, rows(ArtificialAccountCsv.EXPORT), COLUMNS)));
		List<String> fewer = RowKeys.keys("account", rows(ArtificialAccountCsv.EXPORT), COLUMNS.subList(0, 6));
		assertEquals(5, new HashSet<>(fewer).size());
		for (String key : fewer) {
			assertFalse(keys.contains(key));
		}
	}

	/**
	 * Rows of another shape: values that are no texts, white space, cells that would be equal when
	 * simply concatenated.
	 */
	public void testOtherRows() {
		List<String> columns = List.of("date", "text", "amount");
		Map<String, Object> row = Map.of("date", LocalDate.of(2031, 2, 1), "text", "Test  payment", "amount",
			Double.valueOf(12.5), "balance", "100,00");
		String key = RowKeys.keys(null, List.of(row), columns).get(0);

		// Padding and runs of white space do not matter, nor do columns that do not define the row.
		assertEquals(key, RowKeys.keys(null, List.of(Map.of("date", "2031-02-01", "text", " Test payment\t", "amount",
			"12.5", "balance", "90,00")), columns).get(0));
		assertEquals(key, RowKeys.keys(" ", List.of(row), columns).get(0));
		// Other values are other rows; the cells are kept apart.
		assertFalse(key.equals(RowKeys.keys(null, List.of(Map.of("date", "2031-02-01", "text", "Test payment 1",
			"amount", "2.5")), columns).get(0)));
		assertFalse(key.equals(RowKeys.keys(null, List.of(Map.of("date", "2031-02-01", "text", "Test Payment",
			"amount", "12.5")), columns).get(0)));

		// Equal rows are counted in the order of the list.
		Map<String, Object> other = Map.of("date", "2031-02-02", "text", "", "amount", "1");
		List<String> keys = RowKeys.keys(null, List.of(row, other, row, row), columns);
		assertEquals(key, keys.get(0));
		assertEquals(4, new HashSet<>(keys).size());
		List<String> reordered = RowKeys.keys(null, List.of(row, row, other, row), columns);
		assertEquals(List.of(keys.get(0), keys.get(2), keys.get(1), keys.get(3)), reordered);
		// Fewer of the equal rows have the keys of the first ones.
		assertEquals(keys.subList(0, 3), RowKeys.keys(null, List.of(row, other, row), columns));

		try {
			RowKeys.keys(null, List.of(row, Map.of("date", "2031-02-01", "text", "x")), columns);
			fail("Missing column.");
		} catch (ParseBlockException ex) {
			assertEquals("Row 2 has no column 'amount'", ex.getMessage());
		}
		try {
			RowKeys.keys(null, List.of(row), List.of());
			fail("No columns.");
		} catch (ParseBlockException ex) {
			assertEquals("No columns given that define a row", ex.getMessage());
		}
	}

	private static Map<String, Object> result(Object hash) {
		Map<String, Object> posting = new java.util.LinkedHashMap<>(Map.of("account",
			Map.of("iban", "DE51900000170532013000"), "amount", Double.valueOf(-1), "value", Double.valueOf(-1)));
		if (hash != null) {
			posting.put("sourceLineHash", hash);
		}
		Map<String, Object> transaction = new java.util.LinkedHashMap<>();
		transaction.put("executedAt", LocalDate.of(2031, 2, 1));
		transaction.put("postings", List.of(posting));
		return Map.of("kind", "AccountExport", "bank", "Test", "account", Map.of("document", Boolean.TRUE), "fields", Map.of(),
			 "transactions", List.of(transaction), "checks", List.of());
	}

	/**
	 * The row key is an optional entry of a proposed posting.
	 */
	public void testSourceLineHash() throws MalformedResultException {
		ParseResult result = ParseResultReader.read("TEST:Csv", "v1", result("abc123"));
		assertEquals("abc123", result.transactions().get(0).postings().get(0).sourceLineHash());

		// A result without it is read as before.
		ProposedTransaction without = ParseResultReader.read("TEST:Csv", "v1", result(null)).transactions().get(0);
		assertNull(without.postings().get(0).sourceLineHash());
		assertEquals(without, new ProposedTransaction(without.executedAt(), null, null, without.postings()));
		assertFalse(without.equals(result.transactions().get(0)));

		for (Object invalid : new Object[] { Double.valueOf(1), " " }) {
			try {
				ParseResultReader.read("TEST:Csv", "v1", result(invalid));
				fail("Not a key: " + invalid);
			} catch (MalformedResultException ex) {
				assertTrue(ex.getMessage(), ex.getMessage().contains("transactions[0].postings[0].sourceLineHash"));
			}
		}
	}
}
