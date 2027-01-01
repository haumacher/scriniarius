/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.List;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

/**
 * Documents of a bank that does not exist and that no shipped parser reads, and the parsers for them as a language model would
 * write them: scripts that fill in a form, and for statements also those that return a whole result, as a former version had them
 * written. All data is invented.
 */
public final class ArtificialBank {

	/** The bank code 90000017 does not exist. */
	public static final String IBAN = "DE67900000172233445577";

	/** The type the language model names. */
	public static final String TYPE = "Nordlicht:Kontoauszug";

	/** The person the statements are for. */
	public static final String HOLDER = "Erika Mustermann";

	/** Tells the {@link #statement(String, String, String...) statements} from others. */
	public static final String SIGNATURE = """
		pdf
		Nordlicht Testbank
		Auszug für die Zeit vom
		Stand zu Beginn
		Buchungstag""";

	/** Reads the {@link #statement(String, String, String...) statements}. */
	public static final String SCRIPT = """
		// The statement of the bank.
		bank: "Nordlicht Testbank"
		iban: $doc.bankTextBeside("IBAN")
		from: $doc.bankTextAfter("Auszug für die Zeit vom")
		to: $doc.bankTextAfter("Auszug für die Zeit vom")
		openingBalance: $doc.bankLineAmount("Stand zu Beginn")
		closingBalance: $doc.bankLineAmount("Stand am Ende")
		lines: $doc.bankRows(["Buchungstag", "Art", "Wer", "Betrag"])
		lines.day: $row["Buchungstag"]
		lines.amount: $row["Betrag"]
		lines.bookingText: $row["Art"]
		lines.counterparty: $row["Wer"]""";

	/** The same as a whole result. */
	public static final String OLD_SCRIPT = """
		// The statement of the bank.
		doc -> {
			page = $doc.bankPage(0);
			period = $page.bankAnchorPrefix("Auszug für die Zeit vom ").bankText().bankDates();
			iban = $page.bankValue(["IBAN"]).bankIban();
			opening = $page.bankValue(["Stand zu Beginn"]).bankNumber();
			closing = $doc.bankPages().lastElement().bankValue(["Stand am Ende"]).bankNumber();
			rows = $doc.bankPages()
				.bankRoleTable({"date": ["Buchungstag"], "text": ["Art"], "counterparty": ["Wer"], "value": ["Betrag"]})["rows"]
				.bankKeyRows(["date", "text", "counterparty", "value"], $iban)
				.bankNumberRows(false);
			{
				"kind": "AccountStatement", "bank": "Nordlicht Testbank", "account": {"iban": $iban}, "date": $period[1],
				"period": {"from": $period[0], "to": $period[1], "stated": true},
				"fields": {"holder": $page.bankValue(["Inhaber"])},
				"transactions": $rows.map(row -> {
					day = $row["date"].bankDate();
					amount = $row["value"].bankNumber();
					{
						"executedAt": $day,
						"description": $row["counterparty"],
						"postings": [{
							"account": {"iban": $iban}, "amount": $amount, "value": $amount, "bookingDate": $day,
							"bookingText": $row["text"], "counterparty": $row["counterparty"],
							"sourceLineHash": $row["rowKey"], "sourceLine": $row["rowNumber"]
						}]
					}
				}),
				"snapshots": [
					{"account": {"iban": $iban}, "snapshotDate": $period[0].bankAddDays(-1), "totalValue": $opening, "role": "opening"},
					{"account": {"iban": $iban}, "snapshotDate": $period[1], "totalValue": $closing, "role": "closing"}
				],
				"checks": [
					bankCheck("IBAN check digits", $iban.bankIbanValid(), $iban),
					bankCheckNear("opening balance + bookings = closing balance",
						"opening balance + bookings", round($opening + $rows.map(row -> $row["value"].bankNumber()).sum(), 2),
						"closing balance", $closing, 0.005)
				]
			}
		}
		""";

	/** Tells the {@link #export(String...) exports} from others. */
	public static final String EXPORT_SIGNATURE = """
		text
		Umsatzliste Nordlicht
		Buchung;Name;Zweck;Euro
		Konto""";

	/** Reads the {@link #export(String...) exports}, which state no balance. */
	public static final String EXPORT_SCRIPT = """
		bank: "Nordlicht Testbank"
		iban: $doc.bankTextBeside("Konto")
		lines: $doc.bankRows(["Buchung", "Name", "Zweck", "Euro"])
		lines.day: $row["Buchung"]
		lines.amount: $row["Euro"]
		lines.counterparty: $row["Name"]
		lines.purpose: $row["Zweck"]""";

	/** The same as a whole result. */
	public static final String OLD_EXPORT_SCRIPT = """
		doc -> {
			csv = $doc.bankCsv("ISO-8859-15", ";");
			iban = $csv.bankCsvFields(["Buchung"])["Konto"][0].bankIban();
			rows = $csv.bankCsvTable(["Buchung", "Name", "Zweck", "Euro"]).bankKeyRows(["Buchung", "Name", "Zweck", "Euro"], $iban).bankNumberRows(false);
			days = $rows.map(row -> $row["Buchung"].bankDate());
			{
				"kind": "AccountExport", "bank": "Nordlicht Testbank", "account": {"iban": $iban}, "date": $days.lastElement(),
				"fields": {"rowCount": $rows.size()},
				"transactions": $rows.map(row -> {
					"executedAt": $row["Buchung"].bankDate(),
					"postings": [{
						"account": {"iban": $iban}, "amount": $row["Euro"].bankNumber(), "value": $row["Euro"].bankNumber(),
						"counterparty": $row["Name"], "purpose": $row["Zweck"],
						"sourceLineHash": $row["rowKey"], "sourceLine": $row["rowNumber"]
					}]
				}),
				"checks": [bankCheck("IBAN check digits", $iban.bankIbanValid(), $iban)]
			}
		}
		""";

	/** The number of the portfolio all documents on securities are about. */
	public static final String PORTFOLIO = "77 123456";

	public static final String ISIN = "XX000TEST010";

	/** Tells the settlements of an income from others. */
	public static final String INCOME_SIGNATURE = """
		pdf
		Nordlicht Testbank
		Ertragsabrechnung
		Ertrag je Anteil
		Bruttobetrag""";

	/** Reads the settlements of an income, with whatever taxes they print. */
	public static final String INCOME_SCRIPT = """
		bank: "Nordlicht Testbank"
		portfolio: $doc.bankTextBeside("Depotnummer")
		isin: $doc.bankTextBeside("ISIN")
		security: $doc.bankTextBeside("Wertpapier")
		label: "Ertragsabrechnung Ausschüttung"
		day: $doc.bankTextBeside("Zahltag")
		quantity: $doc.bankTextBeside("Bestand")
		price: $doc.bankTextBeside("Ertrag je Anteil")
		gross: $doc.bankLineAmount("Bruttobetrag")
		charges: $doc.bankCharges({"Kapitalertragsteuer": "tax", "Solidaritätszuschlag": "tax", "Kirchensteuer": "tax"})
		net: $doc.bankLineAmount("Auszahlungsbetrag")
		paymentDay: $doc.bankTextBeside("Wertstellung")
		iban: $doc.bankTextBeside("Konto")""";

	/** As the language model has written it for a former version: it passes its own checks, but tells only of the money. */
	public static final String OLD_INCOME_SCRIPT = """
		doc -> {
			page = $doc.bankPage(0);
			iban = $page.bankValue(["Konto"]).bankIban();
			net = $page.bankValue(["Auszahlungsbetrag"]).bankNumber();
			{
				"kind": "Distribution", "bank": "Nordlicht Testbank", "account": {"depot": $page.bankValue(["Depotnummer"])},
				"date": $page.bankValue(["Zahltag"]).bankDate(), "fields": {"net": $net},
				"transactions": [{
					"executedAt": $page.bankValue(["Zahltag"]).bankDate(), "description": $page.bankAnchorPrefix("Ertragsabrechnung").bankText(),
					"postings": [{"account": {"iban": $iban}, "amount": $net, "value": $net}], "incomplete": true
				}],
				"checks": [bankCheck("IBAN check digits", $iban.bankIbanValid(), $iban)]
			}
		}
		""";

	/** Tells the settlements of a purchase from others. */
	public static final String PURCHASE_SIGNATURE = """
		pdf
		Nordlicht Testbank
		Kaufabrechnung
		Handelstag
		Kurswert""";

	/** Reads the settlements of a purchase. */
	public static final String PURCHASE_SCRIPT = """
		bank: "Nordlicht Testbank"
		portfolio: $doc.bankTextBeside("Depotnummer")
		isin: $doc.bankTextBeside("ISIN")
		security: $doc.bankTextBeside("Wertpapier")
		label: "Kaufabrechnung Fondsanteile"
		day: $doc.bankTextBeside("Handelstag")
		quantity: $doc.bankTextBeside("Anzahl")
		price: $doc.bankTextBeside("Kurs")
		gross: $doc.bankLineAmount("Kurswert")
		charges: $doc.bankCharges({"Provision": "fee", "Handelsentgelt": "fee"})
		net: $doc.bankLineAmount("Zu Ihren Lasten")
		paymentDay: $doc.bankTextBeside("Wertstellung")
		iban: $doc.bankTextBeside("Konto")""";

	/** Tells the {@link #holdings(String, String, String...) holdings} from others. */
	public static final String HOLDINGS_SIGNATURE = """
		pdf
		Nordlicht Testbank
		Bestandsübersicht zum
		Bezeichnung
		Gesamtwert""";

	/** Reads the {@link #holdings(String, String, String...) holdings}. */
	public static final String HOLDINGS_SCRIPT = """
		bank: "Nordlicht Testbank"
		portfolio: $doc.bankTextBeside("Depotnummer")
		day: $doc.bankTextAfter("Bestandsübersicht zum")
		positions: $doc.bankRows(["Bestand", "Bezeichnung", "Kurs", "Wert"])
		positions.isin: $row["Bezeichnung"]
		positions.name: $row["Bezeichnung"].bankLine(1)
		positions.quantity: $row["Bestand"]
		positions.price: $row["Kurs"]
		positions.value: $row["Wert"]
		total: $doc.bankTextBeside("Gesamtwert")""";

	private ArtificialBank() {
		// Static functions only.
	}

	/**
	 * A statement of a month of the year 2031 in PDF.
	 *
	 * @param month
	 *        The month with two digits.
	 * @param balances
	 *        The balances before and after the lines, separated by a blank.
	 * @param lines
	 *        The day, the payee and the amount of each line, separated by <code>|</code>.
	 */
	public static BinaryData statement(String month, String balances, String... lines) {
		return pdf("statement-" + month + ".pdf", page("Nordlicht Testbank", month, balances, lines));
	}

	/** The same of another bank that prints the same words. */
	public static BinaryData otherBank(String month, String balances, String... lines) {
		return pdf("other-" + month + ".pdf", page("Artificial Savings", month, balances, lines));
	}

	private static BinaryData pdf(String name, ArtificialPdf page) {
		return BinaryDataFactory.createBinaryData(page.toPdf(), "application/pdf", name);
	}

	private static ArtificialPdf page(String bank, String month, String balances, String... lines) {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 60, bank).text(60, 80, "Auszug für die Zeit vom 01." + month + ".2031 bis 28." + month + ".2031");
		pdf.text(60, 100, "IBAN").words(140, 100, IBAN).text(330, 100, "Inhaber").words(400, 100, HOLDER);
		pdf.text(60, 120, "Stand zu Beginn").right(520, 120, balances.split(" ")[0]);
		pdf.text(60, 140, "Buchungstag").text(140, 140, "Art").text(240, 140, "Wer").right(520, 140, "Betrag");
		float y = 160;
		for (String line : lines) {
			String[] parts = line.split("\\|");
			pdf.text(60, y, parts[0] + month + ".2031").text(140, y, parts[2].endsWith("-") ? "Ausgang" : "Eingang").text(240, y, parts[1]).right(520, y, parts[2]);
			y += 15;
		}
		return pdf.text(60, y + 10, "Stand am Ende").right(520, y + 10, balances.split(" ")[1]);
	}

	/**
	 * The settlement of what 40 units of a fund pay out in a month of the year 2031.
	 *
	 * @param more
	 *        The gross amount, the taxes and the net amount, each as <code>label|amount</code>.
	 */
	public static BinaryData income(String month, String perUnit, String... more) {
		return settlement("Ertragsabrechnung Ausschüttung", "income-" + month + ".pdf", List.of("Zahltag|15." + month + ".2031", "Bestand|40 Stück", "Ertrag je Anteil|EUR " + perUnit),
			"17." + month + ".2031", more);
	}

	/** The settlement of the purchase of some units of the fund. The further rows are as for {@link #income(String, String, String...)}. */
	public static BinaryData purchase(String month, String quantity, String price, String... more) {
		return settlement("Kaufabrechnung Fondsanteile", "purchase-" + month + ".pdf", List.of("Handelstag|05." + month + ".2031", "Anzahl|" + quantity + " Stück", "Kurs|EUR " + price),
			"07." + month + ".2031", more);
	}

	private static BinaryData settlement(String title, String name, List<String> rows, String paid, String... more) {
		List<String> all = new ArrayList<>(List.of("Depotnummer|" + PORTFOLIO, "ISIN|" + ISIN, "Wertpapier|Artificial Fund"));
		all.addAll(rows);
		all.addAll(List.of(more));
		all.addAll(List.of("Wertstellung|" + paid, "Konto|" + IBAN));
		ArtificialPdf pdf = new ArtificialPdf().text(60, 60, "Nordlicht Testbank").text(60, 80, title);
		float y = 110;
		for (String row : all) {
			pdf.text(60, y, row.split("\\|")[0]).text(220, y, row.split("\\|")[1]);
			y += 15;
		}
		return pdf(name, pdf);
	}

	/**
	 * What the portfolio holds at the end of a month.
	 *
	 * @param positions
	 *        The number of units, the name, the ISIN, the price and the value of each, separated by <code>|</code>.
	 */
	public static BinaryData holdings(String month, String total, String... positions) {
		ArtificialPdf pdf = new ArtificialPdf().text(60, 60, "Nordlicht Testbank").text(60, 80, "Bestandsübersicht zum 28." + month + ".2031");
		pdf.text(60, 100, "Depotnummer").text(220, 100, PORTFOLIO);
		pdf.text(60, 130, "Bestand").text(140, 130, "Bezeichnung").right(400, 130, "Kurs").right(520, 130, "Wert");
		float y = 150;
		for (String position : positions) {
			String[] parts = position.split("\\|");
			pdf.text(60, y, parts[0]).text(140, y, parts[1]).right(400, y, parts[3]).right(520, y, parts[4]).text(140, y + 11, parts[2]);
			y += 30;
		}
		return pdf("holdings-" + month + ".pdf", pdf.text(60, y + 10, "Gesamtwert").text(220, y + 10, total));
	}

	/** An export of lines, each with day, payee, purpose and amount separated by <code>;</code>. */
	public static BinaryData export(String... lines) {
		String text = "Umsatzliste Nordlicht\nKonto;" + IBAN + "\n\nBuchung;Name;Zweck;Euro\n" + String.join("\n", lines) + "\n";
		return BinaryDataFactory.createBinaryData(text.getBytes(java.nio.charset.Charset.forName("ISO-8859-15")), "text/csv", "umsaetze.csv");
	}

	/** An answer of the language model in the required form. */
	public static String answer(String type, String signature, String script) {
		return "TYPE: " + type + "\n```\n" + signature + "\n```\n\n```\n" + script + "\n```";
	}

	/** What a language model fills in for the {@link #statement(String, String, String...) statement} with the same arguments. */
	public static String filledStatement(String month, String balances, String... lines) {
		List<String> rows = new ArrayList<>();
		for (String line : lines) {
			String[] parts = line.split("\\|");
			rows.add(entries("day", parts[0] + month + ".2031", "amount", parts[2], "counterparty", parts[1], "bookingText", parts[2].endsWith("-") ? "Ausgang" : "Eingang"));
		}
		String head = entries("kind", "AccountStatement", "bank", "Nordlicht Testbank", "iban", IBAN, "from", "01." + month + ".2031", "to", "28." + month + ".2031",
			"openingBalance", balances.split(" ")[0], "closingBalance", balances.split(" ")[1]);
		return head.substring(0, head.length() - 1) + ",\"lines\":[" + String.join(",", rows) + "]}";
	}

	/**
	 * What a language model fills in for the {@link #purchase(String, String, String, String...) purchase} with the same arguments. The further rows are the gross
	 * amount, the fees and the net amount.
	 */
	public static String filledPurchase(String month, String quantity, String price, String... more) {
		List<String> charges = new ArrayList<>();
		for (String charge : List.of(more).subList(1, more.length - 1)) {
			String[] parts = charge.split("\\|");
			charges.add(entries("kind", "fee", "label", parts[0], "amount", parts[1]).replace("}", ",\"received\":false}"));
		}
		String settlement = entries("portfolio", PORTFOLIO, "isin", ISIN, "wkn", null, "security", "Artificial Fund", "day", "05." + month + ".2031", "quantity", quantity + " Stück",
			"price", "EUR " + price, "gross", more[0].split("\\|")[1], "net", more[more.length - 1].split("\\|")[1], "paymentDay", "07." + month + ".2031", "iban", IBAN,
			"label", "Kaufabrechnung Fondsanteile", "movement", null);
		return "{\"kind\":\"Purchase\",\"bank\":\"Nordlicht Testbank\",\"settlements\":[" + settlement.substring(0, settlement.length() - 1) + ",\"charges\":["
			+ String.join(",", charges) + "]}]}";
	}

	/** A JSON object with names and texts. */
	private static String entries(String... namesAndTexts) {
		List<String> entries = new ArrayList<>();
		for (int n = 0; n < namesAndTexts.length; n += 2) {
			entries.add("\"" + namesAndTexts[n] + "\":" + (namesAndTexts[n + 1] == null ? "null" : "\"" + namesAndTexts[n + 1] + "\""));
		}
		return "{" + String.join(",", entries) + "}";
	}

	/** The answer with the right parser for {@link #statement(String, String, String...)}. */
	public static String answer() {
		return answer(TYPE, SIGNATURE, SCRIPT);
	}

}
