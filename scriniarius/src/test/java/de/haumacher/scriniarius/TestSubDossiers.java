/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.config.DefaultInstantiationContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.react.DefaultReactContext;
import com.top_logic.layout.react.servlet.SSEUpdateQueue;
import com.top_logic.layout.react.window.ReactWindowRegistry;
import com.top_logic.layout.view.DefaultViewContext;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.ViewElement;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.layout.view.channel.ChannelConfig;
import com.top_logic.layout.view.channel.ChannelFactory;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.layout.view.channel.ObservingChannel;
import com.top_logic.layout.view.channel.ViewChannel;
import com.top_logic.layout.view.command.GenericViewCommand;
import com.top_logic.layout.view.command.ViewCommand;
import com.top_logic.layout.view.command.ViewCommandModel;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * The switch <i>With sub-dossiers</i> of the page <i>Dossiers</i>: the channels of its views and the commands above
 * the list, as they are configured.
 */
public class TestSubDossiers extends BasicTestCase {

	/** The channels the page hands to the list. */
	private static final List<String> BOUND = List.of("area", "rows", "list", "dossier", "withSub", "hasSub");

	private Person _user;

	private ViewContext _page;

	private ViewContext _list;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("sub-dossiers-test-user");
		FilingFixture.clearArchive();
		FilingFixture.dossiers(List.of("Home / Power / 2026", "Home / Garden", "Home / Sold / Boat", "Taxes / Past", "Attic / Old"));
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Dossier`).filter(d -> ["Sold", "Old"].containsElement($d.get(`scriniarius:Dossier#name`)))
			  .foreach(d -> $d.set(`scriniarius:Dossier#closed`, true))""");
		FilingFixture.documents(List.of(
			document("home", "Home"),
			document("both", "Home", "Home / Power"),
			document("two", "Home / Power / 2026", "Home / Garden"),
			document("sold", "Home / Sold"),
			document("boat", "Home / Sold / Boat"),
			document("past", "Taxes / Past"),
			document("inbox")));
		HistoryUtils.updateSessionRevision();

		inContext(() -> {
			_page = context();
			open(_page, "dossiers");
			set("area", FilingFixture.area());
			set("showClosed", Boolean.FALSE);
			_list = context();
			for (String name : BOUND) {
				_list.registerChannel(name, channel(name));
			}
			open(_list, "document-list");
			return null;
		});
	}

	/** A dossier shows its own documents; on request those below it, at any depth, each once. */
	public void testWithSubDossiers() throws Exception {
		select("Home");
		assertEquals(List.of("both", "home"), rows());

		toggle();
		assertEquals(List.of("both", "home", "two"), rows());

		toggle();
		assertEquals(List.of("both", "home"), rows());
	}

	/** A closed sub-dossier counts, with what is below it, only while the tree shows it. */
	public void testClosed() throws Exception {
		select("Home");
		toggle();
		set("showClosed", Boolean.TRUE);
		assertEquals(List.of("boat", "both", "home", "sold", "two"), rows());

		set("showClosed", Boolean.FALSE);
		assertEquals(List.of("both", "home", "two"), rows());
	}

	/** There is a switch only for a dossier with sub-dossiers in the tree. */
	public void testSwitchOffered() throws Exception {
		assertFalse(toggleVisible());
		select("Home");
		assertTrue(toggleVisible());
		select("Garden");
		assertFalse(toggleVisible());
		select("Attic");
		assertFalse(toggleVisible());
		set("showClosed", Boolean.TRUE);
		assertTrue(toggleVisible());

		set("selected", FilingFixture.area());
		assertFalse(toggleVisible());
		assertEquals(List.of("inbox"), rows());
	}

	/** Another dossier switches it off, and at no moment are the documents below that one computed. */
	public void testOtherDossier() throws Exception {
		select("Home");
		toggle();
		List<List<String>> computed = new ArrayList<>();
		channel("rows").addListener((sender, oldValue, newValue) -> computed.add(titles(newValue)));

		select("Taxes");

		assertEquals(Boolean.FALSE, channel("withSub").get());
		assertEquals(List.of(List.of()), computed);
		select("Home");
		assertEquals(List.of("both", "home"), rows());
	}

	/** The address names the selected dossier, and nothing for the inbox or without a selection. */
	public void testAddress() throws Exception {
		assertNull(channel("dossierId").get());
		select("Garden");
		TLObject garden = (TLObject) channel("selected").get();
		String id = (String) FilingFixture.eval(_user, "d -> objectId($d)", garden);
		assertEquals(id, channel("dossierId").get());
		set("selected", FilingFixture.area());
		assertNull(channel("dossierId").get());

		set("dossierId", id);
		assertEquals(garden, channel("selected").get());
		assertEquals(List.of("two"), rows());
		// Also a closed one, whether the tree shows it or not.
		TLObject sold = (TLObject) FilingFixture.eval(_user,
			"all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Sold').singleElement()");
		set("dossierId", FilingFixture.eval(_user, "d -> objectId($d)", sold));
		assertEquals(sold, channel("selected").get());
		assertEquals(List.of("sold"), rows());
	}

	/** An address that names no dossier of the area shown selects nothing. */
	public void testUnusableAddress() throws Exception {
		TLObject closed = FilingFixture.area("Closed", FilingFixture.account("sub-dossiers-test-other"));
		TLObject company = FilingFixture.area("Company");
		FilingFixture.dossiers(closed, List.of("Secret"));
		FilingFixture.dossiers(company, List.of("Staff"));
		HistoryUtils.updateSessionRevision();
		for (String id : List.of("unknown", "4711", idOf("Secret"), idOf("Staff"))) {
			select("Garden");
			set("dossierId", id);
			assertNull(id, channel("selected").get());
			assertNull(id, channel("dossierId").get());
		}

		set("area", company);
		set("dossierId", idOf("Staff"));
		assertEquals("Staff", ((TLObject) channel("selected").get()).tValueByName("name"));
	}

	private static String idOf(String dossier) {
		return (String) FilingFixture.eval(FilingFixture.root(),
			"name -> objectId(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement())", dossier);
	}

	/** Opening a document and going back leaves the switch as it is. */
	public void testOpenDocument() throws Exception {
		select("Home");
		toggle();
		set("opened", ((Collection<?>) channel("rows").get()).iterator().next());
		set("opened", null);

		assertEquals(Boolean.TRUE, channel("withSub").get());
		assertEquals(List.of("both", "home", "two"), rows());
	}

	/** The commands act on what is selected and displayed. Opening a document leaves the selection, another dossier does not. */
	public void testSelection() throws Exception {
		select("Home");
		toggle();
		List<?> rows = List.copyOf((Collection<?>) channel("rows").get());
		set("displayed", rows.subList(1, 3));

		set("selection", rows.get(1));
		assertEquals(rows.get(1), channel("document").get());
		assertEquals(rows.subList(1, 2), channel("chosen").get());

		set("selection", Set.copyOf(rows));
		assertNull("Several are no document.", channel("document").get());
		assertEquals("Without the one a filter hides.", rows.subList(1, 3), channel("chosen").get());

		set("opened", rows.get(0));
		set("opened", null);
		assertEquals(Set.copyOf(rows), channel("selection").get());

		set("opened", rows.get(0));
		select("Garden");
		assertNull(channel("selection").get());
		assertNull(channel("opened").get());
	}

	/** "File all again" acts on the documents of the dossier itself, also while those below are listed. */
	public void testFileAllAgain() throws Exception {
		// Without marks, whatever the filing has placed goes to the inbox when it is filed again.
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Document`).foreach(d -> {
			  $d.set(`scriniarius:Document#fullText`, "Text");
			  $d.set(`scriniarius:Document#filedDossiers`, $d.get(`scriniarius:Document#dossiers`));
			})""");
		HistoryUtils.updateSessionRevision();
		select("Home");
		toggle();

		run("scriniariusPlaceAll");

		assertEquals(List.of("both", "home", "inbox"), titles(FilingFixture.eval(FilingFixture.root(),
			"area -> scriniariusInbox($area)", FilingFixture.area())));
		assertEquals("The switch stays on, the documents below are still there.", List.of("two"), rows());
	}

	/** In the inbox, "File all again" acts on what is listed. */
	public void testFileInboxAgain() throws Exception {
		FilingFixture.mark("Home / Garden", "4711", null);
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == "inbox")
			  .foreach(d -> $d.set(`scriniarius:Document#fullText`, "Number 4711"))""");
		HistoryUtils.updateSessionRevision();
		set("selected", FilingFixture.area());

		run("scriniariusPlaceAll");

		select("Garden");
		assertEquals(List.of("inbox", "two"), rows());
	}

	private static Map<String, Object> document(String title, String... dossiers) {
		return Map.of("title", title, "dossiers", List.of(dossiers), "tags", List.of());
	}

	private void select(String dossier) throws Exception {
		set("selected", FilingFixture.eval(FilingFixture.root(),
			"name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement()", dossier));
	}

	private void set(String channel, Object value) throws Exception {
		inContext(() -> channel(channel).set(value));
	}

	private ViewChannel channel(String name) {
		return _page.resolveChannel(ChannelRef.parse(name));
	}

	private List<String> rows() {
		return titles(channel("rows").get());
	}

	/** The titles of the documents, sorted, each as often as it is listed. */
	private static List<String> titles(Object documents) {
		return ((Collection<?>) documents).stream().map(d -> (String) ((TLObject) d).tValueByName("name")).sorted().toList();
	}

	private void toggle() throws Exception {
		run("!$withSub");
	}

	private boolean toggleVisible() throws Exception {
		return inContext(() -> {
			ViewCommandModel command = command("!$withSub");
			return command.executability(command.resolveInput()).isVisible();
		});
	}

	private void run(String script) throws Exception {
		inContext(() -> {
			ViewCommandModel command = command(script);
			command.execute(command.resolveInput());
			return null;
		});
		HistoryUtils.updateSessionRevision();
		inContext(() -> {
			// Computes the list again, as the page does when an object it shows has changed.
			ObservingChannel rows = (ObservingChannel) channel("rows");
			rows.attach(null);
			rows.detach();
			return null;
		});
	}

	private ViewCommandModel command(String script) throws Exception {
		return command(_list, script);
	}

	/** The command above the list whose configuration contains the given script. */
	static ViewCommandModel command(ViewContext list, String script) throws Exception {
		List<GenericViewCommand.Config> commands = TestChatDock.find(view("document-list"), GenericViewCommand.Config.class)
			.stream().filter(config -> config.toString().contains(script)).toList();
		assertEquals(1, commands.size());
		GenericViewCommand.Config config = commands.get(0);
		DefaultInstantiationContext problems = new DefaultInstantiationContext(TestSubDossiers.class);
		ViewCommand command = problems.getInstance(config);
		problems.checkErrors();
		return ViewCommandModel.forCommand(list, command, config);
	}

	private static ViewElement.Config view(String name) throws Exception {
		return ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + "scriniarius/" + name + ".view.xml");
	}

	static ViewContext context() {
		return new DefaultViewContext(new DefaultReactContext("", "sub-dossiers-test", new SSEUpdateQueue(),
			new ReactWindowRegistry("sub-dossiers-test")));
	}

	/** Creates the channels of the view that are not given, and binds them in their order, as the view does. */
	static void open(ViewContext context, String view) throws Exception {
		DefaultInstantiationContext problems = new DefaultInstantiationContext(TestSubDossiers.class);
		List<Runnable> bindings = new ArrayList<>();
		for (ChannelConfig config : view(view).getChannels()) {
			if (context.hasChannel(config.getName())) {
				continue;
			}
			ChannelFactory factory = problems.getInstance(config);
			ViewChannel channel = factory.createChannel(context);
			context.registerChannel(config.getName(), channel);
			bindings.add(() -> factory.bindChannel(context, channel));
		}
		problems.checkErrors();
		bindings.forEach(Runnable::run);
	}

	private <T> T inContext(Callable<T> action) throws Exception {
		return TLContextManager.inPersonContext(_user, action::call);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestSubDossiers.class);
	}

}
