/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.invoice.Invoice.Address;
import de.haumacher.scriniarius.invoice.Invoice.Allowance;
import de.haumacher.scriniarius.invoice.Invoice.Attachment;
import de.haumacher.scriniarius.invoice.Invoice.Line;
import de.haumacher.scriniarius.invoice.Invoice.Means;
import de.haumacher.scriniarius.invoice.Invoice.Party;
import de.haumacher.scriniarius.invoice.Invoice.Payment;
import de.haumacher.scriniarius.invoice.Invoice.Period;
import de.haumacher.scriniarius.invoice.Invoice.Reference;
import de.haumacher.scriniarius.invoice.Invoice.ReferenceKind;
import de.haumacher.scriniarius.invoice.Invoice.Tax;
import de.haumacher.scriniarius.invoice.Invoice.Totals;

/**
 * The values of an invoice as a page a person can read, in the language of the user.
 *
 * <p>
 * Every value is written as text: what looks like HTML in the invoice stays visible, and an address in it
 * is no link. Very long texts are cut off, and so is a very long invoice, with a hint that says so.
 * </p>
 */
final class InvoicePage {

	/** The most items shown. */
	static final int MAX_LINES = 1000;

	/** The most characters of one value. */
	private static final int MAX_VALUE = 4000;

	/** The most characters of all values. */
	private static final int MAX_TEXT = 400_000;

	/** The most entries of the other lists. */
	private static final int MAX_ENTRIES = 100;

	/** The code by UNTDID 1001 of a corrected invoice. */
	private static final String CORRECTION = "384";

	private static final Map<ReferenceKind, ResKey> REFERENCES = Map.of(
		ReferenceKind.ORDER, I18NConstants.REFERENCE_ORDER,
		ReferenceKind.SALES_ORDER, I18NConstants.REFERENCE_SALES_ORDER,
		ReferenceKind.CONTRACT, I18NConstants.REFERENCE_CONTRACT,
		ReferenceKind.PROJECT, I18NConstants.REFERENCE_PROJECT,
		ReferenceKind.DELIVERY_NOTE, I18NConstants.REFERENCE_DELIVERY_NOTE,
		ReferenceKind.INVOICE, I18NConstants.REFERENCE_INVOICE);

	/** The usual ways to pay by UNTDID 4461. */
	private static final Map<String, ResKey> MEANS = Map.of(
		"10", I18NConstants.MEANS_CASH,
		"30", I18NConstants.MEANS_TRANSFER,
		"42", I18NConstants.MEANS_TRANSFER,
		"58", I18NConstants.MEANS_TRANSFER,
		"49", I18NConstants.MEANS_DIRECT_DEBIT,
		"59", I18NConstants.MEANS_DIRECT_DEBIT,
		"48", I18NConstants.MEANS_CARD,
		"54", I18NConstants.MEANS_CARD,
		"55", I18NConstants.MEANS_CARD);

	/** The usual units by UN/ECE Recommendation 20 and 21 that have a name. */
	private static final Map<String, ResKey> UNITS = Map.of(
		"C62", I18NConstants.UNIT_PIECE,
		"H87", I18NConstants.UNIT_PIECE,
		"XPP", I18NConstants.UNIT_PIECE,
		"HUR", I18NConstants.UNIT_HOUR,
		"MIN", I18NConstants.UNIT_MINUTE,
		"DAY", I18NConstants.UNIT_DAY,
		"MON", I18NConstants.UNIT_MONTH,
		"ANN", I18NConstants.UNIT_YEAR,
		"LS", I18NConstants.UNIT_FLAT);

	/** Those with a sign. */
	private static final Map<String, String> SIGNS = Map.of(
		"KGM", "kg", "GRM", "g", "MTR", "m", "KMT", "km", "MTK", "m²", "MTQ", "m³", "LTR", "l", "KWH", "kWh", "P1", "%");

	private static final String STYLE = """
		body { font-family: Inter; font-size: 9pt; line-height: 1.35; }
		h1 { font-size: 16pt; font-weight: 600; margin: 0 0 2pt 0; }
		h2 { font-size: 10.5pt; font-weight: 600; margin: 14pt 0 3pt 0; page-break-after: avoid; }
		p { margin: 0 0 4pt 0; }
		table { width: 100%; border-collapse: collapse; table-layout: fixed; -fs-table-paginate: paginate; }
		tr { page-break-inside: avoid; }
		td, th { vertical-align: top; text-align: left; font-weight: normal; padding: 2pt 6pt 2pt 0; word-wrap: break-word; }
		th { color: #555555; }
		.items th { border-bottom: 0.7pt solid #888888; }
		.items td { border-bottom: 0.4pt solid #cccccc; }
		.number { text-align: right; padding-right: 0; padding-left: 6pt; }
		.hint, .more { color: #555555; }
		.name { font-weight: 600; }
		""";

	private final Invoice _invoice;

	private final Resources _resources = Resources.getInstance();

	private final Locale _locale = _resources.getLocale();

	private final DateTimeFormatter _date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(_locale);

	private final StringBuilder _out = new StringBuilder();

	private int _left = MAX_TEXT;

	private boolean _shortened;

	InvoicePage(Invoice invoice) {
		_invoice = invoice;
	}

	/** The name of the country in the language of the user, <code>null</code> if there is none with this code. */
	static String country(String code) {
		if (code == null || !code.matches("[A-Za-z]{2}")) {
			return null;
		}
		String upper = code.toUpperCase(Locale.ROOT);
		String name = new Locale.Builder().setRegion(upper).build().getDisplayCountry(Resources.getInstance().getLocale());
		return name.equals(upper) ? null : name;
	}

	/** The page as well-formed XHTML. */
	String html() {
		writeParties();
		writeHead();
		writeLines();
		writeAllowances();
		writeTaxes();
		writeTotals();
		writePayment();
		writeTexts(I18NConstants.NOTES, _invoice.notes());
		writeAttachments();

		String title = escape(string(title()) + (_invoice.number() == null ? "" : " " + _invoice.number()));
		return "<html><head><title>" + title + "</title><style>" + STYLE + "</style></head><body>"
			+ "<h1>" + title + "</h1>"
			+ "<p class=\"hint\">" + escape(string(I18NConstants.HINT_VIEW))
			+ (_shortened ? " " + escape(string(I18NConstants.HINT_SHORTENED)) : "") + "</p>"
			+ _out + "</body></html>";
	}

	private ResKey title() {
		if (_invoice.creditNote()) {
			return I18NConstants.TITLE_CREDIT_NOTE;
		}
		if (_invoice.selfBilled()) {
			return I18NConstants.TITLE_SELF_BILLED;
		}
		return CORRECTION.equals(_invoice.typeCode()) ? I18NConstants.TITLE_CORRECTION : I18NConstants.TITLE_INVOICE;
	}

	private void writeParties() {
		boolean payee = _invoice.payee() != null;
		_out.append("<table><tr>");
		writeParty(I18NConstants.SELLER, _invoice.seller(), I18NConstants.NUMBER_PARTY);
		writeParty(I18NConstants.BUYER, _invoice.buyer(), I18NConstants.NUMBER_CUSTOMER);
		if (payee) {
			writeParty(I18NConstants.PAYEE, _invoice.payee(), I18NConstants.NUMBER_PARTY);
		}
		_out.append("</tr></table>");
	}

	private void writeParty(ResKey role, Party party, ResKey number) {
		_out.append("<td><h2>").append(escape(string(role))).append("</h2>");
		if (party != null) {
			paragraph("name", party.name());
			paragraph(null, party.tradingName());
			Address address = party.address();
			if (address != null) {
				shown(address.lines()).forEach(line -> paragraph(null, line));
				paragraph(null, join(" ", address.postcode(), address.city()));
				paragraph(null, address.region());
				String country = country(address.country());
				paragraph(null, country == null ? address.country() : country);
			}
			labeled(number, party.number());
			labeled(I18NConstants.VAT_NUMBER, party.vatNumber());
			labeled(I18NConstants.TAX_NUMBER, party.taxNumber());
			labeled(I18NConstants.REGISTRATION, party.registration());
			labeled(I18NConstants.CONTACT, join(", ", party.contact(), party.phone(), party.email()));
			paragraph("hint", party.legalForm());
		}
		_out.append("</td>");
	}

	private void writeHead() {
		List<String[]> rows = new ArrayList<>();
		row(rows, _invoice.creditNote() ? I18NConstants.NUMBER_CREDIT_NOTE : I18NConstants.NUMBER_INVOICE, _invoice.number());
		row(rows, I18NConstants.DATE, date(_invoice.issueDate()));
		row(rows, I18NConstants.DELIVERY_DATE, date(_invoice.deliveryDate()));
		row(rows, I18NConstants.PERIOD, period(_invoice.period()));
		row(rows, I18NConstants.BUYER_REFERENCE, _invoice.buyerReference());
		for (Reference reference : shown(_invoice.references())) {
			row(rows, REFERENCES.get(reference.kind()), reference.date() == null ? reference.number()
				: string(I18NConstants.REFERENCE_DATE__NUMBER_DATE.fill(reference.number(), date(reference.date()))));
		}
		writeRows(title(), rows);
	}

	private void writeLines() {
		List<Line> lines = _invoice.lines();
		if (lines.isEmpty()) {
			return;
		}
		heading(I18NConstants.LINES);
		_out.append("<table class=\"items\"><thead><tr>");
		header(I18NConstants.LINE_NUMBER, "8%", false);
		header(I18NConstants.LINE_NAME, "38%", false);
		header(I18NConstants.LINE_QUANTITY, "15%", true);
		header(I18NConstants.LINE_PRICE, "16%", true);
		header(I18NConstants.LINE_TAX, "9%", true);
		header(I18NConstants.LINE_AMOUNT, "14%", true);
		_out.append("</tr></thead><tbody>");
		for (Line line : lines.subList(0, Math.min(MAX_LINES, lines.size()))) {
			_out.append("<tr><td>").append(value(line.number())).append("</td><td>");
			paragraph("name", line.name());
			paragraph(null, line.description());
			if (line.articleNumber() != null) {
				paragraph("more", string(I18NConstants.LINE_ARTICLE__NUMBER.fill(line.articleNumber())));
			}
			paragraph("more", period(line.period()));
			paragraph("more", line.note());
			_out.append("</td>");
			cell(join(" ", number(line.quantity(), 0), unit(line.unit())));
			cell(price(line));
			cell(percent(line.taxRate()));
			cell(number(line.amount(), 2));
			_out.append("</tr>");
		}
		_out.append("</tbody></table>");
		if (lines.size() > MAX_LINES) {
			_shortened = true;
			paragraph("hint", string(I18NConstants.HINT_MORE_LINES__COUNT.fill(Integer.valueOf(lines.size() - MAX_LINES))));
		}
	}

	private String price(Line line) {
		String price = number(line.price(), 2);
		BigDecimal quantity = line.priceQuantity();
		return price == null || quantity == null || quantity.compareTo(BigDecimal.ONE) == 0 ? price
			: string(I18NConstants.LINE_PRICE_FOR__PRICE_QUANTITY.fill(price, number(quantity, 0)));
	}

	private void writeAllowances() {
		if (_invoice.allowances().isEmpty()) {
			return;
		}
		heading(I18NConstants.ALLOWANCES);
		_out.append("<table class=\"items\"><tbody>");
		for (Allowance allowance : shown(_invoice.allowances())) {
			String kind = string(allowance.charge() ? I18NConstants.CHARGE : I18NConstants.ALLOWANCE);
			_out.append("<tr><td style=\"width: 70%\">").append(value(join(": ", kind, allowance.reason()))).append("</td>");
			cell(percent(allowance.taxRate()));
			cell(number(allowance.amount(), 2));
			_out.append("</tr>");
		}
		_out.append("</tbody></table>");
	}

	private void writeTaxes() {
		if (_invoice.taxes().isEmpty()) {
			return;
		}
		heading(I18NConstants.TAXES);
		_out.append("<table class=\"items\"><thead><tr>");
		header(I18NConstants.TAX_RATE, "50%", false);
		header(I18NConstants.TAX_BASE, "25%", true);
		header(I18NConstants.TAX_AMOUNT, "25%", true);
		_out.append("</tr></thead><tbody>");
		for (Tax tax : shown(_invoice.taxes())) {
			_out.append("<tr><td>").append(value(join(" ", percent(tax.rate()), tax.exemption()))).append("</td>");
			cell(number(tax.base(), 2));
			cell(number(tax.amount(), 2));
			_out.append("</tr>");
		}
		_out.append("</tbody></table>");
	}

	private void writeTotals() {
		Totals totals = _invoice.totals();
		List<String[]> rows = new ArrayList<>();
		row(rows, I18NConstants.TOTAL_LINES, money(totals.lines()));
		row(rows, I18NConstants.TOTAL_ALLOWANCES, money(totals.allowances()));
		row(rows, I18NConstants.TOTAL_CHARGES, money(totals.charges()));
		row(rows, I18NConstants.TOTAL_NET, money(totals.net()));
		row(rows, I18NConstants.TOTAL_TAX, money(totals.tax()));
		row(rows, I18NConstants.TOTAL_GROSS, money(totals.gross()));
		row(rows, I18NConstants.TOTAL_PAID, money(totals.paid()));
		row(rows, I18NConstants.TOTAL_ROUNDING, money(totals.rounding()));
		row(rows, I18NConstants.TOTAL_DUE, money(totals.due()));
		writeRows(I18NConstants.TOTALS, rows);
	}

	private void writePayment() {
		Payment payment = _invoice.payment();
		List<String[]> rows = new ArrayList<>();
		row(rows, I18NConstants.PAYMENT_DUE, date(payment.dueDate()));
		shown(payment.terms()).forEach(terms -> row(rows, I18NConstants.PAYMENT_TERMS, terms));
		row(rows, I18NConstants.PAYMENT_REFERENCE, payment.reference());
		for (Means means : shown(payment.means())) {
			ResKey known = means.code() == null ? null : MEANS.get(means.code());
			row(rows, I18NConstants.PAYMENT_MEANS, known != null ? string(known) : means.text() != null ? means.text() : means.code());
			row(rows, I18NConstants.PAYMENT_ACCOUNT, means.account());
			row(rows, I18NConstants.PAYMENT_HOLDER, means.holder());
			row(rows, I18NConstants.PAYMENT_BIC, means.bic());
			row(rows, I18NConstants.PAYMENT_CARD, means.card());
			row(rows, I18NConstants.PAYMENT_MANDATE, means.mandate());
			row(rows, I18NConstants.PAYMENT_DEBITED, means.debitedAccount());
		}
		row(rows, I18NConstants.PAYMENT_CREDITOR, payment.creditorId());
		writeRows(I18NConstants.PAYMENT, rows);
	}

	private void writeAttachments() {
		writeTexts(I18NConstants.ATTACHMENTS, _invoice.attachments().stream()
			.map((Attachment file) -> join(" - ", file.name(), file.description(), file.address()))
			.filter(Objects::nonNull).toList());
	}

	private void writeTexts(ResKey title, List<String> texts) {
		if (!texts.isEmpty()) {
			heading(title);
			shown(texts).forEach(text -> paragraph(null, text));
		}
	}

	private static void row(List<String[]> rows, ResKey label, String value) {
		if (value != null) {
			rows.add(new String[] { Resources.getInstance().getString(label), value });
		}
	}

	private void writeRows(ResKey title, List<String[]> rows) {
		if (rows.isEmpty()) {
			return;
		}
		heading(title);
		_out.append("<table><tbody>");
		for (String[] row : rows) {
			_out.append("<tr><th style=\"width: 30%\">").append(escape(row[0])).append("</th><td>")
				.append(value(row[1])).append("</td></tr>");
		}
		_out.append("</tbody></table>");
	}

	private void heading(ResKey title) {
		_out.append("<h2>").append(escape(string(title))).append("</h2>");
	}

	private void header(ResKey label, String width, boolean number) {
		_out.append("<th style=\"width: ").append(width).append("\"").append(number ? " class=\"number\"" : "").append(">")
			.append(escape(string(label))).append("</th>");
	}

	private void cell(String value) {
		_out.append("<td class=\"number\">").append(value(value)).append("</td>");
	}

	private void labeled(ResKey label, String value) {
		if (value != null) {
			paragraph(null, string(label) + ": " + value);
		}
	}

	private void paragraph(String style, String value) {
		if (value != null) {
			_out.append(style == null ? "<p>" : "<p class=\"" + style + "\">").append(value(value)).append("</p>");
		}
	}

	/** As many of the entries as are shown. */
	private <T> Collection<T> shown(List<T> entries) {
		if (entries.size() <= MAX_ENTRIES) {
			return entries;
		}
		_shortened = true;
		return entries.subList(0, MAX_ENTRIES);
	}

	/** A value of the invoice as HTML, cut off if it is too long. */
	private String value(String value) {
		if (value == null) {
			return "";
		}
		int length = Math.min(value.length(), Math.min(MAX_VALUE, _left));
		_left -= length;
		if (length < value.length()) {
			_shortened = true;
			return escape(value.substring(0, length) + "…");
		}
		return escape(value);
	}

	/** The text as HTML that shows exactly this text, without the characters XML does not allow. */
	static String escape(String text) {
		StringBuilder result = new StringBuilder(text.length() + 16);
		text.codePoints().forEach(c -> {
			switch (c) {
				case '&' -> result.append("&amp;");
				case '<' -> result.append("&lt;");
				case '>' -> result.append("&gt;");
				case '"' -> result.append("&quot;");
				case '\'' -> result.append("&#39;");
				case '\n' -> result.append("<br/>");
				case '\t' -> result.append(' ');
				default -> {
					if (c >= ' ' && !(c >= 0x7F && c < 0xA0) && !(c >= 0xD800 && c < 0xE000) && c != 0xFFFE && c != 0xFFFF) {
						result.appendCodePoint(c);
					}
				}
			}
		});
		return result.toString();
	}

	/** The given texts that are there, <code>null</code> if there are none. */
	private static String join(String separator, String... texts) {
		String result = String.join(separator, Stream.of(texts).filter(Objects::nonNull).toList());
		return result.isEmpty() ? null : result;
	}

	private String money(BigDecimal amount) {
		return amount == null ? null : join(" ", number(amount, 2), _invoice.currency());
	}

	private String percent(BigDecimal rate) {
		return rate == null ? null : number(rate, 0) + " %";
	}

	/** The number with all its digits. */
	private String number(BigDecimal number, int decimals) {
		if (number == null) {
			return null;
		}
		DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(_locale));
		format.setMinimumFractionDigits(decimals);
		format.setMaximumFractionDigits(Math.max(decimals, number.scale()));
		return format.format(number.stripTrailingZeros());
	}

	private String unit(String code) {
		if (code == null) {
			return null;
		}
		ResKey name = UNITS.get(code);
		return name != null ? string(name) : SIGNS.getOrDefault(code, code);
	}

	private String date(LocalDate date) {
		return date == null ? null : _date.format(date);
	}

	private String period(Period period) {
		if (period == null) {
			return null;
		}
		String start = date(period.start());
		String end = date(period.end());
		return (start == null ? "" : start + " ") + "–" + (end == null ? "" : " " + end);
	}

	private String string(ResKey key) {
		return _resources.getString(key);
	}

}
