/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Files the application cannot read, and the date at the beginning of a file name.
 */
public class TestAnyFile extends BasicTestCase {

	private static final String PDF = "application/pdf";

	private static final String UNKNOWN = "application/octet-stream";

	private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0 };

	private Person _user;

	private TLObject _area;

	/** The date the language model finds, <code>null</code> for none. */
	private volatile String _date;

	/** Whether the language model refuses the document. */
	private volatile boolean _failing;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.stopReading();
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		_user = FilingFixture.account("any-file-user");
		HistoryUtils.updateSessionRevision();
		_area = FilingFixture.area();
		_date = null;
		_failing = false;
		ScriptedProvider.install((request, turn) -> {
			String messages = request.messages().toString();
			if (messages.contains("Answer with OK.")) {
				return Reply.text("OK");
			}
			if (_failing) {
				throw new ProviderException(ProviderException.Kind.INVALID_REQUEST, 400, "This one not");
			}
			return Reply.text(request.tools().isEmpty()
				? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"The text of the Okapi\", \"summary\": \"About an Okapi\""
					+ (_date == null ? "" : ", \"documentDate\": \"" + _date + "\"") + "}"
				: "{\"dossiers\": [], \"tags\": [], \"persons\": []}");
		});
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.stopReading();
		change("`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, null)");
		super.tearDown();
	}

	/** Byte for byte what was sent, at once in its state, whether the reading runs, is halted or is off; nobody is asked. */
	public void testStored() throws Exception {
		FilingFixture.dossiers(List.of("House"));
		for (String reading : List.of("off", "halted", "running")) {
			change("halted -> `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, $halted)", Boolean.valueOf("halted".equals(reading)));
			if (!"off".equals(reading)) {
				FilingFixture.startReading();
			}
			int n = 0;
			for (String name : List.of("passwords.kdbx", "house.dwg", "plans.zip", "page.html", "README", "logins.keychain", "table.csv")) {
				byte[] content = (reading + n++).getBytes(StandardCharsets.UTF_8);
				boolean filed = n % 2 == 0;
				TLObject document = add(filed ? dossier("House") : null, name, BinaryDataFactory.createBinaryDataWithName(content, name));

				assertEquals(name, filed ? "filed" : "unmatched", state(document));
				assertTrue(name, Arrays.equals(content, bytes(file(document))));
				assertNull(get(document, "original"));
				assertNull(get(document, "filingMessage"));
				assertNull(get(document, "textState"));
				assertNull(get(document, "documentDate"));
				assertEquals(name.replaceFirst("\\..*", ""), get(document, "name"));
				assertEquals(name, eval(_user, "d -> scriniariusDownloadName($d)", document));
				assertEquals("A known file.", document, add(null, "copy.x", BinaryDataFactory.createBinaryDataWithName(content, "copy.x")));
			}
		}
		assertNotAsked();
	}

	/** In the file manager, such a file stays in the folder it was put into, under its name. */
	public void testFileManager() throws Exception {
		FilingFixture.dossiers(List.of("House"));
		create(List.of(FilingFixture.AREA, "dossiers", "House"), "2026-12-24_xmastree.dwg", "AC1032");
		create(List.of(FilingFixture.AREA, "inbox"), "logins.keychain", "Secret");

		assertEquals(List.of("2026-12-24 xmastree.dwg"), names(FilingFixture.AREA, "dossiers", "House"));
		assertEquals(List.of("logins.keychain"), names(FilingFixture.AREA, "inbox"));

		// Into the inbox, and into a dossier again.
		move(List.of(FilingFixture.AREA, "dossiers", "House"), List.of(FilingFixture.AREA, "inbox"), "2026-12-24 xmastree.dwg");
		TLObject drawing = named("xmastree");
		assertEquals("unmatched", state(drawing));
		assertEquals(List.of(), List.copyOf((Collection<?>) get(drawing, "dossiers")));
		move(List.of(FilingFixture.AREA, "inbox"), List.of(FilingFixture.AREA, "dossiers", "House"), "2026-12-24 xmastree.dwg");
		assertEquals("filed", state(drawing));
		assertEquals("xmastree; 2026-12-24", titleAndDate(drawing));
		assertNotAsked();
	}

	/** The date a file name begins with, and the title that is left. */
	public void testDateInName() throws Exception {
		Map<String, String> expected = new LinkedHashMap<>();
		expected.put("2026-12-24 xmastree", "xmastree; 2026-12-24");
		expected.put("2026-12-24_xmastree", "xmastree; 2026-12-24");
		expected.put("2026-12-24 - xmastree", "xmastree; 2026-12-24");
		expected.put("2026-12-24, xmastree 2", "xmastree 2; 2026-12-24");
		expected.put(" 2026-12-24.xmastree ", "xmastree; 2026-12-24");
		expected.put("2026-12-24xmastree", "xmastree; 2026-12-24");
		expected.put("2024-02-29 leap day", "leap day; 2024-02-29");
		expected.put("xmastree", "xmastree; none");
		expected.put("2026-12-24", "2026-12-24; none");
		expected.put("2026-12-24_", "2026-12-24_; none");
		expected.put("2026-13-45 x", "2026-13-45 x; none");
		expected.put("2026-02-29 x", "2026-02-29 x; none");
		expected.put("2026-12-245 x", "2026-12-245 x; none");
		expected.put("20261224 x", "20261224 x; none");
		expected.put("Offer valid until 2026-12-24", "Offer valid until 2026-12-24; none");
		int n = 0;
		for (Map.Entry<String, String> entry : expected.entrySet()) {
			String name = entry.getKey() + ".dwg";
			TLObject document = add(null, name, BinaryDataFactory.createBinaryDataWithName(("AC" + n++).getBytes(StandardCharsets.UTF_8), name));
			assertEquals(entry.getKey(), entry.getValue(), titleAndDate(document));
			if (entry.getValue().endsWith("; none") && !entry.getKey().endsWith("_")) {
				assertEquals(name, eval(_user, "d -> scriniariusDownloadName($d)", document));
			}
		}
		assertEquals("2026-12-24 xmastree.dwg", eval(_user, "d -> scriniariusDownloadName($d)",
			eval("all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == 'xmastree').firstElement()")));
	}

	/** The reading wins with the date it finds; without one, the date of the file name or of a person stays. */
	public void testDateOfReading() throws Exception {
		FilingFixture.startReading();
		_date = "2026-11-02";
		TLObject other = addPdf("2026-12-24 Bill.pdf", "One");
		awaitState(other, "unmatched");
		assertEquals("Read by the model; 2026-11-02", titleAndDate(other));

		_date = null;
		TLObject none = addPdf("2026-12-24 Bill.pdf", "Two");
		awaitState(none, "unmatched");
		assertEquals("Read by the model; 2026-12-24", titleAndDate(none));

		_failing = true;
		TLObject failed = addPdf("2026-12-24 Bill.pdf", "Three");
		awaitState(failed, "failed");
		assertEquals("Bill; 2026-12-24", titleAndDate(failed));
		_failing = false;

		// By hand, for one that had a date and one that had none.
		TLObject undated = addPdf("Bill.pdf", "Four");
		awaitState(undated, "unmatched");
		assertEquals("Read by the model; none", titleAndDate(undated));
		for (TLObject document : List.of(other, undated)) {
			change("d -> $d.set(`scriniarius:Document#documentDate`, dateFormat('yyyy-MM-dd').parse('2025-01-31'))", document);
			change("d -> scriniariusReadAgain($d)", document);
			awaitState(document, "unmatched");
			assertEquals("Read by the model; 2025-01-31", titleAndDate(document));
		}
		_date = "2026-11-03";
		change("d -> scriniariusReadAgain($d)", undated);
		awaitState(undated, "unmatched");
		assertEquals("Read by the model; 2026-11-03", titleAndDate(undated));

		// The other area files by what is known, without asking.
		_date = null;
		TLObject area = FilingFixture.area("Other");
		change("d -> area -> scriniariusMove($d, $area)", none, area);
		awaitState(none, "unmatched");
		assertEquals("Read by the model; 2026-12-24", titleAndDate(none));
	}

	/** The PDF file of an office file and of an XRechnung has another name; the date is that of the file added. */
	public void testDateOfOfficeFileAndInvoice() throws Exception {
		Path directory = Files.createTempDirectory("test-any-file");
		OfficeSamples.configure(OfficeSamples.program(directory, FilingFixture.pdf("Converted")).toString(), 60_000);
		try {
			FilingFixture.startReading();
			TLObject letter = add(null, "2026-12-24 Letter.docx",
				OfficeSamples.sent(OfficeSamples.file("docx", "Zebra"), "2026-12-24 Letter.docx"));
			awaitState(letter, "unmatched");
			assertEquals("Read by the model; 2026-12-24", titleAndDate(letter));

			TLObject invoice = add(null, "2026-12-24 Bill.xml",
				InvoiceSamples.sent(InvoiceSamples.text(InvoiceSamples.UBL), "2026-12-24 Bill.xml"));
			assertEquals("Bill; 2026-12-24", titleAndDate(invoice).replace("Read by the model", "Bill")
				.replaceFirst("; (?!2026-12-24).*", "; 2026-12-24"));
			awaitState(invoice, "unmatched");
			assertFalse("The data of the invoice wins.", titleAndDate(invoice).endsWith("2026-12-24"));
			assertFalse(titleAndDate(invoice), titleAndDate(invoice).endsWith("none"));
		} finally {
			OfficeSamples.configureDefault();
			FileUtilities.deleteR(directory.toFile());
		}
	}

	/** Whoever makes such a document pending, it is filed at once and never waits. */
	public void testNeverPending() throws Exception {
		change("`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, true)");
		FilingFixture.dossiers(List.of("House"));
		TLObject inbox = addOther("a.kdbx");
		TLObject filed = add(dossier("House"), "b.kdbx", BinaryDataFactory.createBinaryDataWithName("b".getBytes(StandardCharsets.UTF_8), "b.kdbx"));

		String queue = "d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)";
		for (String script : List.of(queue, "d -> scriniariusReadAgain($d)", "d -> scriniariusPlace($d)", "d -> scriniariusPlaceAll([$d])")) {
			change(script, inbox);
			assertEquals(script, "unmatched", state(inbox));
			change(script, filed);
			assertEquals(script, "filed", state(filed));
			assertEquals(List.of(dossier("House")), List.copyOf((Collection<?>) get(filed, "dossiers")));
		}

		// Created by a script, in any order of the attributes.
		TLObject created = (TLObject) change("""
			area -> dossier -> file -> new(`scriniarius:Document`)
				..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)
				..set(`scriniarius:Document#name`, 'Created')
				..set(`scriniarius:Document#documentDate`, dateFormat('yyyy-MM-dd').parse('2026-12-24'))
				..set(`scriniarius:Document#amount`, 12.5)
				..set(`scriniarius:Document#dossiers`, [$dossier])
				..set(`scriniarius:Document#file`, $file)
				..set(`scriniarius:Document#area`, $area)""", _area, dossier("House"), other("c.kdbx", "c"));
		assertEquals("filed", state(created));
		TLObject loose = (TLObject) change("""
			area -> file -> new(`scriniarius:Document`)
				..set(`scriniarius:Document#area`, $area)
				..set(`scriniarius:Document#name`, 'Loose')
				..set(`scriniarius:Document#file`, $file)
				..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)""", _area, other("d.kdbx", "d"));
		assertEquals("unmatched", state(loose));

		// To another area.
		TLObject area = FilingFixture.area("Other");
		change("d -> area -> scriniariusMove($d, $area)", filed, area);
		assertEquals("unmatched", state(filed));
		assertEquals(area, get(filed, "area"));
		assertEquals(List.of(), List.copyOf((Collection<?>) get(filed, "dossiers")));

		// Deleted and restored, also one that was taken for waiting by a former version.
		change("d -> $d.delete()", inbox);
		change("area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10).filter(x -> $x.get(`scriniarius:DeletedDocument#name`) == 'a')[0])", _area);
		assertEquals("unmatched", state(named("a")));

		assertEquals(0, ((Number) eval("all(`scriniarius:Document`).filter(d -> scriniariusIsQueued($d)).size()")).intValue());
		FilingFixture.startReading();
		change("`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, null)");
		FilingFixture.awaitRead();
		assertNotAsked();
	}

	/** A mark that asks for a correspondent only fits such a document, too, once one is entered. */
	public void testFileAgain() throws Exception {
		FilingFixture.dossiers(List.of("Bank"));
		FilingFixture.correspondents(List.of("Savings Bank"));
		FilingFixture.mark("Bank", null, "Savings Bank");
		TLObject document = addOther("a.kdbx");
		assertEquals("unmatched", state(document));

		change("d -> $d.set(`scriniarius:Document#correspondent`, all(`scriniarius:Correspondent`).singleElement())", document);
		change("d -> scriniariusPlaceAll([$d])", document);
		assertEquals("filed", state(document));
		assertEquals(List.of(dossier("Bank")), List.copyOf((Collection<?>) get(document, "dossiers")));
		assertNotAsked();
	}

	/** By the form and by the file manager: what cannot be read in place of what can, and back. */
	public void testReplace() throws Exception {
		FilingFixture.dossiers(List.of("House"));
		FilingFixture.startReading();
		for (boolean form : new boolean[] { true, false }) {
			String mode = form ? "form" : "file manager";
			TLObject document = addPdf("2026-12-24 Scan.pdf", mode);
			awaitState(document, "unmatched");
			change("d -> h -> { $d.set(`scriniarius:Document#name`, 'Mine'); $d.set(`scriniarius:Document#dossiers`, [$h]); }", document, dossier("House"));
			assertEquals(mode, List.of(document), found("Okapi"));
			int requests = ScriptedProvider.requests().size();

			replace(form, document, other("tree.kdbx", mode + " tree"));
			assertEquals(mode, "filed", state(document));
			assertEquals("Mine; 2026-12-24", titleAndDate(document));
			assertEquals(List.of(dossier("House")), List.copyOf((Collection<?>) get(document, "dossiers")));
			assertNull(get(document, "fullText"));
			assertNull(get(document, "summary"));
			assertNull(get(document, "fileText"));
			assertNull(get(document, "textState"));
			assertEquals(mode, List.of(), found("Okapi"));
			assertOwnFingerprint(document);
			FilingFixture.awaitRead();
			assertEquals("Nobody was asked.", requests, ScriptedProvider.requests().size());

			replace(form, document, BinaryDataFactory.createBinaryData(FilingFixture.pdf(mode + " new"), PDF, "new.pdf"));
			FilingFixture.awaitRead();
			assertTrue("It is read like a new one.", ScriptedProvider.requests().size() > requests);
			assertEquals("filed", state(document));
			assertEquals(List.of(document), found("Okapi"));
			assertOwnFingerprint(document);

			// A readable one in place of a readable one, as before: the text stays, and the fingerprint is the new one.
			replace(form, document, BinaryDataFactory.createBinaryData(FilingFixture.pdf(mode + " third"), PDF, "third.pdf"));
			assertOwnFingerprint(document);
			assertEquals(document, addPdf("known.pdf", mode + " third"));
			change("d -> $d.delete()", document);
		}
	}

	/** The original goes with the office file it is, and a file that was waiting is filed. */
	public void testReplaceOriginal() throws Exception {
		for (boolean form : new boolean[] { true, false }) {
			TLObject document = add(null, "letter.docx", OfficeSamples.sent(OfficeSamples.file("docx", "Zebra" + form), "letter.docx"));
			assertEquals("pending", state(document));
			assertNotNull(get(document, "original"));

			replace(form, document, other("tree.kdbx", "tree" + form));
			assertEquals("unmatched", state(document));
			assertNull(get(document, "original"));
			assertOwnFingerprint(document);
			change("d -> $d.delete()", document);
		}
		assertNotAsked();
	}

	/** Neither the form nor the file manager puts a file into a document that the archive does not take. */
	public void testRefusedReplacement() throws Exception {
		TLObject document = addOther("a.kdbx");
		for (BinaryData file : List.of(other("a.tmp", "x"), other("~$a.docx", "x"), other("a.kdbx", ""))) {
			try {
				change("d -> file -> $d.set(`scriniarius:Document#file`, $file)", document, file);
				fail("Not refused: " + file.getName());
			} catch (RuntimeException ex) {
				// Expected.
			}
			assertTrue(Arrays.equals("a.kdbx".getBytes(StandardCharsets.UTF_8), bytes(file(document))));
		}
	}

	/** What a file is, decide its content and its type together. */
	public void testReadable() throws Exception {
		byte[] pdf = FilingFixture.pdf("Text");
		assertReadable(true, pdf, PDF, "a.pdf");
		assertReadable(true, pdf, UNKNOWN, "a.pdf");
		assertReadable(true, pdf, "application/pdf; charset=binary", "A.PDF");
		assertReadable(true, PNG, "image/png", "a.png");
		assertReadable(true, PNG, "image/jpeg", "a.jpg");
		assertReadable(true, new byte[] { 'I', 'I', '*', 0 }, "image/tiff", "a.tif");
		assertReadable(true, "\0\0\0\30ftypheic".getBytes(StandardCharsets.ISO_8859_1), "image/heic", "a.heic");

		assertReadable(false, "<html/>".getBytes(StandardCharsets.UTF_8), PDF, "a.pdf");
		assertReadable(false, "<svg/>".getBytes(StandardCharsets.UTF_8), "image/png", "a.png");
		assertReadable(false, "<svg/>".getBytes(StandardCharsets.UTF_8), "image/svg+xml", "a.svg");
		assertReadable(false, "AC1032".getBytes(StandardCharsets.UTF_8), "image/vnd.dwg", "a.dwg");
		assertReadable(false, new byte[] { 'I', 'I', '*', 0 }, "image/x-nikon-nef", "a.nef");
		assertReadable(false, pdf, "application/zip", "a.zip");
		assertReadable(false, "a;b".getBytes(StandardCharsets.UTF_8), "text/csv", "a.csv");
		assertReadable(false, new byte[0], PDF, "a.pdf");
	}

	/** Several documents, some of which cannot be read: the same is possible for all of them. */
	public void testSeveralDocuments() throws Exception {
		FilingFixture.dossiers(List.of("House"));
		TLObject other = addOther("a.kdbx");
		TLObject pdf = addPdf("b.pdf", "b");
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", pdf);
		TLObject empty = (TLObject) change("area -> new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)"
			+ "..set(`scriniarius:Document#name`, 'c')..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", _area);
		List<?> all = List.of(other, pdf, empty);

		assertEquals(2, ((Number) eval("d -> scriniariusExportEffect($d)['number']", all)).intValue());
		change("d -> x -> scriniariusAssignAll($d, $x, [])", all, dossier("House"));
		for (Object document : all) {
			assertEquals("filed", state((TLObject) document));
		}

		TLObject area = FilingFixture.area("Other");
		change("d -> x -> scriniariusMoveAll($d, $x)", all, area);
		assertEquals("unmatched", state(other));
		assertEquals("pending", state(pdf));
		assertNotAsked();
	}

	/** Deleted together with one that can be read, moved before, and restored: the file, its title and date stay, and it is still known. */
	public void testDeletedAndRestored() throws Exception {
		FilingFixture.dossiers(List.of("House"));
		TLObject drawing = add(dossier("House"), "2026-12-24 Site plan.dwg", other("2026-12-24 Site plan.dwg", "AC1032"));
		TLObject plain = addOther("README");
		TLObject pdf = addPdf("2026-12-23 Letter.pdf", "b");
		assertEquals("Letter; 2026-12-23", titleAndDate(pdf));
		change("d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", pdf);

		// Two files that differ in nothing but the content have names of their own in the file manager.
		TLObject second = add(null, "README", other("README", "Another one"));
		assertEquals(3, new HashSet<>(names(FilingFixture.AREA, "inbox")).size());
		change("d -> $d.delete()", second);

		change("d -> scriniariusDeleteAll($d)", List.of(drawing, plain, pdf));
		assertEquals(0, ((Number) eval("all(`scriniarius:Document`).size()")).intValue());
		change("area -> scriniariusRestore(scriniariusDeletedDocuments($area, 10).filter(x -> $x.get(`scriniarius:DeletedDocument#name`) == 'Site plan')[0])", _area);

		assertEquals(3, ((Number) eval("all(`scriniarius:Document`).size()")).intValue());
		drawing = named("Site plan");
		assertEquals("Site plan; 2026-12-24", titleAndDate(drawing));
		assertEquals("filed", state(drawing));
		assertEquals("AC1032", new String(bytes(file(drawing)), StandardCharsets.UTF_8));
		assertEquals("unmatched", state(named("README")));
		assertNull(get(named("README"), "textState"));
		assertEquals("Known by its content.", drawing, add(null, "again.dwg", other("again.dwg", "AC1032")));
		assertEquals(List.of("2026-12-24 Site plan.dwg"), names(FilingFixture.AREA, "dossiers", "House"));

		// Renamed after that, the date in front of the name is the new one.
		inFileManager(service -> {
			List<String> house = List.of(FilingFixture.AREA, "dossiers", "House");
			service.move(child(service, house, "2026-12-24 Site plan.dwg"), service.resolve(house), service.resolve(house), "2026-12-31 Garden.dwg");
		});
		assertEquals("Garden; 2026-12-31", titleAndDate(drawing));
		assertNotAsked();
	}

	private void assertReadable(boolean expected, byte[] content, String type, String name) {
		assertEquals(name + " " + type, Boolean.valueOf(expected),
			eval("file -> scriniariusIsReadable($file)", BinaryDataFactory.createBinaryData(content, type, name)));
	}

	private void assertNotAsked() {
		assertEquals("The language model was not asked.", 0, ScriptedProvider.requests().size());
	}

	private void assertOwnFingerprint(TLObject document) {
		assertEquals(Boolean.TRUE, eval(
			"d -> $d.get(`scriniarius:Document#fingerprint`) == scriniariusFingerprint($d.get(`scriniarius:Document#file`))", document));
	}

	private static BinaryData other(String name, String content) {
		return BinaryDataFactory.createBinaryDataWithName(content.getBytes(StandardCharsets.UTF_8), name);
	}

	private TLObject addOther(String name) {
		return add(null, name, other(name, name));
	}

	private TLObject addPdf(String name, String text) {
		return add(null, name, BinaryDataFactory.createBinaryData(FilingFixture.pdf(text), PDF, name));
	}

	private TLObject add(TLObject dossier, String name, BinaryData file) {
		HistoryUtils.updateSessionRevision();
		TLObject result = (TLObject) FilingFixture.change(_user,
			"area -> dossier -> name -> file -> scriniariusAddFile($area, $dossier, $name, $file, true)", _area, dossier, name, file);
		HistoryUtils.updateSessionRevision();
		FilingFixture.pause();
		return result;
	}

	private void create(List<String> folder, String name, String content) {
		inFileManager(service -> service.createFile(service.resolve(folder), name, other(name, content)));
	}

	private void move(List<String> from, List<String> to, String name) {
		inFileManager(service -> service.move(child(service, from, name), service.resolve(from), service.resolve(to), name));
	}

	private void replace(boolean form, TLObject document, BinaryData file) {
		if (form) {
			change("d -> file -> $d.set(`scriniarius:Document#file`, $file)", document, file);
			return;
		}
		List<String> folder = eval("d -> $d.get(`scriniarius:Document#dossiers`).isEmpty()", document) == Boolean.TRUE
			? List.of(FilingFixture.AREA, "inbox") : List.of(FilingFixture.AREA, "dossiers", "House");
		inFileManager(service -> service.writeFile(service.children(service.resolve(folder)).stream()
			.filter(node -> document.equals(node.getModel())).findFirst().orElseThrow(), file));
	}

	private static WebDavService.Node child(WebDavService service, List<String> folder, String name) {
		return service.children(service.resolve(folder)).stream().filter(node -> name.equals(node.getName())).findFirst().orElseThrow();
	}

	private List<String> names(String... folder) {
		HistoryUtils.updateSessionRevision();
		return TLContextManager.inPersonContext(_user, () -> {
			WebDavService service = WebDavService.getInstance();
			return service.children(service.resolve(List.of(folder))).stream().map(WebDavService.Node::getName).toList();
		});
	}

	private void inFileManager(Consumer<WebDavService> action) {
		HistoryUtils.updateSessionRevision();
		TLContextManager.inPersonContext(_user, () -> {
			action.accept(WebDavService.getInstance());
			return null;
		});
		HistoryUtils.updateSessionRevision();
	}

	private static List<?> found(String word) {
		FilingFixture.awaitIndex();
		return (List<?>) eval("word -> scriniariusSearch(scriniariusAreas().firstElement(), $word, 10).toList()", word);
	}

	private static TLObject dossier(String name) {
		return (TLObject) eval("name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement()", name);
	}

	private static TLObject named(String title) {
		return (TLObject) eval("name -> all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#name`) == $name).singleElement()", title);
	}

	private static String titleAndDate(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#name`) + '; ' + if($d.get(`scriniarius:Document#documentDate`) == null, 'none', "
			+ "dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`)))", document);
	}

	private static BinaryData file(TLObject document) {
		return (BinaryData) get(document, "file");
	}

	private static byte[] bytes(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		}
	}

	private static Object get(TLObject document, String attribute) {
		return eval("d -> $d.get(`scriniarius:Document#" + attribute + "`)", document);
	}

	private static String state(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private static void awaitState(TLObject document, String expected) throws InterruptedException {
		BooleanSupplier reached = () -> expected.equals(state(document));
		long end = System.currentTimeMillis() + 20_000;
		while (!reached.getAsBoolean()) {
			assertTrue("The state is " + expected, System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	private static Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private static Object eval(Person user, String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(user, script, arguments);
	}

	private static Object eval(String script, Object... arguments) {
		return eval(FilingFixture.root(), script, arguments);
	}

	/** The services of the filing, and the file access. */
	public static Test suite() {
		return FilingFixture.suite(TestAnyFile.class, WebDavService.Module.INSTANCE);
	}
}
