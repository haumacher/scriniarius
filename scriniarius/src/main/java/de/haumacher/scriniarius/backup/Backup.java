/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.backup;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;

import com.top_logic.basic.Logger;
import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.H2DataSourceProxy;
import com.top_logic.basic.sql.H2Helper;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.util.error.TopLogicException;

/**
 * Writes archives with a consistent copy of the H2 database and further files into a directory, and
 * keeps the newest of them.
 *
 * <p>
 * An archive is a compressed tar file, since that keeps the owners and rights of the files, and every
 * Debian can unpack it. It is written in a directory of its own that only the owner may enter, and moved
 * to its name once it is complete: a file with the name of an archive is a complete one.
 * </p>
 */
final class Backup {

	/** The begin of the name of each archive. The upgrades of the Debian package name theirs differently. */
	private static final String PREFIX = "scriniarius-";

	private static final String SUFFIX = ".tar.gz";

	/** The begin of the names of the directories the archives are written in. */
	private static final String WORK_PREFIX = ".scriniarius-backup-";

	private static final Pattern WORK_NAME = Pattern.compile(Pattern.quote(WORK_PREFIX) + "\\d+");

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

	private static final Pattern NAME =
		Pattern.compile(Pattern.quote(PREFIX) + ".+-(\\d{8}-\\d{6})" + Pattern.quote(SUFFIX));

	/** The isolation level SNAPSHOT of H2 (<code>org.h2.engine.Constants</code>), which JDBC does not know. */
	private static final int H2_SNAPSHOT = 6;

	/** Creates the copy of the database, and is not left in it. */
	private static final String LOADING_USER = "BACKUP_LOADING";

	/** The rights of the file of the database in the archive: those H2 gives to it under Tomcat. */
	private static final int DATABASE_MODE = 0640;

	private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rw-------");

	/**
	 * A file or directory that belongs into the archive.
	 *
	 * @param name
	 *        Its name in the archive.
	 * @param optional
	 *        Whether it may be missing.
	 */
	record Part(String name, Path path, boolean optional) {
		// Pure data.
	}

	private final Path _directory;

	private final String _version;

	private final int _keep;

	private final ConnectionPool _pool;

	private final List<Part> _parts;

	private final BooleanSupplier _shouldStop;

	/**
	 * Creates a {@link Backup}.
	 *
	 * @param directory
	 *        Where the archives are, created when it is missing.
	 * @param version
	 *        The version of the application, which becomes part of the names.
	 * @param keep
	 *        How many archives stay, at least one.
	 * @param pool
	 *        The connections to the database.
	 * @param parts
	 *        What an archive contains besides the database.
	 * @param shouldStop
	 *        Whether to give up.
	 */
	Backup(Path directory, String version, int keep, ConnectionPool pool, List<Part> parts, BooleanSupplier shouldStop) {
		_directory = directory;
		_version = version.replaceAll("[^A-Za-z0-9.+~-]", "_");
		_keep = keep;
		_pool = pool;
		_parts = parts;
		_shouldStop = shouldStop;
	}

	/**
	 * Writes an archive.
	 *
	 * @return The archive, <code>null</code> if the backup was told to stop.
	 * @throws TopLogicException
	 *         If the database is no H2 database, or a part is missing or cannot be read. As after
	 *         every failure, nothing is left of the archive, and the older ones are still there.
	 */
	Path write() throws IOException, SQLException {
		if (!(_pool.getSQLDialect() instanceof H2Helper)) {
			throw new TopLogicException(I18NConstants.ERROR_NOT_H2__DATABASE.fill(product()));
		}

		Files.createDirectories(_directory);
		deleteLeftOvers();

		// Only the owner may enter it, whatever rights H2 gives to its file.
		Path work = Files.createTempDirectory(_directory, WORK_PREFIX);
		Path archive;
		try {
			Path database = copyDatabase(work);
			Path content = work.resolve("archive");
			write(content, database);
			force(content);
			checkStop();

			archive = unusedName();
			Files.move(content, archive, StandardCopyOption.ATOMIC_MOVE);
		} catch (StopException ex) {
			return null;
		} finally {
			deleteWork(work);
		}
		force(_directory);
		return archive;
	}

	private String product() throws SQLException {
		PooledConnection connection = _pool.borrowReadConnection();
		try {
			return connection.getMetaData().getDatabaseProductName();
		} finally {
			_pool.releaseReadConnection(connection);
		}
	}

	/**
	 * Writes a copy of the database, a file with the same name, users and passwords.
	 *
	 * <p>
	 * The copy is made anew from a script. The statement <code>BACKUP TO</code> of H2 would be simpler, but
	 * it copies the file as it was stored last, and this may contain a part of a transaction while the
	 * application is writing. The script reads all tables as they were when it started.
	 * </p>
	 */
	private Path copyDatabase(Path work) throws IOException, SQLException {
		Path script = work.resolve("script.sql.gz");
		String name = writeScript(script);
		checkStop();

		try (Connection connection = createDatabase(work.resolve(name))) {
			execute(connection, "RUNSCRIPT FROM ? COMPRESSION GZIP CHARSET 'UTF-8'", script.toString());
			// The users of the database came with the script.
			execute(connection, "DROP USER " + LOADING_USER);
			execute(connection, "SHUTDOWN COMPACT");
		}
		Files.delete(script);
		return work.resolve(name + ".mv.db");
	}

	private static Connection createDatabase(Path path) throws SQLException {
		Properties config = new Properties();
		config.setProperty(H2DataSourceProxy.URL_OPTION, "jdbc:h2:" + path.toAbsolutePath());
		config.setProperty("user", LOADING_USER);
		config.setProperty("password", "");
		try {
			// Not from the DriverManager, which does not know the drivers of a web application in Tomcat.
			return new H2DataSourceProxy(config).getConnection();
		} catch (ConfigurationException ex) {
			throw new SQLException(ex);
		}
	}

	/** Writes the content of the database at this moment, and returns the name of the database. */
	private String writeScript(Path script) throws SQLException {
		PooledConnection connection = _pool.borrowReadConnection();
		try {
			String name = databaseName(connection);
			// The connections of the pool do not let their isolation level be changed.
			Connection h2 = connection.unwrap(Connection.class);
			int isolation = h2.getTransactionIsolation();
			h2.setTransactionIsolation(H2_SNAPSHOT);
			try {
				execute(h2, "SCRIPT TO ? COMPRESSION GZIP CHARSET 'UTF-8'", script.toString());
			} finally {
				h2.rollback();
				h2.setTransactionIsolation(isolation);
			}
			return name;
		} finally {
			_pool.releaseReadConnection(connection);
		}
	}

	private static String databaseName(Connection connection) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("SELECT DATABASE_PATH()");
				ResultSet result = statement.executeQuery()) {
			result.next();
			String path = result.getString(1);
			if (path == null) {
				throw new TopLogicException(I18NConstants.ERROR_IN_MEMORY);
			}
			return Path.of(path).getFileName().toString();
		}
	}

	private static void execute(Connection connection, String sql, String... arguments) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(sql)) {
			for (int n = 0; n < arguments.length; n++) {
				statement.setString(n + 1, arguments[n]);
			}
			statement.execute();
		}
	}

	private void write(Path archive, Path database) throws IOException {
		Files.createFile(archive, PosixFilePermissions.asFileAttribute(OWNER_ONLY));
		try (TarArchiveOutputStream tar = new TarArchiveOutputStream(
			new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(archive))), "UTF-8")) {
			tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
			tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX);
			tar.setAddPaxHeadersForNonAsciiNames(true);

			addDatabase(tar, database);
			for (Part part : _parts) {
				checkStop();
				add(tar, part);
			}
		}
	}

	private void addDatabase(TarArchiveOutputStream tar, Path database) throws IOException {
		TarArchiveEntry entry = entry(database.getFileName().toString(), database);
		entry.setMode(DATABASE_MODE);
		entry.setSize(Files.size(database));
		tar.putArchiveEntry(entry);
		try (InputStream in = Files.newInputStream(database)) {
			byte[] buffer = new byte[1 << 16];
			for (int length; (length = in.read(buffer)) >= 0;) {
				checkStop();
				tar.write(buffer, 0, length);
			}
		}
		tar.closeArchiveEntry();
	}

	private void add(TarArchiveOutputStream tar, Part part) throws IOException {
		for (Content file : read(part)) {
			tar.putArchiveEntry(file.entry());
			tar.write(file.data());
			tar.closeArchiveEntry();
		}
	}

	/** The files and directories of the part. They are small, and may be replaced by others at any time. */
	private static List<Content> read(Part part) {
		Path root = part.path();
		if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) {
			if (part.optional()) {
				return List.of();
			}
			throw new TopLogicException(I18NConstants.ERROR_PART_MISSING__NAME_PATH.fill(part.name(), root.toString()));
		}
		List<Content> result = new ArrayList<>();
		try (Stream<Path> files = Files.walk(root, FileVisitOption.FOLLOW_LINKS)) {
			for (Path file : (Iterable<Path>) files::iterator) {
				String below = root.relativize(file).toString();
				String name = below.isEmpty() ? part.name() : part.name() + "/" + below;
				try {
					if (Files.isDirectory(file)) {
						result.add(new Content(entry(name + "/", file), new byte[0]));
					} else {
						TarArchiveEntry entry = entry(name, file);
						byte[] data = Files.readAllBytes(file);
						entry.setSize(data.length);
						result.add(new Content(entry, data));
					}
				} catch (NoSuchFileException ex) {
					if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
						// A link that leads nowhere.
						throw ex;
					}
					// Deleted since the directory was read, as the temporary file of a secret being saved.
				}
			}
		} catch (UncheckedIOException ex) {
			throw unreadable(part, ex.getCause());
		} catch (IOException ex) {
			throw unreadable(part, ex);
		}
		return result;
	}

	private static TopLogicException unreadable(Part part, IOException ex) {
		return new TopLogicException(
			I18NConstants.ERROR_PART_UNREADABLE__NAME_REASON.fill(part.name(), ex.toString()), ex);
	}

	/** An entry with the owner, the rights and the time of the given file. */
	private static TarArchiveEntry entry(String name, Path file) throws IOException {
		PosixFileAttributes attributes = Files.readAttributes(file, PosixFileAttributes.class);
		TarArchiveEntry result = new TarArchiveEntry(name);
		result.setUserName(attributes.owner().getName());
		result.setGroupName(attributes.group().getName());
		result.setLastModifiedTime(attributes.lastModifiedTime());
		int mode = 0;
		for (PosixFilePermission permission : attributes.permissions()) {
			// The constants are in the order of the bits, the highest first.
			mode |= 0400 >> permission.ordinal();
		}
		result.setMode(mode);
		return result;
	}

	/** The name of an archive of this moment, or of the first one after it that has none. */
	private Path unusedName() {
		LocalDateTime time = LocalDateTime.now();
		while (true) {
			Path result = _directory.resolve(PREFIX + _version + "-" + TIME.format(time) + SUFFIX);
			if (Files.notExists(result, LinkOption.NOFOLLOW_LINKS)) {
				return result;
			}
			time = time.plusSeconds(1);
		}
	}

	/**
	 * Deletes the oldest archives, those that are too many.
	 *
	 * @param latest
	 *        The one just {@link #write() written}. It stays in any case, even if the clock was put back.
	 */
	void deleteOld(Path latest) throws IOException {
		List<Path> archives = new ArrayList<>();
		try (Stream<Path> files = Files.list(_directory)) {
			files.filter(file -> time(file) != null && !file.equals(latest)
				&& Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).forEach(archives::add);
		} catch (UncheckedIOException ex) {
			throw ex.getCause();
		}
		archives.sort(Comparator.comparing(Backup::time).reversed());
		for (Path old : archives.subList(Math.min(_keep - 1, archives.size()), archives.size())) {
			Files.delete(old);
			Logger.info("Deleted the old backup " + old + ".", Backup.class);
		}
	}

	/** The time in the name of an archive, <code>null</code> for any other file. */
	private static String time(Path file) {
		Matcher matcher = NAME.matcher(file.getFileName().toString());
		return matcher.matches() ? matcher.group(1) : null;
	}

	/** Deletes what a run has left that ended with the process. */
	private void deleteLeftOvers() throws IOException {
		List<Path> leftOvers;
		try (Stream<Path> files = Files.list(_directory)) {
			leftOvers = files.filter(file -> WORK_NAME.matcher(file.getFileName().toString()).matches()
				&& Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)).toList();
		} catch (UncheckedIOException ex) {
			throw ex.getCause();
		}
		for (Path leftOver : leftOvers) {
			Logger.info("Deleting " + leftOver + ", left by a backup that was cut off.", Backup.class);
			deleteWork(leftOver);
		}
	}

	private static void deleteWork(Path work) {
		try {
			try (Stream<Path> files = Files.list(work)) {
				for (Path file : files.toList()) {
					Files.delete(file);
				}
			}
			Files.delete(work);
		} catch (IOException | UncheckedIOException ex) {
			// Tried again by the next run.
			Logger.warn("Cannot delete the working directory " + work + " of a backup.", ex, Backup.class);
		}
	}

	/** Makes sure that the content of the file or directory is on the disk. */
	private static void force(Path file) throws IOException {
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			channel.force(true);
		}
	}

	private void checkStop() throws StopException {
		if (_shouldStop.getAsBoolean()) {
			throw new StopException();
		}
	}

	private record Content(TarArchiveEntry entry, byte[] data) {
		// Pure data.
	}

	/** The backup was told to stop. */
	private static final class StopException extends IOException {
		// Nothing to add.
	}
}
