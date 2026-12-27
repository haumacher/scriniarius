/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Messages of the mailboxes.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Received an attachment through the mailbox "{0}".
	 * @de Anhang über das Postfach „{0}“ empfangen.
	 */
	public static ResKey1 TX_RECEIVE_ATTACHMENT__NAME;

	/**
	 * @en Set up the mailbox "{0}".
	 * @de Postfach „{0}“ eingerichtet.
	 */
	public static ResKey1 TX_CREATE_MAILBOX__NAME;

	/**
	 * @en Changed the mailbox "{0}".
	 * @de Postfach „{0}“ geändert.
	 */
	public static ResKey1 TX_CHANGE_MAILBOX__NAME;

	/**
	 * @en Deleted the mailbox "{0}".
	 * @de Postfach „{0}“ gelöscht.
	 */
	public static ResKey1 TX_DELETE_MAILBOX__NAME;

	/**
	 * @en Recorded the result of the check of the mailbox "{0}".
	 * @de Ergebnis des Abrufs des Postfachs „{0}“ vermerkt.
	 */
	public static ResKey1 TX_PROBLEM__NAME;

	/**
	 * @en Processed
	 * @de Verarbeitet
	 */
	public static ResKey FOLDER_PROCESSED;

	/**
	 * @en Not taken
	 * @de Nicht übernommen
	 */
	public static ResKey FOLDER_NOT_TAKEN;

	/**
	 * @en Attachment
	 * @de Anhang
	 */
	public static ResKey UNNAMED;

	/**
	 * @en The sign-in at {0} as {1} works. Choose the folder.
	 * @de Die Anmeldung bei {0} als {1} funktioniert. Wählen Sie den Ordner.
	 */
	public static ResKey2 TEST_SUCCEEDED__SERVER_LOGIN;

	/**
	 * @en Only an administrator may set up mailboxes.
	 * @de Nur ein Administrator darf Postfächer einrichten.
	 */
	public static ResKey ERROR_NO_ADMINISTRATOR;

	/**
	 * @en This is no mailbox, or it was deleted.
	 * @de Das ist kein Postfach, oder es wurde gelöscht.
	 */
	public static ResKey ERROR_NO_MAILBOX;

	/**
	 * @en Enter the name, the folder, where the attachments go, and which files are taken.
	 * @de Geben Sie den Namen, den Ordner, das Ziel der Anhänge und die übernommenen Dateien an.
	 */
	public static ResKey ERROR_INCOMPLETE;

	/**
	 * @en Enter the server, the port, the encryption and the login name.
	 * @de Geben Sie den Server, den Port, die Verschlüsselung und den Anmeldenamen ein.
	 */
	public static ResKey ERROR_SERVER_MISSING;

	/**
	 * @en Enter only the name of the server, such as imap.example.com.
	 * @de Geben Sie nur den Namen des Servers ein, etwa imap.example.com.
	 */
	public static ResKey ERROR_SERVER_NOT_VALID;

	/**
	 * @en The name, the login name or the folder contains characters that are not allowed.
	 * @de Der Name, der Anmeldename oder der Ordner enthält unzulässige Zeichen.
	 */
	public static ResKey ERROR_CONTROL_CHARACTERS;

	/**
	 * @en Enter the password.
	 * @de Geben Sie das Passwort ein.
	 */
	public static ResKey ERROR_PASSWORD_MISSING;

	/**
	 * @en The server or the login name has changed. Enter the password again.
	 * @de Der Server oder der Anmeldename hat sich geändert. Geben Sie das Passwort erneut ein.
	 */
	public static ResKey ERROR_PASSWORD_AGAIN;

	/**
	 * @en The mailbox "{0}" already takes the mails of this folder.
	 * @de Das Postfach „{0}“ übernimmt die E-Mails dieses Ordners bereits.
	 */
	public static ResKey1 ERROR_FOLDER_IN_USE__NAME;

	/**
	 * @en The mailbox "{0}" uses one of these folders for the mails that are done.
	 * @de Das Postfach „{0}“ nutzt einen dieser Ordner für die erledigten E-Mails.
	 */
	public static ResKey1 ERROR_RESULT_FOLDER__NAME;

	/**
	 * @en The password cannot be stored encrypted: {0}
	 * @de Das Passwort kann nicht verschlüsselt gespeichert werden: {0}
	 */
	public static ResKey1 ERROR_NO_KEY__REASON;

	/**
	 * @en The server refuses the login name or the password.
	 * @de Der Server lehnt den Anmeldenamen oder das Passwort ab.
	 */
	public static ResKey PROBLEM_SIGN_IN;

	/**
	 * @en The server refuses the login name or the password. It says: {0}
	 * @de Der Server lehnt den Anmeldenamen oder das Passwort ab. Er meldet: {0}
	 */
	public static ResKey1 PROBLEM_SIGN_IN__TEXT;

	/**
	 * @en The certificate of the server {0} is not valid for this name or not trusted. The password was not sent.
	 * @de Das Zertifikat des Servers {0} gilt nicht für diesen Namen oder ist nicht vertrauenswürdig. Das Passwort wurde nicht gesendet.
	 */
	public static ResKey1 PROBLEM_CERTIFICATE__SERVER;

	/**
	 * @en An encrypted connection to the server is not possible. Check the port and the encryption.
	 * @de Eine verschlüsselte Verbindung zum Server ist nicht möglich. Prüfen Sie den Port und die Verschlüsselung.
	 */
	public static ResKey PROBLEM_ENCRYPTION;

	/**
	 * @en The server does not offer STARTTLS. The password was not sent.
	 * @de Der Server bietet kein STARTTLS an. Das Passwort wurde nicht gesendet.
	 */
	public static ResKey PROBLEM_NO_STARTTLS;

	/**
	 * @en The server accepts no sign-in with a password over this connection.
	 * @de Der Server nimmt über diese Verbindung keine Anmeldung mit Passwort an.
	 */
	public static ResKey PROBLEM_NO_LOGIN;

	/**
	 * @en The server {0} was not found.
	 * @de Der Server {0} wurde nicht gefunden.
	 */
	public static ResKey1 PROBLEM_UNKNOWN_SERVER__SERVER;

	/**
	 * @en The server {0} does not answer.
	 * @de Der Server {0} antwortet nicht.
	 */
	public static ResKey1 PROBLEM_NO_ANSWER__SERVER;

	/**
	 * @en The server {0} is not reachable at the port {1}.
	 * @de Der Server {0} ist am Port {1} nicht erreichbar.
	 */
	public static ResKey2 PROBLEM_NOT_REACHABLE__SERVER_PORT;

	/**
	 * @en The connection to the server broke off, or the server did not do what was asked.
	 * @de Die Verbindung zum Server ist abgebrochen, oder der Server hat eine Anfrage nicht ausgeführt.
	 */
	public static ResKey PROBLEM_CONNECTION;

	/**
	 * @en The mailbox has no folder "{0}".
	 * @de Das Postfach hat keinen Ordner „{0}“.
	 */
	public static ResKey1 PROBLEM_FOLDER_MISSING__FOLDER;

	/**
	 * @en The server allows no changes in the folder "{0}", so its mails cannot be moved.
	 * @de Der Server erlaubt im Ordner „{0}“ keine Änderungen, daher lassen sich die E-Mails nicht verschieben.
	 */
	public static ResKey1 PROBLEM_READ_ONLY__FOLDER;

	/**
	 * @en The server does not create the folder "{1}" below "{0}". Choose another folder.
	 * @de Der Server legt unter „{0}“ keinen Ordner „{1}“ an. Wählen Sie einen anderen Ordner.
	 */
	public static ResKey2 PROBLEM_NO_SUBFOLDER__FOLDER_NAME;

	/**
	 * @en The server can neither move a single mail (MOVE) nor remove a single one (UIDPLUS). Mails cannot be taken from this mailbox.
	 * @de Der Server kann eine einzelne E-Mail weder verschieben (MOVE) noch entfernen (UIDPLUS). Aus diesem Postfach lassen sich keine E-Mails übernehmen.
	 */
	public static ResKey PROBLEM_NO_MOVE;

	/**
	 * @en The stored password cannot be read. Enter it again.
	 * @de Das gespeicherte Passwort ist nicht lesbar. Geben Sie es erneut ein.
	 */
	public static ResKey PROBLEM_PASSWORD_UNREADABLE;

	/**
	 * @en At least one mail could not be processed and stays in the folder. It is tried again.
	 * @de Mindestens eine E-Mail konnte nicht verarbeitet werden und bleibt im Ordner. Es wird erneut versucht.
	 */
	public static ResKey PROBLEM_MAIL_STAYS;

	/**
	 * @en The check failed. The log of the application tells more.
	 * @de Der Abruf ist gescheitert. Mehr steht im Protokoll der Anwendung.
	 */
	public static ResKey PROBLEM_INTERNAL;

	static {
		initConstants(I18NConstants.class);
	}

}
