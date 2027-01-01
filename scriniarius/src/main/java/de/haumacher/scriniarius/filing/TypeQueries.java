/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.util.Collection;
import java.util.Set;
import java.util.function.Function;

import com.top_logic.dob.meta.MOClass;
import com.top_logic.dob.meta.MORepository;
import com.top_logic.element.meta.AssociationStorage;
import com.top_logic.element.meta.AttributeOperations;
import com.top_logic.element.meta.kbbased.WrapperMetaAttributeUtil;
import com.top_logic.knowledge.search.Expression;
import com.top_logic.knowledge.search.SetExpression;
import com.top_logic.knowledge.service.BasicTypes;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeAssociation;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.TLAnnotations;

/**
 * The parts of a query that lets the database select objects by their type and by what they refer to.
 *
 * <p>
 * The database knows only what is committed.
 * </p>
 */
public final class TypeQueries {

	private TypeQueries() {
		// Static utility.
	}

	/** All objects of the type and of its subtypes, which are stored in the same table. */
	public static SetExpression allOfType(TLClass type) {
		MOClass table = table(type);
		return AttributeOperations.tableQuery(table, AttributeOperations.typesByTableName(type).getOrDefault(table.getName(), Set.of(type)));
	}

	/** What refers with the given reference to the given object, or to any if there is none. */
	public static SetExpression sources(TLStructuredTypePart reference, TLObject target) {
		return links(reference, destination -> target == null ? null : eqBinary(destination, literal(target.tHandle())));
	}

	/** What refers with the given reference to any of the given objects. */
	public static SetExpression sourcesOfAny(TLStructuredTypePart reference, Collection<TLObject> targets) {
		return links(reference, destination -> inLiteralSet(destination, targets.stream().map(TLObject::tHandle).toList()));
	}

	/**
	 * The given objects of the type, for {@link #sourcesOf}. For hundreds of them, that is faster than {@link #sourcesOfAny}: the database looks up each reference in the set instead of
	 * comparing it with one object after the other.
	 */
	public static SetExpression only(TLClass type, Collection<TLObject> objects) {
		return filter(allOf(table(type).getName()), inLiteralSet(identifier(), objects.stream().map(TLObject::tIdLocal).toList()));
	}

	/** What refers with the given reference to any object of the given set. */
	public static SetExpression sourcesOf(TLStructuredTypePart reference, SetExpression targets) {
		return links(reference, destination -> inSet(destination, targets));
	}

	private static SetExpression links(TLStructuredTypePart reference, Function<Expression, Expression> condition) {
		String table = ((AssociationStorage) reference.getStorageImplementation()).getTable();
		Expression link = eqBinary(reference(table, WrapperMetaAttributeUtil.META_ATTRIBUTE_ATTR),
			literal(reference.getDefinition().tHandle()));
		Expression restriction = condition.apply(reference(table, DBKnowledgeAssociation.REFERENCE_DEST_NAME));
		return map(filter(allOf(table), restriction == null ? link : and(link, restriction)),
			reference(table, DBKnowledgeAssociation.REFERENCE_SOURCE_NAME));
	}

	/** The revision that has created an object of the type, to order a query by it. */
	public static Expression createRevision(TLClass type) {
		return attribute(table(type).getName(), BasicTypes.REV_CREATE_ATTRIBUTE_NAME);
	}

	private static MOClass table(TLClass type) {
		MORepository tables = PersistencyLayer.getKnowledgeBase().getMORepository();
		return (MOClass) tables.getMetaObject(TLAnnotations.getTable(type));
	}

}
