/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.pdfbox.pdmodel.common.PDRectangle;

/**
 * The bank documents of the invented Muster household, phases 2 and 3: what is on its accounts, and the statements and exports that
 * state it.
 *
 * <p>
 * The statements have the layout the parser <code>ING:Kontoauszug</code> reads, the export the one of
 * <code>ING:Umsatzanzeige</code>, since only a layout a parser knows is booked. They say so, and that they are no documents of
 * that bank. The documents of the Sparbank Nordlicht have a layout no parser knows.
 * </p>
 */
final class MusterStatements {

	private static final String FOLDER = "2-bankdokumente/";

	/** What the new balance of the wrong statement is too low by, in cents. */
	private static final long ERROR = 10000;

	private static final Color BANK = new Color(0x2E, 0x6B, 0x4F);

	private static final Color OTHER_BANK = new Color(0x1D, 0x3F, 0x72);

	private static final String LAYOUT =
		"Aufbau wie ein Auszug der ING-DiBa, damit Scriniarius ihn lesen kann. Dies ist kein Dokument dieser Bank.";

	private static final String INVENTED = "Muster – frei erfundener Kontoauszug, kein wirkliches Konto";

	/** A line of an account, the amount in cents, below zero for money spent. */
	private record Line(LocalDate day, String kind, String payee, String purpose, long cents) {
		// Values only.
	}

	/** What is on an account in some time, with the balance before it. */
	private record Statement(LocalDate from, LocalDate to, long opening, List<Line> lines) {
		long closing() {
			return opening + lines.stream().mapToLong(Line::cents).sum();
		}

		/** The next one, which begins with the balance this one ends with. */
		Statement next(LocalDate end, Line... further) {
			return new Statement(to.plusDays(1), end, closing(), List.of(further));
		}
	}

	/** Whose account it is and where. */
	private record Account(String bank, String kind, String iban, List<String> holder) {
		/** The last ten digits. */
		String number() {
			return iban.replace(" ", "").substring(12);
		}
	}

	private static final Account FAMILY = new Account("Beispielbank", "Girokonto", "DE17 9990 0002 0000 0002 00", MusterFiles.FAMILY);

	private static final Account CLUB = new Account("Musterbank", "Vereinskonto", "DE68 9990 0003 0000 0003 00",
		List.of("Verein Muster e. V.", "Sportplatzweg 1", "00000 Musterstadt"));

	private static final Account SAVINGS = new Account("Sparbank Nordlicht", "Sparkonto", "DE22 9990 0004 0000 0004 00", MusterFiles.FAMILY);

	/* The bank has given 25 euros for opening the account in November. */
	private static final Statement DECEMBER = new Statement(LocalDate.of(2024, 12, 1), LocalDate.of(2024, 12, 31), 2500, List.of(
		line("2024-12-02", "Gutschrift", "Anna Muster", "Umzug vom Girokonto bei der Musterbank", 172980),
		loan("2024-12-02", "Dezember 2024"),
		electricity("2024-12-05", "Dezember 2024"),
		groceries("2024-12-06", -8635),
		insurance("2024-12-10", "WG 204, ZZ 333", -16000),
		garage("2024-12-16", "Dezember 2024"),
		groceries("2024-12-20", -7420),
		salary("2024-12-30", "Dezember 2024")));

	private static final Statement JANUARY = DECEMBER.next(LocalDate.of(2025, 1, 31),
		loan("2025-01-02", "Januar 2025"),
		groceries("2025-01-03", -6480),
		electricity("2025-01-06", "Januar 2025"),
		line("2025-01-08", "Lastschrift", "Versandhaus Musterpaket", "Bestellung 302-1187", -3999),
		insurance("2025-01-10", "WG 204, ZZ 333, PH 118", -18500),
		garage("2025-01-15", "Januar 2025"),
		groceries("2025-01-24", -7115),
		salary("2025-01-30", "Januar 2025"));

	private static final Statement FEBRUARY = JANUARY.next(LocalDate.of(2025, 2, 28),
		loan("2025-02-03", "Februar 2025"),
		electricity("2025-02-05", "Februar 2025"),
		groceries("2025-02-07", -5840),
		insurance("2025-02-10", "WG 204, ZZ 333", -16000),
		line("2025-02-13", "Bargeldauszahlung", "Geldautomat Musterplatz", "Auszahlung mit Karte", -20000),
		garage("2025-02-17", "Februar 2025"),
		groceries("2025-02-21", -8210),
		salary("2025-02-27", "Februar 2025"));

	private static final Statement MARCH = FEBRUARY.next(LocalDate.of(2025, 3, 31),
		loan("2025-03-03", "März 2025"),
		electricity("2025-03-05", "März 2025"),
		groceries("2025-03-07", -6990),
		insurance("2025-03-10", "WG 204, ZZ 333", -16000),
		line("2025-03-12", "Überweisung", "Dachdeckerei Musterziegel GmbH", "Rechnung D-2025-031", -34510),
		line("2025-03-14", "Zins/Dividende WP", "ACME AG", "Dividende für 20 Aktien", 2400),
		garage("2025-03-17", "März 2025"),
		line("2025-03-19", "Lastschrift", "Versandhaus Musterpaket", "Bestellung 302-2954", -5490),
		groceries("2025-03-26", -9125),
		salary("2025-03-28", "März 2025"));

	/* The wrong one of phase 2. */
	private static final Statement APRIL_DRAFT = MARCH.next(LocalDate.of(2025, 4, 30),
		loan("2025-04-01", "April 2025"),
		electricity("2025-04-07", "April 2025"),
		salary("2025-04-29", "April 2025"));

	private static final Statement APRIL = MARCH.next(LocalDate.of(2025, 4, 30),
		loan("2025-04-01", "April 2025"),
		groceries("2025-04-04", -7360),
		electricity("2025-04-07", "April 2025"),
		insurance("2025-04-10", "WG 204, ZZ 333", -16000),
		transfer("2025-04-11", "Dachdeckerei Musterziegel GmbH", "Rechnung D-2025-044", -29750),
		transfer("2025-04-14", "Heizungsbau Musterwarm GmbH", "Rechnung H-25-0188 abzüglich 2 % Skonto", -9800),
		garage("2025-04-15", "April 2025"),
		transfer("2025-04-16", "Vermessungsbüro Musterpunkt", "Rechnung V-2025-07", -59500),
		transfer("2025-04-17", "Malerbetrieb Musterpinsel", "Rechnung M-2025-118, erste Rate", -6000),
		transfer("2025-04-22", "Dachdeckerei Musterziegel GmbH", "Rechnung D-2025-052", -23800),
		transfer("2025-04-24", "Elektro Musterstrom", "Elektroarbeiten im April", -8925),
		groceries("2025-04-25", -8815),
		salary("2025-04-29", "April 2025"));

	private static final Statement MAY = APRIL.next(LocalDate.of(2025, 5, 31),
		loan("2025-05-02", "Mai 2025"),
		electricity("2025-05-05", "Mai 2025"),
		groceries("2025-05-09", -6745),
		insurance("2025-05-12", "WG 204, ZZ 333", -16000),
		transfer("2025-05-13", "Dachdeckerei Musterziegel GmbH", "Anzahlung Dachrinne Nordseite", -15000),
		garage("2025-05-15", "Mai 2025"),
		transfer("2025-05-19", "Malerbetrieb Musterpinsel", "Rechnung M-2025-118, Rest", -4000),
		groceries("2025-05-23", -7930),
		salary("2025-05-28", "Mai 2025"));

	private static final Statement CLUB_JANUARY = new Statement(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31), 50000, List.of(
		line("2025-01-08", "Gutschrift", "Petra Beispiel", "Mitgliedsbeitrag 2025", 6000),
		line("2025-01-15", "Lastschrift", "Sporthalle Musterstadt", "Hallenmiete Januar 2025", -8500),
		line("2025-01-22", "Gutschrift", "Max Beispiel", "Mitgliedsbeitrag 2025", 6000)));

	private static final Statement SAVINGS_JANUARY = new Statement(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31), 120000, List.of(
		line("2025-01-07", "Eingang", "Oma Beispiel", "Für Lina", 5000),
		line("2025-01-20", "Ausgang", "Fahrradladen Musterrad", "Helm für Lina", -3995)));

	private MusterStatements() {
		// No instances.
	}

	/** Adds the documents of phase 2, and the statements of phase 3. */
	static void add(Map<String, byte[]> files) {
		files.put(FOLDER + "girokonto-2024-12.pdf", statement(FAMILY, DECEMBER, DECEMBER.closing()));
		files.put(FOLDER + "girokonto-2025-01.pdf", statement(FAMILY, JANUARY, JANUARY.closing()));
		files.put(FOLDER + "girokonto-2025-02.pdf", statement(FAMILY, FEBRUARY, FEBRUARY.closing()));
		files.put(FOLDER + "girokonto-2025-03.pdf", statement(FAMILY, MARCH, MARCH.closing()));
		files.put(FOLDER + "girokonto-2025-04-fehlerhaft.pdf", statement(FAMILY, APRIL_DRAFT, APRIL_DRAFT.closing() - ERROR));
		files.put(FOLDER + "girokonto-umsaetze.csv", export(FAMILY, LocalDate.of(2025, 2, 14), JANUARY, FEBRUARY));
		files.put(FOLDER + "vereinskonto-2025-01.pdf", statement(CLUB, CLUB_JANUARY, CLUB_JANUARY.closing()));
		files.put(FOLDER + "sparbank-umsaetze.csv", unknownExport(SAVINGS_JANUARY));
		files.put(FOLDER + "sparbank-2025-01.pdf", unknownStatement(SAVINGS, SAVINGS_JANUARY));
		files.put("3-zuordnung/girokonto-2025-04.pdf", statement(FAMILY, APRIL, APRIL.closing()));
		files.put("3-zuordnung/girokonto-2025-05.pdf", statement(FAMILY, MAY, MAY.closing()));
	}

	private static Line line(String day, String kind, String payee, String purpose, long cents) {
		return new Line(LocalDate.parse(day), kind, payee, purpose, cents);
	}

	private static Line transfer(String day, String payee, String purpose, long cents) {
		return line(day, "Überweisung", payee, purpose, cents);
	}

	private static Line loan(String day, String month) {
		return line(day, "Lastschrift", "Beispielbank Baufinanzierung", "Darlehen 990088, Rate " + month, -90000);
	}

	private static Line electricity(String day, String month) {
		return line(day, "Lastschrift", "Stadtwerke Musterstadt", "Vertrag 4711, Abschlag Strom " + month, -9500);
	}

	private static Line insurance(String day, String contracts, long cents) {
		return line(day, "Lastschrift", "Musterschutz Versicherung AG", "Verträge " + contracts, cents);
	}

	private static Line garage(String day, String month) {
		return line(day, "Dauerauftrag", "Garagenhof Musterring", "Miete Stellplatz 12, " + month, -5500);
	}

	private static Line groceries(String day, long cents) {
		return line(day, "Lastschrift", "Supermarkt Musterkorb", "Einkauf mit Karte", cents);
	}

	private static Line salary(String day, String month) {
		return line(day, "Gehalt/Rente", "Muster AG", "Gehalt " + month, 250000);
	}

	/** A statement on one page a parser reads. */
	private static byte[] statement(Account account, Statement statement, long closing) {
		String title = "Kontoauszug " + MusterFiles.day(statement.from()) + " bis " + MusterFiles.day(statement.to());
		return MusterFiles.file(title, account.bank(), statement.to(), PDRectangle.A4, sheet -> {
			letterhead(sheet, account, BANK);
			sheet.color(Color.BLACK);
			float y = 694;
			for (List<String> value : List.of(
				List.of("Datum", MusterFiles.day(statement.to())),
				List.of("Auszugsnummer", String.valueOf(statement.to().getMonthValue())),
				List.of("Alter Saldo", MusterFiles.money(statement.opening()) + " Euro"),
				List.of("Neuer Saldo", MusterFiles.money(closing) + " Euro"),
				List.of("Seite", "1 von 1"),
				List.of("IBAN", account.iban()))) {
				sheet.text(MusterFiles.PLAIN, 10, 335, y, value.get(0));
				sheet.right(MusterFiles.PLAIN, 10, 538, y, value.get(1));
				y -= 14;
			}
			sheet.text(MusterFiles.BOLD, 12, 57, 590, account.kind() + " Nummer " + account.number());
			sheet.text(MusterFiles.PLAIN, 10, 57, 574, "Kontoauszug");
			sheet.text(MusterFiles.PLAIN, 10, 57, 560, "Zeitraum: " + MusterFiles.day(statement.from()) + " bis " + MusterFiles.day(statement.to()));

			sheet.text(MusterFiles.BOLD, 10, 57, 530, "Buchung");
			sheet.text(MusterFiles.BOLD, 10, 120, 530, "Valuta");
			sheet.text(MusterFiles.BOLD, 10, 185, 530, "Vorgang");
			sheet.right(MusterFiles.BOLD, 10, 538, 530, "Euro");
			sheet.line(57, 524, 538);
			y = 508;
			for (Line line : statement.lines()) {
				sheet.text(MusterFiles.PLAIN, 10, 57, y, MusterFiles.day(line.day()));
				sheet.text(MusterFiles.PLAIN, 10, 120, y, MusterFiles.day(line.day()));
				// The parser tells the kind from the payee by the gap.
				sheet.text(MusterFiles.PLAIN, 10, 185, y, line.kind());
				sheet.text(MusterFiles.PLAIN, 10, 285, y, line.payee());
				sheet.right(MusterFiles.PLAIN, 10, 538, y, MusterFiles.money(line.cents()));
				sheet.text(MusterFiles.PLAIN, 10, 185, y - 13, line.purpose());
				y -= 32;
			}
			sheet.line(57, y + 12, 538);
			y -= 4;
			sheet.text(MusterFiles.BOLD, 10, 185, y, "Neuer Saldo");
			sheet.right(MusterFiles.BOLD, 10, 538, y, MusterFiles.money(closing));
			footer(sheet, account, LAYOUT);
		});
	}

	/** A statement on one page whose words and columns no parser knows. */
	private static byte[] unknownStatement(Account account, Statement statement) {
		return MusterFiles.file("Auszug", account.bank(), statement.to(), PDRectangle.A4, sheet -> {
			letterhead(sheet, account, OTHER_BANK);
			sheet.color(Color.BLACK);
			sheet.text(MusterFiles.BOLD, 12, 57, 600,
				"Auszug für die Zeit vom " + MusterFiles.day(statement.from()) + " bis " + MusterFiles.day(statement.to()));
			sheet.text(MusterFiles.PLAIN, 10, 57, 578, "IBAN");
			sheet.text(MusterFiles.PLAIN, 10, 157, 578, account.iban());
			sheet.text(MusterFiles.PLAIN, 10, 57, 562, "Stand zu Beginn");
			sheet.right(MusterFiles.PLAIN, 10, 538, 562, MusterFiles.money(statement.opening()));
			sheet.text(MusterFiles.BOLD, 10, 57, 532, "Buchungstag");
			sheet.text(MusterFiles.BOLD, 10, 140, 532, "Art");
			sheet.text(MusterFiles.BOLD, 10, 230, 532, "Wer");
			sheet.right(MusterFiles.BOLD, 10, 538, 532, "Betrag");
			sheet.line(57, 526, 538);
			float y = 510;
			for (Line line : statement.lines()) {
				sheet.text(MusterFiles.PLAIN, 10, 57, y, MusterFiles.day(line.day()));
				sheet.text(MusterFiles.PLAIN, 10, 140, y, line.kind());
				sheet.text(MusterFiles.PLAIN, 10, 230, y, line.payee());
				sheet.right(MusterFiles.PLAIN, 10, 538, y, trailingSign(line.cents()));
				y -= 18;
			}
			sheet.text(MusterFiles.BOLD, 10, 57, y - 12, "Stand am Ende");
			sheet.right(MusterFiles.BOLD, 10, 538, y - 12, MusterFiles.money(statement.closing()));
			footer(sheet, account, null);
		});
	}

	private static String trailingSign(long cents) {
		return MusterFiles.money(Math.abs(cents)) + (cents < 0 ? "-" : "");
	}

	private static void letterhead(MusterFiles.Sheet sheet, Account account, Color color) throws IOException {
		sheet.color(MusterFiles.MARK);
		sheet.right(MusterFiles.BOLD, 40, 538, 735, "MUSTER");
		sheet.color(color);
		sheet.box(0, 822, 595, 20);
		sheet.text(MusterFiles.BOLD, 18, 57, 780, account.bank());
		sheet.color(MusterFiles.GRAY);
		sheet.text(MusterFiles.PLAIN, 7, 57, 712, account.bank() + " · Bankplatz 1 · 00000 Musterstadt");
		sheet.color(Color.BLACK);
		float y = 694;
		for (String line : account.holder()) {
			sheet.text(MusterFiles.PLAIN, 11, 57, y, line);
			y -= 14;
		}
	}

	private static void footer(MusterFiles.Sheet sheet, Account account, String note) throws IOException {
		sheet.color(MusterFiles.GRAY);
		sheet.line(57, 72, 538);
		sheet.text(MusterFiles.PLAIN, 7, 57, 58, account.bank() + " · Bankplatz 1 · 00000 Musterstadt");
		sheet.text(MusterFiles.PLAIN, 7, 57, 46, INVENTED);
		if (note != null) {
			sheet.text(MusterFiles.PLAIN, 7, 57, 34, note);
		}
	}

	/** The lines up to the given day, the last one first, each with the balance after it. It is made on the next day, so that no line is missing. */
	private static byte[] export(Account account, LocalDate until, Statement... statements) {
		List<String> rows = new ArrayList<>();
		long balance = statements[0].opening();
		for (Statement statement : statements) {
			for (Line line : statement.lines()) {
				if (line.day().isAfter(until)) {
					continue;
				}
				balance += line.cents();
				String day = MusterFiles.day(line.day());
				// The bank writes the names in capitals here.
				rows.add(String.join(";", day, day, line.payee().toUpperCase(Locale.GERMANY), line.kind(), line.purpose(), "",
					MusterFiles.money(balance), "EUR", MusterFiles.money(line.cents()), "EUR"));
			}
		}
		Collections.reverse(rows);
		List<String> result = new ArrayList<>(List.of(
			"Umsatzanzeige;Datei erstellt am: " + MusterFiles.day(until.plusDays(1)) + " 08:30",
			"",
			"IBAN;" + account.iban(),
			"Kontoname;" + account.kind(),
			"Bank;" + account.bank(),
			"Kunde;" + account.holder().get(0),
			"Zeitraum;" + MusterFiles.day(statements[0].from()) + " - " + MusterFiles.day(until),
			"Saldo;" + MusterFiles.money(balance) + ";EUR",
			"",
			"Sortierung;Datum absteigend",
			"",
			"Muster: Alle Umsätze sind frei erfunden. " + LAYOUT.replace("Auszug", "Export"),
			"",
			"Buchung;Wertstellungsdatum;Auftraggeber/Empfänger;Buchungstext;Verwendungszweck;Referenz;Saldo;Währung;Betrag;Währung"));
		result.addAll(rows);
		return text(result);
	}

	/** An export with columns no parser knows. */
	private static byte[] unknownExport(Statement statement) {
		List<String> result = new ArrayList<>(List.of(
			"Sparbank Nordlicht;Umsatzliste (Muster, frei erfunden)",
			"Tag;Wer;Wofür;Euro"));
		statement.lines().forEach(line -> result.add(
			String.join(";", MusterFiles.day(line.day()), line.payee(), line.purpose(), MusterFiles.money(line.cents()))));
		return text(result);
	}

	private static byte[] text(List<String> lines) {
		return (String.join("\r\n", lines) + "\r\n").getBytes(Charset.forName("ISO-8859-15"));
	}

}
