/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;

import javax.net.ssl.SSLException;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;

import org.eclipse.angus.mail.imap.IMAPFolder;
import org.eclipse.angus.mail.imap.IMAPSSLStore;
import org.eclipse.angus.mail.imap.IMAPStore;

import com.top_logic.basic.util.ResKey;

import de.haumacher.scriniarius.mail.MailServer.Encryption;

/**
 * A connection to a mail server over IMAP, signed in.
 *
 * <p>
 * The certificate of the server and its host name are checked. There is no way back to an
 * unencrypted connection: a server that is asked for STARTTLS and does not offer it is not used.
 * </p>
 */
final class ImapConnection implements AutoCloseable {

	/** Bytes of a mail that are asked for at once. */
	private static final int FETCH_SIZE = 256 * 1024;

	/** The most characters of a text of the server that are shown. */
	private static final int MAX_SERVER_TEXT = 200;

	private final IMAPStore _store;

	private final boolean _move;

	private final boolean _uidPlus;

	private ImapConnection(IMAPStore store) throws MessagingException {
		_store = store;
		// Asked for once: with an open folder, each question takes another connection.
		_move = store.hasCapability("MOVE");
		_uidPlus = store.hasCapability("UIDPLUS");
	}

	/**
	 * Connects and signs in.
	 *
	 * @param connectTimeout
	 *        The longest time to wait for the connection, in milliseconds.
	 * @param readTimeout
	 *        The longest time to wait for the server to say something, in milliseconds.
	 * @param sockets
	 *        Can end the connection from another thread.
	 * @throws MailProblem
	 *         If that is not possible, with a reason for the administrator.
	 */
	static ImapConnection open(MailServer server, String password, int connectTimeout, int readTimeout,
			OpenSockets sockets) throws MailProblem {
		boolean tls = server.encryption() == Encryption.TLS;
		String prefix = tls ? "mail.imaps." : "mail.imap.";
		Properties properties = new Properties();
		properties.setProperty(prefix + "connectiontimeout", Integer.toString(connectTimeout));
		properties.setProperty(prefix + "timeout", Integer.toString(readTimeout));
		properties.setProperty(prefix + "ssl.checkserveridentity", "true");
		if (server.encryption() == Encryption.StartTLS) {
			properties.setProperty(prefix + "starttls.enable", "true");
			properties.setProperty(prefix + "starttls.required", "true");
		}
		properties.setProperty(prefix + "auth.mechanisms", "PLAIN LOGIN");
		// Reading a mail does not mark it as read.
		properties.setProperty(prefix + "peek", "true");
		properties.setProperty(prefix + "fetchsize", Integer.toString(FETCH_SIZE));
		properties.put(prefix + "socketFactory", sockets);
		properties.setProperty(prefix + "socketFactory.fallback", "false");

		Session session = Session.getInstance(properties);
		IMAPStore store = tls ? new IMAPSSLStore(session, null) : new IMAPStore(session, null);
		try {
			store.connect(server.host(), server.port(), server.login(), password);
			return new ImapConnection(store);
		} catch (MessagingException ex) {
			throw new MailProblem(reason(ex, server, password));
		}
	}

	/** Why it is not possible to connect or to sign in. */
	private static ResKey reason(MessagingException ex, MailServer server, String password) {
		if (ex instanceof AuthenticationFailedException) {
			String text = serverText(ex.getMessage(), server.login(), password);
			return text.isEmpty() ? I18NConstants.PROBLEM_SIGN_IN : I18NConstants.PROBLEM_SIGN_IN__TEXT.fill(text);
		}
		if (hasCause(ex, CertificateException.class)) {
			return I18NConstants.PROBLEM_CERTIFICATE__SERVER.fill(server.host());
		}
		if (hasCause(ex, SSLException.class)) {
			return I18NConstants.PROBLEM_ENCRYPTION;
		}
		if (hasCause(ex, UnknownHostException.class)) {
			return I18NConstants.PROBLEM_UNKNOWN_SERVER__SERVER.fill(server.host());
		}
		if (hasCause(ex, SocketTimeoutException.class)) {
			return I18NConstants.PROBLEM_NO_ANSWER__SERVER.fill(server.host());
		}
		String message = String.valueOf(ex.getMessage());
		if (message.startsWith("STARTTLS required")) {
			return I18NConstants.PROBLEM_NO_STARTTLS;
		}
		if (message.startsWith("No login methods")) {
			return I18NConstants.PROBLEM_NO_LOGIN;
		}
		return I18NConstants.PROBLEM_NOT_REACHABLE__SERVER_PORT.fill(server.host(), Integer.toString(server.port()));
	}

	/** Whether the exception or one it was caused by has the given type. */
	static boolean hasCause(Throwable ex, Class<? extends Throwable> type) {
		int depth = 0;
		for (Throwable cause = ex; cause != null && depth < 20; cause = cause.getCause(), depth++) {
			if (type.isInstance(cause)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * What the server says about a refused sign-in, on one line and not too long. Nothing if it repeats
	 * the password.
	 */
	static String serverText(String text, String login, String password) {
		if (text == null) {
			return "";
		}
		String plainSignIn = "\0" + login + "\0" + password;
		for (String secret : List.of(password, base64(password), base64(plainSignIn))) {
			if (text.contains(secret)) {
				return "";
			}
		}
		String result = text.replaceAll("[\\p{Cntrl}\\p{Cf}\\s]+", " ").strip();
		return result.length() <= MAX_SERVER_TEXT ? result : result.substring(0, MAX_SERVER_TEXT) + "...";
	}

	private static String base64(String text) {
		return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
	}

	/** Whether the server can take a single mail out of a folder. */
	boolean canMove() {
		return _move || _uidPlus;
	}

	/** The full names of the folders that can hold mails. */
	List<String> folders() throws MessagingException {
		List<String> result = new ArrayList<>();
		for (Folder folder : _store.getDefaultFolder().list("*")) {
			if ((folder.getType() & Folder.HOLDS_MESSAGES) != 0) {
				result.add(folder.getFullName());
			}
		}
		result.sort((a, b) -> {
			boolean firstIsInbox = isInbox(a);
			return firstIsInbox != isInbox(b) ? (firstIsInbox ? -1 : 1) : String.CASE_INSENSITIVE_ORDER.compare(a, b);
		});
		return result;
	}

	/** Whether this is the name of the inbox, which is the same on every server in any case. */
	static boolean isInbox(String folder) {
		return "INBOX".equalsIgnoreCase(folder);
	}

	/** The folder with the given full name, whether it exists or not. */
	IMAPFolder folder(String name) throws MessagingException {
		return (IMAPFolder) _store.getFolder(name);
	}

	/**
	 * The subfolder with the given name, created if it does not exist.
	 */
	IMAPFolder subfolder(IMAPFolder folder, String name) throws MessagingException, MailProblem {
		IMAPFolder result = (IMAPFolder) folder.getFolder(name);
		if (!result.exists()) {
			if (!result.create(Folder.HOLDS_MESSAGES)) {
				if (!_store.isConnected()) {
					throw new MessagingException("Connection lost");
				}
				throw new MailProblem(I18NConstants.PROBLEM_NO_SUBFOLDER__FOLDER_NAME.fill(folder.getFullName(), name));
			}
			try {
				// Some mail programs show only these.
				result.setSubscribed(true);
			} catch (MessagingException ex) {
				// It is there all the same.
			}
		}
		return result;
	}

	/**
	 * Moves a mail. Nothing else is taken out of its folder, not even what is marked as deleted there.
	 */
	void move(IMAPFolder folder, Message mail, IMAPFolder target) throws MessagingException {
		Message[] mails = { mail };
		if (_move) {
			folder.moveMessages(mails, target);
		} else {
			folder.copyMessages(mails, target);
			mail.setFlag(Flags.Flag.DELETED, true);
			// Of this mail only: UID EXPUNGE, see canMove().
			folder.expunge(mails);
		}
	}

	@Override
	public void close() {
		try {
			_store.close();
		} catch (MessagingException ex) {
			// It is of no use any more.
		}
	}

	/** The location of a failure without its message, which may quote a mail or the server. */
	static String location(Throwable ex) {
		StringBuilder result = new StringBuilder(ex.getClass().getName());
		StackTraceElement[] stack = ex.getStackTrace();
		for (int n = 0; n < Math.min(stack.length, 8); n++) {
			result.append(n == 0 ? " at " : " < ").append(stack[n]);
		}
		Throwable cause = ex.getCause();
		if (cause != null && cause != ex) {
			result.append(" caused by ").append(cause.getClass().getName());
			if (cause.getStackTrace().length > 0) {
				result.append(" at ").append(cause.getStackTrace()[0]);
			}
		}
		return result.toString();
	}

}
