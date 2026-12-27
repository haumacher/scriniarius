/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.List;
import java.util.Map;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.defaults.ClassDefault;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.view.command.ViewAction;
import com.top_logic.layout.view.command.WithValueArgument;
import com.top_logic.model.TLObject;

/**
 * Offers the folders a {@link MailboxTestJob} has found in the form the test was started from.
 */
@Label("Offer folders of a mailbox")
public class OfferFoldersAction implements ViewAction {

	/**
	 * Configuration options for {@link OfferFoldersAction}.
	 */
	public interface Config extends PolymorphicConfiguration<OfferFoldersAction>, WithValueArgument {

		@Override
		@ClassDefault(OfferFoldersAction.class)
		Class<? extends OfferFoldersAction> getImplementationClass();
	}

	/**
	 * Creates an {@link OfferFoldersAction} from configuration.
	 */
	@CalledByReflection
	public OfferFoldersAction(InstantiationContext context, Config config) {
		// Nothing to configure.
	}

	@Override
	public Object execute(ReactContext context, Object input) {
		TLObject settings = MailboxSettings.inForm(context);
		if (input instanceof Map<?, ?> result && MailboxSettings.isSettings(settings)) {
			settings.tUpdateByName(MailboxSettings.FOLDERS, List.copyOf((List<?>) result.get(MailboxTestJob.FOLDERS)));
		}
		return input;
	}

}
