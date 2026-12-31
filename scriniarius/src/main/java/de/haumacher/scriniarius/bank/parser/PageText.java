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
	 */
	public record TextRun(String text, float x, float y, float w, float h) {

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
		return new PageText(box.getWidth(), box.getHeight(), collector._collected);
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
			TextPosition first = positions.get(from);
			TextPosition last = positions.get(to);
			float x = first.getXDirAdj();
			float y = first.getYDirAdj();
			float w = (last.getXDirAdj() + last.getWidthDirAdj()) - x;
			float h = first.getHeightDir();
			_collected.add(new TextRun(text.isBlank() ? text : text.strip(), x, y, w, h));
		}

		private static boolean isBlank(TextPosition position) {
			return position.getUnicode() == null || position.getUnicode().isBlank();
		}
	}
}
