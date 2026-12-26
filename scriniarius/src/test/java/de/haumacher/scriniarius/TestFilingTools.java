/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.message.ToolCall;
import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.tool.api.ToolSchema;
import com.top_logic.basic.json.JSON;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * The tools of the filing, called by the language model while a document is filed: each answers at
 * most 30 entries and says when there are more, and each answers only what is in the area of that
 * document and what the account may see.
 */
public class TestFilingTools extends BasicTestCase {

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("filing-test-user");
		FilingFixture.clearArchive();
	}

	/** {@code listDossiers} lists the top dossiers, or the sub-dossiers of a dossier, 30 at most. */
	public void testListDossiers() {
		List<String> paths = new ArrayList<>();
		for (int matter = 1; matter <= 35; matter++) {
			paths.add("Home / Matter " + two(matter));
		}
		paths.add("Taxes");
		FilingFixture.dossiers(paths);
		FilingFixture.documents(List.of(Map.of("title", "Paper", "dossiers", List.of("Home / Matter 01"))));

		Map<?, ?> top = call(_user, "listDossiers", Map.of());
		assertEquals(List.of("Home", "Taxes"), values(top, "dossiers", "path"));
		assertEquals(List.of(35, 0), values(top, "dossiers", "subDossiers"));
		assertEquals(Boolean.FALSE, top.get("more"));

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
	 * The tools show an area with members to these, and to nobody else, even in a filing for its
	 * documents.
	 */
	public void testOnlyWhatTheAccountMaySee() {
		Person member = FilingFixture.account("filing-test-member");
		TLObject area = FilingFixture.area("Private", member);
		FilingFixture.dossiers(area, List.of("Self / Diary"));
		FilingFixture.correspondents(area, List.of("Sample Clinic"));
		FilingFixture.tags(area, List.of("clinic"));
		FilingFixture.documents(area, List.of(
			Map.of("title", "Report", "dossiers", List.of("Self / Diary"), "correspondent", "Sample Clinic")));
		FilingFixture.awaitIndex();

		assertEquals(List.of("Self"), values(call(member, area, "listDossiers", Map.of()), "dossiers", "path"));
		assertEquals(List.of("Self / Diary"),
			values(call(member, area, "listDossiers", Map.of("path", "Self")), "dossiers", "path"));
		assertEquals(List.of("Self / Diary"),
			values(call(member, area, "findDossiers", Map.of("query", "diary")), "dossiers", "path"));
		assertEquals(List.of("Report"),
			values(call(member, area, "listDocumentsOf", Map.of("correspondent", "Sample Clinic")), "documents", "title"));
		assertEquals(List.of("clinic"), call(member, area, "findNames", Map.of("query", "clinic")).get("tags"));
		assertTrue(FilingFixture.filingContext(member, area, 12000).contains("\nSelf / Diary\n"));

		assertEquals(List.of(), values(call(_user, area, "listDossiers", Map.of()), "dossiers", "path"));
		assertEquals("There is no dossier \"Self\" among the top dossiers.",
			call(_user, area, "listDossiers", Map.of("path", "Self")).get("error"));
		assertEquals(List.of(), values(call(_user, area, "findDossiers", Map.of("query", "diary")), "dossiers", "path"));
		assertTrue(String.valueOf(call(_user, area, "listDocumentsOf", Map.of("correspondent", "Sample Clinic")).get("error"))
			.startsWith("No correspondent is called"));
		Map<?, ?> names = call(_user, area, "findNames", Map.of("query", "clinic"));
		assertEquals(List.of(), names.get("tags"));
		assertEquals(List.of(), names.get("correspondents"));
		assertEquals("Dossiers (complete):\n\nTags (complete):\n\nCorrespondents (complete):",
			FilingFixture.filingContext(_user, area, 12000));
	}

	/** An account with access to several areas gets from the tools only what is in the area of the document. */
	public void testOnlyTheAreaOfTheDocument() {
		TLObject home = FilingFixture.area("Home");
		TLObject work = FilingFixture.area("Work");
		for (TLObject area : List.of(home, work)) {
			String own = area == home ? "Rose" : "Steel";
			FilingFixture.dossiers(area, List.of("Shared / " + own + " matter"));
			FilingFixture.correspondents(area, List.of("Shared Ltd.", own + " Shared Ltd."));
			FilingFixture.tags(area, List.of("shared-" + own));
			FilingFixture.documents(area, List.of(
				Map.of("title", own + " letter", "dossiers", List.of("Shared"), "correspondent", "Shared Ltd.")));
		}
		FilingFixture.awaitIndex();

		for (Person account : List.of(_user, FilingFixture.root())) {
			assertEquals(List.of("Shared / Steel matter"),
				values(call(account, work, "listDossiers", Map.of("path", "Shared")), "dossiers", "path"));
			assertEquals(List.of("Shared / Steel matter"),
				values(call(account, work, "findDossiers", Map.of("query", "matter")), "dossiers", "path"));
			assertEquals(List.of(), values(call(account, work, "findDossiers", Map.of("query", "rose")), "dossiers", "path"));
			assertEquals(List.of("Steel letter"),
				values(call(account, work, "listDocumentsOf", Map.of("correspondent", "Shared Ltd.")), "documents", "title"));
			assertTrue(call(account, work, "listDocumentsOf", Map.of("correspondent", "Rose Shared Ltd.")).containsKey("error"));
			Map<?, ?> names = call(account, work, "findNames", Map.of("query", "shared"));
			assertEquals(List.of("Shared Ltd.", "Steel Shared Ltd."), names.get("correspondents"));
			assertEquals(List.of("shared-Steel"), names.get("tags"));
		}
	}

	/** Called by an assistant and not by the filing, the tools say why they do not answer, and list nothing. */
	public void testNoAnswerOutsideOfAFiling() {
		FilingFixture.dossiers(List.of("Secret"));
		FilingFixture.correspondents(List.of("Secret"));
		FilingFixture.tags(List.of("Secret"));
		FilingFixture.documents(List.of(Map.of("title", "Secret", "dossiers", List.of("Secret"), "correspondent", "Secret")));
		FilingFixture.awaitIndex();

		assertNoAnswer();
	}

	/** The area is known as long as the model is asked about the document, and not longer, however that ends. */
	public void testAreaIsForgottenAfterTheFiling() {
		TLObject area = FilingFixture.area();
		String ask = "area -> scriniariusChatInArea($area, [\"Where to?\"], tools: [\"scriniarius.listDossiers\"], maxTokens: 1000)";

		ScriptedProvider.install((request, turn) -> Reply.text("There"));
		FilingFixture.run(_user, "area -> {" + ask.substring("area -> ".length()) + "; null; }", area);
		assertNoAnswer();
		assertNoArea("area -> {" + ask.substring("area -> ".length()) + "; scriniariusFilingArea(); }", area);

		ScriptedProvider.install((request, turn) -> {
			throw new ProviderException(ProviderException.Kind.AUTHENTICATION, 401, "The model fails.");
		});
		try {
			FilingFixture.run(_user, ask, area);
			fail("The model fails.");
		} catch (RuntimeException ex) {
			// Expected.
		}
		assertNoArea("scriniariusFilingArea()");
		assertNoArea("area -> { try(" + ask.substring("area -> ".length()) + ", msg -> null); scriniariusFilingArea(); }", area);
	}

	private void assertNoArea(String script, Object... arguments) {
		try {
			FilingFixture.run(_user, script, arguments);
		} catch (RuntimeException ex) {
			return;
		}
		fail("There must be no area: " + script);
	}

	private void assertNoAnswer() {
		for (Map.Entry<String, Map<String, Object>> call : Map.<String, Map<String, Object>> of(
			"listDossiers", Map.of(),
			"findDossiers", Map.of("query", "Secret"),
			"listDocumentsOf", Map.of("correspondent", "Secret"),
			"findNames", Map.of("query", "Secret")).entrySet()) {
			String answer = (String) FilingFixture.eval(_user, "tool -> arguments -> aiCallTool($tool, $arguments)",
				"scriniarius." + call.getKey(), new HashMap<>(call.getValue()));
			// In the English and in the German message.
			assertTrue(call.getKey() + " tells why: " + answer,
				answer.contains("filing of a document") || answer.contains("Ablage eines Dokuments"));
			assertFalse(call.getKey() + " lists nothing: " + answer, answer.contains("Secret"));
		}
	}

	/**
	 * Two documents of different areas filed at the same time, by the same account: the tools of each,
	 * several at once, answer from the area of its document only.
	 */
	public void testTwoFilingsAtTheSameTime() throws Exception {
		Map<String, TLObject> areas = Map.of("Home", FilingFixture.area("Home"), "Work", FilingFixture.area("Work"));
		areas.forEach((name, area) -> {
			FilingFixture.dossiers(area, List.of("Dossier of " + name));
			FilingFixture.tags(area, List.of("tag of " + name));
		});
		int rounds = 5;
		// All requests of a round are open at the same time, so both areas are bound whenever a tool runs.
		CyclicBarrier together = new CyclicBarrier(2);
		ScriptedProvider.install((request, turn) -> {
			try {
				together.await(30, TimeUnit.SECONDS);
			} catch (Exception ex) {
				throw new IllegalStateException("The filings do not run at the same time.", ex);
			}
			if (FilingFixture.toolResults(request).size() == 3 * rounds) {
				return Reply.text("Done");
			}
			String list = request.tools().stream().map(ToolSchema::name).filter(tool -> tool.endsWith("listDossiers")).findFirst().get();
			String find = request.tools().stream().map(ToolSchema::name).filter(tool -> tool.endsWith("findNames")).findFirst().get();
			int call = FilingFixture.toolResults(request).size();
			return Reply.of(new ToolCall("call-" + call, list, "{}"), new ToolCall("call-" + (call + 1), find, "{\"query\": \"tag\"}"),
				new ToolCall("call-" + (call + 2), list, "{\"path\": \"Dossier of Home\"}"));
		});

		ExecutorService filings = Executors.newFixedThreadPool(2);
		try {
			List<Future<?>> running = new ArrayList<>();
			areas.forEach((name, area) -> running.add(filings.submit(() -> ThreadContext.inSystemContext(TestFilingTools.class,
				() -> FilingFixture.run(_user, """
					area -> name -> scriniariusChatInArea($area, ["For " + $name],
					  tools: ["scriniarius.listDossiers", "scriniarius.findNames"], maxTokens: 1000)""", area, name)))));
			for (Future<?> filing : running) {
				filing.get(60, TimeUnit.SECONDS);
			}
		} finally {
			filings.shutdownNow();
		}

		for (String name : areas.keySet()) {
			String other = name.equals("Home") ? "Work" : "Home";
			List<String> results = ScriptedProvider.requests().stream()
				.filter(request -> request.messages().toString().contains("For " + name))
				.map(FilingFixture::toolResults)
				.max(Comparator.comparingInt(List::size)).get();
			assertEquals(3 * rounds, results.size());
			for (int n = 0; n < results.size(); n += 3) {
				assertTrue(results.get(n), results.get(n).contains("Dossier of " + name));
				assertFalse(results.get(n), results.get(n).contains("Dossier of " + other));
				assertTrue(results.get(n + 1), results.get(n + 1).contains("tag of " + name));
				assertFalse(results.get(n + 1), results.get(n + 1).contains("tag of " + other));
				assertEquals(results.get(n + 2), name.equals("Work"), results.get(n + 2).contains("There is no dossier"));
			}
		}
	}

	/** The {@link #call(Person, TLObject, String, Map) answer} in the area that is there without a test creating one. */
	private static Map<?, ?> call(Person account, String tool, Map<String, Object> arguments) {
		return call(account, FilingFixture.area(), tool, arguments);
	}

	/**
	 * The JSON object a tool answers to the model while a document of the area is filed for the
	 * account, with its tool permissions.
	 */
	private static Map<?, ?> call(Person account, TLObject area, String tool, Map<String, Object> arguments) {
		String answer = FilingFixture.callTool(account, area, tool, JSON.toString(arguments));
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
