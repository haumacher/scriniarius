/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.program;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;

import com.top_logic.basic.Logger;
import com.top_logic.basic.io.FileUtilities;

/**
 * A directory in which a program of the server works on a file that comes from outside.
 *
 * <p>
 * It is made for this one purpose, can be read by the account of the application only, and is deleted
 * when it is closed. The program gets none of the environment of the application, which may hold
 * secrets, and its time, its memory and the size of the files it writes are limited.
 * </p>
 */
public final class ProgramDirectory implements AutoCloseable {

	/** After what time a directory is a leftover of an application that was killed. */
	private static final long LEFTOVER_MILLIS = TimeUnit.DAYS.toMillis(1);

	/** How much of what the program prints is read. */
	private static final int MAX_OUTPUT = 64 * 1024;

	/** How much of it goes to the log. */
	private static final int MAX_PRINTED = 2000;

	/**
	 * Sets the limits, which the program and all it starts inherit, and becomes the program. The size
	 * of a file is given in blocks of 512 bytes.
	 */
	private static final String LIMITED = "ulimit -c 0; ulimit -f \"$1\" && ulimit -v \"$2\" && shift 2 && exec \"$@\"";

	private final Path _path;

	/**
	 * Creates a {@link ProgramDirectory}, and deletes those with the same prefix that an application
	 * left that was killed while the program was running.
	 *
	 * @param prefix
	 *        What the name of the directory begins with.
	 */
	public ProgramDirectory(String prefix) throws IOException {
		deleteLeftovers(prefix);
		// Readable for the account of the application only.
		_path = Files.createTempDirectory(prefix);
		Files.createDirectory(temporary());
	}

	/**
	 * Where a program is, <code>null</code> if it is missing.
	 *
	 * @param name
	 *        A name looked up in the search path of the server, or an absolute path.
	 */
	public static Path program(String name) {
		if (name.indexOf('/') >= 0) {
			Path program = Path.of(name);
			return Files.isExecutable(program) ? program : null;
		}
		String path = System.getenv("PATH");
		for (String directory : (path == null ? "/usr/bin" : path).split(File.pathSeparator)) {
			Path program = Path.of(directory, name);
			if (Files.isRegularFile(program) && Files.isExecutable(program)) {
				return program;
			}
		}
		return null;
	}

	/** Where the directory is. */
	public Path path() {
		return _path;
	}

	/** The directory for the temporary files of the program. */
	private Path temporary() {
		return _path.resolve("tmp");
	}

	/** What the program has printed goes to a file, up to the limit. */
	private Path output() {
		return _path.resolve("output");
	}

	/**
	 * Runs a program in the directory. When it returns, nothing the program has started is left.
	 *
	 * @param command
	 *        The program and its arguments.
	 * @param environment
	 *        Its environment, in addition to what every program gets.
	 * @param maxFileSize
	 *        How many bytes a file may have that the program writes. A larger one has at least one byte
	 *        more.
	 * @param maxMemory
	 *        The memory the program may reserve, in kilobytes.
	 * @param timeLimit
	 *        After how many milliseconds the program is ended.
	 * @return With what the program has ended; nothing, if it took too long.
	 * @throws InterruptedException
	 *         If the thread is interrupted, or its programs are ended ({@link ProgramThread#endPrograms()}).
	 */
	public OptionalInt run(List<String> command, Map<String, String> environment, long maxFileSize, long maxMemory,
			long timeLimit) throws IOException, InterruptedException {
		List<String> limited = new ArrayList<>(List.of("/bin/sh", "-c", LIMITED, "sh",
			// One block more tells that the result is too large.
			String.valueOf(maxFileSize / 512 + 1), String.valueOf(maxMemory)));
		limited.addAll(command);
		ProcessBuilder builder = new ProcessBuilder(limited)
			.directory(_path.toFile())
			.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
			.redirectErrorStream(true)
			.redirectOutput(output().toFile());
		Map<String, String> variables = builder.environment();
		variables.clear();
		variables.put("PATH", "/usr/local/bin:/usr/bin:/bin");
		variables.put("HOME", _path.toString());
		variables.put("TMPDIR", temporary().toString());
		variables.put("LANG", "C.UTF-8");
		variables.putAll(environment);

		ProgramThread.check();
		Process process = builder.start();
		try {
			ProgramThread.waitsFor(process);
			boolean done = process.waitFor(timeLimit, TimeUnit.MILLISECONDS);
			ProgramThread.check();
			return done ? OptionalInt.of(process.exitValue()) : OptionalInt.empty();
		} finally {
			ProgramThread.waitsFor(null);
			end(process);
		}
	}

	/**
	 * Ends the program and whatever it has started, also what is no longer its child since the
	 * process in between is gone: everything the directory is named in the arguments of.
	 */
	private void end(Process process) {
		List<ProcessHandle> started = new ArrayList<>(process.descendants().toList());
		started.add(process.toHandle());
		started.forEach(ProcessHandle::destroyForcibly);
		String name = _path.getFileName().toString();
		boolean interrupted = false;
		for (int attempt = 0; attempt < 100; attempt++) {
			List<ProcessHandle> left = ProcessHandle.allProcesses()
				.filter(handle -> handle.info().commandLine().filter(line -> line.contains(name)).isPresent()).toList();
			if (left.isEmpty() && !process.isAlive()) {
				break;
			}
			left.forEach(ProcessHandle::destroyForcibly);
			try {
				Thread.sleep(20);
			} catch (InterruptedException ex) {
				interrupted = true;
			}
		}
		if (interrupted) {
			Thread.currentThread().interrupt();
		}
	}

	/** The lines the last program has printed. */
	public List<String> lines() throws IOException {
		return beginning(MAX_OUTPUT).lines().toList();
	}

	/** What the last program has printed, as a single line for the log. */
	public String printed() throws IOException {
		return beginning(MAX_PRINTED).replaceAll("\\s+", " ").strip();
	}

	private String beginning(int size) throws IOException {
		try (InputStream in = Files.newInputStream(output())) {
			return new String(in.readNBytes(size), StandardCharsets.UTF_8);
		}
	}

	private static void deleteLeftovers(String prefix) throws IOException {
		long before = System.currentTimeMillis() - LEFTOVER_MILLIS;
		try (DirectoryStream<Path> directories =
			Files.newDirectoryStream(Path.of(System.getProperty("java.io.tmpdir")), prefix + "*")) {
			for (Path directory : directories) {
				if (Files.isDirectory(directory) && Files.getLastModifiedTime(directory).toMillis() < before) {
					FileUtilities.deleteR(directory.toFile());
				}
			}
		}
	}

	@Override
	public void close() {
		FileUtilities.deleteR(_path.toFile());
		if (Files.exists(_path)) {
			Logger.error("The directory '" + _path + "' could not be deleted.", ProgramDirectory.class);
		}
	}

}
