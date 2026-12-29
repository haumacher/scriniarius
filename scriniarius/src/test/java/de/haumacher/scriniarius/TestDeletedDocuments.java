/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryDataSource;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;

import de.haumacher.scriniarius.invoice.InvoiceSamples;

/**
 * Deleted documents come back as they were.
 */
public class TestDeletedDocuments extends BasicTestCase {

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
		FilingFixture.dossiers(List.of("House", "House / Power", "Taxes"));
		FilingFixture.correspondents(List.of("Example Power Ltd."));
		FilingFixture.tags(List.of("bill", "home"));
		FilingFixture.kinds();
	}

	/** The engine reverts the deletion of a document with everything it has. */
	public void testEngineRevertsDeletion() throws Exception {
		TLObject document = fullDocument();
		Map<String, Object> before = snapshot(document);
		// Computed from the revision that has created the document, which is another one afterwards.
		before.remove("added");
		FilingFixture.awaitIndex();
		assertEquals(1, found());

		change("d -> $d.delete()", document);
		long revision = HistoryUtils.getLastRevision().getCommitNumber();
		FilingFixture.awaitIndex();
		assertEquals(0, found());
		assertEquals(0, documents().size());

		assertEquals(List.of(), change("rev -> revertChanges(changeLog(null, 0, true, $rev, $rev))", Long.valueOf(revision)));
		assertEquals(1, documents().size());
		assertSame(before, snapshot((TLObject) documents().get(0)));
		FilingFixture.awaitIndex();
		assertEquals(1, found());
	}

	/** Deleted by one user, seen by the other one and restored with everything it had. */
	public void testRestore() throws Exception {
		TLObject document = fullDocument();
		Map<String, Object> before = snapshot(document);
		Person anna = FilingFixture.account("anna");
		changeAs(anna, "d -> $d.delete()", document);

		Person ben = FilingFixture.account("ben");
		assertEquals("[[Electricity bill, 2026-05-04, true, true]]", evalAs(ben, """
			area -> scriniariusDeletedDocuments($area, 10).map(x -> [$x.get(`scriniarius:DeletedDocument#name`),
			  dateFormat("yyyy-MM-dd").format($x.get(`scriniarius:DeletedDocument#documentDate`)),
			  $x.get(`scriniarius:DeletedDocument#deletedBy`).stringContains("anna"),
			  $x.get(`scriniarius:DeletedDocument#deletedAt`) != null])""", _area).toString());
		String line = (String) evalAs(ben, "area -> scriniariusDeletedLine(scriniariusDeletedDocuments($area, 10)[0])", _area);
		assertTrue(line, line.matches(".*2026 · gelöscht .*20\\d\\d \\d\\d:\\d\\d · .*anna.*"));
		assertEquals("[null, 1.0, null]", effect(ben, "Electricity bill"));
		Object added = before.get("added");
		before.remove("addedBefore");
		restore(ben, "Electricity bill");
		assertSame(before, snapshot((TLObject) documents().get(0)));
		assertEquals(List.of(), deleted(ben));
		// Added when it was, not now.
		assertEquals(List.of("Electricity bill"), names(eval("area -> day -> scriniariusAddedSince($area, $day)", _area, added)));
		assertEquals(List.of(), names(eval("area -> day -> scriniariusAddedSince($area, $day)", _area, new Date())));

		// Again, since the document has been created by a restoring now.
		change("d -> $d.delete()", documents().get(0));
		restore(ben, "Electricity bill");
		assertSame(before, snapshot((TLObject) documents().get(0)));
	}

	/** Nobody comes across the entries except by the functions, which know the areas of the user. */
	public void testAccess() throws Exception {
		Person anna = FilingFixture.account("anna");
		Person ben = FilingFixture.account("ben");
		TLObject closed = FilingFixture.area("Closed", anna);
		document(closed, "Secret", null);
		document(_area, "Open", null);
		change("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Secret').delete()");
		change("all(`scriniarius:Document`).delete()");

		assertEquals(List.of("Secret"), names(anna, closed));
		assertEquals(List.of(), names(ben, closed));
		assertEquals(List.of("Open"), names(ben, _area));
		for (Person user : List.of(anna, ben)) {
			assertEquals(Integer.valueOf(0), Integer.valueOf(((Number) evalAs(user, "all(`scriniarius:DeletedDocument`).size()")).intValue()));
		}
		// An entry somebody else has got.
		Object entry = evalAs(anna, "area -> scriniariusDeletedDocuments($area, 10)[0]", closed);
		assertTrue(evalAs(ben, "x -> toString(scriniariusRestoreEffect($x)['refusal'])", entry).toString().contains("nicht mehr unter den gel"));
		assertRefused("not among the deleted", ben, "x -> scriniariusRestore($x)", entry);
		changeAs(anna, "x -> scriniariusRestore($x)", entry);
		assertEquals(List.of("Secret"), present());
	}

	/** Several areas at once: the number tells nothing of a foreign one, and the restoring is refused. */
	public void testTogetherWithForeignArea() throws Exception {
		Person anna = FilingFixture.account("anna");
		Person ben = FilingFixture.account("ben");
		TLObject closed = FilingFixture.area("Closed", anna);
		document(closed, "Secret", null);
		document(_area, "Open", null);
		change("all(`scriniarius:Document`).delete()");

		assertEquals("[[Open, null]]", listed(ben));
		assertEquals("[[Open, Mit einem weiteren]]", listed(anna));
		assertRefused("something you may not restore", ben, RESTORE, _area, "Open");
		restore(anna, "Open");
		assertEquals(List.of("Open", "Secret"), present());
	}

	/** What was deleted together comes back together, also with the dossier. */
	public void testTogether() throws Exception {
		TLObject dossier = dossier("Taxes");
		TLObject a = document(_area, "A", dossier);
		document(_area, "B", dossier);
		document(_area, "C", null);
		change("all(`scriniarius:Document`).delete()");
		assertEquals("[[A, Mit 2 weiteren], [B, Mit 2 weiteren], [C, Mit 2 weiteren]]", listed(FilingFixture.root()));
		assertEquals("[null, 3.0, Dokumente, die zusammen zurückkommen: 3]", effect(FilingFixture.root(), "B"));
		restore(FilingFixture.root(), "B");
		assertEquals(List.of("A", "B", "C"), present());

		change("{ all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) != 'C').delete(); "
			+ "all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Taxes').delete(); }");
		restore(FilingFixture.root(), "A");
		assertEquals(List.of("A", "B", "C"), present());
		assertEquals(Set.of("A", "B"), new HashSet<>(names(dossier("Taxes").tValueByName("documents"))));
		assertNotNull(a);
	}

	/** The text of the file comes back as it was: a scan the language model has read is not recognized once more. */
	public void testTextOfFile() throws Exception {
		TLObject read = document(_area, "Read", null);
		TLObject recognized = document(_area, "Recognized", null);
		TLObject waiting = document(_area, "Waiting", null);
		change("""
			read -> recognized -> waiting -> file -> other -> third -> {
			  $read.set(`scriniarius:Document#file`, $file);
			  $recognized.set(`scriniarius:Document#file`, $other);
			  $waiting.set(`scriniarius:Document#file`, $third);
			}""", read, recognized, waiting, InvoiceSamples.pdf(FilingFixture.pdf("Text a"), "a.pdf"), InvoiceSamples.pdf(FilingFixture.pdf("Text b"), "b.pdf"),
			InvoiceSamples.pdf(FilingFixture.pdf("Text c"), "c.pdf"));
		change("""
			read -> recognized -> waiting -> {
			  $read.set(`scriniarius:Document#fullText`, "Read by the model");
			  $read.set(`scriniarius:Document#fileText`, "A stamp");
			  $read.set(`scriniarius:Document#textState`, null);
			  $recognized.set(`scriniarius:Document#recognizedText`, "Quarzkieselgur");
			  $recognized.set(`scriniarius:Document#textState`, null);
			  $waiting.set(`scriniarius:Document#textState`, `scriniarius:TextState#scan`);
			}""", read, recognized, waiting);

		change("all(`scriniarius:Document`).delete()");
		FilingFixture.awaitIndex();
		assertEquals(0, found());
		restore(FilingFixture.root(), "Read");

		String texts = "d -> [$d.get(`scriniarius:Document#fileText`), $d.get(`scriniarius:Document#recognizedText`), "
			+ "$d.get(`scriniarius:Document#textState`).get(`tl.model:TLClassifier#name`)]";
		assertEquals("[A stamp, null, null]", eval(texts, byName("Read")).toString());
		assertEquals("[null, Quarzkieselgur, null]", eval(texts, byName("Recognized")).toString());
		assertEquals("[null, null, scan]", eval(texts, byName("Waiting")).toString());
		FilingFixture.awaitIndex();
		assertEquals(1, found());
	}

	/** What is gone meanwhile stays gone. */
	public void testTargetsGone() throws Exception {
		TLObject document = fullDocument();
		change("d -> $d.delete()", document);
		change("all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) != 'House').delete()");
		change("{ all(`scriniarius:Correspondent`).delete(); all(`scriniarius:Tag`).filter(t -> $t.get(`scriniarius:Tag#name`) == 'home').delete(); "
			+ "all(`scriniarius:Document`).delete(); scriniariusKindNamed('Invoice').delete(); }");

		String effect = effect(FilingFixture.root(), "Electricity bill");
		for (String name : List.of("ohne das zurück, was es nicht mehr gibt", "Power", "Taxes", "Example Power Ltd.", "Rechnung", "home")) {
			assertTrue(effect, effect.contains(name));
		}
		assertFalse(effect, effect.contains("bill,"));
		restore(FilingFixture.root(), "Electricity bill");
		TLObject restored = (TLObject) documents().get(0);
		assertEquals("[]", restored.tValueByName("dossiers").toString());
		assertNull(restored.tValueByName("correspondent"));
		assertNull(restored.tValueByName("kind"));
		assertEquals(1, ((Collection<?>) restored.tValueByName("tags")).size());
		assertEquals("unmatched", state(restored));
		assertEquals(3, ((Collection<?>) restored.tValueByName("numbers")).size());
		assertEquals("[]", values(restored));
	}

	/** A value whose kind does not have it any more is left out, the others come back, whatever their type is now. */
	public void testValueGone() throws Exception {
		TLObject document = fullDocument();
		change("d -> $d.delete()", document);
		change("{ i = scriniariusKindNamed('Invoice'); scriniariusValueNamed($i, 'Invoice total').delete(); "
			+ "scriniariusValueNamed($i, 'Consumption').set(`scriniarius:KindValue#type`, `scriniarius:ValueType#date`); }");

		String effect = effect(FilingFixture.root(), "Electricity bill");
		assertTrue(effect, effect.contains("ohne das zurück, was es nicht mehr gibt: Rechnungssumme"));
		restore(FilingFixture.root(), "Electricity bill");

		TLObject restored = (TLObject) documents().get(0);
		assertEquals("[Verbrauch: 2.314 kWh]", values(restored));
		assertEquals("Rechnung", eval("d -> label($d.get(`scriniarius:Document#kind`))", restored));
		assertEquals(1.0, eval("all(`scriniarius:DocumentValue`).size()"));
	}

	/** The engine reverts the deletion of a value and of a kind together with what the documents had of it. */
	public void testValueRestored() throws Exception {
		TLObject document = fullDocument();
		String before = values(document);
		for (String script : List.of("scriniariusValueNamed(scriniariusKindNamed('Invoice'), 'Invoice total').delete()", "scriniariusKindNamed('Invoice').delete()")) {
			change(script);
			assertFalse(before.equals(values(document)));
			Long revision = Long.valueOf(HistoryUtils.getLastRevision().getCommitNumber());
			assertEquals(List.of(), change("rev -> revertChanges(changeLog(null, 0, true, $rev, $rev))", revision));
			assertEquals(before, values(document));
			assertEquals(2.0, eval("scriniariusKindNamed('Invoice').get(`scriniarius:Kind#values`).size()"));
		}
	}

	private static String values(TLObject document) {
		return (String) eval("d -> '[' + $d.get(`scriniarius:Document#values`).map(v -> label($v.get(`scriniarius:DocumentValue#definition`)) + ': ' "
			+ "+ $v.get(`scriniarius:DocumentValue#value`)).join(', ') + ']'", document);
	}

	/** The file is there again. */
	public void testSameFile() throws Exception {
		TLObject document = fullDocument();
		Object file = document.tValueByName("original");
		// As a document of the scanner, which stores none.
		change("d -> $d.set(`scriniarius:Document#fingerprint`, null)", document);
		change("d -> $d.delete()", document);
		change("area -> file -> scriniariusAddFile($area, null, 'Again', $file, true)", _area, file);
		assertTrue(effect(FilingFixture.root(), "Electricity bill").contains("hat diese Datei wieder, als Dokument „Again“"));
		assertRefused("Again", FilingFixture.root(), RESTORE, _area, "Electricity bill");
		change("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Again').delete()");
		restore(FilingFixture.root(), "Electricity bill");
		assertEquals(1, documents().size());
	}

	/** A change that did more than deleting is not undone here. */
	public void testOtherChanges() throws Exception {
		document(_area, "A", dossier("Taxes"));
		TLObject other = document(_area, "B", null);
		change("b -> { all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'A').delete(); "
			+ "$b.set(`scriniarius:Document#notes`, 'New'); }", other);
		assertRefused("with other changes", FilingFixture.root(), RESTORE, _area, "A");
		assertEquals(List.of("A"), names(FilingFixture.root(), _area));

		// Created in the same step.
		change("a -> { all(`scriniarius:Document`).delete(); new(`scriniarius:Tag`)..set(`scriniarius:Tag#area`, $a)..set(`scriniarius:Tag#name`, 'new'); }", _area);
		assertRefused("with other changes", FilingFixture.root(), RESTORE, _area, "B");
	}

	/** A document that lost a tag, a dossier or its earlier document in the same change gets it back, as far as it still fits. */
	public void testConsequences() throws Exception {
		TLObject stays = document(_area, "Stays", dossier("Taxes"));
		change("d -> $d.set(`scriniarius:Document#tags`, all(`scriniarius:Tag`))", stays);
		TLObject earlier = document(_area, "Earlier", null);
		TLObject duplicate = document(_area, "Duplicate", null);
		change("d -> e -> { $d.set(`scriniarius:Document#duplicateOf`, $e); $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#duplicate`); }", duplicate, earlier);
		change("e -> { $e.delete(); all(`scriniarius:Tag`).filter(t -> $t.get(`scriniarius:Tag#name`) == 'home').delete(); "
			+ "all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Taxes').delete(); }", earlier);
		assertEquals(1, ((Collection<?>) stays.tValueByName("tags")).size());
		assertNull(duplicate.tValueByName("duplicateOf"));

		restore(FilingFixture.root(), "Earlier");
		assertEquals(2, ((Collection<?>) stays.tValueByName("tags")).size());
		assertEquals(1, ((Collection<?>) stays.tValueByName("dossiers")).size());
		assertEquals("filed", state(stays));
		assertEquals("Earlier", ((TLObject) duplicate.tValueByName("duplicateOf")).tValueByName("name"));

		// The duplicate is gone or decided meanwhile.
		change("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Earlier').delete()");
		change("d -> scriniariusNotDuplicate($d)", duplicate);
		restore(FilingFixture.root(), "Earlier");
		assertNull(duplicate.tValueByName("duplicateOf"));
		change("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'Earlier').delete()");
		change("d -> $d.delete()", duplicate);
		restore(FilingFixture.root(), "Earlier");
		assertEquals(List.of("Earlier", "Stays"), present());
	}

	/** What waited waits again, and so does what was being read. */
	public void testQueued() throws Exception {
		for (String state : List.of("pending", "reading")) {
			TLObject document = document(_area, state, dossier("Taxes"));
			change("d -> s -> $d.set(`scriniarius:Document#filingState`, $s)", document, eval("`scriniarius:FilingState#" + state + "`"));
			change("d -> $d.delete()", document);
			restore(FilingFixture.root(), state);
			TLObject restored = byName(state);
			assertEquals("pending", state(restored));
			assertNotNull(restored.tValueByName("queuedAt"));
		}
	}

	/** An area takes its entries along, also when it is deleted together with the documents. */
	public void testAreaDeleted() throws Exception {
		TLObject other = FilingFixture.area("Other");
		document(other, "A", null);
		document(_area, "Kept", null);
		change("all(`scriniarius:Document`).delete()");
		document(other, "B", null);
		change("area -> { all(`scriniarius:Document`).delete(); $area.delete(); }", other);
		assertEquals(List.of("Kept"), names(FilingFixture.root(), _area));
		assertEquals("1", eval("toString(all(`scriniarius:DeletedDocument`).size())"));
		// What was deleted in the other area stays gone.
		assertEquals("[[Kept, null]]", listed(FilingFixture.root()));
		restore(FilingFixture.root(), "Kept");
		assertEquals(List.of("Kept"), present());
	}

	/** Only as many as asked for, the last one first. */
	public void testLimit() throws Exception {
		for (String name : List.of("A", "B", "C")) {
			change("d -> $d.delete()", document(_area, name, null));
		}
		assertEquals(List.of("C", "B", "A"), names(FilingFixture.root(), _area));
		assertEquals("[C, B]", eval("area -> scriniariusDeletedDocuments($area, 2).map(x -> $x.get(`scriniarius:DeletedDocument#name`))", _area).toString());
	}

	/** Two restore the same document at the same moment: one of them does. */
	public void testTwice() throws Exception {
		change("d -> $d.delete()", document(_area, "A", null));
		Object entry = eval("area -> scriniariusDeletedDocuments($area, 2)[0]", _area);
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		boolean failed = false;
		try (Transaction tx = kb.beginTransaction()) {
			FilingFixture.run(FilingFixture.root(), "x -> scriniariusRestore($x)", entry);
			Thread other = new Thread(() -> ThreadContext.inSystemContext(TestDeletedDocuments.class,
				() -> FilingFixture.change(FilingFixture.root(), "x -> scriniariusRestore($x)", entry)));
			other.start();
			other.join();
			tx.commit();
		} catch (RuntimeException ex) {
			failed = true;
		}
		assertTrue("The second one fails.", failed);
		HistoryUtils.updateSessionRevision();
		assertEquals(List.of("A"), present());
		assertRefused("not among the deleted", FilingFixture.root(), "x -> scriniariusRestore($x)", entry);
	}

	/** The numbers in the question before something is deleted that cannot be restored. */
	public void testQuestions() throws Exception {
		TLObject taxes = dossier("Taxes");
		TLObject both = document(_area, "Both", taxes);
		change("d -> $d.set(`scriniarius:Document#dossiers`, all(`scriniarius:Dossier`))", both);
		document(_area, "Only", taxes);
		change("""
			area -> d -> { c = all(`scriniarius:Correspondent`).singleElement();
			  $d.set(`scriniarius:Document#correspondent`, $c);
			  $d.set(`scriniarius:Document#tags`, all(`scriniarius:Tag`).filter(t -> $t.get(`scriniarius:Tag#name`) == 'home'));
			  dossier = all(`scriniarius:Dossier`).firstElement();
			  $dossier.set(`scriniarius:Dossier#marks`, [new(`scriniarius:Mark`, $dossier)..set(`scriniarius:Mark#correspondent`, $c)]);
			}""", _area, both);
		assertEquals("Akte „Taxes“ löschen?\nDokumente, die sie verlassen: 2\nDavon in keiner anderen Akte und dann im Eingang: 1",
			question("`scriniarius:Dossier`", "Taxes"));
		assertEquals("Korrespondent „Example Power Ltd.“ löschen?\nDokumente, die ihn verlieren: 1\nAkten, deren Kennzeichen ihn verlieren: 1",
			question("`scriniarius:Correspondent`", "Example Power Ltd."));
		assertEquals("Schlagwort „home“ löschen?\nDokumente, die es verlieren: 1", question("`scriniarius:Tag`", "home"));
		assertEquals("Schlagwort „bill“ löschen?", question("`scriniarius:Tag`", "bill"));
		change("d -> $d.set(`scriniarius:Document#kind`, scriniariusKindNamed('Invoice'))", both);
		assertEquals("Art „Rechnung“ löschen?\nDokumente, die sie verlieren: 1", eval("scriniariusDeleteQuestion(scriniariusKindNamed('Invoice'))"));
		assertEquals("Art „Beleg“ löschen?", eval("scriniariusDeleteQuestion(scriniariusKindNamed('Receipt'))"));
		change("all(`scriniarius:Document`).delete()");
		assertEquals("Bereich „Archiv“ löschen? Was zu ihm gehört, wird mit gelöscht.\nKorrespondenten: 1\nSchlagwörter: 2\n"
			+ "Gelöschte Dokumente, die sich nicht mehr wiederherstellen lassen: 2", question("`scriniarius:Area`", "Archiv"));
		assertEquals("Scanner „Office“ löschen?\nNutzer, die mit ihm scannen und dann einen anderen brauchen: 1", change("""
			{ s = new(`scan:ScannerProfile`)..set(`scan:ScannerProfile#name`, 'Office')..set(`scan:ScannerProfile#device`, 'x');
			  scanPrefer($s);
			  question = scriniariusDeleteQuestion($s);
			  all(`scan:ScannerPreference`).delete();
			  $s.delete();
			  $question; }"""));
	}

	private static Object question(String type, String name) {
		return eval("name -> scriniariusDeleteQuestion(all(" + type + ").filter(x -> $x.get(" + type.replaceAll("`$", "#name`") + ") == $name).singleElement())", name);
	}

	private static final String RESTORE =
		"area -> name -> scriniariusRestore(scriniariusDeletedDocuments($area, 10).filter(x -> $x.get(`scriniarius:DeletedDocument#name`) == $name)[0])";

	private void restore(Person user, String name) {
		changeAs(user, RESTORE, _area, name);
	}

	private String effect(Person user, String name) {
		return evalAs(user, "area -> name -> { e = scriniariusRestoreEffect(scriniariusDeletedDocuments($area, 10)"
			+ ".filter(x -> $x.get(`scriniarius:DeletedDocument#name`) == $name)[0]); "
			+ "[if($e['refusal'] == null, null, $e['refusal'].localize()), $e['number'], if($e['message'] == null, null, $e['message'].localize())]; }", _area, name).toString();
	}

	private String listed(Person user) {
		return evalAs(user, "area -> scriniariusDeletedDocuments($area, 10).map(x -> [$x.get(`scriniarius:DeletedDocument#name`), "
			+ "$x.get(`scriniarius:DeletedDocument#together`)])", _area).toString();
	}

	private List<?> deleted(Person user) {
		return names(user, _area);
	}

	private static List<?> names(Person user, TLObject area) {
		return names(evalAs(user, "area -> scriniariusDeletedDocuments($area, 10)", area));
	}

	private static List<?> names(Object objects) {
		return ((Collection<?>) objects).stream().map(x -> ((TLObject) x).tValueByName("name")).toList();
	}

	private static List<?> present() {
		return names(eval("all(`scriniarius:Document`).toList()")).stream().sorted().toList();
	}

	private static TLObject byName(String name) {
		return (TLObject) eval("name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).singleElement()", name);
	}

	private static TLObject dossier(String name) {
		return (TLObject) eval("name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement()", name);
	}

	private static String state(TLObject document) {
		return ((TLClassifier) document.tValueByName("filingState")).getName();
	}

	private static TLObject document(TLObject area, String name, TLObject dossier) {
		return (TLObject) change("""
			area -> name -> dossier -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, $name)
			  ..set(`scriniarius:Document#dossiers`, if($dossier == null, [], [$dossier]))
			  ..set(`scriniarius:Document#filingState`, if($dossier == null, `scriniarius:FilingState#unmatched`, `scriniarius:FilingState#filed`))""",
			area, name, dossier);
	}

	private static void assertRefused(String reason, Person user, String script, Object... arguments) {
		try {
			changeAs(user, script, arguments);
		} catch (RuntimeException ex) {
			StringBuilder messages = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				messages.append(cause.getMessage()).append('\n');
			}
			assertTrue(messages.toString(), messages.toString().contains(reason));
			return;
		}
		fail("Refused because of: " + reason);
	}

	/** A document that has everything a document can have. */
	private TLObject fullDocument() throws IOException {
		TLObject first = (TLObject) change("""
			area -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, 'First')
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)""", _area);
		return (TLObject) change("""
			area -> first -> file -> original -> user -> {
			  day = text -> dateFormat("yyyy-MM-dd").parse($text);
			  named = type -> all($type).filter(x -> true).toList();
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, "Electricity bill");
			  $document.set(`scriniarius:Document#file`, $file);
			  $document.set(`scriniarius:Document#original`, $original);
			  $document.set(`scriniarius:Document#fingerprint`, scriniariusFingerprint($original));
			  $document.set(`scriniarius:Document#invoiceData`, '{"sender": "Example Power Ltd."}');
			  $document.set(`scriniarius:Document#documentDate`, $day("2026-05-04"));
			  $document.set(`scriniarius:Document#dueDate`, $day("2026-06-04"));
			  $document.set(`scriniarius:Document#expiryDate`, $day("2099-06-05"));
			  $document.set(`scriniarius:Document#cancellationDate`, $day("2099-06-06"));
			  $document.set(`scriniarius:Document#keepUntil`, $day("2099-06-07"));
			  $document.set(`scriniarius:Document#kind`, scriniariusKindNamed("Invoice"));
			  $document.set(`scriniarius:Document#correspondent`, $named(`scriniarius:Correspondent`).firstElement());
			  $document.set(`scriniarius:Document#recipient`, "Erika Example");
			  $document.set(`scriniarius:Document#tags`, $named(`scriniarius:Tag`));
			  dossiers = $named(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) != "House");
			  $document.set(`scriniarius:Document#dossiers`, $dossiers);
			  $document.set(`scriniarius:Document#filedDossiers`, [$dossiers.firstElement()]);
			  $document.set(`scriniarius:Document#numbers`, ["4711", "0815", "2"].map(n -> new(`scriniarius:DocumentNumber`, $document)
			    ..set(`scriniarius:DocumentNumber#label`, "Meter")..set(`scriniarius:DocumentNumber#number`, $n)));
			  $document.set(`scriniarius:Document#numbersRead`, true);
			  /* An administrator has added this value. It has the name of an attribute of the document. */
			  invoice = scriniariusKindNamed("Invoice");
			  if(scriniariusValueNamed($invoice, "Invoice total") == null, $invoice.add(`scriniarius:Kind#values`, new(`scriniarius:KindValue`, $invoice)
			    ..set(`scriniarius:KindValue#name`, #('Rechnungssumme'@de, 'Invoice total'@en))..set(`scriniarius:KindValue#type`, `scriniarius:ValueType#money`)));
			  $document.set(`scriniarius:Document#values`, [["Invoice total", 312.5, "EUR"], ["Consumption", 2314, "kWh"]].map(v -> new(`scriniarius:DocumentValue`, $document)
			    ..set(`scriniarius:DocumentValue#definition`, scriniariusValueNamed(scriniariusKindNamed("Invoice"), $v[0]))
			    ..set(`scriniarius:DocumentValue#number`, $v[1])..set(`scriniarius:DocumentValue#unit`, $v[2])));
			  $document.set(`scriniarius:Document#amount`, 12.5);
			  $document.set(`scriniarius:Document#currency`, "EUR");
			  $document.set(`scriniarius:Document#invoiceTotal`, 312.5);
			  $document.set(`scriniarius:Document#credit`, true);
			  $document.set(`scriniarius:Document#contractNumber`, "V 4711");
			  $document.set(`scriniarius:Document#regularAmount`, 26);
			  $document.set(`scriniarius:Document#paymentInterval`, `scriniarius:PaymentInterval#monthly`);
			  $document.set(`scriniarius:Document#validFrom`, $day("2026-06-01"));
			  $document.set(`scriniarius:Document#contractEnd`, $day("2099-06-30"));
			  $document.set(`scriniarius:Document#contractLetter`, `scriniarius:LetterState#declined`);
			  $document.set(`scriniarius:Document#advancePayments`, `scriniarius:LetterState#settled`);
			  $document.set(`scriniarius:Document#invoiceNumber`, "RE-0815");
			  $document.set(`scriniarius:Document#paymentMethod`, `scriniarius:PaymentMethod#transfer`);
			  $document.set(`scriniarius:Document#discountPercent`, 2);
			  $document.set(`scriniarius:Document#discountUntil`, $day("2026-06-02"));
			  $document.set(`scriniarius:Document#markedPaid`, true);
			  $document.set(`scriniarius:Document#waived`, 2.5);
			  $document.set(`scriniarius:Document#persons`, scriniariusMembers());
			  $document.set(`scriniarius:Document#duplicateOf`, $first);
			  $document.set(`scriniarius:Document#notDuplicate`, true);
			  $document.set(`scriniarius:Document#paperLocation`, "Shelf");
			  $document.set(`scriniarius:Document#summary`, "What it says");
			  $document.set(`scriniarius:Document#notes`, "My notes");
			  $document.set(`scriniarius:Document#fullText`, "Consumption of the meter Quarzkieselgur");
			  $document.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);
			  $document.set(`scriniarius:Document#filingMessage`, "A hint");
			  $document.set(`scriniarius:Document#queuedAt`, $day("2026-05-05"));
			  $document.set(`scriniarius:Document#owner`, $user);
			  $document;
			}""", _area, first, InvoiceSamples.pdf(InvoiceSamples.pdfWith(3, new byte[] { 1 }), "bill.pdf"),
			InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.UBL), "bill.xml"), FilingFixture.root());
	}

	/** All values of an object by attribute, with its parts and the content of its files. */
	private static Map<String, Object> snapshot(TLObject object) throws IOException {
		Map<String, Object> result = new TreeMap<>();
		for (TLStructuredTypePart part : object.tType().getAllParts()) {
			Object value = object.tValue(part);
			if (value instanceof BinaryDataSource file) {
				try (InputStream in = ((BinaryData) file).getStream()) {
					value = List.of(file.getName(), file.getContentType(), Integer.valueOf(Arrays.hashCode(in.readAllBytes())));
				}
			} else if (value instanceof Collection<?> values) {
				List<Object> texts = new ArrayList<>();
				for (Object element : values) {
					texts.add(List.of("numbers", "values").contains(part.getName()) ? snapshot((TLObject) element).toString() : element.toString());
				}
				if (!(value instanceof List<?>)) {
					texts.sort(null);
				}
				value = texts;
			}
			result.put(part.getName(), value);
		}
		return result;
	}

	private static void assertSame(Map<String, Object> before, Map<String, Object> after) {
		before.forEach((name, value) -> assertEquals(name, value, after.get(name)));
	}

	private int found() {
		return ((Collection<?>) eval("area -> scriniariusSearch($area, 'Quarzkieselgur', 10)", _area)).size();
	}

	private static List<?> documents() {
		return (List<?>) eval("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) != 'First').toList()");
	}

	private static Object evalAs(Person user, String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(user, script, arguments);
	}

	private static Object changeAs(Person user, String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		Object result = FilingFixture.change(user, script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	private static Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestDeletedDocuments.class);
	}

}
