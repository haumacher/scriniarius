/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * Merging two correspondents or two tags into one, and the further names, by which the filing knows
 * the one that stays.
 *
 * <p>
 * A second area has the same names, and nothing ever changes there.
 * </p>
 */
public class TestMerge extends BasicTestCase {

	private Person _anna;

	private TLObject _area;

	private TLObject _other;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("merge-test-anna");
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
		_other = FilingFixture.area("Other");
		for (TLObject area : List.of(_area, _other)) {
			FilingFixture.correspondents(area, List.of("Phone", "Phone Ltd.", "Bank"));
			FilingFixture.tags(area, List.of("bill", "invoice", "home"));
		}
	}

	@Override
	protected void tearDown() throws Exception {
		assertEquals("Bank, Phone, Phone Ltd.", names("Correspondent", _other));
		assertEquals("bill, home, invoice", names("Tag", _other));
		super.tearDown();
	}

	/** Documents move to the one that stays, once if they had both, and not in another area. */
	public void testDocuments() {
		for (TLObject area : List.of(_area, _other)) {
			FilingFixture.documents(area, List.of(
				Map.of("title", "One", "correspondent", "Phone", "tags", List.of("bill", "home")),
				Map.of("title", "Both", "correspondent", "Phone Ltd.", "tags", List.of("bill", "invoice")),
				Map.of("title", "None", "correspondent", "Bank", "tags", List.of("home"))));
		}
		String documents = """
			area -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#area`) == $area).map(d -> label($d) + ": "
			  + label($d.get(`scriniarius:Document#correspondent`)) + ", "
			  + $d.get(`scriniarius:Document#tags`).map(t -> label($t)).sort().join("+")).sort()""";
		Object others = eval(documents, _other);
		assertEquals(numbers(1, 0), effect("Correspondent", "Phone"));
		assertEquals(numbers(2, 0), effect("Tag", "bill"));

		merge("Correspondent", "Phone", "Phone Ltd.");
		merge("Tag", "bill", "invoice");

		assertEquals(List.of("Both: Phone Ltd., invoice", "None: Bank, home", "One: Phone Ltd., home+invoice"), eval(documents, _area));
		assertEquals(others, eval(documents, _other));
		assertEquals("Bank, Phone Ltd. = Phone", names("Correspondent", _area));
		assertEquals("home, invoice = bill", names("Tag", _area));
	}

	/** Marks move, too. Those that are the same afterwards remain once, however the number is written. */
	public void testMarks() {
		for (TLObject area : List.of(_area, _other)) {
			FilingFixture.dossiers(area, List.of("Contract", "Mobile", "Loan"));
			FilingFixture.mark(area, "Contract", "12-34", "Phone Ltd.");
			FilingFixture.mark(area, "Contract", "1234", "Phone");
			FilingFixture.mark(area, "Contract", "1234", "Bank");
			FilingFixture.mark(area, "Contract", "1234", null);
			FilingFixture.mark(area, "Contract", "99", "Phone");
			FilingFixture.mark(area, "Mobile", null, "Phone");
			FilingFixture.mark(area, "Mobile", null, "Phone Ltd.");
			FilingFixture.mark(area, "Loan", "1", "Bank");
		}
		change("""
			all(`scriniarius:Mark`).filter(m -> $m.get(`scriniarius:Mark#number`) == "1234" && label($m.get(`scriniarius:Mark#correspondent`)) == "Phone")
			  .foreach(m -> $m.set(`scriniarius:Mark#label`, "Customer"))""");
		assertEquals("Each dossier counts once.", numbers(0, 2), effect("Correspondent", "Phone"));

		merge("Correspondent", "Phone", "Phone Ltd.");

		String marks = """
			area -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#area`) == $area).map(d -> label($d) + ": "
			  + $d.get(`scriniarius:Dossier#marks`).map(m -> [$m.get(`scriniarius:Mark#label`), $m.get(`scriniarius:Mark#number`),
			    $m.get(`scriniarius:Mark#correspondent`)].filter(x -> $x != null).map(x -> label($x)).join(" ")).join(", ")).sort()""";
		assertEquals(List.of("Contract: Customer 12-34 Phone Ltd., 1234 Bank, 1234, 99 Phone Ltd.", "Loan: 1 Bank", "Mobile: Phone Ltd."),
			eval(marks, _area));
		assertEquals(List.of("Contract: 12-34 Phone Ltd., Customer 1234 Phone, 1234 Bank, 1234, 99 Phone", "Loan: 1 Bank",
			"Mobile: Phone, Phone Ltd."), eval(marks, _other));
		assertEquals("Nothing is left of the marks.", 6.0 + 8.0, eval("all(`scriniarius:Mark`).size()"));
	}

	/** An address that is there stays, and the notes are joined. */
	public void testAddressAndNotes() {
		String[][] cases = {
			// Address and notes of the one given up, of the one that stays, and what comes of it.
			{ null, null, null, null, null, null },
			{ "Old Street", "Old", null, null, "Old Street", "Old" },
			{ null, null, "New Street", "New", "New Street", "New" },
			{ "Old Street", "Old", "New Street", "New", "New Street", "New\n\nOld" },
			{ "Old Street", " ", " ", "New", "Old Street", "New" },
		};
		for (String[] texts : cases) {
			List<?> made = (List<?>) change("""
				area -> texts -> {
				  make = name -> address -> notes -> new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)
				    ..set(`scriniarius:Correspondent#name`, $name)..set(`scriniarius:Correspondent#address`, $address)
				    ..set(`scriniarius:Correspondent#notes`, $notes);
				  [$make("Old", $texts[0], $texts[1]), $make("New", $texts[2], $texts[3])];
				}""", _area, Arrays.asList(texts));
			Object result = change("""
				from -> into -> {
				  kept = scriniariusMerge($from, $into);
				  [$kept.get(`scriniarius:Correspondent#address`), $kept.get(`scriniarius:Correspondent#notes`)];
				}""", made.get(0), made.get(1));
			change("x -> $x.delete()", made.get(1));
			assertEquals(Arrays.toString(texts), Arrays.asList(texts[4], texts[5]), result);
		}
	}

	/** The filing takes a former name for the one that stays, also after merging twice in a row. */
	public void testFormerNamesAreFiled() {
		merge("Correspondent", "Phone", "Phone Ltd.");
		merge("Correspondent", "Phone Ltd.", "Bank");
		merge("Tag", "bill", "invoice");
		merge("Tag", "invoice", "home");
		assertEquals("Bank = Phone Ltd. = Phone", names("Correspondent", _area));
		assertEquals("home = invoice = bill", names("Tag", _area));

		assertEquals("Bank, home", file(" PHONE ", "Bill", "invoice ", "home"));
		assertEquals("Bank, home", file("phone ltd.", "bill"));
		assertEquals("Post, new", file("Post", "new"));
		assertEquals("Bank = Phone Ltd. = Phone, Post", names("Correspondent", _area));
		assertEquals("home = invoice = bill, new", names("Tag", _area));
	}

	/** A letter that states the former name reaches the dossier whose mark moved, also after the one that stays got that name. */
	public void testFormerNameReachesTheDossier() {
		FilingFixture.dossiers(_area, List.of("Mobile"));
		FilingFixture.mark(_area, "Mobile", null, "Phone");
		merge("Correspondent", "Phone", "Phone Ltd.");
		String dossiers = "area -> all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#dossiers`).map(x -> label($x)).join('+')).sort()";

		assertEquals("Phone Ltd., ", file("PHONE "));
		assertEquals(List.of("Mobile"), eval(dossiers, _area));

		rename("Correspondent", "Phone Ltd.", "Phone");
		assertEquals("Its name is no further name.", "Bank, Phone", names("Correspondent", _area));
		further("Correspondent", "Phone", "Phone Ltd.");
		assertEquals("Phone, ", file("Phone Ltd."));
		assertEquals(List.of("Mobile", "Mobile"), eval(dossiers, _area));

		/* The name is free again once it is taken away. */
		further("Correspondent", "Phone");
		assertEquals("Phone Ltd., ", file("Phone Ltd."));
		assertEquals("Bank, Phone, Phone Ltd.", names("Correspondent", _area));
	}

	/** Two of the same name need no further name, and a name a third one has stays with that one. */
	public void testSameNames() {
		FilingFixture.correspondents(_area, List.of("PHONE", "Phone "));
		change("area -> scriniariusMerge(all(`scriniarius:Correspondent`).filter(c -> label($c) == 'PHONE').singleElement(), "
			+ one("Correspondent", "Phone") + ")", _area);
		assertEquals("Bank, Phone, Phone , Phone Ltd.", names("Correspondent", _area));

		merge("Correspondent", "Phone", "Bank");
		assertEquals("Bank, Phone , Phone Ltd.", names("Correspondent", _area));
		merge("Correspondent", "Phone ", "Bank");
		assertEquals("Bank = Phone, Phone Ltd.", names("Correspondent", _area));
	}

	/** A further name belongs to one correspondent or tag of an area, whoever enters it and wherever. */
	public void testFurtherNameBelongsToOne() {
		for (String type : List.of("Correspondent", "Tag")) {
			String first = type.equals("Tag") ? "bill" : "Phone";
			String second = type.equals("Tag") ? "home" : "Bank";
			further(type, first, " Alpha ", "", "alpha", first.toUpperCase(), "Beta");
			assertTrue(names(type, _area).contains(first + " = Alpha = Beta"));

			assertRefused("ERROR_IS_OTHER_NAME", "ALPHA", first, () -> further(type, second, "x", "ALPHA"));
			assertRefused("ERROR_IS_NAME", first, first, () -> further(type, second, first + " "));
			assertRefused("ERROR_IS_OTHER_NAME", "beta", first, () -> rename(type, second, "beta"));
			assertRefused("ERROR_IS_OTHER_NAME", "Beta", first, () -> create(type, _area, "Beta"));
			assertRefused("ERROR_IS_OTHER_NAME", "Gamma", null, () -> change("""
				area -> names -> $names.foreach(name -> new(`scriniarius:$T`)..set(`scriniarius:$T#area`, $area)
				  ..set(`scriniarius:$T#name`, $name)..set(`scriniarius:$T#otherNames`, ["Gamma"]))""".replace("$T", type),
				_area, List.of("New 1", "New 2")));
			TLObject elsewhere = create(type, _other, "Beta");
			change("x -> $x.delete()", elsewhere);

			rename(type, first, "Alpha");
			assertTrue("The name is no further name.", names(type, _area).contains("Alpha = Beta"));
			further(type, "Alpha");
			create(type, _area, "Beta");
			rename(type, "Alpha", first);
		}
	}

	/** What is no merging is refused, and changes nothing. */
	public void testRefused() {
		TLObject phone = object("Correspondent", "Phone", _area);
		TLObject tag = object("Tag", "bill", _area);
		for (List<TLObject> pair : List.of(List.of(phone, phone), List.of(phone, tag), List.of(tag, phone),
			List.of(phone, object("Correspondent", "Bank", _other)), List.of(tag, object("Tag", "home", _other)))) {
			assertRefused(null, null, null, () -> change("from -> into -> scriniariusMerge($from, $into)", pair.get(0), pair.get(1)));
		}
		assertEquals("Bank, Phone, Phone Ltd.", names("Correspondent", _area));
		assertEquals("bill, home, invoice", names("Tag", _area));
	}

	/** Whoever may not change everything cannot merge, is told so before, and is not told of what is hidden. */
	public void testWithoutTheRight() {
		TLObject hidden = FilingFixture.area("Hidden", FilingFixture.account("merge-test-ben"));
		FilingFixture.correspondents(hidden, List.of("Phone", "Bank"));
		TLObject phone = object("Correspondent", "Phone", hidden);
		assertRefused(null, null, null, () -> FilingFixture.change(_anna, "from -> into -> scriniariusMerge($from, $into)",
			phone, object("Correspondent", "Bank", hidden)));
		assertRefused(null, null, null, () -> FilingFixture.change(_anna, "from -> into -> scriniariusMerge($from, $into)",
			phone, object("Correspondent", "Bank", _area)));
		assertRefused(null, null, null, () -> FilingFixture.change(_anna, "from -> into -> scriniariusMerge($from, $into)",
			object("Correspondent", "Bank", _area), phone));

		// The rights are those of the area, so the document or the dossier Anna may not change is in another one.
		FilingFixture.documents(_area, List.of(Map.of("title", "Seen", "correspondent", "Phone", "tags", List.of("bill"))));
		FilingFixture.documents(hidden, List.of(Map.of("title", "Not seen", "tags", List.of())));
		FilingFixture.dossiers(hidden, List.of("Not seen"));
		FilingFixture.mark(hidden, "Not seen", "1", null);
		inFormerVersion("all(`scriniarius:Document`).filter(d -> label($d) == 'Not seen').foreach(d -> $d.set(`scriniarius:Document#tags`, [%s]))"
			.formatted(one("Tag", "bill")));
		inFormerVersion("all(`scriniarius:Mark`).foreach(m -> $m.set(`scriniarius:Mark#correspondent`, %s))"
			.formatted(one("Correspondent", "Phone")));

		for (List<String> pair : List.of(List.of("Tag", "bill", "home"), List.of("Correspondent", "Phone", "Bank"))) {
			Map<?, ?> effect = effect(pair.get(0), pair.get(1));
			assertEquals("Only the reason.", Set.of("refusal"), effect.keySet());
			assertTrue(String.valueOf(effect.get("refusal")), effect.get("refusal").toString().contains(pair.get(1)));
			assertRefused(null, pair.get(1), null, () -> merge(pair.get(0), pair.get(1), pair.get(2)));
		}
		assertEquals("Phone, bill", eval("""
			{
			  d = all(`scriniarius:Document`).filter(d -> label($d) == "Seen").singleElement();
			  label($d.get(`scriniarius:Document#correspondent`)) + ", " + $d.get(`scriniarius:Document#tags`).map(t -> label($t)).join();
			}"""));
		assertEquals("Bank, Phone, Phone Ltd.", names("Correspondent", _area));
		assertEquals("bill, home, invoice", names("Tag", _area));
	}

	/** The language model is told the further names, within the budget, and that a match means the main name. */
	public void testNamesForTheModel() {
		merge("Correspondent", "Phone", "Bank");
		merge("Tag", "bill", "invoice");

		assertEquals("Tags (complete):\nhome\ninvoice (also known as: bill)\n\n"
			+ "Correspondents (complete):\nBank (also known as: Phone)\nPhone Ltd.", FilingFixture.filingContext(_anna, _area, 12000));
		for (int budget = 80; budget < 130; budget++) {
			String excerpt = FilingFixture.filingContext(_anna, _area, budget);
			assertTrue(budget + ": " + excerpt, excerpt.length() <= budget);
		}
		String answer = FilingFixture.callTool(_anna, _area, "findNames", "{\"query\": \"phone\"}");
		assertTrue(answer, answer.contains("Bank") && answer.contains("Phone Ltd.") && !answer.contains("\"Phone\""));
		answer = FilingFixture.callTool(_anna, _area, "findNames", "{\"query\": \"BILL\"}");
		assertTrue(answer, answer.contains("invoice") && !answer.contains("bill"));
	}

	private String file(String correspondent, String... tags) {
		return (String) FilingFixture.change(_anna, """
			area -> correspondent -> tags -> {
			  document = new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, "New");
			  scriniariusFile($document, { "title": "Filed", "kind": "letter", "text": "Text", "correspondent": $correspondent,
			    "tags": $tags, "persons": [] });
			  label($document.get(`scriniarius:Document#correspondent`)) + ", "
			    + $document.get(`scriniarius:Document#tags`).map(t -> label($t)).sort().join("+");
			}""", _area, correspondent, List.of(tags));
	}

	private void merge(String type, String from, String into) {
		Object kept = change("area -> scriniariusMerge(%s, %s)".formatted(one(type, from), one(type, into)), _area);
		assertEquals(object(type, into, _area), kept);
	}

	private Map<?, ?> effect(String type, String from) {
		return (Map<?, ?>) eval("from -> scriniariusMergeEffect($from)", object(type, from, _area));
	}

	private static Map<?, ?> numbers(double documents, double dossiers) {
		Map<String, Object> result = new HashMap<>();
		result.put("documents", documents);
		result.put("dossiers", dossiers);
		result.put("refusal", null);
		return result;
	}

	/** The names of the area with their further names, sorted. */
	private String names(String type, TLObject area) {
		return (String) eval("""
			area -> all(`scriniarius:$T`).filter(x -> $x.get(`scriniarius:$T#area`) == $area)
			  .map(x -> scriniariusNames($x).join(" = ")).sort().join(", ")""".replace("$T", type), area);
	}

	private void further(String type, String name, String... names) {
		change("x -> names -> $x.set(`scriniarius:" + type + "#otherNames`, $names)", object(type, name, _area), List.of(names));
	}

	private void rename(String type, String name, String to) {
		change("x -> name -> $x.set(`scriniarius:" + type + "#name`, $name)", object(type, name, _area), to);
	}

	private TLObject create(String type, TLObject area, String name) {
		return (TLObject) change("area -> name -> new(`scriniarius:$T`)..set(`scriniarius:$T#area`, $area)..set(`scriniarius:$T#name`, $name)"
			.replace("$T", type), area, name);
	}

	private TLObject object(String type, String name, TLObject area) {
		return (TLObject) FilingFixture.eval(FilingFixture.root(), "area -> " + one(type, name), area);
	}

	/** An expression for the object with the name in <code>$area</code>. */
	private static String one(String type, String name) {
		return "all(`scriniarius:%1$s`).filter(x -> $x.get(`scriniarius:%1$s#area`) == $area && $x.get(`scriniarius:%1$s#name`) == '%2$s').singleElement()"
			.formatted(type, name);
	}

	private static void inFormerVersion(String script) {
		FilingFixture.changeInFormerVersion(
			"{ area = all(`scriniarius:Area`).filter(a -> label($a) == '" + FilingFixture.AREA + "').singleElement(); " + script + "; }");
	}

	private Object eval(String script, Object... arguments) {
		return FilingFixture.eval(_anna, script, arguments);
	}

	private Object change(String script, Object... arguments) {
		return FilingFixture.change(_anna, script, arguments);
	}

	/** @param key Part of the name of the message, or <code>null</code> for one written in a script. */
	private static void assertRefused(String key, String name, String owner, Runnable change) {
		try {
			change.run();
		} catch (RuntimeException ex) {
			StringBuilder messages = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				messages.append(cause instanceof I18NFailure failure ? failure.getErrorKey() : cause.getMessage()).append('\n');
			}
			for (String part : Arrays.asList(key, name, owner)) {
				assertTrue(messages.toString(), part == null || messages.indexOf(part) >= 0);
			}
			return;
		}
		fail("This has to be refused.");
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestMerge.class);
	}

}
