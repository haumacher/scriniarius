/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.config.annotation.Format;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.FormattedDefault;
import com.top_logic.basic.config.annotation.defaults.LongDefault;
import com.top_logic.basic.config.annotation.defaults.StringDefault;
import com.top_logic.basic.config.format.MillisFormat;

/**
 * Settings of turning office files into PDF files.
 */
public interface OfficeConfig extends ConfigurationItem {

	/** @see #getProgram() */
	String PROGRAM = "program";

	/** @see #getTimeLimit() */
	String TIME_LIMIT = "time-limit";

	/** @see #getMaxResultSize() */
	String MAX_RESULT_SIZE = "max-result-size";

	/**
	 * The program LibreOffice is started with: a name looked up in the search path of the server, or
	 * an absolute path.
	 */
	@Name(PROGRAM)
	@StringDefault("soffice")
	String getProgram();

	/**
	 * How long a file may take. After that, the program is ended and the file has failed.
	 */
	@Name(TIME_LIMIT)
	@Format(MillisFormat.class)
	@FormattedDefault("3min")
	long getTimeLimit();

	/**
	 * How many bytes the PDF file may have.
	 */
	@Name(MAX_RESULT_SIZE)
	@LongDefault(200L * 1024 * 1024)
	long getMaxResultSize();

	/** The settings of the application. */
	static OfficeConfig getInstance() {
		return ApplicationConfig.getInstance().getConfig(OfficeConfig.class);
	}

}
