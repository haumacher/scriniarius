/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.awt.Color;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.common.PDRectangle;

import de.haumacher.scriniarius.MusterFiles.Company;

/**
 * The letters of the invented Muster household: those about contracts of phase 4 (insurance policies, changes, bills with advance payments, the statements of the loan) and the
 * one of the school of phase 6.
 */
final class MusterLetters {

	private static final String FOLDER = "4-vertraege/";

	private static final Company INSURER = new Company("Musterschutz Versicherung AG", "Wohnen · Gesundheit · Haftpflicht", "Schirmallee 1",
		"00000 Musterstadt", null, new Color(0x2B, 0x4C, 0x7E));

	private static final Company UTILITY = new Company("Stadtwerke Musterstadt", "Strom · Wasser · Wärme", "Turbinenweg 2",
		"00000 Musterstadt", null, new Color(0x0F, 0x76, 0x6E));

	private static final Company NEW_UTILITY = new Company("Ökostrom Musterwind GmbH", "Strom aus Wind und Sonne", "Rotorstraße 9",
		"00000 Musterstadt", null, new Color(0x4D, 0x7C, 0x0F));

	private static final Company LENDER = new Company("Beispielbank Baufinanzierung", "Eine Abteilung der Beispielbank", "Bankplatz 1",
		"00000 Musterstadt", null, new Color(0x2E, 0x6B, 0x4F));

	/** A line of a letter: text, or an amount with what it is for. */
	private record Line(String text, String amount, boolean isTotal) {
		// Values only.
	}

	private static final Company SCHOOL = new Company("Musterschule Musterstadt", "Gesamtschule der Stadt", "Schulstraße 4",
		"00000 Musterstadt", null, new Color(0x8A, 0x4B, 0x14));

	private MusterLetters() {
		// No instances.
	}

	/** Adds the letters of phase 4, and the one of phase 6. */
	static void add(Map<String, byte[]> files) {
		policy(files, "ZZ 333", "Zahnzusatzversicherung", "Versichert: Lina Muster", "Monatlicher Beitrag", 6000, "danach jeden Monat");
		policy(files, "WG 204", "Wohngebäudeversicherung", "Versichert: Einfamilienhaus, Musterweg 7, 00000 Musterstadt", "Monatlicher Beitrag", 10000,
			"danach jeden Monat");
		policy(files, "PH 118", "Privathaftpflichtversicherung", "Versichert: Familie Muster", "Jährlicher Beitrag", 2500, "danach jedes Jahr im Januar");

		files.put(FOLDER + "2025-06-12-Beitrag-ZZ-333.pdf", letter(INSURER, LocalDate.of(2025, 6, 12), "Versicherungsnummer", "ZZ 333", "Neuer Beitrag ab Juli 2025", List.of(
			text("Die Kosten für Zahnersatz sind gestiegen. Deshalb passen wir den Beitrag Ihrer Zahnzusatzversicherung an."),
			amount("Monatlicher Beitrag bis 30.06.2025", 6000),
			total("Monatlicher Beitrag ab 01.07.2025", 6300),
			text("Der Betrag wird wie bisher am 10. jedes Monats abgebucht. Sie müssen nichts tun."))));

		files.put(FOLDER + "2026-01-05-Jahresauszug-990088.pdf", loan(LocalDate.of(2026, 1, 5), "Jahresauszug 2025", "01.01.2025", "31.12.2025", "3,00 %",
			19000000, 1080000, 562929, "Ihre Zinsbindung endet am 31.12.2025. Über den neuen Zinssatz informieren wir Sie."));
		files.put(FOLDER + "2026-04-10-Zwischenauszug-990088.pdf", loan(LocalDate.of(2026, 4, 10), "Zwischenauszug zum 31.03.2026", "01.01.2026", "31.03.2026",
			"3,20 %, seit 01.01.2026", 18482929, 270000, 147537, "Die monatliche Rate bleibt bei 900,00 €."));

		files.put(FOLDER + "2026-01-14-Jahresrechnung-4711.pdf", letter(UTILITY, LocalDate.of(2026, 1, 14), "Vertragsnummer", "4711", "Jahresrechnung Strom SW-2026-0417", List.of(
			text("Abrechnungszeitraum: 01.01.2025 bis 31.12.2025"),
			amount("Grundpreis, 12 Monate", 14400),
			amount("Verbrauch 3.520 kWh zu 0,30 €", 105600),
			total("Rechnungssumme", 120000),
			amount("abzüglich 12 Abschläge zu 95,00 €", -114000),
			total("Noch zu zahlen", 6000),
			text("Den Betrag buchen wir am 26.01.2026 von Ihrem Konto ab."))));
		files.put(FOLDER + "2026-02-20-Kuendigung-4711.pdf", letter(UTILITY, LocalDate.of(2026, 2, 20), "Vertragsnummer", "4711", "Bestätigung Ihrer Kündigung", List.of(
			text("Ihre Kündigung haben wir erhalten. Der Stromvertrag 4711 endet am 31.03.2026."),
			text("Danach buchen wir keine Abschläge mehr ab. Die Schlussrechnung bekommen Sie im April."))));
		files.put(FOLDER + "2026-02-24-Vertrag-88120.pdf", letter(NEW_UTILITY, LocalDate.of(2026, 2, 24), "Vertragsnummer", "88120", "Willkommen bei Musterwind", List.of(
			text("Ab dem 01.04.2026 beliefern wir Sie im Musterweg 7 mit Strom."),
			total("Monatlicher Abschlag", 9000),
			text("Den ersten Abschlag buchen wir am 07.04.2026 ab, danach jeden Monat am 7."))));
		files.put(FOLDER + "2026-04-16-Schlussrechnung-4711.pdf", letter(UTILITY, LocalDate.of(2026, 4, 16), "Vertragsnummer", "4711", "Schlussrechnung Strom SW-2026-0931", List.of(
			text("Abrechnungszeitraum: 01.01.2026 bis 31.03.2026"),
			amount("Grundpreis, 3 Monate", 3660),
			amount("Verbrauch 745 kWh zu 0,32 €", 23840),
			total("Rechnungssumme", 27500),
			amount("abzüglich Abschläge 95,00 € + 102,00 € + 102,00 €", -29900),
			total("Ihr Guthaben", 2400),
			text("Das Guthaben überweisen wir am 28.04.2026 auf Ihr Konto."))));

		files.put("6-auswertungen/2026-08-19-Elternbrief.pdf", letter(SCHOOL, LocalDate.of(2026, 8, 19), "Klasse", "7b", "Beginn des Schuljahrs 2026/27", List.of(
			text("Liebe Eltern von Lina,"),
			text("der Unterricht beginnt am 31.08.2026 um 8:00 Uhr. Der Stundenplan hängt in der Eingangshalle."),
			text("Der erste Elternabend der Klasse 7b ist am 15.09.2026 um 19:30 Uhr."))));
	}

	private static void policy(Map<String, byte[]> files, String number, String title, String insured, String premium, long cents, String later) {
		files.put(FOLDER + "2022-01-03-Versicherungsschein-" + number.replace(' ', '-') + ".pdf",
			letter(INSURER, LocalDate.of(2022, 1, 3), "Versicherungsnummer", number, "Versicherungsschein " + title, List.of(
				text(insured),
				text("Beginn: 01.01.2022. Der Vertrag verlängert sich jedes Jahr, wenn er nicht gekündigt wird."),
				total(premium, cents),
				text("Den ersten Beitrag buchen wir am 10.01.2022 ab, " + later + "."),
				text("Beiträge für mehrere Verträge buchen wir in einer Summe ab."))));
	}

	private static byte[] loan(LocalDate date, String title, String from, String to, String rate, long before, long paid, long interest, String note) {
		return letter(LENDER, date, "Darlehensnummer", "990088", title, List.of(
			text("Zeitraum: " + from + " bis " + to + ". Zinssatz pro Jahr: " + rate),
			amount("Restschuld zu Beginn", before),
			amount("Ihre Zahlungen", -paid),
			amount("Zinsen", interest),
			total("Restschuld am " + to, before - paid + interest),
			text("Die Zinsen berechnen wir jeden Monat aus der Restschuld am Monatsanfang."),
			text(note)));
	}

	private static Line text(String text) {
		return new Line(text, null, false);
	}

	private static Line amount(String text, long cents) {
		return new Line(text, MusterFiles.money(cents) + " €", false);
	}

	private static Line total(String text, long cents) {
		return new Line(text, MusterFiles.money(cents) + " €", true);
	}

	/** A letter on one page. */
	private static byte[] letter(Company from, LocalDate date, String numberLabel, String number, String title, List<Line> lines) {
		return MusterFiles.file(title, from.name(), date, PDRectangle.A4, sheet -> {
			sheet.color(MusterFiles.MARK);
			sheet.right(MusterFiles.BOLD, 40, 538, 735, "MUSTER");
			sheet.color(from.color());
			sheet.box(0, 822, 595, 20);
			sheet.text(MusterFiles.BOLD, 18, 57, 780, from.name());
			sheet.color(MusterFiles.GRAY);
			sheet.text(MusterFiles.PLAIN, 9, 57, 766, from.trade());
			sheet.text(MusterFiles.PLAIN, 7, 57, 712, from.name() + " · " + from.street() + " · " + from.town());

			sheet.color(Color.BLACK);
			float y = 694;
			for (String line : MusterFiles.FAMILY) {
				sheet.text(MusterFiles.PLAIN, 11, 57, y, line);
				y -= 14;
			}
			sheet.text(MusterFiles.PLAIN, 10, 365, 694, numberLabel);
			sheet.right(MusterFiles.PLAIN, 10, 538, 694, number);
			sheet.text(MusterFiles.PLAIN, 10, 365, 680, "Datum");
			sheet.right(MusterFiles.PLAIN, 10, 538, 680, MusterFiles.day(date));

			sheet.text(MusterFiles.BOLD, 15, 57, 610, title);
			y = 580;
			for (Line line : lines) {
				if (line.isTotal()) {
					sheet.line(57, y + 13, 538);
				}
				sheet.text(line.isTotal() ? MusterFiles.BOLD : MusterFiles.PLAIN, 10, 57, y, line.text());
				if (line.amount() != null) {
					sheet.right(line.isTotal() ? MusterFiles.BOLD : MusterFiles.PLAIN, 10, 538, y, line.amount());
				}
				y -= line.amount() == null || line.isTotal() ? 26 : 18;
			}
			sheet.text(MusterFiles.PLAIN, 10, 57, y - 14, "Mit freundlichen Grüßen");
			sheet.text(MusterFiles.PLAIN, 10, 57, y - 28, from.name());

			sheet.color(MusterFiles.GRAY);
			sheet.line(57, 84, 538);
			sheet.text(MusterFiles.PLAIN, 8, 57, 70, from.name());
			sheet.text(MusterFiles.PLAIN, 8, 57, 59, from.street());
			sheet.text(MusterFiles.PLAIN, 8, 57, 48, from.town());
			sheet.text(MusterFiles.PLAIN, 8, 57, 26, MusterFiles.INVENTED);
		});
	}

}
