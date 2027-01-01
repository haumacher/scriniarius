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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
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
 * ({@link #store(TLObject, Reading)}). Which ones are left follows from the parser that is stored at them, so this goes on after a start.
 * </p>
 *
 * <p>
 * A document stays as it is if the new parser does not read it, or if something would be lost that a person has added or decided. Why is stored at it
 * ({@link #KEPT}). Everything follows or says that, so that a former parser can be deleted when this is done ({@link #neededBecause(TLObject)}).
 * </p>
 */
public final class ParserReplacement {

	/** Of a document of a bank: why it stays as the former parser has read it. */
	static final String KEPT = "kept";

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
	 * Why the parser must not be deleted, <code>null</code> if it may: documents it has read have still to follow the one that is in use instead, or
	 * will have to when the one is released that waits for that. Without it, nobody knows what was read before.
	 */
	static ResKey neededBecause(TLObject parser) {
		List<TLObject> others = others(parser);
		boolean isFollowed = others.stream().anyMatch(other -> Parsers.isIn(other, Parsers.ACTIVE));
		boolean isWaiting = Parsers.chain(parser).stream().flatMap(other -> Parsers.replacing(other).stream()).anyMatch(other -> other != parser && Parsers.isIn(other, Parsers.DRAFT));
		if (!isFollowed && !isWaiting
			|| booked(List.of(parser)).stream().noneMatch(document -> BankRecords.part(document).tValueByName(KEPT) == null)) {
			return null;
		}
		return (isFollowed ? I18NConstants.ERROR_PARSER_FOLLOWED__TYPE : I18NConstants.ERROR_PARSER_WAITING__TYPE).fill(parser.tValueByName(Parsers.DOCUMENT_TYPE));
	}

	/** Changes when further documents may have to be read again. */
	public static Object stamp() {
		return replacing().stream().map(parser -> List.of(parser.tIdLocal(), Parsers.confirmed(parser).size(), Parsers.releasedKinds(parser),
			Parsers.chain(parser).stream().map(former -> List.of(former.tIdLocal(), Boolean.valueOf(Parsers.isIn(former, Parsers.ACTIVE)))).toList())).toList();
	}

	private static List<TLObject> replacing() {
		return Parsers.active().stream().filter(parser -> !others(parser).isEmpty()).toList();
	}

	/** The documents that were read by a parser another one has replaced. */
	public static Collection<TLObject> outdated() {
		return replacing().stream().flatMap(parser -> documents(parser).stream()).distinct().toList();
	}

	/** Reads the document by its parser and by the one that replaces that one, <code>null</code> if there is none. It needs no transaction. */
	public static Reading read(TLObject document) {
		TLObject parser = BankRecords.part(document) == null ? null
			: Parsers.active().stream().filter(active -> isToFollow(document, active)).findFirst().orElse(null);
		if (parser == null) {
			return null;
		}
		ParseResult now = BankImport.read(document);
		return now == null || !now.documentType().equals(parser.tValueByName(Parsers.DOCUMENT_TYPE)) ? new Reading(null, null) : new Reading(before(document, parser), now);
	}

	/** What the parser says that has read the document and whose place the given one takes. */
	private static ParseResult before(TLObject document, TLObject parser) {
		return ParserDrafter.read(Parsers.toParser(writer(BankRecords.part(document), parser)), BankImport.file(document), FormChecks::ofParser).result();
	}

	/**
	 * Books what the new parser says, if that is something else.
	 *
	 * @return Whether the document has other values now.
	 */
	public static boolean store(TLObject document, Reading reading) {
		TLObject part = BankRecords.part(document);
		if (part == null || isFailed(part)) {
			return false;
		}
		if (reading.isSame()) {
			BankRecords.update(part, Parsers.DOCUMENT_TYPE, reading.now().documentType());
			BankRecords.update(part, "parserVersion", reading.now().parserVersion());
			BankRecords.update(part, KEPT, null);
			return false;
		}
		ResKey kept = keptBecause(document, reading.now());
		if (kept != null) {
			keep(document, kept);
			return false;
		}
		BankImport.replace(document, reading.now());
		if (reading.before() != null) {
			for (Locale locale : ResourcesModule.getInstance().getSupportedLocales()) {
				if (DocumentTitle.text(reading.before(), locale).equals(document.tValueByName(READ_TITLE))) {
					BankRecords.update(document, READ_TITLE, DocumentTitle.text(reading.now(), locale));
					break;
				}
			}
		}
		return true;
	}

	/** Notes that the document stays as it is, since something has gone wrong. It is tried again after the next start. */
	public static void failed(TLObject document) {
		keep(document, I18NConstants.KEPT_FAILED);
	}

	private static void keep(TLObject document, ResKey reason) {
		TLObject part = BankRecords.part(document);
		if (part != null) {
			BankRecords.update(part, KEPT, BankProblems.stored(List.of(reason)));
		}
	}

	/** Why the document stays as it was read before, <code>null</code> if it follows. */
	private static ResKey keptBecause(TLObject document, ParseResult now) {
		TLObject part = BankRecords.part(document);
		if (!BankForms.isFilled(part)) {
			return I18NConstants.KEPT_FORMER_VERSION;
		}
		if (now == null) {
			return I18NConstants.KEPT_NOT_READ;
		}
		BankForm form = BankForm.of(now);
		return form.type() != BankForms.type(part) || !BankProblems.of(now).isEmpty() || !FormChecks.problems(form).isEmpty() ? I18NConstants.KEPT_NOT_READ
			: BankImport.keptBecause(document, now);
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
		int compared = 0;
		int changed = 0;
		int kept = 0;
		int hidden = 0;
		List<TLObject> changes = new ArrayList<>();
		for (TLObject document : documents) {
			if (compared == MAX_COMPARED || System.currentTimeMillis() > end) {
				break;
			}
			compared++;
			Reading reading = reading(document, parser, reader);
			if (reading.isSame()) {
				continue;
			}
			ResKey reason = keptBecause(document, reading.now());
			if (reason == null) {
				changed++;
			} else {
				kept++;
			}
			if (ModelAccessRights.getInstance().isAllowed(TLContext.currentUser(), document, SimpleBoundCommandGroup.READ)) {
				changes.addAll(changes(document, parser, reason == null ? I18NConstants.CHANGE_FOLLOWS : reason));
			} else {
				hidden++;
			}
		}
		// What is in use now, or what was before this one.
		TLObject former = others.stream().filter(other -> Parsers.isIn(other, Parsers.ACTIVE)).findFirst().orElse(others.get(0));
		return new Extent(text(parser, former, documents.size(), compared, changed, kept, hidden), changes);
	}

	private static Reading reading(TLObject document, TLObject parser, BiFunction<TLObject, BinaryData, ParseResult> reader) {
		BinaryData file = BankImport.file(document);
		try {
			ParseResult now = file == null ? null : reader.apply(document, file);
			if (now != null && now.documentType().equals(parser.tValueByName(Parsers.DOCUMENT_TYPE))) {
				return new Reading(before(document, parser), now);
			}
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

	private static ResKey text(TLObject parser, TLObject replaced, int documents, int compared, int changed, int kept, int hidden) {
		WrittenParser now = Parsers.toParser(parser);
		WrittenParser before = Parsers.toParser(replaced);
		List<ResKey> result = new ArrayList<>();
		if (now.kind() != null && now.kind() == before.kind()) {
			Set<String> entries = ParserCorrection.differences(before, now);
			if (!entries.isEmpty()) {
				result.add(I18NConstants.REPLACES_ENTRIES__FIELDS.fill(BankProblems.fields(entries)));
			}
		}
		if (documents == 0) {
			result.add(I18NConstants.REPLACES_NOTHING);
			return BankProblems.sentences(result);
		}
		result.add(compared == documents ? I18NConstants.REPLACES_READ__DOCUMENTS.fill(documents) : I18NConstants.REPLACES_READ__DOCUMENTS_COMPARED.fill(documents, compared));
		result.add(I18NConstants.REPLACES_CHANGED__DOCUMENTS.fill(changed));
		if (kept > 0) {
			result.add(I18NConstants.REPLACES_KEPT__DOCUMENTS.fill(kept));
		}
		if (hidden > 0) {
			result.add(I18NConstants.REPLACES_HIDDEN__DOCUMENTS.fill(hidden));
		}
		if (compared < documents) {
			result.add(I18NConstants.REPLACES_NOT_COMPARED__DOCUMENTS.fill(documents - compared));
		}
		return BankProblems.sentences(result);
	}

}
