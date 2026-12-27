/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.text;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import com.top_logic.basic.Logger;
import com.top_logic.basic.util.ResKey;

import de.haumacher.scriniarius.program.ProgramDirectory;

/**
 * Recognizes the text of a picture with Tesseract, a program of the server.
 *
 * <p>
 * The program gets a picture the application has drawn itself, in a {@link ProgramDirectory}.
 * </p>
 */
public final class Tesseract {

	/** What the names of the directories begin with. */
	static final String DIRECTORY_PREFIX = "scriniarius-text-";

	/** What a language or script may be called: nothing the program could take for an option or a path. */
	private static final Pattern NAME = Pattern.compile("(script/)?[A-Za-z][A-Za-z0-9_]*");

	/** The data that tells which way up a page is. */
	private static final String ORIENTATION = "osd";

	/** The memory the program may reserve, in kilobytes. */
	private static final long MAX_MEMORY_KB = 4L * 1024 * 1024;

	/** The most bytes of the text of a page. */
	private static final long MAX_TEXT = 4L * 1024 * 1024;

	/** How long the program may take for an empty picture or for listing its languages. */
	private static final long PROBE_MILLIS = TimeUnit.SECONDS.toMillis(60);

	private static final int DPI = 200;

	private final String _program;

	private final String _dataDirectory;

	private final List<String> _languages;

	/**
	 * Creates a {@link Tesseract}.
	 *
	 * @param program
	 *        See {@link ProgramDirectory#program(String)}.
	 * @param dataDirectory
	 *        Where the data of the languages is, empty for the place the program knows.
	 * @param languages
	 *        The names of the languages and scripts, separated by <code>+</code>, commas or spaces.
	 */
	public Tesseract(String program, String dataDirectory, String languages) {
		_program = program;
		_dataDirectory = dataDirectory;
		_languages = Arrays.stream(languages.split("[+,\\s]+")).filter(name -> !name.isEmpty()).distinct().toList();
	}

	/** Whether the server has the program. */
	public boolean isInstalled() {
		return ProgramDirectory.program(_program) != null;
	}

	/** Why no text can be recognized, <code>null</code> if it can. */
	public ResKey problem() throws InterruptedException {
		if (!isInstalled()) {
			return I18NConstants.PROBLEM_MISSING;
		}
		if (_languages.isEmpty()) {
			return I18NConstants.PROBLEM_NO_LANGUAGE;
		}
		try (ProgramDirectory work = new ProgramDirectory(DIRECTORY_PREFIX)) {
			OptionalInt end = run(work, List.of("--list-langs"), PROBE_MILLIS);
			List<String> installed = work.lines().stream().map(String::strip).toList();
			if (end.isEmpty() || end.getAsInt() != 0) {
				Logger.warn("Tesseract does not list its languages. " + work.printed(), Tesseract.class);
				return I18NConstants.PROBLEM_FAILING;
			}
			List<String> needed = new ArrayList<>(_languages);
			needed.add(ORIENTATION);
			String missing = needed.stream().filter(name -> !NAME.matcher(name).matches() || !installed.contains(name))
				.collect(Collectors.joining(", "));
			return missing.isEmpty() ? null : I18NConstants.PROBLEM_LANGUAGE__NAMES.fill(missing);
		} catch (IOException ex) {
			Logger.warn("Tesseract cannot be run.", ex, Tesseract.class);
			return I18NConstants.PROBLEM_FAILING;
		}
	}

	/** Whether the program copes with an empty picture. If so, a picture it fails with is to blame. */
	public boolean works() throws InterruptedException {
		try {
			recognize(new BufferedImage(DPI, DPI, BufferedImage.TYPE_BYTE_GRAY), DPI, PROBE_MILLIS);
			return true;
		} catch (IOException ex) {
			Logger.warn("Tesseract does not work.", ex, Tesseract.class);
			return false;
		}
	}

	/**
	 * The text of a picture, empty if there is none. Call it only without a {@link #problem()}.
	 *
	 * @param dpi
	 *        The resolution of the picture.
	 * @param timeLimit
	 *        How long the program may take, in milliseconds.
	 * @throws IOException
	 *         If the program fails, or takes longer.
	 */
	public String recognize(BufferedImage picture, float dpi, long timeLimit) throws IOException, InterruptedException {
		try (ProgramDirectory work = new ProgramDirectory(DIRECTORY_PREFIX)) {
			Path file = work.path().resolve("page.png");
			ImageIO.write(picture, "png", file.toFile());
			Path result = work.path().resolve("result");
			OptionalInt end = run(work, List.of(file.toString(), result.toString(), "-l", String.join("+", _languages),
				// Turns the page upright, and finds the columns.
				"--psm", "1",
				"--dpi", String.valueOf(Math.max(70, Math.round(dpi)))), timeLimit);
			if (end.isEmpty()) {
				throw new IOException("Tesseract took longer than " + timeLimit + " ms.");
			}
			Path text = work.path().resolve("result.txt");
			if (end.getAsInt() != 0 || !Files.isRegularFile(text) || Files.size(text) > MAX_TEXT) {
				throw new IOException("Tesseract has ended with " + end.getAsInt() + ". " + work.printed());
			}
			return new String(Files.readAllBytes(text), StandardCharsets.UTF_8);
		}
	}

	private OptionalInt run(ProgramDirectory work, List<String> arguments, long timeLimit)
			throws IOException, InterruptedException {
		Path program = ProgramDirectory.program(_program);
		if (program == null) {
			throw new IOException("There is no program '" + _program + "'.");
		}
		List<String> command = new ArrayList<>();
		command.add(program.toString());
		command.addAll(arguments);
		if (!_dataDirectory.isEmpty()) {
			command.add("--tessdata-dir");
			command.add(_dataDirectory);
		}
		// More threads take more time in total, and hardly less for a page.
		return work.run(command, Map.of("OMP_THREAD_LIMIT", "1"), MAX_TEXT, MAX_MEMORY_KB, timeLimit);
	}

}
