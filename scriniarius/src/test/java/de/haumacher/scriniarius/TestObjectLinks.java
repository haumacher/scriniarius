/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.layout.view.channel.ObservingChannel;
import com.top_logic.layout.view.channel.ViewChannel;
import com.top_logic.layout.view.command.ActionArguments;
import com.top_logic.layout.view.navigation.Binding;
import com.top_logic.layout.view.navigation.DisplayTarget;
import com.top_logic.layout.view.navigation.DisplayTargetService;
import com.top_logic.layout.view.navigation.ShowStep;
import com.top_logic.layout.view.navigation.ViewMounts;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * Where links to correspondents, tags, dossiers and documents lead, and the documents on the pages <i>Correspondents</i>
 * and <i>Tags</i>: the targets and the channels of the views, as they are configured.
 */
public class TestObjectLinks extends BasicTestCase {

	private static final String APP = "app.view.xml";

	private Person _user;

	private ViewContext _page;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("object-links-test-user");
		FilingFixture.clearArchive();
		FilingFixture.dossiers(List.of("Home / Power", "Attic / Boat"));
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == "Attic")
			  .foreach(d -> $d.set(`scriniarius:Dossier#closed`, true))""");
		FilingFixture.correspondents(List.of("Power Ltd.", "Insurance Ltd."));
		FilingFixture.tags(List.of("Bill", "Warranty"));
		FilingFixture.documents(List.of(
			document("both", "Power Ltd.", List.of("Bill", "Warranty"), "Home / Power", "Home"),
			document("one", "Power Ltd.", List.of("Bill"), "Home / Power"),
			document("boat", "Insurance Ltd.", List.of(), "Attic / Boat"),
			document("inbox", "Insurance Ltd.", List.of("Bill"))));
		HistoryUtils.updateSessionRevision();
	}

	/** Each view a link leads to is on a page of the application, and has the channels the link writes. */
	public void testTargetsAreReachable() {
		ViewMounts mounts = ViewMounts.forRootView(APP);
		List<DisplayTarget> targets = List.of(target(correspondent("Power Ltd.")), target(tag("Bill")), target(dossier("Home")),
			target(object("Document", "one")), target(payment()), target(object(payment(), "postings", "account")));
		for (DisplayTarget target : targets) {
			for (ShowStep show : target.shows()) {
				assertTrue(show.viewRef(), mounts.isMounted(show.viewRef()));
				for (Binding binding : show.bindings()) {
					assertTrue(show.viewRef() + ": " + binding.channel(),
						mounts.getChannelNames(show.viewRef()).contains(binding.channel()));
				}
			}
		}
	}

	/** The browser tab shows the area of the object first. */
	public void testArea() throws Exception {
		TLObject other = FilingFixture.area("Links");
		FilingFixture.correspondents(other, List.of("Elsewhere Ltd."));
		HistoryUtils.updateSessionRevision();
		TLObject object = correspondent("Elsewhere Ltd.");

		ShowStep first = target(object).first();

		assertEquals(APP, first.viewRef());
		assertEquals(List.of("area"), first.bindings().stream().map(Binding::channel).toList());
		assertEquals(other, inContext(() -> first.bindings().get(0).evaluate(ActionArguments.of(DisplayTargetService.OBJECT, object))));
	}

	/** A document opens in the first of its dossiers by name, or in the inbox. */
	public void testDocument() throws Exception {
		open("dossiers");
		follow(object("Document", "both"));
		assertEquals(dossier("Home"), value("selected"));
		assertEquals(object("Document", "both"), value("opened"));
		assertEquals(object("Document", "both"), value("document"));

		follow(object("Document", "inbox"));
		assertEquals(FilingFixture.area(), value("selected"));
		assertEquals("inbox", value("list"));
		assertEquals(object("Document", "inbox"), value("opened"));
	}

	/** An account leads to the payments of its dossier, a payment opens in that of the account the money came from. */
	public void testPayment() throws Exception {
		TLObject payment = payment();
		open("dossiers");
		follow(payment);
		assertEquals(dossier("Power"), value("selected"));
		assertEquals("payments", value("content"));
		assertEquals(payment, value("openedPayment"));

		follow(object("Document", "one"));
		assertEquals("A document of the same dossier.", "documents", value("content"));
		assertEquals(object("Document", "one"), value("opened"));
		assertNull(value("openedPayment"));

		follow(object(payment, "postings", "account"));
		assertEquals(dossier("Power"), value("selected"));
		assertEquals("payments", value("content"));
		assertNull(value("openedPayment"));
	}

	/** A link to what is selected already closes the document that is open there. */
	public void testLinkToTheSelected() throws Exception {
		open("dossiers");
		follow(object("Document", "one"));
		follow(dossier("Power"));
		assertEquals(dossier("Power"), value("selected"));
		assertNull(value("opened"));

		open("correspondents");
		follow(correspondent("Power Ltd."));
		set("opened", object("Document", "one"));
		follow(correspondent("Power Ltd."));
		assertEquals(correspondent("Power Ltd."), value("selected"));
		assertNull(value("opened"));
	}

	/** The tree has a closed dossier, and a closed one above, only while it is selected. */
	public void testClosedDossier() throws Exception {
		open("dossiers");
		set("showClosed", Boolean.FALSE);
		assertEquals(List.of(), value("shownClosed"));

		follow(dossier("Boat"));
		assertEquals(Set.of(dossier("Attic")), Set.copyOf((Collection<?>) value("shownClosed")));
		assertEquals("The setting of the user stays.", Boolean.FALSE, value("showClosed"));

		set("selected", dossier("Home"));
		assertEquals(List.of(), value("shownClosed"));
	}

	/** The page lists the documents of the selected correspondent, also after one has got another correspondent. */
	public void testDocumentsOfCorrespondent() throws Exception {
		open("correspondents");
		assertEquals(List.of(), titles());

		set("selected", correspondent("Power Ltd."));
		assertEquals(List.of("both", "one"), titles());

		FilingFixture.change(FilingFixture.root(), "d -> c -> $d.set(`scriniarius:Document#correspondent`, $c)",
			object("Document", "one"), correspondent("Insurance Ltd."));
		update();
		assertEquals(List.of("both"), titles());

		set("selected", correspondent("Insurance Ltd."));
		assertEquals(List.of("boat", "inbox", "one"), titles());
	}

	/** The page lists the documents with the selected tag, also after one has lost it. */
	public void testDocumentsOfTag() throws Exception {
		open("tags");
		set("selected", tag("Bill"));
		assertEquals(List.of("both", "inbox", "one"), titles());

		FilingFixture.change(FilingFixture.root(), "d -> $d.set(`scriniarius:Document#tags`, [])", object("Document", "one"));
		update();
		assertEquals(List.of("both", "inbox"), titles());

		set("selected", tag("Warranty"));
		assertEquals(List.of("both"), titles());
	}

	/** Another correspondent or tag shows its own form and list. */
	public void testSelectingAnother() throws Exception {
		for (String page : List.of("correspondents", "tags")) {
			boolean tags = page.equals("tags");
			open(page);
			set("selected", tags ? tag("Bill") : correspondent("Power Ltd."));
			set("selection", object("Document", "one"));
			set("opened", object("Document", "one"));

			set("selected", tags ? tag("Warranty") : correspondent("Insurance Ltd."));
			assertNull(page, value("opened"));
			assertNull(page, value("selection"));
		}
	}

	/** What a document leaves behind when it is moved to another area, and where a link to it leads then. */
	public void testMovedToAnotherArea() throws Exception {
		TLObject other = FilingFixture.area("Links");
		HistoryUtils.updateSessionRevision();
		TLObject document = object("Document", "both");
		open("correspondents");
		set("selected", correspondent("Power Ltd."));

		FilingFixture.change(FilingFixture.root(), "d -> area -> scriniariusMove($d, $area)", document, other);
		update();

		assertEquals(List.of("one"), titles());
		assertEquals(other, inContext(() -> target(document).first().bindings().get(0)
			.evaluate(ActionArguments.of(DisplayTargetService.OBJECT, document))));
		open("dossiers");
		set("area", other);
		follow(document);
		assertEquals("The inbox of the other area.", other, value("selected"));
		assertEquals(document, value("opened"));
	}

	/** An open dossier below a closed one is reached, too. */
	public void testOpenBelowClosed() throws Exception {
		open("dossiers");
		set("showClosed", Boolean.FALSE);
		follow(object("Document", "boat"));
		assertEquals(dossier("Boat"), value("selected"));
		assertEquals(List.of(dossier("Attic")), List.copyOf((Collection<?>) value("shownClosed")));

		set("showClosed", Boolean.TRUE);
		assertEquals(List.of(), value("shownClosed"));
		assertEquals("The document stays open.", object("Document", "boat"), value("opened"));
	}

	private static Map<String, Object> document(String title, String correspondent, List<String> tags, String... dossiers) {
		return Map.of("title", title, "correspondent", correspondent, "tags", tags, "dossiers", List.of(dossiers));
	}

	/** A payment that leaves the account of the dossier "Power" and is open. */
	private static TLObject payment() {
		return (TLObject) FilingFixture.change(FilingFixture.root(), """
			d -> scriniariusAddPayment(from: if($d.get(`scriniarius:Dossier#account`) == null, scriniariusAddAccount($d), $d.get(`scriniarius:Dossier#account`)),
			  amount: 80, date: today())""", dossier("Power"));
	}

	private static TLObject object(TLObject payment, String postings, String account) {
		return (TLObject) ((TLObject) ((Collection<?>) payment.tValueByName(postings)).iterator().next()).tValueByName(account);
	}

	private void open(String view) throws Exception {
		inContext(() -> {
			_page = TestSubDossiers.context();
			TestSubDossiers.open(_page, view);
			channel("area").set(FilingFixture.area());
			return null;
		});
	}

	/** Writes what a link to the object writes into the channels of the open page. */
	private void follow(TLObject object) throws Exception {
		List<ShowStep> shows = target(object).shows();
		inContext(() -> {
			for (Binding binding : shows.get(shows.size() - 1).bindings()) {
				channel(binding.channel()).set(binding.evaluate(ActionArguments.of(DisplayTargetService.OBJECT, object)));
			}
			return null;
		});
	}

	private static DisplayTarget target(TLObject object) {
		DisplayTarget result = DisplayTargetService.getInstance().getTargets().resolveBest(object.tType(), null);
		assertNotNull(object.tType().getName(), result);
		return result;
	}

	private static TLObject correspondent(String name) {
		return object("Correspondent", name);
	}

	private static TLObject tag(String name) {
		return object("Tag", name);
	}

	private static TLObject dossier(String name) {
		return object("Dossier", name);
	}

	private static TLObject object(String type, String name) {
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"name -> all(`scriniarius:" + type + "`).filter(x -> $x.get(`scriniarius:" + type + "#name`) == $name).singleElement()", name);
	}

	private List<String> titles() {
		return ((Collection<?>) value("documents")).stream().map(d -> (String) ((TLObject) d).tValueByName("name")).sorted().toList();
	}

	private Object value(String name) {
		return channel(name).get();
	}

	private void set(String name, Object value) throws Exception {
		inContext(() -> channel(name).set(value));
	}

	private ViewChannel channel(String name) {
		return _page.resolveChannel(ChannelRef.parse(name));
	}

	/** Computes the list again, as the page does when an object it shows has changed. */
	private void update() throws Exception {
		HistoryUtils.updateSessionRevision();
		inContext(() -> {
			ObservingChannel documents = (ObservingChannel) channel("documents");
			documents.attach(null);
			documents.detach();
			return null;
		});
	}

	private <T> T inContext(Callable<T> action) throws Exception {
		return TLContextManager.inPersonContext(_user, action::call);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestObjectLinks.class, DisplayTargetService.Module.INSTANCE);
	}

}
