/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import static de.haumacher.scriniarius.bank.parser.ParserTests.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import junit.framework.Test;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.Logger.LogEntry;
import com.top_logic.basic.io.binary.AbstractBinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.tools.CollectingLogListener;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.DocumentTitle;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.Period;

/**
 * Test of {@link BankDocuments}: which documents are recognized, what is said about each as a whole, and
 * that no file does any harm.
 */
@SuppressWarnings("javadoc")
public class TestBankDocuments extends BasicTestCase {

	private static final AccountRef DEPOT = new AccountRef.Depot("1234567890");

	private static ParseResult read(byte[] content) {
		// Neither the name nor the content type tells anything.
		return FormMapping.kept(BankDocuments.read(BinaryDataFactory.createBinaryData(content, "application/octet-stream", "file")));
	}

	/** The artificial documents name no bank; this one is printed by the bank the parsers are for. */
	private static byte[] ofBank(byte[] pdf) throws IOException {
		try (PDDocument document = Loader.loadPDF(pdf)) {
			try (PDPageContentStream out =
				new PDPageContentStream(document, document.getPage(0), AppendMode.APPEND, true, true)) {
				out.beginText();
				out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 5);
				out.newLineAtOffset(200, 8);
				out.showText("ING-DiBa AG");
				out.endText();
			}
			return bytes(document);
		}
	}

	private static byte[] bytes(PDDocument document) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		document.save(result);
		return result.toByteArray();
	}

	private static ParseResult assertRead(String type, DocumentKind kind, AccountRef account, String subject, LocalDate date,
			Period period, String german, String english, byte[] content) {
		ParseResult result = read(content);
		assertNotNull(type, result);
		assertEquals(type, result.documentType());
		assertEquals(type, List.of(), result.failedChecks());
		assertEquals(type, kind, result.kind());
		assertEquals(type.substring(0, type.indexOf(':')), result.bank());
		assertEquals(type, account, result.account());
		assertEquals(type, subject, result.subject());
		assertEquals(type, date, result.date());
		assertEquals(type, period, result.period());
		assertEquals(german, DocumentTitle.text(result, Locale.GERMAN));
		assertEquals(english, DocumentTitle.text(result, Locale.ENGLISH));
		return result;
	}

	private static ArtificialStatementLayout statement() {
		return new ArtificialStatementLayout().accountLine("Extra-Konto Nummer 2233445566").date("02.02.2031")
			.balances("1.000,00 Euro", "1.012,50 Euro").tableBalance("1.012,50").bookingDates()
			.page("1 von 1", new ArtificialStatementLayout.Line("14.01.2031", "14.01.2031", List.of("Gutschrift", "Erika Mustermann"),
				List.of("Sparrate"), "12,50"));
	}

	public void testStatementOfAccount() throws IOException {
		AccountRef account = read(ofBank(statement().toPdf())).account();
		assertEquals("The bank code of the footer and the number.",
			new AccountRef.Iban(ValueParsers.germanIban(ArtificialBankStatement.BANK_CODE, "2233445566")), account);

		ParseResult result = assertRead("ING:Kontoauszug", DocumentKind.ACCOUNT_STATEMENT, account, null,
			LocalDate.of(2031, 1, 31), new Period(LocalDate.of(2031, 1, 1), LocalDate.of(2031, 1, 31), true),
			"Kontoauszug Januar 2031", "Account statement January 2031",
			ofBank(statement().period("Zeitraum: 01.01.2031 bis 31.01.2031").toPdf()));
		assertNumber("1000", result.openingBalance().totalValue());
		assertEquals(LocalDate.of(2030, 12, 31), result.openingBalance().snapshotDate());
		assertNumber("1012.5", result.closingBalance().totalValue());
		assertEquals(LocalDate.of(2031, 1, 31), result.closingBalance().snapshotDate());

		// No period: the statement covers the days from the old balance, of the last banking day, to the new one.
		assertRead("ING:Kontoauszug", DocumentKind.ACCOUNT_STATEMENT, account, null, LocalDate.of(2031, 1, 31),
			new Period(LocalDate.of(2030, 12, 31), LocalDate.of(2031, 1, 31), false), "Kontoauszug Januar 2031",
			"Account statement January 2031",
			ofBank(statement().balances("vom 30.12.2030 1.000,00 Euro", "vom 31.01.2031 1.012,50 Euro").toPdf()));

		// Not even a date of the old balance: nobody knows where it begins.
		result = assertRead("ING:Kontoauszug", DocumentKind.ACCOUNT_STATEMENT, account, null, LocalDate.of(2031, 3, 31),
			new Period(null, LocalDate.of(2031, 3, 31), false), "Kontoauszug 31.03.2031", "Account statement Mar 31, 2031",
			ofBank(ArtificialBankStatement.FIRST.toPdf()));
		assertNumber("1000", result.openingBalance().totalValue());
		assertNumber("2165.71", result.closingBalance().totalValue());
	}

	/** The name of the bank may be an image: a product of the bank or its codes tell it as well. Another bank is not taken for it. */
	public void testBankWithoutName() throws IOException {
		assertEquals("ING:Kontoauszug", read(statement().toPdf()).documentType());
		assertEquals("ING:Jahresdepotauszug", read(ArtificialDepotStatement.ONE_PAGE.toPdf()).documentType());
		assertEquals("ING:Wertpapierabrechnung", read(ArtificialBuySettlement.SINGLE_ORDER.toPdf()).documentType());

		ArtificialStatementLayout other = statement().accountLine("Girokonto Nummer 2233445566");
		assertNull(read(other.toPdf()));
		assertEquals("ING:Kontoauszug", read(ofBank(other.toPdf())).documentType());
	}

	public void testExports() {
		ParseResult result = assertRead("ING:Umsatzanzeige", DocumentKind.ACCOUNT_EXPORT,
			new AccountRef.Iban(ArtificialAccountCsv.IBAN), null, LocalDate.of(2031, 12, 18),
			new Period(LocalDate.of(2031, 3, 23), LocalDate.of(2031, 12, 18), true), "Kontoumsätze März–Dezember 2031",
			"Account transactions March–December 2031", ArtificialIbanAccountCsv.EXPORT.toBytes());
		assertNull(result.openingBalance());
		assertNumber("-849.62", result.closingBalance().totalValue());

		// The year is not over yet.
		ParseResult early = read(ArtificialIbanAccountCsv.EXPORT.withPeriod("23.03.2031 - 31.12.2031").toBytes());
		assertEquals(new Period(LocalDate.of(2031, 3, 23), LocalDate.of(2031, 12, 18), true), early.period());

		assertEquals("ING:Umsatzanzeige", read(ArtificialAccountCsv.EXPORT.toBytes()).documentType());

		result = assertRead("PayPal:Aktivitaeten", DocumentKind.ACCOUNT_EXPORT, new AccountRef.DocumentAccount(), null,
			LocalDate.of(2032, 5, 9), new Period(LocalDate.of(2032, 5, 3), LocalDate.of(2032, 5, 9), false),
			"Kontoumsätze Mai 2032", "Account transactions May 2032", ArtificialPayPalCsv.EXPORT.toBytes());
		assertNull(result.openingBalance());
		assertNull(result.closingBalance());

		assertRead("PayPal:Aktivitaeten", DocumentKind.ACCOUNT_EXPORT, new AccountRef.DocumentAccount(), null, null, null,
			"Kontoumsätze", "Account transactions", new ArtificialPayPalCsv(List.of()).toBytes());
	}

	public void testDepot() throws IOException {
		assertRead("ING:Jahresdepotauszug", DocumentKind.DEPOT_STATEMENT, new AccountRef.Depot(ArtificialDepotStatement.ONE_PAGE.depot()),
			null, LocalDate.of(2032, 12, 31), null, "Depotauszug 31.12.2032", "Securities account statement Dec 31, 2032",
			ofBank(ArtificialDepotStatement.ONE_PAGE.toPdf()));
		assertRead("ING:Jahresdepotauszug", DocumentKind.DEPOT_STATEMENT, new AccountRef.Depot(ArtificialDepotStatement.TWO_PAGES.depot()),
			null, LocalDate.of(2031, 12, 31), null, "Depotauszug 31.12.2031", "Securities account statement Dec 31, 2031",
			ofBank(ArtificialDepotStatement.TWO_PAGES.toPdf()));
		assertRead("ING:Bestandsdetails", DocumentKind.HOLDING, DEPOT, "Artificial Europe Test ETF A", LocalDate.of(2031, 2, 3),
			null, "Bestandsdetails Artificial Europe Test ETF A", "Holding Artificial Europe Test ETF A",
			ofBank(ArtificialHoldings.SINGLE.toPdf()));
		ParseResult valuation = read(ArtificialDepotLetters.valuation("1.250,00", ArtificialDepotLetters.WITH_COST,
			ArtificialDepotLetters.WITHOUT_COST));
		assertEquals(DocumentKind.DEPOT_VALUATION, valuation.kind());
		assertEquals(valuation.snapshots().get(0).snapshotDate(), valuation.date());
		assertNull(valuation.closingBalance());
	}

	public void testLetters() throws IOException {
		LocalDate day = LocalDate.of(2031, 3, 5);
		assertRead("ING:Bestandsveraenderung", DocumentKind.HOLDING_CHANGE, DEPOT, "Artificial Tech Fund Inhaber-Anteile", day,
			null, "Bestandsveränderung Artificial Tech Fund Inhaber-Anteile",
			"Change of holdings Artificial Tech Fund Inhaber-Anteile",
			ofBank(ArtificialDepotLetters.transferIn("0001112223", "Stück 10", "03.03.2031")));
		ParseResult order = read(ofBank(ArtificialDepotLetters.orderLetter("Ihre Order vom 16.02.2031 wurde gelöscht.")));
		assertEquals(DocumentKind.ORDER_CANCELLATION, order.kind());
		assertEquals(day, order.date());
		ParseResult costs = read(ofBank(ArtificialDepotLetters.costReport("30,00 EUR")));
		assertEquals(DocumentKind.COST_REPORT, costs.kind());
		assertEquals(day, costs.date());
		assertEquals(new Period(LocalDate.of(2030, 1, 1), LocalDate.of(2030, 12, 31), true), costs.period());
		assertEquals("Kosteninformation 2030", DocumentTitle.text(costs, Locale.GERMAN));
		assertEquals("Cost report 2030", DocumentTitle.text(costs, Locale.ENGLISH));
	}

	public void testSettlements() throws IOException {
		ArtificialBuySettlement purchase = ArtificialBuySettlement.SINGLE_ORDER;
		ParseResult result = read(ofBank(purchase.toPdf()));
		assertEquals(DocumentKind.PURCHASE, result.kind());
		assertEquals(LocalDate.of(2032, 11, 12), result.date());
		assertEquals("Wertpapierkauf " + result.subject(), DocumentTitle.text(result, Locale.GERMAN));
		assertEquals("Securities purchase " + result.subject(), DocumentTitle.text(result, Locale.ENGLISH));
		assertNull(result.period());

		assertEquals(DocumentKind.SALE, read(ofBank(TestIncomeSettlementParser.sale().toPdf())).kind());

		result = read(ofBank(TestIncomeSettlementParser.dividend().toPdf()));
		assertEquals("ING:Ertragsabrechnung", result.documentType());
		assertEquals(DocumentKind.DIVIDEND, result.kind());
		assertEquals("Dividende " + result.subject(), DocumentTitle.text(result, Locale.GERMAN));
	}

	/** The title is in every language of the application, for whoever reads it. */
	public void testTitleInAllLanguages() {
		ParseResult result = read(ArtificialIbanAccountCsv.EXPORT.toBytes());
		assertEquals("Kontoumsätze März–Dezember 2031",
			com.top_logic.util.Resources.getInstance(Locale.GERMAN).getString(result.title()));
		assertEquals("Account transactions March–December 2031",
			com.top_logic.util.Resources.getInstance(Locale.ENGLISH).getString(result.title()));
	}

	private static String title(Period period) {
		return DocumentTitle.text(new ParseResult("TEST:Manual", "sha256:test", DocumentKind.ACCOUNT_STATEMENT, "Test", DEPOT,
			null, period.to(), period, Map.of(), List.of(), List.of(), List.of()), Locale.GERMAN);
	}

	public void testPeriodOfTitle() {
		LocalDate newYear = LocalDate.of(2031, 1, 1);
		assertEquals("Kontoauszug 2031", title(new Period(newYear, LocalDate.of(2031, 12, 31), true)));
		assertEquals("Kontoauszug 2030–2031", title(new Period(newYear.minusYears(1), LocalDate.of(2031, 12, 31), true)));
		assertEquals("Kontoauszug Januar–März 2031", title(new Period(newYear, LocalDate.of(2031, 3, 31), true)));
		assertEquals("Kontoauszug Dezember 2030 – Januar 2031",
			title(new Period(newYear.minusDays(1), LocalDate.of(2031, 1, 31), true)));
		// Follows from the balance of the last banking day.
		assertEquals("Kontoauszug 2031", title(new Period(newYear.minusDays(2), LocalDate.of(2031, 12, 31), false)));
		assertEquals("Kontoauszug März–April 2031",
			title(new Period(LocalDate.of(2031, 3, 20), LocalDate.of(2031, 4, 30), false)));
		assertEquals("Kontoauszug Dezember 2030", title(new Period(newYear.minusDays(3), newYear.minusDays(1), false)));
	}

	/** Failed checks do not make a statement something else; it only must not be booked. */
	public void testFailedCheck() throws IOException {
		ParseResult result = read(ofBank(ArtificialBankStatement.WRONG_BALANCE.toPdf()));
		assertEquals(DocumentKind.ACCOUNT_STATEMENT, result.kind());
		assertFalse(result.allChecksPassed());
	}

	public void testNothingFits() throws IOException {
		assertNull("A statement of another bank.", read(statement().accountLine("Girokonto Nummer 2233445566").toPdf()));
		assertNull("A letter of the bank.",
			read(new ArtificialPdf().text(60, 100, "ING-DiBa AG").words(60, 120, "Neue Bedingungen für Ihr Konto").toPdf()));
		assertNull("Looks like a statement, but has no table.",
			read(new ArtificialPdf().text(60, 100, "ING-DiBa AG").text(60, 120, "Alter Saldo").text(60, 140, "Neuer Saldo").toPdf()));
		assertNull(read("Datum;Text;Betrag\n01.02.2031;Miete;-500,00\n".getBytes(StandardCharsets.UTF_8)));
		assertNull(read(new byte[0]));
		assertNull(read(new byte[] { (byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 13 }));
	}

	public void testDamagedFiles() throws IOException {
		byte[] statement = ofBank(ArtificialBankStatement.FIRST.toPdf());
		assertNotNull(read(statement));
		assertNull(read("%PDF-1.7\nnothing else".getBytes(StandardCharsets.US_ASCII)));
		for (int length = 100; length < statement.length; length += statement.length / 20) {
			ParseResult result = read(Arrays.copyOf(statement, length));
			assertTrue("Cut off at " + length, result == null || result.kind() == DocumentKind.ACCOUNT_STATEMENT);
		}

		try (PDDocument document = Loader.loadPDF(statement)) {
			document.protect(new StandardProtectionPolicy("owner", "user", new AccessPermission()));
			assertNull("Asks for a password.", read(bytes(document)));
		}
		// A file without a password for reading is read, whatever it forbids.
		try (PDDocument document = Loader.loadPDF(statement)) {
			AccessPermission permission = new AccessPermission();
			permission.setCanPrint(false);
			document.protect(new StandardProtectionPolicy("owner", "", permission));
			assertNotNull(read(bytes(document)));
		}
	}

	public void testLargeFiles() throws IOException {
		try (PDDocument document = Loader.loadPDF(ofBank(ArtificialBankStatement.FIRST.toPdf()))) {
			while (document.getNumberOfPages() < PdfPages.MAX_PAGES) {
				document.addPage(new PDPage());
			}
			assertNotNull(read(bytes(document)));
			document.addPage(new PDPage());
			assertNull("Too many pages.", read(bytes(document)));
		}

		// Some kilobytes that unpack to 256 megabytes.
		try (PDDocument document = Loader.loadPDF(ofBank(ArtificialBankStatement.FIRST.toPdf()))) {
			PDStream content = new PDStream(document);
			try (OutputStream out = content.createOutputStream(COSName.FLATE_DECODE)) {
				byte[] blanks = new byte[1024 * 1024];
				Arrays.fill(blanks, (byte) ' ');
				for (int n = 0; n < 256; n++) {
					out.write(blanks);
				}
			}
			document.getPage(0).setContents(content);
			byte[] bomb = bytes(document);
			assertTrue(bomb.length < 1024 * 1024);
			assertNull(read(bomb));
		}
	}

	/** A file whose size nobody knows before it is read. */
	private static ParseResult readEndless(String start) {
		return BankDocuments.read(new AbstractBinaryData() {
			@Override
			public InputStream getStream() {
				InputStream head = new ByteArrayInputStream(start.getBytes(StandardCharsets.US_ASCII));
				return new InputStream() {
					@Override
					public int read() throws IOException {
						int result = head.read();
						return result < 0 ? 'x' : result;
					}
				};
			}

			@Override
			public long getSize() {
				return -1;
			}

			@Override
			public String getName() {
				return "endless";
			}

			@Override
			public String getContentType() {
				return "text/csv";
			}
		});
	}

	public void testTooManyBytes() {
		assertNull(readEndless("%PDF-1.7\n"));
		assertNull(readEndless("Umsatzanzeige"));

		byte[] export = ArtificialIbanAccountCsv.EXPORT.toBytes();
		byte[] large = Arrays.copyOf(export, BankDocuments.MAX_TEXT_SIZE);
		Arrays.fill(large, export.length, large.length, (byte) '\n');
		assertNotNull(read(large));
		assertNull(read(Arrays.copyOf(large, large.length + 1)));
	}

	public void testBrokenFile() {
		assertNull(BankDocuments.read(new AbstractBinaryData() {
			@Override
			public InputStream getStream() throws IOException {
				throw new IOException("Gone.");
			}

			@Override
			public long getSize() {
				return 100;
			}

			@Override
			public String getName() {
				return null;
			}

			@Override
			public String getContentType() {
				return null;
			}
		}));
	}

	private static ParseResult readWith(Map<String, String> scripts) {
		Map<String, DocumentSignature> signatures = new TreeMap<>();
		scripts.keySet().forEach(type -> signatures.put(type, DocumentSignature.parse("text\nHello")));
		return BankDocuments.read(
			BinaryDataFactory.createBinaryData("hello world".getBytes(StandardCharsets.UTF_8), "text/plain", "hello.txt"),
			scripts::get, signatures);
	}

	public void testSeveralScripts() {
		String good = "doc -> {" + HEAD + "\"fields\": {\"x\": 1}, \"checks\": []}";
		assertEquals("A:Good", readWith(Map.of("A:Good", good)).documentType());
		assertNull("Nobody knows which one is right.", readWith(Map.of("A:Good", good, "B:Good", good)));
		// A script that is broken or does not fit does not keep the other one from reading.
		assertEquals("A:Good", readWith(Map.of("A:Good", good, "B:Other", "doc -> bankRequire(null, 'the title')", "C:Broken",
			"doc -> {", "D:Malformed", "doc -> 'done'")).documentType());
	}

	/** The log says which file no parser fits and why, nothing of its content, and nothing if another parser reads it. */
	public void testLogOfMisfits() {
		String good = "doc -> {" + HEAD + "\"fields\": {\"x\": 1}, \"checks\": []}";
		String other = "doc -> bankRequire(null, 'the title')";
		CollectingLogListener log = new CollectingLogListener(Set.of(Level.INFO), true);
		try {
			assertNotNull(readWith(Map.of("A:Other", other, "B:Good", good)));
			assertEquals(List.of(), misfits(log));

			assertNull(readWith(Map.of("A:Other", other, "B:Number", "doc -> 'hello world'.bankDecimal()")));
			assertEquals(List.of("No parser fits a file, though it looks like a document of a bank. "
				+ "A:Other: Not found: the title; B:Number: Decimal number expected"), misfits(log));
		} finally {
			log.deactivate();
		}
	}

	private static List<String> misfits(CollectingLogListener log) {
		return log.getLogEntries().stream().filter(entry -> entry.getCaller() == BankDocuments.class).map(LogEntry::getMessage).toList();
	}

	public void testSignatures() throws IOException {
		assertEquals(14, ParserScripts.documentTypes().size());
		for (String type : ParserScripts.documentTypes()) {
			assertNotNull(type, ParserScripts.INSTANCE.signature(type));
		}

		DocumentSignature signature = DocumentSignature.parse("# Comment\npdf\n\nAlter Saldo | Saldo alt\nBank\n");
		String text = DocumentSignature.normalize("SALDO\n alt:\u00a0 5,00 ba nk");
		assertTrue(signature.matches(true, text));
		assertFalse(signature.matches(false, text));
		assertFalse(signature.matches(true, "saldoalt"));
		for (String wrong : new String[] { "", "pdf", "Bank", "doc\nBank", "pdf\nBank |  | Other" }) {
			try {
				fail(wrong + ": " + DocumentSignature.parse(wrong));
			} catch (IllegalArgumentException ex) {
				// Expected.
			}
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestBankDocuments.class);
	}
}
