/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.BinaryData;

import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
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
 * The lines of an account in the format CAMT need no script: it is the same for all banks, see {@link CamtReader}.
 * </p>
 *
 * <p>
 * A file that cannot be read is no document of a bank either: the reason is in the log, and nothing fails.
 * The content of a document is never written to the log. That a parser does not fit is said only if no other one
 * does: the scripts tell similar documents apart, so that some fail for almost every document.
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

	/** What the log calls a file of which nobody says where it belongs. */
	private static final String UNKNOWN = "a file";

	private BankDocuments() {
		// Static functions only.
	}

	/**
	 * Reads a file in the format CAMT, or with the parser script that fits it.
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
		return read(file, List.of());
	}

	/**
	 * Like {@link #read(BinaryData)}, with further parsers.
	 *
	 * @param written
	 *        The parsers that are not shipped with the application. Somebody has released them, so they are tried first. A shipped
	 *        one is taken if none of them fits, or if a check fails with the one that does and none with the shipped one.
	 * @param review
	 *        Adds further checks to what a written parser reads.
	 * @param name
	 *        What the log calls the file. It must not tell anything of its content.
	 */
	public static ParseResult read(BinaryData file, List<WrittenParser> written, UnaryOperator<ParseResult> review, String name) {
		ParseResult standard = readStandard(file, name);
		return standard != null ? standard
			: readWith(file, written.isEmpty() ? List.of(shipped()) : List.of(further(written, review), shipped()), name);
	}

	/**
	 * Like {@link #read(BinaryData, List, UnaryOperator, String)}, for a file without a name.
	 */
	static ParseResult read(BinaryData file, List<WrittenParser> written) {
		return read(file, written, UnaryOperator.identity(), UNKNOWN);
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
	 * @param written
	 *        The parsers that are not shipped with the application.
	 */
	public static boolean mayBe(BinaryData file, List<WrittenParser> written) {
		try {
			if (CamtFile.isCamt(file)) {
				return true;
			}
			byte[] content = content(file);
			if (content == null) {
				return false;
			}
			Map<String, DocumentSignature> signatures = new TreeMap<>(further(written, UnaryOperator.identity()).signatures());
			signatures.putAll(shipped().signatures());
			return !candidates(signatures, content).isEmpty();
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
		return readWith(file, List.of(new Parsers(signatures, scripts, null)), UNKNOWN);
	}

	/**
	 * Parsers that are tried together: if several of them fit, none is taken.
	 *
	 * @param review
	 *        Adds further checks to what a written parser reads, <code>null</code> for the shipped ones.
	 */
	private record Parsers(Map<String, DocumentSignature> signatures, DocumentParser.ScriptSource scripts, UnaryOperator<ParseResult> review) {
		// Pure data.
	}

	private static Parsers shipped() {
		return new Parsers(Signatures.SHIPPED, ParserScripts.INSTANCE, null);
	}

	private static Parsers further(List<WrittenParser> written, UnaryOperator<ParseResult> review) {
		Map<String, DocumentSignature> signatures = new TreeMap<>();
		Map<String, WrittenParser> parsers = new HashMap<>();
		for (WrittenParser parser : written) {
			try {
				signatures.put(parser.documentType(), DocumentSignature.parse(parser.signature()));
				parsers.put(parser.documentType(), parser);
			} catch (IllegalArgumentException ex) {
				Logger.error("Documents of the type " + parser.documentType() + " are not recognized: " + ex.getMessage(), BankDocuments.class);
			}
		}
		return new Parsers(signatures, new DocumentParser.ScriptSource() {
			@Override
			public String script(String documentType) {
				return parsers.get(documentType).script();
			}

			@Override
			public DocumentKind form(String documentType) {
				return parsers.get(documentType).kind();
			}
		}, review);
	}

	/** Reads a file in the format all banks have in common, <code>null</code> for any other one. */
	private static ParseResult readStandard(BinaryData file, String name) {
		try {
			return CamtFile.isCamt(file) ? CamtReader.read(file) : null;
		} catch (IOException ex) {
			Logger.info("Not looked at as a document of a bank: " + name + ". " + ex.getMessage(), BankDocuments.class);
			return null;
		} catch (RuntimeException ex) {
			Logger.error("It could not be checked whether " + name + " is a document of a bank.", ex, BankDocuments.class);
			return null;
		}
	}

	/**
	 * Reads the file with the first of the groups of parsers one of which fits and passes its checks. If there is none, the first
	 * one that fits tells what is wrong.
	 *
	 * @param name
	 *        What the log calls the file, <code>null</code> if it need not be known that no parser fits.
	 */
	private static ParseResult readWith(BinaryData file, List<Parsers> groups, String name) {
		try {
			byte[] content = content(file);
			if (content == null) {
				return null;
			}
			if (!DocumentText.looksLikePdf(content, null)) {
				return parse(groups, false, beginning(content), () -> DocumentText.ofText(content), name);
			}
			try (PdfPages pages = PdfPages.open(content)) {
				return parse(groups, true, text(pages.first(SIGNATURE_PAGES)), () -> DocumentText.of(pages.all()), name);
			}
		} catch (IOException ex) {
			Logger.info("Not looked at as a document of a bank: " + (name == null ? UNKNOWN : name) + ". " + ex.getMessage(), BankDocuments.class);
			return null;
		} catch (RuntimeException | StackOverflowError ex) {
			Logger.error("It could not be checked whether " + (name == null ? UNKNOWN : name) + " is a document of a bank.", ex, BankDocuments.class);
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

	/** Opens the whole document. */
	private interface Opening {
		DocumentText open() throws IOException;
	}

	private static ParseResult parse(List<Parsers> groups, boolean pdf, String beginning, Opening document, String name) throws IOException {
		DocumentText text = null;
		List<String> misfits = new ArrayList<>();
		ParseResult failed = null;
		for (Parsers parsers : groups) {
			List<String> types = candidates(parsers.signatures(), pdf, beginning);
			if (types.isEmpty()) {
				continue;
			}
			if (text == null) {
				text = document.open();
			}
			List<ParseResult> results = parse(types, text, parsers, misfits);
			if (results.size() > 1) {
				Logger.warn("Several parsers fit " + (name == null ? UNKNOWN : name) + ", none of them is taken: "
					+ results.stream().map(ParseResult::documentType).collect(Collectors.joining(", ")), BankDocuments.class);
				continue;
			}
			if (results.isEmpty()) {
				continue;
			}
			ParseResult result = results.get(0);
			if (result.failedChecks().isEmpty()) {
				return result;
			}
			if (failed == null) {
				failed = result;
			}
		}
		if (failed != null) {
			return failed;
		}
		if (name != null && !misfits.isEmpty()) {
			Logger.info("No parser fits " + name + ", though it looks like a document of a bank. " + String.join("; ", misfits), BankDocuments.class);
		}
		return null;
	}

	/** @param misfits Gets why which of the parsers does not fit. */
	private static List<ParseResult> parse(List<String> types, DocumentText text, Parsers parsers, List<String> misfits) {
		DocumentParser parser = new DocumentParser(parsers.scripts());
		List<ParseResult> results = new ArrayList<>();
		for (String type : types) {
			try {
				ParseResult result = parser.parse(type, text);
				results.add(parsers.review() == null ? result : parsers.review().apply(WrittenParser.checked(text, parsers.scripts().form(type), result)));
			} catch (DocumentParseException ex) {
				if (ex.getReason() == Reason.EVALUATION_FAILED) {
					misfits.add(type + ": " + ex.getProblem());
				} else {
					// The message about a malformed result may, too.
					Logger.error("The parser for " + type + " is broken: " + ex.getReason(),
						ex.getReason() == Reason.MALFORMED_RESULT ? null : ex, BankDocuments.class);
				}
			}
		}
		return results;
	}

	/** Whether the given parser alone reads the file, whatever its checks say. */
	public static boolean fits(BinaryData file, WrittenParser parser) {
		return readWith(file, List.of(further(List.of(parser), UnaryOperator.identity())), null) != null;
	}

	/** Whether the signature of the parser is that of the file. The script is not run. */
	public static boolean isRecognized(BinaryData file, WrittenParser parser) {
		try {
			byte[] content = content(file);
			return content != null && !candidates(further(List.of(parser), UnaryOperator.identity()).signatures(), content).isEmpty();
		} catch (IOException | RuntimeException | StackOverflowError ex) {
			// A file that cannot be opened is none the parser reads. Another place says so when the document is read.
			return false;
		}
	}

	/** The text at the beginning of a document that signatures are compared with. */
	public static String beginning(BinaryData file) throws IOException {
		byte[] content = content(file);
		if (content == null) {
			return "";
		}
		if (!DocumentText.looksLikePdf(content, null)) {
			return beginning(content);
		}
		try (PdfPages pages = PdfPages.open(content)) {
			return text(pages.first(SIGNATURE_PAGES));
		}
	}

	/** The whole document, <code>null</code> if it is neither a PDF nor a text file. */
	static DocumentText open(BinaryData file) throws IOException {
		byte[] content = content(file);
		return content == null ? null : DocumentText.read(content, null);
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
