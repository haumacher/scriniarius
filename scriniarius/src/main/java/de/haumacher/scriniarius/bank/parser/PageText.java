/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import de.haumacher.scriniarius.pages.OutOfTime;

/**
 * All text runs of one page with their positions: the base block of the parser pipeline.
 *
 * <p>
 * A parser searches anchors in a page ({@link #findFirst(Predicate)}, {@link #anchor(String)}),
 * computes regions relative to them ({@link Region}) and reads the text of such a region
 * ({@link #textInRegion(Rectangle2D)}).
 * </p>
 *
 * <p>
 * Coordinates are PDF points (1/72 inch) with the origin in the top left corner of the page, x
 * growing to the right and y growing downwards.
 * </p>
 */
public final class PageText {

	/**
	 * A contiguous text fragment as PDFBox delivers it: typically a word, or a cell content written
	 * with real space characters.
	 *
	 * @param text
	 *        The text of the run.
	 * @param x
	 *        The left edge.
	 * @param y
	 *        The vertical position PDFBox reports for the run (its base line). The run counts as
	 *        covering the range from <code>y</code> to {@link #bottom()}.
	 * @param w
	 *        The width.
	 * @param h
	 *        The glyph height.
	 * @param letters
	 *        Where its letters stand, without the blanks. Empty if that is not known.
	 */
	public record TextRun(String text, float x, float y, float w, float h, List<Letter> letters) {

		/**
		 * A letter of a run. Some fonts print two as one.
		 *
		 * @param begin
		 *        The index of its first character in the text of the run.
		 * @param end
		 *        The index behind its last one.
		 */
		record Letter(int begin, int end, float left, float right) {
			// Pure data.
		}

		/** Creates a {@link TextRun} whose letters may be anywhere in it. */
		public TextRun(String text, float x, float y, float w, float h) {
			this(text, x, y, w, h, List.of());
		}

		/**
		 * The right edge.
		 */
		public float right() {
			return x + w;
		}

		/**
		 * The lower edge.
		 */
		public float bottom() {
			return y + h;
		}
	}

	private final float _width;

	private final float _height;

	private final List<TextRun> _runs;

	private PageText(float width, float height, List<TextRun> runs) {
		_width = width;
		_height = height;
		_runs = List.copyOf(runs);
	}

	/**
	 * Creates a {@link PageText} from already known runs.
	 *
	 * @param width
	 *        The page width.
	 * @param height
	 *        The page height.
	 * @param runs
	 *        The runs in reading order (top to bottom, left to right).
	 */
	public static PageText of(float width, float height, List<TextRun> runs) {
		return new PageText(width, height, runs);
	}

	/** The most characters of a page, a dense one has about 10,000. Each takes memory with its position. */
	private static final int MAX_CHARACTERS = 200_000;

	/** How much farther apart than its other letters two letters of a word may be, by the height of a letter. A blank is at least twice as wide. */
	private static final float LETTER_GAP = 0.15f;

	/** Up to how many times the width of a blank a gap has room for one only. */
	private static final float NARROW = 1.5f;

	/** How high letters are at most that are clearly smaller than those beside them. */
	private static final float SMALL = 0.8f;

	/** How much higher they stand at least if they are raised, and how much at most, by the height of the letters beside them. */
	private static final float RAISED = 0.1f;

	private static final float FAR_RAISED = 1.5f;

	/** How far from its number a footnote mark is at most, by the height of a letter. */
	private static final float MARK_GAP = 0.5f;

	/** Within how many runs in reading order a footnote mark and its number are. One that stands high is read with the line above. */
	private static final int NEAR = 40;

	private static final Pattern MARK = Pattern.compile("\\(?(?:\\d{1,2}|[a-z]|[*\u2020\u2021]{1,3}|[\u00b9\u00b2\u00b3\u2070\u2074-\u2079]{1,2})(?:[,;] ?(?:\\d{1,2}|[a-z*]))*\\)?");

	private static final Pattern SUPERSCRIPT = Pattern.compile("[\u00b9\u00b2\u00b3\u2070\u2074-\u2079]");

	private static final String UNIT_BEHIND = "(?:\\s?(?:[+\\-\u2212%\u20ac]|[A-Z]{1,3}))*$";

	/** The end of a number, with its sign and its unit. */
	private static final Pattern NUMBER_END = Pattern.compile("\\d" + UNIT_BEHIND);

	/** The end of a number that has its decimals, or of a day. What is raised behind any other number may be its decimals. */
	private static final Pattern COMPLETE_END = Pattern.compile("(?:,(?:\\d{1,2}|\\d{4,})|\\.(?:\\d{2}|\\d{4})|\\d\\.\\d{1,2}\\.)" + UNIT_BEHIND);

	private static final Pattern COMPLETE_BEGIN = Pattern.compile("^[+-]?\\d[\\d.]*(?:,\\d+|\\.\\d{2}(?!\\d))");

	/**
	 * Reads all text runs of a page.
	 *
	 * @param pageIndex
	 *        The zero-based index of the page.
	 * @param deadline
	 *        When to fail, by {@link System#nanoTime()}.
	 */
	static PageText of(PDDocument doc, int pageIndex, long deadline) throws IOException {
		RunCollector collector = new RunCollector(deadline);
		collector.setSortByPosition(true);
		collector.setStartPage(pageIndex + 1);
		collector.setEndPage(pageIndex + 1);
		collector.getText(doc);
		PDRectangle box = doc.getPage(pageIndex).getMediaBox();
		return new PageText(box.getWidth(), box.getHeight(), withoutMarks(collector._collected));
	}

	/** The runs without the marks of footnotes that are printed directly beside a complete number. They would be taken for digits of it. */
	private static List<TextRun> withoutMarks(List<TextRun> runs) {
		List<TextRun> result = new ArrayList<>();
		for (int n = 0; n < runs.size(); n++) {
			TextRun run = runs.get(n);
			boolean isMark = MARK.matcher(run.text()).matches()
				&& runs.subList(Math.max(0, n - NEAR), Math.min(runs.size(), n + NEAR)).stream().anyMatch(other -> other != run && isMarkOf(run, other));
			if (!isMark) {
				result.add(run);
			}
		}
		return result;
	}

	private static boolean isMarkOf(TextRun mark, TextRun number) {
		if (!SUPERSCRIPT.matcher(mark.text()).find() && !isRaised(mark.h(), mark.y(), number.h(), number.y())) {
			return false;
		}
		float gap = MARK_GAP * number.h();
		return Math.abs(mark.y() - number.y()) <= FAR_RAISED * number.h()
			&& (Math.abs(mark.x() - number.right()) <= gap && COMPLETE_END.matcher(number.text()).find()
				|| Math.abs(number.x() - mark.right()) <= gap && COMPLETE_BEGIN.matcher(number.text()).find());
	}

	/** Whether something is printed clearly smaller and higher than what is beside it. */
	private static boolean isRaised(float height, float y, float otherHeight, float otherY) {
		return height < SMALL * otherHeight && y < otherY - RAISED * otherHeight;
	}

	/**
	 * The page width.
	 */
	public float width() {
		return _width;
	}

	/**
	 * The page height.
	 */
	public float height() {
		return _height;
	}

	/**
	 * The runs of the page in reading order (top to bottom, left to right).
	 */
	public List<TextRun> runs() {
		return _runs;
	}

	/**
	 * The first run whose text fulfills the given predicate.
	 */
	public Optional<TextRun> findFirst(Predicate<String> pred) {
		return _runs.stream().filter(r -> pred.test(r.text())).findFirst();
	}

	/**
	 * The first run below the given vertical position whose text fulfills the given predicate.
	 */
	public Optional<TextRun> findFirstAfter(float minY, Predicate<String> pred) {
		return _runs.stream().filter(r -> r.y() > minY && pred.test(r.text())).findFirst();
	}

	/**
	 * The first run with exactly the given text.
	 *
	 * @throws ParseBlockException
	 *         If there is none.
	 */
	public TextRun anchor(String exact) {
		return findFirst(exact::equals)
			.orElseThrow(() -> ParseBlockException.missing("Anchor not found: '" + exact + "'"));
	}

	/**
	 * The first run below the given vertical position whose text fulfills the given predicate.
	 *
	 * @param description
	 *        What was searched, for the message of the failure.
	 * @throws ParseBlockException
	 *         If there is none.
	 */
	public TextRun anchorAfter(float minY, Predicate<String> pred, String description) {
		return findFirstAfter(minY, pred).orElseThrow(
			() -> ParseBlockException.missing("Anchor not found below y=" + minY + ": " + description));
	}

	/**
	 * The text of a rectangular region.
	 *
	 * <p>
	 * A run belongs to the region if its center is inside. The runs of a line (tolerance:
	 * half the glyph height) are joined from left to right by a space, the lines from top to bottom by a newline.
	 * </p>
	 */
	public String textInRegion(Rectangle2D area) {
		StringBuilder sb = new StringBuilder();
		for (List<TextRun> line : linesInRegion(area)) {
			if (sb.length() > 0) {
				sb.append('\n');
			}
			boolean first = true;
			for (TextRun run : line) {
				if (!first) {
					sb.append(' ');
				}
				sb.append(run.text());
				first = false;
			}
		}
		return sb.toString();
	}

	/**
	 * The runs of a rectangular region grouped to lines.
	 *
	 * <p>
	 * A run belongs to the region if its center is inside. A run is on the line of the
	 * one printed next above it, if their vertical positions differ by less than half the glyph height.
	 * </p>
	 *
	 * @return The lines from top to bottom, each with its runs from left to right.
	 */
	public List<List<TextRun>> linesInRegion(Rectangle2D area) {
		List<TextRun> inRegion = _runs.stream()
			.filter(r -> area.contains(r.x() + r.w() / 2, r.y() + r.h() / 2))
			.sorted(Comparator.<TextRun> comparingDouble(TextRun::y).thenComparingDouble(TextRun::x))
			.toList();

		List<List<TextRun>> lines = new ArrayList<>();
		List<TextRun> line = null;
		TextRun prev = null;
		for (TextRun r : inRegion) {
			boolean sameLine = prev != null && Math.abs(r.y() - prev.y()) < Math.max(prev.h(), r.h()) / 2;
			if (!sameLine) {
				line = new ArrayList<>();
				lines.add(line);
			}
			line.add(r);
			prev = r;
		}
		// Up to here, what is printed slightly higher comes first, also if it is on the right.
		lines.forEach(runs -> runs.sort(Comparator.comparingDouble(TextRun::x)));
		return lines;
	}

	private static class RunCollector extends PDFTextStripper {

		final List<TextRun> _collected = new ArrayList<>();

		private final long _deadline;

		private int _characters;

		RunCollector(long deadline) {
			_deadline = deadline;
		}

		@Override
		protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
			OutOfTime.check(_deadline);
			super.processOperator(operator, operands);
		}

		@Override
		protected void processTextPosition(TextPosition text) {
			if (++_characters > MAX_CHARACTERS) {
				throw new ParseBlockException("The page has more than " + MAX_CHARACTERS + " characters");
			}
			super.processTextPosition(text);
		}

		@Override
		protected void writeString(String text, List<TextPosition> positions) {
			if (positions.isEmpty()) {
				return;
			}
			// A space may be printed far from its word, even on the other side of the page: the run is where its
			// visible letters are.
			int from = 0;
			int to = positions.size() - 1;
			while (from < to && isBlank(positions.get(from))) {
				from++;
			}
			while (to > from && isBlank(positions.get(to))) {
				to--;
			}
			String stripped = text.isBlank() ? text : text.strip();
			List<TextPosition> visible = positions.subList(from, to + 1);
			if (letters(stripped, visible).isEmpty()) {
				_collected.add(run(stripped, visible));
				return;
			}
			for (List<TextPosition> part : parts(withoutHiddenBlanks(visible))) {
				add(run(part.stream().map(TextPosition::getUnicode).collect(Collectors.joining()).strip(), part));
			}
		}

		private static TextRun run(String text, List<TextPosition> positions) {
			TextPosition first = positions.get(0);
			float x = first.getXDirAdj();
			return new TextRun(text, x, first.getYDirAdj(), right(positions.get(positions.size() - 1)) - x, first.getHeightDir(), letters(text, positions));
		}

		private static float right(TextPosition position) {
			return position.getXDirAdj() + position.getWidthDirAdj();
		}

		/**
		 * The letters without the blanks nobody sees: the next letter is printed over them, as close to the one before as in a word. They come
		 * from a text that lies over this one, or from a file that goes back behind a blank.
		 */
		private static List<TextPosition> withoutHiddenBlanks(List<TextPosition> positions) {
			List<Float> gaps = new ArrayList<>();
			for (int n = 1; n < positions.size(); n++) {
				if (!isBlank(positions.get(n)) && !isBlank(positions.get(n - 1))) {
					gaps.add(Float.valueOf(positions.get(n).getXDirAdj() - right(positions.get(n - 1))));
				}
			}
			gaps.sort(null);
			// Letters may be spaced.
			float usual = gaps.isEmpty() ? 0 : Math.max(0, gaps.get(gaps.size() / 2).floatValue());
			List<TextPosition> result = new ArrayList<>();
			TextPosition before = null;
			for (TextPosition position : positions) {
				if (!isBlank(position)) {
					// How many blanks there is room for, two of which are the gap between two columns.
					float gap = before == null ? 0 : position.getXDirAdj() - right(before);
					int room = before == null || gap <= usual + LETTER_GAP * before.getHeightDir() ? 0
						: gap <= 2 * usual + NARROW * result.get(result.size() - 1).getWidthDirAdj() ? 1 : Integer.MAX_VALUE;
					int blanks = result.size() - 1 - result.lastIndexOf(before);
					for (; before != null && blanks > room; blanks--) {
						result.remove(result.size() - 1);
					}
					before = position;
				}
				result.add(position);
			}
			return result;
		}

		/** What is raised directly beside a number is apart from it. */
		private static List<List<TextPosition>> parts(List<TextPosition> positions) {
			List<List<TextPosition>> result = new ArrayList<>();
			List<TextPosition> part = new ArrayList<>();
			StringBuilder text = new StringBuilder();
			for (TextPosition position : positions) {
				TextPosition before = part.isEmpty() ? null : part.get(part.size() - 1);
				boolean isVisible = before != null && !isBlank(position);
				boolean isBehind = isVisible && isAbove(position, before) && (NUMBER_END.matcher(text).find() || COMPLETE_END.matcher(text).find());
				boolean isBefore = isVisible && isAbove(before, position) && (!result.isEmpty() || Character.isDigit(position.getUnicode().charAt(0)));
				if (isBehind || isBefore) {
					result.add(part);
					part = new ArrayList<>();
					text.setLength(0);
				}
				part.add(position);
				text.append(position.getUnicode());
			}
			result.add(part);
			return result.stream().filter(one -> !one.stream().allMatch(RunCollector::isBlank)).toList();
		}

		private static boolean isAbove(TextPosition position, TextPosition other) {
			return SUPERSCRIPT.matcher(position.getUnicode()).matches() != SUPERSCRIPT.matcher(other.getUnicode()).matches() ? SUPERSCRIPT.matcher(position.getUnicode()).matches()
				: isRaised(position.getHeightDir(), position.getYDirAdj(), other.getHeightDir(), other.getYDirAdj());
		}

		/** Adds a run, or continues the one before if there is no gap to be seen: in some fonts, PDFBox takes each gap for a blank. */
		private void add(TextRun run) {
			TextRun before = _collected.isEmpty() ? null : _collected.get(_collected.size() - 1);
			boolean isSame = before != null && !before.letters().isEmpty() && !run.letters().isEmpty() && Math.abs(before.y() - run.y()) < RAISED * run.h()
				&& Math.abs(before.h() - run.h()) < RAISED * run.h() && Math.abs(run.x() - before.right()) <= LETTER_GAP * run.h()
				&& !SUPERSCRIPT.matcher(before.text() + run.text()).find();
			if (!isSame) {
				_collected.add(run);
				return;
			}
			int offset = before.text().length();
			List<TextRun.Letter> letters = new ArrayList<>(before.letters());
			run.letters().forEach(letter -> letters.add(new TextRun.Letter(offset + letter.begin(), offset + letter.end(), letter.left(), letter.right())));
			_collected.set(_collected.size() - 1, new TextRun(before.text() + run.text(), before.x(), before.y(), run.right() - before.x(), before.h(), letters));
		}

		/** Where the letters are, none if the text is not made of them one by one. */
		private static List<TextRun.Letter> letters(String text, List<TextPosition> positions) {
			List<TextRun.Letter> result = new ArrayList<>();
			int index = 0;
			for (TextPosition position : positions) {
				String letter = position.getUnicode();
				if (letter == null || !text.startsWith(letter, index)) {
					return List.of();
				}
				int end = index + letter.length();
				if (!letter.isBlank()) {
					result.add(new TextRun.Letter(index, end, position.getXDirAdj(), position.getXDirAdj() + position.getWidthDirAdj()));
				}
				index = end;
			}
			return index == text.length() ? List.copyOf(result) : List.of();
		}

		private static boolean isBlank(TextPosition position) {
			return position.getUnicode() == null || position.getUnicode().isBlank();
		}
	}
}
