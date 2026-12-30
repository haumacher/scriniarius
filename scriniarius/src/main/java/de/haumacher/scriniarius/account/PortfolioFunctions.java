/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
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
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.Holdings.Holding;
import de.haumacher.scriniarius.account.SecuritySheet.Line;
import de.haumacher.scriniarius.account.YearlyGains.Position;
import de.haumacher.scriniarius.account.YearlyGains.Problem;
import de.haumacher.scriniarius.account.YearlyGains.Unknown;
import de.haumacher.scriniarius.account.YearlyGains.Year;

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
		TLObject account = BankImport.accountOf(document);
		// The fees of an account are none of its statements, but belong to it.
		if (account == null && !BankRecords.isOfAccount(BankRecords.part(document))) {
			return SecurityImport.dossierOf(document);
		}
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
	 * and the <code>payment</code>. <code>moneyMissing</code> tells whether a statement has yet to bring its money.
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
			Map<String, Optional<LocalDate>> firstDays = new HashMap<>();
			for (Line<TLObject> line : holding.lines()) {
				result.add(row(line, firstDays));
			}
			for (TLObject payment : about.stream().map(TLObject::tContainer).filter(payment -> payment != null).distinct().toList()) {
				if (Payments.postings(payment).stream().noneMatch(posting -> posting.tValueByName(Portfolios.QUANTITY) != null)) {
					addIncome(result, payment, account, firstDays);
				}
			}
		}
		Collections.reverse(result);
		return result;
	}

	private static Map<String, Object> row(Line<TLObject> line, Map<String, Optional<LocalDate>> firstDays) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("date", Days.stored(line.day()));
		row.put("quantity", Double.valueOf(line.quantity()));
		row.put("after", Double.valueOf(line.after()));
		row.put("computed", line.kind() == null ? null : line.kind().name().toLowerCase(java.util.Locale.ROOT));
		row.put("cost", Double.isNaN(line.cost()) ? null : Double.valueOf(Cents.toAmount(Cents.round(line.cost()))));
		if (line.event() == null) {
			row.put("kind", null);
			row.put("what", what(line));
			row.put("price", null);
			row.put("amount", null);
			row.put("payment", null);
			row.put("moneyMissing", Boolean.FALSE);
			return row;
		}
		TLObject posting = line.event().key();
		TLObject payment = posting.tContainer();
		TradeKind kind = TradeKind.of(line.quantity(), Portfolios.movement(posting));
		row.put("kind", kind.scriptName());
		row.put("what", what(line));
		double price = Holdings.price(posting);
		row.put("price", Double.isNaN(price) ? null : Double.valueOf(price));
		row.put("amount", kind == TradeKind.PURCHASE || kind == TradeKind.SALE ? Double.valueOf(Cents.toAmount(-settled(payment))) : null);
		row.put("payment", payment);
		row.put("moneyMissing", Boolean.valueOf(isMoneyMissing(payment, firstDays)));
		return row;
	}

	/** What the line is, in the language of the user. */
	private static String what(Line<TLObject> line) {
		Resources resources = Resources.getInstance();
		if (line.event() == null) {
			return resources.getString(line.kind() == SecuritySheet.Kind.OPENING ? I18NConstants.UNITS_OPENING : I18NConstants.UNITS_MISSING);
		}
		TLObject posting = line.event().key();
		TLObject other = Payments.postings(posting.tContainer()).stream().filter(side -> side != posting && side.tValueByName(Portfolios.QUANTITY) != null).findFirst().orElse(null);
		return resources.getString(other == null ? TradeKind.of(line.quantity(), Portfolios.movement(posting)).label()
			: (line.quantity() < 0 ? I18NConstants.TRADE_EXCHANGE_INTO__SECURITY : I18NConstants.TRADE_EXCHANGE_FROM__SECURITY).fill(Payments.account(other).tContainer()));
	}

	private static boolean isMoneyMissing(TLObject payment, Map<String, Optional<LocalDate>> firstDays) {
		return Settlements.isWaiting(payment) && !Settlements.isBeforeStatements(payment, firstDays);
	}

	/** What the payment changes besides the money. */
	private static long settled(TLObject payment) {
		return Cents.sum(Payments.postings(payment).stream().filter(Portfolios::isOfSecurity).toList());
	}

	/** Puts the income behind all lines until its day. */
	private static void addIncome(List<Map<String, Object>> rows, TLObject payment, TLObject account, Map<String, Optional<LocalDate>> firstDays) {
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
		row.put("moneyMissing", Boolean.valueOf(isMoneyMissing(payment, firstDays)));
		rows.add(place, row);
	}

	/**
	 * Whether the money of a settlement moved before the first statement of the bank account, so that none that is there can bring it. That changes when
	 * an older statement is added.
	 *
	 * @param payment
	 *        The payment, which waits for its money.
	 */
	@Label("Whether the money of a settlement moved before the first statement")
	@SideEffectFree
	public static boolean isMoneyBeforeStatements(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		return payment != null && !BankFunctions.isHidden(payment, usesSecurity) && Settlements.isBeforeStatements(payment, new HashMap<>());
	}

	/**
	 * What a portfolio or a security has gained in each year, the first year first. It is calculated from the purchases, the sales, the income and the prices
	 * documents state, and never stored or estimated.
	 *
	 * <p>
	 * Each year is a dictionary with <code>year</code>, <code>start</code> and <code>end</code>, the value at its start and its end,
	 * <code>paidIn</code>, what purchases cost with their fees, <code>takenOut</code>, what sales brought after their fees, <code>income</code>, dividends and the like
	 * after fees, <code>gain</code>, which is <code>end - start - paidIn + takenOut + income</code>, and <code>rate</code>, the return on the money at work, 0.1 for 10
	 * percent. Taxes are not subtracted. What is not known is empty, and <code>note</code> says why.
	 * </p>
	 *
	 * <p>
	 * A year that is not over goes until the last known price: <code>until</code> is that day. <code>from</code> is the day of the first document if nothing is known of
	 * the days before.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier of the portfolio, which has all its securities, also the sold ones, or that of a security. Any other has no years.
	 */
	@Label("Gain of a portfolio or a security by years")
	@SideEffectFree
	public static List<Map<String, Object>> yearlyGains(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		return YearlyGains.years(positions(dossier, usesSecurity), Days.of(new Date())).stream().map(year -> describe(year, Portfolios.portfolio(dossier) != null)).toList();
	}

	/**
	 * What a portfolio or a security has gained in all years together: a dictionary as of <code>scriniariusYearlyGains</code>, with the value at the start of the first
	 * and at the end of the last year. It has no <code>rate</code>. It goes until the last known price, so a price that is missing for
	 * the end of a year does not matter for it. <code>missing</code> says what makes the gain of any of the years unknown, empty if nothing does.
	 *
	 * @param dossier
	 *        The dossier of the portfolio or the security.
	 * @return Nothing if there are no years.
	 */
	@Label("Gain of a portfolio or a security in all years")
	@SideEffectFree
	public static Map<String, Object> totalGain(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		Map<TLObject, Position<TLObject>> positions = positions(dossier, usesSecurity);
		LocalDate today = Days.of(new Date());
		Year<TLObject> total = YearlyGains.total(positions, today);
		if (total == null) {
			return null;
		}
		boolean isPortfolio = Portfolios.portfolio(dossier) != null;
		Map<String, Object> result = describe(total, isPortfolio);
		Map<Unknown, List<Problem<TLObject>>> problems = YearlyGains.years(positions, today).stream().flatMap(year -> year.problems().stream())
			.collect(Collectors.groupingBy(Problem::kind, TreeMap::new, Collectors.toList()));
		result.put("missing", problems.isEmpty() ? null : problems.values().stream().map(some -> text(some, isPortfolio)).collect(Collectors.joining(" · ")));
		return result;
	}

	/** The securities of the portfolio, or the one of the dossier, by their accounts. */
	private static Map<TLObject, Position<TLObject>> positions(TLObject dossier, boolean usesSecurity) {
		if (dossier == null || BankFunctions.isHidden(dossier, usesSecurity)) {
			return Map.of();
		}
		if (Portfolios.portfolio(dossier) != null) {
			return ofPortfolio(dossier);
		}
		TLObject account = Payments.accountOf(dossier);
		Holding holding = Holdings.of(account);
		return holding == null ? Map.of() : Map.of(account, holding.position());
	}

	private static Map<TLObject, Position<TLObject>> ofPortfolio(TLObject dossier) {
		Map<TLObject, Position<TLObject>> result = new LinkedHashMap<>();
		Holdings.ofArea((TLObject) dossier.tValueByName(Payments.AREA)).forEach((account, holding) -> {
			if (Portfolios.above(account.tContainer()) == dossier) {
				result.put(account, holding.position());
			}
		});
		return result;
	}

	private static Map<String, Object> describe(Year<TLObject> year, boolean isPortfolio) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("year", Integer.valueOf(year.year()));
		result.put("from", Days.stored(year.from()));
		result.put("until", Days.stored(year.until()));
		result.put("start", amount(year.start()));
		result.put("paidIn", amount(year.paidIn()));
		result.put("takenOut", amount(year.takenOut()));
		result.put("income", amount(year.income()));
		result.put("end", amount(year.end()));
		result.put("gain", amount(year.gain()));
		result.put("rate", year.rate());
		result.put("note", note(year, isPortfolio));
		return result;
	}

	private static Double amount(Long cents) {
		return cents == null ? null : Double.valueOf(Cents.toAmount(cents.longValue()));
	}

	/** How many securities a note names. */
	private static final int NAMED = 3;

	/** Why the gain is not known, or which days it is of, <code>null</code> for a whole year with a gain. */
	static String note(Year<TLObject> year, boolean isPortfolio) {
		Resources resources = Resources.getInstance();
		if (year.problems().isEmpty()) {
			ResKey until = year.until() == null ? null : year.pricesFrom() == null || year.pricesFrom().equals(year.until()) ? I18NConstants.GAIN_UNTIL__DAY.fill(Days.text(year.until()))
				: I18NConstants.GAIN_PRICES__FROM_TO.fill(Days.text(year.pricesFrom()), Days.text(year.until()));
			String note = Stream.of(year.from() == null ? null : I18NConstants.GAIN_FROM__DAY.fill(Days.text(year.from())), until).filter(key -> key != null).map(resources::getString)
				.collect(Collectors.joining(" · "));
			return note.isEmpty() ? null : note;
		}
		return text(year.problems().stream().filter(problem -> problem.kind() == year.problems().get(0).kind()).toList(), isPortfolio);
	}

	/** What the problems, all of one kind, are. */
	static String text(List<Problem<TLObject>> problems, boolean isPortfolio) {
		Resources resources = Resources.getInstance();
		String days = problems.stream().map(problem -> Days.text(problem.day())).distinct().collect(Collectors.joining(", "));
		String years = problems.stream().map(problem -> problem.day().getYear()).distinct().sorted().map(String::valueOf).collect(Collectors.joining(", "));
		String text = resources.getString(switch (problems.get(0).kind()) {
			case MISSING -> I18NConstants.UNITS_MISSING;
			case OPENING -> I18NConstants.GAIN_NO_OPENING__DAY.fill(days);
			case TRANSFER -> I18NConstants.GAIN_NO_TRANSFER__DAY.fill(days);
			case PRICE -> I18NConstants.GAIN_NO_PRICE__YEAR.fill(years);
			case NO_PRICE_YET -> I18NConstants.GAIN_NO_PRICE_YET__YEAR.fill(years);
		});
		if (!isPortfolio) {
			return text;
		}
		List<String> names = problems.stream().map(problem -> String.valueOf(problem.security().tContainer().tValueByName(Portfolios.NAME))).distinct()
			.sorted(String.CASE_INSENSITIVE_ORDER).toList();
		String named = String.join(", ", names.subList(0, Math.min(NAMED, names.size())));
		return text + ": " + (names.size() <= NAMED ? named : resources.getString(I18NConstants.GAIN_MORE__NAMES_NUMBER.fill(named, Integer.valueOf(names.size() - NAMED))));
	}

	/**
	 * The purchases the units of a security that are there today come from, the oldest first. A sale takes the oldest units first.
	 *
	 * <p>
	 * Each is a dictionary with <code>date</code>, <code>what</code>, e.g. "Purchase", <code>bought</code>, the units it had, <code>quantity</code>, those that are left,
	 * their <code>cost</code> with fees, <code>unitCost</code>, that of a single one, and <code>value</code> and <code>difference</code> at the last known price. After a split,
	 * all numbers are of the units of today. A cost that nobody knows is empty, and so is the difference.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier of the security.
	 */
	@Label("Purchases a security consists of")
	@SideEffectFree
	public static List<Map<String, Object>> securityLots(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		Lots lots = lots(dossier, usesSecurity);
		if (lots == null) {
			return List.of();
		}
		YearlyGains.Price price = Holdings.of(Payments.accountOf(dossier)).price();
		List<Map<String, Object>> result = new ArrayList<>();
		for (Lots.Lot lot : lots.lots()) {
			if (lot.isOpen()) {
				Map<String, Object> row = new LinkedHashMap<>();
				Double cost = euro(lot.remainingCost());
				Double value = price == null ? null : euro(lot.remaining() * price.price());
				row.put("date", Days.stored(lot.day()));
				row.put("what", what(line(lot.key())));
				row.put("bought", Double.valueOf(Units.round(lot.quantity())));
				row.put("quantity", Double.valueOf(Units.round(lot.remaining())));
				row.put("unitCost", cost == null ? null : Double.valueOf(lot.remainingCost() / lot.remaining()));
				row.put("cost", cost);
				row.put("value", value);
				row.put("difference", cost == null || value == null ? null : euro(value.doubleValue() - cost.doubleValue()));
				result.add(row);
			}
		}
		return result;
	}

	/**
	 * The sales of a security with what each has brought, the oldest first. A sale takes the oldest units first.
	 *
	 * <p>
	 * Each is a dictionary with <code>date</code>, <code>payment</code>, <code>quantity</code>, <code>proceeds</code>, the money it brought after fees and before taxes,
	 * <code>fees</code>, <code>cost</code>, what the sold units had cost with their fees, <code>gain</code>, the difference, and <code>statedGain</code>, the gain the bank
	 * states, if it does. If nobody knows what the units had cost, <code>cost</code> and <code>gain</code> are empty.
	 * </p>
	 *
	 * @param dossier
	 *        The dossier of the security.
	 */
	@Label("Sales of a security with their gain")
	@SideEffectFree
	public static List<Map<String, Object>> securitySales(@Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		Lots lots = lots(dossier, usesSecurity);
		if (lots == null) {
			return List.of();
		}
		Position<TLObject> position = Holdings.of(Payments.accountOf(dossier)).position();
		List<Map<String, Object>> result = new ArrayList<>();
		for (Lots.Disposal sale : lots.disposals()) {
			if (!sale.transfer()) {
				TLObject posting = line(sale.key()).event().key();
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("date", Days.stored(sale.day()));
				row.put("payment", posting.tContainer());
				row.put("quantity", Double.valueOf(Units.round(sale.quantity())));
				row.put("proceeds", euro(sale.proceeds()));
				row.put("fees", euro(position.fee(posting)));
				row.put("cost", euro(sale.cost()));
				row.put("gain", euro(sale.gain()));
				row.put("statedGain", posting.tValueByName("statedGain"));
				result.add(row);
			}
		}
		return result;
	}

	/** The lots of the security, <code>null</code> if the dossier is none. Those it was exchanged for are calculated with it. */
	private static Lots lots(TLObject dossier, boolean usesSecurity) {
		TLObject account = dossier == null || BankFunctions.isHidden(dossier, usesSecurity) ? null : Payments.accountOf(dossier);
		Holding holding = Holdings.of(account);
		if (holding == null) {
			return null;
		}
		TLObject portfolio = holding.position().exchanges().isEmpty() ? null : Portfolios.above(dossier);
		return SecurityLots.of(portfolio == null ? Map.of(account, holding.position()) : ofPortfolio(portfolio)).get(account);
	}

	@SuppressWarnings("unchecked")
	private static Line<TLObject> line(Object key) {
		return (Line<TLObject>) key;
	}

	/** The amount in whole cents, <code>null</code> if it is not known. */
	private static Double euro(double amount) {
		return Double.isNaN(amount) ? null : Double.valueOf(Cents.toAmount(Cents.round(amount)));
	}

}
