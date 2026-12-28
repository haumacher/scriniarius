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
	 * @en Took the file "{0}" from the inbox folder.
	 */
	public static ResKey1 TX_TAKE_FILE__NAME;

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
	 * @en File manager, with changes ({0})
	 */
	public static ResKey1 TOKEN_NAME_WRITE__DATE;

	/**
	 * @en Enter your login name and an access token as password.
	 */
	public static ResKey ERROR_NO_CREDENTIALS;

	/**
	 * @en The access token does not allow to read files.
	 */
	public static ResKey ERROR_SCOPE_MISSING;

	/**
	 * @en The file access is switched off.
	 */
	public static ResKey ERROR_OFF;

	/**
	 * @en The application is being maintained. Try again in a few minutes.
	 */
	public static ResKey ERROR_MAINTENANCE;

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
	 * @en The file is in use by another program or device. Try again later: if the device is gone, the file is free after ten minutes.
	 * @de Ein anderes Programm oder Gerät arbeitet gerade mit der Datei. Versuchen Sie es später erneut: Ist das Gerät nicht mehr da, ist die Datei nach zehn Minuten frei.
	 */
	public static ResKey ERROR_LOCKED;

	/**
	 * @en Only a single file can be locked, and only for one program at a time.
	 * @de Sperren lässt sich nur eine einzelne Datei, und nur für ein Programm zugleich.
	 */
	public static ResKey ERROR_LOCK_KIND;

	/**
	 * @en The file is not as the program expects it: it was changed meanwhile. Open it again before you save.
	 * @de Die Datei ist nicht so, wie das Programm sie erwartet: Sie wurde inzwischen geändert. Öffnen Sie sie erneut, bevor Sie speichern.
	 */
	public static ResKey ERROR_CHANGED_MEANWHILE;

	/**
	 * @en There is something of this name already.
	 * @de Unter diesem Namen gibt es schon etwas.
	 */
	public static ResKey ERROR_NAME_TAKEN;

	/**
	 * @en The condition the program sent with its request cannot be read.
	 * @de Die Bedingung, die das Programm mitgeschickt hat, ist nicht lesbar.
	 */
	public static ResKey ERROR_MALFORMED_CONDITION;

	/**
	 * @en What the program sent with its request cannot be read.
	 * @de Was das Programm mit seiner Anfrage geschickt hat, ist nicht lesbar.
	 */
	public static ResKey ERROR_MALFORMED_BODY;

	/**
	 * @en The folder is not there.
	 * @de Den Ordner gibt es nicht.
	 */
	public static ResKey ERROR_NO_FOLDER;

	/**
	 * @en The file arrived incompletely and was not stored.
	 * @de Die Datei kam unvollständig an und wurde nicht gespeichert.
	 */
	public static ResKey ERROR_INCOMPLETE;

	/**
	 * @en There is no room left for your temporary files. Delete some, or try again in an hour.
	 * @de Für Ihre temporären Dateien ist kein Platz mehr. Löschen Sie einige, oder versuchen Sie es in einer Stunde erneut.
	 */
	public static ResKey ERROR_NO_ROOM;

	/**
	 * @en Your programs keep too many files open or in progress at the same time. Try again later.
	 * @de Ihre Programme haben zu viele Dateien gleichzeitig in Arbeit. Versuchen Sie es später erneut.
	 */
	public static ResKey ERROR_TOO_MANY;

	/**
	 * @en File manager ({0})
	 */
	public static ResKey1 TOKEN_NAME__DATE;

	static {
		initConstants(I18NConstants.class);
	}
}
