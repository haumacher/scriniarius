/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import javax.imageio.ImageIO;

import junit.framework.Test;
import junit.framework.TestSuite;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;

import test.com.top_logic.PersonManagerSetup;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;

import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;

/**
 * Turning office files into PDF files: which files these are, what LibreOffice gets of them, and how
 * its process is kept in check.
 */
public class TestOfficeConverter extends BasicTestCase {

	private static final long LIMIT = 120_000;

	private static final long SIZE = 50_000_000;

	private static final String SECRET = "Secretcanary";

	private Path _directory;

	private List<Path> _before;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_directory = Files.createTempDirectory("test-office-converter");
		_before = OfficeSamples.directories();
	}

	@Override
	protected void tearDown() throws Exception {
		FileUtilities.deleteR(_directory.toFile());
		assertEquals("Nothing is left of the runs.", _before, OfficeSamples.directories());
		super.tearDown();
	}

	/** The content tells the type, whatever the sender says; the name has to say so, too. */
	public void testTypes() throws Exception {
		for (String extension : OfficeSamples.EXTENSIONS) {
			byte[] content = OfficeSamples.file(extension, "Zebra");
			OfficeType type = type("letter." + extension, content);
			assertEquals(extension, type.extension());
			assertEquals(type, type("LETTER." + extension.toUpperCase(), content));
			assertEquals("No extension, but the type.", type, OfficeType.of(
				BinaryDataFactory.createBinaryData(content, type.contentType(), "letter")));
			assertNull("A lock file.", type("~$letter." + extension, content));
			assertNull("A lock file.", type(".~lock.letter." + extension + "#", content));
			assertNull("A temporary file.", type("4A0F1000", content));
			assertNull("A temporary file.", type("letter.tmp", content));
		}
		assertEquals("The content counts.", OfficeType.XLSX, type("letter.docx", OfficeSamples.file("xlsx", "Zebra")));
		assertEquals("New content for the PDF file a file manager shows.", OfficeType.ODT,
			type("letter.pdf", OfficeSamples.file("odt", "Zebra")));
		assertNull(type("letter.pdf", OfficeSamples.zip(Map.of("a.txt", OfficeSamples.bytes("A")))));
		assertNull(type("letter.pdf", OfficeSamples.bytes("%PDF-1.4")));

		byte[] zip = OfficeSamples.zip(Map.of("a.txt", OfficeSamples.bytes("A")));
		assertNull("A ZIP file.", type("letter.docx", zip));
		assertNull("A ZIP file.", OfficeType.of(BinaryDataFactory.createBinaryData(zip, OfficeType.DOCX.contentType(), "a.zip")));
		assertNull("No ZIP file at all.", type("letter.docx", OfficeSamples.bytes("Zebra")));
		assertNull(type("letter.docx", new byte[0]));
		assertNull("Macros.", type("letter.docx", replaced(OfficeSamples.file("docx", "Zebra"), "[Content_Types].xml",
			xml -> xml.replace(OfficeType.DOCX.contentType() + ".main+xml",
				"application/vnd.ms-word.document.macroEnabled.main+xml"))));
		assertNull("A table.", OfficeType.of(BinaryDataFactory.createBinaryData(OfficeSamples.bytes("a;b"), "text/plain", "a.csv")));
		assertNull("A PDF file.", type("a.txt", OfficeSamples.bytes("%PDF-1.4 and so on")));
		assertNull("No text.", type("a.txt", new byte[] { 'a', 0, 'b' }));

		assertEquals("Broken off, but meant as one.", OfficeType.DOCX, type("letter.docx", new byte[] { 'P', 'K', 3, 4, 20 }));
		assertEquals(OfficeType.XLSX, type("table.xlsx", OfficeSamples.withPassword(OfficeSamples.file("xlsx", "Zebra"))));
	}

	/** The encodings of text files. */
	public void testEncodings() {
		String text = "Größe: 5 €\r\n\tZeile";
		assertEquals(text, OfficeType.text(text.getBytes(StandardCharsets.UTF_8)));
		assertEquals(text, OfficeType.text(("\uFEFF" + text).getBytes(StandardCharsets.UTF_8)));
		assertEquals(text, OfficeType.text(("\uFEFF" + text).getBytes(StandardCharsets.UTF_16LE)));
		assertEquals(text, OfficeType.text(("\uFEFF" + text).getBytes(StandardCharsets.UTF_16BE)));
		assertEquals(text, OfficeType.text(text.getBytes(Charset.forName("windows-1252"))));
		assertEquals("", OfficeType.text(new byte[0]));
	}

	/** Every type becomes a PDF file with its text, also characters outside of ASCII. */
	public void testLibreOffice() throws Exception {
		if (!OfficeSamples.libreOffice("TestOfficeConverter.testLibreOffice")) {
			return;
		}
		for (String extension : OfficeSamples.EXTENSIONS) {
			BinaryData pdf = libreOffice().toPdf(OfficeSamples.sent(OfficeSamples.file(extension, "Zebra Größe 5 €"), "my letter." + extension));
			assertEquals("application/pdf", pdf.getContentType());
			assertEquals("my letter.pdf", pdf.getName());
			assertTrue(extension + ": " + OfficeSamples.text(pdf), OfficeSamples.text(pdf).contains("Zebra Größe 5 €"));
		}
		BinaryData pdf = libreOffice().toPdf(OfficeSamples.sent("Größe 5 €".getBytes(Charset.forName("windows-1252")), "old.txt"));
		assertTrue(OfficeSamples.text(pdf), OfficeSamples.text(pdf).contains("Größe 5 €"));
	}

	/** What is damaged and what has a password fails, the server is not blamed for it. */
	public void testUnusableFiles() throws Exception {
		// Not even started.
		OfficeConverter converter = converter("exit 1");
		assertFailure(I18NConstants.ERROR_PROTECTED, false, converter, "a.docx",
			OfficeSamples.withPassword(OfficeSamples.file("docx", "Zebra")));
		assertFailure(I18NConstants.ERROR_PROTECTED, false, converter, "a.odt",
			replaced(OfficeSamples.file("odt", "Zebra"), "META-INF/manifest.xml", xml -> xml.replace(
				"manifest:full-path=\"content.xml\" manifest:media-type=\"\"/>",
				"manifest:full-path=\"content.xml\" manifest:media-type=\"\"><manifest:encryption-data/></manifest:file-entry>")));
		byte[] whole = OfficeSamples.file("docx", "Zebra");
		assertFailure(I18NConstants.ERROR_DAMAGED, false, converter, "a.docx", Arrays.copyOf(whole, whole.length / 2));

		if (OfficeSamples.libreOffice("TestOfficeConverter.testUnusableFiles, a file without its content")) {
			Map<String, byte[]> parts = OfficeSamples.parts(whole);
			parts.put("word/document.xml", OfficeSamples.bytes("<w:document><broken"));
			assertFailure(I18NConstants.ERROR_DAMAGED, false, libreOffice(), "a.docx", OfficeSamples.zip(parts));
		}
	}

	/** If the program fails with a file, a tiny one tells whether it works at all. */
	public void testWhoIsToBlame() throws Exception {
		byte[] file = OfficeSamples.file("odt", "Zebra");
		assertFailure(I18NConstants.ERROR_DAMAGED, false, converter("case \"$name\" in tiny*) echo %PDF-1.4 > \"$pdf\";; esac"),
			"a.odt", file);
		OfficeFailure failure = assertFailure(null, true, converter("echo No display; exit 77"), "a.odt", file);
		assertTrue(failure.getMessage(), failure.getMessage().contains("No display"));
		assertFailure(I18NConstants.PROBLEM_MISSING, true, new OfficeConverter("/not/there/soffice", LIMIT, SIZE, Locale.GERMAN), "a.odt", file);
		assertFailure(I18NConstants.PROBLEM_MISSING, true, new OfficeConverter("no-such-office", LIMIT, SIZE, Locale.GERMAN), "a.odt", file);
	}

	/** After the time limit the program ends with all it has started, also what has left its process group. */
	public void testTimeLimit() throws Exception {
		OfficeConverter converter = new OfficeConverter(OfficeSamples.program(_directory, """
			case "$name" in tiny*) echo %PDF-1.4 > "$pdf"; exit;; esac
			(setsid sh -c 'echo $$ > "$1/child"; while true; do sleep 1; done' office-child "PLACE" "$out" &)
			echo $$ > "PLACE/parent"
			while true; do sleep 1; done""".replace("PLACE", _directory.toString())).toString(), 1500, SIZE, Locale.GERMAN);
		long start = System.currentTimeMillis();
		OfficeFailure failure = assertFailure(null, false, converter, "a.odt", OfficeSamples.file("odt", "Zebra"));
		assertTrue(System.currentTimeMillis() - start < 15_000);
		assertEquals(I18NConstants.ERROR_TOO_SLOW__SECONDS.fill(Long.valueOf(1)), failure.getReason());
		for (String name : List.of("parent", "child")) {
			long process = Long.parseLong(Files.readString(_directory.resolve(name)).strip());
			assertFalse(name, ProcessHandle.of(process).map(ProcessHandle::isAlive).orElse(Boolean.FALSE).booleanValue());
		}
	}

	/** A stop of the application ends the program at once. */
	public void testInterrupted() throws Exception {
		OfficeConverter converter = converter("echo $$ > '" + _directory + "/started'; sleep 100");
		byte[] file = OfficeSamples.file("odt", "Zebra");
		List<Throwable> thrown = new ArrayList<>();
		Thread thread = new Thread(() -> {
			try {
				converter.toPdf(OfficeSamples.sent(file, "a.odt"));
			} catch (Throwable ex) {
				thrown.add(ex);
			}
		});
		thread.start();
		long end = System.currentTimeMillis() + 20_000;
		while (!Files.exists(_directory.resolve("started")) && System.currentTimeMillis() < end) {
			Thread.sleep(10);
		}
		thread.interrupt();
		thread.join(10_000);
		assertFalse(thread.isAlive());
		assertInstanceof(thrown.get(0), InterruptedException.class);
	}

	/** Neither the result nor what the program prints can fill the disk. */
	public void testSizeOfResult() throws Exception {
		String tiny = "case \"$name\" in tiny*) echo %PDF-1.4 > \"$pdf\"; exit;; esac\n";
		OfficeConverter converter = new OfficeConverter(
			OfficeSamples.program(_directory, tiny + "cat /dev/zero > \"$pdf\"").toString(), LIMIT, 1_000_000, Locale.GERMAN);
		assertFailure(I18NConstants.ERROR_TOO_LARGE, false, converter, "a.odt", OfficeSamples.file("odt", "Zebra"));

		converter = new OfficeConverter(OfficeSamples.program(_directory, tiny + "exec cat /dev/zero").toString(), LIMIT, 1_000_000, Locale.GERMAN);
		assertFailure(I18NConstants.ERROR_DAMAGED, false, converter, "a.odt", OfficeSamples.file("odt", "Zebra"));
	}

	/** The program does not learn what the environment of the application holds. */
	public void testEnvironment() throws Exception {
		converter("env > '" + _directory + "/environment'; echo %PDF-1.4 > \"$pdf\"")
			.toPdf(OfficeSamples.sent(OfficeSamples.file("odt", "Zebra"), "a.odt"));

		List<String> names = Files.readAllLines(_directory.resolve("environment")).stream()
			.map(line -> line.split("=")[0]).filter(name -> !List.of("PWD", "OLDPWD", "SHLVL", "_").contains(name)).sorted().toList();
		assertEquals(List.of("HOME", "LANG", "PATH", "SAL_USE_VCLPLUGIN", "TMPDIR"), names);
	}

	/** Nothing in the copy LibreOffice gets leads out of the file, and what it does not need is not there. */
	public void testCleanCopy() throws Exception {
		for (Map.Entry<String, byte[]> file : linking("file:///srv/secret", "png").entrySet()) {
			Map<String, byte[]> copy = clean(file.getKey(), file.getValue());
			for (Map.Entry<String, byte[]> part : copy.entrySet()) {
				String content = new String(part.getValue(), StandardCharsets.ISO_8859_1);
				assertFalse(file.getKey() + ", " + part.getKey() + ": " + content, content.contains("/srv/secret"));
			}
			for (String name : List.of("word/vbaProject.bin", "word/embeddings/other.docx", "Basic/Standard/M.xml", "word/evil.html")) {
				assertFalse(name, copy.containsKey(name));
			}
		}
	}

	/** A link to follow and the pictures of the file stay. */
	public void testCopyKeepsTheRest() throws Exception {
		byte[] picture = picture();
		Map<String, byte[]> copy = clean("a.odt", OfficeSamples.openDocument("text", "",
			"<text:p>A &amp; B&#x9;<text:a xlink:href=\"https://example.org/?a=1&amp;b=2\">C</text:a>"
				+ "<draw:frame><draw:image xlink:href=\"Pictures/a.png\"/></draw:frame></text:p>",
			Map.of("Pictures/a.png", picture)));

		String content = new String(copy.get("content.xml"), StandardCharsets.UTF_8);
		assertTrue(content, content.contains("A &amp; B\t<text:a xlink:href=\"https://example.org/?a=1&amp;b=2\">C</text:a>"));
		assertTrue(content, content.contains("xlink:href=\"Pictures/a.png\""));
		assertTrue(Arrays.equals(picture, copy.get("Pictures/a.png")));
		assertEquals("mimetype", copy.keySet().iterator().next());
	}

	/**
	 * Fields of Word and formulas without a stored result name what they load in their text, not in an
	 * address that the copy could leave out.
	 */
	public void testFieldsAndFormulas() throws Exception {
		if (!OfficeSamples.libreOffice("TestOfficeConverter.testFieldsAndFormulas")) {
			return;
		}
		Path other = Files.createDirectory(_directory.resolve("other"));
		for (String extension : OfficeSamples.EXTENSIONS) {
			Files.write(other.resolve("a." + extension), OfficeSamples.file(extension, SECRET));
		}
		Files.write(other.resolve("a.png"), picture());
		try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
			server.setSoTimeout(1);
			for (String target : List.of(other.toUri().toString().replaceAll("/$", ""),
				"http://127.0.0.1:" + server.getLocalPort())) {
				StringBuilder fields = new StringBuilder("</w:p>");
				for (String field : List.of("INCLUDETEXT \"" + target + "/a.docx\"", "INCLUDETEXT \"" + target + "/a.txt\"",
					"INCLUDEPICTURE \"" + target + "/a.png\"", "INCLUDEPICTURE \"" + target + "/a.png\" \\d",
					"LINK Word.Document.12 \"" + target + "/a.docx\" \"\" \\a \\p", "DDEAUTO soffice \"" + target + "/a.ods\" A1")) {
					fields.append("<w:p><w:r><w:fldChar w:fldCharType=\"begin\" w:dirty=\"true\"/></w:r><w:r><w:instrText>")
						.append(field.replace("\"", "&quot;"))
						.append("</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>old</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>")
						.append("<w:p><w:fldSimple w:instr=\"").append(field.replace("\"", "&quot;"))
						.append("\" w:dirty=\"true\"><w:r><w:t>old</w:t></w:r></w:fldSimple></w:p>");
				}
				Map<String, byte[]> docx = OfficeSamples.parts(OfficeSamples.file("docx", "Zebra"));
				change(docx, "word/document.xml", xml -> xml.replace("</w:p>", fields));

				StringBuilder cells = new StringBuilder();
				for (String formula : List.of("'" + target + "/a.ods'#$A.A1", "INDIRECT(\"'" + target + "/a.ods'#$A.A1\")",
					"INDIRECT(\"'" + target + "/a.xlsx'#$Sheet.A1\")", "WEBSERVICE(\"" + target + "/a.txt\")",
					"DDE(\"soffice\";\"" + target + "/a.ods\";\"A.A1\")")) {
					cells.append("<table:table-row><table:table-cell table:formula=\"of:=")
						.append(formula.replace("&", "&amp;").replace("\"", "&quot;")).append("\"/></table:table-row>");
				}
				cells.append("<table:table-row><table:table-cell table:formula=\"of:=['").append(target)
					.append("/a.ods'#$A.A1]\"/></table:table-row>");
				byte[] ods = OfficeSamples.openDocument("spreadsheet", "",
					"<table:table table:name=\"A\"><table:table-row><table:table-cell office:value-type=\"string\"><text:p>Zebra</text:p></table:table-cell></table:table-row>"
						+ cells + "</table:table>", Map.of());

				Map<String, byte[]> xlsx = OfficeSamples.parts(OfficeSamples.file("xlsx", "Zebra"));
				change(xlsx, "xl/worksheets/sheet1.xml", xml -> xml.replace("</sheetData>",
					"<row r=\"2\"><c r=\"A2\"><f>_xlfn.WEBSERVICE(\"" + target + "/a.txt\")</f></c></row>"
						+ "<row r=\"3\"><c r=\"A3\"><f>INDIRECT(\"'" + target + "/[a.xlsx]Sheet'!A1\")</f></c></row>"
						+ "<row r=\"4\"><c r=\"A4\"><f>'" + target + "/[a.xlsx]Sheet'!A1</f></c></row></sheetData>"));

				for (Map.Entry<String, byte[]> file : Map.of("fields.docx", OfficeSamples.zip(docx), "formulas.ods", ods,
					"formulas.xlsx", OfficeSamples.zip(xlsx)).entrySet()) {
					BinaryData pdf = libreOffice().toPdf(OfficeSamples.sent(file.getValue(), file.getKey()));
					String text = OfficeSamples.text(pdf);
					String what = file.getKey() + " with " + target + ": " + text;
					assertTrue(what, text.contains("Zebra"));
					assertFalse(what, text.contains(SECRET));
					assertFalse(what, showsPicture(pdf));
					try (Socket socket = server.accept()) {
						fail("A connection: " + what);
					} catch (java.net.SocketTimeoutException ex) {
						// Nobody has connected.
					}
				}
			}
		}
	}

	/** LibreOffice loads nothing from the disk of the server and nothing from the network. */
	public void testNothingIsLoaded() throws Exception {
		if (!OfficeSamples.libreOffice("TestOfficeConverter.testNothingIsLoaded")) {
			return;
		}
		Path secret = Files.createDirectory(_directory.resolve("secret"));
		Files.write(secret.resolve("png"), picture());
		for (String extension : OfficeSamples.EXTENSIONS) {
			Files.write(secret.resolve(extension), OfficeSamples.file(extension, SECRET));
		}
		AtomicInteger connections = new AtomicInteger();
		try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
			Thread listener = new Thread(() -> {
				while (true) {
					try (Socket socket = server.accept()) {
						connections.incrementAndGet();
					} catch (IOException ex) {
						return;
					}
				}
			});
			listener.setDaemon(true);
			listener.start();

			for (String target : List.of(secret.toUri().toString().replaceAll("/$", ""),
				"http://127.0.0.1:" + server.getLocalPort())) {
				for (Map.Entry<String, byte[]> file : linking(target, "png").entrySet()) {
					BinaryData pdf = libreOffice().toPdf(OfficeSamples.sent(file.getValue(), file.getKey()));
					String text = OfficeSamples.text(pdf);
					assertTrue(file.getKey() + " is converted: " + text, text.contains("Zebra"));
					assertFalse(file.getKey(), text.contains(SECRET));
					assertFalse(file.getKey() + " shows the picture.", showsPicture(pdf));
					assertEquals(file.getKey(), 0, connections.get());
				}
			}
			// The test would notice.
			BinaryData own = libreOffice().toPdf(OfficeSamples.sent(OfficeSamples.openDocument("text", "",
				"<text:p><draw:frame svg:width=\"5cm\" svg:height=\"5cm\"><draw:image xlink:href=\"Pictures/a.png\"/></draw:frame></text:p>",
				Map.of("Pictures/a.png", picture())), "own.odt"));
			assertTrue("A picture in the file is shown.", showsPicture(own));
		}
	}

	/**
	 * Files that link in all ways their formats have, each with the word Zebra.
	 *
	 * @param target
	 *        What the addresses begin with. A slash and the type of the linked file follow.
	 */
	private static Map<String, byte[]> linking(String target, String picture) throws IOException {
		Map<String, byte[]> result = new LinkedHashMap<>();
		String image = target + "/" + picture;
		String link = " xlink:type=\"simple\" xlink:show=\"embed\" xlink:actuate=\"onLoad\"";
		String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"99\" height=\"99\">"
			+ "<image xlink:href=\"" + image + "\" width=\"99\" height=\"99\"/></svg>";

		// Word: fields, linked pictures and objects, a picture that links, a template, foreign text, macros.
		String word = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
		String namespace = " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
		String drawing = "<w:p><w:r><w:drawing><wp:inline xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"><wp:extent cx=\"900000\" cy=\"900000\"/><wp:docPr id=\"1\" name=\"p\"/>"
			+ "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
			+ "<pic:nvPicPr><pic:cNvPr id=\"1\" name=\"p\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip" + namespace + " r:%s=\"%s\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>"
			+ "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"900000\" cy=\"900000\"/></a:xfrm><a:prstGeom prst=\"rect\"/></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>";
		String field = "<w:p><w:r><w:fldChar w:fldCharType=\"begin\" w:dirty=\"true\"/></w:r><w:r><w:instrText>%s</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>old</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>";
		Map<String, byte[]> docx = OfficeSamples.parts(OfficeSamples.file("docx", "Zebra"));
		change(docx, "word/document.xml", xml -> xml.replace("</w:p>", "</w:p>"
			+ drawing.formatted("link", "x1") + drawing.formatted("embed", "x2") + drawing.formatted("link", "x5")
			+ "<w:p><w:r><w:object><v:shape" + namespace + " xmlns:v=\"urn:schemas-microsoft-com:vml\" id=\"s\" style=\"width:99pt;height:99pt\"><v:imagedata r:href=\"x1\" src=\"" + image + "\"/></v:shape>"
			+ "<o:OLEObject" + namespace + " xmlns:o=\"urn:schemas-microsoft-com:office:office\" Type=\"Link\" ProgID=\"Word.Document.12\" ShapeID=\"s\" DrawAspect=\"Content\" ObjectID=\"_1\" r:id=\"x3\" UpdateMode=\"Always\"/></w:object></w:r></w:p>"
			+ "<w:altChunk" + namespace + " r:id=\"x4\"/>"));
		docx.put("word/media/a.svg", OfficeSamples.bytes(svg));
		docx.put("word/evil.html", OfficeSamples.bytes("<html><img src='" + image + "'></html>"));
		docx.put("word/embeddings/other.docx", OfficeSamples.file("docx", image));
		docx.put("word/vbaProject.bin", OfficeSamples.bytes("Shell " + image));
		change(docx, "[Content_Types].xml", xml -> xml.replace("</Types>",
			"<Default Extension=\"svg\" ContentType=\"image/svg+xml\"/><Default Extension=\"html\" ContentType=\"text/html\"/><Default Extension=\"bin\" ContentType=\"application/vnd.ms-office.vbaProject\"/></Types>"));
		docx.put("word/_rels/document.xml.rels", OfficeSamples.bytes(
			"<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
				+ relation("x1", word + "image", image, true)
				+ relation("x2", word + "image", "media/a.svg", false)
				+ relation("x3", word + "oleObject", target + "/docx", true)
				+ relation("x4", word + "aFChunk", "evil.html", false)
				+ relation("x5", word + "image", image, false)
				+ relation("x6", word + "attachedTemplate", target + "/docx", true)
				+ "</Relationships>"));
		result.put("word.docx", OfficeSamples.zip(docx));

		// A picture or text that comes in by a field is addressed in the text, which is of no harm in the PDF file.
		if (target.startsWith("http")) {
			Map<String, byte[]> fields = OfficeSamples.parts(OfficeSamples.file("docx", "Zebra"));
			change(fields, "word/document.xml", xml -> xml.replace("</w:p>", "</w:p>"
				+ field.formatted("INCLUDETEXT \"" + target + "/docx\"") + field.formatted("INCLUDEPICTURE \"" + image + "\" \\d")
				+ field.formatted("LINK Word.Document.12 \"" + target + "/docx\" \"\" \\a \\p")));
			result.put("fields.docx", OfficeSamples.zip(fields));
		}

		// Excel: a linked picture, another file, a function that asks the network.
		Map<String, byte[]> xlsx = OfficeSamples.parts(OfficeSamples.file("xlsx", "Zebra"));
		String sheet = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
		change(xlsx, "xl/worksheets/sheet1.xml", xml -> xml.replace("</sheetData>",
			"<row r=\"2\"><c r=\"A2\" t=\"str\"><f>'[1]Sheet'!A1</f><v>old</v></c></row></sheetData>").replace("</worksheet>",
				"<drawing xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:id=\"d1\"/></worksheet>"));
		xlsx.put("xl/worksheets/_rels/sheet1.xml.rels", relations(relation("d1", sheet + "drawing", "../drawings/drawing1.xml", false)));
		xlsx.put("xl/drawings/drawing1.xml", OfficeSamples.bytes(
			"<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
				+ "<xdr:oneCellAnchor><xdr:from><xdr:col>1</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>3</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from><xdr:ext cx=\"900000\" cy=\"900000\"/><xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"2\" name=\"p\"/><xdr:cNvPicPr/></xdr:nvPicPr>"
				+ "<xdr:blipFill><a:blip r:link=\"i1\"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"900000\" cy=\"900000\"/></a:xfrm><a:prstGeom prst=\"rect\"/></xdr:spPr></xdr:pic><xdr:clientData/></xdr:oneCellAnchor></xdr:wsDr>"));
		xlsx.put("xl/drawings/_rels/drawing1.xml.rels", relations(relation("i1", sheet + "image", image, true)));
		xlsx.put("xl/externalLinks/externalLink1.xml", OfficeSamples.bytes(
			"<externalLink xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><externalBook xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:id=\"e1\"><sheetNames><sheetName val=\"Sheet\"/></sheetNames></externalBook></externalLink>"));
		xlsx.put("xl/externalLinks/_rels/externalLink1.xml.rels", relations(relation("e1", sheet + "externalLinkPath", target + "/xlsx", true)));
		change(xlsx, "xl/_rels/workbook.xml.rels", xml -> xml.replace("</Relationships>",
			relation("e9", sheet + "externalLink", "externalLinks/externalLink1.xml", false) + "</Relationships>"));
		change(xlsx, "xl/workbook.xml", xml -> xml.replace("</sheets>",
			"</sheets><externalReferences><externalReference xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:id=\"e9\"/></externalReferences>"));
		change(xlsx, "[Content_Types].xml", xml -> xml.replace("</Types>",
			"<Override PartName=\"/xl/drawings/drawing1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/><Override PartName=\"/xl/externalLinks/externalLink1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.externalLink+xml\"/></Types>"));
		result.put("table.xlsx", OfficeSamples.zip(xlsx));

		// PowerPoint: a linked picture and a film.
		Map<String, byte[]> pptx = OfficeSamples.parts(OfficeSamples.file("pptx", "Zebra"));
		change(pptx, "ppt/slides/slide1.xml", xml -> xml.replace("</p:spTree>",
			"<p:pic><p:nvPicPr><p:cNvPr id=\"9\" name=\"p\"/><p:cNvPicPr/><p:nvPr><a:videoFile" + namespace + " r:link=\"v1\"/></p:nvPr></p:nvPicPr><p:blipFill><a:blip" + namespace + " r:link=\"i1\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>"
				+ "<p:spPr><a:xfrm><a:off x=\"900000\" y=\"2900000\"/><a:ext cx=\"900000\" cy=\"900000\"/></a:xfrm><a:prstGeom prst=\"rect\"/></p:spPr></p:pic></p:spTree>"));
		change(pptx, "ppt/slides/_rels/slide1.xml.rels", xml -> xml.replace("</Relationships>",
			relation("i1", sheet + "image", image, true) + relation("v1", sheet + "video", target + "/mp4", true) + "</Relationships>"));
		result.put("slides.pptx", OfficeSamples.zip(pptx));

		// OpenDocument: a background, sections, objects, frames, films, pictures in lists and forms, macros.
		String frame = "<text:p><draw:frame svg:width=\"3cm\" svg:height=\"3cm\">%s</draw:frame></text:p>";
		String macro = "<script:module xmlns:script=\"http://openoffice.org/2000/script\">Shell(\"" + image + "\")</script:module>";
		result.put("text.odt", OfficeSamples.openDocument("text",
			"<style:style style:name=\"B\" style:family=\"paragraph\"><style:paragraph-properties><style:background-image xlink:href=\"" + image + "\"" + link + "/></style:paragraph-properties></style:style>"
				+ "<text:list-style style:name=\"L\"><text:list-level-style-image text:level=\"1\" xlink:href=\"" + image + "\"" + link + "/></text:list-style>",
			"<text:p text:style-name=\"B\">Zebra</text:p><text:list text:style-name=\"L\"><text:list-item><text:p>x</text:p></text:list-item></text:list>"
				+ "<text:section text:name=\"s\"><text:section-source xlink:href=\"" + target + "/odt\"/><text:p>old</text:p></text:section>"
				+ frame.formatted("<draw:image xlink:href=\"" + image + "\"" + link + "/>")
				+ frame.formatted("<draw:image xlink:href=\"Pictures/a.svg\"" + link + "/>")
				+ frame.formatted("<draw:object xlink:href=\"" + target + "/odt\"" + link + "/>")
				+ frame.formatted("<draw:floating-frame xlink:href=\"" + target + "/odt\"" + link + "/>")
				+ frame.formatted("<draw:plugin xlink:href=\"" + target + "/mp4\" draw:mime-type=\"application/vnd.sun.star.media\"" + link + "/>"),
			Map.of("Pictures/a.svg", OfficeSamples.bytes(svg), "Basic/Standard/M.xml", OfficeSamples.bytes(macro))));
		result.put("table.ods", OfficeSamples.openDocument("spreadsheet", "",
			"<table:table table:name=\"A\"><table:table-source xlink:href=\"" + target + "/ods\" xlink:type=\"simple\" table:table-name=\"A\"/>"
				+ "<table:shapes><draw:frame svg:width=\"3cm\" svg:height=\"3cm\" svg:x=\"5cm\" svg:y=\"5cm\"><draw:image xlink:href=\"" + image + "\"" + link + "/></draw:frame></table:shapes>"
				+ "<table:table-row><table:table-cell office:value-type=\"string\"><text:p>Zebra</text:p></table:table-cell></table:table-row></table:table>",
			Map.of()));
		result.put("slides.odp", OfficeSamples.openDocument("presentation", "",
			"<draw:page draw:name=\"A\"><draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"9cm\" svg:height=\"2cm\"><draw:text-box><text:p>Zebra</text:p></draw:text-box></draw:frame>"
				+ "<draw:frame svg:x=\"1cm\" svg:y=\"4cm\" svg:width=\"3cm\" svg:height=\"3cm\"><draw:image xlink:href=\"" + image + "\"" + link + "/></draw:frame>"
				+ "<draw:frame svg:x=\"5cm\" svg:y=\"4cm\" svg:width=\"3cm\" svg:height=\"3cm\"><draw:plugin xlink:href=\"" + target + "/mp4\" draw:mime-type=\"application/vnd.sun.star.media\"" + link + "/></draw:frame></draw:page>",
			Map.of()));
		return result;
	}

	private static String relation(String id, String type, String target, boolean external) {
		return "<Relationship Id=\"" + id + "\" Type=\"" + type + "\" Target=\"" + target + "\""
			+ (external ? " TargetMode=\"External\"" : "") + "/>";
	}

	private static byte[] relations(String content) {
		return OfficeSamples.bytes(
			"<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" + content + "</Relationships>");
	}

	/** Changes a part of the file. */
	private static void change(Map<String, byte[]> parts, String name, UnaryOperator<String> change) {
		String before = new String(parts.get(name), StandardCharsets.UTF_8);
		String after = change.apply(before);
		assertFalse(name + ": " + before, before.equals(after));
		parts.put(name, OfficeSamples.bytes(after));
	}

	private static byte[] replaced(byte[] file, String part, UnaryOperator<String> change) throws IOException {
		Map<String, byte[]> parts = OfficeSamples.parts(file);
		change(parts, part, change);
		return OfficeSamples.zip(parts);
	}

	private Map<String, byte[]> clean(String name, byte[] content) throws Exception {
		Path source = _directory.resolve("source");
		Files.write(source, content);
		Path target = _directory.resolve("target");
		CleanCopy.write(source, type(name, content), target);
		return OfficeSamples.parts(Files.readAllBytes(target));
	}

	/** A picture in a color that is nowhere else. */
	private static byte[] picture() throws IOException {
		BufferedImage image = new BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB);
		for (int x = 0; x < 50; x++) {
			for (int y = 0; y < 50; y++) {
				image.setRGB(x, y, 0xFF0000);
			}
		}
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		ImageIO.write(image, "png", result);
		return result.toByteArray();
	}

	private static boolean showsPicture(BinaryData pdf) throws IOException {
		try (PDDocument document = Loader.loadPDF(OfficeType.bytes(pdf))) {
			for (int page = 0; page < document.getNumberOfPages(); page++) {
				BufferedImage image = new PDFRenderer(document).renderImage(page);
				for (int x = 0; x < image.getWidth(); x++) {
					for (int y = 0; y < image.getHeight(); y++) {
						if ((image.getRGB(x, y) & 0xFFFFFF) == 0xFF0000) {
							return true;
						}
					}
				}
			}
			return false;
		}
	}

	private static OfficeType type(String name, byte[] content) throws IOException {
		return OfficeType.of(OfficeSamples.sent(content, name));
	}

	private static OfficeConverter libreOffice() {
		return new OfficeConverter("soffice", LIMIT, SIZE, Locale.GERMAN);
	}

	private OfficeConverter converter(String script) throws IOException {
		return new OfficeConverter(OfficeSamples.program(_directory, script).toString(), LIMIT, SIZE, Locale.GERMAN);
	}

	private static OfficeFailure assertFailure(ResKey reason, boolean server, OfficeConverter converter, String name,
			byte[] content) throws InterruptedException {
		try {
			converter.toPdf(OfficeSamples.sent(content, name));
		} catch (OfficeFailure ex) {
			assertEquals(ex.getMessage(), server, ex.isOfServer());
			if (reason != null) {
				assertEquals(reason, ex.getReason());
			}
			return ex;
		}
		fail("This is no usable file: " + name);
		return null;
	}

	/** The tests with the texts of the application. */
	public static Test suite() {
		return PersonManagerSetup.createPersonManagerSetup(
			ServiceTestSetup.createSetup(new TestSuite(TestOfficeConverter.class), ResourcesModule.Module.INSTANCE));
	}

}
