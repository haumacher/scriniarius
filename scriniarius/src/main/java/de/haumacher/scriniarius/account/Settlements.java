/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.BankImport.Undecided;
import de.haumacher.scriniarius.account.SettlementMatching.Decision;
import de.haumacher.scriniarius.account.SettlementMatching.Money;
import de.haumacher.scriniarius.account.SettlementMatching.Settlement;

/**
 * Makes one payment of the settlement of a security and the line of the bank account its money moved on, whichever comes first.
 *
 * <p>
 * A settlement without its money is {@link #isWaiting(TLObject) waiting}. That is nothing a person has to do anything about: the
 * statement of the bank account is still to come. Whenever something is booked, those that wait are compared with the lines of the
 * account they name ({@link SettlementMatching}). If several lines are possible, the document of the settlement asks, as a line of a
 * statement does that may be booked already.
 * </p>
 *
 * <p>
 * The joined payment is that of the bank account: it keeps what a person has written there. What the application, or nobody, has said
 * about what it is for is replaced by what the settlement says. When the settlement goes, it is an open payment again; when the statement
 * goes, the settlement waits again.
 * </p>
 */
final class Settlements {

	/** The IBAN of the account the money of a settlement goes through. */
	static final String ACCOUNT = "settlementAccount";

	/** The state of a payment that waits for its money. */
	static final String WAITING = "scriniarius:PaymentState#waiting";

	/** What the key of a line starts with that asks for the money of a settlement. */
	private static final String MONEY = "money ";

	private Settlements() {
		// Static utility.
	}

	/** Whether a document states what the payment is for: a trade, an income or a change of a holding. */
	static boolean isSettled(TLObject payment) {
		return Payments.postings(payment).stream().anyMatch(posting -> Portfolios.isOfSecurity(posting) && Transfers.isStated(posting));
	}

	/** Whether the payment is a settlement whose money is not booked yet. */
	static boolean isWaiting(TLObject payment) {
		return isSettled(payment) && Payments.postings(payment).stream().allMatch(Portfolios::isOfSecurity) && Payments.open(payment) != 0;
	}

	/**
	 * Whether the payment waits for money that no statement brings: it moved before the first statement of the account the settlement names, or if it
	 * names none, of all accounts of the area. That changes when older statements are added.
	 *
	 * @param firstDays
	 *        The first days found so far, by the IBAN of the account.
	 */
	static boolean isBeforeStatements(TLObject payment, Map<String, Optional<LocalDate>> firstDays) {
		TLObject document = isWaiting(payment) ? document(payment) : null;
		LocalDate day = Days.of(payment.tValueByName(Payments.DATE));
		if (document == null || day == null) {
			return false;
		}
		TLObject area = (TLObject) payment.tValueByName(Payments.AREA);
		String iban = (String) BankRecords.part(document).tValueByName(ACCOUNT);
		return firstDays.computeIfAbsent(iban == null ? "" : iban, x -> firstDay(accounts(area, iban)))
			.map(first -> Boolean.valueOf(day.plusDays(SettlementMatching.MAX_DAYS).isBefore(first))).orElse(Boolean.FALSE).booleanValue();
	}

	/** The first day a statement of one of the accounts covers. It reads the periods of their statements, no booking. */
	private static Optional<LocalDate> firstDay(List<TLObject> accounts) {
		try (PreloadContext context = new PreloadContext()) {
			return accounts.stream().map(account -> {
				List<TLObject> parts = BankRecords.bookedOn(account);
				AccountSheet.preload(context, parts);
				return AccountSheet.covered(parts);
			}).filter(days -> !days.isEmpty()).map(CoveredDays::first).min(Comparator.naturalOrder());
		}
	}

	/** The account with the IBAN. A document that does not say where the money goes may be about any account of a bank. */
	private static List<TLObject> accounts(TLObject area, String iban) {
		return iban != null ? BankRecords.withIban(area, iban)
			: Payments.objects(area.tReferers(Payments.accountArea())).stream().filter(account -> account.tValueByName(BankRecords.IBAN) != null).toList();
	}

	/** Refuses to assign the money of a settlement to anything else: the settlement says what it is for. */
	static void check(TLObject payment) {
		if (isSettled(payment) && Payments.assigned(payment).stream().anyMatch(posting -> !Portfolios.isOfSecurity(posting) && !Transfers.isStated(posting))) {
			throw new TopLogicException(I18NConstants.ERROR_SETTLED__DOCUMENT.fill(document(payment)));
		}
	}

	/** That what the source states cannot be changed. */
	static TopLogicException refused(TLObject source) {
		return new TopLogicException(I18NConstants.ERROR_SETTLED__DOCUMENT.fill(BankRecords.document(source)));
	}

	/** The document that says what the payment is for, <code>null</code> if there is none. */
	static TLObject document(TLObject payment) {
		return Payments.postings(payment).stream().filter(Portfolios::isOfSecurity).flatMap(posting -> BankRecords.sources(posting).stream())
			.map(BankRecords::document).findFirst().orElse(null);
	}

	/** The posting that tells most: the units, or else the income. */
	static TLObject main(TLObject payment) {
		List<TLObject> postings = Payments.postings(payment).stream().filter(Portfolios::isOfSecurity).toList();
		return postings.stream().filter(posting -> posting.tValueByName(Portfolios.QUANTITY) != null).findFirst().orElse(postings.get(0));
	}

	/** Gives a payment without a line of the bank account the texts of the settlement. */
	static void describe(TLObject payment) {
		texts(payment).forEach((name, text) -> BankRecords.update(payment, name, text));
	}

	/** What the settlement says for the payee and the purpose of the payment. */
	static Map<String, Object> texts(TLObject payment) {
		TLObject main = main(payment);
		TLObject dossier = Portfolios.securityOf(main).tContainer();
		Map<String, Object> result = new HashMap<>();
		result.put(BankRecords.PAYEE, dossier == null ? null : dossier.tValueByName(Portfolios.NAME));
		result.put(BankRecords.PURPOSE, main.tValueByName("bookingText"));
		return result;
	}

	/** Whether somebody has written another day, payee or purpose into a payment without a line of the bank account than the settlement says. */
	static boolean isChanged(TLObject payment) {
		return !changed(payment).isEmpty();
	}

	/** What somebody has written into a payment without a line of the bank account instead of what the settlement says. */
	private static Set<String> changed(TLObject payment) {
		Set<String> result = new HashSet<>();
		texts(payment).forEach((name, text) -> {
			if (!Objects.equals(payment.tValueByName(name), text) && (text != null || name.equals(BankRecords.PURPOSE))) {
				result.add(name);
			}
		});
		LocalDate day = Days.of(payment.tValueByName(Payments.DATE));
		if (days(payment).stream().noneMatch(stated -> stated.equals(day))) {
			result.add(Payments.DATE);
		}
		return result;
	}

	/** The day of the money, or else of the settlement, as each of its documents states it. */
	private static List<LocalDate> days(TLObject payment) {
		return BankRecords.sources(main(payment)).stream().map(source -> SecurityImport.lines(BankForms.read(BankRecords.part(BankRecords.document(source)))).get(BankRecords.key(source)))
			.filter(Objects::nonNull).map(BankLine::executedAt).filter(Objects::nonNull).toList();
	}

	/** The settlements of the area that wait for their money. */
	static List<TLObject> waiting(TLObject area) {
		TLReference state = Payments.part("scriniarius:Payment", Payments.STATE);
		return Payments.objects(((TLObject) TLModelUtil.resolveQualifiedName(WAITING)).tReferers(state)).stream()
			.filter(payment -> payment.tValid() && payment.tValueByName(Payments.AREA) == area).toList();
	}

	/**
	 * Looks for the money of all settlements of the area that wait for it.
	 *
	 * <p>
	 * Without any, it costs nothing. Otherwise, the database selects the lines of the accounts they name by their amounts.
	 * </p>
	 */
	static void match(TLObject area) {
		List<TLObject> waiting = waiting(area);
		if (waiting.isEmpty()) {
			return;
		}
		boolean uncommitted = ((DBKnowledgeBase) PersistencyLayer.getKnowledgeBase()).hasUncommittedChanges();
		Map<Object, List<TLObject>> byIban = waiting.stream().filter(payment -> document(payment) != null)
			.collect(Collectors.groupingBy(payment -> String.valueOf(BankRecords.part(document(payment)).tValueByName(ACCOUNT)), LinkedHashMap::new, Collectors.toList()));
		Map<TLObject, List<Undecided>> questions = new LinkedHashMap<>();
		waiting.stream().map(Settlements::document).filter(Objects::nonNull).forEach(document -> questions.put(document, new ArrayList<>()));
		byIban.forEach((iban, payments) -> {
			match(payments, accounts(area, "null".equals(iban) ? null : (String) iban), uncommitted, questions);
		});
		questions.forEach((document, open) -> ask(BankRecords.part(document), open));
	}

	private static void match(List<TLObject> payments, List<TLObject> accounts, boolean uncommitted, Map<TLObject, List<Undecided>> questions) {
		Set<Double> amounts = payments.stream().map(payment -> Double.valueOf(Cents.toAmount(Payments.open(payment)))).collect(Collectors.toSet());
		List<TLObject> lines;
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> found = accounts.stream().flatMap(account -> BankRecords.withAmounts(account, amounts, uncommitted).stream()).toList();
			BankRecords.preloadSources(context, found);
			lines = found.stream().filter(Settlements::isMoney).toList();
		}
		// One settlement a person has said a line is not for is compared without that line.
		List<TLObject> open = new ArrayList<>(payments);
		while (!open.isEmpty()) {
			TLObject first = open.get(0);
			Set<TLObject> excluded = excluded(first, lines);
			List<TLObject> together = open.stream().filter(payment -> excluded.equals(excluded(payment, lines))).toList();
			open.removeAll(together);
			List<TLObject> possible = lines.stream().filter(line -> line.tValid() && !excluded.contains(line) && isMoney(line)).toList();
			List<Decision> decided = SettlementMatching.decide(together.stream().map(Settlements::settlement).toList(), possible.stream().map(Settlements::money).toList());
			for (int n = 0; n < decided.size(); n++) {
				TLObject payment = together.get(n);
				Decision decision = decided.get(n);
				if (decision.line() >= 0) {
					join(payment, possible.get(decision.line()));
				} else if (!decision.choices().isEmpty()) {
					TLObject main = main(payment);
					questions.get(document(payment)).add(new Undecided(key(payment), Days.of(payment.tValueByName(Payments.DATE)), (String) payment.tValueByName(BankRecords.PAYEE),
						(String) main.tValueByName("bookingText"), Payments.open(payment), decision.choices().stream().map(index -> possible.get(index.intValue())).toList()));
				}
			}
		}
	}

	private static Set<TLObject> excluded(TLObject payment, List<TLObject> lines) {
		TLObject document = document(payment);
		return lines.stream().filter(TLObject::tValid).filter(line -> line.tContainer() != null && Payments.objects(line.tContainer().tValueByName(Payments.NOT_INVOICES)).contains(document))
			.collect(Collectors.toCollection(LinkedHashSet::new));
	}

	private static String key(TLObject payment) {
		return MONEY + BankRecords.sources(main(payment)).stream().map(BankRecords::key).findFirst().orElse("");
	}

	/** Whether the line may be the money of a settlement: it is not that of another one, and no transfer between two accounts of the bank. */
	private static boolean isMoney(TLObject line) {
		TLObject payment = line.tContainer();
		return payment != null && !Payments.isAssigned(line) && Payments.postings(payment).stream()
			.noneMatch(other -> other != line && (Portfolios.isOfSecurity(other) || Transfers.isStated(other) || !Payments.isAssigned(other)));
	}

	private static Settlement settlement(TLObject payment) {
		TLObject main = main(payment);
		TLObject security = Portfolios.securityOf(main);
		LocalDate day = Days.of(payment.tValueByName(Payments.DATE));
		LocalDate traded = Days.of(main.tValueByName(BankRecords.BOOKING_DATE));
		String type = (String) BankRecords.part(document(payment)).tValueByName("documentType");
		return new Settlement(Payments.open(payment), traded == null || traded.isAfter(day) ? day : traded, day, (String) security.tValueByName(Portfolios.ISIN),
			(String) security.tValueByName(Portfolios.WKN), security.tContainer() == null ? null : (String) security.tContainer().tValueByName(Portfolios.NAME),
			(String) main.tValueByName("reference"), type == null ? null : type.replaceFirst(":.*", ""));
	}

	private static Money money(TLObject line) {
		TLObject payment = line.tContainer();
		boolean isStated = Transfers.isStated(line);
		Object day = Stream.of(line.tValueByName(BankRecords.VALUE_DATE), line.tValueByName(BankRecords.BOOKING_DATE), payment.tValueByName(Payments.DATE))
			.filter(Objects::nonNull).findFirst().orElse(null);
		String text = Stream.of(line.tValueByName(BankRecords.PURPOSE), line.tValueByName("bookingText"), line.tValueByName("reference"), line.tValueByName("endToEndReference"),
			isStated ? null : payment.tValueByName(BankRecords.PURPOSE)).filter(Objects::nonNull).map(String::valueOf).collect(Collectors.joining("\n"));
		boolean isFree = Payments.assigned(payment).isEmpty() || payment.tValueByName(AutomaticAssignment.BECAUSE) != null;
		return new Money(Cents.ofPosting(line), Days.of(day), (String) (isStated ? line.tValueByName("counterparty") : payment.tValueByName(BankRecords.PAYEE)), text, isFree);
	}

	/** Shows the questions about the money at the document of the settlement. */
	private static void ask(TLObject part, List<Undecided> open) {
		BankImport.storeUndecided(part, open, line -> !BankRecords.key(line).startsWith(MONEY));
		Object state = part.tValueByName(Payments.STATE);
		if (state == BankRecords.state("booked") || state == BankRecords.state("undecided")) {
			BankRecords.update(part, Payments.STATE,
				BankRecords.state(BankRecords.undecided(part).isEmpty() ? "booked" : "undecided"));
		}
	}

	/** Whether the line asks for the money of a settlement. */
	static boolean isQuestion(String key) {
		return key.startsWith(MONEY);
	}

	/**
	 * Takes the decision of a person about the money of a settlement.
	 *
	 * @param line
	 *        The line of the bank account, <code>null</code> if none of the choices is it.
	 */
	static void decide(TLObject document, TLObject question, TLObject line) {
		String key = BankRecords.key(question);
		TLObject payment = waiting((TLObject) document.tValueByName(Payments.AREA)).stream().filter(other -> document(other) == document && key(other).equals(key))
			.findFirst().orElse(null);
		if (payment != null && line != null) {
			join(payment, line);
		} else {
			for (TLObject candidate : Payments.objects(question.tValueByName(BankRecords.CANDIDATES))) {
				if (candidate.tContainer() != null) {
					exclude(candidate.tContainer(), document);
				}
			}
		}
		ask(BankRecords.part(document), List.of());
		match((TLObject) document.tValueByName(Payments.AREA));
	}

	private static void exclude(TLObject payment, TLObject document) {
		Set<TLObject> documents = new LinkedHashSet<>(Payments.objects(payment.tValueByName(Payments.NOT_INVOICES)));
		if (documents.add(document)) {
			payment.tUpdateByName(Payments.NOT_INVOICES, documents);
		}
	}

	/** Puts what the settlement says into the payment of the line. */
	private static void join(TLObject settlement, TLObject line) {
		TLObject payment = line.tContainer();
		List<TLObject> parts = Payments.postings(settlement);
		List<TLObject> before = Payments.postings(payment);
		Set<String> changed = changed(settlement);
		// Who has entered the payment of the money, or changed it, has written that there.
		changed.removeAll(Transfers.isStated(line) ? BankValues.changed(payment, line) : BankValues.OF_PAYMENT);
		settlement.tUpdateByName(Payments.POSTINGS, List.of());
		payment.tUpdateByName(Payments.POSTINGS, Stream.concat(Stream.of(line), parts.stream()).toList());
		before.stream().filter(posting -> posting != line).forEach(TLObject::tDelete);
		keep(settlement, payment);
		changed.forEach(name -> payment.tUpdateByName(name, settlement.tValueByName(name)));
		settlement.tDelete();
		for (String name : List.of(AutomaticAssignment.BECAUSE, AutomaticAssignment.BY_INVOICE, AutomaticAssignment.DECIDED)) {
			BankRecords.update(payment, name, null);
		}
		Payments.settle(payment);
	}

	/** Keeps what a person has added to a payment that goes. */
	private static void keep(TLObject from, TLObject into) {
		String notes = (String) into.tValueByName(NOTES);
		String further = (String) from.tValueByName(NOTES);
		if (further != null && !further.isBlank()) {
			into.tUpdateByName(NOTES, notes == null || notes.isBlank() ? further : notes + "\n" + further);
		}
		for (String name : List.of(Payments.DOSSIERS, Payments.NOT_INVOICES, Payments.ONLY_ONCE)) {
			Set<TLObject> values = new LinkedHashSet<>(Payments.objects(into.tValueByName(name)));
			if (values.addAll(Payments.objects(from.tValueByName(name)))) {
				into.tUpdateByName(name, values);
			}
		}
		if (isInvoiceChosen(from) && !isInvoiceChosen(into)) {
			into.tUpdateByName(Payments.INVOICE, from.tValueByName(Payments.INVOICE));
		}
		if (!BankRecords.isFromDocument(from)) {
			into.tUpdateByName(BankRecords.FROM_DOCUMENT, Boolean.FALSE);
		}
	}

	private static boolean isInvoiceChosen(TLObject payment) {
		return payment.tValueByName(Payments.INVOICE) != null && !Boolean.TRUE.equals(payment.tValueByName(AutomaticAssignment.BY_INVOICE));
	}

	private static final String NOTES = "notes";

	/** Takes the line of the bank account out of the payment: it is an open one of its own, and the settlement waits again. What a person has written stays with that. */
	static void release(TLObject payment, TLObject line) {
		Set<String> changed = BankValues.changed(payment, line);
		payment.tUpdateByName(Payments.POSTINGS, Payments.postings(payment).stream().filter(posting -> posting != line).toList());
		Transfers.separate(line, payment);
		BankRecords.update(line.tContainer(), AutomaticAssignment.DECIDED, null);
		texts(payment).forEach((name, text) -> {
			if (!changed.contains(name)) {
				BankRecords.update(payment, name, text);
			}
		});
		if (!changed.contains(Payments.DATE)) {
			days(payment).stream().findFirst().ifPresent(day -> BankRecords.update(payment, Payments.DATE, Days.stored(day)));
		}
		Payments.settle(payment);
	}

	/** Separates a line of the bank account from a settlement that was joined with it wrongly. It is never joined with that one again. */
	static void separate(TLObject payment) {
		TLObject document = document(payment);
		TLObject line = Payments.postings(payment).stream().filter(posting -> !Portfolios.isOfSecurity(posting)).findFirst().orElse(null);
		if (document == null || line == null) {
			throw new TopLogicException(I18NConstants.ERROR_NOT_JOINED__PAYMENT.fill(payment));
		}
		release(payment, line);
		exclude(line.tContainer(), document);
		match((TLObject) payment.tValueByName(Payments.AREA));
	}

	/**
	 * Makes one payment of the two notices of an exchange, see {@link Exchanges}. The one of the units that go stays.
	 *
	 * <p>
	 * It looks at all transfers of units there are. They are rare.
	 * </p>
	 */
	static void joinExchange(TLObject payment) {
		if (!isSide(payment)) {
			return;
		}
		TLObject own = Payments.postings(payment).get(0);
		TLObject portfolio = Portfolios.above(Payments.account(own).tContainer());
		List<TLObject> others = Payments.referers(Portfolios.movementNamed(Portfolios.TRANSFER), Payments.part("scriniarius:Posting", Portfolios.MOVEMENT)).stream()
			.filter(posting -> posting.tValid() && posting != own && posting.tContainer() != null && isSide(posting.tContainer()))
			.filter(posting -> Payments.account(posting) != Payments.account(own) && Portfolios.above(Payments.account(posting).tContainer()) == portfolio).toList();
		int found = Exchanges.partner(side(own), others.stream().map(Settlements::side).toList());
		if (found < 0) {
			return;
		}
		TLObject other = others.get(found);
		TLObject out = Units.of(own.tValueByName(Portfolios.QUANTITY)) < 0 ? own : other;
		TLObject in = out == own ? other : own;
		TLObject kept = out.tContainer();
		TLObject gone = in.tContainer();
		gone.tUpdateByName(Payments.POSTINGS, List.of());
		kept.tUpdateByName(Payments.POSTINGS, List.of(out, in));
		keep(gone, kept);
		gone.tDelete();
		Payments.settle(kept);
	}

	private static boolean isSide(TLObject payment) {
		List<TLObject> postings = Payments.postings(payment);
		return postings.size() == 1 && Portfolios.TRANSFER.equals(Portfolios.movement(postings.get(0))) && Cents.ofPosting(postings.get(0)) == 0;
	}

	private static Exchanges.Side side(TLObject posting) {
		TLObject account = Payments.account(posting);
		return new Exchanges.Side((String) account.tValueByName(Portfolios.ISIN), (String) account.tValueByName(Portfolios.WKN), Units.of(posting.tValueByName(Portfolios.QUANTITY)),
			Days.of(posting.tContainer().tValueByName(Payments.DATE)), (String) posting.tValueByName(BankRecords.PURPOSE));
	}

	/** The documents that state postings on the account of a security, or for it. */
	static List<TLObject> documentsOn(TLObject account) {
		return Stream.concat(Payments.ofAccount(account).stream(), Portfolios.about(account).stream()).filter(Portfolios::isOfSecurity)
			.flatMap(posting -> BankRecords.sources(posting).stream()).map(BankRecords::document).distinct().toList();
	}

	/** The account was deleted: the settlement cannot be booked without it, and waits until it is read again. */
	static void accountLost(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (part == null) {
			return;
		}
		BankImport.clearUndecided(part);
		BankRecords.withdraw(BankRecords.sourcesOf(document));
		BankImport.conclude(part, "failed", List.of(I18NConstants.NOT_BOOKED_ACCOUNT_DELETED));
	}

}
