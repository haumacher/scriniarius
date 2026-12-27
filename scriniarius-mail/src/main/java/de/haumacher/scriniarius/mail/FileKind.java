/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * The kinds of attachments a mailbox can take: the classifiers of <code>mailbox:FileKind</code>.
 */
enum FileKind {

	/** PDF files. */
	PDF,

	/** Images. */
	Picture,

	/** Files of office programs, plain text, and electronic invoices in XML. */
	Office,

	/** Everything else. */
	Other;

	/** What a mailbox takes that does not say so. */
	static final Set<FileKind> DEFAULT = Collections.unmodifiableSet(EnumSet.of(PDF, Picture, Office));

}
