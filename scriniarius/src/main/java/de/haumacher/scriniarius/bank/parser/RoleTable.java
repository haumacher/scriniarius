/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;

/**
 * Block reading a table by the roles of its columns instead of the positions and exact texts of its
 * headers.
 *
 * <p>
 * A column is found by its header: each {@link Role} knows the usual texts, a script adds others. If
 * a table of holdings has headers nobody knows, its columns are found by the content: each security
 * has an ISIN, and quantity * price = value holds in the same three columns for all of them. What is
 * ambiguous is refused, never guessed.
 * </p>
 *
 * <p>
 * Printed runs belong to columns by their alignment: the column of a security or of a text reaches
 * from its left edge to the next column of numbers, a number belongs to the header it is aligned with
 * or is nearest to, and a unit to the number before it. So no script needs offsets in points.
 * </p>
 */
public final class RoleTable {

	/**
	 * What a column of a table means.
	 */
	public enum Role {

		/** The day of a line. */
		date(false, "Datum", "Buchung", "Buchungstag", "Buchungsdatum", "Valuta", "Wertstellung", "Tag"),

		/** A left-aligned text. */
		text(true, "Umsatzart", "Buchungstext", "Vorgang", "Verwendungszweck", "Bezeichnung", "Text"),

		/** The other side of a booking. */
		counterparty(true, "Auftraggeber/Empfänger", "Auftraggeber / Empfänger", "Empfänger/Auftraggeber",
			"Zahlungsempfänger", "Empfänger", "Auftraggeber", "Partner", "Name"),

		/** Name and identifiers of a security, usually on several lines. */
		security(true, "Wertpapier-Informationen", "Wertpapierinformationen", "Wertpapier", "Wertpapierbezeichnung",
			"Wertpapiername", "Gattung", "Gattungsbezeichnung", "Bezeichnung"),

		/** The number of shares. */
		quantity(false, "Depotbestand", "Bestand", "Stücke/Nominale", "Stück/Nominale", "Stück / Nominale", "Nominale",
			"Nominal", "Stücke", "Stück", "Stückzahl", "Anzahl", "Menge"),

		/** The price of a share. */
		price(false, "Kurs", "Kurs/Dev.kurs", "Kurs/Devisenkurs", "Einheitskurs", "Schlusskurs", "Preis", "Tageskurs"),

		/** Quantity * price. */
		value(false, "Kurswert", "Kurswert in EUR", "Marktwert", "Gegenwert", "Wert", "Wert in EUR", "Betrag", "Gesamt",
			"Umsatz", "Betrag in EUR", "Betrag EUR"),

		/** The balance of an account after the line. */
		balance(false, "Saldo", "Kontostand", "Neuer Saldo");

		final boolean _leftAligned;

		final List<String> _labels;

		Role(boolean leftAligned, String... labels) {
			_leftAligned = leftAligned;
			_labels = List.of(labels);
		}
	}

	/**
	 * A table that was read.
	 *
	 * @param rows
	 *        The rows over all pages: the texts of the cells by the name of the role, the lines of a
	 *        cell separated by a newline. An empty cell has no entry.
	 * @param total
	 *        The text of the number below the table that is the sum of the column {@link Role#value},
	 *        <code>null</code> if none is printed.
	 * @param byContent
	 *        Whether the columns were found by the content, because the headers are unknown.
	 */
	public record Table(List<Map<String, Object>> rows, String total, boolean byContent) {
		// Pure data.
	}

	/** The texts that start the first line below the rows of a table. */
	private static final List<String> END = List.of("Anzahl Posten", "Anzahl Positionen", "Übertrag", "Übertrag Kurswert",
		"Zwischensumme", "Summe", "Gesamt", "Gesamtkurswert", "Gesamtwert", "Gesamtsumme", "Depotwert", "Depot-Gesamtwert");

	private static final String NUMBER = "[+\\-]?\\s*(?:\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,\\d+)?";

	/** A number, possibly with a unit before or behind it. */
	private static final Pattern NUMERIC =
		Pattern.compile("(?:([A-Z]{3}|€)\\s*)?(" + NUMBER + ")[+\\-]?(?:\\s*(\\p{L}+|[€%*])\\.?)?");

	private static final Pattern DAY = Pattern.compile("\\d{1,2}\\.\\d{1,2}\\.(?:\\d{2}|\\d{4})?");

	private static final Pattern UNIT = Pattern.compile("[\\p{L}€%*]+\\.?");

	private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}|€");

	private static final Pattern ISIN = Pattern.compile("(?<![A-Z0-9])[A-Z]{2}[A-Z0-9]{9}\\d(?![A-Z0-9])");

	/** How far edges of aligned runs may differ. */
	private static final float ALIGNED = 3f;

	private static final BigDecimal CENT = new BigDecimal("0.01");

	private record Column(Role role, float left, float right) {
		// Pure data.
	}

	/** The part of a page a table covers: the columns, and the first line and the edge below the last one. */
	private record Part(PageText page, List<Column> columns, float top, float bottom) {
		// Pure data.
	}

	private record Line(PageText page, List<TextRun> runs) {

		float top() {
			return runs.get(0).y();
		}

		String text() {
			return String.join(" ", runs.stream().map(TextRun::text).toList());
		}
	}

	private record Number(TextRun run, BigDecimal value, boolean money) {
		// Pure data.
	}

	private record Triple(Number quantity, Number price, Number value) {

		boolean sameColumns(Triple other) {
			return aligned(quantity.run(), other.quantity.run()) && aligned(price.run(), other.price.run())
				&& aligned(value.run(), other.value.run());
		}
	}

	private RoleTable() {
		// Static functions only.
	}

	/**
	 * Reads a table that may continue on the following pages.
	 *
	 * @param regions
	 *        The part of each page to search the table in.
	 * @param roles
	 *        The columns to read, each with texts of its header in addition to the usual ones. The
	 *        first one starts a row: a line without a cell in it continues the row above.
	 * @return The table. A table without rows has none.
	 * @throws ParseBlockException
	 *         If there is no such table, or its columns are ambiguous.
	 */
	public static Table read(List<PageRegion> regions, Map<Role, ? extends Collection<String>> roles) {
		if (roles.isEmpty()) {
			throw new ParseBlockException("No roles given for the columns of a table");
		}
		List<Part> parts = new ArrayList<>();
		for (PageRegion region : regions) {
			Part part = byHeaders(region, roles);
			if (part != null) {
				parts.add(part);
			}
		}
		boolean byContent = parts.isEmpty();
		if (byContent) {
			parts = byContent(regions, roles);
		}

		Role key = roles.keySet().iterator().next();
		List<Map<String, String>> lines = new ArrayList<>();
		boolean valued = false;
		for (int n = 0; n < parts.size(); n++) {
			Part part = parts.get(n);
			for (List<TextRun> line : part.page().linesInRegion(area(part))) {
				Map<String, String> cells = cells(part.columns(), line);
				String start = cells.get(key.name());
				boolean word = start != null && !key._leftAligned && start.chars().noneMatch(Character::isDigit);
				boolean second = start == null && valued && cells.containsKey(Role.value.name());
				if (word || second) {
					// A word where a row starts with a number, or a second value without a new row: a closing
					// line with an unknown text.
					parts.set(n, new Part(part.page(), part.columns(), part.top(), line.get(0).y() - 1));
					break;
				}
				if (!cells.isEmpty()) {
					lines.add(cells);
					valued = cells.containsKey(Role.value.name()) || start == null && valued;
				}
			}
		}
		List<Map<String, Object>> rows = TableRows.merge(lines, key.name()).stream()
			.filter(row -> row.get(key.name()) != null).toList();

		if (byContent) {
			long securities = rows.stream().filter(row -> row.get(Role.security.name()) instanceof String text
				&& isins(text) == 1).count();
			if (securities != rows.size()) {
				throw notFound(roles, "not every row found by the content has one ISIN");
			}
		}
		return new Table(rows, roles.containsKey(Role.value) ? total(regions, parts, rows) : null, byContent);
	}

	private static java.awt.geom.Rectangle2D area(Part part) {
		return Region.builder().left(0f).top(part.top()).right(part.page().width()).bottom(part.bottom()).build();
	}

	private static ParseBlockException notFound(Map<Role, ?> roles, String reason) {
		return ParseBlockException.missing("Table not found: no line has headers for the columns " + roles.keySet() + ", and "
			+ reason);
	}

	// The table by its headers.

	private static Part byHeaders(PageRegion region, Map<Role, ? extends Collection<String>> roles) {
		List<List<TextRun>> lines = region.page().linesInRegion(region.area());
		for (int n = 0; n < lines.size(); n++) {
			List<TextRun> line = lines.get(n);
			float height = height(line);
			PageRegion header = band(region, line.get(0).y() - height / 2, line.get(0).y() + height);
			List<Column> columns = columns(header, roles);
			if (columns == null) {
				continue;
			}

			// More header lines: directly below, without any digit, and no start of a text column.
			int next = n + 1;
			float bottom = line.get(0).y() + height;
			while (next < lines.size() && lines.get(next).get(0).y() < bottom + 1.5f * height && headerLine(lines.get(next), columns)) {
				bottom = lines.get(next).get(0).y() + height(lines.get(next));
				next++;
			}
			return new Part(region.page(), columns, bottom + 1, end(region, lines, next, height));
		}
		return null;
	}

	private static PageRegion band(PageRegion region, float top, float bottom) {
		return PageRegion.of(region.page(), Double.valueOf(region.area().getMinX()), Double.valueOf(Math.max(0, top)),
			Double.valueOf(region.area().getMaxX()), Double.valueOf(bottom));
	}

	/** The columns of a header line from left to right, <code>null</code> if a role has none. */
	private static List<Column> columns(PageRegion header, Map<Role, ? extends Collection<String>> roles) {
		List<Column> result = new ArrayList<>();
		for (Map.Entry<Role, ? extends Collection<String>> entry : roles.entrySet()) {
			List<String> labels = new ArrayList<>(entry.getValue());
			labels.addAll(entry.getKey()._labels);
			// A header may refer to a footnote.
			labels.addAll(labels.stream().map(label -> label + "*").toList());
			TextRun found = null;
			for (TextRun label : Labels.all(header, labels)) {
				boolean taken = result.stream().anyMatch(column -> column.left() == label.x());
				if (!taken) {
					found = label;
					break;
				}
			}
			if (found == null) {
				return null;
			}
			result.add(new Column(entry.getKey(), found.x(), found.right()));
		}
		result.sort(Comparator.comparingDouble(Column::left));
		return result;
	}

	private static boolean headerLine(List<TextRun> line, List<Column> columns) {
		for (TextRun run : line) {
			if (run.text().isBlank() || run.text().chars().anyMatch(Character::isDigit)) {
				return false;
			}
			for (Column column : columns) {
				if (column.role()._leftAligned && Math.abs(column.left() - run.x()) < ALIGNED) {
					return false;
				}
			}
		}
		return true;
	}

	/** The edge below the rows: the closing line, a carry-over, or the small print of the footer. */
	private static float end(PageRegion region, List<List<TextRun>> lines, int start, float height) {
		for (int n = start; n < lines.size(); n++) {
			List<TextRun> line = lines.get(n);
			float y = line.get(0).y();
			boolean small = line.stream().anyMatch(run -> !run.text().isBlank() && run.h() < height * 0.8f);
			if (small || !Labels.all(band(region, y - 1, y + height(line)), END).isEmpty()) {
				return y - 1;
			}
		}
		return (float) region.area().getMaxY();
	}

	private static float height(List<TextRun> line) {
		float result = 1;
		for (TextRun run : line) {
			result = Math.max(result, run.h());
		}
		return result;
	}

	// The cells of a line.

	private static Map<String, String> cells(List<Column> columns, List<TextRun> line) {
		Map<String, String> cells = new LinkedHashMap<>();
		Column before = null;
		TextRun previous = null;
		for (TextRun run : line) {
			String text = run.text().strip();
			if (text.isEmpty() || run.right() < columns.get(0).left() - ALIGNED && !numeric(text)) {
				// Print on the edge of the paper.
				continue;
			}
			boolean unit = previous != null && numeric(previous.text()) && UNIT.matcher(text).matches()
				&& run.x() - previous.right() < 2 * run.h();
			Column column = unit ? before : column(columns, run, text);
			cells.merge(column.role().name(), text, (old, more) -> old + " " + more);
			before = column;
			previous = run;
		}
		return cells;
	}

	private static boolean numeric(String text) {
		return NUMERIC.matcher(text.strip()).matches() || DAY.matcher(text.strip()).matches();
	}

	private static Column column(List<Column> columns, TextRun run, String text) {
		// The text column the run starts in or behind, and the first column behind it.
		int textColumn = -1;
		int limit = columns.size();
		for (int n = 0; n < columns.size(); n++) {
			if (columns.get(n).role()._leftAligned) {
				if (run.x() >= columns.get(n).left() - ALIGNED) {
					textColumn = n;
				} else {
					limit = n;
					break;
				}
			}
		}
		List<Column> candidates = columns.subList(textColumn < 0 ? 0 : textColumn, Math.max(limit, 1));
		if (textColumn >= 0) {
			Column start = columns.get(textColumn);
			if (Math.abs(run.x() - start.left()) < ALIGNED || !numeric(text) || candidates.size() == 1) {
				return start;
			}
		}
		Column best = null;
		float distance = Float.MAX_VALUE;
		for (Column candidate : candidates) {
			float edge = Math.min(Math.abs(candidate.left() - run.x()), Math.abs(candidate.right() - run.right()));
			float gap = Math.max(0, Math.max(candidate.left() - run.right(), run.x() - candidate.right()));
			// Aligned runs first, then the nearest column.
			float current = edge < ALIGNED ? edge / 100 : 1 + gap + edge / 1000;
			if (current < distance) {
				best = candidate;
				distance = current;
			}
		}
		return best;
	}

	// The table by its content.

	private static List<Part> byContent(List<PageRegion> regions, Map<Role, ?> roles) {
		if (!roles.keySet().containsAll(List.of(Role.security, Role.quantity, Role.price, Role.value))
			|| roles.size() != 4) {
			throw notFound(roles, "only holdings of securities are found by their content");
		}
		List<Line> lines = new ArrayList<>();
		for (PageRegion region : regions) {
			for (List<TextRun> runs : region.page().linesInRegion(region.area())) {
				lines.add(new Line(region.page(), runs));
			}
		}
		List<Integer> securities = new ArrayList<>();
		for (int n = 0; n < lines.size(); n++) {
			if (isins(lines.get(n).text()) > 0) {
				securities.add(Integer.valueOf(n));
			}
		}

		// Per security the triples with quantity * price = value above or on the line of its ISIN.
		List<List<Triple>> triples = new ArrayList<>();
		int start = 0;
		for (Integer security : securities) {
			List<Triple> found = triples(lines.subList(start, security.intValue() + 1));
			if (!found.isEmpty()) {
				triples.add(found);
			}
			start = security.intValue() + 1;
		}
		if (triples.size() < 2) {
			throw notFound(roles, "fewer than two securities have numbers with quantity * price = value");
		}
		List<Triple> common = new ArrayList<>();
		for (Triple candidate : triples.get(0)) {
			if (triples.stream().allMatch(found -> found.stream().anyMatch(candidate::sameColumns))) {
				common.add(candidate);
			}
		}
		if (common.size() != 1) {
			throw notFound(roles, common.isEmpty() ? "no columns have quantity * price = value for all securities"
				: "several columns have quantity * price = value");
		}
		return parts(regions, lines, triples, common.get(0), securities);
	}

	private static List<Part> parts(List<PageRegion> regions, List<Line> lines, List<List<Triple>> triples, Triple common,
			List<Integer> securities) {
		Map<Role, Column> columns = new EnumMap<>(Role.class);
		for (List<Triple> found : triples) {
			Triple triple = found.stream().filter(common::sameColumns).findFirst().orElseThrow();
			extend(columns, Role.quantity, triple.quantity().run());
			extend(columns, Role.price, triple.price().run());
			extend(columns, Role.value, triple.value().run());
		}
		// The text with the ISIN, or its label before it.
		for (Integer security : securities) {
			for (TextRun run : lines.get(security.intValue()).runs()) {
				if (!run.text().isBlank() && !numeric(run.text())) {
					Column before = columns.get(Role.security);
					float left = before == null ? run.x() : Math.min(before.left(), run.x());
					columns.put(Role.security, new Column(Role.security, left, left));
					break;
				}
			}
		}
		List<Column> ordered = new ArrayList<>(columns.values());
		ordered.sort(Comparator.comparingDouble(Column::left));

		List<Part> result = new ArrayList<>();
		for (PageRegion region : regions) {
			// From the first quantity to the last ISIN of the page.
			Float top = null;
			Float bottom = null;
			for (int n = 0; n < lines.size(); n++) {
				Line line = lines.get(n);
				if (line.page() != region.page()) {
					continue;
				}
				if (top == null && line.runs().stream()
					.anyMatch(run -> number(run, null) != null && aligned(run, common.quantity().run()))
					&& cells(ordered, line.runs()).containsKey(Role.security.name())) {
					top = Float.valueOf(line.top());
				}
				if (securities.contains(Integer.valueOf(n))) {
					bottom = Float.valueOf(line.top() + height(line.runs()));
				}
			}
			if (top != null && bottom != null && bottom.floatValue() > top.floatValue()) {
				result.add(new Part(region.page(), ordered, top.floatValue() - 1, bottom.floatValue() + 1));
			}
		}
		return result;
	}

	private static void extend(Map<Role, Column> columns, Role role, TextRun run) {
		Column before = columns.get(role);
		columns.put(role, before == null ? new Column(role, run.x(), run.right())
			: new Column(role, Math.min(before.left(), run.x()), Math.max(before.right(), run.right())));
	}

	private static List<Triple> triples(List<Line> lines) {
		List<Number> numbers = new ArrayList<>();
		for (Line line : lines) {
			List<TextRun> runs = line.runs();
			for (int n = 0; n < runs.size(); n++) {
				Number number = number(runs.get(n), n + 1 < runs.size() ? runs.get(n + 1) : null);
				if (number != null && number.value().signum() != 0) {
					numbers.add(number);
				}
			}
		}
		List<Triple> result = new ArrayList<>();
		for (Number quantity : numbers) {
			if (quantity.money()) {
				continue;
			}
			for (Number price : numbers) {
				if (price == quantity || !price.money()) {
					continue;
				}
				BigDecimal product = quantity.value().multiply(price.value());
				BigDecimal tolerance = CENT.add(quantity.value().abs().multiply(new BigDecimal("0.0005")));
				for (Number value : numbers) {
					if (value != price && value != quantity && value.money()
						&& product.subtract(value.value()).abs().compareTo(tolerance) <= 0) {
						result.add(new Triple(quantity, price, value));
					}
				}
			}
		}
		return result;
	}

	private static Number number(TextRun run, TextRun next) {
		Matcher matcher = NUMERIC.matcher(run.text().strip());
		if (!matcher.matches()) {
			return null;
		}
		String unit = matcher.group(1) != null ? matcher.group(1) : matcher.group(3);
		if (unit == null && next != null) {
			unit = next.text().strip();
		}
		String digits = matcher.group(2).replaceAll("\\s+", "").replace(".", "").replace(',', '.');
		return new Number(run, new BigDecimal(digits), unit != null && CURRENCY.matcher(unit).matches());
	}

	private static boolean aligned(TextRun run, TextRun other) {
		return Math.abs(run.x() - other.x()) < ALIGNED || Math.abs(run.right() - other.right()) < ALIGNED;
	}

	private static int isins(String text) {
		int result = 0;
		Matcher matcher = ISIN.matcher(text);
		while (matcher.find()) {
			if (ValueParsers.isinValid(matcher.group())) {
				result++;
			}
		}
		return result;
	}

	// The total below the table.

	private static String total(List<PageRegion> regions, List<Part> parts, List<Map<String, Object>> rows) {
		BigDecimal sum = BigDecimal.ZERO;
		for (Map<String, Object> row : rows) {
			if (row.get(Role.value.name()) instanceof String text) {
				try {
					sum = sum.add(ValueParsers.number(text.lines().findFirst().orElse("")));
				} catch (ParseBlockException ex) {
					return null;
				}
			}
		}
		if (rows.isEmpty()) {
			return null;
		}
		Part last = parts.get(parts.size() - 1);
		boolean below = false;
		for (PageRegion region : regions) {
			for (List<TextRun> line : region.page().linesInRegion(region.area())) {
				if (region.page() == last.page() && line.get(0).y() >= last.bottom() - 1) {
					below = true;
				}
				if (!below) {
					continue;
				}
				for (int n = 0; n < line.size(); n++) {
					Number number = number(line.get(n), n + 1 < line.size() ? line.get(n + 1) : null);
					if (number != null && number.money() && number.value().compareTo(sum) == 0) {
						String text = line.get(n).text().strip();
						return NUMBER_ONLY.matcher(text).matches() ? text + " " + line.get(n + 1).text().strip() : text;
					}
				}
			}
		}
		return null;
	}

	private static final Pattern NUMBER_ONLY = Pattern.compile(NUMBER);
}
