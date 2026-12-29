/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.awt.Color;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.common.PDRectangle;

import de.haumacher.scriniarius.MusterFiles.Sheet;

/**
 * The documents about the portfolio of the invented Muster household, phase 5: settlements, a dividend, a split and the statements of the years.
 *
 * <p>
 * They have the layouts the parsers <code>ING:Wertpapierabrechnung</code>, <code>ING:Ertragsabrechnung</code>, <code>ING:Bestandsveraenderung</code> and
 * <code>ING:Jahresdepotauszug</code> read, and say that they are no documents of that bank.
 * </p>
 */
final class MusterSecurities {

	private static final String FOLDER = "5-depot/";

	/** The number of the portfolio. */
	private static final String NUMBER = "9990020050";

	private static final String BANK = "Beispielbank";

	private static final Color COLOR = new Color(0x2E, 0x6B, 0x4F);

	private static final String INVENTED = "Muster – frei erfundenes Dokument, kein wirkliches Depot";

	private static final String LAYOUT =
		"Aufbau wie ein Dokument der ING-DiBa, damit Scriniarius es lesen kann. Dies ist kein Dokument dieser Bank.";

	/** A security as the documents print it. */
	private record Paper(String name, String isin, String wkn) {
		String numbers() {
			return isin + " (" + wkn + ")";
		}
	}

	private static final Paper ETF = new Paper("World ETF", "XX000MUSWLD6", "MUSWLD");

	private static final Paper SHARE = new Paper("ACME AG", "XX000MUACME2", "MUACME");

	/** A line of the main block: a text, or an amount in euros if there is a number. */
	private record Row(String label, String value, String number) {
		// Values only.
	}

	/** What the portfolio holds of a security, the price in cents. */
	private record Position(Paper paper, int units, long price) {
		long value() {
			return units * price;
		}
	}

	private MusterSecurities() {
		// No instances.
	}

	/** Adds the documents of phase 5, without the statements of the bank account. */
	static void add(Map<String, byte[]> files) {
		files.put(FOLDER + "2023-03-01-Kauf-World-ETF.pdf", trade("Kauf", "230301.001", ETF, 3, 10000, "2023-03-01", "2023-03-03", "2023-03-01", null));
		files.put(FOLDER + "2023-06-15-Kauf-ACME-AG.pdf", trade("Kauf", "230615.001", SHARE, 20, 4500, "2023-06-15", "2023-06-19", "2023-06-15", null, eur("Provision", 490)));
		files.put(FOLDER + "2023-09-01-Kauf-World-ETF.pdf", trade("Kauf", "230901.001", ETF, 5, 11000, "2023-09-01", "2023-09-05", "2023-09-01", null));
		files.put(FOLDER + "2025-05-30-Kauf-World-ETF.pdf", trade("Kauf", "250530.001", ETF, 7, 14000, "2025-05-30", "2025-06-03", "2025-05-30", null));
		// The same settlement, printed again later.
		files.put(FOLDER + "2025-06-10-Zweitschrift-Kauf-World-ETF.pdf", trade("Kauf", "250530.001", ETF, 7, 14000, "2025-05-30", "2025-06-03", "2025-06-10", null));
		files.put(FOLDER + "2026-05-06-Verkauf-World-ETF.pdf", trade("Verkauf", "260506.001", ETF, 6, 15000, "2026-05-06", "2026-05-08", "2026-05-06", null));
		// The gain is 1,190.10 - 904.90. The tax is 25 % of it, and 5.5 % of that.
		files.put(FOLDER + "2026-06-10-Verkauf-ACME-AG.pdf", trade("Verkauf", "260610.001", SHARE, 40, 3000, "2026-06-10", "2026-06-12", "2026-06-10", "Veräußerungsgewinn vor Steuern: 285,20 EUR",
			eur("Provision", 990), eur("Kapitalertragsteuer", 7130), eur("Solidaritätszuschlag", 392)));

		files.put(FOLDER + "2025-03-14-Dividende-ACME-AG.pdf", dividend(SHARE, 20, 120, "2025-03-14"));
		files.put(FOLDER + "2026-02-16-Split-ACME-AG.pdf", split(SHARE, 20, "2026-02-16"));

		files.put(FOLDER + "2024-01-05-Depotauszug-2023.pdf", holdings("2024-01-05", "2023-12-31", new Position(SHARE, 20, 4800), new Position(ETF, 8, 12000)));
		files.put(FOLDER + "2025-01-06-Depotauszug-2024.pdf", holdings("2025-01-06", "2024-12-31", new Position(SHARE, 20, 5000), new Position(ETF, 8, 13500)));
		files.put(FOLDER + "2026-01-05-Depotauszug-2025.pdf", holdings("2026-01-05", "2025-12-31", new Position(SHARE, 20, 5600), new Position(ETF, 15, 15000)));
	}

	private static Row text(String label, String value) {
		return new Row(label, value, null);
	}

	private static Row eur(String label, long cents) {
		return new Row(label, "EUR", MusterFiles.money(cents));
	}

	private static String units(int units) {
		return units + ",00";
	}

	/**
	 * The settlement of a purchase or a sale.
	 *
	 * @param note
	 *        A line below it, <code>null</code> for none.
	 */
	private static byte[] trade(String type, String number, Paper paper, int units, long price, String traded, String paid, String printed, String note, Row... costs) {
		boolean isSale = type.equals("Verkauf");
		long value = units * price;
		long all = Arrays.stream(costs).mapToLong(MusterSecurities::cents).sum();
		List<Row> rows = new ArrayList<>(List.of(
			text("Wertpapierabrechnung", type),
			text("Ordernummer", number),
			text("ISIN (WKN)", paper.numbers()),
			text("Wertpapierbezeichnung", paper.name()),
			new Row("Nominale", "Stück", units(units)),
			eur("Kurs", price),
			text("Handelsplatz", "Musterbörse"),
			text("Ausführungstag", day(traded)),
			eur("Kurswert", value)));
		rows.addAll(List.of(costs));
		rows.add(eur(isSale ? "Endbetrag zu Ihren Gunsten" : "Endbetrag zu Ihren Lasten", isSale ? value - all : value + all));
		return settlement("Wertpapierabrechnung " + type + " " + paper.name(), printed, rows, paid, note);
	}

	private static long cents(Row row) {
		return Long.parseLong(row.number().replaceAll("[.,]", ""));
	}

	/** The settlement of a dividend without taxes. */
	private static byte[] dividend(Paper paper, int units, long perUnit, String paid) {
		return settlement("Dividendengutschrift " + paper.name(), paid, List.of(
			text("Dividendengutschrift", null),
			text("ISIN (WKN)", paper.numbers()),
			text("Wertpapierbezeichnung", paper.name()),
			new Row("Nominale", "Stück", units(units)),
			eur("Zins-/Dividendensatz", perUnit),
			text("Zahltag", day(paid)),
			eur("Brutto", units * perUnit),
			eur("Gesamtbetrag zu Ihren Gunsten", units * perUnit)), paid, null);
	}

	private static byte[] settlement(String title, String printed, List<Row> rows, String paid, String note) {
		return document(title, printed, sheet -> {
			List<Row> all = new ArrayList<>(rows);
			all.add(text("Abrechnungs-IBAN", MusterStatements.FAMILY_IBAN));
			all.add(text("Valuta", day(paid)));
			float y = 556;
			for (Row row : all) {
				boolean isBold = row == all.get(0) || row.label().contains("zu Ihren");
				sheet.text(isBold ? MusterFiles.BOLD : MusterFiles.PLAIN, 10, 57, y, row.label());
				if (row.value() != null) {
					sheet.text(isBold ? MusterFiles.BOLD : MusterFiles.PLAIN, 10, 236, y, row.value());
				}
				if (row.number() != null) {
					sheet.right(isBold ? MusterFiles.BOLD : MusterFiles.PLAIN, 10, 401, y, row.number());
				}
				y -= 16;
			}
			if (note != null) {
				sheet.text(MusterFiles.PLAIN, 10, 57, y - 16, note);
			}
		});
	}

	/** The notice that each unit became two. */
	private static byte[] split(Paper paper, int further, String booked) {
		return document("Aktiensplit " + paper.name(), booked, sheet -> {
			sheet.text(MusterFiles.BOLD, 12, 57, 556, "Aktiensplit");
			sheet.text(MusterFiles.PLAIN, 10, 57, 540, "Belegnummer 2602160017");
			sheet.text(MusterFiles.PLAIN, 10, 57, 524, "Sehr geehrte Damen und Herren,");
			sheet.text(MusterFiles.PLAIN, 10, 57, 508, "nachstehende Wertpapiere haben wir Ihrem Depot gutgeschrieben:");
			sheet.text(MusterFiles.PLAIN, 10, 57, 484, paper.name());
			float y = 468;
			for (Row row : List.of(
				text("ISIN (WKN)", paper.numbers()),
				text("Nominale", further + " Stück"),
				text("Buchungsdatum", day(booked)))) {
				sheet.text(MusterFiles.PLAIN, 10, 57, y, row.label());
				sheet.text(MusterFiles.PLAIN, 10, 200, y, row.value());
				y -= 16;
			}
			sheet.text(MusterFiles.PLAIN, 10, 57, y - 16, "Aktiensplit im Verhältnis 1:2. Aus jeder Aktie werden zwei.");
			sheet.text(MusterFiles.PLAIN, 10, 57, 140, "Irrtum vorbehalten.");
		});
	}

	/** The statement of a year. */
	private static byte[] holdings(String printed, String day, Position... positions) {
		return document("Jahresdepotauszug " + day.substring(0, 4), printed, sheet -> {
			sheet.text(MusterFiles.BOLD, 12, 57, 556, "Jahresdepotauszug");
			sheet.text(MusterFiles.PLAIN, 10, 57, 534, "Wir übersenden Ihnen hiermit die zum " + day(day) + " abgeschlossene Aufstellung der für Sie verwahrten");
			sheet.text(MusterFiles.PLAIN, 10, 57, 521, "Wertpapiere. Bitte prüfen Sie diese Aufstellung umgehend.");
			sheet.text(MusterFiles.BOLD, 10, 57, 484, "Depotbestand");
			sheet.text(MusterFiles.BOLD, 10, 180, 484, "Wertpapier-Informationen");
			sheet.right(MusterFiles.BOLD, 10, 434, 484, "Kurs");
			sheet.right(MusterFiles.BOLD, 10, 538, 484, "Kurswert");
			sheet.line(57, 478, 538);
			float y = 460;
			for (Position position : positions) {
				sheet.text(MusterFiles.PLAIN, 10, 57, y, String.valueOf(position.units()));
				sheet.text(MusterFiles.PLAIN, 10, 130, y, "Stück");
				sheet.text(MusterFiles.PLAIN, 10, 180, y, position.paper().name());
				sheet.right(MusterFiles.PLAIN, 10, 434, y, MusterFiles.money(position.price()) + " EUR");
				sheet.right(MusterFiles.PLAIN, 10, 538, y, MusterFiles.money(position.value()) + " EUR");
				sheet.text(MusterFiles.PLAIN, 10, 180, y - 13, "ISIN (WKN):");
				sheet.text(MusterFiles.PLAIN, 10, 247, y - 13, position.paper().numbers());
				y -= 36;
			}
			sheet.line(57, y + 14, 538);
			y -= 4;
			sheet.text(MusterFiles.PLAIN, 10, 57, y, "Anzahl Posten: " + positions.length);
			sheet.text(MusterFiles.BOLD, 10, 247, y, "Gesamtkurswert");
			sheet.right(MusterFiles.BOLD, 10, 538, y, MusterFiles.money(Arrays.stream(positions).mapToLong(Position::value).sum()) + " EUR");
		});
	}

	/** A page with the letterhead and the header of the portfolio, where the parsers look for it. */
	private static byte[] document(String title, String printed, MusterFiles.Drawing content) {
		LocalDate date = LocalDate.parse(printed);
		return MusterFiles.file(title, BANK, date, PDRectangle.A4, sheet -> {
			letterhead(sheet);
			float y = 694;
			for (Row row : List.of(
				text("Depotinhaber:", "Anna Muster"),
				text("Direkt-Depot Nr.:", NUMBER),
				text("Datum:", MusterFiles.day(date)),
				text("Seite:", "1 von 1"))) {
				sheet.text(MusterFiles.PLAIN, 10, 335, y, row.label());
				sheet.text(MusterFiles.PLAIN, 10, 435, y, row.value());
				y -= 14;
			}
			content.draw(sheet);
			sheet.color(MusterFiles.GRAY);
			sheet.line(57, 72, 538);
			sheet.text(MusterFiles.PLAIN, 7, 57, 58, BANK + " · Bankplatz 1 · 00000 Musterstadt");
			sheet.text(MusterFiles.PLAIN, 7, 57, 46, INVENTED);
			sheet.text(MusterFiles.PLAIN, 7, 57, 34, LAYOUT);
		});
	}

	private static void letterhead(Sheet sheet) throws IOException {
		sheet.color(MusterFiles.MARK);
		sheet.right(MusterFiles.BOLD, 40, 538, 735, "MUSTER");
		sheet.color(COLOR);
		sheet.box(0, 822, 595, 20);
		sheet.text(MusterFiles.BOLD, 18, 57, 780, BANK);
		sheet.color(MusterFiles.GRAY);
		sheet.text(MusterFiles.PLAIN, 7, 57, 712, BANK + " · Bankplatz 1 · 00000 Musterstadt");
		sheet.color(Color.BLACK);
		float y = 694;
		for (String line : MusterFiles.FAMILY) {
			sheet.text(MusterFiles.PLAIN, 11, 57, y, line);
			y -= 14;
		}
	}

	private static String day(String day) {
		return MusterFiles.day(LocalDate.parse(day));
	}

}
