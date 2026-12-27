/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import com.top_logic.basic.mime.MimeTypesModule;

/**
 * Finds the name of a file whose name does not tell its type.
 *
 * <p>
 * Many devices send a file under a temporary name and rename it when it is complete. The file is
 * stored before that, and the application tells the type of a file by the extension of its name.
 * </p>
 */
final class FileNames {

	private static final String UNKNOWN_TYPE = "application/octet-stream";

	/** The extensions of temporary names. */
	private static final Pattern TEMPORARY = Pattern.compile("(?i)(?<=.)\\.(part|filepart|tmp|temp)$");

	/** An extension that is no number, as some devices append one to the name. */
	private static final Pattern EXTENSION = Pattern.compile("(?<=.)\\.(?=[0-9]*[A-Za-z])[A-Za-z0-9]{1,16}$");

	/** What a temporary name begins with. */
	private static final Pattern MARK = Pattern.compile("^[.~]+(?=.)");

	private FileNames() {
		// No instances.
	}

	/**
	 * The given name without the extension of a temporary name, with the extension that fits to the
	 * content if the name has none that tells a type. The name of any other file stays, also if its
	 * extension is unknown.
	 */
	static String withExtension(String name, byte[] content) {
		if (hasKnownType(name)) {
			return name;
		}
		String result = TEMPORARY.matcher(name).replaceFirst("");
		if (hasKnownType(result)) {
			return result;
		}
		String extension = extension(content);
		boolean complete = EXTENSION.matcher(result).find();
		if (complete && (extension == null || extension.equals(".tif"))) {
			// The raw files of cameras begin like a TIFF image.
			return result;
		}
		// Some devices mark a temporary name at its beginning. Of a scan, it is nothing else.
		return extension == null ? name : MARK.matcher(result).replaceFirst("") + extension;
	}

	private static boolean hasKnownType(String name) {
		// As the type of the stored file is found.
		return !UNKNOWN_TYPE.equals(MimeTypesModule.getInstance().getMimeType(name));
	}

	/** The extension for what scanners produce, <code>null</code> for anything else. */
	private static String extension(byte[] content) {
		if (startsWith(content, "%PDF-")) {
			return ".pdf";
		}
		if (startsWith(content, "\u00FF\u00D8\u00FF")) {
			return ".jpg";
		}
		if (startsWith(content, "\u0089PNG\r\n\u001A\n")) {
			return ".png";
		}
		if (startsWith(content, "II*\0") || startsWith(content, "MM\0*")) {
			return ".tif";
		}
		return null;
	}

	private static boolean startsWith(byte[] content, String start) {
		return content.length >= start.length()
			&& new String(content, 0, start.length(), StandardCharsets.ISO_8859_1).equals(start);
	}

}
