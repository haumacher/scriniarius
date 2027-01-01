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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.impl.TransientObjectFactory;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;

import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.FormReading.Difference;
import de.haumacher.scriniarius.bank.parser.ParserCorrection;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.bank.parser.result.DocumentTitle;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * What becomes of the documents a parser has read when another one is released that replaces it: a corrected one, one that was written anew, or a former one that is
 * released again.
 *
 * <p>
 * They are not queued for the filing, which would replace what a person has changed about them. Once the new parser is released, each is read by
 * both in the background ({@link #read(TLObject)}), and only where the new one says something else, it is booked again
 * ({@link #store(Together)}). Which ones are left follows from the parser that is stored at them, so this goes on after a start.
 * </p>
 *
 * <p>
 * A document stays as it is if the new parser does not read it, or if something would be lost that a person has added or decided. Why is stored at it
 * ({@link #KEPT}). Documents that state the same bookings are decided together: all of them follow, or none, since a booking would be there twice if only some did. For the
 * same reason, a further document waits if it states a line that one of those that stay has with other values ({@link #waitsBecause(TLObject, BankForm)}).
 * </p>
 *
 * <p>
 * What stays is tried again when another parser of the chain is released, when somebody has the document read again, or when an administrator has confirmed something and only
 * that was missing ({@link #unconfirmed(boolean)}).
 * </p>
 */
public final class ParserReplacement {

	/** Of a document of a bank: why it stays as the former parser has read it. */
	static final String KEPT = "kept";

	/** Of such a document: the lines the new parser reads otherwise, one in each line as {@link BankImport#otherwise(TLObject, BankForm)} gives them. */
	private static final String KEPT_LINES = "keptLines";

	/** How many documents are decided together at most. */
	private static final int MAX_CONNECTED = 100;

	/** How many documents are read for the page of a parser that is not in use, the newest ones. */
	private static final int MAX_COMPARED = 20;

	/** How long that may take, in milliseconds. */
	private static final long MAX_TIME = 5_000;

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
	 * What documents say that state the same bookings.
	 *
	 * @param isComplete
	 *        Whether these are all.
	 */
	public record Together(Map<TLObject, Reading> readings, boolean isComplete) {
		// Pure data.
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

	/** Changes when somebody has confirmed something that the documents that stay as they are may have waited for. */
	public static Object confirmations() {
		return replacing().stream().map(parser -> List.of(parser.tIdLocal(), Parsers.confirmed(parser).size(), Parsers.releasedKinds(parser))).toList();
	}

	private static List<TLObject> replacing() {
		return Parsers.active().stream().filter(parser -> !others(parser).isEmpty()).toList();
	}

	/** The documents that were read by a parser another one has replaced, without those it is known of that they stay as they are. */
	public static Collection<TLObject> outdated() {
		return replaced().filter(document -> BankRecords.part(document).tValueByName(KEPT) == null).toList();
	}

	/**
	 * The documents that stay as they are only because nobody has confirmed what the new parser reads in them.
	 *
	 * @param withFailed
	 *        Whether those are among them that could not be booked again because something went wrong.
	 */
	public static Collection<TLObject> unconfirmed(boolean withFailed) {
		return replaced().filter(document -> {
			String reasons = (String) BankRecords.part(document).tValueByName(KEPT);
			return BankProblems.names(reasons, I18NConstants.KEPT_UNCONFIRMED) || withFailed && BankProblems.names(reasons, I18NConstants.KEPT_FAILED);
		}).toList();
	}

	private static Stream<TLObject> replaced() {
		return replacing().stream().flatMap(parser -> documents(parser).stream()).distinct();
	}

	/**
	 * Reads the document and those that state the same bookings by their parser and by the one that replaces that one, <code>null</code> if there is none. It needs no
	 * transaction.
	 */
	public static Together read(TLObject document) {
		TLObject parser = BankRecords.part(document) == null ? null
			: Parsers.active().stream().filter(active -> isToFollow(document, active)).findFirst().orElse(null);
		if (parser == null) {
			return null;
		}
		Set<TLObject> connected = connected(document, parser);
		boolean isComplete = connected.size() <= MAX_CONNECTED;
		Map<TLObject, Reading> readings = new LinkedHashMap<>();
		(isComplete ? connected : Set.of(document)).forEach(other -> readings.put(other, reading(other, parser, BankImport.read(other))));
		return new Together(readings, isComplete);
	}

	/**
	 * The document and all others that state the same bookings, directly or because of a further one, and that the parser takes the place of another one for. If there are more
	 * than {@link #MAX_CONNECTED}, some are missing.
	 */
	private static Set<TLObject> connected(TLObject document, TLObject parser) {
		Set<Object> former = others(parser).stream().map(other -> other.tValueByName(Parsers.DOCUMENT_TYPE)).collect(Collectors.toSet());
		Set<TLObject> result = new LinkedHashSet<>(List.of(document));
		Deque<TLObject> open = new ArrayDeque<>(result);
		while (!open.isEmpty() && result.size() <= MAX_CONNECTED) {
			BankRecords.connected(open.poll()).stream().filter(other -> isToDecide(other, parser, former)).filter(result::add).forEach(open::add);
		}
		return result;
	}

	/** Whether the bookings of the document are still those of a former parser. They are, too, if the new one has failed since. */
	private static boolean isToDecide(TLObject document, TLObject parser, Set<Object> former) {
		TLObject part = BankRecords.part(document);
		if (part == null) {
			return false;
		}
		Object type = part.tValueByName(Parsers.DOCUMENT_TYPE);
		return isFailed(part) ? BankImport.isBooked(part) && (former.contains(type) || parser.tValueByName(Parsers.DOCUMENT_TYPE).equals(type)) : former.contains(type);
	}

	private static Reading reading(TLObject document, TLObject parser, ParseResult now) {
		return now == null || !now.documentType().equals(parser.tValueByName(Parsers.DOCUMENT_TYPE)) ? new Reading(null, null) : new Reading(before(document, parser), now);
	}

	/** What the parser says that has read the document and whose place the given one takes, <code>null</code> if that is not known. */
	private static ParseResult before(TLObject document, TLObject parser) {
		TLObject writer = writer(BankRecords.part(document), parser);
		return writer == null ? null : ParserDrafter.read(Parsers.toParser(writer), BankImport.file(document), FormChecks::ofParser).result();
	}

	/**
	 * Books what the new parser says, where that is something else. Either all of the documents follow, or all stay as they are.
	 *
	 * @return The documents that have other values now.
	 */
	public static Map<TLObject, Reading> store(Together together) {
		Map<TLObject, Reading> readings = new LinkedHashMap<>();
		together.readings().forEach((document, reading) -> {
			if (document.tValid() && BankRecords.part(document) != null) {
				readings.put(document, reading);
			}
		});
		Map<TLObject, ResKey> kept = kept(readings, together.isComplete(), List.of());
		// Before any is booked: it must not wait for one of the others.
		readings.keySet().stream().filter(document -> !kept.containsKey(document)).forEach(ParserReplacement::follows);
		Map<TLObject, Reading> result = new LinkedHashMap<>();
		readings.forEach((document, reading) -> {
			if (kept.containsKey(document)) {
				keep(document, kept.get(document), reading.now());
			} else if (reading.isSame()) {
				TLObject part = BankRecords.part(document);
				BankRecords.update(part, Parsers.DOCUMENT_TYPE, reading.now().documentType());
				BankRecords.update(part, "parserVersion", reading.now().parserVersion());
			} else {
				BankImport.replace(document, reading.now());
				followTitle(document, reading);
				result.put(document, reading);
			}
		});
		return result;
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

	/** Notes that the document stays as it is, since something has gone wrong. It is tried again after the next start. */
	public static void failed(TLObject document) {
		keep(document, I18NConstants.KEPT_FAILED, null);
	}

	private static void keep(TLObject document, ResKey reason, ParseResult now) {
		TLObject part = BankRecords.part(document);
		if (part == null) {
			return;
		}
		if (isFailed(part)) {
			if (now != null && unreadBecause(document, now) == null) {
				// What was wrong is not any more, e.g. since somebody has confirmed it. Otherwise it says itself what it is.
				BankImport.conclude(part, "failed", List.of(reason));
			}
			return;
		}
		BankForm form = now == null ? null : BankForm.of(now);
		boolean isCompared = form != null && BankForms.isFilled(part) && form.type() == BankForms.type(part);
		// What is not read completely may have further lines.
		boolean isTold = isCompared && unreadBecause(document, now) != I18NConstants.KEPT_NOT_READ || !BankRecords.isToBook(part);
		BankRecords.update(part, KEPT, BankProblems.stored(isTold ? List.of(reason) : List.of(reason, I18NConstants.KEPT_NOT_COMPARED)));
		List<String> lines = isCompared ? BankImport.otherwise(document, form) : List.of();
		BankRecords.update(part, KEPT_LINES, lines.isEmpty() ? null : String.join("\n", lines));
	}

	/** The document does not stay as a former parser has read it any more. Others that have waited for that are read again. */
	static void follows(TLObject document) {
		TLObject part = BankRecords.part(document);
		BankRecords.update(part, KEPT, null);
		if (part.tValueByName(KEPT_LINES) != null) {
			part.tUpdateByName(KEPT_LINES, null);
			queueWaiting(document.tValueByName(Payments.AREA), document);
		}
	}

	/** All documents of the parsers connected with the given one may follow it now that it is released, and what it has read itself stays no longer but is what it reads. */
	static void released(TLObject parser) {
		BankRecords.readBy(Parsers.types(parser)).stream().map(TLObject::tContainer).filter(Objects::nonNull).forEach(ParserReplacement::follows);
	}

	/** Whether further documents may wait for the one. */
	static boolean isAwaited(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part != null && part.tValueByName(KEPT_LINES) != null;
	}

	/** Has the documents of the area read again that wait for one that stays as it is. */
	static void queueWaiting(Object area, TLObject except) {
		ResKey waits = I18NConstants.NOT_BOOKED_KEPT__DOCUMENT.fill(null).plain();
		BankRecords.inState("failed").stream().filter(part -> BankProblems.restored((String) part.tValueByName("problem")).stream().anyMatch(reason -> reason.plain().equals(waits)))
			.map(TLObject::tContainer).filter(document -> document != null && document != except && document.tValueByName(Payments.AREA) == area).forEach(Parsers::queue);
	}

	/**
	 * Why the document is not booked yet, empty if it can be: another one states one of its lines, and stays as a former parser has read it, with another amount, day or account.
	 * The line would be booked twice.
	 */
	static List<ResKey> waitsBecause(TLObject document, BankForm form) {
		TLObject kept = waitsFor(document, form, Set.of());
		return kept == null ? List.of() : List.of(I18NConstants.NOT_BOOKED_KEPT__DOCUMENT.fill(MetaLabelProvider.INSTANCE.getLabel(kept)));
	}

	/** The one that stays and states a line of the document otherwise, <code>null</code> if none of them does, except for the given ones. */
	private static TLObject waitsFor(TLObject document, BankForm form, Collection<TLObject> except) {
		List<Object> types = Parsers.all().stream().filter(parser -> !Parsers.isIn(parser, Parsers.DRAFT) && !others(parser).isEmpty()).map(parser -> parser.tValueByName(Parsers.DOCUMENT_TYPE))
			.toList();
		if (types.isEmpty()) {
			return null;
		}
		Object area = document.tValueByName(Payments.AREA);
		List<TLObject> parts = BankRecords.readBy(types);
		List<String> lines = null;
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, parts, KEPT_LINES);
			for (TLObject part : parts) {
				if (!(part.tValueByName(KEPT_LINES) instanceof String kept)) {
					continue;
				}
				TLObject other = part.tContainer();
				if (other != null && other != document && !except.contains(other) && other.tValueByName(Payments.AREA) == area) {
					if (lines == null) {
						lines = BankImport.otherwise(document, form);
					}
					if (BankImport.statesOne(lines, kept.lines().toList())) {
						return other;
					}
				}
			}
		}
		return null;
	}

	/**
	 * Whether the document that was read again is not booked by itself, but together with others in the background: it has stayed as a former parser has read it, or others have that
	 * state the same bookings. They are all tried once more.
	 */
	static boolean isDecidedTogether(TLObject document, ParseResult result) {
		TLObject parser = Parsers.active().stream().filter(active -> active.tValueByName(Parsers.DOCUMENT_TYPE).equals(result.documentType())).findFirst().orElse(null);
		if (parser == null || others(parser).isEmpty() || !isToDecide(document, parser, others(parser).stream().map(other -> other.tValueByName(Parsers.DOCUMENT_TYPE)).collect(Collectors.toSet()))
			|| unreadBecause(document, result) != null) {
			return false;
		}
		if (document.tValueByName("fileChanged") instanceof Date changed && parser.tValueByName(Parsers.RELEASED_AT) instanceof Date released && changed.after(released)) {
			// What was booked is from another file.
			return false;
		}
		List<TLObject> kept = connected(document, parser).stream().map(BankRecords::part).filter(part -> part.tValueByName(KEPT) != null).toList();
		kept.forEach(part -> part.tUpdateByName(KEPT, null));
		return !kept.isEmpty();
	}

	/**
	 * The documents that stay as they were read before, each with the reason. All others follow.
	 *
	 * @param isComplete
	 *        Whether there are not too many that state the same bookings.
	 * @param unread
	 *        Those of them that were not read. Because of them, the others may stay, too.
	 */
	private static Map<TLObject, ResKey> kept(Map<TLObject, Reading> readings, boolean isComplete, Collection<TLObject> unread) {
		Map<TLObject, ResKey> result = new LinkedHashMap<>();
		Map<TLObject, ParseResult> changed = new LinkedHashMap<>();
		readings.forEach((document, reading) -> {
			if (reading.isSame()) {
				return;
			}
			ResKey reason = unreadBecause(document, reading.now());
			if (reason == null && !isComplete) {
				reason = I18NConstants.KEPT_TOO_MANY__DOCUMENTS.fill(MAX_CONNECTED);
			}
			if (reason == null) {
				// Nothing is booked for both yet, but would be.
				TLObject other = waitsFor(document, BankForm.of(reading.now()), readings.keySet());
				reason = other == null ? null : I18NConstants.KEPT_STATED__DOCUMENT.fill(MetaLabelProvider.INSTANCE.getLabel(other));
			}
			if (reason == null) {
				changed.put(document, reading.now());
			} else {
				result.put(document, reason);
			}
		});
		result.putAll(BankImport.keptBecause(changed, unread));
		if (!result.isEmpty()) {
			ResKey with = I18NConstants.KEPT_WITH__DOCUMENT.fill(MetaLabelProvider.INSTANCE.getLabel(result.keySet().iterator().next()));
			changed.keySet().forEach(document -> result.putIfAbsent(document, with));
		}
		return result;
	}

	/** Why the new parser does not read the document so that it can be booked, <code>null</code> if it does. */
	private static ResKey unreadBecause(TLObject document, ParseResult now) {
		TLObject part = BankRecords.part(document);
		if (!BankForms.isFilled(part)) {
			return I18NConstants.KEPT_FORMER_VERSION;
		}
		BankForm form = now == null ? null : BankForm.of(now);
		if (form == null || form.type() != BankForms.type(part)) {
			return I18NConstants.KEPT_NOT_READ;
		}
		List<ResKey> problems = BankProblems.together(BankProblems.of(now), FormChecks.problems(form));
		return problems.isEmpty() ? null : BankProblems.isUnconfirmed(BankProblems.stored(problems)) ? I18NConstants.KEPT_UNCONFIRMED : I18NConstants.KEPT_NOT_READ;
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
		Map<TLObject, Reading> compared = new LinkedHashMap<>();
		Map<TLObject, ResKey> effects = new HashMap<>();
		for (TLObject document : documents) {
			if (compared.containsKey(document)) {
				continue;
			}
			Set<TLObject> connected = connected(document, parser);
			Map<TLObject, Reading> together = new LinkedHashMap<>();
			for (TLObject other : connected) {
				if (compared.size() + together.size() == MAX_COMPARED || System.currentTimeMillis() > end) {
					break;
				}
				together.put(other, reading(other, parser, reader));
			}
			Map<TLObject, ResKey> kept = kept(together, connected.size() <= MAX_CONNECTED, connected.stream().filter(other -> !together.containsKey(other)).toList());
			ResKey effect = together.size() == connected.size() ? I18NConstants.CHANGE_FOLLOWS : I18NConstants.CHANGE_FOLLOWS_UNLESS;
			together.keySet().forEach(other -> effects.put(other, kept.getOrDefault(other, effect)));
			compared.putAll(together);
			if (together.size() < connected.size()) {
				break;
			}
		}
		// Those that have failed are read again anyway, and only matter for the others.
		compared.keySet().retainAll(new HashSet<>(documents));
		Numbers numbers = new Numbers();
		numbers._documents = documents.size();
		numbers._compared = compared.size();
		List<TLObject> changes = new ArrayList<>();
		compared.forEach((document, reading) -> {
			if (reading.isSame()) {
				return;
			}
			ResKey effect = effects.get(document);
			if (effect.equals(I18NConstants.CHANGE_FOLLOWS) || effect.equals(I18NConstants.CHANGE_FOLLOWS_UNLESS)) {
				numbers._changed++;
			} else {
				numbers._kept++;
			}
			if (effect.equals(I18NConstants.KEPT_NOT_READ)) {
				numbers._unread++;
			}
			if (ModelAccessRights.getInstance().isAllowed(TLContext.currentUser(), document, SimpleBoundCommandGroup.READ)) {
				changes.addAll(changes(document, parser, effect));
			} else {
				numbers._hidden++;
			}
		});
		// What is in use now, or what was before this one.
		TLObject former = others.stream().filter(other -> Parsers.isIn(other, Parsers.ACTIVE)).findFirst().orElse(others.get(0));
		return new Extent(text(parser, former, numbers), changes);
	}

	/** How many documents the release of a parser is about. */
	private static final class Numbers {

		int _documents;

		int _compared;

		int _changed;

		int _kept;

		/** Of those that stay as they are, the ones the parser does not read. */
		int _unread;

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
	private static List<TLObject> changes(TLObject document, TLObject parser, ResKey effect) {
		List<Difference> differences;
		try {
			differences = ParserCorrection.compare(Parsers.toParser(writer(BankRecords.part(document), parser)), Parsers.toParser(parser), BankImport.file(document));
		} catch (DraftException ex) {
			differences = List.of();
		}
		if (differences.isEmpty()) {
			return List.of(change(document, null, null, null, effect));
		}
		return differences.stream().map(difference -> change(document, entry(difference), shown(difference.before()), shown(difference.after()), effect)).toList();
	}

	private static TLObject change(TLObject document, ResKey entry, String before, String after, ResKey effect) {
		TLObject result = TransientObjectFactory.INSTANCE.createObject((TLClass) TLModelUtil.findType("scriniarius:ParserChange"));
		result.tUpdateByName("document", document);
		result.tUpdateByName("entry", Parsers.text(entry));
		result.tUpdateByName("before", before);
		result.tUpdateByName("after", after);
		result.tUpdateByName("effect", Parsers.text(effect));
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
		if (numbers._kept > 0) {
			result.add(I18NConstants.REPLACES_KEPT__DOCUMENTS.fill(numbers._kept));
		}
		if (numbers._unread > 0) {
			result.add(I18NConstants.REPLACES_UNREAD__DOCUMENTS.fill(numbers._unread));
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
