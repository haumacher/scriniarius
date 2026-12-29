/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import junit.framework.TestCase;

import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.MusterHousehold.Phase;
import de.haumacher.scriniarius.MusterHousehold.Step;

/** Phase 1 of the Muster household: accounts, payments, splitting, invoices. The steps are in <code>1-konten/ablauf.md</code>. */
final class MusterAccounts implements Phase {

	private static final String FOLDER = "1-konten";

	private static final String BANK = "Girokonto";

	private static final String REPAIRS = "Reparaturen";

	private static final String PURCHASES = "Anschaffungen";

	private static final String CLUB = "Vereinskonto";

	private static final String SALARY = "2024-09-30 Muster AG 2500.00 = 2500.00 [Einkommen]";

	/** A script to copy in the steps. */
	private static final Pattern SCRIPT = Pattern.compile("```\\n(.*?)```", Pattern.DOTALL);

	private final MusterHousehold _household;

	/** The purchase of 80 at the DIY store. */
	private TLObject _purchase;

	MusterAccounts(MusterHousehold household) {
		_household = household;
	}

	@Override
	public String folder() {
		return FOLDER;
	}

	@Override
	public Map<String, Step> cases() {
		Map<String, Step> result = new LinkedHashMap<>();
		result.put("1.1", this::enter);
		result.put("1.2", this::split);
		result.put("1.3", this::splitIncomplete);
		result.put("1.4", this::undoSplit);
		result.put("1.5", this::divideAccount);
		result.put("1.6", this::otherArea);
		result.put("1.7", this::noAccess);
		result.put("1.8", this::deleteAccount);
		return result;
	}

	@Override
	public void prepare() {
		TLObject family = _household._family;
		_household.createDossier(family, null, BANK, "Musterbank, IBAN DE63 9990 0001 0000 0001 00", true, true);
		_household.createDossier(family, null, "Einkommen", null, true, false);
		_household.createDossier(family, null, PURCHASES, null, true, false);
		_household.createDossier(family, null, "Haus", null, false, false);
		_household.createDossier(family, "Haus", REPAIRS, null, true, false);
		_household.pay(BANK, "Einkommen", -2500, "2024-09-30", "Muster AG", "Gehalt September 2024", null);
		_household.assertLines(BANK, SALARY);
		_household.createDossier(_household._club, null, CLUB, "Musterbank, IBAN DE68 9990 0003 0000 0003 00", true, true);
	}

	private void enter() throws Exception {
		TLObject receipt = _household.upload(FOLDER + "/2024-10-05-Kassenbon-Baumarkt.pdf", REPAIRS, "Kassenbon Baumarkt");
		TestCase.assertEquals("2024-10-05", _household.eval("d -> dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`))", receipt));
		_purchase = _household.pay(BANK, REPAIRS, 80, "2024-10-05", "Baumarkt Musterhof", "Bon-Nr. 0815", receipt);
		assertNotSplit();
	}

	private void assertNotSplit() {
		_household.assertLines(BANK, "2024-10-05 Baumarkt Musterhof -80.00 = 2420.00 [Reparaturen]", SALARY);
		_household.assertLines(REPAIRS, "2024-10-05 Baumarkt Musterhof 80.00 = 80.00 [Girokonto]");
		_household.assertLines(PURCHASES);
	}

	private void split() {
		Object rows = _household.eval("p -> scriniariusSplitRows($p)", _purchase);
		rows = setAmount(rows, 1, 50);
		assertRest(30, rows);
		rows = _household.eval("rows -> scriniariusSplitAdd($rows, 80)", rows);
		rows = _household.eval("rows -> d -> scriniariusSplitChange($rows, 2, 'dossier', $d)", rows, _household.dossier(PURCHASES));
		assertRest(0, rows);
		TestCase.assertNull(problem(rows));
		apply(rows);
		assertSplit();
	}

	private void assertSplit() {
		_household.assertLines(BANK, "2024-10-05 Baumarkt Musterhof -80.00 = 2420.00 [Anschaffungen, Reparaturen]", SALARY);
		_household.assertLines(REPAIRS, "2024-10-05 Baumarkt Musterhof 50.00 of 80.00 = 50.00 [Anschaffungen, Girokonto]");
		_household.assertLines(PURCHASES, "2024-10-05 Baumarkt Musterhof 30.00 of 80.00 = 30.00 [Girokonto, Reparaturen]");
	}

	private void splitIncomplete() {
		Object rows = setAmount(_household.eval("p -> scriniariusSplitRows($p)", _purchase), 2, 20);
		assertRest(10, rows);
		TestCase.assertNotNull("'Apply' is not possible.", problem(rows));
		TestAccounts.assertRefused("left to assign", () -> apply(rows));
		assertSplit();
	}

	private void undoSplit() {
		Object rows = _household.eval("p -> scriniariusSplitRemove(scriniariusSplitRows($p), 2, 80)", _purchase);
		assertRest(0, rows);
		TestCase.assertNull(problem(rows));
		apply(rows);
		assertNotSplit();
	}

	private void divideAccount() throws Exception {
		TLObject roof = _household.upload(FOLDER + "/2024-10-08-Rechnung-Dachdecker.pdf", REPAIRS, "Rechnung Dachdecker");
		TLObject heating = _household.upload(FOLDER + "/2024-11-06-Rechnung-Heizung.pdf", REPAIRS, "Rechnung Heizung");
		_household.pay(BANK, REPAIRS, 476, "2024-10-17", "Dachdeckerei Musterziegel GmbH", "Rechnung D-2024-117", roof);
		_household.pay(BANK, REPAIRS, 214.2, "2024-11-15", "Heizungsbau Musterwarm GmbH", "Rechnung H-24-0563", heating);
		_household.assertBalance(BANK, 1729.8);
		_household.assertBalance(REPAIRS, 770.2);

		_household.createDossier(_household._family, REPAIRS, "Dach", null, false, false);
		_household.createDossier(_household._family, REPAIRS, "Heizung", null, false, false);
		assign(roof, "Dach");
		assign(heating, "Heizung");

		_household.assertLines("Dach", "2024-10-17 Dachdeckerei Musterziegel GmbH 476.00 = 476.00 [Girokonto]");
		_household.assertLines("Heizung", "2024-11-15 Heizungsbau Musterwarm GmbH 214.20 = 214.20 [Girokonto]");
		_household.assertLines(REPAIRS, "2024-10-05 Baumarkt Musterhof 80.00 = 80.00 [Girokonto]");
		_household.assertLines(BANK,
			"2024-11-15 Heizungsbau Musterwarm GmbH -214.20 = 1729.80 [Heizung]",
			"2024-10-17 Dachdeckerei Musterziegel GmbH -476.00 = 1944.00 [Dach]",
			"2024-10-05 Baumarkt Musterhof -80.00 = 2420.00 [Reparaturen]",
			SALARY);
	}

	/** <i>Assign dossier</i> with <i>Take out of the former dossiers</i>. */
	private void assign(TLObject document, String dossier) {
		_household.change("doc -> to -> scriniariusAssignAll([$doc], $to, $doc.get(`scriniarius:Document#dossiers`))", document, _household.dossier(dossier));
		TestCase.assertEquals(dossier, _household.dossiers(document));
	}

	private void otherArea() throws IOException {
		Collection<?> choices = (Collection<?>) _household.eval("area -> scriniariusAccountDossiers($area, [])", _household._family);
		TestCase.assertTrue(choices.contains(_household.dossier(REPAIRS)));
		TestCase.assertFalse("Not offered.", choices.contains(_household.dossier(CLUB)));

		Matcher scripts = SCRIPT.matcher(MusterHousehold.steps(FOLDER));
		TestCase.assertTrue(scripts.find());
		String withFunction = scripts.group(1);
		TestCase.assertTrue(scripts.find());
		String direct = scripts.group(1);
		TestCase.assertFalse("All scripts of the steps are played.", scripts.find());

		for (String script : List.of(withFunction, direct)) {
			TestAccounts.assertRefused("another area", () -> FilingFixture.change(FilingFixture.root(), script));
			TestAccounts.assertRefused("another area", () -> _household.change(script));
			assertRefusedForAssistant(script);
		}
		_household.assertBalance(REPAIRS, 80);
		_household.assertBalance(BANK, 1729.8);
		_household.assertLines(CLUB);
	}

	/** Albert and an assistant at the MCP endpoint change data with this tool. */
	private void assertRefusedForAssistant(String script) {
		String answer;
		try {
			answer = (String) FilingFixture.run(_household._anna, "tool -> arguments -> aiCallTool($tool, $arguments)",
				"script-exec.changeData", new HashMap<>(Map.of("script", script)));
		} catch (RuntimeException ex) {
			answer = ex.toString();
		}
		TestCase.assertTrue(answer, answer.contains("another area") || answer.contains("anderen Bereich"));
	}

	private void noAccess() throws Exception {
		TestCase.assertEquals("Verein Muster", FilingFixture.eval(_household._petra, "scriniariusAreas().map(a -> $a.get(`scriniarius:Area#name`)).join(', ')"));
		TestCase.assertEquals(CLUB, FilingFixture.eval(_household._petra, "all(`scriniarius:Dossier`).map(d -> $d.get(`scriniarius:Dossier#name`)).join(', ')"));
		for (String type : List.of("Payment", "Posting", "Document")) {
			TestCase.assertEquals(type, 0, ((Number) FilingFixture.eval(_household._petra, "all(`scriniarius:" + type + "`).size()")).intValue());
		}
		TestCase.assertEquals(List.of(), FilingFixture.eval(_household._petra, "d -> scriniariusPaymentLines($d)", _household.dossier(BANK)));

		FilingFixture.awaitIndex();
		String search = "area -> scriniariusSearch($area, 'Musterziegel', 201).size()";
		TestCase.assertEquals(1, ((Number) _household.eval(search, _household._family)).intValue());
		for (TLObject area : List.of(_household._family, _household._club)) {
			TestCase.assertEquals(0, ((Number) FilingFixture.eval(_household._petra, search, area)).intValue());
		}
	}

	private void deleteAccount() {
		apply(List.of(
			Map.of("id", 1, "dossier", _household.dossier(REPAIRS), "amount", 50.0),
			Map.of("id", 2, "dossier", _household.dossier(PURCHASES), "amount", 30.0)));
		_household.assertBalance(PURCHASES, 30);

		String question = String.valueOf(_household.eval("d -> toString(scriniariusDeleteQuestion($d.get(`scriniarius:Dossier#account`)))",
			_household.dossier(PURCHASES)));
		TestCase.assertTrue(question, question.contains(PURCHASES) && question.endsWith(": 1"));

		_household.setAccount(PURCHASES, false);
		TestCase.assertNull(_household.dossier(PURCHASES).tValueByName("account"));
		TestCase.assertEquals(List.of(_purchase), _household.openPayments());
		TestCase.assertEquals(30.0, _household.eval("p -> scriniariusOpenAmount($p)", _purchase));
		_household.assertLines(REPAIRS, "2024-10-05 Baumarkt Musterhof 50.00 of 80.00 = 50.00 [Girokonto] open");
		_household.assertBalance(BANK, 1729.8);

		_household.setAccount(PURCHASES, true);
		_household.change("p -> to -> from -> scriniariusMovePayments([$p], $to, $from)", _purchase, _household.dossier(PURCHASES), _household.dossier(BANK));
		_household.assertLines(PURCHASES, "2024-10-05 Baumarkt Musterhof 30.00 of 80.00 = 30.00 [Girokonto, Reparaturen]");
	}

	private Object setAmount(Object rows, int id, double amount) {
		return _household.eval("rows -> id -> amount -> scriniariusSplitChange($rows, $id, 'amount', $amount)", rows, id, amount);
	}

	private void assertRest(double expected, Object rows) {
		TestCase.assertEquals("Left to assign.", expected, ((Number) _household.eval("rows -> scriniariusSplitRest($rows, 80)", rows)).doubleValue(), 0.0);
	}

	private Object problem(Object rows) {
		return _household.eval("rows -> scriniariusSplitProblem($rows, 80)", rows);
	}

	private void apply(Object rows) {
		_household.change("p -> rows -> scriniariusSplitApply($p, $rows)", _purchase, rows);
	}

}
