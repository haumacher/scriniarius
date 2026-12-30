/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.function.BooleanSupplier;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.message.PdfContent;
import com.top_logic.ai.core.message.UserMessage;
import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.filing.ReadingService;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Office and text files as documents: adding, converting, reading, finding and replacing them.
 *
 * <p>
 * A small program stands for LibreOffice, except where the test says so.
 * </p>
 */
public class TestOfficeFiles extends BasicTestCase {

	private static final String PDF = "application/pdf";

	private static final long LIMIT = 60_000;

	private Person _user;

	private Path _directory;

	private List<Path> _before;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.stopReading();
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		resume();
		_user = FilingFixture.account("office-test-user");
		HistoryUtils.updateSessionRevision();
		_directory = Files.createTempDirectory("test-office-files");
		_before = OfficeSamples.directories();
		program(OfficeSamples.program(_directory, FilingFixture.pdf("Converted")));
		configure(ReadingService.Config.RETRY_INTERVAL, 300);
		ScriptedProvider.install((request, turn) -> Reply.text(answer(request)));
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.stopReading();
		OfficeSamples.configureDefault();
		var property = config().descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL);
		config().reset(property);
		resume();
		FileUtilities.deleteR(_directory.toFile());
		assertEquals("Nothing is left of the conversions.", _before, OfficeSamples.directories());
		super.tearDown();
	}

	/**
	 * Every type is converted by LibreOffice itself, read, found by a word of its content, and kept
	 * unchanged. The type the sender states does not matter.
	 */
	public void testEveryType() throws Exception {
		if (!OfficeSamples.libreOffice("TestOfficeFiles.testEveryType")) {
			return;
		}
		OfficeSamples.configureDefault();
		FilingFixture.startReading();
		int n = 0;
		for (String extension : OfficeSamples.EXTENSIONS) {
			String word = "Zebra" + "abcdefg".charAt(n++) + "x";
			byte[] content = OfficeSamples.file(extension, word);
			TLObject document = add(OfficeSamples.sent(content, "letter." + extension));
			awaitState(document, "unmatched");

			assertEquals(PDF, eval("d -> binaryContentType($d.get(`scriniarius:Document#file`))", document));
			assertTrue(OfficeSamples.text(file(document)).contains(word));
			assertTrue(extension, Arrays.equals(content, bytes(original(document))));
			FilingFixture.awaitIndex();
			assertEquals(extension, List.of(document),
				eval("word -> scriniariusSearch(scriniariusAreas().firstElement(), $word, 10).toList()", word));
			String name = (String) FilingFixture.eval(_user, "d -> scriniariusOriginalName($d)", document);
			assertTrue(name, name.endsWith("." + extension));
			assertTrue(((String) FilingFixture.eval(_user, "d -> scriniariusDownloadName($d)", document)).endsWith(".pdf"));
		}
	}

	/** Adding waits for nothing; the original is there at once, with its real type. */
	public void testAddedBeforeConversion() throws Exception {
		TLObject document = add(OfficeSamples.sent(OfficeSamples.file("docx", "Zebra"), "letter.docx"));

		assertEquals("pending", state(document));
		assertNull(file(document));
		assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", original(document).getContentType());
	}

	/** The original recognizes a file added twice, before and after the conversion and after its pages were edited. */
	public void testSameFileTwice() throws Exception {
		BinaryData sent = OfficeSamples.sent(OfficeSamples.file("docx", "Zebra"), "letter.docx");
		TLObject document = add(sent);
		assertKnown(document, sent);

		FilingFixture.startReading();
		awaitState(document, "unmatched");
		assertKnown(document, sent);

		change("""
			d -> scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesOriginal(1), 1, "turn"))""", document);
		assertKnown(document, sent);
		assertTrue(Arrays.equals(bytes(sent), bytes(original(document))));
		assertEquals(1, count());

		// Another area has a document of its own.
		TLObject other = FilingFixture.area("Other");
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "area -> file -> scriniariusAddFile($area, null, 'x', $file, true)", other, sent);
		HistoryUtils.updateSessionRevision();
		assertEquals(2, count());
	}

	/** A document from before the office files, which has no original, is recognized and replaced as ever. */
	public void testFormerDocument() throws Exception {
		BinaryData pdf = BinaryDataFactory.createBinaryData(FilingFixture.pdf("Old"), PDF, "old.pdf");
		TLObject document = add(pdf);
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", document);
		assertNull(original(document));
		assertKnown(document, pdf);

		replace(document, BinaryDataFactory.createBinaryData(FilingFixture.pdf("New"), PDF, "old.pdf"));
		assertEquals("Not read again.", "unmatched", state(document));
		assertTrue(OfficeSamples.text(file(document)).contains("New"));
		assertNull(original(document));
	}

	/** A file with a password and a damaged one keep their documents, which have failed with the reason. */
	public void testUnusableFiles() throws Exception {
		byte[] whole = OfficeSamples.file("xlsx", "Zebra");
		byte[] locked = OfficeSamples.withPassword(whole);
		TLObject document = add(OfficeSamples.sent(locked, "locked.xlsx"));
		TLObject damaged = add(OfficeSamples.sent(Arrays.copyOf(whole, whole.length / 2), "damaged.xlsx"));
		TLObject good = add(OfficeSamples.sent(OfficeSamples.file("odt", "Good"), "good.odt"));
		FilingFixture.startReading();
		awaitState(good, "unmatched");

		assertEquals("failed", state(document));
		assertTrue(message(document), message(document).contains("Passwort"));
		assertTrue(Arrays.equals(locked, bytes(original(document))));
		assertNull(file(document));
		assertEquals("failed", state(damaged));
		assertTrue(message(damaged), message(damaged).contains("beschädigt"));
		assertNull(problem());

		// A file manager shows the original.
		assertEquals(List.of("good.pdf", "damaged.xlsx", "locked.xlsx").stream().sorted().toList(),
			names().stream().map(name -> name.replaceFirst("^[0-9-]+ ", "").replace("Read by the model", "good")).sorted().toList());
	}

	/** A file that takes too long has failed. */
	public void testTimeLimit() throws Exception {
		OfficeSamples.configure(OfficeSamples.program(_directory,
			"case \"$name\" in tiny*) echo %PDF-1.4 > \"$pdf\";; *) sleep 100;; esac").toString(), 1000);
		TLObject document = add(OfficeSamples.sent(OfficeSamples.file("odt", "Slow"), "slow.odt"));
		FilingFixture.startReading();
		awaitState(document, "failed");

		assertTrue(message(document), message(document).contains("länger als 1 Sekunden"));
	}

	/** Without LibreOffice, these files are taken as well and wait for it, with the reason. */
	public void testNoLibreOffice() throws Exception {
		OfficeSamples.configure("/not/there/soffice", LIMIT);
		List<TLObject> documents = new ArrayList<>();
		for (String extension : OfficeSamples.EXTENSIONS) {
			documents.add(add(OfficeSamples.sent(OfficeSamples.file(extension, "Zebra"), "a." + extension)));
		}
		FilingFixture.startReading();
		await("The problem is known.", () -> problem() != null);
		assertTrue(problem(), problem().contains("LibreOffice"));
		for (TLObject document : documents) {
			assertEquals(Boolean.TRUE, eval("d -> scriniariusIsQueued($d)", document));
			assertNull(file(document));
		}

		program(OfficeSamples.program(_directory, FilingFixture.pdf("Converted")));
		for (TLObject document : documents) {
			awaitState(document, "unmatched");
			assertNotNull(file(document));
		}
	}

	/** If LibreOffice gets lost, the office files wait and keep their place, and the others are read. */
	public void testLibreOfficeGetsLost() throws Exception {
		TLObject office = add(OfficeSamples.sent(OfficeSamples.file("odt", "Zebra"), "letter.odt"));
		TLObject pdf = add(BinaryDataFactory.createBinaryData(FilingFixture.pdf("PDF"), PDF, "a.pdf"));
		OfficeSamples.configure("/not/there/soffice", LIMIT);
		FilingFixture.startReading();
		awaitState(pdf, "unmatched");
		await("The problem is known.", () -> problem() != null);

		assertTrue(problem(), problem().contains("LibreOffice"));
		assertEquals("pending", state(office));
		assertEquals(problem(), eval("scriniariusReadingStatus()['conversionProblem']"));

		program(OfficeSamples.program(_directory, FilingFixture.pdf("Converted")));
		awaitState(office, "unmatched");
		assertNull(problem());
	}

	/** Once nobody waits for LibreOffice, the problem is forgotten; a person can have it tried at once. */
	public void testEndOfTheProblem() throws Exception {
		configure(ReadingService.Config.RETRY_INTERVAL, 60_000);
		TLObject first = add(OfficeSamples.sent(OfficeSamples.file("odt", "First"), "first.odt"));
		OfficeSamples.configure(OfficeSamples.program(_directory, "exit 1").toString(), LIMIT);
		FilingFixture.startReading();
		await("The problem is known.", () -> problem() != null && "pending".equals(state(first)));
		change("d -> $d.delete()", first);
		await("Nobody waits.", () -> problem() == null);

		TLObject second = add(OfficeSamples.sent(OfficeSamples.file("odt", "Second"), "second.odt"));
		await("The problem is known.", () -> problem() != null);
		program(OfficeSamples.program(_directory, FilingFixture.pdf("Converted")));
		Thread.sleep(300);
		assertEquals("pending", state(second));
		change("`scriniarius#ROOT`.set(`scriniarius:Archive#conversionProblem`, null)");
		awaitState(second, "unmatched");
	}

	/** What is no office file is never converted, a ZIP file with an office name as well; the lock files are refused. */
	public void testOtherTypes() throws Exception {
		OfficeSamples.configure("/not/there/soffice", LIMIT);
		FilingFixture.startReading();
		for (BinaryData file : List.of(
			OfficeSamples.sent(OfficeSamples.zipOf("a.txt", "A"), "a.docx"),
			OfficeSamples.sent(OfficeSamples.zipOf("b.txt", "B"), "a.zip"),
			OfficeSamples.sent(OfficeSamples.bytes("a;b"), "a.csv"))) {
			TLObject document = add(file);
			assertEquals("unmatched", state(document));
			assertNull(original(document));
		}
		assertNull(problem());

		for (String name : List.of("~$letter.docx", ".~lock.letter.odt#")) {
			assertRefused(FilingFixture.refused(name), OfficeSamples.sent(OfficeSamples.file("docx", "Zebra"), name));
		}
		assertEquals(3, count());
	}

	/** Through the file manager: an office file is replaced by another one, by a PDF file, and that by an office file. */
	public void testReplaceInFileManager() throws Exception {
		byte[] first = OfficeSamples.file("docx", "First");
		TLObject document = add(OfficeSamples.sent(first, "letter.docx"));
		FilingFixture.startReading();
		awaitState(document, "unmatched");
		assertTrue(OfficeSamples.text(file(document)).contains("Converted"));

		OfficeSamples.program(_directory, FilingFixture.pdf("Again"));
		byte[] second = OfficeSamples.file("odt", "Second");
		// The file manager shows the PDF file and names the new content like it.
		replace(document, BinaryDataFactory.createBinaryData(second, PDF, "letter.pdf"));
		await("It is converted and read again.", () -> "unmatched".equals(state(document)) && file(document) != null);
		assertTrue(OfficeSamples.text(file(document)).contains("Again"));
		assertTrue(Arrays.equals(second, bytes(original(document))));
		assertEquals("letter.odt", original(document).getName());
		assertKnown(document, OfficeSamples.sent(second, "x.odt"));

		BinaryData pdf = BinaryDataFactory.createBinaryData(FilingFixture.pdf("Third"), PDF, "letter.pdf");
		replace(document, pdf);
		assertNull(original(document));
		assertTrue(OfficeSamples.text(file(document)).contains("Third"));
		assertKnown(document, pdf);

		// The former files are unknown again.
		FilingFixture.stopReading();
		add(OfficeSamples.sent(first, "letter.docx"));
		add(OfficeSamples.sent(second, "letter.odt"));
		assertEquals(3, count());

		replace(document, OfficeSamples.sent(OfficeSamples.file("xlsx", "Fourth"), "letter.xlsx"));
		assertEquals("pending", state(document));
		assertNull(file(document));
		assertNotNull(original(document));
	}

	/** A failed document gets a PDF file: it is read, since nothing is known of it yet. */
	public void testFailedIsReplaced() throws Exception {
		TLObject document = add(OfficeSamples.sent(OfficeSamples.withPassword(OfficeSamples.file("docx", "Zebra")), "a.docx"));
		FilingFixture.startReading();
		awaitState(document, "failed");

		replace(document, BinaryDataFactory.createBinaryData(FilingFixture.pdf("Without password"), PDF, "a.pdf"));
		awaitState(document, "unmatched");
		assertNull(original(document));
	}

	/** In the form of the document, the office file is stored at once as the original. */
	public void testReplaceInForm() throws Exception {
		TLObject document = add(BinaryDataFactory.createBinaryData(FilingFixture.pdf("PDF"), PDF, "a.pdf"));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", document);
		BinaryData office = OfficeSamples.sent(OfficeSamples.file("docx", "Zebra"), "a.docx");
		change("d -> file -> $d.set(`scriniarius:Document#file`, $file)", document, office);
		assertEquals("pending", state(document));
		assertNull(file(document));
		assertKnown(document, office);

		FilingFixture.startReading();
		awaitState(document, "unmatched");
		BinaryData next = OfficeSamples.sent(OfficeSamples.file("odt", "Next"), "b.odt");
		FilingFixture.stopReading();
		change("d -> file -> $d.set(`scriniarius:Document#original`, $file)", document, next);
		assertEquals("pending", state(document));
		assertNull("The PDF file of the former original is gone.", file(document));
		assertKnown(document, next);
	}

	/** A document that got another file or was deleted during the conversion does not get the former PDF file. */
	public void testChangedWhileConverting() throws Exception {
		block();
		TLObject replaced = add(OfficeSamples.sent(OfficeSamples.file("odt", "One"), "one.odt"));
		FilingFixture.startReading();
		await("The conversion has begun.", () -> Files.exists(_directory.resolve("started")));
		byte[] next = OfficeSamples.file("odt", "Two");
		replace(replaced, OfficeSamples.sent(next, "two.odt"));
		OfficeSamples.program(_directory, FilingFixture.pdf("Second result"));
		release();
		awaitState(replaced, "unmatched");
		assertTrue(OfficeSamples.text(file(replaced)).contains("Second result"));
		assertTrue(Arrays.equals(next, bytes(original(replaced))));

		block();
		TLObject byPdf = add(OfficeSamples.sent(OfficeSamples.file("odt", "Three"), "three.odt"));
		await("The conversion has begun.", () -> Files.exists(_directory.resolve("started")));
		replace(byPdf, BinaryDataFactory.createBinaryData(FilingFixture.pdf("By hand"), PDF, "three.pdf"));
		release();
		awaitState(byPdf, "unmatched");
		assertTrue(OfficeSamples.text(file(byPdf)).contains("By hand"));

		block();
		TLObject deleted = add(OfficeSamples.sent(OfficeSamples.file("odt", "Four"), "four.odt"));
		await("The conversion has begun.", () -> Files.exists(_directory.resolve("started")));
		change("d -> $d.delete()", deleted);
		OfficeSamples.program(_directory, FilingFixture.pdf("Fine"));
		TLObject last = add(OfficeSamples.sent(OfficeSamples.file("odt", "Five"), "five.odt"));
		release();
		awaitState(last, "unmatched");
		assertEquals(3, count());
	}

	/**
	 * A change that is committed between the check and the storing of the PDF file: the knowledge base
	 * refuses the second one, so that no old PDF file belongs to a new original.
	 */
	public void testChangedWhileStoring() throws Exception {
		TLObject document = add(OfficeSamples.sent(OfficeSamples.file("odt", "One"), "one.odt"));
		BinaryData pdf = BinaryDataFactory.createBinaryData(FilingFixture.pdf("Old"), PDF, "one.pdf");
		TLContextManager.inPersonContext(FilingFixture.root(), () -> {
			// As the service does it.
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				document.tUpdateByName("file", pdf);
				Thread other = new Thread(() -> write(document, OfficeSamples.sent(odt("Two"), "two.odt")));
				other.start();
				join(other);
				tx.commit();
				fail("There is a conflict.");
			} catch (RuntimeException ex) {
				// Expected.
			}
			return null;
		});
		HistoryUtils.updateSessionRevision();
		assertNull(file(document));
		assertEquals("two.odt", original(document).getName());
	}

	/** A stop of the application during a conversion is no failure: the document waits and is converted after the start. */
	public void testStopWhileConverting() throws Exception {
		block();
		TLObject document = add(OfficeSamples.sent(OfficeSamples.file("odt", "One"), "one.odt"));
		FilingFixture.startReading();
		await("The conversion has begun.", () -> Files.exists(_directory.resolve("started")));
		FilingFixture.stopReading();
		assertEquals(_before, OfficeSamples.directories());
		assertFalse("failed".equals(state(document)));
		assertNull(problem());

		OfficeSamples.program(_directory, FilingFixture.pdf("Converted"));
		FilingFixture.startReading();
		awaitState(document, "unmatched");
	}

	/** Splitting the PDF file makes documents of their own, which have no original. */
	public void testSplit() throws Exception {
		OfficeSamples.program(_directory, TestReading.pages(2));
		TLObject document = add(OfficeSamples.sent(OfficeSamples.file("docx", "Zebra"), "letter.docx"));
		FilingFixture.startReading();
		awaitState(document, "unmatched");
		FilingFixture.stopReading();

		change("""
			d -> scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesOriginal(2), 2, "split"))""", document);
		assertEquals(2, count());
		assertNotNull(original(document));
		assertEquals("The parts are told apart from it.", 2, ((Number) eval(
			"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#fingerprint`)).toSet().size()")).intValue());
		assertEquals(1, ((Number) eval(
			"all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#original`) != null).size()")).intValue());
	}

	private static byte[] odt(String text) {
		try {
			return OfficeSamples.file("odt", text);
		} catch (IOException ex) {
			throw new AssertionError(ex);
		}
	}

	private static void join(Thread thread) {
		try {
			thread.join();
		} catch (InterruptedException ex) {
			throw new AssertionError(ex);
		}
	}

	/** The next conversion waits for {@link #release()} and has a result that is not wanted. */
	private void block() throws IOException {
		Files.deleteIfExists(_directory.resolve("started"));
		Files.deleteIfExists(_directory.resolve("released"));
		Path old = _directory.resolve("old.pdf");
		Files.write(old, FilingFixture.pdf("Not wanted"));
		program(OfficeSamples.program(_directory, """
			touch 'DIR/started'
			while [ ! -e 'DIR/released' ]; do sleep 0.05; done
			cp 'DIR/old.pdf' "$pdf\"""".replace("DIR", _directory.toString())));
	}

	private void release() throws IOException {
		Files.createFile(_directory.resolve("released"));
	}

	private static void program(Path program) {
		OfficeSamples.configure(program.toString(), LIMIT);
	}

	private TLObject add(BinaryData file) {
		HistoryUtils.updateSessionRevision();
		TLObject result = (TLObject) FilingFixture.change(_user,
			"area -> name -> file -> scriniariusAddFile($area, null, $name, $file, true)",
			FilingFixture.area(), file.getName(), file);
		HistoryUtils.updateSessionRevision();
		FilingFixture.pause();
		return result;
	}

	/** The document has this file, so that adding it answers the document. */
	private void assertKnown(TLObject document, BinaryData file) {
		int before = count();
		assertEquals(document, add(file));
		assertEquals(before, count());
	}

	private void assertRefused(String reason, BinaryData file) {
		try {
			add(file);
		} catch (RuntimeException ex) {
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				if (cause instanceof TopLogicException || cause.getMessage() != null) {
					String message = String.valueOf(cause.getMessage());
					if (message.contains(reason)) {
						return;
					}
				}
			}
			throw new AssertionError("Another reason", ex);
		}
		fail("This file is not taken: " + file.getName());
	}

	/** Writes the file of the document, as a file manager does, and lets the test see the change. */
	private void replace(TLObject document, BinaryData content) {
		write(document, content);
		HistoryUtils.updateSessionRevision();
	}

	/** Writes the file of the document in a session of its own, also in a thread that has none. */
	private void write(TLObject document, BinaryData content) {
		TLContextManager.inPersonContext(_user, () -> {
			WebDavService service = WebDavService.getInstance();
			WebDavService.Node node = service.children(service.resolve(List.of(FilingFixture.AREA, "inbox"))).stream()
				.filter(child -> document.equals(child.getModel())).findFirst().orElseThrow();
			service.writeFile(node, content);
			return null;
		});
	}

	/** The names a file manager shows in the inbox. */
	private List<String> names() {
		return TLContextManager.inPersonContext(_user, () -> {
			WebDavService service = WebDavService.getInstance();
			return service.children(service.resolve(List.of(FilingFixture.AREA, "inbox"))).stream()
				.map(WebDavService.Node::getName).toList();
		});
	}

	private Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	private static BinaryData file(TLObject document) {
		return (BinaryData) eval("d -> $d.get(`scriniarius:Document#file`)", document);
	}

	private static BinaryData original(TLObject document) {
		return (BinaryData) eval("d -> $d.get(`scriniarius:Document#original`)", document);
	}

	private static String state(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private static String message(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#filingMessage`)", document);
	}

	private static String problem() {
		return (String) eval("`scriniarius#ROOT`.get(`scriniarius:Archive#conversionProblem`)");
	}

	private static int count() {
		return ((Number) eval("all(`scriniarius:Document`).size()")).intValue();
	}

	private static byte[] bytes(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		}
	}

	private static void resume() {
		FilingFixture.change(FilingFixture.root(), """
			{
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, null);
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, null);
			  `scriniarius#ROOT`.set(`scriniarius:Archive#conversionProblem`, null);
			}""");
	}

	private static void awaitState(TLObject document, String expected) throws InterruptedException {
		await("The state is " + expected + ".", () -> expected.equals(state(document)));
	}

	private static void await(String message, BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 60_000;
		while (!condition.getAsBoolean()) {
			assertTrue(message, System.currentTimeMillis() < end);
			Thread.sleep(20);
		}
	}

	private static ReadingService.Config config() throws Exception {
		return (ReadingService.Config) ApplicationConfig.getInstance().getServiceConfiguration(ReadingService.class);
	}

	private static void configure(String property, long value) throws Exception {
		config().update(config().descriptor().getProperty(property), Long.valueOf(value));
	}

	/** Reads the PDF file it is sent, as a language model does. */
	private static String answer(ProviderRequest request) {
		if (!request.tools().isEmpty()) {
			return "{\"tags\": [], \"persons\": []}";
		}
		String text = request.messages().stream().filter(UserMessage.class::isInstance)
			.flatMap(message -> ((UserMessage) message).content().stream())
			.filter(PdfContent.class::isInstance)
			.map(content -> pdfText((PdfContent) content)).findFirst().orElse("OK");
		return "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"numbers\": [], \"text\": \"" + text + "\"}";
	}

	private static String pdfText(PdfContent content) {
		try {
			return OfficeSamples.text(Base64.getDecoder().decode(content.data().getBytes(StandardCharsets.US_ASCII)))
				.replaceAll("\\s+", " ").strip();
		} catch (IOException ex) {
			throw new AssertionError(ex);
		}
	}

	/** The tests on the services of the filing, with the reading and the file access. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestOfficeFiles.class, WebDavService.Module.INSTANCE);
	}
}
