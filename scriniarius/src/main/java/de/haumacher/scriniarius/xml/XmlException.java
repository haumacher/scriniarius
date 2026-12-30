/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.xml;

/**
 * An XML document cannot be read.
 */
public final class XmlException extends RuntimeException {

	/** Why a document cannot be read. */
	public enum Reason {
		/** It exceeds one of the limits of {@link XmlElement}. */
		TOO_LARGE,

		/** It is no well-formed XML. */
		DAMAGED,

		/** It has a document type, which can refer to other files. */
		DOCUMENT_TYPE
	}

	private final Reason _reason;

	XmlException(Reason reason) {
		this(reason, null);
	}

	XmlException(Reason reason, Throwable cause) {
		super(reason.name(), cause);
		_reason = reason;
	}

	/** Why the document cannot be read. */
	public Reason getReason() {
		return _reason;
	}

}
