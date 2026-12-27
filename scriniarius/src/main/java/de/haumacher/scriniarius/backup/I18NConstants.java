/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.backup;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Messages about the backup.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Backup {0} written ({1}).
	 * @de Sicherung {0} geschrieben ({1}).
	 */
	public static ResKey2 BACKUP_WRITTEN__FILE_SIZE;

	/**
	 * @en The backup failed, the older ones are kept. {0}
	 * @de Die Sicherung ist fehlgeschlagen, die älteren bleiben erhalten. {0}
	 */
	public static ResKey1 ERROR_BACKUP_FAILED__REASON;

	/**
	 * @en Only a H2 database can be backed up, but the application uses {0}. Back it up with the means of that database.
	 * @de Nur eine H2-Datenbank lässt sich sichern, die Anwendung verwendet aber {0}. Sichern Sie diese mit den Mitteln der Datenbank.
	 */
	public static ResKey1 ERROR_NOT_H2__DATABASE;

	/**
	 * @en The database is in memory only, there is no file to back up.
	 * @de Die Datenbank liegt nur im Speicher, es gibt keine Datei zum Sichern.
	 */
	public static ResKey ERROR_IN_MEMORY;

	/**
	 * @en There is no {0} at {1}.
	 * @de {0} ist unter {1} nicht vorhanden.
	 */
	public static ResKey2 ERROR_PART_MISSING__NAME_PATH;

	/**
	 * @en {0} cannot be read: {1}
	 * @de {0} lässt sich nicht lesen: {1}
	 */
	public static ResKey2 ERROR_PART_UNREADABLE__NAME_REASON;

	/**
	 * @en An old backup cannot be deleted: {0}
	 * @de Eine alte Sicherung lässt sich nicht löschen: {0}
	 */
	public static ResKey1 OLD_NOT_DELETED__REASON;

	static {
		initConstants(I18NConstants.class);
	}
}
