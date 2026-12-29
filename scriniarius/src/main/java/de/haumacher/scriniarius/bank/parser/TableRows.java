/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;

/**
 * Block reading the rows of a table printed in a region of a page.
 *
 * <p>
 * The columns are given by their left edges, typically computed from the anchors of the header
 * row: a column reaches from its left edge to the left edge of the next column, the last one to the
 * right edge of the region. A text run belongs to the column its center lies in; runs left of the
 * first column are not part of the table.
 * </p>
 *
 * <p>
 * The rows are the lines of the region. In a table whose rows span several lines, a row starts with
 * each line that has a cell in the key column; the lines below it without such a cell continue the
 * row.
 * </p>
 */
public final class TableRows {

	private record Column(String name, double left) {
		// Pure data.
	}

	private TableRows() {
		// Static functions only.
	}

	/**
	 * Reads the rows of a table.
	 *
	 * @param region
	 *        The region with the rows, without the header row.
	 * @param columnEdges
	 *        The left edge of each column by its name.
	 * @param keyColumn
	 *        The name of the column whose cells start a row, <code>null</code> if each line is a
	 *        row.
	 * @return The rows from top to bottom, each with the texts of its non-empty cells by the name
	 *         of the column, in the order of the columns. The runs of a line are joined by a space,
	 *         the lines of a cell by a newline. A row without text in a column has no entry for it.
	 * @throws ParseBlockException
	 *         If no column is given, the key column is none of the columns, or a line above the
	 *         first row of a table with key column has text.
	 */
	public static List<Map<String, String>> rows(PageRegion region, Map<String, ? extends Number> columnEdges,
			String keyColumn) {
		return rows(region, columnEdges, keyColumn, " ");
	}

	/**
	 * Reads the rows of a table, joining the runs of a line of a cell by the given separator.
	 *
	 * <p>
	 * With a separator that does not occur in the document (a tab), the runs of a line stay apart in
	 * the text of the cell: for a cell whose line consists of parts printed as separate runs, such as
	 * a label in another font followed by a value.
	 * </p>
	 *
	 * @param region
	 *        The region with the rows, without the header row.
	 * @param columnEdges
	 *        The left edge of each column by its name.
	 * @param keyColumn
	 *        The name of the column whose cells start a row, <code>null</code> if each line is a
	 *        row.
	 * @param runSeparator
	 *        The text between the runs of a line of a cell.
	 * @return The rows as {@link #rows(PageRegion, Map, String)} returns them, the lines of a cell
	 *         joined by a newline.
	 * @throws ParseBlockException
	 *         See {@link #rows(PageRegion, Map, String)}; or if the separator is empty or contains a
	 *         line break.
	 */
	public static List<Map<String, String>> rows(PageRegion region, Map<String, ? extends Number> columnEdges,
			String keyColumn, String runSeparator) {
		return rows(region, columnEdges, keyColumn, runSeparator, List.of());
	}

	/**
	 * Reads the rows of a table in which some columns are printed left-aligned with texts that may
	 * reach into the next column.
	 *
	 * <p>
	 * A run that starts in a left-aligned column belongs to that column, wherever its center lies:
	 * a long text that starts in a narrow column is a cell of that column, not of the one its
	 * center happens to lie in. All other runs belong to the column their center lies in, as a
	 * right-aligned number does.
	 * </p>
	 *
	 * @param region
	 *        The region with the rows, without the header row.
	 * @param columnEdges
	 *        The left edge of each column by its name.
	 * @param keyColumn
	 *        The name of the column whose cells start a row, <code>null</code> if each line is a
	 *        row.
	 * @param runSeparator
	 *        The text between the runs of a line of a cell.
	 * @param leftAligned
	 *        The names of the left-aligned columns.
	 * @return The rows as {@link #rows(PageRegion, Map, String, String)} returns them.
	 * @throws ParseBlockException
	 *         See {@link #rows(PageRegion, Map, String, String)}; or if a left-aligned column is
	 *         none of the columns.
	 */
	public static List<Map<String, String>> rows(PageRegion region, Map<String, ? extends Number> columnEdges,
			String keyColumn, String runSeparator, Collection<String> leftAligned) {
		for (String name : leftAligned) {
			if (!columnEdges.containsKey(name)) {
				throw new ParseBlockException(
					"The left-aligned column '" + name + "' is none of the table columns " + columnEdges.keySet());
			}
		}
		if (runSeparator == null || runSeparator.isEmpty() || runSeparator.indexOf('\n') >= 0
			|| runSeparator.indexOf('\r') >= 0) {
			throw new ParseBlockException("The separator of the runs of a line is a text without line break");
		}
		if (columnEdges.isEmpty()) {
			throw new ParseBlockException("No columns given for the table");
		}
		if (keyColumn != null && !columnEdges.containsKey(keyColumn)) {
			throw new ParseBlockException(
				"The key column '" + keyColumn + "' is none of the table columns " + columnEdges.keySet());
		}
		List<Column> columns = new ArrayList<>();
		for (Map.Entry<String, ? extends Number> entry : columnEdges.entrySet()) {
			if (entry.getValue() == null) {
				throw new ParseBlockException("No left edge for the table column '" + entry.getKey() + "'");
			}
			columns.add(new Column(entry.getKey(), entry.getValue().doubleValue()));
		}
		columns.sort(Comparator.comparingDouble(Column::left));

		List<Map<String, String>> rows = new ArrayList<>();
		Map<String, String> current = null;
		for (List<TextRun> line : region.page().linesInRegion(region.area())) {
			Map<String, String> cells = cells(columns, line, runSeparator, leftAligned);
			if (cells.isEmpty()) {
				continue;
			}
			if (keyColumn == null || cells.containsKey(keyColumn)) {
				current = cells;
				rows.add(current);
			} else if (current == null) {
				throw new ParseBlockException("Table line above the first row with a cell in the column '"
					+ keyColumn + "': '" + String.join(" ", cells.values()) + "'");
			} else {
				for (Map.Entry<String, String> cell : cells.entrySet()) {
					current.merge(cell.getKey(), cell.getValue(), (before, more) -> before + "\n" + more);
				}
			}
		}

		// The cells in the order of the columns, whatever line filled them first.
		List<Map<String, String>> ordered = new ArrayList<>();
		for (Map<String, String> row : rows) {
			Map<String, String> sorted = new LinkedHashMap<>();
			for (Column column : columns) {
				String text = row.get(column.name());
				if (text != null) {
					sorted.put(column.name(), text);
				}
			}
			ordered.add(sorted);
		}
		return ordered;
	}

	/**
	 * Merges rows that are parts of one row: a row with a value in the key column starts a row, the
	 * rows without one below it continue that row. For rows read line by line and from several pages,
	 * after the lines that are no part of the table were removed.
	 *
	 * @param rows
	 *        The rows in their order, each with its values by column.
	 * @param keyColumn
	 *        The name of the column whose values start a row. A row has no value in it, if it has
	 *        no entry, <code>null</code> or a blank text.
	 * @return The merged rows. The texts of a column are joined by a newline; of a value that is no
	 *         text (a page number added by the script), the first one is kept. Rows before the first
	 *         row with a value in the key column are merged to one row without such a value.
	 */
	public static List<Map<String, Object>> merge(List<? extends Map<?, ?>> rows, String keyColumn) {
		List<Map<String, Object>> result = new ArrayList<>();
		Map<String, Object> current = null;
		for (Map<?, ?> row : rows) {
			if (current == null || !blank(row.get(keyColumn))) {
				current = new LinkedHashMap<>();
				result.add(current);
			}
			for (Map.Entry<?, ?> entry : row.entrySet()) {
				String name = String.valueOf(entry.getKey());
				Object value = entry.getValue();
				Object before = current.get(name);
				if (blank(before)) {
					current.put(name, value);
				} else if (before instanceof String text && value instanceof String more && !more.isBlank()) {
					current.put(name, text + "\n" + more);
				}
			}
		}
		return result;
	}

	private static boolean blank(Object value) {
		return value == null || (value instanceof String text && text.isBlank());
	}

	private static Map<String, String> cells(List<Column> columns, List<TextRun> line, String runSeparator,
			Collection<String> leftAligned) {
		Map<String, String> cells = new LinkedHashMap<>();
		for (TextRun run : line) {
			String text = run.text().strip();
			if (text.isEmpty()) {
				continue;
			}
			double center = run.x() + run.w() / 2;
			Column column = null;
			Column start = null;
			for (Column candidate : columns) {
				if (candidate.left() <= center) {
					column = candidate;
				}
				if (candidate.left() <= run.x()) {
					start = candidate;
				}
			}
			if (start != null && leftAligned.contains(start.name())) {
				column = start;
			}
			if (column != null) {
				cells.merge(column.name(), text, (before, more) -> before + runSeparator + more);
			}
		}
		return cells;
	}
}
