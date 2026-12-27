/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions about the text of the files.
 */
@ScriptPrefix("scriniarius")
public class TextFunctions extends TLScriptFunctions {

	/**
	 * Why the server cannot recognize text in scans, e.g. since the data of a configured language is
	 * not installed. Nothing, if it can.
	 */
	@Label("Why no text is recognized in scans")
	public static ResKey textRecognitionProblem() {
		return TextService.Module.INSTANCE.isActive() ? TextService.Module.INSTANCE.getImplementationInstance().problem()
			: null;
	}

}
