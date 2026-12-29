/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * The debt of a loan, calculated from its payments, and compared with what the lender states about it.
 *
 * <p>
 * The interest is calculated for each month, in whole cents, and increases the debt at the end of the month. A statement of the
 * lender that agrees with that is a fixed point: its interest replaces the calculated one, and the calculation goes on from the
 * debt it states. One that does not agree is none, unless a person has taken it over.
 * </p>
 *
 * <p>
 * Lenders calculate differently ({@link Method}). The usual way is used until a statement agrees with another one only: then
 * that one is used from there on.
 * </p>
 *
 * <p>
 * The result depends only on what is given, not on the order in which it became known.
 * </p>
 *
 * @param <D>
 *        The type of a document.
 */
final class LoanSheet<D> {

	/** How the interest of a time within one month is calculated. The first is the usual one. */
	enum Method {

		/** The debt at the beginning of a month counts for all of it, and a month has 30 of 360 days. */
		MONTHLY(360),

		/** A payment counts from its day on, and a month has 30 of 360 days. */
		DAILY(360),

		/** A payment counts from its day on, and a month has its real days of 365. */
		ACTUAL_365(365),

		/** A payment counts from its day on, and a month has its real days of 360. */
		ACTUAL_360(360);

		private final int _daysOfYear;

		Method(int daysOfYear) {
			_daysOfYear = daysOfYear;
		}

		/** The day of the month, the last one of a shorter month being the 30th. */
		private int day(LocalDate day, boolean isEnd) {
			if (this == ACTUAL_365 || this == ACTUAL_360) {
				return day.getDayOfMonth();
			}
			return isEnd && isMonthEnd(day) ? 30 : Math.min(day.getDayOfMonth(), 30);
		}

		/**
		 * The interest of a time within one month.
		 *
		 * @param before
		 *        The day before the first one, and in <code>last</code> the last one.
		 * @param debt
		 *        The debt at the end of the day before the first one.
		 * @param movements
		 *        What was paid in that time, in the order of the days.
		 */
		long interest(LocalDate before, LocalDate last, long debt, List<Movement> movements, BigDecimal percent) {
			// The days up to the one before the first, none at the beginning of a month.
			int counted = isMonthEnd(before) ? 0 : day(before, false);
			long owed = debt;
			long sum = 0;
			if (this != MONTHLY) {
				for (Movement movement : movements) {
					int until = Math.max(counted, day(movement.day(), false) - 1);
					sum += Math.max(0, owed) * (until - counted);
					counted = until;
					owed -= movement.cents();
				}
			}
			sum += Math.max(0, owed) * (day(last, true) - counted);
			return percent.multiply(BigDecimal.valueOf(sum)).divide(BigDecimal.valueOf(100L * _daysOfYear), 0, RoundingMode.HALF_UP).longValueExact();
		}

	}

	/**
	 * What is entered about a loan.
	 *
	 * @param day
	 *        The day at whose end <code>cents</code> were owed.
	 * @param rates
	 *        The rates in the order of their days. The first one also holds before its day.
	 * @param small
	 *        A debt up to this amount is a difference of the calculation and bears no interest.
	 */
	record Loan(LocalDate day, long cents, List<Rate> rates, long small) {

		BigDecimal percentOn(LocalDate day) {
			BigDecimal result = rates.get(0).percent();
			for (Rate rate : rates) {
				if (!rate.from().withDayOfMonth(1).isAfter(day)) {
					result = rate.percent();
				}
			}
			return result;
		}

		private Loan with(BigDecimal percent) {
			return new Loan(day, cents, List.of(new Rate(day, percent)), small);
		}

	}

	/** The interest per year in percent, from the month of the day on. */
	record Rate(LocalDate from, BigDecimal percent) {
		// Pure value.
	}

	/** What was paid: it reduces the debt. A negative amount increases it. */
	record Movement(LocalDate day, long cents) {
		// Pure value.
	}

	/** What a person has said about a statement that does not agree. */
	enum Answer {
		NONE, TAKEN, LEFT;
	}

	/**
	 * What the lender states.
	 *
	 * @param interest
	 *        The interest from the day <code>from</code> to the day <code>to</code>, both included.
	 * @param debt
	 *        What is owed at the end of that time.
	 */
	record Statement<D>(D document, LocalDate from, LocalDate to, long interest, long debt, Answer answer) {
		// Pure value.
	}

	/**
	 * What is known about the payments.
	 */
	interface Known {

		/** The last day known, <code>null</code> if there is none. */
		LocalDate last();

		/** Whether all payments of the days are known. */
		boolean covers(LocalDate from, LocalDate to);

	}

	/** What comes of a statement. */
	enum Outcome {

		/** Its interest is booked. */
		BOOKED,

		/** It does not agree. */
		DIFFERS,

		/** The payments of its time are not known yet. */
		WAITS,

		/** Another statement tells of its time. */
		COVERED,

		/** It is about the time before the debt that is entered. */
		BEFORE;
	}

	/**
	 * A statement with what was calculated for the same time.
	 *
	 * @param stated
	 *        The stated interest without that of earlier statements of the same time, <code>null</code> as the calculated one.
	 * @param interest
	 *        The calculated interest, <code>null</code> if it cannot be compared: the statement begins before the debt that is
	 *        entered, or in the middle of another statement.
	 * @param debt
	 *        The calculated debt, <code>null</code> if nothing is calculated.
	 * @param booked
	 *        The interest that is booked, if it is.
	 * @param since
	 *        The first day of the interest that is booked.
	 * @param agrees
	 *        Whether it agrees with what was calculated.
	 * @param paidMore
	 *        How much more was paid according to the lender, <code>null</code> if that cannot be told.
	 * @param rate
	 *        The rate with which it would agree, <code>null</code> if there is none.
	 * @param other
	 *        The document that tells of its time, if it is covered.
	 */
	record Compared<D>(Statement<D> statement, Outcome outcome, Long stated, Long interest, Long debt, long booked, LocalDate since, boolean agrees, Long paidMore,
			BigDecimal rate, D other) {

		private static <D> Compared<D> without(Statement<D> statement, Outcome outcome, Long debt, D other) {
			return new Compared<>(statement, outcome, null, null, debt, 0, null, false, null, null, other);
		}

	}

	/** What changes the debt without being booked. */
	enum Kind {
		INTEREST, CORRECTION;
	}

	/**
	 * A change of the debt that nobody has booked.
	 *
	 * @param from
	 *        The first day of the interest.
	 * @param day
	 *        The last one, on which it increases the debt.
	 */
	record Change(Kind kind, LocalDate from, LocalDate day, long cents) {
		// Pure value.
	}

	/** The debt at the end of a day. */
	private record Point(LocalDate day, long debt) {
		// Pure value.
	}

	/** What was calculated from one point on. */
	private record Walk(List<Change> interest, long debt) {

		long interestSince(LocalDate from) {
			return interest.stream().filter(change -> !change.from().isBefore(from)).mapToLong(Change::cents).sum();
		}

	}

	/** How many days before its day a payment may be made. */
	private static final int DAYS_EARLY = 3;

	private final Loan _loan;

	private final List<Movement> _movements;

	private final Known _known;

	private final List<Change> _changes = new ArrayList<>();

	private final List<Compared<D>> _compared = new ArrayList<>();

	private Method _method = Method.MONTHLY;

	private Point _point;

	/** Until when the interest is calculated. */
	private LocalDate _until;

	/**
	 * Calculates the debt.
	 *
	 * @param statements
	 *        The statements of the lender, the newest document first: of several about the same time, that one holds.
	 */
	LoanSheet(Loan loan, Collection<Movement> movements, List<Statement<D>> statements, Known known) {
		_loan = loan;
		_movements = movements.stream().filter(movement -> movement.day().isAfter(loan.day())).sorted(Comparator.comparing(Movement::day)).toList();
		_known = known;
		_point = new Point(loan.day(), loan.cents());
		// The sorting keeps the newest of the same time first.
		statements.stream().sorted(Comparator.comparing((Statement<D> statement) -> statement.to()).thenComparing(Statement::from)).forEach(this::compare);
		_until = _point.day();
		if (known.last() != null) {
			LocalDate last = isMonthEnd(known.last()) ? known.last() : known.last().withDayOfMonth(1).minusDays(1);
			_changes.addAll(walk(_loan, _method, _point, last, null).interest());
			_until = last.isAfter(_until) ? last : _until;
		}
	}

	/** What nobody has booked: the calculated interest and the corrections, in the order of the days. */
	List<Change> changes() {
		return _changes;
	}

	/** The statements in the order of the time they tell of. */
	List<Compared<D>> compared() {
		return _compared;
	}

	/** How interest is calculated after the last statement. */
	Method method() {
		return _method;
	}

	/** The first statement a person has to be asked about, <code>null</code> if there is none. */
	Compared<D> asked() {
		return _compared.stream().filter(compared -> compared.outcome() == Outcome.DIFFERS && compared.statement().answer() == Answer.NONE).findFirst().orElse(null);
	}

	/** The rate that holds on the day. */
	BigDecimal percentOn(LocalDate day) {
		return _loan.percentOn(day);
	}

	/** The day until which interest is calculated or stated. */
	LocalDate until() {
		return _until;
	}

	/** What is owed with all that was paid. */
	long debt() {
		return debt(LocalDate.MAX);
	}

	/** The debt at the end of the day, with all that is calculated until then. */
	long debt(LocalDate day) {
		return _loan.cents() - _movements.stream().filter(movement -> !movement.day().isAfter(day)).mapToLong(Movement::cents).sum()
			+ _changes.stream().filter(change -> !change.day().isAfter(day)).mapToLong(Change::cents).sum()
			+ _compared.stream().filter(compared -> compared.outcome() == Outcome.BOOKED && !compared.statement().to().isAfter(day)).mapToLong(Compared::booked).sum();
	}

	private void compare(Statement<D> statement) {
		if (!statement.to().isAfter(_loan.day())) {
			_compared.add(Compared.without(statement, Outcome.BEFORE, statement.to().equals(_loan.day()) ? Long.valueOf(_loan.cents()) : null, null));
			return;
		}
		if (!statement.to().isAfter(_point.day())) {
			D other = _compared.stream().filter(compared -> compared.outcome() == Outcome.BOOKED && !compared.statement().to().isBefore(statement.to()))
				.map(compared -> compared.statement().document()).findFirst().orElse(null);
			_compared.add(Compared.without(statement, Outcome.COVERED, null, other));
			return;
		}
		// The newest one of the same time holds, whatever comes of it.
		D newer = _compared.stream().map(Compared::statement).filter(other -> other.to().equals(statement.to()) && other.from().equals(statement.from()))
			.map(Statement::document).findFirst().orElse(null);
		if (newer != null) {
			_compared.add(Compared.without(statement, Outcome.COVERED, null, newer));
			return;
		}
		if (statement.answer() != Answer.TAKEN && !_known.covers(_point.day().plusDays(1), statement.to())) {
			_compared.add(Compared.without(statement, Outcome.WAITS, null, null));
			return;
		}

		LocalDate since = statement.from().isAfter(_point.day()) ? statement.from() : _point.day().plusDays(1);
		Long stated = statedSince(statement, since);
		Walk found = null;
		long difference = Long.MAX_VALUE;
		Method method = _method;
		for (Method candidate : methods()) {
			Walk walk = walk(_loan, candidate, _point, statement.to(), since);
			if (agrees(walk, statement, stated, since)) {
				long other = Math.abs(walk.debt() - statement.debt()) + (stated == null ? 0 : Math.abs(walk.interestSince(since) - stated.longValue()));
				if (other < difference) {
					found = walk;
					method = candidate;
					difference = other;
				}
				if (candidate == _method) {
					break;
				}
			}
		}
		Walk usual = found == null ? walk(_loan, _method, _point, statement.to(), since) : found;
		Long interest = stated == null ? null : Long.valueOf(usual.interestSince(since));
		Long debt = Long.valueOf(usual.debt());
		if (found == null && statement.answer() != Answer.TAKEN) {
			Long paidMore = stated == null || !since.equals(_point.day().plusDays(1)) ? null
				: Long.valueOf(usual.debt() - interest.longValue() - statement.debt() + stated.longValue());
			if (paidMore != null && Math.abs(paidMore.longValue()) <= months(since, statement.to())) {
				paidMore = Long.valueOf(0);
			}
			_compared.add(new Compared<>(statement, Outcome.DIFFERS, stated, interest, debt, 0, since, false, paidMore,
				paidMore != null && paidMore.longValue() == 0 ? rate(statement, stated, since) : null, null));
			return;
		}

		_method = method;
		List<Change> before = usual.interest().stream().filter(change -> change.from().isBefore(since)).toList();
		_changes.addAll(before);
		long paid = movements(_point.day(), statement.to()).stream().mapToLong(Movement::cents).sum();
		long explained = _point.debt() - paid + before.stream().mapToLong(Change::cents).sum();
		// Without a comparable interest, it is what the debt has increased by.
		long booked = stated != null ? stated.longValue() : found == null ? usual.interestSince(since) : Math.max(0, statement.debt() - explained);
		_compared.add(new Compared<>(statement, Outcome.BOOKED, stated, interest, debt, booked, since, found != null, null, null, null));
		long lacking = statement.debt() - explained - booked;
		if (lacking != 0) {
			_changes.add(new Change(Kind.CORRECTION, statement.to(), statement.to(), lacking));
		}
		_point = new Point(statement.to(), statement.debt());
	}

	/** The current way first. */
	private List<Method> methods() {
		List<Method> result = new ArrayList<>(List.of(Method.values()));
		result.remove(_method);
		result.add(0, _method);
		return result;
	}

	/**
	 * The stated interest since the day, without that of the statements that are booked before it. <code>null</code> if the
	 * statement begins at a time nobody has the interest of.
	 */
	private Long statedSince(Statement<D> statement, LocalDate since) {
		if (statement.from().equals(since)) {
			return Long.valueOf(statement.interest());
		}
		LocalDate next = since;
		long before = 0;
		for (int n = _compared.size() - 1; n >= 0 && next.isAfter(statement.from()); n--) {
			Compared<D> compared = _compared.get(n);
			if (compared.outcome() == Outcome.BOOKED) {
				if (!compared.statement().to().equals(next.minusDays(1))) {
					return null;
				}
				before += compared.booked();
				next = compared.since();
			}
		}
		return next.equals(statement.from()) ? Long.valueOf(statement.interest() - before) : null;
	}

	/** Whether they differ by no more than the rounding of each month. */
	private boolean agrees(Walk walk, Statement<D> statement, Long stated, LocalDate since) {
		return Math.abs(walk.debt() - statement.debt()) <= months(_point.day().plusDays(1), statement.to())
			&& (stated == null || Math.abs(walk.interestSince(since) - stated.longValue()) <= months(since, statement.to()));
	}

	/** How many months the days are in. */
	private static long months(LocalDate from, LocalDate to) {
		return ChronoUnit.MONTHS.between(from.withDayOfMonth(1), to.withDayOfMonth(1)) + 1;
	}

	/** The one rate with at most three decimals, as few as possible, with which the statement would agree. */
	private BigDecimal rate(Statement<D> statement, Long stated, LocalDate since) {
		if (_loan.percentOn(since).compareTo(_loan.percentOn(statement.to())) != 0) {
			return null;
		}
		long base = walk(_loan.with(BigDecimal.ONE), _method, _point, statement.to(), since).interestSince(since);
		if (base <= 0 || stated.longValue() < 0) {
			return null;
		}
		// The interest upon interest makes it slightly less than proportional.
		BigDecimal rate = BigDecimal.valueOf(stated.longValue()).divide(BigDecimal.valueOf(base), 8, RoundingMode.HALF_UP);
		for (int n = 0; n < 5 && rate.signum() > 0; n++) {
			long interest = walk(_loan.with(rate), _method, _point, statement.to(), since).interestSince(since);
			if (interest <= 0) {
				return null;
			}
			rate = rate.multiply(BigDecimal.valueOf(stated.longValue())).divide(BigDecimal.valueOf(interest), 8, RoundingMode.HALF_UP);
		}
		for (int decimals = 1; decimals <= 3; decimals++) {
			BigDecimal rounded = rate.setScale(decimals, RoundingMode.HALF_UP);
			if (agrees(walk(_loan.with(rounded), _method, _point, statement.to(), since), statement, stated, since)) {
				return rounded.stripTrailingZeros();
			}
		}
		return null;
	}

	/**
	 * Calculates month by month.
	 *
	 * @param since
	 *        A day on which a new time begins also within a month, <code>null</code> without one.
	 */
	private Walk walk(Loan loan, Method method, Point start, LocalDate until, LocalDate since) {
		List<Change> interest = new ArrayList<>();
		LocalDate cut = since == null ? null : since.minusDays(1);
		LocalDate day = start.day();
		long debt = start.debt();
		int next = 0;
		while (next < _movements.size() && !_movements.get(next).day().isAfter(day)) {
			next++;
		}
		while (day.isBefore(until)) {
			LocalDate first = day.plusDays(1);
			LocalDate end = first.withDayOfMonth(first.lengthOfMonth());
			if (end.isAfter(until)) {
				end = until;
			}
			if (cut != null && cut.isAfter(day) && cut.isBefore(end)) {
				end = cut;
			}
			int from = next;
			while (next < _movements.size() && !_movements.get(next).day().isAfter(end)) {
				next++;
			}
			List<Movement> movements = _movements.subList(from, next);
			long cents = debt <= loan.small() && movements.stream().allMatch(movement -> movement.cents() >= 0) ? 0
				: method.interest(day, end, debt, movements, loan.percentOn(first));
			if (cents != 0) {
				interest.add(new Change(Kind.INTEREST, first, end, cents));
			}
			debt += cents - movements.stream().mapToLong(Movement::cents).sum();
			day = end;
		}
		return new Walk(interest, debt);
	}

	private List<Movement> movements(LocalDate after, LocalDate until) {
		return _movements.stream().filter(movement -> movement.day().isAfter(after) && !movement.day().isAfter(until)).toList();
	}

	static boolean isMonthEnd(LocalDate day) {
		return day.getDayOfMonth() == day.lengthOfMonth();
	}

	/**
	 * The last payment of a loan.
	 *
	 * <p>
	 * It is known when the debt is paid off or will be within the given number of months: then it is the rest of the debt. Before
	 * that, nothing is said about it.
	 * </p>
	 *
	 * @param plan
	 *        The payments as they are agreed.
	 * @param months
	 *        How many months to look ahead.
	 * @return <code>null</code> if it is not known.
	 */
	PaymentPlan.Due lastDue(PaymentPlan plan, int months) {
		LocalDate known = _known.last() == null || _known.last().isBefore(_point.day()) ? _point.day() : _known.last();
		if (!_movements.isEmpty() && _movements.get(_movements.size() - 1).day().isAfter(known)) {
			known = _movements.get(_movements.size() - 1).day();
		}
		LocalDate paid = paidOff();
		if (paid != null) {
			return lastOf(plan, paid);
		}
		// First the interest until the end of the month of the known day, then month by month.
		LocalDate counted = known.withDayOfMonth(known.lengthOfMonth());
		long open = debt(known) + interestAfter(known);
		for (PaymentPlan.Due due = plan.after(known); due != null && !due.day().isAfter(known.plusMonths(months)); due = plan.after(due.day())) {
			LocalDate end = due.day().withDayOfMonth(due.day().lengthOfMonth());
			while (counted.isBefore(end)) {
				LocalDate next = counted.plusDays(1);
				next = next.withDayOfMonth(next.lengthOfMonth());
				open += Method.MONTHLY.interest(counted, next, open, List.of(), _loan.percentOn(next));
				counted = next;
			}
			if (open <= due.cents() + _loan.small()) {
				return new PaymentPlan.Due(due.day(), Math.max(0, open), due.interval());
			}
			open -= due.cents();
		}
		return null;
	}

	/** The interest until the end of the month of the day that the debt on that day does not contain yet. */
	private long interestAfter(LocalDate day) {
		LocalDate end = day.withDayOfMonth(day.lengthOfMonth());
		if (day.equals(end) && !_until.isBefore(end)) {
			return 0;
		}
		LocalDate start = earliest(day.withDayOfMonth(1).minusDays(1), _until);
		if (start.isBefore(_loan.day())) {
			start = _loan.day();
		}
		return walk(_loan, _method, new Point(start, debt(start)), end, null).interest().stream().mapToLong(Change::cents).sum();
	}

	private static LocalDate earliest(LocalDate one, LocalDate other) {
		return one.isBefore(other) ? one : other;
	}

	/** The day since when nothing worth mentioning is owed, <code>null</code> if something is. */
	private LocalDate paidOff() {
		LocalDate result = null;
		for (int n = _movements.size() - 1; n >= 0; n--) {
			LocalDate day = _movements.get(n).day();
			// Whether the lender counts the days of the last month is not known before its last statement.
			if (debt(day) > _loan.small() + interestAfter(day)) {
				return result;
			}
			result = day;
		}
		return _loan.cents() <= _loan.small() ? _loan.day() : result;
	}

	/** The payment that has paid the rest. */
	private PaymentPlan.Due lastOf(PaymentPlan plan, LocalDate paid) {
		List<PaymentPlan.Due> dues = plan.until(paid.plusDays(DAYS_EARLY));
		if (dues.isEmpty()) {
			// Before the first payment of the plan: none is expected.
			return new PaymentPlan.Due(paid, 0, null);
		}
		PaymentPlan.Due last = dues.get(dues.size() - 1);
		long rest = _movements.stream().filter(movement -> movement.day().equals(paid)).mapToLong(Movement::cents).sum();
		// Paid off by an additional payment after the regular one, that one stays what it was.
		boolean isRegular = _movements.stream().anyMatch(movement -> !movement.day().equals(paid) && movement.cents() == last.cents()
			&& Math.abs(ChronoUnit.DAYS.between(movement.day(), last.day())) <= Contracts.DAYS_AFTER_END);
		return isRegular || rest <= 0 ? last : new PaymentPlan.Due(last.day(), rest, last.interval());
	}

}
