/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.account.BankImport.Undecided;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting.Security;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Books what a document of a bank states about the securities of a portfolio.
 *
 * <p>
 * The portfolio is the one of the area with the stated number. If there is none, the document waits for it, as a statement does for
 * its account. A security, and the accounts for income, fees and taxes, are created when something is booked on them for the first
 * time.
 * </p>
 *
 * <p>
 * The settlement of a trade or an income is a payment without the money: the units with what they have cost, the fees, the taxes, the
 * income. The money is on the statement of the bank account and nowhere else, so nothing is booked there. {@link Settlements} brings
 * both together, whichever comes first. A notice of units that come or go without a trade is a payment of no amount.
 * </p>
 *
 * <p>
 * A document that states what the portfolio holds books nothing. What it says is stored, and {@link SecuritySheet} compares it with
 * the bookings.
 * </p>
 *
 * <p>
 * Each posting has the document as a source, with a key that is the same whenever the document is read again. So the posting is found
 * again and stays with the payment it has been joined with. A trade that another document states already, or that a person has entered,
 * is recognized by the security, the day, the units and the amount.
 * </p>
 */
final class SecurityImport {

	/** What the key of a line starts with that asks whether a booking a person has entered is the one of the document. */
	private static final String TRADE = "trade ";

	private static final String BOOKING_TEXT = "bookingText";

	private static final String REFERENCE = "reference";

	private static final String EXECUTION_TIME = "executionTime";

	/**
	 * A posting as the document states it.
	 *
	 * @param security
	 *        The security it is on or for.
	 * @param quantity
	 *        The units, <code>null</code> for a posting on another account.
	 */
	private record Part(String key, TLObject account, TLObject security, long cents, Double quantity, String movement, ProposedPosting stated) {

		boolean isSame(TLObject posting) {
			return Payments.account(posting) == account && Portfolios.securityOf(posting) == security && Cents.ofPosting(posting) == cents
				&& (quantity == null ? posting.tValueByName(Portfolios.QUANTITY) == null
					: Units.isSame(quantity.doubleValue(), Units.of(posting.tValueByName(Portfolios.QUANTITY))))
				&& Objects.equals(movement, Portfolios.movement(posting));
		}

	}

	/** A transaction of the document that cannot be booked. */
	private static final class Refused extends Exception {

		final transient ResKey _reason;

		Refused(ResKey reason) {
			super(null, null, false, false);
			_reason = reason;
		}

	}

	private final TLObject _document;

	private final TLObject _part;

	private final ParseResult _result;

	private final TLObject _portfolio;

	private final Map<String, TLObject> _decisions;

	/** The keys of the settlements whose payment a person has deleted. */
	private final Set<String> _deleted;

	/** The securities of the portfolio, with those that are created. */
	private final List<TLObject> _securities;

	private final Map<String, TLObject> _own = new LinkedHashMap<>();

	private final Set<TLObject> _present = new HashSet<>();

	private final List<Undecided> _undecided = new ArrayList<>();

	private SecurityImport(TLObject document, TLObject part, ParseResult result, TLObject portfolio, Map<String, TLObject> decisions, Set<String> deleted) {
		_document = document;
		_deleted = deleted;
		_part = part;
		_result = result;
		_portfolio = portfolio;
		_decisions = decisions;
		_securities = new ArrayList<>(Portfolios.securities(portfolio));
	}

	/** Books the document without the settlements with the deleted keys, or lets it wait for its portfolio. Its checks have passed. */
	static void book(TLObject document, TLObject part, ParseResult result, Map<String, TLObject> decisions, Set<String> deleted) {
		TLObject booked = BankRecords.portfolio(part);
		TLObject portfolio = booked == null ? portfolio(document, (String) part.tValueByName(BankRecords.STATED_ACCOUNT)) : booked;
		if (portfolio == null) {
			if (result.transactions().isEmpty() && result.snapshots().isEmpty()) {
				BankImport.conclude(part, "nothingToBook", List.of());
				return;
			}
			((TLObject) document.tValueByName(Payments.AREA)).tTouch();
			lost(part);
			return;
		}
		try {
			new SecurityImport(document, part, result, portfolio, decisions, deleted).book();
		} catch (Refused ex) {
			BankImport.conclude(part, "failed", List.of(ex._reason));
			return;
		}
		if (booked == null) {
			BankRecords.update(part, Portfolios.PORTFOLIO, portfolio);
			BankImport.file(document, dossierOf(document));
		}
		// Two documents about one portfolio at the same time would not see each other's bookings.
		Portfolios.portfolio(portfolio).tTouch();
		Settlements.match((TLObject) document.tValueByName(Payments.AREA));
	}

	/** Has the bookings of the settlements that are the same follow the texts and days another parser reads in the document, with their new keys. */
	static void follow(TLObject document, BankForm before, BankForm form, boolean isSameFile) {
		Map<String, String> keys = postings(before, form, same(before, form, isSameFile));
		Map<String, BankLine> former = lines(before);
		Map<String, BankLine> now = lines(form);
		Map<TLObject, Map<String, BankLine>> documents = new HashMap<>();
		for (TLObject source : BankRecords.sourcesOf(document)) {
			String key = BankRecords.key(source);
			if (keys.get(key) == null) {
				continue;
			}
			BankLine line = former.get(key);
			BankLine current = now.get(keys.get(key));
			boolean follows = BankValues.follow(source, line, current, documents);
			BankRecords.update(source, BankRecords.ROW_KEY, current.key());
			if (!follows) {
				continue;
			}
			TLObject posting = source.tContainer();
			TLObject payment = posting.tContainer();
			// If the money is there, the payment says what the line of the bank account does.
			if (payment != null && BankRecords.isFromDocument(payment) && Payments.postings(payment).stream().allMatch(Portfolios::isOfSecurity) && Settlements.main(payment) == posting) {
				BankValues.correct(payment, Payments.DATE, Days.stored(line.executedAt()), Days.stored(current.executedAt()));
				BankValues.correct(payment, BankRecords.PAYEE, security(line.posting()).name(), security(current.posting()).name());
				BankValues.correct(payment, BankRecords.PURPOSE, line.posting().bankAttributes().get(BOOKING_TEXT), current.posting().bankAttributes().get(BOOKING_TEXT));
			}
		}
	}

	/** What each posting of the settlements says, with the day its payment has, by what tells it from all others. */
	static Map<String, BankLine> lines(BankForm form) {
		List<ProposedTransaction> transactions = form.result().transactions();
		Map<String, BankLine> result = new HashMap<>();
		for (int n = 0; n < transactions.size(); n++) {
			ProposedTransaction transaction = transactions.get(n);
			List<ProposedPosting> postings = booked(transaction);
			List<String> keys = keys(postings, n);
			for (int m = 0; m < postings.size(); m++) {
				ProposedPosting posting = postings.get(m);
				Map<String, Object> stated = new HashMap<>(posting.bankAttributes());
				if (transaction.executedAt() != null) {
					stated.putIfAbsent(BankRecords.BOOKING_DATE, transaction.executedAt());
				}
				String text = text(form.kind(), transaction, posting, postings.size());
				if (text != null) {
					stated.putIfAbsent(BOOKING_TEXT, text);
				}
				result.put(keys.get(m), new BankLine(new ProposedPosting(posting.account(), posting.amount(), posting.value(), null, keys.get(m), null, stated, posting.instrument()),
					dayOf(form.settlements().get(n)), null));
			}
		}
		return result;
	}

	static LocalDate dayOf(BankForm.Settlement settlement) {
		return settlement.paymentDay() == null ? settlement.day() : settlement.paymentDay();
	}

	/**
	 * The sources with the document whose settlement the other reading does not have any more. The payment of one that is the same stays and is changed, also if units, amounts or
	 * the security are others, unless another document states it with the former ones, or has brought a payment with the new ones already.
	 */
	static List<TLObject> lost(TLObject document, BankForm before, BankForm form, boolean isSameFile) {
		List<TLObject> sources = BankRecords.sourcesOf(document);
		Map<Integer, Integer> same = same(before, form, isSameFile);
		List<ProposedTransaction> transactions = before.result().transactions();
		same.entrySet().removeIf(pair -> {
			int n = pair.getKey().intValue();
			List<String> keys = keys(booked(transactions.get(n)), n);
			return !before.settlements().get(n).hasSameFigures(form.settlements().get(pair.getValue().intValue()))
				&& (sources.stream().filter(source -> keys.contains(BankRecords.key(source))).anyMatch(SecurityImport::isStatedElsewhere)
					|| isBookedElsewhere(document, form, pair.getValue().intValue()));
		});
		// One of a former version has no settlements.
		Set<String> kept = before.settlements().isEmpty() ? lines(form).keySet() : postings(before, form, same).keySet();
		return sources.stream().filter(source -> !kept.contains(BankRecords.key(source))).toList();
	}

	private static boolean isStatedElsewhere(TLObject source) {
		TLObject posting = source.tContainer();
		return posting != null && !Payments.isPayment(posting) && BankRecords.sources(posting).stream().anyMatch(other -> BankRecords.document(other) != BankRecords.document(source));
	}

	/** Whether only other documents have brought a payment that says what the settlement does. */
	private static boolean isBookedElsewhere(TLObject document, BankForm form, int index) {
		ProposedTransaction transaction = form.result().transactions().get(index);
		List<ProposedPosting> postings = booked(transaction);
		Security about = transaction.postings().stream().map(SecurityImport::security).filter(Objects::nonNull).findFirst().orElse(null);
		TLObject portfolio = BankRecords.portfolio(BankRecords.part(document));
		TLObject security = about == null || portfolio == null ? null : Portfolios.find(Portfolios.securities(portfolio), about.isin(), about.wkn());
		if (security == null || postings.isEmpty()) {
			return false;
		}
		String key = mainKey(postings, index);
		ProposedPosting posting = postings.get(keys(postings, index).indexOf(key));
		boolean isPosition = isPosition(posting);
		TLObject account = isPosition ? security : Portfolios.categories(security).get(role(posting.account()));
		if (account == null) {
			return false;
		}
		Part main = new Part(key, account, security, Cents.round(posting.value().doubleValue()), isPosition ? Double.valueOf(posting.amount().doubleValue()) : null,
			isPosition ? movement(transaction, posting) : null, posting);
		return candidates(main).stream().anyMatch(other -> main.isSame(other) && isStatedAlready(main, transaction.executedAt(), other)
			&& BankRecords.sources(other).stream().noneMatch(source -> BankRecords.document(source) == document));
	}

	/** The postings about the security with the same units, or those of the income with the same amount. */
	private static List<TLObject> candidates(Part main) {
		return (main.quantity() == null ? BankRecords.withAmounts(main.account(), Set.of(Double.valueOf(Cents.toAmount(main.cents()))), true)
			: BankRecords.withValues(main.account(), Portfolios.QUANTITY, Set.of(main.quantity()), true)).stream()
				.filter(posting -> posting.tContainer() != null && main.security() == Portfolios.securityOf(posting) && Objects.equals(main.movement(), Portfolios.movement(posting))).toList();
	}

	/** The keys of the main postings of the settlements, <code>null</code> for one without any. */
	static List<String> mainKeys(BankForm form) {
		List<ProposedTransaction> transactions = form.result().transactions();
		return IntStream.range(0, transactions.size()).mapToObj(n -> mainKey(booked(transactions.get(n)), n)).toList();
	}

	/** The keys of the main postings of the settlements that are the same ones in both readings. */
	static Map<String, String> mainKeys(BankForm before, BankForm form, boolean isSameFile) {
		List<String> former = mainKeys(before);
		List<String> now = mainKeys(form);
		Map<String, String> result = new HashMap<>();
		same(before, form, isSameFile).forEach((n, m) -> result.put(former.get(n.intValue()), now.get(m.intValue())));
		return result;
	}

	/** The key of the line or settlement the question is about. */
	static String keyOf(TLObject question) {
		String key = BankRecords.key(question);
		return key.startsWith(TRADE) ? key.substring(TRADE.length()) : key;
	}

	/** Whether the settlements with the keys, before and now, are about the same security with the same units and amounts, and in another file also of the same day. */
	static BiPredicate<String, String> sameFigures(BankForm before, BankForm form, boolean isSameFile) {
		List<String> former = mainKeys(before);
		List<String> now = mainKeys(form);
		return (key, other) -> {
			BankForm.Settlement settlement = before.settlements().get(former.indexOf(key));
			BankForm.Settlement current = form.settlements().get(now.indexOf(other));
			return settlement.hasSameFigures(current) && (isSameFile || Objects.equals(settlement.day(), current.day()));
		};
	}

	/** Whether each settlement has one counterpart with the same units and amounts, besides those whose payment a person has deleted. */
	static boolean isSame(BankForm before, BankForm form, BankImport.Deleted deleted, boolean isSameFile) {
		if (before.settlements().isEmpty() && form.settlements().isEmpty()) {
			return true;
		}
		Map<Integer, Integer> same = new HashMap<>(same(before, form, isSameFile));
		// A settlement without any posting has no key.
		List<String> former = mainKeys(before).stream().map(String::valueOf).toList();
		List<String> now = mainKeys(form).stream().map(String::valueOf).toList();
		same.keySet().removeIf(n -> deleted.former().contains(former.get(n.intValue())));
		return IntStream.range(0, former.size()).filter(n -> !deleted.former().contains(former.get(n))).boxed()
			.allMatch(n -> same.containsKey(n) && before.settlements().get(n.intValue()).hasSameFigures(form.settlements().get(same.get(n).intValue())))
			&& IntStream.range(0, now.size()).boxed().allMatch(m -> same.containsValue(m) || deleted.keys().contains(now.get(m.intValue())));
	}

	/** The key of the posting that tells most: the units, or else the first one. */
	private static String mainKey(List<ProposedPosting> postings, int index) {
		int main = IntStream.range(0, postings.size()).filter(n -> isPosition(postings.get(n))).findFirst().orElse(0);
		return postings.isEmpty() ? null : keys(postings, index).get(main);
	}

	/**
	 * The settlements that are the same ones in both readings, by their places.
	 *
	 * <p>
	 * They are all the same if all amounts and units are. Else, those are that the bank gives the same key, or the same day, security, amounts and units. Of the others in the same
	 * file, those are that are the only one of their security and kind, or if there are as many as before, at the same place.
	 * </p>
	 *
	 * @param isSameFile
	 *        Whether both were read in the same file.
	 */
	static Map<Integer, Integer> same(BankForm before, BankForm form, boolean isSameFile) {
		List<BankForm.Settlement> former = before.settlements();
		List<BankForm.Settlement> now = form.settlements();
		Map<Integer, Integer> result = new HashMap<>();
		if (isSameFile && former.size() == now.size() && IntStream.range(0, now.size()).allMatch(n -> former.get(n).hasSameFigures(now.get(n)))) {
			IntStream.range(0, now.size()).forEach(n -> result.put(Integer.valueOf(n), Integer.valueOf(n)));
			return result;
		}
		pair(result, former, now, (n, m) -> former.get(n).units().key() != null && former.get(n).units().key().equals(now.get(m).units().key()));
		pair(result, former, now, (n, m) -> Objects.equals(former.get(n).day(), now.get(m).day()) && former.get(n).hasSameFigures(now.get(m)));
		if (isSameFile) {
			pair(result, former, now, (n, m) -> former.get(n).kind() == now.get(m).kind() && nameOf(former.get(n)).equals(nameOf(now.get(m))));
			pair(result, former, now, (n, m) -> former.size() == now.size() && n.equals(m));
		}
		return result;
	}

	/** Adds those of the others that fit, if there is no doubt which one. */
	private static void pair(Map<Integer, Integer> result, List<BankForm.Settlement> before, List<BankForm.Settlement> now, BiPredicate<Integer, Integer> isSame) {
		List<Integer> former = IntStream.range(0, before.size()).boxed().filter(n -> !result.containsKey(n)).toList();
		List<Integer> added = IntStream.range(0, now.size()).boxed().filter(m -> !result.containsValue(m)).toList();
		for (Integer n : former) {
			List<Integer> fitting = added.stream().filter(m -> isSame.test(n, m)).toList();
			if (fitting.size() == 1 && former.stream().filter(other -> isSame.test(other, fitting.get(0))).count() == 1) {
				result.put(n, fitting.get(0));
			}
		}
	}

	private static String nameOf(BankForm.Settlement settlement) {
		return settlement.units().security() == null ? "" : nameOf(settlement.units().security());
	}

	/**
	 * What tells the postings of the settlements from all others now, by what did before: the main one is the same, and of the others the first tax, the second one and so on.
	 * <code>null</code> for one that is not stated any more.
	 */
	private static Map<String, String> postings(BankForm before, BankForm form, Map<Integer, Integer> same) {
		List<ProposedTransaction> transactions = before.result().transactions();
		List<ProposedTransaction> current = form.result().transactions();
		Map<String, String> result = new HashMap<>();
		same.forEach((n, m) -> {
			List<ProposedPosting> former = booked(transactions.get(n.intValue()));
			List<ProposedPosting> now = booked(current.get(m.intValue()));
			List<String> keys = keys(former, n.intValue());
			List<String> added = keys(now, m.intValue());
			List<String> numbered = numbered(former);
			String formerMain = mainKey(former, n.intValue());
			String main = mainKey(now, m.intValue());
			for (int k = 0; k < former.size(); k++) {
				int place = numbered(now).indexOf(numbered.get(k));
				String key = place < 0 ? null : added.get(place);
				result.put(keys.get(k), keys.get(k).equals(formerMain) ? main : Objects.equals(key, main) ? null : key);
			}
		});
		return result;
	}

	/** What the security is found by, or else its name. */
	static String nameOf(Security security) {
		return Stream.of(security.isin(), security.wkn(), security.name()).filter(Objects::nonNull).findFirst().orElse("");
	}

	private static boolean isPosition(ProposedPosting posting) {
		return posting.account() instanceof AccountRef.DepotPosition;
	}

	/** The postings of a settlement without that of the money. */
	private static List<ProposedPosting> booked(ProposedTransaction transaction) {
		return transaction.postings().stream().filter(posting -> role(posting.account()) != null).toList();
	}

	/** What tells them from all others. */
	private static List<String> keys(List<ProposedPosting> postings, int index) {
		List<String> numbered = numbered(postings.stream().filter(posting -> posting.sourceLineHash() == null).toList());
		Iterator<String> places = numbered.iterator();
		return postings.stream().map(posting -> posting.sourceLineHash() != null ? posting.sourceLineHash() : index + "/" + places.next()).toList();
	}

	/** What they are for, and the how many-th they are of that. */
	private static List<String> numbered(List<ProposedPosting> postings) {
		Map<String, Integer> numbers = new HashMap<>();
		return postings.stream().map(posting -> role(posting.account()) + "/" + numbers.merge(role(posting.account()), Integer.valueOf(1), Integer::sum)).toList();
	}

	/** The document waits for its portfolio. */
	static void lost(TLObject part) {
		Object number = part.tValueByName(BankRecords.STATED_ACCOUNT);
		BankImport.conclude(part, "noAccount",
			List.of(number == null ? I18NConstants.NOT_BOOKED_NO_PORTFOLIO : I18NConstants.NOT_BOOKED_UNKNOWN_PORTFOLIO__NUMBER.fill(number)));
	}

	/** The portfolio with the number, or if the document names none, the one it is in. */
	static TLObject portfolio(TLObject document, String number) {
		Collection<TLObject> found = number != null ? Portfolios.withNumber((TLObject) document.tValueByName(Payments.AREA), number)
			: new LinkedHashSet<>(Payments.objects(document.tValueByName(Payments.DOSSIERS)).stream().map(Portfolios::above).filter(Objects::nonNull).toList());
		return found.size() == 1 ? found.iterator().next() : null;
	}

	/**
	 * The dossier a document about securities belongs into: that of its security, or that of the portfolio if it is about several.
	 * <code>null</code> if the portfolio is not known.
	 */
	static TLObject dossierOf(TLObject document) {
		TLObject part = BankRecords.part(document);
		TLObject portfolio = BankRecords.portfolio(part);
		if (portfolio == null) {
			return portfolio(document, (String) part.tValueByName(BankRecords.STATED_ACCOUNT));
		}
		Set<TLObject> securities = new LinkedHashSet<>();
		for (TLObject source : BankRecords.sourcesOf(document)) {
			TLObject owner = source.tContainer();
			if (owner != null && !Payments.isPayment(owner) && Portfolios.securityOf(owner) != null) {
				securities.add(Portfolios.securityOf(owner));
			}
		}
		if (part.tValueByName("kind") instanceof TLClassifier kind && kind.getName().equals("holding")) {
			BankRecords.positions(part).stream().map(position -> (TLObject) position.tValueByName(Portfolios.SECURITY)).filter(Objects::nonNull)
				.forEach(securities::add);
		}
		return securities.size() == 1 ? securities.iterator().next().tContainer() : portfolio;
	}

	static final String POSITIONS = "positions";

	/** Books the documents that wait for the portfolio: those with its number, and those in it that name none. */
	static void bookWaiting(TLObject dossier) {
		Object area = dossier.tValueByName(Payments.AREA);
		String number = Portfolios.normalize(Portfolios.portfolio(dossier).tValueByName(Portfolios.NUMBER));
		BankRecords.waiting().stream().filter(part -> !BankRecords.isOfAccount(part)).filter(part -> {
			TLObject document = part.tContainer();
			if (document == null || document.tValueByName(Payments.AREA) != area) {
				return false;
			}
			Object stated = part.tValueByName(BankRecords.STATED_ACCOUNT);
			return stated != null ? number.equals(Portfolios.normalize(stated))
				: Payments.objects(document.tValueByName(Payments.DOSSIERS)).stream().anyMatch(other -> Portfolios.above(other) == dossier);
		}).sorted(Comparator.comparing((TLObject part) -> Days.of(part.tValueByName("to")), Comparator.nullsLast(Comparator.naturalOrder()))).toList()
			.forEach(part -> BankImport.bookAgain(part.tContainer()));
	}

	private void book() throws Refused {
		for (TLObject source : BankRecords.sourcesOf(_document)) {
			_own.put(BankRecords.key(source), source);
		}
		int index = 0;
		for (ProposedTransaction transaction : _result.transactions()) {
			if (!_deleted.contains(mainKey(booked(transaction), index))) {
				book(transaction, index);
			}
			index++;
		}
		recognizePositions();

		// The parser reads the file differently now, or it was replaced.
		List<TLObject> former = BankRecords.sourcesOf(_document).stream().filter(TLObject::tValid).filter(source -> !_present.contains(source)).toList();
		if (!former.isEmpty()) {
			BankRecords.withdraw(former);
		}
		// The questions about the money stay, Settlements asks them.
		BankImport.storeUndecided(_part, _undecided, line -> !BankRecords.key(line).startsWith(TRADE));
		String state = !_result.transactions().isEmpty() ? "booked" : _result.snapshots().isEmpty() ? "nothingToBook" : "recorded";
		BankImport.conclude(_part, BankRecords.undecided(_part).isEmpty() ? state : "undecided", List.of());
	}

	private void book(ProposedTransaction transaction, int index) throws Refused {
		Security about = transaction.postings().stream().map(SecurityImport::security).filter(Objects::nonNull).findFirst().orElse(null);
		if (about == null) {
			throw new Refused(I18NConstants.NOT_BOOKED_NO_SECURITY);
		}
		List<Part> parts = new ArrayList<>();
		BigDecimal sum = BigDecimal.ZERO;
		LocalDate moneyDay = null;
		boolean hasMoney = false;
		Iterator<String> keys = keys(booked(transaction), index).iterator();
		for (ProposedPosting posting : transaction.postings()) {
			sum = sum.add(posting.value());
			String role = role(posting.account());
			if (role == null) {
				hasMoney = true;
				moneyDay = posting.valueDate() == null ? posting.bookingDate() : posting.valueDate();
				continue;
			}
			Security named = security(posting);
			TLObject security = security(named == null ? about : named);
			boolean isPosition = role.equals(Portfolios.SECURITY);
			parts.add(new Part(keys.next(), isPosition ? security : Portfolios.category(_portfolio, role), security, Cents.round(posting.value().doubleValue()),
				isPosition ? Double.valueOf(posting.amount().doubleValue()) : null, isPosition ? movement(transaction, posting) : null, posting));
		}
		if (parts.isEmpty() || hasMoney && sum.signum() != 0) {
			throw new Refused(I18NConstants.CHECK_SETTLEMENT);
		}
		LocalDate day = moneyDay == null ? transaction.executedAt() : moneyDay;
		Part main = parts.stream().filter(part -> part.quantity() != null).findFirst().orElse(parts.get(0));
		TLObject payment = known(main, transaction.executedAt(), parts);
		if (payment == null && _undecided.stream().anyMatch(line -> line.key().equals(TRADE + main.key()))) {
			return;
		}
		write(payment, parts, transaction, day);
	}

	private static Security security(ProposedPosting posting) {
		return posting.account() instanceof AccountRef.DepotPosition position ? new Security(position.isin(), position.wkn(), position.name()) : posting.instrument();
	}

	/** What the posting is for, <code>null</code> for the money. */
	private static String role(AccountRef account) {
		return switch (account) {
			case AccountRef.DepotPosition position -> Portfolios.SECURITY;
			case AccountRef.Category category -> switch (BankForm.ChargeKind.of(category)) {
				case FEE -> Portfolios.FEES;
				case TAX -> Portfolios.TAXES;
				case INCOME -> Portfolios.INCOME;
			};
			case null, default -> null;
		};
	}

	private static String movement(ProposedTransaction transaction, ProposedPosting posting) {
		return "Split".equals(transaction.kind()) ? Portfolios.SPLIT
			: "Transfer".equals(transaction.kind()) || posting.value().signum() == 0 ? Portfolios.TRANSFER : null;
	}

	private TLObject security(Security stated) {
		return security(stated.isin(), stated.wkn(), stated.name());
	}

	private TLObject security(String isin, String wkn, String name) {
		TLObject result = Portfolios.find(_securities, isin, wkn);
		if (result == null) {
			result = Portfolios.createSecurity(_portfolio, isin, wkn, name);
			_securities.add(result);
			return result;
		}
		if (result.tValueByName(Portfolios.ISIN) == null) {
			BankRecords.update(result, Portfolios.ISIN, isin);
		}
		if (result.tValueByName(Portfolios.WKN) == null && wkn != null) {
			BankRecords.update(result, Portfolios.WKN, wkn);
		}
		return result;
	}

	/**
	 * The payment that is booked already for what the main posting says: from this document, from another one, or by hand.
	 *
	 * <p>
	 * The database selects the postings of the security with the same units, or those of the income with the same amount.
	 * </p>
	 */
	private TLObject known(Part main, LocalDate day, List<Part> parts) {
		TLObject own = _own.get(main.key());
		if (own != null && own.tContainer() != null && !Payments.isPayment(own.tContainer()) && own.tContainer().tContainer() != null) {
			return own.tContainer().tContainer();
		}
		List<TLObject> same = candidates(main);
		for (TLObject posting : same) {
			if (main.isSame(posting) && isStatedAlready(main, day, posting)) {
				return posting.tContainer();
			}
		}
		String key = TRADE + main.key();
		if (_decisions.containsKey(key)) {
			TLObject decision = _decisions.get(key);
			return decision == null ? null : decision.tContainer();
		}
		List<TLObject> entered = same.stream().filter(posting -> !Transfers.isStated(posting) && Math.abs(day(posting).toEpochDay() - day.toEpochDay()) <= SettlementMatching.MAX_DAYS)
			.toList();
		long total = parts.stream().mapToLong(Part::cents).sum();
		List<TLObject> fitting = entered.stream().filter(posting -> total(posting.tContainer()) == total).toList();
		if (fitting.size() == 1) {
			return fitting.get(0).tContainer();
		}
		if (!entered.isEmpty()) {
			_undecided.add(new Undecided(key, day, name(main.security()), kindOf(main), -total, fitting.isEmpty() ? entered : fitting));
		}
		return null;
	}

	/** What the payment changes besides the money. */
	private static long total(TLObject payment) {
		return Cents.sum(Payments.postings(payment).stream().filter(Portfolios::isOfSecurity).toList());
	}

	private static LocalDate day(TLObject posting) {
		Object booked = posting.tValueByName(BankRecords.BOOKING_DATE);
		return Days.of(booked == null ? posting.tContainer().tValueByName(Payments.DATE) : booked);
	}

	/** Whether another document has brought the posting. Two trades of one day are different if the bank gives them different numbers or times. */
	private static boolean isStatedAlready(Part main, LocalDate day, TLObject posting) {
		if (!Transfers.isStated(posting)) {
			return false;
		}
		if (main.stated().sourceLineHash() != null) {
			return BankRecords.sources(posting).stream().anyMatch(source -> main.key().equals(BankRecords.key(source)));
		}
		return day.equals(day(posting)) && !isOther(main.stated().bankAttributes().get(REFERENCE), posting.tValueByName(REFERENCE))
			&& !isOther(BankValues.stored(main.stated().bankAttributes().get(EXECUTION_TIME)), posting.tValueByName(EXECUTION_TIME));
	}

	private static boolean isOther(Object stated, Object booked) {
		return stated != null && booked != null && !stated.equals(booked);
	}

	/**
	 * Gives the payment the postings of the document. Those that are there stay, others about the security go: they were read otherwise
	 * before, or a person has entered them less exactly.
	 */
	private void write(TLObject known, List<Part> parts, ProposedTransaction transaction, LocalDate day) {
		TLObject payment = known;
		if (payment == null) {
			payment = BankRecords.create("Payment", null);
			payment.tUpdateByName(Payments.AREA, _document.tValueByName(Payments.AREA));
			payment.tUpdateByName(BankRecords.FROM_DOCUMENT, Boolean.TRUE);
			payment.tUpdateByName(Payments.DATE, Days.stored(day));
		}
		List<TLObject> before = known == null ? List.of() : Payments.postings(payment);
		if (known != null && isOfOther(known, parts)) {
			addSources(known, parts);
			return;
		}
		List<TLObject> left = new ArrayList<>(before.stream().filter(Portfolios::isOfSecurity).toList());
		boolean isDescribed = !left.isEmpty() && left.size() == before.size();
		Map<String, Object> described = isDescribed ? Settlements.texts(payment) : Map.of();
		// Of an exchange, the other side is of another document.
		left.removeIf(posting -> Portfolios.movement(posting) != null && Portfolios.securityOf(posting) != parts.get(0).security());
		List<TLObject> postings = new ArrayList<>(before);
		postings.removeAll(left);
		long total = parts.stream().mapToLong(Part::cents).sum();
		for (Part part : parts) {
			TLObject posting = left.stream().filter(part::isSame).findFirst().orElse(null);
			if (posting == null) {
				posting = create(payment, part);
			} else {
				left.remove(posting);
			}
			postings.add(posting);
			BankValues.add(posting, new BankLine(part.stated(), transaction.executedAt(), null), true);
			if (posting.tValueByName(BankRecords.BOOKING_DATE) == null) {
				posting.tUpdateByName(BankRecords.BOOKING_DATE, Days.stored(transaction.executedAt()));
			}
			if (posting.tValueByName(BOOKING_TEXT) == null) {
				posting.tUpdateByName(BOOKING_TEXT, text(_result.kind(), transaction, part.stated(), parts.size()));
			}
			BankRecords.addSource(posting, _document, part.key(), null);
			BankRecords.sources(posting).stream().filter(source -> BankRecords.document(source) == _document && part.key().equals(BankRecords.key(source))).forEach(_present::add);
		}
		for (TLObject posting : left) {
			// Without its source, nothing keeps it.
			posting.tUpdateByName(BankRecords.SOURCES, List.of());
		}
		if (!postings.equals(before)) {
			payment.tUpdateByName(Payments.POSTINGS, postings);
			left.stream().filter(TLObject::tValid).forEach(TLObject::tDelete);
		}
		if (known == null) {
			Settlements.describe(payment);
		} else if (isDescribed) {
			// What a person has written stays.
			Settlements.texts(known).forEach((name, text) -> BankValues.correct(known, name, described.get(name), text));
		}
		// What a person has entered as spent was less exact, too.
		List<TLObject> money = postings.stream().filter(posting -> !Portfolios.isOfSecurity(posting)).toList();
		if (money.size() == 1 && !Transfers.isStated(money.get(0)) && Cents.ofPosting(money.get(0)) != -total) {
			money.get(0).tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(-total)));
		} else if (money.size() == 1 && Transfers.isStated(money.get(0)) && Cents.ofPosting(money.get(0)) != -total) {
			// The document says something else than before: the line of the bank account is another payment.
			Settlements.release(payment, money.get(0));
		}
		Settlements.joinExchange(payment);
		if (payment.tValid()) {
			Payments.settle(payment);
		}
	}

	/** What the posting is called, one of several: the fee or tax as the bank calls it, or what the whole is. */
	private static String text(DocumentKind kind, ProposedTransaction transaction, ProposedPosting posting, int number) {
		return number > 1 && posting.account() instanceof AccountRef.Category category && category.label() != null ? category.label() : title(kind, transaction);
	}

	/** Whether another document has brought the postings. What it says stays, this one says the same. */
	private boolean isOfOther(TLObject payment, List<Part> parts) {
		return Payments.postings(payment).stream().filter(posting -> parts.stream().anyMatch(part -> part.isSame(posting)))
			.map(posting -> BankRecords.sources(posting)).anyMatch(sources -> !sources.isEmpty() && BankRecords.document(sources.get(0)) != _document);
	}

	private void addSources(TLObject payment, List<Part> parts) {
		List<TLObject> left = new ArrayList<>(Payments.postings(payment));
		for (Part part : parts) {
			TLObject posting = left.stream().filter(part::isSame).findFirst().orElse(null);
			if (posting != null) {
				left.remove(posting);
				BankValues.add(posting, new BankLine(part.stated(), null, null), false);
				BankRecords.addSource(posting, _document, part.key(), null);
				BankRecords.sources(posting).stream().filter(source -> BankRecords.document(source) == _document).forEach(_present::add);
			}
		}
	}

	private static TLObject create(TLObject payment, Part part) {
		TLObject posting = BankRecords.create("Posting", payment);
		posting.tUpdateByName(Payments.ACCOUNT, part.account());
		posting.tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(part.cents())));
		posting.tUpdateByName(Payments.ASSIGNED, Boolean.TRUE);
		posting.tUpdateByName(Portfolios.QUANTITY, part.quantity());
		posting.tUpdateByName(Portfolios.MOVEMENT, Portfolios.movementNamed(part.movement()));
		posting.tUpdateByName(Portfolios.SECURITY, part.quantity() == null ? part.security() : null);
		return posting;
	}

	private static String name(TLObject security) {
		return security.tContainer() == null ? null : (String) security.tContainer().tValueByName(Portfolios.NAME);
	}

	/** "Purchase" or what the bank calls it. */
	private static String title(DocumentKind kind, ProposedTransaction transaction) {
		return switch (kind) {
			case PURCHASE -> Resources.getInstance().getString(I18NConstants.TRADE_PURCHASE);
			case SALE -> Resources.getInstance().getString(I18NConstants.TRADE_SALE);
			case DIVIDEND -> Resources.getInstance().getString(I18NConstants.TRADE_DIVIDEND);
			case DISTRIBUTION -> Resources.getInstance().getString(I18NConstants.TRADE_DISTRIBUTION);
			case INTEREST -> Resources.getInstance().getString(I18NConstants.TRADE_INTEREST);
			default -> "Split".equals(transaction.kind()) ? Resources.getInstance().getString(I18NConstants.TRADE_SPLIT)
				: transaction.postings().get(0).bankAttributes().get(BOOKING_TEXT) instanceof String text ? text : transaction.description();
		};
	}

	private static String kindOf(Part part) {
		return Resources.getInstance().getString(TradeKind.of(part.quantity(), part.movement()).label());
	}

	/** Finds the securities of what the portfolio holds. One it has no account for gets one, unless there is nothing of it. */
	private void recognizePositions() {
		for (TLObject position : BankRecords.positions(_part)) {
			String isin = (String) position.tValueByName(Portfolios.ISIN);
			String wkn = (String) position.tValueByName(Portfolios.WKN);
			boolean isHeld = !Units.isNone(Units.of(position.tValueByName(Portfolios.QUANTITY)));
			BankRecords.update(position, Portfolios.SECURITY, isHeld ? security(isin, wkn, (String) position.tValueByName(Portfolios.NAME))
				: Portfolios.find(_securities, isin, wkn));
		}
	}

}
