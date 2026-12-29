/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.BinaryData;

import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * Reads a file of which nobody knows yet whether it is a document of a bank.
 *
 * <p>
 * Almost every file of the archive is none, therefore this is found out in steps, each of which costs more
 * than the one before: by the size and the first bytes, by the text of the first pages, which has to
 * contain what a {@link DocumentSignature} says, and only then by running the scripts that are left. The
 * text is read once for all scripts.
 * </p>
 *
 * <p>
 * A file that cannot be read is no document of a bank either: the reason is in the log, and nothing fails.
 * The content of a document is never written to the log.
 * </p>
 */
public final class BankDocuments {

	/**
	 * The largest PDF that is read. The banks write text: 200 pages have a few megabytes. Larger files are
	 * scans, which have no text a parser could use.
	 */
	static final int MAX_PDF_SIZE = 20 * 1024 * 1024;

	/**
	 * The largest text file that is read, more than 20,000 lines of an account. The time a script
	 * needs grows faster than the file (1,000 lines a tenth of a second, 20,000 lines ten seconds), and the
	 * documents behind it wait meanwhile.
	 */
	static final int MAX_TEXT_SIZE = 4 * 1024 * 1024;

	/** How many bytes at the beginning tell a PDF and a text from everything else. */
	private static final int HEAD_SIZE = 8 * 1024;

	/**
	 * How many pages at the beginning are searched for a signature. A settlement may have a letter before it;
	 * the first page of the document itself is the one with the title and the name of the bank.
	 */
	static final int SIGNATURE_PAGES = 5;

	/** How many bytes at the beginning of a text file are searched for a signature: its header is there. */
	private static final int SIGNATURE_BYTES = 64 * 1024;

	private BankDocuments() {
		// Static functions only.
	}

	/**
	 * Reads a file with the parser script that fits it.
	 *
	 * <p>
	 * Needs an interaction context, see {@link DocumentParser}. If the thread is interrupted, the answer may
	 * be <code>null</code> for a document of a bank, too.
	 * </p>
	 *
	 * @param file
	 *        The file. Only its content counts, not its name and its content type.
	 * @return What the document says, also if some of its {@link ParseResult#failedChecks() checks} failed:
	 *         then it is a document of the bank, but nothing of it may be booked. <code>null</code> if no
	 *         script fits.
	 */
	public static ParseResult read(BinaryData file) {
		return read(file, ParserScripts.INSTANCE, signatures());
	}

	/**
	 * Whether the beginning of a file says that it may be a document of a bank, without running a script.
	 *
	 * <p>
	 * This takes a few milliseconds, at most the text of {@link #SIGNATURE_PAGES} pages.
	 * </p>
	 *
	 * @param file
	 *        The file. Only its content counts, not its name and its content type.
	 */
	public static boolean mayBe(BinaryData file) {
		try {
			byte[] content = content(file);
			return content != null && !candidates(signatures(), content).isEmpty();
		} catch (IOException ex) {
			Logger.info("A file is not looked at as a document of a bank: " + ex.getMessage(), BankDocuments.class);
			return false;
		} catch (RuntimeException | StackOverflowError ex) {
			Logger.error("A file could not be checked for a document of a bank.", ex, BankDocuments.class);
			return false;
		}
	}

	private static List<String> candidates(Map<String, DocumentSignature> signatures, byte[] content) throws IOException {
		if (!DocumentText.looksLikePdf(content, null)) {
			return candidates(signatures, false, beginning(content));
		}
		try (PdfPages pages = PdfPages.open(content)) {
			return candidates(signatures, true, text(pages.first(SIGNATURE_PAGES)));
		}
	}

	private static String beginning(byte[] text) {
		return new String(text, 0, Math.min(text.length, SIGNATURE_BYTES), StandardCharsets.ISO_8859_1);
	}

	/** Like {@link #read(BinaryData)}, with other scripts for a test. */
	static ParseResult read(BinaryData file, DocumentParser.ScriptSource scripts,
			Map<String, DocumentSignature> signatures) {
		try {
			byte[] content = content(file);
			if (content == null) {
				return null;
			}
			if (!DocumentText.looksLikePdf(content, null)) {
				List<String> types = candidates(signatures, false, beginning(content));
				return types.isEmpty() ? null : parse(types, DocumentText.ofText(content), scripts);
			}
			try (PdfPages pages = PdfPages.open(content)) {
				List<String> types = candidates(signatures, true, text(pages.first(SIGNATURE_PAGES)));
				return types.isEmpty() ? null : parse(types, DocumentText.of(pages.all()), scripts);
			}
		} catch (IOException ex) {
			Logger.info("A file is not looked at as a document of a bank: " + ex.getMessage(), BankDocuments.class);
			return null;
		} catch (RuntimeException | StackOverflowError ex) {
			Logger.error("A file could not be checked for a document of a bank.", ex, BankDocuments.class);
			return null;
		}
	}

	/** The content, <code>null</code> if it is neither a PDF nor a text. */
	private static byte[] content(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			byte[] head = in.readNBytes(HEAD_SIZE);
			boolean pdf = DocumentText.looksLikePdf(head, null);
			if (!pdf && isBinary(head)) {
				return null;
			}
			int limit = pdf ? MAX_PDF_SIZE : MAX_TEXT_SIZE;
			// The size a file claims to have may be unknown or wrong.
			byte[] rest = file.getSize() > limit ? null : in.readNBytes(limit - head.length + 1);
			if (rest == null || head.length + rest.length > limit) {
				throw new IOException("It is larger than " + limit / (1024 * 1024) + " MB.");
			}
			byte[] result = new byte[head.length + rest.length];
			System.arraycopy(head, 0, result, 0, head.length);
			System.arraycopy(rest, 0, result, head.length, rest.length);
			return result;
		}
	}

	/** No text file of a bank has a zero byte, pictures and office files do. */
	private static boolean isBinary(byte[] head) {
		for (byte b : head) {
			if (b == 0) {
				return true;
			}
		}
		return false;
	}

	private static String text(List<PageText> pages) {
		return pages.stream().flatMap(page -> page.runs().stream()).map(TextRun::text).collect(Collectors.joining("\n"));
	}

	private static List<String> candidates(Map<String, DocumentSignature> signatures, boolean pdf, String beginning) {
		String text = DocumentSignature.normalize(beginning);
		return signatures.entrySet().stream().filter(entry -> entry.getValue().matches(pdf, text)).map(Map.Entry::getKey)
			.toList();
	}

	private static ParseResult parse(List<String> types, DocumentText text, DocumentParser.ScriptSource scripts) {
		DocumentParser parser = new DocumentParser(scripts);
		List<ParseResult> results = new ArrayList<>();
		for (String type : types) {
			try {
				results.add(parser.parse(type, text));
			} catch (DocumentParseException ex) {
				if (ex.getReason() == Reason.EVALUATION_FAILED) {
					// The message may quote the document.
					Logger.info("A document looks like " + type + ", but the parser does not fit it.", BankDocuments.class);
				} else {
					Logger.error("The parser for " + type + " is broken: " + ex.getReason(), ex, BankDocuments.class);
				}
			}
		}
		if (results.size() > 1) {
			Logger.warn("Several parsers fit a document, none is taken: "
				+ results.stream().map(ParseResult::documentType).collect(Collectors.joining(", ")), BankDocuments.class);
			return null;
		}
		return results.isEmpty() ? null : results.get(0);
	}

	/** The signatures of the shipped scripts by document type. */
	private static Map<String, DocumentSignature> signatures() {
		return Signatures.SHIPPED;
	}

	/** Read once: the files change with the application only. */
	private static final class Signatures {

		static final Map<String, DocumentSignature> SHIPPED = load();

		private static Map<String, DocumentSignature> load() {
			Map<String, DocumentSignature> result = new TreeMap<>();
			for (String type : ParserScripts.documentTypes()) {
				try {
					result.put(type, ParserScripts.INSTANCE.signature(type));
				} catch (IOException | RuntimeException ex) {
					Logger.error("Documents of the type " + type + " are not recognized: its signature cannot be read.", ex,
						BankDocuments.class);
				}
			}
			return result;
		}
	}
}
