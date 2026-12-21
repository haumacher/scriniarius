/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scriniarius;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;

/**
 * Messages of the application.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en The language model was not asked: the limit of output tokens is missing or below 1.
	 * @de Das Sprachmodell wurde nicht gefragt: Die Grenze der Ausgabe-Token fehlt oder ist kleiner als 1.
	 */
	public static ResKey ERROR_NO_MAX_TOKENS;

	static {
		initConstants(I18NConstants.class);
	}
}
