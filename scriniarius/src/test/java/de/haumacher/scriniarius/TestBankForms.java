/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting.Security;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/** What a document of a bank says is stored at it as a form, and the bookings are made from this form. */
public class TestBankForms extends BasicTestCase {

	private static final Line SALARY = line("05.01.", "Example Works Ltd.", "Salary January", "2000");

	private static final Line RENT = line("20.01.", "Erika Beispiel", "Rent January", "-700");

	private static final String LINES = """
		2031-01-05 Example Works Ltd. Salary January 2000.00
		2031-01-20 Erika Beispiel Rent January -700.00""";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _current;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("bank-test-anna");
		_ben = account("bank-test-ben");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Current account"));
		_current = (TLObject) change(_anna, "scriniariusAddAccount(all(`scriniarius:Dossier`).singleElement())");
	}

	/** A document whose file says nothing to a parser: what is booked can only come from the form. */
	private TLObject unreadable(Object result) {
		TLObject document = document(_area, BinaryDataFactory.createBinaryData(new byte[] { 1 }, "application/octet-stream", "lines.dat"));
		assertNull(eval(_anna, "d -> scriniariusReadBankDocument($d)", document));
		change(_anna, "d -> r -> scriniariusImportBankDocument($d, $r)", document, result);
		return document;
	}

	private Object january() {
		return eval(root(), "d -> scriniariusReadBankDocument($d)", document(_area, statement("01.01.", "31.01.", "1000", SALARY, RENT)));
	}

	private void iban(String iban) {
		change(_anna, "a -> iban -> $a.set(`scriniarius:Account#iban`, $iban)", _current, iban);
	}

	/** The lines of the statement as the person sees them: day, counterparty, purpose, amount. */
	private static String stated(Person person, TLObject document) {
		List<String> result = new ArrayList<>();
		for (Object row : (List<?>) english(person, """
			d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).map(l -> [dateFormat("yyyy-MM-dd").format($l.get(`scriniarius:DocumentLine#date`)),
			  $l.get(`scriniarius:DocumentLine#counterparty`), $l.get(`scriniarius:DocumentLine#purpose`), numberFormat("0.00").format($l.get(`scriniarius:DocumentLine#amount`))])""", document)) {
			result.add(String.join(" ", ((List<?>) row).stream().map(String::valueOf).toList()));
		}
		return String.join("\n", result);
	}

	/** The payees of the payments the lines of the document are booked in, <code>null</code> for a line that is not booked. */
	private static Object payees(Person person, TLObject document) {
		return eval(person, """
			d -> { payments = scriniariusLinePayments($d);
			  $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).map(l -> $payments[$l].get(`scriniarius:Payment#payee`)).toList(); }""", document);
	}

	// Statements

	/** The lines are there before there is an account for them, and the account books them without the file. */
	public void testAccountBooksTheLinesWithoutTheFile() {
		TLObject document = unreadable(january());
		assertTrue(state(document), state(document).startsWith("noAccount"));
		assertEquals(LINES, stated(_anna, document));
		assertEquals(0, count("Payment"));

		iban(IBAN);
		assertEquals("booked", state(document));
		assertEquals("""
			2030-12-31 Opening balance 1000.00 = 1000.00
			2031-01-05 Example Works Ltd. 2000.00 = 3000.00
			2031-01-20 Erika Beispiel -700.00 = 2300.00""", lines(_current));
		assertEquals(List.of("Example Works Ltd.", "Erika Beispiel"), payees(_anna, document));
		assertEquals(LINES, stated(_anna, document));

		// The account goes and comes back.
		iban(null);
		iban(IBAN);
		assertEquals(2, count("Payment"));
	}

	/** A statement whose numbers contradict each other shows what was read, and books nothing. */
	public void testFailedStatementShowsItsLines() {
		iban(IBAN);
		TLObject document = add(_anna, _area, pdf("2233445566", "01.01.", "31.01.", "1000", "2301", SALARY, RENT));
		assertTrue(state(document), state(document).startsWith("failed"));
		assertEquals(LINES, stated(_anna, document));
		assertEquals(0, count("Payment"));
	}

	/** Two documents state one payment: each has its line, and what one says is left when the other one goes. */
	public void testSameLineInTwoDocuments() {
		iban(IBAN);
		TLObject statement = add(_anna, _area, statement("01.01.", "31.01.", "1000", SALARY, RENT));
		TLObject export = add(_anna, _area, export("15.02.", "01.01.", "31.01.", "2300", SALARY, RENT));
		assertEquals(4, count("StatementLine"));
		assertEquals(2, count("Payment"));
		assertEquals(payees(_anna, statement), payees(_anna, export));
		assertEquals("Erika Beispiel", eval(root(), "p -> $p.get(`scriniarius:Payment#postings`)[0].get(`scriniarius:Posting#counterparty`)", payment("Erika Beispiel")));

		change(_anna, "d -> $d.delete()", statement);
		assertEquals(2, count("Payment"));
		assertEquals(2, count("StatementLine"));
		assertEquals("2031-01-20 ERIKA BEISPIEL RENT JANUARY -700.00", stated(_anna, export).split("\n")[1]);
		assertEquals(List.of("EXAMPLE WORKS LTD.", "ERIKA BEISPIEL"), eval(root(),
			"d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).map(l -> scriniariusLinePayments($d)[$l].get(`scriniarius:Payment#postings`)[0].get(`scriniarius:Posting#counterparty`)).toList()",
			export));
	}

	/** A line that fits two payments entered by hand waits for a person, with all it says, and is booked from the form either way. */
	public void testUndecidedLine() {
		for (boolean isSame : new boolean[] { true, false }) {
			iban(null);
			change(root(), "all(`scriniarius:Document`).foreach(d -> $d.delete())");
			change(root(), "all(`scriniarius:Payment`).foreach(p -> $p.delete())");
			iban(IBAN);
			TLObject second = null;
			for (String day : List.of("2031-01-19", "2031-01-21")) {
				second = (TLObject) change(_anna, """
					from -> day -> scriniariusAddPayment(from: $from, to: null, amount: 700, date: dateFormat("yyyy-MM-dd").parse($day), payee: $day, purpose: 'Flat')""", _current, day);
			}
			TLObject document = unreadable(january());
			assertEquals("undecided", state(document));
			assertEquals(LINES, stated(_anna, document));
			TLObject line = (TLObject) eval(_anna, "all(`scriniarius:StatementLine`).filter(l -> $l.get(`scriniarius:StatementLine#undecided`)).singleElement()");
			if (isSame) {
				change(_anna, "l -> p -> scriniariusSameBooking($l, $p.get(`scriniarius:Payment#postings`)[0])", line, second);
			} else {
				change(_anna, "l -> scriniariusOtherBooking($l)", line);
			}
			assertEquals("booked", state(document));
			assertEquals(isSame ? 3 : 4, count("Payment"));
			assertEquals(List.of("Example Works Ltd.", isSame ? "2031-01-21" : "Erika Beispiel"), payees(_anna, document));
			assertEquals("The line stays what it was.", LINES, stated(_anna, document));
		}
	}

	/** Who has no access to the area sees neither lines nor payments. */
	public void testNoLinesWithoutAccess() {
		iban(IBAN);
		add(_anna, _area, statement("01.01.", "31.01.", "1000", SALARY, RENT));
		TLObject document = (TLObject) eval(root(), "all(`scriniarius:Document`).singleElement()");
		add(_anna, _area, PortfolioSamples.purchase(PortfolioSamples.ETF, "3", "100", "01.03.2031", "03.03.2031", "4.90"));
		for (String type : List.of("DocumentLine", "SettledUnits", "SettlementCharge")) {
			assertTrue(type, ((Number) eval(_anna, "all(`scriniarius:" + type + "`).size()")).intValue() > 0);
			assertEquals(type, 0.0, eval(_ben, "all(`scriniarius:" + type + "`).size()"));
		}
		assertEquals(Map.of(), eval(_ben, "d -> scriniariusLinePayments($d)", document));
		assertEquals(2, map(eval(_anna, "d -> scriniariusLinePayments($d)", document)).size());
	}

	// Settlements

	private static ParseResult purchase(String net) {
		ProposedPosting units = new ProposedPosting(new AccountRef.DepotPosition(PortfolioSamples.NUMBER, PortfolioSamples.ETF.isin(), null, "World ETF"), new BigDecimal("3"),
			new BigDecimal("300.00"), null);
		ProposedPosting fee = new ProposedPosting(new AccountRef.Category("fee", "Provision"), new BigDecimal("4.90"), new BigDecimal("4.90"), null);
		ProposedPosting money = new ProposedPosting(new AccountRef.Iban(IBAN), new BigDecimal(net), new BigDecimal(net), null);
		LocalDate day = LocalDate.of(2031, 3, 1);
		return new ParseResult("TEST:Purchase", "sha256:test", DocumentKind.PURCHASE, "Test Bank", new AccountRef.Depot(PortfolioSamples.NUMBER), null, day, null, Map.of(),
			List.of(new ProposedTransaction(day, "Buy", "Purchase", List.of(units, fee, money))), List.of(), List.of());
	}

	/** The amount paid does not follow from the value and the costs: nothing is booked, and the page tells why and shows what was read. */
	public void testNetDoesNotFollow() {
		portfolio();
		TLObject document = unreadable(purchase("-305.90"));
		assertEquals("failed: The settlement does not add up: the gross amount of 300.00 and fees and taxes of 4.90 give an end amount of -304.90, but the document states -305.90.", state(document));
		assertEquals(0, count("Payment"));
		assertEquals(List.of(3.0, 300.0, -305.9, List.of("Provision", 4.9)), eval(_anna, """
			d -> { s = $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:SecuritiesDocument#settlements`).singleElement();
			  [$s.get(`scriniarius:Settlement#quantity`), $s.get(`scriniarius:Settlement#gross`), $s.get(`scriniarius:Settlement#net`),
			    $s.get(`scriniarius:Settlement#charges`).map(c -> [$c.get(`scriniarius:SettlementCharge#label`), $c.get(`scriniarius:SettlementCharge#amount`)]).singleElement()]; }""", document));

		change(_anna, "d -> r -> scriniariusImportBankDocument($d, $r)", document, purchase("-304.90"));
		assertEquals("booked", state(document));
		assertEquals(1, count("Payment"));
	}

	/** The portfolio is made after the settlement: it is booked from the form. */
	public void testPortfolioBooksTheSettlementWithoutTheFile() {
		TLObject document = unreadable(purchase("-304.90"));
		assertTrue(state(document), state(document).startsWith("noAccount"));
		portfolio();
		assertEquals("booked", state(document));
		assertEquals(1, count("Payment"));
	}

	/** The file is replaced by one of another kind: nothing of the former one is left in the books, also as long as the new one waits. */
	public void testReplacedByOtherKind() {
		iban(IBAN);
		TLObject document = unreadable(january());
		assertEquals("booked", state(document));
		assertEquals(2, count("Payment"));

		change(_anna, "d -> r -> scriniariusImportBankDocument($d, $r)", document, purchase("-304.90"));
		assertTrue(state(document), state(document).startsWith("noAccount"));
		assertEquals(0, count("Payment"));
		assertEquals(0, count("PostingSource"));

		portfolio();
		assertEquals("booked", state(document));
		assertEquals(1, count("Payment"));

		change(_anna, "d -> r -> scriniariusImportBankDocument($d, $r)", document, january());
		assertEquals("booked", state(document));
		assertEquals(LINES, stated(_anna, document));
		assertEquals(2, count("Payment"));
		assertEquals(0, count("Settlement"));
	}

	/** An existing dossier becomes the portfolio a document waits for. */
	public void testExistingDossierBecomesPortfolio() {
		TLObject document = purchase();
		dossiers(_area, List.of("Portfolio"));
		change(_anna, "n -> scriniariusSetPortfolio(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Portfolio').singleElement(), $n)", PortfolioSamples.NUMBER);
		assertEquals("booked", state(document));
	}

	/** Only the money is stated, not what it is for. */
	public void testOnlyMoney() {
		portfolio();
		ProposedPosting money = new ProposedPosting(new AccountRef.Iban(IBAN), new BigDecimal("12.50"), new BigDecimal("12.50"), null, null, null, Map.of(),
			new Security(PortfolioSamples.ETF.isin(), null, "World ETF"));
		LocalDate day = LocalDate.of(2031, 3, 1);
		ParseResult result = new ParseResult("TEST:Dividend", "sha256:test", DocumentKind.DIVIDEND, "Test Bank", new AccountRef.Depot(PortfolioSamples.NUMBER), null, day, null, Map.of(),
			List.of(new ProposedTransaction(day, "Dividend", "Distribution", List.of(money))), List.of(), List.of());
		TLObject document = unreadable(result);
		assertEquals("failed: What the document has to say for being booked is missing: The gross amount.", state(document));
		assertEquals(0, count("Payment"));
	}

	/** A former version has taken it for a form of another type, and its portfolio comes before the background has read it. */
	public void testOtherTypeBeforeItIsRead() {
		TLObject document = purchase();
		assertTrue(state(document), state(document).startsWith("noAccount"));
		changeInFormerVersion("""
			{ d = all(`scriniarius:Document`).singleElement(); old = $d.get(`scriniarius:Document#bankDocument`);
			  p = new(`scriniarius:BankDocument`, context: $d);
			  $p.set(`scriniarius:BankDocument#kind`, `scriniarius:BankDocumentKind#costReport`);
			  $p.set(`scriniarius:BankDocument#documentType`, 'x'); $p.set(`scriniarius:BankDocument#parserVersion`, 'x');
			  $p.set(`scriniarius:BankDocument#statedAccount`, $old.get(`scriniarius:BankDocument#statedAccount`));
			  $p.set(`scriniarius:BankDocument#state`, $old.get(`scriniarius:BankDocument#state`));
			  $p.set(`scriniarius:BankDocument#formState`, `scriniarius:BankFormState#pending`);
			  $d.set(`scriniarius:Document#bankDocument`, $p); $old.delete(); }""");
		portfolio();
		assertEquals("booked", state(document));
		assertEquals(1, count("Payment"));
	}

	private TLObject purchase() {
		return add(_anna, _area, PortfolioSamples.purchase(PortfolioSamples.ETF, "3", "100", "01.03.2031", "03.03.2031", "4.90"));
	}

	private void portfolio() {
		change(_anna, "a -> n -> { d = new(`scriniarius:Dossier`); $d.set(`scriniarius:Dossier#area`, $a); $d.set(`scriniarius:Dossier#name`, 'Portfolio'); scriniariusSetPortfolio($d, $n); }",
			_area, PortfolioSamples.NUMBER);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestBankForms.class);
	}

}
