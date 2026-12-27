/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.text;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;

/**
 * Messages about the recognition of text.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Tesseract is not installed. Scans are found by their text once the language model has read them.
	 * @de Tesseract ist nicht installiert. Scans werden über ihren Text gefunden, sobald das Sprachmodell sie gelesen hat.
	 */
	public static ResKey PROBLEM_MISSING;

	/**
	 * @en Tesseract does not have the data for: {0}. No text is recognized in scans until it is installed or the languages are set differently.
	 * @de Tesseract fehlen die Daten für: {0}. In Scans wird kein Text erkannt, bis sie installiert oder die Sprachen anders eingestellt sind.
	 */
	public static ResKey1 PROBLEM_LANGUAGE__NAMES;

	/**
	 * @en No language is set for the text recognition. No text is recognized in scans.
	 * @de Für die Texterkennung ist keine Sprache eingestellt. In Scans wird kein Text erkannt.
	 */
	public static ResKey PROBLEM_NO_LANGUAGE;

	/**
	 * @en Tesseract does not work. The log of the application tells more. No text is recognized in scans.
	 * @de Tesseract funktioniert nicht. Mehr dazu steht im Protokoll der Anwendung. In Scans wird kein Text erkannt.
	 */
	public static ResKey PROBLEM_FAILING;

	static {
		initConstants(I18NConstants.class);
	}
}
