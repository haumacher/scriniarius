/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.File;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

import junit.framework.Test;

import org.w3c.dom.NodeList;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.access.AgentEndpointPermissions;
import com.top_logic.element.accesstoken.AccessToken;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * The access token made by <i>Connect an assistant</i>, with the script of its dialog.
 */
public class TestConnectAssistant extends BasicTestCase {

	private static final File VIEW = new File("src/main/webapp/WEB-INF/views/scriniarius/connect-assistant.view.xml");

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("connect-assistant-user");
		HistoryUtils.updateSessionRevision();
	}

	/** Reading takes the model and the data, and nothing that changes something. */
	public void testReadOnly() throws Exception {
		assertToken("read", Set.of("model.read", "data.read"));
	}

	/** Changing data takes the right to execute a script as well. */
	public void testReadAndChange() throws Exception {
		assertToken("change", Set.of("model.read", "data.read", "data.write", "script"));
	}

	private void assertToken(String access, Set<String> groups) throws Exception {
		TLObject request = (TLObject) FilingFixture.change(_user, "access -> " + script(), access);
		HistoryUtils.updateSessionRevision();

		AccessToken token = AccessTokens.find((String) request.tValueByName("token"));
		assertNotNull(token);
		assertEquals(groups, AgentEndpointPermissions.groups(token));
		assertEquals("It serves nothing but the assistant.", groups.size(), AccessTokens.permissions(token).size());
		assertEquals(_user, token.getOwner());
		assertNull("It does not expire.", token.getExpiresAt());
		assertEquals(request.tValueByName("name"), token.tValueByName("name"));
	}

	private static String script() throws Exception {
		NodeList functions =
			DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(VIEW).getElementsByTagName("function");
		assertEquals(1, functions.getLength());
		return functions.item(0).getTextContent();
	}

	/** The tests on the services of the filing, and the permissions of access tokens. */
	public static Test suite() {
		return FilingFixture.suite(TestConnectAssistant.class, AccessTokenPermissions.Module.INSTANCE);
	}
}
