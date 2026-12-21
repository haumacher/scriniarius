/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scriniarius;

import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.knowledge.wrap.person.Person;

/**
 * The temporary function {@code scriniariusChat}: {@code aiChat} with the limit of output tokens as
 * an argument (engine ticket #30941).
 */
public class TestScriniariusChat extends BasicTestCase {

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("chat-test-user");
		ScriptedProvider.install((request, turn) -> Reply.text("Fine."));
	}

	/** The limit given is the limit of the request. */
	public void testLimitReachesTheRequest() {
		Object answer = FilingFixture.run(_user,
			"scriniariusChat([{\"role\": \"system\", \"content\": \"Be brief.\"}, \"How are you?\"], null, null, null, 32000)");

		assertEquals("Fine.", answer);
		List<ProviderRequest> requests = ScriptedProvider.requests();
		assertEquals(1, requests.size());
		assertEquals(32000, requests.get(0).maxOutputTokens());
		assertTrue(requests.get(0).systemPrompt(), requests.get(0).systemPrompt().startsWith("Be brief."));
		assertTrue(requests.get(0).messages().toString(), requests.get(0).messages().toString().contains("How are you?"));
	}

	/**
	 * The function of the engine asks with 8192 tokens, which is why {@code scriniariusChat} exists.
	 *
	 * <p>
	 * When this fails after an update of the engine, {@code aiChat} takes the limit itself: delete
	 * {@code ScriniariusChatFunctions} and this test, see the row of #30941 in
	 * <code>ENGINE-TICKETS.md</code>.
	 * </p>
	 */
	public void testEngineFunctionStillHasTheFixedLimit() {
		FilingFixture.run(_user, "aiChat([\"How are you?\"])");

		assertEquals(8192, ScriptedProvider.requests().get(0).maxOutputTokens());
	}

	/** Without a limit the model is not asked, and the caller is told why. */
	public void testMissingLimitIsRefused() {
		for (String limit : List.of("null", "0")) {
			try {
				FilingFixture.run(_user, "scriniariusChat([\"How are you?\"], null, null, null, " + limit + ")");
				fail("A limit of " + limit + " is refused.");
			} catch (RuntimeException ex) {
				assertTrue(String.valueOf(ex.getMessage()), String.valueOf(ex.getMessage()).contains("ERROR_NO_MAX_TOKENS")
					|| String.valueOf(ex.getMessage()).contains("limit of output tokens"));
			}
		}
		assertEquals("No request is sent.", 0, ScriptedProvider.requests().size());
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestScriniariusChat.class);
	}

}
