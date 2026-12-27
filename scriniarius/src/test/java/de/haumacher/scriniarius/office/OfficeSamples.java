/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.crypt.Encryptor;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.util.DefaultTempFileCreationStrategy;
import org.apache.poi.util.TempFile;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.program.ProgramDirectory;

/**
 * Office files made for the tests, and programs that stand for LibreOffice.
 */
public final class OfficeSamples {

	/** The extensions of all files that are turned into PDF files. */
	public static final List<String> EXTENSIONS = List.of("docx", "xlsx", "pptx", "odt", "ods", "odp", "txt");

	private static final String NAMESPACES = """
		 xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"\
		 xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"\
		 xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"\
		 xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"\
		 xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0"\
		 xmlns:form="urn:oasis:names:tc:opendocument:xmlns:form:1.0"\
		 xmlns:svg="urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0"\
		 xmlns:xlink="http://www.w3.org/1999/xlink" office:version="1.2"\
		""";

	private OfficeSamples() {
		// No instances.
	}

	/** Whether the tests that need LibreOffice itself can run; otherwise says that the test is skipped. */
	public static boolean libreOffice(String test) {
		boolean result = ProgramDirectory.program("soffice") != null;
		if (!result) {
			System.out.println("SKIPPED, since LibreOffice is not installed: " + test);
		}
		return result;
	}

	/** A file of the given type with the given text. */
	public static byte[] file(String extension, String text) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		switch (extension) {
			case "docx" -> {
				try (XWPFDocument document = new XWPFDocument()) {
					document.createParagraph().createRun().setText(text);
					document.write(result);
				}
			}
			case "xlsx" -> {
				try (XSSFWorkbook workbook = new XSSFWorkbook()) {
					workbook.createSheet("Sheet").createRow(0).createCell(0).setCellValue(text);
					workbook.write(result);
				}
			}
			case "pptx" -> {
				try (XMLSlideShow show = new XMLSlideShow()) {
					var box = show.createSlide().createTextBox();
					box.setAnchor(new java.awt.Rectangle(50, 50, 500, 100));
					box.setText(text);
					show.write(result);
				}
			}
			case "odt" -> {
				return openDocument("text", "", "<text:p>" + text + "</text:p>", Map.of());
			}
			case "ods" -> {
				return openDocument("spreadsheet", "",
					"<table:table table:name=\"A\"><table:table-row><table:table-cell office:value-type=\"string\"><text:p>"
						+ text + "</text:p></table:table-cell></table:table-row></table:table>",
					Map.of());
			}
			case "odp" -> {
				return openDocument("presentation", "",
					"<draw:page draw:name=\"A\"><draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"15cm\" svg:height=\"3cm\"><draw:text-box><text:p>"
						+ text + "</text:p></draw:text-box></draw:frame></draw:page>",
					Map.of());
			}
			case "txt" -> {
				return text.getBytes(StandardCharsets.UTF_8);
			}
			default -> throw new IllegalArgumentException(extension);
		}
		return result.toByteArray();
	}

	/** An OpenDocument file with the given styles, content and further parts. */
	static byte[] openDocument(String kind, String styles, String body, Map<String, byte[]> further) throws IOException {
		String type = "application/vnd.oasis.opendocument." + kind;
		Map<String, byte[]> parts = new LinkedHashMap<>();
		parts.put("mimetype", bytes(type));
		parts.put("content.xml", bytes("<office:document-content " + NAMESPACES + "><office:automatic-styles>" + styles
			+ "</office:automatic-styles><office:body><office:" + kind + ">" + body + "</office:" + kind
			+ "></office:body></office:document-content>"));
		parts.putAll(further);
		StringBuilder manifest = new StringBuilder(
			"<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
				+ "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"" + type + "\"/>");
		for (String name : parts.keySet()) {
			if (!name.equals("mimetype")) {
				manifest.append("<manifest:file-entry manifest:full-path=\"" + name + "\" manifest:media-type=\"\"/>");
			}
		}
		parts.put("META-INF/manifest.xml", bytes(manifest + "</manifest:manifest>"));
		return zip(parts);
	}

	/** An Office Open XML file with a password. */
	public static byte[] withPassword(byte[] file) throws Exception {
		// The default directory may belong to another account.
		File directory = Files.createTempDirectory("test-office-password").toFile();
		TempFile.setTempFileCreationStrategy(new DefaultTempFileCreationStrategy(directory));
		try {
			return encrypted(file);
		} finally {
			TempFile.setTempFileCreationStrategy(new DefaultTempFileCreationStrategy());
			FileUtilities.deleteR(directory);
		}
	}

	private static byte[] encrypted(byte[] file) throws Exception {
		try (POIFSFileSystem result = new POIFSFileSystem()) {
			Encryptor encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
			encryptor.confirmPassword("invented");
			try (OPCPackage content = open(file); OutputStream out = encryptor.getDataStream(result)) {
				content.save(out);
			}
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			result.writeFilesystem(bytes);
			return bytes.toByteArray();
		}
	}

	private static OPCPackage open(byte[] file) throws IOException, InvalidFormatException {
		return OPCPackage.open(new ByteArrayInputStream(file));
	}

	static byte[] zip(Map<String, byte[]> parts) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(result)) {
			for (Map.Entry<String, byte[]> part : parts.entrySet()) {
				zip.putNextEntry(new ZipEntry(part.getKey()));
				zip.write(part.getValue());
				zip.closeEntry();
			}
		}
		return result.toByteArray();
	}

	/** The parts of the ZIP file by their names. */
	static Map<String, byte[]> parts(byte[] zipFile) throws IOException {
		Map<String, byte[]> result = new LinkedHashMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipFile))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				result.put(entry.getName(), zip.readAllBytes());
			}
		}
		return result;
	}

	/** A ZIP file with one file in it. */
	public static byte[] zipOf(String name, String text) throws IOException {
		return zip(Map.of(name, bytes(text)));
	}

	/** The text in UTF-8. */
	public static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	/** The file as a client sends it that does not know its type. */
	public static BinaryData sent(byte[] content, String name) {
		return BinaryDataFactory.createBinaryData(content, "application/octet-stream", name);
	}

	/** The text of a PDF file. */
	public static String text(BinaryData pdf) throws IOException {
		try (InputStream in = pdf.getStream()) {
			return text(in.readAllBytes());
		}
	}

	/** The text of a PDF file. */
	public static String text(byte[] pdf) throws IOException {
		try (PDDocument document = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(document);
		}
	}

	/**
	 * A program that is started as LibreOffice.
	 *
	 * @param script
	 *        A shell script. It finds the file to convert in <code>$file</code>, and where the PDF file is
	 *        expected in <code>$pdf</code>.
	 */
	public static Path program(Path directory, String script) throws IOException {
		Path result = directory.resolve("office-program");
		// Replaced at once, since a former one may be running.
		Path written = directory.resolve("office-program.new");
		Files.writeString(written, """
			#!/bin/sh
			while [ $# -gt 1 ]; do
			  [ "$1" = "--outdir" ] && out="$2"
			  shift
			done
			file="$1"
			name="${file##*/}"
			pdf="$out/${name%.*}.pdf"
			""" + script + "\n");
		Files.setPosixFilePermissions(written, PosixFilePermissions.fromString("rwx------"));
		Files.move(written, result, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		return result;
	}

	/** A program that makes the given PDF file of every file. */
	public static Path program(Path directory, byte[] pdf) throws IOException {
		Path result = directory.resolve("result.pdf");
		Files.write(result, pdf);
		return program(directory, "cp '" + result.toAbsolutePath() + "' \"$pdf\"");
	}

	/** Lets the application use the given program. */
	public static void configure(String program, long timeLimit) {
		OfficeConfig config = ApplicationConfig.getInstance().getConfig(OfficeConfig.class);
		config.update(config.descriptor().getProperty(OfficeConfig.PROGRAM), program);
		config.update(config.descriptor().getProperty(OfficeConfig.TIME_LIMIT), Long.valueOf(timeLimit));
	}

	/** The settings of the application again. */
	public static void configureDefault() {
		configure("soffice", 180_000);
	}

	/** The directories of runs that are there now. */
	public static List<Path> directories() throws IOException {
		try (var files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
			return files.filter(file -> file.getFileName().toString().startsWith(OfficeConverter.DIRECTORY_PREFIX)).toList();
		}
	}

}
