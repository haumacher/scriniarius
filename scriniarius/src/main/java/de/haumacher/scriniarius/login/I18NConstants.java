/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.login;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;

/**
 * Messages of signing in with a code sent by e-mail.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Enter your user name or your e-mail address.
	 * @de Geben Sie Ihren Benutzernamen oder Ihre E-Mail-Adresse ein.
	 */
	public static ResKey ERROR_NO_NAME;

	/**
	 * @en If there is an account for your entry, a code has been sent to its e-mail address.
	 * @de Falls es zu Ihrer Eingabe ein Konto gibt, wurde ein Code an dessen E-Mail-Adresse gesendet.
	 */
	public static ResKey CODE_SENT;

	static {
		initConstants(I18NConstants.class);
	}
}
