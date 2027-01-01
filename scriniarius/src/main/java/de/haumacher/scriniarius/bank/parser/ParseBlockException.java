/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

/**
 * Failure of a parser block: the document does not have the content the parser script expects (a
 * missing anchor or field, a text that is no number, date, ...).
 */
public class ParseBlockException extends RuntimeException {

	private final String _problem;

	/** Whether the document does not have what was searched, see {@link #isMissing()}. */
	private boolean _isMissing;

	/**
	 * Creates a {@link ParseBlockException} whose message may quote the document.
	 */
	public ParseBlockException(String message) {
		this(message, (Throwable) null);
	}

	/**
	 * Creates a {@link ParseBlockException} for a text of the document that is not what was expected.
	 *
	 * @param problem
	 *        See {@link #getProblem()}.
	 * @param content
	 *        The text of the document. The message quotes it.
	 */
	public ParseBlockException(String problem, String content) {
		this(problem, content, null);
	}

	/**
	 * Creates a {@link ParseBlockException} for a text of the document that is not what was expected.
	 */
	public ParseBlockException(String problem, String content, Throwable cause) {
		super(problem + ": '" + content + "'", cause);
		_problem = problem;
	}

	private ParseBlockException(String problem, boolean isProblem) {
		super(problem);
		_problem = isProblem ? problem : null;
		_isMissing = isProblem;
	}

	/**
	 * The failure to find something the script names.
	 *
	 * @param problem
	 *        See {@link #getProblem()}.
	 */
	public static ParseBlockException missing(String problem) {
		return new ParseBlockException(problem, true);
	}

	/** Whether something was not found, which another document may well lack. Otherwise, something was found and is not what it should be. */
	public boolean isMissing() {
		return _isMissing;
	}

	/**
	 * What is wrong, without any text of the document, <code>null</code> if only the message says it, which may quote the document.
	 */
	public String getProblem() {
		return _problem;
	}

	/**
	 * Creates a {@link ParseBlockException} whose message may quote the document.
	 */
	public ParseBlockException(String message, Throwable cause) {
		super(message, cause);
		_problem = null;
	}
}
