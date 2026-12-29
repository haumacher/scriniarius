/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;
import java.util.stream.Stream;

import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.knowledge.objects.KnowledgeAssociation;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.knowledge.service.event.ModificationListener;
import com.top_logic.knowledge.service.event.PendingChanges;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

/**
 * Books the interest the statements of lenders tell, whatever changes: the statement, the loan, a payment, or what is known of the
 * account it is paid from.
 *
 * <p>
 * That depends on what the handlers of the model do in the same commit, e.g. on the payments that are assigned by themselves. This
 * listener is registered after the {@link ModelService}, so that its {@link Modification} runs after all of them. See
 * {@link Loans#settle()} for what is done and what it costs.
 * </p>
 */
@ServiceDependencies({
	ModelService.Module.class,
	PersistencyLayer.Module.class,
})
@Label("Statements of loans")
public class LoanStatements extends ConfiguredManagedClass<LoanStatements.Config> implements ModificationListener {

	/**
	 * Configuration options for {@link LoanStatements}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<LoanStatements> {
		// No options.
	}

	/** The module of the types of the archive. */
	private static final String MODULE = "scriniarius";

	private KnowledgeBase _kb;

	/**
	 * Creates a {@link LoanStatements} from configuration.
	 */
	public LoanStatements(InstantiationContext context, Config config) {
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

	@Override
	public Modification createModification(KnowledgeBase kb, CommitActions commit, PendingChanges changes) {
		// What was removed may have lost its type already, and a removed link says nothing about it.
		boolean isRelevant = !changes.getRemoved().isEmpty()
			|| Stream.of(changes.getCreated().values(), changes.getUpdated().values()).flatMap(Collection::stream).anyMatch(LoanStatements::isOfArchive);
		return isRelevant ? Loans::settle : Modification.NONE;
	}

	/** Whether the change may be one of the archive, and not one of a session, a run of the assistant and so on. */
	private static boolean isOfArchive(KnowledgeItem item) {
		// A link, e.g. between a document and its dossier, does not tell what it is of.
		return item instanceof KnowledgeAssociation || item.getWrapper() instanceof TLObject object && object.tType() instanceof TLClass type && MODULE.equals(type.getModule().getName());
	}

	@Override
	public Modification notifyUpcomingDeletion(KnowledgeBase kb, CommitActions commit, KnowledgeItem item) {
		return Modification.NONE;
	}

	/**
	 * Module of the {@link LoanStatements}.
	 */
	public static final class Module extends TypedRuntimeModule<LoanStatements> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<LoanStatements> getImplementation() {
			return LoanStatements.class;
		}
	}

}
