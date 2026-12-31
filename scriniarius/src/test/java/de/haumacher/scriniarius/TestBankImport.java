/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.TestAccounts.assertRefused;

import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.IbanCheck;
import de.haumacher.scriniarius.bank.parser.ArtificialDepotLetters;
import de.haumacher.scriniarius.bank.parser.ArtificialCamt;
import de.haumacher.scriniarius.bank.parser.ArtificialPayPalCsv;

/**
 * Tests booking the documents of a bank, from the file to the lines of the account: statements and exports that overlap or
 * are missing, documents that wait for their account, and what becomes of the bookings when a document is deleted,
 * restored or moved.
 */
public class TestBankImport extends BasicTestCase {

	private static final Line SALARY = line("05.01.", "Example Works Ltd.", "Salary January", "2000");

	private static final Line RENT = line("20.01.", "Erika Beispiel Hausverwaltung", "Rent of the flat January", "-700");

	private static final Line POWER = line("10.02.", "Stadtwerke Musterstadt", "Power February", "-60.50");

	private static final Line SHOP = line("25.02.", "Hammer Ltd.", "Nails", "-12.30");

	private static final Line MARCH = line("15.03.", "Library Beispielstadt", "Fee", "-10");

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _current;

	private TLObject _repairs;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("bank-test-anna");
		_ben = account("bank-test-ben");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Current account", "Repairs", "Plain"));
		_current = accountOf("Current account", IBAN);
		_repairs = accountOf("Repairs", null);
	}

	private static BinaryData january() {
		return statement("01.01.", "31.01.", "1000", SALARY, RENT);
	}

	private static BinaryData february() {
		return statement("01.02.", "28.02.", "2300", POWER, SHOP);
	}

	private static BinaryData march() {
		return statement("01.03.", "31.03.", "2227.20", MARCH);
	}

	private static final String JANUARY = """
		2030-12-31 Opening balance 1000.00 = 1000.00
		2031-01-05 Example Works Ltd. 2000.00 = 3000.00
		2031-01-20 Erika Beispiel Hausverwaltung -700.00 = 2300.00""";

	private static final String FEBRUARY = """

		2031-02-10 Stadtwerke Musterstadt -60.50 = 2239.50
		2031-02-25 Hammer Ltd. -12.30 = 2227.20""";

	private static final String LIBRARY = """

		2031-03-15 Library Beispielstadt -10.00 = 2217.20""";

	// Statements

	/** One statement: its lines are open payments, and the balance is the one it states. */
	public void testJanuary() {
		TLObject document = add(_anna, _area, january());
		assertEquals("booked", state(document));
		assertEquals(JANUARY, lines(_current));
		assertEquals(2300.0, balance(_current));
		assertEquals(2, ((List<?>) eval(_anna, "a -> scriniariusOpenPayments($a)", _area)).size());
		assertEquals("Nothing is booked for the opening balance.", 2, count("Payment"));

		// The page of the dossier shows the same.
		assertEquals(List.of(-700.0, 2000.0, 1000.0), eval(_anna, "d -> scriniariusPaymentLines($d).map(l -> $l['amount'])", dossier("Current account")));
	}

	/** February is missing until it arrives. */
	public void testMissingStatement() {
		add(_anna, _area, january());
		add(_anna, _area, march());
		assertEquals(JANUARY + "\n2031-02-28 Statement missing, Feb 1, 2031 to Feb 28, 2031 -72.80 = 2227.20" + LIBRARY, lines(_current));
		assertEquals(2217.2, balance(_current));

		add(_anna, _area, february());
		assertEquals(JANUARY + FEBRUARY + LIBRARY, lines(_current));
		assertEquals(5, count("Payment"));
	}

	/** December arrives last: the opening balance moves back. */
	public void testOlderStatement() {
		add(_anna, _area, january());
		add(_anna, _area, statement("01.12.2030", "31.12.2030", "1150", line("24.12.2030", "Toy Shop", "Gift", "-150")));
		assertEquals("""
			2030-11-30 Opening balance 1150.00 = 1150.00
			2030-12-24 Toy Shop -150.00 = 1000.00
			2031-01-05 Example Works Ltd. 2000.00 = 3000.00
			2031-01-20 Erika Beispiel Hausverwaltung -700.00 = 2300.00""", lines(_current));
	}

	/** A missing month in which nothing changed is still missing; a few days between two statements are not. */
	public void testMissingWithoutDifference() {
		add(_anna, _area, january());
		add(_anna, _area, statement("01.03.", "31.03.", "2300", MARCH));
		assertContains("Statement missing, Feb 1, 2031 to Feb 28, 2031 0.00 = 2300.00", lines(_current));

		TLObject other = add(_anna, _area, statement("06.04.", "30.04.", "2290"));
		assertEquals("booked", state(other));
		assertFalse(lines(_current), lines(_current).contains("Apr"));
	}

	/** Statements that do not print where they begin are chained by their balances. */
	public void testNoPeriod() {
		add(_anna, _area, january());
		TLObject february = add(_anna, _area, statement(null, "28.02.", "2300", POWER, SHOP));
		assertEquals("booked", state(february));
		assertEquals(JANUARY + FEBRUARY, lines(_current));

		add(_anna, _area, statement(null, "30.04.", "2200", line("20.04.", "Garden Centre", "Seeds", "-5")));
		assertContains("Statement missing, Mar 1, 2031 to Apr 19, 2031 -27.20 = 2200.00", lines(_current));
	}

	/** A payment entered by hand that the bank does not know: the balance is that of the bank. */
	public void testDiffersFromStatement() {
		add(_anna, _area, january());
		pay(50, null, "2031-01-22", "Forgotten Ltd.", "?");
		assertEquals(JANUARY + "\n2031-01-22 Forgotten Ltd. -50.00 = 2250.00\n2031-01-31 Differs from the statement 50.00 = 2300.00", lines(_current));
		assertEquals(2300.0, balance(_current));

		pay(20, null, "2031-02-03", "Later Ltd.", "?");
		assertEquals("What comes after the statement counts.", 2280.0, balance(_current));
	}

	/** The same statement twice, also as another file, books nothing new. What a person changed stays. */
	public void testTwice() {
		TLObject document = add(_anna, _area, january());
		TLObject rent = payment("Erika Beispiel Hausverwaltung");
		TLObject salary = payment("Example Works Ltd.");
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", rent, _repairs);
		TLObject plain = accountOf("Plain", null);
		change(_anna, "p -> a -> b -> scriniariusSplitPayment($p, [{'account': $a, 'amount': -1500}, {'account': $b, 'amount': -500}])", salary, _repairs, plain);
		change(_anna, "p -> $p.set(`scriniarius:Payment#payee`, 'My landlord')", rent);
		String books = books();

		book(_anna, document);
		assertEquals(books, books());

		TLObject again = add(_anna, _area, january());
		assertEquals("booked", state(again));
		assertEquals(2, count("Payment"));
		assertEquals(4, count("PostingSource"));
		assertEquals(rent, payment("My landlord"));
		assertEquals("assigned", stateOf(rent));
		assertEquals("assigned", stateOf(salary));
		assertEquals(5, count("Posting"));
		assertEquals(2300.0, balance(_current));
	}

	/** An export from January to the middle of February and the statements, in both orders. */
	public void testExportOverStatements() {
		for (boolean exportFirst : new boolean[] { true, false }) {
			TLObject export = exportFirst ? add(_anna, _area, exported()) : null;
			if (exportFirst) {
				assertEquals("The day of the export is not complete, but its lines count.", 2239.5, balance(_current));
				assertEquals("ERIKA BEISPIEL HAUSV", eval(root(), "p -> $p.get(`scriniarius:Payment#payee`)", paymentOf("-700")));
			}
			add(_anna, _area, january());
			add(_anna, _area, february());
			if (!exportFirst) {
				export = add(_anna, _area, exported());
			}
			assertEquals("booked", state(export));
			assertEquals(4, count("Payment"));
			assertEquals(7, count("PostingSource"));
			assertEquals(JANUARY + FEBRUARY, lines(_current));
			assertEquals("The export states a balance for each line.", 2300.0,
				eval(root(), "p -> $p.get(`scriniarius:Payment#postings`)[0].get(`scriniarius:Posting#statedBalance`)", paymentOf("-700")));
			String books = books();
			book(_anna, export);
			assertEquals(books, books());

			setUpAgain();
		}
	}

	private static BinaryData exported() {
		return export("15.02.", "01.01.", "15.02.", "2239.50", SALARY, RENT, POWER);
	}

	/** The files of the format CAMT and the statements in PDF, in both orders: no line is booked twice. */
	public void testCamtOverStatements() {
		for (boolean camtFirst : new boolean[] { true, false }) {
			if (camtFirst) {
				addCamt();
				assertEquals(3, count("Payment"));
				assertEquals(2239.5, balance(_current));
			}
			add(_anna, _area, january());
			add(_anna, _area, february());
			if (!camtFirst) {
				addCamt();
			}
			assertEquals(4, count("Payment"));
			assertEquals(9, count("PostingSource"));
			assertEquals(JANUARY + FEBRUARY, lines(_current));

			setUpAgain();
		}
	}

	/** A report with all, and the statements of the days of January. */
	private void addCamt() {
		assertEquals("booked", state(add(_anna, _area, xml(camt("052", "1000", SALARY, RENT, POWER)))));
		assertEquals("booked", state(add(_anna, _area, zip(camt("053", "1000", SALARY), camt("053", "3000", RENT).withVersion(2)))));
	}

	/** What contradicts itself is not booked, and the reason says what to do. */
	public void testCamtNotBooked() {
		assertEquals("failed: The lines do not add up: 1,000.00 and lines of 1,939.50 make 2,939.50, but the document states 2,239.50.",
			state(add(_anna, _area, xml(camt("052", "1000", SALARY, RENT, POWER).with(camt("052", "0", SALARY, POWER).entries())))));
		assertContains("Export each account by itself.",
			state(add(_anna, _area, zip(camt("053", "1000", SALARY), camt("053", "3000", RENT).withAccount(ArtificialCamt.iban(OTHER_IBAN))))));
		assertEquals(0, count("Payment"));
	}

	private void setUpAgain() {
		try {
			setUp();
		} catch (Exception ex) {
			throw new AssertionError(ex);
		}
	}

	/** An export closes the gap between two statements only as far as it goes. */
	public void testExportInGap() {
		add(_anna, _area, january());
		add(_anna, _area, march());
		add(_anna, _area, exported());
		assertEquals(JANUARY + "\n2031-02-10 STADTWERKE MUSTERSTA -60.50 = 2239.50"
			+ "\n2031-02-28 Statement missing, Feb 15, 2031 to Feb 28, 2031 -12.30 = 2227.20" + LIBRARY, lines(_current));
	}

	/** Two equal payments on one day are two, whichever documents state them. */
	public void testEqualPayments() {
		Line coffee = line("07.01.", "Coffee Bar", "Coffee", "-3");
		add(_anna, _area, statement("01.01.", "31.01.", "100", coffee, coffee));
		TLObject export = add(_anna, _area, export("15.02.", "01.01.", "31.01.", "94", coffee, coffee));
		assertEquals("booked", state(export));
		assertEquals(2, count("Payment"));
		assertEquals(4, count("PostingSource"));
		assertEquals(94.0, balance(_current));
	}

	/** Lines whose sum is not the balance: nothing is booked, and the reason says it in both languages. */
	public void testContradiction() {
		TLObject document = add(_anna, _area, pdf("2233445566", "01.01.", "31.01.", "1000", "2301", SALARY, RENT));
		assertEquals("failed: The lines do not add up: 1,000.00 and lines of 1,300.00 make 2,300.00, but the document states 2,301.00.", state(document));
		assertEquals(0, count("Payment"));
		assertEquals(0.0, balance(_current));
	}

	// The account

	/** A document whose account is not known waits, and is booked in the same change an account gets the IBAN. */
	public void testWaiting() {
		change(_anna, "a -> $a.set(`scriniarius:Account#iban`, null)", _current);
		TLObject later = add(_anna, _area, february());
		TLObject first = add(_anna, _area, january());
		TLObject other = add(_anna, _area, pdf("2233445577", "01.01.", "31.01.", "0", "5", line("03.01.", "Bank", "Interest", "5")));
		assertEquals("noAccount: No account of this area has the IBAN " + IBAN + ". The document is booked as soon as one gets it.", state(first));
		assertEquals(0, count("Payment"));

		change(_anna, "a -> $a.set(`scriniarius:Account#iban`, ' de73 9000 0017 2233 4455 66 ')", _current);
		assertEquals(IBAN, eval(root(), "a -> $a.get(`scriniarius:Account#iban`)", _current));
		assertEquals(List.of("booked", "booked"), List.of(state(first), state(later)));
		assertEquals(JANUARY + FEBRUARY, lines(_current));
		assertContains("noAccount", state(other));

		// A new account with the IBAN from the beginning.
		change(_anna, """
			d -> iban -> $d.set(`scriniarius:Dossier#account`, new(`scriniarius:Account`)..set(`scriniarius:Account#area`, $d.get(`scriniarius:Dossier#area`))
			  ..set(`scriniarius:Account#currency`, 'EUR')..set(`scriniarius:Account#iban`, $iban))""", dossier("Plain"), OTHER_IBAN);
		assertEquals("booked", state(other));
	}

	/** An IBAN has valid check digits and belongs to one account of an area. */
	public void testIban() {
		assertRefused("ERROR_NO_IBAN", () -> change(_anna, "a -> $a.set(`scriniarius:Account#iban`, 'DE74900000172233445566')", _repairs));
		assertRefused("ERROR_IBAN_TAKEN", () -> change(_anna, "a -> x -> $a.set(`scriniarius:Account#iban`, $x)", _repairs, IBAN));
	}

	/** A dossier form checks the IBAN of an account that is not stored yet. */
	public void testIbanOfNewAccount() {
		String create = """
			area -> iban -> new(`scriniarius:Account`, transient: true)..set(`scriniarius:Account#area`, $area)
			  ..set(`scriniarius:Account#currency`, 'EUR')..set(`scriniarius:Account#iban`, $iban)""";
		TLStructuredTypePart iban = (TLStructuredTypePart) TLModelUtil.findPart("scriniarius:Account#iban");
		String taken = String.valueOf(new IbanCheck().check((TLObject) eval(_anna, create, _area, IBAN), iban));
		assertTrue(taken, taken.contains("ERROR_IBAN_TAKEN"));
		assertNull(new IbanCheck().check((TLObject) eval(_anna, create, _area, OTHER_IBAN), iban));
	}

	/** A document that names no account belongs to the account of its dossier, also if it is put there later. */
	public void testPayPal() {
		TLObject document = document(_area, BinaryDataFactory.createBinaryData(ArtificialPayPalCsv.EXPORT.toBytes(), "text/csv", "activities.csv"));
		book(_anna, document);
		assertContains("noAccount: The document does not name its account.", state(document));

		change(_anna, "d -> to -> $d.set(`scriniarius:Document#dossiers`, [$to])", document, dossier("Plain"));
		assertContains("noAccount", state(document));
		TLObject wallet = accountOf("Plain", null);
		assertEquals("booked", state(document));
		assertEquals(4, count("Payment"));
		assertEquals(117.51, balance(wallet));
		TLObject received = payment("Max Mustermann");
		assertEquals(List.of(97.51, -2.49), eval(root(), """
			p -> { x = $p.get(`scriniarius:Payment#postings`)[0]; [$x.get(`scriniarius:Posting#amount`), 0 - $x.get(`scriniarius:Posting#fee`)]; }""", received));

		// Where the document is does not matter any more.
		change(_anna, "d -> to -> $d.set(`scriniarius:Document#dossiers`, [$to])", document, dossier("Repairs"));
		book(_anna, document);
		assertEquals("booked", state(document));
		assertEquals(117.51, balance(wallet));
		assertEquals(0.0, balance(_repairs));

		// The next export repeats two of the lines.
		add(_anna, _area, BinaryDataFactory.createBinaryData(ArtificialPayPalCsv.LATER_EXPORT.toBytes(), "text/csv", "later.csv"), dossier("Plain"));
		assertEquals(5, count("Payment"));
		assertEquals(100.0, balance(wallet));
	}

	/** Letters about securities are recognized and not booked yet. Other documents are none of a bank. */
	public void testNothingToBook() {
		TLObject letter = add(_anna, _area, BinaryDataFactory.createBinaryData(
			ArtificialDepotLetters.costReport("30,00 EUR"), "application/pdf", "costs.pdf"));
		assertEquals("nothingToBook", state(letter));
		assertEquals("costReport", eval(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:BankDocument#kind`).get(`tl.model:TLClassifier#name`)", letter));

		TLObject plan = add(_anna, _area, BinaryDataFactory.createBinaryData(new byte[] { 1, 2, 3 }, "application/octet-stream", "plan.dwg"));
		assertEquals("none", state(plan));
	}

	/** An account in another currency is not booked on. */
	public void testOtherCurrency() {
		change(_anna, "a -> $a.set(`scriniarius:Account#currency`, 'USD')", _current);
		TLObject document = add(_anna, _area, january());
		assertContains("failed: The document is in EUR, but the account \"Current account\" is kept in USD.", state(document));
		assertEquals(0, count("Payment"));
	}

	/** The account is deleted and a new one gets the IBAN: payments that were assigned are not booked twice. */
	public void testAccountDeleted() {
		TLObject document = add(_anna, _area, january());
		TLObject export = add(_anna, _area, exported());
		TLObject rent = payment("Erika Beispiel Hausverwaltung");
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", rent, _repairs);

		change(_anna, "a -> $a.delete()", _current);
		assertContains("noAccount", state(document));
		assertContains("noAccount", state(export));
		assertEquals(List.of(rent), eval(root(), "all(`scriniarius:Payment`).toList()"));
		assertEquals("open", stateOf(rent));

		_current = accountOf("Current account", IBAN);
		assertEquals(List.of("booked", "booked"), List.of(state(document), state(export)));
		assertEquals(3, count("Payment"));
		assertEquals(JANUARY + "\n2031-02-10 STADTWERKE MUSTERSTA -60.50 = 2239.50", lines(_current));
		assertEquals("assigned", stateOf(rent));
		assertEquals(700.0, balance(_repairs));
		assertEquals(5, count("PostingSource"));
		String books = books();
		book(_anna, document);
		book(_anna, export);
		assertEquals(books, books());
	}

	// Entered by hand

	/** A payment entered before the statement is the one of the statement, and stays as it was entered. */
	public void testEnteredBefore() {
		TLObject rent = pay(700, _repairs, "2031-01-18", "Landlord", "Rent");
		TLObject other = pay(700, null, "2031-01-10", "Somebody", "Else");
		add(_anna, _area, january());
		assertEquals(3, count("Payment"));
		assertEquals("Landlord", eval(root(), "p -> $p.get(`scriniarius:Payment#payee`)", rent));
		assertEquals("assigned", stateOf(rent));
		assertEquals("Erika Beispiel Hausverwaltung", eval(root(), "p -> $p.get(`scriniarius:Payment#postings`)[0].get(`scriniarius:Posting#counterparty`)", rent));
		assertEquals(0.0, eval(root(), "p -> $p.get(`scriniarius:Payment#postings`)[0].get(`scriniarius:Posting#sources`).size()", other));

		// The nearest one, and not a second time.
		assertContains("Differs from the statement 700.00 = 2300.00", lines(_current));
	}

	/** Two payments entered by hand fit equally: not guessed. */
	public void testEnteredTwice() {
		TLObject first = pay(700, _repairs, "2031-01-19", "Landlord", "Flat");
		TLObject second = pay(700, null, "2031-01-21", "Hotel", "Room");
		TLObject document = add(_anna, _area, january());
		assertEquals("undecided", state(document));
		assertEquals(3, count("Payment"));
		TLObject line = undecided(document);
		assertEquals(2, ((List<?>) eval(_anna, "l -> $l.get(`scriniarius:StatementLine#candidates`).toList()", line)).size());
		assertRefused("Choose the booking", () -> change(_anna, "l -> scriniariusSameBooking($l)", line));

		change(_anna, "l -> p -> scriniariusSameBooking($l, $p.get(`scriniarius:Payment#postings`)[0])", line, second);
		assertEquals("booked", state(document));
		assertEquals(3, count("Payment"));
		assertEquals(0.0, eval(root(), "all(`scriniarius:StatementLine`).filter(l -> $l.get(`scriniarius:StatementLine#undecided`) == true).size()"));
		assertEquals("Hotel", eval(root(), "p -> $p.get(`scriniarius:Payment#payee`)", second));
		assertEquals(0.0, eval(root(), "p -> $p.get(`scriniarius:Payment#postings`)[0].get(`scriniarius:Posting#sources`).size()", first));
	}

	/** A line that fits two bookings of another document is another one. */
	public void testAnotherBooking() {
		add(_anna, _area, export("15.02.", "01.01.", "31.01.", "0", line("07.01.", "Alpha Trade", "Bill 1", "-20"), line("07.01.", "Beta Market", "Food", "-20")));
		TLObject document = add(_anna, _area, statement("01.01.", "31.01.", "60", line("07.01.", "Gamma Service", "Order 9", "-20")));
		assertEquals("undecided", state(document));
		assertEquals(2, count("Payment"));
		String books = books();
		TLObject line = undecided(document);
		book(_anna, document);
		assertEquals(books, books());
		assertEquals("The same line is asked for.", line, undecided(document));

		change(_anna, "l -> scriniariusOtherBooking($l)", line);
		assertEquals("booked", state(document));
		assertEquals(3, count("Payment"));
		assertNotNull(payment("Gamma Service"));
		book(_anna, document);
		assertEquals(3, count("Payment"));
	}

	private TLObject undecided(TLObject document) {
		return (TLObject) eval(_anna, "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).filter(l -> $l.get(`scriniarius:StatementLine#undecided`) == true).singleElement()", document);
	}

	// Deleting, restoring and moving

	/** February is deleted while an export states half of it. The question before tells what happens. */
	public void testDelete() {
		add(_anna, _area, january());
		TLObject february = add(_anna, _area, february());
		add(_anna, _area, exported());
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", payment("Hammer Ltd."), _repairs);
		String question = (String) english(_anna, "d -> scriniariusDeleteQuestion($d)", february);
		assertContains("1 payment is deleted as well, and it is assigned to another account.\nRestoring does not bring this assignment back.", question);
		assertContains("1 payment stays because it is also in another document or was entered by hand.", question);

		change(_anna, "d -> $d.delete()", february);
		assertEquals("What the export says of it is left.", JANUARY + "\n2031-02-10 STADTWERKE MUSTERSTA -60.50 = 2239.50", lines(_current));
		assertEquals(0.0, balance(_repairs));
		assertEquals(5, count("PostingSource"));

		restore();
		assertEquals(JANUARY + FEBRUARY, lines(_current));
		assertEquals("Assigned by hand is lost.", "open", stateOf(payment("Hammer Ltd.")));
	}

	/** A payment entered by hand, or assigned to another account, survives in the first case only. */
	public void testDeleteEntered() {
		TLObject rent = pay(700, _repairs, "2031-01-18", "Landlord", "Rent");
		TLObject document = add(_anna, _area, january());
		change(_anna, "d -> $d.delete()", document);
		assertEquals(List.of(rent), eval(root(), "all(`scriniarius:Payment`).toList()"));
		assertEquals("Landlord", eval(root(), "p -> $p.get(`scriniarius:Payment#payee`)", rent));
		assertNull(eval(root(), "p -> $p.get(`scriniarius:Payment#postings`)[0].get(`scriniarius:Posting#counterparty`)", rent));
		assertEquals("2031-01-18 Landlord -700.00 = -700.00", lines(_current));

		restore();
		assertEquals(2, count("Payment"));
		assertEquals(JANUARY.replace("Erika Beispiel Hausverwaltung", "Landlord"), lines(_current));
	}

	/** The statement and the dossier with the account are deleted together, and come back together. */
	public void testDeleteWithAccount() {
		TLObject document = document(_area, january(), dossier("Current account"));
		book(_anna, document);
		change(_anna, "d -> x -> { $d.delete(); $x.delete(); }", document, dossier("Current account"));
		assertEquals(0, count("Payment"));

		restore();
		TLObject account = (TLObject) eval(root(), "d -> $d.get(`scriniarius:Dossier#account`)", dossier("Current account"));
		assertEquals(JANUARY, lines(account));
	}

	/** A statement moves to an area with the account, back, and to one without. */
	public void testMove() {
		TLObject shared = area();
		dossiers(shared, List.of("Shared account"));
		TLObject there = accountOf("Shared account", IBAN);
		assertEquals("Two areas may know the same account.", IBAN, eval(root(), "a -> $a.get(`scriniarius:Account#iban`)", there));
		TLObject document = add(_anna, _area, january());
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", payment("Example Works Ltd."), _repairs);
		assertEquals("", lines(there));

		change(_anna, "d -> area -> scriniariusMove($d, $area)", document, shared);
		assertEquals("booked", state(document));
		assertEquals("", lines(_current));
		assertEquals(0.0, balance(_repairs));
		assertEquals(JANUARY, lines(there));
		assertEquals(2, count("Payment"));

		change(root(), "a -> $a.delete()", there);
		change(_anna, "d -> area -> scriniariusMove($d, $area)", document, _area);
		assertEquals(JANUARY, lines(_current));
		change(_anna, "d -> area -> scriniariusMove($d, $area)", document, shared);
		assertContains("noAccount", state(document));
		assertEquals(0, count("Payment"));
		assertEquals("", lines(_current));

		// An account of another area does not get it.
		change(_anna, "a -> $a.set(`scriniarius:Account#iban`, null)", _current);
		change(_anna, "a -> x -> $a.set(`scriniarius:Account#iban`, $x)", _current, IBAN);
		assertContains("noAccount", state(document));
	}

	/** The statements of two own accounts state the same transfer: it is one payment, once it is assigned. */
	public void testTransfer() {
		TLObject first = add(_anna, _area, statement("01.01.", "31.01.", "1000", line("10.01.", "Erika Mustermann", "Savings", "-200")));
		change(_anna, "a -> x -> $a.set(`scriniarius:Account#iban`, $x)", _repairs, OTHER_IBAN);
		TLObject transfer = payment("Erika Mustermann");
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", transfer, _repairs);

		TLObject second = add(_anna, _area, pdf("2233445577", "01.01.", "31.01.", "0", "200", line("11.01.", "Erika Mustermann", "Savings", "200")));
		assertEquals("booked", state(second));
		assertEquals(1, count("Payment"));
		assertEquals("assigned", stateOf(transfer));
		assertEquals(200.0, balance(_repairs));

		change(_anna, "d -> $d.delete()", first);
		assertEquals("The other statement still has it.", 1, count("Payment"));
	}

	/** A document that overlaps arrives while the account is deleted. With the new account, no line is booked twice. */
	public void testAccountDeletedAndOverlap() {
		TLObject document = add(_anna, _area, january());
		TLObject rent = payment("Erika Beispiel Hausverwaltung");
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", rent, _repairs);
		change(_anna, "a -> $a.delete()", _current);
		// It ends before the statement, so it is booked first.
		TLObject export = add(_anna, _area, export("25.01.", "01.01.", "24.01.", "2300", SALARY, RENT));

		_current = accountOf("Current account", IBAN);
		assertEquals(List.of("booked", "booked"), List.of(state(document), state(export)));
		assertEquals(2, count("Payment"));
		assertEquals("assigned", stateOf(rent));
		assertEquals(700.0, balance(_repairs));
		assertEquals(JANUARY, lines(_current));
	}

	/** Both statements are there before the transfer is assigned: the two halves become one payment. */
	public void testTransferAssignedLater() {
		add(_anna, _area, statement("01.01.", "31.01.", "1000", line("10.01.", "Erika Mustermann", "Savings", "-200")));
		change(_anna, "a -> x -> $a.set(`scriniarius:Account#iban`, $x)", _repairs, OTHER_IBAN);
		add(_anna, _area, pdf("2233445577", "01.01.", "31.01.", "0", "200", line("11.01.", "Erika Mustermann", "Savings", "200")));
		assertEquals(2, count("Payment"));

		TLObject out = (TLObject) eval(root(), "a -> $a.referers(`scriniarius:Posting#account`).singleElement().container()", _current);
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", out, _repairs);
		assertEquals(1, count("Payment"));
		assertEquals(200.0, balance(_repairs));
		assertEquals("2031-01-11 Erika Mustermann 200.00 = 200.00", lines(_repairs));
	}

	/** What the bank states on the other account stays there, also if the transfer is assigned to something else. */
	public void testTransferAssignedAgain() {
		add(_anna, _area, statement("01.01.", "31.01.", "1000", line("10.01.", "Erika Mustermann", "Savings", "-200")));
		change(_anna, "a -> x -> $a.set(`scriniarius:Account#iban`, $x)", _repairs, OTHER_IBAN);
		TLObject transfer = payment("Erika Mustermann");
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", transfer, _repairs);
		add(_anna, _area, pdf("2233445577", "01.01.", "31.01.", "0", "200", line("11.01.", "Erika Mustermann", "Savings", "200")));

		TLObject other = accountOf("Plain", null);
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", transfer, other);
		assertEquals(2, count("Payment"));
		assertEquals("2031-01-11 Erika Mustermann 200.00 = 200.00", lines(_repairs));
		assertEquals(200.0, balance(other));
	}

	/** The question about a document that is none of a bank is short. */
	public void testQuestion() {
		TLObject document = document(_area, january());
		String question = (String) english(_anna, "d -> scriniariusDeleteQuestion($d)", document);
		assertContains("It can be restored.", question);
		assertFalse(question, question.contains("\n"));
	}

	/** Several statements in one change, as the first import of a year does it. */
	public void testOneTransaction() {
		change(_anna, "list -> $list.foreach(d -> scriniariusImportBankDocument($d))",
			List.of(document(_area, january()), document(_area, exported()), document(_area, february())));
		assertEquals(JANUARY + FEBRUARY, lines(_current).replace("STADTWERKE MUSTERSTA", "Stadtwerke Musterstadt"));
		assertEquals(4, count("Payment"));
		assertEquals(7, count("PostingSource"));
	}

	// Rights

	/** Who has no access to the area books nothing there, and learns nothing. */
	public void testNoAccess() {
		TLObject document = document(_area, january());
		assertRefused(null, () -> change(_ben, "d -> scriniariusImportBankDocument($d)", document));
		assertNull(eval(_ben, "d -> scriniariusReadBankDocument($d)", document));
		assertEquals(0, count("Payment"));

		book(_anna, document);
		for (String type : List.of("BankDocument", "PostingSource")) {
			assertEquals(type, 0.0, eval(_ben, "all(`scriniarius:" + type + "`).size()"));
			assertTrue(type, ((Number) eval(_anna, "all(`scriniarius:" + type + "`).size()")).intValue() > 0);
		}
		assertEquals(Integer.valueOf(0), map(eval(_ben, "d -> scriniariusBankDocumentPayments($d)", document)).get("deleted"));
		assertEquals(Integer.valueOf(2), map(eval(_anna, "d -> scriniariusBankDocumentPayments($d)", document)).get("deleted"));
	}

	/** Read before the transaction, as the background does it. */
	public void testReadBefore() {
		TLObject document = document(_area, january());
		Object read = eval(root(), "d -> scriniariusReadBankDocument($d)", document);
		assertNotNull(read);
		change(_anna, "d -> r -> scriniariusImportBankDocument($d, $r)", document, read);
		assertEquals(JANUARY, lines(_current));
	}

	// Helpers

	private TLObject pay(double amount, TLObject to, String date, String payee, String purpose) {
		return (TLObject) change(_anna, """
			from -> to -> amount -> date -> payee -> purpose -> scriniariusAddPayment(from: $from, to: $to, amount: $amount,
			  date: dateFormat("yyyy-MM-dd").parse($date), payee: $payee, purpose: $purpose)""", _current, to, amount, date, payee, purpose);
	}

	private void restore() {
		change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
	}

	private TLObject paymentOf(String amount) {
		return (TLObject) eval(root(), "x -> all(`scriniarius:Posting`).filter(p -> $p.get(`scriniarius:Posting#amount`) == $x).singleElement().container()",
			Double.valueOf(amount));
	}

	private Object stateOf(TLObject payment) {
		return eval(root(), "p -> $p.get(`scriniarius:Payment#state`).get(`tl.model:TLClassifier#name`)", payment);
	}

	private Object balance(TLObject account) {
		return eval(root(), "a -> scriniariusAccountBalance($a)", account);
	}

	private static TLObject dossier(String name) {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).firstElement()", name);
	}

	private TLObject accountOf(String dossier, String iban) {
		return (TLObject) change(_anna, "d -> iban -> scriniariusAddAccount($d)..set(`scriniarius:Account#iban`, $iban)", dossier(dossier), iban);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestBankImport.class);
	}

}
