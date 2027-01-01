/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import de.haumacher.scriniarius.bank.parser.result.DocumentKind;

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

		/** The language model has not said what the document is. */
		NO_KIND,

		/** The document is none of those there is a form for. */
		OTHER_KIND,

		/** Nothing is booked from documents of this kind. */
		NOTHING_TO_BOOK,

		/** None of the parsers the language model has written passes. */
		NOT_PASSED;
	}

	private final Reason _reason;

	private final DocumentKind _kind;

	/**
	 * Creates a {@link DraftException}.
	 */
	public DraftException(Reason reason) {
		this(reason, null);
	}

	/**
	 * Creates a {@link DraftException} for a document of the given kind.
	 */
	public DraftException(Reason reason, DocumentKind kind) {
		super(reason.name());
		_reason = reason;
		_kind = kind;
	}

	/** Why there is no parser. */
	public Reason getReason() {
		return _reason;
	}

	/** What the document is, <code>null</code> if that is not the reason. */
	public DocumentKind getKind() {
		return _kind;
	}
}
