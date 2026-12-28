/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.deleted;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;

/**
 * Messages about deleted documents.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en It is not among the deleted documents any more. Somebody else may have restored it.
	 * @de Es ist nicht mehr unter den gelöschten Dokumenten. Vielleicht hat es jemand anderes wiederhergestellt.
	 */
	public static ResKey ERROR_NOT_THERE;

	/**
	 * @en It was deleted together with something you may not restore.
	 * @de Es wurde zusammen mit etwas gelöscht, das Sie nicht wiederherstellen dürfen.
	 */
	public static ResKey ERROR_NO_ACCESS;

	/**
	 * @en It cannot be restored here: it was deleted in one step with other changes, which would be undone as well. Whoever did this can undo the whole step in the user menu, "My latest changes".
	 * @de Es lässt sich hier nicht wiederherstellen: Es wurde in einem Schritt mit anderen Änderungen gelöscht, die auch zurückgenommen würden. Wer das getan hat, kann den ganzen Schritt im Benutzermenü unter „Meine letzten Änderungen“ zurücknehmen.
	 */
	public static ResKey ERROR_OTHER_CHANGES;

	/**
	 * @en The area has this file again, as the document "{0}".
	 * @de Der Bereich hat diese Datei wieder, als Dokument „{0}“.
	 */
	public static ResKey1 ERROR_FILE_THERE__DOCUMENT;

	/**
	 * @en It cannot be restored: {0}
	 * @de Es lässt sich nicht wiederherstellen: {0}
	 */
	public static ResKey1 ERROR_CONFLICT__PROBLEMS;

	/**
	 * @en It comes back without what is not there any more: {0}
	 * @de Es kommt ohne das zurück, was es nicht mehr gibt: {0}
	 */
	public static ResKey1 WITHOUT__NAMES;

	/**
	 * @en Documents that come back together: {0}
	 * @de Dokumente, die zusammen zurückkommen: {0}
	 */
	public static ResKey1 TOGETHER__NUMBER;

	/**
	 * @en They come back without what is not there any more: {0}
	 * @de Sie kommen ohne das zurück, was es nicht mehr gibt: {0}
	 */
	public static ResKey1 ALL_WITHOUT__NAMES;

	/**
	 * @en With another one
	 * @de Mit einem weiteren
	 */
	public static ResKey WITH_ANOTHER;

	/**
	 * @en With {0} others
	 * @de Mit {0} weiteren
	 */
	public static ResKey1 WITH_OTHERS__NUMBER;

	/**
	 * @en Removed the deleted documents that cannot be restored any more.
	 * @de Gelöschte Dokumente entfernt, die sich nicht mehr wiederherstellen lassen.
	 */
	public static ResKey TX_CLEANUP;

	static {
		initConstants(I18NConstants.class);
	}
}
