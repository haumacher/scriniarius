/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.filing.MarkFunctions;

/**
 * The marks of the dossiers of an area, to find the account a payment belongs to: the same marks by which the filing finds
 * the dossiers of a document (<code>scriniariusMatching</code>), and the same rules.
 *
 * <ul>
 * <li>The correspondent of a mark is compared with the payee, by each of its names ({@link PayeeNames}). The number is
 * looked for in the purpose and in the references the bank states, the account of the other side among them. A mark with
 * both asks for both.</li>
 * <li>The number and the partner of a contract are a mark of its dossier, too. After its end, a debit fits only for some more
 * days ({@link Contracts#DAYS_AFTER_END}), money that comes back also later.</li>
 * <li>One mark of the dossier has to fit, and one of each dossier above it that has any.</li>
 * <li>The payment goes to the account of the lowest dossier that fits. A dossier without account does not count for that,
 * and neither does the account the money comes from.</li>
 * <li>A transfer to another account of the area needs no mark: the bank states its IBAN.</li>
 * </ul>
 *
 * <p>
 * This is a snapshot: all dossiers of the area with their marks are read once, and any number of payments is compared with
 * them then.
 * </p>
 */
final class PaymentMarks {

	static final String MARKS = "marks";

	static final String NUMBER = "number";

	static final String LABEL = "label";

	static final String CORRESPONDENT = "correspondent";

	/** What the purpose has to contain. */
	static final String CONTAINS = "purpose";

	/** What the purpose must not contain. */
	static final String CONTAINS_NOT = "notPurpose";

	private static final String PARENT = "parent";

	/** What the bank states about a payment and a number is looked for in. */
	private static final List<String> TEXTS = List.of(BankRecords.PURPOSE, "reference", "relatedReference", "invoiceNumber", "endToEndReference",
		"mandateReference", "creditorId", BankRecords.COUNTERPARTY_ACCOUNT);

	/**
	 * What a payment has to have.
	 *
	 * @param correspondent
	 *        The names one of which the payee must have, <code>null</code>
	 *        if any payee will do.
	 * @param contains
	 *        What the purpose must contain, <code>null</code> for any.
	 * @param containsNot
	 *        What the purpose must not contain, <code>null</code> for nothing.
	 * @param last
	 *        The last day it may have been made, <code>null</code> if that does not matter. Money that comes back
	 *        may be later if it names the number, such as that of the final bill of a contract.
	 * @param text
	 *        What a reader is told as the reason.
	 */
	private record Mark(String number, List<PayeeNames.Name> correspondent, PurposeRule contains, PurposeRule containsNot, LocalDate last, String text) {
		// Pure value.
	}

	/**
	 * A dossier with its marks.
	 *
	 * @param contract
	 *        The one of its contract, which is among the marks, too. <code>null</code> if it is none.
	 */
	private record Dossier(TLObject object, TLObject parent, TLObject account, String iban, Mark contract, List<Mark> marks) {
		// Pure value.
	}

	/**
	 * What is compared with the marks.
	 *
	 * @param isRefund
	 *        Whether money has come in.
	 */
	private record Facts(Set<String> numbers, List<String> payee, boolean isCut, String purpose, LocalDate day, boolean isRefund) {

		boolean fit(Mark mark) {
			return (isInTime(mark) || isRefund && mark.number() != null) && names(mark) && (mark.correspondent() == null || mark.correspondent().stream().anyMatch(this::isTo)) && isFor(mark);
		}

		boolean isInTime(Mark mark) {
			return mark.last() == null || day == null || !day.isAfter(mark.last());
		}

		boolean names(Mark mark) {
			return mark.number() == null || numbers.contains(mark.number());
		}

		boolean isFor(Mark mark) {
			return (mark.contains() == null || mark.contains().isIn(purpose)) && (mark.containsNot() == null || mark.containsNot().isNotIn(purpose));
		}

		boolean isTo(PayeeNames.Name name) {
			return PayeeNames.occurs(name, payee, isCut);
		}

	}

	/**
	 * Where a payment belongs.
	 *
	 * @param dossiers
	 *        The dossiers with an account it fits, each with the reason. If there are several, a person has to decide.
	 * @param further
	 *        The dossiers without account it fits besides.
	 * @param isTransfer
	 *        Whether the bank states another account of the area as the other side.
	 * @param contracts
	 *        The contracts it is for, each with the reason, if all dossiers it fits are contracts: those whose number it names, also
	 *        if one is above another, or all if it names none.
	 */
	record Match(Map<TLObject, String> dossiers, List<TLObject> further, boolean isTransfer, Map<TLObject, String> contracts) {

		/**
		 * The only dossier with an account that fits, <code>null</code> if there is none or if there are several. A contract whose
		 * number is named goes before others.
		 */
		TLObject dossier() {
			return contracts.size() == 1 ? contracts.keySet().iterator().next() : dossiers.size() == 1 ? dossiers.keySet().iterator().next() : null;
		}

		/** Why it fits one of the dossiers or contracts. */
		String reason(TLObject dossier) {
			return contracts.getOrDefault(dossier, dossiers.get(dossier));
		}

	}

	private final Map<TLObject, Dossier> _dossiers;

	private final Set<String> _numbers;

	private PaymentMarks(Map<TLObject, Dossier> dossiers) {
		_dossiers = dossiers;
		_numbers = dossiers.values().stream().flatMap(dossier -> dossier.marks().stream()).map(Mark::number).filter(Objects::nonNull)
			.collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** The marks of the area as they are in the running transaction. */
	static PaymentMarks of(TLObject area) {
		Map<TLObject, Dossier> result = new LinkedHashMap<>();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> dossiers = Payments.objects(area.tReferers((TLReference) type("Dossier").getPartOrFail(Payments.AREA)));
			for (String attribute : List.of(MARKS, PARENT, Payments.ACCOUNT, Contracts.CONTRACT)) {
				MetaElementUtil.preloadAttribute(context, dossiers, attribute);
			}
			List<TLObject> marks = dossiers.stream().flatMap(dossier -> Payments.objects(dossier.tValueByName(MARKS)).stream()).toList();
			for (String attribute : List.of(NUMBER, LABEL, CORRESPONDENT, CONTAINS, CONTAINS_NOT)) {
				MetaElementUtil.preloadAttribute(context, marks, attribute);
			}
			List<TLObject> contracts = dossiers.stream().map(Contracts::contract).filter(Objects::nonNull).toList();
			for (String attribute : List.of(Contracts.NUMBER, Contracts.PARTNER, Contracts.END)) {
				MetaElementUtil.preloadAttribute(context, contracts, attribute);
			}
			List<TLObject> correspondents = Stream.concat(marks.stream().map(mark -> (TLObject) mark.tValueByName(CORRESPONDENT)),
				contracts.stream().map(Contracts::partner)).filter(Objects::nonNull).distinct().toList();
			MetaElementUtil.preloadAttribute(context, correspondents, "otherNames");
			List<TLObject> accounts = dossiers.stream().map(Payments::accountOf).filter(Objects::nonNull).toList();
			for (String attribute : List.of(BankRecords.IBAN, Portfolios.ISIN, Portfolios.WKN)) {
				MetaElementUtil.preloadAttribute(context, accounts, attribute);
			}
			for (TLObject dossier : dossiers) {
				// What is booked on a security needs a number of units, so nothing is by a mark.
				TLObject account = Portfolios.isSecurity(Payments.accountOf(dossier)) ? null : Payments.accountOf(dossier);
				Mark contract = Contracts.contract(dossier) == null ? null : ofContract(area, Contracts.contract(dossier));
				result.put(dossier, new Dossier(dossier, (TLObject) dossier.tValueByName(PARENT), account,
					account == null ? null : IbanCheck.normalize(account.tValueByName(BankRecords.IBAN)), contract,
					Stream.concat(Stream.ofNullable(contract), Payments.objects(dossier.tValueByName(MARKS)).stream().map(mark -> mark(area, mark)))
						.filter(Objects::nonNull).toList()));
			}
		}
		return new PaymentMarks(result);
	}

	/** <code>null</code> for a mark that asks for nothing. */
	private static Mark mark(TLObject area, TLObject mark) {
		return asksForNothing(mark) ? null : mark(area, (String) mark.tValueByName(NUMBER), (TLObject) mark.tValueByName(CORRESPONDENT),
			PurposeRule.of(mark.tValueByName(CONTAINS)), PurposeRule.of(mark.tValueByName(CONTAINS_NOT)), null, (String) mark.tValueByName(LABEL));
	}

	/** Whether a mark names nothing a payment has to have. What it must not have is not enough. */
	static boolean asksForNothing(TLObject mark) {
		PurposeRule contains = PurposeRule.of(mark.tValueByName(CONTAINS));
		return mark.tValueByName(NUMBER) == null && mark.tValueByName(CORRESPONDENT) == null && (contains == null || !contains.isSelective());
	}

	private static Mark ofContract(TLObject area, TLObject contract) {
		LocalDate end = Days.of(contract.tValueByName(Contracts.END));
		String number = (String) contract.tValueByName(Contracts.NUMBER);
		return number == null && Contracts.partner(contract) == null ? null : mark(area, number, Contracts.partner(contract), null, null,
			end == null ? null : end.plusDays(Contracts.DAYS_AFTER_END), null);
	}

	private static Mark mark(TLObject area, String number, TLObject correspondent, PurposeRule contains, PurposeRule containsNot, LocalDate last, String label) {
		String text = number == null ? null : label == null || label.isBlank() ? number : label + " " + number;
		// The names of another area do not count, as no document of this area is of its correspondents.
		return new Mark(number, correspondent == null ? null : correspondent.tValueByName(Payments.AREA) != area ? List.of()
			: names(correspondent).stream().map(PayeeNames::name).toList(), contains, containsNot, last,
			Stream.of(correspondent == null ? null : names(correspondent).get(0), text, contains == null ? null : contains.toString()).filter(Objects::nonNull).collect(Collectors.joining(", ")));
	}

	/** The name of the correspondent and its further names. */
	static List<String> names(TLObject correspondent) {
		List<String> result = new ArrayList<>();
		result.add(String.valueOf(correspondent.tValueByName("name")));
		((Collection<?>) correspondent.tValueByName("otherNames")).forEach(name -> result.add(String.valueOf(name)));
		return result;
	}

	/**
	 * These marks and a further one of the dossier.
	 *
	 * @param number
	 *        What the payment has to name, <code>null</code> for nothing.
	 * @param names
	 *        The names of a correspondent, <code>null</code> for any payee.
	 */
	PaymentMarks with(TLObject dossier, String number, List<String> names, PurposeRule contains, PurposeRule containsNot) {
		Map<TLObject, Dossier> result = new LinkedHashMap<>(_dossiers);
		result.computeIfPresent(dossier, (object, present) -> {
			List<Mark> marks = new ArrayList<>(present.marks());
			marks.add(new Mark(number, names == null ? null : names.stream().map(PayeeNames::name).toList(), contains, containsNot, null, names == null ? number : names.get(0)));
			return new Dossier(object, present.parent(), present.account(), present.iban(), present.contract(), marks);
		});
		return new PaymentMarks(result);
	}

	/** Loads at once what {@link #match(TLObject)} asks the payments for. */
	static void preload(PreloadContext context, List<TLObject> payments) {
		for (String attribute : List.of(Payments.POSTINGS, Payments.DATE, BankRecords.PAYEE, BankRecords.PURPOSE)) {
			MetaElementUtil.preloadAttribute(context, payments, attribute);
		}
		List<TLObject> postings = payments.stream().flatMap(payment -> Payments.postings(payment).stream()).toList();
		for (String attribute : Stream.concat(Stream.of(Payments.ACCOUNT, Payments.AMOUNT, Payments.ASSIGNED), TEXTS.stream()).toList()) {
			MetaElementUtil.preloadAttribute(context, postings, attribute);
		}
	}

	/** Where the payment belongs, whatever it is assigned to. */
	Match match(TLObject payment) {
		List<TLObject> sources = sources(payment);
		if (sources.isEmpty()) {
			return new Match(Map.of(), List.of(), false, Map.of());
		}
		Set<TLObject> from = sources.stream().map(Payments::account).collect(Collectors.toSet());
		Object currency = from.iterator().next().tValueByName(Payments.CURRENCY);
		Predicate<Dossier> isBookable = dossier -> dossier.account() != null && !from.contains(dossier.account())
			&& Objects.equals(currency, dossier.account().tValueByName(Payments.CURRENCY));

		Dossier own = ownAccount(payment, sources, isBookable);
		if (own != null) {
			return new Match(Map.of(own.object(), "IBAN " + own.iban()), List.of(), true, Map.of());
		}
		Facts facts = facts(payment, sources);
		Map<TLObject, Mark> fitting = fitting(facts);
		Predicate<Dossier> isBelowFitting =
			dossier -> above(dossier).stream().allMatch(upper -> upper.marks().isEmpty() || fitting.containsKey(upper.object()));
		List<Dossier> found = fitting.keySet().stream().map(_dossiers::get).filter(isBelowFitting).toList();
		List<Dossier> bookable = found.stream().filter(isBookable).toList();
		List<Dossier> booked = lowest(bookable);
		Set<TLObject> aboveBooked = aboveAll(booked);
		List<TLObject> further = lowest(found.stream().filter(dossier -> dossier.account() == null).toList()).stream()
			.map(Dossier::object).filter(dossier -> !aboveBooked.contains(dossier)).toList();
		return new Match(reasons(booked, fitting), further, false, reasons(contracts(bookable, booked, facts), fitting));
	}

	/** The contracts the payment is for, none if it belongs to another dossier, too. */
	private static List<Dossier> contracts(List<Dossier> bookable, List<Dossier> booked, Facts facts) {
		if (booked.stream().anyMatch(dossier -> dossier.contract() == null)) {
			return List.of();
		}
		List<Dossier> named = bookable.stream().filter(dossier -> dossier.contract() != null && dossier.contract().number() != null && facts.names(dossier.contract()))
			.toList();
		return named.isEmpty() ? booked : named;
	}

	private static Map<TLObject, String> reasons(List<Dossier> dossiers, Map<TLObject, Mark> fitting) {
		Map<TLObject, String> result = new LinkedHashMap<>();
		dossiers.forEach(dossier -> result.put(dossier.object(), fitting.get(dossier.object()).text()));
		return result;
	}

	/** The postings of the accounts the money comes from. */
	static List<TLObject> sources(TLObject payment) {
		return Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting) && Payments.account(posting) != null).toList();
	}

	/** Everything a number may stand in, in lines. */
	static String text(TLObject payment) {
		return text(payment, sources(payment));
	}

	private static String text(TLObject payment, List<TLObject> sources) {
		return Stream.concat(Stream.of((String) payment.tValueByName(BankRecords.PURPOSE)),
			sources.stream().flatMap(posting -> TEXTS.stream().map(name -> (String) posting.tValueByName(name)))).filter(Objects::nonNull).distinct()
			.collect(Collectors.joining("\n"));
	}

	private Facts facts(TLObject payment, List<TLObject> sources) {
		String text = text(payment, sources);
		Set<String> numbers = _numbers.isEmpty() || text.isEmpty() ? Set.of() : MarkFunctions.numbersIn(text, _numbers);
		String payee = (String) payment.tValueByName(BankRecords.PAYEE);
		return new Facts(numbers, PayeeNames.words(payee), PayeeNames.mayBeCut(payee), (String) payment.tValueByName(BankRecords.PURPOSE), Days.of(payment.tValueByName(Payments.DATE)),
			Payments.total(payment) < 0);
	}

	/** The dossiers one of whose marks fits, with that mark, whatever those above ask for. */
	private Map<TLObject, Mark> fitting(Facts facts) {
		Map<TLObject, Mark> result = new LinkedHashMap<>();
		for (Dossier dossier : _dossiers.values()) {
			dossier.marks().stream().filter(facts::fit).findFirst().ifPresent(mark -> result.put(dossier.object(), mark));
		}
		return result;
	}

	private Map<TLObject, Mark> fitting(TLObject payment) {
		return fitting(facts(payment, sources(payment)));
	}

	/**
	 * The other account of the area the payment is a transfer to or from. If the bank does not state the account of the other
	 * side on its own, its IBAN is looked for in the payee and the purpose.
	 */
	private Dossier ownAccount(TLObject payment, List<TLObject> sources, Predicate<Dossier> isBookable) {
		Map<String, Dossier> byIban = new HashMap<>();
		_dossiers.values().stream().filter(dossier -> dossier.iban() != null).filter(isBookable).forEach(dossier -> byIban.put(dossier.iban(), dossier));
		if (byIban.isEmpty()) {
			return null;
		}
		List<String> stated = sources.stream().map(posting -> IbanCheck.normalize(posting.tValueByName(BankRecords.COUNTERPARTY_ACCOUNT)))
			.filter(Objects::nonNull).toList();
		if (!stated.isEmpty()) {
			return stated.stream().map(byIban::get).filter(Objects::nonNull).findFirst().orElse(null);
		}
		String text = Stream.of(BankRecords.PAYEE, BankRecords.PURPOSE).map(name -> (String) payment.tValueByName(name)).filter(Objects::nonNull)
			.collect(Collectors.joining("\n"));
		Set<String> written = MarkFunctions.numbersIn(text, byIban.keySet());
		return written.size() == 1 ? byIban.get(written.iterator().next()) : null;
	}

	/** Whether one of the marks of the dossier fits the payment. */
	boolean isKnown(TLObject payment, TLObject dossier) {
		return fitting(payment).containsKey(dossier);
	}

	/**
	 * The dossiers above that have marks none of which fits the payment: whatever marks the dossier itself has, the payment
	 * does not belong there.
	 */
	List<TLObject> blocking(TLObject payment, TLObject dossier) {
		Map<TLObject, Mark> fitting = fitting(payment);
		return above(_dossiers.get(dossier)).stream().filter(upper -> !upper.marks().isEmpty()).map(Dossier::object)
			.filter(upper -> !fitting.containsKey(upper)).toList();
	}

	/** Those that have none of the others below them. */
	private List<Dossier> lowest(List<Dossier> dossiers) {
		Set<TLObject> above = aboveAll(dossiers);
		return dossiers.stream().filter(dossier -> !above.contains(dossier.object())).toList();
	}

	private Set<TLObject> aboveAll(List<Dossier> dossiers) {
		return dossiers.stream().flatMap(dossier -> above(dossier).stream()).map(Dossier::object).collect(Collectors.toSet());
	}

	/** The dossiers above, the nearest first. */
	private List<Dossier> above(Dossier dossier) {
		List<Dossier> result = new ArrayList<>();
		Set<TLObject> seen = new HashSet<>();
		for (Dossier upper = _dossiers.get(dossier.parent()); upper != null && seen.add(upper.object()); upper = _dossiers.get(upper.parent())) {
			result.add(upper);
		}
		return result;
	}

	private static TLClass type(String name) {
		return (TLClass) TLModelUtil.findType("scriniarius:" + name);
	}

}
