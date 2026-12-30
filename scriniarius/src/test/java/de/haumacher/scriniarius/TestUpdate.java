/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import org.h2.tools.RunScript;

import junit.framework.TestCase;

import com.top_logic.basic.io.FileUtilities;

import de.haumacher.scriniarius.update.StartedApplication;

/**
 * Updates a database of the oldest version that can be updated to the present one ({@code update/README.md}), refuses an older
 * one, and starts on an empty one.
 */
public class TestUpdate extends TestCase {

	private static final Path FILES = Path.of("src/test/java/de/haumacher/scriniarius/update");

	private static final Path DIRECTORY = Path.of("target/test-update").toAbsolutePath();

	private static final String USER = "user";

	/**
	 * The first start runs the migrations and the upgrade of the model and keeps what is there, the second one has nothing to do. Nobody is asked anything about accounts
	 * and payments in an archive that has none, and nothing is made for them.
	 */
	public void testFromOldestVersion() throws Exception {
		FileUtilities.deleteR(DIRECTORY.toFile());
		Files.createDirectories(DIRECTORY);
		createDatabase("v1.6.0.sql.gz");
		List<String> oldModel = model();

		String content = start("first");
		assertEquals("""
			Outdated: []
			Document: Bill 2025 | Household | 2025-12-01 | Invoice | Example Power | [Flat] | [Electricity] | Customer number 4711 | 312.50 EUR | Text of Bill 2025 | true | filed
			Document: Notice | Company | 2025-06-15 | - | Exampletown | [] | [] |  | - | Text of Notice | true | filed
			Document: Policy | Household | 2024-02-29 | Insurance policy | - | [] | [] |  | - | Text of Policy | true | filed
			Document: Without a kind | Company | 2025-07-01 | - | - | [] | [] |  | - | Text of Without a kind | true | filed
			Dossier: Electricity | Household | Customer number 4711 Example Power
			Area: Archiv
			Area: Company
			Area: Household
			Accounts of Archiv: 0 open, 0 expected, 0 dossiers, 0 invoices
			Accounts of Company: 0 open, 0 expected, 0 dossiers, 0 invoices
			Accounts of Household: 0 open, 0 expected, 0 dossiers, 0 invoices
			New: 0
			""", content);
		List<String> newModel = model();
		assertFalse(oldModel.equals(newModel));

		assertEquals(content, start("second"));
		assertEquals(newModel, model());
	}

	/** A new installation starts on an empty database, and once more on what the first start has made. */
	public void testNewDatabase() throws Exception {
		FileUtilities.deleteR(DIRECTORY.toFile());
		Files.createDirectories(DIRECTORY);

		String content = start("new");
		assertTrue(content, content.contains("Area: "));
		List<String> model = model();

		assertEquals(content, start("again"));
		assertEquals(model, model());
	}

	/** A database that is too old is refused with what to do, and 1.6.0 can still update it: nothing in it has changed. */
	public void testTooOldVersion() throws Exception {
		FileUtilities.deleteR(DIRECTORY.toFile());
		Files.createDirectories(DIRECTORY);
		createDatabase("v1.6.0.sql.gz");
		// What came with 1.5.0.
		try (Connection connection = connect(); Statement statement = connection.createStatement()) {
			assertEquals(1, statement.executeUpdate("DELETE FROM META_ATTRIBUTE WHERE NAME = 'readingProblem'"));
		}
		List<String> oldModel = model();

		File log = DIRECTORY.resolve("refused.log").toFile();
		assertEquals(1, run(log, DIRECTORY.resolve("refused.txt")));
		String problems = problems(log);
		assertTrue(problems, problems.contains("Start Scriniarius 1.6.0 on it once, then this version."));
		assertEquals(oldModel, model());
	}

	private static void createDatabase(String script) throws Exception {
		try (Connection connection = connect();
				Reader reader = new InputStreamReader(new GZIPInputStream(Files.newInputStream(FILES.resolve(script))), StandardCharsets.UTF_8)) {
			RunScript.execute(connection, reader);
		}
	}

	/** The types and attributes, and the versions of the modules. */
	private static List<String> model() throws Exception {
		List<String> result = new ArrayList<>();
		try (Connection connection = connect(); Statement statement = connection.createStatement()) {
			for (String table : List.of("META_ELEMENT", "META_ATTRIBUTE", "TL_PROPERTIES")) {
				try (ResultSet rows = statement.executeQuery("SELECT * FROM " + table)) {
					while (rows.next()) {
						StringBuilder row = new StringBuilder(table);
						for (int column = 1; column <= rows.getMetaData().getColumnCount(); column++) {
							row.append(" | ").append(rows.getString(column));
						}
						result.add(row.toString());
					}
				}
			}
		}
		Collections.sort(result);
		return result;
	}

	private static Connection connect() throws SQLException {
		return DriverManager.getConnection("jdbc:h2:" + DIRECTORY.resolve("h2"), USER, "");
	}

	/** Starts the application and returns what is there afterwards. */
	private static String start(String name) throws Exception {
		File log = DIRECTORY.resolve(name + ".log").toFile();
		Path output = DIRECTORY.resolve(name + ".txt");
		int status = run(log, output);
		assertEquals("The start failed: " + problems(log), 0, status);
		return Files.readString(output);
	}

	/**
	 * Starts the application in a Java VM of its own, since the services of the other tests run in this one, and returns the
	 * status it ends with.
	 */
	private static int run(File log, Path output) throws Exception {
		List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			// A day is stored as the time it begins at: the zone of the computer the database was made on.
			"-Duser.timezone=Europe/Berlin",
			"-Djava.awt.headless=true", "-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"),
			"-cp", System.getProperty("java.class.path"), StartedApplication.class.getName(),
			output.toString(), FILES.resolve("content.tlscript").toAbsolutePath().toString()));
		for (String variable : List.of("STORAGE_PATH%=" + DIRECTORY, "H2_SCHEMA%=" + DIRECTORY.resolve("h2"), "H2_USER%=" + USER, "H2_PASSWD%=")) {
			command.addAll(List.of("-v", "%" + variable));
		}
		ProcessBuilder builder = new ProcessBuilder(command).directory(DIRECTORY.toFile()).redirectErrorStream(true).redirectOutput(log);
		// Neither the settings nor the secrets of whoever runs the test.
		builder.environment().keySet().removeIf(variable -> variable.toLowerCase().startsWith("tl_"));
		builder.environment().put("tl_secrets_dir", DIRECTORY.toString());
		Process process = builder.start();
		try {
			assertTrue("The start takes too long, see " + log, process.waitFor(3, TimeUnit.MINUTES));
		} finally {
			process.destroyForcibly();
		}
		return process.exitValue();
	}

	/** The messages of the exceptions in a log. */
	private static String problems(File log) throws IOException {
		try (Stream<String> lines = Files.lines(log.toPath())) {
			return lines.filter(line -> line.matches("(Caused by: )?[\\w.$]+(Exception|Error|StackTrace): .*")).distinct()
				.collect(Collectors.joining("\n", "\n", "\n" + log));
		}
	}

}
