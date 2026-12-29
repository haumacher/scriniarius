/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.util.Resources;

/**
 * The lines of an account with its balance, calculated from the bookings and from the balances the documents of the bank
 * state. Nothing of it is stored.
 *
 * <p>
 * The stated balances are fixed points: the balance on a day is that of the last one before it and what was booked since;
 * before the first one, it is calculated backwards. What the bookings alone do not explain gets a line of its own:
 * </p>
 * <ul>
 * <li>{@link Kind#OPENING}: the account had money before the first booking.</li>
 * <li>{@link Kind#MISSING}: between two fixed points there are days no document covers. The amount is what the bookings
 * lack until the second one. If they lack nothing, a document is missing only if both neighbours print the time they cover
 * and there are too many days between them for holidays: otherwise the balance shows that nothing was booked.</li>
 * <li>{@link Kind#DIFFERS}: all days are covered, and yet the bookings do not lead to the stated balance.</li>
 * </ul>
 *
 * <p>
 * Without any document of a bank, the balance is the sum of the bookings.
 * </p>
 *
 * <p>
 * The account of a loan begins with the debt that is entered ({@link Kind#DEBT}): what was paid until that day does not count.
 * There, and on the account of its interest, what is not booked yet is calculated by {@link LoanSheet}.
 * </p>
 */
final class AccountSheet {

	/** The most days without a banking day: Christmas or Easter with a weekend. */
	private static final int DAYS_WITHOUT_BANKING = 5;

	/** What a line is that no booking stands behind. */
	enum Kind {
		OPENING, MISSING, DIFFERS, DEBT, INTEREST, CORRECTION;

		/** The name in the result of a script. */
		String scriptName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/**
	 * What is one line: a posting, or all postings of a payment on the account.
	 *
	 * @param postings
	 *        The postings on the account, none for a payment that does not count for the balance.
	 */
	record Entry(TLObject payment, List<TLObject> postings) {
		// Pure value.
	}

	/**
	 * A line.
	 *
	 * @param entry
	 *        What is booked, <code>null</code> for a calculated line.
	 * @param kind
	 *        What a calculated line is, <code>null</code> for a booking.
	 * @param from
	 *        For missing documents, the first day no document covers, and in <code>to</code> the last one. For a calculated interest,
	 *        the days it is for.
	 * @param amount
	 *        The amount in cents, and in <code>balance</code> the one of the account after the line.
	 * @param isCounted
	 *        Whether the amount counts for the balance. What was paid before the debt of a loan was entered does not.
	 * @param loan
	 *        The loan a calculated interest is of, if the account has the interest of several.
	 */
	record Line(Entry entry, Date date, Kind kind, LocalDate from, LocalDate to, long amount, long balance, boolean isCounted, TLObject loan) {

		/** What a calculated line is, in the language of the reader. */
		String title() {
			return kind == null ? null : Resources.getInstance().getString(switch (kind) {
				case OPENING -> I18NConstants.LINE_OPENING;
				case DIFFERS -> I18NConstants.LINE_DIFFERS;
				case MISSING -> I18NConstants.LINE_MISSING;
				case DEBT -> I18NConstants.LINE_DEBT;
				case INTEREST -> I18NConstants.LINE_INTEREST;
				case CORRECTION -> I18NConstants.LINE_CORRECTION;
			});
		}

		/** The days a statement is missing of or an interest is for, in the language of the reader. */
		String days() {
			if (kind != Kind.MISSING && kind != Kind.INTEREST) {
				return null;
			}
			Resources resources = Resources.getInstance();
			DateTimeFormatter format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(resources.getLocale());
			String days = from.equals(to) ? format.format(from) : resources.getString(I18NConstants.LINE_DAYS__FROM_TO.fill(format.format(from), format.format(to)));
			return loan == null ? days : loan.tValueByName("name") + ", " + days;
		}

		/** All that a calculated line says. */
		String text() {
			return days() == null ? title() : title() + ", " + days();
		}

	}

	/** An entry with what decides its place. */
	private record Placed(Entry entry, Date date, LocalDate day, Comparable<?> document, Integer number, long amount) {
		// Pure value.
	}

	/**
	 * What a document of the bank tells.
	 *
	 * @param isExport
	 *        Whether it may lack bookings of its last day.
	 */
	private record Statement(LocalDate from, LocalDate to, boolean stated, LocalDate completeTo, Coverage.Balance opening, Coverage.Balance closing,
			boolean isExport) {

		static Statement of(TLObject part) {
			return new Statement(Days.of(part.tValueByName("from")), Days.of(part.tValueByName("to")),
				Boolean.TRUE.equals(part.tValueByName("periodStated")), Days.of(part.tValueByName("completeTo")), balance(part, "opening"),
				balance(part, "closing"), "accountExport".equals(name(part.tValueByName("kind"))));
		}

		private static Coverage.Balance balance(TLObject part, String name) {
			LocalDate day = Days.of(part.tValueByName(name + "Day"));
			return day == null ? null : new Coverage.Balance(day, Cents.round(((Number) part.tValueByName(name + "Balance")).doubleValue()));
		}

		private static String name(Object classifier) {
			return classifier == null ? null : ((TLClassifier) classifier).getName();
		}

		/** The first day it covers. */
		LocalDate begin() {
			return from != null ? from : opening != null ? opening.day().plusDays(1) : completeTo;
		}

		/** The day a line of a statement counts for: the bank may book it as of a day outside the statement. */
		LocalDate within(LocalDate day) {
			if (isExport) {
				return day;
			}
			if (opening != null && !day.isAfter(opening.day())) {
				return opening.day().plusDays(1);
			}
			return closing != null && day.isAfter(closing.day()) ? closing.day() : day;
		}

	}

	private final List<Statement> _statements;

	private final List<Line> _lines = new ArrayList<>();

	private long _balance;

	private AccountSheet(Collection<Statement> statements) {
		_statements = List.copyOf(statements);
	}

	/**
	 * The lines of the entries and the calculated ones, the oldest first.
	 *
	 * @param account
	 *        The account, <code>null</code> if the dossier has none.
	 * @param entries
	 *        What is booked on the account. The payments of the postings are loaded.
	 */
	static List<Line> lines(PreloadContext context, TLObject account, List<Entry> entries) {
		Map<TLObject, Statement> statements = account == null ? Map.of() : statements(context, account);
		if (!statements.isEmpty()) {
			List<TLObject> postings = entries.stream().flatMap(entry -> entry.postings().stream()).toList();
			BankRecords.preloadSources(context, postings);
			MetaElementUtil.preloadAttribute(context, postings, BankRecords.BOOKING_DATE);
			MetaElementUtil.preloadAttribute(context, postings, BankRecords.VALUE_DATE);
		}
		List<Placed> placed = new ArrayList<>(entries.size());
		for (Entry entry : entries) {
			placed.add(place(entry, statements));
		}
		// The order of creation is that of the identifiers. A revision does not tell it: the history may be discarded.
		placed.sort(Comparator.comparing(Placed::day, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(entry -> key(entry.document()), Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(Placed::number, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(entry -> entry.entry().payment().tIdLocal())
			.thenComparing(entry -> entry.entry().postings().isEmpty() ? null : entry.entry().postings().get(0).tIdLocal(),
				Comparator.nullsLast(Comparator.naturalOrder())));
		AccountSheet sheet = new AccountSheet(statements.values());
		TLObject dossier = account == null ? null : account.tContainer();
		if (Loans.isLoan(dossier)) {
			sheet.calculateLoan(placed, dossier);
			return sheet._lines;
		}
		List<TLObject> loans = dossier == null || !statements.isEmpty() ? List.of() : Loans.withInterestOn(dossier);
		if (loans.isEmpty()) {
			sheet.calculate(placed);
		} else {
			sheet.calculateInterest(placed, loans);
		}
		return sheet._lines;
	}

	@SuppressWarnings("unchecked")
	private static Comparable<Object> key(Comparable<?> value) {
		return (Comparable<Object>) value;
	}

	/** What the documents booked on the account state, by document. */
	private static Map<TLObject, Statement> statements(PreloadContext context, TLObject account) {
		List<TLObject> parts = BankRecords.bookedOn(account);
		Map<TLObject, Statement> result = new HashMap<>();
		MetaElementUtil.reversePreloadAttribute(context, parts, BankRecords.bankDocumentPart());
		preload(context, parts);
		for (TLObject part : parts) {
			result.put(part.tContainer(), Statement.of(part));
		}
		return result;
	}

	/** The days of the account that the given documents of a bank cover, see {@link #preload}. */
	static CoveredDays covered(Collection<TLObject> parts) {
		return new CoveredDays(parts.stream().map(Statement::of).filter(statement -> statement.completeTo() != null && statement.begin() != null)
			.map(statement -> new CoveredDays.Period(statement.begin(), statement.completeTo())).toList());
	}

	/** Loads what {@link Statement#of(TLObject)} reads. */
	static void preload(PreloadContext context, List<TLObject> parts) {
		for (String attribute : List.of("from", "to", "periodStated", "completeTo", "openingDay", "openingBalance", "closingDay", "closingBalance", "kind")) {
			MetaElementUtil.preloadAttribute(context, parts, attribute);
		}
	}

	private static Placed place(Entry entry, Map<TLObject, Statement> statements) {
		long amount = Cents.sum(entry.postings());
		Date date = (Date) entry.payment().tValueByName(Payments.DATE);
		if (statements.isEmpty() || entry.postings().isEmpty()) {
			return new Placed(entry, date, Days.of(date), null, null, amount);
		}
		TLObject posting = entry.postings().stream().filter(other -> !BankRecords.sources(other).isEmpty()).findFirst().orElse(null);
		if (posting == null) {
			return new Placed(entry, date, Days.of(date), null, null, amount);
		}
		Object booked = posting.tValueByName(BankRecords.BOOKING_DATE);
		Object stated = booked == null ? posting.tValueByName(BankRecords.VALUE_DATE) : booked;
		LocalDate day = Days.of(stated == null ? date : stated);
		List<TLObject> sources = BankRecords.sources(posting);
		for (TLObject source : sources) {
			Statement statement = statements.get(BankRecords.document(source));
			if (statement != null && day != null) {
				day = statement.within(day);
			}
		}
		TLObject first = sources.get(0);
		return new Placed(entry, stated == null ? date : (Date) stated, day, (Comparable<?>) BankRecords.document(first).tIdLocal(),
			(Integer) first.tValueByName(BankRecords.LINE), amount);
	}

	private void calculate(List<Placed> entries) {
		List<Coverage.Balance> points = _statements.stream()
			.flatMap(statement -> Stream.of(statement.opening(), statement.closing())).filter(point -> point != null).distinct()
			.sorted(Comparator.comparing(Coverage.Balance::day)).toList();
		if (points.isEmpty()) {
			entries.forEach(this::book);
			return;
		}
		int next = 0;
		Coverage.Balance first = points.get(0);
		long before = first.cents() - entries.stream().filter(entry -> isUntil(entry, first.day())).mapToLong(Placed::amount).sum();
		if (before != 0) {
			LocalDate day = entries.isEmpty() || !isUntil(entries.get(0), first.day()) ? first.day() : entries.get(0).day();
			calculated(Kind.OPENING, day, null, before);
		}
		next = bookUntil(entries, next, first.day());
		Coverage.Balance previous = first;
		for (Coverage.Balance point : points.subList(1, points.size())) {
			long booked = 0;
			for (int n = next; n < entries.size() && isUntil(entries.get(n), point.day()); n++) {
				booked += entries.get(n).amount();
			}
			long lacking = point.cents() - _balance - booked;
			LocalDate[] gap = gap(previous.day().plusDays(1), point.day());
			if (gap != null && (lacking != 0 || isMissing(gap))) {
				next = bookUntil(entries, next, gap[1]);
				calculated(Kind.MISSING, gap[1], gap[0], lacking);
				next = bookUntil(entries, next, point.day());
			} else {
				next = bookUntil(entries, next, point.day());
				if (lacking != 0) {
					calculated(Kind.DIFFERS, point.day(), null, lacking);
				}
			}
			previous = point;
		}
		entries.subList(next, entries.size()).forEach(this::book);
	}

	private void calculateLoan(List<Placed> entries, TLObject dossier) {
		LocalDate day = Loans.debtDay(dossier);
		for (Placed entry : entries) {
			if (isUntil(entry, day) && !entry.entry().postings().isEmpty()) {
				_lines.add(new Line(entry.entry(), entry.date(), null, null, null, entry.amount(), 0, false, null));
			}
		}
		calculated(Kind.DEBT, day, null, -Cents.round(((Number) Contracts.contract(dossier).tValueByName(Loans.REMAINING_DEBT)).doubleValue()));
		List<Placed> later = entries.stream().filter(entry -> !isUntil(entry, day) || entry.entry().postings().isEmpty()).toList();
		List<TLObject> payments = entries.stream().filter(entry -> !entry.entry().postings().isEmpty()).map(entry -> entry.entry().payment()).toList();
		// Of a day, first what was paid, then the interest.
		Map<Boolean, List<Placed>> parts = later.stream().collect(Collectors.partitioningBy(entry -> Boolean.valueOf(Loans.isInterest(entry.entry().payment()))));
		List<Runnable> lines = new ArrayList<>();
		List<LocalDate> days = new ArrayList<>();
		parts.get(Boolean.FALSE).forEach(entry -> add(lines, days, entry.day(), () -> book(entry)));
		parts.get(Boolean.TRUE).forEach(entry -> add(lines, days, entry.day(), () -> book(entry)));
		Loans.notBooked(dossier, payments).forEach(change -> add(lines, days, change.day(), () -> calculated(change, -change.cents(), null)));
		lines.forEach(Runnable::run);
	}

	private void calculateInterest(List<Placed> entries, List<TLObject> loans) {
		List<Runnable> lines = new ArrayList<>();
		List<LocalDate> days = new ArrayList<>();
		entries.forEach(entry -> add(lines, days, entry.day(), () -> book(entry)));
		List<TLObject> payments = entries.stream().map(entry -> entry.entry().payment()).toList();
		for (TLObject loan : loans) {
			Loans.notBooked(loan, payments).stream().filter(change -> change.kind() == LoanSheet.Kind.INTEREST)
				.forEach(change -> add(lines, days, change.day(), () -> calculated(change, change.cents(), loans.size() > 1 ? loan : null)));
		}
		lines.forEach(Runnable::run);
	}

	/** Adds a line behind all others until its day. What has no day comes last. */
	private static void add(List<Runnable> lines, List<LocalDate> days, LocalDate day, Runnable line) {
		int place = lines.size();
		while (place > 0 && day != null && (days.get(place - 1) == null || days.get(place - 1).isAfter(day))) {
			place--;
		}
		lines.add(place, line);
		days.add(place, day);
	}

	private void calculated(LoanSheet.Change change, long amount, TLObject loan) {
		_balance += amount;
		boolean isInterest = change.kind() == LoanSheet.Kind.INTEREST;
		_lines.add(new Line(null, Days.stored(change.day()), isInterest ? Kind.INTEREST : Kind.CORRECTION, isInterest ? change.from() : null, isInterest ? change.day() : null,
			amount, _balance, true, loan));
	}

	private static boolean isUntil(Placed entry, LocalDate day) {
		return entry.day() != null && !entry.day().isAfter(day);
	}

	private int bookUntil(List<Placed> entries, int start, LocalDate day) {
		int next = start;
		while (next < entries.size() && isUntil(entries.get(next), day)) {
			book(entries.get(next++));
		}
		return next;
	}

	private void book(Placed entry) {
		_balance += entry.amount();
		_lines.add(new Line(entry.entry(), entry.date(), null, null, null, entry.amount(), _balance, true, null));
	}

	private void calculated(Kind kind, LocalDate day, LocalDate from, long amount) {
		_balance += amount;
		_lines.add(new Line(null, Days.stored(day), kind, from, from == null ? null : day, amount, _balance, true, null));
	}

	/** The first and the last of the given days no document covers, <code>null</code> if all are covered. */
	private LocalDate[] gap(LocalDate from, LocalDate to) {
		LocalDate first = from;
		LocalDate last = to;
		for (boolean moved = true; moved;) {
			moved = false;
			for (Statement statement : _statements) {
				if (statement.completeTo() == null) {
					continue;
				}
				if (!statement.begin().isAfter(first) && !statement.completeTo().isBefore(first)) {
					first = statement.completeTo().plusDays(1);
					moved = true;
				}
				if (!statement.begin().isAfter(last) && !statement.completeTo().isBefore(last)) {
					last = statement.begin().minusDays(1);
					moved = true;
				}
			}
		}
		return first.isAfter(last) ? null : new LocalDate[] { first, last };
	}

	/** Whether a document is missing for the days, although nothing is lacking. */
	private boolean isMissing(LocalDate[] gap) {
		return gap[0].plusDays(DAYS_WITHOUT_BANKING).compareTo(gap[1]) <= 0
			&& _statements.stream().anyMatch(statement -> statement.stated() && gap[0].minusDays(1).equals(statement.completeTo())
				&& statement.completeTo().equals(statement.to()))
			&& _statements.stream().anyMatch(statement -> statement.stated() && statement.begin().equals(gap[1].plusDays(1)));
	}

}
