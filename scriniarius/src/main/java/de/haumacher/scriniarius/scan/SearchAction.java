/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.defaults.ClassDefault;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.view.command.ActionArguments;
import com.top_logic.layout.view.command.Continuation;
import com.top_logic.layout.view.job.StartJobAction;

/**
 * Starts a job like {@link StartJobAction}, but does not let the command wait for its end.
 *
 * <p>
 * A command waiting for a job keeps the dialog open it was started in. The search for scanners only
 * shows its result, so the dialog can be closed while it runs.
 * </p>
 */
public class SearchAction extends StartJobAction {

	/**
	 * Configuration of {@link SearchAction}.
	 */
	public interface Config extends StartJobAction.Config {

		@Override
		@ClassDefault(SearchAction.class)
		Class<? extends StartJobAction> getImplementationClass();

	}

	/** Nobody waits for the end of the job. */
	private static final Continuation NOBODY = new Continuation() {
		@Override
		public void resume(Object value) {
			// Nothing to continue.
		}

		@Override
		public void abort() {
			// Nothing to give up.
		}

		@Override
		public void onAbort(Runnable compensation) {
			// Nothing to take back.
		}
	};

	/**
	 * Creates a {@link SearchAction} from configuration.
	 */
	@CalledByReflection
	public SearchAction(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public void execute(ReactContext context, ActionArguments arguments, Continuation continuation) {
		super.execute(context, arguments, NOBODY);
		continuation.resume(null);
	}

}
