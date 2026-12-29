/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * What a written parser must fulfill besides the checks of its result: it reads the next document of this kind, too, and
 * contains nothing of the one it was written for. Pure functions.
 *
 * <p>
 * The problems are instructions for the author. They may quote the document.
 * </p>
 */
final class ScriptReview {

	/** A position in points instead of one computed from what is printed. */
	private static final Pattern FIXED_EDGE =
		Pattern.compile("\\b(?:left|right|top|bottom)\\s*:\\s*\\d+(?:\\.\\d+)?\\s*[,)}]");

	/** The edges of the columns of <code>bankTable</code>. */
	private static final Pattern FIXED_COLUMN = Pattern.compile("bankTable\\(\\s*\\{[^}]*:\\s*\\d+(?:\\.\\d+)?\\s*[,}]");

	/** Where a text is printed, compared with a number. */
	private static final Pattern FIXED_PLACE =
		Pattern.compile("bank(?:Left|Right|Top|Bottom)\\([^()]*\\)\\s*(?:[<>]=?|[=!]=)\\s*\\d{2,}|\\d{2,}(?:\\.\\d+)?\\s*(?:[<>]=?|[=!]=)\\s*\\$\\w+\\.bank(?:Left|Right|Top|Bottom)\\(");

	/** A number, an amount, a day or an identifier, also in groups. */
	private static final Pattern DIGITS = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}\\d|\\d(?:[\\d .,/-]*\\d)?");

	/** How many digits make a number of the document. Fewer are in labels, too. */
	private static final int MIN_DIGITS = 4;

	private static final Pattern NUMBER = Pattern.compile("(?<![\\w$.])\\d+(?:\\.\\d+)?(?![\\w.])");

	/** The names of charsets have digits. */
	private static final Pattern CHARSET = Pattern.compile("(?i)ISO-8859-\\d+|UTF-\\d+|windows-\\d+|cp\\d+");

	/** The fields of a result that name somebody or something of the document rather than its layout. */
	private static final Pattern PERSONAL_FIELD = Pattern.compile("(?i).*(?:holder|owner|customer|client|person|address|inhaber|kunde|recipient|^name).*");

	/** What a posting says that is printed in every document of the kind. */
	private static final Set<String> COMMON_ATTRIBUTES = Set.of("bookingText", "tradingVenue", "originalCurrency");

	/** The words of the structure of a result: a text of the document may be one of them, too. */
	private static final Set<String> VOCABULARY = Stream.concat(ProposedPosting.BANK_ATTRIBUTES.keySet().stream(),
		Stream.of("kind", "bank", "account", "iban", "depot", "category", "label", "document", "subject", "date", "period", "from", "to", "stated",
			"fields", "transactions", "snapshots", "checks", "executedAt", "description", "postings", "incomplete", "amount", "value", "sourceLine",
			"sourceLineHash", "instrument", "isin", "wkn", "name", "snapshotDate", "totalValue", "positions", "role", "opening", "closing", "quantity",
			"price", "costValue", "rows", "rowKey", "rowNumber", "total", "security", "text")).collect(Collectors.toUnmodifiableSet());

	private static final Pattern WEB_ADDRESS = Pattern.compile("(?i)(?:www\\.)?[\\p{L}\\d-]{3,}\\.(?:de|com|net|org|eu|at|ch|bank|info|fr|nl|be|es|it|lu|uk)");

	private static final Pattern BIC = Pattern.compile("[A-Z]{4}[A-Z]{2}[A-Z0-9]{2}(?:[A-Z0-9]{3})?");

	/** How many texts besides the format a signature has at least. */
	private static final int MIN_SIGNATURE = 3;

	private static final int MIN_SIGNATURE_TEXT = 4;

	private ScriptReview() {
		// Static functions only.
	}

	/**
	 * A script, taken apart.
	 *
	 * @param text
	 *        The script without its comments: nothing checks what they say.
	 * @param code
	 *        The same with all its texts empty.
	 * @param texts
	 *        Its texts.
	 */
	record Source(String text, String code, List<String> texts) {

		static Source of(String script) {
			StringBuilder text = new StringBuilder();
			StringBuilder code = new StringBuilder();
			List<String> texts = new ArrayList<>();
			int n = 0;
			while (n < script.length()) {
				char c = script.charAt(n);
				if (script.startsWith("//", n)) {
					n = end(script, "\n", n);
				} else if (script.startsWith("/*", n)) {
					n = Math.min(script.length(), end(script, "*/", n + 2) + 2);
					text.append(' ');
					code.append(' ');
				} else if (c == '"' || c == '\'') {
					String quote = script.startsWith("\"\"\"", n) ? "\"\"\"" : String.valueOf(c);
					int begin = n + quote.length();
					int end = begin;
					while (end < script.length() && !script.startsWith(quote, end)) {
						end += script.charAt(end) == '\\' ? 2 : 1;
					}
					end = Math.min(end, script.length());
					texts.add(script.substring(begin, end));
					code.append("\"\"");
					int next = Math.min(script.length(), end + quote.length());
					text.append(script, n, next);
					n = next;
				} else {
					text.append(c);
					code.append(c);
					n++;
				}
			}
			return new Source(text.toString().replaceAll("(?m)[ \\t]+$", "").replaceAll("\\n{2,}", "\n").strip(), code.toString(), texts);
		}

		private static int end(String script, String mark, int from) {
			int result = script.indexOf(mark, from);
			return result < 0 ? script.length() : result;
		}
	}

	/**
	 * Why the parser is tied to the document it was written for.
	 *
	 * @param result
	 *        What it reads from the document, <code>null</code> if it does not read it yet.
	 * @param names
	 *        Names of persons that must not be in the parser.
	 */
	static List<String> tied(WrittenParser parser, DocumentText document, ParseResult result, Collection<String> names) {
		List<String> problems = new ArrayList<>();
		Source script = Source.of(parser.script());
		if (FIXED_EDGE.matcher(script.code()).find() || FIXED_COLUMN.matcher(script.code()).find()
			|| FIXED_PLACE.matcher(script.code()).find()) {
			problems.add("The script uses fixed positions in points. Compute every position from a label or a header"
				+ " ($label.bankRight() + 2), and read a table with bankRoleTable.");
		}

		List<String> texts = new ArrayList<>(script.texts());
		texts.addAll(List.of(parser.documentType().split(":")));
		parser.signature().lines().skip(1).flatMap(line -> Stream.of(line.split("\\|"))).map(String::strip).forEach(texts::add);

		String text = WrittenParser.text(document);
		String normalized = DocumentSignature.normalize(text);
		Set<String> words = words(text);
		Map<String, Integer> contents = contents(result);
		Set<String> values = new LinkedHashSet<>();
		for (String literal : texts) {
			numbers(values, literal, normalized);
			if (!VOCABULARY.contains(literal) && isContent(DocumentSignature.normalize(literal), normalized, contents)) {
				values.add(literal);
			}
			Set<String> literalWords = words(literal);
			names.stream().flatMap(name -> words(name).stream()).filter(word -> word.length() >= MIN_SIGNATURE_TEXT)
				.filter(word -> literalWords.contains(word) && words.contains(word)).forEach(word -> values.add(literal));
		}
		Set<BigDecimal> printed = DocumentChecks.printed(document);
		Matcher number = NUMBER.matcher(script.code());
		while (number.find()) {
			BigDecimal value = new BigDecimal(number.group());
			// Smaller ones are tolerances, percentages and positions in a list.
			boolean isSuspicious = value.compareTo(new BigDecimal(1000)) >= 0
				|| value.stripTrailingZeros().scale() > 0 && value.compareTo(new BigDecimal("0.05")) > 0;
			if (isSuspicious && printed.stream().anyMatch(other -> other.compareTo(value) == 0)) {
				values.add(number.group());
			}
		}
		if (!values.isEmpty()) {
			problems.add("The answer contains values of this document: " + String.join(", ", values)
				+ ". Read them from the document, and find them by a label or a title the bank prints in every document of this kind.");
		}
		return problems;
	}

	/** The numbers in the text that are printed in the document. */
	private static void numbers(Set<String> values, String literal, String document) {
		Matcher digits = DIGITS.matcher(CHARSET.matcher(literal).replaceAll(" "));
		while (digits.find()) {
			String value = digits.group();
			if (value.chars().filter(Character::isDigit).count() >= MIN_DIGITS && document.contains(DocumentSignature.normalize(value))) {
				values.add(value);
			}
		}
	}

	/** Whether the text is printed only within the values the script has read: then it is no label. */
	private static boolean isContent(String literal, String document, Map<String, Integer> contents) {
		if (literal.length() < 3) {
			return false;
		}
		int printed = count(document, literal);
		if (printed == 0) {
			return false;
		}
		int read = 0;
		for (Map.Entry<String, Integer> value : contents.entrySet()) {
			String content = value.getKey();
			if (content.contains(literal)) {
				read += count(content, literal) * Math.min(value.getValue().intValue(), Math.max(1, count(document, content)));
			} else if (literal.contains(content) && count(document, content) <= value.getValue().intValue()) {
				// A label together with the value behind it. The name of the bank is printed elsewhere, too.
				read += printed;
			}
		}
		return read >= printed;
	}

	private static int count(String text, String part) {
		int result = 0;
		for (int n = text.indexOf(part); n >= 0; n = text.indexOf(part, n + part.length())) {
			result++;
		}
		return result;
	}

	/** What the script has read of this one document, prepared by {@link DocumentSignature#normalize(String)}, with the number of times. */
	private static Map<String, Integer> contents(ParseResult result) {
		List<String> values = new ArrayList<>();
		if (result != null) {
			values.add(result.subject());
			identifiers(values, result.account());
			for (ProposedTransaction transaction : result.transactions()) {
				for (ProposedPosting posting : transaction.postings()) {
					identifiers(values, posting.account());
					posting.bankAttributes().forEach((name, value) -> {
						if (value instanceof String text && !COMMON_ATTRIBUTES.contains(name)) {
							values.add(text);
							values.addAll(text.lines().toList());
						}
					});
					if (posting.instrument() != null) {
						values.addAll(Stream.of(posting.instrument().isin(), posting.instrument().wkn(), posting.instrument().name()).filter(x -> x != null).toList());
					}
				}
			}
			for (ProposedSnapshot snapshot : result.snapshots()) {
				identifiers(values, snapshot.account());
				for (ProposedSnapshotPosition position : snapshot.positions()) {
					values.addAll(Stream.of(position.isin(), position.wkn(), position.name()).filter(x -> x != null).toList());
				}
			}
			result.fields().forEach((name, value) -> {
				if (value instanceof String text && PERSONAL_FIELD.matcher(name).matches()) {
					values.add(text);
					values.addAll(text.lines().toList());
				}
			});
		}
		Map<String, Integer> found = new HashMap<>();
		for (String value : values) {
			String normalized = value == null ? "" : DocumentSignature.normalize(value);
			if (normalized.length() >= MIN_SIGNATURE_TEXT) {
				found.merge(normalized, Integer.valueOf(1), Integer::sum);
			}
		}
		return found;
	}

	private static void identifiers(List<String> values, AccountRef account) {
		switch (account) {
			case AccountRef.Iban iban -> values.add(iban.iban());
			case AccountRef.Depot depot -> values.add(depot.depot());
			case AccountRef.DepotPosition position -> values.addAll(Stream.of(position.depot(), position.isin(), position.wkn(), position.name()).filter(x -> x != null).toList());
			case null, default -> {
				// Names nothing of the document.
			}
		}
	}

	private static Set<String> words(String text) {
		return Stream.of(text.split("[^\\p{L}]+")).filter(word -> !word.isEmpty()).map(word -> word.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
	}

	/**
	 * Why the signature does not tell the documents of this kind from others.
	 *
	 * @param beginning
	 *        The text of the document signatures are compared with.
	 */
	static List<String> signature(WrittenParser parser, boolean isPdf, String beginning) {
		DocumentSignature signature;
		try {
			signature = DocumentSignature.parse(parser.signature());
		} catch (IllegalArgumentException ex) {
			return List.of("The first block is no signature: " + ex.getMessage());
		}
		if (signature.pdf() != isPdf) {
			return List.of("The first line of the signature must be " + (isPdf ? "pdf" : "text") + ".");
		}
		List<String> problems = new ArrayList<>();
		String text = DocumentSignature.normalize(beginning);
		List<String> missing = signature.required().stream().flatMap(List::stream).filter(part -> !text.contains(part)).toList();
		if (!missing.isEmpty()) {
			problems.add("These texts of the signature are not printed at the beginning of the document: " + String.join(", ", missing) + ".");
		}
		if (signature.required().stream().flatMap(List::stream).anyMatch(part -> part.length() < MIN_SIGNATURE_TEXT)) {
			problems.add("A text of the signature is too short: each has at least " + MIN_SIGNATURE_TEXT + " characters.");
		}
		if (Set.copyOf(signature.required()).size() < MIN_SIGNATURE) {
			problems.add("The signature needs at least " + MIN_SIGNATURE + " different lines below the format.");
		}
		// A table often does not name the bank.
		if (isPdf && parser.signature().lines().skip(1).noneMatch(line -> namesBank(line, parser.documentType()))) {
			problems.add("A line of the signature must name the bank: by the name in TYPE, its web address or its BIC, in each alternative of the line.");
		}
		return problems;
	}

	private static boolean namesBank(String line, String documentType) {
		String bank = letters(documentType.substring(0, documentType.indexOf(':')));
		return !line.isBlank() && Stream.of(line.split("\\|")).map(String::strip).allMatch(text -> !bank.isEmpty() && letters(text).contains(bank)
			|| WEB_ADDRESS.matcher(text).find() || BIC.matcher(text).matches());
	}

	private static String letters(String text) {
		return text.replaceAll("[^\\p{L}\\d]+", "").toLowerCase(Locale.ROOT);
	}

	/** Why the result is no reading of the document. */
	static List<String> incomplete(WrittenParser parser, ParseResult result) {
		List<String> problems = new ArrayList<>();
		if (result.transactions().isEmpty() && result.snapshots().isEmpty()) {
			problems.add("The result has neither transactions nor snapshots: return what the document states.");
		}
		if (result.checks().isEmpty()) {
			problems.add("The result has no checks: compare the totals the document states with their parts.");
		}
		List<String> texts = Source.of(parser.script()).texts();
		for (CheckResult check : result.checks()) {
			if (!check.passed()) {
				problems.add("Failed check '" + check.name() + "': " + check.message());
			} else if (!texts.contains(check.name())) {
				problems.add("The name of the check '" + check.name() + "' must be a fixed text. Values belong to its message.");
			}
		}
		for (ProposedSnapshot snapshot : result.snapshots()) {
			if (!snapshot.positions().isEmpty() && snapshot.totalValue() == null) {
				problems.add("The snapshot has positions but no totalValue: read the total the document states.");
			}
		}
		if (result.kind() == DocumentKind.ACCOUNT_STATEMENT && (result.openingBalance() == null || result.closingBalance() == null)) {
			problems.add("An AccountStatement needs the balance before and after its lines, as snapshots with the role \"opening\" and \"closing\".");
		}
		if (result.kind() == DocumentKind.ACCOUNT_STATEMENT || result.kind() == DocumentKind.ACCOUNT_EXPORT) {
			lines(problems, result);
		}
		problems.addAll(balances(result));
		return problems;
	}

	private static void lines(List<String> problems, ParseResult result) {
		if (!(result.account() instanceof AccountRef.Iban) && !(result.account() instanceof AccountRef.DocumentAccount)) {
			problems.add("The account of a statement is {\"iban\": ...}, or {\"document\": true} if the document prints no IBAN.");
		}
		Set<String> keys = new LinkedHashSet<>();
		for (ProposedTransaction transaction : result.transactions()) {
			for (ProposedPosting posting : transaction.postings()) {
				if (posting.account() instanceof AccountRef.Category) {
					continue;
				}
				if (posting.sourceLineHash() == null || posting.sourceLine() == null || !keys.add(posting.sourceLineHash())) {
					problems.add("Each line of the account needs a sourceLineHash of its own and a sourceLine: use bankKeyRows and bankNumberRows.");
					return;
				}
			}
		}
	}

	/**
	 * Two balances of an account must differ by what is booked between them: a line that was not read shows here, whatever
	 * the script checks.
	 */
	private static List<String> balances(ParseResult result) {
		List<String> problems = new ArrayList<>();
		List<ProposedSnapshot> snapshots = result.snapshots().stream()
			.filter(snapshot -> snapshot.positions().isEmpty() && snapshot.totalValue() != null && snapshot.snapshotDate() != null)
			.sorted(Comparator.comparing(ProposedSnapshot::snapshotDate)).toList();
		for (int n = 1; n < snapshots.size(); n++) {
			ProposedSnapshot before = snapshots.get(n - 1);
			ProposedSnapshot after = snapshots.get(n);
			if (!before.account().equals(after.account())) {
				continue;
			}
			BigDecimal sum = before.totalValue();
			for (ProposedTransaction transaction : result.transactions()) {
				if (transaction.executedAt().isAfter(before.snapshotDate()) && !transaction.executedAt().isAfter(after.snapshotDate())) {
					for (ProposedPosting posting : transaction.postings()) {
						if (posting.account().equals(after.account())) {
							sum = sum.add(posting.amount());
						}
					}
				}
			}
			if (sum.subtract(after.totalValue()).abs().compareTo(new BigDecimal("0.005")) > 0) {
				problems.add("The balance of " + before.snapshotDate() + " and the bookings after that day until "
					+ after.snapshotDate() + " give " + sum.toPlainString() + ", not " + after.totalValue().toPlainString()
					+ ". A snapshot contains all bookings of its day: the opening balance is the one of the day before the"
					+ " period. Or lines are missing.");
			}
		}
		return problems;
	}

}
