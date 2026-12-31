/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.message.TextContent;
import com.top_logic.ai.core.message.UserMessage;
import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.text.TextSamples;

/**
 * The text of a PDF that contains some is taken from the file ({@code scriniariusOwnText}), and is all the
 * language model gets. Of every other file, it gets the pages and copies the text.
 */
public class TestOwnText extends BasicTestCase {

	private static final String PDF = "application/pdf";

	private static final String ASSIGNMENT = "{\"correspondent\": null, \"tags\": [], \"persons\": []}";

	/** What the model gives as the text of a document. The files do not have it. */
	private static final String COPIED = "Copied by the model 55512";

	private static final List<String> BILL = List.of("Bill of the water works for the month of March", "Customer 4711");

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("own-text-test-user");
		FilingFixture.clearArchive();
	}

	/** The model gets the text and not the file. It is not asked for the text, and what it may give nevertheless is not used. */
	public void testTextOfTheFile() throws Exception {
		TLObject document = read(TextSamples.pdf(List.of(BILL, List.of("Page 2"))), "4711", "55512");

		assertAsked(false);
		assertEquals("Bill of the water works for the month of March\nCustomer 4711\n\nPage 2", text(document));
		assertEquals("A number that is not in the text is left out.", List.of("4711"), numbers(document));
		assertEquals("unmatched", state(document));
		assertEquals("The name of the file may tell something, too.", List.of("File: bill.pdf", text(document)), sent());
	}

	/** The model gets the beginning only, the text has all of it. */
	public void testLongFile() throws Exception {
		TLObject document = read(TextSamples.pdf(IntStream.rangeClosed(1, 25)
			.mapToObj(n -> java.util.Collections.nCopies(40, "This is sheet " + n + " " + "abcdefghij".repeat(8))).toList()));

		String text = text(document);
		assertTrue(text, text.startsWith("This is sheet 1 ") && text.contains("\nThis is sheet 25 "));
		assertEquals(text.substring(0, 60_000), sent().get(1));
	}

	/**
	 * A page that is only a picture, such as a back with small print, does not keep the model from getting the
	 * text of the others, and it does not get the picture.
	 */
	public void testPictureBesideText() throws Exception {
		var scan = TextSamples.scan(TextSamples.GERMAN);
		for (byte[] file : List.of(TextSamples.mixed(BILL, scan, BILL), TextSamples.withPicture(scan, TextSamples.GERMAN, List.of()),
				TextSamples.pdf(Arrays.asList(TextSamples.GERMAN, null)))) {
			TLObject document = read(file, "55512", "4711");

			assertAsked(false);
			assertEquals(List.of("File: bill.pdf", text(document)), sent());
			assertFalse(text(document), text(document).contains(COPIED));
			assertEquals(text(document).contains("4711") ? List.of("4711") : List.of(), numbers(document));
		}
	}

	/** Of every other file, the model gets the pages and copies the text. */
	public void testCopiedText() throws Exception {
		var scan = TextSamples.scan(TextSamples.GERMAN);
		byte[] bill = TextSamples.pdf(List.of(BILL));
		Map<String, byte[]> files = Map.of(
			"Scans with a title", TextSamples.mixed(List.of("Page 1"), scan, List.of("Page 3")),
			"A scan with recognized text", TextSamples.recognized(scan, TextSamples.GERMAN),
			"A scan with a stamp", TextSamples.stamped(scan, "Received 0815"),
			"Damaged", Arrays.copyOf(bill, 200),
			"With a password", TextSamples.encrypted(bill, "invented"));
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			TLObject document = read(file.getValue(), "55512", "4711");

			assertAsked(true);
			assertTrue(file.getKey(),
				ScriptedProvider.requests().get(0).messages().toString().contains(Base64.getEncoder().encodeToString(file.getValue())));
			assertEquals(file.getKey(), COPIED, text(document));
			assertEquals(file.getKey(), List.of("55512"), numbers(document));
		}

		read(BinaryDataFactory.createBinaryData("Customer 4711".getBytes("UTF-8"), "text/plain", "bill.txt"), true);
		assertAsked(true);
		// The model of the tests reads no pictures, so it is not asked about one.
		assertNull(FilingFixture.eval(_user, "file -> scriniariusOwnText($file)",
			BinaryDataFactory.createBinaryData(TextSamples.png(scan), "image/png", "scan.png")));
	}

	/** A model that says it got nothing is believed, though the file has text. */
	public void testNotReadable() throws Exception {
		TLObject document = read(pdf(TextSamples.pdf(List.of(BILL))), false);

		assertEquals("failed", state(document));
		assertNull(text(document));
	}

	/** What differs from document to document comes last: a provider need not process the beginning again. */
	public void testSameBeginning() throws Exception {
		read(TextSamples.pdf(List.of(BILL)));
		String own = ScriptedProvider.requests().get(0).systemPrompt();
		read(TextSamples.stamped(TextSamples.scan(TextSamples.GERMAN), "Received 0815"));
		String copied = ScriptedProvider.requests().get(0).systemPrompt();

		int start = copied.indexOf("\n\n- text: ");
		assertTrue(copied, start > 0);
		assertTrue(own, own.startsWith(copied.substring(0, start)));
	}

	/** What the model got of the document. */
	private static List<String> sent() {
		return ScriptedProvider.requests().get(0).messages().stream().filter(UserMessage.class::isInstance)
			.flatMap(message -> ((UserMessage) message).content().stream()).map(content -> ((TextContent) content).text()).toList();
	}

	/** Whether the model was asked for the text, in the schema and in the instructions. */
	private static void assertAsked(boolean expected) {
		ProviderRequest request = ScriptedProvider.requests().get(0);
		Map<?, ?> schema = request.responseFormat().schema();
		for (Object names : List.of(((Map<?, ?>) schema.get("properties")).keySet(), schema.get("required"))) {
			assertEquals(names.toString(), expected, names.toString().matches(".*\\btext\\b.*"));
		}
		assertEquals(request.systemPrompt(), expected, request.systemPrompt().contains("\n- text: "));
	}

	private TLObject read(byte[] pdf, String... numbers) {
		return read(pdf(pdf), true, numbers);
	}

	private static BinaryData pdf(byte[] content) {
		return BinaryDataFactory.createBinaryData(content, PDF, "bill.pdf");
	}

	/** Files a document as the reading does. The model gives a text of its own, whatever it is asked for. */
	private TLObject read(BinaryData file, boolean readable, String... numbers) {
		String description = "{\"readable\": " + readable + ", \"title\": \"Bill\", \"kind\": \"invoice\", \"numbers\": ["
			+ String.join(", ", Arrays.stream(numbers).map(n -> "{\"label\": \"No.\", \"number\": \"" + n + "\"}").toList())
			+ "], \"text\": \"" + COPIED + "\"}";
		ScriptedProvider.install((request, turn) -> Reply.text(
			!request.tools().isEmpty() || request.messages().toString().contains(ASSIGNMENT) ? ASSIGNMENT : description));
		return (TLObject) FilingFixture.change(_user, """
			area -> file -> {
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, "Scan");
			  $document.set(`scriniarius:Document#file`, $file);
			  scriniariusFile($document, scriniariusRead($document));
			  $document;
			}""", FilingFixture.area(), file);
	}

	private static String text(TLObject document) {
		return (String) FilingFixture.eval(FilingFixture.root(), "d -> $d.get(`scriniarius:Document#fullText`)", document);
	}

	private static Object numbers(TLObject document) {
		return FilingFixture.eval(FilingFixture.root(),
			"d -> $d.get(`scriniarius:Document#numbers`).map(n -> $n.get(`scriniarius:DocumentNumber#number`)).toList()", document);
	}

	private static Object state(TLObject document) {
		return FilingFixture.eval(FilingFixture.root(),
			"d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestOwnText.class);
	}
}
