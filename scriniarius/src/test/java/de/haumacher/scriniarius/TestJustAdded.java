/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Callable;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.layout.view.channel.ObservingChannel;
import com.top_logic.layout.view.channel.ViewChannel;
import com.top_logic.layout.view.command.ViewCommandModel;
import com.top_logic.layout.view.element.TableElement;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * The switch <i>Just added</i> of the inbox: which documents it adds to the list, and what the commands above the list act on.
 */
public class TestJustAdded extends BasicTestCase {

	/** The channels the page hands to the list. */
	private static final List<String> BOUND = List.of("area", "rows", "list", "inbox", "justAdded", "selection", "displayed");

	private Person _user;

	private TLObject _area;

	private TLObject _other;

	private ViewContext _page;

	private ViewContext _list;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("just-added-test-user");
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
		_other = FilingFixture.area("Club");
		FilingFixture.dossiers(_area, List.of("Home", "Work"));
		FilingFixture.dossiers(_other, List.of("Members"));
		HistoryUtils.updateSessionRevision();
		inContext(() -> {
			_page = TestSubDossiers.context();
			TestSubDossiers.open(_page, "inbox");
			channel("area").set(_area);
			_list = TestSubDossiers.context();
			for (String name : BOUND) {
				_list.registerChannel(name, channel(name));
			}
			TestSubDossiers.open(_list, "document-list");
			return null;
		});
	}

	/** Yesterday begins at midnight where the user is, also when the clocks change and at the turn of the year. */
	public void testStartOfYesterday() {
		assertYesterday("2026-05-04T00:00+02:00[Europe/Berlin]", "2026-05-05T00:00+02:00[Europe/Berlin]");
		assertYesterday("2026-05-04T00:00+02:00[Europe/Berlin]", "2026-05-05T23:59:59.999+02:00[Europe/Berlin]");
		assertYesterday("2026-05-05T00:00+02:00[Europe/Berlin]", "2026-05-06T00:00+02:00[Europe/Berlin]");
		assertYesterday("2025-12-31T00:00+01:00[Europe/Berlin]", "2026-01-01T12:00+01:00[Europe/Berlin]");
		// Clocks change in the night to the 29th of March and to the 25th of October.
		assertYesterday("2026-03-28T00:00+01:00[Europe/Berlin]", "2026-03-29T00:30+01:00[Europe/Berlin]");
		assertYesterday("2026-03-29T00:00+01:00[Europe/Berlin]", "2026-03-30T00:30+02:00[Europe/Berlin]");
		assertYesterday("2026-10-25T00:00+02:00[Europe/Berlin]", "2026-10-26T23:30+01:00[Europe/Berlin]");
		// The same moment is another day elsewhere.
		assertYesterday("2026-05-04T00:00+09:00[Asia/Tokyo]", "2026-05-05T01:00+09:00[Asia/Tokyo]");
		assertYesterday("2026-05-03T00:00-04:00[America/New_York]", "2026-05-04T12:00-04:00[America/New_York]");
	}

	private void assertYesterday(String expected, String now) {
		ZonedDateTime time = ZonedDateTime.parse(now);
		Object start = TLContextManager.inPersonContext(_user, () -> {
			ThreadContext context = ThreadContext.getThreadContext();
			TimeZone before = context.getCurrentTimeZone();
			context.setCurrentTimeZone(TimeZone.getTimeZone(time.getZone()));
			try {
				return FilingFixture.evalHere("now -> scriniariusStartOfYesterday($now)", Date.from(time.toInstant()));
			} finally {
				context.setCurrentTimeZone(before);
			}
		});
		assertEquals(now, Date.from(ZonedDateTime.parse(expected).toInstant()), start);
	}

	/** What was added today or yesterday is listed whether it is filed or not, what is in the inbox whenever it was added. */
	public void testDocuments() throws Exception {
		for (int days = 0; days <= 2; days++) {
			add(_area, "filed " + days, days, "Home");
			add(_area, "loose " + days, days);
			add(_other, "elsewhere " + days, days, "Members");
		}
		refresh();
		assertEquals("Off at first.", List.of("loose 0", "loose 1", "loose 2"), rows());

		toggle();
		assertEquals(List.of("filed 0", "filed 1", "loose 0", "loose 1", "loose 2"), rows());

		set("area", _other);
		assertEquals(List.of("elsewhere 0", "elsewhere 1"), rows());

		set("area", _area);
		toggle();
		assertEquals(List.of("loose 0", "loose 1", "loose 2"), rows());
	}

	/** A document filed while it is listed stays, also an old one. Listing anew leaves out the old one. */
	public void testFiledWhileListed() throws Exception {
		TLObject recent = add(_area, "recent", 0);
		TLObject old = add(_area, "old", 30);
		add(_area, "waiting", 30);
		refresh();
		toggle();

		file(recent, "Home");
		file(old, "Work");
		refresh();
		assertEquals(List.of("old", "recent", "waiting"), rows());
		refresh();
		assertEquals(List.of("old", "recent", "waiting"), rows());

		toggle();
		assertEquals(List.of("waiting"), rows());
		toggle();
		assertEquals(List.of("recent", "waiting"), rows());
	}

	/** A listed document that is deleted or moved to another area goes. */
	public void testGone() throws Exception {
		TLObject deleted = add(_area, "deleted", 30);
		TLObject moved = add(_area, "moved", 30);
		refresh();
		toggle();
		file(deleted, "Home");
		file(moved, "Home");
		refresh();
		assertEquals(List.of("deleted", "moved"), rows());

		FilingFixture.change(_user, "d -> $d.delete()", deleted);
		FilingFixture.change(_user, "d -> area -> scriniariusMove($d, $area)", moved, _other);
		refresh();
		assertEquals(List.of(), rows());
	}

	/** A document taken back after it was deleted was not added then, but when it came in. */
	public void testRestored() throws Exception {
		TLObject recent = add(_area, "recent", 1, "Home");
		TLObject old = add(_area, "old", 30, "Work");
		refresh();
		toggle();
		assertEquals(List.of("recent"), rows());

		FilingFixture.change(_user, "docs -> $docs.foreach(d -> $d.delete())", List.of(recent, old));
		refresh();
		assertEquals(List.of(), rows());

		// What was deleted together comes back together.
		FilingFixture.change(_user, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
		refresh();
		assertEquals(List.of("Work"), dossiers(document("old")));
		assertEquals(List.of("Home"), dossiers(document("recent")));
		assertEquals(List.of("recent"), rows());
	}

	/** The switch is remembered for the user. */
	public void testRemembered() throws Exception {
		inContext(() -> {
			for (Boolean value : List.of(true, false)) {
				channel("justAdded").set(value);
				ViewContext later = TestSubDossiers.context();
				TestSubDossiers.open(later, "inbox");
				assertEquals(value, later.resolveChannel(ChannelRef.parse("justAdded")).get());
			}
			return null;
		});
	}

	/** An inbox where all is filed offers the switch, and says so only while nothing was added since yesterday. */
	public void testNothingToFile() throws Exception {
		assertEquals("start", listChannel("empty"));
		assertFalse("Nothing to list.", toggleVisible());

		add(_area, "old", 2, "Home");
		refresh();
		assertEquals("filed", listChannel("empty"));
		assertTrue(toggleVisible());
		toggle();
		assertEquals("filed", listChannel("empty"));
		assertEquals(true, channel("alone").get());
		assertTrue(toggleVisible());

		add(_area, "new", 1, "Home");
		refresh();
		assertNull(listChannel("empty"));
		assertEquals(false, channel("alone").get());
		assertEquals(List.of("new"), rows());
	}

	/** The page "Dossiers" shows the inbox without the switch. */
	public void testDossiers() throws Exception {
		add(_area, "loose", 0);
		_list = TestSubDossiers.context();
		_list.registerChannel("area", channel("area"));
		inContext(() -> {
			TestSubDossiers.open(_list, "document-list");
			_list.resolveChannel(ChannelRef.parse("list")).set("inbox");
			return null;
		});
		assertFalse(toggleVisible());
	}

	/** Switched off, what is not listed any more is not selected either; the rest of the selection stays. */
	public void testSelection() throws Exception {
		add(_area, "filed", 0, "Home");
		add(_area, "loose", 0);
		add(_area, "second", 0);
		refresh();
		TLObject filed = document("filed");
		TLObject loose = document("loose");
		TLObject second = document("second");

		set("selection", loose);
		toggle();
		assertEquals(loose, channel("selection").get());
		toggle();
		assertEquals(loose, channel("selection").get());

		toggle();
		set("selection", filed);
		toggle();
		assertNull(channel("selection").get());

		toggle();
		set("selection", new LinkedHashSet<>(List.of(filed, loose)));
		toggle();
		assertEquals(loose, channel("selection").get());

		toggle();
		set("selection", new LinkedHashSet<>(List.of(filed, loose, second)));
		toggle();
		assertEquals(Set.of(loose, second), channel("selection").get());
		assertEquals(List.of("loose", "second"), rows());
	}

	/** "File all again" keeps to the documents of the inbox: one the filing has placed stays where it is, though no mark fits. */
	public void testFileAllAgain() throws Exception {
		TLObject filed = add(_area, "filed", 0, "Home");
		TLObject loose = add(_area, "loose", 0);
		FilingFixture.mark(_area, "Work", "4711", null);
		for (TLObject document : List.of(filed, loose)) {
			FilingFixture.change(_user, """
				d -> {
				  $d.set(`scriniarius:Document#fullText`, "Number 4711");
				  $d.set(`scriniarius:Document#filedDossiers`, $d.get(`scriniarius:Document#dossiers`));
				}""", document);
		}
		refresh();
		toggle();

		run("scriniariusPlaceAll");

		refresh();
		assertEquals(List.of("Home"), dossiers(filed));
		assertEquals(List.of("Work"), dossiers(loose));
		assertEquals("To see where it went.", List.of("filed", "loose"), rows());
		assertFalse("The inbox is empty.", inContext(() -> {
			ViewCommandModel command = TestSubDossiers.command(_list, "scriniariusPlaceAll");
			return command.executability(command.resolveInput()).isVisible();
		}));
	}

	/** The user arranges the two tables apart. */
	public void testTables() throws Exception {
		List<TableElement.Config> tables = TestChatDock.find(
			ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + "scriniarius/document-table.view.xml"), TableElement.Config.class);
		assertEquals(List.of("", "just-added"), tables.stream().map(TableElement.Config::getPersonalizationKey).sorted().toList());
	}

	/** Computes the channels again, as the open page does when a document has changed. */
	private void refresh() throws Exception {
		HistoryUtils.updateSessionRevision();
		inContext(() -> {
			for (String name : List.of("inbox", "added", "rows")) {
				recompute(channel(name));
			}
			for (String name : List.of("ownRows", "empty")) {
				recompute(_list.resolveChannel(ChannelRef.parse(name)));
			}
			return null;
		});
	}

	private static void recompute(ViewChannel channel) {
		((ObservingChannel) channel).attach(null);
		((ObservingChannel) channel).detach();
	}

	private void toggle() throws Exception {
		run("!$justAdded");
	}

	private boolean toggleVisible() throws Exception {
		return inContext(() -> {
			ViewCommandModel command = TestSubDossiers.command(_list, "!$justAdded");
			return command.executability(command.resolveInput()).isVisible();
		});
	}

	private void run(String script) throws Exception {
		inContext(() -> {
			ViewCommandModel command = TestSubDossiers.command(_list, script);
			command.execute(command.resolveInput());
			return null;
		});
	}

	private void set(String channel, Object value) throws Exception {
		inContext(() -> channel(channel).set(value));
	}

	private ViewChannel channel(String name) {
		return _page.resolveChannel(ChannelRef.parse(name));
	}

	private Object listChannel(String name) {
		return _list.resolveChannel(ChannelRef.parse(name)).get();
	}

	private List<String> rows() {
		return ((Collection<?>) channel("rows").get()).stream().map(d -> (String) ((TLObject) d).tValueByName("name")).sorted().toList();
	}

	private TLObject document(String name) {
		return (TLObject) FilingFixture.eval(_user,
			"name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).singleElement()", name);
	}

	private List<?> dossiers(TLObject document) {
		return new ArrayList<>((Collection<?>) FilingFixture.eval(_user,
			"d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`))", document));
	}

	/** Creates a document that was added at the beginning of the day the given number of days ago. */
	private TLObject add(TLObject area, String name, int days, String... dossiers) {
		ZoneId zone = TLContextManager.inPersonContext(_user, () -> ThreadContext.getTimeZone().toZoneId());
		Instant added = LocalDate.now(zone).minusDays(days).atStartOfDay(zone).toInstant();
		TLObject document = (TLObject) FilingFixture.change(_user, """
			area -> name -> added -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, $name)
			  ..set(`scriniarius:Document#addedBefore`, $added)""", area, name, Date.from(added));
		if (dossiers.length > 0) {
			file(document, dossiers);
		}
		return document;
	}

	private void file(TLObject document, String... dossiers) {
		FilingFixture.change(_user, """
			document -> names -> $document.set(`scriniarius:Document#dossiers`,
			  $document.get(`scriniarius:Document#area`).get(`scriniarius:Area#dossiers`)
			    .filter(d -> $names.containsElement($d.get(`scriniarius:Dossier#name`))))""", document, Arrays.asList(dossiers));
	}

	private <T> T inContext(Callable<T> action) throws Exception {
		return TLContextManager.inPersonContext(_user, action::call);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestJustAdded.class);
	}

}
