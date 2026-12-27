/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import com.top_logic.basic.mime.MimeTypesModule;

/**
 * Tells what a file is by its content, since a mail comes from anybody and says what it likes.
 */
final class FileTypes {

	/** What cannot be told. */
	static final String UNKNOWN = "application/octet-stream";

	private static final String PDF = "application/pdf";

	/** A PDF may begin with something else. */
	private static final int PDF_START = 1024;

	private static final Pattern EXTENSION = Pattern.compile("(?<=.)\\.[A-Za-z0-9]{1,8}$");

	/** The brands of the image format HEIF as a phone writes it. */
	private static final List<String> HEIC = List.of("heic", "heix", "hevc", "hevx", "mif1", "msf1");

	private FileTypes() {
		// No instances.
	}

	/**
	 * The content type of a file. A name that claims to be a PDF or an image is not believed when the
	 * content is something else.
	 */
	static String contentType(String name, byte[] content) {
		String result = byContent(content);
		if (result != null) {
			return result;
		}
		String claimed = byName(name);
		return PDF.equals(claimed) || claimed.startsWith("image/") ? UNKNOWN : claimed;
	}

	/** The given name with an extension that fits to the content type. */
	static String withExtension(String name, String contentType) {
		String extension = extension(contentType);
		if (extension == null || contentType.equals(byName(name))) {
			return name;
		}
		return UNKNOWN.equals(byName(name)) ? name + extension : EXTENSION.matcher(name).replaceFirst("") + extension;
	}

	private static String byName(String name) {
		String result = MimeTypesModule.getInstance().getMimeType(name);
		return result == null ? UNKNOWN : result;
	}

	private static String byContent(byte[] content) {
		String start = new String(content, 0, Math.min(content.length, PDF_START), StandardCharsets.ISO_8859_1);
		if (start.startsWith("\u00FF\u00D8\u00FF")) {
			return "image/jpeg";
		}
		if (start.startsWith("\u0089PNG\r\n\u001A\n")) {
			return "image/png";
		}
		if (start.startsWith("GIF87a") || start.startsWith("GIF89a")) {
			return "image/gif";
		}
		if (start.startsWith("II*\0") || start.startsWith("MM\0*")) {
			return "image/tiff";
		}
		if (start.startsWith("RIFF") && start.startsWith("WEBP", 8)) {
			return "image/webp";
		}
		if (start.startsWith("ftyp", 4) && start.length() >= 12 && HEIC.contains(start.substring(8, 12))) {
			return "image/heic";
		}
		if (start.startsWith("BM") && start.startsWith("\0\0\0\0", 6)) {
			return "image/bmp";
		}
		return start.contains("%PDF-") ? PDF : null;
	}

	private static String extension(String contentType) {
		return switch (contentType) {
			case PDF -> ".pdf";
			case "image/jpeg" -> ".jpg";
			case "image/png" -> ".png";
			case "image/gif" -> ".gif";
			case "image/tiff" -> ".tif";
			case "image/webp" -> ".webp";
			case "image/heic" -> ".heic";
			case "image/bmp" -> ".bmp";
			default -> null;
		};
	}

}
