/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ProviderException;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.bank.parser.ArtificialAccountCsv;
import de.haumacher.scriniarius.bank.parser.ArtificialBankStatement;
import de.haumacher.scriniarius.bank.parser.ArtificialBuySettlement;
import de.haumacher.scriniarius.bank.parser.ArtificialDepotLetters;
import de.haumacher.scriniarius.bank.parser.ArtificialHoldings;
import de.haumacher.scriniarius.bank.parser.ArtificialPayPalCsv;
import de.haumacher.scriniarius.bank.parser.ArtificialStatementLayout;
import de.haumacher.scriniarius.filing.ReadingService;

/**
 * The documents of a bank in the queue of the reading: a parser reads them, never the language model, and they are booked
 * and filed.
 */
public class TestBankReading extends BasicTestCase {

	private static final Line RENT = line("03.01.", "Example Housing", "Rent January", "-800.00");

	private static final Line PAY = line("28.01.", "Example Works", "Pay January", "2500.00");

	private Person _anna;

	private TLObject _area;

	/** What the language model was asked for. */
	private final List<String> _asked = Collections.synchronizedList(new ArrayList<>());

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		stopReading();
		HistoryUtils.updateSessionRevision();
		clearArchive();
		kinds();
		resume();
		_anna = FilingFixture.account("bank-reading-anna");
		_area = area("Home of Anna", _anna);
		model(null);
		config().update(config().descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL), Long.valueOf(300));
	}

	@Override
	protected void tearDown() throws Exception {
		stopReading();
		config().reset(config().descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL));
		resume();
		super.tearDown();
	}

	/** A model that answers, or fails with the given message. */
	private void model(String failure) {
		ScriptedProvider.install((request, turn) -> {
			String messages = request.messages().toString();
			_asked.add(messages);
			if (failure != null) {
				throw new ProviderException(ProviderException.Kind.INVALID_REQUEST, 400, failure);
			}
			return Reply.text(messages.contains("Answer with OK.") ? "OK" : request.tools().isEmpty()
				? "{\"title\": \"Read by the model\", \"numbers\": [], \"text\": \"Some text\"}" : "{\"tags\": [], \"persons\": []}");
		});
	}

	private static BinaryData january() {
		return statement("01.01.", "31.01.", "100.00", RENT, PAY);
	}

	private static BinaryData march() {
		return statement("01.03.", "31.03.", "1800.00", line("03.03.", "Example Housing", "Rent March", "-800.00"));
	}

	/** The file as an upload brings it. */
	private TLObject upload(BinaryData file, Object dossier) {
		return (TLObject) change(_anna, "area -> dossier -> file -> scriniariusAddFile($area, $dossier, $file.label(), $file, true)", _area, dossier, file);
	}

	private TLObject account(String name, String iban) {
		return (TLObject) change(_anna, """
			area -> name -> iban -> {
			  dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, $name);
			  scriniariusAddAccount($dossier, "EUR", true, [], $iban);
			}""", _area, name, iban);
	}

	private static String filing(TLObject document) {
		return (String) eval(root(), """
			d -> [$d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`), $d.get(`scriniarius:Document#dossiers`).map(x -> label($x)).join(", ")]
			  .filter(x -> !$x.isEmpty()).join(": ")""", document);
	}

	private static Object value(TLObject document, String attribute) {
		return eval(root(), "d -> $d.get(`scriniarius:Document#" + attribute + "`)", document);
	}

	private void read() throws Exception {
		startReading();
		awaitRead();
		HistoryUtils.updateSessionRevision();
	}

	/** Title, date, kind, bank and numbers come from the parser, and nobody asks the language model for anything. */
	public void testDescription() throws Exception {
		TLObject document = upload(january(), null);
		assertEquals("pending", filing(document));
		read();

		assertEquals("The language model is not asked.", List.of(), _asked);
		assertEquals("unmatched", filing(document));
		assertEquals("noAccount: No account of this area has the IBAN " + IBAN + ". The document is booked as soon as one gets it.", state(document));
		assertEquals("Kontoauszug Januar 2031", value(document, "name"));
		assertEquals("2031-01-31", eval(root(), "d -> dateFormat(\"yyyy-MM-dd\").format($d.get(`scriniarius:Document#documentDate`))", document));
		assertEquals("01/2031", value(document, "period"));
		assertEquals(kind("Statement"), value(document, "kind"));
		assertEquals("ING", eval(root(), "d -> label($d.get(`scriniarius:Document#correspondent`))", document));
		assertNull(value(document, "summary"));
		assertTrue(String.valueOf(value(document, "fullText")).contains("Rent January"));
		assertEquals("[IBAN " + IBAN + ", Kontonummer 2233445566]", String.valueOf(eval(root(), """
			d -> $d.get(`scriniarius:Document#numbers`).map(n -> $n.get(`scriniarius:DocumentNumber#label`) + " " + $n.get(`scriniarius:DocumentNumber#number`))""", document)));

		// Nor later, when the numbers of older documents are looked for.
		change(root(), "d -> $d.set(`scriniarius:Document#numbersRead`, null)", document);
		stopReading();
		startReading();
		await("The numbers are read.", () -> Boolean.TRUE.equals(value(document, "numbersRead")));
		assertEquals(List.of(), _asked);
	}

	/** A document of each parser the application comes with: none of them is a question to the language model. A new parser needs a document here. */
	public void testEveryParser() throws Exception {
		Map<String, byte[]> files = new TreeMap<>(Map.of(
			"ING/Bestandsdetails", ArtificialHoldings.SINGLE.toPdf(),
			"ING/Bestandsveraenderung", ArtificialDepotLetters.transferIn("1", "5 Stück", "05.03.2031"),
			"ING/Depotbewertung", ArtificialDepotLetters.valuation("1.000,00", ArtificialDepotLetters.WITH_COST),
			"ING/Ertragsabrechnung", ArtificialDepotLetters.olderDividend("BLZ"),
			"ING/Jahresdepotauszug", ArtificialDepotLetters.olderStatement("1,25"),
			"ING/Kontoauszug", ArtificialBankStatement.FIRST.toPdf(),
			"ING/Kostenaufstellung", ArtificialDepotLetters.costReport("30,00 EUR"),
			"ING/Orderstreichung", ArtificialDepotLetters.orderLetter("Ihre Order vom 16.02.2031 wurde gelöscht."),
			"ING/Umsatzanzeige", ArtificialAccountCsv.EXPORT.toBytes(),
			"ING/Wertpapierabrechnung", ArtificialBuySettlement.SINGLE_ORDER.toPdf()));
		files.put("ING/Auftragsbestaetigung",
			ArtificialDepotLetters.orderAccepted("Kauf", "Ihren Auftrag vom 16.02.2031 haben wir wie folgt vorgemerkt:", "7,50 EUR", true));
		files.put("ING/Vorabpauschale", ArtificialDepotLetters.advanceTax("300,00", "- 58,44"));
		files.put("ING/Entgeltaufstellung", ArtificialDepotLetters.accountFees(IBAN, "17,88 EUR"));
		files.put("PayPal/Aktivitaeten", ArtificialPayPalCsv.EXPORT.toBytes());
		Path directory = Path.of("src/main/webapp/WEB-INF/parsers");
		try (Stream<Path> scripts = Files.walk(directory)) {
			assertEquals(files.keySet(), scripts.map(script -> directory.relativize(script).toString().replace('\\', '/')).filter(name -> name.endsWith(".tlscript"))
				.map(name -> name.substring(0, name.length() - ".tlscript".length())).collect(Collectors.toCollection(TreeSet::new)));
		}
		Map<String, TLObject> documents = new TreeMap<>();
		files.forEach((type, content) -> {
			boolean isPdf = new String(content, 0, 4, StandardCharsets.ISO_8859_1).equals("%PDF");
			documents.put(type, upload(BinaryDataFactory.createBinaryData(content, isPdf ? "application/pdf" : "text/csv", type.replace('/', '-') + (isPdf ? ".pdf" : ".csv")), null));
		});
		read();
		documents.forEach((type, document) -> {
			assertFalse(type, "pending".equals(filing(document)));
			assertEquals(type.replace('/', ':'), eval(root(), "d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:BankDocument#documentType`)", document));
		});
		assertEquals("The language model is not asked.", List.of(), _asked);
	}

	/** What waits is booked and filed with the account, what comes later goes there without a question. */
	public void testAccount() throws Exception {
		TLObject first = upload(january(), null);
		TLObject third = upload(march(), null);
		read();

		TLObject account = account("ING Girokonto", IBAN);
		assertEquals("filed: ING Girokonto", filing(first));
		assertEquals("filed: ING Girokonto", filing(third));
		assertEquals("""
			2030-12-31 Opening balance 100.00 = 100.00
			2031-01-03 Example Housing -800.00 = -700.00
			2031-01-28 Example Works 2500.00 = 1800.00
			2031-02-28 Statement missing, Feb 1, 2031 to Feb 28, 2031 0.00 = 1800.00
			2031-03-03 Example Housing -800.00 = 1000.00""", lines(account));

		TLObject second = upload(statement("01.02.", "28.02.", "1800.00", line("03.02.", "Example Housing", "Rent February", "-800.00"),
			line("26.02.", "Example Works", "Pay February", "800.00")), null);
		awaitRead();
		assertEquals("filed: ING Girokonto", filing(second));
		assertFalse(lines(account).contains("missing"));
		assertEquals(List.of(), _asked);
	}

	/** A document a person has put into a dossier stays there, and only there. It is booked all the same. */
	public void testOtherDossier() throws Exception {
		TLObject account = account("Giro", IBAN);
		dossiers(_area, List.of("Tax 2031"));
		TLObject document = upload(january(), eval(root(), "all(`scriniarius:Dossier`).filter(d -> label($d) == \"Tax 2031\").singleElement()"));
		read();

		assertEquals("filed: Tax 2031", filing(document));
		assertEquals("booked", state(document));
		assertTrue(lines(account).contains("Example Works"));
	}

	/** Marks put it into further dossiers, but not into one above that of the account. */
	public void testMarks() throws Exception {
		account("Giro", IBAN);
		dossiers(_area, List.of("Bank", "Bank/2031"));
		mark(_area, "Bank", null, "ING");
		dossiers(_area, List.of("Papers"));
		mark(_area, "Papers", "2233445566", null);
		change(root(), "all(`scriniarius:Dossier`).filter(d -> label($d) == \"Giro\").singleElement().set(`scriniarius:Dossier#parent`, all(`scriniarius:Dossier`).filter(d -> label($d) == \"Bank\").singleElement())");
		TLObject document = upload(january(), null);
		read();

		assertEquals("filed: Giro, Papers", eval(root(), """
			d -> "filed: " + $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).sort().join(", ")""", document));
	}

	/** The correspondent the archive has for the bank is taken, also if it is called like the company. A new one gets its other names. */
	public void testCorrespondentOfBank() throws Exception {
		change(root(), "area -> name -> new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $name)",
			_area, "ING-DiBa AG");
		upload(january(), null);
		read();
		assertEquals("[ING-DiBa AG]", correspondents());

		change(root(), "all(`scriniarius:Correspondent`).map(c -> $c.delete())");
		upload(march(), null);
		awaitRead();
		assertEquals("[ING, ING-DiBa AG, ING-DiBa]", correspondents());
	}

	private String correspondents() {
		return String.valueOf(eval(root(), "all(`scriniarius:Correspondent`).flatMap(c -> scriniariusNames($c))"));
	}

	/** The statements of a current account print no period: they follow each other by their balances, and a missing one is noticed. */
	public void testCurrentAccount() throws Exception {
		TLObject first = upload(current("31.01.2031", "100,00", "50,00", "05.01.2031", "-50,00"), null);
		TLObject third = upload(current("31.03.2031", "20,00", "10,00", "05.03.2031", "-10,00"), null);
		read();
		TLObject account = account("Giro", IBAN);
		assertEquals("booked", state(first));
		assertEquals("booked", state(third));
		assertTrue(lines(account), lines(account).contains("Statement missing"));

		TLObject second = upload(current("28.02.2031", "50,00", "20,00", "05.02.2031", "-30,00"), null);
		awaitRead();
		assertEquals("filed: Giro", filing(second));
		assertFalse(lines(account), lines(account).contains("missing") || lines(account).contains("iffers"));
		assertEquals(List.of(), _asked);
	}

	private static BinaryData current(String date, String before, String after, String day, String amount) {
		byte[] pdf = new ArtificialStatementLayout().stacked().accountLine("Girokonto Nummer 2233445566").title("Kontoauszug").footerLine("Internet: www.ing.de").date(date)
			.balances(before + " Euro", after + " Euro").tableBalance(after)
			.page("1 von 1", ArtificialStatementLayout.dated(day, day, amount, List.of("Lastschrift", "Example Shop"), "Order"))
			.toPdf();
		return BinaryDataFactory.createBinaryData(pdf, "application/pdf", "Girokonto.pdf");
	}

	/** The fees of a year belong to the account, but book nothing and stand for no statement, whether the account is there before or after. */
	public void testAccountFees() throws Exception {
		TLObject early = upload(fees("17,88 EUR"), null);
		upload(january(), null);
		upload(march(), null);
		read();
		assertEquals("unmatched", filing(early));
		assertEquals("Kosteninformation 2030", value(early, "name"));
		assertEquals(kind("Letter"), value(early, "kind"));

		TLObject account = account("Giro", IBAN);
		assertEquals("filed: Giro", filing(early));
		assertEquals("nothingToBook", state(early));
		String lines = lines(account);
		assertTrue(lines, lines.startsWith("2030-12-31 Opening balance 100.00 = 100.00") && lines.contains("Statement missing"));

		TLObject late = upload(fees("18,00 EUR"), null);
		awaitRead();
		assertEquals("filed: Giro", filing(late));
		assertEquals("nothingToBook", state(late));
		assertEquals(lines, lines(account));
		assertEquals(List.of(), _asked);
	}

	private static BinaryData fees(String amount) {
		return BinaryDataFactory.createBinaryData(ArtificialDepotLetters.accountFees(IBAN, amount), "application/pdf", "Entgeltaufstellung.pdf");
	}

	/** What a statement says about its payments is no reason to file it with those who were paid. */
	public void testMarksOfPayees() throws Exception {
		account("Giro", IBAN);
		dossiers(_area, List.of("Insurance", "Hosting"));
		mark(_area, "Insurance", "72000001.7", null);
		mark(_area, "Hosting", "K 1234567", null);
		TLObject document = upload(statement("01.01.", "31.01.", "2000.00", line("03.01.", "Example Insurance", "72000001.7 Life", "-80.00"),
			line("05.01.", "Example Hosting", "Customer K1234567", "-5.00")), null);
		read();

		assertTrue(String.valueOf(value(document, "fullText")).contains("K1234567"));
		assertEquals("filed: Giro", filing(document));
	}

	/** While the model does not answer, a statement does not wait behind a letter. */
	public void testModelDoesNotAnswer() throws Exception {
		model("Nobody at home");
		TLObject letter = upload(BinaryDataFactory.createBinaryData(pdf("A letter"), "application/pdf", "letter.pdf"), null);
		startReading();
		await("The problem is known.", () -> eval(root(), "`scriniarius#ROOT`.get(`scriniarius:Archive#readingProblem`)") != null);

		TLObject statement = upload(january(), null);
		TLObject export = upload(export("15.02.", "01.01.", "15.02.", "1800.00", RENT, PAY), null);
		TLObject similar = upload(BinaryDataFactory.createBinaryData(
			new String(readAll(export("15.02.", "01.01.", "15.02.", "1800.00", RENT)), StandardCharsets.ISO_8859_1).replace("Betrag", "Etwas")
				.getBytes(StandardCharsets.ISO_8859_1), "text/csv", "similar.csv"), null);
		for (TLObject document : List.of(statement, export, similar)) {
			await("It is not kept waiting.", () -> "unmatched".equals(filing(document)));
		}

		assertEquals("pending", filing(letter));
		assertTrue(state(statement).startsWith("noAccount"));
		assertTrue(state(export).startsWith("noAccount"));
		assertEquals("Kontoumsätze Januar–Februar 2031", value(export, "name"));
		assertEquals("none", state(similar));
		assertEquals("similar", value(similar, "name"));
		assertEquals("Only the letter and the question for the answer.", List.of(), _asked.stream().filter(text -> text.contains("Kontoauszug")).toList());

		model(null);
		await("The letter is read later.", () -> "unmatched".equals(filing(letter)));
		assertEquals("Read by the model", value(letter, "name"));
	}

	/** What the dialog "New dossier" proposes, and what comes of it: everything that waits for the IBAN is booked and filed. */
	public void testNewDossier() throws Exception {
		TLObject first = upload(january(), null);
		TLObject third = upload(march(), null);
		TLObject letter = upload(BinaryDataFactory.createBinaryData(pdf("A letter"), "application/pdf", "letter.pdf"), null);
		read();
		assertEquals("{name=ING Extra-Konto, iban=" + IBAN + ", currency=EUR}", String.valueOf(proposal(first)));
		assertNull("A letter needs no account.", proposal(letter));

		create(first);
		assertEquals("filed: ING Extra-Konto", filing(first));
		assertEquals("filed: ING Extra-Konto", filing(third));
		assertEquals("booked", state(third));
		assertNull("There is one now.", proposal(first));
	}

	/** Files in the format CAMT of any bank, as XML and as ZIP, are read, booked and filed without the language model. */
	public void testCamt() throws Exception {
		TLObject first = upload(xml(camt("052", "100.00", RENT, PAY)), null);
		TLObject second = upload(zip(camt("053", "1800.00", line("03.02.", "Example Housing", "Rent February", "-800.00")),
			camt("053", "1000.00", line("28.02.", "Example Works", "Pay February", "2500.00"))), null);
		TLObject other = upload(BinaryDataFactory.createBinaryData("<Other/>".getBytes(StandardCharsets.UTF_8), "text/xml", "other.xml"), null);
		read();
		assertEquals("The language model is not asked.", List.of(), _asked);
		assertEquals("Kontoumsätze Januar 2031", value(first, "name"));
		assertEquals("Kontoauszug Februar 2031", value(second, "name"));
		assertEquals("Statement", english(root(), "d -> label($d.get(`scriniarius:Document#kind`))", first));
		assertEquals("Testbank", english(root(), "d -> label($d.get(`scriniarius:Document#correspondent`))", first));
		assertEquals("{name=Testbank, iban=" + IBAN + ", currency=EUR}", String.valueOf(proposal(first)));
		assertEquals("Stored as any other file.", "none", state(other));

		create(first);
		assertEquals("filed: Testbank", filing(first));
		assertEquals("filed: Testbank", filing(second));
		assertEquals("booked", state(first));
		assertEquals("booked", state(second));
		assertEquals(4, count("Payment"));
	}

	/** A file that does not say which bank it is of. */
	public void testCamtWithoutBank() throws Exception {
		TLObject document = upload(xml(camt("052", "100.00", RENT, PAY).withBank(null)), null);
		read();
		assertNull(value(document, "correspondent"));
		assertEquals("{name=null, iban=" + IBAN + ", currency=EUR}", String.valueOf(proposal(document)));
		account("Giro", IBAN);
		assertEquals("booked", state(document));
	}

	/** An export that names no account is booked in the dossier made for it. */
	public void testNewDossierWithoutIban() throws Exception {
		TLObject document = upload(BinaryDataFactory.createBinaryData(ArtificialPayPalCsv.EXPORT.toBytes(), "text/csv", "PayPal.CSV"), null);
		read();
		assertEquals(List.of(), _asked);
		assertTrue(state(document), state(document).startsWith("noAccount"));
		assertEquals("PayPal", map(proposal(document)).get("name"));
		assertNull(map(proposal(document)).get("iban"));

		create(document);
		assertEquals("booked", state(document));
		assertTrue(count("Payment") > 0);
	}

	/** What is said before a waiting statement is put into a dossier with or without an account. */
	public void testIbanOffer() throws Exception {
		TLObject document = upload(january(), null);
		read();
		TLObject giro = account("Giro", null);
		TLObject other = account("Other", OTHER_IBAN);
		dossiers(_area, List.of("Tax"));
		Object tax = eval(root(), "all(`scriniarius:Dossier`).filter(d -> label($d) == \"Tax\").singleElement()");

		String offer = "documents -> dossier -> { offer = scriniariusIbanOffer($documents, $dossier); [$offer['iban'], if($offer['message'] == null, null, $offer['message'].localize())]; }";
		assertEquals(Arrays.asList(IBAN, null), english(_anna, offer, List.of(document), giro.tContainer()));
		assertContains("has the IBAN " + OTHER_IBAN, String.valueOf(english(_anna, offer, List.of(document), other.tContainer())));
		assertContains("no account", String.valueOf(english(_anna, offer, List.of(document), tax)));

		change(_anna, "a -> iban -> $a.set(`scriniarius:Account#iban`, $iban)", giro, IBAN);
		assertEquals("booked", state(document));
		assertNull(eval(_anna, "documents -> dossier -> scriniariusIbanOffer($documents, $dossier)", List.of(document), other.tContainer()));
	}

	/** The calculated lines are among those of the page, with their two texts and without a payment. */
	public void testLinesOfPage() throws Exception {
		TLObject account = account("Giro", IBAN);
		upload(january(), null);
		upload(march(), null);
		read();
		assertEquals("[[opening, Opening balance, null], [missing, Statement missing, Feb 1, 2031 to Feb 28, 2031]]", String.valueOf(english(_anna, """
			d -> scriniariusPaymentLines($d).filter(l -> $l["payment"] == null).map(l -> [$l["computed"], $l["title"], $l["days"]]).reverse()""",
			account.tContainer())));
		assertEquals("The first line has the balance of the account.", eval(_anna, "a -> scriniariusAccountBalance($a)", account),
			eval(_anna, "d -> scriniariusPaymentLines($d)[0]['balance']", account.tContainer()));
	}

	/** Several documents that go together take along what only they state. */
	public void testQuestions() throws Exception {
		account("Giro", IBAN);
		TLObject rent = account("Rent", null);
		TLObject statement = upload(january(), null);
		TLObject export = upload(export("15.02.", "01.01.", "15.02.", "1800.00", RENT, PAY), null);
		read();
		assertEquals(2, count("Payment"));
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Example Housing"), rent);

		String going = "documents -> moved -> scriniariusPaymentsGoing($documents, $moved)";
		assertEquals("2 payments stay because they are also in another document or were entered by hand.", english(_anna, going, List.of(statement), null));
		assertEquals("""
			2 payments are deleted as well, 1 of them is assigned to another account.
			Restoring does not bring this assignment back.""", english(_anna, going, List.of(statement, export), null));
		assertEquals("""
			2 payments are deleted here, 1 of them is assigned to another account.
			This assignment is lost.
			They are booked again in the other area as soon as an account there has the IBAN of the statement.""", english(_anna, going, List.of(statement, export), Boolean.TRUE));
		assertEquals("""
			2 Zahlungen werden mit gelöscht, 1 davon ist einem anderen Konto zugeordnet.
			Diese Zuordnung kommt beim Wiederherstellen nicht zurück.""", german(going, List.of(statement, export), null));
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Example Works"), rent);
		assertEquals("""
			2 Zahlungen werden mit gelöscht, alle sind anderen Konten zugeordnet.
			Diese Zuordnungen kommen beim Wiederherstellen nicht zurück.""", german(going, List.of(statement, export), null));
		assertEquals("2 Zahlungen bleiben, weil sie auch in einem anderen Dokument stehen oder von Hand eingetragen sind.", german(going, List.of(statement), null));
		assertNull("Whoever does not see it learns nothing.", english(FilingFixture.account("bank-reading-ben"), going, List.of(statement, export), null));

		change(_anna, "documents -> scriniariusDeleteAll($documents)", List.of(statement, export));
		assertEquals(0, count("Payment"));
	}

	private Object german(String script, Object... arguments) {
		return TLContextManager.inPersonContext(_anna, () -> {
			TLContext.getContext().setCurrentLocale(Locale.GERMAN);
			return evalHere(script, arguments);
		});
	}

	private Object proposal(TLObject document) {
		return eval(_anna, "d -> scriniariusAccountProposal($d)", document);
	}

	/** What the dialog "New dossier" does with what it proposes: it stores a draft of the dossier with its account. */
	private void create(TLObject document) {
		TLObject dossier = (TLObject) change(_anna, """
			d -> p -> {
			  area = $d.get(`scriniarius:Document#area`);
			  account = new(`scriniarius:Account`, transient: true)
			    ..set(`scriniarius:Account#area`, $area)
			    ..set(`scriniarius:Account#currency`, $p["currency"])
			    ..set(`scriniarius:Account#iban`, $p["iban"])
			    ..set(`scriniarius:Account#hasBalance`, true);
			  draft = new(`scriniarius:Dossier`, transient: true)
			    ..set(`scriniarius:Dossier#area`, $area)
			    ..set(`scriniarius:Dossier#name`, $p["name"])
			    ..set(`scriniarius:Dossier#account`, $account);
			  scriniariusStartDossier($draft.copy(transient: false), $d, [], false);
			}""",
			document, proposal(document));
		change(_anna, "x -> scriniariusPlaceAll(scriniariusInbox($x.get(`scriniarius:Dossier#area`)))", dossier);
	}

	/** Reading a statement again changes nothing that is assigned. */
	public void testReadAgain() throws Exception {
		TLObject account = account("Giro", IBAN);
		TLObject rent = account("Rent", null);
		TLObject document = upload(january(), null);
		read();
		change(_anna, "p -> a -> scriniariusAssignPayment($p, $a)", payment("Example Housing"), rent);
		String before = books();

		change(_anna, "d -> scriniariusReadAgain($d)", document);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(before, books());
		assertEquals("filed: Giro", filing(document));
		assertTrue(lines(account).contains("Example Works"));
		assertEquals(List.of(), _asked);
	}

	/** Another file of the document is read and booked instead. One that is no statement takes the bookings away. */
	public void testReplaced() throws Exception {
		account("Giro", IBAN);
		TLObject document = upload(january(), null);
		read();
		assertEquals(2, count("Payment"));

		change(_anna, "d -> file -> scriniariusReplaceFile($d, $file)", document, statement("01.01.", "31.01.", "100.00", RENT));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(1, count("Payment"));
		assertEquals("booked", state(document));

		change(_anna, "d -> file -> scriniariusReplaceFile($d, $file)", document,
			BinaryDataFactory.createBinaryData(pdf("A letter"), "application/pdf", "letter.pdf"));
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals(0, count("Payment"));
		assertEquals("none", state(document));
	}

	/** In another area, it is booked on the account there. */
	public void testMoved() throws Exception {
		account("Giro", IBAN);
		TLObject document = upload(january(), null);
		read();
		TLObject other = area("Work of Anna", _anna);
		TLObject there = (TLObject) change(_anna, """
			area -> iban -> {
			  dossier = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Office");
			  scriniariusAddAccount($dossier, "EUR", true, [], $iban);
			}""", other, IBAN);

		change(_anna, "d -> area -> scriniariusMove($d, $area)", document, other);
		awaitRead();
		HistoryUtils.updateSessionRevision();
		assertEquals("filed: Office", filing(document));
		assertEquals("Kontoauszug Januar 2031", value(document, "name"));
		assertEquals("ING", eval(root(), "d -> label($d.get(`scriniarius:Document#correspondent`))", document));
		assertTrue(lines(there).contains("Example Works"));
		assertEquals(2, count("Payment"));
		assertEquals(List.of(), _asked);
	}

	/** The sums do not add up: nothing is booked, and the statement lies in the dossier of its account. */
	public void testContradiction() throws Exception {
		account("Giro", IBAN);
		TLObject document = upload(BankSamples.pdf("2233445566", "01.01.", "31.01.", "100.00", "5000.00", RENT, PAY), null);
		read();

		assertEquals("filed: Giro", filing(document));
		assertTrue(state(document), state(document).startsWith("failed"));
		assertEquals(0, count("Payment"));
	}

	/** Two areas may have an account with the same IBAN: each document is booked in its own area only. */
	public void testSameIbanInTwoAreas() throws Exception {
		TLObject home = account("Giro", IBAN);
		TLObject homeArea = _area;
		_area = area("Office of Anna", _anna);
		TLObject office = account("Giro", IBAN);
		TLObject inOffice = upload(january(), null);
		_area = homeArea;
		TLObject inHome = upload(march(), null);
		read();

		assertEquals(List.of("booked", "booked"), List.of(state(inOffice), state(inHome)));
		assertTrue(lines(office).contains("Example Works"));
		assertFalse(lines(office).contains("2031-03"));
		assertTrue(lines(home).contains("2031-03"));
		assertFalse(lines(home).contains("Example Works"));
		assertSame(home.tContainer(), eval(root(), "d -> $d.get(`scriniarius:Document#dossiers`).singleElement()", inHome));
	}

	/** Halted, nothing is read, not even without the model. Afterwards, what was entered by hand meanwhile is recognized. */
	public void testHalted() throws Exception {
		model("Nobody at home");
		TLObject account = account("Giro", IBAN);
		TLObject rent = account("Rent", null);
		change(root(), "`scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, true)");
		TLObject document = upload(january(), account.tContainer());
		startReading();
		Thread.sleep(500);
		HistoryUtils.updateSessionRevision();
		assertTrue(filing(document), filing(document).startsWith("pending"));
		assertEquals(0, count("Payment"));

		TLObject entered = (TLObject) change(_anna, """
			from -> to -> scriniariusAddPayment(from: $from, to: $to, amount: 800, date: dateFormat("yyyy-MM-dd").parse("2031-01-02"), payee: "Example Housing")""", account, rent);
		resume();
		await("It is read now.", () -> filing(document).startsWith("filed"));
		assertEquals("filed: Giro", filing(document));
		assertEquals("booked", state(document));
		assertEquals(2, count("Payment"));
		assertEquals(entered, payment("Example Housing"));
	}

	private static void await(String message, BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 20_000;
		while (!condition.getAsBoolean()) {
			assertTrue(message, System.currentTimeMillis() < end);
			Thread.sleep(10);
			HistoryUtils.updateSessionRevision();
		}
	}

	private static byte[] readAll(BinaryData file) throws Exception {
		try (var in = file.getStream()) {
			return in.readAllBytes();
		}
	}

	private static ReadingService.Config config() throws Exception {
		return (ReadingService.Config) ApplicationConfig.getInstance().getServiceConfiguration(ReadingService.class);
	}

	private static void resume() {
		change(root(), """
			{
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingHalted`, null);
			  `scriniarius#ROOT`.set(`scriniarius:Archive#readingProblem`, null);
			}""");
	}

	/** The services of the filing, and the reading, which each test starts itself. */
	public static Test suite() {
		return FilingFixture.suite(TestBankReading.class, ReadingService.Module.INSTANCE);
	}

}
