/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.text;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import junit.framework.Test;
import junit.framework.TestSuite;

import test.com.top_logic.PersonManagerSetup;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;

import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.util.Resources;

/**
 * {@link Tesseract}: the program itself with scans, and programs that stand for it.
 */
public class TestTesseract extends BasicTestCase {

	private static final long LIMIT = 60_000;

	private Path _directory;

	private List<Path> _before;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_directory = Files.createTempDirectory("test-tesseract");
		_before = TextSamples.directories();
	}

	@Override
	protected void tearDown() throws Exception {
		FileUtilities.deleteR(_directory.toFile());
		assertEquals("Nothing is left.", _before, TextSamples.directories());
		super.tearDown();
	}

	/** German with umlauts. */
	public void testGerman() throws Exception {
		if (TextSamples.tesseract("TestTesseract.testGerman")) {
			String text = recognize(TextSamples.scan(TextSamples.GERMAN));
			assertParts(text, "Müller", "Prüfung", "erhöhen", "März", "Gebühr", "Kündigungsfrist", "Größere", "Hauptstraße");
		}
	}

	/** French, with the same setting. */
	public void testFrench() throws Exception {
		if (TextSamples.tesseract("TestTesseract.testFrench")) {
			String text = recognize(TextSamples.scan(TextSamples.FRENCH));
			assertParts(text, "réception", "règlement", "février", "pénalité", "échéance", "reçu", "français", "bientôt");
		}
	}

	/** A page that lies upside down. */
	public void testUpsideDown() throws Exception {
		if (TextSamples.tesseract("TestTesseract.testUpsideDown")) {
			String text = recognize(TextSamples.turned(TextSamples.scan(TextSamples.GERMAN)));
			assertParts(text, "Müller", "Kündigungsfrist", "Hauptstraße");
		}
	}

	/** A page without text has none, which is no failure. */
	public void testEmptyPage() throws Exception {
		if (TextSamples.tesseract("TestTesseract.testEmptyPage")) {
			assertEquals("", recognize(new BufferedImage(1654, 2339, BufferedImage.TYPE_BYTE_GRAY)).strip());
			assertTrue(new Tesseract("tesseract", TextSamples.dataDirectory(), "Latin").works());
		}
	}

	/** Every language has to be there, and the data that tells which way up a page is. */
	public void testMissingLanguage() throws Exception {
		String program = TextSamples.program(_directory, List.of("Latin", "osd", "script/Greek"), "true").toString();
		assertNull(problem(program, "Latin"));
		assertNull(problem(program, "script/Greek+Latin"));
		assertNull(problem(program, " Latin, script/Greek "));
		assertEquals("Tesseract does not have the data for: Cyrillic. No text is recognized in scans until it is installed or the languages are set differently.",
			problem(program, "Latin+Cyrillic"));
		assertParts(problem(program, "Greek+Cyrillic"), "Greek, Cyrillic");
		assertParts(problem(program, " "), "No language is set");

		program = TextSamples.program(_directory, List.of("Latin"), "true").toString();
		assertParts(problem(program, "Latin"), "osd");

		assertParts(problem("/not/there/tesseract", "Latin"), "not installed");
		assertParts(problem(TextSamples.program(_directory, List.of("Latin", "osd\nexit 1"), "true").toString(), "Latin"),
			"does not work");
	}

	/** The setting is neither an option nor a path for the program, even if the program knew it. */
	public void testNameOfLanguage() throws Exception {
		for (String name : List.of("--psm", "-l", "../../etc/passwd", "/etc/passwd", "a.b", "script/../x")) {
			String program = TextSamples.program(_directory, List.of("Latin", "osd", name), "true").toString();
			assertParts(problem(program, name), name);
		}
	}

	/** How the program is called, and that it learns nothing of the environment of the application. */
	public void testCall() throws Exception {
		String program = TextSamples.program(_directory, "{ echo \"$arguments\"; env | cut -d= -f1 | sort; } > \"$text\"").toString();
		String text = new Tesseract(program, "/data", "Latin+Greek").recognize(new BufferedImage(10, 10, BufferedImage.TYPE_BYTE_GRAY),
			200, LIMIT);
		assertParts(text, "/page.png ", "/result -l Latin+Greek --psm 1 --dpi 200 --tessdata-dir /data\n");
		assertEquals(List.of("HOME", "LANG", "OMP_THREAD_LIMIT", "PATH", "TMPDIR"),
			text.lines().skip(1).filter(name -> !List.of("PWD", "_", "OLDPWD", "SHLVL").contains(name)).toList());
	}

	/** The program fails, hangs, writes nothing or too much. */
	public void testFailures() throws Exception {
		assertFails("has ended with 3. Out of luck", "echo Out of luck; exit 3", LIMIT);
		assertFails("has ended with 0", "true", LIMIT);
		assertFails("took longer", "sleep 100", 200);
		assertFails("has ended", "head -c 20000000 /dev/zero > \"$text\"", LIMIT);
	}

	private void assertFails(String message, String script, long timeLimit) throws Exception {
		Tesseract tesseract = new Tesseract(TextSamples.program(_directory, script).toString(), "", "Latin");
		try {
			tesseract.recognize(new BufferedImage(10, 10, BufferedImage.TYPE_BYTE_GRAY), 200, timeLimit);
		} catch (IOException ex) {
			assertParts(ex.getMessage(), message);
			return;
		}
		fail("Failure expected: " + message);
	}

	private static String recognize(BufferedImage page) throws Exception {
		return new Tesseract("tesseract", TextSamples.dataDirectory(), "Latin").recognize(page, 200, LIMIT);
	}

	private static String problem(String program, String languages) throws InterruptedException {
		ResKey problem = new Tesseract(program, "", languages).problem();
		return problem == null ? null : Resources.getInstance(Locale.ENGLISH).getString(problem);
	}

	private static void assertParts(String text, String... parts) {
		for (String part : parts) {
			assertTrue(part + " in: " + text, text.contains(part));
		}
	}

	/** The texts of the messages. */
	public static Test suite() {
		return PersonManagerSetup.createPersonManagerSetup(
			ServiceTestSetup.createSetup(new TestSuite(TestTesseract.class), ResourcesModule.Module.INSTANCE));
	}

}
