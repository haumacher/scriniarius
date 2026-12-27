/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import jakarta.mail.FetchProfile;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessageRemovedException;
import jakarta.mail.MessagingException;
import jakarta.mail.UIDFolder;
import jakarta.mail.util.SharedFileInputStream;

import org.eclipse.angus.mail.imap.IMAPFolder;
import org.eclipse.angus.mail.imap.IMAPMessage;

import com.top_logic.basic.Logger;
import com.top_logic.basic.Settings;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.mail.MailAttachments.Attachment;
import de.haumacher.scriniarius.mail.MailboxService.Stopped;

/**
 * One check of one mailbox: takes the attachments of the mails in its folder and moves each mail that
 * is done to a subfolder.
 *
 * <p>
 * The documents are stored before the mail is moved. If the application ends in between, the next check
 * takes the mail again, and the application recognizes the files it has. A mail that could not be done
 * for a reason that may pass stays where it is.
 * </p>
 *
 * <p>
 * The log gets the name of the mailbox and what went wrong, but nothing of a mail: no subject, no
 * sender, no name of a file.
 * </p>
 */
final class MailboxCheck {

	/**
	 * How a check ended.
	 *
	 * @param problem
	 *        What the administrator should know, <code>null</code> if everything went well.
	 * @param connected
	 *        Whether the folder could be read. A single mail that could not be done is no reason to check
	 *        less often.
	 * @param more
	 *        Whether there are further mails, for which there was no time.
	 */
	record Result(ResKey problem, boolean connected, boolean more) {
		// Only data.
	}

	private final MailboxService _service;

	private final Mailboxes.Data _mailbox;

	private final Retries _retries;

	private final OpenSockets _sockets = new OpenSockets();

	private volatile boolean _ended;

	/**
	 * Creates a {@link MailboxCheck}.
	 */
	MailboxCheck(MailboxService service, Mailboxes.Data mailbox, Retries retries) {
		_service = service;
		_mailbox = mailbox;
		_retries = retries;
	}

	/** The mailbox with the settings at the beginning of the check. */
	Mailboxes.Data getMailbox() {
		return _mailbox;
	}

	/** Ends the check from another thread. Its result is of no interest any more. */
	void end() {
		_ended = true;
		_sockets.close();
	}

	/** Ends a check from another thread that takes too long. It fails as if the server had gone away. */
	void cut() {
		_sockets.close();
	}

	/** Whether the check was {@link #end() ended} before it was done. */
	boolean isEnded() {
		return _ended;
	}

	/**
	 * Does the check.
	 *
	 * @throws Stopped
	 *         If the service stops, or the mailbox is deleted or changed.
	 */
	Result run() {
		try {
			String password = _service.inSystemContext(() -> {
				try {
					return MailboxPasswords.read(_mailbox.mailbox(), _mailbox.server(), _service.getKeySecret());
				} catch (MailProblem ex) {
					return null;
				}
			});
			if (password == null) {
				return failed(I18NConstants.PROBLEM_PASSWORD_UNREADABLE);
			}
			try (ImapConnection connection = _service.connect(_mailbox.server(), password, _sockets)) {
				return check(connection);
			}
		} catch (Stopped ex) {
			throw ex;
		} catch (MailProblem ex) {
			return failed(ex.getReason());
		} catch (MessagingException ex) {
			logFailure("The check of the mailbox '" + name() + "' failed", ex);
			return failed(I18NConstants.PROBLEM_CONNECTION);
		} catch (RuntimeException | Error ex) {
			logFailure("The check of the mailbox '" + name() + "' failed", ex);
			return failed(I18NConstants.PROBLEM_INTERNAL);
		} finally {
			_sockets.close();
		}
	}

	private static Result failed(ResKey problem) {
		return new Result(problem, false, false);
	}

	private Result check(ImapConnection connection) throws MessagingException, MailProblem {
		// Before anything is stored: a mail that cannot be moved would be taken again and again.
		if (!connection.canMove()) {
			throw new MailProblem(I18NConstants.PROBLEM_NO_MOVE);
		}
		IMAPFolder folder = connection.folder(_mailbox.folder());
		if (!folder.exists()) {
			throw new MailProblem(I18NConstants.PROBLEM_FOLDER_MISSING__FOLDER.fill(_mailbox.folder()));
		}
		IMAPFolder processed = connection.subfolder(folder, _mailbox.processedFolder());
		IMAPFolder notTaken = connection.subfolder(folder, _mailbox.notTakenFolder());

		folder.open(Folder.READ_WRITE);
		if (folder.getMode() != Folder.READ_WRITE) {
			throw new MailProblem(I18NConstants.PROBLEM_READ_ONLY__FOLDER.fill(_mailbox.folder()));
		}
		long end = System.currentTimeMillis() + MailboxService.CHECK_DURATION;
		ResKey problem = null;
		for (IMAPMessage mail : mails(folder)) {
			checkNotEnded();
			if (System.currentTimeMillis() > end) {
				return new Result(problem, true, true);
			}
			String id = id(folder, mail);
			if (_retries.isWaiting(id)) {
				problem = I18NConstants.PROBLEM_MAIL_STAYS;
				continue;
			}
			_retries.begin(id);
			try {
				connection.move(folder, mail, process(mail) ? processed : notTaken);
				_retries.done(id);
			} catch (MessageRemovedException ex) {
				// Somebody else took it.
				_retries.done(id);
			} catch (MessagingException | IOException ex) {
				if (!folder.isOpen()) {
					throw new MessagingException("Connection lost", ex);
				}
				logFailure("A mail in the mailbox '" + name() + "' could not be read or moved and stays", ex);
				problem = I18NConstants.PROBLEM_MAIL_STAYS;
			} catch (NotStored ex) {
				logFailure("An attachment in the mailbox '" + name() + "' could not be stored, its mail stays",
					ex.getCause());
				problem = I18NConstants.PROBLEM_MAIL_STAYS;
			}
		}
		return new Result(problem, true, false);
	}

	/** An attachment could not be stored for a reason that may pass. */
	private static final class NotStored extends Exception {

		NotStored(RuntimeException cause) {
			super(cause);
		}
	}

	/** The mails to look at, the oldest first, but those that have failed before at the end. */
	private List<IMAPMessage> mails(IMAPFolder folder) throws MessagingException {
		Message[] all = folder.getMessages();
		FetchProfile profile = new FetchProfile();
		profile.add(UIDFolder.FetchProfileItem.UID);
		profile.add(FetchProfile.Item.FLAGS);
		profile.add(FetchProfile.Item.SIZE);
		folder.fetch(all, profile);

		List<IMAPMessage> result = new ArrayList<>();
		for (Message mail : all) {
			// What is marked as deleted, somebody has deleted.
			if (!mail.isExpunged() && !mail.isSet(Flags.Flag.DELETED)) {
				result.add((IMAPMessage) mail);
			}
		}
		List<String> ids = new ArrayList<>();
		for (IMAPMessage mail : result) {
			ids.add(id(folder, mail));
		}
		List<Integer> order = new ArrayList<>();
		for (int n = 0; n < ids.size(); n++) {
			order.add(Integer.valueOf(n));
		}
		order.sort(Comparator.comparingInt(n -> _retries.failures(ids.get(n.intValue()))));
		return order.stream().map(n -> result.get(n.intValue())).toList();
	}

	private static String id(IMAPFolder folder, IMAPMessage mail) throws MessagingException {
		return folder.getUIDValidity() + ":" + folder.getUID(mail);
	}

	private void checkNotEnded() {
		if (_ended) {
			throw new Stopped();
		}
	}

	/**
	 * Takes the attachments of a mail.
	 *
	 * @return Whether the application has at least one of them now.
	 */
	private boolean process(IMAPMessage mail) throws MessagingException, IOException, NotStored {
		long max = _service.getConfig().getMaxMailSize();
		if (mail.getSizeLong() > max) {
			logNotTaken("it is larger than " + max + " bytes");
			return false;
		}
		// Only for the owner of the process.
		File directory = Settings.getInstance().getTempDir();
		Path file = Files.createTempFile(directory.toPath(), "mail", ".tmp");
		try {
			if (!load(mail, file, max)) {
				logNotTaken("it is larger than " + max + " bytes");
				return false;
			}
			return takeAttachments(file);
		} finally {
			Files.deleteIfExists(file);
		}
	}

	/** Whether the mail is not larger than allowed, whatever the server says. */
	private boolean load(IMAPMessage mail, Path file, long max) throws MessagingException, IOException {
		try (InputStream in = mail.getMimeStream(); OutputStream out = Files.newOutputStream(file)) {
			byte[] buffer = new byte[64 * 1024];
			long size = 0;
			int count;
			while ((count = in.read(buffer)) >= 0) {
				checkNotEnded();
				size += count;
				if (size > max) {
					return false;
				}
				out.write(buffer, 0, count);
			}
			return true;
		}
	}

	private boolean takeAttachments(Path file) throws NotStored, IOException {
		try (SharedFileInputStream in = new SharedFileInputStream(file.toFile())) {
			List<Attachment> attachments;
			try {
				attachments = MailAttachments.find(in);
			} catch (MailAttachments.TooMuch ex) {
				logNotTaken(ex.getMessage().toLowerCase(java.util.Locale.ROOT));
				return false;
			} catch (MessagingException | IOException | RuntimeException ex) {
				logFailure("A mail in the mailbox '" + name() + "' is damaged and not taken", ex);
				return false;
			}
			boolean taken = false;
			for (Attachment attachment : attachments) {
				byte[] content;
				try {
					content = attachment.read();
				} catch (IOException | MessagingException | RuntimeException ex) {
					logFailure("An attachment in the mailbox '" + name() + "' is damaged and not taken", ex);
					continue;
				}
				if (content.length > 0 && store(attachment.name(), content)) {
					taken = true;
				}
			}
			return taken;
		}
	}

	/** @return Whether the file is taken: the mailbox takes this kind, and the application this file. */
	private boolean store(String sentName, byte[] content) throws NotStored {
		String name = sentName == null ? Resources.getSystemInstance().getString(I18NConstants.UNNAMED) : sentName;
		String contentType = FileTypes.contentType(name, content);
		if (!_mailbox.kinds().contains(FileTypes.kind(name, contentType, content))) {
			return false;
		}
		try {
			return _service.store(this, BinaryDataFactory.createBinaryData(content, contentType,
				FileTypes.withExtension(name, contentType)));
		} catch (Stopped ex) {
			throw ex;
		} catch (RuntimeException ex) {
			throw new NotStored(ex);
		}
	}

	private String name() {
		return MailboxService.printable(_mailbox.name());
	}

	private void logNotTaken(String reason) {
		Logger.info("A mail in the mailbox '" + name() + "' is not taken: " + reason + ".", MailboxCheck.class);
	}

	/** Without the message of the failure, which may quote the mail or the server. */
	private void logFailure(String what, Throwable ex) {
		if (!_ended) {
			Logger.warn(what + ": " + ImapConnection.location(ex), MailboxCheck.class);
		}
	}

}
