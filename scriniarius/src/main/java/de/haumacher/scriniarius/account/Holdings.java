/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.SecuritySheet.Event;
import de.haumacher.scriniarius.account.SecuritySheet.Line;
import de.haumacher.scriniarius.account.SecuritySheet.Movement;
import de.haumacher.scriniarius.account.SecuritySheet.Point;
import de.haumacher.scriniarius.account.YearlyGains.Amount;
import de.haumacher.scriniarius.account.YearlyGains.Exchange;
import de.haumacher.scriniarius.account.YearlyGains.Position;
import de.haumacher.scriniarius.account.YearlyGains.Price;
import de.haumacher.scriniarius.filing.TypeQueries;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

/**
 * What the securities of an area are, calculated from their bookings and from what documents state ({@link SecuritySheet}).
 *
 * <p>
 * All securities of an area are calculated together, once after each commit: the tree of the dossiers asks which are sold, and the sheet
 * of a portfolio lists all, and {@link YearlyGains} and {@link SecurityLots} start from the same. The database gives their postings, and those with their income and
 * costs on other accounts, in one query each for {@link #CHUNK} securities, and the values of all
 * postings and all stated positions are loaded at once. That is bounded by what was ever traded and stated in the area.
 * </p>
 */
final class Holdings {

	/** How many securities a query takes at once. */
	private static final int CHUNK = 500;

	/** The kinds of documents that list all securities of a portfolio: what they do not list is not there. */
	private static final Set<String> COMPLETE = Set.of("depotStatement", "depotValuation");

	private static volatile Cache _cache;

	private record Cache(KnowledgeBase kb, long revision, Map<TLObject, Map<TLObject, Holding>> byArea) {
		// Pure value.
	}

	/**
	 * A security.
	 *
	 * @param position
	 *        All that is known of it. The keys of the bookings are their postings.
	 * @param price
	 *        The last known one, <code>null</code> without any.
	 */
	record Holding(Position<TLObject> position, Price price) {

		/** The bookings and the calculated lines, the oldest first. */
		List<Line<TLObject>> lines() {
			return position.lines();
		}

		double quantity() {
			return SecuritySheet.held(lines());
		}

		boolean isClosed() {
			return SecuritySheet.isClosed(lines());
		}

		boolean isMissing() {
			return lines().stream().anyMatch(line -> line.kind() == SecuritySheet.Kind.MISSING);
		}

	}

	private Holdings() {
		// Static utility.
	}

	/** The securities of the area, by their accounts. */
	static Map<TLObject, Holding> ofArea(TLObject area) {
		if (area == null) {
			return Map.of();
		}
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return calculate(area, true);
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Cache cache = _cache;
		if (cache == null || cache.kb() != kb || cache.revision() != revision) {
			cache = new Cache(kb, revision, new ConcurrentHashMap<>());
			_cache = cache;
		}
		Map<TLObject, Holding> result = cache.byArea().get(area);
		if (result == null) {
			result = calculate(area, false);
			cache.byArea().put(area, result);
		}
		return result;
	}

	/** The security, <code>null</code> if the account is none. */
	static Holding of(TLObject account) {
		return account == null ? null : ofArea((TLObject) account.tValueByName(Payments.AREA)).get(account);
	}

	private static Map<TLObject, Holding> calculate(TLObject area, boolean uncommitted) {
		List<TLObject> securities = Portfolios.securitiesOfArea(area);
		if (securities.isEmpty()) {
			return Map.of();
		}
		Map<TLObject, List<Event<TLObject>>> events = new HashMap<>();
		Map<TLObject, List<Point>> points = new HashMap<>();
		Map<TLObject, List<Price>> prices = new HashMap<>();
		Map<TLObject, List<Amount>> income = new HashMap<>();
		Map<TLObject, Double> fees = new HashMap<>();
		Map<TLObject, Exchange<TLObject>> exchanges = new HashMap<>();
		try (PreloadContext context = new PreloadContext()) {
			Map<TLObject, List<TLObject>> trades = new LinkedHashMap<>();
			for (TLObject posting : postings(context, securities, uncommitted)) {
				trades.computeIfAbsent(posting.tContainer(), x -> new ArrayList<>()).add(posting);
				TLObject account = Payments.account(posting);
				Event<TLObject> event = event(posting);
				events.computeIfAbsent(account, x -> new ArrayList<>()).add(event);
				double price = price(posting);
				if (event.day() != null && !Double.isNaN(price)) {
					prices.computeIfAbsent(account, x -> new ArrayList<>()).add(new Price(event.day(), price));
				}
			}
			trades.values().forEach(postings -> addExchange(postings, exchanges));
			addCosts(context, securities, uncommitted, trades, income, fees);
			addPoints(context, securities, points, prices);
		}
		Map<TLObject, Holding> result = new LinkedHashMap<>();
		for (TLObject security : securities) {
			List<Line<TLObject>> lines = SecuritySheet.lines(events.getOrDefault(security, List.of()), points.getOrDefault(security, List.of()));
			Position<TLObject> position = new Position<>(lines, prices.getOrDefault(security, List.of()), income.getOrDefault(security, List.of()), fees, exchanges);
			result.put(security, new Holding(position,
				prices.getOrDefault(security, List.of()).stream().reduce((a, b) -> b.day().isBefore(a.day()) ? a : b).map(price -> afterSplits(price, lines)).orElse(null)));
		}
		return Collections.unmodifiableMap(result);
	}

	/** The price of a unit as they are now: after a split, each is worth that much less. */
	private static Price afterSplits(Price price, List<Line<TLObject>> lines) {
		return new Price(price.day(), price.price() * SecuritySheet.splitSince(lines, price.day()));
	}

	private static List<TLObject> postings(PreloadContext context, List<TLObject> securities, boolean uncommitted) {
		return postings(context, securities, Payments.postingAccount(), uncommitted ? Payments::ofAccount : null, List.of(Portfolios.QUANTITY, Portfolios.MOVEMENT, Portfolios.PRICE));
	}

	/**
	 * The postings that refer to one of the securities, in the order they were created.
	 *
	 * @param one
	 *        The postings of a single security in the running transaction, which the database does not know. <code>null</code> to ask the database.
	 * @param attributes
	 *        What is loaded besides the account, the amount and the days.
	 */
	private static List<TLObject> postings(PreloadContext context, List<TLObject> securities, TLReference reference, Function<TLObject, List<TLObject>> one,
			List<String> attributes) {
		Set<TLObject> found = new LinkedHashSet<>();
		if (one != null) {
			securities.forEach(security -> found.addAll(one.apply(security)));
		} else {
			for (int start = 0; start < securities.size(); start += CHUNK) {
				found.addAll(PersistencyLayer.getKnowledgeBase().search(queryResolved(intersection(TypeQueries.allOfType((TLClass) TLModelUtil.findType("scriniarius:Posting")),
					TypeQueries.sourcesOfAny(reference, securities.subList(start, Math.min(start + CHUNK, securities.size())))), TLObject.class)));
			}
		}
		List<TLObject> result = found.stream().filter(TLObject::tValid).sorted((a, b) -> a.tIdLocal().compareTo(b.tIdLocal())).toList();
		MetaElementUtil.reversePreloadAttribute(context, result, Payments.postingsPart());
		for (String attribute : attributes) {
			MetaElementUtil.preloadAttribute(context, result, attribute);
		}
		for (String attribute : List.of(Payments.ACCOUNT, Payments.AMOUNT, BankRecords.BOOKING_DATE)) {
			MetaElementUtil.preloadAttribute(context, result, attribute);
		}
		List<TLObject> payments = result.stream().map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList();
		MetaElementUtil.preloadAttribute(context, payments, Payments.DATE);
		return result.stream().filter(posting -> posting.tContainer() != null).toList();
	}

	/** The two sides of an exchange are one payment. */
	private static void addExchange(List<TLObject> postings, Map<TLObject, Exchange<TLObject>> exchanges) {
		if (postings.size() == 2 && Payments.account(postings.get(0)) != Payments.account(postings.get(1))
			&& postings.stream().allMatch(posting -> Portfolios.TRANSFER.equals(Portfolios.movement(posting)))) {
			exchanges.put(postings.get(0), new Exchange<>(postings.get(1), day(postings.get(1))));
			exchanges.put(postings.get(1), new Exchange<>(postings.get(0), day(postings.get(0))));
		}
	}

	/**
	 * What is booked for the securities on other accounts: the fee of a trade belongs to it, any other one reduces the income. Taxes are left out.
	 */
	private static void addCosts(PreloadContext context, List<TLObject> securities, boolean uncommitted, Map<TLObject, List<TLObject>> trades,
			Map<TLObject, List<Amount>> income, Map<TLObject, Double> fees) {
		List<TLObject> about = postings(context, securities, Payments.part("scriniarius:Posting", Portfolios.SECURITY), uncommitted ? Portfolios::about : null,
			List.of(Portfolios.SECURITY));
		Map<TLObject, Map<String, TLObject>> categories = new HashMap<>();
		securities.forEach(security -> categories.put(security, Portfolios.categories(security)));
		BankRecords.preloadSources(context, about.stream().filter(posting -> Portfolios.isCategoryUnclear(posting, categories.get(posting.tValueByName(Portfolios.SECURITY)))).toList());
		for (TLObject posting : about) {
			TLObject security = (TLObject) posting.tValueByName(Portfolios.SECURITY);
			String category = Portfolios.categoryOf(posting, categories.get(security));
			if (category.equals(Portfolios.TAXES)) {
				continue;
			}
			double amount = Cents.toAmount(Cents.ofPosting(posting));
			TLObject trade = !category.equals(Portfolios.FEES) ? null : trades.getOrDefault(posting.tContainer(), List.of()).stream()
				.filter(other -> Payments.account(other) == security && Portfolios.movement(other) == null).findFirst().orElse(null);
			if (trade != null) {
				fees.merge(trade, Double.valueOf(amount), Double::sum);
			} else {
				income.computeIfAbsent(security, x -> new ArrayList<>()).add(new Amount(day(posting), -amount));
			}
		}
	}

	private static Event<TLObject> event(TLObject posting) {
		String movement = Portfolios.movement(posting);
		boolean isTransfer = Portfolios.TRANSFER.equals(movement);
		return new Event<>(posting, day(posting), isTransfer ? Movement.TRANSFER : movement == null ? Movement.TRADE : Movement.SPLIT,
			Units.of(posting.tValueByName(Portfolios.QUANTITY)), isTransfer && Cents.ofPosting(posting) == 0 ? Double.NaN : Cents.toAmount(Cents.ofPosting(posting)));
	}

	/** The day the units count from: that of the trade, not that of the money. */
	static LocalDate day(TLObject posting) {
		Date booked = (Date) posting.tValueByName(BankRecords.BOOKING_DATE);
		return Days.of(booked == null ? posting.tContainer().tValueByName(Payments.DATE) : booked);
	}

	/** The price of a unit as stated, or else as it follows from the amount, {@link Double#NaN} for a posting that is no trade. */
	static double price(TLObject posting) {
		if (posting.tValueByName(Portfolios.PRICE) instanceof Number price) {
			return price.doubleValue();
		}
		double quantity = Units.of(posting.tValueByName(Portfolios.QUANTITY));
		return Units.isNone(quantity) || Portfolios.movement(posting) != null ? Double.NaN : Cents.toAmount(Cents.ofPosting(posting)) / quantity;
	}

	private static void addPoints(PreloadContext context, List<TLObject> securities, Map<TLObject, List<Point>> points, Map<TLObject, List<Price>> prices) {
		Map<TLObject, List<TLObject>> byPortfolio = new LinkedHashMap<>();
		for (TLObject security : securities) {
			TLObject portfolio = Portfolios.above(security.tContainer());
			if (portfolio != null) {
				byPortfolio.computeIfAbsent(portfolio, x -> new ArrayList<>()).add(security);
			}
		}
		Object recorded = BankRecords.state("recorded");
		byPortfolio.forEach((portfolio, own) -> {
			List<TLObject> parts = Portfolios.documents(portfolio);
			for (String attribute : List.of(Payments.STATE, "to", "kind")) {
				MetaElementUtil.preloadAttribute(context, parts, attribute);
			}
			MetaElementUtil.preloadAttribute(context, parts.stream().filter(part -> BankForms.type(part) == BankForm.Type.PORTFOLIO).toList(), SecurityImport.POSITIONS);
			List<TLObject> positions = parts.stream().flatMap(part -> BankRecords.positions(part).stream()).toList();
			for (String attribute : List.of(Portfolios.SECURITY, Portfolios.ISIN, Portfolios.WKN, Portfolios.QUANTITY, Portfolios.PRICE, "value", "cost")) {
				MetaElementUtil.preloadAttribute(context, positions, attribute);
			}
			for (TLObject part : parts) {
				LocalDate day = Days.of(part.tValueByName("to"));
				if (part.tValueByName(Payments.STATE) != recorded || day == null) {
					continue;
				}
				Set<TLObject> listed = new LinkedHashSet<>();
				for (TLObject position : BankRecords.positions(part)) {
					TLObject security = (TLObject) position.tValueByName(Portfolios.SECURITY);
					if (security == null || !own.contains(security)) {
						security = Portfolios.find(own, (String) position.tValueByName(Portfolios.ISIN), (String) position.tValueByName(Portfolios.WKN));
					}
					if (security != null) {
						listed.add(security);
						double quantity = Units.of(position.tValueByName(Portfolios.QUANTITY));
						points.computeIfAbsent(security, x -> new ArrayList<>()).add(new Point(day, quantity, number(position.tValueByName("cost"))));
						double price = position.tValueByName("value") instanceof Number value && !Units.isNone(quantity) ? value.doubleValue() / quantity
							: number(position.tValueByName(Portfolios.PRICE));
						if (!Double.isNaN(price)) {
							prices.computeIfAbsent(security, x -> new ArrayList<>()).add(new Price(day, price));
						}
					}
				}
				if (part.tValueByName("kind") instanceof TLClassifier kind && COMPLETE.contains(kind.getName())) {
					missing(own, listed).forEach(security -> points.computeIfAbsent(security, x -> new ArrayList<>()).add(new Point(day, 0, Double.NaN)));
				}
			}
		});
	}

	private static List<TLObject> missing(Collection<TLObject> all, Set<TLObject> listed) {
		return all.stream().filter(security -> !listed.contains(security)).toList();
	}

	private static double number(Object value) {
		return value instanceof Number number ? number.doubleValue() : Double.NaN;
	}

}
