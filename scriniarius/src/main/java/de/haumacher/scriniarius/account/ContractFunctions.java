/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.ExpectedPayments.Day;
import de.haumacher.scriniarius.account.ExpectedPayments.Result;
import de.haumacher.scriniarius.account.ExpectedPayments.State;
import de.haumacher.scriniarius.account.PaymentPlan.Step;
import de.haumacher.scriniarius.filing.MarkFunctions;

/**
 * Functions for TL-Script that read contracts: what is expected to be paid, and what did not come ({@link ContractPayments}).
 *
 * <p>
 * Those that change them are scripts, see <code>scriniarius.contracts.config.xml</code>.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class ContractFunctions extends TLScriptFunctions {

	/**
	 * What the contracts of an area expect: one entry for each that expects a payment or that lacks one, those that lack one
	 * first, and then by the day.
	 *
	 * <p>
	 * Each entry is a dictionary. <code>dossier</code> is that of the contract, <code>partner</code> its partner,
	 * <code>number</code> its number, <code>date</code> the day and <code>amount</code> the amount in <code>currency</code>.
	 * <code>state</code> is <code>"expected"</code>, <code>"unclear"</code> if an open payment may be it, or <code>"failed"</code>
	 * if statements of the bank show that it did not come; <code>text</code> says it in the language of the user. Of several
	 * payments that did not come, the entry is about the first one, and <code>failed</code> has the days of all.
	 * <code>next</code> is the day of the payment that is to come next. Nothing of this is stored.
	 * </p>
	 *
	 * <p>
	 * What did not come is left out as soon as no later payment could be for it any more: three months later, or as long as the
	 * interval is. The page of the contract still shows it (<code>scriniariusPaymentLines</code>).
	 * </p>
	 *
	 * @param area
	 *        The area to look in. Without one, there are no contracts.
	 * @param today
	 *        The day up to which payments may have come. Without one, the current day.
	 */
	@Label("Expected payments of an area")
	@SideEffectFree
	public static List<Map<String, Object>> expectedPayments(@Mandatory TLObject area, Date today, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(area, usesSecurity)) {
			return List.of();
		}
		List<Map<String, Object>> result = new ArrayList<>();
		for (ContractPayments.Ahead ahead : ContractPayments.ofArea(area, day(today))) {
			if (BankFunctions.isHidden(ahead.dossier(), usesSecurity)) {
				continue;
			}
			Map<String, Object> entry = describe(ahead.dossier());
			Day<TLObject> shown = ahead.failed().isEmpty() ? ahead.next() : ahead.failed().get(0);
			entry.put("date", Days.stored(shown.due().day()));
			entry.put("amount", amount(shown.due().cents()));
			entry.put("state", shown.state().scriptName());
			entry.put("text", ahead.failed().size() > 1 ? string(I18NConstants.CONTRACT_FAILED__NUMBER.fill(Integer.valueOf(ahead.failed().size())))
				: string(title(shown.state())));
			entry.put("failed", ahead.failed().stream().map(day -> Days.stored(day.due().day())).toList());
			entry.put("next", ahead.next() == null ? null : Days.stored(ahead.next().due().day()));
			result.add(entry);
		}
		return result;
	}

	/**
	 * What a contract is about, and what is expected of it.
	 *
	 * <p>
	 * A dictionary with <code>partner</code>, <code>number</code>, <code>start</code>, <code>end</code> and
	 * <code>currency</code>, with the <code>amount</code> and the <code>interval</code> that are valid, with the day of the next
	 * payment as <code>next</code> and its amount as <code>nextAmount</code>, and with the days in <code>failed</code> on which
	 * a payment did not come. <code>text</code> says it in the language of the user, and <code>failedText</code> what did not
	 * come. There is no answer for a dossier that is no
	 * contract.
	 * </p>
	 *
	 * <p>
	 * Of a loan, <code>debt</code> is what is owed with the interest until the day <code>debtDay</code>, <code>interestRate</code>
	 * the percentage per year, and <code>interest</code> the dossier the interest is an expense of. If there is none,
	 * <code>loanHint</code> says what that means.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier.
	 * @param today
	 *        The day up to which payments may have come. Without one, the current day.
	 */
	@Label("State of a contract")
	@SideEffectFree
	public static Map<String, Object> contractState(@Mandatory TLObject dossier, Date today, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || Contracts.contract(dossier) == null) {
			return null;
		}
		TLObject contract = Contracts.contract(dossier);
		LocalDate day = day(today);
		PaymentPlan plan = Loans.plan(dossier);
		Result<TLObject> compared = ContractPayments.of(dossier, day);
		Day<TLObject> next = compared.next();
		Step step = plan.stepOn(plan.end() != null && plan.end().isBefore(day) ? plan.end() : day);

		Map<String, Object> result = describe(dossier);
		result.put("start", contract.tValueByName(Contracts.START));
		result.put("end", contract.tValueByName(Contracts.END));
		result.put("amount", step == null ? null : amount(step.cents()));
		result.put("interval", step == null ? null : TLModelUtil.resolveQualifiedName("scriniarius:PaymentInterval#" + step.interval().modelName()));
		result.put("next", next == null ? null : Days.stored(next.due().day()));
		result.put("nextAmount", next == null ? null : amount(next.due().cents()));
		result.put("failed", compared.failed().stream().map(failed -> Days.stored(failed.due().day())).toList());

		List<ResKey> parts = new ArrayList<>();
		if (Contracts.partner(contract) != null) {
			parts.add(ResKey.text((String) Contracts.partner(contract).tValueByName("name")));
		}
		if (result.get("number") != null) {
			parts.add(ResKey.text((String) result.get("number")));
		}
		if (step != null) {
			parts.add(interval(step.interval()).fill(money(step.cents(), result.get("currency"))));
		}
		if (Loans.isLoan(dossier)) {
			parts.addAll(describeLoan(result, dossier, day));
		}
		if (next != null && next.due().day().isBefore(day)) {
			parts.add(I18NConstants.CONTRACT_WAITING__DAY.fill(Days.text(next.due().day())));
		} else if (next != null) {
			boolean changed = step != null && next.due().cents() != step.cents();
			parts.add(changed ? I18NConstants.CONTRACT_NEXT__DAY_AMOUNT.fill(Days.text(next.due().day()), money(next.due().cents(), result.get("currency")))
				: I18NConstants.CONTRACT_NEXT__DAY.fill(Days.text(next.due().day())));
		}
		if (plan.end() != null) {
			parts.add((plan.end().isBefore(day) ? I18NConstants.CONTRACT_ENDED__DAY : I18NConstants.CONTRACT_ENDS__DAY).fill(Days.text(plan.end())));
		}
		String missing = compared.failed().stream().map(failed -> Days.text(failed.due().day())).collect(Collectors.joining(", "));
		result.put("failedText", missing.isEmpty() ? null : string(I18NConstants.CONTRACT_FAILED__DAYS.fill(missing)));
		result.put("loanHint", Loans.isLoan(dossier) && Loans.interestDossier(dossier) == null ? string(I18NConstants.LOAN_WITHOUT_INTEREST) : null);
		result.put("text", parts.stream().map(ContractFunctions::string).collect(Collectors.joining(" · ")));
		return result;
	}

	/** What a loan is about: the rate and what is owed. */
	private static List<ResKey> describeLoan(Map<String, Object> result, TLObject dossier, LocalDate today) {
		LoanSheet<TLObject> sheet = Loans.sheet(dossier);
		BigDecimal rate = sheet.percentOn(today);
		long debt = sheet.debt();
		result.put("debt", amount(debt));
		result.put("debtDay", Days.stored(sheet.until()));
		result.put("interestRate", Double.valueOf(rate.doubleValue()));
		result.put("interest", Loans.interestDossier(dossier));
		if (debt < 0) {
			return List.of(I18NConstants.LOAN_OVERPAID__AMOUNT.fill(money(-debt, result.get("currency"))));
		}
		return debt == 0 ? List.of(I18NConstants.LOAN_PAID) : List.of(I18NConstants.LOAN_RATE__PERCENT.fill(percent(rate)),
			I18NConstants.LOAN_DEBT__AMOUNT_DAY.fill(money(debt, result.get("currency")), Days.text(sheet.until())));
	}

	/** A rate as the user reads it, with two decimals or as many as it has. */
	static String percent(BigDecimal rate) {
		NumberFormat format = NumberFormat.getNumberInstance(Resources.getInstance().getLocale());
		format.setMinimumFractionDigits(2);
		format.setMaximumFractionDigits(4);
		return format.format(rate);
	}

	/** What the amount of a contract is called that is paid that often. */
	static ResKey1 interval(PaymentPlan.Interval interval) {
		return switch (interval) {
			case MONTHLY -> I18NConstants.CONTRACT_MONTHLY__AMOUNT;
			case QUARTERLY -> I18NConstants.CONTRACT_QUARTERLY__AMOUNT;
			case HALF_YEARLY -> I18NConstants.CONTRACT_HALF_YEARLY__AMOUNT;
			case YEARLY -> I18NConstants.CONTRACT_YEARLY__AMOUNT;
		};
	}

	/**
	 * What a contract created from an open payment would be about.
	 *
	 * <p>
	 * A dictionary with the name of the <code>partner</code>, the <code>number</code> if a word of the purpose looks like one,
	 * the <code>amount</code>, the <code>currency</code>, the <code>date</code> of the first payment, and the <code>name</code> of
	 * the dossier. The first payment is the earliest open one to this payee with the same amount, which has the number, too. There
	 * is no answer for money that came in, and for a payment that is not open as a whole.
	 * </p>
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Contract proposed for a payment")
	@SideEffectFree
	public static Map<String, Object> contractProposal(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(payment, usesSecurity) || !Payments.assigned(payment).isEmpty() || Payments.open(payment) <= 0) {
			return null;
		}
		TLObject area = (TLObject) payment.tValueByName(Payments.AREA);
		String payee = (String) payment.tValueByName(BankRecords.PAYEE);
		String partner = payee == null ? null : PayeeNames.propose(payee, PaymentMarkFunctions.correspondents(area).values());
		String number = ContractNumbers.propose((String) payment.tValueByName(BankRecords.PURPOSE));

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("partner", partner);
		result.put("number", number);
		result.put("amount", amount(Payments.open(payment)));
		result.put("currency", Payments.account(Payments.postings(payment).get(0)).tValueByName(Payments.CURRENCY));
		result.put("date", first(area, Payments.open(payment), partner, number).orElse(payment).tValueByName(Payments.DATE));
		result.put("name", contractName(partner, number));
		return result;
	}

	/** The first open payment of this amount to the partner that names the number, if there is one. */
	static Optional<TLObject> first(TLObject area, long cents, String partner, String number) {
		if (partner == null) {
			return Optional.empty();
		}
		List<TLObject> open = AccountFunctions.openPayments(area, false);
		try (PreloadContext context = new PreloadContext()) {
			PaymentMarks.preload(context, open);
			return open.stream().filter(other -> Payments.assigned(other).isEmpty() && Payments.open(other) == cents)
				.filter(other -> PayeeNames.occurs(partner, (String) other.tValueByName(BankRecords.PAYEE)))
				.filter(other -> number == null || MarkFunctions.hasNumber(PaymentMarks.text(other), number))
				.min(Comparator.comparing(other -> (Date) other.tValueByName(Payments.DATE)));
		}
	}

	/**
	 * The name proposed for the dossier of a contract: that of the partner without what says only what sort of company it is, and
	 * the number.
	 *
	 * @param partner
	 *        The name of the partner.
	 * @param number
	 *        The number of the contract.
	 */
	@Label("Name of a contract")
	@SideEffectFree
	public static String contractName(String partner, String number) {
		String name = partner == null ? "" : PayeeNames.shortName(partner);
		return (name + " " + (number == null ? "" : number.strip())).strip();
	}

	/**
	 * Adds the days of the plan to the lines of a contract, which are in the order of their days, the last one first.
	 *
	 * <p>
	 * Past days in a row that no statement covers become one line: with statements missing for a long time, they would hide the
	 * payments.
	 * </p>
	 */
	static void addPlan(List<Map<String, Object>> lines, TLObject dossier, Date today) {
		Result<TLObject> compared = ContractPayments.of(dossier, day(today));
		Map<TLObject, List<Day<TLObject>>> paid = new HashMap<>();
		for (Day<TLObject> day : compared.days()) {
			day.payments().forEach(payment -> paid.computeIfAbsent(payment, x -> new ArrayList<>()).add(day));
		}
		for (Map<String, Object> line : lines) {
			TLObject payment = (TLObject) line.get("payment");
			if (payment != null && Boolean.TRUE.equals(line.get("booked")) && !Loans.isInterest(payment)) {
				line.put("plan", string(line.get("balance") == null ? I18NConstants.PLAN_BEFORE_DEBT__DAY.fill(Days.text(Loans.debtDay(dossier))) : plan(line, paid.get(payment))));
			}
		}
		List<List<Day<TLObject>>> groups = new ArrayList<>();
		for (Day<TLObject> day : compared.days()) {
			List<Day<TLObject>> last = groups.isEmpty() ? null : groups.get(groups.size() - 1);
			if (last != null && isWaiting(day, day(today)) && isWaiting(last.get(0), day(today))) {
				last.add(day);
			} else {
				groups.add(new ArrayList<>(List.of(day)));
			}
		}
		for (List<Day<TLObject>> group : groups) {
			if (group.get(0).state() != State.PAID) {
				Map<String, Object> line = computed(group, day(today));
				Date date = (Date) line.get("date");
				int place = 0;
				while (place < lines.size() && lines.get(place).get("date") instanceof Date other && other.after(date)) {
					place++;
				}
				lines.add(place, line);
			}
		}
	}

	private static ResKey plan(Map<String, Object> line, List<Day<TLObject>> days) {
		if (days == null) {
			return I18NConstants.PLAN_NONE;
		}
		String first = Days.text(days.get(0).due().day());
		if (days.size() > 1) {
			return I18NConstants.PLAN_DUE_UNTIL__FROM_TO.fill(first, Days.text(days.get(days.size() - 1).due().day()));
		}
		long planned = days.get(0).due().cents();
		boolean differs = days.get(0).payments().size() == 1 && planned != Cents.round(((Number) line.get("amount")).doubleValue());
		return differs ? I18NConstants.PLAN_DUE_AMOUNT__DAY_AMOUNT.fill(first, string(BankProblems.money(planned))) : I18NConstants.PLAN_DUE__DAY.fill(first);
	}

	/** Whether the day is over, and no statement tells yet whether the payment came. */
	private static boolean isWaiting(Day<TLObject> day, LocalDate today) {
		return day.state() == State.EXPECTED && day.due().day().isBefore(today);
	}

	private static Map<String, Object> computed(List<Day<TLObject>> group, LocalDate today) {
		Map<String, Object> line = new LinkedHashMap<>();
		Day<TLObject> first = group.get(0);
		Day<TLObject> day = group.get(group.size() - 1);
		Double amount = amount(group.stream().mapToLong(each -> each.due().cents()).sum());
		String title = string(group.size() > 1 ? I18NConstants.LINES_EXPECTED__NUMBER.fill(Integer.valueOf(group.size())) : title(day.state()));
		ResKey plan = day.state() == State.UNCLEAR ? I18NConstants.LINE_UNCLEAR_HINT : !isWaiting(day, today) ? null
			: group.size() > 1 ? I18NConstants.LINES_WAITING__FROM_TO.fill(Days.text(first.due().day()), Days.text(day.due().day())) : I18NConstants.LINE_WAITING;
		line.put("date", Days.stored(day.due().day()));
		line.put("amount", amount);
		line.put("balance", null);
		line.put("computed", day.state().scriptName());
		line.put("from", Days.stored(first.due().day()));
		line.put("to", Days.stored(day.due().day()));
		line.put("text", title);
		line.put("title", title);
		line.put("days", null);
		line.put("payment", null);
		line.put("whole", amount);
		line.put("accounts", List.of());
		line.put("open", Boolean.FALSE);
		line.put("booked", Boolean.FALSE);
		line.put("plan", plan == null ? null : string(plan));
		return line;
	}

	private static ResKey title(State state) {
		return state == State.FAILED ? I18NConstants.LINE_FAILED : I18NConstants.LINE_EXPECTED;
	}

	private static Map<String, Object> describe(TLObject dossier) {
		TLObject contract = Contracts.contract(dossier);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dossier", dossier);
		result.put("partner", Contracts.partner(contract));
		result.put("number", contract.tValueByName(Contracts.NUMBER));
		result.put("currency", Payments.accountOf(dossier).tValueByName(Payments.CURRENCY));
		return result;
	}

	private static LocalDate day(Date today) {
		return Days.of(today == null ? new Date() : today);
	}

	private static Double amount(long cents) {
		return Double.valueOf(Cents.toAmount(cents));
	}

	private static String money(long cents, Object currency) {
		return string(BankProblems.money(cents)) + " " + currency;
	}

	private static String string(ResKey text) {
		return Resources.getInstance().getString(text);
	}

}
