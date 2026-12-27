/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.login;

import com.top_logic.base.mail.MailText;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Name;

/**
 * Settings of signing in with a code sent by e-mail.
 */
public interface MailCodeConfig extends ConfigurationItem {

	/**
	 * Subject and content of the mail: <code>{0}</code> is the title of the application,
	 * <code>{1}</code> the code.
	 */
	@Name("text")
	@Mandatory
	MailText getText();

}
