/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.layout.view.channel.DefaultViewChannel;
import com.top_logic.layout.view.channel.ViewChannel;
import com.top_logic.layout.view.command.ViewCommandModel;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * What the inbox says in a new area, before the first dossier and when it is empty: it follows from what is there alone.
 */
public class TestFirstSteps extends BasicTestCase {

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("first-steps-test-user");
		FilingFixture.clearArchive();
		clear();
	}

	@Override
	protected void tearDown() throws Exception {
		clear();
		super.tearDown();
	}

	private static void clear() {
		FilingFixture.change(FilingFixture.root(), """
			{
			  all(`scan:ScannerPreference`).delete();
			  all(`scan:ScannerProfile`).delete();
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, false);
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, null);
			}""");
		HistoryUtils.updateSessionRevision();
	}

	/** From an area without documents to an inbox where all is filed, and back. */
	public void testInbox() throws Exception {
		TLObject area = FilingFixture.area();
		assertEquals("start", empty(area));

		add(area, "Bill", "pending", null);
		assertNull(empty(area));

		FilingFixture.dossiers(List.of("Home"));
		change("{ d = all(`scriniarius:Document`).singleElement(); $d.set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`)); }");
		assertEquals("filed", empty(area));

		change("all(`scriniarius:Document`).delete()");
		assertEquals("Deleted documents do not count.", "start", empty(area));
	}

	/** What is in one area tells nothing of another. */
	public void testAreas() throws Exception {
		TLObject other = FilingFixture.area("Club");
		add(FilingFixture.area(), "Bill", "unmatched", "text");
		FilingFixture.dossiers(other, List.of("Members"));
		HistoryUtils.updateSessionRevision();

		assertEquals("start", empty(other));
		assertEquals("read", firstDossier(FilingFixture.area()));
		assertEquals(0.0, count("Dossier", FilingFixture.area()));
		assertEquals(1.0, count("Dossier", other));
		assertEquals(0.0, count("Document", other));
	}

	/** The only document moves to another area, is deleted there and restored. */
	public void testOnlyDocumentMoves() throws Exception {
		TLObject area = FilingFixture.area();
		TLObject other = FilingFixture.area("Club");
		TLObject document = add(area, "Bill", "unmatched", "text");
		assertEquals("start", empty(other));

		change("d -> area -> scriniariusMove($d, $area)", document, other);
		assertEquals("start", empty(area));
		assertNull(firstDossier(area));
		assertNull(empty(other));

		change("d -> $d.delete()", document);
		assertEquals("start", empty(other));
		assertNull(firstDossier(other));

		change("area -> scriniariusRestore(scriniariusDeletedDocuments($area, 1)[0])", other);
		assertNull(empty(other));
		assertEquals("start", empty(area));
	}

	/** A dossier shows an empty table: what is said is about the inbox. */
	public void testDossier() throws Exception {
		assertNull(open("document-list", FilingFixture.area(), Map.of("list", "dossier", "rows", List.of()), "empty"));
	}

	/** The hint names "New dossier" only when a document has the command, or is about to get it. */
	public void testFirstDossier() throws Exception {
		TLObject area = FilingFixture.area();
		assertNull(firstDossier(area));

		TLObject document = add(area, "Bill", "pending", null);
		assertEquals("waiting", firstDossier(area));

		change("`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, true)");
		assertNull(firstDossier(area));
		change("`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, false)");

		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#failed`)", document);
		assertNull("Nothing to be made a dossier of.", firstDossier(area));

		change("d -> { $d.set(`scriniarius:Document#fullText`, 'text'); $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`); }", document);
		assertEquals("read", firstDossier(area));
		add(area, "Letter", "pending", null);
		assertEquals("read", firstDossier(area));

		FilingFixture.dossiers(List.of("Home"));
		HistoryUtils.updateSessionRevision();
		assertNull(firstDossier(area));
	}

	/** The commands stand above the list or in the introduction, scanning there only with a scanner. */
	public void testCommands() throws Exception {
		TLObject area = FilingFixture.area();
		assertFalse(visible("first-steps", area, Map.of()));
		assertFalse(visible("document-list", area, Map.of("list", "inbox", "rows", List.of())));

		change("new(`scan:ScannerProfile`)..set(`scan:ScannerProfile#name`, 'Hall')");
		assertTrue(visible("first-steps", area, Map.of()));

		TLObject document = add(area, "Bill", "pending", null);
		assertTrue(visible("document-list", area, Map.of("list", "inbox", "rows", List.of(document))));
		assertTrue(visible("document-list", area, Map.of("list", "inbox", "rows", List.of())));
	}

	/** A missing language model is told once: not where the page says already that it does not answer. */
	public void testMissingModel() throws Exception {
		Map<String, ?> inbox = Map.of("hasModel", false, "hasReading", true);
		Map<String, ?> dossiers = Map.of("hasModel", false);
		assertEquals(true, open("inbox", FilingFixture.area(), Map.of(), "hasReading"));
		assertEquals(true, notice(inbox));
		assertEquals(true, notice(dossiers));

		change("`scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, 'No key')");
		assertEquals(false, notice(inbox));
		assertEquals("Nothing else says it there.", true, notice(dossiers));

		change("`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, true)");
		assertEquals("It is told only that the reading is halted.", true, notice(inbox));
		assertEquals(false, notice(Map.of("hasModel", true)));
	}

	private Object notice(Map<String, ?> values) throws Exception {
		return TLContextManager.inPersonContext(_user, () -> {
			ViewContext page = TestSubDossiers.context();
			// Whether there is a model depends on the keys of the computer.
			for (Map.Entry<String, ?> value : values.entrySet()) {
				ViewChannel channel = new DefaultViewChannel(value.getKey());
				channel.set(value.getValue());
				page.registerChannel(value.getKey(), channel);
			}
			TestSubDossiers.open(page, "first-steps");
			return page.resolveChannel(ChannelRef.parse("notice")).get();
		});
	}

	/** An uploaded file the area has already is refused. */
	public void testUpload() {
		TLObject area = FilingFixture.area();
		BinaryData file = BinaryDataFactory.createBinaryDataWithName(FilingFixture.pdf("Bill 1"), "bill.pdf");
		TLObject document = (TLObject) change("area -> file -> scriniariusUpload($area, null, $file)", area, file);
		assertEquals("bill", document.tValueByName("name"));

		try {
			change("area -> file -> scriniariusUpload($area, null, $file)", area, file);
			fail("The file is there.");
		} catch (RuntimeException ex) {
			assertContains("already has this file: bill", ex.getMessage());
		}
	}

	/** The app is told the area only if there are several. */
	public void testScanMe() {
		TLObject area = FilingFixture.area();
		Map<?, ?> inbox = (Map<?, ?>) FilingFixture.eval(_user, "area -> scriniariusScanMeInbox($area)", area);
		assertEquals("Scriniarius", inbox.get("label"));
		assertEquals(FilingFixture.eval(_user, "area -> objectId($area) + '/inbox'", area), inbox.get("folder"));

		FilingFixture.area("Hidden", FilingFixture.root());
		assertEquals("Scriniarius", label(area));
		TLObject club = FilingFixture.area("Club");
		assertEquals("Scriniarius Archiv", label(area));
		assertEquals("Scriniarius Club", label(club));
	}

	private Object label(TLObject area) {
		return ((Map<?, ?>) FilingFixture.eval(_user, "area -> scriniariusScanMeInbox($area)", area)).get("label");
	}

	private Object count(String type, TLObject area) {
		return FilingFixture.eval(_user, "area -> scriniarius" + type + "Count($area, 1)", area);
	}

	private Object empty(TLObject area) throws Exception {
		return open("document-list", area, Map.of("list", "inbox", "rows", open("inbox", area, Map.of(), "rows")), "empty");
	}

	private Object firstDossier(TLObject area) throws Exception {
		return open("inbox", area, Map.of(), "firstDossier");
	}

	/** The value of a channel of a view that is opened with the given values in others. */
	private Object open(String view, TLObject area, Map<String, ?> values, String channel) throws Exception {
		return TLContextManager.inPersonContext(_user,
			() -> open(view, area, values).resolveChannel(ChannelRef.parse(channel)).get());
	}

	private static ViewContext open(String view, TLObject area, Map<String, ?> values) throws Exception {
		ViewContext page = TestSubDossiers.context();
		TestSubDossiers.open(page, view);
		page.resolveChannel(ChannelRef.parse("area")).set(area);
		for (Map.Entry<String, ?> value : values.entrySet()) {
			page.resolveChannel(ChannelRef.parse(value.getKey())).set(value.getValue());
		}
		return page;
	}

	/** Whether the view offers the command "Scan". */
	private boolean visible(String view, TLObject area, Map<String, ?> values) throws Exception {
		return TLContextManager.inPersonContext(_user, () -> {
			ViewCommandModel scan = TestScanWith.command(open(view, area, values), view, "F2");
			return scan.executability(scan.resolveInput()).isExecutable();
		});
	}

	private TLObject add(TLObject area, String name, String state, String text) {
		return (TLObject) change("""
			area -> name -> state -> text -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, $name)
			  ..set(`scriniarius:Document#fullText`, $text)
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState`.get(`tl.model:TLEnumeration#classifiers`).filter(s -> $s.get(`tl.model:TLClassifier#name`) == $state).singleElement())""",
			area, name, state, text);
	}

	private Object change(String script, Object... arguments) {
		Object result = FilingFixture.change(_user, script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestFirstSteps.class);
	}

}
