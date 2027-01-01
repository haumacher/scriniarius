/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.ParserCorrection;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.bank.parser.result.DocumentTitle;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * What becomes of the documents a parser has read that is replaced by a corrected one or one that was written anew.
 *
 * <p>
 * They are not queued for the filing, which would replace what a person has changed about them. Once the new parser is released, each is read by
 * both in the background ({@link #read(TLObject)}), and only where the new one says something else, it is booked again
 * ({@link #store(TLObject, Reading)}). A document stays as it is if the new parser does not read it, or if an assignment of a person would be
 * lost. Which ones are left follows from the parser that is stored at them, so this goes on after a start.
 * </p>
 */
public final class ParserReplacement {

	/** How many documents are read for the page of a parser that is not released yet, the newest ones. */
	private static final int MAX_COMPARED = 20;

	/** How long that may take, in milliseconds. */
	private static final long MAX_TIME = 5_000;

	/** The title the parser gave. It is shown as long as nobody has written another one. */
	private static final String READ_TITLE = "readTitle";

	/**
	 * What a document says by both parsers.
	 *
	 * @param before
	 *        <code>null</code> if the former one cannot read it any more.
	 */
	public record Reading(ParseResult before, ParseResult now) {

		private boolean isSame() {
			return before != null && BankForm.of(before).isSame(BankForm.of(now)) && BankDescription.of(before).equals(BankDescription.of(now));
		}
	}

	/**
	 * What the release of a parser changes.
	 *
	 * @param documents
	 *        How many documents the former one has read.
	 * @param compared
	 *        How many of them were read with the new one.
	 * @param changed
	 *        How many of these get other values.
	 * @param kept
	 *        How many of these stay as they are though the new one reads them otherwise or not at all.
	 */
	record Extent(int documents, int compared, int changed, int kept) {
		// Pure data.
	}

	private ParserReplacement() {
		// Static utility.
	}

	/** The documents the parsers have read that the given one replaces, without those that are not booked: they are queued. */
	private static List<TLObject> documents(TLObject parser) {
		// Somebody may have switched one on again.
		boolean isReleased = Parsers.isIn(parser, Parsers.ACTIVE);
		List<Object> types = Parsers.withReplaced(parser).stream().skip(1).filter(former -> !isReleased || !Parsers.isIn(former, Parsers.ACTIVE))
			.map(former -> former.tValueByName(Parsers.DOCUMENT_TYPE)).toList();
		return types.isEmpty() ? List.of()
			: BankRecords.readBy(types).stream().filter(part -> !isFailed(part)).map(TLObject::tContainer).filter(Objects::nonNull).toList();
	}

	private static boolean isFailed(TLObject part) {
		return part.tValueByName(Payments.STATE) == BankRecords.state("failed");
	}

	/** Whether what is booked from the document follows by itself when the parser is released. */
	static boolean isToFollow(TLObject document, TLObject parser) {
		TLObject part = BankRecords.part(document);
		return part != null && !isFailed(part) && Parsers.withReplaced(parser).stream().skip(1)
			.anyMatch(replaced -> replaced.tValueByName(Parsers.DOCUMENT_TYPE).equals(part.tValueByName(Parsers.DOCUMENT_TYPE)));
	}

	/** Changes when further documents may have to be read again. */
	public static Object stamp() {
		return replacing().stream().map(parser -> List.of(parser.tIdLocal(), Parsers.confirmed(parser).size(), Parsers.releasedKinds(parser),
			Parsers.withReplaced(parser).stream().map(former -> Parsers.isIn(former, Parsers.ACTIVE)).toList())).toList();
	}

	private static List<TLObject> replacing() {
		return Parsers.active().stream().filter(parser -> Parsers.replaced(parser) != null).toList();
	}

	/** The documents that were read by a parser another one has replaced. */
	public static Collection<TLObject> outdated() {
		return replacing().stream().flatMap(parser -> documents(parser).stream()).distinct().toList();
	}

	/** Reads the document by its parser and by the one that replaces that one, <code>null</code> if this one does not read it. It needs no transaction. */
	public static Reading read(TLObject document) {
		TLObject part = BankRecords.part(document);
		ParseResult now = part == null ? null : BankImport.read(document);
		if (now == null) {
			return null;
		}
		TLObject parser = Parsers.active().stream().filter(active -> now.documentType().equals(active.tValueByName(Parsers.DOCUMENT_TYPE))).findFirst().orElse(null);
		if (parser == null || !isToFollow(document, parser)) {
			return null;
		}
		return new Reading(before(document, parser), now);
	}

	/** What the parser says that has read the document and that the given one replaces. */
	private static ParseResult before(TLObject document, TLObject parser) {
		Object type = BankRecords.part(document).tValueByName(Parsers.DOCUMENT_TYPE);
		TLObject former = Parsers.withReplaced(parser).stream().filter(replaced -> type.equals(replaced.tValueByName(Parsers.DOCUMENT_TYPE))).findFirst().orElseThrow();
		return ParserDrafter.read(Parsers.toParser(former), BankImport.file(document), FormChecks::ofParser).result();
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
			return false;
		}
		if (isKept(document, reading.now())) {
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

	/** Whether the document stays as it was read before. */
	private static boolean isKept(TLObject document, ParseResult now) {
		TLObject part = BankRecords.part(document);
		BankForm form = BankForm.of(now);
		return !BankForms.isFilled(part) || form.type() != BankForms.type(part) || !BankProblems.of(now).isEmpty() || !FormChecks.problems(form).isEmpty()
			|| BankImport.losesDecision(document, now);
	}

	/** What the release of the parser changes, <code>null</code> if it replaces none. It reads the files of some documents and stores nothing. */
	static Extent extent(TLObject parser) {
		TLObject replaced = Parsers.replaced(parser);
		if (replaced == null) {
			return null;
		}
		List<TLObject> documents = documents(parser);
		BiFunction<TLObject, BinaryData, ParseResult> reader = Parsers.reader(parser);
		long end = System.currentTimeMillis() + MAX_TIME;
		int compared = 0;
		int changed = 0;
		int kept = 0;
		for (TLObject document : documents) {
			if (compared == MAX_COMPARED || System.currentTimeMillis() > end) {
				break;
			}
			compared++;
			BinaryData file = BankImport.file(document);
			ParseResult now = null;
			ParseResult before = null;
			try {
				if (file != null) {
					now = reader.apply(document, file);
					before = before(document, parser);
				}
			} catch (DraftException ex) {
				// It is not read.
			}
			if (now == null || !now.documentType().equals(parser.tValueByName(Parsers.DOCUMENT_TYPE))) {
				kept++;
			} else if (!new Reading(before, now).isSame()) {
				if (isKept(document, now)) {
					kept++;
				} else {
					changed++;
				}
			}
		}
		return new Extent(documents.size(), compared, changed, kept);
	}

	/** What an administrator is told before the release, <code>null</code> if the parser replaces none. */
	static ResKey description(TLObject parser) {
		Extent extent = extent(parser);
		if (extent == null) {
			return null;
		}
		WrittenParser now = Parsers.toParser(parser);
		WrittenParser before = Parsers.toParser(Parsers.replaced(parser));
		List<ResKey> result = new ArrayList<>();
		if (now.kind() != null && now.kind() == before.kind()) {
			Set<String> entries = ParserCorrection.differences(before, now);
			if (!entries.isEmpty()) {
				result.add(I18NConstants.REPLACES_ENTRIES__FIELDS.fill(BankProblems.fields(entries)));
			}
		}
		if (extent.documents() == 0) {
			result.add(I18NConstants.REPLACES_NOTHING);
		} else {
			result.add(extent.compared() == extent.documents() ? I18NConstants.REPLACES_READ__DOCUMENTS.fill(extent.documents())
				: I18NConstants.REPLACES_READ__DOCUMENTS_COMPARED.fill(extent.documents(), extent.compared()));
			result.add(I18NConstants.REPLACES_CHANGED__DOCUMENTS.fill(extent.changed()));
			if (extent.kept() > 0) {
				result.add(I18NConstants.REPLACES_KEPT__DOCUMENTS.fill(extent.kept()));
			}
		}
		return BankProblems.sentences(result);
	}

}
