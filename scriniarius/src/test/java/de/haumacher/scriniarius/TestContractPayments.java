/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * Tests which contracts payments go to, and what a person is asked: payments for several contracts at once, and other amounts than
 * expected. The decision itself is tested without a database in
 * {@link de.haumacher.scriniarius.account.TestContractMatching}.
 */
public class TestContractPayments extends BasicTestCase {

	private static final String PARTNER = "Musterschutz Versicherung AG";

	private static final String BOTH = "Verträge WG 204, ZZ 333";

	private static final String ALL = "Verträge WG 204, ZZ 333, PH 118";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("contract-payments-test-anna");
		_ben = FilingFixture.account("contract-payments-test-ben");
		clear();
	}

	private void clear() {
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Giro", "Repairs"));
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", dossier("Giro"), IBAN);
	}

	// Payments for several contracts

	/** The contracts first or the statements first: the same is booked. */
	public void testBothOrders() {
		Runnable contracts = this::insurance;
		Runnable statements = () -> {
			january(insurance("10.01.", ALL, "185"));
			february(insurance("10.02.", BOTH, "160"));
			march(insurance("10.03.", BOTH, "160"));
		};
		for (List<Runnable> order : List.of(List.of(contracts, statements), List.of(statements, contracts))) {
			clear();
			order.forEach(Runnable::run);
			assertPayments("""
				10.01. 185: Home 100, Liability 25, Teeth 60 (Musterschutz Versicherung AG, WG 204, PH 118, ZZ 333)
				10.02. 160: Home 100, Teeth 60 (Musterschutz Versicherung AG, WG 204, ZZ 333)
				10.03. 160: Home 100, Teeth 60 (Musterschutz Versicherung AG, WG 204, ZZ 333)""");
			assertOpen("");
			assertEquals("Automatically split: Home, Liability, Teeth, since these contracts together expect just this amount, because of "
				+ "Musterschutz Versicherung AG, WG 204, PH 118, ZZ 333", because("10.01."));
		}
	}

	/** Contracts created from their payments, one after the other: the first one gets the whole debit until the second one is there. */
	public void testOneAfterTheOther() {
		january(insurance("10.01.", BOTH, "160"));
		february(insurance("10.02.", BOTH, "160"));
		String create = """
			p -> number -> amount -> scriniariusCreateContract(area: $p.get(`scriniarius:Payment#area`), name: $number, partner: $p.get(`scriniarius:Payment#payee`), number: $number,
			  amount: $amount, from: $p.get(`scriniarius:Payment#date`), payment: $p)""";
		change(_anna, create, onDay("10.01."), "WG 204", 100.0);
		assertOpen("contractDiffers 160.00 EUR instead of 100.00 EUR");
		// What a person says about one of them stays.
		answer("scriniariusKeepAmount", "WG 204", "10.02.");
		contract("Teeth", "ZZ 333", "60", "10.01.2031", "monthly");
		assertPayments("""
			10.01. 160: Teeth 60, WG 204 100 (Musterschutz Versicherung AG, ZZ 333, WG 204)
			10.02. 160: WG 204 160 (Musterschutz Versicherung AG, WG 204)""");
		assertOpen("");
	}

	/** A payment the contract is created for that does not name it belongs to it since the person says so. */
	public void testCreatedForPayment() {
		january(insurance("10.01.", "Beitrag", "160"));
		change(_anna, "p -> scriniariusCreateContract(area: $p.get(`scriniarius:Payment#area`), name: 'Home', partner: $p.get(`scriniarius:Payment#payee`), number: 'WG 204', amount: 100, from: $p.get(`scriniarius:Payment#date`), payment: $p)",
			onDay("10.01."));
		assertPayments("10.01. 160: Home 160");
		contract("Teeth", "ZZ 333", "60", "10.01.2031", "monthly");
		assertPayments("10.01. 160: Home 160");
	}

	/** The third contract comes later: until then the amount does not fit. */
	public void testLateContract() {
		contract("Home", "WG 204", "100", "10.01.2031", "monthly");
		contract("Teeth", "ZZ 333", "60", "10.01.2031", "monthly");
		january(insurance("10.01.", ALL, "185"));
		assertPayments("10.01. 185: open");
		assertOpen("payment For several contracts, 25.00 EUR more than due · " + ALL);
		assertAsked("""
			The payment fits several contracts, but the amount is not what they expect together. How is it to be split?
			Home 100.00 EUR due on Jan 10, 2031
			Teeth 60.00 EUR due on Jan 10, 2031
			Due together: 160.00 EUR. Paid: 185.00 EUR, which is 25.00 EUR more. If the payment names a contract that is missing here, create it, and it counts, too.
			160 25""", "10.01.");
		contract("Liability", "PH 118", "25", "10.01.2031", "yearly");
		assertPayments("10.01. 185: Home 100, Liability 25, Teeth 60 (Musterschutz Versicherung AG, WG 204, PH 118, ZZ 333)");
		assertOpen("");
	}

	/** The purpose is cut and does not name all contracts: a person decides, starting with those that are named. */
	public void testCutPurpose() {
		insurance();
		january(insurance("10.01.", BOTH, "185"));
		assertPayments("10.01. 185: open");
		assertAsked("""
			The payment fits several contracts, but the amount is not what they expect together. How is it to be split?
			Home 100.00 EUR due on Jan 10, 2031
			Teeth 60.00 EUR due on Jan 10, 2031
			Due together: 160.00 EUR. Paid: 185.00 EUR, which is 25.00 EUR more. If the payment names a contract that is missing here, create it, and it counts, too.
			160 25""", "10.01.");
		assertEquals("[1 Home 100, 2 Teeth 60]", rows("10.01."));
		split("10.01.", Map.of("Home", 100, "Liability", 25, "Teeth", 60));
		assertPayments("10.01. 185: Home 100, Liability 25, Teeth 60");
		assertOpen("");
	}

	/** Another amount than all of them expect. What a person gives to one of them differs from its plan, and that is asked. */
	public void testOtherSum() {
		insurance();
		january(insurance("10.01.", ALL, "190"));
		assertOpen("payment For several contracts, 5.00 EUR more than due · " + ALL);
		assertEquals("[1 Home 100, 2 Liability 25, 3 Teeth 60]", rows("10.01."));
		split("10.01.", Map.of("Home", 105, "Liability", 25, "Teeth", 60));
		assertPayments("10.01. 190: Home 105, Liability 25, Teeth 60");
		assertOpen("contractDiffers 105.00 EUR instead of 100.00 EUR");
		answer("scriniariusTakeNewAmount", "Home", "10.01.");
		assertOpen("");
		february(insurance("10.02.", BOTH, "165"));
		assertEquals("10.02. 165: Home 105, Teeth 60 (Musterschutz Versicherung AG, WG 204, ZZ 333)", payments().split("\n")[1]);
	}

	/** Money that is given back with it. */
	public void testRefundWithin() {
		insurance();
		january(insurance("10.01.", ALL + ", abzgl. Erstattung", "172.50"));
		assertOpen("payment For several contracts, 12.50 EUR less than due · " + ALL + ", abzgl. Erstattung");
		february(line("10.02.", PARTNER, "Erstattung " + BOTH, "160"));
		assertEquals("10.02. -160: open", payments().split("\n")[1]);
		assertNull(eval(_anna, "p -> scriniariusPaymentContracts($p)", onDay("10.02.")));
	}

	/** Without a number, the amount says nothing, also if it is just what one of the contracts or all of them expect. */
	public void testNoNumber() {
		insurance();
		january(insurance("10.01.", "Beiträge Januar", "185"));
		february(insurance("10.02.", "Beitrag", "100"));
		assertPayments("""
			10.01. 185: open
			10.02. 100: open""");
		assertOpen("payment Beitrag\npayment Beiträge Januar");
		assertNull(eval(_anna, "p -> scriniariusPaymentContracts($p)", onDay("10.01.")));
		assertEquals("[1 null 185]", rows("10.01."));
	}

	/** Contracts without numbers: each payment to the partner fits all of them, so only the sum is split. */
	public void testContractsWithoutNumbers() {
		contract("Home", null, "100", "10.01.2031", "monthly");
		contract("Teeth", null, "60", "10.01.2031", "monthly");
		january(insurance("10.01.", "Beiträge", "160"));
		february(insurance("10.02.", "Beitrag", "100"));
		assertPayments("""
			10.01. 160: Home 100, Teeth 60 (Musterschutz Versicherung AG)
			10.02. 100: open""");
		assertOpen("payment For several contracts, 60.00 EUR less than due · Beitrag");
		change(_anna, "p -> d -> scriniariusMovePayments([$p], $d, null)", onDay("10.02."), dossier("Home"));
		assertOpen("");
	}

	/** A debit without a number is remembered by its mandate: the next one follows, and one that names another contract does not. */
	public void testMandate() {
		insurance();
		january(insurance("10.01.", "Beitrag SEPA M-1", "100"));
		assertPayments("10.01. 100: open");
		change(_anna, "d -> scriniariusLearnMandate($d, 'M-1', null, null)", dossier("Home"));
		assertEquals("10.01. 100: Home 100 (Mandats-ID M-1)", payments());
		february(insurance("10.02.", "Beitrag SEPA M-1", "104"), insurance("11.02.", "Vertrag ZZ 333 SEPA M-1", "60"));
		assertPayments("""
			10.01. 100: Home 100 (Mandats-ID M-1)
			10.02. 104: Home 104 (Mandats-ID M-1)
			11.02. 60: Teeth 60 (Musterschutz Versicherung AG, ZZ 333)""");
		assertOpen("contractDiffers 104.00 EUR instead of 100.00 EUR");
	}

	/** A contract is filed below another one: a debit that names both is split all the same. */
	public void testContractBelowContract() {
		contract("Home", "WG 204", "100", "10.01.2031", "monthly");
		contract("Teeth", "ZZ 333", "60", "10.01.2031", "monthly");
		change(_anna, "d -> p -> $d.set(`scriniarius:Dossier#parent`, $p)", dossier("Teeth"), dossier("Home"));
		january(insurance("10.01.", BOTH, "160"));
		february(insurance("10.02.", "Vertrag WG 204", "100"));
		assertPayments("""
			10.01. 160: Home 100, Teeth 60 (Musterschutz Versicherung AG, WG 204, ZZ 333)
			10.02. 100: Home 100 (Musterschutz Versicherung AG, WG 204)""");
		assertOpen("");
	}

	/** Two contracts with the same amount: only the number tells them apart. */
	public void testSameAmount() {
		contract("First", "K 1", "50", "10.01.2031", "monthly");
		contract("Second", "K 12", "50", "10.01.2031", "monthly");
		january(insurance("10.01.", "Vertrag K 12", "50"), insurance("11.01.", "Beitrag", "50"));
		assertPayments("""
			10.01. 50: Second 50 (Musterschutz Versicherung AG, K 12)
			11.01. 50: open""");
		assertOpen("payment Beitrag");
	}

	/** In whatever order the lines of a statement come, one that is for a single contract is assigned first: the others know what is still due. */
	public void testSingleFirst() {
		contract("First", "K 1", "50", "10.01.2031", "monthly");
		contract("Second", "K 12", "30", "10.01.2031", "monthly");
		january(insurance("10.01.", "Verträge K 1, K 12", "30"), insurance("11.01.", "Vertrag K 1", "50"));
		assertPayments("""
			10.01. 30: Second 30 (Musterschutz Versicherung AG, K 12)
			11.01. 50: First 50 (Musterschutz Versicherung AG, K 1)""");
	}

	/** Due on the first, and debited on the 28th before. */
	public void testDebitedBefore() {
		contract("Home", "WG 204", "100", "01.02.2031", "monthly");
		contract("Teeth", "ZZ 333", "60", "01.02.2031", "monthly");
		january(insurance("28.01.", BOTH, "160"));
		february(insurance("28.02.", BOTH, "160"));
		assertPayments("""
			28.01. 160: Home 100, Teeth 60 (Musterschutz Versicherung AG, WG 204, ZZ 333)
			28.02. 160: Home 100, Teeth 60 (Musterschutz Versicherung AG, WG 204, ZZ 333)""");
	}

	/** A changed amount and a new end are compared with what is open. What a person has undone stays open. */
	public void testChangedPlan() {
		insurance();
		january(insurance("10.01.", ALL, "190"));
		change(_anna, "d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`).firstElement().set(`scriniarius:ContractStep#amount`, 105)", dossier("Home"));
		assertPayments("10.01. 190: Home 105, Liability 25, Teeth 60 (Musterschutz Versicherung AG, WG 204, PH 118, ZZ 333)");

		change(_anna, "p -> scriniariusUnassignPayment($p)", onDay("10.01."));
		assertPayments("10.01. 190: open");
		change(_anna, "d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`).firstElement().set(`scriniarius:ContractStep#amount`, 100)", dossier("Home"));
		change(_anna, "d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`).firstElement().set(`scriniarius:ContractStep#amount`, 105)", dossier("Home"));
		assertPayments("10.01. 190: open");
	}

	/** A contract goes: its part is open again, the others stay. */
	public void testDeletedContract() {
		insurance();
		january(insurance("10.01.", ALL, "185"));
		change(_anna, "d -> $d.delete()", dossier("Liability"));
		assertTrue(payments(), payments().startsWith("10.01. 185: open") && payments().contains("Home 100") && payments().contains("Teeth 60"));
		assertEquals(100.0, balance("Home"));
	}

	/** A statement is deleted and restored: what was automatic is so again. */
	public void testRestoredStatement() {
		insurance();
		january(insurance("10.01.", ALL, "185"));
		String before = payments();
		change(root(), "all(`scriniarius:Document`).foreach(x -> $x.delete())");
		assertPayments("");
		change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
		assertPayments(before);
		assertOpen("");
	}

	/** The insurer goes on naming a contract that has ended, and a new one takes its place in the same debit. */
	public void testReplacedContract() {
		insurance();
		january(insurance("10.01.", ALL, "185"));
		change(_anna, "d -> end -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#end`, $end)", dossier("Home"), date("31.01.2031"));
		february(insurance("10.02.", ALL, "60"));
		assertEquals("10.02. 60: Teeth 60 (Musterschutz Versicherung AG, ZZ 333)", payments().split("\n")[1]);
		march(insurance("10.03.", "Verträge WG 204, ZZ 333, WG 305", "170"));
		contract("New home", "WG 305", "110", "10.03.2031", "monthly");
		assertEquals("10.03. 170: New home 110, Teeth 60 (Musterschutz Versicherung AG, WG 305, ZZ 333)", payments().split("\n")[2]);
		assertOpen("");
	}

	/** Two spellings of the partner become one: what is due together is known only then. */
	public void testMergedPartners() {
		contract("Home", "WG 204", "100", "10.01.2031", "monthly");
		change(_anna, "a -> from -> scriniariusCreateContract(area: $a, name: 'Teeth', partner: 'Musterschutz Direkt', number: 'ZZ 333', amount: 60, from: $from)",
			_area, date("10.01.2031"));
		january(insurance("10.01.", BOTH, "160"));
		assertOpen("contractDiffers 160.00 EUR instead of 100.00 EUR");
		String named = "n -> all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $n).singleElement()";
		change(_anna, "a -> b -> scriniariusMerge($a, $b)", eval(root(), named, "Musterschutz Direkt"), eval(root(), named, PARTNER));
		assertPayments("10.01. 160: Home 100, Teeth 60 (Musterschutz Versicherung AG, WG 204, ZZ 333)");
		assertOpen("");
	}

	// Another amount than expected

	/** One contract is named, and the amount is a new one: a single question, answered once for all that follow. */
	public void testNewAmount() {
		contract("Home", "WG 204", "95", "05.01.2031", "monthly");
		january(insurance("06.01.", "Vertrag WG 204", "95"));
		february(insurance("05.02.", "Vertrag WG 204", "102"));
		march(insurance("05.03.", "Vertrag WG 204", "102"));
		assertEquals(299.0, balance("Home"));
		assertOpen("contractDiffers 102.00 EUR instead of 95.00 EUR");
		assertEquals("On Feb 5, 2031, 102.00 EUR were paid. The contract expected 95.00 EUR.",
			english(_anna, "d -> toString(scriniariusContractDifference($d)['text'])", dossier("Home")));
		assertEquals("1", String.valueOf(((Number) eval(_anna, "a -> scriniariusOpenItemCount($a)", _area)).intValue()));

		answer("scriniariusTakeNewAmount", "Home", "05.02.");
		assertOpen("");
		assertEquals("[95 05.01., 102 05.02.]", steps("Home"));
	}

	/** Only this time: the plan stays, and the next one with another amount is asked again. */
	public void testOnlyOnce() {
		contract("Home", "WG 204", "95", "05.01.2031", "monthly");
		january(insurance("06.01.", "Vertrag WG 204", "102"));
		february(insurance("05.02.", "Vertrag WG 204", "95"));
		assertOpen("contractDiffers 102.00 EUR instead of 95.00 EUR");
		answer("scriniariusKeepAmount", "Home", "06.01.");
		assertOpen("");
		assertEquals("[95 05.01.]", steps("Home"));
		march(insurance("05.03.", "Vertrag WG 204", "99"));
		assertOpen("contractDiffers 99.00 EUR instead of 95.00 EUR");
		// The answer can still be changed.
		answer("scriniariusTakeNewAmount", "Home", "06.01.");
		assertEquals("[102 05.01.]", steps("Home"));
	}

	/** What needs no answer: fees, two months at once, what was before, and money that came back. */
	public void testNoQuestion() {
		contract("Home", "WG 204", "95", "05.02.2031", "monthly");
		january(insurance("06.01.", "Vertrag WG 204", "90"));
		february(insurance("07.02.", "Vertrag WG 204, Mahngebühr", "5"),
			line("08.02.", PARTNER, "Vertrag WG 204, Erstattung", "20"));
		march(insurance("05.03.", "Vertrag WG 204", "190"));
		assertOpen("");
	}

	/** The debit is one day late or early: the new amount counts from the day it was due, so the later days stay. */
	public void testNewAmountFromDueDay() {
		contract("Home", "WG 204", "95", "05.01.2031", "monthly");
		january(insurance("06.01.", "Vertrag WG 204", "95"));
		february(insurance("03.02.", "Vertrag WG 204", "102"));
		answer("scriniariusTakeNewAmount", "Home", "03.02.");
		assertEquals("[95 05.01., 102 05.02.]", steps("Home"));
	}

	/** Without a difference, there is nothing to say. */
	public void testRefusals() {
		contract("Home", "WG 204", "95", "05.01.2031", "monthly");
		january(insurance("06.01.", "Vertrag WG 204", "95"));
		String refusal = "d -> p -> toString(scriniariusAmountAnswerRefusal($d, $p))";
		assertEquals("The payment has no other amount than the contract expects.", english(_anna, refusal, dossier("Home"), onDay("06.01.")));
		assertEquals("The dossier is no contract.", english(_anna, refusal, dossier("Repairs"), onDay("06.01.")));
		assertFails(_anna, "d -> p -> scriniariusKeepAmount($d, $p)", dossier("Home"), onDay("06.01."));
	}

	/** The answers stay with the statement deleted and restored only if a person gave them: the payment is a new one. */
	public void testAnswerAndUndo() {
		contract("Home", "WG 204", "95", "05.01.2031", "monthly");
		january(insurance("06.01.", "Vertrag WG 204", "102"));
		answer("scriniariusKeepAmount", "Home", "06.01.");
		change(_anna, "p -> scriniariusUnassignPayment($p)", onDay("06.01."));
		assertOpen("payment Vertrag WG 204");
		change(_anna, "p -> d -> scriniariusMovePayments([$p], $d, null)", onDay("06.01."), dossier("Home"));
		assertOpen("");
	}

	// Invoices

	/** A payment to the partner that does not name the contract stays open, also if there is a bill somewhere else. */
	public void testInvoices() {
		contract("Home", "WG 204", "95", "05.01.2031", "monthly");
		invoice("Damage", 80, "Repairs");
		january(insurance("06.01.", "Beitrag WG 204", "95"), insurance("20.01.", "Schaden RE-2031-0117", "80"));
		assertPayments("""
			06.01. 95: Home 95 (Musterschutz Versicherung AG, WG 204)
			20.01. 80: open""");
		change(_anna, "p -> d -> scriniariusMovePayments([$p], $d, null)", onDay("20.01."), dossier("Repairs"));
		assertPayments("""
			06.01. 95: Home 95 (Musterschutz Versicherung AG, WG 204)
			20.01. 80: Repairs 80 for Damage""");
		assertOpen("");
	}

	/** A bill in the dossier of the contract, paid with its amount: nobody asks about the plan. */
	public void testInvoiceOfContract() {
		contract("Home", "WG 204", "95", "05.01.2031", "monthly");
		invoice("Final bill", 120, "Home");
		january(insurance("06.01.", "RE-2031-0117 zu WG 204", "120"));
		assertEquals("06.01. 120: Home 120 for Final bill (Musterschutz Versicherung AG, WG 204)", payments());
		assertOpen("");
	}

	// Rights and areas

	/** Each area for itself, and nothing for whoever has no access. */
	public void testAreasAndRights() {
		TLObject own = _area;
		_area = area("Club", _anna, _ben);
		contract("Theirs", "WG 204", "100", "10.01.2031", "monthly");
		contract("Theirs too", "ZZ 333", "60", "10.01.2031", "monthly");
		TLObject club = _area;
		_area = own;
		january(insurance("10.01.", BOTH, "160"));
		assertPayments("10.01. 160: open");
		assertNull(eval(_anna, "p -> scriniariusPaymentContracts($p)", onDay("10.01.")));

		contract("Home", "WG 204", "100", "10.01.2031", "monthly");
		assertPayments("10.01. 160: Home 160 (Musterschutz Versicherung AG, WG 204)");
		assertOpen("contractDiffers 160.00 EUR instead of 100.00 EUR");
		assertEquals("[]", String.valueOf(eval(_ben, "a -> scriniariusOpenItems($a)", own)));
		assertNull(eval(_ben, "d -> scriniariusContractDifference($d)", dossier("Home")));
		assertNull(eval(_ben, "p -> scriniariusPaymentContracts($p)", onDay("10.01.")));
		assertFails(_ben, "d -> p -> scriniariusKeepAmount($d, $p)", dossier("Home"), onDay("10.01."));
		assertFails(_ben, "d -> p -> scriniariusTakeNewAmount($d, $p)", dossier("Home"), onDay("10.01."));
		// An answer about a contract of another area is no answer.
		assertFails(_anna, "p -> d -> $p.set(`scriniarius:Payment#onlyOnce`, [$d].toSet())", onDay("10.01."), dossier("Theirs"));
		assertEquals("[]", String.valueOf(eval(_ben, "a -> scriniariusOpenItems($a)", club)));
	}

	// Short names

	/** A partner with a short name needs a number, and only payments that have both are for it. */
	public void testShortName() {
		String create = "a -> p -> n -> f -> scriniariusCreateContract(area: $a, partner: $p, number: $n, amount: 30, from: $f)";
		assertFails(_anna, create, _area, "O2", null, date("10.01.2031"));
		change(_anna, create, _area, "O2", "K-77", date("10.01.2031"));
		january(line("10.01.", "O2", "Kunde K-77", "-30"), line("11.01.", "O2 Shop Musterstadt", "Hülle", "-30"),
			line("12.01.", "Somebody", "Kunde K-77", "-30"));
		assertPayments("""
			10.01. 30: O2 K-77 30 (O2, K-77)
			11.01. 30: open
			12.01. 30: open""");
		// Also by a change of the contract itself.
		assertFails(_anna, "all(`scriniarius:Contract`).singleElement().set(`scriniarius:Contract#number`, null)");
	}

	// What the tests ask for

	private void insurance() {
		contract("Home", "WG 204", "100", "10.01.2031", "monthly");
		contract("Teeth", "ZZ 333", "60", "10.01.2031", "monthly");
		contract("Liability", "PH 118", "25", "10.01.2031", "yearly");
	}

	private TLObject contract(String name, String number, String amount, String from, String interval) {
		return (TLObject) change(_anna, """
			area -> name -> partner -> number -> amount -> from -> interval ->
			  scriniariusCreateContract(area: $area, name: $name, partner: $partner, number: $number, amount: $amount, from: $from,
			    interval: if($interval == 'yearly', `scriniarius:PaymentInterval#yearly`, `scriniarius:PaymentInterval#monthly`))""",
			_area, name, PARTNER, number, Double.valueOf(amount), date(from), interval);
	}

	private static Line insurance(String day, String purpose, String amount) {
		return line(day, PARTNER, purpose, "-" + amount);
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

	private void invoice(String name, double amount, String dossier) {
		change(_anna, """
			area -> name -> amount -> dossier -> sender -> {
			  known = all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $sender && $c.get(`scriniarius:Correspondent#area`) == $area).firstElement();
			  c = if($known != null, $known, new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $sender));
			  if($dossier.get(`scriniarius:Dossier#account`) == null, scriniariusAddAccount($dossier));
			  d = new(`scriniarius:Document`);
			  $d.set(`scriniarius:Document#area`, $area);
			  $d.set(`scriniarius:Document#name`, $name);
			  $d.set(`scriniarius:Document#amount`, $amount);
			  $d.set(`scriniarius:Document#currency`, "EUR");
			  $d.set(`scriniarius:Document#invoiceNumber`, "RE-2031-0117");
			  $d.set(`scriniarius:Document#documentDate`, dateFormat("yyyy-MM-dd").parse("2031-01-02"));
			  $d.set(`scriniarius:Document#correspondent`, $c);
			  $d.set(`scriniarius:Document#dossiers`, [$dossier].toSet());
			  $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);
			}""", _area, name, Double.valueOf(amount), dossier(dossier), PARTNER);
	}

	private void split(String day, Map<String, Integer> parts) {
		change(_anna, "p -> parts -> scriniariusSplitPayment($p, $parts)", onDay(day), parts.entrySet().stream()
			.map(part -> Map.of("account", dossier(part.getKey()).tValueByName("account"), "amount", Double.valueOf(part.getValue()))).toList());
	}

	private void answer(String function, String dossier, String day) {
		change(_anna, "d -> p -> " + function + "($d, $p)", dossier(dossier), onDay(day));
	}

	private void assertFails(Person account, String script, Object... arguments) {
		try {
			change(account, script, arguments);
		} catch (RuntimeException expected) {
			return;
		}
		fail("Expected a refusal: " + script);
	}

	private String because(String day) {
		return (String) english(_anna, "p -> toString(scriniariusAssignedBecause($p))", onDay(day));
	}

	private void assertAsked(String expected, String day) {
		assertEquals(expected, english(_anna, """
			p -> { a = scriniariusPaymentContracts($p);
			  concat([toString($a['message'])], $a['contracts'].map(c -> $c['dossier'].get(`scriniarius:Dossier#name`) + ' ' + toString($c['text'])),
			    if($a['summary'] == null, [], [toString($a['summary'])]),
			    [numberFormat('0.##').format($a['expected']) + ' ' + numberFormat('0.##').format($a['difference'])]).join('\\n'); }""", onDay(day)));
	}

	private String rows(String day) {
		return String.valueOf(eval(_anna, """
			p -> scriniariusSplitRows($p).map(r -> numberFormat('0').format($r['id']) + ' ' + if($r['dossier'] == null, 'null', $r['dossier'].get(`scriniarius:Dossier#name`)) + ' '
			  + numberFormat('0.##').format($r['amount']))""", onDay(day)));
	}

	private String steps(String dossier) {
		return String.valueOf(eval(_anna, """
			d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`)
			  .map(s -> numberFormat('0.##').format($s.get(`scriniarius:ContractStep#amount`)) + ' ' + dateFormat('dd.MM.').format($s.get(`scriniarius:ContractStep#from`))).toList()""",
			dossier(dossier)));
	}

	private void assertOpen(String expected) {
		assertEquals(expected, ((List<?>) english(_anna, "a -> scriniariusOpenItems($a).map(i -> $i['kind'] + ' ' + $i['details'])", _area)).stream().map(String::valueOf)
			.collect(Collectors.joining("\n")));
	}

	private void assertPayments(String expected) {
		assertEquals(expected, payments());
	}

	/** Each payment: day, amount, what is assigned to which accounts, its invoice, and by what the application has assigned it. */
	private static String payments() {
		return ((List<?>) eval(root(), """
			all(`scriniarius:Payment`).map(p -> {
			  assigned = $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#assigned`) == true)
			    .map(x -> label($x.get(`scriniarius:Posting#account`)) + " " + numberFormat("0.##").format($x.get(`scriniarius:Posting#amount`))).sort();
			  because = $p.get(`scriniarius:Payment#assignedBecause`);
			  invoice = $p.get(`scriniarius:Payment#invoice`);
			  open = if(scriniariusOpenAmount($p) != 0, ["open"], []);
			  dateFormat("dd.MM.").format($p.get(`scriniarius:Payment#date`)) + " " + numberFormat("0.##").format(scriniariusPaymentTotal($p)) + ": "
			    + concat($open, $assigned).join(", ") + if($invoice == null, "", " for " + label($invoice)) + if($because == null, "", " (" + $because + ")");
			}).toList()""")).stream().map(String::valueOf).sorted().collect(Collectors.joining("\n"));
	}

	private static TLObject onDay(String day) {
		return (TLObject) eval(root(), "day -> all(`scriniarius:Payment`).filter(p -> dateFormat('dd.MM.').format($p.get(`scriniarius:Payment#date`)) == $day).singleElement()", day);
	}

	private static double balance(String path) {
		return ((Number) eval(root(), "d -> scriniariusAccountBalance($d.get(`scriniarius:Dossier#account`))", dossier(path))).doubleValue();
	}

	private static TLObject dossier(String path) {
		return Objects.requireNonNull((TLObject) eval(root(), "path -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#path`) == $path).firstElement()", path), path);
	}

	private static Date date(String day) {
		return java.sql.Date.valueOf(parse(day));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestContractPayments.class);
	}

}
