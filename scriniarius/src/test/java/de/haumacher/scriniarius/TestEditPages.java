/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import junit.framework.Test;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.apache.pdfbox.text.PDFTextStripper;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * Storing what was edited in the dialog <i>Edit pages</i>, and adding a page to a document.
 */
public class TestEditPages extends BasicTestCase {

	private static final String STATE = "d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)";

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("pages-test-user");
		FilingFixture.clearArchive();
		FilingFixture.dossiers(List.of("Letters", "Tax"));
		HistoryUtils.updateSessionRevision();
	}

	/** After turning and deleting, what a person has corrected is still there, and the document is not read. */
	public void testTurnAndDelete() throws Exception {
		TLObject document = document(pdf("One", "Two", "Three"), "filed");

		List<?> result = save(document, "1 turn, 2 delete");

		assertEquals(List.of(document), result);
		assertEquals(List.of("One", "Three"), texts(document));
		assertEquals("Corrected", document.tValueByName("name"));
		assertEquals(Double.valueOf(12.5), document.tValueByName("amount"));
		assertEquals("filed", eval(STATE, document));
		assertEquals(fingerprint(document), document.tValueByName("fingerprint"));
	}

	/** Without a change, nothing is stored: a picture stays a picture. */
	public void testNoChange() throws Exception {
		BinaryData picture = picture();
		TLObject document = document(picture, "filed");
		long before = HistoryUtils.getLastRevision().getCommitNumber();

		save(document, "1 turn, 1 turn, 1 turn, 1 turn");

		assertEquals(before, HistoryUtils.getLastRevision().getCommitNumber());
		assertEquals(picture, document.tValueByName("file"));

		save(document, "1 turn");
		assertEquals("photo.pdf", ((BinaryData) document.tValueByName("file")).getName());
		assertEquals("application/pdf", ((BinaryData) document.tValueByName("file")).getContentType());
	}

	/** Each part is a document in the same area and dossiers, waiting to be read. */
	public void testSplit() throws Exception {
		for (String state : List.of("filed", "duplicate", "failed")) {
			TLObject document = document(pdf("One", "Two", "Three", "Four"), state);

			List<?> result = save(document, "2 split, 4 split");

			assertEquals(3, result.size());
			assertEquals(document, result.get(0));
			List<List<String>> texts = new ArrayList<>();
			for (Object part : result) {
				TLObject object = (TLObject) part;
				texts.add(texts(object));
				assertEquals("pending", eval(STATE, object));
				assertEquals(document.tValueByName("area"), object.tValueByName("area"));
				assertEquals(toSet((java.util.Collection<?>) document.tValueByName("dossiers")),
					toSet((java.util.Collection<?>) object.tValueByName("dossiers")));
				assertEquals(2, ((java.util.Collection<?>) object.tValueByName("dossiers")).size());
				assertEquals(fingerprint(object), object.tValueByName("fingerprint"));
			}
			assertEquals(List.of(List.of("One"), List.of("Two", "Three"), List.of("Four")), texts);
			assertEquals("Corrected (2)", ((TLObject) result.get(1)).tValueByName("name"));
			assertEquals(_user, ((TLObject) result.get(1)).tValueByName("owner"));
		}
	}

	/** Not while the document is being read, and not if its file is another one than that shown. */
	public void testRefused() throws Exception {
		BinaryData shown = pdf("One", "Two");
		for (String state : List.of("pending", "reading")) {
			TLObject queued = document(shown, state);
			assertRefused("being read", () -> save(queued, "1 turn"));
		}

		TLObject changed = document(shown, "filed");
		FilingFixture.change(_user, "d -> f -> $d.set(`scriniarius:Document#file`, $f)", changed, pdf("Other", "Two"));
		HistoryUtils.updateSessionRevision();
		assertRefused("changed meanwhile", () -> save(changed, shown, "1 delete"));
		assertEquals(List.of("Other", "Two"), texts(changed));
	}

	/** A page is added to an uploaded PDF, after an edit, and to a picture; the document is read again. */
	public void testAddPage() throws Exception {
		TLObject document = document(pdf("One", "Two"), "filed");
		save(document, "1 delete");
		add(document);
		assertEquals(List.of("Two", ""), texts(document));
		assertEquals("pending", eval(STATE, document));
		assertEquals(fingerprint(document), document.tValueByName("fingerprint"));

		TLObject photo = document(picture(), "filed");
		add(photo);
		assertEquals(List.of("", ""), texts(photo));

		TLObject broken = document(BinaryDataFactory.createBinaryData(new byte[] { '%', 'P', 'D', 'F' }, "application/pdf", "x.pdf"), "failed");
		assertRefused("ERROR_DAMAGED", () -> add(broken));
	}

	/** The original added again after an edit is a new document. */
	public void testOriginalAgain() throws Exception {
		BinaryData original = pdf("One", "Two");
		TLObject document = document(original, "filed");
		save(document, "2 delete");
		assertNull(eval("d -> f -> scriniariusExisting($d.get(`scriniarius:Document#area`), $f)", document, original));
		assertEquals(document, eval("d -> scriniariusExisting($d.get(`scriniarius:Document#area`), $d.get(`scriniarius:Document#file`))", document));
	}

	private interface Action {
		void run() throws Exception;
	}

	/** The reason is a text a script fails with, or the key of a message, which a full run shows translated. */
	private static void assertRefused(String reason, Action action) throws Exception {
		try {
			action.run();
		} catch (RuntimeException ex) {
			StringBuilder messages = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				messages.append(cause.getMessage()).append("\n");
				if (cause instanceof TopLogicException failure) {
					messages.append(failure.getErrorKey()).append("\n");
				}
			}
			assertTrue(messages.toString(), messages.toString().contains(reason));
			return;
		}
		fail("Refused: " + reason);
	}

	private void add(TLObject document) throws IOException {
		FilingFixture.change(_user, "d -> p -> scriniariusPagesAdd($d, $p)", document, List.of(picture()));
		HistoryUtils.updateSessionRevision();
	}

	private List<?> save(TLObject document, String changes) {
		return save(document, (BinaryData) document.tValueByName("file"), changes);
	}

	/** Saves the changes, each given as the number of a page and what happens to it. */
	private List<?> save(TLObject document, BinaryData file, String changes) {
		Object result = FilingFixture.change(_user, """
			d -> file -> changes -> {
			  arrangement = $changes.reduce(scriniariusPagesOriginal(scriniariusPagesPictures($file).size()),
			    a -> c -> scriniariusPagesChange($a, $c[0], $c[1]));
			  scriniariusPagesSave($d, $file, $arrangement);
			}""", document, file,
			List.of(changes.split(", ")).stream().map(c -> List.of(Integer.valueOf(c.split(" ")[0]), c.split(" ")[1])).toList());
		HistoryUtils.updateSessionRevision();
		return result instanceof List<?> list ? list : List.of(result);
	}

	private TLObject document(BinaryData file, String state) {
		TLObject result = (TLObject) FilingFixture.change(_user, """
			area -> file -> state -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, "Corrected")
			  ..set(`scriniarius:Document#amount`, 12.5)
			  ..set(`scriniarius:Document#file`, $file)
			  ..set(`scriniarius:Document#fingerprint`, scriniariusFingerprint($file))
			  ..set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`))
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState`.get(`tl.model:TLEnumeration#classifiers`)
			    .filter(c -> $c.get(`tl.model:TLClassifier#name`) == $state).singleElement())""",
			FilingFixture.area(), file, state);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private Object eval(String script, Object... arguments) {
		return FilingFixture.eval(_user, script, arguments);
	}

	private Object fingerprint(TLObject document) {
		return eval("d -> scriniariusFingerprint($d.get(`scriniarius:Document#file`))", document);
	}

	private static List<String> texts(TLObject document) throws IOException {
		List<String> result = new ArrayList<>();
		try (InputStream in = ((BinaryData) document.tValueByName("file")).getStream();
				PDDocument pdf = Loader.loadPDF(in.readAllBytes())) {
			for (int n = 1; n <= pdf.getNumberOfPages(); n++) {
				PDFTextStripper stripper = new PDFTextStripper();
				stripper.setStartPage(n);
				stripper.setEndPage(n);
				result.add(stripper.getText(pdf).replaceAll("\\s", ""));
			}
		}
		return result;
	}

	private static BinaryData pdf(String... texts) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (PDDocument document = new PDDocument()) {
			for (String text : texts) {
				PDPage page = new PDPage();
				document.addPage(page);
				try (PDPageContentStream content = new PDPageContentStream(document, page)) {
					content.beginText();
					content.setFont(new PDType1Font(FontName.HELVETICA), 12);
					content.newLineAtOffset(72, 700);
					content.showText(text);
					content.endText();
				}
			}
			document.save(result);
		}
		return BinaryDataFactory.createBinaryData(result.toByteArray(), "application/pdf", "letter.pdf");
	}

	private static BinaryData picture() throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(200, 300, BufferedImage.TYPE_INT_RGB), "jpeg", result);
		return BinaryDataFactory.createBinaryData(result.toByteArray(), "image/jpeg", "photo.jpg");
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestEditPages.class);
	}
}
