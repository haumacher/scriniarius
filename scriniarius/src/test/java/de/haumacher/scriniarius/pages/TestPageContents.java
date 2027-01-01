/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import junit.framework.TestCase;

/**
 * Tests {@link PageContents}.
 */
@SuppressWarnings("javadoc")
public class TestPageContents extends TestCase {

	private interface Change {
		void apply(PDDocument document) throws IOException;
	}

	/** A page for each text, each with a picture. */
	private static BinaryData pages(Color color, String... texts) throws IOException {
		try (PDDocument document = new PDDocument()) {
			for (String text : texts) {
				add(document, color, text);
			}
			return file(document);
		}
	}

	private static void add(PDDocument document, Color color, String text) throws IOException {
		BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
		image.setRGB(1, 1, color.getRGB());
		PDPage page = new PDPage();
		document.addPage(page);
		try (PDPageContentStream content = new PDPageContentStream(document, page)) {
			content.drawImage(LosslessFactory.createFromImage(document, image), 50, 50, 100, 100);
			content.beginText();
			content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
			content.newLineAtOffset(50, 700);
			content.showText(text);
			content.endText();
		}
	}

	private static BinaryData file(PDDocument document) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		document.save(out);
		return BinaryDataFactory.createBinaryData(out.toByteArray(), "application/pdf", "pages.pdf");
	}

	private static BinaryData changed(BinaryData file, Change change) throws Exception {
		try (PDDocument document = PdfDocuments.load(file.getStream().readAllBytes())) {
			change.apply(document);
			return file(document);
		}
	}

	public void testSame() throws Exception {
		BinaryData file = pages(Color.RED, "One", "Two");
		assertTrue(PageContents.isSame(file, file));
		assertTrue("Saved again.", PageContents.isSame(file, changed(file, document -> document.getDocumentInformation().setTitle("Another title"))));
		assertTrue("Turned.", PageContents.isSame(file, changed(file, document -> document.getPage(1).setRotation(90))));
		assertTrue("Made in the same way.", PageContents.isSame(file, pages(Color.RED, "One", "Two")));
	}

	public void testOther() throws Exception {
		BinaryData file = pages(Color.RED, "One", "Two");
		assertFalse("Removed.", PageContents.isSame(file, changed(file, document -> document.removePage(1))));
		assertFalse("Added.", PageContents.isSame(file, changed(file, document -> add(document, Color.RED, "Three"))));
		assertFalse("Moved.", PageContents.isSame(file, pages(Color.RED, "Two", "One")));
		assertFalse("Another text.", PageContents.isSame(file, pages(Color.RED, "One", "Too")));
		assertFalse("Another picture.", PageContents.isSame(file, pages(Color.BLUE, "One", "Two")));
		assertFalse("A note.", PageContents.isSame(file, changed(file, document -> {
			PDAnnotationText note = new PDAnnotationText();
			note.setContents("Paid");
			document.getPage(0).getAnnotations().add(note);
		})));
	}

	public void testNoPages() throws Exception {
		BinaryData text = BinaryDataFactory.createBinaryData("One".getBytes(), "text/plain", "one.txt");
		assertFalse(PageContents.isSame(text, text));
		BinaryData broken = BinaryDataFactory.createBinaryData("%PDF-1.4 One".getBytes(), "application/pdf", "one.pdf");
		assertFalse(PageContents.isSame(broken, broken));
	}

}
