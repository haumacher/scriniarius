/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.json.JSON;
import com.top_logic.knowledge.wrap.person.Person;

/**
 * The tools of the filing, called as an account of the household: each answers at most 30 entries
 * and says when there are more, and each answers only what the account may see.
 */
public class TestFilingTools extends BasicTestCase {

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("filing-test-user");
		FilingFixture.clearArchive();
	}

	/** {@code listDossiers} lists the areas, or the sub-dossiers of a dossier, 30 at most. */
	public void testListDossiers() {
		List<String> paths = new ArrayList<>();
		for (int matter = 1; matter <= 35; matter++) {
			paths.add("Home / Matter " + two(matter));
		}
		paths.add("Taxes");
		FilingFixture.dossiers(paths);
		FilingFixture.documents(List.of(Map.of("title", "Paper", "dossiers", List.of("Home / Matter 01"))));

		Map<?, ?> areas = call(_user, "listDossiers", Map.of());
		assertEquals(List.of("Home", "Taxes"), values(areas, "dossiers", "path"));
		assertEquals(List.of(35, 0), values(areas, "dossiers", "subDossiers"));
		assertEquals(Boolean.FALSE, areas.get("more"));

		// The path is matched as the filing matches it: whatever the case.
		Map<?, ?> matters = call(_user, "listDossiers", Map.of("path", "home"));
		List<?> listed = values(matters, "dossiers", "path");
		assertEquals(30, listed.size());
		assertEquals("Home / Matter 01", listed.get(0));
		assertEquals("Home / Matter 30", listed.get(29));
		assertEquals(1, values(matters, "dossiers", "documents").get(0));
		assertEquals(35, matters.get("total"));
		assertEquals("The answer says that there are more.", Boolean.TRUE, matters.get("more"));

		Map<?, ?> unknown = call(_user, "listDossiers", Map.of("path", "Home / Garden"));
		assertEquals("There is no dossier \"Garden\" in \"Home\".", unknown.get("error"));
	}

	/** {@code findDossiers} finds dossiers by the words of name and description, 30 at most. */
	public void testFindDossiers() {
		List<String> paths = new ArrayList<>();
		for (int policy = 1; policy <= 35; policy++) {
			paths.add("Insurance / Policy " + two(policy));
		}
		paths.add("Home / Energy");
		FilingFixture.dossiers(paths);
		FilingFixture.change(FilingFixture.root(), """
			all(`scriniarius:Dossier`)
			  .filter(d -> $d.get(`scriniarius:Dossier#path`) == "Home / Energy")
			  .foreach(d -> $d.set(`scriniarius:Dossier#description`, "Bills for power and gas"))""");
		FilingFixture.awaitIndex();

		Map<?, ?> policies = call(_user, "findDossiers", Map.of("query", "policy"));
		List<?> found = values(policies, "dossiers", "path");
		assertEquals(30, found.size());
		assertTrue(found.toString(), found.stream().allMatch(path -> ((String) path).startsWith("Insurance / Policy ")));
		assertEquals("The answer says that there are more.", Boolean.TRUE, policies.get("more"));

		Map<?, ?> energy = call(_user, "findDossiers", Map.of("query", "gas"));
		assertEquals(List.of("Home / Energy"), values(energy, "dossiers", "path"));
		assertEquals(List.of("Bills for power and gas"), values(energy, "dossiers", "description"));
		assertEquals(Boolean.FALSE, energy.get("more"));
	}

	/** {@code listDocumentsOf} lists the documents of a correspondent, the latest first, 30 at most. */
	public void testListDocumentsOf() {
		FilingFixture.dossiers(List.of("Insurance / Car", "Taxes / 2026"));
		FilingFixture.correspondents(List.of("Sample Insurance Ltd."));
		List<Map<String, Object>> earlier = new ArrayList<>();
		for (int paper = 1; paper <= 32; paper++) {
			earlier.add(Map.of("title", "Paper " + two(paper), "dossiers", List.of("Insurance / Car"),
				"correspondent", "Sample Insurance Ltd."));
		}
		FilingFixture.documents(earlier);
		FilingFixture.documents(List.of(Map.of("title", "Latest", "dossiers", List.of("Taxes / 2026", "Insurance / Car"),
			"correspondent", "Sample Insurance Ltd.")));

		Map<?, ?> answer = call(_user, "listDocumentsOf", Map.of("correspondent", "sample insurance ltd."));
		List<?> titles = values(answer, "documents", "title");
		assertEquals(30, titles.size());
		assertEquals("Latest", titles.get(0));
		assertEquals(List.of("Insurance / Car", "Taxes / 2026"), values(answer, "documents", "dossiers").get(0));
		assertEquals(33, answer.get("total"));
		assertEquals("The answer says that there are more.", Boolean.TRUE, answer.get("more"));

		Map<?, ?> unknown = call(_user, "listDocumentsOf", Map.of("correspondent", "Nobody"));
		assertTrue(String.valueOf(unknown), ((String) unknown.get("error")).startsWith("No correspondent is called \"Nobody\"."));
	}

	/** {@code findNames} finds correspondents and tags by the words of their name, 30 at most. */
	public void testFindNames() {
		List<String> correspondents = new ArrayList<>();
		for (int sender = 1; sender <= 40; sender++) {
			correspondents.add("Sender " + two(sender) + " Ltd.");
		}
		FilingFixture.correspondents(correspondents);
		List<String> tags = new ArrayList<>();
		for (int tag = 1; tag <= 20; tag++) {
			tags.add("sender-tag-" + two(tag));
		}
		tags.add("energy");
		FilingFixture.tags(tags);

		Map<?, ?> many = call(_user, "findNames", Map.of("query", "SENDER"));
		assertEquals(30, ((List<?>) many.get("correspondents")).size() + ((List<?>) many.get("tags")).size());
		assertEquals("Sender 01 Ltd.", ((List<?>) many.get("correspondents")).get(0));
		assertEquals("sender-tag-01", ((List<?>) many.get("tags")).get(0));
		assertEquals("The answer says that there are more.", Boolean.TRUE, many.get("more"));

		// All words of the query are in the name, in any order.
		Map<?, ?> one = call(_user, "findNames", Map.of("query", "ltd 07"));
		assertEquals(List.of("Sender 07 Ltd."), one.get("correspondents"));
		assertEquals(List.of(), one.get("tags"));
		assertEquals(Boolean.FALSE, one.get("more"));
	}

	/** {@code findNames} finds a name by another form of its words, but not by any similar word. */
	public void testFindNamesInOtherForm() {
		FilingFixture.correspondents(List.of("Wasserwerk Auental", "Wasser Meier", "Abo Shop"));

		assertEquals(List.of("Wasserwerk Auental"),
			call(_user, "findNames", Map.of("query", "Auentaler Wasserwerke")).get("correspondents"));
		assertEquals("Not the first part of a compound.", List.of("Wasserwerk Auental"),
			call(_user, "findNames", Map.of("query", "Wasserwerke")).get("correspondents"));
		assertEquals("Three letters are too few.", List.of(),
			call(_user, "findNames", Map.of("query", "Abos")).get("correspondents"));
		assertEquals("All words have to be there.", List.of(),
			call(_user, "findNames", Map.of("query", "Wasserwerke Talheim")).get("correspondents"));
	}

	/**
	 * A dossier with members and its documents are left to these: the tools and the lists of the
	 * filing show them to a member, and to nobody else.
	 */
	public void testOnlyWhatTheAccountMaySee() {
		Person member = FilingFixture.account("filing-test-member");
		FilingFixture.dossiers(List.of("Home / Energy", "Private / Diary"));
		FilingFixture.change(FilingFixture.root(), """
			member -> all(`scriniarius:Dossier`)
			  .filter(d -> $d.get(`scriniarius:Dossier#path`) == "Private")
			  .foreach(d -> $d.set(`scriniarius:Dossier#members`, [$member]))""", member);
		FilingFixture.correspondents(List.of("Sample Clinic"));
		FilingFixture.documents(List.of(
			Map.of("title", "Report", "dossiers", List.of("Private / Diary"), "correspondent", "Sample Clinic")));
		FilingFixture.awaitIndex();

		assertEquals(List.of("Home", "Private"), values(call(member, "listDossiers", Map.of()), "dossiers", "path"));
		assertEquals(List.of("Private / Diary"),
			values(call(member, "listDossiers", Map.of("path", "Private")), "dossiers", "path"));
		assertEquals(List.of("Private / Diary"),
			values(call(member, "findDossiers", Map.of("query", "diary")), "dossiers", "path"));
		assertEquals(List.of("Report"),
			values(call(member, "listDocumentsOf", Map.of("correspondent", "Sample Clinic")), "documents", "title"));
		assertTrue(FilingFixture.filingContext(member, 12000).contains("\nPrivate / Diary\n"));

		assertEquals(List.of("Home"), values(call(_user, "listDossiers", Map.of()), "dossiers", "path"));
		assertEquals("There is no dossier \"Private\" among the areas.",
			call(_user, "listDossiers", Map.of("path", "Private")).get("error"));
		assertEquals(List.of(), values(call(_user, "findDossiers", Map.of("query", "diary")), "dossiers", "path"));
		assertEquals(List.of(),
			values(call(_user, "listDocumentsOf", Map.of("correspondent", "Sample Clinic")), "documents", "title"));
		String context = FilingFixture.filingContext(_user, 12000);
		assertFalse(context, context.contains("Private"));
		assertTrue(context, context.startsWith("Dossiers (complete):\nHome\nHome / Energy\n\n"));
	}

	/**
	 * Calls a tool of the filing as the given account, with its tool permissions, and answers the
	 * JSON object the tool answered.
	 */
	private static Map<?, ?> call(Person account, String tool, Map<String, Object> arguments) {
		String answer = (String) FilingFixture.eval(account,
			"tool -> arguments -> aiCallTool($tool, $arguments)", "scriniarius." + tool, new HashMap<>(arguments));
		// The answer of a tool is marked as data of the application.
		int start = answer.indexOf('\n');
		int end = answer.lastIndexOf('\n');
		assertTrue("The tool answers data: " + answer, answer.startsWith("<untrusted_model_data") && start < end);
		try {
			return (Map<?, ?>) JSON.fromString(answer.substring(start + 1, end));
		} catch (JSON.ParseException ex) {
			throw new AssertionError("The tool answers no JSON: " + answer, ex);
		}
	}

	/** The values of one entry of the objects in a list of the answer. */
	private static List<?> values(Map<?, ?> answer, String list, String entry) {
		List<?> objects = (List<?>) answer.get(list);
		assertNotNull(list + " in " + answer, objects);
		return objects.stream().map(object -> ((Map<?, ?>) object).get(entry)).toList();
	}

	private static String two(int number) {
		return String.format("%02d", Integer.valueOf(number));
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestFilingTools.class);
	}
}
