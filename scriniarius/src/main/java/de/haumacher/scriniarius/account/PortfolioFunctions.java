/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.Holdings.Holding;
import de.haumacher.scriniarius.account.SecuritySheet.Line;

/**
 * Functions for TL-Script about portfolios and their securities.
 */
@ScriptPrefix("scriniarius")
public class PortfolioFunctions extends TLScriptFunctions {

	/**
	 * Makes a dossier a portfolio, or gives the one it is another number.
	 *
	 * <p>
	 * The settlements and statements of the area that wait for this number are booked in the same transaction.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier.
	 * @param number
	 *        The number of the portfolio as the bank writes it. Without one, documents of the bank do not find it.
	 * @return The dossier.
	 */
	@Label("Make a dossier a portfolio")
	public static TLObject setPortfolio(@Mandatory TLObject dossier, String number, @UsesSecurity boolean usesSecurity) {
		BankFunctions.checkMayChange(dossier, usesSecurity);
		TLObject portfolio = Portfolios.portfolio(dossier);
		if (portfolio == null) {
			portfolio = BankRecords.create("Portfolio", dossier);
			portfolio.tUpdateByName(Portfolios.NUMBER, number);
			dossier.tUpdateByName(Portfolios.PORTFOLIO, portfolio);
		} else {
			BankRecords.update(portfolio, Portfolios.NUMBER, number);
		}
		return dossier;
	}

	/**
	 * Creates a security in a portfolio: a dossier below it whose account counts units.
	 *
	 * @param portfolio
	 *        The dossier of the portfolio.
	 * @param name
	 *        The name of the security.
	 * @param isin
	 *        Its ISIN. It or the WKN is needed.
	 * @param wkn
	 *        Its WKN.
	 * @return The dossier of the security.
	 */
	@Label("Add a security")
	public static TLObject addSecurity(@Mandatory TLObject portfolio, @Mandatory String name, String isin, String wkn, @UsesSecurity boolean usesSecurity) {
		BankFunctions.checkMayChange(portfolio, usesSecurity);
		if (Portfolios.above(portfolio) == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_PORTFOLIO__DOSSIER.fill(portfolio));
		}
		String isinNumber = Portfolios.normalize(isin);
		String wknNumber = Portfolios.normalize(wkn);
		if (isinNumber.isEmpty() && wknNumber.isEmpty()) {
			throw new TopLogicException(I18NConstants.ERROR_ISIN_OR_WKN);
		}
		return Portfolios.createSecurity(portfolio, isinNumber.isEmpty() ? null : isinNumber, wknNumber.isEmpty() ? null : wknNumber, name).tContainer();
	}

	/**
	 * Enters a purchase, a sale or another change of a security by hand. If its settlement comes later, it is taken for the same.
	 *
	 * @param security
	 *        The dossier of the security.
	 * @param kind
	 *        <code>"purchase"</code>, <code>"sale"</code>, <code>"split"</code>, <code>"transferIn"</code> or
	 *        <code>"transferOut"</code>.
	 * @param quantity
	 *        The units, a positive number. For a split, those that came in addition, negative if there are fewer after it.
	 * @param date
	 *        The day.
	 * @param amount
	 *        For a purchase what was paid, for a sale what came in, both with all costs.
	 * @param fees
	 *        The fees contained in that.
	 * @param taxes
	 *        The taxes contained in that.
	 * @param account
	 *        The account the money of a purchase or a sale went through. Not with <code>payment</code>.
	 * @param payment
	 *        An open payment that is the money of the purchase or the sale. Its amount and its day count then.
	 * @return The payment.
	 */
	@Label("Enter a purchase or a sale of a security")
	public static TLObject addTrade(@Mandatory TLObject security, @Mandatory String kind, @Mandatory Double quantity, Date date, Double amount, Double fees, Double taxes,
			TLObject account, TLObject payment, @UsesSecurity boolean usesSecurity) {
		BankFunctions.checkMayChange(security, usesSecurity);
		return Trades.add(security, TradeKind.named(kind), quantity, date, amount, fees, taxes, account, payment);
	}

	/**
	 * Separates the settlement of a security from the line of the bank account it was joined with, if they do not belong together. Both
	 * are payments of their own then and are not joined again. The settlement goes on waiting for its money.
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Separate a settlement from its payment")
	public static void separateSettlement(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		BankFunctions.checkMayChange(payment, usesSecurity);
		Settlements.separate(payment);
	}

	/**
	 * The document of the bank that says what a payment is for: the settlement of a trade or of an income. Such a payment cannot be
	 * assigned otherwise.
	 *
	 * @param payment
	 *        The payment.
	 * @return Nothing for any other payment.
	 */
	@Label("Settlement of a payment")
	@SideEffectFree
	public static TLObject settlement(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(payment, usesSecurity) ? null : Settlements.document(payment);
	}

	/**
	 * The dossier a document of a bank belongs into: that of its account, its security or its portfolio.
	 *
	 * @param document
	 *        The document.
	 * @return Nothing if the area has none or the document is not known to be of a bank.
	 */
	@Label("Dossier of a document of a bank")
	@SideEffectFree
	public static TLObject bankDocumentDossier(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(document, usesSecurity) || BankRecords.part(document) == null) {
			return null;
		}
		if (!BankRecords.isOfAccount(BankRecords.part(document))) {
			return SecurityImport.dossierOf(document);
		}
		TLObject account = BankImport.accountOf(document);
		return account == null ? null : account.tContainer();
	}

	/**
	 * Whether a dossier is a security of which everything was sold or given away. The dossiers do not show it then unless closed ones are
	 * shown. It is not as long as a settlement is missing.
	 *
	 * @param dossier
	 *        The dossier.
	 */
	@Label("Whether a security is sold")
	@SideEffectFree
	public static boolean isSold(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		TLObject account = dossier == null ? null : Payments.accountOf(dossier);
		if (!Portfolios.isSecurity(account) || BankFunctions.isHidden(dossier, usesSecurity)) {
			return false;
		}
		Holding holding = Holdings.of(account);
		return holding != null && holding.isClosed();
	}

	/**
	 * Whether a dossier is a security, i.e. its account counts units.
	 *
	 * @param dossier
	 *        The dossier.
	 */
	@Label("Whether a dossier is a security")
	@SideEffectFree
	public static boolean isSecurity(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		return !BankFunctions.isHidden(dossier, usesSecurity) && Portfolios.isSecurity(Payments.accountOf(dossier));
	}

	/**
	 * What a portfolio holds of a security.
	 *
	 * @param dossier
	 *        The dossier of the security.
	 * @return A dictionary with the <code>quantity</code>, the last known <code>price</code> of a unit, its <code>day</code>, the
	 *         <code>value</code> at this price, <code>missing</code>, whether a settlement is missing, and <code>sold</code>
	 *         (<code>scriniariusIsSold</code>). Nothing if the dossier is no security.
	 */
	@Label("Holding of a security")
	@SideEffectFree
	public static Map<String, Object> holding(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		Holding holding = BankFunctions.isHidden(dossier, usesSecurity) ? null : Holdings.of(Payments.accountOf(dossier));
		return holding == null ? null : describe(dossier, holding);
	}

	private static Map<String, Object> describe(TLObject dossier, Holding holding) {
		Map<String, Object> result = new LinkedHashMap<>();
		double quantity = holding.quantity();
		result.put("dossier", dossier);
		result.put("quantity", Double.valueOf(quantity));
		result.put("price", holding.price() == null ? null : Double.valueOf(holding.price().price()));
		result.put("day", holding.price() == null ? null : Days.stored(holding.price().day()));
		result.put("value", holding.price() == null ? null : Double.valueOf(Cents.toAmount(Cents.round(quantity * holding.price().price()))));
		result.put("missing", Boolean.valueOf(holding.isMissing()));
		result.put("sold", Boolean.valueOf(holding.isClosed()));
		return result;
	}

	/**
	 * The securities of a portfolio by their names, each as <code>scriniariusHolding</code> gives it with its <code>dossier</code>.
	 *
	 * @param dossier
	 *        The dossier of the portfolio. Without one, there are no securities.
	 * @param withSold
	 *        Whether those that are sold are listed, too.
	 */
	@Label("Securities of a portfolio")
	@SideEffectFree
	public static List<Map<String, Object>> holdings(@Mandatory TLObject dossier, boolean withSold, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || Portfolios.portfolio(dossier) == null) {
			return List.of();
		}
		List<Map<String, Object>> result = new ArrayList<>();
		Holdings.ofArea((TLObject) dossier.tValueByName(Payments.AREA)).forEach((account, holding) -> {
			if (Portfolios.above(account.tContainer()) == dossier && (withSold || !holding.isClosed())) {
				result.add(describe(account.tContainer(), holding));
			}
		});
		result.sort(Comparator.comparing(row -> String.valueOf(((TLObject) row.get("dossier")).tValueByName(Portfolios.NAME)), String.CASE_INSENSITIVE_ORDER));
		return result;
	}

	/**
	 * What has happened to a security, the last first: purchases and sales, other changes of the units, and its income.
	 *
	 * <p>
	 * Each line is a dictionary with <code>date</code>, <code>kind</code> (as in <code>scriniariusAddTrade</code>, or
	 * <code>"income"</code>), <code>what</code>, the kind in the language of the user, <code>quantity</code>, the <code>price</code> of a
	 * unit, <code>amount</code>, the money that came in, or was paid if negative, with all costs, <code>after</code>, the units after it,
	 * and the <code>payment</code>.
	 * </p>
	 *
	 * <p>
	 * A line may be calculated from what documents state. It has no <code>payment</code>, and <code>computed</code> is
	 * <code>"opening"</code> for units that were there before the first booking, or <code>"missing"</code> where a settlement is missing.
	 * <code>cost</code> is what these units have cost, if that follows from the documents.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier of the security. Without one, there are no lines.
	 */
	@Label("Lines of a security")
	@SideEffectFree
	public static List<Map<String, Object>> securityLines(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		TLObject account = BankFunctions.isHidden(dossier, usesSecurity) ? null : Payments.accountOf(dossier);
		Holding holding = Holdings.of(account);
		if (holding == null) {
			return List.of();
		}
		List<Map<String, Object>> result = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> about = Portfolios.about(account);
			MetaElementUtil.reversePreloadAttribute(context, about, Payments.postingsPart());
			List<TLObject> payments = new ArrayList<>(about.stream().map(TLObject::tContainer).filter(payment -> payment != null).distinct().toList());
			holding.lines().stream().filter(line -> line.event() != null).map(line -> line.event().key().tContainer()).forEach(payments::add);
			MetaElementUtil.preloadAttribute(context, payments, Payments.POSTINGS);
			for (Line<TLObject> line : holding.lines()) {
				result.add(row(line));
			}
			for (TLObject payment : about.stream().map(TLObject::tContainer).filter(payment -> payment != null).distinct().toList()) {
				if (Payments.postings(payment).stream().noneMatch(posting -> posting.tValueByName(Portfolios.QUANTITY) != null)) {
					addIncome(result, payment, account);
				}
			}
		}
		Collections.reverse(result);
		return result;
	}

	private static Map<String, Object> row(Line<TLObject> line) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("date", Days.stored(line.day()));
		row.put("quantity", Double.valueOf(line.quantity()));
		row.put("after", Double.valueOf(line.after()));
		row.put("computed", line.kind() == null ? null : line.kind().name().toLowerCase(java.util.Locale.ROOT));
		row.put("cost", Double.isNaN(line.cost()) ? null : Double.valueOf(Cents.toAmount(Cents.round(line.cost()))));
		if (line.event() == null) {
			row.put("kind", null);
			row.put("what", Resources.getInstance().getString(line.kind() == SecuritySheet.Kind.OPENING ? I18NConstants.UNITS_OPENING : I18NConstants.UNITS_MISSING));
			row.put("price", null);
			row.put("amount", null);
			row.put("payment", null);
			return row;
		}
		TLObject posting = line.event().key();
		TLObject payment = posting.tContainer();
		TradeKind kind = TradeKind.of(line.quantity(), Portfolios.movement(posting));
		TLObject other = Payments.postings(payment).stream().filter(side -> side != posting && side.tValueByName(Portfolios.QUANTITY) != null).findFirst().orElse(null);
		row.put("kind", kind.scriptName());
		String what = Resources.getInstance().getString(kind.label());
		row.put("what", other == null ? what : Resources.getInstance().getString((line.quantity() < 0 ? I18NConstants.TRADE_EXCHANGE_INTO__SECURITY : I18NConstants.TRADE_EXCHANGE_FROM__SECURITY)
			.fill(Payments.account(other).tContainer())));
		double price = Holdings.price(posting);
		row.put("price", Double.isNaN(price) ? null : Double.valueOf(price));
		row.put("amount", kind == TradeKind.PURCHASE || kind == TradeKind.SALE ? Double.valueOf(Cents.toAmount(-settled(payment))) : null);
		row.put("payment", payment);
		return row;
	}

	/** What the payment changes besides the money. */
	private static long settled(TLObject payment) {
		return Cents.sum(Payments.postings(payment).stream().filter(Portfolios::isOfSecurity).toList());
	}

	/** Puts the income behind all lines until its day. */
	private static void addIncome(List<Map<String, Object>> rows, TLObject payment, TLObject account) {
		TLObject posting = Payments.postings(payment).stream().filter(other -> Portfolios.securityOf(other) == account).findFirst().orElseThrow();
		Date day = Days.stored(Holdings.day(posting));
		int place = rows.size();
		while (place > 0 && day != null && (rows.get(place - 1).get("date") == null || ((Date) rows.get(place - 1).get("date")).after(day))) {
			place--;
		}
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("date", day);
		row.put("quantity", null);
		row.put("after", place == 0 ? Double.valueOf(0) : rows.get(place - 1).get("after"));
		row.put("computed", null);
		row.put("cost", null);
		row.put("kind", "income");
		String text = (String) posting.tValueByName("bookingText");
		row.put("what", text == null ? Resources.getInstance().getString(I18NConstants.PORTFOLIO_INCOME) : text);
		row.put("price", null);
		row.put("amount", Double.valueOf(Cents.toAmount(-settled(payment))));
		row.put("payment", payment);
		rows.add(place, row);
	}

}
