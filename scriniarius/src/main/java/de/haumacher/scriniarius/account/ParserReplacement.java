/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.impl.TransientObjectFactory;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.bank.parser.BankDocuments;
import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.FormReading.Difference;
import de.haumacher.scriniarius.bank.parser.ParserCorrection;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.bank.parser.result.DocumentTitle;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting.Security;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;

/**
 * What becomes of the documents a parser has read when another one is released that replaces it: a corrected one, one that was written anew, or a former one that is
 * released again.
 *
 * <p>
 * They are not queued for the filing, which would replace what a person has changed about them. Once the new parser is released, each is read once by both in the
 * background ({@link #read(TLObject)}), for itself. It follows by itself only if that changes nothing but texts and days ({@link BankImport#isSame}): what is booked is changed
 * where it is, and nothing is made or deleted. Every other one stays as it is booked until a person has it booked again ({@link #replace(TLObject)}), which is an open item
 * ({@link OpenItemKind#READ_DIFFERENTLY}). Why a document stays is stored at it ({@link #KEPT}), and which ones are left follows from the parser that is stored at them, so
 * this goes on after a start.
 * </p>
 *
 * <p>
 * The same holds for a document somebody has read again or confirmed while a former parser has read what is booked ({@link #isDecided}). Any other document that is read again, by
 * whatever parser and for whatever reason, is booked anew, unless that would take away a payment a person has added something to: then it stays and asks, too. If its parser is none of
 * those connected with the one that has read it before, it says so ({@link #ELSEWHERE}).
 * </p>
 *
 * <p>
 * A payment a person has deleted comes back by none of this ({@link BankImport#deleted}), but only if somebody has the document read again.
 * </p>
 */
public final class ParserReplacement {

	/** Of a document of a bank: why it stays as it was read before, a <code>scriniarius:KeptState</code>. */
	static final String KEPT = "kept";

	/** The new parser reads other amounts, accounts, units or lines. A person decides. */
	static final String DIFFERS = "differs";

	/** It is booked by a form a person has confirmed for a former file, and no parser reads the one it has now. */
	static final String CHANGED = "changed";

	private static final String LEFT = "left";

	/** The new parser does not read it completely. */
	private static final String UNREAD = "unread";

	/** Nobody has confirmed what the new parser reads. */
	private static final String UNCONFIRMED = "unconfirmed";

	/** Something went wrong. */
	private static final String FAILED = "failed";

	/** It does not stay: it was read by a parser that is not connected with the one before, since those that are do not read it or nobody has confirmed it for them. */
	static final String ELSEWHERE = "elsewhere";

	/** How many documents are read for the page of a parser that is not in use, the newest ones. */
	private static final int MAX_COMPARED = 20;

	/** How long that may take, in milliseconds. */
	private static final long MAX_TIME = 5_000;

	/** How many payments or documents a question names. */
	private static final int MAX_NAMED = 10;

	/** How many of them a number is shown with at most, such as those of parts of a unit. */
	private static final int MAX_DECIMALS = 8;

	/** The title the parser gave. It is shown as long as nobody has written another one. */
	private static final String READ_TITLE = "readTitle";

	/**
	 * What a document says by both parsers.
	 *
	 * @param before
	 *        <code>null</code> if the former one cannot read it any more.
	 * @param now
	 *        <code>null</code> if the new one does not read it.
	 */
	public record Reading(ParseResult before, ParseResult now) {

		private boolean isSame() {
			return before != null && now != null && BankForm.of(before).isSame(BankForm.of(now)) && BankDescription.of(before).equals(BankDescription.of(now));
		}
	}

	/**
	 * What the release of a parser changes.
	 *
	 * @param text
	 *        What an administrator is told before.
	 * @param changes
	 *        A <code>scriniarius:ParserChange</code> for each value that is another one in a document the user may see, and for each of these documents that stays
	 *        as it is without any.
	 */
	record Extent(ResKey text, List<TLObject> changes) {
		// Pure data.
	}

	private ParserReplacement() {
		// Static utility.
	}

	private static List<TLObject> others(TLObject parser) {
		return Parsers.chain(parser).stream().filter(other -> other != parser).toList();
	}

	/** The documents the parsers have read whose place the given one takes, without those that are not booked: they are queued. */
	private static List<TLObject> documents(TLObject parser) {
		// In a database of a former version, somebody may have switched one on again.
		boolean isInUse = Parsers.isIn(parser, Parsers.ACTIVE);
		return booked(others(parser).stream().filter(other -> !isInUse || !Parsers.isIn(other, Parsers.ACTIVE)).toList());
	}

	private static List<TLObject> booked(List<TLObject> parsers) {
		return parsers.isEmpty() ? List.of() : BankRecords.readBy(parsers.stream().map(parser -> parser.tValueByName(Parsers.DOCUMENT_TYPE)).toList()).stream()
			.filter(part -> !isFailed(part)).map(TLObject::tContainer).filter(Objects::nonNull).toList();
	}

	private static boolean isFailed(TLObject part) {
		return part.tValueByName(Payments.STATE) == BankRecords.state("failed");
	}

	/** Whether what is booked from the document follows by itself when the parser is released. */
	static boolean isToFollow(TLObject document, TLObject parser) {
		TLObject part = BankRecords.part(document);
		return part != null && !isFailed(part) && writer(part, parser) != null;
	}

	/** The one of the parsers connected with the given one that has read the document, <code>null</code> if it was none of them. */
	private static TLObject writer(TLObject part, TLObject parser) {
		Object type = part.tValueByName(Parsers.DOCUMENT_TYPE);
		return others(parser).stream().filter(other -> other.tValueByName(Parsers.DOCUMENT_TYPE).equals(type)).findFirst().orElse(null);
	}

	/**
	 * Why the parser must not be deleted, <code>null</code> if it may: documents are booked as it has read them, and another one is or was in use instead. They follow that one
	 * now or when it is released again, and for that, it must be known what was read before.
	 */
	static ResKey neededBecause(TLObject parser) {
		List<TLObject> others = others(parser);
		boolean isWaiting = Parsers.chain(parser).stream().flatMap(other -> Parsers.replacing(other).stream()).anyMatch(other -> other != parser && Parsers.isIn(other, Parsers.DRAFT));
		if (others.isEmpty() && !isWaiting) {
			return null;
		}
		Object type = parser.tValueByName(Parsers.DOCUMENT_TYPE);
		List<TLObject> parts = BankRecords.readBy(List.of(type)).stream().filter(part -> part.tContainer() != null && (!isFailed(part) || BankImport.isBooked(part))).toList();
		if (parts.isEmpty()) {
			return null;
		}
		if (others.stream().anyMatch(other -> Parsers.isIn(other, Parsers.ACTIVE))) {
			return (parts.stream().anyMatch(part -> part.tValueByName(KEPT) == null) ? I18NConstants.ERROR_PARSER_FOLLOWED__TYPE : I18NConstants.ERROR_PARSER_KEPT__TYPE).fill(type);
		}
		if (others.isEmpty()) {
			return I18NConstants.ERROR_PARSER_WAITING__TYPE.fill(type);
		}
		TLObject former = Parsers.replaced(parser) == null ? others.get(0) : Parsers.replaced(parser);
		return I18NConstants.ERROR_PARSER_NEEDED__TYPE_FORMER.fill(type, former.tValueByName(Parsers.DOCUMENT_TYPE));
	}

	/** Changes when other documents have to be read again, since another parser is in use. */
	public static Object stamp() {
		return replacing().stream().map(parser -> List.of(parser.tIdLocal(),
			Parsers.chain(parser).stream().map(former -> List.of(former.tIdLocal(), Boolean.valueOf(Parsers.isIn(former, Parsers.ACTIVE)))).toList())).toList();
	}

	private static List<TLObject> replacing() {
		return Parsers.active().stream().filter(parser -> !others(parser).isEmpty()).toList();
	}

	/** The documents that were read by a parser another one has replaced, without those it is known of that they stay as they are. */
	public static Collection<TLObject> outdated() {
		return replacing().stream().flatMap(parser -> documents(parser).stream()).distinct().filter(document -> BankRecords.part(document).tValueByName(KEPT) == null).toList();
	}

	/** Reads the document by its parser and by the one that replaces that one, <code>null</code> if there is none. It needs no transaction. */
	public static Reading read(TLObject document) {
		TLObject parser = replacing(document);
		return parser == null ? null : reading(document, parser, BankImport.read(document));
	}

	/** The parser in use instead of the one that has read what is booked, <code>null</code> if there is none. */
	private static TLObject replacing(TLObject document) {
		return Parsers.active().stream().filter(active -> isToFollow(document, active)).findFirst().orElse(null);
	}

	private static Reading reading(TLObject document, TLObject parser, ParseResult now) {
		return now == null || !now.documentType().equals(parser.tValueByName(Parsers.DOCUMENT_TYPE)) ? new Reading(null, null) : new Reading(before(document), now);
	}

	/** What the parser that has read what is booked says now, <code>null</code> if it is gone or does not read the file. */
	private static ParseResult before(TLObject document) {
		Object type = BankRecords.part(document).tValueByName(Parsers.DOCUMENT_TYPE);
		BinaryData file = BankImport.file(document);
		TLObject writer = writer(type);
		if (file == null) {
			return null;
		}
		if (writer != null) {
			return ParserDrafter.read(Parsers.toParser(writer), file, FormChecks::ofParser).result();
		}
		ParseResult shipped = BankDocuments.read(file);
		return shipped != null && shipped.documentType().equals(type) ? shipped : null;
	}

	/** The stored parser of the type, <code>null</code> if it is gone or one of the application. */
	private static TLObject writer(Object type) {
		return Parsers.all().stream().filter(parser -> parser.tValueByName(Parsers.DOCUMENT_TYPE).equals(type)).findFirst().orElse(null);
	}

	/**
	 * Has what is booked from the document follow what the new parser says, if that changes nothing but texts and days. Otherwise, it says why it stays.
	 *
	 * @return Whether the document says something else now.
	 */
	public static boolean store(TLObject document, Reading reading) {
		if (!document.tValid() || BankRecords.part(document) == null) {
			return false;
		}
		BankImport.note(document);
		if (!decide(document, reading.now())) {
			if (isAsking(BankRecords.part(document))) {
				// It stays as it is booked, and nothing is wrong with that.
				BankImport.passed(document);
			}
			return false;
		}
		followTitle(document, reading);
		return !reading.isSame();
	}

	private static boolean decide(TLObject document, ParseResult now) {
		String kept = keptBecause(document, now);
		if (kept != null) {
			keep(document, kept);
			return false;
		}
		String state = elsewhere(document, now);
		BankImport.follow(document, BankForm.of(now), BankImport.isSameFile(document));
		keep(document, state);
		return true;
	}

	/** What is noted once the document is booked as it is read now: that it has left the parsers it was read by, or nothing. */
	private static String elsewhere(TLObject document, ParseResult now) {
		TLObject part = BankRecords.part(document);
		Object type = part.tValueByName(Parsers.DOCUMENT_TYPE);
		return Parsers.active().stream().map(Parsers::types).filter(types -> types.contains(type)).findFirst().map(types -> Boolean.valueOf(!types.contains(now.documentType())))
			.orElseGet(() -> Boolean.valueOf(isElsewhere(part.tValueByName(KEPT)) && now.documentType().equals(type))).booleanValue() ? ELSEWHERE : null;
	}

	private static void replace(TLObject document, ParseResult now) {
		String state = elsewhere(document, now);
		BankImport.replace(document, BankForm.of(now), BankImport.isSameFile(document));
		keep(document, state);
	}

	/** Why the document stays as it is booked if the new parser says this, <code>null</code> if it follows by itself. */
	private static String keptBecause(TLObject document, ParseResult now) {
		String unread = unreadBecause(now);
		return unread != null ? unread : BankImport.isSame(document, BankForm.of(now), BankImport.isSameFile(document)) ? null : DIFFERS;
	}

	/** Why the new parser does not read the document so that it can be booked, <code>null</code> if it does. */
	private static String unreadBecause(ParseResult now) {
		List<ResKey> problems = now == null ? null : BankProblems.together(BankProblems.of(now), FormChecks.problems(BankForm.of(now)));
		return problems == null ? UNREAD : problems.isEmpty() ? null : BankProblems.isUnconfirmed(BankProblems.stored(problems)) ? UNCONFIRMED : UNREAD;
	}

	/**
	 * Decides about a document that was read again and is booked already. If a former parser has read what is booked, it follows, or stays and asks, as after the release. The
	 * same holds if something of a person would be lost, or if the same file has something new beside a payment somebody has deleted. Any other one is booked anew.
	 *
	 * @return Whether that is done. Otherwise nothing is booked yet, or it cannot be booked as it is read now and has failed.
	 */
	static boolean isDecided(TLObject document, ParseResult now) {
		if (!BankImport.isAnyBooked(document) && !isConfirmed(document) || unreadBecause(now) != null) {
			return false;
		}
		if (isReplaced(document, now) || !losing(BankImport.lost(document, BankForm.of(now), BankImport.isSameFile(document))).isEmpty() || isAnyInDoubt(document, now)) {
			decide(document, now);
		} else {
			replace(document, now);
		}
		return true;
	}

	/** The payments that go with the sources, and that a person has added something to. */
	private static List<TLObject> losing(List<TLObject> sources) {
		return BankImport.going(sources).stream().filter(payment -> !BankRecords.ofPerson(payment).isEmpty()).toList();
	}

	/** Whether something is not booked that may belong to what somebody has deleted. What is new in another file does not, unless it is not known what was deleted. */
	private static boolean isAnyInDoubt(TLObject document, ParseResult now) {
		BankImport.Deleted deleted = deleted(document, now);
		return !deleted.added().isEmpty() && (deleted.former().isEmpty() || BankImport.isSameFile(document));
	}

	private static BankImport.Deleted deleted(TLObject document, ParseResult now) {
		return BankImport.deleted(document, BankForm.of(now), BankImport.isSameFile(document));
	}

	/** Whether a person has confirmed the form, which no parser has filled in. */
	private static boolean isConfirmed(TLObject document) {
		return FilledForms.isConfirmed(BankRecords.part(document));
	}

	/** Whether the document can be booked as a parser has read it. */
	static boolean isReadable(ParseResult result) {
		return unreadBecause(result) == null;
	}

	/** Whether what is booked from the document was read by a former parser in the same file, or confirmed by a person without any. */
	static boolean isReplaced(TLObject document, ParseResult now) {
		if (isConfirmed(document)) {
			return true;
		}
		TLObject parser = Parsers.active().stream().filter(active -> active.tValueByName(Parsers.DOCUMENT_TYPE).equals(now.documentType())).findFirst().orElse(null);
		return parser != null && BankImport.isAnyBooked(document) && writer(BankRecords.part(document), parser) != null
			&& BankImport.isSameFile(document);
	}

	/** Notes why the document stays that was read again. */
	static void keep(TLObject document, ParseResult now) {
		keep(document, keptBecause(document, now));
	}

	private static void keep(TLObject document, String state) {
		BankRecords.update(BankRecords.part(document), KEPT, state == null ? null : state(state));
	}

	/** Notes that the document stays as it is, since something has gone wrong. */
	public static void failed(TLObject document) {
		if (BankRecords.part(document) != null) {
			keep(document, FAILED);
		}
	}

	private static TLObject state(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:KeptState#" + name);
	}

	/** Whether a person is asked whether the document is booked again. */
	static boolean isAsking(TLObject part) {
		return part.tValueByName(KEPT) == state(DIFFERS);
	}

	/** Notes whether a form that somebody has confirmed is of a file the document does not have any more. */
	static void fileChanged(TLObject part, boolean isChanged) {
		if (isChanged) {
			BankRecords.update(part, KEPT, state(CHANGED));
		} else if (isFileChanged(part)) {
			BankRecords.update(part, KEPT, null);
		}
	}

	/** Whether a person is asked what becomes of a form that is of a former file. */
	static boolean isFileChanged(TLObject part) {
		return part.tValueByName(KEPT) == state(CHANGED);
	}

	/** Whether a parser reads the document otherwise, whether a person has answered that or not. */
	static boolean isReadDifferently(TLObject part) {
		return isAsking(part) || part.tValueByName(KEPT) == state(LEFT);
	}

	/** Notes that a person has just said what the document states, also if the parser in use reads something else. */
	static void decided(TLObject part, boolean isReadDifferently) {
		BankRecords.update(part, KEPT, isReadDifferently ? state(LEFT) : null);
	}

	/** The documents of all areas that ask whether they are booked again. */
	static List<TLObject> asking() {
		return inState(DIFFERS);
	}

	/** The documents of all areas with a confirmed form of a former file. */
	static List<TLObject> changed() {
		return inState(CHANGED);
	}

	private static List<TLObject> inState(String name) {
		TLReference kept = (TLReference) ((TLClass) TLModelUtil.findType("scriniarius:BankDocument")).getPartOrFail(KEPT);
		return Payments.objects(state(name).tReferers(kept)).stream().map(TLObject::tContainer).filter(Objects::nonNull).toList();
	}

	/** All documents of the parsers connected with the given one may follow it now that it is released, and what it has read itself is what it reads. */
	static void released(TLObject parser) {
		BankRecords.readBy(Parsers.types(parser)).forEach(part -> BankRecords.update(part, KEPT, null));
	}

	/** Books the document as the parser in use reads it, and takes back what it has stated alone before. A person has decided that. */
	static Reading replace(TLObject document) {
		Reading reading = readable(document);
		replace(document, reading.now());
		followTitle(document, reading);
		return reading;
	}

	private static Reading readable(TLObject document) {
		ParseResult now = isStaying(document) ? BankImport.read(document) : null;
		if (unreadBecause(now) != null) {
			throw new TopLogicException(I18NConstants.ERROR_NOT_BOOKED_AGAIN);
		}
		// What another file has said is nothing that could follow.
		return new Reading(BankImport.isSameFile(document) ? before(document) : null, now);
	}

	/** Whether the document is booked as it was read before, and not as it is read now. */
	private static boolean isStaying(TLObject document) {
		Object kept = BankRecords.part(document).tValueByName(KEPT);
		return kept != null && !isElsewhere(kept) && kept != state(CHANGED);
	}

	/** Whether the reason is that a parser has read the document that is not connected with the one before. */
	static boolean isElsewhere(Object kept) {
		return kept == state(ELSEWHERE);
	}

	/** What the user is asked before {@link #replace(TLObject)}: what of a person is lost, and which bookings may be there twice then. */
	static String question(TLObject document) {
		return question(document, BankForm.of(readable(document).now()), BankImport.isSameFile(document), I18NConstants.BOOK_AGAIN);
	}

	/**
	 * What the user is asked before the document is booked by another form.
	 *
	 * @param isSameFile
	 *        Whether the form is of the file what is booked was read from.
	 * @param text
	 *        What is about to happen.
	 */
	static String question(TLObject document, BankForm now, boolean isSameFile, ResKey text) {
		List<TLObject> lost = BankImport.lost(document, now, isSameFile);
		List<String> result = new ArrayList<>(List.of(Parsers.text(text)));
		result.addAll(losses(lost));
		List<String> others = lost.stream().map(TLObject::tContainer).filter(owner -> owner != null && !Payments.isPayment(owner)).flatMap(posting -> BankRecords.sources(posting).stream())
			.map(BankRecords::document).filter(other -> other != document).distinct().map(MetaLabelProvider.INSTANCE::getLabel).toList();
		if (!others.isEmpty()) {
			result.add(named(I18NConstants.BOOK_AGAIN_TWICE, others));
		}
		List<String> deleted = named(now, BankImport.deleted(document, now, isSameFile).keys());
		if (!deleted.isEmpty()) {
			result.add(named(I18NConstants.BOOK_AGAIN_DELETED, deleted));
		}
		return String.join("\n\n", result);
	}

	/** What of a person is lost with the sources, empty if nothing is. */
	static List<String> losses(List<TLObject> sources) {
		List<String> payments = new ArrayList<>();
		for (TLObject payment : losing(sources)) {
			payments.add(Parsers.text(I18NConstants.PAYMENT_WITH__DAY_TEXT_AMOUNT_ADDED.fill(Days.text(Days.of(payment.tValueByName(Payments.DATE))),
				MetaLabelProvider.INSTANCE.getLabel(payment), shown(amount(payment)), BankRecords.ofPerson(payment).stream().map(Parsers::text).collect(Collectors.joining(", ")))));
		}
		return payments.isEmpty() ? List.of() : List.of(named(I18NConstants.BOOK_AGAIN_LOSES, payments));
	}

	/** The lines and settlements with the keys, each with its day, whom or what it is about, and its amount. */
	private static List<String> named(BankForm form, Set<String> keys) {
		List<String> result = new ArrayList<>();
		for (BankLine line : form.lines()) {
			if (keys.contains(line.key())) {
				result.add(named(line.day(), Stream.of(line.posting().counterparty(), line.posting().purpose()).filter(text -> text != null && !text.isBlank()).findFirst().orElse(""),
					BigDecimal.valueOf(line.amount(), 2)));
			}
		}
		List<String> settlements = form.settlements().isEmpty() ? List.of() : SecurityImport.mainKeys(form);
		for (int n = 0; n < settlements.size(); n++) {
			if (settlements.get(n) != null && keys.contains(settlements.get(n))) {
				BankForm.Settlement settlement = form.settlements().get(n);
				Security security = settlement.units().security();
				result.add(named(settlement.day(), security == null ? "" : security.name() == null ? SecurityImport.nameOf(security) : security.name(),
					settlement.units().gross() == null ? settlement.net() : settlement.units().gross()));
			}
		}
		return result;
	}

	private static String named(LocalDate day, String text, BigDecimal amount) {
		return Stream.of(Days.text(day), text, amount == null ? "" : shown(amount) + " €").filter(part -> part != null && !part.isEmpty()).collect(Collectors.joining(", "));
	}

	/** What came in or went out with the payment. */
	private static BigDecimal amount(TLObject payment) {
		return BigDecimal.valueOf(Payments.postings(payment).stream().filter(posting -> !Portfolios.isOfSecurity(posting)).findFirst().map(Cents::ofPosting)
			.orElseGet(() -> Payments.open(payment)).longValue(), 2);
	}

	/** The text with a line for each of the names. */
	private static String named(ResKey text, List<String> names) {
		String result = Parsers.text(text) + "\n" + names.stream().limit(MAX_NAMED).collect(Collectors.joining("\n"));
		return names.size() <= MAX_NAMED ? result : result + "\n" + Parsers.text(I18NConstants.AND_MORE__NUMBER.fill(names.size() - MAX_NAMED));
	}

	/** What the parser in use reads otherwise in a document that stays: a <code>scriniarius:ParserChange</code> for each value. */
	static List<TLObject> differences(TLObject document) {
		if (!isStaying(document)) {
			return List.of();
		}
		TLObject parser = replacing(document);
		ParseResult now = BankImport.read(document);
		return parser != null && (now == null || isReplaced(document, now)) ? changes(document, parser, now, null) : now == null ? List.of()
			: changes(document, withAdded(document, now, differences(document, now)), null);
	}

	/** The accounts, amounts and units that are read otherwise than they are booked. */
	private static List<Difference> differences(TLObject document, ParseResult result) {
		BankForm before = BankForms.read(BankRecords.part(document));
		BankForm now = BankForm.of(result);
		boolean isSameFile = BankImport.isSameFile(document);
		List<Difference> differences = new ArrayList<>();
		compare(differences, now.type().isOfSecurities() ? "portfolio" : "iban", 0, before.account(), now.account());
		if (now.type().isOfSecurities()) {
			compare(differences, "iban", 0, before.settlementAccount(), now.settlementAccount());
		}
		compare(differences, FormReader.OPENING, 0, before.coverage() == null ? null : money(before.coverage().opening()), now.coverage() == null ? null : money(now.coverage().opening()));
		compare(differences, FormReader.CLOSING, 0, before.coverage() == null ? null : money(before.coverage().closing()), now.coverage() == null ? null : money(now.coverage().closing()));

		Map<String, String> keys = BankImport.samePlaces(before.lines(), now.lines(), isSameFile);
		Map<String, BankLine> lines = BankImport.byKey(now.lines());
		for (int n = 0; n < before.lines().size(); n++) {
			compare(differences, n + 1, before.lines().get(n), lines.get(keys.get(before.lines().get(n).key())));
		}
		for (int n = 0; n < now.lines().size(); n++) {
			if (!keys.containsValue(now.lines().get(n).key())) {
				compare(differences, n + 1, null, now.lines().get(n));
			}
		}

		Map<Integer, Integer> same = SecurityImport.same(before, now, isSameFile);
		for (int n = 0; n < before.settlements().size(); n++) {
			Integer m = same.get(Integer.valueOf(n));
			compare(differences, n + 1, before.settlements().get(n), m == null ? null : now.settlements().get(m.intValue()));
		}
		for (int n = 0; n < now.settlements().size(); n++) {
			if (!same.containsValue(Integer.valueOf(n))) {
				compare(differences, n + 1, null, now.settlements().get(n));
			}
		}
		for (int n = 0; n < Math.max(before.positions().size(), now.positions().size()); n++) {
			ProposedSnapshotPosition former = n < before.positions().size() ? before.positions().get(n) : null;
			ProposedSnapshotPosition current = n < now.positions().size() ? now.positions().get(n) : null;
			compare(differences, FormReader.POSITIONS + "." + FormReader.QUANTITY, n + 1, former == null ? null : former.quantity(), current == null ? null : current.quantity());
			compare(differences, FormReader.POSITIONS + ".value", n + 1, former == null ? null : former.value(), current == null ? null : current.value());
		}
		compare(differences, FormReader.TOTAL, 0, before.totalValue(), now.totalValue());
		return differences;
	}

	/** The differences with the lines and settlements that are not booked and that nobody has deleted, also if both parsers read them alike. */
	private static List<Difference> withAdded(TLObject document, ParseResult now, List<Difference> differences) {
		Set<String> added = deleted(document, now).added();
		if (added.isEmpty()) {
			return differences;
		}
		List<Difference> result = new ArrayList<>(differences);
		BankForm form = BankForm.of(now);
		for (int n = 0; n < form.lines().size(); n++) {
			if (added.contains(form.lines().get(n).key()) && !isAnyOf(differences, n + 1)) {
				compare(result, n + 1, null, form.lines().get(n));
			}
		}
		List<String> settlements = form.settlements().isEmpty() ? List.of() : SecurityImport.mainKeys(form);
		for (int n = 0; n < settlements.size(); n++) {
			// What is read of a single one has no number.
			if (settlements.get(n) != null && added.contains(settlements.get(n)) && !isAnyOf(differences, n + 1) && !(settlements.size() == 1 && isAnyOf(differences, 0))) {
				compare(result, n + 1, null, form.settlements().get(n));
			}
		}
		return result;
	}

	private static boolean isAnyOf(List<Difference> differences, int number) {
		return differences.stream().anyMatch(difference -> difference.number() == number);
	}

	private static void compare(List<Difference> differences, int number, BankLine before, BankLine now) {
		if (before == null || now == null) {
			compare(differences, FormReader.LINES + "." + FormReader.DAY, number, before == null ? null : before.day(), now == null ? null : now.day());
		}
		compare(differences, FormReader.LINES + ".amount", number, before == null ? null : BigDecimal.valueOf(before.amount(), 2), now == null ? null : BigDecimal.valueOf(now.amount(), 2));
	}

	private static void compare(List<Difference> differences, int number, BankForm.Settlement before, BankForm.Settlement now) {
		Map<String, Function<BankForm.Settlement, Object>> values = new LinkedHashMap<>();
		values.put("security", settlement -> settlement.units().security() == null ? null : SecurityImport.nameOf(settlement.units().security()));
		values.put(FormReader.QUANTITY, settlement -> settlement.units().quantity());
		values.put(FormReader.GROSS, settlement -> settlement.units().gross());
		values.put(FormReader.CHARGES, BankForm.Settlement::charged);
		values.put(FormReader.NET, BankForm.Settlement::net);
		values.forEach((entry, value) -> compare(differences, entry, number, before == null ? null : value.apply(before), now == null ? null : value.apply(now)));
	}

	/** Adds the entry if it is another one. */
	private static void compare(List<Difference> differences, String entry, int number, Object before, Object now) {
		if (before instanceof BigDecimal former && now instanceof BigDecimal current ? former.compareTo(current) != 0 : !Objects.equals(before, now)) {
			differences.add(new Difference(entry, number, !entry.contains("."), before, now, null));
		}
	}

	private static BigDecimal money(Coverage.Balance balance) {
		return balance == null ? null : BigDecimal.valueOf(balance.cents(), 2);
	}

	private static void followTitle(TLObject document, Reading reading) {
		if (reading.before() == null) {
			return;
		}
		for (Locale locale : ResourcesModule.getInstance().getSupportedLocales()) {
			if (DocumentTitle.text(reading.before(), locale).equals(document.tValueByName(READ_TITLE))) {
				BankRecords.update(document, READ_TITLE, DocumentTitle.text(reading.now(), locale));
				return;
			}
		}
	}

	/**
	 * What the release of the parser changes, <code>null</code> if it is in use, or takes the place of no other one. It reads the files of some documents and stores nothing.
	 */
	static Extent extent(TLObject parser) {
		List<TLObject> others = others(parser);
		if (others.isEmpty() || Parsers.isIn(parser, Parsers.ACTIVE)) {
			return null;
		}
		List<TLObject> documents = documents(parser);
		BiFunction<TLObject, BinaryData, ParseResult> reader = Parsers.reader(parser);
		long end = System.currentTimeMillis() + MAX_TIME;
		Numbers numbers = new Numbers();
		numbers._documents = documents.size();
		List<TLObject> changes = new ArrayList<>();
		for (TLObject document : documents) {
			if (numbers._compared == MAX_COMPARED || System.currentTimeMillis() > end) {
				break;
			}
			numbers._compared++;
			Reading reading = reading(document, parser, reader);
			String kept = keptBecause(document, reading.now());
			if (kept == null && reading.isSame()) {
				continue;
			}
			if (kept == null) {
				numbers._changed++;
			} else if (kept.equals(DIFFERS)) {
				numbers._asked++;
			} else {
				numbers._kept++;
			}
			if (ModelAccessRights.getInstance().isAllowed(TLContext.currentUser(), document, SimpleBoundCommandGroup.READ)) {
				changes.addAll(changes(document, parser, reading.now(), kept == null ? Parsers.text(I18NConstants.CHANGE_FOLLOWS) : kept.equals(DIFFERS) ? Parsers.text(I18NConstants.CHANGE_ASKS)
					: MetaLabelProvider.INSTANCE.getLabel(state(kept))));
			} else {
				numbers._hidden++;
			}
		}
		// What is in use now, or what was before this one.
		TLObject former = others.stream().filter(other -> Parsers.isIn(other, Parsers.ACTIVE)).findFirst().orElse(others.get(0));
		return new Extent(text(parser, former, numbers), changes);
	}

	/** How many documents the release of a parser is about. */
	private static final class Numbers {

		int _documents;

		int _compared;

		int _changed;

		/** Those a person has to decide about. */
		int _asked;

		/** Those the parser does not read, or nobody has confirmed. */
		int _kept;

		/** Those the user has no access to. */
		int _hidden;
	}

	private static Reading reading(TLObject document, TLObject parser, BiFunction<TLObject, BinaryData, ParseResult> reader) {
		BinaryData file = BankImport.file(document);
		try {
			return reading(document, parser, file == null ? null : reader.apply(document, file));
		} catch (DraftException ex) {
			// It is not read.
		}
		return new Reading(null, null);
	}

	/** A line for each value that is another one, at least one for the document. */
	private static List<TLObject> changes(TLObject document, TLObject parser, ParseResult now, String effect) {
		List<Difference> differences;
		try {
			differences = ParserCorrection.compare(Parsers.toParser(writer(BankRecords.part(document), parser)), Parsers.toParser(parser), BankImport.file(document));
		} catch (DraftException ex) {
			differences = List.of();
		}
		// One of a former version fills in no form.
		return changes(document, now == null ? differences : withAdded(document, now, differences.isEmpty() ? differences(document, now) : differences), effect);
	}

	private static List<TLObject> changes(TLObject document, List<Difference> differences, String effect) {
		if (differences.isEmpty()) {
			return List.of(change(document, null, null, null, effect));
		}
		return differences.stream().map(difference -> change(document, entry(difference), shown(difference.before()), shown(difference.after()), effect)).toList();
	}

	private static TLObject change(TLObject document, ResKey entry, String before, String after, String effect) {
		TLObject result = TransientObjectFactory.INSTANCE.createObject((TLClass) TLModelUtil.findType("scriniarius:ParserChange"));
		result.tUpdateByName("document", document);
		result.tUpdateByName("entry", Parsers.text(entry));
		result.tUpdateByName("before", before);
		result.tUpdateByName("after", after);
		result.tUpdateByName("effect", effect);
		return result;
	}

	private static ResKey entry(Difference difference) {
		ResKey field = BankProblems.field(difference.entry());
		return difference.number() == 0 ? field
			: (difference.isPart() ? I18NConstants.CHANGE_IN_PART__FIELD_NUMBER : I18NConstants.CHANGE_IN_ROW__FIELD_NUMBER).fill(field, difference.number());
	}

	/** The value as the user reads it. */
	private static String shown(Object value) {
		return switch (value) {
			case null -> null;
			case LocalDate day -> Days.text(day);
			case LocalDateTime time -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Resources.getInstance().getLocale()).format(time);
			case Number number -> {
				NumberFormat format = NumberFormat.getNumberInstance(Resources.getInstance().getLocale());
				format.setMaximumFractionDigits(MAX_DECIMALS);
				if (number instanceof BigDecimal decimal) {
					// As it is printed.
					format.setMinimumFractionDigits(Math.clamp(decimal.scale(), 0, MAX_DECIMALS));
				}
				yield format.format(number);
			}
			case List<?> charges -> charges.stream().map(ParserReplacement::shown).collect(Collectors.joining(", "));
			case Map<?, ?> charge -> charge.get("label") + " " + shown(charge.get("amount")) + " ("
				+ MetaLabelProvider.INSTANCE.getLabel(TLModelUtil.resolveQualifiedName("scriniarius:ChargeKind#" + charge.get("kind")))
				+ (Boolean.TRUE.equals(charge.get("received")) ? ", " + Parsers.text(I18NConstants.CHANGE_RECEIVED) : "") + ")";
			default -> String.valueOf(value);
		};
	}

	private static ResKey text(TLObject parser, TLObject replaced, Numbers numbers) {
		WrittenParser now = Parsers.toParser(parser);
		WrittenParser before = Parsers.toParser(replaced);
		List<ResKey> result = new ArrayList<>();
		if (now.kind() != null && now.kind() == before.kind()) {
			Set<String> entries = ParserCorrection.differences(before, now);
			if (!entries.isEmpty()) {
				result.add(I18NConstants.REPLACES_ENTRIES__FIELDS.fill(BankProblems.fields(entries)));
			}
		}
		if (numbers._documents == 0) {
			result.add(I18NConstants.REPLACES_NOTHING);
			return BankProblems.sentences(result);
		}
		result.add(numbers._compared == numbers._documents ? I18NConstants.REPLACES_READ__DOCUMENTS.fill(numbers._documents)
			: I18NConstants.REPLACES_READ__DOCUMENTS_COMPARED.fill(numbers._documents, numbers._compared));
		result.add(I18NConstants.REPLACES_CHANGED__DOCUMENTS.fill(numbers._changed));
		if (numbers._asked > 0) {
			result.add(I18NConstants.REPLACES_ASKED__DOCUMENTS.fill(numbers._asked));
		}
		if (numbers._kept > 0) {
			result.add(I18NConstants.REPLACES_KEPT__DOCUMENTS.fill(numbers._kept));
		}
		if (numbers._hidden > 0) {
			result.add(I18NConstants.REPLACES_HIDDEN__DOCUMENTS.fill(numbers._hidden));
		}
		if (numbers._compared < numbers._documents) {
			result.add(I18NConstants.REPLACES_NOT_COMPARED__DOCUMENTS.fill(numbers._documents - numbers._compared));
		}
		return BankProblems.sentences(result);
	}

}
