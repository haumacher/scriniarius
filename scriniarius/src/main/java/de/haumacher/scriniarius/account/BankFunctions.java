/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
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
	 * Books what a document of a bank states: a statement, or an export of the lines of an account.
	 *
	 * <p>
	 * Each line becomes an open payment on the account of the area that has the stated IBAN. A line that is booked already,
	 * from another document or by hand, is not booked twice. A document may be booked again at any time; what its payments
	 * are assigned to stays. If the account is not known, the document waits until an account gets the IBAN. A document that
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
	 * Decides that a line of a document is a booking that is there already.
	 *
	 * @param line
	 *        The line, one of the <code>undecidedLines</code> of what is stored about the document.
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
		BankImport.decide(document, BankRecords.key(line), chosen);
	}

	/**
	 * Decides that a line of a document is a booking of its own, and books it.
	 *
	 * @param line
	 *        The line, one of the <code>undecidedLines</code> of what is stored about the document.
	 */
	@Label("The line is another booking")
	public static void otherBooking(@Mandatory TLObject line, @UsesSecurity boolean usesSecurity) {
		BankImport.decide(documentOf(line, usesSecurity), BankRecords.key(line), null);
	}

	private static TLObject documentOf(TLObject line, boolean usesSecurity) {
		TLObject document = line.tContainer().tContainer();
		checkMayChange(document, usesSecurity);
		return document;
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
	 * What becomes of the payments when a document is deleted.
	 *
	 * @param document
	 *        The document.
	 * @return A dictionary with the number of payments that are <code>deleted</code>, how many of these are
	 *         <code>assigned</code>, and how many <code>stay</code>, since another document states them or somebody has
	 *         entered them by hand.
	 */
	@Label("Payments of a document of a bank")
	@SideEffectFree
	public static Map<String, Object> bankDocumentPayments(@Mandatory TLObject document, @UsesSecurity boolean usesSecurity) {
		int deleted = 0;
		int assigned = 0;
		int stay = 0;
		if (!isHidden(document, usesSecurity)) {
			List<TLObject> sources = BankRecords.sourcesOf(document);
			Set<TLObject> seen = new HashSet<>();
			try (PreloadContext context = new PreloadContext()) {
				List<TLObject> postings = sources.stream().map(TLObject::tContainer).filter(owner -> owner != null && !Payments.isPayment(owner)).toList();
				BankRecords.preloadSources(context, postings);
				MetaElementUtil.preloadAttribute(context, postings.stream().map(TLObject::tContainer).filter(x -> x != null).distinct().toList(), Payments.POSTINGS);
				for (TLObject source : sources) {
					TLObject owner = source.tContainer();
					TLObject payment = owner == null || Payments.isPayment(owner) ? owner : owner.tContainer();
					if (payment == null || !seen.add(payment)) {
						continue;
					}
					if (BankRecords.isFromDocument(payment) && isOnlyIn(document, payment)) {
						deleted++;
						assigned += Payments.assigned(payment).isEmpty() ? 0 : 1;
					} else {
						stay++;
					}
				}
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("deleted", Integer.valueOf(deleted));
		result.put("assigned", Integer.valueOf(assigned));
		result.put("stay", Integer.valueOf(stay));
		return result;
	}

	private static boolean isOnlyIn(TLObject document, TLObject payment) {
		return BankRecords.formerSources(payment).stream().allMatch(source -> BankRecords.document(source) == document)
			&& Payments.postings(payment).stream().flatMap(posting -> BankRecords.sources(posting).stream())
				.allMatch(source -> BankRecords.document(source) == document);
	}

	private static void checkMayChange(TLObject document, boolean usesSecurity) {
		Person user = TLContext.currentUser();
		// Without a user, the application itself is at work.
		if (usesSecurity && user != null && !ModelAccessRights.getInstance().isAllowed(user, document, SimpleBoundCommandGroup.WRITE)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_WRITE_ACCESS);
		}
	}

	private static boolean isHidden(TLObject object, boolean usesSecurity) {
		return object == null || (usesSecurity && SearchExpression.filterSecurity(object) == null);
	}

}
