/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.TLContext;

import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.FormFiller;
import de.haumacher.scriniarius.bank.parser.FormFiller.Filled;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Draft;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.filing.FilingFunctions;

/**
 * Requests for a parser, each stored at the document it is for (<code>Document#parserRequest</code>). One may also be for the form of this document alone, which the
 * language model fills in itself ({@link FilledForms}).
 *
 * <p>
 * The state of the requests is the queue of the service that works on them
 * ({@link de.haumacher.scriniarius.filing.ParserService}); there is no other list. A request goes when a parser reads the
 * document.
 * </p>
 */
public final class ParserRequests {

	static final String PARSER_REQUEST = "parserRequest";

	static final String REQUESTED_BY = "requestedBy";

	static final String REQUESTED_AT = "requestedAt";

	static final String PDF = "application/pdf";

	private static final String STATE = "state";

	private static final String KIND = "kind";

	private static final String ROUND = "round";

	private static final String SHOWN = "shown";

	private static final String RESTARTED = "restarted";

	private static final String REMARK = "remark";

	/** Whether the form is to be filled in, without a parser. */
	private static final String FOR_FORM = "forForm";

	private static final String PROBLEM = "problem";

	private static final String WAITING = "waiting";

	private static final String WRITING = "writing";

	private static final String WRITTEN = "written";

	private static final String FAILED = "failed";

	private static final String PARSER_STATE = "parserState";

	private static final String ROUNDS = "rounds";

	static final String TRIALS = "trials";

	/**
	 * What is to be done for a request.
	 *
	 * @param document
	 *        The document.
	 * @param file
	 *        Its file, loaded: the work takes longer than a session.
	 * @param version
	 *        Tells whether the document has another file meanwhile.
	 * @param account
	 *        The account that has asked for it, <code>null</code> if there is none any more that may see the document.
	 * @param order
	 *        What the author gets.
	 * @param form
	 *        The form to be filled in, <code>null</code> if a parser is to be written.
	 * @param calls
	 *        How often the language model was asked for this form already.
	 */
	public record Work(TLObject document, BinaryData file, Object version, Person account, ParserDrafter.Order order, FormFiller.Order form, int calls) {

		/** The same with the documents of the area that look like this one. This opens some files. */
		public Work withSimilar() {
			return new Work(document, file, version, account,
				new ParserDrafter.Order(order.names(), order.usedTypes(), order.former(), order.remark(), ParserSamples.similar(document, file)), form, calls);
		}
	}

	/**
	 * What a parser does with a document it was not written for.
	 *
	 * @param problem
	 *        Why it cannot be booked, in the form {@link BankProblems#stored(List)} gives. <code>null</code> if it can.
	 */
	public record Tried(TLObject document, String problem) {
		// Pure data.
	}

	private ParserRequests() {
		// Static utility.
	}

	/** The request for the document, <code>null</code> if there is none. */
	static TLObject of(TLObject document) {
		return (TLObject) document.tValueByName(PARSER_REQUEST);
	}

	static boolean isRunning(TLObject request) {
		return isIn(request, WAITING) || isIn(request, WRITING);
	}

	/** Whether the language model is to fill in the form of the document itself. */
	static boolean isForForm(TLObject request) {
		return request != null && Boolean.TRUE.equals(request.tValueByName(FOR_FORM));
	}

	static boolean isWriting(TLObject request) {
		return isIn(request, WRITING);
	}

	static boolean isFailed(TLObject request) {
		return isIn(request, FAILED);
	}

	private static boolean isIn(TLObject request, String state) {
		return request != null && request.tValueByName(STATE) == state(state);
	}

	private static TLObject state(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:ParserRequestState#" + name);
	}

	/** Why no parser can be written for the document, <code>null</code> if one can. Reads no file. */
	static ResKey refusal(TLObject document) {
		BinaryData file = BankImport.file(document);
		if (file == null) {
			return I18NConstants.REFUSED_NO_FILE;
		}
		boolean pdf = PDF.equals(file.getContentType());
		if (!pdf && !ParserNeed.isTable(file) && !String.valueOf(file.getContentType()).startsWith("text/plain")) {
			return I18NConstants.REFUSED_FORMAT;
		}
		if (pdf && hasNoText(document)) {
			return I18NConstants.REFUSED_SCAN;
		}
		ResKey busy = busy(document);
		if (busy != null) {
			return busy;
		}
		boolean isKeeper = Parsers.isKeeper();
		if (!isKeeper && Parsers.draftOf(document) != null) {
			return I18NConstants.REFUSED_WRITTEN;
		}
		// An administrator may have a better one written, also in place of a shipped one. What nobody has confirmed may be something else.
		if (isRead(document) && Parsers.unreleased(document) == null && !(isKeeper && (Parsers.activeOf(document) != null || Parsers.shippedReader(document) != null))) {
			return I18NConstants.REFUSED_READ;
		}
		return FilingFunctions.hasModel() ? null : I18NConstants.REFUSED_NO_MODEL;
	}

	/** Whether the PDF has no text of its own. That of a new file is taken in a moment; if it has none, the request will tell. */
	static boolean hasNoText(TLObject document) {
		Object state = document.tValueByName("textState");
		return document.tValueByName("fileText") == null && state != TLModelUtil.resolveQualifiedName("scriniarius:TextState#pending")
			&& state != TLModelUtil.resolveQualifiedName("scriniarius:TextState#known");
	}

	/** Why nothing can be asked for now, <code>null</code> if it can: the document is being read, or the language model is at work for it. */
	static ResKey busy(TLObject document) {
		Object filing = document.tValueByName("filingState");
		if (filing == Parsers.filingState("pending") || filing == Parsers.filingState("reading")) {
			return I18NConstants.REFUSED_QUEUED;
		}
		TLObject request = of(document);
		return !isRunning(request) ? null : isForForm(request) ? I18NConstants.REFUSED_FILLING : I18NConstants.REFUSED_RUNNING;
	}

	/** Whether a parser reads the file the document has. */
	static boolean isRead(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part != null && document.tValueByName(PARSER_STATE) == null && !FilledForms.isFilledIn(part);
	}

	/** Asks for a parser. The commit starts the work. */
	static TLObject create(TLObject document, String remark) {
		TLObject request = create(document);
		request.tUpdateByName(REMARK, remark == null || remark.isBlank() ? null : remark.strip());
		if (!isRead(document)) {
			// Its page is the one of the open item. A document that is to get a better parser stays read.
			document.tUpdateByName(PARSER_STATE, TLModelUtil.resolveQualifiedName("scriniarius:ParserState#missing"));
		}
		return request;
	}

	/** Asks for the form of the document. The commit starts the work. */
	static TLObject createForForm(TLObject document) {
		TLObject request = create(document);
		request.tUpdateByName(FOR_FORM, Boolean.TRUE);
		return request;
	}

	private static TLObject create(TLObject document) {
		TLObject former = of(document);
		if (former != null) {
			document.tUpdateByName(PARSER_REQUEST, null);
			former.tDelete();
		}
		TLObject request = BankRecords.create("ParserRequest", document);
		request.tUpdateByName(STATE, state(WAITING));
		document.tUpdateByName(PARSER_REQUEST, request);
		return request;
	}

	/** A parser has read the document: it needs none any more, unless a better one is being written. */
	static void settle(TLObject document) {
		boolean wasMissing = document.tValueByName(PARSER_STATE) != null;
		BankRecords.update(document, PARSER_STATE, null);
		TLObject request = of(document);
		if (request != null && (isForForm(request) || wasMissing && isIn(request, WAITING) || !isRunning(request) && Parsers.draftOf(document) == null)) {
			remove(request);
		}
	}

	/** Nobody wants a parser for the document any more. */
	static void remove(TLObject request) {
		TLObject document = request.tContainer();
		if (document != null) {
			document.tUpdateByName(PARSER_REQUEST, null);
		}
		request.tDelete();
	}

	// For the service

	/** The requests that wait, the oldest first. */
	public static List<TLObject> waiting() {
		return inState(WAITING).stream().filter(request -> request.tContainer() != null)
			.sorted(Comparator.comparing((TLObject request) -> (Date) request.tValueByName(REQUESTED_AT), Comparator.nullsFirst(Comparator.naturalOrder()))
				.thenComparing(TLObject::tIdLocal)).toList();
	}

	/** The requests somebody works on. */
	public static List<TLObject> writing() {
		return inState(WRITING);
	}

	private static List<TLObject> inState(String name) {
		TLReference reference = (TLReference) ((TLClass) TLModelUtil.findType("scriniarius:ParserRequest")).getPartOrFail(STATE);
		return state(name).tReferers(reference).stream().map(TLObject.class::cast).filter(TLObject::tValid).toList();
	}

	/**
	 * The work on the request was cut off, by a stop of the application or by an error that could not even be stored. It is begun anew once:
	 * each time costs as much as the first one, and nobody has asked for that. For a form, the calls that are left are made: one that has begun counts, whatever became of it.
	 */
	public static void cutOff(TLObject request) {
		if (isForForm(request)) {
			if (calls(request) >= FormFiller.MAX_CALLS) {
				fail(request, I18NConstants.NO_FORM_CUT_OFF);
			} else {
				request.tUpdateByName(STATE, state(WAITING));
			}
			return;
		}
		if (Boolean.TRUE.equals(request.tValueByName(RESTARTED))) {
			fail(request, I18NConstants.NO_PARSER_CUT_OFF);
			return;
		}
		request.tUpdateByName(RESTARTED, Boolean.TRUE);
		restart(request);
	}

	/** How often the language model was asked for the form. Each call is stored before it is made. */
	private static int calls(TLObject request) {
		return request.tValueByName(ROUND) instanceof Number calls ? calls.intValue() : 0;
	}

	/** The document has another file than the work is about. A parser is begun anew. A form ends: nobody has asked to have this file sent. */
	public static void fileChanged(TLObject request) {
		if (isForForm(request)) {
			fail(request, I18NConstants.NO_FORM_FILE_CHANGED);
		} else {
			restart(request);
		}
	}

	/** Whether the document has got another file since somebody has asked for its form. */
	private static boolean isFileChanged(TLObject request, TLObject document) {
		return isForForm(request) && document.tValueByName("fileChanged") instanceof Date changed && request.tValueByName(REQUESTED_AT) instanceof Date asked && changed.after(asked);
	}

	private static void restart(TLObject request) {
		request.tUpdateByName(STATE, state(WAITING));
		request.tUpdateByName(ROUND, null);
		request.tUpdateByName(SHOWN, null);
		request.tUpdateByName(KIND, null);
		clear(request);
	}

	/** Removes what was tried: all of it quotes documents. */
	private static void clear(TLObject request) {
		for (String reference : List.of(ROUNDS, TRIALS)) {
			List<TLObject> parts = List.copyOf(Payments.objects(request.tValueByName(reference)));
			request.tUpdateByName(reference, List.of());
			parts.forEach(TLObject::tDelete);
		}
	}

	/**
	 * The document has gone to another area: what was tried with others of the former one stays behind, and so does what was tried with
	 * it for them. A parser that is being written is begun anew.
	 */
	public static void leaveArea(TLObject document) {
		TLObject request = of(document);
		if (request != null) {
			clear(request);
		}
		TLReference tried = (TLReference) TLModelUtil.findPart("scriniarius:ParserTrial#document");
		for (TLObject trial : List.copyOf(document.tReferers(tried))) {
			trial.tDelete();
		}
	}

	/**
	 * Marks the request as begun.
	 *
	 * @return <code>null</code> if there is nothing to do, since a parser reads the document meanwhile, or it has another file than its form was asked for.
	 */
	public static Work begin(TLObject request) {
		TLObject document = request.tContainer();
		if (isFileChanged(request, document)) {
			fileChanged(request);
			return null;
		}
		BinaryData file = BankImport.file(document);
		TLObject active = Parsers.activeOf(document);
		if (file != null && (active == null || isForForm(request)) && !isRead(document) && Parsers.read(document, file) != null) {
			remove(request);
			Parsers.queue(document);
			return null;
		}
		request.tUpdateByName(STATE, state(WRITING));
		Person account = (Person) request.tValueByName(REQUESTED_BY);
		if (account != null && !ModelAccessRights.getInstance().isAllowed(account, document, SimpleBoundCommandGroup.READ)) {
			account = null;
		}
		BinaryData loaded = file == null ? null : loaded(file);
		if (isForForm(request)) {
			return new Work(document, loaded, version(document, true), account, null, FilledForms.order(document, loaded), calls(request));
		}
		TLObject former = Parsers.draftOf(document) == null ? active : Parsers.draftOf(document);
		return new Work(document, loaded, version(document, false), account, new ParserDrafter.Order(Parsers.names(document),
			Parsers.usedTypes(), former == null ? null : Parsers.toParser(former), (String) request.tValueByName(REMARK), List.of()), null, 0);
	}

	/** @return <code>null</code> if the storage does not have the file. */
	static BinaryData loaded(BinaryData file) {
		try (InputStream in = file.getStream()) {
			return BinaryDataFactory.createBinaryData(in.readAllBytes(), file.getContentType(), file.getName());
		} catch (IOException ex) {
			return null;
		}
	}

	/** What the work depends on. The form says the same in each area. */
	private static Object version(TLObject document, boolean isForForm) {
		return Arrays.asList(document.tValueByName("fingerprint"), document.tValueByName("fileChanged"), isForForm ? null : document.tValueByName("area"));
	}

	/** Whether the result is still wanted. */
	public static boolean isWanted(TLObject request, Work work) {
		return request.tValid() && isWriting(request) && work.document().tValid() && request.tContainer() == work.document();
	}

	/** Whether the document has still the file the work is about, and is still in the same area. */
	public static boolean isUnchanged(Work work) {
		return work.version().equals(version(work.document(), work.form() != null));
	}

	/** Stores how far the work is. */
	public static void round(TLObject request, int round) {
		request.tUpdateByName(ROUND, Integer.valueOf(round));
	}

	/** Stores how many documents the language model is shown. */
	public static void shown(TLObject request, int documents) {
		request.tUpdateByName(SHOWN, Integer.valueOf(documents));
	}

	/** Stores what the document was taken for. */
	public static void kind(TLObject request, DocumentKind kind) {
		request.tUpdateByName(KIND, BankForms.constant(kind));
	}

	/** Stores what came out of a round, see {@link ParserDrafter.Progress#tried(int, WrittenParser, Collection, List)}. */
	public static void tried(TLObject request, int round, WrittenParser parser, Collection<String> leftOut, List<ResKey> reasons) {
		store(request, round, parser, leftOut.isEmpty() ? reasons : passed(leftOut));
	}

	/** Stores that the parser of a former round is taken after all, see {@link ParserDrafter.Progress#taken(int, WrittenParser, Collection)}. */
	public static void taken(TLObject request, int round, WrittenParser parser, Collection<String> leftOut) {
		store(request, round, parser, Stream.concat(Stream.of(I18NConstants.PARSER_TAKEN__ROUND.fill(Integer.valueOf(round))), passed(leftOut).stream()).toList());
	}

	private static void store(TLObject request, int round, WrittenParser parser, List<ResKey> reasons) {
		TLObject stored = BankRecords.create("ParserRound", request);
		stored.tUpdateByName("number", Integer.valueOf(round));
		stored.tUpdateByName(PROBLEM, BankProblems.stored(reasons));
		if (parser != null) {
			stored.tUpdateByName(Parsers.SIGNATURE, parser.signature());
			stored.tUpdateByName(Parsers.SCRIPT, parser.script());
		}
		BankRecords.append(request, ROUNDS, stored);
	}

	/** That a parser passes, and what has to be known about it. */
	private static List<ResKey> passed(Collection<String> leftOut) {
		List<ResKey> result = new ArrayList<>(List.of(I18NConstants.PARSER_PASSED));
		if (!leftOut.isEmpty()) {
			result.add(I18NConstants.PARSER_LEFT_OUT__FIELDS.fill(BankProblems.fields(leftOut)));
		}
		return result;
	}

	/** Why something the parser reads cannot be booked. */
	public static List<ParserDrafter.Problem> problems(ParseResult result) {
		return FormChecks.ofParser(result);
	}

	/**
	 * Runs the parser on the other documents of the area it fits. What comes out is for the person who releases it and changes nothing
	 * about the parser.
	 *
	 * @param check
	 *        Called before each document, to end this with an exception.
	 */
	public static List<Tried> tryOthers(Draft draft, Work work, Runnable check) {
		return ParserSamples.tryOthers(draft.parser(), work.document(), draft.shown(), check);
	}

	/**
	 * The other documents of the area, for the author of the parser.
	 *
	 * @param check
	 *        Called before each document, to end this with an exception.
	 */
	public static ParserDrafter.Archive archive(Work work, Runnable check) {
		return (parser, known) -> ParserSamples.tries(parser, work.document(), known, check);
	}

	/** Stores the form, which waits for a person, or why it is of no use. */
	public static void store(TLObject request, Work work, Filled filled) {
		List<ResKey> refused = FilledForms.propose(work.document(), work.form(), filled);
		if (refused.isEmpty()) {
			remove(request);
		} else {
			fail(request, refused);
		}
	}

	/** The type of a document of another parser that the one written for the document fits, too, <code>null</code> if there is none. */
	public static String fitsOther(WrittenParser parser, Work work) {
		return Parsers.fitsOther(parser, work.document(), Parsers.activeOf(work.document()), document -> true);
	}

	/** Stores the parser as a draft, with what it does with other documents. */
	public static void store(TLObject request, Work work, Draft draft, List<Tried> others) {
		Trial trial = ParserDrafter.run(draft.parser(), work.file(), work.order().names(), FormChecks::ofParser);
		Parsers.store(work.document(), draft, Parsers.activeOf(work.document()), trial.result(), (Person) request.tValueByName(REQUESTED_BY), (Date) request.tValueByName(REQUESTED_AT));
		// What the parser was told not to fit goes with the document, as all that was tried with others.
		Stream<Tried> excluded = draft.excluded().stream().map(sample -> new Tried((TLObject) sample.source(), BankProblems.stored(List.of(I18NConstants.PARSER_EXCLUDED))));
		written(request, Stream.concat(others.stream(), excluded).toList());
	}

	/** Stores a parser somebody has corrected, as a draft that was asked for and is written. */
	static TLObject store(TLObject document, Draft draft, TLObject replaced, ParseResult result, List<Tried> others) {
		TLObject former = of(document);
		if (former != null) {
			remove(former);
		}
		TLObject request = BankRecords.create("ParserRequest", document);
		document.tUpdateByName(PARSER_REQUEST, request);
		written(request, others);
		return Parsers.store(document, draft, replaced, result, TLContext.currentUser(), new Date());
	}

	private static void written(TLObject request, List<Tried> others) {
		TLObject area = (TLObject) request.tContainer().tValueByName("area");
		request.tUpdateByName(TRIALS, others.stream().filter(tried -> isIn(tried.document(), area)).map(tried -> {
			TLObject stored = BankRecords.create("ParserTrial", request);
			stored.tUpdateByName(BankRecords.DOCUMENT, tried.document());
			stored.tUpdateByName(PROBLEM, tried.problem());
			return stored;
		}).toList());
		request.tUpdateByName(STATE, state(WRITTEN));
	}

	/** Whether the document is still there and was not moved meanwhile. */
	private static boolean isIn(TLObject document, TLObject area) {
		return document.tValid() && document.tValueByName("area") == area;
	}

	/**
	 * Stores why there is no parser or no form.
	 *
	 * @param failure
	 *        <code>null</code> for an error of the application.
	 */
	public static void fail(TLObject request, DraftException failure) {
		if (isForForm(request)) {
			fail(request, switch (failure == null ? null : failure.getReason()) {
				case null -> I18NConstants.NO_FORM_ERROR;
				case UNREADABLE -> I18NConstants.NO_PARSER_UNREADABLE;
				case NO_TEXT -> I18NConstants.REFUSED_NOT_COPIED;
				case TOO_LONG -> I18NConstants.NO_PARSER_TOO_LONG;
				case NO_MODEL -> I18NConstants.NO_PARSER_MODEL;
				case NO_ANSWER -> I18NConstants.NO_PARSER_NO_ANSWER;
				case NO_KIND, OTHER_KIND, NOTHING_TO_BOOK -> I18NConstants.NO_FORM_OTHER_KIND;
				case NOT_PASSED -> I18NConstants.NO_FORM_NOT_PASSED;
			});
			return;
		}
		fail(request, switch (failure == null ? null : failure.getReason()) {
			case null -> I18NConstants.NO_PARSER_ERROR;
			case UNREADABLE -> I18NConstants.NO_PARSER_UNREADABLE;
			case NO_TEXT -> I18NConstants.REFUSED_SCAN;
			case TOO_LONG -> I18NConstants.NO_PARSER_TOO_LONG;
			case NO_MODEL -> I18NConstants.NO_PARSER_MODEL;
			case NO_ANSWER -> I18NConstants.NO_PARSER_NO_ANSWER;
			case NO_KIND -> I18NConstants.NO_PARSER_NO_KIND;
			case OTHER_KIND -> I18NConstants.NO_PARSER_OTHER_KIND;
			case NOTHING_TO_BOOK -> I18NConstants.NO_PARSER_NOTHING_TO_BOOK__KIND.fill(failure.getKind().label());
			case NOT_PASSED -> I18NConstants.NO_PARSER_NOT_PASSED;
		});
	}

	private static void fail(TLObject request, ResKey reason) {
		fail(request, List.of(reason));
	}

	private static void fail(TLObject request, List<ResKey> reasons) {
		request.tUpdateByName(STATE, state(FAILED));
		request.tUpdateByName(PROBLEM, BankProblems.stored(reasons));
	}

	// For the pages

	/** What a user learns about the request for the document: a sentence. <code>null</code> if there is nothing to tell. */
	static String progress(TLObject document) {
		TLObject request = of(document);
		if (request == null) {
			return Parsers.draftOf(document) == null ? null : Parsers.text(I18NConstants.PARSER_WRITTEN);
		}
		if (isForForm(request) && isRunning(request)) {
			Object call = request.tValueByName(ROUND);
			return Parsers.text(call == null ? I18NConstants.FORM_WAITING : I18NConstants.FORM_FILLING__CALL_CALLS.fill(call, Integer.valueOf(FormFiller.MAX_CALLS)));
		}
		if (isIn(request, WAITING)) {
			return Parsers.text(I18NConstants.PARSER_WAITING);
		}
		if (isIn(request, WRITING)) {
			Object round = request.tValueByName(ROUND);
			if (round == null) {
				return Parsers.text(I18NConstants.PARSER_SORTING);
			}
			return withShown(request, I18NConstants.PARSER_WRITING__ROUND_ROUNDS.fill(round, Integer.valueOf(ParserDrafter.MAX_ROUNDS)));
		}
		if (isIn(request, FAILED)) {
			return BankProblems.text((String) request.tValueByName(PROBLEM)) + ofShown(request);
		}
		return withShown(request, Parsers.draftOf(document) != null ? I18NConstants.PARSER_WRITTEN
			: Parsers.activeOf(document) != null ? I18NConstants.PARSER_RELEASED : I18NConstants.PARSER_DISCARDED);
	}

	private static String withShown(TLObject request, ResKey text) {
		return Parsers.text(text) + ofShown(request);
	}

	/** With how many documents the language model works, if there are several: each makes an attempt more expensive. */
	private static String ofShown(TLObject request) {
		return request.tValueByName(SHOWN) instanceof Number count && count.intValue() > 1 ? " " + Parsers.text(I18NConstants.PARSER_SHOWN__COUNT.fill(count)) : "";
	}

	/** How many other documents the parser fits, <code>null</code> if none was tried. */
	static String trials(TLObject document) {
		TLObject request = of(document);
		List<TLObject> trials = request == null ? List.of() : Payments.objects(request.tValueByName(TRIALS)).stream()
			.filter(trial -> !BankProblems.names((String) trial.tValueByName(PROBLEM), I18NConstants.PARSER_EXCLUDED)).toList();
		return trials.isEmpty() ? null : Parsers.text(I18NConstants.PARSER_TRIALS__COUNT_COMPLETE.fill(Integer.valueOf(trials.size()),
			Long.valueOf(trials.stream().filter(trial -> trial.tValueByName(PROBLEM) == null).count())));
	}

	/** Why the parser of a round or of a trial cannot be used, or that it can. */
	static String reason(TLObject tried) {
		String problem = (String) tried.tValueByName(PROBLEM);
		return problem == null ? Parsers.text(I18NConstants.PARSER_PASSED) : BankProblems.text(problem);
	}

	/** What the parser reads in the document and what speaks against it, <code>null</code> if the file cannot be opened. */
	static Trial result(TLObject document, TLObject parser) {
		BinaryData file = BankImport.file(document);
		if (file == null) {
			return null;
		}
		try {
			return ParserDrafter.run(Parsers.toParser(parser), file, Parsers.names(document), FormChecks::ofParser);
		} catch (DraftException ex) {
			return null;
		}
	}

}
