/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletResponse;

import org.apache.sshd.common.AttributeRepository.AttributeKey;
import org.apache.sshd.common.SshConstants;
import org.apache.sshd.common.file.nonefs.NoneFileSystemFactory;
import org.apache.sshd.common.global.KeepAliveHandler;
import org.apache.sshd.common.keyprovider.KeyPairProvider;
import org.apache.sshd.common.session.Session;
import org.apache.sshd.common.session.SessionListener;
import org.apache.sshd.core.CoreModuleProperties;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.auth.password.UserAuthPasswordFactory;
import org.apache.sshd.server.auth.pubkey.UserAuthPublicKeyFactory;
import org.apache.sshd.server.channel.ChannelSessionFactory;
import org.apache.sshd.server.forward.RejectAllForwardingFilter;
import org.apache.sshd.server.global.NoMoreSessionsHandler;
import org.apache.sshd.server.session.ServerSession;
import org.apache.sshd.sftp.SftpModuleProperties;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.mime.MimeTypesModule;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.module.ServiceCategory;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.module.category.InterfacesCategory;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.ScriptAbort;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.webdav.WebDavService;
import de.haumacher.scriniarius.webdav.WebDavService.Node;
import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * Receives files over SFTP, for devices that store files on a server but do not speak WebDAV, such
 * as a scanner with the function "scan to SFTP".
 *
 * <p>
 * A device signs in with an access of its own, which has a name and a key or a password. What it
 * sends is added to a folder of the file access, see {@link WebDavService}, which follows from the
 * target of the access. It is added by the initial administrator: the device stands for no account,
 * and what the application does with a file must not depend on what some account may see. The device
 * can only add files: it sees nothing but the files sent in the same connection. The names of folders
 * do not matter, every folder the device asks for exists.
 * </p>
 *
 * <p>
 * The server offers SFTP only, no shell, no commands and no forwarding of connections.
 * </p>
 */
@ServiceDependencies({
	WebDavService.Module.class,
	PersistencyLayer.Module.class,
	PersonManager.Module.class,
	ModelService.Module.class,
	MimeTypesModule.Module.class,
})
@ServiceCategory.Of(InterfacesCategory.class)
@Label("SFTP inbox")
public class SftpInboxService extends ConfiguredManagedClass<SftpInboxService.Config> {

	/** Wrong attempts to sign in after which a connection is closed. */
	private static final int MAX_ATTEMPTS = 3;

	/** The time a wrong attempt to sign in takes. */
	private static final long REFUSAL_NANOS = TimeUnit.SECONDS.toNanos(1);

	/** All requests to sign in within a connection, with those that are no attempt. */
	private static final int MAX_SIGN_IN_REQUESTS = 10;

	/** Connections in which nobody has signed in yet. */
	private static final int MAX_ANONYMOUS_CONNECTIONS = 20;

	/** The time a device has to sign in. */
	private static final Duration SIGN_IN_TIMEOUT = Duration.ofMinutes(1);

	/** The time after which a connection without any traffic is closed. */
	private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);

	/** Connections with the same access at the same time. */
	private static final int MAX_CONNECTIONS_PER_ACCESS = 10;

	/** Channels of a connection, each of which can run SFTP once. */
	private static final int MAX_CHANNELS = 5;

	/** Threads for the network that are left when every connection waits for a sign-in. */
	private static final int FREE_NETWORK_THREADS = 4;

	/** The largest file that fits into an array. */
	private static final long MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

	/** How long the shutdown waits for the file that is being stored, in seconds. */
	private static final int SHUTDOWN_SECONDS = 60;

	/** The folder for files that are being received. */
	private static final String INCOMING = "incoming";

	/** The access a connection was signed in with. */
	private static final AttributeKey<TLObject> ACCESS = new AttributeKey<>();

	/** The number of wrong attempts in a connection. */
	private static final AttributeKey<Integer> ATTEMPTS = new AttributeKey<>();

	/**
	 * Configuration options for {@link SftpInboxService}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<SftpInboxService> {

		/** @see #getPort() */
		String PORT = "port";

		/** @see #getTargetFolder() */
		String TARGET_FOLDER = "target-folder";

		/** @see #getDirectory() */
		String DIRECTORY = "directory";

		/**
		 * The number of the port devices connect to, e.g. <code>2222</code>. Without it, no port is
		 * opened and no files are received.
		 */
		// A text, so that a wrong value does not keep the application from starting.
		@Name(PORT)
		String getPort();

		/**
		 * The folder of the file access the files are added to: a TL-Script function that gets the
		 * target of the access and returns the names of the folders from the top folder down,
		 * separated by <code>/</code>. It is evaluated for the initial administrator, who adds the
		 * files. A folder that is no object is best named by its <code>"id"</code>, since its name
		 * may be in the language of the user. With <code>throw</code>, the function refuses the file.
		 */
		@Name(TARGET_FOLDER)
		Expr getTargetFolder();

		/**
		 * The directory on the server for the keys the server proves its identity with, and for the
		 * files being received. The keys are made at the first start and must be kept: a device
		 * refuses the server when they change.
		 */
		@Name(DIRECTORY)
		String getDirectory();

	}

	/**
	 * A file is not stored. The message is for the person at the device.
	 */
	static final class NotStored extends Exception {

		private final boolean _accessGone;

		private NotStored(String message, boolean accessGone) {
			super(message);
			_accessGone = accessGone;
		}

		/** The application does not take the file. */
		static NotStored refused(ResKey reason) {
			return new NotStored(text(reason), false);
		}

		static NotStored tooLarge(long max) {
			return refused(I18NConstants.ERROR_FILE_TOO_LARGE__MAX.fill(max));
		}

		/** Something went wrong, which the log has. */
		static NotStored failed() {
			return refused(I18NConstants.ERROR_NOT_STORED);
		}

		static NotStored accessGone() {
			return new NotStored(text(I18NConstants.ERROR_ACCESS_GONE), true);
		}

		/** Whether the device may not store anything any more. */
		boolean isAccessGone() {
			return _accessGone;
		}

		private static String text(ResKey key) {
			return Resources.getSystemInstance().getString(key);
		}
	}

	private final Runnable _start = this::start;

	/** <code>null</code> if no files are received. */
	private Integer _port;

	private Path _directory;

	private boolean _stopped;

	/** Compiled when it is first needed: the model it names must be loaded. */
	private volatile QueryExecutor _targetFolder;

	/** <code>null</code> as long as the port is not open. Set under the lock of this service. */
	private SshServer _server;

	private volatile Map<HostKeys.Type, KeyPair> _keys = Map.of();

	/**
	 * Looks up who signs in. Neither this nor the storing is done by the threads of the server: these
	 * are interrupted when a connection ends, and an interrupt closes the files an embedded database
	 * has open.
	 */
	private ExecutorService _signIns;

	/** Stores one file after the other, so that the same file sent twice is recognized. */
	private ExecutorService _storage;

	/** The connections in which nobody has signed in yet. */
	private final Set<Session> _anonymous = ConcurrentHashMap.newKeySet();

	/**
	 * Creates a {@link SftpInboxService} from configuration.
	 */
	public SftpInboxService(InstantiationContext context, Config config) {
		super(context, config);
	}

	// ---------------------------------------------------------------------------------------------
	// Start and stop
	// ---------------------------------------------------------------------------------------------

	@Override
	protected void startUp() {
		super.startUp();
		String port = getConfig().getPort().strip();
		if (port.isEmpty()) {
			return;
		}
		// No mistake here is a reason to keep the application from starting.
		try {
			int number = Integer.parseInt(port);
			if (number < 1 || number > 65535) {
				throw new NumberFormatException("Not between 1 and 65535: " + number);
			}
			_directory = Path.of(getConfig().getDirectory());
			_port = Integer.valueOf(number);
		} catch (NumberFormatException ex) {
			Logger.error("The SFTP inbox is switched off, its port is not valid: " + printable(port), ex,
				SftpInboxService.class);
			return;
		} catch (InvalidPathException ex) {
			Logger.error("The SFTP inbox is switched off, its directory is not a valid path.", ex,
				SftpInboxService.class);
			return;
		}
		// What the application does with a file may need services that start after this one.
		ModuleUtil.INSTANCE.whenRunning(_start);
	}

	private synchronized void start() {
		if (_stopped || _server != null) {
			return;
		}
		try {
			SshSecurity.setUp();
			HostKeys.createFolder(_directory);
			clearIncoming();
			_keys = HostKeys.load(_directory);
		} catch (IOException | GeneralSecurityException | RuntimeException ex) {
			Logger.error("The SFTP inbox is switched off, '" + _directory + "' cannot be used.", ex,
				SftpInboxService.class);
			return;
		}
		if (_keys.isEmpty()) {
			Logger.error("The SFTP inbox is switched off, it has no key that can be read.", SftpInboxService.class);
			return;
		}

		SshServer server = createServer();
		_signIns = newThread("sftp-sign-in");
		_storage = newThread("sftp-storage");
		try {
			server.start();
		} catch (IOException | RuntimeException ex) {
			Logger.error("The SFTP inbox is switched off, the port " + _port + " cannot be opened.", ex,
				SftpInboxService.class);
			stop(server);
			return;
		}
		_server = server;
		Logger.info("Receiving files over SFTP at port " + _port + ".", SftpInboxService.class);
	}

	private SshServer createServer() {
		SshServer server = SshServer.setUpDefaultServer();
		server.setPort(_port.intValue());
		server.setKeyPairProvider(KeyPairProvider.wrap(_keys.values()));

		// Nothing but SFTP. The defaults offer the forwarding of connections, too.
		server.setSubsystemFactories(List.of(SftpInboxSubsystem.factory(this)));
		server.setShellFactory(null);
		server.setCommandFactory(null);
		server.setForwardingFilter(RejectAllForwardingFilter.INSTANCE);
		server.setAgentFactory(null);
		server.setChannelFactories(List.of(ChannelSessionFactory.INSTANCE));
		server.setGlobalRequestHandlers(List.of(KeepAliveHandler.INSTANCE, NoMoreSessionsHandler.INSTANCE));
		server.setFileSystemFactory(NoneFileSystemFactory.INSTANCE);
		SftpModuleProperties.SFTP_VERSION.set(server, Integer.valueOf(3));

		server.setUserAuthFactories(List.of(UserAuthPublicKeyFactory.INSTANCE, UserAuthPasswordFactory.INSTANCE));
		server.setPublickeyAuthenticator((login, key, session) -> {
			// The certificate of a key is no key of an access.
			String presented = PublicKeys.isAccepted(key) ? PublicKeys.format(key) : "";
			return signIn(session, login, "key", () -> SftpAccesses.findByKey(login, presented));
		});
		server.setPasswordAuthenticator(
			(login, password, session) -> signIn(session, login, "password",
				() -> SftpAccesses.findByPassword(login, password)));

		CoreModuleProperties.AUTH_TIMEOUT.set(server, SIGN_IN_TIMEOUT);
		CoreModuleProperties.IDLE_TIMEOUT.set(server, IDLE_TIMEOUT);
		CoreModuleProperties.MAX_AUTH_REQUESTS.set(server, Integer.valueOf(MAX_SIGN_IN_REQUESTS));
		CoreModuleProperties.MAX_CONCURRENT_SESSIONS.set(server, Integer.valueOf(MAX_CONNECTIONS_PER_ACCESS));
		CoreModuleProperties.MAX_CONCURRENT_CHANNELS.set(server, Integer.valueOf(MAX_CHANNELS));
		// A wrong attempt to sign in holds a thread while it waits for its answer. There are more
		// threads than connections that can do that, so that those signed in do not wait.
		CoreModuleProperties.NIO_WORKERS.set(server, Integer.valueOf(MAX_ANONYMOUS_CONNECTIONS + FREE_NETWORK_THREADS));
		server.addSessionListener(new Connections());
		return server;
	}

	private static ExecutorService newThread(String name) {
		return Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, name);
			thread.setDaemon(true);
			return thread;
		});
	}

	@Override
	protected void shutDown() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_start);
		SshServer server;
		synchronized (this) {
			_stopped = true;
			server = _server;
			_server = null;
		}
		if (server != null) {
			stop(server);
		}
		super.shutDown();
	}

	/** Ends all connections and all threads. */
	private void stop(SshServer server) {
		try {
			server.stop(true);
		} catch (IOException ex) {
			Logger.warn("The SFTP server did not stop properly.", ex, SftpInboxService.class);
		}
		// Not interrupted, see there.
		_signIns.shutdown();
		_storage.shutdown();
		try {
			if (!_storage.awaitTermination(SHUTDOWN_SECONDS, TimeUnit.SECONDS)
				|| !_signIns.awaitTermination(SHUTDOWN_SECONDS, TimeUnit.SECONDS)) {
				Logger.warn("The SFTP inbox is still storing a file.", SftpInboxService.class);
			}
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		SshSecurity.endThreads();
	}

	/** Whether files are received. */
	synchronized boolean isOpen() {
		return _server != null;
	}

	/** The port devices connect to. */
	int getPort() {
		return _port.intValue();
	}

	/** The keys the server proves its identity with. */
	Map<HostKeys.Type, KeyPair> getKeys() {
		return _keys;
	}

	// ---------------------------------------------------------------------------------------------
	// Signing in
	// ---------------------------------------------------------------------------------------------

	/** Limits the connections nobody signs in to, and records the use of an access. */
	private final class Connections implements SessionListener {

		@Override
		public void sessionCreated(Session session) {
			_anonymous.add(session);
			if (_anonymous.size() > MAX_ANONYMOUS_CONNECTIONS) {
				Logger.warn("Too many connections over SFTP wait for a sign-in, closing the one of "
					+ address(session) + ".", SftpInboxService.class);
				session.close(true);
			}
		}

		@Override
		public void sessionEvent(Session session, Event event) {
			if (event != Event.Authenticated) {
				return;
			}
			_anonymous.remove(session);
			TLObject access = session.getAttribute(ACCESS);
			try {
				_signIns.execute(() -> {
					try {
						if (!MaintenanceWindowManager.isMaintenanceActive()) {
							ThreadContext.inSystemContext(SftpInboxService.class, () -> SftpAccesses.touch(access));
						}
					} catch (RuntimeException ex) {
						Logger.error("The use of an SFTP access could not be recorded.", ex, SftpInboxService.class);
					}
				});
			} catch (RejectedExecutionException ex) {
				// The service stops.
			}
		}

		@Override
		public void sessionClosed(Session session) {
			_anonymous.remove(session);
		}
	}

	/**
	 * Answers an attempt to sign in. Every wrong one is answered after the same time, whatever is
	 * wrong with it, and is one of the few a connection has.
	 *
	 * <p>
	 * A key is asked for twice: first whether it is accepted, then with the signature that proves its
	 * possession, which the server checks after this.
	 * </p>
	 */
	private boolean signIn(ServerSession session, String login, String what, Supplier<TLObject> lookup) {
		long start = System.nanoTime();
		TLObject access = null;
		try {
			access = _signIns.submit(() -> ThreadContext.inSystemContext(SftpInboxService.class, lookup::get)).get();
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return false;
		} catch (RejectedExecutionException ex) {
			// The service stops.
			return false;
		} catch (ExecutionException ex) {
			Logger.error("Checking a sign-in over SFTP failed.", ex.getCause(), SftpInboxService.class);
		}
		if (access != null) {
			session.setAttribute(ACCESS, access);
			return true;
		}

		session.removeAttribute(ACCESS);
		int attempts = 1 + (session.getAttribute(ATTEMPTS) == null ? 0 : session.getAttribute(ATTEMPTS).intValue());
		session.setAttribute(ATTEMPTS, Integer.valueOf(attempts));
		Logger.warn("Refused the sign-in of '" + printable(login) + "' over SFTP from " + address(session)
			+ " with a wrong " + what + " (attempt " + attempts + ").", SftpInboxService.class);
		try {
			TimeUnit.NANOSECONDS.sleep(REFUSAL_NANOS - (System.nanoTime() - start));
			if (attempts >= MAX_ATTEMPTS) {
				session.disconnect(SshConstants.SSH2_DISCONNECT_NO_MORE_AUTH_METHODS_AVAILABLE,
					"Too many wrong attempts to sign in");
			}
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		} catch (IOException ex) {
			Logger.info("Could not tell a device that its connection is closed: " + ex.getMessage(),
				SftpInboxService.class);
		}
		return false;
	}

	private static String address(Session session) {
		return String.valueOf(session.getIoSession().getRemoteAddress());
	}

	// ---------------------------------------------------------------------------------------------
	// Storing files
	// ---------------------------------------------------------------------------------------------

	/** The largest file that is received, in bytes. */
	long getMaxFileSize() {
		return Math.min(WebDavService.getInstance().getConfig().getMaxFileSize(), MAX_ARRAY_SIZE);
	}

	private Path incoming() {
		return _directory.resolve(INCOMING);
	}

	/** Deletes what a crash has left. */
	private void clearIncoming() throws IOException {
		HostKeys.createFolder(incoming());
		try (DirectoryStream<Path> files = Files.newDirectoryStream(incoming())) {
			for (Path file : files) {
				Files.delete(file);
			}
		}
	}

	/** An empty file for the content of a file that is being received. */
	Path createTemp() throws IOException {
		Path result = incoming().resolve(UUID.randomUUID().toString());
		HostKeys.createFile(result);
		return result;
	}

	static void deleteTemp(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (IOException ex) {
			Logger.warn("The temporary file '" + file + "' could not be deleted. It is deleted at the next start.", ex,
				SftpInboxService.class);
		}
	}

	/**
	 * Adds a completely received file to the application and returns when that is done.
	 *
	 * @param name
	 *        The name the device gave the file.
	 * @param temp
	 *        The content. It is deleted in any case.
	 */
	void store(ServerSession session, String name, Path temp) throws NotStored {
		TLObject access = session.getAttribute(ACCESS);
		Future<NotStored> storing;
		try {
			storing = _storage.submit(() -> {
				try {
					add(access, name, temp);
					return null;
				} catch (NotStored ex) {
					logRefused(session, name, ex);
					return ex;
				} catch (Throwable ex) {
					Logger.error("The file '" + printable(name) + "' received over SFTP could not be stored.", ex,
						SftpInboxService.class);
					return NotStored.failed();
				} finally {
					deleteTemp(temp);
				}
			});
		} catch (RejectedExecutionException ex) {
			// The service stops.
			deleteTemp(temp);
			throw NotStored.failed();
		}
		NotStored failure;
		try {
			failure = storing.get();
		} catch (InterruptedException ex) {
			// The connection ended after the device had closed the file, so it is stored all the same.
			Thread.currentThread().interrupt();
			throw NotStored.failed();
		} catch (ExecutionException ex) {
			throw new IllegalStateException(ex);
		}
		if (failure != null) {
			throw failure;
		}
	}

	private void add(TLObject access, String sentName, Path temp) throws NotStored, IOException {
		// Read into memory: what the application keeps must not depend on the file.
		byte[] content = Files.readAllBytes(temp);
		String name = FileNames.withExtension(sentName, content);
		BinaryData data = BinaryDataFactory.createBinaryDataWithName(content, name);

		// Now and not only at the sign-in: the access may have been deleted since then.
		TLObject target = ThreadContext.inSystemContext(SftpInboxService.class,
			() -> SftpAccesses.isAccess(access) ? SftpAccesses.target(access) : null);
		if (target == null) {
			throw NotStored.accessGone();
		}
		Person administrator =
			ThreadContext.inSystemContext(SftpInboxService.class, () -> PersonManager.getManager().getRoot());
		if (administrator == null) {
			throw new IllegalStateException("There is no account '" + PersonManager.getManager().getSuperUserName()
				+ "', which stores the files received over SFTP.");
		}
		NotStored refusal = TLContextManager.inPersonContext(administrator, () -> {
			try {
				WebDavService.getInstance().addFile(targetFolder(target), name, data, false,
					I18NConstants.TX_RECEIVE_FILE__NAME.fill(name));
				return null;
			} catch (Refusal ex) {
				if (!ex.isDecision() && ex.getStatus() != HttpServletResponse.SC_SERVICE_UNAVAILABLE) {
					throw ex;
				}
				// Here, since a message naming an object can only be written in the context of a user.
				return NotStored.refused(ex.getReason());
			}
		});
		if (refusal != null) {
			throw refusal;
		}
		Logger.info("Received the file '" + printable(sentName) + "' over SFTP.", SftpInboxService.class);
	}

	/** The folder of the file access for the files of an access with the given target. */
	private Node targetFolder(TLObject target) {
		QueryExecutor script = _targetFolder;
		if (script == null) {
			_targetFolder = script = QueryExecutor.compile(getConfig().getTargetFolder());
		}
		String path;
		try {
			path = (String) script.execute(target);
		} catch (ScriptAbort ex) {
			throw new Refusal(HttpServletResponse.SC_FORBIDDEN, ex.getErrorKey());
		}
		return WebDavService.getInstance().folder(path);
	}

	/** Writes to the log that a file is not taken, since many devices do not show the reason. */
	void logRefused(ServerSession session, String name, NotStored reason) {
		Logger.warn("Refused the file '" + printable(name) + "' that '" + printable(session.getUsername())
			+ "' sent over SFTP: " + reason.getMessage(), SftpInboxService.class);
	}

	/** The given name for the log, where a line break in it must not start a line of its own. */
	static String printable(String name) {
		return name.replaceAll("\\p{Cntrl}", "?");
	}

	/**
	 * Module of the {@link SftpInboxService}.
	 */
	public static final class Module extends TypedRuntimeModule<SftpInboxService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<SftpInboxService> getImplementation() {
			return SftpInboxService.class;
		}
	}

}
