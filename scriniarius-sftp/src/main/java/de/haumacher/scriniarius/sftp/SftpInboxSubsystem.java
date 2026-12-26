/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.apache.sshd.common.AttributeRepository.AttributeKey;
import org.apache.sshd.common.util.buffer.Buffer;
import org.apache.sshd.common.util.buffer.BufferException;
import org.apache.sshd.server.channel.ChannelSession;
import org.apache.sshd.server.command.Command;
import org.apache.sshd.sftp.common.SftpConstants;
import org.apache.sshd.sftp.server.SftpSubsystem;
import org.apache.sshd.sftp.server.SftpSubsystemConfigurator;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;

import com.top_logic.basic.Logger;

import de.haumacher.scriniarius.sftp.SftpInboxService.NotStored;

/**
 * Speaks SFTP with a device: takes files and shows nothing but the files sent in the same
 * connection.
 *
 * <p>
 * Every request is answered here, none by the {@link SftpSubsystem}, which would work on a file
 * system. So there is no file system a device could reach, whatever it asks for. Only the
 * transport is inherited: the thread, the packets and the negotiation of the version, which is
 * limited to 3, the one all devices speak.
 * </p>
 *
 * <p>
 * A file is stored by one thing only: the request of the device to close it
 * ({@link #close(Buffer, int)}). When the connection ends, for whatever reason, the thread of the
 * subsystem ends and discards the files that are still open ({@link #closeAllHandles()}): nothing
 * tells whether they are complete.
 * </p>
 */
class SftpInboxSubsystem extends SftpSubsystem {

	/** Number of files and folders a device may have open at the same time. */
	private static final int MAX_OPEN = 10;

	/** Entries of a folder in one answer. */
	private static final int ENTRIES_PER_ANSWER = 50;

	/** The extension of a file, as the scripts of an application and the devices understand it. */
	private static final Pattern FILE_NAME = Pattern.compile(".*[^/.][^/]*\\.[A-Za-z0-9]{1,8}");

	private static final String ROOT = "/";

	private static final int FILE_PERMISSIONS = 0100600;

	private static final int FOLDER_PERMISSIONS = 0040700;

	private static final int ATTRIBUTES =
		SftpConstants.SSH_FILEXFER_ATTR_SIZE | SftpConstants.SSH_FILEXFER_ATTR_PERMISSIONS
			| SftpConstants.SSH_FILEXFER_ATTR_ACMODTIME;

	/** A file as a device sees it after it was sent. */
	private record Sent(long size, long time) {
		// Pure data.
	}

	/** What was sent in a connection, by the paths the device used. */
	private static final class Listing {

		final Map<String, Sent> _files = new ConcurrentHashMap<>();

		final Set<String> _folders = ConcurrentHashMap.newKeySet();

	}

	private static final AttributeKey<Listing> LISTING = new AttributeKey<>();

	/** A file the device is sending. */
	private static final class Upload {

		final String _path;

		final Path _temp;

		final RandomAccessFile _out;

		final boolean _append;

		/** Why the file cannot be stored any more, <code>null</code> as long as it can. */
		NotStored _failure;

		Upload(String path, Path temp, boolean append) throws IOException {
			_path = path;
			_temp = temp;
			_append = append;
			// No channel: an interrupt when the connection ends must not matter to the file.
			_out = new RandomAccessFile(temp.toFile(), "rw");
		}

		/** Closes and deletes the temporary file. */
		void discard() {
			try {
				_out.close();
			} catch (IOException ex) {
				Logger.warn("The temporary file '" + _temp + "' could not be closed.", ex, SftpInboxSubsystem.class);
			}
			SftpInboxService.deleteTemp(_temp);
		}
	}

	/** An open folder with the entries the device has not yet got. */
	private static final class Folder {

		final Deque<Map.Entry<String, Sent>> _entries;

		Folder(Deque<Map.Entry<String, Sent>> entries) {
			_entries = entries;
		}
	}

	private final SftpInboxService _service;

	private final Listing _listing;

	// The rest is used by the thread of the subsystem only.

	private final Map<String, Object> _open = new HashMap<>();

	private int _lastHandle;

	/**
	 * Creates a {@link SftpInboxSubsystem}.
	 */
	SftpInboxSubsystem(SftpInboxService service, ChannelSession channel, SftpSubsystemConfigurator configurator) {
		super(channel, configurator);
		_service = service;
		_listing = getServerSession().computeAttributeIfAbsent(LISTING, key -> new Listing());
	}

	/** Creates a {@link SftpInboxSubsystem} for every request of a device. */
	static SftpSubsystemFactory factory(SftpInboxService service) {
		return new SftpSubsystemFactory() {
			@Override
			public Command createSubsystem(ChannelSession channel) {
				return new SftpInboxSubsystem(service, channel, this);
			}
		};
	}

	@Override
	public void setFileSystem(FileSystem fileSystem) {
		// Not used.
	}

	@Override
	protected void appendExtensions(Buffer buffer, String supportedVersions) {
		// None is supported, so none is announced.
	}

	@Override
	protected void doProcess(Buffer buffer, int length, int type, int id) throws IOException {
		if (type == SftpConstants.SSH_FXP_INIT) {
			doInit(buffer, id);
			return;
		}
		try {
			answer(buffer, type, id);
		} catch (BufferException ex) {
			// Not what the request should be: nothing after it can be trusted.
			throw ex;
		} catch (IOException | RuntimeException ex) {
			Logger.error("Answering a device over SFTP failed.", ex, SftpInboxSubsystem.class);
			status(buffer, id, SftpConstants.SSH_FX_FAILURE, "Internal error");
		}
	}

	private void answer(Buffer buffer, int type, int id) throws IOException {
		switch (type) {
			case SftpConstants.SSH_FXP_OPEN -> open(buffer, id);
			case SftpConstants.SSH_FXP_WRITE -> write(buffer, id);
			case SftpConstants.SSH_FXP_CLOSE -> close(buffer, id);
			case SftpConstants.SSH_FXP_STAT, SftpConstants.SSH_FXP_LSTAT -> stat(buffer, id);
			case SftpConstants.SSH_FXP_FSTAT -> statOpen(buffer, id);
			case SftpConstants.SSH_FXP_OPENDIR -> openFolder(buffer, id);
			case SftpConstants.SSH_FXP_READDIR -> readFolder(buffer, id);
			case SftpConstants.SSH_FXP_REALPATH -> realPath(buffer, id);
			case SftpConstants.SSH_FXP_RENAME -> rename(buffer, id);
			case SftpConstants.SSH_FXP_REMOVE -> remove(buffer, id);
			case SftpConstants.SSH_FXP_MKDIR -> {
				_listing._folders.add(normalize(buffer.getString()));
				status(buffer, id, SftpConstants.SSH_FX_OK, "");
			}
			// Devices set the time or the permissions of what they sent, and fail if they may not.
			case SftpConstants.SSH_FXP_SETSTAT, SftpConstants.SSH_FXP_FSETSTAT ->
				status(buffer, id, SftpConstants.SSH_FX_OK, "");
			case SftpConstants.SSH_FXP_READ, SftpConstants.SSH_FXP_RMDIR ->
				status(buffer, id, SftpConstants.SSH_FX_PERMISSION_DENIED, "Files can only be added");
			default -> status(buffer, id, SftpConstants.SSH_FX_OP_UNSUPPORTED, "Not supported");
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Receiving files
	// ---------------------------------------------------------------------------------------------

	private void open(Buffer buffer, int id) throws IOException {
		String path = normalize(buffer.getString());
		int flags = buffer.getInt();
		boolean append = (flags & SftpConstants.SSH_FXF_APPEND) != 0;
		if ((flags & SftpConstants.SSH_FXF_WRITE) == 0) {
			if (_listing._files.containsKey(path)) {
				status(buffer, id, SftpConstants.SSH_FX_PERMISSION_DENIED, "Files can only be added");
			} else {
				status(buffer, id, SftpConstants.SSH_FX_NO_SUCH_FILE, "No such file");
			}
			return;
		}
		if (path.equals(ROOT)) {
			status(buffer, id, SftpConstants.SSH_FX_FAILURE, "The name of the file is missing");
			return;
		}
		if (append && _listing._files.containsKey(path)) {
			// The file is stored and cannot get longer.
			status(buffer, id, SftpConstants.SSH_FX_PERMISSION_DENIED, "The file was already received");
			return;
		}
		if (tooManyOpen(buffer, id)) {
			return;
		}
		handle(buffer, id, new Upload(path, _service.createTemp(), append));
	}

	private void write(Buffer buffer, int id) throws IOException {
		Object open = _open.get(buffer.getString());
		long offset = buffer.getLong();
		int length = buffer.getInt();
		if (!(open instanceof Upload upload)) {
			invalidHandle(buffer, id);
			return;
		}
		if (length < 0 || length > buffer.available()) {
			throw new BufferException("More data announced than sent: " + length);
		}
		if (upload._failure == null) {
			receive(upload, offset, buffer, length);
		}
		if (upload._failure == null) {
			status(buffer, id, SftpConstants.SSH_FX_OK, "");
		} else {
			failure(buffer, id, upload._failure);
		}
	}

	private void receive(Upload upload, long offset, Buffer data, int length) {
		try {
			long start = upload._append ? upload._out.length() : offset;
			long max = _service.getMaxFileSize();
			if (start < 0 || start > max - length) {
				NotStored failure = NotStored.tooLarge(max);
				_service.logRefused(getServerSession(), upload._path, failure);
				fail(upload, failure);
				return;
			}
			upload._out.seek(start);
			upload._out.write(data.array(), data.rpos(), length);
		} catch (IOException ex) {
			Logger.error("Receiving a file over SFTP failed.", ex, SftpInboxSubsystem.class);
			fail(upload, NotStored.failed());
		}
	}

	/**
	 * From now on, every request for the file fails, the closing as well: a device that only looks at
	 * the last answer must see it.
	 */
	private static void fail(Upload upload, NotStored failure) {
		upload._failure = failure;
		// The space is not needed any more.
		upload.discard();
	}

	/**
	 * Closes a file or folder at the request of the device. This is the only place where a file is
	 * stored, and the answer is sent after that.
	 */
	private void close(Buffer buffer, int id) throws IOException {
		Object open = _open.remove(buffer.getString());
		if (open instanceof Folder) {
			status(buffer, id, SftpConstants.SSH_FX_OK, "");
			return;
		}
		if (!(open instanceof Upload upload)) {
			invalidHandle(buffer, id);
			return;
		}
		if (upload._failure != null) {
			failure(buffer, id, upload._failure);
			return;
		}
		long size;
		try {
			size = upload._out.length();
			upload._out.close();
		} catch (IOException ex) {
			Logger.error("Receiving a file over SFTP failed.", ex, SftpInboxSubsystem.class);
			upload.discard();
			failure(buffer, id, NotStored.failed());
			return;
		}
		if (size == 0) {
			// Some devices try with an empty file whether they may write.
			upload.discard();
		} else {
			try {
				// Deletes the temporary file, also when the connection ends meanwhile.
				_service.store(getServerSession(), nameOf(upload._path), upload._temp);
			} catch (NotStored ex) {
				failure(buffer, id, ex);
				return;
			}
		}
		_listing._files.put(upload._path, new Sent(size, System.currentTimeMillis()));
		status(buffer, id, SftpConstants.SSH_FX_OK, "");
	}

	/** Called when the connection ends: what the device did not close is not complete. */
	@Override
	protected void closeAllHandles() {
		for (Object open : _open.values()) {
			if (open instanceof Upload upload && upload._failure == null) {
				Logger.info("The connection ended before the file '" + SftpInboxService.printable(upload._path)
					+ "' was complete. It is discarded.", SftpInboxSubsystem.class);
				upload.discard();
			}
		}
		_open.clear();
		super.closeAllHandles();
	}

	// ---------------------------------------------------------------------------------------------
	// What the device sees
	// ---------------------------------------------------------------------------------------------

	private void stat(Buffer buffer, int id) throws IOException {
		String path = normalize(buffer.getString());
		Sent sent = _listing._files.get(path);
		if (sent == null && !_listing._folders.contains(path) && FILE_NAME.matcher(path).matches()) {
			// Every folder exists, but not every file: before sending, a device asks whether it
			// would overwrite one. The extension is all there is to tell the two apart.
			status(buffer, id, SftpConstants.SSH_FX_NO_SUCH_FILE, "No such file");
			return;
		}
		attributes(buffer, id, sent);
	}

	private void statOpen(Buffer buffer, int id) throws IOException {
		Object open = _open.get(buffer.getString());
		if (open instanceof Folder) {
			attributes(buffer, id, null);
		} else if (open instanceof Upload upload && upload._failure == null) {
			attributes(buffer, id, new Sent(upload._out.length(), System.currentTimeMillis()));
		} else {
			invalidHandle(buffer, id);
		}
	}

	private void openFolder(Buffer buffer, int id) throws IOException {
		String path = normalize(buffer.getString());
		if (tooManyOpen(buffer, id)) {
			return;
		}
		Deque<Map.Entry<String, Sent>> entries = new ArrayDeque<>();
		String prefix = path.equals(ROOT) ? ROOT : path + "/";
		for (Map.Entry<String, Sent> file : new TreeMap<>(_listing._files).entrySet()) {
			String name = file.getKey();
			if (name.startsWith(prefix) && name.indexOf('/', prefix.length()) < 0) {
				entries.add(Map.entry(name.substring(prefix.length()), file.getValue()));
			}
		}
		handle(buffer, id, new Folder(entries));
	}

	private void readFolder(Buffer buffer, int id) throws IOException {
		if (!(_open.get(buffer.getString()) instanceof Folder folder)) {
			invalidHandle(buffer, id);
			return;
		}
		if (folder._entries.isEmpty()) {
			status(buffer, id, SftpConstants.SSH_FX_EOF, "");
			return;
		}
		int count = Math.min(ENTRIES_PER_ANSWER, folder._entries.size());
		Buffer reply = reply(buffer, SftpConstants.SSH_FXP_NAME, id);
		reply.putInt(count);
		for (int n = 0; n < count; n++) {
			Map.Entry<String, Sent> entry = folder._entries.remove();
			putName(reply, entry.getKey(), entry.getValue());
		}
		send(reply);
	}

	private void realPath(Buffer buffer, int id) throws IOException {
		String path = normalize(buffer.getString());
		Buffer reply = reply(buffer, SftpConstants.SSH_FXP_NAME, id);
		reply.putInt(1);
		putName(reply, path, _listing._files.get(path));
		send(reply);
	}

	/** Changes the name in the listing only: what is stored keeps the name it was sent with. */
	private void rename(Buffer buffer, int id) throws IOException {
		String from = normalize(buffer.getString());
		String to = normalize(buffer.getString());
		Sent sent = to.equals(ROOT) ? null : _listing._files.remove(from);
		if (sent == null) {
			status(buffer, id, SftpConstants.SSH_FX_NO_SUCH_FILE, "No such file");
			return;
		}
		_listing._files.put(to, sent);
		status(buffer, id, SftpConstants.SSH_FX_OK, "");
	}

	private void remove(Buffer buffer, int id) throws IOException {
		if (_listing._files.containsKey(normalize(buffer.getString()))) {
			status(buffer, id, SftpConstants.SSH_FX_PERMISSION_DENIED, "Files can only be added");
		} else {
			status(buffer, id, SftpConstants.SSH_FX_NO_SUCH_FILE, "No such file");
		}
	}

	/** The absolute path without empty, <code>.</code> and <code>..</code> steps. */
	static String normalize(String path) {
		List<String> steps = new ArrayList<>();
		for (String step : path.split("/")) {
			if (step.equals("..")) {
				if (!steps.isEmpty()) {
					steps.remove(steps.size() - 1);
				}
			} else if (!step.isEmpty() && !step.equals(".")) {
				steps.add(step);
			}
		}
		return ROOT + String.join("/", steps);
	}

	private static String nameOf(String path) {
		return path.substring(path.lastIndexOf('/') + 1);
	}

	// ---------------------------------------------------------------------------------------------
	// Answers
	// ---------------------------------------------------------------------------------------------

	private boolean tooManyOpen(Buffer buffer, int id) throws IOException {
		if (_open.size() < MAX_OPEN) {
			return false;
		}
		status(buffer, id, SftpConstants.SSH_FX_FAILURE, "Too many open files");
		return true;
	}

	private void handle(Buffer buffer, int id, Object open) throws IOException {
		String handle = String.valueOf(++_lastHandle);
		_open.put(handle, open);
		Buffer reply = reply(buffer, SftpConstants.SSH_FXP_HANDLE, id);
		reply.putString(handle);
		send(reply);
	}

	private void attributes(Buffer buffer, int id, Sent sent) throws IOException {
		Buffer reply = reply(buffer, SftpConstants.SSH_FXP_ATTRS, id);
		putAttributes(reply, sent);
		send(reply);
	}

	private static void putName(Buffer reply, String name, Sent sent) {
		reply.putString(name);
		// The line "ls -l" would print, which some clients show and none should read.
		reply.putString((sent == null ? "drwx------ 1 0 0 0 " : "-rw------- 1 0 0 " + sent.size() + " ") + name);
		putAttributes(reply, sent);
	}

	/** The attributes of a file, or without one those of a folder. */
	private static void putAttributes(Buffer reply, Sent sent) {
		int time = (int) ((sent == null ? System.currentTimeMillis() : sent.time()) / 1000);
		reply.putInt(ATTRIBUTES);
		reply.putLong(sent == null ? 0 : sent.size());
		reply.putInt(sent == null ? FOLDER_PERMISSIONS : FILE_PERMISSIONS);
		reply.putInt(time);
		reply.putInt(time);
	}

	private Buffer reply(Buffer buffer, int type, int id) {
		Buffer reply = prepareReply(buffer);
		reply.putByte((byte) type);
		reply.putInt(id);
		return reply;
	}

	private void invalidHandle(Buffer buffer, int id) throws IOException {
		status(buffer, id, SftpConstants.SSH_FX_FAILURE, "Nothing is open under this handle");
	}

	private void failure(Buffer buffer, int id, NotStored failure) throws IOException {
		status(buffer, id, failure.isAccessGone() ? SftpConstants.SSH_FX_PERMISSION_DENIED : SftpConstants.SSH_FX_FAILURE,
			failure.getMessage());
	}

	private void status(Buffer buffer, int id, int status, String message) throws IOException {
		sendStatus(prepareReply(buffer), id, status, message);
	}

}
