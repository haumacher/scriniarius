/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.deleted;

import java.util.List;

import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

/**
 * Deletes the entries of the documents that cannot be restored any more, since the history from before their deletion
 * was discarded.
 *
 * <p>
 * The history is discarded by a task of the scheduler, or by an administrator. Both restart the persistency layer
 * afterwards, and this service with it: it does its work whenever it has started. So it also does what is left if
 * the application was ended between the two.
 * </p>
 */
@ServiceDependencies({
	ModelService.Module.class,
	PersistencyLayer.Module.class,
})
@Label("Cleanup of the deleted documents")
public class EntryCleanup extends ConfiguredManagedClass<EntryCleanup.Config> {

	/**
	 * Configuration options for {@link EntryCleanup}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<EntryCleanup> {
		// No options.
	}

	private final Runnable _cleanUp = EntryCleanup::cleanUp;

	/**
	 * Creates an {@link EntryCleanup} from configuration.
	 */
	public EntryCleanup(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		// Deleting needs services that start after this one.
		ModuleUtil.INSTANCE.whenRunning(_cleanUp);
	}

	@Override
	protected void shutDown() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_cleanUp);
		super.shutDown();
	}

	private static void cleanUp() {
		ThreadContext.inSystemContext(EntryCleanup.class, () -> {
			List<TLObject> entries = DeletedDocuments.lost();
			if (entries.isEmpty()) {
				return;
			}
			KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
			try (Transaction tx = kb.beginTransaction(I18NConstants.TX_CLEANUP)) {
				kb.deleteAll(entries.stream().map(TLObject::tHandle).toList());
				tx.commit();
			}
			Logger.info("Removed " + entries.size()
				+ " deleted documents from the list, since the history they would be restored from was discarded.",
				EntryCleanup.class);
		});
	}

	/**
	 * Module of the {@link EntryCleanup}.
	 */
	public static final class Module extends TypedRuntimeModule<EntryCleanup> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<EntryCleanup> getImplementation() {
			return EntryCleanup.class;
		}
	}

}
