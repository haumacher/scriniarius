/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.backup;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import junit.framework.Test;
import junit.framework.TestSuite;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

import test.com.top_logic.PersonManagerSetup;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;

import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.config.TypedConfiguration;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.character.CharacterContents;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.sql.AbstractConnectionPool;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.DBHelper;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.sched.Scheduler;
import com.top_logic.util.sched.task.TaskState;
import com.top_logic.util.sched.task.result.TaskResult;
import com.top_logic.util.sched.task.result.TaskResult.ResultType;

import de.haumacher.scriniarius.backup.Backup.Part;

/**
 * Test for {@link Backup} and {@link BackupTask}, with a H2 database in a file as the application of the
 * package has one.
 */
public class TestBackup extends BasicTestCase {

	private static final String PASSWORD = "invented-password";

	private static final String NAME = "scriniarius-1\\.2\\.3-\\d{8}-\\d{6}\\.tar\\.gz";

	private Path _data;

	private Path _backups;

	private AbstractConnectionPool _pool;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_data = Files.createTempDirectory("test-backup");
		_backups = _data.resolve("var/backup");
		write("secrets/h2_passwd", PASSWORD);
		write("secrets/tl_example_api_key", "invented-key");
		Files.createDirectory(_data.resolve("autoconf"));
		write("etc/context.xml", "<Context/>");
		_pool = pool(_data.resolve("h2"));
		execute("CREATE TABLE LEFT_SIDE(ID INT, TEXT VARCHAR)", "CREATE TABLE RIGHT_SIDE(ID INT)");
	}

	@Override
	protected void tearDown() throws Exception {
		_pool.close();
		FileUtilities.deleteR(_data.toFile());
		super.tearDown();
	}

	/** An archive has everything, and only its owner can read it. */
	public void testComplete() throws Exception {
		write("autoconf/Example.config.xml", "<application/>");
		write("sftp/host-key", "invented");
		Files.setPosixFilePermissions(_data.resolve("sftp/host-key"), PosixFilePermissions.fromString("rw-------"));

		Path archive = backup(7).write();

		assertTrue(archive.toString(), archive.getFileName().toString().matches(NAME));
		assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(archive)));
		assertEquals("No work files.", List.of(archive.getFileName().toString()), names());

		Map<String, String> content = content(archive);
		assertEquals(List.of("autoconf/", "autoconf/Example.config.xml", "context.xml", "h2.mv.db", "secrets/",
			"secrets/h2_passwd", "secrets/tl_example_api_key", "sftp/", "sftp/host-key"), List.copyOf(content.keySet()));
		assertEquals(PASSWORD, content.get("secrets/h2_passwd"));
		assertEquals("<Context/>", content.get("context.xml"));
		assertEquals("The rights are kept.", 0600, entries(archive).get("sftp/host-key").getMode() & 0777);
		assertEquals(Files.getOwner(archive).getName(), entries(archive).get("sftp/host-key").getUserName());
	}

	/** In Tomcat, the driver in the application is not registered with the {@link DriverManager}. */
	public void testDriverNotRegistered() throws Exception {
		List<Driver> drivers = DriverManager.drivers().filter(driver -> driver instanceof org.h2.Driver).toList();
		assertFalse(drivers.isEmpty());
		for (Driver driver : drivers) {
			DriverManager.deregisterDriver(driver);
		}
		try {
			assertNotNull(backup(7).write());
		} finally {
			for (Driver driver : drivers) {
				DriverManager.registerDriver(driver);
			}
		}
	}

	/** What an installation need not have: a SFTP server, settings of the UI, a password of the database. */
	public void testOptionalParts() throws Exception {
		Files.delete(_data.resolve("secrets/h2_passwd"));

		assertEquals(List.of("autoconf/", "context.xml", "h2.mv.db", "secrets/", "secrets/tl_example_api_key"),
			List.copyOf(content(backup(7).write()).keySet()));
	}

	/**
	 * The database opens with the password of the same archive and is consistent, though it was written to
	 * all the time.
	 */
	public void testDatabaseOpens() throws Exception {
		AtomicBoolean stop = new AtomicBoolean();
		AtomicReference<Exception> failure = new AtomicReference<>();
		Thread writer = new Thread(() -> {
			try (Connection connection = connect(_data.resolve("h2"), PASSWORD);
					Statement statement = connection.createStatement()) {
				connection.setAutoCommit(false);
				for (int id = 0; !stop.get(); id++) {
					statement.execute("INSERT INTO LEFT_SIDE VALUES(" + id + ", REPEAT('text', 500))");
					statement.execute("INSERT INTO RIGHT_SIDE VALUES(" + id + ")");
					connection.commit();
					// The database grows with every copy made meanwhile.
					LockSupport.parkNanos(200_000);
				}
			} catch (SQLException ex) {
				failure.set(ex);
			}
		});
		writer.start();
		List<Path> archives = new ArrayList<>();
		try {
			while (count("RIGHT_SIDE") < 1000 && writer.isAlive()) {
				Thread.sleep(10);
			}
			for (int n = 0; n < 10; n++) {
				archives.add(backup(20).write());
			}
		} finally {
			stop.set(true);
			writer.join();
		}
		assertNull(failure.get());

		int before = 999;
		for (Path archive : archives) {
			Path restored = Files.createDirectory(_data.resolve("restored-" + archive.getFileName()));
			extract(archive, restored);
			try {
				connect(restored.resolve("h2"), "wrong").close();
				fail("Opened with a wrong password.");
			} catch (SQLException ex) {
				// Expected.
			}
			try (Connection connection = connect(restored.resolve("h2"),
				Files.readString(restored.resolve("secrets/h2_passwd")));
					Statement statement = connection.createStatement();
					ResultSet result = statement.executeQuery("SELECT (SELECT COUNT(*) FROM LEFT_SIDE),"
						+ " (SELECT COUNT(*) FROM RIGHT_SIDE), (SELECT SUM(LENGTH(TEXT)) FROM LEFT_SIDE)")) {
				result.next();
				int rows = result.getInt(1);
				assertEquals("Both sides of a transaction.", rows, result.getInt(2));
				assertEquals(2000L * rows, result.getLong(3));
				assertTrue(rows + " rows after " + before, rows > before);
				before = rows;
				assertEquals("The user the copy was created with is not left.", List.of("TOPLOGIC"), users(connection));
			}
		}
	}

	/**
	 * Files and long texts in the database are the same in the copy, also in a backup of a restored database.
	 */
	public void testLargeValuesTwice() throws Exception {
		execute("CREATE TABLE FILES(ID INT PRIMARY KEY, CONTENT BLOB, TEXT CLOB)",
			"INSERT INTO FILES SELECT X, SECURE_RAND(200000), REPEAT('Gr\u00f6\u00dfe; ''\u20ac''\n', 20000) || X FROM SYSTEM_RANGE(1, 5)",
			"INSERT INTO FILES VALUES(6, NULL, ''), (7, X'', NULL)");
		List<String> original = files(_data.resolve("h2"), PASSWORD);
		assertEquals(7, original.size());

		Path first = Files.createDirectory(_data.resolve("first"));
		extract(backup(7).write(), first);
		assertEquals(original, files(first.resolve("h2"), PASSWORD));

		AbstractConnectionPool pool = pool(first.resolve("h2"));
		Path second = Files.createDirectory(_data.resolve("second"));
		try {
			extract(new Backup(_backups, "1.2.3", 7, pool, parts(), () -> false).write(), second);
		} finally {
			pool.close();
		}
		assertEquals(original, files(second.resolve("h2"), PASSWORD));
	}

	private static List<String> files(Path database, String password) throws SQLException {
		List<String> result = new ArrayList<>();
		try (Connection connection = connect(database, password);
				Statement statement = connection.createStatement();
				ResultSet files = statement.executeQuery("SELECT ID, LENGTH(CONTENT), HASH('SHA-256', CONTENT),"
					+ " LENGTH(TEXT), HASH('SHA-256', TEXT) FROM FILES ORDER BY ID")) {
			while (files.next()) {
				result.add(files.getInt(1) + " " + files.getString(2) + " " + files.getString(3) + " "
					+ files.getString(4) + " " + files.getString(5));
			}
		}
		return result;
	}

	/** The eighth backup removes the oldest one, and nothing else in the directory. */
	public void testOldestIsDeleted() throws Exception {
		List<String> older = older();
		List<String> others = List.of("h2-1.6.0-20200101-000000.mv.db.gz", "scriniarius-1.2.3-20200101-000000.tar.gz.part",
			"scriniarius-1.2.3-20200101.tar.gz", "my-scriniarius-1.2.3-20200101-000000.tar.gz", "notes.txt");
		for (String other : others) {
			write("var/backup/" + other, "");
		}
		// The time in the name counts, not that of the file.
		Files.setLastModifiedTime(_backups.resolve(older.get(0)), FileTime.fromMillis(
			System.currentTimeMillis() + 1000));

		Backup backup = backup(7);
		Path archive = backup.write();
		assertTrue("Only a complete one removes another.", names().containsAll(older));
		backup.deleteOld(archive);

		List<String> expected = new ArrayList<>(older.subList(1, 7));
		expected.add(archive.getFileName().toString());
		expected.addAll(others);
		assertEquals(expected.stream().sorted().toList(), names());
	}

	/** With a clock that was put back, the new backup is not taken for the oldest. */
	public void testNewestStays() throws Exception {
		write("var/backup/scriniarius-1.2.3-29990101-000000.tar.gz", "");
		Backup backup = backup(1);
		Path archive = backup.write();
		backup.deleteOld(archive);
		assertEquals(List.of(archive.getFileName().toString()), names());
	}

	/** Two backups of the same second do not replace each other. */
	public void testNamesDiffer() throws Exception {
		assertFalse(backup(7).write().equals(backup(7).write()));
		assertEquals(2, names().size());
	}

	/** A failure leaves the older backups alone, and nothing of its own. */
	public void testFailure() throws Exception {
		List<String> older = older();

		Path context = _data.resolve("etc/context.xml");
		Files.delete(context);
		assertFails(I18NConstants.ERROR_PART_MISSING__NAME_PATH, backup(7));
		assertEquals(Set.copyOf(older), Set.copyOf(names()));
		write("etc/context.xml", "<Context/>");

		Files.createSymbolicLink(_data.resolve("secrets/linked"), Path.of("nowhere"));
		assertFails(I18NConstants.ERROR_PART_UNREADABLE__NAME_REASON, backup(7));
		assertEquals(Set.copyOf(older), Set.copyOf(names()));
		Files.delete(_data.resolve("secrets/linked"));

		Path secret = _data.resolve("secrets/tl_example_api_key");
		Files.setPosixFilePermissions(secret, Set.of());
		if (!Files.isReadable(secret)) {
			// Not as root, who can read everything.
			assertFails(I18NConstants.ERROR_PART_UNREADABLE__NAME_REASON, backup(7));
			assertEquals(Set.copyOf(older), Set.copyOf(names()));
		}
	}

	/** Another database is refused with a message that names it. */
	public void testOtherDatabase() throws Exception {
		DBHelper dialect = context().getInstance(parse("<sql-dialect class='com.top_logic.basic.sql.PostgreSQLHelper'/>",
			"sql-dialect", DBHelper.Config.class));
		_backups = _data.resolve("unused");
		DatabaseMetaData data = stub(DatabaseMetaData.class, Map.of("getDatabaseProductName", "PostgreSQL"));
		PooledConnection connection = stub(PooledConnection.class, Map.of("getMetaData", data));
		ConnectionPool pool =
			stub(ConnectionPool.class, Map.of("getSQLDialect", dialect, "borrowReadConnection", connection));
		assertFails(I18NConstants.ERROR_NOT_H2__DATABASE, new Backup(_backups, "1.2.3", 7, pool, parts(), () -> false));
		assertFalse(Files.exists(_backups));
	}

	/** What a run has left that was cut off with the process is deleted by the next one. */
	public void testLeftOvers() throws Exception {
		write("var/backup/.scriniarius-backup-123/archive", "unfinished");
		write("var/backup/.scriniarius-backup-123/script.sql.gz", "unfinished");
		write("var/backup/.scriniarius-backup-mine/file", "of somebody else");

		Path archive = backup(7).write();

		assertEquals(List.of(".scriniarius-backup-mine", archive.getFileName().toString()), names());
	}

	/** A backup that is told to stop leaves nothing. */
	public void testStop() throws Exception {
		List<String> older = older();
		assertNull(new Backup(_backups, "1.2.3", 7, _pool, parts(), () -> true).write());
		assertEquals(Set.copyOf(older), Set.copyOf(names()));
	}

	/** The scheduler runs the task and records the archive with its size, or why there is none. */
	public void testTask() throws Exception {
		ModuleUtil.INSTANCE.startApplicationServices(List.of(Scheduler.Module.INSTANCE));
		try {
			TaskResult written = run(new BackupTask<BackupTask.Config<?>>(context(), config("BackupOfTest")) {
				@Override
				protected ConnectionPool pool() {
					return _pool;
				}
			});
			assertEquals(ResultType.SUCCESS, written.getResultType());
			List<String> names = names();
			assertEquals(1, names.size());
			String message = Resources.getInstance().getString(written.getMessage());
			assertTrue(message, message.contains(names.get(0)) && message.contains("KB"));

			// The database of the tests is in memory, H2 cannot back it up.
			TaskResult failed = run(new BackupTask<>(context(), config("FailingBackupOfTest")));
			assertEquals(ResultType.FAILURE, failed.getResultType());
			assertEquals(I18NConstants.ERROR_BACKUP_FAILED__REASON, failed.getMessage().plain());
			String reason = Resources.getInstance().getString(I18NConstants.ERROR_IN_MEMORY);
			message = Resources.getInstance().getString(failed.getMessage());
			assertTrue(message, message.contains(reason));
			assertEquals(names, names());
		} finally {
			ModuleUtil.INSTANCE.setApplicationServices(null);
		}
	}

	private TaskResult run(BackupTask<?> task) throws InterruptedException {
		Scheduler scheduler = Scheduler.getSchedulerInstance();
		scheduler.addTask(task);
		try {
			long end = System.currentTimeMillis() + 60_000;
			// The thread of the scheduler may be the one that gives the task its log.
			while (task.getLog() == null) {
				assertTrue("The task has a log.", System.currentTimeMillis() < end);
				Thread.sleep(20);
			}
			scheduler.startTask(task);
			while (true) {
				HistoryUtils.updateSessionRevision();
				TaskResult result = task.getLog().getCurrentResult();
				if (result != null && task.getLog().getState() == TaskState.INACTIVE) {
					return result;
				}
				assertTrue("The task has ended.", System.currentTimeMillis() < end);
				Thread.sleep(20);
			}
		} finally {
			scheduler.removeTask(task);
		}
	}

	private static InstantiationContext context() {
		return SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY;
	}

	private BackupTask.Config<?> config(String name) throws Exception {
		return parse("""
			<task class="de.haumacher.scriniarius.backup.BackupTask" name="%s" directory="%s">
				<parts>
					<part name="secrets" path="%s"/>
				</parts>
				<schedules>
					<daily time-of-day="01:30"/>
				</schedules>
			</task>""".formatted(name, _backups, _data.resolve("secrets")), "task", BackupTask.Config.class);
	}

	// ---------------------------------------------------------------------------------------------
	// Helpers
	// ---------------------------------------------------------------------------------------------

	private Backup backup(int keep) {
		return new Backup(_backups, "1.2.3", keep, _pool, parts(), () -> false);
	}

	private List<Part> parts() {
		return List.of(
			new Part("secrets", _data.resolve("secrets"), false),
			new Part("autoconf", _data.resolve("autoconf"), false),
			new Part("sftp", _data.resolve("sftp"), true),
			new Part("context.xml", _data.resolve("etc/context.xml"), false));
	}

	/** Creates seven backups of former days, the oldest first. The versions are in the other order. */
	private List<String> older() throws IOException {
		List<String> result = new ArrayList<>();
		for (int n = 1; n <= 7; n++) {
			String name = "scriniarius-1.2.%d-2026010%d-013000.tar.gz".formatted(7 - n, n);
			write("var/backup/" + name, "");
			result.add(name);
		}
		return result;
	}

	private static void assertFails(Object expected, Backup backup) throws IOException, SQLException {
		try {
			backup.write();
		} catch (TopLogicException ex) {
			assertEquals(expected, ex.getErrorKey().plain());
			return;
		}
		fail("Expected " + expected);
	}

	/** An object whose methods answer with the given values. */
	private static <T> T stub(Class<T> type, Map<String, Object> answers) {
		return type.cast(Proxy.newProxyInstance(TestBackup.class.getClassLoader(), new Class<?>[] { type },
			(proxy, method, arguments) -> answers.get(method.getName())));
	}

	private void write(String path, String content) throws IOException {
		Path file = _data.resolve(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}

	private List<String> names() throws IOException {
		try (Stream<Path> files = Files.list(_backups)) {
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		}
	}

	private static Map<String, TarArchiveEntry> entries(Path archive) throws IOException {
		Map<String, TarArchiveEntry> result = new TreeMap<>();
		try (TarArchiveInputStream tar = open(archive)) {
			for (TarArchiveEntry entry; (entry = tar.getNextEntry()) != null;) {
				result.put(entry.getName(), entry);
			}
		}
		return result;
	}

	/** The files of an archive with their content. */
	private static Map<String, String> content(Path archive) throws IOException {
		Map<String, String> result = new TreeMap<>();
		try (TarArchiveInputStream tar = open(archive)) {
			for (TarArchiveEntry entry; (entry = tar.getNextEntry()) != null;) {
				assertNull("Twice in the archive.",
					result.put(entry.getName(), new String(tar.readAllBytes(), StandardCharsets.ISO_8859_1)));
			}
		}
		return result;
	}

	private static void extract(Path archive, Path directory) throws IOException {
		try (TarArchiveInputStream tar = open(archive)) {
			for (TarArchiveEntry entry; (entry = tar.getNextEntry()) != null;) {
				Path file = directory.resolve(entry.getName());
				if (entry.isDirectory()) {
					Files.createDirectories(file);
				} else {
					try (OutputStream out = Files.newOutputStream(file)) {
						tar.transferTo(out);
					}
				}
			}
		}
	}

	private static TarArchiveInputStream open(Path archive) throws IOException {
		return new TarArchiveInputStream(new GZIPInputStream(Files.newInputStream(archive)));
	}

	private void execute(String... statements) throws SQLException {
		try (Connection connection = connect(_data.resolve("h2"), PASSWORD);
				Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		}
	}

	private int count(String table) throws SQLException {
		try (Connection connection = connect(_data.resolve("h2"), PASSWORD);
				Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
			result.next();
			return result.getInt(1);
		}
	}

	private static List<String> users(Connection connection) throws SQLException {
		List<String> result = new ArrayList<>();
		try (Statement statement = connection.createStatement();
				ResultSet users = statement.executeQuery("SELECT USER_NAME FROM INFORMATION_SCHEMA.USERS")) {
			while (users.next()) {
				result.add(users.getString(1));
			}
		}
		return result;
	}

	private static Connection connect(Path database, String password) throws SQLException {
		return DriverManager.getConnection(url(database), "toplogic", password);
	}

	/** As the pool opens it: all connections to an open database must have the same settings. */
	private static String url(Path database) {
		return "jdbc:h2:" + database + ";DB_CLOSE_ON_EXIT=FALSE;QUERY_CACHE_SIZE=0";
	}

	/** The pool of the package (db-h2.config.xml) for the given database, which it creates. */
	private static AbstractConnectionPool pool(Path database) throws Exception {
		return context().getInstance(parse("""
			<pool name="backup-test">
				<sql-dialect class="com.top_logic.basic.sql.H2Helper"/>
				<data-source>
					<driver-class>com.top_logic.basic.sql.H2DataSourceProxy</driver-class>
					<options>
						<option name="url" value="%s"/>
						<option name="user" value="toplogic"/>
						<option name="password" value="%s"/>
					</options>
				</data-source>
			</pool>""".formatted(url(database), PASSWORD), "pool", AbstractConnectionPool.Config.class));
	}

	private static <T> T parse(String xml, String tag, Class<T> type) throws Exception {
		return TypedConfiguration.parse(tag, type, CharacterContents.newContent(xml));
	}

	/** The tests with the scheduler and what it needs. */
	public static Test suite() {
		return PersonManagerSetup.createPersonManagerSetup(
			ServiceTestSetup.createSetup(new TestSuite(TestBackup.class), Scheduler.Module.INSTANCE));
	}
}
