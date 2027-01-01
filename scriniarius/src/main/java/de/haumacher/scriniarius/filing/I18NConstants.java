/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;

/**
 * Messages about the reading of the documents.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Reading the document.
	 * @de Dokument wird gelesen.
	 */
	public static ResKey TX_READING;

	/**
	 * @en Turned the file of the document into a PDF file.
	 * @de Datei des Dokuments in eine PDF-Datei umgewandelt.
	 */
	public static ResKey TX_CONVERTED;

	/**
	 * @en Filed document.
	 * @de Dokument abgelegt.
	 */
	public static ResKey TX_FILED;

	/**
	 * @en Read the numbers of the document.
	 * @de Nummern des Dokuments gelesen.
	 */
	public static ResKey TX_NUMBERS;

	/**
	 * @en Stored the texts of a document for its parser.
	 * @de Texte eines Dokuments für seinen Parser gespeichert.
	 */
	public static ResKey TX_TEXTS;

	/**
	 * @en Booked a document as its new parser reads it.
	 * @de Dokument so gebucht, wie sein neuer Parser es liest.
	 */
	public static ResKey TX_REPLACED;

	/**
	 * @en Stored what a document of a bank says.
	 * @de Angaben eines Dokuments einer Bank gespeichert.
	 */
	public static ResKey TX_FORM;

	/**
	 * @en What the documents wait for has changed.
	 * @de Worauf die Dokumente warten, hat sich geändert.
	 */
	public static ResKey TX_PROBLEM;

	/**
	 * @en What was read could not be stored. The log of the application tells why.
	 * @de Das Gelesene ließ sich nicht speichern. Den Grund nennt das Protokoll der Anwendung.
	 */
	public static ResKey ERROR_NOT_STORED;

	/**
	 * @en A parser fits the document now: it is read again.
	 * @de Zu dem Dokument passt jetzt ein Parser: Es wird erneut gelesen.
	 */
	public static ResKey TX_READ_AGAIN;

	/**
	 * @en The language model works on a document of a bank.
	 * @de Das Sprachmodell bearbeitet ein Dokument einer Bank.
	 */
	public static ResKey TX_WRITING_PARSER;

	/**
	 * @en Took the text of the files.
	 * @de Text der Dateien übernommen.
	 */
	public static ResKey TX_TEXT;

	/**
	 * @en Recognized the text of a scan.
	 * @de Text eines Scans erkannt.
	 */
	public static ResKey TX_RECOGNIZED;

	static {
		initConstants(I18NConstants.class);
	}
}
