/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

import junit.framework.TestCase;

/**
 * Reads tables that are made at random and compares the rows with those they were made of. The same number always gives the same table.
 *
 * <p>
 * What varies is how a bank prints a table, not what it says: the distances of lines and columns, whether texts touch each other, second
 * headers below the first ones, blanks nobody sees, marks of footnotes, balances and carry-overs between the rows, another table below the last
 * balance, the foot of the page and the small print behind the table.
 * </p>
 */
public class TestGeneratedTables extends TestCase {

	private static final int TABLES = 300;

	private static final String[] WORDS = { "Beispiel", "Karte", "Dauerauftrag", "Muster", "Werke", "GmbH", "Miete", "Strom", "Laden", "Nord", "an", "von", "Kunde" };

	/** Texts with something that looks like the end of a value. */
	private static final String[] TRICKY = { "2,125Pzt Zins", "8x Abo", "Ref 731K58", "EUR 12,50", "12,50", "1.234,00 EUR", "Anteil 12,50 EUR", "520E318", "XX12TEST0001", "20 Stück" };

	/** A table, and the rows it was made of. */
	private static final class Table {

		private final Random _random;

		/** For what does not belong to the rows, so that it does not change them. */
		private final Random _noise;

		private final ArtificialPdf _pdf = new ArtificialPdf();

		private final List<Map<String, String>> _rows = new ArrayList<>();

		private final List<String> _headers = new ArrayList<>(List.of("Tag", "Vorgang", "Betrag"));

		private final float _size;

		private final float _close;

		private final float _apart;

		private final float _first;

		private final float _second;

		private final float _right;

		private final boolean _isStacked;

		/** Whether there is a column with a second day beside the first one. */
		private final boolean _isBeside;

		private final String _year;

		private final float _third;

		private final boolean _hasEmpty;

		private final boolean _isGlued;

		private final boolean _isRepeated;

		private final float _offset;

		/** What the amounts end with. */
		private final List<String> _signs;

		private float _y = 60;

		/** Whether the rows are securities with their units and values, not payments. */
		private final boolean _isHoldings;

		/** Whether the units are printed before the name, which may touch them. */
		private final boolean _isNumberFirst;

		/** Whether there are balances between the rows, and carry-overs at the edges of the pages. */
		private final boolean _hasBalances;

		private int _sum;

		Table(int seed, boolean isHoldings) {
			_isHoldings = isHoldings;
			_random = new Random(seed * 7919L);
			_noise = new Random(seed * 104729L);
			_hasBalances = !isHoldings && _noise.nextInt(3) == 0;
			_isNumberFirst = isHoldings && chance(2);
			_size = 7 + _random.nextInt(4);
			_close = _size * between(1.15f, 1.5f);
			_apart = _close * (chance(4) ? 1 : between(1.45f, 2.2f));
			_isStacked = chance(2);
			_isBeside = !isHoldings && !_isStacked && chance(3);
			_year = List.of("2031", "2031", "31", "").get(_random.nextInt(4));
			_hasEmpty = chance(4);
			_isGlued = chance(2);
			_isRepeated = chance(2);
			_first = between(40, 70);
			_pdf.size(_size);
			float apart = _pdf.widthOf(isHoldings ? "1.234,5" : "01.02." + _year) + (_isGlued ? between(0.1f, 1.1f) : chance(2) ? between(2, 5) : between(20, 40));
			_third = _first + apart;
			_second = _isBeside ? _third + apart : _third;
			_right = between(480, 540);
			// A header may stand a little beside its column.
			_offset = between(-1.5f, 1.5f);
			_signs = List.of(List.of("", "-"), List.of(" H", " S"), List.of(""), List.of(" EUR"), List.of("+", "-")).get(_random.nextInt(5));
			if (isHoldings) {
				_headers.clear();
				_headers.addAll(List.of("Papier", _isNumberFirst ? "Stk" : "Menge", "Preis", "Wert"));
			} else if (_isStacked) {
				_headers.add("Val");
			} else if (_isBeside) {
				_headers.add("Wert");
			}
			Collections.shuffle(_headers, _random);
			make();
		}

		private boolean chance(int of) {
			return _random.nextInt(of) == 0;
		}

		private float between(float low, float high) {
			return low + _random.nextFloat() * (high - low);
		}

		private String day() {
			return String.format("%02d.%02d.", 1 + _random.nextInt(28), 1 + _random.nextInt(12)) + _year;
		}

		private String amount() {
			String digits = String.format("%d,%02d", 1 + _random.nextInt(999), _random.nextInt(100));
			return (chance(4) ? "1." + "0".repeat(6 - digits.length()) + digits : digits) + _signs.get(_random.nextInt(_signs.size()));
		}

		private String text() {
			StringBuilder result = new StringBuilder(WORDS[_random.nextInt(10)]);
			for (int n = _random.nextInt(4); n > 0; n--) {
				result.append(' ').append(WORDS[_random.nextInt(WORDS.length)]);
			}
			return result.toString();
		}

		private void headers() {
			if (_isHoldings && _isNumberFirst) {
				_pdf.size(_size).text(_first, _y, "Stk").text(_third + _offset, _y, "Papier").right(_right - 80, _y, "Preis").right(_right, _y, "Wert");
				_y += _apart;
				return;
			}
			if (_isHoldings) {
				_pdf.size(_size).text(_first, _y, "Papier").right(_right - 160, _y, "Menge").right(_right - 80, _y, "Preis").right(_right, _y, "Wert");
				_y += _apart;
				return;
			}
			_pdf.size(_size).text(_first, _y, "Tag");
			if (_isBeside) {
				_pdf.text(_third + _offset, _y, "Wert");
			}
			_pdf.text(_second + _offset + (_second - _first < 50 ? 2 : 0), _y, "Vorgang").right(_right, _y, "Betrag");
			if (_hasEmpty) {
				_pdf.text(_second + 130, _y, "Notiz");
			}
			if (_isStacked) {
				_pdf.text(_first, _y += _close, "Val");
			}
			_y += _apart;
		}

		private void make() {
			_pdf.size(_size).text(_first, _y, "Beispielbank");
			_y += 40;
			headers();
			int pages = 1 + _random.nextInt(3);
			for (int page = 1; page <= pages; page++) {
				int rows = 1 + _random.nextInt(6);
				if (_hasBalances && (page == 1 || _noise.nextBoolean())) {
					balance(page == 1 ? "Alter Saldo" : List.of("Übertrag", "Zwischensaldo").get(_noise.nextInt(2)));
				}
				for (int n = 0; n < rows && _y < 560; n++) {
					row(n == rows - 1 && page < pages && _isRepeated && chance(2));
					if (_hasBalances && !_isContinued && n < rows - 1 && _noise.nextInt(3) == 0) {
						balance("Tagessaldo");
					}
				}
				if (_hasBalances && page < pages && !_isContinued && _noise.nextBoolean()) {
					balance(List.of("Übertrag", "Zwischensaldo").get(_noise.nextInt(2)));
				}
				if (_isHoldings && page == pages && _rows.size() > 1 && chance(2)) {
					_pdf.size(_size).text(_first + 60, _y, "Alles zusammen").right(_right, _y, String.format("%d,00", _sum));
				} else if (page == pages && (chance(2) || _hasBalances)) {
					balance("Neuer Saldo");
					if (!_isHoldings && _noise.nextInt(2) == 0) {
						explanation();
					}
				}
				if (!_isContinued) {
					foot(page);
					if (page < pages) {
						next();
					}
				}
				_isContinued = false;
			}
			if (chance(2)) {
				_pdf.newPage();
				_y = 50;
				print(20);
			}
		}

		private void balance(String name) {
			_pdf.size(_size).text(_second, _y, name).right(_right, _y, "1.000,00");
			_y += _apart;
		}

		/**
		 * Another table that explains what was booked: also days at the left edge and amounts at the right one, but no headers. An amount is
		 * beside the day, or below it, and a sum and a list of something else may follow.
		 */
		private void explanation() {
			_y += _apart * 2 * _noise.nextFloat();
			if (_noise.nextBoolean()) {
				_pdf.text(_first, _y, "Abrechnung der Zinsen" + (_noise.nextBoolean() ? " Vertrag 4711 0815" : ""));
				_y += _apart;
			}
			boolean isPeriod = _noise.nextBoolean();
			boolean isBelow = _noise.nextBoolean();
			float middle = Math.max(_second, _first + 110);
			for (int n = 1 + _noise.nextInt(4); n > 0 && _y < 640; n--) {
				String day = String.format("01.%02d.", n) + _year;
				_pdf.text(_first, _y, isPeriod ? day + List.of(" - ", " bis ").get(_noise.nextInt(2)) + String.format("28.%02d.", n) + _year : day);
				for (int detail = isBelow ? 1 + _noise.nextInt(2) : 1; detail > 0; detail--) {
					_y += isBelow ? _close : 0;
					_pdf.text(isBelow ? _second : middle, _y, "Habenzins").right(_right - 90, _y, "1,25 %").right(_right, _y, String.format("%d,%02d", n, 10 + _noise.nextInt(90)));
				}
				_y += _apart;
			}
			if (_noise.nextBoolean()) {
				_pdf.text(_second, _y, "Zinsen").right(_right, _y, "7,11");
				_y += _apart;
			}
			if (_noise.nextBoolean()) {
				_y += _apart * _noise.nextFloat();
				for (String limit : List.of("Rahmen", "Verfügbar")) {
					_pdf.text(_first, _y, limit).right(_noise.nextBoolean() ? _right : _second + 100, _y, "2.500,00");
					_y += _close;
				}
			}
		}

		/** Prints a text, sometimes with a blank in it that nobody sees. */
		private void print(float x, float y, String text) {
			int index = text.length() < 2 ? 0 : 1 + _noise.nextInt(text.length() - 1);
			if (index == 0 || _noise.nextInt(4) > 0 || text.charAt(index) == ' ' || text.charAt(index - 1) == ' ') {
				_pdf.text(x, y, text);
				return;
			}
			float left = x + _pdf.widthOf(text.substring(0, index));
			if (_noise.nextBoolean()) {
				_pdf.text(x, y, text).text(left - _noise.nextFloat() * 2, y, " ");
			} else {
				_pdf.joined(x, y, text.substring(0, index), left + _noise.nextFloat() * 0.06f * _size, text.substring(index));
			}
		}

		/** Prints an amount, sometimes with the mark of a footnote. */
		private void amount(String amount) {
			print(_right - _pdf.widthOf(amount), _y, amount);
			if (_noise.nextInt(5) == 0) {
				_pdf.size(_size * 0.6f).text(_right + 0.3f * _noise.nextFloat(), _y - _size * (0.2f + 0.3f * _noise.nextFloat()), String.valueOf(1 + _noise.nextInt(12))).size(_size);
			}
		}

		/** Whether the last row of a page goes on below the headers of the next one. */
		private boolean _isContinued;

		private void next() {
			_pdf.newPage();
			_y = 60;
			if (_isRepeated) {
				headers();
			}
		}

		/** A security: its name on several lines, and the numbers beside the first one. */
		private void holding() {
			int lines = 1 + _random.nextInt(3);
			List<String> texts = new ArrayList<>(List.of(text()));
			while (texts.size() < lines) {
				texts.add(chance(3) ? TRICKY[_random.nextInt(TRICKY.length)] : text());
			}
			int value = 10 + _random.nextInt(900);
			_sum += value;
			String units = _isNumberFirst ? String.format("1.%03d,%d", 100 + _random.nextInt(900), _random.nextInt(10)) : String.valueOf(1 + _random.nextInt(90));
			String price = String.format("%d,%02d", 1 + _random.nextInt(99), _random.nextInt(100));
			_pdf.size(_size).right(_right - 80, _y, price).right(_right, _y, value + ",00");
			float left = _isNumberFirst ? _third : _first;
			boolean isJoined = _isNumberFirst && chance(3);
			if (isJoined) {
				_pdf.joined(_first, _y, units, left, texts.get(0));
			} else if (_isNumberFirst) {
				_pdf.text(_first, _y, units);
			} else {
				_pdf.right(_right - 160, _y, units);
			}
			for (int n = 0; n < lines; n++) {
				_y += n == 0 ? 0 : _close * between(0.97f, 1.03f);
				if (n > 0 || !isJoined) {
					print(left, _y, texts.get(n));
				}
			}
			_y += _apart * between(0.97f, 1.03f);
			_rows.add(new LinkedHashMap<>(Map.of("Papier", String.join("\n", texts), _isNumberFirst ? "Stk" : "Menge", units, "Preis", price, "Wert", value + ",00")));
		}

		private void row(boolean isContinued) {
			if (_isHoldings) {
				holding();
				return;
			}
			int lines = List.of(1, 2, 3, 5).get(_random.nextInt(4));
			List<String> days = new ArrayList<>(List.of(day()));
			List<String> texts = new ArrayList<>();
			for (int n = 0; n < lines; n++) {
				texts.add(n > 0 && chance(3) ? TRICKY[_random.nextInt(TRICKY.length)] : text());
			}
			if (_isStacked && lines > 1) {
				days.add(day());
			}
			if (_hasEmpty && lines > 1) {
				texts.set(1, "Ein langer Text der weit unter die leere Spalte daneben reicht");
			}
			String wert = _isBeside ? day() : null;
			String amount = amount();
			if (_isGlued && chance(3)) {
				texts.set(0, upTo(_right - _pdf.size(_size).widthOf(amount), texts.get(0) + " "));
			}
			for (int n = 0; n < lines; n++) {
				if (n == lines - 1 && n > 1 && isContinued) {
					foot(0);
					next();
					_isContinued = true;
				} else if (n > 0) {
					_y += _close * between(0.97f, 1.03f);
				}
				line(n < days.size() ? days.get(n) : null, n == 0 ? wert : null, texts.get(n), n == 0 ? amount : null);
			}
			_y += _apart * between(0.97f, 1.03f);
			Map<String, String> row = new LinkedHashMap<>();
			row.put("Tag", String.join("\n", days));
			row.put("Vorgang", String.join("\n", texts));
			row.put("Betrag", amount);
			if (_isStacked) {
				row.put("Val", row.get("Tag"));
			} else if (_isBeside) {
				row.put("Wert", wert);
			}
			_rows.add(row);
		}

		/** The text with one more word that goes on until it touches what follows. */
		private String upTo(float right, String text) {
			StringBuilder result = new StringBuilder(text);
			for (String letter : List.of("m", "n", "i")) {
				while (_second + _pdf.widthOf(result + letter) <= right) {
					result.append(letter);
				}
			}
			return result.toString().strip();
		}

		private void line(String day, String wert, String text, String amount) {
			_pdf.size(_size);
			boolean isJoined = chance(3);
			if (wert != null) {
				if (isJoined) {
					_pdf.joined(_first, _y, day, _third, wert).text(_second, _y, text);
				} else {
					print(_first, _y, day);
					_pdf.joined(_third, _y, wert, _second, text);
				}
			} else if (day != null && isJoined) {
				_pdf.joined(_first, _y, day, _second, text);
			} else {
				if (day != null) {
					print(_first, _y, day);
				}
				print(_second, _y, text);
			}
			if (amount != null) {
				amount(amount);
			}
		}

		/** The foot of the page, with lines that are closer to each other than those of the table, or farther. */
		private void foot(int page) {
			_y = Math.max(_y + _close, 700);
			float size = chance(2) ? _size : 5;
			float gap = size * between(1.1f, 2.5f);
			if (_noise.nextInt(4) == 0) {
				_pdf.size(size).text(_first, _y += gap, "31.12." + _year);
			}
			for (String text : List.of("Beispielbank eG Musterweg 7", "12345 Musterstadt", "Telefon 0123 456789 www.beispielbank.example", chance(2) ? "Stammkapital 5.000.000,00 EUR" : "Sitz Musterstadt", "Seite " + page)) {
				_pdf.size(size).text(chance(4) ? _second : _first, _y += gap, text);
			}
		}

		private void print(int lines) {
			float size = chance(2) ? _size : 6;
			float gap = size * between(1.1f, 1.4f);
			for (int n = 0; n < lines; n++) {
				_pdf.size(size).words(_first, _y += gap, "Bitte heben Sie diesen Auszug auf und melden Sie Fehler in den ersten " + n + " Wochen" + (chance(6) ? " bis zu 100.000,00 EUR" : ""));
			}
		}

		private DocumentText load() {
			try {
				return DocumentText.load(_pdf.toPdf());
			} catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		}

		/** What is different in the rows that are read, <code>null</code> if nothing is. */
		String difference() {
			DocumentText document = load();
			List<Map<String, String>> read = PrintedTable.read(document.lines(), _headers, document.lines().area(null, null));
			for (int n = 0; n < Math.max(read.size(), _rows.size()); n++) {
				Map<String, String> is = n < read.size() ? new LinkedHashMap<>(read.get(n)) : null;
				if (is != null) {
					is.keySet().retainAll(_headers);
				}
				Map<String, String> expected = n < _rows.size() ? _rows.get(n) : null;
				if (!Objects.equals(expected, is)) {
					return "row " + (n + 1) + " of " + _rows.size() + ", " + read.size() + " read: expected " + expected + ", read " + is;
				}
			}
			return null;
		}
	}

	/** All tables of payments are read as they were made. */
	public void testPayments() {
		check(false);
	}

	/** So are those of securities, whose rows begin with a text. */
	public void testHoldings() {
		check(true);
	}

	private static void check(boolean isHoldings) {
		List<String> wrong = new ArrayList<>();
		for (int seed = 0; seed < TABLES; seed++) {
			String difference = new Table(seed, isHoldings).difference();
			if (difference != null) {
				wrong.add(seed + ": " + difference.replace('\n', '/'));
			}
		}
		assertTrue(wrong.size() + " of " + TABLES + " tables\n" + String.join("\n", wrong.subList(0, Math.min(12, wrong.size()))), wrong.isEmpty());
	}

}
