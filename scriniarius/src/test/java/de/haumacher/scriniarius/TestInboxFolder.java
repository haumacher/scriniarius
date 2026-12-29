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
import com.top_logic.base.administration.MaintenanceWindowManager;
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
import com.top_logic.knowledge.service.KnowledgeBaseFactory;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.event.CommitChecker;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.webdav.InboxFolderService;
import de.haumacher.scriniarius.webdav.WebDavService;
import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * The inbox folder: files in the directory of an area become documents of that area, through the
 * running {@link InboxFolderService} with short times.
 */
public class TestInboxFolder extends BasicTestCase {

	private static final String HOME = "Home of Anna";

	private static final String WORK = "Work of Ben";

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
		_anna = FilingFixture.account("inbox-test-anna");
		_ben = FilingFixture.account("inbox-test-ben");
		clearArchive();
		FilingFixture.area(HOME, _anna);
		FilingFixture.area(WORK, _ben);
		_root = Files.createTempDirectory("inbox-folder-test");
		_inbox = Files.createDirectory(_root.resolve("inbox"));
		configure(webDavConfig(), "max-file-size", Long.valueOf(MAX_FILE_SIZE));
		_log = new CollectingLogListener(Set.of(Level.WARN, Level.ERROR), true);
	}

	@Override
	protected void tearDown() throws Exception {
		stop();
		_log.deactivate();
		FilingFixture.awaitRead();
		configure(inboxConfig(), InboxFolderService.Config.DIRECTORY, "");
		webDavConfig().reset(webDavConfig().descriptor().getProperty("max-file-size"));
		FileUtilities.deleteR(_root.toFile());
		super.tearDown();
	}

	/**
	 * A PDF becomes a document of the area whose folder it is in, and is deleted. The document has
	 * the content without the file, and the language model files it as every other one.
	 */
	public void testFileBecomesDocument() throws Exception {
		start();
		awaitExists(folder(HOME));
		byte[] content = FilingFixture.pdf("Umlauts");
		put(folder(HOME).resolve("Rechnung für Müller 2026.pdf"), content);

		awaitGone(folder(HOME).resolve("Rechnung für Müller 2026.pdf"));

		assertEquals(1, documents());
		assertEquals("It is in the area, and no user has added it.", List.of(HOME, Boolean.TRUE), eval(FilingFixture.root(),
			"all(`scriniarius:Document`).flatMap(d -> [$d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`), $d.get(`scriniarius:Document#owner`) == null])"));
		assertEquals("Who has no access to the area does not see it.", List.of(), eval(_ben, "all(`scriniarius:Document`)"));
		assertEquals(List.of("Rechnung für Müller 2026.pdf"),
			eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())"));
		assertEquals(List.of(Base64.getEncoder().encodeToString(content)),
			eval(_anna, "all(`scriniarius:Document`).map(d -> base64Encode($d.get(`scriniarius:Document#file`)))"));
		await("The document is filed.", () -> List.of("Read by the model").equals(
			eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#name`))")));
		assertNull("A file manager storing a file of the same name does not overwrite the document that was read.",
			TLContextManager.inPersonContext(_anna,
				() -> WebDavService.getInstance().resolve(List.of(HOME, "inbox", "Rechnung für Müller 2026.pdf"))));
		assertLogged(0, "");
	}

	/** A statement of a bank that comes this way is read by its parser. */
	public void testStatement() throws Exception {
		start();
		awaitExists(folder(HOME));
		put(folder(HOME).resolve("statement.pdf"), BankSamples.someStatement());
		awaitGone(folder(HOME).resolve("statement.pdf"));
		BankSamples.assertStatementRead();
	}

	/** A file that keeps growing is not taken, however long that takes; then it is taken as a whole. */
	public void testGrowingFileIsNotTaken() throws Exception {
		start(_inbox.toString(), LONG_QUIET_TIME);
		awaitExists(folder(HOME));
		Path file = folder(HOME).resolve("scan.pdf");
		byte[] content = FilingFixture.pdf("Growing");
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
		Files.createDirectory(folder(HOME));
		Path file = folder(HOME).resolve("scan.pdf");
		put(file, FilingFixture.pdf("Early"));

		start();

		awaitGone(file);
		assertEquals(1, documents());
	}

	/** A file the archive already has is deleted without a second document. */
	public void testKnownFileIsDeleted() throws Exception {
		start();
		awaitExists(folder(HOME));
		byte[] content = FilingFixture.pdf("Twice");
		put(folder(HOME).resolve("first.pdf"), content);
		awaitGone(folder(HOME).resolve("first.pdf"));

		put(folder(HOME).resolve("second.pdf"), content);
		awaitGone(folder(HOME).resolve("second.pdf"));

		assertEquals(1, documents());
		assertFalse(Files.exists(rejected(HOME)));
	}

	/**
	 * What is too large is moved to the refused files, with a number where the name is taken.
	 */
	public void testRefusedFiles() throws Exception {
		start();
		awaitExists(folder(HOME));
		put(folder(HOME).resolve("large.zip"), new byte[(int) MAX_FILE_SIZE + 1]);
		awaitExists(rejected(HOME).resolve("large.zip"));

		put(folder(HOME).resolve("large.zip"), new byte[(int) MAX_FILE_SIZE + 2]);
		awaitExists(rejected(HOME).resolve("large (2).zip"));

		assertEquals(MAX_FILE_SIZE + 1, Files.size(rejected(HOME).resolve("large.zip")));
		assertEquals(MAX_FILE_SIZE + 2, Files.size(rejected(HOME).resolve("large (2).zip")));
		assertEquals(Set.of("rejected"), names(folder(HOME)));
		assertEquals(0, documents());
		assertLogged(2, MAX_FILE_SIZE + " are allowed");
		assertLogged(2, "was refused");
	}

	/**
	 * A failure of the storage while the script runs is no refusal, though it arrives as the same
	 * kind of exception: the file stays, the log has it once, and the file is taken when the
	 * storage is back. Meanwhile, the files of others are taken.
	 */
	public void testFailureInTheScriptIsRetried() throws Exception {
		start();
		awaitExists(folder(HOME));
		byte[] content = FilingFixture.pdf("x".repeat(80_000));
		put(folder(HOME).resolve("first.pdf"), content);
		awaitGone(folder(HOME).resolve("first.pdf"));

		// To compare the second file, the script reads the first one from the storage.
		Path blobs = ((FileSystemBlobStore) BlobStoreService.getInstance().getDefaultStore()).getRoot();
		Path away = blobs.resolveSibling("blobs-away");
		Files.move(blobs, away);
		Path second = folder(HOME).resolve("second.pdf");
		try {
			put(second, content);
			put(folder(WORK).resolve("other.csv"), new byte[(int) MAX_FILE_SIZE + 1]);
			await("The failure is logged.", () -> logged("second.pdf") > 0);
			awaitExists(rejected(WORK).resolve("other.csv"));
			Thread.sleep(5 * CHECK_INTERVAL);
			assertTrue("The file stays.", Files.exists(second));
			assertFalse(Files.exists(rejected(HOME)));
			assertLogged(1, "second.pdf");
		} finally {
			FileUtilities.deleteR(blobs.toFile());
			Files.move(away, blobs, StandardCopyOption.REPLACE_EXISTING);
		}

		awaitGone(second);
		assertEquals(1, documents());
	}

	/**
	 * For the file access, what the access rights do not allow is refused as what the script refuses. The
	 * files of the inbox folder are added with all rights.
	 */
	public void testMissingRightIsRefused() throws Exception {
		Object createFile = webDavConfig().value(webDavConfig().descriptor().getProperty("create-file"));
		configure(webDavConfig(), "create-file", ExprFormat.INSTANCE.getValue("create-file",
			"folder -> name -> content -> byUser -> new(`tl.accounts:Group`)"));
		ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		try {
			TLContextManager.inPersonContext(_anna, () -> {
				WebDavService service = WebDavService.getInstance();
				try {
					service.createFile(service.resolve(List.of(HOME, "inbox")), "scan.pdf",
						BinaryDataFactory.createBinaryData(FilingFixture.pdf("Without the right"), "application/pdf", "scan.pdf"));
					fail("The user may not create this.");
				} catch (Refusal ex) {
					assertTrue(ex.isDecision());
					assertEquals(403, ex.getStatus());
					String reason = Resources.getInstance(Locale.ENGLISH).getString(ex.getReason());
					assertTrue(reason, reason.contains("not allowed to create elements"));
				}
			});
		} finally {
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
			WebDavService.Node inbox = service.resolve(List.of(HOME, "inbox"));
			try {
				service.createFile(inbox, "notes.tmp",
					BinaryDataFactory.createBinaryData("Text".getBytes(StandardCharsets.UTF_8), "text/plain", "notes.tmp"));
				fail("The script takes no temporary file.");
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
		Path file = folder(HOME).resolve("scan.pdf");
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		kb.addCommitChecker(failure);
		try {
			start();
			awaitExists(folder(HOME));
			put(file, FilingFixture.pdf("Commit"));
			awaitGone(file);
		} finally {
			kb.removeCommitChecker(failure);
		}

		assertEquals(4, commits.get());
		assertEquals(1, documents());
		assertFalse(Files.exists(rejected(HOME)));
		assertLogged(1, "scan.pdf");
	}

	/** New content that arrives while the old one is stored is not deleted but is a file of its own. */
	public void testFileReplacedWhileStoredStays() throws Exception {
		Path file = folder(HOME).resolve("scan.pdf");
		AtomicInteger commits = new AtomicInteger();
		CommitChecker replacement = event -> {
			if (Thread.currentThread().getName().equals(THREAD) && commits.incrementAndGet() == 1) {
				try {
					put(file, FilingFixture.pdf("The second page, longer than the first"));
				} catch (IOException ex) {
					throw new AssertionError(ex);
				}
			}
		};
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		kb.addCommitChecker(replacement);
		try {
			start();
			awaitExists(folder(HOME));
			put(file, FilingFixture.pdf("The first page"));
			awaitGone(file);
		} finally {
			kb.removeCommitChecker(replacement);
		}
		assertEquals("Both became documents.", 2, documents());
	}

	/** A file that cannot be deleted is neither taken again nor logged with every check. */
	public void testFileThatCannotBeDeletedIsTakenOnce() throws Exception {
		Files.createDirectory(folder(HOME));
		Path file = folder(HOME).resolve("scan.pdf");
		put(file, FilingFixture.pdf("Read-only"));
		Files.setPosixFilePermissions(folder(HOME), PosixFilePermissions.fromString("r-xr-xr-x"));
		try {
			start();
			await("The failure is logged.", () -> logged("could not be deleted") > 0);
			assertEquals(1, documents());

			// The archive takes no file twice; without the document, a second time would show.
			FilingFixture.awaitRead();
			HistoryUtils.updateSessionRevision();
			FilingFixture.change(FilingFixture.root(), "all(`scriniarius:Document`).delete()");
			Thread.sleep(5 * CHECK_INTERVAL);
			assertEquals(0, documents());
			assertTrue(Files.exists(file));
			assertLogged(1, "scan.pdf");
		} finally {
			Files.setPosixFilePermissions(folder(HOME), PosixFilePermissions.fromString("rwxr-xr-x"));
		}

		awaitGone(file);
		assertEquals(0, documents());
	}

	/**
	 * Areas get their folder while the service runs. The folder of a deleted or renamed area, as that of
	 * an account in a former version, is left alone with its files, and the log says so once.
	 */
	public void testFoldersOfAreas() throws Exception {
		Path account = Files.createDirectory(folder("inbox-test-anna"));
		put(account.resolve("scan.pdf"), FilingFixture.pdf("Of a former version"));
		start();
		awaitExists(folder(HOME));
		awaitExists(folder(WORK));
		awaitExists(folder(FilingFixture.AREA));

		TLObject garden = FilingFixture.area("Garden");
		awaitExists(folder("Garden"));
		FilingFixture.change(FilingFixture.root(), "area -> $area.set(`scriniarius:Area#name`, \"Allotment\")", garden);
		awaitExists(folder("Allotment"));
		// The check that is running may still know the former name.
		await("The former name is logged.", () -> logged("Garden") > 0);
		Path file = folder("Garden").resolve("scan.pdf");
		put(file, FilingFixture.pdf("Of nobody"));
		Path renamed = folder("Allotment").resolve("scan.pdf");
		put(renamed, FilingFixture.pdf("Of the renamed area"));
		awaitGone(renamed);
		assertEquals(List.of("Allotment"), eval(FilingFixture.root(),
			"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`))"));

		Files.delete(folder(WORK));
		awaitExists(folder(WORK));
		Path marker = folder(HOME).resolve("marker.pdf");
		put(marker, FilingFixture.pdf("Marker"));
		awaitGone(marker);
		assertTrue("The folder of the former name is not read.", Files.exists(file));
		assertTrue("The folder of an account is not read.", Files.exists(account.resolve("scan.pdf")));
		assertEquals(2, documents());
		assertLogged(1, "Garden");
		assertLogged(1, "inbox-test-anna");
		assertLogged(2, "");
	}

	/** A name that would lead out of the directory gets no folder, whatever the application says. */
	public void testNameLeadsNowhereElse() throws Exception {
		Object folders = inboxConfig().value(inboxConfig().descriptor().getProperty(InboxFolderService.Config.FOLDERS));
		configure(inboxConfig(), InboxFolderService.Config.FOLDERS, ExprFormat.INSTANCE.getValue("folders",
			"[\"../evil\", \"..\", \"a/b\", \"a\\\\b\", \"\", \"Good\"].map(name -> { \"name\": $name, \"target\": \"x/inbox\" })"));
		try {
			start();
			awaitExists(folder("Good"));
			Thread.sleep(3 * CHECK_INTERVAL);
		} finally {
			stop();
			configure(inboxConfig(), InboxFolderService.Config.FOLDERS, folders);
		}
		assertEquals("Nothing is created outside the directory.", Set.of("inbox"), names(_root));
		assertEquals(Set.of("Good"), names(_inbox));
		assertLogged(1, "../evil");
		assertLogged(5, "not a safe name");
	}

	/** Symbolic links lead nowhere: neither a file, nor the folder of an area, nor that of the refused files. */
	public void testLinksAreNotFollowed() throws Exception {
		Path outside = Files.createDirectory(_root.resolve("outside"));
		put(outside.resolve("secret.pdf"), FilingFixture.pdf("Secret"));
		Files.createDirectory(folder(HOME));
		Files.createSymbolicLink(folder(HOME).resolve("link.pdf"), outside.resolve("secret.pdf"));
		Files.createSymbolicLink(rejected(HOME), outside);
		Files.createSymbolicLink(folder(WORK), outside);
		put(folder(HOME).resolve("large.zip"), new byte[(int) MAX_FILE_SIZE + 1]);
		Path marker = folder(HOME).resolve("real.pdf");
		put(marker, FilingFixture.pdf("Real"));

		start();

		awaitGone(marker);
		await("The refused file cannot be moved.", () -> logged("could not be moved") > 0);
		Thread.sleep(3 * CHECK_INTERVAL);
		assertEquals(1, documents());
		assertEquals(Set.of("link.pdf", "rejected", "large.zip"), names(folder(HOME)));
		assertEquals(Set.of("secret.pdf"), names(outside));
		assertLogged(1, "could not be moved");
		assertLogged(1, "Checking the folder '" + folder(WORK) + "' failed.");
	}

	/** Files that are not for the application are left alone. */
	public void testIgnoredFiles() throws Exception {
		Files.createDirectory(folder(HOME));
		put(_inbox.resolve("scan.pdf"), FilingFixture.pdf("Of nobody"));
		Path sub = Files.createDirectory(folder(HOME).resolve("sub"));
		put(sub.resolve("scan.pdf"), FilingFixture.pdf("Below"));
		Files.createFile(folder(HOME).resolve("empty.pdf"));
		for (String name : List.of("scan.pdf.part", "scan.TMP", ".hidden.pdf", "Thumbs.db")) {
			put(folder(HOME).resolve(name), FilingFixture.pdf(name));
		}
		Path marker = folder(HOME).resolve("real.pdf");
		put(marker, FilingFixture.pdf("Real"));

		start();

		awaitGone(marker);
		assertEquals(1, documents());
		assertEquals(Set.of("sub", "empty.pdf", "scan.pdf.part", "scan.TMP", ".hidden.pdf", "Thumbs.db"),
			names(folder(HOME)));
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
		awaitExists(folder(HOME));

		Files.move(_inbox, _root.resolve("away"));
		await("The missing directory is logged again.", () -> logged("is missing") == 2);
		Files.move(_root.resolve("away"), _inbox);
		Path file = folder(HOME).resolve("scan.pdf");
		put(file, FilingFixture.pdf("Back"));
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
		List<Thread> threads = threads();
		assertEquals(1, threads.size());
		stop();
		// The executor reports its end an instant before its thread is gone.
		threads.get(0).join(1000);
		assertFalse("The thread ends with the service.", threads.get(0).isAlive());
		assertFalse(threadRuns());
	}

	/**
	 * The same scan in the folders of two areas is a document of each: who works in the one may not see
	 * that of the other, so nothing may vanish.
	 */
	public void testSameFileInTwoAreas() throws Exception {
		start();
		awaitExists(folder(WORK));
		byte[] content = FilingFixture.pdf("For both");
		put(folder(HOME).resolve("scan.pdf"), content);
		put(folder(WORK).resolve("scan.pdf"), content);
		awaitGone(folder(HOME).resolve("scan.pdf"));
		awaitGone(folder(WORK).resolve("scan.pdf"));

		assertEquals(1, ((List<?>) eval(_anna, "all(`scriniarius:Document`).toList()")).size());
		assertEquals(1, ((List<?>) eval(_ben, "all(`scriniarius:Document`).toList()")).size());
	}

	/** Two copies of a scan that are ready in the same check become one document. */
	public void testCopiesInOneCheck() throws Exception {
		Files.createDirectory(folder(HOME));
		put(folder(HOME).resolve("a.pdf"), FilingFixture.pdf("Copy"));
		put(folder(HOME).resolve("b.pdf"), FilingFixture.pdf("Copy"));

		start();

		awaitGone(folder(HOME).resolve("a.pdf"));
		awaitGone(folder(HOME).resolve("b.pdf"));
		assertEquals(1, documents());
		assertLogged(0, "");
	}

	/**
	 * The extension tells what a file is, in upper case as well, as for a file sent over WebDAV
	 * without a type. A file without one is what its content says. The language, in which the inbox
	 * has another name, does not matter.
	 */
	public void testExtensionTellsTheType() throws Exception {
		Locale before = FilingFixture.root().getLanguage();
		setLanguageOfRoot(Locale.GERMAN);
		try {
			start();
			awaitExists(folder(WORK));
			put(folder(WORK).resolve("SCAN0001.PDF"), FilingFixture.pdf("Upper case"));
			put(folder(WORK).resolve("SCAN0002.png"), Base64.getDecoder().decode(
				"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="));
			awaitGone(folder(WORK).resolve("SCAN0001.PDF"));
			awaitGone(folder(WORK).resolve("SCAN0002.png"));
			assertEquals(2, documents());
			assertFalse(Files.exists(rejected(WORK)));

			put(folder(WORK).resolve("SCAN0003"), FilingFixture.pdf("No extension"));
			awaitGone(folder(WORK).resolve("SCAN0003"));
			put(folder(WORK).resolve("NOTES"), "No extension".getBytes(StandardCharsets.UTF_8));
			awaitGone(folder(WORK).resolve("NOTES"));
			assertEquals(4, documents());
			assertFalse(Files.exists(rejected(WORK)));
			assertEquals(List.of("NOTES", "SCAN0001.PDF", "SCAN0002.png", "SCAN0003.pdf"),
				eval(_ben, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label()).toList().sort()"));
		} finally {
			setLanguageOfRoot(before);
		}
	}

	/**
	 * Any file is taken unchanged, with the date its name begins with; the language model is not asked. What a
	 * program has not finished stays where it is.
	 */
	public void testAnyFile() throws Exception {
		int requests = ScriptedProvider.requests().size();
		start();
		awaitExists(folder(WORK));
		byte[] content = { 3, -39, -94, -102, 0, 13, 10 };
		put(folder(WORK).resolve("download.zip.crdownload"), content);
		put(folder(WORK).resolve("2026-12-24_xmastree.dwg"), content);
		awaitGone(folder(WORK).resolve("2026-12-24_xmastree.dwg"));

		assertEquals(List.of("xmastree; 2026-12-24; " + Base64.getEncoder().encodeToString(content)),
			eval(_ben, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#name`) + '; '"
				+ " + dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`)) + '; '"
				+ " + base64Encode($d.get(`scriniarius:Document#file`)))"));
		assertEquals(Set.of("download.zip.crdownload"), names(folder(WORK)));
		FilingFixture.awaitRead();
		assertEquals(requests, ScriptedProvider.requests().size());
	}

	/** Office and text files are taken as well; the lock file beside an open one stays where it is. */
	public void testOfficeFiles() throws Exception {
		OfficeSamples.configure(OfficeSamples.program(_root, FilingFixture.pdf("Converted")).toString(), 60_000);
		try {
			start();
			awaitExists(folder(WORK));
			put(folder(WORK).resolve("~$letter.docx"), new byte[160]);
			put(folder(WORK).resolve("letter.docx"), OfficeSamples.file("docx", "Zebra"));
			put(folder(WORK).resolve("notes.txt"), "Größe".getBytes(StandardCharsets.UTF_8));
			awaitGone(folder(WORK).resolve("letter.docx"));
			awaitGone(folder(WORK).resolve("notes.txt"));
			put(folder(WORK).resolve("bill.xml"), InvoiceSamples.content(InvoiceSamples.UBL));
			awaitGone(folder(WORK).resolve("bill.xml"));
			assertEquals(3, documents());
			assertEquals(Set.of("~$letter.docx"), names(folder(WORK)));
			// With this program.
			FilingFixture.awaitRead();
		} finally {
			OfficeSamples.configureDefault();
		}
	}

	private static void setLanguageOfRoot(Locale language) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			FilingFixture.root().setLanguage(language);
			tx.commit();
		}
	}

	private static boolean threadRuns() {
		return !threads().isEmpty();
	}

	private static List<Thread> threads() {
		return Thread.getAllStackTraces().keySet().stream().filter(thread -> thread.getName().equals(THREAD)).toList();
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

	/** While the application is maintained, the files stay in the folder, and are taken afterwards. */
	public void testMaintenance() throws Exception {
		start();
		awaitExists(folder(HOME));
		Path file = folder(HOME).resolve("scan.pdf");
		MaintenanceWindowManager.getInstance().enterMaintenanceWindow();
		try {
			put(file, FilingFixture.pdf("Waits"));
			ModuleUtil.INSTANCE.restart(KnowledgeBaseFactory.Module.INSTANCE);
			assertTrue(Files.exists(file));
			assertEquals(0, documents());
		} finally {
			MaintenanceWindowManager.getInstance().leaveMaintenanceWindow();
		}
		awaitGone(file);
		assertEquals(1, documents());
		assertEquals(List.of(), entries());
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

	private Path folder(String area) {
		return _inbox.resolve(area);
	}

	private Path rejected(String area) {
		return folder(area).resolve(InboxFolderService.REJECTED);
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

	/** The services of the filing, and the file access. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestInboxFolder.class, WebDavService.Module.INSTANCE,
			MaintenanceWindowManager.Module.INSTANCE);
	}
}
