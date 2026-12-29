/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

/**
 * Statements of a bank that does not exist and that no shipped parser reads, and a parser for them as a language model would
 * write it. All data is invented.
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
		return pdf(month, "statement-" + month + ".pdf", page("Nordlicht Testbank", month, balances, lines));
	}

	/** The same of another bank that prints the same words. */
	public static BinaryData otherBank(String month, String balances, String... lines) {
		return pdf(month, "other-" + month + ".pdf", page("Artificial Savings", month, balances, lines));
	}

	private static BinaryData pdf(String month, String name, ArtificialPdf page) {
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

	/** An export of lines, each with day, payee, purpose and amount separated by <code>;</code>. */
	public static BinaryData export(String... lines) {
		String text = "Umsatzliste Nordlicht\nKonto;" + IBAN + "\n\nBuchung;Name;Zweck;Euro\n" + String.join("\n", lines) + "\n";
		return BinaryDataFactory.createBinaryData(text.getBytes(java.nio.charset.Charset.forName("ISO-8859-15")), "text/csv", "umsaetze.csv");
	}

	/** An answer of the language model in the required form. */
	public static String answer(String type, String signature, String script) {
		return "TYPE: " + type + "\n```\n" + signature + "\n```\n\n```\n" + script + "\n```";
	}

	/** The answer with the right parser for {@link #statement(String, String, String...)}. */
	public static String answer() {
		return answer(TYPE, SIGNATURE, SCRIPT);
	}

}
