package de.haumacher.scriniarius.webdav;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Format;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.FormattedDefault;
import com.top_logic.basic.config.format.MillisFormat;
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
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * Takes files from a directory of the server into the application, for devices and programs that
 * can store a file but cannot send it over WebDAV, such as a scanner storing into a network folder.
 *
 * <p>
 * Which folders there are in the directory is told by the application; the service creates them. A
 * file put there is added to a folder of the file access, see {@link WebDavService}, and is then
 * deleted. No user stands behind it: it is added with the rights of the account <code>root</code>,
 * and the application is told that nobody has put it there. A file the application refuses is moved to
 * the folder <code>rejected</code> beside it. After any other failure the file stays, and the next
 * check tries again. A folder the application does not name, e.g. because it goes by another name
 * now, is left alone with all files in it.
 * </p>
 *
 * <p>
 * The directory is checked at regular intervals. A file is taken once it has not changed for some
 * time, since nothing tells when it is written completely. Symbolic links, empty files, hidden
 * files, files of the desktop and files ending in <code>.part</code>, <code>.tmp</code> or
 * <code>.crdownload</code> are left alone.
 * </p>
 */
@ServiceDependencies({
	WebDavService.Module.class,
	PersistencyLayer.Module.class,
	PersonManager.Module.class,
	MimeTypesModule.Module.class,
})
@ServiceCategory.Of(InterfacesCategory.class)
@Label("Inbox folder")
public class InboxFolderService extends ConfiguredManagedClass<InboxFolderService.Config> {

	/** Name of the folder beside the files that takes the refused ones. */
	public static final String REJECTED = "rejected";

	/** The largest file that fits into an array. */
	private static final long MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

	/** How long the shutdown waits for the file that is being taken, in seconds. */
	private static final int SHUTDOWN_SECONDS = 60;

	/**
	 * Configuration options for {@link InboxFolderService}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<InboxFolderService> {

		/** @see #getDirectory() */
		String DIRECTORY = "directory";

		/** @see #getFolders() */
		String FOLDERS = "folders";

		/** @see #getCheckInterval() */
		String CHECK_INTERVAL = "check-interval";

		/** @see #getQuietTime() */
		String QUIET_TIME = "quiet-time";

		/**
		 * The directory on the server the folders are in. It must exist and the
		 * application must be allowed to write to it. Without it, no files are taken.
		 */
		@Name(DIRECTORY)
		String getDirectory();

		/**
		 * The folders in the directory: a TL-Script expression without parameters resulting in a
		 * list of dictionaries <code>{"name": ..., "target": ...}</code> with the name of the folder
		 * and the folder of the file access its files are added to: the names of the folders from
		 * the top folder down, separated by <code>/</code>. A folder that is no object is best named
		 * by its <code>"id"</code>, since its name may change. The expression is evaluated with
		 * every check, as the account <code>root</code>. Without it, no files are taken.
		 */
		@Name(FOLDERS)
		Expr getFolders();

		/**
		 * The time between two checks of the directory.
		 */
		@Name(CHECK_INTERVAL)
		@Format(MillisFormat.class)
		@FormattedDefault("5s")
		long getCheckInterval();

		/**
		 * How long the size and the time of change of a file must have stayed the same before the
		 * file is taken.
		 */
		@Name(QUIET_TIME)
		@Format(MillisFormat.class)
		@FormattedDefault("30s")
		long getQuietTime();

	}

	/** What is to be done with a file. */
	private enum Step {
		/** The file is not yet in the application. */
		TAKE,

		/** The application has the file, it only has to be deleted. */
		DELETE,

		/** The application refused the file, it only has to be moved away. */
		REJECT;
	}

	/**
	 * A file in one of the folders, as long as neither its size nor its time of change
	 * changes.
	 */
	private static final class Candidate {

		private final long _size;

		private final FileTime _modified;

		private final long _since = System.nanoTime();

		/** Kept when the step fails, so that a file is not taken again only because it cannot be deleted. */
		private Step _step = Step.TAKE;

		/** Whether the log has the failure of the current step. */
		private boolean _failureLogged;

		Candidate(BasicFileAttributes attributes) {
			_size = attributes.size();
			_modified = attributes.lastModifiedTime();
		}

		long size() {
			return _size;
		}

		boolean matches(BasicFileAttributes attributes) {
			return attributes != null && attributes.isRegularFile() && attributes.size() == _size
				&& attributes.lastModifiedTime().equals(_modified);
		}

		boolean isQuiet(long quietMillis) {
			return System.nanoTime() - _since >= TimeUnit.MILLISECONDS.toNanos(quietMillis);
		}

		Step step() {
			return _step;
		}

		void next(Step step) {
			_step = step;
			_failureLogged = false;
		}

		/** Whether the current step fails for the first time. */
		boolean firstFailure() {
			boolean result = !_failureLogged;
			_failureLogged = true;
			return result;
		}
	}

	private final Runnable _start = this::start;

	private Path _directory;

	private WebDavService _files;

	/** Set under the lock of this service, together with {@link #_stopped}. */
	private ScheduledExecutorService _executor;

	private volatile boolean _stopped;

	// The rest is used by the thread of the service only.

	/** The files seen in the last check, by the folder they are in. */
	private final Map<Path, Map<Path, Candidate>> _candidates = new HashMap<>();

	/** What the log has as not working, so that it is not logged with every check. */
	private final Set<Object> _problems = new HashSet<>();

	/** The names that are no names for a folder, as far as the log has them. */
	private final Set<String> _unsafeNames = new HashSet<>();

	/** The folders in the directory the application does not name. The log has them. */
	private final Set<Path> _unknownFolders = new HashSet<>();

	/** Compiled when it is first needed: the model it names must be loaded. */
	private QueryExecutor _folders;

	/**
	 * Creates an {@link InboxFolderService} from configuration.
	 */
	public InboxFolderService(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		String directory = getConfig().getDirectory().strip();
		if (directory.isEmpty()) {
			return;
		}
		try {
			_directory = Path.of(directory);
		} catch (InvalidPathException ex) {
			// No reason to keep the application from starting.
			Logger.error("The inbox folder is switched off, its directory is not a valid path: " + printable(directory),
				ex, InboxFolderService.class);
			return;
		}
		_files = WebDavService.getInstance();
		// What the application does with a file may need services that start after this one.
		ModuleUtil.INSTANCE.whenRunning(_start);
	}

	private synchronized void start() {
		if (_stopped || _executor != null) {
			return;
		}
		Logger.info("Taking files from the folders in '" + _directory + "'.", InboxFolderService.class);
		_executor = Executors.newSingleThreadScheduledExecutor(task -> {
			Thread thread = new Thread(task, "inbox-folder");
			thread.setDaemon(true);
			return thread;
		});
		_executor.scheduleWithFixedDelay(this::check, 0, Math.max(1, getConfig().getCheckInterval()),
			TimeUnit.MILLISECONDS);
	}

	@Override
	protected void shutDown() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_start);
		ScheduledExecutorService executor;
		synchronized (this) {
			_stopped = true;
			executor = _executor;
			_executor = null;
		}
		if (executor != null) {
			// The thread is not interrupted: it may be storing a file, and an interrupt closes the
			// files an embedded database has open.
			executor.shutdown();
			try {
				if (!executor.awaitTermination(SHUTDOWN_SECONDS, TimeUnit.SECONDS)) {
					Logger.warn("The inbox folder is still taking a file.", InboxFolderService.class);
				}
			} catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}
		super.shutDown();
	}

	// ---------------------------------------------------------------------------------------------
	// The check
	// ---------------------------------------------------------------------------------------------

	private void check() {
		// Whatever is thrown: an exception leaving this method would end the checks for good.
		try {
			checkDirectory();
			solved("check");
		} catch (Throwable ex) {
			problem("check", "Checking the inbox folder '" + _directory + "' failed.", ex);
		}
	}

	/** Whether nothing may be taken: the files stay where they are. */
	private boolean isPausing() {
		return _stopped || MaintenanceWindowManager.isMaintenanceActive();
	}

	private void checkDirectory() throws IOException {
		if (isPausing()) {
			return;
		}
		// The directory is not created: where it is missing, it may just not be mounted.
		if (!Files.isDirectory(_directory) || !Files.isReadable(_directory)) {
			problem("directory", "The inbox folder '" + _directory
				+ "' is missing or cannot be read. No files are taken until it is there.", null);
			return;
		}
		solved("directory");
		boolean writable = Files.isWritable(_directory);
		if (writable) {
			solved("writable");
		} else {
			problem("writable", "The inbox folder '" + _directory
				+ "' cannot be written. Missing folders are not created.", null);
		}

		Map<Path, String> folders = folders();
		logUnknown(folders.keySet());
		for (Map.Entry<Path, String> entry : folders.entrySet()) {
			if (isPausing()) {
				return;
			}
			Path folder = entry.getKey();
			try {
				checkFolder(entry.getValue(), folder, writable);
				solved(folder);
			} catch (Throwable ex) {
				problem(folder, "Checking the folder '" + folder + "' failed.", ex);
			}
		}
	}

	/**
	 * The folders the application names, with the folder of the file access their files go to.
	 */
	private Map<Path, String> folders() {
		Map<Path, String> result = new TreeMap<>();
		if (getConfig().getFolders() == null) {
			return result;
		}
		TLContextManager.inPersonContext(root(), () -> {
			if (_folders == null) {
				_folders = QueryExecutor.compile(getConfig().getFolders());
			}
			for (Object element : (Collection<?>) _folders.execute()) {
				Map<?, ?> entry = (Map<?, ?>) element;
				String name = (String) entry.get("name");
				Path folder = folderOf(name);
				if (folder != null) {
					result.put(folder, (String) entry.get("target"));
				} else if (_unsafeNames.add(name)) {
					Logger.warn("There is no folder '" + printable(String.valueOf(name))
						+ "' in the inbox folder: this is not a safe name for one.", InboxFolderService.class);
				}
			}
		});
		return result;
	}

	private static Person root() {
		return ThreadContext.inSystemContext(InboxFolderService.class, () -> PersonManager.getManager().getRoot());
	}

	/** Tells once of each folder whose files nobody takes. */
	private void logUnknown(Set<Path> known) throws IOException {
		Set<Path> unknown = new HashSet<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(_directory)) {
			for (Path entry : entries) {
				if (!known.contains(entry) && !isIgnored(entry.getFileName().toString())
					&& Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
					unknown.add(entry);
				}
			}
		}
		_unknownFolders.retainAll(unknown);
		for (Path folder : unknown) {
			if (_unknownFolders.add(folder)) {
				Logger.warn("The files in the folder '" + printable(folder.toString())
					+ "' are not taken: the application has nothing of this name.", InboxFolderService.class);
			}
		}
	}

	/**
	 * The folder of the given name, <code>null</code> if the name could lead elsewhere or
	 * is no name for a folder.
	 */
	private Path folderOf(String name) {
		if (name == null || name.isEmpty() || name.startsWith(".") || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
			|| name.chars().anyMatch(Character::isISOControl)) {
			return null;
		}
		try {
			return _directory.resolve(name);
		} catch (InvalidPathException ex) {
			// The file system cannot represent the name.
			return null;
		}
	}

	private void checkFolder(String target, Path folder, boolean writable) throws IOException {
		BasicFileAttributes attributes = attributes(folder);
		if (attributes == null) {
			_candidates.remove(folder);
			if (writable) {
				Files.createDirectory(folder);
			}
			return;
		}
		requireFolder(folder, attributes);

		Map<Path, Candidate> candidates = list(folder, _candidates.getOrDefault(folder, Map.of()));
		_candidates.put(folder, candidates);

		for (Map.Entry<Path, Candidate> entry : candidates.entrySet()) {
			if (isPausing()) {
				return;
			}
			Path file = entry.getKey();
			Candidate candidate = entry.getValue();
			if (!candidate.isQuiet(getConfig().getQuietTime())) {
				continue;
			}
			try {
				process(target, file, candidate);
			} catch (Throwable ex) {
				if (candidate.firstFailure()) {
					Logger.error(failure(candidate.step(), file) + " It is tried again with every check.", ex,
						InboxFolderService.class);
				}
			}
		}
	}

	private static String failure(Step step, Path file) {
		String name = "'" + printable(file.toString()) + "'";
		return switch (step) {
			case TAKE -> "The file " + name + " could not be taken.";
			case DELETE -> "The file " + name + " was taken, but could not be deleted.";
			case REJECT -> "The file " + name + " was refused, but could not be moved to '" + REJECTED + "'.";
		};
	}

	/**
	 * The files in the given folder that are to be taken, those that did not change with what is
	 * known about them.
	 */
	private Map<Path, Candidate> list(Path folder, Map<Path, Candidate> known) throws IOException {
		List<Path> files = new ArrayList<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
			entries.forEach(files::add);
		}
		Map<Path, Candidate> result = new TreeMap<>();
		for (Path file : files) {
			if (isIgnored(file.getFileName().toString())) {
				continue;
			}
			Candidate candidate = known.get(file);
			try {
				BasicFileAttributes attributes = attributes(file);
				solved(file);
				if (attributes == null || !attributes.isRegularFile() || attributes.size() == 0) {
					continue;
				}
				if (candidate == null || !candidate.matches(attributes)) {
					candidate = new Candidate(attributes);
				}
				result.put(file, candidate);
			} catch (IOException ex) {
				problem(file, "The file '" + printable(file.toString()) + "' cannot be accessed.", ex);
				if (candidate != null) {
					result.put(file, candidate);
				}
			}
		}
		return result;
	}

	private static boolean isIgnored(String name) {
		String lowerCase = name.toLowerCase(Locale.ROOT);
		return WebDavService.isProbe(name) || lowerCase.endsWith(".part") || lowerCase.endsWith(".tmp")
			|| lowerCase.endsWith(".crdownload");
	}

	// ---------------------------------------------------------------------------------------------
	// A single file
	// ---------------------------------------------------------------------------------------------

	private void process(String target, Path file, Candidate candidate) throws IOException {
		if (candidate.step() == Step.TAKE && !take(target, file, candidate)) {
			return;
		}
		// Only what was taken or refused is removed. A file that changed since then is a new one,
		// which the next check finds.
		BasicFileAttributes attributes = attributes(file);
		if (attributes == null) {
			return;
		}
		if (!candidate.matches(attributes)) {
			Logger.info("The file '" + printable(file.toString()) + "' changed after it was read and stays as a new one.",
				InboxFolderService.class);
			return;
		}
		if (candidate.step() == Step.DELETE) {
			Files.delete(file);
		} else {
			reject(file);
		}
	}

	/**
	 * Adds the file to the application.
	 *
	 * @return Whether the application took or refused the file, <code>false</code> if the file
	 *         changed while it was read.
	 */
	private boolean take(String target, Path file, Candidate candidate) throws IOException {
		String name = file.getFileName().toString();
		long max = Math.min(_files.getConfig().getMaxFileSize(), MAX_ARRAY_SIZE);
		if (candidate.size() > max) {
			refused(file, candidate, "It has " + candidate.size() + " bytes, " + max + " are allowed.");
			return true;
		}

		// Read into memory: what the application keeps must not depend on the file.
		byte[] content = read(file, candidate.size());
		if (!candidate.matches(attributes(file))) {
			return false;
		}
		if (content.length != candidate.size()) {
			throw new IOException("Read " + content.length + " of " + candidate.size() + " bytes.");
		}
		BinaryData data = BinaryDataFactory.createBinaryDataWithName(content, name);
		String refusal = TLContextManager.inPersonContext(root(), () -> add(target, name, data));
		if (refusal != null) {
			refused(file, candidate, refusal);
			return true;
		}
		candidate.next(Step.DELETE);
		Logger.info("Took the file '" + printable(file.toString()) + "'.", InboxFolderService.class);
		return true;
	}

	/**
	 * Adds a file that no user stands behind to the given folder of the file access.
	 *
	 * @return Why the file is refused, <code>null</code> if it was added.
	 */
	private String add(String target, String name, BinaryData data) {
		try {
			_files.addFile(_files.folder(target), name, data, false, I18NConstants.TX_TAKE_FILE__NAME.fill(name));
			return null;
		} catch (Refusal ex) {
			if (!ex.isDecision()) {
				// Perhaps only a failure: better tried again than moved away.
				throw ex;
			}
			// Here, since a message naming an object can only be written in the context of a user.
			return Resources.getSystemInstance().getString(ex.getReason());
		}
	}

	private static void refused(Path file, Candidate candidate, String reason) {
		candidate.next(Step.REJECT);
		Logger.warn("The file '" + printable(file.toString()) + "' was refused: " + reason, InboxFolderService.class);
	}

	private static byte[] read(Path file, long size) throws IOException {
		try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			// One byte more tells that the file has grown.
			return in.readNBytes((int) size + 1);
		}
	}

	/**
	 * Moves the file to the folder of the refused files, with a number if the name is taken there.
	 */
	private static void reject(Path file) throws IOException {
		Path rejected = file.resolveSibling(REJECTED);
		BasicFileAttributes attributes = attributes(rejected);
		if (attributes == null) {
			Files.createDirectory(rejected);
		} else {
			requireFolder(rejected, attributes);
		}
		Path name = file.getFileName();
		for (int number = 2;; number++) {
			try {
				Files.move(file, rejected.resolve(name));
				return;
			} catch (FileAlreadyExistsException ex) {
				name = Path.of(WebDavService.withSuffix(file.getFileName().toString(), String.valueOf(number), true));
			}
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Files and log
	// ---------------------------------------------------------------------------------------------

	/** The attributes of the file or link itself, <code>null</code> if there is none. */
	private static BasicFileAttributes attributes(Path file) throws IOException {
		try {
			return Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		} catch (NoSuchFileException ex) {
			return null;
		}
	}

	private static void requireFolder(Path folder, BasicFileAttributes attributes) throws IOException {
		if (!attributes.isDirectory()) {
			throw new IOException("Not a folder" + (attributes.isSymbolicLink() ? " but a symbolic link" : "") + ": "
				+ folder);
		}
	}

	/** Logs a problem, unless the log has it since it was last {@link #solved(Object) solved}. */
	private void problem(Object key, String message, Throwable ex) {
		if (_problems.add(key)) {
			Logger.error(message, ex, InboxFolderService.class);
		}
	}

	private void solved(Object key) {
		_problems.remove(key);
	}

	/** The given name for the log, where a line break in it must not start a line of its own. */
	private static String printable(String name) {
		return name.replaceAll("\\p{Cntrl}", "?");
	}

	/**
	 * Module of the {@link InboxFolderService}.
	 */
	public static final class Module extends TypedRuntimeModule<InboxFolderService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<InboxFolderService> getImplementation() {
			return InboxFolderService.class;
		}
	}

}
