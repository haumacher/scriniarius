/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import junit.framework.TestCase;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;

import com.top_logic.ai.core.provider.PdfInput;
import com.top_logic.ai.core.provider.catalog.ModelInfo;
import com.top_logic.ai.core.tools.perception.ModelPerception;
import com.top_logic.basic.io.binary.BinaryDataFactory;

/**
 * Which files a model sees, depending on what the catalog says about it and on how a PDF reaches it.
 */
public class TestFilingFunctions extends TestCase {

	private static final List<String> TEXT_ONLY = List.of("text");

	/** A model that reads images sees everything, and so may one the catalog does not know. */
	public void testModelThatMayReadImages() throws IOException {
		for (PdfInput input : PdfInput.values()) {
			for (ModelPerception model : List.of(model(List.of("text", "image"), input), new ModelPerception("m", null, input))) {
				assertTrue(sees(model, pdf(null, null), "application/pdf"));
				assertTrue(sees(model, new byte[] { 1 }, "image/jpeg"));
			}
		}
	}

	/** A model for text only sees text, and a PDF as soon as one of its pages has text. */
	public void testModelForTextOnly() throws IOException {
		for (PdfInput input : PdfInput.values()) {
			ModelPerception model = model(TEXT_ONLY, input);
			assertFalse(sees(model, pdf(null, null, null), "application/pdf"));
			assertFalse(sees(model, pdf(null, null), "application/octet-stream"));
			assertTrue(sees(model, pdf(null, null, "Invoice"), "application/pdf"));
			assertFalse(sees(model, new byte[] { 1 }, "image/jpeg"));
			assertTrue(sees(model, "Invoice".getBytes(StandardCharsets.UTF_8), "text/plain"));
		}
	}

	/** A provider may read the pages of a PDF for a model that reads no images. */
	public void testModelForPdf() throws IOException {
		assertTrue(sees(model(List.of("text", "pdf"), PdfInput.FILE), pdf((String) null), "application/pdf"));
		assertFalse(sees(model(List.of("text", "pdf"), PdfInput.CONVERT), pdf((String) null), "application/pdf"));
	}

	/** A broken PDF is not taken for a scan. */
	public void testBrokenPdf() throws IOException {
		assertTrue(sees(model(TEXT_ONLY, PdfInput.CONVERT), "%PDF-broken".getBytes(StandardCharsets.UTF_8), "application/pdf"));
	}

	private static boolean sees(ModelPerception model, byte[] content, String type) throws IOException {
		return FilingFunctions.sees(model, BinaryDataFactory.createBinaryData(content, type, "file"));
	}

	private static ModelPerception model(List<String> input, PdfInput pdfInput) {
		return new ModelPerception("m", new ModelInfo("m", null, null,
			new ModelInfo.ModelCapabilities(false, true, true, false, false,
				new ModelInfo.ModelModalities(input, List.of("text")), null, ModelInfo.ReasoningOptions.NONE),
			null, null, false, null), pdfInput);
	}

	/** A PDF with a page for each text; a page without text for <code>null</code>. */
	private static byte[] pdf(String... texts) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (PDDocument document = new PDDocument()) {
			for (String text : texts) {
				PDPage page = new PDPage();
				document.addPage(page);
				if (text != null) {
					try (PDPageContentStream content = new PDPageContentStream(document, page)) {
						content.beginText();
						content.setFont(new PDType1Font(FontName.HELVETICA), 12);
						content.newLineAtOffset(72, 700);
						content.showText(text);
						content.endText();
					}
				}
			}
			document.save(result);
		}
		return result.toByteArray();
	}
}
