/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import junit.framework.Test;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.Logger.LogEntry;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.tools.CollectingLogListener;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.filing.ReadingService;

/**
 * The reading of the pending documents, one after the other: its order, what can be seen of it,
 * halting it, a stop of the application, and a language model that does not answer.
 */
public class TestReading extends BasicTestCase {

	private static final String DESCRIPTION =
		"{\"title\": \"Read by the model\", \"kind\": \"letter\", \"numbers\": [], \"text\": \"Some text\"}";

	private static final String ASSIGNMENT = "{\"tags\": [], \"persons\": []}";

	private static final long RETRY = 300;

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private CollectingLogListener _log;

	/** What the language model was asked for, in this order. */
	private final List<String> _asked = Collections.synchronizedList(new ArrayList<>());

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.stopReading();
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		resume();
		_anna = FilingFixture.account("reading-test-anna");
		_ben = FilingFixture.account("reading-test-ben");
		_area = FilingFixture.area("Home of Anna", _anna);
		config().update(config().descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL), Long.valueOf(RETRY));
		model(null);
		_log = new CollectingLogListener(Set.of(Level.ERROR, Level.FATAL), true);
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.stopReading();
		_log.deactivate();
		config().reset(config().descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL));
		resume();
		super.tearDown();
		assertEquals("Errors of the service.", List.of(), _log.getLogEntries().stream()
			.filter(entry -> entry.getCaller() == ReadingService.class).map(LogEntry::getMessage).toList());
	}

	/** Every pending document is read, the one waiting longest first; what is settled is left alone. */
	public void testOrder() throws Exception {
		TLObject first = document("First", "pending");
		TLObject second = document("Second", "pending");
		TLObject failed = document("Failed", "failed");
		TLObject unmatched = document("Unmatched", "unmatched");
		// Waiting since now, though it is the oldest one.
		change("doc -> { $doc.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#failed`); }", first);
		FilingFixture.pause();
		change("doc -> scriniariusReadAgain($doc)", first);

		FilingFixture.startReading();
		FilingFixture.awaitRead();

		assertEquals(List.of("describe Second", "assign", "describe First", "assign"), _asked);
		assertEquals("unmatched", state(first));
		assertEquals("Read by the model", name(second));
		assertEquals("That it has none is known, too.", Boolean.TRUE,
			eval("doc -> $doc.get(`scriniarius:Document#numbersRead`)", second));
		assertEquals("Failed", name(failed));
		assertEquals("failed", state(failed));
		assertEquals("Unmatched", name(unmatched));
	}

	/** While the reading runs, a change of the state alone gets a document read. */
	public void testStateIsTheQueue() throws Exception {
		FilingFixture.startReading();
		TLObject document = document("Scan", "unmatched");
		change("doc -> $doc.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", document);

		await("The document is read.", () -> "Read by the model".equals(name(document)));
	}

	/** Everybody sees that something is read, but only who may see the document sees which one. */
	public void testStatus() throws Exception {
		Block block = new Block();
		model(block);
		TLObject first = document("First", "pending");
		document("Second", "pending");
		assertEquals("2 warten", line(_anna));

		FilingFixture.startReading();
		block.awaitReached();

		assertEquals("reading", state(first));
		assertEquals("Liest „First“ · 1 wartet", line(_anna));
		assertEquals("Liest ein Dokument eines anderen Bereichs", line(_ben));

		block.release();
		FilingFixture.awaitRead();
		assertEquals("", line(_anna));
	}

	/** After halting, the document being read is finished, and no other one is begun, also after a restart. */
	public void testHalt() throws Exception {
		Block block = new Block();
		model(block);
		TLObject first = document("First", "pending");
		TLObject second = document("Second", "pending");
		FilingFixture.startReading();
		block.awaitReached();

		// Every user may, also one without access to the document.
		FilingFixture.change(_ben, "`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, true)");
		assertEquals("Liest noch „First“ zu Ende · 1 wartet", line(_anna));
		block.release();
		awaitState(first, "unmatched");
		assertEquals("Read by the model", name(first));
		Thread.sleep(200);
		assertEquals("pending", state(second));

		FilingFixture.stopReading();
		FilingFixture.startReading();
		Thread.sleep(200);
		assertEquals("pending", state(second));
		assertEquals(List.of("describe First", "assign"), _asked);

		resume();
		awaitState(second, "unmatched");
	}

	/**
	 * A reading that lasts longer than the service is no failed one, and what comes out of it does not count: the
	 * document waits again and is read after the start.
	 */
	public void testStopWhileReading() throws Exception {
		Block block = new Block();
		model(block);
		TLObject document = document("Scan", "pending");
		FilingFixture.startReading();
		block.awaitReached();

		// The stop does not wait for the model, and does not interrupt the thread, which might be using the database.
		ModuleUtil.INSTANCE.shutDown(ReadingService.Module.INSTANCE);
		block.release();
		FilingFixture.stopReading();
		assertFalse(block._interrupted);
		assertEquals("Scan", name(document));
		assertFalse("failed".equals(state(document)));

		model(null);
		FilingFixture.startReading();
		awaitState(document, "unmatched");
		assertEquals("Read by the model", name(document));
	}

	/**
	 * The parts of a split document are read, each for itself, and stay in the dossier a person has chosen,
	 * though they look alike.
	 */
	public void testSplitIsRead() throws Exception {
		FilingFixture.dossiers(_area, List.of("Letters"));
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"invoice\", \"numbers\": [], \"documentDate\": \"2026-05-04\", \"amount\": 12.5, \"text\": \"Some text\"}"
			: ASSIGNMENT));
		TLObject document = document("Scan", "unmatched");
		change("""
			doc -> pdf -> {
			  $doc.set(`scriniarius:Document#file`, $pdf);
			  $doc.set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`));
			  $doc.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);
			}""", document, threePages());

		change("""
			doc -> scriniariusPagesSave($doc, $doc.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesChange(scriniariusPagesOriginal(3), 2, "split"), 3, "split"))""", document);
		FilingFixture.startReading();
		FilingFixture.awaitRead();

		assertEquals(List.of("Read by the model: filed, Letters", "Read by the model: filed, Letters", "Read by the model: filed, Letters"),
			eval("""
				all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#name`) + ": "
				  + $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`) + ", "
				  + $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).join(", "))"""));
	}

	private static BinaryData threePages() throws IOException {
		return BinaryDataFactory.createBinaryData(pages(3), "application/pdf", "scan.pdf");
	}

	/** A PDF file with the given number of pages. */
	static byte[] pages(int count) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (PDDocument all = new PDDocument();
				PDDocument one = Loader.loadPDF(FilingFixture.pdf("A letter"))) {
			for (int n = 0; n < count; n++) {
				all.importPage(one.getPage(0));
			}
			all.save(result);
		}
		return result.toByteArray();
	}

	/** What a document was read for before it changed is dropped: it is read once more. */
	public void testChangedWhileReading() throws Exception {
		Block block = new Block();
		model(block);
		TLObject document = document("Scan", "pending");
		FilingFixture.startReading();
		block.awaitReached();
		change("""
			doc -> file -> {
			  $doc.set(`scriniarius:Document#file`, $file);
			  scriniariusReadAgain($doc);
			}""", document, BinaryDataFactory.createBinaryData(FilingFixture.pdf("Two pages"), "application/pdf", "scan.pdf"));
		block.release();
		awaitState(document, "unmatched");

		// The request brings the new file as a PDF, which does not show its text here.
		assertEquals(List.of("describe Scan", "assign", "describe", "assign"), _asked);
	}

	/** What a reading names was merged into another one meanwhile: the document gets the one that stays. */
	public void testMergedWhileReading() throws Exception {
		FilingFixture.correspondents(_area, List.of("Phone", "Phone Ltd."));
		FilingFixture.tags(_area, List.of("bill", "invoice"));
		Block block = new Block();
		String answer = "{\"correspondent\": \"Phone\", \"tags\": [\"bill\"], \"persons\": []}";
		ScriptedProvider.install((request, turn) -> {
			if (request.messages().toString().contains(answer)) {
				return Reply.text(answer);
			}
			if (request.tools().isEmpty()) {
				return Reply.text(DESCRIPTION);
			}
			block.pass();
			return Reply.text(answer);
		});
		TLObject document = document("Scan", "pending");
		change("""
			doc -> {
			  $doc.set(`scriniarius:Document#correspondent`, all(`scriniarius:Correspondent`).filter(c -> label($c) == "Phone").singleElement());
			  $doc.set(`scriniarius:Document#tags`, all(`scriniarius:Tag`).filter(t -> label($t) == "bill"));
			}""", document);
		FilingFixture.startReading();
		block.awaitReached();
		change("""
			{
			  correspondent = name -> all(`scriniarius:Correspondent`).filter(c -> label($c) == $name).singleElement();
			  tag = name -> all(`scriniarius:Tag`).filter(t -> label($t) == $name).singleElement();
			  scriniariusMerge($correspondent("Phone"), $correspondent("Phone Ltd."));
			  scriniariusMerge($tag("bill"), $tag("invoice"));
			}""");
		block.release();
		awaitState(document, "unmatched");

		assertEquals(List.of("Phone Ltd.", "invoice"), eval("""
			doc -> [label($doc.get(`scriniarius:Document#correspondent`)), $doc.get(`scriniarius:Document#tags`).map(t -> label($t)).join(", ")]""",
			document));
		assertEquals("Nothing is created anew.", List.of(1.0, 1.0),
			eval("[all(`scriniarius:Correspondent`).size(), all(`scriniarius:Tag`).size()]"));
	}

	/** A document deleted while it is read does not keep the others from being read. */
	public void testDeletedWhileReading() throws Exception {
		Block block = new Block();
		model(block);
		TLObject first = document("First", "pending");
		TLObject second = document("Second", "pending");
		FilingFixture.startReading();
		block.awaitReached();
		change("doc -> $doc.delete()", first);
		block.release();

		awaitState(second, "unmatched");
	}

	/** If the model does not answer, no document fails; once it answers, the reading goes on by itself. */
	public void testModelDoesNotAnswer() throws Exception {
		ScriptedProvider.install((request, turn) -> {
			_asked.add("down");
			throw failure("Nobody at home");
		});
		TLObject first = document("First", "pending");
		TLObject second = document("Second", "pending");
		FilingFixture.startReading();
		await("The problem is known.", () -> problem() != null);
		await("It is asked again.", () -> _asked.size() >= 3);

		assertTrue(problem(), problem().contains("Nobody at home"));
		assertEquals("pending", state(first));
		assertEquals("pending", state(second));
		assertEquals("2 warten", line(_anna));

		model(null);
		awaitState(first, "unmatched");
		awaitState(second, "unmatched");
		assertNull(problem());
		assertEquals("The first one has kept its place.", List.of("OK", "describe First", "assign", "describe Second", "assign"),
			_asked.stream().filter(what -> !"down".equals(what)).toList());
	}

	/** If the key is refused, the documents wait as well, and are read once it is corrected. */
	public void testKeyRefused() throws Exception {
		ScriptedProvider.install((request, turn) -> {
			_asked.add("refused");
			throw new ProviderException(ProviderException.Kind.AUTHENTICATION, 401, "invalid x-api-key");
		});
		TLObject first = document("First", "pending");
		TLObject second = document("Second", "pending");
		FilingFixture.startReading();
		await("The problem is known.", () -> problem() != null);
		await("It is asked again.", () -> _asked.size() >= 3);

		assertTrue(problem(), problem().contains("invalid x-api-key"));
		assertEquals("pending", state(first));
		assertEquals("pending", state(second));

		model(null);
		resume();
		awaitState(first, "unmatched");
		awaitState(second, "unmatched");
		assertNull(problem());
		assertEquals("Read by the model", name(first));
		assertEquals("Read by the model", name(second));
	}

	/** The technical message about the language model is for administrators, see <code>reading.view.xml</code>. */
	public void testWhoSeesTheReason() throws Exception {
		String administrator = "`SecurityStructure#ROOT`.canExecute('Administration')";
		assertTrue(Files.readString(Path.of("src/main/webapp/WEB-INF/views/scriniarius/reading.view.xml"))
			.contains("if(" + administrator + ", $status['problem'], "));
		assertEquals(Boolean.TRUE, FilingFixture.eval(FilingFixture.root(), administrator));
		assertEquals(Boolean.FALSE, FilingFixture.eval(_anna, administrator));
	}

	/** A document added later does not overtake one that is read again. */
	public void testAddedAfterReadAgain() throws Exception {
		TLObject former = document("First", "failed");
		change("doc -> $doc.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", former);
		FilingFixture.pause();
		TLObject added = document("Second", "pending");
		FilingFixture.startReading();
		awaitState(former, "unmatched");
		awaitState(added, "unmatched");
		assertEquals(List.of("describe First", "assign", "describe Second", "assign"), _asked);
	}

	/** Resuming does not wait for the next attempt. */
	public void testResumeTriesAtOnce() throws Exception {
		config().update(config().descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL), Long.valueOf(60_000));
		ScriptedProvider.install((request, turn) -> {
			throw failure("Nobody at home");
		});
		TLObject document = document("Scan", "pending");
		FilingFixture.startReading();
		await("The problem is known.", () -> problem() != null);
		model(null);
		Thread.sleep(200);
		assertEquals("pending", state(document));

		resume();
		awaitState(document, "unmatched");
	}

	/** If the model answers other questions, the document is to blame: after a second attempt it has failed. */
	public void testDocumentFails() throws Exception {
		ScriptedProvider.install((request, turn) -> {
			String what = what(request);
			ask(what);
			if (what.equals("describe Bad")) {
				throw failure("Cannot read this");
			}
			return Reply.text(answer(what));
		});
		TLObject bad = document("Bad", "pending");
		TLObject good = document("Good", "pending");
		FilingFixture.startReading();
		awaitState(bad, "failed");
		awaitState(good, "unmatched");

		assertNull(problem());
		assertEquals(List.of("describe Bad", "OK", "describe Bad", "OK", "describe Good", "assign"), _asked);
		String message = (String) eval("doc -> $doc.get(`scriniarius:Document#filingMessage`)", bad);
		assertTrue(message, message.contains("Cannot read this"));
	}

	/** An answer that reaches the output limit would reach it again: it is not paid twice. */
	public void testTooLargeIsNotReadTwice() throws Exception {
		ScriptedProvider.install((request, turn) -> {
			_asked.add(what(request));
			return Reply.text("{\"title\": \"Cut o").withFinishReason("max_tokens");
		});
		TLObject document = document("Large", "pending");
		FilingFixture.startReading();
		awaitState(document, "failed");

		assertEquals(List.of("describe Large"), _asked);
	}

	/** A document moved to another area is filed from its stored text; one not read yet is read. */
	public void testMoved() throws Exception {
		TLObject other = FilingFixture.area("Work of Anna", _anna);
		TLObject known = document("Known", "unmatched");
		change("""
			doc -> {
			  $doc.set(`scriniarius:Document#fullText`, "Known text");
			  $doc.set(`scriniarius:Document#numbersRead`, true);
			}""", known);
		TLObject unread = document("Unread", "pending");
		change("known -> unread -> area -> [$known, $unread].foreach(d -> scriniariusMove($d, $area))", known, unread, other);

		FilingFixture.startReading();
		FilingFixture.awaitRead();
		assertEquals(List.of("assign", "assign", "describe Unread"), _asked.stream().sorted().toList());
		assertEquals("Known", name(known));

		change("doc -> scriniariusReadAgain($doc)", known);
		FilingFixture.awaitRead();
		assertEquals("The file again.", "Read by the model", name(known));
	}

	/** A document still to be read is not filed by other means meanwhile. */
	public void testNotFiledBefore() {
		TLObject document = document("Scan", "pending");
		change("doc -> { $doc.set(`scriniarius:Document#fullText`, \"Former text\"); }", document);

		change("doc -> { scriniariusPlaceAll([$doc]); scriniariusNotDuplicate($doc); }", document);

		assertEquals("pending", state(document));
	}

	/**
	 * A document read by a version that did not store its numbers gets them from its stored text, once and
	 * after what is still to be read. What a person has entered stays.
	 */
	public void testNumbersOfFormerDocuments() throws Exception {
		TLObject former = document("Former", "unmatched");
		TLObject entered = document("Entered", "unmatched");
		TLObject pending = document("Pending", "pending");
		change("""
			former -> entered -> {
			  [$former, $entered].foreach(d -> $d.set(`scriniarius:Document#fullText`, "Policy no. 72736234.7, service no. 5186145.0"));
			  number = new(`scriniarius:DocumentNumber`, $entered);
			  $number.set(`scriniarius:DocumentNumber#label`, "Mine");
			  $number.set(`scriniarius:DocumentNumber#number`, "5186145.0");
			  $entered.set(`scriniarius:Document#numbers`, [$number]);
			}""", former, entered);

		FilingFixture.startReading();
		for (TLObject document : List.of(former, entered)) {
			await("The numbers are read.",
				() -> Boolean.TRUE.equals(eval("doc -> $doc.get(`scriniarius:Document#numbersRead`)", document)));
		}

		assertEquals("[Policy no. 72736234.7, Service no. 5186145.0]", numbers(former));
		assertEquals("[Mine 5186145.0, Policy no. 72736234.7]", numbers(entered));
		assertEquals("Former", name(former));
		assertEquals("unmatched", state(former));
		assertEquals("unmatched", state(pending));
		assertEquals(List.of("describe Pending", "assign", "numbers", "numbers"), _asked);

		FilingFixture.stopReading();
		TLObject last = document("Last", "pending");
		FilingFixture.startReading();
		awaitState(last, "unmatched");
		assertEquals("Once is enough.", 2, _asked.stream().filter("numbers"::equals).count());
	}

	/** Lets the language model wait at its first answer. */
	private static final class Block {

		private final CountDownLatch _reached = new CountDownLatch(1);

		private final CountDownLatch _released = new CountDownLatch(1);

		volatile boolean _interrupted;

		void pass() {
			_reached.countDown();
			try {
				_released.await();
			} catch (InterruptedException ex) {
				_interrupted = true;
				throw new IllegalStateException("The connection was closed.", ex);
			}
		}

		void awaitReached() throws InterruptedException {
			assertTrue("The reading has begun.", _reached.await(20, TimeUnit.SECONDS));
			HistoryUtils.updateSessionRevision();
		}

		void release() {
			_released.countDown();
		}
	}

	private void model(Block block) {
		ScriptedProvider.install((request, turn) -> {
			String what = what(request);
			ask(what);
			if (block != null) {
				block.pass();
			}
			return Reply.text(answer(what));
		});
	}

	private void ask(String what) {
		if (!what.equals("form")) {
			_asked.add(what);
		}
	}

	/** As the engine reports a failure of the provider. */
	private static ProviderException failure(String message) {
		return new ProviderException(ProviderException.Kind.INVALID_REQUEST, 400, message);
	}

	private static String answer(String what) {
		return switch (what) {
			case "OK" -> "OK";
			case "assign", "form" -> ASSIGNMENT;
			case "numbers" -> """
				{"numbers": [{"label": "Policy no.", "number": "72736234.7"}, {"label": "Service no.", "number": "5186145.0"}]}""";
			default -> DESCRIPTION;
		};
	}

	private static String what(ProviderRequest request) {
		String messages = request.messages().toString();
		if (messages.contains("Answer with OK.")) {
			return "OK";
		}
		if (messages.contains(ASSIGNMENT)) {
			// The second question of the assignment, bringing the answer into its form.
			return "form";
		}
		if (messages.contains("Policy no.")) {
			return "numbers";
		}
		if (!request.tools().isEmpty()) {
			return "assign";
		}
		for (String text : List.of("First", "Second", "Scan", "Two pages", "Bad", "Good", "Large", "Unread", "Known",
			"Pending", "Last")) {
			if (messages.contains(text)) {
				return "describe " + text;
			}
		}
		return "describe";
	}

	private static ReadingService.Config config() throws Exception {
		return (ReadingService.Config) ApplicationConfig.getInstance().getServiceConfiguration(ReadingService.class);
	}

	private static void resume() {
		FilingFixture.change(FilingFixture.root(), """
			{
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, null);
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, null);
			}""");
	}

	private static String problem() {
		return (String) eval("`scriniarius#ROOT`.get(`scriniarius:Archive#readingProblem`)");
	}

	/** The line in the inbox. */
	private static String line(Person account) {
		HistoryUtils.updateSessionRevision();
		return (String) FilingFixture.eval(account, "scriniariusReadingLine(scriniariusReadingStatus())");
	}

	private static String numbers(TLObject document) {
		return String.valueOf(eval("doc -> $doc.get(`scriniarius:Document#numbers`)"
			+ ".map(n -> $n.get(`scriniarius:DocumentNumber#label`) + \" \" + $n.get(`scriniarius:DocumentNumber#number`))", document));
	}

	private TLObject document(String name, String state) {
		TLObject result = (TLObject) change("""
			area -> name -> state -> {
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, $name);
			  $document.set(`scriniarius:Document#file`,
			    binary(name: "scan.txt", data: $name, contentType: "text/plain", encoding: "utf-8"));
			  $document.set(`scriniarius:Document#filingState`, {
			    "pending": `scriniarius:FilingState#pending`,
			    "failed": `scriniarius:FilingState#failed`,
			    "unmatched": `scriniarius:FilingState#unmatched`
			  }[$state]);
			  $document;
			}""", _area, name, state);
		FilingFixture.pause();
		return result;
	}

	private Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.change(_anna, script, arguments);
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
		return (String) eval("doc -> $doc.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private static String name(TLObject document) {
		return (String) eval("doc -> $doc.get(`scriniarius:Document#name`)", document);
	}

	/** Evaluates in the current state: the documents are changed by another thread. */
	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	/** The services of the filing, and the reading, which each test starts itself. */
	public static Test suite() {
		return FilingFixture.suite(TestReading.class, ReadingService.Module.INSTANCE);
	}
}
