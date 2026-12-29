/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

/**
 * Failure of a parser block: the document does not have the content the parser script expects (a
 * missing anchor or field, a text that is no number, date, ...).
 */
public class ParseBlockException extends RuntimeException {

	/**
	 * Creates a {@link ParseBlockException}.
	 */
	public ParseBlockException(String message) {
		super(message);
	}

	/**
	 * Creates a {@link ParseBlockException}.
	 */
	public ParseBlockException(String message, Throwable cause) {
		super(message, cause);
	}
}
