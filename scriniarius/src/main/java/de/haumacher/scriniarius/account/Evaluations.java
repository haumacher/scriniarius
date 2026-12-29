/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.search.SetExpression;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.DossierYears.Entry;
import de.haumacher.scriniarius.account.DossierYears.Link;
import de.haumacher.scriniarius.account.Holdings.Holding;
import de.haumacher.scriniarius.account.YearlyGains.Position;
import de.haumacher.scriniarius.account.YearlyGains.Year;
import de.haumacher.scriniarius.filing.TypeQueries;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

/**
 * What the dossiers with all below them have cost in each year, and what the accounts with a balance have at the end of each. Nothing of it is stored.
 *
 * <p>
 * An account has a balance that runs on over the years if it is that of a bank, a loan or a security, or if a person has said so. All others start each year
 * from zero, also cash. {@link DossierYears} tells how these count. The interest of a loan counts on the account it is an expense of, also as long as it is
 * calculated only.
 * </p>
 *
 * <p>
 * What a missing statement leaves unexplained belongs to the evaluations that contain the account of the bank, and to no other: nobody knows what the money was
 * for, so it cannot be said of a dossier elsewhere that something is missing there. It is no part of any sum, for it may as well be a transfer.
 * </p>
 *
 * <p>
 * The cost: the dossiers of an area are read once after each commit, and the evaluation of a dossier once after each commit when it is asked for. The database selects
 * the postings of all accounts below, the payments linked with the dossiers below, and those of the invoices in them, in one query each for {@link #CHUNK} accounts or dossiers.
 * That is bounded by what is booked and linked below the dossier. Accounts with a balance are calculated one by one, as their own pages do.
 * </p>
 */
final class Evaluations {

	/** How many accounts or dossiers a query takes at once. */
	private static final int CHUNK = 500;

	private static final String DOCUMENT_TYPE = "scriniarius:Document";

	/** The dossiers of an area. */
	private record Tree(Map<TLObject, List<TLObject>> children, List<TLObject> loans) {
		// Pure value.
	}

	private record Cache(KnowledgeBase kb, long revision, Map<TLObject, Tree> trees, Map<TLObject, Evaluation> evaluations) {
		// Pure value.
	}

	private static volatile Cache _cache;

	/**
	 * What an account with a balance has at the end of a year.
	 *
	 * @param cents
	 *        <code>null</code> if it is not known.
	 * @param until
	 *        The last day that is known, if that is not the end of the year.
	 * @param value
	 *        For securities, the year as {@link YearlyGains} calculates it.
	 */
	record Stand(Long cents, LocalDate until, Year<TLObject> value) {
		// Pure value.
	}

	/**
	 * An account with a balance, or a portfolio with all its securities.
	 *
	 * @param dossier
	 *        The dossier of the account or the portfolio.
	 * @param years
	 *        The years from the first one it is known in. There is no entry for a year in which nothing is there any more from the beginning on.
	 */
	record Balance(TLObject dossier, String currency, boolean isPortfolio, Map<Integer, Stand> years) {
		// Pure value.
	}

	/** What the statements of an account leave unexplained. */
	record Gap(TLObject dossier, String currency, AccountSheet.Line line) {

		int year() {
			return Days.of(line.date()).getYear();
		}

		/** What is lacking, positive if the money has left the account. */
		long cents() {
			return -line.amount();
		}

	}

	/**
	 * The evaluation of a dossier.
	 *
	 * @param below
	 *        The dossiers directly below, by their names.
	 * @param known
	 *        The last day the statements tell of, <code>null</code> without any.
	 */
	record Evaluation(TLObject dossier, List<TLObject> below, DossierYears<TLObject, TLObject, AccountSheet.Line> totals, List<Balance> balances, List<Gap> gaps, LocalDate known) {

		/** Whether something below the dossier counts, and not only what is in itself. */
		boolean hasRowsBelow() {
			return totals.entries().anyMatch(entry -> entry.dossier() != dossier) || balances.stream().anyMatch(balance -> balance.dossier() != dossier)
				|| gaps.stream().anyMatch(gap -> gap.dossier() != dossier);
		}

		/** The years something is known of, the last one first. */
		List<Integer> years() {
			TreeMap<Integer, Boolean> found = new TreeMap<>();
			totals.entries().forEach(entry -> found.put(Integer.valueOf(entry.day().getYear()), Boolean.TRUE));
			balances.forEach(balance -> balance.years().keySet().forEach(year -> found.put(year, Boolean.TRUE)));
			gaps.forEach(gap -> found.put(Integer.valueOf(gap.year()), Boolean.TRUE));
			List<Integer> result = new ArrayList<>();
			if (!found.isEmpty()) {
				for (int year = found.lastKey().intValue(); year >= found.firstKey().intValue(); year--) {
					result.add(Integer.valueOf(year));
				}
			}
			return result;
		}

		/**
		 * The last day a year is known until, <code>null</code> for a whole one.
		 *
		 * <p>
		 * The statements tell it, or a later booking. What is kept by hand is taken for complete once the year is over.
		 * In a year that began after the last known day, only such balances run on, so no day is told.
		 * </p>
		 */
		LocalDate until(int year, LocalDate today) {
			LocalDate end = LocalDate.of(year, 12, 31);
			if (known == null ? year < today.getYear() : reaches(known, end)) {
				return null;
			}
			LocalDate last = totals.entries().map(Entry::day).filter(day -> day.getYear() == year).max(Comparator.naturalOrder()).orElse(null);
			LocalDate result = last == null || known != null && known.isAfter(last) ? known : last;
			return result != null && result.getYear() == year && result.isBefore(end) ? result : null;
		}

	}

	private Evaluations() {
		// Static utility.
	}

	/** Whether the account has a balance that runs on over the years. The others show each year from zero. */
	static boolean hasBalance(TLObject dossier) {
		TLObject account = Payments.accountOf(dossier);
		return account != null && (Boolean.TRUE.equals(account.tValueByName(Loans.HAS_BALANCE)) || account.tValueByName(BankRecords.IBAN) != null || Portfolios.isSecurity(account)
			|| Loans.isLoan(dossier));
	}

	/** Whether a day that is known tells all until the given one: nothing is booked on a weekend. */
	private static boolean reaches(LocalDate known, LocalDate day) {
		return !BankDays.onOrAfter(known.plusDays(1)).minusDays(1).isBefore(day);
	}

	/** The evaluation of the dossier. It is calculated once after each commit. In an area without accounts, there is nothing to calculate, for each payment is booked on one. */
	static Evaluation of(TLObject dossier) {
		if (Contracts.area(dossier).tReferers(Payments.accountArea()).isEmpty()) {
			return new Evaluation(dossier, List.of(), new DossierYears<>(List.of(), List.of(), Set.of(), each -> each), List.of(), List.of(), null);
		}
		Cache cache = cache();
		if (cache == null) {
			return calculate(dossier, tree(Contracts.area(dossier)), true);
		}
		Evaluation result = cache.evaluations().get(dossier);
		if (result == null) {
			TLObject area = Contracts.area(dossier);
			Tree tree = cache.trees().get(area);
			if (tree == null) {
				tree = tree(area);
				cache.trees().put(area, tree);
			}
			result = calculate(dossier, tree, false);
			cache.evaluations().put(dossier, result);
		}
		return result;
	}

	/** <code>null</code> within a transaction that has changed something. */
	private static Cache cache() {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return null;
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Cache cache = _cache;
		if (cache == null || cache.kb() != kb || cache.revision() != revision) {
			cache = new Cache(kb, revision, new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
			_cache = cache;
		}
		return cache;
	}

	private static Tree tree(TLObject area) {
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> dossiers = Payments.objects(area.tReferers(Payments.part("scriniarius:Dossier", Payments.AREA)));
			MetaElementUtil.preloadAttribute(context, dossiers, Portfolios.PARENT);
			MetaElementUtil.preloadAttribute(context, dossiers, Portfolios.NAME);
			preloadContracts(context, dossiers);
			Map<TLObject, List<TLObject>> children = new HashMap<>();
			for (TLObject dossier : dossiers) {
				TLObject parent = (TLObject) dossier.tValueByName(Portfolios.PARENT);
				if (parent != null) {
					children.computeIfAbsent(parent, x -> new ArrayList<>()).add(dossier);
				}
			}
			children.values().forEach(some -> some.sort(Comparator.comparing((TLObject dossier) -> String.valueOf(dossier.tValueByName(Portfolios.NAME)), String.CASE_INSENSITIVE_ORDER)
				.thenComparing(TLObject::tIdLocal)));
			return new Tree(children, dossiers.stream().filter(Loans::isLoan).toList());
		}
	}

	/** Loads what {@link Loans#isLoan} asks for. */
	private static void preloadContracts(PreloadContext context, List<TLObject> dossiers) {
		MetaElementUtil.preloadAttribute(context, dossiers, Contracts.CONTRACT);
		List<TLObject> contracts = dossiers.stream().map(Contracts::contract).filter(Objects::nonNull).toList();
		MetaElementUtil.preloadAttribute(context, contracts, Loans.REMAINING_DEBT);
		MetaElementUtil.preloadAttribute(context, contracts, Loans.DEBT_DAY);
	}

	/** A dossier below the evaluated one, or itself. */
	private record Place(TLObject dossier, TLObject row, int depth, int number) {
		// Pure value.
	}

	private static Evaluation calculate(TLObject dossier, Tree tree, boolean uncommitted) {
		Map<TLObject, Place> places = new LinkedHashMap<>();
		addPlaces(places, dossier, dossier, 0, tree);
		List<TLObject> below = tree.children().getOrDefault(dossier, List.of());
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> dossiers = List.copyOf(places.keySet());
			for (String attribute : List.of(Payments.ACCOUNT, Portfolios.PORTFOLIO)) {
				MetaElementUtil.preloadAttribute(context, dossiers, attribute);
			}
			preloadContracts(context, dossiers);
			List<TLObject> accounts = dossiers.stream().map(Payments::accountOf).filter(Objects::nonNull).toList();
			for (String attribute : List.of(Payments.CURRENCY, Loans.HAS_BALANCE, BankRecords.IBAN, Portfolios.ISIN, Portfolios.WKN)) {
				MetaElementUtil.preloadAttribute(context, accounts, attribute);
			}
			Map<TLObject, TLObject> yearly = new LinkedHashMap<>();
			Map<TLObject, TLObject> running = new LinkedHashMap<>();
			for (TLObject each : dossiers) {
				if (Payments.accountOf(each) != null) {
					(hasBalance(each) ? running : yearly).put(Payments.accountOf(each), each);
				}
			}
			List<Entry<TLObject, TLObject, AccountSheet.Line>> booked = new ArrayList<>(booked(context, yearly, uncommitted));
			booked.addAll(interest(yearly, booked, tree.loans()));
			Set<TLObject> counted = new HashSet<>();
			booked.forEach(entry -> counted.add(entry.payment()));
			Set<TLObject> settled = new HashSet<>();
			List<Link<TLObject, TLObject>> links = links(context, places, linked(dossiers, uncommitted).stream().filter(payment -> !counted.contains(payment)).toList(), running.keySet(), settled);
			DossierYears<TLObject, TLObject, AccountSheet.Line> totals = new DossierYears<>(booked, links, settled, each -> places.get(each).row());

			List<Balance> balances = new ArrayList<>();
			List<Gap> gaps = new ArrayList<>();
			LocalDate today = Days.of(new Date());
			running.forEach((account, each) -> {
				if (!Portfolios.isSecurity(account)) {
					balances.add(balance(context, account, each, today, gaps));
				}
			});
			balances.addAll(securities(running, places, dossier, today));
			balances.sort(Comparator.comparing(balance -> Integer.valueOf(places.get(balance.dossier()).number())));
			return new Evaluation(dossier, below, totals, balances.stream().filter(Evaluations::isWorthShowing).toList(), gaps, known(context, Contracts.area(dossier), totals));
		}
	}

	private static void addPlaces(Map<TLObject, Place> places, TLObject dossier, TLObject row, int depth, Tree tree) {
		if (places.putIfAbsent(dossier, new Place(dossier, row, depth, places.size())) == null) {
			for (TLObject child : tree.children().getOrDefault(dossier, List.of())) {
				addPlaces(places, child, depth == 0 ? child : row, depth + 1, tree);
			}
		}
	}

	/** An account nothing was ever booked on says nothing. */
	private static boolean isWorthShowing(Balance balance) {
		return balance.years().values().stream().anyMatch(stand -> stand.cents() == null || stand.cents().longValue() != 0);
	}

	/** What is booked on the accounts, which are given with their dossiers. */
	private static List<Entry<TLObject, TLObject, AccountSheet.Line>> booked(PreloadContext context, Map<TLObject, TLObject> accounts, boolean uncommitted) {
		Collection<TLObject> found = uncommitted ? accounts.keySet().stream().flatMap(account -> Payments.ofAccount(account).stream()).toList()
			: search(accounts.keySet(), some -> intersection(TypeQueries.allOfType(type("scriniarius:Posting")), TypeQueries.sourcesOf(Payments.postingAccount(), TypeQueries.only(type("scriniarius:Account"), some))));
		List<TLObject> postings = List.copyOf(found);
		MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
		MetaElementUtil.preloadAttribute(context, postings, Payments.ACCOUNT);
		MetaElementUtil.preloadAttribute(context, postings, Payments.AMOUNT);
		List<TLObject> payments = postings.stream().map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList();
		MetaElementUtil.preloadAttribute(context, payments, Payments.DATE);
		// Looked up once: there may be tens of thousands of postings.
		TLReference accountPart = Payments.postingAccount();
		TLStructuredTypePart datePart = type("scriniarius:Payment").getPartOrFail(Payments.DATE);
		Map<TLObject, String> currencies = new HashMap<>();
		accounts.keySet().forEach(account -> currencies.put(account, currency(account)));
		Map<TLObject, LocalDate> days = new HashMap<>();
		List<Entry<TLObject, TLObject, AccountSheet.Line>> result = new ArrayList<>(postings.size());
		for (TLObject posting : postings) {
			TLObject payment = posting.tContainer();
			LocalDate day = payment == null ? null : days.computeIfAbsent(payment, x -> Days.of(x.tValue(datePart)));
			if (day != null) {
				TLObject account = (TLObject) posting.tValue(accountPart);
				result.add(Entry.booked(accounts.get(account), currencies.get(account), payment, day, Cents.ofPosting(posting)));
			}
		}
		return result;
	}

	/** The interest of the loans that is an expense on one of the accounts and not booked yet. */
	private static List<Entry<TLObject, TLObject, AccountSheet.Line>> interest(Map<TLObject, TLObject> accounts, List<Entry<TLObject, TLObject, AccountSheet.Line>> booked,
			List<TLObject> loans) {
		List<Entry<TLObject, TLObject, AccountSheet.Line>> result = new ArrayList<>();
		for (TLObject loan : loans) {
			TLObject dossier = Loans.interestDossier(loan);
			TLObject account = dossier == null ? null : Payments.accountOf(dossier);
			if (accounts.containsKey(account)) {
				List<TLObject> payments = booked.stream().filter(entry -> entry.dossier() == dossier).map(Entry::payment).toList();
				for (LoanSheet.Change change : Loans.notBooked(loan, payments)) {
					if (change.kind() == LoanSheet.Kind.INTEREST) {
						AccountSheet.Line line = new AccountSheet.Line(null, Days.stored(change.day()), AccountSheet.Kind.INTEREST, change.from(), change.day(), change.cents(), 0, false, loan);
						result.add(Entry.calculated(dossier, currency(account), line, change.day(), change.cents()));
					}
				}
			}
		}
		return result;
	}

	/** The payments that are in one of the dossiers, or whose invoice is. */
	static Collection<TLObject> linked(Collection<TLObject> dossiers) {
		return linked(dossiers, cache() == null);
	}

	private static Collection<TLObject> linked(Collection<TLObject> dossiers, boolean uncommitted) {
		TLReference documents = Payments.part(DOCUMENT_TYPE, Payments.DOSSIERS);
		TLReference payments = Payments.part("scriniarius:Payment", Payments.DOSSIERS);
		if (uncommitted) {
			Set<TLObject> result = new LinkedHashSet<>();
			for (TLObject dossier : dossiers) {
				result.addAll(Payments.inDossier(dossier));
				Payments.referers(dossier, documents).forEach(document -> result.addAll(Payments.ofInvoice(document)));
			}
			return result;
		}
		SetExpression all = TypeQueries.allOfType(type("scriniarius:Payment"));
		Collection<TLObject> result = search(dossiers, some -> intersection(all, TypeQueries.sourcesOf(payments, TypeQueries.only(type("scriniarius:Dossier"), some))));
		result.addAll(search(dossiers, some -> intersection(all, TypeQueries.sourcesOf(Payments.invoicePart(),
			intersection(TypeQueries.allOfType(type(DOCUMENT_TYPE)), TypeQueries.sourcesOf(documents, TypeQueries.only(type("scriniarius:Dossier"), some)))))));
		return result;
	}

	/** Asks the database for {@link #CHUNK} objects at a time. */
	private static Collection<TLObject> search(Collection<TLObject> targets, Function<List<TLObject>, SetExpression> query) {
		List<TLObject> all = List.copyOf(targets);
		Set<TLObject> result = new LinkedHashSet<>();
		for (int start = 0; start < all.size(); start += CHUNK) {
			PersistencyLayer.getKnowledgeBase().search(queryResolved(query.apply(all.subList(start, Math.min(start + CHUNK, all.size()))), TLObject.class))
				.stream().filter(TLObject::tValid).forEach(result::add);
		}
		return result;
	}

	/**
	 * The dossiers the payments are linked with.
	 *
	 * @param running
	 *        The accounts with a balance.
	 * @param settled
	 *        Gets the payments that are assigned to one of these.
	 */
	private static List<Link<TLObject, TLObject>> links(PreloadContext context, Map<TLObject, Place> places, List<TLObject> payments, Set<TLObject> running, Set<TLObject> settled) {
		for (String attribute : List.of(Payments.DATE, Payments.DOSSIERS, Payments.INVOICE)) {
			MetaElementUtil.preloadAttribute(context, payments, attribute);
		}
		MetaElementUtil.preloadAttribute(context, payments.stream().map(Evaluations::invoice).filter(Objects::nonNull).distinct().toList(), Payments.DOSSIERS);
		preloadPostings(context, payments, Payments.AMOUNT);
		List<Link<TLObject, TLObject>> result = new ArrayList<>();
		for (TLObject payment : payments) {
			List<TLObject> postings = Payments.postings(payment);
			LocalDate day = Days.of(payment.tValueByName(Payments.DATE));
			if (day == null || postings.isEmpty()) {
				continue;
			}
			if (postings.stream().anyMatch(posting -> Payments.isAssigned(posting) && running.contains(Payments.account(posting)))) {
				settled.add(payment);
				continue;
			}
			String currency = currency(Payments.account(postings.get(0)));
			long total = Payments.total(payment);
			TLObject invoice = invoice(payment);
			addLinks(result, places, Payments.objects(payment.tValueByName(Payments.DOSSIERS)), payment, true, currency, day, total);
			addLinks(result, places, invoice == null ? List.of() : Payments.objects(invoice.tValueByName(Payments.DOSSIERS)), payment, false, currency, day, total);
		}
		return result;
	}

	private static void addLinks(List<Link<TLObject, TLObject>> links, Map<TLObject, Place> places, List<TLObject> dossiers, TLObject payment, boolean isDirect, String currency, LocalDate day,
			long total) {
		dossiers.stream().map(places::get).filter(Objects::nonNull).sorted(Comparator.comparing(Place::number))
			.forEach(place -> links.add(new Link<>(place.dossier(), currency, payment, isDirect, place.depth(), day, total)));
	}

	private static TLObject invoice(TLObject payment) {
		return (TLObject) payment.tValueByName(Payments.INVOICE);
	}

	/** Loads the postings of the payments with their accounts, whether they are assigned, and the given attributes. */
	private static void preloadPostings(PreloadContext context, List<TLObject> payments, String... attributes) {
		MetaElementUtil.preloadAttribute(context, payments, Payments.POSTINGS);
		List<TLObject> postings = payments.stream().flatMap(payment -> Payments.postings(payment).stream()).toList();
		MetaElementUtil.preloadAttribute(context, postings, Payments.ACCOUNT);
		MetaElementUtil.preloadAttribute(context, postings, Payments.ASSIGNED);
		for (String attribute : attributes) {
			MetaElementUtil.preloadAttribute(context, postings, attribute);
		}
	}

	private static Balance balance(PreloadContext context, TLObject account, TLObject dossier, LocalDate today, List<Gap> gaps) {
		Map<Integer, Stand> years = new TreeMap<>();
		if (Loans.isLoan(dossier)) {
			LoanSheet<TLObject> sheet = Loans.sheet(dossier);
			addYears(years, Loans.debtDay(dossier).getYear(), sheet.until(), today, day -> -sheet.debt(day));
			return new Balance(dossier, currency(account), false, years);
		}
		List<AccountSheet.Line> lines = AccountFunctions.lines(context, account).stream().filter(line -> line.date() != null).toList();
		lines.stream().filter(line -> (line.kind() == AccountSheet.Kind.MISSING || line.kind() == AccountSheet.Kind.DIFFERS) && line.amount() != 0)
			.forEach(line -> gaps.add(new Gap(dossier, currency(account), line)));
		if (!lines.isEmpty()) {
			CoveredDays covered = Loans.covered(context, account);
			LocalDate last = lines.stream().map(line -> Days.of(line.date())).max(Comparator.naturalOrder()).get();
			LocalDate known = covered.isEmpty() ? null : last.isAfter(covered.last()) ? last : covered.last();
			int first = lines.stream().mapToInt(line -> Days.of(line.date()).getYear()).min().getAsInt();
			addYears(years, first, known, last.isAfter(today) ? last : today, day -> balance(lines, day));
			int end = known == null ? last.getYear() : known.getYear();
			if (balance(lines, LocalDate.MAX).longValue() == 0) {
				// Nothing is left that could run on.
				years.keySet().removeIf(year -> year.intValue() > end);
			}
		}
		return new Balance(dossier, currency(account), false, years);
	}

	/**
	 * The balance at the end of each year.
	 *
	 * @param known
	 *        The last day that is known, <code>null</code> if everything is.
	 */
	private static void addYears(Map<Integer, Stand> years, int first, LocalDate known, LocalDate today, Function<LocalDate, Long> balance) {
		int last = known == null ? today.getYear() : Math.max(known.getYear(), today.getYear() - 1);
		for (int year = first; year <= last; year++) {
			LocalDate end = LocalDate.of(year, 12, 31);
			boolean isWhole = known == null || reaches(known, end);
			years.put(Integer.valueOf(year), isWhole ? new Stand(balance.apply(end), null, null)
				: known.getYear() == year ? new Stand(balance.apply(known), known, null) : new Stand(null, null, null));
		}
	}

	private static Long balance(List<AccountSheet.Line> lines, LocalDate day) {
		long result = 0;
		for (AccountSheet.Line line : lines) {
			if (line.isCounted() && !Days.of(line.date()).isAfter(day)) {
				result = line.balance();
			}
		}
		return Long.valueOf(result);
	}

	/** The securities. Those of a portfolio below the evaluated dossier are one number: that dossier is what tells about each. */
	private static List<Balance> securities(Map<TLObject, TLObject> running, Map<TLObject, Place> places, TLObject dossier, LocalDate today) {
		Map<TLObject, Map<TLObject, Position<TLObject>>> positions = new LinkedHashMap<>();
		running.forEach((account, own) -> {
			Holding holding = Portfolios.isSecurity(account) ? Holdings.of(account) : null;
			if (holding != null) {
				TLObject portfolio = Portfolios.above(own);
				boolean isSingle = portfolio == null || portfolio == dossier || !places.containsKey(portfolio);
				positions.computeIfAbsent(isSingle ? own : portfolio, x -> new LinkedHashMap<>()).put(account, holding.position());
			}
		});
		List<Balance> result = new ArrayList<>();
		positions.forEach((own, some) -> {
			Map<Integer, Stand> years = new TreeMap<>();
			YearlyGains.years(some, today).forEach(year -> years.put(Integer.valueOf(year.year()), new Stand(year.end(), year.until(), year)));
			result.add(new Balance(own, Portfolios.CURRENCY, Portfolios.portfolio(own) != null, years));
		});
		return result;
	}

	/**
	 * The last day the statements tell of: of the accounts the payments of the last year came from or went to, or of all accounts of the area if there is none. Of several,
	 * the last one counts, for one that is no longer used has no further statements.
	 */
	private static LocalDate known(PreloadContext context, TLObject area, DossierYears<TLObject, TLObject, AccountSheet.Line> totals) {
		int last = totals.entries().filter(entry -> !entry.isCalculated()).mapToInt(entry -> entry.day().getYear()).max().orElse(0);
		List<TLObject> payments = totals.entries().filter(entry -> !entry.isCalculated() && entry.day().getYear() == last).map(Entry::payment).distinct().toList();
		preloadPostings(context, payments);
		Set<TLObject> sources = new LinkedHashSet<>();
		payments.forEach(payment -> Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting)).map(Payments::account).filter(Objects::nonNull).forEach(sources::add));
		LocalDate result = known(context, sources);
		return result != null ? result : known(context, Payments.objects(area.tReferers(Payments.accountArea())));
	}

	private static LocalDate known(PreloadContext context, Collection<TLObject> accounts) {
		return accounts.stream().map(account -> Loans.covered(context, account)).filter(days -> !days.isEmpty()).map(CoveredDays::last).max(Comparator.naturalOrder()).orElse(null);
	}

	private static String currency(TLObject account) {
		return account == null || account.tValueByName(Payments.CURRENCY) == null ? "" : account.tValueByName(Payments.CURRENCY).toString();
	}

	private static TLClass type(String name) {
		return (TLClass) TLModelUtil.findType(name);
	}

}
