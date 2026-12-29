/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

/**
 * The value a parser script returned has not the structure of a {@link ParseResult}.
 */
public class MalformedResultException extends Exception {

	/**
	 * Creates a {@link MalformedResultException}.
	 *
	 * @param path
	 *        The place in the result, e.g. <code>transactions[0].postings[1].value</code>.
	 * @param problem
	 *        What is wrong there.
	 */
	public MalformedResultException(String path, String problem) {
		super(path + ": " + problem);
	}
}
