/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.deleted;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.dob.meta.MOClass;
import com.top_logic.element.meta.AssociationStorage;
import com.top_logic.element.meta.AttributeOperations;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.element.meta.kbbased.WrapperMetaAttributeUtil;
import com.top_logic.knowledge.objects.KnowledgeObject;
import com.top_logic.knowledge.search.BranchParam;
import com.top_logic.knowledge.search.Expression;
import com.top_logic.knowledge.search.RangeParam;
import com.top_logic.knowledge.search.SetExpression;
import com.top_logic.knowledge.service.BasicTypes;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeAssociation;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.TLAnnotations;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.impl.TransientObjectFactory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.tool.boundsec.BoundCommandGroup;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;

/**
 * TL-Script functions for the list of deleted documents.
 *
 * <p>
 * No role grants anything on the stored entries, so that no search, no query and no assistant comes across them. Only
 * these functions read them, and each checks the access to the area itself, whatever evaluation calls it. What they
 * hand out are transient copies.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class DeletedDocuments extends TLScriptFunctions {

	static final String AREA = "area";

	static final String NAME = "name";

	static final String DOCUMENT_DATE = "documentDate";

	static final String DELETED_BY = "deletedBy";

	static final String DELETED_AT = "deletedAt";

	/** The type of the entries and of their copies. */
	static final String TYPE = "scriniarius:DeletedDocument";

	/** How many others come back with the document, as a text. Only at the copies. */
	private static final String TOGETHER = "together";

	/** The identifier of the stored entry. Only at the copies. */
	private static final String ENTRY = "entry";

	/** What is stored of an entry and shown. */
	private static final List<String> STORED = List.of(NAME, DOCUMENT_DATE, DELETED_BY, DELETED_AT);

	private static final Comparator<TLObject> ORDER = Comparator.comparing(DeletedDocuments::revision).reversed()
		.thenComparing(entry -> String.valueOf(entry.tValueByName(NAME)));

	/**
	 * The documents of an area that were deleted and can be restored, the last one first.
	 *
	 * <p>
	 * A document whose deletion is older than the history of the application is not among them. The answer is a list of
	 * transient objects of the type <code>scriniarius:DeletedDocument</code>. It is empty if the current user has no access
	 * to the area.
	 * </p>
	 *
	 * @param area
	 *        The area the documents were in.
	 * @param limit
	 *        How many documents to answer at most.
	 */
	@Label("Deleted documents of an area")
	@SideEffectFree
	public static List<TLObject> deletedDocuments(@Mandatory TLObject area, @Mandatory int limit) {
		if (area == null || limit <= 0 || !mayAccess(area, SimpleBoundCommandGroup.READ)) {
			return List.of();
		}
		List<TLObject> entries = knowledgeBase().search(
			queryResolved(BranchParam.single, RangeParam.head, NO_QUERY_PARAMETERS, intersection(restorable(), inArea(area)),
				orderDesc(createRevision()), TLObject.class),
			revisionArgs().setStopRow(limit)).stream().filter(TLObject::tValid).toList();
		Map<Long, Integer> numbers = numbers(entries);
		List<TLObject> result = new ArrayList<>();
		try (PreloadContext context = new PreloadContext()) {
			// Otherwise each entry is read with a query of its own.
			STORED.forEach(name -> MetaElementUtil.preloadAttribute(context, entries, name));
			// The database knows no order within one change.
			for (TLObject entry : entries.stream().sorted(ORDER).toList()) {
				TLObject copy = TransientObjectFactory.INSTANCE.createObject(type());
				STORED.forEach(name -> copy.tUpdateByName(name, entry.tValueByName(name)));
				copy.tUpdateByName(TOGETHER, together(numbers.get(revision(entry)).intValue() - 1));
				copy.tUpdateByName(ENTRY, IdentifierUtil.toExternalForm(entry.tIdLocal()));
				result.add(copy);
			}
		}
		return result;
	}

	/**
	 * What restoring a deleted document does.
	 *
	 * <p>
	 * Nothing is changed. The answer is a dictionary: <code>refusal</code> is the reason why the document cannot be
	 * restored, or nothing if it can. <code>number</code> tells how many documents come back, since what was deleted
	 * together comes back together, and <code>message</code> says this and what the documents lose, or is nothing if a
	 * single document comes back as it was.
	 * </p>
	 *
	 * @param document
	 *        An entry of <code>scriniariusDeletedDocuments</code>.
	 */
	@Label("What restoring a deleted document does")
	@SideEffectFree
	public static Map<String, Object> restoreEffect(@Mandatory TLObject document) {
		return new Restoring(stored(document)).effect();
	}

	/**
	 * Restores a deleted document and everything that was deleted together with it.
	 *
	 * <p>
	 * It comes back with its files, dossiers, correspondent and tags, as far as these are still there. It fails if
	 * <code>scriniariusRestoreEffect</code> has a <code>refusal</code>, and answers the same as that otherwise.
	 * </p>
	 *
	 * @param document
	 *        An entry of <code>scriniariusDeletedDocuments</code>.
	 */
	@Label("Restore a deleted document")
	public static Map<String, Object> restore(@Mandatory TLObject document) {
		return new Restoring(stored(document)).restore();
	}

	private static String together(int others) {
		return others == 0 ? null : Resources.getInstance().getString(
			others == 1 ? I18NConstants.WITH_ANOTHER : I18NConstants.WITH_OTHERS__NUMBER.fill(Integer.valueOf(others)));
	}

	/** The stored entry of a copy, <code>null</code> if there is none any more or it belongs to a foreign area. */
	private static TLObject stored(TLObject copy) {
		if (copy == null || copy.tType() != type() || !(copy.tValueByName(ENTRY) instanceof String id)) {
			return null;
		}
		KnowledgeObject handle = knowledgeBase().getKnowledgeObject(table().getName(), IdentifierUtil.fromExternalForm(id));
		TLObject entry = handle == null ? null : handle.getWrapper();
		if (entry == null || entry.tType() != type() || revision(entry).longValue() <= oldestRevision()
			|| !mayAccess((TLObject) entry.tValueByName(AREA), SimpleBoundCommandGroup.READ)) {
			return null;
		}
		return entry;
	}

	/** Whether the current user has the right on the area, as {@link de.haumacher.scriniarius.area.AreaKeeper} asks it. */
	static boolean mayAccess(TLObject area, BoundCommandGroup right) {
		Person user = TLContext.currentUser();
		return user != null && ModelAccessRights.getInstance().isAllowed(user, area, right);
	}

	/** The change that has deleted the document of the entry. */
	static Long revision(TLObject entry) {
		return Long.valueOf(entry.tHandle().getCreateCommitNumber());
	}

	/** For each change of the given entries, how many documents it has deleted in the areas the user may access. */
	private static Map<Long, Integer> numbers(List<TLObject> entries) {
		Set<Long> revisions = entries.stream().map(DeletedDocuments::revision).collect(Collectors.toSet());
		if (revisions.isEmpty()) {
			return Map.of();
		}
		List<TLObject> together = knowledgeBase()
			.search(queryResolved(filter(allEntries(), inLiteralSet(createRevision(), revisions)), TLObject.class)).stream()
			.filter(TLObject::tValid).toList();
		Map<TLObject, Boolean> accessible = new HashMap<>();
		Map<Long, Integer> result = new HashMap<>();
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, together, AREA);
			for (TLObject entry : together) {
				TLObject area = (TLObject) entry.tValueByName(AREA);
				if (accessible.computeIfAbsent(area, x -> Boolean.valueOf(mayAccess(x, SimpleBoundCommandGroup.READ))).booleanValue()) {
					result.merge(revision(entry), Integer.valueOf(1), Integer::sum);
				}
			}
		}
		return result;
	}

	/** The entries whose documents cannot be restored any more. */
	static List<TLObject> lost() {
		return knowledgeBase()
			.search(queryResolved(filter(allEntries(), le(createRevision(), literal(Long.valueOf(oldestRevision())))), TLObject.class))
			.stream().filter(TLObject::tValid).toList();
	}

	/** The entries whose change can still be reverted: the state before it is known. */
	private static SetExpression restorable() {
		return filter(allEntries(), gt(createRevision(), literal(Long.valueOf(oldestRevision()))));
	}

	/**
	 * The oldest revision that is left. When the history is discarded up to a revision, that one stays, and whatever
	 * was created before is from then on created by it.
	 */
	private static long oldestRevision() {
		return HistoryUtils.getHistoryManager().getFirstRevision();
	}

	private static SetExpression allEntries() {
		return AttributeOperations.tableQuery(table(), Set.of(type()));
	}

	private static Expression createRevision() {
		return attribute(table().getName(), BasicTypes.REV_CREATE_ATTRIBUTE_NAME);
	}

	private static SetExpression inArea(TLObject area) {
		TLStructuredTypePart reference = type().getPartOrFail(AREA);
		String table = ((AssociationStorage) reference.getStorageImplementation()).getTable();
		Expression link = and(
			eqBinary(reference(table, WrapperMetaAttributeUtil.META_ATTRIBUTE_ATTR), literal(reference.getDefinition().tHandle())),
			eqBinary(reference(table, DBKnowledgeAssociation.REFERENCE_DEST_NAME), literal(area.tHandle())));
		return map(filter(allOf(table), link), reference(table, DBKnowledgeAssociation.REFERENCE_SOURCE_NAME));
	}

	static TLClass type() {
		return (TLClass) TLModelUtil.findType(TYPE);
	}

	private static MOClass table() {
		return (MOClass) knowledgeBase().getMORepository().getMetaObject(TLAnnotations.getTable(type()));
	}

	private static KnowledgeBase knowledgeBase() {
		return PersistencyLayer.getKnowledgeBase();
	}

}
