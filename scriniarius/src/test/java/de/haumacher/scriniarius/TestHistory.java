/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.base.cluster.ClusterManager;
import com.top_logic.base.cluster.ClusterManager.NodeState;
import com.top_logic.basic.LogProtocol;
import com.top_logic.basic.TLID;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.io.blob.BlobStoreService;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.ConnectionPoolRegistry;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.util.ResKey;
import com.top_logic.dob.identifier.DefaultObjectKey;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.KnowledgeBaseFactory;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Revision;
import com.top_logic.knowledge.service.blob.BlobGarbageCollector;
import com.top_logic.knowledge.service.compact.CompactHistoryTask;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.TLAnnotations;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.Resources;
import com.top_logic.util.sched.I18NConstants;
import com.top_logic.util.sched.Scheduler;
import com.top_logic.util.sched.task.Task;
import com.top_logic.util.sched.task.log.TaskLog;
import com.top_logic.util.sched.task.result.TaskResult;
import com.top_logic.util.sched.task.result.TaskResult.ResultType;
import com.top_logic.util.sched.task.schedule.WeeklySchedule;

import de.haumacher.scriniarius.deleted.EntryCleanup;
import de.haumacher.scriniarius.filing.ReadingService;
import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Test for the task "History" as it is configured: what it discards, what it leaves as it is, and that the application goes on
 * afterwards. The time passes by moving the revisions in the database into the past.
 */
@SuppressWarnings("javadoc")
public class TestHistory extends BasicTestCase {

	private static final String TASK = "History";

	/** Larger than what is stored in the database. */
	private static final int LARGE = 300_000;

	private TLObject _area;

	/** The identifiers of all documents the test has created. */
	private final Set<TLID> _created = new LinkedHashSet<>();

	/** What the language model waits for before it answers. */
	private CountDownLatch _answer = new CountDownLatch(0);

	/** Whether a reading was interrupted. */
	private volatile boolean _interrupted;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> {
			try {
				_answer.await();
			} catch (InterruptedException ex) {
				_interrupted = true;
				throw new IllegalStateException("Interrupted", ex);
			}
			return Reply.text(request.tools().isEmpty()
				? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}"
				: "{\"dossiers\": [], \"tags\": [], \"persons\": []}");
		});
		// As at the end of the start of an application: only the one running node may discard history.
		ClusterManager.getInstance().setNodeState(NodeState.RUNNING);
		// The restart starts them again, and with them what waits until all services run.
		ModuleUtil.INSTANCE.setApplicationServices(
			List.of(ReadingService.Module.INSTANCE, EntryCleanup.Module.INSTANCE, Scheduler.Module.INSTANCE));
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
	}

	@Override
	protected void tearDown() throws Exception {
		_answer.countDown();
		FilingFixture.awaitRead();
		if (MaintenanceWindowManager.isMaintenanceActive()) {
			MaintenanceWindowManager.getInstance().leaveMaintenanceWindow();
		}
		ModuleUtil.INSTANCE.setApplicationServices(null);
		super.tearDown();
	}

	/** Once a week, 90 days are kept. */
	public void testConfiguration() {
		CompactHistoryTask.Config<?> config = (CompactHistoryTask.Config<?>) Scheduler.getSchedulerInstance().getTaskConfiguration(task());
		assertEquals(90, ChronoUnit.DAYS.between(Instant.EPOCH, Instant.ofEpochMilli(config.getRetentionPeriod())));
		assertTrue(config.isNeedingMaintenanceMode());
		assertEquals(1, config.getSchedules().size());
		assertEquals(WeeklySchedule.class, config.getSchedules().get(0).getImplementationClass());
		ResKey label = I18NConstants.TASK_NAMES.key(TASK);
		assertEquals("History", Resources.getInstance(Locale.ENGLISH).getString(label));
		assertEquals("Historie", Resources.getInstance(Locale.GERMAN).getString(label));
	}

	/**
	 * What was replaced or deleted before the cut is gone, with its files. The state at the cut and all later ones are
	 * what they were.
	 */
	public void testCut() throws Exception {
		String dossier = "House";
		FilingFixture.dossiers(_area, List.of(dossier));
		create("Small", file("small 1", 0));
		create("Large", file("large 1", LARGE));
		create("Untouched", file("untouched", LARGE));
		create("Deleted long ago", file("deleted long ago", 0));
		create("Large deleted long ago", file("large deleted long ago", LARGE));
		create("Deleted lately", file("deleted lately", LARGE));
		create("Deleted lately, too", file("deleted lately, too", 0));
		change("d -> $d.set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`))", byName("Deleted lately"));
		replace("Small", file("small 2", 0));
		replace("Large", file("large 2", LARGE));
		delete("Deleted long ago");
		delete("Large deleted long ago");
		// A neighbour of what is restored later has changed before the cut.
		change("all(`scriniarius:Dossier`).singleElement().set(`scriniarius:Dossier#name`, 'Home')");
		TLObject untouched = byName("Untouched");
		Object added = untouched.tValueByName("added");
		String version = version("Untouched");
		assertEquals(List.of("Large deleted long ago", "Deleted long ago"), deleted());
		Revision cut = HistoryUtils.getLastRevision();
		daysPass(91);

		replace("Small", file("small 3", 0));
		replace("Large", file("large 3", LARGE));
		create("Late", file("late", 0));
		delete("Deleted lately");
		delete("Deleted lately, too");
		Date since = new Date();
		create("Latest", file("latest", 0));

		long last = HistoryUtils.getLastRevision().getCommitNumber();
		Map<Long, String> before = states(cut.getCommitNumber(), last);
		Map<String, Object> present = documents();
		Set<String> blobs = blobs();
		assertTrue(contains("(deleted long ago)"));
		assertTrue(contains("(small 1)"));
		assertEquals(6, blobs.size());

		TaskResult result = discard();

		assertEquals(ResultType.SUCCESS, result.getResultType());
		assertEquals(cut.getCommitNumber(), firstRevision());
		assertEquals("The restart leaves the maintenance window.", false, MaintenanceWindowManager.isMaintenanceActive());
		assertEquals(before, states(cut.getCommitNumber(), last));
		assertEquals(present, documents());
		assertEquals(added, byName("Untouched").tValueByName("added"));
		assertEquals("No file manager takes it for changed.", version, version("Untouched"));
		for (String gone : List.of("small 1", "large 1", "deleted long ago", "large deleted long ago")) {
			assertFalse(gone, contains("(" + gone + ")"));
		}
		for (String kept : List.of("small 2", "small 3", "late", "deleted lately, too")) {
			assertTrue(kept, contains("(" + kept + ")"));
		}

		// The files that were replaced or deleted before the cut are gone after the next night.
		assertEquals(blobs, blobs());
		collectBlobs();
		assertEquals("large 1 and large deleted long ago", blobs.size() - 2, blobs().size());
		assertEquals(before, states(cut.getCommitNumber(), last));
		assertEquals(present, documents());

		// The list has what can be restored, and nothing else is stored.
		assertEquals(List.of("Deleted lately, too", "Deleted lately"), deleted());
		await("The other entries are deleted.", () -> size("all(`scriniarius:DeletedDocument`)") == 2);
		change("area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[1])", _area);
		assertEquals(List.of("Deleted lately, too"), deleted());
		assertEquals("(deleted lately)", text(byName("Deleted lately")));
		assertEquals("[Home]", eval("d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`))",
			byName("Deleted lately")).toString());
		assertTrue("It was added long before.", ((Date) byName("Deleted lately").tValueByName("added")).before(since));

		assertEquals(List.of("Latest"), eval("area -> since -> scriniariusAddedSince($area, $since).map(d -> $d.get(`scriniarius:Document#name`))",
			_area, since));
	}

	/** What is created before the cut keeps its order. */
	public void testOrder() throws Exception {
		List<String> names = new ArrayList<>();
		for (int n = 1; n <= 5; n++) {
			names.add("Document " + n);
			create("Document " + n, FilingFixture.pdf("same name " + n));
			change("d -> $d.set(`scriniarius:Document#documentDate`, null)", byName("Document " + n));
		}
		change("all(`scriniarius:Document`).foreach(d -> $d.set(`scriniarius:Document#paperLocation`, 'Shelf'))");
		String byAdded = "all(`scriniarius:Document`).toList().sort((d -> $d.get(`scriniarius:Document#added`)).comparator())"
			+ ".map(d -> $d.get(`scriniarius:Document#name`))";
		assertEquals(names, eval(byAdded));
		change("all(`scriniarius:Document`).foreach(d -> $d.set(`scriniarius:Document#name`, 'Letter'))");
		Map<String, String> files = files();
		assertEquals(Set.of("Letter.pdf", "Letter (2).pdf", "Letter (3).pdf", "Letter (4).pdf", "Letter (5).pdf"), files.keySet());
		assertEquals("In the inbox, the newest has the name, and the others are counted by their age.",
			List.of("(same name 5)", "(same name 1)", "(same name 4)"),
			List.of(files.get("Letter.pdf"), files.get("Letter (2).pdf"), files.get("Letter (5).pdf")));
		daysPass(100);
		change("all(`scriniarius:Document`).foreach(d -> $d.set(`scriniarius:Document#paperLocation`, 'Box'))");

		discard();

		assertEquals(files, files());
		assertEquals("The earlier one is still the original.", List.of("(same name 1)", "(same name 2)", "(same name 3)", "(same name 4)", "(same name 5)"),
			((List<?>) eval("all(`scriniarius:Document`).toList().sort((d -> $d.get(`scriniarius:Document#added`)).comparator())"))
				.stream().map(d -> text((TLObject) d)).toList());
	}

	/** An administrator discards everything up to now: the list is empty, and the maintenance window stays. */
	public void testCutByHand() throws Exception {
		create("Deleted", file("deleted by hand", LARGE));
		create("Present", file("present by hand", LARGE));
		delete("Deleted");
		assertEquals(List.of("Deleted"), deleted());

		MaintenanceWindowManager.getInstance().enterMaintenanceWindow();
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		eval("databaseCompactHistory(now())");
		// The application was ended before it could clean up: what cannot be restored is not offered.
		assertEquals(1, size("all(`scriniarius:DeletedDocument`)"));
		assertEquals(List.of(), deleted());
		eval("databaseRestartPersistency()");
		awaitRestart(kb);
		await("The entry is deleted.", () -> size("all(`scriniarius:DeletedDocument`)") == 0);

		assertTrue(MaintenanceWindowManager.isMaintenanceActive());
		assertEquals("(present by hand)", text(byName("Present")));
		MaintenanceWindowManager.getInstance().leaveMaintenanceWindow();
		collectBlobs();
		assertEquals(1, blobs().size());
		delete("Present");
		assertEquals(List.of("Present"), deleted());
		change("area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
		assertEquals("(present by hand)", text(byName("Present")));
	}

	/** A document being read is read again, and what is added afterwards is read as before, without anybody doing something. */
	public void testReadingGoesOn() throws Exception {
		_answer = new CountDownLatch(1);
		TLObject cutOff = create("Cut off", file("cut off", 0));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", cutOff);
		await("It is being read.", () -> "reading".equals(state("Cut off")));

		discard();

		assertTrue(ReadingService.Module.INSTANCE.isActive());
		assertFalse("An interrupt might close the files of the database.", _interrupted);
		await("It is read again, while the former reading still waits.",
			() -> "reading".equals(state("Cut off")) && readingThreads() == 2);
		_answer.countDown();
		await("The former reading ends.", () -> readingThreads() == 1);
		create("Added later", file("added later", 0));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", byName("Added later"));
		FilingFixture.awaitRead();
		assertEquals(2, size("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Read by the model')"));
	}

	/**
	 * The answers of the language model are recorded by the engine, apart from the documents, and stay. In an urgent
	 * case, an administrator deletes them with the script of doc/debian.md.
	 */
	public void testRecordedAnswers() throws Exception {
		TLObject document = create("Secret", file("secret", 0));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", document);
		FilingFixture.awaitRead();
		String recorded = "all(`tl.ai.execution:AgentSession`).filter(s -> $s.get(`tl.ai.execution:AgentSession#title`)"
			+ ".stringStartsWith('ai.chat'))";
		assertTrue(size(recorded) > 0);

		change(recorded + ".foreach(s -> aiSessionDelete($s))");
		assertEquals(0, size(recorded));
	}

	// ---------------------------------------------------------------------------------------------

	private static long readingThreads() {
		return Thread.getAllStackTraces().keySet().stream().filter(thread -> "document-reading".equals(thread.getName())).count();
	}

	private static Task task() {
		return Scheduler.getSchedulerInstance().getTaskByName(TASK);
	}

	/** Runs the task as an administrator does on the page of the scheduler, up to the end of the restart. */
	private TaskResult discard() throws Exception {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		Scheduler.getSchedulerInstance().startTask(task());
		awaitRestart(kb);
		await("The maintenance window ends.", () -> !MaintenanceWindowManager.isMaintenanceActive());
		await("The scheduler has the result.", () -> result() != null);
		return result();
	}

	/** Of the last run; <code>null</code> also as long as the restarted scheduler has not attached the log to the task yet. */
	private static TaskResult result() {
		TaskLog log = task() == null ? null : task().getLog();
		if (log == null) {
			return null;
		}
		return log.getCurrentResult() != null ? log.getCurrentResult() : log.getLastResult();
	}

	private void awaitRestart(KnowledgeBase before) throws Exception {
		await("The persistency layer is restarted.", () -> isRestarted(before));
		HistoryUtils.updateSessionRevision();
		_area = FilingFixture.area();
	}

	private static boolean isRestarted(KnowledgeBase before) {
		if (!KnowledgeBaseFactory.Module.INSTANCE.isActive() || !ModuleUtil.INSTANCE.isRunning()) {
			return false;
		}
		try {
			KnowledgeBase now = PersistencyLayer.getKnowledgeBase();
			return now != null && now != before;
		} catch (IllegalStateException ex) {
			// It was stopped just now.
			return false;
		}
	}

	/** Moves everything that has happened so far into the past, as a night would do with many of them. */
	private static void daysPass(int days) throws Exception {
		long millis = days * 24L * 60 * 60 * 1000;
		ConnectionPool pool = ConnectionPoolRegistry.getDefaultConnectionPool();
		PooledConnection connection = pool.borrowWriteConnection();
		try {
			try (PreparedStatement update = connection.prepareStatement("UPDATE \"REVISION\" SET \"date\" = \"date\" - ? WHERE \"date\" > ?")) {
				update.setLong(1, millis);
				update.setLong(2, millis);
				assertTrue(update.executeUpdate() > 0);
			}
			connection.commit();
		} finally {
			pool.releaseWriteConnection(connection);
		}
		try (Stream<Path> files = blobFiles()) {
			for (Path file : files.toList()) {
				Files.setLastModifiedTime(file, FileTime.from(Files.getLastModifiedTime(file).toInstant().minus(days, ChronoUnit.DAYS)));
			}
		}
	}

	private static long firstRevision() {
		return HistoryUtils.getHistoryManager().getFirstRevision();
	}

	/** The documents with all their values in each revision of the given range. */
	private Map<Long, String> states(long from, long to) throws IOException {
		Map<Long, String> result = new TreeMap<>();
		HistoryUtils.updateSessionRevision();
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		String table = TLAnnotations.getTable((TLClass) TLModelUtil.findType("scriniarius:Document"));
		for (long commit = from; commit <= to; commit++) {
			Map<String, String> state = new TreeMap<>();
			for (TLID id : _created) {
				KnowledgeItem document = kb.resolveObjectKey(
					new DefaultObjectKey(HistoryUtils.getTrunk().getBranchId(), commit, kb.getMORepository().getMetaObject(table), id));
				if (document != null) {
					state.put(id.toString(), snapshot(document.getWrapper()).toString());
				}
			}
			result.put(Long.valueOf(commit), state.toString());
		}
		return result;
	}

	private static Map<String, Object> documents() throws IOException {
		Map<String, Object> result = new TreeMap<>();
		for (Object document : (Collection<?>) eval("all(`scriniarius:Document`).toList()")) {
			result.put((String) ((TLObject) document).tValueByName("name"), snapshot((TLObject) document));
		}
		return result;
	}

	private static Map<String, Object> snapshot(TLObject object) throws IOException {
		Map<String, Object> result = new TreeMap<>();
		for (TLStructuredTypePart part : object.tType().getAllParts()) {
			Object value = object.tValue(part);
			if (value instanceof BinaryData file) {
				value = file.getName() + ":" + Arrays.hashCode(content(file));
			} else if (value instanceof TLObject other) {
				value = other.tIdLocal();
			} else if (value instanceof Collection<?> values) {
				value = values.stream().map(x -> x instanceof TLObject other ? String.valueOf(other.tIdLocal()) : String.valueOf(x)).sorted().toList();
			}
			result.put(part.getName(), value);
		}
		return result;
	}

	private static byte[] content(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		}
	}

	/** Whether a column with binary values has the given text anywhere in the database. */
	private static boolean contains(String text) throws Exception {
		byte[] wanted = text.getBytes(StandardCharsets.ISO_8859_1);
		ConnectionPool pool = ConnectionPoolRegistry.getDefaultConnectionPool();
		PooledConnection connection = pool.borrowReadConnection();
		try {
			List<String[]> columns = new ArrayList<>();
			try (PreparedStatement select = connection.prepareStatement(
				"SELECT TABLE_NAME, COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE DATA_TYPE = 'BINARY LARGE OBJECT'");
					ResultSet rows = select.executeQuery()) {
				while (rows.next()) {
					columns.add(new String[] { rows.getString(1), rows.getString(2) });
				}
			}
			assertFalse(columns.isEmpty());
			for (String[] column : columns) {
				try (PreparedStatement select = connection.prepareStatement(
					"SELECT \"" + column[1] + "\" FROM \"" + column[0] + "\" WHERE \"" + column[1] + "\" IS NOT NULL");
						ResultSet rows = select.executeQuery()) {
					while (rows.next()) {
						if (new String(rows.getBytes(1), StandardCharsets.ISO_8859_1).contains(new String(wanted, StandardCharsets.ISO_8859_1))) {
							return true;
						}
					}
				}
			}
			return false;
		} finally {
			pool.releaseReadConnection(connection);
		}
	}

	/** Only the directory of the blobs: beside it, other services write and delete files at any time. */
	private static Stream<Path> blobFiles() throws IOException {
		Path root = Path.of("target/test-app-data/var/blobs");
		return Files.isDirectory(root) ? Files.walk(root).filter(Files::isRegularFile) : Stream.empty();
	}

	private static Set<String> blobs() throws IOException {
		try (Stream<Path> files = blobFiles()) {
			return new TreeSet<>(files.map(Path::toString).toList());
		}
	}

	/** What the engine does every night. */
	private static void collectBlobs() throws Exception {
		BlobGarbageCollector.newInstance((DBKnowledgeBase) PersistencyLayer.getKnowledgeBase()).collect(
			BlobStoreService.getInstance().getDefaultStore(), java.time.Duration.ZERO, Instant.now(), new LogProtocol(TestHistory.class));
	}

	/** The files of the inbox by name, as a file manager sees them, with their texts. */
	private Map<String, String> files() {
		HistoryUtils.updateSessionRevision();
		return TLContextManager.inPersonContext(FilingFixture.root(), () -> {
			WebDavService files = WebDavService.getInstance();
			Map<String, String> result = new TreeMap<>();
			for (WebDavService.Node node : files.children(files.folder("inbox"))) {
				result.put(node.getName(), text((TLObject) node.getModel()));
			}
			return result;
		});
	}

	private static String version(String name) {
		HistoryUtils.updateSessionRevision();
		return TLContextManager.inPersonContext(FilingFixture.root(), () -> {
			WebDavService files = WebDavService.getInstance();
			return files.children(files.folder("inbox")).stream().filter(node -> node.getName().startsWith(name))
				.map(node -> node.getVersion() + " " + node.getModified().getTime()).findFirst().orElseThrow();
		});
	}

	private static BinaryData file(String text, int size) {
		byte[] pdf = FilingFixture.pdf(text);
		return data(Arrays.copyOf(pdf, Math.max(pdf.length, size)), text);
	}

	private static BinaryData data(byte[] content, String text) {
		return BinaryDataFactory.createBinaryData(content, "application/pdf", text + ".pdf");
	}

	private TLObject create(String name, byte[] content) {
		return create(name, data(content, name));
	}

	private TLObject create(String name, BinaryData file) {
		TLObject result = (TLObject) change("""
			area -> name -> file -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, $name)
			  ..set(`scriniarius:Document#file`, $file)..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)""",
			_area, name, file);
		_created.add(result.tIdLocal());
		return result;
	}

	private static void replace(String name, BinaryData file) {
		change("d -> file -> $d.set(`scriniarius:Document#file`, $file)", byName(name), file);
	}

	private static void delete(String name) {
		change("d -> $d.delete()", byName(name));
	}

	/** What is written in the file of a document, in parentheses. */
	private static String text(TLObject document) {
		try {
			String content = new String(content((BinaryData) document.tValueByName("file")), StandardCharsets.ISO_8859_1);
			int start = content.indexOf("Td (") + 3;
			return content.substring(start, content.indexOf(")", start) + 1);
		} catch (IOException ex) {
			throw new AssertionError(ex);
		}
	}

	private static String state(String name) {
		return ((TLClassifier) byName(name).tValueByName("filingState")).getName();
	}

	private List<?> deleted() {
		return (List<?>) eval("area -> scriniariusDeletedDocuments($area, 10).map(x -> $x.get(`scriniarius:DeletedDocument#name`))", _area);
	}

	private static int size(String objects) {
		return ((Number) eval(objects + ".size()")).intValue();
	}

	private static TLObject byName(String name) {
		return (TLObject) eval("name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).singleElement()", name);
	}

	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	private static Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private static void await(String message, BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 60_000;
		while (!condition.getAsBoolean()) {
			assertTrue(message, System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	/** The services the task restarts, and those it needs. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestHistory.class, WebDavService.Module.INSTANCE, EntryCleanup.Module.INSTANCE,
			MaintenanceWindowManager.Module.INSTANCE, Scheduler.Module.INSTANCE, AgentExecutionStore.Module.INSTANCE);
	}
}
