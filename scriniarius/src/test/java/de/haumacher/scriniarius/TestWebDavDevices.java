/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.WebDavClient.Answer;
import de.haumacher.scriniarius.webdav.WebDavService;
import de.haumacher.scriniarius.webdav.WebDavTime;

/**
 * Several devices work on the same file over the file access, with the requests that programs send:
 * no change is lost unnoticed, and the document survives however a program saves.
 */
public class TestWebDavDevices extends BasicTestCase {

	private static final String ANNA = "webdav-test-anna";

	private static final String BERT = "webdav-test-bert";

	private static final String DOSSIERS = WebDavClient.BASE + "/Archiv/dossiers";

	private static final String HOUSE = DOSSIERS + "/House/";

	private static final String TAX = DOSSIERS + "/Tax/";

	private static final String INBOX = WebDavClient.BASE + "/Archiv/inbox/";

	private static final String FILE = "Passwords.kdbx";

	private static final String TEMPORARY = FILE + ".tmp";

	private static final String BACKUP = FILE + ".bak";

	private static final String OLD = "The old content";

	private static final String NEW = "The new content";

	private static final Duration MINUTE = Duration.ofSeconds(61);

	private static final Duration HOUR = Duration.ofMinutes(61);

	private static final Pattern TOKEN = Pattern.compile("<(opaquelocktoken:[^>]+)>");

	private WebDavClient _annas;

	private WebDavClient _berts;

	private String _token;

	private String _bertsToken;

	private String _readToken;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read\", \"kind\": \"letter\", \"text\": \"Some text\"}"
			: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		Person anna = FilingFixture.account(ANNA);
		Person bert = FilingFixture.account(BERT);
		HistoryUtils.updateSessionRevision();
		_annas = new WebDavClient(ANNA);
		_berts = new WebDavClient(BERT);
		_token = token(anna, WebDavService.WRITE_PERMISSION);
		_readToken = token(anna, WebDavService.READ_PERMISSION);
		_bertsToken = token(bert, WebDavService.WRITE_PERMISSION);
		restart();
		// The first use of a token is recorded.
		assertEquals(200, send("OPTIONS", INBOX, Map.of(), "")._status);
		reset();
	}

	@Override
	protected void tearDown() throws Exception {
		WebDavTime.reset();
		FilingFixture.awaitRead();
		super.tearDown();
	}

	/** An archive with the file in the dossier "House". */
	private void reset(String... further) throws Exception {
		restart();
		FilingFixture.clearArchive();
		FilingFixture.dossiers(List.of("House", "Tax"));
		HistoryUtils.updateSessionRevision();
		assertStatus(201, put(HOUSE + FILE, OLD));
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), """
			further -> {
			  tag = new(`scriniarius:Tag`)..set(`scriniarius:Tag#area`, scriniariusAreas().firstElement())..set(`scriniarius:Tag#name`, "important");
			  document = all(`scriniarius:Document`).singleElement();
			  $document.set(`scriniarius:Document#tags`, [$tag]);
			  $document.set(`scriniarius:Document#notes`, "A note");
			  $document.set(`scriniarius:Document#dossiers`, concat($document.get(`scriniarius:Document#dossiers`),
			    all(`scriniarius:Dossier`).filter(d -> $further.containsElement($d.get(`scriniarius:Dossier#name`)))).toSet());
			}""", List.of(further));
		HistoryUtils.updateSessionRevision();
		// So that the name counts under which the application shows the file.
		restart();
	}

	private static void restart() throws Exception {
		ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		WebDavTime.reset();
	}

	// ---------------------------------------------------------------------------------------------
	// Saving only if unchanged
	// ---------------------------------------------------------------------------------------------

	/** Of two devices that have read the same file, the second to save is told of the first. */
	public void testSecondSaveIsRefused() throws Exception {
		String tag = tag(HOUSE + FILE);
		assertStatus(204, put(HOUSE + FILE, "First", "If-Match", tag));
		Answer refused = put(HOUSE + FILE, "Second", "If-Match", tag);
		assertStatus(412, refused);
		assertTrue(refused._body.toString(), refused._body.toString().startsWith("The file is not as the program expects it"));
		assertDocument("First", "House");

		assertStatus(204, put(HOUSE + FILE, "Second", "If-Match", tag(HOUSE + FILE)));
		assertDocument("Second", "House");

		for (String method : List.of("DELETE", "MOVE")) {
			assertStatus(412, send(method, HOUSE + FILE, Map.of("If-Match", tag, "Destination", TAX + FILE), ""));
		}
		assertStatus(412, put(HOUSE + FILE, "Third", "If", "([" + tag + "])"));
		assertStatus(412, put(HOUSE + FILE, "Third", "If-None-Match", "*"));
		assertStatus(412, put(HOUSE + "New.kdbx", "Third", "If-Match", "*"));
		assertDocument("Second", "House");
		assertStatus(204, put(HOUSE + FILE, "Third", "If", "<http://localhost" + HOUSE + FILE + "> ([" + tag(HOUSE + FILE) + "])"));
		assertStatus(204, put(HOUSE + FILE, "Fourth", "If-Match", "*"));
		assertDocument("Fourth", "House");
	}

	/** Of two saves at the same moment, exactly one succeeds, also through different dossiers. */
	public void testSavesAtTheSameMoment() throws Exception {
		reset("Tax");
		ExecutorService devices = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 15; round++) {
				String tag = tag(HOUSE + FILE);
				List<Answer> answers = together(devices, List.of(HOUSE + FILE, TAX + FILE), Map.of("If-Match", tag));
				int first = answers.get(0)._status;
				int second = answers.get(1)._status;
				assertEquals(first + " " + second, 204 + 412, first + second);
				assertDocument(first == 204 ? HOUSE + FILE : TAX + FILE, "House", "Tax");
				assertStatus(204, put(HOUSE + FILE, "Round " + round));

				String created = HOUSE + "New" + round + ".kdbx";
				answers = together(devices, List.of(created, created), Map.of("If-None-Match", "*"));
				assertEquals("Only one creates the file.", 201 + 412, answers.get(0)._status + answers.get(1)._status);
				assertEquals(2, count());
				assertStatus(204, send("DELETE", created, Map.of(), ""));
			}
		} finally {
			devices.shutdown();
		}
	}

	/** Stores its address under each of the given addresses, at the same moment. */
	private List<Answer> together(ExecutorService devices, List<String> uris, Map<String, String> headers) throws Exception {
		CyclicBarrier together = new CyclicBarrier(uris.size());
		List<Future<Answer>> answers = new ArrayList<>();
		for (String uri : uris) {
			byte[] content = uri.getBytes(StandardCharsets.UTF_8);
			Callable<Answer> save = () -> _annas.send(_token, "PUT", uri, headers, content.length, new ByteArrayInputStream(content) {
				@Override
				public synchronized int read(byte[] buffer, int offset, int length) {
					if (available() > 0) {
						await(together);
					}
					return super.read(buffer, offset, length);
				}
			});
			answers.add(devices.submit(save));
		}
		List<Answer> result = new ArrayList<>();
		for (Future<Answer> answer : answers) {
			result.add(answer.get());
		}
		return result;
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await();
		} catch (InterruptedException | BrokenBarrierException ex) {
			throw new AssertionError(ex);
		}
	}

	/** What is entered in the application is no conflict, however small a change of the file is one. */
	public void testTagDependsOnContent() throws Exception {
		String before = tag(HOUSE + FILE);
		change("d -> $d..set(`scriniarius:Document#tags`, [])..set(`scriniarius:Document#name`, 'Passwords')..set(`scriniarius:Document#notes`, 'New')");
		assertEquals(before, tag(HOUSE + FILE));
		assertEquals(304, send("GET", HOUSE + FILE, Map.of("If-None-Match", "\"x\", " + before), "")._status);

		// The same size and the same end: the fingerprint of the document stays.
		String end = "x".repeat(200);
		Answer stored = put(HOUSE + FILE, "1" + end, "If-Match", before);
		assertStatus(204, stored);
		Object fingerprint = document("$d.get(`scriniarius:Document#fingerprint`)");
		assertStatus(204, put(HOUSE + FILE, "2" + end));
		assertEquals(fingerprint, document("$d.get(`scriniarius:Document#fingerprint`)"));
		assertStatus(412, put(HOUSE + FILE, "3" + end, "If-Match", stored._headers.get("ETag")));
	}

	/** A program can save again with the tag of the answer. */
	public void testTagInTheAnswer() throws Exception {
		String tag = null;
		for (String uri : List.of(HOUSE + FILE, HOUSE + "New.kdbx", HOUSE + TEMPORARY, HOUSE + "Empty.kdbx")) {
			tag = put(uri, uri.contains("Empty") ? "" : "First")._headers.get("ETag");
			assertNotNull(uri, tag);
			assertEquals(uri, tag, tag(uri));
			String listed = send("PROPFIND", uri, Map.of("Depth", "0"), "")._body.toString();
			assertTrue(listed, listed.contains("<D:getetag>" + tag.replace("\"", "&quot;") + "<")
				|| listed.contains("<D:getetag>" + tag + "<"));
			Answer second = put(uri, "Second", "If-Match", tag);
			assertTrue(uri + " " + second._status, second._status == 204 || second._status == 201);
			assertEquals(uri, second._headers.get("ETag"), tag(uri));
			assertStatus(204, put(uri, "Third", "If-Match", second._headers.get("ETag")));
			assertEquals(uri, "Third", get(uri));
		}
	}

	/** Of a document with an original, the tag is that of the PDF file shown. */
	public void testShownFileOfAnOriginal() throws Exception {
		String shown = HOUSE + "Passwords.pdf";
		FilingFixture.stopReading();
		try {
			change("d -> $d.set(`scriniarius:Document#original`, "
				+ "binary(name: 'a.txt', data: 'Original', contentType: 'text/plain', encoding: 'utf-8'))");
			shownFile("%PDF-1.4 Page 1");
			assertEquals("a.txt", ((BinaryData) document("$d.get(`scriniarius:Document#original`)")).getName());
			String tag = tag(shown);
			shownFile("%PDF-1.4 Page 2");
			assertStatus(412, put(shown, NEW, "If-Match", tag));
			assertEquals("%PDF-1.4 Page 2", get(shown));
		} finally {
			FilingFixture.clearArchive();
			FilingFixture.startReading();
		}
	}

	private static void shownFile(String content) {
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "file -> all(`scriniarius:Document`).singleElement().set(`scriniarius:Document#file`, $file)",
			BinaryDataFactory.createBinaryData(content.getBytes(StandardCharsets.UTF_8), "application/pdf", "a.pdf"));
	}

	/** Headers that cannot be read are refused with a reason, and nothing changes. */
	public void testMalformedHeaders() throws Exception {
		for (String method : List.of("PUT", "DELETE", "MOVE", "COPY", "LOCK")) {
			for (Map<String, String> header : List.of(Map.of("If", "(<"), Map.of("If-Match", "x"), Map.of("If-None-Match", "\"x"),
				Map.of("If", "(" + "<a>".repeat(9000) + ")"))) {
				Map<String, String> headers = new HashMap<>(header);
				headers.put("Destination", TAX + FILE);
				Answer answer = send(method, HOUSE + FILE, headers, "");
				assertStatus(400, answer);
				assertFalse(answer._body.toString().isEmpty());
			}
		}
		assertStatus(400, send("LOCK", HOUSE + FILE, Map.of(), "<no xml"));
		assertStatus(400, send("UNLOCK", HOUSE + FILE, Map.of(), ""));
		assertStatus(400, send("UNLOCK", HOUSE + FILE, Map.of("Lock-Token", "x"), ""));
		assertDocument(OLD, "House");
		assertStatus(204, put(HOUSE + FILE, NEW));
	}

	/** A file whose sending breaks off is not stored, and leaves nothing behind. */
	public void testBrokenOffUpload() throws Exception {
		for (String name : List.of(FILE, TEMPORARY)) {
			byte[] half = "Half a".getBytes(StandardCharsets.UTF_8);
			assertStatus(400, _annas.send(_token, "PUT", HOUSE + name, Map.of(), 100, new ByteArrayInputStream(half)));
			try {
				_annas.send(_token, "PUT", HOUSE + name, Map.of(), 100, new InputStream() {
					private int _left = 10;

					@Override
					public int read() throws IOException {
						if (_left-- <= 0) {
							throw new IOException("Connection reset");
						}
						return 'x';
					}

					@Override
					public int read(byte[] buffer, int offset, int length) throws IOException {
						buffer[offset] = (byte) read();
						return 1;
					}
				});
				fail("The container is told.");
			} catch (AssertionError ex) {
				assertTrue(String.valueOf(ex.getCause()), ex.getCause() instanceof IOException);
			}
		}
		assertEquals(List.of(), WebDavTime.files());
		assertStatus(404, send("GET", HOUSE + TEMPORARY, Map.of(), ""));
		assertDocument(OLD, "House");
	}

	// ---------------------------------------------------------------------------------------------
	// Locks
	// ---------------------------------------------------------------------------------------------

	/** A lock keeps everybody away who does not name it, in every dossier. */
	public void testLock() throws Exception {
		reset("Tax");
		Answer locked = lock(HOUSE + FILE);
		assertStatus(200, locked);
		assertTrue("Ten minutes, less what the request takes.",
			locked._body.toString().matches("(?s).*<D:timeout>Second-(600|59\\d)<.*"));
		String token = lockToken(locked);

		for (String uri : List.of(HOUSE + FILE, TAX + FILE)) {
			for (WebDavClient client : List.of(_annas, _berts)) {
				String login = client == _annas ? _token : _bertsToken;
				for (String method : List.of("PUT", "DELETE", "MOVE", "LOCK")) {
					Answer answer = client.send(login, method, uri, Map.of("Destination", DOSSIERS + "/House/Other.kdbx"),
						method.equals("PUT") ? NEW : "");
					assertStatus(423, answer);
					assertTrue(answer._body.toString(), answer._body.toString().startsWith("The file is in use"));
				}
				assertEquals(200, client.send(login, "GET", uri, Map.of(), "")._status);
			}
			String own = send("PROPFIND", uri, Map.of("Depth", "0"), "")._body.toString();
			assertTrue(own, own.contains("<D:activelock>") && own.contains(token));
			String others = _berts.send(_bertsToken, "PROPFIND", uri, Map.of("Depth", "0"), "")._body.toString();
			assertTrue(others, others.contains("<D:activelock>") && !others.contains(token));
		}
		// The token is of no use to another account.
		assertStatus(423, _berts.send(_bertsToken, "PUT", HOUSE + FILE, Map.of("If", "(<" + token + ">)"), NEW));
		assertStatus(409, _berts.send(_bertsToken, "UNLOCK", HOUSE + FILE, Map.of("Lock-Token", "<" + token + ">"), ""));
		assertStatus(409, send("UNLOCK", HOUSE + FILE, Map.of("Lock-Token", "<opaquelocktoken:other>"), ""));
		assertDocument(OLD, "House", "Tax");

		assertStatus(204, put(TAX + FILE, "With token", "If", "(<" + token + ">)"));
		assertDocument("With token", "House", "Tax");
		assertStatus(204, send("UNLOCK", HOUSE + FILE, Map.of("Lock-Token", "<" + token + ">"), ""));
		assertFalse(list(HOUSE).contains("activelock"));
		assertStatus(204, put(HOUSE + FILE, NEW));
		assertDocument(NEW, "House", "Tax");
	}

	/** A lock ends by itself, later if it was renewed. */
	public void testLockRunsOut() throws Exception {
		String token = lockToken(lock(HOUSE + FILE));
		WebDavTime.pass(Duration.ofMinutes(9));
		assertStatus(423, put(HOUSE + FILE, NEW));
		Answer renewed = send("LOCK", HOUSE + FILE, Map.of("If", "(<" + token + ">)"), "");
		assertStatus(200, renewed);
		assertEquals(token, lockToken(renewed));
		WebDavTime.pass(Duration.ofMinutes(9));
		assertStatus(423, put(HOUSE + FILE, NEW));
		WebDavTime.pass(MINUTE);
		assertStatus("The device that slept notices it.", 412, put(HOUSE + FILE, "Late", "If", "(<" + token + ">)"));
		assertStatus(204, put(HOUSE + FILE, NEW));
		assertStatus(204, send("UNLOCK", HOUSE + FILE, Map.of("Lock-Token", "<" + token + ">"), ""));

		lock(HOUSE + FILE);
		restart();
		assertStatus(204, put(HOUSE + FILE, "After the restart"));
	}

	/** A lock on a name that is not there goes over to the document that is created. */
	public void testLockOfANewFile() throws Exception {
		Answer locked = lock(HOUSE + "New.kdbx");
		assertStatus(201, locked);
		String token = lockToken(locked);
		assertStatus(423, put(HOUSE + "New.kdbx", "Mine"));
		assertStatus(423, _berts.send(_bertsToken, "PUT", HOUSE + "New.kdbx", Map.of(), "Bert's"));
		assertStatus(201, put(HOUSE + "New.kdbx", "Mine", "If", "(<" + token + ">)"));
		assertStatus(423, _berts.send(_bertsToken, "PUT", HOUSE + "New.kdbx", Map.of(), "Bert's"));
		assertStatus(207, send("PROPPATCH", HOUSE + "New.kdbx", Map.of(),
			"<D:propertyupdate xmlns:D=\"DAV:\"><D:set><D:prop><x xmlns=\"y\">1</x></D:prop></D:set></D:propertyupdate>"));
		assertStatus(204, send("UNLOCK", HOUSE + "New.kdbx", Map.of("Lock-Token", "<" + token + ">"), ""));
		assertStatus(204, _berts.send(_bertsToken, "PUT", HOUSE + "New.kdbx", Map.of(), "Bert's"));

		assertStatus(201, lock(HOUSE + "Never.kdbx"));
		assertStatus(204, send("DELETE", HOUSE + "Never.kdbx", Map.of("If", "(<" + lockToken(lockAgain(HOUSE + "Never.kdbx")) + ">)"), ""));
		assertStatus(201, put(HOUSE + "Never.kdbx", "Something"));
	}

	private Answer lockAgain(String uri) throws Exception {
		Matcher token = TOKEN.matcher(send("PROPFIND", uri, Map.of("Depth", "0"), "")._body.toString()
			.replaceAll("<D:href>(opaquelocktoken:[^<]+)<", "<$1><"));
		assertTrue(token.find());
		return send("LOCK", uri, Map.of("If", "(<" + token.group(1) + ">)"), "");
	}

	/** Folders are not locked, nor is a file for several programs; what an account can hold is limited. */
	public void testOtherLocks() throws Exception {
		String body = "<D:lockinfo xmlns:D=\"DAV:\"><D:lockscope><D:%s/></D:lockscope><D:locktype><D:write/></D:locktype></D:lockinfo>";
		for (String uri : List.of(DOSSIERS + "/House", WebDavClient.BASE + "/")) {
			assertStatus(403, send("LOCK", uri, Map.of("Depth", "infinity"), body.formatted("exclusive")));
		}
		assertStatus(403, send("LOCK", HOUSE + FILE, Map.of(), body.formatted("shared")));
		assertStatus(204, put(HOUSE + FILE, NEW));
		assertEquals(200, send("LOCK", HOUSE + "._" + FILE, Map.of(), "")._status);
		assertStatus(403, _annas.send(_readToken, "LOCK", HOUSE + FILE, Map.of(), ""));

		WebDavTime.lockNames(FilingFixture.account(ANNA), "Archiv/dossiers/House", 999);
		assertStatus(201, _annas.send(_token, "LOCK", HOUSE + "last", Map.of(), ""));
		assertStatus(507, lock(HOUSE + "one-too-many"));
		assertStatus(507, put(HOUSE + "one-too-many", ""));
		assertStatus(201, _berts.send(_bertsToken, "LOCK", HOUSE + "berts", Map.of(), ""));
	}

	// ---------------------------------------------------------------------------------------------
	// Temporary files
	// ---------------------------------------------------------------------------------------------

	/** A temporary file moved or copied onto the document becomes its content, under the same conditions. */
	public void testSaveThroughTemporaryFile() throws Exception {
		for (String temporary : List.of(TEMPORARY, "~" + FILE, ".~lock." + FILE, "Passwords.TMP")) {
			reset("Tax");
			String tag = tag(HOUSE + FILE);
			long commits = commits();
			assertStatus(201, put(HOUSE + temporary, NEW));
			assertEquals(NEW, get(HOUSE + temporary));
			Answer head = send("GET", HOUSE + temporary, Map.of(), "");
			assertEquals("nosniff", head._headers.get("X-Content-Type-Options"));
			assertEquals("sandbox", head._headers.get("Content-Security-Policy"));
			assertEquals("No commit for a temporary file.", commits, commits());

			assertStatus(412, transfer("MOVE", HOUSE + temporary, HOUSE + FILE, "Overwrite", "F"));
			assertStatus(412, transfer("MOVE", HOUSE + temporary, HOUSE + FILE, "If-Match", "\"other\""));
			assertStatus(412, transfer("MOVE", HOUSE + temporary, HOUSE + FILE, "If",
				"<" + HOUSE + FILE + "> ([\"other\"])"));
			String token = lockToken(lock(TAX + FILE));
			assertStatus(423, transfer("MOVE", HOUSE + temporary, HOUSE + FILE));
			assertDocument(OLD, "House", "Tax");
			commits = commits();
			Answer moved = transfer("MOVE", HOUSE + temporary, HOUSE + FILE, "If",
				"<http://localhost" + HOUSE + FILE + "> (<" + token + "> [" + tag + "])");
			assertStatus(204, moved);
			assertEquals(tag(HOUSE + FILE), moved._headers.get("ETag"));
			assertEquals(commits + 1, commits());
			assertDocument(NEW, "House", "Tax");
			assertStatus(404, send("GET", HOUSE + temporary, Map.of(), ""));
			assertEquals(List.of(), WebDavTime.files());
		}

		assertStatus(204, send("UNLOCK", HOUSE + FILE, Map.of("Lock-Token", "<" + lockToken(lockAgain(HOUSE + FILE)) + ">"), ""));
		assertStatus(201, put(HOUSE + TEMPORARY, "Copied"));
		assertStatus(204, transfer("COPY", HOUSE + TEMPORARY, HOUSE + FILE, "If-Match", tag(HOUSE + FILE)));
		assertDocument("Copied", "House", "Tax");
		assertEquals("Copied", get(HOUSE + TEMPORARY));
	}

	/** Moved to a new name, a temporary file is a document; the archive refuses what it does not take. */
	public void testTemporaryFileBecomesDocument() throws Exception {
		assertStatus(201, put(HOUSE + TEMPORARY, NEW));
		assertStatus(201, transfer("MOVE", HOUSE + TEMPORARY, HOUSE + "~other"));
		Answer moved = transfer("MOVE", HOUSE + "~other", TAX + "New.kdbx");
		assertStatus(201, moved);
		assertEquals(tag(TAX + "New.kdbx"), moved._headers.get("ETag"));
		assertEquals(NEW, get(TAX + "New.kdbx"));
		assertEquals(2, count());

		assertStatus(201, put(HOUSE + TEMPORARY, ""));
		for (String target : List.of(FILE, "Empty.kdbx", "New.part")) {
			Answer refused = transfer("MOVE", HOUSE + TEMPORARY, HOUSE + target);
			assertStatus(403, refused);
			assertFalse(refused._body.toString().isEmpty());
		}
		assertStatus(412, transfer("MOVE", HOUSE + TEMPORARY, DOSSIERS + "/House"));
		assertStatus(409, transfer("MOVE", HOUSE + TEMPORARY, DOSSIERS + "/Nowhere/x.kdbx"));
		assertStatus(204, transfer("MOVE", HOUSE + TEMPORARY, HOUSE + TEMPORARY));
		assertStatus(200, send("HEAD", HOUSE + TEMPORARY, Map.of(), ""));
		assertEquals(OLD, get(HOUSE + FILE));
		assertEquals(2, count());
	}

	/** Moving a document onto another one is refused, also onto one a program has put aside. */
	public void testDocumentOntoDocument() throws Exception {
		assertStatus(201, put(HOUSE + "Other.kdbx", "Other"));
		assertStatus(412, transfer("MOVE", HOUSE + "Other.kdbx", HOUSE + FILE));
		assertStatus(412, transfer("COPY", HOUSE + "Other.kdbx", HOUSE + FILE));
		assertStatus(201, transfer("MOVE", HOUSE + FILE, HOUSE + BACKUP));
		assertStatus(412, transfer("MOVE", HOUSE + "Other.kdbx", HOUSE + FILE));
		assertStatus(405, send("MKCOL", HOUSE + FILE, Map.of(), ""));
		assertEquals("Other", get(HOUSE + "Other.kdbx"));
		assertEquals(2, count());
	}

	/** Nobody else sees a temporary file, and it goes by itself. */
	public void testTemporaryFilesArePrivate() throws Exception {
		assertStatus(201, put(HOUSE + TEMPORARY, NEW));
		assertStatus(201, put(HOUSE + "~..%5C..%5Cescape", NEW));
		assertTrue(list(HOUSE).contains(TEMPORARY));
		assertEquals(NEW, _annas.send(_readToken, "GET", HOUSE + TEMPORARY, Map.of(), "")._body.toString());
		assertStatus(403, _annas.send(_readToken, "DELETE", HOUSE + TEMPORARY, Map.of(), ""));
		assertStatus(403, _annas.send(_readToken, "MOVE", HOUSE + TEMPORARY, Map.of("Destination", HOUSE + FILE), ""));

		assertStatus(404, _berts.send(_bertsToken, "GET", HOUSE + TEMPORARY, Map.of(), ""));
		assertStatus(404, _berts.send(_bertsToken, "MOVE", HOUSE + TEMPORARY, Map.of("Destination", HOUSE + FILE), ""));
		assertFalse(_berts.send(_bertsToken, "PROPFIND", HOUSE, Map.of("Depth", "1"), "")._body.toString().contains(TEMPORARY));
		assertStatus(201, lock(HOUSE + "~$x.docx"));
		assertStatus("Nor is it told of a lock.", 201, _berts.send(_bertsToken, "PUT", HOUSE + "~$x.docx", Map.of(), "Bert"));

		for (Path file : WebDavTime.files()) {
			assertFalse(file.toString(), file.toString().contains("Passwords") || file.toString().contains("escape"));
			assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
		}
		assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(WebDavTime.directory())));

		WebDavTime.passAndClean(Duration.ofMinutes(40));
		assertEquals("Each use counts.", NEW, get(HOUSE + TEMPORARY));
		WebDavTime.passAndClean(Duration.ofMinutes(40));
		assertEquals(NEW, get(HOUSE + TEMPORARY));
		assertEquals(1, WebDavTime.files().size());
		WebDavTime.passAndClean(HOUR);
		assertEquals(List.of(), WebDavTime.files());
		assertStatus(404, send("GET", HOUSE + TEMPORARY, Map.of(), ""));

		put(HOUSE + TEMPORARY, NEW);
		restart();
		assertEquals(List.of(), WebDavTime.files());
		assertStatus(404, send("GET", HOUSE + TEMPORARY, Map.of(), ""));
		assertDocument(OLD, "House");
	}

	/** Who loses the access to an area does not get at the files in it any more, own ones included. */
	public void testLostAccess() throws Exception {
		assertStatus(201, transfer("COPY", HOUSE + FILE, HOUSE + BACKUP));
		assertStatus(201, put(HOUSE + TEMPORARY, NEW));
		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		FilingFixture.change(FilingFixture.root(),
			"member -> all(`scriniarius:Area`).singleElement().set(`scriniarius:Area#members`, [$member])", FilingFixture.account(BERT));
		HistoryUtils.updateSessionRevision();
		for (String name : List.of(BACKUP, TEMPORARY, FILE)) {
			assertStatus(404, send("GET", HOUSE + name, Map.of(), ""));
			assertStatus(404, transfer("MOVE", HOUSE + name, INBOX + "Mine.kdbx"));
		}
		assertStatus(409, lock(HOUSE + FILE));
		WebDavTime.passAndClean(MINUTE);
		assertDocumentIs("The deletion is refused by now.", OLD, "House");
	}

	/** What an account can store is limited, also when several files arrive at the same time. */
	public void testRoom() throws Exception {
		// Room for five more.
		int size = 100 * 1024;
		assertStatus(201, put(HOUSE + TEMPORARY, NEW));
		WebDavTime.fill(FilingFixture.account(ANNA), "Archiv/dossiers/House", TEMPORARY, 5 * size + size / 2);
		CyclicBarrier together = new CyclicBarrier(6);
		ExecutorService devices = Executors.newFixedThreadPool(6);
		try {
			List<Future<Answer>> answers = new ArrayList<>();
			for (int n = 0; n < 6; n++) {
				String uri = HOUSE + n + ".tmp";
				answers.add(devices.submit(() -> _annas.send(_token, "PUT", uri, Map.of(), size, new InputStream() {
					private int _left = size;

					@Override
					public int read() {
						return _left-- > 0 ? 0 : -1;
					}

					@Override
					public int read(byte[] buffer, int offset, int length) {
						if (_left == size) {
							await(together);
						}
						int read = Math.min(_left, length);
						_left -= read;
						return read == 0 ? -1 : read;
					}
				})));
			}
			int stored = 0;
			for (Future<Answer> answer : answers) {
				int status = answer.get()._status;
				assertTrue("Status " + status, status == 201 || status == 507);
				stored += status == 201 ? 1 : 0;
			}
			assertTrue("Stored " + stored, stored >= 1 && stored <= 5);
			assertEquals(1 + stored, WebDavTime.files().size());
			while (stored < 5) {
				assertStatus(201, _annas.send(_token, "PUT", HOUSE + "more" + stored++ + ".tmp", Map.of(), size, zeros(size)));
			}
			assertStatus(507, _annas.send(_token, "PUT", HOUSE + "last.tmp", Map.of(), size, zeros(size)));
			assertEquals(1 + 5, WebDavTime.files().size());
			assertStatus(201, _berts.send(_bertsToken, "PUT", HOUSE + "last.tmp", Map.of(), "Bert"));

			WebDavTime.pass(HOUR);
			assertStatus("Old files make room.", 201, _annas.send(_token, "PUT", HOUSE + "last.tmp", Map.of(), size, zeros(size)));
		} finally {
			devices.shutdown();
		}
		assertStatus(413, _annas.send(_token, "PUT", HOUSE + "huge.tmp", Map.of(), -1, zeros(101 * 1024 * 1024)));
	}

	private static InputStream zeros(int size) {
		return new ByteArrayInputStream(new byte[size]);
	}

	// ---------------------------------------------------------------------------------------------
	// The ways programs save
	// ---------------------------------------------------------------------------------------------

	private record Step(String method, String name, String argument) {
		// Pure data.
	}

	private static final List<List<Step>> WAYS = List.of(
		List.of(new Step("MOVE", FILE, BACKUP), new Step("PUT", FILE, NEW), new Step("DELETE", BACKUP, null)),
		List.of(new Step("COPY", FILE, BACKUP), new Step("PUT", FILE, NEW), new Step("DELETE", BACKUP, null)),
		List.of(new Step("PUT", TEMPORARY, NEW), new Step("MOVE", FILE, BACKUP), new Step("MOVE", TEMPORARY, FILE),
			new Step("DELETE", BACKUP, null)),
		List.of(new Step("PUT", TEMPORARY, NEW), new Step("DELETE", FILE, null), new Step("MOVE", TEMPORARY, FILE)),
		// Word.
		List.of(new Step("PUT", "~WRD0001.tmp", NEW), new Step("MOVE", FILE, "~WRL0002.tmp"), new Step("MOVE", "~WRD0001.tmp", FILE),
			new Step("DELETE", "~WRL0002.tmp", null)),
		// A client that copies by reading and storing.
		List.of(new Step("PUT", BACKUP, OLD), new Step("PUT", FILE, NEW), new Step("DELETE", BACKUP, null)),
		// With an empty file first.
		List.of(new Step("MOVE", FILE, FILE + "~"), new Step("PUT", FILE, ""), new Step("PUT", FILE, NEW),
			new Step("DELETE", FILE + "~", null)));

	/** Whatever a program does, there is one document at the end, with the new content and all the rest. */
	public void testWaysToSave() throws Exception {
		for (String[] further : new String[][] { {}, { "Tax" } }) {
			String[] dossiers = further.length == 0 ? new String[] { "House" } : new String[] { "House", "Tax" };
			for (List<Step> way : WAYS) {
				reset(further);
				long commits = commits();
				for (Step step : way) {
					perform(HOUSE, step);
				}
				assertEquals(way.toString(), commits + 1, commits());
				assertDocumentIs(way.toString(), NEW, dossiers);
				assertEquals(NEW, get(HOUSE + FILE));
				assertEquals(way.toString(), List.of(), WebDavTime.files());
				WebDavTime.passAndClean(MINUTE);
				WebDavTime.passAndClean(HOUR);
				assertDocumentIs(way.toString(), NEW, dossiers);
				assertEquals(commits + 1, commits());
			}
		}
	}

	/** Broken off after each step, the document is there; only a deletion that nothing follows deletes it. */
	public void testBrokenOffWays() throws Exception {
		for (List<Step> way : WAYS) {
			for (int steps = 1; steps < way.size(); steps++) {
				List<Step> done = way.subList(0, steps);
				boolean replaced = done.stream().anyMatch(step -> step.method().equals("PUT") && step.name().equals(FILE)
					&& step.argument().equals(NEW) || step.method().equals("MOVE") && FILE.equals(step.argument()));
				boolean deleted = !replaced && done.contains(new Step("DELETE", FILE, null));
				for (boolean restart : new boolean[] { false, true }) {
					reset();
					for (Step step : done) {
						perform(HOUSE, step);
					}
					assertDocumentIs(done.toString(), replaced ? NEW : OLD, "House");
					assertEquals("Others see it.", replaced ? NEW : OLD,
						_berts.send(_bertsToken, "GET", HOUSE + FILE, Map.of(), "")._body.toString());
					if (restart) {
						restart();
					}
					WebDavTime.passAndClean(MINUTE);
					WebDavTime.passAndClean(HOUR);
					if (deleted && !restart) {
						assertEquals(done.toString(), 0, count());
						assertStatus(404, send("GET", HOUSE + FILE, Map.of(), ""));
					} else {
						assertDocumentIs(done.toString(), replaced ? NEW : OLD, "House");
						assertEquals(done.toString(), replaced ? NEW : OLD, get(HOUSE + FILE));
					}
				}
			}
		}
	}

	private void perform(String folder, Step step) throws Exception {
		Answer answer = switch (step.method()) {
			case "PUT" -> put(folder + step.name(), step.argument());
			case "DELETE" -> send("DELETE", folder + step.name(), Map.of(), "");
			default -> transfer(step.method(), folder + step.name(), folder + step.argument());
		};
		assertTrue(step + ": " + answer._status + " " + answer._body, answer._status == 201 || answer._status == 204);
	}

	/** After its renaming to a backup, a file is gone for the account, and back when the backup gets its name again. */
	public void testBackupRenamedBack() throws Exception {
		for (String backup : List.of(BACKUP, FILE + "~", "Passwords.old", "~" + FILE)) {
			reset();
			long commits = commits();
			String tag = tag(HOUSE + FILE);
			assertStatus(201, transfer("MOVE", HOUSE + FILE, HOUSE + backup));
			assertStatus(404, send("GET", HOUSE + FILE, Map.of(), ""));
			assertFalse(list(HOUSE).contains(">" + FILE + "<"));
			assertEquals(OLD, get(HOUSE + backup));
			assertDocument(OLD, "House");
			if (backup.equals(BACKUP)) {
				assertStatus(201, transfer("MOVE", HOUSE + backup, HOUSE + "Passwords.bak2"));
				backup = "Passwords.bak2";
				assertEquals(1, count());
			}
			assertStatus(201, transfer("MOVE", HOUSE + backup, HOUSE + FILE));
			assertStatus(404, send("GET", HOUSE + backup, Map.of(), ""));
			assertEquals(OLD, get(HOUSE + FILE));
			assertEquals(tag, tag(HOUSE + FILE));
			assertDocument(OLD, "House");
			assertEquals(commits, commits());
		}
	}

	/** What another account saves while a program has put the file aside is not overwritten. */
	public void testSavedMeanwhile() throws Exception {
		for (String method : List.of("MOVE", "DELETE")) {
			reset();
			assertStatus(201, put(HOUSE + TEMPORARY, NEW));
			assertStatus(method.equals("MOVE") ? 201 : 204,
				send(method, HOUSE + FILE, Map.of("Destination", HOUSE + BACKUP), ""));
			assertStatus(204, _berts.send(_bertsToken, "PUT", HOUSE + FILE, Map.of(), "Bert's"));
			assertStatus(412, transfer("MOVE", HOUSE + TEMPORARY, HOUSE + FILE));
			assertDocument("Bert's", "House");
			assertEquals("Bert's", get(HOUSE + FILE));
			assertEquals(NEW, get(HOUSE + TEMPORARY));
			WebDavTime.passAndClean(MINUTE);
			assertDocument("Bert's", "House");
		}

		reset();
		assertStatus(201, transfer("MOVE", HOUSE + FILE, HOUSE + BACKUP));
		assertStatus(204, _berts.send(_bertsToken, "PUT", HOUSE + FILE, Map.of(), "Bert's"));
		assertStatus(201, transfer("MOVE", HOUSE + BACKUP, HOUSE + FILE));
		assertEquals("The backup is older.", "Bert's", get(HOUSE + FILE));
	}

	/** What one device has put aside in one dossier, another device of the same account saves through the other one. */
	public void testPutAsideInOneDossierOnly() throws Exception {
		reset("Tax");
		assertStatus(201, put(HOUSE + TEMPORARY, NEW));
		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		assertEquals("Still in the other dossier.", OLD, get(TAX + FILE));
		assertStatus(204, put(TAX + FILE, "Saved through the other dossier"));

		// The first device does not know of that.
		assertStatus(412, transfer("MOVE", HOUSE + TEMPORARY, HOUSE + FILE));
		assertDocument("Saved through the other dossier", "House", "Tax");
		WebDavTime.passAndClean(MINUTE);
		assertDocument("Saved through the other dossier", "House", "Tax");
		assertEquals("Saved through the other dossier", get(HOUSE + FILE));

		// Knowing it, it can save, and its temporary file is there still.
		assertStatus(204, transfer("MOVE", HOUSE + TEMPORARY, HOUSE + FILE));
		assertDocument(NEW, "House", "Tax");
	}

	/** What waits for its deletion is not deleted while the application is maintained, and can still be saved afterwards. */
	public void testMaintenanceWhilePutAside() throws Exception {
		assertStatus(201, put(HOUSE + TEMPORARY, NEW));
		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		MaintenanceWindowManager.getInstance().enterMaintenanceWindow();
		try {
			WebDavTime.passAndClean(MINUTE);
			assertStatus(503, transfer("MOVE", HOUSE + TEMPORARY, HOUSE + FILE));
			assertDocument(OLD, "House");
		} finally {
			MaintenanceWindowManager.getInstance().leaveMaintenanceWindow();
		}
		assertTrue(transfer("MOVE", HOUSE + TEMPORARY, HOUSE + FILE)._status < 300);
		assertDocument(NEW, "House");
		WebDavTime.passAndClean(MINUTE);
		assertDocument(NEW, "House");
	}

	/** Saving twice in the same way, with the backup of the first time still there. */
	public void testSaveAgainWithBackup() throws Exception {
		for (String content : List.of("First", "Second", "Third")) {
			assertTrue(transfer("MOVE", HOUSE + FILE, HOUSE + BACKUP)._status < 300);
			assertStatus(201, put(HOUSE + FILE, content));
			assertDocument(content, "House");
		}
		assertEquals("Second", get(HOUSE + BACKUP));
		assertStatus(204, send("DELETE", HOUSE + BACKUP, Map.of(), ""));
		WebDavTime.passAndClean(HOUR);
		assertDocument("Third", "House");
	}

	/** A lock lasts while the file is replaced: nobody comes in between. */
	public void testLockWhileSaving() throws Exception {
		for (boolean named : new boolean[] { true, false }) {
			reset();
			String token = lockToken(lock(HOUSE + FILE));
			String condition = "(<" + token + ">)";
			assertStatus(423, transfer("MOVE", HOUSE + FILE, HOUSE + BACKUP));
			assertStatus(201, transfer("MOVE", HOUSE + FILE, HOUSE + BACKUP, "If", condition));
			assertStatus(423, _berts.send(_bertsToken, "PUT", HOUSE + FILE, Map.of(), "Bert's"));
			assertStatus(201, named ? put(HOUSE + FILE, NEW, "If", condition) : put(HOUSE + FILE, NEW));
			assertDocument(NEW, "House");
			// A program that does not name its lock any more will not end it either.
			assertStatus(named ? 423 : 204, _berts.send(_bertsToken, "PUT", HOUSE + FILE, Map.of(), "Bert's"));
			assertStatus(204, send("UNLOCK", HOUSE + FILE, Map.of("Lock-Token", "<" + token + ">"), ""));
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Renaming and deleting
	// ---------------------------------------------------------------------------------------------

	/** Without a temporary file in the folder, a document is deleted at once; a new name with the extension is its title. */
	public void testNoProgram() throws Exception {
		assertStatus(201, put(TAX + TEMPORARY, "In another folder"));
		assertStatus(201, transfer("MOVE", HOUSE + FILE, HOUSE + "Passwords%20old.kdbx"));
		assertEquals("Passwords old", document("$d.get(`scriniarius:Document#name`)"));
		assertStatus(403, transfer("COPY", HOUSE + "Passwords%20old.kdbx", HOUSE + "Copy.kdbx"));
		assertStatus(204, send("DELETE", HOUSE + "Passwords%20old.kdbx", Map.of(), ""));
		assertEquals(0, count());

		assertStatus(201, put(HOUSE + "LICENSE", "Free"));
		assertStatus(201, transfer("MOVE", HOUSE + "LICENSE", HOUSE + "LICENSE.old"));
		assertEquals("Without an extension, any name is a title.", "LICENSE.old", document("$d.get(`scriniarius:Document#name`)"));
		assertStatus(201, transfer("MOVE", HOUSE + "LICENSE.old", HOUSE + "~LICENSE"));
		assertEquals("LICENSE.old", document("$d.get(`scriniarius:Document#name`)"));
	}

	/** A deletion that waits is the same as any other: the document can be restored, or only leaves the dossier. */
	public void testDeletionAfterAMinute() throws Exception {
		put(HOUSE + TEMPORARY, NEW);
		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		assertStatus(404, send("GET", HOUSE + FILE, Map.of(), ""));
		assertStatus(404, send("DELETE", HOUSE + FILE, Map.of(), ""));
		WebDavTime.passAndClean(Duration.ofSeconds(55));
		assertDocument(OLD, "House");
		WebDavTime.pass(Duration.ofSeconds(6));
		// The timer of the service.
		for (long end = System.currentTimeMillis() + 20_000; count() > 0 && System.currentTimeMillis() < end;) {
			Thread.sleep(20);
		}
		assertEquals(0, count());
		FilingFixture.change(FilingFixture.account(ANNA),
			"scriniariusRestore(scriniariusDeletedDocuments(scriniariusAreas().firstElement(), 10)[0])");
		assertDocument(OLD, "House");
		assertEquals(OLD, get(HOUSE + FILE));

		reset("Tax");
		put(HOUSE + TEMPORARY, NEW);
		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		assertEquals("It is there in the other dossier.", OLD, get(TAX + FILE));
		WebDavTime.passAndClean(MINUTE);
		assertDocument(OLD, "Tax");
	}

	/** A document that somebody works with in the minute after its deletion stays. */
	public void testChangedAfterDeletion() throws Exception {
		List<String> changes = List.of("d -> $d.set(`scriniarius:Document#notes`, 'Look at this')",
			"d -> $d.set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`).filter(x -> $x.get(`scriniarius:Dossier#name`) == 'Tax'))",
			"d -> $d.set(`scriniarius:Document#tags`, [])");
		for (String change : changes) {
			reset();
			put(HOUSE + TEMPORARY, NEW);
			assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
			change(change);
			WebDavTime.passAndClean(MINUTE);
			assertEquals(change, 1, count());
			assertEquals(200, send("GET", (change.contains("Tax") ? TAX : HOUSE) + FILE, Map.of(), "")._status);
		}

		reset();
		put(HOUSE + TEMPORARY, NEW);
		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		assertStatus(200, _berts.send(_bertsToken, "LOCK", HOUSE + FILE, Map.of(), ""));
		WebDavTime.passAndClean(MINUTE);
		assertDocument(OLD, "House");
	}

	/** What begins within the minute counts, however long it takes, and also if it fails. */
	public void testSlowSaveAfterDeletion() throws Exception {
		put(HOUSE + TEMPORARY, "Something");
		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		byte[] content = NEW.getBytes(StandardCharsets.UTF_8);
		assertStatus(201, _annas.send(_token, "PUT", HOUSE + FILE, Map.of(), content.length, new ByteArrayInputStream(content) {
			@Override
			public synchronized int read(byte[] buffer, int offset, int length) {
				WebDavTime.passAndClean(MINUTE);
				return super.read(buffer, offset, length);
			}
		}));
		assertDocument(NEW, "House");

		assertStatus(204, send("DELETE", HOUSE + FILE, Map.of(), ""));
		assertStatus(400, _annas.send(_token, "PUT", HOUSE + FILE, Map.of(), 100, new ByteArrayInputStream(content)));
		WebDavTime.passAndClean(MINUTE);
		assertStatus("The program can try it again.", 201, put(HOUSE + FILE, "Second try"));
		assertDocument("Second try", "House");
	}

	/** The name a program gave its file works on when the application calls it the same. */
	public void testNameAfterALongTime() throws Exception {
		assertStatus(201, put(HOUSE + "Mine.kdbx", OLD + "!"));
		WebDavTime.passAndClean(Duration.ofMinutes(31));
		assertEquals(OLD + "!", get(HOUSE + "Mine.kdbx"));
		assertStatus(204, put(HOUSE + "Mine.kdbx", NEW));
		assertEquals(NEW, get(HOUSE + "Mine.kdbx"));
		assertEquals(2, count());
	}

	// ---------------------------------------------------------------------------------------------
	// The inbox keeps every file
	// ---------------------------------------------------------------------------------------------

	/** Files of the same name are documents of their own; the name is that of the one stored last. */
	public void testSameNameInTheInbox() throws Exception {
		FilingFixture.clearArchive();
		assertStatus(201, put(INBOX + FILE, "One"));
		Answer second = put(INBOX + FILE, "Two");
		assertStatus(201, second);
		assertEquals(tag(INBOX + FILE), second._headers.get("ETag"));
		assertInbox("Two", "One");
		assertStatus("An empty file comes first.", 204, put(INBOX + FILE, ""));
		assertStatus(201, put(INBOX + FILE, "Three", "If-Match", tag(INBOX + FILE)));
		assertInbox("Three", "One", "Two");
		assertStatus("Of another account.", 201, _berts.send(_bertsToken, "PUT", INBOX + FILE, Map.of(), "Four"));
		assertInbox("Four", "One", "Two", "Three");

		assertStatus("The same file again.", 204, put(INBOX + FILE, "Four"));
		assertStatus("The same file as an older one.", 201, put(INBOX + FILE, "One"));
		assertInbox("Four", "One", "Two", "Three");
		restart();
		assertInbox("Four", "One", "Two", "Three");
	}

	/** Whatever a program does to save a file in the inbox, the former one stays. */
	public void testWaysToSaveInTheInbox() throws Exception {
		for (List<Step> way : WAYS) {
			restart();
			FilingFixture.clearArchive();
			assertStatus(201, put(INBOX + FILE, OLD));
			restart();
			for (Step step : way) {
				perform(INBOX, step);
			}
			for (Duration time : List.of(Duration.ZERO, MINUTE, HOUR)) {
				WebDavTime.passAndClean(time);
				assertEquals(way.toString(), 2, count());
				assertInbox(NEW, OLD);
			}
			assertEquals(way.toString(), List.of(), WebDavTime.files());
		}
	}

	/** The lock of a program goes with the file it has stored, and leaves nothing locked at the end. */
	public void testLockInTheInbox() throws Exception {
		FilingFixture.clearArchive();
		assertStatus(201, put(INBOX + FILE, OLD));
		String token = lockToken(lock(INBOX + FILE));
		assertStatus(423, put(INBOX + FILE, NEW));
		assertStatus(201, put(INBOX + FILE, NEW, "If", "(<" + token + ">)"));
		assertInbox(NEW, OLD);
		assertStatus("The new file is locked.", 423, _berts.send(_bertsToken, "DELETE", INBOX + FILE, Map.of(), ""));
		assertStatus(204, send("UNLOCK", INBOX + FILE, Map.of("Lock-Token", "<" + token + ">"), ""));
		assertStatus(204, _berts.send(_bertsToken, "DELETE", INBOX + FILE, Map.of(), ""));
		assertStatus("The former one is not.", 204, _berts.send(_bertsToken, "DELETE", INBOX + FILE, Map.of(), ""));
		assertEquals(0, count());
	}

	/** Checks the files called {@link #FILE}: the one with the name, and then those with a number. */
	private void assertInbox(String... contents) throws Exception {
		assertEquals(contents.length, count());
		for (int n = 0; n < contents.length; n++) {
			assertEquals(contents[n], get(INBOX + (n == 0 ? FILE : "Passwords%20(" + (n + 1) + ").kdbx")));
		}
	}

	/** Other ways into the archive know no conditions, locks and temporary files. */
	public void testOtherWaysIntoTheArchive() throws Exception {
		lock(INBOX + "scan.kdbx");
		TLContextManager.inPersonContext(FilingFixture.account(ANNA), () -> {
			WebDavService service = WebDavService.getInstance();
			service.addFile(service.folder("Archiv/inbox"), "scan.kdbx",
				BinaryDataFactory.createBinaryData("Scan".getBytes(StandardCharsets.UTF_8),
					"application/octet-stream", "scan.kdbx"),
				false, ResKey.text("Test"));
			return null;
		});
		assertEquals(2, count());
	}

	// ---------------------------------------------------------------------------------------------
	// Helpers
	// ---------------------------------------------------------------------------------------------

	private Answer send(String method, String uri, Map<String, String> headers, String content) throws Exception {
		return _annas.send(_token, method, uri, headers, content);
	}

	private Answer put(String uri, String content, String... header) throws Exception {
		return send("PUT", uri, header.length == 0 ? Map.of() : Map.of(header[0], header[1]), content);
	}

	private Answer transfer(String method, String from, String to, String... header) throws Exception {
		Map<String, String> headers = new HashMap<>(Map.of("Destination", "http://localhost" + to));
		if (header.length > 0) {
			headers.put(header[0], header[1]);
		}
		return send(method, from, headers, "");
	}

	private Answer lock(String uri) throws Exception {
		return send("LOCK", uri, Map.of("Timeout", "Infinite"), "<D:lockinfo xmlns:D=\"DAV:\"><D:lockscope><D:exclusive/></D:lockscope>"
			+ "<D:locktype><D:write/></D:locktype></D:lockinfo>");
	}

	private static String lockToken(Answer answer) {
		Matcher token = TOKEN.matcher(answer._headers.get("Lock-Token"));
		assertTrue(token.matches());
		return token.group(1);
	}

	private String get(String uri) throws Exception {
		Answer answer = send("GET", uri, Map.of(), "");
		assertStatus(200, answer);
		return answer._body.toString();
	}

	private String tag(String uri) throws Exception {
		Answer answer = send("HEAD", uri, Map.of(), "");
		assertStatus(200, answer);
		return answer._headers.get("ETag");
	}

	private String list(String folder) throws Exception {
		return send("PROPFIND", folder, Map.of("Depth", "1"), "")._body.toString();
	}

	private static void assertStatus(int expected, Answer answer) {
		assertStatus("", expected, answer);
	}

	private static void assertStatus(String message, int expected, Answer answer) {
		assertEquals(message + " " + answer._body, expected, answer._status);
	}

	private static String token(Person account, String permission) {
		return TLContextManager.inPersonContext(account,
			() -> AccessTokens.create(account, "Test", null, List.of(permission), null).plain());
	}

	private static long commits() {
		HistoryUtils.updateSessionRevision();
		return HistoryUtils.getLastRevision().getCommitNumber();
	}

	private static void change(String script) {
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "(" + script + ")(all(`scriniarius:Document`).singleElement())");
		HistoryUtils.updateSessionRevision();
	}

	private static int count() {
		HistoryUtils.updateSessionRevision();
		return ((Number) FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:Document`).size()")).intValue();
	}

	/** The value of an expression over the only document. */
	private static Object document(String expression) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), "{ d = all(`scriniarius:Document`).singleElement(); " + expression + "; }");
	}

	private static void assertDocument(String content, String... dossiers) throws Exception {
		assertDocumentIs("", content, dossiers);
	}

	/** Checks that there is one document, with the given content and everything that was entered. */
	private static void assertDocumentIs(String message, String content, String... dossiers) throws Exception {
		assertEquals(message, 1, count());
		BinaryData file = (BinaryData) document("$d.get(`scriniarius:Document#file`)");
		try (InputStream in = file.getStream()) {
			assertEquals(message, content, new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
		assertEquals(message, FILE, file.getName());
		assertEquals(message, List.of("Passwords", "A note", "important"), document("""
			[$d.get(`scriniarius:Document#name`), $d.get(`scriniarius:Document#notes`),
			  $d.get(`scriniarius:Document#tags`).map(t -> $t.get(`scriniarius:Tag#name`)).firstElement()]"""));
		assertEquals(message, List.of(dossiers),
			document("$d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).sort()"));
	}

	/** The services of the filing, and the file access. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestWebDavDevices.class, WebDavService.Module.INSTANCE);
	}

}
