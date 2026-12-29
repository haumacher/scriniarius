/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;
import com.top_logic.basic.util.ResKey3;
import com.top_logic.basic.util.ResKey4;

/**
 * Messages about accounts and payments.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en An amount has at most two decimals: {0}
	 * @de Ein Betrag hat höchstens zwei Nachkommastellen: {0}
	 */
	public static ResKey1 ERROR_NO_CENTS__AMOUNT;

	/**
	 * @en "{0}" is not the code of a currency, e.g. EUR.
	 * @de „{0}“ ist kein Währungskürzel wie zum Beispiel EUR.
	 */
	public static ResKey1 ERROR_NO_CURRENCY__CODE;

	/**
	 * @en The accounts of a payment must have the same currency.
	 * @de Die Konten einer Zahlung müssen dieselbe Währung haben.
	 */
	public static ResKey ERROR_CURRENCIES;

	/**
	 * @en The currency of the account "{0}" cannot be changed any more, since payments are booked on it.
	 * @de Die Währung des Kontos „{0}“ lässt sich nicht mehr ändern, weil Zahlungen darauf gebucht sind.
	 */
	public static ResKey1 ERROR_CURRENCY_FIXED__ACCOUNT;

	/**
	 * @en An account must belong to a dossier.
	 * @de Ein Konto muss zu einer Akte gehören.
	 */
	public static ResKey ERROR_ACCOUNT_ALONE;

	/**
	 * @en A posting must belong to a payment.
	 * @de Eine Buchung muss zu einer Zahlung gehören.
	 */
	public static ResKey ERROR_POSTING_ALONE;

	/**
	 * @en "{0}" is not an IBAN: its check digits do not fit.
	 * @de „{0}“ ist keine IBAN: Die Prüfziffern passen nicht.
	 */
	public static ResKey1 ERROR_NO_IBAN__IBAN;

	/**
	 * @en The account "{1}" of this area already has the IBAN {0}.
	 * @de Das Konto „{1}“ dieses Bereichs hat schon die IBAN {0}.
	 */
	public static ResKey2 ERROR_IBAN_TAKEN__IBAN_ACCOUNT;

	/**
	 * @en You must not change this document.
	 * @de Sie dürfen dieses Dokument nicht ändern.
	 */
	public static ResKey ERROR_NO_WRITE_ACCESS;

	/**
	 * @en Choose the booking that is the same as "{0}".
	 * @de Wählen Sie die Buchung, die dieselbe ist wie „{0}“.
	 */
	public static ResKey1 ERROR_NO_CANDIDATE__LINE;

	/**
	 * @en IBAN
	 * @de IBAN
	 */
	public static ResKey NUMBER_IBAN;

	/**
	 * @en Account number
	 * @de Kontonummer
	 */
	public static ResKey NUMBER_ACCOUNT;

	/**
	 * @en Portfolio number
	 * @de Depotnummer
	 */
	public static ResKey NUMBER_DEPOT;

	/**
	 * @en "{0}" cannot be read as a document of a bank any more.
	 * @de „{0}“ lässt sich nicht mehr als Dokument einer Bank lesen.
	 */
	public static ResKey1 ERROR_NOT_READ__DOCUMENT;

	/**
	 * @en The document is in EUR, but the account "{0}" is kept in {1}.
	 * @de Das Dokument ist in EUR, aber das Konto „{0}“ wird in {1} geführt.
	 */
	public static ResKey2 NOT_BOOKED_CURRENCY__ACCOUNT_CURRENCY;

	/**
	 * @en No account of this area has the IBAN {0}. The document is booked as soon as one gets it.
	 * @de Kein Konto dieses Bereichs hat die IBAN {0}. Sobald eines sie bekommt, wird das Dokument gebucht.
	 */
	public static ResKey1 NOT_BOOKED_NO_ACCOUNT__IBAN;

	/**
	 * @en The document does not name its account. It is booked when it is in one dossier with an account.
	 * @de Das Dokument nennt sein Konto nicht. Es wird gebucht, sobald es in genau einer Akte mit Konto liegt.
	 */
	public static ResKey NOT_BOOKED_NO_DOSSIER;

	/**
	 * @en The lines do not add up: {0} and lines of {1} make {2}, but the document states {3}.
	 * @de Die Zeilen gehen nicht auf: {0} und Zeilen über {1} ergeben {2}, im Dokument steht aber {3}.
	 */
	public static ResKey4 CHECK_SUM__OPENING_LINES_SUM_CLOSING;

	/**
	 * @en The lines do not add up with the balances the document states.
	 * @de Die Zeilen ergeben nicht die Salden, die im Dokument stehen.
	 */
	public static ResKey CHECK_BALANCES;

	/**
	 * @en The document has amounts in another currency than EUR.
	 * @de Das Dokument enthält Beträge in einer anderen Währung als EUR.
	 */
	public static ResKey CHECK_CURRENCY;

	/**
	 * @en The export has payments in another currency that are not converted into EUR.
	 * @de Der Export enthält Zahlungen in einer anderen Währung, die nicht in EUR umgerechnet sind.
	 */
	public static ResKey CHECK_CONVERSION;

	/**
	 * @en An amount that was read is not in the document.
	 * @de Ein gelesener Betrag steht nicht im Dokument.
	 */
	public static ResKey CHECK_NUMBERS;

	/**
	 * @en The amount of a line cannot be read.
	 * @de Der Betrag einer Zeile ist nicht lesbar.
	 */
	public static ResKey CHECK_READABLE;

	/**
	 * @en The number of an account or a security is not valid: its check digits do not fit.
	 * @de Die Nummer eines Kontos oder Wertpapiers ist ungültig: Die Prüfziffern passen nicht.
	 */
	public static ResKey CHECK_IDENTIFIERS;

	/**
	 * @en Pages of the document are missing.
	 * @de Es fehlen Seiten des Dokuments.
	 */
	public static ResKey CHECK_PAGES;

	/**
	 * @en The document has lines outside the time it covers.
	 * @de Das Dokument enthält Zeilen außerhalb seines Zeitraums.
	 */
	public static ResKey CHECK_PERIOD;

	/**
	 * @en The lines are not in the order of their days.
	 * @de Die Zeilen stehen nicht in der Reihenfolge ihrer Tage.
	 */
	public static ResKey CHECK_ORDER;

	/**
	 * @en A line has no transaction code, or two lines have the same.
	 * @de Eine Zeile hat keinen Transaktionscode, oder zwei Zeilen haben denselben.
	 */
	public static ResKey CHECK_CODES;

	/**
	 * @en Gross amount, fee and net amount of a line do not fit together.
	 * @de Brutto, Entgelt und Netto einer Zeile passen nicht zusammen.
	 */
	public static ResKey CHECK_FEES;

	/**
	 * @en What was read contradicts itself ({0}).
	 * @de Das Gelesene widerspricht sich ({0}).
	 */
	public static ResKey1 CHECK_FAILED__NAME;

	/**
	 * @en A document of the bank states this line of the account "{0}". Its amount and its account stay.
	 * @de Diese Zeile des Kontos „{0}“ steht in einem Dokument der Bank. Ihr Betrag und ihr Konto bleiben.
	 */
	public static ResKey1 ERROR_STATED__ACCOUNT;

	/**
	 * @en It is not clear which payment on the account "{0}" is the other half of "{1}": {2}. Assign the right one of them to the account "{3}" instead, or give both the same payee and purpose.
	 * @de Es ist nicht klar, welche Zahlung auf dem Konto „{0}“ die andere Hälfte von „{1}“ ist: {2}. Ordnen Sie stattdessen die richtige davon dem Konto „{3}“ zu, oder geben Sie beiden denselben Empfänger und Zweck.
	 */
	public static ResKey4 ERROR_WHICH_HALF__ACCOUNT_PAYMENT_CHOICES_FROM;

	/**
	 * @en Opening balance
	 * @de Anfangssaldo
	 */
	public static ResKey LINE_OPENING;

	/**
	 * @en Statement missing
	 * @de Auszug fehlt
	 */
	public static ResKey LINE_MISSING;

	/**
	 * @en {0} to {1}
	 * @de {0} bis {1}
	 */
	public static ResKey2 LINE_DAYS__FROM_TO;

	/**
	 * @en Differs from the statement
	 * @de Weicht vom Auszug ab
	 */
	public static ResKey LINE_DIFFERS;

	/**
	 * @en Payment without assignment
	 * @de Zahlung ohne Zuordnung
	 */
	public static ResKey OPEN_PAYMENT;

	/**
	 * @en Possible duplicate
	 * @de Mögliches Doppel
	 */
	public static ResKey OPEN_UNDECIDED_LINE;

	/**
	 * @en Statement not booked
	 * @de Auszug nicht gebucht
	 */
	public static ResKey OPEN_FAILED_DOCUMENT;

	/**
	 * @en No parser
	 * @de Kein Parser
	 */
	public static ResKey OPEN_NO_PARSER;

	/**
	 * @en An administrator has not released documents of this kind for the parser yet.
	 * @de Dokumente dieser Art hat ein Administrator für den Parser noch nicht freigegeben.
	 */
	public static ResKey CHECK_KIND;

	/**
	 * @en Only administrators create, change and release parsers.
	 * @de Nur Administratoren legen Parser an, ändern sie und geben sie frei.
	 */
	public static ResKey ERROR_PARSER_ADMINISTRATORS;

	/**
	 * @en A parser cannot be changed. Have a new one written instead.
	 * @de Ein Parser lässt sich nicht ändern. Lassen Sie stattdessen einen neuen schreiben.
	 */
	public static ResKey ERROR_PARSER_FIXED;

	/**
	 * @en There is already a parser "{0}".
	 * @de Einen Parser „{0}“ gibt es schon.
	 */
	public static ResKey1 ERROR_PARSER_EXISTS__TYPE;

	/**
	 * @en The parser cannot be checked any more, since the document it was written for is not there.
	 * @de Der Parser lässt sich nicht mehr prüfen, weil es das Dokument nicht mehr gibt, für das er geschrieben wurde.
	 */
	public static ResKey ERROR_NO_SAMPLE;

	/**
	 * @en The parser does not pass the checks with the document it was written for. Have it written again.
	 * @de Der Parser besteht die Prüfungen an dem Dokument nicht, für das er geschrieben wurde. Lassen Sie ihn neu schreiben.
	 */
	public static ResKey ERROR_PARSER_NOT_PASSED;

	/**
	 * @en The parser also fits documents that "{0}" reads. Have it written again.
	 * @de Der Parser passt auch zu Dokumenten, die „{0}“ liest. Lassen Sie ihn neu schreiben.
	 */
	public static ResKey1 ERROR_PARSER_FITS_OTHER__TYPE;

	/**
	 * @en All documents of this kind are released already.
	 * @de Alle Dokumente dieser Art sind bereits freigegeben.
	 */
	public static ResKey ERROR_KIND_RELEASED;

	/**
	 * @en The document has no file.
	 * @de Das Dokument hat keine Datei.
	 */
	public static ResKey REFUSED_NO_FILE;

	/**
	 * @en A parser reads PDF files with text and tables in the format CSV only.
	 * @de Ein Parser liest nur PDF-Dateien mit Text und Tabellen im Format CSV.
	 */
	public static ResKey REFUSED_FORMAT;

	/**
	 * @en The document is a scan. A parser needs a file as the bank provides it, with a text of its own.
	 * @de Das Dokument ist ein Scan. Ein Parser braucht die Datei, wie die Bank sie bereitstellt, mit eigenem Text.
	 */
	public static ResKey REFUSED_SCAN;

	/**
	 * @en No language model is set up, so that nobody can write a parser. An administrator can set one up.
	 * @de Es ist kein Sprachmodell eingerichtet, das einen Parser schreiben könnte. Ein Administrator kann eines einrichten.
	 */
	public static ResKey REFUSED_NO_MODEL;

	/**
	 * @en A parser reads the document already.
	 * @de Das Dokument liest bereits ein Parser.
	 */
	public static ResKey REFUSED_READ;

	/**
	 * @en The document is being read. Try it when that is done.
	 * @de Das Dokument wird gerade gelesen. Versuchen Sie es danach.
	 */
	public static ResKey REFUSED_QUEUED;

	/**
	 * @en A parser is already being written for the document.
	 * @de Für das Dokument wird bereits ein Parser geschrieben.
	 */
	public static ResKey REFUSED_RUNNING;

	/**
	 * @en A parser is written already and waits for its release by an administrator.
	 * @de Ein Parser ist bereits geschrieben und wartet auf die Freigabe durch einen Administrator.
	 */
	public static ResKey REFUSED_WRITTEN;

	/**
	 * @en The parser is begun as soon as the ones requested before are done. You can leave this page.
	 * @de Der Parser wird begonnen, sobald die früher angeforderten fertig sind. Sie können diese Seite verlassen.
	 */
	public static ResKey PARSER_WAITING;

	/**
	 * @en The language model is writing a parser: attempt {0} of at most {1}. This can take several minutes. You can leave this page.
	 * @de Das Sprachmodell schreibt einen Parser: Versuch {0} von höchstens {1}. Das kann einige Minuten dauern. Sie können diese Seite verlassen.
	 */
	public static ResKey2 PARSER_WRITING__ROUND_ROUNDS;

	/**
	 * @en Waits for release by an administrator. Until then, nothing is booked with it.
	 * @de Wartet auf die Freigabe durch einen Administrator. Bis dahin wird damit nichts gebucht.
	 */
	public static ResKey PARSER_WRITTEN;

	/**
	 * @en The parser is released, and the document is read again.
	 * @de Der Parser ist freigegeben, und das Dokument wird erneut gelesen.
	 */
	public static ResKey PARSER_RELEASED;

	/**
	 * @en The parser that was written is not used: an administrator has switched it off or deleted it.
	 * @de Der geschriebene Parser wird nicht verwendet: Ein Administrator hat ihn abgeschaltet oder gelöscht.
	 */
	public static ResKey PARSER_DISCARDED;

	/**
	 * @en The file cannot be opened.
	 * @de Die Datei lässt sich nicht öffnen.
	 */
	public static ResKey NO_PARSER_UNREADABLE;

	/**
	 * @en The document is too long for the language model.
	 * @de Das Dokument ist zu lang für das Sprachmodell.
	 */
	public static ResKey NO_PARSER_TOO_LONG;

	/**
	 * @en The language model did not answer.
	 * @de Das Sprachmodell hat nicht geantwortet.
	 */
	public static ResKey NO_PARSER_MODEL;

	/**
	 * @en The language model has written no parser that passes the checks.
	 * @de Das Sprachmodell hat keinen Parser geschrieben, der die Prüfungen besteht.
	 */
	public static ResKey NO_PARSER_NOT_PASSED;

	/**
	 * @en Writing the parser failed. The log of the application tells why.
	 * @de Beim Schreiben des Parsers ist ein Fehler aufgetreten. Den Grund nennt das Protokoll der Anwendung.
	 */
	public static ResKey NO_PARSER_ERROR;

	/**
	 * @en Automatically assigned: {0}, because of {1}
	 * @de Automatisch zugeordnet: {0}, wegen {1}
	 */
	public static ResKey2 ASSIGNED_BY_ITSELF__ACCOUNT_REASON;

	/**
	 * @en Such payments cannot always be assigned here: none of the marks of the dossier "{0}" above it fits them.
	 * @de Solche Zahlungen lassen sich hier nicht immer zuordnen: Keines der Kennzeichen der Akte „{0}“ darüber passt auf sie.
	 */
	public static ResKey1 PAYEE_BLOCKED__DOSSIER;

	/**
	 * @en Enter at least three letters.
	 * @de Geben Sie mindestens drei Buchstaben ein.
	 */
	public static ResKey ERROR_PAYEE_TOO_SHORT;

	/**
	 * @en "{0}" does not occur as whole words in "{1}".
	 * @de „{0}“ kommt in „{1}“ nicht als ganzes Wort vor.
	 */
	public static ResKey2 ERROR_NOT_IN_PAYEE__TEXT_PAYEE;

	/**
	 * @en Fits no other open payment.
	 * @de Passt auf keine weitere offene Zahlung.
	 */
	public static ResKey PAYEE_FITS_NONE;

	/**
	 * @en Fits 1 other open payment.
	 * @de Passt auf 1 weitere offene Zahlung.
	 */
	public static ResKey PAYEE_FITS_ONE;

	/**
	 * @en Fits {0} other open payments.
	 * @de Passt auf {0} weitere offene Zahlungen.
	 */
	public static ResKey1 PAYEE_FITS__NUMBER;

	/**
	 * @en {0} Staying open, since another account fits, too: {1}
	 * @de {0} Offen bleiben, weil auch ein anderes Konto passt: {1}
	 */
	public static ResKey2 PAYEE_UNCLEAR__FITTING_NUMBER;

	/**
	 * @en {0} or {1}?
	 * @de {0} oder {1}?
	 */
	public static ResKey2 WHICH_ACCOUNT__SOME_LAST;

	/**
	 * @en The balances follow from the lines
	 * @de Die Salden ergeben sich aus den Zeilen
	 */
	public static ResKey PASSED_BALANCES;

	/**
	 * @en All amounts are in EUR
	 * @de Alle Beträge sind in EUR
	 */
	public static ResKey PASSED_CURRENCY;

	/**
	 * @en Payments in another currency are converted into EUR
	 * @de Zahlungen in anderer Währung sind in EUR umgerechnet
	 */
	public static ResKey PASSED_CONVERSION;

	/**
	 * @en The amounts read are in the document
	 * @de Die gelesenen Beträge stehen im Dokument
	 */
	public static ResKey PASSED_NUMBERS;

	/**
	 * @en The amounts of all lines can be read
	 * @de Die Beträge aller Zeilen sind lesbar
	 */
	public static ResKey PASSED_READABLE;

	/**
	 * @en The check digits of the numbers of accounts and securities are right
	 * @de Die Prüfziffern der Konto- und Wertpapiernummern stimmen
	 */
	public static ResKey PASSED_IDENTIFIERS;

	/**
	 * @en All pages are there
	 * @de Alle Seiten sind vorhanden
	 */
	public static ResKey PASSED_PAGES;

	/**
	 * @en All lines are within the time the document covers
	 * @de Alle Zeilen liegen im Zeitraum des Dokuments
	 */
	public static ResKey PASSED_PERIOD;

	/**
	 * @en The lines are in the order of their days
	 * @de Die Zeilen stehen in der Reihenfolge ihrer Tage
	 */
	public static ResKey PASSED_ORDER;

	/**
	 * @en Each line has a transaction code of its own
	 * @de Jede Zeile hat einen eigenen Transaktionscode
	 */
	public static ResKey PASSED_CODES;

	/**
	 * @en Gross amount, fee and net amount fit together
	 * @de Brutto, Entgelt und Netto passen zusammen
	 */
	public static ResKey PASSED_FEES;

	/**
	 * @en Open
	 * @de Offen
	 */
	public static ResKey INVOICE_OPEN;

	/**
	 * @en Will be debited
	 * @de Wird abgebucht
	 */
	public static ResKey INVOICE_DEBITED;

	/**
	 * @en Paid, as the invoice says
	 * @de Laut Rechnung schon bezahlt
	 */
	public static ResKey INVOICE_ALREADY_PAID;

	/**
	 * @en Marked as paid
	 * @de Als bezahlt markiert
	 */
	public static ResKey INVOICE_MARKED_PAID;

	/**
	 * @en Paid on {0}
	 * @de Bezahlt am {0}
	 */
	public static ResKey1 INVOICE_PAID__DAY;

	/**
	 * @en Rest open: {0}
	 * @de Rest offen: {0}
	 */
	public static ResKey1 INVOICE_PARTLY_PAID__REST;

	/**
	 * @en Paid, {0} too much
	 * @de Bezahlt, {0} zu viel
	 */
	public static ResKey1 INVOICE_OVERPAID__AMOUNT;

	/**
	 * @en The amount fits: {0}
	 * @de Der Betrag passt: {0}
	 */
	public static ResKey1 INVOICE_FITS__AMOUNT;

	/**
	 * @en The invoice is {0}, so {1} would be left
	 * @de Die Rechnung lautet auf {0}, es fehlen also {1}
	 */
	public static ResKey2 INVOICE_LESS__AMOUNT_REST;

	/**
	 * @en The invoice is {0}, so {1} would be too much
	 * @de Die Rechnung lautet auf {0}, das sind also {1} zu viel
	 */
	public static ResKey2 INVOICE_MORE__AMOUNT_OVER;

	/**
	 * @en It is for the invoice "{0}". It is booked as soon as that is in a dossier with an account.
	 * @de Sie gehört zur Rechnung „{0}“. Sie wird gebucht, sobald diese in einer Akte mit Konto liegt.
	 */
	public static ResKey1 INVOICE_NOT_FILED__INVOICE;

	/**
	 * @en It is for the invoice "{0}". There is no account for it in the dossier: {1}.
	 * @de Sie gehört zur Rechnung „{0}“. In deren Akte gibt es kein Konto dafür: {1}.
	 */
	public static ResKey2 INVOICE_WITHOUT_ACCOUNT__INVOICE_DOSSIERS;

	/**
	 * @en It is for the invoice "{0}" in the dossier "{1}".
	 * @de Sie gehört zur Rechnung „{0}“ in der Akte „{1}“.
	 */
	public static ResKey2 INVOICE_IN__INVOICE_DOSSIERS;

	/**
	 * @en It is for the invoice "{0}". Several of its dossiers have an account: {1}. Where does it belong?
	 * @de Sie gehört zur Rechnung „{0}“. Mehrere ihrer Akten haben ein Konto: {1}. Wohin gehört sie?
	 */
	public static ResKey2 INVOICE_SEVERAL_ACCOUNTS__INVOICE_DOSSIERS;

	/**
	 * @en This invoice fits. Is the payment for it?
	 * @de Diese Rechnung passt. Gehört die Zahlung dazu?
	 */
	public static ResKey ASK_INVOICE;

	/**
	 * @en Several invoices fit. Which one is the payment for?
	 * @de Mehrere Rechnungen passen. Zu welcher gehört die Zahlung?
	 */
	public static ResKey ASK_WHICH_INVOICE;

	/**
	 * @en This invoice fits, but another payment fits it, too. Is this one for it?
	 * @de Diese Rechnung passt, aber auch eine andere Zahlung passt dazu. Gehört diese hier dazu?
	 */
	public static ResKey ASK_INVOICE_SHARED;

	/**
	 * @en The payment seems to be for this invoice, but the amount differs.
	 * @de Die Zahlung gehört wohl zu dieser Rechnung, aber der Betrag weicht ab.
	 */
	public static ResKey ASK_INVOICE_DIFFERS;

	/**
	 * @en The payment seems to be for one of these invoices, but the amount differs.
	 * @de Die Zahlung gehört wohl zu einer dieser Rechnungen, aber der Betrag weicht ab.
	 */
	public static ResKey ASK_INVOICES_DIFFER;

	/**
	 * @en Payment differs from invoice
	 * @de Zahlung weicht von Rechnung ab
	 */
	public static ResKey OPEN_PAYMENT_DIFFERS;

	/**
	 * @en Automatically assigned: {0}, since it pays the invoice "{1}", because of {2}
	 * @de Automatisch zugeordnet: {0}, weil sie die Rechnung „{1}“ bezahlt, wegen {2}
	 */
	public static ResKey3 ASSIGNED_BY_INVOICE__ACCOUNT_INVOICE_REASON;

	static {
		initConstants(I18NConstants.class);
	}

}
