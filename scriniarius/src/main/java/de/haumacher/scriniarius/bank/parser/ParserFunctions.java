/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.ValueParsers.BankAmount;
import de.haumacher.scriniarius.bank.parser.ValueParsers.IsinWkn;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Money;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Quantity;

/**
 * The parser blocks as TL-Script functions.
 *
 * <p>
 * Every public static method is the TL-Script function <code>bank</code> + its capitalized name
 * (<code>bankAnchor</code>, <code>bankRegion</code>, ...). A parser script (see
 * <code>WEB-INF/parsers/README.md</code>) composes these functions; it receives the
 * {@link DocumentText} of the document as its argument.
 * </p>
 *
 * <p>
 * All functions only read their arguments: none creates or changes an object, and each is declared
 * {@link SideEffectFree}. {@link DocumentParser} accepts a script only if it calls nothing but these
 * functions and an allowed set of pure built-in functions.
 * </p>
 *
 * <p>
 * A function that does not find what it is asked for (an anchor, a field, a number in a text) fails
 * with a {@link ParseBlockException}: the document does not fit the script. Only the functions with
 * <code>Find</code> in their name return <code>null</code> instead, for the optional parts of a
 * layout.
 * </p>
 */
@ScriptPrefix(ParserFunctions.PREFIX)
public class ParserFunctions extends TLScriptFunctions {

	/**
	 * The common prefix of the names of all parser functions.
	 */
	public static final String PREFIX = "bank";

	/**
	 * The entry {@link #keyRows(List, List, String)} adds to a row.
	 */
	public static final String ROW_KEY = "rowKey";

	/** The entry {@link #numberRows(List, Boolean)} adds to a row. */
	public static final String ROW_NUMBER = "rowNumber";

	/** Behind the kind of a charge: it is paid to the customer. */
	private static final String RECEIVED = "received";

	/**
	 * The number of pages of a document.
	 *
	 * @param doc
	 *        The document.
	 */
	@SideEffectFree
	public static double pageCount(@Mandatory DocumentText doc) {
		// A number of TL-Script is a double.
		return doc.pages().size();
	}

	/**
	 * All pages of a document, to read a table that continues on the following pages.
	 *
	 * @param doc
	 *        The document.
	 */
	@SideEffectFree
	public static List<PageText> pages(@Mandatory DocumentText doc) {
		return doc.pages();
	}

	/**
	 * A page of a document.
	 *
	 * @param doc
	 *        The document.
	 * @param index
	 *        The zero-based index of the page.
	 */
	@SideEffectFree
	public static PageText page(@Mandatory DocumentText doc, int index) {
		return doc.page(index);
	}

	/**
	 * The width of a page in points.
	 *
	 * @param page
	 *        The page.
	 */
	@SideEffectFree
	public static double pageWidth(@Mandatory PageText page) {
		return page.width();
	}

	/**
	 * The height of a page in points.
	 *
	 * @param page
	 *        The page.
	 */
	@SideEffectFree
	public static double pageHeight(@Mandatory PageText page) {
		return page.height();
	}

	/**
	 * The first text run of a page with exactly the given text. Fails if there is none.
	 *
	 * @param container
	 *        The page.
	 * @param text
	 *        The text of the run.
	 * @param after
	 *        If given, only runs below this anchor are considered.
	 */
	@SideEffectFree
	public static TextRun anchor(@Mandatory Object container, @Mandatory String text, TextRun after) {
		PageText page = pageOf(container);
		TextRun result = findAnchor(page, text, after);
		if (result == null) {
			throw ParseBlockException.missing("Anchor not found: '" + text + "'" + below(after));
		}
		return result;
	}

	/**
	 * The first text run of a page with exactly the given text, <code>null</code> if there is none.
	 *
	 * @param container
	 *        The page.
	 * @param text
	 *        The text of the run.
	 * @param after
	 *        If given, only runs below this anchor are considered.
	 */
	@SideEffectFree
	public static TextRun findAnchor(@Mandatory Object container, @Mandatory String text, TextRun after) {
		PageText page = pageOf(container);
		return find(page, after, text::equals);
	}

	/**
	 * The first text run of a page whose text starts with the given prefix. Fails if there is none.
	 *
	 * @param container
	 *        The page.
	 * @param prefix
	 *        The start of the text of the run.
	 * @param after
	 *        If given, only runs below this anchor are considered.
	 */
	@SideEffectFree
	public static TextRun anchorPrefix(@Mandatory Object container, @Mandatory String prefix, TextRun after) {
		PageText page = pageOf(container);
		TextRun result = find(page, after, text -> text.startsWith(prefix));
		if (result == null) {
			throw ParseBlockException.missing("Anchor not found: text starting with '" + prefix + "'" + below(after));
		}
		return result;
	}

	/**
	 * The first text run of a page whose text starts with the given prefix, <code>null</code> if
	 * there is none.
	 *
	 * @param container
	 *        The page.
	 * @param prefix
	 *        The start of the text of the run.
	 * @param after
	 *        If given, only runs below this anchor are considered.
	 */
	@SideEffectFree
	public static TextRun findAnchorPrefix(@Mandatory Object container, @Mandatory String prefix, TextRun after) {
		PageText page = pageOf(container);
		return find(page, after, text -> text.startsWith(prefix));
	}

	private static TextRun find(PageText page, TextRun after, java.util.function.Predicate<String> pred) {
		return (after == null ? page.findFirst(pred) : page.findFirstAfter(after.y(), pred)).orElse(null);
	}

	private static String below(TextRun after) {
		return after == null ? "" : " below '" + after.text() + "'";
	}

	/**
	 * The left edge of a text run.
	 *
	 * @param run
	 *        The run, e.g. an anchor.
	 */
	@SideEffectFree
	public static double left(@Mandatory TextRun run) {
		return run.x();
	}

	/**
	 * The right edge of a text run.
	 *
	 * @param run
	 *        The run, e.g. an anchor.
	 */
	@SideEffectFree
	public static double right(@Mandatory TextRun run) {
		return run.right();
	}

	/**
	 * The upper edge of a text run (the vertical position PDFBox reports for it).
	 *
	 * @param run
	 *        The run, e.g. an anchor.
	 */
	@SideEffectFree
	public static double top(@Mandatory TextRun run) {
		return run.y();
	}

	/**
	 * The lower edge of a text run.
	 *
	 * @param run
	 *        The run, e.g. an anchor.
	 */
	@SideEffectFree
	public static double bottom(@Mandatory TextRun run) {
		return run.bottom();
	}

	/**
	 * A rectangular region of a page. An edge that is not given is the edge of the page.
	 *
	 * @param container
	 *        The page.
	 * @param left
	 *        The left edge.
	 * @param top
	 *        The upper edge.
	 * @param right
	 *        The right edge.
	 * @param bottom
	 *        The lower edge.
	 */
	@SideEffectFree
	public static PageRegion region(@Mandatory Object container, Double left, Double top, Double right,
			Double bottom) {
		PageText page = pageOf(container);
		return PageRegion.of(page, left, top, right, bottom);
	}

	/**
	 * The column of a region between two horizontal positions: the region narrowed to the given
	 * edges.
	 *
	 * @param area
	 *        The region.
	 * @param left
	 *        The left edge of the column; the one of the region if not given.
	 * @param right
	 *        The right edge of the column; the one of the region if not given.
	 */
	@SideEffectFree
	public static PageRegion column(@Mandatory Object area, Double left, Double right) {
		PageRegion region = regionOf(area);
		return region.column(left, right);
	}

	/**
	 * The text of a region or a page: the runs on one line joined by a space, the lines separated by
	 * a newline; of a text run (an anchor) its own text.
	 *
	 * @param area
	 *        The region.
	 */
	@SideEffectFree
	public static String text(@Mandatory Object area) {
		if (area instanceof TextRun run) {
			return run.text();
		}
		PageRegion region = regionOf(area);
		return region.text();
	}

	/**
	 * The rows of a table printed in a region. The columns are given by their left edges; a text run
	 * belongs to the column its center lies in.
	 *
	 * @param area
	 *        The region with the rows of the table, without its header row.
	 * @param columns
	 *        Dictionary with the left edge of each column by a name for it, e.g.
	 *        <code>{"date": $dateHeader.bankLeft() - 2, "amount": $amountHeader.bankLeft() - 40}</code>.
	 *        A column ends where the next one starts, the last one at the right edge of the region.
	 * @param key
	 *        The name of the column whose cells start a row, for a table whose rows span several
	 *        lines: the lines without a cell in this column continue the row above. If not given,
	 *        each line is a row.
	 * @param separator
	 *        The text between the runs of a line of a cell; a space if not given. With a text that
	 *        does not occur in the document (a tab), the runs of a line stay apart: for a cell whose
	 *        line consists of parts printed as separate runs, such as a label in another font
	 *        followed by a value.
	 * @param leftAligned
	 *        The names of the columns that are printed left-aligned with texts that may reach into
	 *        the next column: a run that starts in such a column belongs to it, wherever its center
	 *        lies. Without it, a long text starting in a narrow column would be a cell of the column
	 *        next to it.
	 * @return The rows as dictionaries from the name of the column to the text of the cell (the runs
	 *         of a line joined by the separator, the lines of a cell by a newline). An empty cell has
	 *         no entry.
	 */
	@SideEffectFree
	public static List<Map<String, String>> table(@Mandatory Object area, @Mandatory Map<?, ?> columns,
			String key, String separator, List<String> leftAligned) {
		PageRegion region = regionOf(area);
		Map<String, Number> edges = new LinkedHashMap<>();
		for (Map.Entry<?, ?> entry : columns.entrySet()) {
			if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof Number)) {
				throw new ParseBlockException("Table columns are given as dictionary from a name to a left edge, found "
					+ entry.getKey() + ": " + entry.getValue());
			}
			edges.put((String) entry.getKey(), (Number) entry.getValue());
		}
		return TableRows.rows(region, edges, key, separator == null || separator.isEmpty() ? " " : separator,
			leftAligned == null ? List.of() : leftAligned);
	}

	/**
	 * A table read by the roles of its columns, over all pages: no position and no exact header text
	 * is needed. The columns are found by the usual texts of their headers; the columns of a table of
	 * holdings with unknown headers are found by its content (an ISIN per row, and quantity * price =
	 * value in the same three columns). An ambiguous table is refused.
	 *
	 * @param regions
	 *        The pages of the document (<code>$doc.bankPages()</code>), or a list of regions, if the
	 *        table is to be searched in a part of them.
	 * @param roles
	 *        Dictionary from the role of each column to a list of header texts in addition to the
	 *        usual ones, e.g. <code>{"quantity": [], "security": [], "price": [], "value": []}</code>.
	 *        Roles: <code>date</code>, <code>text</code>, <code>counterparty</code>,
	 *        <code>security</code>, <code>quantity</code>, <code>price</code>, <code>value</code>,
	 *        <code>balance</code>. The first one starts a
	 *        row: a line without a cell in it continues the row above, also across a page break.
	 * @return Dictionary with <code>rows</code> (dictionaries from the role to the text of the cell, its
	 *         lines separated by a newline; an empty cell has no entry), <code>total</code> (the
	 *         printed text of the sum of the column <code>value</code> below the table, nothing if
	 *         none is printed) and <code>byContent</code> (whether the headers were unknown).
	 */
	@SideEffectFree
	public static Map<String, Object> roleTable(@Mandatory List<?> regions, @Mandatory Map<?, ?> roles) {
		List<PageRegion> parts = new ArrayList<>();
		for (Object region : regions) {
			parts.add(regionOf(region));
		}
		Map<RoleTable.Role, List<String>> columns = new LinkedHashMap<>();
		for (Map.Entry<?, ?> entry : roles.entrySet()) {
			RoleTable.Role role;
			try {
				role = RoleTable.Role.valueOf(String.valueOf(entry.getKey()));
			} catch (IllegalArgumentException ex) {
				throw new ParseBlockException("Unknown role of a column: '" + entry.getKey() + "', expected one of "
					+ Arrays.toString(RoleTable.Role.values()), ex);
			}
			columns.put(role, entry.getValue() == null ? List.of() : labelTexts(entry.getValue()));
		}
		RoleTable.Table table = RoleTable.read(parts, columns);
		return dict("rows", table.rows(), "total", table.total(), "byContent", Boolean.valueOf(table.byContent()));
	}

	/**
	 * Merges rows that are parts of one row: a row with a value in the key column starts a row, the
	 * rows without one below it continue it. For a table read line by line
	 * ({@link #table(Object, Map, String, String)} without key) from several pages, after the
	 * script removed the lines that are no part of a row (carry-overs at a page break).
	 *
	 * @param rows
	 *        The rows in their order, dictionaries from the name of a column to its value.
	 * @param key
	 *        The name of the column whose values start a row.
	 * @return The merged rows: the texts of a column joined by a newline; of a value that is no text
	 *         (e.g. a page number added by the script) the first one. The rows before the first row
	 *         with a value in the key column are merged to one row without such a value.
	 */
	@SideEffectFree
	public static List<Map<String, Object>> mergeRows(@Mandatory List<?> rows, @Mandatory String key) {
		List<Map<?, ?>> maps = new ArrayList<>();
		for (Object row : rows) {
			if (!(row instanceof Map<?, ?> map)) {
				throw new ParseBlockException("Rows are dictionaries, found " + row);
			}
			maps.add(map);
		}
		return TableRows.merge(maps, key);
	}

	/**
	 * All occurrences of labels in a region, found tolerant of the way they are printed: upper and
	 * lower case, the amount of white space and a colon behind the label do not matter; a label may
	 * be printed word by word in several runs of a line, or be the start of a run that goes on with
	 * the value.
	 *
	 * @param area
	 *        The region, e.g. a whole page: <code>$page.bankRegion()</code>.
	 * @param labels
	 *        The text of the label, or a list of texts that are alternatives for the same thing.
	 * @return The occurrences from top to bottom and left to right, each as a run covering the label,
	 *         for {@link #left(TextRun)}, {@link #top(TextRun)}, ...
	 */
	@SideEffectFree
	public static List<TextRun> labels(@Mandatory Object area, @Mandatory Object labels) {
		PageRegion region = regionOf(area);
		return Labels.all(region, labelTexts(labels));
	}

	/**
	 * The first occurrence of one of the given labels in a region, see
	 * {@link #labels(Object, Object)}. Fails if there is none.
	 *
	 * @param area
	 *        The region.
	 * @param labels
	 *        The text of the label, or a list of alternatives.
	 */
	@SideEffectFree
	public static TextRun label(@Mandatory Object area, @Mandatory Object labels) {
		PageRegion region = regionOf(area);
		TextRun result = findLabel(region, labels);
		if (result == null) {
			throw ParseBlockException.missing("Label not found: '" + String.join("' / '", labelTexts(labels)) + "'");
		}
		return result;
	}

	/**
	 * The first occurrence of one of the given labels in a region, see
	 * {@link #labels(Object, Object)}; <code>null</code> if there is none.
	 *
	 * @param area
	 *        The region.
	 * @param labels
	 *        The text of the label, or a list of alternatives.
	 */
	@SideEffectFree
	public static TextRun findLabel(@Mandatory Object area, @Mandatory Object labels) {
		PageRegion region = regionOf(area);
		List<TextRun> found = Labels.all(region, labelTexts(labels));
		return found.isEmpty() ? null : found.get(0);
	}

	/**
	 * The value printed behind a label on the same line: the text that follows the label in its own
	 * run, or else the next run to the right with the words belonging to it. It ends at the next wide
	 * gap, so a second label on the line is no part of it.
	 *
	 * @param area
	 *        The page or region to search the label in.
	 * @param labels
	 *        The text of the label, or a list of alternatives.
	 * @return The text of the value. Fails if there is no such label or nothing behind it.
	 */
	@SideEffectFree
	public static String value(@Mandatory Object area, @Mandatory Object labels) {
		PageRegion region = regionOf(area);
		TextRun found = label(region, labels);
		for (List<TextRun> line : region.page().linesInRegion(region.area())) {
			StringBuilder value = new StringBuilder();
			float end = 0;
			for (TextRun run : line) {
				if (run.text().isBlank()) {
					continue;
				}
				String text = run.text().strip();
				if (value.isEmpty()) {
					boolean inLabel = run.x() < found.right() - 1;
					if (Math.abs(run.y() - found.y()) >= Math.max(1, found.h()) / 2 || run.right() < found.x()) {
						continue;
					}
					if (inLabel) {
						// The label may be the start of the run with the value.
						if (run.x() > found.x() - 1 && text.startsWith(found.text()) && run.right() > found.right() + 1) {
							value.append(text.substring(found.text().length()).replaceFirst("^[\\s:]+", ""));
						}
					} else {
						value.append(text.replaceFirst("^:\\s*", ""));
					}
					end = run.right();
				} else if (run.x() - end < 1.5f * run.h()) {
					value.append(' ').append(text);
					end = run.right();
				} else {
					break;
				}
			}
			if (!value.isEmpty()) {
				return value.toString();
			}
		}
		throw new ParseBlockException("There is no value behind the label", found.text());
	}

	/**
	 * The first run of a region printed smaller than the given glyph height, <code>null</code> if
	 * there is none: the start of the small print (a footer) below a table that has no line marking
	 * its end.
	 *
	 * @param area
	 *        The region, e.g. the part of a page below the header row of a table.
	 * @param height
	 *        The glyph height below which a run is small print, e.g. 0.8 times the height of a
	 *        header of the table: <code>($header.bankBottom() - $header.bankTop()) * 0.8</code>.
	 */
	@SideEffectFree
	public static TextRun findSmallRun(@Mandatory Object area, double height) {
		PageRegion region = regionOf(area);
		for (List<TextRun> line : region.page().linesInRegion(region.area())) {
			for (TextRun run : line) {
				if (!run.text().isBlank() && run.h() < height) {
					return run;
				}
			}
		}
		return null;
	}

	/** The page a block works on: a page, or the one of a region. */
	private static PageText pageOf(Object container) {
		return container instanceof PageRegion region ? region.page() : regionOf(container).page();
	}

	/** The region a block works on: a region, or a whole page. */
	private static PageRegion regionOf(Object area) {
		if (area instanceof PageRegion region) {
			return region;
		}
		if (area instanceof PageText page) {
			return PageRegion.of(page, null, null, null, null);
		}
		throw new ParseBlockException("A region or a page is expected, found "
			+ (area instanceof TextRun run ? "the text run '" + run.text()
				+ "': use a region around it, or bankValue for the value behind a label" : area));
	}

	private static List<String> labelTexts(Object labels) {
		List<String> result = new ArrayList<>();
		if (labels instanceof Collection<?> collection) {
			for (Object label : collection) {
				result.add(String.valueOf(label));
			}
		} else {
			result.add(String.valueOf(labels));
		}
		return result;
	}

	/**
	 * A value that must be present. Fails naming what is missing, if the value is nothing, an empty
	 * text or an empty list: for a document that lacks something the result cannot do without, when
	 * no single anchor or field stands for it.
	 *
	 * @param value
	 *        The value.
	 * @param description
	 *        What the value is, for the message of the failure.
	 * @return The value.
	 */
	@SideEffectFree
	public static Object require(Object value, @Mandatory String description) {
		if (value == null || (value instanceof String text && text.isBlank())
			|| (value instanceof Collection<?> collection && collection.isEmpty())) {
			throw ParseBlockException.missing("Not found: " + description);
		}
		return value;
	}

	/**
	 * Reads a text file of separated values (CSV).
	 *
	 * @param doc
	 *        The document, a text file.
	 * @param charset
	 *        The charset the bank writes the file in, e.g. <code>ISO-8859-15</code> or
	 *        <code>UTF-8</code>. A file that is no text in this charset fails.
	 * @param separator
	 *        The character between the cells of a line, e.g. <code>;</code>.
	 * @param quote
	 *        The character that may enclose a cell; the double quote if not given. A quoted cell may
	 *        contain the separator, line breaks and the quote (written twice).
	 * @return The file as value for {@link #csvFields(CsvText, List)} and
	 *         {@link #csvTable(CsvText, List)}.
	 */
	@SideEffectFree
	public static CsvText csv(@Mandatory DocumentText doc, @Mandatory String charset, @Mandatory String separator,
			String quote) {
		return CsvText.parse(doc.text(charset), character(separator, "separator"),
			quote == null ? '"' : character(quote, "quote"));
	}

	private static char character(String text, String what) {
		if (text.length() != 1) {
			throw new ParseBlockException("One character expected as " + what + ": '" + text + "'");
		}
		return text.charAt(0);
	}

	/**
	 * Reads a text file of separated values (CSV) that is written in one of several ways and has one
	 * of several layouts: the first of the given readings (charset and separator) in which the file
	 * is text and has the header row of one of the given layouts.
	 *
	 * <p>
	 * The header row decides, not a guess from the content: a file read with the wrong separator or
	 * charset has no line with the columns of a layout.
	 * </p>
	 *
	 * @param doc
	 *        The document, a text file.
	 * @param readings
	 *        The ways the file may be written, in the order they are tried: dictionaries with the
	 *        entries <code>charset</code> and <code>separator</code>, see
	 *        {@link #csv(DocumentText, String, String, String)}. A reading in whose charset the file
	 *        is no text is skipped.
	 * @param layouts
	 *        The layouts the file may have: dictionary from the name of a layout to the names of
	 *        columns of the header row of its table. The layouts are tried in the order given; they
	 *        should exclude each other.
	 * @param quote
	 *        The character that may enclose a cell; the double quote if not given.
	 * @return Dictionary with the file as <code>csv</code> (the value for
	 *         {@link #csvFields(CsvText, List)} and {@link #csvTable(CsvText, List)}), the name of
	 *         its <code>layout</code>, and the <code>charset</code> and <code>separator</code> it is
	 *         read with. Fails naming the layouts, if the file has none of them in any reading.
	 */
	@SideEffectFree
	public static Map<String, Object> csvLayout(@Mandatory DocumentText doc, @Mandatory List<?> readings,
			@Mandatory Map<?, ?> layouts, String quote) {
		if (readings.isEmpty() || layouts.isEmpty()) {
			throw new ParseBlockException("No readings or no layouts given to read the file");
		}
		char quoteChar = quote == null ? '"' : character(quote, "quote");
		List<String> tried = new ArrayList<>();
		for (Object reading : readings) {
			if (!(reading instanceof Map<?, ?> map) || !(map.get("charset") instanceof String charset)
				|| !(map.get("separator") instanceof String separator)) {
				throw new ParseBlockException(
					"A reading is a dictionary with the texts 'charset' and 'separator', found " + reading);
			}
			char separatorChar = character(separator, "separator");
			String text = doc.findText(charset);
			String description = charset + " separated by "
				+ (separatorChar == '\t' ? "tab" : "'" + separator + "'");
			if (text == null) {
				tried.add(description + " (no text in this charset)");
				continue;
			}
			tried.add(description);
			CsvText csv = CsvText.parse(text, separatorChar, quoteChar);
			for (Map.Entry<?, ?> layout : layouts.entrySet()) {
				if (csv.hasTable(columnNames(layout.getValue()))) {
					return dict("csv", csv, "layout", String.valueOf(layout.getKey()), "charset", charset,
						"separator", separator);
				}
			}
		}
		StringBuilder message = new StringBuilder("Table header not found: no line has the columns of one of the layouts");
		String delimiter = " ";
		for (Map.Entry<?, ?> layout : layouts.entrySet()) {
			message.append(delimiter).append('\'').append(layout.getKey()).append("' ")
				.append(columnNames(layout.getValue()));
			delimiter = ", ";
		}
		message.append("; read as ").append(String.join(", ", tried));
		throw ParseBlockException.missing(message.toString());
	}

	/**
	 * Reads a text file of separated values (CSV) of one of several layouts, finding out by itself
	 * how the file is written: the charset from the content (UTF-8 if the file is valid UTF-8, with
	 * or without byte order mark; the fallback charset otherwise) and the separator from the header
	 * row (the first of the given separators with which a line has all columns of a layout).
	 *
	 * @param doc
	 *        The document, a text file.
	 * @param layouts
	 *        The layouts the file may have: dictionary from the name of a layout to the names of
	 *        columns of the header row of its table, see
	 *        {@link #csvLayout(DocumentText, List, Map, String)}.
	 * @param separators
	 *        The characters that may separate the cells, in the order they are tried; semicolon, tab
	 *        and comma if not given.
	 * @param fallbackCharset
	 *        The charset of a file that is no valid UTF-8; <code>ISO-8859-15</code> if not given.
	 * @param quote
	 *        The character that may enclose a cell; the double quote if not given.
	 * @return Dictionary with the entries of {@link #csvLayout(DocumentText, List, Map, String)}:
	 *         <code>csv</code>, <code>layout</code>, <code>charset</code>, <code>separator</code>.
	 *         Fails naming the layouts, if the file has none of them with any separator.
	 */
	@SideEffectFree
	public static Map<String, Object> csvDetect(@Mandatory DocumentText doc, @Mandatory Map<?, ?> layouts,
			List<String> separators, String fallbackCharset, String quote) {
		if (layouts.isEmpty()) {
			throw new ParseBlockException("No layouts given to read the file");
		}
		char quoteChar = quote == null || quote.isEmpty() ? '"' : character(quote, "quote");
		List<String> candidates = separators == null || separators.isEmpty() ? List.of(";", "\t", ",") : separators;
		String charset = "UTF-8";
		String text = doc.findText(charset);
		if (text == null) {
			charset = fallbackCharset == null || fallbackCharset.isEmpty() ? "ISO-8859-15" : fallbackCharset;
			text = doc.text(charset);
		}
		List<String> tried = new ArrayList<>();
		for (String separator : candidates) {
			char separatorChar = character(separator, "separator");
			tried.add(separatorChar == '\t' ? "tab" : "'" + separator + "'");
			CsvText csv = CsvText.parse(text, separatorChar, quoteChar);
			for (Map.Entry<?, ?> layout : layouts.entrySet()) {
				if (csv.hasTable(columnNames(layout.getValue()))) {
					return dict("csv", csv, "layout", String.valueOf(layout.getKey()), "charset", charset,
						"separator", separator);
				}
			}
		}
		StringBuilder message =
			new StringBuilder("Table header not found: no line has the columns of one of the layouts");
		String delimiter = " ";
		for (Map.Entry<?, ?> layout : layouts.entrySet()) {
			message.append(delimiter).append('\'').append(layout.getKey()).append("' ")
				.append(columnNames(layout.getValue()));
			delimiter = ", ";
		}
		message.append("; read as ").append(charset).append(" separated by ").append(String.join(", ", tried));
		throw ParseBlockException.missing(message.toString());
	}

	/**
	 * The value of the entry of a dictionary that a text names, compared tolerant of the way the
	 * text is written: upper and lower case do not matter, and every run of characters that are
	 * neither letters nor digits counts as one space. An entry matches if its key is the text or the
	 * text starts with the key and goes on with another word; of several such entries the one with
	 * the longest key. For a table that maps the texts of a bank to something, e.g. booking texts to
	 * kinds of transactions: <code>Lastschrift</code>, <code>Gutschrift aus Dauerauftrag</code>.
	 *
	 * @param mapping
	 *        The dictionary from a text to a value.
	 * @param text
	 *        The text of the document.
	 * @return The value, <code>null</code> if no key matches or the text is empty.
	 */
	@SideEffectFree
	public static Object findEntry(@Mandatory Map<?, ?> mapping, String text) {
		String wanted = text == null ? "" : words(text);
		if (wanted.isEmpty()) {
			return null;
		}
		Object result = null;
		int length = -1;
		for (Map.Entry<?, ?> entry : mapping.entrySet()) {
			String key = words(String.valueOf(entry.getKey()));
			if (key.isEmpty() || key.length() <= length) {
				continue;
			}
			if (wanted.equals(key) || wanted.startsWith(key + " ")) {
				result = entry.getValue();
				length = key.length();
			}
		}
		return result;
	}

	private static String words(String text) {
		return text.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
	}

	private static List<String> columnNames(Object columns) {
		if (!(columns instanceof Collection<?> names)) {
			throw new ParseBlockException("The columns of a layout are a list of names, found " + columns);
		}
		return names.stream().map(String::valueOf).toList();
	}

	/**
	 * Each element of a list with its successor: <code>[a, b, c]</code> gives
	 * <code>[[a, b], [b, c]]</code>. For a check that compares each row of a statement with the row
	 * before it, e.g. a running balance.
	 *
	 * @param list
	 *        The elements in their order.
	 * @return The pairs of neighbours in the order of the list; none for a list of less than two
	 *         elements.
	 */
	@SideEffectFree
	public static List<List<Object>> pairs(List<?> list) {
		List<List<Object>> result = new ArrayList<>();
		if (list != null) {
			for (int n = 1; n < list.size(); n++) {
				result.add(Arrays.asList(list.get(n - 1), list.get(n)));
			}
		}
		return result;
	}

	/**
	 * The key/value lines of a CSV file: the first cell of a line is the key, the other cells are its
	 * values. A line of one cell <code>key: value</code> is split at the colon.
	 *
	 * @param csv
	 *        The file, see {@link #csv(DocumentText, String, String, String)}.
	 * @param before
	 *        Names of columns of the table of the file: if given, only the lines before the header
	 *        row of this table are read.
	 * @return Dictionary from the key to the list of its values, for {@link #field(Map, String)}.
	 */
	@SideEffectFree
	public static Map<String, List<String>> csvFields(@Mandatory CsvText csv, List<String> before) {
		// An argument that is not given arrives as empty list.
		return csv.fields(before == null || before.isEmpty() ? null : before);
	}

	/**
	 * The table of a CSV file: the first line that has all given columns is the header row, each
	 * non-empty line below it is a row. Fails if there is no such header row or a row has another
	 * number of cells.
	 *
	 * @param csv
	 *        The file, see {@link #csv(DocumentText, String, String, String)}.
	 * @param columns
	 *        Names of columns the header row must have; the table may have more.
	 * @return The rows as dictionaries from the name of the column to the text of the cell without
	 *         leading and trailing white space. A repeated column name gets the suffix
	 *         <code>#2</code>, <code>#3</code>, ...
	 */
	@SideEffectFree
	public static List<Map<String, String>> csvTable(@Mandatory CsvText csv, @Mandatory List<String> columns) {
		return csv.table(columns);
	}

	/**
	 * Adds a stable identity to each row of a statement: the entry <code>rowKey</code>, a hash of the
	 * scope, of the values of the defining columns (without the padding by white space) and of the
	 * number of equal rows before it. The key of a row is the same in every export that contains
	 * it, see {@link RowKeys}.
	 *
	 * @param rows
	 *        The rows, e.g. of {@link #csvTable(CsvText, List)}.
	 * @param columns
	 *        The names of the columns that define a row.
	 * @param scope
	 *        What the rows belong to, e.g. the IBAN of the account, so that equal rows of different
	 *        accounts get different keys.
	 * @return The rows, each with the additional entry <code>rowKey</code>.
	 */
	@SideEffectFree
	public static List<Map<String, Object>> keyRows(@Mandatory List<?> rows, @Mandatory List<String> columns,
			String scope) {
		List<Map<?, ?>> maps = new ArrayList<>();
		for (Object row : rows) {
			if (!(row instanceof Map<?, ?> map)) {
				throw new ParseBlockException("Rows are dictionaries, found " + row);
			}
			if (map.containsKey(ROW_KEY)) {
				throw new ParseBlockException("The rows already have an entry '" + ROW_KEY + "'");
			}
			maps.add(map);
		}
		List<String> keys = RowKeys.keys(scope, maps, columns);
		List<Map<String, Object>> result = new ArrayList<>();
		for (int n = 0; n < maps.size(); n++) {
			Map<String, Object> row = new LinkedHashMap<>();
			for (Map.Entry<?, ?> entry : maps.get(n).entrySet()) {
				row.put(String.valueOf(entry.getKey()), entry.getValue());
			}
			row.put(ROW_KEY, keys.get(n));
			result.add(row);
		}
		return result;
	}

	/**
	 * Numbers the rows of a statement from the oldest to the newest: the entry
	 * <code>rowNumber</code> is 1 for the oldest row of the file, whichever way the file is sorted.
	 * The number says where a line stands in its document, so that the lines of one day have an
	 * order; it is comparable within one document only.
	 *
	 * @param rows
	 *        The rows in the order of the file, e.g. of {@link #csvTable(CsvText, List)}.
	 * @param newestFirst
	 *        Whether the file lists the newest row first.
	 * @return The rows, each with the additional entry <code>rowNumber</code>.
	 */
	@SideEffectFree
	public static List<Map<String, Object>> numberRows(@Mandatory List<?> rows, @Mandatory Boolean newestFirst) {
		List<Map<String, Object>> result = new ArrayList<>();
		int index = 0;
		for (Object row : rows) {
			if (!(row instanceof Map<?, ?> map)) {
				throw new ParseBlockException("Rows are dictionaries, found " + row);
			}
			if (map.containsKey(ROW_NUMBER)) {
				throw new ParseBlockException("The rows already have an entry '" + ROW_NUMBER + "'");
			}
			Map<String, Object> numbered = new LinkedHashMap<>();
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				numbered.put(String.valueOf(entry.getKey()), entry.getValue());
			}
			// TL-Script computes with double only.
			numbered.put(ROW_NUMBER, Double.valueOf(newestFirst.booleanValue() ? rows.size() - index : index + 1));
			result.add(numbered);
			index++;
		}
		return result;
	}

	/**
	 * The non-empty lines of a text, without leading and trailing white space.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static List<String> lines(String text) {
		return FieldExtractor.lines(text);
	}

	/**
	 * Reads the label/value pairs of a text into a dictionary. Each line starting with one of the
	 * labels is a field, the rest of the line is its value; the longest matching label wins.
	 *
	 * @param text
	 *        The text, e.g. of a region.
	 * @param labels
	 *        All labels that may occur.
	 * @param multiline
	 *        The labels of the fields whose value may continue on the following lines (the lines
	 *        of such a value are separated by a newline). Other lines without label are ignored.
	 */
	@SideEffectFree
	public static Map<String, String> fields(@Mandatory String text, @Mandatory List<String> labels,
			List<String> multiline) {
		return FieldExtractor.fields(text, labels, multiline == null ? List.of() : multiline);
	}

	/**
	 * The value of a field that must be present. Fails if the dictionary has no such field. For an
	 * optional field, access the dictionary directly: <code>$fields["label"]</code>.
	 *
	 * @param fields
	 *        The dictionary {@link #fields(String, List, List)} returned.
	 * @param label
	 *        The label of the field.
	 */
	@SideEffectFree
	public static Object field(@Mandatory Map<?, ?> fields, @Mandatory String label) {
		Object result = fields.get(label);
		if (result == null) {
			throw ParseBlockException.missing("Field not found: '" + label + "'");
		}
		return result;
	}

	/**
	 * Parses a German decimal number such as <code>1.267,10</code> or <code>- 7,87</code>.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static double decimal(String text) {
		return ValueParsers.decimal(text).doubleValue();
	}

	/**
	 * Parses an amount of money such as <code>EUR 1.267,10</code> or <code>EUR - 7,87</code> to a
	 * dictionary with the entries <code>amount</code> (number) and <code>currency</code> (text).
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static Map<String, Object> money(String text) {
		Money money = ValueParsers.money(text);
		return dict("amount", number(money.amount()), "currency", money.currency());
	}

	/**
	 * Parses a quantity such as <code>Stück 1,80072</code> to a dictionary with the entries
	 * <code>amount</code> (number) and <code>unit</code> (text).
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static Map<String, Object> quantity(String text) {
		Quantity quantity = ValueParsers.quantity(text);
		return dict("amount", number(quantity.amount()), "unit", quantity.unit());
	}

	/**
	 * Parses an amount followed by its unit or currency, such as <code>20 Stück</code> or
	 * <code>297,55 EUR</code>, to a dictionary with the entries <code>amount</code> (number) and
	 * <code>unit</code> (text).
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static Map<String, Object> amount(String text) {
		Quantity quantity = ValueParsers.amountUnit(text);
		return dict("amount", number(quantity.amount()), "unit", quantity.unit());
	}

	/**
	 * Parses an amount as bank statements print it to a dictionary with the entries
	 * <code>amount</code> (number, negative for a debit) and <code>currency</code> (the currency or
	 * unit printed with it, nothing if there is none). A debit is marked by a minus before or behind
	 * the number or by <code>S</code> / <code>Soll</code>; a credit is unmarked or marked by a plus or
	 * <code>H</code> / <code>Haben</code>: <code>12,34</code>, <code>-12,34</code>,
	 * <code>12,34-</code>, <code>1.234,56 S</code>, <code>H 12,34</code>, <code>1.000,00 Euro</code>.
	 * Fails for any other text.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static Map<String, Object> signedAmount(String text) {
		return signedAmountDict(ValueParsers.bankAmount(text));
	}

	/**
	 * Parses an amount as {@link #signedAmount(String)} does, but returns <code>null</code> for a text
	 * that is no such amount: for a cell that a named check reports instead of a failure.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static Map<String, Object> findSignedAmount(String text) {
		BankAmount amount = ValueParsers.findBankAmount(text);
		return amount == null ? null : signedAmountDict(amount);
	}

	private static Map<String, Object> signedAmountDict(BankAmount amount) {
		return dict("amount", number(amount.amount()), "currency", amount.currency());
	}

	/**
	 * All dates in a text, in the forms <code>dd.MM.yyyy</code>, <code>dd.MM.yy</code> and
	 * <code>dd.MM.</code>. A year of two digits or a missing year is completed from the reference
	 * date: the year with these digits closest to its year, or the day closest to it (a statement
	 * of January reads its bookings of December in the year before).
	 *
	 * @param text
	 *        The text.
	 * @param reference
	 *        A date near the dates of the text, e.g. the date of the statement. Without it, a year
	 *        of two digits is 2000 to 2069 or 1970 to 1999, and a date without year is skipped.
	 * @return The dates in the order of the text; an empty list if there is none.
	 */
	@SideEffectFree
	public static List<LocalDate> dates(String text, LocalDate reference) {
		return ValueParsers.dates(text, reference);
	}

	/**
	 * Reads a text that is a date and nothing else, in the forms of
	 * {@link #dates(String, LocalDate)}; <code>null</code> for any other text. To tell the lines of a
	 * table that start with a date from other lines.
	 *
	 * @param text
	 *        The text.
	 * @param reference
	 *        A date near the date, see {@link #dates(String, LocalDate)}.
	 */
	@SideEffectFree
	public static LocalDate findDate(String text, LocalDate reference) {
		return ValueParsers.findDate(text, reference);
	}

	/**
	 * All texts of the form of an IBAN in a text, without the spaces of their printed groups, in the
	 * order of the text. Checks the form only.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static List<String> ibans(String text) {
		return ValueParsers.ibans(text);
	}

	/**
	 * Parses the first German date (<code>dd.MM.yyyy</code>) in a text.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static LocalDate date(String text) {
		return ValueParsers.date(text);
	}

	/**
	 * The number of days from one date to another: positive if the second date is the later one, 0
	 * for the same day. To check that a date lies in a period.
	 *
	 * @param from
	 *        The first date.
	 * @param to
	 *        The second date.
	 */
	@SideEffectFree
	public static double days(@Mandatory LocalDate from, @Mandatory LocalDate to) {
		// A number of TL-Script is a double; any other type logs an error at each use in the application.
		return ChronoUnit.DAYS.between(from, to);
	}

	/**
	 * The date a number of days after (or, with a negative number, before) a date: e.g. the day
	 * before the first booking of a statement, at which its opening balance holds.
	 *
	 * @param date
	 *        The date.
	 * @param days
	 *        The number of days to add; negative to go back.
	 */
	@SideEffectFree
	public static LocalDate addDays(@Mandatory LocalDate date, long days) {
		return date.plusDays(days);
	}

	/**
	 * Parses the first German date in a text together with the time of day following it, e.g.
	 * <code>15.04.2026 um 09:04:11 Uhr</code>. The result is <code>null</code>, if no time follows
	 * the date.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static LocalDateTime findDateTime(String text) {
		return ValueParsers.findDateTime(text);
	}

	/**
	 * Splits a text of the form <code>ISIN (WKN)</code> to a dictionary with the entries
	 * <code>isin</code> and <code>wkn</code>.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static Map<String, Object> isinWkn(String text) {
		IsinWkn value = ValueParsers.isinWkn(text);
		return dict("isin", value.isin(), "wkn", value.wkn());
	}

	/**
	 * Normalizes an IBAN: removes the spaces between its printed groups.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static String iban(String text) {
		return ValueParsers.iban(text);
	}

	/**
	 * The first ISIN with a correct check digit in a text, e.g. in the cell of a security.
	 *
	 * @param text
	 *        The text.
	 * @return The ISIN, nothing if there is none.
	 */
	@SideEffectFree
	public static String findIsin(String text) {
		return ValueParsers.findIsin(text);
	}

	/**
	 * The one number in a text, however it is printed: alone, with a currency or a unit before or
	 * behind it, with a sign before or behind it (<code>12,5</code>, <code>40 Stück</code>,
	 * <code>EUR 1.234,56</code>, <code>85,40-</code>). Fails if the text has no or several numbers.
	 *
	 * @param text
	 *        The text.
	 */
	@SideEffectFree
	public static double number(String text) {
		return ValueParsers.number(text).doubleValue();
	}

	/**
	 * Whether a text is an ISIN with a correct check digit.
	 *
	 * @param text
	 *        The ISIN.
	 */
	@SideEffectFree
	public static boolean isinValid(String text) {
		return ValueParsers.isinValid(text);
	}

	/**
	 * Whether a text is an IBAN (without spaces) with correct check digits.
	 *
	 * @param text
	 *        The IBAN.
	 */
	@SideEffectFree
	public static boolean ibanValid(String text) {
		return ValueParsers.ibanValid(text);
	}

	/**
	 * The IBAN of a German account computed by the standard rule from the bank code and the account
	 * number, for a document that names an account by its number only.
	 *
	 * @param bankCode
	 *        The bank code (Bankleitzahl, 8 digits).
	 * @param accountNumber
	 *        The account number (up to 10 digits).
	 */
	@SideEffectFree
	public static String germanIban(@Mandatory String bankCode, @Mandatory String accountNumber) {
		return ValueParsers.germanIban(bankCode, accountNumber);
	}

	/**
	 * A named check for the list of checks of a parser result.
	 *
	 * @param name
	 *        The name of the check.
	 * @param passed
	 *        Whether the document passed the check.
	 * @param message
	 *        The checked values.
	 */
	@SideEffectFree
	public static Map<String, Object> check(@Mandatory String name, boolean passed, String message) {
		return dict("name", name, "passed", Boolean.valueOf(passed), "message", message == null ? "" : message);
	}

	/**
	 * A named check that two numbers are equal up to a tolerance. Its message names both values.
	 *
	 * @param name
	 *        The name of the check.
	 * @param leftLabel
	 *        What the first value is.
	 * @param left
	 *        The first value.
	 * @param rightLabel
	 *        What the second value is.
	 * @param right
	 *        The second value.
	 * @param tolerance
	 *        The largest difference of the values with which the check passes.
	 */
	@SideEffectFree
	public static Map<String, Object> checkNear(@Mandatory String name, @Mandatory String leftLabel,
			@Mandatory Double left, @Mandatory String rightLabel, @Mandatory Double right, double tolerance) {
		BigDecimal leftValue = decimalOf(left, leftLabel);
		BigDecimal rightValue = decimalOf(right, rightLabel);
		BigDecimal limit = BigDecimal.valueOf(tolerance);
		boolean passed = leftValue.subtract(rightValue).abs().compareTo(limit) <= 0;
		String message = leftLabel + " = " + leftValue.toPlainString() + (passed ? " matches " : " differs from ")
			+ rightLabel + " = " + rightValue.toPlainString() + " (tolerance " + limit.toPlainString() + ")";
		return check(name, passed, message);
	}

	// What a document says, as a reader finds it. These functions look at all pages and return texts as they are printed.

	/**
	 * The amount at the end of the line that begins with a label, whatever is printed between them: <code>Costs (see page 2) .......... EUR
	 * 4,00-</code> gives <code>EUR 4,00-</code>.
	 *
	 * @param source
	 *        The document, a part of it, a page, a region or a text.
	 * @param label
	 *        The label, or a list of labels for the same thing, of which the first one that is printed counts. A label that is a whole
	 *        text comes before one a text only begins with. If it is printed more than once with different values, this fails.
	 * @param after
	 *        A text only behind which the label counts.
	 * @param before
	 *        A text only before which the label counts. Without effect if it is not printed.
	 * @param which
	 *        Which one counts if the label is printed with different values: <code>first</code> or <code>last</code>.
	 */
	@SideEffectFree
	public static String lineAmount(@Mandatory Object source, @Mandatory Object label, String after, String before, String which) {
		PrintedLines lines = PrintedLines.of(source);
		return lines.amount(texts(label), lines.area(after, before), which);
	}

	/**
	 * The text beside a label: what follows the label in the same text, or else the next text on the line.
	 *
	 * @param source
	 *        The document, a part of it, a page, a region or a text.
	 * @param label
	 *        The label, or a list of labels for the same thing, as for the amount at the end of a line.
	 * @param after
	 *        A text only behind which the label counts.
	 * @param before
	 *        A text only before which the label counts. Without effect if it is not printed.
	 * @param which
	 *        Which one counts if the label is printed with different values: <code>first</code> or <code>last</code>.
	 * @param lines
	 *        On how many lines the text may be printed, 1 if it is not given. A further line belongs to it if it begins below it and has
	 *        no label of its own.
	 */
	@SideEffectFree
	public static String textBeside(@Mandatory Object source, @Mandatory Object label, String after, String before, String which, Integer lines) {
		PrintedLines document = PrintedLines.of(source);
		return document.beside(texts(label), document.area(after, before), which, lines == null ? 1 : lines.intValue());
	}

	/**
	 * The text below a header.
	 *
	 * @param source
	 *        The document, a part of it, a page, a region or a text.
	 * @param label
	 *        The label, or a list of labels for the same thing, as for the amount at the end of a line.
	 * @param after
	 *        A text only behind which the label counts.
	 * @param before
	 *        A text only before which the label counts. Without effect if it is not printed.
	 * @param which
	 *        Which one counts if the label is printed with different values: <code>first</code> or <code>last</code>.
	 * @param lines
	 *        On how many lines the text may be printed, 1 if it is not given. A further line belongs to it if it begins below it and has
	 *        no label of its own.
	 */
	@SideEffectFree
	public static String textBelow(@Mandatory Object source, @Mandatory Object label, String after, String before, String which, Integer lines) {
		PrintedLines document = PrintedLines.of(source);
		return document.below(texts(label), document.area(after, before), which, lines == null ? 1 : lines.intValue());
	}

	/**
	 * What follows some words, wherever they are printed, also within a text: the rest of the line and the line below it.
	 *
	 * @param source
	 *        The document, a part of it, a page, a region or a text.
	 * @param words
	 *        The words, or a list of alternatives.
	 * @param before
	 *        The words the text ends before.
	 * @param after
	 *        A text only behind which the words count.
	 * @param which
	 *        Which one counts if the words are printed before different texts: <code>first</code> or <code>last</code>.
	 */
	@SideEffectFree
	public static String textAfter(@Mandatory Object source, @Mandatory Object words, String before, String after, String which) {
		PrintedLines lines = PrintedLines.of(source);
		return lines.after(texts(words), before, lines.area(after, null), which);
	}

	/**
	 * The parts of a document that are about one thing each, e.g. several settlements. Each has the functions of the whole document that
	 * search for a text or a table.
	 *
	 * @param source
	 *        The document, a page, a region or a part.
	 * @param begin
	 *        The text a part begins with, or a list of texts. Each part ends before the next one.
	 * @param above
	 *        How many lines above this text belong to the part, too, 0 if it is not given.
	 * @param after
	 *        A text only behind which the parts count.
	 * @param before
	 *        A text the last part ends before. Without effect if it is not printed.
	 */
	@SideEffectFree
	public static List<Object> parts(@Mandatory Object source, @Mandatory Object begin, Integer above, String after, String before) {
		PrintedLines lines = PrintedLines.of(source);
		return List.copyOf(lines.parts(texts(begin), above == null ? 0 : above.intValue(), lines.area(after, before)));
	}

	/**
	 * Whether some words are printed.
	 *
	 * @param source
	 *        The document, a part of it, a page, a region or a text.
	 * @param words
	 *        The words.
	 */
	@SideEffectFree
	public static boolean has(@Mandatory Object source, @Mandatory String words) {
		return PrintedLines.of(source).has(words);
	}

	/**
	 * The amounts at the end of all lines that begin with one of the given labels. What is not printed or 0 is left out.
	 *
	 * @param source
	 *        The document, a part of it, a page, a region or a text.
	 * @param kinds
	 *        What each label stands for: <code>fee</code>, <code>tax</code> or <code>income</code>, followed by <code>received</code> if
	 *        it is paid to the customer.
	 * @param after
	 *        A text only behind which the lines count.
	 * @param before
	 *        A text only before which the lines count.
	 * @return The charges of a settlement, see <code>FORMS.md</code>.
	 */
	@SideEffectFree
	public static List<Map<String, Object>> charges(@Mandatory Object source, @Mandatory Map<?, ?> kinds, String after, String before) {
		PrintedLines lines = PrintedLines.of(source);
		Map<String, String> byLabel = new LinkedHashMap<>();
		kinds.forEach((label, kind) -> byLabel.put(String.valueOf(label), String.valueOf(kind).strip()));
		List<Map<String, Object>> result = new ArrayList<>();
		for (Map.Entry<String, ValueParsers.Printed> line : lines.amounts(byLabel.keySet(), lines.area(after, before))) {
			if (line.getValue().value().signum() != 0) {
				String kind = byLabel.get(line.getKey());
				boolean isReceived = kind.endsWith(RECEIVED);
				result.add(dict("kind", isReceived ? kind.substring(0, kind.length() - RECEIVED.length()).strip() : kind, "label", line.getKey(),
					"amount", line.getValue().text(), "received", Boolean.valueOf(isReceived)));
			}
		}
		return result;
	}

	/**
	 * The rows of a table over all pages, or of a file with separated values.
	 *
	 * @param source
	 *        The document, a page or a region.
	 * @param headers
	 *        The headers as they are printed, each with alternatives separated by <code>|</code>. Their order is of no
	 *        importance.
	 * @param after
	 *        A text only behind which the table counts.
	 * @param before
	 *        A text the table ends before. Without effect if it is not printed.
	 * @return The rows, each with the texts by the header. The lines of a cell are separated by a line break, an empty cell has no entry.
	 *         Balances, carry-overs and totals are no rows.
	 */
	@SideEffectFree
	public static List<Map<String, String>> rows(@Mandatory Object source, @Mandatory List<?> headers, String after, String before) {
		PrintedLines lines = PrintedLines.of(source);
		return PrintedTable.read(lines, texts(headers), lines.area(after, before));
	}

	/**
	 * The amount of a line that has one column for debits and one for credits, negative for a debit.
	 *
	 * @param debit
	 *        The text in the column of the debits, <code>null</code> if it is empty.
	 * @param credit
	 *        The text in the column of the credits, <code>null</code> if it is empty.
	 */
	@SideEffectFree
	public static Double debitOrCredit(String debit, String credit) {
		boolean isDebit = debit != null && !debit.isBlank();
		if (isDebit && credit != null && !credit.isBlank()) {
			throw new ParseBlockException("There is a debit and a credit on the same line: " + debit + " and " + credit);
		}
		if (!isDebit && (credit == null || credit.isBlank())) {
			throw ParseBlockException.missing("neither a debit nor a credit on the line");
		}
		BigDecimal amount = ValueParsers.amountIn(isDebit ? debit : credit).value();
		return number(isDebit ? amount.abs().negate() : amount);
	}

	/**
	 * One line of a text, <code>null</code> if it has fewer.
	 *
	 * @param text
	 *        The text or a part of the document, <code>null</code> for none.
	 * @param number
	 *        The number of the line, beginning with 1. <code>-1</code> is the last one.
	 */
	@SideEffectFree
	public static String line(Object text, int number) {
		List<String> lines = linesOf(text);
		int index = index(lines, number);
		return index < 0 || index >= lines.size() ? null : lines.get(index);
	}

	/**
	 * A text from one of its lines to its end, in one line. <code>null</code> if it has fewer.
	 *
	 * @param text
	 *        The text or a part of the document, <code>null</code> for none.
	 * @param number
	 *        The number of the first line, beginning with 1. <code>-1</code> is the last one.
	 */
	@SideEffectFree
	public static String linesFrom(Object text, int number) {
		List<String> lines = linesOf(text);
		int index = index(lines, number);
		return index < 0 || index >= lines.size() ? null : String.join(" ", lines.subList(index, lines.size()));
	}

	private static List<String> linesOf(Object text) {
		return text instanceof PrintedLines part ? part.lines().stream().map(PrintedLines.Line::text).toList() : lines(text == null ? null : text.toString());
	}

	private static int index(List<?> lines, int number) {
		if (number == 0) {
			throw new ParseBlockException("The first one has the number 1, not 0");
		}
		return number > 0 ? number - 1 : lines.size() + number;
	}

	/**
	 * The amount in a text, for computing with it: negative for a minus or an <code>S</code> before or behind it. Fails if the text has
	 * several that differ and nobody says which one is meant.
	 *
	 * @param text
	 *        The text.
	 * @param number
	 *        Which one of several numbers, beginning with 1. <code>-1</code> is the last one.
	 */
	@SideEffectFree
	public static double numberIn(@Mandatory String text, Integer number) {
		if (number == null) {
			return ValueParsers.amountIn(text).value().doubleValue();
		}
		List<ValueParsers.Printed> all = ValueParsers.printed(text);
		int index = index(all, number.intValue());
		if (index < 0 || index >= all.size()) {
			throw new ParseBlockException("There are only " + all.size() + " numbers in the text", text);
		}
		return all.get(index).value().doubleValue();
	}

	private static List<String> texts(Object labels) {
		List<String> result = new ArrayList<>();
		for (Object label : labels instanceof Collection<?> several ? several : List.of(labels)) {
			if (!(label instanceof String)) {
				throw new ParseBlockException("A label is a text or a list of texts, found " + label);
			}
			result.add((String) label);
		}
		return result;
	}

	private static BigDecimal decimalOf(Double value, String label) {
		if (value == null || value.isNaN() || value.isInfinite()) {
			throw new ParseBlockException("No number to check: " + label + " = " + value);
		}
		return BigDecimal.valueOf(value.doubleValue());
	}

	private static Double number(BigDecimal value) {
		return Double.valueOf(value.doubleValue());
	}

	private static Map<String, Object> dict(Object... keysAndValues) {
		Map<String, Object> result = new LinkedHashMap<>();
		for (int n = 0; n < keysAndValues.length; n += 2) {
			result.put((String) keysAndValues[n], keysAndValues[n + 1]);
		}
		return result;
	}
}
