/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.LoanSheet.Answer;
import de.haumacher.scriniarius.account.LoanSheet.Compared;
import de.haumacher.scriniarius.account.LoanSheet.Known;
import de.haumacher.scriniarius.account.LoanSheet.Loan;
import de.haumacher.scriniarius.account.LoanSheet.Movement;
import de.haumacher.scriniarius.account.LoanSheet.Outcome;
import de.haumacher.scriniarius.account.LoanSheet.Rate;
import de.haumacher.scriniarius.account.LoanSheet.Statement;

/**
 * The contracts that are loans: those with a remaining debt.
 *
 * <p>
 * What is owed is calculated by {@link LoanSheet} from what is booked on the account of the loan, as far as statements of the
 * account it is paid from tell. The interest is no payment, but it increases the debt, and it is an expense on the account of the
 * dossier in <code>Contract#interest</code>. Until the lender states it, it is calculated and not stored.
 * </p>
 *
 * <p>
 * A document that states the interest and the remaining debt of a loan (<code>Document#loanInterest</code>,
 * <code>Document#remainingDebt</code>, the time in <code>Document#period</code>) is about the loan with its partner and its number,
 * like any other letter ({@link ContractLetters}). If it agrees, its interest is booked: {@link #settle()} gives each document the
 * booking that follows from all that is known, whatever has changed, and takes it away when it does not hold any more.
 * </p>
 *
 * <p>
 * The cost: a loan is calculated once after each commit, from all that is booked on its account. The documents are found by the
 * index of the references to their state. In a transaction, only loans with such a document are calculated.
 * </p>
 */
final class Loans {

	/** Of a contract and of a document: what is still owed. */
	static final String REMAINING_DEBT = "remainingDebt";

	static final String DEBT_DAY = "debtDay";

	/** The dossier the interest is an expense of. */
	static final String INTEREST = "interest";

	static final String INTEREST_RATE = "interestRate";

	/** The interest a document states. */
	static final String LOAN_INTEREST = "loanInterest";

	/** What was decided about the statement of the lender. */
	static final String LOAN_STATEMENT = "loanStatement";

	static final String PERIOD = "period";

	/** Marks the booking of an interest: the key of the source at the posting on the loan. */
	static final String ROW_KEY = "loanInterest";

	static final String HAS_BALANCE = "hasBalance";

	/** More percent in a year than any loan has: what is above is a mistake in typing. */
	static final double HIGHEST_RATE = 100;

	/** How many months ahead the last payment is told. */
	private static final int MONTHS_AHEAD = 25;

	/** What was calculated since the last commit, by the dossier of the loan and by area. */
	private record Cache(KnowledgeBase kb, long revision, Map<TLObject, LoanSheet<TLObject>> sheets, Map<TLObject, Map<TLObject, List<TLObject>>> documents) {
		// Pure value.
	}

	private static volatile Cache _cache;

	private Loans() {
		// Static utility.
	}

	/** Whether the dossier is a contract with a remaining debt. */
	static boolean isLoan(TLObject dossier) {
		TLObject contract = dossier == null ? null : Contracts.contract(dossier);
		return contract != null && contract.tValueByName(REMAINING_DEBT) != null && contract.tValueByName(DEBT_DAY) != null;
	}

	/** The day at whose end the debt that is entered was owed. */
	static LocalDate debtDay(TLObject dossier) {
		return Days.of(Contracts.contract(dossier).tValueByName(DEBT_DAY));
	}

	/** The dossier the interest of the loan is an expense of, <code>null</code> if it has none with an account. */
	static TLObject interestDossier(TLObject dossier) {
		TLObject result = (TLObject) Contracts.contract(dossier).tValueByName(INTEREST);
		return result == null || !result.tValid() || Payments.accountOf(result) == null ? null : result;
	}

	/** The dossier for the interest directly below that of the loan. One that is there with its name and fits is taken. */
	static TLObject createInterestDossier(TLObject dossier) {
		String name = Resources.getInstance().getString(I18NConstants.LOAN_INTEREST_DOSSIER);
		Object currency = Payments.accountOf(dossier).tValueByName(Payments.CURRENCY);
		TLObject present = Payments.referers(dossier, Payments.part("scriniarius:Dossier", "parent")).stream()
			.filter(child -> name.equals(child.tValueByName("name")) && Contracts.contract(child) == null)
			.filter(child -> Payments.accountOf(child) == null
				|| currency.equals(Payments.accountOf(child).tValueByName(Payments.CURRENCY)) && Payments.accountOf(child).tValueByName(BankRecords.IBAN) == null)
			.findFirst().orElse(null);
		if (present != null) {
			return present;
		}
		TLObject result = BankRecords.create("Dossier", null);
		// No handler is called for what a handler creates.
		result.tUpdateByName(Payments.AREA, Contracts.area(dossier));
		result.tUpdateByName("name", name);
		result.tUpdateByName("parent", dossier);
		return result;
	}

	/** The loans whose interest is an expense of the dossier. */
	static List<TLObject> withInterestOn(TLObject dossier) {
		return Payments.referers(dossier, Payments.part("scriniarius:Contract", INTEREST)).stream().map(TLObject::tContainer).filter(Loans::isLoan)
			.sorted(Comparator.comparing(TLObject::tIdLocal)).toList();
	}

	/** Whether what is on the account follows from a loan: that of the loan itself, or that of an interest. */
	static boolean isTouched(TLObject account) {
		TLObject dossier = account.tContainer();
		return dossier != null && (isLoan(dossier) || !withInterestOn(dossier).isEmpty());
	}

	/** What is expected to be paid for the contract. A loan that is paid off expects nothing more. */
	static PaymentPlan plan(TLObject dossier) {
		PaymentPlan plan = Contracts.plan(Contracts.contract(dossier));
		return isLoan(dossier) ? plan.endingWith(sheet(dossier).lastDue(plan, MONTHS_AHEAD)) : plan;
	}

	/** The debt of the loan. It is calculated once after each commit. */
	static LoanSheet<TLObject> sheet(TLObject dossier) {
		Cache cache = cache();
		if (cache == null) {
			return calculate(dossier, documents(Contracts.area(dossier)).getOrDefault(dossier, List.of()));
		}
		LoanSheet<TLObject> result = cache.sheets().get(dossier);
		if (result == null) {
			result = calculate(dossier, documents(Contracts.area(dossier)).getOrDefault(dossier, List.of()));
			cache.sheets().put(dossier, result);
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

	private static LoanSheet<TLObject> calculate(TLObject dossier, List<TLObject> documents) {
		TLObject contract = Contracts.contract(dossier);
		TLObject account = Payments.accountOf(dossier);
		List<TLObject> steps = Contracts.steps(contract);
		List<Rate> rates = steps.stream().filter(step -> step.tValueByName(INTEREST_RATE) != null)
			.map(step -> new Rate(Days.of(step.tValueByName(Contracts.FROM)), percent(step))).toList();
		LocalDate day = debtDay(dossier);
		long small = steps.isEmpty() ? 0 : Cents.round(((Number) steps.get(steps.size() - 1).tValueByName(Contracts.AMOUNT)).doubleValue()) / 100;
		Loan loan = new Loan(day, cents(contract.tValueByName(REMAINING_DEBT)), rates.isEmpty() ? List.of(new Rate(day, BigDecimal.ZERO)) : rates, small);
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> postings = account == null ? List.of() : Payments.ofAccount(account);
			MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
			List<TLObject> payments = postings.stream().map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList();
			ContractPayments.preload(context, payments);
			payments = payments.stream().filter(payment -> !isInterest(payment)).toList();
			List<Movement> movements = new ArrayList<>();
			for (TLObject payment : payments) {
				Date paid = (Date) payment.tValueByName(Payments.DATE);
				if (paid != null) {
					movements.add(new Movement(Days.of(paid), Cents.sum(Payments.postings(payment).stream().filter(posting -> Payments.account(posting) == account).toList())));
				}
			}
			List<Statement<TLObject>> statements = documents.stream().map(Loans::statement).filter(Objects::nonNull)
				.filter(statement -> isComparable(statement.document(), dossier)).toList();
			return new LoanSheet<>(loan, movements, statements, known(context, dossier, payments));
		}
	}

	/** Whether the document states amounts in the currency of the loan. Most do not name one: it is that of the loan then. */
	static boolean isComparable(TLObject document, TLObject dossier) {
		Object currency = document.tValueByName(OpenInvoices.CURRENCY);
		return currency == null || currency.equals(Payments.accountOf(dossier).tValueByName(Payments.CURRENCY));
	}

	private static BigDecimal percent(TLObject step) {
		return new BigDecimal(step.tValueByName(INTEREST_RATE).toString());
	}

	private static long cents(Object amount) {
		return Cents.round(((Number) amount).doubleValue());
	}

	/** What the document states about a loan, <code>null</code> if something is missing for that. */
	static Statement<TLObject> statement(TLObject document) {
		AdvancePayments.Period period = AdvancePayments.Period.of((String) document.tValueByName(PERIOD));
		if (period == null || !(document.tValueByName(LOAN_INTEREST) instanceof Number interest) || !(document.tValueByName(REMAINING_DEBT) instanceof Number debt)) {
			return null;
		}
		Object state = document.tValueByName(LOAN_STATEMENT);
		return new Statement<>(document, period.first(), period.last(), cents(interest), cents(debt),
			state == ContractDocuments.state(ContractDocuments.SETTLED) ? Answer.TAKEN : state == ContractDocuments.state(ContractDocuments.DECLINED) ? Answer.LEFT : Answer.NONE);
	}

	/**
	 * What is known of the payments of a loan: the days the statements cover of the account it was last paid from.
	 *
	 * <p>
	 * An account without any statement is kept by hand: it is known until the end of the month of the last payment. If nothing was
	 * paid yet, all accounts of the area that have statements have to tell that.
	 * </p>
	 */
	private static Known known(PreloadContext context, TLObject dossier, List<TLObject> payments) {
		TLObject account = Payments.accountOf(dossier);
		TLObject last = payments.stream().filter(payment -> payment.tValueByName(Payments.DATE) != null && ContractPayments.paid(payment, account).cents() > 0)
			.max(Comparator.comparing((TLObject payment) -> (Date) payment.tValueByName(Payments.DATE)).thenComparing(TLObject::tIdLocal)).orElse(null);
		if (last == null) {
			TLObject area = Contracts.area(dossier);
			List<CoveredDays> all = area == null ? List.of() : area.tReferers(Payments.accountArea()).stream().map(other -> covered(context, other)).filter(days -> !days.isEmpty()).toList();
			return new KnownDays(all, null);
		}
		CoveredDays days = Payments.postings(last).stream().filter(posting -> !Payments.isAssigned(posting) && Payments.account(posting) != null)
			.map(posting -> covered(context, Payments.account(posting))).filter(covered -> !covered.isEmpty()).findFirst().orElse(null);
		LocalDate day = Days.of(last.tValueByName(Payments.DATE));
		return days == null ? new KnownDays(List.of(), day.withDayOfMonth(day.lengthOfMonth())) : new KnownDays(List.of(days), null);
	}

	/** The days of an account of a bank that its statements cover. */
	static CoveredDays covered(PreloadContext context, TLObject account) {
		List<TLObject> parts = BankRecords.bookedOn(account);
		AccountSheet.preload(context, parts);
		return AccountSheet.covered(parts);
	}

	/**
	 * The days known by statements, or by hand up to a day.
	 *
	 * <p>
	 * Nothing is booked on a weekend: a statement until the last Friday of a month tells of all of it.
	 * </p>
	 */
	private record KnownDays(List<CoveredDays> covered, LocalDate byHand) implements Known {

		@Override
		public LocalDate last() {
			return byHand != null ? byHand
				: covered.stream().map(days -> BankDays.onOrAfter(days.last().plusDays(1)).minusDays(1)).min(Comparator.naturalOrder()).orElse(null);
		}

		@Override
		public boolean covers(LocalDate from, LocalDate to) {
			if (byHand != null) {
				return !to.isAfter(byHand);
			}
			LocalDate first = BankDays.onOrAfter(from);
			LocalDate last = BankDays.onOrBefore(to);
			return !covered.isEmpty() && (last.isBefore(first) || covered.stream().allMatch(days -> days.covers(first, last)));
		}

	}

	/** The documents of an area that state something about its loans, by the dossier of the loan, the newest first. */
	private static Map<TLObject, List<TLObject>> documents(TLObject area) {
		if (area == null) {
			return Map.of();
		}
		Cache cache = cache();
		if (cache == null) {
			return findDocuments(area);
		}
		Map<TLObject, List<TLObject>> result = cache.documents().get(area);
		if (result == null) {
			result = findDocuments(area);
			cache.documents().put(area, result);
		}
		return result;
	}

	/** The documents of all areas with a state of a statement. */
	private static List<TLObject> allDocuments() {
		List<TLObject> result = new ArrayList<>();
		TLReference reference = Payments.part("scriniarius:Document", LOAN_STATEMENT);
		for (String state : List.of(ContractDocuments.COMPARED, ContractDocuments.SETTLED, ContractDocuments.DECLINED)) {
			result.addAll(Payments.referers(ContractDocuments.state(state), reference));
		}
		return result.stream().filter(TLObject::tValid).toList();
	}

	private static Map<TLObject, List<TLObject>> findDocuments(TLObject area) {
		Map<TLObject, List<TLObject>> result = new LinkedHashMap<>();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> documents = ContractDocuments.ofArea(context, allDocuments(), area);
			if (documents.isEmpty()) {
				return result;
			}
			ContractDocuments.preload(context, documents);
			for (String attribute : List.of(PERIOD, LOAN_INTEREST, REMAINING_DEBT, LOAN_STATEMENT)) {
				MetaElementUtil.preloadAttribute(context, documents, attribute);
			}
			// One that lacks what it must have is refused at the end of the commit.
			List<TLObject> loans = ContractPayments.contracts(context, area).stream()
				.filter(dossier -> isLoan(dossier) && Payments.accountOf(dossier) != null && isComplete(Contracts.contract(dossier))).toList();
			ContractLetters<TLObject> letters = new ContractLetters<>(documents.stream().sorted(ContractDocuments.NEWEST_FIRST).map(ContractDocuments::letter).toList(),
				loans.stream().map(ContractDocuments::contract).toList());
			letters.about().forEach((dossier, about) -> result.put(dossier, about));
		}
		return result;
	}

	private static boolean isComplete(TLObject contract) {
		List<TLObject> steps = Contracts.steps(contract);
		return !steps.isEmpty() && steps.stream().allMatch(step -> step.tValueByName(Contracts.FROM) != null && step.tValueByName(Contracts.AMOUNT) != null
			&& step.tValueByName(Contracts.INTERVAL) != null);
	}

	/** The loan the document is about, <code>null</code> if there is none or if nobody can tell. */
	static TLObject loanOf(TLObject document) {
		return documents((TLObject) document.tValueByName(Payments.AREA)).entrySet().stream().filter(entry -> entry.getValue().contains(document)).map(Map.Entry::getKey)
			.findFirst().orElse(null);
	}

	/** What came of the statement, <code>null</code> if it is not complete or about no loan. */
	static Compared<TLObject> compared(TLObject document, TLObject loan) {
		return loan == null ? null
			: sheet(loan).compared().stream().filter(compared -> compared.statement().document() == document).findFirst().orElse(null);
	}

	/**
	 * The statements of the area a person is to be asked about: for each loan the first one, since the answer changes what is
	 * calculated for those after it.
	 */
	static List<TLObject> asked(TLObject area) {
		return documents(area).keySet().stream().map(loan -> sheet(loan).asked()).filter(Objects::nonNull).map(compared -> compared.statement().document()).toList();
	}

	/** Whether the payment is the booking of an interest a lender has stated. It is no payment of anybody. */
	static boolean isInterest(TLObject payment) {
		if (!BankRecords.isFromDocument(payment)) {
			return false;
		}
		// Most are told without reading their sources: the line of the loan is that of the account the money comes from.
		List<TLObject> lines = Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting)).toList();
		return (lines.isEmpty() ? BankRecords.formerSources(payment).stream() : lines.stream().filter(Loans::isOfContract).flatMap(posting -> BankRecords.sources(posting).stream()))
			.anyMatch(source -> ROW_KEY.equals(BankRecords.key(source)));
	}

	/** Refuses to assign the interest of a loan to another account: that is chosen for the loan. */
	static void checkInterest(TLObject payment) {
		if (!isInterest(payment)) {
			return;
		}
		List<TLObject> assigned = Payments.assigned(payment);
		TLObject loan = Payments.postings(payment).stream().filter(posting -> !Payments.isAssigned(posting)).map(Payments::account).filter(Objects::nonNull).map(TLObject::tContainer)
			.filter(Loans::isLoan).findFirst().orElse(null);
		TLObject interest = loan == null ? null : interestDossier(loan);
		// If the loan or the dossier for the interest is gone, what is left goes at the end of the commit.
		if (interest != null && (assigned.size() != 1 || Payments.account(assigned.get(0)) != Payments.accountOf(interest)
			|| Payments.open(payment) != 0)) {
			throw new TopLogicException(I18NConstants.ERROR_INTEREST_OF_LOAN__DOSSIER.fill(loan));
		}
	}

	/** The document that states the interest, if the payment is one. */
	private static TLObject document(TLObject payment) {
		return Payments.postings(payment).stream().flatMap(posting -> BankRecords.sources(posting).stream()).filter(source -> ROW_KEY.equals(BankRecords.key(source)))
			.map(BankRecords::document).findFirst().orElse(null);
	}

	/** The changes of the debt of a loan no payment stands behind, in the order of the days. */
	static List<LoanSheet.Change> notBooked(TLObject dossier, Collection<TLObject> payments) {
		LoanSheet<TLObject> sheet = sheet(dossier);
		List<LoanSheet.Change> result = new ArrayList<>(sheet.changes());
		Set<TLObject> booked = new HashSet<>();
		payments.stream().filter(Loans::isInterest).map(Loans::document).forEach(booked::add);
		// Without a dossier for it, the interest is no expense, but it is owed all the same.
		sheet.compared().stream().filter(compared -> compared.outcome() == Outcome.BOOKED && compared.booked() != 0 && !booked.contains(compared.statement().document()))
			.forEach(compared -> result.add(new LoanSheet.Change(LoanSheet.Kind.INTEREST, compared.since(), compared.statement().to(), compared.booked())));
		result.sort(Comparator.comparing(LoanSheet.Change::day).thenComparing(LoanSheet.Change::kind));
		return result;
	}

	/** The account of a bank cannot be that of a contract. */
	private static boolean isOfContract(TLObject posting) {
		TLObject account = Payments.account(posting);
		return account != null && account.tValueByName(BankRecords.IBAN) == null;
	}

	/** What is to be booked for a document. */
	private record Booking(TLObject loan, TLObject interest, LocalDate day, long cents, String purpose) {
		// Pure value.
	}

	/**
	 * Gives each statement of a lender its booking, or takes it away.
	 *
	 * <p>
	 * To be called at the end of a commit. It may be called again: what is as it should be stays untouched.
	 * </p>
	 */
	static void settle() {
		Map<TLObject, List<TLObject>> byArea = new LinkedHashMap<>();
		for (TLObject document : allDocuments()) {
			TLObject area = (TLObject) document.tValueByName(Payments.AREA);
			if (area != null) {
				byArea.computeIfAbsent(area, x -> new ArrayList<>()).add(document);
			}
		}
		byArea.forEach((area, documents) -> {
			Map<TLObject, Booking> bookings = new LinkedHashMap<>();
			findDocuments(area).forEach((loan, about) -> {
				TLObject interest = interestDossier(loan);
				if (interest == null) {
					return;
				}
				for (Compared<TLObject> compared : calculate(loan, about).compared()) {
					if (compared.outcome() == Outcome.BOOKED && compared.booked() != 0) {
						bookings.put(compared.statement().document(), new Booking(Payments.accountOf(loan), Payments.accountOf(interest), compared.statement().to(), compared.booked(),
							Resources.getInstance().getString(I18NConstants.LOAN_INTEREST__FROM_TO.fill(Days.text(compared.since()), Days.text(compared.statement().to())))));
					}
				}
			});
			documents.forEach(document -> book(document, bookings.get(document)));
		});
	}

	/** Takes away the booking of a document that states nothing about a loan any more. */
	static void withdraw(TLObject document) {
		book(document, null);
	}

	private static void book(TLObject document, Booking booking) {
		Set<TLObject> payments = new LinkedHashSet<>();
		for (TLObject source : BankRecords.sourcesOf(document)) {
			TLObject owner = source.tContainer();
			if (ROW_KEY.equals(BankRecords.key(source)) && owner != null) {
				payments.add(Payments.isPayment(owner) ? owner : owner.tContainer());
			}
		}
		payments.remove(null);
		TLObject kept = null;
		for (TLObject payment : payments) {
			if (kept == null && booking != null && isBooked(payment, booking)) {
				kept = payment;
			} else {
				payment.tDelete();
			}
		}
		if (kept == null && booking != null) {
			create(document, booking);
		}
	}

	private static boolean isBooked(TLObject payment, Booking booking) {
		List<TLObject> postings = Payments.postings(payment);
		return postings.size() == 2 && booking.day().equals(Days.of(payment.tValueByName(Payments.DATE)))
			&& Payments.account(postings.get(0)) == booking.loan() && Cents.ofPosting(postings.get(0)) == -booking.cents()
			&& Payments.account(postings.get(1)) == booking.interest() && Cents.ofPosting(postings.get(1)) == booking.cents();
	}

	private static void create(TLObject document, Booking booking) {
		TLObject payment = BankRecords.create("Payment", null);
		payment.tUpdateByName(Payments.AREA, document.tValueByName(Payments.AREA));
		payment.tUpdateByName(BankRecords.FROM_DOCUMENT, Boolean.TRUE);
		payment.tUpdateByName(Payments.DATE, Days.stored(booking.day()));
		TLObject partner = Contracts.partner(Contracts.contract(booking.loan().tContainer()));
		payment.tUpdateByName(BankRecords.PAYEE, partner == null ? null : partner.tValueByName("name"));
		payment.tUpdateByName(BankRecords.PURPOSE, booking.purpose());
		TLObject debt = posting(payment, booking.loan(), -booking.cents());
		TLObject expense = posting(payment, booking.interest(), booking.cents());
		expense.tUpdateByName(Payments.ASSIGNED, Boolean.TRUE);
		payment.tUpdateByName(Payments.POSTINGS, List.of(debt, expense));
		BankRecords.addSource(debt, document, ROW_KEY, null);
		// No handler is called for what a handler creates.
		Payments.settle(payment);
	}

	private static TLObject posting(TLObject payment, TLObject account, long cents) {
		TLObject posting = BankRecords.create("Posting", payment);
		posting.tUpdateByName(Payments.ACCOUNT, account);
		posting.tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(cents)));
		return posting;
	}

}
