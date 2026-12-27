/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.agent.AgentCapabilities;
import com.top_logic.ai.core.agent.AgentDefinitionQuery;
import com.top_logic.ai.core.agent.SkillDefinition;
import com.top_logic.ai.core.agent.ToolContext;
import com.top_logic.ai.core.document.DocumentContent;
import com.top_logic.ai.core.document.GeneratedDocuments;
import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.execution.AgentExecutionStore.SessionKind;
import com.top_logic.ai.core.execution.AgentTaskMirror;
import com.top_logic.ai.core.execution.model.AgentSession;
import com.top_logic.ai.core.execution.model.GeneratedDocument;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.core.security.AiToolAccessService;
import com.top_logic.ai.core.security.EffectiveToolAccess;
import com.top_logic.ai.core.tools.ToolExecutions;
import com.top_logic.ai.core.tools.memory.MemoryConsent;
import com.top_logic.ai.core.tools.memory.MemoryConsentBinding;
import com.top_logic.ai.core.tools.task.TaskStore;
import com.top_logic.ai.core.tools.task.TaskStoreBinding;
import com.top_logic.ai.mcp.server.MCPServerService;
import com.top_logic.ai.mcp.server.skills.ExposedSkill;
import com.top_logic.ai.tool.api.registry.ToolRegistryService;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * The letters Albert writes: documents of the chat, which only their user sees, and which the user
 * can have put into the archive as a PDF.
 */
public class TestLetters extends BasicTestCase {

	private static final String LETTER = """
		Erika Example\\
		1 Test Lane

		Sample Insurance\\
		2 Sample Street

		**Cancellation of contract 4711**

		Dear Sir or Madam,

		I hereby cancel the contract.
		""";

	private static final String SKILL = "write-letter";

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}"
			: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		_user = FilingFixture.account("letters-user");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.awaitRead();
		super.tearDown();
	}

	/** Every user has the workspace, and only that in addition; a run nobody watches does not have it. */
	public void testRights() {
		EffectiveToolAccess access = AiToolAccessService.effectiveAccessFor(_user, false);
		for (String group : List.of("model.read", "data.read", "data.write", "script", "workspace")) {
			assertTrue(group, access.explainCapability(group).allowed());
		}
		for (String group : List.of("egress", "model.structure", "agent.authoring", "agent.meta")) {
			assertFalse(group, access.explainCapability(group).allowed());
		}
		EffectiveToolAccess background = AiToolAccessService.effectiveAccessFor(_user, true);
		assertFalse(background.explainCapability("workspace").allowed());
	}

	/** What is granted with the workspace: a further tool of the group is to be looked at before every user gets it. */
	public void testToolsOfWorkspace() {
		EffectiveToolAccess access = AiToolAccessService.effectiveAccessFor(_user, false);
		Set<String> tools = new HashSet<>();
		access.toolsOf("workspace").forEach(tool -> tools.add(tool.name()));
		assertEquals(Set.of("createDocument", "createTask", "updateTask", "listTasks", "remember", "recall"), tools);
	}

	/** Albert offers the skill to every user, in addition to what he has from the engine. */
	public void testSkill() {
		List<String> skills = AgentDefinitionQuery.getInstance().findAgentByName("TL_SingleAgent").skills();
		assertTrue(skills.toString(), skills.containsAll(List.of(SKILL, "tl-query-data", "tl-change-data", "tl-task-management")));

		TLContextManager.inPersonContext(_user, () -> {
			AgentCapabilities capabilities = AgentCapabilities.forRun(ToolContext.forCurrentUser().security());
			assertNull(capabilities.unusableReason(skill()));
			assertNotNull(capabilities.unusableReason(AgentDefinitionQuery.getInstance().findSkillByName("tl-web-access")));
			return null;
		});
	}

	/** At the MCP endpoint, the documents of a chat do not exist, and neither does the skill. */
	public void testSkillNotAtMcpEndpoint() throws Exception {
		MCPServerService.Config<?> endpoint = (MCPServerService.Config<?>) ApplicationConfig.getInstance()
			.getServiceConfiguration(MCPServerService.class);
		assertEquals(List.of("tl-query-data"), endpoint.getExposedSkills().stream().map(ExposedSkill::getSkill).toList());
	}

	/** The user may write a document; without a chat there is no place for it, which is the only reason left. */
	public void testCreateDocument() {
		String answer = tool("documents.createDocument", Map.of("title", "Letter", "kind", "markdown", "content", LETTER));

		assertFalse(answer, answer.contains("capability"));
		assertTrue(answer, answer.contains("not recorded"));
	}

	/** Another user does not read the letter, neither the object nor its file. */
	public void testOnlyForItsUser() {
		String letter = id(letter());
		Person other = FilingFixture.account("letters-other");

		String read = "key -> { letter = $key.objectResolveKey(); $letter != null && $letter.canRead(); }";
		assertEquals(Boolean.TRUE, FilingFixture.eval(_user, read, letter));
		assertEquals(Boolean.FALSE, FilingFixture.eval(other, read, letter));
		assertEquals(Integer.valueOf(0), Integer.valueOf(((Number) FilingFixture.eval(other,
			"all(`tl.ai.execution:GeneratedDocument`).size()")).intValue()));
	}

	/** What Albert remembers for a user, another one does not get, neither by the tool nor by a script. */
	public void testMemoryOnlyForItsUser() {
		Person other = FilingFixture.account("letters-other");
		String text = "Lives at 1 Test Lane";
		try (MemoryConsentBinding.Binding consent = MemoryConsentBinding.bindIfAbsent(new MemoryConsent("Remember my address"))) {
			String answer = tool("user-memory.remember", Map.of("kind", "fact", "text", text));
			assertTrue(answer, answer.startsWith("Stored"));
		}

		assertContains(text, tool(_user, "user-memory.recall", Map.of("query", "")));
		assertContains("Nothing has been kept", tool(other, "user-memory.recall", Map.of("query", "")));
		String all = "all(`tl.ai.execution:UserMemory`).map(m -> $m.get(`tl.ai.execution:UserMemory#text`)).toList()";
		assertEquals(List.of(text), FilingFixture.eval(_user, all));
		assertEquals(List.of(), FilingFixture.eval(other, all));
	}

	/** The plan of the work for a user, another one does not see, neither in his own chat nor by a script. */
	public void testTasksOnlyForTheirUser() {
		Person other = FilingFixture.account("letters-other");
		AgentSession session = session(_user);
		AgentSession otherSession = session(other);
		String subject = "Write the letter";
		taskTool(_user, session, "task.createTask", Map.of("subject", subject, "description", "To the insurance", "activeForm", "Writing"));

		assertContains(subject, taskTool(_user, session, "task.listTasks", Map.of()));
		String others = taskTool(other, otherSession, "task.listTasks", Map.of());
		assertFalse(others, others.contains(subject));
		String all = "all(`tl.ai.execution:AgentTask`).map(t -> $t.get(`tl.ai.execution:AgentTask#subject`)).toList()";
		assertEquals(List.of(subject), FilingFixture.eval(_user, all));
		assertEquals(List.of(), FilingFixture.eval(other, all));
		assertEquals(Boolean.FALSE, FilingFixture.eval(other,
			"key -> { chat = $key.objectResolveKey(); $chat != null && $chat.canRead(); }", id(session)));
	}

	/** The script of the skill puts the PDF into the area and all dossiers of the contract, where it stays when read. */
	public void testIntoTheDossiersOfTheContract() throws Exception {
		TLObject other = FilingFixture.area("Other");
		FilingFixture.dossiers(other, List.of("Home", "Insurance", "Taxes"));
		FilingFixture.documents(other, List.of(Map.of("title", "Contract", "dossiers", List.of("Home", "Insurance"))));

		String answer = tool("script-exec.changeData",
			Map.of("script", script(id(letter()), id(document("Contract")))));

		assertTrue(answer, answer.contains("Done"));
		FilingFixture.awaitRead();
		assertEquals("Other: Home, Insurance; application/pdf; letters-user", describe());
	}

	/** Without a dossier of the contract, the letter is in the inbox of its area. */
	public void testIntoTheInbox() throws Exception {
		TLObject other = FilingFixture.area("Other");
		FilingFixture.documents(other, List.of(Map.of("title", "Contract", "dossiers", List.of())));

		String answer = tool("script-exec.changeData",
			Map.of("script", script(id(letter()), id(document("Contract")))));

		assertTrue(answer, answer.contains("Done"));
		FilingFixture.awaitRead();
		assertEquals("Other: ; application/pdf; letters-user", describe());
	}

	/** With a contract the user may not see, nothing is stored, neither there nor in an area of the user. */
	public void testContractOfAnotherUser() throws Exception {
		TLObject other = FilingFixture.area("Private", FilingFixture.account("letters-other"));
		FilingFixture.dossiers(other, List.of("Insurance"));
		FilingFixture.documents(other, List.of(Map.of("title", "Contract", "dossiers", List.of("Insurance"))));

		String answer = tool("script-exec.changeData",
			Map.of("script", script(id(letter()), id(document("Contract")))));

		assertFalse(answer, answer.contains("Done"));
		HistoryUtils.updateSessionRevision();
		assertEquals(answer, List.of("Contract"), FilingFixture.eval(FilingFixture.root(),
			"all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#name`)).toList()"));
	}

	private static String describe() {
		HistoryUtils.updateSessionRevision();
		return (String) FilingFixture.eval(FilingFixture.root(), """
			{
			  d = all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == "Read by the model").singleElement();
			  $d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`) + ": "
			    + $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).sort().join(", ") + "; "
			    + binaryContentType($d.get(`scriniarius:Document#file`)) + "; "
			    + $d.get(`scriniarius:Document#owner`).get(`tl.accounts:Person#name`);
			}""");
	}

	private static TLObject document(String name) {
		HistoryUtils.updateSessionRevision();
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).singleElement()", name);
	}

	/** The script in the skill, for the given objects. */
	private static String script(String letter, String contract) {
		String script = skill().content().split("```")[1];
		String result = script.replace("id of the letter", letter).replace("id of the contract", contract);
		assertTrue(script, result.contains('"' + letter + '"') && result.contains('"' + contract + '"'));
		return result;
	}

	private static SkillDefinition skill() {
		return AgentDefinitionQuery.getInstance().findSkillByName(SKILL);
	}

	/** A letter in a chat of the user. */
	private GeneratedDocument letter() {
		AgentSession session = session(_user);
		return ThreadContext.inSystemContext(TestLetters.class, () -> {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				GeneratedDocument letter = GeneratedDocument.create(session, "Cancellation of 30.06.2027",
					GeneratedDocuments.kind("markdown"), DocumentContent.text(LETTER));
				tx.commit();
				return letter;
			}
		});
	}

	private static AgentSession session(Person user) {
		AgentSession session = AgentExecutionStore.getInstance().createSession(SessionKind.CHAT, user, "Chat");
		HistoryUtils.updateSessionRevision();
		return session;
	}

	/** Calls a tool of the plan, with the plan of the given chat, as a chat binds and records it. */
	private static String taskTool(Person user, AgentSession session, String name, Map<String, Object> arguments) {
		return TLContextManager.inPersonContext(user, () -> {
			TaskStore plan = AgentTaskMirror.restore(session);
			AgentTaskMirror.attach(plan, session, null);
			ToolContext context = ToolContext.forCurrentUser();
			try (TaskStoreBinding.Binding binding = TaskStoreBinding.bind(plan)) {
				return ToolExecutions.execute(ToolRegistryService.getInstance().getTool(name), arguments, context).text();
			} finally {
				context.transaction().close();
				HistoryUtils.updateSessionRevision();
			}
		});
	}

	private String tool(String name, Map<String, Object> arguments) {
		return tool(_user, name, arguments);
	}

	private static String tool(Person user, String name, Map<String, Object> arguments) {
		HistoryUtils.updateSessionRevision();
		String answer = (String) FilingFixture.run(user, "tool -> arguments -> aiCallTool($tool, $arguments)", name,
			new HashMap<>(arguments));
		HistoryUtils.updateSessionRevision();
		return answer;
	}

	private static String id(TLObject object) {
		return object.tTable().getName() + ":" + IdentifierUtil.toExternalForm(object.tIdLocal());
	}

	/** The services of the filing, with the reading of the documents. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestLetters.class, AgentExecutionStore.Module.INSTANCE, ResourcesModule.Module.INSTANCE);
	}
}
