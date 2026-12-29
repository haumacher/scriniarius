/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.security.Security;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.channel.ClientChannel;
import org.apache.sshd.client.channel.ClientChannelEvent;
import org.apache.sshd.client.future.AuthFuture;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.util.net.SshdSocketAddress;
import org.apache.sshd.core.CoreModuleProperties;
import org.apache.sshd.sftp.client.SftpClient;
import org.apache.sshd.sftp.client.SftpClient.CloseableHandle;
import org.apache.sshd.sftp.client.SftpClient.OpenMode;
import org.apache.sshd.sftp.client.SftpClientFactory;
import org.apache.sshd.sftp.common.SftpConstants;
import org.apache.sshd.sftp.common.SftpException;

import com.top_logic.ai.core.agent.ToolContext;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.core.tools.model.InstanceBrowserTool;
import com.top_logic.ai.core.tools.script.QueryTool;
import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.base.security.util.Secret;
import com.top_logic.basic.Logger.LogEntry;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.AliasManager;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.tools.CollectingLogListener;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.element.accesstoken.SecretTokens;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBaseFactory;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.sftp.AccessKeyCheck;
import de.haumacher.scriniarius.sftp.AccessNameCheck;
import de.haumacher.scriniarius.sftp.SftpInboxService;
import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Test for {@link SftpInboxService}, with an SFTP client that signs in at a port of this machine.
 */
@SuppressWarnings("javadoc")
public class TestSftpInbox extends BasicTestCase {

	/** The names of accesses, with which devices sign in. */
	private static final String HALL = "Hall_1.scan-A";

	private static final String OFFICE = "office";

	private static final String HOME = "Home of Anna";

	private static final String AREAS =
		"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`))";

	private static final long MAX_FILE_SIZE = 100_000;

	private static final Duration TIMEOUT = Duration.ofSeconds(20);

	/** Kept for all tests, since making the keys of a server takes time. */
	private static Path _directory;

	private static SshClient _client;

	private int _port;

	private Person _anna;

	private Person _ben;

	/** The area of Anna, whose documents Ben does not see. */
	private TLObject _home;

	private CollectingLogListener _log;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}"
			: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		_anna = FilingFixture.account("sftp-test-anna");
		_ben = FilingFixture.account("sftp-test-ben");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		FilingFixture.change(FilingFixture.root(), "all(`sftp:Access`).delete()");
		_home = FilingFixture.area(HOME, _anna);
		if (_directory == null) {
			_directory = Files.createTempDirectory("sftp-inbox-test");
		}
		configure(webDavConfig(), "max-file-size", Long.valueOf(MAX_FILE_SIZE));
		_log = new CollectingLogListener(Set.of(Level.INFO, Level.WARN, Level.ERROR, Level.FATAL), true);
	}

	@Override
	protected void tearDown() throws Exception {
		stop();
		_log.deactivate();
		FilingFixture.awaitRead();
		configure(sftpConfig(), SftpInboxService.Config.PORT, "");
		webDavConfig().reset(webDavConfig().descriptor().getProperty("max-file-size"));
		super.tearDown();
	}

	/** A statement of a bank that comes this way is read by its parser. */
	public void testStatement() throws Exception {
		start();
		try (ClientSession session = signIn(HALL, createWithPassword(HALL)); SftpClient sftp = sftp(session)) {
			put(sftp, "/statement.pdf", BankSamples.someStatement());
		}
		BankSamples.assertStatementRead();
	}

	/**
	 * With a key of each type and with a password, a PDF becomes a document of the area of the
	 * access, in whatever folder it is put, and is filed.
	 */
	public void testFilesBecomeDocuments() throws Exception {
		start();
		List<KeyPair> keys = List.of(KeyUtils.generateKeyPair("ssh-rsa", 2048),
			KeyUtils.generateKeyPair("ecdsa-sha2-nistp256", 256), KeyUtils.generateKeyPair("ssh-ed25519", 256));
		for (KeyPair key : keys) {
			createWithKey(KeyUtils.getKeyType(key), PublicKeyEntry.toString(key.getPublic()) + " scanner@hall");
		}
		String password = createWithPassword(HALL);
		assertTrue(password, password.matches("[A-Za-z0-9]{24}"));

		byte[] content = FilingFixture.pdf("Umlauts");
		String name = "Rechnung für Müller 2026.pdf";
		try (ClientSession session = signIn(KeyUtils.getKeyType(keys.get(0)), keys.get(0)); SftpClient sftp = sftp(session)) {
			put(sftp, "/Scans/Büro 1/" + name, content);
			assertEquals("The document is there when the file is closed.", 1, documents());
			assertEquals("It is in the area, in no dossier, and no user has added it.", List.of(HOME, Boolean.TRUE, Boolean.TRUE),
				eval(FilingFixture.root(), "all(`scriniarius:Document`).flatMap(d -> [$d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`), "
					+ "$d.get(`scriniarius:Document#dossiers`).isEmpty(), $d.get(`scriniarius:Document#owner`) == null])"));
			assertEquals("Who has no access to the area does not see it.", List.of(), eval(_ben, "all(`scriniarius:Document`)"));
			assertEquals(List.of(name),
				eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())"));
			assertEquals(List.of(Base64.getEncoder().encodeToString(content)),
				eval(_anna, "all(`scriniarius:Document`).map(d -> base64Encode($d.get(`scriniarius:Document#file`)))"));
			put(sftp, "second file.pdf", FilingFixture.pdf("Second"));
			assertEquals("Two files in one connection.", 2, documents());
		}
		int expected = 2;
		for (KeyPair key : keys.subList(1, keys.size())) {
			try (ClientSession session = signIn(KeyUtils.getKeyType(key), key); SftpClient sftp = sftp(session)) {
				put(sftp, "/scan.pdf", FilingFixture.pdf(KeyUtils.getKeyType(key)));
				assertEquals(++expected, documents());
			}
		}
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			put(sftp, "/scan.pdf", FilingFixture.pdf("Password"));
			assertEquals(++expected, documents());
			put(sftp, "/again.pdf", FilingFixture.pdf("Password"));
			assertEquals("The area has it already.", expected, documents());
		}
		await("The documents are filed.", () -> Boolean.TRUE.equals(eval(_anna,
			"all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) != \"Read by the model\").isEmpty()")));
		await("The use of each is recorded.", () -> Boolean.TRUE.equals(eval(FilingFixture.root(),
			"all(`sftp:Access`).filter(a -> $a.get(`sftp:Access#lastUsed`) == null).isEmpty()")));
		assertEquals(Set.of(), incoming());
		assertLogged(0, password);
		assertNoProblem();
	}

	/**
	 * While the application is maintained, a device learns that its file is not taken. After the restart at the end,
	 * it stores the file.
	 */
	public void testMaintenance() throws Exception {
		start();
		String password = createWithPassword(HALL);
		byte[] content = FilingFixture.pdf("Later");
		MaintenanceWindowManager.getInstance().enterMaintenanceWindow();
		try {
			try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
				put(sftp, "/later.pdf", content);
				fail("The file is refused.");
			} catch (SftpException ex) {
				assertTrue(ex.getMessage(), ex.getMessage().contains("The application is being maintained. Try again in a few minutes."));
			}
			assertEquals(0, documents());
			assertEquals(Set.of(), incoming());
			assertLogged(1, "Refused the file 'later.pdf' that '" + HALL + "' sent over SFTP: The application is being maintained.");
			ModuleUtil.INSTANCE.restart(KnowledgeBaseFactory.Module.INSTANCE);
		} finally {
			MaintenanceWindowManager.getInstance().leaveMaintenanceWindow();
		}
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			put(sftp, "/later.pdf", content);
		}
		assertEquals(1, documents());
		assertEquals("Nothing has failed.", List.of(), _log.getLogEntries().stream()
			.filter(entry -> entry.getCaller() == SftpInboxService.class && entry.getPriority() == Level.ERROR).toList());
	}

	/** Whatever is wrong with a sign-in, it is refused after a second, and the log says for whom. */
	public void testRefusedSignIns() throws Exception {
		start();
		KeyPair key = KeyUtils.generateKeyPair("ssh-ed25519", 256);
		createWithKey("with-key", PublicKeyEntry.toString(key.getPublic()));
		String password = createWithPassword(HALL);
		String other = createWithPassword(OFFICE);
		String revoked = createWithPassword("revoked");
		deleteAccess("revoked");
		String token = TLContextManager.inPersonContext(_anna, () -> AccessTokens
			.create(_anna, "Test", null, List.of(WebDavService.WRITE_PERMISSION), null).plain());
		String accountPassword = "Account-Password-1";
		setAccountPassword(_anna, accountPassword);

		// All at once, since each of them takes a second.
		List<ClientSession> sessions = new ArrayList<>();
		List<AuthFuture> attempts = new ArrayList<>();
		long start = System.nanoTime();
		List<String> passwords = List.of("x" + password, other, revoked);
		for (String wrong : passwords) {
			attempts.add(attempt(sessions, HALL, wrong, null));
		}
		attempts.add(attempt(sessions, "revoked", revoked, null));
		// An account is no access.
		attempts.add(attempt(sessions, _anna.getName(), token, null));
		attempts.add(attempt(sessions, _anna.getName(), accountPassword, null));
		attempts.add(attempt(sessions, _anna.getName(), password, null));
		attempts.add(attempt(sessions, "nobody\nknows", password, null));
		attempts.add(attempt(sessions, HALL.toLowerCase(Locale.ROOT), password, null));
		attempts.add(attempt(sessions, "with-key", null, KeyUtils.generateKeyPair("ssh-ed25519", 256)));
		attempts.add(attempt(sessions, HALL, null, key));
		for (AuthFuture attempt : attempts) {
			assertTrue(attempt.await(TIMEOUT));
			assertFalse(attempt.isSuccess());
			assertTrue(millisSince(start) >= 1000);
		}
		for (ClientSession session : sessions) {
			session.close(true);
		}
		assertLogged(attempts.size(), "Refused the sign-in of");
		assertLogged(4, "Refused the sign-in of '" + HALL + "' over SFTP from /127.0.0.1:");
		assertLogged(1, "'nobody?knows'");
		assertLogged(2, "with a wrong key");
		for (String secret : List.of(password, other, revoked, token, accountPassword)) {
			assertLogged(0, secret);
		}

		signIn(HALL, password).close();
		signIn("with-key", key).close();
	}

	/** The third wrong attempt is the last one of a connection. */
	public void testThreeWrongAttempts() throws Exception {
		start();
		String password = createWithPassword(HALL);
		long start = System.nanoTime();
		try (ClientSession session = connect(HALL)) {
			for (String wrong : List.of("first", "second", "third")) {
				session.addPasswordIdentity(wrong);
			}
			session.addPasswordIdentity(password);
			AuthFuture auth = session.auth();
			assertTrue(auth.await(TIMEOUT));
			assertFalse("The right one comes too late.", auth.isSuccess());
			assertTrue(session.waitFor(EnumSet.of(ClientSession.ClientSessionEvent.CLOSED), TIMEOUT)
				.contains(ClientSession.ClientSessionEvent.CLOSED));
		}
		assertTrue(millisSince(start) >= 3000);
		assertLogged(3, "Refused the sign-in of");
	}

	/** An access that is deleted stores nothing more, not even in an open connection. */
	public void testDeletedAccess() throws Exception {
		start();
		String password = createWithPassword(HALL);
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			CloseableHandle file = sftp.open("/scan.pdf", OpenMode.Write, OpenMode.Create);
			byte[] content = FilingFixture.pdf("Revoked");
			sftp.write(file, 0, content);
			awaitUseRecorded();
			deleteAccess(HALL);
			assertFailure(SftpConstants.SSH_FX_PERMISSION_DENIED, "The access was deleted.", file::close);
			assertFailure(SftpConstants.SSH_FX_PERMISSION_DENIED, "The access was deleted.",
				() -> put(sftp, "/next.pdf", content));
		}
		assertEquals(0, documents());
		assertEquals(Set.of(), incoming());
	}

	/** With its area, an access is deleted, and does not keep the area from being deleted. */
	public void testDeletedArea() throws Exception {
		start();
		String password = createWithPassword(HALL);
		createWithPassword(OFFICE, FilingFixture.area());
		assertEquals(2, accesses());
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			awaitUseRecorded();
			FilingFixture.change(FilingFixture.root(), "area -> $area.delete()", _home);
			assertEquals(List.of(OFFICE), eval(FilingFixture.root(), "all(`sftp:Access`).map(a -> $a.get(`sftp:Access#name`))"));
			assertFailure(SftpConstants.SSH_FX_PERMISSION_DENIED, "The access was deleted.",
				() -> put(sftp, "/scan.pdf", FilingFixture.pdf("Late")));
		}
		assertEquals(0, documents());
	}

	/** Only the device knows whether a file is complete: a connection that ends stores nothing. */
	public void testCutConnection() throws Exception {
		start();
		String password = createWithPassword(HALL);
		byte[] content = FilingFixture.pdf("Cut");
		for (int length : new int[] { content.length / 2, content.length }) {
			ClientSession session = signIn(HALL, password);
			SftpClient sftp = sftp(session);
			CloseableHandle file = sftp.open("/scan.pdf", OpenMode.Write, OpenMode.Create);
			// Returns when the server has the content.
			sftp.write(file, 0, content, 0, length);
			assertEquals(1, incoming().size());
			session.getIoSession().close(true);

			await("The temporary file is deleted.", () -> incoming().isEmpty());
			session.close(true);
		}
		// The orderly end of a connection is no closing of the file either.
		ClientSession session = signIn(HALL, password);
		SftpClient sftp = sftp(session);
		sftp.write(sftp.open("/scan.pdf", OpenMode.Write, OpenMode.Create), 0, content);
		session.disconnect(11, "Goodbye");
		await("The temporary file is deleted.", () -> incoming().isEmpty());
		session.close(true);

		stop();
		assertEquals(0, documents());
		assertLogged(3, "The connection ended before the file '/scan.pdf' was complete.");
	}

	/** What the application refuses fails at the device with the reason, and nothing is stored. */
	public void testRefusedFiles() throws Exception {
		start();
		String password = createWithPassword(HALL);
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			CloseableHandle text = sftp.open("/~notes.csv", OpenMode.Write, OpenMode.Create);
			sftp.write(text, 0, "Some text".getBytes(StandardCharsets.UTF_8));
			assertFailure(SftpConstants.SSH_FX_FAILURE, FilingFixture.refused("~notes.csv"), text::close);

			CloseableHandle large = sftp.open("/large.pdf", OpenMode.Write, OpenMode.Create);
			byte[] block = new byte[30_000];
			for (int n = 0; n < 3; n++) {
				sftp.write(large, n * block.length, block);
			}
			String tooLarge = "The file is larger than 100,000 bytes.";
			assertFailure(SftpConstants.SSH_FX_FAILURE, tooLarge, () -> sftp.write(large, 3 * block.length, block));
			assertEquals("The space is free at once.", Set.of(), incoming());
			assertFailure(SftpConstants.SSH_FX_FAILURE, tooLarge, () -> sftp.write(large, 0, block));
			assertFailure(SftpConstants.SSH_FX_FAILURE, tooLarge, large::close);

			assertEquals("The connection still works.", List.of(), list(sftp, "/"));
			put(sftp, "/scan.pdf", FilingFixture.pdf("Good"));
		}
		assertEquals(1, documents());
		assertLogged(2, "Refused the file");
	}

	/** A failure that is no decision is one for the device as well, and the log has its reason. */
	public void testFailureIsReported() throws Exception {
		Object target = sftpConfig().value(sftpConfig().descriptor().getProperty(SftpInboxService.Config.TARGET_FOLDER));
		configure(sftpConfig(), SftpInboxService.Config.TARGET_FOLDER, ExprFormat.INSTANCE.getValue("target", "area -> 'missing'"));
		try {
			start();
			String password = createWithPassword(HALL);
			try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
				assertFailure(SftpConstants.SSH_FX_FAILURE, "The file could not be stored.",
					() -> put(sftp, "/scan.pdf", FilingFixture.pdf("Failure")));
			}
			assertEquals(Set.of(), incoming());
			assertLogged(1, "The file 'scan.pdf' received over SFTP could not be stored.");
		} finally {
			stop();
			configure(sftpConfig(), SftpInboxService.Config.TARGET_FOLDER, target);
		}
	}

	/**
	 * A scan becomes a document of the area of the access, seen by its members and by nobody else. The
	 * same file gives one document in each area, and an access whose area was changed fills the new one.
	 */
	public void testAreaOfTheAccess() throws Exception {
		TLObject work = FilingFixture.area("Work of Ben", _ben);
		start();
		String hall = createWithPassword(HALL);
		String office = createWithPassword(OFFICE, work);
		String second = createWithPassword("second", work);
		byte[] content = FilingFixture.pdf("Same");
		send(HALL, hall, content);
		assertEquals(List.of(HOME), eval(_anna, AREAS));
		assertEquals(List.of(), eval(_ben, AREAS));

		send(OFFICE, office, content);
		assertEquals("The other area has a document of its own.", List.of("Work of Ben"), eval(_ben, AREAS));
		send("second", second, content);
		assertEquals("Through another access of the same area, it is the same document.", 2, documents());
		assertEquals(List.of(HOME), eval(_anna, AREAS));

		FilingFixture.change(FilingFixture.root(),
			"area -> all(`sftp:Access`).filter(a -> $a.get(`sftp:Access#name`) == '" + HALL + "').foreach(a -> $a.set(`sftp:Access#target`, $area))", work);
		send(HALL, hall, FilingFixture.pdf("After the change"));
		assertEquals("What was sent before stays where it is.", List.of(HOME), eval(_anna, AREAS));
		assertEquals(List.of("Work of Ben", "Work of Ben"), eval(_ben, AREAS));
	}

	/** A scanner that is set up goes on storing when its area is renamed, closed, or could not be deleted. */
	public void testAreaChangesBehindTheAccess() throws Exception {
		TLObject work = FilingFixture.area("Work");
		start();
		String office = createWithPassword(OFFICE, work);
		send(OFFICE, office, FilingFixture.pdf("Open"));
		assertEquals("The area is open.", List.of("Work"), eval(_ben, AREAS));

		assertRefused(() -> change(FilingFixture.root(), "all(`scriniarius:Area`).filter(a -> $a.get(`scriniarius:Area#name`) == 'Work').delete()"));
		assertEquals("The area has a document, so it stays, and the access with it.", 1, accesses());

		FilingFixture.change(FilingFixture.root(), "area -> anna -> $area..set(`scriniarius:Area#name`, 'Office 2')"
			+ "..set(`scriniarius:Area#members`, [$anna])", work, _anna);
		send(OFFICE, office, FilingFixture.pdf("Closed"));
		assertEquals(List.of("Office 2", "Office 2"), eval(_anna, AREAS));
		assertEquals("Closed to him, with what was sent before.", List.of(), eval(_ben, AREAS));
	}

	/** The name is what a device can enter, and no two accesses have the same. */
	public void testNames() throws Exception {
		start();
		createWithPassword(HALL);
		createWithPassword("x".repeat(64));
		String invalid = "A name has 1 to 64 characters";
		for (String name : List.of("x".repeat(65), "Hall 1", " Hall", "Büro", "a/b", "a\n")) {
			assertRefused(invalid, () -> createWithPassword(name));
		}
		assertRefused("Enter a name for the access.", () -> createWithPassword(""));
		String used = "There is already an access with the name \"" + HALL + "\".";
		assertRefused(used, () -> createWithPassword(HALL, FilingFixture.area()));
		String key = PublicKeyEntry.toString(KeyUtils.generateKeyPair("ssh-ed25519", 256).getPublic());
		assertRefused(used, () -> createWithKey(HALL, key));
		assertEquals(2, accesses());

		// Without the functions as well.
		assertRefused(() -> change(FilingFixture.root(), "all(`sftp:Access`).foreach(a -> $a.set(`sftp:Access#name`, 'same'))"));
		assertRefused(() -> change(FilingFixture.root(), "all(`sftp:Access`).foreach(a -> $a.set(`sftp:Access#target`, null))"));
	}

	/** Whatever is no area is no target. */
	public void testTargetIsAnArea() throws Exception {
		start();
		FilingFixture.tags(List.of("Tag"));
		TLObject tag = (TLObject) eval(FilingFixture.root(), "all(`scriniarius:Tag`).singleElement()");
		assertRefused(() -> createWithPassword(HALL, tag));
		assertRefused(() -> createWithPassword(HALL, null));
		assertEquals(0, accesses());
	}

	/** The checks of the dialog report a problem at its field. */
	public void testChecksOfTheDialog() throws Exception {
		start();
		createWithPassword(HALL);
		String key = PublicKeyEntry.toString(KeyUtils.generateKeyPair("ssh-ed25519", 256).getPublic());
		assertNull(problem("name", OFFICE, false, null));
		assertContains("A name has 1 to 64 characters", problem("name", "Büro", false, null));
		assertContains("There is already an access", problem("name", HALL, false, null));
		assertNull("Without a key, none is needed.", problem("publicKey", OFFICE, false, "no key"));
		assertNull(problem("publicKey", OFFICE, true, key));
		assertContains("This is not a public key", problem("publicKey", OFFICE, true, "no key"));
		assertContains("Paste the public key", problem("publicKey", OFFICE, true, null));
	}

	/** What the checks of the attribute say to a request for an access. */
	private static String problem(String attribute, String name, boolean withKey, String key) {
		Object request = eval(FilingFixture.root(), "new(`sftp:NewAccess`, transient: true)");
		TLObject object = (TLObject) request;
		object.tUpdateByName("name", name);
		object.tUpdateByName("signIn", eval(FilingFixture.root(), withKey ? "`sftp:SignIn#PublicKey`" : "`sftp:SignIn#Password`"));
		object.tUpdateByName("publicKey", key);
		TLStructuredTypePart part = object.tType().getPart(attribute);
		ConstraintCheck check = attribute.equals("name") ? new AccessNameCheck() : new AccessKeyCheck();
		ResKey problem = check.check(object, part);
		return problem == null ? null : Resources.getSystemInstance().getString(problem);
	}

	/** A device that sends under a temporary name and renames the file gives one document. */
	public void testTemporaryName() throws Exception {
		start();
		String password = createWithPassword(HALL);
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			sftp.mkdir("/new folder");
			assertTrue(sftp.stat("/new folder").isDirectory());
			assertFailure(SftpConstants.SSH_FX_NO_SUCH_FILE, "No such file", () -> sftp.stat("/new folder/scan.pdf"));
			put(sftp, "/new folder/scan.pdf.part", FilingFixture.pdf("Part"));
			sftp.rename("/new folder/scan.pdf.part", "/new folder/scan.pdf");
			assertEquals(FilingFixture.pdf("Part").length, sftp.stat("/new folder/scan.pdf").getSize());
			assertEquals(List.of("scan.pdf"), list(sftp, "/new folder"));
			assertEquals(1, documents());
			assertEquals(List.of("scan.pdf"),
				eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())"));

			put(sftp, "/~tmp0815", FilingFixture.pdf("No extension"));
			sftp.rename("/~tmp0815", "/0815.pdf");
			assertEquals(2, documents());

			put(sftp, "/empty.pdf", new byte[0]);
			assertEquals("An empty file creates nothing.", 2, documents());
		}
		assertEquals(Set.of(), incoming());
	}

	/** Any file is taken unchanged, also under a temporary name; raw photos keep their name. */
	public void testAnyFile() throws Exception {
		start();
		String password = createWithPassword(HALL);
		byte[] content = { 3, -39, -94, -102, 0, 13, 10 };
		int requests = ScriptedProvider.requests().size();
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			put(sftp, "/2026-12-24 passwords.kdbx.part", content);
			sftp.rename("/2026-12-24 passwords.kdbx.part", "/2026-12-24 passwords.kdbx");
			put(sftp, "/IMG_1.nef", new byte[] { 'I', 'I', '*', 0, 8 });
			put(sftp, "/README", "Read me".getBytes(StandardCharsets.UTF_8));
			assertFailure(SftpConstants.SSH_FX_FAILURE, FilingFixture.refused("unknown.tmp"), () -> put(sftp, "/unknown.tmp", content));
		}
		assertEquals(List.of("IMG_1 IMG_1.nef", "README README", "passwords 2026-12-24 passwords.kdbx"), eval(_anna,
			"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#name`) + ' ' + $d.get(`scriniarius:Document#file`).label()).toList().sort()"));
		assertEquals(List.of(3.0), eval(_anna, "[all(`scriniarius:Document`)"
			+ ".filter(d -> $d.get(`scriniarius:Document#filingState`) == `scriniarius:FilingState#unmatched`).size()]"));
		FilingFixture.awaitRead();
		assertEquals(requests, ScriptedProvider.requests().size());
	}

	/** Office and text files are taken as well, also under a temporary name; a lock file is not. */
	public void testOfficeFiles() throws Exception {
		Path directory = Files.createTempDirectory("test-sftp-office");
		OfficeSamples.configure(OfficeSamples.program(directory, FilingFixture.pdf("Converted")).toString(), 60_000);
		try {
			start();
			String password = createWithPassword(HALL);
			byte[] letter = OfficeSamples.file("docx", "Zebra");
			try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
				put(sftp, "/letter.docx.part", letter);
				sftp.rename("/letter.docx.part", "/letter.docx");
				put(sftp, "/notes.txt", "Größe".getBytes(StandardCharsets.UTF_8));
				put(sftp, "/bill.xml", InvoiceSamples.content(InvoiceSamples.UBL));
				assertFailure(SftpConstants.SSH_FX_FAILURE, FilingFixture.refused("~$letter.docx"), () -> put(sftp, "/~$letter.docx", new byte[160]));
			}
			assertEquals(List.of("bill.xml", "letter.docx", "notes.txt"), eval(_anna,
				"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#original`).label()).toList().sort()"));
			// With this program.
			FilingFixture.awaitRead();
		} finally {
			OfficeSamples.configureDefault();
			FileUtilities.deleteR(directory.toFile());
		}
	}

	/** A device sees what it sent and nothing else, and gets nothing but SFTP. */
	public void testNothingButAdding() throws Exception {
		start();
		String password = createWithPassword(HALL);
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			put(sftp, "/scan.pdf", FilingFixture.pdf("First"));
		}
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			assertEquals("/", sftp.canonicalPath("."));
			for (String folder : List.of("/", "/inbox", "/dossiers", "/etc", "../../etc")) {
				assertEquals(List.of(), list(sftp, folder));
			}
			assertFailure(SftpConstants.SSH_FX_NO_SUCH_FILE, "No such file", () -> sftp.open("/scan.pdf", OpenMode.Read));
			assertFailure(SftpConstants.SSH_FX_NO_SUCH_FILE, "No such file", () -> sftp.open("/etc/passwd", OpenMode.Read));

			put(sftp, "/next.pdf", FilingFixture.pdf("Second"));
			assertEquals(List.of("next.pdf"), list(sftp, "/"));
			assertEquals(List.of(), list(sftp, "/inbox"));
			String denied = "Files can only be added";
			assertFailure(SftpConstants.SSH_FX_PERMISSION_DENIED, denied, () -> sftp.open("/next.pdf", OpenMode.Read));
			assertFailure(SftpConstants.SSH_FX_PERMISSION_DENIED, denied, () -> sftp.remove("/next.pdf"));
			sftp.setStat("/next.pdf", new SftpClient.Attributes().perms(0600));
			assertFailure(SftpConstants.SSH_FX_OP_UNSUPPORTED, "Not supported", () -> sftp.symLink("/link", "/etc"));

			CoreModuleProperties.REQUEST_SHELL_REPLY.set(session, Boolean.TRUE);
			CoreModuleProperties.REQUEST_EXEC_REPLY.set(session, Boolean.TRUE);
			for (ClientChannel channel : List.of(session.createShellChannel(), session.createExecChannel("id"),
				session.createSubsystemChannel("other"))) {
				try {
					channel.open().verify(TIMEOUT);
					// The client closes the channel when the server refuses to run anything in it.
					assertTrue(channel.waitFor(EnumSet.of(ClientChannelEvent.CLOSED), TIMEOUT)
						.contains(ClientChannelEvent.CLOSED));
					assertNull(channel.getExitStatus());
				} catch (IOException ex) {
					// Expected: refused.
				} finally {
					channel.close(true);
				}
			}
			try {
				session.createDirectTcpipChannel(null, new SshdSocketAddress("127.0.0.1", _port)).open().verify(TIMEOUT);
				fail("Connections are not forwarded.");
			} catch (IOException ex) {
				// Expected.
			}
			try {
				session.startRemotePortForwarding(new SshdSocketAddress("127.0.0.1", 0),
					new SshdSocketAddress("127.0.0.1", _port));
				fail("Connections are not forwarded.");
			} catch (IOException ex) {
				// Expected.
			}
		}
		assertEquals(2, documents());
	}

	/** The server is the same after a restart, whichever of its keys a device looks at. */
	public void testKeysOfTheServer() throws Exception {
		start();
		Map<String, String> keys = serverKeys();
		assertEquals(Set.of("rsa", "ecdsa", "ed25519"), keys.keySet());
		assertTrue(keys.get("rsa"), keys.get("rsa").startsWith("ssh-rsa AAAA"));
		stop();
		Files.write(_directory.resolve("incoming/left-by-a-crash"), new byte[10]);

		start();
		assertEquals(keys, serverKeys());
		assertEquals(Set.of(), incoming());
		assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(_directory)));
		for (String type : keys.keySet()) {
			assertEquals("rw-------", PosixFilePermissions
				.toString(Files.getPosixFilePermissions(_directory.resolve("ssh_host_" + type + "_key"))));
		}
		String password = createWithPassword(HALL);
		for (Map.Entry<String, List<String>> type : Map.of("rsa", List.of("rsa-sha2-512"), "ecdsa",
			List.of("ecdsa-sha2-nistp256"), "ed25519", List.of("ssh-ed25519")).entrySet()) {
			List<String> seen = new ArrayList<>();
			try (SshClient client = SshClient.setUpDefaultClient()) {
				client.setSignatureFactoriesNames(type.getValue());
				client.setServerKeyVerifier((session, address, key) -> seen.add(PublicKeyEntry.toString(key)));
				client.start();
				try (ClientSession session = connect(client, HALL)) {
					session.addPasswordIdentity(password);
					session.auth().verify(TIMEOUT);
				}
			}
			assertEquals(List.of(keys.get(type.getKey())), seen);
		}
	}

	/** The name of a downloaded key tells which server it belongs to. */
	public void testNamesOfDownloadedKeys() throws Exception {
		start();
		assertEquals(Set.of("scriniarius-rsa.pub", "scriniarius-ecdsa.pub", "scriniarius-ed25519.pub"),
			namesOfKeys(null));
		assertEquals(Set.of("scriniarius-archive.example.org-rsa.pub", "scriniarius-archive.example.org-ecdsa.pub",
			"scriniarius-archive.example.org-ed25519.pub"), namesOfKeys("https://archive.example.org:8443"));
		assertEquals(Set.of("scriniarius-fd00--1-rsa.pub", "scriniarius-fd00--1-ecdsa.pub",
			"scriniarius-fd00--1-ed25519.pub"), namesOfKeys("http://[fd00::1]:8080"));
	}

	/** The names of the keys if the application has the given address. */
	private static Set<String> namesOfKeys(String address) {
		String variable = AliasManager.implicitEnvironmentName(AliasManager.HOST);
		String before = System.getProperty(variable);
		try {
			if (address != null) {
				System.setProperty(variable, address);
			}
			AliasManager.getInstance().reload();
			Map<?, ?> keys = (Map<?, ?>) ((Map<?, ?>) eval(FilingFixture.root(), "sftpConnection()")).get("keys");
			return keys.values().stream().map(key -> ((BinaryData) key).getName()).collect(Collectors.toSet());
		} finally {
			if (before == null) {
				System.clearProperty(variable);
			} else {
				System.setProperty(variable, before);
			}
			AliasManager.getInstance().reload();
		}
	}

	/** A key that cannot be read is not replaced behind the back of the administrator. */
	public void testBrokenKeyIsNotReplaced() throws Exception {
		start();
		Map<String, String> keys = serverKeys();
		stop();
		Path file = _directory.resolve("ssh_host_ecdsa_key");
		byte[] content = Files.readAllBytes(file);
		byte[] broken = Arrays.copyOf(content, content.length / 2);
		Files.write(file, broken);
		try {
			start();
			assertTrue(Arrays.equals(broken, Files.readAllBytes(file)));
			assertEquals(Set.of("rsa", "ed25519"), serverKeys().keySet());
			assertLogged(1, "cannot be read and is not offered");
			signIn(HALL, createWithPassword(HALL)).close();
			stop();
		} finally {
			Files.write(file, content);
		}
		start();
		assertEquals(keys, serverKeys());
	}

	/**
	 * Who is no administrator sees no access, not even of an own area, and neither makes nor changes one,
	 * also through the assistant; nobody sees a key or a hash.
	 */
	public void testAccessRights() throws Exception {
		start();
		String password = createWithPassword(HALL);
		KeyPair key = KeyUtils.generateKeyPair("ecdsa-sha2-nistp256", 256);
		String publicKey = PublicKeyEntry.toString(key.getPublic());
		createWithKey("with-key", publicKey);
		assertEquals(2, accesses());
		assertEquals(Integer.valueOf(0), size(_anna));
		assertEquals(Integer.valueOf(0), size(_ben));
		assertEquals(Set.of("Password", "PublicKey"), Set.copyOf((List<?>) eval(FilingFixture.root(),
			"all(`sftp:Access`).map(a -> $a.get(`sftp:Access#signIn`).get(`tl.model:TLNamedPart#name`))")));

		TLObject access = (TLObject) ((List<?>) eval(FilingFixture.root(), "all(`sftp:Access`)")).get(0);
		String administrator = "Only an administrator may set up scan accesses.";
		String tools = "[aiCallTool('model-instances.listInstances', {'moduleName': 'sftp', 'typeName': 'Access', 'attributes': ['name']}),"
			+ " aiCallTool('model-query.query', {'expression': 'all(`sftp:Access`).map(a -> $a.get(`sftp:Access#name`))'})]";
		List<?> all = (List<?>) eval(FilingFixture.root(), tools);
		for (Object answer : all) {
			assertTrue("An administrator is shown the accesses: " + answer, answer.toString().contains(HALL));
		}
		for (Person user : List.of(_anna, _ben)) {
			assertRefused(administrator, () -> FilingFixture.change(user, "access -> sftpDeleteAccess($access)", access));
			assertRefused(administrator, () -> FilingFixture.change(user, "area -> sftpCreatePasswordAccess('x', $area)", _home));
			assertRefused(administrator,
				() -> FilingFixture.change(user, "area -> key -> sftpCreateKeyAccess('x', $key, $area)", _home, publicKey));
			assertRefused(() -> FilingFixture.change(user, "area -> new(`sftp:Access`)..set(`sftp:Access#name`, 'x')"
				+ "..set(`sftp:Access#target`, $area)..set(`sftp:Access#createdAt`, now())", _home));
			assertRefused(() -> FilingFixture.change(user, "access -> area -> $access.set(`sftp:Access#target`, $area)", access,
				FilingFixture.area()));
			assertRefused(() -> FilingFixture.change(user, "access -> $access.delete()", access));
			// With the rights of a run of the assistant for this user.
			String shown = String.valueOf(eval(user, tools));
			assertContains("\"totalCount\":0", shown);
			assertFalse(shown, shown.contains(HALL) || shown.contains("with-key"));
		}
		assertRefused("This is not an SFTP access.",
			() -> FilingFixture.change(FilingFixture.root(), "area -> sftpDeleteAccess($area)", _home));
		assertEquals(2, accesses());

		// The scripts are what the assistant and a client of the MCP endpoint reach the data with.
		String hash = SecretTokens.hash(password);
		String keyData = publicKey.split(" ")[1];
		for (String attribute : List.of("passwordHash", "publicKey")) {
			String values = "all(`sftp:Access`).map(a -> $a.get(`sftp:Access#" + attribute + "`)).filter(v -> $v != null)";
			List<?> secrets = (List<?>) eval(FilingFixture.root(), values);
			assertEquals(1, secrets.size());
			assertTrue(secrets.get(0) instanceof Secret);
			for (String script : List.of(values + ".map(v -> toString($v))", values + ".map(v -> $v.label())",
				values + ".map(v -> '' + $v)", "[" + values + "].toString()")) {
				String text = String.valueOf(eval(FilingFixture.root(), script));
				assertFalse(text, text.contains(hash) || text.contains(keyData));
			}
		}
		for (String answer : toolAnswers()) {
			assertFalse(answer, answer.contains(hash) || answer.contains(keyData));
		}
		FilingFixture.awaitIndex();
		assertFalse("The search finds a name.", searchPhrase(_anna.getName()).isEmpty());
		for (String term : List.of(hash, keyData, HALL)) {
			assertEquals("Not in the search: " + term, List.of(), searchPhrase(term));
		}
	}

	/**
	 * What the search finds for exactly this text. Without the quotes, it would look for the parts between
	 * the "+" and "/" of a key as well, and a part of one letter is the start of many words.
	 */
	private static List<?> searchPhrase(String text) {
		return (List<?>) FilingFixture.eval(FilingFixture.root(), "query -> searchIndex($query)", '"' + text + '"');
	}

	/** The keys users paste: both formats, with a comment or headers, and what is no such key. */
	public void testPastedKeys() throws Exception {
		start();
		KeyPair rsa = KeyUtils.generateKeyPair("ssh-rsa", 2048);
		String line = PublicKeyEntry.toString(rsa.getPublic());
		String data = line.split(" ")[1];
		createWithKey(HALL, "---- BEGIN SSH2 PUBLIC KEY ----\r\nSubject: scanner\r\nComment: \"2048-bit RSA, \\\r\n"
			+ "of the scanner\"\r\n" + data.replaceAll("(.{70})", "$1\r\n") + "\r\n---- END SSH2 PUBLIC KEY ----\r\n");
		signIn(HALL, rsa).close();

		String shortKey = PublicKeyEntry.toString(KeyUtils.generateKeyPair("ssh-rsa", 1024).getPublic());
		assertRefusedKey("The RSA key has 1,024 bits, at least 2,048 are needed.", shortKey);
		assertRefusedKey("This is not a public key", "not a key");
		assertRefusedKey("This is not a public key", line.substring(0, 60));
		assertRefusedKey("This is not a public key", line + "\n" + line);
		assertRefusedKey("Paste the public key", "  ");
		assertRefusedKey("This is a private key.", "-----BEGIN OPENSSH PRIVATE KEY-----\nabc");
		assertRefusedKey("Keys of the type \"ssh-dss\" are not accepted",
			"ssh-dss " + Base64.getEncoder().encodeToString("\0\0\0\7ssh-dss".getBytes(StandardCharsets.US_ASCII)));
		assertEquals(1, accesses());
	}

	/** Without a port, with a wrong one and with one that is in use, the application runs without the server. */
	public void testOffWithoutPort() throws Exception {
		_port = freePort();
		for (String port : List.of("", " ", "abc", "0", "70000")) {
			startService(port);
			assertEquals(port, Boolean.FALSE, eval(_anna, "sftpEnabled()"));
			assertClosed(_port);
			assertRefused(() -> createWithPassword(HALL));
			stop();
		}
		assertLogged(3, "its port is not valid");
		try (ServerSocket socket = new ServerSocket(0)) {
			startService(String.valueOf(socket.getLocalPort()));
			assertEquals(Boolean.FALSE, eval(_anna, "sftpEnabled()"));
			assertLogged(1, "cannot be opened");
			assertEquals(Set.of(), serverThreads());
		}
	}

	/** The next application in the same process finds nothing of this one. */
	public void testNothingIsLeftBehind() throws Exception {
		closeClient();
		List<?> providers = List.of(Security.getProviders());
		Set<Thread> threads = Thread.getAllStackTraces().keySet();
		start();
		String password = createWithPassword(HALL);
		ClientSession session = signIn(HALL, password);
		SftpClient sftp = sftp(session);
		put(sftp, "/scan.pdf", FilingFixture.pdf("Before the end"));
		sftp.write(sftp.open("/open.pdf", OpenMode.Write, OpenMode.Create), 0, new byte[10]);
		assertFalse(serverThreads().isEmpty());

		stop();
		assertTrue(session.waitFor(EnumSet.of(ClientSession.ClientSessionEvent.CLOSED), TIMEOUT)
			.contains(ClientSession.ClientSessionEvent.CLOSED));
		closeClient();
		// The reading of the document is no part of the server.
		await("No thread is left.", () -> Thread.getAllStackTraces().keySet().stream()
			.allMatch(thread -> threads.contains(thread) || thread.getName().equals("webdav-process")));
		assertClosed(_port);
		assertEquals(providers, List.of(Security.getProviders()));
		assertNull("Another part of the application registered it, so nothing is proven.", Security.getProvider("BC"));
		assertEquals(Set.of(), incoming());
		assertEquals(1, documents());
	}

	/** Connections nobody signs in to are limited, and do not get in the way of those signed in. */
	public void testManyConnections() throws Exception {
		start();
		String password = createWithPassword(HALL);
		List<Socket> sockets = new ArrayList<>();
		try (ClientSession session = signIn(HALL, password); SftpClient sftp = sftp(session)) {
			for (int n = 0; n < 25; n++) {
				sockets.add(new Socket(InetAddress.getLoopbackAddress(), _port));
			}
			await("The surplus ones are closed.", () -> logged("wait for a sign-in") == 5);
			put(sftp, "/scan.pdf", FilingFixture.pdf("Meanwhile"));
			assertEquals(1, documents());
		} finally {
			for (Socket socket : sockets) {
				socket.close();
			}
		}
		await("There is room again.", () -> {
			try {
				signIn(HALL, password).close();
				return true;
			} catch (IOException ex) {
				return false;
			}
		});
	}

	/** The page and its dialogs are consistent with the model and the functions. */
	public void testViews() throws Exception {
		start();
		for (String view : List.of("admin/admin", "scan/sftp-accesses", "scan/create-sftp-access", "scan/sftp-access-password",
			"scan/scanners")) {
			assertNotNull(ViewLoader.loadView(ViewLoader.VIEW_BASE_PATH + view + ".view.xml"));
		}
		Map<?, ?> connection = (Map<?, ?>) eval(FilingFixture.root(), "sftpConnection()");
		assertEquals(_port, ((Number) connection.get("port")).intValue());
		// The name of the server comes from the request of a browser, of which there is none here.
		assertEquals(Set.of("host", "port", "keys"), connection.keySet());
	}

	// ---------------------------------------------------------------------------------------------

	/** The answers of the tools of the assistant that read objects, for the administrator. */
	private static List<String> toolAnswers() {
		return TLContextManager.inPersonContext(FilingFixture.root(), () -> {
			List<String> attributes = List.of("name", "publicKey", "passwordHash");
			String listed = new InstanceBrowserTool().listInstances("sftp", "Access", attributes, null, null, ToolContext.EMPTY);
			assertContains(HALL, listed);
			List<String> result = new ArrayList<>(List.of(listed));
			for (String attribute : attributes) {
				String answer = new QueryTool()
					.query("all(`sftp:Access`).map(a -> $a.get(`sftp:Access#" + attribute + "`))", ToolContext.EMPTY);
				assertFalse(answer, answer.startsWith("Error"));
				result.add(answer);
			}
			return result;
		});
	}

	private static void setAccountPassword(Person account, String password) {
		HistoryUtils.updateSessionRevision();
		TLContextManager.inPersonContext(FilingFixture.root(), () -> {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				account.getAuthenticationDevice().setPassword(account, password.toCharArray());
				tx.commit();
			}
		});
	}

	private interface Action {
		void run() throws Exception;
	}

	private static void assertFailure(int status, String message, Action action) throws Exception {
		try {
			action.run();
		} catch (SftpException ex) {
			assertEquals(ex.getMessage(), status, ex.getStatus());
			assertContains(message, ex.getMessage());
			return;
		}
		fail("Expected: " + message);
	}

	private static void assertRefused(Runnable action) {
		try {
			action.run();
		} catch (RuntimeException ex) {
			// Expected.
			return;
		}
		fail("Not refused.");
	}

	private static void assertRefused(String message, Runnable action) {
		try {
			action.run();
		} catch (TopLogicException ex) {
			assertContains(message, Resources.getSystemInstance().getString(ex.getErrorKey()));
			return;
		}
		fail("Not refused: " + message);
	}

	private void assertRefusedKey(String message, String key) {
		assertRefused(message, () -> createWithKey(OFFICE, key));
	}

	/** Waits until an access was used, which is recorded by another thread. A change meanwhile could be refused. */
	private static void awaitUseRecorded() throws InterruptedException {
		await("The use is recorded.", () -> Boolean.FALSE.equals(eval(FilingFixture.root(),
			"all(`sftp:Access`).filter(a -> $a.get(`sftp:Access#lastUsed`) != null).isEmpty()")));
	}

	/** Creates an access for the area of Anna. */
	private String createWithPassword(String name) {
		return createWithPassword(name, _home);
	}

	private static String createWithPassword(String name, TLObject area) {
		HistoryUtils.updateSessionRevision();
		return (String) FilingFixture.change(FilingFixture.root(), "name -> area -> sftpCreatePasswordAccess($name, $area)", name, area);
	}

	/** Creates an access for the area of Anna. */
	private void createWithKey(String name, String key) {
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "name -> key -> area -> sftpCreateKeyAccess($name, $key, $area)", name, key, _home);
	}

	private static void deleteAccess(String name) {
		change(FilingFixture.root(),
			"sftpDeleteAccess(all(`sftp:Access`).filter(a -> $a.get(`sftp:Access#name`) == '" + name + "').singleElement())");
	}

	/** Sends one file in a connection of its own. */
	private void send(String login, String password, byte[] content) throws IOException {
		try (ClientSession session = signIn(login, password); SftpClient sftp = sftp(session)) {
			put(sftp, "/scan.pdf", content);
		}
	}

	private static int accesses() {
		return ((Number) eval(FilingFixture.root(), "all(`sftp:Access`).size()")).intValue();
	}

	private static Integer size(Person user) {
		return Integer.valueOf(((Number) eval(user, "all(`sftp:Access`).size()")).intValue());
	}

	private static Map<String, String> serverKeys() {
		Map<?, ?> keys = (Map<?, ?>) ((Map<?, ?>) eval(FilingFixture.root(), "sftpConnection()")).get("keys");
		return keys.entrySet().stream().collect(Collectors.toMap(entry -> (String) entry.getKey(), entry -> {
			try {
				return new String(((BinaryData) entry.getValue()).getStream().readAllBytes(), StandardCharsets.US_ASCII)
					.strip();
			} catch (IOException ex) {
				throw new AssertionError(ex);
			}
		}));
	}

	private void start() throws Exception {
		_port = freePort();
		startService(String.valueOf(_port));
		assertEquals(Boolean.TRUE, eval(_anna, "sftpEnabled()"));
	}

	private static void startService(String port) throws Exception {
		configure(sftpConfig(), SftpInboxService.Config.PORT, port);
		configure(sftpConfig(), SftpInboxService.Config.DIRECTORY, _directory.toString());
		// As an application starts its services: only then the port is opened.
		ModuleUtil.INSTANCE.startApplicationServices(List.of(SftpInboxService.Module.INSTANCE));
	}

	private static void stop() {
		ModuleUtil.INSTANCE.setApplicationServices(null);
		if (SftpInboxService.Module.INSTANCE.isActive()) {
			ModuleUtil.INSTANCE.shutDown(SftpInboxService.Module.INSTANCE);
		}
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
	}

	private static void assertClosed(int port) {
		try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
			fail("The port is open.");
		} catch (IOException ex) {
			// Expected.
		}
	}

	private static Set<String> serverThreads() {
		return Thread.getAllStackTraces().keySet().stream().filter(Thread::isAlive).map(Thread::getName)
			.filter(name -> name.matches("(?i).*(SshServer|sftp|kex-).*")).collect(Collectors.toSet());
	}

	private static SshClient client() {
		if (_client == null) {
			_client = SshClient.setUpDefaultClient();
			_client.setServerKeyVerifier((session, address, key) -> true);
			_client.start();
		}
		return _client;
	}

	private static void closeClient() {
		if (_client != null) {
			_client.stop();
			_client = null;
		}
	}

	private ClientSession connect(String login) throws IOException {
		return connect(client(), login);
	}

	private ClientSession connect(SshClient client, String login) throws IOException {
		return client.connect(login, "127.0.0.1", _port).verify(TIMEOUT).getSession();
	}

	private AuthFuture attempt(List<ClientSession> sessions, String login, String password, KeyPair key)
			throws IOException {
		ClientSession session = connect(login);
		sessions.add(session);
		if (password != null) {
			session.addPasswordIdentity(password);
		}
		if (key != null) {
			session.addPublicKeyIdentity(key);
		}
		return session.auth();
	}

	private ClientSession signIn(String login, String password) throws IOException {
		ClientSession session = connect(login);
		session.addPasswordIdentity(password);
		session.auth().verify(TIMEOUT);
		return session;
	}

	private ClientSession signIn(String login, KeyPair key) throws IOException {
		ClientSession session = connect(login);
		session.addPublicKeyIdentity(key);
		session.auth().verify(TIMEOUT);
		return session;
	}

	private static SftpClient sftp(ClientSession session) throws IOException {
		return SftpClientFactory.instance().createSftpClient(session);
	}

	/** Sends a file as a device does: with the closing, whose answer must be a success. */
	private static void put(SftpClient sftp, String path, byte[] content) throws IOException {
		CloseableHandle file = sftp.open(path, OpenMode.Write, OpenMode.Create, OpenMode.Truncate);
		for (int from = 0; from < content.length; from += 1000) {
			sftp.write(file, from, content, from, Math.min(1000, content.length - from));
		}
		file.close();
	}

	private static List<String> list(SftpClient sftp, String folder) throws IOException {
		return StreamSupport.stream(sftp.readDir(folder).spliterator(), false).map(SftpClient.DirEntry::getFilename)
			.toList();
	}

	private static Set<String> incoming() {
		try (Stream<Path> files = Files.list(_directory.resolve("incoming"))) {
			return files.map(file -> file.getFileName().toString()).collect(Collectors.toSet());
		} catch (IOException ex) {
			throw new AssertionError(ex);
		}
	}

	private static long millisSince(long nanos) {
		return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - nanos);
	}

	private static ConfigurationItem sftpConfig() throws Exception {
		return ApplicationConfig.getInstance().getServiceConfiguration(SftpInboxService.class);
	}

	private static ConfigurationItem webDavConfig() throws Exception {
		return ApplicationConfig.getInstance().getServiceConfiguration(WebDavService.class);
	}

	private static void configure(ConfigurationItem config, String property, Object value) {
		config.update(config.descriptor().getProperty(property), value);
	}

	/** Evaluates in the current state: the documents are changed by other threads. */
	private static Object eval(Person account, String script) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(account, script);
	}

	private static Object change(Person account, String script) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.change(account, script);
	}

	private static int documents() {
		return ((Number) eval(FilingFixture.root(), "all(`scriniarius:Document`).size()")).intValue();
	}

	private void assertLogged(int count, String text) {
		assertEquals("Entries with '" + text + "': " + LogEntry.joinMessages(_log.getLogEntries(), "\n"), count,
			logged(text));
	}

	private int logged(String text) {
		return (int) List.copyOf(_log.getLogEntries()).stream().filter(entry -> entry.getMessage().contains(text)).count();
	}

	private void assertNoProblem() {
		List<LogEntry> problems = _log.getLogEntries().stream().filter(entry -> entry.getPriority() != Level.INFO).toList();
		assertTrue(LogEntry.joinMessages(problems, "\n"), problems.isEmpty());
	}

	private static void await(String message, BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + TIMEOUT.toMillis();
		while (!condition.getAsBoolean()) {
			assertTrue(message, System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	/** The services of the filing, and the file access. */
	public static Test suite() {
		return new junit.extensions.TestSetup(FilingFixture.readingSuite(TestSftpInbox.class, WebDavService.Module.INSTANCE,
			MaintenanceWindowManager.Module.INSTANCE)) {
			@Override
			protected void tearDown() {
				closeClient();
				if (_directory != null) {
					FileUtilities.deleteR(_directory.toFile());
					_directory = null;
				}
			}
		};
	}
}
