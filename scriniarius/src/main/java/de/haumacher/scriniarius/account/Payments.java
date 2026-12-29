/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.top_logic.dob.attr.MOPrimitive;
import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.knowledge.search.SetExpression;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.filing.TypeQueries;

/**
 * The rules of payments that the model keeps ({@link PaymentKeeper}, {@link AccountKeeper}).
 */
final class Payments {

	static final String AREA = "area";

	static final String POSTINGS = "postings";

	static final String ACCOUNT = "account";

	static final String AMOUNT = "amount";

	static final String CURRENCY = "currency";

	static final String DOSSIERS = "dossiers";

	static final String STATE = "state";

	static final String DATE = "date";

	/** Whether a posting says what the payment is for, so that assigning the payment replaces it. */
	static final String ASSIGNED = "assigned";

	static final String INVOICE = "invoice";

	/** The documents a person has said the payment is not for. */
	static final String NOT_INVOICES = "notInvoices";

	/** The contracts, i.e. their dossiers, that a person has said get another amount with this payment only. */
	static final String ONLY_ONCE = "onlyOnce";

	private static final String PARENT = "parent";

	private static final String FILING_STATE = "filingState";

	private static final String PAYMENT_TYPE = "scriniarius:Payment";

	private static final String POSTING_TYPE = "scriniarius:Posting";

	private static final String ACCOUNT_TYPE = "scriniarius:Account";

	private static final String OPEN = "scriniarius:PaymentState#open";

	/** How many accounts a query takes at once. */
	private static final int CHUNK = 500;

	private Payments() {
		// Static utility.
	}

	static boolean isPayment(TLObject object) {
		return object.tType() == type(PAYMENT_TYPE);
	}

	/** The postings of the payment, in their order. */
	static List<TLObject> postings(TLObject payment) {
		return objects(payment.tValueByName(POSTINGS));
	}

	/** The postings that say what the payment is for. */
	static List<TLObject> assigned(TLObject payment) {
		return postings(payment).stream().filter(Payments::isAssigned).toList();
	}

	static boolean isAssigned(TLObject posting) {
		return Boolean.TRUE.equals(posting.tValueByName(ASSIGNED));
	}

	static TLObject account(TLObject posting) {
		return (TLObject) posting.tValueByName(ACCOUNT);
	}

	/** What is still to be assigned, in cents. */
	static long open(TLObject payment) {
		return -Cents.sum(postings(payment));
	}

	/** What is to be assigned in all, in cents: what the account the money came from has lost. */
	static long total(TLObject payment) {
		List<TLObject> postings = postings(payment);
		List<TLObject> sources = postings.stream().filter(posting -> !isAssigned(posting)).toList();
		// If that account is gone, only the assigned parts tell the amount.
		return sources.isEmpty() ? Cents.sum(postings) : -Cents.sum(sources);
	}

	/** The payments that belong to the dossier without an amount booked there. */
	static List<TLObject> inDossier(TLObject dossier) {
		return referers(dossier, part(PAYMENT_TYPE, DOSSIERS));
	}

	/** All postings of an account. */
	static List<TLObject> ofAccount(TLObject account) {
		return referers(account, part(POSTING_TYPE, ACCOUNT));
	}

	/**
	 * The account without a balance and an IBAN that the last payment of an invoice came from, by the time it was entered.
	 *
	 * <p>
	 * The database selects, for one of these accounts of the area after the other, the lines that have spent something. An
	 * account that says what payments are for has few of them.
	 * </p>
	 */
	static Optional<TLObject> lastSpending(TLObject area, Object currency) {
		SetExpression postings = TypeQueries.allOfType(type(POSTING_TYPE));
		return objects(area.tReferers(accountArea())).stream()
			.filter(account -> !Boolean.TRUE.equals(account.tValueByName("hasBalance")) && account.tValueByName("iban") == null
				&& Objects.equals(account.tValueByName("currency"), currency))
			.flatMap(account -> PersistencyLayer.getKnowledgeBase().search(queryResolved(filter(
				intersection(postings, TypeQueries.sources(part(POSTING_TYPE, ACCOUNT), account)),
				lt(flex(MOPrimitive.DOUBLE, AMOUNT), literal(Double.valueOf(0)))), TLObject.class)).stream())
			.filter(posting -> posting.tValid() && !isAssigned(posting) && posting.tContainer() != null && posting.tContainer().tValueByName(INVOICE) != null)
			.max(Comparator.comparingLong((TLObject posting) -> posting.tHandle().getCreateCommitNumber()).thenComparing(TLObject::tIdLocal))
			.map(Payments::account);
	}

	/**
	 * The payments since a day that are booked on one of the given accounts.
	 *
	 * <p>
	 * The database selects them by both, whatever else is booked on the accounts. It knows only what is committed.
	 * </p>
	 */
	static List<TLObject> since(Collection<TLObject> accounts, LocalDate day) {
		List<TLObject> all = List.copyOf(accounts);
		Set<TLObject> result = new LinkedHashSet<>();
		for (int start = 0; start < all.size(); start += CHUNK) {
			SetExpression postings = TypeQueries.sourcesOfAny(part(POSTING_TYPE, ACCOUNT), all.subList(start, Math.min(start + CHUNK, all.size())));
			// A date is stored as number.
			result.addAll(PersistencyLayer.getKnowledgeBase().search(queryResolved(filter(
				intersection(TypeQueries.allOfType(type(PAYMENT_TYPE)), TypeQueries.sourcesOf(postingsPart(), postings)),
				ge(flex(MOPrimitive.LONG, DATE), literal(Long.valueOf(Days.stored(day).getTime())))), TLObject.class)));
		}
		return result.stream().filter(TLObject::tValid).toList();
	}

	/** The payments of an invoice, in its area. */
	static List<TLObject> ofInvoice(TLObject document) {
		return referers(document, part(PAYMENT_TYPE, INVOICE));
	}

	/** The open payments of all areas. */
	static List<TLObject> allOpen() {
		return referers((TLObject) TLModelUtil.resolveQualifiedName(OPEN), part(PAYMENT_TYPE, STATE));
	}

	static TLReference accountArea() {
		return part(ACCOUNT_TYPE, AREA);
	}

	static TLReference postingAccount() {
		return part(POSTING_TYPE, ACCOUNT);
	}

	static TLReference invoicePart() {
		return part(PAYMENT_TYPE, INVOICE);
	}

	static TLReference postingsPart() {
		return part(PAYMENT_TYPE, POSTINGS);
	}

	static List<TLObject> referers(TLObject target, TLReference reference) {
		return List.copyOf(target.tReferers(reference));
	}

	/**
	 * Gives the payment what follows from its postings and its invoice.
	 *
	 * <ul>
	 * <li>Without any posting, it is deleted.</li>
	 * <li>Of postings that a script has made without saying which are assigned, the first is where the money comes from.</li>
	 * <li>If only a line a bank states is left, the money comes from its account: the other one was deleted.</li>
	 * <li>A posting goes along with the invoice to another dossier ({@link #followInvoice}).</li>
	 * <li>The invoice is in a dossier whose account the payment is assigned to ({@link #bringInvoice}).</li>
	 * <li>The payment is open as long as its postings do not add up to zero, unless it is a settlement that waits for its money.</li>
	 * </ul>
	 *
	 * <p>
	 * It may be called several times in a commit, in any order with other changes: the result is the same.
	 * </p>
	 */
	static void settle(TLObject payment) {
		List<TLObject> postings = postings(payment);
		if (postings.isEmpty()) {
			payment.tDelete();
			return;
		}
		if (postings.size() > 1 && postings.stream().noneMatch(Payments::isAssigned)) {
			postings.stream().skip(1).forEach(posting -> posting.tUpdateByName(ASSIGNED, Boolean.TRUE));
		}
		if (postings.size() == 1 && isAssigned(postings.get(0)) && Transfers.isStated(postings.get(0)) && !Portfolios.isOfSecurity(postings.get(0))) {
			postings.get(0).tUpdateByName(ASSIGNED, Boolean.FALSE);
		}
		TLObject invoice = (TLObject) payment.tValueByName(INVOICE);
		// One that moves to another area is taken out of the payment by AreaKeeper, any other is refused.
		if (invoice != null && invoice.tValueByName(AREA) == payment.tValueByName(AREA)) {
			followInvoice(payment, invoice);
			bringInvoice(payment, invoice);
		}
		TLObject state = (TLObject) TLModelUtil.resolveQualifiedName(open(payment) == 0 ? "scriniarius:PaymentState#assigned"
			: Settlements.isWaiting(payment) ? Settlements.WAITING : OPEN);
		if (payment.tValueByName(STATE) != state) {
			payment.tUpdateByName(STATE, state);
		}
	}

	/**
	 * Moves what is assigned to the accounts of the dossiers the invoice has left to the account of the one it has
	 * entered. If there is no such account, or more than one, it is not assigned any more. What a bank states about an
	 * account stays there.
	 */
	private static void followInvoice(TLObject payment, TLObject invoice) {
		Set<TLObject> present = new LinkedHashSet<>(objects(invoice.tValueByName(DOSSIERS)));
		Set<TLObject> before = new HashSet<>(objects(committed(invoice, DOSSIERS)));
		List<TLObject> moving = moving(payment, before, present);
		if (moving.isEmpty()) {
			return;
		}
		TLObject target = target(payment, moving, present, before);
		if (target == null && moving.size() == postings(payment).size()) {
			// The account the money came from has been deleted. Without this booking, nothing would be left of the payment.
			return;
		}
		for (TLObject posting : moving) {
			TLObject same = target == null ? null
				: assigned(payment).stream().filter(other -> other != posting && account(other) == target && !Transfers.isStated(other)).findFirst().orElse(null);
			if (target != null && same == null) {
				posting.tUpdateByName(ACCOUNT, target);
			} else {
				if (same != null) {
					same.tUpdateByName(AMOUNT, Double.valueOf(Cents.toAmount(Cents.ofPosting(same) + Cents.ofPosting(posting))));
				}
				posting.tDelete();
			}
		}
	}

	/**
	 * What is assigned to dossiers the invoice leaves. The documents of a contract may lie anywhere: what is booked on it
	 * leaves it only for another account.
	 */
	private static List<TLObject> moving(TLObject payment, Collection<TLObject> before, Collection<TLObject> present) {
		boolean stays = present.stream().noneMatch(dossier -> !before.contains(dossier) && accountOf(dossier) != null);
		List<TLObject> assigned = assigned(payment);
		if (before.containsAll(present) && assigned.stream().anyMatch(posting -> present.contains(dossier(posting)))) {
			// It still is where another part of the payment is assigned to, and has entered no other dossier.
			return List.of();
		}
		return assigned.stream()
			.filter(posting -> !Transfers.isStated(posting) && before.contains(dossier(posting)) && !present.contains(dossier(posting)))
			.filter(posting -> !stays || Contracts.contract(dossier(posting)) == null).toList();
	}

	/** Whether the payment, or a part of it, is open when its invoice changes its dossiers like this. */
	static boolean opensWith(TLObject payment, Collection<TLObject> before, Collection<TLObject> present) {
		List<TLObject> moving = moving(payment, before, present);
		return !moving.isEmpty() && moving.size() < postings(payment).size()
			&& targets(payment, moving, new LinkedHashSet<>(present), new HashSet<>(before)).size() != 1;
	}

	/** The account the postings move to, <code>null</code> if there is not exactly one. */
	private static TLObject target(TLObject payment, List<TLObject> moving, Set<TLObject> present, Set<TLObject> before) {
		List<TLObject> candidates = targets(payment, moving, present, before);
		if (candidates.size() != 1) {
			return null;
		}
		TLObject dossier = candidates.get(0);
		TLObject account = accountOf(dossier);
		return account == null ? createAccount(dossier, account(moving.get(0)).tValueByName(CURRENCY)) : account;
	}

	private static List<TLObject> targets(TLObject payment, List<TLObject> moving, Set<TLObject> present, Set<TLObject> before) {
		List<TLObject> origins = moving.stream().map(Payments::account).toList();
		Set<TLObject> sources = new HashSet<>();
		postings(payment).stream().filter(posting -> !isAssigned(posting)).forEach(posting -> sources.add(account(posting)));

		List<TLObject> entered = present.stream().filter(dossier -> !before.contains(dossier)).toList();
		List<TLObject> candidates = entered.stream()
			.filter(dossier -> accountOf(dossier) == null ? isBelow(dossier, origins) : !sources.contains(accountOf(dossier))).toList();
		if (candidates.isEmpty()) {
			candidates = present.stream().filter(dossier -> accountOf(dossier) != null && !sources.contains(accountOf(dossier))).toList();
		}
		// What is booked on a security needs a number of units.
		return candidates.stream().filter(dossier -> !Portfolios.isSecurity(accountOf(dossier))).toList();
	}

	private static boolean isBelow(TLObject dossier, List<TLObject> accounts) {
		Set<TLObject> above = new HashSet<>();
		for (TLObject parent = parent(dossier); parent != null && above.add(parent); parent = parent(parent)) {
			TLObject account = accountOf(parent);
			if (account != null && accounts.contains(account) && Contracts.contract(parent) == null) {
				return true;
			}
		}
		return false;
	}

	/** Gives the dossier an account within a handler. */
	static TLObject createAccount(TLObject dossier, Object currency) {
		TLObject account = ModelService.getInstance().getFactory().createObject(type(ACCOUNT_TYPE), dossier);
		// No handler is called for what a handler creates.
		account.tUpdateByName(AREA, Contracts.area(dossier));
		account.tUpdateByName(CURRENCY, currency);
		dossier.tUpdateByName(ACCOUNT, account);
		return account;
	}

	/**
	 * Puts the invoice also into a dossier the payment is assigned to, if it is in none of these. That is done for an
	 * assignment made in the running transaction: an invoice a person takes out of a dossier is not put into another one.
	 */
	private static void bringInvoice(TLObject payment, TLObject invoice) {
		List<TLObject> present = objects(invoice.tValueByName(DOSSIERS));
		List<TLObject> assigned = assigned(payment).stream().filter(posting -> dossier(posting) != null).toList();
		if (assigned.stream().anyMatch(posting -> present.contains(dossier(posting)))) {
			return;
		}
		boolean attached = committed(payment, INVOICE) != invoice;
		TLObject made = assigned.stream().filter(posting -> attached || committed(posting, ACCOUNT) != account(posting)).findFirst().orElse(null);
		if (made == null) {
			return;
		}
		List<TLObject> dossiers = new ArrayList<>(present);
		dossiers.add(dossier(made));
		invoice.tUpdateByName(DOSSIERS, dossiers);
		// As the handler of the dossiers does, which is not called for a change by a handler.
		if (invoice.tValueByName(FILING_STATE) == TLModelUtil.resolveQualifiedName("scriniarius:FilingState#unmatched")) {
			invoice.tUpdateByName(FILING_STATE, TLModelUtil.resolveQualifiedName("scriniarius:FilingState#filed"));
		}
	}

	/** The value before the running transaction, <code>null</code> for a new object. */
	static Object committed(TLObject object, String attribute) {
		if (object.tHandle().getState() == State.NEW) {
			return null;
		}
		return PersistencyLayer.getKnowledgeBase().withoutModifications(() -> {
			Object value = object.tValueByName(attribute);
			return value instanceof Collection<?> values ? List.copyOf(values) : value;
		});
	}

	/** The dossier with the account of the posting. */
	private static TLObject dossier(TLObject posting) {
		TLObject account = account(posting);
		return account == null ? null : account.tContainer();
	}

	static TLObject accountOf(TLObject dossier) {
		return (TLObject) dossier.tValueByName(ACCOUNT);
	}

	private static TLObject parent(TLObject dossier) {
		return (TLObject) dossier.tValueByName(PARENT);
	}

	static TLReference part(String type, String name) {
		return (TLReference) type(type).getPartOrFail(name);
	}

	private static TLClass type(String name) {
		return (TLClass) TLModelUtil.findType(name);
	}

	static List<TLObject> objects(Object value) {
		return value == null ? List.of() : ((Collection<?>) value).stream().map(TLObject.class::cast).toList();
	}

}
