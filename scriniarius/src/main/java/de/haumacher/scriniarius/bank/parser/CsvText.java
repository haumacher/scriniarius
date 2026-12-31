/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Block reading a text of separated values: the records of the lines, the key/value block many
 * exports put before the table, and the table with its header row.
 *
 * <p>
 * A cell may be enclosed in quotes; a quoted cell may contain the separator, line breaks and the
 * quote itself (written twice). An empty line is an empty record, so that the blocks of a file stay
 * visible.
 * </p>
 */
public final class CsvText {

	private final List<List<String>> _records;

	private CsvText(List<List<String>> records) {
		_records = records;
	}

	/**
	 * Splits the given text into records.
	 *
	 * @param text
	 *        The text of the file.
	 * @param separator
	 *        The character between the cells of a line.
	 * @param quote
	 *        The character enclosing a cell.
	 * @throws ParseBlockException
	 *         If a quoted cell is not closed.
	 */
	public static CsvText parse(String text, char separator, char quote) {
		List<List<String>> records = new ArrayList<>();
		List<String> record = new ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		// Whether the current cell exists, even if it is empty (after a separator or a quote).
		boolean inCell = false;
		int line = 1;
		int quoteLine = 0;
		for (int n = 0, length = text.length(); n < length; n++) {
			char ch = text.charAt(n);
			if (quoted) {
				if (ch == quote) {
					if (n + 1 < length && text.charAt(n + 1) == quote) {
						cell.append(quote);
						n++;
					} else {
						quoted = false;
					}
				} else {
					if (ch == '\n') {
						line++;
					}
					cell.append(ch);
				}
			} else if (ch == quote) {
				quoted = true;
				inCell = true;
				quoteLine = line;
			} else if (ch == separator) {
				record.add(cell.toString());
				cell.setLength(0);
				inCell = true;
			} else if (ch == '\n' || ch == '\r') {
				if (ch == '\r' && n + 1 < length && text.charAt(n + 1) == '\n') {
					n++;
				}
				if (inCell || cell.length() > 0) {
					record.add(cell.toString());
					cell.setLength(0);
				}
				records.add(List.copyOf(record));
				record.clear();
				inCell = false;
				line++;
			} else {
				cell.append(ch);
			}
		}
		if (quoted) {
			throw new ParseBlockException("Quoted cell starting in line " + quoteLine + " is not closed");
		}
		if (inCell || cell.length() > 0) {
			record.add(cell.toString());
		}
		if (!record.isEmpty()) {
			records.add(List.copyOf(record));
		}
		return new CsvText(List.copyOf(records));
	}

	/**
	 * The records of the text in the order of the lines, each with its cells as written (not
	 * trimmed). An empty line is an empty record.
	 */
	public List<List<String>> records() {
		return _records;
	}

	/**
	 * Reads the key/value records of a text: the first cell of a record is the key, the other cells
	 * are its values. A record of one cell of the form <code>key: value</code> is split at the first
	 * colon; other records of one cell are keys without value.
	 *
	 * @param tableColumns
	 *        If not <code>null</code>, only the records before the {@link #table(Collection) table}
	 *        with these columns are read.
	 * @return The trimmed values by the trimmed key, in the order of the text. The first record of
	 *         a key wins.
	 * @throws ParseBlockException
	 *         If table columns are given and there is no such table.
	 */
	public Map<String, List<String>> fields(Collection<String> tableColumns) {
		int end = tableColumns == null ? _records.size() : headerIndex(tableColumns);
		Map<String, List<String>> result = new LinkedHashMap<>();
		for (List<String> record : _records.subList(0, end)) {
			if (record.isEmpty()) {
				continue;
			}
			String key = record.get(0).strip();
			List<String> values = new ArrayList<>();
			int colon = key.indexOf(':');
			if (record.size() == 1 && colon > 0) {
				values.add(key.substring(colon + 1).strip());
				key = key.substring(0, colon).strip();
			} else {
				for (String value : record.subList(1, record.size())) {
					values.add(value.strip());
				}
			}
			if (!key.isEmpty()) {
				result.putIfAbsent(key, List.copyOf(values));
			}
		}
		return result;
	}

	/**
	 * Whether the text has a {@link #table(Collection) table} with the given columns: a record
	 * containing all of them.
	 *
	 * @param columns
	 *        Names of columns of the table, at least one.
	 */
	public boolean hasTable(Collection<String> columns) {
		return findHeaderIndex(columns) >= 0;
	}

	/**
	 * Reads the table of a text: the first record containing all given columns is the header row,
	 * each record after it that has a non-blank cell is a row.
	 *
	 * @param columns
	 *        Names of columns of the table, at least one. The table may have more columns.
	 * @return The rows in the order of the text, each with its trimmed cells by the trimmed name of
	 *         the column. If several columns have the same name, the second one is named
	 *         <code>name#2</code>, and so on.
	 * @throws ParseBlockException
	 *         If there is no header row, or a row has not as many cells as the header row.
	 */
	public List<Map<String, String>> table(Collection<String> columns) {
		int headerIndex = headerIndex(columns);
		List<String> names = new ArrayList<>();
		for (String cell : _records.get(headerIndex)) {
			String name = cell.strip();
			String unique = name;
			for (int n = 2; names.contains(unique); n++) {
				unique = name + "#" + n;
			}
			names.add(unique);
		}

		List<Map<String, String>> rows = new ArrayList<>();
		for (int index = headerIndex + 1; index < _records.size(); index++) {
			List<String> record = _records.get(index);
			if (record.stream().allMatch(String::isBlank)) {
				// An empty line, also one padded with separators as a spreadsheet writes it.
				continue;
			}
			if (record.size() != names.size()) {
				throw new ParseBlockException("Table row " + (rows.size() + 1) + " has " + record.size()
					+ " cell(s), the header row has " + names.size() + ": " + names);
			}
			Map<String, String> row = new LinkedHashMap<>();
			for (int n = 0; n < names.size(); n++) {
				row.put(names.get(n), record.get(n).strip());
			}
			rows.add(row);
		}
		return rows;
	}

	private int headerIndex(Collection<String> columns) {
		int index = findHeaderIndex(columns);
		if (index < 0) {
			throw ParseBlockException.missing("Table header not found: no line has the columns " + columns);
		}
		return index;
	}

	private int findHeaderIndex(Collection<String> columns) {
		if (columns.isEmpty()) {
			throw new ParseBlockException("No columns given to find the header row of the table");
		}
		for (int index = 0; index < _records.size(); index++) {
			List<String> cells = _records.get(index).stream().map(String::strip).toList();
			if (cells.containsAll(columns)) {
				return index;
			}
		}
		return -1;
	}
}
