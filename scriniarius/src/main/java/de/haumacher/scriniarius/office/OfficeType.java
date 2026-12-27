/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.top_logic.basic.io.binary.BinaryData;

/**
 * The files that become documents by being turned into PDF files.
 *
 * <p>
 * The content decides what a file is, since its name and the type a sender states can be wrong. The
 * name has to say as well that it is an office file: the temporary files of the office programs have
 * the same content and are none.
 * </p>
 */
enum OfficeType {

	/** Word. */
	DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "MS Word 2007 XML"),

	/** Excel. */
	XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Calc MS Excel 2007 XML"),

	/** PowerPoint. */
	PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation", "Impress MS PowerPoint 2007 XML"),

	/** OpenDocument text. */
	ODT("application/vnd.oasis.opendocument.text", "writer8"),

	/** OpenDocument spreadsheet. */
	ODS("application/vnd.oasis.opendocument.spreadsheet", "calc8"),

	/** OpenDocument presentation. */
	ODP("application/vnd.oasis.opendocument.presentation", "impress8"),

	/** Plain text, given to LibreOffice in UTF-8. */
	TXT("text/plain", "Text (encoded):UTF8,LF,Liberation Mono");

	/** Where an Office Open XML file lists the types of its parts. */
	static final String CONTENT_TYPES = "[Content_Types].xml";

	/** Where an OpenDocument file names its type. */
	static final String MIMETYPE = "mimetype";

	/** How much is unpacked to find the type of a file. */
	private static final long MAX_LOOKED_AT = 200L * 1024 * 1024;

	/** The name of the stream with the content in an Office Open XML file with a password. */
	private static final byte[] ENCRYPTED_PACKAGE = "EncryptedPackage".getBytes(StandardCharsets.UTF_16LE);

	private static final byte[] COMPOUND_FILE =
		{ (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1 };

	/** The start of a ZIP file. */
	private static final byte[] PACKAGE = { 'P', 'K', 3, 4 };

	/** What stands at the end of a ZIP file. */
	private static final byte[] END_OF_PACKAGE = { 'P', 'K', 5, 6 };

	/** The start of a PDF file, which can consist of text. */
	static final byte[] PDF_START = "%PDF-".getBytes(StandardCharsets.US_ASCII);

	/** The extension of the files made of the office files. */
	static final String PDF = "pdf";

	private final String _contentType;

	private final String _filter;

	OfficeType(String contentType, String filter) {
		_contentType = contentType;
		_filter = filter;
	}

	/** The content type of such a file. */
	String contentType() {
		return _contentType;
	}

	/** The filter LibreOffice reads the file with, so that it does not guess another format. */
	String filter() {
		return _filter;
	}

	/** The extension of such a file, without the dot. */
	String extension() {
		return name().toLowerCase(Locale.ROOT);
	}

	/** Whether the file is a ZIP file with XML documents. */
	boolean isPackage() {
		return this != TXT;
	}

	/** Whether this is one of the formats of OpenDocument. */
	boolean isOpenDocument() {
		return this == ODT || this == ODS || this == ODP;
	}

	/**
	 * The type of the given file, <code>null</code> if it is none of these.
	 */
	static OfficeType of(BinaryData file) throws IOException {
		String name = file.getName() == null ? "" : file.getName().strip();
		if (name.startsWith(".") || name.startsWith("~")) {
			// A lock or temporary file.
			return null;
		}
		int dot = name.lastIndexOf('.');
		String extension = dot < 0 ? "" : name.substring(dot + 1);
		OfficeType named = byExtension(extension);
		if (named == null) {
			named = byContentType(file.getContentType());
			if (named == TXT && dot >= 0) {
				// Many a file is sent as plain text: a program, a table, a log.
				return null;
			}
		}
		if (named == null) {
			// A file manager shows the PDF file of a document. New content for it can be an office file.
			return extension.equalsIgnoreCase(PDF) && startsWith(head(file), PACKAGE) ? inPackage(bytes(file), null) : null;
		}
		byte[] content = bytes(file);
		if (named == TXT) {
			return startsWith(content, PDF_START) || text(content) == null ? null : TXT;
		}
		if (isProtected(content)) {
			// What it is without the password can only be told by its name.
			return named;
		}
		return inPackage(content, named);
	}

	private static byte[] head(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readNBytes(PACKAGE.length);
		}
	}

	private static OfficeType byExtension(String extension) {
		for (OfficeType type : values()) {
			if (type.extension().equalsIgnoreCase(extension)) {
				return type;
			}
		}
		return null;
	}

	private static OfficeType byContentType(String contentType) {
		if (contentType != null) {
			String bare = contentType.split(";", 2)[0].strip();
			for (OfficeType type : values()) {
				if (type.contentType().equalsIgnoreCase(bare)) {
					return type;
				}
			}
		}
		return null;
	}

	/** Whether this is an Office Open XML file with a password, which is no ZIP file any more. */
	static boolean isProtected(byte[] content) {
		return startsWith(content, COMPOUND_FILE) && contains(content, ENCRYPTED_PACKAGE);
	}

	/**
	 * What the ZIP file says of itself; the given type, if it is cut off before that.
	 */
	private static OfficeType inPackage(byte[] content, OfficeType named) {
		if (!startsWith(content, PACKAGE)) {
			return null;
		}
		long left = MAX_LOOKED_AT;
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				boolean telling = entry.getName().equals(CONTENT_TYPES) || entry.getName().equals(MIMETYPE);
				if (telling) {
					String text = new String(zip.readNBytes(1024 * 1024), StandardCharsets.UTF_8);
					return entry.getName().equals(MIMETYPE) ? openDocument(text) : openXml(text);
				}
				left -= zip.skip(left);
				if (left <= 0) {
					return null;
				}
			}
			return contains(content, END_OF_PACKAGE) ? null : named;
		} catch (IOException | IllegalArgumentException ex) {
			return named;
		}
	}

	private static OfficeType openDocument(String mimetype) {
		OfficeType type = byContentType(mimetype);
		return type != null && type.isOpenDocument() ? type : null;
	}

	/** A file with macros or a template has another type and is not among them. */
	private static OfficeType openXml(String contentTypes) {
		for (OfficeType type : new OfficeType[] { DOCX, XLSX, PPTX }) {
			if (contentTypes.contains(type.contentType() + ".main+xml")) {
				return type;
			}
		}
		return null;
	}

	/**
	 * The given content as text, <code>null</code> if it is none.
	 *
	 * <p>
	 * A byte order mark tells the encoding. Without one, what is no valid UTF-8 is taken for the
	 * encoding of older programs on Windows or DOS.
	 * </p>
	 */
	static String text(byte[] content) {
		String result;
		if (startsWith(content, new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF })) {
			result = decode(content, 3, StandardCharsets.UTF_8);
		} else if (startsWith(content, new byte[] { (byte) 0xFF, (byte) 0xFE })) {
			result = decode(content, 2, StandardCharsets.UTF_16LE);
		} else if (startsWith(content, new byte[] { (byte) 0xFE, (byte) 0xFF })) {
			result = decode(content, 2, StandardCharsets.UTF_16BE);
		} else {
			result = decode(content, 0, StandardCharsets.UTF_8);
			if (result == null) {
				result = decode(content, 0, Charset.forName("windows-1252"));
			}
			if (result == null) {
				// Has bytes that stand for no character on Windows, but for "ü" and others on DOS.
				result = decode(content, 0, Charset.isSupported("IBM850") ? Charset.forName("IBM850") : StandardCharsets.ISO_8859_1);
			}
		}
		return result == null || result.chars().anyMatch(OfficeType::isBinary) ? null : result;
	}

	/** Whether no text has such a character. Tabs, line and page breaks and the end of file of DOS are none. */
	private static boolean isBinary(int c) {
		return c < ' ' && c != '\t' && c != '\n' && c != '\r' && c != '\f' && c != 0x0B && c != 0x1A;
	}

	private static String decode(byte[] content, int from, Charset charset) {
		try {
			// A new decoder reports what it cannot read.
			return charset.newDecoder().decode(ByteBuffer.wrap(content, from, content.length - from)).toString();
		} catch (CharacterCodingException ex) {
			return null;
		}
	}

	static byte[] bytes(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		}
	}

	static boolean startsWith(byte[] content, byte[] start) {
		return startsWith(content, 0, start);
	}

	private static boolean startsWith(byte[] content, int offset, byte[] start) {
		if (content.length - offset < start.length) {
			return false;
		}
		for (int n = 0; n < start.length; n++) {
			if (content[offset + n] != start[n]) {
				return false;
			}
		}
		return true;
	}

	private static boolean contains(byte[] content, byte[] part) {
		for (int n = 0; n + part.length <= content.length; n++) {
			if (startsWith(content, n, part)) {
				return true;
			}
		}
		return false;
	}

}
