/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.ParserDrafter.Problem;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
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

	/** The entries that may be the same in every document of a kind: nothing that is booked depends on them. */
	private static final Set<String> MAY_BE_FIXED = Set.of("bank", "label", "accountName", "priceCurrency", "split");

	/** What the code of a script is made of, as far as it matters where a text or a number of the script goes. */
	private static final Pattern TOKEN = Pattern.compile("\"\"|\\d+(?:\\.\\d+)?|\\$?[A-Za-z_]\\w*|[=!<>]=|->|\\S");

	private static final Set<String> COMPARISON = Set.of("==", "!=", "<", ">", "<=", ">=");

	/** The functions that only look for what they are told or count by it. Their first argument is what they look at. */
	private static final Set<String> SEARCHING = Set.of("stringContains", "stringStartsWith", "stringEndsWith", "regexGroup", "isStringEqual",
		"isStringGreater", "equals", "isEqual", "isGreater", "gt", "ge", "lt", "le", "isFloatEqual", "isFloatGreater", "compare", "containsElement", "containsAll",
		"containsSome", "elementIndex", "elementAt", "subList", "subString", "split");

	/** The functions of the blocks that make a value of all they are given. */
	private static final Set<String> MAKING = Set.of("bankDebitOrCredit", "bankGermanIban");

	/** A part of a pattern that is replaced. */
	private static final Pattern GROUP = Pattern.compile("\\$(?:\\d|\\{\\w+\\})");

	/** What takes a part of a text away. */
	private static final Pattern REPLACED = Pattern.compile("\\b(?:regex|split)\\(\\s*\"\"");

	private static final Pattern SAYS_SOMETHING = Pattern.compile("[\\p{L}\\p{N}+\\-\u2212]");

	private static final Pattern NUMBER = Pattern.compile("(?<![\\w$.])\\d+(?:\\.\\d+)?(?![\\w.])");

	/** An operator or a function that makes a number of others. The index of a line or of a number may be negative. */
	private static final Pattern CALCULATION = Pattern.compile("[*/%+]|(?<![(,:]\\s{0,9})-|-(?!\\s*\\d)|\\b(?:round|sum|abs|min|max|average|reduce|floor|ceil)\\s*\\(");

	/** The names of charsets have digits. */
	private static final Pattern CHARSET = Pattern.compile("(?i)ISO-8859-\\d+|UTF-\\d+|windows-\\d+|cp\\d+");

	/** The fields of a result that name somebody or something of the document rather than its layout. */
	private static final Pattern PERSONAL_FIELD = Pattern.compile("(?i).*(?:holder|owner|customer|client|person|address|inhaber|kunde|recipient|^name).*");

	/** What a posting says that is printed in every document of the kind. */
	private static final Set<String> COMMON_ATTRIBUTES = Set.of("bookingText", "tradingVenue", "originalCurrency");

	/** The words of the structure of a result: a text of the document may be one of them, too. */
	private static final Set<String> VOCABULARY = Stream.of(ProposedPosting.BANK_ATTRIBUTES.keySet().stream(), FormReader.names().stream(),
		Stream.of("kind", "bank", "account", "iban", "depot", "category", "label", "document", "subject", "date", "period", "from", "to", "stated",
			"fields", "transactions", "snapshots", "checks", "executedAt", "description", "postings", "incomplete", "amount", "value", "sourceLine",
			"sourceLineHash", "instrument", "isin", "wkn", "name", "snapshotDate", "totalValue", "positions", "role", "opening", "closing", "quantity",
			"price", "costValue", "rows", "rowKey", "rowNumber", "total", "security", "text")).flatMap(names -> names).collect(Collectors.toUnmodifiableSet());

	private static final Pattern WEB_ADDRESS = Pattern.compile("(?i)(?:www\\.)?[\\p{L}\\d-]{3,}\\.(?:de|com|net|org|eu|at|ch|bank|info|fr|nl|be|es|it|lu|uk)");

	/** A word that is part of the name of a bank. */
	private static final Pattern BANK = Pattern.compile("(?i)bank|banque|banc[ao]|kasse|broker");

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
	 *        The script without its comments: nothing checks what they say. A line that begins with # is one, too.
	 * @param code
	 *        The same with all its texts empty.
	 * @param texts
	 *        Its texts.
	 */
	record Source(String text, String code, List<String> texts) {

		/** The script without any blank outside of its texts. */
		String compact() {
			StringBuilder result = new StringBuilder();
			int text = 0;
			for (int n = 0; n < code.length(); n++) {
				char c = code.charAt(n);
				if (c == '"') {
					result.append('"').append(texts.get(text++)).append('"');
					n++;
				} else if (!Character.isWhitespace(c)) {
					result.append(c);
				}
			}
			return result.toString();
		}

		static Source of(String script) {
			StringBuilder text = new StringBuilder();
			StringBuilder code = new StringBuilder();
			List<String> texts = new ArrayList<>();
			int n = 0;
			while (n < script.length()) {
				char c = script.charAt(n);
				if (script.startsWith("//", n) || c == '#' && script.substring(script.lastIndexOf('\n', n) + 1, n).isBlank()) {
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

	/** Why the script is not accepted, whatever it reads from a document. */
	static List<Problem> ofScript(WrittenParser parser) {
		List<Problem> result = new ArrayList<>(fixed(parser));
		constructed(parser).forEach((name, message) -> result.add(new Problem(name + " " + message, I18NConstants.ROUND_NOT_READ__ENTRY.fill(name))));
		return result;
	}

	/**
	 * The entries that are not read as they are printed, with what is wrong: the checks compare what a bank prints, and say nothing about a
	 * value that was made to fit. Only what is certain from the script alone is found here.
	 */
	static Map<String, String> constructed(WrittenParser parser) {
		Map<String, String> result = new LinkedHashMap<>();
		if (parser.kind() == null) {
			// It makes a whole result, and has to calculate.
			return result;
		}
		FormScript script = FormScript.of(parser.script());
		Map<String, String> expressions = script.expressions();
		expressions.forEach((name, expression) -> {
			String calculation = CALCULATION.matcher(Source.of(expression).code()).results().map(found -> found.group().strip().replace("(", "")).distinct().collect(Collectors.joining(" "));
			if (!calculation.isEmpty()) {
				result.put(name, "is calculated (" + calculation + "). Give it as it is printed, the application calculates and compares. If it is not printed, leave out the entry");
			} else if (FormScript.isNumber(name) && !script.isOfDocument(name)) {
				result.put(name, "is a number of the script. Read it from the document. If it is not printed, leave out the entry");
			} else if (!MAY_BE_FIXED.contains(name)) {
				// A list and the charges have names of their own, but no numbers.
				boolean isNamed = FormReader.LISTS.contains(name) || name.equals(FormReader.PARTS) || name.equals(FormReader.CHARGES) || !FormReader.names().contains(name.substring(name.indexOf('.') + 1));
				String fixed = fixedValue(Source.of(script.resolved(name)), isNamed);
				if (fixed != null) {
					result.put(name, "may be " + fixed + ", which is a value of the script and would be the same for the next document. Read it from the document. If it is not printed, leave out the entry"
						+ (name.equals(FormReader.MOVEMENT) ? ". Whether units come may be a comparison: $doc.bankTextBeside(\"...\") == \"...\"" : ""));
				} else if (FormScript.isNumber(name) && isWithoutSign(Source.of(script.resolved(name)))) {
					result.put(name, "loses the sign the document prints. Give the text as it is printed, the application reads it");
				}
			}
		});
		String positions = script.normalized(FormReader.POSITIONS);
		if (!positions.isEmpty() && script.normalized(FormReader.TOTAL).contains(positions)) {
			result.putIfAbsent(FormReader.TOTAL, "is taken from the positions, and is to be compared with them. Read the total the document prints");
		}
		String gross = script.normalized(FormReader.GROSS);
		if (!gross.isEmpty() && gross.equals(script.normalized(FormReader.NET)) && !expressions.containsKey(FormReader.CHARGES)) {
			result.putIfAbsent(FormReader.GROSS, "and net have the same expression, so that nobody sees a charge that is not read. Add charges with what this bank calls its fees and taxes, or find each amount by its own label");
		}
		return result;
	}

	/**
	 * An open bracket.
	 *
	 * @param function
	 *        The function whose arguments are in it, <code>null</code> if there is none.
	 * @param isMethod
	 *        Whether the function is called on something, which is its first argument then.
	 */
	private record Bracket(String open, String function, boolean isMethod, boolean isIndex) {
		// Pure data.
	}

	/**
	 * A text or a number of the script that may become the value of the entry, <code>null</code> if there is none. What is compared with
	 * something, or tells a function what to look for, is none.
	 *
	 * @param isNamed
	 *        Whether texts without digits are names and no values.
	 */
	private static String fixedValue(Source source, boolean isNamed) {
		List<String> tokens = TOKEN.matcher(source.code()).results().map(MatchResult::group).toList();
		Deque<Bracket> brackets = new ArrayDeque<>();
		Deque<Integer> arguments = new ArrayDeque<>();
		int text = 0;
		for (int n = 0; n < tokens.size(); n++) {
			String token = tokens.get(n);
			String before = n == 0 ? "" : tokens.get(n - 1);
			String next = n + 1 == tokens.size() ? "" : tokens.get(n + 1);
			if ("([{".contains(token)) {
				boolean isCall = token.equals("(") && before.matches("[A-Za-z_]\\w*");
				brackets.push(new Bracket(token, isCall ? before : null, isCall && n > 1 && tokens.get(n - 2).equals("."), token.equals("[") && before.matches("[\\w$]+|[\\])]|\"\"")));
				arguments.push(Integer.valueOf(0));
				continue;
			}
			if (")]}".contains(token)) {
				if (!brackets.isEmpty()) {
					brackets.pop();
					arguments.pop();
				}
				continue;
			}
			if (token.equals(",") && !arguments.isEmpty()) {
				arguments.push(Integer.valueOf(arguments.pop().intValue() + 1));
				continue;
			}
			boolean isText = token.equals("\"\"");
			if (!isText && !Character.isDigit(token.charAt(0)) && !token.equals("true") && !token.equals("false")) {
				continue;
			}
			String value = isText ? source.texts().get(text++) : token;
			boolean isSaying = isText ? SAYS_SOMETHING.matcher(GROUP.matcher(value).replaceAll("")).find() && (!isNamed || value.chars().anyMatch(Character::isDigit))
				: !isNamed || Character.isDigit(token.charAt(0));
			boolean isKey = next.equals(":") && Set.of("{", ",", ";").contains(before);
			if (isSaying && !isKey && !COMPARISON.contains(before) && !COMPARISON.contains(next) && !isSearched(brackets, arguments, tokens, n)) {
				return isText ? "\"" + value + "\"" : value;
			}
		}
		return null;
	}

	/** Whether a text or a number only tells a function or an index what to look for. */
	private static boolean isSearched(Deque<Bracket> brackets, Deque<Integer> arguments, List<String> tokens, int index) {
		Iterator<Integer> argument = arguments.iterator();
		int depth = 0;
		for (Bracket bracket : brackets) {
			int position = argument.next().intValue() + (bracket.isMethod() ? 1 : 0);
			depth++;
			if (bracket.isIndex()) {
				return true;
			}
			if (bracket.open().equals("[") && isLookedUp(tokens, index, depth)) {
				return true;
			}
			String function = bracket.function();
			if (function != null) {
				return function.equals("regex") || position > 0 && !MAKING.contains(function) && (function.startsWith("bank") || SEARCHING.contains(function));
			}
		}
		return false;
	}

	/** Whether the list that ends with the given closing bracket is only asked whether it has something. */
	private static boolean isLookedUp(List<String> tokens, int index, int depth) {
		int open = depth;
		for (int n = index; n < tokens.size(); n++) {
			open += "([{".contains(tokens.get(n)) ? 1 : ")]}".contains(tokens.get(n)) ? -1 : 0;
			if (open == 0) {
				return n + 2 < tokens.size() && tokens.get(n + 1).equals(".") && tokens.get(n + 2).startsWith("contains");
			}
		}
		return false;
	}

	/** Whether the expression may take the sign away from a number. */
	private static boolean isWithoutSign(Source source) {
		Matcher replaced = REPLACED.matcher(source.code());
		while (replaced.find()) {
			if (replaced.group().startsWith("regex") && !source.code().contains("regexReplace(")) {
				// It is only searched.
				continue;
			}
			int text = (int) source.code().substring(0, replaced.end()).chars().filter(c -> c == '"').count() / 2;
			try {
				if (Pattern.compile(source.texts().get(text - 1)).matcher("-1,00 1,00-").results().anyMatch(found -> found.group().contains("-"))) {
					return true;
				}
			} catch (PatternSyntaxException ex) {
				// The function will say so.
				return false;
			}
		}
		return false;
	}

	/** Why the script would fail for the next document, whatever it reads from this one. */
	private static List<Problem> fixed(WrittenParser parser) {
		String code = Source.of(parser.script()).code();
		List<String> found = Stream.of(FIXED_EDGE, FIXED_COLUMN, FIXED_PLACE).flatMap(pattern -> pattern.matcher(code).results()).map(MatchResult::group).distinct().toList();
		return found.isEmpty() ? List.of()
			: List.of(new Problem("The script has a fixed position in points: " + String.join(" and ", found) + ". The next document prints it elsewhere: find the value by its label.",
				I18NConstants.ROUND_FIXED_POSITIONS));
	}

	/** What is said about values of a document in the parser, <code>null</code> if there are none. */
	static Problem ofValues(Collection<String> values) {
		if (values.isEmpty()) {
			return null;
		}
		// An IBAN is found by its parts, too.
		String found = values.stream().filter(value -> values.stream().noneMatch(other -> !other.equals(value) && other.contains(value))).map(value -> "'" + value + "'").collect(Collectors.joining(", "));
		return new Problem("The answer contains values of a document: " + found
			+ ". Read them from the document, and find them by a label the bank prints in every document of this kind.", I18NConstants.ROUND_VALUES__VALUES.fill(ParserDrafter.inLine(found)), I18NConstants.ROUND_VALUES_OF_OTHERS);
	}

	/**
	 * The values of a document that are in the parser.
	 *
	 * @param result
	 *        What it reads from the document, <code>null</code> if it does not read it yet.
	 * @param names
	 *        Names of persons that must not be in the parser.
	 * @param headers
	 *        What was found as a header of a table and so is no value, though a payment may have the same word.
	 */
	static Set<String> values(WrittenParser parser, DocumentText document, ParseResult result, Collection<String> names, Collection<String> headers) {
		Source script = Source.of(parser.script());
		List<String> texts = new ArrayList<>(script.texts());
		texts.addAll(List.of(parser.documentType().split(":")));
		parser.signature().lines().skip(1).flatMap(line -> Stream.of(line.split("\\|"))).map(String::strip).forEach(texts::add);

		String text = WrittenParser.text(document);
		String normalized = DocumentSignature.normalize(text);
		Set<String> words = words(text);
		Map<String, Content> contents = contents(result);
		// One header alone may be any text.
		Set<String> labels = headers.size() < 2 ? Set.of() : headers.stream().map(DocumentSignature::normalize).collect(Collectors.toSet());
		Set<String> values = new LinkedHashSet<>();
		// A bank may have the name of a person. Only together with a word for a bank, it is not the person.
		List<String> banks = parser.signature().lines().skip(1).flatMap(line -> Stream.of(line.split("\\|"))).map(String::strip)
			.filter(line -> BANK.matcher(line).find() && normalized.contains(DocumentSignature.normalize(line))).toList();
		Set<String> ofBank = banks.stream().flatMap(bank -> words(bank).stream()).collect(Collectors.toSet());
		for (String literal : texts) {
			numbers(values, literal, normalized);
			if (!VOCABULARY.contains(literal) && !labels.contains(DocumentSignature.normalize(literal)) && !isInnerLabel(DocumentSignature.normalize(literal), normalized)
				&& isContent(DocumentSignature.normalize(literal), normalized, contents)) {
				values.add(literal);
			}
			Set<String> literalWords = words(literal);
			Set<String> found = names.stream().flatMap(name -> words(name).stream()).filter(word -> word.length() >= MIN_SIGNATURE_TEXT)
				.filter(word -> literalWords.contains(word) && words.contains(word)).collect(Collectors.toSet());
			if (!found.isEmpty() && !(ofBank.containsAll(found) && banks.stream().anyMatch(bank -> letters(bank).contains(letters(literal)) || letters(literal).contains(letters(bank))))) {
				values.add(literal);
			}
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
		return values;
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

	/** Whether the text is a label within a longer text, e.g. <code>EREF:</code> or <code>EREF+</code> within the purpose of a payment. */
	private static boolean isInnerLabel(String literal, String document) {
		return literal.length() > 1 && (literal.endsWith(":") || literal.endsWith("+") || document.contains(literal + ":") || document.contains(literal + "+"));
	}

	/** Whether the text is printed only within the values the script has read: then it is no label. */
	private static boolean isContent(String literal, String document, Map<String, Content> contents) {
		if (literal.length() < 3) {
			return false;
		}
		int printed = count(document, literal);
		if (printed == 0) {
			return false;
		}
		int read = 0;
		for (Map.Entry<String, Content> value : contents.entrySet()) {
			String content = value.getKey();
			if (content.contains(literal)) {
				read += count(content, literal) * Math.min(value.getValue().whole(), Math.max(1, count(document, content)));
			} else if (literal.contains(content) && count(document, content) <= value.getValue().whole() + value.getValue().inner()) {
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

	/**
	 * How often a value was read.
	 *
	 * @param whole
	 *        As a value of its own.
	 * @param inner
	 *        As a part of another value of the same line, e.g. the name within the purpose. It is printed only once.
	 */
	private record Content(int whole, int inner) {

		Content and(Content other) {
			return new Content(whole + other.whole, inner + other.inner);
		}
	}

	/** What the script has read of this one document, prepared by {@link DocumentSignature#normalize(String)}, with the number of times. */
	private static Map<String, Content> contents(ParseResult result) {
		Map<String, Content> found = new HashMap<>();
		List<String> values = new ArrayList<>();
		if (result != null) {
			values.add(result.subject());
			identifiers(values, result.account());
			for (ProposedTransaction transaction : result.transactions()) {
				for (ProposedPosting posting : transaction.postings()) {
					identifiers(values, posting.account());
					List<String> ofLine = posting.bankAttributes().entrySet().stream().filter(entry -> entry.getValue() instanceof String && !COMMON_ATTRIBUTES.contains(entry.getKey()))
						.map(entry -> (String) entry.getValue()).flatMap(text -> text.lines().count() > 1 ? Stream.concat(Stream.of(text), text.lines()) : Stream.of(text))
						.map(DocumentSignature::normalize).distinct().toList();
					ofLine.forEach(text -> add(found, text, ofLine.stream().noneMatch(other -> !other.equals(text) && other.contains(text))));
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
			for (String list : FormReader.LISTS) {
				if (result.fields().get(list) instanceof List<?> rows) {
					rows.forEach(row -> unread(values, list, (Map<?, ?>) row));
				}
			}
			result.fields().forEach((name, value) -> {
				if (value instanceof String text && PERSONAL_FIELD.matcher(name).matches()) {
					values.add(text);
					values.addAll(text.lines().toList());
				}
			});
		}
		values.stream().filter(Objects::nonNull).forEach(value -> add(found, DocumentSignature.normalize(value), true));
		return found;
	}

	private static void add(Map<String, Content> found, String value, boolean isWhole) {
		if (value.length() >= MIN_SIGNATURE_TEXT) {
			found.merge(value, isWhole ? new Content(1, 0) : new Content(0, 1), Content::and);
		}
	}

	/** Adds what is known of a line or a position nothing was made of, since it is not complete. */
	private static void unread(List<String> values, String list, Map<?, ?> row) {
		if (FormReader.mandatoryOf(list).stream().anyMatch(name -> row.get(name) == null)) {
			row.forEach((name, value) -> {
				if (value instanceof String text && !COMMON_ATTRIBUTES.contains(name)) {
					values.add(text);
				}
			});
		}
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
	static List<Problem> signature(WrittenParser parser, boolean isPdf, String beginning) {
		DocumentSignature signature;
		try {
			signature = DocumentSignature.parse(parser.signature());
		} catch (IllegalArgumentException ex) {
			return List.of(new Problem("The first block is no signature: " + ex.getMessage(), I18NConstants.ROUND_NO_SIGNATURE));
		}
		if (signature.pdf() != isPdf) {
			return List.of(new Problem("The first line of the signature must be " + (isPdf ? "pdf" : "text") + ".", I18NConstants.ROUND_NO_SIGNATURE));
		}
		List<Problem> problems = new ArrayList<>();
		String text = DocumentSignature.normalize(beginning);
		// An alternative is for other documents.
		List<String> missing = parser.signature().lines().skip(1).map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#"))
			.filter(line -> Stream.of(line.split("\\|")).map(DocumentSignature::normalize).noneMatch(part -> !part.isEmpty() && text.contains(part))).toList();
		if (!missing.isEmpty()) {
			problems.add(new Problem("These texts of the signature are not printed at the beginning of the document: " + String.join(", ", missing) + ".",
				I18NConstants.ROUND_NOT_PRINTED__TEXTS.fill(ParserDrafter.inLine(missing.stream().map(line -> "'" + line + "'").collect(Collectors.joining(", "))))));
		}
		if (signature.required().stream().flatMap(List::stream).anyMatch(part -> part.length() < MIN_SIGNATURE_TEXT)) {
			problems.add(new Problem("A text of the signature is too short: each has at least " + MIN_SIGNATURE_TEXT + " characters.", I18NConstants.ROUND_WEAK_SIGNATURE));
		}
		if (Set.copyOf(signature.required()).size() < MIN_SIGNATURE) {
			problems.add(new Problem("The signature needs at least " + MIN_SIGNATURE + " different lines below the format.", I18NConstants.ROUND_WEAK_SIGNATURE));
		}
		// A table often does not name the bank.
		if (isPdf && parser.signature().lines().skip(1).noneMatch(line -> namesBank(line, parser.documentType()))) {
			problems.add(new Problem("A line of the signature must name the bank: by the name in TYPE, its web address or its BIC, in each alternative of the line.",
				I18NConstants.ROUND_NO_BANK));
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

	/**
	 * Why the result is no reading of the document. This is for a parser that returns a whole result ({@link WrittenParser#kind()}): of
	 * a form, the application makes all that is asked for here.
	 */
	static List<Problem> incomplete(WrittenParser parser, ParseResult result) {
		return incompleteProblems(parser, result).stream().map(message -> new Problem(message, I18NConstants.ROUND_INCOMPLETE)).toList();
	}

	private static List<String> incompleteProblems(WrittenParser parser, ParseResult result) {
		List<String> problems = new ArrayList<>();
		if (result.transactions().isEmpty() && result.snapshots().isEmpty()) {
			problems.add("The result has neither transactions nor snapshots: return what the document states.");
		}
		if (result.checks().isEmpty()) {
			problems.add("The result has no checks: compare the totals the document states with their parts.");
		}
		List<String> texts = Source.of(parser.script()).texts();
		for (CheckResult check : result.checks()) {
			if (check.passed() && !texts.contains(check.name())) {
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
