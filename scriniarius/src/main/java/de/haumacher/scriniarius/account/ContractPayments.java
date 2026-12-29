/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.ExpectedPayments.Day;
import de.haumacher.scriniarius.account.ExpectedPayments.Difference;
import de.haumacher.scriniarius.account.ExpectedPayments.Payment;
import de.haumacher.scriniarius.account.ExpectedPayments.Result;
import de.haumacher.scriniarius.filing.MarkFunctions;

/**
 * Compares the contracts of an area with what is booked on their accounts and with the statements of the banks, see
 * {@link ExpectedPayments}.
 *
 * <p>
 * Whether a payment did not come is told by the statements of the account the contract was last paid from. If it never was,
 * all accounts of the area that have statements have to tell so. An open payment that names the partner, or the number if there
 * is no partner, may be the missing one: then it is not said to have failed.
 * </p>
 *
 * <p>
 * The cost: the page of a contract reads its account as a whole, as the list of its payments does. For all contracts of an area
 * ({@link #ofArea}, {@link #differing}), the number of queries does not depend on how many there are, and the database selects the payments of
 * the last time only, see {@link #compareArea}, and that is done once after each commit.
 * </p>
 */
final class ContractPayments {

	/**
	 * What is to be shown of a contract among the dates of its area.
	 *
	 * @param failed
	 *        The payments that did not come, as long as they could still be made up for.
	 * @param next
	 *        The payment that is expected next, <code>null</code> if there is none.
	 */
	record Ahead(TLObject dossier, List<Day<TLObject>> failed, Day<TLObject> next) {

		/** The day by which the contract stands among the dates. */
		LocalDate day() {
			return (failed.isEmpty() ? next : failed.get(0)).due().day();
		}

	}

	/** An open payment with what tells who it is to. */
	private record Open(TLObject payment, LocalDate day, List<String> payee, boolean isCut) {

		static Open of(TLObject payment) {
			String payee = (String) payment.tValueByName(BankRecords.PAYEE);
			return new Open(payment, Days.of(payment.tValueByName(Payments.DATE)), PayeeNames.words(payee), PayeeNames.mayBeCut(payee));
		}

	}

	private final LocalDate _today;

	private final Map<TLObject, CoveredDays> _covered = new LinkedHashMap<>();

	private final List<Open> _open;

	private ContractPayments(PreloadContext context, TLObject area, LocalDate today) {
		_today = today;
		List<TLObject> accounts = List.copyOf(area.tReferers(Payments.accountArea()));
		MetaElementUtil.reversePreloadAttribute(context, accounts, BankRecords.bookedOnPart());
		Map<TLObject, List<TLObject>> documents = new LinkedHashMap<>();
		accounts.forEach(account -> documents.put(account, BankRecords.bookedOn(account)));
		AccountSheet.preload(context, documents.values().stream().flatMap(List::stream).toList());
		documents.forEach((account, parts) -> {
			CoveredDays days = AccountSheet.covered(parts);
			if (!days.isEmpty()) {
				_covered.put(account, days);
			}
		});
		List<TLObject> open = Payments.allOpen();
		MetaElementUtil.preloadAttribute(context, open, Payments.AREA);
		open = open.stream().filter(payment -> payment.tValueByName(Payments.AREA) == area).toList();
		PaymentMarks.preload(context, open);
		// Money that came in, e.g. a refund, is not what is missing.
		_open = open.stream().filter(payment -> Payments.open(payment) > 0).map(Open::of).toList();
	}

	/** The days of the contract of the dossier, with all that is booked on it. */
	static Result<TLObject> of(TLObject dossier, LocalDate today) {
		TLObject account = Payments.accountOf(dossier);
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> postings = account == null ? List.of() : Payments.ofAccount(account);
			MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
			List<TLObject> payments = postings.stream().map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList();
			preload(context, payments);
			return new ContractPayments(context, Contracts.area(dossier), today).compare(dossier, payments);
		}
	}

	/** The payments on the account of a contract that are not what it expects, those with an invoice left out. All that is booked there is read. */
	static List<TLObject> notAsPlanned(TLObject dossier) {
		TLObject account = Payments.accountOf(dossier);
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> postings = Payments.ofAccount(account);
			MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
			List<TLObject> payments = postings.stream().map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList();
			preload(context, payments);
			Result<TLObject> result = ExpectedPayments.compare(Loans.plan(dossier),
				paid(payments, account), List.of(), List.of(), Days.of(new Date()));
			return Stream.concat(result.differing().stream().map(Difference::payment), result.further().stream())
				.filter(payment -> payment.tValueByName(Payments.INVOICE) == null).toList();
		}
	}

	/** Loads at once what {@link #paid(TLObject, TLObject)} asks for. */
	static void preload(PreloadContext context, List<TLObject> payments) {
		for (String attribute : List.of(Payments.DATE, Payments.POSTINGS, Payments.INVOICE)) {
			MetaElementUtil.preloadAttribute(context, payments, attribute);
		}
		List<TLObject> postings = payments.stream().flatMap(payment -> Payments.postings(payment).stream()).toList();
		for (String attribute : List.of(Payments.ACCOUNT, Payments.AMOUNT, Payments.ASSIGNED)) {
			MetaElementUtil.preloadAttribute(context, postings, attribute);
		}
	}

	/**
	 * What a contract of an area was compared to.
	 *
	 * @param known
	 *        The last day known of any account of the area.
	 * @param lateMonths
	 *        How many months a payment may be late.
	 */
	private record Compared(TLObject dossier, Result<TLObject> result, LocalDate known, int lateMonths) {
		// Pure value.
	}

	/** What was compared since the last commit, by area. */
	private static volatile Found _found;

	private record Found(KnowledgeBase kb, long revision, LocalDate today, Map<TLObject, List<Compared>> byArea) {
		// Pure value.
	}

	/**
	 * What is ahead of the contracts of an area, those with a failed payment first, and then by the day.
	 *
	 * <p>
	 * What did not come is shown as long as a later payment may be for it, counted from the last day any statement of the area
	 * covers.
	 * </p>
	 */
	static List<Ahead> ofArea(TLObject area, LocalDate today) {
		List<Ahead> result = new ArrayList<>();
		for (Compared compared : compared(area, today)) {
			LocalDate since = compared.known().minusMonths(compared.lateMonths());
			List<Day<TLObject>> failed = compared.result().failed().stream().filter(day -> day.due().day().isAfter(since)).toList();
			Day<TLObject> next = compared.result().next();
			if (next != null || !failed.isEmpty()) {
				result.add(new Ahead(compared.dossier(), failed, next));
			}
		}
		result.sort(Comparator.comparing((Ahead ahead) -> Boolean.valueOf(ahead.failed().isEmpty())).thenComparing(Ahead::day)
			.thenComparing(ahead -> String.valueOf(ahead.dossier().tValueByName("name"))));
		return result;
	}

	/**
	 * The contracts of an area that were paid with another amount than they expect, each with the first of these payments that
	 * nobody has said to be a single one ({@link Payments#ONLY_ONCE}).
	 *
	 * <p>
	 * It is the first one, since a new amount holds from its day on: whoever says so has answered for all that follow with the
	 * same amount. What is older than twice the time a payment may be late, half a year with monthly payments, is history: the
	 * page of the contract shows it, and nobody is asked.
	 * </p>
	 *
	 * <p>
	 * A payment that belongs to no day of the plan is not asked about. An additional payment, a fee or money that came back
	 * changes nothing about what is to be paid next. If it came instead of what was due, that day is shown as not paid.
	 * </p>
	 */
	static Map<TLObject, Difference<TLObject>> differing(TLObject area, LocalDate today) {
		Map<TLObject, Difference<TLObject>> result = new LinkedHashMap<>();
		for (Compared compared : compared(area, today)) {
			LocalDate since = compared.known().minusMonths(2L * compared.lateMonths());
			compared.result().differing().stream().filter(difference -> difference.due().day().isAfter(since))
				.filter(difference -> !isOnlyOnce(difference.payment(), compared.dossier())).findFirst()
				.ifPresent(difference -> result.put(compared.dossier(), difference));
		}
		return result;
	}

	static boolean isOnlyOnce(TLObject payment, TLObject dossier) {
		return Payments.objects(payment.tValueByName(Payments.ONLY_ONCE)).contains(dossier);
	}

	/** The contracts are compared once after each commit, for all users. */
	private static List<Compared> compared(TLObject area, LocalDate today) {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return compareArea(area, today);
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Found found = _found;
		if (found == null || found.kb() != kb || found.revision() != revision || !found.today().equals(today)) {
			found = new Found(kb, revision, today, new ConcurrentHashMap<>());
			_found = found;
		}
		List<Compared> result = found.byArea().get(area);
		if (result == null) {
			result = compareArea(area, today);
			found.byArea().put(area, result);
		}
		return result;
	}

	/**
	 * Compares all contracts of an area that have not ended long ago, with the payments of the last time.
	 *
	 * <p>
	 * Only the payments of the time before the last known day are needed: three times as long as a payment may be late. Those of
	 * contracts with the same interval are read at once. Of contracts without any payment in that time, all are read, also at
	 * once: they may be paid no more, or have just begun.
	 * </p>
	 */
	private static List<Compared> compareArea(TLObject area, LocalDate today) {
		List<Compared> result = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> dossiers = contracts(context, area);
			if (dossiers.isEmpty()) {
				return result;
			}
			ContractPayments payments = new ContractPayments(context, area, today);
			LocalDate known = payments._covered.values().stream().map(CoveredDays::last).map(day -> day.isBefore(today) ? day : today).max(Comparator.naturalOrder()).orElse(today);
			Map<Integer, List<TLObject>> byMonths = dossiers.stream().filter(dossier -> !isOver(dossier, known))
				.collect(Collectors.groupingBy(ContractPayments::lateMonths, LinkedHashMap::new, Collectors.toList()));
			byMonths.forEach((months, group) -> payments.compareAll(context, result, group, known, months.intValue()));
		}
		return result;
	}

	/**
	 * A bill that deducts what was paid in advance on a contract.
	 *
	 * @param cents
	 *        What it deducts.
	 */
	record Bill(TLObject document, TLObject dossier, AdvancePayments.Period period, long cents) {
		// Pure value.
	}

	/**
	 * What was paid in advance according to the account of the contract.
	 *
	 * @param isKnown
	 *        Whether statements tell of all payments of the period.
	 */
	record Advance(Bill bill, long paid, boolean isKnown) {

		boolean agrees() {
			return paid == bill.cents();
		}

	}

	/**
	 * Compares bills with what was paid on their contracts, all of one area.
	 *
	 * <p>
	 * The payments of all these contracts are read at once, and only those since a year before the first period: a payment may be
	 * that late.
	 * </p>
	 */
	static List<Advance> advances(TLObject area, Collection<Bill> bills, LocalDate today) {
		if (bills.isEmpty()) {
			return List.of();
		}
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> dossiers = bills.stream().map(Bill::dossier).distinct().toList();
			preloadPlans(context, dossiers);
			ContractPayments payments = new ContractPayments(context, area, today);
			LocalDate since = bills.stream().map(bill -> bill.period().first()).min(Comparator.naturalOrder()).orElseThrow().minusYears(1);
			List<TLObject> accounts = dossiers.stream().map(Payments::accountOf).toList();
			Map<TLObject, List<TLObject>> booked = byAccount(context, accounts, Payments.since(accounts, since));
			List<Advance> result = new ArrayList<>();
			for (Bill bill : bills) {
				TLObject account = Payments.accountOf(bill.dossier());
				List<TLObject> own = booked.getOrDefault(account, List.of());
				long paid = AdvancePayments.paid(payments.compare(bill.dossier(), own), paid(own, account), bill.period(), bill.cents());
				Collection<CoveredDays> known = payments.known(own, account);
				LocalDate last = BankDays.plus(bill.period().last(), ExpectedPayments.LATE_BANK_DAYS);
				result.add(new Advance(bill, paid, !known.isEmpty() && known.stream().allMatch(days -> days.covers(BankDays.onOrAfter(bill.period().first()), last))));
			}
			return result;
		}
	}

	/** The dossiers of the area that are a contract. */
	static List<TLObject> contracts(PreloadContext context, TLObject area) {
		List<TLObject> all = Payments.objects(area.tReferers((TLReference) TLModelUtil.resolveQualifiedName("scriniarius:Dossier#area")));
		MetaElementUtil.preloadAttribute(context, all, Contracts.CONTRACT);
		List<TLObject> dossiers = all.stream().filter(dossier -> Contracts.contract(dossier) != null).toList();
		MetaElementUtil.preloadAttribute(context, dossiers, Payments.ACCOUNT);
		List<TLObject> contracts = dossiers.stream().map(Contracts::contract).toList();
		for (String attribute : List.of(Contracts.PARTNER, Contracts.NUMBER)) {
			MetaElementUtil.preloadAttribute(context, contracts, attribute);
		}
		preloadPlans(context, dossiers);
		MetaElementUtil.preloadAttribute(context, contracts.stream().map(Contracts::partner).filter(Objects::nonNull).distinct().toList(), "otherNames");
		return dossiers;
	}

	/** Loads at once what {@link Contracts#plan} asks for. */
	static void preloadPlans(PreloadContext context, Collection<TLObject> dossiers) {
		List<TLObject> contracts = dossiers.stream().map(Contracts::contract).toList();
		for (String attribute : List.of(Contracts.END, Contracts.STEPS)) {
			MetaElementUtil.preloadAttribute(context, contracts, attribute);
		}
		List<TLObject> steps = contracts.stream().flatMap(contract -> Contracts.steps(contract).stream()).toList();
		for (String attribute : List.of(Contracts.FROM, Contracts.AMOUNT, Contracts.INTERVAL)) {
			MetaElementUtil.preloadAttribute(context, steps, attribute);
		}
	}

	/** Whether the contract has ended so long ago that nothing of it is of interest. */
	private static boolean isOver(TLObject dossier, LocalDate known) {
		LocalDate end = Contracts.plan(Contracts.contract(dossier)).end();
		return end != null && end.isBefore(known.minusMonths(lateMonths(dossier)));
	}

	/** How many months a payment may be late: {@link ExpectedPayments}. */
	private static int lateMonths(TLObject dossier) {
		return ExpectedPayments.lateMonths(Contracts.plan(Contracts.contract(dossier)));
	}

	private void compareAll(PreloadContext context, List<Compared> result, List<TLObject> dossiers, LocalDate known, int months) {
		List<TLObject> accounts = dossiers.stream().map(Payments::accountOf).toList();
		Map<TLObject, List<TLObject>> payments = byAccount(context, accounts, Payments.since(accounts, known.minusMonths(3L * months)));

		List<TLObject> silent = accounts.stream().filter(account -> !payments.containsKey(account)).toList();
		MetaElementUtil.reversePreloadAttribute(context, silent, Payments.postingAccount());
		List<TLObject> postings = silent.stream().flatMap(account -> Payments.ofAccount(account).stream()).toList();
		MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
		payments.putAll(byAccount(context, silent, postings.stream().map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList()));

		for (TLObject dossier : dossiers) {
			result.add(new Compared(dossier, compare(dossier, payments.getOrDefault(Payments.accountOf(dossier), List.of())), known, months));
		}
	}

	private static Map<TLObject, List<TLObject>> byAccount(PreloadContext context, List<TLObject> accounts, List<TLObject> payments) {
		preload(context, payments);
		Set<TLObject> wanted = new HashSet<>(accounts);
		Map<TLObject, List<TLObject>> result = new LinkedHashMap<>();
		for (TLObject payment : payments) {
			Payments.postings(payment).stream().map(Payments::account).filter(wanted::contains).distinct()
				.forEach(account -> result.computeIfAbsent(account, x -> new ArrayList<>()).add(payment));
		}
		return result;
	}

	private Result<TLObject> compare(TLObject dossier, List<TLObject> payments) {
		TLObject contract = Contracts.contract(dossier);
		TLObject account = Payments.accountOf(dossier);
		return ExpectedPayments.compare(Loans.plan(dossier), paid(payments, account), open(contract, account), known(payments, account), _today);
	}

	/** What was paid on the account of a contract. The interest of a loan is booked there, but nobody has paid it. */
	private static List<Payment<TLObject>> paid(List<TLObject> payments, TLObject account) {
		return payments.stream().filter(payment -> !Loans.isInterest(payment)).map(payment -> paid(payment, account)).toList();
	}

	/** What was paid with the payment on the account of a contract. */
	static Payment<TLObject> paid(TLObject payment, TLObject account) {
		return new Payment<>(payment, Days.of(payment.tValueByName(Payments.DATE)),
			Cents.sum(Payments.postings(payment).stream().filter(posting -> Payments.account(posting) == account).toList()),
			payment.tValueByName(Payments.INVOICE) != null);
	}

	/**
	 * The days known of the accounts that have to tell whether a payment came: the one the contract was paid from last. Money that
	 * came back may have gone to another one.
	 */
	private Collection<CoveredDays> known(List<TLObject> payments, TLObject account) {
		TLObject last = payments.stream().filter(payment -> paid(payment, account).cents() > 0).max(Comparator.comparing((TLObject payment) -> Days.of(payment.tValueByName(Payments.DATE))).thenComparing(TLObject::tIdLocal))
			.orElse(null);
		if (last == null) {
			return _covered.values();
		}
		return Payments.postings(last).stream().filter(posting -> !Payments.isAssigned(posting)).map(posting -> _covered.get(Payments.account(posting)))
			.filter(Objects::nonNull).limit(1).toList();
	}

	/** The days of the open payments that may be for the contract. */
	private List<LocalDate> open(TLObject contract, TLObject account) {
		TLObject partner = Contracts.partner(contract);
		String number = (String) contract.tValueByName(Contracts.NUMBER);
		List<PayeeNames.Name> names = partner == null ? List.of() : PaymentMarks.names(partner).stream().map(PayeeNames::name).toList();
		return _open.stream()
			.filter(open -> partner != null ? names.stream().anyMatch(name -> PayeeNames.occurs(name, open.payee(), open.isCut()))
				: number != null && MarkFunctions.hasNumber(PaymentMarks.text(open.payment()), number))
			.filter(open -> Payments.postings(open.payment()).stream().noneMatch(posting -> Payments.account(posting) == account))
			.map(Open::day).toList();
	}

}
