/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.haumacher.scriniarius.account.BookingTexts.Agreement;

/**
 * Decides which lines of a document are bookings that another source booked already.
 *
 * <p>
 * The input is a table of the lines of the document that are not known by their row key (in the
 * order of the document) against the postings already booked that may be the same booking (the
 * <em>candidates</em>, in the order of the ledger): same account, same amount, same day. An entry
 * says what the texts of the two say ({@link Agreement}), or is <code>null</code> if the two are not
 * comparable (their days differ). Lines and candidates connected by comparable entries form a group
 * that is decided by itself:
 * </p>
 *
 * <ol>
 * <li>Lines and candidates whose texts {@link Agreement#AGREE agree} are paired, as many as
 * possible. Where several agree equally (truly identical lines, or a format that cut the texts), they
 * are interchangeable and are paired in their order.</li>
 * <li>Of the rest: a line without a remaining candidate is a {@link #NEW new} booking.</li>
 * <li>If the texts of the remaining lines and candidates say nothing at all (one side states no
 * text), they are interchangeable as far as anyone can tell: they are paired in their order, lines
 * left over are new bookings.</li>
 * <li>If as many lines as candidates remain, they are paired in their order: the two sources state
 * the same number of bookings of this amount on this day of this account. In particular a single
 * line with a single candidate is the same booking, whatever the texts.</li>
 * <li>Otherwise - candidates remain, the texts do not decide and the numbers differ - the remaining
 * lines are {@link #UNDECIDED undecided}: nothing is merged or booked, the user decides.</li>
 * </ol>
 *
 * <p>
 * A line never loses a booking: the number of postings after the import is at least the number of
 * lines of either source.
 * </p>
 */
final class LineMatching {

	/** The line is a booking of its own. */
	static final int NEW = -1;

	/** The line may be one of the candidates; the texts do not decide it. */
	static final int UNDECIDED = -2;

	private LineMatching() {
		// Static functions only.
	}

	/**
	 * Decides the lines.
	 *
	 * @param table
	 *        Per line the relation to each candidate, <code>null</code> for a candidate the line is
	 *        not comparable with. All rows have the same length.
	 * @return Per line the index of the candidate it is the same booking as, {@link #NEW} or
	 *         {@link #UNDECIDED}. No candidate is assigned twice.
	 */
	static int[] assign(Agreement[][] table) {
		int lines = table.length;
		int candidates = lines == 0 ? 0 : table[0].length;
		int[] result = new int[lines];
		Arrays.fill(result, NEW);
		int[] lineOf = new int[candidates];
		Arrays.fill(lineOf, -1);

		// Step 1: as many pairs with agreeing texts as possible, the first lines with the first
		// candidates.
		for (int line = 0; line < lines; line++) {
			augment(table, line, new boolean[candidates], result, lineOf);
		}

		boolean[] lineDone = new boolean[lines];
		boolean[] candidateDone = new boolean[candidates];
		for (int start = 0; start < lines; start++) {
			if (lineDone[start]) {
				continue;
			}
			List<Integer> groupLines = new ArrayList<>();
			List<Integer> groupCandidates = new ArrayList<>();
			group(table, start, lineDone, candidateDone, groupLines, groupCandidates);
			groupLines.sort(null);
			groupCandidates.sort(null);
			decide(table, groupLines, groupCandidates, result, lineOf);
		}
		return result;
	}

	/**
	 * Kuhn's algorithm: finds a candidate for the line, moving lines assigned before only if no
	 * candidate is free, so that interchangeable lines keep their order.
	 */
	private static boolean augment(Agreement[][] table, int line, boolean[] visited, int[] result, int[] lineOf) {
		for (int candidate = 0; candidate < visited.length; candidate++) {
			if (table[line][candidate] == Agreement.AGREE && !visited[candidate] && lineOf[candidate] < 0) {
				visited[candidate] = true;
				lineOf[candidate] = line;
				result[line] = candidate;
				return true;
			}
		}
		for (int candidate = 0; candidate < visited.length; candidate++) {
			if (table[line][candidate] != Agreement.AGREE || visited[candidate]) {
				continue;
			}
			visited[candidate] = true;
			if (augment(table, lineOf[candidate], visited, result, lineOf)) {
				lineOf[candidate] = line;
				result[line] = candidate;
				return true;
			}
		}
		return false;
	}

	/** Collects the lines and candidates connected with the given line by comparable entries. */
	private static void group(Agreement[][] table, int start, boolean[] lineDone, boolean[] candidateDone,
			List<Integer> groupLines, List<Integer> groupCandidates) {
		List<Integer> pending = new ArrayList<>();
		pending.add(Integer.valueOf(start));
		lineDone[start] = true;
		while (!pending.isEmpty()) {
			int line = pending.remove(pending.size() - 1).intValue();
			groupLines.add(Integer.valueOf(line));
			for (int candidate = 0; candidate < candidateDone.length; candidate++) {
				if (table[line][candidate] == null || candidateDone[candidate]) {
					continue;
				}
				candidateDone[candidate] = true;
				groupCandidates.add(Integer.valueOf(candidate));
				for (int other = 0; other < table.length; other++) {
					if (table[other][candidate] != null && !lineDone[other]) {
						lineDone[other] = true;
						pending.add(Integer.valueOf(other));
					}
				}
			}
		}
	}

	private static void decide(Agreement[][] table, List<Integer> groupLines, List<Integer> groupCandidates,
			int[] result, int[] lineOf) {
		List<Integer> restLines = groupLines.stream().filter(line -> result[line.intValue()] < 0).toList();
		List<Integer> restCandidates =
			new ArrayList<>(groupCandidates.stream().filter(candidate -> lineOf[candidate.intValue()] < 0).toList());
		if (restLines.isEmpty() || restCandidates.isEmpty()) {
			// Step 2: the remaining lines stay new.
			return;
		}
		boolean silent = true;
		for (Integer line : restLines) {
			for (Integer candidate : restCandidates) {
				Agreement relation = table[line.intValue()][candidate.intValue()];
				silent &= relation == null || relation == Agreement.UNKNOWN;
			}
		}
		if (!silent && restLines.size() != restCandidates.size()) {
			// Step 5.
			for (Integer line : restLines) {
				result[line.intValue()] = UNDECIDED;
			}
			return;
		}
		// Steps 3 and 4: in their order, each line with the first remaining candidate of its day.
		List<Integer> unpaired = new ArrayList<>();
		for (Integer line : restLines) {
			Integer found = null;
			for (Integer candidate : restCandidates) {
				if (table[line.intValue()][candidate.intValue()] != null) {
					found = candidate;
					break;
				}
			}
			if (found == null) {
				unpaired.add(line);
			} else {
				restCandidates.remove(found);
				result[line.intValue()] = found.intValue();
				lineOf[found.intValue()] = line.intValue();
			}
		}
		if (!silent && !restCandidates.isEmpty()) {
			// The numbers were equal, but the days do not let every line find its candidate.
			for (Integer line : unpaired) {
				result[line.intValue()] = UNDECIDED;
			}
		}
	}
}
