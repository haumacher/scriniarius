/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;

/**
 * Enters trades of securities by hand, for portfolios whose documents no parser reads.
 */
final class Trades {

	private Trades() {
		// Static utility.
	}

	/** See {@link PortfolioFunctions#addTrade}. */
	static TLObject add(TLObject dossier, TradeKind kind, Double quantity, Date date, Double amount, Double fees, Double taxes, TLObject account, TLObject money) {
		TLObject security = Payments.accountOf(dossier);
		check(Portfolios.isSecurity(security), I18NConstants.ERROR_NO_SECURITY__ACCOUNT.fill(dossier));
		check(kind != null, I18NConstants.ERROR_TRADE_KIND);
		check(quantity != null && !Units.isNone(quantity.doubleValue()) && (kind == TradeKind.SPLIT || quantity.doubleValue() > 0), I18NConstants.ERROR_TRADE_QUANTITY);
		boolean isTrade = kind == TradeKind.PURCHASE || kind == TradeKind.SALE;
		if (money != null) {
			check(isTrade && Payments.assigned(money).isEmpty() && Payments.open(money) != 0 && (kind == TradeKind.PURCHASE) == Payments.open(money) > 0,
				I18NConstants.ERROR_TRADE_PAYMENT__PAYMENT.fill(money));
		} else {
			check(date != null, I18NConstants.ERROR_TRADE_DATE);
			check(!isTrade || account != null && !Portfolios.isSecurity(account), I18NConstants.ERROR_TRADE_ACCOUNT);
			check(!isTrade || amount != null && amount.doubleValue() > 0, I18NConstants.ERROR_TRADE_AMOUNT);
		}
		long fee = cents(fees);
		long tax = cents(taxes);
		// What was paid is positive, as on the account it is paid for.
		long total = money != null ? Payments.open(money) : kind == TradeKind.SALE ? -cents(amount) : isTrade ? cents(amount) : 0;
		long own = total - fee - tax;
		check(!isTrade || Long.signum(own) == Long.signum(total), I18NConstants.ERROR_TRADE_COSTS);
		TLObject payment = money;
		List<TLObject> postings = new ArrayList<>();
		if (payment == null) {
			payment = BankRecords.create("Payment", null);
			payment.tUpdateByName(Payments.AREA, security.tValueByName(Payments.AREA));
			payment.tUpdateByName(Payments.DATE, date);
			payment.tUpdateByName(BankRecords.PAYEE, dossier.tValueByName(Portfolios.NAME));
			payment.tUpdateByName(BankRecords.PURPOSE, Resources.getInstance().getString(kind.label()));
			if (isTrade) {
				postings.add(posting(payment, account, -total, false));
			}
		} else {
			postings.addAll(Payments.postings(payment));
		}
		boolean isGoing = kind == TradeKind.SALE || kind == TradeKind.TRANSFER_OUT;
		TLObject units = posting(payment, security, isTrade ? own : 0, true);
		units.tUpdateByName(Portfolios.QUANTITY, Double.valueOf(isGoing ? -quantity.doubleValue() : quantity.doubleValue()));
		units.tUpdateByName(Portfolios.MOVEMENT, Portfolios.movementNamed(isTrade ? null : kind == TradeKind.SPLIT ? Portfolios.SPLIT : Portfolios.TRANSFER));
		if (date != null) {
			// The money may have moved on another day.
			units.tUpdateByName(BankRecords.BOOKING_DATE, date);
		}
		postings.add(units);
		TLObject portfolio = Portfolios.above(dossier);
		addCost(postings, payment, portfolio, Portfolios.FEES, fee, security);
		addCost(postings, payment, portfolio, Portfolios.TAXES, tax, security);
		payment.tUpdateByName(Payments.POSTINGS, postings);
		return payment;
	}

	private static void addCost(List<TLObject> postings, TLObject payment, TLObject portfolio, String category, long cents, TLObject security) {
		if (cents != 0) {
			TLObject posting = posting(payment, Portfolios.category(portfolio, category), cents, true);
			posting.tUpdateByName(Portfolios.SECURITY, security);
			postings.add(posting);
		}
	}

	private static TLObject posting(TLObject payment, TLObject account, long cents, boolean isAssigned) {
		TLObject posting = BankRecords.create("Posting", payment);
		posting.tUpdateByName(Payments.ACCOUNT, account);
		posting.tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(cents)));
		posting.tUpdateByName(Payments.ASSIGNED, Boolean.valueOf(isAssigned));
		return posting;
	}

	private static long cents(Double amount) {
		return amount == null ? 0 : Cents.of(amount.doubleValue());
	}

	private static void check(boolean isRight, ResKey problem) {
		if (!isRight) {
			throw new TopLogicException(problem);
		}
	}

}
