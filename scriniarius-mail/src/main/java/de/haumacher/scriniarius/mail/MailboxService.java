/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.base.security.util.CryptSupport;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Format;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.FormattedDefault;
import com.top_logic.basic.config.annotation.defaults.LongDefault;
import com.top_logic.basic.config.annotation.defaults.StringDefault;
import com.top_logic.basic.config.format.MillisFormat;
import com.top_logic.basic.config.order.DisplayOrder;
import com.top_logic.basic.credential.NeededFor;
import com.top_logic.basic.credential.SecretPhase;
import com.top_logic.basic.credential.SecretStoreService;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.mime.MimeTypesModule;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.webdav.WebDavService;
import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * Collects the attachments of the mails in the folders of mailboxes that an administrator has set up.
 *
 * <p>
 * Each mailbox is checked at regular intervals. The attachments of the mails in its folder are added
 * to a folder of the file access, see {@link WebDavService}, which follows from the target of the
 * mailbox. They are added by the initial administrator: a mail stands for no account. A mail that is
 * done is moved to one of two subfolders. No mail is ever deleted.
 * </p>
 *
 * <p>
 * Each check has a thread of its own, so that a server that does not answer holds up no other mailbox.
 * After a failure, the next check comes later the more often it has failed.
 * </p>
 */
@ServiceDependencies({
	WebDavService.Module.class,
	PersistencyLayer.Module.class,
	PersonManager.Module.class,
	ModelService.Module.class,
	MimeTypesModule.Module.class,
	SecretStoreService.Module.class,
	// Conceals a password as long as it is entered.
	CryptSupport.Module.class,
})
@Label("Mailboxes")
public class MailboxService extends ConfiguredManagedClass<MailboxService.Config> {

	/** How often is looked for a mailbox whose time has come, in milliseconds. */
	private static final long TICK = 5_000;

	/** The longest interval after failures. */
	private static final long MAX_INTERVAL = TimeUnit.HOURS.toMillis(1);

	/** The time after which a check makes room for the next one, which goes on. */
	static final long CHECK_DURATION = TimeUnit.MINUTES.toMillis(20);

	/** The time after which a check is ended whatever it does. */
	private static final long MAX_CHECK_DURATION = TimeUnit.MINUTES.toMillis(40);

	/** How long the shutdown waits for a document that is being stored, in seconds. */
	private static final int SHUTDOWN_SECONDS = 60;

	private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

	private static final AtomicLong CHANGES = new AtomicLong();

	/**
	 * Configuration options for {@link MailboxService}.
	 */
	@DisplayOrder({
		Config.CHECK_INTERVAL,
		Config.MAX_MAIL_SIZE,
		Config.CONNECT_TIMEOUT,
		Config.READ_TIMEOUT,
		Config.TARGET_FOLDER,
		Config.KEY_SECRET,
	})
	public interface Config extends ConfiguredManagedClass.Config<MailboxService> {

		/** @see #getCheckInterval() */
		String CHECK_INTERVAL = "check-interval";

		/** @see #getMaxMailSize() */
		String MAX_MAIL_SIZE = "max-mail-size";

		/** @see #getConnectTimeout() */
		String CONNECT_TIMEOUT = "connect-timeout";

		/** @see #getReadTimeout() */
		String READ_TIMEOUT = "read-timeout";

		/** @see #getTargetFolder() */
		String TARGET_FOLDER = "target-folder";

		/** @see #getKeySecret() */
		String KEY_SECRET = "key-secret";

		/**
		 * The time between two checks of a mailbox. After repeated failures, it becomes longer.
		 */
		@Name(CHECK_INTERVAL)
		@Format(MillisFormat.class)
		@FormattedDefault("5min")
		long getCheckInterval();

		/**
		 * The largest mail whose attachments are taken, in bytes. Attachments make a mail about a third
		 * larger than they are. A larger mail is moved to the subfolder for mails without a document.
		 */
		@Name(MAX_MAIL_SIZE)
		@LongDefault(75_000_000)
		long getMaxMailSize();

		/**
		 * The longest time to wait for a connection to a mail server.
		 */
		@Name(CONNECT_TIMEOUT)
		@Format(MillisFormat.class)
		@FormattedDefault("20s")
		long getConnectTimeout();

		/**
		 * The longest time to wait for a mail server to say something.
		 */
		@Name(READ_TIMEOUT)
		@Format(MillisFormat.class)
		@FormattedDefault("60s")
		long getReadTimeout();

		/**
		 * The folder of the file access the attachments are added to: a TL-Script function that gets
		 * the target of the mailbox and returns the names of the folders from the top folder down,
		 * separated by <code>/</code>. It is evaluated for the initial administrator, who adds the
		 * files. A folder that is no object is best named by its <code>"id"</code>, since its name may
		 * be in the language of the user.
		 */
		@Name(TARGET_FOLDER)
		Expr getTargetFolder();

		/**
		 * The name of the secret with the key that encrypts the passwords of the mailboxes: an AES key of
		 * 256 bits in Base64. The application makes it when the first password is stored. Without this key,
		 * all passwords have to be entered again.
		 */
		@Name(KEY_SECRET)
		@StringDefault("scriniarius_mail_key")
		@NeededFor(SecretPhase.STARTUP)
		String getKeySecret();

	}

	/** The service stops or the application is in the maintenance window: nothing more may be read or written. */
	static final class Stopped extends RuntimeException {

		Stopped() {
			super("The service stops.", null, false, false);
		}
	}

	/** What is known of a mailbox as long as the application runs. */
	private static final class State {

		private final Retries _retries = new Retries();

		/** The settings of the last check. */
		private Mailboxes.Data _data;

		/** The running check, <code>null</code> if there is none. */
		private MailboxCheck _check;

		private long _started;

		private Date _lastChecked;

		private long _next;

		private int _failures;
	}

	private final Runnable _start = this::start;

	/** By the {@link Mailboxes#id(TLObject)} of the mailbox. The lock for all states is the map. */
	private final Map<String, State> _states = new HashMap<>();

	/**
	 * Held by whoever uses the database, so that one attachment is stored after the other, and the same
	 * file is recognized.
	 */
	private final ReentrantLock _database = new ReentrantLock();

	private volatile boolean _stopped;

	/** <code>null</code> as long as the application is not running. */
	private ScheduledExecutorService _scheduler;

	/** Compiled when it is first needed: the model it names must be loaded. */
	private volatile QueryExecutor _targetFolder;

	/**
	 * Creates a {@link MailboxService} from configuration.
	 */
	public MailboxService(InstantiationContext context, Config config) {
		super(context, config);
	}

	/** The running instance. */
	public static MailboxService getInstance() {
		return Module.INSTANCE.getImplementationInstance();
	}

	// ---------------------------------------------------------------------------------------------
	// Start and stop
	// ---------------------------------------------------------------------------------------------

	@Override
	protected void startUp() {
		super.startUp();
		// What the application does with a file may need services that start after this one.
		ModuleUtil.INSTANCE.whenRunning(_start);
	}

	private synchronized void start() {
		if (_stopped || _scheduler != null) {
			return;
		}
		_scheduler = Executors.newSingleThreadScheduledExecutor(task -> daemon(task, "mailboxes"));
		_scheduler.scheduleWithFixedDelay(this::startChecks, 0, TICK, TimeUnit.MILLISECONDS);
	}

	private static Thread daemon(Runnable task, String name) {
		Thread result = new Thread(task, name);
		result.setDaemon(true);
		return result;
	}

	@Override
	protected void shutDown() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_start);
		synchronized (this) {
			_stopped = true;
			if (_scheduler != null) {
				// Not interrupted, since it may use the database.
				_scheduler.shutdown();
			}
		}
		synchronized (_states) {
			for (State state : _states.values()) {
				if (state._check != null) {
					state._check.end();
				}
			}
		}
		try {
			// Only for what is being stored at this moment. Nothing else is worth waiting for.
			if (!_database.tryLock(SHUTDOWN_SECONDS, TimeUnit.SECONDS)) {
				Logger.warn("An attachment of a mail is still being stored.", MailboxService.class);
			} else {
				// Whoever comes next finds the service stopped.
				_database.unlock();
			}
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		super.shutDown();
	}

	/**
	 * Uses the database, as nobody else of this service does at the same time.
	 *
	 * @throws Stopped
	 *         If the service stops, or the application is in the maintenance window.
	 */
	<T> T useDatabase(Supplier<T> access) {
		if (isPausing()) {
			throw new Stopped();
		}
		_database.lock();
		try {
			if (isPausing()) {
				throw new Stopped();
			}
			return access.get();
		} finally {
			_database.unlock();
		}
	}

	/** Whether nothing may be read or written: the mails stay where they are. */
	private boolean isPausing() {
		return _stopped || MaintenanceWindowManager.isMaintenanceActive();
	}

	/** {@link #useDatabase(Supplier)} with the rights of the system. */
	<T> T inSystemContext(Supplier<T> access) {
		return useDatabase(() -> ThreadContext.inSystemContext(MailboxService.class, () -> {
			HistoryUtils.updateSessionRevision();
			return access.get();
		}));
	}

	// ---------------------------------------------------------------------------------------------
	// When a mailbox is checked
	// ---------------------------------------------------------------------------------------------

	/** Starts the checks whose time has come, and ends those that have lost their reason. */
	private void startChecks() {
		try {
			List<Mailboxes.Data> mailboxes =
				inSystemContext(() -> Mailboxes.all().stream().map(Mailboxes::data).toList());
			synchronized (_states) {
				Set<String> ids = new HashSet<>();
				for (Mailboxes.Data mailbox : mailboxes) {
					ids.add(mailbox.id());
					startCheck(mailbox, _states.computeIfAbsent(mailbox.id(), id -> new State()));
				}
				_states.entrySet().removeIf(entry -> {
					if (ids.contains(entry.getKey())) {
						return false;
					}
					if (entry.getValue()._check != null) {
						entry.getValue()._check.end();
					}
					return true;
				});
			}
		} catch (Stopped ex) {
			// Nothing to do.
		} catch (RuntimeException ex) {
			// Without this, there would be no further look.
			Logger.error("The mailboxes could not be looked up.", ex, MailboxService.class);
		}
	}

	private void startCheck(Mailboxes.Data mailbox, State state) {
		long now = System.currentTimeMillis();
		if (state._data != null && !state._data.equals(mailbox)) {
			// The mails of another folder, or for another target.
			if (state._check != null) {
				state._check.end();
			}
			state._retries.clear();
			state._failures = 0;
			state._next = 0;
		}
		state._data = mailbox;
		if (state._check != null) {
			if (now - state._started > MAX_CHECK_DURATION) {
				state._check.cut();
			}
			return;
		}
		if (_stopped || now < state._next || mailbox.server() == null) {
			return;
		}
		MailboxCheck check = new MailboxCheck(this, mailbox, state._retries);
		state._check = check;
		state._started = now;
		daemon(() -> run(check, state), "mailbox-" + mailbox.id()).start();
		changed();
	}

	private void run(MailboxCheck check, State state) {
		MailboxCheck.Result result;
		try {
			result = check.run();
		} catch (Stopped ex) {
			result = null;
		}
		try {
			if (result != null) {
				record(check, result);
			}
		} catch (Stopped ex) {
			// It is recorded at the next check.
		} catch (RuntimeException ex) {
			Logger.error("The result of the check of a mailbox could not be stored.", ex, MailboxService.class);
		} finally {
			synchronized (_states) {
				state._check = null;
				if (result != null && !check.isEnded()) {
					state._lastChecked = new Date();
					state._failures = result.connected() ? 0 : state._failures + 1;
					state._next = result.more() ? 0 : System.currentTimeMillis() + interval(state._failures);
				}
			}
			changed();
			if (check.isEnded()) {
				// Another one was to begin in its place.
				lookNow();
			}
		}
	}

	/** The time until the next check after the given number of failures one after the other. */
	long interval(int failures) {
		long interval = getConfig().getCheckInterval();
		return failures <= 1 ? interval
			: Math.max(interval, Math.min(MAX_INTERVAL, interval << Math.min(failures - 1, 10)));
	}

	private void record(MailboxCheck check, MailboxCheck.Result result) {
		TLObject mailbox = check.getMailbox().mailbox();
		boolean changed = inSystemContext(() -> Boolean.valueOf(
			!check.isEnded() && Mailboxes.isMailbox(mailbox) && Mailboxes.setProblem(mailbox, result.problem())))
				.booleanValue();
		if (changed && result.problem() != null) {
			Logger.warn("The check of the mailbox '" + printable(check.getMailbox().name()) + "' had a problem: "
				+ printable(Resources.getSystemInstance().getString(result.problem())), MailboxService.class);
		}
	}

	/** Has the mailbox checked as soon as possible, with its present settings. */
	void checkNow(TLObject mailbox) {
		synchronized (_states) {
			State state = _states.computeIfAbsent(Mailboxes.id(mailbox), id -> new State());
			if (state._check != null) {
				// It may have begun with another password.
				state._check.end();
			}
			state._retries.clear();
			state._failures = 0;
			state._next = 0;
		}
		lookNow();
	}

	/** Looks for mailboxes whose time has come without waiting for the next regular look. */
	private synchronized void lookNow() {
		if (_scheduler != null && !_stopped) {
			_scheduler.schedule(this::startChecks, 0, TimeUnit.MILLISECONDS);
		}
	}

	/** The end of the last check, <code>null</code> if there was none yet. */
	Date lastChecked(TLObject mailbox) {
		synchronized (_states) {
			State state = _states.get(Mailboxes.id(mailbox));
			return state == null ? null : state._lastChecked;
		}
	}

	/** Whether the mailbox is being checked at this moment. */
	boolean isChecked(TLObject mailbox) {
		synchronized (_states) {
			State state = _states.get(Mailboxes.id(mailbox));
			return state != null && state._check != null;
		}
	}

	/** Has the listener called whenever a check begins or ends. */
	static void addListener(Runnable listener) {
		LISTENERS.add(listener);
	}

	static void removeListener(Runnable listener) {
		LISTENERS.remove(listener);
	}

	/** Another number after each beginning and end of a check. */
	static long changeCount() {
		return CHANGES.get();
	}

	private static void changed() {
		CHANGES.incrementAndGet();
		for (Runnable listener : LISTENERS) {
			listener.run();
		}
	}

	// ---------------------------------------------------------------------------------------------
	// What a check needs
	// ---------------------------------------------------------------------------------------------

	/** @see Config#getKeySecret() */
	String getKeySecret() {
		return getConfig().getKeySecret();
	}

	/** Connects with the time limits of this service. */
	ImapConnection connect(MailServer server, String password, OpenSockets sockets) throws MailProblem {
		return ImapConnection.open(server, password, (int) getConfig().getConnectTimeout(),
			(int) getConfig().getReadTimeout(), sockets);
	}

	/**
	 * Adds an attachment to the application, in a transaction of its own.
	 *
	 * @return Whether the application takes such a file. If it has the file already, it does.
	 * @throws RuntimeException
	 *         If the file could not be stored for another reason, which may pass.
	 */
	boolean store(MailboxCheck check, BinaryData file) {
		return useDatabase(() -> {
			Mailboxes.Data mailbox = check.getMailbox();
			boolean unchanged = ThreadContext.inSystemContext(MailboxService.class, () -> {
				HistoryUtils.updateSessionRevision();
				return Boolean.valueOf(Mailboxes.isMailbox(mailbox.mailbox()) && Mailboxes.data(mailbox.mailbox()).equals(mailbox));
			}).booleanValue();
			if (!unchanged || check.isEnded()) {
				// Deleted, perhaps with its target, or changed.
				throw new Stopped();
			}
			Person administrator =
				ThreadContext.inSystemContext(MailboxService.class, () -> PersonManager.getManager().getRoot());
			if (administrator == null) {
				throw new IllegalStateException("There is no account of the initial administrator.");
			}
			return TLContextManager.inPersonContext(administrator, () -> {
				WebDavService files = WebDavService.getInstance();
				String folder = (String) targetFolder().execute(mailbox.target());
				try {
					files.addFile(files.folder(folder), file.getName(), file, false,
						I18NConstants.TX_RECEIVE_ATTACHMENT__NAME.fill(mailbox.name()));
					return Boolean.TRUE;
				} catch (Refusal ex) {
					if (ex.isDecision()) {
						return Boolean.FALSE;
					}
					throw ex;
				}
			});
		}).booleanValue();
	}

	private QueryExecutor targetFolder() {
		QueryExecutor result = _targetFolder;
		if (result == null) {
			_targetFolder = result = QueryExecutor.compile(getConfig().getTargetFolder());
		}
		return result;
	}

	/** The given text for the log, where a line break in it must not start a line of its own. */
	static String printable(String text) {
		return text.replaceAll("\\p{Cntrl}", "?");
	}

	/**
	 * Module of the {@link MailboxService}.
	 */
	public static final class Module extends TypedRuntimeModule<MailboxService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<MailboxService> getImplementation() {
			return MailboxService.class;
		}
	}

}
