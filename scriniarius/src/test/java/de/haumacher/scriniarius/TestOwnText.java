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

import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.text.TextSamples;

/**
 * The text of a PDF that has one on every page is taken from the file ({@code scriniariusOwnText}), and
 * the language model only names what is in the pictures of it. Of every other file, it copies the text.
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

	/** The model is not asked for the text, and what it may give nevertheless is not used. */
	public void testTextOfTheFile() throws Exception {
		byte[] file = TextSamples.pdf(List.of(BILL, List.of("Page 2")));
		TLObject document = read(file, null, "4711", "55512");

		assertAsked("pictureText", "text");
		assertEquals("Bill of the water works for the month of March\nCustomer 4711\n\nPage 2", text(document));
		assertEquals("A number that is not in the text is left out.", List.of("4711"), numbers(document));
		assertEquals("unmatched", state(document));
		assertTrue("The model gets the file as before.",
			ScriptedProvider.requests().get(0).messages().toString().contains(Base64.getEncoder().encodeToString(file)));
	}

	/** The model gets the first pages only, the text has all of them. */
	public void testLongFile() throws Exception {
		TLObject document = read(TextSamples.pdf(IntStream.rangeClosed(1, 25).mapToObj(n -> List.of("This is sheet " + n)).toList()), null);

		assertTrue(text(document), text(document).startsWith("This is sheet 1\n") && text(document).endsWith("This is sheet 25"));
	}

	/** What is only in a picture is appended, also a number, and nothing that the file says already. */
	public void testTextInPictures() throws Exception {
		TLObject document = read(TextSamples.pdf(List.of(BILL)),
			"  Customer   4711 \\nMeter 204711\\n\\nof the water\\nCustomer 471\\nwater works", "4711", "204711", "471", "55512");

		assertEquals(String.join("\n", BILL) + "\n\nMeter 204711\nCustomer 471", text(document));
		assertEquals(List.of("4711", "204711", "471"), numbers(document));

		for (String nothing : Arrays.asList("null", " ", "Customer 4711")) {
			assertEquals(String.join("\n", BILL), text(read(TextSamples.pdf(List.of(BILL)), nothing)));
		}
	}

	/** Every other file is read as before: the model copies its text. */
	public void testCopiedText() throws Exception {
		var scan = TextSamples.scan(TextSamples.GERMAN);
		byte[] bill = TextSamples.pdf(List.of(BILL));
		Map<String, byte[]> files = Map.of(
			"A page is a scan", TextSamples.mixed(BILL, scan, BILL),
			"A page is empty", TextSamples.pdf(Arrays.asList(BILL, null)),
			"A scan with recognized text", TextSamples.recognized(scan, TextSamples.GERMAN),
			"A scan with a stamp", TextSamples.stamped(scan, "Received 0815"),
			"Damaged", Arrays.copyOf(bill, 200),
			"With a password", TextSamples.encrypted(bill, "invented"));
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			TLObject document = read(file.getValue(), "In a picture", "55512", "4711");

			assertAsked("text", "pictureText");
			assertEquals(file.getKey(), COPIED, text(document));
			assertEquals(file.getKey(), List.of("55512"), numbers(document));
		}

		read(BinaryDataFactory.createBinaryData("Customer 4711".getBytes("UTF-8"), "text/plain", "bill.txt"), true, null);
		assertAsked("text", "pictureText");
		// The model of the tests reads no pictures, so it is not asked about one.
		assertNull(FilingFixture.eval(_user, "file -> scriniariusOwnText($file)",
			BinaryDataFactory.createBinaryData(TextSamples.png(scan), "image/png", "scan.png")));
	}

	/** A model that says it got nothing is believed, though the file has text. */
	public void testNotReadable() throws Exception {
		TLObject document = read(pdf(TextSamples.pdf(List.of(BILL))), false, null);

		assertEquals("failed", state(document));
		assertNull(text(document));
	}

	/** What differs from document to document comes last: a provider need not process the beginning again. */
	public void testSameBeginning() throws Exception {
		read(TextSamples.pdf(List.of(BILL)), null);
		String own = ScriptedProvider.requests().get(0).systemPrompt();
		read(TextSamples.pdf(Arrays.asList(BILL, null)), null);
		String copied = ScriptedProvider.requests().get(0).systemPrompt();

		int start = own.indexOf("\n- pictureText: ");
		assertTrue(own, start > 0);
		assertTrue(copied, copied.substring(start).startsWith("\n- text: "));
		assertEquals(own.substring(0, start), copied.substring(0, start));
	}

	/** Which of the two texts the model was asked for, in the schema and in the instructions. */
	private static void assertAsked(String expected, String other) {
		ProviderRequest request = ScriptedProvider.requests().get(0);
		Map<?, ?> schema = request.responseFormat().schema();
		for (Object names : List.of(((Map<?, ?>) schema.get("properties")).keySet(), schema.get("required"))) {
			assertTrue(names.toString(), ((Iterable<?>) names).toString().matches(".*\\b" + expected + "\\b.*"));
			assertFalse(names.toString(), ((Iterable<?>) names).toString().matches(".*\\b" + other + "\\b.*"));
		}
		assertTrue(request.systemPrompt(), request.systemPrompt().contains("\n- " + expected + ": "));
		assertFalse(request.systemPrompt(), request.systemPrompt().contains("\n- " + other + ": "));
	}

	private TLObject read(byte[] pdf, String pictureText, String... numbers) {
		return read(pdf(pdf), true, pictureText, numbers);
	}

	private static BinaryData pdf(byte[] content) {
		return BinaryDataFactory.createBinaryData(content, PDF, "bill.pdf");
	}

	/** Files a document as the reading does. The model gives a text of its own, whatever it is asked for. */
	private TLObject read(BinaryData file, boolean readable, String pictureText, String... numbers) {
		String description = "{\"readable\": " + readable + ", \"title\": \"Bill\", \"kind\": \"invoice\", \"numbers\": ["
			+ String.join(", ", Arrays.stream(numbers).map(n -> "{\"label\": \"No.\", \"number\": \"" + n + "\"}").toList())
			+ "], \"text\": \"" + COPIED + "\", \"pictureText\": " + (pictureText == null ? "null" : "\"" + pictureText + "\"") + "}";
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
