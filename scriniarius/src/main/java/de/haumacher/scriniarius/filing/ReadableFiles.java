/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.mime.MimeTypesModule;

import de.haumacher.scriniarius.invoice.Invoices;
import de.haumacher.scriniarius.office.OfficeFunctions;

/**
 * Tells which files the application can read. The archive stores all others as they are.
 *
 * <p>
 * Both what a file claims to be and its content have to say so: the raw image of a camera is built like
 * a TIFF, a drawing program stores a PDF in its own files, and a file called <code>.pdf</code> may be
 * anything.
 * </p>
 */
final class ReadableFiles {

	private static final String PDF = "application/pdf";

	private static final String JPEG = "image/jpeg";

	private static final String BMP = "image/bmp";

	private static final String UNKNOWN = "application/octet-stream";

	/** A PDF may begin with something else. */
	private static final int HEAD = 1024;

	/** The types a readable PDF or image can claim, with the name used here. */
	private static final Map<String, String> TYPES = Map.ofEntries(
		Map.entry(PDF, PDF),
		Map.entry("application/x-pdf", PDF),
		Map.entry(JPEG, JPEG),
		Map.entry("image/jpg", JPEG),
		Map.entry("image/pjpeg", JPEG),
		Map.entry("image/png", "image/png"),
		Map.entry("image/x-png", "image/png"),
		Map.entry("image/gif", "image/gif"),
		Map.entry("image/tiff", "image/tiff"),
		Map.entry("image/webp", "image/webp"),
		Map.entry("image/heic", "image/heic"),
		Map.entry("image/heif", "image/heic"),
		Map.entry(BMP, BMP),
		Map.entry("image/x-bmp", BMP),
		Map.entry("image/x-ms-bmp", BMP));

	/** The brands of the image format HEIF as a phone writes it. */
	private static final List<String> HEIC = List.of("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1");

	private ReadableFiles() {
		// Static utility.
	}

	/**
	 * Whether the application can read the file.
	 *
	 * <p>
	 * If the storage does not have the content, a file that claims to be readable counts as such: its reading
	 * fails, and the document says why.
	 * </p>
	 */
	static boolean isReadable(BinaryData file) {
		try {
			return displayType(file) != null || Invoices.isInvoiceFile(file) || OfficeFunctions.isOfficeFile(file);
		} catch (IOException | RuntimeException ex) {
			return true;
		}
	}

	/**
	 * What a PDF file or an image really is.
	 *
	 * @return <code>null</code> if the file is neither, or does not claim to be one of them.
	 */
	static String displayType(BinaryData file) throws IOException {
		String claimed = bare(file.getContentType());
		String name = file.getName() == null ? "" : file.getName().strip();
		if (claimed.isEmpty() || claimed.equals(UNKNOWN)) {
			claimed = name.lastIndexOf('.') > 0 ? bare(MimeTypesModule.getInstance().getMimeType(name)) : "";
		}
		if (!claimed.isEmpty() && !TYPES.containsKey(claimed)) {
			return null;
		}
		String head = head(file);
		String result = byContent(head);
		// What claims nothing at all has to begin as such a file does.
		return PDF.equals(result) && claimed.isEmpty() && !head.startsWith("%PDF-") ? null : result;
	}

	/** Whether the type a file states means the same as its {@link #displayType(BinaryData)}. */
	static boolean isStated(BinaryData file, String displayType) {
		return displayType.equals(TYPES.get(bare(file.getContentType())));
	}

	/** The usual extension of a {@link #displayType(BinaryData)}, with its dot. */
	static String extension(String displayType) {
		String kind = displayType.substring(displayType.indexOf('/') + 1);
		return "." + switch (kind) {
			case "jpeg" -> "jpg";
			case "tiff" -> "tif";
			default -> kind;
		};
	}

	private static String bare(String contentType) {
		return contentType == null ? "" : contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
	}

	private static String head(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return new String(in.readNBytes(HEAD), StandardCharsets.ISO_8859_1);
		}
	}

	private static String byContent(String head) {
		if (head.startsWith("\u00FF\u00D8\u00FF")) {
			return JPEG;
		}
		if (head.startsWith("\u0089PNG\r\n\u001A\n")) {
			return "image/png";
		}
		if (head.startsWith("GIF87a") || head.startsWith("GIF89a")) {
			return "image/gif";
		}
		if (head.startsWith("II*\0") || head.startsWith("MM\0*")) {
			return "image/tiff";
		}
		if (head.startsWith("RIFF") && head.startsWith("WEBP", 8)) {
			return "image/webp";
		}
		if (head.startsWith("ftyp", 4) && head.length() >= 12 && HEIC.contains(head.substring(8, 12))) {
			return "image/heic";
		}
		if (head.startsWith("BM") && head.startsWith("\0\0\0\0", 6)) {
			return BMP;
		}
		return head.contains("%PDF-") ? PDF : null;
	}

}
