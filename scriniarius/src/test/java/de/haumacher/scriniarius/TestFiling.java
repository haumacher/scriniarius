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
		"doc -> scriniariusFile($doc, scriniariusRead($doc))";

	private static final String DESCRIPTION = """
		{"readable": true, "title": "Electricity bill November", "documentDate": "2026-11-27", "kind": "invoice",
		 "sender": "Municipal Utilities Example Town plc", "senderAddress": "Example Street 1\\n12345 Example Town", "recipient": "Erika Example",
		 "amount": 84.5, "currency": "EUR",
		 "numbers": [{"label": "Invoice", "number": "INV-4711"}], "dueDate": "2026-12-11", "cancellationDate": null, "expiryDate": null,
		 "keepUntil": null, "summary": "The bill for power in November.", "text": "Invoice INV-4711\\nTotal 84.50 EUR"}""";

	private static final String WITHOUT_DATE_AND_AMOUNT = DESCRIPTION.replace("\"2026-11-27\"", "null")
		.replace("\"amount\": 84.5, \"currency\": \"EUR\"", "\"amount\": null, \"currency\": null");

	private static final String ASSIGNMENT = """
		{"correspondent": "Municipal Utilities Example Town",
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
		FilingFixture.mark("Home / Energy", "INV-4711", null);
		FilingFixture.correspondents(List.of("Municipal Utilities Example Town", "Sample Insurance Ltd."));
		FilingFixture.tags(List.of("energy"));
		FilingFixture.kinds();
		FilingFixture.documents(List.of(
			Map.of("title", "Electricity bill October", "dossiers", List.of("Home / Energy"),
				"correspondent", "Municipal Utilities Example Town", "tags", List.of("energy"))));
	}

	/**
	 * The model describes the document without tools and without any list, then looks the correspondent
	 * up with the tool of the filing. The mark of the dossier decides where the document lands, the
	 * model is not told of any dossier, and nothing is created.
	 */
	public void testAssignLooksUpANameWithATool() {
		ScriptedProvider.install((request, turn) -> {
			if (!request.tools().isEmpty() && turn == 0) {
				return Reply.of(new ToolCall("call-1", tool(request, "findNames"), "{\"query\": \"utilities\"}"));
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
		assertEquals("The assign step has the tool of the filing.", Set.of("findNames"),
			Set.copyOf(assign.tools().stream().map(schema -> bare(schema.name())).toList()));
		assertTrue(assign.systemPrompt(), assign.systemPrompt().contains("Correspondents (complete):\nMunicipal Utilities Example Town\n"));
		assertTrue("The persons are listed by name: " + assign.systemPrompt(),
			assign.systemPrompt().contains("\n\nPersons:\n")
				&& assign.systemPrompt().contains("\nfiling-test-filer\n"));
		String message = assign.messages().toString();
		assertTrue("The assign step works on the description: " + message,
			message.contains("Title: Electricity bill November") && message.contains("Invoice INV-4711"));
		assertTrue("The known correspondent that resembles the sender is told: " + message,
			message.contains("- Municipal Utilities Example Town"));
		for (ProviderRequest request : requests) {
			assertFalse("No request tells the dossiers.", (request.systemPrompt() + request.messages()).contains("Home"));
		}

		// A model server may force a schema on all the model writes, and then no tool is ever called.
		for (ProviderRequest request : requests) {
			assertEquals("A request has tools or a schema, never both.", request.tools().isEmpty(),
				request.responseFormat() != null);
		}
		ProviderRequest writeDown = requests.get(3);
		assertTrue("The decision is written down: " + writeDown.messages(),
			writeDown.messages().toString().contains(DECISION));
		assertFalse("The lists are not sent again: " + writeDown.systemPrompt(),
			writeDown.systemPrompt().contains("Municipal"));

		// The guard against a tool name aiChat does not find and skips without a word: the tool ran
		// and answered the correspondent.
		List<Message> afterTool = requests.get(2).messages();
		List<Message> results = afterTool.stream().filter(ToolResultMessage.class::isInstance).toList();
		assertEquals("The tool was called: " + afterTool, 1, results.size());
		assertTrue("The tool answers the name: " + results, results.toString().contains("Municipal Utilities Example Town"));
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

		assertEquals(Set.of("area", "title", "documentDate", "period", "otherDate", "kind", "correspondent", "correspondentAddress", "subject", "recipient", "persons", "tags", "amount",
			"currency", "numbers", "dueDate", "cancellationDate", "expiryDate", "keepUntil", "values", "payment", "contract", "summary", "text", "invoice", "file", "hint"),
			reading.keySet());
		assertEquals("Municipal Utilities Example Town", reading.get("correspondent"));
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

	/** A further name counts as the name does; the model is told both, and the further names it copies are dropped. */
	public void testCorrespondentByFurtherName() {
		FilingFixture.correspondents(List.of("Blue Telecom", "Example Phone"));
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Correspondent`).filter(c -> label($c) == "Blue Telecom")
			  .foreach(c -> $c.set(`scriniarius:Correspondent#otherNames`, ["Zebra Phone"]))""");

		assertEquals(List.of("Blue Telecom (also known as: Zebra Phone)", "Example Phone"), resembling("Zebra Phone"));

		ScriptedProvider.install((request, turn) -> Reply.text(
			"{\"correspondent\": \"Blue Telecom (also known as: Zebra Phone)\", \"tags\": [\"a (b)\"], \"persons\": []}"));
		Map<?, ?> assignment = (Map<?, ?>) FilingFixture.run(_filer,
			"area -> scriniariusAssign($area, { \"sender\": \"Zebra Phone\", \"title\": \"Letter\" })", FilingFixture.area());
		assertEquals("Blue Telecom", assignment.get("correspondent"));
		assertEquals(List.of("a (b)"), assignment.get("tags"));
	}

	/** The correspondents the assign step names to the model for a document of the given sender. */
	private List<String> resembling(String sender) {
		ScriptedProvider.install((request, turn) -> answer(request));
		FilingFixture.run(_filer, "area -> sender -> scriniariusAssign($area, { \"sender\": $sender, \"title\": \"Letter\" })", FilingFixture.area(), sender);
		String message = ScriptedProvider.requests().get(0).messages().toString();
		return Pattern.compile("^- ([^\\]\n]*)", Pattern.MULTILINE).matcher(message).results()
			.map(match -> match.group(1)).toList();
	}

	/**
	 * The contact of the anonymous account is no person a document can concern: the model is not told it,
	 * and it is not stored at a document even if the model names it. The contact of the initial account is
	 * one like any other.
	 */
	public void testAnonymousIsNoPersonOfADocument() {
		TLObject root = contact(FilingFixture.root());
		TLObject filer = contact(_filer);
		String anonymous = label(contact(PersonManager.getManager().getAnonymous()));

		List<String> members = personsToldToTheModel();
		assertTrue(members.toString(), members.contains(label(root)) && members.contains(label(filer)));
		assertFalse(members.toString(), members.contains(anonymous));

		TLObject document = newDocument();
		fileWithPersons(document, List.of(anonymous, label(root), label(filer)));

		assertEquals(Set.of(root, filer), persons(document));
	}

	/**
	 * A person who never logs in is a contact without an account. The filing of a normal user offers it to
	 * the model and stores it at the document; several contacts of the same name are all stored.
	 */
	public void testPersonWithoutAccount() {
		TLObject child = newContact("Testchild", "Tina");
		TLObject namesake = newContact("Testchild", "Tina");
		try {
			assertTrue(personsToldToTheModel().contains(label(child)));

			describeAs(DESCRIPTION, ASSIGNMENT.replace("\"persons\": []", "\"persons\": [\"" + label(child) + "\"]"));
			TLObject document = newDocument();
			FilingFixture.change(_filer, FILE, document);

			assertEquals("filed", state(document));
			assertEquals(Set.of(child, namesake), persons(document));
			assertEquals("The user sees the persons.", 2.0,
				FilingFixture.eval(_filer, "doc -> $doc.get(`scriniarius:Document#persons`).size()", document));
		} finally {
			FilingFixture.change(FilingFixture.root(), "contacts -> $contacts.delete()", List.of(child, namesake));
		}
	}

	/** The filing chooses among the contacts and creates none. */
	public void testUnknownPersonIsNotCreated() {
		Object before = FilingFixture.eval(FilingFixture.root(), "all(`Contacts:PersonContact`).size()");
		TLObject document = newDocument();

		fileWithPersons(document, List.of("Nobody Unknown"));

		assertEquals("unmatched", state(document));
		assertEquals(Set.of(), persons(document));
		assertEquals(before, FilingFixture.eval(FilingFixture.root(), "all(`Contacts:PersonContact`).size()"));
	}

	/** Whom a document is addressed to is told to the second step and stored, also if there is no such contact. */
	public void testRecipient() {
		Object contacts = FilingFixture.eval(FilingFixture.root(), "all(`Contacts:PersonContact`).size()");
		describeAs(DESCRIPTION, ASSIGNMENT);
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals("Erika Example", recipient(document));
		ProviderRequest assign = ScriptedProvider.requests().get(1);
		assertTrue(assign.messages().toString(), assign.messages().toString().contains("plc\nRecipient: Erika Example\nNumbers: "));
		assertEquals("No person is made of it.", Set.of(), persons(document));
		assertEquals(contacts, FilingFixture.eval(FilingFixture.root(), "all(`Contacts:PersonContact`).size()"));

		describeAs(DESCRIPTION.replace("\"Erika Example\"", "\" Erika Example\\nand Dr. Max Example \""), ASSIGNMENT);
		FilingFixture.change(_filer, FILE, document);
		assertEquals("Erika Example and Dr. Max Example", recipient(document));
	}

	/** A document that names nobody has no recipient, nor one whose name is none; what an earlier reading found goes. */
	public void testNoRecipient() {
		describeAs(DESCRIPTION, ASSIGNMENT);
		TLObject document = newDocument();
		for (String none : List.of("null", "\"\"", "\" \"", "\"null\"", "\"" + "x".repeat(201) + "\"")) {
			describeAs(DESCRIPTION, ASSIGNMENT);
			FilingFixture.change(_filer, FILE, document);
			assertEquals("Erika Example", recipient(document));

			describeAs(DESCRIPTION.replace("\"Erika Example\"", none), ASSIGNMENT);
			FilingFixture.change(_filer, FILE, document);
			assertEquals("filed", state(document));
			assertEquals(none, "", recipient(document));
			String message = ScriptedProvider.requests().get(1).messages().toString();
			assertTrue(message, message.contains("\nRecipient: \n"));
		}

		describeAs(DESCRIPTION.replace("Erika Example", "x".repeat(200)), ASSIGNMENT);
		FilingFixture.change(_filer, FILE, document);
		assertEquals("x".repeat(200), recipient(document));
	}

	/** Assigned from the stored text, as after a move, a document keeps the recipient a person has corrected; read again, it does not. */
	public void testCorrectedRecipient() {
		describeAs(DESCRIPTION, ASSIGNMENT);
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);

		for (String corrected : List.of("Max Example", "")) {
			FilingFixture.change(_filer, "doc -> text -> $doc.set(`scriniarius:Document#recipient`, $text)", document, corrected);
			describeAs(DESCRIPTION, ASSIGNMENT);
			FilingFixture.change(_filer, "doc -> area -> scriniariusMove($doc, $area)", document, FilingFixture.area("For '" + corrected + "'"));
			assertEquals(corrected, recipient(document));
			Map<?, ?> reading = (Map<?, ?>) FilingFixture.run(_filer, "doc -> scriniariusReadStored($doc)", document);
			assertFalse(reading.toString(), reading.containsKey("recipient"));
			String message = ScriptedProvider.requests().get(0).messages().toString();
			assertTrue("The second step is told the corrected one: " + message, message.contains("\nRecipient: " + corrected + "\n"));
			FilingFixture.change(_filer, "doc -> reading -> scriniariusFile($doc, $reading)", document, reading);
			assertEquals(corrected, recipient(document));

			describeAs(DESCRIPTION, ASSIGNMENT);
			FilingFixture.change(_filer, FILE, document);
			assertEquals("Erika Example", recipient(document));
		}
	}

	/** The recipient, empty if there is none. */
	private static String recipient(TLObject document) {
		return (String) FilingFixture.eval(FilingFixture.root(), """
			doc -> {
			  recipient = $doc.get(`scriniarius:Document#recipient`);
			  if($recipient == null, "", $recipient);
			}""", document);
	}

	/** Every user reads the contacts of all persons, but changes, creates and deletes none of somebody else. */
	public void testUserReadsButDoesNotChangeContacts() {
		TLObject contact = newContact("Testperson", "Theo");
		try {
			assertEquals("Testperson",
				FilingFixture.eval(_filer, "contact -> $contact.get(`Contacts:PersonContact#name`)", contact));

			for (String script : List.of(
				"contact -> $contact.set(`Contacts:PersonContact#name`, \"Changed\")",
				"contact -> $contact.delete()",
				"contact -> new(`Contacts:PersonContact`)..set(`Contacts:PersonContact#name`, \"New\")"
					+ "..set(`Contacts:PersonContact#firstname`, \"Nina\")")) {
				try {
					FilingFixture.change(_filer, script, contact);
				} catch (RuntimeException ex) {
					continue;
				}
				fail("Must be refused: " + script);
			}
			assertEquals("Testperson",
				FilingFixture.eval(FilingFixture.root(), "contact -> $contact.get(`Contacts:PersonContact#name`)", contact));
		} finally {
			FilingFixture.change(FilingFixture.root(), "contact -> $contact.delete()", contact);
		}
	}

	/** The persons the model may choose from, as the filing of a normal user tells them. */
	private List<String> personsToldToTheModel() {
		ScriptedProvider.install((request, turn) -> answer(request));
		FilingFixture.run(_filer, "doc -> scriniariusRead($doc)", newDocument());
		String prompt = ScriptedProvider.requests().get(1).systemPrompt();
		return prompt.substring(prompt.indexOf("Persons:\n")).lines().skip(1).toList();
	}

	private void fileWithPersons(TLObject document, List<String> names) {
		FilingFixture.change(_filer, """
			doc -> names -> $doc.scriniariusFile({
			  "title": "Letter", "kind": "letter", "tags": [], "persons": $names
			})""", document, names);
	}

	private static Set<?> persons(TLObject document) {
		return Set.copyOf((Collection<?>) FilingFixture.eval(FilingFixture.root(),
			"doc -> $doc.get(`scriniarius:Document#persons`)", document));
	}

	private static TLObject contact(Person account) {
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"account -> $account.get(`tl.accounts:Person#contact`)", account);
	}

	/** A person without an account, as the administrator creates one. */
	private static TLObject newContact(String name, String firstName) {
		return (TLObject) FilingFixture.change(FilingFixture.root(), """
			name -> firstName -> new(`Contacts:PersonContact`)
			  ..set(`Contacts:PersonContact#name`, $name)
			  ..set(`Contacts:PersonContact#firstname`, $firstName)""", name, firstName);
	}

	private static String label(TLObject object) {
		return MetaLabelProvider.INSTANCE.getLabel(object);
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
			 "amount": 0.0, "currency": "EUR", "numbers": [{"label": "null", "number": "null"}], "dueDate": "null", "cancellationDate": " NULL ",
			 "expiryDate": "", "keepUntil": null, "summary": "A receipt.", "text": "INV-4711 Total 0.00 EUR"}""", """
			{"correspondent": "null", "tags": [], "persons": []}""");
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals("filed", state(document));
		assertEquals(Boolean.TRUE, FilingFixture.eval(FilingFixture.root(), """
			doc -> $doc.get(`scriniarius:Document#documentDate`) != null
			  && [$doc.get(`scriniarius:Document#correspondent`), $doc.get(`scriniarius:Document#numbers`).firstElement(),
			    $doc.get(`scriniarius:Document#dueDate`), $doc.get(`scriniarius:Document#cancellationDate`),
			    $doc.get(`scriniarius:Document#expiryDate`), $doc.get(`scriniarius:Document#keepUntil`)]
			    .filter(value -> $value != null && $value != "").isEmpty()""", document));
		assertEquals("No correspondent is created.", 2.0,
			FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:Correspondent`).size()"));
	}

	/** The correspondent gets the address of the sender, unless it has one. */
	public void testAddressOfTheSender() {
		TLObject document = newDocument();
		describeAs(DESCRIPTION, ASSIGNMENT);
		FilingFixture.change(_filer, FILE, document);
		assertEquals("Example Street 1\n12345 Example Town", address(document));

		describeAs(DESCRIPTION.replace("Example Street 1", "Other Street 2"), ASSIGNMENT);
		FilingFixture.change(_filer, FILE, document);
		assertEquals("Example Street 1\n12345 Example Town", address(document));

		describeAs(DESCRIPTION.replace("\"Example Street 1\\n12345 Example Town\"", "null"),
			ASSIGNMENT.replace("Municipal Utilities Example Town", "Unknown Sender"));
		FilingFixture.change(_filer, FILE, document);
		assertNull(address(document));
	}

	private static Object address(TLObject document) {
		return FilingFixture.eval(FilingFixture.root(),
			"doc -> $doc.get(`scriniarius:Document#correspondent`).get(`scriniarius:Correspondent#address`)", document);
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

	/** A letter that states only its month gets the first day of it; a term does not, since that day would be made up. */
	public void testMonthWithoutDay() {
		describeAs(DESCRIPTION.replace("\"2026-11-27\"", "\"2026-11\"").replace("2026-12-11", "2026-12"), ASSIGNMENT);
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals(List.of("2026-11-01", true), FilingFixture.eval(FilingFixture.root(), """
			doc -> [dateFormat("yyyy-MM-dd").format($doc.get(`scriniarius:Document#documentDate`)),
			  $doc.get(`scriniarius:Document#dueDate`) == null]""", document));
		String hint = message(document);
		assertTrue(hint, hint.contains("2026-12") && !hint.contains("2026-11"));

		describeAs(DESCRIPTION.replace("\"2026-11-27\"", "\"2026-13\""), ASSIGNMENT);
		FilingFixture.change(_filer, FILE, document);

		assertTrue("There is no month 13.", message(document).contains("2026-13"));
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

	/** What the first step has not found, the second one looks for in the text, in both of its requests. */
	public void testMissingDateAndAmount() {
		describeAs(WITHOUT_DATE_AND_AMOUNT, assignment("\"documentDate\": \"30.9.2026\", \"amount\": 84.5, \"currency\": \"EUR\""));
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		assertEquals("There is no further request.", 3, ScriptedProvider.requests().size());
		assertLookedFor("documentDate", true);
		assertLookedFor("amount", true);
		assertLookedFor("currency", true);
		assertEquals("The due date stays a due date.", List.of("2026-09-30", "2026-12-11", 84.5, "EUR"), values(document));

		// Only the amount is missing: the date of the first step stays.
		describeAs(WITHOUT_DATE_AND_AMOUNT.replace("\"documentDate\": null", "\"documentDate\": \"2026-11-27\""),
			assignment("\"documentDate\": \"2026-09-30\", \"amount\": 1.5, \"currency\": \"USD\""));
		FilingFixture.change(_filer, FILE, document);
		assertLookedFor("documentDate", false);
		assertLookedFor("amount", true);
		assertEquals(List.of("2026-11-27", "2026-12-11", 1.5, "USD"), values(document));
	}

	/** What the first step has found is not asked for again, and not replaced. An amount of zero is one. */
	public void testNothingIsMissing() {
		describeAs(DESCRIPTION.replace("84.5,", "0.0,"),
			assignment("\"documentDate\": \"2026-09-30\", \"amount\": 1.5, \"currency\": \"USD\""));
		TLObject document = newDocument();

		FilingFixture.change(_filer, FILE, document);

		for (String name : List.of("documentDate", "amount", "currency")) {
			assertLookedFor(name, false);
		}
		assertEquals(List.of("2026-11-27", "2026-12-11", 0.0, "EUR"), values(document));
	}

	/** A document that states no date, not even a due date, has none: a term is not its date. */
	public void testNoDateAtAll() {
		String description = WITHOUT_DATE_AND_AMOUNT.replace("\"2026-12-11\"", "null")
			.replace("\"cancellationDate\": null, \"expiryDate\": null", "\"cancellationDate\": \"2030-01-31\", \"expiryDate\": \"2031-01-31\"");
		for (String none : List.of("null", "\"null\"")) {
			describeAs(description, assignment("\"documentDate\": " + none + ", \"amount\": " + none + ", \"currency\": " + none));
			TLObject document = newDocument();

			FilingFixture.change(_filer, FILE, document);

			assertEquals("filed", state(document));
			assertEquals(List.of("-", "-", "-", "-"), values(document));
			assertNull(message(document));
		}
	}

	/** Without any other date, the due date is that of the document, unless the document has one already. */
	public void testDueDateIsTheDate() {
		describeAs(WITHOUT_DATE_AND_AMOUNT, ASSIGNMENT);
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);
		assertEquals(List.of("2026-12-11", "2026-12-11", "-", "-"), values(document));

		describeAs(WITHOUT_DATE_AND_AMOUNT.replace("2026-12-11", "2027-01-11"), ASSIGNMENT);
		FilingFixture.change(_filer, FILE, document);
		assertEquals("It is an ordinary date.", List.of("2026-12-11", "2027-01-11", "-", "-"), values(document));
	}

	/** A date that only fits stays behind the one the document has, also behind one entered while it is read. */
	public void testDocumentKeepsItsDate() {
		String setDate = "doc -> $doc.set(`scriniarius:Document#documentDate`, dateFormat(\"yyyy-MM-dd\").parse(\"2026-01-02\"))";
		describeAs(WITHOUT_DATE_AND_AMOUNT, assignment("\"documentDate\": \"2026-09-30\""));
		TLObject dated = newDocument();
		FilingFixture.change(_filer, setDate, dated);
		FilingFixture.change(_filer, FILE, dated);
		assertEquals("2026-01-02", values(dated).get(0));

		TLObject document = newDocument();
		Object reading = FilingFixture.run(_filer, "doc -> scriniariusRead($doc)", document);
		FilingFixture.change(_filer, setDate, document);
		FilingFixture.change(_filer, "doc -> reading -> scriniariusFile($doc, $reading)", document, reading);
		assertEquals("2026-01-02", values(document).get(0));

		describeAs(DESCRIPTION, ASSIGNMENT);
		FilingFixture.change(_filer, FILE, document);
		assertEquals("The date of issue replaces it, as before.", "2026-11-27", values(document).get(0));
	}

	/** The currency found with an amount belongs to it. */
	public void testCurrencyOfTheAmount() {
		describeAs(WITHOUT_DATE_AND_AMOUNT.replace("\"currency\": null", "\"currency\": \"EUR\""),
			assignment("\"amount\": 1.5, \"currency\": \"USD\""));
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);
		assertEquals(List.of(1.5, "USD"), values(document).subList(2, 4));
	}

	/** A date that could not be read is told, unless the second step has found it. The due date does not settle it. */
	public void testUnreadableDateIsLookedFor() {
		String unreadable = WITHOUT_DATE_AND_AMOUNT.replace("\"documentDate\": null", "\"documentDate\": \"05/06/2026\"")
			.replace("\"expiryDate\": null", "\"expiryDate\": \"in two weeks\"");
		describeAs(unreadable, assignment("\"documentDate\": \"2026-06\""));
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);
		assertLookedFor("documentDate", true);
		assertEquals("The first day of the month, as in the first step.", "2026-06-01", values(document).get(0));
		String hint = message(document);
		assertTrue(hint, hint.contains("in two weeks") && !hint.contains("05/06/2026"));

		describeAs(unreadable, assignment("\"documentDate\": \"05/06/2026\""));
		document = newDocument();
		FilingFixture.change(_filer, FILE, document);
		assertEquals("2026-12-11", values(document).get(0));
		hint = message(document);
		assertTrue(hint, hint.contains("in two weeks") && hint.contains("05/06/2026"));
	}

	/** The second step gets the end of a long text as well, if it has to look for something. */
	public void testEndOfALongText() {
		String text = "a".repeat(4000) + "NEVER" + "b".repeat(1995) + "LAST" + "c".repeat(1996);
		assertTold(DESCRIPTION, text, "Text:\n" + "a".repeat(4000) + "\n\n");
		assertTold(WITHOUT_DATE_AND_AMOUNT, text, "Text:\n" + "a".repeat(4000) + "\n[...]\nLAST" + "c".repeat(1996) + "\n\n");

		String shorter = "a".repeat(4000) + "END" + "b".repeat(1997);
		assertTold(DESCRIPTION, shorter, "Text:\n" + "a".repeat(4000) + "\n\n");
		assertTold(WITHOUT_DATE_AND_AMOUNT, shorter, "Text:\n" + shorter + "\n\n");
	}

	private void assertTold(String description, String text, String expected) {
		describeAs(description.replace("Invoice INV-4711\\nTotal 84.50 EUR", text), ASSIGNMENT);
		FilingFixture.run(_filer, "doc -> scriniariusRead($doc)", newDocument());
		String message = ScriptedProvider.requests().get(1).messages().toString();
		assertTrue(message, message.contains(expected));
	}

	/** What a stored document has not, a person may have removed: it is not looked for, and the due date is not taken. */
	public void testStoredWithoutDateAndAmount() {
		ScriptedProvider.install((request, turn) -> answer(request));
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);
		FilingFixture.change(_filer, """
			doc -> area -> {
			  $doc.set(`scriniarius:Document#documentDate`, null);
			  $doc.set(`scriniarius:Document#amount`, null);
			  scriniariusMove($doc, $area);
			}""", document, FilingFixture.area("Other"));

		describeAs(DESCRIPTION, assignment("\"documentDate\": \"2026-09-30\", \"amount\": 1.5, \"currency\": \"USD\""));
		FilingFixture.change(_filer, "doc -> scriniariusFile($doc, scriniariusReadStored($doc))", document);

		assertEquals("Assign and write down.", 2, ScriptedProvider.requests().size());
		assertLookedFor("documentDate", false);
		assertLookedFor("amount", false);
		assertEquals(List.of("-", "2026-12-11", "-", "EUR"), values(document));
	}

	/** Whether the two requests of the second step, the last ones, ask for the given value. */
	private static void assertLookedFor(String name, boolean expected) {
		List<ProviderRequest> requests = ScriptedProvider.requests();
		ProviderRequest assign = requests.get(requests.size() - 2);
		assertFalse(assign.tools().isEmpty());
		ProviderRequest writeDown = requests.get(requests.size() - 1);
		assertEquals(assign.systemPrompt(), expected, assign.systemPrompt().contains(name));
		assertEquals(writeDown.systemPrompt(), expected, writeDown.systemPrompt().contains(name));
		Map<?, ?> schema = writeDown.responseFormat().schema();
		assertEquals(expected, ((Map<?, ?>) schema.get("properties")).containsKey(name));
		assertEquals(expected, ((Collection<?>) schema.get("required")).contains(name));
	}

	/** Date, due date, amount and currency of the document, "-" for what it does not have. */
	private static List<?> values(TLObject document) {
		return (List<?>) FilingFixture.eval(FilingFixture.root(), """
			doc -> {
			  day = date -> if($date == null, "-", dateFormat("yyyy-MM-dd").format($date));
			  amount = $doc.get(`scriniarius:Document#amount`);
			  currency = $doc.get(`scriniarius:Document#currency`);
			  [$day($doc.get(`scriniarius:Document#documentDate`)), $day($doc.get(`scriniarius:Document#dueDate`)),
			    if($amount == null, "-", $amount), if($currency == null || $currency == "", "-", $currency)];
			}""", document);
	}

	/** {@link #ASSIGNMENT} with further entries. */
	private static String assignment(String further) {
		return ASSIGNMENT.replace("\"persons\": []", "\"persons\": [], " + further);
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
			 "amount": 0.0, "currency": "EUR", "numbers": [], "dueDate": null, "cancellationDate": null,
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

	/**
	 * What was read once is not read again: filing again asks the model nothing, moving to another area
	 * only for correspondent, tags and persons, and what a person has corrected stays.
	 */
	public void testStoredTextIsNotReadAgain() {
		ScriptedProvider.install((request, turn) -> answer(request));
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);
		FilingFixture.change(_filer, "doc -> $doc.set(`scriniarius:Document#name`, \"Corrected\")", document);

		ScriptedProvider.install((request, turn) -> answer(request));
		FilingFixture.change(_filer, "doc -> scriniariusPlace($doc)", document);
		assertEquals("filed", state(document));
		assertEquals(0, ScriptedProvider.requests().size());

		TLObject other = FilingFixture.area("Other");
		FilingFixture.dossiers(other, List.of("There"));
		FilingFixture.mark(other, "There", "INV-4711", null);
		FilingFixture.change(_filer, "doc -> area -> scriniariusMove($doc, $area)", document, other);
		FilingFixture.change(_filer, "doc -> scriniariusFile($doc, scriniariusReadStored($doc))", document);

		assertEquals("Assign and write down, but not describe.", 2, ScriptedProvider.requests().size());
		assertEquals(List.of("Corrected", "2026-11-27", 84.5, "Invoice", "There", "Municipal Utilities Example Town"),
			FilingFixture.eval(FilingFixture.root(), """
				doc -> [$doc.get(`scriniarius:Document#name`),
				  dateFormat("yyyy-MM-dd").format($doc.get(`scriniarius:Document#documentDate`)),
				  $doc.get(`scriniarius:Document#amount`), label($doc.get(`scriniarius:Document#kind`), "en"),
				  label($doc.get(`scriniarius:Document#dossiers`).singleElement()),
				  label($doc.get(`scriniarius:Document#correspondent`))]""", document));
	}

	/** A reading stores the numbers the text has; a later one replaces them, one from the stored text does not. */
	public void testNumbersAreStored() {
		describeAs(DESCRIPTION.replace("\"number\": \"INV-4711\"}", "\"number\": \"INV-4711\"}, {\"label\": \"Made up\", \"number\": \"999888\"}"),
			ASSIGNMENT);
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);
		assertEquals(List.of("Invoice INV-4711"), numbers(document));

		FilingFixture.change(_filer, FILE, document);
		assertEquals(List.of("Invoice INV-4711"), numbers(document));
		assertEquals("The former ones are deleted.", 1.0,
			FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:DocumentNumber`).size()"));

		FilingFixture.change(_filer, "doc -> $doc.get(`scriniarius:Document#numbers`).singleElement()"
			+ ".set(`scriniarius:DocumentNumber#number`, \"INV-4712\")", document);
		FilingFixture.change(_filer, "doc -> scriniariusFile($doc, scriniariusReadStored($doc))", document);
		assertEquals("What a person has corrected stays.", List.of("Invoice INV-4712"), numbers(document));

		FilingFixture.change(_filer, "doc -> $doc.delete()", document);
		assertEquals(0.0, FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:DocumentNumber`).size()"));
	}

	/** The numbers offered as marks are the stored ones; the model is asked only for a document without. */
	public void testKnownNumbers() {
		ScriptedProvider.install((request, turn) -> answer(request));
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);

		ScriptedProvider.install((request, turn) -> Reply.text("""
			{"numbers": [{"label": "Invoice", "number": "INV-4711"}, {"label": "Total", "number": "84.50"}]}"""));
		String known = "doc -> scriniariusKnownNumbers($doc).map(n -> $n[\"label\"] + \" \" + $n[\"number\"])";
		assertEquals(List.of("Invoice INV-4711"), FilingFixture.run(_filer, known, document));
		assertEquals("The model is not asked.", 0, ScriptedProvider.requests().size());

		FilingFixture.change(_filer, "doc -> $doc.set(`scriniarius:Document#numbersRead`, null)", document);
		assertEquals(List.of("Invoice INV-4711", "Total 84.50"), FilingFixture.run(_filer, known, document));
		assertEquals(1, ScriptedProvider.requests().size());
	}

	private static Object numbers(TLObject document) {
		return FilingFixture.eval(FilingFixture.root(), "doc -> $doc.get(`scriniarius:Document#numbers`)"
			+ ".map(n -> $n.get(`scriniarius:DocumentNumber#label`) + \" \" + $n.get(`scriniarius:DocumentNumber#number`))", document);
	}

	/** The model names the numbers of the stored text; one the text does not have is left out, and one is there once. */
	public void testNumbersOfADocument() {
		ScriptedProvider.install((request, turn) -> answer(request));
		TLObject document = newDocument();
		FilingFixture.change(_filer, FILE, document);

		ScriptedProvider.install((request, turn) -> Reply.text("""
			{"numbers": [{"label": "Invoice", "number": "INV-4711"}, {"label": "Made up", "number": "999888"},
			 {"label": "Invoice no.", "number": "INV-4711"}]}"""));
		Object numbers = FilingFixture.run(_filer, "doc -> scriniariusNumbers($doc).map(n -> $n[\"label\"] + \" \" + $n[\"number\"])", document);

		assertEquals(List.of("Invoice INV-4711"), numbers);
		ProviderRequest request = ScriptedProvider.requests().get(0);
		assertTrue("The model gets the stored text.", request.messages().toString().contains("Total 84.50 EUR"));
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
			area -> {
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, "Scan");
			  $document.set(`scriniarius:Document#file`,
			    binary(name: "scan.txt", data: "Invoice INV-4711\\nTotal 84.50 EUR", contentType: "text/plain", encoding: "utf-8"));
			  $document.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`);
			  $document;
			}""", FilingFixture.area());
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
