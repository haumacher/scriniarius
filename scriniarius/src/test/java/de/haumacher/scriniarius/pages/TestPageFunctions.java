/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

import junit.framework.TestCase;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDDestinationNameTreeNode;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.util.error.TopLogicException;

/**
 * Changing the pages of a file: a PDF with text, one as a scan makes it, and pictures.
 */
public class TestPageFunctions extends TestCase {

	private static final String PDF = "application/pdf";

	/** Colors of the corners of a test picture: top left, top right, bottom left, bottom right. */
	private static final List<Color> CORNERS = List.of(Color.RED, Color.GREEN, Color.BLUE, Color.BLACK);

	/** Moving, deleting and turning pages; the text stays text. */
	public void testArrange() throws IOException {
		BinaryData file = pdf("One", "Two", "Three", "Four");

		Object arrangement = change(PageFunctions.original(4), "3 earlier, 3 earlier, 2 delete, 4 turn, 4 turn");
		List<BinaryData> result = PageFunctions.arrange(file, arrangement);

		assertEquals(1, result.size());
		assertEquals(List.of("Three", "One", "Four"), texts(result.get(0)));
		assertEquals(List.of(0, 0, 180), rotations(result.get(0)));
		assertEquals("file.pdf", result.get(0).getName());
		assertEquals(PDF, result.get(0).getContentType());
		assertFalse("Nothing of a deleted page stays.", raw(result.get(0)).contains("Two"));
	}

	/** A page is turned on from the rotation it has, also if it has it from the page tree. */
	public void testTurnRotatedPage() throws IOException {
		BinaryData file = file(document -> {
			page(document, "One").setRotation(270);
			page(document, "Two");
			document.getPages().getCOSObject().setInt(COSName.ROTATE, 90);
		});
		assertEquals(List.of(270, 90), rotations(file));

		BinaryData result = PageFunctions.arrange(file, change(PageFunctions.original(2), "1 turn, 2 turn")).get(0);
		assertEquals(List.of(0, 180), rotations(result));

		result = PageFunctions.arrange(file, change(PageFunctions.original(2), "2 earlier")).get(0);
		assertEquals("An inherited rotation stays.", List.of(90, 270), rotations(result));
	}

	/** Turned four times and moved there and back, a page is as before. */
	public void testNoChange() {
		Object original = PageFunctions.original(3);
		Object same = change(original, "1 turn, 1 turn, 1 turn, 1 turn, 2 later, 2 earlier, 3 split, 3 split");
		assertEquals(original, same);
		assertEquals(Boolean.FALSE, PageFunctions.summary(same).get("changed"));
		assertEquals(Boolean.TRUE, PageFunctions.summary(change(original, "2 turn")).get("changed"));
		assertEquals(Boolean.TRUE, PageFunctions.summary(change(original, "3 delete")).get("changed"));
	}

	/** Three documents; what belongs to the file as a whole stays with the first. */
	public void testSplit() throws IOException {
		BinaryData file = file(document -> {
			for (String text : List.of("One", "Two", "Three", "Four")) {
				page(document, text);
			}
			embed(document, "factur-x.xml", "<Invoice/>");
			document.getDocumentInformation().setTitle("Whole");
		});

		List<BinaryData> result = PageFunctions.arrange(file, change(PageFunctions.original(4), "2 split, 4 split, 3 turn"));

		assertEquals(List.of(List.of("One"), List.of("Two", "Three"), List.of("Four")),
			result.stream().map(TestPageFunctions::texts).toList());
		assertEquals(List.of(0, 90), rotations(result.get(1)));
		assertEquals(List.of("file.pdf", "file (2).pdf", "file (3).pdf"), result.stream().map(BinaryData::getName).toList());
		assertEquals("<Invoice/>", embedded(result.get(0), "factur-x.xml"));
		assertNull(embedded(result.get(1), "factur-x.xml"));
		assertEquals("Whole", with(result.get(0), document -> document.getDocumentInformation().getTitle()));
		assertNull(with(result.get(1), document -> document.getDocumentInformation().getTitle()));
		for (int n = 0; n < 3; n++) {
			String content = raw(result.get(n));
			assertEquals("Only the own pages are in part " + n, n == 0, content.contains("(One)"));
			assertEquals("Only the own pages are in part " + n, n == 2, content.contains("(Four)"));
		}
	}

	/** Embedded files stay when pages are turned or deleted. */
	public void testEmbeddedFiles() throws IOException {
		BinaryData file = file(document -> {
			page(document, "One");
			page(document, "Two");
			embed(document, "factur-x.xml", "<Invoice/>");
		});
		assertEquals("<Invoice/>",
			embedded(PageFunctions.arrange(file, change(PageFunctions.original(2), "1 turn")).get(0), "factur-x.xml"));
		assertEquals("<Invoice/>",
			embedded(PageFunctions.arrange(file, change(PageFunctions.original(2), "2 delete")).get(0), "factur-x.xml"));
	}

	/** A bookmark of a deleted page does not keep its content. */
	public void testBookmarkOfDeletedPage() throws IOException {
		BinaryData file = file(document -> {
			page(document, "One");
			PDPage secret = page(document, "Secret");
			PDPageFitDestination destination = new PDPageFitDestination();
			destination.setPage(secret);
			PDOutlineItem item = new PDOutlineItem();
			item.setTitle("There");
			item.setDestination(destination);
			PDDocumentOutline outline = new PDDocumentOutline();
			outline.addLast(item);
			document.getDocumentCatalog().setDocumentOutline(outline);
		});
		assertTrue(raw(file).contains("Secret"));

		BinaryData result = PageFunctions.arrange(file, change(PageFunctions.original(2), "2 delete")).get(0);
		assertEquals(List.of("One"), texts(result));
		assertFalse(raw(result).contains("Secret"));
	}

	/** Links of other pages and named destinations do not keep the content of a deleted page either. */
	public void testLinksToDeletedPage() throws IOException {
		BinaryData file = file(document -> {
			PDPage first = page(document, "One");
			PDPage secret = page(document, "Secret");
			PDPageFitDestination destination = new PDPageFitDestination();
			destination.setPage(secret);
			PDAnnotationLink link = new PDAnnotationLink();
			link.setDestination(destination);
			link.setRectangle(new PDRectangle(10, 10, 50, 20));
			first.setAnnotations(List.of(link));
			PDDestinationNameTreeNode destinations = new PDDestinationNameTreeNode();
			destinations.setNames(Map.of("there", destination));
			PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
			names.setDests(destinations);
			document.getDocumentCatalog().setNames(names);
		});
		List<BinaryData> split = PageFunctions.arrange(file, change(PageFunctions.original(2), "2 split"));
		assertEquals(List.of("One"), texts(split.get(0)));
		assertFalse(raw(split.get(0)).contains("Secret"));
		assertEquals(List.of("Secret"), texts(split.get(1)));
		assertFalse(raw(split.get(1)).contains("(One)"));

		// The result can be changed once more.
		BinaryData again = PageFunctions.arrange(split.get(0), change(PageFunctions.original(1), "1 turn")).get(0);
		assertEquals(List.of(90), rotations(again));
		assertEquals(2, PageFunctions.pictures(PageFunctions.append(again, List.of(picture("p.png", "png", 1)))).size());
	}

	/** Which changes are possible: at least one page stays in each document. */
	public void testBounds() {
		Object single = PageFunctions.original(1);
		assertEquals(single, change(single, "1 delete, 1 split, 1 earlier, 1 later"));

		Object split = change(PageFunctions.original(3), "2 split");
		assertEquals(split, change(split, "1 delete"));
		assertEquals(Boolean.FALSE, PageFunctions.page(split, 1).get("canDelete"));
		assertEquals(Boolean.FALSE, PageFunctions.page(split, 1).get("canMoveLater"));
		assertEquals(Boolean.TRUE, PageFunctions.page(split, 3).get("canDelete"));

		// The first page of the second document goes to the first one, and the next leads it.
		Object moved = change(split, "2 earlier");
		assertEquals(Map.of("pages", List.of(1, 2, 3), "documents", 2, "deleted", 0, "changed", true),
			PageFunctions.summary(moved));
		assertEquals(1, PageFunctions.page(moved, 2).get("document"));
		assertEquals(2, PageFunctions.page(moved, 2).get("number"));
		assertEquals(split, change(moved, "2 later"));

		// The next page leads the document when its first one is deleted.
		assertEquals(Boolean.TRUE, PageFunctions.page(change(split, "2 delete"), 3).get("split"));
		assertEquals(1, PageFunctions.summary(change(split, "2 delete")).get("deleted"));
	}

	/** Pages are appended to a PDF, also after an edit, which stays. */
	public void testAppend() throws IOException {
		BinaryData edited = PageFunctions.arrange(pdf("One", "Two"), change(PageFunctions.original(2), "1 delete, 2 turn")).get(0);

		BinaryData result = PageFunctions.append(edited, List.of(picture("a.jpg", "jpeg", 1), picture("b.png", "png", 1)));

		assertEquals(List.of("Two", "", ""), texts(result));
		assertEquals(List.of(90, 0, 0), rotations(result));
		assertCorners(CORNERS, result, 1);
		assertCorners(CORNERS, result, 2);
	}

	/** A page appended to a PDF that turns and crops all its pages stands upright. */
	public void testAppendToInheritedRotation() throws IOException {
		BinaryData file = file(document -> {
			page(document, "One");
			document.getPages().getCOSObject().setInt(COSName.ROTATE, 90);
		});
		BinaryData result = PageFunctions.append(file, List.of(picture("a.jpg", "jpeg", 1)));
		assertEquals(List.of(90, 0), rotations(result));
		assertCorners(CORNERS, result, 1);
	}

	/** A turned picture becomes a PDF, whose page stands as the preview showed the picture, turned. */
	public void testPicture() throws IOException {
		for (String format : List.of("jpeg", "png")) {
			BinaryData picture = picture("photo." + format, format, 1);
			BinaryData result = PageFunctions.arrange(picture, change(PageFunctions.original(1), "1 turn")).get(0);
			assertEquals("photo.pdf", result.getName());
			assertEquals(PDF, result.getContentType());
			assertCorners(List.of(Color.BLUE, Color.RED, Color.BLACK, Color.GREEN), result, 0);
		}
	}

	/** The orientation a camera notes in the picture is followed as by a browser. */
	public void testOrientation() throws IOException {
		// The stored corners in the order in which the picture shows them.
		List<List<Integer>> shown = List.of(List.of(0, 1, 2, 3), List.of(1, 0, 3, 2), List.of(3, 2, 1, 0), List.of(2, 3, 0, 1),
			List.of(0, 2, 1, 3), List.of(2, 0, 3, 1), List.of(3, 1, 2, 0), List.of(1, 3, 0, 2));
		for (int orientation = 1; orientation <= 8; orientation++) {
			BinaryData picture = picture("photo.jpg", "jpeg", orientation);
			BinaryData result = PageFunctions.append(picture, List.of());
			assertCorners(shown.get(orientation - 1).stream().map(CORNERS::get).toList(), result, 0);

			BufferedImage small = image(PageFunctions.pictures(picture).get(0));
			assertCorners(shown.get(orientation - 1).stream().map(CORNERS::get).toList(), small);
		}
	}

	/** Each picture of a TIFF file is a page. */
	public void testSeveralPictures() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageWriter writer = ImageIO.getImageWritersByFormatName("tiff").next();
		try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
			writer.setOutput(stream);
			writer.prepareWriteSequence(null);
			for (int n = 0; n < 3; n++) {
				writer.writeToSequence(new IIOImage(new BufferedImage(100 + n, 200, BufferedImage.TYPE_BYTE_GRAY), null, null), null);
			}
			writer.endWriteSequence();
		} finally {
			writer.dispose();
		}
		BinaryData file = data("fax.tif", "image/tiff", out.toByteArray());
		assertEquals(3, PageFunctions.pictures(file).size());
		assertEquals(2, texts(PageFunctions.arrange(file, change(PageFunctions.original(3), "1 delete")).get(0)).size());
	}

	/** What is filled in on a deleted page goes with it; the other fields stay. */
	public void testForm() throws IOException {
		BinaryData file = file(document -> {
			PDAcroForm form = new PDAcroForm(document);
			document.getDocumentCatalog().setAcroForm(form);
			for (String name : List.of("one", "two")) {
				PDTextField field = new PDTextField(form);
				field.setPartialName(name);
				field.getCOSObject().setString(COSName.V, "Value " + name);
				page(document, name).getAnnotations().add(field.getWidgets().get(0));
				form.getFields().add(field);
			}
		});
		BinaryData result = PageFunctions.arrange(file, change(PageFunctions.original(2), "2 delete")).get(0);
		assertEquals(List.of("one"), with(result, document -> document.getDocumentCatalog().getAcroForm(null).getFields().stream()
			.map(PDField::getPartialName).toList()));
	}

	/** Damaged EXIF data say nothing. */
	public void testDamagedOrientation() {
		byte[] jpeg = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0, 20, 'E', 'x', 'i', 'f', 0, 0, 'I', 'I', 42, 0,
			(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x7F };
		assertEquals(1, PictureFile.orientation(jpeg));
		for (int length = 0; length < jpeg.length; length++) {
			assertEquals(1, PictureFile.orientation(java.util.Arrays.copyOf(jpeg, length)));
		}
	}

	/** Why a file is refused. */
	public void testRefused() throws IOException {
		BinaryData signed = file(document -> {
			page(document, "One");
			PDSignature signature = new PDSignature();
			signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
			signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
			COSDictionary field = new COSDictionary();
			field.setItem(COSName.FT, COSName.SIG);
			field.setItem(COSName.V, signature.getCOSObject());
			org.apache.pdfbox.cos.COSArray fields = new org.apache.pdfbox.cos.COSArray();
			fields.add(field);
			COSDictionary form = new COSDictionary();
			form.setItem(COSName.FIELDS, fields);
			document.getDocumentCatalog().getCOSObject().setItem(COSName.ACRO_FORM, form);
		});
		assertRefused(I18NConstants.ERROR_SIGNED, signed);
		assertRefused(I18NConstants.ERROR_PROTECTED, encrypted("secret"));
		assertRefused(I18NConstants.ERROR_PROTECTED, encrypted(""));
		assertRefused(I18NConstants.ERROR_DAMAGED, data("file.pdf", PDF, "%PDF-1.4 broken".getBytes(StandardCharsets.UTF_8)));
		assertRefused(I18NConstants.ERROR_DAMAGED, file(document -> { /* No page. */ }));
		assertRefused(I18NConstants.ERROR_OTHER_TYPE__TYPE.fill("image/webp"),
			data("a.webp", "image/webp", "RIFFxxxxWEBP".getBytes(StandardCharsets.UTF_8)));
		byte[] jpeg = bytes(picture("a.jpg", "jpeg", 1));
		assertRefused(I18NConstants.ERROR_DAMAGED, data("a.jpg", "image/jpeg", java.util.Arrays.copyOf(jpeg, 30)));
	}

	private static void assertRefused(ResKey reason, BinaryData file) throws IOException {
		for (Use use : List.<Use> of(PageFunctions::check, PageFunctions::pictures,
			f -> PageFunctions.arrange(f, change(PageFunctions.original(1), "1 turn")),
			f -> PageFunctions.append(f, List.of(picture("a.jpg", "jpeg", 1))))) {
			try {
				use.with(file);
				fail("Refused: " + reason);
			} catch (TopLogicException ex) {
				assertEquals(reason, ex.getErrorKey());
			}
		}
	}

	private interface Use {
		void with(BinaryData file) throws IOException;
	}

	/** The pictures of the pages are small, stand upright and are equal to themselves only. */
	public void testPictures() throws IOException {
		BinaryData file = file(document -> {
			page(document, "One");
			page(document, "Two").setRotation(90);
		});
		List<BinaryData> pictures = PageFunctions.pictures(file);
		assertEquals(2, pictures.size());
		assertEquals(320, image(pictures.get(0)).getHeight());
		assertEquals(320, image(pictures.get(1)).getWidth());
		assertFalse(pictures.get(0).equals(PageFunctions.pictures(file).get(0)));
		assertSame(pictures.get(0), PageFunctions.turnedPicture(pictures.get(0), 0));
		assertEquals(320, image(PageFunctions.turnedPicture(pictures.get(0), 90)).getWidth());

		BinaryData corners = PageFunctions.append(picture("a.png", "png", 1), List.of());
		assertCorners(List.of(Color.BLUE, Color.RED, Color.BLACK, Color.GREEN),
			image(PageFunctions.turnedPicture(PageFunctions.pictures(corners).get(0), 90)));
		assertCorners(List.of(Color.GREEN, Color.BLACK, Color.RED, Color.BLUE),
			image(PageFunctions.turnedPicture(PageFunctions.pictures(corners).get(0), 270)));
	}

	/** Too many pages are refused by the dialog only. */
	public void testManyPages() throws IOException {
		BinaryData file = file(document -> {
			for (int n = 0; n <= PageFile.MAX_PAGES; n++) {
				document.addPage(new PDPage());
			}
		});
		try {
			PageFunctions.pictures(file);
			fail("Too many pages.");
		} catch (TopLogicException ex) {
			assertEquals(I18NConstants.ERROR_TOO_MANY_PAGES__MAX.fill(PageFile.MAX_PAGES), ex.getErrorKey());
		}
		assertEquals(PageFile.MAX_PAGES + 2, texts(PageFunctions.append(file, List.of(picture("a.jpg", "jpeg", 1)))).size());
	}

	/** A page that unpacks to gigabytes is not drawn, but can be moved. The others are drawn. */
	public void testBomb() throws IOException {
		BinaryData file = file(document -> {
			PDPage bomb = new PDPage();
			PDStream content = new PDStream(document);
			try (java.io.OutputStream out = content.createOutputStream(COSName.FLATE_DECODE)) {
				byte[] blanks = new byte[1024 * 1024];
				java.util.Arrays.fill(blanks, (byte) ' ');
				for (int n = 0; n < 200; n++) {
					out.write(blanks);
				}
			}
			bomb.setContents(content);
			document.addPage(bomb);
			PDPage again = new PDPage();
			again.setContents(content);
			document.addPage(again);

			// A picture that claims to be larger than any sheet.
			PDPage large = new PDPage();
			COSStream picture = document.getDocument().createCOSStream();
			picture.setItem(COSName.TYPE, COSName.XOBJECT);
			picture.setItem(COSName.SUBTYPE, COSName.IMAGE);
			picture.setInt(COSName.WIDTH, 60000);
			picture.setInt(COSName.HEIGHT, 60000);
			picture.setInt(COSName.BITS_PER_COMPONENT, 8);
			picture.setItem(COSName.COLORSPACE, COSName.DEVICERGB);
			try (java.io.OutputStream out = picture.createOutputStream(COSName.FLATE_DECODE)) {
				out.write(new byte[1000]);
			}
			document.addPage(large);
			try (PDPageContentStream content2 = new PDPageContentStream(document, large)) {
				content2.drawImage(new org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject(new PDStream(picture), null), 0, 0);
			}
			page(document, "Three");
		});
		assertTrue(file.getSize() < 1024 * 1024);
		List<BinaryData> pictures = PageFunctions.pictures(file);
		assertEquals("The page as a question mark.", 224, image(pictures.get(0)).getWidth());
		assertEquals("Another page with the same content.", 224, image(pictures.get(1)).getWidth());
		assertEquals("Only the picture is left out.", 247, image(pictures.get(2)).getWidth());
		assertEquals("A page of the size letter.", 247, image(pictures.get(3)).getWidth());
		assertEquals(List.of("Three", "", "", ""),
			texts(PageFunctions.arrange(file, change(PageFunctions.original(4), "4 earlier, 4 earlier, 4 earlier")).get(0)));
	}

	// Test files

	private interface Content {
		void to(PDDocument document) throws IOException;
	}

	private interface Reader<T> {
		T from(PDDocument document) throws IOException;
	}

	private static BinaryData pdf(String... texts) throws IOException {
		return file(document -> {
			for (String text : texts) {
				page(document, text);
			}
		});
	}

	private static BinaryData file(Content content) throws IOException {
		try (PDDocument document = new PDDocument()) {
			content.to(document);
			return save(document);
		}
	}

	private static BinaryData save(PDDocument document) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		document.save(result);
		return data("file.pdf", PDF, result.toByteArray());
	}

	private static BinaryData encrypted(String password) throws IOException {
		try (PDDocument document = new PDDocument()) {
			page(document, "One");
			document.protect(new StandardProtectionPolicy("owner", password, new AccessPermission()));
			return save(document);
		}
	}

	private static BinaryData data(String name, String type, byte[] content) {
		return BinaryDataFactory.createBinaryData(content, type, name);
	}

	private static PDPage page(PDDocument document, String text) throws IOException {
		PDPage page = new PDPage();
		document.addPage(page);
		try (PDPageContentStream content = new PDPageContentStream(document, page)) {
			content.beginText();
			content.setFont(new PDType1Font(FontName.HELVETICA), 12);
			content.newLineAtOffset(72, 700);
			content.showText(text);
			content.endText();
		}
		return page;
	}

	private static void embed(PDDocument document, String name, String content) throws IOException {
		PDComplexFileSpecification file = new PDComplexFileSpecification();
		file.setFile(name);
		file.setEmbeddedFile(new PDEmbeddedFile(document, new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8))));
		PDEmbeddedFilesNameTreeNode files = new PDEmbeddedFilesNameTreeNode();
		files.setNames(Map.of(name, file));
		PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
		names.setEmbeddedFiles(files);
		document.getDocumentCatalog().setNames(names);
	}

	/** A picture of 300 x 200 points with four colored corners. */
	private static BinaryData picture(String name, String format, int orientation) throws IOException {
		BufferedImage image = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		for (int n = 0; n < 4; n++) {
			graphics.setColor(CORNERS.get(n));
			graphics.fillRect(n % 2 * 150, n / 2 * 100, 150, 100);
		}
		graphics.dispose();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, format, out);
		byte[] content = out.toByteArray();
		if (orientation > 1) {
			byte[] exif = { (byte) 0xFF, (byte) 0xE1, 0, 34, 'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1,
				0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0, 0, 0, 0, 0 };
			ByteArrayOutputStream with = new ByteArrayOutputStream();
			with.write(content, 0, 2);
			with.write(exif);
			with.write(content, 2, content.length - 2);
			content = with.toByteArray();
		}
		return data(name, "image/" + format, content);
	}

	// Looking at the result

	private static Object change(Object arrangement, String changes) {
		Object result = arrangement;
		for (String change : changes.split(", ")) {
			String[] parts = change.split(" ");
			result = PageFunctions.change(result, Integer.parseInt(parts[0]), parts[1].toLowerCase(Locale.ROOT));
		}
		return result;
	}

	private static byte[] bytes(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		}
	}

	private static <T> T with(BinaryData file, Reader<T> reader) {
		try (PDDocument document = Loader.loadPDF(bytes(file))) {
			return reader.from(document);
		} catch (IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	private static List<String> texts(BinaryData file) {
		return with(file, document -> {
			List<String> result = new ArrayList<>();
			for (int n = 1; n <= document.getNumberOfPages(); n++) {
				PDFTextStripper stripper = new PDFTextStripper();
				stripper.setStartPage(n);
				stripper.setEndPage(n);
				// The text of a turned page is found letter by letter.
				result.add(stripper.getText(document).replaceAll("\\s", ""));
			}
			return result;
		});
	}

	private static List<Integer> rotations(BinaryData file) {
		return with(file, document -> PageFile.pages(document).stream().map(PDPage::getRotation).toList());
	}

	/** Everything in the file, unpacked. */
	private static String raw(BinaryData file) {
		return with(file, document -> {
			StringBuilder result = new StringBuilder();
			for (org.apache.pdfbox.cos.COSObjectKey key : document.getDocument().getXrefTable().keySet()) {
				if (document.getDocument().getObjectFromPool(key).getObject() instanceof COSStream stream) {
					try (InputStream in = stream.createInputStream()) {
						result.append(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
					}
				}
			}
			return result.toString();
		});
	}

	private static String embedded(BinaryData file, String name) {
		return with(file, document -> {
			PDDocumentNameDictionary names = document.getDocumentCatalog().getNames();
			if (names == null || names.getEmbeddedFiles() == null) {
				return null;
			}
			return new String(names.getEmbeddedFiles().getNames().get(name).getEmbeddedFile().toByteArray(), StandardCharsets.UTF_8);
		});
	}

	private static BufferedImage image(BinaryData picture) throws IOException {
		assertEquals("image/jpeg", picture.getContentType());
		try (InputStream in = picture.getStream()) {
			return ImageIO.read(in);
		}
	}

	private static void assertCorners(List<Color> expected, BinaryData file, int page) {
		assertCorners(expected, with(file, document -> new PDFRenderer(document).renderImage(page)));
	}

	private static void assertCorners(List<Color> expected, BufferedImage image) {
		int width = image.getWidth();
		int height = image.getHeight();
		for (int n = 0; n < 4; n++) {
			Color found = new Color(image.getRGB(width / 4 + n % 2 * width / 2, height / 4 + n / 2 * height / 2));
			Color color = expected.get(n);
			assertTrue("Corner " + n + " is " + found + " instead of " + color,
				Math.abs(found.getRed() - color.getRed()) + Math.abs(found.getGreen() - color.getGreen())
					+ Math.abs(found.getBlue() - color.getBlue()) < 60);
		}
	}

}
