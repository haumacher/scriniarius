/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;

import junit.framework.Test;
import junit.framework.TestSuite;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;

import test.com.top_logic.PersonManagerSetup;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;

import com.top_logic.basic.util.ResourcesModule;

import de.haumacher.scriniarius.text.TextSamples;

/**
 * {@link PageTexts}: the text files contain, which pages have none, and files that are meant to do harm.
 */
public class TestPageTexts extends BasicTestCase {

	private static final String PDF = "application/pdf";

	/** The scanned page is the only one without text; an empty one is not asked for. */
	public void testPages() throws Exception {
		BufferedImage scan = TextSamples.scan(TextSamples.GERMAN);
		PageTexts.Found mixed = find(PDF, TextSamples.mixed(List.of("First Zebra"), scan, List.of("Last Giraffe")));
		assertEquals("First Zebra\n\nLast Giraffe", mixed.text().replaceAll("\\n+", "\n\n"));
		assertEquals(List.of(1), mixed.withoutText());

		PageTexts.Found withEmpty = find(PDF, TextSamples.pdf(Arrays.asList(List.of("First"), null, List.of("Third"))));
		assertEquals(List.of(), withEmpty.withoutText());
		assertEquals("Umlauts", String.join("\n", TextSamples.GERMAN),
			find(PDF, TextSamples.pdf(List.of(TextSamples.GERMAN))).text());
	}

	/** The lines stay lines, whether the page is turned, the text on it, or both. */
	public void testTurned() throws Exception {
		for (int page : new int[] { 0, 90, 180, 270 }) {
			for (int text : new int[] { 0, 90, 180, 270 }) {
				ByteArrayOutputStream result = new ByteArrayOutputStream();
				try (PDDocument document = Loader.loadPDF(TextSamples.pdf(List.of(TextSamples.GERMAN)))) {
					COSName contents = COSName.CONTENTS;
					var former = document.getPage(0).getCOSObject().getCOSStream(contents);
					byte[] operators = former.createInputStream().readAllBytes();
					String turn = new String[] { "1 0 0 1 0 0", "0 1 -1 0 700 0", "-1 0 0 -1 595 842", "0 -1 1 0 0 842" }[text / 90];
					document.getPage(0).getCOSObject().setItem(contents, contents(document, out -> {
						out.write((turn + " cm\n").getBytes("US-ASCII"));
						out.write(operators);
					}));
					document.getPage(0).setRotation(page);
					document.save(result);
				}
				assertEquals("Page " + page + ", text " + text, String.join("\n", TextSamples.GERMAN), find(PDF, result.toByteArray()).text());
			}
		}
	}

	/** A picture has no text. The types without a reader and other files are refused. */
	public void testPicture() throws Exception {
		byte[] png = TextSamples.png(TextSamples.scan(TextSamples.GERMAN));
		PageTexts.Found found = find("image/png", png);
		assertNull(found.text());
		assertEquals(List.of(0), found.withoutText());
		assertUnreadable("image/heic", new byte[100]);
		assertUnreadable("text/plain", "Text".getBytes("UTF-8"));
		assertUnreadable(null, new byte[0]);
	}

	/** A stamp on a scan does not count as its text, but is found itself. */
	public void testStamp() throws Exception {
		PageTexts.Found found = find(PDF, TextSamples.stamped(TextSamples.scan(TextSamples.GERMAN), "Received 4711"));
		assertEquals("Received 4711", found.text());
		assertEquals(List.of(0), found.withoutText());
	}

	/** Whether a file has text of its own, which text that is not drawn and a stamp on a scan are not. */
	public void testOwnText() throws Exception {
		BufferedImage scan = TextSamples.scan(TextSamples.GERMAN);
		List<String> stamp = List.of("Received 0815");
		assertTrue(ownText(TextSamples.pdf(List.of(TextSamples.GERMAN, List.of("Page 2")))));
		assertTrue(ownText(TextSamples.withPicture(scan, TextSamples.GERMAN, List.of())));
		assertTrue("Some letters are not drawn.", ownText(TextSamples.withPicture(scan, TextSamples.GERMAN, stamp)));
		assertTrue(ownText(TextSamples.encrypted(TextSamples.pdf(List.of(List.of("Zebra"))), "")));

		assertTrue("A page is only a picture.", ownText(TextSamples.mixed(TextSamples.GERMAN, scan, TextSamples.GERMAN)));
		assertTrue("An empty page", ownText(TextSamples.pdf(Arrays.asList(TextSamples.GERMAN, null))));

		assertFalse("A title before scans", ownText(TextSamples.mixed(List.of("Page 1"), scan, List.of("Page 3"))));
		assertFalse("Only an empty page", ownText(TextSamples.pdf(Arrays.asList((List<String>) null))));
		assertFalse(ownText(TextSamples.stamped(scan, "Received 0815")));
		assertFalse("Most letters are not drawn.", ownText(TextSamples.withPicture(scan, TextSamples.FRENCH.subList(0, 2), TextSamples.GERMAN)));
		assertFalse("Hidden text does not make a stamp more than a stamp.",
			ownText(TextSamples.withPicture(scan, List.of("Received by the office on Monday, 0815"), stamp)));

		PageTexts.Found recognized = find(PDF, TextSamples.recognized(scan, TextSamples.GERMAN));
		assertFalse(recognized.ownText());
		assertEquals("The search still uses it.", String.join("\n", TextSamples.GERMAN), recognized.text());
		assertEquals(List.of(), recognized.withoutText());
		byte[] unknown = TextSamples.withUnknownSigns(TextSamples.GERMAN, "The amount of 84.50 EUR is due");
		assertEquals("The signs are left out.", String.join("\n", TextSamples.GERMAN), find(PDF, unknown).text());
		assertFalse("A part of the text has no meaning.", ownText(unknown));
		assertTrue("The dots of a list", ownText(TextSamples.withUnknownSigns(TextSamples.GERMAN, "***")));

		assertFalse(find("image/png", TextSamples.png(scan)).ownText());
	}

	private static boolean ownText(byte[] pdf) throws IOException {
		return find(PDF, pdf).ownText();
	}

	/** Text that is cut off, or has parts that cannot be read, is not all the pages say. */
	public void testOwnTextIsComplete() throws Exception {
		List<String> lines = java.util.Collections.nCopies(1900, "abcdefghij".repeat(10));
		assertTrue(ownText(TextSamples.pdf(List.of(lines))));
		assertFalse("A page too long", ownText(TextSamples.pdf(List.of(java.util.Collections.nCopies(2100, "abcdefghij".repeat(10))))));
		assertFalse("A file too long", ownText(TextSamples.pdf(java.util.Collections.nCopies(6, lines))));
		assertFalse("Too many pages", ownText(TextSamples.pdf(java.util.Collections.nCopies(5001, List.of("Zebra")))));

		String text = "BT /F1 12 Tf (Giraffe) Tj ET ";
		assertTrue(ownText(first(text)));
		assertTrue("One Q too many loses no text.", ownText(first("Q " + text)));
		assertFalse("An operator is left out.", ownText(first(text + "BT Tf (Okapi) Tj ET")));
		try (PageTexts texts = PageTexts.open(PDF, first(text + "/X Do"))) {
			PageTexts.Found found = texts.find(200_000_000);
			assertEquals("Zebra", found.text());
			assertFalse("A page takes too long.", found.ownText());
		}
	}

	/**
	 * A PDF file whose first page has the given operators, and its second one the word "Zebra". The form
	 * <code>X</code> of the first one contains itself three times.
	 */
	private static byte[] first(String operators) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (PDDocument document = Loader.loadPDF(TextSamples.pdf(List.of(List.of("Giraffe"), List.of("Zebra"))))) {
			document.getPage(0).getCOSObject().setItem(COSName.CONTENTS, contents(document, out -> out.write(operators.getBytes("US-ASCII"))));
			endless(document, document.getPage(0).getResources());
			document.save(result);
		}
		return result.toByteArray();
	}

	/** Files that cannot be opened. One that is only protected against changes can. */
	public void testUnreadable() throws Exception {
		byte[] pdf = TextSamples.pdf(List.of(List.of("Zebra")));
		assertUnreadable(PDF, Arrays.copyOf(pdf, 20));
		assertUnreadable(PDF, new byte[0]);
		assertUnreadable(PDF, TextSamples.encrypted(pdf, "invented"));
		assertEquals("Zebra", find(PDF, TextSamples.encrypted(pdf, "")).text());
	}

	/** A page that unpacks to a gigabyte is left out, the others are not. */
	public void testBomb() throws Exception {
		byte[] zeros = new byte[1024 * 1024];
		Arrays.fill(zeros, (byte) ' ');
		assertEquals("Zebra", find(PDF, before(out -> {
			for (int n = 0; n < 200; n++) {
				out.write(zeros);
			}
		})).text());
	}

	/** Operators that make no sense, and a form that contains itself three times, which has no end. */
	public void testDamagedPages() throws Exception {
		assertEquals("Zebra", find(PDF, before(out -> out.write("q q q BT ( Tj ] >> /X Do ET Q Q Q Q Q".getBytes("US-ASCII")))).text());

		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (PDDocument document = Loader.loadPDF(TextSamples.pdf(List.of(List.of("Zebra"))))) {
			PDPage page = new PDPage(PDRectangle.A4);
			page.setResources(new PDResources());
			endless(document, page.getResources());
			page.setContents(new org.apache.pdfbox.pdmodel.common.PDStream(contents(document, out -> out.write("/X Do".getBytes("US-ASCII")))));
			document.addPage(page);
			document.save(result);
		}
		try (PageTexts texts = PageTexts.open(PDF, result.toByteArray())) {
			assertEquals("Zebra", texts.find(200_000_000).text());
		}
	}

	/** Adds the form <code>X</code>, which contains itself three times. */
	private static void endless(PDDocument document, PDResources resources) throws IOException {
		PDFormXObject form = new PDFormXObject(document);
		form.setResources(resources);
		form.setBBox(PDRectangle.A4);
		try (OutputStream out = form.getStream().createOutputStream()) {
			out.write("/X Do /X Do /X Do".getBytes("US-ASCII"));
		}
		resources.put(COSName.getPDFName("X"), form);
	}

	/** The text of a page, and with it that of a file, is limited. */
	public void testLongText() throws Exception {
		List<String> lines = java.util.Collections.nCopies(3000, "abcdefghij".repeat(10));
		PageTexts.Found found = find(PDF, TextSamples.pdf(List.of(lines, List.of("Zebra"))));
		assertTrue(String.valueOf(found.text().length()), found.text().length() < 250_000);
		assertTrue(found.text().endsWith("Zebra"));
	}

	/** Pages of any size are drawn with a limited number of points. */
	public void testSize() throws Exception {
		for (PDRectangle size : List.of(PDRectangle.A4, PDRectangle.A0, new PDRectangle(14400, 14400),
			new PDRectangle(1_000_000, 1), new PDRectangle(2_000_000, 2_000_000))) {
			ByteArrayOutputStream result = new ByteArrayOutputStream();
			try (PDDocument document = new PDDocument()) {
				PDPage page = new PDPage(size);
				document.addPage(page);
				page.setContents(new org.apache.pdfbox.pdmodel.common.PDStream(contents(document, out -> out.write("0 0 10 10 re f".getBytes("US-ASCII")))));
				document.save(result);
			}
			try (PageTexts texts = PageTexts.open(PDF, result.toByteArray())) {
				BufferedImage picture = texts.draw(0, 20_000);
				long pixels = (long) picture.getWidth() * picture.getHeight();
				assertTrue(size + ": " + pixels, pixels <= 16_100_000 && Math.max(picture.getWidth(), picture.getHeight()) <= 20_100);
				if (size == PDRectangle.A4) {
					assertEquals(200f, texts.dpi(0));
					assertEquals(2339, picture.getHeight(), 2);
				}
			}
		}
	}

	/** Drawing ends with its time. */
	public void testTimeLimit() throws Exception {
		try (PageTexts texts = PageTexts.open(PDF, TextSamples.pdf(List.of(TextSamples.GERMAN)))) {
			texts.draw(0, -1);
			fail("The time is over.");
		} catch (IOException ex) {
			assertEquals("The page takes too long.", ex.getCause().getMessage());
		}
	}

	/** What a database or the search has no use for. */
	public void testClean() {
		assertEquals("a\tb\nc", PageTexts.clean(" a\tb\nc\0\u0007\ue123\ud800\uffff "));
		assertEquals("Grün \ud83d\ude00", PageTexts.clean("Grün \ud83d\ude00"));
	}

	private interface Content {
		void write(OutputStream out) throws IOException;
	}

	/** A PDF file whose first page has the given content, and its second one the word "Zebra". */
	private static byte[] before(Content content) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (PDDocument document = Loader.loadPDF(TextSamples.pdf(Arrays.asList(null, List.of("Zebra"))))) {
			document.getPage(0).getCOSObject().setItem(COSName.CONTENTS, contents(document, content));
			document.save(result);
		}
		return result.toByteArray();
	}

	private static COSStream contents(PDDocument document, Content content) throws IOException {
		COSStream result = document.getDocument().createCOSStream();
		try (OutputStream out = result.createOutputStream(COSName.FLATE_DECODE)) {
			content.write(out);
		}
		return result;
	}

	private static PageTexts.Found find(String type, byte[] content) throws IOException {
		try (PageTexts texts = PageTexts.open(type, content)) {
			return texts.find();
		}
	}

	private static void assertUnreadable(String type, byte[] content) {
		try {
			find(type, content);
		} catch (IOException ex) {
			return;
		}
		fail("Not to be read: " + type);
	}

	/** The texts of the messages of a picture that cannot be read. */
	public static Test suite() {
		return PersonManagerSetup.createPersonManagerSetup(
			ServiceTestSetup.createSetup(new TestSuite(TestPageTexts.class), ResourcesModule.Module.INSTANCE));
	}

}
