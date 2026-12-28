/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * Moving a document to another area with the tool <code>changeData</code>, as Albert and an assistant at
 * the MCP endpoint do it.
 */
public class TestMoveByAssistant extends BasicTestCase {

	private Person _user;

	private TLObject _other;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> Reply.text("{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		_user = FilingFixture.account("move-test-user");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		_other = FilingFixture.area("Other");
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.awaitRead();
		super.tearDown();
	}

	/** A document that refers to nothing of its area is moved. */
	public void testWithoutReferences() {
		FilingFixture.documents(List.of(Map.of("title", "Letter")));

		String answer = move("Letter");

		assertTrue(answer, answer.contains("Done"));
		assertEquals("Other", area("Letter"));
	}

	/**
	 * What the document refers to in its former area is left behind when the change is saved, but the tool
	 * checks the rules before that and refuses the move.
	 *
	 * <p>
	 * This is engine ticket #31045. With its fix, this test fails: both documents are to be moved then.
	 * </p>
	 */
	public void testWithReferences() {
		FilingFixture.correspondents(List.of("Power Ltd."));
		FilingFixture.tags(List.of("bill"));
		FilingFixture.documents(List.of(
			Map.of("title", "By script", "correspondent", "Power Ltd.", "tags", List.of("bill")),
			Map.of("title", "By tool", "correspondent", "Power Ltd.", "tags", List.of("bill"))));

		FilingFixture.change(_user, "d -> area -> scriniariusMove($d, $area)", document("By script"), _other);
		HistoryUtils.updateSessionRevision();
		assertEquals("Other", area("By script"));

		String answer = move("By tool");
		assertTrue(answer, answer.contains("\"refused\":true"));
		assertTrue(answer, answer.contains("\"attribute\":\"correspondent\""));
		assertTrue(answer, answer.contains("\"attribute\":\"tags\""));
		assertFalse("Other".equals(area("By tool")));
	}

	private String move(String title) {
		String script = "scriniariusMove(\"" + id(document(title)) + "\".objectResolveKey(), \"" + id(_other) + "\".objectResolveKey())";
		String answer;
		try {
			answer = (String) FilingFixture.run(_user, "tool -> arguments -> aiCallTool($tool, $arguments)",
				"script-exec.changeData", new HashMap<>(Map.of("script", script)));
		} catch (RuntimeException ex) {
			answer = ex.toString();
		}
		HistoryUtils.updateSessionRevision();
		return answer;
	}

	private static TLObject document(String title) {
		HistoryUtils.updateSessionRevision();
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"title -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $title).singleElement()", title);
	}

	private static String area(String title) {
		return (String) FilingFixture.eval(FilingFixture.root(),
			"d -> $d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`)", document(title));
	}

	private static String id(TLObject object) {
		return object.tTable().getName() + ":" + IdentifierUtil.toExternalForm(object.tIdLocal());
	}

	/** The services of the filing, with the reading of the documents. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestMoveByAssistant.class, AgentExecutionStore.Module.INSTANCE,
			ResourcesModule.Module.INSTANCE);
	}
}
