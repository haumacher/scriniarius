/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import junit.framework.Test;

import test.com.top_logic.basic.AssertProtocol;
import test.com.top_logic.basic.BasicTestCase;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;

import jakarta.activation.DataHandler;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;

import com.top_logic.ai.core.agent.ToolContext;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.core.tools.model.InstanceBrowserTool;
import com.top_logic.ai.core.tools.script.QueryTool;
import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.base.security.util.CryptSupport;
import com.top_logic.base.security.util.Password;
import com.top_logic.basic.Logger.LogEntry;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.credential.SecretPhase;
import com.top_logic.basic.credential.SecretStoreService;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.ConnectionPoolRegistry;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.tools.CollectingLogListener;
import com.top_logic.basic.util.ResKey;
import com.top_logic.dob.MetaObject;
import com.top_logic.dob.sql.DBTableMetaObject;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBaseFactory;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.db2.DBKnowledgeBase;
import com.top_logic.knowledge.service.db2.HistoryCleanup;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.mail.ImapProxy;
import de.haumacher.scriniarius.mail.MailboxAccess;
import de.haumacher.scriniarius.mail.MailboxService;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Test for {@link MailboxService}, with a mail server on this machine.
 */
@SuppressWarnings("javadoc")
public class TestMailboxes extends BasicTestCase {

	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	private static final String LOGIN = "anna@example.com";

	/** No part of it is anywhere else. */
	private static final String PASSWORD = "Zq7-geheim-Straße-xK93";

	private static final String KEY = "scriniarius_mail_key";

	private static final String FOLDER = "INBOX.Rechnungen für März";

	private static final String PROCESSED = FOLDER + ".Processed";

	private static final String NOT_TAKEN = FOLDER + ".Not taken";

	private static final byte[] PNG = Base64.getDecoder().decode(
		"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

	private static Path _directory;

	private GreenMail _server;

	private int _port;

	private Store _store;

	private Person _anna;

	private Person _ben;

	/** The area of Anna, whose documents Ben does not see. */
	private TLObject _home;

	private CollectingLogListener _log;

	private SSLContext _defaultTls;

	private HistoryCleanup _cleanup;

	private final List<ImapProxy> _proxies = new ArrayList<>();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_defaultTls = SSLContext.getDefault();
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}"
			: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		_anna = FilingFixture.account("mail-test-anna");
		_ben = FilingFixture.account("mail-test-ben");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		assertEquals("The mailboxes are deleted with their areas.", 0, size("mailbox:Mailbox"));
		_cleanup = createCleanup();
		_home = FilingFixture.area("Home", _anna);

		_server = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAP));
		_server.start();
		_server.setUser(LOGIN, LOGIN, PASSWORD);
		_port = _server.getImap().getPort();
		_store = Session.getInstance(new Properties()).getStore("imap");
		_store.connect("127.0.0.1", _port, LOGIN, PASSWORD);
		assertTrue(folder(FOLDER).create(Folder.HOLDS_MESSAGES | Folder.HOLDS_FOLDERS));

		_log = new CollectingLogListener(Set.of(Level.INFO, Level.WARN, Level.ERROR, Level.FATAL), true);
		configure(MailboxService.Config.CONNECT_TIMEOUT, Long.valueOf(5_000));
		configure(MailboxService.Config.READ_TIMEOUT, Long.valueOf(10_000));
		startService();
	}

	@Override
	protected void tearDown() throws Exception {
		stopService();
		SSLContext.setDefault(_defaultTls);
		_log.deactivate();
		FilingFixture.awaitRead();
		for (String property : List.of(MailboxService.Config.CONNECT_TIMEOUT, MailboxService.Config.READ_TIMEOUT,
			MailboxService.Config.MAX_MAIL_SIZE)) {
			config().reset(config().descriptor().getProperty(property));
		}
		for (ImapProxy proxy : _proxies) {
			proxy.close();
		}
		_store.close();
		_server.stop();
		super.tearDown();
	}

	/**
	 * The attachments become documents of the area, and each mail goes to the one or the other subfolder.
	 * Nothing else in the mailbox changes.
	 */
	public void testAttachmentsBecomeDocuments() throws Exception {
		append("INBOX", mail("Stays unread", pdf("Elsewhere", "elsewhere.pdf")));
		append(FOLDER, mail("One", pdf("One", "Rechnung für Müller.pdf")));
		append(FOLDER, mail("Two", pdf("Two a", "two-a.pdf"), file("image/png", PNG, "two-b.png")));
		append(FOLDER, mail("None"));
		append(FOLDER, mail("A program", file("application/pdf", "MZ no pdf".getBytes(StandardCharsets.US_ASCII), "bill.pdf")));
		append(FOLDER, mail("Logo", html("<img src=\"cid:logo\">"), logo("logo")));
		append(FOLDER, mail("Logo and bill", html("<img src=\"cid:logo\">"), logo("logo"), inline(pdf("Inline", "inline.pdf"))));
		append(FOLDER, mail("One again", pdf("One", "the same.pdf")));
		MimeBodyPart attached = new MimeBodyPart();
		attached.setContent(mail("Inner", pdf("Inner", "inner.pdf")), "message/rfc822");
		append(FOLDER, mail("Forwarded", attached));
		append(FOLDER, mail("Without a name", pdf("Nameless", null)));

		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);

		assertNull(problem(mailbox));
		assertEquals(Set.of("Rechnung für Müller.pdf", "two-a.pdf", "two-b.png", "inline.pdf", "inner.pdf", "Attachment.pdf"),
			new TreeSet<>((List<?>) eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())")));
		assertEquals("The same file is taken once.", 6, documents());
		assertEquals("In the area, in no dossier, added by nobody.", Boolean.TRUE, eval(FilingFixture.root(),
			"all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`) != 'Home' "
				+ "or !$d.get(`scriniarius:Document#dossiers`).isEmpty() or $d.get(`scriniarius:Document#owner`) != null).isEmpty()"));
		assertEquals(List.of(), eval(_ben, "all(`scriniarius:Document`)"));

		assertEquals(List.of(), subjects(FOLDER));
		assertEquals(List.of("One", "Two", "Logo and bill", "One again", "Forwarded", "Without a name"), subjects(PROCESSED));
		assertEquals(List.of("None", "A program", "Logo"), subjects(NOT_TAKEN));
		assertEquals(List.of("Stays unread"), subjects("INBOX"));
		assertEquals("Nothing is marked as read.", 10, unread(PROCESSED) + unread(NOT_TAKEN) + unread("INBOX"));

		FilingFixture.awaitRead();
		assertEquals("The documents are read.", List.of(), eval(_anna, "all(`scriniarius:Document`)"
			// The model of the test reads no pictures.
			+ ".filter(d -> $d.get(`scriniarius:Document#file`).label() != 'two-b.png')"
			+ ".filter(d -> $d.get(`scriniarius:Document#name`) != 'Read by the model').map(d -> $d.get(`scriniarius:Document#filingMessage`))"));

		// Moved back, a mail is tried again.
		change(FilingFixture.root(), "all(`scriniarius:Document`).delete()");
		move("One", PROCESSED, FOLDER);
		check(mailbox);
		assertEquals(1, documents());
		assertEquals(List.of(), subjects(FOLDER));

		for (String text : List.of("Müller", "two-a", "Forwarded", "Logo", "sender@example.org", PASSWORD, LOGIN)) {
			assertLogged(0, text);
		}
	}

	/** A statement of a bank that comes this way is read by its parser. */
	public void testStatement() throws Exception {
		append(FOLDER, mail("Statement", file("application/pdf", BankSamples.someStatement(), "statement.pdf")));
		awaitChecked(create("Statements", _port, FOLDER, _home));
		BankSamples.assertStatementRead();
	}

	/** Two folders of one mailbox go to two areas, and only the members see the documents. */
	public void testTwoFolders() throws Exception {
		String second = "Firma";
		assertTrue(folder(second).create(Folder.HOLDS_MESSAGES | Folder.HOLDS_FOLDERS));
		TLObject company = FilingFixture.area("Company", _ben);
		append(FOLDER, mail("Home", pdf("Home", "home.pdf")));
		append(second, mail("Company", pdf("Company", "company.pdf")));
		TLObject first = create("Home", _port, FOLDER, _home);
		TLObject other = store(settings("Company", _port, second, company), Locale.GERMAN);
		awaitChecked(first);
		awaitChecked(other);
		String names = "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())";
		assertEquals(List.of("home.pdf"), eval(_anna, names));
		assertEquals(List.of("company.pdf"), eval(_ben, names));
		assertEquals("In the language of who has created the entry.", List.of("Company"), subjects(second + ".Verarbeitet"));
		assertTrue(folder(second + ".Nicht übernommen").exists());

		// The same folder twice, or the subfolder of another entry, would take mails from each other.
		assertRefused("The mailbox \"Home\" already takes the mails of this folder.", () -> create("Again", _port, FOLDER, company));
		assertRefused("The mailbox \"Home\" uses one of these folders", () -> create("Again", _port, PROCESSED, company));
		TLObject settings = edit(other);
		set(settings, "folder", FOLDER);
		assertRefused("The mailbox \"Home\" already takes the mails of this folder.", () -> store(settings));
		assertEquals(2, size("mailbox:Mailbox"));

		// Another target, from now on.
		TLObject toHome = edit(other);
		set(toHome, "target", _home);
		store(toHome);
		append(second, mail("Company 2", pdf("Company 2", "company 2.pdf")));
		check(other);
		assertEquals(List.of("company.pdf"), eval(_ben, names));

		// An area takes its mailboxes along, and the mails stay.
		change(FilingFixture.root(), "all(`scriniarius:Document`).delete()");
		append(FOLDER, mail("Late", pdf("Late", "late.pdf")));
		change(FilingFixture.root(), "all(`scriniarius:Area`).filter(a -> $a.get(`scriniarius:Area#name`) == 'Home').delete()");
		assertEquals(0, size("mailbox:Mailbox"));
		cleanup();
		assertEquals("The passwords are gone, too.", 0, rows("MAILBOX_PASSWORD"));
		// Once another one is checked, the service has looked for all of them.
		awaitChecked(create("Inbox", _port, "INBOX", company));
		assertEquals(List.of("Late"), subjects(FOLDER));
		assertEquals(0, documents());
	}

	/** While the application is maintained, the mails stay in the mailbox. They are taken after the restart at the end. */
	public void testMaintenance() throws Exception {
		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);
		Object id = eval("m -> objectId($m)", mailbox);
		MaintenanceWindowManager.getInstance().enterMaintenanceWindow();
		try {
			append(FOLDER, mail("Waits", pdf("Waits", "waits.pdf")));
			eval("m -> mailboxCheck($m)", mailbox);
			ModuleUtil.INSTANCE.restart(KnowledgeBaseFactory.Module.INSTANCE);
			assertEquals(List.of("Waits"), subjects(FOLDER));
			assertEquals(0, documents());
		} finally {
			MaintenanceWindowManager.getInstance().leaveMaintenanceWindow();
		}
		await("The mail is taken.", () -> documents() == 1);
		TLObject restarted = (TLObject) eval("id -> all(`mailbox:Mailbox`).filter(m -> objectId($m) == $id).singleElement()", id);
		awaitChecked(restarted);
		assertNull(problem(restarted));
		assertEquals(List.of("Waits"), subjects(PROCESSED));
	}

	/** A check that takes long gives way to one with the new settings at once. */
	public void testChangeWhileChecking() throws Exception {
		append(FOLDER, mail("Waits", pdf("Waits", "waits.pdf")));
		ImapProxy proxy = proxy().silent(true);
		TLObject mailbox = create("Bills", proxy.getPort(), FOLDER, _home);
		await("It waits for the server.", () -> Boolean.TRUE.equals(eval("m -> mailboxIsChecked($m)", mailbox)));
		long start = System.currentTimeMillis();
		changeServer(mailbox, "127.0.0.1", _port);
		long duration = System.currentTimeMillis() - start;
		assertNull(problem(mailbox));
		assertEquals(1, documents());
		assertTrue("Not only at the next regular look: " + duration, duration < 3_000);
	}

	/** An office file is taken as when it is uploaded: it is the original, and the area knows it by that. */
	public void testOfficeFiles() throws Exception {
		if (!OfficeSamples.libreOffice("TestMailboxes.testOfficeFiles")) {
			return;
		}
		byte[] letter = OfficeSamples.file("docx", "Zebra");
		append(FOLDER, mail("Letter", file("application/octet-stream", letter, "Angebot für Müller.docx"),
			file("text/plain", OfficeSamples.bytes("Some notes"), "notes.txt")));
		append(FOLDER, mail("Again", file("application/pdf", letter, "copy.docx")));
		append(FOLDER, mail("Others", file("application/zip", OfficeSamples.zipOf("a.txt", "x"), "a.zip"),
			file("application/octet-stream", OfficeSamples.zipOf("a.txt", "x"), "no letter")));
		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);
		FilingFixture.awaitRead();

		assertNull(problem(mailbox));
		assertEquals(List.of("Letter", "Again"), subjects(PROCESSED));
		assertEquals(List.of("Others"), subjects(NOT_TAKEN));
		String names = "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#%s`).label())";
		assertEquals(Set.of("Angebot für Müller.docx", "notes.txt"), new TreeSet<>((List<?>) eval(_anna, names.formatted("original"))));
		assertEquals(Set.of("Angebot für Müller.pdf", "notes.pdf"), new TreeSet<>((List<?>) eval(_anna, names.formatted("file"))));
	}

	/** An XRechnung attached to a mail becomes a document, another XML file does not. */
	public void testElectronicInvoice() throws Exception {
		append(FOLDER, mail("Bill", file("text/xml", InvoiceSamples.content(InvoiceSamples.UBL), "bill.xml")));
		append(FOLDER, mail("Other", file("text/xml", "<note/>".getBytes(StandardCharsets.UTF_8), "note.xml")));
		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);
		FilingFixture.awaitRead();

		assertNull(problem(mailbox));
		assertEquals(List.of("Bill"), subjects(PROCESSED));
		assertEquals(List.of("Other"), subjects(NOT_TAKEN));
		assertEquals(List.of("bill.xml"), eval(_anna,
			"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#original`).label()).toList()"));
	}

	/**
	 * Only attachments of the chosen kinds are taken, by default all but other files. A mail without any goes to the
	 * ones not taken, and the pictures of the text never become documents.
	 */
	public void testFileKinds() throws Exception {
		byte[] appointment = "BEGIN:VCALENDAR".getBytes(StandardCharsets.US_ASCII);
		Object byDefault = kinds("PDF", "Picture", "Office");
		assertEquals("The dialog suggests it.", byDefault, new HashSet<>((Collection<?>) settings("Bills", _port, FOLDER, _home).tValueByName("fileKinds")));
		append(FOLDER, mail("Appointment", file("text/calendar", appointment, "2026-12-24 party.ics")));
		append(FOLDER, mail("Both", file("text/calendar", appointment, "other.ics"), pdf("Bill", "2026-12-24 Bill.pdf")));
		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);

		assertNull(problem(mailbox));
		assertEquals(byDefault, kinds(mailbox));
		assertEquals(List.of("Appointment"), subjects(NOT_TAKEN));
		assertEquals(List.of("Both"), subjects(PROCESSED));
		assertEquals(List.of("2026-12-24 Bill.pdf"), eval(_anna, FILES));
		FilingFixture.awaitRead();
		String dates = "all(`scriniarius:Document`).map(d -> dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`)))";
		assertEquals(List.of("2026-12-24"), eval(_anna, dates));
		change(FilingFixture.root(), "all(`scriniarius:Document`).delete()");

		// A mailbox of an earlier version says nothing.
		change(FilingFixture.root(), "all(`mailbox:Mailbox`).foreach(m -> $m.set(`mailbox:Mailbox#fileKinds`, []))");
		assertEquals(byDefault, kinds(mailbox));
		move("Appointment", NOT_TAKEN, FOLDER);
		check(mailbox);
		assertEquals(List.of("Appointment"), subjects(NOT_TAKEN));
		assertEquals(0, documents());

		Object before = lastChecked(mailbox);
		take(mailbox, "Other");
		awaitChecked(mailbox, before);
		assertEquals(kinds("Other"), kinds(mailbox));
		move("Appointment", NOT_TAKEN, FOLDER);
		append(FOLDER, mail("Pictures", html("<img src=\"cid:logo\">"), logo("logo"), file("image/png", PNG, "photo.png")));
		append(FOLDER, mail("Only a bill", pdf("Bill", "bill.pdf")));
		append(FOLDER, mail("No picture", file("image/png", "<svg/>".getBytes(StandardCharsets.US_ASCII), "lie.png")));
		check(mailbox);
		assertEquals(Set.of("2026-12-24 party.ics", "lie.png"), new TreeSet<>((List<?>) eval(_anna, FILES)));
		assertEquals(List.of("Pictures", "Only a bill"), subjects(NOT_TAKEN));
		assertEquals("They are not read.", List.of("unmatched", "unmatched"), eval(_anna,
			"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`))"));

		TLObject nothing = edit(mailbox);
		set(nothing, "fileKinds", Set.of());
		assertRefused("Enter the name, the folder, where the attachments go, and which files are taken.", () -> store(nothing));
		assertEquals(kinds("Other"), kinds(mailbox));
	}

	private static final String FILES = "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())";

	/** The files taken can change while a check waits for the server: the next one starts at once and follows them. */
	public void testFileKindsChangeWhileChecking() throws Exception {
		append(FOLDER, mail("Appointment", file("text/calendar", "BEGIN:VCALENDAR".getBytes(StandardCharsets.US_ASCII), "party.ics")));
		ImapProxy proxy = proxy().silent(true);
		TLObject mailbox = create("Bills", proxy.getPort(), FOLDER, _home);
		await("It waits for the server.", () -> Boolean.TRUE.equals(eval("m -> mailboxIsChecked($m)", mailbox)));
		take(mailbox, "PDF", "Other");
		assertEquals(0, documents());

		changeServer(mailbox, "127.0.0.1", _port);
		assertNull(problem(mailbox));
		assertEquals(kinds("PDF", "Other"), kinds(mailbox));
		assertEquals(List.of("party.ics"), eval(_anna, FILES));
		assertEquals(List.of("Appointment"), subjects(PROCESSED));
	}

	/** A mail moved back is processed again: a file that is filed meanwhile stays single, one that was deleted comes back. */
	public void testMovedBack() throws Exception {
		FilingFixture.dossiers(_home, List.of("Invoices"));
		append(FOLDER, mail("Invoice", pdf("Invoice", "invoice.pdf")));
		TLObject mailbox = create("Home", _port, FOLDER, _home);
		awaitChecked(mailbox);
		FilingFixture.awaitRead();
		change(_anna, "all(`scriniarius:Document`).foreach(d -> $d.set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`)))");

		move("Invoice", PROCESSED, FOLDER);
		check(mailbox);
		FilingFixture.awaitRead();
		assertEquals(List.of("Invoice"), subjects(PROCESSED));
		assertEquals("Neither a second one nor another place.", List.of("Invoices"), eval(_anna,
			"all(`scriniarius:Document`).flatMap(d -> $d.get(`scriniarius:Document#dossiers`)).map(d -> $d.get(`scriniarius:Dossier#name`))"));
		assertEquals(1, documents());

		change(_anna, "all(`scriniarius:Document`).delete()");
		move("Invoice", PROCESSED, FOLDER);
		check(mailbox);
		FilingFixture.awaitRead();
		assertEquals(List.of("Invoice"), subjects(PROCESSED));
		assertEquals(1, documents());
		assertNull(problem(mailbox));
	}

	/** After each of the usual failures the mails stay, the entry says why, and the next check goes on. */
	public void testFailures() throws Exception {
		append(FOLDER, mail("Waits", pdf("Waits", "waits.pdf")));
		TLObject settings = settings("Bills", _port, FOLDER, _home);
		set(settings, "password", Password.fromPlainText("wrong-password-77"));
		assertRefused("The server refuses the login name or the password.", () -> test(settings));
		TLObject mailbox = store(settings);
		awaitChecked(mailbox);
		assertBegins("The server refuses the login name or the password.", problem(mailbox));
		assertBegins("Der Server lehnt den Anmeldenamen oder das Passwort ab.", problem(mailbox, Locale.GERMAN));
		assertLogged(0, "wrong-password-77");

		changeServer(mailbox, "127.0.0.1", freePort());
		assertEquals("The server 127.0.0.1 is not reachable at the port", problem(mailbox).substring(0, 49));
		changeServer(mailbox, "no-such-host.invalid", 143);
		assertEquals("The server no-such-host.invalid was not found.", problem(mailbox));
		ImapProxy proxy = proxy().silent(true);
		configure(MailboxService.Config.READ_TIMEOUT, Long.valueOf(500));
		restartService();
		awaitChecked(mailbox);
		changeServer(mailbox, "localhost", proxy.getPort());
		assertEquals("The server localhost does not answer.", problem(mailbox));
		assertEquals(0, documents());
		assertEquals(List.of("Waits"), subjects(FOLDER));

		configure(MailboxService.Config.READ_TIMEOUT, Long.valueOf(10_000));
		restartService();
		// The change ends the check that waits for the silent server.
		changeServer(mailbox, "127.0.0.1", _port);
		assertNull(problem(mailbox));
		assertEquals(1, documents());

		// Somebody deletes the folder at the server.
		assertTrue(folder(PROCESSED).delete(true));
		assertTrue(folder(NOT_TAKEN).delete(true));
		assertTrue(folder(FOLDER).delete(true));
		check(mailbox);
		assertEquals("The mailbox has no folder \"" + FOLDER + "\".", problem(mailbox));
		assertFalse("It is not made again.", folder(FOLDER).exists());
		assertTrue(folder(FOLDER).create(Folder.HOLDS_MESSAGES | Folder.HOLDS_FOLDERS));
		check(mailbox);
		assertNull(problem(mailbox));
		assertTrue(folder(PROCESSED).exists());
	}

	/** The test says what works, and offers the folders under their names. */
	public void testConnectionTest() throws Exception {
		TLObject settings = settings("Bills", _port, null, null);
		Map<String, Object> result = test(settings);
		assertEquals("The sign-in at 127.0.0.1 as " + LOGIN + " works. Choose the folder.", text(result.get("message")));
		assertEquals(List.of("INBOX", FOLDER), result.get("folders"));
		assertEquals(List.of(), ((Stream<?>) Arrays.stream(_store.getDefaultFolder().list("*")))
			.filter(folder -> folder.toString().contains("Processed")).toList());

		ImapProxy weak = proxy().hide("MOVE", "UIDPLUS");
		set(settings, "port", Integer.valueOf(weak.getPort()));
		assertBegins("The server can neither move a single mail", text(test(settings).get("message")));
	}

	/** Without MOVE, a mail is copied and only this one is removed. */
	public void testServerWithoutMove() throws Exception {
		append(FOLDER, mail("Marked as deleted by somebody", pdf("Deleted", "deleted.pdf")));
		Folder folder = open(FOLDER);
		folder.getMessage(1).setFlag(Flags.Flag.DELETED, true);
		folder.close(false);
		append(FOLDER, mail("Bill", pdf("Bill", "bill.pdf")));
		append(FOLDER, mail("Text"));

		ImapProxy proxy = proxy().hide("MOVE");
		TLObject mailbox = create("Bills", proxy.getPort(), FOLDER, _home);
		awaitChecked(mailbox);
		assertNull(problem(mailbox));
		for (int n = 0; n < proxy.said().size(); n++) {
			assertFalse("It would remove all that is marked as deleted.",
				proxy.said().get(n).equals("CLOSE") && !proxy.said().get(n - 1).startsWith("EXAMINE"));
		}
		assertEquals(1, documents());
		assertEquals(List.of("Marked as deleted by somebody"), subjects(FOLDER));
		assertEquals(List.of("Bill"), subjects(PROCESSED));
		assertEquals(List.of("Text"), subjects(NOT_TAKEN));
		assertSaid(proxy, 2, "UID EXPUNGE \\d+");
		assertSaid(proxy, 0, "EXPUNGE");
		assertSaid(proxy, 0, "(UID )?MOVE.*");
		assertSaid(proxy, 0, "(UID )?STORE.*Seen.*");

		// Without either, nothing is even looked at: the mail could not be moved afterwards.
		append(FOLDER, mail("Another", pdf("Another", "another.pdf")));
		proxy.hide("MOVE", "UIDPLUS");
		check(mailbox);
		assertBegins("The server can neither move a single mail", problem(mailbox));
		assertEquals(1, documents());
		assertEquals(List.of("Marked as deleted by somebody", "Another"), subjects(FOLDER));
	}

	/** The end of the application between storing a document and moving its mail takes nothing twice. */
	public void testCrashBeforeMoving() throws Exception {
		append(FOLDER, mail("First", pdf("First a", "a.pdf"), pdf("First b", "b.pdf")));
		append(FOLDER, mail("Second", pdf("Second", "c.pdf")));
		ImapProxy proxy = proxy().cutBefore("MOVE");
		TLObject mailbox = create("Bills", proxy.getPort(), FOLDER, _home);
		awaitChecked(mailbox);
		assertBegins("The connection to the server broke off", problem(mailbox));
		assertEquals(2, documents());
		assertEquals(List.of("First", "Second"), subjects(FOLDER));

		restartService();
		proxy.cutBefore(null);
		check(mailbox);
		assertNull(problem(mailbox));
		assertEquals(3, documents());
		assertEquals(List.of("First", "Second"), subjects(PROCESSED));
		assertEquals(List.of(), subjects(FOLDER));

		// The same, when the server has moved the mail and the answer is lost.
		append(FOLDER, mail("Third", pdf("Third", "d.pdf")));
		append(FOLDER, mail("Fourth", pdf("Fourth", "e.pdf")));
		proxy.cutAfter("MOVE");
		check(mailbox);
		proxy.cutAfter(null);
		check(mailbox);
		assertNull(problem(mailbox));
		assertEquals(5, documents());
		assertEquals(List.of("First", "Second", "Third", "Fourth"), subjects(PROCESSED));
	}

	/** Without MOVE, a lost connection may leave a second copy of a mail, but never loses one. */
	public void testCrashWithoutMove() throws Exception {
		append(FOLDER, mail("Bill", pdf("Bill", "bill.pdf")));
		ImapProxy proxy = proxy().hide("MOVE").cutBefore("UID EXPUNGE|STORE");
		TLObject mailbox = create("Bills", proxy.getPort(), FOLDER, _home);
		awaitChecked(mailbox);
		assertEquals(List.of("Bill"), subjects(FOLDER));
		assertEquals(List.of("Bill"), subjects(PROCESSED));
		proxy.cutBefore(null);
		check(mailbox);
		assertEquals(1, documents());
		assertEquals(List.of(), subjects(FOLDER));
		assertEquals(List.of("Bill", "Bill"), subjects(PROCESSED));
	}

	/** A document that cannot be stored for a passing reason leaves its mail in the folder. */
	public void testNotStored() throws Exception {
		Object before = config().value(config().descriptor().getProperty(MailboxService.Config.TARGET_FOLDER));
		try {
			configure(MailboxService.Config.TARGET_FOLDER, ExprFormat.INSTANCE.getValue("test", "area -> 'no/such/folder'"));
			restartService();
			append(FOLDER, mail("Bill", pdf("Bill", "secret-name.pdf")));
			append(FOLDER, mail("Text"));
			TLObject mailbox = create("Bills", _port, FOLDER, _home);
			awaitChecked(mailbox);
			assertBegins("At least one mail could not be processed", problem(mailbox));
			assertEquals(List.of("Bill"), subjects(FOLDER));
			assertEquals("The others go on.", List.of("Text"), subjects(NOT_TAKEN));
			assertLogged(0, "secret-name");
			configure(MailboxService.Config.TARGET_FOLDER, before);
			restartService();
			check(mailbox);
			assertNull(problem(mailbox));
			assertEquals(List.of("Bill"), subjects(PROCESSED));
			assertEquals(1, documents());
		} finally {
			configure(MailboxService.Config.TARGET_FOLDER, before);
		}
	}

	/** Mails that are too large, too deep or damaged go aside, and those after them are done. */
	public void testHostileMails() throws Exception {
		configure(MailboxService.Config.MAX_MAIL_SIZE, Long.valueOf(200_000));
		restartService();
		append(FOLDER, mail("Large", file("application/pdf", Arrays.copyOf(FilingFixture.pdf("Large"), 300_000), "large.pdf")));
		String deep = "Subject: innermost\r\n\r\nHello";
		for (int n = 0; n < 30; n++) {
			deep = "Subject: Deep\r\nContent-Type: message/rfc822\r\n\r\n" + deep;
		}
		append(FOLDER, raw(deep));
		append(FOLDER, raw("Subject: Damaged\r\nContent-Type: multipart/mixed; boundary=B\r\n\r\n--B\r\nContent-Type: ;;;\r\n"
			+ "Content-Disposition: attachment; filename*=x''%%%\r\nContent-Transfer-Encoding: nonsense\r\n\r\n\0\1\2\r\n"));
		append(FOLDER, mail("Path", pdf("Path", "../../etc/evil\u202E.pdf")));
		append(FOLDER, mail("Good", pdf("Good", "good.pdf")));
		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);
		assertNull(problem(mailbox));
		assertEquals(List.of("Path", "Good"), subjects(PROCESSED));
		assertEquals(List.of("Large", "Deep", "Damaged"), subjects(NOT_TAKEN));
		assertEquals(Set.of("evil .pdf", "good.pdf"),
			new HashSet<>((List<?>) eval(_anna, "all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#file`).label())")));
		assertEquals("Nothing is left.", List.of(), mailFiles());
	}

	/** A server that does not answer holds up neither the other mailboxes nor the end of the application. */
	public void testSilentServer() throws Exception {
		configure(MailboxService.Config.READ_TIMEOUT, Long.valueOf(120_000));
		restartService();
		ImapProxy silent = proxy().silent(true);
		TLObject hanging = create("Hanging", silent.getPort(), FOLDER, _home);
		await("It is asked.", () -> silent.connections() == 1);
		append("INBOX", mail("Bill", pdf("Bill", "bill.pdf")));
		TLObject other = create("Other", _port, "INBOX", _home);
		awaitChecked(other);
		assertEquals(1, documents());
		assertEquals(Boolean.TRUE, eval("m -> mailboxIsChecked($m)", hanging));
		assertNull(eval("m -> mailboxLastChecked($m)", hanging));

		long start = System.nanoTime();
		stopService();
		assertTrue("The end does not wait.", (System.nanoTime() - start) / 1_000_000 < 2_000);
		await("Its thread ends.", () -> Thread.getAllStackTraces().keySet().stream()
			.noneMatch(thread -> thread.getName().startsWith("mailbox")));
	}

	/** Encrypted connections are only made to the server that is meant, and there is no way back. */
	public void testEncryption() throws Exception {
		SSLContext good = certificate("localhost", true);
		SSLContext wrongName = certificate("other.example.com", true);
		SSLContext untrusted = certificate("localhost", false);
		SSLContext.setDefault(trust());
		append(FOLDER, mail("Bill", pdf("Bill", "bill.pdf")));

		ImapProxy tls = proxy().tls(good);
		ImapProxy startTls = proxy().startTls(good);
		assertEncrypted("The sign-in at localhost as " + LOGIN + " works. Choose the folder.", tls, "TLS");
		assertEncrypted("The sign-in at localhost as " + LOGIN + " works. Choose the folder.", startTls, "StartTLS");
		assertTrue(startTls.said().toString(), startTls.said().contains("STARTTLS"));

		for (SSLContext wrong : List.of(wrongName, untrusted)) {
			String problem = "The certificate of the server localhost is not valid for this name or not trusted. The password was not sent.";
			assertEncrypted(problem, proxy().tls(wrong), "TLS");
			ImapProxy proxy = proxy().startTls(wrong);
			assertEncrypted(problem, proxy, "StartTLS");
			assertNoSignIn(proxy);
		}
		ImapProxy plain = proxy();
		assertEncrypted("The server does not offer STARTTLS. The password was not sent.", plain, "StartTLS");
		assertNoSignIn(plain);
		assertEncrypted("An encrypted connection to the server is not possible. Check the port and the encryption.", plain, "TLS");

		TLObject settings = settings("Bills", tls.getPort(), FOLDER, _home);
		set(settings, "server", "localhost");
		set(settings, "encryption", encryption("TLS"));
		TLObject mailbox = store(settings);
		awaitChecked(mailbox);
		assertNull(problem(mailbox));
		assertEquals(1, documents());
		SSLContext.setDefault(_defaultTls);
		append(FOLDER, mail("Another", pdf("Another", "another.pdf")));
		check(mailbox);
		assertBegins("The certificate of the server", problem(mailbox));
		assertEquals(1, documents());
	}

	/** The password is nowhere to be found, and nobody but an administrator sees that there is a mailbox. */
	public void testPasswordStaysSecret() throws Exception {
		TLObject settings = settings("Bills", _port, FOLDER, _home);
		assertFalse(MailboxAccess.print(settings).contains(PASSWORD));
		assertFalse(String.valueOf(settings.tValueByName("password")).contains(PASSWORD));
		TLObject mailbox = store(settings);
		awaitChecked(mailbox);
		assertNull(problem(mailbox));
		cleanup();
		String cipherText = cipherText();
		String replaced = "Replaced-pw-42-äöü";
		_server.getUserManager().getUser(LOGIN).setPassword(replaced);
		TLObject again = edit(mailbox);
		assertNull("The stored one is not shown again.", again.tValueByName("password"));
		set(again, "password", Password.fromPlainText(replaced));
		store(again);
		check(mailbox);
		assertNull(problem(mailbox));
		cleanup();
		assertFalse(cipherText.equals(cipherText()));

		// Neither in the present nor in the past state of the database, nor what it was encrypted to.
		List<String> secrets = new ArrayList<>();
		for (String password : List.of(PASSWORD, replaced)) {
			secrets.add(password);
			secrets.add(Base64.getEncoder().encodeToString(password.getBytes(StandardCharsets.UTF_8)));
		}
		Map<String, String> database = database();
		assertHolds("The dump is complete.", LOGIN, String.join("\n", database.values()));
		for (Map.Entry<String, String> table : database.entrySet()) {
			for (String secret : secrets) {
				assertFalse(table.getKey(), table.getValue().contains(secret));
			}
			assertFalse(table.getKey(), table.getValue().contains(cipherText));
			assertEquals(table.getKey(), table.getKey().equals("MAILBOX_PASSWORD"), table.getValue().contains(cipherText()));
		}
		assertEquals("Not in the index of the search.", List.of(), files(index(), secrets));

		List<String> answers = TLContextManager.inPersonContext(FilingFixture.root(), () -> List.of(
			new InstanceBrowserTool().listInstances("mailbox", "Mailbox",
				List.of("name", "server", "login", "folder", "problem"), null, null, ToolContext.EMPTY),
			new QueryTool().query("all(`mailbox:Mailbox`).map(m -> [$m.get(`mailbox:Mailbox#name`), $m])", ToolContext.EMPTY),
			new QueryTool().query("`mailbox:Mailbox`.get(`tl.model:TLStructuredType#localParts`).map(p -> $p.get(`tl.model:TLStructuredTypePart#name`))",
				ToolContext.EMPTY)));
		assertHolds("The administrator sees the entry.", "Bills", answers.get(0));
		for (String answer : answers) {
			for (String secret : secrets) {
				assertFalse(answer, answer.contains(secret));
			}
			assertFalse(answer, answer.contains(cipherText()));
			assertFalse(answer, answer.toLowerCase(Locale.ROOT).contains("password"));
		}
		for (String secret : secrets) {
			assertLogged(0, secret);
		}
		assertLogged(0, cipherText());

		// Who is no administrator.
		assertEquals(List.of(), eval(_anna, "all(`mailbox:Mailbox`)"));
		for (String function : List.of("mailboxCheck", "mailboxLastChecked", "mailboxIsChecked", "mailboxDelete")) {
			assertRefused("Only an administrator may set up mailboxes.",
				() -> FilingFixture.eval(_anna, "m -> " + function + "($m)", mailbox));
		}
		assertRefused("Only an administrator may set up mailboxes.", () -> TLContextManager.inPersonContext(_anna,
			() -> MailboxAccess.store(settings)));
		assertEquals(1, size("mailbox:Mailbox"));
	}

	/** A stored password is only sent to the server and for the login name it was entered for. */
	public void testPasswordIsBound() throws Exception {
		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);
		assertNull(problem(mailbox));

		ImapProxy evil = proxy();
		TLObject settings = edit(mailbox);
		set(settings, "port", Integer.valueOf(evil.getPort()));
		assertRefused("The server or the login name has changed. Enter the password again.", () -> store(settings));
		assertRefused("The server or the login name has changed. Enter the password again.", () -> test(settings));

		// Past the dialog, as with a script an agent was talked into.
		FilingFixture.change(FilingFixture.root(), "m -> p -> $m.set(`mailbox:Mailbox#port`, $p)", mailbox,
			Integer.valueOf(evil.getPort()));
		check(mailbox);
		assertEquals("The stored password cannot be read. Enter it again.", problem(mailbox));
		assertEquals(List.of(), evil.said());
	}

	/** The passwords need the key, which is no part of the database. */
	public void testKey() throws Exception {
		TLObject mailbox = create("Bills", _port, FOLDER, _home);
		awaitChecked(mailbox);
		String text = key();
		assertEquals(32, Base64.getDecoder().decode(text).length);
		assertTrue(database().values().stream().noneMatch(table -> table.contains(text)));
		assertLogged(0, text);

		// The next start, or a restored backup.
		restartService();
		check(mailbox);
		assertNull(problem(mailbox));

		// A database without its secrets.
		assertTrue(SecretStoreService.removeSecret(KEY, SecretPhase.STARTUP));
		check(mailbox);
		assertEquals("The stored password cannot be read. Enter it again.", problem(mailbox));
		TLObject settings = edit(mailbox);
		assertRefused("The stored password cannot be read. Enter it again.", () -> store(settings));
		set(settings, "password", Password.fromPlainText(PASSWORD));
		store(settings);
		check(mailbox);
		assertNull(problem(mailbox));
		assertFalse(text.equals(key()));

		// With another key, and with something else in its place.
		SecretStoreService.storeSecret(KEY, text, SecretPhase.STARTUP);
		check(mailbox);
		assertEquals("The stored password cannot be read. Enter it again.", problem(mailbox));
		SecretStoreService.storeSecret(KEY, "no key", SecretPhase.STARTUP);
		assertRefused("The password cannot be stored encrypted: ", () -> store(settings("Other", _port, "INBOX", _home)));
		assertEquals(1, size("mailbox:Mailbox"));
		SecretStoreService.storeSecret(KEY, text, SecretPhase.STARTUP);
	}

	/** What an administrator enters by mistake. */
	public void testInput() throws Exception {
		assertRefused("Enter only the name of the server", () -> {
			TLObject settings = settings("Bills", _port, FOLDER, _home);
			set(settings, "server", "imap://example.com/");
			return store(settings);
		});
		assertRefused("The name, the login name or the folder contains characters", () -> {
			TLObject settings = settings("Bills", _port, FOLDER, _home);
			set(settings, "login", "a\r\nb");
			return store(settings);
		});
		assertRefused("Enter the password.", () -> {
			TLObject settings = settings("Bills", _port, FOLDER, _home);
			set(settings, "password", null);
			return store(settings);
		});
		assertRefused("Enter the name, the folder", () -> store(settings("Bills", _port, null, _home)));
		assertEquals(0, size("mailbox:Mailbox"));
	}

	/** The page and its dialog are consistent with the model and the functions. */
	public void testViews() throws Exception {
		for (String view : List.of("admin/admin", "mail/mailboxes", "mail/edit-mailbox")) {
			assertNotNull(ViewLoader.loadView(ViewLoader.VIEW_BASE_PATH + view + ".view.xml"));
		}
	}

	// ---------------------------------------------------------------------------------------------
	// The mailbox in the application
	// ---------------------------------------------------------------------------------------------

	private static TLObject settings(String name, int port, String folder, TLObject area) {
		TLObject result = (TLObject) eval("x -> new(`mailbox:Settings`, transient: true)", (Object) null);
		set(result, "name", name);
		set(result, "server", "127.0.0.1");
		set(result, "encryption", encryption("None"));
		set(result, "port", Integer.valueOf(port));
		set(result, "login", LOGIN);
		set(result, "password", Password.fromPlainText(PASSWORD));
		set(result, "folder", folder);
		set(result, "target", area);
		return result;
	}

	/** What the dialog shows for a mailbox. */
	private static TLObject edit(TLObject mailbox) {
		HistoryUtils.updateSessionRevision();
		TLObject result = settings(null, 0, null, null);
		set(result, "password", null);
		set(result, "mailbox", mailbox);
		for (String attribute : List.of("name", "server", "encryption", "port", "login", "folder", "target")) {
			set(result, attribute, mailbox.tValueByName(attribute));
		}
		set(result, "fileKinds", kinds(mailbox));
		return result;
	}

	/** What the page shows as the files a mailbox takes. */
	private static Set<?> kinds(TLObject mailbox) {
		return new HashSet<>((Collection<?>) eval("m -> mailboxFileKinds($m)", mailbox));
	}

	private static Object kinds(String... names) {
		return Stream.of(names).map(name -> eval("x -> `mailbox:FileKind#" + name + "`", (Object) null)).collect(Collectors.toSet());
	}

	private static void take(TLObject mailbox, String... kinds) {
		TLObject settings = edit(mailbox);
		set(settings, "fileKinds", kinds(kinds));
		store(settings);
	}

	private static Object encryption(String name) {
		return eval("x -> `mailbox:Encryption#" + name + "`", (Object) null);
	}

	private static void set(TLObject settings, String attribute, Object value) {
		settings.tUpdateByName(attribute, value);
	}

	private static TLObject store(TLObject settings) {
		return store(settings, Locale.ENGLISH);
	}

	private static TLObject store(TLObject settings, Locale language) {
		return TLContextManager.inPersonContext(FilingFixture.root(), () -> {
			ThreadContext.getThreadContext().setCurrentLocale(language);
			return MailboxAccess.store(settings);
		});
	}

	private static Map<String, Object> test(TLObject settings) {
		return TLContextManager.inPersonContext(FilingFixture.root(), () -> MailboxAccess.test(settings));
	}

	private static TLObject create(String name, int port, String folder, TLObject area) {
		return store(settings(name, port, folder, area));
	}

	/** Changes the server and waits for the check that follows. */
	private static void changeServer(TLObject mailbox, String server, int port) throws Exception {
		TLObject settings = edit(mailbox);
		set(settings, "server", server);
		set(settings, "port", Integer.valueOf(port));
		set(settings, "password", Password.fromPlainText(PASSWORD));
		Object before = lastChecked(mailbox);
		store(settings);
		awaitChecked(mailbox, before);
	}

	private static Object lastChecked(TLObject mailbox) {
		return eval("m -> mailboxLastChecked($m)", mailbox);
	}

	private static void check(TLObject mailbox) throws Exception {
		// Otherwise the running one is ended, and the next comes later.
		await("No check runs.", () -> Boolean.FALSE.equals(eval("m -> mailboxIsChecked($m)", mailbox)));
		Object before = lastChecked(mailbox);
		eval("m -> mailboxCheck($m)", mailbox);
		awaitChecked(mailbox, before);
	}

	private static void awaitChecked(TLObject mailbox) throws Exception {
		awaitChecked(mailbox, null);
	}

	private static void awaitChecked(TLObject mailbox, Object before) throws Exception {
		await("It is checked.", () -> {
			Object now = lastChecked(mailbox);
			return now != null && !now.equals(before);
		});
		HistoryUtils.updateSessionRevision();
	}

	private static String problem(TLObject mailbox) {
		return problem(mailbox, Locale.ENGLISH);
	}

	private static String problem(TLObject mailbox, Locale language) {
		HistoryUtils.updateSessionRevision();
		ResKey result = (ResKey) mailbox.tValueByName("problem");
		return result == null ? null : Resources.getInstance(language).getString(result);
	}

	private static String text(Object message) {
		return Resources.getInstance(Locale.ENGLISH).getString((ResKey) message);
	}

	private static Object eval(String function, Object argument) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), function, argument);
	}

	private static Object eval(Person account, String script) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(account, script);
	}

	private static void change(Person account, String script) {
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(account, script);
	}

	private static int size(String type) {
		return ((Number) eval(FilingFixture.root(), "all(`" + type + "`).size()")).intValue();
	}

	private static int documents() {
		return size("scriniarius:Document");
	}

	private static ConfigurationItem config() throws Exception {
		return ApplicationConfig.getInstance().getServiceConfiguration(MailboxService.class);
	}

	private static void configure(String property, Object value) throws Exception {
		config().update(config().descriptor().getProperty(property), value);
	}

	/** As an application starts its services: only then the checks begin. */
	private static void startService() throws Exception {
		ModuleUtil.INSTANCE.startApplicationServices(List.of(MailboxService.Module.INSTANCE));
	}

	private static void stopService() {
		ModuleUtil.INSTANCE.setApplicationServices(null);
		if (MailboxService.Module.INSTANCE.isActive()) {
			ModuleUtil.INSTANCE.shutDown(MailboxService.Module.INSTANCE);
		}
	}

	private static void restartService() throws Exception {
		stopService();
		startService();
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
	}

	// ---------------------------------------------------------------------------------------------
	// The mailbox at the server
	// ---------------------------------------------------------------------------------------------

	private ImapProxy proxy() throws IOException {
		ImapProxy result = new ImapProxy(_port);
		_proxies.add(result);
		return result;
	}

	private Folder folder(String name) throws MessagingException {
		return _store.getFolder(name);
	}

	private Folder open(String name) throws MessagingException {
		Folder result = folder(name);
		result.open(Folder.READ_WRITE);
		return result;
	}

	private void append(String folder, MimeMessage mail) throws MessagingException {
		folder(folder).appendMessages(new Message[] { mail });
	}

	private List<String> subjects(String folder) throws MessagingException {
		Folder opened = open(folder);
		try {
			List<String> result = new ArrayList<>();
			for (Message mail : opened.getMessages()) {
				result.add(mail.getSubject());
			}
			return result;
		} finally {
			opened.close(false);
		}
	}

	private int unread(String folder) throws MessagingException {
		Folder opened = open(folder);
		try {
			return opened.getUnreadMessageCount();
		} finally {
			opened.close(false);
		}
	}

	private void move(String subject, String from, String to) throws MessagingException {
		Folder opened = open(from);
		for (Message mail : opened.getMessages()) {
			if (subject.equals(mail.getSubject())) {
				opened.copyMessages(new Message[] { mail }, folder(to));
				mail.setFlag(Flags.Flag.DELETED, true);
			}
		}
		opened.close(true);
	}

	private static MimeMessage mail(String subject, MimeBodyPart... parts) throws MessagingException {
		MimeMessage result = new MimeMessage((Session) null);
		result.setSubject(subject, "UTF-8");
		result.setFrom(new InternetAddress("sender@example.org"));
		MimeMultipart content = new MimeMultipart();
		MimeBodyPart text = new MimeBodyPart();
		text.setText("Dear customer");
		content.addBodyPart(text);
		for (MimeBodyPart part : parts) {
			content.addBodyPart(part);
		}
		result.setContent(content);
		result.saveChanges();
		return result;
	}

	private static MimeMessage raw(String mail) throws MessagingException {
		return new MimeMessage(null, new ByteArrayInputStream(mail.getBytes(StandardCharsets.UTF_8)));
	}

	private static MimeBodyPart file(String type, byte[] content, String name) throws Exception {
		MimeBodyPart result = new MimeBodyPart();
		result.setDataHandler(new DataHandler(new ByteArrayDataSource(content, type)));
		result.setDisposition("attachment");
		if (name != null) {
			result.setFileName(jakarta.mail.internet.MimeUtility.encodeText(name, "UTF-8", null));
		}
		return result;
	}

	private static MimeBodyPart pdf(String text, String name) throws Exception {
		return file("application/octet-stream", FilingFixture.pdf(text), name);
	}

	private static MimeBodyPart inline(MimeBodyPart part) throws MessagingException {
		part.setDisposition("inline");
		return part;
	}

	private static MimeBodyPart html(String text) throws MessagingException {
		MimeBodyPart result = new MimeBodyPart();
		result.setContent(text, "text/html; charset=utf-8");
		return result;
	}

	private static MimeBodyPart logo(String id) throws Exception {
		MimeBodyPart result = file("image/png", PNG, "logo.png");
		result.setContentID("<" + id + ">");
		return result;
	}

	// ---------------------------------------------------------------------------------------------
	// Certificates
	// ---------------------------------------------------------------------------------------------

	private static final char[] STORE_PASSWORD = "changeit".toCharArray();

	private static KeyStore _trusted;

	private static SSLContext certificate(String host, boolean trusted) throws Exception {
		Path file = _directory.resolve(host + "-" + trusted + ".p12");
		if (!Files.exists(file)) {
			String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
			Process process = new ProcessBuilder(keytool, "-genkeypair", "-alias", "server", "-keyalg", "EC", "-dname",
				"CN=" + host, "-ext", "san=dns:" + host, "-validity", "30", "-storetype", "PKCS12", "-keystore", file.toString(),
				"-storepass", new String(STORE_PASSWORD)).redirectErrorStream(true).start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			assertEquals(output, 0, process.waitFor());
		}
		KeyStore store = KeyStore.getInstance("PKCS12");
		try (var in = Files.newInputStream(file)) {
			store.load(in, STORE_PASSWORD);
		}
		if (trusted) {
			if (_trusted == null) {
				_trusted = KeyStore.getInstance("PKCS12");
				_trusted.load(null, null);
			}
			_trusted.setCertificateEntry(host, store.getCertificate("server"));
		}
		KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		keys.init(store, STORE_PASSWORD);
		SSLContext result = SSLContext.getInstance("TLS");
		result.init(keys.getKeyManagers(), null, null);
		return result;
	}

	/** Trusts the certificates made as trusted ones. */
	private static SSLContext trust() throws Exception {
		TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		trust.init(_trusted);
		SSLContext result = SSLContext.getInstance("TLS");
		result.init(null, trust.getTrustManagers(), null);
		return result;
	}

	/** What the test of a connection says. */
	private static void assertEncrypted(String expected, ImapProxy proxy, String encryption) {
		TLObject settings = settings("Bills", proxy.getPort(), null, null);
		set(settings, "server", "localhost");
		set(settings, "encryption", encryption(encryption));
		String answer;
		try {
			answer = text(test(settings).get("message"));
		} catch (TopLogicException ex) {
			answer = text(ex.getErrorKey());
			assertNull("Nothing the server has said.", ex.getCause());
		}
		assertEquals(encryption + proxy.said(), expected, answer);
	}

	private static void assertNoSignIn(ImapProxy proxy) {
		assertSaid(proxy, 0, "(?i)(LOGIN|AUTHENTICATE).*");
	}

	private static void assertSaid(ImapProxy proxy, int count, String command) {
		assertEquals(proxy.said().toString(), count, proxy.said().stream().filter(said -> said.matches(command)).count());
	}

	// ---------------------------------------------------------------------------------------------
	// Where a password could be
	// ---------------------------------------------------------------------------------------------

	private interface Query<T> {
		T run(Connection connection) throws Exception;
	}

	private static <T> T withDatabase(Query<T> query) throws Exception {
		ConnectionPool pool = ConnectionPoolRegistry.getDefaultConnectionPool();
		PooledConnection connection = pool.borrowReadConnection();
		try {
			return query.run(connection);
		} finally {
			pool.releaseReadConnection(connection);
		}
	}

	/** All rows of all tables as text. */
	private static Map<String, String> database() throws Exception {
		return withDatabase(connection -> {
			List<String> tables = new ArrayList<>();
			try (ResultSet names = connection.getMetaData().getTables(null, connection.getSchema(), "%", new String[] { "TABLE", "BASE TABLE" })) {
				while (names.next()) {
					tables.add(names.getString("TABLE_NAME"));
				}
			}
			assertTrue(tables.toString(), tables.contains("MAILBOX_PASSWORD"));
			Map<String, String> result = new java.util.TreeMap<>();
			for (String table : tables) {
				StringBuilder text = new StringBuilder();
				try (Statement statement = connection.createStatement();
						ResultSet rows = statement.executeQuery("SELECT * FROM \"" + table + "\"")) {
					int columns = rows.getMetaData().getColumnCount();
					while (rows.next()) {
						for (int n = 1; n <= columns; n++) {
							Object value = rows.getObject(n);
							if (value instanceof java.sql.Blob) {
								value = rows.getBytes(n);
							} else if (value instanceof java.sql.Clob) {
								value = rows.getString(n);
							}
							text.append(value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : value).append('\n');
						}
					}
				}
				result.put(table, text.toString());
			}
			return result;
		});
	}

	/**
	 * What the application does every hour: a table without history keeps a former row until then, though
	 * nobody can access it.
	 */
	private void cleanup() {
		_cleanup.run();
	}

	private static HistoryCleanup createCleanup() throws Exception {
		DBKnowledgeBase kb = (DBKnowledgeBase) PersistencyLayer.getKnowledgeBase();
		MetaObject table = kb.getMORepository().getMetaObject("MailboxPassword");
		return new HistoryCleanup(new AssertProtocol(), kb, List.of((DBTableMetaObject) table));
	}

	private static String cipherText() throws Exception {
		return withDatabase(connection -> {
			try (Statement statement = connection.createStatement();
					ResultSet rows = statement.executeQuery("SELECT CIPHER_TEXT FROM MAILBOX_PASSWORD")) {
				assertTrue(rows.next());
				String result = rows.getString(1);
				assertFalse("One row for each mailbox, none for a former password.", rows.next());
				return result;
			}
		});
	}

	private static int rows(String table) throws Exception {
		return withDatabase(connection -> {
			try (Statement statement = connection.createStatement();
					ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
				rows.next();
				return Integer.valueOf(rows.getInt(1));
			}
		}).intValue();
	}

	private static String key() {
		// The tests keep their secrets in memory.
		return SecretStoreService.lookupSecret(KEY, SecretPhase.STARTUP);
	}

	private static Path index() {
		FilingFixture.awaitIndex();
		return Path.of("target/test-app-data");
	}

	/** The files of the application below the directory that contain one of the texts. */
	private static List<Path> files(Path directory, List<String> texts) throws IOException {
		try (Stream<Path> files = Files.walk(directory)) {
			List<Path> result = new ArrayList<>();
			for (Path file : files.filter(Files::isRegularFile).toList()) {
				String content = Files.readString(file, StandardCharsets.ISO_8859_1);
				for (String text : texts) {
					if (content.contains(new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1))) {
						result.add(file);
					}
				}
			}
			return result;
		}
	}

	/** Mails that were loaded and not removed. */
	private static List<String> mailFiles() {
		File[] files = com.top_logic.basic.Settings.getInstance().getTempDir()
			.listFiles((directory, name) -> name.startsWith("mail") && name.endsWith(".tmp"));
		return Stream.of(files).map(File::getName).toList();
	}

	// ---------------------------------------------------------------------------------------------

	private interface Action {
		Object run() throws Exception;
	}

	private static void assertRefused(String message, Action action) throws Exception {
		try {
			action.run();
		} catch (RuntimeException ex) {
			Throwable cause = ex;
			while (!(cause instanceof TopLogicException) && cause.getCause() != null) {
				cause = cause.getCause();
			}
			assertTrue(String.valueOf(ex), cause instanceof TopLogicException);
			assertBegins(message, text(((TopLogicException) cause).getErrorKey()));
			return;
		}
		fail("Not refused: " + message);
	}

	private static void assertBegins(String expected, String actual) {
		assertTrue(actual, actual != null && actual.startsWith(expected));
	}

	private static void assertHolds(String message, String expected, String actual) {
		assertTrue(message + " " + actual, actual.contains(expected));
	}

	private void assertLogged(int count, String text) {
		List<LogEntry> entries = List.copyOf(_log.getLogEntries());
		long found = entries.stream().filter(entry -> print(entry).contains(text)).count();
		assertEquals("Entries with '" + text + "': " + LogEntry.joinMessages(entries, "\n"), count, found);
	}

	/** With all exceptions. */
	private static String print(LogEntry entry) {
		StringBuilder result = new StringBuilder(entry.getMessage());
		for (Throwable ex = entry.getException().getElse(null); ex != null; ex = ex.getCause()) {
			result.append('\n').append(ex);
		}
		return result.toString();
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
		return new junit.extensions.TestSetup(FilingFixture.readingSuite(TestMailboxes.class, WebDavService.Module.INSTANCE,
			CryptSupport.Module.INSTANCE, MaintenanceWindowManager.Module.INSTANCE)) {
			@Override
			protected void setUp() throws Exception {
				_directory = Files.createTempDirectory("mailbox-test");
			}

			@Override
			protected void tearDown() {
				com.top_logic.basic.io.FileUtilities.deleteR(_directory.toFile());
			}
		};
	}

}
