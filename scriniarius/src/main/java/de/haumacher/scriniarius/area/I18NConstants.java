/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.area;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Messages about the areas of the archive.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en You have no access to the area this is to be put into.
	 * @de Sie haben keinen Zugriff auf den Bereich, in den dies gelegt werden soll.
	 */
	public static ResKey ERROR_NO_ACCESS_TO_AREA;

	/**
	 * @en "{0}" stays in its area: only a document can be moved to another one.
	 * @de „{0}“ bleibt in seinem Bereich: Nur ein Dokument lässt sich in einen anderen verschieben.
	 */
	public static ResKey1 ERROR_AREA_FIXED__OBJECT;

	/**
	 * @en "{0}" belongs to another area.
	 * @de „{0}“ gehört zu einem anderen Bereich.
	 */
	public static ResKey1 ERROR_OTHER_AREA__OBJECT;

	/**
	 * @en The name of an area is also that of a folder: it must not start with a dot or a tilde, not end with a dot or a space, and not contain any of the characters / \ : * ? " < > |
	 * @de Der Name eines Bereichs ist auch der eines Ordners: Er darf nicht mit einem Punkt oder einer Tilde beginnen, nicht mit einem Punkt oder einem Leerzeichen enden und keines der Zeichen / \ : * ? " < > | enthalten.
	 */
	public static ResKey ERROR_NO_FOLDER_NAME;

	/**
	 * @en There is already an area of this name.
	 * @de Es gibt schon einen Bereich dieses Namens.
	 */
	public static ResKey ERROR_NAME_TAKEN;

	/**
	 * @en "{0}" is already a further name of "{1}".
	 * @de „{0}“ ist schon ein weiterer Name von „{1}“.
	 */
	public static ResKey2 ERROR_IS_OTHER_NAME__NAME_OWNER;

	/**
	 * @en "{0}" has an entry of its own. Merge the two if they mean the same.
	 * @de „{0}“ hat einen eigenen Eintrag. Führen Sie die beiden zusammen, wenn sie dasselbe meinen.
	 */
	public static ResKey1 ERROR_IS_NAME__NAME;

	/**
	 * @en This belongs to the filing of a document: it answers from the area of the document that is being filed, and none is.
	 * @de Dies gehört zur Ablage eines Dokuments: Es antwortet aus dem Bereich des Dokuments, das gerade abgelegt wird, und das ist hier keines.
	 */
	public static ResKey ERROR_NO_FILING;

	static {
		initConstants(I18NConstants.class);
	}
}
