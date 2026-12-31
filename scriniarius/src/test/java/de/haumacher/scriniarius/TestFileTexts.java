/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.agent.AgentRuntimeService;
import com.top_logic.ai.core.provider.ModelRef;
import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.Logger.LogEntry;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.tools.CollectingLogListener;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.filing.ReadingService;
import de.haumacher.scriniarius.filing.TextService;
import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.text.TextSamples;

/**
 * Documents are found by the text of their files, whatever the language model does: the text a PDF contains,
 * and the one recognized in scans while no model reads them.
 */
public class TestFileTexts extends BasicTestCase {

	private static final String PDF = "application/pdf";

	/** Recognizes the same in every picture. */
	private static final String RECOGNIZE = "echo 'Recognized Okapi' > \"$text\"";

	private static final String ASSIGNMENT = "{\"tags\": [], \"persons\": []}";

	private Path _directory;

	private Person _user;

	private TLObject _area;

	private CollectingLogListener _log;

	/** How often the language model was asked to read a file. */
	private final List<String> _asked = Collections.synchronizedList(new ArrayList<>());

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		stop();
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		archive("null", "null");
		_user = FilingFixture.account("text-test-user");
		HistoryUtils.updateSessionRevision();
		_area = FilingFixture.area();
		_directory = Files.createTempDirectory("test-file-texts");
		tesseract(TextSamples.program(_directory, RECOGNIZE).toString(), "");
		configure(ReadingService.Config.RETRY_INTERVAL, Long.valueOf(300));
		model();
		_log = new CollectingLogListener(Set.of(Level.WARN, Level.ERROR, Level.FATAL), true);
	}

	@Override
	protected void tearDown() throws Exception {
		stop();
		_log.deactivate();
		ReadingService.Config reading = reading();
		reading.reset(reading.descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL));
		for (String property : List.of("program", "data-directory")) {
			texts().reset(texts().descriptor().getProperty(property));
		}
		OfficeSamples.configureDefault();
		archive("null", "null");
		FileUtilities.deleteR(_directory.toFile());
		super.tearDown();
		assertEquals("Errors of the services.", List.of(), _log.getLogEntries().stream()
			.filter(entry -> entry.getPriority() != Level.WARN)
			.filter(entry -> entry.getCaller() == ReadingService.class || entry.getCaller() == TextService.class)
			.map(LogEntry::getMessage).toList());
	}

	private static void stop() throws Exception {
		FilingFixture.stopReading();
		FilingFixture.stopTexts();
	}

	/** While the language model does not answer, a PDF with text is found, and what it says stays unread. */
	public void testModelDoesNotAnswer() throws Exception {
		silence();
		FilingFixture.startReading();
		FilingFixture.startTexts();
		TLObject document = add(pdf("Invoice of the Zebra 4711"));
		awaitDone(document);

		assertFound(document, "Zebra");
		assertEquals("Invoice of the Zebra 4711", fileText(document));
		assertNull(recognized(document));
		assertNull(value(document, "fullText"));
		assertNull(value(document, "amount"));
		await("It still waits.", () -> "pending".equals(state(document)));
	}

	/** The same while a person has halted the reading. That is no reason to recognize scans. */
	public void testHalted() throws Exception {
		archive("true", "null");
		FilingFixture.startReading();
		FilingFixture.startTexts();
		TLObject scan = add(scan());
		TLObject document = add(pdf("Zebra"));
		awaitDone(document);

		assertFound(document, "Zebra");
		await("The scan is known to have no text.", () -> "scan".equals(textState(scan)));
		Thread.sleep(100);
		assertEquals("scan", textState(scan));
		assertNull(recognized(scan));
		assertEquals(List.of(), _asked);

		// If the model does not answer either, nobody is going to read it.
		archive("true", "'Nobody at home'");
		awaitDone(scan);
		assertFound(scan, "Okapi");
	}

	/** No language model is set up: nobody is going to read the scan, whether or not the reading is halted. */
	public void testNoModel() throws Exception {
		archive("true", "null");
		AgentRuntimeService.Config<?> config =
			(AgentRuntimeService.Config<?>) ApplicationConfig.getInstance().getServiceConfiguration(AgentRuntimeService.class);
		var property = config.descriptor().getProperty(AgentRuntimeService.Config.DEFAULT_MODEL);
		Object model = config.value(property);
		config.update(property, ModelRef.parse("anthropic/not-set-up"));
		try {
			FilingFixture.startTexts();
			TLObject document = add(scan());
			awaitDone(document);
			assertFound(document, "Okapi");
		} finally {
			config.update(property, model);
		}
	}

	/** An office file has a PDF file, and with it a text, also while nothing is read. */
	public void testOfficeFileWhileHalted() throws Exception {
		OfficeSamples.configure(OfficeSamples.program(_directory, FilingFixture.pdf("Converted Zebra")).toString(), 20_000);
		archive("true", "null");
		TLObject document = add(OfficeSamples.sent(OfficeSamples.file("odt", "Converted Zebra"), "letter.odt"));
		FilingFixture.startReading();
		FilingFixture.startTexts();
		await("It has its text.", () -> fileText(document) != null);

		assertFound(document, "Zebra");
		assertEquals("pending", state(document));
		assertEquals(List.of(), _asked);

		archive("null", "null");
		awaitState(document, "unmatched");
		assertEquals("Converted Zebra", fileText(document));
		assertEquals(1, _asked.size());
	}

	/** A word on page 25 is found before the model has read the document and after, though it gets 20 pages only. */
	public void testLongDocument() throws Exception {
		List<List<String>> pages = new ArrayList<>();
		for (int n = 1; n <= 30; n++) {
			pages.add(List.of("Page " + n, n == 25 ? "The Giraffe is here" : "Nothing of interest"));
		}
		FilingFixture.startTexts();
		TLObject document = add(BinaryDataFactory.createBinaryData(TextSamples.pdf(pages), PDF, "long.pdf"));
		awaitDone(document);
		assertFound(document, "Giraffe");

		FilingFixture.startReading();
		awaitState(document, "unmatched");
		assertEquals("The model does not copy what the file says.", fileText(document), value(document, "fullText"));
		assertFound(document, "Giraffe");
	}

	/** A document that has only this text is not filed by it, but read by the model as ever, also after a move. */
	public void testNotFiledByIt() throws Exception {
		FilingFixture.dossiers(List.of("Zoo"));
		FilingFixture.mark("Zoo", "4711-0815", null);
		FilingFixture.startTexts();
		// Text a scanner has recognized: that of any other file would be the one of the document once it is read.
		List<String> lines = new ArrayList<>(TextSamples.GERMAN);
		lines.add("Customer 4711-0815");
		String text = String.join("\n", lines);
		TLObject document = add(BinaryDataFactory.createBinaryData(
			TextSamples.recognized(TextSamples.scan(TextSamples.GERMAN), lines), PDF, "letter.pdf"));
		awaitDone(document);

		assertEquals(List.of(), eval("d -> scriniariusMatching($d).toList()", document));
		assertEquals(Boolean.TRUE, eval("d -> scriniariusIsQueued($d)", document));
		assertEquals("letter", value(document, "name"));

		TLObject other = FilingFixture.area("Other", _user);
		change("d -> area -> scriniariusMove($d, $area)", document, other);
		assertEquals("The text moves with it.", text, fileText(document));
		assertNull(value(document, "textState"));

		FilingFixture.startReading();
		awaitState(document, "unmatched");
		assertEquals("The file was read.", 1, _asked.size());
		assertEquals("Read by the model", value(document, "fullText"));
		assertEquals(text, fileText(document));

		// Now from the stored text, which is the one of the model.
		change("d -> area -> scriniariusMove($d, $area)", document, _area);
		awaitState(document, "unmatched");
		assertEquals(1, _asked.size());
		assertEquals("Read by the model", value(document, "fullText"));
	}

	/** Only who may see the document finds it. */
	public void testRights() throws Exception {
		TLObject other = FilingFixture.area("Of others", FilingFixture.account("text-test-other"));
		FilingFixture.startTexts();
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(),
			"area -> file -> scriniariusAddFile($area, null, 'letter', $file, true)", other, pdf("Zebra"));
		awaitDone(document);
		FilingFixture.awaitIndex();

		String search = "area -> scriniariusSearch($area, 'Zebra', 10).toList()";
		assertEquals(List.of(document), eval(search, other));
		HistoryUtils.updateSessionRevision();
		assertEquals(List.of(), FilingFixture.eval(_user, search, other));
		assertEquals(List.of(), eval(search, _area));
	}

	/**
	 * While the model does not answer, the text of a scan is recognized. The text between which it stands
	 * stays once the model has read the document, the recognized one does not.
	 */
	public void testScanBetweenPages() throws Exception {
		silence();
		FilingFixture.startReading();
		FilingFixture.startTexts();
		TLObject document = add(BinaryDataFactory.createBinaryData(
			TextSamples.mixed(List.of("First Zebra"), TextSamples.scan(TextSamples.GERMAN), List.of("Last Giraffe")), PDF, "a.pdf"));
		await("The text is recognized.", () -> recognized(document) != null);

		assertEquals("Recognized Okapi", ((String) recognized(document)).strip());
		assertFound(document, "Okapi");
		assertFound(document, "Zebra");
		assertNull(value(document, "fullText"));
		assertEquals("pending", state(document));

		model();
		awaitState(document, "unmatched");
		assertNull(recognized(document));
		assertNull(value(document, "textState"));
		assertFound(document, "Giraffe");
		assertNotFound("Okapi");
	}

	/** A scan the model is going to read is left to it. */
	public void testScanIsReadByModel() throws Exception {
		tesseract(TextSamples.program(_directory, "touch " + _directory.resolve("called") + "; " + RECOGNIZE).toString(), "");
		FilingFixture.startTexts();
		TLObject document = add(scan());
		await("It has no text.", () -> "scan".equals(textState(document)));
		FilingFixture.startReading();
		awaitState(document, "unmatched");

		assertNull(value(document, "textState"));
		assertNull(recognized(document));
		assertFalse(Files.exists(_directory.resolve("called")));
	}

	/** The reading of a scan has failed: its text is recognized, until it is read successfully. */
	public void testReadingFailed() throws Exception {
		ScriptedProvider.install((request, turn) -> {
			if (request.messages().toString().contains("Answer with OK.")) {
				return Reply.text("OK");
			}
			throw new ProviderException(ProviderException.Kind.INVALID_REQUEST, 400, "Cannot read this");
		});
		FilingFixture.startReading();
		FilingFixture.startTexts();
		TLObject document = add(scan());
		awaitState(document, "failed");
		await("The text is recognized.", () -> recognized(document) != null);
		assertFound(document, "Okapi");

		model();
		change("d -> scriniariusReadAgain($d)", document);
		awaitState(document, "unmatched");
		assertNull(recognized(document));
	}

	/** If the model has read the document before its text was taken, nothing is recognized any more. */
	public void testReadBefore() throws Exception {
		TLObject scan = add(scan());
		FilingFixture.startReading();
		awaitState(scan, "unmatched");
		assertEquals("known", textState(scan));

		archive("null", "'Nobody at home'");
		FilingFixture.startTexts();
		awaitDone(scan);
		assertNull(recognized(scan));
	}

	/** The text belongs to the file: it follows when pages are removed or turned and when the file is replaced. */
	public void testFileChanges() throws Exception {
		FilingFixture.startTexts();
		TLObject document = add(BinaryDataFactory.createBinaryData(
			TextSamples.pdf(List.of(List.of("First Zebra"), List.of("Second Giraffe"))), PDF, "a.pdf"));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", document);
		await("It has its text.", () -> String.valueOf(fileText(document)).contains("Giraffe"));

		change("""
			d -> scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesOriginal(2), 1, "delete"))""", document);
		await("The page is gone.", () -> "Second Giraffe".equals(fileText(document)));
		assertFound(document, "Giraffe");
		assertNotFound("Zebra");

		change("""
			d -> scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesOriginal(1), 1, "turn"))""", document);
		await("Turned, it says the same.", () -> "Second Giraffe".equals(fileText(document)));

		change("d -> file -> scriniariusReplaceFile($d, $file)", document, pdf("Third Okapi"));
		await("The file is another one.", () -> "Third Okapi".equals(fileText(document)));
		change("d -> file -> $d.set(`scriniarius:Document#file`, $file)", document, picture());
		await("A scan contains none.", () -> "scan".equals(textState(document)) && fileText(document) == null);
	}

	/** Moved, among them an electronic invoice, while no model answers; then it reads them, and one is divided. */
	public void testMovedAndDivided() throws Exception {
		silence();
		FilingFixture.startReading();
		FilingFixture.startTexts();
		TLObject first = add(BinaryDataFactory.createBinaryData(
			TextSamples.pdf(List.of(List.of("First Zebra"), List.of("Second Giraffe"))), PDF, "a.pdf"));
		TLObject scan = add(scan());
		TLObject invoice = add(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.UBL), "bill.xml"));
		awaitDone(first);
		awaitDone(scan);
		await("The invoice has a PDF file and its text.",
			() -> value(invoice, "file") != null && textState(invoice) == null && fileText(invoice) != null);
		assertFound(invoice, "123456XX");
		assertFound(scan, "Okapi");

		List<TLObject> all = List.of(first, scan, invoice);
		TLObject other = FilingFixture.area("Other");
		assertEquals(3.0, change("ds -> area -> scriniariusMoveAll($ds, $area)['number']", all, other));
		for (TLObject document : all) {
			awaitDone(document);
		}
		assertFound(first, "Zebra");
		assertFound(scan, "Okapi");
		assertFound(invoice, "123456XX");

		model();
		archive("null", "null");
		await("They are read.",
			() -> all.stream().noneMatch(document -> List.of("pending", "reading").contains(state(document))));
		for (TLObject document : all) {
			awaitDone(document);
			assertNotNull(value(document, "fullText"));
			assertNull(recognized(document));
		}
		assertNotFound("Okapi");
		assertFound(invoice, "123456XX");
		assertEquals("Its values come from its data.", 336.9, value(invoice, "amount"));

		change("""
			d -> scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesOriginal(2), 2, "split"))""", first);
		HistoryUtils.updateSessionRevision();
		TLObject second = (TLObject) eval(
			"known -> all(`scriniarius:Document`).filter(d -> !$known.containsElement($d)).singleElement()", all);
		awaitState(first, "unmatched");
		awaitState(second, "unmatched");
		awaitDone(first);
		awaitDone(second);
		assertFound(first, "Zebra");
		assertFound(second, "Giraffe");
	}

	/** What was recognized in a file is dropped with it, also if it is replaced meanwhile. */
	public void testReplacedWhileRecognized() throws Exception {
		Path begun = _directory.resolve("begun");
		Path go = _directory.resolve("go");
		tesseract(TextSamples.program(_directory,
			"touch " + begun + "; while [ ! -e " + go + " ]; do sleep 0.02; done; " + RECOGNIZE).toString(), "");
		archive("true", "'Nobody at home'");
		FilingFixture.startTexts();
		TLObject document = add(scan());
		await("The recognition has begun.", () -> Files.exists(begun));
		change("d -> file -> $d.set(`scriniarius:Document#file`, $file)", document, pdf("Zebra"));
		await("The new text does not wait for it.", () -> "Zebra".equals(fileText(document)));
		Files.createFile(go);

		TLObject next = add(scan());
		awaitDone(next);
		assertNull(recognized(document));
		assertNotNull(recognized(next));
	}

	/** A file the archive only stores has no text to wait for, and the services leave it alone. */
	public void testOtherFiles() throws Exception {
		FilingFixture.startReading();
		FilingFixture.startTexts();
		List<TLObject> documents = List.of(
			add(BinaryDataFactory.createBinaryData(new byte[] { 3, -39, -94, -102 }, "application/octet-stream", "a.kdbx")),
			add(BinaryDataFactory.createBinaryData("Zebra".getBytes(StandardCharsets.UTF_8), PDF, "lie.pdf")),
			add(BinaryDataFactory.createBinaryData("Giraffe".getBytes(StandardCharsets.UTF_8), "image/png", "lie.png")));
		for (TLObject document : documents) {
			assertNull(textState(document));
			assertEquals("unmatched", state(document));
		}
		TLObject good = add(pdf("Zebra"));
		awaitDone(good);
		awaitState(good, "unmatched");

		assertEquals("Only the good one.", List.of("describe"), _asked);
		assertFound(good, "Zebra");
		assertNotFound("Giraffe");
		assertNull(textProblem());
		assertEquals(List.of(), _log.getLogEntries().stream().map(LogEntry::getMessage).toList());
	}

	/** Files that cannot be read do not keep the others from being found, and are not tried for ever. */
	public void testUnreadableFiles() throws Exception {
		archive("true", "'Nobody at home'");
		byte[] whole = TextSamples.pdf(List.of(List.of("Zebra")));
		TLObject damaged = add(BinaryDataFactory.createBinaryData(Arrays.copyOf(whole, 30), PDF, "damaged.pdf"));
		TLObject other = document("text/plain", "Some text");
		TLObject good = add(pdf("Zebra"));
		FilingFixture.startTexts();
		awaitDone(good);
		awaitDone(damaged);
		awaitDone(other);
		assertNull(fileText(damaged));
		assertNull(fileText(other));
		assertFound(good, "Zebra");
	}

	/** A page the program fails with is left out, the others are recognized. */
	public void testPageFails() throws Exception {
		archive("true", "'Nobody at home'");
		// The second call for a page fails. The empty picture that tells who is to blame is a small file.
		Path count = _directory.resolve("count");
		tesseract(TextSamples.program(_directory, """
			[ $(wc -c < "$picture") -lt 1000 ] && { : > "$text"; exit 0; }
			echo x >> '%1$s'
			n=$(wc -l < '%1$s')
			[ $n = 2 ] && exit 1
			echo "Page$n" > "$text"
			""".formatted(count)).toString(), "");
		FilingFixture.startTexts();
		BufferedImage scan = TextSamples.scan(TextSamples.GERMAN);
		TLObject document = add(BinaryDataFactory.createBinaryData(TextSamples.scans(List.of(scan, scan, scan)), PDF, "a.pdf"));
		awaitDone(document);

		assertEquals("Page1\n\nPage3", ((String) recognized(document)).strip());
		assertNull(textProblem());
	}

	/** If the program does not work at all, the scans wait. */
	public void testProgramFails() throws Exception {
		archive("true", "'Nobody at home'");
		tesseract(TextSamples.program(_directory, "exit 1").toString(), "");
		FilingFixture.startTexts();
		TLObject document = add(scan());
		await("The problem is known.", () -> textProblem() != null);

		assertTrue(textProblem(), textProblem().contains("funktioniert nicht"));
		assertEquals("scan", textState(document));
	}

	/** A language whose data is missing: the log and the administration say so, and nothing is recognized until it is there. */
	public void testMissingLanguage() throws Exception {
		archive("true", "'Nobody at home'");
		tesseract(TextSamples.program(_directory, List.of("eng", "osd"), RECOGNIZE).toString(), "");
		FilingFixture.startTexts();
		TLObject scan = add(scan());
		TLObject document = add(pdf("Zebra"));
		awaitDone(document);
		await("The problem is known.", () -> textProblem() != null);

		assertTrue(textProblem(), textProblem().contains("Latin"));
		assertEquals("scan", textState(scan));
		assertEquals("Logged once.", 1, _log.getLogEntries().stream()
			.filter(entry -> entry.getCaller() == TextService.class && entry.getMessage().contains("Latin")).count());

		tesseract(TextSamples.program(_directory, RECOGNIZE).toString(), "");
		assertNull("It is looked at again.", textProblem());
		FilingFixture.stopTexts();
		FilingFixture.startTexts();
		awaitDone(scan);
		assertFound(scan, "Okapi");
	}

	/** Without Tesseract, scans are found once the model has read them. */
	public void testNoTesseract() throws Exception {
		archive("true", "'Nobody at home'");
		tesseract("/not/there/tesseract", "");
		FilingFixture.startTexts();
		TLObject document = add(scan());
		await("The problem is known.", () -> textProblem() != null && "scan".equals(textState(document)));
		assertTrue(textProblem(), textProblem().contains("nicht installiert"));
		assertEquals("This is no warning.", List.of(),
			_log.getLogEntries().stream().filter(entry -> entry.getCaller() == TextService.class).toList());

		archive("null", "null");
		FilingFixture.startReading();
		awaitState(document, "unmatched");
		assertNull(textState(document));
	}

	/** A stop does not wait for the program, and the scan still waits after the start. */
	public void testStopWhileRecognizing() throws Exception {
		archive("true", "'Nobody at home'");
		Path begun = _directory.resolve("begun");
		tesseract(TextSamples.program(_directory, "touch " + begun + "; sleep 100").toString(), "");
		FilingFixture.startTexts();
		TLObject document = add(scan());
		await("The recognition has begun.", () -> Files.exists(begun));
		FilingFixture.stopTexts();
		assertEquals("scan", textState(document));

		tesseract(TextSamples.program(_directory, RECOGNIZE).toString(), "");
		FilingFixture.startTexts();
		awaitDone(document);
		assertNotNull(recognized(document));
	}

	/** Tesseract itself, with a scan on its head between pages with text. */
	public void testTesseract() throws Exception {
		if (!TextSamples.tesseract("TestFileTexts.testTesseract")) {
			return;
		}
		tesseract("tesseract", TextSamples.dataDirectory());
		archive("true", "'Nobody at home'");
		FilingFixture.startTexts();
		TLObject mixed = add(BinaryDataFactory.createBinaryData(TextSamples.mixed(List.of("First Zebra"),
			TextSamples.turned(TextSamples.scan(TextSamples.GERMAN)), List.of("Last Giraffe")), PDF, "a.pdf"));
		TLObject french = add(BinaryDataFactory.createBinaryData(TextSamples.png(TextSamples.scan(TextSamples.FRENCH)),
			"image/png", "a.png"));
		awaitDone(mixed);
		awaitDone(french);

		assertFound(mixed, "Kündigungsfrist");
		assertFound(mixed, "Giraffe");
		assertFalse(((String) recognized(mixed)).contains("Giraffe"));
		assertFound(french, "pénalité");
	}

	/** The documents that are there when the version is installed are caught up, without asking the model. */
	public void testFormerDocuments() throws Exception {
		TLObject read = add(pdf("Zebra"));
		TLObject readScan = add(scan());
		TLObject unread = add(scan());
		TLObject settled = add(pdf("Giraffe"));
		change("""
			former -> read -> settled -> {
			  $former.foreach(d -> {
			    $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#failed`);
			    $d.set(`scriniarius:Document#textState`, null);
			  });
			  $read.foreach(d -> {
			    $d.set(`scriniarius:Document#fullText`, "Read");
			    $d.set(`scriniarius:Document#numbersRead`, true);
			  });
			  $settled.set(`scriniarius:Document#fileText`, "Settled");
			}""", List.of(read, readScan, unread, settled), List.of(read, readScan), settled);
		HistoryUtils.updateSessionRevision();
		FilingFixture.startupActions();
		assertEquals(Arrays.asList("known", "known", "pending", null),
			Arrays.asList(textState(read), textState(readScan), textState(unread), textState(settled)));

		FilingFixture.startReading();
		FilingFixture.startTexts();
		for (TLObject document : List.of(read, readScan, unread)) {
			awaitDone(document);
		}
		assertEquals("Zebra", fileText(read));
		assertNull(recognized(readScan));
		assertNotNull(recognized(unread));
		assertEquals("Settled", fileText(settled));
		assertEquals(List.of(), _asked);
	}

	/** Many documents are caught up in few transactions. */
	public void testManyDocuments() throws Exception {
		BinaryData file = pdf("Zebra");
		change("""
			area -> file -> count(0, 120).foreach(n -> {
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, "Document " + $n);
			  $document.set(`scriniarius:Document#file`, $file);
			})""", _area, file);
		long before = HistoryUtils.getLastRevision().getCommitNumber();
		FilingFixture.startTexts();
		await("All have their text.", () -> Double.valueOf(120).equals(eval(
			"all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#fileText`) == 'Zebra').size()")));
		long commits = HistoryUtils.getLastRevision().getCommitNumber() - before;
		assertTrue(commits + " commits", commits <= 20);
	}

	private void model() {
		ScriptedProvider.install((request, turn) -> {
			String messages = request.messages().toString();
			if (messages.contains("Answer with OK.")) {
				return Reply.text("OK");
			}
			if (!request.tools().isEmpty() || messages.contains(ASSIGNMENT)) {
				return Reply.text(ASSIGNMENT);
			}
			_asked.add("describe");
			return Reply.text("{\"title\": \"Read\", \"kind\": \"letter\", \"numbers\": [], \"text\": \"Read by the model\"}");
		});
	}

	/** The language model does not answer any more. */
	private static void silence() {
		ScriptedProvider.install((request, turn) -> {
			throw new ProviderException(ProviderException.Kind.INVALID_REQUEST, 400, "Nobody at home");
		});
	}

	private static BinaryData pdf(String text) throws IOException {
		return BinaryDataFactory.createBinaryData(TextSamples.pdf(List.of(List.of(text))), PDF, "letter.pdf");
	}

	/** A scan with a stamp, which is the text the language model of the tests gets: it reads no pictures. */
	private static BinaryData scan() throws IOException {
		return BinaryDataFactory.createBinaryData(TextSamples.stamped(TextSamples.scan(TextSamples.GERMAN), "Received 0815"), PDF, "scan.pdf");
	}

	private static BinaryData picture() throws IOException {
		return BinaryDataFactory.createBinaryData(TextSamples.png(TextSamples.scan(TextSamples.GERMAN)), "image/png", "scan.png");
	}

	private TLObject add(BinaryData file) {
		TLObject result = (TLObject) change("area -> file -> scriniariusAddFile($area, null, 'letter', $file, true)", _area, file);
		FilingFixture.pause();
		return result;
	}

	/** A document with a file the archive would not take today. */
	private TLObject document(String type, String text) {
		return (TLObject) change("""
			area -> type -> text -> {
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, "Other");
			  $document.set(`scriniarius:Document#file`, binary(name: "other", data: $text, contentType: $type, encoding: "utf-8"));
			  $document;
			}""", _area, type, text);
	}

	private Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.change(_user, script, arguments);
	}

	private static void archive(String halted, String problem) {
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "{ `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, " + halted
			+ "); `scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, " + problem + "); }");
	}

	private static void assertFound(TLObject document, String word) {
		FilingFixture.awaitIndex();
		assertEquals(word, List.of(document), search(word));
	}

	private static void assertNotFound(String word) {
		FilingFixture.awaitIndex();
		assertEquals(word, List.of(), search(word));
	}

	private static Object search(String word) {
		return eval("word -> scriniariusAreas().flatMap(area -> scriniariusSearch($area, $word, 10)).toList()", word);
	}

	/** Waits until nothing is to be done for the text of the document. */
	private static void awaitDone(TLObject document) throws InterruptedException {
		await("The text is taken.", () -> textState(document) == null);
	}

	private static void awaitState(TLObject document, String expected) throws InterruptedException {
		await("The state is " + expected, () -> expected.equals(state(document)));
	}

	private static void await(String message, BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 20_000;
		while (!condition.getAsBoolean()) {
			assertTrue(message, System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	private static String state(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private static String textState(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#textState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private static Object fileText(TLObject document) {
		return value(document, "fileText");
	}

	private static Object recognized(TLObject document) {
		return value(document, "recognizedText");
	}

	private static Object value(TLObject document, String attribute) {
		return eval("d -> $d.get(`scriniarius:Document#" + attribute + "`)", document);
	}

	/** What the page of the service in the administration shows. */
	private static String textProblem() {
		return (String) eval("{ problem = scriniariusTextRecognitionProblem(); if($problem == null, null, toString($problem)); }");
	}

	/** Evaluates in the current state: the documents are changed by other threads. */
	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	private static void tesseract(String program, String dataDirectory) throws Exception {
		texts().update(texts().descriptor().getProperty("program"), program);
		texts().update(texts().descriptor().getProperty("data-directory"), dataDirectory);
	}

	private static TextService.Config texts() throws Exception {
		return (TextService.Config) ApplicationConfig.getInstance().getServiceConfiguration(TextService.class);
	}

	private static ReadingService.Config reading() throws Exception {
		return (ReadingService.Config) ApplicationConfig.getInstance().getServiceConfiguration(ReadingService.class);
	}

	private static void configure(String property, Object value) throws Exception {
		reading().update(reading().descriptor().getProperty(property), value);
	}

	/** The services of the filing, the reading and the texts, which each test starts itself. */
	public static Test suite() {
		return FilingFixture.suite(TestFileTexts.class, ReadingService.Module.INSTANCE, TextService.Module.INSTANCE);
	}
}
