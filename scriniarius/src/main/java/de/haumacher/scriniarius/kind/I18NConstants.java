/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.kind;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey1;

/**
 * Messages about the kinds of documents.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en There is already a kind named "{0}". The names of the kinds have to differ in all languages.
	 * @de Es gibt schon eine Art mit dem Namen „{0}“. Die Namen der Arten müssen sich in allen Sprachen unterscheiden.
	 */
	public static ResKey1 ERROR_NAME_TAKEN__NAME;

	/**
	 * @en This kind already has a value named "{0}". The names of its values have to differ in all languages.
	 * @de Diese Art hat schon einen Wert mit dem Namen „{0}“. Die Namen ihrer Werte müssen sich in allen Sprachen unterscheiden.
	 */
	public static ResKey1 ERROR_VALUE_NAME_TAKEN__NAME;

	static {
		initConstants(I18NConstants.class);
	}
}
