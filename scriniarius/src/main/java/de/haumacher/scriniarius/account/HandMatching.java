/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import de.haumacher.scriniarius.account.BookingTexts.Agreement;

/**
 * Decides which lines of a document are bookings that a person has entered by hand before.
 *
 * <p>
 * A line and a booking of the same account and the same amount are the same if they are not too far apart
 * ({@link Entry#reach()}). A booking belongs to one line only. The nearest day wins, among those the texts that fit best.
 * Where that leaves a choice that makes a difference, nothing is guessed: the lines are {@link LineMatching#UNDECIDED
 * undecided}. It makes none if the lines are the same and take all the bookings, or the bookings are the same and there are
 * enough of them for all the lines.
 * </p>
 */
final class HandMatching {

	/** How many days a payment entered by hand may be away from its line. */
	static final int MAX_DISTANCE = 3;

	private HandMatching() {
		// Static utility.
	}

	/**
	 * What a line or a booking is compared by.
	 *
	 * @param epochDay
	 *        The day.
	 * @param reach
	 *        For a booking, how many days its line may be away.
	 * @param identity
	 *        What is the same for two that are interchangeable.
	 */
	record Entry(long epochDay, int reach, String party, String purpose, String identity) {
		// Pure value.
	}

	/**
	 * Decides the lines.
	 *
	 * @return Per line the index of its booking, {@link LineMatching#NEW} or {@link LineMatching#UNDECIDED}. No booking is
	 *         assigned twice.
	 */
	static int[] assign(List<Entry> lines, List<Entry> bookings) {
		int[][] ranks = new int[lines.size()][bookings.size()];
		for (int line = 0; line < lines.size(); line++) {
			for (int booking = 0; booking < bookings.size(); booking++) {
				ranks[line][booking] = rank(lines.get(line), bookings.get(booking));
			}
		}
		return assign(lines.stream().map(Entry::identity).toList(), bookings.stream().map(Entry::identity).toList(), ranks);
	}

	/**
	 * Decides the lines by how well each booking fits.
	 *
	 * @param lines
	 *        What is the same for lines that are interchangeable.
	 * @param bookings
	 *        The same for the bookings.
	 * @param ranks
	 *        Per line and booking how well they fit, zero is best, a negative number if they do not.
	 * @return As {@link #assign(List, List)}.
	 */
	static int[] assign(List<String> lines, List<String> bookings, int[][] ranks) {
		int[] result = new int[lines.size()];
		Arrays.fill(result, LineMatching.NEW);
		TreeSet<Integer> levels = new TreeSet<>();
		for (int[] row : ranks) {
			Arrays.stream(row).filter(rank -> rank >= 0).forEach(rank -> levels.add(Integer.valueOf(rank)));
		}
		boolean[] taken = new boolean[bookings.size()];
		boolean[] open = new boolean[bookings.size()];
		for (Integer level : levels) {
			boolean[] seen = new boolean[lines.size()];
			for (int start = 0; start < lines.size(); start++) {
				if (result[start] != LineMatching.NEW || seen[start]) {
					continue;
				}
				List<Integer> group = new ArrayList<>(List.of(Integer.valueOf(start)));
				List<Integer> found = new ArrayList<>();
				seen[start] = true;
				for (int n = 0; n < group.size(); n++) {
					collect(ranks, level.intValue(), group, found, group.get(n).intValue(), result, seen, taken);
				}
				if (!found.isEmpty()) {
					decide(lines, bookings, ranks, level.intValue(), group.stream().sorted().toList(), found.stream().sorted().toList(), result, taken, open);
				}
			}
		}
		return result;
	}

	private static int rank(Entry line, Entry booking) {
		long distance = Math.abs(line.epochDay() - booking.epochDay());
		if (distance > booking.reach()) {
			return -1;
		}
		Agreement texts = BookingTexts.compare(line.party(), line.purpose(), booking.party(), booking.purpose());
		return (int) distance * Agreement.values().length + texts.ordinal();
	}

	/** Adds the bookings of the line on this level, and the other lines these fit on this level. */
	private static void collect(int[][] ranks, int level, List<Integer> group, List<Integer> found, int line, int[] result, boolean[] seen,
			boolean[] taken) {
		for (int booking = 0; booking < taken.length; booking++) {
			if (ranks[line][booking] != level || taken[booking] || found.contains(Integer.valueOf(booking))) {
				continue;
			}
			found.add(Integer.valueOf(booking));
			for (int other = 0; other < ranks.length; other++) {
				if (!seen[other] && result[other] == LineMatching.NEW && ranks[other][booking] == level) {
					seen[other] = true;
					group.add(Integer.valueOf(other));
				}
			}
		}
	}

	private static void decide(List<String> lines, List<String> bookings, int[][] ranks, int level, List<Integer> group, List<Integer> found,
			int[] result, boolean[] taken, boolean[] open) {
		boolean sameLines = group.stream().map(line -> lines.get(line.intValue())).distinct().count() == 1;
		boolean sameBookings = found.stream().map(booking -> bookings.get(booking.intValue())).distinct().count() == 1;
		boolean clear = (sameLines && group.size() >= found.size() || sameBookings && found.size() >= group.size())
			&& found.stream().noneMatch(booking -> open[booking.intValue()])
			&& group.stream().allMatch(line -> found.stream().allMatch(booking -> ranks[line.intValue()][booking.intValue()] == level));
		if (clear) {
			for (int n = 0; n < Math.min(group.size(), found.size()); n++) {
				result[group.get(n).intValue()] = found.get(n).intValue();
				taken[found.get(n).intValue()] = true;
			}
		} else {
			group.forEach(line -> result[line.intValue()] = LineMatching.UNDECIDED);
			found.forEach(booking -> open[booking.intValue()] = true);
		}
	}

}
