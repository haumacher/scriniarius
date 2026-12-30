/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.namespace.QName;

import com.top_logic.basic.io.binary.BinaryData;

import de.haumacher.scriniarius.xml.XmlElement;
import de.haumacher.scriniarius.xml.XmlException;

/**
 * A file with the lines of an account in the format CAMT of ISO 20022: an XML file, or a ZIP file with several of them.
 *
 * <p>
 * The messages are <code>camt.052</code> (a report of the lines of some time, also of the current day) and
 * <code>camt.053</code> (the statement), in whatever version. The root element of the XML decides, whatever the name of
 * the file and its content type say. A ZIP file is one of these if the first file in it is.
 * </p>
 */
final class CamtFile {

	/** The most files in a ZIP file: the statements of the banking days of almost four years. */
	static final int MAX_FILES = 1000;

	/** The most bytes of all messages of a file. */
	static final int MAX_SIZE = 20 * 1024 * 1024;

	private static final Pattern NAMESPACE = Pattern.compile("urn:iso:std:iso:20022:tech:xsd:camt\\.05[23]\\.001\\.\\d\\d");

	/** How many bytes of a message are searched for its root element, before which there may be comments. */
	private static final int HEAD = 64 * 1024;

	/** Where macOS puts what it knows about the files. */
	private static final String ADDED_BY_SYSTEM = "__MACOSX/";

	private CamtFile() {
		// Static functions only.
	}

	/** Whether the beginning of the file says that it has such messages. */
	static boolean isCamt(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			byte[] head = in.readNBytes(HEAD);
			if (!isZip(head)) {
				return isMessage(head);
			}
		}
		try (ZipInputStream zip = open(file.getStream())) {
			ZipEntry first = zip.getNextEntry();
			while (first != null && first.isDirectory() && zip.read() < 0) {
				first = zip.getNextEntry();
			}
			return first != null && first.getName().toLowerCase(Locale.ROOT).endsWith(".xml") && isMessage(zip.readNBytes(HEAD));
		} catch (IllegalArgumentException ex) {
			// The name of an entry cannot be read.
			return false;
		}
	}

	/**
	 * Reads the messages in the file, one after the other.
	 *
	 * @param file
	 *        A file that {@link #isCamt(BinaryData) is one with such messages}.
	 * @param reader
	 *        Is given the root element of each message.
	 * @return <code>null</code> if one of them is damaged or something else, or if the file exceeds a limit.
	 */
	static <T> List<T> read(BinaryData file, Function<XmlElement, List<T>> reader) throws IOException {
		List<T> result = new ArrayList<>();
		try {
			for (byte[] content : contents(file)) {
				if (!isMessage(content)) {
					return null;
				}
				result.addAll(reader.apply(XmlElement.parse(content, Set.of())));
			}
			return result;
		} catch (Unreadable | XmlException ex) {
			return null;
		}
	}

	private static List<byte[]> contents(BinaryData file) throws IOException, Unreadable {
		byte[] content;
		try (InputStream in = file.getStream()) {
			content = read(in, MAX_SIZE);
		}
		if (!isZip(content)) {
			return List.of(content);
		}
		List<byte[]> result = new ArrayList<>();
		int left = MAX_SIZE;
		try (ZipInputStream zip = open(new ByteArrayInputStream(content))) {
			int files = 0;
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				// What is not needed is unpacked, too, and counts therefore.
				byte[] message = read(zip, left);
				left -= message.length;
				if (++files > MAX_FILES) {
					throw new Unreadable();
				}
				if (!entry.isDirectory() && !entry.getName().startsWith(ADDED_BY_SYSTEM)) {
					result.add(message);
				}
			}
		} catch (IOException | IllegalArgumentException ex) {
			// The ZIP file is damaged.
			throw new Unreadable();
		}
		return result;
	}

	private static byte[] read(InputStream in, int limit) throws IOException, Unreadable {
		byte[] result = in.readNBytes(limit + 1);
		if (result.length > limit) {
			throw new Unreadable();
		}
		return result;
	}

	private static ZipInputStream open(InputStream file) {
		// Applies only to names that do not say themselves that they are UTF-8. Every byte is a character in it.
		return new ZipInputStream(file, StandardCharsets.ISO_8859_1);
	}

	private static boolean isZip(byte[] content) {
		return content.length > 4 && content[0] == 'P' && content[1] == 'K' && content[2] == 3 && content[3] == 4;
	}

	private static boolean isMessage(byte[] content) {
		QName root = XmlElement.root(content);
		return root != null && root.getLocalPart().equals("Document") && NAMESPACE.matcher(root.getNamespaceURI()).matches();
	}

	/** The file is damaged or exceeds a limit. */
	private static final class Unreadable extends Exception {
		// Nothing to tell.
	}

}
