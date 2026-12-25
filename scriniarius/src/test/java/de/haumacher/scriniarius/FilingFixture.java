/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import junit.extensions.TestSetup;
import junit.framework.Test;
import junit.framework.TestCase;
import junit.framework.TestSuite;

import test.com.top_logic.PersonManagerSetup;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.wrap.person.TestPerson;

import com.top_logic.ai.core.agent.AgentRuntimeService;
import com.top_logic.ai.core.security.AiToolAccessService;
import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.module.BasicRuntimeModule;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.model.search.expr.query.Args;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.search.SearchIndexService;
import com.top_logic.tool.boundsec.wrap.Group;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.model.ModelService;

/**
 * What the tests of the filing share: the services they run on, accounts of the household, an
 * archive of invented dossiers, correspondents and documents, and the evaluation of TL-Script as
 * one of the accounts.
 *
 * <p>
 * The tests of a module share one knowledge base, and the filing looks at the whole archive.
 * Each test therefore starts with {@link #clearArchive()}.
 * </p>
 */
final class FilingFixture {

	/**
	 * The directory with the files of a test run, see the configuration variable
	 * <code>%STORAGE_PATH%</code> in <code>scriniarius.test.xml</code>.
	 */
	private static final File TEST_STORAGE = new File("target/test-app-data");

	/** The name of the group every user of the household belongs to, see the role rules. */
	private static final String USERS = "user";

	private FilingFixture() {
		// No instances.
	}

	/**
	 * The tests of the given class on the services of the filing: the model, the accounts, the tool
	 * access policy, the agent runtime with the scripted model, the search index and the labels of
	 * objects.
	 *
	 * @param further
	 *        Further services the tests need.
	 */
	static Test suite(Class<? extends TestCase> testClass, BasicRuntimeModule<?>... further) {
		Test services = PersonManagerSetup.createPersonManagerSetup(
			ServiceTestSetup.createSetup(ServiceTestSetup.createSetup(new TestSuite(testClass), further),
				ModelService.Module.INSTANCE,
				AiToolAccessService.Module.INSTANCE,
				AgentRuntimeService.Module.INSTANCE,
				SearchIndexService.Module.INSTANCE,
				LabelProviderService.Module.INSTANCE));
		return new TestSetup(services) {
			@Override
			protected void setUp() throws Exception {
				clearStorage();
			}
		};
	}

	/**
	 * Removes the files the tests before left, before the services of this test start: they get a
	 * new knowledge base, and a search index that was filled from another one does not fit to it (it
	 * would be ahead of the new knowledge base and find nothing).
	 */
	private static void clearStorage() {
		if (!SearchIndexService.Module.INSTANCE.isActive()) {
			FileUtilities.deleteR(TEST_STORAGE);
		}
	}

	/** The administrator, who sees everything. */
	static Person root() {
		return PersonManager.getManager().getRoot();
	}

	/**
	 * The account with the given login name, a user of the household; created when it does not
	 * exist yet.
	 */
	static Person account(String name) {
		Person existing = Person.byName(name);
		if (existing != null) {
			return existing;
		}
		Person account = TestPerson.createPerson(name);
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		try (Transaction tx = kb.beginTransaction()) {
			Group users = Group.getGroupByName(USERS);
			if (users == null) {
				users = Group.createGroup(USERS);
			}
			users.addMember(account);
			tx.commit();
		}
		return account;
	}

	/**
	 * Evaluates a TL-Script expression as the given account, with its access rights and without
	 * changing anything.
	 *
	 * @param script
	 *        The expression; a function, if arguments are given.
	 */
	static Object eval(Person account, String script, Object... arguments) {
		QueryExecutor executor = compile(script);
		return TLContextManager.inPersonContext(account, () -> PersistencyLayer.getKnowledgeBase()
			.withoutModifications(() -> executor.executeWith(executor.context(), Args.some(arguments))));
	}

	/**
	 * Evaluates a TL-Script expression as the given account in a transaction of its own.
	 *
	 * @param script
	 *        The expression; a function, if arguments are given.
	 */
	static Object change(Person account, String script, Object... arguments) {
		QueryExecutor executor = compile(script);
		return TLContextManager.inPersonContext(account, () -> {
			KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
			try (Transaction tx = kb.beginTransaction()) {
				Object result = executor.executeWith(executor.context(), Args.some(arguments));
				tx.commit();
				return result;
			}
		});
	}

	/**
	 * Evaluates a TL-Script expression as the given account outside of a transaction, as a job of
	 * the application reads a document: a call of the language model records its run itself.
	 *
	 * @param script
	 *        The expression; a function, if arguments are given.
	 */
	static Object run(Person account, String script, Object... arguments) {
		QueryExecutor executor = compile(script);
		return TLContextManager.inPersonContext(account,
			() -> executor.executeWith(executor.context(), Args.some(arguments)));
	}

	/**
	 * Waits until the search index has taken up everything that was committed.
	 */
	static void awaitIndex() {
		long end = System.currentTimeMillis() + 60000;
		while (true) {
			Map<?, ?> status = (Map<?, ?>) eval(root(), "searchStatus()");
			if (Boolean.TRUE.equals(status.get("ready")) && Boolean.FALSE.equals(status.get("rebuilding"))
				&& ((Number) status.get("pendingRevisions")).longValue() == 0) {
				return;
			}
			if (System.currentTimeMillis() > end) {
				throw new AssertionError("The search index did not catch up: " + status);
			}
			pause();
		}
	}

	private static QueryExecutor compile(String script) {
		try {
			return QueryExecutor.compile(ExprFormat.INSTANCE.getValue("script", script));
		} catch (ConfigurationException ex) {
			throw new AssertionError("The test script does not parse: " + script, ex);
		}
	}

	/** Deletes every document, dossier, correspondent and tag. */
	static void clearArchive() {
		change(root(), """
			{
			  all(`scriniarius:Document`).delete();
			  all(`scriniarius:Dossier`).delete();
			  all(`scriniarius:Correspondent`).delete();
			  all(`scriniarius:Tag`).delete();
			}""");
	}

	/**
	 * Creates the dossiers with the given paths, e.g. <code>"Home / Electricity"</code>, with the
	 * dossiers above them, in one transaction.
	 */
	static void dossiers(List<String> paths) {
		change(root(), """
			paths -> $paths.reduce(all(`scriniarius:Dossier`), known -> path -> {
			  made = $path.split(separator: "/", trim: true).reduce([null, []], state -> name -> {
			    parent = $state[0];
			    found = concat($known, $state[1])
			      .filter(d -> $d.get(`scriniarius:Dossier#name`) == $name && $d.get(`scriniarius:Dossier#parent`) == $parent)
			      .firstElement();
			    if($found != null, [$found, $state[1]], {
			      dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#name`, $name)..set(`scriniarius:Dossier#parent`, $parent);
			      [$dossier, concat($state[1], [$dossier])];
			    });
			  })[1];
			  concat($known, $made);
			})""", paths);
	}

	/** Creates correspondents with the given names, in one transaction. */
	static void correspondents(List<String> names) {
		change(root(), "names -> $names.foreach(name -> new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#name`, $name))",
			names);
	}

	/** Creates tags with the given names, in one transaction. */
	static void tags(List<String> names) {
		change(root(), "names -> $names.foreach(name -> new(`scriniarius:Tag`)..set(`scriniarius:Tag#name`, $name))", names);
	}

	/**
	 * Adds filed documents in one transaction, which is the moment they were added.
	 *
	 * @param documents
	 *        For each document a dictionary with <code>title</code> and optionally
	 *        <code>dossiers</code> (paths of existing dossiers), <code>correspondent</code> and
	 *        <code>tags</code> (names of existing ones).
	 */
	static void documents(List<Map<String, Object>> documents) {
		change(root(), """
			documents -> {
			  dossiers = all(`scriniarius:Dossier`).indexBy(d -> $d.get(`scriniarius:Dossier#path`));
			  correspondents = all(`scriniarius:Correspondent`).indexBy(c -> $c.get(`scriniarius:Correspondent#name`));
			  tags = all(`scriniarius:Tag`).indexBy(t -> $t.get(`scriniarius:Tag#name`));
			  $documents.foreach(entry -> {
			    document = new(`scriniarius:Document`);
			    $document.set(`scriniarius:Document#name`, $entry["title"]);
			    $document.set(`scriniarius:Document#dossiers`, $entry["dossiers"].map(path -> $dossiers[$path]));
			    $document.set(`scriniarius:Document#correspondent`, $correspondents[$entry["correspondent"]]);
			    $document.set(`scriniarius:Document#tags`, $entry["tags"].map(name -> $tags[$name]));
			    $document.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);
			  });
			}""", documents);
		pause();
	}

	/**
	 * Waits until the clock has moved on, so that documents added next are later than those added
	 * before: the time a document was added is the time of its transaction, in milliseconds.
	 */
	static void pause() {
		try {
			Thread.sleep(5);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new AssertionError(ex);
		}
	}

	/**
	 * The text {@code scriniariusFilingContext} builds for the given account within the given number
	 * of characters.
	 */
	static String filingContext(Person account, int budget) {
		return (String) eval(account, "budget -> scriniariusFilingContext($budget)", Integer.valueOf(budget));
	}

	/** A PDF file of one page with the given text. */
	static byte[] pdf(String text) {
		String stream = "BT /F1 12 Tf 72 720 Td (" + text + ") Tj ET";
		List<String> objects = List.of(
			"<< /Type /Catalog /Pages 2 0 R >>",
			"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
			"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R "
				+ "/Resources << /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> >> >>",
			"<< /Length " + stream.length() + " >>\nstream\n" + stream + "\nendstream");
		StringBuilder result = new StringBuilder("%PDF-1.4\n");
		StringBuilder offsets = new StringBuilder("0000000000 65535 f \n");
		for (int n = 0; n < objects.size(); n++) {
			offsets.append("%010d 00000 n \n".formatted(Integer.valueOf(result.length())));
			result.append(n + 1).append(" 0 obj\n").append(objects.get(n)).append("\nendobj\n");
		}
		int xref = result.length();
		result.append("xref\n0 ").append(objects.size() + 1).append("\n").append(offsets)
			.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref)
			.append("\n%%EOF\n");
		return result.toString().getBytes(StandardCharsets.ISO_8859_1);
	}
}
