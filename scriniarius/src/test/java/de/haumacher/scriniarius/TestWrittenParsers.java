/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.FilingFixture.account;
import static de.haumacher.scriniarius.bank.parser.ArtificialBank.statement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.agent.AgentApplicationService;
import com.top_logic.ai.core.agent.AgentPolicyService;
import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.message.ToolCall;
import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.ai.tool.api.ToolSchema;
import com.top_logic.basic.ExceptionUtil;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.tools.CollectingLogListener;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.ArtificialBank;
import de.haumacher.scriniarius.bank.parser.ArtificialCamt;
import de.haumacher.scriniarius.bank.parser.ArtificialPdf;
import de.haumacher.scriniarius.bank.parser.OtherBanks;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserScripts;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.filing.ParserService;
import de.haumacher.scriniarius.filing.ReadingService;
import de.haumacher.scriniarius.webdav.WebDavService;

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

	/** The questions what the documents are, and the answer: what each document is taken for, by a word in it. A statement without one. */
	private final List<String> _sorted = Collections.synchronizedList(new ArrayList<>());

	private static final Map<String, String> KINDS = Map.of("Umsatzliste", "AccountExport", "Sammelmitteilung", "Distribution", "Ertragsabrechnung", "Distribution", "Kaufabrechnung", "Purchase",
		"Bestandsübersicht", "DepotStatement", "Einladung", "None", "Kosteninformation", "CostReport");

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
			if (messages.contains("What is document 1?") || messages.contains("What is each of the documents?")) {
				_sorted.add(messages);
				return Reply.text(kindsOf(messages));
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

	private static String kindsOf(String messages) {
		String[] documents = messages.split("# Document ");
		List<String> result = new ArrayList<>();
		for (int n = 1; n < documents.length; n++) {
			String text = documents[n];
			result.add(n + ": " + (text.contains("Verkauf") ? "Sale" : KINDS.entrySet().stream().filter(kind -> text.contains(kind.getKey())).map(Map.Entry::getValue).findFirst().orElse("AccountStatement")));
		}
		return String.join("\n", result);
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
		return read(person, area, file, true);
	}

	private TLObject read(Person person, TLObject area, BinaryData file, boolean isNew) throws Exception {
		TLObject document = (TLObject) change(person, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", area, file);
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
		if (isNew) {
			assertEquals("none", state(document));
			assertEquals("missing", parserState(document));
		}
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
				result.append(cause instanceof I18NFailure failure && !failure.getErrorKey().isLiteral() ? failure.getErrorKey().plain().getKey() : cause).append('\n');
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

	private static String stripped(Object value) {
		return String.valueOf(value).replaceAll("\\.0+(?=[,\\] ]|$)", "");
	}

	private TLObject giro(String iban) {
		return (TLObject) change(_anna, """
			area -> iban -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Giro"), "EUR", true, [], $iban)""", _area, iban);
	}

	private TLObject portfolio() {
		return (TLObject) change(_anna, """
			area -> number -> {
			  dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Portfolio");
			  scriniariusSetPortfolio($dossier, $number);
			  $dossier;
			}""", _area, ArtificialBank.PORTFOLIO);
	}

	/** The payments: the day and what is posted where, with the units. */
	private static String payments() {
		return ((List<?>) eval(root(), """
			all(`scriniarius:Payment`).map(p -> dateFormat("yyyy-MM-dd").format($p.get(`scriniarius:Payment#date`)) + ": " + $p.get(`scriniarius:Payment#postings`)
			  .map(x -> $x.get(`scriniarius:Posting#account`).container().get(`scriniarius:Dossier#name`) + " " + numberFormat("0.00").format($x.get(`scriniarius:Posting#amount`))
			    + if($x.get(`scriniarius:Posting#quantity`) == null, "", " (" + numberFormat("0.##").format($x.get(`scriniarius:Posting#quantity`)) + ")")).sort().join(", ")).toList()"""))
			.stream().map(row -> String.valueOf(row).replaceAll("(\\d),(\\d)", "$1.$2")).sorted().collect(Collectors.joining("\n"));
	}

	/** What each round has told the person, as they see it at the document. */
	private static List<?> rounds(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return (List<?>) english(person, """
			d -> { r = $d.get(`scriniarius:Document#parserRequest`); if($r == null, [], $r.get(`scriniarius:ParserRequest#rounds`)
			  .map(x -> $x.get(`scriniarius:ParserRound#number`) + ": " + $x.get(`scriniarius:ParserRound#reason`)).toList()); }""", document);
	}

	/** The other documents the draft was tried with. */
	private static String trials(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return stripped(english(person, """
			d -> $d.get(`scriniarius:Document#parserRequest`).get(`scriniarius:ParserRequest#trials`)
			  .map(x -> $x.get(`scriniarius:ParserTrial#document`).get(`scriniarius:Document#file`).label() + ": " + $x.get(`scriniarius:ParserTrial#reason`)).toList()""", document));
	}

	/** All from one correspondent. */
	private static void from(TLObject area, String name, TLObject... documents) {
		change(root(), """
			area -> name -> documents -> {
			  sender = new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $name);
			  $documents.map(d -> $d.set(`scriniarius:Document#correspondent`, $sender)).size();
			}""", area, name, List.of(documents));
	}

	private static final String[] TAXED = { "Bruttobetrag|20,00 EUR", "Kapitalertragsteuer|5,00 EUR", "Solidaritätszuschlag|0,27 EUR", "Auszahlungsbetrag|14,73 EUR" };

	private static final String[] CHURCH_TAXED = { "Bruttobetrag|20,00 EUR", "Kapitalertragsteuer|4,89 EUR", "Solidaritätszuschlag|0,26 EUR", "Kirchensteuer|0,44 EUR",
		"Auszahlungsbetrag|14,41 EUR" };

	private static String incomeAnswer(String script) {
		return ArtificialBank.answer("Nordlicht:Ausschuettung", ArtificialBank.INCOME_SIGNATURE, script);
	}

	private static final String GROSS = "What the document has to say for being booked is missing: Gross amount.";

	/** A purchase with charges and what the fund pays out are booked on both sides, with a parser that only says what is printed. */
	public void testSettlements() throws Exception {
		giro(ArtificialBank.IBAN);
		portfolio();
		TLObject purchase = read(_anna, _area, ArtificialBank.purchase("01", "30", "10,00", "Kurswert|300,00 EUR", "Provision|4,90 EUR", "Handelsentgelt|1,10 EUR", "Zu Ihren Lasten|306,00 EUR"));
		TLObject further = read(_anna, _area, ArtificialBank.purchase("02", "10", "12,50", "Kurswert|125,00 EUR", "Provision|4,90 EUR", "Zu Ihren Lasten|129,90 EUR"));
		TLObject parser = written(purchase, ArtificialBank.answer("Nordlicht:Kauf", ArtificialBank.PURCHASE_SIGNATURE, ArtificialBank.PURCHASE_SCRIPT));
		assertNotNull(text(root(), purchase) + rounds(root(), purchase), parser);
		assertEquals(1, _sorted.size());
		assertEquals("[XX000TEST010, Artificial Fund, 30, 10, 300, -306]", stripped(english(_anna, """
			d -> { s = scriniariusParserResult($d)["settlements"].singleElement(); [$s.get(`scriniarius:Settlement#isin`), $s.get(`scriniarius:Settlement#name`),
			  $s.get(`scriniarius:Settlement#quantity`), $s.get(`scriniarius:Settlement#price`), $s.get(`scriniarius:Settlement#gross`), $s.get(`scriniarius:Settlement#net`)]; }""", purchase)));
		assertEquals("Nothing is stored for the page.", 0, count("Settlement"));
		set(root(), parser, "active");
		await("Both are booked.", () -> "booked".equals(state(purchase)) && "booked".equals(state(further)));

		_asked.clear();
		TLObject march = read(_anna, _area, ArtificialBank.income("03", "0,50", TAXED));
		TLObject june = read(_anna, _area, ArtificialBank.income("06", "0,50", CHURCH_TAXED));
		TLObject income = written(march, incomeAnswer(ArtificialBank.INCOME_SCRIPT));
		assertNotNull(text(root(), march) + rounds(root(), march), income);
		set(root(), income, "active");
		await("The one that was released is booked, and the other one has a tax that was not.", () -> "booked".equals(state(march)) && state(june).startsWith("failed"));
		assertEquals(unknown("'Kirchensteuer'"), state(june));
		change(root(), "d -> scriniariusReleaseKind($d)", june);
		await("It is known now.", () -> "booked".equals(state(june)));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		String security = """
			2031-01-07: Artificial Fund 300.00 (30), Gebühren 1.10, Gebühren 4.90
			2031-02-07: Artificial Fund 125.00 (10), Gebühren 4.90
			2031-03-17: Erträge -20.00, Steuern 0.27, Steuern 5.00
			2031-06-17: Erträge -20.00, Steuern 0.26, Steuern 0.44, Steuern 4.89""";
		assertEquals("The side of the security. The money is stated by the account.", security, payments());

		// The other side comes with the statement of the account, on the days and with the amounts the forms have named.
		TLObject statement = add(_anna, _area, xml(camt("053", "1000.00", line("07.01.", "Nordlicht Testbank", "Kauf", "-306.00"), line("07.02.", "Nordlicht Testbank", "Kauf", "-129.90"),
			line("17.03.", "Nordlicht Testbank", "Ertrag", "14.73"), line("17.06.", "Nordlicht Testbank", "Ertrag", "14.41")).withAccount(ArtificialCamt.iban(ArtificialBank.IBAN))));
		assertEquals("booked", state(statement));
		assertEquals("""
			2031-01-07: Artificial Fund 300.00 (30), Gebühren 1.10, Gebühren 4.90, Giro -306.00
			2031-02-07: Artificial Fund 125.00 (10), Gebühren 4.90, Giro -129.90
			2031-03-17: Erträge -20.00, Giro 14.73, Steuern 0.27, Steuern 5.00
			2031-06-17: Erträge -20.00, Giro 14.41, Steuern 0.26, Steuern 0.44, Steuern 4.89""", payments());
	}

	/** Several settlements in one document: what buys further units is no payment, what is paid is one. */
	public void testSeveralSettlements() throws Exception {
		TLObject portfolio = portfolio();
		change(root(), "d -> $d.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#number`, '0200471100')", portfolio);
		TLObject both = read(_anna, _area, OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID));
		TLObject parser = written(both, ArtificialBank.answer(OtherBanks.BLOCKS.documentType(), OtherBanks.BLOCKS.signature(), OtherBanks.BLOCKS.script()));
		assertNotNull(text(root(), both) + rounds(root(), both), parser);
		assertEquals(2.0, english(_anna, "d -> scriniariusParserResult($d)[\"settlements\"].size()", both));
		set(root(), parser, "active");
		await("It is booked.", () -> "booked".equals(state(both)));
		assertEquals("""
			2031-11-27: Erträge -12.00, Steuern 0.16, Steuern 3.00
			2031-11-27: Erträge -32.00, Muster Welt Fonds 32.00 (0.2)""", payments());
		assertEquals("Nothing is waited for: the income has paid the units.", "[0.2, 32]", stripped(eval(_anna, """
			scriniariusHoldings(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == "Portfolio").singleElement(), false)
			  .filter(h -> $h["quantity"] > 0).map(h -> [$h["quantity"], $h["value"]]).toList()[0]""")));
	}

	/** A released parser that reads one settlement books nothing of a document with another one, and says why. */
	public void testSettlementLeftOut() throws Exception {
		TLObject portfolio = portfolio();
		change(root(), "d -> $d.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#number`, '0200471100')", portfolio);
		TLObject one = read(_anna, _area, OtherBanks.blocks(OtherBanks.PAID));
		String script = OtherBanks.BLOCKS.script().replaceFirst("parts: .*\n", "").replace("$part.", "$last.") + "\nlast: $doc.bankParts(\"ERTRAG DES FONDS\").lastElement()";
		TLObject parser = written(one, ArtificialBank.answer("Fondshaus:Einzeln", OtherBanks.BLOCKS.signature(), script));
		assertNotNull(text(root(), one) + rounds(root(), one), parser);
		set(root(), parser, "active");
		await("It is booked.", () -> "booked".equals(state(one)));
		TLObject both = add(_anna, _area, OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID.replace("12,00|8,84", "11,99|8,83")));
		assertTrue(state(both), state(both).startsWith("failed: The document states more than was read: a further security, a further settlement, or a further line."));
		assertEquals(1, count("Payment"));
	}

	/** The page of a parser shows a form with whatever is missing in it. */
	public void testFormsWithGaps() {
		int count = 0;
		for (Map.Entry<WrittenParser, BinaryData> entry : OtherBanks.ALL.entrySet()) {
			WrittenParser parser = entry.getKey();
			List<String> lines = parser.script().lines().toList();
			for (int n = 0; n < lines.size(); n++) {
				for (String other : new String[] { null, "\"Unsinn\"" }) {
					String script = String.join("\n", OtherBanks.with(lines, n, other));
					try {
						FormMapping.shown(ParserDrafter.run(new WrittenParser(parser.documentType(), parser.kind(), parser.signature(), script), entry.getValue(), List.of(), ParserRequests::problems).result());
						count++;
					} catch (RuntimeException ex) {
						throw new AssertionError(script, ex);
					}
				}
			}
		}
		assertTrue(String.valueOf(count), count > 200);
	}

	/** What a portfolio holds is recorded, with its positions. */
	public void testHoldings() throws Exception {
		portfolio();
		TLObject first = read(_anna, _area, ArtificialBank.holdings("06", "1.250,00 EUR", "40|Artificial Fund|XX000TEST010|12,50 EUR|500,00 EUR", "10|Other Fund|XX000TEST028|75,00 EUR|750,00 EUR"));
		TLObject second = read(_anna, _area, ArtificialBank.holdings("09", "520,00 EUR", "40|Artificial Fund|XX000TEST010|13,00 EUR|520,00 EUR"));
		TLObject parser = written(first, ArtificialBank.answer("Nordlicht:Bestand", ArtificialBank.HOLDINGS_SIGNATURE, ArtificialBank.HOLDINGS_SCRIPT));
		assertNotNull(text(root(), first) + rounds(root(), first), parser);
		assertEquals("28.06.", english(_anna, "d -> dateFormat(\"dd.MM.\").format(scriniariusParserResult($d)[\"to\"])", first));
		assertEquals("[[Artificial Fund, 40, 12.5, 500], [Other Fund, 10, 75, 750]]", stripped(english(_anna, """
			d -> scriniariusParserResult($d)["positions"].map(p -> [$p.get(`scriniarius:StatedPosition#name`), $p.get(`scriniarius:StatedPosition#quantity`), $p.get(`scriniarius:StatedPosition#price`),
			  $p.get(`scriniarius:StatedPosition#value`)]).toList()""", first)));
		set(root(), parser, "active");
		await("Both are read.", () -> "recorded".equals(state(first)) && "recorded".equals(state(second)));
		assertEquals("[[Artificial Fund, 40, 13], [Other Fund, 0, 75]]", stripped(eval(_anna, """
			scriniariusHoldings(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == "Portfolio").singleElement(), false)
			  .map(h -> [$h["dossier"].get(`scriniarius:Dossier#name`), $h["quantity"], $h["price"]]).toList()""")));
	}

	/** A line has the same identity whoever reads it: a report of the bank in CAMT adds no second payment. */
	public void testSameLines() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject document = read(_anna, _area, march());
		TLObject export = read(_anna, _area, ArtificialBank.export("02.03.2031;Beispiel Werke;;250,50", "05.03.2031;Laden Beispiel;;-80,00"));
		TLObject parser = written(document, ArtificialBank.answer());
		set(root(), parser, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		assertEquals(2, count("Payment"));

		_asked.clear();
		TLObject second = written(export, ArtificialBank.answer("Nordlicht:Umsatzliste", ArtificialBank.EXPORT_SIGNATURE, ArtificialBank.EXPORT_SCRIPT));
		assertNotNull(text(root(), export) + rounds(root(), export), second);
		set(root(), second, "active");
		awaitRead();
		await("It is read.", () -> !"none".equals(state(export)));
		assertEquals("booked", state(export));
		assertEquals(books(), 2, count("Payment"));

		TLObject camt = add(_anna, _area,
			xml(camt("053", "1100.00", line("02.03.", "Beispiel Werke", "", "250.50"), line("05.03.", "Laden Beispiel", "", "-80.00")).withAccount(ArtificialCamt.iban(ArtificialBank.IBAN))));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("booked", state(camt));
		assertEquals(books(), 2, count("Payment"));
	}

	/** A draft of a former version that waits and tells only of the money can be seen but not released, and a released one goes on. */
	public void testOnlyTheMoney() throws Exception {
		TLObject document = read(_anna, _area, ArtificialBank.income("03", "0,50", TAXED));
		TLObject old = draft(document, "Nordlicht:Ausschuettung", ArtificialBank.INCOME_SIGNATURE, ArtificialBank.OLD_INCOME_SCRIPT, null);
		String problems = (String) map(english(root(), "d -> p -> scriniariusParserResult($d, $p)", document, old)).get("problems");
		assertTrue(problems, problems.contains(GROSS));
		assertTrue(problems, problems.contains("which security"));
		try {
			set(root(), old, "active");
			fail("It cannot be released.");
		} catch (RuntimeException ex) {
			assertTrue(failure(() -> set(root(), old, "active")).contains("ERROR_PARSER_NOT_PASSED"));
			String message = message(ex);
			assertTrue(message, message.contains(GROSS));
		}
		assertEquals("draft", eval(root(), "p -> $p.get(`scriniarius:Parser#state`).get(`tl.model:TLClassifier#name`)", old));
		change(root(), "p -> $p.delete()", old);

		// Neither does a new one pass that says no more, and everybody who sees the document sees why.
		String withoutGross = ArtificialBank.INCOME_SCRIPT.replace("gross: $doc.bankLineAmount(\"Bruttobetrag\")\n", "");
		assertNull(written(document, incomeAnswer(withoutGross)));
		assertEquals("The language model has written no parser that passes the checks.", text(_anna, document));
		assertEquals("Nothing gets better.", 4, rounds(_anna, document).size());
		assertEquals("1: Not read correctly: Gross amount (missing).", rounds(_anna, document).get(0));
	}

	private static String message(Throwable failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof I18NFailure i18n) {
				return Resources.getInstance(Locale.ENGLISH).getString(i18n.getErrorKey());
			}
		}
		return String.valueOf(failure);
	}

	/** What a former version has written and an administrator has released reads and books as before. */
	public void testReleasedBefore() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject document = read(_anna, _area, march());
		TLObject same = read(_anna, _area, april());
		TLObject parser = draft(document, ArtificialBank.TYPE, ArtificialBank.SIGNATURE, ArtificialBank.OLD_SCRIPT, null);
		set(root(), parser, "active");
		await("Both are booked.", () -> "booked".equals(state(document)) && "booked".equals(state(same)));
		assertEquals(3, count("Payment"));

		// What is read with a new one instead is the same.
		String books = books();
		_answers = List.of(ArtificialBank.answer());
		change(root(), "d -> scriniariusWriteParser($d, \"Once more.\")", document);
		awaitWritten(document);
		TLObject form = (TLObject) progress(root(), document).get("parser");
		assertNotNull(text(root(), document) + rounds(root(), document), form);
		set(root(), form, "active");
		change(_anna, "d -> scriniariusReadAgain($d)", document);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("booked", state(document));
		assertEquals("Only the key of the lines is another one.", books.replaceAll("\\b[0-9a-f]{64}\\b", "key"), books().replaceAll("\\b[0-9a-f]{64}\\b", "key"));
	}

	/** One more tax in another document of the same sender: the draft has to read both, and the reason names the one it fails with. */
	public void testSimilarDocuments() throws Exception {
		TLObject march = read(_anna, _area, ArtificialBank.income("03", "0,50", TAXED));
		TLObject june = read(_anna, _area, ArtificialBank.income("06", "0,50", CHURCH_TAXED));
		TLObject purchase = read(_anna, _area, ArtificialBank.purchase("01", "30", "10,00", "Kurswert|300,00 EUR", "Zu Ihren Lasten|300,00 EUR"));
		TLObject foreign = read(_ben, _other, ArtificialBank.income("09", "0,70", "Bruttobetrag|28,00 EUR", "Auszahlungsbetrag|28,00 EUR"));
		from(_area, "Nordlicht Testbank", march, june, purchase);
		from(_other, "Nordlicht Testbank", foreign);
		String titleOfJune = (String) eval(root(), "d -> $d.label()", june);

		TLObject parser = written(march, incomeAnswer(ArtificialBank.INCOME_SCRIPT.replace(", \"Kirchensteuer\": \"tax\"", "")), incomeAnswer(ArtificialBank.INCOME_SCRIPT));
		assertNotNull(text(root(), march) + rounds(root(), march), parser);
		assertEquals(2, _asked.size());
		assertTrue(_asked.get(0).contains("# Document 2") && _asked.get(0).contains("14,41"));
		assertTrue(_asked.get(1).contains("- [2] Failed check"));
		assertFalse("A purchase is something else.", _asked.get(0).contains("Kaufabrechnung"));
		for (String asked : List.of(_sorted.get(0), _asked.get(0), _asked.get(1))) {
			assertFalse("The other area is none of its business.", asked.contains("28,00"));
		}
		List<?> rounds = rounds(_anna, march);
		assertEquals(2, rounds.size());
		assertTrue(rounds.toString(), String.valueOf(rounds.get(0)).startsWith("1: With document 2 of those the language model was shown: ") && !rounds.toString().contains(titleOfJune));
		assertEquals("2: Everything is read that is needed for booking.", rounds.get(1));
		assertEquals("Those it was written with are no test.", "[]", trials(_anna, march));
		assertNull(english(_anna, "d -> scriniariusParserTrials($d)", march));
	}

	/** Of several documents that look similar, the language model gets those that differ: nothing is learnt from one that is nearly the same. */
	public void testVariety() throws Exception {
		TLObject other = read(_anna, _area, ArtificialBank.income("01", "0,50", CHURCH_TAXED));
		TLObject another = read(_anna, _area, ArtificialBank.income("02", "0,50", "Bruttobetrag|20,00 EUR", "Fremdes Entgelt|1,00 EUR", "Auszahlungsbetrag|19,00 EUR"));
		TLObject march = read(_anna, _area, ArtificialBank.income("03", "0,50", TAXED));
		List<TLObject> same = new ArrayList<>();
		for (String month : List.of("04", "05", "06")) {
			same.add(read(_anna, _area, ArtificialBank.income(month, "0,50", TAXED)));
		}
		from(_area, "Nordlicht Testbank", other, another, march, same.get(0), same.get(1), same.get(2));
		String script = ArtificialBank.INCOME_SCRIPT.replace("\"Kirchensteuer\": \"tax\"", "\"Kirchensteuer\": \"tax\", \"Fremdes Entgelt\": \"fee\"");
		assertNotNull(written(march, incomeAnswer(script)));
		assertEquals(1, _asked.size());
		assertTrue(_asked.get(0).contains("14,41"));
		assertTrue(_asked.get(0).contains("Fremdes Entgelt") && !_asked.get(0).contains("15.06.2031"));
	}

	/**
	 * A parser is tried with the other documents it fits, and the language model gets one it does not read. If it finds no way to read it,
	 * that does not keep the parser from being released, but it is seen.
	 */
	public void testOtherDocuments() throws Exception {
		TLObject march = read(_anna, _area, ArtificialBank.income("03", "0,50", TAXED));
		TLObject june = read(_anna, _area, ArtificialBank.income("06", "0,50", CHURCH_TAXED));
		TLObject september = read(_anna, _area, ArtificialBank.income("09", "0,50", TAXED));
		read(_anna, _area, april());
		read(_ben, _other, ArtificialBank.income("09", "0,70", "Bruttobetrag|28,00 EUR", "Auszahlungsbetrag|28,00 EUR"));

		TLObject parser = written(march, incomeAnswer(ArtificialBank.INCOME_SCRIPT.replace(", \"Kirchensteuer\": \"tax\"", "")));
		assertNotNull(text(root(), march) + rounds(root(), march), parser);
		assertFalse("Without a correspondent, none is looked for.", _asked.get(0).contains("# Document 2"));
		assertTrue("One it does not read is shown.", _asked.get(1).contains("# Document 2") && _asked.get(1).contains("14,41"));
		assertFalse("One it reads is not.", _asked.toString().contains("15.09.2031"));
		assertFalse("The other area is none of its business.", _asked.toString().contains("28,00"));
		assertTrue(text(_anna, march), text(_anna, march).endsWith(" The language model was shown 2 documents for it."));
		List<?> rounds = rounds(_anna, march);
		assertTrue(rounds.toString(), rounds.get(0).toString().startsWith("1: The documents shown so far are read, but not another one of the area, which is shown to the language model now: "));
		assertEquals("The parser of the first attempt is not lost.", "1: Attempt 1 is taken after all, since none of the later ones was better.\nEverything is read that is needed for booking.", rounds.get(rounds.size() - 1));
		String trials = trials(root(), march);
		assertEquals(trials, "Fits 2 other documents. Read completely: 1.", english(_anna, "d -> scriniariusParserTrials($d)", march));
		assertTrue(trials, trials.startsWith("[income-09.pdf: Everything is read that is needed for booking., income-06.pdf: "));
		assertNull(english(_ben, "d -> scriniariusParserTrials($d)", march));

		// One that moves to another area is not named here any more.
		change(root(), "d -> a -> scriniariusMove($d, $a)", june, _other);
		assertEquals("[income-09.pdf: Everything is read that is needed for booking.]", trials(root(), march));
		change(_anna, "d -> $d.delete()", september);
		assertEquals("[]", trials(root(), march));

		set(root(), parser, "active");
		await("It is read.", () -> state(march).startsWith("noAccount"));
	}

	/** What the language model takes for something else is found among the other documents, and the parser does not fit it. */
	public void testExcludedDocument() throws Exception {
		TLObject march = read(_anna, _area, ArtificialBank.income("03", "0,50", TAXED));
		TLObject cancelled = read(_anna, _area, ArtificialBank.income("06", "0,50", "Bruttobetrag|20,00 EUR", "Rückzahlung|20,00 EUR"));
		String answer = incomeAnswer(ArtificialBank.INCOME_SCRIPT);
		TLObject parser = written(march, answer, "OTHER: 2\n" + answer.replace("\nBruttobetrag\n", "\nBruttobetrag\nAuszahlungsbetrag\n"));
		assertNotNull(parser);
		List<?> rounds = rounds(_anna, march);
		assertEquals(2, rounds.size());
		assertEquals("2: Everything is read that is needed for booking.", rounds.get(1));
		assertEquals("[income-06.pdf: Taken for something else by the language model, so the parser does not fit it.]", trials(root(), march));
		assertNull("It is none the parser fits.", english(_anna, "d -> scriniariusParserTrials($d)", march));
		assertNothingOfTheDocument(parser);
		assertNotNull(cancelled);
	}

	/** What is no document to be booked costs one short question. */
	public void testNothingToWrite() throws Exception {
		ArtificialPdf invitation = new ArtificialPdf().text(60, 60, "Nordlicht Testbank").text(60, 80, "Einladung zum Sommerfest der Filiale").text(60, 100, "Wir freuen uns auf Sie.");
		TLObject other = read(_anna, _area, BinaryDataFactory.createBinaryData(invitation.toPdf(), "application/pdf", "invitation.pdf"));
		assertNull(written(other, ArtificialBank.answer()));
		assertEquals("This is none of the documents of a bank that can be booked, so no parser was written.", text(_anna, other));
		ArtificialPdf costs = new ArtificialPdf().text(60, 60, "Nordlicht Testbank").text(60, 80, "Kosteninformation").text(60, 100, "Alle Entgelte im Jahr");
		TLObject report = read(_anna, _area, BinaryDataFactory.createBinaryData(costs.toPdf(), "application/pdf", "costs.pdf"));
		assertNull(written(report, ArtificialBank.answer()));
		String text = text(_anna, report);
		assertTrue(text, text.startsWith("Nothing is booked from a document of this kind ("));
		assertEquals(2, _sorted.size());
		assertTrue("The question is short.", _sorted.get(0).length() < 4000);
		assertEquals(List.of(), _asked);
		assertEquals(0, parsers());
		assertEquals(List.of(), rounds(_anna, other));
	}

	/** The rounds belong to the document. */
	public void testRounds() throws Exception {
		TLObject document = read(_anna, _area, march());
		CollectingLogListener log = new CollectingLogListener(Set.of(Level.INFO, Level.WARN, Level.ERROR, Level.FATAL), true);
		TLObject parser;
		try {
			parser = written(document, "I would rather not.", ArtificialBank.answer().replace("lines.day:", "accountName: nosuchfunction($doc)\nlines.day:"),
				ArtificialBank.answer().replace("\"Stand am Ende\"", "\"Stand zu Beginn\""), ArtificialBank.answer().replace("lines.day:", "accountName: \"Beispiel Werke\"\nlines.day:"), ArtificialBank.answer());
		} finally {
			log.deactivate();
		}
		assertNotNull(parser);
		String logged = log.getLogEntries().stream()
			.map(entry -> entry.getMessage() + (entry.getException().hasValue() ? ExceptionUtil.printThrowableToString(entry.getException().get()) : "")).collect(Collectors.joining("\n"));
		assertTrue("The writing is logged.", logged.contains("ParserService") || logged.contains("parser"));
		for (String value : List.of(ArtificialBank.IBAN, "Beispiel Werke", "Laden Beispiel", "Mustermann", "1.270,50", "1270.5", "250,50", "80,00")) {
			assertFalse(value, logged.contains(value));
		}

		List<?> rounds = rounds(_anna, document);
		assertEquals(5, rounds.size());
		assertEquals("1: The answer of the language model was no parser.", rounds.get(0));
		assertTrue(rounds.get(1).toString(), rounds.get(1).toString().startsWith("2: Not read correctly: Name of the account"));
		assertTrue(rounds.get(2).toString(), rounds.get(2).toString().startsWith("3: ") && rounds.get(2).toString().contains("1,270.50"));
		assertEquals("4: The parser contains values of the document: 'Beispiel Werke'", rounds.get(3));
		assertEquals("5: Everything is read that is needed for booking.", rounds.get(4));
		String scripts = "d -> $d.get(`scriniarius:Document#parserRequest`).get(`scriniarius:ParserRequest#rounds`).map(r -> $r.get(`scriniarius:ParserRound#script`)).toList()";
		assertTrue(String.valueOf(eval(_anna, scripts, document)).contains("nosuchfunction"));
		assertNothingOfTheDocument(parser);

		// Who does not see the document sees none of them.
		assertEquals(0, ((Number) eval(_ben, "all(`scriniarius:ParserRound`).size()")).intValue());
		assertEquals(5, ((Number) eval(_anna, "all(`scriniarius:ParserRound`).size()")).intValue());
		Object round = eval(root(), "d -> $d.get(`scriniarius:Document#parserRequest`).get(`scriniarius:ParserRequest#rounds`).firstElement()", document);
		assertNull(english(_ben, "r -> scriniariusParserReason($r)", round));
		String query = tool(_ben, "model-query.query", "expression", "all(`scriniarius:ParserRound`).map(r -> $r.get(`scriniarius:ParserRound#script`))");
		assertFalse(query, query.contains("bankRows"));

		// They are begun anew with the next request, and go with the document.
		change(root(), "d -> scriniariusWriteParser($d, \"Once more.\")", document);
		assertEquals(List.of(), rounds(_anna, document));
		_asked.clear();
		_answers = List.of(ArtificialBank.answer());
		awaitWritten(document);
		assertEquals(1, count("ParserRound"));
		change(_anna, "d -> $d.delete()", document);
		assertEquals(0, count("ParserRound"));
	}

	/** What nothing depends on and the language model does not find is left out. The person sees it at the attempt, the administrator at the parser. */
	public void testLeftOut() throws Exception {
		TLObject document = read(_anna, _area, march());
		String valueDay = ArtificialBank.answer().replace("lines.day:", "lines.valueDay: $row[\"Art\"]\naccountName: nosuchfunction($doc)\nlines.day:");
		TLObject parser = written(document, valueDay);
		List<?> rounds = rounds(_anna, document);
		assertEquals(rounds.toString(), 2, rounds.size());
		assertTrue(rounds.toString(), rounds.get(0).toString().startsWith("1: Not read correctly: "));
		String passed = rounds.get(1).toString();
		assertTrue(passed, passed.startsWith("2: Everything is read that is needed for booking.\nNot found by the language model and left out, since no check and no amount depends on it: "));
		assertTrue(passed, passed.contains("Name of the account") && passed.contains("Value date"));

		String result = "d -> p -> scriniariusParserResult($d, $p)[\"leftOut\"]";
		String leftOut = (String) english(root(), result, document, parser);
		assertEquals("The one who has asked sees it, too.", leftOut, english(_anna, "d -> scriniariusParserResult($d)[\"leftOut\"]", document));
		assertTrue(leftOut, passed.endsWith(": " + leftOut + "."));
		assertNothingOfTheDocument(parser);
		assertFalse(String.valueOf(eval(root(), "p -> $p.get(`scriniarius:Parser#script`)", parser)).contains("nosuchfunction"));
		assertTrue(failure(() -> change(root(), "p -> $p.set(`scriniarius:Parser#leftOut`, null)", parser)).contains("ERROR_PARSER_FIXED"));

		set(root(), parser, "active");
		await("It is read.", () -> state(document).startsWith("noAccount"));
		assertNull("One that lacks nothing says nothing.", english(root(), result, document,
			draft(document, "Nordlicht:Anderes", ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT, "accountStatement")));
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
			  $p.get(`scriniarius:Parser#releasedKinds`), $p.get(`scriniarius:Parser#leftOut`)]""", parser));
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
		assertNull(written(document, ArtificialBank.answer().replace("\"Stand zu Beginn\"", "\"Laden Beispiel\"")));
		assertEquals("The language model has written no parser that passes the checks.", text(_anna, document));
		assertEquals("Nothing gets better.", 4, _asked.size());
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

		String signature = "pdf\nAuszug für die Zeit vom\nStand zu Beginn\nBuchungstag";
		for (TLObject loose : List.of(draft(other, "Loose:Kontoauszug", signature, ArtificialBank.OLD_SCRIPT, null),
			draft(other, "Looser:Kontoauszug", signature, ArtificialBank.SCRIPT, "accountStatement"))) {
			assertTrue(failure(() -> set(root(), loose, "active")).contains("ERROR_PARSER_NOT_PASSED"));
		}
	}

	/** A draft for the document as it was stored before, without asking for one. The kind is that of its form, none for a parser that returns a whole result. */
	private static TLObject draft(TLObject document, String type, String signature, String script, String kind) {
		return (TLObject) change(root(), """
			document -> type -> signature -> script -> new(`scriniarius:Parser`)..set(`scriniarius:Parser#documentType`, $type)..set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#draft`)
			  ..set(`scriniarius:Parser#signature`, $signature)..set(`scriniarius:Parser#script`, $script)..set(`scriniarius:Parser#sample`, $document)""" + (kind == null ? ""
				: "..set(`scriniarius:Parser#kind`, `scriniarius:BankDocumentKind#" + kind + "`)"), document, type, signature, script);
	}

	/** Whatever a member uses, the parsers are out of reach. */
	public void testMembers() throws Exception {
		TLObject document = read(_anna, _area, march());
		assertNull("What is not visible has no answer.", refusal(_ben, document));
		assertTrue(failure(() -> write(_ben, document)).contains("ERROR_NO_WRITE_ACCESS"));
		TLObject parser = written(document, ArtificialBank.answer());
		assertNull(progress(_ben, document));
		assertNull(english(_ben, "d -> scriniariusParserResult($d)", document));
		assertNull(english(_ben, "d -> scriniariusParserTrials($d)", document));
		assertNull(english(_ben, "r -> scriniariusParserReason($r)", eval(root(), "d -> $d.get(`scriniarius:Document#parserRequest`).get(`scriniarius:ParserRequest#rounds`).firstElement()", document)));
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
		assertFalse(query, query.contains("bankRows"));
		assertEquals(1, parsers());
		assertEquals("draft", eval(root(), "p -> $p.get(`scriniarius:Parser#state`).get(`tl.model:TLClassifier#name`)", parser));

		// An assistant may ask for one, as the member may.
		TLObject second = read(_anna, _area, april());
		tool(_anna, "script-exec.changeData", "script", "scriniariusWriteParser(all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#parserRequest`) == null).singleElement())");
		assertNotNull(progress(_anna, second));
	}

	private static String tool(Person person, String tool, String argument, String script) {
		return tool(person, tool, Map.of(argument, script));
	}

	private static String tool(Person person, String tool, Map<String, String> arguments) {
		String answer;
		try {
			answer = String.valueOf(FilingFixture.run(person, "tool -> arguments -> aiCallTool($tool, $arguments)", tool, new HashMap<>(arguments)));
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
		// As a former version had it written: a whole result.
		TLObject parser = draft(document, "Extra-Konto:Auszug", "pdf\nExtra-Konto\nAlter Saldo\nNeuer Saldo", ParserScripts.INSTANCE.script("ING:Kontoauszug"), null);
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

	private static String unknown(String texts) {
		return "failed: New texts that are in no confirmed document of the parser (" + texts.chars().filter(c -> c == '\'').count() / 2 + "): " + texts + ". An administrator checks what was read and confirms the document.";
	}

	/** Adds a further document and waits until it is read. */
	private TLObject later(Person person, TLObject area, BinaryData file) throws Exception {
		TLObject document = (TLObject) change(person, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", area, file);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		return document;
	}

	private static BinaryData purchase(String month, String quantity, String gross, String... more) {
		return ArtificialBank.purchase(month, quantity, "10,00", Stream.concat(Stream.of("Kurswert|" + gross + " EUR"), Stream.concat(Stream.of(more), Stream.of("Zu Ihren Lasten|" + gross + " EUR"))).toArray(String[]::new));
	}

	/** The parser for purchases, released with the one of January. */
	private TLObject purchases() throws Exception {
		return purchases(ArtificialBank.PURCHASE_SCRIPT);
	}

	private TLObject purchases(String script) throws Exception {
		return purchases(null, script);
	}

	/** @param more A further row, which may be <code>null</code>. */
	private TLObject purchases(String more, String script) throws Exception {
		giro(ArtificialBank.IBAN);
		portfolio();
		TLObject first = read(_anna, _area, more == null ? purchase("01", "30", "300,00", "Auftragsart|Kauf") : purchase("01", "30", "300,00", "Auftragsart|Kauf", more));
		TLObject parser = written(first, ArtificialBank.answer("Nordlicht:Kauf", ArtificialBank.PURCHASE_SIGNATURE, script));
		assertNotNull(text(root(), first) + rounds(root(), first), parser);
		set(root(), parser, "active");
		await("It is booked.", () -> "booked".equals(state(first)));
		return parser;
	}

	/** A document is booked by itself only if an administrator has confirmed one that looks like it. After that, all like it are. */
	public void testNewTexts() throws Exception {
		TLObject parser = purchases();
		assertEquals("booked", state(later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Kauf"))));
		assertEquals("Only what a person has confirmed is kept.", 1, count("ParserConfirmation"));

		TLObject sale = later(_anna, _area, purchase("03", "20", "200,00", "Auftragsart|Veräußerung"));
		TLObject another = later(_anna, _area, purchase("04", "5", "50,00", "Auftragsart|Veräußerung"));
		TLObject third = later(_anna, _area, purchase("05", "5", "50,00", "Auftragsart|Rückabwicklung"));
		assertEquals(unknown("'Veräußerung'"), state(sale));
		assertEquals(unknown("'Rückabwicklung'"), state(third));
		assertEquals("Nothing is booked from them.", 2, count("Payment"));
		assertEquals("The open items have all of them, with the new text.", "[1, 2]", stripped(eval(_anna, """
			area -> {
			  reasons = scriniariusOpenItems($area).filter(i -> $i["kind"] == "failedDocument").map(i -> $i["details"]);
			  [$reasons.filter(r -> $r.stringContains("Rückabwicklung")).size(), $reasons.filter(r -> $r.stringContains("Veräußerung")).size()];
			}""", _area)));
		assertEquals("What was read is there.", "[20]", stripped(eval(_anna, "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:SecuritiesDocument#settlements`).map(s -> $s.get(`scriniarius:Settlement#quantity`)).toList()", sale)));
		assertNothingOfTheDocument(parser);

		assertEquals(Boolean.FALSE, eval(_anna, "d -> scriniariusCanReleaseKind($d)", sale));
		assertEquals(Boolean.TRUE, eval(root(), "d -> scriniariusCanReleaseKind($d)", sale));
		assertTrue(failure(() -> change(_anna, "d -> scriniariusReleaseKind($d)", sale)).contains("ERROR_PARSER_ADMINISTRATORS"));
		change(root(), "d -> scriniariusReleaseKind($d)", sale);
		await("The one that waits for the same is read again, too.", () -> "booked".equals(state(sale)) && "booked".equals(state(another)));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("This one waits for something else.", unknown("'Rückabwicklung'"), state(third));
		assertEquals(Boolean.FALSE, eval(root(), "d -> scriniariusCanReleaseKind($d)", sale));
		assertEquals("booked", state(later(_anna, _area, purchase("06", "7", "70,00", "Auftragsart|Veräußerung"))));
		assertEquals(2, count("ParserConfirmation"));

		// The texts go with the document, and come back with it.
		change(_anna, "d -> $d.delete()", sale);
		assertEquals(1, count("ParserConfirmation"));
		assertEquals(unknown("'Veräußerung'"), state(later(_anna, _area, purchase("07", "7", "70,00", "Auftragsart|Veräußerung"))));
		change(_anna, "a -> scriniariusRestore(scriniariusDeletedDocuments($a, 10).firstElement())", _area);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(2, count("ParserConfirmation"));
		assertEquals("booked", state(later(_anna, _area, purchase("08", "7", "70,00", "Auftragsart|Veräußerung"))));
	}

	/** What is confirmed has been shown: the reason names some of the texts, the page has all of them in full. */
	public void testAllNewTexts() throws Exception {
		purchases();
		List<String> texts = IntStream.range(0, 9).mapToObj(n -> (char) ('A' + n)).flatMap(n -> Stream.of("Zusatz " + n, "Besondere Vereinbarung ".repeat(6) + "Ende " + n)).toList();
		TLObject document = later(_anna, _area, purchase("02", "10", "100,00", Stream.concat(Stream.of("Auftragsart|Kauf"), IntStream.range(0, 9).mapToObj(n -> texts.get(2 * n) + "|" + texts.get(2 * n + 1))).toArray(String[]::new)));
		String reason = state(document);
		assertTrue(reason, reason.startsWith("failed: New texts that are in no confirmed document of the parser (18): 'Zusatz A', 'Besondere") && reason.contains("\u2026 (+13)"));
		assertFalse(reason, reason.contains("Ende A"));
		assertEquals(texts, eval(_anna, "d -> scriniariusNewTexts($d)", document));
		assertEquals("Nobody else gets to see them.", List.of(), eval(_ben, "d -> scriniariusNewTexts($d)", document));
		assertEquals(Boolean.FALSE, eval(_ben, "d -> scriniariusCanReleaseKind($d)", document));
		assertTrue(failure(() -> change(_ben, "d -> scriniariusReleaseKind($d)", document)).contains("ERROR_PARSER_ADMINISTRATORS"));
		change(root(), "d -> scriniariusReleaseKind($d)", document);
		await("It is booked.", () -> "booked".equals(state(document)));
		assertEquals(List.of(), eval(_anna, "d -> scriniariusNewTexts($d)", document));
	}

	/** If a confirmed document has gone in the meantime, its texts are new again, and nobody has seen them. */
	public void testNewTextsNotShown() throws Exception {
		purchases();
		TLObject second = later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Kauf", "Hinweis|Keine Gebühr"));
		change(root(), "d -> scriniariusReleaseKind($d)", second);
		await("It is booked.", () -> "booked".equals(state(second)));
		TLObject third = later(_anna, _area, purchase("03", "10", "100,00", "Auftragsart|Tausch", "Hinweis|Keine Gebühr"));
		assertEquals(List.of("Tausch"), eval(_anna, "d -> scriniariusNewTexts($d)", third));
		change(_anna, "d -> $d.delete()", second);
		assertTrue(failure(() -> change(root(), "d -> scriniariusReleaseKind($d)", third)).contains("ERROR_NEW_TEXTS"));
		assertEquals(1, count("ParserConfirmation"));
		change(_anna, "d -> scriniariusReadAgain($d)", third);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(List.of("Tausch", "Hinweis", "Keine Gebühr"), eval(_anna, "d -> scriniariusNewTexts($d)", third));
		change(root(), "d -> scriniariusReleaseKind($d)", third);
		await("It is booked.", () -> "booked".equals(state(third)));
	}

	/** What is confirmed counts in all areas, so nobody writes it, whatever documents they may change. */
	public void testConfirmationOfMember() throws Exception {
		TLObject parser = purchases();
		TLObject waiting = later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Tausch"));
		Object texts = eval(root(), "all(`scriniarius:ParserConfirmation`).singleElement().get(`scriniarius:ParserConfirmation#texts`)");
		assertEquals("It is visible with its document.", 1.0, eval(_anna, "all(`scriniarius:ParserConfirmation`).size()"));
		String widen = "all(`scriniarius:ParserConfirmation`).singleElement().set(`scriniarius:ParserConfirmation#texts`, \"tausch\")";
		String add = """
			{
			  known = all(`scriniarius:ParserConfirmation`).singleElement();
			  d = all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#parserConfirmations`).isEmpty()).singleElement();
			  $d.set(`scriniarius:Document#parserConfirmations`, [new(`scriniarius:ParserConfirmation`)..set(`scriniarius:ParserConfirmation#parser`, $known.get(`scriniarius:ParserConfirmation#parser`))
			    ..set(`scriniarius:ParserConfirmation#texts`, "tausch")]);
			}""";
		for (String script : List.of(widen, add)) {
			String refused = failure(() -> change(_anna, script));
			assertTrue(script + refused, refused.contains("PERMISSION_DENIED"));
			tool(_anna, "script-exec.changeData", "script", script);
		}
		assertEquals(1, count("ParserConfirmation"));
		assertEquals(texts, eval(root(), "all(`scriniarius:ParserConfirmation`).singleElement().get(`scriniarius:ParserConfirmation#texts`)"));
		assertEquals(unknown("'Tausch'"), state(waiting));
		assertNotNull(parser);
	}

	/** A document of one area is known in the other, but nothing of it is shown there. */
	public void testNewTextsOfAnotherArea() throws Exception {
		purchases();
		change(_ben, """
			area -> number -> scriniariusSetPortfolio(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Portfolio of Ben"), $number)""", _other, ArtificialBank.PORTFOLIO);
		assertEquals("booked", state(later(_ben, _other, purchase("02", "10", "100,00", "Auftragsart|Kauf"))));
		TLObject foreign = later(_ben, _other, purchase("03", "10", "100,00", "Auftragsart|Tausch"));
		assertEquals("Only what it prints itself.", unknown("'Tausch'"), state(foreign));
		assertEquals(0.0, eval(_ben, "all(`scriniarius:ParserConfirmation`).size()"));
		change(root(), "d -> scriniariusReleaseKind($d)", foreign);
		await("It is booked.", () -> "booked".equals(state(foreign)));
		assertEquals(1.0, eval(_ben, "all(`scriniarius:ParserConfirmation`).size()"));
		assertEquals(1.0, eval(_anna, "all(`scriniarius:ParserConfirmation`).size()"));
		TLObject own = later(_anna, _area, purchase("04", "10", "100,00", "Auftragsart|Umtausch"));
		assertEquals(unknown("'Umtausch'"), state(own));
	}

	/** What the parser takes for something else gets a parser of its own, with the same signature. */
	public void testParserForNewTexts() throws Exception {
		TLObject purchases = purchases();
		TLObject sale = later(_anna, _area, purchase("03", "20", "200,00", "Auftragsart|Verkauf"));
		TLObject another = later(_anna, _area, purchase("04", "5", "50,00", "Auftragsart|Verkauf"));
		assertEquals(unknown("'Verkauf'"), state(sale));
		assertNull("Nobody has confirmed that it is a purchase.", refusal(_anna, sale));
		change(root(), "d -> $d.set(`scriniarius:Document#fileText`, \"Text\")", sale);

		_asked.clear();
		TLObject parser = written(sale, ArtificialBank.answer("Nordlicht:Verkauf", ArtificialBank.PURCHASE_SIGNATURE, ArtificialBank.PURCHASE_SCRIPT));
		assertNotNull(text(root(), sale) + rounds(root(), sale), parser);
		set(root(), parser, "active");
		await("Both are booked with the new one.", () -> "booked".equals(state(sale)) && "booked".equals(state(another)));
		assertEquals("Nordlicht:Verkauf", reader(sale));
		assertEquals("Nordlicht:Verkauf", reader(another));
		assertEquals("Nordlicht:Kauf", reader(later(_anna, _area, purchase("05", "5", "50,00", "Auftragsart|Kauf"))));
		assertNotNull(purchases);
	}

	/** What a parser of a former version has booked counts as confirmed. */
	public void testBookedBefore() throws Exception {
		TLObject parser = purchases();
		TLObject second = later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Kauf", "Hinweis|Keine Gebühr"));
		change(root(), "d -> scriniariusReleaseKind($d)", second);
		await("It is booked.", () -> "booked".equals(state(second)));
		TLObject waiting = later(_anna, _area, purchase("03", "10", "100,00", "Auftragsart|Tausch"));
		stopReading();
		change(root(), "all(`scriniarius:ParserConfirmation`).delete()");
		for (int time = 0; time < 2; time++) {
			startupActions("Confirmed_documents");
			assertEquals("The one that waits is not booked.", 2, count("ParserConfirmation"));
		}
		startReading();
		assertEquals("booked", state(later(_anna, _area, purchase("04", "10", "100,00", "Auftragsart|Kauf", "Hinweis|Keine Gebühr"))));
		assertEquals(unknown("'Weiterer Hinweis'"), state(later(_anna, _area, purchase("05", "10", "100,00", "Auftragsart|Kauf", "Weiterer Hinweis|Keine Gebühr"))).replace(", 'Weiterer Hinweis: Keine Gebühr'", ""));
		assertEquals(unknown("'Tausch'"), state(waiting));
		assertEquals(0.0, eval(root(), "all(`scriniarius:ParserConfirmation`).filter(c -> $c.get(`scriniarius:ParserConfirmation#texts`) == null).size()"));
		assertNotNull(parser);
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
		Thread stopping = stopping();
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

	/** Each new begin costs as much as the first one. So it is begun anew once, and then somebody has to ask for it. */
	public void testRestartOnlyOnce() throws Exception {
		TLObject document = read(_anna, _area, march());
		_answers = List.of(ArtificialBank.answer());
		write(_anna, document);
		for (int n = 1; n <= 3; n++) {
			// As if the server had ended in the middle.
			change(root(), "d -> $d.get(`scriniarius:Document#parserRequest`).set(`scriniarius:ParserRequest#state`, `scriniarius:ParserRequestState#writing`)", document);
			_hold = new CountDownLatch(1);
			int begun = n;
			startParsers();
			await("It is begun or has ended.", () -> _asked.size() == begun || !Boolean.TRUE.equals(progress(_anna, document).get("running")));
			CountDownLatch hold = _hold;
			if (n > 1) {
				assertEquals("Only the first time.", 1, _asked.size());
				assertEquals("Writing the parser was cut off twice, e.g. by a restart of the application. It is not begun again by itself.", text(_anna, document));
				break;
			}
			Thread stopping = stopping();
			_hold = null;
			hold.countDown();
			stopping.join();
			HistoryUtils.updateSessionRevision();
			assertEquals(Boolean.TRUE, progress(_anna, document).get("running"));
		}
		_hold = null;
		assertNull("Who wants it may ask again.", refusal(_anna, document));
		write(_anna, document);
		awaitWritten(document);
		assertEquals(WAITS, text(_anna, document));
	}

	private static Thread stopping() throws InterruptedException {
		Thread result = new Thread(() -> {
			try {
				stopParsers();
			} catch (InterruptedException ex) {
				// The test fails.
			}
		});
		result.start();
		Thread.sleep(200);
		return result;
	}

	/** Also what is no exception ends the request: otherwise it would be begun again and again, and nobody has asked for that. */
	public void testError() throws Exception {
		TLObject document = read(_anna, _area, march());
		// A model that repeats itself: the pattern that reads this runs out of stack.
		assertNull(written(document, "OTHER: 2" + ", 2".repeat(100_000) + "\n" + ArtificialBank.answer()));
		assertEquals("Writing the parser failed. The log of the application tells why.", text(_anna, document));
		stopParsers();
		startParsers();
		Thread.sleep(300);
		assertEquals(1, _asked.size());
	}

	/** What an attempt has to do with other documents stays when these have gone, so it says nothing of them. */
	public void testNothingOfOtherDocuments() throws Exception {
		TLObject march = read(_anna, _area, march());
		TLObject april = read(_anna, _area, april());
		from(_area, "Nordlicht Testbank", march, april);
		change(_anna, "d -> $d.set(`scriniarius:Document#name`, \"Rent of Anna\")", april);
		String answer = ArtificialBank.answer();
		TLObject parser = written(march, answer.replace("lines.day:", "accountName: \"Example Housing\"\nlines.day:"), answer.replace("lines.day:", "accountName: $doc.bankTextBeside(\"11.04.2031\")\nlines.day:"),
			answer.replace("\"Stand am Ende\"", "\"Stand zu Beginn\""), answer);
		assertNotNull(text(root(), march) + rounds(root(), march), parser);
		assertTrue("Both are shown.", _asked.get(0).contains("# Document 2"));
		change(_anna, "d -> $d.delete()", april);
		HistoryUtils.updateSessionRevision();
		String stored = String.valueOf(eval(root(), """
			d -> $d.get(`scriniarius:Document#parserRequest`).get(`scriniarius:ParserRequest#rounds`).map(r ->
			  [$r.get(`scriniarius:ParserRound#problem`), $r.get(`scriniarius:ParserRound#script`), $r.get(`scriniarius:ParserRound#signature`)]).toList()""", march));
		for (String value : List.of("Example Housing", "Rent of Anna", "1.170,50", "1170.50", "1,170.50", "11.04.2031")) {
			assertFalse(value + " in " + stored, stored.contains(value));
		}
		assertTrue(rounds(_anna, march).toString(), rounds(_anna, march).toString().contains("document 2"));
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

	private static final String PAYMENT_DAY = "paymentDay: $doc.bankTextBeside(\"Wertstellung\")";

	/** Takes the day of the trade for that of the payment, which no check finds. */
	private static final String WRONG_DAY = ArtificialBank.PURCHASE_SCRIPT.replace(PAYMENT_DAY, "paymentDay: $doc.bankTextBeside(\"Handelstag\")");

	private TLObject house() {
		return (TLObject) change(_anna, """
			area -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "House"), "EUR", true, [], null)""", _area);
	}

	private static String id(TLObject object) {
		return object.tTable().getName() + ":" + IdentifierUtil.toExternalForm(object.tIdLocal());
	}

	/** What a tool of the assistant answers. */
	private static String parser(String tool, Person person, TLObject document, String entries, String leaveOut) {
		Map<String, String> arguments = new HashMap<>(Map.of("document", id(document)));
		if (entries != null) {
			arguments.put("entries", entries);
		}
		if (leaveOut != null) {
			arguments.put("leaveOut", leaveOut);
		}
		// Who calls it commits what it changes.
		String answer = "saveCorrection".equals(tool) ? (String) change(person, "arguments -> aiCallTool('parser.saveCorrection', $arguments)", arguments) : tool(person, "parser." + tool, arguments);
		HistoryUtils.updateSessionRevision();
		return answer.replace("\\\"", "\"");
	}

	/** One entry is corrected by the assistant, tried with the other documents and released. What is booked follows, except for what a person has changed. */
	public void testCorrection() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject january = (TLObject) eval(root(), "p -> $p.get(`scriniarius:Parser#sample`)", former);
		TLObject february = later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Kauf"));
		TLObject foreign = later(_ben, _other, purchase("03", "5", "50,00", "Auftragsart|Kauf"));
		assertEquals("booked", state(february));
		assertEquals("2031-01-05: Artificial Fund 300.00 (30)\n2031-02-05: Artificial Fund 100.00 (10)", payments());
		change(_anna, "p -> $p.set(`scriniarius:Payment#date`, dateFormat('yyyy-MM-dd').parse('2031-02-09'))",
			eval(root(), "all(`scriniarius:Payment`).filter(p -> dateFormat('MM').format($p.get(`scriniarius:Payment#date`)) == '02').singleElement()"));
		change(_anna, "d -> $d.set(`scriniarius:Document#name`, 'My purchase')", january);
		assertEquals(Boolean.TRUE, eval(_anna, "d -> scriniariusCanCorrectParser($d)", january));
		_asked.clear();

		String read = parser("readParser", _anna, january, null, null);
		assertContains("released, in use", read);
		assertContains("paymentDay: $doc.bankTextBeside(\"Handelstag\")", read);
		assertContains("paymentDay: 2031-01-05", read);
		assertContains("Wertstellung", read);

		String tried = parser("tryCorrection", _anna, january, PAYMENT_DAY, null);
		assertContains("- paymentDay: 2031-01-05 -> 2031-01-07", tried);
		assertContains("It can be saved", tried);
		assertContains("Tried: 1, with other values: 1, not read any more: 0", tried);
		assertContains("What becomes of all others is shown to an administrator", tried);
		assertContains("paymentDay: 2031-02-05 -> 2031-02-07", tried);
		assertFalse("Another area.", tried.contains("2031-03") || tried.contains("Ben"));
		assertEquals("Nothing is stored.", 1, parsers());

		String saved = parser("saveCorrection", _anna, january, PAYMENT_DAY, null);
		assertContains("Saved as the parser 'Nordlicht:Kauf-2'", saved);
		assertContains("only an administrator can do", saved);
		assertEquals(2, parsers());
		assertEquals(WAITS, text(_anna, january));
		TLObject parser = (TLObject) progress(root(), january).get("parser");
		assertSame(former, eval(root(), "p -> $p.get(`scriniarius:Parser#replaces`)", parser));
		assertContains("parsers-anna", (String) eval(root(), "p -> $p.get(`scriniarius:Parser#requestedBy`)", parser));
		assertNothingOfTheDocument(parser);
		assertEquals("[purchase-02.pdf: Everything is read that is needed for booking.]", trials(_anna, january));
		assertNull("Only administrators see it.", english(_anna, "p -> scriniariusParserReplacement($p)", parser));
		assertEquals("It reads these entries otherwise: Day of payment. 3 documents were read with the former parser. 3 of them change by themselves after the "
			+ "release, since only texts and days are read differently.", english(root(), "p -> scriniariusParserReplacement($p)['text']", parser));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("Nordlicht:Kauf", reader(january));

		// A further correction starts from the draft and takes its place.
		saved = parser("saveCorrection", _anna, january, "label: $doc.bankTextAfter(\"Kaufabrechnung\")", null);
		assertContains("Saved as the parser 'Nordlicht:Kauf-2'", saved);
		assertEquals(2, parsers());
		TLObject second = (TLObject) progress(root(), january).get("parser");
		assertSame(former, eval(root(), "p -> $p.get(`scriniarius:Parser#replaces`)", second));
		assertContains(PAYMENT_DAY, (String) eval(root(), "p -> $p.get(`scriniarius:Parser#script`)", second));

		set(root(), second, "active");
		await("All follow.", () -> List.of(january, february, foreign).stream().allMatch(d -> "Nordlicht:Kauf-2".equals(reader(d))));
		assertEquals("2031-01-07: Artificial Fund 300.00 (30)\n2031-02-09: Artificial Fund 100.00 (10)", payments());
		assertEquals("booked", state(january));
		assertEquals("The title a person has given stays.", "My purchase", eval(root(), "d -> $d.get(`scriniarius:Document#name`)", january));
		assertEquals("off", eval(root(), "p -> $p.get(`scriniarius:Parser#state`).get(`tl.model:TLClassifier#name`)", former));
		assertEquals("The language model was not asked for a parser.", List.of(), _asked);
		assertNull(english(root(), "p -> scriniariusParserReplacement($p)", second));

		// What was confirmed for the former parser still is.
		assertEquals("booked", state(later(_anna, _area, purchase("04", "5", "50,00", "Auftragsart|Kauf"))));
		assertEquals(unknown("'Veräußerung'"), state(later(_anna, _area, purchase("05", "5", "50,00", "Auftragsart|Veräußerung"))));
	}

	/** What the texts of several documents have confirmed holds for the corrected parser. */
	public void testConfirmationsOfFormerParser() throws Exception {
		purchases(WRONG_DAY);
		TLObject sale = later(_anna, _area, purchase("03", "20", "200,00", "Auftragsart|Veräußerung"));
		change(root(), "d -> scriniariusReleaseKind($d)", sale);
		await("It is booked.", () -> "booked".equals(state(sale)));
		TLObject waiting = later(_anna, _area, purchase("04", "5", "50,00", "Auftragsart|Rückabwicklung"));
		assertEquals(unknown("'Rückabwicklung'"), state(waiting));

		assertContains("Saved", parser("saveCorrection", _anna, sale, PAYMENT_DAY, null));
		TLObject parser = (TLObject) progress(root(), sale).get("parser");
		assertEquals("It reads these entries otherwise: Day of payment. 2 documents were read with the former parser. 2 of them change by themselves after the "
			+ "release, since only texts and days are read differently.", english(root(), "p -> scriniariusParserReplacement($p)['text']", parser));
		set(root(), parser, "active");
		await("They follow.", () -> payments().equals("2031-01-07: Artificial Fund 300.00 (30)\n2031-03-07: Artificial Fund 200.00 (20)"));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(unknown("'Rückabwicklung'"), state(waiting));
		assertEquals("Nordlicht:Kauf-2", reader(waiting));
		assertEquals("booked", state(later(_anna, _area, purchase("05", "5", "50,00", "Auftragsart|Kauf"))));
		assertEquals("booked", state(later(_anna, _area, purchase("06", "5", "50,00", "Auftragsart|Veräußerung"))));
	}

	/** What would not pass for the language model that writes a parser does not pass for the assistant either. */
	public void testCorrectionRefused() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject january = (TLObject) eval(root(), "p -> $p.get(`scriniarius:Parser#sample`)", former);
		TLObject february = later(_anna, _area, ArtificialBank.purchase("02", "10", "10,00", "Kurswert|100,00 EUR", "Auftragsart|Kauf", "Provision|4,90 EUR", "Zu Ihren Lasten|104,90 EUR"));
		change(root(), "d -> scriniariusReleaseKind($d)", february);
		await("It is booked.", () -> "booked".equals(state(february)));

		for (String[] refused : new String[][] {
			{ "paymentDay: \"07.01.2031\"", null, "07.01.2031" },
			{ "security: \"Artificial Fund\"", null, "Artificial Fund" },
			{ "net: $doc.bankLineAmount(\"Kurswert\") + 0", null, "- " },
			{ "charges: $doc.bankCharges({\"Handelsentgelt\": \"fee\"})", null, "Documents that were read before would not be read any more: 1" },
			{ "reference: $doc.bankTextBeside(\"Ordernummer\")", null, "'reference'" },
			{ "nosuchentry: $doc.bankTextBeside(\"Konto\")", null, "The form has no entry 'nosuchentry'" },
			{ "paymentDay: nosuchfunction($doc)", null, "nosuchfunction" },
			{ "paymentDay: $doc.bankTextBeside(\"Handelstag\")", null, "Nothing is changed" },
			{ null, "net", "net" },
			{ null, "reference", "no entry 'reference'" },
			{ null, null, "Nothing" } }) {
			for (String tool : List.of("tryCorrection", "saveCorrection")) {
				String answer = parser(tool, _anna, january, refused[0], refused[1]);
				assertContains(refused[2], answer);
				assertFalse(answer, answer.contains("It can be saved") || answer.contains("Saved as"));
			}
		}
		assertEquals(1, parsers());
		assertEquals(0, count("ParserRequest"));
		assertEquals("Nordlicht:Kauf", reader(january));

		// The one that waits is the only one.
		assertContains("Saved", parser("saveCorrection", _anna, february, PAYMENT_DAY, null));
		assertContains("Another correction of this parser", parser("saveCorrection", _anna, january, "label: $doc.bankTextAfter(\"Kaufabrechnung\")", null));
		assertEquals(2, parsers());
	}

	/** What no written parser has read cannot be corrected, and nobody corrects what they may not change. Each time, the answer says why. */
	public void testNothingToCorrect() throws Exception {
		TLObject document = read(_anna, _area, march());
		assertContains("No parser has read this document", parser("readParser", _anna, document, null, null));
		assertEquals(Boolean.FALSE, eval(_anna, "d -> scriniariusCanCorrectParser($d)", document));
		write(_anna, document);
		assertContains("The language model is writing a parser", parser("tryCorrection", _anna, document, "iban: $doc.bankTextBeside(\"IBAN\")", null));
		change(_anna, "d -> scriniariusWithdrawParser($d)", document);

		TLObject old = draft(document, ArtificialBank.TYPE, ArtificialBank.SIGNATURE, ArtificialBank.OLD_SCRIPT, null);
		assertContains("written by a former version", parser("saveCorrection", _anna, document, "iban: $doc.bankTextBeside(\"IBAN\")", null));
		change(root(), "p -> $p.delete()", old);

		TLObject shipped = later(_anna, _area, xml(camt("053", "1000.00", line("07.01.", "Example Shop", "Shoes", "-6.00"))));
		for (String tool : List.of("readParser", "tryCorrection", "saveCorrection")) {
			assertContains("That one cannot be changed here", parser(tool, _anna, shipped, "readParser".equals(tool) ? null : "bank: \"Other\"", null));
			String foreign = parser(tool, _ben, shipped, "readParser".equals(tool) ? null : "bank: \"Other\"", null);
			assertFalse(foreign, foreign.contains("That one cannot be changed here") || foreign.contains("Example"));
		}
		assertEquals(0, parsers());
		assertNull(english(_ben, "d -> scriniariusParserEntries($d)", shipped));
		assertNull(english(_ben, "d -> scriniariusTryParser($d, null, 'bank')", shipped));
		assertTrue(failure(() -> change(_ben, "d -> scriniariusCorrectParser($d, null, 'bank')", shipped)).contains("ERROR_NO_WRITE_ACCESS"));
	}

	/** A line whose text is read otherwise is still the same one, with what a person has assigned. */
	public void testCorrectedLines() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject house = house();
		TLObject document = read(_anna, _area, march());
		TLObject parser = written(document, ArtificialBank.answer().replace("lines.counterparty: $row[\"Wer\"]", "lines.counterparty: $row[\"Art\"]"));
		set(root(), parser, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Ausgang"), house);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(2, count("Payment"));

		assertContains("lines.counterparty, row 1: Eingang -> Beispiel Werke", parser("tryCorrection", _anna, document, "lines.counterparty: $row[\"Wer\"]", null));
		assertContains("Saved", parser("saveCorrection", root(), document, "lines.counterparty: $row[\"Wer\"]", null));
		set(root(), (TLObject) progress(root(), document).get("parser"), "active");
		await("It follows.", () -> !"Nordlicht:Kontoauszug".equals(reader(document)));
		assertEquals(books(), 2, count("Payment"));
		assertSame(house, eval(root(), "p -> $p.get(`scriniarius:Payment#postings`).map(x -> $x.get(`scriniarius:Posting#account`)).filter(a -> $a.container().get(`scriniarius:Dossier#name`) == 'House').singleElement()",
			payment("Laden Beispiel")));
	}

	/** The document is called and dated as the corrected parser reads it, unless a person has changed that. */
	public void testDocumentFollows() throws Exception {
		TLObject former = purchases(ArtificialBank.PURCHASE_SCRIPT.replace("day: $doc.bankTextBeside(\"Handelstag\")", "day: $doc.bankTextBeside(\"Wertstellung\")")
			.replace("security: $doc.bankTextBeside(\"Wertpapier\")", "security: $doc.bankTextBeside(\"ISIN\")").replace("portfolio: $doc", "reference: $doc.bankTextBeside(\"Depotnummer\")\nportfolio: $doc"));
		TLObject january = (TLObject) eval(root(), "p -> $p.get(`scriniarius:Parser#sample`)", former);
		TLObject february = later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Kauf"));
		assertEquals("booked", state(february));
		change(_anna, "d -> $d.set(`scriniarius:Document#documentDate`, dateFormat('yyyy-MM-dd').parse('2031-02-20'))", february);
		String shown = "d -> dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`)) + ' ' + $d.get(`scriniarius:Document#readTitle`)";
		String title = (String) eval(root(), shown, january);
		assertTrue(title, title.startsWith("2031-01-07 ") && title.endsWith(" XX000TEST010"));

		assertContains("Saved", parser("saveCorrection", _anna, february, "day: $doc.bankTextBeside(\"Handelstag\")\nsecurity: $doc.bankTextBeside(\"Wertpapier\")", "reference"));
		set(root(), (TLObject) progress(root(), february).get("parser"), "active");
		await("They follow.", () -> List.of(january, february).stream().allMatch(d -> "Nordlicht:Kauf-2".equals(reader(d))));
		assertEquals(title.replace("01-07", "01-05").replaceAll(" XX000TEST010$", " Artificial Fund"), eval(root(), shown, january));
		assertTrue((String) eval(root(), shown, february), ((String) eval(root(), shown, february)).matches("2031-02-20 .* Artificial Fund"));
		assertEquals("[2031-01-05, 2031-02-05]", String.valueOf(eval(root(), """
			all(`scriniarius:Posting`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).map(x -> dateFormat("yyyy-MM-dd").format($x.get(`scriniarius:Posting#bookingDate`))).sort()""")));
	}

	/** A second parser that reads the documents of a released one, without replacing it, is not released. */
	public void testSecondParser() throws Exception {
		TLObject document = read(_anna, _area, march());
		set(root(), written(document, ArtificialBank.answer()), "active");
		await("It is read.", () -> state(document).startsWith("noAccount"));
		TLObject other = later(_anna, _area, april());
		TLObject second = draft(other, "Nordlicht:Zweiter", ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT, "accountStatement");
		assertContains("ERROR_PARSER_FITS_OTHER", failure(() -> set(root(), second, "active")));
		// As one that replaces it, it is.
		change(root(), "p -> q -> $p.set(`scriniarius:Parser#replaces`, $q)", second, eval(root(), "all(`scriniarius:Parser`).filter(p -> $p.get(`scriniarius:Parser#releasedAt`) != null).singleElement()"));
		set(root(), second, "active");
		await("Both are read.", () -> List.of(document, other).stream().allMatch(d -> "Nordlicht:Zweiter".equals(reader(d))));
		TLObject third = draft(other, "Nordlicht:Dritter", ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT, "accountStatement");
		change(root(), "p -> q -> $p.set(`scriniarius:Parser#replaces`, $q)", third, eval(root(), "p -> $p.get(`scriniarius:Parser#replaces`)", second));
		assertContains("ERROR_PARSER_REPLACED", failure(() -> set(root(), third, "active")));
	}

	/** Lines another parser has left open to a person are open items, and only that person decides, as often as it is asked. */
	public void testReadDifferently() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;12,00;250,50"), WRONG_AMOUNT);
		TLObject first = sample(former);
		TLObject second = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;7,00;80,00", "09.03.2031;Example Shop;5,00;5,00"));
		note("Laden Beispiel", "A present");
		note("Example Shop", "A book");
		String before = "2031-03-02: Giro 12.00\n2031-03-05: Giro 7.00\n2031-03-09: Giro 5.00";
		assertEquals(before, payments());
		TLObject corrected = corrected(first, AMOUNT);
		assertEquals("It reads these entries otherwise: Amount of a line. 2 documents were read with the former parser. None of them changes by itself. "
			+ "2 have other amounts, accounts, units or lines: they stay as booked and become open items, where somebody decides.",
			english(root(), "p -> scriniariusParserReplacement($p)['text']", corrected));
		assertEquals("umsaetze.csv | Amount of a line (row 1) | 12.00 | 250.50 | Asks before it is booked again\numsaetze.csv | Amount of a line (row 1) | 7.00 | 80.00 | Asks before it is booked again",
			changes(false, corrected));
		assertContains("| Fragt, bevor neu gebucht wird", changes(true, corrected));
		assertEquals(0, asking());

		set(root(), corrected, "active");
		await("They ask.", () -> asking() == 2);
		assertEquals(before, payments());
		assertEquals("booked", state(first));
		assertEquals("Nordlicht:Umsatzliste", reader(first));
		assertContains("Other amounts, accounts, units or lines", kept(_anna, second));
		assertEquals("[Amount of a line (row 1): 7.00 -> 80.00]", differences(second));
		assertContains("ERROR_PARSER_KEPT__TYPE", failure(() -> change(root(), "p -> $p.delete()", former)));
		assertEquals("The document is booked again as the parser in use reads it. What only this document has brought and is read differently now is taken back.", question(_anna, first));
		String question = question(_anna, second);
		assertContains("These payments are lost, with all that somebody has added or changed:\nMar 5, 2031, Laden Beispiel, 7.00 € (Notes)", question);
		assertFalse("Its amount is the same.", question.contains("Example Shop"));
		assertContains("Diese Zahlungen gehen verloren, mit allem, was jemand ergänzt oder geändert hat:\n05.03.2031, Laden Beispiel, 7,00 € (Notizen)",
			(String) german(_anna, "d -> scriniariusBookAgainQuestion($d)", second));
		assertContains("ERROR_NO_WRITE_ACCESS", failure(() -> change(_ben, "d -> scriniariusBookAgain($d)", first)));
		assertContains("may not change", failure(() -> change(_ben, "d -> scriniariusLeaveAsBooked($d)", first)));
		failure(() -> change(_ben, "d -> before -> now -> scriniariusFollowReading($d, $before, $now)", first,
			eval(root(), "d -> scriniariusReadBankDocument($d)", first), eval(root(), "d -> scriniariusReadBankDocument($d)", second)));
		assertEquals("2031-03-02", eval(root(), "d -> dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#documentDate`))", first));
		assertNull(question(_ben, first));
		assertEquals(before, payments());
		assertEquals(2, asking());

		change(_anna, "d -> scriniariusBookAgain($d)", first);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro 7.00\n2031-03-09: Giro 5.00", payments());
		assertEquals("Nordlicht:Umsatzliste-2", reader(first));
		assertEquals("booked", state(first));
		assertNull(kept(_anna, first));
		assertTrue(failure(() -> change(_anna, "d -> scriniariusBookAgain($d)", first)).contains("ERROR_NOT_BOOKED_AGAIN"));
		change(_anna, "d -> scriniariusLeaveAsBooked($d)", second);
		assertEquals(0, asking());
		assertContains("somebody has decided to leave it", kept(_anna, second));
		assertContains("is not asked", failure(() -> change(_anna, "d -> scriniariusLeaveAsBooked($d)", first)));
		assertNull(kept(_anna, first));

		// Who has it read again is asked again. Nothing else happens.
		readAgain(_anna, second);
		await("It asks.", () -> asking() == 1);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro 7.00\n2031-03-09: Giro 5.00", payments());
		assertEquals("booked", state(second));

		// The former parser is in use again: nothing is to be decided about what it has read, but about the other one.
		set(root(), former, "active");
		await("The other one asks.", () -> kept(_anna, first) != null);
		assertNull(kept(_anna, second));
		assertEquals(1, asking());
		change(_anna, "d -> scriniariusBookAgain($d)", first);
		assertEquals(before, payments());
		assertEquals("A present", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Laden Beispiel")));

		set(root(), corrected, "active");
		await("Both ask.", () -> asking() == 2);
		change(_anna, "d -> scriniariusBookAgain($d)", second);
		assertEquals("2031-03-02: Giro 12.00\n2031-03-05: Giro 80.00\n2031-03-09: Giro 5.00", payments());
		assertNull("What the question has said.", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Laden Beispiel")));
		assertEquals("A book", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Example Shop")));
		change(_anna, "d -> $d.delete()", first);
		assertEquals(0, asking());
		change(root(), "p -> $p.delete()", former);
	}

	/** How many documents ask whether they are booked again. */
	private int asking() {
		HistoryUtils.updateSessionRevision();
		return ((Number) eval(_anna, "area -> scriniariusOpenItems($area).filter(i -> $i['kind'] == 'readDifferently').size()", _area)).intValue();
	}

	private static String question(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return (String) english(person, "d -> scriniariusBookAgainQuestion($d)", document);
	}

	private String differences(TLObject document) {
		return String.valueOf(english(_anna, """
			d -> scriniariusReadDifferences($d).map(c -> $c.get(`scriniarius:ParserChange#entry`) + ": " + $c.get(`scriniarius:ParserChange#before`) + " -> " + $c.get(`scriniarius:ParserChange#after`)).toList()""",
			document));
	}

	private static TLObject sample(TLObject parser) {
		return (TLObject) eval(root(), "p -> $p.get(`scriniarius:Parser#sample`)", parser);
	}

	private static String parserStateOf(TLObject parser) {
		return (String) eval(root(), "p -> $p.get(`scriniarius:Parser#state`).get(`tl.model:TLClassifier#name`)", parser);
	}

	/** Saves the correction of an entry. */
	private TLObject corrected(TLObject document, String entries) {
		assertContains("Saved", parser("saveCorrection", _anna, document, entries, null));
		return (TLObject) progress(root(), document).get("parser");
	}

	/** A correction is undone by releasing the former parser again: that is the only one in use then, and the documents follow back. */
	public void testFormerParserAgain() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject january = sample(former);
		TLObject february = later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Kauf"));
		TLObject corrected = corrected(january, PAYMENT_DAY);
		set(root(), corrected, "active");
		await("They follow.", () -> payments().equals("2031-01-07: Artificial Fund 300.00 (30)\n2031-02-07: Artificial Fund 100.00 (10)"));
		// Confirmed for the corrected one only.
		TLObject march = later(_anna, _area, purchase("03", "5", "50,00", "Auftragsart|Tausch"));
		change(root(), "d -> scriniariusReleaseKind($d)", march);
		await("It is booked.", () -> "booked".equals(state(march)));
		change(_anna, "p -> $p.set(`scriniarius:Payment#date`, dateFormat('yyyy-MM-dd').parse('2031-02-09'))",
			eval(root(), "all(`scriniarius:Payment`).filter(p -> dateFormat('MM').format($p.get(`scriniarius:Payment#date`)) == '02').singleElement()"));
		_asked.clear();

		for (TLObject parser : List.of(former, corrected)) {
			String type = parser == former ? "Nordlicht:Kauf" : "Nordlicht:Kauf-2";
			String day = parser == former ? "05" : "07";
			set(root(), parser, "active");
			assertEquals("off", parserStateOf(parser == former ? corrected : former));
			await("All follow.", () -> List.of(january, february, march).stream().allMatch(d -> type.equals(reader(d))));
			assertEquals("2031-01-" + day + ": Artificial Fund 300.00 (30)\n2031-02-09: Artificial Fund 100.00 (10)\n2031-03-" + day + ": Artificial Fund 50.00 (5)", payments());
			String month = parser == former ? "04" : "05";
			TLObject next = later(_anna, _area, purchase(month, "5", "50,00", "Auftragsart|Tausch"));
			assertEquals("booked", state(next));
			assertEquals(type, reader(next));
			change(_anna, "d -> $d.delete()", next);
		}
		assertEquals("The language model was not asked for a parser.", List.of(), _asked);
	}

	private static BinaryData exported(String more, String... lines) {
		String text = "Umsatzliste Nordlicht\nKonto;" + ArtificialBank.IBAN + "\n" + more + "\nBuchung;Name;Zweck;Euro\n" + String.join("\n", lines) + "\n";
		return BinaryDataFactory.createBinaryData(text.getBytes(StandardCharsets.ISO_8859_1), "text/csv", "umsaetze.csv");
	}

	/** The parser for exports, released with the document. */
	private TLObject exports(BinaryData file, String script) throws Exception {
		TLObject document = read(_anna, _area, file);
		TLObject parser = written(document, ArtificialBank.answer("Nordlicht:Umsatzliste", ArtificialBank.EXPORT_SIGNATURE, script));
		assertNotNull(text(root(), document) + rounds(root(), document), parser);
		set(root(), parser, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		return parser;
	}

	/** A document that overlaps with one that has still to follow would not be recognized: its lines would be booked twice. */
	public void testFollowFirst() throws Exception {
		giro(ArtificialBank.IBAN);
		// The day of the line is taken from the wrong column.
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50", "05.03.2031;Laden Beispiel;12.03.2031;-80,00"),
			ArtificialBank.EXPORT_SCRIPT.replace("lines.day: $row[\"Buchung\"]", "lines.day: $row[\"Zweck\"]"));
		TLObject failed = later(_anna, _area, exported("Vermerk;Abgleich\n", "05.03.2031;Laden Beispiel;12.03.2031;-80,00", "07.03.2031;Example Shop;13.03.2031;-20,00"));
		assertTrue(state(failed), state(failed).startsWith("failed: New texts"));
		TLObject corrected = corrected(sample(former), "lines.day: $row[\"Buchung\"]");
		stopReading();
		set(root(), corrected, "active");
		change(root(), "d -> p -> scriniariusReadAgain($d)", failed, corrected);
		TLObject overlapping = (TLObject) change(_anna, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", _area,
			exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50", "05.03.2031;Laden Beispiel;12.03.2031;-80,00", "09.03.2031;Example Shop;14.03.2031;-9,00"));
		startReading();
		awaitRead();
		await("It follows.", () -> "Nordlicht:Umsatzliste-2".equals(reader(sample(former))));
		assertEquals("booked", state(overlapping));
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro -80.00\n2031-03-09: Giro -9.00", payments());
	}

	private TLObject portfolio(String name, String number) {
		return (TLObject) change(_anna, """
			area -> name -> number -> {
			  dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, $name);
			  scriniariusSetPortfolio($dossier, $number);
			  $dossier;
			}""", _area, name, number);
	}

	private static String kept(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return (String) english(person, "d -> scriniariusKeptReason($d)", document);
	}

	/** With another IBAN, the bookings are to go to the other account. */
	public void testCorrectedAccount() throws Exception {
		giro(ArtificialBank.IBAN);
		change(_anna, """
			area -> iban -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Savings"), "EUR", true, [], $iban)""", _area, BankSamples.IBAN);
		String both = "Referenzkonto;" + BankSamples.IBAN + "\n";
		TLObject former = exports(exported(both, "02.03.2031;Beispiel Werke;Lohn;250,50", "05.03.2031;Laden Beispiel;Schuhe;-80,00"), ArtificialBank.EXPORT_SCRIPT.replace("\"Konto\"", "\"Referenzkonto\""));
		TLObject first = sample(former);
		TLObject second = later(_anna, _area, exported(both, "06.04.2031;Example Shop;Hat;-20,00"));
		String before = "2031-03-02: Savings 250.50\n2031-03-05: Savings -80.00\n2031-04-06: Savings -20.00";
		assertEquals(before, payments());
		note("Example Shop", "A present");

		TLObject corrected = corrected(first, "iban: $doc.bankTextBeside(\"Konto\")");
		set(root(), corrected, "active");
		await("They ask.", () -> asking() == 2);
		assertEquals(before, payments());
		assertNull("Only who may see the document.", kept(_ben, second));
		assertContains("Example Shop, -20.00 € (Notes)", question(_anna, second));
		change(_anna, "d -> scriniariusBookAgain($d)", first);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro -80.00\n2031-04-06: Savings -20.00", payments());
		assertEquals("booked", state(first));
		String dossiers = "d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).toList()";
		assertEquals("The dossier follows, too.", "[Giro]", String.valueOf(eval(root(), dossiers, first)));
		change(_anna, "d -> scriniariusLeaveAsBooked($d)", second);

		set(root(), former, "active");
		await("The one that was booked again asks.", () -> asking() == 1);
		assertNull(kept(_anna, second));
		change(_anna, "d -> scriniariusBookAgain($d)", first);
		assertEquals(before, payments());
		assertEquals("[Savings]", String.valueOf(eval(root(), dossiers, first)));
		assertEquals("A present", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Example Shop")));
	}

	/** The same for the number of the portfolio. */
	public void testCorrectedPortfolio() throws Exception {
		portfolio("Shared", "88 654321");
		TLObject former = purchases("Unterdepot|88 654321", ArtificialBank.PURCHASE_SCRIPT.replace("\"Depotnummer\"", "\"Unterdepot\""));
		TLObject first = sample(former);
		TLObject second = later(_anna, _area, purchase("02", "10", "100,00", "Auftragsart|Kauf", "Unterdepot|88 654321"));
		assertEquals("booked", state(second));
		change(_anna, "p -> d -> $p.set(`scriniarius:Payment#dossiers`, [$d.container()])",
			eval(root(), "all(`scriniarius:Payment`).filter(p -> dateFormat('MM').format($p.get(`scriniarius:Payment#date`)) == '02').singleElement()"), house());
		TLObject corrected = corrected(first, "portfolio: $doc.bankTextBeside(\"Depotnummer\")");
		String portfolio = "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:SecuritiesDocument#portfolio`).get(`scriniarius:Dossier#name`)";
		String portfolios = """
			all(`scriniarius:Posting`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).map(x -> $x.get(`scriniarius:Posting#account`).container().get(`scriniarius:Dossier#parent`).get(`scriniarius:Dossier#name`)).sort()""";
		set(root(), corrected, "active");
		await("They ask.", () -> asking() == 2);
		assertEquals("[Shared, Shared]", String.valueOf(eval(root(), portfolios)));
		assertContains("(Dossiers)", question(_anna, second));
		assertFalse(question(_anna, first).contains("("));
		change(_anna, "d -> scriniariusBookAgain($d)", first);
		assertEquals("Portfolio", eval(root(), portfolio, first));
		assertEquals("Shared", eval(root(), portfolio, second));
		assertEquals("[Portfolio, Shared]", String.valueOf(eval(root(), portfolios)));
		assertEquals("booked", state(first));
		assertEquals("Nordlicht:Kauf", reader(second));
		change(_anna, "d -> scriniariusBookAgain($d)", second);
		assertEquals("[Portfolio, Portfolio]", String.valueOf(eval(root(), portfolios)));

		set(root(), former, "active");
		await("They ask.", () -> asking() == 2);
		change(_anna, "l -> $l.foreach(d -> scriniariusBookAgain($d))", List.of(first, second));
		assertEquals("[Shared, Shared]", String.valueOf(eval(root(), portfolios)));
		assertEquals(2, count("Payment"));
	}

	/** Whatever a person has added to a payment that goes is named before. */
	public void testNothingIsLost() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject house = house();
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;12,00;250,50"),
			ArtificialBank.EXPORT_SCRIPT.replace("lines.amount: $row[\"Euro\"]", "lines.amount: $row[\"Zweck\"]").replace("lines.purpose: $row[\"Zweck\"]", "lines.purpose: $row[\"Name\"]"));
		Map<String, String> additions = new LinkedHashMap<>();
		additions.put("Untouched", "p -> d -> h -> null");
		additions.put("Notes", "p -> d -> h -> $p.set(`scriniarius:Payment#notes`, 'For the garden')");
		additions.put("Dossier", "p -> d -> h -> $p.set(`scriniarius:Payment#dossiers`, [$h.container()])");
		additions.put("Payee", "p -> d -> h -> $p.set(`scriniarius:Payment#payee`, 'My payee')");
		additions.put("Purpose", "p -> d -> h -> $p.set(`scriniarius:Payment#purpose`, 'My purpose')");
		additions.put("Day", "p -> d -> h -> $p.set(`scriniarius:Payment#date`, dateFormat('yyyy-MM-dd').parse('2031-09-09'))");
		additions.put("Invoice", "p -> d -> h -> $p.set(`scriniarius:Payment#invoice`, $d)");
		additions.put("Rejected", "p -> d -> h -> $p.set(`scriniarius:Payment#notInvoices`, [$d])");
		additions.put("Once", "p -> d -> h -> $p.set(`scriniarius:Payment#onlyOnce`, [$h.container()])");
		additions.put("Assigned", "p -> d -> h -> scriniariusAssignPayment($p, $h)");
		TLObject invoice = sample(former);
		Map<String, TLObject> documents = new LinkedHashMap<>();
		int n = 20;
		for (Map.Entry<String, String> addition : additions.entrySet()) {
			TLObject document = later(_anna, _area, exported("", "03.04.2031;" + addition.getKey() + ";" + ++n + ",00;" + (100 + n) + ",50"));
			assertEquals("booked", state(document));
			TLObject payment = payment(addition.getKey());
			change(_anna, addition.getValue(), payment, invoice, house);
			documents.put(addition.getKey(), document);
		}
		awaitRead();
		HistoryUtils.updateSessionRevision();
		TLObject corrected = corrected(documents.get("Untouched"), "lines.amount: $row[\"Euro\"]");
		set(root(), corrected, "active");
		await("They ask.", () -> asking() == 11);
		assertEquals(books(), 11, count("Payment"));
		Map<String, String> named = new HashMap<>(Map.of("Notes", "Notes", "Dossier", "Dossiers", "Invoice", "Invoice", "Assigned", "Assignment", "Rejected", "Decision", "Once", "Decision"));
		List.of("Payee", "Purpose", "Day").forEach(addition -> named.put(addition, "Changed day, payee or purpose"));
		documents.forEach((addition, document) -> {
			String question = question(_anna, document);
			assertEquals(question, !addition.equals("Untouched"), question.contains("(" + named.get(addition) + ")"));
		});
		change(_anna, "l -> $l.foreach(d -> scriniariusBookAgain($d))", List.copyOf(documents.values()));
		assertEquals(books(), 11, count("Payment"));
		assertEquals("The one nobody has decided about.", 1, asking());
		assertEquals(10, payments().lines().filter(line -> line.endsWith(".50")).count());
	}

	/** Takes the purpose for the amount and the name for the purpose. */
	private static final String WRONG_AMOUNT = ArtificialBank.EXPORT_SCRIPT.replace("lines.amount: $row[\"Euro\"]", "lines.amount: $row[\"Zweck\"]")
		.replace("lines.purpose: $row[\"Zweck\"]", "lines.purpose: $row[\"Name\"]");

	private static final String AMOUNT = "lines.amount: $row[\"Euro\"]";

	private void note(String counterparty, String notes) {
		change(_anna, "p -> n -> $p.set(`scriniarius:Payment#notes`, $n)", payment(counterparty), notes);
	}

	private static void readAgain(Person person, TLObject... documents) {
		change(person, "documents -> scriniariusReadAgainAll($documents)", List.of(documents));
	}

	private static String onPayments(String script) {
		HistoryUtils.updateSessionRevision();
		return String.valueOf(eval(root(), "all(`scriniarius:Payment`).sort(comparator(p -> $p.get(`scriniarius:Payment#date`))).map(" + script + ").toList()"));
	}

	/** Days and texts change where they are booked. What a person has added, assigned or changed stays, also if several documents state the same. */
	public void testFollowsInPlace() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject house = house();
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50", "05.03.2031;Laden Beispiel;12.03.2031;-80,00"),
			ArtificialBank.EXPORT_SCRIPT.replace("lines.day: $row[\"Buchung\"]", "lines.day: $row[\"Zweck\"]").replace("lines.purpose: $row[\"Zweck\"]", "lines.purpose: $row[\"Name\"]"));
		TLObject first = sample(former);
		TLObject second = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;12.03.2031;-80,00", "07.03.2031;Example Shop;13.03.2031;-20,00"));
		assertEquals("booked", state(second));
		note("Laden Beispiel", "A present");
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Laden Beispiel"), house);
		change(_anna, "p -> d -> $p.set(`scriniarius:Payment#invoice`, $d)", payment("Beispiel Werke"), second);
		// Both documents state this line.
		change(_anna, "p -> d -> $p.set(`scriniarius:Payment#invoice`, $d)", payment("Laden Beispiel"), first);
		change(_anna, "p -> $p..set(`scriniarius:Payment#date`, dateFormat('yyyy-MM-dd').parse('2031-03-20'))..set(`scriniarius:Payment#purpose`, 'My purpose')", payment("Example Shop"));
		String shown = """
			p -> dateFormat("dd").format($p.get(`scriniarius:Payment#date`)) + " " + $p.get(`scriniarius:Payment#payee`) + " " + $p.get(`scriniarius:Payment#purpose`) + " " + $p.get(`scriniarius:Payment#notes`)
			  + " " + ($p.get(`scriniarius:Payment#invoice`) != null) + " " + $p.get(`scriniarius:Payment#postings`).size()""";
		String identity = "p -> $p.objectKey()";
		String before = onPayments(shown);
		assertEquals("[11 Beispiel Werke Beispiel Werke  true 1, 12 Laden Beispiel Laden Beispiel A present true 2, 20 Example Shop My purpose  false 1]", before);
		String payments = onPayments(identity);

		TLObject corrected = corrected(first, "lines.day: $row[\"Buchung\"]\nlines.purpose: $row[\"Zweck\"]");
		assertContains("2 of them change by themselves", (String) english(root(), "p -> scriniariusParserReplacement($p)['text']", corrected));
		set(root(), corrected, "active");
		await("They follow.", () -> List.of(first, second).stream().allMatch(d -> "Nordlicht:Umsatzliste-2".equals(reader(d))));
		assertEquals("[02 Beispiel Werke 11.03.2031  true 1, 05 Laden Beispiel 12.03.2031 A present true 2, 20 Example Shop My purpose  false 1]", onPayments(shown));
		assertEquals("None was made or deleted.", payments, onPayments(identity));
		assertEquals(0, asking());
		// Nothing of the former reading is left: an export with the same lines finds them.
		later(_anna, _area, exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50", "07.03.2031;Example Shop;13.03.2031;-20,00"));
		assertEquals(payments, onPayments(identity));

		set(root(), former, "active");
		await("They follow back.", () -> List.of(first, second).stream().allMatch(d -> "Nordlicht:Umsatzliste".equals(reader(d))));
		awaitRead();
		assertEquals(before, onPayments(shown));
		assertEquals(payments, onPayments(identity));
	}

	/** If another document says something else, the payment stays, and the form alone follows. */
	public void testStatedOtherwise() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "05.03.2031;Laden Beispiel;Schuhe;-80,00"), ArtificialBank.EXPORT_SCRIPT);
		assertEquals("booked", state(later(_anna, _area, xml(camt("053", "1000.00", line("05.03.", "Laden Beispiel", "Schuhe", "-80.00")).withAccount(ArtificialCamt.iban(ArtificialBank.IBAN))))));
		String purposes = "p -> $p.get(`scriniarius:Payment#purpose`)";
		set(root(), corrected(sample(former), "lines.purpose: $row[\"Name\"]"), "active");
		await("It follows.", () -> "Nordlicht:Umsatzliste-2".equals(reader(sample(former))));
		assertEquals("[Schuhe]", onPayments(purposes));
		assertEquals("[Laden Beispiel]", String.valueOf(eval(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).map(l -> $l.get(`scriniarius:DocumentLine#purpose`)).toList()",
			sample(former))));
	}

	/** Exports that overlap are decided about one after the other. Until the last one is booked again, a line is there twice, and the question says so. */
	public void testOverlappingAsked() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;12,00;250,50", "05.03.2031;Laden Beispiel;7,00;80,00"), WRONG_AMOUNT);
		TLObject first = sample(former);
		TLObject second = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;7,00;80,00", "09.03.2031;Example Shop;6,00;9,00"));
		assertEquals("2031-03-02: Giro 12.00\n2031-03-05: Giro 7.00\n2031-03-09: Giro 6.00", payments());
		note("Laden Beispiel", "A present");
		set(root(), corrected(first, AMOUNT), "active");
		await("Both ask.", () -> asking() == 2);
		// One that is added meanwhile waits for none of them.
		TLObject overlapping = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;7,00;80,00", "10.03.2031;Example Housing;5,00;600,00"));
		assertEquals("booked", state(overlapping));
		assertEquals("2031-03-02: Giro 12.00\n2031-03-05: Giro 7.00\n2031-03-05: Giro 80.00\n2031-03-09: Giro 6.00\n2031-03-10: Giro 600.00", payments());

		String question = question(_anna, first);
		assertContains("a line may be booked twice until they are booked again, too:\n", question);
		assertFalse("The other one still states it.", question.contains("Notes"));
		change(_anna, "d -> scriniariusBookAgain($d)", first);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro 7.00\n2031-03-05: Giro 80.00\n2031-03-09: Giro 6.00\n2031-03-10: Giro 600.00", payments());
		assertEquals(1, asking());

		question = question(_anna, second);
		assertFalse(question, question.contains("twice"));
		assertContains("7.00 € (Notes)", question);
		change(_anna, "d -> scriniariusBookAgain($d)", second);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro 80.00\n2031-03-09: Giro 9.00\n2031-03-10: Giro 600.00", payments());
		assertEquals(0, asking());
	}

	/** A line more or less is nothing that changes by itself. */
	public void testOtherNumberOfLines() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject document = read(_anna, _area, exported("", "02.03.2031;Beispiel Werke;Lohn;250,50", "05.03.2031;Laden Beispiel;Schuhe;-80,00"));
		TLObject former = draft(document, "Nordlicht:Umsatzliste", ArtificialBank.EXPORT_SIGNATURE,
			ArtificialBank.OLD_EXPORT_SCRIPT.replace(".bankNumberRows(false)", ".bankNumberRows(false).filter(row -> $row[\"Zweck\"] != \"Schuhe\")"), null);
		set(root(), former, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		assertEquals("2031-03-02: Giro 250.50", payments());
		note("Beispiel Werke", "A present");
		TLObject corrected = draft(document, "Nordlicht:Umsatzliste-2", ArtificialBank.EXPORT_SIGNATURE, ArtificialBank.EXPORT_SCRIPT, "accountExport");
		change(root(), "p -> q -> $p.set(`scriniarius:Parser#replaces`, $q)", corrected, former);
		set(root(), corrected, "active");
		await("It asks.", () -> asking() == 1);
		assertEquals("2031-03-02: Giro 250.50", payments());
		assertFalse("It stays.", question(_anna, document).contains("Notes"));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro -80.00", payments());
		assertEquals("A present", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Beispiel Werke")));
		note("Laden Beispiel", "A book");

		set(root(), former, "active");
		await("It asks.", () -> asking() == 1);
		change(_anna, "d -> scriniariusLeaveAsBooked($d)", document);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro -80.00", payments());
		readAgain(_anna, document);
		await("It asks.", () -> asking() == 1);
		assertContains("Laden Beispiel, -80.00 € (Notes)", question(_anna, document));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-03-02: Giro 250.50", payments());
		assertEquals("[A present]", onPayments("p -> $p.get(`scriniarius:Payment#notes`)"));
	}

	/** One the new parser does not read stays and is no open item. Read again, it has failed as any other document, and stays booked. */
	public void testKeptNotRead() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50"), ArtificialBank.EXPORT_SCRIPT);
		TLObject corrected = corrected(sample(former), "lines.day: $row[\"Zweck\"]");
		TLObject unread = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;Schuhe;80,00"));
		assertEquals("booked", state(unread));
		set(root(), corrected, "active");
		await("It stays.", () -> kept(_anna, unread) != null);
		assertEquals("The new parser does not read it completely.", kept(_anna, unread));
		assertEquals(0, asking());
		assertEquals("booked", state(unread));
		readAgain(_anna, unread);
		await("It has failed.", () -> state(unread).startsWith("failed"));
		awaitRead();
		assertEquals("2031-03-05: Giro 80.00\n2031-03-11: Giro 250.50", payments());
		assertEquals("Nordlicht:Umsatzliste", reader(unread));
		set(root(), former, "active");
		await("It is read by its own one.", () -> "booked".equals(state(unread)) && kept(_anna, unread) == null);
		await("The other one follows.", () -> payments().equals("2031-03-02: Giro 250.50\n2031-03-05: Giro 80.00"));
	}

	/** One nobody has confirmed is not tried again by itself. Once it was read again and confirmed, it follows by the same rule. */
	public void testKeptUnconfirmed() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;12,00;250,50"), WRONG_AMOUNT);
		TLObject unconfirmed = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;7,00;-80,00"));
		note("Laden Beispiel", "A present");
		set(root(), corrected(sample(former), AMOUNT), "active");
		await("It stays.", () -> kept(_anna, unconfirmed) != null && asking() == 1);
		assertContains("no confirmed document of the new parser has", kept(_anna, unconfirmed));
		TLObject negative = later(_anna, _area, exported("", "07.03.2031;Example Shop;5,00;-9,00"));
		assertTrue(state(negative), state(negative).startsWith("failed"));
		change(root(), "d -> scriniariusReleaseKind($d)", negative);
		await("It is booked.", () -> "booked".equals(state(negative)));
		awaitRead();
		String before = "2031-03-02: Giro 12.00\n2031-03-05: Giro 7.00\n2031-03-07: Giro -9.00";
		assertEquals(before, payments());
		assertContains("no confirmed document", kept(_anna, unconfirmed));
		readAgain(_anna, unconfirmed);
		await("It asks.", () -> asking() == 2);
		assertEquals(before, payments());
		assertContains("(Notes)", question(_anna, unconfirmed));
		change(_anna, "d -> scriniariusBookAgain($d)", unconfirmed);
		assertEquals("2031-03-02: Giro 12.00\n2031-03-05: Giro -80.00\n2031-03-07: Giro -9.00", payments());
	}

	/** The confirmation itself goes by the same rule. */
	public void testKeptConfirmed() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;12,00;250,50"), WRONG_AMOUNT);
		TLObject unconfirmed = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;7,00;-80,00"));
		note("Laden Beispiel", "A present");
		set(root(), corrected(sample(former), AMOUNT), "active");
		await("It stays.", () -> kept(_anna, unconfirmed) != null);
		readAgain(_anna, unconfirmed);
		await("It is to be confirmed.", () -> state(unconfirmed).startsWith("failed"));
		assertEquals("2031-03-02: Giro 12.00\n2031-03-05: Giro 7.00", payments());
		change(root(), "d -> scriniariusReleaseKind($d)", unconfirmed);
		await("It asks.", () -> asking() == 2);
		assertEquals("booked", state(unconfirmed));
		assertEquals("2031-03-02: Giro 12.00\n2031-03-05: Giro 7.00", payments());
		assertEquals("[null, A present]", onPayments("p -> $p.get(`scriniarius:Payment#notes`)"));
	}

	/** Days alone follow as soon as the document is confirmed for the new parser. */
	public void testFollowsConfirmed() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50"), ArtificialBank.EXPORT_SCRIPT.replace("lines.day: $row[\"Buchung\"]", "lines.day: $row[\"Zweck\"]"));
		TLObject other = later(_anna, _area, exported("Vermerk;Abgleich\n", "05.03.2031;Laden Beispiel;12.03.2031;-80,00"));
		change(root(), "d -> scriniariusReleaseKind($d)", other);
		await("It is booked.", () -> "booked".equals(state(other)));
		note("Laden Beispiel", "A present");
		String identity = onPayments("p -> $p.objectKey()");
		// What was confirmed does not count for other rows.
		TLObject corrected = corrected(sample(former), "lines: $doc.bankRows([\"Buchung\", \"Name\", \"Euro\", \"Zweck\"])\nlines.day: $row[\"Buchung\"]");
		set(root(), corrected, "active");
		await("It stays.", () -> kept(_anna, other) != null);
		assertContains("no confirmed document", kept(_anna, other));
		await("The other one follows.", () -> "2031-03-02: Giro 250.50\n2031-03-12: Giro -80.00".equals(payments()));
		readAgain(_anna, other);
		await("It is to be confirmed.", () -> state(other).startsWith("failed"));
		assertEquals("2031-03-02: Giro 250.50\n2031-03-12: Giro -80.00", payments());
		change(root(), "d -> scriniariusReleaseKind($d)", other);
		await("It follows.", () -> "booked".equals(state(other)) && "Nordlicht:Umsatzliste-2".equals(reader(other)));
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro -80.00", payments());
		assertEquals(identity, onPayments("p -> $p.objectKey()"));
		assertEquals("A present", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Laden Beispiel")));
		assertNull(kept(_anna, other));
		assertEquals(0, asking());
	}

	/** Two copies of a settlement are one payment, which follows once both say the same. */
	public void testCopiesFollow() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject first = sample(former);
		TLObject second = later(_anna, _area, purchase("01", "30", "300,00", "Auftragsart|Kauf", "Blatt|2"));
		change(root(), "d -> if(scriniariusCanReleaseKind($d), scriniariusReleaseKind($d))", second);
		await("It is booked.", () -> "booked".equals(state(second)));
		assertEquals("2031-01-05: Artificial Fund 300.00 (30)", payments());
		change(_anna, "p -> $p.set(`scriniarius:Payment#notes`, 'A present')", eval(root(), "all(`scriniarius:Payment`).singleElement()"));
		String identity = onPayments("p -> $p.objectKey()");
		set(root(), corrected(first, PAYMENT_DAY), "active");
		await("They follow.", () -> List.of(first, second).stream().allMatch(d -> "Nordlicht:Kauf-2".equals(reader(d))));
		assertEquals("2031-01-07: Artificial Fund 300.00 (30)", payments());
		assertEquals("[A present]", onPayments("p -> $p.get(`scriniarius:Payment#notes`)"));
		assertEquals(identity, onPayments("p -> $p.objectKey()"));
	}

	/** A parser that takes the units from the wrong row, and the value and the sum with it. The fee is right. */
	private static final String WRONG_UNITS = ArtificialBank.PURCHASE_SCRIPT.replace("\"Anzahl\"", "\"Vormals\"").replace("price: $doc.bankTextBeside(\"Kurs\")\n", "");

	private static final String UNITS = "quantity: $doc.bankTextBeside(\"Anzahl\")\nprice: $doc.bankTextBeside(\"Kurs\")";

	private static final String NOTES = "p -> $p.get(`scriniarius:Payment#notes`)";

	private static final String IDENTITY = "p -> $p.objectKey()";

	private static BinaryData withFee(String month, String quantity, String former, String gross, String net) {
		return ArtificialBank.purchase(month, quantity, "10,00", "Vormals|" + former + " Stück", "Kurswert|" + gross + " EUR", "Provision|5,00 EUR", "Zu Ihren Lasten|" + net + " EUR");
	}

	private TLObject withFees(String script) throws Exception {
		giro(ArtificialBank.IBAN);
		portfolio();
		TLObject first = read(_anna, _area, withFee("01", "30", "12", "300,00", "305,00"));
		TLObject parser = written(first, ArtificialBank.answer("Nordlicht:Kauf", ArtificialBank.PURCHASE_SIGNATURE, script));
		assertNotNull(text(root(), first) + rounds(root(), first), parser);
		set(root(), parser, "active");
		await("It is booked.", () -> "booked".equals(state(first)));
		return parser;
	}

	/** Other units ask. If it is the same settlement, its payment is changed and no other one is made, so that nothing a person has added goes. */
	public void testSettlementBookedAgain() throws Exception {
		TLObject former = withFees(WRONG_UNITS);
		TLObject document = sample(former);
		assertEquals("2031-01-07: Artificial Fund 300.00 (12), Gebühren 5.00", payments());
		change(_anna, "p -> d -> $p..set(`scriniarius:Payment#notes`, 'A present')..set(`scriniarius:Payment#payee`, 'My fund')..set(`scriniarius:Payment#dossiers`, [$d.container()])",
			eval(root(), "all(`scriniarius:Payment`).singleElement()"), house());
		String identity = onPayments(IDENTITY);
		set(root(), corrected(document, UNITS), "active");
		await("It asks.", () -> asking() == 1);
		assertEquals("2031-01-07: Artificial Fund 300.00 (12), Gebühren 5.00", payments());
		assertContains("quantity: 12 -> 30", differences(document).toLowerCase(Locale.ROOT).replaceAll("number of units|units", "quantity"));

		String question = question(_anna, document);
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-01-07: Artificial Fund 300.00 (30), Gebühren 5.00", payments());
		assertEquals("What goes has to be named: " + question, "[A present]", onPayments(NOTES));
		assertFalse(question, question.contains("Notes"));
		assertEquals(identity, onPayments(IDENTITY));
		assertEquals("[My fund 1]", onPayments("p -> $p.get(`scriniarius:Payment#payee`) + ' ' + $p.get(`scriniarius:Payment#dossiers`).size()"));
		assertEquals("booked", state(document));

		// The same the other way round, with the money in the payment.
		later(_anna, _area, xml(camt("053", "1000.00", line("07.01.", "Nordlicht Testbank", "Artificial Fund", "-305.00")).withAccount(ArtificialCamt.iban(ArtificialBank.IBAN))));
		assertContains("Giro -305.00", payments());
		assertEquals("[A present]", onPayments(NOTES));
		assertEquals("[My fund]", onPayments("p -> $p.get(`scriniarius:Payment#payee`)"));
		identity = onPayments(IDENTITY);
		set(root(), former, "active");
		await("It asks.", () -> asking() == 1);
		assertFalse(question(_anna, document).contains("Notes"));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertContains("Artificial Fund 300.00 (12)", payments());
		assertContains("Giro -305.00", payments());
		assertEquals("[A present]", onPayments(NOTES));
		assertEquals(identity, onPayments(IDENTITY));
	}

	/** Two copies of a settlement with wrong units: the payment is there once when both are booked again, and the question says what goes. */
	public void testCopiesBookedAgain() throws Exception {
		TLObject former = withFees(WRONG_UNITS);
		TLObject first = sample(former);
		TLObject second = later(_anna, _area, ArtificialBank.purchase("01", "30", "10,00", "Vormals|12 Stück", "Kurswert|300,00 EUR", "Provision|5,00 EUR", "Zu Ihren Lasten|305,00 EUR", "Blatt|2"));
		change(root(), "d -> if(scriniariusCanReleaseKind($d), scriniariusReleaseKind($d))", second);
		await("It is booked.", () -> "booked".equals(state(second)));
		assertEquals("2031-01-07: Artificial Fund 300.00 (12), Gebühren 5.00", payments());
		change(_anna, "p -> $p.set(`scriniarius:Payment#notes`, 'A present')", eval(root(), "all(`scriniarius:Payment`).singleElement()"));
		set(root(), corrected(first, UNITS), "active");
		await("They ask.", () -> asking() == 2);
		String question = question(_anna, first);
		assertContains("may be booked twice until", question);
		assertFalse(question, question.contains("Notes"));
		change(_anna, "d -> scriniariusBookAgain($d)", first);
		assertEquals("2031-01-07: Artificial Fund 300.00 (12), Gebühren 5.00\n2031-01-07: Artificial Fund 300.00 (30), Gebühren 5.00", payments());
		assertContains("(Notes)", question(_anna, second));
		change(_anna, "d -> scriniariusBookAgain($d)", second);
		assertEquals("2031-01-07: Artificial Fund 300.00 (30), Gebühren 5.00", payments());
		assertEquals(0, asking());
	}

	/** The statement parser of the application, that reads 10 too much in the first of two lines and too little in the second one, which no sum tells. Both amounts are printed elsewhere. */
	private static String shifted() throws IOException {
		String key = "\"keyAmount\": $row[\"amountText\"]";
		String script = shiftedOnly();
		assertTrue(script.contains(key));
		return script.replace(key, key + " + \"*\"");
	}

	/** The same, but each line is recognized as the one it was. */
	private static String shiftedOnly() throws IOException {
		return statementScript("($raw.size() == 2 ? $row[\"amount\"][\"amount\"] + ($raw.firstElement() == $row ? 10 : -10) : $row[\"amount\"][\"amount\"])");
	}

	private static String statementScript(String amount) throws IOException {
		String script = ParserScripts.INSTANCE.script("ING:Kontoauszug");
		String former = "$row[\"amount\"] == null ? 0 : $row[\"amount\"][\"amount\"]";
		assertTrue(script.contains(former));
		return script.replace(former, "$row[\"amount\"] == null ? 0 : " + amount);
	}

	private static final String STATEMENT_SIGNATURE = "pdf\nExtra-Konto\nAlter Saldo\nNeuer Saldo";

	/** A document the application reads, and that somebody has added something to, asks also when the first parser is released that somebody had written in place of the one of the application. */
	public void testShippedReplacedAsks() throws Exception {
		checkShippedReplaced(shifted());
	}

	/** A line that is the same one with another amount is not booked with the former one. */
	public void testSameLineOtherAmount() throws Exception {
		checkShippedReplaced(shiftedOnly());
	}

	private void checkShippedReplaced(String script) throws Exception {
		giro(IBAN);
		startReading();
		TLObject document = later(_anna, _area, BankSamples.statement("01.01.", "31.01.", "100.00", line("03.01.", "Example Shop", "Shoes 70,00", "-80.00"), line("05.01.", "Laden Beispiel", "Hat 30,00", "-20.00")));
		TLObject other = later(_anna, _area, BankSamples.statement("01.02.", "28.02.", "0.00", line("03.02.", "Example Works", "Salary", "500.00")));
		assertEquals("ING:Kontoauszug", reader(document));
		String before = "2031-01-03: Giro -80.00\n2031-01-05: Giro -20.00\n2031-02-03: Giro 500.00";
		assertEquals(before, payments());
		note("Example Shop", "A present");
		change(root(), "d -> $d.set(`scriniarius:Document#fileText`, \"Text\")", document);

		set(root(), draft(document, "Extra-Konto:Auszug", STATEMENT_SIGNATURE, script, null), "active");
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(before, payments());
		assertEquals("[A present, null, null]", onPayments(NOTES));
		assertEquals(1, asking());
		assertEquals("ING:Kontoauszug", reader(document));
		assertEquals("booked", state(document));
		assertEquals("ING:Kontoauszug", reader(other));
		assertEquals("[Amount of a line (row 1): -80.00 -> -70.00, Amount of a line (row 2): -20.00 -> -30.00]", differences(document));
		assertContains("Example Shop, -80.00 € (Notes)", question(_anna, document));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-01-03: Giro -70.00\n2031-01-05: Giro -30.00\n2031-02-03: Giro 500.00", payments());
		assertEquals("Extra-Konto:Auszug", reader(document));
		assertNull(kept(_anna, document));
		assertEquals(0, asking());
	}

	/** If the parser of the application reads a document that the corrected one does not, the same holds, and the document says who has read it. */
	public void testReadByShipped() throws Exception {
		giro(IBAN);
		startReading();
		TLObject sample = later(_anna, _area, BankSamples.statement("01.02.", "28.02.", "0.00", line("03.02.", "Example Works", "Salary", "500.00")));
		change(root(), "d -> $d.set(`scriniarius:Document#fileText`, \"Text\")", sample);
		TLObject former = draft(sample, "Extra-Konto:Auszug", STATEMENT_SIGNATURE, shifted(), null);
		set(root(), former, "active");
		await("It is read.", () -> "Extra-Konto:Auszug".equals(reader(sample)));
		TLObject document = later(_anna, _area, BankSamples.statement("01.01.", "31.01.", "100.00", line("03.01.", "Example Shop", "Shoes 70,00", "-80.00"), line("05.01.", "Laden Beispiel", "Hat 30,00", "-20.00")));
		TLObject untouched = later(_anna, _area, BankSamples.statement("01.03.", "31.03.", "500.00", line("03.03.", "Example Shop", "Shoes 70,00", "-80.00"), line("05.03.", "Laden Beispiel", "Hat 30,00", "-20.00")));
		assertEquals("Extra-Konto:Auszug", reader(document));
		String before = "2031-01-03: Giro -70.00\n2031-01-05: Giro -30.00\n2031-02-03: Giro 500.00\n2031-03-03: Giro -70.00\n2031-03-05: Giro -30.00";
		assertEquals(before, payments());
		change(_anna, NOTES.replace(".get(`scriniarius:Payment#notes`)", ".set(`scriniarius:Payment#notes`, 'A present')"),
			eval(root(), "all(`scriniarius:Payment`).sort(comparator(p -> $p.get(`scriniarius:Payment#date`))).firstElement()"));

		TLObject corrected = draft(sample, "Extra-Konto:Auszug-2", STATEMENT_SIGNATURE, statementScript("($raw.size() == 2 ? $row[\"amount\"][\"amount\"] - 1 : $row[\"amount\"][\"amount\"])"), null);
		change(root(), "p -> q -> $p.set(`scriniarius:Parser#replaces`, $q)", corrected, former);
		set(root(), corrected, "active");
		await("They stay.", () -> kept(_anna, document) != null && kept(_anna, untouched) != null);
		assertEquals(0, asking());
		readAgain(_anna, document, untouched);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("2031-01-03: Giro -70.00\n2031-01-05: Giro -30.00\n2031-02-03: Giro 500.00\n2031-03-03: Giro -80.00\n2031-03-05: Giro -20.00", payments());
		assertEquals(1, asking());
		assertEquals("Nothing of a person would go.", "ING:Kontoauszug", reader(untouched));
		assertContains("It was read with \"ING:Kontoauszug\".", kept(_anna, untouched));
		assertContains("Other amounts", kept(_anna, document));
		assertContains("-70.00 € (Notes)", question(_anna, document));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-01-03: Giro -80.00\n2031-01-05: Giro -20.00\n2031-02-03: Giro 500.00\n2031-03-03: Giro -80.00\n2031-03-05: Giro -20.00", payments());
		assertContains("Es wurde mit „ING:Kontoauszug“ gelesen.", (String) german(_anna, "d -> scriniariusKeptReason($d)", document));
		assertEquals(0, asking());
		readAgain(_anna, document);
		awaitRead();
		assertContains("It was read with", kept(_anna, document));
	}

	/** Another file is another document: the rent of the next month is not that of this one. */
	public void testOtherFile() throws Exception {
		giro(IBAN);
		startReading();
		TLObject document = later(_anna, _area, BankSamples.statement("01.01.", "31.01.", "100.00", line("03.01.", "Example Housing", "Rent", "-80.00")));
		note("Example Housing", "A present");
		String identity = onPayments(IDENTITY);
		BinaryData february = BankSamples.statement("01.02.", "28.02.", "100.00", line("03.02.", "Example Housing", "Rent", "-80.00"));
		change(_anna, "d -> file -> scriniariusReplaceFile($d, $file)", document, february);
		awaitRead();
		assertEquals("2031-01-03: Giro -80.00", payments());
		assertEquals(1, asking());
		assertContains("Example Housing, -80.00 € (Notes)", question(_anna, document));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-02-03: Giro -80.00", payments());
		assertEquals("[null]", onPayments(NOTES));
		assertFalse(identity.equals(onPayments(IDENTITY)));
		// Nobody has added anything: it is booked as before.
		change(_anna, "d -> file -> scriniariusReplaceFile($d, $file)", document, BankSamples.statement("01.03.", "31.03.", "100.00", line("03.03.", "Example Housing", "Rent", "-80.00")));
		awaitRead();
		assertEquals("2031-03-03: Giro -80.00", payments());
		assertEquals(0, asking());
	}

	/** Takes the day and the purpose of a line from the wrong columns. */
	private static final String WRONG_LINES = ArtificialBank.EXPORT_SCRIPT.replace("lines.day: $row[\"Buchung\"]", "lines.day: $row[\"Zweck\"]").replace("lines.purpose: $row[\"Zweck\"]", "lines.purpose: $row[\"Name\"]");

	private static final String LINES = "lines.day: $row[\"Buchung\"]";

	private void delete(String counterparty) {
		change(_anna, "p -> $p.delete()", payment(counterparty));
		HistoryUtils.updateSessionRevision();
	}

	/** A payment a person has deleted does not come back when the documents follow another parser, whatever that reads in its line, and comes back when somebody has the document read again. */
	public void testDeletedStays() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50", "01.03.2031;Example Bank;10.03.2031;-1,00"), WRONG_LINES);
		TLObject same = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;05.03.2031;-80,00", "07.03.2031;Example Shop;07.03.2031;-20,00"));
		TLObject changed = later(_anna, _area, exported("", "13.03.2031;Example Bar;15.03.2031;-5,00", "14.03.2031;Example Works;16.03.2031;-6,00"));
		TLObject single = later(_anna, _area, exported("", "09.03.2031;Example Housing;09.03.2031;-9,00"));
		TLObject other = later(_anna, _area, exported("", "20.03.2031;Example Lights;21.03.2031;-7,00"));
		List<TLObject> documents = List.of(same, changed, single, other);
		documents.forEach(d -> assertEquals("booked", state(d)));
		for (String payee : List.of("Laden Beispiel", "Example Bar", "Example Housing", "Example Lights")) {
			delete(payee);
		}
		String identity = onPayments(IDENTITY);

		TLObject corrected = corrected(sample(former), LINES);
		for (TLObject parser : List.of(corrected, former, corrected)) {
			set(root(), parser, "active");
			String type = parser == former ? "Nordlicht:Umsatzliste" : "Nordlicht:Umsatzliste-2";
			await("All follow.", () -> Stream.concat(Stream.of(sample(former)), documents.stream()).allMatch(d -> type.equals(reader(d))));
			awaitRead();
			assertEquals(parser == former ? "2031-03-07: Giro -20.00\n2031-03-10: Giro -1.00\n2031-03-11: Giro 250.50\n2031-03-16: Giro -6.00"
				: "2031-03-01: Giro -1.00\n2031-03-02: Giro 250.50\n2031-03-07: Giro -20.00\n2031-03-14: Giro -6.00", payments());
			documents.forEach(d -> assertEquals("booked", state(d)));
			documents.forEach(d -> assertNull(kept(_anna, d)));
			assertEquals(0, asking());
		}
		assertEquals(Set.of(identity.replaceAll("[\\[\\]]", "").split(", ")), Set.of(onPayments(IDENTITY).replaceAll("[\\[\\]]", "").split(", ")));

		readAgain(_anna, same, changed, single, other);
		awaitRead();
		assertEquals("""
			2031-03-01: Giro -1.00
			2031-03-02: Giro 250.50
			2031-03-05: Giro -80.00
			2031-03-07: Giro -20.00
			2031-03-09: Giro -9.00
			2031-03-13: Giro -5.00
			2031-03-14: Giro -6.00
			2031-03-20: Giro -7.00""", payments());
	}

	/** Who deletes a payment with a wrong amount and then has the parser corrected gets the right one: it is none of those that were deleted. */
	public void testDeletedWithOtherAmount() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;250,50;250,50", "03.03.2031;Example Bank;-3,00;-3,00"), WRONG_AMOUNT);
		TLObject document = later(_anna, _area, exported("", "05.03.2031;Laden Beispiel;7,00;-80,00", "06.03.2031;Example Bar;-30,00;-30,00", "07.03.2031;Example Shop;-20,00;-20,00"));
		TLObject single = later(_anna, _area, exported("", "09.03.2031;Example Housing;3,00;-9,00"));
		assertEquals("booked", state(document));
		assertEquals("booked", state(single));
		for (String payee : List.of("Laden Beispiel", "Example Bar", "Example Housing")) {
			delete(payee);
		}
		note("Example Shop", "A present");
		set(root(), corrected(sample(former), AMOUNT), "active");
		await("Both ask.", () -> asking() == 2);
		String before = "2031-03-02: Giro 250.50\n2031-03-03: Giro -3.00\n2031-03-07: Giro -20.00";
		assertEquals(before, payments());
		assertContains("7.00 -> -80.00", differences(document));
		assertFalse(differences(document), differences(document).contains("-30.00"));
		assertContains("3.00 -> -9.00", differences(single));
		String question = question(_anna, document);
		assertContains("Somebody has deleted these payments.", question);
		assertContains("Example Bar, -30.00 €", question);
		assertFalse(question, question.contains("Laden Beispiel"));
		assertFalse(question(_anna, single).contains("deleted"));

		change(_anna, "d -> scriniariusBookAgain($d)", document);
		change(_anna, "d -> scriniariusBookAgain($d)", single);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-03: Giro -3.00\n2031-03-05: Giro -80.00\n2031-03-07: Giro -20.00\n2031-03-09: Giro -9.00", payments());
		assertEquals("A present", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Example Shop")));
		assertEquals(0, asking());
		readAgain(_anna, document);
		awaitRead();
		assertContains("2031-03-06: Giro -30.00", payments());
	}

	/** The same for a settlement with the wrong units. */
	public void testDeletedWithOtherUnits() throws Exception {
		TLObject former = withFees(WRONG_UNITS);
		TLObject document = sample(former);
		change(_anna, "all(`scriniarius:Payment`).singleElement().delete()");
		set(root(), corrected(document, UNITS), "active");
		await("It asks.", () -> asking() == 1);
		assertEquals("", payments());
		assertContains("12 -> 30", differences(document));
		assertFalse(question(_anna, document).contains("deleted"));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-01-07: Artificial Fund 300.00 (30), Gebühren 5.00", payments());
		assertEquals("booked", state(document));
	}

	/** The confirmation of a document for the new parser brings nothing back either. */
	public void testDeletedConfirmed() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50"), WRONG_LINES);
		TLObject document = later(_anna, _area, exported("Vermerk;Abgleich\n", "05.03.2031;Laden Beispiel;12.03.2031;-80,00", "07.03.2031;Example Shop;13.03.2031;-20,00"));
		change(root(), "d -> scriniariusReleaseKind($d)", document);
		await("It is booked.", () -> "booked".equals(state(document)));
		delete("Laden Beispiel");
		set(root(), corrected(sample(former), "lines: $doc.bankRows([\"Buchung\", \"Name\", \"Euro\", \"Zweck\"])\n" + LINES), "active");
		await("It stays.", () -> kept(_anna, document) != null);
		readAgain(_anna, document);
		await("It is to be confirmed.", () -> state(document).startsWith("failed"));
		change(root(), "d -> scriniariusReleaseKind($d)", document);
		await("It follows.", () -> "booked".equals(state(document)) && "Nordlicht:Umsatzliste-2".equals(reader(document)));
		awaitRead();
		assertEquals("2031-03-02: Giro 250.50\n2031-03-07: Giro -20.00", payments());
	}

	/** Of several settlements, the one the application has taken back with the account of its security is booked again, and the one a person has deleted is not. */
	public void testDeletedBesideLost() throws Exception {
		change(root(), "d -> $d.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#number`, '0200471100')", portfolio());
		TLObject document = read(_anna, _area, OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID));
		TLObject former = written(document, ArtificialBank.answer(OtherBanks.BLOCKS.documentType(), OtherBanks.BLOCKS.signature(),
			OtherBanks.BLOCKS.script().replace("security: $part.bankTextBeside(\"Fonds:\")", "security: $part.bankTextBeside(\"ISIN:\")")));
		assertNotNull(text(root(), document) + rounds(root(), document), former);
		set(root(), former, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		assertEquals(2, count("Payment"));
		change(_anna, "all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).isEmpty()).singleElement().delete()");
		change(_anna, "all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#isin`) == 'XX000TEST010').singleElement().delete()");
		HistoryUtils.updateSessionRevision();
		assertEquals("", payments());
		assertTrue(state(document), state(document).startsWith("failed"));
		TLObject corrected = corrected(document, "security: $part.bankTextBeside(\"Fonds:\")");
		set(root(), corrected, "active");
		await("It is read.", () -> reader(document).endsWith("-2") && !state(document).startsWith("failed"));
		awaitRead();
		assertEquals("2031-11-27: Erträge -32.00, Muster Welt Fonds 32.00 (0.2)", payments());
		set(root(), former, "active");
		await("It follows back.", () -> !reader(document).endsWith("-2"));
		awaitRead();
		assertEquals(1, count("Payment"));
	}

	/** The place of a line does not make it the deleted one: that is not read any more, and another one is in its place. */
	public void testDeletedLineGone() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject document = read(_anna, _area, exported("", "02.03.2031;Beispiel Werke;Lohn;250,50", "05.03.2031;Laden Beispiel;Schuhe;-80,00", "06.03.2031;Example Shop;Hut;-20,00"));
		TLObject former = draft(document, "Nordlicht:Umsatzliste", ArtificialBank.EXPORT_SIGNATURE, without("Example Shop"), null);
		set(root(), former, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro -80.00", payments());
		delete("Laden Beispiel");
		TLObject corrected = draft(document, "Nordlicht:Umsatzliste-2", ArtificialBank.EXPORT_SIGNATURE, without("Laden Beispiel"), null);
		change(root(), "p -> q -> $p.set(`scriniarius:Parser#replaces`, $q)", corrected, former);
		set(root(), corrected, "active");
		await("It asks.", () -> asking() == 1);
		assertEquals("2031-03-02: Giro 250.50", payments());
		assertContains("-20.00", differences(document));
		assertFalse(question(_anna, document).contains("deleted"));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-03-02: Giro 250.50\n2031-03-06: Giro -20.00", payments());
	}

	private static String without(String payee) {
		return ArtificialBank.OLD_EXPORT_SCRIPT.replace(".bankNumberRows(false)", ".bankNumberRows(false).filter(row -> $row[\"Name\"] != \"" + payee + "\")");
	}

	/** What a former version has taken back with the account of a security, and not noted, is booked again with all settlements of the document. */
	public void testLostBeforeUpdate() throws Exception {
		checkLostBeforeUpdate(true);
	}

	/** So is one without a form. */
	public void testLostWithoutForm() throws Exception {
		checkLostBeforeUpdate(false);
	}

	private void checkLostBeforeUpdate(boolean hasForm) throws Exception {
		change(root(), "d -> $d.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#number`, '0200471100')", portfolio());
		TLObject document = read(_anna, _area, OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID));
		TLObject former = written(document, ArtificialBank.answer(OtherBanks.BLOCKS.documentType(), OtherBanks.BLOCKS.signature(),
			OtherBanks.BLOCKS.script().replace("security: $part.bankTextBeside(\"Fonds:\")", "security: $part.bankTextBeside(\"ISIN:\")")));
		set(root(), former, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		String part = "d -> $d.get(`scriniarius:Document#bankDocument`)";
		if (!hasForm) {
			change(root(), part + ".get(`scriniarius:SecuritiesDocument#settlements`).foreach(s -> $s.delete())", document);
			change(root(), part + ".set(`scriniarius:BankDocument#formState`, `scriniarius:BankFormState#missing`)", document);
		}
		change(_anna, "all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#isin`) == 'XX000TEST010').singleElement().delete()");
		if (hasForm) {
			change(root(), part + ".set(`scriniarius:BankDocument#toBook`, null)", document);
		}
		HistoryUtils.updateSessionRevision();
		assertEquals("", payments());
		set(root(), corrected(document, "security: $part.bankTextBeside(\"Fonds:\")"), "active");
		await("It is read.", () -> reader(document).endsWith("-2") && !state(document).startsWith("failed"));
		awaitRead();
		assertEquals("""
			2031-11-27: Erträge -12.00, Steuern 0.16, Steuern 3.00
			2031-11-27: Erträge -32.00, Muster Welt Fonds 32.00 (0.2)""", payments());
		assertEquals("booked", state(document));
		assertEquals(0, asking());
	}

	/** If one settlement has gone with the account of its security, and the deleted one was read with the wrong units, the document asks, and both are booked then. */
	public void testDeletedWrongBesideLost() throws Exception {
		change(root(), "d -> $d.get(`scriniarius:Dossier#portfolio`).set(`scriniarius:Portfolio#number`, '0200471100')", portfolio());
		TLObject document = read(_anna, _area, OtherBanks.blocks(OtherBanks.REINVESTED, OtherBanks.PAID));
		TLObject former = written(document, ArtificialBank.answer(OtherBanks.BLOCKS.documentType(), OtherBanks.BLOCKS.signature(),
			OtherBanks.BLOCKS.script().replace("security: $part.bankTextBeside(\"Fonds:\")", "security: $part.bankTextBeside(\"ISIN:\")")));
		set(root(), former, "active");
		await("It is booked.", () -> "booked".equals(state(document)));
		change(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:SecuritiesDocument#settlements`).filter(s -> $s.get(`scriniarius:Settlement#isin`) == 'XX000TEST028').singleElement().set(`scriniarius:Settlement#quantity`, 12)", document);
		change(_anna, "all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#postings`).filter(x -> $x.get(`scriniarius:Posting#quantity`) != null).isEmpty()).singleElement().delete()");
		change(_anna, "all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#isin`) == 'XX000TEST010').singleElement().delete()");
		HistoryUtils.updateSessionRevision();
		set(root(), corrected(document, "security: $part.bankTextBeside(\"Fonds:\")"), "active");
		await("It asks.", () -> asking() == 1);
		assertEquals("", payments());
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("""
			2031-11-27: Erträge -12.00, Steuern 0.16, Steuern 3.00
			2031-11-27: Erträge -32.00, Muster Welt Fonds 32.00 (0.2)""", payments());
		assertEquals("booked", state(document));
		assertEquals(0, asking());
	}

	/** Saving the file again is no command to bring anything back, whether it is the same one or another one. */
	public void testDeletedAndSavedAgain() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;Lohn;250,50", "03.03.2031;Example Bank;Entgelt;-3,00"), ArtificialBank.EXPORT_SCRIPT);
		TLObject document = sample(former);
		delete("Example Bank");
		BinaryData same = (BinaryData) document.tValueByName("file");
		save(document, BinaryDataFactory.createBinaryData(same.getStream().readAllBytes(), same.getContentType(), same.getName()));
		assertEquals("2031-03-02: Giro 250.50", payments());
		assertEquals("booked", state(document));
		assertEquals(0, asking());

		save(document, exported("", "02.03.2031;Beispiel Werke;Lohn;250,50", "03.03.2031;Example Bank;Entgelt neu;-3,00", "05.03.2031;Example Shop;Hut;-20,00"));
		assertEquals("2031-03-02: Giro 250.50\n2031-03-05: Giro -20.00", payments());
		assertEquals("booked", state(document));
		assertEquals(0, asking());
	}

	/** In another file, only a payment of the same day is the deleted one: it stays deleted in a better scan, and the rent of the next month is booked. */
	public void testDeletedInOtherFile() throws Exception {
		giro(IBAN);
		startReading();
		TLObject document = later(_anna, _area, BankSamples.statement("01.01.", "31.01.", "100.00", line("03.01.", "Example Housing", "Rent", "-80.00"), line("05.01.", "Example Bar", "Lunch", "-5.00")));
		delete("Example Housing");
		save(document, BankSamples.statement("01.01.", "31.01.", "100.00", line("03.01.", "Example Housing", "Rent of January", "-80.00"), line("05.01.", "Example Bar", "Lunch", "-5.00")));
		assertEquals("2031-01-05: Giro -5.00", payments());
		assertEquals(0, asking());
		save(document, BankSamples.statement("01.02.", "28.02.", "100.00", line("03.02.", "Example Housing", "Rent", "-80.00"), line("05.02.", "Example Bar", "Lunch", "-5.00")));
		assertEquals("2031-02-03: Giro -80.00\n2031-02-05: Giro -5.00", payments());
		assertEquals("booked", state(document));
		assertEquals(0, asking());
		// The same if it was the only one.
		delete("Example Housing");
		delete("Example Bar");
		save(document, BankSamples.statement("01.03.", "31.03.", "100.00", line("03.03.", "Example Housing", "Rent", "-80.00")));
		assertEquals("2031-03-03: Giro -80.00", payments());
		assertEquals(0, asking());
	}

	/** The same for a settlement. */
	public void testDeletedSettlementInOtherFile() throws Exception {
		TLObject document = sample(purchases());
		change(_anna, "all(`scriniarius:Payment`).singleElement().delete()");
		save(document, purchase("01", "30", "300,00", "Auftragsart|Kauf", "Hinweis|Zweitschrift"));
		assertEquals("", payments());
		assertEquals(0, asking());
		save(document, purchase("02", "30", "300,00", "Auftragsart|Kauf"));
		assertEquals("2031-02-07: Artificial Fund 300.00 (30)", payments());
		assertEquals("booked", state(document));
		assertEquals(0, asking());
	}

	/** Who has chosen to read the document again gets everything back, also if its file is saved before it is read. */
	public void testReadAgainAndSaved() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject document = sample(exports(exported("", "02.03.2031;Beispiel Werke;Lohn;250,50", "03.03.2031;Example Bank;Entgelt;-3,00"), ArtificialBank.EXPORT_SCRIPT));
		delete("Example Bank");
		change(_anna, "d -> {scriniariusReadAgainAll([$d]); scriniariusReadAgain($d);}", document);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("2031-03-02: Giro 250.50\n2031-03-03: Giro -3.00", payments());
		assertEquals(0, asking());
	}

	/** As a file manager does. */
	private void save(TLObject document, BinaryData file) throws Exception {
		TLContextManager.inPersonContext(_anna, () -> {
			HistoryUtils.updateSessionRevision();
			WebDavService service = WebDavService.getInstance();
			service.writeFile(node(service, service.root(), document), file);
		});
		awaitRead();
		HistoryUtils.updateSessionRevision();
	}

	private static WebDavService.Node node(WebDavService service, WebDavService.Node folder, TLObject document) {
		for (WebDavService.Node child : service.children(folder)) {
			WebDavService.Node found = document.equals(child.getModel()) ? child : child.isFolder() ? node(service, child, document) : null;
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	/** Turned pages say the same: the document follows, also if the corrected parser is the first one that reads the new file. */
	public void testPagesTurned() throws Exception {
		String day = "day: $doc.bankTextBeside(\"Handelstag\")";
		TLObject former = purchases(ArtificialBank.PURCHASE_SCRIPT.replace("\n" + day, "\nday: $doc.bankTextBeside(\"Wertstellung\")"));
		TLObject document = sample(former);
		change(_anna, "all(`scriniarius:Payment`).singleElement().set(`scriniarius:Payment#notes`, 'A present')");
		String identity = onPayments(IDENTITY);
		TLObject corrected = corrected(document, day);
		change(root(), """
			d -> p -> {
				scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`), scriniariusPagesChange(scriniariusPagesOriginal(1), 1, "turn"));
				$p.set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#active`);
			}""", document, corrected);
		await("It is read.", () -> "Nordlicht:Kauf-2".equals(reader(document)) || asking() > 0);
		awaitRead();
		assertEquals(0, asking());
		assertEquals("2031-01-07: Artificial Fund 300.00 (30)", payments());
		assertEquals("[A present]", onPayments(NOTES));
		assertEquals(identity, onPayments(IDENTITY));
	}

	/** What a person decides about one line brings no other one back. */
	public void testDeletedAndDecided() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;Lohn;250,50", "01.03.2031;Example Bank;Entgelt;-1,00"), ArtificialBank.EXPORT_SCRIPT);
		later(_anna, _area, xml(camt("053", "1000.00", line("10.03.", "Example Bar", "Lunch", "-5.00"), line("10.03.", "Example Works", "Paper", "-5.00"))
			.withAccount(ArtificialCamt.iban(ArtificialBank.IBAN))));
		TLObject document = later(_anna, _area, exported("", "10.03.2031;Laden Beispiel;Schuhe;-5,00", "12.03.2031;Example Shop;Hut;-20,00"));
		assertEquals("undecided", state(document));
		delete("Example Shop");
		change(_anna, "d -> scriniariusOtherBooking($d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).filter(l -> $l.get(`scriniarius:StatementLine#undecided`) == true).singleElement())", document);
		assertEquals("booked", state(document));
		assertEquals("2031-03-01: Giro -1.00\n2031-03-02: Giro 250.50\n2031-03-10: Giro -5.00\n2031-03-10: Giro -5.00\n2031-03-10: Giro -5.00", payments());
		assertEquals("active", parserStateOf(former));
	}

	/** The document is read again after the script of its parser has changed under the same type, as that of a parser of the application does with an update. */
	private void update(TLObject document, TLObject parser, String script) throws Exception {
		String type = (String) eval(root(), "p -> $p.get(`scriniarius:Parser#documentType`)", parser);
		String signature = (String) eval(root(), "p -> $p.get(`scriniarius:Parser#signature`)", parser);
		String kind = (String) eval(root(), "p -> $p.get(`scriniarius:Parser#kind`).get(`tl.model:TLClassifier#name`)", parser);
		change(root(), "p -> $p.delete()", parser);
		set(root(), draft(document, type, signature, script, kind), "active");
		awaitRead();
		readAgain(_anna, document);
		awaitRead();
		change(root(), "d -> if(scriniariusCanReleaseKind($d), scriniariusReleaseKind($d))", document);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("booked", state(document));
		assertEquals(type, reader(document));
	}

	/** The same file is the same one also if the parser that has read it has changed since: two lines of one day and amount that say more now are the ones they were. */
	public void testUpdatedTexts() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject parser = exports(exported("", "05.03.2031;Laden Beispiel;Schuhe;-80,00", "05.03.2031;Example Shop;Hut;-80,00"),
			ArtificialBank.EXPORT_SCRIPT.replace("lines.counterparty: $row[\"Name\"]\n", "").replace("lines.purpose: $row[\"Zweck\"]", "lines.purpose: $row[\"Buchung\"]"));
		TLObject document = sample(parser);
		TLObject house = house();
		change(_anna, "h -> all(`scriniarius:Payment`).foreach(p -> { scriniariusAssignPayment($p, $h); $p.set(`scriniarius:Payment#notes`, 'A present'); })", house);
		String identity = onPayments(IDENTITY);
		update(document, parser, ArtificialBank.EXPORT_SCRIPT);
		assertEquals(0, asking());
		assertEquals("2031-03-05: Giro -80.00, House 80.00\n2031-03-05: Giro -80.00, House 80.00", payments());
		assertEquals("[A present, A present]", onPayments(NOTES));
		assertEquals(identity, onPayments(IDENTITY));
		assertEquals("[Hut, Schuhe]", String.valueOf(eval(root(), "all(`scriniarius:Payment`).map(p -> $p.get(`scriniarius:Payment#purpose`)).toList().sort()")));
	}

	/** A day of booking that is read besides the value date. */
	public void testUpdatedDay() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject parser = exports(exported("", "05.03.2031;Laden Beispiel;07.03.2031;-80,00"), WRONG_LINES);
		TLObject document = sample(parser);
		note("Laden Beispiel", "A present");
		change(_anna, "p -> h -> scriniariusAssignPayment($p, $h)", payment("Laden Beispiel"), house());
		String identity = onPayments(IDENTITY);
		update(document, parser, WRONG_LINES.replace("lines.day: $row[\"Zweck\"]", LINES + "\nlines.valueDay: $row[\"Zweck\"]").replace("lines.purpose: $row[\"Name\"]", "lines.purpose: $row[\"Zweck\"]"));
		assertEquals(0, asking());
		assertEquals("[A present]", onPayments(NOTES));
		assertEquals(identity, onPayments(IDENTITY));
		assertContains("Giro -80.00, House 80.00", payments());
	}

	private static BinaryData withTwoCharges() {
		return ArtificialBank.purchase("01", "30", "10,00", "Kurswert|300,00 EUR", "Handelsentgelt|1,10 EUR", "Zwischensumme|301,10 EUR", "Provision|4,90 EUR", "Zu Ihren Lasten|306,00 EUR");
	}

	/** Reads {@link #withTwoCharges()} as a whole result, without a key of the bank for the settlement. */
	private static String purchaseScript(String gross, String... charges) {
		return """
			doc -> {
				page = $doc.bankPage(0);
				number = label -> $page.bankValue([$label]).bankNumber();
				iban = $page.bankValue(["Konto"]).bankIban();
				day = $page.bankValue(["Handelstag"]).bankDate();
				{
					"kind": "Purchase", "bank": "Nordlicht Testbank", "account": {"depot": $page.bankValue(["Depotnummer"])}, "date": $day, "fields": {"net": $number("Zu Ihren Lasten")},
					"transactions": [{
						"executedAt": $day, "kind": "Buy", "description": "Kauf",
						"postings": [
							{"account": {"depot": $page.bankValue(["Depotnummer"]), "isin": $page.bankValue(["ISIN"]), "name": $page.bankValue(["Wertpapier"])}, "amount": 30, "value": $number("%s")},
							%s
							{"account": {"iban": $iban}, "amount": -$number("Zu Ihren Lasten"), "value": -$number("Zu Ihren Lasten"), "valueDate": $page.bankValue(["Wertstellung"]).bankDate()}
						]
					}],
					"checks": [bankCheck("IBAN check digits", $iban.bankIbanValid(), $iban)]
				}
			}
			""".formatted(gross, Stream.of(charges).map(charge -> "{\"account\": {\"category\": \"fee\", \"label\": \"" + charge + "\"}, \"amount\": $number(\"" + charge + "\"), \"value\": $number(\"" + charge + "\")},").collect(Collectors.joining("\n")));
	}

	/** A settlement with one more charge, or one less, is the same one, also joined with its money. */
	public void testUpdatedCharges() throws Exception {
		giro(ArtificialBank.IBAN);
		portfolio();
		TLObject document = read(_anna, _area, withTwoCharges());
		String former = purchaseScript("Zwischensumme", "Provision");
		set(root(), draft(document, "Nordlicht:Kauf", ArtificialBank.PURCHASE_SIGNATURE, former, null), "active");
		await("It is read.", () -> !"none".equals(state(document)));
		change(root(), "d -> if(scriniariusCanReleaseKind($d), scriniariusReleaseKind($d))", document);
		awaitRead();
		assertEquals("booked", state(document));
		assertEquals("2031-01-07: Artificial Fund 301.10 (30), Gebühren 4.90", payments());
		change(_anna, "all(`scriniarius:Payment`).singleElement().set(`scriniarius:Payment#notes`, 'A present')");
		String identity = onPayments(IDENTITY);
		update(document, active(), purchaseScript("Kurswert", "Handelsentgelt", "Provision"));
		assertEquals(0, asking());
		assertEquals("2031-01-07: Artificial Fund 300.00 (30), Gebühren 1.10, Gebühren 4.90", payments());
		assertEquals(identity, onPayments(IDENTITY));

		later(_anna, _area, xml(camt("053", "1000.00", line("07.01.", "Nordlicht Testbank", "Artificial Fund", "-306.00")).withAccount(ArtificialCamt.iban(ArtificialBank.IBAN))));
		assertEquals("2031-01-07: Artificial Fund 300.00 (30), Gebühren 1.10, Gebühren 4.90, Giro -306.00", payments());
		// The payment of the money takes in the one of the settlement.
		identity = onPayments(IDENTITY);
		update(document, active(), former);
		assertEquals(0, asking());
		assertEquals("2031-01-07: Artificial Fund 301.10 (30), Gebühren 4.90, Giro -306.00", payments());
		assertEquals("[A present]", onPayments(NOTES));
		assertEquals(identity, onPayments(IDENTITY));
	}

	private static TLObject active() {
		return (TLObject) eval(root(), "all(`scriniarius:Parser`).singleElement()");
	}

	/** A document of a former version has no mark of its file: it counts as the same one unless the file was changed after it was read. */
	public void testFileOfFormerVersion() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject parser = exports(exported("", "05.03.2031;Laden Beispiel;07.03.2031;-80,00"), WRONG_LINES);
		TLObject document = sample(parser);
		note("Laden Beispiel", "A present");
		change(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).set(`scriniarius:BankDocument#readFile`, null)", document);
		String identity = onPayments(IDENTITY);
		update(document, parser, WRONG_LINES.replace("lines.day: $row[\"Zweck\"]", LINES));
		assertEquals(0, asking());
		assertEquals("2031-03-05: Giro -80.00", payments());
		assertEquals(identity, onPayments(IDENTITY));

		change(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).set(`scriniarius:BankDocument#readFile`, null)", document);
		change(_anna, "d -> file -> scriniariusReplaceFile($d, $file)", document, exported("", "06.03.2031;Laden Beispiel;07.03.2031;-80,00"));
		awaitRead();
		assertEquals("Another file is another document.", 1, asking());
		assertEquals("2031-03-05: Giro -80.00", payments());
	}

	/** Whatever a person has done with the payments of a document stays as it is when the document follows another parser, and when it follows back. */
	public void testWhatAPersonHasDoneStays() throws Exception {
		TLObject giro = giro(ArtificialBank.IBAN);
		TLObject house = house();
		TLObject second = (TLObject) change(_anna, """
			area -> iban -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Savings"), "EUR", true, [], $iban)""",
			_area, IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;250,50", "01.03.2031;Example Bank;10.03.2031;-1,00"), WRONG_LINES);
		TLObject document = later(_anna, _area, exported("", "03.03.2031;Split;13.03.2031;-10,00", "04.03.2031;Assigned;14.03.2031;-20,00", "05.03.2031;Joined;15.03.2031;-30,00",
			"06.03.2031;Edited;16.03.2031;-40,00", "07.03.2031;Deleted;17.03.2031;-50,00", "08.03.2031;Open;18.03.2031;-60,00"));
		assertEquals("booked", state(document));
		later(_anna, _area, xml(camt("053", "1000.00", line("15.03.", "Anna", "Savings", "30.00"))));
		change(_anna, "p -> parts -> scriniariusSplitPayment($p, $parts)", payment("Split"), List.of(Map.of("account", house, "amount", Integer.valueOf(4)), Map.of("account", second, "amount", Integer.valueOf(6))));
		change(_anna, "p -> d -> scriniariusMovePayments([$p], $d.container(), null)", payment("Assigned"), house);
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Joined"), second);
		assertEquals("Both lines are one payment.", 8, count("Payment"));
		change(_anna, """
			p -> $p..set(`scriniarius:Payment#date`, dateFormat('yyyy-MM-dd').parse('2031-03-30'))..set(`scriniarius:Payment#payee`, 'My payee')..set(`scriniarius:Payment#purpose`, 'My purpose')
			  ..set(`scriniarius:Payment#notes`, 'A present')""", payment("Edited"));
		delete("Deleted");
		assertNotNull(giro);
		String shown = """
			all(`scriniarius:Payment`).map(p -> $p.objectKey() + " " + $p.get(`scriniarius:Payment#payee`) + " " + $p.get(`scriniarius:Payment#notes`) + " "
			  + if($p.get(`scriniarius:Payment#payee`) == "My payee", [$p.get(`scriniarius:Payment#date`), $p.get(`scriniarius:Payment#purpose`)], "") + " "
			  + $p.get(`scriniarius:Payment#postings`).map(x -> $x.objectKey() + " " + $x.get(`scriniarius:Posting#account`).container().get(`scriniarius:Dossier#name`) + " "
			    + $x.get(`scriniarius:Posting#amount`) + " " + $x.get(`scriniarius:Posting#assigned`)).sort()).toList().sort()""";
		String before = String.valueOf(eval(root(), shown));
		String days = payments();
		assertContains("House", before);

		TLObject corrected = corrected(sample(former), LINES);
		set(root(), corrected, "active");
		await("It follows.", () -> "Nordlicht:Umsatzliste-2".equals(reader(document)));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(before, String.valueOf(eval(root(), shown)));
		assertContains("2031-03-08: Giro -60.00", payments());
		assertEquals(0, asking());
		set(root(), former, "active");
		await("It follows back.", () -> "Nordlicht:Umsatzliste".equals(reader(document)));
		awaitRead();
		await("So does the other one.", () -> "Nordlicht:Umsatzliste".equals(reader(sample(former))));
		HistoryUtils.updateSessionRevision();
		assertEquals(before, String.valueOf(eval(root(), shown)));
		assertEquals(days, payments());
	}

	/** A settlement whose bookings went with the account of its security is not booked as long as it has none. */
	public void testBookedAfterLoss() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject document = sample(former);
		change(_anna, "all(`scriniarius:Account`).filter(a -> $a.get(`scriniarius:Account#isin`) != null).singleElement().delete()");
		HistoryUtils.updateSessionRevision();
		assertEquals("", payments());
		assertTrue(state(document), state(document).startsWith("failed"));
		set(root(), corrected(document, PAYMENT_DAY), "active");
		await("It is read.", () -> "Nordlicht:Kauf-2".equals(reader(document)) && !state(document).startsWith("failed"));
		awaitRead();
		assertEquals("2031-01-07: Artificial Fund 300.00 (30)", payments());
		assertEquals("booked", state(document));
		assertEquals(0, asking());
	}

	/** A settlement whose day is corrected finds its money in the same step, and keeps what a person has written into its payment. */
	public void testMoneyFoundByDay() throws Exception {
		TLObject former = purchases("Limit bis|28.02.2031", ArtificialBank.PURCHASE_SCRIPT.replace(PAYMENT_DAY, "paymentDay: $doc.bankTextBeside(\"Limit bis\")"));
		TLObject document = sample(former);
		later(_anna, _area, xml(camt("053", "1000.00", line("07.01.", "Nordlicht Testbank", "Artificial Fund", "-300.00")).withAccount(ArtificialCamt.iban(ArtificialBank.IBAN))));
		assertEquals("2031-01-07: Giro -300.00\n2031-02-28: Artificial Fund 300.00 (30)", payments());
		change(_anna, "p -> $p..set(`scriniarius:Payment#notes`, 'A present')..set(`scriniarius:Payment#purpose`, 'My purpose')",
			eval(root(), "all(`scriniarius:Payment`).filter(p -> dateFormat('MM').format($p.get(`scriniarius:Payment#date`)) == '02').singleElement()"));
		set(root(), corrected(document, PAYMENT_DAY), "active");
		await("It follows.", () -> "Nordlicht:Kauf-2".equals(reader(document)));
		awaitRead();
		assertEquals("2031-01-07: Artificial Fund 300.00 (30), Giro -300.00", payments());
		assertEquals("[A present My purpose]", onPayments("p -> $p.get(`scriniarius:Payment#notes`) + ' ' + $p.get(`scriniarius:Payment#purpose`)"));
		assertEquals("booked", state(document));
	}

	/** Without the corrected parser, nothing would be left that the former one could take its documents back from. */
	public void testDeletedBeforeFormer() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject january = sample(former);
		TLObject corrected = corrected(january, PAYMENT_DAY);
		set(root(), corrected, "active");
		await("It follows.", () -> "Nordlicht:Kauf-2".equals(reader(january)));
		assertContains("ERROR_PARSER_NEEDED__TYPE_FORMER", failure(() -> change(root(), "p -> $p.delete()", corrected)));
		set(root(), corrected, "off");
		assertContains("ERROR_PARSER_NEEDED__TYPE_FORMER", failure(() -> change(root(), "p -> $p.delete()", corrected)));
		set(root(), former, "active");
		await("It follows back.", () -> "Nordlicht:Kauf".equals(reader(january)));
		change(root(), "p -> $p.delete()", corrected);
		assertEquals(1, parsers());
		assertEquals("2031-01-05: Artificial Fund 300.00 (30)", payments());
		change(root(), "p -> $p.delete()", former);
		assertEquals("No other one is left that the document could follow.", 0, parsers());
	}

	/** A parser goes only when the documents it has read have followed. Any other one goes as before, also out of the middle. */
	public void testDeletedWhileFollowing() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject january = sample(former);
		TLObject corrected = corrected(january, PAYMENT_DAY);
		assertContains("ERROR_PARSER_WAITING__TYPE", failure(() -> change(root(), "p -> $p.delete()", former)));
		stopReading();
		set(root(), corrected, "active");
		assertContains("ERROR_PARSER_FOLLOWED__TYPE", failure(() -> change(root(), "p -> $p.delete()", former)));
		assertEquals(2, parsers());

		// A further one is released before all have followed. The one in the middle has read nothing, and the others stay connected.
		TLObject last = corrected(january, "label: $doc.bankTextAfter(\"Kaufabrechnung\")");
		set(root(), last, "active");
		change(root(), "p -> $p.delete()", corrected);
		startReading();
		await("It follows.", () -> !"Nordlicht:Kauf".equals(reader(january)));
		assertEquals("2031-01-07: Artificial Fund 300.00 (30)", payments());
		change(root(), "p -> $p.delete()", former);
		assertEquals(1, parsers());
	}

	/** What documents of others print is found out by nobody, not even that one is not read any more. The administrator who releases the correction sees it. */
	public void testOthersOfForeignArea() throws Exception {
		TLObject former = purchases(ArtificialBank.PURCHASE_SCRIPT);
		TLObject january = sample(former);
		TLObject foreign = read(_ben, _other, ArtificialBank.purchase("02", "10", "10,00", "Kurswert|100,00 EUR", "Auftragsart|Kauf", "Provision|4,90 EUR", "Ordernummer|4711", "Zu Ihren Lasten|104,90 EUR"), false);
		change(root(), "d -> scriniariusReleaseKind($d)", foreign);
		await("It is read.", () -> state(foreign).startsWith("noAccount"));

		String tried = parser("tryCorrection", _anna, january, "charges: $doc.bankCharges({\"Handelsentgelt\": \"fee\"})", null);
		assertContains("Tried: 0", tried);
		assertContains("It can be saved", tried);
		assertContains("shown to an administrator", tried);
		assertContains("finds nothing", parser("tryCorrection", _anna, january, "reference: $doc.bankTextBeside(\"Ordernummer\")", null));
		String saved = parser("saveCorrection", _anna, january, "charges: $doc.bankCharges({\"Handelsentgelt\": \"fee\"})", null);
		assertContains("Saved as the parser", saved);
		assertContains("not read any more: 0", saved);
		assertFalse(saved, saved.contains("104") || saved.contains("4,90") || saved.contains("2031-02"));
		TLObject corrected = (TLObject) progress(root(), january).get("parser");
		assertEquals("It reads these entries otherwise: Fees and taxes. 2 documents were read with the former parser. None of them changes by itself. "
			+ "One stays as booked, since the parser does not read it completely or nobody has confirmed it.", english(root(), "p -> scriniariusParserReplacement($p)['text']", corrected));
		assertContains("The new parser does not read it completely.", changes(false, corrected));
	}

	/** A text that was asked about is still asked about when a corrected parser reads it, as long as what was confirmed before counts. */
	public void testTextsStillCompared() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(noted("02.03.2031;Beispiel Werke;Lohn;250,50;gebucht", "05.03.2031;Laden Beispiel;Schuhe;-80,00;gebucht"), ArtificialBank.EXPORT_SCRIPT);
		TLObject before = later(_anna, _area, noted("06.04.2031;Example Shop;Hat;-20,00;angehalten"));
		assertEquals(unknown("'Vermerk: angehalten'"), state(before));
		TLObject corrected = corrected(sample(former), "lines.bookingText: $row[\"Vermerk\"]");
		set(root(), corrected, "active");
		await("It follows.", () -> "Nordlicht:Umsatzliste-2".equals(reader(sample(former))));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("Nordlicht:Umsatzliste-2", reader(before));
		assertEquals(unknown("'Vermerk: angehalten'"), state(before));
		assertEquals("booked", state(later(_anna, _area, noted("07.05.2031;Example Shop;Hat;-21,00;gebucht"))));

		change(root(), "d -> scriniariusReleaseKind($d)", before);
		await("It is confirmed.", () -> "booked".equals(state(before)));
		assertEquals("booked", state(later(_anna, _area, noted("08.05.2031;Example Shop;Hat;-22,00;angehalten"))));
		// The first confirmed one is gone, and the others still say what is compared.
		change(_anna, "d -> $d.delete()", sample(former));
		TLObject other = later(_anna, _area, noted("09.05.2031;Example Shop;Hat;-23,00;widerrufen"));
		assertEquals(unknown("'Vermerk: widerrufen'"), state(other));
	}

	private static BinaryData noted(String... lines) {
		String text = "Umsatzliste Nordlicht\nKonto;" + ArtificialBank.IBAN + "\n\nBuchung;Name;Zweck;Euro;Vermerk\n" + String.join("\n", lines) + "\n";
		return BinaryDataFactory.createBinaryData(text.getBytes(StandardCharsets.ISO_8859_1), "text/csv", "umsaetze.csv");
	}

	/** A parser that was released under older rules may fail for something no entry can change. */
	public void testOlderParser() throws Exception {
		giro(ArtificialBank.IBAN);
		portfolio();
		TLObject january = read(_anna, _area, purchase("01", "30", "300,00", "Auftragsart|Kauf"));
		TLObject parser = draft(january, "Nordlicht:Kauf", "pdf\nKaufabrechnung\nHandelstag\nKurswert", WRONG_DAY, "purchase");
		change(root(), "p -> $p..set(`scriniarius:Parser#releasedAt`, now())..set(`scriniarius:Parser#releasedKinds`, 'Purchase')", parser);
		set(root(), parser, "active");
		await("It is read.", () -> !"none".equals(state(january)));
		change(root(), "d -> scriniariusReleaseKind($d)", january);
		await("It is booked.", () -> "booked".equals(state(january)));

		String because = "This is not because of a change";
		String read = parser("readParser", _anna, january, null, null);
		assertContains(because, read);
		assertContains("A line of the signature must name the bank", read);
		assertContains("An administrator can have the parser written again", read);
		for (String tool : List.of("tryCorrection", "saveCorrection")) {
			String answer = parser(tool, _anna, january, PAYMENT_DAY, null);
			assertContains(because, answer);
			assertContains("An administrator can have the parser written again", answer);
			assertContains("2031-01-05 -> 2031-01-07", answer);
		}
		assertEquals(1, parsers());
	}

	/** The lines the page of a parser has for its release. */
	private static String changes(boolean isGerman, TLObject parser) {
		String script = """
			p -> scriniariusParserReplacement($p)["changes"].map(c -> $c.get(`scriniarius:ParserChange#document`).get(`scriniarius:Document#file`).label()
			  + " | " + $c.get(`scriniarius:ParserChange#entry`) + " | " + $c.get(`scriniarius:ParserChange#before`) + " | " + $c.get(`scriniarius:ParserChange#after`)
			  + " | " + $c.get(`scriniarius:ParserChange#effect`)).sort().join("\n")""";
		return String.valueOf(isGerman ? german(root(), script, parser) : english(root(), script, parser));
	}

	/** An administrator sees each value that changes, before the release and before a former parser is released again. What was not compared is named. */
	public void testListOfChanges() throws Exception {
		giro(ArtificialBank.IBAN);
		TLObject former = exports(exported("", "02.03.2031;Beispiel Werke;11.03.2031;1.250,50", "05.03.2031;Laden Beispiel;12.03.2031;-80,00"),
			ArtificialBank.EXPORT_SCRIPT.replace("lines.day: $row[\"Buchung\"]", "lines.day: $row[\"Zweck\"]"));
		TLObject corrected = corrected(sample(former), "lines.day: $row[\"Buchung\"]\nlines.valueDay: $row[\"Zweck\"]");
		assertEquals("""
			umsaetze.csv | Day of a line (row 1) | Mar 11, 2031 | Mar 2, 2031 | Changes by itself
			umsaetze.csv | Day of a line (row 2) | Mar 12, 2031 | Mar 5, 2031 | Changes by itself
			umsaetze.csv | Value date of a line (row 1) |  | Mar 11, 2031 | Changes by itself
			umsaetze.csv | Value date of a line (row 2) |  | Mar 12, 2031 | Changes by itself""", changes(false, corrected));
		assertContains("(Zeile 1) | 11.03.2031 | 02.03.2031 | Ändert sich von selbst", changes(true, corrected));
		set(root(), corrected, "active");
		await("It follows.", () -> "Nordlicht:Umsatzliste-2".equals(reader(sample(former))));
		assertNull("It is in use.", english(root(), "p -> scriniariusParserReplacement($p)", corrected));
		assertContains("umsaetze.csv | Day of a line (row 1) | Mar 2, 2031 | Mar 11, 2031 | Changes by itself", changes(false, former));

		for (int n = 1; n <= 21; n++) {
			later(_anna, _area, exported("", String.format("%02d.06.2031;Example Shop;%02d.07.2031;-%d,00", n, n, n)));
		}
		change(_anna, "p -> $p.set(`scriniarius:Payment#notes`, 'A present')", eval(root(), "all(`scriniarius:Payment`).filter(p -> dateFormat('dd.MM').format($p.get(`scriniarius:Payment#date`)) == '20.06').singleElement()"));
		TLObject other = corrected(sample(former), "lines.counterparty: $row[\"Buchung\"]\nlines.purpose: $row[\"Name\"]");
		String text = (String) english(root(), "p -> scriniariusParserReplacement($p)['text']", other);
		assertContains("22 documents were read with the former parser, and the newest 20 were compared. 20 of them change by themselves", text);
		assertContains("2 older documents were not compared", text);
		assertEquals(40, changes(false, other).lines().count());
	}

	/** The user tells Albert what is wrong. He loads the skill and uses its tools. */
	public void testConversation() throws Exception {
		TLObject former = purchases(WRONG_DAY);
		TLObject document = (TLObject) eval(root(), "p -> $p.get(`scriniarius:Parser#sample`)", former);
		String correction = "{\"document\": \"" + id(document) + "\", \"entries\": \"" + PAYMENT_DAY.replace("\"", "\\\"") + "\"}";
		ScriptedProvider.install((request, turn) -> switch (turn) {
			case 0 -> Reply.of(new ToolCall("1", name(request, "loadSkill"), "{\"skillId\": \"correct-parser\"}"));
			case 1 -> Reply.of(new ToolCall("2", name(request, "readParser"), "{\"document\": \"" + id(document) + "\"}"));
			case 2 -> Reply.of(new ToolCall("3", name(request, "tryCorrection"), correction));
			case 3 -> Reply.of(new ToolCall("4", name(request, "saveCorrection"), correction));
			default -> Reply.text("It waits for its release.");
		});
		String answer = (String) FilingFixture.run(_anna, "d -> aiAgentChat(\"TL_SingleAgent\", \"The day of the payment is wrong, correct it.\", $d)", document);
		HistoryUtils.updateSessionRevision();
		String messages = ScriptedProvider.requests().get(ScriptedProvider.requests().size() - 1).messages().toString();
		assertEquals("It waits for its release.", answer);
		assertContains("You never release a parser yourself", messages);
		assertContains("paymentDay: 2031-01-05 -> 2031-01-07", messages);
		assertContains("Saved as the parser", messages);
		assertEquals(2, parsers());
		assertEquals(WAITS, text(_anna, document));
	}

	/** The tool is offered to the model by its name. */
	private static String name(ProviderRequest request, String tool) {
		List<String> names = request.tools().stream().map(ToolSchema::name).toList();
		assertTrue(tool + " is not in " + names, names.contains(tool));
		return tool;
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestWrittenParsers.class, ReadingService.Module.INSTANCE, ParserService.Module.INSTANCE, AgentExecutionStore.Module.INSTANCE, WebDavService.Module.INSTANCE,
			AgentApplicationService.Module.INSTANCE, AgentPolicyService.Module.INSTANCE, ResourcesModule.Module.INSTANCE);
	}

}
