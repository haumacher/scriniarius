package de.haumacher.scriniarius.scan.inbox;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Messages of the scan inbox.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Hand in scans
	 * @de Scans einliefern
	 */
	public static ResKey PERMISSION_SUBMIT;

	/**
	 * @en A scan app such as ScanMe hands scanned pages to the application as you, and scans with its scanners when you ask for it in the application.
	 * @de Eine Scan-App wie ScanMe liefert gescannte Seiten in Ihrem Namen an die Anwendung und scannt mit ihren Scannern, wenn Sie das in der Anwendung auslösen.
	 */
	public static ResKey PERMISSION_SUBMIT_DESCRIPTION;

	/**
	 * @en The request carries no access token.
	 * @de Die Anfrage enthält kein Zugriffstoken.
	 */
	public static ResKey ERROR_NO_TOKEN;

	/**
	 * @en The access token is not accepted here.
	 * @de Das Zugriffstoken wird hier nicht akzeptiert.
	 */
	public static ResKey ERROR_TOKEN_NOT_ACCEPTED;

	/**
	 * @en The access token has expired.
	 * @de Das Zugriffstoken ist abgelaufen.
	 */
	public static ResKey ERROR_TOKEN_EXPIRED;

	/**
	 * @en The application accepts no scans: no way to sign in is configured for the scan inbox.
	 * @de Die Anwendung nimmt keine Scans an: Für den Scan-Eingang ist keine Anmeldung konfiguriert.
	 */
	public static ResKey ERROR_NO_AUTHENTICATION;

	/**
	 * @en The way to sign in "{0}" of the scan inbox is not available.
	 * @de Die Anmeldung "{0}" des Scan-Eingangs ist nicht verfügbar.
	 */
	public static ResKey1 ERROR_AUTHENTICATION_UNAVAILABLE__NAME;

	/**
	 * @en The scan inbox is switched off.
	 * @de Der Scan-Eingang ist abgeschaltet.
	 */
	public static ResKey ERROR_INBOX_OFF;

	/**
	 * @en The access token names no account.
	 * @de Das Zugriffstoken benennt kein Konto.
	 */
	public static ResKey ERROR_NO_ACCOUNT;

	/**
	 * @en The access token does not allow to hand in scans.
	 * @de Das Zugriffstoken erlaubt nicht, Scans einzuliefern.
	 */
	public static ResKey ERROR_SCOPE_MISSING;

	/**
	 * @en There is nothing at this address.
	 * @de Unter dieser Adresse gibt es nichts.
	 */
	public static ResKey ERROR_NO_SUCH_PATH;

	/**
	 * @en The message cannot be read: {0}
	 * @de Die Nachricht kann nicht gelesen werden: {0}
	 */
	public static ResKey1 ERROR_MESSAGE_UNREADABLE__MSG;

	/**
	 * @en The value "{0}" is missing.
	 * @de Der Wert "{0}" fehlt.
	 */
	public static ResKey1 ERROR_VALUE_MISSING__NAME;

	/**
	 * @en The value "{1}" of "{0}" is not allowed.
	 * @de Der Wert "{1}" für "{0}" ist nicht erlaubt.
	 */
	public static ResKey2 ERROR_VALUE_INVALID__NAME_VALUE;

	/**
	 * @en This device is not connected to your account.
	 * @de Dieses Gerät ist nicht mit Ihrem Konto verbunden.
	 */
	public static ResKey ERROR_NO_SUCH_DEVICE;

	/**
	 * @en This place for a scan does not exist, or you may not use it.
	 * @de Diesen Ablageort für einen Scan gibt es nicht, oder Sie dürfen ihn nicht verwenden.
	 */
	public static ResKey ERROR_NO_SUCH_TARGET;

	/**
	 * @en The scan is not known. It may have been given up because nothing was sent for too long.
	 * @de Der Scan ist nicht bekannt. Möglicherweise wurde er aufgegeben, weil zu lange nichts gesendet wurde.
	 */
	public static ResKey ERROR_NO_SUCH_SUBMISSION;

	/**
	 * @en The scan request is not known.
	 * @de Der Scan-Auftrag ist nicht bekannt.
	 */
	public static ResKey ERROR_NO_SUCH_JOB;

	/**
	 * @en The scan request is answered already or was given up.
	 * @de Der Scan-Auftrag ist bereits beantwortet oder wurde aufgegeben.
	 */
	public static ResKey ERROR_JOB_NOT_OPEN;

	/**
	 * @en The scan is closed already.
	 * @de Der Scan ist bereits abgeschlossen.
	 */
	public static ResKey ERROR_SUBMISSION_NOT_OPEN;

	/**
	 * @en The scan has no pages.
	 * @de Der Scan hat keine Seiten.
	 */
	public static ResKey ERROR_NO_PAGES;

	/**
	 * @en Page {0} of the scan is missing.
	 * @de Seite {0} des Scans fehlt.
	 */
	public static ResKey1 ERROR_PAGE_MISSING__NUMBER;

	/**
	 * @en A PDF file must be the only page of a scan, and cannot answer a scan request.
	 * @de Eine PDF-Datei muss die einzige Seite eines Scans sein und kann keinen Scan-Auftrag beantworten.
	 */
	public static ResKey ERROR_PDF_NOT_ALONE;

	/**
	 * @en The page is too large: at most {0} bytes are accepted.
	 * @de Die Seite ist zu groß: Es werden höchstens {0} Byte angenommen.
	 */
	public static ResKey1 ERROR_PAGE_TOO_LARGE__MAX;

	/**
	 * @en The scan is too large: at most {0} pages and {1} bytes are accepted.
	 * @de Der Scan ist zu groß: Es werden höchstens {0} Seiten und {1} Byte angenommen.
	 */
	public static ResKey2 ERROR_SCAN_TOO_LARGE__PAGES_BYTES;

	/**
	 * @en Pages of the type "{0}" are not accepted.
	 * @de Seiten vom Typ "{0}" werden nicht angenommen.
	 */
	public static ResKey1 ERROR_PAGE_TYPE__TYPE;

	/**
	 * @en The application does not know what to do with a scan: nothing is configured for the scan inbox.
	 * @de Die Anwendung weiß nicht, was sie mit einem Scan tun soll: Für den Scan-Eingang ist nichts konfiguriert.
	 */
	public static ResKey ERROR_NO_HANDLER;

	/**
	 * @en The scan could not be stored: {0}
	 * @de Der Scan konnte nicht gespeichert werden: {0}
	 */
	public static ResKey1 ERROR_STORING_FAILED__MSG;

	/**
	 * @en Stored a scan handed in by "{0}".
	 * @de Von "{0}" eingelieferten Scan gespeichert.
	 */
	public static ResKey1 TX_STORE_SCAN__DEVICE;

	/**
	 * @en Processed a scan handed in by "{0}".
	 * @de Von "{0}" eingelieferten Scan verarbeitet.
	 */
	public static ResKey1 TX_PROCESS_SCAN__DEVICE;

	/**
	 * @en Connected the scan device "{0}".
	 * @de Scan-Gerät "{0}" verbunden.
	 */
	public static ResKey1 TX_REGISTER_DEVICE__NAME;

	/**
	 * @en Removed the scan device "{0}".
	 * @de Scan-Gerät "{0}" entfernt.
	 */
	public static ResKey1 TX_REMOVE_DEVICE__NAME;

	/**
	 * @en Recorded that a scan device was seen.
	 * @de Vermerkt, dass ein Scan-Gerät gesehen wurde.
	 */
	public static ResKey TX_DEVICE_SEEN;

	/**
	 * @en The scanner "{0}" belongs to a device of another account.
	 * @de Der Scanner "{0}" gehört zu einem Gerät eines anderen Kontos.
	 */
	public static ResKey1 ERROR_SCANNER_OF_OTHER_ACCOUNT__NAME;

	/**
	 * @en The scanner "{0}" belongs to no device any more.
	 * @de Der Scanner "{0}" gehört zu keinem Gerät mehr.
	 */
	public static ResKey1 ERROR_SCANNER_WITHOUT_DEVICE__NAME;

	/**
	 * @en The device "{0}" does not answer. Open the scan app on it and scan again.
	 * @de Das Gerät "{0}" antwortet nicht. Öffnen Sie dort die Scan-App und scannen Sie erneut.
	 */
	public static ResKey1 ERROR_DEVICE_NOT_THERE__NAME;

	/**
	 * @en The device "{0}" did not deliver the scan within {1} minutes.
	 * @de Das Gerät "{0}" hat den Scan nicht innerhalb von {1} Minuten geliefert.
	 */
	public static ResKey2 ERROR_DEVICE_TOO_SLOW__NAME_MINUTES;

	/**
	 * @en The device "{0}" could not scan: {1}
	 * @de Das Gerät "{0}" konnte nicht scannen: {1}
	 */
	public static ResKey2 ERROR_DEVICE_FAILED__NAME_MSG;

	/**
	 * @en The scan was cancelled on the device "{0}".
	 * @de Der Scan wurde auf dem Gerät "{0}" abgebrochen.
	 */
	public static ResKey1 ERROR_DEVICE_CANCELLED__NAME;

	/**
	 * @en The scan was cancelled.
	 * @de Der Scan wurde abgebrochen.
	 */
	public static ResKey ERROR_SCAN_INTERRUPTED;

	/**
	 * @en The QR code could not be drawn.
	 * @de Der QR-Code konnte nicht gezeichnet werden.
	 */
	public static ResKey ERROR_QR_CODE;

	/**
	 * @en ScanMe ({0})
	 * @de ScanMe ({0})
	 */
	public static ResKey1 TOKEN_NAME__DATE;

	static {
		initConstants(I18NConstants.class);
	}
}
