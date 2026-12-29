/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;

/**
 * Tests loans: what is owed, the calculated interest, and what follows from the statements of a lender. The arithmetic is tested
 * without a database in {@link de.haumacher.scriniarius.account.TestLoanSheet}.
 *
 * <p>
 * Unless something else is said, 12,000.00 are owed at the end of 2030 at 6 % per year, and 900.00 are paid on the 3rd of each month:
 * </p>
 *
 * <pre>
 * January   12,000.00 - 900.00 + 60.00 = 11,160.00
 * February  11,160.00 - 900.00 + 55.80 = 10,315.80
 * March     10,315.80 - 900.00 + 51.58 =  9,467.38   interest of the quarter 167.38
 * </pre>
 */
public class TestLoans extends BasicTestCase {

	private static final String PARTNER = "Musterbank Darlehen";

	private static final String QUARTER = "01/2031–03/2031";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("loans-test-anna");
		_ben = FilingFixture.account("loans-test-ben");
		clear();
	}

	private void clear() {
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Giro"));
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", dossier("Giro"), IBAN);
	}

	// What is owed

	/** Without a statement of the lender, the interest is calculated as far as the payments are known. */
	public void testCalculated() {
		loan();
		assertEquals("Nothing is known yet.", "2030-12-31 Remaining debt as entered -12000.00 = -12000.00", lines("House"));
		january();
		february();
		assertEquals("""
			2030-12-31 Remaining debt as entered -12000.00 = -12000.00
			2031-01-03 Musterbank Darlehen 900.00 = -11100.00
			2031-01-31 Interest, calculated, Jan 1, 2031 to Jan 31, 2031 -60.00 = -11160.00
			2031-02-03 Musterbank Darlehen 900.00 = -10260.00
			2031-02-28 Interest, calculated, Feb 1, 2031 to Feb 28, 2031 -55.80 = -10315.80""", lines("House"));
		assertEquals("""
			2031-01-31 Interest, calculated, Jan 1, 2031 to Jan 31, 2031 60.00 = 60.00
			2031-02-28 Interest, calculated, Feb 1, 2031 to Feb 28, 2031 55.80 = 115.80""", lines("House / Zinsen"));
		assertEquals(-10315.8, balance("House"));
		assertEquals(115.8, balance("House / Zinsen"));
		assertEquals("The interest is no payment.", 2, count("Payment"));
		assertEquals("", open());
		assertEquals("[2031: 115.8 computed 115.8 debt 10315.8]", years());
		String state = state("House");
		assertTrue(state, state.contains("6.00 % interest"));
		assertTrue(state, state.contains("Remaining debt 10,315.80 EUR, with interest until Feb 28, 2031"));
	}

	/** Payments until the day of the debt are contained in it. */
	public void testPaidBefore() {
		loan("House", "D 4711", 11160, "2031-01-31", 6);
		january();
		february();
		assertEquals("""
			2031-01-03 Musterbank Darlehen 900.00 = nu
			2031-01-31 Remaining debt as entered -11160.00 = -11160.00
			2031-02-03 Musterbank Darlehen 900.00 = -10260.00
			2031-02-28 Interest, calculated, Feb 1, 2031 to Feb 28, 2031 -55.80 = -10315.80""", lines("House"));
		assertEquals(-10315.8, balance("House"));
		assertEquals("", open());
		assertEquals("[Until Jan 31, 2031, contained in the remaining debt]", english(_anna,
			"d -> scriniariusPaymentLines($d).filter(l -> $l['payment'] != null && $l['balance'] == null).map(l -> $l['plan'])", dossier("House")).toString());
	}

	/** Another rate holds from the month of its day on. */
	public void testNewRate() {
		loan();
		change(_anna, "d -> scriniariusAddAmount(dossier: $d, amount: 900, from: dateFormat('yyyy-MM-dd').parse('2031-02-03'), rate: 3)", dossier("House"));
		january();
		february();
		// 11,160.00 at 3 %: 27.90
		assertEquals(-10287.9, balance("House"));
		assertRefused("between 0 and 100", "d -> scriniariusAddAmount(dossier: $d, amount: 900, from: dateFormat('yyyy-MM-dd').parse('2031-03-03'), rate: 101)", dossier("House"));
		// A new amount without a rate keeps it.
		change(_anna, "d -> scriniariusAddAmount(dossier: $d, amount: 950, from: dateFormat('yyyy-MM-dd').parse('2031-03-03'))", dossier("House"));
		march(line("03.03.", PARTNER, "Rate D 4711", "-950"));
		// 10,287.90 at 3 %: 25.72
		assertEquals(-9363.62, balance("House"));
		assertEquals("", open());
	}

	/** An additional repayment reduces the debt and asks nothing. */
	public void testAdditionalRepayment() {
		loan();
		january(rate("03.01."), line("15.01.", PARTNER, "Sondertilgung D 4711", "-3000"));
		assertEquals(-8160.0, balance("House"));
		february();
		// 8,160.00 at 6 %: 40.80
		assertEquals(-7300.8, balance("House"));
		assertEquals("", open());
	}

	/** The last payment is the rest of the debt, and nothing is expected after it. */
	public void testPaidOff() {
		loan("House", "D 4711", 1700, "2030-12-31", 6);
		january();
		// 1,700.00 - 900.00 + 8.50
		assertEquals(-808.5, balance("House"));
		february(line("03.02.", PARTNER, "Schlussrate D 4711", "-808.50"));
		add(_anna, _area, statement("01.03.", "31.03.", "3000"));
		assertEquals("", open());
		String lines = String.valueOf(eval(_anna, "d -> scriniariusPaymentLines($d).filter(l -> ['expected', 'failed', 'unclear', 'waiting'].containsElement($l['computed'])).size()", dossier("House")));
		assertEquals("0.0", lines);
		assertEquals("[]", eval(_anna, "d -> scriniariusContractState($d, dateFormat('yyyy-MM-dd').parse('2031-04-10'))['failed']", dossier("House")).toString());
	}

	/** What was paid too much is not called a debt. */
	public void testPaidTooMuch() {
		loan("House", "D 4711", 1700, "2030-12-31", 6);
		january();
		february();
		// 808.50 - 900.00 + 4.04
		assertEquals(87.46, balance("House"));
		String state = state("House");
		assertTrue(state, state.contains("Paid off, 87.46 EUR too much"));
		assertEquals("", open());
	}

	/** A contract becomes a loan, and stops being one. */
	public void testLaterALoan() {
		change(_anna, CREATE, _area, "House", PARTNER, "D 4711", null, null, null);
		january();
		assertEquals(900.0, balance("House"));
		assertRefused("interest rate with its first amount", SET_LOAN, dossier("House"), null);
		change(_anna, SET_LOAN, dossier("House"), Double.valueOf(6));
		assertEquals(-11160.0, balance("House"));
		assertEquals(60.0, balance("House / Zinsen"));
		assertEquals(Boolean.TRUE, eval(root(), "d -> $d.get(`scriniarius:Dossier#account`).get(`scriniarius:Account#hasBalance`)", dossier("House")));
		assertRefused("its balance is the remaining debt", "d -> $d.get(`scriniarius:Dossier#account`).set(`scriniarius:Account#hasBalance`, false)", dossier("House"));
		assertRefused("or neither", "d -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#debtDay`, null)", dossier("House"));

		change(_anna, "d -> { c = $d.get(`scriniarius:Dossier#contract`); $c.set(`scriniarius:Contract#debtDay`, null); $c.set(`scriniarius:Contract#remainingDebt`, null); }", dossier("House"));
		assertEquals(900.0, balance("House"));
		assertEquals(0.0, balance("House / Zinsen"));
		// The dossier is still there, and is taken again.
		change(_anna, SET_LOAN, dossier("House"), Double.valueOf(6));
		assertEquals(3, count("Dossier"));
		assertEquals(60.0, balance("House / Zinsen"));
		change(_anna, "d -> scriniariusRemoveContract($d)", dossier("House"));
		assertEquals(900.0, balance("House"));
		assertEquals(Boolean.FALSE, eval(root(), "d -> $d.get(`scriniarius:Dossier#account`).get(`scriniarius:Account#hasBalance`)", dossier("House")));
	}

	/** What is entered is checked for every way of changing data. */
	public void testRefusals() {
		String create = "a -> debt -> day -> rate -> scriniariusCreateContract(area: $a, partner: 'Musterbank Darlehen', number: 'D 1', amount: 900, from: dateFormat('yyyy-MM-dd').parse('2031-01-03'), debt: $debt,"
			+ " debtDay: if($day == null, null, dateFormat('yyyy-MM-dd').parse($day)), rate: $rate)";
		assertRefused("the remaining debt of the loan", create, _area, null, "2030-12-31", Double.valueOf(6));
		assertRefused("the day on which", create, _area, Double.valueOf(100), null, Double.valueOf(6));
		assertRefused("interest rate of the loan", create, _area, Double.valueOf(100), "2030-12-31", null);
		assertRefused("above zero", create, _area, Double.valueOf(-100), "2030-12-31", Double.valueOf(6));
		assertRefused("between 0 and 100", create, _area, Double.valueOf(100), "2030-12-31", Double.valueOf(-1));
		loan();
		assertRefused("above zero", "d -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#remainingDebt`, -5)", dossier("House"));
		assertRefused("between 0 and 100", "d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`).firstElement().set(`scriniarius:ContractStep#interestRate`, 600)", dossier("House"));
		assertRefused("bank account", "d -> i -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#interest`, $i)", dossier("House"), dossier("Giro"));
		assertRefused("neither a contract nor a bank account", "d -> scriniariusAddContract(dossier: $d, partner: 'Somebody', amount: 5, from: today())", dossier("House / Zinsen"));
	}

	// The statement of the lender

	/** It agrees: the interest is booked by itself, whatever came first. */
	public void testAgrees() {
		Runnable statement = () -> statement("Statement", QUARTER, 167.38, 9467.38);
		Runnable payments = this::quarter;
		String books = null;
		for (List<Runnable> order : List.of(List.of(statement, payments), List.of(payments, statement))) {
			clear();
			loan();
			order.get(0).run();
			if (order.get(0) == statement) {
				assertEquals("waits: It will be compared with the loan when the bank statements until Mar 31, 2031 are there.", said("Statement"));
				assertEquals("", open());
				assertEquals(0, count("Payment"));
			}
			order.get(1).run();
			assertBooked();
			if (books == null) {
				books = books();
			} else {
				assertEquals(books, books());
			}
		}
		add(_anna, _area, statement("01.04.", "30.04.", "3000", rate("03.04.")));
		// 9,467.38 at 6 %: 47.34
		assertEquals("Calculated from there on.", -8614.72, balance("House"));
		assertEquals("[2031: 214.72 computed 47.34 debt 8614.72]", years());
	}

	private void assertBooked() {
		assertEquals("booked: The interest and the remaining debt agree with the calculation. The interest is booked.", said("Statement"));
		assertEquals("", open());
		assertEquals("""
			2030-12-31 Remaining debt as entered -12000.00 = -12000.00
			2031-01-03 Musterbank Darlehen 900.00 = -11100.00
			2031-02-03 Musterbank Darlehen 900.00 = -10200.00
			2031-03-03 Musterbank Darlehen 900.00 = -9300.00
			2031-03-31 Musterbank Darlehen -167.38 = -9467.38""", lines("House"));
		assertEquals("2031-03-31 Musterbank Darlehen 167.38 = 167.38", lines("House / Zinsen"));
		assertEquals(4, count("Payment"));
		assertEquals("[Statement]", eval(root(), "all(`scriniarius:PostingSource`).filter(s -> $s.get(`scriniarius:PostingSource#rowKey`) == 'loanInterest').map(s -> $s.get(`scriniarius:PostingSource#document`).get(`scriniarius:Document#name`)).toList()").toString());
	}

	/** The interest is no payment of the plan, and nobody can assign it somewhere else. */
	public void testNoPayment() {
		loan();
		statement("Statement", QUARTER, 167.38, 9467.38);
		quarter();
		TLObject interest = interestPayment();
		assertEquals("[]", eval(_anna, "a -> scriniariusOpenPayments($a)", _area).toString());
		assertNull(eval(_anna, "d -> p -> scriniariusContractDifference($d, $p)", dossier("House"), interest));
		assertNull(eval(_anna, "p -> scriniariusPaymentInvoices($p)", interest));
		assertNull(eval(_anna, "p -> scriniariusPaymentContracts($p)", interest));
		assertRefused("interest of the loan", "p -> a -> scriniariusAssignPayment($p, $a.get(`scriniarius:Dossier#account`))", interest, dossier("Giro"));
		dossiers(_area, List.of("Costs"));
		change(_anna, "d -> scriniariusAddAccount($d)", dossier("Costs"));
		change(_anna, "d -> i -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#interest`, $i)", dossier("House"), dossier("Costs"));
		assertEquals(167.38, balance("Costs"));
		assertEquals(0.0, balance("House / Zinsen"));
		assertEquals(4, count("Payment"));
	}

	/** Without a dossier for the interest, it is still owed. */
	public void testInterestDossierDeleted() {
		loan();
		statement("Statement", QUARTER, 167.38, 9467.38);
		quarter();
		String question = (String) english(_anna, "d -> scriniariusDeleteQuestion($d)", dossier("House / Zinsen"));
		assertTrue(question, question.contains("Loans whose interest is an expense here"));
		change(_anna, "d -> $d.delete()", dossier("House / Zinsen"));
		assertEquals(3, count("Payment"));
		assertEquals(-9467.38, balance("House"));
		assertEquals("", open());
		String hint = (String) english(_anna, "d -> scriniariusContractState($d)['loanHint']", dossier("House"));
		assertTrue(hint, hint.contains("the dossier for it is missing"));
		dossiers(_area, List.of("Costs"));
		change(_anna, "d -> i -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#interest`, $i)", dossier("House"), dossier("Costs"));
		assertEquals("It gets an account.", 167.38, balance("Costs"));
		assertEquals(-9467.38, balance("House"));
	}

	/** The rate is entered wrongly: it is told, and correcting it is enough. */
	public void testRateDiffers() {
		for (boolean isFirst : List.of(Boolean.TRUE, Boolean.FALSE)) {
			clear();
			loan("House", "D 4711", 12000, "2030-12-31", 5);
			if (isFirst) {
				statement("Statement", QUARTER, 167.38, 9467.38);
				assertEquals("", open());
				quarter();
			} else {
				quarter();
				statement("Statement", QUARTER, 167.38, 9467.38);
			}
			// 5 %: 50.00, 46.46, 42.90
			assertEquals("loanDiffers Statement: Interest 167.38 EUR instead of 139.36 EUR, Remaining debt 9,467.38 EUR instead of 9,439.36 EUR", open());
			assertEquals("differs: The lender states something else than calculated: Interest 167.38 EUR instead of 139.36 EUR, Remaining debt 9,467.38 EUR instead of 9,439.36 EUR."
				+ " With an interest rate of 6.00 % instead of 5.00 %, both would agree.", said("Statement"));
			assertEquals("Interest: 167.38 EUR from the bank, 139.36 EUR calculated, difference +28.02 EUR", english(_anna, "d -> scriniariusLoanStatement($d)['interestText']", document("Statement")));
			assertEquals(3, count("Payment"));
			change(_anna, "d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`).firstElement().set(`scriniarius:ContractStep#interestRate`, 6)", dossier("House"));
			assertBooked();
		}
	}

	/** A payment was booked somewhere else. */
	public void testPaymentMissing() {
		loan();
		january();
		february(line("03.02.", "Somebody Else", "Transfer", "-900"));
		march();
		statement("Statement", QUARTER, 167.38, 9467.38);
		String said = said("Statement");
		assertTrue(said, said.startsWith("differs: "));
		assertTrue(said, said.endsWith("According to the lender, one more payment of 900.00 EUR was made. It may be missing on the loan here."));
		change(_anna, "p -> d -> scriniariusAssignPayment($p, $d.get(`scriniarius:Dossier#account`))", payment("Somebody Else"), dossier("House"));
		assertEquals("booked", said("Statement").substring(0, 6));
		assertEquals("", open());
		assertEquals(-9467.38, balance("House"));
	}

	/** The person takes over what the lender says: the rest is a correction. */
	public void testTake() {
		loan();
		quarter();
		TLObject document = statement("Statement", QUARTER, 170, 9500);
		assertTrue(open(), open().startsWith("loanDiffers Statement"));
		change(_anna, "d -> scriniariusTakeLoanStatement($d)", document);
		assertEquals("", open());
		assertEquals("booked: Interest and remaining debt are taken over as the lender states them.", said("Statement"));
		assertEquals("""
			2030-12-31 Remaining debt as entered -12000.00 = -12000.00
			2031-01-03 Musterbank Darlehen 900.00 = -11100.00
			2031-02-03 Musterbank Darlehen 900.00 = -10200.00
			2031-03-03 Musterbank Darlehen 900.00 = -9300.00
			2031-03-31 Musterbank Darlehen -170.00 = -9470.00
			2031-03-31 Correction to the remaining debt of the lender -30.00 = -9500.00""", lines("House"));
		assertEquals(170.0, balance("House / Zinsen"));
		assertEquals(-9500.0, balance("House"));
		assertRefused("nothing about a loan that differs", "d -> scriniariusTakeLoanStatement($d)", document);
	}

	/** The person leaves it: it stays calculated, the page says so, and it is booked once it agrees. */
	public void testLeave() {
		loan("House", "D 4711", 12000, "2030-12-31", 5);
		quarter();
		TLObject document = statement("Statement", QUARTER, 167.38, 9467.38);
		change(_anna, "d -> scriniariusLeaveLoanStatement($d)", document);
		assertEquals("", open());
		String said = said("Statement");
		assertTrue(said, said.contains("The calculation is kept, nothing is booked."));
		assertEquals(-9439.36, balance("House"));
		assertEquals(3, count("Payment"));
		change(_anna, "d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`).firstElement().set(`scriniarius:ContractStep#interestRate`, 6)", dossier("House"));
		assertBooked();
	}

	/** Read again with other values: asked again, and the booking follows. */
	public void testReadAgain() {
		loan();
		quarter();
		TLObject document = statement("Statement", QUARTER, 167.38, 9467.38);
		assertBooked();
		change(_anna, "d -> $d.set(`scriniarius:Document#loanInterest`, 180)", document);
		assertEquals(3, count("Payment"));
		assertTrue(open(), open().startsWith("loanDiffers Statement"));
		change(_anna, "d -> scriniariusLeaveLoanStatement($d)", document);
		change(_anna, "d -> $d.set(`scriniarius:Document#loanInterest`, 181)", document);
		assertTrue(open(), open().startsWith("loanDiffers Statement"));
		// Lenders write it with a minus sign.
		change(_anna, "d -> $d.set(`scriniarius:Document#loanInterest`, -167.38)", document);
		assertBooked();
		change(_anna, "d -> { $d.set(`scriniarius:Document#loanInterest`, null); $d.set(`scriniarius:Document#remainingDebt`, null); }", document);
		assertEquals(3, count("Payment"));
		assertNull(eval(_anna, "d -> scriniariusLoanStatement($d)", document));
		assertEquals(-9467.38, balance("House"));
		change(_anna, "d -> $d.set(`scriniarius:Document#loanInterest`, 167.38)", document);
		assertEquals("incomplete: To compare it with the loan, this is missing: Remaining debt.", said("Statement"));
		change(_anna, "d -> { $d.set(`scriniarius:Document#remainingDebt`, 9467.38); $d.set(`scriniarius:Document#period`, null); }", document);
		assertEquals("incomplete: To compare it with the loan, this is missing: Period.", said("Statement"));
		change(_anna, "d -> $d.set(`scriniarius:Document#period`, '01/2031–03/2031')", document);
		assertBooked();
	}

	/** Two statements about the same time: the interest is booked once, from the newest, and the other one takes over. */
	public void testTwoStatements() {
		loan();
		quarter();
		statement("Copy", QUARTER, 167.38, 9467.38);
		TLObject second = statement("Statement", QUARTER, 167.38, 9467.38);
		assertBooked();
		assertEquals("covered: The interest of this time is known from \"Statement\".", said("Copy"));
		change(_anna, "d -> $d.delete()", second);
		assertEquals("booked", said("Copy").substring(0, 6));
		assertEquals(4, count("Payment"));
		assertEquals(-9467.38, balance("House"));
		restore();
		assertBooked();
		assertEquals("covered", said("Copy").substring(0, 7));
	}

	/** Statements that do not follow each other. */
	public void testGapAndOverlap() {
		loan();
		quarter();
		statement("March", "03/2031", 51.58, 9467.38);
		assertEquals("booked", said("March").substring(0, 6));
		assertEquals("January and February stay calculated.", """
			2031-01-31 Interest, calculated, Jan 1, 2031 to Jan 31, 2031 60.00 = 60.00
			2031-02-28 Interest, calculated, Feb 1, 2031 to Feb 28, 2031 55.80 = 115.80
			2031-03-31 Musterbank Darlehen 51.58 = 167.38""", lines("House / Zinsen"));
		statement("January", "01/2031", 60, 11160);
		assertEquals("booked", said("January").substring(0, 6));
		assertEquals(5, count("Payment"));
		// It contains the time of the first one.
		add(_anna, _area, statement("01.04.", "30.04.", "3000", rate("03.04.")));
		statement("Until April", "01/2031–04/2031", 214.72, 8614.72);
		assertEquals(214.72, balance("House / Zinsen"));
		assertEquals(-8614.72, balance("House"));
		assertEquals("", open());
	}

	/** One about the time before the debt that is entered is not compared. */
	public void testBeforeTheDebt() {
		loan();
		quarter();
		statement("Last year", "01/2030–12/2030", 800, 12000);
		assertEquals("before: The remaining debt of the loan is entered for Dec 31, 2030. What was before is not compared.", said("Last year"));
		statement("Other", "01/2030–12/2030", 800, 12100);
		assertEquals("before: On Dec 31, 2030, 12,100.00 EUR were owed, but 12,000.00 EUR are entered as the remaining debt of the loan.", said("Other"));
		assertEquals("", open());
	}

	/** Deleting takes the interest away, restoring brings it back. */
	public void testDeleteAndRestore() {
		loan();
		quarter();
		TLObject document = statement("Statement", QUARTER, 167.38, 9467.38);
		String books = books();
		change(_anna, "d -> $d.delete()", document);
		assertEquals(3, count("Payment"));
		assertEquals("Calculated again.", -9467.38, balance("House"));
		assertEquals(167.38, balance("House / Zinsen"));
		restore();
		assertBooked();
		assertEquals(books, books());

		// What a person has answered comes back, too.
		change(_anna, "d -> $d.set(`scriniarius:Document#loanInterest`, 180)", document("Statement"));
		change(_anna, "d -> scriniariusTakeLoanStatement($d)", document("Statement"));
		books = books();
		change(_anna, "d -> $d.delete()", document("Statement"));
		restore();
		assertEquals(books, books());
		assertEquals("", open());
	}

	/** In another area, it is about a loan there, or about none. */
	public void testMoved() {
		loan();
		quarter();
		TLObject document = statement("Statement", QUARTER, 167.38, 9467.38);
		TLObject other = area("Office of Anna", _anna);
		change(_anna, "d -> a -> { $d.set(`scriniarius:Document#dossiers`, []); $d.set(`scriniarius:Document#correspondent`, null); $d.set(`scriniarius:Document#area`, $a); }", document, other);
		assertEquals(3, count("Payment"));
		assertEquals("noLoan: No loan of this correspondent with this number is entered.", said("Statement"));
		assertEquals(-9467.38, balance("House"));
	}

	/** The number tells which of two loans it is. */
	public void testTwoLoans() {
		loan();
		loan("Car", "D 4712", 6000, "2030-12-31", 6);
		january(rate("03.01."), line("03.01.", PARTNER, "Rate D 4712", "-900"));
		// 6,000.00 - 900.00 + 30.00
		statementOf("Car statement", "D 4712", "01/2031", 30, 5130, null);
		statementOf("Without number", null, "01/2031", 60, 11160, null);
		assertEquals("booked", said("Car statement").substring(0, 6));
		assertEquals("noLoan", said("Without number").substring(0, 6));
		assertEquals(-5130.0, balance("Car"));
		assertEquals(-11160.0, balance("House"));
		// One dossier for the interest of both.
		change(_anna, "d -> i -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#interest`, $i)", dossier("Car"), dossier("House / Zinsen"));
		assertEquals("""
			2031-01-31 Musterbank Darlehen 30.00 = 30.00
			2031-01-31 Interest, calculated, House, Jan 1, 2031 to Jan 31, 2031 60.00 = 90.00""", lines("House / Zinsen"));
	}

	/** A loan in another currency than the account it is paid from is not known by its statements. */
	public void testOtherCurrency() {
		dossiers(_area, List.of("Chalet"));
		change(_anna, "d -> scriniariusAddAccount($d, 'CHF')", dossier("Chalet"));
		change(_anna, "d -> scriniariusAddContract(dossier: $d, partner: 'Musterbank Darlehen', number: 'D 4711', amount: 900, from: dateFormat('yyyy-MM-dd').parse('2031-01-03'), debt: 12000, debtDay: dateFormat('yyyy-MM-dd').parse('2030-12-31'), rate: 6)", dossier("Chalet"));
		assertEquals("CHF", eval(root(), "d -> $d.get(`scriniarius:Dossier#account`).get(`scriniarius:Account#currency`)", dossier("Chalet / Zinsen")));
		statementOf("Statement", "D 4711", QUARTER, 167.38, 9467.38, "EUR");
		assertEquals("noLoan: \"Chalet\" is a loan in another currency.", said("Statement"));
		statementOf("Francs", "D 4711", QUARTER, 167.38, 9467.38, "CHF");
		assertEquals("waits", said("Francs").substring(0, 5));
		assertEquals("", open());
	}

	/** An account without access sees nothing. */
	public void testRights() {
		loan("House", "D 4711", 12000, "2030-12-31", 5);
		quarter();
		TLObject document = statement("Statement", QUARTER, 167.38, 9467.38);
		assertNull(eval(_ben, "d -> scriniariusLoanStatement($d)", document));
		assertEquals("[]", eval(_ben, "d -> scriniariusLoanYears($d)", dossier("House")).toString());
		assertEquals("[]", eval(_ben, "d -> scriniariusInterestDossiers($d)", dossier("House")).toString());
		for (String answer : List.of("Take", "Leave")) {
			try {
				change(_ben, "d -> scriniarius" + answer + "LoanStatement($d)", document);
				fail("No access.");
			} catch (RuntimeException expected) {
				assertEquals("compared", eval(root(), "d -> $d.get(`scriniarius:Document#loanStatement`).get(`tl.model:TLClassifier#name`)", document));
			}
		}
		assertEquals("[House / Zinsen]", eval(_anna, "d -> scriniariusInterestDossiers($d).map(x -> $x.get(`scriniarius:Dossier#path`))", dossier("House")).toString());
	}

	/** The model copies both values, and only what the text states. */
	public void testReading() {
		loan();
		quarter();
		String text = "Darlehen D 4711, Zeitraum 01.01.2031 bis 31.03.2031, Zinsen 167,38 EUR, Restschuld -9.467,38 EUR";
		TLObject document = statementOf("Statement", null, null, null, null, null);
		change(root(), "d -> file -> $d.set(`scriniarius:Document#file`, $file)", document,
			BinaryDataFactory.createBinaryData(text.getBytes(StandardCharsets.UTF_8), "text/plain", "statement.txt"));
		String values = "\"contractNumber\": \"D 4711\", \"periodFrom\": \"2031-01-01\", \"periodUntil\": \"2031-03-31\", \"currency\": \"EUR\", ";
		read(document, text, values + "\"loanInterest\": 167.38, \"remainingDebt\": -9467.38");
		assertBooked();
		assertTrue(ScriptedProvider.requests().get(0).systemPrompt(), ScriptedProvider.requests().get(0).systemPrompt().contains("\n- loanInterest and remainingDebt: "));
		read(document, text, values + "\"loanInterest\": 170, \"remainingDebt\": 9467.38");
		assertEquals("incomplete: To compare it with the loan, this is missing: Loan interest.", said("Statement"));
	}

	private void read(TLObject document, String text, String values) {
		ScriptedProvider.install((request, turn) -> !request.tools().isEmpty() ? Reply.text("Nobody sent it.")
			: Reply.text(request.messages().toString().contains("Nobody sent it.") ? "{\"correspondent\": null, \"tags\": [], \"persons\": []}"
				: "{\"readable\": true, \"title\": \"Statement\", \"kind\": null, \"values\": [], \"numbers\": [], " + values + ", \"text\": \"" + text + "\"}"));
		TLObject sender = (TLObject) document.tValueByName("correspondent");
		Map<?, ?> reading = (Map<?, ?>) FilingFixture.run(root(), "d -> scriniariusRead($d)", document);
		assertNull(String.valueOf(reading.get("error")), reading.get("error"));
		change(root(), "d -> reading -> sender -> { scriniariusFile($d, $reading); $d.set(`scriniarius:Document#correspondent`, $sender); }", document, reading, sender);
	}

	/** A letter proposes the loan with its debt. */
	public void testLetterContract() {
		TLObject document = statement("Statement", "01/2030–12/2030", 800, 12000);
		assertEquals("[12000.0, 2030-12-31]", eval(_anna, "d -> { c = scriniariusLetterContract($d); [$c['debt'], dateFormat('yyyy-MM-dd').format($c['debtDay'])]; }", document).toString());
	}

	// With what else there is

	/** A statement of the bank is deleted: what the lender said cannot be compared any more, until it is back. */
	public void testBankStatementDeleted() {
		loan();
		statement("Statement", QUARTER, 167.38, 9467.38);
		quarter();
		change(_anna, "all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) != 'Statement').sort((d -> $d.get(`scriniarius:Document#documentDate`)).comparator()).toList()[1].delete()");
		assertTrue(said("Statement"), said("Statement").startsWith("waits"));
		assertEquals(2, count("Payment"));
		assertEquals("", open());
		restore();
		assertBooked();
	}

	/** The lender collects the loan and another contract at once. */
	public void testCollectivePayment() {
		loan();
		change(_anna, """
			area -> partner -> scriniariusCreateContract(area: $area, name: "Account fee", partner: $partner, number: "K 12", amount: 5,
			  from: dateFormat("yyyy-MM-dd").parse("2031-01-03"))""", _area, PARTNER);
		january(line("03.01.", PARTNER, "D 4711, K 12", "-905"));
		february(line("03.02.", PARTNER, "D 4711, K 12", "-905"));
		march(line("03.03.", PARTNER, "D 4711, K 12", "-905"));
		statement("Statement", QUARTER, 167.38, 9467.38);
		assertEquals("booked", said("Statement").substring(0, 6));
		assertEquals(-9467.38, balance("House"));
		assertEquals(15.0, balance("Account fee"));
		assertEquals("", open());
	}

	/** A letter announces another amount: the rate stays. */
	public void testLetterWithNewAmount() {
		loan();
		quarter();
		TLObject letter = statementOf("Letter", "D 4711", null, null, null, "EUR");
		change(root(), """
			d -> $d..set(`scriniarius:Document#regularAmount`, 1000)..set(`scriniarius:Document#paymentInterval`, `scriniarius:PaymentInterval#monthly`)
			  ..set(`scriniarius:Document#validFrom`, dateFormat("yyyy-MM-dd").parse("2031-04-01"))..set(`scriniarius:Document#documentDate`, dateFormat("yyyy-MM-dd").parse("2031-03-15"))""", letter);
		assertTrue(open(), open().startsWith("contractChange House"));
		change(_anna, "d -> scriniariusTakeContractChange($d)", dossier("House"));
		add(_anna, _area, statement("01.04.", "30.04.", "3000", line("03.04.", PARTNER, "Rate D 4711", "-1000")));
		// 9,467.38 at 6 %: 47.34
		assertEquals(-8514.72, balance("House"));
		assertEquals("", open());
	}

	/** The lender writes under another name, until both are one correspondent. */
	public void testMergedLender() {
		loan();
		quarter();
		TLObject document = statement("Statement", QUARTER, 167.38, 9467.38);
		change(root(), "d -> $d.set(`scriniarius:Document#correspondent`, new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $d.get(`scriniarius:Document#area`))..set(`scriniarius:Correspondent#name`, 'MB Service'))", document);
		assertEquals(3, count("Payment"));
		change(_anna, "d -> other -> scriniariusMerge($d.get(`scriniarius:Document#correspondent`), $other)", document,
			eval(root(), "n -> all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $n).singleElement()", PARTNER));
		assertBooked();
	}

	/** What the bank said was taken over with a correction, and then the missing payment is found: the correction goes. */
	public void testPaymentFoundAfterTaking() {
		loan();
		january();
		february(line("03.02.", "Somebody Else", "Transfer", "-900"));
		march();
		statement("Statement", QUARTER, 167.38, 9467.38);
		change(_anna, "d -> scriniariusTakeLoanStatement($d)", document("Statement"));
		assertEquals(-9467.38, balance("House"));
		assertTrue(lines("House"), lines("House").contains("orrection"));
		change(_anna, "p -> d -> scriniariusAssignPayment($p, $d.get(`scriniarius:Dossier#account`))", payment("Somebody Else"), dossier("House"));
		assertEquals(-9467.38, balance("House"));
		assertFalse(lines("House"), lines("House").contains("orrection"));
	}

	// Helpers

	private static final String CREATE = """
		area -> name -> partner -> number -> debt -> day -> rate ->
		  scriniariusCreateContract(area: $area, name: $name, partner: $partner, number: $number, amount: 900, from: dateFormat("yyyy-MM-dd").parse("2031-01-03"),
		    debt: $debt, debtDay: if($day == null, null, dateFormat("yyyy-MM-dd").parse($day)), rate: $rate)""";

	private static final String SET_LOAN = """
		d -> rate -> { c = $d.get(`scriniarius:Dossier#contract`);
		  $c.set(`scriniarius:Contract#remainingDebt`, 12000);
		  $c.set(`scriniarius:Contract#debtDay`, dateFormat("yyyy-MM-dd").parse("2030-12-31"));
		  $c.get(`scriniarius:Contract#steps`).firstElement().set(`scriniarius:ContractStep#interestRate`, $rate); }""";

	private void loan() {
		loan("House", "D 4711", 12000, "2030-12-31", 6);
	}

	private void loan(String name, String number, double debt, String day, double rate) {
		change(_anna, CREATE, _area, name, PARTNER, number, Double.valueOf(debt), day, Double.valueOf(rate));
	}

	private TLObject statement(String name, String period, double interest, double debt) {
		return statementOf(name, "D 4711", period, Double.valueOf(interest), Double.valueOf(debt), null);
	}

	private TLObject statementOf(String name, String number, String period, double interest, double debt, String currency) {
		return statementOf(name, number, period, Double.valueOf(interest), Double.valueOf(debt), currency);
	}

	private TLObject statementOf(String name, String number, String period, Double interest, Double debt, String currency) {
		return (TLObject) change(root(), """
			area -> name -> sender -> number -> period -> interest -> debt -> currency -> {
			  known = all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $sender && $c.get(`scriniarius:Correspondent#area`) == $area).firstElement();
			  d = new(`scriniarius:Document`);
			  $d.set(`scriniarius:Document#area`, $area);
			  $d.set(`scriniarius:Document#name`, $name);
			  $d.set(`scriniarius:Document#correspondent`, if($known != null, $known, new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $sender)));
			  $d.set(`scriniarius:Document#contractNumber`, $number);
			  $d.set(`scriniarius:Document#period`, $period);
			  $d.set(`scriniarius:Document#loanInterest`, $interest);
			  $d.set(`scriniarius:Document#remainingDebt`, $debt);
			  $d.set(`scriniarius:Document#currency`, $currency);
			  $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`);
			  $d;
			}""", _area, name, PARTNER, number, period, interest, debt, currency);
	}

	private static Line rate(String day) {
		return line(day, PARTNER, "Rate D 4711", "-900");
	}

	/** Without lines, with the payment of the month. */
	private void january(Line... lines) {
		add(_anna, _area, statement("01.01.", "31.01.", "5000", lines.length == 0 ? new Line[] {rate("03.01.")} : lines));
	}

	private void february(Line... lines) {
		add(_anna, _area, statement("01.02.", "28.02.", "4000", lines.length == 0 ? new Line[] {rate("03.02.")} : lines));
	}

	private void march(Line... lines) {
		add(_anna, _area, statement("01.03.", "31.03.", "3000", lines.length == 0 ? new Line[] {rate("03.03.")} : lines));
	}

	private void quarter() {
		january();
		february();
		march();
	}

	private static BinaryData statement(String from, String to, String opening, Line... lines) {
		return BankSamples.statement(from, to, opening, lines);
	}

	/** Restores the only deleted document. */
	private void restore() {
		change(_anna, "a -> scriniariusRestore(scriniariusDeletedDocuments($a, 10).firstElement())", _area);
	}

	private TLObject interestPayment() {
		return (TLObject) eval(root(), "all(`scriniarius:PostingSource`).filter(s -> $s.get(`scriniarius:PostingSource#rowKey`) == 'loanInterest').singleElement().container().container()");
	}

	private String open() {
		return ((List<?>) english(_anna, "a -> scriniariusOpenItems($a).map(i -> $i['kind'] + ' ' + $i['text'] + ': ' + $i['details'])", _area)).stream()
			.map(String::valueOf).collect(Collectors.joining("\n"));
	}

	/** What the page of the document says about the loan. */
	private String said(String document) {
		return (String) english(_anna, "d -> { s = scriniariusLoanStatement($d); $s['state'] + ': ' + [$s['text'], $s['cause']].filter(t -> $t != null).join(' '); }", document(document));
	}

	private String state(String dossier) {
		return (String) english(_anna, "d -> scriniariusContractState($d, dateFormat('yyyy-MM-dd').parse('2031-03-01'))['text']", dossier(dossier));
	}

	private String years() {
		return eval(_anna, "d -> scriniariusLoanYears($d).map(y -> toString($y['year']) + ': ' + $y['interest'] + ' computed ' + $y['computed'] + ' debt ' + $y['debt'])", dossier("House")).toString();
	}

	private String lines(String dossier) {
		return BankSamples.lines((TLObject) dossier(dossier).tValueByName("account"));
	}

	private Object balance(String dossier) {
		return eval(_anna, "d -> scriniariusAccountBalance($d.get(`scriniarius:Dossier#account`))", dossier(dossier));
	}

	private static TLObject document(String name) {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).singleElement()", name);
	}

	private static TLObject dossier(String path) {
		return Objects.requireNonNull((TLObject) eval(root(), "path -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#path`) == $path).firstElement()", path), path);
	}

	private void assertRefused(String reason, String script, Object... arguments) {
		String before = books();
		try {
			change(_anna, script, arguments);
		} catch (RuntimeException ex) {
			StringBuilder messages = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				messages.append(cause.getMessage()).append('\n');
				if (cause instanceof TopLogicException refusal) {
					for (ResKey text : Arrays.asList(refusal.getErrorKey(), refusal.getDetails())) {
						messages.append(text == null ? "" : Resources.getInstance("en").getString(text)).append('\n');
					}
				}
			}
			assertTrue(messages.toString(), messages.toString().contains(reason));
			assertEquals(before, books());
			return;
		}
		fail("Not refused: " + reason);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestLoans.class, AgentExecutionStore.Module.INSTANCE);
	}

}
