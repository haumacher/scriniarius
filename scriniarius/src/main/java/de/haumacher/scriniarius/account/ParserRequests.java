/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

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

import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.filing.FilingFunctions;

/**
 * Requests for a parser, each stored at the document it is for (<code>Document#parserRequest</code>).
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

	private static final String PDF = "application/pdf";

	private static final String STATE = "state";

	private static final String ROUND = "round";

	private static final String REMARK = "remark";

	private static final String PROBLEM = "problem";

	private static final String WAITING = "waiting";

	private static final String WRITING = "writing";

	private static final String WRITTEN = "written";

	private static final String FAILED = "failed";

	private static final String PARSER_STATE = "parserState";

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
	 */
	public record Work(TLObject document, BinaryData file, Object version, Person account, ParserDrafter.Order order) {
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
		// The text of a new file is taken in a moment. If it has none, the request will tell.
		if (pdf && document.tValueByName("fileText") == null && document.tValueByName("textState") != TLModelUtil.resolveQualifiedName("scriniarius:TextState#pending")
			&& document.tValueByName("textState") != TLModelUtil.resolveQualifiedName("scriniarius:TextState#known")) {
			return I18NConstants.REFUSED_SCAN;
		}
		Object filing = document.tValueByName("filingState");
		if (filing == Parsers.filingState("pending") || filing == Parsers.filingState("reading")) {
			return I18NConstants.REFUSED_QUEUED;
		}
		if (isRunning(of(document))) {
			return I18NConstants.REFUSED_RUNNING;
		}
		boolean isKeeper = Parsers.isKeeper();
		if (!isKeeper && Parsers.draftOf(document) != null) {
			return I18NConstants.REFUSED_WRITTEN;
		}
		// An administrator may have a better one written, also in place of a shipped one.
		if (isRead(document) && !(isKeeper && (Parsers.activeOf(document) != null || Parsers.shippedReader(document) != null))) {
			return I18NConstants.REFUSED_READ;
		}
		return FilingFunctions.hasModel() ? null : I18NConstants.REFUSED_NO_MODEL;
	}

	/** Whether a parser reads the file the document has. */
	private static boolean isRead(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part != null && document.tValueByName(PARSER_STATE) == null;
	}

	/** Asks for a parser. The commit starts the work. */
	static TLObject create(TLObject document, String remark) {
		TLObject former = of(document);
		if (former != null) {
			document.tUpdateByName(PARSER_REQUEST, null);
			former.tDelete();
		}
		TLObject request = BankRecords.create("ParserRequest", document);
		request.tUpdateByName(STATE, state(WAITING));
		request.tUpdateByName(REMARK, remark == null || remark.isBlank() ? null : remark.strip());
		document.tUpdateByName(PARSER_REQUEST, request);
		if (!isRead(document)) {
			// Its page is the one of the open item. A document that is to get a better parser stays read.
			document.tUpdateByName(PARSER_STATE, TLModelUtil.resolveQualifiedName("scriniarius:ParserState#missing"));
		}
		return request;
	}

	/** A parser has read the document: it needs none any more, unless a better one is being written. */
	static void settle(TLObject document) {
		boolean wasMissing = document.tValueByName(PARSER_STATE) != null;
		BankRecords.update(document, PARSER_STATE, null);
		TLObject request = of(document);
		if (request != null && (wasMissing && isIn(request, WAITING) || !isRunning(request) && Parsers.draftOf(document) == null)) {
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

	/** Has the request begun anew. */
	public static void restart(TLObject request) {
		request.tUpdateByName(STATE, state(WAITING));
		request.tUpdateByName(ROUND, null);
	}

	/**
	 * Marks the request as begun.
	 *
	 * @return <code>null</code> if there is nothing to do, since a parser reads the document meanwhile.
	 */
	public static Work begin(TLObject request) {
		TLObject document = request.tContainer();
		BinaryData file = BankImport.file(document);
		TLObject active = Parsers.activeOf(document);
		if (file != null && active == null && !isRead(document) && Parsers.read(document, file) != null) {
			remove(request);
			Parsers.queue(document);
			return null;
		}
		request.tUpdateByName(STATE, state(WRITING));
		Person account = (Person) request.tValueByName(REQUESTED_BY);
		if (account != null && !ModelAccessRights.getInstance().isAllowed(account, document, SimpleBoundCommandGroup.READ)) {
			account = null;
		}
		TLObject former = Parsers.draftOf(document) == null ? active : Parsers.draftOf(document);
		return new Work(document, file == null ? null : loaded(file), version(document), account, new ParserDrafter.Order(Parsers.names(document),
			Parsers.usedTypes(), former == null ? null : Parsers.toParser(former), (String) request.tValueByName(REMARK)));
	}

	/** @return <code>null</code> if the storage does not have the file. */
	private static BinaryData loaded(BinaryData file) {
		try (InputStream in = file.getStream()) {
			return BinaryDataFactory.createBinaryData(in.readAllBytes(), file.getContentType(), file.getName());
		} catch (IOException ex) {
			return null;
		}
	}

	private static Object version(TLObject document) {
		return Arrays.asList(document.tValueByName("fingerprint"), document.tValueByName("fileChanged"));
	}

	/** Whether the result is still wanted. */
	public static boolean isWanted(TLObject request, Work work) {
		return request.tValid() && isWriting(request) && work.document().tValid() && request.tContainer() == work.document();
	}

	/** Whether the document has still the file the work is about. */
	public static boolean isUnchanged(Work work) {
		return work.version().equals(version(work.document()));
	}

	/** Stores how far the work is. */
	public static void round(TLObject request, int round) {
		request.tUpdateByName(ROUND, Integer.valueOf(round));
	}

	/** The type of a document of another parser that the one written for the document fits, too, <code>null</code> if there is none. */
	public static String fitsOther(WrittenParser parser, Work work) {
		return Parsers.fitsOther(parser, work.document());
	}

	/** Stores the parser as a draft. */
	public static void store(TLObject request, Work work, WrittenParser parser) {
		Trial trial = ParserDrafter.run(parser, work.file(), work.order().names());
		Parsers.store(work.document(), parser, trial.result(), (Person) request.tValueByName(REQUESTED_BY), (Date) request.tValueByName(REQUESTED_AT));
		request.tUpdateByName(STATE, state(WRITTEN));
	}

	/**
	 * Stores why there is no parser.
	 *
	 * @param reason
	 *        <code>null</code> for an error of the application.
	 */
	public static void fail(TLObject request, DraftException.Reason reason) {
		request.tUpdateByName(STATE, state(FAILED));
		request.tUpdateByName(PROBLEM, BankProblems.stored(List.of(switch (reason) {
			case null -> I18NConstants.NO_PARSER_ERROR;
			case UNREADABLE -> I18NConstants.NO_PARSER_UNREADABLE;
			case NO_TEXT -> I18NConstants.REFUSED_SCAN;
			case TOO_LONG -> I18NConstants.NO_PARSER_TOO_LONG;
			case NO_MODEL -> I18NConstants.NO_PARSER_MODEL;
			case NO_ANSWER -> I18NConstants.NO_PARSER_NO_ANSWER;
			case NOT_PASSED -> I18NConstants.NO_PARSER_NOT_PASSED;
		})));
	}

	// For the pages

	/** What a user learns about the request for the document: a sentence. <code>null</code> if there is nothing to tell. */
	static String progress(TLObject document) {
		TLObject request = of(document);
		if (request == null) {
			return Parsers.draftOf(document) == null ? null : Parsers.text(I18NConstants.PARSER_WRITTEN);
		}
		if (isIn(request, WAITING)) {
			return Parsers.text(I18NConstants.PARSER_WAITING);
		}
		if (isIn(request, WRITING)) {
			Object round = request.tValueByName(ROUND);
			return Parsers.text(I18NConstants.PARSER_WRITING__ROUND_ROUNDS.fill(round == null ? Integer.valueOf(1) : round,
				Integer.valueOf(ParserDrafter.MAX_ROUNDS)));
		}
		if (isIn(request, FAILED)) {
			return BankProblems.text((String) request.tValueByName(PROBLEM));
		}
		return Parsers.text(Parsers.draftOf(document) != null ? I18NConstants.PARSER_WRITTEN
			: Parsers.activeOf(document) != null ? I18NConstants.PARSER_RELEASED : I18NConstants.PARSER_DISCARDED);
	}

	/** What the parser reads in the document, <code>null</code> if it does not fit it any more. */
	static ParseResult result(TLObject document, TLObject parser) {
		BinaryData file = BankImport.file(document);
		if (file == null) {
			return null;
		}
		try {
			return ParserDrafter.run(Parsers.toParser(parser), file, List.of()).result();
		} catch (DraftException ex) {
			return null;
		}
	}

}
