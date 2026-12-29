/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;

/**
 * Makes the documents of the invented Muster household in <code>src/test/musterhaushalt</code>, which are committed:
 * the test and whoever replays <code>ablauf.md</code> take the same files.
 *
 * <p>
 * A run gives the same bytes each time and on each machine: the dates and the id of a file come from its content, and
 * nothing is compressed, since the result of that depends on the library of the system. After a change here, start
 * {@link #main(String[])} in the directory <code>scriniarius</code>; {@link TestMusterHousehold} compares.
 * </p>
 */
final class MusterFiles {

	/** The folder of the household, relative to the module. */
	static final Path HOUSEHOLD = Path.of("src/test/musterhaushalt");

	static final PDFont PLAIN = new PDType1Font(FontName.HELVETICA);

	static final PDFont BOLD = new PDType1Font(FontName.HELVETICA_BOLD);

	private static final PDFont PRINTER = new PDType1Font(FontName.COURIER);

	private static final PDFont PRINTER_BOLD = new PDType1Font(FontName.COURIER_BOLD);

	static final Color GRAY = new Color(0x66, 0x66, 0x66);

	/* In a line of its own: a word across the page would be in the middle of the text of the file. */
	static final Color MARK = new Color(0xD0, 0xD0, 0xD0);

	static final List<String> FAMILY = List.of("Anna und Jonas Muster", "Musterweg 7", "00000 Musterstadt");

	static final String INVENTED = "Muster – frei erfundenes Dokument, keine echte Forderung";

	private static final Company ROOFER = new Company("Dachdeckerei Musterziegel GmbH", "Dächer · Dachrinnen · Dämmung", "Firststraße 3",
		"00000 Musterstadt", "DE03 9990 0009 0000 0004 00", new Color(0x9C, 0x3B, 0x1F));

	private static final Company HEATING = new Company("Heizungsbau Musterwarm GmbH", "Heizung · Sanitär · Wartung", "Kesselgasse 12",
		"00000 Musterstadt", "DE19 9990 0009 0000 0005 00", new Color(0x1F, 0x5C, 0x8A));

	private static final Company PAINTER = new Company("Malerbetrieb Musterpinsel", "Innen · Außen · Tapeten", "Farbweg 8",
		"00000 Musterstadt", "DE35 9990 0009 0000 0006 00", new Color(0x6A, 0x3D, 0x7C));

	private static final Company SURVEYOR = new Company("Vermessungsbüro Musterpunkt", "Lagepläne · Absteckung · Gebäudeaufmaß", "Lotstraße 21",
		"00000 Musterstadt", "DE51 9990 0009 0000 0007 00", new Color(0x3F, 0x5E, 0x3A));

	private static final Company CHIMNEY_SWEEP = new Company("Schornsteinfeger Musterruß", "Messen · Kehren · Beraten", "Kaminweg 5",
		"00000 Musterstadt", "DE67 9990 0009 0000 0008 00", new Color(0x33, 0x33, 0x33));

	private static final Company ELECTRICIAN = new Company("Elektro Musterstrom", "Installation · Reparatur · Beleuchtung", "Drahtgasse 14",
		"00000 Musterstadt", "DE83 9990 0009 0000 0009 00", new Color(0xB0, 0x7A, 0x12));

	private MusterFiles() {
		// No instances.
	}

	/** Writes all documents. */
	public static void main(String[] args) throws IOException {
		for (Map.Entry<String, byte[]> file : all().entrySet()) {
			Path path = HOUSEHOLD.resolve(file.getKey());
			Files.createDirectories(path.getParent());
			Files.write(path, file.getValue());
			System.out.println(path);
		}
	}

	/** The documents of all phases: the content by the path below {@link #HOUSEHOLD}. */
	static Map<String, byte[]> all() {
		Map<String, byte[]> result = new TreeMap<>();
		accounts(result);
		MusterStatements.add(result);
		assignments(result);
		MusterLetters.add(result);
		MusterSecurities.add(result);
		return result;
	}

	/** Phase 1: what is paid by hand. */
	private static void accounts(Map<String, byte[]> files) {
		files.put("1-konten/2024-10-05-Kassenbon-Baumarkt.pdf", receipt(
			List.of("BAUMARKT MUSTERHOF", "Musterring 1", "00000 Musterstadt"),
			LocalDate.of(2024, 10, 5), "10:42", "Bon-Nr. 0815",
			List.of(
				new Item("Dachlatten 2 m", 6, 450),
				new Item("Holzschrauben 200 St.", 1, 899),
				new Item("Wetterschutzfarbe", 1, 1401),
				new Item("Gartenstuhl Buche", 1, 3000))));

		files.put("1-konten/2024-10-08-Rechnung-Dachdecker.pdf", invoice(
			ROOFER,
			"D-2024-117", "K-2041", LocalDate.of(2024, 10, 8), 14,
			"Reparatur nach Sturmschaden, Musterweg 7, ausgeführt am 1. Oktober 2024",
			List.of(
				new Item("Anfahrt", 1, 4500),
				new Item("Dachziegel rot, geliefert", 25, 420),
				new Item("Arbeitszeit Dachdecker, Stunden", 5, 5000))));

		files.put("1-konten/2024-11-06-Rechnung-Heizung.pdf", invoice(
			HEATING,
			"H-24-0563", "10077", LocalDate.of(2024, 11, 6), 14,
			"Jährliche Wartung der Gasheizung, Musterweg 7, ausgeführt am 4. November 2024",
			List.of(
				new Item("Wartung Gas-Brennwertgerät, pauschal", 1, 12900),
				new Item("Dichtungssatz", 1, 2100),
				new Item("Anfahrt", 1, 3000))));
	}

	/** Phase 3: the invoices whose payments are on the statements of March to May 2025. */
	private static void assignments(Map<String, byte[]> files) {
		String folder = "3-zuordnung/";
		files.put(folder + "2025-03-04-Rechnung-D-2025-031.pdf", invoice(ROOFER, "D-2025-031", "K-2041", LocalDate.of(2025, 3, 4), 14,
			"Dachfenster abgedichtet, Musterweg 7, ausgeführt am 27. Februar 2025",
			List.of(new Item("Anfahrt", 1, 4500), new Item("Eindeckrahmen", 1, 9500), new Item("Arbeitszeit Dachdecker, Stunden", 3, 5000))));
		files.put(folder + "2025-04-02-Rechnung-D-2025-044.pdf", invoice(ROOFER, "D-2025-044", "K-2041", LocalDate.of(2025, 4, 2), 14,
			"First neu verklammert, Musterweg 7, ausgeführt am 28. März 2025",
			List.of(new Item("Anfahrt", 1, 5000), new Item("Arbeitszeit Dachdecker, Stunden", 4, 5000))));
		files.put(folder + "2025-04-14-Rechnung-D-2025-052.pdf", invoice(ROOFER, "D-2025-052", "K-2041", LocalDate.of(2025, 4, 14), 14,
			"Fallrohr mit Anschluss für die Regentonne im Garten, ausgeführt am 9. April 2025",
			List.of(new Item("Fallrohr mit Regensammler", 1, 10000), new Item("Arbeitszeit Dachdecker, Stunden", 2, 5000))));
		files.put(folder + "2025-04-07-Rechnung-H-25-0188.pdf", invoice(HEATING, "H-25-0188", "10077", LocalDate.of(2025, 4, 7), 30,
			new Terms(2, 10, true), "Thermostat im Bad getauscht, Musterweg 7, ausgeführt am 3. April 2025",
			List.of(new Item("Heizkörperthermostat", 1, 3403), new Item("Anfahrt und Einbau, pauschal", 1, 5000))));
		files.put(folder + "2025-04-10-Rechnung-M-2025-118.pdf", invoice(PAINTER, "M-2025-118", "318", LocalDate.of(2025, 4, 10), 14,
			"Garagentor gestrichen, Musterweg 7, ausgeführt am 8. April 2025",
			List.of(new Item("Lack und Grundierung", 1, 3403), new Item("Arbeitszeit, pauschal", 1, 5000))));
		files.put(folder + "2025-04-09-Rechnung-V-2025-07.pdf", invoice(SURVEYOR, "V-2025-07", "MU-7", LocalDate.of(2025, 4, 9), 14,
			"Aufmaß des Dachstuhls für die Reparatur, Musterweg 7, am 1. April 2025",
			List.of(new Item("Aufmaß vor Ort, Stunden", 4, 8000), new Item("Plan im Maßstab 1:50", 1, 18000))));
		files.put(folder + "2025-04-08-Rechnung-S-2025-90.pdf", invoice(CHIMNEY_SWEEP, "S-2025-90", "77", LocalDate.of(2025, 4, 8), 14,
			new Terms(0, 0, false), "Abgasmessung an der Gasheizung, Musterweg 7, am 8. April 2025",
			List.of(new Item("Messung und Bescheinigung", 1, 4500))));
		files.put(folder + "2025-04-15-Rechnung-E-2025-310.pdf", invoice(ELECTRICIAN, "E-2025-310", "2207", LocalDate.of(2025, 4, 15), 14,
			"Steckdose im Flur ersetzt, Musterweg 7, ausgeführt am 11. April 2025",
			List.of(new Item("Kleinauftrag, pauschal", 1, 7500))));
		files.put(folder + "2025-04-16-Rechnung-E-2025-311.pdf", invoice(ELECTRICIAN, "E-2025-311", "2207", LocalDate.of(2025, 4, 16), 14,
			"Lampe im Keller angeschlossen, Musterweg 7, ausgeführt am 14. April 2025",
			List.of(new Item("Kleinauftrag, pauschal", 1, 7500))));
	}

	/** Who writes an invoice. */
	record Company(String name, String trade, String street, String town, String iban, Color color) {
		// Values only.
	}

	/** A line of an invoice or a receipt, with the price of one in cents. */
	private record Item(String name, int number, long price) {
		long total() {
			return number * price;
		}
	}

	/** The discount in percent for who pays within some days, 0 for none, and whether the tax is added. */
	private record Terms(int percent, int days, boolean tax) {
		// Values only.
	}

	/** An invoice without a discount. */
	private static byte[] invoice(Company from, String number, String customer, LocalDate date, int days, String subject, List<Item> items) {
		return invoice(from, number, customer, date, days, new Terms(0, 0, true), subject, items);
	}

	/** An invoice on one page: the prices are without the tax of 19 %, which is added. */
	private static byte[] invoice(Company from, String number, String customer, LocalDate date, int days, Terms terms, String subject, List<Item> items) {
		long net = items.stream().mapToLong(Item::total).sum();
		long tax = terms.tax() ? Math.round(net * 0.19) : 0;
		return file("Rechnung " + number, from.name(), date, PDRectangle.A4, sheet -> {
			sheet.color(MARK);
			sheet.right(BOLD, 40, 538, 735, "MUSTER");
			sheet.color(from.color());
			sheet.box(0, 822, 595, 20);
			sheet.text(BOLD, 18, 57, 780, from.name());
			sheet.color(GRAY);
			sheet.text(PLAIN, 9, 57, 766, from.trade());
			sheet.text(PLAIN, 7, 57, 712, from.name() + " · " + from.street() + " · " + from.town());

			sheet.color(Color.BLACK);
			float y = 694;
			for (String line : FAMILY) {
				sheet.text(PLAIN, 11, 57, y, line);
				y -= 14;
			}
			y = 694;
			for (List<String> value : List.of(
				List.of("Rechnungsnummer", number),
				List.of("Kundennummer", customer),
				List.of("Rechnungsdatum", day(date)))) {
				sheet.text(PLAIN, 10, 365, y, value.get(0));
				sheet.right(PLAIN, 10, 538, y, value.get(1));
				y -= 14;
			}

			sheet.text(BOLD, 15, 57, 610, "Rechnung " + number);
			sheet.text(PLAIN, 10, 57, 588, subject);

			sheet.text(BOLD, 9, 57, 556, "Pos.");
			sheet.text(BOLD, 9, 90, 556, "Leistung");
			sheet.right(BOLD, 9, 390, 556, "Menge");
			sheet.right(BOLD, 9, 465, 556, "Einzelpreis €");
			sheet.right(BOLD, 9, 538, 556, "Betrag €");
			sheet.line(57, 550, 538);
			y = 534;
			for (Item item : items) {
				sheet.text(PLAIN, 10, 57, y, String.valueOf(items.indexOf(item) + 1));
				sheet.text(PLAIN, 10, 90, y, item.name());
				sheet.right(PLAIN, 10, 390, y, String.valueOf(item.number()));
				sheet.right(PLAIN, 10, 465, y, money(item.price()));
				sheet.right(PLAIN, 10, 538, y, money(item.total()));
				y -= 18;
			}
			sheet.line(57, y + 8, 538);
			y -= 8;
			if (terms.tax()) {
				sheet.text(PLAIN, 10, 340, y, "Summe netto");
				sheet.right(PLAIN, 10, 538, y, money(net));
				y -= 16;
				sheet.text(PLAIN, 10, 340, y, "zzgl. 19 % USt.");
				sheet.right(PLAIN, 10, 538, y, money(tax));
				y -= 20;
			} else {
				sheet.text(PLAIN, 8, 57, y, "Keine Umsatzsteuer nach § 19 UStG (Kleinunternehmer).");
				y -= 4;
			}
			sheet.text(BOLD, 11, 340, y, "Rechnungsbetrag");
			sheet.right(BOLD, 11, 538, y, money(net + tax) + " €");
			sheet.line(340, y - 6, 538);

			y -= 50;
			if (terms.percent() > 0) {
				sheet.text(PLAIN, 10, 57, y + 14, "Bei Zahlung bis zum " + day(date.plusDays(terms.days())) + " ziehen Sie " + terms.percent() + " % Skonto ab: "
					+ money(Math.round((net + tax) * (100 - terms.percent()) / 100.0)) + " €.");
			}
			sheet.text(PLAIN, 10, 57, y, "Bitte überweisen Sie den Betrag ohne Abzug bis zum " + day(date.plusDays(days)) + ".");
			sheet.text(PLAIN, 10, 57, y - 14, "Verwendungszweck: Rechnung " + number);
			sheet.text(PLAIN, 10, 57, y - 40, "Vielen Dank für Ihren Auftrag.");

			sheet.color(GRAY);
			sheet.line(57, 84, 538);
			sheet.text(PLAIN, 8, 57, 70, from.name());
			sheet.text(PLAIN, 8, 57, 59, from.street());
			sheet.text(PLAIN, 8, 57, 48, from.town());
			sheet.text(PLAIN, 8, 230, 70, "Musterbank");
			sheet.text(PLAIN, 8, 230, 59, "IBAN " + from.iban());
			sheet.text(PLAIN, 8, 430, 70, "Steuernummer");
			sheet.text(PLAIN, 8, 430, 59, "000/000/00000");
			sheet.text(PLAIN, 8, 57, 26, INVENTED);
		});
	}

	/** A receipt of a till, 80 mm wide: the prices contain the tax of 19 %. */
	private static byte[] receipt(List<String> shop, LocalDate date, String time, String number, List<Item> items) {
		long total = items.stream().mapToLong(Item::total).sum();
		long net = Math.round(total / 1.19);
		float width = 227;
		float height = 345 + 11 * (items.size() + items.stream().filter(item -> item.number() > 1).count());
		return file("Kassenbon", shop.get(0), date, new PDRectangle(width, height), sheet -> {
			sheet.color(Color.BLACK);
			float y = height - 32;
			sheet.center(PRINTER_BOLD, 12, width / 2, y, shop.get(0));
			for (String line : shop.subList(1, shop.size())) {
				y -= 13;
				sheet.center(PRINTER, 9, width / 2, y, line);
			}
			y -= 26;
			sheet.text(PRINTER, 9, 14, y, day(date) + " " + time);
			sheet.right(PRINTER, 9, width - 14, y, number);
			y -= 6;
			sheet.line(14, y, width - 14);
			y -= 14;
			sheet.right(PRINTER, 9, width - 14, y, "EUR");
			for (Item item : items) {
				y -= 11;
				sheet.text(PRINTER, 9, 14, y, item.name());
				if (item.number() > 1) {
					y -= 11;
					sheet.text(PRINTER, 9, 24, y, item.number() + " x " + money(item.price()));
				}
				sheet.right(PRINTER, 9, width - 14, y, money(item.total()));
			}
			y -= 6;
			sheet.line(14, y, width - 14);
			y -= 16;
			sheet.text(PRINTER_BOLD, 12, 14, y, "SUMME");
			sheet.right(PRINTER_BOLD, 12, width - 14, y, money(total));
			y -= 18;
			sheet.text(PRINTER, 9, 14, y, "Girocard");
			sheet.right(PRINTER, 9, width - 14, y, money(total));
			y -= 20;
			sheet.text(PRINTER, 9, 14, y, "Netto");
			sheet.right(PRINTER, 9, width - 14, y, money(net));
			y -= 11;
			sheet.text(PRINTER, 9, 14, y, "USt. 19 %");
			sheet.right(PRINTER, 9, width - 14, y, money(total - net));
			y -= 28;
			sheet.center(PRINTER, 9, width / 2, y, "Vielen Dank für Ihren Einkauf");
			sheet.color(MARK);
			sheet.center(BOLD, 40, width / 2, 46, "MUSTER");
			sheet.color(GRAY);
			sheet.center(PLAIN, 7, width / 2, 24, INVENTED);
		});
	}

	static String money(long cents) {
		return String.format(Locale.GERMANY, "%,.2f", Double.valueOf(cents / 100.0));
	}

	static String day(LocalDate date) {
		return DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY).format(date);
	}

	/** A PDF file of one page, created in the morning of the given day. */
	static byte[] file(String title, String author, LocalDate date, PDRectangle size, Drawing drawing) {
		try (PDDocument document = new PDDocument()) {
			PDPage page = new PDPage(size);
			document.addPage(page);
			try (PDPageContentStream out = new PDPageContentStream(document, page, AppendMode.OVERWRITE, false)) {
				drawing.draw(new Sheet(out));
			}
			GregorianCalendar created = new GregorianCalendar(TimeZone.getTimeZone(ZoneOffset.UTC), Locale.ROOT);
			created.setTimeInMillis(date.atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli());
			PDDocumentInformation information = document.getDocumentInformation();
			information.setTitle(title + " (Muster)");
			information.setAuthor(author);
			information.setCreationDate(created);
			information.setModificationDate(created);
			document.getDocumentCatalog().setLanguage("de");
			// Otherwise, the id of the file would be made of the current time.
			document.setDocumentId(Long.valueOf(created.getTimeInMillis()));
			ByteArrayOutputStream result = new ByteArrayOutputStream();
			document.save(result, CompressParameters.NO_COMPRESSION);
			return result.toByteArray();
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** What is on a page. */
	interface Drawing {
		void draw(Sheet sheet) throws IOException;
	}

	/** A page to write on, in points from the bottom left. */
	record Sheet(PDPageContentStream out) {

		void color(Color color) throws IOException {
			out.setNonStrokingColor(color);
			out.setStrokingColor(color);
		}

		void text(PDFont font, float size, float x, float y, String text) throws IOException {
			out.beginText();
			out.setFont(font, size);
			out.newLineAtOffset(x, y);
			out.showText(text);
			out.endText();
		}

		void right(PDFont font, float size, float x, float y, String text) throws IOException {
			text(font, size, x - width(font, size, text), y, text);
		}

		void center(PDFont font, float size, float x, float y, String text) throws IOException {
			text(font, size, x - width(font, size, text) / 2, y, text);
		}

		private static float width(PDFont font, float size, String text) throws IOException {
			return font.getStringWidth(text) / 1000 * size;
		}

		void line(float x, float y, float end) throws IOException {
			out.setLineWidth(0.6f);
			out.moveTo(x, y);
			out.lineTo(end, y);
			out.stroke();
		}

		void box(float x, float y, float width, float height) throws IOException {
			out.addRect(x, y, width, height);
			out.fill();
		}
	}

}
