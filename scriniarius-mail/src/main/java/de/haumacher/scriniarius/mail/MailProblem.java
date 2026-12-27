/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import com.top_logic.basic.util.ResKey;

/**
 * A mailbox cannot be checked, for a reason an administrator understands.
 *
 * <p>
 * It has no cause: the messages of a mail library quote what the server has said.
 * </p>
 */
final class MailProblem extends Exception {

	private final ResKey _reason;

	/**
	 * Creates a {@link MailProblem}.
	 */
	MailProblem(ResKey reason) {
		super(reason.toString());
		_reason = reason;
	}

	/** What the administrator reads. */
	ResKey getReason() {
		return _reason;
	}

}
