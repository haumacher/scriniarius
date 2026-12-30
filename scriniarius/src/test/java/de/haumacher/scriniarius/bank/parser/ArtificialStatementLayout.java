/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * Builder for artificial statements of the family the document type <code>ING:Kontoauszug</code>
 * reads: the layout of {@link ArtificialBankStatement} with everything that may vary between
 * statements of this kind - several pages with carry-over lines, other ways to print dates, signs
 * and labels, a printed IBAN, a column with the booking date, a period, optional sections.
 *
 * <p>
 * No value here comes from a real document; persons, numbers, texts and amounts are made up.
 * </p>
 */
public class ArtificialStatementLayout {

	/**
	 * A line of the table.
	 *
	 * @param bookingDate
	 *        The booking date as printed, <code>null</code> for none.
	 * @param valueDate
	 *        The value date as printed, <code>null</code> for a line that is no booking.
	 * @param runs
	 *        The runs of the first line in the text column.
	 * @param purpose
	 *        The lines below, each printed word by word.
	 * @param amount
	 *        The amount as printed, <code>null</code> for none.
	 */
	public record Line(String bookingDate, String valueDate, List<String> runs, List<String> purpose, String amount) {
		// Pure data.
	}

	private static final class Page {
		final String _number;

		final List<Line> _lines;

		float _dx;

		float _dy;

		boolean _header;

		Page(String number, List<Line> lines) {
			_number = number;
			_lines = lines;
		}
	}

	private String _date = "31.03.2031";

	private String _number = "1";

	private String _oldBalance = "1.000,00 Euro";

	private String _newBalance = "1.000,00 Euro";

	private String _tableBalance;

	private String _accountLine = "Extra-Konto Nummer 2233445566";

	private String _title = "Quartals-Kontoauszug 2031";

	private String _period;

	private String _bankCode = ArtificialBankStatement.BANK_CODE;

	private String _footerLine;

	private final List<String[]> _headerLines = new ArrayList<>();

	private String _closingAmount;

	private boolean _bookingDates;

	private boolean _stacked;

	private boolean _colons;

	private boolean _wordwise;

	private boolean _upperCase;

	private String _valueHeader = "Valuta";

	private String _textHeader = "Vorgang";

	private String _amountHeader = "Euro";

	private String _oldLabel = "Alter Saldo";

	private String _newLabel = "Neuer Saldo";

	private String _note;

	private final List<Page> _pages = new ArrayList<>();

	/** A booking with a value date only. */
	public static Line booking(String valueDate, String amount, List<String> runs, String... purpose) {
		return new Line(null, valueDate, runs, List.of(purpose), amount);
	}

	/** A booking with booking date and value date. */
	public static Line dated(String bookingDate, String valueDate, String amount, List<String> runs,
			String... purpose) {
		return new Line(bookingDate, valueDate, runs, List.of(purpose), amount);
	}

	/** A line without date in the text column, e.g. a carry-over, with or without amount. */
	public static Line carryOver(String text, String amount) {
		return new Line(null, null, List.of(text), List.of(), amount);
	}

	/** Purpose lines that continue the booking of the page before. */
	public static Line continuation(String... purpose) {
		return new Line(null, null, List.of(), List.of(purpose), null);
	}

	/** The date of the statement as printed; <code>null</code> for no such line. */
	public ArtificialStatementLayout date(String date) {
		_date = date;
		return this;
	}

	/** The number of the statement; <code>null</code> for no such line. */
	public ArtificialStatementLayout number(String number) {
		_number = number;
		return this;
	}

	/** The values of the old and the new balance in the header, as printed with their unit. */
	public ArtificialStatementLayout balances(String oldBalance, String newBalance) {
		_oldBalance = oldBalance;
		_newBalance = newBalance;
		return this;
	}

	/** The closing balance below the table; without this call the table has no closing line. */
	public ArtificialStatementLayout tableBalance(String tableBalance) {
		_tableBalance = tableBalance;
		return this;
	}

	/** The line naming the account; <code>null</code> for none. */
	public ArtificialStatementLayout accountLine(String accountLine) {
		_accountLine = accountLine;
		return this;
	}

	/** The title. */
	public ArtificialStatementLayout title(String title) {
		_title = title;
		return this;
	}

	/** A line with the period below the title. */
	public ArtificialStatementLayout period(String period) {
		_period = period;
		return this;
	}

	/** The bank code of the footer; <code>null</code> for none. */
	public ArtificialStatementLayout bankCode(String bankCode) {
		_bankCode = bankCode;
		return this;
	}

	/** A further line of the footer. */
	public ArtificialStatementLayout footerLine(String footerLine) {
		_footerLine = footerLine;
		return this;
	}

	/** A further line of the header block: label and value. */
	public ArtificialStatementLayout headerLine(String label, String value) {
		_headerLines.add(new String[] { label, value });
		return this;
	}

	/** The section about the closing of the account with this amount. */
	public ArtificialStatementLayout closing(String closingAmount) {
		_closingAmount = closingAmount;
		return this;
	}

	/** Prints a column with the booking date left of the value date. */
	public ArtificialStatementLayout bookingDates() {
		_bookingDates = true;
		return this;
	}

	/**
	 * The table of a current account: the value date stands below the booking date, on the second line of each booking, and
	 * so do the headers of the two. A code of the print shop runs down the left margin in small print.
	 */
	public ArtificialStatementLayout stacked() {
		_stacked = true;
		return headerRow("Valuta", "Buchung / Verwendungszweck", "Betrag (EUR)");
	}

	/** Prints a colon behind every label of the header block. */
	public ArtificialStatementLayout colons() {
		_colons = true;
		return this;
	}

	/** Prints every text word by word, also labels and the first line of a booking. */
	public ArtificialStatementLayout wordwise() {
		_wordwise = true;
		return this;
	}

	/** Prints the labels of the header block and the header row in upper case. */
	public ArtificialStatementLayout upperCase() {
		_upperCase = true;
		return this;
	}

	/** Other texts of the header row. */
	public ArtificialStatementLayout headerRow(String valueHeader, String textHeader, String amountHeader) {
		_valueHeader = valueHeader;
		_textHeader = textHeader;
		_amountHeader = amountHeader;
		return this;
	}

	/** Other labels of the two balances. */
	public ArtificialStatementLayout balanceLabels(String oldLabel, String newLabel) {
		_oldLabel = oldLabel;
		_newLabel = newLabel;
		return this;
	}

	/** A note printed below the table of every page that is continued, starting in the date column. */
	public ArtificialStatementLayout note(String note) {
		_note = note;
		return this;
	}

	/**
	 * Adds a page with a table.
	 *
	 * @param number
	 *        The page number as printed behind "Seite", <code>null</code> for none.
	 */
	public ArtificialStatementLayout page(String number, Line... lines) {
		_pages.add(new Page(number, List.of(lines)));
		return this;
	}

	/** Shifts the table of the page added last. */
	public ArtificialStatementLayout shifted(float dx, float dy) {
		_pages.get(_pages.size() - 1)._dx = dx;
		_pages.get(_pages.size() - 1)._dy = dy;
		return this;
	}

	/** Repeats the header block on the page added last (not the first one). */
	public ArtificialStatementLayout repeatedHeader() {
		_pages.get(_pages.size() - 1)._header = true;
		return this;
	}

	private String label(String text) {
		return (_upperCase ? text.toUpperCase() : text) + (_colons ? ":" : "");
	}

	private void put(ArtificialPdf pdf, float x, float y, String text) {
		if (_wordwise) {
			pdf.words(x, y, text);
		} else {
			pdf.text(x, y, text);
		}
	}

	private float headerBlock(ArtificialPdf pdf, float top, String pageNumber) {
		float y = top;
		if (_date != null) {
			put(pdf, 311.7f, y, label("Datum"));
			pdf.right(552.7f, y, _date);
			y += 11.7f;
		}
		if (_number != null) {
			put(pdf, 311.7f, y, label("Auszugsnummer"));
			pdf.right(552.7f, y, _number);
			y += 17.4f;
		}
		put(pdf, 311.7f, y, label(_oldLabel));
		pdf.right(552.7f, y, _oldBalance);
		y += 12f;
		put(pdf, 311.7f, y, label(_newLabel));
		pdf.right(552.7f, y, _newBalance);
		y += 17.4f;
		if (pageNumber != null) {
			put(pdf, 311.7f, y, label("Seite"));
			pdf.right(552.7f, y, pageNumber);
			y += 12f;
		}
		for (String[] line : _headerLines) {
			put(pdf, 311.7f, y, label(line[0]));
			pdf.right(552.7f, y, line[1]);
			y += 12f;
		}
		return y;
	}

	/**
	 * The layout of the statement: its pages and a page of notes.
	 */
	public ArtificialPdf layout() {
		ArtificialPdf pdf = new ArtificialPdf();
		for (int index = 0; index < _pages.size(); index++) {
			Page page = _pages.get(index);
			boolean last = index == _pages.size() - 1;
			if (index > 0) {
				pdf.newPage();
			}
			pdf.size(9f).text(65.1f, 28.2f, "00XXKO2233445566");

			float y;
			if (index == 0) {
				pdf.size(5.5f).text(70.8f, 135.9f, "Artificial Test Bank AG   00000 Musterstadt");
				pdf.size(9f).text(70.8f, 186.9f, "Erika Mustermann").text(70.8f, 198.3f, "und Max Mustermann");
				pdf.text(70.8f, 209.4f, "Musterweg 1").text(70.8f, 220.8f, "12345 Musterstadt");
				y = Math.max(headerBlock(pdf, 171.3f, page._number), 290f) + 21.7f;
				if (_accountLine != null) {
					put(pdf, 70.8f, y, _accountLine);
					y += 11.7f;
				}
				if (_title != null) {
					put(pdf, 70.8f, y, _title);
					y += 11.7f;
				}
				if (_period != null) {
					put(pdf, 70.8f, y, _period);
					y += 11.7f;
				}
				y += 11.4f;
			} else if (page._header) {
				y = headerBlock(pdf, 60f, page._number) + 30f;
			} else {
				if (page._number != null) {
					pdf.text(311.7f, 60f, "Seite").right(552.7f, 60f, page._number);
				}
				y = 100f;
			}

			// The table of the page.
			y += page._dy;
			float dateX = 70.8f + page._dx;
			float valueX = _bookingDates ? dateX + 52f : dateX;
			if (_stacked) {
				String code = "34GKKA020404";
				pdf.size(5.5f);
				for (int n = 0; n < code.length(); n++) {
					pdf.text(20f, 330f + 9f * n, code.substring(n, n + 1));
				}
				pdf.size(9f);
			}
			float textX = (_bookingDates ? 176f : 141.6f) + page._dx;
			float amountRight = 552.8f + page._dx;
			if (_bookingDates || _stacked) {
				put(pdf, dateX, y, label("Buchung").replace(":", ""));
			}
			put(pdf, valueX, _stacked ? y + 11.4f : y, _upperCase ? _valueHeader.toUpperCase() : _valueHeader);
			put(pdf, textX, y, _upperCase ? _textHeader.toUpperCase() : _textHeader);
			pdf.right(amountRight, y, _upperCase ? _amountHeader.toUpperCase() : _amountHeader);
			y += _stacked ? 31.8f : 20.4f;
			for (Line line : page._lines) {
				if (line.bookingDate() != null) {
					pdf.text(dateX, y, line.bookingDate());
				}
				if (line.valueDate() != null) {
					pdf.text(valueX, _stacked && line.bookingDate() != null ? y + 11.4f : y, line.valueDate());
				}
				float x = textX;
				for (String run : line.runs()) {
					if (_wordwise) {
						pdf.words(x, y, run);
					} else {
						pdf.text(x, y, run);
					}
					x += pdf.widthOf(run) + 3.4f;
				}
				if (line.amount() != null) {
					pdf.right(amountRight, y, line.amount());
				}
				boolean firstLine = !line.runs().isEmpty();
				if (_stacked && firstLine && line.valueDate() != null && line.purpose().isEmpty()) {
					y += 11.4f;
				}
				for (String purpose : line.purpose()) {
					if (firstLine) {
						y += 11.4f;
					}
					firstLine = true;
					pdf.words(textX, y, purpose);
				}
				y += 17.1f;
			}
			if (last) {
				if (_tableBalance != null) {
					y += 0.3f;
					put(pdf, textX, y, _upperCase ? _newLabel.toUpperCase() : _newLabel);
					pdf.right(amountRight, y, _tableBalance);
				}
				if (_closingAmount != null) {
					y += 26.4f;
					pdf.text(70.8f, y, "Abschluss für Konto 2233445566");
					y += 11.4f;
					pdf.text(70.8f, y, "Habenzins p.a.  1,25% vom 01.01.2031 bis 31.03.2031").right(amountRight, y, _closingAmount);
					y += 17.1f;
					pdf.text(70.8f, y, "Abschlussbetrag").right(amountRight, y, _closingAmount);
					y += 11.7f;
					pdf.text(70.8f, y, "Kapitalerträge sind einkommensteuerpflichtig");
				}
				y += 28.8f;
				pdf.text(70.8f, y, "Bitte beachten Sie auch die Hinweise auf der Folgeseite.");
			} else if (_note != null) {
				pdf.text(dateX, y + 6f, _note);
			}

			// The footer in four columns, in small print.
			pdf.size(5.5f);
			pdf.text(70.8f, 793.5f, "Artificial Test Bank AG").text(178.5f, 793.5f, "Bei Tests ausgedacht");
			pdf.text(348.6f, 793.5f, "Sitz: Musterstadt").text(476.1f, 793.5f, "Telefon").text(501.6f, 793.5f, "00000 / 00 00 00");
			pdf.text(70.8f, 801.9f, "Musterallee 2").text(476.1f, 801.9f, "Internet").text(501.6f, 801.9f, "www.example.org");
			if (_footerLine != null) {
				pdf.text(70.8f, 810.3f, _footerLine);
			}
			if (_bankCode != null) {
				pdf.text(476.1f, 818.7f, "Bankleitzahl " + _bankCode.substring(0, 3) + " " + _bankCode.substring(3, 6)
					+ " " + _bankCode.substring(6));
			}
			pdf.size(9f);
		}

		// The page of notes: running text that mentions words of the statement.
		pdf.newPage().size(9f);
		pdf.words(169.8f, 279.9f, "Kontoauszug ohne Rechnungsabschluss (Kontoübersicht)");
		pdf.words(169.8f, 303.0f, "Wir bitten Sie, den Kontoauszug auf Vollständigkeit und Richtigkeit zu prüfen.");
		pdf.words(169.8f, 326.1f, "Der Neuer Saldo genannte Betrag gilt in Euro als von Ihnen anerkannt.");
		pdf.words(169.8f, 349.2f, "Valuta und Vorgang nennt jede Zeile.");
		return pdf;
	}

	/**
	 * The PDF file of the statement.
	 */
	public byte[] toPdf() {
		return layout().toPdf();
	}
}
