/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.Set;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * What an administrator has entered for a mailbox.
 *
 * @param mailbox
 *        The mailbox to change, <code>null</code> for a new one.
 * @param name
 *        What the mailbox is called in the application.
 * @param server
 *        The server and the login name.
 * @param password
 *        The password, <code>null</code> to keep the stored one.
 * @param folder
 *        The full name of the folder, <code>null</code> as long as none is chosen.
 * @param target
 *        What the attachments go to, <code>null</code> as long as nothing is chosen.
 * @param kinds
 *        The attachments to take, empty as long as none are chosen.
 */
record MailboxRequest(TLObject mailbox, String name, MailServer server, String password, String folder, TLObject target,
		Set<FileKind> kinds) {

	/** Without the password. */
	@Override
	public String toString() {
		return "MailboxRequest[" + name + "]";
	}

	/**
	 * The password to sign in with: the one entered, or the stored one, which is given to no other
	 * server than the one it was stored for.
	 */
	String effectivePassword() {
		if (password != null) {
			return password;
		}
		if (mailbox == null) {
			throw new TopLogicException(I18NConstants.ERROR_PASSWORD_MISSING);
		}
		if (!server.equals(Mailboxes.server(mailbox))) {
			throw new TopLogicException(I18NConstants.ERROR_PASSWORD_AGAIN);
		}
		try {
			return MailboxPasswords.read(mailbox, server, MailboxService.getInstance().getKeySecret());
		} catch (MailProblem ex) {
			ResKey reason = ex.getReason();
			throw new TopLogicException(reason);
		}
	}

}
