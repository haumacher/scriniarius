/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.CharConversionException;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.xml.sax.SAXException;

/**
 * Copies an office file without anything LibreOffice would run or load from elsewhere.
 *
 * <p>
 * The files come from outside. With all its settings for untrusted documents, LibreOffice still
 * loads some linked content, for example the background picture of a paragraph from the disk of the
 * server and a film from the network. So it never gets the file itself, but a copy written from
 * scratch, with only those parts that are known to be harmless:
 * </p>
 *
 * <ul>
 * <li>XML documents without references to anything outside the file, see {@link CleanXml},</li>
 * <li>pictures in the formats of {@link #isPicture(byte[])}.</li>
 * </ul>
 *
 * <p>
 * Everything else is left out: macros, embedded files (the picture shown for them stays), embedded
 * fonts, films.
 * </p>
 */
class CleanCopy {

	/** How much a file may contain unpacked. */
	private static final long MAX_UNPACKED = 1024L * 1024 * 1024;

	/** How many parts a file may consist of. */
	private static final int MAX_PARTS = 50_000;

	/** How much of a part tells what it is. */
	private static final int HEAD = 64;

	private static final String MANIFEST = "META-INF/manifest.xml";

	/** Takes the part being copied, which becomes one of the copy only if it was readable to its end. */
	private final Path _part;

	private long _left = MAX_UNPACKED;

	/** The parts that are not in the copy. */
	private final Set<String> _leftOut = new HashSet<>();

	private CleanCopy(Path part) {
		_part = part;
	}

	/**
	 * Writes the copy.
	 *
	 * @param source
	 *        The file as it was added.
	 * @param type
	 *        What it is.
	 * @param target
	 *        The file to write.
	 * @throws OfficeFailure
	 *         If the file is protected, damaged or too large.
	 * @throws IOException
	 *         If the copy cannot be written.
	 */
	static void write(Path source, OfficeType type, Path target) throws OfficeFailure, IOException {
		try (OutputStream out = Files.newOutputStream(target)) {
			if (type == OfficeType.TXT) {
				String text = OfficeType.text(Files.readAllBytes(source));
				if (text == null) {
					throw OfficeFailure.ofFile(I18NConstants.ERROR_DAMAGED, null);
				}
				out.write(text.getBytes(StandardCharsets.UTF_8));
				return;
			}
			try (ZipFile zip = open(source); ZipOutputStream copy = new ZipOutputStream(out)) {
				new CleanCopy(target.resolveSibling("part")).copy(zip, type, copy);
			}
		}
	}

	private static ZipFile open(Path source) throws OfficeFailure, IOException {
		try {
			return new ZipFile(source.toFile());
		} catch (ZipException ex) {
			throw OfficeFailure.ofFile(I18NConstants.ERROR_DAMAGED, ex);
		}
	}

	private void copy(ZipFile zip, OfficeType type, ZipOutputStream out) throws OfficeFailure, IOException {
		if (zip.size() > MAX_PARTS) {
			throw OfficeFailure.ofFile(I18NConstants.ERROR_TOO_LARGE, null);
		}
		if (type.isOpenDocument()) {
			// It comes first and is not compressed.
			byte[] mimetype = type.contentType().getBytes(StandardCharsets.US_ASCII);
			ZipEntry entry = new ZipEntry(OfficeType.MIMETYPE);
			entry.setMethod(ZipEntry.STORED);
			entry.setSize(mimetype.length);
			CRC32 crc = new CRC32();
			crc.update(mimetype);
			entry.setCrc(crc.getValue());
			out.putNextEntry(entry);
			out.write(mimetype);
			out.closeEntry();
		}

		Set<String> names = new HashSet<>();
		for (ZipEntry entry : Collections.list(zip.entries())) {
			String name = entry.getName();
			if (name.equals("encrypted-package")) {
				throw OfficeFailure.ofFile(I18NConstants.ERROR_PROTECTED, null);
			}
			if (entry.isDirectory() || name.equals(MANIFEST) || name.equals(OfficeType.MIMETYPE)
				|| !names.add(name)) {
				continue;
			}
			if (isUnwanted(name) || !copyPart(zip, entry, out)) {
				_leftOut.add(name);
			}
		}

		ZipEntry manifest = zip.getEntry(MANIFEST);
		if (type.isOpenDocument() && manifest != null) {
			// It must not name what is left out: the file would count as damaged.
			copyPart(zip, manifest, out);
		}
	}

	/** What an OpenDocument file brings besides its content: macros, dialogs, menus, signatures. */
	private static boolean isUnwanted(String name) {
		return name.startsWith("Basic/") || name.startsWith("Dialogs/") || name.startsWith("Scripts/")
			|| name.startsWith("Configurations2/") || name.startsWith("Thumbnails/") || name.startsWith("META-INF/")
			|| name.startsWith("/") || name.contains("..") || name.contains("\\");
	}

	/** @return Whether the part is in the copy. */
	private boolean copyPart(ZipFile zip, ZipEntry entry, ZipOutputStream out) throws OfficeFailure, IOException {
		String name = entry.getName();
		// Outside of the block that takes every failure for one of the file.
		try (OutputStream part = new BufferedOutputStream(Files.newOutputStream(_part))) {
			try (BufferedInputStream in = new BufferedInputStream(new Limited(zip.getInputStream(entry)))) {
				if (!clean(in, name, part)) {
					return false;
				}
			} catch (TooLarge ex) {
				throw OfficeFailure.ofFile(I18NConstants.ERROR_TOO_LARGE, ex);
			} catch (CleanXml.Protected ex) {
				throw OfficeFailure.ofFile(I18NConstants.ERROR_PROTECTED, ex);
			} catch (SAXException | ZipException | EOFException | CharConversionException ex) {
				if (name.endsWith(".xml") || name.endsWith(".rels")) {
					// Without it, the PDF file could lack something without saying so.
					throw OfficeFailure.ofFile(I18NConstants.ERROR_DAMAGED, ex);
				}
				// A damaged picture, or a web page in a text.
				return false;
			}
		}
		out.putNextEntry(new ZipEntry(name));
		Files.copy(_part, out);
		out.closeEntry();
		return true;
	}

	/** @return Whether the part may be in the copy. */
	private boolean clean(BufferedInputStream in, String name, OutputStream out) throws IOException, SAXException {
		byte[] head = head(in);
		if (isXml(head)) {
			CleanXml.copy(in, out, name.endsWith(".rels"), _leftOut);
			return true;
		}
		if (head.length > 1 && head[0] == 0x1F && head[1] == (byte) 0x8B) {
			// A compressed metafile of Windows. A compressed SVG picture is left out.
			BufferedInputStream unpacked = new BufferedInputStream(new Limited(new GZIPInputStream(in)));
			boolean picture = isPicture(head(unpacked));
			if (picture) {
				unpacked.transferTo(out);
			}
			return picture;
		}
		boolean picture = isPicture(head);
		if (picture) {
			in.transferTo(out);
		}
		return picture;
	}

	private static byte[] head(BufferedInputStream in) throws IOException {
		in.mark(HEAD);
		byte[] result = in.readNBytes(HEAD);
		in.reset();
		return result;
	}

	/** Whether the part begins as an XML document, in any encoding. */
	private static boolean isXml(byte[] head) {
		for (byte b : head) {
			if (b == '<') {
				return true;
			}
			boolean mark = b == (byte) 0xEF || b == (byte) 0xBB || b == (byte) 0xBF || b == (byte) 0xFE || b == (byte) 0xFF;
			if (!mark && b != 0 && b != ' ' && b != '\t' && b != '\r' && b != '\n') {
				return false;
			}
		}
		return false;
	}

	/** Whether the part is a picture that is nothing else. PostScript, for example, is a program. */
	private static boolean isPicture(byte[] head) {
		String start = new String(head, StandardCharsets.ISO_8859_1);
		return start.startsWith("\u0089PNG") || start.startsWith("\u00FF\u00D8\u00FF") || start.startsWith("GIF8")
			|| start.startsWith("BM") || start.startsWith("II*\0") || start.startsWith("MM\0*")
			|| start.startsWith("RIFF") && start.startsWith("WEBP", 8)
			// The metafiles of Windows and of LibreOffice.
			|| start.startsWith("\u0001\0\0\0") && start.startsWith(" EMF", 40)
			|| start.startsWith("\u00D7\u00CD\u00C6\u009A") || start.startsWith("\u0001\0\t\0")
			|| start.startsWith("VCLMTF");
	}

	/** Counts what is unpacked. */
	private class Limited extends FilterInputStream {

		Limited(InputStream in) {
			super(in);
		}

		@Override
		public int read() throws IOException {
			int result = super.read();
			if (result >= 0) {
				count(1);
			}
			return result;
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException {
			int result = super.read(buffer, offset, length);
			if (result > 0) {
				count(result);
			}
			return result;
		}

		private void count(long bytes) throws TooLarge {
			_left -= bytes;
			if (_left < 0) {
				throw new TooLarge();
			}
		}
	}

	private static class TooLarge extends IOException {
		// The type tells all.
	}

}
