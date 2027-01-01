/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.nio.charset.Charset;
import java.util.List;

/**
 * Artificial fixtures for the documents of a depot that are no settlement: the notice of a movement
 * without a trade (<code>ING:Bestandsveraenderung</code>), the confirmation of a deleted order
 * (<code>ING:Orderstreichung</code>), the yearly cost report (<code>ING:Kostenaufstellung</code>),
 * the valuation as CSV (<code>ING:Depotbewertung</code>), and the older printing of the annual
 * statement and of a dividend. Generated at test time; persons, numbers, securities and amounts are
 * made up, only the layout is the one of the bank.
 */
@SuppressWarnings("javadoc")
public final class ArtificialDepotLetters {

	public static final String DEPOT = "1234567890";

	public static final String ISIN = "XX000TEST010";

	public static final String OTHER = "XX000TEST028";

	public static final String VALUATION_HEADER =
		"\"ISIN\";\"Wertpapiername\";\"Stück/Nominale\";\"Einheitskennzeichen\";\"Einstandskurs\";\"Währung\";"
			+ "\"Einstandswert\";\"Währung\";\"Schlusskurs\";\"Währung\";\"Schlusskursdatum\";\"Handelsplatz\";"
			+ "\"Kurswert\";\"Währung\";\"Gewinn/Verlust\";\"Währung\";\"Gewinn/Verlust (%)\"";

	/** 10 shares that cost 1.500,00 and are worth 1.000,00. */
	public static final String WITH_COST = "\"" + ISIN + "\";\"ARTIFICIAL TECH FUND\";\"10\";\"Stück\";\"150,00\";\"EUR\";"
		+ "\"1.500,00\";\"EUR\";\"100,00\";\"EUR\";\"30.12.31\";\"Frankfurt\";\"1.000,00\";\"EUR\";\"-500,00\";\"EUR\";\"-33,33%\"";

	/** 2,5 shares worth 250,00, the cost is not known to the bank. */
	public static final String WITHOUT_COST = "\"" + OTHER + "\";\"ARTIFICIAL BALANCED FUND\";\"2,5\";\"Stück\";\"n.a.\";\"\";"
		+ "\"n.a.\";\"\";\"100,00\";\"EUR\";\"30.12.31\";\"Fondsgesellschaft\";\"250,00\";\"EUR\";\"n.a.\";\"\";\"n.a.\"";

	private ArtificialDepotLetters() {
		// Static functions only.
	}

	private static ArtificialPdf header(ArtificialPdf pdf, String page) {
		pdf.size(9f).text(66.6f, 186.9f, "Erika Mustermann").text(66.6f, 198.6f, "und Max Mustermann");
		pdf.text(66.6f, 210.6f, "Musterweg 1").text(66.6f, 222.3f, "12345 Musterstadt");
		pdf.text(330f, 168.6f, "Depotinhaber:").words(429.3f, 168.6f, "Erika Mustermann");
		pdf.words(429.3f, 180.9f, "Max Mustermann");
		pdf.text(330f, 194.1f, "Direkt-Depot Nr.:").text(429.3f, 194.1f, DEPOT);
		pdf.text(330f, 206.7f, "Datum:").text(429.3f, 206.7f, "05.03.2031");
		pdf.text(330f, 219f, "Seite:").text(429.3f, 219f, page);
		return pdf;
	}

	/**
	 * The notice of a movement of shares.
	 *
	 * @param title
	 *        The title, e.g. "Übertrag Eingang".
	 * @param verb
	 *        The end of the sentence, e.g. "gutgeschrieben".
	 * @param remark
	 *        The reason printed below the fields.
	 */
	public static byte[] movement(String title, String verb, String voucher, String isin, String quantity, String day,
			String remark) {
		return movement(title, verb, voucher, isin, "(TEST01)", quantity, day, remark);
	}

	private static byte[] movement(String title, String verb, String voucher, String isin, String wkn, String quantity,
			String day, String remark) {
		ArtificialPdf pdf = header(new ArtificialPdf(), "1 von 1");
		pdf.text(66.6f, 283.2f, title).text(66.6f, 295.2f, "Belegnummer " + voucher);
		pdf.words(66.6f, 320f, "Sehr geehrte Damen und Herren,");
		pdf.words(66.6f, 344f, "nachstehende Wertpapiere haben wir Ihrem Depot " + verb + ":");
		pdf.text(66.6f, 368f, "Artificial Tech Fund").text(66.6f, 380f, "Inhaber-Anteile");
		float y = 392f;
		for (String[] row : new String[][] { { "ISIN (WKN)", isin + " " + wkn }, { "Nominale", quantity },
			{ "Stückart", "Komplette Stücke" }, { "Buchungsdatum", day }, { "Schlusstag", "01.03.2031" } }) {
			pdf.text(66.6f, y, row[0]).text(200f, y, row[1]);
			y += 12f;
		}
		pdf.text(66.6f, y + 12f, "Mustersammelverwahrung").words(66.6f, y + 36f, remark);
		pdf.words(66.6f, 700f, "Für Fragen stehen Ihnen unsere Kundenbetreuer zur Verfügung.");
		pdf.words(66.6f, 712f, "Irrtum vorbehalten.");
		return pdf.toPdf();
	}

	public static byte[] transferIn(String voucher, String quantity, String day) {
		return movement("Übertrag Eingang", "gutgeschrieben", voucher, ISIN, quantity, day, "Eingang aus Depotübertrag");
	}

	/** The incoming side of {@link #exchangeOut(String, String, String)}. */
	public static byte[] exchangeIn(String voucher, String quantity, String day) {
		return movement("Umtausch Eingang", "gutgeschrieben", voucher, OTHER, "(TEST02)", quantity, day, "Fondsfusion");
	}

	public static byte[] exchangeOut(String voucher, String quantity, String day) {
		return movement("Umtausch Ausgang", "entnommen", voucher, ISIN, quantity, day,
			"Fondsfusion im Verh. 1:0,5 in WKN TEST02");
	}

	/** The confirmation of a deleted order; the sentence says what happened to it. */
	public static byte[] orderLetter(String sentence) {
		return orderLetter("Order Streichung - Kauf", sentence, "7,50 EUR", true);
	}

	/** The confirmation of an accepted order. The subscription of a new share has no last day and no venue. */
	public static byte[] orderAccepted(String type, String sentence, String limit, boolean isTraded) {
		return orderLetter("Order Anlage - " + type, sentence, limit, isTraded);
	}

	private static byte[] orderLetter(String title, String sentence, String limit, boolean isTraded) {
		ArtificialPdf pdf = header(new ArtificialPdf(), "1 von 1");
		pdf.text(66.6f, 283.2f, title);
		pdf.text(66.6f, 307f, "Bestätigung für Auftragsnr.").text(236.7f, 307f, "0777888999");
		pdf.text(66.6f, 319f, "Datum").text(236.7f, 319f, "05.03.2031");
		pdf.words(66.6f, 343f, sentence);
		pdf.text(66.6f, 367f, "ISIN (WKN)").text(236.7f, 367f, ISIN + " (TEST01)");
		pdf.text(66.6f, 379f, "Wertpapierbezeichnung").text(236.7f, 379f, "Artificial Tech Fund");
		pdf.text(236.7f, 391f, "Inhaber-Anteile");
		pdf.text(66.6f, 403f, "Nominale").text(236.7f, 403f, "60,00 Stück");
		pdf.text(66.6f, 415f, "Limit").text(236.7f, 415f, limit);
		if (isTraded) {
			pdf.text(66.6f, 427f, "Gültig bis").text(236.7f, 427f, "31.03.2031");
			pdf.text(66.6f, 439f, "Handelsplatz").text(236.7f, 439f, "Testhandel");
		}
		return pdf.toPdf();
	}

	/**
	 * The taxes on a fund that pays out nothing, for a depot of two holders: 200 units at 1,50, 300,00 in all, and 29,22 of
	 * taxes for each of them.
	 *
	 * @param end
	 *        The end amount as printed.
	 */
	public static byte[] advanceTax(String lumpSum, String end) {
		return advanceTax(lumpSum, end, "DE43 1234 5678 9012 3456 78");
	}

	/** The same, debited from the given account. */
	public static byte[] advanceTax(String lumpSum, String end, String iban) {
		return advanceTax(lumpSum, end, iban, false);
	}

	/** The same for units some of which were bought during the year. */
	public static byte[] advanceTaxReduced(String lumpSum) {
		return advanceTax(lumpSum, "- 58,44", "DE43 1234 5678 9012 3456 78", true);
	}

	private static byte[] advanceTax(String lumpSum, String end, String iban, boolean isReduced) {
		ArtificialPdf pdf = advanceTaxHead("1 von 2");
		pdf.text(66.6f, 368.6f, "Vorabpauschale per Stück").text(236.7f, 368.6f, "1,50 EUR");
		pdf.text(66.6f, 380.4f, "Vorabpauschale mit Teilfreist. per St.").text(236.7f, 380.4f, "1,05 EUR");
		float y = advanceTaxDays(pdf, 392.2f);
		for (int holder = 0; holder < 2; holder++) {
			y = tax(pdf, y, "KapSt anteilig 50,00 %", "24,51 %", "25,74");
			y = tax(pdf, y, "Kirchensteuer", "8,00 %", "2,06");
			y = tax(pdf, y, "Solidaritätszuschlag", "5,50 %", "1,42");
		}
		pdf.text(66.6f, y + 8f, "Gesamtbetrag zu Ihren Lasten").text(236.7f, y + 8f, "EUR").right(401f, y + 7f, end);
		pdf.text(66.6f, y + 32f, "Abrechnungs-IBAN").text(236.7f, y + 32f, iban);
		pdf.text(66.6f, y + 44f, "Valuta").text(236.7f, y + 44f, "03.01.2031");
		pdf.words(66.6f, y + 60f, "Jahressteuerbescheinigung folgt.");
		if (isReduced) {
			pdf.words(66.6f, y + 72f, "Bei unterjährigen Anschaffungen im Vorjahr vermindert sich die");
			pdf.words(66.6f, y + 84f, "Vorabpauschale um ein Zwölftel für jeden Monat.");
		}
		header(pdf.newPage(), "2 von 2");
		pdf.text(66.6f, 306f, "ISIN (WKN)").text(330f, 306f, ISIN + " (TEST01)");
		pdf.text(66.6f, 330f, "Vorabpauschale gem. § 18 InvStG").right(401f, 330f, lumpSum + " EUR");
		pdf.text(66.6f, 342f, "abzgl. Teilfreistellungsbetrag 30,00 %").right(401f, 342f, "90,00 EUR");
		pdf.text(66.6f, 354f, "Vorabpauschale nach Teilfreistellung").right(401f, 354f, "210,00 EUR");
		return pdf.toPdf();
	}

	/** The same for one holder, with one tax of the given name. */
	public static byte[] advanceTaxNamed(String label) {
		ArtificialPdf pdf = advanceTaxHead("1 von 1");
		float y = tax(pdf, advanceTaxDays(pdf, 368.6f), label, "24,51 %", "58,44");
		pdf.text(66.6f, y + 8f, "Gesamtbetrag zu Ihren Lasten").text(236.7f, y + 8f, "EUR").right(401f, y + 7f, "- 58,44");
		pdf.text(66.6f, y + 32f, "Abrechnungs-IBAN").text(236.7f, y + 32f, "DE43 1234 5678 9012 3456 78");
		return pdf.text(66.6f, y + 44f, "Valuta").text(236.7f, y + 44f, "03.01.2031").toPdf();
	}

	/** Nothing is to be paid: the holders have an allowance, or the lump sum is 0. */
	public static byte[] advanceTaxOfNothing(boolean isAllowance) {
		ArtificialPdf pdf = advanceTaxHead("1 von 1");
		float y = 368.6f;
		if (isAllowance) {
			pdf.text(66.6f, y, "Vorabpauschale per Stück").text(236.7f, y, "1,50 EUR");
			y = advanceTaxDays(pdf, y + 12f);
		} else {
			y = advanceTaxDays(pdf, y);
			y = tax(pdf, y, "Vorabpauschale gem. § 18 InvStG", "", "0,00");
			y = tax(pdf, y, "KapSt-pflichtiger Kapitalertrag", "", "0,00");
		}
		pdf.text(66.6f, y + 8f, "Gesamtbetrag zu Ihren Gunsten").text(236.7f, y + 8f, "EUR").right(401f, y + 7f, "0,00");
		pdf.text(66.6f, y + 32f, "Abrechnungs-IBAN").text(236.7f, y + 32f, "DE43 1234 5678 9012 3456 78");
		return pdf.toPdf();
	}

	private static ArtificialPdf advanceTaxHead(String page) {
		ArtificialPdf pdf = header(new ArtificialPdf(), page);
		pdf.text(66.6f, 283.2f, "Vorabpauschale");
		// The bank prints some values slightly above their label.
		pdf.text(66.6f, 306f, "ISIN (WKN)").text(236.7f, 306f, ISIN + " (TEST01)");
		pdf.text(66.6f, 317.8f, "Wertpapierbezeichnung").text(236.7f, 316.8f, "Artificial Tech Fund");
		pdf.text(236.7f, 328.6f, "Inhaber-Anteile");
		return pdf.text(66.6f, 356.8f, "Nominale").text(236.7f, 356.8f, "200,00 Stück");
	}

	private static float advanceTaxDays(ArtificialPdf pdf, float y) {
		pdf.text(66.6f, y, "Ex-Tag").text(236.7f, y, "02.01.2031");
		pdf.text(66.6f, y + 12f, "Zahltag").text(236.7f, y + 12f, "02.01.2031");
		return y + 36f;
	}

	private static float tax(ArtificialPdf pdf, float y, String label, String rate, String amount) {
		pdf.text(66.6f, y, label).right(234f, y, rate.isEmpty() ? " " : rate).text(236.7f, y + 1f, "EUR").right(401f, y, amount);
		return y + 11.8f;
	}

	/** The cost report: 10,00 + 20,00 for two securities, the second one on the second page. */
	public static byte[] costReport(String total) {
		return costReport(total, null, "20,00 EUR");
	}

	/** The cost report with what the exchange of a currency has cost for the second security, <code>null</code> for no such line. */
	public static byte[] costReport(String total, String currency, String secondTotal) {
		ArtificialPdf pdf = header(new ArtificialPdf(), "1 von 2");
		pdf.words(66.6f, 283.2f, "Information über die jährlichen Kosten Ihres Direkt-Depots für das Jahr 2030");
		amount(pdf, 307f, "Berichtszeitraum", "01.01.2030 - 31.12.2030");
		amount(pdf, 319f, "Durchschnittlicher Depotbestand im Berichtszeitraum", "2.000,00 EUR");
		pdf.words(66.6f, 343f, "Aggregierte Kostenübersicht im Berichtzeitraum");
		amount(pdf, 355f, "Wertpapierdienstleistungskosten", "12,00 EUR");
		pdf.words(80f, 367f, "davon erhielten wir von Dritten 11,00 EUR");
		if (currency != null) {
			amount(pdf, 373f, "Fremdwährungskosten - Laufend", currency);
		}
		amount(pdf, 385f, "Produktkosten gem. Emittent", "18,00 EUR");
		amount(pdf, 397f, "Aggregierte Kosten gesamt", total);
		amount(pdf, 409f, "Zusätzlich erhielten wir Zuwendungen", "0,00 EUR");
		security(pdf, 440f, "ARTIFICIAL TECH FUND", ISIN + " (WKN TEST01)", "4,00 EUR", "6,00 EUR", "10,00 EUR");
		header(pdf.newPage(), "2 von 2");
		security(pdf, 283.2f, "ARTIFICIAL BALANCED FUND", OTHER + " (WKN TEST02)", "8,00 EUR", "12,00 EUR", secondTotal);
		if (currency != null) {
			amount(pdf, 355.2f, "Fremdwährungskosten - Laufend", currency);
		}
		return pdf.toPdf();
	}

	/** The yearly statement of the fees of the account with the given IBAN, for 2030. */
	public static byte[] accountFees(String iban, String fees) {
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.text(66.6f, 60f, "Erika Mustermann").words(66.6f, 80f, "Internet: www.ing.de");
		pdf.size(14f).text(66.6f, 120f, "Entgeltaufstellung").size(9f);
		pdf.text(66.6f, 200f, "Kontobezeichnung").text(200f, 200f, "Girokonto");
		pdf.text(66.6f, 212f, "Kontokennung").words(200f, 212f, iban.replaceAll("(.{4})(?=.)", "$1 "));
		pdf.text(66.6f, 224f, "Zeitraum").words(200f, 224f, "Von 01.01.2030 bis 31.12.2030");
		pdf.text(66.6f, 236f, "Datum").text(200f, 236f, "05.01.2031");
		pdf.words(66.6f, 260f, "Angaben zu einzelnen Transaktionen sowie den Saldo Ihres Kontos entnehmen Sie bitte Ihren Kontoauszügen.");
		amount(pdf, 300f, "Insgesamt gezahlte Entgelte", fees);
		amount(pdf, 312f, "Insgesamt gezahlte Zinsen", "1,20 EUR");
		amount(pdf, 324f, "Insgesamt erhaltene Zinsen", "unzutreffend");
		pdf.newPage().words(66.6f, 80f, "Aufstellung der für das Konto gezahlten Entgelte");
		pdf.words(66.6f, 100f, "Girocard 12 1,49 Euro 12 17,88 Euro");
		return pdf.toPdf();
	}

	private static void security(ArtificialPdf pdf, float y, String name, String isin, String service, String product,
			String total) {
		pdf.text(66.6f, y, name).text(66.6f, y + 12f, "ISIN " + isin);
		amount(pdf, y + 24f, "Wertpapierdienstleistungskosten", service);
		pdf.words(80f, y + 36f, "Davon erhielten wir von Dritten 3,00 EUR");
		amount(pdf, y + 48f, "Produktkosten", product);
		amount(pdf, y + 60f, "Gesamtkosten Gattung", total);
	}

	private static void amount(ArtificialPdf pdf, float y, String label, String value) {
		pdf.words(66.6f, y, label).right(480f, y, value);
	}

	/** The valuation of the depot at 31.12.2031. */
	public static byte[] valuation(String total, String... rows) {
		StringBuilder text = new StringBuilder("\"Depotbewertung vom 31.12.2031 16:30:15\"\r\n");
		text.append("\"Kunde\";\"Erika Mustermann\"\r\n\"\";\"Max Mustermann\"\r\n\r\n\r\n");
		text.append("\"Depotnummer\";\"" + DEPOT + "\"\r\n\r\n" + VALUATION_HEADER + "\r\n");
		for (String row : rows) {
			text.append(row).append("\r\n");
		}
		text.append("\"\";\"\";\"\";\"\";\"\";\"Depot-Gesamtwert\";\"\";\"\";\"\";\"\";\"\";\"\";\"" + total
			+ "\";\"EUR\";\"-\";\"\";\"\"\r\n");
		return text.toString().getBytes(Charset.forName("ISO-8859-15"));
	}

	/**
	 * The older printing of the annual statement: the exchange rate below the price, the currency
	 * before the total.
	 */
	public static byte[] olderStatement(String foreignRate) {
		return statement("Jahresdepotauszug", foreignRate);
	}

	/** The statement with another title, e.g. of a shorter period. */
	public static byte[] statement(String title, String foreignRate) {
		ArtificialPdf pdf = header(new ArtificialPdf(), "1 von 1");
		pdf.text(66.6f, 283.2f, title);
		pdf.words(66.6f, 306.3f, "Wir überreichen Ihnen hiermit die zum 31.12.2030 abgeschlossene Aufstellung.");
		pdf.text(66.6f, 358.5f, "Depotbestand").text(180f, 358.5f, "Wertpapier-Informationen");
		pdf.text(370.8f, 358.5f, "Kurs/Dev.kurs").right(548f, 358.5f, "Kurswert in EUR");
		float y = 378f;
		for (List<String> row : List.of(List.of("10,00", "Artificial Tech Fund", "100,00 EUR", "1,00", "1.000,00 EUR", ISIN),
			List.of("4,00", "Artificial Foreign Corp.", "125,00 USD", foreignRate, "400,00 EUR", OTHER))) {
			pdf.text(66.6f, y, row.get(0)).text(151.5f, y, "Stück").text(180f, y, row.get(1));
			pdf.right(434.9f, y, row.get(2)).right(548.3f, y, row.get(4));
			pdf.text(180f, y + 10.8f, "Namens-Aktien o.N.").right(434.9f, y + 10.8f, row.get(3));
			pdf.text(180f, y + 21.6f, "ISIN (WKN):").text(247.8f, y + 21.6f, row.get(5) + " (TEST01)");
			y += 44f;
		}
		pdf.text(66.6f, y, "Anzahl Posten: 2").text(247.8f, y, "Gesamtkurswert").text(420f, y, "EUR");
		pdf.right(548.5f, y, "1.400,00 EUR");
		return pdf.toPdf();
	}

	/**
	 * The newer printing of the statement on two pages: the header "Stücke/Nominale", the exchange
	 * rate in a second header line, and the kind of custody below the ISIN.
	 */
	public static byte[] newerStatement(String total) {
		return newerStatement(total, "Gesamtkurswert", "Stücke/Nominale", "Wertpapier-Informationen", "Kurs", "Kurswert",
			"Devisenkurs");
	}

	/** The newer printing with other texts: the label of the total, the column headers, the second header line. */
	public static byte[] newerStatement(String total, String totalLabel, String... headers) {
		ArtificialPdf pdf = header(new ArtificialPdf(), "1 von 2");
		pdf.words(66.6f, 283.2f, "Depotauszug per 30.06.2031");
		pdf.words(66.6f, 319f, "wir übersenden Ihnen hiermit eine Aufstellung der für Sie verwahrten Wertpapiere.");
		newerHeader(pdf, 383.3f, headers);
		newerPosition(pdf, 415.4f, "10", "Artificial Tech Fund", "1.100,555 EUR", "11.005,55 EUR", ISIN);
		pdf.text(348.9f, 706.7f, "Übertrag Kurswert").right(548.5f, 706.7f, "11.005,55 EUR");
		header(pdf.newPage(), "2 von 2");
		newerHeader(pdf, 293.3f, headers);
		newerPosition(pdf, 325.2f, "1.200", "Artificial World ETF", "2,5 EUR", "3.000,00 EUR", OTHER);
		pdf.text(180f, 357.6f, "Verwahrart:").text(247.8f, 357.6f, "Wertpapierrechnung");
		pdf.text(180f, 368.4f, "Lagerland:").text(247.8f, 368.4f, "Musterland");
		pdf.words(66.6f, 461f, "Anzahl Posten: 2").text(247.8f, 461f, totalLabel).right(548.5f, 461f, total);
		pdf.words(66.6f, 534f, "Fehlen Kurse? Dann liegt uns kein offizieller Schlusskurs vor.");
		return pdf.toPdf();
	}

	private static void newerHeader(ArtificialPdf pdf, float y, String... headers) {
		pdf.text(66.6f, y, headers[0]).text(180f, y, headers[1]);
		pdf.right(434.9f, y, headers[2]).right(548.3f, y, headers[3]).right(435f, y + 12.5f, headers[4]);
	}

	private static void newerPosition(ArtificialPdf pdf, float y, String quantity, String name, String price, String value,
			String isin) {
		pdf.text(66.6f, y, quantity).text(151.5f, y, "Stück").text(180f, y, name);
		pdf.right(434.9f, y, price).right(548.3f, y, value);
		pdf.text(180f, y + 10.8f, "Inhaber-Anteile").text(180f, y + 21.6f, "ISIN (WKN):");
		pdf.text(247.8f, y + 21.6f, isin + " (TEST01)");
	}

	/** The older printing of a dividend: account number and bank code instead of an IBAN. */
	public static byte[] olderDividend(String bankCodeLabel) {
		ArtificialPdf pdf = header(new ArtificialPdf(), "1 von 1");
		float y = 283.2f;
		for (String[] row : new String[][] { { "Dividendengutschrift", null, null }, { "ISIN (WKN)", ISIN + " (TEST01)", null },
			{ "Wertpapierbezeichnung", "Artificial Tech Fund", null }, { null, "Inhaber-Anteile", null },
			{ "Nominale", "10,00 Stück", null }, { "Zins-/Dividendensatz", "0,65 EUR", null },
			{ "Zahltag", "17.06.2031", null }, { "Brutto", "EUR", "6,50" },
			{ "Gesamtbetrag zu Ihren Gunsten", "EUR", "6,50" }, { "Abrechnungskonto", "1234567890", null },
			{ "Valuta", "17.06.2031", null } }) {
			if (row[0] != null) {
				pdf.text(66.6f, y, row[0]);
			}
			if (row[1] != null) {
				pdf.text(236.7f, y, row[1]);
			}
			if (row[2] != null) {
				pdf.right(401f, y, row[2]);
			}
			y += 12f;
		}
		pdf.words(66.6f, y, "Steuerfreie Leistung aus dem steuerlichen Einlagekonto §27 KStG.");
		pdf.size(5.5f).text(66.6f, 800f, "Artificial Test Bank AG   " + bankCodeLabel + " 123 456 78");
		return pdf.toPdf();
	}
}
