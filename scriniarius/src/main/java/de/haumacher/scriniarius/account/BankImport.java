/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.service.HistoryUtils;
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
import de.haumacher.scriniarius.filing.FileFunctions;
import de.haumacher.scriniarius.pages.PageContents;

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
	static final String FAILED_CHECKS = "failedChecks";

	/** Somebody has had the document read again, and nobody has done that yet: then a payment that was deleted comes back. */
	private static final String WITH_DELETED = "readWithDeleted";

	/** The keys of the lines and settlements that are not booked, but have to be when the document is booked the next time. */
	private static final String TO_BOOK = "toBook";

	/** The hash of the file the document was read from. Empty if a former version has read it. */
	private static final String READ_FILE = "readFile";

	/** Instead of keys: everything, since a former version has taken it back and not noted what. */
	private static final String ALL = "all";

	/** Instead of a hash: the file the document has now is another one than that it was read from. */
	private static final String OTHER_FILE = "other";

	private static final String FILE_CHANGED = "fileChanged";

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

	/** The keys of the lines whose payment a person has deleted. */
	private final Set<String> _deleted;

	/** The postings that are one of the lines. */
	private final Set<TLObject> _used = Collections.newSetFromMap(new IdentityHashMap<>());

	private BankImport(TLObject document, TLObject part, List<BankLine> lines, TLObject account, Set<String> deleted) {
		_document = document;
		_deleted = deleted;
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
	 * Fills in the form of the document with what was read, and books it. Where something is booked already, {@link ParserReplacement} decides whether that changes by itself.
	 */
	static TLObject book(TLObject document, ParseResult result) {
		note(document);
		TLObject part = BankRecords.part(document);
		if (FilledForms.isFilledIn(part) && !ParserReplacement.isReadable(result)) {
			// A parser that does not manage it is none that reads the document.
			unread(document);
			return BankRecords.part(document);
		}
		Object toBook = part == null ? null : part.tValueByName(TO_BOOK);
		boolean isWithDeleted = withDeleted(document, BankForm.of(result));
		Object all = isWithDeleted ? part.tValueByName(TO_BOOK) : null;
		boolean isDecided = ParserReplacement.isDecided(document, result);
		if (!isDecided) {
			boolean uncommitted = hasUncommitted();
			if (fill(document, result)) {
				book(document, Map.of(), uncommitted, Set.of());
			}
		}
		part = BankRecords.part(document);
		if (isWithDeleted && all.equals(part.tValueByName(TO_BOOK))) {
			// It is not booked as it is read now. Who wants that later has not asked for what was deleted.
			BankRecords.update(part, TO_BOOK, toBook);
		}
		if (isDecided && ParserReplacement.isAsking(part) && isAnyBooked(document)) {
			passed(document);
		}
		return part;
	}

	/**
	 * If somebody has had the document read again, all that is not booked has to be, also what was deleted.
	 *
	 * @return Whether anything that was deleted is noted for that.
	 */
	private static boolean withDeleted(TLObject document, BankForm now) {
		boolean isWanted = Boolean.TRUE.equals(document.tValueByName(WITH_DELETED));
		BankRecords.update(document, WITH_DELETED, null);
		TLObject part = BankRecords.part(document);
		if (!isWanted || part == null || !isBooked(part) || keysOfDeleted(document, BankForms.isFilled(part) ? BankForms.read(part) : now).isEmpty()) {
			return false;
		}
		storeToBook(document, BankForms.isFilled(part) ? BankForms.read(part) : now, Set.of());
		return true;
	}

	/**
	 * Notes what a former version has not and cannot be told any more once the document is changed: whether it still has the file it was read from, and what is to be booked again.
	 */
	static void note(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (part == null || !isBooked(part)) {
			return;
		}
		if (part.tValueByName(READ_FILE) == null) {
			BankRecords.update(part, READ_FILE, isSameFile(document) ? hash(document) : OTHER_FILE);
		}
		if (part.tValueByName(TO_BOOK) == null && isAccountLost(part)) {
			BankRecords.update(part, TO_BOOK, ALL);
		}
	}

	/** Whether the document still has the file what is booked was read from. In another file, a line or settlement of another day is another one. */
	static boolean isSameFile(TLObject document) {
		return isSameFile(document, BankRecords.part(document));
	}

	/** Whether the document still has the file this form of it was read from. */
	static boolean isSameFile(TLObject document, TLObject part) {
		Object read = part.tValueByName(READ_FILE);
		if (read != null) {
			return read.equals(hash(document));
		}
		if (!(document.tValueByName(FILE_CHANGED) instanceof Date changed)) {
			return true;
		}
		// Read by a former version. If that has failed since, only what is booked tells when it was read.
		List<TLObject> sources = BankRecords.sourcesOf(document);
		long day = part.tValueByName(Payments.STATE) == BankRecords.state("failed") && !sources.isEmpty()
			? sources.stream().mapToLong(source -> HistoryUtils.getCreateRevision((KnowledgeItem) source.tHandle()).getDate()).max().getAsLong()
			: HistoryUtils.getLastUpdate((KnowledgeItem) part.tHandle()).getDate();
		return changed.getTime() <= day;
	}

	/** The document gets a file with the same content, such as one with turned pages. To be called before. */
	static void contentKept(TLObject document, BinaryData file) {
		if (document.tValueByName("original") != null) {
			return;
		}
		for (TLObject part : FilledForms.all(document)) {
			if ((isBooked(part) || FilledForms.isFilledIn(part)) && isSameFile(document, part)) {
				BankRecords.update(part, READ_FILE, hash(file));
			}
		}
	}

	/**
	 * The document has got another file. If both show the same pages, whichever way they are turned, a form that no parser has filled in says what this one says, too.
	 *
	 * @param before
	 *        The former file.
	 */
	static void fileReplaced(TLObject document, BinaryData before) {
		BinaryData file = file(document);
		if (before == null || file == null || document.tValueByName("original") != null) {
			return;
		}
		String former = hash(before);
		String now = hash(file);
		List<TLObject> parts = FilledForms.all(document).stream().filter(FilledForms::isFilledIn).filter(part -> former.equals(part.tValueByName(READ_FILE))).toList();
		if (parts.isEmpty() || former.equals(now) || !isSameContent(before, file)) {
			return;
		}
		parts.forEach(part -> BankRecords.update(part, READ_FILE, now));
	}

	private static boolean isSameContent(BinaryData first, BinaryData second) {
		try {
			return PageContents.isSame(first, second);
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/**
	 * Notes whether the document has another file than the one its form was filled in from without a parser. What is booked stays, and a person is asked what becomes of it
	 * ({@link OpenItemKind#CHANGED_FILE}).
	 */
	static void noteFile(TLObject document) {
		TLObject part = BankRecords.part(document);
		BankRecords.update(document, WITH_DELETED, null);
		if (FilledForms.isConfirmed(part)) {
			ParserReplacement.fileChanged(part, !isSameFile(document));
		}
	}

	/** Somebody has decided that the form holds for the file the document has now, too. */
	static void keepFile(TLObject document) {
		TLObject part = BankRecords.part(document);
		BankRecords.update(part, READ_FILE, hash(document));
		ParserReplacement.fileChanged(part, false);
	}

	private static String hash(TLObject document) {
		return hash(file(document));
	}

	private static String hash(BinaryData file) {
		try {
			return file == null ? null : FileFunctions.fileHash(file);
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** What is booked from the document stays, and nothing is wrong with it any more, unless something the application has taken back is not booked. */
	static void passed(TLObject document) {
		TLObject part = BankRecords.part(document);
		BankForm form = BankForms.read(part);
		if (part.tValueByName(Payments.STATE) != BankRecords.state("failed")) {
			return;
		}
		if (isAnyMissing(part)) {
			conclude(part, "failed", List.of(I18NConstants.NOT_BOOKED_ACCOUNT_DELETED));
			return;
		}
		conclude(part, !BankRecords.undecided(part).isEmpty() ? "undecided" : form.type() == BankForm.Type.ACCOUNT || !form.settlements().isEmpty() ? "booked"
			: form.isEmpty() ? "nothingToBook" : "recorded", List.of());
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
		BankRecords.update(part, READ_FILE, former.tValueByName(READ_FILE));
		FilledForms.restore(part, former);
		book(document, Map.of(), uncommitted, Set.of());
	}

	/** Whether a line or a settlement is still to be booked. One whose payment a person has deleted is not. */
	private static boolean isAnyMissing(TLObject part) {
		return !isBooked(part) || part.tValueByName(TO_BOOK) != null || isAccountLost(part);
	}

	/** The bookings went with the account of a security, and the document was not booked since. */
	static boolean isAccountLost(TLObject part) {
		return BankProblems.names((String) part.tValueByName("problem"), I18NConstants.NOT_BOOKED_ACCOUNT_DELETED);
	}

	/**
	 * What is not booked but has to be: the application has taken it back, or somebody has had the document read again.
	 *
	 * @param form
	 *        What the document is booked by.
	 */
	private static Set<String> toBook(TLObject part, BankForm form) {
		String stored = (String) part.tValueByName(TO_BOOK);
		if (stored == null ? isAccountLost(part) : stored.equals(ALL)) {
			return Set.copyOf(keys(form));
		}
		return stored == null ? Set.of() : Set.of(stored.split("\n"));
	}

	/**
	 * Notes what of the form is not booked and has to be.
	 *
	 * @param deleted
	 *        The keys of what stays without a booking.
	 */
	private static void storeToBook(TLObject document, BankForm form, Set<String> deleted) {
		TLObject part = BankRecords.part(document);
		List<String> keys = new ArrayList<>(keys(form));
		keys.removeAll(booked(document));
		keys.removeAll(deleted);
		BankRecords.update(part, TO_BOOK, keys.isEmpty() || !isBooked(part) ? null : String.join("\n", new LinkedHashSet<>(keys)));
	}

	/** What tells the lines or settlements of the form from all others. */
	private static List<String> keys(BankForm form) {
		return form.type().isOfSecurities() ? SecurityImport.mainKeys(form).stream().filter(Objects::nonNull).toList() : form.lines().stream().map(BankLine::key).toList();
	}

	/** The keys of what is booked from the document, or still to be decided about. */
	private static Set<String> booked(TLObject document) {
		return Stream.concat(BankRecords.sourcesOf(document).stream().map(BankRecords::key), BankRecords.undecided(BankRecords.part(document)).stream().map(SecurityImport::keyOf))
			.collect(Collectors.toSet());
	}

	/**
	 * What a person has deleted.
	 *
	 * @param former
	 *        The keys of the lines and settlements whose payments it were.
	 * @param keys
	 *        The keys they have now. They stay without a payment. A line has still the same amount, and a settlement the same security, units and amounts. In another file, the
	 *        day is the same, too: the next month may have the same rent.
	 * @param added
	 *        The keys of the other lines and settlements that are not those that are booked. They are new, and a person decides, since somebody has deleted something.
	 */
	record Deleted(Set<String> former, Set<String> keys, Set<String> added) {

		private static final Deleted NOTHING = new Deleted(Set.of(), Set.of(), Set.of());

	}

	/** What of the form was booked from the document before, and its payment is gone since a person has deleted it. The place of a line alone does not tell that. */
	static Deleted deleted(TLObject document, BankForm form, boolean isSameFile) {
		TLObject part = BankRecords.part(document);
		if (part == null || !isBooked(part)) {
			return Deleted.NOTHING;
		}
		boolean isFilled = BankForms.isFilled(part);
		BankForm before = isFilled ? BankForms.read(part) : form;
		Set<String> former = keysOfDeleted(document, before);
		if (former.isEmpty()) {
			return Deleted.NOTHING;
		}
		Set<String> booked = booked(document);
		Set<String> added = new LinkedHashSet<>(keys(form));
		if (!isFilled || !isBookedBy(document, before)) {
			// A former version has booked it, and nothing tells from what. So it is not known what was deleted.
			added.removeAll(booked);
			return isFilled && paymentsOf(document) >= keys(before).size() ? Deleted.NOTHING : new Deleted(Set.of(), Set.of(), added);
		}
		boolean isOfSecurities = before.type().isOfSecurities();
		if (isOfSecurities != form.type().isOfSecurities() || !isOfSecurities && before.type() != form.type() || isMoved(document, form)) {
			return new Deleted(former, Set.of(), added);
		}
		Map<String, String> same = isOfSecurities ? SecurityImport.mainKeys(before, form, isSameFile) : keys(before.lines(), form.lines(), isSameFile);
		same.forEach((key, now) -> {
			if (!former.contains(key)) {
				added.remove(now);
			}
		});
		BiPredicate<String, String> hasSameFigures = isOfSecurities ? SecurityImport.sameFigures(before, form, isSameFile) : sameAmount(before, form, isSameFile);
		Set<String> found = new LinkedHashSet<>();
		List<String> left = new ArrayList<>();
		for (String key : former) {
			String now = same.get(key);
			if (now != null && hasSameFigures.test(key, now)) {
				found.add(now);
			} else {
				left.add(key);
			}
		}
		added.removeAll(found);
		for (String key : left) {
			added.stream().filter(now -> hasSameFigures.test(key, now)).findFirst().ifPresent(now -> {
				found.add(now);
				added.remove(now);
			});
		}
		return new Deleted(former, found, added);
	}

	private static BiPredicate<String, String> sameAmount(BankForm before, BankForm form, boolean isSameFile) {
		Map<String, BankLine> former = byKey(before.lines());
		Map<String, BankLine> lines = byKey(form.lines());
		return (key, now) -> former.get(key).amount() == lines.get(now).amount() && (isSameFile || isSameDay(former.get(key), lines.get(now)));
	}

	/** Whether both lines have the same booking date or the same value date. */
	private static boolean isSameDay(BankLine line, BankLine other) {
		LocalDate booked = line.posting().bookingDate();
		return booked != null && booked.equals(other.posting().bookingDate())
			|| isSameDay(line, other.posting().valueDate(), other.posting().bookingDate(), other::executedAt);
	}

	/** Whether all bookings of the document are lines or settlements of the form. */
	private static boolean isBookedBy(TLObject document, BankForm form) {
		Set<String> keys = form.type().isOfSecurities() ? SecurityImport.lines(form).keySet() : Set.copyOf(keys(form));
		return BankRecords.sourcesOf(document).stream().map(BankRecords::key).allMatch(keys::contains);
	}

	/** How many lines or settlements of the document are booked, or still to be decided about. */
	private static long paymentsOf(TLObject document) {
		TLObject part = BankRecords.part(document);
		List<TLObject> sources = BankRecords.sourcesOf(document);
		return BankRecords.undecided(part).size() + (BankForms.type(part).isOfSecurities() ? sources.stream().map(BankImport::paymentOf).distinct().count() : sources.size());
	}

	/** The keys of the lines and settlements of the document whose payment a person has deleted. */
	static Set<String> keysOfDeleted(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part != null && isBooked(part) && BankForms.isFilled(part) ? keysOfDeleted(document, BankForms.read(part)) : Set.of();
	}

	private static Set<String> keysOfDeleted(TLObject document, BankForm before) {
		Set<String> keys = new LinkedHashSet<>(keys(before));
		keys.removeAll(booked(document));
		keys.removeAll(toBook(BankRecords.part(document), before));
		return keys;
	}

	/**
	 * Whether the form differs from what is booked from the document in texts and days only: each line has one counterpart with the same numbers, and none is left over. So has
	 * each settlement and each holding. A line or settlement whose payment a person has deleted changes nothing, whether it is still there or not ({@link #deleted}).
	 *
	 * @param isSameFile
	 *        Whether the file is the one that was booked. In another one, a line or a settlement of another day is another one.
	 */
	static boolean isSame(TLObject document, BankForm form, boolean isSameFile) {
		TLObject part = BankRecords.part(document);
		Deleted deleted = deleted(document, form, isSameFile);
		if (!deleted.added().isEmpty()) {
			return false;
		}
		// What a person has confirmed may still wait for its account.
		if (!hasBookings(document) && (isBooked(part) || !FilledForms.isConfirmed(part))) {
			return true;
		}
		BankForm before = BankForms.read(part);
		if (!BankForms.isFilled(part) || !before.withSettlements(List.of()).hasSameFigures(form.withSettlements(List.of())) || !SecurityImport.isSame(before, form, deleted, isSameFile)) {
			return false;
		}
		Map<String, String> keys = keys(before.lines(), form.lines(), isSameFile);
		keys.keySet().removeAll(deleted.former());
		Map<String, BankLine> lines = byKey(form.lines());
		return lines.size() == form.lines().size() && Set.copyOf(keys.values()).size() + (form.type().isOfSecurities() ? 0 : deleted.keys().size()) == lines.size()
			&& before.lines().stream().filter(line -> !deleted.former().contains(line.key()))
				.allMatch(line -> keys.containsKey(line.key()) && line.hasSameFigures(lines.get(keys.get(line.key()))));
	}

	/** Whether anything of the document is booked or recorded, or was before its account was deleted. */
	static boolean isAnyBooked(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part != null && (isBooked(part) || !BankRecords.sourcesOf(document).isEmpty());
	}

	/** Whether any payment states the document, or if there is nothing to book in it, whether it is recorded. The bookings may have gone with the account of a security. */
	private static boolean hasBookings(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (!BankRecords.sourcesOf(document).isEmpty()) {
			return true;
		}
		BankForm form = BankForms.read(part);
		return !isAnyMissing(part) && form.lines().isEmpty() && form.settlements().isEmpty();
	}

	/**
	 * Has the payments of the document follow the texts and days another parser reads in it. None is made or deleted, unless the application has taken one back. A settlement whose
	 * day is another one now may find its money.
	 *
	 * @param form
	 *        What {@link #isSame} says to be booked already.
	 */
	static void follow(TLObject document, BankForm form, boolean isSameFile) {
		if (!hasBookings(document)) {
			replace(document, form, isSameFile);
			return;
		}
		boolean uncommitted = hasUncommitted();
		TLObject part = BankRecords.part(document);
		Set<String> deleted = deleted(document, form, isSameFile).keys();
		followTexts(document, form, isSameFile);
		BankForms.write(part, form);
		BankRecords.update(part, FAILED_CHECKS, null);
		BankRecords.update(part, FilledForms.ORIGIN, null);
		FilledForms.removeNew(document);
		BankRecords.update(part, READ_FILE, hash(document));
		storeToBook(document, form, deleted);
		if (isAnyMissing(part)) {
			book(document, Map.of(), uncommitted || hasUncommitted(), deleted);
			return;
		}
		passed(document);
		Settlements.match((TLObject) document.tValueByName(Payments.AREA));
	}

	/** Gives the bookings of the lines and settlements that are the same the texts and days of the form, and the lines their new keys. */
	private static void followTexts(TLObject document, BankForm form, boolean isSameFile) {
		TLObject part = BankRecords.part(document);
		BankForm before = BankForms.read(part);
		if (before.type().isOfSecurities() && form.type().isOfSecurities()) {
			SecurityImport.follow(document, before, form, isSameFile);
			return;
		}
		Map<String, String> keys = keys(before.lines(), form.lines(), isSameFile);
		Map<String, BankLine> former = byKey(before.lines());
		Map<String, BankLine> lines = byKey(form.lines());
		Map<TLObject, Map<String, BankLine>> documents = new HashMap<>();
		for (TLObject source : BankRecords.sourcesOf(document)) {
			String key = BankRecords.key(source);
			if (keys.containsKey(key)) {
				BankLine line = lines.get(keys.get(key));
				BankValues.follow(source, former.get(key), line, documents);
				BankRecords.update(source, BankRecords.ROW_KEY, line.key());
				BankRecords.update(source, BankRecords.LINE, line.number());
			}
		}
		// With what is to be decided about them.
		Payments.objects(part.tValueByName(BankForms.LINES)).stream().filter(line -> keys.containsKey(BankRecords.key(line)))
			.forEach(line -> BankRecords.update(line, BankRecords.ROW_KEY, keys.get(BankRecords.key(line))));
	}

	/**
	 * Books the document as it is read now: what it has stated alone and is read otherwise is taken back, everything else stays. The payment of a settlement is changed. One that a
	 * person has deleted does not come back.
	 *
	 * @param form
	 *        What can be booked.
	 */
	static void replace(TLObject document, BankForm form, boolean isSameFile) {
		boolean uncommitted = hasUncommitted();
		TLObject dossier = dossierOf(document);
		Set<String> deleted = deleted(document, form, isSameFile).keys();
		List<TLObject> lost = lost(document, form, isSameFile);
		separateTransfers(lost);
		BankRecords.withdraw(lost);
		if (isMoved(document, form)) {
			release(BankRecords.part(document));
		} else {
			followTexts(document, form, isSameFile);
		}
		fill(document, form, List.of(), deleted);
		book(document, Map.of(), uncommitted || hasUncommitted(), deleted);
		fileFrom(document, dossier);
	}

	/** The sources with the document that the form does not state any more, or a line with another amount. Those of a settlement that is still there are changed with it. */
	static List<TLObject> lost(TLObject document, BankForm form, boolean isSameFile) {
		TLObject part = BankRecords.part(document);
		BankForm before = BankForms.read(part);
		List<TLObject> sources = BankRecords.sourcesOf(document);
		boolean isOfSecurities = before.type().isOfSecurities() && form.type().isOfSecurities();
		if (isMoved(document, form) || before.type() != form.type() && !isOfSecurities) {
			return sources;
		}
		if (isOfSecurities) {
			return SecurityImport.lost(document, before, form, isSameFile);
		}
		Map<String, BankLine> former = byKey(before.lines());
		Map<String, BankLine> lines = byKey(form.lines());
		// One of a former version has no lines.
		Set<String> kept = new HashSet<>(lines.keySet());
		kept.removeAll(former.keySet());
		keys(before.lines(), form.lines(), isSameFile).forEach((key, now) -> {
			if (former.get(key).amount() == lines.get(now).amount()) {
				kept.add(key);
			}
		});
		return sources.stream().filter(source -> !kept.contains(BankRecords.key(source))).toList();
	}

	/** The payments that go, or are taken apart, when the sources do: what {@link #replace} does with them. */
	static List<TLObject> going(List<TLObject> sources) {
		List<TLObject> apart = separated(sources);
		return sources.stream().map(BankImport::paymentOf).filter(Objects::nonNull).distinct()
			.filter(payment -> apart.contains(payment) || BankRecords.isStatedOnlyBy(payment, sources)).toList();
	}

	/** The transfers between two accounts that are taken apart when the sources go: one of their lines goes with them. */
	private static List<TLObject> separated(List<TLObject> sources) {
		return sources.stream().filter(source -> isLastOf(sources, source)).map(BankImport::paymentOf).filter(Objects::nonNull).distinct().filter(BankImport::isTransfer).toList();
	}

	/** Whether the document states another account or portfolio than the one it is booked on, and not only since that one was changed. */
	private static boolean isMoved(TLObject document, BankForm form) {
		TLObject part = BankRecords.part(document);
		Object stated = part.tValueByName(BankRecords.STATED_ACCOUNT);
		if (!isBooked(part) || form.account() == null || form.account().equals(stated)) {
			return false;
		}
		TLObject found = accountOf(document, form);
		// One that named none is booked where somebody has put it.
		return found != (BankRecords.isOfAccount(part) ? BankRecords.account(part) : BankRecords.portfolio(part)) && (found != null || stated != null);
	}

	/** The account or portfolio the form names. */
	private static TLObject accountOf(TLObject document, BankForm form) {
		return BankRecords.isOfAccount(BankRecords.part(document)) ? account(document, form.account()) : SecurityImport.portfolio(document, form.account());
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
	 * The keys of the lines by those they had when they were read otherwise, as far as there is no doubt which ones are the same.
	 *
	 * <p>
	 * There is none about a line that has kept its key. Of the others, there is none if they have the same amounts in the same order as before, and if that order cannot be the
	 * reverse one: the lines are turned round by their days, and these may be what was read otherwise. Else, a line is the same as the only one with its amount, if no amount is
	 * another one, or as the only one with its amount that it has the day, the payee or the purpose in common with. What is left is compared as the lines of two documents are
	 * ({@link LineMatching}).
	 * </p>
	 *
	 * @param isSameFile
	 *        Whether both were read in the same file. In another one, a line that has not kept its key is the same as the only one with its amount on its day: the same rent is paid
	 *        every month.
	 */
	static Map<String, String> keys(List<BankLine> before, List<BankLine> now, boolean isSameFile) {
		List<BankLine> former = without(before, now);
		List<BankLine> added = without(now, before);
		Map<String, String> result = new HashMap<>();
		before.stream().filter(line -> !former.contains(line)).forEach(line -> result.put(line.key(), line.key()));
		if (!isSameFile) {
			for (BankLine line : former) {
				List<BankLine> same = ofDay(line, added);
				if (same.size() == 1 && ofDay(same.get(0), former).size() == 1) {
					result.put(line.key(), same.get(0).key());
				}
			}
			return result;
		}
		List<Long> amounts = former.stream().map(line -> Long.valueOf(line.amount())).toList();
		List<Long> others = added.stream().map(line -> Long.valueOf(line.amount())).toList();
		if (amounts.equals(others) && (!amounts.equals(amounts.reversed()) || former.stream().map(BankLine::day).toList().equals(added.stream().map(BankLine::day).toList()))) {
			IntStream.range(0, added.size()).forEach(n -> result.put(former.get(n).key(), added.get(n).key()));
			return result;
		}
		boolean isSameAmounts = amounts.stream().sorted().toList().equals(others.stream().sorted().toList());
		for (BankLine line : former) {
			List<BankLine> same = counterparts(line, added, isSameAmounts);
			if (same.size() == 1 && counterparts(same.get(0), former, isSameAmounts).size() == 1) {
				result.put(line.key(), same.get(0).key());
			}
		}
		List<BankLine> left = former.stream().filter(line -> !result.containsKey(line.key())).toList();
		List<BankLine> lines = added.stream().filter(line -> !result.containsValue(line.key())).toList();
		if (!left.isEmpty() && !lines.isEmpty()) {
			int[] decided = LineMatching.assign(table(lines, left));
			for (int n = 0; n < decided.length; n++) {
				if (decided[n] >= 0) {
					result.put(left.get(decided[n]).key(), lines.get(n).key());
				}
			}
		}
		return result;
	}

	private static Agreement[][] table(List<BankLine> lines, List<BankLine> candidates) {
		return lines.stream().map(line -> candidates.stream().map(other -> line.amount() != other.amount() || !isSameDay(line, other.posting().valueDate(), other.posting().bookingDate(),
			other::executedAt) ? null : BookingTexts.compare(line.posting().counterparty(), line.posting().purpose(), other.posting().counterparty(), other.posting().purpose()))
			.toArray(Agreement[]::new)).toArray(Agreement[][]::new);
	}

	/** As {@link #keys}, and if the file is the same one and has as many lines as before, those that are left are compared with those at the same place. That is for showing them only. */
	static Map<String, String> samePlaces(List<BankLine> before, List<BankLine> now, boolean isSameFile) {
		Map<String, String> keys = keys(before, now, isSameFile);
		if (isSameFile && before.size() == now.size()) {
			for (int n = 0; n < now.size(); n++) {
				if (!keys.containsValue(now.get(n).key())) {
					keys.putIfAbsent(before.get(n).key(), now.get(n).key());
				}
			}
		}
		return keys;
	}

	private static List<BankLine> ofDay(BankLine line, List<BankLine> lines) {
		return lines.stream().filter(other -> other.amount() == line.amount() && other.day().equals(line.day())).toList();
	}

	private static List<BankLine> counterparts(BankLine line, List<BankLine> lines, boolean isSameAmounts) {
		List<BankLine> same = lines.stream().filter(other -> other.amount() == line.amount()).toList();
		return isSameAmounts && same.size() == 1 ? same : same.stream().filter(other -> hasInCommon(line, other)).toList();
	}

	/** The lines whose key none of the others has. */
	private static List<BankLine> without(List<BankLine> lines, List<BankLine> others) {
		Set<String> keys = others.stream().map(BankLine::key).collect(Collectors.toSet());
		return lines.stream().filter(line -> !keys.contains(line.key())).toList();
	}

	private static boolean hasInCommon(BankLine first, BankLine second) {
		return first.day().equals(second.day()) || isSame(first.posting().counterparty(), second.posting().counterparty()) || isSame(first.posting().purpose(), second.posting().purpose());
	}

	private static boolean isSame(String first, String second) {
		return first != null && !first.isBlank() && first.equals(second);
	}

	static Map<String, BankLine> byKey(List<BankLine> lines) {
		return lines.stream().collect(Collectors.toMap(BankLine::key, Function.identity(), (a, b) -> a));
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
		separated(sources).forEach(payment -> {
			List<TLObject> stated = Payments.postings(payment).stream().filter(Transfers::isStated).toList();
			payment.tUpdateByName(Payments.POSTINGS, List.of());
			stated.forEach(posting -> {
				Transfers.separate(posting, payment);
				// Nobody has said that it is none.
				BankRecords.update(posting.tContainer(), AutomaticAssignment.DECIDED, null);
			});
			payment.tDelete();
		});
	}

	/** Whether the payment consists of lines of two accounts. */
	private static boolean isTransfer(TLObject payment) {
		return BankRecords.isFromDocument(payment) && !Settlements.isSettled(payment) && Payments.postings(payment).stream().filter(Transfers::isStated).count() > 1;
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
			if (!problems.isEmpty()) {
				if (ParserReplacement.isReplaced(document, result)) {
					ParserReplacement.keep(document, result);
				} else {
					BankRecords.update(part, "documentType", form.documentType());
					BankRecords.update(part, "parserVersion", form.parserVersion());
				}
				BankRecords.update(part, FAILED_CHECKS, BankProblems.stored(problems));
				conclude(part, "failed", problems);
				return false;
			}
			if (form.type() != BankForms.type(part) && !(form.type().isOfSecurities() && BankForms.type(part).isOfSecurities())) {
				// It is a document about something else now, also as long as there is nowhere to book it.
				BankRecords.withdraw(BankRecords.sourcesOf(document));
			}
		}
		fill(document, form, failed, Set.of());
		return true;
	}

	/**
	 * Gives the document this form in the place of the one it has.
	 *
	 * @param failed
	 *        What is wrong with what was read.
	 * @param deleted
	 *        The keys of what stays without a booking.
	 */
	private static void fill(TLObject document, BankForm form, List<ResKey> failed, Set<String> deleted) {
		TLObject part = BankForms.part(document, form.type());
		BankForms.write(part, form);
		BankRecords.update(part, FAILED_CHECKS, BankProblems.stored(failed));
		BankRecords.update(part, FilledForms.ORIGIN, null);
		FilledForms.removeNew(document);
		BankRecords.update(part, ParserReplacement.KEPT, null);
		BankRecords.update(part, READ_FILE, hash(document));
		storeToBook(document, form, deleted);
	}

	/**
	 * Stores a form that no parser has filled in and that waits for a person. What is booked from a form somebody has confirmed stays until this one is confirmed, too.
	 *
	 * @param remarks
	 *        What this person has to look at.
	 */
	static void propose(TLObject document, BankForm form, List<ResKey> remarks) {
		boolean isNew = FilledForms.isConfirmed(BankRecords.part(document));
		TLObject part = isNew ? BankForms.newPart(document, form.type()) : BankForms.part(document, form.type());
		BankForms.write(part, form);
		BankRecords.update(part, FAILED_CHECKS, BankProblems.stored(remarks));
		BankRecords.update(part, READ_FILE, hash(document));
		FilledForms.proposed(part);
		if (!isNew) {
			BankRecords.update(part, ParserReplacement.KEPT, null);
			conclude(part, "failed", List.of(I18NConstants.NOT_BOOKED_UNCONFIRMED));
		}
	}

	/** Gives the document a copy of the form that somebody has confirmed, to be corrected. What is booked stays until the copy is confirmed. */
	static void correct(TLObject document) {
		TLObject part = BankRecords.part(document);
		TLObject corrected = BankForms.newPart(document, BankForms.type(part));
		BankForms.write(corrected, BankForms.read(part));
		BankRecords.update(corrected, READ_FILE, part.tValueByName(READ_FILE));
		FilledForms.proposed(corrected);
	}

	/** Books what a person has confirmed. */
	static void confirm(TLObject document, BankForm form) {
		TLObject part = BankRecords.part(document);
		if (FilledForms.isConfirmed(part)) {
			boolean isSameFile = isSameFileAsNew(document);
			boolean isReadDifferently = ParserReplacement.isReadDifferently(part);
			// What a person has added or deleted is treated as when a parser reads something else.
			if (isSame(document, form, isSameFile)) {
				follow(document, form, isSameFile);
			} else {
				replace(document, form, isSameFile);
			}
			part = BankRecords.part(document);
			FilledForms.confirmed(part);
			ParserReplacement.decided(part, isReadDifferently);
			return;
		}
		boolean uncommitted = hasUncommitted();
		part = BankForms.part(document, form.type());
		BankForms.write(part, form);
		BankRecords.update(part, FAILED_CHECKS, null);
		BankRecords.update(part, READ_FILE, hash(document));
		FilledForms.confirmed(part);
		book(document, Map.of(), uncommitted, Set.of());
	}

	/** Whether the form that waits beside the confirmed one is of the same file. In another one, a line of another day is another one. */
	static boolean isSameFileAsNew(TLObject document) {
		return Objects.equals(FilledForms.newForm(document).tValueByName(READ_FILE), BankRecords.part(document).tValueByName(READ_FILE));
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
		if (form == null || part.tValueByName(ParserReplacement.KEPT) != null || !isFree && (form.type() != BankForms.type(part) || !hasQuestions(part, form)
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
		book(document, Map.of(), uncommitted, Set.of());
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
		book(document, decision, uncommitted, deleted(document, BankForms.read(BankRecords.part(document)), true).keys());
	}

	/** What is wrong with the form, by what the parser and the application have to say about it. */
	private static List<ResKey> problems(TLObject part, BankForm form) {
		return BankProblems.together(BankProblems.restored((String) part.tValueByName(FAILED_CHECKS)), FormChecks.problems(form));
	}

	/**
	 * Books what the form of the document says.
	 *
	 * @param deleted
	 *        The keys of the lines and settlements that are left out, since a person has deleted their payments.
	 */
	private static TLObject book(TLObject document, Map<String, TLObject> decisions, boolean uncommitted, Set<String> deleted) {
		TLObject part = BankRecords.part(document);
		if (FilledForms.isProposed(part)) {
			conclude(part, "failed", List.of(I18NConstants.NOT_BOOKED_UNCONFIRMED));
			return part;
		}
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
		if (form.type().isOfSecurities()) {
			SecurityImport.book(document, part, form.result(), decisions, deleted);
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
		new BankImport(document, part, form.lines(), account, deleted).bookLines(part, decisions, uncommitted);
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
			book(document, Map.of(), uncommitted || hasUncommitted(), Set.of());
		}
	}

	private static boolean isIn(TLObject document, TLObject dossier) {
		return document != null && Payments.objects(document.tValueByName(Payments.DOSSIERS)).contains(dossier);
	}

	/** Takes the bookings back, and books the document again where it is now. */
	static void moved(TLObject document) {
		release(BankRecords.part(document));
		BankRecords.withdraw(BankRecords.sourcesOf(document));
		if (!bookAgain(document)) {
			unread(document);
		}
	}

	/** The document is not booked on its account or portfolio any more. */
	private static void release(TLObject part) {
		clearUndecided(part);
		if (BankRecords.isOfAccount(part)) {
			BankRecords.update(part, Payments.ACCOUNT, null);
		} else if (BankForms.type(part).isOfSecurities()) {
			BankRecords.update(part, Portfolios.PORTFOLIO, null);
			// They are securities of the former area.
			BankRecords.positions(part).forEach(position -> BankRecords.update(position, Portfolios.SECURITY, null));
		}
	}

	/** The file of the document fits no parser any more. What is booked stays, and so does a form that no parser has filled in. */
	static void unread(TLObject document) {
		note(document);
		TLObject part = BankRecords.part(document);
		if (FilledForms.isFilledIn(part) && !isSameFile(document)) {
			noteFile(document);
			return;
		}
		if (FilledForms.isFilledIn(part)) {
			// A parser that was asked about is not in use any more.
			BankRecords.update(part, ParserReplacement.KEPT, null);
			if (FilledForms.isConfirmed(part)) {
				boolean uncommitted = hasUncommitted();
				BankForm form = BankForms.read(part);
				withDeleted(document, form);
				book(document, Map.of(), uncommitted, deleted(document, form, true).keys());
			}
			BankRecords.update(document, WITH_DELETED, null);
			return;
		}
		BankRecords.update(document, WITH_DELETED, null);
		conclude(BankRecords.part(document), "failed", List.of(I18NConstants.ERROR_NOT_READ__DOCUMENT.fill(MetaLabelProvider.INSTANCE.getLabel(document))));
	}

	/** The document has a file now that is none of a bank: its bookings go with the former one. */
	static void forget(TLObject document) {
		TLObject part = BankRecords.part(document);
		clearUndecided(part);
		BankRecords.update(document, WITH_DELETED, null);
		FilledForms.removeNew(document);
		document.tUpdateByName(BankRecords.BANK_DOCUMENT, null);
		part.tDelete();
		BankRecords.withdraw(BankRecords.sourcesOf(document));
	}

	/** Takes back all that is booked from a form a person has confirmed, and the form itself. The person has decided that. */
	static void withdraw(TLObject document) {
		separateTransfers(BankRecords.sourcesOf(document));
		forget(document);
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

	/**
	 * Takes the settlements of a document back, since the account of a security was deleted. They are booked again as soon as it is read the next time.
	 *
	 * @param deleted
	 *        The keys of those a person has deleted before. They are not.
	 */
	static void takeBack(TLObject document, Set<String> deleted) {
		TLObject part = BankRecords.part(document);
		clearUndecided(part);
		BankRecords.withdraw(BankRecords.sourcesOf(document));
		if (BankForms.isFilled(part)) {
			BankForm form = BankForms.read(part);
			// More than one account may be deleted at once.
			Set<String> keys = new HashSet<>(deleted);
			keys.removeAll(toBook(part, form));
			storeToBook(document, form, keys);
		} else {
			BankRecords.update(part, TO_BOOK, ALL);
		}
		conclude(part, "failed", List.of(I18NConstants.NOT_BOOKED_ACCOUNT_DELETED));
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
		if (!state.equals("failed")) {
			BankRecords.update(part, TO_BOOK, null);
		}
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
		List<BankLine> lines = _lines.stream().filter(line -> !_deleted.contains(line.key())).toList();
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
		return isSameDay(line, Days.of(posting.tValueByName(BankRecords.VALUE_DATE)), Days.of(posting.tValueByName(BankRecords.BOOKING_DATE)),
			() -> Days.of(posting.tContainer().tValueByName(Payments.DATE)));
	}

	/**
	 * @param other
	 *        The day of the booking if it states none.
	 */
	private static boolean isSameDay(BankLine line, LocalDate valueDate, LocalDate bookingDate, Supplier<LocalDate> other) {
		Set<Object> stated = new HashSet<>();
		stated.add(line.posting().valueDate());
		stated.add(line.posting().bookingDate());
		stated.remove(null);
		Set<Object> booked = new HashSet<>();
		booked.add(valueDate);
		booked.add(bookingDate);
		booked.remove(null);
		if (line.posting().valueDate() != null && line.posting().bookingDate() != null && valueDate != null && bookingDate != null) {
			return line.posting().valueDate().equals(valueDate);
		}
		if (stated.isEmpty()) {
			stated.add(line.executedAt());
		}
		if (booked.isEmpty()) {
			booked.add(other.get());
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
