/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Why the pages of a file cannot be changed.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en This PDF is digitally signed. Its pages cannot be changed, since any change would make the signature invalid.
	 * @de Dieses PDF ist digital signiert. Seine Seiten lassen sich nicht ändern, denn jede Änderung macht die Signatur ungültig.
	 */
	public static ResKey ERROR_SIGNED;

	/**
	 * @en This PDF is protected by a password. Its pages cannot be changed.
	 * @de Dieses PDF ist mit einem Passwort geschützt. Seine Seiten lassen sich nicht ändern.
	 */
	public static ResKey ERROR_PROTECTED;

	/**
	 * @en This file is damaged. Its pages cannot be changed.
	 * @de Diese Datei ist beschädigt. Ihre Seiten lassen sich nicht ändern.
	 */
	public static ResKey ERROR_DAMAGED;

	/**
	 * @en The pages of a file of the type "{0}" cannot be changed.
	 * @de Die Seiten einer Datei vom Typ „{0}“ lassen sich nicht ändern.
	 */
	public static ResKey1 ERROR_OTHER_TYPE__TYPE;

	/**
	 * @en The file has more than {0} pages. That is more than can be edited here.
	 * @de Die Datei hat mehr als {0} Seiten. Das sind mehr, als sich hier bearbeiten lassen.
	 */
	public static ResKey1 ERROR_TOO_MANY_PAGES__MAX;

	/**
	 * @en The picture has {0} megapixels. Only pictures of up to {1} megapixels can be made into a PDF.
	 * @de Das Bild hat {0} Megapixel. Nur aus Bildern bis {1} Megapixel lässt sich ein PDF machen.
	 */
	public static ResKey2 ERROR_PICTURE_TOO_LARGE__SIZE_MAX;

	/**
	 * @en The new documents would have more than {0} MB together. Split the file into fewer documents at once.
	 * @de Die neuen Dokumente hätten zusammen mehr als {0} MB. Teilen Sie die Datei in weniger Dokumente auf einmal.
	 */
	public static ResKey1 ERROR_PARTS_TOO_LARGE__MAX;

	static {
		initConstants(I18NConstants.class);
	}
}
