/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.config.DefaultInstantiationContext;
import com.top_logic.basic.config.TypedConfiguration;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.layout.view.channel.ObservingChannel;
import com.top_logic.layout.view.command.GenericViewCommand;
import com.top_logic.layout.view.command.ViewCommand;
import com.top_logic.layout.view.command.ViewCommandModel;
import com.top_logic.layout.view.job.StartJobAction;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;

/**
 * Scanning with one of several scanners: the documents made of the scanned sheets, and the commands of the pages that
 * name the scanner and offer another one, as they are configured.
 */
public class TestScanWith extends BasicTestCase {

	private static final Object PAGE = BinaryDataFactory.createBinaryData(Base64.getDecoder().decode(
		"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="), "image/png",
		"page.png");

	private static final String SCANNER = """
		name -> new(`scan:ScannerProfile`)
		  ..set(`scan:ScannerProfile#name`, $name)
		  ..set(`scan:ScannerProfile#source`, `scan:PaperSource#Feeder`)""";

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("scan-with-test-user");
		FilingFixture.clearArchive();
		clearScanners();
	}

	@Override
	protected void tearDown() throws Exception {
		clearScanners();
		super.tearDown();
	}

	private static void clearScanners() {
		FilingFixture.change(FilingFixture.root(),
			"{ all(`scan:ScannerPreference`).delete(); all(`scan:ScannerProfile`).delete(); }");
		HistoryUtils.updateSessionRevision();
	}

	/** All sheets are one document, also for a scanner without a value for the setting. */
	public void testOneDocument() {
		FilingFixture.dossiers(List.of("Home"));
		TLObject dossier = (TLObject) FilingFixture.eval(_user, "all(`scriniarius:Dossier`).singleElement()");
		TLObject scanner = scanner("Hall");
		FilingFixture.change(_user, "s -> $s.set(`scan:ScannerProfile#separateSheets`, null)", scanner);

		for (Object separate : new Object[] { false,
			FilingFixture.eval(_user, "s -> $s.get(`scan:ScannerProfile#separateSheets`)", scanner) }) {
			List<TLObject> documents = add(dossier, List.of(List.of(PAGE, PAGE), List.of(PAGE)), separate);

			assertEquals(1, documents.size());
			check(documents.get(0), "", 3, Set.of(dossier));
		}
	}

	/** Each sheet is a document of its own with all of its pages; several are numbered. */
	public void testDocumentPerSheet() {
		List<TLObject> documents = add(null, List.of(List.of(PAGE, PAGE), List.of(PAGE)), true);

		assertEquals(2, documents.size());
		check(documents.get(0), " - 1", 2, Set.of());
		check(documents.get(1), " - 2", 1, Set.of());
	}

	/** A single sheet has no number. */
	public void testSingleSheet() {
		List<TLObject> documents = add(null, List.of(List.of(PAGE, PAGE)), true);

		assertEquals(1, documents.size());
		check(documents.get(0), "", 2, Set.of());
	}

	@SuppressWarnings("unchecked")
	private List<TLObject> add(TLObject dossier, List<?> sheets, Object separate) {
		return (List<TLObject>) FilingFixture.change(_user,
			"area -> dossier -> sheets -> separate -> scriniariusAddScan($area, $dossier, $sheets, $separate)",
			FilingFixture.area(), dossier, sheets, separate);
	}

	private void check(TLObject document, String number, int pages, Set<?> dossiers) {
		String title = (String) document.tValueByName("name");
		assertTrue(title, title.matches("Scan \\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d" + number));
		assertEquals(FilingFixture.area(), document.tValueByName("area"));
		assertEquals(dossiers, Set.copyOf((Collection<?>) document.tValueByName("dossiers")));
		assertEquals(Map.of("state", "pending", "pages", (double) pages), FilingFixture.eval(_user, """
			d -> {'state': $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`),
			  'pages': scriniariusPagesPictures($d.get(`scriniarius:Document#file`)).size()}""", document));
	}

	/** The commands above the list follow the scanners and the one used last, while the page is open. */
	public void testScanCommands() throws Exception {
		checkCommands("document-list", "F2", "Shift+F2", "Neues Dokument scannen", "Mit „%s“ scannen");
	}

	/** Those at the document as well. */
	public void testAddPageCommands() throws Exception {
		TLObject document = add(null, List.of(List.of(PAGE)), false).get(0);
		HistoryUtils.updateSessionRevision();
		_document = document;
		checkCommands("document", "F8", "Shift+F8", null, "Seite mit „%s“ hinzufügen");
	}

	/** Nothing can be added to a file the application cannot read, and nothing while the document is edited or none is open. */
	public void testNoPageToAdd() throws Exception {
		scanner("Hall");
		scanner("Desk");
		TLObject pages = add(null, List.of(List.of(PAGE)), false).get(0);
		TLObject drawing = (TLObject) FilingFixture.change(_user, "area -> file -> scriniariusAddFile($area, null, 'plan.dwg', $file, true)",
			FilingFixture.area(), BinaryDataFactory.createBinaryDataWithName(new byte[] { 1, 2, 3 }, "plan.dwg"));
		HistoryUtils.updateSessionRevision();
		ViewContext page = TestSubDossiers.context();
		inContext(() -> {
			TestSubDossiers.open(page, "document");
			return null;
		});
		for (String key : List.of("F8", "Shift+F8")) {
			assertFalse(key, executableWith(page, key, null, false));
			assertFalse(key, executableWith(page, key, drawing, false));
			assertTrue(key, executableWith(page, key, pages, false));
			assertFalse(key, executableWith(page, key, pages, true));
		}
	}

	private boolean executableWith(ViewContext page, String key, TLObject document, boolean editing) throws Exception {
		inContext(() -> {
			page.resolveChannel(ChannelRef.parse("document")).set(document);
			page.resolveChannel(ChannelRef.parse("editing")).set(editing);
			return null;
		});
		return executable(page, "document", key);
	}

	private TLObject _document;

	private void checkCommands(String view, String scan, String scanWith, String noScanner, String named) throws Exception {
		ViewContext page = TestSubDossiers.context();
		inContext(() -> {
			TestSubDossiers.open(page, view);
			if (_document != null) {
				page.resolveChannel(ChannelRef.parse("document")).set(_document);
			}
			return null;
		});
		assertEquals(noScanner, tooltip(page, view, scan));
		assertTrue(executable(page, view, scan));
		assertFalse(executable(page, view, scanWith));

		TLObject hall = scanner("Hall & 'Office' {0}");
		update(page);
		assertEquals(named.formatted("Hall & 'Office' {0}"), tooltip(page, view, scan));
		assertFalse(executable(page, view, scanWith));

		TLObject desk = scanner("Desk");
		update(page);
		assertEquals("None was used yet.", noScanner, tooltip(page, view, scan));
		assertTrue(executable(page, view, scan));
		assertTrue(executable(page, view, scanWith));

		FilingFixture.change(_user, "s -> scanPrefer($s)", hall);
		update(page);
		assertEquals(named.formatted("Hall & 'Office' {0}"), tooltip(page, view, scan));
		FilingFixture.change(_user, "s -> scanPrefer($s)", desk);
		update(page);
		assertEquals(named.formatted("Desk"), tooltip(page, view, scan));

		FilingFixture.change(_user, "s -> $s.delete()", desk);
		update(page);
		assertEquals(named.formatted("Hall & 'Office' {0}"), tooltip(page, view, scan));
		assertFalse(executable(page, view, scanWith));
	}

	/** A scan does the same, whether it is started on the page, or by a row or the button of the dialog. */
	public void testSameScan() throws Exception {
		assertSameJobs("scriniarius/document-list", "scan/scan-with");
		assertSameJobs("scriniarius/document", "scan/add-page-with");
	}

	private static void assertSameJobs(String page, String dialog) throws Exception {
		List<String> onPage = scans(page);
		assertEquals(1, onPage.size());
		assertEquals(List.of(onPage.get(0), onPage.get(0)), scans(dialog));
	}

	/** The scan jobs of a view, without the places they are written at. */
	private static List<String> scans(String view) throws Exception {
		return TestChatDock.find(ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + view + ".view.xml"),
			StartJobAction.Config.class).stream()
			.filter(job -> job.getJob().toString().equals("scanning"))
			.map(TypedConfiguration::toString)
			.toList();
	}

	private TLObject scanner(String name) {
		return (TLObject) FilingFixture.change(_user, SCANNER, name);
	}

	private String tooltip(ViewContext page, String view, String key) throws Exception {
		return inContext(() -> command(page, view, key).getTooltip());
	}

	private boolean executable(ViewContext page, String view, String key) throws Exception {
		return inContext(() -> {
			ViewCommandModel command = command(page, view, key);
			return command.executability(command.resolveInput()).isExecutable();
		});
	}

	/** The command of the view that has the given key. */
	private static ViewCommandModel command(ViewContext page, String view, String key) throws Exception {
		List<GenericViewCommand.Config> commands = TestChatDock
			.find(ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + "scriniarius/" + view + ".view.xml"),
				GenericViewCommand.Config.class)
			.stream().filter(config -> config.getKey() != null && config.toString().contains("key=\"" + key + "\"")).toList();
		assertEquals(1, commands.size());
		GenericViewCommand.Config config = commands.get(0);
		DefaultInstantiationContext problems = new DefaultInstantiationContext(TestScanWith.class);
		ViewCommand command = problems.getInstance(config);
		problems.checkErrors();
		return ViewCommandModel.forCommand(page, command, config);
	}

	/** Computes what observes the scanners again, as the open page does when they have changed. */
	private void update(ViewContext page) throws Exception {
		HistoryUtils.updateSessionRevision();
		inContext(() -> {
			for (String name : List.of("scanner", "severalScanners")) {
				ObservingChannel channel = (ObservingChannel) page.resolveChannel(ChannelRef.parse(name));
				channel.attach(null);
				channel.detach();
			}
			return null;
		});
	}

	private <T> T inContext(Callable<T> action) throws Exception {
		return TLContextManager.inPersonContext(_user, () -> {
			TLContext.getContext().setCurrentLocale(Locale.GERMAN);
			return action.call();
		});
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestScanWith.class);
	}

}
