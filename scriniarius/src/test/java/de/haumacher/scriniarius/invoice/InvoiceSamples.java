/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

/**
 * Electronic invoices for tests, see <code>samples/README.md</code>.
 */
public class InvoiceSamples {

	/** An XRechnung in UBL: number 123456XX of 2016-04-04 over 336.90 EUR. */
	public static final String UBL = "01.01a-INVOICE_ubl.xml";

	/** The same in CII. */
	public static final String CII = "01.01a-INVOICE_uncefact.xml";

	/** A ZUGFeRD PDF: number RE-20201121/508 of 2020-11-21 over 571.04 EUR, due 2020-12-12, customer 2. */
	public static final String ZUGFERD = "MustangGnuaccountingBeispielRE-20201121_508.pdf";

	/** Number M-2026-17 of 2026-11-03 over 119 EUR. */
	public static final String MINIMUM = "minimum.xml";

	/** Number W-7001 of 2026-11-10 over 238 EUR, nothing due, customer K-5512. */
	public static final String PAID = "basic-wl-paid.xml";

	/** Number Z1-88 of 2015-03-05 over 59.50 EUR, due 2015-04-04, customer GB-9. */
	public static final String ZUGFERD_1 = "zugferd-1.xml";

	/** Number GS-2026-004 of 2026-11-20 over 47.60 EUR, customer LB-4400, for the invoice RE-2026-771. */
	public static final String CREDIT_NOTE = "credit-note.xml";

	/** The content of a sample. */
	public static byte[] content(String name) throws IOException {
		try (InputStream in = InvoiceSamples.class.getResourceAsStream("samples/" + name)) {
			return in.readAllBytes();
		}
	}

	/** A sample as text, to change something in it. */
	public static String text(String name) throws IOException {
		return new String(content(name), StandardCharsets.UTF_8);
	}

	/** A file with the given content, sent without a type that tells anything. */
	public static BinaryData sent(byte[] content, String name) {
		return BinaryDataFactory.createBinaryData(content, "application/octet-stream", name);
	}

	/** A file with the given text. */
	public static BinaryData sent(String content, String name) {
		return sent(content.getBytes(StandardCharsets.UTF_8), name);
	}

	/** A PDF file with the given content. */
	public static BinaryData pdf(byte[] content, String name) {
		return BinaryDataFactory.createBinaryData(content, "application/pdf", name);
	}

	/** A PDF file of the given number of pages with one embedded file, <code>factur-x.xml</code>. */
	public static byte[] pdfWith(int pages, byte[] data) throws IOException {
		return pdfWith(pages, Map.of("factur-x.xml", data), true, true);
	}

	/**
	 * A PDF file with embedded files.
	 *
	 * @param inTree
	 *        Whether the tree of the embedded files names them.
	 * @param associated
	 *        Whether they are associated files of the document.
	 */
	public static byte[] pdfWith(int pages, Map<String, byte[]> files, boolean inTree, boolean associated) throws IOException {
		try (PDDocument document = new PDDocument()) {
			for (int n = 0; n < pages; n++) {
				PDPage page = new PDPage();
				document.addPage(page);
				try (PDPageContentStream out = new PDPageContentStream(document, page)) {
					out.beginText();
					out.setFont(new PDType1Font(FontName.HELVETICA), 12);
					out.newLineAtOffset(72, 700);
					out.showText("An invoice, page " + (n + 1) + ", meter 204711");
					out.endText();
				}
			}
			Map<String, PDComplexFileSpecification> specifications = new LinkedHashMap<>();
			COSArray list = new COSArray();
			for (Map.Entry<String, byte[]> file : files.entrySet()) {
				PDComplexFileSpecification specification = new PDComplexFileSpecification();
				specification.setFile(file.getKey());
				specification.setFileUnicode(file.getKey());
				specification.setEmbeddedFile(
					new PDEmbeddedFile(document, new ByteArrayInputStream(file.getValue()), COSName.FLATE_DECODE));
				specifications.put(file.getKey(), specification);
				list.add(specification.getCOSObject());
			}
			if (inTree) {
				// One level below the root, as large trees have it.
				PDEmbeddedFilesNameTreeNode leaf = new PDEmbeddedFilesNameTreeNode();
				leaf.setNames(specifications);
				PDEmbeddedFilesNameTreeNode root = new PDEmbeddedFilesNameTreeNode();
				root.setKids(List.of(leaf));
				PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
				names.setEmbeddedFiles(root);
				document.getDocumentCatalog().setNames(names);
			}
			if (associated) {
				document.getDocumentCatalog().getCOSObject().setItem(COSName.getPDFName("AF"), list);
			}
			ByteArrayOutputStream result = new ByteArrayOutputStream();
			document.save(result);
			return result.toByteArray();
		}
	}

}
