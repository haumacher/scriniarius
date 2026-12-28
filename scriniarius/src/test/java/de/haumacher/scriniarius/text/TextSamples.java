/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.text;

import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * Files with text and scans made for the tests, and programs that stand for Tesseract.
 */
public final class TextSamples {

	/** Invented text with the letters German has beside those of English. */
	public static final List<String> GERMAN = List.of(
		"Sehr geehrte Frau Müller,",
		"für die Prüfung der Heizungsanlage erhöhen wir ab März die Gebühr.",
		"Die Kündigungsfrist beträgt drei Monate zum Ende des Jahres.",
		"Größere Störungen melden Sie bitte schriftlich in der Hauptstraße.");

	/** Invented text with the letters French has beside those of English. */
	public static final List<String> FRENCH = List.of(
		"Madame, Monsieur,",
		"nous accusons réception de votre règlement du mois de février.",
		"Une pénalité forfaitaire sera appliquée après la date d'échéance.",
		"Le reçu de la leçon de français vous parviendra bientôt.");

	private TextSamples() {
		// No instances.
	}

	/**
	 * Where the data of the languages is: in the directory the environment variable
	 * <code>TESSDATA_PREFIX</code> names, otherwise where the program has it.
	 */
	public static String dataDirectory() {
		String directory = System.getenv("TESSDATA_PREFIX");
		return directory == null ? "" : directory;
	}

	/**
	 * Whether the tests that need Tesseract with the data for the Latin script can run; otherwise says that
	 * the test is skipped.
	 */
	public static boolean tesseract(String test) throws InterruptedException {
		boolean result = new Tesseract("tesseract", dataDirectory(), "Latin").problem() == null;
		if (!result) {
			System.out.println("SKIPPED, since Tesseract with the languages Latin and osd is not installed: " + test);
		}
		return result;
	}

	/** A PDF file with a page for each of the given texts, <code>null</code> for a page with nothing on it. */
	public static byte[] pdf(List<List<String>> pages) throws IOException {
		try (PDDocument document = new PDDocument()) {
			for (List<String> lines : pages) {
				addText(document, lines);
			}
			return save(document);
		}
	}

	/** A PDF file with pages between which one is a picture. */
	public static byte[] mixed(List<String> before, BufferedImage scan, List<String> after) throws IOException {
		try (PDDocument document = new PDDocument()) {
			addText(document, before);
			addScan(document, scan);
			addText(document, after);
			return save(document);
		}
	}

	/** A PDF file of a scan that has something printed on it as text. */
	public static byte[] stamped(BufferedImage scan, String stamp) throws IOException {
		try (PDDocument document = new PDDocument()) {
			addScan(document, scan);
			try (PDPageContentStream content =
				new PDPageContentStream(document, document.getPage(0), PDPageContentStream.AppendMode.APPEND, false)) {
				content.beginText();
				content.setFont(new PDType1Font(FontName.HELVETICA), 8);
				content.newLineAtOffset(20, 20);
				content.showText(stamp);
				content.endText();
			}
			return save(document);
		}
	}

	/** A PDF file of a scan whose text a scanner has recognized: it lies over the picture and is not drawn. */
	public static byte[] recognized(BufferedImage scan, List<String> text) throws IOException {
		try (PDDocument document = new PDDocument()) {
			addScan(document, scan);
			write(document, document.getPage(0), text, RenderingMode.NEITHER);
			return save(document);
		}
	}

	/** A PDF file of one page with a small picture, and text of which a part is not drawn. */
	public static byte[] withPicture(BufferedImage picture, List<String> text, List<String> hidden) throws IOException {
		try (PDDocument document = new PDDocument()) {
			addText(document, text);
			PDPage page = document.getPage(0);
			try (PDPageContentStream content = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, false)) {
				content.drawImage(LosslessFactory.createFromImage(document, picture), 20, 760, 60, 60);
			}
			write(document, page, hidden, RenderingMode.NEITHER);
			return save(document);
		}
	}

	/** A PDF file of one page with text, and further text in a font that does not say what its signs mean. */
	public static byte[] withUnknownSigns(List<String> text, String unknown) throws IOException {
		byte[] written;
		try (PDDocument document = new PDDocument()) {
			addText(document, text);
			PDPage page = document.getPage(0);
			try (InputStream font = PDDocument.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
					PDPageContentStream content = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, false)) {
				content.beginText();
				content.setFont(PDType0Font.load(document, font, true), 12);
				content.newLineAtOffset(72, 400);
				content.showText(unknown);
				content.endText();
			}
			written = save(document);
		}
		try (PDDocument document = Loader.loadPDF(written)) {
			PDResources resources = document.getPage(0).getResources();
			for (COSName name : resources.getFontNames()) {
				resources.getFont(name).getCOSObject().removeItem(COSName.TO_UNICODE);
			}
			return save(document);
		}
	}

	/** The PDF file encrypted, and readable without a password if the given one is empty. */
	public static byte[] encrypted(byte[] pdf, String password) throws IOException {
		try (PDDocument document = Loader.loadPDF(pdf)) {
			AccessPermission permission = new AccessPermission();
			permission.setCanModify(false);
			document.protect(new StandardProtectionPolicy("owner", password, permission));
			return save(document);
		}
	}

	/** A PDF file of pictures only. */
	public static byte[] scans(List<BufferedImage> pages) throws IOException {
		try (PDDocument document = new PDDocument()) {
			for (BufferedImage page : pages) {
				addScan(document, page);
			}
			return save(document);
		}
	}

	private static void addText(PDDocument document, List<String> lines) throws IOException {
		PDPage page = new PDPage(PDRectangle.A4);
		document.addPage(page);
		if (lines != null) {
			write(document, page, lines, RenderingMode.FILL);
		}
	}

	private static void write(PDDocument document, PDPage page, List<String> lines, RenderingMode mode) throws IOException {
		try (PDPageContentStream content = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, false)) {
			content.beginText();
			content.setRenderingMode(mode);
			content.setFont(new PDType1Font(FontName.HELVETICA), 12);
			content.setLeading(18);
			content.newLineAtOffset(72, 700);
			for (String line : lines) {
				content.showText(line);
				content.newLine();
			}
			content.endText();
		}
	}

	private static void addScan(PDDocument document, BufferedImage scan) throws IOException {
		PDPage page = new PDPage(PDRectangle.A4);
		document.addPage(page);
		try (PDPageContentStream content = new PDPageContentStream(document, page)) {
			content.drawImage(LosslessFactory.createFromImage(document, scan), 0, 0, PDRectangle.A4.getWidth(),
				PDRectangle.A4.getHeight());
		}
	}

	private static byte[] save(PDDocument document) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		document.save(result);
		return result.toByteArray();
	}

	/** A page with the given text as a picture. */
	public static BufferedImage scan(List<String> lines) throws IOException {
		try (PDDocument document = new PDDocument()) {
			addText(document, lines);
			return new PDFRenderer(document).renderImageWithDPI(0, 200, ImageType.GRAY);
		}
	}

	/** The page upside down. */
	public static BufferedImage turned(BufferedImage page) {
		BufferedImage result = new BufferedImage(page.getWidth(), page.getHeight(), page.getType());
		result.createGraphics().drawImage(page,
			AffineTransform.getRotateInstance(Math.PI, page.getWidth() / 2.0, page.getHeight() / 2.0), null);
		return result;
	}

	/** The picture as a file. */
	public static byte[] png(BufferedImage picture) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		ImageIO.write(picture, "png", result);
		return result.toByteArray();
	}

	/**
	 * A program that is started as Tesseract and has the data for the Latin script.
	 *
	 * @param script
	 *        A shell script for the recognition. It finds the picture in <code>$picture</code>, and where the
	 *        text is expected in <code>$text</code>.
	 */
	public static Path program(Path directory, String script) throws IOException {
		return program(directory, List.of("Latin", "osd"), script);
	}

	/** As {@link #program(Path, String)}, with the data of the given languages. */
	public static Path program(Path directory, List<String> languages, String script) throws IOException {
		Path result = directory.resolve("text-program");
		// Replaced at once, since a former one may be running.
		Path written = directory.resolve("text-program.new");
		List<String> lines = new ArrayList<>(List.of("#!/bin/sh", "if [ \"$1\" = \"--list-langs\" ]; then"));
		lines.add("  echo 'List of available languages:'");
		languages.forEach(language -> lines.add("  echo " + language));
		lines.addAll(List.of("  exit 0", "fi", "picture=\"$1\"", "text=\"$2.txt\"", "arguments=\"$*\"", script));
		Files.write(written, lines);
		Files.setPosixFilePermissions(written, PosixFilePermissions.fromString("rwx------"));
		Files.move(written, result, StandardCopyOption.REPLACE_EXISTING);
		return result;
	}

	/** The directories of runs that are there now. */
	public static List<Path> directories() throws IOException {
		try (var files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
			return files.filter(file -> file.getFileName().toString().startsWith(Tesseract.DIRECTORY_PREFIX)).toList();
		}
	}

}
