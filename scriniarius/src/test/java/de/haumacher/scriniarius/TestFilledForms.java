/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.FilingFixture.account;
import static de.haumacher.scriniarius.bank.parser.ArtificialBank.*;
import static de.haumacher.scriniarius.bank.parser.ArtificialBank.IBAN;
import static de.haumacher.scriniarius.bank.parser.ArtificialBank.statement;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import junit.framework.Test;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.filing.ParserService;
import de.haumacher.scriniarius.filing.ReadingService;
import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Forms a language model fills in itself, for documents no parser is written for: who asks for one, what a person corrects and confirms, and what becomes of it when the
 * document is read again or a parser reads it. The model is scripted, and each test counts how often it is asked.
 */
@SuppressWarnings("javadoc")
public class TestFilledForms extends BasicTestCase {

	private static final String[] MARCH = { "02.|Beispiel Werke|250,50", "05.|Laden Beispiel|80,00-" };

	private static final String MARCH_BALANCES = "1.100,00 1.270,50";

	private static final String MARCH_FORM = filledStatement("03", MARCH_BALANCES, MARCH);

	private static final String[] ROWS = { "Kurswert|200,00 EUR", "Provision|4,50 EUR", "Zu Ihren Lasten|204,50 EUR" };

	private static final String PURCHASE_FORM = filledPurchase("03", "10", "20,00", ROWS);

	private static final String MARCH_BOOKED = "2031-03-02: Giro 250.50\n2031-03-05: Giro -80.00";

	private static final String PURCHASE_BOOKED = "2031-03-07: Artificial Fund 200.00 (10), Gebühren 4.50";

	private static final String APRIL_FORM = filledStatement("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-");

	/** The lines of the form that waits beside the confirmed one. */
	private static final String NEW_LINES = "d -> $d.get(`scriniarius:Document#newForm`).get(`scriniarius:AccountStatement#lines`)";

	private static final String UNCONFIRMED = "failed: A language model has filled in the form. Nothing is booked until somebody has compared it with the document and confirmed it, in the open items.";

	private Person _anna;

	private Person _ben;

	private TLObject _area;

	private TLObject _other;

	/** What the language model was asked for a form, and what it answers, the last answer again and again. */
	private final List<String> _asked = Collections.synchronizedList(new ArrayList<>());

	private volatile List<String> _answers = List.of();

	/** What the model copies from a scan. */
	private volatile String _copied = "Some text";

	private volatile String _kind = "Statement";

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
		_anna = account("forms-anna");
		_ben = account("forms-ben");
		_area = area("Home of Anna", _anna);
		_other = area("Home of Ben", _ben);
		ScriptedProvider.install((request, turn) -> {
			String messages = request.messages().toString();
			String instructions = request.systemPrompt();
			if (instructions.contains("You write a script")) {
				return Reply.text(answer(TYPE, SIGNATURE, SCRIPT));
			}
			if (instructions.contains("You sort documents of banks.")) {
				return Reply.text("1: AccountStatement");
			}
			if (!instructions.contains("You fill in the form of one document of a bank.")) {
				return Reply.text(messages.contains("Answer with OK.") ? "OK" : request.tools().isEmpty()
					? "{\"title\": \"Read by the model\", \"kind\": \"" + _kind + "\", \"numbers\": [], \"text\": \"" + _copied.replace("\n", "\\n") + "\"}" : "{\"tags\": [], \"persons\": []}");
			}
			_asked.add(messages);
			if (_silent) {
				throw new ProviderException(ProviderException.Kind.INVALID_REQUEST, 400, "Refused: " + messages);
			}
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
		return statement("03", MARCH_BALANCES, MARCH);
	}

	private static BinaryData april() {
		return statement("04", "1.270,50 1.170,50", "11.|Example Housing|100,00-");
	}

	/** A document the language model has read, as a statement or as a settlement. */
	private TLObject read(Person person, TLObject area, BinaryData file, String kind) throws Exception {
		_kind = kind;
		TLObject document = (TLObject) change(person, "area -> file -> scriniariusAddFile($area, null, $file.label(), $file, true)", area, file);
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
		if (!file.getContentType().startsWith("image/")) {
			// The service of the texts does not run.
			change(root(), "d -> $d.set(`scriniarius:Document#fileText`, \"Text\")", document);
		}
		return document;
	}

	private TLObject statementOfMarch() throws Exception {
		return read(_anna, _area, march(), "Statement");
	}

	private TLObject purchaseOfMarch() throws Exception {
		return read(_anna, _area, purchase("03", "10", "20,00", ROWS), "Securities settlement");
	}

	/** A statement whose form is confirmed. Somebody has added a note to its first payment. */
	private TLObject confirmedOfMarch() throws Exception {
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		confirm(_anna, document);
		change(_anna, "p -> $p.set(`scriniarius:Payment#notes`, 'A present')", payment("Beispiel Werke"));
		return document;
	}

	/** Gives the document another file, and waits until it is read. */
	private void replace(TLObject document, BinaryData file) throws Exception {
		change(_anna, "d -> f -> $d.set(`scriniarius:Document#file`, $f)", document, file);
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
	}

	/** The file with turned pages, or with one page more. */
	private static BinaryData edited(BinaryData file, int rotation, boolean withPage) throws Exception {
		try (PDDocument pdf = PdfDocuments.load(file.getStream().readAllBytes()); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			pdf.getPage(0).setRotation(rotation);
			if (withPage) {
				pdf.addPage(new PDPage());
			}
			pdf.save(out);
			return BinaryDataFactory.createBinaryData(out.toByteArray(), "application/pdf", file.getName());
		}
	}

	private static String notes(String payee) {
		return (String) eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment(payee));
	}

	private String confirmQuestion(TLObject document) {
		HistoryUtils.updateSessionRevision();
		return (String) english(_anna, "d -> scriniariusConfirmQuestion($d)", document);
	}

	private String takeBackQuestion(TLObject document) {
		HistoryUtils.updateSessionRevision();
		return (String) english(_anna, "d -> scriniariusTakeBackQuestion($d)", document);
	}

	private static String further(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return String.valueOf(eval(person, "d -> scriniariusFurtherAmounts($d).map(a -> $a['amount'] + ': ' + $a['line']).toList()", document)).replaceAll(" +", " ");
	}

	private static String parserState(TLObject document) {
		return (String) eval(root(), "d -> { s = $d.get(`scriniarius:Document#parserState`); if($s == null, null, $s.get(`tl.model:TLClassifier#name`)); }", document);
	}

	private static String origin(TLObject document) {
		HistoryUtils.updateSessionRevision();
		return (String) eval(root(), "d -> { s = $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:BankDocument#origin`); if($s == null, null, $s.get(`tl.model:TLClassifier#name`)); }", document);
	}

	private static void fill(Person person, TLObject document) {
		change(person, "d -> scriniariusFillForm($d)", document);
	}

	private static void confirm(Person person, TLObject document) {
		change(person, "d -> scriniariusConfirmForm($d)", document);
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
		return (String) english(person, "d -> scriniariusFormRefusal($d)", document);
	}

	private static Map<?, ?> waiting(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return map(english(person, "d -> scriniariusFormToConfirm($d)", document));
	}

	/** Has the form filled in with these answers. */
	private void filled(TLObject document, String... answers) throws Exception {
		_answers = List.of(answers);
		fill(_anna, document);
		awaitFilled(document);
	}

	private static void awaitFilled(TLObject document) throws Exception {
		startParsers();
		await("The language model is done.", () -> {
			Map<?, ?> progress = progress(root(), document);
			return progress == null || !Boolean.TRUE.equals(progress.get("running"));
		});
	}

	private static String items(Person person, TLObject area) {
		HistoryUtils.updateSessionRevision();
		return String.valueOf(english(person, "a -> scriniariusOpenItems($a).map(i -> $i['kind']).toList()", area));
	}

	/** The open items about the document itself. */
	private String asks(TLObject document) {
		HistoryUtils.updateSessionRevision();
		return String.valueOf(english(_anna, "a -> d -> scriniariusOpenItems($a).filter(i -> $i['object'] == $d).map(i -> $i['kind']).toList()", _area, document));
	}

	private static void readAgain(Person person, TLObject document) throws Exception {
		change(person, "d -> scriniariusReadAgain($d, true)", document);
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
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

	private static void assertContains(String expected, Object text) {
		assertTrue(String.valueOf(text), String.valueOf(text).contains(expected));
	}

	private TLObject giro() {
		return (TLObject) change(_anna, """
			area -> iban -> scriniariusAddAccount(new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Giro"), "EUR", true, [], $iban)""", _area, IBAN);
	}

	private void portfolio() {
		change(_anna, """
			area -> number -> {
			  dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Portfolio");
			  scriniariusSetPortfolio($dossier, $number);
			}""", _area, PORTFOLIO);
	}

	/** The payments: the day and what is posted where, with the units. */
	private static String payments() {
		HistoryUtils.updateSessionRevision();
		return ((List<?>) eval(root(), """
			all(`scriniarius:Payment`).map(p -> dateFormat("yyyy-MM-dd").format($p.get(`scriniarius:Payment#date`)) + ": " + $p.get(`scriniarius:Payment#postings`)
			  .map(x -> $x.get(`scriniarius:Posting#account`).container().get(`scriniarius:Dossier#name`) + " " + numberFormat("0.00").format($x.get(`scriniarius:Posting#amount`))
			    + if($x.get(`scriniarius:Posting#quantity`) == null, "", " (" + numberFormat("0.##").format($x.get(`scriniarius:Posting#quantity`)) + ")")).sort().join(", ")).toList()"""))
			.stream().map(row -> String.valueOf(row).replaceAll("(\\d),(\\d)", "$1.$2")).sorted().collect(Collectors.joining("\n"));
	}

	/** Changes the only settlement of the document as a person does on the page. */
	private static void correct(Person person, TLObject document, String change) {
		change(person, "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:SecuritiesDocument#settlements`).singleElement()" + change, document);
	}

	private static void delete(String payee) {
		change(root(), "p -> $p.delete()", payment(payee));
	}

	/** A parser for the statements, released by an administrator. */
	private static TLObject release(String script, TLObject sample) {
		return (TLObject) change(root(), """
			type -> signature -> script -> sample -> new(`scriniarius:Parser`)
			  ..set(`scriniarius:Parser#sample`, $sample)
			  ..set(`scriniarius:Parser#documentType`, $type)
			  ..set(`scriniarius:Parser#kind`, `scriniarius:BankDocumentKind#accountStatement`)
			  ..set(`scriniarius:Parser#signature`, $signature)
			  ..set(`scriniarius:Parser#script`, $script)
			  ..set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#active`)""", TYPE, SIGNATURE, script, sample);
	}

	public void testStatement() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		assertEquals("Reading asks for no form.", 0, _asked.size());
		assertEquals(Boolean.TRUE, eval(_anna, "d -> scriniariusHasForm($d)", document));
		assertNull(refusal(_anna, document));
		assertEquals("[noParser]", items(_anna, _area));
		filled(document, MARCH_FORM);
		assertEquals(1, _asked.size());
		assertNull(progress(_anna, document));
		assertEquals("proposed", origin(document));
		assertEquals(UNCONFIRMED, state(document));
		assertEquals("Nothing is booked.", "", payments());
		assertEquals("[filledForm]", items(_anna, _area));
		Map<?, ?> waiting = waiting(_anna, document);
		assertNull(waiting.get("problems"));
		assertNull(waiting.get("remarks"));
		assertEquals("The form is filled in already and waits for somebody to confirm it. If it is of no use, discard it first.", refusal(_anna, document));

		confirm(_anna, document);
		assertEquals("confirmed", origin(document));
		assertEquals("booked", state(document));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("[]", items(_anna, _area).replaceAll("payment(, )?", ""));
		assertNull(parserState(document));
		assertNull(waiting(_anna, document));
		assertEquals("Somebody has confirmed the form of this document already. \"Correct the form\" makes it editable again.", refusal(_anna, document));
		assertContains("ERROR_NO_FORM_TO_CONFIRM", failure(() -> confirm(_anna, document)));
		assertEquals(1, _asked.size());
	}

	public void testSettlement() throws Exception {
		portfolio();
		TLObject document = purchaseOfMarch();
		filled(document, PURCHASE_FORM);
		assertEquals(text(_anna, document), "proposed", origin(document));
		assertNull(waiting(_anna, document).get("problems"));
		assertEquals("", payments());
		confirm(_anna, document);
		assertEquals("booked", state(document));
		assertEquals(PURCHASE_BOOKED, payments());
		assertEquals(1, _asked.size());
	}

	/** A form that is confirmed waits for its account as any other one. */
	public void testAccountLater() throws Exception {
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		giro();
		assertEquals("An account books nothing that is not confirmed.", "", payments());
		assertEquals(UNCONFIRMED, state(document));
		change(root(), "all(`scriniarius:Dossier`).map(d -> $d.delete()).size()");
		confirm(_anna, document);
		assertTrue(state(document), state(document).startsWith("noAccount"));
		giro();
		assertEquals("booked", state(document));
		assertEquals(MARCH_BOOKED, payments());
	}

	/** What is not printed is left out after the second call. A person adds it, and nobody searches that in the text. */
	public void testNotPrinted() throws Exception {
		portfolio();
		TLObject document = purchaseOfMarch();
		String wrong = PURCHASE_FORM.replace("200,00 EUR", "210,00 EUR");
		filled(document, wrong, wrong);
		assertEquals(2, _asked.size());
		assertContains("gross: '210.00' is not printed in the document", _asked.get(1));
		Map<?, ?> waiting = waiting(_anna, document);
		assertEquals("What the document has to say for being booked is missing: Gross amount.", waiting.get("problems"));
		assertContains("Left out, since what the language model has given is not printed in the document or is no such value: Gross amount.", waiting.get("remarks"));
		failure(() -> confirm(_anna, document));
		assertEquals("", payments());

		correct(_anna, document, ".set(`scriniarius:Settlement#gross`, 201.0)");
		assertContains("204", waiting(_anna, document).get("problems"));
		failure(() -> confirm(_anna, document));
		correct(_anna, document, "..set(`scriniarius:Settlement#gross`, 200.0)..set(`scriniarius:Settlement#net`, 204.5)..set(`scriniarius:Settlement#name`, 'Written by hand')");
		assertNull("The sign follows from the kind.", waiting(_anna, document).get("problems"));
		confirm(_anna, document);
		assertEquals("booked", state(document));
		assertContains("Written by hand 200.00 (10)", payments());
		assertEquals(2, _asked.size());
	}

	/** A person corrects a line of a statement. */
	public void testCorrectedLine() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM.replace("Beispiel Werke", "Invented Works"));
		assertContains("Left out, since what the language model has given is not printed in the document or is no such value: Payee", waiting(_anna, document).get("remarks"));
		String line = "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).firstElement()";
		change(_anna, line + ".set(`scriniarius:StatementLine#amount`, 250.0)", document);
		assertContains("1,270.50", waiting(_anna, document).get("problems"));
		failure(() -> confirm(_anna, document));
		change(_anna, line + "..set(`scriniarius:StatementLine#amount`, 250.5)..set(`scriniarius:StatementLine#counterparty`, 'Beispiel Werke')", document);
		confirm(_anna, document);
		assertEquals(MARCH_BOOKED, payments());
		assertNotNull(payment("Beispiel Werke"));
		// A parser that reads the same finds the same lines.
		release(SCRIPT, document);
		readAgain(_anna, document);
		assertNull(origin(document));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("What is not printed is asked for once more.", 2, _asked.size());
	}

	/** A value that is printed at another line stays and is named at its own, without a second call. It is a hint, and a person decides. */
	public void testTextElsewhere() throws Exception {
		giro();
		String[] lines = { "02.|Beispiel Werke|250,50", "05.|Laden Beispiel|80,00-", "09.|Verein Muster|30,00-" };
		TLObject document = read(_anna, _area, statement("03", "1.100,00 1.240,50", lines), "Statement");
		assertEquals("[]", elsewhere(_anna, document));
		filled(document, filledStatement("03", "1.100,00 1.240,50", lines).replace("Beispiel Werke", "Verein Muster"));
		assertEquals("A text at another line costs no second call.", 1, _asked.size());
		assertEquals("[Verein Muster: Payee or payer]", elsewhere(_anna, document));
		assertEquals("[]", elsewhere(_ben, document));
		assertNull(waiting(_anna, document).get("problems"));
		assertNull(waiting(_anna, document).get("remarks"));
		change(_anna, "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).firstElement().set(`scriniarius:StatementLine#counterparty`, 'Beispiel Werke')",
			document);
		assertEquals("[]", elsewhere(_anna, document));
		confirm(_anna, document);
		assertEquals("[]", elsewhere(_anna, document));
	}

	private static String elsewhere(Person person, TLObject document) {
		HistoryUtils.updateSessionRevision();
		return String.valueOf(english(person, "d -> { index = scriniariusTextsElsewhere($d); $index.keySet().toList().map(l -> $l.get(`scriniarius:StatementLine#counterparty`) + ': ' + $index[$l]); }",
			document));
	}

	/** A person may also add and remove lines and charges. What is not complete yet is a problem and no error. */
	public void testLinesAndCharges() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		change(_anna, "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).lastElement().delete()", document);
		assertContains("do not add up", waiting(_anna, document).get("problems"));
		String lines = "d -> { s = $d.get(`scriniarius:Document#bankDocument`); line = new(`scriniarius:StatementLine`); $s.add(`scriniarius:AccountStatement#lines`, $line); }";
		change(_anna, lines, document);
		assertNotNull(waiting(_anna, document).get("problems"));
		String last = "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:AccountStatement#lines`).lastElement()";
		change(_anna, last + ".set(`scriniarius:StatementLine#amount`, -80.0)", document);
		assertContains("Day", waiting(_anna, document).get("problems"));
		failure(() -> confirm(_anna, document));
		change(_anna, last + ".set(`scriniarius:StatementLine#date`, dateFormat('yyyy-MM-dd').parse('2031-03-05'))", document);
		assertNull(waiting(_anna, document).get("problems"));
		confirm(_anna, document);
		assertEquals(MARCH_BOOKED, payments());

		portfolio();
		TLObject purchase = purchaseOfMarch();
		_asked.clear();
		filled(purchase, PURCHASE_FORM);
		change(root(), "all(`scriniarius:Payment`).map(p -> $p.delete()).size()");
		correct(_anna, purchase, ".get(`scriniarius:Settlement#charges`).firstElement().set(`scriniarius:SettlementCharge#amount`, 4.0)");
		assertNotNull(waiting(_anna, purchase).get("problems"));
		String settlement = "d -> { s = $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:SecuritiesDocument#settlements`).singleElement(); ";
		change(_anna, settlement + "$s.add(`scriniarius:Settlement#charges`, new(`scriniarius:SettlementCharge`)); }", purchase);
		assertContains("Kind of a fee or a tax", waiting(_anna, purchase).get("problems"));
		failure(() -> confirm(_anna, purchase));
		change(_anna, settlement + "$s.set(`scriniarius:Settlement#kind`, null); $s.add(`scriniarius:Settlement#executions`, new(`scriniarius:SettlementExecution`)); }", purchase);
		assertContains("Kind of the settlement", waiting(_anna, purchase).get("problems"));
		change(_anna, settlement + "$s.set(`scriniarius:Settlement#kind`, `scriniarius:SettlementKind#purchase`); }", purchase);
		change(_anna, settlement + """
			$s.get(`scriniarius:Settlement#charges`).lastElement()..set(`scriniarius:SettlementCharge#kind`, `scriniarius:ChargeKind#fee`)
			  ..set(`scriniarius:SettlementCharge#label`, 'Porto')..set(`scriniarius:SettlementCharge#amount`, 0.5); }""", purchase);
		assertNotNull("The further execution says nothing yet.", waiting(_anna, purchase).get("problems"));
		change(_anna, settlement + "$s.get(`scriniarius:Settlement#executions`).singleElement().delete(); }", purchase);
		assertNull(waiting(_anna, purchase).get("problems"));
		confirm(_anna, purchase);
		assertEquals("2031-03-07: Artificial Fund 200.00 (10), Gebühren 0.50, Gebühren 4.00", payments());
	}

	/** A model omits lines. Only the balances prove that none is missing. */
	public void testMissingLine() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, filledStatement("03", MARCH_BALANCES, MARCH[0]));
		assertEquals(2, _asked.size());
		assertEquals(Boolean.TRUE, progress(_anna, document).get("failed"));
		assertEquals(Boolean.TRUE, progress(_anna, document).get("form"));
		assertContains("The statement was not taken over: the balances do not prove that all lines were read", text(_anna, document));
		assertContains("1,270.50", text(_anna, document));
		assertEquals("none", state(document));
		assertEquals("[noParser]", items(_anna, _area));
		assertNull("Somebody may ask once more.", refusal(_anna, document));

		_asked.clear();
		filled(document, MARCH_FORM.replace("\"1.100,00\"", "null"));
		assertContains("was not found in the document", text(_anna, document));
		assertEquals("", payments());
	}

	public void testFailedTwice() throws Exception {
		TLObject document = statementOfMarch();
		filled(document, "I do not know.");
		assertEquals(2, _asked.size());
		assertEquals("The language model was asked twice and has not found what has to be in the form.", text(_anna, document));
		stopParsers();
		startParsers();
		Thread.sleep(300);
		assertEquals("Not by itself.", 2, _asked.size());

		_asked.clear();
		filled(document, "{\"kind\":\"None\"}");
		assertEquals(1, _asked.size());
		assertContains("does not take the document for what its kind says", text(_anna, document));

		_asked.clear();
		_silent = true;
		filled(document, MARCH_FORM);
		assertEquals("The language model did not answer.", text(_anna, document));
		assertEquals(1, _asked.size());
		_silent = false;
		_asked.clear();
		filled(document, MARCH_FORM);
		assertEquals("proposed", origin(document));
	}

	/** Nothing but the command costs anything. */
	public void testNeverByItself() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		TLObject purchase = purchaseOfMarch();
		startParsers();
		for (TLObject read : List.of(document, purchase)) {
			readAgain(_anna, read);
		}
		// The parser for the one document is released and withdrawn. It does not fit the other one.
		TLObject parser = release(SCRIPT, document);
		await("It is read by the parser.", () -> state(document).startsWith("booked"));
		change(root(), "p -> $p.set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#off`)", parser);
		readAgain(_anna, document);
		readAgain(_anna, purchase);
		stop();
		startReading();
		startParsers();
		Thread.sleep(300);
		assertEquals(0, _asked.size());
		filled(purchase, PURCHASE_FORM);
		assertEquals("Only the one somebody has asked for.", 1, _asked.size());
	}

	/** What is proposed or confirmed stays when the same file is read again. What somebody has deleted comes back then, since they ask for that. */
	public void testReadAgain() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		readAgain(_anna, document);
		assertEquals("proposed", origin(document));
		assertEquals("[filledForm]", items(_anna, _area));
		confirm(_anna, document);
		readAgain(_anna, document);
		assertEquals("confirmed", origin(document));
		assertEquals("booked", state(document));
		assertNull(parserState(document));
		assertEquals(MARCH_BOOKED, payments());

		delete("Laden Beispiel");
		change(_anna, "d -> scriniariusReadAgain($d, false)", document);
		awaitRead();
		assertEquals("2031-03-02: Giro 250.50", payments());
		readAgain(_anna, document);
		assertEquals(MARCH_BOOKED, payments());
		assertEquals(1, _asked.size());
	}

	/** A proposal is about the file it was filled in from. It stays with another one, and says so. */
	public void testOtherFile() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		replace(document, april());
		assertEquals("proposed", origin(document));
		assertEquals("[filledForm]", asks(document));
		assertContains("The document has got another file since the form was filled in.", waiting(_anna, document).get("remarks"));
		assertEquals(Boolean.TRUE, waiting(_anna, document).get("fileChanged"));
		assertEquals("", payments());
		assertEquals("Not by itself.", 1, _asked.size());

		_asked.clear();
		assertNull(refusal(_anna, document));
		filled(document, APRIL_FORM);
		assertNull(waiting(_anna, document).get("remarks"));
		assertEquals("The form is filled in already and waits for somebody to confirm it. If it is of no use, discard it first.", refusal(_anna, document));
		confirm(_anna, document);
		assertEquals("2031-04-11: Giro -100.00", payments());
		assertEquals("[]", asks(document));
	}

	/** The person has compared the form with the file as it is now. */
	public void testConfirmOtherFile() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		replace(document, april());
		confirm(_anna, document);
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("[]", asks(document));
		readAgain(_anna, document);
		assertEquals("[]", asks(document));
		assertEquals("confirmed", origin(document));
	}

	/** What a person has confirmed stays booked when the file is another one, and they are asked. */
	public void testLeave() throws Exception {
		giro();
		TLObject document = confirmedOfMarch();
		BinaryData former = (BinaryData) eval(root(), "d -> $d.get(`scriniarius:Document#file`)", document);
		replace(document, april());
		assertEquals("confirmed", origin(document));
		assertEquals("booked", state(document));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("[changedFile]", asks(document));
		readAgain(_anna, document);
		assertEquals("[changedFile]", asks(document));

		replace(document, former);
		assertEquals("It is the former file again.", "[]", asks(document));
		replace(document, april());
		assertEquals("[changedFile]", asks(document));
		change(_anna, "d -> scriniariusLeaveForm($d)", document);
		assertEquals("[]", asks(document));
		readAgain(_anna, document);
		assertEquals("[]", asks(document));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("A present", notes("Beispiel Werke"));
		assertEquals(1, _asked.size());
	}

	/** Turned pages and a file that was only saved again show the same. */
	public void testSamePages() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		replace(document, edited(march(), 90, false));
		assertNull(waiting(_anna, document).get("remarks"));
		confirm(_anna, document);
		replace(document, edited(march(), 180, false));
		replace(document, edited(march(), 0, false));
		assertEquals("confirmed", origin(document));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("[]", asks(document));
		assertEquals(1, _asked.size());
		assertContains("REFUSED_CONFIRMED", failure(() -> fill(_anna, document)));

		replace(document, edited(march(), 0, true));
		assertEquals("Another page.", "[changedFile]", asks(document));
		assertEquals(MARCH_BOOKED, payments());
	}

	/** The new form waits beside the confirmed one. Only when it is confirmed, too, something changes, and the person is asked before. */
	public void testFillAgain() throws Exception {
		giro();
		TLObject document = confirmedOfMarch();
		replace(document, april());
		_asked.clear();
		filled(document, APRIL_FORM);
		assertEquals(1, _asked.size());
		assertEquals("confirmed", origin(document));
		assertEquals("[filledForm]", asks(document));
		assertEquals(Boolean.TRUE, waiting(_anna, document).get("booked"));
		assertEquals(MARCH_BOOKED, payments());

		change(_anna, "d -> scriniariusDiscardForm($d)", document);
		assertEquals("[changedFile]", asks(document));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("confirmed", origin(document));

		filled(document, APRIL_FORM);
		String question = confirmQuestion(document);
		assertContains("The document is booked as the form says now.", question);
		assertContains("Beispiel Werke", question);
		assertFalse(question, question.contains("Laden Beispiel"));
		confirm(_anna, document);
		assertEquals("2031-04-11: Giro -100.00", payments());
		assertEquals("confirmed", origin(document));
		assertNull(waiting(_anna, document));
		assertEquals("[]", asks(document));
		readAgain(_anna, document);
		assertEquals("2031-04-11: Giro -100.00", payments());
		assertEquals("confirmed", origin(document));
	}

	/** Texts and days change where they are, without a question. */
	public void testCorrectTexts() throws Exception {
		giro();
		TLObject document = confirmedOfMarch();
		change(_anna, "d -> scriniariusCorrectForm($d)", document);
		assertEquals("[filledForm]", asks(document));
		assertEquals(Boolean.TRUE, waiting(_anna, document).get("booked"));
		assertNull(waiting(_anna, document).get("remarks"));
		assertEquals(MARCH_BOOKED, payments());
		assertNull("Nothing has changed.", confirmQuestion(document));
		change(_anna, NEW_LINES + ".firstElement()..set(`scriniarius:StatementLine#counterparty`, 'Muster Werke')..set(`scriniarius:StatementLine#date`, dateFormat('yyyy-MM-dd').parse('2031-03-03'))",
			document);
		assertNull(confirmQuestion(document));
		assertNotNull("Nothing has changed yet.", payment("Beispiel Werke"));
		confirm(_anna, document);
		assertEquals("2031-03-03: Giro 250.50\n2031-03-05: Giro -80.00", payments());
		assertEquals("A present", notes("Muster Werke"));
		assertEquals("[]", asks(document));
		assertEquals("confirmed", origin(document));
		assertEquals("It costs nothing.", 1, _asked.size());
	}

	/** An amount that changes takes the payment with it, and what a person has added to it. */
	public void testCorrectAmounts() throws Exception {
		giro();
		TLObject document = confirmedOfMarch();
		change(_anna, "d -> scriniariusCorrectForm($d)", document);
		assertContains("REFUSED_PROPOSED", failure(() -> change(_anna, "d -> scriniariusCorrectForm($d)", document)));
		change(_anna, NEW_LINES + ".firstElement().set(`scriniarius:StatementLine#amount`, 251.5)", document);
		assertNotNull(waiting(_anna, document).get("problems"));
		assertNull("It cannot be confirmed yet.", confirmQuestion(document));
		failure(() -> confirm(_anna, document));
		assertEquals(MARCH_BOOKED, payments());
		change(_anna, "d -> $d.get(`scriniarius:Document#newForm`).set(`scriniarius:AccountStatement#closingBalance`, 1271.5)", document);
		assertContains("Beispiel Werke", confirmQuestion(document));
		confirm(_anna, document);
		assertEquals("2031-03-02: Giro 251.50\n2031-03-05: Giro -80.00", payments());
		assertNull(notes("Beispiel Werke"));
		assertEquals("booked", state(document));
		assertEquals("confirmed", origin(document));
	}

	/** What somebody has deleted does not come back with a correction. */
	public void testCorrectDeleted() throws Exception {
		giro();
		TLObject document = confirmedOfMarch();
		delete("Laden Beispiel");
		change(_anna, "d -> scriniariusCorrectForm($d)", document);
		change(_anna, NEW_LINES + ".firstElement().set(`scriniarius:StatementLine#purpose`, 'Thanks')", document);
		confirm(_anna, document);
		assertEquals("2031-03-02: Giro 250.50", payments());
		assertEquals("A present", notes("Beispiel Werke"));
	}

	/** The payment of a settlement stays the same one when its amounts are corrected. */
	public void testCorrectSettlement() throws Exception {
		portfolio();
		TLObject document = purchaseOfMarch();
		filled(document, PURCHASE_FORM);
		confirm(_anna, document);
		assertEquals(PURCHASE_BOOKED, payments());
		change(_anna, "all(`scriniarius:Payment`).singleElement().set(`scriniarius:Payment#notes`, 'A present')");
		change(_anna, "d -> scriniariusCorrectForm($d)", document);
		change(_anna, """
			d -> {
			  s = $d.get(`scriniarius:Document#newForm`).get(`scriniarius:SecuritiesDocument#settlements`).singleElement();
			  $s.set(`scriniarius:Settlement#net`, $s.get(`scriniarius:Settlement#net`) - 1);
			  $s.get(`scriniarius:Settlement#charges`).singleElement().set(`scriniarius:SettlementCharge#amount`, 5.5);
			}""", document);
		assertNull(String.valueOf(waiting(_anna, document)), waiting(_anna, document).get("problems"));
		confirm(_anna, document);
		assertEquals(PURCHASE_BOOKED.replace("4.50", "5.50"), payments());
		assertEquals("A present", eval(root(), "all(`scriniarius:Payment`).singleElement().get(`scriniarius:Payment#notes`)"));
	}

	/** All that only the document has brought goes, and the question says what. */
	public void testTakeBack() throws Exception {
		giro();
		TLObject proposed = read(_anna, _area, april(), "Statement");
		filled(proposed, APRIL_FORM);
		assertNull(takeBackQuestion(proposed));
		assertContains("ERROR_NOT_CONFIRMED", failure(() -> change(_anna, "d -> scriniariusTakeBackForm($d)", proposed)));
		assertContains("ERROR_NOT_CONFIRMED", failure(() -> change(_anna, "d -> scriniariusCorrectForm($d)", proposed)));
		change(root(), "d -> $d.delete()", proposed);

		_asked.clear();
		TLObject document = confirmedOfMarch();
		replace(document, april());
		change(_anna, "d -> scriniariusCorrectForm($d)", document);
		String question = takeBackQuestion(document);
		assertContains("Payments that go: 2.", question);
		assertContains("Beispiel Werke", question);
		assertFalse(question, question.contains("Laden Beispiel"));
		change(_anna, "d -> scriniariusTakeBackForm($d)", document);
		assertEquals("", payments());
		assertEquals("none", state(document));
		assertNull(waiting(_anna, document));
		assertEquals("missing", parserState(document));
		assertEquals("[noParser]", asks(document));
		assertNull(refusal(_anna, document));
		assertEquals(1, _asked.size());
	}

	/** The text that was read from the former pages says nothing about the new ones. */
	public void testOtherScan() throws Exception {
		giro();
		_copied = "Nordlicht Testbank\nAuszug vom 01.03.2031 bis 28.03.2031\nIBAN " + IBAN
			+ "\nAnfang 1.100,00\n02.03.2031 Eingang Beispiel Werke 250,50\n05.03.2031 Ausgang Laden Beispiel 80,00-\nEnde 1.270,50";
		TLObject document = read(_anna, _area, BinaryDataFactory.createBinaryData(scan(), "application/pdf", "scan.pdf"), "Statement");
		filled(document, MARCH_FORM);
		confirm(_anna, document);
		stopReading();
		change(_anna, "d -> f -> $d.set(`scriniarius:Document#file`, $f)", document, BinaryDataFactory.createBinaryData(scan(Color.RED), "application/pdf", "scan.pdf"));
		// The service of the texts, which does not run, finds none.
		change(root(), "d -> $d..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`)..set(`scriniarius:Document#textState`, `scriniarius:TextState#scan`)", document);
		assertEquals(MARCH_BOOKED, payments());
		assertEquals("The document is a scan, and no text was read from its file so far. Have it read again first.", refusal(_anna, document));
		readAgain(_anna, document);
		assertEquals("[changedFile]", asks(document));
		assertNull(refusal(_anna, document));
		assertEquals(1, _asked.size());
	}

	/** A parser that fits the new file reads it. What is confirmed asks before a payment goes that somebody has added something to. */
	public void testParserForOtherFile() throws Exception {
		giro();
		TLObject document = confirmedOfMarch();
		change(_anna, "d -> scriniariusCorrectForm($d)", document);
		TLObject sample = read(_anna, _area, statement("05", "1.170,50 1.180,50", "11.|Muster Haus|10,00"), "Statement");
		release(SCRIPT, sample);
		startReading();
		await("The sample is read.", () -> "booked".equals(state(sample)));
		change(_anna, "d -> f -> $d.set(`scriniarius:Document#file`, $f)", document, april());
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertContains("readDifferently", asks(document));
		assertContains("2031-03-02: Giro 250.50", payments());
		assertEquals("A present", notes("Beispiel Werke"));
		change(_anna, "d -> scriniariusBookAgain($d)", document);
		assertEquals("2031-04-11: Giro -100.00\n2031-05-11: Giro 10.00", payments());
		assertNull("The parser has read the document now.", waiting(_anna, document));
		assertEquals("[]", asks(document));
	}

	/** A fee that the form does not have is named, and what follows from the form is not. */
	public void testFurtherAmounts() throws Exception {
		portfolio();
		String[] rows = { ROWS[0], ROWS[1], "Zwischensumme|204,50 EUR", "Lagergeld|3,20 EUR", "Anteil am Fonds|12,50 %", "Auftrag|4711", ROWS[2] };
		TLObject document = read(_anna, _area, purchase("03", "10", "20,00", rows), "Securities settlement");
		assertEquals("[]", further(_anna, document));
		filled(document, PURCHASE_FORM);
		assertEquals(text(_anna, document), "proposed", origin(document));
		assertEquals("[3,20 EUR: Lagergeld 3,20 EUR]", further(_anna, document));
		assertNull("It is no error.", waiting(_anna, document).get("problems"));
		assertNull(waiting(_anna, document).get("remarks"));
		assertEquals("[]", further(_ben, document));
		confirm(_anna, document);
		assertEquals("[]", further(_anna, document));

		TLObject statement = statementOfMarch();
		_asked.clear();
		filled(statement, MARCH_FORM);
		assertEquals("The balances prove its lines.", "[]", further(_anna, statement));
	}

	public void testDiscard() throws Exception {
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		readAgain(_anna, document);
		change(_anna, "d -> scriniariusDiscardForm($d)", document);
		assertEquals("none", state(document));
		assertEquals("missing", parserState(document));
		assertEquals("[noParser]", items(_anna, _area));
		assertNull(refusal(_anna, document));
		filled(document, MARCH_FORM);
		confirm(_anna, document);
		assertContains("ERROR_NO_FORM_TO_CONFIRM", failure(() -> change(_anna, "d -> scriniariusDiscardForm($d)", document)));
	}

	/** A parser takes the place of a proposal. What is confirmed follows if the parser reads the same, or asks. */
	public void testParserLater() throws Exception {
		giro();
		TLObject proposed = statementOfMarch();
		filled(proposed, MARCH_FORM);
		release(SCRIPT, proposed);
		startReading();
		await("It is read by the parser.", () -> "booked".equals(state(proposed)));
		assertNull(origin(proposed));
		assertEquals(Boolean.FALSE, eval(_anna, "d -> scriniariusHasForm($d)", proposed));
		assertEquals("A parser reads the document already.", refusal(_anna, proposed));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals(1, _asked.size());
	}

	public void testParserReadsTheSame() throws Exception {
		giro();
		TLObject other = read(_anna, _area, april(), "Statement");
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM.replace("\"Eingang\"", "null"));
		confirm(_anna, document);
		change(_anna, "p -> $p.set(`scriniarius:Payment#notes`, 'A present')", payment("Beispiel Werke"));
		release(SCRIPT, other);
		await("The other one is read.", () -> "booked".equals(state(other)));
		awaitRead();
		assertEquals("Not by itself.", "confirmed", origin(document));
		readAgain(_anna, document);
		assertNull(origin(document));
		assertEquals("booked", state(document));
		assertEquals(MARCH_BOOKED + "\n2031-04-11: Giro -100.00", payments());
		assertEquals("A present", eval(root(), "p -> $p.get(`scriniarius:Payment#notes`)", payment("Beispiel Werke")));
		assertEquals(1, _asked.size());
	}

	/** The person has confirmed another amount than the parser reads: they are asked. Booked or not makes no difference. */
	public void testParserReadsOtherwise() throws Exception {
		for (boolean isBooked : new boolean[] { true, false }) {
			if (isBooked) {
				giro();
			} else {
				change(root(), "all(`scriniarius:Document`).map(d -> $d.delete()).size() + all(`scriniarius:Dossier`).map(d -> $d.delete()).size() + all(`scriniarius:Parser`).map(d -> $d.delete()).size()");
			}
			TLObject document = statementOfMarch();
			filled(document, MARCH_FORM);
			change(_anna, """
				d -> {
				  s = $d.get(`scriniarius:Document#bankDocument`);
				  $s.get(`scriniarius:AccountStatement#lines`).firstElement().set(`scriniarius:StatementLine#amount`, 251.5);
				  $s.set(`scriniarius:AccountStatement#closingBalance`, 1271.5);
				}""", document);
			confirm(_anna, document);
			String before = isBooked ? "booked" : "noAccount";
			assertTrue(state(document), state(document).startsWith(before));
			release(SCRIPT, document);
			readAgain(_anna, document);
			assertEquals("confirmed", origin(document));
			assertTrue(state(document), state(document).startsWith(before));
			assertContains("readDifferently", items(_anna, _area));
			change(_anna, "d -> scriniariusLeaveAsBooked($d)", document);
			assertEquals("confirmed", origin(document));
			assertFalse(items(_anna, _area).contains("readDifferently"));
			readAgain(_anna, document);
			change(_anna, "d -> scriniariusBookAgain($d)", document);
			assertNull(origin(document));
			assertFalse(items(_anna, _area).contains("readDifferently"));
			if (isBooked) {
				assertEquals(MARCH_BOOKED, payments());
			}
		}
	}

	/** A parser that does not manage the document changes neither a proposal nor what is confirmed. */
	public void testParserDoesNotManage() throws Exception {
		giro();
		TLObject other = read(_anna, _area, statement("04", "1.270,50 1.270,50", "11.|Example Housing|100,00-", "12.|Example Housing|100,00"), "Statement");
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		release(SCRIPT.replace("Stand am Ende", "Stand zu Beginn"), other);
		await("The other one is read.", () -> "booked".equals(state(other)));
		awaitRead();
		assertEquals("proposed", origin(document));
		assertEquals(UNCONFIRMED, state(document));
		confirm(_anna, document);
		readAgain(_anna, document);
		assertEquals("confirmed", origin(document));
		assertEquals("booked", state(document));
		assertEquals(MARCH_BOOKED + "\n2031-04-11: Giro -100.00\n2031-04-12: Giro 100.00", payments());
		assertEquals("[]", items(_anna, _area).replaceAll("payment(, )?", ""));
	}

	/** Who has a form confirmed may have a parser written for the documents that come next. */
	public void testParserForConfirmed() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		confirm(_anna, document);
		assertNull(english(_anna, "d -> scriniariusParserRefusal($d)", document));
		change(_anna, "d -> scriniariusWriteParser($d)", document);
		assertEquals("A parser is already being written for the document.", english(_anna, "d -> scriniariusParserRefusal($d)", document));
		awaitFilled(document);
		TLObject parser = (TLObject) progress(root(), document).get("parser");
		assertNotNull(text(root(), document), parser);
		change(root(), "p -> $p.set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#active`)", parser);
		await("The document it was written for is read by it.", () -> origin(document) == null);
		awaitRead();
		assertEquals("booked", state(document));
		assertEquals(MARCH_BOOKED, payments());
		assertEquals(1, _asked.size());
	}

	/** The pages of a scan go to the model, and its values are searched in what was read from them before. */
	public void testScan() throws Exception {
		giro();
		_copied = "Nordlicht Testbank\nAuszug vom 01.03.2031 bis 28.03.2031\nIBAN " + IBAN
			+ "\nAnfang 1.100,00\n02.03.2031 Eingang Beispiel Werke 250,50\n05.03.2031 Ausgang Lager Beispiel 80,00-\nEnde 1.270,50";
		// A picture with what the scanner has printed beside it is no text of the file.
		TLObject document = read(_anna, _area, BinaryDataFactory.createBinaryData(scan(), "application/pdf", "scan.pdf"), "Statement");
		assertNull(refusal(_anna, document));
		filled(document, MARCH_FORM);
		assertEquals(text(_anna, document), "proposed", origin(document));
		assertFalse("The text could repeat a mistake.", _asked.get(0).contains("Lager"));
		Object remarks = waiting(_anna, document).get("remarks");
		assertContains("The file is a scan without a text of its own.", remarks);
		assertContains("is no such value: Payee", remarks);
		assertEquals("", payments());
		confirm(_anna, document);
		assertEquals(MARCH_BOOKED, payments());
	}

	/** The model of the tests reads no pictures. */
	public void testPicture() throws Exception {
		TLObject document = read(_anna, _area, BinaryDataFactory.createBinaryData(picture(), "image/png", "scan.png"), "Statement");
		change(root(), "d -> $d.set(`scriniarius:Document#kind`, scriniariusKindNamed(\"Statement\"))", document);
		assertEquals("The document is a scan, and no text was read from its file so far. Have it read again first.", refusal(_anna, document));
		change(root(), "d -> $d..set(`scriniarius:Document#textState`, `scriniarius:TextState#known`)..set(`scriniarius:Document#fullText`, \"Text\")", document);
		assertContains("pictures", refusal(_anna, document));
		assertContains("REFUSED_NOT_SEEN", failure(() -> fill(_anna, document)));
	}

	private static byte[] scan() throws IOException {
		return scan(Color.BLACK);
	}

	private static byte[] scan(Color color) throws IOException {
		try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			PDPage page = new PDPage();
			pdf.addPage(page);
			try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
				BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
				image.setRGB(0, 0, color.getRGB());
				content.drawImage(LosslessFactory.createFromImage(pdf, image), 0, 0, page.getMediaBox().getWidth(), page.getMediaBox().getHeight());
				content.beginText();
				content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 8);
				content.newLineAtOffset(20, 20);
				content.showText("Page 1");
				content.endText();
			}
			pdf.save(out);
			return out.toByteArray();
		}
	}

	private static byte[] picture() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", out);
		return out.toByteArray();
	}

	/** Who cannot see the document learns nothing, and who may only read it can do nothing. */
	public void testRights() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		assertEquals(Boolean.FALSE, eval(_ben, "d -> scriniariusHasForm($d)", document));
		assertNull(refusal(_ben, document));
		failure(() -> fill(_ben, document));
		filled(document, MARCH_FORM);
		assertNull(waiting(_ben, document));
		failure(() -> confirm(_ben, document));
		failure(() -> change(_ben, "d -> scriniariusDiscardForm($d)", document));
		assertEquals("[]", items(_ben, _other));
		assertEquals("proposed", origin(document));
		assertEquals("", payments());

		TLObject purchase = read(_anna, _area, purchase("03", "10", "20,00", ROWS[0], ROWS[1], ROWS[2], "Lagergeld|3,20 EUR"), "Securities settlement");
		_asked.clear();
		filled(purchase, PURCHASE_FORM);
		assertEquals("[3,20 EUR: Lagergeld 3,20 EUR]", further(_anna, purchase));
		assertEquals("[]", further(_ben, purchase));

		confirm(_anna, document);
		change(_anna, "p -> $p.set(`scriniarius:Payment#notes`, 'A present')", payment("Beispiel Werke"));
		change(_anna, "d -> scriniariusCorrectForm($d)", document);
		change(_anna, "d -> $d.get(`scriniarius:Document#newForm`).get(`scriniarius:AccountStatement#lines`).map(l -> $l.delete())", document);
		for (String question : List.of("ConfirmQuestion", "TakeBackQuestion", "ConfirmedFormRefusal")) {
			assertNull(eval(_ben, "d -> scriniarius" + question + "($d)", document));
		}
		change(_anna, "d -> scriniariusDiscardForm($d)", document);
		for (String command : List.of("CorrectForm", "LeaveForm", "TakeBackForm")) {
			failure(() -> change(_ben, "d -> scriniarius" + command + "($d)", document));
		}
		failure(() -> change(_ben, "d -> f -> scriniariusFormFileReplaced($d, $f)", document, march()));
		assertEquals("confirmed", origin(document));
		assertEquals(MARCH_BOOKED, payments());
		assertFalse("Nothing of another area or of the user goes to the model.", _asked.toString().contains("Home of") || _asked.toString().contains("forms-anna"));
	}

	/** The form goes with its document into another area, and is confirmed there. */
	public void testOtherArea() throws Exception {
		giro();
		TLObject document = statementOfMarch();
		filled(document, MARCH_FORM);
		change(root(), "d -> a -> $d.set(`scriniarius:Document#area`, $a)", document, _other);
		assertEquals(UNCONFIRMED, state(document));
		assertEquals("[]", items(_anna, _area));
		assertEquals("[filledForm]", items(_ben, _other));
		confirm(_ben, document);
		assertTrue(state(document), state(document).startsWith("noAccount"));
		assertEquals("", payments());
	}

	/** What a portfolio holds records no payment. A position a person has added is empty at first. */
	public void testHoldings() throws Exception {
		portfolio();
		TLObject document = read(_anna, _area, holdings("06", "500,00 EUR", "XX000TEST010|Artificial Fund|40|12,50|500,00"), "Statement");
		filled(document, """
			{"kind": "DepotStatement", "bank": "Nordlicht Testbank", "portfolio": "%s", "day": "28.06.2031", "total": "500,00 EUR",
			 "positions": [{"isin": "XX000TEST010", "name": "Artificial Fund", "quantity": "40", "price": "12,50", "value": "500,00"}]}""".formatted(PORTFOLIO));
		assertEquals(text(_anna, document), "proposed", origin(document));
		assertNull(String.valueOf(waiting(_anna, document)), waiting(_anna, document).get("problems"));
		change(_anna, "d -> $d.get(`scriniarius:Document#bankDocument`).add(`scriniarius:PortfolioStatement#positions`, new(`scriniarius:StatedPosition`))", document);
		assertNotNull(waiting(_anna, document).get("problems"));
		failure(() -> confirm(_anna, document));
		change(_anna, "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:PortfolioStatement#positions`).lastElement().delete()", document);
		confirm(_anna, document);
		assertEquals("recorded", state(document));
		assertEquals("", payments());
	}

	public void testRefusals() throws Exception {
		TLObject document = read(_anna, _area, march(), "Letter");
		change(root(), "d -> $d.set(`scriniarius:Document#kind`, null)", document);
		assertEquals(Boolean.FALSE, eval(_anna, "d -> scriniariusHasForm($d)", document));
		assertContains("There is no form for documents of this kind.", refusal(_anna, document));
		assertContains("REFUSED_NO_FORM", failure(() -> fill(_anna, document)));
		change(root(), "d -> $d.delete()", document);

		TLObject statement = statementOfMarch();
		_answers = List.of(MARCH_FORM);
		fill(_anna, statement);
		assertEquals("The language model is already filling in the form of the document.", refusal(_anna, statement));
		assertEquals("The language model is already filling in the form of the document.", english(_anna, "d -> scriniariusParserRefusal($d)", statement));
		assertEquals("The language model fills in the form as soon as it is done with what was requested before. You can leave this page.", text(_anna, statement));
		change(root(), "d -> scriniariusNoParser($d)", statement);
		startParsers();
		Thread.sleep(300);
		assertEquals("It was given up.", 0, _asked.size());
	}

	/** Work that was cut off goes on with the calls that are left: two for one click. */
	public void testRestart() throws Exception {
		TLObject document = statementOfMarch();
		_answers = List.of(MARCH_FORM);
		_hold = new CountDownLatch(1);
		fill(_anna, document);
		startParsers();
		await("It is being filled in.", () -> _asked.size() == 1);
		assertEquals("The language model is filling in the form: attempt 1 of at most 2. This can take a few minutes. You can leave this page.", text(_anna, document));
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
		assertEquals("The answer of the cut off request is dropped.", "none", state(document));
		assertEquals(Boolean.TRUE, progress(_anna, document).get("running"));
		awaitFilled(document);
		assertEquals("proposed", origin(document));
		assertEquals(2, _asked.size());

		// The one that was cut off counts.
		change(_anna, "d -> scriniariusDiscardForm($d)", document);
		cutOff(document, 1, "I do not know.");
		assertEquals(1, _asked.size());
		assertEquals("The language model was asked twice and has not found what has to be in the form.", text(_anna, document));

		cutOff(document, 2, MARCH_FORM);
		assertEquals("Filling in the form was cut off, e.g. by a restart of the application. The language model was asked twice already, so it does not begin again by itself.",
			text(_anna, document));
		assertEquals(0, _asked.size());
	}

	/** Asks for the form, and finds it as a restart does that has happened during one of the calls. */
	private void cutOff(TLObject document, int call, String answer) throws Exception {
		stopParsers();
		_asked.clear();
		_answers = List.of(answer);
		fill(_anna, document);
		change(root(), "d -> call -> $d.get(`scriniarius:Document#parserRequest`)..set(`scriniarius:ParserRequest#round`, $call)"
			+ "..set(`scriniarius:ParserRequest#state`, `scriniarius:ParserRequestState#writing`)", document, Integer.valueOf(call));
		awaitFilled(document);
	}

	/** Nobody has asked to have the new file sent. */
	public void testFileChangedMeanwhile() throws Exception {
		TLObject document = statementOfMarch();
		_answers = List.of(MARCH_FORM);
		fill(_anna, document);
		Thread.sleep(50);
		replace(document, april());
		awaitFilled(document);
		assertEquals("It had not begun.", 0, _asked.size());
		String changed = "The document has got another file meanwhile, so its form was not filled in. Ask for it again if you still need it.";
		assertEquals(changed, text(_anna, document));

		stopParsers();
		_hold = new CountDownLatch(1);
		fill(_anna, document);
		startParsers();
		await("It is being filled in.", () -> _asked.size() == 1);
		Thread.sleep(50);
		replace(document, march());
		CountDownLatch hold = _hold;
		_hold = null;
		hold.countDown();
		await("The language model is done.", () -> !Boolean.TRUE.equals(progress(_anna, document).get("running")));
		Thread.sleep(300);
		assertEquals("Only the one somebody has asked for.", 1, _asked.size());
		assertEquals(changed, text(_anna, document));
		assertEquals("none", state(document));
	}

	/** A parser that is released meanwhile reads the document for nothing. */
	public void testReleasedMeanwhile() throws Exception {
		TLObject document = statementOfMarch();
		_answers = List.of(MARCH_FORM);
		fill(_anna, document);
		release(SCRIPT, document);
		startReading();
		await("It is read.", () -> !"none".equals(state(document)));
		assertNull("It is not wanted any more.", progress(_anna, document));
		startParsers();
		Thread.sleep(300);
		assertTrue(state(document), state(document).startsWith("noAccount"));
		assertNull(origin(document));
		assertEquals(0, _asked.size());
	}

	/** A document that comes back has its form, and whether it is confirmed. */
	public void testRestore() throws Exception {
		giro();
		for (boolean isConfirmed : new boolean[] { false, true }) {
			TLObject document = statementOfMarch();
			_asked.clear();
			filled(document, MARCH_FORM);
			if (isConfirmed) {
				confirm(_anna, document);
			}
			change(_anna, "d -> $d.delete()", document);
			assertEquals("", payments());
			change(_anna, "a -> scriniariusRestore(scriniariusDeletedDocuments($a, 10).firstElement())", _area);
			TLObject restored = (TLObject) eval(_anna, "all(`scriniarius:Document`).singleElement()");
			assertEquals(isConfirmed ? "confirmed" : "proposed", origin(restored));
			assertEquals(isConfirmed ? MARCH_BOOKED : "", payments());
			readAgain(_anna, restored);
			assertEquals(isConfirmed ? "confirmed" : "proposed", origin(restored));
			change(root(), "d -> $d.delete()", restored);
		}
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestFilledForms.class, ReadingService.Module.INSTANCE, ParserService.Module.INSTANCE,
			AgentExecutionStore.Module.INSTANCE, WebDavService.Module.INSTANCE, ResourcesModule.Module.INSTANCE);
	}

}
