/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;

/**
 * Tests contracts with their account, their payments and the statements of the bank. What is expected is tested without them in
 * {@link de.haumacher.scriniarius.account.TestExpectedPayments}.
 */
public class TestContracts extends BasicTestCase {

	private static final String PARTNER = "Stadtwerke Musterstadt";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("contracts-test-anna");
		_ben = FilingFixture.account("contracts-test-ben");
		clear();
	}

	private void clear() {
		clearArchive();
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Giro", "House", "House / Repairs"));
		account("Giro", IBAN);
	}

	// Creating

	/** From the open payment, with what it says; the others follow, and those that come later. */
	public void testFromPayment() {
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		add(_anna, _area, february("905", pay("05.02.", "95", "February"), line("07.02.", "Somebody", "Vertrag 4711", "-95")));
		TLObject payment = onDay("05.02.");
		assertEquals("Stadtwerke Musterstadt, 4711, 95, EUR, 06.01.2031, Stadtwerke Musterstadt 4711", eval(_anna, """
			p -> { c = scriniariusContractProposal($p); [$c['partner'], $c['number'], $c['amount'], $c['currency'], dateFormat('dd.MM.yyyy').format($c['date']), $c['name']].map(x -> toString($x)).join(', '); }""",
			payment));

		change(_anna, """
			p -> { c = scriniariusContractProposal($p);
			  scriniariusCreateContract(area: $p.get(`scriniarius:Payment#area`), parent: all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'House').singleElement(),
			    partner: $c['partner'], number: $c['number'], amount: $c['amount'], from: $c['date'], payment: $p); }""", payment);
		assertEquals("[House / Stadtwerke Musterstadt 4711]", String.valueOf(eval(_anna, "all(`scriniarius:Contract`).map(c -> $c.container().get(`scriniarius:Dossier#path`)).toList()")));
		assertEquals(190.0, balance("House / Stadtwerke Musterstadt 4711"));
		assertEquals("[Somebody]", open());

		add(_anna, _area, march("715", pay("05.03.", "95", "March")));
		assertEquals(285.0, balance("House / Stadtwerke Musterstadt 4711"));
		assertEquals("""
			06.05.2031 expected
			06.04.2031 expected
			05.03.2031 paid: Due on Mar 6, 2031
			05.02.2031 paid: Due on Feb 6, 2031
			06.01.2031 paid: Due on Jan 6, 2031""", lines("House / Stadtwerke Musterstadt 4711", "10.04.2031"));
	}

	/** The contract before the payments, and the payments before the contract: the same. */
	public void testBothOrders() {
		for (boolean contractFirst : new boolean[] { true, false }) {
			clear();
			if (contractFirst) {
				contract("Power", "4711", "95", "05.01.2031");
			}
			add(_anna, _area, january(pay("06.01.", "95", "January")));
			add(_anna, _area, february("905", pay("05.02.", "95", "February")));
			if (!contractFirst) {
				contract("Power", "4711", "95", "05.01.2031");
			}
			assertEquals("[]", open());
			assertEquals(190.0, balance("Power"));
			assertEquals("""
				05.03.2031 expected
				05.02.2031 paid: Due on Feb 5, 2031
				06.01.2031 paid: Due on Jan 5, 2031""", lines("Power", "01.03.2031"));
		}
	}

	/** Days in a row that no statement covers yet are one line, those of the future their own. */
	public void testNoStatements() {
		contract("Power", "4711", "95", "05.01.2031");
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		assertEquals("""
			05.06.2031 expected
			05.05.2031 expected
			06.01.2031 paid: Due on Jan 5, 2031""", lines("Power", "10.05.2031"));
		assertEquals("4 payments expected, Not on a statement yet: Feb 5, 2031 to May 5, 2031, 380", english(_anna, """
			d -> t -> { l = scriniariusPaymentLines($d, $t)[1]; $l['text'] + ', ' + $l['plan'] + ', ' + $l['amount'].round(); }""", dossier("Power"), date("10.05.2031")));
	}

	/** A contract deleted together with a document comes back with it, with its partner, its plan and its account. */
	public void testRestoredTogether() {
		TLObject contract = contract("Power", "4711", "95", "05.01.2031");
		documents(_area, List.of(Map.of("title", "Bill", "correspondent", PARTNER)));
		change(root(), "d -> { all(`scriniarius:Document`).foreach(x -> $x.delete()); $d.delete(); }", contract);
		assertEquals(List.of(), contracts());
		change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
		assertEquals("[Stadtwerke Musterstadt, 4711, 95, true]", String.valueOf(eval(root(), """
			d -> { c = $d.get(`scriniarius:Dossier#contract`); s = $c.get(`scriniarius:Contract#steps`).singleElement();
			  [$c.get(`scriniarius:Contract#partner`).get(`scriniarius:Correspondent#name`), $c.get(`scriniarius:Contract#number`), $s.get(`scriniarius:ContractStep#amount`).round(), $d.get(`scriniarius:Dossier#account`) != null].map(x -> toString($x)); }""",
			dossier("Power"))));
	}

	/** Two contracts of one partner are told apart by their numbers. A payment that names both, or none, is open. */
	public void testTwoNumbers() {
		contract("Power", "4711", "95", "05.01.2031");
		contract("Gas", "4712", "60", "05.01.2031");
		add(_anna, _area, january(
			pay("05.01.", "95", "January"),
			line("06.01.", PARTNER, "Vertrag 4712", "-60"),
			line("07.01.", PARTNER, "Verträge 4711, 4712", "-155"),
			line("08.01.", PARTNER, "Nachzahlung", "-10")));
		assertEquals(95.0, balance("Power"));
		assertEquals(60.0, balance("Gas"));
		assertEquals("[Stadtwerke Musterstadt, Stadtwerke Musterstadt]", open());
	}

	/** Its documents are filed by the number and the partner, too, also after its end. */
	public void testDocuments() {
		TLObject contract = contract("Power", "4711", "95", "05.01.2031");
		change(_anna, "d -> end -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#end`, $end)", contract, date("31.01.2031"));
		documents(_area, List.of(Map.of("title", "Final bill", "correspondent", PARTNER), Map.of("title", "Other", "correspondent", PARTNER)));
		change(root(), "all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Final bill').singleElement().set(`scriniarius:Document#fullText`, 'Contract 47 11')");
		assertEquals("[[Power], []]", String.valueOf(eval(root(), """
			all(`scriniarius:Document`).sort((d -> $d.get(`scriniarius:Document#name`)).comparator()).map(d -> scriniariusMatching($d).map(x -> $x.get(`scriniarius:Dossier#name`)).toList()).toList()""")));
	}

	/** An existing dossier becomes a contract and stops being one: its account and what is booked there stays. */
	public void testAddAndRemove() {
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		TLObject dossier = dossier("House / Repairs");
		change(_anna, "d -> p -> n -> f -> scriniariusAddContract(dossier: $d, partner: $p, number: $n, amount: 95, from: $f)", dossier, PARTNER, "4711", date("05.01.2031"));
		assertEquals(95.0, balance("House / Repairs"));
		assertRefused("contract already", "d -> p -> f -> scriniariusAddContract(dossier: $d, partner: $p, amount: 95, from: $f)", dossier, PARTNER, date("05.01.2031"));

		change(_anna, "d -> scriniariusRemoveContract($d)", dossier);
		assertEquals(0, count("Contract"));
		assertEquals(0, count("ContractStep"));
		assertEquals(95.0, balance("House / Repairs"));
		add(_anna, _area, february("905", pay("05.02.", "95", "February")));
		assertEquals("[Stadtwerke Musterstadt]", open());
	}

	// 4.9 and 4.12

	/** The contract ends: nothing is expected after it. The last debit may be late, a further one a month later is open. */
	public void testEnd() {
		for (boolean contractFirst : new boolean[] { true, false }) {
			clear();
			BinaryData february = february("905", pay("05.02.", "95", "February"));
			if (contractFirst) {
				contract("Power", "4711", "95", "05.01.2031");
				end("Power", "31.01.2031");
			}
			TLObject january = add(_anna, _area, january(pay("06.01.", "95", "January")));
			add(_anna, _area, february);
			if (!contractFirst) {
				contract("Power", "4711", "95", "05.01.2031");
				change(_anna, "p -> scriniariusUnassignPayment($p)", onDay("05.02."));
				end("Power", "31.01.2031");
			}
			if (contractFirst) {
				// Within the days a late debit may take.
				assertEquals(190.0, balance("Power"));
				end("Power", "15.01.2031");
				change(_anna, "p -> scriniariusUnassignPayment($p)", onDay("05.02."));
			}
			assertEquals("06.01.2031 paid: Due on Jan 5, 2031", lines("Power", "01.06.2031"));
			assertEquals("[]", expected("01.06.2031"));

			change(_anna, "d -> $d.delete()", january);
			assertEquals("What is before the first statement is not asked for.", "", lines("Power", "01.06.2031"));
			change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
			assertEquals("06.01.2031 paid: Due on Jan 5, 2031", lines("Power", "01.06.2031"));
		}
	}

	/** A payment a month after the end is not booked by itself, in either order. */
	public void testAfterEnd() {
		for (boolean contractFirst : new boolean[] { true, false }) {
			clear();
			if (contractFirst) {
				ended();
			}
			add(_anna, _area, january(pay("06.01.", "95", "January")));
			add(_anna, _area, february("905", pay("20.02.", "95", "February")));
			if (!contractFirst) {
				ended();
			}
			assertEquals(95.0, balance("Power"));
			assertEquals("[Stadtwerke Musterstadt]", open());
			end("Power", null);
			assertEquals("The end is taken back.", 190.0, balance("Power"));
		}
	}

	/** What is left of the advance payments comes back when it is calculated. */
	public void testRefundAfterEnd() {
		ended();
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		add(_anna, _area, february("905", line("26.02.", PARTNER, "Guthaben Vertrag 4711", "24")));
		assertEquals(71.0, balance("Power"));
		assertEquals("[]", open());
	}

	private void ended() {
		change(_anna, """
			area -> p -> from -> end -> scriniariusCreateContract(area: $area, name: 'Power', partner: $p, number: '4711', amount: 95, from: $from, end: $end)""",
			_area, PARTNER, date("05.01.2031"), date("31.01.2031"));
	}

	/** A payment fails as soon as a statement covers its day, in either order, and is expected again without that statement. */
	public void testFailed() {
		for (boolean contractFirst : new boolean[] { true, false }) {
			clear();
			if (contractFirst) {
				contract("Power", "4711", "95", "05.01.2031");
			}
			add(_anna, _area, january(pay("06.01.", "95", "January")));
			if (!contractFirst) {
				contract("Power", "4711", "95", "05.01.2031");
			}
			assertEquals("[Power 05.02.2031 expected]", expected("28.02.2031"));

			TLObject february = add(_anna, _area, february("905"));
			String failed = """
				05.03.2031 expected
				05.02.2031 failed
				06.01.2031 paid: Due on Jan 5, 2031""";
			assertEquals(failed, lines("Power", "28.02.2031"));
			assertEquals("[Power 05.02.2031 failed]", expected("28.02.2031"));

			change(_anna, "d -> $d.delete()", february);
			assertEquals("[Power 05.02.2031 expected]", expected("28.02.2031"));
			change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
			assertEquals(failed, lines("Power", "28.02.2031"));

			// It comes late, with the next one.
			add(_anna, _area, march("905", pay("03.03.", "95", "February"), pay("05.03.", "95", "March")));
			assertEquals("""
				05.04.2031 expected
				05.03.2031 paid: Due on Mar 5, 2031
				03.03.2031 paid: Due on Feb 5, 2031
				06.01.2031 paid: Due on Jan 5, 2031""", lines("Power", "31.03.2031"));
		}
	}

	/** It is not said that a payment did not come beside an open one that may be it. */
	public void testOpenPaymentNamingPartner() {
		contract("Power", "4711", "95", "05.01.2031");
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		add(_anna, _area, february("905", line("05.02.", PARTNER, "Verträge 4711, 4712", "-155")));
		contract("Gas", "4712", "60", "05.01.2031");
		change(_anna, "p -> scriniariusUnassignPayment($p)", onDay("05.02."));
		assertEquals("""
			05.03.2031 expected
			05.02.2031 unclear
			06.01.2031 paid: Due on Jan 5, 2031""", lines("Power", "28.02.2031"));
	}

	/** Money that came back from the partner is not the payment that is missing. */
	public void testOpenRefund() {
		contract("Power", "4711", "95", "05.01.2031");
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		add(_anna, _area, february("905", line("05.02.", PARTNER, "Gutschrift", "95")));
		assertEquals("[Stadtwerke Musterstadt]", open());
		assertEquals("[Power 05.02.2031 failed]", expected("28.02.2031"));
	}

	/** Never paid: every bank account has to tell so. Paid once: only the one it was paid from, also after it changed. */
	public void testTwoBankAccounts() {
		dossiers(_area, List.of("Second"));
		account("Second", OTHER_IBAN);
		contract("Power", "4711", "95", "05.01.2031");
		add(_anna, _area, january());
		add(_anna, _area, pdf("2233445577", "01.01.", "10.01.", "500", "500"));
		assertEquals("[Power 05.01.2031 expected]", expected("31.01.2031"));
		add(_anna, _area, pdf("2233445577", "11.01.", "31.01.", "500", "500"));
		assertEquals("[Power 05.01.2031 failed]", expected("31.01.2031"));

		add(_anna, _area, pdf("2233445577", "01.02.", "28.02.", "500", "405", pay("05.02.", "95", "February")));
		add(_anna, _area, february("1000"));
		add(_anna, _area, march("1000"));
		assertEquals("The account that pays has no statement of March.", "[05.02.2031, 05.03.2031 expected]", paidAndNext("31.03.2031"));
		add(_anna, _area, pdf("2233445577", "01.03.", "31.03.", "405", "405"));
		assertEquals("[05.02.2031, 05.03.2031 failed]", paidAndNext("31.03.2031"));
	}

	/** The last day that was paid, and the state of the one after it. */
	private String paidAndNext(String today) {
		List<String> lines = List.of(lines("Power", today).split("\n"));
		int paid = 0;
		while (!lines.get(paid).contains(" paid")) {
			paid++;
		}
		return "[" + lines.get(paid).substring(0, 10) + ", " + lines.get(paid - 1) + "]";
	}

	// The amounts

	/** A new amount holds from its day; one of the same day is replaced. */
	public void testNewAmount() {
		TLObject power = contract("Power", "4711", "95", "05.01.2031");
		String add = "d -> amount -> from -> scriniariusAddAmount($d, $amount, $from)";
		change(_anna, add, power, 120.0, date("05.03.2031"));
		change(_anna, add, power, 100.0, date("05.02.2031"));
		change(_anna, add, power, 110.0, date("05.03.2031"));
		assertEquals("[95.0, 100.0, 110.0]", String.valueOf(eval(_anna,
			"d -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`).map(s -> $s.get(`scriniarius:ContractStep#amount`))", power)));
		assertRefused("no contract", add, dossier("House"), 1.0, date("05.03.2031"));
		assertRefused("above zero", add, power, 0.0, date("05.03.2031"));
		assertEquals("Stadtwerke Musterstadt · 4711 · 95.00 EUR per month · Next payment on Jan 5, 2031", english(_anna, "d -> t -> scriniariusContractState($d, $t)['text']", power, date("05.01.2031")));
	}

	// Rules of the model

	/** For every way of changing data, not only for the functions. */
	public void testRules() {
		TLObject power = contract("Power", "4711", "95", "05.01.2031");
		String contract = "d -> x -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#%s`, $x)";
		String step = "d -> x -> $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#steps`)[0].set(`scriniarius:ContractStep#%s`, $x)";
		assertRefused("ends before it begins", contract.formatted("end"), power, date("01.01.2031"));
		end("Power", "31.03.2031");
		assertRefused("ends before it begins", contract.formatted("start"), power, date("01.04.2031"));
		assertRefused("above zero", step.formatted("amount"), power, -1.0);
		assertRefused("two decimals", step.formatted("amount"), power, 1.005);
		assertRefused("same day", """
			d -> x -> { c = $d.get(`scriniarius:Dossier#contract`); $c.add(`scriniarius:Contract#steps`, new(`scriniarius:ContractStep`, $c)
			  ..set(`scriniarius:ContractStep#from`, $x)..set(`scriniarius:ContractStep#amount`, 5)); }""", power, date("05.01.2031"));
		assertRefused("keeps its account", "d -> $d.get(`scriniarius:Dossier#account`).delete()", power);
		assertRefused("keeps its account", "d -> scriniariusSetAccount($d, false)", power);
		assertRefused("currency", "d -> $d.get(`scriniarius:Dossier#account`).set(`scriniarius:Account#currency`, 'USD')", power);
		assertRefused("bank account", "d -> iban -> $d.get(`scriniarius:Dossier#account`).set(`scriniarius:Account#iban`, $iban)", power, OTHER_IBAN);
		assertRefused("bank account", "d -> p -> f -> scriniariusAddContract(dossier: $d, partner: $p, amount: 95, from: $f)", dossier("Giro"), PARTNER, date("05.01.2031"));

		TLObject other = area("Club", _anna);
		correspondents(other, List.of("Club partner"));
		assertRefused("", contract.formatted("partner"), power, eval(root(), "all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == 'Club partner').singleElement()"));

		// Without the functions: the account comes with the contract.
		TLObject plain = dossier("House / Repairs");
		change(_anna, """
			d -> from -> {
			  c = new(`scriniarius:Contract`, $d)..set(`scriniarius:Contract#start`, $from)..set(`scriniarius:Contract#number`, '  77 ');
			  $c.add(`scriniarius:Contract#steps`, new(`scriniarius:ContractStep`, $c)..set(`scriniarius:ContractStep#from`, $from)..set(`scriniarius:ContractStep#amount`, 5));
			  $d.set(`scriniarius:Dossier#contract`, $c);
			}""", plain, date("05.01.2031"));
		assertEquals("[EUR, 77]", String.valueOf(eval(_anna, "d -> [$d.get(`scriniarius:Dossier#account`).get(`scriniarius:Account#currency`), $d.get(`scriniarius:Dossier#contract`).get(`scriniarius:Contract#number`)]", plain)));

		// The dossier as a whole can go.
		change(_anna, "d -> $d.delete()", power);
		change(_anna, "d -> $d.delete()", plain);
		assertEquals(0, count("Contract") + count("ContractStep"));
	}

	/** An invoice of the contract leaves the dossier: the payment stays on the contract, unless it enters another account. */
	public void testNoSplit() {
		contract("Power", "4711", "95", "05.01.2031");
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		documents(_area, List.of(Map.of("title", "Bill", "correspondent", PARTNER)));
		TLObject bill = (TLObject) eval(root(), "all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Bill').singleElement()");
		String put = "b -> dossiers -> $b.set(`scriniarius:Document#dossiers`, $dossiers.toSet())";
		change(_anna, put, bill, List.of(dossier("Power")));
		change(_anna, "p -> b -> $p.set(`scriniarius:Payment#invoice`, $b)", onDay("06.01."), bill);

		change(root(), "d -> n -> new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#name`, $n)..set(`scriniarius:Dossier#area`, $d.get(`scriniarius:Dossier#area`))..set(`scriniarius:Dossier#parent`, $d)", dossier("Power"), "Bills");
		change(_anna, put, bill, List.of(dossier("Power / Bills")));
		assertEquals(95.0, balance("Power"));
		assertNull(eval(root(), "d -> $d.get(`scriniarius:Dossier#account`)", dossier("Power / Bills")));

		account("House", null);
		change(_anna, put, bill, List.of(dossier("Power")));
		change(_anna, put, bill, List.of(dossier("House")));
		assertEquals(0.0, balance("Power"));
		assertEquals(95.0, balance("House"));
	}

	/** Who has no access to the area learns nothing of its contracts. */
	public void testRights() {
		TLObject power = contract("Power", "4711", "95", "05.01.2031");
		assertEquals(null, eval(_ben, "d -> scriniariusContractState($d)", power));
		assertEquals("[]", String.valueOf(eval(_ben, "a -> scriniariusExpectedPayments($a)", _area)));
		assertEquals("[]", String.valueOf(eval(_ben, "all(`scriniarius:Contract`).toList()")));
		try {
			change(_ben, "d -> scriniariusRemoveContract($d)", power);
			fail("Refused.");
		} catch (RuntimeException expected) {
			assertEquals(1, count("Contract"));
		}
	}

	/** The partner of a contract is merged into another one, renamed and deleted. */
	public void testPartner() {
		TLObject power = contract("Power", null, "95", "05.01.2031");
		correspondents(_area, List.of("Musterenergie"));
		add(_anna, _area, january(line("06.01.", "Musterenergie GmbH", "January", "-95")));
		assertEquals(0.0, balance("Power"));
		String named = "name -> all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $name).singleElement()";
		change(_anna, "a -> b -> scriniariusMerge($a, $b)", eval(root(), named, PARTNER), eval(root(), named, "Musterenergie"));
		assertEquals(95.0, balance("Power"));

		assertTrue(String.valueOf(english(_anna, "c -> scriniariusDeleteQuestion($c)", eval(root(), named, "Musterenergie"))).contains("Contracts that lose their partner: 1"));
		change(_anna, "c -> $c.delete()", eval(root(), named, "Musterenergie"));
		assertEquals(1, count("Contract"));
		assertEquals(95.0, balance("Power"));
		assertNull(eval(_anna, "d -> scriniariusContractState($d)['partner']", power));
	}

	/** What "Dates" reads of all contracts says the same as the page of each. */
	public void testDatesAsPage() {
		contract("Power", "4711", "95", "05.01.2031");
		contract("Gas", "4712", "60", "15.01.2031");
		contract("Water", "4713", "30", "20.02.2031");
		add(_anna, _area, january(pay("06.01.", "95", "January")));
		add(_anna, _area, february("905"));
		add(_anna, _area, march("905", line("17.03.", PARTNER, "Vertrag 4712", "-60")));
		for (String today : List.of("10.01.2031", "28.02.2031", "02.04.2031", "20.05.2031")) {
			for (TLObject dossier : contracts()) {
				Map<?, ?> state = map(eval(_anna, "d -> t -> scriniariusContractState($d, $t)", dossier, date(today)));
				List<?> all = (List<?>) eval(_anna, "a -> t -> scriniariusExpectedPayments($a, $t)", _area, date(today));
				Map<?, ?> entry = all.stream().map(BankSamples::map).filter(e -> e.get("dossier") == dossier).findFirst().orElseThrow();
				assertEquals(today + " " + dossier, state.get("next"), entry.get("next"));
				assertEquals(today + " " + dossier, state.get("failed"), entry.get("failed"));
			}
		}
	}

	// What the tests ask for

	private static BinaryData january(Line... lines) {
		return statement("01.01.", "31.01.", "1000", lines);
	}

	private static BinaryData february(String opening, Line... lines) {
		return statement("01.02.", "28.02.", opening, lines);
	}

	private static BinaryData march(String opening, Line... lines) {
		return statement("01.03.", "31.03.", opening, lines);
	}

	private static Line pay(String day, String amount, String month) {
		return line(day, PARTNER, "Vertrag 4711, Abschlag Strom " + month, "-" + amount);
	}

	private static Date date(String day) {
		return day == null ? null : java.sql.Date.valueOf(parse(day));
	}

	private TLObject contract(String name, String number, String amount, String from) {
		return (TLObject) change(_anna, """
			area -> name -> partner -> number -> amount -> from ->
			  scriniariusCreateContract(area: $area, name: $name, partner: $partner, number: $number, amount: $amount, from: $from)""",
			_area, name, PARTNER, number, Double.valueOf(amount), date(from));
	}

	private void end(String path, String day) {
		change(_anna, "d -> end -> $d.get(`scriniarius:Dossier#contract`).set(`scriniarius:Contract#end`, $end)", dossier(path), date(day));
	}

	private static List<TLObject> contracts() {
		List<TLObject> result = new ArrayList<>();
		((Iterable<?>) eval(root(), "all(`scriniarius:Contract`).map(c -> $c.container()).toList()")).forEach(x -> result.add((TLObject) x));
		return result;
	}

	private String lines(String path, String today) {
		return ((List<?>) english(_anna, """
			d -> t -> scriniariusPaymentLines($d, $t).map(l -> dateFormat('dd.MM.yyyy').format($l['date']) + ' '
			  + if($l['computed'] == null, 'paid' + if($l['plan'] == null, '', ': ' + $l['plan']), $l['computed']))""", dossier(path), date(today)))
			.stream().map(String::valueOf).collect(Collectors.joining("\n"));
	}

	private String expected(String today) {
		return String.valueOf(eval(_anna, """
			a -> t -> scriniariusExpectedPayments($a, $t).map(e -> $e['dossier'].get(`scriniarius:Dossier#name`) + ' ' + dateFormat('dd.MM.yyyy').format($e['date']) + ' ' + $e['state'])""",
			_area, date(today)));
	}

	private static String open() {
		return String.valueOf(eval(root(), "all(`scriniarius:Payment`).filter(p -> scriniariusOpenAmount($p) != 0).map(p -> $p.get(`scriniarius:Payment#payee`)).toList()"));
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

	private void account(String path, String iban) {
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', $iban != null, [], $iban)", dossier(path), iban);
	}

	private void assertRefused(String reason, String script, Object... arguments) {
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
			return;
		}
		fail("Not refused: " + reason);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestContracts.class);
	}

}
