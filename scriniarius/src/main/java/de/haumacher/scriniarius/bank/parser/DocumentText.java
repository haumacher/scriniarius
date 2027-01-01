/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

import de.haumacher.scriniarius.bank.parser.PrintedLines.Line;

/**
 * The content of a bank document: the value a parser script receives.
 *
 * <p>
 * A document is either a PDF, which offers the text runs of its {@link #pages() pages}, or a text
 * file such as a CSV export, which offers its {@link #text(String) text} in the charset the script
 * names. Asking a document for the other form fails, so that a script fed with a document of the
 * wrong format reports that.
 * </p>
 *
 * <p>
 * The content is read completely when loading; the object does not change and holds no reference to
 * the PDF.
 * </p>
 */
public final class DocumentText {

	private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

	/** How far from the start of a file the PDF header may be. */
	private static final int PDF_MAGIC_RANGE = 1024;

	private final List<PageText> _pages;

	/** The bytes of a text file, <code>null</code> for a PDF. */
	private final byte[] _content;

	/** Made when somebody asks for them. */
	private PrintedLines _lines;

	private DocumentText(List<PageText> pages) {
		_pages = List.copyOf(pages);
		_content = null;
	}

	private DocumentText(byte[] content) {
		_pages = List.of();
		_content = content.clone();
	}

	private DocumentText(DocumentText document, PrintedLines lines) {
		_pages = document._pages;
		_content = document._content;
		_lines = lines;
	}

	/** The same document for somebody who searches something that can be read from a text, see {@link PrintedLines#readAs(Function, Set)}. */
	DocumentText readAs(Function<String, Object> reader, Set<Line> places) {
		return new DocumentText(this, lines().readAs(reader, places));
	}

	/**
	 * Creates a {@link DocumentText} from already read pages.
	 */
	public static DocumentText of(List<PageText> pages) {
		return new DocumentText(pages);
	}

	/**
	 * Reads the text of the given PDF.
	 *
	 * @param pdf
	 *        The content of a PDF file.
	 * @throws IOException
	 *         If the content is no readable PDF, or exceeds a limit of {@link PdfPages}.
	 */
	public static DocumentText load(byte[] pdf) throws IOException {
		try (PdfPages pages = PdfPages.open(pdf)) {
			return new DocumentText(pages.all());
		}
	}

	/**
	 * Creates a {@link DocumentText} for a text file, e.g. a CSV export.
	 *
	 * @param content
	 *        The bytes of the file; they are decoded by {@link #text(String)}.
	 */
	public static DocumentText ofText(byte[] content) {
		return new DocumentText(content);
	}

	/**
	 * Reads a document of either format.
	 *
	 * @param content
	 *        The content of the file.
	 * @param fileName
	 *        The name of the file, <code>null</code> if unknown.
	 * @return The PDF, if the content {@link #looksLikePdf(byte[], String) looks like one};
	 *         otherwise the content as text file.
	 * @throws IOException
	 *         If the content looks like a PDF, but is not readable as such.
	 */
	public static DocumentText read(byte[] content, String fileName) throws IOException {
		return looksLikePdf(content, fileName) ? load(content) : ofText(content);
	}

	/**
	 * Whether a file is to be read as PDF: its content has the PDF header near its start, or its
	 * name ends with <code>.pdf</code>.
	 *
	 * @param content
	 *        The content of the file.
	 * @param fileName
	 *        The name of the file, <code>null</code> if unknown.
	 */
	public static boolean looksLikePdf(byte[] content, String fileName) {
		if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
			return true;
		}
		int last = Math.min(content.length, PDF_MAGIC_RANGE) - PDF_MAGIC.length;
		search:
		for (int start = 0; start <= last; start++) {
			for (int n = 0; n < PDF_MAGIC.length; n++) {
				if (content[start + n] != PDF_MAGIC[n]) {
					continue search;
				}
			}
			return true;
		}
		return false;
	}

	/**
	 * Whether the document is a PDF (with {@link #pages()}) and no text file (with
	 * {@link #text(String)}).
	 */
	public boolean isPdf() {
		return _content == null;
	}

	/**
	 * The pages of the document, none for a text file.
	 */
	public List<PageText> pages() {
		return _pages;
	}

	/** What is printed, as a reader sees it. */
	synchronized PrintedLines lines() {
		if (_lines == null) {
			_lines = isPdf() ? PrintedLines.ofPages(_pages) : PrintedLines.ofText(text());
		}
		return _lines;
	}

	/** The text of a text file in the charset its content fits. */
	String text() {
		String utf8 = findText("UTF-8");
		return utf8 == null ? text("ISO-8859-15") : utf8;
	}

	/**
	 * The text of a text file.
	 *
	 * @param charset
	 *        The name of the charset the file is written in, e.g. <code>ISO-8859-15</code>.
	 * @return The text without a leading byte order mark.
	 * @throws ParseBlockException
	 *         If the document is a PDF, the charset is unknown, or the content is no text in that
	 *         charset.
	 */
	public String text(String charset) {
		String text = findText(charset);
		if (text == null) {
			throw ParseBlockException.missing("The document is no text in the charset " + Charset.forName(charset).name());
		}
		return text;
	}

	/**
	 * The text of a text file, if it is text in the given charset: for a file that is written in one
	 * of several charsets.
	 *
	 * @param charset
	 *        The name of the charset to read the file in.
	 * @return The text without a leading byte order mark; <code>null</code>, if the content is no
	 *         text in that charset.
	 * @throws ParseBlockException
	 *         If the document is a PDF or the charset is unknown.
	 */
	public String findText(String charset) {
		if (_content == null) {
			throw ParseBlockException.missing("The document is a PDF, no text file");
		}
		Charset decoderCharset;
		try {
			decoderCharset = Charset.forName(charset);
		} catch (IllegalArgumentException ex) {
			throw new ParseBlockException("Unknown charset: '" + charset + "'", ex);
		}
		try {
			String text = decoderCharset.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(_content))
				.toString();
			return text.startsWith("\uFEFF") ? text.substring(1) : text;
		} catch (CharacterCodingException ex) {
			return null;
		}
	}

	/**
	 * The page with the given zero-based index.
	 *
	 * @throws ParseBlockException
	 *         If the document has no such page.
	 */
	public PageText page(int index) {
		if (_content != null) {
			throw ParseBlockException.missing("The document is a text file, no PDF: it has no pages");
		}
		if (index < 0 || index >= _pages.size()) {
			throw new ParseBlockException(
				"No page with index " + index + ": the document has " + _pages.size() + " page(s)");
		}
		return _pages.get(index);
	}
}
