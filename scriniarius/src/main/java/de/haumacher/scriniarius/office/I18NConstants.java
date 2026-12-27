/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;

/**
 * Messages about turning office files into PDF files.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en LibreOffice is missing on the server.
	 * @de LibreOffice fehlt auf dem Server.
	 */
	public static ResKey PROBLEM_MISSING;

	/**
	 * @en LibreOffice on the server fails with every file: {0}
	 * @de LibreOffice auf dem Server scheitert an jeder Datei: {0}
	 */
	public static ResKey1 PROBLEM_FAILS__REASON;

	/**
	 * @en The file is protected by a password. Remove the password in the program the file was made with, and add the file again.
	 * @de Die Datei ist mit einem Passwort geschützt. Entfernen Sie das Passwort in dem Programm, mit dem die Datei erstellt wurde, und fügen Sie die Datei erneut hinzu.
	 */
	public static ResKey ERROR_PROTECTED;

	/**
	 * @en The file could not be turned into a PDF file. It is probably damaged.
	 * @de Aus der Datei ließ sich keine PDF-Datei machen. Sie ist vermutlich beschädigt.
	 */
	public static ResKey ERROR_DAMAGED;

	/**
	 * @en Turning the file into a PDF file took longer than {0} seconds and was broken off. The file is probably too large.
	 * @de Das Umwandeln der Datei in eine PDF-Datei dauerte länger als {0} Sekunden und wurde abgebrochen. Vermutlich ist die Datei zu groß.
	 */
	public static ResKey1 ERROR_TOO_SLOW__SECONDS;

	/**
	 * @en The file is too large to be turned into a PDF file.
	 * @de Die Datei ist zu groß, um in eine PDF-Datei umgewandelt zu werden.
	 */
	public static ResKey ERROR_TOO_LARGE;

	/**
	 * @en The original file could not be read from the storage of the server.
	 * @de Die Originaldatei konnte nicht aus dem Speicher des Servers gelesen werden.
	 */
	public static ResKey ERROR_UNREADABLE;

	static {
		initConstants(I18NConstants.class);
	}
}
