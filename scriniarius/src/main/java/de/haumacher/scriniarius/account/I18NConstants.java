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
	 * @en accounts of a payment must have the same currency.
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
	 * @en The amount in the other currency and its exchange rate do not give the amount in EUR.
	 * @de Der Betrag in der anderen Währung und sein Kurs ergeben nicht den Betrag in EUR.
	 */
	public static ResKey CHECK_RATE;

	/**
	 * @en An amount that was read is not in the document.
	 * @de Ein gelesener Betrag steht nicht im Dokument.
	 */
	public static ResKey CHECK_NUMBERS;

	/**
	 * @en The document states more than was read: a further security, a further settlement, or a further line.
	 * @de Das Dokument enthält mehr, als gelesen wurde: ein weiteres Wertpapier, eine weitere Abrechnung oder einen weiteren Umsatz.
	 */
	public static ResKey CHECK_COMPLETE;

	/**
	 * @en The settlements of the document are of several portfolios or accounts. They cannot be booked together.
	 * @de Die Abrechnungen des Dokuments gehören zu mehreren Depots oder Konten. Sie lassen sich nicht zusammen buchen.
	 */
	public static ResKey CHECK_SEVERAL_ACCOUNTS;

	/**
	 * @en The amount of a line cannot be read.
	 * @de Der Betrag einer Zeile ist nicht lesbar.
	 */
	public static ResKey CHECK_READABLE;

	/**
	 * @en The file is damaged, too large, or contains something else than transactions.
	 * @de Die Datei ist beschädigt, zu groß oder enthält noch etwas anderes als Umsätze.
	 */
	public static ResKey CHECK_FILE;

	/**
	 * @en The file has transactions of several accounts. Export each account by itself.
	 * @de Die Datei enthält Umsätze mehrerer Konten. Exportieren Sie jedes Konto für sich.
	 */
	public static ResKey CHECK_ONE_ACCOUNT;

	/**
	 * @en A line has no readable amount or no date.
	 * @de Eine Zeile hat keinen lesbaren Betrag oder kein Datum.
	 */
	public static ResKey CHECK_LINES;

	/**
	 * @en The same line is in several parts of the file, and without balances nobody can say whether it was paid twice.
	 * @de Dieselbe Zeile steht in mehreren Teilen der Datei, und ohne Salden lässt sich nicht sagen, ob sie doppelt gezahlt wurde.
	 */
	public static ResKey CHECK_REPEATED;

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
	 * @en Document not booked
	 * @de Dokument nicht gebucht
	 */
	public static ResKey OPEN_FAILED_DOCUMENT;

	/**
	 * @en Read differently
	 * @de Anders gelesen
	 */
	public static ResKey OPEN_READ_DIFFERENTLY;

	/**
	 * @en Form to confirm
	 * @de Formular bestätigen
	 */
	public static ResKey OPEN_FILLED_FORM;

	/**
	 * @en File replaced
	 * @de Datei ersetzt
	 */
	public static ResKey OPEN_CHANGED_FILE;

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
	 * @en The document has texts that are in no confirmed document of its parser.
	 * @de Das Dokument hat Texte, die in keinem bestätigten Dokument seines Parsers stehen.
	 */
	public static ResKey CHECK_NEW_TEXTS;

	/**
	 * @en New texts that are in no confirmed document of the parser ({0}): {1}. An administrator checks what was read and confirms the document.
	 * @de Neue Texte, die in keinem bestätigten Dokument des Parsers stehen ({0}): {1}. Ein Administrator prüft, was gelesen wurde, und bestätigt das Dokument.
	 */
	public static ResKey2 CHECK_NEW_TEXTS__NUMBER_TEXTS;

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
	 * @en The parser cannot be released, since nothing could be booked with it. {0} Have it written again.
	 * @de Der Parser lässt sich nicht freigeben, denn damit ließe sich nichts buchen. {0} Lassen Sie ihn neu schreiben.
	 */
	public static ResKey1 ERROR_PARSER_NOT_PASSED__REASONS;

	/**
	 * @en The parser also fits documents that "{0}" reads. Have it written again.
	 * @de Der Parser passt auch zu Dokumenten, die „{0}“ liest. Lassen Sie ihn neu schreiben.
	 */
	public static ResKey1 ERROR_PARSER_FITS_OTHER__TYPE;

	/**
	 * @en The document does not wait for a confirmation any more.
	 * @de Das Dokument wartet nicht mehr auf eine Bestätigung.
	 */
	public static ResKey ERROR_KIND_RELEASED;

	/**
	 * @en The document has new texts that were not shown yet. Read it again and compare it then.
	 * @de Das Dokument hat neue Texte, die noch nicht gezeigt wurden. Lesen Sie es erneut und vergleichen Sie es dann.
	 */
	public static ResKey ERROR_NEW_TEXTS;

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
	 * @en The parser this one is to replace was replaced by "{0}" meanwhile. Correct that one.
	 * @de Der Parser, den dieser ersetzen soll, wurde inzwischen durch „{0}“ ersetzt. Korrigieren Sie diesen.
	 */
	public static ResKey1 ERROR_PARSER_REPLACED__TYPE;

	/**
	 * @en It reads these entries otherwise: {0}.
	 * @de Anders gelesen werden diese Angaben: {0}.
	 */
	public static ResKey1 REPLACES_ENTRIES__FIELDS;

	/**
	 * @en No document was read with the former parser.
	 * @de Mit dem bisherigen Parser wurde kein Dokument gelesen.
	 */
	public static ResKey REPLACES_NOTHING;

	/**
	 * @en {0,choice,1#One document was|1<{0} documents were} read with the former parser.
	 * @de Mit dem bisherigen Parser {0,choice,1#wurde ein Dokument|1<wurden {0} Dokumente} gelesen.
	 */
	public static ResKey1 REPLACES_READ__DOCUMENTS;

	/**
	 * @en {0} documents were read with the former parser, and the newest {1,choice,1#one was|1<{1} were} compared.
	 * @de Mit dem bisherigen Parser wurden {0} Dokumente gelesen, und {1,choice,1#das neueste wurde|1<die neuesten {1} wurden} verglichen.
	 */
	public static ResKey2 REPLACES_READ__DOCUMENTS_COMPARED;

	/**
	 * @en {0,choice,0#None of them changes by itself.|1#One of them changes by itself after the release, since only texts and days are read differently.|1<{0} of them change by themselves after the release, since only texts and days are read differently.}
	 * @de {0,choice,0#Keines davon ändert sich von selbst.|1#Eines davon ändert sich nach der Freigabe von selbst, weil nur Texte und Tage anders gelesen werden.|1<{0} davon ändern sich nach der Freigabe von selbst, weil nur Texte und Tage anders gelesen werden.}
	 */
	public static ResKey1 REPLACES_CHANGED__DOCUMENTS;

	/**
	 * @en {0,choice,1#One has|1<{0} have} other amounts, accounts, units or lines: {0,choice,1#it stays|1<they stay} as booked and {0,choice,1#becomes an open item|1<become open items}, where somebody decides.
	 * @de {0,choice,1#Eines hat|1<{0} haben} andere Beträge, Konten, Stückzahlen oder Zeilen: {0,choice,1#Es bleibt|1<Sie bleiben} wie gebucht und {0,choice,1#wird ein offener Punkt|1<werden offene Punkte}, über {0,choice,1#den|1<die} jemand entscheidet.
	 */
	public static ResKey1 REPLACES_ASKED__DOCUMENTS;

	/**
	 * @en {0,choice,1#One stays|1<{0} stay} as booked, since the parser does not read {0,choice,1#it|1<them} completely or nobody has confirmed {0,choice,1#it|1<them}.
	 * @de {0,choice,1#Eines bleibt|1<{0} bleiben} wie gebucht, weil der Parser {0,choice,1#es|1<sie} nicht vollständig liest oder niemand {0,choice,1#es|1<sie} bestätigt hat.
	 */
	public static ResKey1 REPLACES_KEPT__DOCUMENTS;

	/**
	 * @en {0,choice,1#One of these documents is|1<{0} of these documents are} not listed, since you have no access to {0,choice,1#it|1<them}.
	 * @de {0,choice,1#Eines dieser Dokumente ist|1<{0} dieser Dokumente sind} nicht aufgeführt, weil Sie keinen Zugriff darauf haben.
	 */
	public static ResKey1 REPLACES_HIDDEN__DOCUMENTS;

	/**
	 * @en {0,choice,1#One older document was|1<{0} older documents were} not compared, so that nothing is said about {0,choice,1#it|1<them} here. After the release, the same holds there.
	 * @de {0,choice,1#Ein älteres Dokument wurde|1<{0} ältere Dokumente wurden} nicht verglichen, sodass hier nichts darüber steht. Nach der Freigabe gilt dort dasselbe.
	 */
	public static ResKey1 REPLACES_NOT_COMPARED__DOCUMENTS;

	/**
	 * @en Changes by itself
	 * @de Ändert sich von selbst
	 */
	public static ResKey CHANGE_FOLLOWS;

	/**
	 * @en Asks before it is booked again
	 * @de Fragt, bevor neu gebucht wird
	 */
	public static ResKey CHANGE_ASKS;

	/**
	 * @en {0} (settlement {1})
	 * @de {0} (Abrechnung {1})
	 */
	public static ResKey2 CHANGE_IN_PART__FIELD_NUMBER;

	/**
	 * @en {0} (row {1})
	 * @de {0} (Zeile {1})
	 */
	public static ResKey2 CHANGE_IN_ROW__FIELD_NUMBER;

	/**
	 * @en received
	 * @de erhalten
	 */
	public static ResKey CHANGE_RECEIVED;

	/**
	 * @en It was read with "{0}". The parser that has read it before, or the one in its place, does not read it completely, or nobody has confirmed the document for it.
	 * @de Es wurde mit „{0}“ gelesen. Der Parser, der es bisher gelesen hat, oder der an seiner Stelle liest es nicht vollständig, oder niemand hat das Dokument für ihn bestätigt.
	 */
	public static ResKey1 READ_ELSEWHERE__TYPE;

	/**
	 * @en The document is booked again as the parser in use reads it. What only this document has brought and is read differently now is taken back.
	 * @de Das Dokument wird neu gebucht, wie der Parser es jetzt liest. Was nur dieses Dokument gebracht hat und jetzt anders gelesen wird, wird zurückgenommen.
	 */
	public static ResKey BOOK_AGAIN;

	/**
	 * @en These payments are lost, with all that somebody has added or changed:
	 * @de Diese Zahlungen gehen verloren, mit allem, was jemand ergänzt oder geändert hat:
	 */
	public static ResKey BOOK_AGAIN_LOSES;

	/**
	 * @en These documents state some of the same lines. What they say stays, so a line may be booked twice until they are booked again, too:
	 * @de In diesen Dokumenten stehen zum Teil dieselben Zeilen. Was sie angeben, bleibt. Eine Zeile kann deshalb doppelt gebucht sein, bis auch sie neu gebucht sind:
	 */
	public static ResKey BOOK_AGAIN_TWICE;

	/**
	 * @en Somebody has deleted these payments. They are not booked. "Read again" brings them back:
	 * @de Diese Zahlungen hat jemand gelöscht. Sie werden nicht gebucht. „Erneut lesen“ bringt sie zurück:
	 */
	public static ResKey BOOK_AGAIN_DELETED;

	/**
	 * @en {0}, {1}, {2} € ({3})
	 * @de {0}, {1}, {2} € ({3})
	 */
	public static ResKey4 PAYMENT_WITH__DAY_TEXT_AMOUNT_ADDED;

	/**
	 * @en and {0} more
	 * @de und {0} weitere
	 */
	public static ResKey1 AND_MORE__NUMBER;

	/**
	 * @en notes
	 * @de Notizen
	 */
	public static ResKey ADDED_NOTES;

	/**
	 * @en dossiers
	 * @de Akten
	 */
	public static ResKey ADDED_DOSSIERS;

	/**
	 * @en invoice
	 * @de Rechnung
	 */
	public static ResKey ADDED_INVOICE;

	/**
	 * @en assignment
	 * @de Zuordnung
	 */
	public static ResKey ADDED_ACCOUNT;

	/**
	 * @en changed day, payee or purpose
	 * @de geänderter Tag, Empfänger oder Zweck
	 */
	public static ResKey ADDED_TEXTS;

	/**
	 * @en decision
	 * @de Entscheidung
	 */
	public static ResKey ADDED_DECISION;

	/**
	 * @en No parser in use reads the document completely now, so that it cannot be booked again. Leave it as it is, or have it read again to see what is missing.
	 * @de Kein Parser liest das Dokument zurzeit vollständig, sodass es sich nicht neu buchen lässt. Lassen Sie es, wie es ist, oder lassen Sie es erneut lesen, um zu sehen, was fehlt.
	 */
	public static ResKey ERROR_NOT_BOOKED_AGAIN;

	/**
	 * @en Documents that "{0}" has read still have to follow the parser that is used instead. That happens in the background. Delete the parser when it is done.
	 * @de Dokumente, die „{0}“ gelesen hat, müssen noch dem Parser folgen, der jetzt verwendet wird. Das geschieht im Hintergrund. Löschen Sie den Parser, wenn es erledigt ist.
	 */
	public static ResKey1 ERROR_PARSER_FOLLOWED__TYPE;

	/**
	 * @en Some documents are still booked as "{0}" has read them; each says why. Book them again under "Open items", have them read again, or delete them. Delete the parser when none is left.
	 * @de Einige Dokumente sind noch so gebucht, wie „{0}“ sie gelesen hat; warum, steht bei jedem. Buchen Sie sie unter „Offene Punkte“ neu, lassen Sie sie erneut lesen, oder löschen Sie sie. Löschen Sie den Parser, wenn keines mehr übrig ist.
	 */
	public static ResKey1 ERROR_PARSER_KEPT__TYPE;

	/**
	 * @en Documents are booked as "{0}" has read them. Release "{1}" first: they follow it then, in the background. Delete this parser when that is done.
	 * @de Dokumente sind so gebucht, wie „{0}“ sie gelesen hat. Geben Sie erst „{1}“ frei: Dann folgen sie diesem im Hintergrund. Löschen Sie diesen Parser, wenn das erledigt ist.
	 */
	public static ResKey2 ERROR_PARSER_NEEDED__TYPE_FORMER;

	/**
	 * @en A parser that replaces "{0}" waits for its release, and the documents that were read follow then. Release or delete that one first.
	 * @de Ein Parser, der „{0}“ ersetzt, wartet auf seine Freigabe, und die gelesenen Dokumente folgen ihm dann. Geben Sie erst diesen frei oder löschen Sie ihn.
	 */
	public static ResKey1 ERROR_PARSER_WAITING__TYPE;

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
	 * @en The language model is finding out what the document is. Then it writes a parser. This can take several minutes. You can leave this page.
	 * @de Das Sprachmodell stellt fest, was für ein Dokument es ist. Danach schreibt es einen Parser. Das kann einige Minuten dauern. Sie können diese Seite verlassen.
	 */
	public static ResKey PARSER_SORTING;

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
	 * @en Everything is read that is needed for booking.
	 * @de Alles gelesen, was zum Buchen nötig ist.
	 */
	public static ResKey PARSER_PASSED;

	/**
	 * @en Not found by the language model and left out, since no check and no amount depends on it: {0}.
	 * @de Vom Sprachmodell nicht gefunden und weggelassen, da keine Prüfung und kein Betrag davon abhängt: {0}.
	 */
	public static ResKey1 PARSER_LEFT_OUT__FIELDS;

	/**
	 * @en Taken for something else by the language model, so the parser does not fit it.
	 * @de Vom Sprachmodell für etwas anderes gehalten, daher passt der Parser nicht dazu.
	 */
	public static ResKey PARSER_EXCLUDED;

	/**
	 * @en Attempt {0} is taken after all, since none of the later ones was better.
	 * @de Versuch {0} wird doch genommen, da keiner der späteren besser war.
	 */
	public static ResKey1 PARSER_TAKEN__ROUND;

	/**
	 * @en The language model was shown {0} documents for it.
	 * @de Dem Sprachmodell wurden dafür {0} Dokumente gezeigt.
	 */
	public static ResKey1 PARSER_SHOWN__COUNT;

	/**
	 * @en Fits {0,choice,1#one other document|1<{0} other documents}. Read completely: {1}.
	 * @de Passt zu {0,choice,1#einem weiteren Dokument|1<{0} weiteren Dokumenten}. Vollständig gelesen: {1}.
	 */
	public static ResKey2 PARSER_TRIALS__COUNT_COMPLETE;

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
	 * @en The language model ended twice without an answer, mostly because it reached the limit of its output while thinking. Another model may manage it.
	 * @de Das Sprachmodell blieb zweimal ohne Antwort, meist weil es beim Nachdenken die Grenze seiner Ausgabe erreicht hat. Ein anderes Modell schafft es vielleicht.
	 */
	public static ResKey NO_PARSER_NO_ANSWER;

	/**
	 * @en The language model did not say what kind of document this is. Try it again, and say so in the remark.
	 * @de Das Sprachmodell hat nicht gesagt, was für ein Dokument das ist. Versuchen Sie es noch einmal, und nennen Sie die Art in der Bemerkung.
	 */
	public static ResKey NO_PARSER_NO_KIND;

	/**
	 * @en This is none of the documents of a bank that can be booked, so no parser was written.
	 * @de Das ist keines der Dokumente einer Bank, die sich buchen lassen. Deshalb wurde kein Parser geschrieben.
	 */
	public static ResKey NO_PARSER_OTHER_KIND;

	/**
	 * @en Nothing is booked from a document of this kind ({0}), so it needs no parser.
	 * @de Aus einem Dokument dieser Art ({0}) wird nichts gebucht. Es braucht deshalb keinen Parser.
	 */
	public static ResKey1 NO_PARSER_NOTHING_TO_BOOK__KIND;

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
	 * @en Writing the parser was cut off twice, e.g. by a restart of the application. It is not begun again by itself.
	 * @de Das Schreiben des Parsers wurde zweimal unterbrochen, z. B. durch einen Neustart der Anwendung. Es beginnt nicht von selbst noch einmal.
	 */
	public static ResKey NO_PARSER_CUT_OFF;

	/**
	 * @en The language model is already filling in the form of the document.
	 * @de Das Sprachmodell füllt das Formular des Dokuments bereits aus.
	 */
	public static ResKey REFUSED_FILLING;

	/**
	 * @en There is no form for documents of this kind. If the document is a statement of a bank or the settlement of a trade, an income or a tax of securities, correct its kind.
	 * @de Für Dokumente dieser Art gibt es kein Formular. Ist das Dokument ein Auszug einer Bank oder die Abrechnung eines Kaufs, eines Verkaufs, eines Ertrags oder einer Steuer zu Wertpapieren, korrigieren Sie seine Art.
	 */
	public static ResKey REFUSED_NO_FORM;

	/**
	 * @en The form can be filled in from PDF files, pictures and text files only.
	 * @de Das Formular lässt sich nur aus PDF-Dateien, Bildern und Textdateien ausfüllen.
	 */
	public static ResKey REFUSED_FORM_FORMAT;

	/**
	 * @en The form is filled in already and waits for somebody to confirm it. If it is of no use, discard it first.
	 * @de Das Formular ist bereits ausgefüllt und wartet darauf, dass jemand es bestätigt. Ist es nicht brauchbar, verwerfen Sie es zuerst.
	 */
	public static ResKey REFUSED_PROPOSED;

	/**
	 * @en Somebody has confirmed the form of this document already. "Correct the form" makes it editable again.
	 * @de Das Formular dieses Dokuments hat bereits jemand bestätigt. Mit „Formular korrigieren“ lässt es sich wieder bearbeiten.
	 */
	public static ResKey REFUSED_CONFIRMED;

	/**
	 * @en Payments are booked from this document already, from a file it had before or by a parser that is not in use any more.
	 * @de Aus diesem Dokument sind bereits Zahlungen gebucht, aus einer früheren Datei oder durch einen Parser, der nicht mehr verwendet wird.
	 */
	public static ResKey REFUSED_BOOKED;

	/**
	 * @en No language model is set up that could fill in the form. An administrator can set one up.
	 * @de Es ist kein Sprachmodell eingerichtet, das das Formular ausfüllen könnte. Ein Administrator kann eines einrichten.
	 */
	public static ResKey REFUSED_NO_MODEL_FOR_FORM;

	/**
	 * @en The document is a scan, and no text was read from its file so far. Have it read again first.
	 * @de Das Dokument ist ein Scan, und aus seiner Datei wurde bisher kein Text gelesen. Lassen Sie es zuerst erneut lesen.
	 */
	public static ResKey REFUSED_NOT_COPIED;

	/**
	 * @en The document is a scan, and the language model that is set up cannot see pictures.
	 * @de Das Dokument ist ein Scan, und das eingerichtete Sprachmodell kann keine Bilder sehen.
	 */
	public static ResKey REFUSED_NOT_SEEN;

	/**
	 * @en The language model fills in the form as soon as it is done with what was requested before. You can leave this page.
	 * @de Das Sprachmodell füllt das Formular aus, sobald es mit dem früher Angeforderten fertig ist. Sie können diese Seite verlassen.
	 */
	public static ResKey FORM_WAITING;

	/**
	 * @en The language model is filling in the form: attempt {0} of at most {1}. This can take a few minutes. You can leave this page.
	 * @de Das Sprachmodell füllt das Formular aus: Versuch {0} von höchstens {1}. Das kann einige Minuten dauern. Sie können diese Seite verlassen.
	 */
	public static ResKey2 FORM_FILLING__CALL_CALLS;

	/**
	 * @en The form was not filled in: the language model does not take the document for what its kind says, or nothing is booked from such a document. Correct its kind, and ask again.
	 * @de Das Formular wurde nicht ausgefüllt: Das Sprachmodell hält das Dokument nicht für das, was seine Art sagt, oder aus einem solchen Dokument wird nichts gebucht. Korrigieren Sie die Art, und fordern Sie es erneut an.
	 */
	public static ResKey NO_FORM_OTHER_KIND;

	/**
	 * @en The language model was asked twice and has not found what has to be in the form.
	 * @de Das Sprachmodell wurde zweimal gefragt und hat nicht gefunden, was im Formular stehen muss.
	 */
	public static ResKey NO_FORM_NOT_PASSED;

	/**
	 * @en The statement was not taken over: the balances do not prove that all lines were read, and a language model may omit some.
	 * @de Der Auszug wurde nicht übernommen: Die Salden belegen nicht, dass alle Zeilen gelesen wurden, und ein Sprachmodell lässt manchmal welche aus.
	 */
	public static ResKey NO_FORM_UNPROVEN;

	/**
	 * @en The balance before the first line or the one after the last was not found in the document.
	 * @de Der Saldo vor der ersten oder der nach der letzten Zeile wurde im Dokument nicht gefunden.
	 */
	public static ResKey NO_FORM_NO_BALANCES;

	/**
	 * @en Filling in the form failed. The log of the application tells why.
	 * @de Beim Ausfüllen des Formulars ist ein Fehler aufgetreten. Den Grund nennt das Protokoll der Anwendung.
	 */
	public static ResKey NO_FORM_ERROR;

	/**
	 * @en Filling in the form was cut off, e.g. by a restart of the application. The language model was asked twice already, so it does not begin again by itself.
	 * @de Das Ausfüllen des Formulars wurde unterbrochen, z. B. durch einen Neustart der Anwendung. Das Sprachmodell wurde bereits zweimal gefragt, deshalb beginnt es nicht von selbst noch einmal.
	 */
	public static ResKey NO_FORM_CUT_OFF;

	/**
	 * @en The document has got another file meanwhile, so its form was not filled in. Ask for it again if you still need it.
	 * @de Das Dokument hat inzwischen eine andere Datei, deshalb wurde das Formular nicht ausgefüllt. Fordern Sie es erneut an, wenn Sie es noch brauchen.
	 */
	public static ResKey NO_FORM_FILE_CHANGED;

	/**
	 * @en The file is a scan without a text of its own. The values were only compared with what a language model has read from its pages before. It may have misread the same value
	 *     twice, so compare each one with the document.
	 * @de Die Datei ist ein Scan ohne eigenen Text. Die Werte sind nur mit dem verglichen, was ein Sprachmodell zuvor von den Seiten gelesen hat. Es kann denselben Wert zweimal
	 *     falsch gelesen haben, also jeden mit dem Dokument vergleichen.
	 */
	public static ResKey FORM_OF_SCAN;

	/**
	 * @en Left out, since what the language model has given is not printed in the document, stands at another line, or is no such value: {0}.
	 * @de Weggelassen, da das vom Sprachmodell Genannte nicht im Dokument steht, bei einer anderen Zeile steht oder kein solcher Wert ist: {0}.
	 */
	public static ResKey1 FORM_NOT_PRINTED__FIELDS;

	/**
	 * @en A language model has filled in the form. Nothing is booked until somebody has compared it with the document and confirmed it, in the open items.
	 * @de Ein Sprachmodell hat das Formular ausgefüllt. Gebucht wird erst, wenn jemand es unter „Offene Punkte“ mit dem Dokument verglichen und bestätigt hat.
	 */
	public static ResKey NOT_BOOKED_UNCONFIRMED;

	/**
	 * @en The document has no form that waits for somebody to confirm it.
	 * @de Das Dokument hat kein Formular, das auf eine Bestätigung wartet.
	 */
	public static ResKey ERROR_NO_FORM_TO_CONFIRM;

	/**
	 * @en The document has got another file since the form was filled in. Compare the form with the file as it is now, or have it filled in again.
	 * @de Das Dokument hat eine andere Datei bekommen, seit das Formular ausgefüllt wurde. Vergleichen Sie das Formular mit der jetzigen Datei, oder lassen Sie es neu ausfüllen.
	 */
	public static ResKey FORM_OTHER_FILE;

	/**
	 * @en Nobody has confirmed a form of this document that a language model has filled in.
	 * @de Zu diesem Dokument hat niemand ein Formular bestätigt, das ein Sprachmodell ausgefüllt hat.
	 */
	public static ResKey ERROR_NOT_CONFIRMED;

	/**
	 * @en The document is booked as the form says now. What only this document has brought and is something else now is taken back.
	 * @de Das Dokument wird gebucht, wie es das Formular jetzt angibt. Was nur dieses Dokument gebracht hat und jetzt anders ist, wird zurückgenommen.
	 */
	public static ResKey CONFIRM_AGAIN;

	/**
	 * @en Take back the form? It is removed, and with it what only this document has brought. Payments that go: {0}.
	 * @de Das Formular zurücknehmen? Es wird entfernt, und mit ihm, was nur dieses Dokument gebracht hat. Zahlungen, die verschwinden: {0}.
	 */
	public static ResKey1 TAKE_BACK__PAYMENTS;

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
	 * @en The purpose does not contain "{0}": {1}
	 * @de Der Verwendungszweck enthält „{0}“ nicht: {1}
	 */
	public static ResKey2 ERROR_NOT_IN_PURPOSE__TEXT_PURPOSE;

	/**
	 * @en The purpose contains "{0}": {1}
	 * @de Der Verwendungszweck enthält „{0}“: {1}
	 */
	public static ResKey2 ERROR_IN_PURPOSE__TEXT_PURPOSE;

	/**
	 * @en "{0}" is no regular expression. Write a \ before a character like ( or + that is meant as it is.
	 * @de „{0}“ ist kein regulärer Ausdruck. Schreiben Sie ein \ vor ein Zeichen wie ( oder +, das wörtlich gemeint ist.
	 */
	public static ResKey1 ERROR_NO_EXPRESSION__TEXT;

	/**
	 * @en Comparing the regular expression "{0}" takes too long. Write it in a simpler way.
	 * @de Der Vergleich mit dem regulären Ausdruck „{0}“ dauert zu lange. Schreiben Sie ihn einfacher.
	 */
	public static ResKey1 ERROR_EXPRESSION_TOO_SLOW__TEXT;

	/**
	 * @en This mark would fit almost every payment. Enter a number or a correspondent, too, or what the purpose has to contain.
	 * @de Dieses Kennzeichen würde auf fast jede Zahlung passen. Geben Sie auch eine Nummer oder einen Korrespondenten an oder was der Verwendungszweck enthalten muss.
	 */
	public static ResKey ERROR_MARK_FITS_ALL;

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
	 * @en The amount in the other currency and its exchange rate give the amount in EUR
	 * @de Der Betrag in der anderen Währung und sein Kurs ergeben den Betrag in EUR
	 */
	public static ResKey PASSED_RATE;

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
	 * @en All parts of the file can be read
	 * @de Alle Teile der Datei sind lesbar
	 */
	public static ResKey PASSED_FILE;

	/**
	 * @en All transactions are of the same account
	 * @de Alle Umsätze gehören zum selben Konto
	 */
	public static ResKey PASSED_ONE_ACCOUNT;

	/**
	 * @en Each line has an amount and a date
	 * @de Jede Zeile hat einen Betrag und ein Datum
	 */
	public static ResKey PASSED_LINES;

	/**
	 * @en No line is in several parts of the file
	 * @de Keine Zeile steht in mehreren Teilen der Datei
	 */
	public static ResKey PASSED_REPEATED;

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
	 * @en Automatically assigned: {0}, since it pays the invoice "{1}", because of {2}
	 * @de Automatisch zugeordnet: {0}, weil sie die Rechnung „{1}“ bezahlt, wegen {2}
	 */
	public static ResKey3 ASSIGNED_BY_INVOICE__ACCOUNT_INVOICE_REASON;

	/**
	 * @en A contract belongs to a dossier.
	 * @de Ein Vertrag gehört zu einer Akte.
	 */
	public static ResKey ERROR_CONTRACT_ALONE;

	/**
	 * @en "{0}" is a contract, and a contract keeps its account. Remove the contract first.
	 * @de „{0}“ ist ein Vertrag, und ein Vertrag behält sein Konto. Entfernen Sie zuerst den Vertrag.
	 */
	public static ResKey1 ERROR_ACCOUNT_OF_CONTRACT__DOSSIER;

	/**
	 * @en "{0}" is a bank account. It cannot be a contract, too. Create a dossier of its own for the contract.
	 * @de „{0}“ ist ein Bankkonto. Es kann nicht zugleich ein Vertrag sein. Legen Sie für den Vertrag eine eigene Akte an.
	 */
	public static ResKey1 ERROR_CONTRACT_WITH_IBAN__DOSSIER;

	/**
	 * @en The currency of "{0}" cannot be changed: the contract states its amounts in it.
	 * @de Die Währung von „{0}“ lässt sich nicht ändern: Der Vertrag nennt seine Beträge darin.
	 */
	public static ResKey1 ERROR_CURRENCY_OF_CONTRACT__ACCOUNT;

	/**
	 * @en The contract ends before it begins.
	 * @de Der Vertrag endet, bevor er beginnt.
	 */
	public static ResKey ERROR_END_BEFORE_START;

	/**
	 * @en Enter an amount above zero.
	 * @de Geben Sie einen Betrag über null ein.
	 */
	public static ResKey ERROR_CONTRACT_AMOUNT;

	/**
	 * @en Two amounts of the contract begin on the same day.
	 * @de Zwei Beträge des Vertrags beginnen am selben Tag.
	 */
	public static ResKey ERROR_SAME_DAY;

	/**
	 * @en Payment expected
	 * @de Zahlung erwartet
	 */
	public static ResKey LINE_EXPECTED;

	/**
	 * @en Payment did not come
	 * @de Zahlung ausgeblieben
	 */
	public static ResKey LINE_FAILED;

	/**
	 * @en Due on {0}
	 * @de Fällig am {0}
	 */
	public static ResKey1 PLAN_DUE__DAY;

	/**
	 * @en Due from {0} to {1}
	 * @de Fällig vom {0} bis {1}
	 */
	public static ResKey2 PLAN_DUE_UNTIL__FROM_TO;

	/**
	 * @en Not in the plan
	 * @de Nicht im Plan
	 */
	public static ResKey PLAN_NONE;

	/**
	 * @en An open payment may be it
	 * @de Vielleicht ist es eine offene Zahlung
	 */
	public static ResKey LINE_UNCLEAR_HINT;

	/**
	 * @en Due on {0} with {1}
	 * @de Fällig am {0} mit {1}
	 */
	public static ResKey2 PLAN_DUE_AMOUNT__DAY_AMOUNT;

	/**
	 * @en {0} payments did not come
	 * @de {0} Zahlungen ausgeblieben
	 */
	public static ResKey1 CONTRACT_FAILED__NUMBER;

	/**
	 * @en {0} per month
	 * @de {0} im Monat
	 */
	public static ResKey1 CONTRACT_MONTHLY__AMOUNT;

	/**
	 * @en {0} per quarter
	 * @de {0} im Vierteljahr
	 */
	public static ResKey1 CONTRACT_QUARTERLY__AMOUNT;

	/**
	 * @en {0} every six months
	 * @de {0} im Halbjahr
	 */
	public static ResKey1 CONTRACT_HALF_YEARLY__AMOUNT;

	/**
	 * @en {0} per year
	 * @de {0} im Jahr
	 */
	public static ResKey1 CONTRACT_YEARLY__AMOUNT;

	/**
	 * @en Next payment on {0}
	 * @de Nächste Zahlung am {0}
	 */
	public static ResKey1 CONTRACT_NEXT__DAY;

	/**
	 * @en Next payment on {0}: {1}
	 * @de Nächste Zahlung am {0}: {1}
	 */
	public static ResKey2 CONTRACT_NEXT__DAY_AMOUNT;

	/**
	 * @en Ends on {0}
	 * @de Endet am {0}
	 */
	public static ResKey1 CONTRACT_ENDS__DAY;

	/**
	 * @en Ended on {0}
	 * @de Beendet am {0}
	 */
	public static ResKey1 CONTRACT_ENDED__DAY;

	/**
	 * @en Payments that did not come: {0}
	 * @de Ausgebliebene Zahlungen: {0}
	 */
	public static ResKey1 CONTRACT_FAILED__DAYS;

	/**
	 * @en Payment of {0} not on a statement yet
	 * @de Zahlung vom {0} noch auf keinem Auszug
	 */
	public static ResKey1 CONTRACT_WAITING__DAY;

	/**
	 * @en {0} payments expected
	 * @de {0} Zahlungen erwartet
	 */
	public static ResKey1 LINES_EXPECTED__NUMBER;

	/**
	 * @en Not on a statement yet: {0} to {1}
	 * @de Noch auf keinem Auszug: {0} bis {1}
	 */
	public static ResKey2 LINES_WAITING__FROM_TO;

	/**
	 * @en Not on a statement yet
	 * @de Noch auf keinem Auszug
	 */
	public static ResKey LINE_WAITING;

	/**
	 * @en Amount differs from the contract
	 * @de Betrag weicht vom Vertrag ab
	 */
	public static ResKey OPEN_CONTRACT_DIFFERS;

	/**
	 * @en {0} instead of {1}
	 * @de {0} statt {1}
	 */
	public static ResKey2 AMOUNT_INSTEAD__PAID_EXPECTED;

	/**
	 * @en On {0}, {1} were paid. The contract expected {3} on {2}.
	 * @de Am {0} wurden {1} gezahlt. Fällig waren am {2} laut Vertrag {3}.
	 */
	public static ResKey4 AMOUNT_DIFFERS__DAY_PAID_DUE_EXPECTED;

	/**
	 * @en On {0}, {1} were paid. The contract expected {2}.
	 * @de Am {0} wurden {1} gezahlt. Laut Vertrag waren {2} fällig.
	 */
	public static ResKey3 AMOUNT_DIFFERS__DAY_PAID_EXPECTED;

	/**
	 * @en The payment fits several contracts, but the amount is not what they expect together. How is it to be split?
	 * @de Die Zahlung passt zu mehreren Verträgen, aber der Betrag ist nicht der, den sie zusammen erwarten. Wie verteilt er sich?
	 */
	public static ResKey ASK_CONTRACTS_DIFFER;

	/**
	 * @en This contract expects just this amount.
	 * @de Dieser Vertrag erwartet genau diesen Betrag.
	 */
	public static ResKey ASK_CONTRACT_FITS;

	/**
	 * @en These contracts together expect just this amount.
	 * @de Diese Verträge erwarten zusammen genau diesen Betrag.
	 */
	public static ResKey ASK_CONTRACTS_FIT;

	/**
	 * @en {0} due on {1}
	 * @de {0} fällig am {1}
	 */
	public static ResKey2 EXPECTED_ON__AMOUNT_DAY;

	/**
	 * @en Due together: {0}. Paid: {1}, which is {2} more. If the payment names a contract that is missing here, create it, and it counts, too.
	 * @de Zusammen fällig: {0}. Gezahlt: {1}, also {2} mehr. Nennt die Zahlung einen Vertrag, der hier fehlt, legen Sie ihn an, dann zählt er mit.
	 */
	public static ResKey3 CONTRACTS_MORE__EXPECTED_PAID_OVER;

	/**
	 * @en Due together: {0}. Paid: {1}, which is {2} less.
	 * @de Zusammen fällig: {0}. Gezahlt: {1}, also {2} weniger.
	 */
	public static ResKey3 CONTRACTS_LESS__EXPECTED_PAID_REST;

	/**
	 * @en For several contracts, {0} more than due
	 * @de Für mehrere Verträge, {0} mehr als fällig
	 */
	public static ResKey1 CONTRACTS_MORE__OVER;

	/**
	 * @en For several contracts, {0} less than due
	 * @de Für mehrere Verträge, {0} weniger als fällig
	 */
	public static ResKey1 CONTRACTS_LESS__REST;

	/**
	 * @en Automatically split: {0}, since these contracts together expect just this amount, because of {1}
	 * @de Automatisch aufgeteilt: {0}, weil diese Verträge zusammen genau diesen Betrag erwarten, wegen {1}
	 */
	public static ResKey2 ASSIGNED_SPLIT__ACCOUNTS_REASON;

	/**
	 * @en The name of the partner is so short that the contract needs its number: many payees have such a word.
	 * @de Der Name des Partners ist so kurz, dass der Vertrag seine Nummer braucht: Ein solches Wort haben viele Empfänger.
	 */
	public static ResKey ERROR_PARTNER_NEEDS_NUMBER;

	/**
	 * @en Refunded on {0}
	 * @de Erstattet am {0}
	 */
	public static ResKey1 INVOICE_REFUNDED__DAY;

	/**
	 * @en Partly refunded, {0} still to come
	 * @de Teilweise erstattet, {0} stehen aus
	 */
	public static ResKey1 INVOICE_PARTLY_REFUNDED__REST;

	/**
	 * @en New contract?
	 * @de Neuer Vertrag?
	 */
	public static ResKey OPEN_NEW_CONTRACT;

	/**
	 * @en Change of a contract
	 * @de Änderung eines Vertrags
	 */
	public static ResKey OPEN_CONTRACT_CHANGE;

	/**
	 * @en Advance payments differ from the bill
	 * @de Abschläge weichen von der Rechnung ab
	 */
	public static ResKey OPEN_BILL_DIFFERS;

	/**
	 * @en New amount from {0}: {1}. Until then, {2}.
	 * @de Neuer Betrag ab {0}: {1}. Bis dahin {2}.
	 */
	public static ResKey3 CONTRACT_NEW_AMOUNT__DAY_AMOUNT_PLANNED;

	/**
	 * @en Ends on {0}.
	 * @de Endet am {0}.
	 */
	public static ResKey1 CONTRACT_NEW_END__DAY;

	/**
	 * @en On {0}, {1} were paid already.
	 * @de Am {0} wurden schon {1} gezahlt.
	 */
	public static ResKey2 CONTRACT_PAID_ALREADY__DAY_AMOUNT;

	/**
	 * @en Advance payments {0}, all of them paid
	 * @de Abschläge {0}, stimmt
	 */
	public static ResKey1 ADVANCE_AGREES__AMOUNT;

	/**
	 * @en The bill deducts {0} for advance payments. {1} were paid, which is {2} less.
	 * @de Die Rechnung zieht {0} Abschläge ab. Gezahlt wurden {1}, also {2} weniger.
	 */
	public static ResKey3 ADVANCE_LESS__AMOUNT_PAID_REST;

	/**
	 * @en The bill deducts {0} for advance payments. {1} were paid, which is {2} more.
	 * @de Die Rechnung zieht {0} Abschläge ab. Gezahlt wurden {1}, also {2} mehr.
	 */
	public static ResKey3 ADVANCE_MORE__AMOUNT_PAID_OVER;

	/**
	 * @en The statements for {0} are not complete yet.
	 * @de Die Auszüge für {0} sind noch nicht vollständig.
	 */
	public static ResKey1 ADVANCE_WAITING__PERIOD;

	/**
	 * @en {0} paid, {1} on the bill
	 * @de {0} gezahlt, {1} laut Rechnung
	 */
	public static ResKey2 ADVANCE_INSTEAD__PAID_AMOUNT;

	/**
	 * @en Remaining debt as entered
	 * @de Eingetragene Restschuld
	 */
	public static ResKey LINE_DEBT;

	/**
	 * @en Interest, calculated
	 * @de Zinsen, berechnet
	 */
	public static ResKey LINE_INTEREST;

	/**
	 * @en Correction to the remaining debt of the lender
	 * @de Korrektur auf die Restschuld der Bank
	 */
	public static ResKey LINE_CORRECTION;

	/**
	 * @en until {0}, contained in the remaining debt
	 * @de bis {0}, in der Restschuld enthalten
	 */
	public static ResKey1 PLAN_BEFORE_DEBT__DAY;

	/**
	 * @en Interest
	 * @de Zinsen
	 */
	public static ResKey LOAN_INTEREST_DOSSIER;

	/**
	 * @en Interest {0} to {1}
	 * @de Zinsen {0} bis {1}
	 */
	public static ResKey2 LOAN_INTEREST__FROM_TO;

	/**
	 * @en paid off, {0} too much
	 * @de abbezahlt, {0} zu viel
	 */
	public static ResKey1 LOAN_OVERPAID__AMOUNT;

	/**
	 * @en {0} % interest
	 * @de {0} % Zinsen
	 */
	public static ResKey1 LOAN_RATE__PERCENT;

	/**
	 * @en remaining debt {0}, with interest until {1}
	 * @de Restschuld {0}, mit Zinsen bis {1}
	 */
	public static ResKey2 LOAN_DEBT__AMOUNT_DAY;

	/**
	 * @en paid off
	 * @de abbezahlt
	 */
	public static ResKey LOAN_PAID;

	/**
	 * @en The interest is part of the remaining debt, but it is no expense anywhere: the dossier for it is missing. Choose one with "Edit contract".
	 * @de Die Zinsen stecken in der Restschuld, sind aber nirgends eine Ausgabe: Die Akte dafür fehlt. Wählen Sie eine mit „Vertrag bearbeiten“.
	 */
	public static ResKey LOAN_WITHOUT_INTEREST;

	/**
	 * @en Enter the remaining debt and the day on which it was owed, or neither if the contract is no loan.
	 * @de Geben Sie die Restschuld und den Tag ein, an dem sie bestand, oder keines von beiden, wenn der Vertrag kein Darlehen ist.
	 */
	public static ResKey ERROR_LOAN_DEBT_AND_DAY;

	/**
	 * @en Enter a remaining debt above zero.
	 * @de Geben Sie eine Restschuld über null ein.
	 */
	public static ResKey ERROR_LOAN_DEBT;

	/**
	 * @en A loan needs an interest rate with its first amount. Enter 0 if there is no interest.
	 * @de Ein Darlehen braucht beim ersten Betrag einen Zinssatz. Geben Sie 0 ein, wenn keine Zinsen anfallen.
	 */
	public static ResKey ERROR_LOAN_RATE;

	/**
	 * @en Enter an interest rate between 0 and 100 percent.
	 * @de Geben Sie einen Zinssatz zwischen 0 und 100 Prozent ein.
	 */
	public static ResKey ERROR_NO_RATE;

	/**
	 * @en The interest cannot be booked on "{0}": it is a contract or a bank account.
	 * @de Die Zinsen lassen sich nicht auf „{0}“ buchen: Das ist ein Vertrag oder ein Bankkonto.
	 */
	public static ResKey1 ERROR_LOAN_INTEREST_PLACE__DOSSIER;

	/**
	 * @en The interest of a loan is booked on "{0}". It can be neither a contract nor a bank account.
	 * @de Auf „{0}“ werden die Zinsen eines Darlehens gebucht. Das kann weder ein Vertrag noch ein Bankkonto sein.
	 */
	public static ResKey1 ERROR_HAS_LOAN_INTEREST__DOSSIER;

	/**
	 * @en The currency of "{0}" cannot be changed: it is that of the loan whose interest is booked there.
	 * @de Die Währung von „{0}“ lässt sich nicht ändern: Es ist die des Darlehens, dessen Zinsen dort gebucht werden.
	 */
	public static ResKey1 ERROR_CURRENCY_OF_INTEREST__ACCOUNT;

	/**
	 * @en "{0}" is a loan, and its balance is the remaining debt. Remove the remaining debt from the contract first.
	 * @de „{0}“ ist ein Darlehen, und sein Saldo ist die Restschuld. Entfernen Sie zuerst die Restschuld aus dem Vertrag.
	 */
	public static ResKey1 ERROR_BALANCE_OF_LOAN__DOSSIER;

	/**
	 * @en This is the interest of the loan "{0}". Where it is booked is chosen with "Edit contract" there.
	 * @de Das sind die Zinsen des Darlehens „{0}“. Wohin sie gebucht werden, wählen Sie dort mit „Vertrag bearbeiten“.
	 */
	public static ResKey1 ERROR_INTEREST_OF_LOAN__DOSSIER;

	/**
	 * @en Statement of a loan differs
	 * @de Darlehensauszug weicht ab
	 */
	public static ResKey OPEN_LOAN_DIFFERS;

	/**
	 * @en The interest and the remaining debt agree with the calculation. The interest is booked.
	 * @de Zinsen und Restschuld stimmen mit der Berechnung überein. Die Zinsen sind gebucht.
	 */
	public static ResKey STATEMENT_BOOKED;

	/**
	 * @en The remaining debt agrees with the calculation. The interest since the day of the debt that is entered is booked.
	 * @de Die Restschuld stimmt mit der Berechnung überein. Gebucht sind die Zinsen seit dem Tag der eingetragenen Restschuld.
	 */
	public static ResKey STATEMENT_DEBT_AGREES;

	/**
	 * @en Interest and remaining debt are taken over as the lender states them.
	 * @de Zinsen und Restschuld sind übernommen, wie die Bank sie nennt.
	 */
	public static ResKey STATEMENT_TAKEN;

	/**
	 * @en interest {0} instead of {1}
	 * @de Zinsen {0} statt {1}
	 */
	public static ResKey2 STATEMENT_INTEREST__STATED_CALCULATED;

	/**
	 * @en remaining debt {0} instead of {1}
	 * @de Restschuld {0} statt {1}
	 */
	public static ResKey2 STATEMENT_DEBT__STATED_CALCULATED;

	/**
	 * @en The lender states something else than calculated: {0}.
	 * @de Die Bank nennt etwas anderes als berechnet: {0}.
	 */
	public static ResKey1 STATEMENT_DIFFERS__DIFFERENCES;

	/**
	 * @en The lender states something else than calculated: {0}. The calculation is kept, nothing is booked.
	 * @de Die Bank nennt etwas anderes als berechnet: {0}. Es bleibt bei der Berechnung, gebucht ist nichts.
	 */
	public static ResKey1 STATEMENT_LEFT__DIFFERENCES;

	/**
	 * @en It will be compared with the loan when the bank statements until {0} are there.
	 * @de Der Vergleich mit dem Darlehen wartet auf die Kontoauszüge bis {0}.
	 */
	public static ResKey1 STATEMENT_WAITS__DAY;

	/**
	 * @en The interest of this time is known from "{0}".
	 * @de Die Zinsen dieses Zeitraums sind aus „{0}“ bekannt.
	 */
	public static ResKey1 STATEMENT_COVERED__DOCUMENT;

	/**
	 * @en The interest of this time is known from another document.
	 * @de Die Zinsen dieses Zeitraums sind aus einem anderen Dokument bekannt.
	 */
	public static ResKey STATEMENT_COVERED;

	/**
	 * @en The remaining debt of the loan is entered for {0}. What was before is not compared.
	 * @de Die Restschuld des Darlehens ist für den {0} eingetragen. Was davor war, wird nicht verglichen.
	 */
	public static ResKey1 STATEMENT_BEFORE__DAY;

	/**
	 * @en On {0}, {1} were owed, but {2} are entered as the remaining debt of the loan.
	 * @de Am {0} waren es noch {1}, beim Darlehen ist aber eine Restschuld von {2} eingetragen.
	 */
	public static ResKey3 STATEMENT_OTHER_DEBT__DAY_STATED_ENTERED;

	/**
	 * @en To compare it with the loan, this is missing: {0}.
	 * @de Zum Vergleich mit dem Darlehen fehlt: {0}.
	 */
	public static ResKey1 STATEMENT_LACKS__NAMES;

	/**
	 * @en No loan of this correspondent with this number is entered.
	 * @de Es ist kein Darlehen dieses Korrespondenten mit dieser Nummer eingetragen.
	 */
	public static ResKey STATEMENT_NO_LOAN;

	/**
	 * @en "{0}" is a loan in another currency.
	 * @de „{0}“ ist ein Darlehen in einer anderen Währung.
	 */
	public static ResKey1 STATEMENT_CURRENCY__DOSSIER;

	/**
	 * @en According to the lender, one more payment of {0} was made. It may be missing on the loan here.
	 * @de Bei der Bank ist eine Zahlung von {0} mehr eingegangen. Vielleicht fehlt sie hier beim Darlehen.
	 */
	public static ResKey1 CAUSE_ONE_MORE__AMOUNT;

	/**
	 * @en According to the lender, {0} more payments of {1} were made. They may be missing on the loan here.
	 * @de Bei der Bank sind {0} Zahlungen von je {1} mehr eingegangen. Vielleicht fehlen sie hier beim Darlehen.
	 */
	public static ResKey2 CAUSE_MORE__NUMBER_AMOUNT;

	/**
	 * @en According to the lender, one payment of {0} less was made than is booked here.
	 * @de Bei der Bank ist eine Zahlung von {0} weniger eingegangen, als hier gebucht ist.
	 */
	public static ResKey1 CAUSE_ONE_LESS__AMOUNT;

	/**
	 * @en According to the lender, {0} payments of {1} less were made than are booked here.
	 * @de Bei der Bank sind {0} Zahlungen von je {1} weniger eingegangen, als hier gebucht sind.
	 */
	public static ResKey2 CAUSE_LESS__NUMBER_AMOUNT;

	/**
	 * @en According to the lender, {0} more were paid than is booked here.
	 * @de Bei der Bank sind {0} mehr eingegangen, als hier gebucht ist.
	 */
	public static ResKey1 CAUSE_PAID_MORE__AMOUNT;

	/**
	 * @en According to the lender, {0} less were paid than is booked here.
	 * @de Bei der Bank sind {0} weniger eingegangen, als hier gebucht ist.
	 */
	public static ResKey1 CAUSE_PAID_LESS__AMOUNT;

	/**
	 * @en With an interest rate of {0} % instead of {1} %, both would agree.
	 * @de Mit einem Zinssatz von {0} % statt {1} % würde beides stimmen.
	 */
	public static ResKey2 CAUSE_RATE__PERCENT_ENTERED;

	/**
	 * @en Interest: {0} from the bank, {1} calculated, difference {2}
	 * @de Zinsen: {0} laut Bank, {1} berechnet, Unterschied {2}
	 */
	public static ResKey3 COMPARED_INTEREST__STATED_CALCULATED_DIFFERENCE;

	/**
	 * @en Remaining debt: {0} from the bank, {1} calculated, difference {2}
	 * @de Restschuld: {0} laut Bank, {1} berechnet, Unterschied {2}
	 */
	public static ResKey3 COMPARED_DEBT__STATED_CALCULATED_DIFFERENCE;

	/**
	 * @en Income
	 * @de Erträge
	 */
	public static ResKey PORTFOLIO_INCOME;

	/**
	 * @en Fees
	 * @de Gebühren
	 */
	public static ResKey PORTFOLIO_FEES;

	/**
	 * @en Taxes
	 * @de Steuern
	 */
	public static ResKey PORTFOLIO_TAXES;

	/**
	 * @en Purchase
	 * @de Kauf
	 */
	public static ResKey TRADE_PURCHASE;

	/**
	 * @en Sale
	 * @de Verkauf
	 */
	public static ResKey TRADE_SALE;

	/**
	 * @en Dividend
	 * @de Dividende
	 */
	public static ResKey TRADE_DIVIDEND;

	/**
	 * @en Distribution
	 * @de Ausschüttung
	 */
	public static ResKey TRADE_DISTRIBUTION;

	/**
	 * @en Interest
	 * @de Zinsen
	 */
	public static ResKey TRADE_INTEREST;

	/**
	 * @en Split
	 * @de Split
	 */
	public static ResKey TRADE_SPLIT;

	/**
	 * @en Transfer in
	 * @de Einbuchung
	 */
	public static ResKey TRADE_TRANSFER_IN;

	/**
	 * @en Transfer out
	 * @de Ausbuchung
	 */
	public static ResKey TRADE_TRANSFER_OUT;

	/**
	 * @en Opening holding
	 * @de Anfangsbestand
	 */
	public static ResKey UNITS_OPENING;

	/**
	 * @en Settlement missing
	 * @de Abrechnung fehlt
	 */
	public static ResKey UNITS_MISSING;

	/**
	 * @en No portfolio of this area has the number {0}. The document is booked as soon as one gets it.
	 * @de Kein Depot dieses Bereichs hat die Nummer {0}. Sobald eines sie bekommt, wird das Dokument gebucht.
	 */
	public static ResKey1 NOT_BOOKED_UNKNOWN_PORTFOLIO__NUMBER;

	/**
	 * @en The document does not name its portfolio. It is booked when it is in the dossier of a portfolio and is read again.
	 * @de Das Dokument nennt sein Depot nicht. Es wird gebucht, sobald es in der Akte eines Depots liegt und erneut gelesen wird.
	 */
	public static ResKey NOT_BOOKED_NO_PORTFOLIO;

	/**
	 * @en The document does not say which security it is about.
	 * @de Das Dokument sagt nicht, um welches Wertpapier es geht.
	 */
	public static ResKey NOT_BOOKED_NO_SECURITY;

	/**
	 * @en The account of its security, its income, its fees or its taxes was deleted. Read the document again to book it anew.
	 * @de Das Konto seines Wertpapiers, seiner Erträge, seiner Gebühren oder seiner Steuern wurde gelöscht. Lesen Sie das Dokument erneut, um es neu zu buchen.
	 */
	public static ResKey NOT_BOOKED_ACCOUNT_DELETED;

	/**
	 * @en The price, the costs and the money of the settlement do not add up.
	 * @de Kurswert, Kosten und Geldbetrag der Abrechnung passen nicht zusammen.
	 */
	public static ResKey CHECK_SETTLEMENT;

	/**
	 * @en The settlement does not add up: the gross amount of {0} and fees and taxes of {1} give an end amount of {2}, but the document states {3}.
	 * @de Die Abrechnung geht nicht auf: Der Bruttobetrag von {0} und Gebühren und Steuern von {1} ergeben einen Endbetrag von {2}, im Dokument steht aber {3}.
	 */
	public static ResKey4 CHECK_NET__GROSS_CHARGES_EXPECTED_NET;

	/**
	 * @en The settlement does not add up: {0} units at {1} give {2}, but the document states a gross amount of {3}.
	 * @de Die Abrechnung geht nicht auf: {0} Stück zu {1} ergeben {2}, im Dokument steht aber ein Bruttobetrag von {3}.
	 */
	public static ResKey4 CHECK_GROSS__QUANTITY_PRICE_PRODUCT_GROSS;

	/**
	 * @en What the document has to say for being booked is missing: {0}.
	 * @de Es fehlt etwas, das zum Buchen im Dokument stehen muss: {0}.
	 */
	public static ResKey1 CHECK_MISSING__FIELD;

	/**
	 * @en day
	 * @de der Tag
	 */
	public static ResKey FIELD_DAY;

	/**
	 * @en number of units
	 * @de die Stückzahl
	 */
	public static ResKey FIELD_QUANTITY;

	/**
	 * @en gross amount
	 * @de der Bruttobetrag
	 */
	public static ResKey FIELD_GROSS;

	/**
	 * @en amount of a fee or a tax
	 * @de der Betrag einer Gebühr oder Steuer
	 */
	public static ResKey FIELD_CHARGE;

	/**
	 * @en kind of a fee or a tax
	 * @de die Art einer Gebühr oder Steuer
	 */
	public static ResKey FIELD_CHARGE_KIND;

	/**
	 * @en kind of the settlement
	 * @de die Art der Abrechnung
	 */
	public static ResKey FIELD_SETTLEMENT_KIND;

	/**
	 * @en taxes
	 * @de die Steuern
	 */
	public static ResKey FIELD_TAXES;

	/**
	 * @en net amount
	 * @de der Nettobetrag
	 */
	public static ResKey FIELD_NET;

	/**
	 * @en end of the period
	 * @de das Ende des Zeitraums
	 */
	public static ResKey FIELD_PERIOD;

	/**
	 * @en opening balance
	 * @de der Anfangssaldo
	 */
	public static ResKey FIELD_OPENING;

	/**
	 * @en closing balance
	 * @de der Endsaldo
	 */
	public static ResKey FIELD_CLOSING;

	/**
	 * @en lines
	 * @de die Umsätze
	 */
	public static ResKey FIELD_LINES;

	/**
	 * @en positions
	 * @de die Positionen
	 */
	public static ResKey FIELD_POSITIONS;

	/**
	 * @en total value
	 * @de der Gesamtwert
	 */
	public static ResKey FIELD_TOTAL;

	/**
	 * @en name of the bank
	 * @de der Name der Bank
	 */
	public static ResKey FIELD_BANK;

	/**
	 * @en number of the securities account
	 * @de die Nummer des Depots
	 */
	public static ResKey FIELD_PORTFOLIO;

	/**
	 * @en ISIN
	 * @de die ISIN
	 */
	public static ResKey FIELD_ISIN;

	/**
	 * @en WKN
	 * @de die WKN
	 */
	public static ResKey FIELD_WKN;

	/**
	 * @en name of the security
	 * @de der Name des Wertpapiers
	 */
	public static ResKey FIELD_SECURITY;

	/**
	 * @en price
	 * @de der Kurs
	 */
	public static ResKey FIELD_PRICE;

	/**
	 * @en currency of the price
	 * @de die Währung des Kurses
	 */
	public static ResKey FIELD_PRICE_CURRENCY;

	/**
	 * @en gross amount in the other currency
	 * @de der Bruttobetrag in der anderen Währung
	 */
	public static ResKey FIELD_ORIGINAL_AMOUNT;

	/**
	 * @en other currency
	 * @de die andere Währung
	 */
	public static ResKey FIELD_ORIGINAL_CURRENCY;

	/**
	 * @en exchange rate
	 * @de der Wechselkurs
	 */
	public static ResKey FIELD_EXCHANGE_RATE;

	/**
	 * @en fees and taxes
	 * @de die Gebühren und Steuern
	 */
	public static ResKey FIELD_CHARGES;

	/**
	 * @en day of payment
	 * @de der Zahltag
	 */
	public static ResKey FIELD_PAYMENT_DAY;

	/**
	 * @en value date
	 * @de die Valuta
	 */
	public static ResKey FIELD_VALUE_DAY;

	/**
	 * @en IBAN
	 * @de die IBAN
	 */
	public static ResKey FIELD_IBAN;

	/**
	 * @en title
	 * @de der Titel
	 */
	public static ResKey FIELD_LABEL;

	/**
	 * @en reference
	 * @de die Referenz
	 */
	public static ResKey FIELD_REFERENCE;

	/**
	 * @en time of the trade
	 * @de der Zeitpunkt des Geschäfts
	 */
	public static ResKey FIELD_EXECUTION_TIME;

	/**
	 * @en {0} (missing)
	 * @de {0} (fehlt)
	 */
	public static ResKey1 FIELD_MISSING__FIELD;

	/**
	 * @en {0} (printed with a minus: the document may take something back)
	 * @de {0} (mit Minus gedruckt: Das Dokument nimmt vielleicht etwas zurück)
	 */
	public static ResKey1 FIELD_WITH_MINUS__FIELD;

	/**
	 * @en {0} ({1})
	 * @de {0} ({1})
	 */
	public static ResKey2 FIELD_FOUND__FIELD_TEXTS;

	/**
	 * @en whether the units came in or went out
	 * @de ob die Stücke zu- oder abgingen
	 */
	public static ResKey FIELD_MOVEMENT;

	/**
	 * @en whether it is a split
	 * @de ob es ein Split ist
	 */
	public static ResKey FIELD_SPLIT;

	/**
	 * @en number of units bought with the income
	 * @de die Stückzahl der vom Ertrag gekauften Anteile
	 */
	public static ResKey FIELD_REINVESTED;

	/**
	 * @en price of the units bought with the income
	 * @de der Preis der vom Ertrag gekauften Anteile
	 */
	public static ResKey FIELD_REINVESTED_PRICE;

	/**
	 * @en ISIN of the security that is only named
	 * @de die ISIN des nur genannten Wertpapiers
	 */
	public static ResKey FIELD_ABOUT;

	/**
	 * @en settlements in the document
	 * @de die Abrechnungen im Dokument
	 */
	public static ResKey FIELD_PARTS;

	/**
	 * @en name of the account
	 * @de der Name des Kontos
	 */
	public static ResKey FIELD_ACCOUNT_NAME;

	/**
	 * @en beginning of the period
	 * @de der Beginn des Zeitraums
	 */
	public static ResKey FIELD_FROM;

	/**
	 * @en day of the opening balance
	 * @de der Tag des Anfangssaldos
	 */
	public static ResKey FIELD_OPENING_DAY;

	/**
	 * @en day of the export
	 * @de der Tag des Exports
	 */
	public static ResKey FIELD_EXPORTED_AT;

	/**
	 * @en amount
	 * @de der Betrag
	 */
	public static ResKey FIELD_AMOUNT;

	/**
	 * @en payee or payer
	 * @de der Zahlungspartner
	 */
	public static ResKey FIELD_COUNTERPARTY;

	/**
	 * @en account of the payee or payer
	 * @de das Konto des Zahlungspartners
	 */
	public static ResKey FIELD_COUNTERPARTY_ACCOUNT;

	/**
	 * @en BIC of the payee or payer
	 * @de die BIC des Zahlungspartners
	 */
	public static ResKey FIELD_COUNTERPARTY_BIC;

	/**
	 * @en purpose
	 * @de der Verwendungszweck
	 */
	public static ResKey FIELD_PURPOSE;

	/**
	 * @en booking text
	 * @de der Buchungstext
	 */
	public static ResKey FIELD_BOOKING_TEXT;

	/**
	 * @en balance
	 * @de der Saldo
	 */
	public static ResKey FIELD_BALANCE;

	/**
	 * @en end-to-end reference
	 * @de die Ende-zu-Ende-Referenz
	 */
	public static ResKey FIELD_END_TO_END;

	/**
	 * @en mandate reference
	 * @de die Mandatsreferenz
	 */
	public static ResKey FIELD_MANDATE;

	/**
	 * @en creditor ID
	 * @de die Gläubiger-ID
	 */
	public static ResKey FIELD_CREDITOR;

	/**
	 * @en value
	 * @de der Wert
	 */
	public static ResKey FIELD_VALUE;

	/**
	 * @en cost
	 * @de der Einstandswert
	 */
	public static ResKey FIELD_COST;

	/**
	 * @en {0} of a line
	 * @de {0} einer Zeile
	 */
	public static ResKey1 FIELD_OF_LINE__FIELD;

	/**
	 * @en {0} of a position
	 * @de {0} einer Position
	 */
	public static ResKey1 FIELD_OF_POSITION__FIELD;

	/**
	 * @en Not read correctly: {0}.
	 * @de Nicht richtig gelesen: {0}.
	 */
	public static ResKey1 CHECK_NOT_READ__FIELDS;

	/**
	 * @en Not read correctly: {1}.
	 * @de Nicht richtig gelesen: {1}.
	 */
	public static ResKey2 CHECK_NOT_READ__FIELDS_DETAILS;

	/**
	 * @en Nothing was read that could be booked.
	 * @de Es wurde nichts gelesen, was sich buchen ließe.
	 */
	public static ResKey CHECK_NOTHING;

	/**
	 * @en The document "{0}" of the bank says what this payment is for. Delete the document to change that.
	 * @de Das Dokument „{0}“ der Bank sagt, wofür diese Zahlung ist. Um das zu ändern, löschen Sie das Dokument.
	 */
	public static ResKey1 ERROR_SETTLED__DOCUMENT;

	/**
	 * @en The payment "{0}" does not consist of a settlement and a line of a bank account.
	 * @de Die Zahlung „{0}“ besteht nicht aus einer Abrechnung und einer Zeile eines Bankkontos.
	 */
	public static ResKey1 ERROR_NOT_JOINED__PAYMENT;

	/**
	 * @en A portfolio is always one of a dossier.
	 * @de Ein Depot gehört immer zu einer Akte.
	 */
	public static ResKey ERROR_PORTFOLIO_ALONE;

	/**
	 * @en The dossier "{0}" is a security and has to be below a portfolio.
	 * @de Die Akte „{0}“ ist ein Wertpapier und muss unter einem Depot liegen.
	 */
	public static ResKey1 ERROR_SECURITY_WITHOUT_PORTFOLIO__DOSSIER;

	/**
	 * @en The dossier stays a portfolio as long as securities are below it, e.g. "{0}".
	 * @de Die Akte bleibt ein Depot, solange Wertpapiere darunter liegen, z. B. „{0}“.
	 */
	public static ResKey1 ERROR_PORTFOLIO_HAS_SECURITIES__DOSSIER;

	/**
	 * @en The portfolio "{1}" already has the number {0}.
	 * @de Die Nummer {0} hat schon das Depot „{1}“.
	 */
	public static ResKey2 ERROR_PORTFOLIO_TAKEN__NUMBER_DOSSIER;

	/**
	 * @en Choose another dossier than "{0}": the one of a bank account, a contract, a security or a portfolio cannot be the one for income, fees or taxes.
	 * @de Wählen Sie eine andere Akte als „{0}“: Die eines Bankkontos, eines Vertrags, eines Wertpapiers oder eines Depots kann nicht die für Erträge, Gebühren oder Steuern sein.
	 */
	public static ResKey1 ERROR_NO_CATEGORY__DOSSIER;

	/**
	 * @en The dossier "{0}" cannot be both a contract and a portfolio or a security.
	 * @de Die Akte „{0}“ kann nicht zugleich Vertrag und Depot oder Wertpapier sein.
	 */
	public static ResKey1 ERROR_CONTRACT_AND_PORTFOLIO__DOSSIER;

	/**
	 * @en {0} is no valid ISIN. Check the number.
	 * @de {0} ist keine gültige ISIN. Prüfen Sie die Nummer.
	 */
	public static ResKey1 ERROR_NO_ISIN__ISIN;

	/**
	 * @en The security "{1}" of this portfolio already has the number {0}.
	 * @de Die Nummer {0} hat schon das Wertpapier „{1}“ dieses Depots.
	 */
	public static ResKey2 ERROR_SECURITY_TAKEN__NUMBER_DOSSIER;

	/**
	 * @en Units are booked on "{0}". It needs an ISIN or a WKN.
	 * @de Auf „{0}“ sind Stücke gebucht. Es braucht eine ISIN oder eine WKN.
	 */
	public static ResKey1 ERROR_NEEDS_ISIN__DOSSIER;

	/**
	 * @en "{0}" cannot be a security: it is a bank account or a contract, or not kept in EUR.
	 * @de „{0}“ kann kein Wertpapier sein: Es ist ein Bankkonto oder ein Vertrag, oder es wird nicht in EUR geführt.
	 */
	public static ResKey1 ERROR_CANNOT_BE_SECURITY__DOSSIER;

	/**
	 * @en "{0}" cannot become a security: payments without a number of units are booked on it.
	 * @de „{0}“ kann kein Wertpapier werden: Darauf sind Zahlungen ohne Stückzahl gebucht.
	 */
	public static ResKey1 ERROR_HAS_PAYMENTS__DOSSIER;

	/**
	 * @en The security "{0}" always has a balance.
	 * @de Das Wertpapier „{0}“ hat immer einen Saldo.
	 */
	public static ResKey1 ERROR_BALANCE_OF_SECURITY__DOSSIER;

	/**
	 * @en "{0}" is no security. Only a security has a number of units.
	 * @de „{0}“ ist kein Wertpapier. Nur bei einem Wertpapier gibt es eine Stückzahl.
	 */
	public static ResKey1 ERROR_NO_SECURITY__ACCOUNT;

	/**
	 * @en "{0}" is a security. Enter how many units were bought or sold: on the page of the dossier, with "Trade".
	 * @de „{0}“ ist ein Wertpapier. Geben Sie an, wie viele Stücke gekauft oder verkauft wurden: auf der Seite der Akte mit „Kauf oder Verkauf“.
	 */
	public static ResKey1 ERROR_NO_UNITS__ACCOUNT;

	/**
	 * @en Exchange into {0}
	 * @de Umtausch in {0}
	 */
	public static ResKey1 TRADE_EXCHANGE_INTO__SECURITY;

	/**
	 * @en Exchange of {0}
	 * @de Umtausch aus {0}
	 */
	public static ResKey1 TRADE_EXCHANGE_FROM__SECURITY;

	/**
	 * @en "{0}" is no portfolio and not below one.
	 * @de „{0}“ ist kein Depot und liegt auch unter keinem.
	 */
	public static ResKey1 ERROR_NO_PORTFOLIO__DOSSIER;

	/**
	 * @en Enter the ISIN or the WKN of the security.
	 * @de Geben Sie die ISIN oder die WKN des Wertpapiers ein.
	 */
	public static ResKey ERROR_ISIN_OR_WKN;

	/**
	 * @en Choose whether the units were bought or sold.
	 * @de Wählen Sie, ob gekauft oder verkauft wurde.
	 */
	public static ResKey ERROR_TRADE_KIND;

	/**
	 * @en Enter the number of units, without a minus sign.
	 * @de Geben Sie die Stückzahl ein, ohne Minuszeichen.
	 */
	public static ResKey ERROR_TRADE_QUANTITY;

	/**
	 * @en Enter the day.
	 * @de Geben Sie den Tag ein.
	 */
	public static ResKey ERROR_TRADE_DATE;

	/**
	 * @en Choose the account the money went through.
	 * @de Wählen Sie das Konto, über das das Geld lief.
	 */
	public static ResKey ERROR_TRADE_ACCOUNT;

	/**
	 * @en Enter what was paid or received in all, without a minus sign.
	 * @de Geben Sie ein, was insgesamt bezahlt wurde oder einging, ohne Minuszeichen.
	 */
	public static ResKey ERROR_TRADE_AMOUNT;

	/**
	 * @en Fees and taxes cannot be more than the whole amount of a purchase.
	 * @de Gebühren und Steuern können nicht mehr sein als der ganze Betrag eines Kaufs.
	 */
	public static ResKey ERROR_TRADE_COSTS;

	/**
	 * @en "{0}" cannot be the money of it: choose an open payment that was spent for a purchase, or came in for a sale.
	 * @de „{0}“ kann nicht das Geld dazu sein: Wählen Sie eine offene Zahlung, für einen Kauf eine Ausgabe, für einen Verkauf eine Einnahme.
	 */
	public static ResKey1 ERROR_TRADE_PAYMENT__PAYMENT;

	/**
	 * @en The costs of the document do not add up.
	 * @de Die Kosten im Dokument gehen nicht auf.
	 */
	public static ResKey CHECK_COSTS;

	/**
	 * @en The units, prices and values of the securities do not fit together.
	 * @de Stückzahlen, Kurse und Werte der Wertpapiere passen nicht zusammen.
	 */
	public static ResKey CHECK_POSITIONS;

	/**
	 * @en The document does not say clearly what has happened to the security.
	 * @de Das Dokument sagt nicht eindeutig, was mit dem Wertpapier geschehen ist.
	 */
	public static ResKey CHECK_MOVEMENT;

	/**
	 * @en Price, costs and money fit together
	 * @de Kurswert, Kosten und Geldbetrag passen zusammen
	 */
	public static ResKey PASSED_SETTLEMENT;

	/**
	 * @en The costs add up
	 * @de Die Kosten gehen auf
	 */
	public static ResKey PASSED_COSTS;

	/**
	 * @en Units, prices and values of the securities fit together
	 * @de Stückzahlen, Kurse und Werte der Wertpapiere passen zusammen
	 */
	public static ResKey PASSED_POSITIONS;

	/**
	 * @en What has happened to the security is clear
	 * @de Was mit dem Wertpapier geschehen ist, ist eindeutig
	 */
	public static ResKey PASSED_MOVEMENT;

	/**
	 * @en Until {0}
	 * @de Bis {0}
	 */
	public static ResKey1 GAIN_UNTIL__DAY;

	/**
	 * @en From {0}
	 * @de Ab {0}
	 */
	public static ResKey1 GAIN_FROM__DAY;

	/**
	 * @en Prices of {0} to {1}
	 * @de Kurse vom {0} bis {1}
	 */
	public static ResKey2 GAIN_PRICES__FROM_TO;

	/**
	 * @en No price for the end of {0}
	 * @de Kein Kurs für das Ende von {0}
	 */
	public static ResKey1 GAIN_NO_PRICE__YEAR;

	/**
	 * @en No price of {0} yet
	 * @de Noch kein Kurs aus {0}
	 */
	public static ResKey1 GAIN_NO_PRICE_YET__YEAR;

	/**
	 * @en Value on {0} not known
	 * @de Wert am {0} nicht bekannt
	 */
	public static ResKey1 GAIN_NO_OPENING__DAY;

	/**
	 * @en Value of the units transferred on {0} not known
	 * @de Wert der am {0} übertragenen Stücke nicht bekannt
	 */
	public static ResKey1 GAIN_NO_TRANSFER__DAY;

	/**
	 * @en {0} and {1} more
	 * @de {0} und {1} weitere
	 */
	public static ResKey2 GAIN_MORE__NAMES_NUMBER;

	/**
	 * @en Expenses
	 * @de Ausgaben
	 */
	public static ResKey EVALUATION_EXPENSES;

	/**
	 * @en Income
	 * @de Einnahmen
	 */
	public static ResKey EVALUATION_INCOME;

	/**
	 * @en Income minus expenses
	 * @de Einnahmen minus Ausgaben
	 */
	public static ResKey EVALUATION_DIFFERENCE;

	/**
	 * @en Unexplained
	 * @de Unerklärt
	 */
	public static ResKey EVALUATION_UNEXPLAINED;

	/**
	 * @en directly in "{0}"
	 * @de direkt in „{0}“
	 */
	public static ResKey1 EVALUATION_DIRECTLY__DOSSIER;

	/**
	 * @en calculated
	 * @de berechnet
	 */
	public static ResKey EVALUATION_CALCULATED;

	/**
	 * @en {0} of it calculated
	 * @de davon {0} berechnet
	 */
	public static ResKey1 EVALUATION_CALCULATED__AMOUNT;

	/**
	 * @en {0} until {1}
	 * @de {0} bis {1}
	 */
	public static ResKey2 EVALUATION_YEAR__UNTIL;

	/**
	 * @en Not known at the end of {0}
	 * @de Am Ende von {0} nicht bekannt
	 */
	public static ResKey1 EVALUATION_UNKNOWN__YEARS;

	static {
		initConstants(I18NConstants.class);
	}

}
