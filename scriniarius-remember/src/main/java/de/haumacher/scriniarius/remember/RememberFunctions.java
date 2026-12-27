/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions about remembered devices.
 */
@ScriptPrefix(RememberFunctions.PREFIX)
public class RememberFunctions extends TLScriptFunctions {

	/** What the names of all functions of this class start with. */
	public static final String PREFIX = "remember";

	/**
	 * Whether a remembered device still signs in its user.
	 *
	 * @param device
	 *        An object of the type <code>remember:Device</code>.
	 * @return <code>false</code> if it has not been used for too long, or the password has been changed
	 *         since.
	 */
	@Label("Remembered device is valid")
	@SideEffectFree
	public static boolean isValid(@Mandatory TLObject device) {
		return RememberedDevices.isValid(device);
	}

}
