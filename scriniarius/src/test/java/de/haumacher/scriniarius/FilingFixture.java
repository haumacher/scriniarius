/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

import junit.extensions.TestSetup;
import junit.framework.Test;
import junit.framework.TestCase;
import junit.framework.TestSuite;

import test.com.top_logic.PersonManagerSetup;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.wrap.person.TestPerson;

import com.top_logic.ai.core.message.ToolCall;
import com.top_logic.ai.core.message.ToolResultMessage;
import com.top_logic.ai.core.message.ToolState;
import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.core.agent.AgentRuntimeService;
import com.top_logic.ai.core.security.AiToolAccessService;
import com.top_logic.basic.BufferingProtocol;
import com.top_logic.basic.FileManager;
import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.module.BasicRuntimeModule;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.element.meta.AssociationStorage;
import com.top_logic.element.meta.AttributeOperations;
import com.top_logic.element.meta.kbbased.WrapperMetaAttributeUtil;
import com.top_logic.knowledge.objects.KnowledgeAssociation;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.db2.InitialDataSetup;
import com.top_logic.knowledge.service.migration.MigrationConfig;
import com.top_logic.knowledge.service.migration.MigrationService;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.knowledge.service.migration.StartupAction;
import com.top_logic.knowledge.service.migration.Version;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.instance.importer.XMLInstanceImporter;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.model.search.expr.query.Args;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.search.SearchIndexService;
import com.top_logic.tool.boundsec.wrap.Group;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.account.LoanStatements;
import de.haumacher.scriniarius.filing.ParserService;
import de.haumacher.scriniarius.filing.ReadingService;
import de.haumacher.scriniarius.filing.TextService;

/**
 * What the tests of the filing share: the services they run on, accounts, an
 * archive of invented dossiers, correspondents and documents, and the evaluation of TL-Script as
 * one of the accounts.
 *
 * <p>
 * The tests of a module share one knowledge base, and the filing looks at the whole archive.
 * Each test therefore starts with {@link #clearArchive()}, which leaves one area open to all.
 * </p>
 */
final class FilingFixture {

	/**
	 * The directory with the files of a test run, see the configuration variable
	 * <code>%STORAGE_PATH%</code> in <code>scriniarius.test.xml</code>.
	 */
	private static final File TEST_STORAGE = new File("target/test-app-data");

	/** The name of the group every user of the archive belongs to, see the role rules. */
	private static final String USERS = "user";

	/** The file with the kinds of documents a new installation starts with. */
	static final String KINDS = "Kinds_of_documents.objects.xml";

	/** The name of the area that is there without a test creating one. */
	static final String AREA = "Archiv";

	private FilingFixture() {
		// No instances.
	}

	/** What is said of a file that a program has left behind. */
	static String refused(String fileName) {
		return "\"" + fileName + "\" is a temporary file of a program. The archive does not take such files.";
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
		return suite(new TestSuite(testClass), further);
	}

	private static Test suite(Test tests, BasicRuntimeModule<?>... further) {
		Test services = PersonManagerSetup.createPersonManagerSetup(
			ServiceTestSetup.createSetup(ServiceTestSetup.createSetup(tests, further),
				ModelService.Module.INSTANCE,
				LoanStatements.Module.INSTANCE,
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

	/** As {@link #suite(Class, BasicRuntimeModule...)}, with the reading of the pending documents. */
	static Test readingSuite(Class<? extends TestCase> testClass, BasicRuntimeModule<?>... further) {
		BasicRuntimeModule<?>[] modules = Arrays.copyOf(further, further.length + 1);
		modules[further.length] = ReadingService.Module.INSTANCE;
		return suite(new TestSetup(new TestSuite(testClass)) {
			@Override
			protected void setUp() throws Exception {
				startReading();
			}

			@Override
			protected void tearDown() throws Exception {
				stopReading();
			}
		}, modules);
	}

	/** As an application starts its services: only then the reading begins. */
	static void startReading() throws Exception {
		start(ReadingService.Module.INSTANCE);
	}

	/** As {@link #startReading()}, for the texts of the files. */
	static void startTexts() throws Exception {
		start(TextService.Module.INSTANCE);
	}

	/** As {@link #startReading()}, for the writing of parsers. */
	static void startParsers() throws Exception {
		start(ParserService.Module.INSTANCE);
	}

	/** As {@link #stopReading()}, for the writing of parsers. */
	static void stopParsers() throws InterruptedException {
		stop(ParserService.Module.INSTANCE, ParserService.THREAD);
	}

	private static void start(BasicRuntimeModule<?> module) throws Exception {
		if (!module.isActive()) {
			ModuleUtil.INSTANCE.startUp(module);
		}
		ModuleUtil.INSTANCE.startApplicationServices(List.of(module));
		ModuleUtil.INSTANCE.setApplicationServices(null);
	}

	/** Stops the reading and waits for the end of its thread. */
	static void stopReading() throws InterruptedException {
		stop(ReadingService.Module.INSTANCE, ReadingService.THREAD);
	}

	/** As {@link #stopReading()}, for the texts of the files. */
	static void stopTexts() throws InterruptedException {
		stop(TextService.Module.INSTANCE, TextService.TEXT_THREAD, TextService.RECOGNITION_THREAD);
	}

	private static void stop(BasicRuntimeModule<?> module, String... threads) throws InterruptedException {
		if (module.isActive()) {
			ModuleUtil.INSTANCE.shutDown(module);
		}
		for (Thread thread : Thread.getAllStackTraces().keySet()) {
			if (List.of(threads).contains(thread.getName())) {
				thread.join(20_000);
				TestCase.assertFalse("The thread has ended.", thread.isAlive());
			}
		}
	}

	/** Waits until no document is still to be read. */
	static void awaitRead() throws InterruptedException {
		long end = System.currentTimeMillis() + 20_000;
		while (true) {
			HistoryUtils.updateSessionRevision();
			Object queued = eval(root(), "all(`scriniarius:Document`).filter(d -> scriniariusIsQueued($d)).size()");
			if (((Number) queued).intValue() == 0) {
				return;
			}
			TestCase.assertTrue("The documents are read.", System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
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
	 * The account with the given login name, a user of the archive; created when it does not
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
		return TLContextManager.inPersonContext(account, () -> evalHere(script, arguments));
	}

	/** As {@link #eval(Person, String, Object...)}, as the account and in the language of the current thread. */
	static Object evalHere(String script, Object... arguments) {
		QueryExecutor executor = compile(script);
		return PersistencyLayer.getKnowledgeBase()
			.withoutModifications(() -> executor.executeWith(executor.context(), Args.some(arguments)));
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
		return TLContextManager.inPersonContext(account, () -> runHere(script, arguments));
	}

	/** As {@link #run(Person, String, Object...)}, as the account and in the language of the current thread. */
	static Object runHere(String script, Object... arguments) {
		QueryExecutor executor = compile(script);
		return executor.executeWith(executor.context(), Args.some(arguments));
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

	static QueryExecutor compile(String script) {
		try {
			return QueryExecutor.compile(ExprFormat.INSTANCE.getValue("script", script));
		} catch (ConfigurationException ex) {
			throw new AssertionError("The test script does not parse: " + script, ex);
		}
	}

	/** Deletes every document, parser, dossier, correspondent, tag, kind and area, and creates the area {@link #AREA}. */
	static void clearArchive() {
		change(root(), """
			{
			  all(`scriniarius:Document`).delete();
			  all(`scriniarius:Parser`).delete();
			  all(`scriniarius:Dossier`).delete();
			  all(`scriniarius:Correspondent`).delete();
			  all(`scriniarius:Tag`).delete();
			  all(`scriniarius:Kind`).delete();
			  all(`scriniarius:Area`).delete();
			}""");
		area(AREA);
	}

	/** Creates the kinds of documents a new installation starts with. */
	static void kinds() {
		kinds(FileManager.getInstance().getData(InitialDataSetup.DATA_PATH + KINDS));
	}

	/**
	 * As {@link #kinds()}, with the value of the kind "Invoice" that is an attribute of every document now, as the first one,
	 * where it was.
	 */
	static void formerKinds() {
		String sumInsured = "<object type=\"scriniarius:KindValue\">\n\t\t\t\t<attribute name=\"name\" value='#(\"Versicherungssumme\"";
		try (InputStream in = FileManager.getInstance().getData(InitialDataSetup.DATA_PATH + KINDS).getStream()) {
			String former = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceFirst("<attribute name=\"values\">", """
				<attribute name="values">
					<object type="scriniarius:KindValue">
						<attribute name="name" value='#("Rechnungssumme"@de, "Invoice total"@en)'/>
						<attribute name="explanation" value='#("Die ganze Summe der Rechnung, wenn sie vom zu zahlenden Betrag abweicht, z. B. bei einer Jahresabrechnung vor Abzug der Abschläge."@de, "The whole total of the invoice if it differs from the amount to pay, e.g. of an annual bill before the advance payments are deducted."@en)'/>
						<attribute name="type"><model-ref name="scriniarius:ValueType#money"/></attribute>
					</object>""").replace(sumInsured, """
					<object type="scriniarius:KindValue">
						<attribute name="name" value='#("Beitrag"@de, "Premium"@en)'/>
						<attribute name="explanation" value='#("Der Beitrag je Zahlung."@de, "The premium of one payment."@en)'/>
						<attribute name="type"><model-ref name="scriniarius:ValueType#money"/></attribute>
					</object>
					<object type="scriniarius:KindValue">
						<attribute name="name" value='#("Zahlungsweise"@de, "Payment interval"@en)'/>
						<attribute name="explanation" value='#("monatlich, vierteljährlich, halbjährlich oder jährlich."@de, "monthly, quarterly, half-yearly or yearly."@en)'/>
						<attribute name="type"><model-ref name="scriniarius:ValueType#text"/></attribute>
					</object>
					""" + sumInsured);
			kinds(BinaryDataFactory.createBinaryData(former.getBytes(StandardCharsets.UTF_8), "text/xml", KINDS));
		} catch (IOException ex) {
			throw new AssertionError(ex);
		}
	}

	private static void kinds(BinaryData data) {
		ThreadContext.inSystemContext(FilingFixture.class, () -> {
			BufferingProtocol log = new BufferingProtocol();
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				ModelService model = ModelService.getInstance();
				XMLInstanceImporter importer = new XMLInstanceImporter(model.getModel(), model.getFactory());
				importer.setLog(log.asI18NLog(ResourcesModule.getInstance().getLogBundle()));
				importer.importInstances(XMLInstanceImporter.loadConfig(data));
				log.checkErrors();
				tx.commit();
			} catch (ConfigurationException ex) {
				throw new AssertionError("The kinds cannot be read.", ex);
			}
		});
	}

	/** The kind of document with the given name in one of the languages. */
	static TLObject kind(String name) {
		return (TLObject) eval(root(), "name -> scriniariusKindNamed($name)", name);
	}

	/** Creates an area for the given members, open to all without any. */
	static TLObject area(String name, Person... members) {
		return (TLObject) change(root(), """
			name -> members -> new(`scriniarius:Area`)
			  ..set(`scriniarius:Area#name`, $name)
			  ..set(`scriniarius:Area#members`, $members)""", name, List.of(members));
	}

	/**
	 * Runs the startup actions of all migrations of this module, in the order of the versions and each
	 * in a transaction of its own, as the {@link MigrationService} does when a database skips versions.
	 */
	static void startupActions() {
		startupActions(version -> true);
	}

	/** Runs the startup actions of the migration with the given name only. */
	static void startupActions(String name) {
		startupActions(version -> version.getName().equals(name));
	}

	private static void startupActions(Predicate<Version> isRun) {
		BufferingProtocol log = new BufferingProtocol();
		List<MigrationConfig> migrations = MigrationUtil.readMigrations(log, "scriniarius");
		List<Version> versions = MigrationUtil.getAllVersions(log, migrations);
		log.checkErrors();
		ThreadContext.inSystemContext(FilingFixture.class, () -> {
			for (Version version : versions) {
				for (MigrationConfig migration : migrations) {
					if (isRun.test(version) && migration.getVersion().equals(version)) {
						migration.getStartupActions().forEach(FilingFixture::perform);
					}
				}
			}
		});
	}

	private static void perform(PolymorphicConfiguration<? extends StartupAction> config) {
		StartupAction action = SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY.getInstance(config);
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			action.perform();
			tx.commit();
		}
	}

	/**
	 * Stores that the document names the given account, as a former version did: the reference does
	 * not take an account any more, so its link is created in the knowledge base.
	 */
	static void nameAccount(TLObject document, Person account) {
		TLStructuredTypePart reference = document.tType().getPart("persons");
		inKnowledgeBase(kb -> {
			KnowledgeAssociation link = kb.createAssociation(document.tHandle(), account.tHandle(), table(reference));
			link.setAttributeValue(WrapperMetaAttributeUtil.META_ATTRIBUTE_ATTR, reference.tHandle());
		});
	}

	/**
	 * Evaluates a TL-Script expression as {@link #change(Person, String, Object...)}, but stores what a
	 * former version left: the constraints of the current model do not hold for it.
	 */
	static void changeInFormerVersion(String script) {
		QueryExecutor executor = compile(script);
		inKnowledgeBase(kb -> executor.executeWith(executor.context(), Args.none()));
	}

	private static String table(TLStructuredTypePart reference) {
		return ((AssociationStorage) AttributeOperations.getStorageImplementation(reference)).getTable();
	}

	/** Stores what a former version left, without the constraints of the current model, which hold again afterwards. */
	private static void inKnowledgeBase(Consumer<KnowledgeBase> change) {
		ThreadContext.inSystemContext(FilingFixture.class, () -> {
			KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
			ModelService constraints = ModelService.getInstance();
			kb.removeCommitChecker(constraints);
			try (Transaction tx = kb.beginTransaction()) {
				change.accept(kb);
				tx.commit();
			} finally {
				kb.addCommitChecker(constraints);
			}
		});
	}

	/** The area {@link #AREA}. */
	static TLObject area() {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Area`).filter(a -> $a.get(`scriniarius:Area#name`) == $name).singleElement()",
			AREA);
	}

	/**
	 * Creates the dossiers with the given paths, e.g. <code>"Home / Electricity"</code>, with the
	 * dossiers above them, in one transaction. Only the top ones are given the area.
	 */
	static void dossiers(TLObject area, List<String> paths) {
		change(root(), """
			area -> paths -> $paths.reduce(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#area`) == $area), known -> path -> {
			  made = $path.split(separator: "/", trim: true).reduce([null, []], state -> name -> {
			    parent = $state[0];
			    found = concat($known, $state[1])
			      .filter(d -> $d.get(`scriniarius:Dossier#name`) == $name && $d.get(`scriniarius:Dossier#parent`) == $parent)
			      .firstElement();
			    if($found != null, [$found, $state[1]], {
			      dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#name`, $name)..set(`scriniarius:Dossier#parent`, $parent);
			      if($parent == null, $dossier.set(`scriniarius:Dossier#area`, $area));
			      [$dossier, concat($state[1], [$dossier])];
			    });
			  })[1];
			  concat($known, $made);
			})""", area, paths);
	}

	/** Creates {@link #dossiers(TLObject, List) dossiers} in the area {@link #AREA}. */
	static void dossiers(List<String> paths) {
		dossiers(area(), paths);
	}

	/**
	 * Adds a mark to the dossier of the area with the given path.
	 *
	 * @param number
	 *        <code>null</code> for a mark of the correspondent alone.
	 * @param correspondent
	 *        The name of an existing one, <code>null</code> for a mark of the number alone.
	 */
	static void mark(TLObject area, String path, String number, String correspondent) {
		change(root(), """
			area -> path -> number -> correspondent -> {
			  dossier = all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#area`) == $area
			    && $d.get(`scriniarius:Dossier#path`) == $path).singleElement();
			  mark = new(`scriniarius:Mark`, $dossier);
			  $mark.set(`scriniarius:Mark#number`, $number);
			  $mark.set(`scriniarius:Mark#correspondent`, if($correspondent == null, null, all(`scriniarius:Correspondent`)
			    .filter(c -> $c.get(`scriniarius:Correspondent#area`) == $area && $c.get(`scriniarius:Correspondent#name`) == $correspondent).singleElement()));
			  $dossier.add(`scriniarius:Dossier#marks`, $mark);
			}""", area, path, number, correspondent);
	}

	/** Adds a {@link #mark(TLObject, String, String, String) mark} in the area {@link #AREA}. */
	static void mark(String path, String number, String correspondent) {
		mark(area(), path, number, correspondent);
	}

	/** Creates correspondents with the given names, in one transaction. */
	static void correspondents(TLObject area, List<String> names) {
		change(root(), """
			area -> names -> $names.foreach(name -> new(`scriniarius:Correspondent`)
			  ..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $name))""", area, names);
	}

	/** Creates correspondents in the area {@link #AREA}. */
	static void correspondents(List<String> names) {
		correspondents(area(), names);
	}

	/** Creates tags with the given names, in one transaction. */
	static void tags(TLObject area, List<String> names) {
		change(root(), """
			area -> names -> $names.foreach(name -> new(`scriniarius:Tag`)
			  ..set(`scriniarius:Tag#area`, $area)..set(`scriniarius:Tag#name`, $name))""", area, names);
	}

	/** Creates tags in the area {@link #AREA}. */
	static void tags(List<String> names) {
		tags(area(), names);
	}

	/**
	 * Adds filed documents in one transaction, which is the moment they were added.
	 *
	 * @param documents
	 *        For each document a dictionary with <code>title</code> and optionally
	 *        <code>dossiers</code> (paths of existing dossiers), <code>correspondent</code> and
	 *        <code>tags</code> (names of existing ones).
	 */
	static void documents(TLObject area, List<Map<String, Object>> documents) {
		change(root(), """
			area -> documents -> {
			  dossiers = all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#area`) == $area).indexBy(d -> $d.get(`scriniarius:Dossier#path`));
			  correspondents = all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#area`) == $area).indexBy(c -> $c.get(`scriniarius:Correspondent#name`));
			  tags = all(`scriniarius:Tag`).filter(t -> $t.get(`scriniarius:Tag#area`) == $area).indexBy(t -> $t.get(`scriniarius:Tag#name`));
			  $documents.foreach(entry -> {
			    document = new(`scriniarius:Document`);
			    $document.set(`scriniarius:Document#area`, $area);
			    $document.set(`scriniarius:Document#name`, $entry["title"]);
			    $document.set(`scriniarius:Document#dossiers`, $entry["dossiers"].map(path -> $dossiers[$path]));
			    $document.set(`scriniarius:Document#correspondent`, $correspondents[$entry["correspondent"]]);
			    $document.set(`scriniarius:Document#tags`, $entry["tags"].map(name -> $tags[$name]));
			    $document.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);
			  });
			}""", area, documents);
		pause();
	}

	/** Adds {@link #documents(TLObject, List) documents} to the area {@link #AREA}. */
	static void documents(List<Map<String, Object>> documents) {
		documents(area(), documents);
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
	 * The text {@code scriniariusFilingContext} builds of the area for the given account within the
	 * given number of characters.
	 */
	static String filingContext(Person account, TLObject area, int budget) {
		return (String) eval(account, "area -> budget -> scriniariusFilingContext($area, $budget)", area,
			Integer.valueOf(budget));
	}

	/** The {@link #filingContext(Person, TLObject, int) text} of the area {@link #AREA}. */
	static String filingContext(Person account, int budget) {
		return filingContext(account, area(), budget);
	}

	/**
	 * Calls a tool of the filing as the language model does while a document of the area is filed for the
	 * account.
	 *
	 * @return What the model gets as the answer of the tool.
	 */
	static String callTool(Person account, TLObject area, String tool, String arguments) {
		ScriptedProvider.install((request, turn) -> request.messages().stream().anyMatch(ToolResultMessage.class::isInstance)
			? Reply.text("Done")
			: Reply.of(new ToolCall("call", request.tools().get(0).name(), arguments)));
		run(account, """
			area -> tool -> scriniariusChatInArea($area, ["Where does it belong?"], tools: [$tool], maxTokens: 1000)""",
			area, "scriniarius." + tool);
		return toolResults(ScriptedProvider.requests().get(1)).get(0);
	}

	/** What the tools have answered so far to the model in the given request. */
	static List<String> toolResults(ProviderRequest request) {
		return request.messages().stream()
			.filter(ToolResultMessage.class::isInstance)
			.map(message -> ((ToolResultMessage) message).state())
			.map(state -> state instanceof ToolState.Completed completed ? completed.result() : String.valueOf(state))
			.toList();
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
