/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.BookingTexts.Agreement;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Books what a document of a bank states on its account.
 *
 * <p>
 * Reading the file ({@link #read(TLObject)}) needs no transaction and may take a while. What was read becomes the form of the
 * document ({@link BankForm}), and what is booked, now or at any time later, is booked from this form ({@link #book(TLObject,
 * ParseResult)}) within the transaction of the caller, all of it or nothing. The file is not needed for that any more.
 * </p>
 *
 * <p>
 * A booking several documents state is booked once. A line is one that is booked already,
 * </p>
 * <ol>
 * <li>if a posting of the account has a source with its row key,</li>
 * <li>if it fits a line that another document has stated: same amount, same day, and what the texts say
 * ({@link LineMatching}),</li>
 * <li>if it fits a payment entered by hand, up to three days apart, or one assigned to the account
 * ({@link HandMatching}, {@link Transfers#MAX_DAYS}).</li>
 * </ol>
 * <p>
 * Such a posting gets a further source and the values it lacks; what the payment is assigned to stays. Any other line is a
 * new, open payment. Where several bookings fit and nothing tells which one, the line is kept at the document until
 * somebody decides ({@link #decide}). So a document may be booked again at any time.
 * </p>
 *
 * <p>
 * Two transactions that book on one account at the same time would not see each other's lines. Each marks the account as
 * changed, so that the commit of the second one fails and can be repeated. A document whose account is not found marks the
 * area, as a changed IBAN does.
 * </p>
 */
public final class BankImport {

	/** The checks the parser itself has made and the document has failed. */
	private static final String FAILED_CHECKS = "failedChecks";

	/** The dossiers of a document the application has put it into. */
	private static final String FILED_DOSSIERS = "filedDossiers";

	private final TLObject _document;

	/** The lines of the document, each at the place it has in {@link #_stored}. */
	private final List<BankLine> _lines;

	/** The same lines as they are stored in the form. */
	private final List<TLObject> _stored;

	private final TLObject _account;

	/** The bookings of the lines that are known. */
	private final Map<BankLine, TLObject> _known = new IdentityHashMap<>();

	private final Map<BankLine, List<TLObject>> _undecided = new LinkedHashMap<>();

	/** The postings that are one of the lines. */
	private final Set<TLObject> _used = Collections.newSetFromMap(new IdentityHashMap<>());

	private BankImport(TLObject document, TLObject part, List<BankLine> lines, TLObject account) {
		_document = document;
		_lines = lines;
		_stored = Payments.objects(part.tValueByName(BankForms.LINES));
		_account = account;
	}

	/** What the document states, <code>null</code> if it is none of a bank. */
	static ParseResult read(TLObject document) {
		BinaryData file = file(document);
		return file == null ? null : Parsers.read(document, file);
	}

	/** The file the parsers read: as it was received, since the PDF of a text file is made by the archive. */
	static BinaryData file(TLObject document) {
		Object original = document.tValueByName("original");
		return (BinaryData) (original == null ? document.tValueByName("file") : original);
	}

	/**
	 * Reads the document and books it, within the running transaction.
	 *
	 * @return What is stored about it, <code>null</code> if it is none of a bank.
	 */
	public static TLObject run(TLObject document) {
		ParseResult result = read(document);
		return result == null ? null : book(document, result);
	}

	/** Whether the payment is the interest a statement of a lender has brought. It follows from all statements of the loan. */
	public static boolean isLoanInterest(TLObject payment) {
		return Loans.isInterest(payment);
	}

	/**
	 * Whether the posting has gone out of the settlement of a security, as this was before, because the documents that stated it were
	 * deleted.
	 */
	public static boolean wentOutOf(TLObject payment, TLObject posting, Predicate<TLObject> isDeleted) {
		return Settlements.isSettled(payment) && BankRecords.sources(posting).stream().map(BankRecords::document).allMatch(isDeleted);
	}

	/** Whether the attribute of the payment follows from the settlement of a security and the statement of the bank account. */
	public static boolean isOfSettlement(TLObject payment, String attribute) {
		return Payments.isPayment(payment) && List.of(Payments.POSTINGS, Payments.STATE).contains(attribute) && Settlements.isSettled(payment);
	}

	/**
	 * Whether the payment, as it was before it was deleted, has gone because the documents that stated it, or its account,
	 * were deleted.
	 */
	public static boolean wentWith(TLObject payment, Predicate<TLObject> isDeleted) {
		return BankRecords.isFromDocument(payment) && Stream.concat(BankRecords.formerSources(payment).stream(),
			Payments.postings(payment).stream().filter(posting -> !isDeleted.test(Payments.account(posting)))
				.flatMap(posting -> BankRecords.sources(posting).stream()))
			.map(BankRecords::document).allMatch(isDeleted);
	}

	/** Whether the attribute of a posting or a payment follows from what the documents state. */
	public static boolean isStated(String attribute) {
		return BankValues.ATTRIBUTES.contains(attribute) || BankValues.OF_PAYMENT.contains(attribute)
			|| Payments.ASSIGNED.equals(attribute) || BankRecords.SOURCES.equals(attribute) || BankRecords.FORMER_SOURCES.equals(attribute);
	}

	/**
	 * Fills in the form of the document with what was read, and books it. One that has stayed as its former parser has read it, or that others depend on which have, is
	 * booked together with these in the background instead.
	 */
	static TLObject book(TLObject document, ParseResult result) {
		if (ParserReplacement.isDecidedTogether(document, result)) {
			return BankRecords.part(document);
		}
		return bookAlone(document, result);
	}

	private static TLObject bookAlone(TLObject document, ParseResult result) {
		boolean uncommitted = hasUncommitted();
		return fill(document, result) ? book(document, Map.of(), uncommitted) : BankRecords.part(document);
	}

	/**
	 * Books a document that was deleted and has come back, by the form it had. One of a former version without a form is read.
	 *
	 * @param before
	 *        The document as it was.
	 */
	public static void restore(TLObject document, TLObject before) {
		TLObject former = BankRecords.part(before);
		if (!BankForms.isFilled(former)) {
			run(document);
			return;
		}
		boolean uncommitted = hasUncommitted();
		BankForm form = BankForms.read(former);
		TLObject part = BankForms.part(document, form.type());
		BankForms.write(part, form);
		BankRecords.update(part, FAILED_CHECKS, former.tValueByName(FAILED_CHECKS));
		book(document, Map.of(), uncommitted);
	}

	/**
	 * Fills in the form with what another parser reads in the same file, and books that. What was booked stays with everything a person has
	 * decided about it, unless the document is about another account or portfolio now: then it is booked there, as if it had been moved.
	 *
	 * @param result
	 *        What can be booked, see {@link #keptBecause(Map, Collection)}.
	 */
	static void replace(TLObject document, ParseResult result) {
		TLObject part = BankRecords.part(document);
		BankForm before = BankForms.read(part);
		BankForm form = BankForm.of(result);
		TLObject dossier = dossierOf(document);
		boolean isOfAccount = before.type() == BankForm.Type.ACCOUNT && form.type() == BankForm.Type.ACCOUNT;
		if (isMoved(document, form)) {
			separateTransfers(BankRecords.sourcesOf(document));
			fill(document, result);
			moved(document);
		} else {
			if (isOfAccount) {
				Map<String, String> keys = keys(before.lines(), form.lines());
				separateTransfers(lost(document, keys, form));
				Stream.concat(BankRecords.sourcesOf(document).stream(), Payments.objects(part.tValueByName(BankForms.LINES)).stream()).filter(line -> keys.containsKey(BankRecords.key(line)))
					.forEach(line -> line.tUpdateByName(BankRecords.ROW_KEY, keys.get(BankRecords.key(line))));
			} else if (before.type().isOfSecurities() && form.type().isOfSecurities()) {
				SecurityImport.follow(document, before, form);
			}
			bookAlone(document, result);
			if (isOfAccount) {
				// Of two texts, the booking has kept the longer one.
				Map<TLObject, Map<String, BankLine>> documents = new HashMap<>();
				BankRecords.sourcesOf(document).stream().map(TLObject::tContainer).filter(owner -> owner != null && !Payments.isPayment(owner)).distinct()
					.forEach(posting -> BankValues.restate(posting, documents));
			}
		}
		fileFrom(document, dossier);
	}

	/** Whether the document states another account or portfolio than the one it is booked on, and not only since that one was changed. */
	private static boolean isMoved(TLObject document, BankForm form) {
		TLObject part = BankRecords.part(document);
		Object stated = part.tValueByName(BankRecords.STATED_ACCOUNT);
		if (!isBooked(part) || form.account() == null || form.account().equals(stated)) {
			return false;
		}
		boolean isOfAccount = BankRecords.isOfAccount(part);
		TLObject found = isOfAccount ? account(document, form.account()) : SecurityImport.portfolio(document, form.account());
		// One that named none is booked where somebody has put it.
		return found != (isOfAccount ? BankRecords.account(part) : BankRecords.portfolio(part)) && (found != null || stated != null);
	}

	/** The dossier the document belongs into by what is booked from it, <code>null</code> if nothing is. */
	private static TLObject dossierOf(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (!isBooked(part)) {
			return null;
		}
		return BankRecords.isOfAccount(part) ? BankRecords.account(part).tContainer() : SecurityImport.dossierOf(document);
	}

	/** If the application has put the document into the dossier it is not about any more, it goes from there into the other one. */
	private static void fileFrom(TLObject document, TLObject former) {
		TLObject dossier = dossierOf(document);
		Set<TLObject> filed = new LinkedHashSet<>(Payments.objects(document.tValueByName(FILED_DOSSIERS)));
		if (former == null || former == dossier || !filed.contains(former)) {
			return;
		}
		file(document, dossier);
		Set<TLObject> dossiers = new LinkedHashSet<>(Payments.objects(document.tValueByName(Payments.DOSSIERS)));
		filed = new LinkedHashSet<>(Payments.objects(document.tValueByName(FILED_DOSSIERS)));
		filed.remove(former);
		dossiers.remove(former);
		document.tUpdateByName(FILED_DOSSIERS, filed);
		document.tUpdateByName(Payments.DOSSIERS, dossiers);
		if (dossiers.isEmpty() && document.tValueByName("filingState") == filingState("filed")) {
			document.tUpdateByName("filingState", filingState("unmatched"));
		}
	}

	/**
	 * The new keys of the lines that have another one since they were read otherwise, as far as there is no doubt which ones are the same.
	 *
	 * <p>
	 * There is none if the document has the same amounts in the same order as before, and if that order cannot be the reverse one: the lines are
	 * turned round by their days, and these may be what was read otherwise. Else, a line is the same as the only one with its amount that it has the day, the
	 * payee or the purpose in common with.
	 * </p>
	 */
	static Map<String, String> keys(List<BankLine> before, List<BankLine> now) {
		Map<String, String> result = new HashMap<>();
		List<Long> amounts = before.stream().map(line -> Long.valueOf(line.amount())).toList();
		List<Long> reversed = new ArrayList<>(amounts);
		Collections.reverse(reversed);
		if (amounts.equals(now.stream().map(line -> Long.valueOf(line.amount())).toList())
			&& (!amounts.equals(reversed) || before.stream().map(BankLine::day).toList().equals(now.stream().map(BankLine::day).toList()))) {
			IntStream.range(0, now.size()).filter(n -> !before.get(n).key().equals(now.get(n).key())).forEach(n -> result.put(before.get(n).key(), now.get(n).key()));
			return result;
		}
		List<BankLine> former = without(before, now);
		List<BankLine> added = without(now, before);
		for (BankLine line : former) {
			List<BankLine> same = added.stream().filter(other -> isSame(line, other)).toList();
			if (same.size() == 1 && former.stream().filter(other -> isSame(other, same.get(0))).count() == 1) {
				result.put(line.key(), same.get(0).key());
			}
		}
		return result;
	}

	/** The lines whose key none of the others has. */
	private static List<BankLine> without(List<BankLine> lines, List<BankLine> others) {
		Set<String> keys = others.stream().map(BankLine::key).collect(Collectors.toSet());
		return lines.stream().filter(line -> !keys.contains(line.key())).toList();
	}

	private static boolean isSame(BankLine first, BankLine second) {
		return first.amount() == second.amount() && (first.day().equals(second.day()) || isSame(first.posting().counterparty(), second.posting().counterparty())
			|| isSame(first.posting().purpose(), second.posting().purpose()));
	}

	private static boolean isSame(String first, String second) {
		return first != null && !first.isBlank() && first.equals(second);
	}

	/** The sources with the document that have no line any more, before the others get their new keys. */
	private static List<TLObject> lost(TLObject document, Map<String, String> keys, BankForm form) {
		Set<String> kept = form.lines().stream().map(BankLine::key).collect(Collectors.toCollection(HashSet::new));
		kept.addAll(keys.keySet());
		return BankRecords.sourcesOf(document).stream().filter(source -> !kept.contains(BankRecords.key(source))).toList();
	}

	/**
	 * Which of the documents are better left as they are booked, and why, if all of them are booked as another parser reads them: a payment would go, or get other
	 * amounts, about which a person has said something, or a booking would be there twice, since a document that is not among them states it as before.
	 *
	 * @param documents
	 *        What is read in each of them.
	 * @param unknown
	 *        Further documents of which it is not known what becomes of them.
	 */
	static Map<TLObject, ResKey> keptBecause(Map<TLObject, ParseResult> documents, Collection<TLObject> unknown) {
		Map<TLObject, List<TLObject>> lost = new LinkedHashMap<>();
		documents.forEach((document, result) -> {
			TLObject part = BankRecords.part(document);
			BankForm form = BankForm.of(result);
			lost.put(document, isMoved(document, form) ? BankRecords.sourcesOf(document)
				: BankRecords.isOfAccount(part) ? lost(document, keys(BankForms.lines(part), form.lines()), form)
				: BankForms.type(part).isOfSecurities() ? SecurityImport.lost(document, BankForms.read(part), form) : List.of());
		});
		Set<TLObject> all = lost.values().stream().flatMap(List::stream).collect(Collectors.toSet());
		Map<TLObject, ResKey> result = new LinkedHashMap<>();
		documents.forEach((document, read) -> {
			ResKey reason = keptBecause(document, read, lost.get(document), all, unknown);
			if (reason != null) {
				result.put(document, reason);
			}
		});
		return result;
	}

	/**
	 * @param lost
	 *        The sources with the document that go.
	 * @param all
	 *        Those that go with any of the documents.
	 */
	private static ResKey keptBecause(TLObject document, ParseResult read, List<TLObject> lost, Set<TLObject> all, Collection<TLObject> unknown) {
		TLObject part = BankRecords.part(document);
		BankForm form = BankForm.of(read);
		if (isMoved(document, form)) {
			// Also if another document states the same: that one would stay, and not be found there.
			if (lost.stream().map(BankImport::paymentOf).anyMatch(payment -> payment != null && BankRecords.isOfPerson(payment))) {
				return I18NConstants.KEPT_MOVED;
			}
		} else if (BankRecords.isOfAccount(part) ? losesLines(lost, all) : BankForms.type(part).isOfSecurities() && SecurityImport.loses(document, BankForms.read(part), read)) {
			return I18NConstants.KEPT_ADDED;
		}
		if (otherwise(document, form).isEmpty()) {
			return null;
		}
		return lost.stream().map(TLObject::tContainer).filter(owner -> owner != null && !Payments.isPayment(owner)).flatMap(posting -> BankRecords.sources(posting).stream())
			.filter(source -> !all.contains(source)).map(BankRecords::document).filter(other -> other != null && other != document && !unknown.contains(other)).findFirst()
			.map(other -> (ResKey) I18NConstants.KEPT_STATED__DOCUMENT.fill(MetaLabelProvider.INSTANCE.getLabel(other))).orElse(null);
	}

	private static boolean losesLines(List<TLObject> sources, Set<TLObject> all) {
		return sources.stream().filter(source -> isLastOf(all, source)).map(BankImport::paymentOf).anyMatch(payment -> payment != null && BankRecords.isOfPerson(payment));
	}

	/** What is written of each line or settlement, in this order. All days it has are in one entry. */
	private enum Entry {
		ACCOUNT, KEY, DAYS, AMOUNT, COUNTERPARTY, PURPOSE
	}

	/** Separates the entries of what is written of a line, and the days. */
	private static final String TAB = "\t", COMMA = ",";

	/**
	 * The lines and settlements the form has otherwise than what is booked from the document, each in the form {@link #statesOne} compares. If nothing is booked, these are all.
	 */
	static List<String> otherwise(TLObject document, BankForm form) {
		TLObject part = BankRecords.part(document);
		List<String> stated = stated(form);
		if (!isBooked(part) || isMoved(document, form)) {
			return stated;
		}
		List<String[]> before = stated(BankForms.read(part)).stream().map(BankImport::entries).toList();
		return stated.stream().filter(line -> before.stream().noneMatch(other -> isSame(entries(line), other))).toList();
	}

	/** Whether one of the lines or settlements is the same as one of the others. */
	static boolean statesOne(Collection<String> lines, Collection<String> others) {
		List<String[]> compared = others.stream().map(BankImport::entries).toList();
		return lines.stream().map(BankImport::entries).anyMatch(line -> compared.stream().anyMatch(other -> isSame(line, other)));
	}

	private static List<String> stated(BankForm form) {
		return Stream.concat(
			form.lines().stream().map(line -> written(form.account(), line.key(),
				Stream.of(line.posting().valueDate(), line.posting().bookingDate(), line.executedAt()).filter(Objects::nonNull).distinct().map(String::valueOf).collect(Collectors.joining(COMMA)),
				String.valueOf(line.amount()), line.posting().counterparty(), line.posting().purpose())),
			// Two trades are the same if all of this is.
			form.settlements().stream().map(settlement -> written(form.account(), String.join("/", settlement.units().security() == null ? "" : SecurityImport.nameOf(settlement.units().security()),
				String.valueOf(settlement.day()), plain(settlement.units().quantity()), plain(settlement.units().gross())), null, null, null, null)))
			.toList();
	}

	private static String plain(BigDecimal number) {
		return number == null ? "" : number.stripTrailingZeros().toPlainString();
	}

	private static String written(String... entries) {
		return Stream.of(entries).map(entry -> entry == null ? "" : entry.replaceAll("\\s+", " ")).collect(Collectors.joining(TAB));
	}

	private static String[] entries(String written) {
		return written.split(TAB, -1);
	}

	private static boolean isSame(String[] line, String[] other) {
		String account = line[Entry.ACCOUNT.ordinal()];
		String otherAccount = other[Entry.ACCOUNT.ordinal()];
		if (!account.isEmpty() && !otherAccount.isEmpty() && !account.equals(otherAccount)) {
			return false;
		}
		// Without any text, nothing tells them apart.
		return line[Entry.KEY.ordinal()].equals(other[Entry.KEY.ordinal()]) || !line[Entry.AMOUNT.ordinal()].isEmpty() && line[Entry.AMOUNT.ordinal()].equals(other[Entry.AMOUNT.ordinal()])
			&& !Collections.disjoint(List.of(line[Entry.DAYS.ordinal()].split(COMMA)), List.of(other[Entry.DAYS.ordinal()].split(COMMA)))
			&& BookingTexts.compare(line[Entry.COUNTERPARTY.ordinal()], line[Entry.PURPOSE.ordinal()], other[Entry.COUNTERPARTY.ordinal()], other[Entry.PURPOSE.ordinal()]) != Agreement.CONFLICT;
	}

	/** Whether nothing states the posting any more without the given sources. */
	private static boolean isLastOf(Collection<TLObject> sources, TLObject source) {
		TLObject owner = source.tContainer();
		return owner != null && (Payments.isPayment(owner) || sources.containsAll(BankRecords.sources(owner)));
	}

	private static TLObject paymentOf(TLObject source) {
		TLObject owner = source.tContainer();
		return owner == null || Payments.isPayment(owner) ? owner : owner.tContainer();
	}

	/**
	 * Takes transfers between two accounts apart that the application has put together, if one of the lines goes with the given sources. The other one is an open payment
	 * again.
	 */
	private static void separateTransfers(List<TLObject> sources) {
		sources.stream().filter(source -> isLastOf(sources, source)).map(BankImport::paymentOf).filter(Objects::nonNull).distinct()
			.filter(payment -> BankRecords.isFromDocument(payment) && !Settlements.isSettled(payment)).forEach(payment -> {
				List<TLObject> stated = Payments.postings(payment).stream().filter(Transfers::isStated).toList();
				if (stated.size() > 1) {
					payment.tUpdateByName(Payments.POSTINGS, List.of());
					stated.forEach(posting -> {
						Transfers.separate(posting, payment);
						// Nobody has said that it is none.
						BankRecords.update(posting.tContainer(), AutomaticAssignment.DECIDED, null);
					});
					payment.tDelete();
				}
			});
	}

	/** Whether the running transaction has changed anything yet. */
	private static boolean hasUncommitted() {
		return ((DBKnowledgeBase) PersistencyLayer.getKnowledgeBase()).hasUncommittedChanges();
	}

	/**
	 * Fills in the form of the document, also if something is wrong with it: a person sees what was read.
	 *
	 * <p>
	 * What was booked before stays as it is if the document fails now, and the form with it.
	 * </p>
	 *
	 * @return Whether the form says now what was read.
	 */
	private static boolean fill(TLObject document, ParseResult result) {
		BankForm form = BankForm.of(result);
		List<ResKey> failed = BankProblems.of(result);
		TLObject part = BankRecords.part(document);
		if (part != null && isBooked(part)) {
			List<ResKey> problems = BankProblems.together(failed, FormChecks.problems(form));
			if (problems.isEmpty()) {
				problems = ParserReplacement.waitsBecause(document, form);
			}
			if (!problems.isEmpty()) {
				BankRecords.update(part, "documentType", form.documentType());
				BankRecords.update(part, "parserVersion", form.parserVersion());
				BankRecords.update(part, FAILED_CHECKS, BankProblems.stored(problems));
				conclude(part, "failed", problems);
				return false;
			}
			if (form.type() != BankForms.type(part) && !(form.type().isOfSecurities() && BankForms.type(part).isOfSecurities())) {
				// It is a document about something else now, also as long as there is nowhere to book it.
				BankRecords.withdraw(BankRecords.sourcesOf(document));
			}
		}
		part = BankForms.part(document, form.type());
		BankForms.write(part, form);
		BankRecords.update(part, FAILED_CHECKS, BankProblems.stored(failed));
		ParserReplacement.follows(document);
		return true;
	}

	/** Whether something was booked or recorded from the document. */
	static boolean isBooked(TLObject part) {
		return BankRecords.account(part) != null || BankRecords.portfolio(part) != null;
	}

	/** Whether the document is one of a former version that has not got its form yet. */
	public static boolean needsForm(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part != null && part.tValueByName(BankForms.FORM_STATE) == BankForms.state(BankForms.PENDING);
	}

	/** The documents of a former version that have not got their form yet. */
	public static List<TLObject> withoutForm() {
		return Payments.objects(BankForms.state(BankForms.PENDING).tReferers(BankRecords.formStatePart())).stream().map(TLObject::tContainer).filter(Objects::nonNull)
			.toList();
	}

	/** What {@link #complete} is told about the document. It needs no transaction. */
	public static Object readAgain(TLObject document) {
		return read(document);
	}

	/**
	 * Gives a document of a former version its form. What is booked, what a person has assigned or decided, and what is still to be
	 * decided, stays. So does everything of a document that no parser reads any more, or reads differently now.
	 *
	 * @param read
	 *        What {@link #readAgain} has answered.
	 */
	public static void complete(TLObject document, Object read) {
		if (!needsForm(document)) {
			return;
		}
		TLObject part = BankRecords.part(document);
		ParseResult result = (ParseResult) read;
		BankForm form = result == null ? null : BankForm.of(result);
		List<ResKey> failed = result == null ? List.of() : BankProblems.of(result);
		// Nothing is booked from it, and nothing to be decided about it.
		boolean isFree = !isBooked(part) && BankRecords.undecided(part).isEmpty();
		if (form == null || !isFree && (form.type() != BankForms.type(part) || !hasQuestions(part, form)
			|| isBooked(part) && !BankProblems.together(failed, FormChecks.problems(form)).isEmpty())) {
			BankRecords.update(part, BankForms.FORM_STATE, BankForms.state(BankForms.MISSING));
			return;
		}
		if (form.type() != BankForms.type(part)) {
			// Nothing depends on it. It was taken for something else by its kind alone.
			Object state = part.tValueByName(Payments.STATE);
			Object problem = part.tValueByName("problem");
			part = BankForms.part(document, form.type());
			BankRecords.update(part, Payments.STATE, state);
			BankRecords.update(part, "problem", problem);
		}
		BankForms.write(part, form);
		BankRecords.update(part, FAILED_CHECKS, BankProblems.stored(failed));
	}

	/** Whether the lines a person has to decide about are in the form. */
	private static boolean hasQuestions(TLObject part, BankForm form) {
		return form.type() != BankForm.Type.ACCOUNT || form.lines().stream().map(BankLine::key).collect(Collectors.toSet())
			.containsAll(BankRecords.undecided(part).stream().map(BankRecords::key).toList());
	}

	/** The part of the document with its form. A document of a former version that has none is read for it, <code>null</code> if no parser can do that. */
	static TLObject filled(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (part == null || BankForms.isFilled(part)) {
			return part;
		}
		ParseResult result = read(document);
		if (result == null) {
			return null;
		}
		complete(document, result);
		// Another form may have taken the place of the part.
		part = BankRecords.part(document);
		if (!BankForms.isFilled(part)) {
			fill(document, result);
			part = BankRecords.part(document);
		}
		return BankForms.isFilled(part) ? part : null;
	}

	/**
	 * Books the document once more by its form, e.g. since it was moved, or its account is there now.
	 *
	 * @return Whether it has a form.
	 */
	static boolean bookAgain(TLObject document) {
		boolean uncommitted = hasUncommitted();
		if (filled(document) == null) {
			return false;
		}
		book(document, Map.of(), uncommitted);
		return true;
	}

	/**
	 * Books the document with the decision about a line.
	 *
	 * @param posting
	 *        The booking the line is, <code>null</code> if it is another one.
	 */
	static void decide(TLObject document, TLObject line, TLObject posting) {
		String key = BankRecords.key(line);
		if (Settlements.isQuestion(key)) {
			Settlements.decide(document, line, posting);
			return;
		}
		boolean uncommitted = hasUncommitted();
		if (filled(document) == null) {
			throw new TopLogicException(I18NConstants.ERROR_NOT_READ__DOCUMENT.fill(document));
		}
		Map<String, TLObject> decision = new HashMap<>();
		decision.put(key, posting);
		book(document, decision, uncommitted);
	}

	/** What is wrong with the form, by what the parser and the application have to say about it. */
	private static List<ResKey> problems(TLObject part, BankForm form) {
		return BankProblems.together(BankProblems.restored((String) part.tValueByName(FAILED_CHECKS)), FormChecks.problems(form));
	}

	/** Books what the form of the document says. */
	private static TLObject book(TLObject document, Map<String, TLObject> decisions, boolean uncommitted) {
		TLObject part = BankRecords.part(document);
		BankForm form = BankForms.read(part);
		List<ResKey> problems = problems(part, form);
		if (!problems.isEmpty()) {
			conclude(part, "failed", problems);
			return part;
		}
		if (form.type() == BankForm.Type.PLAIN) {
			// It is no part of the statements of the account, so that none of them seems to be there because of it.
			TLObject account = account(document, form.account());
			if (account == null) {
				unknownAccount(document, part);
			} else {
				conclude(part, "nothingToBook", List.of());
				file(document, account.tContainer());
			}
			return part;
		}
		if (!isBooked(part)) {
			List<ResKey> waits = ParserReplacement.waitsBecause(document, form);
			if (!waits.isEmpty()) {
				conclude(part, "failed", waits);
				return part;
			}
		}
		if (form.type().isOfSecurities()) {
			SecurityImport.book(document, part, form.result(), decisions);
			return part;
		}
		TLObject booked = BankRecords.account(part);
		TLObject account = booked == null ? account(document, form.account()) : booked;
		if (account == null) {
			unknownAccount(document, part);
			return part;
		}
		Object currency = account.tValueByName(Payments.CURRENCY);
		if (!BankForm.CURRENCY.equals(currency)) {
			conclude(part, "failed", List.of(I18NConstants.NOT_BOOKED_CURRENCY__ACCOUNT_CURRENCY.fill(MetaLabelProvider.INSTANCE.getLabel(account), currency)));
			return part;
		}
		BankRecords.update(part, Payments.ACCOUNT, account);
		account.tTouch();
		new BankImport(document, part, form.lines(), account).bookLines(part, decisions, uncommitted);
		if (booked == null) {
			file(document, account.tContainer());
		}
		Settlements.match((TLObject) document.tValueByName(Payments.AREA));
		return part;
	}

	/** The document waits for its account. */
	private static void unknownAccount(TLObject document, TLObject part) {
		((TLObject) document.tValueByName(Payments.AREA)).tTouch();
		waitForAccount(part);
	}

	private static void waitForAccount(TLObject part) {
		Object iban = part.tValueByName(BankRecords.STATED_ACCOUNT);
		conclude(part, "noAccount",
			List.of(iban == null ? I18NConstants.NOT_BOOKED_NO_DOSSIER : I18NConstants.NOT_BOOKED_NO_ACCOUNT__IBAN.fill(iban)));
	}

	/**
	 * Books the documents that wait for the account: those that state its IBAN, and those of its dossier that name no
	 * account.
	 *
	 * <p>
	 * First, the payments that remember a line of one of them get it back: any of the documents may state it.
	 * </p>
	 *
	 * <p>
	 * Of the documents that wait, in all areas, only the stated account is loaded.
	 * </p>
	 */
	static void bookWaiting(TLObject account) {
		Object iban = account.tValueByName(BankRecords.IBAN);
		TLObject dossier = account.tContainer();
		List<TLObject> waiting = BankRecords.waiting();
		List<TLObject> found = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, waiting, BankRecords.STATED_ACCOUNT);
			for (TLObject part : waiting) {
				Object stated = part.tValueByName(BankRecords.STATED_ACCOUNT);
				if (stated == null ? isIn(part.tContainer(), dossier) : stated.equals(iban)) {
					found.add(part);
				}
			}
		}
		Object area = account.tValueByName(Payments.AREA);
		boolean uncommitted = hasUncommitted();
		Map<TLObject, BankForm> documents = new LinkedHashMap<>();
		found.stream().sorted(Comparator.comparing((TLObject part) -> Days.of(part.tValueByName("to")), Comparator.nullsLast(Comparator.naturalOrder())))
			.map(TLObject::tContainer).filter(document -> document != null && document.tValueByName(Payments.AREA) == area).forEach(document -> {
				TLObject part = filled(document);
				if (part != null) {
					documents.put(document, BankForms.read(part));
				}
			});
		documents.forEach((document, form) -> {
			if (problems(BankRecords.part(document), form).isEmpty() && account(document, form.account()) == account
				&& BankForm.CURRENCY.equals(account.tValueByName(Payments.CURRENCY))) {
				returnFormer(account, form.lines(), BankRecords.sourcesOf(document));
			}
		});
		for (TLObject document : documents.keySet()) {
			book(document, Map.of(), uncommitted || hasUncommitted());
		}
	}

	private static boolean isIn(TLObject document, TLObject dossier) {
		return document != null && Payments.objects(document.tValueByName(Payments.DOSSIERS)).contains(dossier);
	}

	/** Takes the bookings back, and books the document again where it is now. */
	static void moved(TLObject document) {
		TLObject part = BankRecords.part(document);
		clearUndecided(part);
		if (BankRecords.isOfAccount(part)) {
			BankRecords.update(part, Payments.ACCOUNT, null);
		} else if (BankForms.type(part).isOfSecurities()) {
			BankRecords.update(part, Portfolios.PORTFOLIO, null);
			// They are securities of the former area.
			BankRecords.positions(part).forEach(position -> BankRecords.update(position, Portfolios.SECURITY, null));
		}
		BankRecords.withdraw(BankRecords.sourcesOf(document));
		if (!bookAgain(document)) {
			unread(document);
		}
	}

	/** The file of the document fits no parser any more. What is booked stays. */
	static void unread(TLObject document) {
		conclude(BankRecords.part(document), "failed", List.of(I18NConstants.ERROR_NOT_READ__DOCUMENT.fill(MetaLabelProvider.INSTANCE.getLabel(document))));
	}

	/** The document has a file now that is none of a bank: its bookings go with the former one. */
	static void forget(TLObject document) {
		TLObject part = BankRecords.part(document);
		clearUndecided(part);
		document.tUpdateByName(BankRecords.BANK_DOCUMENT, null);
		part.tDelete();
		BankRecords.withdraw(BankRecords.sourcesOf(document));
	}

	/**
	 * Puts the document into the dossier of the account or the security it has just been booked on, unless a person has put it into another
	 * one. While it is being read, the filing does that.
	 */
	static void file(TLObject document, TLObject dossier) {
		TLObject state = (TLObject) document.tValueByName("filingState");
		if (dossier == null || state == filingState("pending") || state == filingState("reading")) {
			return;
		}
		Set<TLObject> filed = new LinkedHashSet<>(Payments.objects(document.tValueByName(FILED_DOSSIERS)));
		Set<TLObject> dossiers = new LinkedHashSet<>(Payments.objects(document.tValueByName(Payments.DOSSIERS)));
		if (dossiers.contains(dossier) || !filed.containsAll(dossiers)) {
			return;
		}
		dossiers.add(dossier);
		filed.add(dossier);
		document.tUpdateByName(FILED_DOSSIERS, filed);
		document.tUpdateByName(Payments.DOSSIERS, dossiers);
		if (state != filingState("failed")) {
			document.tUpdateByName("duplicateOf", null);
			document.tUpdateByName("filingState", filingState("filed"));
		}
	}

	private static TLObject filingState(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:FilingState#" + name);
	}

	/** The document waits for an account again, after the one it was booked on was deleted. */
	static void accountLost(TLObject part) {
		clearUndecided(part);
		BankRecords.update(part, Payments.ACCOUNT, null);
		waitForAccount(part);
	}

	/** Nothing about the document is to be decided any more. */
	static void clearUndecided(TLObject part) {
		List<TLObject> lines = BankRecords.undecided(part);
		if (BankRecords.isOfAccount(part)) {
			lines.forEach(BankImport::settled);
		} else if (!lines.isEmpty()) {
			part.tUpdateByName(BankRecords.UNDECIDED_LINES, List.of());
			lines.forEach(TLObject::tDelete);
		}
	}

	private static void settled(TLObject line) {
		BankRecords.update(line, BankForms.UNDECIDED, Boolean.FALSE);
		if (!Payments.objects(line.tValueByName(BankRecords.CANDIDATES)).isEmpty()) {
			line.tUpdateByName(BankRecords.CANDIDATES, List.of());
		}
	}

	static void conclude(TLObject part, String state, List<ResKey> problems) {
		BankRecords.update(part, Payments.STATE, BankRecords.state(state));
		BankRecords.update(part, "problem", BankProblems.stored(problems));
	}

	static String stated(AccountRef account) {
		return switch (account) {
			case AccountRef.Iban iban -> iban.iban();
			case AccountRef.Depot depot -> depot.depot();
			case AccountRef.DepotPosition position -> position.depot();
			case null, default -> null;
		};
	}

	/** The account the document is booked on, or would be if nothing else kept it from that. */
	static TLObject accountOf(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (part == null) {
			return null;
		}
		TLObject booked = BankRecords.account(part);
		String stated = (String) part.tValueByName(BankRecords.STATED_ACCOUNT);
		return booked != null || stated == null ? booked : withIban(document, stated);
	}

	private static TLObject withIban(TLObject document, String iban) {
		List<TLObject> accounts = BankRecords.withIban((TLObject) document.tValueByName(Payments.AREA), iban);
		return accounts.size() == 1 ? accounts.get(0) : null;
	}

	/** The account with the stated IBAN, or if the document names none, the one of the dossier it is in. */
	private static TLObject account(TLObject document, String iban) {
		if (iban != null) {
			return withIban(document, iban);
		}
		List<TLObject> accounts = Payments.objects(document.tValueByName(Payments.DOSSIERS)).stream()
			.map(Payments::accountOf).filter(account -> account != null).toList();
		return accounts.size() == 1 ? accounts.get(0) : null;
	}

	private void bookLines(TLObject part, Map<String, TLObject> decisions, boolean uncommitted) {
		List<BankLine> lines = _lines;
		returnFormer(_account, lines, BankRecords.sourcesOf(_document));
		List<TLObject> own = BankRecords.sourcesOf(_document);
		Set<TLObject> postings = new LinkedHashSet<>();
		for (TLObject source : own) {
			TLObject owner = source.tContainer();
			if (owner != null && !Payments.isPayment(owner) && Payments.account(owner) == _account) {
				postings.add(owner);
			}
		}
		postings.addAll(BankRecords.withAmounts(_account,
			lines.stream().map(line -> Double.valueOf(Cents.toAmount(line.amount()))).collect(Collectors.toSet()), uncommitted));
		try (PreloadContext context = new PreloadContext()) {
			BankRecords.preloadSources(context, postings);
			recognize(lines, List.copyOf(postings), decisions);
		}
		for (BankLine line : lines) {
			if (_undecided.containsKey(line)) {
				continue;
			}
			TLObject posting = _known.get(line);
			if (posting == null) {
				posting = create(line);
			} else {
				List<TLObject> sources = BankRecords.sources(posting);
				BankValues.add(posting, line, sources.isEmpty() || BankRecords.key(sources.get(0)).equals(line.key()));
			}
			BankRecords.addSource(posting, _document, line.key(), line.number());
		}
		storeUndecided();
		conclude(part, _undecided.isEmpty() ? "booked" : "undecided", List.of());

		// The file was replaced, or the parser reads it differently now.
		Set<TLObject> present = new HashSet<>();
		for (BankLine line : lines) {
			TLObject posting = _known.get(line);
			if (posting != null) {
				BankRecords.sources(posting).stream().filter(source -> line.key().equals(BankRecords.key(source))).forEach(present::add);
			}
		}
		List<TLObject> former = own.stream().filter(TLObject::tValid).filter(source -> !present.contains(source)).toList();
		if (!former.isEmpty()) {
			BankRecords.withdraw(former);
		}
	}

	private void recognize(List<BankLine> lines, List<TLObject> postings, Map<String, TLObject> decisions) {
		Map<String, TLObject> byKey = new HashMap<>();
		for (TLObject posting : postings) {
			BankRecords.sources(posting).forEach(source -> byKey.putIfAbsent(BankRecords.key(source), posting));
		}
		for (BankLine line : lines) {
			known(line, byKey.get(line.key()));
		}

		Set<BankLine> separate = Collections.newSetFromMap(new IdentityHashMap<>());
		for (BankLine line : open(lines)) {
			if (decisions.containsKey(line.key())) {
				TLObject decision = decisions.get(line.key());
				if (decision == null) {
					separate.add(line);
				} else {
					known(line, decision);
				}
			}
		}
		Map<Long, List<BankLine>> byAmount = open(lines).stream().filter(line -> !separate.contains(line))
			.collect(Collectors.groupingBy(line -> Long.valueOf(line.amount()), LinkedHashMap::new, Collectors.toList()));
		Map<Long, List<TLObject>> candidates = postings.stream().collect(Collectors.groupingBy(posting -> Long.valueOf(Cents.ofPosting(posting))));
		byAmount.forEach((amount, same) -> {
			List<TLObject> booked = candidates.getOrDefault(amount, List.of());
			compareWithLines(same, booked.stream().filter(posting -> !BankRecords.sources(posting).isEmpty()).toList());
			compareWithHand(open(same), booked.stream().filter(posting -> BankRecords.sources(posting).isEmpty()).toList());
		});
	}

	private void known(BankLine line, TLObject posting) {
		if (posting != null && _used.add(posting)) {
			_known.put(line, posting);
		}
	}

	/** The lines nothing is known about yet. */
	private List<BankLine> open(List<BankLine> lines) {
		return lines.stream().filter(line -> !_known.containsKey(line) && !_undecided.containsKey(line)).toList();
	}

	/**
	 * Gives the payments back the lines they have lost with the former account. If a payment was assigned otherwise since, so
	 * that the line does not fit any more, it is an open payment of its own.
	 *
	 * @param own
	 *        The sources with the document of the lines.
	 */
	private static void returnFormer(TLObject account, List<BankLine> lines, List<TLObject> own) {
		Map<String, BankLine> byKey = lines.stream().collect(Collectors.toMap(BankLine::key, Function.identity(), (a, b) -> a));
		for (TLObject source : own) {
			TLObject payment = source.tContainer();
			BankLine line = byKey.get(BankRecords.key(source));
			if (payment == null || !Payments.isPayment(payment) || line == null) {
				continue;
			}
			TLObject document = BankRecords.document(source);
			// Another document that states the line may have brought it back already.
			TLObject posting = Payments.postings(payment).stream()
				.filter(other -> Payments.account(other) == account && Cents.ofPosting(other) == line.amount()).findFirst().orElse(null);
			if (posting == null && Payments.open(payment) == line.amount()) {
				posting = posting(payment, account, line);
				List<TLObject> postings = new ArrayList<>(Payments.postings(payment));
				if (postings.stream().allMatch(Payments::isAssigned)) {
					postings.add(0, posting);
				} else {
					posting.tUpdateByName(Payments.ASSIGNED, Boolean.TRUE);
					postings.add(posting);
				}
				payment.tUpdateByName(Payments.POSTINGS, postings);
				Payments.settle(payment);
			}
			BankRecords.remove(payment, BankRecords.FORMER_SOURCES, source);
			if (posting != null) {
				BankValues.add(posting, line, !Transfers.isStated(posting));
				BankRecords.addSource(posting, document, line.key(), line.number());
			}
		}
	}

	private void compareWithLines(List<BankLine> lines, List<TLObject> postings) {
		List<TLObject> candidates = postings.stream().filter(posting -> !_used.contains(posting)).toList();
		if (lines.isEmpty() || candidates.isEmpty()) {
			return;
		}
		Agreement[][] table = new Agreement[lines.size()][candidates.size()];
		for (int n = 0; n < lines.size(); n++) {
			BankLine line = lines.get(n);
			for (int m = 0; m < candidates.size(); m++) {
				TLObject candidate = candidates.get(m);
				if (isSameDay(line, candidate)) {
					table[n][m] = BookingTexts.compare(line.posting().counterparty(), line.posting().purpose(),
						(String) candidate.tValueByName("counterparty"), (String) candidate.tValueByName(BankRecords.PURPOSE));
				}
			}
		}
		int[] decided = LineMatching.assign(table);
		for (int n = 0; n < lines.size(); n++) {
			if (decided[n] >= 0) {
				known(lines.get(n), candidates.get(decided[n]));
			} else if (decided[n] == LineMatching.UNDECIDED) {
				Agreement[] row = table[n];
				_undecided.put(lines.get(n), IntStream.range(0, row.length).filter(m -> row[m] != null).mapToObj(candidates::get).toList());
			}
		}
	}

	/**
	 * Whether a line and a booking are of the same day: if both state the value date and the booking date, they have the
	 * same value date. If one states a single date, whatever it calls it, that is one of the dates of the other.
	 */
	private static boolean isSameDay(BankLine line, TLObject posting) {
		Set<Object> stated = new HashSet<>();
		stated.add(line.posting().valueDate());
		stated.add(line.posting().bookingDate());
		stated.remove(null);
		Object valueDate = Days.of(posting.tValueByName(BankRecords.VALUE_DATE));
		Set<Object> booked = new HashSet<>();
		booked.add(valueDate);
		booked.add(Days.of(posting.tValueByName(BankRecords.BOOKING_DATE)));
		booked.remove(null);
		if (line.posting().valueDate() != null && line.posting().bookingDate() != null && valueDate != null
			&& posting.tValueByName(BankRecords.BOOKING_DATE) != null) {
			return line.posting().valueDate().equals(valueDate);
		}
		if (stated.isEmpty()) {
			stated.add(line.executedAt());
		}
		if (booked.isEmpty()) {
			booked.add(Days.of(posting.tContainer().tValueByName(Payments.DATE)));
		}
		return !Collections.disjoint(stated, booked);
	}

	private void compareWithHand(List<BankLine> lines, List<TLObject> postings) {
		if (lines.isEmpty() || postings.isEmpty()) {
			return;
		}
		List<HandMatching.Entry> stated = lines.stream().map(line -> {
			String purpose = line.posting().purpose() == null || line.posting().purpose().isBlank() ? line.posting().bookingText() : line.posting().purpose();
			return new HandMatching.Entry(line.day().toEpochDay(), 0, line.posting().counterparty(), purpose,
				BookingTexts.normalize(line.posting().counterparty()) + "/" + BookingTexts.normalize(purpose));
		}).toList();
		List<TLObject> candidates = postings.stream().filter(posting -> posting.tContainer().tValueByName(Payments.DATE) != null).toList();
		List<HandMatching.Entry> entered = candidates.stream().map(posting -> {
			TLObject payment = posting.tContainer();
			String payee = (String) payment.tValueByName(BankRecords.PAYEE);
			String purpose = (String) payment.tValueByName(BankRecords.PURPOSE);
			List<Object> rest = new ArrayList<>(List.of(BookingTexts.normalize(payee), BookingTexts.normalize(purpose)));
			rest.add(payment.tValueByName("invoice"));
			rest.add(payment.tValueByName("notes"));
			Payments.postings(payment).stream().filter(other -> other != posting)
				.forEach(other -> rest.addAll(List.of(Payments.account(other), Long.valueOf(Cents.ofPosting(other)))));
			return new HandMatching.Entry(Days.of(payment.tValueByName(Payments.DATE)).toEpochDay(),
				Payments.isAssigned(posting) ? Transfers.MAX_DAYS : HandMatching.MAX_DISTANCE, payee, purpose,
				rest.stream().map(value -> value instanceof TLObject object ? object.tIdLocal().toString() : String.valueOf(value))
					.collect(Collectors.joining("/")));
		}).toList();
		int[] decided = HandMatching.assign(stated, entered);
		for (int n = 0; n < lines.size(); n++) {
			if (decided[n] >= 0) {
				known(lines.get(n), candidates.get(decided[n]));
			} else if (decided[n] == LineMatching.UNDECIDED) {
				long day = stated.get(n).epochDay();
				_undecided.put(lines.get(n), IntStream.range(0, candidates.size())
					.filter(m -> Math.abs(entered.get(m).epochDay() - day) <= entered.get(m).reach() && !_used.contains(candidates.get(m)))
					.mapToObj(candidates::get).toList());
			}
		}
	}

	private TLObject create(BankLine line) {
		TLObject payment = BankRecords.create("Payment", null);
		payment.tUpdateByName(Payments.AREA, _document.tValueByName(Payments.AREA));
		payment.tUpdateByName(BankRecords.FROM_DOCUMENT, Boolean.TRUE);
		TLObject posting = posting(payment, _account, line);
		payment.tUpdateByName(Payments.POSTINGS, List.of(posting));
		BankValues.initialize(payment, posting, line);
		// No handler is called for what a handler creates.
		Payments.settle(payment);
		return posting;
	}

	private static TLObject posting(TLObject payment, TLObject account, BankLine line) {
		TLObject posting = BankRecords.create("Posting", payment);
		posting.tUpdateByName(Payments.ACCOUNT, account);
		posting.tUpdateByName(Payments.AMOUNT, Double.valueOf(Cents.toAmount(line.amount())));
		return posting;
	}

	/** Notes at the lines which ones a person has to decide about. */
	private void storeUndecided() {
		for (int n = 0; n < _lines.size(); n++) {
			List<TLObject> candidates = _undecided.get(_lines.get(n));
			TLObject stored = _stored.get(n);
			if (candidates == null) {
				settled(stored);
			} else {
				BankRecords.update(stored, BankForms.UNDECIDED, Boolean.TRUE);
				stored.tUpdateByName(BankRecords.CANDIDATES, candidates);
			}
		}
	}

	/** What a person has to decide about a document on securities. */
	record Undecided(String key, LocalDate day, String counterparty, String purpose, long cents, List<TLObject> candidates) {
		// Pure value.
	}

	/**
	 * Keeps what is not decided about a document on securities, that of a former import as it is.
	 *
	 * @param isKept
	 *        The former lines that stay besides them.
	 */
	static void storeUndecided(TLObject part, List<Undecided> undecided, Predicate<TLObject> isKept) {
		Map<Object, TLObject> present = new HashMap<>();
		List<TLObject> before = Payments.objects(part.tValueByName(BankRecords.UNDECIDED_LINES));
		before.forEach(line -> present.put(BankRecords.key(line), line));
		List<TLObject> result = new ArrayList<>(before.stream().filter(isKept).toList());
		for (Undecided line : undecided) {
			TLObject stored = present.get(line.key());
			if (stored == null) {
				stored = BankRecords.create("UndecidedLine", part);
				stored.tUpdateByName(BankRecords.ROW_KEY, line.key());
			}
			BankRecords.update(stored, Payments.DATE, Days.stored(line.day()));
			BankRecords.update(stored, "counterparty", line.counterparty());
			BankRecords.update(stored, BankRecords.PURPOSE, line.purpose());
			BankRecords.update(stored, Payments.AMOUNT, Double.valueOf(Cents.toAmount(line.cents())));
			stored.tUpdateByName(BankRecords.CANDIDATES, line.candidates());
			result.add(stored);
		}
		if (!before.equals(result)) {
			part.tUpdateByName(BankRecords.UNDECIDED_LINES, result);
			before.stream().filter(line -> !result.contains(line)).forEach(TLObject::tDelete);
		}
	}

}
