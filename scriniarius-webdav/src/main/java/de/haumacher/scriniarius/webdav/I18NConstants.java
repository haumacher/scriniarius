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
	 * @en Read and change files in a file manager
	 */
	public static ResKey PERMISSION_WRITE;

	/**
	 * @en A file manager on your computer shows what you may see in the application as folders and files, and may add, move, rename and delete what you may change in the application.
	 */
	public static ResKey PERMISSION_WRITE_DESCRIPTION;

	/**
	 * @en The access token does not allow to change files.
	 */
	public static ResKey ERROR_WRITE_SCOPE_MISSING;

	/**
	 * @en This cannot be changed in a file manager.
	 */
	public static ResKey ERROR_NOT_CHANGEABLE;

	/**
	 * @en Added the file "{0}" in a file manager.
	 */
	public static ResKey1 TX_CREATE_FILE__NAME;

	/**
	 * @en Overwrote the file "{0}" in a file manager.
	 */
	public static ResKey1 TX_WRITE_FILE__NAME;

	/**
	 * @en Created the folder "{0}" in a file manager.
	 */
	public static ResKey1 TX_CREATE_FOLDER__NAME;

	/**
	 * @en Moved "{0}" in a file manager.
	 */
	public static ResKey1 TX_MOVE__NAME;

	/**
	 * @en Copied "{0}" in a file manager.
	 */
	public static ResKey1 TX_COPY__NAME;

	/**
	 * @en Deleted "{0}" in a file manager.
	 */
	public static ResKey1 TX_DELETE__NAME;

	/**
	 * @en Processed a file added in a file manager.
	 */
	public static ResKey TX_PROCESS;

	/**
	 * @en File manager, with changes ({0})
	 */
	public static ResKey1 TOKEN_NAME_WRITE__DATE;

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
	 * @en App sending files ({0})
	 */
	public static ResKey1 TOKEN_NAME_APP__DATE;

	/**
	 * @en The application lets nothing be changed through the file access, so no app can send
	 *     files to it.
	 */
	public static ResKey ERROR_NOT_WRITABLE;

	/**
	 * @en The QR code could not be drawn.
	 */
	public static ResKey ERROR_QR_CODE;

	/**
	 * @en File manager ({0})
	 */
	public static ResKey1 TOKEN_NAME__DATE;

	static {
		initConstants(I18NConstants.class);
	}
}
