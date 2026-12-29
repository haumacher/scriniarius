/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.element.meta.AttributeOperations;
import com.top_logic.element.meta.SimpleEditContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.Flavor;
import com.top_logic.layout.basic.ThemeImage;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.layout.provider.MetaResourceProvider;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * The kinds of documents: how the filing chooses one, who keeps them, and what they show.
 */
public class TestKinds extends BasicTestCase {

	private Person _user;

	/** What the model answers as the kind of a document, as JSON. */
	private String _answer = "null";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("kinds-test-user");
		FilingFixture.clearArchive();
		FilingFixture.kinds();
	}

	/** The model chooses among the names there are, by their explanations, in the language of the user. */
	public void testAskedForAKind() {
		read(document(), Locale.ENGLISH);

		String asked = describe().systemPrompt();
		assertTrue(asked, asked.contains("\n  - Receipt: Confirms a payment, a purchase or a delivery: till receipt, delivery note, donation receipt. Not the invoice.\n"));
		assertFalse("Only in one language: " + asked, asked.contains("Beleg"));
		assertTrue("In the part that is the same for all documents: " + asked, asked.indexOf("- Receipt: ") < asked.indexOf("Today is "));
		List<?> names = offered();
		assertEquals(15, names.size());
		assertEquals("Certificate", names.get(0));
		assertTrue(names.toString(), names.contains("Insurance statement"));
		assertNull("None is an answer, too.", names.get(14));

		FilingFixture.change(FilingFixture.root(), "new(`scriniarius:Kind`)"
			+ "..set(`scriniarius:Kind#name`, #('Bauplan'@de, 'Construction plan'@en))"
			+ "..set(`scriniarius:Kind#explanation`, #('Zeichnungen\neines Hauses.'@de, 'Drawings\nof a house.'@en))");
		read(document(), Locale.GERMAN);

		asked = describe().systemPrompt();
		assertTrue("In one line: " + asked, asked.contains("\n  - Bauplan: Zeichnungen eines Hauses.\n"));
		assertTrue(offered().toString(), offered().contains("Bauplan"));
	}

	/** Without any kind, the model is not asked for one. */
	public void testNoKindsAtAll() {
		FilingFixture.change(FilingFixture.root(), "all(`scriniarius:Kind`).delete()");
		_answer = "\"Invoice\"";
		TLObject document = document();

		read(document, Locale.ENGLISH);

		assertFalse(describe().systemPrompt(), describe().systemPrompt().contains("- kind"));
		assertFalse(properties().containsKey("kind"));
		assertFalse(((List<?>) describe().responseFormat().schema().get("required")).contains("kind"));
		assertRead(document, null);
	}

	/** The answer is found by the name in either language, whatever the language of the user. */
	public void testAnswerInEitherLanguage() {
		for (String answer : List.of("Payslip", "Gehaltsabrechnung", " payslip ")) {
			_answer = "\"" + answer + "\"";
			TLObject document = document();
			read(document, Locale.ENGLISH);
			assertRead(document, "Payslip");
		}
	}

	/** An answer that names no kind leaves the document without one, also if it had one; no kind is created. */
	public void testAnswerWithoutAKind() {
		for (String answer : List.of("null", "\"null\"", "\"\"", "\"Love letter\"", "\"other\"")) {
			_answer = answer;
			TLObject document = document();
			setKind(document, "Contract");
			read(document, Locale.ENGLISH);
			assertRead(document, null);
		}
		assertEquals(14.0, FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:Kind`).size()"));
	}

	/** Assigning from the stored text tells the kind to the model and leaves it alone. */
	public void testStoredTextKeepsTheKind() {
		TLObject document = document();
		_answer = "\"Letter\"";
		read(document, Locale.ENGLISH);
		setKind(document, "Contract");

		assign(document, Locale.GERMAN);
		String told = ScriptedProvider.requests().get(0).messages().toString();
		assertTrue(told, told.contains("Kind: Vertrag\n"));
		assertRead(document, "Contract");

		setKind(document, null);
		assign(document, Locale.GERMAN);
		told = ScriptedProvider.requests().get(0).messages().toString();
		assertTrue(told, told.contains("Kind: none of the known kinds\n"));
		assertRead(document, null);
	}

	/** The kinds are one list for all areas: a document that is moved keeps its kind. */
	public void testMovedDocumentKeepsItsKind() {
		TLObject document = document();
		_answer = "\"Letter\"";
		read(document, Locale.ENGLISH);

		FilingFixture.change(_user, "document -> area -> scriniariusMove($document, $area)", document, FilingFixture.area("Other"));
		assertEquals("Letter", kind(document, Locale.ENGLISH));
		assign(document, Locale.ENGLISH);

		assertRead(document, "Letter");
	}

	/** Every user reads the kinds, only administrators keep them. */
	public void testOnlyAdministratorsKeepKinds() {
		assertEquals("Invoice", run(_user, Locale.ENGLISH, "label(scriniariusKindNamed('Rechnung'))"));
		assertNotNull(FilingFixture.eval(_user, "scriniariusKindNamed('Rechnung').get(`scriniarius:Kind#explanation`)"));

		for (String script : List.of("new(`scriniarius:Kind`)..set(`scriniarius:Kind#name`, 'Mine'@en)",
			"scriniariusKindNamed('Invoice').set(`scriniarius:Kind#name`, 'Mine'@en)",
			"scriniariusKindNamed('Invoice').set(`scriniarius:Kind#explanation`, 'Mine'@en)",
			"scriniariusKindNamed('Invoice').delete()")) {
			assertRefused(null, _user, script);
			FilingFixture.change(FilingFixture.root(), "{" + script + "; null; }");
			FilingFixture.change(FilingFixture.root(), "all(`scriniarius:Kind`).delete()");
			FilingFixture.kinds();
		}
	}

	/** No two kinds have the same name, in whatever language and case, and none has no name. */
	public void testNames() {
		for (String name : List.of("'Invoice'@en", "' iNVOICE'@en", "'Rechnung'@en", "'Invoice'@de", "#('New'@en, 'rechnung'@de)")) {
			assertRefused("There is already a kind named", FilingFixture.root(), "new(`scriniarius:Kind`)..set(`scriniarius:Kind#name`, " + name + ")");
			assertRefused("There is already a kind named", FilingFixture.root(), "scriniariusKindNamed('Letter').set(`scriniarius:Kind#name`, " + name + ")");
		}
		assertRefused(null, FilingFixture.root(), "new(`scriniarius:Kind`)..set(`scriniarius:Kind#icon`, 'css:bi bi-x')");
		assertRefused(null, FilingFixture.root(), "scriniariusKindNamed('Letter').set(`scriniarius:Kind#name`, null)");

		// Its own names are not taken, and both may be the same.
		FilingFixture.change(FilingFixture.root(), "scriniariusKindNamed('Letter').set(`scriniarius:Kind#name`, #('letter'@en, 'Letter'@de))");
		FilingFixture.change(FilingFixture.root(), "scriniariusKindNamed('Letter').set(`scriniarius:Kind#name`, #('Letter'@en, 'Brief'@de))");
	}

	/** Deleting a kind leaves its documents without one. */
	public void testDeletedKind() {
		TLObject document = document();
		setKind(document, "Tax document");

		FilingFixture.change(FilingFixture.root(), "scriniariusKindNamed('Tax document').delete()");

		HistoryUtils.updateSessionRevision();
		assertTrue(document.tValid());
		assertNull(document.tValueByName("kind"));
	}

	/** A document shows the icon of its kind, and a plain sheet without a kind or if this has none. */
	public void testIcons() {
		ThemeImage sheet = ThemeImage.icon("css:bi bi-file-earmark");
		TLObject document = document();
		assertEquals(sheet, icon(document));

		setKind(document, "Payslip");
		assertEquals(ThemeImage.icon("css:bi bi-cash-coin"), icon(document));
		assertEquals(ThemeImage.icon("css:bi bi-cash-coin"), icon(FilingFixture.kind("Payslip")));

		FilingFixture.change(FilingFixture.root(), "scriniariusKindNamed('Payslip').set(`scriniarius:Kind#icon`, null)");
		HistoryUtils.updateSessionRevision();
		assertEquals(sheet, icon(document));
		assertEquals(sheet, icon(FilingFixture.kind("Payslip")));
	}

	/** Everybody sees the names in their own language, also in the names of files, and the other one if theirs is missing. */
	public void testLanguages() {
		TLObject document = document();
		setKind(document, "Official notice");
		TLObject german = document();
		FilingFixture.change(FilingFixture.root(), "new(`scriniarius:Kind`)..set(`scriniarius:Kind#name`, 'Bauplan'@de)");
		setKind(german, "Bauplan");
		TLObject english = document();
		FilingFixture.change(FilingFixture.root(), "new(`scriniarius:Kind`)..set(`scriniarius:Kind#name`, 'Site plan'@en)");
		setKind(english, "Site plan");
		FilingFixture.change(_user, "scriniariusFileNamePatternSet('{kind} {title}')");
		try {
			assertEquals("Official notice", kind(document, Locale.ENGLISH));
			assertEquals("Bescheid", kind(document, Locale.GERMAN));
			assertEquals("Official notice Scan", fileName(document, Locale.ENGLISH));
			assertEquals("Bescheid Scan", fileName(document, Locale.GERMAN));
			for (Locale language : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				assertEquals("Bauplan", kind(german, language));
				assertEquals("Bauplan Scan", fileName(german, language));
				assertEquals("Site plan", kind(english, language));
				assertEquals("Site plan Scan", fileName(english, language));
			}
		} finally {
			FilingFixture.change(_user, "scriniariusFileNamePatternSet(null)");
		}
	}

	/** The choice in the form is sorted by the names the user sees. */
	public void testChoice() {
		TLObject document = document();
		for (Locale language : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			List<String> names = TLContextManager.inPersonContext(_user, () -> {
				ThreadContext.getThreadContext().setCurrentLocale(language);
				List<String> result = new ArrayList<>();
				AttributeOperations.allOptions(SimpleEditContext.createContext(document, document.tType().getPart("kind"))).iterator()
					.forEachRemaining(kind -> result.add(MetaLabelProvider.INSTANCE.getLabel(kind)));
				return result;
			});
			assertEquals(14, names.size());
			assertEquals(names.stream().sorted().toList(), names);
			assertEquals(language == Locale.ENGLISH ? "Certificate" : "Anleitung", names.get(0));
		}
	}

	/** The page of the administrators can be loaded. */
	public void testViews() throws Exception {
		for (String view : List.of("scriniarius/kinds", "scriniarius/create-kind", "admin/admin")) {
			assertNotNull(ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + view + ".view.xml"));
		}
	}

	private static ThemeImage icon(TLObject object) {
		return MetaResourceProvider.INSTANCE.getImage(object, Flavor.DEFAULT);
	}

	private TLObject document() {
		return (TLObject) FilingFixture.change(_user, """
			area -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, "Scan")
			  ..set(`scriniarius:Document#file`, binary(name: "scan.txt", data: "Some text", contentType: "text/plain", encoding: "utf-8"))
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)""", FilingFixture.area());
	}

	/** Gives the document a kind, as a user does in the form. */
	private void setKind(TLObject document, String kind) {
		FilingFixture.change(_user, "document -> kind -> $document.set(`scriniarius:Document#kind`, scriniariusKindNamed($kind))",
			document, kind);
		HistoryUtils.updateSessionRevision();
	}

	private void read(TLObject document, Locale language) {
		file(document, language, "scriniariusRead");
	}

	private void assign(TLObject document, Locale language) {
		file(document, language, "scriniariusReadStored");
	}

	private void file(TLObject document, Locale language, String read) {
		ScriptedProvider.install((request, turn) -> {
			if (!request.tools().isEmpty()) {
				return Reply.text("Nobody sent it.");
			}
			return Reply.text(request.messages().toString().contains("Nobody sent it.")
				? "{\"correspondent\": null, \"tags\": [], \"persons\": []}"
				: "{\"readable\": true, \"title\": \"Read\", \"kind\": " + _answer + ", \"numbers\": [], \"text\": \"Some text\"}");
		});
		Object reading = run(_user, language, "document -> " + read + "($document)", document);
		FilingFixture.change(_user, "document -> reading -> scriniariusFile($document, $reading)", document, reading);
		HistoryUtils.updateSessionRevision();
	}

	/** Whether the document is filed with the kind of the given English name, or without any. */
	private void assertRead(TLObject document, String kind) {
		assertEquals("Read", document.tValueByName("readTitle"));
		assertNull(document.tValueByName("filingMessage"));
		assertEquals(kind, document.tValueByName("kind") == null ? null : kind(document, Locale.ENGLISH));
	}

	private String kind(TLObject document, Locale language) {
		return (String) run(_user, language, "document -> label($document.get(`scriniarius:Document#kind`))", document);
	}

	private String fileName(TLObject document, Locale language) {
		return (String) run(_user, language, "document -> scriniariusFileName($document)", document);
	}

	private static Object run(Person account, Locale language, String script, Object... arguments) {
		return TLContextManager.inPersonContext(account, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(language);
			return FilingFixture.runHere(script, arguments);
		});
	}

	/** The request to describe a document. */
	private static ProviderRequest describe() {
		return ScriptedProvider.requests().get(0);
	}

	private static Map<?, ?> properties() {
		return (Map<?, ?>) describe().responseFormat().schema().get("properties");
	}

	/** The names the model may answer. */
	private static List<?> offered() {
		return (List<?>) ((Map<?, ?>) properties().get("kind")).get("enum");
	}

	private static void assertRefused(String reason, Person account, String script) {
		try {
			FilingFixture.change(account, script);
		} catch (RuntimeException ex) {
			StringBuilder messages = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				messages.append(cause.getMessage()).append('\n');
			}
			assertTrue(messages.toString(), reason == null || messages.toString().contains(reason));
			return;
		}
		fail("Refused: " + script);
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestKinds.class);
	}
}
