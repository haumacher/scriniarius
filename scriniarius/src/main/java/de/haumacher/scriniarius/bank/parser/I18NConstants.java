/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * What a user is told about the parsers a language model has written and that did not pass. The model itself gets more exact texts in
 * English.
 */
@SuppressWarnings("javadoc")
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en The language model ended without an answer.
	 * @de Das Sprachmodell hat ohne Antwort geendet.
	 */
	public static ResKey ROUND_SILENT;

	/**
	 * @en The answer of the language model was no parser.
	 * @de Die Antwort des Sprachmodells war kein Parser.
	 */
	public static ResKey ROUND_NO_PARSER;

	/**
	 * @en The script failed: {0}
	 * @de Das Skript ist gescheitert: {0}
	 */
	public static ResKey1 ROUND_SCRIPT_FAILED__MESSAGE;

	/**
	 * @en The parser does not return what is needed for booking, or nothing that shows whether it is complete.
	 * @de Der Parser liefert nicht, was zum Buchen nötig ist, oder nichts, woran sich die Vollständigkeit zeigt.
	 */
	public static ResKey ROUND_INCOMPLETE;

	/**
	 * @en The script looks at fixed places of the page, so that it would fail for the next document.
	 * @de Das Skript sucht an festen Stellen der Seite und würde am nächsten Dokument scheitern.
	 */
	public static ResKey ROUND_FIXED_POSITIONS;

	/**
	 * @en “{0}” is not read from the document as it is printed there. A check would compare a value with itself.
	 * @de „{0}“ wird nicht so aus dem Dokument gelesen, wie es dort gedruckt ist. Eine Prüfung würde einen Wert mit sich selbst vergleichen.
	 */
	public static ResKey1 ROUND_NOT_READ__ENTRY;

	/**
	 * @en The parser contains values of the document: {0}
	 * @de Der Parser enthält Werte des Dokuments: {0}
	 */
	public static ResKey1 ROUND_VALUES__VALUES;

	/**
	 * @en The parser contains values of another document the language model was shown.
	 * @de Der Parser enthält Werte eines anderen Dokuments, das dem Sprachmodell gezeigt wurde.
	 */
	public static ResKey ROUND_VALUES_OF_OTHERS;

	/**
	 * @en The parser does not recognize the document, since these texts are not at its beginning: {0}
	 * @de Der Parser erkennt das Dokument nicht, da diese Texte nicht an seinem Anfang stehen: {0}
	 */
	public static ResKey1 ROUND_NOT_PRINTED__TEXTS;

	/**
	 * @en The parser does not say by which texts it recognizes its documents.
	 * @de Der Parser sagt nicht, an welchen Texten er seine Dokumente erkennt.
	 */
	public static ResKey ROUND_NO_SIGNATURE;

	/**
	 * @en The parser does not recognize documents of this kind for certain: the texts it looks for are too few or too short.
	 * @de Der Parser erkennt Dokumente dieser Art nicht sicher: Es sind zu wenige oder zu kurze Texte, nach denen er sucht.
	 */
	public static ResKey ROUND_WEAK_SIGNATURE;

	/**
	 * @en The parser does not recognize documents of this kind for certain: none of the texts it looks for names the bank.
	 * @de Der Parser erkennt Dokumente dieser Art nicht sicher: Keiner der Texte, nach denen er sucht, nennt die Bank.
	 */
	public static ResKey ROUND_NO_BANK;

	/**
	 * @en The parser also fits documents that "{0}" reads.
	 * @de Der Parser passt auch zu Dokumenten, die „{0}“ liest.
	 */
	public static ResKey1 ROUND_FITS_OTHER__TYPE;

	/**
	 * @en With document {0} of those the language model was shown: {1}
	 * @de Am {0}. der Dokumente, die dem Sprachmodell gezeigt wurden: {1}
	 */
	public static ResKey2 ROUND_OF_DOCUMENT__NUMBER_REASON;

	/**
	 * @en The documents shown so far are read, but not another one of the area, which is shown to the language model now: {0}
	 * @de Die bisher gezeigten Dokumente werden gelesen, aber nicht ein weiteres des Bereichs, das dem Sprachmodell jetzt auch gezeigt wird: {0}
	 */
	public static ResKey1 ROUND_FAILS_OTHER__REASON;

	/**
	 * @en The document shown last is given up: the attempts for it bring nothing new.
	 * @de Das zuletzt gezeigte Dokument wird aufgegeben: Die Versuche dafür bringen nichts Neues.
	 */
	public static ResKey ROUND_GIVEN_UP;

	/**
	 * @en The language model takes one of the documents it was shown for something else, but the parser still fits it.
	 * @de Das Sprachmodell hält eines der gezeigten Dokumente für etwas anderes, aber der Parser passt noch dazu.
	 */
	public static ResKey ROUND_STILL_FITS;

	static {
		initConstants(I18NConstants.class);
	}
}
