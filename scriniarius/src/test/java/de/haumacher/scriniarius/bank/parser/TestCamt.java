/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ArtificialCamt.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import junit.framework.Test;
import junit.framework.TestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.ArtificialCamt.Entry;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.Period;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Test of {@link CamtFile} and {@link CamtReader} with artificial messages.
 */
@SuppressWarnings("javadoc")
public class TestCamt extends TestCase {

	private static final String CREATED = "2031-02-01T06:15:00+01:00";

	private static final Entry PAY = payment("2500.00", "2031-01-28", "GEHALT", "Beispiel GmbH", "Gehalt Januar");

	private static final Entry RENT = new Entry("-800.00", "2031-01-03", "FOLGELASTSCHRIFT", new Detail("E2E-1", "M-17", "DE98ZZZ09999999999", null, null,
		new Party("Erika Beispiel", IBAN, null), new Party("Hausverwaltung Beispiel", "DE67900000172233445577", "TESTDE11XXX"), "Miete Januar\nWohnung 3 & Keller", ""));

	public static Test suite() {
		return ParserTests.suite(TestCamt.class);
	}

	private static BinaryData file(byte[] content) {
		// Neither the name nor the content type tells anything.
		return BinaryDataFactory.createBinaryData(content, "application/octet-stream", "file");
	}

	private static ParseResult read(byte[] content) {
		ParseResult result = FormMapping.kept(BankDocuments.read(file(content)));
		assertEquals(result != null, BankDocuments.mayBe(file(content), List.of()));
		return result;
	}

	private static ParseResult read(ArtificialCamt message) {
		return read(message.toBytes());
	}

	/** The newest line first, as online banking has it. */
	private static ArtificialCamt january() {
		return message("052", 8, CREATED).withBalance("PRCD", "2030-12-31", "100.00").withBalance("CLBD", "2031-01-31", "1800.00").with(PAY, RENT);
	}

	private static List<ProposedPosting> lines(ParseResult result) {
		return result.transactions().stream().map(ProposedTransaction::postings).map(postings -> {
			assertEquals(1, postings.size());
			return postings.get(0);
		}).toList();
	}

	private static String amounts(ParseResult result) {
		return lines(result).stream().map(line -> line.bankAttributes().get("bookingDate") + " " + line.amount()).collect(Collectors.joining(", "));
	}

	private static Map<String, Object> attributes(ArtificialCamt.Entry entry) {
		return attributes(read(message("052", 8, CREATED).with(entry)));
	}

	private static Map<String, Object> attributes(ParseResult result) {
		assertEquals(List.of(), result.failedChecks());
		return new TreeMap<>(lines(result).get(0).bankAttributes());
	}

	private static String failed(ParseResult result) {
		return result.failedChecks().stream().map(CheckResult::name).collect(Collectors.joining(", "));
	}

	private static String balances(ParseResult result) {
		return result.snapshots().stream().map(balance -> balance.role() + " " + balance.snapshotDate() + " " + balance.totalValue()).collect(Collectors.joining(", "));
	}

	private static Period period(String from, String to, boolean stated) {
		return new Period(LocalDate.parse(from), LocalDate.parse(to), stated);
	}

	public void testReport() {
		ParseResult result = read(january());
		assertEquals("", failed(result));
		assertEquals("ISO20022:camt.052", result.documentType());
		assertEquals(DocumentKind.ACCOUNT_EXPORT, result.kind());
		assertEquals("Testbank", result.bank());
		assertEquals(new AccountRef.Iban(IBAN), result.account());
		assertEquals(period("2031-01-01", "2031-01-31", false), result.period());
		assertEquals("OPENING 2030-12-31 100.00, CLOSING 2031-01-31 1800.00", balances(result));
		assertEquals("The oldest first.", "2031-01-03 -800.00, 2031-01-28 2500.00", amounts(result));
		assertEquals(List.of(1, 2), lines(result).stream().map(ProposedPosting::sourceLine).toList());
		assertEquals("{bookingDate=2031-01-03, bookingText=FOLGELASTSCHRIFT, counterparty=Hausverwaltung Beispiel, counterpartyAccount=DE67900000172233445577, "
			+ "counterpartyBic=TESTDE11XXX, creditorId=DE98ZZZ09999999999, endToEndReference=E2E-1, mandateReference=M-17, purpose=Miete Januar\nWohnung 3 & Keller, "
			+ "valueDate=2031-01-03}", attributes(result).toString());
	}

	/** The versions and the two kinds of messages say the same, with the same keys of their lines. */
	public void testVersions() {
		ParseResult expected = read(january());
		for (int version : new int[] { 2, 8 }) {
			for (String type : List.of("052", "053")) {
				ParseResult result = read(new ArtificialCamt(type, version, CREATED, iban(IBAN), "Testbank", List.of(), 0, january().balances(), january().entries()));
				assertEquals(type.equals("053") ? DocumentKind.ACCOUNT_STATEMENT : DocumentKind.ACCOUNT_EXPORT, result.kind());
				assertEquals(expected.transactions(), result.transactions());
				assertEquals(expected.snapshots(), result.snapshots());
				assertEquals(expected.period(), result.period());
				assertEquals("", failed(result));
			}
		}
	}

	/** The schema lets the prefix, the version and the comments before the message to the bank. */
	public void testRecognized() {
		String xml = january().toXml();
		assertNotNull(read(xml.replace("<Document", "<!-- " + "x".repeat(20000) + " --><Document").getBytes(StandardCharsets.UTF_8)));
		assertNotNull(read(xml.replace("camt.052.001.08", "camt.052.001.13").getBytes(StandardCharsets.UTF_8)));
		assertNotNull(read(xml.replace("UTF-8", "UTF-16").getBytes(StandardCharsets.UTF_16)));
		assertNotNull(read(("\uFEFF" + xml).getBytes(StandardCharsets.UTF_8)));
		assertNull("A notification of single transactions, which are in a statement, too.",
			read(xml.replace("camt.052.001.08", "camt.054.001.08").getBytes(StandardCharsets.UTF_8)));
		assertNull(read("<Document/>".getBytes(StandardCharsets.UTF_8)));
		assertNull(read(new byte[0]));
	}

	/** What is announced or only for information moves nothing yet; lines without an amount in the sense of the bank neither. */
	public void testNotBooked() {
		ParseResult result = read(january().with(PAY, payment("-10.00", "2031-02-01", "KARTE", "Laden", "?").in("PDNG"), RENT,
			payment("-11.00", "2031-02-01", "KARTE", "Laden", "?").in("INFO"), payment("0.00", "2031-01-30", "ABSCHLUSS", null, "Rechnungsabschluss")));
		assertEquals("", failed(result));
		assertEquals("2031-01-03 -800.00, 2031-01-28 2500.00", amounts(result));
	}

	/** The sides of a payment that comes back stay the same, the direction turns. */
	public void testReturned() {
		Detail transfer = detail("-50.00", "Falk Falsch", null, "Rechnung 1").returned("Konto erloschen");
		Entry back = new Entry("50.00", "2031-01-07", "RUECKUEBERWEISUNG", transfer);
		assertEquals("Falk Falsch", attributes(back).get("counterparty"));
		assertEquals("Rechnung 1\nKonto erloschen", attributes(back).get("purpose"));

		// Nor is the own account always named.
		Detail unnamed = new Detail(null, null, null, null, null, new Party("E. Beispiel", null, null), new Party("Falk Falsch", null, null), "Rechnung 1", "").returned("?");
		assertEquals("Falk Falsch", attributes(new Entry("50.00", "2031-01-07", "RUECKUEBERWEISUNG", unnamed)).get("counterparty"));
	}

	/** The bank books a collection once; what it is made of is in the text. */
	public void testCollection() {
		for (int version : new int[] { 2, 8 }) {
			Map<String, Object> line = attributes(read(message("053", version, CREATED).with(new Entry("-150.00", "2031-01-07", "SAMMLER",
				detail("-1", "Anton Beispiel", "DE67900000172233445577", "Trikot").of("100.00"), detail("-1", "Berta Beispiel", null, "Ball").of("50.00")))));
			assertFalse(line.toString(), line.containsKey("counterparty") || line.containsKey("counterpartyAccount"));
			assertEquals("Anton Beispiel, Trikot, 100.00 EUR\nBerta Beispiel, Ball, 50.00 EUR", line.get("purpose"));
		}
		assertEquals("Anton Beispiel", attributes(new Entry("-150.00", "2031-01-07", "SAMMLER", detail("-1", "Anton Beispiel", null, "Trikot").of("100.00"),
			detail("-1", "Anton Beispiel", null, "Ball").of("50.00"))).get("counterparty"));
	}

	public void testOtherCurrency() {
		Map<String, Object> line = attributes(new Entry("-92.00", "2031-01-07", "KARTE", detail("-1", "Diner", null, "?").inCurrency("100.00", "USD", "1.0870")));
		assertEquals("[-100.00, USD, 1.0870]", List.of(line.get("originalAmount"), line.get("originalCurrency"), line.get("exchangeRate")).toString());
		assertNull("The rate of the other direction is none.",
			attributes(new Entry("-92.00", "2031-01-07", "KARTE", detail("-1", "Diner", null, "?").inCurrency("100.00", "USD", "0.92"))).get("exchangeRate"));

		assertEquals("amounts in EUR", failed(read(message("052", 8, CREATED).with(PAY.of("CHF")))));
	}

	/** Nothing is lost silently. */
	public void testIncomplete() {
		String xml = january().toXml();
		assertEquals("lines complete, opening balance + bookings = closing balance", failed(read(xml.replace(">800.00<", ">?<").getBytes(StandardCharsets.UTF_8))));
		assertEquals("lines complete, opening balance + bookings = closing balance",
			failed(read(xml.replace("<BookgDt><Dt>2031-01-03</Dt></BookgDt><ValDt><Dt>2031-01-03</Dt></ValDt>", "").getBytes(StandardCharsets.UTF_8))));
		assertEquals("opening balance + bookings = closing balance", failed(read(january().with(PAY))));
	}

	public void testBalances() {
		ArtificialCamt day = message("053", 8, "2031-01-28T20:00:00+01:00").with(PAY);
		String expected = "OPENING 2031-01-27 -100.00, CLOSING 2031-01-28 2400.00";
		assertEquals("The balance at the beginning of the day.", expected,
			balances(read(day.withBalance("OPBD", "2031-01-28", "-100.00").withBalance("CLBD", "2031-01-28", "2400.00"))));
		assertEquals("The balance at the end of the day before.", expected,
			balances(read(day.withBalance("PRCD", "2031-01-27", "-100.00").withBalance("CLBD", "2031-01-28", "2400.00"))));
		assertEquals("What is available is something else.", expected, balances(read(day.withBalance("CLAV", "2031-01-28", "9000")
			.withBalance("PRCD", "2031-01-28", "-100.00").withBalance("ITBD", "2031-01-28", "2400.00").withBalance("FWAV", "2031-01-29", "8000"))));

		ParseResult none = read(day);
		assertEquals("", failed(none));
		assertEquals("", balances(none));
		assertEquals(period("2031-01-28", "2031-01-28", false), none.period());
	}

	public void testPeriod() {
		ArtificialCamt message = message("052", 8, CREATED).with(PAY);
		assertEquals(period("2031-01-01", "2031-01-31", true), read(message.withPeriod("2031-01-01T00:00:00+01:00", "2031-01-31T23:59:59+01:00")).period());
		assertEquals("Midnight is the end of the day before.", period("2031-01-01", "2031-01-31", true),
			read(message.withPeriod("2031-01-01T00:00:00", "2031-02-01T00:00:00")).period());
		assertEquals("Not further than it was made.", period("2031-01-01", "2031-02-01", true),
			read(message.withPeriod("2031-01-01T00:00:00", "2031-02-28T23:59:59")).period());
		assertEquals("Nothing was booked.", period("2031-01-01", "2031-01-31", true),
			read(message.with().withPeriod("2031-01-01T00:00:00", "2031-01-31T23:59:59")).period());
	}

	/** The days are those of the bank, wherever the server is. */
	public void testTimeZoneOfServer() {
		TimeZone before = TimeZone.getDefault();
		try {
			for (String zone : List.of("UTC", "Europe/Berlin", "Asia/Tokyo", "America/New_York")) {
				TimeZone.setDefault(TimeZone.getTimeZone(zone));
				ParseResult result = read(message("052", 8, "2031-01-31T23:45:00+01:00").with(PAY).withPeriod("2031-01-01T00:00:00+01:00", "2031-01-31T23:59:59+01:00"));
				assertEquals(zone, period("2031-01-01", "2031-01-31", true), result.period());
				assertEquals(zone, LocalDateTime.of(2031, 1, 31, 23, 45), result.fields().get("exportedAt"));
			}
		} finally {
			TimeZone.setDefault(before);
		}
	}

	/** The statements of the days of a month, in whatever order. */
	public void testSeveral() {
		ArtificialCamt first = message("053", 8, "2031-01-03T20:00:00").withBalance("OPBD", "2031-01-03", "100.00").withBalance("CLBD", "2031-01-03", "-700.00").with(RENT);
		ArtificialCamt second = message("053", 8, "2031-01-28T20:00:00").withBalance("OPBD", "2031-01-28", "-700.00").withBalance("CLBD", "2031-01-28", "1800.00").with(PAY);
		ParseResult result = read(zip(second, first));
		assertEquals("", failed(result));
		assertEquals("OPENING 2031-01-02 100.00, CLOSING 2031-01-28 1800.00", balances(result));
		assertEquals("2031-01-03 -800.00, 2031-01-28 2500.00", amounts(result));
		assertEquals("The same file twice says nothing new.", result, read(zip(second, first, second)));

		ArtificialCamt third = message("053", 8, "2031-01-30T20:00:00").withBalance("OPBD", "2031-01-30", "1750.00").withBalance("CLBD", "2031-01-30", "1740.00")
			.with(payment("-10.00", "2031-01-30", "KARTE", "Laden", "?"));
		assertEquals("A day is missing.", "opening balance + bookings = closing balance", failed(read(zip(first, second, third))));

		ArtificialCamt other = second.withAccount(iban("DE67900000172233445577"));
		assertTrue(failed(read(zip(first, other))).startsWith("one account"));
	}

	/** A day with many lines in several messages, which go on with an interim balance. */
	public void testPages() {
		Entry first = payment("-10.00", "2031-01-03", "KARTE", "Laden", "1");
		Entry second = payment("-20.00", "2031-01-03", "KARTE", "Laden", "2");
		Entry third = payment("-30.00", "2031-01-03", "KARTE", "Laden", "3");
		for (int version : new int[] { 2, 8 }) {
			ArtificialCamt message = message("053", version, "2031-01-03T20:00:00");
			ParseResult result = read(zip(
				message.withPage(3).withBalance("ITBD", "2031-01-03", "70.00").withBalance("CLBD", "2031-01-03", "40.00").with(third),
				message.withPage(1).withBalance("PRCD", "2031-01-02", "100.00").withBalance("ITBD", "2031-01-03", "90.00").with(first),
				message.withPage(2).withBalance("ITBD", "2031-01-03", "90.00").withBalance("ITBD", "2031-01-03", "70.00").with(second)));
			assertEquals("", failed(result));
			assertEquals("OPENING 2031-01-02 100.00, CLOSING 2031-01-03 40.00", balances(result));
			assertEquals("2031-01-03 -10.00, 2031-01-03 -20.00, 2031-01-03 -30.00", amounts(result));
		}
	}

	/** Without balances nothing tells whether a line that is in two messages is one payment. */
	public void testRepeated() {
		ArtificialCamt message = message("052", 8, CREATED);
		assertEquals("", failed(read(zip(message.with(PAY), message.with(RENT)))));
		assertEquals("no line in two messages", failed(read(zip(message.with(PAY, RENT), message.with(RENT)))));

		ParseResult same = read(message.with(RENT, RENT));
		assertEquals("Paid twice.", 2, lines(same).stream().map(ProposedPosting::sourceLineHash).distinct().count());
		assertEquals("", failed(same));
	}

	public void testAccount() {
		assertEquals(new AccountRef.Iban(IBAN), read(january().withAccount("<Othr><Id>" + IBAN + "</Id></Othr>")).account());
		ParseResult number = read(january().withAccount("<Othr><Id>2233445566</Id></Othr>").withBank(null));
		assertEquals(new AccountRef.DocumentAccount(), number.account());
		assertNull(number.bank());
		assertEquals("", failed(number));
		assertEquals("IBAN check digits", failed(read(january().withAccount(iban("DE74900000172233445566")))));
	}

	/** Files that are no such ones cost nothing, and damaged ones say so. */
	public void testHostile() throws Exception {
		assertEquals("messages readable", failed(read(january().toXml().replace("</Rpt>", "").getBytes(StandardCharsets.UTF_8))));
		String type = "<!DOCTYPE Document [<!ENTITY a \"1\">]>";
		ParseResult withType = read(january().toXml().replace("<Document", type + "<Document").getBytes(StandardCharsets.UTF_8));
		assertTrue(withType == null || failed(withType).equals("messages readable"));

		byte[] zip = zip(january(), january());
		assertEquals("messages readable", failed(read(Arrays.copyOf(zip, zip.length * 2 / 3))));

		assertNull("An office file.", read(archive("[Content_Types].xml", "<Types/>", "1.xml", january().toXml())));
		assertNull(read(archive("readme.txt", "Hello", "1.xml", january().toXml())));
		assertEquals("messages readable", failed(read(archive("1.xml", january().toXml(), "readme.txt", "Hello"))));
		assertEquals("messages readable", failed(read(archive("1.xml", january().toXml(), "2.xml", " ".repeat(CamtFile.MAX_SIZE)))));
		assertEquals("", failed(read(archive("a/1.xml", january().toXml(), "__MACOSX/a/._1.xml", "\0\0"))));

		String[] many = new String[2 * CamtFile.MAX_FILES + 2];
		for (int n = 0; n < many.length; n += 2) {
			many[n] = n + ".xml";
			many[n + 1] = "<Document xmlns='urn:iso:std:iso:20022:tech:xsd:camt.052.001.08'/>";
		}
		assertEquals("messages readable", failed(read(archive(many))));
	}

	private static byte[] archive(String... namesAndContents) throws Exception {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(result)) {
			for (int n = 0; n < namesAndContents.length; n += 2) {
				zip.putNextEntry(new ZipEntry(namesAndContents[n]));
				zip.write(namesAndContents[n + 1].getBytes(StandardCharsets.UTF_8));
			}
		}
		return result.toByteArray();
	}

}
