/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.Date;
import java.util.List;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.error.TopLogicException;

/**
 * TL-Script functions for the mailboxes whose attachments are collected.
 *
 * <p>
 * None of them takes or returns a password. A mailbox is created and changed by the dialog, see
 * {@link StoreMailboxAction}. The functions check themselves that an administrator runs the script.
 * </p>
 */
@ScriptPrefix("mailbox")
public class MailFunctions extends TLScriptFunctions {

	/**
	 * Has a mailbox checked now instead of at the next time. Returns at once. Only an administrator may
	 * do so.
	 *
	 * <p>
	 * Example: <code>mailboxCheck($mailbox)</code>
	 * </p>
	 *
	 * @param mailbox
	 *        The mailbox.
	 */
	@Label("Check mailbox now")
	public static void check(TLObject mailbox) {
		checkMailbox(mailbox);
		MailboxService.getInstance().checkNow(mailbox);
	}

	/**
	 * When a mailbox was last checked since the start of the application, whether that succeeded or
	 * not. Only an administrator may ask.
	 *
	 * <p>
	 * Example: <code>mailboxLastChecked($mailbox)</code>
	 * </p>
	 *
	 * @param mailbox
	 *        The mailbox.
	 * @return The end of the last check, <code>null</code> if there was none yet.
	 */
	@Label("Last check of a mailbox")
	@SideEffectFree
	public static Date lastChecked(TLObject mailbox) {
		checkMailbox(mailbox);
		return MailboxService.getInstance().lastChecked(mailbox);
	}

	/**
	 * Whether a mailbox is being checked at this moment. Only an administrator may ask.
	 *
	 * <p>
	 * Example: <code>mailboxIsChecked($mailbox)</code>
	 * </p>
	 *
	 * @param mailbox
	 *        The mailbox.
	 */
	@Label("Mailbox is being checked")
	@SideEffectFree
	public static boolean isChecked(TLObject mailbox) {
		checkMailbox(mailbox);
		return MailboxService.getInstance().isChecked(mailbox);
	}

	/**
	 * Which attachments a mailbox takes. A mailbox of an earlier version that says nothing takes PDF files,
	 * pictures, office and text files. Only an administrator may ask.
	 *
	 * <p>
	 * Example: <code>mailboxFileKinds($mailbox)</code>
	 * </p>
	 *
	 * @param mailbox
	 *        The mailbox.
	 * @return The values of <code>mailbox:FileKind</code>.
	 */
	@Label("Files a mailbox takes")
	@SideEffectFree
	public static List<TLClassifier> fileKinds(TLObject mailbox) {
		checkMailbox(mailbox);
		return Mailboxes.classifiers(Mailboxes.data(mailbox).kinds());
	}

	/**
	 * Deletes a mailbox from the application, together with its password. The mailbox at the mail
	 * server stays as it is. Only an administrator may do so.
	 *
	 * <p>
	 * Example: <code>mailboxDelete($mailbox)</code>
	 * </p>
	 *
	 * @param mailbox
	 *        The mailbox.
	 */
	@Label("Delete mailbox")
	public static void delete(TLObject mailbox) {
		checkMailbox(mailbox);
		Mailboxes.delete(mailbox);
	}

	private static void checkMailbox(TLObject mailbox) {
		checkAdministrator();
		if (!Mailboxes.isMailbox(mailbox)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_MAILBOX);
		}
	}

	static void checkAdministrator() {
		if (!ThreadContext.isAdmin()) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ADMINISTRATOR);
		}
	}

}
