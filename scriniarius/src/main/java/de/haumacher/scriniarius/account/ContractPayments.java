/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.ExpectedPayments.Day;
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
 * ({@link #ofArea}), the number of queries does not depend on how many there are, and the database selects the payments of
 * the last time only, see there.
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

	private static void preload(PreloadContext context, List<TLObject> payments) {
		MetaElementUtil.preloadAttribute(context, payments, Payments.DATE);
		MetaElementUtil.preloadAttribute(context, payments, Payments.POSTINGS);
		List<TLObject> postings = payments.stream().flatMap(payment -> Payments.postings(payment).stream()).toList();
		for (String attribute : List.of(Payments.ACCOUNT, Payments.AMOUNT, Payments.ASSIGNED)) {
			MetaElementUtil.preloadAttribute(context, postings, attribute);
		}
	}

	/**
	 * What is ahead of the contracts of an area, those with a failed payment first, and then by the day.
	 *
	 * <p>
	 * What did not come is shown as long as a later payment may be for it, counted from the last day any statement of the area
	 * covers. So only the payments of the time before that day are needed: three times as long as a payment may be late. Those of
	 * contracts with the same interval are read at once. Of contracts without any payment in that time, all are read, also at
	 * once: they may be paid no more, or have just begun.
	 * </p>
	 */
	static List<Ahead> ofArea(TLObject area, LocalDate today) {
		List<Ahead> result = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> dossiers = contracts(context, area);
			if (dossiers.isEmpty()) {
				return result;
			}
			ContractPayments payments = new ContractPayments(context, area, today);
			LocalDate known = payments._covered.values().stream().map(CoveredDays::last).map(day -> day.isBefore(today) ? day : today).max(Comparator.naturalOrder()).orElse(today);
			Map<Integer, List<TLObject>> byMonths = dossiers.stream().filter(dossier -> !isOver(dossier, known))
				.collect(Collectors.groupingBy(ContractPayments::lateMonths, LinkedHashMap::new, Collectors.toList()));
			byMonths.forEach((months, group) -> payments.addAhead(context, result, group, known, months.intValue()));
		}
		result.sort(Comparator.comparing((Ahead ahead) -> Boolean.valueOf(ahead.failed().isEmpty())).thenComparing(Ahead::day)
			.thenComparing(ahead -> String.valueOf(ahead.dossier().tValueByName("name"))));
		return result;
	}

	/** The dossiers of the area that are a contract. */
	private static List<TLObject> contracts(PreloadContext context, TLObject area) {
		List<TLObject> all = Payments.objects(area.tReferers((TLReference) TLModelUtil.resolveQualifiedName("scriniarius:Dossier#area")));
		MetaElementUtil.preloadAttribute(context, all, Contracts.CONTRACT);
		List<TLObject> dossiers = all.stream().filter(dossier -> Contracts.contract(dossier) != null).toList();
		MetaElementUtil.preloadAttribute(context, dossiers, Payments.ACCOUNT);
		List<TLObject> contracts = dossiers.stream().map(Contracts::contract).toList();
		for (String attribute : List.of(Contracts.PARTNER, Contracts.NUMBER, Contracts.END, Contracts.STEPS)) {
			MetaElementUtil.preloadAttribute(context, contracts, attribute);
		}
		List<TLObject> steps = contracts.stream().flatMap(contract -> Contracts.steps(contract).stream()).toList();
		for (String attribute : List.of(Contracts.FROM, Contracts.AMOUNT, Contracts.INTERVAL)) {
			MetaElementUtil.preloadAttribute(context, steps, attribute);
		}
		MetaElementUtil.preloadAttribute(context, contracts.stream().map(Contracts::partner).filter(Objects::nonNull).distinct().toList(), "otherNames");
		return dossiers;
	}

	/** Whether the contract has ended so long ago that nothing of it is of interest. */
	private static boolean isOver(TLObject dossier, LocalDate known) {
		LocalDate end = Contracts.plan(Contracts.contract(dossier)).end();
		return end != null && end.isBefore(known.minusMonths(lateMonths(dossier)));
	}

	/** How many months a payment may be late: {@link ExpectedPayments}. */
	private static int lateMonths(TLObject dossier) {
		return Contracts.plan(Contracts.contract(dossier)).steps().stream().mapToInt(step -> ExpectedPayments.lateMonths(step.interval())).max()
			.orElse(ExpectedPayments.MIN_LATE_MONTHS);
	}

	private void addAhead(PreloadContext context, List<Ahead> result, List<TLObject> dossiers, LocalDate known, int months) {
		List<TLObject> accounts = dossiers.stream().map(Payments::accountOf).toList();
		Map<TLObject, List<TLObject>> payments = byAccount(context, accounts, Payments.since(accounts, known.minusMonths(3L * months)));

		List<TLObject> silent = accounts.stream().filter(account -> !payments.containsKey(account)).toList();
		MetaElementUtil.reversePreloadAttribute(context, silent, Payments.postingAccount());
		List<TLObject> postings = silent.stream().flatMap(account -> Payments.ofAccount(account).stream()).toList();
		MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
		payments.putAll(byAccount(context, silent, postings.stream().map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList()));

		LocalDate since = known.minusMonths(months);
		for (TLObject dossier : dossiers) {
			Result<TLObject> compared = compare(dossier, payments.getOrDefault(Payments.accountOf(dossier), List.of()));
			List<Day<TLObject>> failed = compared.failed().stream().filter(day -> day.due().day().isAfter(since)).toList();
			Day<TLObject> next = compared.next();
			if (next != null || !failed.isEmpty()) {
				result.add(new Ahead(dossier, failed, next));
			}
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
		List<Payment<TLObject>> booked = payments.stream().map(payment -> new Payment<>(payment, Days.of(payment.tValueByName(Payments.DATE)),
			Cents.sum(Payments.postings(payment).stream().filter(posting -> Payments.account(posting) == account).toList()))).toList();
		return ExpectedPayments.compare(Contracts.plan(contract), booked, open(contract, account), known(payments), _today);
	}

	/** The days known of the accounts that have to tell whether a payment came. */
	private Collection<CoveredDays> known(List<TLObject> payments) {
		TLObject last = payments.stream().max(Comparator.comparing((TLObject payment) -> Days.of(payment.tValueByName(Payments.DATE))).thenComparing(TLObject::tIdLocal))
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
