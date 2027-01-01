/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.util.Resources;

/**
 * Functions for TL-Script that list what a person has to decide in an area ({@link OpenItemKind}).
 */
@ScriptPrefix("scriniarius")
public class OpenItemFunctions extends TLScriptFunctions {

	/** The newest first. Of one day, what was created last. */
	private static final Comparator<OpenItem> NEWEST_FIRST =
		Comparator.comparing(OpenItem::date, Comparator.nullsLast(Comparator.<Date> reverseOrder()))
			.thenComparing(item -> item.object().tIdLocal(), Comparator.reverseOrder());

	/** What is open since the last commit, by area. */
	private static volatile Found _found;

	private record Found(KnowledgeBase kb, long revision, Map<TLObject, Map<TLObject, OpenItemKind>> byArea) {
		// Pure value.
	}

	/**
	 * What a person has to decide in an area, the newest first.
	 *
	 * <p>
	 * Each item is a dictionary. <code>kind</code> is <code>"payment"</code> for a payment that is not assigned completely,
	 * <code>"undecidedLine"</code> for a line of a document of a bank that may be booked already, <code>"failedDocument"</code>
	 * for a document of a bank that is not booked since its sums do not add up or for another reason, <code>"readDifferently"</code> for one that a corrected
	 * parser reads with other amounts, accounts, units or lines than it is booked (<code>scriniariusReadDifferences</code>), <code>"noParser"</code> for a
	 * document that seems to be one of a bank but that no parser can read, and <code>"filledForm"</code> for one whose form a language model has filled in and nobody has
	 * confirmed yet (<code>scriniariusFormToConfirm</code>). <code>"changedFile"</code> is a document with a confirmed form that has got another file since
	 * (<code>scriniariusLeaveForm</code>). <code>"contractDiffers"</code> is a contract that was
	 * paid with another amount than it expects (<code>scriniariusContractDifference</code>), <code>"contractChange"</code> one that
	 * costs something else or ends, as a letter says (<code>scriniariusContractChange</code>). <code>"newContract"</code> is a letter
	 * about a contract that is not entered (<code>scriniariusLetterContract</code>), <code>"loanDiffers"</code> the
	 * statement of a lender that differs from what is calculated for a loan (<code>scriniariusLoanStatement</code>), and <code>"billDiffers"</code> a bill that deducts
	 * other advance payments than were paid (<code>scriniariusBillAdvances</code>). <code>object</code> is what is open:
	 * the payment, the line, the document or the dossier of the contract, which has the first of these payments as
	 * <code>payment</code>. <code>what</code> names the kind in the language of the user. <code>text</code>,
	 * <code>details</code>, <code>amount</code> (negative for what was spent), <code>currency</code>, <code>date</code>,
	 * <code>account</code> and <code>document</code> tell more, as far as it is known. If the marks of several dossiers fit a
	 * payment, these are its <code>choices</code>, and <code>details</code> names them.
	 * </p>
	 *
	 * <p>
	 * An item goes by itself when what makes it open is settled. A document that waits to be read has none.
	 * </p>
	 *
	 * @param area
	 *        The area to look in. Without one, there are no items.
	 */
	@Label("Open items of an area")
	@SideEffectFree
	public static List<Map<String, Object>> openItems(@Mandatory TLObject area, @UsesSecurity boolean usesSecurity) {
		if (isHidden(area, usesSecurity)) {
			return List.of();
		}
		Map<OpenItemKind, List<TLObject>> byKind = new LinkedHashMap<>();
		found(area).forEach((object, kind) -> byKind.computeIfAbsent(kind, key -> new ArrayList<>()).add(object));
		List<OpenItem> items = new ArrayList<>();
		PaymentMarks marks = byKind.containsKey(OpenItemKind.PAYMENT) ? PaymentMarks.of(area) : null;
		try (PreloadContext context = new PreloadContext()) {
			byKind.forEach((kind, objects) -> {
				kind.preload(context, objects);
				objects.forEach(object -> items.add(kind.describe(object, marks)));
			});
		}
		return items.stream().sorted(NEWEST_FIRST).map(OpenItemFunctions::toMap).toList();
	}

	/** "Repairs or Roof?" */
	private static String which(List<TLObject> dossiers) {
		List<String> names = dossiers.stream().map(MetaLabelProvider.INSTANCE::getLabel).toList();
		return Resources.getInstance().getString(I18NConstants.WHICH_ACCOUNT__SOME_LAST.fill(
			String.join(", ", names.subList(0, names.size() - 1)), names.get(names.size() - 1)));
	}

	private static Map<String, Object> toMap(OpenItem item) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("object", item.object());
		result.put("kind", item.kind().scriptName());
		result.put("what", Resources.getInstance().getString(item.kind().label()));
		// A payment may have neither payee nor purpose.
		result.put("text", item.text() == null ? MetaLabelProvider.INSTANCE.getLabel(item.object()) : item.text());
		result.put("details", item.choices().isEmpty() ? item.details()
			: Stream.of(which(item.choices()), item.details()).filter(text -> text != null).collect(Collectors.joining(" \u00b7 ")));
		result.put("choices", item.choices());
		result.put("amount", item.cents() == null ? null : Double.valueOf(Cents.toAmount(item.cents().longValue())));
		result.put("currency", item.account() == null ? null : item.account().tValueByName(Payments.CURRENCY));
		result.put("date", item.date());
		result.put("account", item.account());
		result.put("document", item.document());
		result.put("payment", item.payment());
		return result;
	}

	/**
	 * What an open item of the given kind is called, in the language of the user.
	 *
	 * @param kind
	 *        The <code>kind</code> of an item of <code>scriniariusOpenItems</code>.
	 */
	@Label("Name of a kind of open items")
	@SideEffectFree
	public static String openItemLabel(@Mandatory String kind) {
		OpenItemKind known = OpenItemKind.named(kind);
		return known == null ? null : Resources.getInstance().getString(known.label());
	}

	/**
	 * How many open items an area has (<code>scriniariusOpenItems</code>).
	 *
	 * @param area
	 *        The area to look in. Without one, there are no items.
	 */
	@Label("Number of open items of an area")
	@SideEffectFree
	public static double openItemCount(@Mandatory TLObject area, @UsesSecurity boolean usesSecurity) {
		return isHidden(area, usesSecurity) ? 0 : found(area).size();
	}

	/**
	 * The open items of the area with their kinds. An object has one item, that of the first kind it is open for.
	 *
	 * <p>
	 * They are looked for once after each commit, for all users: the number stands beside every page. As the area alone
	 * decides who sees them, whoever calls this has checked the access.
	 * </p>
	 */
	private static Map<TLObject, OpenItemKind> found(TLObject area) {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		if (((DBKnowledgeBase) kb).hasUncommittedChanges()) {
			return find(area);
		}
		long revision = kb.getHistoryManager().getSessionRevision();
		Found found = _found;
		if (found == null || found.kb() != kb || found.revision() != revision) {
			found = new Found(kb, revision, new ConcurrentHashMap<>());
			_found = found;
		}
		Map<TLObject, OpenItemKind> result = found.byArea().get(area);
		if (result == null) {
			result = find(area);
			found.byArea().put(area, result);
		}
		return result;
	}

	private static Map<TLObject, OpenItemKind> find(TLObject area) {
		Map<TLObject, OpenItemKind> result = new LinkedHashMap<>();
		try (PreloadContext context = new PreloadContext()) {
			for (OpenItemKind kind : OpenItemKind.values()) {
				for (TLObject object : kind.ofArea(context, kind.find(), area)) {
					result.putIfAbsent(object, kind);
				}
			}
		}
		return result;
	}

	private static boolean isHidden(TLObject object, boolean usesSecurity) {
		return object == null || (usesSecurity && SearchExpression.filterSecurity(object) == null);
	}

}
