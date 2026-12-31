/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

/**
 * A document could not be parsed: there is no result at all.
 *
 * <p>
 * A document that was parsed but fails a plausibility check is no such failure: it has a result
 * whose check is marked as failed.
 * </p>
 */
public class DocumentParseException extends Exception {

	/**
	 * Why parsing failed.
	 */
	public enum Reason {
		/** There is no parser script for the document type. */
		UNKNOWN_DOCUMENT_TYPE,

		/** The content is no readable PDF. */
		UNREADABLE_DOCUMENT,

		/**
		 * The parser script itself is broken: it cannot be read or compiled, or it uses a function a
		 * parser script must not use.
		 */
		INVALID_SCRIPT,

		/**
		 * The script failed on the document: the document does not have the layout the script
		 * expects (a missing anchor or field, a text that is no number, ...).
		 */
		EVALUATION_FAILED,

		/** The script returned a value that has not the structure of a parser result. */
		MALFORMED_RESULT
	}

	private final Reason _reason;

	private final String _documentType;

	/**
	 * Creates a {@link DocumentParseException}.
	 */
	public DocumentParseException(Reason reason, String documentType, String message, Throwable cause) {
		super(message, cause);
		_reason = reason;
		_documentType = documentType;
	}

	/**
	 * Why parsing failed.
	 */
	public Reason getReason() {
		return _reason;
	}

	/**
	 * What the document does not have, without any text of the document: the message may quote it.
	 */
	public String getProblem() {
		Throwable root = this;
		for (Throwable cause = getCause(); cause != null && cause != root; cause = cause.getCause()) {
			if (cause instanceof ParseBlockException failure && failure.getProblem() != null) {
				return failure.getProblem();
			}
			root = cause;
		}
		return root.getClass().getSimpleName();
	}

	/**
	 * The document type the document should have been parsed as.
	 */
	public String getDocumentType() {
		return _documentType;
	}
}
