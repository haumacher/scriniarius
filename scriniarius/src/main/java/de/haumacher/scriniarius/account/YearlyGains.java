/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.haumacher.scriniarius.account.SecuritySheet.Kind;
import de.haumacher.scriniarius.account.SecuritySheet.Line;
import de.haumacher.scriniarius.account.SecuritySheet.Movement;

/**
 * What the securities of a portfolio, or a single one, have gained in each year. Pure arithmetic without access to the archive.
 *
 * <p>
 * The gain of a year is the value at its end, minus the value at its start, minus what was paid in, plus what was taken out, plus the income.
 * Paid in is what a purchase cost with its fees, taken out what a sale brought after them, and an income is reduced by its fees: so the fees are in the
 * gain, and those on their own account must not be subtracted again. Taxes are left out everywhere.
 * </p>
 *
 * <p>
 * The value at the end of a year is known if a document states a price for its last day or at most {@link #PRICE_DAYS} bank days before. Nothing is
 * estimated: whatever is not known makes the gain unknown and is told as a {@link Problem}. The last year, unless it is over, goes until the last
 * known price of each security.
 * </p>
 *
 * <p>
 * The return is the gain divided by the money at work, for which each payment counts with the part of the year it was there (modified Dietz). The sums
 * of the securities make the portfolio: units that are exchanged within it are neither paid in nor taken out.
 * </p>
 */
final class YearlyGains<S, K> {

	/** How many bank days before a day a price may be of to count for it. */
	static final int PRICE_DAYS = 3;

	/** The money has to be there for this part of the time on average. A return calculated from a few days would say nothing. */
	private static final double LEAST_PART = 1.0 / 12;

	/** An amount at a day. */
	record Amount(LocalDate day, double amount) {
		// Pure value.
	}

	/** The price of a unit, as they were at the end of the day. */
	record Price(LocalDate day, double price) {
		// Pure value.
	}

	/** The other side of an exchange: its booking and the day of it. */
	record Exchange<K>(K other, LocalDate day) {
		// Pure value.
	}

	/**
	 * All that is known of a security.
	 *
	 * @param lines
	 *        The lines of its {@link SecuritySheet}. The cost of a trade is without fees and taxes, negative for a sale.
	 * @param prices
	 *        The prices of documents and trades by their days; of a day, the last one counts.
	 * @param income
	 *        Dividends and other income after fees, before taxes.
	 * @param fees
	 *        The fees of the trades by their bookings.
	 * @param exchanges
	 *        For the bookings that are a side of an exchange within the portfolio, the other side. It may contain those of other securities, as the fees.
	 */
	record Position<K>(List<Line<K>> lines, List<Price> prices, List<Amount> income, Map<K, Double> fees, Map<K, Exchange<K>> exchanges) {

		double fee(K key) {
			return fees.getOrDefault(key, Double.valueOf(0)).doubleValue();
		}

		/** The last known price until the day, <code>null</code> if there is none since the first of the days. */
		private Price price(LocalDate from, LocalDate until) {
			Price result = null;
			for (Price price : prices) {
				if (!price.day().isBefore(from) && !price.day().isAfter(until) && (result == null || !price.day().isBefore(result.day()))) {
					result = price;
				}
			}
			return result;
		}

		/** The price that counts for the end of the day. */
		private Price priceOf(LocalDate day) {
			return price(BankDays.minus(day, PRICE_DAYS), day);
		}

		private double units(LocalDate day) {
			double result = 0;
			for (Line<K> line : lines) {
				if (line.day() != null && !line.day().isAfter(day)) {
					result = line.after();
				}
			}
			return result;
		}

		private long value(double units, Price price, LocalDate day) {
			return Cents.round(units * price.price() * SecuritySheet.splitBetween(lines, price.day(), day));
		}

		/** The days on which something is booked, calculated or earned. */
		private Stream<LocalDate> days() {
			return Stream.concat(lines.stream().map(Line::day), income.stream().map(Amount::day)).filter(Objects::nonNull);
		}

		/** What was there before the first booking or document, <code>null</code> if that is nothing. */
		private Line<K> opening() {
			return lines.isEmpty() || lines.get(0).kind() != Kind.OPENING || lines.get(0).day() == null ? null : lines.get(0);
		}

	}

	/** Why a gain is not known, the most important first. */
	enum Unknown {
		/** A settlement is missing. */
		MISSING,

		/** Nobody knows what the units that were there before the first document were worth. */
		OPENING,

		/** Nobody knows what units that came from elsewhere or went there were worth. */
		TRANSFER,

		/** There is no price for the end of a year. */
		PRICE,

		/** The year is not over, and there is no price of it yet. */
		NO_PRICE_YET
	}

	/**
	 * Something that makes a gain unknown.
	 *
	 * @param day
	 *        The day that lacks something.
	 */
	record Problem<S>(Unknown kind, S security, LocalDate day) {
		// Pure value.
	}

	/**
	 * A year. All amounts are cents, <code>null</code> if they are not known.
	 *
	 * @param year
	 *        The year, that of the first day for the total.
	 * @param from
	 *        The day of the first document if nothing is known of the days before, else <code>null</code>.
	 * @param pricesFrom
	 *        For a year that is not over, the day of the oldest of the prices that count, else <code>null</code>.
	 * @param until
	 *        For a year that is not over, the last day that counts, else <code>null</code>.
	 * @param rate
	 *        The return, 0.1 for 10 percent, <code>null</code> if there is none.
	 */
	record Year<S>(int year, LocalDate from, LocalDate pricesFrom, LocalDate until, Long start, Long paidIn, Long takenOut, Long income, Long end, Long gain, Double rate,
			List<Problem<S>> problems) {
		// Pure value.
	}

	private final LocalDate _from;

	private final LocalDate _to;

	private final boolean _running;

	/** Whether a price of an earlier year counts for the end, too. */
	private final boolean _isTotal;

	/** The bookings that are sides of exchanges between the securities. */
	private final Set<K> _exchanged;

	private final List<Problem<S>> _problems = new ArrayList<>();

	/** The money that was there at the beginning, was paid in, or was taken out if negative. */
	private final List<Amount> _money = new ArrayList<>();

	private boolean _isStartKnown = true;

	private boolean _isEndKnown = true;

	private boolean _isMoneyKnown = true;

	private long _start;

	private long _paidIn;

	private long _takenOut;

	private long _income;

	private long _end;

	private LocalDate _opened;

	private LocalDate _pricesFrom;

	private LocalDate _until;

	private YearlyGains(LocalDate from, LocalDate to, boolean running, boolean isTotal, Set<K> exchanged) {
		_from = from;
		_to = to;
		_running = running;
		_isTotal = isTotal;
		_exchanged = exchanged;
	}

	/**
	 * The years from the first one something is known of, the oldest first.
	 *
	 * @param positions
	 *        The securities: one, or all of a portfolio.
	 */
	static <S, K> List<Year<S>> years(Map<S, Position<K>> positions, LocalDate today) {
		int last = last(positions.values(), today);
		int first = first(positions.values(), last, today);
		Set<K> exchanged = exchanged(positions.values());
		List<Year<S>> result = new ArrayList<>();
		for (int year = first; year <= last; year++) {
			result.add(period(positions, exchanged, year, year, isRunning(year, last, today), false));
		}
		return result;
	}

	/**
	 * All years as a single one, without a return. It goes until the last known price of each security, so a price that is missing between the years or for the
	 * end of the last one does not matter for it. <code>null</code> if there are no years.
	 */
	static <S, K> Year<S> total(Map<S, Position<K>> positions, LocalDate today) {
		int last = last(positions.values(), today);
		int first = first(positions.values(), last, today);
		if (first > last) {
			return null;
		}
		Year<S> all = period(positions, exchanged(positions.values()), first, last, true, true);
		return new Year<>(all.year(), all.from(), all.pricesFrom(), all.until(), all.start(), all.paidIn(), all.takenOut(), all.income(), all.end(), all.gain(), null, all.problems());
	}

	/** The bookings of these securities that are a side of an exchange. */
	private static <K> Set<K> exchanged(Collection<Position<K>> positions) {
		return positions.stream().flatMap(position -> position.lines().stream().filter(line -> line.event() != null).map(line -> line.event().key())
			.filter(position.exchanges()::containsKey)).collect(Collectors.toSet());
	}

	private static boolean isRunning(int year, int last, LocalDate today) {
		return year == last && year >= today.getYear();
	}

	private static <K> int last(Collection<Position<K>> positions, LocalDate today) {
		int result = Integer.MIN_VALUE;
		for (Position<K> position : positions) {
			LocalDate day = position.days().max(Comparator.naturalOrder()).orElse(null);
			if (day == null) {
				continue;
			}
			result = Math.max(result, day.getYear());
			if (!Units.isNone(SecuritySheet.held(position.lines()))) {
				Price price = position.price(LocalDate.MIN, LocalDate.MAX);
				result = Math.max(result, Math.max(today.getYear() - 1, price == null ? result : price.day().getYear()));
			}
		}
		return result;
	}

	private static <K> int first(Collection<Position<K>> positions, int last, LocalDate today) {
		return positions.stream().mapToInt(position -> first(position, last, today)).min().orElse(Integer.MAX_VALUE);
	}

	private static <K> int first(Position<K> position, int last, LocalDate today) {
		LocalDate day = position.days().min(Comparator.naturalOrder()).orElse(null);
		if (day == null) {
			return Integer.MAX_VALUE;
		}
		int year = day.getYear();
		Line<K> opening = position.opening();
		if (opening != null && position.days().filter(other -> other.getYear() == year).count() == 1) {
			LocalDate end = LocalDate.of(year, 12, 31);
			Price price = isRunning(year, last, today) ? position.price(day, end) : position.priceOf(end);
			if (price != null && !price.day().isAfter(day)) {
				// The first document is that of the end of the year: it says nothing about the year.
				return year + 1;
			}
		}
		return year;
	}

	private static <S, K> Year<S> period(Map<S, Position<K>> positions, Set<K> exchanged, int first, int last, boolean running, boolean isTotal) {
		YearlyGains<S, K> result = new YearlyGains<>(LocalDate.of(first, 1, 1), LocalDate.of(last, 12, 31), running, isTotal, exchanged);
		positions.forEach(result::add);
		return result.year(first);
	}

	private void add(S security, Position<K> position) {
		LocalDate until = _to;
		double held = position.units(_to);
		Price last = null;
		if (_running && Units.isNone(held)) {
			until = position.days().filter(this::isWithin).max(Comparator.naturalOrder()).orElse(null);
			if (until == null) {
				return;
			}
		} else if (_running) {
			last = position.price(_isTotal ? LocalDate.MIN : _to.withDayOfYear(1), _to);
			LocalDate day = last == null ? null : last.day();
			if (day == null || position.lines().stream().anyMatch(line -> isExchanged(position, line) && line.day().isAfter(day))) {
				last = null;
				problem(Unknown.NO_PRICE_YET, security, _to);
			} else {
				until = day;
				_pricesFrom = _pricesFrom == null || day.isBefore(_pricesFrom) ? day : _pricesFrom;
			}
		} else if (!Units.isNone(held)) {
			last = position.priceOf(_to);
			if (last == null) {
				problem(Unknown.PRICE, security, _to);
			}
		}
		_until = _until == null || until.isAfter(_until) ? until : _until;
		if (last != null) {
			_end += position.value(position.units(until), last, until);
		} else if (!Units.isNone(held)) {
			_isEndKnown = false;
		}
		addStart(security, position);
		for (Line<K> line : position.lines()) {
			if (line.kind() == Kind.MISSING) {
				if (line.day() == null || !line.day().isBefore(_from) && (line.since() == null || line.since().isBefore(_to))) {
					problem(Unknown.MISSING, security, line.day());
					_isMoneyKnown = false;
				}
			} else if (line.event() != null && isWithin(line.day()) && !line.day().isAfter(until)) {
				addMoney(security, position, line);
			}
		}
		for (Amount income : position.income()) {
			if (isWithin(income.day()) && !income.day().isAfter(until)) {
				_income += Cents.round(income.amount());
			}
		}
	}

	private boolean isWithin(LocalDate day) {
		return day != null && !day.isBefore(_from) && !day.isAfter(_to);
	}

	/** Whether the line is a side of an exchange whose other one is one of these securities in the same period: nothing is paid for it. */
	private boolean isExchanged(Position<K> position, Line<K> line) {
		Exchange<K> exchange = line.event() == null ? null : position.exchanges().get(line.event().key());
		return exchange != null && _exchanged.contains(exchange.other()) && isWithin(line.day()) && isWithin(exchange.day());
	}

	private void problem(Unknown kind, S security, LocalDate day) {
		_problems.add(new Problem<>(kind, security, day));
	}

	private void addStart(S security, Position<K> position) {
		Line<K> opening = position.opening();
		if (opening != null && isWithin(opening.day())) {
			LocalDate day = opening.day();
			Price price = position.priceOf(day);
			// A settlement of that day says that there were units before, but not which.
			if (price == null || position.lines().stream().anyMatch(line -> line.event() != null && day.equals(line.day()))) {
				problem(Unknown.OPENING, security, day);
				_isStartKnown = false;
			} else {
				_opened = _opened == null || day.isBefore(_opened) ? day : _opened;
				start(day, position.value(opening.quantity(), price, day));
			}
			return;
		}
		LocalDate before = _from.minusDays(1);
		double units = position.units(before);
		if (Units.isNone(units)) {
			return;
		}
		Price price = position.priceOf(before);
		if (price == null) {
			problem(Unknown.PRICE, security, before);
			_isStartKnown = false;
		} else {
			start(before, position.value(units, price, before));
		}
	}

	private void start(LocalDate day, long value) {
		_start += value;
		_money.add(new Amount(day, value));
	}

	private void addMoney(S security, Position<K> position, Line<K> line) {
		double cost = line.event().cost();
		if (line.event().movement() == Movement.TRADE) {
			move(line.day(), Cents.round(cost + position.fee(line.event().key())), line.quantity() > 0);
		} else if (line.event().movement() == Movement.TRANSFER && !isExchanged(position, line)) {
			Price price = position.priceOf(line.day());
			if (price == null && Double.isNaN(cost)) {
				problem(Unknown.TRANSFER, security, line.day());
				_isMoneyKnown = false;
			} else {
				move(line.day(), price == null ? Cents.round(cost) : position.value(line.quantity(), price, line.day()), line.quantity() > 0);
			}
		}
	}

	private void move(LocalDate day, long cents, boolean isIn) {
		if (isIn) {
			_paidIn += cents;
		} else {
			_takenOut -= cents;
		}
		_money.add(new Amount(day, cents));
	}

	private Year<S> year(int year) {
		_problems.sort(Comparator.comparing(Problem::kind));
		boolean isKnown = _problems.isEmpty();
		long gain = _end - _start - _paidIn + _takenOut + _income;
		boolean isOpened = _opened != null && _money.stream().noneMatch(money -> money.day().isBefore(_opened));
		return new Year<>(year, isOpened ? _opened : null, _running ? _pricesFrom : null, _running && _until != null && _until.isBefore(_to) ? _until : null,
			known(_isStartKnown, _start), known(_isMoneyKnown, _paidIn), known(_isMoneyKnown, _takenOut), Long.valueOf(_income), known(_isEndKnown, _end), known(isKnown, gain),
			isKnown ? rate(gain, isOpened ? _opened : _from.minusDays(1)) : null, List.copyOf(_problems));
	}

	private static Long known(boolean isKnown, long cents) {
		return isKnown ? Long.valueOf(cents) : null;
	}

	private Double rate(long gain, LocalDate start) {
		if (_until == null || !_until.isAfter(start)) {
			return null;
		}
		double days = _until.toEpochDay() - start.toEpochDay();
		double atWork = 0;
		double paid = 0;
		for (Amount money : _money) {
			atWork += money.amount() * (_until.toEpochDay() - money.day().toEpochDay()) / days;
			paid += Math.max(0, money.amount());
		}
		return atWork <= 0 || atWork < paid * LEAST_PART ? null : Double.valueOf(gain / atWork);
	}

}
