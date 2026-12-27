/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.IntDefault;

/**
 * How long devices are remembered.
 */
public interface RememberConfig extends ConfigurationItem {

	/** Configuration name of {@link #getUnusedDays()}. */
	String UNUSED_DAYS = "unused-days";

	/**
	 * The number of days after which a device that has not signed in its user is forgotten.
	 */
	@Name(UNUSED_DAYS)
	@IntDefault(90)
	int getUnusedDays();

}
