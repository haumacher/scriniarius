/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.List;
import java.util.Map;

import jakarta.mail.MessagingException;

import com.top_logic.basic.Logger;
import com.top_logic.basic.util.ResKey;
import com.top_logic.layout.view.job.JobBody;
import com.top_logic.layout.view.job.JobMonitor;
import com.top_logic.util.error.TopLogicException;

/**
 * Tries to sign in at a mail server and lists the folders of the mailbox.
 *
 * <p>
 * The argument is the result of a {@link MailboxRequestAction}. The result is a dictionary with
 * <code>message</code>, what the administrator reads, <code>usable</code>, whether mails can be taken
 * from this mailbox, and <code>folders</code>, the names of its folders.
 * </p>
 */
public class MailboxTestJob implements JobBody {

	/** Key of the text in the result. */
	public static final String MESSAGE = "message";

	/** Key of the result that tells whether mails can be taken. */
	public static final String USABLE = "usable";

	/** Key of the folders in the result. */
	public static final String FOLDERS = "folders";

	@Override
	public Object run(JobMonitor job, List<Object> arguments) {
		MailFunctions.checkAdministrator();
		for (Object argument : arguments) {
			if (argument instanceof MailboxRequest request) {
				job.indeterminate();
				return test(request);
			}
		}
		throw new TopLogicException(I18NConstants.ERROR_NO_MAILBOX);
	}

	/** Tries the server and the password of the request. */
	static Map<String, Object> test(MailboxRequest request) {
		MailboxService service = MailboxService.getInstance();
		try (ImapConnection connection = service.connect(request.server(), request.password(), new OpenSockets())) {
			List<String> folders = connection.folders();
			boolean usable = connection.canMove();
			// Names what was tested, since the settings may be changed while the message is shown.
			ResKey message = usable
				? I18NConstants.TEST_SUCCEEDED__SERVER_LOGIN.fill(request.server().host(), request.server().login())
				: I18NConstants.PROBLEM_NO_MOVE;
			return Map.of(MESSAGE, message, USABLE, Boolean.valueOf(usable), FOLDERS, folders);
		} catch (MailProblem ex) {
			throw new TopLogicException(ex.getReason());
		} catch (MessagingException ex) {
			Logger.warn("The test of a mailbox failed: " + ImapConnection.location(ex), MailboxTestJob.class);
			throw new TopLogicException(I18NConstants.PROBLEM_CONNECTION);
		}
	}

}
