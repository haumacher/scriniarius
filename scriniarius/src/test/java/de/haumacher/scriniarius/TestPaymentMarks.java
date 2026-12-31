/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.ArtificialCamt;

/**
 * Tests payments that find their account by the marks of the dossiers, transfers between own accounts, and marks learned
 * when a person assigns a payment. No language model is asked.
 */
public class TestPaymentMarks extends BasicTestCase {

	private static final Line KORB_1 = line("05.01.", "Supermarkt Musterkorb", "Filiale 12", "-20");

	private static final Line KORB_2 = line("12.01.", "Supermarkt Musterkorb", "Filiale 7", "-30");

	private static final Line PARCEL = line("14.01.", "Versandhaus Musterpaket", "Order 4711", "-40");

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _giro;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("marks-test-anna");
		_ben = FilingFixture.account("marks-test-ben");
		clear();
	}

	private void clear() {
		clearArchive();
		// One that is taken out of its dossier, but not deleted, is not deleted with it.
		change(root(), "all(`scriniarius:Mark`).delete()");
		_area = area("Home of Anna", _anna);
		dossiers(_area, List.of("Giro", "Savings", "Groceries", "House / Repairs / Roof", "House / Garden", "Contracts"));
		_giro = accountAt("Giro", IBAN);
		accountAt("Groceries", null);
	}

	// By marks

	/** The statement comes when the mark is there. */
	public void testMarkFirst() {
		correspondents(_area, List.of("Supermarkt Musterkorb GmbH"));
		mark(_area, "Groceries", null, "Supermarkt Musterkorb GmbH");
		add(_anna, _area, january(KORB_1, PARCEL, KORB_2));
		assertPayments("""
			05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb GmbH)
			12 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb GmbH)
			14 Versandhaus Musterpaket: open""");
		assertEquals("Automatically assigned: Groceries, because of Supermarkt Musterkorb GmbH", because(_anna, onDay(5)));
		assertNull("Nobody else sees that.", because(_ben, onDay(5)));
		assertNull(because(_anna, onDay(14)));
		assertEquals(1.0, eval(_anna, "a -> scriniariusOpenItemCount($a)", _area));
		assertEquals(50.0, balance("Groceries"));
	}

	/** The mark comes when the payments are there. */
	public void testPaymentsFirst() {
		add(_anna, _area, january(KORB_1, PARCEL, KORB_2));
		learn("Groceries", "Supermarkt Musterkorb");
		assertPayments("""
			05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			12 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			14 Versandhaus Musterpaket: open""");
	}

	/** Each document alone and both in either order: the export writes in capitals and cuts the payee. */
	public void testStatementAndExport() {
		BinaryData statement = january(KORB_1, KORB_2);
		BinaryData export = export("01.02.", "01.01.", "31.01.", "950", KORB_1, KORB_2);
		for (List<BinaryData> files : List.of(List.of(statement), List.of(export), List.of(statement, export), List.of(export, statement))) {
			clear();
			learn("Groceries", "Supermarkt Musterkorb");
			files.forEach(file -> add(_anna, _area, file));
			assertEquals(2, count("Payment"));
			assertEquals(4, count("Posting"));
			assertEquals(50.0, balance("Groceries"));

			// Booked again, nothing changes.
			String before = books();
			eval(root(), "all(`scriniarius:Document`)");
			for (Object document : (Iterable<?>) eval(root(), "all(`scriniarius:Document`).toList()")) {
				book(_anna, (TLObject) document);
			}
			assertEquals(before, books());
		}
	}

	/** A payee the export has cut so much that nothing fits is completed by the statement: compared again. */
	public void testPayeeCompleted() {
		Line line = line("05.01.", "Kartenzahlung Supermarkt Musterkorb", "Filiale 12", "-20");
		learn("Groceries", "Supermarkt Musterkorb");
		add(_anna, _area, export("01.02.", "01.01.", "31.01.", "980", line));
		assertPayments("05 KARTENZAHLUNG SUPERM: open");
		add(_anna, _area, january(line));
		assertPayments("05 Kartenzahlung Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)");
	}

	/** By a number in the purpose, by both, and by the correspondent alone. */
	public void testNumbers() {
		correspondents(_area, List.of("Musterstrom"));
		for (String dossier : List.of("House", "House / Garden", "House / Repairs", "Contracts")) {
			accountAt(dossier, null);
		}
		mark(_area, "House / Garden", "GA-77 12", null);
		mark(_area, "House / Repairs", "4711", "Musterstrom");
		add(_anna, _area, january(
			line("02.01.", "Gartenbau Beispiel", "Invoice GA-7712 of January", "-10"),
			line("03.01.", "Gartenbau Beispiel", "Invoice GA-77123", "-10"),
			line("04.01.", "Musterstrom", "Contract 4711", "-10"),
			line("05.01.", "Musterstrom", "Contract 4712", "-10"),
			line("06.01.", "Somebody", "Contract 4711", "-10")));
		assertPayments("""
			02 Gartenbau Beispiel: Garden (GA-77 12)
			03 Gartenbau Beispiel: open
			04 Musterstrom: Repairs (Musterstrom, 4711)
			05 Musterstrom: open
			06 Somebody: open""");
	}

	/** The lowest dossier wins. The dossiers above have to fit, too, if they have marks. */
	public void testLowest() {
		correspondents(_area, List.of("Dachdecker Beispiel", "Other"));
		accountAt("House / Repairs", null);
		accountAt("House / Repairs / Roof", null);
		mark(_area, "House / Repairs", null, "Dachdecker Beispiel");
		mark(_area, "House / Repairs / Roof", null, "Dachdecker Beispiel");
		add(_anna, _area, january(line("02.01.", "Dachdecker Beispiel", "Invoice", "-10")));
		assertPayments("02 Dachdecker Beispiel: Roof (Dachdecker Beispiel)");

		mark(_area, "House", null, "Other");
		add(_anna, _area, february("990", line("02.02.", "Dachdecker Beispiel", "Invoice", "-10")));
		assertPayments("""
			02 Dachdecker Beispiel: Roof (Dachdecker Beispiel)
			02 Dachdecker Beispiel: open""");
		assertEquals("""
			{text=null, message=Such payments cannot always be assigned here: none of the marks of the dossier "House" above it fits them.}""",
			String.valueOf(english(_anna, "d -> { q = scriniariusPayeeQuestion(all(`scriniarius:Payment`).filter(p -> scriniariusOpenAmount($p) != 0).toList(), $d); "
				+ "{ \"text\": $q[\"text\"], \"message\": toString($q[\"message\"]) }; }", dossierWithoutMark())));
	}

	/** A dossier below the one with the marks, with an account. */
	private TLObject dossierWithoutMark() {
		accountAt("House / Garden", null);
		return dossier("House / Garden");
	}

	/** A dossier without account does not count, but gets the payment in addition if it is the only one. */
	public void testWithoutAccount() {
		correspondents(_area, List.of("Musterstrom"));
		mark(_area, "Contracts", null, "Musterstrom");
		add(_anna, _area, january(line("02.01.", "Musterstrom", "January", "-10")));
		assertPayments("02 Musterstrom: open");
		assertEquals("[]", furtherOf(2));

		accountAt("House", null);
		mark(_area, "House", null, "Musterstrom");
		assertPayments("02 Musterstrom: House (Musterstrom)");
		assertEquals("[Contracts]", furtherOf(2));

		// Of two, none.
		mark(_area, "Savings", null, "Musterstrom");
		add(_anna, _area, february("990", line("05.02.", "Musterstrom", "February", "-10")));
		assertEquals("[]", furtherOf(5));
	}

	/** Several fit: it stays open and names them, and a person chooses. Without one of them, the other is the only one. */
	public void testSeveral() {
		correspondents(_area, List.of("Handwerker Beispiel"));
		for (String dossier : List.of("House / Garden", "Contracts")) {
			accountAt(dossier, null);
			mark(_area, dossier, null, "Handwerker Beispiel");
		}
		add(_anna, _area, january(line("02.01.", "Handwerker Beispiel", "January", "-10"), line("03.01.", "Handwerker Beispiel", "Repair", "-10")));
		assertEquals("[[Contracts or Garden? · Repair, 2], [Contracts or Garden? · January, 2]]",
			String.valueOf(english(_anna, "a -> scriniariusOpenItems($a).map(i -> [$i['details'], round($i['choices'].size()).toString()])", _area)).replace("2.0", "2"));
		assertEquals("[Contracts, House / Garden]", String.valueOf(eval(_anna, "p -> scriniariusPaymentDossiers($p).map(d -> $d.get(`scriniarius:Dossier#path`))", onDay(2))));
		assertEquals("[]", String.valueOf(eval(_ben, "p -> scriniariusPaymentDossiers($p)", onDay(2))));

		assign(onDay(2), "House / Garden");
		assertPayments("""
			02 Handwerker Beispiel: Garden
			03 Handwerker Beispiel: open""");
		change(_anna, "d -> $d.get(`scriniarius:Dossier#marks`).foreach(m -> $m.delete())", dossier("House / Garden"));
		assertPayments("""
			02 Handwerker Beispiel: Garden
			03 Handwerker Beispiel: Contracts (Handwerker Beispiel)""");
	}

	/** Entered by hand without an account: as from a statement. With an account, a person has said where it belongs. */
	public void testEnteredByHand() {
		learn("Groceries", "Supermarkt Musterkorb");
		accountAt("House", null);
		enter("Supermarkt Musterkorb", null);
		enter("Supermarkt Musterkorb", "House");
		enter("Supermarkt", null);
		assertPayments("""
			10 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			10 Supermarkt Musterkorb: House
			10 Supermarkt: open""");
		// Somebody corrects the payee.
		change(_anna, "all(`scriniarius:Payment`).filter(p -> scriniariusOpenAmount($p) != 0).foreach(p -> $p.set(`scriniarius:Payment#payee`, 'SUPERMARKT MUSTERKORB 7'))");
		assertPayments("""
			10 SUPERMARKT MUSTERKORB 7: Groceries (Supermarkt Musterkorb)
			10 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			10 Supermarkt Musterkorb: House""");
	}

	private void enter(String payee, String dossier) {
		change(_anna, "from -> to -> payee -> scriniariusAddPayment(from: $from, to: $to, amount: 10, date: dateFormat(\"yyyy-MM-dd\").parse(\"2031-01-10\"), payee: $payee)",
			_giro, dossier == null ? null : accountOf(dossier), payee);
	}

	// What a person has decided

	/** Taken back, moved or split, whatever comes afterwards. */
	public void testDecided() {
		accountAt("House", null);
		for (String script : List.of("p -> d -> scriniariusUnassignPayment($p)", "p -> d -> scriniariusReleasePayments([$p], scriniariusPaymentDossiers($p)[0])",
			"p -> d -> $p.get(`scriniarius:Payment#postings`)[1].delete()",
			"p -> d -> { scriniariusUnassignPayment($p); scriniariusLearnPayee($d, 'Another one'); }",
			"p -> d -> { scriniariusMovePayments([$p], $d, null); scriniariusUnassignPayment($p); }")) {
			clear();
			accountAt("House", null);
			learn("Groceries", "Supermarkt Musterkorb");
			TLObject document = add(_anna, _area, january(KORB_1));
			change(_anna, script, onDay(5), dossier("House"));
			assertPayments("05 Supermarkt Musterkorb: open");
			assertNull(because(_anna, onDay(5)));

			// Neither the same document nor an export nor another mark brings it back.
			book(_anna, document);
			add(_anna, _area, export("01.02.", "01.01.", "31.01.", "980", KORB_1));
			learn("Groceries", "Musterkorb");
			assertPayments("05 Supermarkt Musterkorb: open");
		}
	}

	/** Moved to another account by a person, it is no automatic assignment any more, and stays when the marks change. */
	public void testMoved() {
		accountAt("House", null);
		learn("Groceries", "Supermarkt Musterkorb");
		add(_anna, _area, january(KORB_1, KORB_2));
		assign(onDay(5), "House");
		change(_anna, "p -> a -> b -> scriniariusSplitPayment($p, [{ 'account': $a, 'amount': 10 }, { 'account': $b, 'amount': 20 }])", onDay(12), accountOf("House"),
			accountOf("Groceries"));
		change(_anna, "d -> $d.set(`scriniarius:Dossier#marks`, [])", dossier("Groceries"));
		learn("Contracts", "Supermarkt Musterkorb");
		assertPayments("""
			05 Supermarkt Musterkorb: House
			12 Supermarkt Musterkorb: House, Groceries""");
	}

	/** An amount corrected later leaves the assignment what it was. */
	public void testAmountChanged() {
		learn("Groceries", "Supermarkt Musterkorb");
		enter("Supermarkt Musterkorb", null);
		change(_anna, "p -> scriniariusChangePayment($p, 12, false)", onDay(10));
		assertPayments("10 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)");
		assertEquals(12.0, balance("Groceries"));
	}

	/** The marks go, the payments stay where they are, and the page still tells why. */
	public void testMarkRemoved() {
		learn("Groceries", "Supermarkt Musterkorb");
		add(_anna, _area, january(KORB_1));
		change(_anna, "d -> $d.set(`scriniarius:Dossier#marks`, [])", dossier("Groceries"));
		add(_anna, _area, february("980", line("05.02.", "Supermarkt Musterkorb", "Filiale 12", "-20")));
		assertPayments("""
			05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			05 Supermarkt Musterkorb: open""");
	}

	/** The account is deleted: open. What the application has assigned finds the next one, what a person has does not. */
	public void testAccountDeleted() {
		learn("Groceries", "Supermarkt Musterkorb");
		add(_anna, _area, january(KORB_1, KORB_2, PARCEL));
		assign(onDay(14), "Groceries");
		assertPayments("""
			05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			12 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			14 Versandhaus Musterpaket: Groceries""");
		change(_anna, "a -> $a.delete()", accountOf("Groceries"));
		assertPayments("""
			05 Supermarkt Musterkorb: open
			12 Supermarkt Musterkorb: open
			14 Versandhaus Musterpaket: open""");
		assertNull(because(_anna, onDay(5)));

		learn("House", "Versandhaus Musterpaket");
		accountAt("House", null);
		accountAt("Groceries", null);
		assertPayments("""
			05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			12 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			14 Versandhaus Musterpaket: open""");
	}

	/** The account of the statement is deleted and comes back: the payments keep what they are assigned to. */
	public void testStatementAccountDeleted() {
		learn("Groceries", "Supermarkt Musterkorb");
		add(_anna, _area, january(KORB_1, PARCEL));
		String before = payments();
		change(_anna, "a -> $a.delete()", _giro);
		accountAt("Giro", IBAN);
		assertEquals(before, payments());
		assertEquals(20.0, balance("Groceries"));
	}

	/** The marks of one area say nothing about another, with correspondents of the same name in both. */
	public void testTwoAreas() {
		TLObject other = area("Club of Ben", _ben);
		dossiers(other, List.of("Cash", "Food"));
		TLObject food = (TLObject) eval(root(), "a -> $a.get(`scriniarius:Area#dossiers`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Food').singleElement()", other);
		change(_ben, "d -> { scriniariusAddAccount($d); scriniariusLearnPayee($d, 'Supermarkt Musterkorb'); }", food);
		add(_anna, _area, january(KORB_1));
		assertPayments("05 Supermarkt Musterkorb: open");

		learn("Groceries", "Supermarkt Musterkorb");
		assertPayments("05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)");
		assertEquals("One in each area.", 2, count("Correspondent"));
	}

	/** Renamed and merged, the marks still fit, by the former names, too. */
	public void testMergedCorrespondents() {
		learn("Groceries", "Supermarkt Musterkorb");
		correspondents(_area, List.of("Musterkorb Handels GmbH"));
		change(root(), "a -> b -> scriniariusMerge($a, $b)", correspondent("Supermarkt Musterkorb"), correspondent("Musterkorb Handels GmbH"));
		add(_anna, _area, january(KORB_1));
		assertPayments("05 Supermarkt Musterkorb: Groceries (Musterkorb Handels GmbH)");

		// The payee is known by the further name: no second correspondent, and no second mark.
		learn("Groceries", "Supermarkt Musterkorb");
		assertEquals(1, count("Correspondent"));
		assertEquals(1, count("Mark"));

		// Merging brings what fits now.
		add(_anna, _area, february("980", line("05.02.", "Korbmarkt Beispiel", "", "-20")));
		correspondents(_area, List.of("Korbmarkt Beispiel"));
		assertEquals("open", state(onPayee("Korbmarkt Beispiel")));
		change(root(), "a -> b -> scriniariusMerge($a, $b)", correspondent("Korbmarkt Beispiel"), correspondent("Musterkorb Handels GmbH"));
		assertEquals("assigned", state(onPayee("Korbmarkt Beispiel")));
	}

	private static Object state(TLObject payment) {
		return eval(root(), "p -> $p.get(`scriniarius:Payment#state`).get(`tl.model:TLClassifier#name`)", payment);
	}

	private static TLObject correspondent(String name) {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $name).singleElement()", name);
	}

	/** A dossier moves below one whose marks do not fit, and back. */
	public void testDossierMoved() {
		correspondents(_area, List.of("Other"));
		mark(_area, "House", null, "Other");
		TLObject groceries = dossier("Groceries");
		change(_anna, "d -> to -> { $d.set(`scriniarius:Dossier#parent`, $to); scriniariusLearnPayee($d, 'Supermarkt Musterkorb'); }", groceries, dossier("House"));
		add(_anna, _area, january(KORB_1));
		assertPayments("05 Supermarkt Musterkorb: open");
		change(_anna, "d -> $d.set(`scriniarius:Dossier#parent`, null)", groceries);
		assertPayments("05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)");
	}

	// Transfers

	private static final String OUT = "Transfer to DE67 9000 0017 2233 4455 77";

	private static final String IN = "Transfer from DE73 9000 0017 2233 4455 66";

	private static BinaryData savings(Line line) {
		return pdf("2233445577", "01.01.", "31.01.", "0", line.amount(), line);
	}

	/** Each statement states the IBAN of the other account: one payment, whichever comes first. */
	public void testTransfer() {
		BinaryData out = january(line("10.01.", "Anna Example", OUT, "-200"));
		BinaryData in = savings(line("11.01.", "Anna Example", IN, "200"));
		for (List<BinaryData> files : List.of(List.of(out, in), List.of(in, out))) {
			clear();
			TLObject savings = accountAt("Savings", OTHER_IBAN);
			add(_anna, _area, files.get(0));
			assertEquals(1, count("Payment"));
			assertEquals("Nobody has to do anything.", 0.0, eval(_anna, "a -> scriniariusOpenItemCount($a)", _area));
			add(_anna, _area, files.get(1));
			assertEquals(1, count("Payment"));
			assertEquals(2, count("Posting"));
			assertEquals(2, count("PostingSource"));
			assertEquals(200.0, balance("Savings"));
			assertEquals(800.0, balance("Giro"));

			// Taken apart by a person, the halves stay apart.
			TLObject payment = (TLObject) eval(root(), "all(`scriniarius:Payment`).singleElement()");
			assertTrue(because(_anna, payment), because(_anna, payment).contains("because of IBAN DE"));
			change(_anna, "p -> scriniariusUnassignPayment($p)", payment);
			learn("Groceries", "Somebody");
			assertEquals(2, count("Payment"));
			assertEquals(2.0, eval(_anna, "a -> scriniariusOpenItemCount($a)", _area));
			assertEquals(200.0, balance("Savings"));
			assertNotNull(savings);
		}
	}

	/** Only one of them states the IBAN: the other half, which is there already, is joined. */
	public void testTransferStatedOnce() {
		accountAt("Savings", OTHER_IBAN);
		add(_anna, _area, savings(line("11.01.", "Anna Example", "Saved", "200")));
		assertEquals(1.0, eval(_anna, "a -> scriniariusOpenItemCount($a)", _area));
		add(_anna, _area, january(line("10.01.", "Anna Example", OUT, "-200")));
		assertEquals(1, count("Payment"));
		assertEquals(0.0, eval(_anna, "a -> scriniariusOpenItemCount($a)", _area));
	}

	/** Two lines may be the other half, and nothing tells which one: left to a person. */
	public void testTransferUnclear() {
		accountAt("Savings", OTHER_IBAN);
		add(_anna, _area, pdf("2233445577", "01.01.", "31.01.", "0", "400", line("11.01.", "Max Beispiel", "Present", "200"), line("11.01.", "Hammer Ltd.", "Refund", "200")));
		add(_anna, _area, january(line("10.01.", "Anna Example", OUT, "-200")));
		assertEquals(3, count("Payment"));
		assertEquals(3, count("Posting"));
		assertEquals(400.0, balance("Savings"));
	}

	/** The other account gets its IBAN, or comes at all, when the statement is booked already. */
	public void testTransferAccountLater() {
		add(_anna, _area, january(line("10.01.", "Anna Example", OUT, "-200")));
		add(_anna, _area, savings(line("11.01.", "Anna Example", IN, "200")));
		assertEquals(1, count("Payment"));
		accountAt("Savings", OTHER_IBAN);
		assertEquals(1, count("Payment"));
		assertEquals(2, count("PostingSource"));
		assertEquals(0.0, eval(_anna, "a -> scriniariusOpenItemCount($a)", _area));
	}

	// Learning

	/** What is asked when somebody assigns payments. */
	public void testQuestion() {
		accountAt("House", null);
		accountAt("Savings", OTHER_IBAN);
		add(_anna, _area, january(line("02.01.", "REWE SAGT DANKE 1234 BERLIN", "", "-1"), line("03.01.", "REWE SAGT DANKE 77 KIEL", "", "-1"),
			line("04.01.", "Rewe Markt GmbH", "", "-1"), line("05.01.", "Somebody", "", "-1"), PARCEL));
		assertEquals("REWE", question("Groceries", 2));
		assertEquals("REWE", question("Groceries", 2, 3));
		assertNull("Different payees", question("Groceries", 2, 5));
		assertNull("No account", question("Contracts", 2));
		assertNull("Money somebody has", question("Savings", 2));

		assertEquals("[2.0, Fits 2 other open payments., null]", effect("Groceries", "REWE", 2));
		assertEquals("[1.0, Fits 1 other open payment., null]", effect("Groceries", "rewe", 2, 4));
		assertEquals("[0.0, Fits no other open payment., null]", effect("Groceries", "Versandhaus", 14));
		assertEquals("[0.0, null, \"REWE Markt\" does not occur as whole words in \"REWE SAGT DANKE 1234 BERLIN\".]", effect("Groceries", "REWE Markt", 2));
		assertEquals("[0.0, null, Enter at least three letters.]", effect("Groceries", " A. ", 2));
		assertEquals("Nothing is remembered.", 0, count("Correspondent"));

		assign(onDay(14), "Groceries");
		assertEquals("Without a yes, the same question again.", "Versandhaus Musterpaket", question("House", 14));
		assertEquals(0, count("Mark"));
		change(_anna, "p -> d -> { scriniariusMovePayments([$p], $d, null); scriniariusLearnPayee($d, 'REWE'); }", onDay(2), dossier("Groceries"));
		assertPayments("""
			02 REWE SAGT DANKE 1234 BERLIN: Groceries
			03 REWE SAGT DANKE 77 KIEL: Groceries (REWE)
			04 Rewe Markt GmbH: Groceries (REWE)
			05 Somebody: open
			14 Versandhaus Musterpaket: Groceries""");
		assertNull("The mark is there.", question("Groceries", 2));
		assertEquals("For another account", "REWE", question("House", 2));

		// Nothing to ask for one that is split.
		change(_anna, "p -> a -> b -> scriniariusSplitPayment($p, [{ 'account': $a, 'amount': 20 }, { 'account': $b, 'amount': 20 }])", onDay(14), accountOf("House"),
			accountOf("Groceries"));
		assertNull(question("House", 14));
	}

	/** Three contracts with one payee, whose debits have a mandate for each: that is what tells them apart. */
	public void testMandate() {
		correspondents(_area, List.of("Mobilfunk Muster GmbH"));
		accountAt("Contracts", null);
		accountAt("House", null);
		debits(debit("02.01.", "M-1"), debit("03.01.", "M-2"), debit("04.01.", "M-1"), debit("05.01.", null), debit("06.01.", "M-3"));
		assertEquals("[Mobilfunk Muster GmbH, M-1, true, null]", questions("Contracts", 2));
		assertEquals("[Mobilfunk Muster GmbH, M-1, true, null]", questions("Contracts", 2, 4));
		assertEquals("A mandate used once", "[Mobilfunk Muster GmbH, M-2, false, null]", questions("Contracts", 3));
		assertEquals("Different mandates", "[Mobilfunk Muster GmbH, null, false, null]", questions("Contracts", 2, 3));
		assertEquals("[Mobilfunk Muster GmbH, null, false, null]", questions("Contracts", 5));

		String effect = "list -> d -> not -> { e = scriniariusMandateEffect($list, $d, 'M-1', null, $not); [$e['number'], toString($e['message']), if($e['refusal'] == null, null, toString($e['refusal']))]; }";
		assertEquals("[1.0, Fits 1 other open payment., null]", String.valueOf(english(_anna, effect, onDays(2), dossier("Contracts"), null)));
		assertEquals("[0.0, , The purpose contains \"Tarif\": Tarif S]", String.valueOf(english(_anna, effect, onDays(2), dossier("Contracts"), "Tarif")));
		assertNull(eval(_ben, "list -> d -> scriniariusMandateEffect($list, $d, 'M-1')", onDays(2), dossier("Contracts")));

		// Learned twice, it is one mark.
		for (int time = 0; time < 2; time++) {
			change(_anna, "d -> scriniariusLearnMandate($d, 'M-1')", dossier("Contracts"));
		}
		change(_anna, "d -> scriniariusLearnMandate($d, 'M-2')", dossier("House"));
		assertEquals("[M-1, M-2]", eval(root(), "all(`scriniarius:Mark`).map(m -> $m.get(`scriniarius:Mark#number`)).sort()").toString());
		assertPayments("""
			02 Mobilfunk Muster GmbH: Contracts (Mandats-ID M-1)
			03 Mobilfunk Muster GmbH: House (Mandats-ID M-2)
			04 Mobilfunk Muster GmbH: Contracts (Mandats-ID M-1)
			05 Mobilfunk Muster GmbH: open
			06 Mobilfunk Muster GmbH: open""");
		assertNull("The mark is there.", eval(_anna, "list -> d -> scriniariusPayeeQuestion($list, $d)", onDays(2), dossier("Contracts")));
		assertRefused(() -> change(_anna, "d -> scriniariusLearnMandate($d, ' ')", dossier("Contracts")));
		assertRefused(() -> change(_ben, "d -> scriniariusLearnMandate($d, 'M-3')", dossier("Contracts")));
	}

	private String questions(String dossier, int... days) {
		return String.valueOf(eval(_anna, "list -> d -> { q = scriniariusPayeeQuestion($list, $d); [$q['text'], $q['mandate'], $q['recurring'], $q['message']]; }", onDays(days),
			dossier(dossier)));
	}

	private static ArtificialCamt.Entry debit(String day, String mandate) {
		return new ArtificialCamt.Entry("-20", parse(day).toString(), "LASTSCHRIFT", new ArtificialCamt.Detail("NOTPROVIDED", mandate, null, null, null, null,
			new ArtificialCamt.Party("Mobilfunk Muster GmbH", null, null), "Tarif S", ""));
	}

	private void debits(ArtificialCamt.Entry... entries) {
		TLObject file = add(_anna, _area, xml(ArtificialCamt.message("053", 8, "2031-01-31T20:00:00").withBalance("PRCD", "2031-01-01", "1000")
			.withBalance("CLBD", "2031-01-31", String.valueOf(1000 - 20 * entries.length)).with(entries)));
		assertEquals("booked", BankSamples.state(file));
	}

	/** Payments that other marks fit, too, stay open: the person is told so beforehand. */
	public void testEffectUnclear() {
		correspondents(_area, List.of("Supermarkt"));
		for (String dossier : List.of("House", "Contracts")) {
			accountAt(dossier, null);
			mark(_area, dossier, null, "Supermarkt");
		}
		add(_anna, _area, january(KORB_1, KORB_2));
		assertEquals("[0.0, Fits no other open payment. Staying open, since another account fits, too: 1, null]", effect("Groceries", "Musterkorb", 5));
	}

	/** The employer pays the salary and refunds expenses: only the salary belongs to its account. */
	public void testPurpose() {
		accountAt("Contracts", null);
		add(_anna, _area, january(
			line("02.01.", "Muster AG", "LOHN / GEHALT 01/31", "100"),
			line("03.01.", "Muster AG", "Auslagen bis Dezember", "10"),
			line("04.01.", "Muster AG", "Gehalt 01/2031", "100"),
			line("05.01.", "Muster AG", "Bonus", "20"),
			line("06.01.", "Muster AG", "Gehalt und / oder Auslagen", "30"),
			line("07.01.", "Somebody", "Gehalt", "40")));
		assertEquals("[4.0, Fits 4 other open payments., null]", effect("Contracts", "Muster AG", null, null, 4));
		assertEquals("[2.0, Fits 2 other open payments., null]", effect("Contracts", "Muster AG", "gehalt", " ", 4));
		assertEquals("[2.0, Fits 2 other open payments., null]", effect("Contracts", "Muster AG", null, "Auslagen", 4));
		assertEquals("[1.0, Fits 1 other open payment., null]", effect("Contracts", "Muster AG", "Gehalt", "Auslagen", 4));
		assertEquals("[2.0, Fits 2 other open payments., null]", effect("Contracts", "Muster AG", "Gehalt|Bonus", "Auslagen", 4));
		assertEquals("[2.0, Fits 2 other open payments., null]", effect("Contracts", "Muster AG", "^(?!.*Auslagen)", null, 4));
		assertEquals("[0.0, null, The purpose does not contain \"Bonus\": Gehalt 01/2031]", effect("Contracts", "Muster AG", "Bonus", null, 4));
		assertEquals("[0.0, null, The purpose contains \"\\d{4}\": Gehalt 01/2031]", effect("Contracts", "Muster AG", null, "\\d{4}", 4));
		assertEquals("[0.0, null, \"Gehalt (\" is no regular expression. Write a \\ before a character like ( or + that is meant as it is.]",
			effect("Contracts", "Muster AG", "Gehalt (", null, 4));

		change(_anna, "d -> scriniariusLearnPayee($d, 'Muster AG', ' Gehalt|Bonus ', 'Auslagen')", dossier("Contracts"));
		assertPayments("""
			02 Muster AG: Contracts (Muster AG, Gehalt|Bonus)
			03 Muster AG: open
			04 Muster AG: Contracts (Muster AG, Gehalt|Bonus)
			05 Muster AG: Contracts (Muster AG, Gehalt|Bonus)
			06 Muster AG: open
			07 Somebody: open""");

		// The expenses go somewhere else, and the same again adds no second mark.
		assertEquals("Muster AG", question("Groceries", 3));
		for (int time = 0; time < 2; time++) {
			change(_anna, "d -> scriniariusLearnPayee($d, 'Muster AG', 'Auslagen', null)", dossier("Groceries"));
		}
		assertEquals(2, count("Mark"));
		assertEquals(1, count("Correspondent"));
		add(_anna, _area, february("990", line("02.02.", "Muster AG", "Auslagen Januar", "5"), line("03.02.", "Muster AG", "Gehalt 02/2031", "100")));
		assertPayments("""
			02 Muster AG: Contracts (Muster AG, Gehalt|Bonus)
			02 Muster AG: Groceries (Muster AG, Auslagen)
			03 Muster AG: Contracts (Muster AG, Gehalt|Bonus)
			03 Muster AG: Groceries (Muster AG, Auslagen)
			04 Muster AG: Contracts (Muster AG, Gehalt|Bonus)
			05 Muster AG: Contracts (Muster AG, Gehalt|Bonus)
			06 Muster AG: Groceries (Muster AG, Auslagen)
			07 Somebody: open""");
	}

	/** A change of what the purpose must contain is a change of the mark: open payments are compared again. */
	public void testPurposeChanged() {
		accountAt("Contracts", null);
		add(_anna, _area, january(line("02.01.", "Muster AG", "Gehalt", "100"), line("03.01.", "Somebody", "Miete (Garage)", "-10")));
		change(_anna, "d -> scriniariusLearnPayee($d, 'Muster AG', 'Lohn', null)", dossier("Contracts"));
		assertPayments("02 Muster AG: open\n03 Somebody: open");
		change(_anna, "d -> $d.get(`scriniarius:Dossier#marks`).foreach(m -> $m.set(`scriniarius:Mark#purpose`, 'Gehalt'))", dossier("Contracts"));
		assertPayments("02 Muster AG: Contracts (Muster AG, Gehalt)\n03 Somebody: open");

		// The purpose alone, with characters that mean something in an expression.
		change(_anna, "d -> $d.add(`scriniarius:Dossier#marks`, new(`scriniarius:Mark`, $d)..set(`scriniarius:Mark#purpose`, 'miete (garage)'))", dossier("Groceries"));
		assertPayments("02 Muster AG: Contracts (Muster AG, Gehalt)\n03 Somebody: Groceries (miete (garage))");
	}

	/** What cannot be meant is refused, whoever enters it. */
	public void testPurposeRefused() {
		String add = "d -> purpose -> not -> $d.add(`scriniarius:Dossier#marks`, new(`scriniarius:Mark`, $d)..set(`scriniarius:Mark#purpose`, $purpose)..set(`scriniarius:Mark#notPurpose`, $not))";
		for (String[] texts : new String[][] { { "Gehalt (", null }, { "Gehalt", "[a" }, { null, "Auslagen" }, { ".*", null }, { "^(?!.*Auslagen)", null } }) {
			assertRefused(() -> change(_anna, add, dossier("Groceries"), texts[0], texts[1]));
		}
		assertEquals(0, count("Mark"));
	}

	/** Merging correspondents joins only marks that say the same about the purpose. */
	public void testPurposeMerged() {
		change(_anna, "d -> { scriniariusLearnPayee($d, 'Muster AG', 'Gehalt', null); scriniariusLearnPayee($d, 'Muster Holding', 'Gehalt', null); "
			+ "scriniariusLearnPayee($d, 'Muster Holding', 'Bonus', null); }", dossier("Groceries"));
		assertEquals(3, count("Mark"));
		change(root(), "a -> b -> scriniariusMerge($a, $b)", correspondent("Muster Holding"), correspondent("Muster AG"));
		assertEquals("[Bonus, Gehalt]", String.valueOf(eval(root(), "all(`scriniarius:Mark`).map(m -> $m.get(`scriniarius:Mark#purpose`)).sort()")));
	}

	/** Who may not write in the area cannot learn there. */
	public void testAccess() {
		BasicTestCase.assertEquals(null, eval(_ben, "d -> scriniariusPayeeEffect([], $d, 'REWE')", dossier("Groceries")));
		assertRefused(() -> change(_ben, "d -> scriniariusLearnPayee($d, 'REWE')", dossier("Groceries")));
		assertRefused(() -> change(_anna, "d -> scriniariusLearnPayee($d, 'A')", dossier("Groceries")));
		assertEquals(0, count("Mark"));
		assertEquals(0, count("Correspondent"));
	}

	private static void assertRefused(Runnable action) {
		try {
			action.run();
		} catch (RuntimeException ex) {
			return;
		}
		fail("Expected a refusal.");
	}

	/** One mark for both: a document of the correspondent goes to the dossier that has learned it from a payment. */
	public void testDocuments() {
		learn("Groceries", "Supermarkt Musterkorb");
		documents(_area, List.of(Map.of("title", "Receipt", "correspondent", "Supermarkt Musterkorb")));
		assertEquals("[Groceries]", String.valueOf(eval(root(), """
			{ d = all(`scriniarius:Document`).singleElement(); scriniariusMatching($d).map(x -> $x.get(`scriniarius:Dossier#name`)).toList(); }""")));
	}

	/** In the other area, the marks of that area count. */
	public void testStatementMoved() {
		learn("Groceries", "Supermarkt Musterkorb");
		TLObject document = add(_anna, _area, january(KORB_1, PARCEL));
		TLObject other = area("Club", _anna);
		dossiers(other, List.of("Cash", "Orders"));
		change(_anna, "d -> scriniariusAddAccount($d)", dossier("Orders"));
		learn("Orders", "Musterpaket");
		change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", dossier("Cash"), IBAN);
		assertPayments("""
			05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			14 Versandhaus Musterpaket: open""");

		change(_anna, "d -> area -> scriniariusMove($d, $area)", document, other);
		assertPayments("""
			05 Supermarkt Musterkorb: open
			14 Versandhaus Musterpaket: Orders (Musterpaket)""");
		assertEquals(0.0, balance("Groceries"));
		assertEquals(40.0, balance("Orders"));
	}

	/** A statement that is restored is booked again: by the marks, without what was assigned by hand. */
	public void testStatementRestored() {
		accountAt("House", null);
		learn("Groceries", "Supermarkt Musterkorb");
		TLObject document = add(_anna, _area, january(KORB_1, PARCEL));
		assign(onDay(14), "House");
		change(_anna, "d -> $d.delete()", document);
		assertPayments("");
		assertEquals(0.0, balance("Groceries"));

		change(_anna, "area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10)[0])", _area);
		assertPayments("""
			05 Supermarkt Musterkorb: Groceries (Supermarkt Musterkorb)
			14 Versandhaus Musterpaket: open""");
	}

	// What the tests ask for

	private static BinaryData january(Line... lines) {
		return statement("01.01.", "31.01.", "1000", lines);
	}

	private static BinaryData february(String opening, Line... lines) {
		return statement("01.02.", "28.02.", opening, lines);
	}

	private void learn(String dossier, String text) {
		change(_anna, "d -> text -> scriniariusLearnPayee($d, $text)", dossier(dossier), text);
	}

	private void assign(TLObject payment, String dossier) {
		change(_anna, "p -> d -> scriniariusMovePayments([$p], $d, null)", payment, dossier(dossier));
	}

	private Object question(String dossier, int... days) {
		return eval(_anna, "list -> d -> { q = scriniariusPayeeQuestion($list, $d); $q['text']; }", onDays(days), dossier(dossier));
	}

	private String effect(String dossier, String text, int... days) {
		return effect(dossier, text, null, null, days);
	}

	private String effect(String dossier, String text, String purpose, String notPurpose, int... days) {
		return String.valueOf(english(_anna, "list -> d -> text -> purpose -> not -> { e = scriniariusPayeeEffect($list, $d, $text, $purpose, $not); "
			+ "[$e['number'], if($e['message'] == null, null, toString($e['message'])), if($e['refusal'] == null, null, toString($e['refusal']))]; }", onDays(days),
			dossier(dossier), text, purpose, notPurpose));
	}

	private static List<TLObject> onDays(int... days) {
		return Arrays.stream(days).mapToObj(TestPaymentMarks::onDay).toList();
	}

	private static TLObject onDay(int day) {
		return (TLObject) eval(root(), "day -> all(`scriniarius:Payment`).filter(p -> dateFormat('d').format($p.get(`scriniarius:Payment#date`)) == $day).firstElement()",
			String.valueOf(day));
	}

	private static TLObject onPayee(String payee) {
		return payment(payee);
	}

	private static String because(Person person, TLObject payment) {
		return (String) english(person, "p -> { text = scriniariusAssignedBecause($p); if($text == null, null, toString($text)); }", payment);
	}

	private String furtherOf(int day) {
		return String.valueOf(eval(root(), "p -> $p.get(`scriniarius:Payment#dossiers`).map(d -> $d.get(`scriniarius:Dossier#name`)).toList()", onDay(day)));
	}

	private void assertPayments(String expected) {
		assertEquals(expected, payments());
	}

	/** Each payment: day, payee, accounts, and by what the application has assigned it. */
	private static String payments() {
		return ((List<?>) eval(root(), """
			all(`scriniarius:Payment`).map(p -> {
			  assigned = $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#assigned`) == true).map(x -> label($x.get(`scriniarius:Posting#account`)));
			  because = $p.get(`scriniarius:Payment#assignedBecause`);
			  dateFormat("dd").format($p.get(`scriniarius:Payment#date`)) + " " + $p.get(`scriniarius:Payment#payee`) + ": "
			    + if(scriniariusOpenAmount($p) != 0, "open", $assigned.join(", ")) + if($because == null, "", " (" + $because + ")");
			}).toList()""")).stream().map(String::valueOf).sorted().collect(Collectors.joining("\n"));
	}

	private static double balance(String dossier) {
		return ((Number) eval(root(), "a -> scriniariusAccountBalance($a)", accountOf(dossier))).doubleValue();
	}

	private static TLObject dossier(String path) {
		return (TLObject) eval(root(), "path -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#path`) == $path).singleElement()", path);
	}

	private static TLObject accountOf(String path) {
		return (TLObject) eval(root(), "d -> $d.get(`scriniarius:Dossier#account`)", dossier(path));
	}

	private TLObject accountAt(String path, String iban) {
		return (TLObject) change(_anna, "d -> iban -> scriniariusAddAccount($d, 'EUR', $iban != null, [], $iban)", dossier(path), iban);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestPaymentMarks.class);
	}

}
