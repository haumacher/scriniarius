/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.FilingFixture.account;
import static de.haumacher.scriniarius.bank.parser.ArtificialBank.statement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.ArtificialBank;
import de.haumacher.scriniarius.bank.parser.ArtificialPdf;
import de.haumacher.scriniarius.bank.parser.ParserScripts;
import de.haumacher.scriniarius.filing.ParserService;
import de.haumacher.scriniarius.filing.ReadingService;

/**
 * Parsers the language model writes on request: who asks for one, who releases it, and what is read with it. The model is
 * scripted.
 */
@SuppressWarnings("javadoc")
public class TestWrittenParsers extends BasicTestCase {

	private static final String WAITS = "Waits for release by an administrator. Until then, nothing is booked with it.";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _other;

	/** What the language model was asked for a parser, and what it answers, the last answer again and again. */
	private final List<String> _asked = Collections.synchronizedList(new ArrayList<>());

	private volatile List<String> _answers = List.of();

	/** Whether the language model answers at all. */
	private volatile boolean _silent;

	private volatile CountDownLatch _hold;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		stop();
		HistoryUtils.updateSessionRevision();
		clearArchive();
		kinds();
		change(root(), "`scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, null)");
		_anna = account("parsers-anna");
		_ben = account("parsers-ben");
		_area = area("Home of Anna", _anna);
		_other = area("Home of Ben", _ben);
		ScriptedProvider.install((request, turn) -> {
			String messages = request.messages().toString();
			if (_silent) {
				throw new ProviderException(ProviderException.Kind.INVALID_REQUEST, 400, "Refused: " + messages);
			}
			if (!messages.contains("Write the signature and the script for the new document.")) {
				return Reply.text(messages.contains("Answer with OK.") ? "OK" : request.tools().isEmpty()
					? "{\"title\": \"Read by the model\", \"kind\": \"Statement\", \"numbers\": [], \"text\": \"Some text\"}" : "{\"tags\": [], \"persons\": []}");
			}
			_asked.add(messages);
			CountDownLatch hold = _hold;
			if (hold != null) {
				try {
					hold.await();
				} catch (InterruptedException ex) {
					throw new IllegalStateException(ex);
				}
			}
			return Reply.text(_answers.get(Math.min(_asked.size(), _answers.size()) - 1));
		});
	}

	@Override
	protected void tearDown() throws Exception {
		if (_hold != null) {
			_hold.countDown();
		}
		stop();
		change(root(), "`scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, null)");
		super.tearDown();
	}

	private static void stop() throws InterruptedException {
		stopReading();
		stopParsers();
	}

	private static BinaryData march() {
		return statement("03", "1.100,00 1.270,50", "02.|Beispiel Werke|250,50", "05.|Laden Beispiel|80,00-");
	}

	private static BinaryData april() {
		return statement("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-");
	}

	/** A document that was read by the language model as a statement. */
	private TLObject read(Person person, TLObject area, BinaryData file) throws Exception {
		TLObject document = (TLObject) change(person, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", area, file);
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("none", state(document));
		assertEquals("missing", parserState(document));
		// The service of the texts does not run.
		change(root(), "d -> $d.set(`scriniarius:Document#fileText`, \"Text\")", document);
		return document;
	}

	private static String parserState(TLObject document) {
		return (String) eval(root(), "d -> { s = $d.get(`scriniarius:Document#parserState`); if($s == null, null, $s.get(`tl.model:TLClassifier#name`)); }", document);
	}

	private static void write(Person person, TLObject document) {
		change(person, "d -> scriniariusWriteParser($d)", document);
	}

	private static Map<?, ?> progress(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return map(english(person, "d -> scriniariusParserProgress($d)", document));
	}

	private static String text(Person person, TLObject document) {
		Map<?, ?> progress = progress(person, document);
		return progress == null ? null : (String) progress.get("text");
	}

	private static String refusal(Person person, TLObject document) {
		return (String) english(person, "d -> scriniariusParserRefusal($d)", document);
	}

	private static void awaitWritten(TLObject document) throws Exception {
		startParsers();
		await("The parser is written.", () -> !Boolean.TRUE.equals(progress(root(), document).get("running")));
	}

	/** The parser written for the document. */
	private TLObject written(TLObject document, String... answers) throws Exception {
		_answers = List.of(answers);
		write(_anna, document);
		awaitWritten(document);
		return (TLObject) progress(root(), document).get("parser");
	}

	private static void set(Person person, TLObject parser, String state) {
		change(person, "p -> $p.set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#" + state + "`)", parser);
	}

	private static String failure(Runnable action) {
		try {
			action.run();
		} catch (RuntimeException ex) {
			StringBuilder result = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				result.append(cause instanceof I18NFailure failure ? failure.getErrorKey().plain().getKey() : cause).append('\n');
			}
			return result.toString();
		}
		throw new AssertionError("It is refused.");
	}

	private static void await(String message, BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 30_000;
		while (true) {
			HistoryUtils.updateSessionRevision();
			if (condition.getAsBoolean()) {
				return;
			}
			assertTrue(message, System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	private static int parsers() {
		return count("Parser");
	}

	/** From the question to the bookings, in all areas. */
	public void testRelease() throws Exception {
		TLObject document = read(_anna, _area, march());
		TLObject same = read(_anna, _area, april());
		TLObject others = read(_ben, _other, statement("05", "10,00 5,00", "11.|Example Shop|5,00-"));
		TLObject declined = read(_ben, _other, statement("06", "10,00 7,00", "11.|Example Shop|3,00-"));
		change(_ben, "d -> scriniariusNoParser($d)", declined);
		TLObject foreign = read(_anna, _area, ArtificialBank.otherBank("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-"));

		assertNull(progress(_anna, document));
		assertNull(refusal(_anna, document));
		_answers = List.of(ArtificialBank.answer());
		write(_anna, document);
		assertEquals("The parser is begun as soon as the ones requested before are done. You can leave this page.", text(_anna, document));
		assertEquals("A parser is already being written for the document.", refusal(_anna, document));
		assertTrue(failure(() -> write(_anna, document)).contains("REFUSED_RUNNING"));
		awaitWritten(document);

		// The person who has asked sees what it reads, but not the parser.
		assertEquals(WAITS, text(_anna, document));
		assertNull(progress(_anna, document).get("parser"));
		Map<?, ?> result = map(english(_anna, "d -> scriniariusParserResult($d)", document));
		assertEquals("Nordlicht Testbank", result.get("bank"));
		assertEquals(ArtificialBank.IBAN, result.get("account"));
		assertEquals("[1100.0, 1270.5]", List.of(result.get("opening"), result.get("closing")).toString());
		assertEquals("[2031-03-02 Beispiel Werke 250.5, 2031-03-05 Laden Beispiel -80]", String.valueOf(english(_anna, """
			d -> scriniariusParserResult($d)["lines"].map(l -> dateFormat("yyyy-MM-dd").format($l.get(`scriniarius:UndecidedLine#date`)) + " "
			  + $l.get(`scriniarius:UndecidedLine#counterparty`) + " " + $l.get(`scriniarius:UndecidedLine#amount`))""", document)));

		// It is used for nothing.
		change(_anna, "d -> scriniariusReadAgain($d)", document);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("none", state(document));
		assertEquals(WAITS, text(_anna, document));

		TLObject parser = (TLObject) progress(root(), document).get("parser");
		String requester = (String) eval(root(), "p -> $p.get(`scriniarius:Parser#requestedBy`)", parser);
		assertTrue(requester, requester.contains("parsers-anna"));
		String checks = (String) eval(root(), "p -> $p.get(`scriniarius:Parser#checks`)", parser);
		assertTrue(checks, checks.contains("opening balance + bookings = closing balance"));
		assertNothingOfTheDocument(parser);

		set(root(), parser, "active");
		await("All are read.", () -> List.of(document, same, others).stream().allMatch(d -> state(d).startsWith("noAccount")));
		assertEquals("No account of this area has the IBAN " + ArtificialBank.IBAN + ". The document is booked as soon as one gets it.",
			state(document).substring("noAccount: ".length()));
		assertNull("The item is settled.", parserState(document));
		assertNull(progress(_anna, document));
		assertEquals("declined", parserState(declined));
		assertEquals("missing", parserState(foreign));
		assertEquals("none", state(foreign));

		TLObject dossier = (TLObject) change(_anna, """
			area -> iban -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Giro"), "EUR", true, [], $iban)""",
			_area, ArtificialBank.IBAN);
		assertEquals("booked", state(document));
		assertEquals("booked", state(same));
		assertEquals(3, count("Payment"));
		assertNotNull(dossier);

		// A new one is read by itself, and without the language model. Switched off, it books nothing more and changes nothing.
		String books = books();
		set(root(), parser, "off");
		assertEquals(books, books());
		assertEquals("booked", state(document));
	}

	/** Nothing the archive keeps for all administrators names a value of the document. */
	private static void assertNothingOfTheDocument(TLObject parser) {
		String stored = String.valueOf(eval(root(), """
			p -> [$p.get(`scriniarius:Parser#documentType`), $p.get(`scriniarius:Parser#signature`), $p.get(`scriniarius:Parser#script`), $p.get(`scriniarius:Parser#checks`),
			  $p.get(`scriniarius:Parser#releasedKinds`)]""", parser));
		for (String value : List.of(ArtificialBank.IBAN, "Beispiel Werke", "Laden Beispiel", "Mustermann", "1.270,50", "1270.5", "250,50", "80,00")) {
			assertFalse(value, stored.contains(value));
		}
	}

	/** Those that wait for a language model that does not answer are read, too. */
	public void testReleaseWhileTheModelIsSilent() throws Exception {
		TLObject document = read(_anna, _area, march());
		TLObject parser = written(document, ArtificialBank.answer());
		_silent = true;
		TLObject waiting = (TLObject) change(_ben, "area -> file -> scriniariusAddFile($area, null, \"April\", $file, true)", _other, april());
		await("The problem is known.", () -> eval(root(), "`scriniarius#ROOT`.get(`scriniarius:Archive#readingProblem`)") != null);
		assertTrue(((Boolean) eval(root(), "d -> scriniariusIsQueued($d)", waiting)).booleanValue());
		set(root(), parser, "active");
		await("Both are read.", () -> state(document).startsWith("noAccount") && state(waiting).startsWith("noAccount"));
	}

	public void testCorrectedInTheSecondRound() throws Exception {
		TLObject document = read(_anna, _area, march());
		TLObject parser = written(document, ArtificialBank.answer().replace("Stand am Ende", "Endstand"), ArtificialBank.answer());
		assertNotNull(parser);
		assertEquals(2, _asked.size());
		assertEquals(WAITS, text(_anna, document));
	}

	/** None passes: the item says so and can be tried again. */
	public void testFailures() throws Exception {
		TLObject document = read(_anna, _area, march());
		assertNull(written(document, ArtificialBank.answer().replace("[\"Inhaber\"]", "[\"Laden Beispiel\"]")));
		assertEquals("The language model has written no parser that passes the checks.", text(_anna, document));
		assertEquals(8, _asked.size());
		assertEquals(0, parsers());
		assertEquals(Boolean.TRUE, progress(_anna, document).get("failed"));
		assertNull("It can be tried again.", refusal(_anna, document));

		_silent = true;
		assertNull(written(document, ""));
		assertEquals("The language model did not answer.", text(_anna, document));

		_silent = false;
		_asked.clear();
		assertNull(written(document, ""));
		assertEquals("Not eight times.", 2, _asked.size());
		String unfinished = text(_anna, document);
		assertTrue(unfinished, unfinished.startsWith("The language model ended twice without an answer"));
		assertTrue("The limit is that of the model, not the one of the filing.",
			ScriptedProvider.requests().get(ScriptedProvider.requests().size() - 1).maxOutputTokens() != 32000);

		_asked.clear();
		assertNotNull(written(document, ArtificialBank.answer()));
		assertEquals(WAITS, text(_anna, document));
		assertEquals("A parser is written already and waits for its release by an administrator.", refusal(_anna, document));
	}

	/** A parser for statements of another bank that is taken for one of a bank that is known. */
	public void testFitsStatementsOfAnotherBank() throws Exception {
		TLObject document = read(_anna, _area, march());
		set(root(), written(document, ArtificialBank.answer()), "active");
		await("It is read.", () -> state(document).startsWith("noAccount"));

		_asked.clear();
		TLObject other = read(_ben, _other, ArtificialBank.otherBank("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-"));
		_answers = List.of(ArtificialBank.answer("Artificial:Kontoauszug", """
			pdf
			Artificial Savings | www.nordlicht.example.de | Nordlicht Testbank
			Stand zu Beginn
			Buchungstag""", ArtificialBank.SCRIPT));
		// Only what is printed may be required.
		write(_ben, other);
		awaitWritten(other);
		assertEquals("The language model has written no parser that passes the checks.", text(_ben, other));

		TLObject loose = (TLObject) change(root(), """
			document -> signature -> script -> new(`scriniarius:Parser`)..set(`scriniarius:Parser#documentType`, "Loose:Kontoauszug")..set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#draft`)
			  ..set(`scriniarius:Parser#signature`, $signature)..set(`scriniarius:Parser#script`, $script)..set(`scriniarius:Parser#sample`, $document)""",
			other, "pdf\nAuszug für die Zeit vom\nStand zu Beginn\nBuchungstag", ArtificialBank.SCRIPT);
		assertTrue(failure(() -> set(root(), loose, "active")).contains("ERROR_PARSER_NOT_PASSED"));
	}

	/** Whatever a member uses, the parsers are out of reach. */
	public void testMembers() throws Exception {
		TLObject document = read(_anna, _area, march());
		assertNull("What is not visible has no answer.", refusal(_ben, document));
		assertTrue(failure(() -> write(_ben, document)).contains("ERROR_NO_WRITE_ACCESS"));
		TLObject parser = written(document, ArtificialBank.answer());
		assertNull(progress(_ben, document));
		assertNull(english(_ben, "d -> scriniariusParserResult($d)", document));
		assertNull(english(_ben, "p -> scriniariusParserChecks($p)", parser));
		assertEquals(List.of(), eval(_ben, "scriniariusParsers()"));
		assertTrue(failure(() -> change(_ben, "d -> scriniariusWithdrawParser($d)", document)).contains("ERROR_NO_WRITE_ACCESS"));
		assertNull(english(_anna, "d -> p -> scriniariusParserResult($d, $p)", document, parser));

		assertEquals(List.of(), eval(_anna, "scriniariusParsers()"));
		assertEquals(0, ((Number) eval(_anna, "all(`scriniarius:Parser`).size()")).intValue());
		failure(() -> set(_anna, parser, "active"));
		failure(() -> change(_anna, "p -> $p.delete()", parser));
		failure(() -> change(_anna, """
			new(`scriniarius:Parser`)..set(`scriniarius:Parser#documentType`, "A:B")..set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#active`)
			  ..set(`scriniarius:Parser#signature`, "text")..set(`scriniarius:Parser#script`, "doc -> 1")"""));
		String id = parser.tTable().getName() + ":" + IdentifierUtil.toExternalForm(parser.tIdLocal());
		for (String script : List.of("`" + id + "`.set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#active`)", "`" + id + "`.delete()",
			"all(`scriniarius:Parser`).map(p -> $p.set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#active`))",
			"new(`scriniarius:Parser`)..set(`scriniarius:Parser#documentType`, \"A:B\")..set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#draft`)..set(`scriniarius:Parser#signature`, \"text\")..set(`scriniarius:Parser#script`, \"doc -> 1\")")) {
			tool(_anna, "script-exec.changeData", "script", script);
		}
		String query = tool(_anna, "model-query.query", "expression", "all(`scriniarius:Parser`).map(p -> $p.get(`scriniarius:Parser#script`))");
		assertFalse(query, query.contains("bankRoleTable"));
		assertEquals(1, parsers());
		assertEquals("draft", eval(root(), "p -> $p.get(`scriniarius:Parser#state`).get(`tl.model:TLClassifier#name`)", parser));

		// An assistant may ask for one, as the member may.
		TLObject second = read(_anna, _area, april());
		tool(_anna, "script-exec.changeData", "script", "scriniariusWriteParser(all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#parserRequest`) == null).singleElement())");
		assertNotNull(progress(_anna, second));
	}

	private static String tool(Person person, String tool, String argument, String script) {
		String answer;
		try {
			answer = String.valueOf(FilingFixture.run(person, "tool -> arguments -> aiCallTool($tool, $arguments)", tool, new HashMap<>(Map.of(argument, script))));
		} catch (RuntimeException ex) {
			answer = ex.toString();
		}
		HistoryUtils.updateSessionRevision();
		return answer;
	}

	/** An administrator has access to all areas. What belongs to a document goes with it. */
	public void testAdministration() throws Exception {
		TLObject document = read(_anna, _area, march());
		TLObject parser = written(document, ArtificialBank.answer());
		assertEquals(15, ((List<?>) eval(root(), "scriniariusParsers()")).size());
		assertEquals(14, ((Number) eval(root(), "scriniariusParsers().filter(p -> scriniariusIsShippedParser($p)).size()")).intValue());
		String shipped = "scriniariusShippedParser(scriniariusParsers().filter(p -> $p.get(`scriniarius:Parser#documentType`) == \"ING:Kontoauszug\").firstElement())";
		assertTrue(String.valueOf(eval(root(), shipped + ".get(`scriniarius:Parser#script`)")).contains("\"bank\": \"ING\""));
		assertTrue(String.valueOf(eval(root(), shipped + ".get(`scriniarius:Parser#signature`)")).startsWith("pdf"));
		assertNull("A written one is shown itself.", eval(root(), "p -> scriniariusShippedParser($p)", parser));
		assertNull("Only administrators see it.", eval(_anna, "p -> scriniariusShippedParser($p)", eval(root(), shipped)));
		assertNotNull(english(root(), "d -> p -> scriniariusParserResult($d, $p)", document, parser));

		assertTrue(failure(() -> change(root(), "p -> $p.set(`scriniarius:Parser#script`, \"doc -> 1\")", parser)).contains("ERROR_PARSER_FIXED"));
		assertTrue(failure(() -> change(root(), """
			new(`scriniarius:Parser`)..set(`scriniarius:Parser#documentType`, "ING:Kontoauszug")..set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#draft`)
			  ..set(`scriniarius:Parser#signature`, "text")..set(`scriniarius:Parser#script`, "doc -> 1")""")).contains("ERROR_PARSER_EXISTS"));

		// Written again with a remark: the new draft replaces the former one.
		_asked.clear();
		change(root(), "d -> scriniariusWriteParser($d, \"Take the payee, too.\")", document);
		awaitWritten(document);
		assertTrue(_asked.get(0).contains("Take the payee, too."));
		assertFalse(parser.tValid());
		assertEquals(1, parsers());
		TLObject second = (TLObject) progress(root(), document).get("parser");
		set(root(), second, "active");
		await("It is read.", () -> state(document).startsWith("noAccount"));

		// Also while one is in use: it stays in use until the better one is released.
		_asked.clear();
		assertEquals("A parser reads the document already.", refusal(_anna, document));
		change(root(), "d -> scriniariusWriteParser($d, \"Once more.\")", document);
		assertNull("The document is no open item.", parserState(document));
		awaitWritten(document);
		TLObject third = (TLObject) progress(root(), document).get("parser");
		assertTrue(second.tValid());
		set(root(), third, "active");
		assertEquals("off", eval(root(), "p -> $p.get(`scriniarius:Parser#state`).get(`tl.model:TLClassifier#name`)", second));
		awaitRead();
		await("The request goes.", () -> progress(root(), document) == null);

		change(root(), "d -> $d.delete()", document);
		assertTrue(third.tValid());
		assertNull(eval(root(), "p -> $p.get(`scriniarius:Parser#sample`)", third));
		// It was checked when it was released first.
		set(root(), third, "off");
		set(root(), third, "active");
		change(root(), "p -> $p.delete()", second);
		assertEquals(1, parsers());
	}

	/**
	 * An administrator can replace a parser of the application. What is booked and assigned stays when the documents are read with the
	 * other one, and the one of the application is back once the released one is switched off.
	 */
	public void testInsteadOfShipped() throws Exception {
		TLObject giro = (TLObject) change(_anna, """
			area -> iban -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Giro"), "EUR", true, [], $iban)""",
			_area, IBAN);
		assertNotNull(giro);
		TLObject house = (TLObject) change(_anna, """
			area -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "House"), "EUR", true, [], null)""", _area);
		TLObject document = (TLObject) change(_anna, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", _area,
			BankSamples.statement("01.01.", "31.01.", "100.00", line("03.01.", "Example Shop", "Shoes", "-800.00")));
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
		change(root(), "d -> $d.set(`scriniarius:Document#fileText`, \"Text\")", document);
		assertEquals("booked", state(document));
		assertEquals("ING:Kontoauszug", reader(document));
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Example Shop"), house);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		TLObject wrong = (TLObject) change(_anna, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", _area,
			BankSamples.pdf("2233445566", "01.02.", "28.02.", "100.00", "95.00", line("03.02.", "Example Shop", "Hat", "-6.00")));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertTrue(state(wrong), state(wrong).startsWith("failed"));
		assertEquals("ING:Kontoauszug", reader(wrong));
		String books = books();

		assertEquals("A parser reads the document already.", refusal(_anna, document));
		assertTrue(failure(() -> write(_anna, document)).contains("REFUSED_READ"));
		assertNull(refusal(root(), document));
		_answers = List.of(ArtificialBank.answer("Extra-Konto:Auszug", "pdf\nExtra-Konto\nAlter Saldo\nNeuer Saldo", ParserScripts.INSTANCE.script("ING:Kontoauszug")));
		write(root(), document);
		assertNull("The document is no open item.", parserState(document));
		awaitWritten(document);
		TLObject parser = (TLObject) progress(root(), document).get("parser");
		assertNotNull(text(root(), document), parser);
		assertEquals("A draft is used for nothing.", "ING:Kontoauszug", reader(document));
		Map<?, ?> alternative = map(eval(root(), "p -> scriniariusShippedAlternative($p)", parser));
		assertEquals(Map.of("documentType", "ING:Kontoauszug", "passed", Boolean.TRUE), alternative);
		assertNull("Only administrators see it.", eval(_anna, "p -> scriniariusShippedAlternative($p)", parser));

		set(root(), parser, "active");
		await("It is read with the released one, and with it what is not booked.",
			() -> "Extra-Konto:Auszug".equals(reader(document)) && "Extra-Konto:Auszug".equals(reader(wrong)));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("booked", state(document));
		assertEquals(books, books());
		assertNull(progress(root(), document));

		set(root(), parser, "off");
		change(_anna, "d -> scriniariusReadAgain($d)", document);
		await("It is read with the one of the application.", () -> "ING:Kontoauszug".equals(reader(document)));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(books, books());
	}

	/** The parser that has read the document. */
	private static String reader(TLObject document) {
		return (String) eval(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:BankDocument#documentType`)", document);
	}

	/** A request that waits is dropped once a parser reads the document, but not the one for a better parser. */
	public void testRequestForReadDocument() throws Exception {
		TLObject first = read(_anna, _area, march());
		TLObject second = read(_anna, _area, april());
		TLObject parser = written(first, ArtificialBank.answer());
		stopParsers();
		write(_anna, second);
		set(root(), parser, "active");
		await("Both are read.", () -> state(first).startsWith("noAccount") && state(second).startsWith("noAccount"));
		awaitRead();
		assertNull("Nobody needs it any more.", progress(root(), second));

		assertEquals("The parser is written anew at the document it was written for.", "A parser reads the document already.", refusal(root(), second));
		change(root(), "d -> scriniariusWriteParser($d, \"Better.\")", first);
		change(_anna, "d -> scriniariusReadAgain($d)", first);
		awaitRead();
		assertEquals(Boolean.TRUE, progress(root(), first).get("running"));
	}

	/** An administrator who discards a draft leaves an item that says so. */
	public void testDiscarded() throws Exception {
		TLObject document = read(_anna, _area, march());
		TLObject parser = written(document, ArtificialBank.answer());
		change(root(), "p -> $p.delete()", parser);
		assertEquals("The parser that was written is not used: an administrator has switched it off or deleted it.", text(_anna, document));
		assertNull(refusal(_anna, document));
		assertEquals(1, ((Number) eval(_anna, "a -> scriniariusOpenItemCount($a)", _area)).intValue());
		change(_anna, "d -> scriniariusNoParser($d)", document);
		assertNull(progress(_anna, document));
	}

	/** Money coming in was not shown when the parser was released, and nothing proves the sign. */
	public void testKindNotReleased() throws Exception {
		TLObject document = read(_anna, _area, ArtificialBank.export("05.03.2031;Example Shop;Shoes;-20,00", "06.03.2031;Example Housing;Rent;-30,00"));
		TLObject parser = written(document, ArtificialBank.answer("Nordlicht:Umsatzliste", ArtificialBank.EXPORT_SIGNATURE, ArtificialBank.EXPORT_SCRIPT));
		assertNotNull(text(_anna, document) + _asked, parser);
		set(root(), parser, "active");
		await("It is read.", () -> state(document).startsWith("noAccount"));

		TLObject income = (TLObject) change(_anna, "area -> file -> scriniariusAddFile($area, null, \"April\", $file, true)", _area,
			ArtificialBank.export("07.04.2031;Example Works;Pay;500,00"));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("failed: An administrator has not released documents of this kind for the parser yet.", state(income));
		assertEquals(Boolean.FALSE, eval(_anna, "d -> scriniariusCanReleaseKind($d)", income));
		assertEquals(Boolean.TRUE, eval(root(), "d -> scriniariusCanReleaseKind($d)", income));
		assertTrue(failure(() -> change(_anna, "d -> scriniariusReleaseKind($d)", income)).contains("ERROR_PARSER_ADMINISTRATORS"));
		change(root(), "d -> scriniariusReleaseKind($d)", income);
		await("It is read again.", () -> state(income).startsWith("noAccount"));
	}

	/** What was booked and assigned stays, also if the document is read again while its parser is switched off, and after it is back. */
	public void testReadAgainWithoutParser() throws Exception {
		TLObject document = read(_anna, _area, march());
		TLObject parser = written(document, ArtificialBank.answer());
		set(root(), parser, "active");
		await("It is read.", () -> state(document).startsWith("noAccount"));
		change(_anna, """
			area -> iban -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Giro"), "EUR", true, [], $iban)""",
			_area, ArtificialBank.IBAN);
		TLObject house = (TLObject) change(_anna, """
			area -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "House"), "EUR", true, [], null)""", _area);
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Laden Beispiel"), house);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		String books = books();
		Object title = eval(root(), "d -> label($d)", document);

		set(root(), parser, "off");
		change(_anna, "d -> scriniariusReadAgain($d)", document);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("Only the title is by the language model now.", books, books().replace("Read by the model", (String) title));

		set(root(), parser, "active");
		change(_anna, "d -> scriniariusReadAgain($d)", document);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(books, books());
		assertEquals("booked", state(document));
	}

	/** What was cut off by a stop is begun anew. */
	public void testRestart() throws Exception {
		TLObject document = read(_anna, _area, march());
		_answers = List.of(ArtificialBank.answer());
		_hold = new CountDownLatch(1);
		write(_anna, document);
		startParsers();
		await("It is being written.", () -> _asked.size() == 1);
		assertEquals("The language model is writing a parser: attempt 1 of at most 8. This can take several minutes. You can leave this page.",
			text(_anna, document));
		Thread stopping = new Thread(() -> {
			try {
				stopParsers();
			} catch (InterruptedException ex) {
				// The test fails.
			}
		});
		stopping.start();
		Thread.sleep(200);
		CountDownLatch hold = _hold;
		_hold = null;
		hold.countDown();
		stopping.join();
		HistoryUtils.updateSessionRevision();
		assertEquals("The answer of the cut off request is dropped.", 0, parsers());
		assertEquals(Boolean.TRUE, progress(_anna, document).get("running"));

		awaitWritten(document);
		assertEquals(WAITS, text(_anna, document));
	}

	/** The document goes while its parser is being written, or needs none any more. */
	public void testNotWantedAnyMore() throws Exception {
		TLObject deleted = read(_anna, _area, march());
		TLObject declined = read(_anna, _area, april());
		_answers = List.of(ArtificialBank.answer());
		_hold = new CountDownLatch(1);
		write(_anna, deleted);
		startParsers();
		await("It is being written.", () -> _asked.size() == 1);
		write(_anna, declined);
		change(_anna, "d -> $d.delete()", deleted);
		change(_anna, "d -> scriniariusNoParser($d)", declined);
		assertNull(progress(_anna, declined));
		CountDownLatch hold = _hold;
		_hold = null;
		hold.countDown();
		stopParsers();
		startParsers();
		Thread.sleep(300);
		HistoryUtils.updateSessionRevision();
		assertEquals(0, parsers());
		assertEquals(1, _asked.size());
	}

	/** Reasons not to begin, and a scan. */
	public void testRefusals() throws Exception {
		TLObject picture = document(_area, BinaryDataFactory.createBinaryData(new byte[] { 1, 2 }, "image/png", "x.png"));
		assertEquals("A parser reads PDF files with text and tables in the format CSV only.", refusal(_anna, picture));
		TLObject scan = document(_area, BinaryDataFactory.createBinaryData(new ArtificialPdf().toPdf(), "application/pdf", "scan.pdf"));
		change(root(), "d -> $d..set(`scriniarius:Document#textState`, null)..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#unmatched`)", scan);
		assertEquals("The document is a scan. A parser needs a file as the bank provides it, with a text of its own.", refusal(_anna, scan));
		assertTrue(failure(() -> write(_anna, scan)).contains("REFUSED_SCAN"));
	}

	/** A deleted document comes back with what it was waiting for. */
	public void testRestore() throws Exception {
		TLObject document = read(_anna, _area, march());
		TLObject parser = written(document, ArtificialBank.answer());
		assertNotNull(parser);
		change(_anna, "d -> $d.delete()", document);
		change(_anna, "a -> scriniariusRestore(scriniariusDeletedDocuments($a, 10).firstElement())", _area);
		TLObject restored = (TLObject) eval(_anna, "all(`scriniarius:Document`).singleElement()");
		assertNotNull(progress(_anna, restored));
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestWrittenParsers.class, ReadingService.Module.INSTANCE, ParserService.Module.INSTANCE, AgentExecutionStore.Module.INSTANCE,
			ResourcesModule.Module.INSTANCE);
	}

}
