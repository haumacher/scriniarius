/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.defaults.ClassDefault;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.view.command.ViewAction;
import com.top_logic.layout.view.command.WithResultActions;
import com.top_logic.layout.view.command.WithValueArgument;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * Creates or changes a mailbox from the settings an administrator has entered, and has it checked.
 *
 * <p>
 * The input is the <code>mailbox:Settings</code> of the dialog, for example as the result of an
 * enclosing <code>&lt;store-form-state&gt;</code>. The result is the mailbox.
 * </p>
 *
 * <p>
 * This is the only way to a stored password. No TL-Script function stores one: a script may be written
 * by an agent that acts on a prompt of somebody else.
 * </p>
 */
@Label("Store mailbox")
public class StoreMailboxAction implements ViewAction {

	/**
	 * Configuration options for {@link StoreMailboxAction}.
	 */
	public interface Config extends PolymorphicConfiguration<StoreMailboxAction>, WithValueArgument, WithResultActions {

		@Override
		@ClassDefault(StoreMailboxAction.class)
		Class<? extends StoreMailboxAction> getImplementationClass();
	}

	/**
	 * Creates a {@link StoreMailboxAction} from configuration.
	 */
	@CalledByReflection
	public StoreMailboxAction(InstantiationContext context, Config config) {
		// Nothing to configure.
	}

	@Override
	public Object execute(ReactContext context, Object input) {
		if (!MailboxSettings.isSettings(input)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_MAILBOX);
		}
		TLObject settings = (TLObject) input;
		TLObject result = store(settings);
		// After a failure it stays, so that it need not be entered again.
		MailboxSettings.forgetPassword(context, settings);
		return result;
	}

	/** Stores the given settings, if an administrator does so. */
	static TLObject store(TLObject settings) {
		MailFunctions.checkAdministrator();
		MailboxRequest request = MailboxSettings.request(settings);
		if (request.name() == null || request.folder() == null || request.target() == null || request.kinds().isEmpty()) {
			throw new TopLogicException(I18NConstants.ERROR_INCOMPLETE);
		}
		TLObject result = Mailboxes.store(request);
		MailboxService.getInstance().checkNow(result);
		return result;
	}

	/** Changes the input of the form. */
	@Override
	public boolean changesViewState() {
		return true;
	}

}
