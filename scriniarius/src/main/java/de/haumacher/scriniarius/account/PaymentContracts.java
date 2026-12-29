/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;

import de.haumacher.scriniarius.account.ContractMatching.Contract;
import de.haumacher.scriniarius.account.ContractMatching.Decision;

/**
 * Finds the contracts payments of an area are for by what is due ({@link ContractMatching}).
 *
 * <p>
 * The cost: only contracts of the partners of the payments are looked at. What is booked on them is read at once for all
 * payments that are announced ({@link #announce}), from some time before the earliest of these payments on. Within a transaction,
 * the references to the accounts of these contracts are read, too, without the payments.
 * </p>
 */
final class PaymentContracts {

	/**
	 * The payments of a contract that are known.
	 *
	 * @param from
	 *        The first day they can be compared with, see {@link PaymentContracts#_announced}.
	 */
	private record Booked(LocalDate from, Set<TLObject> payments) {
		// Pure value.
	}

	private final Map<TLObject, Booked> _booked = new HashMap<>();

	private final Map<TLObject, PaymentPlan> _plans = new HashMap<>();

	/** The day of the earliest payment that will be compared with a dossier. */
	private final Map<TLObject, LocalDate> _announced = new HashMap<>();

	/** Says that {@link #decide} will be asked for the payment. */
	void announce(TLObject payment, PaymentMarks.Match match) {
		LocalDate day = Days.of(payment.tValueByName(Payments.DATE));
		if (day != null) {
			match.contracts().forEach(contract -> _announced.merge(contract.dossier(), day, PaymentContracts::earlier));
		}
	}

	private static LocalDate earlier(LocalDate a, LocalDate b) {
		return a.isBefore(b) ? a : b;
	}

	/**
	 * What the contracts of its partner say about the payment.
	 *
	 * @param cents
	 *        What is to be assigned, negative for money that came in.
	 */
	Decision<TLObject> decide(TLObject payment, PaymentMarks.Match match, long cents) {
		LocalDate day = Days.of(payment.tValueByName(Payments.DATE));
		if (match.contracts().isEmpty() || day == null || cents <= 0) {
			return new Decision<>(ContractMatching.Kind.NONE, List.of());
		}
		announce(payment, match);
		load(match.contracts().stream().map(PaymentMarks.Contracted::dossier).toList());
		return ContractMatching.decide(day, cents, match.contracts().stream()
			.sorted(Comparator.comparing(contract -> String.valueOf(contract.dossier().tValueByName("name"))))
			.map(contract -> new Contract<>(contract.dossier(), contract.isNamed(), ExpectedPayments.expected(plan(contract.dossier()),
				booked(contract.dossier(), payment), day)))
			.toList());
	}

	/** Takes into account that the payment was booked on the accounts of these dossiers. */
	void add(TLObject payment, Collection<TLObject> dossiers) {
		dossiers.stream().map(_booked::get).filter(Objects::nonNull).forEach(booked -> booked.payments().add(payment));
	}

	private PaymentPlan plan(TLObject dossier) {
		return _plans.computeIfAbsent(dossier, x -> Loans.plan(dossier));
	}

	/** Three times as long as a payment may be late, as in {@link ContractPayments#ofArea}. */
	private LocalDate since(TLObject dossier, LocalDate day) {
		return day.minusMonths(3L * ExpectedPayments.lateMonths(plan(dossier)));
	}

	private List<ExpectedPayments.Payment<TLObject>> booked(TLObject dossier, TLObject except) {
		TLObject account = Payments.accountOf(dossier);
		return _booked.get(dossier).payments().stream().filter(payment -> payment != except && payment.tValid() && !Loans.isInterest(payment))
			.filter(payment -> Payments.postings(payment).stream().anyMatch(posting -> Payments.account(posting) == account))
			.map(payment -> ContractPayments.paid(payment, account)).toList();
	}

	/** Reads the payments of these dossiers, and with them those of all others that are announced. */
	private void load(List<TLObject> dossiers) {
		if (dossiers.stream().allMatch(this::isLoaded)) {
			return;
		}
		Map<TLObject, TLObject> byAccount = new LinkedHashMap<>();
		_announced.keySet().stream().filter(dossier -> !isLoaded(dossier)).forEach(dossier -> byAccount.put(Payments.accountOf(dossier), dossier));
		byAccount.values().forEach(dossier -> _booked.put(dossier, new Booked(_announced.get(dossier), new LinkedHashSet<>())));

		List<TLObject> stored = byAccount.keySet().stream().filter(account -> account.tHandle().getState() != State.NEW).toList();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> created = List.of();
			if (((DBKnowledgeBase) PersistencyLayer.getKnowledgeBase()).hasUncommittedChanges()) {
				// The search does not find what the running transaction has created.
				MetaElementUtil.reversePreloadAttribute(context, stored, Payments.postingAccount());
				created = byAccount.keySet().stream().flatMap(account -> Payments.ofAccount(account).stream())
					.filter(posting -> posting.tHandle().getState() == State.NEW).map(TLObject::tContainer).filter(Objects::nonNull).toList();
			}
			ContractPayments.preloadPlans(context, byAccount.values());
			LocalDate since = byAccount.values().stream().map(dossier -> since(dossier, _announced.get(dossier))).min(Comparator.naturalOrder()).orElseThrow();
			List<TLObject> payments = Stream.concat(Payments.since(stored, since).stream(), created.stream()).distinct().toList();
			ContractPayments.preload(context, payments);
			for (TLObject payment : payments) {
				Payments.postings(payment).stream().map(Payments::account).map(byAccount::get).filter(Objects::nonNull)
					.forEach(dossier -> _booked.get(dossier).payments().add(payment));
			}
		}
	}

	private boolean isLoaded(TLObject dossier) {
		Booked booked = _booked.get(dossier);
		return booked != null && !booked.from().isAfter(_announced.get(dossier));
	}

	/**
	 * What a reader is told as the reason: the partner, and the numbers that are named. Which of the contracts it was if none is
	 * named, follows from the amount.
	 */
	static String reason(Decision<TLObject> decision) {
		List<String> parts = new ArrayList<>();
		TLObject partner = decision.contracts().stream().map(contract -> Contracts.partner(Contracts.contract(contract.object()))).filter(Objects::nonNull)
			.findFirst().orElse(null);
		if (partner != null) {
			parts.add(String.valueOf(partner.tValueByName("name")));
		}
		decision.contracts().stream().filter(Contract::isNamed)
			.map(contract -> (String) Contracts.contract(contract.object()).tValueByName(Contracts.NUMBER)).forEach(parts::add);
		return parts.stream().collect(Collectors.joining(", "));
	}

}
