/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.layout.view.element.SidebarElement;
import com.top_logic.ai.chat.view.ChatDockElement;
import com.top_logic.ai.chat.view.ChatSelection;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.config.PropertyDescriptor;
import com.top_logic.basic.config.PropertyKind;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.layout.view.ReferenceElement;
import com.top_logic.layout.view.ViewElement;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.layout.view.channel.ChannelBindingConfig;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.layout.view.channel.FeedChannelElement;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * The dock of the assistant over every page, and what a page tells the assistant the user has open.
 */
public class TestChatDock extends BasicTestCase {

	/** The pages of the navigation, with the channels of which the first one holding an object is told. */
	private static final Map<String, String> PAGES = Map.of(
		"scriniarius/inbox", "document,area",
		"scriniarius/open-items", "subject,area",
		"scriniarius/search", "document,area",
		"scriniarius/deadlines", "document,contract,area",
		"scriniarius/dossiers", "openedPayment,payment,opened,document,dossier,area",
		"scriniarius/correspondents", "opened,selected,area",
		"scriniarius/tags", "opened,selected,area",
		"scan/scanners", "selected,area");

	/** What is shown within pages and dialogs or belongs to the administration tells nothing. */
	private static final List<String> SILENT = List.of(
		"admin/admin", "connections",
		"mail/edit-mailbox", "mail/mailboxes",
		"scan/add-page-with", "scan/create-scanner", "scan/create-sftp-access", "scan/find-scanner", "scan/scan-with",
		"scan/sftp-accesses", "scan/sftp-access-password",
		"scriniarius/account-settings", "scriniarius/areas", "scriniarius/assign-documents", "scriniarius/assign-payments", "scriniarius/connect-assistant", "scriniarius/connect-scanme",
		"scriniarius/correspondent", "scriniarius/create-area",
		"scriniarius/create-correspondent", "scriniarius/create-dossier", "scriniarius/create-tag",
		"scriniarius/document", "scriniarius/document-list", "scriniarius/document-table", "scriniarius/dossier", "scriniarius/edit-pages",
		"scriniarius/edited-page", "scriniarius/enter-payment", "scriniarius/file-names", "scriniarius/first-steps",
		"scriniarius/move-document", "scriniarius/move-documents", "scriniarius/no-area",
		"scriniarius/contract-state", "scriniarius/create-contract", "scriniarius/deadline-entry", "scriniarius/deadline-table",
		"scriniarius/edit-contract", "scriniarius/expected-payment", "scriniarius/new-amount",
		"scriniarius/bank-document", "scriniarius/failed-document", "scriniarius/no-parser", "scriniarius/open-item",
		"scriniarius/open-item-entry", "scriniarius/open-item-list", "scriniarius/undecided-candidate", "scriniarius/undecided-line",
		"scriniarius/payment", "scriniarius/payment-entry", "scriniarius/payment-list", "scriniarius/several-documents",
		"scriniarius/several-payments", "scriniarius/split-payment", "scriniarius/split-row",
		"scriniarius/tag", "scriniarius/tag-documents");

	/** The assistant is shown in the one dock of the shell only, and told what the page has open. */
	public void testShell() throws Exception {
		ViewElement.Config app = load("app");

		List<ChatDockElement.Config> docks = find(app, ChatDockElement.Config.class);
		assertEquals(1, docks.size());
		assertEquals("albertOpen", docks.get(0).getOpenChannel().toString());

		List<ReferenceElement.Config> all = assistantViews(app);
		assertEquals("Only the dock shows the assistant.", 1, all.size());
		assertEquals(all, assistantViews(docks.get(0)));
		assertEquals(Map.of("chatSession", "chatSession", "contextObject", "window:pageSelection", "railBadge", "albertBadge",
			"chatShown", "albertOpen"),
			all.get(0).getBindings().stream().collect(Collectors.toMap(ChannelBindingConfig::getChannel, b -> b.getTo().toString())));
	}

	/** The help button leads to the help of the page, not to one of the assistant. */
	public void testNoHelpOfTheAssistant() throws Exception {
		assertNull(load("tl-chat/albert").getHelp());
	}

	/** Each page tells its most specific open object, the area last. */
	public void testPages() throws Exception {
		for (Map.Entry<String, String> page : PAGES.entrySet()) {
			List<FeedChannelElement.Config> feeds = find(load(page.getKey()), FeedChannelElement.Config.class);
			assertEquals(page.getKey(), 1, feeds.size());
			assertEquals(page.getKey(), "window:pageSelection", feeds.get(0).getChannel().toString());
			assertEquals(page.getKey(), page.getValue(),
				feeds.get(0).getInputs().stream().map(ChannelRef::toString).collect(Collectors.joining(",")));
		}
	}

	/** Every page of the navigation is among those above, so that a new one is not forgotten. */
	public void testEveryPageOfTheNavigation() throws Exception {
		Set<String> shown = new TreeSet<>();
		for (SidebarElement.NavItemConfig item : find(load("app"), SidebarElement.NavItemConfig.class)) {
			for (ReferenceElement.Config reference : find(item, ReferenceElement.Config.class)) {
				shown.add(reference.getView().toString().replaceFirst("^/?(WEB-INF/views/)?", "").replace(".view.xml", ""));
			}
		}
		shown.remove("scriniarius/no-area");
		assertTrue("Pages: " + shown, shown.containsAll(PAGES.keySet()));
		shown.removeAll(PAGES.keySet());
		shown.removeIf(view -> view.startsWith("admin/"));
		assertEquals("Pages that tell the assistant nothing.", Set.of(), shown);
	}

	/** A dialog and an embedded view leave alone what the page tells. */
	public void testSilentViews() throws Exception {
		for (String view : SILENT) {
			assertEquals(view, List.of(), find(load(view), FeedChannelElement.Config.class));
		}
	}

	/** The assistant is told type, identifier and name, and nothing of an object the user may not see. */
	public void testDescription() {
		FilingFixture.clearArchive();
		Person member = FilingFixture.account("chat-dock-test-member");
		Person stranger = FilingFixture.account("chat-dock-test-stranger");
		TLObject area = FilingFixture.area("Closed", member);
		TLObject document = (TLObject) FilingFixture.change(FilingFixture.root(), """
			area -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, "Secret contract")""", area);

		String told = describe(member, document);
		assertTrue(told, told.contains("\"_type\":\"scriniarius:Document\""));
		assertTrue(told, told.contains("\"_display\":\"Secret contract\""));
		assertTrue(told, told.contains("\"_tid\":\""));

		assertEquals("{\"_hidden\":true}", describe(stranger, document));
		assertEquals("{\"_hidden\":true}", describe(stranger, area));
	}

	private static String describe(Person user, TLObject object) {
		return TLContextManager.inPersonContext(user,
			() -> ChatSelection.describe(object, MetaLabelProvider.INSTANCE::getLabel));
	}

	private static List<ReferenceElement.Config> assistantViews(ConfigurationItem root) {
		return find(root, ReferenceElement.Config.class).stream()
			.filter(reference -> reference.getView().toString().contains("albert")).toList();
	}

	/** Instantiates the view, which reports its errors, and gives its configuration with all overlays. */
	private static ViewElement.Config load(String view) throws Exception {
		String path = ViewLoader.VIEW_BASE_PATH + view + ".view.xml";
		assertNotNull(ViewLoader.loadView(path));
		return ViewLoader.loadConfig(path);
	}

	/** The parts of the given type in a configuration, at any depth. */
	static <T> List<T> find(ConfigurationItem root, Class<T> type) {
		List<T> result = new ArrayList<>();
		collect(root, type, result);
		return result;
	}

	private static <T> void collect(Object value, Class<T> type, List<T> result) {
		if (value instanceof Collection<?> values) {
			values.forEach(element -> collect(element, type, result));
		} else if (value instanceof Map<?, ?> map) {
			collect(map.values(), type, result);
		} else if (value instanceof ConfigurationItem item) {
			if (type.isInstance(item)) {
				result.add(type.cast(item));
			}
			for (PropertyDescriptor property : item.descriptor().getProperties()) {
				PropertyKind kind = property.kind();
				if (kind == PropertyKind.ITEM || kind == PropertyKind.LIST || kind == PropertyKind.ARRAY
					|| kind == PropertyKind.MAP) {
					collect(item.value(property), type, result);
				}
			}
		}
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestChatDock.class);
	}

}
