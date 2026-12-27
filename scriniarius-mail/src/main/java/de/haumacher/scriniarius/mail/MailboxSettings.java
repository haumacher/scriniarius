/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import com.top_logic.base.security.util.Password;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.form.FormControl;
import com.top_logic.layout.view.form.FormModel;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.error.TopLogicException;

/**
 * The transient objects of the type <code>mailbox:Settings</code>, which the dialog for a mailbox
 * edits.
 */
final class MailboxSettings {

	private static final String TYPE = "mailbox:Settings";

	private static final String MAILBOX = "mailbox";

	private static final String PASSWORD = "password";

	/** Attribute: the folders to choose from. */
	static final String FOLDERS = "folders";

	private MailboxSettings() {
		// No instances.
	}

	/** Whether the object has what is entered for a mailbox. */
	static boolean isSettings(Object object) {
		return object instanceof TLObject settings && settings.tType() != null
			&& TYPE.equals(TLModelUtil.qualifiedName(settings.tType()));
	}

	/** The mailbox that is changed, <code>null</code> for a new one. */
	static TLObject mailbox(TLObject settings) {
		return isSettings(settings) ? (TLObject) settings.tValueByName(MAILBOX) : null;
	}

	/**
	 * What was entered so far.
	 *
	 * @throws TopLogicException
	 *         If the server or the login name is missing.
	 */
	static MailboxRequest request(TLObject settings) {
		MailServer server = Mailboxes.server(settings);
		if (server == null) {
			throw new TopLogicException(I18NConstants.ERROR_SERVER_MISSING);
		}
		Password password = (Password) settings.tValueByName(PASSWORD);
		return new MailboxRequest(mailbox(settings), (String) settings.tValueByName(Mailboxes.NAME), server,
			password == null ? null : password.decrypt(), (String) settings.tValueByName(Mailboxes.FOLDER),
			(TLObject) settings.tValueByName(Mailboxes.TARGET), Mailboxes.kinds(settings));
	}

	/** The object with the input of the form an action runs in. */
	static TLObject inForm(ReactContext context) {
		FormControl form = form(context);
		return form == null ? null : form.getOverlay();
	}

	/** Takes the password away from the given object and from the form it was entered in. */
	static void forgetPassword(ReactContext context, TLObject settings) {
		settings.tUpdateByName(PASSWORD, null);
		TLObject overlay = inForm(context);
		if (overlay != null) {
			overlay.tUpdateByName(PASSWORD, null);
		}
	}

	private static FormControl form(ReactContext context) {
		FormModel formModel = context instanceof ViewContext view ? view.getFormModel() : null;
		return formModel == null ? null : formModel.getCommandForm();
	}

}
