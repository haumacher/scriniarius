/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.BinaryData;

import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.DocumentParser.Parsed;
import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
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

	/** The check that keeps a document from being booked that has texts no confirmed one has. */
	public static final String UNKNOWN_TEXTS = "application: all texts are those of confirmed documents";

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
	 *        Says whether what a written parser reads may be booked. If several of them fit, the one is taken whose confirmed documents look
	 *        like this one.
	 * @param name
	 *        What the log calls the file. It must not tell anything of its content.
	 */
	public static ParseResult read(BinaryData file, List<WrittenParser> written, Review review, String name) {
		ParseResult standard = readStandard(file, name);
		return standard != null ? standard
			: readWith(file, written.isEmpty() ? List.of(shipped()) : List.of(further(written, review), shipped()), name);
	}

	/**
	 * Like {@link #read(BinaryData, List, Review, String)}, for a file without a name that nobody asks about.
	 */
	static ParseResult read(BinaryData file, List<WrittenParser> written) {
		return read(file, written, null, UNKNOWN);
	}

	/** Says whether something that a written parser has read may be booked. */
	public interface Review {

		/** Names of persons the document may be addressed to. They are no texts of the bank. */
		Collection<String> persons();

		/** The texts of the documents a person has confirmed for the parser that has read this, see {@link PrintedTexts#all()}. */
		Set<String> known(ParseResult result);

		/**
		 * The result with further checks.
		 *
		 * @param unknown
		 *        The texts of the document that are in none of the confirmed ones, as they are printed. Empty if it does not matter.
		 */
		ParseResult review(ParseResult result, List<String> unknown);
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
			Map<String, DocumentSignature> signatures = new TreeMap<>(further(written, null).signatures());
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
		return readWith(file, List.of(new Parsers(signatures, scripts, false, null)), UNKNOWN);
	}

	/**
	 * Parsers that are tried together.
	 *
	 * @param review
	 *        See {@link BankDocuments#read(BinaryData, List, Review, String)}, <code>null</code> if nobody asks.
	 */
	private record Parsers(Map<String, DocumentSignature> signatures, DocumentParser.ScriptSource scripts, boolean isWritten, Review review) {
		// Pure data.
	}

	private static Parsers shipped() {
		return new Parsers(Signatures.SHIPPED, ParserScripts.INSTANCE, false, null);
	}

	private static Parsers further(List<WrittenParser> written, Review review) {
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
		}, true, review);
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
			List<Candidate> results = parse(types, text, parsers, misfits);
			if (results.isEmpty()) {
				continue;
			}
			ParseResult result = best(results);
			if (result == null) {
				Logger.warn("Several parsers fit " + (name == null ? UNKNOWN : name) + ", none of them is taken: "
					+ results.stream().map(candidate -> candidate.result().documentType()).collect(Collectors.joining(", ")), BankDocuments.class);
				continue;
			}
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

	/**
	 * What one of several parsers reads.
	 *
	 * @param isRead
	 *        Whether nothing is wrong with it. Somebody may have to be asked nevertheless.
	 * @param unknown
	 *        How many texts of the document are in none of those that were confirmed.
	 */
	private record Candidate(ParseResult result, boolean isRead, int unknown) {
		// Pure data.
	}

	/**
	 * The result of the parser that fits: the only one that reads the document without a mistake, or of several the one that knows the most
	 * of its texts. <code>null</code> if nothing tells them apart.
	 */
	private static ParseResult best(List<Candidate> all) {
		if (all.size() == 1) {
			return all.get(0).result();
		}
		List<Candidate> read = all.stream().filter(Candidate::isRead).toList();
		int least = read.stream().mapToInt(Candidate::unknown).min().orElse(0);
		List<Candidate> best = read.stream().filter(candidate -> candidate.unknown() == least).toList();
		return best.size() == 1 ? best.get(0).result() : null;
	}

	/** @param misfits Gets why which of the parsers does not fit. */
	private static List<Candidate> parse(List<String> types, DocumentText text, Parsers parsers, List<String> misfits) {
		DocumentParser parser = new DocumentParser(parsers.scripts());
		List<Candidate> results = new ArrayList<>();
		for (String type : types) {
			try {
				Parsed parsed = parser.parsed(type, text);
				ParseResult result = parsers.isWritten() ? WrittenParser.checked(text, parsers.scripts().form(type), parsed.result()) : parsed.result();
				Review review = parsers.review();
				List<String> unknown = review == null || !PrintedTexts.isAsked(result) ? List.of()
					: PrintedTexts.of(text, parsed.form(), result, review.persons()).unknown(review.known(result));
				results.add(new Candidate(review == null ? result : review.review(result, unknown), result.allChecksPassed(), unknown.size()));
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
		return readWith(file, List.of(further(List.of(parser), null)), null) != null;
	}

	/**
	 * The texts of a file that were not read as values.
	 *
	 * @param persons
	 *        See {@link Review#persons()}.
	 * @return <code>null</code> if the parser does not fit the file, or cannot read it without a mistake.
	 */
	public static PrintedTexts texts(BinaryData file, WrittenParser parser, Collection<String> persons) {
		try {
			DocumentText text = isRecognized(file, parser) ? open(file) : null;
			if (text == null) {
				return null;
			}
			Parsed parsed = new DocumentParser(parser).parsed(parser.documentType(), text);
			ParseResult result = WrittenParser.checked(text, parser.kind(), parsed.result());
			return result.allChecksPassed() ? PrintedTexts.of(text, parsed.form(), result, persons) : null;
		} catch (DocumentParseException | IOException | RuntimeException | StackOverflowError ex) {
			// The message may quote the file.
			Logger.info("The texts of a file cannot be told: the parser for " + parser.documentType() + " does not fit it.", BankDocuments.class);
			return null;
		}
	}

	/** Whether the parser reads the file without a mistake, and it looks like one with the given texts, so that nobody would be asked. */
	public static boolean isLike(BinaryData file, WrittenParser parser, Collection<String> persons, PrintedTexts known) {
		ParseResult result = readWith(file, List.of(further(List.of(parser), new Review() {
			@Override
			public Collection<String> persons() {
				return persons;
			}

			@Override
			public Set<String> known(ParseResult read) {
				return known.all();
			}

			@Override
			public ParseResult review(ParseResult read, List<String> unknown) {
				return unknown.isEmpty() ? read : read.withChecks(List.of(new CheckResult(UNKNOWN_TEXTS, false, "")));
			}
		})), null);
		return result != null && result.allChecksPassed();
	}

	/** Whether the signature of the parser is that of the file. The script is not run. */
	public static boolean isRecognized(BinaryData file, WrittenParser parser) {
		try {
			byte[] content = content(file);
			return content != null && !candidates(further(List.of(parser), null).signatures(), content).isEmpty();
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
