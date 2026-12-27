/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.webdav.WebDavService;
import de.haumacher.scriniarius.webdav.WebDavService.Node;

/**
 * The areas of the archive: who sees and changes what is in them, that nothing refers from one to
 * another, and what becomes of a document that is moved.
 *
 * <p>
 * Anna and Ben share an area, and each has one of their own. That the tools of the filing, the
 * search and the folders on the server keep to the areas is tested beside the rest of these, see
 * {@link TestFilingTools}, {@link TestFilingContextBounds}, {@link TestSearchScope} and
 * {@link TestInboxFolder}.
 * </p>
 */
public class TestAreas extends BasicTestCase {

	private static final List<String> TYPES = List.of("Dossier", "Document", "Correspondent", "Tag");

	/** What a caller does with a document: {@code scriniariusRead} and {@code scriniariusFile}. */
	private static final String FILE =
		"doc -> scriniariusFile($doc, scriniariusRead($doc))";

	private static final String PATHS =
		"doc -> $doc.get(`scriniarius:Document#dossiers`).map(d -> $d.get(`scriniarius:Dossier#path`))";

	private Person _anna;

	private Person _ben;

	private TLObject _shared;

	private TLObject _annas;

	private TLObject _bens;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("area-test-anna");
		_ben = FilingFixture.account("area-test-ben");
		FilingFixture.clearArchive();
		_shared = FilingFixture.area();
		_annas = FilingFixture.area("Home of Anna", _anna);
		_bens = FilingFixture.area("Work of Ben", _ben);
		for (TLObject area : List.of(_shared, _annas, _bens)) {
			String name = name(area);
			FilingFixture.dossiers(area, List.of("Dossier " + name + " / Below"));
			FilingFixture.correspondents(area, List.of("Correspondent " + name));
			FilingFixture.tags(area, List.of("Tag " + name));
			FilingFixture.documents(area, List.of(Map.of("title", "Document " + name,
				"dossiers", List.of("Dossier " + name), "correspondent", "Correspondent " + name,
				"tags", List.of("Tag " + name))));
		}
	}

	// Access

	/** A query of a user finds nothing of an area the user has no access to, nor the area itself. */
	public void testQueryFindsAccessibleAreasOnly() {
		for (String type : TYPES) {
			String areas = "all(`scriniarius:" + type + "`).map(x -> $x.get(`scriniarius:" + type
				+ "#area`).get(`scriniarius:Area#name`)).toSet().toList().sort()";
			assertEquals(type, List.of("Archiv", "Home of Anna"), eval(_anna, areas));
			assertEquals(type, List.of("Archiv", "Work of Ben"), eval(_ben, areas));
			assertEquals(type, List.of("Archiv", "Home of Anna", "Work of Ben"), eval(FilingFixture.root(), areas));
		}
		assertEquals(List.of(_shared, _annas), eval(_anna, "scriniariusAreas()"));
		assertEquals(List.of(_shared, _annas), eval(_anna, "all(`scriniarius:Area`).sort((a -> label($a)).comparator())"));
	}

	/** An object somebody got hold of shows nothing to a user without access to its area. */
	public void testForeignObjectShowsNothing() {
		for (String type : TYPES) {
			TLObject foreign = one(type, _bens);
			assertRefused(null, () -> eval(_anna, "x -> $x.get(`scriniarius:" + type + "#name`)", foreign));
			assertRefused(null, () -> change(_anna, "x -> $x.set(`scriniarius:" + type + "#name`, 'Taken')", foreign));
			assertRefused(null, () -> change(_anna, "x -> $x.delete()", foreign));
			assertNotNull(eval(_ben, "x -> $x.get(`scriniarius:" + type + "#name`)", foreign));
		}
	}

	/** The members decide at once: with none, the area is open to all, also when the last account is deleted. */
	public void testAreaWithoutMembersIsOpen() {
		assertRefused(null, () -> eval(_ben, "x -> $x.get(`scriniarius:Document#name`)", one("Document", _annas)));
		change(FilingFixture.root(), "area -> $area.set(`scriniarius:Area#members`, [])", _annas);
		assertEquals("Document Home of Anna", eval(_ben, "x -> $x.get(`scriniarius:Document#name`)", one("Document", _annas)));

		Person last = FilingFixture.account("area-test-last");
		TLObject left = FilingFixture.area("Left behind", last);
		assertFalse(((List<?>) eval(_ben, "scriniariusAreas()")).contains(left));
		inTransaction(FilingFixture.root(), last::tDelete);
		assertTrue(((List<?>) eval(_ben, "scriniariusAreas()")).contains(left));
	}

	/** Nobody puts anything into an area without access to it, and what is there stays readable to its members. */
	public void testNothingIsPutIntoAForeignArea() {
		for (String type : TYPES) {
			String create = "area -> new(`scriniarius:" + type + "`)..set(`scriniarius:" + type + "#area`, $area)..set(`scriniarius:"
				+ type + "#name`, 'Slipped in')";
			assertRefused(null, () -> change(_anna, create, _bens));
			assertNotNull(change(_anna, create, _annas));
			assertNotNull(change(_anna, create, _shared));
		}
		TLObject document = one("Document", _annas);
		assertRefused(null, () -> change(_anna, "x -> area -> $x.set(`scriniarius:Document#area`, $area)", document, _bens));
		assertRefused(null, () -> change(_anna, "x -> area -> scriniariusMove($x, $area)", document, _bens));
		assertRefused(null, () -> change(_anna, "x -> area -> scriniariusMove($x, $area)", one("Document", _bens), _annas));
		assertRefused(null, () -> change(_anna,
			"parent -> new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#parent`, $parent)..set(`scriniarius:Dossier#name`, 'x')",
			one("Dossier", _bens)));

		// The engine refuses the scripts above; what writes without one is refused by the model.
		assertRefused("ERROR_NO_ACCESS_TO_AREA", () -> inTransaction(_anna, () -> document.tUpdateByName("area", _bens)));
		assertEquals(_annas, areaOf(document));
	}

	/** Creating, renaming and deleting areas and saying who has access is left to administrators. */
	public void testOnlyAdministratorsChangeAreas() {
		TLObject empty = FilingFixture.area("Empty", _anna);
		assertRefused(null, () -> change(_anna, "new(`scriniarius:Area`)..set(`scriniarius:Area#name`, 'Mine')"));
		for (TLObject area : List.of(_shared, empty)) {
			assertRefused(null, () -> change(_anna, "area -> $area.set(`scriniarius:Area#name`, 'Mine')", area));
			assertRefused(null, () -> change(_anna, "area -> me -> $area.set(`scriniarius:Area#members`, [$me])", area, _anna));
			assertRefused(null, () -> change(_anna, "area -> $area.delete()", area));
		}
		assertRefused(null, () -> change(_anna, "area -> me -> $area.set(`scriniarius:Area#members`, [$me])", _bens, _anna));
		change(FilingFixture.root(), "area -> $area.set(`scriniarius:Area#name`, 'Renamed')", empty);
		change(FilingFixture.root(), "area -> $area.delete()", empty);
		assertEquals(Double.valueOf(3), eval(FilingFixture.root(), "all(`scriniarius:Area`).size()"));
	}

	/** An area with documents or dossiers is not deleted; correspondents and tags go with it. */
	public void testAreaInUseIsKept() {
		assertRefused("(2)", () -> change(FilingFixture.root(), "area -> $area.delete()", _annas));
		TLObject document = one("Document", _annas);
		change(FilingFixture.root(), "area -> $area.get(`scriniarius:Area#dossiers`).delete()", _annas);
		assertRefused("(1)", () -> change(FilingFixture.root(), "area -> $area.delete()", _annas));
		change(FilingFixture.root(), "document -> $document.delete()", document);
		assertEquals(Double.valueOf(3), eval(FilingFixture.root(), "all(`scriniarius:Tag`).size()"));

		change(FilingFixture.root(), "area -> $area.delete()", _annas);

		assertEquals(List.of(2.0, 2.0), eval(FilingFixture.root(),
			"[all(`scriniarius:Tag`).size(), all(`scriniarius:Correspondent`).size()]"));
	}

	/** The name of an area is that of a folder, so it is one and there is only one like it. */
	public void testNameIsAFolderName() {
		for (String name : List.of("..", ".hidden", "~x", "a/b", "a\\b", "C:", "What?", "ends.", "ends ", "CON", "a\nb")) {
			assertRefused("ERROR_NO_FOLDER_NAME", () -> FilingFixture.area(name));
		}
		assertRefused("ERROR_NAME_TAKEN", () -> FilingFixture.area("HOME of anna"));
		assertNotNull(FilingFixture.area("Müller & Söhne (2026) v1.2"));
		change(FilingFixture.root(), "area -> $area.set(`scriniarius:Area#name`, 'HOME of Anna')", _annas);
	}

	// Nothing refers from one area to another

	/** A sub-dossier belongs to the area of the dossier above it, whoever moves or creates it. */
	public void testSubDossierIsInTheAreaOfItsParent() {
		TLObject top = one("Dossier", _shared);
		TLObject below = (TLObject) change(_anna,
			"parent -> new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#name`, 'New')..set(`scriniarius:Dossier#parent`, $parent)", top);
		assertEquals(_shared, areaOf(below));

		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, "d -> to -> $d.set(`scriniarius:Dossier#parent`, $to)",
			below, one("Dossier", _annas)));
		assertRefused("ERROR_AREA_FIXED", () -> change(_anna, "d -> area -> $d.set(`scriniarius:Dossier#area`, $area)", below, _annas));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, """
			parent -> area -> new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#name`, 'New')
			  ..set(`scriniarius:Dossier#parent`, $parent)..set(`scriniarius:Dossier#area`, $area)""", top, _annas));

		change(_anna, "d -> $d.set(`scriniarius:Dossier#parent`, null)", below);
		assertEquals("A dossier that becomes a top one stays in its area.", _shared, areaOf(below));
	}

	/** A document refers to dossiers, a correspondent, tags and an original of its area only. */
	public void testDocumentRefersWithinItsArea() {
		TLObject document = one("Document", _shared);
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, "x -> to -> $x.set(`scriniarius:Document#dossiers`, [$to])",
			document, one("Dossier", _annas)));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, "x -> to -> $x.set(`scriniarius:Document#correspondent`, $to)",
			document, one("Correspondent", _annas)));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, "x -> to -> $x.set(`scriniarius:Document#tags`, [$to])",
			document, one("Tag", _annas)));
		assertRefused("ERROR_OTHER_AREA", () -> change(_anna, "x -> to -> $x.set(`scriniarius:Document#duplicateOf`, $to)",
			document, one("Document", _annas)));
		for (String type : List.of("Correspondent", "Tag")) {
			assertRefused("ERROR_AREA_FIXED", () -> change(_anna, "x -> area -> $x.set(`scriniarius:" + type + "#area`, $area)",
				one(type, _shared), _annas));
		}
	}

	// The filing

	/**
	 * With the same dossier in two areas, a document goes into the one of its area, and the model
	 * learns nothing of the other area, though the user has access to both.
	 */
	public void testFilingKeepsToTheArea() {
		FilingFixture.dossiers(_shared, List.of("Gehalt"));
		FilingFixture.dossiers(_annas, List.of("Gehalt"));
		FilingFixture.mark(_shared, "Gehalt", "4711", null);
		FilingFixture.mark(_annas, "Gehalt", "4711", null);
		TLObject document = upload(_anna, _annas, "Payslip");
		scriptModel("{\"correspondent\": \"Correspondent Archiv\", \"tags\": [\"Tag Archiv\"], \"persons\": []}");

		change(_anna, FILE, document);

		assertEquals("filed", state(document));
		assertEquals(List.of("Gehalt"), eval(_anna, PATHS, document));
		assertEquals(List.of(_annas), eval(_anna,
			"doc -> $doc.get(`scriniarius:Document#dossiers`).map(d -> $d.get(`scriniarius:Dossier#area`))", document));
		assertEquals("The correspondent and the tag of the other area are not taken but created.", List.of(_annas, _annas), eval(_anna,
			"""
			doc -> [$doc.get(`scriniarius:Document#correspondent`).get(`scriniarius:Correspondent#area`),
			  $doc.get(`scriniarius:Document#tags`).firstElement().get(`scriniarius:Tag#area`)]""", document));
		assertEquals("Those of the other area remain.", List.of(2.0, 2.0), eval(_anna, """
			[all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == "Correspondent Archiv").size(),
			 all(`scriniarius:Tag`).filter(c -> $c.get(`scriniarius:Tag#name`) == "Tag Archiv").size()]"""));

		boolean ownNamed = false;
		for (var request : ScriptedProvider.requests()) {
			ownNamed |= request.systemPrompt().contains("Correspondent Home of Anna");
			// The last request repeats the answer of the model, which names the others itself.
			if (!request.tools().isEmpty() || !request.messages().toString().contains("Correspondent Archiv\"")) {
				String sent = request.systemPrompt() + request.messages();
				assertFalse(sent, sent.contains("Archiv") || sent.contains("Work of Ben"));
			}
		}
		assertTrue("The lists of the own area are told.", ownNamed);
	}

	/** The same file is one document in an area, and another one in every other area. */
	public void testSameFileInTwoAreas() {
		TLObject document = upload(_anna, _shared, "Twice");
		assertEquals(document, existing(_anna, _shared, "Twice"));
		assertNull(existing(_anna, _annas, "Twice"));
		TLObject other = upload(_anna, _annas, "Twice");
		assertNotSame(document, other);
		assertEquals(other, existing(_anna, _annas, "Twice"));
	}

	// Moving a document

	/**
	 * A document that is moved leaves behind what belongs to its former area, keeps everything else
	 * and is filed anew with what there is in the other area.
	 */
	public void testMovedDocumentIsFiledAnew() {
		FilingFixture.mark(_annas, "Dossier Home of Anna / Below", "4711", null);
		TLObject document = upload(_anna, _shared, "Moved");
		TLObject original = one("Document", _shared);
		TLObject duplicate = upload(_anna, _shared, "Duplicate");
		change(_anna, """
			doc -> original -> duplicate -> dossier -> correspondent -> tag -> {
			  $doc.set(`scriniarius:Document#dossiers`, [$dossier]);
			  $doc.set(`scriniarius:Document#filedDossiers`, [$dossier]);
			  $doc.set(`scriniarius:Document#correspondent`, $correspondent);
			  $doc.set(`scriniarius:Document#tags`, [$tag]);
			  $doc.set(`scriniarius:Document#duplicateOf`, $original);
			  $doc.set(`scriniarius:Document#notes`, "Stays");
			  $doc.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);
			  $duplicate.set(`scriniarius:Document#duplicateOf`, $doc);
			}""", document, original, duplicate, one("Dossier", _shared), one("Correspondent", _shared), one("Tag", _shared));
		Object reading = Map.of("area", _shared, "description", Map.of("title", "Read for the former area"));

		change(_anna, "x -> area -> scriniariusMove($x, $area)", document, _annas);

		assertEquals(_annas, areaOf(document));
		assertEquals("pending", state(document));
		assertEquals(List.of(List.of(), List.of(), List.of(), "Stays", "area-test-anna"), eval(_anna, """
			doc -> [$doc.get(`scriniarius:Document#dossiers`).toList(), $doc.get(`scriniarius:Document#filedDossiers`).toList(),
			  $doc.get(`scriniarius:Document#tags`).toList(), $doc.get(`scriniarius:Document#notes`),
			  $doc.get(`scriniarius:Document#owner`).get(`tl.accounts:Person#name`)]""", document));
		assertNull(eval(_anna, "doc -> $doc.get(`scriniarius:Document#correspondent`)", document));
		assertNull(eval(_anna, "doc -> $doc.get(`scriniarius:Document#duplicateOf`)", document));
		assertNull(eval(_anna, "doc -> $doc.get(`scriniarius:Document#duplicateOf`)", duplicate));

		change(_anna, "doc -> reading -> scriniariusFile($doc, $reading)", document, reading);
		assertEquals("What was read for the former area is not used.", "pending", state(document));

		scriptModel("{\"tags\": [], \"persons\": []}");
		change(_anna, FILE, document);
		assertEquals("filed", state(document));
		assertEquals(List.of("Dossier Home of Anna / Below"), eval(_anna, PATHS, document));
	}

	/** A document is not moved where its file is already, and the message names the document there. */
	public void testMovingIsRefusedWhereTheFileIs() {
		TLObject document = upload(_anna, _shared, "Twice");
		TLObject there = upload(_anna, _annas, "Twice");
		change(_anna, "doc -> $doc.set(`scriniarius:Document#name`, 'The one there')", there);
		assertRefused("The one there", () -> change(_anna, "x -> area -> scriniariusMove($x, $area)", document, _annas));
		assertRefused("Archiv", () -> change(_anna, "x -> area -> scriniariusMove($x, $area)", document, _shared));
		assertEquals(_shared, areaOf(document));
	}

	// The current area

	/** The chosen area is remembered for the user; without a choice that holds, it is the first by name. */
	public void testCurrentArea() {
		assertEquals(_shared, eval(_anna, "scriniariusArea()"));
		change(_anna, "area -> scriniariusChooseArea($area)", _annas);
		assertEquals(_annas, eval(_anna, "scriniariusArea()"));
		assertEquals("The choice is of one user.", _shared, eval(_ben, "scriniariusArea()"));
		change(_anna, "area -> scriniariusChooseArea($area)", _shared);
		change(_anna, "area -> scriniariusChooseArea($area)", _annas);
		assertEquals("There is one choice for a user.", Double.valueOf(1), eval(FilingFixture.root(),
			"me -> all(`scriniarius:AreaPreference`).filter(p -> $p.get(`scriniarius:AreaPreference#user`) == $me).size()", _anna));
		assertEquals(List.of(), eval(_ben, "all(`scriniarius:AreaPreference`)"));

		assertRefused(null, () -> change(_anna, "area -> scriniariusChooseArea($area)", _bens));

		change(FilingFixture.root(), "area -> ben -> $area.set(`scriniarius:Area#members`, [$ben])", _annas, _ben);
		assertEquals("Not accessible any more.", _shared, eval(_anna, "scriniariusArea()"));

		TLObject gone = FilingFixture.area("Gone");
		change(_anna, "area -> scriniariusChooseArea($area)", gone);
		assertEquals(gone, eval(_anna, "scriniariusArea()"));
		change(FilingFixture.root(), "area -> $area.delete()", gone);
		assertEquals("Deleted.", _shared, eval(_anna, "scriniariusArea()"));

		change(FilingFixture.root(), "area -> ben -> $area.set(`scriniarius:Area#members`, [$ben])", _shared, _ben);
		assertNull("No area at all.", eval(_anna, "scriniariusArea()"));
		assertEquals(List.of(), eval(_anna, "scriniariusAreas()"));
	}

	// The file manager

	/** The top folders are the areas of the user, found by the name or an identifier that never changes. */
	public void testFoldersOfTheAreas() {
		String id = (String) eval(_anna, "area -> objectId($area)", _annas);
		String foreign = (String) eval(_ben, "area -> objectId($area)", _bens);
		as(_anna, dav -> {
			assertEquals(List.of("Archiv", "Home of Anna"), names(dav, dav.root()));
			assertEquals(2, dav.children(dav.folder("Home of Anna")).size());
			assertEquals(List.of("Dossier Home of Anna"), names(dav, dav.folder("Home of Anna/dossiers")));
			assertEquals(List.of("Dossier Home of Anna"), names(dav, dav.folder(id + "/dossiers")));
			assertNull(dav.resolve(List.of("Work of Ben")));
			assertNull(dav.resolve(List.of(foreign)));
			assertNull(dav.resolve(List.of(foreign, "inbox")));
		});
		change(FilingFixture.root(), "area -> $area.set(`scriniarius:Area#name`, 'Renamed')", _annas);
		as(_anna, dav -> {
			assertEquals(List.of("Archiv", "Renamed"), names(dav, dav.root()));
			assertNotNull(dav.resolve(List.of(id, "inbox")));
			assertNull(dav.resolve(List.of("Home of Anna")));
		});
	}

	/**
	 * Who has access to one area only sees its folders at the top. The addresses with the area, which
	 * connected apps and file managers have, stay valid.
	 */
	public void testFoldersOfASingleArea() {
		change(FilingFixture.root(), "area -> person -> $area.set(`scriniarius:Area#members`, [$person])", _shared, _ben);
		String id = (String) eval(_anna, "area -> objectId($area)", _annas);
		TLObject document = upload(_anna, _annas, "Single");
		change(_anna, "doc -> $doc.set(`scriniarius:Document#name`, 'Single')", document);
		as(_anna, dav -> {
			assertEquals(2, dav.children(dav.root()).size());
			assertEquals(List.of("Dossier Home of Anna"), names(dav, dav.folder("dossiers")));
			for (String area : List.of(id, "Home of Anna")) {
				assertEquals(names(dav, dav.root()), names(dav, dav.folder(area)));
				assertEquals(names(dav, dav.folder("dossiers")), names(dav, dav.folder(area + "/dossiers")));
				assertEquals(names(dav, dav.folder("inbox")), names(dav, dav.folder(area + "/inbox")));
			}
			assertNull(dav.resolve(List.of("Archiv")));

			Node file = dav.children(dav.folder("inbox")).get(0);
			dav.move(file, dav.folder("inbox"), dav.folder(id + "/dossiers/Dossier Home of Anna"), file.getName());
			dav.createFolder(dav.folder("dossiers"), "Made at the top");
			assertRefused("among the dossiers", () -> dav.createFolder(dav.root(), "Beside the dossiers"));
		});
		assertEquals(List.of("Dossier Home of Anna"), eval(_anna, PATHS, document));
		assertEquals(List.of(_annas), eval(_anna,
			"all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Made at the top').map(d -> $d.get(`scriniarius:Dossier#area`))"));
		as(_ben, dav -> assertEquals(List.of("Archiv", "Work of Ben"), names(dav, dav.root())));

		// The name of the area is that of one of its folders.
		String name = (String) eval(_anna, "#('Inbox'@en, 'Eingang'@de).localize()");
		change(FilingFixture.root(), "area -> name -> $area.set(`scriniarius:Area#name`, $name)", _annas, name);
		as(_anna, dav -> {
			assertTrue(names(dav, dav.root()).contains(name));
			assertEquals(List.of(), names(dav, dav.folder(name)));
			assertEquals(2, dav.children(dav.folder(id)).size());
		});
	}

	/** Nothing goes to another area in the file manager; the refusal names the command that does it. */
	public void testNothingCrossesAreasInTheFileManager() {
		TLObject document = upload(_anna, _shared, "Crossing");
		change(_anna, "doc -> $doc.set(`scriniarius:Document#name`, 'Crossing')", document);
		as(_anna, dav -> {
			Node inbox = dav.folder("Archiv/inbox");
			Node file = dav.children(inbox).get(0);
			Node dossier = dav.folder("Archiv/dossiers/Dossier Archiv");
			for (String target : List.of("Home of Anna/inbox", "Home of Anna/dossiers/Dossier Home of Anna")) {
				assertRefused("Move to another area", () -> dav.move(file, inbox, dav.folder(target), file.getName()));
			}
			assertRefused("Move to another area", () -> dav.move(dossier, dav.folder("Archiv/dossiers"), dav.folder("Home of Anna/dossiers"), dossier.getName()));
			assertRefused("Move to another area", () -> dav.copy(file, dav.folder("Home of Anna/dossiers/Dossier Home of Anna"), file.getName()));
			dav.move(file, inbox, dossier, file.getName());
			dav.createFolder(dav.folder("Home of Anna/dossiers"), "Made there");
		});
		assertEquals(_shared, areaOf(document));
		assertEquals(List.of("Dossier Archiv"), eval(_anna, PATHS, document));
		assertEquals(List.of(_annas), eval(_anna,
			"all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Made there').map(d -> $d.get(`scriniarius:Dossier#area`))"));
	}

	/**
	 * The other side of a reference is no way around the area: neither the lists of an area, a dossier
	 * or a correspondent take or release what is not accessible or of another area.
	 */
	public void testInverseReferencesKeepToTheArea() {
		TLObject foreign = one("Document", _bens);
		TLObject own = one("Document", _annas);
		TLObject shared = one("Document", _shared);
		tryChange(_anna, "area -> x -> $area.set(`scriniarius:Area#documents`, concat($area.get(`scriniarius:Area#documents`), [$x]).toSet())", _annas, foreign);
		assertEquals(_bens, areaOf(foreign));
		tryChange(_anna, "area -> $area.set(`scriniarius:Area#documents`, [])", _shared);
		assertEquals(_shared, areaOf(shared));
		tryChange(_anna, "dossier -> x -> $dossier.set(`scriniarius:Dossier#documents`, [$x])", one("Dossier", _annas), shared);
		tryChange(_anna, "c -> x -> $c.set(`scriniarius:Correspondent#documents`, [$x])", one("Correspondent", _annas), shared);
		tryChange(_anna, "dossier -> x -> $dossier.set(`scriniarius:Dossier#children`, [$x])", one("Dossier", _annas), one("Dossier", _shared));
		for (TLObject document : List.of(foreign, own, shared)) {
			assertEquals(List.of(), eval(FilingFixture.root(), """
				doc -> concat($doc.get(`scriniarius:Document#dossiers`).map(d -> $d.get(`scriniarius:Dossier#area`)),
				    [$doc.get(`scriniarius:Document#correspondent`)].filter(c -> $c != null).map(c -> $c.get(`scriniarius:Correspondent#area`)))
				  .filter(a -> $a != $doc.get(`scriniarius:Document#area`))""", document));
		}
		assertEquals(List.of(), eval(FilingFixture.root(), """
			all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#parent`) != null
			  && $d.get(`scriniarius:Dossier#parent`).get(`scriniarius:Dossier#area`) != $d.get(`scriniarius:Dossier#area`))"""));
	}

	/** What fails while a document is read for its former area says nothing about it in the new one. */
	public void testFailedReadingOfTheFormerArea() {
		TLObject document = upload(_anna, _shared, "Failing");
		ScriptedProvider.install((request, turn) -> {
			throw new IllegalStateException("No model today.");
		});
		Object reading = eval(_anna, "doc -> scriniariusRead($doc)", document);
		change(_anna, "x -> area -> scriniariusMove($x, $area)", document, _annas);
		scriptModel("{\"tags\": [], \"persons\": []}");
		change(_anna, FILE, document);
		change(_anna, "doc -> reading -> scriniariusFile($doc, $reading)", document, reading);
		assertEquals("unmatched", state(document));
	}

	/** Changes that may be refused; what counts is what they leave. */
	private static void tryChange(Person account, String script, Object... arguments) {
		try {
			change(account, script, arguments);
		} catch (RuntimeException ex) {
			// Refused.
		}
	}

	// Helpers

	/** The model describes every document the same, and decides as given. */
	private static void scriptModel(String assignment) {
		ScriptedProvider.install((request, turn) -> Reply.text(
			!request.tools().isEmpty() || request.messages().toString().contains(assignment) ? assignment
				: "{\"readable\": true, \"title\": \"A payslip\", \"kind\": \"payslip\", \"summary\": \"Pay.\", \"text\": \"Pay 4711\"}"));
	}

	private static TLObject upload(Person user, TLObject area, String content) {
		return (TLObject) change(user, """
			area -> file -> {
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, "Scan");
			  $document.set(`scriniarius:Document#file`, $file);
			  $document.set(`scriniarius:Document#fingerprint`, scriniariusFingerprint($file));
			  $document.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`);
			  $document;
			}""", area, pdf("scan.pdf", content));
	}

	private static Object existing(Person user, TLObject area, String content) {
		return eval(user, """
			area -> file -> scriniariusExisting($area, $file)""", area, pdf("other.pdf", content));
	}

	private static BinaryData pdf(String name, String content) {
		return BinaryDataFactory.createBinaryData(FilingFixture.pdf(content), "application/pdf", name);
	}

	/** The top dossier, or the one object of another type the set-up has created in the area. */
	private static TLObject one(String type, TLObject area) {
		return (TLObject) eval(FilingFixture.root(), "area -> all(`scriniarius:" + type + "`).filter(x -> $x.get(`scriniarius:"
			+ type + "#area`) == $area && $x.get(`scriniarius:" + type + "#name`).stringStartsWith('" + type
			+ " ')).singleElement()", area);
	}

	private static Object areaOf(TLObject object) {
		return object.tValueByName("area");
	}

	private static String name(TLObject area) {
		return (String) area.tValueByName("name");
	}

	private static Object state(TLObject document) {
		return eval(FilingFixture.root(), "doc -> $doc.get(`scriniarius:Document#filingState`).get(`tl.model:TLNamedPart#name`)", document);
	}

	private static Object eval(Person account, String script, Object... arguments) {
		return FilingFixture.eval(account, script, arguments);
	}

	private static Object change(Person account, String script, Object... arguments) {
		return FilingFixture.change(account, script, arguments);
	}

	private static void inTransaction(Person account, Runnable change) {
		TLContextManager.inPersonContext(account, () -> {
			KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
			try (Transaction tx = kb.beginTransaction()) {
				change.run();
				tx.commit();
			}
		});
	}

	private static void as(Person account, Consumer<WebDavService> action) {
		TLContextManager.inPersonContext(account, () -> {
			HistoryUtils.updateSessionRevision();
			action.accept(WebDavService.getInstance());
		});
	}

	private static List<String> names(WebDavService dav, Node folder) {
		return dav.children(folder).stream().map(Node::getName).toList();
	}

	/**
	 * Checks that the change is refused.
	 *
	 * @param reason
	 *        What the refusal says, as text or key of the message; <code>null</code> for the rights
	 *        of the user, whose message is that of the engine.
	 */
	private static void assertRefused(String reason, Runnable change) {
		try {
			change.run();
		} catch (RuntimeException ex) {
			StringBuilder text = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				text.append(cause).append('\n');
				if (cause instanceof TopLogicException failure && failure.getDetails() != null) {
					text.append(failure.getDetails()).append('\n');
				}
				if (cause instanceof I18NFailure failure) {
					text.append(Resources.getInstance("en").getString(failure.getErrorKey())).append('\n');
				}
			}
			if (reason != null) {
				assertContains(reason, text.toString());
			}
			return;
		}
		fail("Not refused.");
	}

	/** The tests on the services of the filing and the file access. */
	public static Test suite() {
		return FilingFixture.suite(TestAreas.class, WebDavService.Module.INSTANCE);
	}

}
