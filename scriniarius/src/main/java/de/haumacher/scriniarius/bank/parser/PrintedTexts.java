/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.PrintedLines.Cell;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Line;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.FormReader.Form;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * What a document prints besides its values: the titles, labels, headers and sentences that are the same in the next document of this kind.
 *
 * <p>
 * Whether a document is what a written parser takes it for, no list of words can tell. But a document without any text that is not in one a
 * person has confirmed looks like that one, and a cancellation, a sale or another currency is a text of its own. So the texts of a document are
 * compared with those of the confirmed ones ({@link #unknown}).
 * </p>
 *
 * <p>
 * Numbers and days are no texts, and neither are the names of the security and of persons, the address and the rows of a table that was read,
 * of which the headers count. Running text is taken apart into sentences, so that it does not matter where a line ends. Two texts side by side
 * are a further one: a known word beside another label says something else. Where it is not clear what a text is, it counts.
 * </p>
 */
public final class PrintedTexts {

	/** Stands for a name. No document prints this character. */
	private static final String NAME = "\uE000";

	/** Stands for numbers and days. */
	private static final String NUMBER = "#";

	private static final String BESIDE = " | ";

	/** Between the header of a column and one of its texts. */
	private static final String OF_EACH = " : ";

	/** Of a column whose texts are different in each document. */
	private static final String ANY = "*";

	/** How many different texts a column has at most whose texts are compared one by one. */
	static final int MAX_FEW = 12;

	/** How many texts of a column with more of them are shown to who confirms that it may have any. */
	private static final int MAX_LISTED = 200;

	/** The first and the last word of the name of a security. They may be none of it, as long as they are the same in all documents. */
	private static final String FIRST_OF_NAME = NAME + "1" + OF_EACH;

	private static final String LAST_OF_NAME = NAME + "2" + OF_EACH;

	/**
	 * What the header of a column follows that was compared as a whole when a document was confirmed. It is still compared by a parser that reads the
	 * column for an entry since.
	 */
	private static final String COMPARED = NAME + "3" + OF_EACH;

	/** Between the texts in {@link #together}. No document has it within a text. */
	private static final String SEPARATOR = "\u2028";

	private static final Pattern MONTH = Pattern.compile("(?iu)(?<!\\p{L})(?:januar|january|februar|february|m\u00e4rz|march|april|mai|may|juni|june|juli|july|august|september|oktober|october|november|dezember|december)(?!\\p{L})");

	/** A number with a unit that stands close to it. */
	private static final Pattern WITH_UNIT = Pattern.compile("(?<=\\d)(?=(?:[SH]|[A-Z]{3}|Euro?|Soll|Haben)(?![\\p{L}\\d]))|(?<=(?<![\\p{L}\\d])[A-Z]{3})(?=\\d+[.,])");

	private static final Pattern WITH_DIGIT = Pattern.compile("[\\p{L}\\p{N}]*\\p{N}[\\p{L}\\p{N}]*");

	private static final Pattern NUMBERS = Pattern.compile("(?:(?<![\\p{L}#])[+\\-\u2212]\\s?)?#(?:[\\s.,:/'\u2019+\u2212-]*#)*(?:\\s?[+\\-\u2212](?![\\p{L}#]))?");

	private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s+(?=[\\p{Lu}#" + NAME + "])");

	/** A letter, or a sign that is printed instead of a word, such as a box that is ticked. */
	private static final Pattern WORD = Pattern.compile("\\p{L}|\\p{So}");

	private static final Pattern TO_PERSON = Pattern.compile("(?iu)(?<!\\p{L})(?:herrn?|frau|mrs?|ms)\\.?\\s+(?:(?:dr|prof)\\.?\\s+)*(\\p{L}[\\p{L}'-]+)");

	/** The last line of an address: a name behind five digits, or behind those another country has, with its letters. */
	private static final Pattern PLACE = Pattern.compile("(?:\\d{5}|[A-Z]{1,2}[ -]\\d{4,5}) (\\p{L}[\\p{L}.-]*)(?: [\\p{L}(][\\p{L}()./ -]*)?");

	/** A line above it: a street with its number. */
	private static final Pattern STREET = Pattern.compile("\\p{L}[\\p{L}.' -]*\\s\\d{1,4}(?:\\s?[a-zA-Z]|\\s?[-/]\\s?\\d{1,4})?");

	private static final Pattern PERSON = Pattern.compile("(?iu)(?:(?:herrn?|frau|mrs?|ms)\\.?\\s+)?" + NAME);

	private static final Pattern OF_WORD = Pattern.compile("[\\p{L}\\p{N}]+");

	/** How many lines an address has at most below the name. */
	private static final int ADDRESS = 4;

	/** On how many lines a name is printed at most. */
	private static final int NAME_LINES = 4;

	/** How many words of a name say that a shorter text is its beginning. */
	private static final int BEGINNING = 2;

	/** How many texts a message names, and how much of each. */
	private static final int MAX_NAMED = 5;

	private static final int MAX_QUOTED = 90;

	/**
	 * What was read of a table, and so is no text of the document.
	 *
	 * @param rows
	 *        The lines that are a part of a row.
	 * @param columns
	 *        What is printed in them.
	 */
	record OfTable(Set<Line> rows, List<Column> columns) {

		static final OfTable NONE = new OfTable(Set.of(), List.of());
	}

	/**
	 * A column of a table that was read.
	 *
	 * @param texts
	 *        What is printed in it and was not read, each text once.
	 * @param isUnclear
	 *        Whether they may be texts of the payers. They count only if those of this column do in a confirmed document.
	 * @param read
	 *        The texts that are in an entry, so that they do not count, <code>null</code> if no entry is read from the column.
	 */
	record Column(String header, Set<String> texts, boolean isUnclear, Set<String> read) {
		// Pure data.
	}

	/**
	 * A text.
	 *
	 * @param shown
	 *        What a reader recognizes it by.
	 * @param parts
	 *        The texts it is made of, if it says that they stand side by side.
	 * @param group
	 *        What the texts of the same place begin with, <code>null</code> if it is for itself.
	 * @param most
	 *        With more texts of the group than that, any other one is known: they are different in each document.
	 * @param isUnclear
	 *        Whether it counts only if there is a known one of its group.
	 */
	private record Text(String shown, List<String> parts, String group, int most, boolean isUnclear) {

		Text(String shown, List<String> parts) {
			this(shown, parts, null, 0, false);
		}
	}

	private final Map<String, Text> _texts = new LinkedHashMap<>();

	/** The columns an entry is read from, by their headers, with the texts that do not count for that reason. */
	private final Map<String, Map<String, Text>> _read = new LinkedHashMap<>();

	/** The headers of the other columns. */
	private final Set<String> _compared = new LinkedHashSet<>();

	private final List<Line> _lines;

	/** The text of each cell without the names, empty for one that is a part of a name or of an address. */
	private final Map<Cell, String> _cells = new IdentityHashMap<>();

	/** The places of each word, so that nobody looks for a name in all lines. */
	private final Map<String, List<Place>> _places = new HashMap<>();

	private record Place(int line, Cell cell) {
		// Pure data.
	}

	private PrintedTexts(List<Line> lines) {
		_lines = lines;
	}

	/**
	 * The texts of a document.
	 *
	 * @param form
	 *        What a script has read for each entry, <code>null</code> for one that returns a whole result.
	 * @param persons
	 *        Names of persons the document may be addressed to.
	 */
	static PrintedTexts of(DocumentText document, FormReading form, ParseResult result, Collection<String> persons) {
		PrintedTexts texts = new PrintedTexts(document.lines().lines());
		texts._lines.forEach(line -> line.cells().forEach(cell -> texts._cells.put(cell, cell.text())));
		OfTable table = form == null ? texts.ofResult(result) : form.table();
		texts.findWords(table.rows());
		securities(form, result).forEach(texts::hide);
		texts.hidePersons(persons);
		texts.collect(table);
		settled(form, result).forEach(texts::addName);
		return texts;
	}

	/**
	 * Whether a person has to be asked about a document with new texts: something is booked or recorded from it, and it is no statement whose
	 * balances prove its lines.
	 */
	static boolean isAsked(ParseResult result) {
		Form form = Form.of(result.kind());
		if (form == null) {
			return false;
		}
		if (form != Form.STATEMENT) {
			return !result.transactions().isEmpty() || !result.snapshots().isEmpty();
		}
		if (result.openingBalance() == null || result.closingBalance() == null || result.transactions().isEmpty()) {
			return true;
		}
		BigDecimal sum = result.transactions().stream().flatMap(transaction -> transaction.postings().stream()).filter(posting -> !(posting.account() instanceof AccountRef.Category))
			.map(posting -> posting.amount()).reduce(result.openingBalance().totalValue(), BigDecimal::add);
		return sum.compareTo(result.closingBalance().totalValue()) != 0;
	}

	/**
	 * All texts in a form that is compared with those of other documents. None has a line break.
	 *
	 * @param known
	 *        The texts of the documents that are confirmed already. They say which columns are compared though it is not clear what they are, or though an
	 *        entry is read from them.
	 */
	public Set<String> all(Set<String> known) {
		Set<String> result = new LinkedHashSet<>();
		texts(known).forEach((key, text) -> {
			if (!text.isUnclear() || known.contains(key) || !isAny(text.group(), text, known)) {
				result.add(key);
			}
		});
		_read.keySet().stream().map(header -> COMPARED + header).filter(known::contains).forEach(result::add);
		return result;
	}

	/**
	 * What a parser that replaces another one may take for known in a document that was confirmed for that one: of the texts that count for it those
	 * that did before. A column the former one has compared is still compared if the new one reads it, for otherwise nobody would see any more what is new there.
	 *
	 * @param before
	 *        The same document as the former parser reads it, <code>null</code> if that one does not.
	 * @param known
	 *        The texts of the documents that are confirmed for that one.
	 */
	public Set<String> takenOver(PrintedTexts before, Set<String> known) {
		Set<String> counted = new HashSet<>(known);
		if (before != null) {
			_read.keySet().stream().filter(header -> before.isCompared(header, known)).forEach(header -> counted.add(COMPARED + header));
		}
		Set<String> result = all(counted);
		result.retainAll(counted);
		return result;
	}

	private boolean isCompared(String header, Set<String> known) {
		return _compared.contains(header) || known.contains(COMPARED + header)
			|| _read.containsKey(header) && _texts.values().stream().anyMatch(text -> text.isUnclear() && text.group().equals(header + OF_EACH) && !isAny(text.group(), text, known));
	}

	/** The texts that count, by what they are compared by. */
	private Map<String, Text> texts(Set<String> known) {
		Map<String, Text> result = new LinkedHashMap<>(_texts);
		_read.forEach((header, texts) -> {
			if (known.contains(COMPARED + header)) {
				result.putAll(texts);
			}
		});
		return result;
	}

	/**
	 * The texts that are not among the given ones, as they are printed. Nothing is said of the others.
	 */
	List<String> unknown(Set<String> known) {
		Map<String, Boolean> isAny = new HashMap<>();
		return texts(known).entrySet().stream().filter(text -> !known.contains(text.getKey()))
			// What stands beside a text that is new itself says no more.
			.filter(text -> text.getValue().parts().stream().allMatch(known::contains))
			.filter(text -> text.getValue().group() == null || !isAny.computeIfAbsent(text.getValue().group(), group -> Boolean.valueOf(isAny(group, text.getValue(), known))).booleanValue())
			.map(text -> text.getValue().shown()).distinct().toList();
	}

	/** Whether the confirmed documents have so many texts of the group that another one says nothing. */
	private static boolean isAny(String group, Text text, Set<String> known) {
		long count = known.stream().filter(other -> other.startsWith(group)).limit(text.most() + 1L).count();
		return known.contains(group + ANY) || count > text.most() || text.isUnclear() && count == 0;
	}

	/** All of the texts in one, for {@link #apart}. */
	public static String together(List<String> texts) {
		return texts.stream().map(text -> ParserDrafter.inLine(text.replace(SEPARATOR, " "))).collect(Collectors.joining(SEPARATOR));
	}

	/** The texts that were put {@link #together}. */
	public static List<String> apart(String together) {
		return List.of(together.split(SEPARATOR));
	}

	/** So many of the texts as fit into a message, in one line, and how many more there are. */
	public static String inOne(List<String> texts) {
		return named(texts).stream().map(text -> "'" + text + "'").collect(Collectors.joining(", ")) + more(texts.size(), MAX_NAMED);
	}

	private static String more(int texts, int shown) {
		return texts > shown ? " \u2026 (+" + (texts - shown) + ")" : "";
	}

	private static List<String> named(List<String> texts) {
		return texts.stream().limit(MAX_NAMED).map(text -> text.length() <= MAX_QUOTED ? text : text.substring(0, MAX_QUOTED) + "\u2026").toList();
	}

	// Names

	private static Set<String> securities(FormReading form, ParseResult result) {
		Stream<Object> names = form != null
			? Stream.concat(Stream.of(form.value("security")), form.lists().keySet().stream().filter(list -> !list.equals(FormReader.LINES)).flatMap(list -> form.rows(list).stream())
				.flatMap(row -> Stream.of(row.get("security"), row.get("name"))))
			: Stream.concat(
				result.transactions().stream().flatMap(transaction -> transaction.postings().stream())
					.flatMap(posting -> Stream.of(posting.account() instanceof AccountRef.DepotPosition position ? position.name() : null, posting.instrument() == null ? null : posting.instrument().name())),
				result.snapshots().stream().flatMap(snapshot -> snapshot.positions().stream()).map(position -> position.name()));
		return names(names);
	}

	private static Set<String> names(Stream<Object> names) {
		return names.filter(Objects::nonNull).map(String::valueOf).filter(name -> WORD.matcher(name).find()).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** The names of the securities a settlement is about, unlike those in the rows of a table. */
	private static Set<String> settled(FormReading form, ParseResult result) {
		return names(form != null
			? Stream.concat(Stream.of(form.value("security")), form.lists().containsKey(FormReader.PARTS) ? form.rows(FormReader.PARTS).stream().map(part -> part.get("security")) : Stream.of())
			: result.transactions().stream().flatMap(transaction -> transaction.postings().stream()).map(posting -> posting.instrument() == null ? null : posting.instrument().name()));
	}

	/**
	 * Adds the words a name begins and ends with. A script may have read more than the name, such as a word for a purchase before it. That is
	 * the same in the next document, and a name is not.
	 */
	private void addName(String name) {
		List<String> words = Stream.of(name.strip().split("\\s+")).map(word -> key(masked(word))).filter(word -> !word.isEmpty()).toList();
		String shown = ParserDrafter.inLine(name.strip());
		_texts.putIfAbsent(FIRST_OF_NAME + words.get(0), new Text(shown, List.of(), FIRST_OF_NAME, 1, false));
		_texts.putIfAbsent(LAST_OF_NAME + words.get(words.size() - 1), new Text(shown, List.of(), LAST_OF_NAME, 1, false));
	}

	/** Finds the words of all lines besides those of the table that was read. */
	private void findWords(Set<Line> rows) {
		for (int n = 0; n < _lines.size(); n++) {
			if (!rows.contains(_lines.get(n))) {
				for (Cell cell : _lines.get(n).cells()) {
					Place place = new Place(n, cell);
					OF_WORD.matcher(cell.text()).results().map(word -> word.group().toLowerCase(Locale.ROOT)).distinct()
						.forEach(word -> _places.computeIfAbsent(word, key -> new ArrayList<>()).add(place));
				}
			}
		}
	}

	private void hidePersons(Collection<String> persons) {
		Set<String> words = new HashSet<>();
		for (String person : persons) {
			List<String> name = Stream.of(person.split("[\\s,]+")).filter(word -> WORD.matcher(word).find()).toList();
			name.forEach(word -> words.add(key(word)));
			if (name.size() > 1) {
				String last = name.get(name.size() - 1);
				String others = String.join(" ", name.subList(0, name.size() - 1));
				Stream.of(String.join(" ", name), last + ", " + others, last + " " + others).forEach(this::hide);
				// The name may be stored with the surname first.
				Stream.of(String.join(" ", name.subList(1, name.size())) + " " + name.get(0), name.get(0) + ", " + String.join(" ", name.subList(1, name.size()))).forEach(this::hide);
			}
		}
		_cells.replaceAll((cell, text) -> TO_PERSON.matcher(text).replaceAll(found -> Matcher.quoteReplacement(
			words.contains(key(found.group(1))) ? found.group().substring(0, found.group().length() - found.group(1).length()) + NAME : found.group())));
		for (int n = 0; n < _lines.size(); n++) {
			if (!_lines.get(n).cells().isEmpty() && PERSON.matcher(_cells.get(_lines.get(n).cells().get(0))).matches()) {
				hideAddress(n);
			}
		}
	}

	/**
	 * Hides the streets and the place below a name. They are one block: each is the first text of its line, begins where the name does, and is as
	 * far from the line before as the others. Any other line between them stays, since it may be what the document is called.
	 */
	private void hideAddress(int line) {
		List<Cell> address = new ArrayList<>();
		Line before = _lines.get(line);
		float left = before.cells().get(0).left();
		float distance = 0;
		for (int n = line + 1; n < Math.min(_lines.size(), line + 1 + ADDRESS); n++) {
			Line below = _lines.get(n);
			Cell cell = below.cells().get(0);
			float gap = below.y() - before.y();
			if (below.page() != before.page() || Math.abs(cell.left() - left) > PrintedLines.ALIGNED || gap > PrintedLines.LINE_GAP * below.height()
				|| distance > 0 && Math.abs(gap - distance) > PrintedLines.ALIGNED) {
				return;
			}
			distance = gap;
			before = below;
			Matcher place = PLACE.matcher(cell.text());
			if (place.matches() && !ValueParsers.isCurrencyOrUnit(place.group(1))) {
				address.add(cell);
				address.forEach(part -> _cells.put(part, ""));
				return;
			}
			if (STREET.matcher(cell.text()).matches()) {
				address.add(cell);
			}
		}
	}

	/** Hides a name wherever it is printed, also on several lines or only its beginning. */
	private void hide(String name) {
		List<String> words = Stream.of(name.strip().split("\\s+")).filter(word -> !word.isEmpty()).toList();
		Matcher first = OF_WORD.matcher(words.get(0));
		List<Place> places = first.find() ? _places.getOrDefault(first.group().toLowerCase(Locale.ROOT), List.of()) : List.of();
		if (places.isEmpty()) {
			return;
		}
		Pattern whole = pattern("", words, "");
		// Its first words at the end of a cell, by their number.
		List<Pattern> beginnings = IntStream.range(0, words.size()).mapToObj(count -> pattern("", words.subList(0, count), "\\s*$")).toList();
		for (Place place : places) {
			String text = whole.matcher(_cells.get(place.cell())).replaceAll(NAME);
			_cells.put(place.cell(), text);
			for (int count = words.size() - 1; count > 0; count--) {
				Matcher atEnd = beginnings.get(count).matcher(text);
				if (atEnd.find() && (goesOn(place.line() + 1, words.subList(count, words.size()), NAME_LINES - 1) || count >= BEGINNING && atEnd.start() == 0)) {
					_cells.put(place.cell(), text.substring(0, atEnd.start()) + NAME);
					break;
				}
			}
		}
	}

	/** Whether the line begins with the other words of a name, which are hidden then. */
	private boolean goesOn(int index, List<String> words, int lines) {
		if (lines == 0 || index >= _lines.size()) {
			return false;
		}
		for (Cell cell : _lines.get(index).cells()) {
			String text = _cells.get(cell);
			for (int count = words.size(); count > 0; count--) {
				boolean isAll = count == words.size();
				Matcher begin = pattern("^\\s*", words.subList(0, count), isAll ? "" : "\\s*$").matcher(text);
				if (begin.find() && (isAll || goesOn(index + 1, words.subList(count, words.size()), lines - 1))) {
					_cells.put(cell, text.substring(begin.end()));
					return true;
				}
			}
		}
		return false;
	}

	private static Pattern pattern(String before, List<String> words, String behind) {
		return Pattern.compile(before + "(?<![\\p{L}\\p{N}])" + words.stream().map(Pattern::quote).collect(Collectors.joining("\\s+")) + "(?![\\p{L}\\p{N}])" + behind,
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	// Texts

	private void collect(OfTable table) {
		List<String> paragraph = new ArrayList<>();
		Line before = null;
		for (Line line : _lines) {
			if (before != null && !isNext(before, line, paragraph) || table.rows().contains(line)) {
				addParagraph(paragraph);
				before = null;
			}
			if (table.rows().contains(line)) {
				continue;
			}
			if (line.cells().size() == 1) {
				paragraph.add(_cells.get(line.cells().get(0)));
				before = line;
				continue;
			}
			String left = null;
			for (Cell cell : line.cells()) {
				String text = masked(_cells.get(cell));
				boolean isText = WORD.matcher(text).find();
				if (isText) {
					addAll(text);
				}
				// An amount is beside its label in each document.
				String right = isText && !ValueParsers.isNumeric(cell.text()) ? text : null;
				if (left != null && right != null) {
					_texts.putIfAbsent(key(left) + BESIDE + key(right), new Text(shown(left).replaceFirst("\\s*:$", "") + ": " + shown(right), List.of(key(left), key(right))));
				}
				left = right;
			}
		}
		addParagraph(paragraph);
		table.columns().forEach(this::addColumn);
	}

	private void addColumn(Column column) {
		String header = masked(column.header());
		ofColumn(header, column.texts(), column.isUnclear()).forEach(_texts::putIfAbsent);
		if (column.read() == null) {
			_compared.add(key(header));
		} else {
			_read.put(key(header), ofColumn(header, column.read(), false));
		}
	}

	private static Map<String, Text> ofColumn(String header, Set<String> printed, boolean isUnclear) {
		String group = key(header) + OF_EACH;
		Map<String, String> texts = new LinkedHashMap<>();
		printed.stream().map(PrintedTexts::masked).filter(text -> WORD.matcher(text).find()).forEach(text -> texts.putIfAbsent(key(text), shown(text)));
		if (texts.size() > MAX_FEW) {
			return Map.of(group + ANY,
				new Text(shown(header) + ": " + texts.values().stream().limit(MAX_LISTED).collect(Collectors.joining(", ")) + more(texts.size(), MAX_LISTED), List.of()));
		}
		Map<String, Text> result = new LinkedHashMap<>();
		texts.forEach((key, text) -> result.put(group + key, new Text(shown(header) + ": " + text, List.of(), group, MAX_FEW, isUnclear)));
		return result;
	}

	/** Whether the line goes on with the running text of the lines before. */
	private static boolean isNext(Line before, Line line, List<String> paragraph) {
		return line.cells().size() == 1 && line.page() == before.page() && line.y() - before.y() <= PrintedLines.LINE_GAP * before.height()
			&& Math.abs(line.cells().get(0).left() - before.cells().get(0).left()) <= PrintedLines.ALIGNED
			&& (PrintedLines.isSentence(String.join(" ", paragraph)) || PrintedLines.isSentence(line.text())) && !before.text().matches("(?s).*[.:!?]\\s*");
	}

	private void addParagraph(List<String> paragraph) {
		String text = masked(String.join(" ", paragraph));
		paragraph.clear();
		addAll(text);
	}

	private void addAll(String text) {
		for (String sentence : PrintedLines.isSentence(text) ? SENTENCE_END.split(text) : new String[] { text }) {
			if (WORD.matcher(sentence).find()) {
				_texts.putIfAbsent(key(sentence), new Text(shown(sentence), List.of()));
			}
		}
	}

	/** The text with one mark for all numbers and days that follow each other. The currency and the S or H beside an amount stay: they say something. */
	private static String masked(String text) {
		String result = ValueParsers.withoutMonths(ValueParsers.withoutDays(text, NUMBER), NUMBER);
		result = MONTH.matcher(result).replaceAll(NUMBER);
		result = WITH_UNIT.matcher(result).replaceAll(" ");
		result = WITH_DIGIT.matcher(result).replaceAll(NUMBER);
		return NUMBERS.matcher(result).replaceAll(NUMBER).replaceAll("[\\s\u00a0\u202f]+", " ").strip();
	}

	private static String key(String text) {
		return text.toLowerCase(Locale.ROOT).replaceAll("[\\s:._\u2026]+$", "").replaceAll("\\s*[._\u2026]{4,}\\s*", " ").strip();
	}

	private static String shown(String text) {
		return text.replaceAll("[#" + NAME + "]", "\u2026");
	}

	// The rows of a script that does not say where they are from

	/**
	 * The lines whose texts are all in one of the lines the script has read. Of a line with others, such as a currency nothing was read from,
	 * those are hidden that were read.
	 */
	private OfTable ofResult(ParseResult result) {
		if (result.kind() != DocumentKind.ACCOUNT_STATEMENT && result.kind() != DocumentKind.ACCOUNT_EXPORT) {
			return OfTable.NONE;
		}
		List<String> read = result.transactions().stream().map(transaction -> Stream.concat(Stream.of(transaction.description()),
			transaction.postings().stream().flatMap(posting -> posting.bankAttributes().values().stream())).filter(String.class::isInstance).map(String::valueOf)
			.collect(Collectors.joining(" ")).replaceAll("\\s+", " ")).toList();
		Set<Line> rows = rows(_lines, read);
		_lines.stream().filter(line -> !rows.contains(line) && line.cells().stream().anyMatch(cell -> ValueParsers.isNumeric(cell.text()))).flatMap(line -> line.cells().stream())
			.filter(cell -> read.stream().anyMatch(text -> text.contains(cell.text().replaceAll("\\s+", " ").strip()))).forEach(cell -> _cells.put(cell, ""));
		return new OfTable(rows, List.of());
	}

	/** The lines all texts of which are in one of the rows, whatever their numbers and days are. */
	static Set<Line> rows(List<Line> lines, List<String> rows) {
		List<String> texts = rows.stream().map(row -> row.replaceAll("\\s+", " ")).toList();
		Set<Line> result = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Line line : lines) {
			List<String> words = line.cells().stream().map(cell -> cell.text().replaceAll("\\s+", " ").strip()).filter(text -> !text.isEmpty() && !ValueParsers.isNumeric(text)).toList();
			if (!words.isEmpty() && texts.stream().anyMatch(text -> words.stream().allMatch(text::contains))) {
				result.add(line);
			}
		}
		return result;
	}

}
