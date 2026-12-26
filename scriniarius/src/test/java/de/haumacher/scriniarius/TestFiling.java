/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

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
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.MetaLabelProvider;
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
		{"readable": true, "title": "Electricity bill November", "documentDate": "2026-11-27", "kind": "invoice",
		 "sender": "Municipal Utilities Example Town plc", "amount": 84.5, "currency": "EUR",
		 "reference": "INV-4711", "dueDate": "2026-12-11", "cancellationDate": null, "expiryDate": null,
		 "keepUntil": null, "summary": "The bill for power in November.", "text": "Invoice INV-4711\\nTotal 84.50 EUR"}""";

	private static final String ASSIGNMENT = """
		{"dossiers": ["Home / Energy"], "correspondent": "Municipal Utilities Example Town",
		 "tags": ["energy"], "persons": []}""";

	/** How a model answers that is not held to a schema: the decision between other text. */
	private static final String DECISION =
		"The bill belongs to the earlier ones of the sender.\n\n```json\n" + ASSIGNMENT + "\n```\nNothing new is needed.";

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
			if (!request.tools().isEmpty() && turn == 0) {
				return Reply.of(new ToolCall("call-1", tool(request, "findDossiers"), "{\"query\": \"power\"}"));
			}
			return answer(request);
		});
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		List<ProviderRequest> requests = ScriptedProvider.requests();
		assertEquals("Describe, assign, assign after the tool result, write down.", 4, requests.size());

		ProviderRequest describe = requests.get(0);
		assertTrue("The describe step has no tools.", describe.tools().isEmpty());
		assertFalse("The describe step gets no list of the archive: " + describe.systemPrompt(),
			describe.systemPrompt().contains("Home") || describe.systemPrompt().contains("Municipal"));
		assertFalse("What the archive is for is not told, it would end up in the summary: " + describe.systemPrompt(),
			describe.systemPrompt().contains("archive"));

		ProviderRequest assign = requests.get(1);
		assertEquals("The assign step has the four tools of the filing.",
			Set.of("listDossiers", "findDossiers", "listDocumentsOf", "findNames"),
			Set.copyOf(assign.tools().stream().map(schema -> bare(schema.name())).toList()));
		assertTrue(assign.systemPrompt(), assign.systemPrompt().contains("Dossiers (complete):\nHome\nHome / Energy\n"));
		assertTrue("The persons are listed by name: " + assign.systemPrompt(),
			assign.systemPrompt().contains("\n\nPersons:\n")
				&& assign.systemPrompt().contains("\nfiling-test-filer\n"));
		String message = assign.messages().toString();
		assertTrue("The assign step works on the description: " + message,
			message.contains("Title: Electricity bill November") && message.contains("Invoice INV-4711"));
		assertTrue("The dossiers of the earlier documents of the sender are told: " + message,
			message.contains("- Municipal Utilities Example Town: Home / Energy"));

		// A model server may force a schema on all the model writes, and then no tool is ever called.
		for (ProviderRequest request : requests) {
			assertEquals("A request has tools or a schema, never both.", request.tools().isEmpty(),
				request.responseFormat() != null);
		}
		ProviderRequest writeDown = requests.get(3);
		assertTrue("The decision is written down: " + writeDown.messages(),
			writeDown.messages().toString().contains(DECISION));
		assertFalse("The lists are not sent again: " + writeDown.systemPrompt(),
			writeDown.systemPrompt().contains("Home"));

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
		ScriptedProvider.install((request, turn) -> answer(request));

		Map<?, ?> reading = (Map<?, ?>) FilingFixture.run(_filer, "doc -> scriniariusRead($doc)", newDocument());

		assertEquals(Set.of("title", "documentDate", "kind", "correspondent", "dossiers", "persons", "tags", "amount",
			"currency", "reference", "dueDate", "cancellationDate", "expiryDate", "keepUntil", "summary", "text", "hint"),
			reading.keySet());
		assertEquals("Municipal Utilities Example Town", reading.get("correspondent"));
		assertEquals(List.of("Home / Energy"), reading.get("dossiers"));
		assertEquals("Electricity bill November", reading.get("title"));
		assertEquals("Describe, assign, write down: an archive that fits into the lists needs no tool.", 3,
			ScriptedProvider.requests().size());
		for (ProviderRequest request : ScriptedProvider.requests()) {
			assertEquals("Every request asks with the configured limit of output tokens.", 32000, request.maxOutputTokens());
		}
	}

	/**
	 * The model is told the known correspondents whose name has a word of the sender in another
	 * form, in both directions, but those with the same word first.
	 */
	public void testCorrespondentInOtherForm() {
		FilingFixture.correspondents(List.of("Wasserwerk Auental", "Auentaler Bote", "Bäckerei Korn",
			"Gartencenter Blum"));

		assertEquals(List.of("Auentaler Bote", "Wasserwerk Auental"), resembling("Auentaler Nachrichten"));
		assertEquals(List.of("Wasserwerk Auental", "Auentaler Bote"), resembling("Die Wasserwerke Auental GmbH"));
		assertEquals(List.of("Wasserwerk Auental", "Auentaler Bote"), resembling("Auentaler Wasserwerke"));
		assertEquals("Three letters are too few.", List.of(), resembling("Bäc Kor Nachrichten"));
		assertEquals("Garten is another word than Gartencenter.", List.of(), resembling("Garten Ulmer"));
	}

	/** The correspondents the assign step names to the model for a document of the given sender. */
	private List<String> resembling(String sender) {
		ScriptedProvider.install((request, turn) -> answer(request));
		FilingFixture.run(_filer, "sender -> scriniariusAssign({ \"sender\": $sender, \"title\": \"Letter\" })", sender);
		String message = ScriptedProvider.requests().get(0).messages().toString();
		return Pattern.compile("^- (.*?): in no dossier", Pattern.MULTILINE).matcher(message).results()
			.map(match -> match.group(1)).toList();
	}

	/**
	 * The anonymous account is no person a document can concern: the model is not told it, and it is not
	 * stored at a document even if the model names it. The initial account is one like any other.
	 */
	public void testAnonymousIsNoPersonOfADocument() {
		String anonymous = label(PersonManager.getManager().getAnonymous());
		String root = label(FilingFixture.root());
		String filer = label(_filer);
		ScriptedProvider.install((request, turn) -> answer(request));
		TLObject document = newDocument();

		FilingFixture.run(_filer, "doc -> scriniariusRead($doc)", document);

		String prompt = ScriptedProvider.requests().get(1).systemPrompt();
		List<String> members = prompt.substring(prompt.indexOf("Persons:\n")).lines().skip(1).toList();
		assertTrue(members.toString(), members.contains(root) && members.contains(filer));
		assertFalse(members.toString(), members.contains(anonymous));

		FilingFixture.change(_filer, """
			doc -> names -> $doc.scriniariusFile({
			  "title": "Letter", "kind": "letter", "dossiers": [], "tags": [], "persons": $names
			})""", document, List.of(anonymous, root, filer));

		assertEquals(Set.of(FilingFixture.root(), _filer), Set.copyOf((Collection<?>) FilingFixture.eval(
			FilingFixture.root(), "doc -> $doc.get(`scriniarius:Document#persons`)", document)));
	}

	private static String label(Person account) {
		return MetaLabelProvider.INSTANCE.getLabel(account);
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

	/** A decision that cannot be written down marks the document as failed, and nothing is stored. */
	public void testFailedWriteDownFailsTheFiling() {
		ScriptedProvider.install((request, turn) -> {
			if (request.messages().toString().contains(DECISION)) {
				throw new ProviderException(ProviderException.Kind.AUTHENTICATION, 401, REFUSAL);
			}
			return answer(request);
		});
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertFailed(document);
		assertEquals(3, ScriptedProvider.requests().size());
		assertEquals("Nothing of the description is stored.", "Scan",
			FilingFixture.eval(FilingFixture.root(), "doc -> $doc.get(`scriniarius:Document#name`)", document));
	}

	/**
	 * A model that is held to the schema may still write the text "null" where the document states
	 * nothing. That is no value: the document is filed without it, and no correspondent of that name
	 * is created.
	 */
	public void testTextNullIsNoValue() {
		describeAs("""
			{"title": "Receipt", "documentDate": "2026-12-26", "kind": "receipt", "sender": "null",
			 "amount": 0.0, "currency": "EUR", "reference": "null", "dueDate": "null", "cancellationDate": " NULL ",
			 "expiryDate": "", "keepUntil": null, "summary": "A receipt.", "text": "Total 0.00 EUR"}""", """
			{"dossiers": ["Home / Energy"], "correspondent": "null", "tags": [], "persons": []}""");
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals("filed", state(document));
		assertEquals(Boolean.TRUE, FilingFixture.eval(FilingFixture.root(), """
			doc -> $doc.get(`scriniarius:Document#documentDate`) != null
			  && [$doc.get(`scriniarius:Document#correspondent`), $doc.get(`scriniarius:Document#reference`),
			    $doc.get(`scriniarius:Document#dueDate`), $doc.get(`scriniarius:Document#cancellationDate`),
			    $doc.get(`scriniarius:Document#expiryDate`), $doc.get(`scriniarius:Document#keepUntil`)]
			    .filter(value -> $value != null && $value != "").isEmpty()""", document));
		assertEquals("No correspondent is created.", 2.0,
			FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:Correspondent`).size()"));
	}

	/** A model may write a date as the document does instead of as the schema says. */
	public void testDateAsTheDocumentWritesIt() {
		describeAs(DESCRIPTION.replace("\"2026-11-27\"", "\"27.11.2026\"").replace("2026-12-11", "1. 2. 2027"), ASSIGNMENT);
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals("filed", state(document));
		assertEquals(List.of("2026-11-27", "2027-02-01"), FilingFixture.eval(FilingFixture.root(), """
			doc -> [$doc.get(`scriniarius:Document#documentDate`), $doc.get(`scriniarius:Document#dueDate`)]
			  .map(date -> dateFormat("yyyy-MM-dd").format($date))""", document));
	}

	/**
	 * What cannot be read as a date is left empty and named at the document, which is filed with
	 * everything else; filing it again with readable dates removes the message.
	 */
	public void testDocumentIsFiledWithoutUnreadableDates() {
		describeAs(DESCRIPTION.replace("2026-12-11", "in two weeks")
			.replace("\"expiryDate\": null", "\"expiryDate\": \"11.27.2026\""), ASSIGNMENT);
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals("filed", state(document));
		assertEquals(List.of("Electricity bill November", "2026-11-27", true, true), FilingFixture.eval(FilingFixture.root(), """
			doc -> [$doc.get(`scriniarius:Document#name`),
			  dateFormat("yyyy-MM-dd").format($doc.get(`scriniarius:Document#documentDate`)),
			  $doc.get(`scriniarius:Document#dueDate`) == null, $doc.get(`scriniarius:Document#expiryDate`) == null]""", document));
		String hint = message(document);
		assertTrue(hint, hint.contains("in two weeks") && hint.contains("11.27.2026") && !hint.contains("2026-11-27"));

		ScriptedProvider.install((request, turn) -> answer(request));
		FilingFixture.change(_filer, FILE, document);

		assertNull(message(document));
	}

	private static String message(TLObject document) {
		return (String) FilingFixture.eval(FilingFixture.root(),
			"doc -> $doc.get(`scriniarius:Document#filingMessage`)", document);
	}

	/**
	 * A model that reads no images gets of a scan only the lines the engine puts before each page.
	 * What it makes up from them is not filed; the document tells why.
	 */
	public void testScanTheModelCannotSeeFailsTheFiling() {
		describeAs("""
			{"title": "Scan 2026-12-26 10:20.pdf", "documentDate": "2026-12-26", "kind": "receipt", "sender": null,
			 "amount": 0.0, "currency": "EUR", "reference": null, "dueDate": null, "cancellationDate": null,
			 "expiryDate": null, "keepUntil": null, "summary": null,
			 "text": "--- Page 1 of 3 ---\\n\\n--- Page 2 of 3 ---\\n\\n--- Page 3 of 3 ---"}""", ASSIGNMENT);
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		// In the English and in the German message.
		assertFailed(document, "scann");
		assertEquals("The assign step does not run.", 1, ScriptedProvider.requests().size());
	}

	/**
	 * A scan is not sent to a model that is known to get only the text of its pages: whatever the model
	 * answered would be made up.
	 */
	public void testModelIsNotAskedAboutAScanItCannotSee() {
		ScriptedProvider.install((request, turn) -> answer(request));
		TLObject document = newDocument();
		setFile(document, FilingFixture.pdf(""));

		FilingFixture.change(_filer, FILE, document);

		assertFailed(document, "scann");
		assertEquals("The model is not asked.", 0, ScriptedProvider.requests().size());

		setFile(document, FilingFixture.pdf("Invoice INV-4711"));
		FilingFixture.change(_filer, FILE, document);

		assertEquals("filed", state(document));
	}

	/** A model that says it could read nothing is believed, whatever else it answers. */
	public void testDocumentTheModelCannotReadFailsTheFiling() {
		describeAs(DESCRIPTION.replace("\"readable\": true", "\"readable\": false"), ASSIGNMENT);
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertFailed(document, "scann");
		assertEquals("The assign step does not run.", 1, ScriptedProvider.requests().size());
	}

	private void setFile(TLObject document, byte[] pdf) {
		FilingFixture.change(_filer, "doc -> file -> $doc.set(`scriniarius:Document#file`, $file)", document,
			BinaryDataFactory.createBinaryData(pdf, "application/pdf", "scan.pdf"));
	}

	/** Page lines between text are no reason to fail. */
	public void testTextBetweenPageLinesIsFiled() {
		describeAs(DESCRIPTION.replace("Invoice INV-4711", "--- Page 1 of 1 ---\\nInvoice INV-4711"), ASSIGNMENT);
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals("filed", state(document));
	}

	/** Lets the model give the given answers to the requests describe and write down. */
	private static void describeAs(String description, String assignment) {
		ScriptedProvider.install((request, turn) -> {
			if (!request.tools().isEmpty()) {
				return Reply.text(DECISION);
			}
			return Reply.text(request.messages().toString().contains(DECISION) ? assignment : description);
		});
	}

	private void assertFailed(TLObject document) {
		assertFailed(document, REFUSAL);
	}

	private void assertFailed(TLObject document, String reason) {
		assertEquals("failed", state(document));
		String message = message(document);
		assertTrue("The document tells why: " + message, message != null && message.contains(reason));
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

	/** What the model answers to the three requests of a filing: describe, assign, write down. */
	private static Reply answer(ProviderRequest request) {
		if (!request.tools().isEmpty()) {
			return Reply.text(DECISION);
		}
		return Reply.text(request.messages().toString().contains(DECISION) ? ASSIGNMENT : DESCRIPTION);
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
