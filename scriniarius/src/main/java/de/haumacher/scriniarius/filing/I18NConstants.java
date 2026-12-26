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
	 * @en Whether the language model answers has changed.
	 * @de Ob das Sprachmodell antwortet, hat sich geändert.
	 */
	public static ResKey TX_PROBLEM;

	/**
	 * @en What was read could not be stored. The log of the application tells why.
	 * @de Das Gelesene ließ sich nicht speichern. Den Grund nennt das Protokoll der Anwendung.
	 */
	public static ResKey ERROR_NOT_STORED;

	static {
		initConstants(I18NConstants.class);
	}
}
