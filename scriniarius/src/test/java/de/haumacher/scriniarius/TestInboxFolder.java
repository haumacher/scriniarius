/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.knowledge.wrap.person.TestPerson;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.Logger.LogEntry;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.AbstractBinaryData;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.io.blob.BlobStoreService;
import com.top_logic.basic.io.blob.FileSystemBlobStore;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.tools.CollectingLogListener;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.event.CommitChecker;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.webdav.InboxFolderService;
import de.haumacher.scriniarius.webdav.WebDavService;
import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * The inbox folder: files in the directory of a user become documents of that user, through the
 * running {@link InboxFolderService} with short times.
 */
public class TestInboxFolder extends BasicTestCase {

	private static final String ANNA = "inbox-test-anna";

	private static final String BEN = "inbox-test-ben";

	private static final long CHECK_INTERVAL = 40;

	private static final long QUIET_TIME = 100;

	/** Long enough that a file a test still writes to is not taken because the machine is busy. */
	private static final long LONG_QUIET_TIME = 500;

	private static final long MAX_FILE_SIZE = 100_000;

	private static final String THREAD = "inbox-folder";

	private Path _root;

	private Path _inbox;

	private Person _anna;

	private Person _ben;

	private CollectingLogListener _log;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}"
			: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		_anna = FilingFixture.account(ANNA);
		_ben = FilingFixture.account(BEN);
		clearArchive();
		_root = Files.createTempDirectory("inbox-folder-test");
		_inbox = Files.createDirectory(_root.resolve("inbox"));
		configure(webDavConfig(), "max-file-size", Long.valueOf(MAX_FILE_SIZE));
		_log = new CollectingLogListener(Set.of(Level.WARN, Level.ERROR), true);
	}

	@Override
	protected void tearDown() throws Exception {
		stop();
		_log.deactivate();
		awaitRead();
		configure(inboxConfig(), InboxFolderService.Config.DIRECTORY, "");
		webDavConfig().reset(webDavConfig().descriptor().getProperty("max-file-size"));
		FileUtilities.deleteR(_root.toFile());
		super.tearDown();
	}

	/** Waits for the reading of the documents in the background, before the archive is cleared. */
	private static void awaitRead() throws InterruptedException {
		await("The documents are read.", () -> Boolean.TRUE.equals(eval(FilingFixture.root(),
			"all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#filingState`) == `scriniarius:FilingState#pending`).isEmpty()")));
	}

	/**
	 * A PDF becomes a document of the user whose folder it is in, and is deleted. The document has
	 * the content without the file, and the language model files it as every other one.
	 */
	public void testFileBecomesDocument() throws Exception {
		start();
		awaitExists(folder(ANNA));
		byte[] content = pdf("Umlauts");
		put(folder(ANNA).resolve("Rechnung für Müller 2026.pdf"), content);

		awaitGone(folder(ANNA).resolve("Rechnung für Müller 2026.pdf"));

		assertEquals(1, documents());
		assertEquals("It belongs to the user.", List.of(_anna), eval(FilingFixture.root(),
			"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#owner`))"));
		assertEquals("Nobody else sees it.", List.of(), eval(_ben, "all(`scriniarius:Document`)"));
		assertEquals(List.of("Rechnung für Müller 2026.pdf"),
			eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())"));
		assertEquals(List.of(Base64.getEncoder().encodeToString(content)),
			eval(_anna, "all(`scriniarius:Document`).map(d -> base64Encode($d.get(`scriniarius:Document#file`)))"));
		assertNull("A file manager storing a file of the same name does not overwrite the document.",
			TLContextManager.inPersonContext(_anna,
				() -> WebDavService.getInstance().resolve(List.of("inbox", "Rechnung für Müller 2026.pdf"))));
		await("The document is filed.", () -> List.of("Read by the model").equals(
			eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#name`))")));
		assertLogged(0, "");
	}

	/** A file that keeps growing is not taken, however long that takes; then it is taken as a whole. */
	public void testGrowingFileIsNotTaken() throws Exception {
		start(_inbox.toString(), LONG_QUIET_TIME);
		awaitExists(folder(ANNA));
		Path file = folder(ANNA).resolve("scan.pdf");
		byte[] content = pdf("Growing");
		int step = content.length / 8 + 1;
		for (int from = 0; from < content.length; from += step) {
			assertTrue("Taken while it was written.", from == 0 || Files.exists(file));
			Files.write(file, Arrays.copyOfRange(content, from, Math.min(from + step, content.length)),
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			Thread.sleep(LONG_QUIET_TIME / 5);
		}
		assertEquals(0, documents());
		assertTrue(Files.exists(file));

		awaitGone(file);

		assertEquals(List.of(Base64.getEncoder().encodeToString(content)),
			eval(_anna, "all(`scriniarius:Document`).map(d -> base64Encode($d.get(`scriniarius:Document#file`)))"));
	}

	/** What was put there while the application was stopped is taken after its start. */
	public void testFileFromBeforeTheStartIsTaken() throws Exception {
		Files.createDirectory(folder(ANNA));
		Path file = folder(ANNA).resolve("scan.pdf");
		put(file, pdf("Early"));

		start();

		awaitGone(file);
		assertEquals(1, documents());
	}

	/** A file the archive already has is deleted without a second document. */
	public void testKnownFileIsDeleted() throws Exception {
		start();
		awaitExists(folder(ANNA));
		byte[] content = pdf("Twice");
		put(folder(ANNA).resolve("first.pdf"), content);
		awaitGone(folder(ANNA).resolve("first.pdf"));

		put(folder(ANNA).resolve("second.pdf"), content);
		awaitGone(folder(ANNA).resolve("second.pdf"));

		assertEquals(1, documents());
		assertFalse(Files.exists(rejected(ANNA)));
	}

	/**
	 * What is neither a PDF nor an image and what is too large is moved to the refused files, with a
	 * number where the name is taken.
	 */
	public void testRefusedFiles() throws Exception {
		start();
		awaitExists(folder(ANNA));
		put(folder(ANNA).resolve("notes.txt"), "First".getBytes(StandardCharsets.UTF_8));
		put(folder(ANNA).resolve("large.pdf"), new byte[(int) MAX_FILE_SIZE + 1]);
		awaitExists(rejected(ANNA).resolve("notes.txt"));
		awaitExists(rejected(ANNA).resolve("large.pdf"));

		put(folder(ANNA).resolve("notes.txt"), "Second".getBytes(StandardCharsets.UTF_8));
		awaitExists(rejected(ANNA).resolve("notes (2).txt"));

		assertEquals("First", Files.readString(rejected(ANNA).resolve("notes.txt")));
		assertEquals("Second", Files.readString(rejected(ANNA).resolve("notes (2).txt")));
		assertEquals(Set.of("rejected"), names(folder(ANNA)));
		assertEquals(0, documents());
		assertLogged(2, "The archive takes PDF files and images only.");
		assertLogged(1, MAX_FILE_SIZE + " are allowed");
		assertLogged(3, "was refused");
	}

	/**
	 * A failure of the storage while the script runs is no refusal, though it arrives as the same
	 * kind of exception: the file stays, the log has it once, and the file is taken when the
	 * storage is back. Meanwhile, the files of others are taken.
	 */
	public void testFailureInTheScriptIsRetried() throws Exception {
		start();
		awaitExists(folder(ANNA));
		byte[] content = pdf("x".repeat(80_000));
		put(folder(ANNA).resolve("first.pdf"), content);
		awaitGone(folder(ANNA).resolve("first.pdf"));

		// To compare the second file, the script reads the first one from the storage.
		Path blobs = ((FileSystemBlobStore) BlobStoreService.getInstance().getDefaultStore()).getRoot();
		Path away = blobs.resolveSibling("blobs-away");
		Files.move(blobs, away);
		Path second = folder(ANNA).resolve("second.pdf");
		try {
			put(second, content);
			put(folder(BEN).resolve("other.txt"), "Refused".getBytes(StandardCharsets.UTF_8));
			await("The failure is logged.", () -> logged("second.pdf") > 0);
			awaitExists(rejected(BEN).resolve("other.txt"));
			Thread.sleep(5 * CHECK_INTERVAL);
			assertTrue("The file stays.", Files.exists(second));
			assertFalse(Files.exists(rejected(ANNA)));
			assertLogged(1, "second.pdf");
		} finally {
			FileUtilities.deleteR(blobs.toFile());
			Files.move(away, blobs, StandardCopyOption.REPLACE_EXISTING);
		}

		awaitGone(second);
		assertEquals(1, documents());
	}

	/** What the access rights do not allow is refused as what the script refuses. */
	public void testMissingRightIsRefused() throws Exception {
		Object createFile = webDavConfig().value(webDavConfig().descriptor().getProperty("create-file"));
		configure(webDavConfig(), "create-file", ExprFormat.INSTANCE.getValue("create-file",
			"folder -> name -> content -> new(`tl.accounts:Group`)"));
		ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		try {
			start();
			awaitExists(folder(ANNA));
			put(folder(ANNA).resolve("scan.pdf"), pdf("Without the right"));
			awaitExists(rejected(ANNA).resolve("scan.pdf"));
			assertLogged(1, "not allowed to create elements");
		} finally {
			stop();
			configure(webDavConfig(), "create-file", createFile);
			ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		}
	}

	/**
	 * For the file access as well, a technical failure in a script is no refusal, though the script
	 * reports both with a {@link TopLogicException}.
	 */
	public void testFileAccessTellsFailureFromRefusal() {
		TLContextManager.inPersonContext(_anna, () -> {
			WebDavService service = WebDavService.getInstance();
			WebDavService.Node inbox = service.resolve(List.of("inbox"));
			try {
				service.createFile(inbox, "notes.txt",
					BinaryDataFactory.createBinaryData("Text".getBytes(StandardCharsets.UTF_8), "text/plain", "notes.txt"));
				fail("The script takes no text.");
			} catch (Refusal ex) {
				assertTrue(ex.isDecision());
				assertEquals(403, ex.getStatus());
			}

			BinaryData broken = new AbstractBinaryData() {
				@Override
				public InputStream getStream() {
					throw new IllegalStateException("The test database is gone.");
				}

				@Override
				public long getSize() {
					return 1;
				}

				@Override
				public String getName() {
					return "scan.pdf";
				}

				@Override
				public String getContentType() {
					return "application/pdf";
				}
			};
			try {
				service.createFile(inbox, "scan.pdf", broken);
				fail("The file cannot be read.");
			} catch (TopLogicException ex) {
				// Expected, and no refusal.
			}
		});
	}

	/** A commit that fails leaves the file for the next check. */
	public void testFailedCommitIsRetried() throws Exception {
		AtomicInteger commits = new AtomicInteger();
		CommitChecker failure = event -> {
			if (Thread.currentThread().getName().equals(THREAD) && commits.incrementAndGet() <= 3) {
				throw new IllegalStateException("The test database is gone.");
			}
		};
		Path file = folder(ANNA).resolve("scan.pdf");
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		kb.addCommitChecker(failure);
		try {
			start();
			awaitExists(folder(ANNA));
			put(file, pdf("Commit"));
			awaitGone(file);
		} finally {
			kb.removeCommitChecker(failure);
		}

		assertEquals(4, commits.get());
		assertEquals(1, documents());
		assertFalse(Files.exists(rejected(ANNA)));
		assertLogged(1, "scan.pdf");
	}

	/** New content that arrives while the old one is stored is not deleted but is a file of its own. */
	public void testFileReplacedWhileStoredStays() throws Exception {
		Path file = folder(ANNA).resolve("scan.pdf");
		AtomicInteger commits = new AtomicInteger();
		CommitChecker replacement = event -> {
			if (Thread.currentThread().getName().equals(THREAD) && commits.incrementAndGet() == 1) {
				try {
					put(file, pdf("The second page, longer than the first"));
				} catch (IOException ex) {
					throw new AssertionError(ex);
				}
			}
		};
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		kb.addCommitChecker(replacement);
		try {
			start();
			awaitExists(folder(ANNA));
			put(file, pdf("The first page"));
			awaitGone(file);
		} finally {
			kb.removeCommitChecker(replacement);
		}
		assertEquals("Both became documents.", 2, documents());
	}

	/** A file that cannot be deleted is neither taken again nor logged with every check. */
	public void testFileThatCannotBeDeletedIsTakenOnce() throws Exception {
		Files.createDirectory(folder(ANNA));
		Path file = folder(ANNA).resolve("scan.pdf");
		put(file, pdf("Read-only"));
		Files.setPosixFilePermissions(folder(ANNA), PosixFilePermissions.fromString("r-xr-xr-x"));
		try {
			start();
			await("The failure is logged.", () -> logged("could not be deleted") > 0);
			assertEquals(1, documents());

			// The archive takes no file twice; without the document, a second time would show.
			awaitRead();
			clearArchive();
			Thread.sleep(5 * CHECK_INTERVAL);
			assertEquals(0, documents());
			assertTrue(Files.exists(file));
			assertLogged(1, "scan.pdf");
		} finally {
			Files.setPosixFilePermissions(folder(ANNA), PosixFilePermissions.fromString("rwxr-xr-x"));
		}

		awaitGone(file);
		assertEquals(0, documents());
	}

	/** Accounts get their folder while the service runs, a deleted one keeps it, unread. */
	public void testFoldersOfAccounts() throws Exception {
		start();
		awaitExists(folder(ANNA));
		awaitExists(folder(BEN));
		assertFalse("Nobody signs in as the anonymous account.", Files.exists(folder("anonymous")));

		Person carl = TestPerson.createPerson("inbox-test-carl");
		Person evil = TestPerson.createPerson("inbox-test-evil");
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			evil.tHandle().setAttributeValue(Person.NAME_ATTRIBUTE, "../evil");
			tx.commit();
		}
		awaitExists(folder("inbox-test-carl"));

		TestPerson.deletePersonAndUser(carl);
		// The check that is running may still know the account.
		Thread.sleep(3 * CHECK_INTERVAL);
		Path file = folder("inbox-test-carl").resolve("scan.pdf");
		put(file, pdf("Of nobody"));
		Files.delete(folder(BEN));
		awaitExists(folder(BEN));
		Path marker = folder(ANNA).resolve("marker.pdf");
		put(marker, pdf("Marker"));
		awaitGone(marker);
		assertTrue("The folder of a deleted account is not read.", Files.exists(file));
		assertEquals(1, documents());

		assertEquals("Nothing is created outside the directory.", Set.of("inbox"), names(_root));
		assertLogged(1, "../evil");
		TestPerson.deletePersonAndUser(evil);
	}

	/** Symbolic links lead nowhere: neither a file, nor the folder of a user, nor that of the refused files. */
	public void testLinksAreNotFollowed() throws Exception {
		Path outside = Files.createDirectory(_root.resolve("outside"));
		put(outside.resolve("secret.pdf"), pdf("Secret"));
		Files.createDirectory(folder(ANNA));
		Files.createSymbolicLink(folder(ANNA).resolve("link.pdf"), outside.resolve("secret.pdf"));
		Files.createSymbolicLink(rejected(ANNA), outside);
		Files.createSymbolicLink(folder(BEN), outside);
		put(folder(ANNA).resolve("notes.txt"), "Refused".getBytes(StandardCharsets.UTF_8));
		Path marker = folder(ANNA).resolve("real.pdf");
		put(marker, pdf("Real"));

		start();

		awaitGone(marker);
		await("The refused file cannot be moved.", () -> logged("could not be moved") > 0);
		Thread.sleep(3 * CHECK_INTERVAL);
		assertEquals(1, documents());
		assertEquals(Set.of("link.pdf", "rejected", "notes.txt"), names(folder(ANNA)));
		assertEquals(Set.of("secret.pdf"), names(outside));
		assertLogged(1, "could not be moved");
		assertLogged(1, "Checking the folder '" + folder(BEN) + "' failed.");
	}

	/** Files that are not for the application are left alone. */
	public void testIgnoredFiles() throws Exception {
		Files.createDirectory(folder(ANNA));
		put(_inbox.resolve("scan.pdf"), pdf("Of nobody"));
		Path sub = Files.createDirectory(folder(ANNA).resolve("sub"));
		put(sub.resolve("scan.pdf"), pdf("Below"));
		Files.createFile(folder(ANNA).resolve("empty.pdf"));
		for (String name : List.of("scan.pdf.part", "scan.TMP", ".hidden.pdf", "Thumbs.db")) {
			put(folder(ANNA).resolve(name), pdf(name));
		}
		Path marker = folder(ANNA).resolve("real.pdf");
		put(marker, pdf("Real"));

		start();

		awaitGone(marker);
		assertEquals(1, documents());
		assertEquals(Set.of("sub", "empty.pdf", "scan.pdf.part", "scan.TMP", ".hidden.pdf", "Thumbs.db"),
			names(folder(ANNA)));
		assertTrue(Files.exists(_inbox.resolve("scan.pdf")));
		assertTrue(Files.exists(sub.resolve("scan.pdf")));
		assertLogged(0, "");
	}

	/** A missing directory is logged once each time it goes missing, and used when it is there. */
	public void testDirectoryThatComesAndGoes() throws Exception {
		Files.delete(_inbox);
		start();
		await("The missing directory is logged.", () -> logged("is missing") == 1);
		Thread.sleep(5 * CHECK_INTERVAL);
		assertLogged(1, "is missing");
		assertFalse("The service does not create it.", Files.exists(_inbox));

		Files.createDirectory(_inbox);
		awaitExists(folder(ANNA));

		Files.move(_inbox, _root.resolve("away"));
		await("The missing directory is logged again.", () -> logged("is missing") == 2);
		Files.move(_root.resolve("away"), _inbox);
		Path file = folder(ANNA).resolve("scan.pdf");
		put(file, pdf("Back"));
		awaitGone(file);
		assertEquals(1, documents());
	}

	/** Without a directory, there is no thread and nothing is created. */
	public void testOffWithoutDirectory() throws Exception {
		start("", QUIET_TIME);

		assertTrue(InboxFolderService.Module.INSTANCE.isActive());
		assertFalse(threadRuns());
		assertEquals(Set.of(), names(_inbox));

		stop();
		start();
		assertTrue(threadRuns());
		stop();
		assertFalse("The thread ends with the service.", threadRuns());
	}

	/**
	 * The same scan in the folders of two users is a document of each: the one does not see that of
	 * the other, so nothing may vanish.
	 */
	public void testSameFileOfTwoUsers() throws Exception {
		start();
		awaitExists(folder(BEN));
		byte[] content = pdf("For both");
		put(folder(ANNA).resolve("scan.pdf"), content);
		put(folder(BEN).resolve("scan.pdf"), content);
		awaitGone(folder(ANNA).resolve("scan.pdf"));
		awaitGone(folder(BEN).resolve("scan.pdf"));

		assertEquals(1, ((List<?>) eval(_anna, "all(`scriniarius:Document`).toList()")).size());
		assertEquals(1, ((List<?>) eval(_ben, "all(`scriniarius:Document`).toList()")).size());
	}

	/** Two copies of a scan that are ready in the same check become one document. */
	public void testCopiesInOneCheck() throws Exception {
		Files.createDirectory(folder(ANNA));
		put(folder(ANNA).resolve("a.pdf"), pdf("Copy"));
		put(folder(ANNA).resolve("b.pdf"), pdf("Copy"));

		start();

		awaitGone(folder(ANNA).resolve("a.pdf"));
		awaitGone(folder(ANNA).resolve("b.pdf"));
		assertEquals(1, documents());
		assertLogged(0, "");
	}

	/**
	 * The extension tells what a file is, in upper case as well, as for a file sent over WebDAV
	 * without a type. A file without one is refused but kept. The language of the user, in which the
	 * inbox has another name, does not matter.
	 */
	public void testExtensionTellsTheType() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_ben.setLanguage(Locale.GERMAN);
			tx.commit();
		}
		start();
		awaitExists(folder(BEN));
		put(folder(BEN).resolve("SCAN0001.PDF"), pdf("Upper case"));
		put(folder(BEN).resolve("SCAN0002.png"), Base64.getDecoder().decode(
			"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="));
		awaitGone(folder(BEN).resolve("SCAN0001.PDF"));
		awaitGone(folder(BEN).resolve("SCAN0002.png"));
		assertEquals(2, documents());
		assertFalse(Files.exists(rejected(BEN)));

		put(folder(BEN).resolve("SCAN0003"), pdf("First"));
		awaitExists(rejected(BEN).resolve("SCAN0003"));
		put(folder(BEN).resolve("SCAN0003"), pdf("Second"));
		awaitExists(rejected(BEN).resolve("SCAN0003 (2)"));
		assertEquals(2, documents());
	}

	private static boolean threadRuns() {
		return Thread.getAllStackTraces().keySet().stream().anyMatch(thread -> thread.getName().equals(THREAD));
	}

	private void start() throws Exception {
		start(_inbox.toString(), QUIET_TIME);
	}

	private static void start(String directory, long quietTime) throws Exception {
		configure(inboxConfig(), InboxFolderService.Config.DIRECTORY, directory);
		configure(inboxConfig(), InboxFolderService.Config.CHECK_INTERVAL, Long.valueOf(CHECK_INTERVAL));
		configure(inboxConfig(), InboxFolderService.Config.QUIET_TIME, Long.valueOf(quietTime));
		// As an application starts its services: only then the service begins to work.
		ModuleUtil.INSTANCE.startApplicationServices(List.of(InboxFolderService.Module.INSTANCE));
	}

	private static void stop() {
		ModuleUtil.INSTANCE.setApplicationServices(null);
		if (InboxFolderService.Module.INSTANCE.isActive()) {
			ModuleUtil.INSTANCE.shutDown(InboxFolderService.Module.INSTANCE);
		}
	}

	private static ConfigurationItem inboxConfig() throws Exception {
		return ApplicationConfig.getInstance().getServiceConfiguration(InboxFolderService.class);
	}

	private static ConfigurationItem webDavConfig() throws Exception {
		return ApplicationConfig.getInstance().getServiceConfiguration(WebDavService.class);
	}

	private static void configure(ConfigurationItem config, String property, Object value) {
		config.update(config.descriptor().getProperty(property), value);
	}

	private Path folder(String account) {
		return _inbox.resolve(account);
	}

	private Path rejected(String account) {
		return folder(account).resolve(InboxFolderService.REJECTED);
	}

	private static Set<String> names(Path folder) throws IOException {
		try (Stream<Path> files = Files.list(folder)) {
			return Set.copyOf(files.map(file -> file.getFileName().toString()).toList());
		}
	}

	private static void put(Path file, byte[] content) throws IOException {
		Files.write(file, content);
	}

	/** Evaluates in the current state: the documents are changed by other threads. */
	private static Object eval(Person account, String script) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(account, script);
	}

	private static void clearArchive() {
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
	}

	private static int documents() {
		return ((Number) eval(FilingFixture.root(), "all(`scriniarius:Document`).size()")).intValue();
	}

	private void assertLogged(int count, String text) {
		assertEquals("Entries with '" + text + "': " + LogEntry.joinMessages(entries(), "\n"), count, logged(text));
	}

	private int logged(String text) {
		return (int) entries().stream().filter(entry -> entry.getMessage().contains(text)).count();
	}

	private List<LogEntry> entries() {
		return _log.getLogEntries().stream().filter(entry -> entry.getCaller() == InboxFolderService.class).toList();
	}

	private static void awaitGone(Path file) throws InterruptedException {
		await("The file is gone: " + file, () -> !Files.exists(file));
	}

	private static void awaitExists(Path file) throws InterruptedException {
		await("The file is there: " + file, () -> Files.exists(file));
	}

	private static void await(String message, BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 20_000;
		while (!condition.getAsBoolean()) {
			assertTrue(message, System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	/** A PDF file of one page with the given text. */
	private static byte[] pdf(String text) {
		String stream = "BT /F1 12 Tf 72 720 Td (" + text + ") Tj ET";
		List<String> objects = List.of(
			"<< /Type /Catalog /Pages 2 0 R >>",
			"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
			"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R "
				+ "/Resources << /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> >> >>",
			"<< /Length " + stream.length() + " >>\nstream\n" + stream + "\nendstream");
		StringBuilder result = new StringBuilder("%PDF-1.4\n");
		StringBuilder offsets = new StringBuilder("0000000000 65535 f \n");
		for (int n = 0; n < objects.size(); n++) {
			offsets.append("%010d 00000 n \n".formatted(Integer.valueOf(result.length())));
			result.append(n + 1).append(" 0 obj\n").append(objects.get(n)).append("\nendobj\n");
		}
		int xref = result.length();
		result.append("xref\n0 ").append(objects.size() + 1).append("\n").append(offsets)
			.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref)
			.append("\n%%EOF\n");
		return result.toString().getBytes(StandardCharsets.ISO_8859_1);
	}

	/** The services of the filing, and the file access. */
	public static Test suite() {
		return FilingFixture.suite(TestInboxFolder.class, WebDavService.Module.INSTANCE);
	}
}
