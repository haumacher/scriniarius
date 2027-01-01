/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.search.BranchParam;
import com.top_logic.knowledge.search.RangeParam;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.bank.parser.BankDocuments;
import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.ParserCorrection;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Draft;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.ParserScripts;
import de.haumacher.scriniarius.bank.parser.PrintedTexts;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.filing.TypeQueries;

/**
 * The parsers a language model has written (<code>scriniarius:Parser</code>), and reading with them.
 *
 * <p>
 * Only an active one is used. An administrator has released it, so it comes before a shipped one that fits the same document,
 * also before one an update brings later: whether that one is better, the administrator decides by switching the written one off
 * ({@link #shippedFor(TLObject)}). Where the checks of the one fail and those of the other pass, the other is taken.
 * </p>
 *
 * <p>
 * What a written parser reads is booked by itself only if the document looks like one a person has confirmed: it is of a kind somebody has
 * seen ({@link #kinds(ParseResult)}), and each of its texts besides the values is in a confirmed document of this parser
 * ({@link PrintedTexts}). Otherwise it waits until an administrator confirms it, and is known from then on. The texts are kept at the confirmed
 * document, so they have its rights and go with it, and nothing of it is at the parser.
 * </p>
 */
public final class Parsers {

	static final String TYPE = "scriniarius:Parser";

	static final String DOCUMENT_TYPE = "documentType";

	static final String KIND = "kind";

	static final String STATE = "state";

	static final String SIGNATURE = "signature";

	static final String SCRIPT = "script";

	static final String CHECKS = "checks";

	static final String LEFT_OUT = "leftOut";

	static final String RELEASED_KINDS = "releasedKinds";

	static final String SAMPLE = "sample";

	static final String REPLACES = "replaces";

	static final String REQUESTED_BY = "requestedBy";

	static final String REQUESTED_AT = "requestedAt";

	static final String RELEASED_BY = "releasedBy";

	static final String RELEASED_AT = "releasedAt";

	/** Of a document: the parsers somebody has confirmed it for. */
	private static final String CONFIRMATIONS = "parserConfirmations";

	private static final String CONFIRMATION = "ParserConfirmation";

	/** Of a confirmation. */
	private static final String PARSER = "parser";

	/** Of a confirmation: the texts of its document, one in each line. Empty as long as they were not read yet. */
	private static final String TEXTS = "texts";

	static final String DRAFT = "draft";

	static final String ACTIVE = "active";

	static final String OFF = "off";

	/** The check that keeps a document of a kind that is not released from being booked. */
	static final String KIND_CHECK = "application: kind of document is released";

	/** How many documents of banks are looked at for those a new parser must not fit, the newest ones. */
	private static final int REGRESSION_LIMIT = 300;

	/** How many of them are tried for each parser that has read them. */
	private static final int REGRESSION_PER_TYPE = 3;

	private Parsers() {
		// Static utility.
	}

	// Reading

	/** What the file of the document states, <code>null</code> if no shipped and no active parser fits it. */
	static ParseResult read(TLObject document, BinaryData file) {
		return read(document, file, active(), Parsers::confirmedTexts, Parsers::releasedKinds);
	}

	/** What is read with a parser that is not in use, as if it was. The answer needs all parsers, and is for several documents. */
	static BiFunction<TLObject, BinaryData, ParseResult> reader(TLObject parser) {
		TLObject sample = (TLObject) parser.tValueByName(SAMPLE);
		Set<String> known = new HashSet<>(confirmedTexts(parser));
		Set<String> kinds = new HashSet<>(releasedKinds(parser));
		Set<TLObject> off = new HashSet<>(chain(parser));
		chain(parser).stream().filter(other -> other != parser).forEach(other -> {
			takenOver(parser, other).values().forEach(known::addAll);
			kinds.addAll(sameKinds(parser, other));
		});
		if (sample != null) {
			off.addAll(of(sample));
		}
		BinaryData file = sample == null || isReleased(parser) ? null : BankImport.file(sample);
		if (file != null) {
			PrintedTexts texts = texts(parser, sample);
			known.addAll(texts == null ? Set.of() : texts.all(known));
			ParseResult result = ParserDrafter.read(toParser(parser), file, FormChecks::ofParser).result();
			kinds.addAll(result == null ? List.of() : kinds(result));
		}
		List<TLObject> parsers = Stream.concat(Stream.of(parser), active().stream().filter(other -> !off.contains(other))).toList();
		return (document, content) -> read(document, content, parsers, written -> written == parser ? known : confirmedTexts(written),
			written -> written == parser ? kinds : releasedKinds(written));
	}

	private static ParseResult read(TLObject document, BinaryData file, List<TLObject> active, Function<TLObject, Set<String>> confirmedTexts,
			Function<TLObject, Set<String>> releasedKinds) {
		return BankDocuments.read(file, active.stream().map(Parsers::toParser).toList(), new BankDocuments.Review() {
			@Override
			public Collection<String> persons() {
				return names(document);
			}

			@Override
			public Set<String> known(ParseResult result) {
				TLObject written = writer(active, result);
				return written == null ? Set.of() : confirmedTexts.apply(written);
			}

			@Override
			public ParseResult review(ParseResult result, List<String> unknown) {
				TLObject written = writer(active, result);
				List<CheckResult> checks = new ArrayList<>();
				if (written != null && !releasedKinds.apply(written).containsAll(kinds(result))) {
					// Shown to nobody: BankProblems has a text for it.
					checks.add(new CheckResult(KIND_CHECK, false, "This kind of document was not released."));
				}
				if (!unknown.isEmpty() && result.allChecksPassed()) {
					checks.add(new CheckResult(BankDocuments.UNKNOWN_TEXTS, false, PrintedTexts.together(unknown)));
				}
				return result.withChecks(checks);
			}
		}, "document " + document.tIdLocal());
	}

	/** Whether the beginning of the file says that one of the parsers in use may fit it. */
	static boolean mayBe(BinaryData file) {
		return BankDocuments.mayBe(file, active().stream().map(Parsers::toParser).toList());
	}

	/** The one of the parsers that has read the document, <code>null</code> if a shipped one has. */
	private static TLObject writer(List<TLObject> parsers, ParseResult result) {
		return parsers.stream().filter(parser -> result.documentType().equals(parser.tValueByName(DOCUMENT_TYPE))
			&& toParser(parser).version().equals(result.parserVersion())).findFirst().orElse(null);
	}

	/**
	 * What is released together: the kind of the document, and for lines that no balances prove whether money comes in
	 * (<code>+</code>) or goes out (<code>-</code>). A parser that was seen to read the one may take the other for it.
	 */
	static Set<String> kinds(ParseResult result) {
		String kind = result.kind().scriptName();
		if (!BankDescription.isAccount(result.kind()) || result.openingBalance() != null && result.closingBalance() != null) {
			return Set.of(kind);
		}
		Set<String> kinds = new TreeSet<>();
		for (BankLine line : BankLine.of(result)) {
			kinds.add(kind + (line.amount() < 0 ? "-" : "+"));
		}
		return kinds;
	}

	static Set<String> releasedKinds(TLObject parser) {
		String stored = (String) parser.tValueByName(RELEASED_KINDS);
		return stored == null ? Set.of() : Set.of(stored.split(","));
	}

	/** Releases what the parser reads in the document, besides what is released already. */
	static void releaseKinds(TLObject parser, ParseResult result) {
		Set<String> kinds = new TreeSet<>(releasedKinds(parser));
		kinds.addAll(kinds(result));
		BankRecords.update(parser, RELEASED_KINDS, String.join(",", kinds));
	}

	/**
	 * The active parser that reads the document, if nothing but the confirmation of a person is missing: the document is of a kind that is
	 * not released yet, or has texts no confirmed one has. <code>null</code> if that is not so. What is booked may still be what a former one has read.
	 */
	static TLObject unreleased(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (part == null || !BankProblems.isUnconfirmed((String) part.tValueByName("problem"))) {
			return null;
		}
		Object type = part.tValueByName(DOCUMENT_TYPE);
		return active().stream().filter(parser -> types(parser).contains(type)).findFirst().orElse(null);
	}

	/**
	 * What the shipped parser reads that fits the document the parser was written for, too. <code>null</code> if there is none, or
	 * if the document is gone.
	 */
	static ParseResult shippedFor(TLObject parser) {
		TLObject sample = (TLObject) parser.tValueByName(SAMPLE);
		BinaryData file = sample == null ? null : BankImport.file(sample);
		return file == null ? null : BankDocuments.read(file);
	}

	/** The type of the shipped parser that has read the document, <code>null</code> if none has. */
	static String shippedReader(TLObject document) {
		TLObject part = BankRecords.part(document);
		String type = part == null ? null : (String) part.tValueByName(DOCUMENT_TYPE);
		return type != null && isShipped(type) ? type : null;
	}

	// Confirmed documents

	/** All texts of the documents somebody has confirmed for the parser. */
	private static Set<String> confirmedTexts(TLObject parser) {
		return confirmations(parser).stream().map(confirmation -> (String) confirmation.tValueByName(TEXTS)).filter(Objects::nonNull).flatMap(String::lines)
			.collect(Collectors.toSet());
	}

	/**
	 * What was confirmed for another parser of the same {@link #chain(TLObject)} counts for this one as far as it is the same: the kinds unless it reads
	 * the amounts of the lines otherwise, which say what comes in and goes out, and of the texts those that are left when it reads the documents.
	 */
	static void takeOver(TLObject parser, TLObject former) {
		Set<String> kinds = new TreeSet<>(releasedKinds(parser));
		kinds.addAll(sameKinds(parser, former));
		BankRecords.update(parser, RELEASED_KINDS, kinds.isEmpty() ? null : String.join(",", kinds));
		takenOver(parser, former).forEach((document, texts) -> {
			Set<String> all = new LinkedHashSet<>(texts);
			// It may be confirmed for both.
			confirmations(parser).stream().filter(known -> known.tContainer() == document).map(known -> (String) known.tValueByName(TEXTS)).filter(Objects::nonNull)
				.flatMap(String::lines).forEach(all::add);
			confirm(parser, document, String.join("\n", all));
		});
	}

	/**
	 * The texts of the documents confirmed for the one parser that count for the other one. Nothing does if this one finds its rows otherwise: what was
	 * printed around them before may be in one of them now, where nobody would be asked about it.
	 */
	private static Map<TLObject, Set<String>> takenOver(TLObject parser, TLObject former) {
		Map<TLObject, Set<String>> result = new LinkedHashMap<>();
		WrittenParser written = toParser(parser);
		WrittenParser replaced = toParser(former);
		// One of a former version has no entries.
		if (written.kind() == null || replaced.kind() == null || ParserCorrection.differences(replaced, written).stream().anyMatch(FormReader.LISTS::contains)) {
			return result;
		}
		Set<String> known = confirmedTexts(former);
		for (TLObject document : confirmed(former)) {
			PrintedTexts texts = texts(parser, document);
			Set<String> same = texts == null ? Set.of() : texts.takenOver(texts(former, document), known);
			if (!same.isEmpty()) {
				result.put(document, same);
			}
		}
		return result;
	}

	/** The released kinds of a parser that hold for the one that replaces it. */
	private static Set<String> sameKinds(TLObject parser, TLObject former) {
		WrittenParser written = toParser(parser);
		WrittenParser replaced = toParser(former);
		return written.kind() != null && written.kind() == replaced.kind() && !ParserCorrection.differences(replaced, written).contains(FormReader.LINES + ".amount")
			? releasedKinds(former) : Set.of();
	}

	/** The documents somebody has confirmed for the parser. */
	static List<TLObject> confirmed(TLObject parser) {
		return confirmations(parser).stream().map(TLObject::tContainer).filter(Objects::nonNull).toList();
	}

	private static List<TLObject> confirmations(TLObject parser) {
		return referers(parser, CONFIRMATION, PARSER);
	}

	/**
	 * Takes the document for one that is what the parser says, so that another one with no other texts is booked without a question.
	 *
	 * @return Whether the parser reads it without a mistake. Otherwise nothing is confirmed.
	 */
	static boolean confirm(TLObject parser, TLObject document) {
		PrintedTexts texts = texts(parser, document);
		if (texts == null) {
			return false;
		}
		confirm(parser, document, String.join("\n", texts.all(confirmedTexts(parser))));
		return true;
	}

	private static void confirm(TLObject parser, TLObject document, String texts) {
		TLObject confirmation = confirmations(parser).stream().filter(known -> known.tContainer() == document).findFirst().orElse(null);
		if (confirmation == null) {
			confirmation = BankRecords.create(CONFIRMATION, document);
			confirmation.tUpdateByName(PARSER, parser);
			Set<Object> all = new LinkedHashSet<>(Payments.objects(document.tValueByName(CONFIRMATIONS)));
			all.add(confirmation);
			document.tUpdateByName(CONFIRMATIONS, all);
		}
		BankRecords.update(confirmation, TEXTS, texts);
	}

	/** What the document prints besides what the parser reads, <code>null</code> if it does not read it without a mistake. */
	private static PrintedTexts texts(TLObject parser, TLObject document) {
		BinaryData file = BankImport.file(document);
		return file == null ? null : BankDocuments.texts(file, toParser(parser), names(document));
	}

	/** The documents a parser of a former version has booked, as long as nobody has looked for their texts. */
	public static List<TLObject> withoutTexts() {
		return PersistencyLayer.getKnowledgeBase().search(queryResolved(TypeQueries.allOfType((TLClass) TLModelUtil.findType("scriniarius:" + CONFIRMATION)), TLObject.class)).stream()
			.filter(confirmation -> confirmation.tValid() && confirmation.tValueByName(TEXTS) == null).map(TLObject::tContainer).filter(Objects::nonNull).distinct().toList();
	}

	/** What {@link #storeTexts} is told about the document: the texts by the confirmations that have none. It needs no transaction. */
	public static Map<TLObject, String> readTexts(TLObject document) {
		Map<TLObject, String> result = new HashMap<>();
		for (TLObject confirmation : Payments.objects(document.tValueByName(CONFIRMATIONS))) {
			if (confirmation.tValueByName(TEXTS) == null) {
				TLObject parser = (TLObject) confirmation.tValueByName(PARSER);
				PrintedTexts texts = parser == null ? null : texts(parser, document);
				result.put(confirmation, texts == null ? null : String.join("\n", texts.all(confirmedTexts(parser))));
			}
		}
		return result;
	}

	/** Stores the texts of a document a parser of a former version has booked. One that has no text the others do not have is not kept. */
	public static void storeTexts(Map<TLObject, String> read) {
		read.forEach((confirmation, texts) -> {
			if (!confirmation.tValid()) {
				return;
			}
			if (texts == null || confirmedTexts((TLObject) confirmation.tValueByName(PARSER)).containsAll(texts.lines().toList())) {
				confirmation.tDelete();
			} else {
				confirmation.tUpdateByName(TEXTS, texts);
			}
		});
	}

	// Documents to read

	/** Changes when further documents may be read. */
	public static Object stamp() {
		return active().stream().map(TLObject::tIdLocal).collect(Collectors.toSet());
	}

	/**
	 * The documents of all areas a parser may read now, although none did when they were read: those for which nobody has
	 * decided that they need none, and those whose reading has failed. Both come from an index.
	 */
	public static Set<TLObject> unread() {
		Set<TLObject> result = new LinkedHashSet<>(ParserNeed.missing());
		result.addAll(referers(filingState("failed"), "Document", "filingState"));
		result.removeIf(document -> document.tValueByName("filingState") == filingState("pending")
			|| document.tValueByName("filingState") == filingState("reading"));
		return result;
	}

	/** Whether a parser reads the document, whatever its checks say. */
	public static boolean fits(TLObject document) {
		return BankImport.read(document) != null;
	}

	/** Has the document read again. */
	public static void queue(TLObject document) {
		// As scriniariusReadAgain, which also explains why the handler of the state does not do that.
		document.tUpdateByName("readStoredText", null);
		Object state = document.tValueByName("filingState");
		if (state != filingState("pending") && state != filingState("reading")) {
			document.tUpdateByName("queuedAt", new Date());
		}
		document.tUpdateByName("filingState", filingState("pending"));
	}

	/**
	 * Has the documents read again that are not booked and that the parser or one connected with it has read, or that it fits and a shipped one has read or one that
	 * nobody has confirmed them for.
	 */
	static void queueFailed(TLObject parser) {
		Set<Object> types = types(parser);
		WrittenParser written = toParser(parser);
		BankRecords.inState("failed").stream().map(TLObject::tContainer).filter(document -> document != null)
			.filter(document -> types.contains(BankRecords.part(document).tValueByName(DOCUMENT_TYPE)) || (shippedReader(document) != null || unreleased(document) != null) && fits(document, written))
			.forEach(Parsers::queue);
	}

	private static boolean fits(TLObject document, WrittenParser parser) {
		BinaryData file = BankImport.file(document);
		return file != null && BankDocuments.fits(file, parser);
	}

	static TLObject filingState(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:FilingState#" + name);
	}

	// The stored parsers

	static List<TLObject> active() {
		return inState(ACTIVE);
	}

	/** All stored parsers. There are but a few: each was asked for and written for some minutes. */
	static List<TLObject> all() {
		return Stream.of(DRAFT, ACTIVE, OFF).flatMap(state -> inState(state).stream()).toList();
	}

	private static List<TLObject> inState(String name) {
		return referers(state(name), "Parser", STATE);
	}

	static TLObject state(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:ParserReleaseState#" + name);
	}

	static boolean isIn(TLObject parser, String state) {
		return parser.tValueByName(STATE) == state(state);
	}

	/** The parsers written for the document, the newest first. */
	static List<TLObject> of(TLObject document) {
		return referers(document, "Parser", SAMPLE).stream()
			.sorted((a, b) -> Long.compare(created(b), created(a))).toList();
	}

	private static long created(TLObject parser) {
		Date time = (Date) parser.tValueByName(REQUESTED_AT);
		return time == null ? 0 : time.getTime();
	}

	/** The parser that was written for the document and waits for its release, <code>null</code> if there is none. */
	static TLObject draftOf(TLObject document) {
		return of(document).stream().filter(parser -> isIn(parser, DRAFT)).findFirst().orElse(null);
	}

	static TLObject activeOf(TLObject document) {
		return of(document).stream().filter(parser -> isIn(parser, ACTIVE)).findFirst().orElse(null);
	}

	/** The parser that is switched off when this one is released, or was then. <code>null</code> if there is none. */
	static TLObject replaced(TLObject parser) {
		return (TLObject) parser.tValueByName(REPLACES);
	}

	/** The parser and those it replaces, one after the other. */
	static List<TLObject> withReplaced(TLObject parser) {
		Set<TLObject> result = new LinkedHashSet<>();
		for (TLObject next = parser; next != null && result.add(next); next = replaced(next)) {
			// The next one is taken.
		}
		return List.copyOf(result);
	}

	/**
	 * All parsers that are connected because one of them replaces another one, beginning with the given one. Only one of them is in use: each may be released
	 * again, and the documents any other one has read follow then. A draft that replaces one of them is not among them before it is released.
	 */
	static List<TLObject> chain(TLObject parser) {
		Set<TLObject> result = new LinkedHashSet<>(Set.of(parser));
		List<TLObject> open = new ArrayList<>(result);
		for (int n = 0; n < open.size(); n++) {
			Stream.concat(Stream.ofNullable(replaced(open.get(n))), replacing(open.get(n)).stream()).filter(other -> !isIn(other, DRAFT))
				.filter(result::add).forEach(open::add);
		}
		return open;
	}

	/** The parsers that replace the given one, also those that wait for their release. */
	static List<TLObject> replacing(TLObject parser) {
		return referers(parser, "Parser", REPLACES);
	}

	/** Whether the parser is or was in use. */
	static boolean isReleased(TLObject parser) {
		return parser.tValueByName(RELEASED_AT) != null;
	}

	/** The types a document has that was read by the parser or by another one of its {@link #chain(TLObject)}. */
	static Set<Object> types(TLObject parser) {
		return chain(parser).stream().map(each -> each.tValueByName(DOCUMENT_TYPE)).collect(Collectors.toSet());
	}

	private static List<TLObject> referers(TLObject target, String type, String reference) {
		TLReference part = (TLReference) ((TLClass) TLModelUtil.findType("scriniarius:" + type)).getPartOrFail(reference);
		return target.tReferers(part).stream().map(TLObject.class::cast).filter(TLObject::tValid).toList();
	}

	static WrittenParser toParser(TLObject parser) {
		return new WrittenParser((String) parser.tValueByName(DOCUMENT_TYPE), BankForms.documentKind(parser), (String) parser.tValueByName(SIGNATURE),
			(String) parser.tValueByName(SCRIPT));
	}

	/** The document types that are taken: by the shipped parsers and by the stored ones. */
	static Set<String> usedTypes() {
		Set<String> result = new HashSet<>(ParserScripts.documentTypes());
		all().forEach(parser -> result.add((String) parser.tValueByName(DOCUMENT_TYPE)));
		return result;
	}

	static boolean isShipped(String documentType) {
		return ParserScripts.documentTypes().contains(documentType);
	}

	/** Whether the current user decides on the parsers. The access rules say who that is. */
	static boolean isKeeper() {
		Person user = TLContext.currentUser();
		return user != null && ModelAccessRights.getInstance().isAllowedCreate(user, (TLClass) TLModelUtil.findType(TYPE), (TLObject) null);
	}

	/** The names a parser written for the document must not have in it: of the persons of the archive, and of its recipient. */
	static Collection<String> names(TLObject document) {
		return names(persons(), document);
	}

	private static Collection<String> names(List<String> persons, TLObject document) {
		List<String> result = new ArrayList<>(persons);
		if (document.tValueByName("recipient") instanceof String recipient) {
			result.add(recipient);
		}
		return result;
	}

	private static List<String> persons() {
		List<String> result = new ArrayList<>();
		// As many as there are accounts and entered persons.
		for (TLObject person : PersistencyLayer.getKnowledgeBase()
			.search(queryResolved(TypeQueries.allOfType((TLClass) TLModelUtil.findType("Contacts:PersonContact")), TLObject.class))) {
			if (person.tValid()) {
				result.add(MetaLabelProvider.INSTANCE.getLabel(person));
			}
		}
		return result;
	}

	/** The types of the parsers a new one for the document replaces: those written for it, and the shipped one that has read it. */
	static Set<Object> typesFor(TLObject sample) {
		Set<Object> own = of(sample).stream().map(former -> former.tValueByName(DOCUMENT_TYPE)).collect(Collectors.toCollection(HashSet::new));
		own.add(shippedReader(sample));
		return own;
	}

	/**
	 * The type of a document of another parser that this one would book, too, <code>null</code> if there is none. One that has texts the
	 * sample does not have would not be booked: the parser for a sale may have the signature of the one for a purchase.
	 *
	 * <p>
	 * Of the newest {@value #REGRESSION_LIMIT} documents of banks, {@value #REGRESSION_PER_TYPE} are tried for each other
	 * parser. The documents a parser for the same sample has read are left out, and those of the shipped one that has read the
	 * sample: this one is to replace it, as the given one. So are those that wait for a confirmation, as nobody knows yet whose they are.
	 * </p>
	 *
	 * @param isTried
	 *        The documents the answer may depend on. What is told to somebody must not say anything of a document they may not see.
	 */
	static String fitsOther(WrittenParser parser, TLObject sample, TLObject replaced, Predicate<TLObject> isTried) {
		Set<Object> own = typesFor(sample);
		if (replaced != null) {
			own.addAll(types(replaced));
		}
		own.add(parser.documentType());
		List<String> persons = persons();
		BinaryData ownFile = BankImport.file(sample);
		PrintedTexts known = ownFile == null ? null : BankDocuments.texts(ownFile, parser, names(persons, sample));
		if (known == null) {
			// It does not read its own document, and is not used.
			return null;
		}
		TLClass documents = (TLClass) TLModelUtil.findType("scriniarius:BankDocument");
		Map<String, Integer> tried = new HashMap<>();
		for (TLObject part : PersistencyLayer.getKnowledgeBase().search(
			queryResolved(BranchParam.single, RangeParam.head, NO_QUERY_PARAMETERS, TypeQueries.allOfType(documents),
				orderDesc(TypeQueries.createRevision(documents)), TLObject.class),
			revisionArgs().setStopRow(REGRESSION_LIMIT))) {
			String type = part.tValid() ? (String) part.tValueByName(DOCUMENT_TYPE) : null;
			if (type == null || own.contains(type) || part.tContainer() == null || !isTried.test(part.tContainer()) || tried.merge(type, Integer.valueOf(1), Integer::sum).intValue() > REGRESSION_PER_TYPE) {
				continue;
			}
			TLObject document = part.tContainer();
			BinaryData file = document == sample || BankProblems.isUnconfirmed((String) part.tValueByName("problem")) ? null : BankImport.file(document);
			if (file != null && BankDocuments.isLike(file, parser, names(persons, document), known)) {
				return type;
			}
		}
		return null;
	}

	/**
	 * Runs the parser on the document it was written for, and checks that it may be used.
	 *
	 * @return What it reads.
	 * @throws TopLogicException
	 *         If it may not. The message names nothing of the document.
	 */
	static ParseResult checkRelease(TLObject parser) {
		TLObject sample = (TLObject) parser.tValueByName(SAMPLE);
		BinaryData file = sample == null ? null : BankImport.file(sample);
		if (file == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_SAMPLE);
		}
		WrittenParser written = toParser(parser);
		Trial trial;
		try {
			trial = ParserDrafter.run(written, file, names(sample), FormChecks::ofParser);
		} catch (DraftException ex) {
			throw new TopLogicException(I18NConstants.ERROR_PARSER_NOT_PASSED);
		}
		if (!trial.isPassed()) {
			ResKey reasons = BankProblems.withoutValues(trial.reasons());
			throw new TopLogicException(reasons == null ? I18NConstants.ERROR_PARSER_NOT_PASSED : I18NConstants.ERROR_PARSER_NOT_PASSED__REASONS.fill(reasons));
		}
		TLObject replaced = replaced(parser);
		TLObject successor = replaced == null ? null : active().stream().filter(active -> active != parser && active != replaced && withReplaced(active).contains(replaced)).findFirst().orElse(null);
		if (successor != null) {
			throw new TopLogicException(I18NConstants.ERROR_PARSER_REPLACED__TYPE.fill(successor.tValueByName(DOCUMENT_TYPE)));
		}
		String other = fitsOther(written, sample, replaced, document -> true);
		if (other != null) {
			throw new TopLogicException(I18NConstants.ERROR_PARSER_FITS_OTHER__TYPE.fill(other));
		}
		return trial.result();
	}

	/**
	 * Stores a parser that was written for the document, in place of a former draft for it.
	 *
	 * @param replaced
	 *        The parser that is switched off when this one is released, <code>null</code> for none.
	 */
	static TLObject store(TLObject document, Draft draft, TLObject replaced, ParseResult result, Person requestedBy, Date requestedAt) {
		of(document).stream().filter(former -> isIn(former, DRAFT)).forEach(TLObject::tDelete);
		WrittenParser written = draft.parser();
		TLObject parser = BankRecords.create("Parser", null);
		parser.tUpdateByName(DOCUMENT_TYPE, written.documentType());
		parser.tUpdateByName(KIND, written.kind() == null ? null : BankForms.constant(written.kind()));
		parser.tUpdateByName(SIGNATURE, written.signature());
		parser.tUpdateByName(SCRIPT, written.script());
		// Their messages quote the document.
		parser.tUpdateByName(CHECKS, result.checks().stream().map(CheckResult::name).distinct().collect(Collectors.joining("\n")));
		parser.tUpdateByName(LEFT_OUT, draft.leftOut().isEmpty() ? null : String.join("\n", draft.leftOut()));
		parser.tUpdateByName(SAMPLE, document);
		parser.tUpdateByName(REPLACES, replaced);
		parser.tUpdateByName(REQUESTED_BY, requestedBy == null ? null : MetaLabelProvider.INSTANCE.getLabel(requestedBy));
		parser.tUpdateByName(REQUESTED_AT, requestedAt);
		parser.tUpdateByName(STATE, state(DRAFT));
		return parser;
	}

	/** The reason in the language of the user. */
	static String text(ResKey reason) {
		return reason == null ? null : Resources.getInstance().getString(reason);
	}

}
