/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * Tests what follows from letters about contracts: a contract that is not entered, a new amount, an end, the annual bill and the
 * credit. What is said about them is tested without a database in
 * {@link de.haumacher.scriniarius.account.TestContractLetters} and
 * {@link de.haumacher.scriniarius.account.TestAdvancePayments}.
 */
public class TestContractDocuments extends BasicTestCase {

	private static final String PARTNER = "Musterstrom GmbH";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("contract-documents-test-anna");
		_ben = FilingFixture.account("contract-documents-test-ben");
		clear();
	}

	private void clear() {
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Giro", "Home", "Home / Letters"));
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", dossier("Giro"), IBAN);
	}

	// A contract that is not entered

	/** The letter first or the payments first: the same is proposed, created and booked. */
	public void testNewContract() {
		Runnable letter = () -> letter("Welcome", "2030-12-20", "number", "V 4711", "regular", 95, "from", "2031-01-01", "dossier", "Home");
		Runnable payments = () -> {
			january(power("03.01.", "95"));
			february(power("03.02.", "95"));
		};
		for (List<Runnable> order : List.of(List.of(letter, payments), List.of(payments, letter))) {
			clear();
			order.forEach(Runnable::run);
			assertEquals("newContract Musterstrom GmbH: 95.00 EUR per month · V 4711 · Welcome", open("newContract"));
			assertEquals("Nothing exists before.", 3.0, eval(root(), "all(`scriniarius:Dossier`).size()"));
			assertEquals("[Musterstrom GmbH, V 4711, 95, EUR, monthly, 2031-01-01, null, Musterstrom V 4711, Home, [Welcome]]", proposal("Welcome"));
			create("Welcome");
			assertEquals("", open(null));
			assertEquals("The letter lies with the contract, no longer above it.", "[Home / Musterstrom V 4711]", dossiersOf("Welcome"));
			assertEquals("[95 2031-01-01 monthly]", steps());
			assertEquals(190.0, balance("Home / Musterstrom V 4711"));
		}
	}

	/** Two letters about one contract are one question, with the values of the newest. */
	public void testDuplicateLetter() {
		letter("First", "2030-12-20", "number", "V 4711", "regular", 95);
		letter("Second", "2031-01-20", "number", "V-4711", "regular", 97);
		assertEquals("newContract Musterstrom GmbH: 97.00 EUR per month · V-4711 · Second", open(null));
		assertEquals("[Second, First]", String.valueOf(((List<?>) letterContract("First").get("documents")).stream().map(d -> ((TLObject) d).tValueByName("name")).toList()));
		create("First");
		assertEquals("", open(null));
		assertEquals("[Musterstrom V-4711]", dossiersOf("First"));
		assertEquals("[Musterstrom V-4711]", dossiersOf("Second"));
	}

	/** A person wants none: the next letter about it does not ask again, one about another does. */
	public void testNoContract() {
		TLObject first = letter("First", "2030-12-20", "number", "V 4711", "regular", 95);
		change(_anna, "d -> scriniariusNoContract($d)", first);
		assertEquals("", open(null));
		letter("Second", "2031-01-20", "number", "V 4711", "regular", 97);
		assertEquals("", open(null));
		// Read again with another value.
		change(_anna, "d -> $d.set(`scriniarius:Document#regularAmount`, 99)", first);
		assertEquals("", open(null));
		letter("Third", "2031-01-20", "number", "V 4712", "regular", 60);
		assertEquals("newContract Musterstrom GmbH: 60.00 EUR per month · V 4712 · Third", open(null));
		assertFails("d -> scriniariusNoContract($d)", first);
		// A person changes their mind.
		create("First");
		assertEquals("[Musterstrom V 4711]", dossiersOf("First"));
	}

	/** The contract is there already, created by hand: a letter that agrees asks nothing, also one without a number. */
	public void testContractFirst() {
		contract("Power", "V 4711", 95, "2031-01-03");
		letter("With number", "2031-01-20", "number", "v4711", "regular", 95);
		letter("Without number", "2031-01-20", "regular", 95);
		letter("Per year", "2031-01-20", "regular", 1140, "interval", "yearly");
		assertEquals("", open(null));
		contract("Water", "V 4712", 60, "2031-01-03");
		letter("Of one of the two", "2031-02-20", "regular", 97);
		assertEquals("", open(null));
		letter("In the dossier", "2031-02-21", "regular", 61, "dossier", "Water");
		assertEquals("contractChange Water: New amount from Mar 3, 2031: 61.00 EUR per month. Until then, 60.00 EUR per month.", open(null));
	}

	/** Without any account, the item is there as well, and the contract gets the currency of the letter. */
	public void testAreaWithoutAccounts() {
		TLObject ben = area("Home of Ben", _ben);
		TLObject letter = letterIn(ben, "Rent", "2030-12-20", "regular", 800, "currency", "CHF");
		assertEquals(1.0, eval(_ben, "a -> scriniariusOpenItemCount($a)", ben));
		assertEquals("Not in another area.", "", open(null));
		change(_ben, CREATE, letter);
		assertEquals(0.0, eval(_ben, "a -> scriniariusOpenItemCount($a)", ben));
		assertEquals("CHF", eval(root(), "d -> $d.get(`scriniarius:Document#dossiers`).singleElement().get(`scriniarius:Dossier#account`).get(`scriniarius:Account#currency`)", letter));
	}

	/** The letters that were filed above the contract by themselves follow. One a person has put there stays. */
	public void testEarlierLetters() {
		letter("Older", "2030-10-20");
		mark(_area, "Home", null, PARTNER);
		letter("By hand", "2030-10-21", "dossier", "Home");
		change(root(), """
			none -> all(`scriniarius:Document`).foreach(d -> { $d.set(`scriniarius:Document#fullText`, "Musterstrom GmbH V 4711");
			  $d.set(`scriniarius:Document#numbers`, [new(`scriniarius:DocumentNumber`, $d)..set(`scriniarius:DocumentNumber#number`, "V 4711")..set(`scriniarius:DocumentNumber#label`, "Contract")]); })""",
			(Object) null);
		change(root(), "none -> all(`scriniarius:Document`).foreach(d -> scriniariusPlace($d))", (Object) null);
		assertEquals("[Home]", dossiersOf("Older"));
		letter("New", "2030-12-20", "number", "V 4711", "regular", 95, "dossier", "Home");
		TLObject dossier = create("New");
		change(_anna, "d -> scriniariusFileForContract($d)", dossier);
		assertEquals("[Home / Musterstrom V 4711]", dossiersOf("Older"));
		assertEquals("[Home]", dossiersOf("By hand"));
	}

	/** Every document can be the beginning of a contract, also one that was read before letters were looked at. */
	public void testFromAnyDocument() {
		TLObject old = letter("Old", "2030-12-20", "amount", 95);
		change(root(), """
			d -> $d.set(`scriniarius:Document#numbers`, [new(`scriniarius:DocumentNumber`, $d)..set(`scriniarius:DocumentNumber#number`, "K 1")..set(`scriniarius:DocumentNumber#label`, "Customer"),
			  new(`scriniarius:DocumentNumber`, $d)..set(`scriniarius:DocumentNumber#number`, "V 4711")..set(`scriniarius:DocumentNumber#label`, "Vertragsnummer")])""", old);
		assertEquals("", open(null));
		assertEquals("[Musterstrom GmbH, V 4711, 95, EUR, null, 2030-12-20, null, Musterstrom V 4711, null, [Old]]", proposal("Old"));
		assertEquals(Boolean.FALSE, letterContract("Old").get("asked"));
		create("Old");
		assertEquals("[Musterstrom V 4711]", dossiersOf("Old"));
		assertNotNull("There is one now.", letterContract("Old").get("contract"));
	}

	/** What an update finds is no question. */
	public void testFormerDocuments() {
		TLObject bill = letter("Bill", "2030-12-20", "amount", 60, "total", 1200);
		TLObject credit = letter("Credit", "2030-12-20", "amount", 60);
		change(root(), "d -> $d.set(`scriniarius:Document#advancePayments`, null)", bill);
		change(root(), "d -> $d.set(`scriniarius:Document#invoiceData`, '{\"numbers\": [{\"kind\": \"creditNote\", \"number\": \"1\"}]}')", credit);
		change(root(), "none -> all(`scriniarius:Kind`).delete()", (Object) null);
		formerKinds();
		TLObject policy = letter("Policy", "2030-12-20", "kind", "Insurance policy", "Premium", 50, "Payment interval", "vierteljährlich");
		TLObject unclear = letter("Unclear", "2030-12-20", "kind", "Insurance policy", "Payment interval", "nach Absprache");
		for (int time = 0; time < 2; time++) {
			startupActions();
			assertEquals("former", state(bill, "advancePayments"));
			assertEquals(Boolean.TRUE, credit.tValueByName("credit"));
			assertFalse(Boolean.TRUE.equals(bill.tValueByName("credit")));
			assertEquals(50.0, policy.tValueByName("regularAmount"));
			assertEquals("quarterly", state(policy, "paymentInterval"));
			assertEquals("former", state(policy, "contractLetter"));
			assertEquals("[]", policy.tValueByName("values").toString());
			assertNull(unclear.tValueByName("paymentInterval"));
			assertEquals(1, ((Collection<?>) unclear.tValueByName("values")).size());
			assertNull(eval(root(), "scriniariusValueNamed(scriniariusKindNamed('Insurance policy'), 'Premium')"));
			assertNotNull(eval(root(), "scriniariusValueNamed(scriniariusKindNamed('Insurance policy'), 'Start')"));
			assertEquals("", open(null));
		}
	}

	/** A value an administrator has given another name is theirs, with what documents have of it. */
	public void testRenamedValue() {
		change(root(), "none -> all(`scriniarius:Kind`).delete()", (Object) null);
		formerKinds();
		TLObject policy = letter("Policy", "2030-12-20", "kind", "Insurance policy", "Premium", 50);
		change(root(), "scriniariusValueNamed(scriniariusKindNamed('Insurance policy'), 'Premium').set(`scriniarius:KindValue#name`, #('Mein Beitrag'@de, 'My premium'@en))");
		startupActions();
		assertNotNull(eval(root(), "scriniariusValueNamed(scriniariusKindNamed('Insurance policy'), 'My premium')"));
		assertEquals(1, ((Collection<?>) policy.tValueByName("values")).size());
		assertNull(policy.tValueByName("regularAmount"));
	}

	// A new amount

	/** One debit for two contracts, one of which got more expensive: the answer to the letter splits the payment that waits. */
	public void testNewAmountInDebitForSeveral() {
		contract("Power", "V 4711", 95, "2031-01-03");
		contract("Water", "W 12", 60, "2031-01-03");
		january(line("03.01.", PARTNER, "Verträge V 4711, W 12", "-155"));
		february(line("03.02.", PARTNER, "Verträge V 4711, W 12", "-157"));
		assertEquals("payment", open(null).split(" ")[0]);
		letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97, "from", "2031-02-01");
		assertEquals(2, open(null).split("\n").length);
		change(_anna, "d -> scriniariusTakeContractChange($d)", dossier("Power"));
		assertEquals("", open(null));
		assertEquals(192.0, balance("Power"));
		assertEquals(120.0, balance("Water"));
	}

	/** Two increases announced one after the other are asked one after the other, in whatever order the letters are added. */
	public void testTwoIncreases() {
		contract("Power", "V 4711", 95, "2031-01-03");
		letter("Second", "2031-02-20", "number", "V 4711", "regular", 99, "from", "2031-04-01");
		letter("First", "2031-01-20", "number", "V 4711", "regular", 97, "from", "2031-02-01");
		change(_anna, "d -> scriniariusTakeContractChange($d)", dossier("Power"));
		assertTrue(open(null), open(null).startsWith("contractChange Power: New amount from Apr 3, 2031: 99.00 EUR"));
		change(_anna, "d -> scriniariusTakeContractChange($d)", dossier("Power"));
		assertEquals("", open(null));
		assertEquals("[95 2031-01-03 monthly, 97 2031-02-03 monthly, 99 2031-04-03 monthly]", steps());
	}

	/** The sender of the letter is written in another way: a new contract is proposed only until both are one correspondent. */
	public void testMergedPartner() {
		contract("Power", "V 4711", 95, "2031-01-03");
		TLObject letter = letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97, "from", "2031-02-01");
		change(root(), "d -> $d.set(`scriniarius:Document#correspondent`, new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $d.get(`scriniarius:Document#area`))..set(`scriniarius:Correspondent#name`, 'MUSTERSTROM Vertrieb'))", letter);
		assertTrue(open(null), open(null).startsWith("newContract MUSTERSTROM Vertrieb"));
		change(_anna, "d -> all -> scriniariusMerge($d.get(`scriniarius:Document#correspondent`), $all)", letter,
			eval(root(), "n -> all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $n).singleElement()", PARTNER));
		assertTrue(open(null), open(null).startsWith("contractChange Power: New amount from Feb 3, 2031"));
	}

	/** The contract goes: what the letter says is that of a contract that is not entered, unless it was answered. */
	public void testDeletedContract() {
		contract("Power", "V 4711", 95, "2031-01-03");
		letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97, "from", "2031-02-01");
		change(_anna, "d -> scriniariusRemoveContract($d)", dossier("Power"));
		assertTrue(open(null), open(null).startsWith("newContract Musterstrom GmbH: 97.00 EUR"));
		change(_anna, "d -> scriniariusNoContract($d)", document("Increase"));
		assertEquals("", open(null));
		contract("Power again", "V 4711", 97, "2031-02-03");
		assertEquals("", open(null));
	}

	/** Until its day, the old amount is expected. */
	public void testNewAmount() {
		contract("Power", "V 4711", 95, "2031-01-03");
		TLObject letter = letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97, "from", "2031-03-01");
		assertEquals("contractChange Power: New amount from Mar 3, 2031: 97.00 EUR per month. Until then, 95.00 EUR per month.", open(null));
		change(_anna, "d -> scriniariusTakeContractChange($d)", dossier("Power"));
		assertEquals("", open(null));
		assertEquals("[95 2031-01-03 monthly, 97 2031-03-03 monthly]", steps());
		january(power("03.01.", "95"));
		february(power("03.02.", "95"));
		march(power("03.03.", "97"));
		assertEquals("", open(null));
		assertFails("d -> scriniariusTakeContractChange($d)", dossier("Power"));
		// Read again, first with the same values, then with another one.
		change(_anna, "d -> $d.set(`scriniarius:Document#regularAmount`, 97.0)", letter);
		assertEquals("settled", state(letter, "contractLetter"));
		change(_anna, "d -> $d.set(`scriniarius:Document#regularAmount`, 98)", letter);
		assertEquals("contractChange Power: New amount from Mar 3, 2031: 98.00 EUR per month. Until then, 97.00 EUR per month.", open(null));
	}

	/** The debit has the new amount before anybody has answered: one question that says both. */
	public void testNewAmountPaid() {
		Runnable letter = () -> letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97, "from", "2031-02-01");
		Runnable payments = () -> {
			january(power("03.01.", "95"));
			february(power("03.02.", "97"));
		};
		for (List<Runnable> order : List.of(List.of(letter, payments), List.of(payments, letter))) {
			for (String answer : List.of("scriniariusTakeContractChange", "scriniariusKeepContract")) {
				clear();
				contract("Power", "V 4711", 95, "2031-01-03");
				order.forEach(Runnable::run);
				assertEquals("contractChange Power: New amount from Feb 3, 2031: 97.00 EUR per month. Until then, 95.00 EUR per month. On Feb 3, 2031, 97.00 EUR were paid already.", open(null));
				change(_anna, "d -> " + answer + "($d)", dossier("Power"));
				assertEquals("", open(null));
				assertEquals(answer.contains("Take") ? "[95 2031-01-03 monthly, 97 2031-02-03 monthly]" : "[95 2031-01-03 monthly]", steps());
				letter("The same again", "2031-01-25", "number", "V 4711", "regular", 97, "from", "2031-02-01");
				assertEquals("", open(null));
			}
		}
	}

	/** The payment was answered before the letter came. */
	public void testPaymentAnsweredFirst() {
		contract("Power", "V 4711", 95, "2031-01-03");
		january(power("03.01.", "95"));
		february(power("03.02.", "97"));
		change(_anna, "d -> scriniariusTakeNewAmount($d, scriniariusContractDifference($d)['payment'])", dossier("Power"));
		letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97, "from", "2031-02-01");
		assertEquals("", open(null));
	}

	public void testNoQuestion() {
		contract("Power", "V 4711", 95, "2031-01-03");
		letter("Older", "2030-06-20", "number", "V 4711", "regular", 90, "from", "2030-07-01");
		letter("Foreign", "2031-01-20", "number", "V 4711", "regular", 97, "currency", "CHF");
		TLObject duplicate = letter("Duplicate", "2031-01-20", "number", "V 4711", "regular", 97);
		change(root(), "d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#duplicate`)", duplicate);
		assertEquals("", open(null));
		change(root(), "d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)", duplicate);
		assertTrue(open(null), open(null).startsWith("contractChange"));
	}

	public void testEnd() {
		contract("Power", "V 4711", 95, "2031-01-03");
		letter("Notice", "2031-01-20", "number", "V 4711", "end", "2031-02-28");
		assertEquals("contractChange Power: Ends on Feb 28, 2031.", open(null));
		change(_anna, "d -> scriniariusTakeContractChange($d)", dossier("Power"));
		assertEquals("", open(null));
		assertEquals("2031-02-28", eval(root(), "d -> dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#end`))", dossier("Power")));
	}

	/** Deleted and restored, a letter that was answered does not ask again, and one that was not does. */
	public void testRestored() {
		contract("Power", "V 4711", 95, "2031-01-03");
		TLObject letter = letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97);
		String asked = open(null);
		for (boolean isAnswered : List.of(false, true)) {
			if (isAnswered) {
				change(_anna, "d -> scriniariusKeepContract($d)", dossier("Power"));
			}
			change(_anna, "none -> all(`scriniarius:Document`).foreach(d -> $d.delete())", (Object) null);
			assertEquals("", open(null));
			change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
			assertEquals(isAnswered ? "" : asked, open(null));
		}
		assertFalse(letter.tValid());
	}

	/** In another area, the letter is compared with the contracts there. */
	public void testMoved() {
		TLObject other = area("Office of Anna", _anna);
		contract("Power", "V 4711", 95, "2031-01-03");
		TLObject letter = letter("Increase", "2031-01-20", "number", "V 4711", "regular", 97);
		change(_anna, "d -> a -> $d.set(`scriniarius:Document#area`, $a)", letter, other);
		assertEquals("", open(null));
		// The correspondent stays in the former area.
		change(_anna, "d -> a -> name -> $d.set(`scriniarius:Document#correspondent`, new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $a)..set(`scriniarius:Correspondent#name`, $name))",
			letter, other, PARTNER);
		TLObject before = _area;
		_area = other;
		assertEquals("newContract Musterstrom GmbH: 97.00 EUR per month · V 4711 · Increase", open(null));
		_area = before;
	}

	// The annual bill

	/** Only what is left is to be paid. The advance payments agree with what was paid, whichever came first. */
	public void testBill() {
		Runnable bill = () -> letter("Bill", "2031-03-05", "number", "V 4711", "amount", 60, "total", 250, "period", "01/2031–02/2031", "invoice", "RE-77", "dossier", "Power");
		Runnable payments = () -> {
			january(power("03.01.", "95"));
			february(power("03.02.", "95"));
			march(line("10.03.", PARTNER, "Nachzahlung RE-77, Vertrag V 4711", "-60"));
		};
		for (List<Runnable> order : List.of(List.of(bill, payments), List.of(payments, bill))) {
			clear();
			contract("Power", "V 4711", 95, "2031-01-03");
			order.forEach(Runnable::run);
			assertEquals("", open(null));
			assertEquals("Advance payments 190.00 EUR, all of them paid", advances("Bill"));
			assertEquals("Paid on Mar 10, 2031", english(_anna, "d -> scriniariusInvoiceStatus($d)", document("Bill")));
			assertEquals(250.0, balance("Power"));
		}
	}

	/** The payment names the bill, but not the contract: a person says where it belongs, and then it pays the bill. */
	public void testBillWithoutNumber() {
		contract("Power", "V 4711", 95, "2031-01-03");
		TLObject bill = letter("Bill", "2031-03-05", "number", "V 4711", "amount", 60, "invoice", "RE-77", "dossier", "Power");
		march(line("10.03.", PARTNER, "Nachzahlung RE-77", "-60"));
		assertEquals("payment Musterstrom GmbH: Nachzahlung RE-77", open("payment"));
		change(_anna, "p -> d -> scriniariusMovePayments([$p], $d, null)", payment(PARTNER), dossier("Power"));
		assertEquals("Paid on Mar 10, 2031", english(_anna, "d -> scriniariusInvoiceStatus($d)", bill));
		assertEquals(60.0, balance("Power"));
	}

	/** One was not paid. As long as statements are missing, nobody is asked. */
	public void testBillDiffers() {
		contract("Power", "V 4711", 95, "2031-01-03");
		TLObject bill = letter("Bill", "2031-03-05", "number", "V 4711", "amount", 60, "total", 250, "period", "01/2031–02/2031", "dossier", "Power");
		change(_anna, "d -> $d.set(`scriniarius:Document#invoiceNumber`, 'RE-77')", bill);
		assertEquals(60.0, eval(_anna, "d -> scriniariusInvoiceState($d)['rest']", bill));
		january(power("03.01.", "95"));
		february();
		assertEquals("", open("billDiffers"));
		assertEquals("The bill deducts 190.00 EUR for advance payments. 95.00 EUR were paid, which is 95.00 EUR less. The statements for 01/2031–02/2031 are not complete yet.", advances("Bill"));
		march();
		assertEquals("billDiffers Bill: 95.00 EUR paid, 190.00 EUR on the bill", open("billDiffers"));
		change(_anna, "d -> scriniariusSettleBill($d)", bill);
		assertEquals("", open("billDiffers"));
		assertEquals("The bill deducts 190.00 EUR for advance payments. 95.00 EUR were paid, which is 95.00 EUR less.", advances("Bill"));
		change(_anna, "d -> $d.set(`scriniarius:Document#invoiceTotal`, 260)", bill);
		assertEquals("billDiffers Bill: 95.00 EUR paid, 200.00 EUR on the bill", open("billDiffers"));
		// Without a period, nothing can be compared.
		change(_anna, "d -> $d.set(`scriniarius:Document#period`, null)", bill);
		assertNull(advances("Bill"));
		assertEquals("", open("billDiffers"));
	}

	/** A period that begins on a Sunday, on which the first statement begins as well. */
	public void testBillFromSunday() {
		contract("Power", "V 4711", 95, "2031-06-03");
		add(_anna, _area, statement("01.06.", "31.07.", "1000", power("03.06.", "95"), power("03.07.", "95")));
		letter("Bill", "2031-08-05", "number", "V 4711", "amount", 60, "total", 170, "period", "06/2031", "dossier", "Power");
		assertEquals("billDiffers Bill: 95.00 EUR paid, 110.00 EUR on the bill", open("billDiffers"));
	}

	/** Too much was paid in advance: nothing is to be paid, and what comes back reduces what the contract has cost. */
	public void testCredit() {
		Runnable bill = () -> letter("Bill", "2031-03-05", "number", "V 4711", "amount", -40, "total", 150, "period", "01/2031–02/2031", "invoice", "RE-77", "due", "2031-03-20", "dossier", "Power");
		Runnable payments = () -> {
			january(power("03.01.", "95"));
			february(power("03.02.", "95"));
			march(line("10.03.", PARTNER, "Guthaben V 4711 RE-77", "40"));
		};
		for (List<Runnable> order : List.of(List.of(bill, payments), List.of(payments, bill))) {
			clear();
			contract("Power", "V 4711", 95, "2031-01-03");
			order.get(0).run();
			if (order.get(0) == bill) {
				TLObject document = document("Bill");
				assertEquals(40.0, document.tValueByName("amount"));
				assertEquals(Boolean.TRUE, document.tValueByName("credit"));
				assertNull(eval(_anna, "d -> scriniariusInvoiceStatus($d)", document));
				assertEquals(Boolean.FALSE, eval(_anna, "d -> scriniariusIsToBePaid($d)", document));
				assertEquals("[]", eval(_anna, "a -> scriniariusUnpaidInvoices($a)", _area).toString());
			}
			order.get(1).run();
			assertEquals("", open(null));
			assertEquals("Advance payments 190.00 EUR, all of them paid", advances("Bill"));
			assertEquals("Refunded on Mar 10, 2031", english(_anna, "d -> scriniariusInvoiceStatus($d)", document("Bill")));
			assertEquals(150.0, balance("Power"));
		}
	}

	/** The refund does not name the bill: the mark of the contract is enough. */
	public void testRefundWithoutBill() {
		contract("Power", "V 4711", 95, "2031-01-03");
		january(power("03.01.", "95"));
		february(line("10.02.", PARTNER, "Gutschrift V 4711", "40"));
		assertEquals(55.0, balance("Power"));
		assertEquals("", open(null));
	}

	/** Money that came back in cash does not change which statements tell whether the contract is paid. */
	public void testRefundInCash() {
		contract("Power", "V 4711", 95, "2031-01-03");
		january(power("03.01.", "95"));
		dossiers(_area, List.of("Cash"));
		change(_anna, "d -> contract -> day -> scriniariusAddPayment(from: $contract.get(`scriniarius:Dossier#account`), to: scriniariusAddAccount($d), amount: 40, date: dateFormat('yyyy-MM-dd').parse($day), payee: 'Musterstrom GmbH')",
			dossier("Cash"), dossier("Power"), "2031-01-20");
		assertEquals(55.0, balance("Power"));
		february();
		assertEquals("[2031-02-03]", eval(_anna, "d -> scriniariusContractState($d, dateFormat('yyyy-MM-dd').parse('2031-03-01'))['failed'].map(x -> dateFormat('yyyy-MM-dd').format($x))",
			dossier("Power")).toString());
	}

	// The reading

	/** What the model says is taken only if the text states it. */
	public void testReading() {
		kinds();
		String text = "Vertrag V 4711: ab 01.07.2031 monatlicher Abschlag 97,00 EUR, Rechnungsbetrag 1.200,00 EUR, Guthaben 40,00 EUR";
		TLObject document = letter("Read", "2031-01-20");
		change(root(), "d -> file -> $d.set(`scriniarius:Document#file`, $file)", document,
			BinaryDataFactory.createBinaryData(text.getBytes(StandardCharsets.UTF_8), "text/plain", "letter.txt"));
		String values = "\"contractNumber\": \"V 4711\", \"regularAmount\": 97, \"paymentInterval\": \"monthly\", \"validFrom\": \"01.07.2031\", \"amount\": 40, \"currency\": \"EUR\","
			+ " \"credit\": true, \"invoiceTotal\": 1200";
		read(document, text, values);
		assertEquals("[V 4711, 97, monthly, 2031-07-01, null, 40, true, 1200, compared, compared]", terms(document));
		assertTrue(ScriptedProvider.requests().get(0).systemPrompt(), ScriptedProvider.requests().get(0).systemPrompt().contains("\n- contractNumber: "));

		change(root(), "d -> $d.set(`scriniarius:Document#contractLetter`, `scriniarius:LetterState#settled`)", document);
		read(document, text, values);
		assertEquals("[V 4711, 97, monthly, 2031-07-01, null, 40, true, 1200, settled, compared]", terms(document));

		read(document, text, "\"contractNumber\": \"V 4712\", \"regularAmount\": 98, \"paymentInterval\": \"monthly\", \"contractEnd\": \"2031-12-31\", \"amount\": -40, \"invoiceTotal\": null");
		assertEquals("[null, null, null, null, 2031-12-31, 40, true, null, compared, null]", terms(document));
		read(document, text, "\"amount\": 40");
		assertEquals("[null, null, null, null, null, 40, false, null, null, null]", terms(document));
	}

	private void read(TLObject document, String text, String values) {
		ScriptedProvider.install((request, turn) -> !request.tools().isEmpty() ? Reply.text("Nobody sent it.")
			: Reply.text(request.messages().toString().contains("Nobody sent it.") ? "{\"correspondent\": null, \"tags\": [], \"persons\": []}"
				: "{\"readable\": true, \"title\": \"Read\", \"kind\": null, \"values\": [], \"numbers\": [], " + values + ", \"text\": \"" + text + "\"}"));
		Map<?, ?> reading = (Map<?, ?>) FilingFixture.run(root(), "d -> scriniariusRead($d)", document);
		assertNull(String.valueOf(reading.get("error")), reading.get("error"));
		change(root(), "d -> reading -> scriniariusFile($d, $reading)", document, reading);
	}

	private static String terms(TLObject document) {
		return String.valueOf(eval(root(), """
			d -> { number = x -> if($x == null, null, numberFormat("0.##").format($x));
			  day = x -> if($x == null, null, dateFormat("yyyy-MM-dd").format($x));
			  name = x -> $x.get(`tl.model:TLClassifier#name`);
			  [$d.get(`scriniarius:Document#contractNumber`), $number($d.get(`scriniarius:Document#regularAmount`)), $name($d.get(`scriniarius:Document#paymentInterval`)),
			   $day($d.get(`scriniarius:Document#validFrom`)), $day($d.get(`scriniarius:Document#contractEnd`)), $number($d.get(`scriniarius:Document#amount`)),
			   $d.get(`scriniarius:Document#credit`), $number($d.get(`scriniarius:Document#invoiceTotal`)), $name($d.get(`scriniarius:Document#contractLetter`)),
			   $name($d.get(`scriniarius:Document#advancePayments`))]; }""", document));
	}

	// Helpers

	private static final String CREATE = """
		d -> { c = scriniariusLetterContract($d);
		  scriniariusCreateContract(area: $d.get(`scriniarius:Document#area`), parent: $c['parent'], name: $c['name'], partner: $c['partner'], number: $c['number'], amount: $c['amount'],
		    interval: $c['interval'], from: $c['date'], end: $c['end'], document: $d); }""";

	private TLObject create(String name) {
		return (TLObject) change(_anna, CREATE, document(name));
	}

	private TLObject contract(String name, String number, double amount, String from) {
		return (TLObject) change(_anna, """
			area -> name -> partner -> number -> amount -> from ->
			  scriniariusCreateContract(area: $area, name: $name, partner: $partner, number: $number, amount: $amount, from: dateFormat("yyyy-MM-dd").parse($from))""",
			_area, name, PARTNER, number, Double.valueOf(amount), from);
	}

	private TLObject letter(String name, String day, Object... values) {
		return letterIn(_area, name, day, values);
	}

	/** A document of the partner. The interval is monthly unless it is stated. */
	private TLObject letterIn(TLObject area, String name, String day, Object... values) {
		List<Map<String, Object>> entries = new ArrayList<>();
		for (int n = 0; n < values.length; n += 2) {
			entries.add(Map.of("name", values[n], "value", values[n + 1] instanceof Integer number ? Double.valueOf(number.intValue()) : values[n + 1]));
		}
		return (TLObject) change(root(), """
			area -> name -> day -> sender -> entries -> {
			  known = all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $sender && $c.get(`scriniarius:Correspondent#area`) == $area).firstElement();
			  c = if($known != null, $known, new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $sender));
			  value = key -> $entries.filter(e -> $e["name"] == $key).firstElement()["value"];
			  date = text -> if($text == null, null, dateFormat("yyyy-MM-dd").parse($text));
			  d = new(`scriniarius:Document`);
			  $d.set(`scriniarius:Document#area`, $area);
			  $d.set(`scriniarius:Document#name`, $name);
			  $d.set(`scriniarius:Document#documentDate`, $date($day));
			  $d.set(`scriniarius:Document#correspondent`, $c);
			  $d.set(`scriniarius:Document#currency`, if($value("currency") == null, "EUR", $value("currency")));
			  $d.set(`scriniarius:Document#contractNumber`, $value("number"));
			  $d.set(`scriniarius:Document#regularAmount`, $value("regular"));
			  if($value("regular") != null, $d.set(`scriniarius:Document#paymentInterval`,
			    if($value("interval") == "yearly", `scriniarius:PaymentInterval#yearly`, `scriniarius:PaymentInterval#monthly`)));
			  $d.set(`scriniarius:Document#validFrom`, $date($value("from")));
			  $d.set(`scriniarius:Document#contractEnd`, $date($value("end")));
			  $d.set(`scriniarius:Document#amount`, $value("amount"));
			  $d.set(`scriniarius:Document#invoiceTotal`, $value("total"));
			  $d.set(`scriniarius:Document#invoiceNumber`, $value("invoice"));
			  $d.set(`scriniarius:Document#period`, $value("period"));
			  $d.set(`scriniarius:Document#dueDate`, $date($value("due")));
			  kind = if($value("kind") == null, null, scriniariusKindNamed($value("kind")));
			  $d.set(`scriniarius:Document#kind`, $kind);
			  ["Premium", "Payment interval"].filter(key -> $value($key) != null).foreach(key -> $d.add(`scriniarius:Document#values`, new(`scriniarius:DocumentValue`, $d)
			    ..set(`scriniarius:DocumentValue#definition`, scriniariusValueNamed($kind, $key))
			    ..set(if($key == "Premium", `scriniarius:DocumentValue#number`, `scriniarius:DocumentValue#text`), $value($key))));
			  dossier = if($value("dossier") == null, null, all(`scriniarius:Dossier`).filter(x -> $x.get(`scriniarius:Dossier#path`) == $value("dossier")).firstElement());
			  $d.set(`scriniarius:Document#dossiers`, if($dossier == null, [], [$dossier]).toSet());
			  $d.set(`scriniarius:Document#filingState`, if($dossier == null, `scriniarius:FilingState#unmatched`, `scriniarius:FilingState#filed`));
			  $d;
			}""", area, name, day, PARTNER, entries);
	}

	private static Line power(String day, String amount) {
		return line(day, PARTNER, "Abschlag V 4711", "-" + amount);
	}

	private void january(Line... lines) {
		add(_anna, _area, statement("01.01.", "31.01.", "1000", lines));
	}

	private void february(Line... lines) {
		add(_anna, _area, statement("01.02.", "28.02.", "2000", lines));
	}

	private void march(Line... lines) {
		add(_anna, _area, statement("01.03.", "31.03.", "3000", lines));
	}

	/** The open items of the kind, of all kinds without one. */
	private String open(String kind) {
		return ((List<?>) english(_anna, "a -> kind -> scriniariusOpenItems($a).filter(i -> $kind == null || $i['kind'] == $kind).map(i -> $i['kind'] + ' ' + $i['text'] + ': ' + $i['details'])",
			_area, kind)).stream().map(String::valueOf).collect(Collectors.joining("\n"));
	}

	private Map<?, ?> letterContract(String name) {
		return (Map<?, ?>) eval(_anna, "d -> scriniariusLetterContract($d)", document(name));
	}

	private String proposal(String name) {
		return String.valueOf(eval(_anna, """
			d -> { c = scriniariusLetterContract($d);
			  day = x -> if($x == null, null, dateFormat("yyyy-MM-dd").format($x));
			  [$c['partner'], $c['number'], numberFormat('0.##').format($c['amount']), $c['currency'], $c['interval'].get(`tl.model:TLClassifier#name`), $day($c['date']), $day($c['end']), $c['name'],
			    $c['parent'].get(`scriniarius:Dossier#name`), $c['documents'].map(x -> $x.get(`scriniarius:Document#name`))]; }""", document(name)));
	}

	private String advances(String name) {
		return (String) english(_anna, "d -> scriniariusBillAdvances($d)['text']", document(name));
	}

	private static String steps() {
		return String.valueOf(eval(root(), """
			all(`scriniarius:ContractStep`).sort((s -> $s.get(`scriniarius:ContractStep#from`)).comparator())
			  .map(s -> numberFormat('0.##').format($s.get(`scriniarius:ContractStep#amount`)) + ' ' + dateFormat('yyyy-MM-dd').format($s.get(`scriniarius:ContractStep#from`)) + ' '
			    + $s.get(`scriniarius:ContractStep#interval`).get(`tl.model:TLClassifier#name`)).toList()"""));
	}

	private void assertFails(String script, Object... arguments) {
		try {
			change(_anna, script, arguments);
		} catch (RuntimeException expected) {
			return;
		}
		fail("Expected a refusal: " + script);
	}

	private static String state(TLObject document, String attribute) {
		return (String) eval(root(), "d -> a -> $d.get($a).get(`tl.model:TLClassifier#name`)", document, document.tType().getPartOrFail(attribute));
	}

	private static String dossiersOf(String name) {
		return String.valueOf(eval(root(), "d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#path`)).toList().sort()", document(name)));
	}

	private static double balance(String path) {
		return ((Number) eval(root(), "d -> scriniariusAccountBalance($d.get(`scriniarius:Dossier#account`))", dossier(path))).doubleValue();
	}

	private static TLObject document(String name) {
		return Objects.requireNonNull((TLObject) eval(root(), "name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).firstElement()", name), name);
	}

	private static TLObject dossier(String path) {
		return Objects.requireNonNull((TLObject) eval(root(), "path -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#path`) == $path).firstElement()", path), path);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestContractDocuments.class, AgentExecutionStore.Module.INSTANCE);
	}

}
