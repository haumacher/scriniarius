/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.top_logic.basic.Logger;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResKey;

/**
 * Turns office files into PDF files with LibreOffice.
 *
 * <p>
 * Each file gets a run of the program of its own, one at a time, in a directory of its own that is
 * deleted afterwards. The files come from outside:
 * </p>
 *
 * <ul>
 * <li>The program gets a {@link CleanCopy} of the file.</li>
 * <li>Its settings switch off macros, linked content and the network, see
 * {@link #SETTINGS}.</li>
 * <li>It gets none of the environment of the application, which may hold secrets.</li>
 * <li>Its time, its memory and the size of the files it writes are limited.</li>
 * </ul>
 */
public class OfficeConverter {

	/** What the names of the directories begin with. */
	static final String DIRECTORY_PREFIX = "scriniarius-office-";

	/** After what time a directory is a leftover of an application that was killed. */
	private static final long LEFTOVER_MILLIS = TimeUnit.DAYS.toMillis(1);

	/** The memory the program may reserve, in kilobytes. It uses far less, a small file about 250 MB. */
	private static final long MAX_MEMORY_KB = 6L * 1024 * 1024;

	/** How long LibreOffice may take for a file with a single word. */
	private static final long PROBE_MILLIS = TimeUnit.SECONDS.toMillis(60);

	/** How much of what the program prints goes to the log. */
	private static final int MAX_OUTPUT = 2000;

	/**
	 * Sets the limits, which the program and all it starts inherit, and becomes the program. The size
	 * of a file is given in blocks of 512 bytes.
	 */
	private static final String LIMITED = "ulimit -c 0; ulimit -f \"$1\" && ulimit -v \"$2\" && shift 2 && exec \"$@\"";

	private static final String SCRIPTING = "/org.openoffice.Office.Common/Security/Scripting";

	private static final String INTERNET = "/org.openoffice.Inet/Settings";

	/** The settings of LibreOffice: path, name, value. */
	private static final List<String[]> SETTINGS = List.of(
		new String[] { SCRIPTING, "DisableMacrosExecution", "true" },
		new String[] { SCRIPTING, "MacroSecurityLevel", "3" },
		new String[] { SCRIPTING, "BlockUntrustedRefererLinks", "true" },
		// Embedded objects and links to other programs (DDE).
		new String[] { SCRIPTING, "DisableActiveContent", "true" },
		// Update links: never. The numbers differ.
		new String[] { "/org.openoffice.Office.Writer/Content/Update", "Link", "0" },
		new String[] { "/org.openoffice.Office.Calc/Content/Update", "Link", "1" },
		// A proxy nobody can be behind.
		new String[] { INTERNET, "ooInetProxyType", "1" },
		new String[] { INTERNET, "ooInetHTTPProxyName", "127.0.0.1" },
		new String[] { INTERNET, "ooInetHTTPProxyPort", "1" },
		new String[] { INTERNET, "ooInetHTTPSProxyName", "127.0.0.1" },
		new String[] { INTERNET, "ooInetHTTPSProxyPort", "1" },
		new String[] { INTERNET, "ooInetNoProxy", "" });

	private static final ReentrantLock ONE_AT_A_TIME = new ReentrantLock();

	private final String _program;

	private final long _timeLimit;

	private final long _maxResultSize;

	private final Locale _language;

	/**
	 * Creates an {@link OfficeConverter} with the settings of the application.
	 *
	 * @param language
	 *        How to write dates that leave it to the reader.
	 */
	public OfficeConverter(Locale language) {
		this(OfficeConfig.getInstance().getProgram(), OfficeConfig.getInstance().getTimeLimit(),
			OfficeConfig.getInstance().getMaxResultSize(), language);
	}

	/**
	 * Creates an {@link OfficeConverter}, see {@link OfficeConfig}.
	 */
	OfficeConverter(String program, long timeLimit, long maxResultSize, Locale language) {
		_program = program;
		_timeLimit = timeLimit;
		_maxResultSize = maxResultSize;
		_language = language;
	}

	/**
	 * Where the program is, <code>null</code> if it is missing.
	 *
	 * @param name
	 *        See {@link OfficeConfig#getProgram()}.
	 */
	static Path program(String name) {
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

	/**
	 * The given file as PDF.
	 *
	 * <p>
	 * If the program fails, a tiny file of the same kind tells whether the file is to blame or the
	 * server.
	 * </p>
	 *
	 * @throws InterruptedException
	 *         If the thread is interrupted. Nothing of the program is left then, either.
	 */
	public BinaryData toPdf(BinaryData file) throws OfficeFailure, InterruptedException {
		ONE_AT_A_TIME.lockInterruptibly();
		try {
			OfficeType type = OfficeType.of(file);
			if (type == null) {
				throw OfficeFailure.ofFile(I18NConstants.ERROR_DAMAGED, null);
			}
			byte[] pdf;
			try {
				pdf = run(type, _timeLimit, directory -> {
					byte[] content = OfficeType.bytes(file);
					if (type.isPackage() && OfficeType.isProtected(content)) {
						throw OfficeFailure.ofFile(I18NConstants.ERROR_PROTECTED, null);
					}
					Path original = directory.resolve("original");
					Files.write(original, content);
					Path copy = directory.resolve("document." + type.extension());
					CleanCopy.write(original, type, copy);
					Files.delete(original);
					return copy;
				});
			} catch (ProgramFailure failure) {
				Logger.warn("LibreOffice failed with the file '" + printable(file.getName()) + "': "
					+ failure.getMessage(), OfficeConverter.class);
				probe(type);
				throw OfficeFailure.ofFile(failure.reason(), failure);
			}
			return BinaryDataFactory.createBinaryData(pdf, "application/pdf", pdfName(file.getName()));
		} catch (IOException ex) {
			throw OfficeFailure.ofServer(I18NConstants.PROBLEM_FAILS__REASON.fill(String.valueOf(ex.getMessage())), ex);
		} catch (RuntimeException ex) {
			// A file nobody has thought of must not keep the others waiting.
			Logger.error("Converting the file '" + printable(file.getName()) + "' failed.", ex, OfficeConverter.class);
			throw OfficeFailure.ofFile(I18NConstants.ERROR_DAMAGED, ex);
		} finally {
			ONE_AT_A_TIME.unlock();
		}
	}

	private static String printable(String name) {
		return name.replaceAll("\\p{Cntrl}", "?");
	}

	/** The name of the PDF file made of a file with the given name. */
	public static String pdfName(String name) {
		int dot = name.lastIndexOf('.');
		return (dot > 0 ? name.substring(0, dot) : name) + ".pdf";
	}

	/** Fails, if the program cannot convert a file with a single word, either. */
	private void probe(OfficeType type) throws OfficeFailure, IOException, InterruptedException {
		OfficeType tiny = switch (type) {
			case XLSX, ODS -> OfficeType.ODS;
			case PPTX, ODP -> OfficeType.ODP;
			default -> OfficeType.ODT;
		};
		try {
			run(tiny, PROBE_MILLIS, directory -> tinyFile(tiny, directory));
		} catch (ProgramFailure failure) {
			throw OfficeFailure.ofServer(I18NConstants.PROBLEM_FAILS__REASON.fill(failure.getMessage()), failure);
		}
	}

	private static Path tinyFile(OfficeType type, Path directory) throws IOException {
		String text = "<text:p>OK</text:p>";
		String body = switch (type) {
			case ODS -> "<office:spreadsheet><table:table table:name=\"A\"><table:table-row><table:table-cell office:value-type=\"string\">"
				+ text + "</table:table-cell></table:table-row></table:table></office:spreadsheet>";
			case ODP -> "<office:presentation><draw:page draw:name=\"A\"><draw:frame svg:width=\"9cm\" svg:height=\"2cm\"><draw:text-box>"
				+ text + "</draw:text-box></draw:frame></draw:page></office:presentation>";
			default -> "<office:text>" + text + "</office:text>";
		};
		StringBuilder content = new StringBuilder("<office:document-content office:version=\"1.2\"");
		for (String[] namespace : new String[][] { { "office", "office" }, { "text", "text" }, { "table", "table" },
			{ "draw", "drawing" }, { "svg", "svg-compatible" } }) {
			content.append(" xmlns:").append(namespace[0]).append("=\"urn:oasis:names:tc:opendocument:xmlns:")
				.append(namespace[1]).append(":1.0\"");
		}
		content.append("><office:body>").append(body).append("</office:body></office:document-content>");
		String manifest = "<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
			+ "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"" + type.contentType() + "\"/>"
			+ "<manifest:file-entry manifest:full-path=\"content.xml\" manifest:media-type=\"text/xml\"/></manifest:manifest>";

		Path result = directory.resolve("tiny." + type.extension());
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(result))) {
			for (Map.Entry<String, String> part : List.of(Map.entry(OfficeType.MIMETYPE, type.contentType()),
				Map.entry("content.xml", content.toString()), Map.entry("META-INF/manifest.xml", manifest))) {
				zip.putNextEntry(new ZipEntry(part.getKey()));
				zip.write(part.getValue().getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			}
		}
		return result;
	}

	// ---------------------------------------------------------------------------------------------
	// The program
	// ---------------------------------------------------------------------------------------------

	/** Puts the file to convert into the directory. */
	private interface Input {
		Path write(Path directory) throws OfficeFailure, IOException;
	}

	/** The program ran and has no result. */
	private static class ProgramFailure extends Exception {

		private final ResKey _reason;

		ProgramFailure(ResKey reason, String message) {
			super(message);
			_reason = reason;
		}

		/** What the user is told, if the file is to blame. */
		ResKey reason() {
			return _reason;
		}
	}

	private byte[] run(OfficeType type, long timeLimit, Input input)
			throws OfficeFailure, ProgramFailure, IOException, InterruptedException {
		Path program = program(_program);
		if (program == null) {
			throw OfficeFailure.ofServer(I18NConstants.PROBLEM_MISSING, null);
		}
		deleteLeftovers();
		// Readable for the account of the application only.
		Path directory = Files.createTempDirectory(DIRECTORY_PREFIX);
		try {
			Path file = input.write(directory);
			Path settings = Files.createDirectories(directory.resolve("profile/user"));
			Files.writeString(settings.resolve("registrymodifications.xcu"), settings());
			Path result = Files.createDirectory(directory.resolve("result"));
			Files.createDirectory(directory.resolve("tmp"));

			run(command(program, type, directory, result, file), directory, timeLimit);

			Path pdf = result.resolve(pdfName(file.getFileName().toString()));
			if (!Files.isRegularFile(pdf) || Files.size(pdf) == 0) {
				throw new ProgramFailure(I18NConstants.ERROR_DAMAGED, "There is no result. " + printed(directory));
			}
			if (Files.size(pdf) > _maxResultSize) {
				throw OfficeFailure.ofFile(I18NConstants.ERROR_TOO_LARGE, null);
			}
			byte[] content = Files.readAllBytes(pdf);
			if (!OfficeType.startsWith(content, OfficeType.PDF_START)) {
				throw new ProgramFailure(I18NConstants.ERROR_DAMAGED, "The result is no PDF file. " + printed(directory));
			}
			return content;
		} finally {
			FileUtilities.deleteR(directory.toFile());
			if (Files.exists(directory)) {
				Logger.error("The directory '" + directory + "' could not be deleted.", OfficeConverter.class);
			}
		}
	}

	private List<String> command(Path program, OfficeType type, Path directory, Path result, Path file) {
		List<String> command = new ArrayList<>(List.of("/bin/sh", "-c", LIMITED, "sh",
			// One block more tells that the result is too large.
			String.valueOf(_maxResultSize / 512 + 1), String.valueOf(MAX_MEMORY_KB)));
		command.addAll(List.of(program.toString(),
			"-env:UserInstallation=" + directory.resolve("profile").toUri(),
			"--headless", "--norestore", "--nolockcheck",
			"--infilter=" + type.filter(),
			"--convert-to", "pdf",
			"--outdir", result.toString(),
			file.toString()));
		return command;
	}

	private static void run(List<String> command, Path directory, long timeLimit)
			throws ProgramFailure, IOException, InterruptedException {
		ProcessBuilder builder = new ProcessBuilder(command)
			.directory(directory.toFile())
			.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
			.redirectErrorStream(true)
			// A file takes all that is printed, up to the limit.
			.redirectOutput(output(directory).toFile());
		Map<String, String> environment = builder.environment();
		environment.clear();
		environment.put("PATH", "/usr/local/bin:/usr/bin:/bin");
		environment.put("HOME", directory.toString());
		environment.put("TMPDIR", directory.resolve("tmp").toString());
		environment.put("LANG", "C.UTF-8");
		environment.put("SAL_USE_VCLPLUGIN", "svp");

		Process process = builder.start();
		try {
			if (!process.waitFor(timeLimit, TimeUnit.MILLISECONDS)) {
				throw new ProgramFailure(I18NConstants.ERROR_TOO_SLOW__SECONDS.fill(Long.valueOf(timeLimit / 1000)),
					"It took longer than " + timeLimit + " ms. " + printed(directory));
			}
		} finally {
			end(process, directory);
		}
	}

	/**
	 * Ends the program and whatever it has started, also what is no longer its child since the
	 * process in between is gone: everything the directory is named in the arguments of.
	 */
	private static void end(Process process, Path directory) {
		List<ProcessHandle> started = new ArrayList<>(process.descendants().toList());
		started.add(process.toHandle());
		started.forEach(ProcessHandle::destroyForcibly);
		String name = directory.getFileName().toString();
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

	private static Path output(Path directory) {
		return directory.resolve("output");
	}

	private static String printed(Path directory) throws IOException {
		try (InputStream in = Files.newInputStream(output(directory))) {
			return new String(in.readNBytes(MAX_OUTPUT), StandardCharsets.UTF_8).replaceAll("\\s+", " ").strip();
		}
	}

	/** Deletes what an application left that was killed while the program was running. */
	private static void deleteLeftovers() throws IOException {
		long before = System.currentTimeMillis() - LEFTOVER_MILLIS;
		try (DirectoryStream<Path> directories =
			Files.newDirectoryStream(Path.of(System.getProperty("java.io.tmpdir")), DIRECTORY_PREFIX + "*")) {
			for (Path directory : directories) {
				if (Files.isDirectory(directory) && Files.getLastModifiedTime(directory).toMillis() < before) {
					FileUtilities.deleteR(directory.toFile());
				}
			}
		}
	}

	private String settings() {
		StringBuilder result = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
			+ "<oor:items xmlns:oor=\"http://openoffice.org/2001/registry\" xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n");
		for (String[] setting : SETTINGS) {
			setting(result, setting[0], setting[1], setting[2]);
		}
		// How dates are written that leave it to the reader, and the size of a page that states none.
		setting(result, "/org.openoffice.Setup/L10N", "ooSetupSystemLocale", locale());
		return result.append("</oor:items>\n").toString();
	}

	private static void setting(StringBuilder out, String path, String name, String value) {
		out.append("<item oor:path=\"").append(path).append("\"><prop oor:name=\"").append(name)
			.append("\" oor:op=\"fuse\"><value>").append(value).append("</value></prop></item>\n");
	}

	/** The language, with a country where the paper has the size A4. */
	private String locale() {
		return Locale.GERMAN.getLanguage().equals(_language.getLanguage()) ? "de-DE" : "en-GB";
	}

}
