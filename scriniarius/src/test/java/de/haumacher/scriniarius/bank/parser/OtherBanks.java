/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.bank.parser.result.DocumentKind;

/**
 * Documents in the layouts banks have, with scripts for them written by what <code>FORMS.md</code> says and nothing else. The banks and all
 * data are invented.
 */
public final class OtherBanks {

	/** Reads {@link #A1} and the documents like it. */
	static final WrittenParser DISTRIBUTION = new WrittenParser("Musterkasse:Ausschuettung", DocumentKind.DISTRIBUTION, """
		pdf
		Musterkasse Beispielstadt
		Ausschüttung Investmentfonds
		Zahlbarkeitstag
		Ausmachender Betrag""", """
		bank: "Musterkasse Beispielstadt"
		portfolio: $doc.bankTextBeside("Depotnummer")
		isin: $doc.bankTextBelow("ISIN")
		wkn: $doc.bankTextBelow("(WKN)")
		security: $doc.bankTextBelow("Wertpapierbezeichnung")
		day: $doc.bankTextBeside("Zahlbarkeitstag")
		quantity: $doc.bankTextBelow("Nominale")
		price: $doc.bankTextBeside("Ausschüttung pro St.")
		gross: $doc.bankLineAmount("Ausschüttung")
		charges: $doc.bankCharges({"Kapitalertragsteuer": "tax", "Solidaritätszuschlag": "tax", "Kirchensteuer": "tax"})
		net: $doc.bankLineAmount("Ausmachender Betrag")
		paymentDay: $doc.bankTextAfter("mit Wertstellung", before: "zu Gunsten")
		iban: $doc.bankTextAfter("zu Gunsten des Kontos")
		label: "Ausschüttung Investmentfonds"
		reference: $doc.bankTextBeside("Abrechnungsnr.")""");

	/** Reads {@link #B1} and the documents like it. */
	static final WrittenParser STATEMENT = new WrittenParser("Volksbank-Musterland:Kontoauszug", DocumentKind.ACCOUNT_STATEMENT, """
		pdf
		Volksbank Musterland eG
		Kontoauszug Nr.
		alter Kontostand vom
		Bu-Tag""", """
		bank: "Volksbank Musterland eG"
		iban: $doc.bankTextBeside("IBAN")
		openingDay: $doc.bankTextAfter("alter Kontostand vom")
		to: $doc.bankTextAfter("neuer Kontostand vom")
		openingBalance: $doc.bankLineAmount("alter Kontostand")
		closingBalance: $doc.bankLineAmount("neuer Kontostand")
		lines: $doc.bankRows(["Bu-Tag", "Wert", "Vorgang", "Soll", "Haben"])
		lines.day: $row["Bu-Tag"]
		lines.valueDay: $row["Wert"]
		lines.amount: bankDebitOrCredit($row["Soll"], $row["Haben"])
		lines.bookingText: $row["Vorgang"].bankLine(1)
		lines.counterparty: $row["Vorgang"].bankLine(2)
		lines.purpose: $row["Vorgang"].bankLinesFrom(3)
		lines.endToEndReference: $row["Vorgang"].bankTextAfter("EREF:", before: "MREF:")
		lines.mandateReference: $row["Vorgang"].bankTextAfter("MREF:")""");

	private OtherBanks() {
		// Static data only.
	}

	static BinaryData distribution(String no, String day, String fund, String isin, String wkn, String units, String per, String gross, String[][] taxes, String net) {
		ArtificialPdf p = new ArtificialPdf();
		p.size(14).text(60, 60, "Musterkasse Beispielstadt").size(8).text(60, 80, "Musterkasse Beispielstadt - Marktplatz 1 - 99999 Beispielstadt");
		p.size(9).text(60, 110, "Frau").text(60, 122, "Erika Beispiel").text(60, 134, "Musterweg 3").text(60, 146, "99999 Beispielstadt");
		p.text(350, 110, "Depotnummer").text(450, 110, no).text(350, 122, "Abrechnungsnr.").text(450, 122, "7" + isin.substring(5, 11) + "01").text(350, 134, "Datum").text(450, 134, day);
		p.text(350, 146, "Seite").text(450, 146, "1 / 2");
		p.size(12).text(60, 200, "Ausschüttung Investmentfonds").size(9);
		p.text(60, 230, "Nominale").text(160, 230, "Wertpapierbezeichnung").text(400, 230, "ISIN").text(490, 230, "(WKN)");
		p.text(60, 244, "Stück " + units).text(160, 244, fund).text(400, 244, isin).text(490, 244, "(" + wkn + ")");
		p.text(160, 256, "INHABER-ANTEILE");
		p.text(60, 290, "Zahlbarkeitstag").text(160, 290, day).text(330, 290, "Ausschüttung pro St.").right(530, 290, per + " EUR");
		p.text(60, 304, "Bestandsstichtag").text(160, 304, "14.02.2031").text(330, 304, "Geschäftsjahr").right(530, 304, "01.01.2030 - 31.12.2030");
		p.text(60, 340, "Ausschüttung").right(530, 340, gross + " EUR");
		float y = 354;
		p.text(80, y, "steuerfreier Anteil gemäß Teilfreistellung (30 %)").right(400, y, "3,38 EUR");
		for (String[] tax : taxes) {
			y += 14;
			p.text(60, y, tax[0]).right(530, y, tax[1] + "- EUR");
		}
		p.text(60, y + 24, "Ausmachender Betrag").right(530, y + 24, net + " EUR");
		p.text(60, y + 50, "Den Betrag buchen wir mit Wertstellung " + day + " zu Gunsten des Kontos DE02120300000000202051 (BLZ 120 300 00).");
		p.newPage().size(7).text(450, 40, "Seite 2 / 2");
		for (int n = 0; n < 45; n++) {
			p.text(60, 70 + n * 12, "Ausschüttungen aus Investmentfonds unterliegen der Kapitalertragsteuer, dem Solidaritätszuschlag und ggf. der Kirchensteuer. Der ausmachende Betrag gilt als anerkannt (" + n + ").");
		}
		return BinaryDataFactory.createBinaryData(p.toPdf(), "application/pdf", "ausschuettung.pdf");
	}

	private static final String[][] TAX = { { "Kapitalertragsteuer 25 % auf 7,90 EUR", "1,98" }, { "Solidaritätszuschlag 5,5 % auf 1,98 EUR", "0,11" } };

	static final BinaryData A1 = distribution("4711000815", "21.02.2031", "BEISPIEL-TECHNOLOGIE CF", "DE000A1EWWW0", "A1EWWW", "125", "0,09", "11,25", new String[0][], "11,25");

	static final BinaryData A2 = distribution("4711000815", "22.05.2031", "MUSTER RENTEN PLUS", "DE0007164600", "716460", "40,5", "0,2786", "11,28", TAX, "9,19");

	static final BinaryData A3 = distribution("4711000815", "20.08.2031", "WELT AKTIEN A", "DE0008404005", "840400", "1.250", "1,02", "1.275,00",
		new String[][] { { "Kapitalertragsteuer 24,45 % auf 892,50 EUR", "218,21" }, { "Solidaritätszuschlag 5,5 % auf 218,21 EUR", "12,00" }, { "Kirchensteuer 9 % auf 218,21 EUR", "19,63" } }, "1.025,16");

	static BinaryData statement(String no, String from, String to, String opening, String closing, String carry, String[][] lines, int split) {
		ArtificialPdf p = new ArtificialPdf();
		String year = to.substring(6);
		p.size(13).text(50, 50, "Volksbank Musterland eG").size(9).text(50, 90, "Herrn").text(50, 102, "Max Mustermann").text(380, 70, "Kontoauszug Nr. " + no + " / " + year).text(380, 84, "Blatt 1 von 2");
		p.text(380, 98, "IBAN: DE89 3704 0044 0532 0130 00").text(380, 112, "erstellt am " + to);
		float y = head(p, 150);
		p.text(200, y, "alter Kontostand vom " + from.substring(0, 6) + from.substring(6)).right(545, y, opening);
		y += 26;
		for (int n = 0; n < lines.length; n++) {
			if (n == split) {
				p.text(200, y, "Übertrag auf Blatt 2").right(545, y, carry);
				p.newPage().size(9).text(380, 84, "Blatt 2 von 2");
				y = head(p, 110);
				p.text(200, y, "Übertrag von Blatt 1").right(545, y, carry);
				y += 26;
			}
			String[] line = lines[n];
			p.text(50, y, line[0]).text(95, y, line[1]).text(140, y, line[2]).right(line[3].endsWith("S") ? 470 : 545, y, line[3]);
			for (int k = 4; k < line.length; k++) {
				y += 11;
				p.text(140, y, line[k]);
			}
			y += 20;
		}
		p.text(200, y + 10, "neuer Kontostand vom " + to).right(545, y + 10, closing);
		p.size(7).text(50, 780, "Bitte prüfen Sie die Buchungen. Einwendungen innerhalb von sechs Wochen. Der Kontostand berücksichtigt nicht die Wertstellung. Volksbank Musterland eG, 99999 Musterland");
		return BinaryDataFactory.createBinaryData(p.toPdf(), "application/pdf", "auszug.pdf");
	}

	private static float head(ArtificialPdf p, float y) {
		p.text(50, y, "Bu-Tag").text(95, y, "Wert").text(140, y, "Vorgang").right(470, y, "Soll").right(545, y, "Haben");
		return y + 20;
	}

	static final BinaryData B1 = statement("1", "31.12.2030", "31.01.2031", "1.520,40 H", "2.708,35 H", "3.470,40 H", new String[][] {
		{ "02.01.", "02.01.", "Gutschrift", "2.000,00 H", "Beispiel Werke GmbH", "Gehalt Dezember", "Personalnr. 0815" },
		{ "07.01.", "08.01.", "Basislastschrift", "50,00 S", "Stadtwerke Musterstadt", "Abschlag Strom Januar", "EREF: SW-2031-01 MREF: M-100" },
		{ "15.01.", "15.01.", "Überweisung", "700,00 S", "Erika Beispiel", "Miete Januar" },
		{ "31.01.", "31.01.", "Abschluss", "62,05 S", "Entgelt und Zinsen lt. Anlage" } }, 2);

	static final BinaryData B2 = statement("2", "31.01.2031", "28.02.2031", "2.708,35 H", "341,65 S", "2.658,35 H", new String[][] {
		{ "07.02.", "10.02.", "Basislastschrift", "50,00 S", "Stadtwerke Musterstadt", "Abschlag Strom Februar", "EREF: SW-2031-02 MREF: M-100" },
		{ "20.02.", "20.02.", "Überweisung", "3.000,00 S", "Autohaus Beispiel", "Anzahlung Rechnung 77" } }, 1);

	static final BinaryData B3 = statement("12", "30.11.2031", "31.12.2031", "341,65 S", "158,35 H", "341,65 S", new String[][] {
		{ "30.12.", "02.01.", "Gutschrift", "500,00 H", "Max Mustermann", "Umbuchung vom Tagesgeld" } }, 0);

	// A purchase: labels with a colon, values below their headers, the currency before the amount, the total on another page

	static final WrittenParser PURCHASE = new WrittenParser("Nordbank:Kauf", DocumentKind.PURCHASE, """
		pdf
		Nordbank Muster AG
		Wertpapierabrechnung Kauf
		Geschäft am/um
		Endbetrag zu Ihren Lasten""", """
		bank: "Nordbank Muster AG"
		portfolio: $doc.bankTextBeside("Depot")
		isin: $doc.bankTextBeside("ISIN")
		wkn: $doc.bankTextBeside("WKN")
		security: $doc.bankTextBelow("Wertpapier")
		label: "Wertpapierabrechnung Kauf"
		day: $doc.bankTextBeside("Geschäft am/um")
		executionTime: $doc.bankTextBeside("Geschäft am/um")
		quantity: $doc.bankTextBelow("Stückzahl")
		price: $doc.bankTextBelow("Kurs")
		gross: $doc.bankTextBelow("Kurswert")
		charges: $doc.bankCharges({"Provision": "fee", "Handelsplatzgebühr": "fee", "Fremde Spesen": "fee"})
		net: $doc.bankLineAmount("Endbetrag zu Ihren Lasten")
		paymentDay: $doc.bankTextBeside("Valuta")
		iban: $doc.bankTextBeside("Verrechnung über Konto")
		reference: $doc.bankTextBeside("Auftragsnummer")""");

	static BinaryData purchase(boolean isByWord, String quantity, String price, String gross, String net, String... charges) {
		ArtificialPdf p = new ArtificialPdf().size(16).text(50, 50, "Nordbank Muster AG").size(9);
		p.text(50, 100, "Max Mustermann").text(320, 100, "Auftragsnummer: 0815/42").text(320, 112, "Depot: 12 3456789 00").text(320, 124, "Datum: 12.03.2031");
		p.size(12).text(50, 160, "Wertpapierabrechnung Kauf").size(9);
		place(p, isByWord, 50, 185, "Geschäft am/um: 10.03.2031 14:05:33 Uhr");
		p.text(50, 215, "Stückzahl").text(130, 215, "Wertpapier").right(420, 215, "Kurs").right(540, 215, "Kurswert");
		p.text(50, 228, quantity);
		place(p, isByWord, 130, 228, "BEISPIEL WELT ETF");
		p.right(420, 228, price).right(540, 228, gross);
		place(p, isByWord, 130, 240, "ISIN: XX000TEST010");
		p.text(260, 240, "WKN: TEST01").text(130, 252, "Namens-Aktien o.N.");
		float y = 290;
		for (String charge : charges) {
			p.text(130, y, charge.split("\\|")[0]).right(540, y, charge.split("\\|")[1]);
			y += 13;
		}
		p.text(480, 800, "Seite 1 von 2").newPage().text(480, 800, "Seite 2 von 2").text(50, 50, "Nordbank Muster AG");
		p.text(50, 90, "Endbetrag zu Ihren Lasten").right(540, 90, net);
		place(p, isByWord, 50, 110, "Valuta: 12.03.2031");
		place(p, isByWord, 50, 124, "Verrechnung über Konto: DE89 3704 0044 0532 0130 00");
		return pdf(p, "kauf.pdf");
	}

	// Holdings: a second line of headers, groups with subtotals, two pages, the total at the end

	static final WrittenParser HOLDINGS = new WrittenParser("Sparhaus:Depotauszug", DocumentKind.DEPOT_STATEMENT, """
		pdf
		Sparhaus Beispiel
		Depotauszug per
		Kurswert in EUR
		Wertpapierbezeichnung""", """
		bank: "Sparhaus Beispiel"
		portfolio: $doc.bankTextBeside("Depotnummer")
		day: $doc.bankTextAfter("Depotauszug per")
		positions: $doc.bankRows(["Nominal/Stück", "Wertpapierbezeichnung", "Kurs", "Kurswert in EUR"])
		positions.isin: $row["Wertpapierbezeichnung"]
		positions.wkn: $row["Wertpapierbezeichnung"].bankTextAfter("WKN")
		positions.name: $row["Wertpapierbezeichnung"].bankLine(1)
		positions.quantity: $row["Nominal/Stück"]
		positions.price: $row["Kurs"].bankLine(1)
		positions.value: $row["Kurswert in EUR"]
		total: $doc.bankLineAmount("Gesamter Depotwert")""");

	static BinaryData holdings(boolean isByWord) {
		ArtificialPdf p = new ArtificialPdf().size(14).text(50, 50, "Sparhaus Beispiel").size(9).text(50, 100, "Depotauszug per 31.12.2031").text(380, 100, "Depotnummer").text(470, 100, "0099887766");
		float y = holdingsHead(p, 140);
		p.text(50, y, "Aktien");
		y = position(p, isByWord, y + 16, "10,000 Stück", "Muster Maschinenbau AG", "XX000TEST010 WKN TEST01", "52,30 EUR", "523,00");
		y = position(p, isByWord, y, "120,000 Stück", "Beispiel Chemie SE Inhaber-Aktien o.N.", "XX000TEST028 WKN TEST02", "8,115 EUR", "973,80");
		p.text(130, y, "Zwischensumme Aktien").right(545, y, "1.496,80");
		p.newPage().text(50, 50, "Sparhaus Beispiel").text(380, 50, "Seite 2");
		y = holdingsHead(p, 90);
		p.text(50, y, "Investmentfonds");
		y = position(p, isByWord, y + 16, "3,456 Stück", "Fonds für Alles", "XX000TEST036 WKN TEST03", "100,00 EUR", "345,60");
		p.text(130, y, "Zwischensumme Investmentfonds").right(545, y, "345,60");
		p.text(50, y + 30, "Gesamter Depotwert").right(545, y + 30, "1.842,40 EUR");
		p.size(7).text(50, 780, "Die Kurse sind die letzten vor dem Stichtag. Alle Angaben ohne Gewähr.");
		return pdf(p, "depot.pdf");
	}

	private static float holdingsHead(ArtificialPdf p, float y) {
		p.text(50, y, "Nominal/Stück").text(130, y, "Wertpapierbezeichnung").right(440, y, "Kurs").right(545, y, "Kurswert in EUR");
		p.text(130, y + 11, "ISIN").right(440, y + 11, "Kursdatum");
		return y + 30;
	}

	private static float position(ArtificialPdf p, boolean isByWord, float y, String quantity, String name, String number, String price, String value) {
		p.text(50, y, quantity).right(440, y, price).right(545, y, value);
		place(p, isByWord, 130, y, name);
		place(p, isByWord, 130, y + 11, number);
		p.right(440, y + 11, "30.12.2031");
		return y + 30;
	}

	/** The name of the security first, its numbers beside it and its ISIN below. */
	static final WrittenParser HOLDINGS_BY_NAME = new WrittenParser("Sparhaus:Bestand", DocumentKind.DEPOT_VALUATION, """
		pdf
		Sparhaus Beispiel
		Papiere im Lager per
		Marktwert
		Bezeichnung""", """
		bank: "Sparhaus Beispiel"
		day: $doc.bankTextAfter("Papiere im Lager per")
		positions: $doc.bankRows(["Bezeichnung", "Bestand", "Kurs", "Marktwert"])
		positions.isin: $row["Bezeichnung"]
		positions.name: $row["Bezeichnung"].bankLine(1)
		positions.quantity: $row["Bestand"]
		positions.price: $row["Kurs"]
		positions.value: $row["Marktwert"]
		total: $doc.bankLineAmount("Summe")""");

	/**
	 * Holdings with the names first.
	 *
	 * @param lineGap
	 *        The distance of the lines of a position.
	 * @param rowGap
	 *        The distance of the last line of a position to the next one.
	 */
	static BinaryData holdingsByName(boolean isByWord, float lineGap, float rowGap) {
		ArtificialPdf p = new ArtificialPdf().text(50, 50, "Sparhaus Beispiel").text(50, 80, "Papiere im Lager per 30.06.2031");
		p.text(50, 120, "Bezeichnung").right(330, 120, "Bestand").right(430, 120, "Kurs").right(545, 120, "Marktwert");
		float y = 140;
		for (String position : new String[] { "Muster Maschinenbau AG|XX000TEST010|10|EUR 52,30|EUR 523,00", "1. Beispiel Fonds|XX000TEST028|2,5|EUR 10,00|EUR 25,00", "Dritter Wert|XX000TEST036|1|EUR 7,00|EUR 7,00" }) {
			String[] parts = position.split("\\|");
			place(p, isByWord, 50, y, parts[0]);
			p.right(330, y, parts[2]).right(430, y, parts[3]).right(545, y, parts[4]);
			p.text(50, y + lineGap, parts[1]);
			y += lineGap + rowGap;
		}
		return pdf(p.text(50, y, "Summe").right(545, y, "EUR 555,00"), "bestand.pdf");
	}

	// A statement: one column with a sign before the amount, both days one above the other, a page without lines

	static final WrittenParser STATEMENT_2 = new WrittenParser("Direktbank:Auszug", DocumentKind.ACCOUNT_STATEMENT, """
		pdf
		Direktbank Musterland
		Kontoauszug April
		Buchung
		Neuer Saldo""", """
		bank: "Direktbank Musterland"
		iban: $doc.bankTextBeside("IBAN")
		from: $doc.bankTextBeside("Zeitraum")
		to: $doc.bankTextBeside("Zeitraum")
		openingBalance: $doc.bankLineAmount("Alter Saldo")
		closingBalance: $doc.bankLineAmount("Neuer Saldo")
		lines: $doc.bankRows(["Buchung", "Verwendungszweck", "Betrag"])
		lines.day: $row["Buchung"].bankLine(1)
		lines.valueDay: $row["Buchung"].bankLine(2)
		lines.amount: $row["Betrag"]
		lines.bookingText: $row["Verwendungszweck"].bankLine(1)
		lines.purpose: $row["Verwendungszweck"].bankLinesFrom(2)""");

	static BinaryData statement2(boolean isByWord) {
		ArtificialPdf p = new ArtificialPdf().text(50, 50, "Direktbank Musterland").text(50, 80, "Kontoauszug April");
		place(p, isByWord, 330, 80, "Zeitraum: 01.04.2031 - 30.04.2031");
		p.text(330, 94, "IBAN");
		place(p, isByWord, 400, 94, "DE89 3704 0044 0532 0130 00");
		p.text(330, 108, "Alter Saldo").right(545, 108, "EUR 1.000,00");
		p.text(330, 122, "Neuer Saldo").right(545, 122, "EUR -105,55");
		p.text(50, 150, "Buchung").text(130, 150, "Verwendungszweck").right(545, 150, "Betrag (EUR)").text(50, 161, "Valuta");
		float y = 180;
		for (String line : new String[] { "02.04.2031|Lastschrift Laden Beispiel|-55,55|Einkauf 12.03. Filiale 7", "02.04.2031|Überweisung Autohaus Beispiel|- 1.100,00|Rechnung 4711 vom 28.03.2031|Vielen Dank",
			"30.04.2031|Gutschrift Beispiel Werke|50,00|Prämie" }) {
			String[] parts = line.split("\\|");
			p.text(50, y, parts[0]).text(50, y + 11, "03.04.2031").right(545, y, parts[2]);
			place(p, isByWord, 130, y, parts[1]);
			for (int n = 3; n < parts.length; n++) {
				place(p, isByWord, 130, y + 11 * (n - 2), parts[n]);
			}
			y += 11 * parts.length;
		}
		p.newPage().text(50, 50, "Direktbank Musterland").text(50, 90, "Hinweise zu Ihrem Konto");
		for (int n = 0; n < 10; n++) {
			place(p, isByWord, 50, 110 + 12 * n, "Bitte prüfen Sie den Auszug innerhalb von 6 Wochen. Einlagen sind bis 100.000 EUR geschützt.");
		}
		return pdf(p, "auszug.pdf");
	}

	// A sale of a bond: a price in percent, accrued interest, a tax that is paid back, the minus before the amount

	static final WrittenParser SALE = new WrittenParser("Haus-am-Markt:Verkauf", DocumentKind.SALE, """
		pdf
		Bankhaus am Markt
		Verkauf festverzinsliche Wertpapiere
		Stückzinsen
		Betrag zu Ihren Gunsten""", """
		bank: "Bankhaus am Markt"
		portfolio: $doc.bankTextBeside("Depotkonto Nr.")
		isin: $doc.bankTextBeside("Wertpapierkennung")
		security: $doc.bankTextBeside("Bezeichnung")
		label: "Verkauf"
		day: $doc.bankTextBeside("Handelstag")
		quantity: $doc.bankTextBeside("Nennwert")
		price: $doc.bankTextBeside("Kurs")
		gross: $doc.bankLineAmount("Kurswert")
		charges: $doc.bankCharges({"Stückzinsen": "income received", "Provision": "fee", "Kapitalertragsteuer": "tax", "Erstattung Kapitalertragsteuer": "tax received"})
		net: $doc.bankLineAmount("Betrag zu Ihren Gunsten")
		paymentDay: $doc.bankTextAfter("Betrag zu Ihren Gunsten Wert")
		iban: $doc.bankTextAfter("Gutschrift auf")""");

	static BinaryData sale() {
		return sale("98,50 %");
	}

	static BinaryData sale(String price) {
		ArtificialPdf p = new ArtificialPdf().text(50, 50, "Bankhaus am Markt").text(50, 80, "Verkauf festverzinsliche Wertpapiere");
		String[] rows = { "Depotkonto Nr.|4455667", "Wertpapierkennung|XX000TEST010 (TEST01)", "Bezeichnung|2,5% Musterland Anl. v. 2025 (35)", "Handelstag|03.06.2031", "Nennwert|EUR 5.000,00", "Kurs|" + price };
		float y = 110;
		for (String row : rows) {
			p.text(50, y, row.split("\\|")[0] + " .......... " + row.split("\\|")[1]);
			y += 14;
		}
		String[] amounts = { "Kurswert|EUR 4.925,00", "Stückzinsen für 155 Tage|EUR 53,08", "Provision 0,25 % vom Nennwert|EUR -12,50", "Erstattung Kapitalertragsteuer|EUR 4,20", "Betrag zu Ihren Gunsten Wert 05.06.2031|EUR 4.969,78" };
		for (String amount : amounts) {
			p.text(50, y + 20, amount.split("\\|")[0]).right(540, y + 20, amount.split("\\|")[1]);
			y += 14;
		}
		return pdf(p.text(50, y + 50, "Gutschrift auf Konto 532013000, IBAN DE89 3704 0044 0532 0130 00, BIC COBADEFFXXX."), "verkauf.pdf");
	}

	// A dividend in another currency

	static final WrittenParser DIVIDEND = new WrittenParser("Haus-am-Markt:Dividende", DocumentKind.DIVIDEND, """
		pdf
		Bankhaus am Markt
		Dividendengutschrift
		Devisenkurs
		Quellensteuer""", """
		bank: "Bankhaus am Markt"
		isin: $doc.bankTextBeside("ISIN")
		security: $doc.bankTextBeside("Gattung")
		label: "Dividendengutschrift"
		day: $doc.bankTextBeside("Zahltag")
		quantity: $doc.bankTextBeside("Stück")
		price: $doc.bankTextBeside("Dividende je Stück")
		originalAmount: $doc.bankLineAmount("Bruttobetrag", before: "Devisenkurs")
		exchangeRate: $doc.bankLineAmount("Devisenkurs")
		gross: $doc.bankLineAmount("Bruttobetrag", after: "Devisenkurs")
		charges: $doc.bankCharges({"Quellensteuer": "tax", "Kapitalertragsteuer": "tax"})
		net: $doc.bankLineAmount("Gutschrift")""");

	static BinaryData dividend() {
		ArtificialPdf p = new ArtificialPdf().text(50, 50, "Bankhaus am Markt").text(50, 80, "Dividendengutschrift");
		String[] rows = { "Gattung|Example Inc.", "ISIN|XX000TEST010", "Zahltag|15. Mai 2031", "Stück|40", "Dividende je Stück|USD 0,50", "Bruttobetrag|USD 20,00", "Devisenkurs EUR/USD|1,2500", "Bruttobetrag|EUR 16,00",
			"Quellensteuer 15 % aus EUR 16,00|EUR 2,40-", "Kapitalertragsteuer|EUR 1,60-", "Gutschrift|EUR 12,00" };
		float y = 110;
		for (String row : rows) {
			p.text(50, y, row.split("\\|")[0]).right(400, y, row.split("\\|")[1]);
			y += 14;
		}
		return pdf(p, "dividende.pdf");
	}

	// Several settlements in one document, each in a block of its own: what one fund pays out buys units of it, that of another is paid

	static final String FUND = "Fondshaus Muster Service";

	public static final WrittenParser BLOCKS = new WrittenParser("Fondshaus:Ausschuettung", DocumentKind.DISTRIBUTION, """
		pdf
		Fondshaus Muster Service
		Sammelmitteilung
		ERTRAG DES FONDS
		Anteile am Stichtag""", """
		bank: "Fondshaus Muster"
		portfolio: $doc.bankTextBeside("Depot:")
		label: "Ertrag des Fonds"
		parts: $doc.bankParts("ERTRAG DES FONDS")
		iban: $part.bankTextBelow("IBAN:")
		isin: $part.bankTextBeside("ISIN:")
		security: $part.bankTextBeside("Fonds:")
		day: $part.bankTextBeside("Tag:")
		quantity: $part.bankTextBeside("Anteile am Stichtag:")
		price: $part.bankTextAfter("je Anteil", before: ")")
		gross: $part.bankTextBeside("Ertrag", after: "Posten")
		charges: $part.bankCharges({"Kapitalertragsteuer": "tax", "Solidaritätszuschlag": "tax"})
		net: $part.bankTextBeside(["Sie erhalten", "Neue Anteile"])
		reinvested: $part.bankTextBeside("Zugang:")
		reinvestedPrice: $part.bankTextBelow("Preis der Anteile")
		reference: $part.bankTextBeside("Auftrag:")""");

	/** A block with the title, the fund, its ISIN, the units, what one pays, the gross amount, the net amount, and what is bought from it with its price. */
	public static final String REINVESTED = "ERTRAG DES FONDS|Muster Welt Fonds|XX000TEST010|64,000|0,5000000|32,00|32,00|0,200|160,000000";

	public static final String PAID = "ERTRAG DES FONDS|Muster Dividende|XX000TEST028|40,000|0,3000000|12,00|8,84||158,000000";

	public static BinaryData blocks(String... blocks) {
		ArtificialPdf p = new ArtificialPdf().size(8).text(450, 50, FUND).text(330, 90, "Depot: 0200471100").text(74, 100, "Erika Beispiel").text(74, 150, "Sammelmitteilung vom 30.11.2031");
		float y = 180;
		for (String block : blocks) {
			String[] of = block.split("\\|");
			boolean isPaid = of[7].isEmpty();
			if (y > 600) {
				p.newPage().size(8).text(450, 50, FUND);
				y = 90;
			}
			p.text(74, y, of[0]).text(300, y, "Auftrag:").text(364, y, "81" + of[2].substring(10) + " 4").text(74, y + 11, "Fonds:").text(130, y + 11, of[1]).text(300, y + 11, "ISIN:").text(364, y + 11, of[2]);
			p.text(74, y + 22, "Tag:").text(364, y + 22, "27.11.2031").text(74, y + 33, "Anteile am Stichtag:").text(364, y + 33, of[3]);
			p.text(74, y + 44, "Ertrag (je Anteil EUR " + of[4] + "):").text(364, y + 44, "EUR " + of[5]);
			p.text(74, y + 55, "IBAN:").text(74, y + 66, "DExx xxxx 1234 xxxx xxxx 99").size(6);
			p.text(81, y + 90, "Posten").text(266, y + 90, "Eigene Währung").text(360, y + 90, "Anteilspreis").text(439, y + 90, "Bestand");
			p.text(82, y + 104, "Ertrag").text(187, y + 104, "EUR").right(261, y + 104, of[5]).text(360, y + 104, "Preis der Anteile").text(439, y + 104, "Vorher:").right(546, y + 104, of[3]);
			y += 113;
			if (!of[5].equals(of[6])) {
				p.text(82, y, "Kapitalertragsteuer").text(187, y, "EUR").right(261, y, "3,00-").text(82, y + 9, "Solidaritätszuschlag").text(187, y + 9, "EUR").right(261, y + 9, "0,16-");
				y += 18;
			}
			p.text(77, y, isPaid ? "=Sie erhalten" : "=Neue Anteile").text(187, y, "EUR").right(261, y, of[6]).text(266, y, "EUR").right(354, y, of[6]).text(360, y, "EUR").right(434, y, of[8]).text(439, y, "Zugang:")
				.right(546, y, isPaid ? "0,000" : of[7]);
			p.size(8);
			y += 40;
		}
		return pdf(p, "sammelmitteilung.pdf");
	}

	// Holdings: a letter first, an overview without the units, and a block for each fund that may go on on the next page

	static final WrittenParser FUNDS = new WrittenParser("Fondshaus:Bericht", DocumentKind.DEPOT_STATEMENT, """
		pdf
		Fondshaus Muster Service
		Vermögensbericht zum
		Im Überblick
		Alles zusammen EUR""", """
		bank: "Fondshaus Muster"
		portfolio: $doc.bankTextBeside("Depot:")
		day: $doc.bankTextAfter("Vermögensbericht zum")
		positions: $doc.bankParts("ISIN:", above: 1)
		positions.isin: $part.bankTextBeside("ISIN:")
		positions.name: $part.bankLine(1)
		positions.quantity: $part.bankLineAmount("Anteile zum", which: "last")
		positions.price: bankNumberIn($part.bankTextAfter("Anteile zum", which: "last"), 2)
		positions.value: bankNumberIn($part.bankTextAfter("Anteile zum", which: "last"), 1)
		total: $doc.bankTextBeside("Alles zusammen EUR")""");

	static BinaryData funds() {
		ArtificialPdf p = new ArtificialPdf().size(8).text(450, 50, FUND).text(74, 120, "Erika Beispiel").text(74, 200, "Guten Tag, hier ist Ihr Bericht mit allen Verlauf und den Beständen.").text(74, 700, FUND)
			.text(74, 710, "Deutsche Musteranstalt").text(300, 710, "Registernummer").text(425, 710, "Blatt 4711").text(490, 710, "USt-IdNr.");
		p.newPage().text(74, 50, "Vermögensbericht zum 30.06.2031").text(74, 64, "Im Überblick").text(351, 100, "Depot: 0200471100").size(6);
		p.text(77, 349, "ISIN").text(140, 349, "Teil-").text(165, 349, "Name des Fonds").text(425, 349, "Wert" + " ".repeat(28) + "Veränderung").text(140, 358, "menge").text(425, 358, "in EUR").text(490, 358, "in EUR");
		p.text(425, 367, "per 30.06.2031").text(490, 367, "seit 01.04.2031 1");
		p.text(77, 385, "XX000TEST010").text(154, 385, "00").text(165, 385, "Muster Welt Fonds").right(483, 385, "1.250,00").right(552, 385, "+32,72");
		p.text(77, 400, "XX000TEST028").text(154, 400, "00").text(165, 400, "Muster Dividende").right(483, 400, "500,00").right(552, 400, "-8,28");
		p.text(165, 414, "Alles zusammen EUR").right(483, 414, "1.750,00").right(552, 414, "+24,44");
		p.newPage().size(8).text(74, 50, "Verlauf").text(74, 64, "Registernummer").text(425, 64, "Blatt 4711");
		fundHead(p, 120, "Muster Welt Fonds", "XX000TEST010");
		p.text(74, 160, "Anteile zum 31.03.2031").right(400, 160, "1.100,00 EUR").right(470, 160, "110,000000").right(545, 160, "10,000");
		p.text(74, 174, "Kauf 02.04.2031").right(400, 174, "250,00 EUR").right(470, 174, "100,000000").right(545, 174, "2,500");
		p.newPage().text(74, 50, "Verlauf");
		fundHead(p, 120, "Muster Welt Fonds", "XX000TEST010");
		p.text(74, 160, "Anteile zum 30.06.2031").right(400, 160, "1.250,00 EUR").right(470, 160, "100,000000").right(545, 160, "12,500");
		fundHead(p, 220, "Muster Dividende", "XX000TEST028");
		p.text(74, 260, "Anteile zum 31.03.2031").right(400, 260, "480,00 EUR").right(470, 260, "48,000000").right(545, 260, "10,000");
		p.text(74, 274, "Anteile zum 30.06.2031").right(400, 274, "500,00 EUR").right(470, 274, "50,000000").right(545, 274, "10,000");
		return pdf(p, "bericht.pdf");
	}

	private static void fundHead(ArtificialPdf p, float y, String name, String isin) {
		p.text(74, y, name).text(74, y + 11, "ISIN: " + isin).text(250, y + 11, "Teilmenge: 00").text(400, y + 11, "Lager: 1");
	}

	// Holdings: titles of groups, a unit and its number apart, and another table below the total

	static final WrittenParser TWO_TABLES = new WrittenParser("Musterkasse:Depotabschluss", DocumentKind.DEPOT_STATEMENT, """
		pdf
		Musterkasse Beispielstadt
		Ihre Papiere zum
		Papier und Nummer
		Betrag EUR""", """
		bank: "Musterkasse"
		portfolio: $doc.bankTextBeside("Depot Nr.")
		day: $doc.bankTextBeside("Datum")
		positions: $doc.bankRows(["Menge", "Papier und Nummer", "Kurs", "Betrag EUR"])
		positions.isin: $row["Papier und Nummer"]
		positions.wkn: $row["Papier und Nummer"]
		positions.name: $row["Papier und Nummer"].bankLine(1)
		positions.quantity: $row["Menge"]
		positions.price: $row["Kurs"].bankLine(1)
		positions.value: $row["Betrag EUR"].bankLine(1)
		total: $doc.bankLineAmount("Gesamtsumme")""");

	static BinaryData twoTables() {
		ArtificialPdf p = new ArtificialPdf().text(60, 50, "Musterkasse Beispielstadt").text(60, 80, "Ihre Papiere zum 31.12.2031").text(350, 80, "Depot Nr.").text(450, 80, "4711 000815");
		p.text(350, 92, "Datum").text(450, 92, "31.12.2031 Blatt 7").text(350, 104, "Datum").text(450, 104, "31.12.2031 - weiter");
		p.text(60, 140, "Menge").text(150, 140, "Papier und Nummer").right(430, 140, "Kurs").right(540, 140, "Betrag EUR");
		p.text(150, 160, "Einzelne Firmen");
		position(p, 176, "7", "MUSTER MASCHINENBAU AG", "XX000TEST010 (TEST01)", "41,20", "288,40", "0,66");
		position(p, 216, "120", "BEISPIEL CHEMIE SE", "XX000TEST028 (TEST02)", "8,00", "960,00", "2,80");
		p.text(150, 256, "Körbe");
		position(p, 272, "25", "FONDS FÜR ALLES", "XX000TEST036 (TEST03)", "100,00", "2.500,00", "7,30");
		p.text(60, 310, "3 Zeilen").text(330, 310, "Gesamtsumme").right(540, 310, "3.748,40");
		p.text(60, 350, "Verteilung").text(60, 370, "Art").text(150, 370, "Zahl/ohne Preis").right(430, 370, "Teil in %").right(540, 370, "Betrag EUR");
		p.text(60, 386, "Aktien").text(150, 386, "2/0").right(430, 386, "33,30").right(540, 386, "1.248,40").text(60, 400, "Fonds").text(150, 400, "1/0").right(430, 400, "66,70").right(540, 400, "2.500,00");
		return pdf(p, "abschluss.pdf");
	}

	private static void position(ArtificialPdf p, float y, String units, String name, String numbers, String price, String value, String interest) {
		p.text(60, y, "St.").right(135, y, units).text(150, y, name).right(430, y, price).right(540, y, value);
		p.text(150, y + 11, numbers).right(430, y + 11, "30.12.2031").right(540, y + 11, interest);
	}

	// A statement with the same words before both balances

	static final WrittenParser BALANCES = new WrittenParser("Musterkasse:Kontoblatt", DocumentKind.ACCOUNT_STATEMENT, """
		pdf
		Musterkasse Beispielstadt
		Kontoblatt
		Ausgang EUR
		Beschreibung""", """
		bank: "Musterkasse"
		iban: $doc.bankTextBelow("Kontoblatt", which: "first")
		openingDay: $doc.bankTextAfter("Saldo zum", which: "first")
		to: $doc.bankTextAfter("Saldo zum", which: "last")
		openingBalance: $doc.bankLineAmount("Saldo zum", which: "first")
		closingBalance: $doc.bankLineAmount("Saldo zum", which: "last")
		lines: $doc.bankRows(["Datum", "Beschreibung", "Ausgang EUR", "Eingang EUR"])
		lines.day: $row["Datum"]
		lines.amount: bankDebitOrCredit($row["Ausgang EUR"], $row["Eingang EUR"])
		lines.bookingText: $row["Beschreibung"].bankLine(1)
		lines.purpose: $row["Beschreibung"].bankLinesFrom(2)""");

	static BinaryData balances() {
		ArtificialPdf p = new ArtificialPdf().text(60, 40, "Musterkasse Beispielstadt").text(70, 70, "Kontoblatt 9/2031").text(70, 82, "Girokonto 4711000, DE02 1203 0000 0000 2020 51");
		p.text(70, 110, "Datum").text(123, 110, "Beschreibung").right(464, 110, "Ausgang EUR").right(568, 110, "Eingang EUR");
		p.text(123, 124, "Saldo zum 31.08.2031, Blatt 3").right(568, 124, "641,20");
		p.text(70, 138, "02.09.2031").text(123, 138, "Fondskauf").right(464, 138, "-150,00").text(123, 149, "Fondshaus Muster Kauf vom 31.08.2031").text(123, 158, "0,412 zu 364,08 EUR");
		p.text(70, 172, "30.09.2031").text(123, 172, "Zinsen 30.09.2031").right(568, 172, "0,33").text(123, 183, "Einzelheiten im Anhang");
		p.text(123, 197, "Saldo zum 30.09.2031 um 20:04 Uhr").right(568, 197, "491,53").text(70, 230, "Zahl der Anhänge").text(200, 230, "1");
		return pdf(p, "auszug.pdf");
	}

	// Units are moved: the security it is about stands apart, others are only mentioned

	static final WrittenParser MOVED = new WrittenParser("Musterkasse:Umstellung", DocumentKind.HOLDING_CHANGE, """
		pdf
		Musterkasse Beispielstadt
		Umstellung von Anteilen
		Zugang|Abgang
		Wirksam am:""", """
		bank: "Musterkasse"
		portfolio: $doc.bankTextBeside("Depot Nr.")
		label: "Umstellung von Anteilen"
		day: $doc.bankTextBeside("Wirksam am:")
		about: $doc.bankTextBelow("Kennung")
		parts: $doc.bankParts(["Abgang", "Zugang"])
		isin: $part.bankTextBeside("Papier")
		security: $part.bankTextBeside("Papier")
		quantity: $part.bankTextBeside("Zahl")
		movement: $part.bankHas("Zugang")""");

	static BinaryData moved(String... parts) {
		ArtificialPdf p = new ArtificialPdf().text(60, 50, "Musterkasse Beispielstadt").text(350, 80, "Depot Nr.").text(450, 80, "4711000815").text(60, 110, "Umstellung von Anteilen");
		p.text(60, 130, "Name des Fonds").text(350, 130, "Kennung").text(60, 142, "MUSTER MASCHINENBAU AG").text(350, 142, "XX000TEST010").text(60, 170, "Wirksam am:").text(160, 170, "10.12.2031");
		p.text(60, 190, "Je 2 Aktien der Gesellschaft (XX000TEST010) wird Ihnen eine Aktie der neuen Gesellschaft gutgeschrieben, deren Aktien").text(60, 201,
			"unter der ISIN XX000TEST036 gehandelt werden, sobald sie an der Börse eingeführt sind.");
		float y = 230;
		for (String part : parts) {
			String[] of = part.split("\\|");
			p.text(60, y, of[0]).text(60, y + 14, "Zahl").text(160, y + 14, of[1]).text(60, y + 28, "Papier").text(160, y + 28, of[2]);
			y += 60;
		}
		return pdf(p, "umstellung.pdf");
	}

	/** Each parser with a document it reads. */
	public static final Map<WrittenParser, BinaryData> ALL = Map.ofEntries(Map.entry(DISTRIBUTION, A3), Map.entry(STATEMENT, B1),
		Map.entry(PURCHASE, purchase(false, "12,5", "EUR 80,40", "EUR 1.005,00", "EUR 1.016,40-", "Provision|EUR 9,90", "Handelsplatzgebühr|EUR 1,50")), Map.entry(HOLDINGS, holdings(false)),
		Map.entry(HOLDINGS_BY_NAME, holdingsByName(false, 12, 18)), Map.entry(STATEMENT_2, statement2(false)), Map.entry(SALE, sale()),
		Map.entry(DIVIDEND, dividend()), Map.entry(BLOCKS, blocks(REINVESTED, PAID)), Map.entry(FUNDS, funds()),
		Map.entry(TWO_TABLES, twoTables()), Map.entry(BALANCES, balances()), Map.entry(MOVED, moved("Zugang|7,5|BEISPIEL CHEMIE SE XX000TEST028")));

	/** A script with another expression for one of its entries, or without it. */
	public static List<String> with(List<String> lines, int index, String expression) {
		List<String> result = new ArrayList<>(lines);
		if (expression == null) {
			result.remove(index);
		} else {
			result.set(index, lines.get(index).replaceFirst(":.*", "") + ": " + expression);
		}
		return result;
	}

	private static void place(ArtificialPdf pdf, boolean isByWord, float x, float y, String text) {
		if (isByWord) {
			pdf.words(x, y, text);
		} else {
			pdf.text(x, y, text);
		}
	}

	static BinaryData pdf(ArtificialPdf pdf, String name) {
		return BinaryDataFactory.createBinaryData(pdf.toPdf(), "application/pdf", name);
	}

	/** Texts separated by <code>|</code>; one that begins with <code>&gt;</code> ends at the right edge, the others begin at 60, 200, 340. */
	static ArtificialPdf lines(ArtificialPdf pdf, String... lines) {
		float y = 60;
		for (String line : lines) {
			String[] parts = line.split("\\|");
			for (int n = 0; n < parts.length; n++) {
				if (parts[n].startsWith(">")) {
					pdf.right(540, y, parts[n].substring(1));
				} else if (!parts[n].isBlank()) {
					pdf.text(60 + 140 * n, y, parts[n]);
				}
			}
			y += 14;
		}
		return pdf;
	}

}
