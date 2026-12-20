package de.haumacher.scriniarius.webdav;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;

/**
 * Messages of the WebDAV endpoint.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Read files in a file manager
	 */
	public static ResKey PERMISSION_READ;

	/**
	 * @en A file manager on your computer shows what you may see in the application as folders and files, and opens the files. It cannot change anything.
	 */
	public static ResKey PERMISSION_READ_DESCRIPTION;

	/**
	 * @en Enter your login name and an access token as password.
	 */
	public static ResKey ERROR_NO_CREDENTIALS;

	/**
	 * @en The login name or the access token is not accepted here.
	 */
	public static ResKey ERROR_NOT_ACCEPTED;

	/**
	 * @en The access token does not allow to read files.
	 */
	public static ResKey ERROR_SCOPE_MISSING;

	/**
	 * @en The file access is switched off.
	 */
	public static ResKey ERROR_OFF;

	/**
	 * @en The file access is configured without a way to sign in.
	 */
	public static ResKey ERROR_NO_AUTHENTICATION;

	/**
	 * @en The way to sign in "{0}" of the file access is not available.
	 */
	public static ResKey1 ERROR_AUTHENTICATION_UNAVAILABLE__NAME;

	/**
	 * @en You are not signed in.
	 */
	public static ResKey ERROR_NO_ACCOUNT;

	/**
	 * @en File manager ({0})
	 */
	public static ResKey1 TOKEN_NAME__DATE;

	static {
		initConstants(I18NConstants.class);
	}
}
