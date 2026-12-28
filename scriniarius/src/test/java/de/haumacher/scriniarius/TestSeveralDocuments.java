/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.io.binary.BinaryDataSource;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

/**
 * What is done with several documents at once: each command handles those it is possible for, and tells
 * for how many others it is not, and why. The effect told before is the one that happens.
 */
public class TestSeveralDocuments extends BasicTestCase {

	private Person _anna;

	private TLObject _area;

	private TLObject _other;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("several-test-anna");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
		_other = FilingFixture.area("Other");
		FilingFixture.dossiers(List.of("House", "House / Power", "Taxes"));
		FilingFixture.tags(List.of("bill", "home", "tax"));
	}

	/** Only what is selected and displayed counts, in the order of the table. */
	public void testChosen() {
		documents("a", "b", "c");
		String chosen = "selection -> displayed -> scriniariusChosen($selection, $displayed).map(d -> label($d))";
		List<?> all = List.of(document("c"), document("b"), document("a"));
		assertEquals(List.of("c", "a"), eval(chosen, Set.of(document("a"), document("c")), all));
		assertEquals(List.of("a"), eval(chosen, Set.of(document("a"), document("c")), all.subList(1, 3)));
		assertEquals(List.of("b"), eval(chosen, document("b"), all));
		assertEquals(List.of(), eval(chosen, null, all));
		assertEquals(List.of(), eval(chosen, document("b"), null));
	}

	/** Documents keep their other dossiers; what the filing has chosen stays then, too. */
	public void testAssign() {
		documents("new", "taxes", "there", "duplicate", "waiting");
		change("d -> t -> $d..set(`scriniarius:Document#dossiers`, [$t])..set(`scriniarius:Document#filedDossiers`, [$t])", document("taxes"), dossier("Taxes"));
		change("d -> t -> $d.set(`scriniarius:Document#dossiers`, [$t])", document("there"), dossier("House"));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#duplicate`)", document("duplicate"));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)", document("waiting"));

		String expected = "3 [1 Decide first whether it is a duplicate., 1 The document is in this dossier already.]";
		String arguments = "($d, $x, [])";
		assertEquals(expected, told("scriniariusAssignEffect" + arguments, all(), dossier("House")));
		assertEquals("Nothing has changed.", "", dossiers("new"));
		assertEquals(expected, done("scriniariusAssignAll" + arguments, all(), dossier("House")));
		assertEquals("House", dossiers("new"));
		assertEquals("House, Taxes", dossiers("taxes"));
		assertEquals("House", dossiers("there"));
		assertEquals("", dossiers("duplicate"));
		assertEquals("House", dossiers("waiting"));
		assertEquals("filed", state("new"));
		assertEquals("pending", state("waiting"));
		assertEquals(0.0, eval("d -> $d.get(`scriniarius:Document#filedDossiers`).size()", document("taxes")));
	}

	/** Those leaving a dossier stay in the ones not named. One that is there already leaves, too. */
	public void testAssignLeaving() {
		documents("one", "both", "none");
		change("d -> x -> $d.set(`scriniarius:Document#dossiers`, $x)", document("one"), List.of(dossier("House"), dossier("Taxes")));
		change("d -> x -> $d.set(`scriniarius:Document#dossiers`, $x)", document("both"),
			List.of(dossier("House"), dossier("House / Power")));

		assertEquals("3 []", done("scriniariusAssignAll($d, $x[0], $x)", all(), List.of(dossier("House / Power"), dossier("House"))));
		assertEquals("House / Power, Taxes", dossiers("one"));
		assertEquals("House / Power", dossiers("both"));
		assertEquals("House / Power", dossiers("none"));
	}

	/** A dossier takes documents of its own area only. */
	public void testOtherArea() {
		documents("here");
		FilingFixture.documents(_other, List.of(Map.of("title", "there")));

		assertEquals("1 [1 The dossier belongs to another area.]", done("scriniariusAssignAll($d, $x, [])", all(), dossier("House")));
		assertEquals("1 [1 A tag belongs to another area.]", done("scriniariusTagAll($d, [$x], [])", all(), tag("home")));
		assertEquals("", dossiers("there"));
	}

	/** The dossiers a document leaves for the inbox are all of them. */
	public void testTakeOut() {
		documents("filed", "inbox");
		change("d -> x -> $d.set(`scriniarius:Document#dossiers`, $x)", document("filed"), List.of(dossier("House"), dossier("Taxes")));

		assertEquals("1 [1 The document is in the inbox already.]", done("scriniariusTakeOutAll($d)", all(), null));
		assertEquals("", dossiers("filed"));
		assertEquals("unmatched", state("filed"));
	}

	/** A tag that only some have is removed there, and all other tags stay. */
	public void testTags() {
		FilingFixture.documents(List.of(
			Map.of("title", "a", "tags", List.of("bill", "tax")),
			Map.of("title", "b", "tags", List.of("bill")),
			Map.of("title", "c", "tags", List.of("home")),
			Map.of("title", "d")));

		assertEquals("3 [1 Nothing changes for the document.]", done("scriniariusTagAll($d, [$x[0]], [$x[1]])", all(),
			List.of(tag("home"), tag("bill"))));
		assertEquals("home, tax", tags("a"));
		assertEquals("home", tags("b"));
		assertEquals("home", tags("c"));
		assertEquals("home", tags("d"));

		assertEquals("1 [3 Nothing changes for the document.]", done("scriniariusTagAll($d, null, [$x])", all(), tag("tax")));
		assertEquals("home", tags("a"));
		try {
			done("scriniariusTagAll($d, [$x], [$x])", all(), tag("tax"));
			fail("A tag cannot be both.");
		} catch (RuntimeException ex) {
			assertContains("added and removed", ex.toString());
		}
	}

	/** An area takes a file once: neither one it has, nor the same twice, also as the original of an office file. */
	public void testMove() {
		documents("free", "known", "twin 1", "twin 2", "empty", "duplicate");
		file("free", "free");
		file("known", "known");
		file("twin 1", "twin");
		file("twin 2", "twin");
		file("duplicate", "duplicate");
		for (String name : List.of("office 1", "office 2")) {
			// The PDF files differ, the originals do not.
			change("""
				area -> name -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, $name)
				  ..set(`scriniarius:Document#original`, binary(name: 'a.txt', data: 'A', contentType: 'text/plain', encoding: 'utf-8'))
				  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)""", _area, name);
			file(name, name);
		}
		change("""
			d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#duplicate`)""", document("duplicate"));
		change("area -> file -> scriniariusAddFile($area, null, 'There', $file, true)", _other, pdf("known"));
		List<?> moved = documentsHere();

		String expected = "5 [1 The area \"Other\" already has this file., 2 Another one of the documents has the same file.]";
		assertEquals(expected, told("scriniariusMoveEffect($d, $x)", moved, _other));
		assertEquals(expected, done("scriniariusMoveAll($d, $x)", moved, _other));
		assertEquals(List.of("known"), documentsHere().stream().map(d -> eval("d -> label($d)", d))
			.filter(name -> !((String) name).matches("twin .|office .")).toList());
		assertEquals("One of each two.", 3, documentsHere().size());
		assertEquals("pending", state("free"));
	}

	/** Read again are those with a file the application reads that do not wait for it anyway. */
	public void testReadAgain() {
		documents("read", "other file", "waiting", "being read");
		TLObject closed = FilingFixture.area("Closed", FilingFixture.account("several-test-member"));
		FilingFixture.documents(closed, List.of(Map.of("title", "secret")));
		for (String name : List.of("read", "waiting", "being read", "secret")) {
			file(name, name);
		}
		change("d -> $d.set(`scriniarius:Document#file`, binary(name: 'a.dwg', data: 'A', contentType: 'image/vnd.dwg', encoding: 'utf-8'))", document("other file"));
		change("a -> b -> { $a.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`); "
			+ "$b.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#reading`); }", document("waiting"), document("being read"));
		for (String name : List.of("read", "other file", "secret")) {
			change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)", document(name));
		}

		String expected = "1 [1 The application cannot read files of this type., 1 You may not change the document., 2 The document is still to be read.]";
		assertEquals(expected, told("scriniariusReadAgainEffect($d)", all(), null));
		assertEquals(expected, done("scriniariusReadAgainAll($d)", all(), null));
		assertEquals("pending", state("read"));
		assertEquals("reading", state("being read"));
		for (String name : List.of("other file", "secret")) {
			assertEquals("filed", state(name));
		}
	}

	/** Deleting leaves nothing but what may not be deleted, and one that is gone already does not matter. */
	public void testDelete() {
		documents("a", "b", "c");
		List<?> three = all();
		change("d -> $d.delete()", document("b"));
		HistoryUtils.updateSessionRevision();

		assertEquals("2 []", told("scriniariusDeleteEffect($d)", three, null));
		assertEquals("2 []", done("scriniariusDeleteAll($d)", three, null));
		assertEquals(List.of(), all());
	}

	/** Documents the user has no access to stay as they are, and the others are handled. */
	public void testWithoutRight() {
		TLObject closed = FilingFixture.area("Closed", FilingFixture.account("several-test-member"));
		documents("open");
		FilingFixture.documents(closed, List.of(Map.of("title", "secret")));
		List<?> both = all();
		assertEquals(2, both.size());

		assertEquals("0 [2 You may not change the document.]", told("scriniariusMoveEffect($d, $x)", both, closed));
		assertEquals("1 [1 You may not change the document.]", done("scriniariusAssignAll($d, $x, [])", both, dossier("House")));
		assertEquals("1 [1 You may not change the document.]", done("scriniariusTagAll($d, [$x], [])", both, tag("home")));
		assertEquals("1 [1 You may not change the document.]", done("scriniariusTakeOutAll($d)", both, null));
		assertEquals("1 [1 You may not change the document.]", done("scriniariusMoveAll($d, $x)", both, _other));
		assertEquals("1 [1 You may not delete the document.]", done("scriniariusDeleteAll($d)", both, null));
		assertEquals(1, all().size());
		assertEquals("filed", state("secret"));
		assertEquals("", tags("secret"));
	}

	/** The files are called as in the file manager, those of the same name are counted. */
	public void testExport() throws Exception {
		documents("Letter", "Bill/1", "empty");
		change("area -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, 'Letter')"
			+ "..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)", _area);
		change("""
			ds -> $ds.foreach(d -> {
			  $d.set(`scriniarius:Document#documentDate`, dateFormat("yyyy-MM-dd").parse("2026-05-04"));
			  if(label($d) != "empty", $d.set(`scriniarius:Document#file`, binary(name: "upload.pdf", data: label($d), contentType: "application/pdf", encoding: "utf-8")));
			})""", all());

		assertEquals("3 [1 The document has no file.]", told("scriniariusExportEffect($d)", all(), null));
		BinaryDataSource archive = (BinaryDataSource) eval("d -> scriniariusExportAll($d)", all());
		assertTrue(archive.getName(), archive.getName().matches("(Documents|Dokumente) \\d{4}-\\d\\d-\\d\\d\\.zip"));
		assertEquals(List.of("2026-05-04 Bill_1.pdf=Bill/1", "2026-05-04 Letter (2).pdf=Letter", "2026-05-04 Letter.pdf=Letter"),
			entries(archive));
	}

	/** What the user is told afterwards. */
	public void testMessage() {
		documents("a", "b", "c");
		change("d -> x -> $d.set(`scriniarius:Document#dossiers`, [$x])", document("a"), dossier("House"));
		String script = "d -> x -> scriniariusDone(#('Handled: 2'@en), scriniariusAssignEffect($d, $x, []))";
		assertEquals("Handled: 2. Not possible for 1: 1 × The document is in this dossier already.", inEnglish(script, all(), dossier("House")));
		assertEquals("Handled: 2", inEnglish(script, List.of(document("b")), dossier("House")));
	}

	private static List<String> entries(BinaryDataSource archive) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		archive.deliverTo(out);
		List<String> entries = new ArrayList<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				entries.add(entry.getName() + "=" + new String(zip.readAllBytes(), StandardCharsets.UTF_8));
			}
		}
		entries.sort(null);
		return entries;
	}

	private void documents(String... names) {
		FilingFixture.documents(List.of(names).stream().map(name -> Map.<String, Object> of("title", name)).toList());
	}

	private void file(String name, String content) {
		change("d -> file -> $d.set(`scriniarius:Document#file`, $file)", document(name), pdf(content));
	}

	private static Object pdf(String content) {
		return BinaryDataFactory.createBinaryData(("%PDF-1.4\n" + content).getBytes(StandardCharsets.UTF_8), "application/pdf", "file.pdf");
	}

	/** All documents of all areas, by name. */
	private static List<?> all() {
		return (List<?>) FilingFixture.eval(FilingFixture.root(), "all(`scriniarius:Document`).toList().sort((d -> label($d)).comparator())");
	}

	private List<?> documentsHere() {
		return (List<?>) FilingFixture.eval(FilingFixture.root(),
			"area -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#area`) == $area).toList().sort((d -> label($d)).comparator())", _area);
	}

	private static Object find(String type, String attribute, String value) {
		Object found = FilingFixture.eval(FilingFixture.root(),
			"value -> all(`scriniarius:" + type + "`).filter(x -> $x.get(`scriniarius:" + type + "#" + attribute + "`) == $value).firstElement()", value);
		assertNotNull(value, found);
		return found;
	}

	private static Object document(String name) {
		return find("Document", "name", name);
	}

	private static Object dossier(String path) {
		return find("Dossier", "path", path);
	}

	private static Object tag(String name) {
		return find("Tag", "name", name);
	}

	private static Object names(String name, String reference, String label) {
		return FilingFixture.eval(FilingFixture.root(), "d -> $d.get(`scriniarius:Document#" + reference + "`).map(x -> $x.get(`scriniarius:"
			+ label + "`)).sort().join(', ')", document(name));
	}

	private static Object dossiers(String name) {
		return names(name, "dossiers", "Dossier#path");
	}

	private static Object tags(String name) {
		return names(name, "tags", "Tag#name");
	}

	private static Object state(String name) {
		return FilingFixture.eval(FilingFixture.root(),
			"d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document(name));
	}

	private Object eval(String script, Object... arguments) {
		return FilingFixture.eval(_anna, script, arguments);
	}

	private Object inEnglish(String script, Object... arguments) {
		return TLContextManager.inPersonContext(_anna, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(Locale.ENGLISH);
			return FilingFixture.evalHere(script, arguments);
		});
	}

	private Object change(String script, Object... arguments) {
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	/** What a function answers, as the number of documents and those skipped by reason, without a change. */
	private String told(String call, Object documents, Object argument) {
		return text(eval("d -> x -> " + call, documents, argument));
	}

	/** As {@link #told(String, Object, Object)}, with the change. */
	private String done(String call, Object documents, Object argument) {
		Object result = FilingFixture.change(_anna, "d -> x -> " + call, documents, argument);
		HistoryUtils.updateSessionRevision();
		return text(result);
	}

	private String text(Object effect) {
		return (String) eval("""
			e -> toString($e["number"]) + " [" + $e["skipped"].map(x -> toString($x["number"]) + " " + $x["reason"].localize("en")).sort().join(", ") + "]\"""", effect);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestSeveralDocuments.class);
	}

}
