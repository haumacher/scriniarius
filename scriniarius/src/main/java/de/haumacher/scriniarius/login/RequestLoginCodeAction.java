/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.login;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.config.annotation.defaults.ClassDefault;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.view.command.ViewAction;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * Mails a code to sign in with, for the user name or the e-mail address entered in the form.
 *
 * @see MailCodeLogin
 */
public class RequestLoginCodeAction implements ViewAction {

	/** Attribute of the model of the form with the user name or the e-mail address. */
	private static final String ENTRY = "username";

	/**
	 * Configuration of a {@link RequestLoginCodeAction}.
	 */
	@TagName("request-login-code")
	public interface Config extends PolymorphicConfiguration<RequestLoginCodeAction> {

		@Override
		@ClassDefault(RequestLoginCodeAction.class)
		Class<? extends RequestLoginCodeAction> getImplementationClass();
	}

	/**
	 * Creates a {@link RequestLoginCodeAction} from configuration.
	 */
	@CalledByReflection
	public RequestLoginCodeAction(InstantiationContext context, Config config) {
		// Nothing to configure.
	}

	@Override
	public Object execute(ReactContext context, Object input) {
		Object entry = ((TLObject) input).tValueByName(ENTRY);
		if (entry == null || entry.toString().isBlank()) {
			throw new TopLogicException(I18NConstants.ERROR_NO_NAME);
		}
		MailCodeLogin.requestCode(context, entry.toString());
		return input;
	}

	/** Opens the dialog for the code. */
	@Override
	public boolean changesViewState() {
		return true;
	}

}
