/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.core.execution.model.AgentFile;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;


import de.haumacher.scriniarius.invoice.InvoiceSamples;

/**
 * The tool {@code addDocument}, with which a client of the MCP endpoint adds a file it has uploaded.
 */
public class TestAddDocument extends BasicTestCase {

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty()
			? "{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}"
			: "{\"dossiers\": [], \"tags\": [], \"persons\": []}"));
		_user = FilingFixture.account("add-document-user");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.awaitRead();
		super.tearDown();
	}

	/** With one area, the file alone is enough: the document is in the inbox and is read. */
	public void testAddToInbox() throws Exception {
		String answer = add(Map.of("file", file("letter.pdf", "One")));

		assertTrue(answer, answer.replace(" ", "").contains("\"created\":true"));
		FilingFixture.awaitRead();
		assertEquals(List.of("Read by the model"), documents("$d.get(`scriniarius:Document#name`)"));
		assertEquals(List.of(_user), documents("$d.get(`scriniarius:Document#owner`)"));
		assertEquals(List.of("application/pdf"), documents("binaryContentType($d.get(`scriniarius:Document#file`))"));
	}

	/** A statement of a bank that comes this way is read by its parser. */
	public void testStatement() throws Exception {
		add(Map.of("file", file("statement.pdf", BankSamples.someStatement())));
		BankSamples.assertStatementRead();
	}

	/** In a given dossier the document stays, in the area of that dossier. */
	public void testAddToDossier() throws Exception {
		TLObject other = FilingFixture.area("Other");
		FilingFixture.dossiers(other, List.of("Letters"));

		String answer = add(Map.of("file", file("letter.pdf", "Two"), "dossier", id(dossier("Letters"))));

		assertTrue(answer, answer.replace(" ", "").contains("\"created\":true"));
		FilingFixture.awaitRead();
		assertEquals(List.of("Other: Letters"), documents(
			"$d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`) + \": \""
				+ " + $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).join(\", \")"));
	}

	/** A file the area has creates nothing; the document gets the given dossier. */
	public void testSameFileAgain() throws Exception {
		FilingFixture.dossiers(List.of("Letters"));
		add(Map.of("file", file("letter.pdf", "Three")));
		FilingFixture.awaitRead();
		int requests = ScriptedProvider.requests().size();

		String answer = add(Map.of("file", file("copy.pdf", "Three"), "dossier", id(dossier("Letters"))));

		assertTrue(answer, answer.replace(" ", "").contains("\"created\":false"));
		assertEquals(List.of("Letters"),
			documents("$d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).join(\", \")"));
		assertEquals("It is not read again.", requests, ScriptedProvider.requests().size());
	}

	/** Of several areas none is chosen silently. */
	public void testSeveralAreas() throws Exception {
		TLObject other = FilingFixture.area("Other");
		String file = file("letter.pdf", "Four");

		String refused = add(Map.of("file", file));
		assertTrue(refused, refused.contains("Archiv, Other"));
		assertEquals(List.of(), documents("$d"));

		add(Map.of("file", file, "area", id(other)));
		assertEquals(List.of("Other"), documents("$d.get(`scriniarius:Document#area`).get(`scriniarius:Area#name`)"));
	}

	/** An area and a dossier of another one contradict each other. */
	public void testDossierOfAnotherArea() throws Exception {
		TLObject other = FilingFixture.area("Other");
		FilingFixture.dossiers(List.of("Letters"));

		String answer = add(Map.of("file", file("letter.pdf", "Five"), "area", id(other), "dossier", id(dossier("Letters"))));

		assertTrue(answer, answer.contains("another area") || answer.contains("anderen Bereich"));

		assertEquals(List.of(), documents("$d"));
	}

	/** Nothing gets into an area the account may not access. */
	public void testForeignArea() throws Exception {
		TLObject foreign = FilingFixture.area("Private", FilingFixture.account("add-document-member"));

		String answer = add(Map.of("file", file("letter.pdf", "Six"), "area", id(foreign)));

		assertTrue(answer, answer.contains("the arguments do not fit"));
		assertFalse(answer, answer.contains("Private"));

		assertEquals(List.of(), documents("$d"));
	}

	/** A file the application cannot read is stored without asking the language model. */
	public void testOtherType() throws Exception {
		int requests = ScriptedProvider.requests().size();
		String answer = add(Map.of("file", file("2026-12-24 passwords.kdbx", new byte[] { 3, -39, -94, -102 })));

		assertTrue(answer, answer.replace(" ", "").contains("\"created\":true"));
		assertEquals(List.of("passwords; 2026-12-24; 2026-12-24 passwords.kdbx"), documents("$d.get(`scriniarius:Document#name`) + '; ' "
			+ "+ dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`)) + '; ' + "
			+ "$d.get(`scriniarius:Document#file`).label()"));
		assertEquals(List.of(Boolean.TRUE),
			documents("$d.get(`scriniarius:Document#filingState`) == `scriniarius:FilingState#unmatched`"));
		FilingFixture.awaitRead();
		assertEquals(requests, ScriptedProvider.requests().size());
	}

	/** What a program has left behind is refused. */
	public void testTemporaryFile() throws Exception {
		String answer = add(Map.of("file", file("notes.txt.part", "Seven")));

		assertTrue(answer, answer.contains("temporary file") || answer.contains("temporäre Datei"));
		assertEquals(List.of(), documents("$d"));
	}

	/** An XRechnung becomes a document with a PDF file. */
	public void testElectronicInvoice() throws Exception {
		String answer = add(Map.of("file", file("bill.xml", InvoiceSamples.content(InvoiceSamples.UBL))));

		assertTrue(answer, answer.replace(" ", "").contains("\"created\":true"));
		FilingFixture.awaitRead();
		assertEquals(List.of("application/pdf"), documents("binaryContentType($d.get(`scriniarius:Document#file`))"));
		assertEquals(List.of("application/xml"), documents("binaryContentType($d.get(`scriniarius:Document#original`))"));
	}

	/** What is rolled back is not read, as after the dry run of a change; once committed, it is. */
	public void testNotReadAfterRollback() throws Exception {
		add(Map.of("file", file("letter.pdf", "Eight")));
		FilingFixture.awaitRead();
		int requests = ScriptedProvider.requests().size();
		String queue = "all(`scriniarius:Document`).foreach(d -> $d.set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`))";

		TLContextManager.inPersonContext(_user, () -> {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				FilingFixture.run(_user, queue);
				tx.rollback();
			}
		});
		Thread.sleep(200);
		assertEquals(requests, ScriptedProvider.requests().size());

		FilingFixture.change(_user, queue);
		FilingFixture.awaitRead();
		assertTrue(ScriptedProvider.requests().size() > requests);
	}

	private String add(Map<String, Object> arguments) {
		HistoryUtils.updateSessionRevision();
		String answer = (String) FilingFixture.change(_user, "tool -> arguments -> aiCallTool($tool, $arguments)",
			"scriniarius.addDocument", new HashMap<>(arguments));
		HistoryUtils.updateSessionRevision();
		return answer;
	}

	/** The id of a file the user has uploaded. */
	private String file(String name, String text) {
		return file(name, FilingFixture.pdf(text));
	}

	private String file(String name, byte[] content) {
		return TLContextManager.inPersonContext(_user, () -> {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				AgentFile file = AgentFile.create(_user, name,
					BinaryDataFactory.createBinaryData(content,
						name.endsWith(".pdf") ? "application/pdf" : "text/plain", name),
					new Date(System.currentTimeMillis() + 3_600_000));
				tx.commit();
				return id(file);
			}
		});
	}

	private static String id(TLObject object) {
		return object.tTable().getName() + ":" + IdentifierUtil.toExternalForm(object.tIdLocal());
	}

	private static TLObject dossier(String name) {
		HistoryUtils.updateSessionRevision();
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement()", name);
	}

	private static List<?> documents(String value) {
		HistoryUtils.updateSessionRevision();
		return (List<?>) FilingFixture.eval(FilingFixture.root(),
			"all(`scriniarius:Document`).map(d -> " + value + ").toList()");
	}

	/** The services of the filing, with the reading of the documents. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestAddDocument.class);
	}
}
