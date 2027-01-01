/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.top_logic.model.search.expr.query.QueryExecutor;

import de.haumacher.scriniarius.bank.parser.FormReading.Entry;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Line;
import de.haumacher.scriniarius.bank.parser.PrintedTexts.Column;
import de.haumacher.scriniarius.bank.parser.PrintedTexts.OfTable;
import de.haumacher.scriniarius.bank.parser.ScriptReview.Source;
import de.haumacher.scriniarius.bank.parser.ValueParsers.Printed;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.FormReader.Form;

/**
 * The script of a written parser: one TL-Script expression for each entry of a form.
 *
 * <pre>
 * day: $doc.bankTextBeside("Zahltag")
 * lines: $doc.bankRows(["Buchung", "Text", "Betrag"])
 * lines.day: $row["Buchung"]
 * </pre>
 *
 * <p>
 * Each entry is compiled and evaluated by itself, and in a list for each row by itself: one that fails says so and leaves the others
 * alone. <code>$doc</code> is the document, <code>$row</code> the row of a list. A name that is no entry of the form is a value for others,
 * which refer to it by <code>$name</code>; entries can be referred to, too.
 * </p>
 *
 * <p>
 * If a document has several settlements, <code>parts</code> gives the part of each, and the entries that refer to <code>$part</code> are
 * evaluated for each of them. The others are the same for all. The row of a list may be such a part, too.
 * </p>
 *
 * <p>
 * An expression gives the text as it is printed. What the entry is decides how the text is read: as a day, an amount, an IBAN. So nobody
 * who writes a script has to say that, or in which year a line without one was booked.
 * </p>
 */
final class FormScript {

	private static final String DOC = "doc";

	private static final String ROW = "row";

	/** What an expression calls a row that is a part of the document. */
	private static final String PART = "part";

	/** The beginning of a definition. */
	private static final Pattern DEFINITION = Pattern.compile("([\"']?)([A-Za-z_]\\w*(?:\\.[A-Za-z_]\\w*)?)\\1[ \\t]*[:=](?![=>])[ \\t]*(.*)");

	private static final Pattern REFERENCE = Pattern.compile("\\$(\\w+)");

	private static final Pattern REFERENCE_OR_TEXT = Pattern.compile("\\$(\\w+)|\"(?:[^\"\\\\]|\\\\.)*\"");

	/** A name an expression defines itself: a parameter or a variable of a block. */
	private static final Pattern LOCAL = Pattern.compile("(\\w+)\\s*(?:->|=(?![=>]))");

	/** An entry of a row that is named by a text. */
	private static final Pattern OF_ROW = Pattern.compile("\\$row\\s*\\[\\s*\"([^\"\\\\]*)\"\\s*\\]");

	private static final Pattern TIME = Pattern.compile("(?<![\\d:.])(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?![\\d:])");

	/** An IBAN of which the bank prints only some digits. */
	private static final Pattern MASKED_IBAN = Pattern.compile("(?<![A-Za-z0-9])[A-Z]{2}[ ]?(?=[^,;()]*[xX*\u2022])[0-9xX*\u2022]{2}(?:[ ]?[0-9xX*\u2022]){10,30}(?![A-Za-z0-9])");

	/** The labels by which an expression finds something in the document. */
	private static final Pattern LABELS = Pattern.compile("\\$\\w+\\s*\\.\\s*bank(TextBeside|TextBelow|LineAmount)\\(\\s*(\\[[^\\]]*\\]|\"[^\"]*\")");

	/** What is left of the numbers of a security if its ISIN is taken away. */
	private static final Pattern NUMBERS_OF_NAME = Pattern.compile("\\([A-Z0-9]{6}\\)|\\b(?:ISIN|WKN)\\b:?");

	private static final Pattern TEXT = Pattern.compile("\"([^\"]*)\"");

	private static final Pattern POSITION = Pattern.compile("at line (\\d+), column (\\d+)");

	private static final Pattern DEPOT = Pattern.compile("\\p{L}{0,4}\\d+(?:[ /-]?\\d+)*");

	/** The entries that are amounts in EUR. */
	private static final Set<String> IN_EUR = Set.of("gross", "net", "openingBalance", "closingBalance", "total", "amount", "balance", "value", "cost");

	/** Those of them an account has. What is booked there has cents and nothing smaller. */
	private static final Set<String> OF_ACCOUNT = Set.of("openingBalance", "closingBalance", "amount", "balance");

	private static final Set<String> NUMBERS = Set.of("quantity", "price", "originalAmount", "exchangeRate", FormReader.REINVESTED, "reinvestedPrice");

	/** Further entries a text has something to be read for. */
	private static final Set<String> IDENTIFIERS = Set.of("iban", "isin", "wkn", "portfolio", "executionTime", FormReader.ABOUT);

	private static final Set<String> DAYS = Set.of("day", "paymentDay", "from", "to", "openingDay", "valueDay");

	private static final int MAX_QUOTED = 80;

	/** How many amounts a message names. */
	private static final int MAX_OTHERS = 4;

	/** Of how many amounts all sums are compared with a further one. */
	private static final int MAX_CHARGES = 5;

	/** The marks of an amount in favour of the customer. */
	private static final Set<String> CREDIT = Set.of("+", "H", "Haben");

	/**
	 * A name with its expression.
	 *
	 * @param firstLine
	 *        The index of the line of the script it begins with.
	 * @param endLine
	 *        The index of the line behind its last one.
	 */
	private record Definition(String name, String expression, int firstLine, int endLine) {
		// Pure data.
	}

	/**
	 * What an expression gives, before it is read as what the entry is.
	 *
	 * @param places
	 *        The lines it was found on. Empty if nothing was searched.
	 */
	private record Raw(Object value, String problem, boolean isMissing, Set<Line> places) {

		static Raw of(Object value, Set<Line> places) {
			return new Raw(value, null, value == null, places);
		}

		static Raw failed(String problem) {
			return failed(problem, false);
		}

		static Raw failed(String problem, boolean isMissing) {
			return new Raw(null, problem, isMissing, Set.of());
		}
	}

	private final List<String> _lines;

	private final Map<String, Definition> _definitions = new LinkedHashMap<>();

	private final List<String> _mistakes = new ArrayList<>();

	/** The compiled expressions, or the text why one cannot be. */
	private final Map<String, Object> _compiled = new HashMap<>();

	private FormScript(List<String> lines) {
		_lines = lines;
	}

	/** Takes a script apart. What is no definition is a {@link FormReading#mistakes() mistake} and no failure. */
	static FormScript of(String script) {
		FormScript result = new FormScript(Source.of(script).text().lines().toList());
		result.parse();
		return result;
	}

	/**
	 * Reads what somebody has written down for the entries of a form as the document prints it, as if a script had found it there.
	 *
	 * @param form
	 *        The texts by the names of the entries; <code>charges</code>, <code>lines</code> and <code>positions</code> are lists with a dictionary for each, and so is
	 *        <code>parts</code>, with the entries of each settlement.
	 */
	static FormReading filled(DocumentText document, DocumentKind kind, Map<String, Object> form) {
		return new FormScript(List.of()).new Evaluation(document, kind).read(form);
	}

	/** The script without some entries, and without the values only these have used. */
	String without(Collection<String> names, DocumentKind kind) {
		Set<String> removed = new HashSet<>(names);
		boolean isChanged = true;
		while (isChanged) {
			Set<String> used = _definitions.values().stream().filter(definition -> !removed.contains(definition.name())).flatMap(definition -> references(definition.expression()).stream())
				.collect(Collectors.toSet());
			isChanged = removed.addAll(_definitions.keySet().stream().filter(name -> !used.contains(name) && name.indexOf('.') < 0 && !Form.of(kind).entries().contains(name)).toList());
		}
		List<Definition> left = removed.stream().map(_definitions::get).filter(Objects::nonNull).toList();
		return IntStream.range(0, _lines.size()).filter(line -> left.stream().noneMatch(definition -> definition.firstLine() <= line && line < definition.endLine()))
			.mapToObj(_lines::get).collect(Collectors.joining("\n"));
	}

	/** The script with the expressions of another one in place of its own, and with the entries it does not have at its end. Comments are lost. */
	String with(FormScript changes) {
		List<String> lines = new ArrayList<>(_lines);
		changes._definitions.keySet().stream().map(_definitions::get).filter(Objects::nonNull).sorted(Comparator.comparing(Definition::firstLine).reversed()).forEach(definition -> {
			List<String> place = lines.subList(definition.firstLine(), definition.endLine());
			String line = indentation(place.get(0)) + text(changes._definitions.get(definition.name()));
			place.clear();
			place.add(line);
		});
		String indentation = _definitions.values().stream().findFirst().map(first -> indentation(_lines.get(first.firstLine()))).orElse("");
		changes._definitions.values().stream().filter(definition -> !_definitions.containsKey(definition.name())).forEach(definition -> lines.add(indentation + text(definition)));
		return String.join("\n", lines);
	}

	private static String text(Definition definition) {
		return definition.name() + ": " + definition.expression();
	}

	private static String indentation(String line) {
		return line.substring(0, line.length() - line.stripLeading().length());
	}

	/** What is wrong with the text, so that it cannot be taken apart. */
	List<String> mistakes() {
		return List.copyOf(_mistakes);
	}

	/** The names of the values that other entries use. */
	Set<String> used() {
		return _definitions.values().stream().flatMap(definition -> references(definition.expression()).stream()).collect(Collectors.toSet());
	}

	/**
	 * Values the entry may have, far from each other, with which can be found out whether anything depends on it. Identifiers are valid
	 * ones: the IBAN is the example of the standard, and the ISIN belongs to no country.
	 */
	static List<Object> samples(String name) {
		String entry = name.substring(name.indexOf('.') + 1);
		if (DAYS.contains(entry)) {
			return List.of(LocalDate.of(1900, 1, 1), LocalDate.of(2999, 12, 31));
		}
		if (IN_EUR.contains(entry) || NUMBERS.contains(entry)) {
			return List.of(new BigDecimal("0.01"), new BigDecimal("99999999.99"));
		}
		return switch (entry) {
			case "exportedAt", "executionTime" -> List.of(LocalDate.of(1900, 1, 1).atStartOfDay(), LocalDate.of(2999, 12, 31).atStartOfDay());
			case FormReader.CHARGES -> List.of(List.of(Map.of("kind", "fee", "label", "x", "amount", BigDecimal.ONE, "received", Boolean.FALSE)));
			case "split" -> List.of(Boolean.TRUE, Boolean.FALSE);
			case FormReader.MOVEMENT -> List.of("in", "out");
			case "iban" -> List.of("GB82WEST12345698765432");
			case "isin", FormReader.ABOUT -> List.of("XX000TEST010");
			case "priceCurrency", FormReader.ORIGINAL_CURRENCY -> List.of("EUR", "USD", "%");
			default -> List.of("123456");
		};
	}

	/** The expression of each entry, by its name. */
	Map<String, String> expressions() {
		Map<String, String> result = new LinkedHashMap<>();
		_definitions.forEach((name, definition) -> result.put(name, definition.expression()));
		return result;
	}

	/**
	 * The expression of an entry with those of all names it uses, without blanks and brackets that say nothing, so that two that read the
	 * same are the same. Empty if there is none.
	 */
	String normalized(String name) {
		return Source.of(resolved(name)).compact().replaceAll("\\[(\"[^\"]*\")\\]", "$1");
	}

	/** The expression of an entry with those of all names it uses in their place, empty if there is none. */
	String resolved(String name) {
		return resolved(name, Set.of());
	}

	private String resolved(String name, Set<String> open) {
		Definition definition = _definitions.get(name);
		if (definition == null || open.contains(name)) {
			return "";
		}
		Set<String> inner = new HashSet<>(open);
		inner.add(name);
		// The names in a text are none.
		return REFERENCE_OR_TEXT.matcher(definition.expression()).replaceAll(found -> Matcher.quoteReplacement(
			found.group(1) == null || !_definitions.containsKey(found.group(1)) ? found.group() : resolved(found.group(1), inner)));
	}

	/** Whether the expression takes anything from the document, by itself or by the names it uses. */
	boolean isOfDocument(String name) {
		return references(resolved(name)).stream().anyMatch(reference -> reference.equals(DOC) || isRow(reference));
	}

	/** Whether the entry is an amount or another number. */
	static boolean isNumber(String name) {
		String entry = name.substring(name.indexOf('.') + 1);
		return IN_EUR.contains(entry) || NUMBERS.contains(entry);
	}

	// The definitions

	private void parse() {
		Set<String> names = FormReader.names();
		int base = -1;
		String list = null;
		String name = null;
		StringBuilder expression = new StringBuilder();
		int begin = 0;
		for (int n = 0; n < _lines.size(); n++) {
			String line = _lines.get(n);
			String text = line.strip();
			if (text.isEmpty() || text.startsWith("#")) {
				continue;
			}
			int indent = line.length() - line.stripLeading().length();
			Matcher matcher = DEFINITION.matcher(text);
			boolean isDefinition = matcher.matches();
			if (isDefinition) {
				String found = matcher.group(2);
				boolean isOutside = depth(expression.toString()) <= 0;
				boolean isEntry = matcher.group(1).isEmpty() && names.contains(found.substring(found.indexOf('.') + 1));
				boolean isInner = base >= 0 && indent > base;
				// An entry begins a new definition also if the one before it is not closed, so that one error does not hide the others.
				isDefinition = isOutside && (!isInner || list != null && isEntry) || !isInner && isEntry;
				if (isDefinition) {
					define(name, expression, begin, n);
					begin = n;
					base = base < 0 ? indent : base;
					// The entries of a list may be written below it.
					name = isInner && found.indexOf('.') < 0 ? list + "." + found : found;
					list = isInner ? list : FormReader.LISTS.contains(found) ? found : null;
					expression.append(matcher.group(3));
				}
			}
			if (!isDefinition) {
				if (name == null) {
					_mistakes.add("The script begins with '" + quoted(text) + "': write one line for each entry, its name, a colon and an expression, e.g. day: $doc.bankTextBeside(\"Date\")");
					return;
				}
				expression.append('\n').append(text);
			}
		}
		define(name, expression, begin, _lines.size());
		if (_definitions.isEmpty() && _mistakes.isEmpty()) {
			_mistakes.add("The script has no entries.");
		}
	}

	private void define(String name, StringBuilder expression, int firstLine, int endLine) {
		if (name != null) {
			String text = expression.toString().strip().replaceFirst("[,;]+$", "");
			// The entries of a part have no name before theirs, but it is clear what is meant.
			String entry = name.startsWith(FormReader.PARTS + ".") ? name.substring(FormReader.PARTS.length() + 1) : name;
			if (_definitions.putIfAbsent(entry, new Definition(entry, text, firstLine, endLine)) != null) {
				_mistakes.add("'" + entry + "' is defined twice.");
			}
		}
		expression.setLength(0);
	}

	/** How many brackets are open at the end. */
	private static int depth(String expression) {
		int result = 0;
		for (char c : Source.of(expression).code().toCharArray()) {
			result += "([{".indexOf(c) >= 0 ? 1 : ")]}".indexOf(c) >= 0 ? -1 : 0;
		}
		return result;
	}

	/** The names of the values the expression takes from outside. */
	private static Set<String> references(String expression) {
		String code = Source.of(expression).code();
		Set<String> locals = new LinkedHashSet<>();
		LOCAL.matcher(code).results().forEach(local -> locals.add(local.group(1)));
		Set<String> result = new LinkedHashSet<>();
		REFERENCE.matcher(code).results().map(reference -> reference.group(1)).filter(name -> !locals.contains(name)).forEach(result::add);
		return result;
	}

	private boolean usesRow(String name, Set<String> seen) {
		Definition definition = _definitions.get(name);
		return definition != null && seen.add(name)
			&& references(definition.expression()).stream().anyMatch(reference -> isRow(reference) || usesRow(reference, seen));
	}

	private static boolean isRow(String reference) {
		return reference.equals(ROW) || reference.equals(PART);
	}

	/** The labels by which the entry is found, with the function for each. */
	private Map<String, List<String>> labels(String name, Set<String> seen) {
		Map<String, List<String>> result = new LinkedHashMap<>();
		Definition definition = _definitions.get(name);
		if (definition != null && seen.add(name)) {
			LABELS.matcher(definition.expression()).results().forEach(call -> TEXT.matcher(call.group(2)).results()
				.forEach(text -> result.computeIfAbsent(call.group(1), key -> new ArrayList<>()).add(text.group(1))));
			references(definition.expression()).forEach(reference -> labels(reference, seen).forEach((function, texts) -> result.merge(function, texts,
				(first, second) -> Stream.concat(first.stream(), second.stream()).toList())));
		}
		return result;
	}

	/** The expression as a function of what it refers to. */
	private synchronized Object compiled(Definition definition, Set<String> references) {
		return _compiled.computeIfAbsent(definition.name(), name -> {
			if (definition.expression().isEmpty()) {
				return "there is no expression";
			}
			int depth = depth(definition.expression());
			if (depth != 0) {
				return "wrong expression: a bracket is " + (depth > 0 ? "not closed" : "closed that was not opened") + " in " + quoted(definition.expression());
			}
			try {
				return DocumentParser.compile(references.stream().map(reference -> reference + " -> ").collect(Collectors.joining()) + "\n" + definition.expression());
			} catch (IllegalArgumentException | StackOverflowError ex) {
				return "wrong expression: " + explain(String.valueOf(ex.getMessage()), definition.expression());
			}
		});
	}

	/** The message without what the grammar expects, with the place it is about. */
	private static String explain(String message, String expression) {
		Matcher position = POSITION.matcher(message);
		if (!position.find()) {
			return message;
		}
		// The first line has the parameters.
		int line = Integer.parseInt(position.group(1)) - 2;
		int column = Integer.parseInt(position.group(2)) - 1;
		List<String> lines = expression.lines().toList();
		String place = line < 0 || line >= lines.size() ? " at its end" : " at: " + quoted(lines.get(line).substring(Math.min(column, lines.get(line).length())));
		return message.substring(0, position.start()).strip().replaceFirst("[,.]$", "") + place;
	}

	// Reading a document

	/**
	 * Reads a document.
	 *
	 * <p>
	 * Needs an interaction context, see {@link DocumentParser}.
	 * </p>
	 *
	 * @param kind
	 *        What the document is. It has a {@link Form}.
	 */
	FormReading read(DocumentText document, DocumentKind kind) {
		return new Evaluation(document, kind).read();
	}

	private final class Evaluation {

		private final DocumentText _document;

		private final DocumentKind _kind;

		private final Map<String, Raw> _values = new HashMap<>();

		private final Map<String, Entry> _entries = new LinkedHashMap<>();

		private final Map<String, List<Map<String, Entry>>> _lists = new LinkedHashMap<>();

		private final List<String> _columns = new ArrayList<>();

		private final List<String> _leftOut = new ArrayList<>();

		/** What was read of the table of a list. */
		private OfTable _table = OfTable.NONE;

		/** What says that the table of the lines is not complete, <code>null</code> if nothing does. */
		private String _missed;

		/** What is being evaluated, to find a definition that refers to itself. */
		private final Set<String> _open = new LinkedHashSet<>();

		/** The entries of the part that is being read. */
		private Map<String, Entry> _part = Map.of();

		/** Whether somebody has filled in the form without a script, so that nothing says where the values are printed. */
		private boolean _isFilledIn;

		Evaluation(DocumentText document, DocumentKind kind) {
			_document = document;
			_kind = kind;
		}

		FormReading read() {
			List<String> mistakes = new ArrayList<>(_mistakes);
			List<String> names = Form.of(_kind).entries();
			Set<String> used = _definitions.values().stream().flatMap(definition -> references(definition.expression()).stream()).collect(Collectors.toSet());
			for (String name : _definitions.keySet()) {
				int dot = name.indexOf('.');
				boolean isKnown = dot < 0 ? names.contains(name) || used.contains(name)
					: names.contains(name.substring(0, dot)) && FormReader.entriesOf(name.substring(0, dot)).contains(name.substring(dot + 1));
				if (!isKnown) {
					String list = dot < 0 ? null : name.substring(0, dot);
					mistakes.add("'" + name + "' is no entry of this form" + (list == null || !names.contains(list) ? " and no other entry uses it."
						: ". An entry of " + list + " is one of " + String.join(", ", FormReader.entriesOf(list)) + "."));
				} else if (dot < 0 && names.contains(name) && !FormReader.LISTS.contains(name) && !name.equals(FormReader.PARTS) && !isOfPart(name)) {
					_entries.put(name, entry(name, null, _values));
				}
			}
			units(_entries, _values);
			if (names.contains(FormReader.PARTS)) {
				if (!_definitions.containsKey(FormReader.PARTS)) {
					confirm(_entries, _values, null);
				}
				parts(names.stream().filter(_definitions::containsKey).filter(this::isOfPart).toList());
			}
			names.stream().filter(FormReader.LISTS::contains).forEach(this::list);
			return new FormReading(_kind, _entries, _lists, _columns, _leftOut, List.copyOf(mistakes), _missed == null ? repeated() : _missed, _table);
		}

		/** Reads a form that is filled in, see {@link FormScript#filled}. */
		FormReading read(Map<String, Object> form) {
			_isFilledIn = true;
			List<String> names = Form.of(_kind).entries();
			List<Map<?, ?>> parts = rows(form.get(FormReader.PARTS));
			fill(_entries, _values, names, form);
			if (parts.size() == 1) {
				fill(_entries, _values, names, parts.get(0));
			}
			units(_entries, _values);
			if (names.contains(FormReader.PARTS) && parts.size() < 2) {
				confirm(_entries, _values, null);
			}
			if (parts.size() > 1) {
				List<Map<String, Entry>> result = new ArrayList<>();
				for (Map<?, ?> part : parts) {
					Map<String, Raw> values = new HashMap<>();
					_part = new LinkedHashMap<>();
					fill(_part, values, names, part);
					units(_part, values);
					confirm(_part, values, null);
					result.add(_part);
				}
				_part = Map.of();
				_lists.put(FormReader.PARTS, result);
			}
			names.stream().filter(FormReader.LISTS::contains).filter(list -> form.get(list) instanceof Collection<?>).forEach(list -> _lists.put(list, rows(form.get(list)).stream().map(row -> {
				Map<String, Entry> entries = new LinkedHashMap<>();
				FormReader.entriesOf(list).stream().filter(name -> isGiven(row.get(name))).forEach(name -> entries.put(name, typed(name, row.get(name), entries)));
				FormReader.mandatoryOf(list).forEach(name -> entries.putIfAbsent(name, new Entry(null, "missing, but each row must have it", false)));
				return entries;
			}).toList()));
			return FormReading.of(_kind, _entries, _lists);
		}

		private static List<Map<?, ?>> rows(Object list) {
			return list instanceof Collection<?> rows ? rows.stream().filter(Map.class::isInstance).<Map<?, ?>> map(Map.class::cast).toList() : List.of();
		}

		private static boolean isGiven(Object value) {
			return value != null && !(value instanceof String text && text.isBlank()) && !(value instanceof Collection<?> all && all.isEmpty());
		}

		/** Reads the values of a form, or of one of its settlements. */
		private void fill(Map<String, Entry> entries, Map<String, Raw> values, List<String> names, Map<?, ?> form) {
			names.stream().filter(name -> !FormReader.LISTS.contains(name) && !name.equals(FormReader.PARTS) && isGiven(form.get(name))).forEach(name -> {
				Object value = form.get(name);
				values.put(name, Raw.of(value, Set.of()));
				entries.put(name, typed(name, value, null));
			});
		}

		private boolean isOfPart(String name) {
			return usesRow(name, new LinkedHashSet<>());
		}

		/** Reads the given entries for each part of the document. */
		private void parts(List<String> names) {
			if (!_definitions.containsKey(FormReader.PARTS)) {
				names.forEach(name -> _entries.put(name, new Entry(null, "$part is only known if there is an entry parts: $doc.bankParts(...)", false)));
				return;
			}
			Raw raw = raw(FormReader.PARTS, null, _values);
			String problem = raw.value() == null ? raw.problem()
				: !(raw.value() instanceof Collection<?> found) || !found.stream().allMatch(PrintedLines.class::isInstance) ? "parts of the document are expected (bankParts), found " + described(raw.value())
					: names.isEmpty() ? "no entry uses $part: write $part instead of $doc in each entry that is printed in a part" : null;
			if (problem != null) {
				_entries.put(FormReader.PARTS, new Entry(null, problem, false));
				return;
			}
			List<Map<String, Entry>> result = new ArrayList<>();
			List<PrintedLines> parts = ((Collection<?>) raw.value()).stream().map(PrintedLines.class::cast).toList();
			for (PrintedLines part : parts) {
				Map<String, Raw> values = new HashMap<>();
				_part = new LinkedHashMap<>();
				names.forEach(name -> _part.put(name, entry(name, part, values)));
				units(_part, values);
				confirm(_part, values, part);
				result.add(_part);
			}
			_part = Map.of();
			_lists.put(FormReader.PARTS, result);
		}

		/** Compares a settlement with what is printed besides its values: where the money goes, and whether two amounts are one. */
		private void confirm(Map<String, Entry> entries, Map<String, Raw> values, PrintedLines part) {
			Raw net = values.getOrDefault(FormReader.NET, _values.get(FormReader.NET));
			boolean isPaid = _kind == DocumentKind.PURCHASE || _kind == DocumentKind.ADVANCE_TAX;
			if (isPaid && net != null && net.value() instanceof String text && entry(entries, FormReader.NET) != null && CREDIT.contains(String.valueOf(ValueParsers.amountIn(text).mark()))) {
				entries.put(FormReader.NET, new Entry(null, "'" + quoted(text) + "' is money that comes, but for a " + _kind.scriptName() + " money is paid", false));
			}
			Raw gross = values.getOrDefault(FormReader.GROSS, _values.get(FormReader.GROSS));
			if (net != null && gross != null && entry(entries, FormReader.NET) instanceof BigDecimal paid && entry(entries, FormReader.GROSS) instanceof BigDecimal value) {
				String problem = unconfirmed(entries, gross, net, value, paid, part == null ? _document.lines() : part);
				if (problem != null) {
					entries.put(FormReader.NET, new Entry(null, problem, false));
				}
			}
		}

		/**
		 * Why the net amount says nothing about the gross amount, <code>null</code> if it does: it is the same print on the page, so that nobody
		 * sees a charge that was not read. If the units and their price give this amount, there is no charge as long as the document prints no
		 * other amount that it makes with further ones.
		 */
		private String unconfirmed(Map<String, Entry> entries, Raw gross, Raw net, BigDecimal value, BigDecimal paid, PrintedLines lines) {
			boolean isCharged = entry(entries, FormReader.CHARGES) instanceof List<?> charges && !charges.isEmpty();
			if (isCharged || value.abs().compareTo(paid.abs()) != 0 || !isSamePlace(gross, net, value)) {
				return null;
			}
			BigDecimal quantity = entry(entries, FormReader.QUANTITY) instanceof BigDecimal number ? number : null;
			BigDecimal price = entry(entries, "price") instanceof BigDecimal number ? number : null;
			boolean isProduct = quantity != null && price != null
				&& (DocumentChecks.isProduct(quantity, price, value) || DocumentChecks.isProduct(quantity.movePointLeft(2), price, value));
			List<String> others = lines.money().stream().filter(amount -> Stream.of(value, price, quantity).filter(Objects::nonNull).noneMatch(known -> known.abs().compareTo(amount.value().abs()) == 0))
				.map(Printed::text).distinct().toList();
			if (isProduct && !isCharged(value.abs(), lines)) {
				return null;
			}
			return "net is the same print as gross, so nothing says whether a charge is missing. " + (others.isEmpty() ? "Add price and quantity, which give the amount"
				: "Find each of them by its own label. The document also prints " + others.stream().limit(MAX_OTHERS).collect(Collectors.joining(", ")));
		}

		/** Whether the document prints an amount that is the given one with others added or taken away. */
		private boolean isCharged(BigDecimal value, PrintedLines lines) {
			List<BigDecimal> amounts = lines.money().stream().map(amount -> amount.value().abs()).filter(amount -> amount.compareTo(value) != 0).distinct().toList();
			return amounts.stream().anyMatch(amount -> {
				List<BigDecimal> charges = amounts.stream().filter(other -> other != amount && other.compareTo(value) < 0).toList();
				BigDecimal rest = amount.subtract(value).abs();
				// Of many amounts, the sum of some would be any other one by chance.
				return charges.size() <= MAX_CHARGES ? isSum(rest, charges) : charges.stream().anyMatch(charge -> charge.compareTo(rest) == 0);
			});
		}

		private boolean isSum(BigDecimal rest, List<BigDecimal> amounts) {
			return rest.signum() == 0 || rest.signum() > 0 && IntStream.range(0, amounts.size())
				.anyMatch(n -> isSum(rest.subtract(amounts.get(n)), amounts.subList(n + 1, amounts.size())));
		}

		/** Whether both were read at the same place. Of an expression that does not say where it has read, whether it is the same one. */
		private boolean isSamePlace(Raw first, Raw second, BigDecimal value) {
			if (_isFilledIn) {
				return _document.lines().lines().stream().flatMap(line -> ValueParsers.printed(line.text()).stream()).filter(number -> number.value().abs().compareTo(value.abs()) == 0).count() == 1;
			}
			if (first.places().isEmpty() || second.places().isEmpty()) {
				return normalized(FormReader.GROSS).equals(normalized(FormReader.NET));
			}
			// Two labels with the same amount may stand on one line.
			return first.places().stream().filter(second.places()::contains)
				.anyMatch(line -> ValueParsers.printed(line.text()).stream().filter(number -> !number.isPercent() && number.value().abs().compareTo(value.abs()) == 0).count() < 2);
		}

		private void units(Map<String, Entry> entries, Map<String, Raw> values) {
			units(entries, values, "price", "priceCurrency");
			units(entries, values, FormReader.ORIGINAL_AMOUNT, FormReader.ORIGINAL_CURRENCY);
			foreign(entries, values);
			converted(entries);
		}

		/** Converts the charges that are printed in another currency only by the exchange rate. */
		private void converted(Map<String, Entry> entries) {
			if (entries.get(FormReader.CHARGES) == null || !(entries.get(FormReader.CHARGES).value() instanceof List<?> charges)) {
				return;
			}
			List<Map<String, Object>> result = new ArrayList<>();
			for (Object entry : charges) {
				Map<String, Object> charge = new LinkedHashMap<>();
				((Map<?, ?>) entry).forEach((name, value) -> charge.put((String) name, value));
				if (charge.get(FormReader.ORIGINAL_AMOUNT) instanceof BigDecimal amount) {
					Object currency = charge.get(FormReader.ORIGINAL_CURRENCY);
					Object known = entry(entries, FormReader.ORIGINAL_CURRENCY);
					if (!(entry(entries, FormReader.EXCHANGE_RATE) instanceof BigDecimal rate) || rate.signum() == 0 || known != null && !known.equals(currency)) {
						entries.put(FormReader.CHARGES, new Entry(null, "'" + charge.get("label") + "' is printed in " + currency + " and "
							+ (known == null || known.equals(currency) ? "there is no exchangeRate to convert it" : "exchangeRate is that of " + known), false));
						return;
					}
					charge.put("amount", amount.divide(rate.abs(), 2, RoundingMode.HALF_UP));
				}
				result.add(charge);
			}
			entries.put(FormReader.CHARGES, new Entry(result, null, false));
		}

		/** The value of an entry that may be one of the part or of the whole document. */
		private Object entry(Map<String, Entry> entries, String name) {
			return entries.containsKey(name) ? entries.get(name).value() : value(name);
		}

		/**
		 * The same label has an amount in EUR in one document and one in another currency in the next. The latter is the original amount,
		 * unless the script has read another one: then it remains an error.
		 */
		private void foreign(Map<String, Entry> entries, Map<String, Raw> values) {
			Entry gross = entries.get(FormReader.GROSS);
			if (gross == null || gross.value() != null || values.get(FormReader.GROSS) == null || !(values.get(FormReader.GROSS).value() instanceof String text)
				|| ValueParsers.printed(text).size() != 1) {
				return;
			}
			Printed printed = ValueParsers.amountIn(text);
			if (printed.isPercent() || printed.currency() == null || printed.currency().equals("EUR")) {
				return;
			}
			boolean isOther = entries.get(FormReader.ORIGINAL_AMOUNT) != null && entries.get(FormReader.ORIGINAL_AMOUNT).value() instanceof BigDecimal amount
				&& amount.abs().compareTo(printed.value().abs()) != 0;
			boolean isOtherCurrency = entries.get(FormReader.ORIGINAL_CURRENCY) != null && entries.get(FormReader.ORIGINAL_CURRENCY).value() instanceof String currency
				&& !currency.equals(printed.currency());
			if (!isOther && !isOtherCurrency) {
				entries.put(FormReader.ORIGINAL_AMOUNT, new Entry(printed.value(), null, false));
				entries.put(FormReader.ORIGINAL_CURRENCY, new Entry(printed.currency(), null, false));
				entries.put(FormReader.GROSS, Entry.EMPTY);
			}
		}

		/** Takes the currency from the text of the amount, if the script does not name it. */
		private void units(Map<String, Entry> entries, Map<String, Raw> values, String amount, String currency) {
			if (!_definitions.containsKey(currency) && entries.containsKey(amount) && entries.get(amount).value() != null && values.get(amount).value() instanceof String text) {
				Printed printed = ValueParsers.amountIn(text);
				String found = printed.isPercent() ? "%" : printed.currency();
				if (found != null) {
					entries.put(currency, new Entry(found, null, false));
				}
			}
		}

		/**
		 * Whether the labels of a settlement are printed more often than there are settlements: that of the security, and that of what is
		 * paid with different amounts. Then one was left out. <code>null</code> if there is none.
		 */
		private String repeated() {
			if (Form.of(_kind) != Form.SETTLEMENT) {
				return null;
			}
			int read = _lists.containsKey(FormReader.PARTS) ? _lists.get(FormReader.PARTS).size() : 1;
			List<Object> securities = printed("isin").size() > read ? printed("isin") : printed("wkn");
			if (securities.size() <= read) {
				return null;
			}
			for (String name : List.of(FormReader.NET, FormReader.GROSS, FormReader.QUANTITY)) {
				List<Object> amounts = printed(name);
				if (amounts.size() > read && amounts.stream().distinct().count() > 1) {
					return "the labels of the security and of '" + name + "' are printed " + Math.min(securities.size(), amounts.size()) + " times, but the script reads "
						+ (read == 1 ? "one settlement" : read + " settlements");
				}
			}
			return null;
		}

		/** What is printed in the whole document by the labels of an entry. */
		private List<Object> printed(String name) {
			List<Object> result = new ArrayList<>();
			PrintedLines lines = _document.lines().readAs(reader(name), new HashSet<>());
			labels(name, new LinkedHashSet<>()).forEach((function, texts) -> result.addAll(lines.all(texts.stream().distinct().toList(), function)));
			return result;
		}

		private Object value(String name) {
			Entry entry = _part.containsKey(name) ? _part.get(name) : _entries.get(name);
			return entry == null ? null : entry.value();
		}

		private Entry entry(String name, Object part, Map<String, Raw> values) {
			Raw raw = raw(name, part, values);
			if (raw.value() == null) {
				return new Entry(null, raw.problem(), raw.isMissing());
			}
			return typed(name, raw.value(), null);
		}

		/** What the entry reads from a text, <code>null</code> if any text will do. */
		private Function<String, Object> reader(String name) {
			String entry = name.substring(name.indexOf('.') + 1);
			if (!DAYS.contains(entry) && !IN_EUR.contains(entry) && !NUMBERS.contains(entry) && !IDENTIFIERS.contains(entry)) {
				return null;
			}
			return text -> {
				Object value = typed(entry, text, null).value();
				// Several of them are not the one that is searched, but they are not nothing.
				boolean isSeveral = value == null && (DAYS.contains(entry) ? !ValueParsers.daysIn(text, null).isEmpty()
					: (IN_EUR.contains(entry) || NUMBERS.contains(entry)) && ValueParsers.isNumber(text));
				return isSeveral ? text : value instanceof BigDecimal number ? number.stripTrailingZeros() : value;
			};
		}

		private void list(String list) {
			List<String> names = _definitions.keySet().stream().filter(name -> name.startsWith(list + ".")).filter(name -> FormReader.entriesOf(list).contains(name.substring(list.length() + 1)))
				.toList();
			Collection<?> rows;
			if (_definitions.containsKey(list)) {
				Raw raw = raw(list, null, _values);
				if (raw.value() == null) {
					// Without any line, a statement has no table. One that is not found is something else.
					List<Line> lines = list.equals(FormReader.LINES) && raw.isMissing() ? PrintedTable.bookings(_document.lines().lines(), !_document.isPdf()) : List.of();
					_entries.put(list, lines.isEmpty() ? new Entry(null, raw.problem(), raw.isMissing())
						: new Entry(null, raw.problem() + ", but the document has lines with a day and an amount", false));
					return;
				}
				if (!(raw.value() instanceof Collection<?> found)) {
					_entries.put(list, new Entry(null, "the rows of a table are expected (bankRows), found " + described(raw.value()), false));
					return;
				}
				rows = list.equals(FormReader.POSITIONS) && found.stream().allMatch(PrintedLines.class::isInstance)
					? PrintedLines.together(found.stream().map(PrintedLines.class::cast).toList()) : found;
				if (raw.value() instanceof PrintedTable.Rows table) {
					_leftOut.addAll(table.leftOut());
				}
				if (names.isEmpty()) {
					_entries.put(list, new Entry(null, "there are no entries for its rows: write " + list + "." + FormReader.entriesOf(list).get(0) + ": $row[\"...\"] and so on", false));
					return;
				}
			} else if (names.isEmpty()) {
				return;
			} else {
				// They describe the only one.
				rows = List.of(Map.of());
			}
			if (rows instanceof PrintedTable.Rows table) {
				_columns.addAll(table.headers());
			}
			rows.stream().filter(Map.class::isInstance).flatMap(row -> ((Map<?, ?>) row).keySet().stream()).map(String::valueOf).distinct()
				.filter(name -> !_columns.contains(name)).forEach(_columns::add);
			List<Map<String, Entry>> result = new ArrayList<>();
			// With both balances, the sum of the lines says more: a credit may be given back.
			boolean isCompared = value(FormReader.OPENING) != null && value(FormReader.CLOSING) != null;
			Map<String, List<String>> columns = columns(rows);
			Set<String> signs = isCompared ? Set.of() : columns.entrySet().stream().filter(column -> isOfSigns(column.getValue(), rows.size())).map(Map.Entry::getKey)
				.collect(Collectors.toCollection(LinkedHashSet::new));
			Set<String> currencies = columns.entrySet().stream().filter(column -> column.getValue().stream().anyMatch(text -> ValueParsers.currencyOf(text) != null)).map(Map.Entry::getKey)
				.collect(Collectors.toCollection(LinkedHashSet::new));
			for (Object row : rows) {
				Map<String, Raw> values = new HashMap<>();
				Map<String, Entry> entries = new LinkedHashMap<>();
				// The value date is near the day of the line.
				names.stream().sorted((a, b) -> Boolean.compare(b.endsWith(".day"), a.endsWith(".day"))).forEach(name -> {
					Raw raw = raw(name, row, values);
					String entry = name.substring(list.length() + 1);
					entries.put(entry, raw.value() == null ? new Entry(null, raw.problem(), raw.isMissing()) : typed(entry, raw.value(), entries));
				});
				for (String mandatory : FormReader.mandatoryOf(list)) {
					Entry entry = entries.get(mandatory);
					if (entry == null) {
						entries.put(mandatory, new Entry(null, "the script does not give it, but each row must have it", false));
					} else if (entry.value() == null && entry.isMissing()) {
						entries.put(mandatory, new Entry(null, entry.problem() == null ? "empty, but each row must have it" : entry.problem(), false));
					}
				}
				if (row instanceof Map<?, ?> cells) {
					unitsInColumns(list, cells, signs, currencies, isCompared, entries);
				}
				result.add(entries);
			}
			_lists.put(list, result);
			_table = new OfTable(read(rows), columns(list, rows, columns, result, isCompared));
			if (list.equals(FormReader.LINES)) {
				_missed = missed(rows, result);
			}
		}

		/** The lines of the document that are a part of a row. */
		private Set<Line> read(Collection<?> rows) {
			List<Line> lines = _document.lines().lines();
			if (!(rows instanceof PrintedTable.Rows table)) {
				return PrintedTexts.rows(lines, rows.stream().filter(Map.class::isInstance).map(row -> ((Map<?, ?>) row).values().stream().map(String::valueOf).collect(Collectors.joining(" "))).toList());
			}
			Set<Line> result = Collections.newSetFromMap(new IdentityHashMap<>());
			lines.stream().filter(table::isRead).forEach(result::add);
			return result;
		}

		/**
		 * What the columns of the table say, and what of it is in no entry, such as the name of a currency. As long as no amount has a sign, what the bank
		 * calls each line may be the only thing that says that it is a debit, so that it matters although it was read.
		 */
		private List<Column> columns(String list, Collection<?> rows, Map<String, List<String>> columns, List<Map<String, Entry>> read, boolean isCompared) {
			List<Column> result = new ArrayList<>();
			List<?> all = List.copyOf(rows);
			Set<String> names = new LinkedHashSet<>(rows instanceof PrintedTable.Rows table ? table.headers() : List.of());
			all.stream().filter(Map.class::isInstance).flatMap(row -> ((Map<?, ?>) row).keySet().stream()).map(String::valueOf).forEach(names::add);
			boolean isUnsigned = list.equals(FormReader.LINES) && !isCompared
				&& read.stream().map(row -> row.get("amount").value()).noneMatch(amount -> amount instanceof BigDecimal number && number.signum() < 0);
			Map<String, Set<String>> entries = new HashMap<>();
			for (String entry : read.isEmpty() ? Set.<String> of() : read.get(0).keySet()) {
				OF_ROW.matcher(resolved(list + "." + entry)).results().forEach(column -> entries.computeIfAbsent(column.group(1), key -> new HashSet<>()).add(entry));
			}
			names.forEach(name -> {
				List<String> texts = columns.getOrDefault(name, List.of());
				boolean isRead = entries.containsKey(name);
				Set<String> different = new LinkedHashSet<>();
				for (int n = 0; n < all.size(); n++) {
					if (((Map<?, ?>) all.get(n)).get(name) instanceof String text && !text.isBlank() && !isRead(text, entries.getOrDefault(name, Set.of()), read.get(n))) {
						different.add(text.strip());
					}
				}
				Set<String> words = texts.stream().filter(text -> !ValueParsers.isNumeric(text)).collect(Collectors.toCollection(LinkedHashSet::new));
				if (isUnsigned && words.size() <= PrintedTexts.MAX_FEW) {
					// Names of payers are hardly repeated. Words for a kind of booking are.
					boolean isOfKind = 2 * words.size() <= texts.size() || Set.of("bookingText").equals(entries.get(name)) || words.stream().anyMatch(text -> ValueParsers.isDebit(text) != null);
					if (!isOfKind && different.isEmpty() && !words.isEmpty()) {
						result.add(new Column(name, words, true, Set.copyOf(words)));
						return;
					}
					if (isOfKind) {
						different.addAll(words);
						isRead = false;
					}
				}
				result.add(new Column(name, different, false, isRead ? words.stream().filter(text -> !different.contains(text)).collect(Collectors.toCollection(LinkedHashSet::new)) : null));
			});
			return result;
		}

		/** Whether a cell is in one of the entries its column is read for, or is a number or a day one of them was read from. */
		private boolean isRead(String cell, Set<String> entries, Map<String, Entry> row) {
			return entries.stream().map(entry -> row.get(entry).value()).anyMatch(value -> value instanceof String found ? found.contains(text(cell))
				: value != null && ValueParsers.isNumeric(cell));
		}

		/** The texts of each column that has any, one for each row that has one. */
		private Map<String, List<String>> columns(Collection<?> rows) {
			Map<String, List<String>> result = new LinkedHashMap<>();
			rows.stream().filter(Map.class::isInstance).flatMap(row -> ((Map<?, ?>) row).entrySet().stream()).filter(cell -> cell.getValue() instanceof String text && !text.isBlank())
				.forEach(cell -> result.computeIfAbsent(String.valueOf(cell.getKey()), key -> new ArrayList<>()).add(((String) cell.getValue()).strip()));
			return result;
		}

		/**
		 * Whether a column says for each row whether it is a debit: it has nothing else, or a mark that is no word of a text. A dash in all rows
		 * stands for nothing.
		 */
		private static boolean isOfSigns(List<String> texts, int rows) {
			boolean isNothing = texts.size() == rows && texts.stream().allMatch(ValueParsers::isDash);
			return texts.stream().anyMatch(text -> ValueParsers.isMark(text) && !ValueParsers.isDash(text)) || !isNothing && texts.stream().allMatch(text -> ValueParsers.isDebit(text) != null);
		}

		/**
		 * Compares what a row has with what is printed beside the amount in columns of their own, whether the script uses them or not: whether
		 * it is a debit or a credit, and its currency.
		 */
		private void unitsInColumns(String list, Map<?, ?> cells, Set<String> signs, Set<String> currencies, boolean isCompared, Map<String, Entry> entries) {
			String entry = list.equals(FormReader.LINES) ? "amount" : "value";
			if (entries.get(entry) == null || !(entries.get(entry).value() instanceof BigDecimal amount)) {
				return;
			}
			for (String column : signs) {
				if (!entry.equals("amount") || !(cells.get(column) instanceof String sign) || sign.isBlank()) {
					continue;
				}
				Boolean isDebit = ValueParsers.isDebit(sign);
				if (isDebit == null) {
					entries.put(entry, new Entry(null, "the column '" + column + "' says '" + text(sign) + "', which is neither a debit nor a credit", false));
					return;
				}
				if (amount.signum() != 0 && isDebit.booleanValue() != amount.signum() < 0) {
					entries.put(entry, new Entry(null, "the column '" + column + "' says '" + sign.strip() + "', but the amount is " + amount.toPlainString()
						+ ": use bankDebitOrCredit with a condition for each of them", false));
				}
			}
			for (String column : currencies) {
				// The balances show that it is an amount of this account.
				if (!isCompared && cells.get(column) instanceof String currency && !currency.isBlank() && !ValueParsers.isCurrencyOrUnit(currency)) {
					entries.put(entry, new Entry(null, "the column '" + column + "' says '" + text(currency) + "', which is no currency that is known", false));
					return;
				}
			}
			Set<String> printed = currencies.stream().map(cells::get).filter(String.class::isInstance).map(text -> ValueParsers.currencyOf((String) text)).filter(Objects::nonNull)
				.collect(Collectors.toSet());
			if (!printed.isEmpty() && !printed.contains("EUR") && !isInEur(list, entry, cells)) {
				entries.put(entry, new Entry(null, "the column '" + currencies.iterator().next() + "' says " + String.join(", ", printed) + ": only amounts in EUR can be booked", false));
			}
		}

		/** Whether the amount is in EUR by the header it is below, by its own text, or by the total of all. */
		private boolean isInEur(String list, String entry, Map<?, ?> cells) {
			return OF_ROW.matcher(resolved(list + "." + entry)).results().map(column -> column.group(1))
				.anyMatch(column -> ValueParsers.isInEur(column) || cells.get(column) instanceof String text && ValueParsers.isInEur(text))
				|| list.equals(FormReader.POSITIONS) && _values.get(FormReader.TOTAL) != null && _values.get(FormReader.TOTAL).value() instanceof String total && ValueParsers.isInEur(total);
		}

		/**
		 * The lines of the document that look like bookings and were not read, <code>null</code> if there are none. If the balances show that
		 * none is missing, only those count that stand in the table itself: what explains something is printed elsewhere.
		 */
		private String missed(Collection<?> rows, List<Map<String, Entry>> read) {
			List<Line> lines = _document.lines().lines();
			// On a page, a day beside a label is no booking, unless the table has the day there.
			boolean isAnywhere = !_document.isPdf() || _table.rows().stream().noneMatch(PrintedTable::beginsWithDay) && !_table.rows().isEmpty();
			List<Line> missed = new ArrayList<>(PrintedTable.bookings(lines, isAnywhere));
			boolean isProven = value(FormReader.OPENING) instanceof BigDecimal opening && value(FormReader.CLOSING) instanceof BigDecimal closing
				&& read.stream().allMatch(row -> row.get("amount").value() != null)
				&& read.stream().map(row -> (BigDecimal) row.get("amount").value()).reduce(opening, BigDecimal::add).compareTo(closing) == 0;
			if (rows instanceof PrintedTable.Rows table) {
				table.broken().stream().filter(line -> missed.stream().noneMatch(other -> other == line)).forEach(missed::add);
				missed.removeIf(table::isRead);
				if (isProven) {
					missed.removeIf(line -> !table.isInner(line));
				}
			} else {
				// The script has put the rows together. Nobody knows where they are from, but each has its amount.
				List<String> texts = rows.stream().filter(Map.class::isInstance).map(row -> ((Map<?, ?>) row).values().stream().map(String::valueOf).collect(Collectors.joining(" ")))
					.collect(Collectors.toCollection(ArrayList::new));
				missed.removeIf(line -> texts.stream().filter(text -> line.cells().stream().allMatch(cell -> text.contains(cell.text()))).findFirst().map(texts::remove).orElse(Boolean.FALSE).booleanValue());
				if (isProven) {
					missed.clear();
				}
			}
			return missed.isEmpty() ? null : "no row was made of " + missed.stream().limit(MAX_OTHERS).map(line -> "'" + quoted(line.text()) + "'").collect(Collectors.joining(", "))
				+ (missed.size() > MAX_OTHERS ? " and " + (missed.size() - MAX_OTHERS) + " more" : "");
		}

		/** Evaluates a definition once, for each row if it needs one. */
		private Raw raw(String name, Object row, Map<String, Raw> ofRow) {
			boolean isOfRow = name.indexOf('.') >= 0 || usesRow(name, new LinkedHashSet<>());
			Map<String, Raw> values = isOfRow ? ofRow : _values;
			Raw known = values.get(name);
			if (known != null) {
				return known;
			}
			if (isOfRow && row == null) {
				return Raw.failed("$row is only known in the entries of a list, e.g. lines.day, and $part if there is an entry parts");
			}
			if (!_open.add(name)) {
				return Raw.failed("it refers to itself");
			}
			Raw result = evaluate(_definitions.get(name), row, ofRow);
			_open.remove(name);
			values.put(name, result);
			return result;
		}

		private Raw evaluate(Definition definition, Object row, Map<String, Raw> ofRow) {
			Set<String> references = references(definition.expression());
			Function<String, Object> reader = reader(definition.name());
			List<Object> arguments = new ArrayList<>();
			Set<Line> places = Collections.newSetFromMap(new IdentityHashMap<>());
			for (String reference : references) {
				if (reference.equals(DOC)) {
					arguments.add(_document.readAs(reader, places));
				} else if (isRow(reference)) {
					arguments.add(row instanceof PrintedLines part ? part.readAs(reader, places) : row);
				} else if (!_definitions.containsKey(reference)) {
					return Raw.failed("$" + reference + " is not defined");
				} else {
					Raw raw = raw(reference, row, ofRow);
					if (raw.problem() != null) {
						return Raw.failed("$" + reference + ": " + raw.problem(), raw.isMissing());
					}
					places.addAll(raw.places());
					arguments.add(raw.value() instanceof PrintedLines part ? part.readAs(reader, places) : raw.value());
				}
			}
			if (!(compiled(definition, references) instanceof QueryExecutor executor)) {
				return Raw.failed((String) compiled(definition, references));
			}
			String unknown = references.contains(ROW) ? unknownColumn(definition.expression()) : null;
			if (unknown != null) {
				return Raw.failed("the table has no header '" + unknown + "'");
			}
			try {
				return Raw.of(executor.execute(arguments.toArray()), places);
			} catch (RuntimeException | StackOverflowError ex) {
				ParseBlockException block = DocumentParser.block(ex);
				String message = DocumentParser.rootMessage(ex);
				// A statement has no blocks.
				boolean mayHaveBlocks = Form.of(_kind) != Form.STATEMENT && message != null && message.endsWith(PrintedLines.WHICH);
				return Raw.failed(mayHaveBlocks ? message + ", or bankParts if each belongs to a block of its own" : message, block != null && block.isMissing());
			}
		}

		/** A header the expression names and the table does not have, <code>null</code> if there is none. */
		private String unknownColumn(String expression) {
			return _columns.isEmpty() ? null
				: OF_ROW.matcher(expression).results().map(column -> column.group(1)).filter(column -> !_columns.contains(column)).findFirst().orElse(null);
		}

		// Reading the texts

		/** Reads a text as what the entry is. */
		private Entry typed(String name, Object value, Map<String, Entry> line) {
			if (value instanceof String text && text.isBlank()) {
				return Entry.EMPTY;
			}
			try {
				Object read = DAYS.contains(name) ? day(name, value, line)
					: OF_ACCOUNT.contains(name) ? inCents(value)
					: IN_EUR.contains(name) ? inEur(value)
						: line != null && name.equals("price") && value instanceof String text ? priceInEur(text)
							: NUMBERS.contains(name) ? number(name, value) : other(name, value);
				return read == null ? Entry.EMPTY : new Entry(read, null, false);
			} catch (ParseBlockException ex) {
				return new Entry(null, ex.getMessage(), false);
			}
		}

		private Object other(String name, Object value) {
			return switch (name) {
				case "exportedAt", "executionTime" -> time(name, value);
				case FormReader.CHARGES -> charges(value);
				case "split" -> value instanceof Boolean ? value : fail("true or false expected", value);
				case FormReader.MOVEMENT -> isIn(value) ? "in" : "out";
				case "iban" -> {
					String iban = ValueParsers.findIban(text(value));
					// One that is printed in parts only cannot be compared with anything.
					yield (iban == null || !ValueParsers.ibanValid(iban)) && MASKED_IBAN.matcher(text(value)).find() ? null : found(iban, "IBAN", value);
				}
				case "isin", FormReader.ABOUT -> found(ValueParsers.findIsin(text(value)), "ISIN", value);
				case "wkn" -> found(ValueParsers.findWkn(text(value)), "WKN", value);
				case "counterpartyAccount" -> {
					String iban = ValueParsers.findIban(text(value));
					yield iban == null ? text(value) : iban;
				}
				case "portfolio" -> {
					Matcher number = DEPOT.matcher(text(value));
					yield number.matches() ? text(value) : number.find() ? number.group() : fail("a number expected", value);
				}
				case "priceCurrency", "originalCurrency" -> currency(text(value));
				case "security", "name" -> nameOf(text(value));
				default -> text(value);
			};
		}

		/** Whether units come. What a bank calls it only the script knows, which compares the text with it. */
		private boolean isIn(Object value) {
			if (value instanceof Boolean isIn) {
				return isIn.booleanValue();
			}
			List<Printed> numbers = ValueParsers.printed(text(value));
			String mark = numbers.size() == 1 ? numbers.get(0).mark() : null;
			Boolean isOut = ValueParsers.isDebit(mark == null ? text(value) : mark);
			return isOut == null ? fail("nothing says whether the units come or go. Give their number if it has a sign, or compare the printed text with the one that says that they come: "
				+ "$doc.bankTextBeside(\"...\") == \"...\"", value) : !isOut.booleanValue();
		}

		/** The name of a security without its numbers, which may stand close behind it. */
		private String nameOf(String text) {
			String isin = ValueParsers.findIsin(text);
			String result = isin == null ? text : NUMBERS_OF_NAME.matcher(text.replace(isin, "")).replaceAll("").strip();
			return result.isEmpty() ? null : result;
		}

		private String text(Object value) {
			return switch (value) {
				case String text -> text.replaceAll("\\s*\\n\\s*", " ").strip();
				case Number number -> new BigDecimal(number.toString()).stripTrailingZeros().toPlainString();
				default -> fail("a text expected", value);
			};
		}

		private String currency(String text) {
			if (text.equals("%") || text.matches("[A-Z]{3}")) {
				return text;
			}
			// A currency alone is no amount.
			List<Printed> printed = ValueParsers.printed(text.chars().anyMatch(Character::isDigit) ? text : "1 " + text);
			String found = printed.stream().map(number -> number.isPercent() ? "%" : number.currency()).filter(currency -> currency != null).findFirst().orElse(null);
			return found == null ? fail("a currency or % expected", text) : found;
		}

		private BigDecimal inEur(Object value) {
			if (value instanceof Number number) {
				return decimal(number);
			}
			Printed printed = amount(text(value));
			if (printed.isPercent()) {
				return fail("an amount expected, not a percentage", value);
			}
			return printed.currency() == null || printed.currency().equals("EUR") ? printed.value() : fail("this entry is an amount in EUR", value);
		}

		private BigDecimal inCents(Object value) {
			BigDecimal amount = inEur(value);
			return (value instanceof String ? amount : amount.stripTrailingZeros()).scale() <= 2 ? amount
				: fail("an amount in EUR has two decimals, and this one has " + amount.scale() + ": something printed behind it was read with it", value);
		}

		/** What one unit costs in EUR, <code>null</code> if the bank states the price in another currency. Of a price in percent, it is that of a nominal value of 1. */
		private BigDecimal priceInEur(String text) {
			Printed printed = amount(text(text));
			return printed.isPercent() ? printed.value().movePointLeft(2) : printed.currency() == null || printed.currency().equals("EUR") ? printed.value() : null;
		}

		private BigDecimal number(String name, Object value) {
			if (value instanceof Number number) {
				return decimal(number);
			}
			String text = text(value);
			// 1 EUR = 1,0825 USD
			List<Printed> rates = name.equals("exchangeRate") ? ValueParsers.printed(text).stream().filter(rate -> rate.value().compareTo(BigDecimal.ONE) != 0).toList() : List.of();
			return rates.size() == 1 ? rates.get(0).value() : amount(text).value();
		}

		private Printed amount(String text) {
			if (ValueParsers.printed(text).isEmpty()) {
				throw new ParseBlockException("no number in '" + quoted(text) + "' (bankLineAmount gives the one at the end of a line)");
			}
			return ValueParsers.amountIn(text);
		}

		private BigDecimal decimal(Number number) {
			return number instanceof BigDecimal decimal ? decimal : BigDecimal.valueOf(number.doubleValue());
		}

		private LocalDate day(String name, Object value, Map<String, Entry> line) {
			if (value instanceof LocalDate day) {
				return day;
			}
			if (value instanceof LocalDateTime time) {
				return time.toLocalDate();
			}
			String text = text(value);
			LocalDate near = line == null ? null : name.equals("day") ? end() : day(line);
			List<LocalDate> days = ValueParsers.daysIn(text, near).stream().distinct().toList();
			boolean isOfPeriod = name.equals("from") || name.equals("to");
			if (days.isEmpty() && isOfPeriod && !ValueParsers.isWithoutYear(text)) {
				List<YearMonth> months = ValueParsers.monthsIn(text);
				return months.isEmpty() ? fail("no day in the text, and no month with its year", value)
					: name.equals("from") ? months.get(0).atDay(1) : months.get(months.size() - 1).atEndOfMonth();
			}
			if (days.isEmpty()) {
				return fail(ValueParsers.isWithoutYear(text) ? line == null ? "the day has no year" : "the day has no year, and there is no entry 'to' that says which it is" : "no day in the text",
					value);
			}
			// A text with two days has the first and the last one of a period, or the day of booking and the value date.
			boolean isPair = days.size() == 2 && line != null || isOfPeriod;
			if (days.size() > 1 && !isPair) {
				return fail("several days in the text", value);
			}
			LocalDate day = days.get(name.equals("to") || name.equals("valueDay") ? days.size() - 1 : 0);
			// A line is not booked after the end of the statement.
			return near != null && name.equals("day") && day.isAfter(near) && ValueParsers.isWithoutYear(text) ? day.minusYears(1) : day;
		}

		private LocalDate day(Map<String, Entry> line) {
			Entry day = line.get("day");
			return day != null && day.value() instanceof LocalDate date ? date : end();
		}

		/** The day no line is booked after, <code>null</code> if it is not known. */
		private LocalDate end() {
			return value("to") instanceof LocalDate day ? day : value("exportedAt") instanceof LocalDateTime time ? time.toLocalDate() : null;
		}

		private LocalDateTime time(String name, Object value) {
			if (value instanceof LocalDateTime time) {
				return time;
			}
			boolean isExport = name.equals("exportedAt");
			if (value instanceof LocalDate day) {
				return isExport ? day.atStartOfDay() : fail("a time expected", value);
			}
			String text = text(value);
			List<LocalDate> days = ValueParsers.daysIn(text, null);
			LocalDate day = !days.isEmpty() ? days.get(0) : value("day") instanceof LocalDate traded && !isExport ? traded : fail("no day in the text", value);
			Matcher time = TIME.matcher(text);
			if (time.find()) {
				int hour = Integer.parseInt(time.group(1));
				int minute = Integer.parseInt(time.group(2));
				int second = time.group(3) == null ? 0 : Integer.parseInt(time.group(3));
				return hour < 24 && minute < 60 && second < 60 ? day.atTime(LocalTime.of(hour, minute, second)) : fail("no time in the text", value);
			}
			return isExport ? day.atStartOfDay() : fail("no time in the text", value);
		}

		private List<Map<String, Object>> charges(Object value) {
			if (!(value instanceof Collection<?> all)) {
				return fail("the list of bankCharges(...) expected", value);
			}
			List<Map<String, Object>> result = new ArrayList<>();
			for (Object entry : all) {
				if (!(entry instanceof Map<?, ?> charge) || charge.get("amount") == null) {
					return fail("a charge has a kind, a label and an amount", entry);
				}
				Object kind = charge.get("kind");
				if (!FormReader.CHARGE_KINDS.contains(kind)) {
					return fail("the kind of a charge is one of fee, tax, income", kind);
				}
				Map<String, Object> read = new LinkedHashMap<>();
				read.put("kind", kind);
				read.put("label", charge.get("label") == null ? null : text(charge.get("label")));
				Printed foreign = charge.get("amount") instanceof String text && !ValueParsers.printed(text).isEmpty() ? ValueParsers.amountIn(text) : null;
				if (foreign != null && foreign.currency() != null && !foreign.currency().equals("EUR")) {
					read.put(FormReader.ORIGINAL_AMOUNT, foreign.value());
					read.put(FormReader.ORIGINAL_CURRENCY, foreign.currency());
				} else {
					read.put("amount", inEur(charge.get("amount")));
				}
				read.put("received", Boolean.valueOf(Boolean.TRUE.equals(charge.get("received"))));
				result.add(read);
			}
			return result;
		}

		private String found(String found, String what, Object value) {
			return found == null ? fail("no " + what + " in the text", value) : found;
		}

		private <T> T fail(String problem, Object value) {
			throw new ParseBlockException(problem, value instanceof String text ? quoted(text) : described(value));
		}
	}

	private static String described(Object value) {
		return quoted(String.valueOf(value));
	}

	private static String quoted(String text) {
		String line = text.replaceAll("\\s+", " ");
		return line.length() <= MAX_QUOTED ? line : line.substring(0, MAX_QUOTED) + "\u2026";
	}

}
