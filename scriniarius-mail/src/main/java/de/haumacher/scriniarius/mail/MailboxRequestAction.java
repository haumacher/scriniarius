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
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * Takes what is entered in the form of a mailbox so far, for a {@link MailboxTestJob}, which its
 * follow-up actions start.
 *
 * <p>
 * The form is not stored: the folder, which it demands, is chosen after the test.
 * </p>
 */
@Label("Read settings of a mailbox")
public class MailboxRequestAction implements ViewAction {

	/**
	 * Configuration options for {@link MailboxRequestAction}.
	 */
	public interface Config extends PolymorphicConfiguration<MailboxRequestAction>, WithResultActions {

		@Override
		@ClassDefault(MailboxRequestAction.class)
		Class<? extends MailboxRequestAction> getImplementationClass();
	}

	/**
	 * Creates a {@link MailboxRequestAction} from configuration.
	 */
	@CalledByReflection
	public MailboxRequestAction(InstantiationContext context, Config config) {
		// Nothing to configure.
	}

	@Override
	public Object execute(ReactContext context, Object input) {
		MailFunctions.checkAdministrator();
		TLObject settings = MailboxSettings.inForm(context);
		if (!MailboxSettings.isSettings(settings)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_MAILBOX);
		}
		MailboxRequest entered = MailboxSettings.request(settings);
		return new MailboxRequest(entered.mailbox(), entered.name(), entered.server(), entered.effectivePassword(),
			entered.folder(), entered.target(), entered.kinds());
	}

}
