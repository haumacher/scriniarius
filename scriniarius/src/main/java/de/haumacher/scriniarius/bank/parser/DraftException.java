/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

/**
 * No parser was written for a document. The reason names nothing of the content of the document.
 */
public class DraftException extends RuntimeException {

	/** Why there is no parser. */
	public enum Reason {
		/** The file is neither a PDF nor a text, or cannot be opened. */
		UNREADABLE,

		/** The pages are pictures only. */
		NO_TEXT,

		/** The language model cannot take a document of this size. */
		TOO_LONG,

		/** The language model does not answer. */
		NO_MODEL,

		/** The language model has used up its output for thinking, or has said nothing, several times in a row. */
		NO_ANSWER,

		/** None of the parsers the language model has written passes. */
		NOT_PASSED;
	}

	private final Reason _reason;

	/**
	 * Creates a {@link DraftException}.
	 */
	public DraftException(Reason reason) {
		super(reason.name());
		_reason = reason;
	}

	/** Why there is no parser. */
	public Reason getReason() {
		return _reason;
	}
}
