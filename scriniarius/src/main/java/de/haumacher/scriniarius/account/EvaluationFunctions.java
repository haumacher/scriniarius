/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.DossierYears.Entry;
import de.haumacher.scriniarius.account.DossierYears.Part;
import de.haumacher.scriniarius.account.Evaluations.Balance;
import de.haumacher.scriniarius.account.Evaluations.Evaluation;
import de.haumacher.scriniarius.account.Evaluations.Gap;
import de.haumacher.scriniarius.account.Evaluations.Stand;
import de.haumacher.scriniarius.account.YearlyGains.Problem;
import de.haumacher.scriniarius.account.YearlyGains.Unknown;

/**
 * Functions for TL-Script about what a dossier has cost in each year, see {@link Evaluations}.
 *
 * <p>
 * Who may see a dossier may see all that is in its area, and nothing of another area can be linked with it.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class EvaluationFunctions extends TLScriptFunctions {

	/** Income minus expenses. */
	private static final String DIFFERENCE = "difference";

	private static final String UNEXPLAINED = "unexplained";

	private static final String BALANCE = "balance";

	private static String name(Part part) {
		return part.name().toLowerCase(Locale.ROOT);
	}

	/**
	 * What a dossier with all below it has cost and brought in each year, and what the accounts below it have at the end of each: the numbers of its page.
	 *
	 * <p>
	 * A dictionary. <code>years</code> are the years, the last one first, each a dictionary with <code>year</code>, <code>until</code>, the last day that is known if that is
	 * not the end of the year, <code>title</code>, both as text, and the sums <code>expenses</code>, <code>income</code>, <code>difference</code>, which is income minus expenses, and <code>unexplained</code>. A sum is empty
	 * if there is nothing, or if there are several currencies.
	 * </p>
	 *
	 * <p>
	 * <code>rows</code> are the lines of the page. Each has its <code>part</code>:
	 * </p>
	 * <ul>
	 * <li><code>"expenses"</code> and <code>"income"</code>, a line for each dossier directly below with all it contains, and one for what is in the dossier itself. Both are positive
	 * numbers. The line with <code>total</code> is the sum.</li>
	 * <li><code>"difference"</code>, income minus expenses,</li>
	 * <li><code>"unexplained"</code>, what is lacking on accounts of a bank below because a statement is missing. It is in no sum. It is negative if money came in.</li>
	 * <li><code>"balance"</code>, what an account, a loan or a portfolio has at the end of the year. It is neither an expense nor an income. A debt is negative.</li>
	 * </ul>
	 *
	 * <p>
	 * Besides, a line has <code>title</code>, <code>dossier</code>, <code>currency</code>, <code>note</code>, and <code>cells</code>, one for each of the years with <code>year</code>,
	 * <code>amount</code>, <code>calculated</code>, the part of it that is interest calculated and not stated by the lender yet, and <code>note</code>. An empty amount of a balance with a note is not known.
	 * </p>
	 *
	 * <p>
	 * A payment counts once, in the dossier it is booked in, or else in one it is linked with. <code>below</code> tells whether something below the dossier counts, and not only what is in itself.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier.
	 * @param year
	 *        The only year to be told of, whether something is known of it or not. Without one, all are.
	 * @return Nothing without a dossier.
	 */
	@Label("Evaluation of a dossier by years")
	@SideEffectFree
	public static Map<String, Object> evaluation(@Mandatory TLObject dossier, Integer year, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || Contracts.area(dossier) == null) {
			return null;
		}
		Evaluation evaluation = Evaluations.of(dossier);
		List<Integer> years = year == null ? evaluation.years() : List.of(year);
		LocalDate today = Days.of(new Date());

		List<Map<String, Object>> rows = new ArrayList<>();
		Collection<String> currencies = currencies(evaluation);
		for (String currency : currencies) {
			addTotals(rows, evaluation, currency, years);
		}
		for (Balance balance : evaluation.balances()) {
			addBalance(rows, evaluation, balance, years, today);
		}

		List<Map<String, Object>> columns = new ArrayList<>();
		for (int n = 0; n < years.size(); n++) {
			Map<String, Object> column = new LinkedHashMap<>();
			column.put("year", years.get(n));
			LocalDate until = evaluation.until(years.get(n).intValue(), today);
			column.put("until", Days.stored(until));
			column.put("title", title(years.get(n), until));
			for (String part : List.of(name(Part.EXPENSES), name(Part.INCOME), DIFFERENCE, UNEXPLAINED)) {
				int index = n;
				Object sum = rows.stream().filter(row -> part.equals(row.get("part")) && Boolean.TRUE.equals(row.get("total")))
					.map(row -> ((Map<?, ?>) ((List<?>) row.get("cells")).get(index)).get("amount")).filter(Objects::nonNull).findFirst().orElse(null);
				column.put(part, currencies.size() == 1 ? sum : null);
			}
			columns.add(column);
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dossier", dossier);
		result.put("below", Boolean.valueOf(evaluation.hasRowsBelow()));
		result.put("years", columns);
		result.put("rows", rows);
		return result;
	}

	/** What a line is for. Of a loan, only the interest counts, so the line says that. */
	private static String title(Evaluation evaluation, Part part, String currency, TLObject row) {
		if (row == evaluation.dossier()) {
			return string(I18NConstants.EVALUATION_DIRECTLY__DOSSIER.fill(row));
		}
		if (!Evaluations.hasBalance(row)) {
			return name(row);
		}
		return evaluation.totals().entries(part, currency, row, null).stream().map(entry -> name(entry.dossier())).distinct().sorted().collect(Collectors.joining(", ")) + " (" + name(row) + ")";
	}

	/** The year, with the last day that is known. */
	private static String title(Integer year, LocalDate until) {
		return until == null ? year.toString() : string(I18NConstants.EVALUATION_YEAR__UNTIL.fill(year.toString(), Days.text(until)));
	}

	private static Collection<String> currencies(Evaluation evaluation) {
		return Stream.concat(evaluation.totals().entries().map(Entry::currency), evaluation.gaps().stream().map(Gap::currency)).collect(Collectors.toCollection(TreeSet::new));
	}

	private static void addTotals(List<Map<String, Object>> rows, Evaluation evaluation, String currency, List<Integer> years) {
		DossierYears<TLObject, TLObject, AccountSheet.Line> totals = evaluation.totals();
		List<TLObject> order = new ArrayList<>(List.of(evaluation.dossier()));
		order.addAll(evaluation.below());
		boolean isBoth = true;
		for (Part part : Part.values()) {
			Collection<TLObject> found = totals.rows(part, currency);
			List<TLObject> own = order.stream().filter(found::contains).toList();
			isBoth &= !own.isEmpty();
			for (TLObject row : own) {
				rows.add(total(name(part), false, title(evaluation, part, currency, row), row, currency, years,
					year -> totals.amount(part, currency, row, year.intValue()), year -> totals.calculated(part, currency, row, year.intValue())));
			}
			if (!own.isEmpty()) {
				rows.add(total(name(part), true, string(part == Part.EXPENSES ? I18NConstants.EVALUATION_EXPENSES : I18NConstants.EVALUATION_INCOME), null, currency, years,
					year -> totals.amount(part, currency, null, year.intValue()), year -> totals.calculated(part, currency, null, year.intValue())));
			}
		}
		if (isBoth) {
			rows.add(total(DIFFERENCE, true, string(I18NConstants.EVALUATION_DIFFERENCE), null, currency, years, year -> difference(totals, currency, year.intValue()), year -> 0));
		}
		List<Gap> gaps = evaluation.gaps().stream().filter(gap -> gap.currency().equals(currency)).toList();
		if (!gaps.isEmpty()) {
			Map<String, Object> row = total(UNEXPLAINED, true, string(I18NConstants.EVALUATION_UNEXPLAINED), null, currency, years, year -> {
				List<Gap> some = gaps.stream().filter(gap -> gap.year() == year.intValue()).toList();
				return some.isEmpty() ? null : Long.valueOf(some.stream().mapToLong(Gap::cents).sum());
			}, year -> 0);
			row.put("note", gaps.stream().map(gap -> gap.line().title()).distinct().collect(Collectors.joining(", ")));
			rows.add(row);
		}
	}

	private static Long difference(DossierYears<TLObject, TLObject, AccountSheet.Line> totals, String currency, int year) {
		Long expenses = totals.amount(Part.EXPENSES, currency, null, year);
		Long income = totals.amount(Part.INCOME, currency, null, year);
		return expenses == null && income == null ? null : Long.valueOf((income == null ? 0 : income.longValue()) - (expenses == null ? 0 : expenses.longValue()));
	}

	/** Tells something of a year. */
	private interface OfYear<T> {
		T get(Integer year);
	}

	private interface CentsOfYear {
		long get(Integer year);
	}

	private static Map<String, Object> total(String part, boolean isTotal, String title, TLObject dossier, String currency, List<Integer> years, OfYear<Long> amount, CentsOfYear calculated) {
		List<Map<String, Object>> cells = new ArrayList<>();
		List<String> notes = new ArrayList<>();
		for (Integer year : years) {
			Long cents = amount.get(year);
			long portion = calculated.get(year);
			String note = portion == 0 ? null : portion == cents.longValue() ? string(I18NConstants.EVALUATION_CALCULATED)
				: string(I18NConstants.EVALUATION_CALCULATED__AMOUNT.fill(LoanFunctions.money(portion, currency)));
			cells.add(cell(year, cents, portion, note));
			if (note != null && !isTotal) {
				notes.add(ofYear(year, note));
			}
		}
		return row(part, isTotal, title, dossier, currency, cells, notes);
	}

	private static Map<String, Object> row(String part, boolean isTotal, String title, TLObject dossier, String currency, List<Map<String, Object>> cells, List<String> notes) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("part", part);
		result.put("total", Boolean.valueOf(isTotal));
		result.put("title", title);
		result.put("dossier", dossier);
		result.put("currency", currency);
		result.put("cells", cells);
		result.put("note", notes.isEmpty() ? null : String.join(" · ", notes));
		return result;
	}

	private static Map<String, Object> cell(Integer year, Long cents, long calculated, String note) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("year", year);
		result.put("amount", amount(cents));
		result.put("calculated", calculated == 0 ? null : amount(Long.valueOf(calculated)));
		result.put("note", note);
		return result;
	}

	/** The note of a cell in the one of its row. */
	private static String ofYear(Integer year, String note) {
		return year + " " + note.substring(0, 1).toLowerCase(Resources.getInstance().getLocale()) + note.substring(1);
	}

	private static void addBalance(List<Map<String, Object>> rows, Evaluation evaluation, Balance balance, List<Integer> years, LocalDate today) {
		List<Map<String, Object>> cells = new ArrayList<>();
		List<String> notes = new ArrayList<>();
		List<Integer> unknown = new ArrayList<>();
		List<Problem<TLObject>> problems = new ArrayList<>();
		for (Integer year : years) {
			Stand stand = balance.years().get(year);
			String note = null;
			if (stand != null && stand.cents() == null) {
				List<Problem<TLObject>> some = stand.value() == null ? List.of() : stand.value().problems().stream()
					.filter(problem -> (problem.kind() == Unknown.PRICE || problem.kind() == Unknown.NO_PRICE_YET) && problem.day().equals(LocalDate.of(year.intValue(), 12, 31))).toList();
				problems.addAll(some);
				if (stand.value() == null) {
					unknown.add(year);
				}
				note = some.isEmpty() ? string(I18NConstants.EVALUATION_UNKNOWN__YEARS.fill(year.toString())) : PortfolioFunctions.text(some, balance.isPortfolio());
			} else if (stand != null && stand.until() != null && !stand.until().equals(evaluation.until(year.intValue(), today))) {
				note = string(I18NConstants.GAIN_UNTIL__DAY.fill(Days.text(stand.until())));
				notes.add(ofYear(year, note));
			}
			cells.add(cell(year, stand == null ? null : stand.cents(), 0, note));
		}
		if (!unknown.isEmpty()) {
			notes.add(string(I18NConstants.EVALUATION_UNKNOWN__YEARS.fill(unknown.stream().sorted().map(String::valueOf).collect(Collectors.joining(", ")))));
		}
		problems.stream().collect(Collectors.groupingBy(Problem::kind)).values().forEach(some -> notes.add(PortfolioFunctions.text(some, balance.isPortfolio())));
		if (cells.stream().allMatch(cell -> cell.get("amount") == null && cell.get("note") == null)) {
			return;
		}
		rows.add(row(BALANCE, false, path(balance.dossier(), evaluation.dossier()), balance.dossier(), balance.currency(), cells, notes));
	}

	/** The names from below the evaluated dossier to this one. */
	private static String path(TLObject dossier, TLObject from) {
		String result = name(dossier);
		if (dossier == from) {
			return result;
		}
		for (TLObject above = (TLObject) dossier.tValueByName(Portfolios.PARENT); above != null && above != from; above = (TLObject) above.tValueByName(Portfolios.PARENT)) {
			result = name(above) + " / " + result;
		}
		return result;
	}

	/**
	 * The payments a number of an evaluation (<code>scriniariusEvaluation</code>) consists of, the last one first.
	 *
	 * <p>
	 * Each is a dictionary with <code>payment</code>, <code>date</code>, <code>amount</code>, the part of the payment that counts, <code>whole</code>, its whole amount,
	 * <code>dossier</code>, the one it counts in, <code>accounts</code>, those it is booked on, and <code>open</code>, whether something of it is not assigned. The amounts add up to the number and
	 * have the same sign. An interest that is calculated and a missing statement have no <code>payment</code> but <code>text</code> and <code>computed</code>, as in <code>scriniariusAccountLines</code>.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier that is evaluated.
	 * @param part
	 *        The part of the line: <code>"expenses"</code>, <code>"income"</code>, <code>"difference"</code> or <code>"unexplained"</code>. The payments of a balance are those of its account,
	 *        see <code>scriniariusPaymentLines</code>.
	 * @param row
	 *        The dossier of the line. Without one, the payments of all lines of the part.
	 * @param year
	 *        The year. Without one, all years.
	 * @param currency
	 *        The currency of the line. It is only needed if there are several.
	 */
	@Label("Payments of an evaluation")
	@SideEffectFree
	public static List<Map<String, Object>> evaluationPayments(@Mandatory TLObject dossier, @Mandatory String part, TLObject row, Integer year, String currency, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || Contracts.area(dossier) == null) {
			return List.of();
		}
		Evaluation evaluation = Evaluations.of(dossier);
		String own = currency != null ? currency : currencies(evaluation).stream().findFirst().orElse("");
		List<Map<String, Object>> result = new ArrayList<>();
		if (part.equals(UNEXPLAINED)) {
			evaluation.gaps().stream().filter(gap -> gap.currency().equals(own) && (year == null || gap.year() == year.intValue()))
				.forEach(gap -> result.add(calculated(gap.dossier(), gap.line(), gap.cents())));
		} else {
			Part chosen = Stream.of(Part.values()).filter(some -> name(some).equals(part)).findFirst().orElse(null);
			if (chosen == null && !part.equals(DIFFERENCE)) {
				return List.of();
			}
			// The difference is income minus expenses.
			addPayments(result, evaluation.totals().entries(chosen, own, row, year), chosen == null ? Part.INCOME : chosen);
		}
		result.sort(Comparator.comparing((Map<String, Object> line) -> (Date) line.get("date"), Comparator.reverseOrder())
			.thenComparing(line -> line.get("payment") == null ? null : ((TLObject) line.get("payment")).tIdLocal(), Comparator.nullsLast(Comparator.reverseOrder())));
		return result;
	}

	/** One line for each payment, also if several of its postings count. */
	private static void addPayments(List<Map<String, Object>> result, List<Entry<TLObject, TLObject, AccountSheet.Line>> entries, Part part) {
		Map<TLObject, List<Entry<TLObject, TLObject, AccountSheet.Line>>> byPayment = new LinkedHashMap<>();
		for (Entry<TLObject, TLObject, AccountSheet.Line> entry : entries) {
			if (entry.isCalculated()) {
				result.add(calculated(entry.dossier(), entry.line(), part.shown(entry.cents())));
			} else {
				byPayment.computeIfAbsent(entry.payment(), x -> new ArrayList<>()).add(entry);
			}
		}
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> payments = List.copyOf(byPayment.keySet());
			MetaElementUtil.preloadAttribute(context, payments, Payments.POSTINGS);
			List<TLObject> postings = payments.stream().flatMap(payment -> Payments.postings(payment).stream()).toList();
			for (String attribute : List.of(Payments.ACCOUNT, Payments.ASSIGNED, Payments.AMOUNT)) {
				MetaElementUtil.preloadAttribute(context, postings, attribute);
			}
			byPayment.forEach((payment, own) -> {
				long counted = part.shown(own.stream().mapToLong(Entry::cents).sum());
				Map<String, Object> line = line(own.get(0).dossier(), Days.stored(own.get(0).day()), counted);
				AccountFunctions.describe(line, new AccountSheet.Entry(payment, List.of()), null);
				line.put("amount", amount(Long.valueOf(counted)));
				line.put("whole", amount(Long.valueOf(whole(payment, part, own))));
				result.add(line);
			});
		}
	}

	/** The whole amount, with the sign of what counts: for the account the money came from, that is the opposite one. */
	private static long whole(TLObject payment, Part part, List<Entry<TLObject, TLObject, AccountSheet.Line>> entries) {
		long total = part.shown(Payments.total(payment));
		long counted = part.shown(entries.stream().mapToLong(Entry::cents).sum());
		return counted != 0 && Long.signum(counted) != Long.signum(total) ? -total : total;
	}

	private static Map<String, Object> calculated(TLObject dossier, AccountSheet.Line line, long cents) {
		Map<String, Object> result = line(dossier, line.date(), cents);
		result.put("computed", line.kind().scriptName());
		result.put("from", Days.stored(line.from()));
		result.put("to", Days.stored(line.to()));
		result.put("text", line.text());
		result.put("title", line.title());
		result.put("days", line.days());
		return result;
	}

	/** A line with all that lines of payments have, see {@link AccountFunctions#paymentLines}. */
	private static Map<String, Object> line(TLObject dossier, Date date, long cents) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("payment", null);
		result.put("date", date);
		result.put("amount", amount(Long.valueOf(cents)));
		result.put("whole", amount(Long.valueOf(cents)));
		result.put("dossier", dossier);
		result.put("accounts", List.of());
		result.put("open", Boolean.FALSE);
		for (String empty : List.of("balance", "plan", "computed", "from", "to", "text", "title", "days")) {
			result.put(empty, null);
		}
		return result;
	}

	/**
	 * What the payments in a dossier add up to in each year, the last one first, as the list of its payments (<code>scriniariusPaymentLines</code>) shows them: what came in is negative.
	 *
	 * <p>
	 * Each year is a dictionary with <code>year</code>, <code>until</code>, <code>title</code>, both as text, <code>amount</code> and <code>currency</code>. There are none for an account with a balance, and none
	 * if something below the dossier counts, too: <code>scriniariusEvaluation</code> tells about that.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier.
	 */
	@Label("Sum of the payments of a dossier by years")
	@SideEffectFree
	public static List<Map<String, Object>> paymentYears(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || Contracts.area(dossier) == null || Evaluations.hasBalance(dossier)) {
			return List.of();
		}
		Evaluation evaluation = Evaluations.of(dossier);
		if (evaluation.hasRowsBelow()) {
			return List.of();
		}
		LocalDate today = Days.of(new Date());
		List<Map<String, Object>> result = new ArrayList<>();
		for (Integer year : evaluation.years()) {
			for (String currency : currencies(evaluation)) {
				List<Entry<TLObject, TLObject, AccountSheet.Line>> entries = evaluation.totals().entries(null, currency, null, year);
				if (!entries.isEmpty()) {
					Map<String, Object> row = new LinkedHashMap<>();
					row.put("year", year);
					LocalDate until = evaluation.until(year.intValue(), today);
					row.put("until", Days.stored(until));
					row.put("title", title(year, until));
					row.put("amount", amount(Long.valueOf(entries.stream().mapToLong(Entry::cents).sum())));
					row.put("currency", currency);
					result.add(row);
				}
			}
		}
		return result;
	}

	/**
	 * Whether a dossier has payments to show: an account, securities, or payments that belong to it without an amount, themselves or by their invoice.
	 *
	 * @param dossier
	 *        The dossier.
	 */
	@Label("Whether a dossier has payments")
	@SideEffectFree
	public static boolean hasPayments(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		return !BankFunctions.isHidden(dossier, usesSecurity)
			&& (Payments.accountOf(dossier) != null || Portfolios.portfolio(dossier) != null || !Evaluations.linked(List.of(dossier)).isEmpty());
	}

	/**
	 * A number for a table in which a click on it opens something.
	 *
	 * @param amount
	 *        The number. Nothing for none.
	 * @param tooltip
	 *        What is to be said about it.
	 * @param opens
	 *        What a click writes into the channel of the display <code>NumberButton</code>.
	 */
	@Label("Number that opens something")
	@SideEffectFree
	public static Object openingNumber(@Mandatory Double amount, String tooltip, Object opens) {
		return amount == null ? null : new OpeningNumber(amount.doubleValue(), tooltip, opens);
	}

	private static String name(TLObject dossier) {
		return Objects.toString(dossier.tValueByName(Portfolios.NAME), "");
	}

	private static Double amount(Long cents) {
		return cents == null ? null : Double.valueOf(Cents.toAmount(cents.longValue()));
	}

	private static String string(ResKey text) {
		return Resources.getInstance().getString(text);
	}

}
