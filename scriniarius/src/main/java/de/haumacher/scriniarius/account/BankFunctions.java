/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataSource;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Functions for TL-Script that book the documents of a bank.
 */
@ScriptPrefix("scriniarius")
public class BankFunctions extends TLScriptFunctions {

	/**
	 * Reads a document as one of a bank, without changing anything.
	 *
	 * <p>
	 * That may take some seconds and is best done before the transaction that calls
	 * <code>scriniariusImportBankDocument</code> with the answer.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 * @return What it states, nothing if it is no known document of a bank.
	 */
	@Label("Read a document of a bank")
	@SideEffectFree
	public static ParseResult readBankDocument(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return isHidden(document, usesSecurity) ? null : BankImport.read(document);
	}

	/**
	 * Whether the beginning of a file says that it may be a document of a bank.
	 *
	 * <p>
	 * It says so in a few milliseconds, <code>scriniariusReadBankDocument</code> tells for sure.
	 * </p>
	 *
	 * @param file
	 *        The file.
	 */
	@Label("Whether a file may be a document of a bank")
	@SideEffectFree
	public static boolean mayBeOfBank(@Mandatory BinaryData file) {
		return file != null && Parsers.mayBe(file);
	}

	/**
	 * Whether a document is of a sort that parsers read: a statement or a securities settlement by its kind, or a table in the
	 * format CSV. Whether one can read it is another question.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Whether a parser should read a document")
	@SideEffectFree
	public static boolean needsParser(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return !isHidden(document, usesSecurity) && ParserNeed.isNeeded(document);
	}

	/**
	 * Whether a document is a statement by its kind, or a table in the format CSV: its text lists payments, with the numbers of
	 * everybody who was paid.
	 *
	 * @param document
	 *        The document.
	 */
	@Label("Whether a document lists payments")
	@SideEffectFree
	public static boolean isStatement(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return !isHidden(document, usesSecurity) && ParserNeed.isStatement(document);
	}

	/**
	 * What the archive shows of a document of a bank and finds it by.
	 *
	 * <p>
	 * The answer is a dictionary with the <code>title</code> in the language of the user, the <code>date</code>, the first
	 * and the last day it covers (<code>from</code> and <code>until</code>), all days written <code>2031-01-31</code>, the
	 * English name of its <code>kind</code>, the <code>bank</code>, the <code>numbers</code> of its account or portfolio, each
	 * with <code>label</code> and <code>number</code>, the <code>iban</code> of the account or the number of the <code>depot</code>, if it
	 * states one, <code>isAccount</code>, whether it states the lines of an account, and <code>accountName</code>, what this account may be
	 * called.
	 * </p>
	 *
	 * @param statement
	 *        The answer of <code>scriniariusReadBankDocument</code>. Without it, there is no answer.
	 */
	@Label("Description of a document of a bank")
	@SideEffectFree
	public static Map<String, Object> bankDescription(@Mandatory ParseResult statement) {
		return statement == null ? null : BankDescription.of(statement);
	}

	/**
	 * Books what a document of a bank states: a statement, or an export of the lines of an account.
	 *
	 * <p>
	 * Each line becomes an open payment on the account of the area that has the stated IBAN. A line that is booked already,
	 * from another document or by hand, is not booked twice. A document may be booked again at any time; what its payments
	 * are assigned to stays. Payments somebody has deleted do not come back by that. If the account is not known, the document waits until an account gets the IBAN. A document that
	 * names no account belongs to the account of the one dossier with an account it is in. If the document contradicts
	 * itself, nothing is booked.
	 * </p>
	 *
	 * @param document
	 *        The document.
	 * @param statement
	 *        The answer of <code>scriniariusReadBankDocument</code>. Without it, the document is read now.
	 * @return What is stored about it (<code>scriniarius:BankDocument</code>), with its state and the reason why it is not
	 *         booked. Nothing if it is no known document of a bank.
	 */
	@Label("Book a document of a bank")
	public static TLObject importBankDocument(@Mandatory TLObject document, ParseResult statement, @UsesSecurity boolean usesSecurity) {
		if (document == null) {
			return null;
		}
		checkMayChange(document, usesSecurity);
		return statement == null ? BankImport.run(document) : BankImport.book(document, statement);
	}

	/**
	 * Notes that a document of a bank gets another file with the same content, such as one with turned pages. What is booked was read from it, too.
	 *
	 * @param document
	 *        The document, before it gets the file. Nothing is noted of one that is not booked.
	 * @param file
	 *        The new file.
	 */
	@Label("A document of a bank keeps its content")
	public static void bankContentKept(@Mandatory TLObject document, @Mandatory BinaryDataSource file, @UsesSecurity boolean usesSecurity) {
		if (document == null || file == null || BankRecords.part(document) == null) {
			return;
		}
		checkMayChange(document, usesSecurity);
		BankImport.contentKept(document, file.toData());
	}

	/**
	 * Records that a document that was booked before has a file now that cannot be read as one of a bank.
	 *
	 * @param document
	 *        The document. Nothing is recorded of one that is not known to be of a bank.
	 * @param replaced
	 *        Whether its file was replaced by one of another kind: then its bookings go. Otherwise they stay as they are, and
	 *        the document tells that it is not read any more. What a person has confirmed without a parser stays in any case: it becomes an open item.
	 */
	@Label("A document is none of a bank any more")
	public static void bankDocumentUnread(@Mandatory TLObject document, boolean replaced, @UsesSecurity boolean usesSecurity) {
		if (document == null || BankRecords.part(document) == null) {
			return;
		}
		checkMayChange(document, usesSecurity);
		if (replaced && FilledForms.isFilledIn(BankRecords.part(document))) {
			BankImport.noteFile(document);
		} else if (replaced) {
			BankImport.forget(document);
		} else {
			BankImport.unread(document);
		}
	}

	/**
	 * Decides that a line of a document is a booking that is there already.
	 *
	 * @param line
	 *        The line, one of a statement that is marked <code>undecided</code>, or one of the <code>undecidedLines</code> of a document on securities.
	 * @param posting
	 *        Which of its candidates it is. May be omitted if there is only one.
	 */
	@Label("The line is booked already")
	public static void sameBooking(@Mandatory TLObject line, TLObject posting, @UsesSecurity boolean usesSecurity) {
		TLObject document = documentOf(line, usesSecurity);
		List<TLObject> candidates = Payments.objects(line.tValueByName(BankRecords.CANDIDATES));
		TLObject chosen = posting != null ? posting : candidates.size() == 1 ? candidates.get(0) : null;
		if (!candidates.contains(chosen)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_CANDIDATE__LINE.fill(line));
		}
		BankImport.decide(document, line, chosen);
	}

	/**
	 * Decides that a line of a document is a booking of its own, and books it.
	 *
	 * @param line
	 *        The line, one of a statement that is marked <code>undecided</code>, or one of the <code>undecidedLines</code> of a document on securities.
	 */
	@Label("The line is another booking")
	public static void otherBooking(@Mandatory TLObject line, @UsesSecurity boolean usesSecurity) {
		BankImport.decide(documentOf(line, usesSecurity), line, null);
	}

	private static TLObject documentOf(TLObject line, boolean usesSecurity) {
		TLObject document = line.tContainer().tContainer();
		checkMayChange(document, usesSecurity);
		return document;
	}

	/**
	 * The account a document of a bank belongs to: the one it is booked on, otherwise the one of its area with the IBAN it
	 * states.
	 *
	 * @param document
	 *        The document.
	 * @return Nothing if the area has no such account or the document is not known to be of a bank.
	 */
	@Label("Account of a document of a bank")
	@SideEffectFree
	public static TLObject bankDocumentAccount(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		return isHidden(document, usesSecurity) ? null : BankImport.accountOf(document);
	}

	/**
	 * The payments of the lines of a statement.
	 *
	 * @param document
	 *        The document.
	 * @return A dictionary with the payment of each line (<code>scriniarius:StatementLine</code>) that is booked. Without an entry, the line
	 *         is not booked, or a person has to decide which payment it is.
	 */
	@Label("Payments of the lines of a statement")
	@SideEffectFree
	public static Map<TLObject, TLObject> linePayments(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		TLObject part = isHidden(document, usesSecurity) ? null : BankRecords.part(document);
		if (part == null || !BankRecords.isOfAccount(part)) {
			return Map.of();
		}
		Map<String, TLObject> byKey = new HashMap<>();
		for (TLObject source : BankRecords.sourcesOf(document)) {
			TLObject owner = source.tContainer();
			if (owner != null) {
				byKey.putIfAbsent(BankRecords.key(source), Payments.isPayment(owner) ? owner : owner.tContainer());
			}
		}
		Map<TLObject, TLObject> result = new LinkedHashMap<>();
		for (TLObject line : Payments.objects(part.tValueByName(BankForms.LINES))) {
			TLObject payment = byKey.get(BankRecords.key(line));
			if (payment != null) {
				result.put(line, payment);
			}
		}
		return result;
	}

	/**
	 * Why a document of a bank is not booked.
	 *
	 * @param statement
	 *        What is stored about the document (<code>scriniarius:BankDocument</code>).
	 * @return The reason in the language of the user, nothing if there is none.
	 */
	@Label("Why a document of a bank is not booked")
	@SideEffectFree
	public static String bankDocumentReason(@Mandatory TLObject statement, @UsesSecurity boolean usesSecurity) {
		return isHidden(statement, usesSecurity) ? null : BankProblems.text((String) statement.tValueByName("problem"));
	}

	/**
	 * What becomes of the payments when documents are deleted or moved to another area.
	 *
	 * @param documents
	 *        A document, or several that go together.
	 * @return A dictionary with the number of payments that are <code>deleted</code>, how many of these are
	 *         <code>assigned</code>, and how many <code>stay</code>, since another document states them or somebody has
	 *         entered them by hand.
	 */
	@Label("Payments of documents of a bank")
	@SideEffectFree
	public static Map<String, Object> bankDocumentPayments(@Mandatory Object documents, @UsesSecurity boolean usesSecurity) {
		Set<TLObject> going = new LinkedHashSet<>();
		for (Object document : documents instanceof Collection<?> several ? several : Collections.singleton(documents)) {
			if (document instanceof TLObject object && !isHidden(object, usesSecurity)) {
				going.add(object);
			}
		}
		int deleted = 0;
		int assigned = 0;
		int stay = 0;
		List<TLObject> owners = going.stream().flatMap(document -> BankRecords.sourcesOf(document).stream()).map(TLObject::tContainer)
			.filter(owner -> owner != null).distinct().toList();
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> postings = owners.stream().filter(owner -> !Payments.isPayment(owner)).toList();
			BankRecords.preloadSources(context, postings);
			List<TLObject> payments = owners.stream().map(owner -> Payments.isPayment(owner) ? owner : owner.tContainer())
				.filter(payment -> payment != null).distinct().toList();
			MetaElementUtil.preloadAttribute(context, payments, Payments.POSTINGS);
			for (TLObject payment : payments) {
				if (BankRecords.isFromDocument(payment) && isOnlyIn(going, payment)) {
					deleted++;
					assigned += Payments.assigned(payment).isEmpty() ? 0 : 1;
				} else {
					stay++;
				}
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("deleted", Integer.valueOf(deleted));
		result.put("assigned", Integer.valueOf(assigned));
		result.put("stay", Integer.valueOf(stay));
		return result;
	}

	private static boolean isOnlyIn(Set<TLObject> documents, TLObject payment) {
		return Stream.concat(BankRecords.formerSources(payment).stream(),
			Payments.postings(payment).stream().flatMap(posting -> BankRecords.sources(posting).stream()))
			.map(BankRecords::document).allMatch(documents::contains);
	}

	static void checkMayChange(TLObject document, boolean usesSecurity) {
		if (!mayChange(document, usesSecurity)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_WRITE_ACCESS);
		}
	}

	static boolean mayChange(TLObject document, boolean usesSecurity) {
		Person user = TLContext.currentUser();
		// Without a user, the application itself is at work.
		return !usesSecurity || user == null || ModelAccessRights.getInstance().isAllowed(user, document, SimpleBoundCommandGroup.WRITE);
	}

	static boolean isHidden(TLObject object, boolean usesSecurity) {
		return object == null || (usesSecurity && SearchExpression.filterSecurity(object) == null);
	}

}
