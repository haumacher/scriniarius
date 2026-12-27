/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;

/**
 * Messages about remembered devices.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Stay signed in on this device
	 */
	public static ResKey STAY_SIGNED_IN;

	/**
	 * @en Remembered the device "{0}".
	 */
	public static ResKey1 TX_REMEMBER_DEVICE__NAME;

	/**
	 * @en Forgot the device "{0}".
	 */
	public static ResKey1 TX_FORGET_DEVICE__NAME;

	/**
	 * @en Signed in with the device "{0}".
	 */
	public static ResKey1 TX_USE_DEVICE__NAME;

	static {
		initConstants(I18NConstants.class);
	}
}
