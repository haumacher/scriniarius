/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.PageText.TextRun.Letter;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Printed;

/**
 * A document as a reader sees it: lines, and in each line what is printed apart. Finds a value by what is printed beside, above or before
 * it, so that nobody has to compute positions.
 *
 * <p>
 * The words of one text stand close together, whether the PDF has them as one text or word by word. A cell is such a text. In a text
 * file, a cell is what its separators separate.
 * </p>
 *
 * <p>
 * Nothing is guessed: if a label is printed more than once and beside it stand different values, this fails and names the places, unless
 * the caller says which one counts. Values are different if the entry they are for reads something different from them.
 * </p>
 *
 * <p>
 * A part of a document, such as one of several settlements, is searched like a whole one.
 * </p>
 */
final class PrintedLines {

	/** How far apart words of one text are at most, by the height of a letter. */
	private static final float WORD_GAP = 1.5f;

	/** How far apart lines are at most that belong together, by the height of a letter. */
	static final float LINE_GAP = 4f;

	/** How far below its header a value is at most, by the height of a letter. */
	private static final float HEADER_GAP = 8f;

	/** How far edges of what is aligned may differ, in points. */
	static final float ALIGNED = 3f;

	/** What is printed to lead the eye from a label to its value, or a gap within a text. */
	private static final Pattern GAP = Pattern.compile("\\s{2,}|[._\u2026]{4,}|\\t");

	private static final Pattern WORD = Pattern.compile("\\S+");

	private static final Pattern THOUSANDS = Pattern.compile("(?<![\\d.,])\\d{1,3}(?: \\d{3})*$");

	private static final Pattern HUNDREDS = Pattern.compile("^\\d{3}(?!\\d)");

	/** A day without anything else. */
	private static final Pattern WHOLE_DAY = Pattern.compile("\\d{1,2}\\.\\d{1,2}\\.(?:(?:19|20)\\d{2}|\\d{2})?");

	/** A day with all digits of its year. */
	private static final Pattern WITH_YEAR = Pattern.compile("\\d{1,2}\\.\\d{1,2}\\.(?:19|20)\\d{2}");

	private static final Pattern BEGINS_WITH_DAY = Pattern.compile("\\d{2}\\.\\d{2}\\.(?:\\d{4}|\\d{2})?(?!\\d)");

	/** A word of letters only: one with digits goes on with what is before it, such as a reference. */
	private static final Pattern BEGINS_WITH_WORD = Pattern.compile("\\p{L}[\\p{L}.&'/-]+(?=\\s|$)");

	private static final int LONG_UNIT = 4;

	private static final Pattern LAST_AMOUNT = Pattern.compile("(?<![\\d.,+-])[+-]?(?:\\d{1,3}(?:\\.\\d{3})+|\\d+),\\d{2}(?: ?(?:[+-]|[SH]|EUR|\u20ac))?$");

	/** What belongs to a number beside it. */
	static final Pattern UNIT = Pattern.compile("[A-Z]{3}|Euro?|[\u20ac%$\u00a3+-]|S|H|Soll|Haben|St(?:\u00fcck|k|\u00fccke)?\\.?");

	/** Several lines of running text that belong to one search. */
	private static final int MAX_LINES = 8;

	private static final int MAX_QUOTED = 70;

	/** What ends a message about a text that is printed with several values. */
	static final String WHICH = "which: \"first\" or \"last\"";

	private static final String FIRST = "first";

	private static final String LAST = "last";

	/** A word in the middle of a sentence. Names have few of them. */
	private static final Pattern LOWER_WORD = Pattern.compile("(?<![\\p{L}\\d.-])\\p{Ll}{2,}(?![\\p{L}\\d])");

	/** How many of them make running text. */
	private static final int SENTENCE = 3;

	private static final Pattern DIGIT = Pattern.compile("\\d");

	/** A text that is printed apart from others. */
	record Cell(List<TextRun> parts) {

		String text() {
			return parts.stream().map(TextRun::text).collect(Collectors.joining(" "));
		}

		/** The whole text as one run. */
		TextRun run() {
			List<Letter> letters = new ArrayList<>();
			int offset = 0;
			for (TextRun part : parts) {
				for (Letter letter : letters(part)) {
					letters.add(new Letter(offset + letter.begin(), offset + letter.end(), letter.left(), letter.right()));
				}
				offset += part.text().length() + 1;
			}
			return new TextRun(text(), left(), parts.get(0).y(), right() - left(), parts.get(0).h(), letters);
		}

		float left() {
			return parts.get(0).x();
		}

		float right() {
			return parts.get(parts.size() - 1).right();
		}
	}

	/** A line of a page. */
	record Line(int page, float y, float height, List<Cell> cells) {

		String text() {
			return cells.stream().map(Cell::text).collect(Collectors.joining("  "));
		}
	}

	/** A part of the document in the order it is read: from a cell to the one before another cell. */
	record Area(int firstLine, int firstCell, int lastLine, int lastCell) {

		boolean contains(int line, int cell) {
			return (line > firstLine || line == firstLine && cell >= firstCell) && (line < lastLine || line == lastLine && cell < lastCell);
		}
	}

	/**
	 * A label where it is printed.
	 *
	 * @param isWhole
	 *        Whether it is the whole text, or is followed by a colon. Otherwise the text only begins with it.
	 * @param end
	 *        The first cell behind it.
	 * @param rest
	 *        What follows the label in its own cell.
	 * @param left
	 *        Where it begins.
	 * @param currency
	 *        The currency it ends with, <code>null</code> if there is none. It is that of a number without one.
	 */
	private record Label(int line, int cell, boolean isWhole, int end, String rest, float left, String currency) {

		Label(int line, int cell, boolean isWhole, int end, String rest, float left) {
			this(line, cell, isWhole, end, rest, left, null);
		}

		/** The number as if the currency stood beside it and not in its label. */
		Printed complete(Printed number) {
			return number == null || currency == null || number.currency() != null || number.isPercent() ? number
				: new Printed(number.value(), false, number.mark(), currency, currency + " " + number.text());
		}
	}

	/**
	 * A value where it is printed.
	 *
	 * @param key
	 *        What tells it from others.
	 * @param printed
	 *        What a message quotes.
	 * @param line
	 *        The line it is on.
	 * @param left
	 *        Where it begins.
	 */
	private record Found(Label label, String value, Object key, String printed, int line, float left) {

		/** A value on the line of its label, of which nobody asks where it begins. */
		Found(Label label, String value, Object key, String printed) {
			this(label, value, key, printed, label.line(), label.left());
		}
	}

	private final List<Line> _lines;

	private final boolean _isPdf;

	/**
	 * What the caller reads from a text: the text itself if there are several values in it, <code>null</code> if there is none. Is
	 * <code>null</code> itself if any text will do.
	 */
	private final Function<String, Object> _reader;

	/** The line a part begins with, <code>null</code> for a whole document. */
	private final String _title;

	/** Gets the lines on which something was found. */
	private final Set<Line> _places;

	private PrintedLines(List<Line> lines, boolean isPdf) {
		this(lines, isPdf, null, null, new HashSet<>());
	}

	private PrintedLines(List<Line> lines, boolean isPdf, Function<String, Object> reader, String title, Set<Line> places) {
		_places = places;
		_lines = lines;
		_isPdf = isPdf;
		_reader = reader;
		_title = title;
	}

	/**
	 * The same lines for somebody who searches a day, a number or something else that can be read from a text.
	 *
	 * @param places
	 *        Gets the lines on which something is found.
	 */
	PrintedLines readAs(Function<String, Object> reader, Set<Line> places) {
		return new PrintedLines(_lines, _isPdf, reader, _title, places);
	}

	/** The lines of a document, a page or a region. */
	static PrintedLines of(Object source) {
		return switch (source) {
			case DocumentText document -> document.lines();
			case PrintedLines part -> part;
			case PageText page -> new PrintedLines(lines(page, 0), true);
			case PageRegion region -> new PrintedLines(lines(region, 0), true);
			case String text -> new PrintedLines(plain(text), false);
			case null -> throw ParseBlockException.missing("There is no text to search in");
			default -> throw new ParseBlockException("A document or a text is expected to search in, found " + source);
		};
	}

	/** The lines of a whole PDF. */
	static PrintedLines ofPages(List<PageText> pages) {
		List<Line> lines = new ArrayList<>();
		for (int n = 0; n < pages.size(); n++) {
			lines.addAll(lines(pages.get(n), n));
		}
		return new PrintedLines(lines, true);
	}

	/** The lines of a text file with separated values. */
	static PrintedLines ofText(String text) {
		char separator = ' ';
		int most = 0;
		for (char candidate : new char[] { ';', '\t', '|', ',' }) {
			int count = text.lines().mapToInt(line -> (int) line.chars().filter(c -> c == candidate).count()).max().orElse(0);
			if (count > 0 && (most == 0 || most == 1 && count > 1)) {
				separator = candidate;
				most = count;
			}
		}
		if (most == 0) {
			return new PrintedLines(plain(text), false);
		}
		List<Line> lines = new ArrayList<>();
		for (List<String> record : CsvText.parse(text, separator, '"').records()) {
			if (record.stream().allMatch(String::isBlank)) {
				continue;
			}
			List<Cell> cells = new ArrayList<>();
			for (int n = 0; n < record.size(); n++) {
				cells.add(new Cell(List.of(new TextRun(record.get(n).strip(), n * 100, lines.size(), 50, 1))));
			}
			lines.add(new Line(0, lines.size(), 1, cells));
		}
		return new PrintedLines(lines, false);
	}

	private static List<Line> plain(String text) {
		List<Line> lines = new ArrayList<>();
		text.lines().filter(line -> !line.isBlank())
			.forEach(line -> lines.add(new Line(0, lines.size(), 1, List.of(new Cell(List.of(new TextRun(line.strip(), 0, lines.size(), 50, 1)))))));
		return lines;
	}

	private static List<Line> lines(PageText page, int number) {
		return lines(PageRegion.of(page, null, null, null, null), number);
	}

	private static List<Line> lines(PageRegion region, int number) {
		List<Line> result = new ArrayList<>();
		for (List<TextRun> runs : region.page().linesInRegion(region.area())) {
			List<Cell> cells = cells(runs);
			if (!cells.isEmpty()) {
				float height = (float) cells.stream().flatMap(cell -> cell.parts().stream()).mapToDouble(TextRun::h).max().orElse(1);
				result.add(new Line(number, runs.get(0).y(), height, cells));
			}
		}
		return result;
	}

	private static List<Cell> cells(List<TextRun> runs) {
		List<Cell> result = new ArrayList<>();
		List<TextRun> cell = null;
		TextRun before = null;
		for (TextRun run : runs) {
			List<TextRun> parts = parts(run);
			for (TextRun part : parts) {
				// Between two parts of one run there is a gap.
				if (before == null || part != parts.get(0) || part.x() - before.right() >= WORD_GAP * Math.max(1, part.h())) {
					cell = new ArrayList<>();
					result.add(new Cell(cell));
				}
				cell.add(part);
				before = part;
			}
		}
		return result;
	}

	/** The texts of a run that has gaps itself: printed ones, or a blank that is followed by a word far from it. */
	private static List<TextRun> parts(TextRun run) {
		String text = run.text();
		List<Integer> begins = new ArrayList<>(List.of(Integer.valueOf(0)));
		for (int n = 1; n < run.letters().size(); n++) {
			Letter letter = run.letters().get(n);
			if (letter.left() - run.letters().get(n - 1).right() >= WORD_GAP * Math.max(1, run.h())) {
				begins.add(Integer.valueOf(letter.begin()));
			}
		}
		if (begins.size() > 1) {
			begins.add(Integer.valueOf(text.length()));
			return IntStream.range(1, begins.size()).mapToObj(n -> part(run, begins.get(n - 1).intValue(), begins.get(n).intValue())).flatMap(part -> printedGaps(part).stream()).toList();
		}
		return printedGaps(run);
	}

	private static List<TextRun> printedGaps(TextRun run) {
		String text = run.text();
		Matcher gap = GAP.matcher(text);
		if (!gap.find()) {
			return text.isBlank() ? List.of() : List.of(run);
		}
		List<TextRun> result = new ArrayList<>();
		int begin = 0;
		while (begin < text.length()) {
			boolean hasMore = gap.find(begin);
			int end = hasMore ? gap.start() : text.length();
			if (!text.substring(begin, end).isBlank()) {
				result.add(part(run, begin, end));
			}
			begin = hasMore ? gap.end() : text.length();
		}
		return result;
	}

	/** The part of a run between two of its characters. */
	static TextRun part(TextRun run, int begin, int end) {
		String text = run.text();
		int from = begin;
		int to = end;
		while (from < to && Character.isWhitespace(text.charAt(from))) {
			from++;
		}
		while (to > from && Character.isWhitespace(text.charAt(to - 1))) {
			to--;
		}
		float left = position(run, from, false);
		List<Letter> letters = new ArrayList<>();
		for (Letter letter : run.letters()) {
			int first = Math.max(from, letter.begin());
			int last = Math.min(to, letter.end());
			if (first < last) {
				letters.add(new Letter(first - from, last - from, position(run, first, false), position(run, last, true)));
			}
		}
		return new TextRun(text.substring(from, to), left, run.y(), position(run, to, true) - left, run.h(), letters);
	}

	/** The letters of a run. If nobody knows where they stand, all of them share its width. */
	private static List<Letter> letters(TextRun run) {
		return run.letters().isEmpty() ? List.of(new Letter(0, run.text().length(), run.x(), run.right())) : run.letters();
	}

	/**
	 * Where a character of the run begins. If nobody knows, by its share of the characters.
	 *
	 * @param isEnd
	 *        Whether the end of the character before it is meant.
	 */
	static float position(TextRun run, int index, boolean isEnd) {
		for (Letter letter : letters(run)) {
			if (index < letter.end() || isEnd && index == letter.end()) {
				return letter.left() + Math.max(0, index - letter.begin()) * (letter.right() - letter.left()) / Math.max(1, letter.end() - letter.begin());
			}
		}
		return run.right();
	}

	/**
	 * Takes a text apart that begins in one column and goes on in the next one, though there is no gap to be seen: a complete value stands
	 * before the place where the next column begins, with a blank behind it or without.
	 *
	 * @param edge
	 *        Where the next column begins.
	 * @param isExact
	 *        Whether other texts of the column begin there. Otherwise only its header does.
	 * @return The run alone if it is one text.
	 */
	static List<TextRun> divided(TextRun run, float edge, boolean isExact) {
		// Without the positions of the letters, they are known only roughly.
		int roughly = run.letters().isEmpty() ? 2 : 1;
		float tolerance = Math.max(ALIGNED, run.h()) * roughly;
		if (run.x() >= edge - ALIGNED || run.right() <= edge) {
			return List.of(run);
		}
		int inner = innerBegin(run, edge, isExact);
		// Behind a whole day another text follows for certain, and its header may stand a little beside it.
		float within = inner >= 0 && WHOLE_DAY.matcher(run.text().substring(0, inner)).matches() ? tolerance : ALIGNED * roughly;
		if (inner >= 0 && Math.abs(position(run, inner, false) - edge) <= within) {
			return List.of(part(run, 0, inner), part(run, inner, run.text().length()));
		}
		int begin = nearest(run, edge);
		if (run.x() >= edge - tolerance || begin < 0 || Math.abs(position(run, begin, false) - edge) > tolerance) {
			return List.of(run);
		}
		String before = run.text().substring(0, begin).strip();
		String rest = run.text().substring(begin);
		return ValueParsers.isNumeric(before) && !isOneValue(before, rest) ? List.of(part(run, 0, begin), part(run, begin, run.text().length())) : List.of(run);
	}

	/**
	 * Where a text and a value touch each other next to the given position: a day or a number the text begins with is complete and a
	 * word follows, or a day follows a word. <code>-1</code> if there is no such place.
	 */
	private static int innerBegin(TextRun run, float edge, boolean isExact) {
		String text = run.text();
		int result = -1;
		if (WITH_YEAR.matcher(text).matches()) {
			// One value, also where a column begins within it.
			return result;
		}
		for (int n = 1; n < text.length(); n++) {
			if (!Character.isWhitespace(text.charAt(n)) && !Character.isWhitespace(text.charAt(n - 1)) && isInnerBegin(text, n, isExact && Math.abs(position(run, n, false) - edge) < 1)
				&& (result < 0 || Math.abs(position(run, n, false) - edge) < Math.abs(position(run, result, false) - edge))) {
				result = n;
			}
		}
		return result;
	}

	/** Where a text begins next to the given position that touches the value before it, <code>null</code> if there is none. */
	static Float touching(TextRun run, float edge) {
		int begin = run.letters().isEmpty() ? -1 : innerBegin(run, edge, false);
		return begin < 0 ? null : Float.valueOf(position(run, begin, false));
	}

	private static boolean isInnerBegin(String text, int index, boolean isAligned) {
		String before = text.substring(0, index);
		String rest = text.substring(index);
		if (WHOLE_DAY.matcher(before).matches()) {
			// Behind all digits of the year, no digit belongs to the day. Before that, one may if both together are a value, unless a text begins exactly there.
			return Character.isLetter(rest.charAt(0)) || BEGINS_WITH_DAY.matcher(rest).lookingAt()
				|| Character.isDigit(rest.charAt(0)) && (isAligned || WITH_YEAR.matcher(before).matches() || !WHOLE_DAY.matcher(text.split("\\s", 2)[0]).matches());
		}
		if (Character.isLetter(before.charAt(index - 1))) {
			return BEGINS_WITH_DAY.matcher(rest).lookingAt();
		}
		Matcher word = BEGINS_WITH_WORD.matcher(rest);
		// One short word alone may be a unit nobody knows here, unless the other texts begin exactly there.
		return ValueParsers.isNumber(before) && Character.isDigit(before.charAt(index - 1)) && word.lookingAt() && !UNIT.matcher(word.group()).matches()
			&& (isAligned || word.end() < rest.length() || word.end() > LONG_UNIT);
	}

	/** The amount a text ends with, though it is no part of it, by where it begins. <code>-1</code> if there is none. */
	static int lastAmount(String text) {
		Matcher amount = LAST_AMOUNT.matcher(text);
		return amount.find() && amount.start() > 0 && !ValueParsers.isNumeric(text.substring(0, amount.start()).strip()) ? amount.start() : -1;
	}

	/** Where the digits of an amount end, which are aligned if a sign or a currency follows only some of them. */
	static float endOfDigits(TextRun run) {
		int end = run.text().length();
		while (end > 0 && !Character.isDigit(run.text().charAt(end - 1))) {
			end--;
		}
		return position(run, end, true);
	}

	/** Whether two texts are a number with its unit, or one with a blank between its thousands. */
	static boolean isOneValue(String before, String rest) {
		return ValueParsers.isNumeric(before + " " + rest) && !ValueParsers.isNumeric(rest) || THOUSANDS.matcher(before).find() && HUNDREDS.matcher(rest).find();
	}

	/** The beginning of the word that begins next to the given position, not of the first one. <code>-1</code> if there is no other. */
	static int nearest(TextRun run, float edge) {
		int result = -1;
		Matcher word = WORD.matcher(run.text());
		while (word.find()) {
			if (word.start() > 0 && (result < 0 || Math.abs(position(run, word.start(), false) - edge) < Math.abs(position(run, result, false) - edge))) {
				result = word.start();
			}
		}
		return result;
	}

	List<Line> lines() {
		return _lines;
	}

	boolean isPdf() {
		return _isPdf;
	}

	// Where to search

	/**
	 * The part of the document behind the first text of the one kind and before the next of the other.
	 *
	 * @param after
	 *        <code>null</code> for the beginning of the document.
	 * @param before
	 *        <code>null</code> for the end of the document, as if it is not printed there.
	 */
	Area area(String after, String before) {
		int line = 0;
		int cell = 0;
		if (after != null) {
			int[] place = place(after, 0, 0);
			line = place[0];
			cell = place[1] + 1;
		}
		if (before == null) {
			return new Area(line, cell, _lines.size(), 0);
		}
		int[] end = find(before, line, cell);
		return end == null ? new Area(line, cell, _lines.size(), 0) : new Area(line, cell, end[0], end[1]);
	}

	private int[] place(String text, int line, int cell) {
		int[] result = find(text, line, cell);
		if (result == null) {
			throw ParseBlockException.missing("'" + text + "' is not printed" + (line + cell > 0 ? " behind the other text" : ""));
		}
		return result;
	}

	/** The line and the cell the text is printed in: as a label, or else anywhere. <code>null</code> if it is not. */
	private int[] find(String text, int line, int cell) {
		Pattern label = label(text);
		Pattern words = words(text);
		for (boolean isLabel : new boolean[] { true, false }) {
			for (int n = line; n < _lines.size(); n++) {
				List<Cell> cells = _lines.get(n).cells();
				for (int c = n == line ? cell : 0; c < cells.size(); c++) {
					if (isLabel ? at(n, c, label, text) != null : words.matcher(cells.get(c).text()).find()) {
						return new int[] { n, c };
					}
				}
			}
		}
		return null;
	}

	/** Whether the words are printed, in one text. */
	boolean has(String text) {
		Pattern words = words(text);
		return _lines.stream().anyMatch(line -> words.matcher(line.text()).find());
	}

	// Parts

	/**
	 * The parts that begin with one of the texts, each up to the next one.
	 *
	 * @param above
	 *        How many lines above such a text belong to its part, too.
	 */
	List<PrintedLines> parts(Collection<String> texts, int above, Area area) {
		List<Integer> begins = new ArrayList<>();
		boolean hasColon = false;
		for (int n = area.firstLine(); n <= Math.min(area.lastLine(), _lines.size() - 1); n++) {
			Integer line = Integer.valueOf(n);
			int cells = _lines.get(n).cells().size();
			for (String text : texts) {
				if (IntStream.range(0, cells).filter(cell -> area.contains(line.intValue(), cell)).mapToObj(cell -> at(line.intValue(), cell, label(text), text)).anyMatch(Objects::nonNull)) {
					begins.add(line);
					hasColon |= text.strip().endsWith(":") && hasColon(n, text);
					break;
				}
			}
		}
		if (hasColon) {
			// The same word without the colon is something else, such as a header.
			begins.removeIf(line -> texts.stream().noneMatch(text -> hasColon(line.intValue(), text)));
		}
		if (begins.isEmpty()) {
			throw ParseBlockException.missing("no text begins with '" + String.join("' / '", texts) + "'");
		}
		List<PrintedLines> result = new ArrayList<>();
		int end = area.lastCell() > 0 ? Math.min(_lines.size(), area.lastLine() + 1) : area.lastLine();
		for (int n = begins.size() - 1; n >= 0; n--) {
			int line = begins.get(n).intValue();
			int first = Math.max(n == 0 ? area.firstLine() : begins.get(n - 1).intValue() + 1, line - above);
			result.add(0, new PrintedLines(_lines.subList(first, end), _isPdf, _reader, _lines.get(line).text(), _places));
			end = first;
		}
		return result;
	}

	private boolean hasColon(int line, String text) {
		return Pattern.compile(words(text).pattern() + "\\s*:", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(_lines.get(line).text()).find();
	}

	/** One part of those that begin with the same number, since what is about one thing may go on after something else or on the next page. */
	static List<PrintedLines> together(Collection<PrintedLines> parts) {
		Map<Object, List<PrintedLines>> same = new LinkedHashMap<>();
		// A title alone does not say that it is the same thing.
		parts.forEach(part -> same.computeIfAbsent(part._title != null && DIGIT.matcher(part._title).find() ? part._title : part, key -> new ArrayList<>()).add(part));
		return same.values().stream().map(all -> all.size() == 1 ? all.get(0)
			: new PrintedLines(all.stream().flatMap(part -> part._lines.stream()).toList(), all.get(0)._isPdf, all.get(0)._reader, all.get(0)._title, all.get(0)._places)).toList();
	}

	/** The first line, for a message. */
	@Override
	public String toString() {
		return _title != null ? _title : _lines.isEmpty() ? "" : _lines.get(0).text();
	}

	/**
	 * The ISINs that are printed apart: beside a label, below a header or in a table, but not within running text. One entry for each
	 * place, with the line.
	 */
	List<Map.Entry<String, String>> securities() {
		List<Map.Entry<String, String>> result = new ArrayList<>();
		for (int n = 0; n < _lines.size(); n++) {
			for (Cell cell : _lines.get(n).cells()) {
				String isin = ValueParsers.findIsin(cell.text());
				if (isin != null && !isSentence(cell.text()) && !goesOn(n)) {
					result.add(Map.entry(isin, _lines.get(n).text()));
				}
			}
		}
		return result;
	}

	/**
	 * Gives all texts.
	 *
	 * @param texts
	 *        Gets each text with the sentence it is in, <code>null</code> for one that is printed apart.
	 */
	void texts(Predicate<Line> isIncluded, BiConsumer<Cell, String> texts) {
		for (int n = 0; n < _lines.size(); n++) {
			Line line = _lines.get(n);
			if (isIncluded.test(line)) {
				boolean goesOn = goesOn(n);
				for (Cell cell : line.cells()) {
					texts.accept(cell, !goesOn && !isSentence(cell.text()) ? null : (goesOn ? _lines.get(n - 1).text() + " " : "") + paragraph(n).replaceAll("\\s+", " "));
				}
			}
		}
	}

	private static boolean isSentence(String text) {
		return LOWER_WORD.matcher(text).results().count() >= SENTENCE;
	}

	/** Whether the line is the next one of a sentence. */
	private boolean goesOn(int index) {
		Line line = _lines.get(index);
		Line before = index == 0 ? null : _lines.get(index - 1);
		return before != null && _isPdf && line.cells().size() == 1 && before.cells().size() == 1 && before.page() == line.page()
			&& line.y() - before.y() <= LINE_GAP * before.height() && Math.abs(line.cells().get(0).left() - before.cells().get(0).left()) <= ALIGNED
			&& isSentence(before.text()) && !before.text().matches("(?s).*[.:!?]\\s*");
	}

	// Labels

	private static String cleaned(String label) {
		String result = label == null ? "" : label.strip().replaceAll("[\\s:]+$", "");
		if (result.isEmpty()) {
			throw new ParseBlockException("An empty text cannot be searched");
		}
		return result;
	}

	/** The words of the text, whatever is between them, and not as a part of other words. */
	private static Pattern words(String text) {
		String words = quoted(cleaned(text));
		return Pattern.compile((startsWithWord(text) ? "(?<![\\p{L}\\p{N}])" : "") + words, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	private static Pattern label(String text) {
		// Signs before the first word belong to no label: a dash, an asterisk, a sign of a calculation.
		return Pattern.compile("^" + (startsWithWord(text) ? "[^\\p{L}\\p{N}]*" : "") + quoted(cleaned(text)), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	private static String quoted(String text) {
		String words = Stream.of(text.split("\\s+")).map(Pattern::quote).collect(Collectors.joining("\\s+"));
		return words + (Character.isLetterOrDigit(text.charAt(text.length() - 1)) ? "(?![\\p{L}\\p{N}])" : "");
	}

	private static boolean startsWithWord(String text) {
		return Character.isLetterOrDigit(text.strip().charAt(0));
	}

	/** The label if it is printed there, also over several cells. */
	private Label at(int line, int cell, Pattern label, String text) {
		List<Cell> cells = _lines.get(line).cells();
		int words = text.strip().split("\\s+").length;
		StringBuilder printed = new StringBuilder();
		for (int n = cell; n < cells.size() && n < cell + words; n++) {
			printed.append(n == cell ? "" : " ").append(cells.get(n).text());
			Matcher matcher = label.matcher(printed);
			if (matcher.find()) {
				// A mark for a footnote is no part of the text.
				String rest = printed.substring(matcher.end()).replaceFirst("^\\s*[*\u00b9\u00b2\u00b3]+", "").strip();
				return new Label(line, cell, rest.isEmpty() || rest.startsWith(":"), n + 1, rest.replaceFirst("^[\\s:]+", ""), cells.get(cell).left(),
					ValueParsers.currencyAtEnd(matcher.group()));
			}
		}
		return null;
	}

	/** The labels that stand close behind another text, but were printed by themselves. */
	private List<Label> inner(String text, Area area) {
		Pattern label = label(text);
		List<Label> result = new ArrayList<>();
		for (int n = area.firstLine(); n <= Math.min(area.lastLine(), _lines.size() - 1); n++) {
			List<Cell> cells = _lines.get(n).cells();
			for (int c = 0; c < cells.size(); c++) {
				List<TextRun> parts = cells.get(c).parts();
				for (int p = 1; p < parts.size() && area.contains(n, c); p++) {
					Matcher matcher = label.matcher(new Cell(parts.subList(p, parts.size())).text());
					if (matcher.find()) {
						String rest = matcher.replaceFirst("").strip();
						result.add(new Label(n, c, rest.isEmpty() || rest.startsWith(":"), c + 1, rest.replaceFirst("^[\\s:]+", ""), parts.get(p).x()));
					}
				}
			}
		}
		return result;
	}

	private List<Label> labels(String text, Area area) {
		Pattern label = label(text);
		List<Label> result = new ArrayList<>();
		for (int n = area.firstLine(); n <= Math.min(area.lastLine(), _lines.size() - 1); n++) {
			int cells = _lines.get(n).cells().size();
			for (int c = 0; c < cells; c++) {
				Label found = area.contains(n, c) ? at(n, c, label, text) : null;
				if (found != null) {
					result.add(found);
				}
			}
		}
		return result;
	}

	/**
	 * The one value of a label.
	 *
	 * @param texts
	 *        Labels for the same thing. The first one that is printed counts.
	 * @param reader
	 *        Gives the value of a label where it is printed, <code>null</code> if it has none there.
	 * @param where
	 *        Where the value was expected, for a message.
	 * @param which
	 *        Which one of several, see {@link #only}.
	 */
	private Found one(Collection<String> texts, Area area, Function<Label, Found> reader, String where, String which) {
		String nothing = null;
		for (String text : texts) {
			List<Label> labels = labels(text, area);
			Found found = one(text, labels, reader, which);
			if (found == null) {
				List<Label> inner = inner(text, area);
				found = one(text, inner, reader, which);
				labels = labels.isEmpty() ? inner : labels;
			}
			if (found != null) {
				return found;
			}
			if (nothing == null) {
				nothing = labels.isEmpty() ? notFound(text, area) : nothingThere(text, labels.get(0), where);
			}
		}
		throw ParseBlockException.missing(nothing);
	}

	/** A label that is a whole text comes before one a text only begins with, and one with a value of the expected type before others. */
	private Found one(String text, List<Label> labels, Function<Label, Found> reader, String which) {
		List<Found> all = labels.stream().map(reader).filter(Objects::nonNull).toList();
		for (boolean isRead : new boolean[] { true, false }) {
			for (boolean isWhole : new boolean[] { true, false }) {
				List<Found> found = all.stream().filter(value -> value.label().isWhole() == isWhole && (!isRead || isRead(value))).toList();
				if (!found.isEmpty()) {
					return only(found, which, "'" + text + "' is printed with different values: ", "Use a longer label");
				}
			}
		}
		return null;
	}

	private boolean isRead(Found found) {
		return _reader != null && _reader.apply(found.value()) != null;
	}

	/** Whether exactly what is searched can be read from the text. */
	private boolean isValue(String text) {
		return _reader != null && !text.isEmpty() && _reader.apply(text) instanceof Object value && !value.equals(text);
	}

	/**
	 * The one value of those that were found.
	 *
	 * @param which
	 *        <code>first</code> or <code>last</code>, <code>null</code> if there must not be several.
	 */
	private Found only(List<Found> all, String which, String problem, String advice) {
		if (which != null) {
			return switch (which) {
				case FIRST -> all.get(0);
				case LAST -> all.get(all.size() - 1);
				default -> throw new ParseBlockException("which: is \"first\" or \"last\", found '" + which + "'");
			};
		}
		Map<Object, Found> different = new LinkedHashMap<>();
		all.forEach(value -> different.putIfAbsent(isRead(value) ? _reader.apply(value.value()) : value.key(), value));
		if (different.size() == 1) {
			return all.get(0);
		}
		throw new ParseBlockException(problem + different.values().stream().limit(4).map(value -> quote(value.printed()) + place(value.label())).collect(Collectors.joining(", "))
			+ ". " + advice + ", after: or before: with a text that is printed between them, " + WHICH);
	}

	private Found placed(Found found) {
		_places.add(_lines.get(found.line()));
		return found;
	}

	/** The amounts of money that are printed apart. */
	List<Printed> money() {
		List<Printed> result = new ArrayList<>();
		texts(line -> true, (cell, sentence) -> {
			if (sentence == null && ValueParsers.isNumeric(cell.text())) {
				ValueParsers.printed(cell.text()).stream().filter(number -> number.isMoney() && number.value().signum() != 0).forEach(result::add);
			}
		});
		return result;
	}

	/** The values of the labels, one for each place where they are printed, if they can be read. */
	List<Object> all(Collection<String> texts, String function) {
		Area area = area(null, null);
		return texts.stream().flatMap(text -> labels(text, area).stream()).filter(Label::isWhole).map(label -> switch (function) {
			case "LineAmount" -> endOfLine(label);
			case "TextBelow" -> belowHeader(label);
			default -> besideLabel(label);
		}).filter(Objects::nonNull).filter(this::isRead).map(found -> _reader.apply(found.value())).toList();
	}

	private String place(Label label) {
		String page = _isPdf ? " on page " + (_lines.get(label.line()).page() + 1) : "";
		return page + (label.line() == 0 ? "" : " below " + quote(_lines.get(label.line() - 1).text()));
	}

	private static String quote(String text) {
		return "'" + (text.length() > MAX_QUOTED ? text.substring(0, MAX_QUOTED) + "\u2026" : text) + "'";
	}

	/** Says where the text is printed instead. */
	private String notFound(String text, Area area) {
		Pattern words = words(text);
		for (int n = area.firstLine(); n <= Math.min(area.lastLine(), _lines.size() - 1); n++) {
			for (Cell cell : _lines.get(n).cells()) {
				Matcher matcher = words.matcher(cell.text());
				if (matcher.find()) {
					String from = cell.text().substring(Math.max(0, matcher.start() - 20));
					return "no text begins with '" + text + "', but it is printed within " + quote(from) + ": use bankTextAfter";
				}
			}
		}
		return "'" + text + "' is not printed";
	}

	private String nothingThere(String text, Label label, String where) {
		String below = below(label);
		return "there is no value " + where + " '" + text + "'" + (below == null || where.startsWith("below") ? "" : ", but below it: " + quote(below) + " (bankTextBelow)");
	}

	// Values

	/**
	 * The text beside a label: what follows it in the same text, or else the next text on the line.
	 *
	 * @param most
	 *        On how many lines it may be printed.
	 */
	String beside(Collection<String> labels, Area area, String which, int most) {
		return whole(placed(one(labels, area, this::besideLabel, "beside", which)), most);
	}

	/** The value with what is printed close below it and begins where it does. A line with another label at the edge of this one ends it. */
	private String whole(Found found, int most) {
		StringBuilder result = new StringBuilder(found.value());
		for (int n = found.line() + 1; _isPdf && n < Math.min(_lines.size(), found.line() + most); n++) {
			Line line = _lines.get(n);
			Line before = _lines.get(n - 1);
			Cell next = line.cells().stream().filter(cell -> Math.abs(cell.left() - found.left()) <= ALIGNED).findFirst().orElse(null);
			boolean hasLabel = found.left() - found.label().left() > ALIGNED && line.cells().stream().anyMatch(cell -> Math.abs(cell.left() - found.label().left()) <= ALIGNED);
			if (next == null || hasLabel || line.page() != before.page() || line.y() - before.y() > LINE_GAP * before.height()) {
				break;
			}
			result.append('\n').append(next.text());
		}
		return result.toString();
	}

	private Found besideLabel(Label label) {
		List<Cell> cells = _lines.get(label.line()).cells();
		int next = label.end();
		float left = !label.rest().isEmpty() ? restOf(cells.get(next - 1), label.rest()) : next < cells.size() ? cells.get(next).left() : 0;
		String value = !label.rest().isEmpty() ? label.rest() : next < cells.size() ? cells.get(next++).text().replaceFirst("^:\\s*", "") : "";
		if (value.isEmpty() && next < cells.size() && _isPdf) {
			// The colon was printed apart.
			left = cells.get(next).left();
			value = cells.get(next++).text();
		}
		String behind = next < cells.size() && _isPdf ? cells.get(next).text() : "";
		if (UNIT.matcher(value).matches() && ValueParsers.isNumeric(behind) || UNIT.matcher(behind).matches() && ValueParsers.isNumeric(value)) {
			// A currency in a column of its own.
			value += " " + behind;
		}
		if (label.currency() != null && ValueParsers.isNumeric(value) && ValueParsers.printed(value).size() == 1) {
			value = label.complete(ValueParsers.printed(value).get(0)).text();
		}
		return value.isBlank() ? null : new Found(label, value.strip(), value.strip(), value.strip(), label.line(), left);
	}

	/** Where the text begins that ends a cell. */
	private static float restOf(Cell cell, String rest) {
		TextRun run = cell.run();
		return position(run, Math.max(0, run.text().stripTrailing().length() - rest.length()), false);
	}

	/**
	 * The text below a header.
	 *
	 * @param most
	 *        On how many lines it may be printed.
	 */
	String below(Collection<String> headers, Area area, String which, int most) {
		return whole(placed(one(headers, area, this::belowHeader, "below", which)), most);
	}

	private String below(Label label) {
		Found found = belowHeader(label);
		return found == null ? null : found.value();
	}

	private Found belowHeader(Label label) {
		Line header = _lines.get(label.line());
		float left = label.left();
		float right = header.cells().get(label.end() - 1).right();
		float next = label.end() < header.cells().size() ? header.cells().get(label.end()).left() : Float.MAX_VALUE;
		for (int n = label.line() + 1; n < _lines.size(); n++) {
			Line line = _lines.get(n);
			if (line.page() != header.page() || line.y() - header.y() > (_isPdf ? HEADER_GAP * header.height() : 1)) {
				return null;
			}
			for (Cell candidate : line.cells()) {
				if (candidate.left() < right && candidate.right() > left || Math.abs(candidate.left() - left) < ALIGNED || Math.abs(candidate.right() - right) < ALIGNED) {
					String value = below(line, candidate, left, next);
					if (!value.isEmpty()) {
						return new Found(label, value, value, value, n, restOf(candidate, candidate.text().substring(Math.max(0, candidate.text().indexOf(value)))));
					}
				}
			}
			if (!_isPdf) {
				return null;
			}
		}
		return null;
	}

	/** What of a cell stands between two edges. */
	private static String below(Line line, Cell cell, float left, float next) {
		// Of a text that reaches below the next header, too, what is before that one.
		List<TextRun> parts = cell.parts().stream().map(part -> {
			List<TextRun> divided = divided(part, left, false);
			return divided.get(divided.size() - 1);
		}).flatMap(part -> divided(part, next, false).stream()).filter(part -> part.x() < next - ALIGNED).toList();
		String all = text(parts);
		List<TextRun> under = parts.stream().filter(part -> part.right() > left).toList();
		boolean isBeside = !under.isEmpty() && under.size() < parts.size() && ValueParsers.isNumeric(all);
		// Several numbers close to each other, of which the first ones stand before the header.
		String result = isBeside ? text(under) : all;
		if (UNIT.matcher(result).matches()) {
			// A currency with its number apart from it.
			int index = line.cells().indexOf(cell) + 1;
			TextRun behind = index < line.cells().size() ? line.cells().get(index).parts().get(0) : null;
			return behind != null && behind.x() < next - ALIGNED && ValueParsers.isNumeric(behind.text()) ? result + " " + behind.text() : all;
		}
		return result;
	}

	private static String text(List<TextRun> parts) {
		return parts.stream().map(TextRun::text).collect(Collectors.joining(" ")).strip();
	}

	/**
	 * What follows some words, wherever they are printed: the rest of the line and, on a page, the next line, or everything up to other words.
	 *
	 * @param end
	 *        The words the text ends before, <code>null</code> for none. Without effect if they do not follow.
	 */
	String after(Collection<String> texts, String end, Area area, String which) {
		for (String text : texts) {
			Pattern words = words(text);
			List<Found> found = new ArrayList<>();
			for (int n = area.firstLine(); n <= Math.min(area.lastLine(), _lines.size() - 1); n++) {
				if (!area.contains(n, 0) && !area.contains(n, Integer.MAX_VALUE - 1)) {
					continue;
				}
				String paragraph = paragraph(n);
				Matcher matcher = words.matcher(paragraph);
				int length = _lines.get(n).text().length();
				int from = 0;
				while (matcher.find(from) && matcher.start() < length) {
					String rest = paragraph.substring(matcher.end());
					String ofLine = following(rest, end, 1);
					// The value may stand on this line alone, and the next one has others.
					String value = _isPdf && !isValue(ofLine) ? following(rest, end, 2) : ofLine;
					if (!value.isEmpty()) {
						int line = n + 1 == _lines.size() || _lines.get(n).text().replaceAll("\\s+", " ").contains(value) ? n : n + 1;
						found.add(new Found(new Label(n, 0, false, 0, "", 0), value, value, value, line, 0));
					}
					from = matcher.end();
				}
			}
			List<Found> read = found.stream().filter(this::isRead).toList();
			if (!found.isEmpty()) {
				return placed(only(read.isEmpty() ? found : read, which, "'" + text + "' is printed before different texts: ", "Use more of the words before the value")).value();
			}
		}
		throw ParseBlockException.missing("'" + String.join("' / '", texts) + "' is not printed before a text");
	}

	private static String following(String rest, String end, int lines) {
		String value = rest;
		boolean isEnded = false;
		if (end != null) {
			Matcher matcher = words(end).matcher(value);
			isEnded = matcher.find();
			value = isEnded ? value.substring(0, matcher.start()) : value;
		}
		value = value.replaceFirst("^[\\s:]+", "");
		// The value may stand at the beginning of the next line, but not later.
		return (isEnded ? value : value.lines().limit(lines).collect(Collectors.joining("\n"))).replaceAll("\\s+", " ").strip();
	}

	/** The line with those that go on below it. */
	private String paragraph(int first) {
		StringBuilder result = new StringBuilder(_lines.get(first).text());
		for (int n = first + 1; n < Math.min(_lines.size(), first + MAX_LINES); n++) {
			Line line = _lines.get(n);
			Line before = _lines.get(n - 1);
			if (line.page() != before.page() || _isPdf && (line.y() - before.y() > LINE_GAP * before.height()
				|| Math.abs(line.cells().get(0).left() - _lines.get(first).cells().get(0).left()) > ALIGNED)) {
				break;
			}
			result.append('\n').append(line.text());
		}
		return result.toString();
	}

	/** The amount at the end of the line that begins with a label, as it is printed: with its sign and its currency. */
	String amount(Collection<String> labels, Area area, String which) {
		return placed(one(labels, area, this::endOfLine, "at the end of the line of", which)).value();
	}

	private Found endOfLine(Label label) {
		Printed amount = lastAmount(label);
		return amount == null ? null : new Found(label, amount.text(), amount.value().stripTrailingZeros(), _lines.get(label.line()).text());
	}

	private Printed lastAmount(Label label) {
		return lastAmount(label, _lines.get(label.line()).cells());
	}

	/** The last number behind the label, <code>null</code> if there is none. */
	private Printed lastAmount(Label label, List<Cell> cells) {
		StringBuilder rest = new StringBuilder(label.rest());
		List<Printed> before = new ArrayList<>();
		for (int n = label.end(); n < cells.size(); n++) {
			String text = cells.get(n).text();
			if (startsText(text) && !numbers(rest.toString()).isEmpty()) {
				before.addAll(numbers(rest.toString()));
				rest.setLength(0);
			}
			rest.append("  ").append(text);
		}
		List<Printed> last = numbers(rest.toString());
		if (last.isEmpty()) {
			last = before;
		} else if (!before.isEmpty() && before.get(before.size() - 1).value().compareTo(last.get(last.size() - 1).value()) != 0) {
			throw new ParseBlockException("Another text with an amount follows on the line: " + quote(_lines.get(label.line()).text())
				+ ". For the value directly beside the label, use bankTextBeside");
		}
		return last.isEmpty() ? null : label.complete(last.get(last.size() - 1));
	}

	private static List<Printed> numbers(String text) {
		return ValueParsers.printed(text).stream().filter(number -> !number.isPercent()).toList();
	}

	/** Whether the cell is no number with its unit, and so may be the label of the next one. */
	private static boolean startsText(String text) {
		return text.chars().filter(Character::isLetter).count() > 2 && !ValueParsers.isNumeric(text) && !UNIT.matcher(text).matches();
	}

	/**
	 * The amounts at the end of all lines that begin with one of the labels, in the order of the lines.
	 *
	 * @return The label and the amount of each.
	 */
	List<Map.Entry<String, Printed>> amounts(Collection<String> labels, Area area) {
		List<Map.Entry<String, Printed>> result = new ArrayList<>();
		for (int n = area.firstLine(); n <= Math.min(area.lastLine(), _lines.size() - 1); n++) {
			List<Cell> cells = _lines.get(n).cells();
			List<Label> found = new ArrayList<>();
			List<String> names = new ArrayList<>();
			for (int cell = 0; cell < cells.size(); cell = found.isEmpty() ? cell + 1 : Math.max(cell + 1, found.get(found.size() - 1).end())) {
				String longest = null;
				Label label = null;
				for (String text : area.contains(n, cell) ? labels : List.<String> of()) {
					Label candidate = at(n, cell, label(text), text);
					if (candidate != null && (longest == null || text.length() > longest.length())) {
						longest = text;
						label = candidate;
					}
				}
				if (label != null) {
					found.add(label);
					names.add(longest);
				}
			}
			for (int k = 0; k < found.size(); k++) {
				// Several of them may be printed on one line.
				Printed amount = lastAmount(found.get(k), k + 1 < found.size() ? cells.subList(0, found.get(k + 1).cell()) : cells);
				if (amount != null) {
					result.add(Map.entry(names.get(k), amount));
				}
			}
		}
		return result;
	}

}
