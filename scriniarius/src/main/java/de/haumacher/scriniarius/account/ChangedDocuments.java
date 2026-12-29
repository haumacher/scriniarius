/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.dob.identifier.ObjectKey;
import com.top_logic.knowledge.objects.KnowledgeAssociation;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeAssociation;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.knowledge.service.event.ModificationListener;
import com.top_logic.knowledge.service.event.PendingChanges;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

/**
 * Knows which documents a commit changes, before the first handler of the model is called.
 *
 * <p>
 * The handlers are called for one invoice after the other. What all of them need from the database can be read at once this
 * way, see {@link AutomaticAssignment}.
 * </p>
 */
@ServiceDependencies({
	ModelService.Module.class,
	PersistencyLayer.Module.class,
})
@Label("Documents changed together")
public class ChangedDocuments extends ConfiguredManagedClass<ChangedDocuments.Config> implements ModificationListener {

	/**
	 * Configuration options for {@link ChangedDocuments}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<ChangedDocuments> {
		// No options.
	}

	private static final Map<CommitActions, Set<TLObject>> BY_COMMIT = Collections.synchronizedMap(new WeakHashMap<>());

	private KnowledgeBase _kb;

	/**
	 * Creates a {@link ChangedDocuments} from configuration.
	 */
	public ChangedDocuments(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		_kb = PersistencyLayer.getKnowledgeBase();
		_kb.addModificationListener(this);
	}

	@Override
	protected void shutDown() {
		_kb.removeModificationListener(this);
		super.shutDown();
	}

	/** The new documents and those with a changed value or a changed reference, e.g. to a dossier. */
	static Collection<TLObject> of(CommitActions commit) {
		return BY_COMMIT.getOrDefault(commit, Set.of()).stream().filter(TLObject::tValid).toList();
	}

	@Override
	public Modification createModification(KnowledgeBase kb, CommitActions commit, PendingChanges changes) {
		Set<TLObject> documents = new LinkedHashSet<>();
		changes.getCreated().values().forEach(item -> add(documents, item, changes, false));
		changes.getUpdated().values().forEach(item -> add(documents, item, changes, false));
		changes.getRemoved().values().forEach(item -> add(documents, item, changes, true));
		if (documents.size() > 1) {
			BY_COMMIT.put(commit, documents);
			commit.afterCommit(event -> BY_COMMIT.remove(commit));
		}
		return Modification.NONE;
	}

	private static void add(Set<TLObject> documents, KnowledgeItem item, PendingChanges changes, boolean removed) {
		KnowledgeItem changed = item;
		if (item instanceof KnowledgeAssociation) {
			Object source = removed ? changes.getCommittedValue(item, DBKnowledgeAssociation.REFERENCE_SOURCE_NAME)
				: item.getAttributeValue(DBKnowledgeAssociation.REFERENCE_SOURCE_NAME);
			// Of a removed link, the key of the object may be all there is.
			changed = source instanceof ObjectKey key ? item.getKnowledgeBase().resolveObjectKey(key) : (KnowledgeItem) source;
		} else if (removed) {
			return;
		}
		if (changed != null && changed.isAlive() && changed.getWrapper() instanceof TLObject object && OpenInvoices.isDocument(object)) {
			documents.add(object);
		}
	}

	@Override
	public Modification notifyUpcomingDeletion(KnowledgeBase kb, CommitActions commit, KnowledgeItem item) {
		return Modification.NONE;
	}

	/**
	 * Module of the {@link ChangedDocuments}.
	 */
	public static final class Module extends TypedRuntimeModule<ChangedDocuments> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<ChangedDocuments> getImplementation() {
			return ChangedDocuments.class;
		}
	}

}
