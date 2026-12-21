/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.ai.core.scripting;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.top_logic.ai.core.agent.AgentFactory;
import com.top_logic.ai.core.agent.AgentLoop;
import com.top_logic.ai.core.agent.AgentParams;
import com.top_logic.ai.core.agent.AgentResult;
import com.top_logic.ai.core.agent.AgentRuntimeService;
import com.top_logic.ai.core.agent.ToolContext;
import com.top_logic.ai.core.agent.approval.ApprovalMode;
import com.top_logic.ai.core.agent.event.AgentEventListener;
import com.top_logic.ai.core.execution.AgentEnvironment;
import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.execution.RunRecording;
import com.top_logic.ai.core.execution.model.AgentSession;
import com.top_logic.ai.core.limits.RunLimits;
import com.top_logic.ai.core.message.Conversation;
import com.top_logic.ai.core.provider.LLMProvider;
import com.top_logic.ai.core.provider.LLMProviderService;
import com.top_logic.ai.core.provider.ModelRef;
import com.top_logic.ai.core.security.RoleAccessPolicy.Cause;
import com.top_logic.ai.core.security.RoleAccessPolicy.Decision;
import com.top_logic.ai.core.security.RunAuthorization;
import com.top_logic.ai.core.session.persist.ConversationLogSerializer;
import com.top_logic.ai.core.session.persist.messages.PersistedTurn;
import com.top_logic.ai.core.tools.ToolCatalog;
import com.top_logic.ai.tool.api.Tool;
import com.top_logic.ai.tool.api.registry.ToolRegistryService;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

/**
 * Temporary: <code>aiChat</code> of the engine with the limit of output tokens as an argument.
 *
 * <p>
 * The engine 8.1.0-alpha3 calls the model from <code>aiChat</code> with a fixed limit of 8192 output
 * tokens, which the reading of a document of two pages can exceed (engine ticket #30941, see
 * <code>ENGINE-TICKETS.md</code>). The ticket is fixed, but no released version has the fix. Until
 * the application moves to one, this class offers the function <code>scriniariusChat</code>.
 * </p>
 *
 * <p>
 * The class lives in the package of the engine's <code>AIScriptFunctions</code> to call its
 * package-visible helpers instead of copying them. Copied from <code>AIScriptFunctions</code> of
 * 8.1.0-alpha3 are the body of <code>chat</code>, where only the limit differs, and its private
 * helpers <code>refuseModel</code>, <code>createScriptSession</code>, <code>scriptTranscript</code>,
 * <code>currentPerson</code>, <code>toString</code> and <code>NO_LISTENER</code>.
 * </p>
 *
 * <p>
 * After the update of the engine: delete this class and call
 * <code>aiChat(..., maxTokens: ...)</code> again.
 * </p>
 */
@ScriptPrefix("scriniarius")
public class ScriniariusChatFunctions extends TLScriptFunctions {

	/** No-op listener for TL-Script invocations, which have no event consumer. */
	private static final AgentEventListener NO_LISTENER = event -> {
		// TL-Script functions have no streaming surface.
	};

	/**
	 * Sends a conversation to the language model, as <code>aiChat</code> does, with the given limit
	 * of output tokens in place of the fixed 8192 of <code>aiChat</code>.
	 *
	 * <p>
	 * Everything else is <code>aiChat</code>: the forms of the messages, the check whether the
	 * account may use the model, the limits of the runs of an account, and the recording of the
	 * run, which is found as <code>ai.chat</code> in the activity of the administration.
	 * </p>
	 *
	 * @param messages
	 *        The messages, as for <code>aiChat</code>.
	 * @param model
	 *        The model, as for <code>aiChat</code>; <code>null</code> for the default model.
	 * @param responseFormat
	 *        The form of the answer, as for <code>aiChat</code>.
	 * @param tools
	 *        The qualified names of the tools the model may call, as for <code>aiChat</code>.
	 * @param maxTokens
	 *        The most output tokens of one answer, the thinking of the model included. It must not
	 *        exceed the output limit of the model: the provider refuses a request that does.
	 * @return The text of the answer.
	 */
	@Label("Ask the language model with a limit of output tokens")
	public static String chat(List<Object> messages, String model, Object responseFormat,
			Collection<String> tools, Integer maxTokens) {
		if (maxTokens == null || maxTokens.intValue() < 1) {
			throw new TopLogicException(com.top_logic.scriniarius.I18NConstants.ERROR_NO_MAX_TOKENS);
		}
		LLMProviderService registry = LLMProviderService.getInstance();
		AgentRuntimeService runtime = AgentRuntimeService.getInstance();
		// Also for a call that names a model: the policy decides against the default model. Without a
		// default model no provider is available, and the call fails here, naming the missing secrets.
		ModelRef defaultTarget = runtime != null ? runtime.defaultTarget() : null;
		String defaultModel = defaultTarget != null ? defaultTarget.model() : null;
		ModelRef requested = model != null ? ModelRef.parse(model) : defaultTarget;
		// Resolved before anything else: the policy decides on the model name, and only a resolved
		// reference names the model as its provider knows it.
		ModelRef target = requested == null ? null : registry.resolve(requested);
		String modelName = target == null ? null : target.model();

		// Build system prompt and user messages from the input
		String systemPrompt = null;
		Conversation conversation = new Conversation();

		for (Object message : messages) {
			if (message instanceof Map<?, ?> map) {
				String role = (String) map.get("role");
				Object content = map.get("content");

				switch (role.toLowerCase()) {
					case "system":
						systemPrompt = toString(content);
						break;
					case "user":
						conversation.add(AIScriptFunctions.createUserMessage(content));
						break;
					case "assistant":
						conversation.add(AIScriptFunctions.createAssistantMessage(content));
						break;
					default:
						throw new IllegalArgumentException(
							"Unknown role: " + role + ". Must be 'system', 'user', or 'assistant'.");
				}
			} else {
				conversation.add(AIScriptFunctions.createUserMessage(message));
			}
		}

		// Build tool registry if tools specified
		ToolCatalog toolRegistry =
			new ToolCatalog();
		if (tools != null && !tools.isEmpty()) {
			ToolRegistryService serviceRegistry = ToolRegistryService.getInstance();
			for (String toolName : tools) {
				Tool tool = serviceRegistry.getTool(toolName);
				if (tool != null) {
					toolRegistry.register(tool);
				}
			}
		}
		toolRegistry.freeze();

		ToolContext context = ToolContext.forCurrentUser();
		try (AgentEnvironment env = AgentEnvironment.openEphemeral()) {
			// Before the provider is built: a call the account may not make costs no round trip.
			refuseModel(context.security().runAuthorization(), modelName, defaultModel);
			// This call builds its own loop and does not pass AgentFactory.runAgent, where an agent run is
			// admitted. Without the admission here, a script could call the model after the account reached
			// its run limit or spent its budget. Released when the loop returns.
			try (RunLimits.Admission admission = RunLimits.admit(context)) {
				ToolContext admitted = context.withBudgetAllowance(admission.allowance());
				LLMProvider provider = registry.buildProvider(target);

				AgentParams config = new AgentParams(
					modelName, systemPrompt != null ? systemPrompt : "",
					// A call without tools is one exchange. A call with tools needs the turns to use them:
					// the answer comes after the tool results, so a one-turn budget would stop the loop
					// with the tool calls made and nothing said.
					toolRegistry.tools().isEmpty() ? 1 : AgentRuntimeService.maxTurns(),
					maxTokens.intValue(),
					Map.of(),
					AIScriptFunctions.toResponseFormat(responseFormat));

				AgentLoop loop = new AgentLoop(config, provider, toolRegistry);
				int messageCountBefore = conversation.size();

				AgentSession session = createScriptSession("ai.chat (" + target + ")");
				RunRecording recording = RunRecording.open("ai.chat", session, null, admitted.executionHandle(),
					() -> scriptTranscript(env), NO_LISTENER);
				AgentResult result;
				try {
					result = loop.run(conversation, admitted, recording);
				} catch (RuntimeException ex) {
					recording.fail(ex);
					throw ex;
				}
				recording.finish(null);
				// The run is recorded before this throws: a failed run is a row an administrator can
				// look at, and an exception the script cannot mistake for an empty answer.
				AIScriptFunctions.checkRunSucceeded(result);
				return AgentFactory.extractResponseText(conversation, messageCountBefore);
			}
		} finally {
			context.transaction().close();
		}
	}

	private static void refuseModel(RunAuthorization authorization, String modelName, String defaultModel) {
		Decision.Denied denied = authorization.modelRefusal(modelName, defaultModel);
		if (denied == null) {
			return;
		}
		// The sentence of the policy for this cause names the model of the agent.
		ResKey reason = denied.cause() == Cause.NOT_THE_AGENTS
			? I18NConstants.ERROR_MODEL_NOT_THE_DEFAULT__MODEL.fill(denied.name())
			: denied.reason();
		throw new TopLogicException(reason);
	}

	private static AgentSession createScriptSession(String title) {
		if (!AgentExecutionStore.Module.INSTANCE.isActive()) {
			return null;
		}
		try {
			return AgentExecutionStore.getInstance()
				.createSession(AgentExecutionStore.SessionKind.SCRIPT, currentPerson(), title,
					// Both script entry points run with ToolContext.forCurrentUser(), which auto-approves.
					ApprovalMode.AUTO_APPROVE);
		} catch (RuntimeException ex) {
			Logger.warn("Failed to create script session '" + title + "': " + ex.getMessage(),
				ScriniariusChatFunctions.class);
			return null;
		}
	}

	private static List<PersistedTurn> scriptTranscript(AgentEnvironment env) {
		try {
			return ConversationLogSerializer.toDtos(env.logListener().log().turns());
		} catch (RuntimeException ex) {
			return null;
		}
	}

	private static Person currentPerson() {
		TLContext tlContext = TLContext.getContext();
		return tlContext != null ? tlContext.getPerson() : null;
	}

	private static String toString(Object content) {
		if (content instanceof String) {
			return (String) content;
		}
		return content != null ? content.toString() : "";
	}

}
