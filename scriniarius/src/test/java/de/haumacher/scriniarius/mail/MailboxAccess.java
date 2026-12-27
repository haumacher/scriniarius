/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.Map;

import com.top_logic.model.TLObject;

/**
 * What the dialog for a mailbox does, for tests in other packages.
 */
@SuppressWarnings("javadoc")
public final class MailboxAccess {

	/** Stores what is entered in the dialog. */
	public static TLObject store(TLObject settings) {
		return StoreMailboxAction.store(settings);
	}

	/** What "Test connection" answers. */
	public static Map<String, Object> test(TLObject settings) {
		return MailboxTestJob.test(withPassword(MailboxSettings.request(settings)));
	}

	/** What is kept of the input as long as the test runs, as text. */
	public static String print(TLObject settings) {
		return MailboxSettings.request(settings).toString();
	}

	private static MailboxRequest withPassword(MailboxRequest request) {
		return new MailboxRequest(request.mailbox(), request.name(), request.server(), request.effectivePassword(),
			request.folder(), request.target(), request.kinds());
	}

}
