/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import com.top_logic.dob.attr.MOPrimitive;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.filing.TypeQueries;

/**
 * What is stored about documents of a bank: the part {@link #BANK_DOCUMENT} of a document, and at each posting the lines of
 * documents that state it (its sources).
 */
final class BankRecords {

	static final String BANK_DOCUMENT = "bankDocument";

	static final String SOURCES = "sources";

	/** The sources of a payment whose line went with its account. */
	static final String FORMER_SOURCES = "formerSources";

	static final String FROM_DOCUMENT = "fromDocument";

	static final String DOCUMENT = "document";

	static final String LINE = "line";

	static final String ROW_KEY = "rowKey";

	static final String IBAN = "iban";

	static final String STATED_ACCOUNT = "statedAccount";

	static final String UNDECIDED_LINES = "undecidedLines";

	static final String CANDIDATES = "candidates";

	static final String PAYEE = "payee";

	static final String PURPOSE = "purpose";

	static final String COUNTERPARTY_ACCOUNT = "counterpartyAccount";

	static final String BOOKING_DATE = "bookingDate";

	static final String VALUE_DATE = "valueDate";

	static final String FEE = "fee";

	/** How many amounts a query takes at once. */
	private static final int CHUNK = 500;

	private BankRecords() {
		// Static utility.
	}

	/** The state of a document of a bank with the given name. */
	static TLObject state(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:BankDocumentState#" + name);
	}

	/** What the document states, <code>null</code> if it is not known to be one of a bank. */
	static TLObject part(TLObject document) {
		return (TLObject) document.tValueByName(BANK_DOCUMENT);
	}

	static boolean isWaiting(TLObject part) {
		return part != null && part.tValueByName(Payments.STATE) == state("noAccount");
	}

	/** The documents of all areas that wait for their account. */
	static List<TLObject> waiting() {
		return inState("noAccount");
	}

	/** The documents of all areas in the state with the given name, i.e. their parts {@link #BANK_DOCUMENT}. */
	static List<TLObject> inState(String name) {
		return Payments.objects(state(name).tReferers(reference("BankDocument", Payments.STATE)));
	}

	/** Whether the document states the lines of an account, unlike one about securities. */
	static boolean isOfAccount(TLObject part) {
		Object kind = part.tValueByName("kind");
		return Stream.of("accountStatement", "accountExport")
			.anyMatch(name -> kind == TLModelUtil.resolveQualifiedName("scriniarius:BankDocumentKind#" + name));
	}

	/** The parts of the documents booked on the account. */
	static List<TLObject> bookedOn(TLObject account) {
		return Payments.objects(account.tReferers(bookedOnPart()));
	}

	/** The lines of the document that are booked: those of postings, and the former ones of payments. */
	static List<TLObject> sourcesOf(TLObject document) {
		return Payments.objects(document.tReferers(reference("PostingSource", DOCUMENT)));
	}

	static List<TLObject> sources(TLObject posting) {
		return Payments.objects(posting.tValueByName(SOURCES));
	}

	static List<TLObject> formerSources(TLObject payment) {
		return Payments.objects(payment.tValueByName(FORMER_SOURCES));
	}

	static String key(TLObject source) {
		return (String) source.tValueByName(ROW_KEY);
	}

	static TLObject document(TLObject source) {
		return (TLObject) source.tValueByName(DOCUMENT);
	}

	static boolean isFromDocument(TLObject payment) {
		return Boolean.TRUE.equals(payment.tValueByName(FROM_DOCUMENT));
	}

	/** The accounts of the area with the IBAN: at most one, unless a script has just written a second one. */
	static List<TLObject> withIban(TLObject area, String iban) {
		return Payments.objects(area.tReferers(reference("Account", Payments.AREA))).stream()
			.filter(account -> iban.equals(account.tValueByName(IBAN))).toList();
	}

	/**
	 * The postings of an account with one of the given amounts, in the order they were created.
	 *
	 * <p>
	 * The database selects them, so that a document is not compared with the whole account. It does not know those the
	 * running transaction has created: if there are uncommitted changes, all postings of the account are looked through for
	 * them, without reading their values.
	 * </p>
	 *
	 * @param uncommitted
	 *        Whether there may be such postings.
	 */
	static List<TLObject> withAmounts(TLObject account, Collection<Double> amounts, boolean uncommitted) {
		return withValues(account, Payments.AMOUNT, amounts, uncommitted);
	}

	/** As {@link #withAmounts(TLObject, Collection, boolean)}, for another number than the amount. */
	static List<TLObject> withValues(TLObject account, String attribute, Collection<Double> amounts, boolean uncommitted) {
		Set<TLObject> result = new LinkedHashSet<>();
		TLReference reference = reference("Posting", Payments.ACCOUNT);
		if (account.tHandle().getState() != State.NEW) {
			List<Double> all = List.copyOf(amounts);
			for (int start = 0; start < all.size(); start += CHUNK) {
				result.addAll(PersistencyLayer.getKnowledgeBase().search(queryResolved(filter(
					intersection(TypeQueries.allOfType(type("Posting")), TypeQueries.sources(reference, account)),
					inLiteralSet(flex(MOPrimitive.DOUBLE, attribute), all.subList(start, Math.min(start + CHUNK, all.size())))),
					TLObject.class)));
			}
		}
		if (uncommitted) {
			Payments.ofAccount(account).stream().filter(posting -> posting.tHandle().getState() == State.NEW).forEach(result::add);
		}
		Set<Object> wanted = Set.copyOf(amounts);
		return result.stream().filter(TLObject::tValid)
			.filter(posting -> Payments.account(posting) == account && wanted.contains(posting.tValueByName(attribute)))
			.sorted((a, b) -> a.tIdLocal().compareTo(b.tIdLocal())).toList();
	}

	/**
	 * The payments of all areas that have spent one of the given amounts. A negative one came in.
	 *
	 * <p>
	 * The database selects the lines of the accounts the money came from by their amount. It does not know those of the
	 * running transaction.
	 * </p>
	 */
	static List<TLObject> withTotals(Collection<Long> cents) {
		Set<Long> wanted = Set.copyOf(cents);
		List<Double> amounts = wanted.stream().filter(amount -> amount.longValue() != 0).map(amount -> Double.valueOf(-Cents.toAmount(amount.longValue()))).toList();
		List<TLObject> postings = new ArrayList<>();
		for (int start = 0; start < amounts.size(); start += CHUNK) {
			postings.addAll(PersistencyLayer.getKnowledgeBase().search(queryResolved(filter(TypeQueries.allOfType(type("Posting")),
				inLiteralSet(flex(MOPrimitive.DOUBLE, Payments.AMOUNT), amounts.subList(start, Math.min(start + CHUNK, amounts.size())))), TLObject.class)));
		}
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.reversePreloadAttribute(context, postings, Payments.postingsPart());
			List<TLObject> payments = postings.stream().filter(posting -> posting.tValid() && !Payments.isAssigned(posting)).map(TLObject::tContainer)
				.filter(Objects::nonNull).distinct().toList();
			PaymentMarks.preload(context, payments);
			return payments.stream().filter(payment -> wanted.contains(Long.valueOf(Payments.total(payment))) && !Loans.isInterest(payment)).toList();
		}
	}

	/** Loads the sources of the postings with their documents and lines, and the payments of the postings. */
	static void preloadSources(PreloadContext context, Collection<TLObject> postings) {
		List<TLObject> all = List.copyOf(postings);
		MetaElementUtil.reversePreloadAttribute(context, all, Payments.postingsPart());
		MetaElementUtil.preloadAttribute(context, all, SOURCES);
		List<TLObject> sources = all.stream().flatMap(posting -> sources(posting).stream()).toList();
		for (String attribute : List.of(DOCUMENT, LINE, ROW_KEY)) {
			MetaElementUtil.preloadAttribute(context, sources, attribute);
		}
	}

	/** Records that the line of the document states the posting. */
	static void addSource(TLObject posting, TLObject document, String key, Integer line) {
		TLObject source = sources(posting).stream().filter(other -> document(other) == document && key.equals(key(other))).findFirst().orElse(null);
		if (source == null) {
			source = createSource(posting, document, key);
			append(posting, SOURCES, source);
		}
		update(source, LINE, line);
	}

	static TLObject createSource(TLObject context, TLObject document, String key) {
		TLObject source = create("PostingSource", context);
		source.tUpdateByName(DOCUMENT, document);
		source.tUpdateByName(ROW_KEY, key);
		return source;
	}

	static void append(TLObject object, String reference, TLObject added) {
		List<TLObject> values = new ArrayList<>(Payments.objects(object.tValueByName(reference)));
		values.add(added);
		object.tUpdateByName(reference, values);
	}

	static void remove(TLObject object, String reference, TLObject removed) {
		object.tUpdateByName(reference, Payments.objects(object.tValueByName(reference)).stream().filter(value -> value != removed).toList());
		removed.tDelete();
	}

	/** What the bookings of a document lose with it. To be asked for before that happens, and to be done after it. */
	static Modification losing(TLObject document) {
		return losing(sourcesOf(document))::run;
	}

	/** Takes the lines away from the bookings, as if their document was deleted. */
	static void withdraw(List<TLObject> sources) {
		Runnable loss = losing(sources);
		for (TLObject source : sources) {
			TLObject owner = source.tContainer();
			if (owner != null) {
				remove(owner, Payments.isPayment(owner) ? FORMER_SOURCES : SOURCES, source);
			}
		}
		loss.run();
	}

	private static Runnable losing(List<TLObject> sources) {
		Set<TLObject> postings = new LinkedHashSet<>();
		Set<TLObject> payments = new LinkedHashSet<>();
		for (TLObject source : sources) {
			TLObject owner = source.tContainer();
			if (owner == null) {
				continue;
			}
			if (Payments.isPayment(owner)) {
				payments.add(owner);
			} else if (owner.tContainer() != null) {
				postings.add(owner);
				payments.add(owner.tContainer());
			}
		}
		return () -> lost(postings, payments);
	}

	/**
	 * A payment a document has brought goes when no document states it any more. Any other keeps its postings; what the
	 * bank has stated about them is now what the remaining documents say.
	 *
	 * <p>
	 * A payment that consists of the settlement of a security and the line of a bank account loses what no document states any more: the
	 * line is an open payment again, or the settlement waits for its money.
	 * </p>
	 */
	private static void lost(Set<TLObject> postings, Set<TLObject> payments) {
		for (TLObject payment : payments) {
			if (payment.tValid() && isFromDocument(payment) && formerSources(payment).isEmpty()
				&& Payments.postings(payment).stream().allMatch(posting -> sources(posting).isEmpty())) {
				payment.tDelete();
			}
			if (payment.tValid() && isFromDocument(payment)) {
				List<TLObject> unstated = postings.stream().filter(posting -> posting.tValid() && posting.tContainer() == payment && sources(posting).isEmpty())
					.filter(posting -> Portfolios.isOfSecurity(posting) || Settlements.isSettled(payment)).toList();
				if (!unstated.isEmpty()) {
					payment.tUpdateByName(Payments.POSTINGS, Payments.postings(payment).stream().filter(posting -> !unstated.contains(posting)).toList());
					unstated.forEach(TLObject::tDelete);
					if (Settlements.isSettled(payment) && Payments.postings(payment).stream().allMatch(Portfolios::isOfSecurity)) {
						Settlements.describe(payment);
					}
					Payments.settle(payment);
				}
			}
		}
		List<TLObject> remaining = postings.stream().filter(TLObject::tValid).toList();
		Map<TLObject, Map<String, BankLine>> documents = new LinkedHashMap<>();
		for (TLObject posting : remaining) {
			BankValues.restate(posting, documents);
		}
	}

	static TLObject create(String type, TLObject context) {
		return ModelService.getInstance().getFactory().createObject(type(type), context);
	}

	/** Changes the value only if it is another one: each change is stored and shown in the history. */
	static void update(TLObject object, String attribute, Object value) {
		Object present = object.tValueByName(attribute);
		if (value == null ? present != null : !value.equals(present)) {
			object.tUpdateByName(attribute, value);
		}
	}

	static TLReference bookedOnPart() {
		return reference("BankDocument", Payments.ACCOUNT);
	}

	static TLReference bankDocumentPart() {
		return reference("Document", BANK_DOCUMENT);
	}

	private static TLReference reference(String type, String name) {
		return (TLReference) type(type).getPartOrFail(name);
	}

	private static TLClass type(String name) {
		return (TLClass) TLModelUtil.findType("scriniarius:" + name);
	}

}
