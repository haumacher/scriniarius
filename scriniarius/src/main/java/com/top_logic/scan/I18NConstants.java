/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scan;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Messages of scanning.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en The scan program "{0}" could not be started: {1}
	 * @de Das Scanprogramm "{0}" konnte nicht gestartet werden: {1}
	 */
	public static ResKey2 ERROR_SCAN_NOT_STARTED__COMMAND_MSG;

	/**
	 * @en Scanning failed: {0}
	 * @de Das Scannen ist fehlgeschlagen: {0}
	 */
	public static ResKey1 ERROR_SCAN_FAILED__MSG;

	/**
	 * @en The scanner did not answer within {0} seconds.
	 * @de Der Scanner hat nicht innerhalb von {0} Sekunden geantwortet.
	 */
	public static ResKey1 ERROR_SCAN_TIMEOUT__SECONDS;

	/**
	 * @en The value "{0}" cannot be passed to the scanner.
	 * @de Der Wert "{0}" kann nicht an den Scanner übergeben werden.
	 */
	public static ResKey1 ERROR_INVALID_SCAN_OPTION__VALUE;

	/**
	 * @en The file "{0}" is not a picture.
	 * @de Die Datei "{0}" ist kein Bild.
	 */
	public static ResKey1 ERROR_NO_PICTURE__NAME;

	/**
	 * @en The scanner has no document feeder.
	 * @de Der Scanner hat keinen Einzug.
	 */
	public static ResKey ERROR_NO_FEEDER;

	/**
	 * @en The feeder of the scanner cannot scan both sides of a sheet.
	 * @de Der Einzug des Scanners kann nicht beide Seiten eines Blatts scannen.
	 */
	public static ResKey ERROR_NO_DUPLEX;

	static {
		initConstants(I18NConstants.class);
	}
}
