/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.ContractLetters.Answer;
import de.haumacher.scriniarius.account.ContractLetters.Change;
import de.haumacher.scriniarius.account.ContractLetters.Contract;
import de.haumacher.scriniarius.account.ContractLetters.Letter;
import de.haumacher.scriniarius.account.ContractLetters.Missing;
import de.haumacher.scriniarius.account.ContractPayments.Advance;
import de.haumacher.scriniarius.account.ContractPayments.Bill;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;

/**
 * What the documents of an area say about contracts, compared with the contracts that are entered ({@link ContractLetters}) and
 * with what was paid on them ({@link AdvancePayments}).
 *
 * <p>
 * Whether a person is still to be asked is stored at the document (<code>Document#contractLetter</code>,
 * <code>Document#advancePayments</code>, see {@link LetterKeeper}). A document from before that was asked for has no such state, or
 * is {@link #FORMER}, and nobody is asked about it.
 * </p>
 *
 * <p>
 * The cost: only the documents with such a state are read, found by the index of the references to it, and all at once. These are
 * the letters about contracts, not all documents. That is done once after each commit.
 * </p>
 */
final class ContractDocuments {

	static final String CONTRACT_NUMBER = "contractNumber";

	static final String REGULAR_AMOUNT = "regularAmount";

	static final String PAYMENT_INTERVAL = "paymentInterval";

	static final String VALID_FROM = "validFrom";

	static final String CONTRACT_END = "contractEnd";

	static final String INVOICE_TOTAL = "invoiceTotal";

	/** What was decided about what the letter says of a contract. */
	static final String CONTRACT_LETTER = "contractLetter";

	/** What was decided about the advance payments the bill deducts. */
	static final String ADVANCE_PAYMENTS = "advancePayments";

	static final String COMPARED = "compared";

	static final String SETTLED = "settled";

	static final String DECLINED = "declined";

	static final String FORMER = "former";

	/** A bill that is older is history. It is said on its page only. */
	private static final int BILL_MONTHS = 24;

	private static final String PERIOD = "period";

	private static final String ADDED = "added";

	private static final String FILING_STATE = "filingState";

	/** The order in which documents of the same day hold: what came last, comes first. */
	static final Comparator<TLObject> NEWEST_FIRST =
		Comparator.comparing((TLObject document) -> (Date) document.tValueByName(ADDED), Comparator.nullsFirst(Comparator.naturalOrder()))
			.thenComparing(TLObject::tIdLocal).reversed();

	/**
	 * What the letters of an area say.
	 *
	 * @param missing
	 *        By the document that says what is to be paid.
	 * @param changes
	 *        By the dossier of the contract.
	 */
	record Found(ContractLetters<TLObject> letters, Map<TLObject, Missing<TLObject>> missing, Map<TLObject, Change<TLObject>> changes) {

		/** The contract that is not entered and that the document is about, <code>null</code> if it is none. */
		Missing<TLObject> missingOf(TLObject document) {
			return missing.values().stream().filter(entry -> entry.letters().contains(document)).findFirst().orElse(null);
		}

	}

	private record Cache(KnowledgeBase kb, long revision, LocalDate today, Map<TLObject, Found> letters, Map<TLObject, Map<TLObject, Advance>> bills) {
		// Pure value.
	}

	/** What was found since the last commit, by area. */
	private static volatile Cache _cache;

	private ContractDocuments() {
		// Static utility.
	}

	static TLObject state(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:LetterState#" + name);
	}

	/** What the letters of the area say, compared once after each commit. */
	static Found of(TLObject area) {
		LocalDate today = Days.of(new Date());
		Cache cache = cache(today);
		if (cache == null) {
			return find(area, today);
		}
		Found result = cache.letters().get(area);
		if (result == null) {
			result = find(area, today);
			cache.letters().put(area, result);
		}
		return result;
	}

	/** The bills of the area whose advance payments are not those that were paid, as far as statements tell. */
	static Map<TLObject, Advance> differing(TLObject area) {
		LocalDate today = Days.of(new Date());
		Cache cache = cache(today);
		if (cache == null) {
			return findDiffering(area, today);
		}
		Map<TLObject, Advance> result = cache.bills().get(area);
		if (result == null) {
			result = findDiffering(area, today);
			cache.bills().put(area, result);
		}
		return result;
	}

	/** <code>null</code> within a transaction that has changed something. */
	private static Cache cache(LocalDate today) {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return null;
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Cache cache = _cache;
		if (cache == null || cache.kb() != kb || cache.revision() != revision || !cache.today().equals(today)) {
			cache = new Cache(kb, revision, today, new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
			_cache = cache;
		}
		return cache;
	}

	private static Found find(TLObject area, LocalDate today) {
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> documents = new ArrayList<>();
			for (String state : List.of(COMPARED, SETTLED, DECLINED)) {
				documents.addAll(Payments.referers(state(state), Payments.part("scriniarius:Document", CONTRACT_LETTER)));
			}
			documents = ofArea(context, documents, area);
			if (documents.isEmpty()) {
				return new Found(new ContractLetters<>(List.of(), List.of()), Map.of(), Map.of());
			}
			preload(context, documents);
			List<Letter<TLObject>> letters = documents.stream().sorted(NEWEST_FIRST).map(ContractDocuments::letter).toList();
			List<Contract<TLObject>> contracts = ContractPayments.contracts(context, area).stream().filter(dossier -> Payments.accountOf(dossier) != null)
				.map(ContractDocuments::contract).toList();
			ContractLetters<TLObject> compared = new ContractLetters<>(letters, contracts);
			Map<TLObject, Missing<TLObject>> missing = new LinkedHashMap<>();
			compared.missing(today).forEach(entry -> missing.put(entry.letter().document(), entry));
			return new Found(compared, missing, compared.changes());
		}
	}

	/** The documents of the area. A duplicate says nothing that is not known. */
	static List<TLObject> ofArea(PreloadContext context, Collection<TLObject> documents, TLObject area) {
		List<TLObject> all = documents.stream().filter(TLObject::tValid).toList();
		MetaElementUtil.preloadAttribute(context, all, Payments.AREA);
		List<TLObject> result = all.stream().filter(document -> document.tValueByName(Payments.AREA) == area).toList();
		MetaElementUtil.preloadAttribute(context, result, FILING_STATE);
		Object duplicate = TLModelUtil.resolveQualifiedName("scriniarius:FilingState#duplicate");
		return result.stream().filter(document -> document.tValueByName(FILING_STATE) != duplicate).toList();
	}

	/** Loads at once what {@link #letter} asks for. */
	static void preload(PreloadContext context, List<TLObject> documents) {
		for (String attribute : List.of(ADDED, OpenInvoices.DOCUMENT_DATE, PaymentMarks.CORRESPONDENT, CONTRACT_NUMBER, REGULAR_AMOUNT, OpenInvoices.CURRENCY, PAYMENT_INTERVAL,
			VALID_FROM, CONTRACT_END, Payments.DOSSIERS, CONTRACT_LETTER)) {
			MetaElementUtil.preloadAttribute(context, documents, attribute);
		}
	}

	/** What the document says about a contract. */
	static Letter<TLObject> letter(TLObject document) {
		Date day = (Date) document.tValueByName(OpenInvoices.DOCUMENT_DATE);
		Object state = document.tValueByName(CONTRACT_LETTER);
		LocalDate written = Days.of(day == null ? document.tValueByName(ADDED) : day);
		return new Letter<>(document, written == null ? Days.of(new Date()) : written, (TLObject) document.tValueByName(PaymentMarks.CORRESPONDENT),
			(String) document.tValueByName(CONTRACT_NUMBER), cents(document.tValueByName(REGULAR_AMOUNT)), (String) document.tValueByName(OpenInvoices.CURRENCY),
			document.tValueByName(PAYMENT_INTERVAL) instanceof TLClassifier interval ? Interval.named(interval.getName()) : null, Days.of(document.tValueByName(VALID_FROM)),
			Days.of(document.tValueByName(CONTRACT_END)), Payments.objects(document.tValueByName(Payments.DOSSIERS)),
			state == state(SETTLED) ? Answer.SETTLED : state == state(DECLINED) ? Answer.DECLINED : Answer.NONE);
	}

	/** The contract as it is entered. */
	static Contract<TLObject> contract(TLObject dossier) {
		TLObject contract = Contracts.contract(dossier);
		return new Contract<>(dossier, Contracts.partner(contract), (String) contract.tValueByName(Contracts.NUMBER),
			(String) Payments.accountOf(dossier).tValueByName(Payments.CURRENCY), Contracts.plan(contract));
	}

	private static Long cents(Object amount) {
		return amount instanceof Number number && Cents.round(number.doubleValue()) > 0 ? Long.valueOf(Cents.round(number.doubleValue())) : null;
	}

	private static Map<TLObject, Advance> findDiffering(TLObject area, LocalDate today) {
		List<Bill> bills = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> documents = ofArea(context, Payments.referers(state(COMPARED), Payments.part("scriniarius:Document", ADVANCE_PAYMENTS)), area);
			for (String attribute : List.of(PERIOD, INVOICE_TOTAL, OpenInvoices.AMOUNT, OpenInvoices.CREDIT, OpenInvoices.CURRENCY, PaymentMarks.CORRESPONDENT, Payments.DOSSIERS)) {
				MetaElementUtil.preloadAttribute(context, documents, attribute);
			}
			documents.stream().map(ContractDocuments::bill).filter(Objects::nonNull).filter(bill -> bill.period().last().isAfter(today.minusMonths(BILL_MONTHS))).forEach(bills::add);
		}
		Map<TLObject, Advance> result = new LinkedHashMap<>();
		ContractPayments.advances(area, bills, today).stream().filter(advance -> advance.isKnown() && !advance.agrees())
			.forEach(advance -> result.put(advance.bill().document(), advance));
		return result;
	}

	/** Compares a single bill, whatever was decided about it. <code>null</code> if there is nothing to compare. */
	static Advance advance(TLObject document) {
		Bill bill = bill(document);
		return bill == null ? null : ContractPayments.advances((TLObject) document.tValueByName(Payments.AREA), List.of(bill), Days.of(new Date())).get(0);
	}

	/**
	 * What the document says as the bill of a contract, <code>null</code> if it deducts nothing, if its period is not known, or if it
	 * does not lie in the dossier of exactly one contract with its sender.
	 */
	private static Bill bill(TLObject document) {
		Long total = cents(document.tValueByName(INVOICE_TOTAL));
		AdvancePayments.Period period = AdvancePayments.Period.of((String) document.tValueByName(PERIOD));
		if (total == null || period == null || !(document.tValueByName(OpenInvoices.AMOUNT) instanceof Number amount)) {
			return null;
		}
		long rest = Cents.round(amount.doubleValue());
		long advance = total.longValue() - OpenInvoices.signed(document, rest);
		Object partner = document.tValueByName(PaymentMarks.CORRESPONDENT);
		List<TLObject> dossiers = Payments.objects(document.tValueByName(Payments.DOSSIERS)).stream()
			.filter(dossier -> Contracts.contract(dossier) != null && Payments.accountOf(dossier) != null && partner != null && Contracts.partner(Contracts.contract(dossier)) == partner)
			.filter(dossier -> OpenInvoices.currency(document).equals(Payments.accountOf(dossier).tValueByName(Payments.CURRENCY))).toList();
		return advance <= 0 || dossiers.size() != 1 ? null : new Bill(document, dossiers.get(0), period, advance);
	}

}
