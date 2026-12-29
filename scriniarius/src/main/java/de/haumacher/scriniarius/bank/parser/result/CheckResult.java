/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

/**
 * The result of a named plausibility check of a parser script.
 *
 * @param name
 *        The name of the check, unique within a result.
 * @param passed
 *        Whether the document passed the check.
 * @param message
 *        The compared values, for the reader of a failed check.
 */
public record CheckResult(String name, boolean passed, String message) {
	// Pure data.
}
