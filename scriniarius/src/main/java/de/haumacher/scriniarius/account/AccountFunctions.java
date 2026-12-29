/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLObject;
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

	private record Balances(KnowledgeBase kb, long revision, Map<TLObject, Long> cents) {
		// Pure value.
	}

	/**
	 * The lines of an account in the order of their days, each with the balance after it.
	 *
	 * <p>
	 * Each line is a dictionary with <code>posting</code>, <code>payment</code>, <code>date</code>,
	 * <code>amount</code> and <code>balance</code>. Within a day, the payment entered first comes first.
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
		record Line(TLObject posting, TLObject payment, Date date) {
			// Pure value.
		}
		List<TLObject> postings = Payments.ofAccount(account);
		List<Line> lines = new ArrayList<>(postings.size());
		List<Map<String, Object>> result = new ArrayList<>(postings.size());
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
			for (TLObject posting : postings) {
				TLObject payment = posting.tContainer();
				if (payment != null) {
					lines.add(new Line(posting, payment, (Date) payment.tValueByName(Payments.DATE)));
				}
			}
			// The order of creation is that of the identifiers. A revision does not tell it: the history may be discarded.
			lines.sort(Comparator.comparing(Line::date, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(line -> line.payment().tIdLocal()).thenComparing(line -> line.posting().tIdLocal()));
			long balance = 0;
			for (Line line : lines) {
				long amount = Cents.ofPosting(line.posting());
				balance += amount;
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("posting", line.posting());
				row.put("payment", line.payment());
				row.put("date", line.date());
				row.put("amount", Double.valueOf(Cents.toAmount(amount)));
				row.put("balance", Double.valueOf(Cents.toAmount(balance)));
				result.add(row);
			}
		}
		return result;
	}

	/**
	 * The balance of an account: the sum of the amounts booked on it.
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
			return Double.valueOf(Cents.toAmount(Cents.sum(Payments.ofAccount(account))));
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Balances balances = _balances;
		if (balances == null || balances.kb() != kb || balances.revision() != revision) {
			balances = new Balances(kb, revision, new ConcurrentHashMap<>());
			_balances = balances;
		}
		Long cents = balances.cents().get(account);
		if (cents == null) {
			cents = Long.valueOf(Cents.sum(Payments.ofAccount(account)));
			balances.cents().put(account, cents);
		}
		return Double.valueOf(Cents.toAmount(cents.longValue()));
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
				.sorted(Comparator.comparing((TLObject payment) -> (Date) payment.tValueByName(Payments.DATE),
					Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(TLObject::tIdLocal))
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
