/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.List;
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
import com.top_logic.layout.view.command.ViewCommand;
import com.top_logic.layout.view.command.ViewCommandModel;
import com.top_logic.layout.view.command.ViewCommands;
import com.top_logic.layout.view.element.ValueInputElement;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * Each browser tab of a user shows an area of its own: the channels of the application shell and the choice in its
 * header, as they are configured.
 */
public class TestAreaPerTab extends BasicTestCase {

	private Person _user;

	private Person _other;

	private TLObject _company;

	private TLObject _family;

	private TLObject _sports;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("area-per-tab-test-user");
		_other = FilingFixture.account("area-per-tab-test-other");
		FilingFixture.clearArchive();
		change("all(`scriniarius:Area`).delete()");
		_company = FilingFixture.area("Company");
		_family = FilingFixture.area("Family");
		_sports = FilingFixture.area("Sports");
		HistoryUtils.updateSessionRevision();
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.clearArchive();
		super.tearDown();
	}

	/** The choice in the header switches its tab only, and is what a new one begins with. */
	public void testChoice() throws Exception {
		ViewContext first = tab();
		ViewContext second = tab();
		assertEquals(_company, area(first));

		choose(first, _family);
		choose(second, _sports);
		update(first, second);
		assertEquals(_family, area(first));
		assertEquals(_family, value(first, "pickedArea"));
		assertEquals(_sports, area(second));
		assertEquals(_sports, area(tab()));

		choose(first, _company);
		update(first, second);
		assertEquals(_sports, area(second));
		assertEquals(_company, area(tab()));
	}

	/** A change of any area, also of the one shown, leaves each tab with its own. */
	public void testChangedArea() throws Exception {
		ViewContext first = tab();
		choose(first, _family);
		ViewContext second = tab();
		choose(second, _sports);

		change("area -> $area.set(`scriniarius:Area#name`, 'Archive')", _company);
		change("area -> $area.set(`scriniarius:Area#name`, 'Zoo')", _family);
		TLObject added = FilingFixture.area("Added");
		update(first, second);

		assertEquals(_family, area(first));
		assertEquals(_sports, area(second));
		assertTrue(((List<?>) value(first, "areas")).contains(added));
	}

	/** Without its area, a tab shows the first one by name; the others are left alone. */
	public void testAreaGone() throws Exception {
		ViewContext first = tab();
		choose(first, _sports);
		ViewContext second = tab();
		choose(second, _family);

		change("area -> $area.delete()", _sports);
		update(first, second);
		assertEquals(_company, area(first));
		assertEquals(_company, value(first, "pickedArea"));
		assertEquals(_family, area(second));

		change("area -> other -> $area.set(`scriniarius:Area#members`, [$other])", _family, _other);
		update(first, second);
		assertEquals(_company, area(first));
		assertEquals("No access any more.", _company, area(second));
	}

	/** The address names the area shown. One that names another opens it in this tab only, and is no choice. */
	public void testAddress() throws Exception {
		ViewContext tab = tab();
		choose(tab, _family);
		assertEquals(id(_family), value(tab, "areaId"));
		ViewContext other = tab();

		address(tab, id(_sports));
		update(tab, other);
		assertEquals(_sports, area(tab));
		assertEquals(_sports, value(tab, "pickedArea"));
		assertEquals(id(_sports), value(tab, "areaId"));
		assertEquals(_family, area(other));
		assertEquals("Not remembered.", _family, area(tab()));

		TLObject closed = FilingFixture.area("Closed", _other);
		HistoryUtils.updateSessionRevision();
		for (String id : new String[] { id(closed), "unknown", "4711", "", null }) {
			address(tab, id);
			assertEquals(id, _sports, area(tab));
			assertEquals(id, id(_sports), value(tab, "areaId"));
		}
	}

	private void address(ViewContext tab, String id) throws Exception {
		inContext(() -> channel(tab, "areaId").set(id));
	}

	private static String id(TLObject area) {
		return (String) FilingFixture.eval(FilingFixture.root(), "area -> objectId($area)", area);
	}

	/** The first area that appears is shown without a reload. */
	public void testFirstArea() throws Exception {
		change("all(`scriniarius:Area`).delete()");
		HistoryUtils.updateSessionRevision();
		ViewContext tab = tab();
		assertNull(area(tab));

		TLObject created = FilingFixture.area("Created");
		update(tab);
		assertEquals(created, area(tab));
		assertEquals(created, value(tab, "pickedArea"));
	}

	private static TLObject area(ViewContext tab) {
		return (TLObject) value(tab, "area");
	}

	private static Object value(ViewContext tab, String channel) {
		return channel(tab, channel).get();
	}

	private static ViewChannel channel(ViewContext tab, String name) {
		return tab.resolveChannel(ChannelRef.parse(name));
	}

	/** Picks an area in the header. */
	private void choose(ViewContext tab, TLObject area) throws Exception {
		List<ValueInputElement.Config> inputs = TestChatDock.find(app(), ValueInputElement.Config.class).stream()
			.filter(config -> config.toString().contains("scriniariusChooseArea")).toList();
		assertEquals(1, inputs.size());
		ValueInputElement.Config config = inputs.get(0);
		inContext(() -> {
			channel(tab, "pickedArea").set(area);
			DefaultInstantiationContext problems = new DefaultInstantiationContext(TestAreaPerTab.class);
			ViewCommand command = ViewCommands.instantiate(problems, config.getOnSubmit(), config.getOnSubmitAs());
			problems.checkErrors();
			ViewCommandModel.forCommand(tab, command, (ViewCommand.Config) config.getOnSubmit(), config.getOnSubmitAs())
				.execute(area);
			return null;
		});
		HistoryUtils.updateSessionRevision();
	}

	/** Computes what observes objects again, as an open page does when they have changed. */
	private void update(ViewContext... tabs) throws Exception {
		HistoryUtils.updateSessionRevision();
		inContext(() -> {
			for (ViewContext tab : tabs) {
				for (ChannelConfig config : app().getChannels()) {
					if (channel(tab, config.getName()) instanceof ObservingChannel channel) {
						channel.attach(null);
						channel.detach();
					}
				}
			}
			return null;
		});
	}

	/** Opens the application in a new browser tab: creates the channels of the shell and binds them in their order. */
	private ViewContext tab() throws Exception {
		return inContext(() -> {
			ViewContext tab = new DefaultViewContext(new DefaultReactContext("", "area-per-tab-test", new SSEUpdateQueue(),
				new ReactWindowRegistry("area-per-tab-test")));
			DefaultInstantiationContext problems = new DefaultInstantiationContext(TestAreaPerTab.class);
			List<Runnable> bindings = new ArrayList<>();
			for (ChannelConfig config : app().getChannels()) {
				ChannelFactory factory = problems.getInstance(config);
				ViewChannel channel = factory.createChannel(tab);
				tab.registerChannel(config.getName(), channel);
				bindings.add(() -> factory.bindChannel(tab, channel));
			}
			problems.checkErrors();
			bindings.forEach(Runnable::run);
			return tab;
		});
	}

	private static ViewElement.Config app() throws Exception {
		return ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + "app.view.xml");
	}

	private static Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.change(FilingFixture.root(), script, arguments);
	}

	private <T> T inContext(Callable<T> action) throws Exception {
		return TLContextManager.inPersonContext(_user, action::call);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestAreaPerTab.class);
	}

}
