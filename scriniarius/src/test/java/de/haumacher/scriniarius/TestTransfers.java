/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.TestAccounts.assertRefused;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.query.Args;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.TLContextManager;

/**
 * Tests a transfer between two accounts whose bank states it on both: it is one payment in the end, and no line a bank
 * states is lost or there twice, whatever is assigned, split, taken back, deleted or booked again.
 */
public class TestTransfers extends BasicTestCase {

	private static final Line OUT = line("10.01.", "Erika Mustermann", "Savings", "-200");

	private static final Line IN = line("11.01.", "Erika Mustermann", "Savings", "200");

	private static final String LINES_A = "2030-12-31 Opening balance 1000.00 = 1000.00\n2031-01-10 Erika Mustermann -200.00 = 800.00";

	private static final String LINES_B = "2031-01-11 Erika Mustermann 200.00 = 200.00";

	private Person _anna;

	private TLObject _area;

	private TLObject _a;

	private TLObject _b;

	private TLObject _c;

	private TLObject _d;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = account("transfer-test-anna");
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("A", "B", "C", "D"));
		_a = accountOf("A", IBAN);
		_b = accountOf("B", OTHER_IBAN);
		_c = accountOf("C", null);
		_d = accountOf("D", null);
	}

	private static BinaryData ofA(Line... lines) {
		return statement("01.01.", "31.01.", "1000", lines);
	}

	private static BinaryData ofB(Line... lines) {
		int sum = List.of(lines).stream().mapToInt(line -> Integer.parseInt(line.amount())).sum();
		return pdf("2233445577", "01.01.", "31.01.", "0", String.valueOf(sum), lines);
	}

	private void bothStatements() {
		add(_anna, _area, ofA(OUT));
		add(_anna, _area, ofB(IN));
		assertEquals("Nobody has assigned anything.", 2, count("Payment"));
		assertBothLines();
	}

	private void assertBothLines() {
		assertEquals(LINES_A, lines(_a));
		assertEquals(LINES_B, lines(_b));
	}

	/** The two halves, as one payment. */
	private void assertOne(TLObject payment) {
		assertBothLines();
		assertEquals(1, count("Payment"));
		assertEquals(2, count("Posting"));
		assertEquals(2, count("PostingSource"));
		assertEquals("assigned", stateOf(payment));
	}

	// Joining

	/** From either side. Afterwards, the pages of both accounts show it as assigned to the other. */
	public void testFromBothSides() {
		for (boolean fromA : List.of(true, false)) {
			clear();
			bothStatements();
			TLObject source = fromA ? _a : _b;
			TLObject target = fromA ? _b : _a;
			TLObject payment = on(source);
			assign(payment, target);
			assertOne(payment);
			assertSame(payment, on(target));
			assertEquals(List.of(source), sources(payment));

			// Nothing more to do on the page of the one it was assigned to, nor on the other.
			assertContains("assigned to this account already", refusal(payment, dossierOf(target), dossierOf(target)));
			assertContains("assigned to this account already", refusal(payment, dossierOf(target), dossierOf(source)));
			assertContains("The money of the payment comes from this account", refusal(payment, dossierOf(source), dossierOf(target)));
		}
	}

	/** What a person has added to either half is there afterwards; the assigned one wins. */
	public void testKeepsWhatWasAdded() {
		bothStatements();
		TLObject out = on(_a);
		TLObject in = on(_b);
		change(_anna, """
			p -> q -> c -> d -> { $p.set(`scriniarius:Payment#notes`, "For the roof"); $q.set(`scriniarius:Payment#notes`, "Ask Ben");
			  $p.set(`scriniarius:Payment#purpose`, "Roof"); $p.add(`scriniarius:Payment#dossiers`, $c); $q.add(`scriniarius:Payment#dossiers`, $d); }""",
			out, in, dossierOf(_c), dossierOf(_d));
		assign(out, _b);
		assertOne(out);
		assertEquals(List.of("For the roof\nAsk Ben", "Roof", 2.0), eval(_anna, """
			p -> [$p.get(`scriniarius:Payment#notes`), $p.get(`scriniarius:Payment#purpose`), $p.get(`scriniarius:Payment#dossiers`).size()]""", out));
		// The bank values of both accounts.
		assertEquals(2.0, eval(root(), "p -> $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#counterparty`) == 'Erika Mustermann').size()", out));
	}

	/** Not the same amount, or too far away: two payments. */
	public void testNoOtherHalf() {
		add(_anna, _area, ofA(OUT, line("20.01.", "Erika Mustermann", "Savings", "-50")));
		add(_anna, _area, ofB(line("16.01.", "Erika Mustermann", "Savings", "200"), line("20.01.", "Erika Mustermann", "Savings", "49")));
		for (Object payment : payments(_a)) {
			assign((TLObject) payment, _b);
		}
		assertEquals(4, count("Payment"));
	}

	/** Of two, the nearest day wins, then the texts. */
	public void testNearest() {
		add(_anna, _area, ofA(OUT));
		add(_anna, _area, ofB(line("11.01.", "Erika Mustermann", "Holiday", "200"), line("14.01.", "Erika Mustermann", "Savings", "200")));
		assign(on(_a), _b);
		assertEquals(2, count("Payment"));
		assertEquals("The nearest one", List.of(14), openDays(_b));

		clear();
		add(_anna, _area, ofA(OUT));
		add(_anna, _area, ofB(line("11.01.", "Erika Mustermann", "Savings", "200"), line("11.01.", "Max Beispiel", "Present", "200")));
		assign(on(_a), _b);
		assertEquals("Max Beispiel", eval(root(), "b -> scriniariusOpenPayments($b)[0].get(`scriniarius:Payment#payee`)", _area));
	}

	/** Nothing tells which one: refused with both named. Assigning the right one from the other side works. */
	public void testTie() {
		add(_anna, _area, ofA(OUT));
		add(_anna, _area, ofB(line("11.01.", "Max Beispiel", "Present", "200"), line("11.01.", "Hammer Ltd.", "Refund", "200")));
		String before = books();
		assertRefused("Hammer Ltd.", () -> assign(on(_a), _b));
		assertRefused("Max Beispiel", () -> assign(on(_a), _b));
		assertEquals(before, books());

		TLObject right = payment("Hammer Ltd.");
		assign(right, _a);
		assertEquals(2, count("Payment"));
		assertEquals(LINES_A.replace("Erika Mustermann", "Hammer Ltd."), lines(_a));
		assertEquals("open", stateOf(payment("Max Beispiel")));
	}

	/** After a refused change, the next one starts anew. */
	public void testRepeatedAfterRefusal() {
		add(_anna, _area, ofA(OUT));
		add(_anna, _area, ofB(line("11.01.", "Max Beispiel", "Present", "200"), line("11.01.", "Hammer Ltd.", "Refund", "200")));
		TLObject payment = on(_a);
		assertRefused(null, () -> assign(payment, _b));
		change(_anna, "p -> $p.delete()", payment("Max Beispiel"));
		assign(payment, _b);
		assertEquals(1, count("Payment"));
		assertEquals(2, count("PostingSource"));
	}

	/** Several at once, two of them alike. */
	public void testSeveral() {
		add(_anna, _area, ofA(OUT, OUT, line("20.01.", "Erika Mustermann", "Savings", "-50")));
		add(_anna, _area, ofB(IN, IN, line("21.01.", "Erika Mustermann", "Savings", "50")));
		change(_anna, "list -> to -> scriniariusAssignPayments($list, $to)", payments(_a), _b);
		assertEquals(3, count("Payment"));
		assertEquals(6, count("Posting"));
		assertEquals(450.0, balance(_b));
		assertEquals(550.0, balance(_a));
		assertEquals(List.of(), openDays(_b));
	}

	/** Two in one change, each with its own day: neither takes the half of the other. */
	public void testSeveralByDay() {
		add(_anna, _area, ofA(line("10.01.", "Erika Mustermann", "Savings", "-200"), line("12.01.", "Erika Mustermann", "Savings", "-200")));
		add(_anna, _area, ofB(line("12.01.", "Erika Mustermann", "Savings", "200"), line("14.01.", "Erika Mustermann", "Savings", "200")));
		change(_anna, "list -> to -> scriniariusAssignPayments($list, $to)", payments(_a), _b);
		assertEquals(2, count("Payment"));
		assertEquals(400.0, balance(_b));
	}

	/** Both halves are assigned in one change, each to the account of the other. */
	public void testBothInOneChange() {
		bothStatements();
		change(_anna, "p -> q -> a -> b -> { scriniariusAssignPayment($p, $b); scriniariusAssignPayment($q, $a); }", on(_a), on(_b), _a, _b);
		assertOne(on(_a));
	}

	// Taking it apart

	/** Assigned to something else, or not at all: the line on the other account is open again. */
	public void testTakenApart() {
		for (boolean fromA : List.of(true, false)) {
			for (String script : List.of(
				"p -> from -> to -> c -> scriniariusAssignPayment($p, $c)",
				"p -> from -> to -> c -> scriniariusAssignPayment($p, $c, $to)",
				"p -> from -> to -> c -> scriniariusMovePayments([$p], $c.container(), $from.container())",
				"p -> from -> to -> c -> scriniariusMovePayments([$p], $c.container(), $to.container())",
				"p -> from -> to -> c -> scriniariusUnassignPayment($p)",
				"p -> from -> to -> c -> scriniariusReleasePayments([$p], $from.container())",
				"p -> from -> to -> c -> scriniariusReleasePayments([$p], $to.container())",
				"p -> from -> to -> c -> $p.set(`scriniarius:Payment#postings`, $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#account`) == $from))",
				"p -> from -> to -> c -> $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#account`) == $to).foreach(x -> $x.delete())")) {
				clear();
				TLObject source = fromA ? _a : _b;
				TLObject target = fromA ? _b : _a;
				bothStatements();
				TLObject payment = on(source);
				assign(payment, target);
				change(_anna, script, payment, source, target, _c);
				assertBothLines();
				assertEquals(script, 2, count("Payment"));
				assertEquals(script, 2, count("PostingSource"));
				boolean assigned = script.contains("$c)") || script.contains("$c,") || script.contains("$c.");
				assertEquals(script, assigned ? "assigned" : "open", stateOf(payment));
				assertEquals(script, assigned ? (fromA ? 200.0 : -200.0) : 0.0, balance(_c));
				TLObject other = on(target);
				assertEquals(script, "open", stateOf(other));
				assertEquals(List.of(target), sources(other));

				// And back.
				change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", payment, target);
				assertOne(payment);
				assertEquals(0.0, balance(_c));
			}
		}
	}

	/** A part of a split is the other half; it stays when only the others change. */
	public void testSplit() {
		add(_anna, _area, ofA(line("10.01.", "Erika Mustermann", "Savings", "-300")));
		add(_anna, _area, ofB(IN));
		TLObject payment = on(_a);
		split(payment, _b, 200, _c, 100);
		assertEquals(1, count("Payment"));
		assertEquals(LINES_B, lines(_b));

		// The other part moves, and even to the same account.
		change(_anna, "p -> to -> from -> scriniariusAssignPayment($p, $to, $from)", payment, _d, _c);
		assertEquals(1, count("Payment"));
		assertEquals(100.0, balance(_d));
		change(_anna, "p -> to -> from -> scriniariusAssignPayment($p, $to, $from)", payment, _b, _d);
		assertEquals(1, count("Payment"));
		assertEquals(300.0, booked(_b));
		assertEquals(2, count("PostingSource"));

		// The part of the bank gets another amount: it is its own again.
		split(payment, _b, 150, _c, 150);
		assertEquals(2, count("Payment"));
		assertEquals(350.0, booked(_b));
		assertEquals(1, ((List<?>) eval(_anna, "a -> scriniariusOpenPayments($a)", _area)).size());

		split(payment, _b, 200, _c, 100);
		assertEquals(1, count("Payment"));
		change(_anna, "p -> to -> scriniariusUndoSplit($p, $to)", payment, _c);
		assertEquals(2, count("Payment"));
		assertEquals(300.0, balance(_c));
		assertEquals(LINES_B, lines(_b));
	}

	/** The amount and the account of a line a bank states stay. */
	public void testStatedValues() {
		bothStatements();
		TLObject payment = on(_a);
		String before = books();
		assertRefused("states this line", () -> change(_anna, "p -> $p.get(`scriniarius:Payment#postings`)[0].set(`scriniarius:Posting#amount`, -10)", payment));
		assertRefused("states this line", () -> change(_anna, "p -> c -> $p.get(`scriniarius:Payment#postings`)[0].set(`scriniarius:Posting#account`, $c)", payment, _c));
		assertRefused("states this line", () -> change(_anna, "p -> scriniariusChangePayment($p, 10, false)", payment));
		assertEquals(before, books());
		change(_anna, "p -> scriniariusChangePayment($p, 200, false)", payment);
	}

	/** Deleting the only posting by a script leaves the line, deleting the payment does not. */
	public void testPostingDeleted() {
		bothStatements();
		change(_anna, "p -> $p.get(`scriniarius:Payment#postings`)[0].delete()", on(_a));
		assertBothLines();
		assertEquals(2, count("Payment"));
	}

	/** The invoice moves to another dossier: what the bank states does not follow it. */
	public void testInvoiceMoves() {
		bothStatements();
		TLObject payment = on(_a);
		assign(payment, _b);
		TLObject invoice = document(_area, january(), dossierOf(_b));
		change(_anna, "p -> i -> $p.set(`scriniarius:Payment#invoice`, $i)", payment, invoice);
		change(_anna, "i -> d -> $i.set(`scriniarius:Document#dossiers`, [$d])", invoice, dossierOf(_c));
		assertOne(payment);
	}

	private static BinaryData january() {
		return pdf("2233445588", "01.01.", "31.01.", "0", "0");
	}

	// Documents and accounts

	/** Each statement deleted, restored and booked again. */
	public void testStatementDeleted() {
		for (boolean assignedFromA : List.of(true, false)) {
			for (boolean deleteA : List.of(true, false)) {
				clear();
				TLObject first = add(_anna, _area, ofA(OUT));
				TLObject second = add(_anna, _area, ofB(IN));
				TLObject payment = on(assignedFromA ? _a : _b);
				assign(payment, assignedFromA ? _b : _a);
				assertOne(payment);
				book(_anna, first);
				book(_anna, second);
				assertOne(payment);

				change(_anna, "d -> $d.delete()", deleteA ? first : second);
				assertEquals("The assignment is of a person.", 1, count("Payment"));
				assertEquals(1, count("PostingSource"));
				assertEquals(200.0, balance(_b));
				change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
				assertOne(on(_a));

				TLObject restored = (TLObject) eval(root(), """
					a -> $a.referers(`scriniarius:Posting#account`)[0].get(`scriniarius:Posting#sources`)[0].get(`scriniarius:PostingSource#document`)""", deleteA ? _a : _b);
				change(_anna, "d -> $d.delete()", restored);
				add(_anna, _area, deleteA ? ofA(OUT) : ofB(IN));
				assertOne(on(_a));
			}
		}
	}

	/** Each account deleted and made again: the documents bring their lines back, and it is still one payment. */
	public void testAccountDeleted() {
		for (boolean assignedFromA : List.of(true, false)) {
			for (boolean deleteA : List.of(true, false)) {
				clear();
				bothStatements();
				TLObject payment = on(assignedFromA ? _a : _b);
				assign(payment, assignedFromA ? _b : _a);
				change(_anna, "a -> $a.delete()", deleteA ? _a : _b);
				assertEquals(1, count("Payment"));
				assertEquals("open", stateOf(payment));
				assertEquals(List.of(deleteA ? _b : _a), sources(payment));

				if (deleteA) {
					_a = accountOf("A", IBAN);
				} else {
					_b = accountOf("B", OTHER_IBAN);
				}
				assertOne(payment);
			}
		}
	}

	/** While the account is away, the rest is assigned to something else: the line comes back as a payment of its own. */
	public void testAccountDeletedAndAssigned() {
		bothStatements();
		TLObject payment = on(_a);
		assign(payment, _b);
		change(_anna, "a -> $a.delete()", _a);
		assign(payment, _c);
		_a = accountOf("A", IBAN);
		assertBothLines();
		assertEquals(2, count("Payment"));
		assertEquals("open", stateOf(on(_a)));
		assertEquals(-200.0, balance(_c));
	}

	/** The documents of an account are booked in any order, before and after it was deleted: the result is the same. */
	public void testOrders() {
		Line salary = line("05.01.", "Example Works Ltd.", "Salary January", "2000");
		Line rent = line("20.01.", "Erika Beispiel Hausverwaltung", "Rent of the flat January", "-700");
		Line again = line("20.01.", "Erika Beispiel Hausverwaltung", "Rent of the flat January", "-700");
		List<BinaryData> files = List.of(ofA(salary, rent, again), export("25.01.", "01.01.", "24.01.", "1600", salary, rent, again),
			export("31.01.", "02.01.", "31.01.", "1600", salary, rent, again));
		for (List<Integer> order : List.of(List.of(0, 1, 2), List.of(0, 2, 1), List.of(1, 0, 2), List.of(1, 2, 0), List.of(2, 0, 1), List.of(2, 1, 0))) {
			for (int before = 1; before <= 3; before++) {
				clear();
				for (int n = 0; n < 3; n++) {
					if (n == before) {
						deleteA();
					}
					add(_anna, _area, files.get(order.get(n)));
					if (n == 0) {
						TLObject first = (TLObject) eval(root(), "a -> scriniariusOpenPayments($a).filter(p -> scriniariusPaymentTotal($p) == 700).firstElement()", _area);
						assign(first, _c);
					}
				}
				if (before == 3) {
					deleteA();
				}
				_a = accountOf("A", IBAN);
				String what = order + ", deleted after " + before;
				assertEquals(what, """
					2030-12-31 Opening balance 1000.00 = 1000.00
					2031-01-05 Example Works Ltd. 2000.00 = 3000.00
					2031-01-20 Erika Beispiel Hausverwaltung -700.00 = 2300.00
					2031-01-20 Erika Beispiel Hausverwaltung -700.00 = 1600.00""", lines(_a));
				assertEquals(what, 3, count("Payment"));
				assertEquals(what, 9, count("PostingSource"));
				assertEquals(what, 700.0, balance(_c));
				assertEquals(what, 0, eval(root(), "all(`scriniarius:Payment`).flatMap(p -> $p.get(`scriniarius:Payment#formerSources`)).size()") instanceof Number n ? n.intValue() : -1);
			}
		}
	}

	private void deleteA() {
		change(_anna, "a -> $a.delete()", _a);
	}

	// At the same time

	/** Two documents of one account in two transactions: the second one fails, and is right when it is repeated. */
	public void testTwoDocumentsAtOnce() {
		TLObject first = document(_area, ofA(OUT));
		TLObject second = document(_area, export("31.01.", "01.01.", "31.01.", "800", OUT));
		assertConflict("d -> scriniariusImportBankDocument($d)", List.of(first), () -> book(_anna, second));
		assertEquals(1, count("Payment"));
		book(_anna, first);
		assertEquals(LINES_A, lines(_a));
		assertEquals(1, count("Payment"));
	}

	/** An account gets its IBAN while a document that states it is booked, in both orders. */
	public void testIbanAtOnce() {
		change(_anna, "a -> $a.set(`scriniarius:Account#iban`, null)", _a);
		TLObject document = document(_area, ofA(OUT));
		String iban = "a -> x -> $a.set(`scriniarius:Account#iban`, $x)";
		assertConflict("d -> scriniariusImportBankDocument($d)", List.of(document), () -> change(_anna, iban, _a, IBAN));
		book(_anna, document);
		assertEquals(LINES_A, lines(_a));

		clear();
		change(_anna, "a -> $a.set(`scriniarius:Account#iban`, null)", _a);
		TLObject other = document(_area, ofA(OUT));
		assertConflict(iban, List.of(_a, IBAN), () -> book(_anna, other));
		change(_anna, iban, _a, IBAN);
		assertEquals(LINES_A, lines(_a));
		assertEquals("booked", state(other));

		// The account itself is new.
		clear();
		change(_anna, "a -> $a.delete()", _a);
		TLObject third = document(_area, ofA(OUT));
		String add = "d -> x -> scriniariusAddAccount($d)..set(`scriniarius:Account#iban`, $x)";
		assertConflict(add, List.of(dossier("A"), IBAN), () -> book(_anna, third));
		_a = accountOf("A", IBAN);
		assertEquals(LINES_A, lines(_a));
	}

	/** A person assigns the transfer while the statement of the other account is booked. */
	public void testAssignedAtOnce() {
		add(_anna, _area, ofA(OUT));
		TLObject payment = on(_a);
		TLObject second = document(_area, ofB(IN));
		assertConflict("p -> to -> scriniariusAssignPayment($p, $to)", List.of(payment, _b), () -> book(_anna, second));
		assign(payment, _b);
		assertOne(payment);
	}

	/** Runs the script, but before its commit another thread makes its change: the commit must fail. */
	private void assertConflict(String script, List<?> arguments, Runnable other) {
		QueryExecutor executor = compile(script);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		try {
			TLContextManager.inPersonContext(_anna, () -> {
				try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
					executor.executeWith(executor.context(), Args.some(arguments.toArray()));
					Thread thread = new Thread(() -> {
						try {
							ThreadContext.inSystemContext(TestTransfers.class, () -> other.run());
						} catch (Throwable ex) {
							failure.set(ex);
						}
					});
					thread.start();
					try {
						thread.join();
					} catch (InterruptedException ex) {
						throw new AssertionError(ex);
					}
					tx.commit();
				}
				return null;
			});
		} catch (RuntimeException ex) {
			assertNull(String.valueOf(failure.get()), failure.get());
			boolean conflict = false;
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				conflict |= cause.getClass().getSimpleName().equals("MergeConflictException");
			}
			assertTrue(ex.toString(), conflict);
			return;
		}
		fail("Both commits have succeeded.");
	}

	/** A joined payment that is deleted takes both lines along. If somebody has the documents read again, both come back, once. */
	public void testJoinedPaymentDeleted() {
		TLObject first = add(_anna, _area, ofA(OUT));
		TLObject second = add(_anna, _area, ofB(IN));
		assign(on(_a), _b);
		change(_anna, "p -> $p.delete()", on(_a));
		assertEquals(0, count("Payment"));
		assertEquals(0, count("PostingSource"));
		assertEquals("The balance is still that of the bank.", 800.0, balance(_a));
		assertEquals(200.0, balance(_b));

		book(_anna, first);
		book(_anna, second);
		assertEquals("Nobody has asked for that.", 0, count("Payment"));
		for (int n = 0; n < 2; n++) {
			for (TLObject document : List.of(first, second)) {
				change(_anna, "d -> $d.set(`scriniarius:Document#readWithDeleted`, true)", document);
				book(_anna, document);
			}
			assertBothLines();
			assertEquals(2, count("Payment"));
		}
		assign(on(_b), _a);
		assertOne(on(_a));
		book(_anna, second);
		book(_anna, first);
		assertOne(on(_b));
	}

	// Helpers

	private void clear() {
		clearArchive();
		try {
			setUp();
		} catch (Exception ex) {
			throw new AssertionError(ex);
		}
	}

	private void assign(TLObject payment, TLObject account) {
		change(_anna, "p -> to -> scriniariusAssignPayment($p, $to)", payment, account);
	}

	private void split(TLObject payment, TLObject first, double one, TLObject second, double two) {
		change(_anna, "p -> a -> x -> b -> y -> scriniariusSplitPayment($p, [{'account': $a, 'amount': $x}, {'account': $b, 'amount': $y}])", payment, first, one,
			second, two);
	}

	private String refusal(TLObject payment, TLObject to, TLObject from) {
		return String.valueOf(english(_anna, "p -> to -> from -> toString(scriniariusMovePaymentsRefusal([$p], $to, $from))", payment, to, from));
	}

	private static List<?> payments(TLObject account) {
		return List.copyOf((Collection<?>) eval(root(), "a -> $a.referers(`scriniarius:Posting#account`).map(p -> $p.container()).toSet().toList()", account));
	}

	/** The only payment on the account. */
	private static TLObject on(TLObject account) {
		List<?> payments = payments(account);
		assertEquals(1, payments.size());
		return (TLObject) payments.get(0);
	}

	private static Object sources(TLObject payment) {
		return eval(root(), "p -> scriniariusSources([$p])", payment);
	}

	/** The days of the open payments on the account. */
	private static List<?> openDays(TLObject account) {
		return ((List<?>) eval(root(), """
			a -> $a.referers(`scriniarius:Posting#account`).map(p -> $p.container()).filter(p -> scriniariusOpenAmount($p) != 0)
			  .map(p -> dateFormat("d").format($p.get(`scriniarius:Payment#date`))).toList()""", account)).stream().map(day -> Integer.valueOf((String) day)).toList();
	}

	private static Object stateOf(TLObject payment) {
		return eval(root(), "p -> $p.get(`scriniarius:Payment#state`).get(`tl.model:TLClassifier#name`)", payment);
	}

	private static Object balance(TLObject account) {
		return eval(root(), "a -> scriniariusAccountBalance($a)", account);
	}

	/** The sum of the postings, without what is calculated because the statement says otherwise. */
	private static Object booked(TLObject account) {
		return eval(root(), "a -> scriniariusSumOfAmounts($a.referers(`scriniarius:Posting#account`).map(p -> $p.get(`scriniarius:Posting#amount`)).toList())", account);
	}

	private static TLObject dossierOf(TLObject account) {
		return account.tContainer();
	}

	private static TLObject dossier(String name) {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement()", name);
	}

	private TLObject accountOf(String dossier, String iban) {
		return (TLObject) change(_anna, "d -> iban -> scriniariusAddAccount($d)..set(`scriniarius:Account#iban`, $iban)", dossier(dossier), iban);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestTransfers.class);
	}

}
