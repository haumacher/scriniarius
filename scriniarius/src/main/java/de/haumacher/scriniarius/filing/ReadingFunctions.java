/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.top_logic.ai.core.scripting.I18NConstants;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions about the reading of the documents by the language model, see
 * {@link ReadingService}.
 */
@ScriptPrefix("scriniarius")
public class ReadingFunctions extends TLScriptFunctions {

	/** The failures that a further attempt at the same document cannot but meet again. */
	private static final Set<ResKey> LIMITS = Set.of(
		I18NConstants.ERROR_OUTPUT_LIMIT_REACHED__TOKENS.fill(null).plain(),
		I18NConstants.ERROR_MODEL_OUTPUT_LIMIT_REACHED.plain(),
		I18NConstants.ERROR_CONTEXT_WINDOW_FULL.plain());

	/**
	 * What the reading of the documents is doing.
	 *
	 * <p>
	 * The answer is a dictionary: <code>reading</code> tells whether a document is being read,
	 * <code>document</code> is that document, or nothing if the user may not see it,
	 * <code>waiting</code> is the number of documents waiting that the user may see,
	 * <code>halted</code> tells whether a person has halted the reading, <code>problem</code> is
	 * the reason why the language model does not answer, if it does not, and
	 * <code>conversionProblem</code> the reason why office files cannot be turned into PDF files, if
	 * some wait for that.
	 * </p>
	 */
	@Label("State of the reading")
	@SideEffectFree
	public static Map<String, Object> readingStatus() {
		List<TLObject> reading = DocumentQueries.inState(ReadingService.READING);
		Map<String, Object> result = new HashMap<>();
		result.put("reading", Boolean.valueOf(!reading.isEmpty()));
		result.put("document", DocumentQueries.discoverable(reading).stream().findFirst().orElse(null));
		result.put("waiting",
			Integer.valueOf(DocumentQueries.discoverable(DocumentQueries.inState(ReadingService.PENDING)).size()));
		TLObject archive = ReadingService.archive();
		result.put("halted", Boolean.valueOf(Boolean.TRUE.equals(archive.tValueByName(ReadingService.HALTED))));
		result.put("problem", archive.tValueByName(ReadingService.PROBLEM));
		result.put("conversionProblem", archive.tValueByName(ReadingService.CONVERSION_PROBLEM));
		return result;
	}

	/**
	 * Whether a failure of the language model is due to the size of the document, so that reading it
	 * once more would only cost the same again.
	 *
	 * @param message
	 *        The message <code>try</code> gives for the failure.
	 */
	@Label("Whether a document is too large for the language model")
	@SideEffectFree
	public static boolean isTooLarge(Object message) {
		return message instanceof ResKey key && LIMITS.contains(key.plain());
	}

}
