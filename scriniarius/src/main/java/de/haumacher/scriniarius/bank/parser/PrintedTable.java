/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Area;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Cell;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Line;

/**
 * Reads a table by the texts of its headers, over all pages.
 *
 * <p>
 * All headers of the line make columns, also those nobody has asked for, so that no cell is taken for one of its neighbour. A number
 * belongs to the header it is aligned with, a text to the one it begins below. On a page that does not repeat the headers, the columns
 * stay where they were.
 * </p>
 *
 * <p>
 * One column says where a row begins: the first one on the page of those that were asked for, or the first one with days if it says more. If
 * there are numbers or days in it, a row begins with each of them; if there are texts, with each line that has numbers in other columns. What
 * follows close below continues the row. A line with an amount that belongs to no row is left out: the old balance, a carry-over, a total. So
 * is the title of a group of rows. The order in which the headers are asked for is of no importance.
 * </p>
 *
 * <p>
 * The headers of another table end this one, until its own headers are printed again. So does the last balance below rows that begin with a
 * day, whatever follows: it explains what was booked before.
 * </p>
 */
final class PrintedTable {

	/** The rows, and what was left out. */
	static final class Rows extends ArrayList<Map<String, String>> {

		private final List<String> _leftOut = new ArrayList<>();

		private final Set<String> _headers = new LinkedHashSet<>();

		/** The lines of the document that are part of a row, and all lines between the headers and the end of the table. */
		private final Set<Line> _read = Collections.newSetFromMap(new IdentityHashMap<>());

		private final Set<Line> _inner = Collections.newSetFromMap(new IdentityHashMap<>());

		private final List<Line> _broken = new ArrayList<>();

		/** Whether the line is part of a row. */
		boolean isRead(Line line) {
			return _read.contains(line);
		}

		/** Whether the line is one of the table. */
		boolean isInner(Line line) {
			return _inner.contains(line);
		}

		/** The lines of a text file below its rows that do not have the cells of one, but say nothing that stands below a table. */
		List<Line> broken() {
			return _broken;
		}

		/** The lines with an amount that are part of no row, and the headers of another table that have ended this one. */
		List<String> leftOut() {
			return _leftOut;
		}

		/** The names of all columns. A row has no entry for an empty cell. */
		Set<String> headers() {
			return _headers;
		}
	}

	/** Begins a line that is no row and does not continue one, if there is an amount in it. */
	private static final Pattern NO_ROW = Pattern.compile("(?i)(?:\\p{L}+\\s+)?(?:\u00fcbertrag|\\p{L}*summe|gesamt\\p{L}*|total|\\p{L}*saldo|(?:konto)?stand)\\b.*",
		Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS | Pattern.DOTALL);

	/** Begins the line below all rows, or below those of a group. */
	private static final Pattern TOTAL = Pattern.compile("(?i)(?:\\p{L}+\\s+)?(?:\\p{L}*summe|gesamt\\p{L}*|total)\\b.*", Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS | Pattern.DOTALL);

	/** What a balance is called. A carry-over says that the rows go on. */
	private static final Pattern BALANCE = Pattern.compile("(?i)\\b(?:\\p{L}*saldo|(?:konto)?stand)\\b", Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

	/** On how many lines the headers may be printed. */
	private static final int HEADER_LINES = 3;

	/** How much larger the gap between two rows is than the one within a row. */
	private static final float ROW_GAP = 1.3f;

	/** How far below the rows the headers of another table are at least, by the height of a letter. */
	private static final float TABLE_GAP = 2.2f;

	/** How far apart the next line of a text is at most, by the height of a letter, if no row has one. */
	private static final float NEXT_LINE = 2.2f;

	/** How far apart two lines are at least, by the height of a letter. */
	private static final float MIN_LINE = 1.2f;

	/** How much letters of the same size may differ. */
	private static final float SAME_HEIGHT = 0.12f;

	/** How much distances of the same kind may differ. */
	private static final float SAME_GAP = 1.1f;

	/** In how many lines a single other distance is an exception. */
	private static final int MANY_LINES = 8;

	private record Column(Set<String> names, float left, float right) {

		boolean overlaps(float from, float to) {
			return from < right && to > left;
		}
	}

	/**
	 * The headers where they are printed.
	 *
	 * @param asked
	 *        The columns that were asked for, from the left to the right.
	 * @param lines
	 *        On how many lines they are.
	 * @param dividing
	 *        The columns whose texts follow those of the column before without a gap.
	 * @param ends
	 *        Where the digits of the amounts of a column end, if several do.
	 * @param begins
	 *        Where the texts of a column begin, if several do.
	 */
	private record Header(List<Column> columns, List<Column> asked, int lines, Set<Column> dividing, Map<Column, Float> ends, Map<Column, Float> begins) {

		float begin(Column column) {
			return begins.getOrDefault(column, Float.valueOf(column.left())).floatValue();
		}

		/** Whether an amount is aligned with the others of the column, or with its header. */
		boolean isEnd(Column column, TextRun amount, float tolerance) {
			float end = PrintedLines.endOfDigits(amount);
			return ends.containsKey(column) && Math.abs(ends.get(column).floatValue() - end) <= 1 || Math.abs(column.right() - amount.right()) <= tolerance
				|| Math.abs(column.right() - end) <= tolerance;
		}

		Column first() {
			return asked.get(0);
		}
	}

	/**
	 * A line of the table.
	 *
	 * @param first
	 *        The column that says where a row begins.
	 * @param gap
	 *        The distance to the line before, a negative one if that is on another page or is a header.
	 * @param isAtTop
	 *        Whether it is on a page that has the headers, and no other line is between.
	 * @param isBehindTotal
	 *        Whether there was a total since the headers. The table may be over, or another group of rows follows.
	 * @param texts
	 *        The names of the columns with texts. An amount in one of them is a part of the text.
	 */
	private record Scanned(Line line, Map<Column, String> cells, Header header, Column first, float gap, boolean isAtTop, boolean hasHeader, boolean isBehindTotal,
			Set<String> texts) {

		/** Whether there is an amount besides the number a row may begin with. */
		boolean hasAmount() {
			return hasAmountBeside(first);
		}

		boolean hasAmountBeside(Column column) {
			return cells.entrySet().stream().anyMatch(cell -> cell.getKey() != column && isAmount(cell));
		}

		long amounts() {
			return cells.entrySet().stream().filter(cell -> cell.getKey() != first && isAmount(cell)).count();
		}

		private boolean isAmount(Map.Entry<Column, String> cell) {
			return !texts.contains(name(cell.getKey())) && PrintedTable.isAmount(cell.getValue());
		}

		/** Whether this is a balance or a total, whichever column its amount is in. */
		boolean isNoRow() {
			if (cells.values().stream().noneMatch(PrintedTable::isAmount)) {
				return false;
			}
			if (NO_ROW.matcher(line.text()).matches()) {
				return true;
			}
			// The amount may be printed before its name. A row has more than that.
			List<Cell> texts = line.cells().stream().dropWhile(cell -> ValueParsers.isNumeric(cell.text())).toList();
			return texts.size() == 1 && line.cells().size() == 2 && ValueParsers.isNumber(line.cells().get(0).text()) && NO_ROW.matcher(texts.get(0).text()).matches();
		}

		Scanned beginningWith(Column column) {
			return new Scanned(line, cells, header, column, gap, isAtTop, hasHeader, isBehindTotal, texts);
		}

		Scanned withTexts(Set<String> columns) {
			return new Scanned(line, cells, header, first, gap, isAtTop, hasHeader, isBehindTotal, columns);
		}
	}

	private PrintedTable() {
		// Static functions only.
	}

	/**
	 * Reads the table.
	 *
	 * @param headers
	 *        The headers, each with alternatives separated by <code>|</code>.
	 * @return The rows, each with the texts below the headers by the header, the lines of a cell separated by a line break. A header is
	 *         named as it was asked for, by its first alternative. An empty cell has no entry.
	 */
	static Rows read(PrintedLines document, List<String> headers, Area area) {
		if (headers.isEmpty()) {
			throw new ParseBlockException("No headers given to search a table");
		}
		return document.isPdf() ? printed(document, headers, area) : separated(document, headers, area);
	}

	// A text file

	private static Rows separated(PrintedLines document, List<String> headers, Area area) {
		List<Line> lines = document.lines().subList(area.firstLine(), Math.min(document.lines().size(), area.lastLine() + (area.lastCell() > 0 ? 1 : 0)));
		int start = -1;
		List<String> names = new ArrayList<>();
		for (int n = 0; n < lines.size() && start < 0; n++) {
			List<String> cells = lines.get(n).cells().stream().map(Cell::text).toList();
			List<String> found = new ArrayList<>(cells);
			boolean isHeader = headers.stream().allMatch(header -> alternatives(header).anyMatch(name -> {
				int index = indexOf(cells, name);
				if (index >= 0) {
					found.set(index, name(header));
				}
				return index >= 0;
			}));
			if (isHeader) {
				start = n + 1;
				for (String name : found) {
					String unique = name;
					for (int k = 2; names.contains(unique); k++) {
						unique = name + "#" + k;
					}
					names.add(unique);
				}
			}
		}
		if (start < 0) {
			throw ParseBlockException.missing("no line has the headers " + quoted(headers));
		}
		Rows rows = new Rows();
		names.stream().filter(name -> !name.isBlank()).forEach(rows.headers()::add);
		int last = lines.size();
		while (last > start && lines.get(last - 1).cells().size() != names.size()) {
			// A text below the table.
			Line line = lines.get(--last);
			rows.leftOut().add(0, line.text());
			boolean hasAmount = line.cells().size() > 1 && line.cells().stream().skip(1).anyMatch(cell -> isAmount(cell.text()));
			if (line.cells().stream().anyMatch(cell -> isDay(cell.text())) || beginsWithDay(line) || hasAmount && !isBelow(line)) {
				rows._broken.add(0, line);
				rows._inner.add(line);
			}
		}
		for (Line line : lines.subList(start, last)) {
			if (line.cells().size() != names.size()) {
				throw new ParseBlockException("Row " + (rows.size() + 1) + " of the table has " + line.cells().size() + " cells, but there are " + names.size() + " headers",
					line.text());
			}
			Map<String, String> row = new LinkedHashMap<>();
			for (int n = 0; n < names.size(); n++) {
				String text = line.cells().get(n).text();
				if (!text.isBlank()) {
					row.put(names.get(n), text);
				}
			}
			rows.add(row);
			rows._read.add(line);
		}
		return rows;
	}

	// The whole document

	/**
	 * The lines that look like the booking of an account, in a table or not: one has a day and an amount, and is no balance or total.
	 *
	 * @param isAnywhere
	 *        Whether the day may be in any cell. Otherwise the line begins with it.
	 */
	static List<Line> bookings(List<Line> lines, boolean isAnywhere) {
		return lines.stream().filter(line -> line.cells().size() > 1 && (beginsWithDay(line) || isAnywhere && line.cells().stream().anyMatch(cell -> isDay(cell.text()))) && !isBelow(line)
			&& line.cells().stream().anyMatch(cell -> !isDay(cell.text()) && isAmount(cell.text())
				&& ValueParsers.printed(cell.text()).stream().anyMatch(number -> number.isMoney() && number.value().signum() != 0))).toList();
	}

	/** Whether the text is a day and nothing else, or two of them. */
	private static boolean isDay(String text) {
		return ValueParsers.beginsWithDay(text) && ValueParsers.withoutDays(text, "").isBlank();
	}

	/** Whether the first text of the line is or begins with a day. Only numbers may be before it. */
	static boolean beginsWithDay(Line line) {
		for (Cell cell : line.cells()) {
			if (ValueParsers.beginsWithDay(cell.text())) {
				return true;
			}
			if (!cell.text().isBlank() && !ValueParsers.isNumeric(cell.text())) {
				return false;
			}
		}
		return false;
	}

	/** Whether the line is a balance, a carry-over or a total by its name. */
	private static boolean isBelow(Line line) {
		return line.cells().stream().map(cell -> cell.text().replaceFirst("^[^\\p{L}]+", "")).anyMatch(text -> NO_ROW.matcher(text).matches())
			|| BALANCE.matcher(line.text()).find();
	}

	private static int indexOf(List<String> cells, String name) {
		for (int n = 0; n < cells.size(); n++) {
			if (Labels.normalize(cells.get(n)).equals(Labels.normalize(name))) {
				return n;
			}
		}
		return -1;
	}

	// A page

	private static Rows printed(PrintedLines document, List<String> headers, Area area) {
		Rows rows = new Rows();
		List<Scanned> all = scan(document, headers, area, rows);
		// Where the rows begin with a day, a number begins none. A single day among numbers is at the foot of a page.
		List<Scanned> withAmount = all.stream().filter(line -> isNumbered(line) && line.hasAmount() && !line.isNoRow()).toList();
		List<Scanned> numbered = !withAmount.isEmpty() ? withAmount
			: IntStream.range(0, all.size()).filter(n -> isNumbered(all.get(n)) && hasOwnAmount(all, n, PrintedLines.LINE_GAP * all.get(n).line().height())).mapToObj(all::get).toList();
		boolean isDated = !numbered.isEmpty() && 2 * numbered.stream().filter(line -> isDay(line, line.first())).count() >= numbered.size();
		int end = isDated ? end(all) : all.size();
		all.subList(end, all.size()).stream().filter(Scanned::hasAmount).forEach(line -> rows.leftOut().add(line.line().text()));
		List<Scanned> lines = all.subList(0, end);
		lines.forEach(line -> rows._inner.add(line.line()));
		boolean isCounted = isCounted(lines);
		Print print = print(lines, isCounted);
		float tight = print.tight();
		boolean hasBlocks = print.hasBlocks();
		int offset = isCounted ? 0 : offset(lines, print.most());
		Sums sums = new Sums();
		Map<String, List<String>> row = null;
		boolean isOpen = false;
		boolean hasAmount = false;
		boolean hasStarted = false;
		boolean isLeft = false;
		for (int n = 0; n < lines.size(); n++) {
			Scanned line = lines.get(n);
			if (line.gap() < 0) {
				// A new page. What is printed at its top may continue the last row, if the headers are there.
				isOpen = row != null && line.hasHeader();
				hasStarted = false;
			}
			boolean isClose = line.gap() > 0 && line.gap() <= ROW_GAP * tight;
			String first = line.cells().get(line.first());
			String text = line.line().text();
			boolean isNoRow = line.isNoRow();
			if (!isNoRow && !print.isOwn(line)) {
				// The foot of the page, or small print.
				isOpen = isOpen && !hasStarted && line.gap() <= 0;
				continue;
			}
			// Where the rows have amounts, what stands far below them without one is the foot of the page. It may begin with a number, too.
			isLeft = line.gap() >= 0 && !line.hasAmount() && (isLeft || hasStarted && print.most() > 0 && line.gap() > PrintedLines.LINE_GAP * line.line().height());
			boolean begins;
			if (isNoRow || sums.isSum(line, rows, print.most())) {
				isNoRow = true;
				begins = false;
			} else if (isCounted) {
				boolean isCounter = isNumbered(line) && (!isDated || isDay(line, line.first()));
				begins = isCounter && (line.hasAmount() || hasOwnAmount(lines, n, ROW_GAP * tight) || !isLeft && !(isOpen && hasAmount && isClose));
			} else {
				int numbers = n + offset;
				begins = numbers < lines.size() && isRow(lines, numbers, print.most()) && (first != null || !line.isBehindTotal()) && (offset > 0 || !(isOpen && hasAmount && isClose && hasBlocks));
			}
			if (begins) {
				if (!rows.isEmpty()) {
					sums.add(rows.get(rows.size() - 1));
				}
				row = new LinkedHashMap<>();
				rows.add(new LinkedHashMap<>());
				isOpen = true;
				hasStarted = true;
				hasAmount = false;
			} else if (isNoRow || line.hasAmount() && hasAmount && !isClose || line.hasAmount() && !isOpen) {
				rows.leftOut().add(text);
				isOpen = isOpen && !hasStarted && line.gap() <= 0;
				continue;
			} else if (isCounted && first != null && !(isOpen && isClose && (hasBlocks || line.cells().size() > 1))
				|| first != null && line.cells().size() == 1 && line.gap() > ROW_GAP * tight && !hasDigit(line.line())
				|| line.gap() > (hasStarted ? ROW_GAP * tight : PrintedLines.LINE_GAP * line.line().height())) {
				// The title of a group, or another text below the table.
				isOpen = isOpen && !hasStarted && line.gap() <= 0;
				continue;
			}
			if (!isOpen || row == null) {
				continue;
			}
			hasAmount |= line.hasAmount();
			rows._read.add(line.line());
			for (Map.Entry<Column, String> cell : line.cells().entrySet()) {
				for (String name : cell.getKey().names()) {
					row.computeIfAbsent(name, key -> new ArrayList<>()).add(cell.getValue());
				}
			}
			Map<String, String> result = rows.get(rows.size() - 1);
			row.forEach((name, texts) -> result.put(name, String.join("\n", texts)));
		}
		return rows;
	}

	/**
	 * Where the rows of an account end: behind the last balance, if there are rows before it. What is below it is not looked at, since a table
	 * that explains the interest may look like rows. Headers below it say that the rows go on. So does a balance that was printed between rows
	 * before: it is that of a day. One at the edge of a page is a carry-over if rows follow on the next page and none on its own.
	 */
	private static int end(List<Scanned> lines) {
		int last = lines.size() - 1;
		while (last >= 0 && !isBalance(lines.get(last))) {
			last--;
		}
		if (last < 0 || lines.get(last).gap() < 0 || !hasRows(lines, 0, last)) {
			return lines.size();
		}
		String name = words(lines.get(last));
		for (int n = 1; n < last - 1; n++) {
			if (isBalance(lines.get(n)) && words(lines.get(n)).equals(name) && lines.get(n + 1).gap() >= 0 && isBooked(lines, n + 1) && hasRows(lines, 0, n)) {
				return lines.size();
			}
		}
		Header header = lines.get(last).header();
		if (lines.subList(last, lines.size()).stream().anyMatch(line -> line.header() != header)) {
			return lines.size();
		}
		int next = last + 1;
		while (next < lines.size() && lines.get(next).gap() >= 0) {
			next++;
		}
		return hasRows(lines, next, lines.size()) && !hasRows(lines, last + 1, next) ? lines.size() : last + 1;
	}

	private static boolean hasRows(List<Scanned> lines, int from, int to) {
		return IntStream.range(from, to).anyMatch(n -> isBooked(lines, n));
	}

	/** Whether the line has a day and an amount, or one below it, as the first one of a row has. */
	private static boolean isBooked(List<Scanned> lines, int index) {
		Scanned line = lines.get(index);
		return isDay(line, line.first()) && !line.isNoRow() && (line.hasAmount() || hasOwnAmount(lines, index, PrintedLines.LINE_GAP * line.line().height()));
	}

	private static boolean isBalance(Scanned line) {
		return line.isNoRow() && BALANCE.matcher(line.line().text()).find();
	}

	private static String words(Scanned line) {
		return line.line().text().replaceAll("[\\P{L}]+", " ").strip();
	}

	/**
	 * Whether the first column has numbers or days where the rows begin. Group titles, further headers and totals may be in between. A day
	 * is never the name of something, a number may be.
	 */
	private static boolean isCounted(List<Scanned> lines) {
		List<Scanned> first = lines.stream().filter(line -> line.cells().containsKey(line.first()) && !line.isNoRow()).toList();
		List<Scanned> withAmount = first.stream().filter(Scanned::hasAmount).toList();
		List<Scanned> all = withAmount.isEmpty() ? first : withAmount;
		return all.stream().anyMatch(line -> isNumbered(line) && !ValueParsers.isNumber(line.cells().get(line.first())))
			|| !all.isEmpty() && 2 * all.stream().filter(PrintedTable::isNumbered).count() >= all.size();
	}

	private static boolean isNumbered(Scanned line) {
		String first = line.cells().get(line.first());
		return first != null && ValueParsers.isNumeric(first);
	}

	/** Whether a line without an amount is followed by one before the next line with a number in the first column. Otherwise it is a second number of the row before. */
	private static boolean hasOwnAmount(List<Scanned> lines, int index, float close) {
		for (int n = index + 1; n < lines.size() && !isNumbered(lines.get(n)) && lines.get(n).gap() >= 0 && lines.get(n).gap() <= close; n++) {
			if (lines.get(n).hasAmount()) {
				return !lines.get(n).isNoRow();
			}
		}
		return false;
	}

	/** What the amounts of the rows add up to, by the column. */
	private static final class Sums {

		private final Map<String, BigDecimal> _sums = new HashMap<>();

		private final Map<String, Integer> _counts = new HashMap<>();

		/** Adds a row that is complete. */
		void add(Map<String, String> row) {
			row.forEach((name, text) -> {
				if (isAmount(text)) {
					_sums.merge(name, value(text), BigDecimal::add);
					_counts.merge(name, Integer.valueOf(1), Integer::sum);
				}
			});
		}

		/** Whether the line has fewer values than a row, and the sum of those above in one of its columns: a total, whatever it is called. */
		boolean isSum(Scanned line, List<Map<String, String>> rows, long most) {
			if (rows.size() < 2 || line.cells().containsKey(line.first()) && line.amounts() >= most) {
				return false;
			}
			Map<String, String> last = rows.get(rows.size() - 1);
			return line.cells().entrySet().stream().filter(cell -> isAmount(cell.getValue())).anyMatch(cell -> {
				String name = name(cell.getKey());
				BigDecimal own = last.get(name) != null && isAmount(last.get(name)) ? value(last.get(name)) : null;
				return _counts.getOrDefault(name, Integer.valueOf(0)).intValue() + (own == null ? 0 : 1) > 1
					&& _sums.getOrDefault(name, BigDecimal.ZERO).add(own == null ? BigDecimal.ZERO : own).compareTo(value(cell.getValue())) == 0;
			});
		}
	}

	private static BigDecimal value(String text) {
		return ValueParsers.printed(text).get(0).value();
	}

	/** Below texts, how many lines a row has above the one with its numbers. */
	private static int offset(List<Scanned> lines, long most) {
		for (int n = 0; n < lines.size() && n < HEADER_LINES; n++) {
			if (isRow(lines, n, most)) {
				return n;
			}
		}
		return 0;
	}

	/**
	 * Whether the line has the numbers of a row: more than one, or not only the last one, as a total has.
	 *
	 * @param most
	 *        How many a row has.
	 */
	private static boolean isRow(List<Scanned> lines, int index, long most) {
		Scanned line = lines.get(index);
		if (line.isNoRow()) {
			return false;
		}
		return line.amounts() > 0 && (line.amounts() > 1 || most < 2);
	}

	/**
	 * Says for each line which column a row begins with. It is not the first one if that has values in fewer rows than one with days, such as
	 * a number that is not printed everywhere, or if the only amount of the rows is in it.
	 */
	private static List<Scanned> beginning(List<Scanned> lines) {
		List<Scanned> withAmount = lines.stream().filter(line -> !line.isNoRow()).toList();
		Set<String> dated = lines.stream().map(Scanned::header).flatMap(header -> header.asked().stream()).map(PrintedTable::name).distinct()
			.filter(name -> withAmount.stream().anyMatch(line -> isDay(line, column(line.header(), name)))).collect(Collectors.toCollection(LinkedHashSet::new));
		String first = lines.isEmpty() ? null : name(lines.get(0).header().first());
		long most = withAmount.stream().filter(line -> has(line, first)).count();
		String best = dated.stream().filter(name -> withAmount.stream().filter(line -> isDay(line, column(line.header(), name)) && has(line, name)).count() >= most).findFirst()
			.orElse(null);
		return lines.stream().map(line -> {
			Column column = column(line.header(), best);
			return line.beginningWith(column == null ? line.header().first() : column);
		}).toList();
	}

	/** Whether the line has something in the column, and an amount in another one. */
	private static boolean has(Scanned line, String name) {
		Column column = column(line.header(), name);
		return column != null && line.cells().containsKey(column) && line.hasAmountBeside(column);
	}

	private static boolean isDay(Scanned line, Column column) {
		String text = column == null ? null : line.cells().get(column);
		return text != null && ValueParsers.isNumeric(text) && !ValueParsers.isNumber(text);
	}

	private static boolean hasDay(Scanned line) {
		return line.cells().size() > 1 && line.cells().keySet().stream().anyMatch(column -> isDay(line, column));
	}

	private static String name(Column column) {
		return column.names().iterator().next();
	}

	/** The column of the headers on another page. */
	private static Column column(Header header, String name) {
		return header.columns().stream().filter(column -> column.names().contains(name)).findFirst().orElse(null);
	}

	private static List<Scanned> scan(PrintedLines document, List<String> headers, Area area, Rows rows) {
		List<Line> all = document.lines();
		List<Scanned> result = new ArrayList<>();
		Header header = null;
		// Where the texts of a column begin on all pages, by the place of its header, which is the same on most of them.
		Map<Integer, Optional<Float>> places = new HashMap<>();
		Line before = null;
		boolean isAtTop = false;
		boolean hasHeader = false;
		// What stands below the headers and is printed again on the next page.
		Set<String> below = new LinkedHashSet<>();
		boolean isFirst = true;
		boolean hasTotal = false;
		boolean isEnded = false;
		String best = null;
		int most = 0;
		for (int n = area.firstLine(); n < Math.min(all.size(), area.lastLine()); n++) {
			Line line = all.get(n);
			Header next = header(all, n, headers);
			if (next != null) {
				isFirst = header == null;
				List<Line> page = page(all, n + next.lines());
				header = new Header(next.columns(), next.asked(), next.lines(), dividing(next, page), ends(next, page), begins(next, all, page, places));
				next.columns().forEach(column -> rows.headers().addAll(column.names()));
				hasTotal = false;
				isEnded = false;
				n += next.lines() - 1;
				n += furtherHeaders(all, n, next);
				before = null;
				isAtTop = true;
				hasHeader = true;
				continue;
			}
			if (header == null) {
				long found = headers.stream().filter(name -> find(line, name) != null).count();
				if (found > most) {
					most = (int) found;
					best = headers.stream().filter(name -> find(line, name) == null).map(name -> "'" + name + "'").collect(Collectors.joining(", ")) + " in the line '" + line.text() + "'";
				}
				continue;
			}
			if (isEnded) {
				continue;
			}
			boolean isNewPage = before != null && before.page() != line.page();
			if (isNewPage) {
				hasHeader = false;
				isAtTop = false;
				// The headers may follow below the head of the page.
				int headed = headerOnPage(all, n, headers);
				if (headed >= 0) {
					before = null;
					n = headed - 1;
					continue;
				}
			}
			if (before != null && !hasDigit(line) && line.cells().size() > (hasTotal ? 1 : 2)
				&& (hasTotal || !isNewPage && line.y() - before.y() > TABLE_GAP * line.height())) {
				isEnded = true;
				rows.leftOut().add(line.text());
				continue;
			}
			// The amount stands apart. Otherwise, it is a text of a row.
			hasTotal |= hasDigit(line) && line.cells().size() > 1 && line.cells().stream().anyMatch(cell -> TOTAL.matcher(cell.text()).matches());
			if (before == null && !hasDigit(line)) {
				if (isFirst) {
					below.add(line.text());
				} else if (below.contains(line.text())) {
					continue;
				}
			}
			Map<Column, String> cells = cells(header, line);
			if (!cells.isEmpty()) {
				result.add(new Scanned(line, cells, header, header.first(), before == null || isNewPage ? -1 : line.y() - before.y(), isAtTop, hasHeader, hasTotal, Set.of()));
				isAtTop = false;
			}
			before = line;
		}
		if (header == null) {
			throw ParseBlockException.missing("no line has the headers " + quoted(headers) + (best == null ? "" : ": there is no " + best));
		}
		Set<String> texts = texts(result);
		return beginning(result.stream().map(line -> line.withTexts(texts)).toList());
	}

	/** The names of the columns whose values are texts, though there may be an amount below one: in the lines with several values. */
	private static Set<String> texts(List<Scanned> lines) {
		Map<String, int[]> counts = new LinkedHashMap<>();
		// Small print may mention amounts, but it does not begin with a day.
		boolean isDated = lines.stream().anyMatch(PrintedTable::hasDay);
		for (Scanned line : lines) {
			if (line.cells().size() < 2 || line.isNoRow() || isDated && !hasDay(line)) {
				continue;
			}
			line.cells().forEach((column, text) -> counts.computeIfAbsent(name(column), key -> new int[2])[isAmount(text) ? 0 : 1]++);
		}
		// With as many of both, there has to be another column for the amounts.
		boolean hasAmounts = counts.values().stream().anyMatch(count -> count[0] > count[1]);
		return counts.entrySet().stream().filter(entry -> entry.getValue()[1] > entry.getValue()[0] || hasAmounts && entry.getValue()[1] == entry.getValue()[0]).map(Map.Entry::getKey).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/**
	 * How the rows are printed.
	 *
	 * @param tight
	 *        The distance of the lines of a row.
	 * @param hasBlocks
	 *        Whether rows are farther from each other.
	 * @param heights
	 *        The heights of the letters.
	 * @param most
	 *        The most amounts in a line.
	 */
	private record Print(float tight, boolean hasBlocks, Set<Float> heights, long most) {

		/** Whether the line is printed in letters the rows have, too. */
		boolean isOwn(Scanned line) {
			float height = line.line().height();
			return heights.isEmpty() || heights.stream().anyMatch(own -> Math.abs(own.floatValue() - height) <= SAME_HEIGHT * height);
		}
	}

	/**
	 * Measures the rows: what is between the first and the last line with an amount on each page. The foot of a page and the text below the
	 * table have distances of their own.
	 *
	 * @param isCounted
	 *        Whether a row begins with a number or a day, and another line with an amount is none.
	 */
	private static Print print(List<Scanned> lines, boolean isCounted) {
		Predicate<Scanned> withAmount = line -> line.hasAmount() && !line.isNoRow();
		Predicate<Scanned> isNumbered = withAmount.and(PrintedTable::isNumbered);
		// A text that mentions an amount is no row if the first one has several, or most of them.
		boolean hasSeveral = lines.stream().filter(withAmount).findFirst().stream().anyMatch(line -> line.amounts() > 1)
			|| 2 * lines.stream().filter(withAmount).filter(line -> line.amounts() > 1).count() > lines.stream().filter(withAmount).count();
		Predicate<Scanned> isRow = isCounted && lines.stream().anyMatch(isNumbered) ? isNumbered : withAmount.and(line -> !hasSeveral || line.amounts() > 1);
		long most = 0;
		List<Scanned> inner = new ArrayList<>();
		Set<Float> heights = new LinkedHashSet<>();
		boolean hasOthers = false;
		float next = 0;
		for (int begin = 0; begin < lines.size();) {
			int end = begin + 1;
			while (end < lines.size() && lines.get(end).gap() > 0) {
				end++;
			}
			int first = -1;
			int last = -1;
			for (int n = begin; n < end; n++) {
				if (isRow.test(lines.get(n))) {
					first = first < 0 ? n : first;
					last = n;
				}
			}
			for (int n = first; n >= 0 && n <= last; n++) {
				heights.add(Float.valueOf(lines.get(n).line().height()));
				most = Math.max(most, lines.get(n).amounts());
				if (n > first) {
					inner.add(lines.get(n));
					hasOthers |= !lines.get(n).hasAmount();
				}
			}
			if (next == 0 && last >= 0 && last + 1 < end) {
				next = lines.get(last + 1).gap();
			}
			begin = end;
		}
		float height = (float) heights.stream().mapToDouble(Float::doubleValue).max().orElse(lines.stream().mapToDouble(line -> line.line().height()).max().orElse(1));
		List<Float> gaps = inner.stream().map(Scanned::gap).sorted().toList();
		float tight = gaps.isEmpty() ? next == 0 ? NEXT_LINE * height : next : lowest(gaps, height);
		if (!hasOthers) {
			// Each row has one line, and nothing says how close a second one would be.
			tight = Math.min(tight, NEXT_LINE * height);
		}
		float close = ROW_GAP * tight;
		return new Print(tight, gaps.stream().anyMatch(gap -> gap.floatValue() > close), heights, most);
	}

	/** The smallest distance of lines, without one that is the only one of its size among many, or too small for a line of its own. */
	private static float lowest(List<Float> sorted, float height) {
		List<Float> lines = sorted.stream().filter(gap -> gap.floatValue() > MIN_LINE * height).toList();
		if (lines.isEmpty()) {
			return sorted.get(0).floatValue();
		}
		boolean isSingle = lines.size() >= MANY_LINES && lines.get(1).floatValue() > SAME_GAP * lines.get(0).floatValue();
		return lines.get(isSingle ? 1 : 0).floatValue();
	}

	private static int headerOnPage(List<Line> all, int from, List<String> headers) {
		for (int n = from; n < all.size() && all.get(n).page() == all.get(from).page(); n++) {
			if (header(all, n, headers) != null) {
				return n;
			}
		}
		return -1;
	}

	// The headers

	private static boolean hasDigit(Line line) {
		return line.text().chars().anyMatch(Character::isDigit);
	}

	private static Header header(List<Line> all, int index, List<String> headers) {
		Line line = all.get(index);
		if (headers.stream().noneMatch(name -> find(line, name) != null)) {
			return null;
		}
		List<Line> band = new ArrayList<>();
		for (int n = index; n < all.size() && n < index + HEADER_LINES; n++) {
			Line next = all.get(n);
			// One line may have a day beside a header. Of several, none has numbers: that would be a row.
			boolean isRow = n > index && (hasDigit(line) || hasDigit(next));
			if (next.page() != line.page() || isRow || n > index && next.y() - all.get(n - 1).y() > PrintedLines.LINE_GAP * line.height()) {
				break;
			}
			band.add(next);
			Header result = header(band, headers);
			if (result != null) {
				return result;
			}
		}
		return null;
	}

	/**
	 * How many lines below the headers belong to them, since they end with one that says of which day the columns are. Without it, there
	 * would be a line with numbers above each row.
	 */
	private static int furtherHeaders(List<Line> all, int last, Header header) {
		for (int n = last + 1; n < all.size() && n < last + HEADER_LINES; n++) {
			Line line = all.get(n);
			if (line.page() != all.get(last).page() || line.y() - all.get(n - 1).y() > PrintedLines.LINE_GAP * line.height() || cells(header, line).containsKey(header.first())) {
				return 0;
			}
			if (hasDigit(line)) {
				List<Cell> texts = apart(line);
				boolean isHeader = texts.size() > 1 && texts.stream().allMatch(cell -> Character.isLetter(cell.text().charAt(0))
					&& (ValueParsers.daysIn(cell.text(), null).size() == 1 || cell.text().chars().noneMatch(Character::isDigit)));
				return isHeader ? n - last : 0;
			}
		}
		return 0;
	}

	/** The texts of a line of headers. Two of them may be closer to each other than the cells of a row, but not as close as two words. */
	private static List<Cell> apart(Line line) {
		List<Cell> result = new ArrayList<>();
		for (Cell cell : line.cells()) {
			List<TextRun> parts = new ArrayList<>();
			for (TextRun part : cell.parts()) {
				if (!parts.isEmpty() && part.x() - parts.get(parts.size() - 1).right() > line.height()) {
					result.add(new Cell(parts));
					parts = new ArrayList<>();
				}
				parts.add(part);
			}
			result.add(new Cell(parts));
		}
		return result;
	}

	/** @return <code>null</code> if a header is not in the lines. */
	private static Header header(List<Line> band, List<String> headers) {
		Map<String, TextRun> found = new LinkedHashMap<>();
		for (String header : headers) {
			TextRun run = band.stream().map(line -> find(line, header)).filter(place -> place != null && !found.containsValue(place)).findFirst().orElse(null);
			if (run == null) {
				return null;
			}
			found.put(name(header), run);
		}
		// A header that is the beginning of a longer text ends where the next one begins in it.
		found.replaceAll((name, run) -> {
			double next = found.values().stream().filter(other -> other.y() == run.y() && other.x() > run.x() && other.x() < run.right()).mapToDouble(TextRun::x).min().orElse(run.right());
			return new TextRun(run.text(), run.x(), run.y(), (float) next - run.x(), run.h());
		});
		List<Column> columns = new ArrayList<>();
		// In the order of the page, whichever they were asked for in.
		for (Map.Entry<String, TextRun> header : found.entrySet().stream()
			.sorted(Comparator.comparing(Map.Entry::getValue, Comparator.comparingDouble(TextRun::x).thenComparingDouble(TextRun::y).thenComparing(TextRun::text))).toList()) {
			TextRun run = header.getValue();
			Column same = columns.stream().filter(column -> column.overlaps(run.x(), run.right())).findFirst().orElse(null);
			if (same != null) {
				// Printed one above the other: their values are, too.
				same.names().add(header.getKey());
			} else {
				columns.add(new Column(new LinkedHashSet<>(Set.of(header.getKey())), run.x(), run.right()));
			}
		}
		List<Column> asked = List.copyOf(columns);
		List<Column> others = new ArrayList<>();
		for (Line line : band) {
			for (Cell cell : apart(line)) {
				if (Stream.concat(columns.stream(), others.stream()).noneMatch(column -> column.overlaps(cell.left(), cell.right()))) {
					others.add(new Column(new LinkedHashSet<>(Set.of(cell.text())), cell.left(), cell.right()));
				}
			}
		}
		columns.addAll(others);
		columns.sort(Comparator.comparingDouble(Column::left));
		return new Header(columns, asked, band.size(), Set.of(), Map.of(), Map.of());
	}

	/** Where the header is printed in the line, <code>null</code> if it is not. */
	private static TextRun find(Line line, String header) {
		for (int precision = 0; precision < 3; precision++) {
			for (String name : alternatives(header).toList()) {
				String wanted = Labels.normalize(name);
				for (Cell cell : line.cells()) {
					String text = cell.text();
					int begin = switch (precision) {
						case 0 -> Labels.normalize(text).equals(wanted) ? 0 : -1;
						case 1 -> indexOfWords(text, name) == 0 ? 0 : -1;
						default -> indexOfWords(text, name);
					};
					if (begin >= 0) {
						TextRun whole = new TextRun(text, cell.left(), line.y(), cell.right() - cell.left(), line.height(), cell.run().letters());
						// The rest of a longer text may be the next header.
						return precision == 0 || cell.parts().size() == 1 && precision == 1 ? whole : PrintedLines.part(whole, begin, Math.min(text.length(), begin + name.length()));
					}
				}
			}
		}
		return null;
	}

	private static int indexOfWords(String text, String name) {
		java.util.regex.Matcher matcher = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name.strip()) + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
			.matcher(text);
		return matcher.find() ? matcher.start() : -1;
	}

	private static Stream<String> alternatives(String header) {
		return Stream.of(header.split("\\|")).map(String::strip).filter(name -> !name.isEmpty());
	}

	private static String name(String header) {
		return alternatives(header).findFirst().orElseThrow(() -> new ParseBlockException("An empty header cannot be searched"));
	}

	private static String quoted(List<String> headers) {
		return headers.stream().map(header -> "'" + header + "'").collect(Collectors.joining(", "));
	}

	// The cells

	private static Map<Column, String> cells(Header header, Line line) {
		Map<Column, String> result = new LinkedHashMap<>();
		Column before = null;
		// The sign or the currency printed apart before the next number.
		String unit = null;
		for (Cell cell : line.cells()) {
			List<Cell> pieces = pieces(header, cell);
			for (Cell piece : pieces) {
				String text = piece.text().strip();
				// Print on the edge of the paper.
				boolean isOutside = piece.right() < header.columns().get(0).left() - PrintedLines.ALIGNED;
				if (text.isEmpty() || isOutside) {
					continue;
				}
				// The sign or the currency of the number before it.
				boolean isUnit = before != null && result.get(before) != null && isAmount(result.get(before)) && PrintedLines.UNIT.matcher(text).matches();
				Column column = isUnit ? before : column(header.columns(), piece, text);
				if (unit != null) {
					if (isAmount(text) && column != before) {
						text = text + " " + unit;
					} else {
						result.merge(before, unit, (old, more) -> old + " " + more);
					}
					unit = null;
				}
				if (!isUnit && column == before && pieces.size() == 1 && PrintedLines.UNIT.matcher(text).matches()
					&& (ValueParsers.currencyOf(text) != null || ValueParsers.isDebit(text) != null)) {
					// It has no header, so it would be lost in the text before it.
					unit = text;
					continue;
				}
				result.merge(column, text, (old, more) -> old + " " + more);
				before = column;
			}
		}
		if (unit != null) {
			result.merge(before, unit, (old, more) -> old + " " + more);
		}
		return result;
	}

	/**
	 * The columns whose texts follow those of the column before with a blank between them and no gap. That a word begins where a column does
	 * may be by chance, if a long text reaches below an empty neighbour. In more than half of the rows it is not.
	 */
	private static Set<Column> dividing(Header header, List<Line> page) {
		Map<Column, int[]> counts = new LinkedHashMap<>();
		for (Line line : page) {
			if (line.cells().size() < 2) {
				// Running text.
				continue;
			}
			for (Cell cell : line.cells()) {
				TextRun run = cell.run();
				for (Column column : header.columns()) {
					if (run.x() < column.left() - PrintedLines.ALIGNED && run.right() > column.left()) {
						int[] count = counts.computeIfAbsent(column, key -> new int[2]);
						count[0]++;
						count[1] += beginsAt(run, column) >= 0 ? 1 : 0;
					}
				}
			}
		}
		return counts.entrySet().stream().filter(entry -> entry.getValue()[1] > 1 && 2 * entry.getValue()[1] > entry.getValue()[0]).map(Map.Entry::getKey)
			.collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** Where the amounts of each column end: where the most of them do, if there are several. */
	private static Map<Column, Float> ends(Header header, List<Line> lines) {
		List<Float> ends = new ArrayList<>();
		for (Line line : lines) {
			for (Cell cell : line.cells()) {
				if (isAmount(cell.text()) || PrintedLines.lastAmount(cell.text()) >= 0) {
					ends.add(Float.valueOf(PrintedLines.endOfDigits(cell.run())));
				}
			}
		}
		Map<Column, Float> result = new LinkedHashMap<>();
		for (int n = 0; n < header.columns().size(); n++) {
			Column column = header.columns().get(n);
			float left = column.left();
			float right = n + 1 < header.columns().size() ? header.columns().get(n + 1).left() : Float.MAX_VALUE;
			ends.stream().filter(end -> end > left && end < right).map(end -> Map.entry(end, ends.stream().filter(other -> Math.abs(other - end) < 1).count()))
				.filter(end -> end.getValue() > 1).max(Map.Entry.comparingByValue()).ifPresent(end -> result.put(column, end.getKey()));
		}
		return result;
	}

	/** Where the texts of a column begin, which is not always where the header does: where the most of those next to it do, if there are several. */
	private static Optional<Float> begin(Column column, List<Line> lines) {
		List<Float> begins = new ArrayList<>();
		// Those that touch the number before them say it, too.
		List<Float> touching = new ArrayList<>();
		float near = PrintedLines.ALIGNED + 1;
		for (Line line : lines) {
			for (Cell cell : line.cells()) {
				add(begins, Float.valueOf(cell.left()), column, near);
				if (cell.left() < column.left() - PrintedLines.ALIGNED && cell.right() > column.left()) {
					add(touching, PrintedLines.touching(cell.run(), column.left()), column, near);
				}
			}
		}
		begins.addAll(touching);
		float[] sorted = new float[begins.size()];
		IntStream.range(0, sorted.length).forEach(n -> sorted[n] = begins.get(n).floatValue());
		Arrays.sort(sorted);
		// How many are close to each of them.
		Map<Float, Integer> counts = new HashMap<>();
		int from = 0;
		int to = 0;
		for (float begin : sorted) {
			while (begin - sorted[from] >= 1) {
				from++;
			}
			while (to < sorted.length && sorted[to] - begin < 1) {
				to++;
			}
			counts.put(Float.valueOf(begin), Integer.valueOf(to - from));
		}
		return begins.stream().filter(begin -> Math.abs(begin.floatValue() - column.left()) <= near && counts.get(begin).intValue() > 1).max(Comparator.comparing(counts::get));
	}

	/** One that is a little farther away counts for those at the edge. */
	private static void add(List<Float> begins, Float begin, Column column, float near) {
		if (begin != null && Math.abs(begin.floatValue() - column.left()) <= near + 1) {
			begins.add(begin);
		}
	}

	/** The same for the columns of a page. One with a single row says nothing: then, all pages do. They are looked at once for each place a header has. */
	private static Map<Column, Float> begins(Header header, List<Line> all, List<Line> page, Map<Integer, Optional<Float>> places) {
		Map<Column, Float> result = new LinkedHashMap<>();
		for (Column column : header.columns()) {
			begin(column, page).or(() -> places.computeIfAbsent(Integer.valueOf(Math.round(column.left() * 2)), place -> begin(column, all)))
				.ifPresent(begin -> result.put(column, begin));
		}
		return result;
	}

	/** The lines below the headers of a page. */
	private static List<Line> page(List<Line> all, int from) {
		int end = from;
		while (end < all.size() && all.get(end).page() == all.get(from - 1).page()) {
			end++;
		}
		return all.subList(from, end);
	}

	/** The word of the text that begins where the column does, <code>-1</code> if there is none. */
	private static int beginsAt(TextRun run, Column column) {
		int begin = run.letters().isEmpty() ? -1 : PrintedLines.nearest(run, column.left());
		return begin >= 0 && Math.abs(PrintedLines.position(run, begin, false) - column.left()) < 1
			&& !PrintedLines.isOneValue(run.text().substring(0, begin).strip(), run.text().substring(begin)) ? begin : -1;
	}

	/** The texts of several columns in one. */
	private static List<TextRun> divided(Header header, TextRun run) {
		List<TextRun> result = List.of(run);
		for (Column column : header.columns()) {
			result = result.stream().flatMap(part -> {
				int begin = header.dividing().contains(column) ? beginsAt(part, column) : -1;
				List<TextRun> parts = begin < 0 ? PrintedLines.divided(part, header.begin(column), header.begins().containsKey(column))
					: List.of(PrintedLines.part(part, 0, begin), PrintedLines.part(part, begin, part.text().length()));
				if (parts.size() < 2) {
					return parts.stream();
				}
				// The second one belongs to this column, though it may begin a little beside the header.
				TextRun next = parts.get(1);
				return Stream.of(parts.get(0), new TextRun(next.text(), column.left(), next.y(), next.right() - column.left(), next.h(), next.letters()));
			}).toList();
		}
		// Now that no text goes on into the next column, those left end with an amount that is not theirs if it stands where the amounts do.
		for (Column column : header.columns()) {
			result = result.stream().flatMap(part -> {
				int begin = part.x() > header.begin(column) - PrintedLines.ALIGNED ? -1 : PrintedLines.lastAmount(part.text());
				TextRun amount = begin < 0 ? null : PrintedLines.part(part, begin, part.text().length());
				return amount == null || !header.isEnd(column, amount, PrintedLines.ALIGNED) ? Stream.of(part) : Stream.of(PrintedLines.part(part, 0, begin), amount);
			}).toList();
		}
		return result;
	}

	/** Takes a text apart whose words stand below different headers, though close to each other. */
	private static List<Cell> pieces(Header header, Cell cell) {
		List<Cell> result = new ArrayList<>();
		List<TextRun> piece = new ArrayList<>();
		result.add(new Cell(piece));
		List<TextRun> divided = new ArrayList<>();
		Set<Integer> begins = new LinkedHashSet<>();
		for (TextRun part : cell.parts()) {
			List<TextRun> texts = divided(header, part);
			IntStream.range(1, texts.size()).forEach(n -> begins.add(Integer.valueOf(divided.size() + n)));
			divided.addAll(texts);
		}
		for (int n = 0; n < divided.size(); n++) {
			TextRun part = divided.get(n);
			String before = piece.isEmpty() ? "" : new Cell(piece).text();
			boolean isBehindValue = ValueParsers.isNumeric(before) && !PrintedLines.isOneValue(before, part.text());
			// A gap that is too wide for one between two words.
			boolean isWide = !piece.isEmpty() && part.x() - piece.get(piece.size() - 1).right() > part.h();
			float edge = isBehindValue ? Math.max(PrintedLines.ALIGNED, part.h()) : isWide ? PrintedLines.ALIGNED : 1;
			boolean isNext = begins.contains(Integer.valueOf(n)) || !piece.isEmpty() && header.columns().stream().anyMatch(column -> Math.abs(column.left() - part.x()) < edge
				&& (isBehindValue || isWide || header.dividing().contains(column)) || isAmount(part.text()) && header.isEnd(column, part, 1));
			if (isNext) {
				piece = new ArrayList<>();
				result.add(new Cell(piece));
			}
			piece.add(part);
		}
		return result;
	}

	private static boolean isAmount(String text) {
		return ValueParsers.isNumeric(text) && ValueParsers.printed(text).stream().anyMatch(number -> !number.isPercent());
	}

	private static Column column(List<Column> columns, Cell cell, String text) {
		List<Column> above = columns.stream().filter(column -> column.overlaps(cell.left(), cell.right())).toList();
		if (ValueParsers.isNumeric(text)) {
			Column nearest = columns.stream().min(Comparator.comparingDouble(column -> distance(column, cell))).orElseThrow();
			// Between two headers, a number is one of the column that begins before it: its edge is the end of this column.
			if (!above.isEmpty() || distance(nearest, cell) < 1) {
				return nearest;
			}
		} else if (above.size() == 1) {
			return above.get(0);
		}
		if (!above.isEmpty() && above.get(0).left() > cell.left() + PrintedLines.ALIGNED) {
			// A long text that begins a little before its header.
			return above.get(0);
		}
		// The last one that begins to the left of it.
		return columns.stream().filter(column -> column.left() <= cell.left() + PrintedLines.ALIGNED).reduce((first, second) -> second).orElse(columns.get(0));
	}

	/** Aligned numbers first, then the nearest header. */
	private static double distance(Column column, Cell cell) {
		double edge = Math.min(Math.abs(column.right() - cell.right()), Math.abs(column.left() - cell.left()));
		double gap = Math.max(0, Math.max(column.left() - cell.right(), cell.left() - column.right()));
		return edge < PrintedLines.ALIGNED ? edge / 100 : 1 + gap + edge / 1000;
	}

}
