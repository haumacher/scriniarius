/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.Logger.LogEntry;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.tools.CollectingLogListener;
import com.top_logic.element.accesstoken.AccessToken;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.util.TLContextManager;

import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.WebDavClient.Answer;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.webdav.WebDavService;
import de.haumacher.scriniarius.webdav.WebDavServlet;

/**
 * The answers of the {@link WebDavServlet} to an account with an access token, and what it logs.
 */
public class TestWebDavServlet extends BasicTestCase {

	private static final String ANNA = "webdav-test-anna";

	private static final String BASE = WebDavClient.BASE;

	private static final String INBOX = BASE + "/Archiv/inbox";

	private static final String MISSING = INBOX + "/Not%20there%20%C3%BC.pdf";

	private final WebDavClient _client = new WebDavClient(ANNA);

	private Person _anna;

	private String _writeToken;

	private String _readToken;

	private CollectingLogListener _log;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}"
			: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		_anna = FilingFixture.account(ANNA);
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		_writeToken = token(WebDavService.WRITE_PERMISSION);
		_readToken = token(WebDavService.READ_PERMISSION);
		_log = new CollectingLogListener(Set.of(Level.WARN, Level.ERROR, Level.FATAL), true);
	}

	@Override
	protected void tearDown() throws Exception {
		_log.deactivate();
		// The documents are read in the background, before the archive is cleared.
		FilingFixture.awaitRead();
		super.tearDown();
	}

	/** A name that is not there is a normal answer: an empty one, without the error page and the log. */
	public void testMissingName() throws Exception {
		for (String method : List.of("PROPFIND", "HEAD", "GET", "DELETE", "MOVE", "COPY", "PROPPATCH")) {
			for (String uri : List.of(MISSING, BASE + "/Nowhere/deep/scan.pdf")) {
				Answer answer = send(_writeToken, method, uri,
					Map.of("Depth", "0", "Destination", "http://localhost" + INBOX + "/other.pdf"), "");

				assertEquals(method, 404, answer._status);
				assertFalse(method + " runs no error page.", answer._errorPage);
				assertEquals(method, 0, answer._contentLength);
				assertEquals(method, "", answer._body.toString());
			}
		}
		assertLogged();
	}

	/**
	 * Storing a file asks for the names in its folder once. Asked several times per request, a large upload got slower with every file
	 * that was in the inbox already.
	 */
	public void testStoringListsFolderOnce() throws Exception {
		FilingFixture.change(FilingFixture.root(), "{ `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, true); null; }");
		try {
			for (int n = 1; n <= 3; n++) {
				assertEquals(201, send(_writeToken, "PUT", INBOX + "/file" + n + ".txt", Map.of(), "Content " + n)._status);
			}
			withConfig("node-name", ExprFormat.INSTANCE.getValue("node-name",
				"node -> { name = scriniariusFileName($node); log(\"Asked for \" + $name); $name; }"), () -> {
					CollectingLogListener asked = new CollectingLogListener(Set.of(Level.INFO), true);
					try {
						assertEquals(201, send(_writeToken, "PUT", INBOX + "/file4.txt", Map.of(), "Content 4")._status);
					} finally {
						asked.deactivate();
					}
					String mark = "Asked for ";
					assertEquals(List.of("file1", "file2", "file3"), asked.getLogEntries().stream().map(LogEntry::getMessage)
						.filter(message -> message.contains(mark)).map(message -> message.substring(message.indexOf(mark) + mark.length()))
						.sorted().toList());
				});
			assertListed(INBOX, "file4.txt");
		} finally {
			HistoryUtils.updateSessionRevision();
			FilingFixture.change(FilingFixture.root(), "{ `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, null); null; }");
		}
	}

	/**
	 * A statement of a bank that comes this way is read by its parser. Once it is booked, a file manager cannot delete it, since it
	 * cannot ask what is to become of the payments.
	 */
	public void testStatement() throws Exception {
		String uri = INBOX + "/statement.pdf";
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), new String(BankSamples.someStatement(), StandardCharsets.ISO_8859_1))._status);
		BankSamples.assertStatementRead();

		FilingFixture.dossiers(List.of("Giro", "Tax"));
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(), """
			iban -> {
			  dossier = name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement();
			  scriniariusAddAccount($dossier("Giro"), "EUR", true, [], $iban);
			  document = all(`scriniarius:Document`).singleElement();
			  $document.set(`scriniarius:Document#dossiers`, [$dossier("Giro"), $dossier("Tax")]);
			  $document;
			}""", BankSamples.IBAN);
		HistoryUtils.updateSessionRevision();
		assertEquals("booked", BankSamples.state(document));
		String name = "/2031-01-31%20Kontoauszug%20Januar%202031.pdf";
		String listed = send(_writeToken, "PROPFIND", BASE + "/Archiv/dossiers/Giro", Map.of("Depth", "1"), "")._body.toString();
		assertTrue(listed, listed.contains(name));

		assertEquals("It only leaves one of its dossiers.", 204, send(_writeToken, "DELETE", BASE + "/Archiv/dossiers/Tax" + name, Map.of(), "")._status);
		Answer refused = send(_writeToken, "DELETE", BASE + "/Archiv/dossiers/Giro" + name, Map.of(), "");
		assertEquals(403, refused._status);
		assertTrue(refused._body.toString(), refused._body.toString().contains("Payments are booked") || refused._body.toString().contains("Zahlungen gebucht"));
		assertEquals(1, BankSamples.count("Payment"));
		assertLogged("DELETE " + BASE + "/Archiv/dossiers/Giro" + name + ": " + refused._body);
	}

	/** What the script refuses is logged with the reason the client gets. */
	public void testRefusedByScript() throws Exception {
		String uri = INBOX + "/My%20notes%0A.part";
		Answer answer = send(_writeToken, "PUT", uri, Map.of(), "Text");

		assertEquals(403, answer._status);
		assertEquals(FilingFixture.refused("My notes\n.part"), answer._body.toString());
		assertLogged("PUT " + uri + ": " + FilingFixture.refused("My notes .part"));
	}

	/** A reason with a name the client sent does not break the line. */
	public void testReasonIsOneLine() throws Exception {
		withConfig("create-file", ExprFormat.INSTANCE.getValue("create-file",
			"folder -> name -> content -> byUser -> throw($name)"), () -> {
				Answer answer = send(_writeToken, "PUT", INBOX + "/a%0D%0Ab.txt", Map.of(), "Text");

				assertEquals(403, answer._status);
				assertLogged("PUT " + INBOX + "/a%0D%0Ab.txt: " + answer._body.toString().replace("\r\n", " "));
			});
	}

	/** A token for reading changes nothing, and each attempt is logged. */
	public void testReadOnlyToken() throws Exception {
		String uri = INBOX + "/scan.pdf";
		Answer answer = send(_readToken, "PUT", uri, Map.of(), "Text");

		assertEquals(403, answer._status);
		assertFalse(answer._body.toString().isEmpty());
		assertLogged("PUT " + uri + ": " + answer._body);
	}

	/** What the servlet itself refuses is logged with the rule, which the client is not told. */
	public void testRefusedByServlet() throws Exception {
		String placeholder = INBOX + "/empty.pdf";
		assertEquals(201, send(_writeToken, "PUT", placeholder, Map.of(), "")._status);
		Map<String, String> destination = Map.of("Destination", INBOX + "/other.pdf");
		Map<String, String> reserved = Map.of("Destination", INBOX + "/Thumbs.db");

		assertForbidden("POST", INBOX, Map.of());
		assertForbidden("PATCH", INBOX, Map.of());
		assertForbidden("DELETE", BASE + "/", Map.of());
		assertForbidden("MKCOL", INBOX + "/desktop.ini", Map.of());
		assertForbidden("MOVE", BASE + "/", destination);
		assertForbidden("COPY", BASE + "/", destination);
		assertForbidden("MOVE", placeholder, reserved);
		assertForbidden("COPY", placeholder, destination);

		assertLogged(
			"POST " + INBOX + ": The method is not supported.",
			"PATCH " + INBOX + ": The method is not supported.",
			"DELETE " + BASE + "/: The top folder cannot be deleted.",
			"MKCOL " + INBOX + "/desktop.ini: The name is reserved for the file manager itself.",
			"MOVE " + BASE + "/: The top folder cannot be moved or copied.",
			"COPY " + BASE + "/: The top folder cannot be moved or copied.",
			"MOVE " + placeholder + ": The name is reserved for the file manager itself.",
			"COPY " + placeholder + ": A file without content cannot be copied.");
	}

	/** Where the application configures no changes, each attempt is logged. */
	public void testChangesNotConfigured() throws Exception {
		ConfigurationItem config = config();
		Map<String, Object> before = new HashMap<>();
		for (String change : List.of("create-file", "write-file", "create-folder", "move", "copy", "delete")) {
			before.put(change, config.value(config.descriptor().getProperty(change)));
			configure(change, null);
		}
		ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		try {
			assertForbidden("PUT", INBOX + "/scan.pdf", Map.of());
		} finally {
			before.forEach(TestWebDavServlet::configure);
			ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		}
		assertLogged("PUT " + INBOX + "/scan.pdf: The application configures no changes.");
	}

	/** A refused sign-in is logged with its reason, which the client is not told. */
	public void testRefusedSignIn() throws Exception {
		String foreign = token(WebDavService.READ_PERMISSION, token -> token.setPermissions("other:read"));
		String expired = token(WebDavService.READ_PERMISSION, token -> token.setExpiresAt(new Date(0)));
		String unknown = AccessTokens.newToken();

		assertSignInRefused(ANNA, "wrong", "The password is not an access token.");
		assertSignInRefused(ANNA, "", "The password is empty.");
		String surrounded = "The password is an access token with white space or invisible characters before or after it.";
		assertSignInRefused(ANNA, _readToken + " ", surrounded);
		assertSignInRefused(ANNA, "\u200B" + _readToken + "\n", surrounded);
		assertSignInRefused(ANNA, _readToken.substring(0, 40), "The password starts like an access token, but is none: "
			+ "it has 40 characters, a token has 49 and consists of letters and digits after the prefix.");
		assertSignInRefused(ANNA, unknown, "The access token is unknown.");
		assertSignInRefused(ANNA, foreign, "The access token has no permission for the file access.");
		assertSignInRefused("PC\\" + ANNA, _writeToken, "The login name is not the one of the owner of the access token.");
		assertSignInRefused("", _writeToken, "The login name is not the one of the owner of the access token.");
		assertSignInRefused(ANNA, expired, "The access token has expired.");
		assertSignInRefused("PC\\" + ANNA, expired, "The login name is not the one of the owner of the access token.");

		assertEquals("Case does not matter.", 207, sendRaw(basic(ANNA.toUpperCase(), _readToken), "PROPFIND")._status);
		assertSignInLog();
	}

	/** The token of a locked account is refused with the text of the engine. */
	public void testLockedAccount() throws Exception {
		lock(true);
		try {
			Answer answer = sendRaw(basic(ANNA, _writeToken), "PUT");
			assertTrue("Refused: " + answer._status, answer._status >= 400);
			List<String> lines = lines();
			assertEquals(lines.toString(), 1, lines.size());
			String start = "Refused the WebDAV sign-in of '" + ANNA + "' for PUT " + INBOX + ": ";
			assertTrue(lines.toString(), lines.get(0).startsWith(start) && lines.get(0).length() > start.length());
			assertFalse(lines.toString(), lines.get(0).contains("access token"));
		} finally {
			lock(false);
		}
	}

	/** Another scheme than basic authentication is named without what was sent. */
	public void testNoBasicAuthentication() throws Exception {
		for (String header : List.of("Bearer " + _readToken, "Negotiate c2VjcmV0", "NTLM c2VjcmV0", "")) {
			_log.clear();
			assertEquals(header, 401, sendRaw(header, "PROPFIND")._status);
			assertSignInLog("Refused a WebDAV sign-in for PROPFIND " + INBOX + ": The client does not use basic authentication.");
		}
	}

	/** The login name is what a stranger sent: it stays in the line and does not flood the log. */
	public void testLoginNameInTheLog() throws Exception {
		sendRaw(basic("a\r\nERROR forged\u2028b", "wrong"), "GET");
		sendRaw(basic("n".repeat(100), "wrong"), "GET");
		sendRaw(basic("\uD83D\uDE00".repeat(101), "wrong"), "GET");
		String end = "' for GET " + INBOX + ": The password is not an access token.";
		assertSignInLog(
			"Refused the WebDAV sign-in of 'a ERROR forged b" + end,
			"Refused the WebDAV sign-in of '" + "n".repeat(100) + end,
			"Refused the WebDAV sign-in of '" + "\uD83D\uDE00".repeat(100) + "\u2026" + end);
	}

	private void assertSignInRefused(String login, String password, String reason) throws Exception {
		for (String method : List.of("PROPFIND", "PUT")) {
			_log.clear();
			Answer answer = sendRaw(basic(login, password), method);
			assertEquals(reason, 401, answer._status);
			assertEquals("Enter your login name and an access token as password.", answer._body.toString());
			assertSignInLog("Refused the WebDAV sign-in of '" + login + "' for " + method + " " + INBOX + ": " + reason);
			for (String line : lines()) {
				assertTrue(line, password.isEmpty() || password.equals("wrong") || !line.contains(password.strip()));
				assertFalse(line, line.contains(basic(login, password).substring("Basic ".length())));
			}
		}
		_log.clear();
	}

	private void assertSignInLog(String... lines) {
		assertEquals(List.of(lines), lines());
	}

	private List<String> lines() {
		return _log.getLogEntries().stream().filter(entry -> entry.getCaller() == WebDavServlet.class)
			.peek(entry -> assertEquals(Level.WARN, entry.getPriority())).map(LogEntry::getMessage).toList();
	}

	private Answer sendRaw(String authorization, String method) throws Exception {
		return send(null, method, INBOX, Map.of("Authorization", authorization, "Depth", "0"), "");
	}

	private static String basic(String login, String password) {
		return "Basic " + Base64.getEncoder().encodeToString((login + ":" + password).getBytes(StandardCharsets.UTF_8));
	}

	private void lock(boolean locked) {
		change(() -> _anna.setLocked(locked));
	}

	/** A token changed after its creation. */
	private String token(String permission, Consumer<AccessToken> change) {
		AccessTokens.Created created = TLContextManager.inPersonContext(_anna,
			() -> AccessTokens.create(_anna, "Test", null, List.of(permission), null));
		HistoryUtils.updateSessionRevision();
		change(() -> change.accept(created.token()));
		return created.plain();
	}

	private static void change(Runnable change) {
		HistoryUtils.updateSessionRevision();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			change.run();
			tx.commit();
		}
		HistoryUtils.updateSessionRevision();
	}

	/** While the application is maintained, nothing is served: the client tries again later, and nobody signs in. */
	public void testMaintenance() throws Exception {
		String content = new String(FilingFixture.pdf("Later"), StandardCharsets.ISO_8859_1);
		String uri = INBOX + "/later.pdf";
		MaintenanceWindowManager.getInstance().enterMaintenanceWindow();
		try {
			for (String method : List.of("OPTIONS", "PROPFIND", "GET", "HEAD", "PUT", "DELETE", "MKCOL", "MOVE", "COPY", "LOCK")) {
				Answer answer = send(_writeToken, method, uri, Map.of("Depth", "0"), content);
				assertEquals(method, 503, answer._status);
				assertEquals(method, "120", answer._headers.get("Retry-After"));
			}
			assertEquals(503, sendRaw(basic(ANNA, "wrong"), "PUT")._status);
			assertEquals(0, documents("true").size());
		} finally {
			MaintenanceWindowManager.getInstance().leaveMaintenanceWindow();
		}

		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), content)._status);
		assertEquals(1, documents("true").size());
		assertLogged();
	}

	/** What a file manager compares changes with the file only, not with the data of the document. */
	public void testVersion() throws Exception {
		String uri = house("scan.pdf");
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), new String(FilingFixture.pdf("One"), StandardCharsets.ISO_8859_1))._status);
		FilingFixture.awaitRead();
		String before = version(uri);
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(_anna, "all(`scriniarius:Document`).singleElement().set(`scriniarius:Document#paperLocation`, 'Shelf')");
		assertEquals(before, version(uri));
		assertEquals(204, send(_writeToken, "PUT", uri, Map.of(), new String(FilingFixture.pdf("Two"), StandardCharsets.ISO_8859_1))._status);
		assertFalse(before.equals(version(uri)));
	}

	private String version(String uri) throws Exception {
		Answer answer = send(_writeToken, "PROPFIND", uri, Map.of("Depth", "0"), "");
		assertEquals(207, answer._status);
		String body = answer._body.toString();
		return body.substring(body.indexOf("<D:getetag>"), body.indexOf("</D:getetag>"));
	}

	/** Reading that is refused, and a missing credential, are not logged. */
	public void testNotLogged() throws Exception {
		assertEquals(403, send(_readToken, "PROPFIND", INBOX, Map.of("Depth", "infinity"), "")._status);
		assertEquals(401, send(null, "PUT", INBOX + "/scan.pdf", Map.of(), "Text")._status);
		assertLogged();
	}

	/** As a file manager does: it asks for the name, creates an empty file and sends the content. */
	public void testStoredFile() throws Exception {
		String uri = INBOX + "/scan.pdf";
		assertEquals(404, send(_writeToken, "PROPFIND", uri, Map.of("Depth", "0"), "")._status);
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), "")._status);
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(),
			new String(FilingFixture.pdf("Stored"), StandardCharsets.ISO_8859_1))._status);

		assertEquals(1, documents("true").size());
		assertEquals(207, send(_writeToken, "PROPFIND", uri, Map.of("Depth", "0"), "")._status);
		assertLogged();
	}

	/** Files of the same name in the inbox are documents of their own, also if the first one is read already. */
	public void testSameNameInTheInbox() throws Exception {
		String uri = INBOX + "/scan.pdf";
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), pdf("First"))._status);
		FilingFixture.awaitRead();
		assertEquals("An empty file comes first.", 204, send(_writeToken, "PUT", uri, Map.of(), "")._status);
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), pdf("Second"))._status);
		assertEquals(pdf("Second"), send(_readToken, "GET", uri, Map.of(), "")._body.toString());
		FilingFixture.awaitRead();
		assertEquals(2, documents("$d.get(`scriniarius:Document#name`) == 'Read by the model'").size());

		assertEquals("Exactly this file is there.", 204, send(_writeToken, "PUT", uri, Map.of(), pdf("Second"))._status);
		assertEquals(2, documents("true").size());
		assertLogged();
	}

	/** The address of a file in a dossier, where it can be replaced. */
	private static String house(String file) {
		FilingFixture.dossiers(List.of("House"));
		HistoryUtils.updateSessionRevision();
		return BASE + "/Archiv/dossiers/House/" + file;
	}

	/** New content for a document may be of any type: what cannot be read is stored as it is, and the title stays. */
	public void testReplacedFile() throws Exception {
		String uri = house("scan.pdf");
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), pdf("First"))._status);
		// The reading would change the document meanwhile.
		FilingFixture.awaitRead();

		assertEquals(204, send(_writeToken, "PUT", uri, Map.of(), pdf("Second"))._status);
		assertEquals(pdf("Second"), stored());
		assertEquals(1, documents(OWN_FINGERPRINT).size());
		assertLogged();

		int requests = ScriptedProvider.requests().size();
		for (String type : List.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
			"application/xml")) {
			assertEquals(204, send(_writeToken, "PUT", uri, Map.of("Content-Type", type), "Content of " + type)._status);
			FilingFixture.awaitRead();
			assertEquals("Content of " + type, stored());
			assertEquals("The fingerprint is the one of the file.", 1, documents(OWN_FINGERPRINT).size());
			assertEquals(1, documents("$d.get(`scriniarius:Document#name`) == 'Read by the model'"
				+ " && $d.get(`scriniarius:Document#fullText`) == null").size());
		}
		assertEquals("The model was not asked.", requests, ScriptedProvider.requests().size());
		assertEquals(1, documents("true").size());
		assertLogged();

		assertEquals(204, send(_writeToken, "PUT", uri, Map.of(), pdf("Third"))._status);
		FilingFixture.awaitRead();
		assertEquals("It is read like a new one.", 1, documents("$d.get(`scriniarius:Document#fullText`) != null").size());
	}

	/** An office file is stored and saved again under its name, though the document has a PDF file by then. */
	public void testOfficeFile() throws Exception {
		Path directory = Files.createTempDirectory("test-webdav-office");
		OfficeSamples.configure(OfficeSamples.program(directory, FilingFixture.pdf("Converted")).toString(), 60_000);
		try {
			String uri = house("letter.docx");
			assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), "")._status);
			assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), docx("First"))._status);
			FilingFixture.awaitRead();
			assertEquals(pdf("Converted"), stored());

			OfficeSamples.program(directory, FilingFixture.pdf("Again"));
			assertEquals(204, send(_writeToken, "PUT", uri, Map.of(), docx("Second"))._status);
			FilingFixture.awaitRead();
			assertEquals(pdf("Again"), stored());
			assertEquals(1, documents("true").size());

			// The lock file of Word, which only looks stored.
			assertEquals(201, send(_writeToken, "PUT", BASE + "/Archiv/dossiers/House/~$letter.docx", Map.of(), "Anna")._status);
			assertEquals(1, documents("true").size());
		} finally {
			OfficeSamples.configureDefault();
			FileUtilities.deleteR(directory.toFile());
		}
	}

	/** An XRechnung is stored and saved again under its name; another XML file takes its place and is not read. */
	public void testElectronicInvoice() throws Exception {
		String uri = house("bill.xml");
		String invoice = new String(InvoiceSamples.content(InvoiceSamples.UBL), StandardCharsets.ISO_8859_1);
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), "")._status);
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(), invoice)._status);
		FilingFixture.awaitRead();
		assertTrue(stored().startsWith("%PDF"));

		assertEquals(204, send(_writeToken, "PUT", uri, Map.of(), invoice.replace("123456XX", "123457XX"))._status);
		FilingFixture.awaitRead();
		assertEquals(1, documents("$d.get(`scriniarius:Document#original`).label() == 'bill.xml'").size());
		assertTrue(stored().startsWith("%PDF"));

		assertEquals(204, send(_writeToken, "PUT", uri, Map.of(), "<note/>")._status);
		FilingFixture.awaitRead();
		assertEquals(1, documents("$d.get(`scriniarius:Document#original`) == null").size());
		assertEquals("<note/>", stored());
	}

	private static String docx(String text) throws Exception {
		return new String(OfficeSamples.file("docx", text), StandardCharsets.ISO_8859_1);
	}

	private static final String OWN_FINGERPRINT =
		"$d.get(`scriniarius:Document#fingerprint`) == scriniariusFingerprint($d.get(`scriniarius:Document#file`))";

	private static String pdf(String text) {
		return new String(FilingFixture.pdf(text), StandardCharsets.ISO_8859_1);
	}

	/** The content of the file of the only document. */
	private static String stored() throws Exception {
		HistoryUtils.updateSessionRevision();
		BinaryData file = (BinaryData) FilingFixture.eval(FilingFixture.root(),
			"all(`scriniarius:Document`).singleElement().get(`scriniarius:Document#file`)");
		try (InputStream in = file.getStream()) {
			return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
		}
	}

	/** A downloaded file is named as in the file manager, by the pattern of the user. */
	public void testDownloadName() throws Exception {
		assertDownloadName("2026-11-27 Bill 3_2026_ water_.pdf", "Bill 3/2026: water?", "2026-11-27", "scan 1.PDF.pdf");
		assertDownloadName("2026-11-27 Photo.jpeg", "Photo", "2026-11-27", "IMG_1.jpeg");
		assertDownloadName("2026-11-27 Größe.pdf", "Größe.pdf", "2026-11-27", "x.pdf");
		assertDownloadName("2026-11-27 No extension", "No extension", "2026-11-27", "scan");

		assertDownloadName("Undated.pdf", "Undated", null, "x.pdf");

		HistoryUtils.updateSessionRevision();
		FilingFixture.change(_anna, "scriniariusFileNamePatternSet('{kind} - {title} ({date})')");
		try {
			assertDownloadName("Bill 1 (2026-11-27).pdf", "Bill 1", "2026-11-27", "x.pdf");
			assertDownloadName("Bill 1.pdf", "Bill 1", null, "x.pdf");
			HistoryUtils.updateSessionRevision();
			FilingFixture.change(_anna, "scriniariusFileNamePatternSet('{title}, {date}')");
			assertDownloadName("Bill 1, 2026-11-27.pdf", "Bill 1", "2026-11-27", "x.pdf");
			assertDownloadName("Bill 1.pdf", "Bill 1", null, "x.pdf");
		} finally {
			FilingFixture.change(_anna, "scriniariusFileNamePatternSet(null)");
		}
	}

	/** A file keeps the name it was stored under until the reading finds a date, and a new name is the title as a whole. */
	public void testNameWithoutDate() throws Exception {
		String folder = BASE + "/Archiv/dossiers/House";
		for (String date : new String[] { null, "2026-11-27" }) {
			FilingFixture.clearArchive();
			FilingFixture.dossiers(List.of("House"));
			ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
				? "{\"title\": \"Manual\", \"kind\": \"other\", \"text\": \"Some text\""
					+ (date == null ? "" : ", \"documentDate\": \"" + date + "\"") + "}"
				: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
			FilingFixture.stopReading();
			try {
				HistoryUtils.updateSessionRevision();
				assertEquals(201, send(_writeToken, "PUT", folder + "/Manual.pdf", Map.of(), pdf("Manual"))._status);
				// Otherwise the name it was stored under works for a while, whatever the file is called.
				ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
				assertListed(folder, "Manual.pdf");
			} finally {
				FilingFixture.startReading();
			}
			FilingFixture.awaitRead();
			String name = date == null ? "Manual.pdf" : date + "%20Manual.pdf";
			assertListed(folder, name);

			assertEquals(201, send(_writeToken, "MOVE", folder + "/" + name,
				Map.of("Destination", "http://localhost" + folder + "/2025%20Guide.pdf"), "")._status);
			ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
			assertEquals(1, documents("$d.get(`scriniarius:Document#name`) == '2025 Guide'").size());
			assertListed(folder, date == null ? "2025%20Guide.pdf" : date + "%202025%20Guide.pdf");
		}
	}

	/**
	 * If the pattern of the user begins with the date, the date of the new name is the one of the document; a name
	 * without a date changes the title only. With another pattern, the date in a name belongs to the title.
	 */
	public void testRenameWithDate() throws Exception {
		assertRenamed("2026-12-24 xmastree.dwg", "2026-12-25 xmastree.dwg", "xmastree; 2026-12-25");
		assertRenamed("2026-12-24 xmastree.dwg", "2026-12-25_New tree.dwg", "New tree; 2026-12-25");
		assertRenamed("2026-12-24 xmastree.dwg", "tree.dwg", "tree; 2026-12-24");
		assertRenamed("2026-12-24 xmastree.dwg", "2026-13-45 tree.dwg", "2026-13-45 tree; 2026-12-24");
		assertRenamed("2026-12-24 xmastree.dwg", "2026-12-25.dwg", "2026-12-25; 2026-12-24");
		assertRenamed("xmastree.dwg", "2026-12-25 xmastree.dwg", "xmastree; 2026-12-25");
		assertRenamed("xmastree.dwg", "tree.dwg", "tree; none");

		FilingFixture.change(_anna, "scriniariusFileNamePatternSet('{title}')");
		try {
			assertRenamed("2026-12-24 xmastree.dwg", "xmastree.dwg", "2026-12-25 xmastree.dwg", "2026-12-25 xmastree; 2026-12-24");
			assertRenamed("xmastree.dwg", "2026-12-25 tree.dwg", "2026-12-25 tree; none");
		} finally {
			FilingFixture.change(_anna, "scriniariusFileNamePatternSet(null)");
		}
	}

	/**
	 * Another date in the name of the file leaves a calculated title a calculated one, also for a period with a "/" and for
	 * a file the folder shows with a number. Another title is a written one.
	 */
	public void testRenameWithCalculatedTitle() throws Exception {
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		FilingFixture.change(FilingFixture.root(), """
			area -> {
			  kind = new(`scriniarius:Kind`)..set(`scriniarius:Kind#name`, "Bill"@en)..set(`scriniarius:Kind#titlePattern`, "{kind} {subject} {period}");
			  [1, 2].foreach(n -> new(`scriniarius:Document`)
			    ..set(`scriniarius:Document#area`, $area)
			    ..set(`scriniarius:Document#kind`, $kind)
			    ..set(`scriniarius:Document#subject`, "Hosting")
			    ..set(`scriniarius:Document#period`, "08/2026")
			    ..set(`scriniarius:Document#documentDate`, dateFormat("yyyy-MM-dd").parse("2026-09-01"))
			    ..set(`scriniarius:Document#file`, binary(name: "a.dwg", data: "Content " + toString($n), contentType: "image/vnd.dwg", encoding: "utf-8"))
			    ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`));
			}""", FilingFixture.area());

		rename("2026-09-01 Bill Hosting 08_2026 (2).dwg", "2026-09-02 Bill Hosting 08_2026 (2).dwg");
		assertCalculated("Bill Hosting 08/2026; 2026-09-01", "Bill Hosting 08/2026; 2026-09-02");
		rename("2026-09-02 Bill Hosting 08_2026.dwg", "2026-09-03 Bill Hosting 08_2026.dwg");
		assertCalculated("Bill Hosting 08/2026; 2026-09-01", "Bill Hosting 08/2026; 2026-09-03");
		rename("2026-09-03 Bill Hosting 08_2026.dwg", "2026-09-04 New.dwg");
		assertCalculated("Bill Hosting 08/2026; 2026-09-01");
		assertEquals(List.of("Bill Hosting 08/2026; 2026-09-01", "New; 2026-09-04"), titles("true"));
	}

	private void rename(String name, String to) throws Exception {
		// Otherwise a former name works for a while, whatever the file is called.
		ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		assertListed(INBOX, encoded(name));
		assertEquals(201, send(_writeToken, "MOVE", INBOX + "/" + encoded(name),
			Map.of("Destination", "http://localhost" + INBOX + "/" + encoded(to)), "")._status);
		HistoryUtils.updateSessionRevision();
	}

	private void assertCalculated(String... expected) {
		assertEquals(List.of(expected), titles("$d.get(`scriniarius:Document#writtenTitle`) == null"));
	}

	private Object titles(String condition) {
		return FilingFixture.eval(_anna, "all(`scriniarius:Document`).filter(d -> " + condition + ").map(d -> $d.get(`scriniarius:Document#name`) + '; ' + "
			+ "dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`))).toList().sort()");
	}

	private void assertRenamed(String added, String renamed, String expected) throws Exception {
		assertRenamed(added, added, renamed, expected);
	}

	private void assertRenamed(String added, String shown, String renamed, String expected) throws Exception {
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		assertEquals(201, send(_writeToken, "PUT", INBOX + "/" + encoded(added), Map.of(), "AC1032")._status);
		// Otherwise the name it was stored under works for a while, whatever the file is called.
		ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		assertListed(INBOX, encoded(shown));
		assertEquals(201, send(_writeToken, "MOVE", INBOX + "/" + encoded(shown),
			Map.of("Destination", "http://localhost" + INBOX + "/" + encoded(renamed)), "")._status);
		HistoryUtils.updateSessionRevision();
		assertEquals(expected, FilingFixture.eval(_anna, "all(`scriniarius:Document`)"
			+ ".map(d -> $d.get(`scriniarius:Document#name`) + '; ' + if($d.get(`scriniarius:Document#documentDate`) == null, 'none', "
			+ "dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`)))).toList().singleElement()"));
	}

	private static String encoded(String name) {
		return URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
	}

	/** Nothing in a delivered file runs as the user; a PDF is shown by the browser. */
	public void testSecurityHeaders() throws Exception {
		String page = "<html><script>alert(1)</script></html>";
		assertEquals(201, send(_writeToken, "PUT", INBOX + "/page.html", Map.of(), page)._status);
		assertEquals(201, send(_writeToken, "PUT", INBOX + "/lie.pdf", Map.of("Content-Type", "application/pdf"), page)._status);
		FilingFixture.stopReading();
		try {
			assertEquals(201, send(_writeToken, "PUT", INBOX + "/scan.pdf", Map.of(), pdf("Scan"))._status);

			assertHeaders(200, "GET", "page.html", Map.of(), "sandbox");
			assertHeaders(200, "HEAD", "page.html", Map.of(), "sandbox");
			assertHeaders(206, "GET", "page.html", Map.of("Range", "bytes=6-13"), "sandbox");
			assertHeaders(416, "GET", "page.html", Map.of("Range", "bytes=9999-"), "sandbox");
			String tag = send(_readToken, "HEAD", INBOX + "/page.html", Map.of(), "")._headers.get("ETag");
			assertHeaders(304, "GET", "page.html", Map.of("If-None-Match", tag), "sandbox");
			assertHeaders(200, "GET", "scan.pdf", Map.of(), null);
			assertHeaders(200, "HEAD", "scan.pdf", Map.of(), null);
			assertHeaders(206, "GET", "scan.pdf", Map.of("Range", "bytes=0-9"), null);
			assertEquals("application/pdf", send(_readToken, "GET", INBOX + "/scan.pdf", Map.of(), "")._headers.get("Content-Type"));

			String lie = send(_readToken, "HEAD", INBOX + "/lie.pdf", Map.of(), "")._headers.get("Content-Type");
			assertHeaders(200, "GET", "lie.pdf", Map.of(), "application/pdf".equals(lie) ? null : "sandbox");
		} finally {
			FilingFixture.startReading();
		}
	}

	private void assertHeaders(int status, String method, String file, Map<String, String> headers, String policy) throws Exception {
		Answer answer = send(_readToken, method, INBOX + "/" + file, headers, "");
		assertEquals(method + " " + file + " " + headers, status, answer._status);
		assertEquals("nosniff", answer._headers.get("X-Content-Type-Options"));
		assertEquals(file, policy, answer._headers.get("Content-Security-Policy"));
	}

	private void assertListed(String folder, String name) throws Exception {
		HistoryUtils.updateSessionRevision();
		String list = send(_readToken, "PROPFIND", folder, Map.of("Depth", "1"), "")._body.toString();
		assertTrue(list, list.contains(folder + "/" + name + "<"));
		assertEquals(200, send(_readToken, "HEAD", folder + "/" + name, Map.of(), "")._status);
	}

	private void assertDownloadName(String expected, String title, String date, String fileName) throws Exception {
		FilingFixture.clearArchive();
		FilingFixture.change(FilingFixture.root(), """
			new(`scriniarius:Document`)
				..set(`scriniarius:Document#area`, scriniariusAreas().firstElement())
				..set(`scriniarius:Document#name`, "%s")
				..set(`scriniarius:Document#documentDate`, %s)
				..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)
				..set(`scriniarius:Document#file`, binary(name: "%s", data: "content", contentType: "application/octet-stream", encoding: "utf-8"))""".formatted(title,
			date == null ? "null" : "dateFormat('yyyy-MM-dd').parse('" + date + "')", fileName));
		HistoryUtils.updateSessionRevision();
		assertEquals(expected, FilingFixture.eval(_anna, "scriniariusDownloadName(all(`scriniarius:Document`).singleElement())"));
		assertEquals("The same in the file manager.", 207, send(_readToken, "PROPFIND",
			INBOX + "/" + URLEncoder.encode(expected, StandardCharsets.UTF_8).replace("+", "%20"),
			Map.of("Depth", "0"), "")._status);
	}

	/**
	 * Windows asks for the folder above the endpoint before it asks the user for the password, and calls the address invalid if there is
	 * none. Everything else at the root is left to the application.
	 */
	public void testRootOfTheApplication() throws Exception {
		for (String root : List.of("/scriniarius", "/scriniarius/")) {
			Answer options = send(null, "OPTIONS", root, Map.of(), "");
			assertEquals(200, options._status);
			assertEquals("1", options._headers.get("DAV"));
			assertEquals("DAV", options._headers.get("MS-Author-Via"));
			assertTrue(options._headers.get("Allow").contains("PROPFIND"));

			assertFolders(List.of("/scriniarius/"), send(null, "PROPFIND", root, Map.of("Depth", "0"), ""));
			assertFolders(List.of("/scriniarius/", BASE + "/"), send(null, "PROPFIND", root, Map.of("Depth", "1"), ""));
			assertEquals(403, send(null, "PROPFIND", root, Map.of("Depth", "infinity"), "")._status);
			assertEquals(403, send(null, "PROPFIND", root, Map.of(), "")._status);

			for (String method : List.of("GET", "HEAD", "POST", "PUT", "DELETE", "MKCOL", "PROPPATCH")) {
				assertTrue(method, send(null, method, root, Map.of(), "")._application);
			}
		}
		for (String uri : List.of("/scriniarius/view/", "/scriniarius/mcp", "/scriniarius/index.html")) {
			assertTrue(uri, send(null, "OPTIONS", uri, Map.of(), "")._application);
			assertTrue(uri, send(null, "PROPFIND", uri, Map.of("Depth", "0"), "")._application);
		}
		assertEquals("The endpoint itself needs a sign-in.", 401, send(null, "PROPFIND", BASE, Map.of("Depth", "0"), "")._status);
		assertLogged();
	}

	private static void assertFolders(List<String> expected, Answer answer) {
		String list = answer._body.toString();
		assertEquals(list, 207, answer._status);
		assertEquals(expected, Pattern.compile("<D:href>([^<]*)</D:href>").matcher(list).results().map(match -> match.group(1)).toList());
		assertEquals(list, expected.size(), list.split("<D:collection/>", -1).length - 1);
		assertTimes(list);
	}

	/** Windows connects no drive if a time has fractions of a second, and HTTP wants two digits for the day. */
	public void testTimes() throws Exception {
		assertEquals(201, send(_writeToken, "PUT", INBOX + "/notes.txt", Map.of(), "Text")._status);
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Document`).singleElement()
				.set(`scriniarius:Document#fileChanged`, dateFormat("yyyy-MM-dd HH:mm:ss.SSS Z").parse("2027-01-02 03:04:05.678 +0000"))""");
		HistoryUtils.updateSessionRevision();

		String list = send(_readToken, "PROPFIND", INBOX, Map.of("Depth", "1"), "")._body.toString();
		assertTimes(list);
		assertTrue(list, list.contains("<D:creationdate>2027-01-02T03:04:05Z</D:creationdate>"));
		assertTrue(list, list.contains("<D:getlastmodified>Sat, 02 Jan 2027 03:04:05 GMT</D:getlastmodified>"));
		assertTimes(send(_readToken, "PROPFIND", BASE, Map.of("Depth", "1"), "")._body.toString());
	}

	private static void assertTimes(String list) {
		int count = list.split("<D:response>", -1).length - 1;
		assertTrue(list, count > 0);
		assertEquals(list, count, Pattern.compile("<D:creationdate>\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ</D:creationdate>")
			.matcher(list).results().count());
		assertEquals(list, count, Pattern
			.compile("<D:getlastmodified>[A-Z][a-z]{2}, \\d\\d [A-Z][a-z]{2} \\d{4} \\d\\d:\\d\\d:\\d\\d GMT</D:getlastmodified>")
			.matcher(list).results().count());
	}

	/** The single area is not listed, its folders are; the address with the area answers as before. */
	public void testSingleAreaIsNotListed() throws Exception {
		String top = send(_readToken, "PROPFIND", BASE + "/", Map.of("Depth", "1"), "")._body.toString();
		assertEquals(top, 3, top.split("<D:href>", -1).length - 1);
		assertFalse(top, top.contains("Archiv"));
		String page = send(_readToken, "GET", BASE + "/", Map.of(), "")._body.toString();
		assertFalse(page, page.contains("Archiv"));
		assertEquals(207, send(_readToken, "PROPFIND", BASE + "/Archiv", Map.of("Depth", "1"), "")._status);

		assertEquals(201, send(_writeToken, "PUT", BASE + "/inbox/scan.pdf", Map.of(),
			new String(FilingFixture.pdf("Top"), StandardCharsets.ISO_8859_1))._status);
		assertEquals(1, documents("true").size());

		FilingFixture.area("Company");
		HistoryUtils.updateSessionRevision();
		String several = send(_readToken, "PROPFIND", BASE + "/", Map.of("Depth", "1"), "")._body.toString();
		assertEquals(several, 3, several.split("<D:href>", -1).length - 1);
		assertTrue(several, several.contains("Archiv") && several.contains("Company"));
		assertEquals(404, send(_readToken, "PROPFIND", BASE + "/inbox", Map.of("Depth", "0"), "")._status);
		assertLogged();
	}

	/** Another area is no target for a document here: the refusal is logged, the document stays. */
	public void testMoveToAnotherArea() throws Exception {
		FilingFixture.area("Company");
		HistoryUtils.updateSessionRevision();
		String uri = INBOX + "/scan.pdf";
		assertEquals(201, send(_writeToken, "PUT", uri, Map.of(),
			new String(FilingFixture.pdf("Moved"), StandardCharsets.ISO_8859_1))._status);

		for (String method : List.of("MOVE", "COPY")) {
			_log.clear();
			Answer answer = send(_writeToken, method, uri,
				Map.of("Destination", "http://localhost" + BASE + "/Company/inbox/scan.pdf"), "");
			assertEquals(method, 403, answer._status);
			assertFalse(method, answer._body.toString().isEmpty());
			assertLogged(method + " " + uri + ": " + answer._body);
		}
		assertEquals(1, documents("$d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`) == 'Archiv'").size());
		assertEquals(1, documents("true").size());
	}

	/** A copy within the dossier is refused: deleting or saving it would hit the document itself. */
	public void testCopyWithinDossier() throws Exception {
		FilingFixture.dossiers(List.of("House", "Tax", "Car"));
		HistoryUtils.updateSessionRevision();
		String house = BASE + "/Archiv/dossiers/House";
		String tax = BASE + "/Archiv/dossiers/Tax";
		String content = pdf("Bill");
		assertEquals(201, send(_writeToken, "PUT", house + "/Bill.pdf", Map.of(), content)._status);
		FilingFixture.awaitRead();
		FilingFixture.change(FilingFixture.root(), """
			{
			  area = scriniariusAreas().firstElement();
			  tag = new(`scriniarius:Tag`)..set(`scriniarius:Tag#area`, $area)..set(`scriniarius:Tag#name`, "paid");
			  all(`scriniarius:Document`).singleElement()..set(`scriniarius:Document#name`, "Bill")..set(`scriniarius:Document#tags`, [$tag]);
			}""");
		HistoryUtils.updateSessionRevision();
		String document = house + "/" + fileName();

		String copy = house + "/Bill%202.pdf";
		assertCopyRefused(document, copy);
		assertEquals(404, send(_readToken, "GET", copy, Map.of(), "")._status);
		assertEquals(404, send(_writeToken, "DELETE", copy, Map.of(), "")._status);
		assertBill(content, "House");
		send(_writeToken, "PUT", house + "/Bill%202.pdf", Map.of(), pdf("Other"));
		FilingFixture.awaitRead();
		assertEquals("What is saved under the name of the copy does not reach the document.", 1,
			documents("$d.get(`scriniarius:Document#name`) == 'Bill' && $d.get(`scriniarius:Document#tags`).size() == 1").size());
		FilingFixture.change(FilingFixture.root(),
			"all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) != 'Bill').foreach(d -> $d.delete())");
		HistoryUtils.updateSessionRevision();
		assertBill(content, "House");

		// Into another dossier it is the same document, which only leaves that one when it is deleted there.
		assertEquals(201, send(_writeToken, "COPY", document, Map.of("Destination", "http://localhost" + tax + "/Bill.pdf"), "")._status);
		assertBill(content, "House", "Tax");
		assertCopyRefused(document, tax + "/Bill%203.pdf");
		assertCopyRefused(tax + "/Bill.pdf", house + "/Bill%203.pdf");
		assertEquals(204, send(_writeToken, "DELETE", tax + "/Bill.pdf", Map.of(), "")._status);
		assertBill(content, "House");
		assertEquals(List.of("Read by the model"), deleted());

		// From the last one, it is deleted and can be restored.
		assertEquals(204, send(_writeToken, "DELETE", document, Map.of(), "")._status);
		HistoryUtils.updateSessionRevision();
		assertEquals(List.of("Bill", "Read by the model"), deleted());
		FilingFixture.change(_anna, "scriniariusRestore(scriniariusDeletedDocuments(scriniariusAreas().firstElement(), 10)[0])");
		HistoryUtils.updateSessionRevision();
		assertBill(content, "House");
	}

	private static Object deleted() {
		return FilingFixture.eval(FilingFixture.root(),
			"scriniariusDeletedDocuments(scriniariusAreas().firstElement(), 10).map(d -> $d.get(`scriniarius:DeletedDocument#name`))");
	}

	private void assertCopyRefused(String document, String copy) throws Exception {
		_log.clear();
		Answer answer = send(_writeToken, "COPY", document, Map.of("Destination", "http://localhost" + copy), "");
		assertEquals(403, answer._status);
		assertEquals("The document is already in this dossier.", answer._body.toString());
		assertLogged("COPY " + document + ": The document is already in this dossier.");
	}

	/** How the only document is called in an address. */
	private String fileName() {
		return URLEncoder.encode((String) FilingFixture.eval(_anna, "scriniariusDownloadName(all(`scriniarius:Document`).singleElement())"),
			StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static void assertBill(String content, String... dossiers) throws Exception {
		assertEquals(content, stored());
		assertEquals(List.of(dossiers), FilingFixture.eval(FilingFixture.root(),
			"all(`scriniarius:Document`).singleElement().get(`scriniarius:Document#dossiers`).map(d -> label($d)).sort()"));
		assertEquals(1, documents("$d.get(`scriniarius:Document#tags`).size() == 1").size());
	}

	private void assertForbidden(String method, String uri, Map<String, String> headers) throws Exception {
		Answer answer = send(_writeToken, method, uri, headers, "");
		assertEquals(method, 403, answer._status);
		assertEquals(method, "", answer._body.toString());
	}

	/** Checks that the servlet has logged exactly the given refusals, and no credential. */
	private void assertLogged(String... refusals) {
		List<LogEntry> entries =
			_log.getLogEntries().stream().filter(entry -> entry.getCaller() == WebDavServlet.class).toList();
		assertEquals(List.of(refusals).stream().map(refusal -> "Refused the WebDAV request " + refusal).toList(),
			entries.stream().map(LogEntry::getMessage).toList());
		for (LogEntry entry : entries) {
			assertEquals(Level.WARN, entry.getPriority());
			for (String token : List.of(_writeToken, _readToken)) {
				assertFalse(entry.getMessage().contains(token));
				assertFalse(entry.getMessage().contains(_client.credential(token)));
			}
		}
	}

	private String token(String permission) {
		return TLContextManager.inPersonContext(_anna,
			() -> AccessTokens.create(_anna, "Test", null, List.of(permission), null).plain());
	}

	private static List<?> documents(String condition) {
		HistoryUtils.updateSessionRevision();
		return (List<?>) FilingFixture.eval(FilingFixture.root(),
			"all(`scriniarius:Document`).filter(d -> " + condition + ").toList()");
	}

	private interface Check {
		void run() throws Exception;
	}

	private static void withConfig(String property, Object value, Check check) throws Exception {
		Object before = config().value(config().descriptor().getProperty(property));
		configure(property, value);
		ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		try {
			check.run();
		} finally {
			configure(property, before);
			ModuleUtil.INSTANCE.restart(WebDavService.Module.INSTANCE);
		}
	}

	private static ConfigurationItem config() {
		try {
			return ApplicationConfig.getInstance().getServiceConfiguration(WebDavService.class);
		} catch (Exception ex) {
			throw new AssertionError(ex);
		}
	}

	private static void configure(String property, Object value) {
		config().update(config().descriptor().getProperty(property), value);
	}

	private Answer send(String token, String method, String uri, Map<String, String> headers, String content)
			throws Exception {
		return _client.send(token, method, uri, headers, content);
	}

	/** The services of the filing, and the file access. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestWebDavServlet.class, WebDavService.Module.INSTANCE,
			MaintenanceWindowManager.Module.INSTANCE);
	}
}
