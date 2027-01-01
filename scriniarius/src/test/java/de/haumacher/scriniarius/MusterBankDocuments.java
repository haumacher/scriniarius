/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import junit.framework.TestCase;

import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.MusterHousehold.Phase;
import de.haumacher.scriniarius.MusterHousehold.Step;
import de.haumacher.scriniarius.bank.parser.ArtificialBank;

/**
 * Phase 2 of the Muster household: statements and exports of its bank accounts. The steps are in
 * <code>2-bankdokumente/ablauf.md</code>.
 */
final class MusterBankDocuments implements Phase {

	private static final String FOLDER = "2-bankdokumente";

	private static final String JANUARY = "girokonto-2025-01.pdf";

	private static final String FEBRUARY = "girokonto-2025-02.pdf";

	/** The current account of phase 1. */
	private static final String FORMER = "Girokonto";

	private static final String BANK = "Familienkonto";

	private static final String IBAN = "DE17999000020000000200";

	private static final String CLUB = "Vereinskonto";

	private static final String CLUB_IBAN = "DE68999000030000000300";

	private static final String SAVINGS = "Sparkonto";

	private static final String JANUARY_LINES = """
		2025-01-02 Beispielbank Baufinanzierung -900.00 = 1984.25
		2025-01-03 Supermarkt Musterkorb -64.80 = 1919.45
		2025-01-06 Stadtwerke Musterstadt -95.00 = 1824.45
		2025-01-08 Versandhaus Musterpaket -39.99 = 1784.46
		2025-01-10 Musterschutz Versicherung AG -185.00 = 1599.46
		2025-01-15 Garagenhof Musterring -55.00 = 1544.46
		2025-01-24 Supermarkt Musterkorb -71.15 = 1473.31
		2025-01-30 Muster AG 2500.00 = 3973.31
		""";

	/** The first half, which the export states, too. */
	private static final String FEBRUARY_BEGIN = """
		2025-02-03 Beispielbank Baufinanzierung -900.00 = 3073.31
		2025-02-05 Stadtwerke Musterstadt -95.00 = 2978.31
		2025-02-07 Supermarkt Musterkorb -58.40 = 2919.91
		2025-02-10 Musterschutz Versicherung AG -160.00 = 2759.91
		2025-02-13 Geldautomat Musterplatz -200.00 = 2559.91
		""";

	private static final String FEBRUARY_END = """
		2025-02-17 Garagenhof Musterring -55.00 = 2504.91
		2025-02-21 Supermarkt Musterkorb -82.10 = 2422.81
		2025-02-27 Muster AG 2500.00 = 4922.81
		""";

	private static final String MARCH_LINES = """
		2025-03-03 Beispielbank Baufinanzierung -900.00 = 4022.81
		2025-03-05 Stadtwerke Musterstadt -95.00 = 3927.81
		2025-03-07 Supermarkt Musterkorb -69.90 = 3857.91
		2025-03-10 Musterschutz Versicherung AG -160.00 = 3697.91
		2025-03-12 Dachdeckerei Musterziegel GmbH -345.10 = 3352.81
		2025-03-14 ACME AG 24.00 = 3376.81
		2025-03-17 Garagenhof Musterring -55.00 = 3321.81
		2025-03-19 Versandhaus Musterpaket -54.90 = 3266.91
		2025-03-26 Supermarkt Musterkorb -91.25 = 3175.66
		2025-03-28 Muster AG 2500.00 = 5675.66
		""";

	private static final String OPENING_JANUARY = "2024-12-31 Opening balance 2884.25 = 2884.25\n";

	private static final String DECEMBER_LINES = """
		2024-11-30 Opening balance 25.00 = 25.00
		2024-12-02 Anna Muster 1729.80 = 1754.80
		2024-12-02 Beispielbank Baufinanzierung -900.00 = 854.80
		2024-12-05 Stadtwerke Musterstadt -95.00 = 759.80
		2024-12-06 Supermarkt Musterkorb -86.35 = 673.45
		2024-12-10 Musterschutz Versicherung AG -160.00 = 513.45
		2024-12-16 Garagenhof Musterring -55.00 = 458.45
		2024-12-20 Supermarkt Musterkorb -74.20 = 384.25
		2024-12-30 Muster AG 2500.00 = 2884.25
		""";

	private static final String ALL_LINES = DECEMBER_LINES + JANUARY_LINES + FEBRUARY_BEGIN + FEBRUARY_END + MARCH_LINES;

	private final MusterHousehold _household;

	private TLObject _january;

	private TLObject _february;

	/** The requests to the language model before this phase. */
	private int _asked;

	MusterBankDocuments(MusterHousehold household) {
		_household = household;
	}

	@Override
	public String folder() {
		return FOLDER;
	}

	@Override
	public Map<String, Step> cases() {
		Map<String, Step> result = new LinkedHashMap<>();
		result.put("2.1", this::firstStatement);
		result.put("2.2", this::newAccount);
		result.put("2.3", this::statementMissing);
		result.put("2.4", this::missingStatement);
		result.put("2.5", this::sameFile);
		result.put("2.6", this::export);
		result.put("2.7", this::olderStatement);
		result.put("2.8", this::deleteStatement);
		result.put("2.9", this::unknownBank);
		result.put("2.10", this::wrongSums);
		result.put("2.11", this::otherArea);
		return result;
	}

	@Override
	public void prepare() {
		_asked = ScriptedProvider.requests().size();
	}

	private void firstStatement() throws Exception {
		_january = add(_household._family, null, JANUARY);
		TestCase.assertEquals("Kontoauszug Januar 2025", title(_january));
		TestCase.assertEquals(List.of(_january), inbox(_household._family));
		TestCase.assertEquals("{name=ING Girokonto, iban=" + IBAN + ", currency=EUR}", proposal(_january).toString());
		assertItems();
	}

	private void newAccount() throws Exception {
		createDossier(_january, BANK);
		TestCase.assertEquals(BANK, _household.dossiers(_january));
		TestCase.assertEquals(List.of(), inbox(_household._family));
		assertAccount(OPENING_JANUARY + JANUARY_LINES);
		assertItems("payment: 8");
	}

	private void statementMissing() throws Exception {
		TestCase.assertEquals(BANK, _household.dossiers(add(_household._family, null, "girokonto-2025-03.pdf")));
		assertAccount(OPENING_JANUARY + JANUARY_LINES + missing(1, 949.50) + MARCH_LINES);
		assertItems("payment: 18");
	}

	/** The computed line for the days of February from the given one on. */
	private static String missing(int from, double amount) {
		return String.format(Locale.ROOT, "2025-02-28 Statement missing, Feb %d, 2025 to Feb 28, 2025 %.2f = 4922.81\n", from, amount);
	}

	private void missingStatement() throws Exception {
		_february = add(_household._family, null, FEBRUARY);
		assertAccount(OPENING_JANUARY + JANUARY_LINES + FEBRUARY_BEGIN + FEBRUARY_END + MARCH_LINES);
		assertItems("payment: 26");
	}

	private void sameFile() {
		String before = BankSamples.books();
		TestAccounts.assertRefused("already has this file: Kontoauszug Januar 2025", () -> _household.drop(_household._family, null, path(JANUARY)));
		TestCase.assertEquals(before, BankSamples.books());
	}

	private void export() throws Exception {
		TLObject export = add(_household._family, null, "girokonto-umsaetze.csv");
		TestCase.assertEquals("Kontoumsätze Januar–Februar 2025", title(export));
		TestCase.assertEquals(BANK, _household.dossiers(export));
		assertAccount(OPENING_JANUARY + JANUARY_LINES + FEBRUARY_BEGIN + FEBRUARY_END + MARCH_LINES);
		assertItems("payment: 26");
		TestCase.assertEquals("[Kontoauszug Februar 2025, Kontoumsätze Januar–Februar 2025]", String.valueOf(_household.eval("""
			p -> $p.get(`scriniarius:Payment#postings`).flatMap(x -> $x.get(`scriniarius:Posting#sources`))
			  .map(s -> label($s.get(`scriniarius:PostingSource#document`))).sort()""", BankSamples.payment("Geldautomat Musterplatz"))));

		TLObject camt = add(_household._family, null, "girokonto-umsaetze-2025-01.xml");
		TestCase.assertEquals("Kontoumsätze Januar 2025", title(camt));
		TestCase.assertEquals(BANK, _household.dossiers(camt));
		assertAccount(OPENING_JANUARY + JANUARY_LINES + FEBRUARY_BEGIN + FEBRUARY_END + MARCH_LINES);
		assertItems("payment: 26");
	}

	private void olderStatement() throws Exception {
		add(_household._family, null, "girokonto-2024-12.pdf");
		assertAccount(ALL_LINES);
		assertItems("payment: 34");

		_household.change("p -> to -> from -> scriniariusMovePayments([$p], $to, $from)", BankSamples.payment("Anna Muster"),
			_household.dossier(FORMER), _household.dossier(BANK));
		_household.assertBalance(FORMER, 0);
		assertAccount(ALL_LINES);
		assertItems("payment: 33");
	}

	private void deleteStatement() throws Exception {
		TestCase.assertEquals("""
			Dokument „Kontoauszug Februar 2025“ löschen? Es lässt sich wiederherstellen.
			3 Zahlungen werden mit gelöscht.
			5 Zahlungen bleiben, weil sie auch in einem anderen Dokument stehen oder von Hand eingetragen sind.""", question(_february));
		_household.change("d -> $d.delete()", _february);
		// The names as the export writes them, which is the only one to state them now.
		assertAccount(DECEMBER_LINES + JANUARY_LINES + FEBRUARY_BEGIN.toUpperCase(Locale.ROOT) + missing(15, 2362.90) + MARCH_LINES);
		assertItems("payment: 30");

		_february = add(_household._family, null, FEBRUARY);
		assertAccount(ALL_LINES);
		assertItems("payment: 33");
	}

	private void unknownBank() throws Exception {
		_household.createDossier(_household._family, null, SAVINGS, "Sparbank Nordlicht, IBAN DE22 9990 0004 0000 0004 00", false, false);
		TLObject document = add(_household._family, SAVINGS, "sparbank-umsaetze.csv");
		TestCase.assertEquals("sparbank-umsaetze", title(document));
		TestCase.assertEquals(SAVINGS, _household.dossiers(document));
		TestCase.assertEquals("none", BankSamples.state(document));
		assertItems("payment: 33", "noParser: 1");
	}

	private void wrongSums() throws Exception {
		TLObject document = add(_household._family, null, "girokonto-2025-04-fehlerhaft.pdf");
		TestCase.assertEquals("Kontoauszug April 2025", title(document));
		TestCase.assertEquals(BANK, _household.dossiers(document));
		String state = BankSamples.state(document);
		TestCase.assertTrue(state, state.startsWith("failed: ") && state.contains("7,180.66") && state.contains("7,080.66"));
		assertAccount(ALL_LINES);
		assertItems("payment: 33", "failedDocument: 1", "noParser: 1");

		TestCase.assertNull("Without payments the page does not ask.", _household.german("x -> scriniariusPaymentsGoing($x)", document));
		_household.change("d -> $d.delete()", document);
		assertItems("payment: 33", "noParser: 1");
	}

	private void otherArea() throws Exception {
		TLObject document = add(_household._family, null, "vereinskonto-2025-01.pdf");
		TestCase.assertEquals("ING " + CLUB, proposal(document).get("name"));
		createDossier(document, "ING " + CLUB);
		String here = """
			2024-12-31 Opening balance 500.00 = 500.00
			2025-01-08 Petra Beispiel 60.00 = 560.00
			2025-01-15 Sporthalle Musterstadt -85.00 = 475.00
			2025-01-22 Max Beispiel 60.00 = 535.00
			""";
		assertLines("ING " + CLUB, here);
		assertItems("payment: 36", "noParser: 1");

		_household.change("d -> iban -> $d.get(`scriniarius:Dossier#account`).set(`scriniarius:Account#iban`, $iban)", _household.dossier(CLUB), CLUB_IBAN);

		TestCase.assertEquals("""
			3 Zahlungen werden hier gelöscht.
			Sie werden im anderen Bereich neu gebucht, sobald dort ein Konto die IBAN des Auszugs hat.""",
			_household.german("d -> scriniariusPaymentsGoing($d, true)", document));
		_household.change("d -> area -> scriniariusMove($d, $area)", document, _household._club);
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals(CLUB, _household.dossiers(document));
		assertLines(CLUB, here);
		TestCase.assertEquals(Map.of("payment", 3), _household.openItems(_household._club));
		assertLines("ING " + CLUB, "");
		assertItems("payment: 33", "noParser: 1");
		assertAccount(ALL_LINES);
		TestCase.assertEquals("The treasurer sees them.", 3,
			((Number) FilingFixture.eval(_household._petra, "all(`scriniarius:Payment`).size()")).intValue());

		TestCase.assertEquals("Akte „ING Vereinskonto“ löschen?", question(_household.dossier("ING " + CLUB)));
		_household.change("d -> $d.delete()", _household.dossier("ING " + CLUB));

		TestCase.assertEquals("The language model is not asked for anything.", _asked, ScriptedProvider.requests().size());
	}

	/** The part "Mit Sprachmodell", in an area of its own: a parser is written for the statement of the unknown bank. */
	@Override
	public void afterEnd() throws Exception {
		TLObject area = FilingFixture.area("Ausprobieren", _household._anna);
		_household.describe("Kontoauszug der Sparbank Nordlicht", "Statement");
		TLObject document = add(area, null, "sparbank-2025-01.pdf");
		TestCase.assertEquals("Kontoauszug der Sparbank Nordlicht", title(document));
		TestCase.assertEquals(Map.of("noParser", 1), _household.openItems(area));

		String bank = "Sparbank Nordlicht";
		_household._parser = ArtificialBank.answer(bank.replace(" ", "") + ":Kontoauszug", ArtificialBank.SIGNATURE.replace("Nordlicht Testbank", bank),
			ArtificialBank.SCRIPT.replace("Nordlicht Testbank", bank));
		// The service of the texts does not run.
		FilingFixture.change(FilingFixture.root(), "d -> $d.set(`scriniarius:Document#fileText`, 'Text')", document);
		_household.change("d -> scriniariusWriteParser($d)", document);
		FilingFixture.startParsers();
		try {
			await(() -> !Boolean.TRUE.equals(progress(document).get("running")));
			Object reasons = FilingFixture.eval(FilingFixture.root(),
				"d -> $d.get(`scriniarius:Document#parserRequest`).get(`scriniarius:ParserRequest#rounds`).map(r -> $r.get(`scriniarius:ParserRound#reason`)).toList()", document);
			TestCase.assertEquals(progress(document) + ", rounds: " + reasons, "1200 1210.05 2",
				_household.eval("d -> { r = scriniariusParserResult($d); [$r['opening'], $r['closing'], $r['lines'].size()].map(x -> toString($x)).join(' '); }", document));
			FilingFixture.change(FilingFixture.root(), """
				d -> scriniariusParserProgress($d)["parser"].set(`scriniarius:Parser#state`, `scriniarius:ParserReleaseState#active`)""", document);
			await(() -> BankSamples.state(document).startsWith("noAccount"));
			FilingFixture.awaitRead();
		} finally {
			FilingFixture.stopParsers();
		}
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals("Kontoauszug Januar 2025", title(document));
		TestCase.assertEquals("Sparbank Nordlicht", proposal(document).get("name"));

		createDossier(document, "Sparbuch");
		assertLines("Sparbuch", """
			2024-12-31 Opening balance 1200.00 = 1200.00
			2025-01-07 Oma Beispiel 50.00 = 1250.00
			2025-01-20 Fahrradladen Musterrad -39.95 = 1210.05
			""");
		TestCase.assertEquals(Map.of("payment", 2), _household.openItems(area));
	}

	private Map<?, ?> progress(TLObject document) {
		HistoryUtils.updateSessionRevision();
		return (Map<?, ?>) FilingFixture.eval(FilingFixture.root(), "d -> scriniariusParserProgress($d)", document);
	}

	private static void await(BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 30_000;
		while (!condition.getAsBoolean()) {
			TestCase.assertTrue("In time.", System.currentTimeMillis() < end);
			Thread.sleep(10);
			HistoryUtils.updateSessionRevision();
		}
	}

	private static String path(String file) {
		return FOLDER + "/" + file;
	}

	/** <i>Upload</i>, in the inbox or in the list of documents of a dossier, and the reading of the file. */
	private TLObject add(TLObject area, String dossier, String file) throws Exception {
		TLObject document = _household.drop(area, dossier, path(file));
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		return document;
	}

	private String title(TLObject document) {
		return (String) document.tValueByName("name");
	}

	private Object inbox(TLObject area) {
		return _household.eval("area -> scriniariusInbox($area).toList()", area);
	}

	/** What is filled in in the dialog <i>New dossier</i>. */
	private Map<?, ?> proposal(TLObject document) {
		return (Map<?, ?>) _household.eval("d -> scriniariusAccountProposal($d)", document);
	}

	/** <i>New dossier</i> at a document that waits, with another name. */
	private void createDossier(TLObject document, String name) throws Exception {
		TLObject dossier = (TLObject) _household.change("""
			d -> name -> p -> scriniariusSetAccount(scriniariusDossierFor($d, $name, null, [], false), true, $p["currency"], true, [], $p["iban"])""",
			document, name, proposal(document));
		_household.change("x -> scriniariusPlaceAll(scriniariusInbox($x.get(`scriniarius:Dossier#area`)))", dossier);
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
	}

	private Object question(TLObject object) {
		return _household.german("x -> scriniariusDeleteQuestion($x)", object);
	}

	private void assertAccount(String lines) {
		assertLines(BANK, lines);
	}

	/** The lines of the account, the first one first, with those that are calculated. */
	private void assertLines(String dossier, String lines) {
		TestCase.assertEquals("Lines of " + dossier, lines.strip(), BankSamples.lines((TLObject) _household.dossier(dossier).tValueByName("account")));
	}

	/** The number of open items of the family by their kind. */
	private void assertItems(String... expected) {
		Map<String, Integer> numbers = new TreeMap<>();
		for (String item : expected) {
			String[] parts = item.split(": ");
			numbers.put(parts[0], Integer.valueOf(parts[1]));
		}
		TestCase.assertEquals(numbers, _household.openItems(_household._family));
	}

}
