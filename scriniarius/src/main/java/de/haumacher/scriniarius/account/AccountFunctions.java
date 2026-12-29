/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.model.export.PreloadContext;

/**
 * Functions for TL-Script that read accounts and payments.
 *
 * <p>
 * Those that change them are scripts, see <code>scriniarius.accounts.config.xml</code>.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class AccountFunctions extends TLScriptFunctions {

	/** The balances asked for since the last commit, in cents. */
	private static volatile Balances _balances;

	/** The order of the days, within a day that of entering. */
	private static final Comparator<TLObject> BY_DAY =
		Comparator.comparing((TLObject payment) -> (Date) payment.tValueByName(Payments.DATE), Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(TLObject::tIdLocal);

	private record Balances(KnowledgeBase kb, long revision, Map<TLObject, Long> cents) {
		// Pure value.
	}

	/**
	 * The lines of an account in the order of their days, each with the balance after it.
	 *
	 * <p>
	 * Each line is a dictionary with <code>posting</code>, <code>payment</code>, <code>date</code>,
	 * <code>amount</code> and <code>balance</code>. Within a day, the lines are in the order of the document that states
	 * them, and then in that of entering.
	 * </p>
	 *
	 * <p>
	 * A line may be calculated from the balances the statements of the bank give. It has no <code>posting</code> and no
	 * <code>payment</code>, <code>text</code> says what it is (its two parts are <code>title</code> and
	 * <code>days</code>), and <code>computed</code> is <code>"opening"</code> for the
	 * opening balance, <code>"missing"</code> where statements are missing, from the day <code>from</code> to the day
	 * <code>to</code>, or <code>"differs"</code> where the bookings do not lead to the balance of the statement. All other
	 * lines have no <code>computed</code>.
	 * </p>
	 *
	 * <p>
	 * On the account of a loan, <code>"debt"</code> is the remaining debt that is entered. What was paid until that day comes
	 * before it and has no <code>balance</code>. There and on the account of its interest, <code>"interest"</code> is the interest
	 * of the days <code>from</code> to <code>to</code> as it is calculated until the lender states it, and
	 * <code>"correction"</code> is what the debt a statement states differs by.
	 * </p>
	 *
	 * @param account
	 *        The account. Without one, there are no lines.
	 */
	@Label("Lines of an account")
	@SideEffectFree
	public static List<Map<String, Object>> accountLines(@Mandatory TLObject account, @UsesSecurity boolean usesSecurity) {
		if (isHidden(account, usesSecurity)) {
			return List.of();
		}
		List<Map<String, Object>> result = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			for (AccountSheet.Line line : lines(context, account)) {
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("posting", line.entry() == null ? null : line.entry().postings().get(0));
				row.put("payment", line.entry() == null ? null : line.entry().payment());
				addTo(row, line);
				result.add(row);
			}
		}
		return result;
	}

	/** The lines of the account, one for each posting. */
	static List<AccountSheet.Line> lines(PreloadContext context, TLObject account) {
		List<TLObject> postings = Payments.ofAccount(account);
		MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
		return AccountSheet.lines(context, account, postings.stream().filter(posting -> posting.tContainer() != null)
			.map(posting -> new AccountSheet.Entry(posting.tContainer(), List.of(posting))).toList());
	}

	private static void addTo(Map<String, Object> row, AccountSheet.Line line) {
		row.put("date", line.date());
		row.put("amount", Double.valueOf(Cents.toAmount(line.amount())));
		row.put("balance", line.isCounted() ? Double.valueOf(Cents.toAmount(line.balance())) : null);
		row.put("computed", line.kind() == null ? null : line.kind().scriptName());
		row.put("from", Days.stored(line.from()));
		row.put("to", Days.stored(line.to()));
		row.put("text", line.text());
		row.put("title", line.title());
		row.put("days", line.days());
	}

	/**
	 * The payments the page of a dossier lists: those booked on its account and those that belong to it without an amount, themselves
	 * or by their invoice, the last one first.
	 *
	 * <p>
	 * Each line is a dictionary with <code>payment</code>, <code>date</code>, <code>amount</code>, <code>whole</code>,
	 * <code>balance</code>, <code>accounts</code>, <code>open</code> and <code>booked</code>. A payment has one line.
	 * <code>amount</code> is what it changes on this account, <code>whole</code> the amount of the payment with the same
	 * sign: they differ if it is split. <code>balance</code> is that of the account after the payment.
	 * <code>accounts</code> are the other accounts of the payment. A payment that is only in the dossier is not
	 * <code>booked</code>: its amount is the whole one, and it has no balance.
	 * </p>
	 *
	 * <p>
	 * The calculated lines of <code>scriniariusAccountLines</code> are among them, with <code>computed</code>,
	 * <code>text</code>, <code>from</code> and <code>to</code> and without a <code>payment</code>.
	 * </p>
	 *
	 * <p>
	 * If the dossier is a contract, there are also lines for the payments that are to come or did not come. They have no
	 * <code>payment</code> and no <code>balance</code>, and <code>computed</code> is <code>"expected"</code>, or
	 * <code>"unclear"</code> if an open payment may be it, or <code>"failed"</code> if statements show that it did not come. Several past ones in a row that no
	 * statement covers yet are one line, from the day in <code>from</code> to that in <code>to</code>. In
	 * each line of a contract, <code>plan</code> says which day of the plan the payment is for.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier. Without one, there are no lines.
	 * @param today
	 *        The day up to which payments of a contract may have come. Without one, the current day.
	 */
	@Label("Payments of a dossier")
	@SideEffectFree
	public static List<Map<String, Object>> paymentLines(@Mandatory TLObject dossier, Date today, @UsesSecurity boolean usesSecurity) {
		if (isHidden(dossier, usesSecurity)) {
			return List.of();
		}
		TLObject account = Payments.accountOf(dossier);
		List<TLObject> postings = account == null ? List.of() : Payments.ofAccount(account);
		List<Map<String, Object>> result = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
			Set<TLObject> payments = new LinkedHashSet<>();
			for (TLObject posting : postings) {
				if (posting.tContainer() != null) {
					payments.add(posting.tContainer());
				}
			}
			payments.addAll(Evaluations.linked(List.of(dossier)));
			List<TLObject> all = new ArrayList<>(payments);
			MetaElementUtil.preloadAttribute(context, all, Payments.POSTINGS);
			List<AccountSheet.Entry> entries = all.stream().map(payment -> new AccountSheet.Entry(payment, account == null ? List.of()
				: Payments.postings(payment).stream().filter(posting -> Payments.account(posting) == account).toList())).toList();
			for (AccountSheet.Line line : AccountSheet.lines(context, account, entries)) {
				Map<String, Object> row = new LinkedHashMap<>();
				addTo(row, line);
				row.put("payment", null);
				row.put("whole", row.get("amount"));
				row.put("accounts", List.of());
				row.put("open", Boolean.FALSE);
				row.put("booked", Boolean.TRUE);
				row.put("plan", null);
				if (line.entry() != null) {
					describe(row, line.entry(), account);
				}
				result.add(row);
			}
		}
		Collections.reverse(result);
		if (Contracts.contract(dossier) != null) {
			ContractFunctions.addPlan(result, dossier, today);
		}
		return result;
	}

	/** Tells about the payment of an entry in a line of the account, or without one, of what is not booked. */
	static void describe(Map<String, Object> row, AccountSheet.Entry entry, TLObject account) {
		TLObject payment = entry.payment();
		Set<TLObject> others = new LinkedHashSet<>();
		for (TLObject posting : Payments.postings(payment)) {
			if (Payments.account(posting) != null && Payments.account(posting) != account) {
				others.add(Payments.account(posting));
			}
		}
		boolean booked = !entry.postings().isEmpty();
		boolean isSource = booked && entry.postings().stream().noneMatch(Payments::isAssigned);
		long total = Payments.total(payment);
		Double whole = Double.valueOf(Cents.toAmount(isSource ? -total : total));
		row.put("payment", payment);
		row.put("whole", whole);
		if (!booked) {
			row.put("amount", whole);
			row.put("balance", null);
		}
		row.put("accounts", new ArrayList<>(others));
		// A settlement that waits for its money is not open: there is nothing to be assigned.
		row.put("open", Boolean.valueOf(Payments.open(payment) != 0 && payment.tValueByName(Payments.STATE) != TLModelUtil.resolveQualifiedName(Settlements.WAITING)));
		row.put("booked", Boolean.valueOf(booked));
	}

	/**
	 * The amount of a payment: what is to be assigned to the accounts that say what it is for.
	 *
	 * <p>
	 * It is negative if the money came in.
	 * </p>
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Amount of a payment")
	@SideEffectFree
	public static double paymentTotal(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		return isHidden(payment, usesSecurity) ? 0 : Cents.toAmount(Payments.total(payment));
	}

	/**
	 * Whether a number is an amount of money, i.e. has at most two decimals.
	 *
	 * @param amount
	 *        The number. No number is no amount.
	 */
	@Label("Whether a number is an amount of money")
	@SideEffectFree
	public static boolean isAmount(@Mandatory Double amount) {
		return amount != null && Cents.isExact(amount.doubleValue());
	}

	/**
	 * The balance of an account: the sum of the amounts booked on it. If statements of the bank are booked, it is the last
	 * balance they state and what was booked since. That of a loan is what is still owed, as a negative number. The interest of
	 * a loan that is calculated and not booked yet counts.
	 *
	 * @param account
	 *        The account. Without one, there is no balance.
	 */
	@Label("Balance of an account")
	@SideEffectFree
	public static Double accountBalance(@Mandatory TLObject account, @UsesSecurity boolean usesSecurity) {
		if (isHidden(account, usesSecurity)) {
			return null;
		}
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return Double.valueOf(Cents.toAmount(balance(account)));
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Balances balances = _balances;
		if (balances == null || balances.kb() != kb || balances.revision() != revision) {
			balances = new Balances(kb, revision, new ConcurrentHashMap<>());
			_balances = balances;
		}
		Long cents = balances.cents().get(account);
		if (cents == null) {
			cents = Long.valueOf(balance(account));
			balances.cents().put(account, cents);
		}
		return Double.valueOf(Cents.toAmount(cents.longValue()));
	}

	private static long balance(TLObject account) {
		if (BankRecords.bookedOn(account).isEmpty() && !Loans.isTouched(account)) {
			return Cents.sum(Payments.ofAccount(account));
		}
		try (PreloadContext context = new PreloadContext()) {
			List<AccountSheet.Line> lines = lines(context, account);
			return lines.isEmpty() ? 0 : lines.get(lines.size() - 1).balance();
		}
	}

	/**
	 * The payments of an area of which a part is not assigned to an account, in the order of their days.
	 *
	 * @param area
	 *        The area to look in. Without one, there are no payments.
	 */
	@Label("Open payments of an area")
	@SideEffectFree
	@SuppressWarnings("unchecked")
	public static List<TLObject> openPayments(@Mandatory TLObject area, @UsesSecurity boolean usesSecurity) {
		if (area == null) {
			return List.of();
		}
		List<TLObject> found = Payments.allOpen();
		List<TLObject> result;
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, found, Payments.AREA);
			result = found.stream().filter(payment -> payment.tValueByName(Payments.AREA) == area)
				.sorted(BY_DAY)
				.toList();
		}
		return usesSecurity ? (List<TLObject>) SearchExpression.filterSecurity(result) : result;
	}

	/**
	 * The part of a payment that is not assigned to an account, zero if all of it is.
	 *
	 * <p>
	 * It is the amount another posting must have for the payment to add up.
	 * </p>
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Open amount of a payment")
	@SideEffectFree
	public static double openAmount(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		return isHidden(payment, usesSecurity) ? 0 : Cents.toAmount(Payments.open(payment));
	}

	/**
	 * The sum of amounts of money, calculated in cents.
	 *
	 * <p>
	 * An amount with more than two decimals is refused. The difference of two amounts is the sum of the one and the
	 * negated other.
	 * </p>
	 *
	 * @param amounts
	 *        The amounts.
	 */
	@Label("Sum of amounts of money")
	@SideEffectFree
	public static double sumOfAmounts(@Mandatory List<Double> amounts) {
		long cents = 0;
		for (Number amount : amounts) {
			if (amount != null) {
				cents += Cents.of(amount.doubleValue());
			}
		}
		return Cents.toAmount(cents);
	}

	private static boolean isHidden(TLObject object, boolean usesSecurity) {
		return object == null || (usesSecurity && SearchExpression.filterSecurity(object) == null);
	}

}
