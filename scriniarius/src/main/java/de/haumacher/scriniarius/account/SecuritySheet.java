/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * How many units of a security a portfolio holds after each of its bookings, and what the documents of the bank show to be
 * missing. Pure arithmetic without access to the archive.
 *
 * <p>
 * A document that states a holding is a fixed point ({@link Point}). It books nothing, but between it and the bookings the
 * difference is calculated: if no units came before, this is what the portfolio held already ({@link Kind#OPENING}), otherwise a
 * settlement that is missing ({@link Kind#MISSING}). Such a line is counted from there on, and goes when the settlement arrives.
 * What was traded only days before the document may be missing in it, since the bank takes some days to book a trade.
 * More than there is cannot have been sold, so what is lacking for that is calculated the same way without any document.
 * </p>
 *
 * <p>
 * What the calculated units have cost is told if it follows from what the bank states. Nothing is invented otherwise.
 * </p>
 *
 * @param <K>
 *        What the caller knows a booking by.
 */
final class SecuritySheet<K> {

	/** What a calculated line is. */
	enum Kind {
		/** What was there before the first booking or document. */
		OPENING,

		/** A settlement that is not there. */
		MISSING
	}

	/** How a booking changes the units. */
	enum Movement {
		/** They were bought or sold. */
		TRADE,

		/** Their number has changed, what they have cost stays. */
		SPLIT,

		/** They came from elsewhere or went there. */
		TRANSFER
	}

	/**
	 * A booking.
	 *
	 * @param quantity
	 *        The units that came, or went if negative.
	 * @param cost
	 *        What units that came have cost, {@link Double#NaN} if nobody knows.
	 */
	record Event<K>(K key, LocalDate day, Movement movement, double quantity, double cost) {
		// Pure value.
	}

	/**
	 * A holding a document states, at the end of its day.
	 *
	 * @param cost
	 *        What the units have cost, {@link Double#NaN} if the document does not say so.
	 */
	record Point(LocalDate day, double quantity, double cost) {
		// Pure value.
	}

	/**
	 * A line.
	 *
	 * @param event
	 *        The booking, <code>null</code> for a calculated line.
	 * @param kind
	 *        What a calculated line is, <code>null</code> for a booking.
	 * @param after
	 *        The units after it.
	 * @param cost
	 *        What the units of a calculated line have cost, {@link Double#NaN} if it does not follow from anything.
	 * @param since
	 *        Of a missing settlement, the last day before it a document has confirmed the units of: it is of a later day. <code>null</code> if there is
	 *        no such document.
	 */
	record Line<K>(Event<K> event, Kind kind, LocalDate day, double quantity, double after, double cost, LocalDate since) {
		// Pure value.
	}

	/** How many days a bank takes to put into its books what was traded. A holding stated until then may be without it. */
	static final int SETTLING_DAYS = 5;

	private final List<Line<K>> _lines = new ArrayList<>();

	private final Lots _lots = new Lots();

	private double _held;

	private LocalDate _confirmed;

	private SecuritySheet() {
		// Only for the calculation.
	}

	/**
	 * The lines, the oldest first. Of one day, what came is before what went.
	 *
	 * @param events
	 *        The bookings, those of a day in their order. One without a day counts last.
	 * @param points
	 *        What documents state. Of several for a day, the last one counts.
	 */
	static <K> List<Line<K>> lines(List<Event<K>> events, List<Point> points) {
		Comparator<LocalDate> byDay = Comparator.nullsLast(Comparator.naturalOrder());
		List<Event<K>> sorted = events.stream()
			.sorted(Comparator.comparing((Event<K> event) -> event.day(), byDay).thenComparing(event -> Boolean.valueOf(event.quantity() < 0))).toList();
		List<Point> fixed = new ArrayList<>();
		points.stream().sorted(Comparator.comparing(Point::day)).forEach(point -> {
			if (!fixed.isEmpty() && fixed.get(fixed.size() - 1).day().equals(point.day())) {
				fixed.remove(fixed.size() - 1);
			}
			fixed.add(point);
		});
		SecuritySheet<K> sheet = new SecuritySheet<>();
		sheet.calculate(sorted, fixed);
		return sheet._lines;
	}

	/** The units that are there after all lines. */
	static double held(List<? extends Line<?>> lines) {
		return lines.isEmpty() ? 0 : lines.get(lines.size() - 1).after();
	}

	/** What a price of the day has to be multiplied by to be one of today: 0.5 after a split in which each unit became two. */
	static double splitSince(List<? extends Line<?>> lines, LocalDate day) {
		return splitBetween(lines, day, null);
	}

	/** As {@link #splitSince}, for a price of a later day, at the end of it, instead of today. */
	static double splitBetween(List<? extends Line<?>> lines, LocalDate day, LocalDate until) {
		double result = 1;
		for (Line<?> line : lines) {
			double before = line.after() - line.quantity();
			if (line.event() != null && line.event().movement() == Movement.SPLIT && line.day() != null && line.day().isAfter(day)
				&& (until == null || !line.day().isAfter(until)) && before >= Units.TOLERANCE && line.after() >= Units.TOLERANCE) {
				result *= before / line.after();
			}
		}
		return result;
	}

	/**
	 * Whether all units were sold or given away. As long as a settlement is missing, there is something to be seen, and the
	 * security is not done with.
	 */
	static boolean isClosed(List<? extends Line<?>> lines) {
		return !lines.isEmpty() && Units.isNone(held(lines)) && lines.stream().noneMatch(line -> line.kind() == Kind.MISSING);
	}

	private void calculate(List<Event<K>> events, List<Point> points) {
		int next = 0;
		open(events, points.isEmpty() ? null : points.get(0));
		for (Point point : points) {
			next = bookUntil(events, next, point.day());
			double lacking = point.quantity() - _held;
			if (!Units.isNone(lacking) && !isSettling(events.subList(0, next), point.day(), lacking)) {
				double basis = _lots.costBasis();
				double cost = lacking > 0 && point.cost() >= basis ? point.cost() - basis : Double.NaN;
				calculated(Kind.MISSING, point.day(), lacking, cost);
			}
			_confirmed = point.day();
		}
		bookUntil(events, next, null);
	}

	/** Whether the document fits without the trades of the last days, which the bank had not put into its books yet. */
	private static boolean isSettling(List<? extends Event<?>> events, LocalDate day, double lacking) {
		double traded = 0;
		for (int n = events.size() - 1; n >= 0; n--) {
			Event<?> event = events.get(n);
			if (event.day().isBefore(day.minusDays(SETTLING_DAYS)) || event.movement() == Movement.SPLIT) {
				return false;
			}
			if (event.movement() == Movement.TRADE) {
				traded += event.quantity();
				if (Units.isNone(lacking + traded)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * What must have been there before the first booking, for the first document and for what was sold until then.
	 *
	 * <p>
	 * If units came first, nothing is taken for granted: what is lacking then may as well be a settlement that was forgotten, and is
	 * shown as one.
	 * </p>
	 */
	private void open(List<Event<K>> events, Point first) {
		double sum = 0;
		double least = 0;
		boolean isCostKnown = first != null;
		boolean isFirst = true;
		LocalDate day = first == null ? null : first.day();
		for (Event<K> event : events) {
			if (first != null && !isUntil(event, first.day())) {
				break;
			}
			boolean isSplit = event.movement() == Movement.SPLIT;
			if (isFirst && !isSplit && event.quantity() > 0) {
				return;
			}
			isFirst &= isSplit;
			if (day == null || event.day() != null && event.day().isBefore(day)) {
				day = event.day();
			}
			sum += event.quantity();
			least = Math.min(least, sum);
			isCostKnown &= isSplit;
		}
		double lacking = Math.max(first == null ? 0 : first.quantity() - sum, -least);
		if (lacking >= Units.TOLERANCE) {
			calculated(Kind.OPENING, day, lacking, isCostKnown ? first.cost() : Double.NaN);
		}
	}

	private static boolean isUntil(Event<?> event, LocalDate day) {
		return day == null || event.day() != null && !event.day().isAfter(day);
	}

	private int bookUntil(List<Event<K>> events, int start, LocalDate day) {
		int next = start;
		while (next < events.size() && isUntil(events.get(next), day)) {
			book(events.get(next++));
		}
		return next;
	}

	private void book(Event<K> event) {
		if (_held + event.quantity() < -Units.TOLERANCE) {
			calculated(Kind.MISSING, event.day(), -event.quantity() - _held, Double.NaN);
		}
		switch (event.movement()) {
			case SPLIT -> _lots.split(event, event.day(), event.quantity());
			case TRADE, TRANSFER -> move(event, event.day(), event.quantity(), event.cost());
		}
		add(event, null, event.day(), event.quantity(), Double.NaN);
	}

	private void calculated(Kind kind, LocalDate day, double quantity, double cost) {
		move(kind, day, quantity, cost);
		add(null, kind, day, quantity, cost);
	}

	private void move(Object key, LocalDate day, double quantity, double cost) {
		if (quantity > 0) {
			_lots.open(key, day, quantity, cost);
		} else {
			_lots.transferOut(key, day, -quantity, 0);
		}
	}

	private void add(Event<K> event, Kind kind, LocalDate day, double quantity, double cost) {
		_held = Units.round(_held + quantity);
		_lines.add(new Line<>(event, kind, day, Units.round(quantity), _held, cost, kind == Kind.MISSING ? _confirmed : null));
	}

}
