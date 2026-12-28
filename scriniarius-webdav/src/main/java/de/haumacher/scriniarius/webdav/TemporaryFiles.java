package de.haumacher.scriniarius.webdav;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

import com.top_logic.basic.Logger;
import com.top_logic.basic.Settings;
import com.top_logic.knowledge.wrap.person.Person;

import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * The files programs store while they save, each for the account that stored it, and the names
 * whose files such a program has renamed or deleted to put a new one in their place.
 *
 * <p>
 * A file is on the disk only, under a name of its own that says nothing of the one the client gave
 * it. The application is never told of it: what is stored there once stays in its history.
 * </p>
 */
final class TemporaryFiles {

	/** How long a file is held after its last use, and a name is vacant, in milliseconds. */
	static final long HOLD = 60 * 60 * 1000L;

	/** How long after its deletion an object can still get new content, in milliseconds. */
	static final long DELETE_DELAY = 60 * 1000L;

	/** How many bytes are held for an account. */
	static final long QUOTA = 500 * 1024 * 1024L;

	/** How many files are held for an account. */
	static final int MAX_FILES = 1000;

	/** The directory below the temporary one of the application, followed by the number of the process. */
	static final String DIRECTORY = "webdav-";

	/**
	 * A name in a folder, as an account sees it.
	 *
	 * @param folder
	 *        The {@link WebDavService.Node#getKey() key} of the folder.
	 */
	record Place(String account, String folder, String name) {
		// Pure data.
	}

	/** Which object a file is the former content of. */
	record Origin(String object, String extension) {
		// Pure data.
	}

	/** Content on the disk. */
	final class Content implements AutoCloseable {

		private final String _account;

		private final Path _file;

		private long _size;

		/** Whether it belongs to an {@link Entry}. */
		private boolean _held;

		Content(String account, Path file) {
			_account = account;
			_file = file;
		}

		Path file() {
			return _file;
		}

		long size() {
			return _size;
		}

		/** Deletes the content unless it was made a file. */
		@Override
		public void close() {
			if (!_held) {
				discard(this);
			}
		}
	}

	/** A file held for an account. */
	static final class Entry {

		private final Place _place;

		private final Content _content;

		private final Origin _origin;

		private final long _stored;

		private final String _version;

		private long _used;

		Entry(Place place, Content content, Origin origin, long stored, String version) {
			_place = place;
			_content = content;
			_origin = origin;
			_stored = stored;
			_version = version;
			_used = stored;
		}

		Place place() {
			return _place;
		}

		Content content() {
			return _content;
		}

		/** The object the file is a backup of, <code>null</code> if it is none. */
		Origin origin() {
			return _origin;
		}

		/** When the content was stored. */
		long stored() {
			return _stored;
		}

		/** What no other content has. */
		String version() {
			return _version;
		}
	}

	private enum State {
		/** The object is found again under its name if nothing is put in its place. */
		KEEP,

		/** The object is deleted if nothing is put in its place. */
		DELETE,

		/** The object is being deleted. */
		DELETING;
	}

	/**
	 * A name whose object an account has renamed or deleted. What is stored under it next is the new
	 * content of the object.
	 */
	static final class Vacancy {

		private final Place _place;

		private final Person _person;

		private final List<String> _folderPath;

		private final String _object;

		private final String _version;

		private final Map<String, Object> _values;

		private final String _lock;

		private long _since;

		private State _state;

		/**
		 * Creates a {@link Vacancy}.
		 *
		 * @param place
		 *        The name the client used.
		 * @param person
		 *        The account.
		 * @param folderPath
		 *        The path of the folder.
		 * @param object
		 *        The {@link WebDavService.Node#getKey() key} of the object.
		 * @param version
		 *        The version of its content.
		 * @param values
		 *        The values of all its attributes, by which a change shows.
		 * @param lock
		 *        The token of its lock, <code>null</code> without one.
		 * @param delete
		 *        Whether to delete the object if nothing follows.
		 */
		Vacancy(Place place, Person person, List<String> folderPath, String object, String version,
				Map<String, Object> values, String lock, boolean delete) {
			_place = place;
			_person = person;
			_folderPath = folderPath;
			_object = object;
			_version = version;
			_values = values;
			_lock = lock;
			_state = delete ? State.DELETE : State.KEEP;
		}

		String name() {
			return _place.name();
		}

		Person person() {
			return _person;
		}

		List<String> folderPath() {
			return _folderPath;
		}

		String folder() {
			return _place.folder();
		}

		String object() {
			return _object;
		}

		String version() {
			return _version;
		}

		Map<String, Object> values() {
			return _values;
		}

		String lock() {
			return _lock;
		}
	}

	private final LongSupplier _now;

	private final Map<Place, Entry> _entries = new HashMap<>();

	private final List<Vacancy> _vacancies = new ArrayList<>();

	/** The bytes on the disk by account, with those of files still being received. */
	private final Map<String, Long> _used = new HashMap<>();

	TemporaryFiles(LongSupplier now) {
		_now = now;
		clear();
		deleteLeftovers();
	}

	// ---------------------------------------------------------------------------------------------
	// Files
	// ---------------------------------------------------------------------------------------------

	/**
	 * Stores content that is no file yet.
	 *
	 * @param max
	 *        The most bytes to take.
	 * @return The content, <code>null</code> if it is larger.
	 * @throws Refusal
	 *         If the account has no room left.
	 */
	Content receive(String account, InputStream in, long max) throws IOException {
		Content result = new Content(account, Files.createTempFile(directory(), "", ""));
		boolean complete = false;
		try (OutputStream out = Files.newOutputStream(result.file())) {
			byte[] buffer = new byte[64 * 1024];
			int read;
			while ((read = in.read(buffer)) >= 0) {
				if (result._size + read > max) {
					return null;
				}
				reserve(result, read);
				out.write(buffer, 0, read);
			}
			complete = true;
			return result;
		} finally {
			if (!complete) {
				discard(result);
			}
		}
	}

	/** Counts further bytes of a file, or refuses them. */
	synchronized void reserve(Content content, long size) {
		long used = _used.getOrDefault(content._account, Long.valueOf(0)).longValue() + size;
		if (used > QUOTA) {
			expireFiles();
			used = _used.getOrDefault(content._account, Long.valueOf(0)).longValue() + size;
			if (used > QUOTA) {
				throw new Refusal(WebDavServlet.SC_INSUFFICIENT_STORAGE, I18NConstants.ERROR_NO_ROOM);
			}
		}
		_used.put(content._account, Long.valueOf(used));
		content._size += size;
	}

	private synchronized void discard(Content content) {
		_used.computeIfPresent(content._account,
			(account, used) -> used.longValue() <= content._size ? null : Long.valueOf(used.longValue() - content._size));
		try {
			Files.deleteIfExists(content.file());
		} catch (IOException ex) {
			Logger.error("The temporary file '" + content.file() + "' could not be deleted.", ex, TemporaryFiles.class);
		}
	}

	/** Makes the content the file at the given place, instead of the one that is there. */
	synchronized Entry put(Place place, Content content, Origin origin) {
		checkRoom(place);
		content._held = true;
		return add(new Entry(place, content, origin, _now.getAsLong(), UUID.randomUUID().toString()));
	}

	/** Gives a file another place, instead of the file that is there. */
	synchronized Entry move(Entry entry, Place place) {
		_entries.remove(entry.place(), entry);
		Entry moved = new Entry(place, entry.content(), entry.origin(), entry.stored(), entry.version());
		moved._used = _now.getAsLong();
		return add(moved);
	}

	private Entry add(Entry entry) {
		Entry before = _entries.put(entry.place(), entry);
		if (before != null) {
			discard(before.content());
		}
		return entry;
	}

	private void checkRoom(Place place) {
		if (!_entries.containsKey(place)
			&& _entries.keySet().stream().filter(other -> other.account().equals(place.account())).count() >= MAX_FILES) {
			throw new Refusal(WebDavServlet.SC_INSUFFICIENT_STORAGE, I18NConstants.ERROR_TOO_MANY);
		}
	}

	synchronized void remove(Entry entry) {
		if (_entries.remove(entry.place(), entry)) {
			discard(entry.content());
		}
	}

	/** Uses the file at the given place, <code>null</code> if there is none. */
	synchronized Entry use(Place place) {
		Entry entry = _entries.get(place);
		if (entry == null) {
			return null;
		}
		long now = _now.getAsLong();
		if (isOver(entry, now)) {
			remove(entry);
			return null;
		}
		entry._used = now;
		return entry;
	}

	/** The files the account has in a folder. */
	synchronized List<Entry> list(String account, String folder) {
		long now = _now.getAsLong();
		return _entries.values().stream().filter(entry -> entry.place().account().equals(account)
			&& entry.place().folder().equals(folder) && !isOver(entry, now)).toList();
	}

	private static boolean isOver(Entry entry, long now) {
		return now - entry._used >= HOLD;
	}

	private void expireFiles() {
		long now = _now.getAsLong();
		_entries.values().stream().filter(entry -> isOver(entry, now)).toList().forEach(this::remove);
	}

	// ---------------------------------------------------------------------------------------------
	// Vacant names
	// ---------------------------------------------------------------------------------------------

	synchronized void vacate(Vacancy vacancy) {
		vacancy._since = _now.getAsLong();
		_vacancies.add(vacancy);
	}

	/** The vacant names the account has in a folder. */
	synchronized List<Vacancy> vacancies(String account, String folder) {
		long now = _now.getAsLong();
		return _vacancies.stream().filter(vacancy -> vacancy._place.account().equals(account)
			&& vacancy.folder().equals(folder) && !isOver(vacancy, now)).toList();
	}

	synchronized boolean hasVacancies(String account) {
		return _vacancies.stream().anyMatch(vacancy -> vacancy._place.account().equals(account));
	}

	private static boolean isOver(Vacancy vacancy, long now) {
		return vacancy._state == State.KEEP && now - vacancy._since >= HOLD;
	}

	/** Sees to it that the object is not deleted: something is about to take its place. */
	synchronized void keep(Vacancy vacancy) {
		if (vacancy._state == State.DELETE) {
			vacancy._state = State.KEEP;
			vacancy._since = _now.getAsLong();
		}
	}

	/** The names whose objects are to be deleted now. */
	synchronized List<Vacancy> overdue() {
		long now = _now.getAsLong();
		return _vacancies.stream()
			.filter(vacancy -> vacancy._state == State.DELETE && now - vacancy._since >= DELETE_DELAY).toList();
	}

	/** Whether the object is to be deleted still; from now on, nothing can take its place. */
	synchronized boolean startDeletion(Vacancy vacancy) {
		if (vacancy._state != State.DELETE || !_vacancies.contains(vacancy)) {
			return false;
		}
		vacancy._state = State.DELETING;
		return true;
	}

	/** Lets the object of the name be found again, if it is still there. */
	synchronized void forget(Vacancy vacancy) {
		_vacancies.remove(vacancy);
	}

	// ---------------------------------------------------------------------------------------------
	// Cleaning up
	// ---------------------------------------------------------------------------------------------

	/** Removes what was held long enough. */
	synchronized void expire() {
		expireFiles();
		long now = _now.getAsLong();
		_vacancies.removeIf(vacancy -> isOver(vacancy, now));
	}

	/** Removes everything. The objects of vacant names stay. */
	synchronized void clear() {
		_entries.clear();
		_vacancies.clear();
		_used.clear();
		delete(path());
	}

	private static Path path() {
		return Settings.getInstance().getTempDir().toPath().resolve(DIRECTORY + ProcessHandle.current().pid());
	}

	/** The directory of the files, readable for the account of the application only. */
	private static Path directory() throws IOException {
		Path result = path();
		if (!Files.isDirectory(result)) {
			// Something may clean up the temporary directory while the application runs.
			Files.createDirectories(result);
			if (Files.getFileStore(result).supportsFileAttributeView("posix")) {
				Files.setPosixFilePermissions(result, PosixFilePermissions.fromString("rwx------"));
			}
		}
		return result;
	}

	/**
	 * Deletes what applications left that were killed: the engine gives each start a temporary
	 * directory of its own beside the others, unless one is configured.
	 */
	private static void deleteLeftovers() {
		Path own = Settings.getInstance().getTempDir().toPath();
		List<Path> places = new ArrayList<>(List.of(own));
		try (DirectoryStream<Path> others = Files.newDirectoryStream(own.toAbsolutePath().getParent(), "tl-temp*")) {
			others.forEach(places::add);
		} catch (IOException | DirectoryIteratorException ex) {
			Logger.warn("Temporary files of former runs cannot be looked for.", ex, TemporaryFiles.class);
		}
		for (Path place : places) {
			if (!Files.isDirectory(place, LinkOption.NOFOLLOW_LINKS)) {
				continue;
			}
			try (DirectoryStream<Path> directories = Files.newDirectoryStream(place, DIRECTORY + "*")) {
				for (Path directory : directories) {
					if (isLeftover(directory.getFileName().toString().substring(DIRECTORY.length()))) {
						delete(directory);
					}
				}
			} catch (IOException | DirectoryIteratorException ex) {
				// The one of another user, or it is gone by now.
			}
		}
	}

	/** Deletes a directory of files. A link is left alone: it could lead anywhere. */
	private static void delete(Path directory) {
		if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
			for (Path file : files) {
				Files.deleteIfExists(file);
			}
			Files.deleteIfExists(directory);
		} catch (IOException | DirectoryIteratorException ex) {
			Logger.warn("The temporary files in '" + directory + "' could not be deleted.", ex, TemporaryFiles.class);
		}
	}

	private static boolean isLeftover(String process) {
		return process.matches("[0-9]{1,18}") && ProcessHandle.of(Long.parseLong(process)).isEmpty();
	}

}
