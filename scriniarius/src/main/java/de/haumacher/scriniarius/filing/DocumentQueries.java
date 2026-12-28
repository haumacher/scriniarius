/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.dob.meta.MOClass;
import com.top_logic.dob.meta.MORepository;
import com.top_logic.dob.attr.MOPrimitive;
import com.top_logic.element.meta.AssociationStorage;
import com.top_logic.element.meta.AttributeOperations;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.element.meta.kbbased.WrapperMetaAttributeUtil;
import com.top_logic.knowledge.search.BranchParam;
import com.top_logic.knowledge.search.Expression;
import com.top_logic.knowledge.search.OrderSpec;
import com.top_logic.knowledge.search.RangeParam;
import com.top_logic.knowledge.search.SetExpression;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeAssociation;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.TLAnnotations;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.model.util.TLModelUtil;

/**
 * TL-Script functions that let the database select documents of an area, instead of loading all of
 * them.
 *
 * <p>
 * In a script, no condition on a document reaches the database: its properties and references are
 * stored in tables of their own, and the engine passes on only what is a column of the object
 * itself. <code>$area.get(`scriniarius:Area#documents`)</code> and
 * <code>all(`scriniarius:Document`).filter(...)</code> therefore load every document.
 * </p>
 *
 * <p>
 * The answer is what the current user may see, as with <code>all(...)</code>, and like there the
 * database knows only what is committed: a document that the running transaction has created or
 * changed in such a way that it belongs to the answer is missing until the commit. What the
 * transaction has deleted, or changed in such a way that it does not belong there any more, is left
 * out.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class DocumentQueries extends TLScriptFunctions {

	private static final String AREA = "area";

	private static final String DOSSIERS = "dossiers";

	private static final String CORRESPONDENT = "correspondent";

	private static final String SUBJECT = "subject";

	private static final String FILING_STATE = "filingState";

	private static final String TEXT_STATE = "textState";

	private static final String NUMBERS_READ = "numbersRead";

	private static final String ADDED_BEFORE = "addedBefore";

	private static final String FINGERPRINT = "fingerprint";

	/** The dates "nextDate" of a document is taken from. */
	private static final List<String> DATES = List.of("dueDate", "cancellationDate", "expiryDate", "keepUntil");

	/**
	 * The documents of an area that are in no dossier.
	 *
	 * <p>
	 * A document added in the running transaction is in the answer only after the commit.
	 * </p>
	 *
	 * @param area
	 *        The area to look in. Without one, there are no documents.
	 */
	@Label("Inbox of an area")
	@SideEffectFree
	public static List<TLObject> inbox(@Mandatory TLObject area, @UsesSecurity boolean usesSecurity) {
		// The database answers too much here, see #31015 in ENGINE-TICKETS.md: only the check below makes it right.
		SetExpression unfiled = substraction(allDocuments(), sources(DOSSIERS, null));
		return documents(area, usesSecurity, unfiled, List.of(DOSSIERS),
			document -> ((Collection<?>) document.tValueByName(DOSSIERS)).isEmpty());
	}

	/**
	 * The documents of an area with a payment due, a notice period ending, a validity expiring or a
	 * retention period ending on the given day or later.
	 *
	 * @param area
	 *        The area to look in. Without one, there are no documents.
	 * @param from
	 *        The first day of interest.
	 */
	@Label("Documents of an area with a date ahead")
	@SideEffectFree
	public static List<TLObject> datesAhead(@Mandatory TLObject area, @Mandatory Date from,
			@UsesSecurity boolean usesSecurity) {
		if (area == null) {
			return List.of();
		}
		// One query for each date: for "or", the engine joins the links to the area once per operand.
		Set<TLObject> found = new LinkedHashSet<>();
		for (String date : DATES) {
			// A date is stored as number.
			Expression ahead = ge(flex(MOPrimitive.LONG, date), literal(Long.valueOf(from.getTime())));
			found.addAll(search(inArea(filter(allDocuments(), ahead), area)));
		}
		return visible(found, area, usesSecurity, DATES,
			document -> DATES.stream().anyMatch(
				name -> document.tValueByName(name) instanceof Date date && !date.before(from)));
	}

	/**
	 * The documents of an area that were added at the given time or later.
	 *
	 * @param area
	 *        The area to look in. Without one, there are no documents.
	 * @param since
	 *        The time from which on documents are of interest.
	 */
	@Label("Documents added to an area since a time")
	@SideEffectFree
	public static List<TLObject> addedSince(@Mandatory TLObject area, @Mandatory Date since,
			@UsesSecurity boolean usesSecurity) {
		// The revision that has created a document does not tell: a document may have been deleted and restored, and
		// discarding the history moves it. A time is stored as number.
		Expression added = ge(flex(MOPrimitive.LONG, ADDED_BEFORE), literal(Long.valueOf(since.getTime())));
		return documents(area, usesSecurity, filter(allDocuments(), added), List.of(ADDED_BEFORE),
			document -> document.tValueByName(ADDED_BEFORE) instanceof Date time && !time.before(since));
	}

	/**
	 * The documents of an area with the given fingerprint, see <code>scriniariusFingerprint</code>.
	 *
	 * @param area
	 *        The area to look in. Without one, there are no documents.
	 * @param fingerprint
	 *        The fingerprint of the file.
	 */
	@Label("Documents of an area with a fingerprint")
	@SideEffectFree
	public static List<TLObject> withFingerprint(@Mandatory TLObject area, @Mandatory String fingerprint,
			@UsesSecurity boolean usesSecurity) {
		Expression same = eqBinary(flex(MOPrimitive.STRING, FINGERPRINT), literal(fingerprint));
		return documents(area, usesSecurity, filter(allDocuments(), same), List.of(FINGERPRINT),
			document -> fingerprint.equals(document.tValueByName(FINGERPRINT)));
	}

	/**
	 * The documents of an area with any of the given fingerprints, see <code>scriniariusFingerprint</code>.
	 *
	 * @param area
	 *        The area to look in. Without one, there are no documents.
	 * @param fingerprints
	 *        The fingerprints of the files.
	 */
	@Label("Documents of an area with one of several fingerprints")
	@SideEffectFree
	public static List<TLObject> withFingerprints(@Mandatory TLObject area, @Mandatory Collection<String> fingerprints,
			@UsesSecurity boolean usesSecurity) {
		Set<String> wanted = new LinkedHashSet<>(fingerprints);
		if (wanted.isEmpty()) {
			return List.of();
		}
		Expression any = inLiteralSet(flex(MOPrimitive.STRING, FINGERPRINT), wanted);
		return documents(area, usesSecurity, filter(allDocuments(), any), List.of(FINGERPRINT),
			document -> wanted.contains(document.tValueByName(FINGERPRINT)));
	}

	/**
	 * What the last documents of a correspondent are about (<code>Document#subject</code>), the most frequent
	 * subjects first.
	 *
	 * @param correspondent
	 *        The correspondent.
	 * @param limit
	 *        How many documents to look at, the ones added last.
	 * @param except
	 *        A document whose subject does not count.
	 */
	@Label("Subjects of the documents of a correspondent")
	@SideEffectFree
	public static List<String> subjects(@Mandatory TLObject correspondent, @Mandatory int limit, TLObject except,
			@UsesSecurity boolean usesSecurity) {
		TLObject area = (TLObject) correspondent.tValueByName(AREA);
		OrderSpec lastAdded = orderDesc(flex(MOPrimitive.LONG, ADDED_BEFORE));
		List<TLObject> last = knowledgeBase().search(queryResolved(BranchParam.single, RangeParam.head, NO_QUERY_PARAMETERS,
			intersection(allDocuments(), sources(CORRESPONDENT, correspondent)), lastAdded, TLObject.class),
			revisionArgs().setStopRow(limit));
		Map<String, Integer> found = new LinkedHashMap<>();
		for (TLObject document : visible(last, area, usesSecurity, List.of(CORRESPONDENT, SUBJECT),
			document -> !document.equals(except) && correspondent.equals(document.tValueByName(CORRESPONDENT)))) {
			if (document.tValueByName(SUBJECT) instanceof String subject && !subject.isBlank()) {
				found.merge(subject.strip(), Integer.valueOf(1), Integer::sum);
			}
		}
		return found.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).map(Map.Entry::getKey).toList();
	}

	/**
	 * The number of documents of an area, counted up to a limit: an area with more documents gives the
	 * limit.
	 *
	 * @param area
	 *        The area to look in. Without one, there are no documents.
	 * @param limit
	 *        How far to count.
	 */
	@Label("Number of documents of an area up to a limit")
	@SideEffectFree
	public static double documentCount(@Mandatory TLObject area, @Mandatory int limit, @UsesSecurity boolean usesSecurity) {
		return count(documentType(), area, limit, usesSecurity);
	}

	/**
	 * The number of dossiers of an area, counted up to a limit: an area with more dossiers gives the
	 * limit.
	 *
	 * @param area
	 *        The area to look in. Without one, there are no dossiers.
	 * @param limit
	 *        How far to count.
	 */
	@Label("Number of dossiers of an area up to a limit")
	@SideEffectFree
	public static double dossierCount(@Mandatory TLObject area, @Mandatory int limit, @UsesSecurity boolean usesSecurity) {
		return count(type("scriniarius:Dossier"), area, limit, usesSecurity);
	}

	private static int count(TLClass type, TLObject area, int limit, boolean usesSecurity) {
		if (area == null) {
			return 0;
		}
		// The first ones may all be deleted in the running transaction: then it takes more of them.
		for (int rows = limit;; rows *= 2) {
			List<TLObject> found = knowledgeBase().search(queryResolved(BranchParam.single, RangeParam.head,
				NO_QUERY_PARAMETERS, intersection(allOfType(type), sources(type.getPartOrFail(AREA), area)), NO_ORDER,
				TLObject.class),
				revisionArgs().setStopRow(rows));
			int count = visible(found, area, usesSecurity, List.of(), document -> true).size();
			if (count >= limit || found.size() < rows) {
				return Math.min(count, limit);
			}
		}
	}

	/**
	 * The visible ones of the given documents that are in the area.
	 *
	 * @param attributes
	 *        The attributes the condition reads.
	 * @param condition
	 *        What the query looks for, to be checked against the running transaction.
	 */
	private static List<TLObject> documents(TLObject area, boolean usesSecurity, SetExpression documents,
			List<String> attributes, Predicate<TLObject> condition) {
		if (area == null) {
			return List.of();
		}
		return visible(search(inArea(documents, area)), area, usesSecurity, attributes, condition);
	}

	private static List<TLObject> visible(Collection<TLObject> found, TLObject area, boolean usesSecurity,
			List<String> attributes, Predicate<TLObject> condition) {
		List<TLObject> present = found.stream().filter(TLObject::tValid).toList();
		List<TLObject> result = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			// Otherwise the check reads each value with a query of its own.
			MetaElementUtil.preloadAttribute(context, present, AREA);
			for (String attribute : attributes) {
				MetaElementUtil.preloadAttribute(context, present, attribute);
			}
			for (TLObject document : present) {
				if (area.equals(document.tValueByName(AREA)) && condition.test(document)) {
					result.add(document);
				}
			}
			return usesSecurity ? discoverable(result) : result;
		}
	}

	/** The documents of all areas in the given state, also those the current user may not see. */
	static List<TLObject> inState(String name) {
		return withState(FILING_STATE, state(name));
	}

	/** The documents of all areas whose text has the given state, also those the current user may not see. */
	static List<TLObject> inTextState(String name) {
		return withState(TEXT_STATE, textState(name));
	}

	private static List<TLObject> withState(String reference, TLObject state) {
		return present(sources(reference, state), reference, document -> state.equals(document.tValueByName(reference)));
	}

	/**
	 * The documents of all areas that have a text, but not their numbers: a former version has read them.
	 *
	 * <p>
	 * This loads all documents, since the database cannot tell which ones lack a value.
	 * </p>
	 */
	static List<TLObject> withoutNumbers() {
		return present(allDocuments(), NUMBERS_READ,
			document -> !Boolean.TRUE.equals(document.tValueByName(NUMBERS_READ))
				&& document.tValueByName("fullText") != null);
	}

	private static List<TLObject> present(SetExpression documents, String attribute, Predicate<TLObject> condition) {
		List<TLObject> found = search(documents).stream().filter(TLObject::tValid).toList();
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, found, attribute);
			return found.stream().filter(condition).toList();
		}
	}

	/** The filing state with the given name. */
	static TLObject state(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:FilingState#" + name);
	}

	/** The state of the text of a document with the given name. */
	static TLObject textState(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:TextState#" + name);
	}

	/** Those of the given documents that the current user may see. */
	@SuppressWarnings("unchecked")
	static List<TLObject> discoverable(List<TLObject> documents) {
		return (List<TLObject>) SearchExpression.filterSecurity(documents);
	}

	private static List<TLObject> search(SetExpression documents) {
		return knowledgeBase().search(queryResolved(documents, TLObject.class));
	}

	private static SetExpression allDocuments() {
		return allOfType(documentType());
	}

	private static SetExpression allOfType(TLClass type) {
		return AttributeOperations.tableQuery(table(type), Set.of(type));
	}

	private static SetExpression inArea(SetExpression documents, TLObject area) {
		return intersection(documents, sources(AREA, area));
	}

	/** What refers with the given reference to the given object, or to any if there is none. */
	private static SetExpression sources(String reference, TLObject target) {
		return sources(documentType().getPartOrFail(reference), target);
	}

	private static SetExpression sources(TLStructuredTypePart reference, TLObject target) {
		String table = ((AssociationStorage) reference.getStorageImplementation()).getTable();
		Expression link = eqBinary(reference(table, WrapperMetaAttributeUtil.META_ATTRIBUTE_ATTR),
			literal(reference.getDefinition().tHandle()));
		if (target != null) {
			link = and(link, eqBinary(reference(table, DBKnowledgeAssociation.REFERENCE_DEST_NAME), literal(target.tHandle())));
		}
		return map(filter(allOf(table), link), reference(table, DBKnowledgeAssociation.REFERENCE_SOURCE_NAME));
	}

	private static TLClass documentType() {
		return type("scriniarius:Document");
	}

	private static TLClass type(String name) {
		return (TLClass) TLModelUtil.findType(name);
	}

	private static MOClass documentTable() {
		return table(documentType());
	}

	private static MOClass table(TLClass type) {
		MORepository tables = knowledgeBase().getMORepository();
		return (MOClass) tables.getMetaObject(TLAnnotations.getTable(type));
	}

	private static KnowledgeBase knowledgeBase() {
		return PersistencyLayer.getKnowledgeBase();
	}

}
