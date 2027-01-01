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
	 * @en The parser does not return what is needed for booking: {0}
	 * @de Der Parser liefert nicht, was zum Buchen nötig ist: {0}
	 */
	public static ResKey1 ROUND_INCOMPLETE__MESSAGE;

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
	 * @en The parser does not recognize documents of this kind for certain: {0}
	 * @de Der Parser erkennt Dokumente dieser Art nicht sicher: {0}
	 */
	public static ResKey1 ROUND_SIGNATURE__MESSAGE;

	/**
	 * @en The parser also fits documents that "{0}" reads.
	 * @de Der Parser passt auch zu Dokumenten, die „{0}“ liest.
	 */
	public static ResKey1 ROUND_FITS_OTHER__TYPE;

	/**
	 * @en With the document "{0}": {1}
	 * @de Am Dokument „{0}“: {1}
	 */
	public static ResKey2 ROUND_OF_DOCUMENT__TITLE_REASON;

	/**
	 * @en The documents shown so far are read, but not “{0}”, which is shown to the language model now: {1}
	 * @de Die bisher gezeigten Dokumente werden gelesen, aber nicht „{0}“, das dem Sprachmodell jetzt auch gezeigt wird: {1}
	 */
	public static ResKey2 ROUND_FAILS_OTHER__TITLE_REASON;

	/**
	 * @en The document “{0}” is given up: the attempts for it bring nothing new.
	 * @de Das Dokument „{0}“ wird aufgegeben: Die Versuche dafür bringen nichts Neues.
	 */
	public static ResKey1 ROUND_GIVEN_UP__TITLE;

	/**
	 * @en The language model takes the document “{0}” for something else, but the parser still fits it.
	 * @de Das Sprachmodell hält das Dokument „{0}“ für etwas anderes, aber der Parser passt noch dazu.
	 */
	public static ResKey1 ROUND_STILL_FITS__TITLE;

	static {
		initConstants(I18NConstants.class);
	}
}
