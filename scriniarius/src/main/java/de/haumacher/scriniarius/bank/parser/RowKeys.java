/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Block computing a stable identity for the rows of a statement, so that a row imported from one
 * export is recognized in another export that overlaps with it.
 *
 * <p>
 * The key of a row is the SHA-256 hash of a scope (e.g. the account), the values of the columns
 * that define the row, and the number of rows with the same values before it in the same file. A
 * value is taken as text without leading and trailing white space and with each run of white space
 * replaced by one space, so that the padding of an export does not matter.
 * </p>
 *
 * <p>
 * The key does not depend on the position of the row in the file, on the other rows, or on the
 * columns not named. Rows that are equal in all defining columns cannot be told apart; they get the
 * keys with the counters 0, 1, 2, ... in the order of the file. Because such rows are
 * interchangeable, the set of their keys is the same in every export that contains all of them, in
 * whatever order. An export that contains only some of several equal rows (because the bank added
 * an equal row later) yields the keys of the first ones, so that only the added row is new.
 * </p>
 */
public final class RowKeys {

	/** Separator of the hashed parts: a character that does not occur in a cell. */
	private static final char SEPARATOR = '\u001F';

	private RowKeys() {
		// Static functions only.
	}

	/**
	 * Computes the keys of the given rows.
	 *
	 * @param scope
	 *        What the rows belong to, e.g. the IBAN of the account; <code>null</code> for none.
	 * @param rows
	 *        The rows, each with its values by column.
	 * @param columns
	 *        The columns that define a row, at least one.
	 * @return The key of each row as 64 hexadecimal digits, in the order of the rows.
	 * @throws ParseBlockException
	 *         If no column is given, or a row has no entry for one of the columns.
	 */
	public static List<String> keys(String scope, List<? extends Map<?, ?>> rows, List<String> columns) {
		if (columns.isEmpty()) {
			throw new ParseBlockException("No columns given that define a row");
		}
		Map<String, Integer> seen = new HashMap<>();
		List<String> keys = new ArrayList<>();
		int index = 0;
		for (Map<?, ?> row : rows) {
			index++;
			StringBuilder identity = new StringBuilder(scope == null ? "" : normalize(scope));
			for (String column : columns) {
				if (!row.containsKey(column)) {
					throw new ParseBlockException("Row " + index + " has no column '" + column + "'");
				}
				Object value = row.get(column);
				identity.append(SEPARATOR).append(value == null ? "" : normalize(value.toString()));
			}
			int occurrence = seen.merge(identity.toString(), Integer.valueOf(1), Integer::sum).intValue() - 1;
			identity.append(SEPARATOR).append(occurrence);
			keys.add(hash(identity.toString()));
		}
		return keys;
	}

	private static String normalize(String text) {
		return text.strip().replaceAll("\\s+", " ");
	}

	private static String hash(String text) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
