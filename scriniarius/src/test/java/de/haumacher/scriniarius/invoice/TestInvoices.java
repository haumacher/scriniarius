/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import junit.framework.Test;
import junit.framework.TestSuite;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.PersonManagerSetup;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;

import de.haumacher.scriniarius.xml.XmlElement;

/**
 * Reading of the data of electronic invoices, without the archive.
 */
public class TestInvoices extends BasicTestCase {

	/** The same invoice in both formats of the XRechnung. */
	public void testXRechnung() throws Exception {
		for (String name : List.of(InvoiceSamples.UBL, InvoiceSamples.CII)) {
			BinaryData file = InvoiceSamples.sent(InvoiceSamples.content(name), "any.bin");
			assertTrue(name, Invoices.isInvoiceFile(file));
			Invoice invoice = Invoices.read(file);
			assertValues(invoice, "123456XX", "2016-04-04", "336.9", "336.9", null, "[Seller name]");
			assertEquals("EUR", invoice.currency());
			assertEquals("[Buyer identifier]", invoice.buyer().number());
			assertEquals(List.of("[Seller address line 1]"), invoice.seller().address().lines());
			assertEquals("12345", invoice.seller().address().postcode());
			assertEquals("[Seller city]", invoice.seller().address().city());
			assertEquals(2, invoice.lines().size());
			assertEquals(1, invoice.taxes().size());
			assertFalse(invoice.creditNote());
			assertEquals("Without the code of the subject.",
				List.of("Es gelten unsere Allgem. Geschäftsbedingungen, die Sie unter […] finden."), invoice.notes());
		}
	}

	/** A credit note keeps the amounts as they are stated, and names the invoice it is for. */
	public void testCreditNote() throws Exception {
		Invoice invoice = Invoices.read(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.CREDIT_NOTE), "a.xml"));
		assertTrue(invoice.creditNote());
		assertValues(invoice, "GS-2026-004", "2026-11-20", "47.60", "47.60", null, "Leuchten Beispiel e.K.");
		assertEquals("RE-2026-771", invoice.references().get(0).number());

		String cii = InvoiceSamples.text(InvoiceSamples.CII).replace(">380<", ">381<");
		assertTrue(Invoices.read(InvoiceSamples.sent(cii, "a.xml")).creditNote());
	}

	/** The profiles and versions of ZUGFeRD and Factur-X, each under the name its version lays down. */
	public void testPdf() throws Exception {
		Invoice real = Invoices.read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "a.pdf"));
		assertValues(real, "RE-20201121/508", "2020-11-21", "571.04", "571.04", "2020-12-12", "Bei Spiel GmbH");
		assertEquals("2", real.buyer().number());

		assertValues(inPdf("factur-x.xml", InvoiceSamples.MINIMUM), "M-2026-17", "2026-11-03", "119.00", "119.00", null,
			"Tischlerei Beispiel GmbH");
		assertValues(inPdf("Factur-X.XML", InvoiceSamples.PAID), "W-7001", "2026-11-10", "0.00", "238.00", null, "Versand Beispiel AG");
		assertValues(inPdf("ZUGFeRD-invoice.xml", InvoiceSamples.ZUGFERD_1), "Z1-88", "2015-03-05", null, "59.50", "2015-04-04",
			"Gartenbau Beispiel");
		assertValues(inPdf("xrechnung.xml", InvoiceSamples.UBL), "123456XX", "2016-04-04", "336.9", "336.9", null, "[Seller name]");
	}

	/** The PDF names its files in one place or the other. */
	public void testPlacesInPdf() throws Exception {
		byte[] data = InvoiceSamples.content(InvoiceSamples.MINIMUM);
		assertNotNull(inPdf(Map.of("factur-x.xml", data), true, false));
		assertNotNull(inPdf(Map.of("factur-x.xml", data), false, true));
		assertNull(inPdf(Map.of("factur-x.xml", data), false, false));
		assertNull(inPdf(Map.of("other.xml", data), true, true));
		assertNull(Invoices.read(InvoiceSamples.pdf("no PDF file".getBytes(StandardCharsets.UTF_8), "a.pdf")));
	}

	/** Of several files, the first one that can be read is the invoice. */
	public void testSeveralFilesInPdf() throws Exception {
		Map<String, byte[]> files = new LinkedHashMap<>();
		files.put("a-terms.pdf", "Terms".getBytes(StandardCharsets.UTF_8));
		files.put("factur-x.xml", half(InvoiceSamples.MINIMUM));
		files.put("zugferd-invoice.xml", InvoiceSamples.content(InvoiceSamples.ZUGFERD_1));
		assertEquals("Z1-88", inPdf(files, true, true).number());

		files.put("factur-x.xml", InvoiceSamples.content(InvoiceSamples.MINIMUM));
		assertEquals("M-2026-17", inPdf(files, true, true).number());
	}

	/** Damaged, foreign or endless data in a PDF file is as if it was not there. */
	public void testDamagedInPdf() throws Exception {
		assertNull(inPdf(Map.of("factur-x.xml", half(InvoiceSamples.MINIMUM)), true, true));
		assertNull(inPdf(Map.of("factur-x.xml", "<note/>".getBytes(StandardCharsets.UTF_8)), true, true));
		assertNull(inPdf(Map.of("factur-x.xml", new byte[0]), true, true));
		// Packed, these are some kilobytes.
		assertNull(inPdf(Map.of("factur-x.xml", new byte[XmlElement.MAX_SIZE + 1]), true, true));
	}

	/** The root element with its namespace decides, not the name, the type or the encoding. */
	public void testOtherFiles() throws Exception {
		assertFalse(isInvoice("<note/>", "xrechnung.xml"));
		assertFalse(isInvoice("<Invoice/>", "xrechnung.xml"));
		assertFalse(isInvoice("<Invoice xmlns=\"urn:other\"/>", "xrechnung.xml"));
		assertFalse(isInvoice("Four", "xrechnung.xml"));
		assertFalse(isInvoice("", "xrechnung.xml"));
		assertFalse("Only within a PDF file.", isInvoice(InvoiceSamples.text(InvoiceSamples.ZUGFERD_1), "a.xml"));
		assertFalse("A lock of a program.", isInvoice(InvoiceSamples.text(InvoiceSamples.UBL), "~a.xml"));
		assertFalse(Invoices.isInvoiceFile(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "a.pdf")));

		String text = InvoiceSamples.text(InvoiceSamples.UBL);
		assertTrue(isInvoice("\uFEFF" + text, "a"));
		byte[] utf16 = text.replace("UTF-8", "UTF-16").getBytes(StandardCharsets.UTF_16);
		assertEquals("123456XX", Invoices.read(InvoiceSamples.sent(utf16, "a.txt")).number());
	}

	/** Neither a file nor an address an entity names is opened, and no entity is multiplied. */
	public void testEntities() throws Exception {
		Path secret = Files.createTempFile("test-invoices", ".txt");
		try {
			Files.writeString(secret, "SECRET");
			String text = InvoiceSamples.text(InvoiceSamples.UBL);
			int root = text.indexOf("<ubl:Invoice");
			assertTrue(root > 0);
			for (String type : List.of(
				"<!DOCTYPE x [<!ENTITY e SYSTEM \"" + secret.toUri() + "\">]>",
				"<!DOCTYPE x SYSTEM \"" + secret.toUri() + "\">",
				"<!DOCTYPE x [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;&a;&a;\"><!ENTITY e \"&b;&b;&b;&b;\">]>")) {
				String evil = text.substring(0, root) + type + text.substring(root).replace("123456XX", "&e;");
				assertRefused(I18NConstants.ERROR_DOCUMENT_TYPE, evil);
			}
			assertRefused(I18NConstants.ERROR_DAMAGED, text.replace("123456XX", "&e;"));
		} finally {
			Files.delete(secret);
		}
	}

	/** What is damaged, too deep or too large ends with a reason. */
	public void testLimits() throws Exception {
		String text = InvoiceSamples.text(InvoiceSamples.UBL);
		assertRefused(I18NConstants.ERROR_DAMAGED, text.substring(0, text.length() / 2));
		String end = "</ubl:Invoice>";
		assertTrue(text.contains(end));
		assertRefused(I18NConstants.ERROR_TOO_LARGE, text.replace(end, "<a>".repeat(60) + "</a>".repeat(60) + end));
		assertRefused(I18NConstants.ERROR_TOO_LARGE, text.replace(end, "<a/>".repeat(XmlElement.MAX_ELEMENTS) + end));
	}

	/** What cannot be read is missing, and the rest is there. */
	public void testUnreadableValues() throws Exception {
		Invoice invoice = Invoices.read(InvoiceSamples.sent(InvoiceSamples.text(InvoiceSamples.CII)
			.replace("20160404", "20160431")
			.replace("<ram:DuePayableAmount>336.9", "<ram:DuePayableAmount>1E999999999"), "a.xml"));
		assertValues(invoice, "123456XX", null, null, "336.9", null, "[Seller name]");
	}

	/** Dates and amounts as the formats and people write them. */
	public void testValues() {
		assertEquals(LocalDate.of(2026, 12, 24), Values.codedDate("20261224", "102"));
		assertEquals(LocalDate.of(2026, 12, 24), Values.codedDate("202612241200", "203"));
		assertNull("A month is no date.", Values.codedDate("202612", "610"));
		assertNull(Values.codedDate("2026-12-24", "102"));
		assertEquals(LocalDate.of(2026, 12, 24), Values.xmlDate("2026-12-24+01:00"));
		assertNull(Values.xmlDate("2026-02-30"));

		assertEquals(new BigDecimal("-0.10"), Values.decimal("-0.10"));
		assertNull(Values.decimal("1,5"));
		assertNull(Values.decimal("1e5"));

		assertDue("2027-01-15", "Zahlbar bis zum 15.01.2027 ohne Abzug.");
		assertDue("2027-01-05", "Bitte zahlen Sie bis spätestens 5.1.2027");
		assertDue("2027-01-15", "Payment due by 2027-01-15");
		assertDue(null, "Zahlbar innerhalb von 14 Tagen.");
		assertDue(null, "2% Skonto bis zum 15.01.2027, netto bis 30.01.2027");
		assertDue("2027-01-30", "#SKONTO#TAGE=14#PROZENT=2.00#\nZahlbar bis 30.01.2027");
		assertDue(null, "Zahlbar bis 32.13.2027");
		assertEquals("The first instalment.", LocalDate.of(2027, 1, 1),
			Values.dueDate(List.of(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 1, 1)), List.of("bis 01.03.2027")));
	}

	/** The readable page escapes what the invoice says and refers to nothing. */
	public void testPage() throws Exception {
		Invoice invoice = Invoices.read(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.CREDIT_NOTE), "a.xml"));
		String[] page = new String[1];
		executeInLocale(Locale.GERMANY, () -> page[0] = new InvoicePage(invoice).html());
		String html = page[0];
		assertTrue(html, html.contains("GS-2026-004"));
		assertTrue(html, html.contains("47,60"));
		assertTrue(html, html.contains("&lt;b&gt;einer&lt;/b&gt;"));
		assertTrue(html, html.contains("&lt;img"));
		assertFalse(html, html.contains("<img"));
		assertFalse(html, html.contains("<a "));
	}

	private static void assertDue(String expected, String terms) {
		assertEquals(terms, expected == null ? null : LocalDate.parse(expected), Values.dueDate(List.of(), List.of(terms)));
	}

	private static void assertRefused(ResKey reason, String text) throws IOException {
		BinaryData file = InvoiceSamples.sent(text, "a.xml");
		assertTrue("It is taken for an invoice.", Invoices.isInvoiceFile(file));
		try {
			Invoices.read(file);
		} catch (InvoiceException ex) {
			assertEquals(reason, ex.getErrorKey());
			return;
		}
		fail("The data is not taken.");
	}

	private static boolean isInvoice(String text, String name) throws IOException {
		return Invoices.isInvoiceFile(InvoiceSamples.sent(text, name));
	}

	private static byte[] half(String sample) throws IOException {
		String text = InvoiceSamples.text(sample);
		return text.substring(0, text.length() / 2).getBytes(StandardCharsets.UTF_8);
	}

	private static Invoice inPdf(String name, String sample) throws IOException {
		return inPdf(Map.of(name, InvoiceSamples.content(sample)), true, true);
	}

	private static Invoice inPdf(Map<String, byte[]> files, boolean inTree, boolean associated) throws IOException {
		return Invoices.read(InvoiceSamples.pdf(InvoiceSamples.pdfWith(1, files, inTree, associated), "a.pdf"));
	}

	private static void assertValues(Invoice invoice, String number, String date, String due, String gross, String dueDate, String seller) {
		assertNotNull(invoice);
		assertEquals(number, invoice.number());
		assertEquals(date, text(invoice.issueDate()));
		assertEquals(due, text(invoice.totals().due()));
		assertEquals(gross, text(invoice.totals().gross()));
		assertEquals(dueDate, text(invoice.payment().dueDate()));
		assertEquals(seller, invoice.seller().name());
	}

	private static String text(Object value) {
		return value == null ? null : value.toString();
	}

	/** The tests with the texts of the application. */
	public static Test suite() {
		return PersonManagerSetup.createPersonManagerSetup(
			ServiceTestSetup.createSetup(new TestSuite(TestInvoices.class), ResourcesModule.Module.INSTANCE));
	}

}
