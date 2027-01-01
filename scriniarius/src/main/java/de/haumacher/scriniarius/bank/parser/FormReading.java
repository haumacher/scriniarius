/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.PrintedTexts.OfTable;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;

/**
 * What a {@link FormScript} has read of a document: each entry of the form by itself, with its value or the reason why there is none.
 *
 * @param kind
 *        What the document is.
 * @param entries
 *        The entries the script gives, by their names, in its order. Not the entries of lists.
 * @param lists
 *        The rows of the lists the form has (<code>lines</code>, <code>positions</code>), each with its entries by their names, and under
 *        <code>parts</code> the entries of each settlement that are not the same for all.
 * @param columns
 *        The headers of the table of a list, by which its rows have their texts.
 * @param leftOut
 *        Lines of the table of a list that were taken for no row though they have an amount.
 * @param mistakes
 *        What is wrong with the script whatever the document says.
 * @param leftBehind
 *        What says that the document has more settlements or lines than were read, <code>null</code> if nothing does.
 * @param table
 *        What was read of the table of a list.
 */
public record FormReading(DocumentKind kind, Map<String, Entry> entries, Map<String, List<Map<String, Entry>>> lists, List<String> columns, List<String> leftOut,
		List<String> mistakes, String leftBehind, OfTable table) {

	/** How many rows with the same problem are named. */
	private static final int MAX_NAMED = 3;

	/** How many rows of a table the author is shown. */
	private static final int MAX_ROWS = 6;

	private static final int MAX_VALUE = 100;

	private static final int MAX_CELL = 40;

	/**
	 * An entry.
	 *
	 * @param value
	 *        The value of the type the entry has, <code>null</code> if there is none.
	 * @param problem
	 *        Why there is no value, <code>null</code> if there is one or the script gives none. It may quote the document.
	 * @param isMissing
	 *        Whether the document does not have what the script searches. That is no error: it may not state it.
	 */
	public record Entry(Object value, String problem, boolean isMissing) {

		static final Entry EMPTY = new Entry(null, null, true);

		/** Whether something was found that is not what it should be, or the expression is wrong. */
		public boolean isError() {
			return problem != null && !isMissing;
		}
	}

	/** What stands in a form that no script has read. */
	public static FormReading of(DocumentKind kind, Map<String, Entry> entries, Map<String, List<Map<String, Entry>>> lists) {
		return new FormReading(kind, entries, lists, List.of(), List.of(), List.of(), null, OfTable.NONE);
	}

	/** The value of an entry, <code>null</code> if there is none. */
	public Object value(String name) {
		Entry entry = entries.get(name);
		return entry == null ? null : entry.value();
	}

	/** The rows of a list with the values they have, <code>null</code> if there is no such list. */
	public List<Map<String, Object>> rows(String list) {
		List<Map<String, Entry>> rows = lists.get(list);
		return rows == null ? null : rows.stream().map(row -> {
			Map<String, Object> values = new LinkedHashMap<>();
			row.forEach((name, entry) -> values.put(name, entry.value()));
			return values;
		}).toList();
	}

	/** This reading with a value for an entry, in all rows of its list or in all parts. */
	FormReading with(String name, Object value) {
		Entry entry = new Entry(value, null, false);
		int dot = name.indexOf('.');
		String list = dot >= 0 ? name.substring(0, dot) : lists.containsKey(FormReader.PARTS) ? FormReader.PARTS : null;
		Map<String, Entry> changed = new LinkedHashMap<>(entries);
		Map<String, List<Map<String, Entry>>> changedLists = new LinkedHashMap<>(lists);
		if (list == null) {
			changed.put(name, entry);
		} else {
			changedLists.computeIfPresent(list, (key, rows) -> rows.stream().map(row -> {
				Map<String, Entry> changedRow = new LinkedHashMap<>(row);
				changedRow.put(name.substring(dot + 1), entry);
				return changedRow;
			}).toList());
		}
		return new FormReading(kind, changed, changedLists, columns, leftOut, mistakes, leftBehind, table);
	}

	/** What went wrong, by the name of the entry; one of a list is named with the list: <code>lines.amount</code>. */
	public Map<String, String> errors() {
		Map<String, String> result = new LinkedHashMap<>();
		entries.forEach((name, entry) -> {
			if (entry.isError()) {
				result.put(name, entry.problem());
			}
		});
		lists.forEach((list, rows) -> {
			Map<String, Map<String, List<Integer>>> ofRows = new LinkedHashMap<>();
			for (int n = 0; n < rows.size(); n++) {
				Integer number = Integer.valueOf(n + 1);
				rows.get(n).forEach((name, entry) -> {
					if (entry.isError()) {
						ofRows.computeIfAbsent(list.equals(FormReader.PARTS) ? name : list + "." + name, key -> new LinkedHashMap<>()).computeIfAbsent(entry.problem(), key -> new ArrayList<>()).add(number);
					}
				});
			}
			ofRows.forEach((name, problems) -> result.put(name, problems.entrySet().stream().limit(MAX_NAMED).map(problem -> rows(problem.getValue(), rows.size()) + problem.getKey())
				.collect(Collectors.joining("; ")) + (problems.size() > MAX_NAMED ? "; and more" : "")));
		});
		return result;
	}

	/** Which rows a problem is about. */
	private static String rows(List<Integer> numbers, int all) {
		return numbers.size() == all && all > 1 ? "all rows: " : (numbers.size() == 1 ? "row " : "rows ")
			+ numbers.stream().limit(MAX_NAMED).map(String::valueOf).collect(Collectors.joining(", ")) + (numbers.size() > MAX_NAMED ? " and more: " : ": ");
	}

	/** All that says why entries have no value. */
	List<String> problems() {
		List<String> result = new ArrayList<>(mistakes);
		entries.forEach((name, entry) -> {
			if (entry.problem() != null) {
				result.add(name + ": " + entry.problem());
			}
		});
		errors().forEach((name, problem) -> {
			if (!entries.containsKey(name)) {
				result.add(name + ": " + problem);
			}
		});
		return result;
	}

	/**
	 * Whether the script is one for this document: it has read at least half of what a document of the kind must state. Otherwise the
	 * document is another one, whatever its signature says.
	 */
	boolean fits() {
		List<String> mandatory = FormReader.mandatoryEntries(kind);
		long read = mandatory.stream().filter(this::isRead).count();
		return 2 * read >= mandatory.size() && read > 0;
	}

	/**
	 * This reading, where each entry that is empty in all of the given readings is an error: the script searches for something none of the
	 * documents has.
	 */
	FormReading withoutUseless(List<FormReading> all) {
		Map<String, Entry> checked = new LinkedHashMap<>();
		entries.forEach((name, entry) -> checked.put(name, all.stream().allMatch(reading -> reading.isEmpty(name)) ? useless(entry) : entry));
		Map<String, List<Map<String, Entry>>> checkedLists = new LinkedHashMap<>();
		lists.forEach((list, rows) -> {
			List<Map<String, Entry>> checkedRows = new ArrayList<>();
			for (Map<String, Entry> row : rows) {
				Map<String, Entry> checkedRow = new LinkedHashMap<>();
				row.forEach((name, entry) -> checkedRow.put(name,
					all.stream().flatMap(reading -> reading.lists.getOrDefault(list, List.of()).stream()).allMatch(other -> isEmpty(other.get(name))) ? useless(entry) : entry));
				checkedRows.add(checkedRow);
			}
			checkedLists.put(list, checkedRows);
		});
		return new FormReading(kind, checked, checkedLists, columns, leftOut, mistakes, leftBehind, table);
	}

	private static Entry useless(Entry entry) {
		// What is empty and could have something is no error.
		return entry.isError() || entry.problem() == null ? entry : new Entry(null, entry.problem() + ". No document has it: find it otherwise, or leave out this entry", false);
	}

	private boolean isEmpty(String name) {
		return isEmpty(entries.get(name));
	}

	private static boolean isEmpty(Entry entry) {
		return entry == null || entry.value() == null && !entry.isError();
	}

	/** What the script has read of several documents, for its author: a line for each entry with its value or its error. */
	static String table(List<FormReading> readings) {
		StringBuilder result = new StringBuilder();
		Set<String> names = new LinkedHashSet<>();
		readings.forEach(reading -> names.addAll(reading.entries.keySet()));
		readings.forEach(reading -> FormReader.mandatoryEntries(reading.kind).stream().filter(name -> !reading.isRead(name) && !reading.isOfPart(name)).forEach(names::add));
		for (String name : names) {
			result.append("- ").append(name).append(':').append(ofAll(readings.stream().map(reading -> reading.text(name)).toList())).append('\n');
		}
		for (int n = 0; n < readings.size(); n++) {
			FormReading reading = readings.get(n);
			String of = readings.size() == 1 ? "" : " of [" + (n + 1) + "]";
			reading.lists.forEach((list, rows) -> {
				List<String> cells = rows.isEmpty() ? List.of() : List.copyOf(rows.get(0).keySet());
				result.append("- ").append(list).append(of).append(": ").append(rows.size()).append(rows.size() == 1 ? " row" : " rows");
				if (!reading.columns.isEmpty()) {
					result.append(", a $row has: ").append(String.join(", ", reading.columns));
				}
				result.append("\n  | ").append(String.join(" | ", cells)).append('\n');
				for (int row = 0; row < Math.min(rows.size(), MAX_ROWS); row++) {
					Map<String, Entry> entries = rows.get(row);
					result.append("  ").append(row + 1).append(" | ").append(cells.stream().map(name -> entries.get(name)).map(entry -> entry.isError() ? "ERROR" : entry.value() == null ? "-" : text(entry, MAX_CELL))
						.collect(Collectors.joining(" | "))).append('\n');
				}
				if (rows.size() > MAX_ROWS) {
					result.append("  and ").append(rows.size() - MAX_ROWS).append(" more\n");
				}
			});
			reading.errors().forEach((name, problem) -> {
				if (!reading.entries.containsKey(name)) {
					result.append("  ").append(name).append(of).append(": ERROR ").append(problem).append('\n');
				}
			});
			if (!reading.leftOut.isEmpty()) {
				result.append("  Printed in the table").append(of).append(" and taken for no row: ")
					.append(reading.leftOut.stream().limit(MAX_ROWS).map(line -> "'" + shorten(line, MAX_VALUE) + "'").collect(Collectors.joining(", "))).append('\n');
			}
		}
		return result.toString().stripTrailing();
	}

	/**
	 * A value two scripts read differently in the same document.
	 *
	 * @param entry
	 *        Its name, with that of its list for the cell of a row.
	 * @param number
	 *        That of the row or the part, 0 for an entry of the document.
	 * @param isPart
	 *        Whether it is about one of several settlements.
	 * @param before
	 *        <code>null</code> if there was none. For a list, the number of its rows.
	 * @param after
	 *        The same for the other script.
	 * @param text
	 *        All of it for the assistant.
	 */
	public record Difference(String entry, int number, boolean isPart, Object before, Object after, String text) {
		// Pure data.
	}

	/** What two scripts read differently in the same document. Empty if nothing is different. */
	static List<Difference> differences(FormReading before, FormReading after) {
		List<Difference> result = new ArrayList<>();
		Set<String> names = new LinkedHashSet<>(before.entries.keySet());
		names.addAll(after.entries.keySet());
		for (String name : names) {
			if (!isSame(before.entries.get(name), after.entries.get(name))) {
				result.add(new Difference(name, 0, false, before.value(name), after.value(name), name + ": " + before.text(name) + " -> " + after.text(name)));
			}
		}
		Set<String> lists = new LinkedHashSet<>(before.lists.keySet());
		lists.addAll(after.lists.keySet());
		for (String list : lists) {
			List<Map<String, Entry>> former = before.lists.getOrDefault(list, List.of());
			List<Map<String, Entry>> now = after.lists.getOrDefault(list, List.of());
			if (former.size() != now.size()) {
				result.add(new Difference(list, 0, false, Integer.valueOf(former.size()), Integer.valueOf(now.size()), list + ": " + former.size() + " -> " + now.size()));
				continue;
			}
			boolean isPart = list.equals(FormReader.PARTS);
			Map<String, List<Difference>> changed = new LinkedHashMap<>();
			for (int n = 0; n < now.size(); n++) {
				Set<String> cells = new LinkedHashSet<>(former.get(n).keySet());
				cells.addAll(now.get(n).keySet());
				for (String name : cells) {
					Entry first = former.get(n).get(name);
					Entry second = now.get(n).get(name);
					if (!isSame(first, second)) {
						String entry = isPart ? name : list + "." + name;
						changed.computeIfAbsent(name, key -> new ArrayList<>()).add(new Difference(entry, n + 1, isPart, first == null ? null : first.value(), second == null ? null : second.value(),
							entry + (isPart ? ", part " : ", row ") + (n + 1) + ": " + text(first, MAX_VALUE) + " -> " + text(second, MAX_VALUE)));
					}
				}
			}
			changed.values().forEach(result::addAll);
		}
		return result;
	}

	/** The differences for the assistant, a line for each. Of a column with many of them, it says how many more there are. */
	static List<String> changes(FormReading before, FormReading after) {
		List<String> result = new ArrayList<>();
		differences(before, after).stream().collect(Collectors.groupingBy(Difference::entry, LinkedHashMap::new, Collectors.mapping(Difference::text, Collectors.toList()))).values().forEach(rows -> {
			result.addAll(rows.subList(0, Math.min(rows.size(), MAX_NAMED)));
			if (rows.size() > MAX_NAMED) {
				result.add("and " + (rows.size() - MAX_NAMED) + " more of these");
			}
		});
		return result;
	}

	/** Whether both have the same value. Why there is none says nothing about the document. */
	private static boolean isSame(Entry first, Entry second) {
		boolean isError = first != null && first.isError();
		return isError == (second != null && second.isError()) && compared(first).equals(compared(second));
	}

	private static String compared(Entry entry) {
		return entry == null || entry.value() == null ? "" : text(entry.value() instanceof BigDecimal number ? number.stripTrailingZeros() : entry.value());
	}

	/** Said once if it is the same for all documents. */
	private static String ofAll(List<String> texts) {
		if (texts.stream().distinct().count() == 1) {
			return " " + texts.get(0);
		}
		StringBuilder result = new StringBuilder();
		for (int n = 0; n < texts.size(); n++) {
			result.append(" [").append(n + 1).append("] ").append(texts.get(n));
		}
		return result.toString();
	}

	private String text(String name) {
		Entry entry = entries.get(name);
		boolean isMissing = (entry == null || !entry.isError()) && missing().contains(name);
		if (isMissing) {
			boolean isForeign = name.equals(FormReader.GROSS) && isRead(FormReader.ORIGINAL_AMOUNT);
			return "ERROR missing" + (entry == null || entry.problem() == null ? "" : ": " + entry.problem())
				+ (isForeign ? ". It is calculated if originalAmount is in another currency and exchangeRate is read" : "");
		}
		return (entry == null || entry.value() == null && !entry.isError()) && name.equals(FormReader.GROSS) && isConverted() ? "calculated from net and charges, since originalAmount is in another currency" : text(entry, MAX_VALUE);
	}

	/** Whether the gross amount follows from one in another currency and the exchange rate. */
	private boolean isConverted() {
		return Stream.of(FormReader.ORIGINAL_AMOUNT, FormReader.ORIGINAL_CURRENCY, FormReader.EXCHANGE_RATE).allMatch(this::isRead);
	}

	private static String text(Entry entry, int length) {
		if (entry == null || entry.value() == null) {
			return entry != null && entry.isError() ? "ERROR " + entry.problem() : "empty" + (entry == null || entry.problem() == null ? "" : ", " + entry.problem());
		}
		return shorten(text(entry.value()), length);
	}

	private static String text(Object value) {
		return switch (value) {
			case BigDecimal number -> number.toPlainString();
			case List<?> charges -> charges.isEmpty() ? "none" : charges.stream().map(FormReading::text).collect(Collectors.joining(", "));
			case Map<?, ?> charge -> charge.get("kind") + (Boolean.TRUE.equals(charge.get("received")) ? " received '" : " '") + charge.get("label") + "' " + text(charge.get("amount"))
				+ (charge.get(FormReader.ORIGINAL_AMOUNT) == null ? "" : " (" + charge.get(FormReader.ORIGINAL_CURRENCY) + " " + text(charge.get(FormReader.ORIGINAL_AMOUNT)) + ")");
			default -> String.valueOf(value);
		};
	}

	private static String shorten(String text, int length) {
		return text.length() <= length ? text : text.substring(0, length) + "\u2026";
	}

	private boolean isRead(String name) {
		return switch (name) {
			case FormReader.SECURITY -> isRead("isin") || isRead("wkn");
			case FormReader.LINES, FormReader.POSITIONS -> lists.get(name) != null;
			default -> value(name) != null || isOfPart(name) && lists.get(FormReader.PARTS).stream().anyMatch(part -> part.containsKey(name) && part.get(name).value() != null);
		};
	}

	/** Whether the entry has a value anywhere, one of a list in any of its rows. */
	boolean hasValue(String name) {
		int dot = name.indexOf('.');
		return dot < 0 ? isRead(name) : lists.getOrDefault(name.substring(0, dot), List.of()).stream().map(row -> row.get(name.substring(dot + 1)))
			.anyMatch(entry -> entry != null && entry.value() != null);
	}

	/** Whether the script reads the entry for each part. */
	private boolean isOfPart(String name) {
		List<Map<String, Entry>> parts = lists.get(FormReader.PARTS);
		return parts != null && !parts.isEmpty() && (name.equals(FormReader.SECURITY) ? isOfPart("isin") || isOfPart("wkn") : parts.get(0).containsKey(name));
	}

	/** The entries a document of the kind has to state and the script does not give or does not find. */
	Set<String> missing() {
		return FormReader.mandatoryEntries(kind).stream().filter(name -> !isRead(name) && !name.equals(FormReader.CHARGES))
			.filter(name -> !name.equals(FormReader.GROSS) || !isConverted()).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** The names of all entries that have a value wherever they are searched, and none of the lists has a row without it. */
	Set<String> read() {
		Set<String> result = new LinkedHashSet<>();
		entries.forEach((name, entry) -> {
			if (entry.value() != null) {
				result.add(name);
			}
		});
		lists.forEach((list, rows) -> {
			if (!rows.isEmpty()) {
				result.add(list);
				rows.get(0).keySet().stream().filter(name -> rows.stream().allMatch(row -> row.get(name).value() != null)).forEach(name -> result.add(list + "." + name));
			}
		});
		return result;
	}

}
