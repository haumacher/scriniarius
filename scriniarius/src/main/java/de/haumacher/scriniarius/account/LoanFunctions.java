/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey3;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.LoanSheet.Answer;
import de.haumacher.scriniarius.account.LoanSheet.Compared;
import de.haumacher.scriniarius.account.LoanSheet.Kind;
import de.haumacher.scriniarius.account.LoanSheet.Outcome;

/**
 * Functions for TL-Script about loans ({@link Loans}): the interest of each year, and what the statement of a lender says.
 *
 * <p>
 * The answers are scripts, see <code>scriniarius.contracts.config.xml</code>.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class LoanFunctions extends TLScriptFunctions {

	/**
	 * The interest of a loan in each calendar year, and what is owed at its end.
	 *
	 * <p>
	 * Each entry is a dictionary. <code>year</code> is the year, <code>interest</code> its interest, and <code>computed</code> the
	 * part of it that is calculated and not stated by the lender yet. <code>debt</code> is what is owed at the end of the year, or
	 * at the day <code>until</code> if the interest is not known any further. An interest counts for the year of its last day. There
	 * is no entry for a contract that is no loan.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier of the loan.
	 */
	@Label("Interest of a loan in each year")
	@SideEffectFree
	public static List<Map<String, Object>> loanYears(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || !Loans.isLoan(dossier)) {
			return List.of();
		}
		LoanSheet<TLObject> sheet = Loans.sheet(dossier);
		List<Map<String, Object>> result = new ArrayList<>();
		for (int year = Loans.debtDay(dossier).plusDays(1).getYear(); year <= sheet.until().getYear(); year++) {
			int shown = year;
			long computed = sheet.changes().stream().filter(change -> change.kind() == Kind.INTEREST && change.day().getYear() == shown).mapToLong(LoanSheet.Change::cents).sum();
			long stated = sheet.compared().stream().filter(compared -> compared.outcome() == Outcome.BOOKED && compared.statement().to().getYear() == shown)
				.mapToLong(Compared::booked).sum();
			LocalDate last = LocalDate.of(year, 12, 31);
			LocalDate until = last.isAfter(sheet.until()) ? sheet.until() : last;
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("year", Integer.valueOf(year));
			entry.put("interest", amount(computed + stated));
			entry.put("computed", amount(computed));
			entry.put("debt", amount(sheet.debt(until)));
			entry.put("until", Days.stored(until));
			result.add(entry);
		}
		return result;
	}

	/**
	 * The dossiers on whose account the interest of a loan can be an expense, in the order of their paths.
	 *
	 * @param dossier
	 *        The dossier of the loan.
	 */
	@Label("Dossiers for the interest of a loan")
	@SideEffectFree
	public static List<TLObject> interestDossiers(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		TLObject area = dossier == null ? null : Contracts.area(dossier);
		if (area == null) {
			return List.of();
		}
		TLObject own = Payments.accountOf(dossier);
		Object currency = own == null ? null : own.tValueByName(Payments.CURRENCY);
		return PaymentMarkFunctions.byPath(area.tReferers(Payments.part("scriniarius:Dossier", Payments.AREA)).stream().map(TLObject.class::cast)
			.filter(other -> other != dossier && Contracts.contract(other) == null && !BankFunctions.isHidden(other, usesSecurity)).filter(other -> {
				TLObject account = Payments.accountOf(other);
				return account == null || account.tValueByName(BankRecords.IBAN) == null && (currency == null || currency.equals(account.tValueByName(Payments.CURRENCY)));
			}).toList());
	}

	/**
	 * What the statement of a lender says about a loan, compared with what is calculated.
	 *
	 * <p>
	 * A dictionary. <code>dossier</code> is that of the loan, <code>from</code> and <code>to</code> the time, <code>interest</code>
	 * and <code>debt</code> what the document states in <code>currency</code>, <code>computedInterest</code> and
	 * <code>computedDebt</code> what is calculated, and <code>interestDifference</code> and <code>debtDifference</code> how much more
	 * the lender states. What cannot be compared is missing. <code>state</code> is
	 * </p>
	 * <ul>
	 * <li><code>"booked"</code>: it agrees or was taken over, and its interest is booked,</li>
	 * <li><code>"differs"</code>: the lender states something else, and nothing is booked,</li>
	 * <li><code>"waits"</code>: the statements of the account the loan is paid from do not cover the time yet,</li>
	 * <li><code>"covered"</code>: another document tells of the time,</li>
	 * <li><code>"before"</code>: the time was before the remaining debt that is entered,</li>
	 * <li><code>"incomplete"</code>: the document lacks the interest, the remaining debt or the period,</li>
	 * <li><code>"noLoan"</code>: it is about no loan that is entered.</li>
	 * </ul>
	 *
	 * <p>
	 * <code>text</code> says it in the language of the user, <code>cause</code> the most likely cause of a difference, if it can be
	 * told, and <code>interestText</code> and <code>debtText</code> what both sides say. <code>asked</code> tells whether it is an open item: of several of a loan, the first one is asked about. The answers are
	 * <code>scriniariusTakeLoanStatement</code> and <code>scriniariusLeaveLoanStatement</code>. There is no result for a document
	 * that states neither an interest nor a remaining debt.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Statement of a loan")
	@SideEffectFree
	public static Map<String, Object> loanStatement(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity) || document.tValueByName(Loans.LOAN_STATEMENT) == null || document.tValueByName(Payments.AREA) == null) {
			return null;
		}
		return describe(document);
	}

	/** As {@link #loanStatement}, for a document with a state that everybody here may see. */
	static Map<String, Object> describe(TLObject document) {
		TLObject loan = Loans.loanOf(document);
		LoanSheet.Statement<TLObject> statement = Loans.statement(document);
		Compared<TLObject> compared = Loans.compared(document, loan);
		Object currency = loan == null ? OpenInvoices.currency(document) : Payments.accountOf(loan).tValueByName(Payments.CURRENCY);

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("dossier", loan);
		result.put("from", statement == null ? null : Days.stored(statement.from()));
		result.put("to", statement == null ? null : Days.stored(statement.to()));
		result.put("interest", document.tValueByName(Loans.LOAN_INTEREST));
		result.put("debt", document.tValueByName(Loans.REMAINING_DEBT));
		result.put("currency", currency);
		result.put("computedInterest", compared == null || compared.interest() == null ? null : amount(compared.interest().longValue()));
		result.put("computedDebt", compared == null || compared.debt() == null ? null : amount(compared.debt().longValue()));
		result.put("interestDifference", compared == null || compared.interest() == null ? null : amount(statedInterest(compared) - compared.interest().longValue()));
		result.put("debtDifference", compared == null || compared.debt() == null ? null : amount(statement.debt() - compared.debt().longValue()));
		result.put("state", statement == null ? "incomplete" : compared == null ? "noLoan" : compared.outcome().name().toLowerCase(Locale.ROOT));
		result.put("asked", Boolean.valueOf(compared != null && Loans.sheet(loan).asked() == compared));
		result.put("text", string(statement == null ? lacks(document) : compared == null ? loan == null ? I18NConstants.STATEMENT_NO_LOAN
			: I18NConstants.STATEMENT_CURRENCY__DOSSIER.fill(loan) : text(loan, compared, currency)));
		result.put("interestText", compared == null || compared.interest() == null ? null
			: string(compare(I18NConstants.COMPARED_INTEREST__STATED_CALCULATED_DIFFERENCE, statedInterest(compared), compared.interest().longValue(), currency)));
		result.put("debtText", compared == null || compared.debt() == null ? null
			: string(compare(I18NConstants.COMPARED_DEBT__STATED_CALCULATED_DIFFERENCE, statement.debt(), compared.debt().longValue(), currency)));
		result.put("cause", compared == null ? null : cause(loan, compared, currency));
		return result;
	}

	private static ResKey compare(ResKey3 text, long stated, long calculated, Object currency) {
		return text.fill(money(stated, currency), money(calculated, currency), (stated > calculated ? "+" : "") + money(stated - calculated, currency));
	}

	/** The part of the stated interest that is compared: without what earlier statements of the same time say. */
	private static long statedInterest(Compared<TLObject> compared) {
		return compared.stated() == null ? compared.statement().interest() : compared.stated().longValue();
	}

	private static ResKey lacks(TLObject document) {
		return I18NConstants.STATEMENT_LACKS__NAMES.fill(Stream.of(Loans.LOAN_INTEREST, Loans.REMAINING_DEBT, Loans.PERIOD)
			.filter(attribute -> Loans.PERIOD.equals(attribute) ? AdvancePayments.Period.of((String) document.tValueByName(attribute)) == null : document.tValueByName(attribute) == null)
			.map(attribute -> MetaLabelProvider.INSTANCE.getLabel(document.tType().getPartOrFail(attribute))).collect(Collectors.joining(", ")));
	}

	private static ResKey text(TLObject loan, Compared<TLObject> compared, Object currency) {
		LoanSheet.Statement<TLObject> statement = compared.statement();
		return switch (compared.outcome()) {
			case BOOKED -> statement.answer() == Answer.TAKEN && !compared.agrees() ? I18NConstants.STATEMENT_TAKEN
				: compared.interest() == null ? I18NConstants.STATEMENT_DEBT_AGREES : I18NConstants.STATEMENT_BOOKED;
			case DIFFERS -> (statement.answer() == Answer.LEFT ? I18NConstants.STATEMENT_LEFT__DIFFERENCES : I18NConstants.STATEMENT_DIFFERS__DIFFERENCES)
				.fill(differences(compared, currency));
			case WAITS -> I18NConstants.STATEMENT_WAITS__DAY.fill(Days.text(statement.to()));
			case COVERED -> compared.other() == null ? I18NConstants.STATEMENT_COVERED : I18NConstants.STATEMENT_COVERED__DOCUMENT.fill(compared.other());
			case BEFORE -> compared.debt() != null && compared.debt().longValue() != statement.debt()
				? I18NConstants.STATEMENT_OTHER_DEBT__DAY_STATED_ENTERED.fill(Days.text(statement.to()), money(statement.debt(), currency), money(compared.debt().longValue(), currency))
				: I18NConstants.STATEMENT_BEFORE__DAY.fill(Days.text(Loans.debtDay(loan)));
		};
	}

	/** What the lender states and what is calculated, where they are not the same. */
	static String differences(Compared<TLObject> compared, Object currency) {
		List<String> result = new ArrayList<>();
		if (compared.interest() != null && compared.interest().longValue() != statedInterest(compared)) {
			result.add(string(I18NConstants.STATEMENT_INTEREST__STATED_CALCULATED.fill(money(statedInterest(compared), currency), money(compared.interest().longValue(), currency))));
		}
		if (compared.debt().longValue() != compared.statement().debt()) {
			result.add(string(I18NConstants.STATEMENT_DEBT__STATED_CALCULATED.fill(money(compared.statement().debt(), currency), money(compared.debt().longValue(), currency))));
		}
		return String.join(", ", result);
	}

	/** Why the lender states something else, as far as the numbers tell. */
	private static String cause(TLObject loan, Compared<TLObject> compared, Object currency) {
		if (compared.outcome() != Outcome.DIFFERS || compared.paidMore() == null) {
			return null;
		}
		long more = compared.paidMore().longValue();
		if (more == 0) {
			BigDecimal rate = compared.rate();
			return rate == null ? null
				: string(I18NConstants.CAUSE_RATE__PERCENT_ENTERED.fill(ContractFunctions.percent(rate), ContractFunctions.percent(Loans.sheet(loan).percentOn(compared.statement().to()))));
		}
		long payment = Contracts.plan(Contracts.contract(loan)).stepOn(compared.statement().to()).cents();
		long number = Math.abs(more) / payment;
		if (Math.abs(more) % payment != 0) {
			return string((more > 0 ? I18NConstants.CAUSE_PAID_MORE__AMOUNT : I18NConstants.CAUSE_PAID_LESS__AMOUNT).fill(money(Math.abs(more), currency)));
		}
		String each = money(payment, currency);
		return string(number == 1 ? (more > 0 ? I18NConstants.CAUSE_ONE_MORE__AMOUNT : I18NConstants.CAUSE_ONE_LESS__AMOUNT).fill(each)
			: (more > 0 ? I18NConstants.CAUSE_MORE__NUMBER_AMOUNT : I18NConstants.CAUSE_LESS__NUMBER_AMOUNT).fill(Long.valueOf(number), each));
	}

	private static Double amount(long cents) {
		return Double.valueOf(Cents.toAmount(cents));
	}

	static String money(long cents, Object currency) {
		return string(BankProblems.money(cents)) + " " + currency;
	}

	private static String string(ResKey text) {
		return Resources.getInstance().getString(text);
	}

}
