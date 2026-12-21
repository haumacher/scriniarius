/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scriniarius;

import java.util.List;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.message.Message;
import com.top_logic.ai.core.message.ToolCall;
import com.top_logic.ai.core.message.ToolResultMessage;
import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.tool.api.ToolSchema;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * The filing in two steps ({@code scriniariusRead}, {@code scriniariusFile}) with a language model
 * whose answers the test writes: describing a document without any list, assigning it with the
 * tools of the filing, and what happens when a step fails.
 */
public class TestFiling extends BasicTestCase {

	/** What a caller does with a document: {@code scriniariusRead} and {@code scriniariusFile}. */
	private static final String FILE =
		"doc -> scriniariusFile($doc, try(scriniariusRead($doc), msg -> { \"error\": toString($msg) }))";

	private static final String DESCRIPTION = """
		{"title": "Electricity bill November", "documentDate": "2026-11-27", "kind": "invoice",
		 "sender": "Municipal Utilities Example Town plc", "amount": 84.5, "currency": "EUR",
		 "reference": "INV-4711", "dueDate": "2026-12-11", "cancellationDate": null, "expiryDate": null,
		 "keepUntil": null, "summary": "The bill for power in November.", "text": "Invoice INV-4711\\nTotal 84.50 EUR"}""";

	private static final String ASSIGNMENT = """
		{"dossiers": ["Home / Energy"], "correspondent": "Municipal Utilities Example Town",
		 "tags": ["energy"], "persons": []}""";

	private static final String REFUSAL = "The key of the test model is not valid.";

	private Person _filer;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_filer = FilingFixture.account("filing-test-filer");
		FilingFixture.clearArchive();
		FilingFixture.dossiers(List.of("Home / Energy", "Home / Insurance"));
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Dossier`)
			  .filter(d -> $d.get(`scriniarius:Dossier#path`) == "Home / Energy")
			  .foreach(d -> $d.set(`scriniarius:Dossier#description`, "Bills for power and gas"))""");
		FilingFixture.correspondents(List.of("Municipal Utilities Example Town", "Sample Insurance Ltd."));
		FilingFixture.tags(List.of("energy"));
		FilingFixture.documents(List.of(
			Map.of("title", "Electricity bill October", "dossiers", List.of("Home / Energy"),
				"correspondent", "Municipal Utilities Example Town", "tags", List.of("energy"))));
	}

	/**
	 * The model describes the document without tools and without any list, then looks a dossier up
	 * with a tool of the filing and assigns the document to it: the document lands in the existing
	 * dossier, and nothing is created.
	 */
	public void testAssignLooksUpADossierWithATool() {
		FilingFixture.awaitIndex();
		ScriptedProvider.install((request, turn) -> {
			if (request.tools().isEmpty()) {
				return Reply.text(DESCRIPTION);
			}
			if (turn == 0) {
				return Reply.of(new ToolCall("call-1", tool(request, "findDossiers"), "{\"query\": \"power\"}"));
			}
			return Reply.text(ASSIGNMENT);
		});
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		List<ProviderRequest> requests = ScriptedProvider.requests();
		assertEquals("Describe, assign, assign after the tool result.", 3, requests.size());

		ProviderRequest describe = requests.get(0);
		assertTrue("The describe step has no tools.", describe.tools().isEmpty());
		assertFalse("The describe step gets no list of the archive: " + describe.systemPrompt(),
			describe.systemPrompt().contains("Home") || describe.systemPrompt().contains("Municipal"));

		ProviderRequest assign = requests.get(1);
		assertEquals("The assign step has the four tools of the filing.",
			Set.of("listDossiers", "findDossiers", "listDocumentsOf", "findNames"),
			Set.copyOf(assign.tools().stream().map(schema -> bare(schema.name())).toList()));
		assertTrue(assign.systemPrompt(), assign.systemPrompt().contains("Dossiers (complete):\nHome\nHome / Energy\n"));
		assertTrue("The members of the household are listed by name: " + assign.systemPrompt(),
			assign.systemPrompt().contains("\n\nMembers of the household:\n")
				&& assign.systemPrompt().contains("\nfiling-test-filer\n"));
		String message = assign.messages().toString();
		assertTrue("The assign step works on the description: " + message,
			message.contains("Title: Electricity bill November") && message.contains("Invoice INV-4711"));
		assertTrue("The dossiers of the earlier documents of the sender are told: " + message,
			message.contains("- Municipal Utilities Example Town: Home / Energy"));

		// The guard against a tool name aiChat does not find and skips without a word: the tool ran
		// and answered the dossier, found by its description.
		List<Message> afterTool = requests.get(2).messages();
		List<Message> results = afterTool.stream().filter(ToolResultMessage.class::isInstance).toList();
		assertEquals("The tool was called: " + afterTool, 1, results.size());
		assertTrue("The tool answers the path of the dossier: " + results,
			results.toString().contains("Home / Energy") && results.toString().contains("Bills for power and gas"));
		assertFalse("The tool did not fail: " + results, results.toString().contains("Error"));

		assertEquals("filed", state(document));
		assertEquals(List.of("Home / Energy"), FilingFixture.eval(FilingFixture.root(),
			"doc -> $doc.get(`scriniarius:Document#dossiers`).map(d -> $d.get(`scriniarius:Dossier#path`))", document));
		assertEquals("Electricity bill November",
			FilingFixture.eval(FilingFixture.root(), "doc -> $doc.get(`scriniarius:Document#name`)", document));
		assertEquals("No dossier, correspondent or tag is created.", List.of(3.0, 2.0, 1.0),
			FilingFixture.eval(FilingFixture.root(),
				"[all(`scriniarius:Dossier`).size(), all(`scriniarius:Correspondent`).size(), all(`scriniarius:Tag`).size()]"));
	}

	/** The result of the two steps has exactly the entries {@code scriniariusFile} reads. */
	public void testReadingHasTheEntriesOfBefore() {
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty() ? DESCRIPTION : ASSIGNMENT));

		Map<?, ?> reading = (Map<?, ?>) FilingFixture.run(_filer, "doc -> scriniariusRead($doc)", newDocument());

		assertEquals(Set.of("title", "documentDate", "kind", "correspondent", "dossiers", "persons", "tags", "amount",
			"currency", "reference", "dueDate", "cancellationDate", "expiryDate", "keepUntil", "summary", "text"),
			reading.keySet());
		assertEquals("Municipal Utilities Example Town", reading.get("correspondent"));
		assertEquals(List.of("Home / Energy"), reading.get("dossiers"));
		assertEquals("Electricity bill November", reading.get("title"));
		assertEquals("Two requests: an archive that fits into the lists needs no tool.", 2,
			ScriptedProvider.requests().size());
		for (ProviderRequest request : ScriptedProvider.requests()) {
			assertEquals("Both steps ask with the configured limit of output tokens.", 32000, request.maxOutputTokens());
		}
	}

	/** A describe step that fails marks the document as failed, with the message. */
	public void testFailedDescribeStepFailsTheFiling() {
		ScriptedProvider.install((request, turn) -> {
			throw new ProviderException(ProviderException.Kind.AUTHENTICATION, 401, REFUSAL);
		});
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertFailed(document);
		assertEquals("The assign step does not run.", 1, ScriptedProvider.requests().size());
	}

	/** An assign step that fails marks the document as failed, with the message. */
	public void testFailedAssignStepFailsTheFiling() {
		ScriptedProvider.install((request, turn) -> {
			if (request.tools().isEmpty()) {
				return Reply.text(DESCRIPTION);
			}
			throw new ProviderException(ProviderException.Kind.AUTHENTICATION, 401, REFUSAL);
		});
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertFailed(document);
		assertEquals(2, ScriptedProvider.requests().size());
		assertEquals("Nothing of the description is stored.", "Scan",
			FilingFixture.eval(FilingFixture.root(), "doc -> $doc.get(`scriniarius:Document#name`)", document));
	}

	private void assertFailed(TLObject document) {
		assertEquals("failed", state(document));
		String message = (String) FilingFixture.eval(FilingFixture.root(),
			"doc -> $doc.get(`scriniarius:Document#filingMessage`)", document);
		assertTrue("The document tells why: " + message, message != null && message.contains(REFUSAL));
	}

	private static String state(TLObject document) {
		return (String) FilingFixture.eval(FilingFixture.root(),
			"doc -> $doc.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	/** A document the filer just uploaded: a file, and nothing known about it. */
	private TLObject newDocument() {
		return (TLObject) FilingFixture.change(_filer, """
			{
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#name`, "Scan");
			  $document.set(`scriniarius:Document#file`,
			    binary(name: "scan.txt", data: "Invoice INV-4711\\nTotal 84.50 EUR", contentType: "text/plain", encoding: "utf-8"));
			  $document.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`);
			  $document;
			}""");
	}

	/** The name by which the model calls the tool with the given name. */
	private static String tool(ProviderRequest request, String name) {
		return request.tools().stream().map(ToolSchema::name).filter(offered -> bare(offered).equals(name)).findFirst()
			.orElseThrow(() -> new AssertionError("The tool " + name + " is not offered: " + request.tools()));
	}

	/** The name of a tool without the name of its factory. */
	private static String bare(String toolName) {
		return toolName.substring(Math.max(toolName.lastIndexOf('.'), toolName.lastIndexOf('_')) + 1);
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestFiling.class);
	}
}
