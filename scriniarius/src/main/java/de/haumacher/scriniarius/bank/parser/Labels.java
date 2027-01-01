/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;

/**
 * Block finding the labels of a form in a region of a page, tolerant of the way they are printed.
 *
 * <p>
 * A label is found
 * </p>
 * <ul>
 * <li>as a run with the text of the label,</li>
 * <li>as several neighbouring runs of a line that together are the label (a label printed word by
 * word),</li>
 * <li>at the start of a run that goes on with the value (<code>Datum: 31.03.2031</code>).</li>
 * </ul>
 * <p>
 * In all cases upper and lower case, the amount of white space and a colon behind the label do not
 * matter.
 * </p>
 */
public final class Labels {

	/** The largest number of runs a label is searched in. */
	private static final int MAX_RUNS = 8;

	private Labels() {
		// Static functions only.
	}

	/**
	 * All occurrences of the given labels in a region.
	 *
	 * @param region
	 *        The region.
	 * @param labels
	 *        The texts of the labels; alternatives for the same thing.
	 * @return The occurrences from top to bottom and left to right, each as one run that covers the
	 *         label (for a label at the start of a longer run, the part of that run the label takes
	 *         by its share of the characters).
	 * @throws ParseBlockException
	 *         If no label or an empty one is given.
	 */
	public static List<TextRun> all(PageRegion region, List<String> labels) {
		List<String> wanted = new ArrayList<>();
		for (String label : labels) {
			String normalized = label == null ? "" : normalize(label);
			if (normalized.isEmpty()) {
				throw new ParseBlockException("Empty label in " + labels);
			}
			wanted.add(normalized);
		}
		if (wanted.isEmpty()) {
			throw new ParseBlockException("No label given to search for");
		}
		// The longest label first, so that 'Saldo neu' is not found as 'Saldo'.
		wanted.sort(Comparator.comparingInt(String::length).reversed());

		List<TextRun> result = new ArrayList<>();
		for (List<TextRun> line : region.page().linesInRegion(region.area())) {
			int start = 0;
			while (start < line.size()) {
				int end = -1;
				TextRun found = null;
				for (String label : wanted) {
					int stop = match(line, start, label);
					if (stop >= 0) {
						end = stop;
						found = cover(line, start, stop, label);
						break;
					}
				}
				if (found == null) {
					start++;
				} else {
					result.add(found);
					start = end + 1;
				}
			}
		}
		return result;
	}

	/**
	 * The index of the last run of the label starting with the run at the given index,
	 * <code>-1</code> if the label does not start there.
	 */
	private static int match(List<TextRun> line, int start, String label) {
		StringBuilder text = new StringBuilder();
		for (int n = start; n < line.size() && n < start + MAX_RUNS; n++) {
			if (n > start) {
				text.append(' ');
			}
			text.append(line.get(n).text());
			String candidate = normalize(text.toString());
			if (candidate.equals(label)) {
				return n;
			}
			if (n == start && startsWithLabel(candidate, label)) {
				return n;
			}
			if (!label.startsWith(candidate)) {
				return -1;
			}
		}
		return -1;
	}

	private static boolean startsWithLabel(String text, String label) {
		if (!text.startsWith(label) || text.length() == label.length()) {
			return false;
		}
		char next = text.charAt(label.length());
		return next == ' ' || next == ':';
	}

	private static TextRun cover(List<TextRun> line, int start, int stop, String label) {
		TextRun first = line.get(start);
		TextRun last = line.get(stop);
		float height = first.h();
		StringBuilder text = new StringBuilder();
		for (int n = start; n <= stop; n++) {
			height = Math.max(height, line.get(n).h());
			if (n > start) {
				text.append(' ');
			}
			text.append(line.get(n).text());
		}
		float width = last.right() - first.x();
		String printed = text.toString().strip();
		if (start == stop) {
			if (normalize(printed).length() <= label.length()) {
				return first;
			}
			// The label at the start of a longer run: its share of the width.
			width = first.w() * label.length() / Math.max(1, printed.length());
			printed = printed.substring(0, Math.min(printed.length(), label.length()));
		}
		return new TextRun(printed, first.x(), first.y(), width, height);
	}

	/**
	 * The text of a label for comparison: lower case, each run of white space as one space, without
	 * a colon at its end.
	 */
	static String normalize(String text) {
		String result = text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
		while (result.endsWith(":")) {
			result = result.substring(0, result.length() - 1).stripTrailing();
		}
		return result;
	}
}
