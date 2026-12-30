/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * How the marks of the dossiers decide where {@code scriniariusFile} and {@code scriniariusPlace} put a
 * document.
 */
public class TestMarks extends BasicTestCase {

	private static final String UTILITIES = "Example Town Utilities";

	private static final String COUNTY = "Example County";

	private Person _user;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("marks-test-user");
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
		FilingFixture.correspondents(List.of(UTILITIES, COUNTY, "Example Bank"));
	}

	/** Two meters of one customer at one address: letters of the same day differ in the number of the meter only. */
	public void testTwoMetersOfOneCustomer() {
		dossiers("Power / House", "Power / Workshop");
		mark("Power / House", "204711", null);
		mark("Power / Workshop", "204712", null);

		for (String day : List.of("2022-04-12", "2022-08-15", "2023-08-23")) {
			TLObject house = file(UTILITIES, day, null, "Customer / meter no. 5550123 / 204711");
			TLObject workshop = file(UTILITIES, day, null, "Customer no.:\n5550123\nMeter no.:\n204712");

			assertFiled(house, "Power / House");
			assertFiled(workshop, "Power / Workshop");
		}
	}

	/** Each year the same sender, account and kind of paper: none is a duplicate of another. */
	public void testYearlyNotices() {
		dossiers("Waste");
		mark("Waste", "7 4002 1234567", null);

		for (int year = 2013; year < 2020; year++) {
			assertFiled(file(COUNTY, year + "-03-20", 187.8, "Account: 7 4002 1234567, mandate 740021234567001"), "Waste");
		}
	}

	/** The same paper once more waits for a decision, and is filed after it. */
	public void testDuplicate() {
		dossiers("Waste");
		mark("Waste", "740021234567", null);
		TLObject first = file(COUNTY, "2019-03-26", 192.0, "Account: 7 4002 1234567");
		TLObject again = file("Example County, waste", "2019-03-26", 192.0, "Account 740021234567 .");

		assertEquals("duplicate", state(again));
		assertEquals(first, get(again, "duplicateOf"));
		assertEquals(List.of(), dossiersOf(again));

		TLObject other = file(COUNTY, "2019-03-26", 12.0, "Account: 7 4002 1234567");
		assertFiled(other, "Waste");
		TLObject undated = file(COUNTY, null, 192.0, "Account: 7 4002 1234567");
		assertFiled(undated, "Waste");

		change("d -> { scriniariusNotDuplicate($d); scriniariusPlace($d); }", again);
		assertFiled(again, "Waste");
		assertNull(get(again, "duplicateOf"));
	}

	/** Two letters of a day in one dossier: without an amount nothing says that they are the same. */
	public void testLettersOfADayInOneDossier() {
		dossiers("Utilities");
		mark("Utilities", "5550123", null);

		assertFiled(file(UTILITIES, "2022-04-12", null, "Customer / meter no. 5550123 / 204711"), "Utilities");
		assertFiled(file(UTILITIES, "2022-04-12", null, "Customer / meter no. 5550123 / 204712"), "Utilities");
		assertFiled(file(UTILITIES, "2022-04-12", 32.4, "Customer / meter no. 5550123 / 204711"), "Utilities");
	}

	/** What fits no mark stays in the inbox. Nothing is created, whatever the reading proposes. */
	public void testNoMarkFits() {
		dossiers("Expenses", "Power / House");
		mark("Power / House", "204711", null);

		TLObject receipt = file("Example Fuel", "2026-12-24", 45.06, "Unleaded 45.06");

		assertEquals("unmatched", state(receipt));
		assertEquals(List.of(), dossiersOf(receipt));
		assertEquals(3.0, eval("all(`scriniarius:Dossier`).size()"));
		assertEquals(List.of(receipt), eval("area -> scriniariusInbox($area)", _area));
	}

	/** The numbers of a supplier end with the contract, the dossier goes on: one mark of several is enough. */
	public void testFurtherMark() {
		dossiers("Power / House");
		mark("Power / House", "204711", null);
		mark("Power / House", "CT-99-1234", null);

		assertFiled(file(UTILITIES, "2023-01-01", null, "Meter 204711"), "Power / House");
		assertFiled(file("New Power Ltd.", "2024-01-01", null, "Contract ct 99 1234"), "Power / House");
	}

	/** A mark of a number and a correspondent asks for both: the statement of the bank names the number, too. */
	public void testNumberOfACorrespondent() {
		dossiers("Waste");
		mark("Waste", "740021234567", COUNTY);

		assertFiled(file(COUNTY, "2019-03-26", null, "Account: 7 4002 1234567"), "Waste");
		assertEquals("unmatched", state(file("Example Bank", "2019-05-02", null, "Debit 740021234567 -192.00")));
		assertEquals("unmatched", state(file(COUNTY, "2019-06-01", null, "Road works")));
	}

	/** A statement no parser reads names everybody who was paid. Only its own numbers count, those of a letter's text do, too. */
	public void testStatementOfAnUnknownBank() {
		FilingFixture.kinds();
		dossiers("Waste", "Account");
		mark("Waste", "740021234567", null);
		mark("Account", "5550123", null);
		String text = "Account 5550123\nDebit Example County 740021234567 -192.00";

		assertFiled(file("Example Bank", "2019-05-02", null, text, "Statement"), "Account");
		assertEquals(List.of("Account", "Waste"), dossiersOf(file("Example Bank", "2019-05-03", null, text)));
	}

	/** A mark of a correspondent takes all that comes from it. An empty mark takes nothing. */
	public void testCorrespondentOnly() {
		dossiers("Bank", "Nothing");
		mark("Bank", null, "Example Bank");
		mark("Nothing", null, null);

		assertFiled(file("Example Bank", "2019-05-02", null, "Statement"), "Bank");
		assertEquals("unmatched", state(file(COUNTY, "2019-05-02", null, "Statement")));
	}

	/** The marks above a dossier hold for it, and the lowest fitting dossier counts. */
	public void testMarksAbove() {
		dossiers("House / Power / Bills", "House / Letters");
		mark("House", "Mill Lane 1", null);
		mark("House / Power / Bills", "204711", null);

		assertFiled(file(UTILITIES, "2022-01-01", null, "Mill Lane 1\nMeter 204711"), "House / Power / Bills");
		assertFiled(file(COUNTY, "2022-01-02", null, "Object: Mill Lane 1"), "House");
		assertEquals("unmatched", state(file(UTILITIES, "2022-01-03", null, "Hill Road 2\nMeter 204711")));
	}

	/** What a mark says about the purpose of payments does not matter for documents: neither for its dossier nor for those below. */
	public void testPurposeOfPayments() {
		dossiers("House / Power", "Salary");
		mark("House / Power", "204711", null);
		mark("Salary", null, UTILITIES);
		change("""
			area -> {
			  named = name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#area`) == $area && $d.get(`scriniarius:Dossier#path`) == $name).singleElement();
			  house = $named("House");
			  $house.add(`scriniarius:Dossier#marks`, new(`scriniarius:Mark`, $house)..set(`scriniarius:Mark#purpose`, "Rent"));
			  $named("Salary").get(`scriniarius:Dossier#marks`).foreach(m -> $m.set(`scriniarius:Mark#notPurpose`, "Expenses"));
			}""", _area);

		assertFiled(file(COUNTY, "2022-01-01", null, "Meter 204711"), "House / Power");
		assertFiled(file(UTILITIES, "2022-01-02", null, "Refund of expenses"), "Salary");
		assertEquals("unmatched", state(file(COUNTY, "2022-01-03", null, "Rent")));
	}

	/** A document that fits dossiers beside each other is in all of them. */
	public void testSeveralDossiers() {
		dossiers("Power", "Taxes 2026");
		mark("Power", "204711", null);
		mark("Taxes 2026", "12/345/67890", null);

		TLObject both = file(UTILITIES, "2026-01-01", null, "Meter 204711\nTax number 12/345/67890");
		assertEquals(List.of("Power", "Taxes 2026"), dossiersOf(both));
	}

	/** A dossier given later takes what waits, and a changed mark lets go of what the filing had put there. */
	public void testPlaceAgain() {
		TLObject waiting = file(UTILITIES, "2022-01-01", null, "Meter 204711");
		assertEquals("unmatched", state(waiting));

		dossiers("Power");
		mark("Power", "204711", null);
		change("d -> scriniariusPlace($d)", waiting);
		assertFiled(waiting, "Power");

		change("all(`scriniarius:Mark`).foreach(m -> $m.set(`scriniarius:Mark#number`, \"204712\"))");
		change("d -> scriniariusPlace($d)", waiting);
		assertEquals("unmatched", state(waiting));
		assertEquals(List.of(), dossiersOf(waiting));
	}

	/** A dossier made for a document has its mark, and takes what else waits with that mark. */
	public void testDossierForADocument() {
		TLObject house = file(UTILITIES, "2022-04-12", null, "Customer / meter no. 5550123 / 204711");
		TLObject bill = file(UTILITIES, "2023-02-03", null, "Meter no.:\n204711");
		TLObject workshop = file(UTILITIES, "2022-04-12", null, "Customer / meter no. 5550123 / 204712");
		assertEquals(List.of("Customer 5550123 2", "Meter 204711 2", UTILITIES + " 3"), eval("""
			d -> scriniariusFoundMarks($d, [{"label": "Customer", "number": "5550123"}, {"label": "Meter", "number": "204711"}])
			  .map(m -> if($m.get(`scriniarius:FoundMark#number`) == null, "", $m.get(`scriniarius:FoundMark#label`) + " ")
			    + $m.get(`scriniarius:FoundMark#value`) + " " + toString($m.get(`scriniarius:FoundMark#documents`)))""", house));

		dossierFor(house, "House", 0, false);

		assertFiled(house, "House");
		assertFiled(bill, "House");
		assertEquals("unmatched", state(workshop));
		assertEquals(List.of("Meter"), eval("all(`scriniarius:Mark`).map(m -> $m.get(`scriniarius:Mark#label`))"));
		assertEquals("The filing has put it there, not a person.", 1.0,
			eval("d -> $d.get(`scriniarius:Document#filedDossiers`).size()", house));
	}

	/** The dossier has the document it was made for, also if a dossier above asks for something else. */
	public void testDossierBelowAForeignMark() {
		dossiers("Workshop");
		mark("Workshop", "204712", null);
		TLObject house = file(UTILITIES, "2022-04-12", null, "Meter 204711");
		change("""
			d -> scriniariusDossierFor($d, "House", all(`scriniarius:Dossier`).singleElement(),
			  scriniariusFoundMarks($d, [{"label": "Meter", "number": "204711"}])[0], true)""", house);
		assertFiled(house, "Workshop / House");
	}

	/** Several marks are chosen at once: each of them brings its documents. */
	public void testDossierWithSeveralMarks() {
		TLObject both = file(UTILITIES, "2022-04-12", null, "Meters 204711 and 204712");
		TLObject one = file(UTILITIES, "2022-04-12", null, "Meter 204711");
		TLObject other = file(COUNTY, "2022-04-12", null, "Meter 204712");
		change("""
			d -> scriniariusDossierFor($d, "House", null,
			  scriniariusFoundMarks($d, [{"label": "Meter", "number": "204711"}, {"label": "Meter", "number": "204712"}]).subList(0, 2).toSet(), false)""",
			both);
		change("area -> scriniariusPlaceAll(scriniariusInbox($area))", _area);

		assertFiled(both, "House");
		assertFiled(one, "House");
		assertFiled(other, "House");
		assertEquals(2.0, eval("all(`scriniarius:Mark`).size()"));
	}

	/** Assigned to a further dossier, the document stays where the filing has put it, also when it is filed again. */
	public void testAlsoInADossier() {
		dossiers("Power", "Taxes");
		mark("Power", "204711", null);
		TLObject document = file(UTILITIES, "2022-01-01", null, "Meter 204711");

		assign(document, "Taxes", "[]", "[]", false);
		assertEquals(List.of("Power", "Taxes"), dossiersOf(document));

		change("d -> scriniariusPlace($d)", document);
		assertEquals(List.of("Power", "Taxes"), dossiersOf(document));
		assertEquals("filed", state(document));
		assertEquals("Nothing was to be learned.", 1.0, eval("all(`scriniarius:Mark`).size()"));
	}

	/** Moved to another dossier, the document leaves only the dossiers named. */
	public void testMoveToADossier() {
		dossiers("Power", "Taxes", "House");
		TLObject document = file(UTILITIES, "2022-01-01", null, "Meter 204711");
		assign(document, "Power", "[]", "[]", false);
		assign(document, "Taxes", "[]", "[]", false);

		assign(document, "House", "all(`scriniarius:Dossier`).filter(x -> $x.get(`scriniarius:Dossier#name`) == \"Power\")", "[]", false);

		assertEquals(List.of("House", "Taxes"), dossiersOf(document));
	}

	/** A dossier learns a mark of an assigned document, once, and takes what else waits with it. */
	public void testLearnAMark() {
		dossiers("Power");
		mark("Power", "998877", null);
		TLObject document = file(UTILITIES, "2022-01-01", null, "Meter 204711");
		TLObject waiting = file(COUNTY, "2022-01-02", null, "Meter 20 47 11");
		String meter = "scriniariusFoundMarks($d, [{\"label\": \"Meter\", \"number\": \"204711\"}])[0]";

		assign(document, "Power", "[]", meter, false);
		change("area -> scriniariusPlaceAll(scriniariusInbox($area))", _area);
		assertFiled(document, "Power");
		assertFiled(waiting, "Power");
		assertEquals(2.0, eval("all(`scriniarius:Mark`).size()"));

		assign(document, "Power", "[]", meter, true);
		assertEquals("The mark for every correspondent covers it.", 2.0, eval("all(`scriniarius:Mark`).size()"));
	}

	/** A document still being read stays pending: its reading is stored only then. */
	public void testAssignWhileReading() {
		dossiers("Power");
		TLObject document = file(UTILITIES, "2022-01-01", null, "Meter 204711");
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", document);

		assign(document, "Power", "[]", "[]", false);

		assertEquals(List.of("Power"), dossiersOf(document));
		assertEquals("pending", state(document));
	}

	private void assign(TLObject document, String dossier, String leaving, String marks, boolean sameSender) {
		change("d -> name -> sameSender -> scriniariusAssignTo($d, all(`scriniarius:Dossier`)"
			+ ".filter(x -> $x.get(`scriniarius:Dossier#name`) == $name).singleElement(), " + leaving + ", " + marks
			+ ", $sameSender)", document, dossier, sameSender);
	}

	private void dossierFor(TLObject document, String name, int mark, boolean sameSender) {
		change("""
			d -> name -> mark -> sameSender -> scriniariusDossierFor($d, $name, null,
			  scriniariusFoundMarks($d, [{"label": "Meter", "number": "204711"}])[$mark], $sameSender)""",
			document, name, mark, sameSender);
		change("area -> scriniariusPlaceAll(scriniariusInbox($area))", _area);
	}

	/** A number a person has corrected brings the document into its dossier, although the text was read wrongly. */
	public void testCorrectedNumber() {
		dossiers("Power");
		mark("Power", "204711", null);
		TLObject document = file(UTILITIES, "2022-01-01", null, "Meter 2O4711");
		assertEquals("unmatched", state(document));

		change("d -> scriniariusStoreNumbers($d, [{\"label\": \"Meter\", \"number\": \"20 4711\"}])", document);
		change("d -> scriniariusPlace($d)", document);
		assertFiled(document, "Power");
		assertEquals("It is counted where it is offered.", 1.0, eval(
			"d -> scriniariusFoundMarks($d, scriniariusKnownNumbers($d))[0].get(`scriniarius:FoundMark#documents`)", document));
	}

	/** Where a person has put a document it stays, and only there. */
	public void testPlacedByHand() {
		dossiers("Power", "By hand");
		mark("Power", "204711", null);
		TLObject document = file(UTILITIES, "2022-01-01", null, "Meter 204711");
		change("""
			d -> $d.set(`scriniarius:Document#dossiers`,
			  all(`scriniarius:Dossier`).filter(x -> $x.get(`scriniarius:Dossier#name`) == "By hand"))""", document);

		change("d -> scriniariusPlace($d)", document);

		assertFiled(document, "By hand");
	}

	/** The state says that there is no dossier only as long as this is so, whoever changes the dossiers. */
	public void testStateFollowsTheDossiers() {
		dossiers("By hand");
		TLObject document = file(UTILITIES, "2022-01-01", null, "Meter 204711");
		assertEquals("unmatched", state(document));

		change("d -> $d.set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`))", document);
		assertFiled(document, "By hand");

		change("all(`scriniarius:Dossier`).delete()");
		assertEquals(List.of(), dossiersOf(document));
		assertEquals("unmatched", state(document));
	}

	/** What waits for its reading, or could not be read, is not filed with the others. */
	public void testPlaceAll() {
		TLObject read = file(UTILITIES, "2022-01-01", null, "Meter 204711");
		TLObject pending = file(UTILITIES, "2022-01-02", null, "Meter 204711");
		TLObject failed = file(UTILITIES, "2022-01-03", null, "Meter 204711");
		change("""
			pending -> failed -> {
			  $pending.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`);
			  $failed.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#failed`);
			}""", pending, failed);
		dossiers("Power");
		mark("Power", "204711", null);

		change("documents -> scriniariusPlaceAll($documents)", List.of(failed, pending, read));

		assertFiled(read, "Power");
		assertEquals("pending", state(pending));
		assertEquals("failed", state(failed));
	}

	/** The dossiers of another area do not take a document, whatever their marks are. */
	public void testOtherArea() {
		TLObject other = FilingFixture.area("Other");
		FilingFixture.dossiers(other, List.of("There"));
		FilingFixture.mark(other, "There", "204711", null);

		assertEquals("unmatched", state(file(UTILITIES, "2022-01-01", null, "Meter 204711")));
	}

	/** The marks go with their dossier. */
	public void testDeletedDossier() {
		dossiers("Power");
		mark("Power", "204711", null);
		change("all(`scriniarius:Dossier`).delete()");
		assertEquals(0.0, eval("all(`scriniarius:Mark`).size()"));
	}

	private void assertFiled(TLObject document, String dossier) {
		assertEquals(List.of(dossier), dossiersOf(document));
		assertEquals("filed", state(document));
	}

	private void dossiers(String... paths) {
		FilingFixture.dossiers(List.of(paths));
	}

	private static void mark(String path, String number, String correspondent) {
		FilingFixture.mark(path, number, correspondent);
	}

	private TLObject file(String correspondent, String date, Double amount, String text) {
		return file(correspondent, date, amount, text, "letter");
	}

	private TLObject file(String correspondent, String date, Double amount, String text, String kind) {
		TLObject document = (TLObject) change("""
			area -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, "Scan")
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)""", _area);
		FilingFixture.pause();
		Map<String, Object> reading = new HashMap<>(Map.of("title", "Letter", "kind", kind, "correspondent", correspondent,
			"tags", List.of(), "persons", List.of(), "dossiers", List.of("Expenses", "New / Matter"), "text", text));
		reading.put("documentDate", date);
		reading.put("amount", amount);
		reading.put("numbers", text.contains("5550123") ? List.of(Map.of("label", "Customer", "number", "5550123")) : List.of());
		change("document -> reading -> scriniariusFile($document, $reading)", document, reading);
		return document;
	}

	private Object dossiersOf(TLObject document) {
		return eval("d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#path`)).sort()", document);
	}

	private Object state(TLObject document) {
		return eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private Object get(TLObject document, String attribute) {
		return eval("d -> $d.get(`scriniarius:Document#" + attribute + "`)", document);
	}

	private Object eval(String script, Object... arguments) {
		return FilingFixture.eval(_user, script, arguments);
	}

	private Object change(String script, Object... arguments) {
		return FilingFixture.change(_user, script, arguments);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestMarks.class);
	}

}
