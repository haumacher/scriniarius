/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.BankSamples.*;
import static de.haumacher.scriniarius.FilingFixture.*;
import static de.haumacher.scriniarius.TestKindsMigration.inFormer;
import static de.haumacher.scriniarius.TestKindsMigration.migration;
import static de.haumacher.scriniarius.TestKindsMigration.processors;
import static de.haumacher.scriniarius.TestKindsMigration.rows;

import java.util.ArrayList;
import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.filing.ReadingService;

/**
 * What a former version has stored about the documents of banks becomes part of their forms ({@code Forms_of_bank_documents.migration.xml}), and
 * the rest is read from their files in the background.
 */
public class TestBankFormsMigration extends BasicTestCase {

	/** What the former version had, made of the types there are now. */
	private static final String FORMER = """
		<create-reference name="scriniarius:BankDocument#account" type="scriniarius:Account"/>
		<create-reference name="scriniarius:BankDocument#portfolio" type="scriniarius:Dossier"/>
		<create-reference name="scriniarius:BankDocument#positions" composite="true" multiple="true" ordered="true" type="scriniarius:StatedPosition"/>
		<create-reference name="scriniarius:BankDocument#undecidedLines" composite="true" multiple="true" ordered="true" type="scriniarius:UndecidedLine"/>
		<create-reference name="scriniarius:UndecidedLine#candidates" multiple="true" type="scriniarius:Posting"/>
		<change-link-reference table="hasWrapperAttValue" source-ref="scriniarius:AccountStatement#account" target-ref="scriniarius:BankDocument#account"/>
		<change-link-reference table="hasWrapperAttValue" source-ref="scriniarius:SecuritiesDocument#portfolio" target-ref="scriniarius:BankDocument#portfolio"/>
		<change-link-reference table="hasStructureChild" source-ref="scriniarius:PortfolioStatement#positions" target-ref="scriniarius:BankDocument#positions"/>
		<change-link-reference table="hasStructureChild" source-ref="scriniarius:AccountStatement#lines" target-ref="scriniarius:BankDocument#undecidedLines"/>
		<change-link-reference table="hasStructureChild" source-ref="scriniarius:SecuritiesDocument#undecidedLines" target-ref="scriniarius:BankDocument#undecidedLines"/>
		<change-link-reference table="hasWrapperAttValue" source-ref="scriniarius:DocumentLine#candidates" target-ref="scriniarius:UndecidedLine#candidates"/>
		<change-object-type table="GenericObject" source-type="scriniarius:AccountStatement" target-type="scriniarius:BankDocument"/>
		<change-object-type table="GenericObject" source-type="scriniarius:SecuritiesDocument" target-type="scriniarius:BankDocument"/>
		<change-object-type table="GenericObject" source-type="scriniarius:PortfolioStatement" target-type="scriniarius:BankDocument"/>
		<change-object-type table="GenericObject" source-type="scriniarius:StatementLine" target-type="scriniarius:UndecidedLine"/>""";

	private static final String TYPES = """
		SELECT t.NAME, COUNT(*) FROM GENERIC_OBJECT o JOIN META_ELEMENT t ON t.IDENTIFIER = o.T_TYPE_ID AND t.REV_MAX = 9223372036854775807
		WHERE t.NAME IN ('BankDocument', 'AccountStatement', 'SecuritiesDocument', 'PortfolioStatement', 'StatementLine', 'UndecidedLine') GROUP BY t.NAME ORDER BY t.NAME""";

	/** The links of the parts, with the type the reference is of. */
	private static final String LINKS = """
		SELECT t.NAME, r.NAME, l.SOURCE_ID, l.DEST_ID, l.REV_MIN, l.REV_MAX, l.SORT_ORDER FROM %s l
		JOIN META_ATTRIBUTE r ON r.IDENTIFIER = l.META_ATTRIBUTE_ID AND r.REV_MAX = 9223372036854775807 JOIN META_ELEMENT t ON t.IDENTIFIER = r.OWNER_ID AND t.REV_MAX = 9223372036854775807
		WHERE t.NAME IN ('BankDocument', 'AccountStatement', 'SecuritiesDocument', 'PortfolioStatement', 'DocumentLine', 'UndecidedLine') ORDER BY 1, 2, 3, 4, 5""";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		clearArchive();
	}

	/** Every object keeps what it has, also what it had before, and a repetition changes nothing. */
	public void testObjectsKeepTheirLinks() throws Exception {
		household();
		inFormer(connection -> {
			List<String> before = stored(connection);
			assertTrue(before.toString(), before.stream().anyMatch(row -> row.startsWith("PortfolioStatement | positions")));
			assertTrue(before.toString(), before.stream().anyMatch(row -> row.startsWith("DocumentLine | candidates")));

			TestKindsMigration.run(connection, processors(FORMER));
			List<String> former = rows(connection, TYPES);
			assertTrue(former.toString(), former.stream().allMatch(row -> row.startsWith("BankDocument") || row.startsWith("UndecidedLine")));

			for (int time = 0; time < 2; time++) {
				TestKindsMigration.run(connection, migration("Forms_of_bank_documents").getProcessors());
				assertEquals(String.join("\n", before), String.join("\n", stored(connection)));
			}
		});
	}

	private static List<String> stored(PooledConnection connection) throws Exception {
		List<String> result = new ArrayList<>(rows(connection, TYPES));
		result.addAll(rows(connection, LINKS.formatted("HAS_WRAPPER_ATT_VALUE")));
		result.addAll(rows(connection, LINKS.formatted("HAS_STRUCTURE_CHILD")));
		return result;
	}

	/**
	 * A database of the former version gets the forms while the application runs: what is booked, assigned and to be decided stays as it is, a document
	 * nobody can read any more keeps what it has, and doing it again changes nothing.
	 */
	public void testFormsAreReadOnce() throws Exception {
		household();
		String books = books();
		List<?> documents = (List<?>) eval(root(), "all(`scriniarius:Document`).toList()");
		List<String> forms = forms(documents);
		List<String> states = documents.stream().map(document -> state((TLObject) document)).toList();
		assertEquals(List.of("undecided", "booked", "recorded", "booked", "noAccount", "booked"), states.stream().map(state -> state.replaceAll(":.*", "")).toList());
		Object question = undecided();
		int asked = ScriptedProvider.requests().size();

		changeInFormerVersion(FORGET);
		assertFalse(forms.equals(forms(documents)));
		startupActions("Forms_of_bank_documents");
		assertEquals(6, count("BankDocument"));
		assertEquals(6, pending());

		read();
		assertEquals(books, books());
		assertEquals(forms.subList(0, 5), forms(documents).subList(0, 5));
		assertEquals("The file of the last one is none of a bank.", List.of("filled", "filled", "filled", "filled", "filled", "missing"), formStates(documents));
		assertEquals(states, documents.stream().map(document -> state((TLObject) document)).toList());
		assertEquals(question, undecided());
		assertEquals("Nobody asks the language model.", asked, ScriptedProvider.requests().size());

		Object revision = lastChange();
		startupActions("Forms_of_bank_documents");
		read();
		assertEquals(revision, lastChange());

		// What was still to be decided can be.
		change(root(), "l -> scriniariusOtherBooking($l)", undecided());
		assertEquals("booked", state((TLObject) documents.get(0)));
	}

	/** What a former version did not store. */
	private static final String FORGET = """
		{
		  lines = all(`scriniarius:StatementLine`).toList();
		  all(`scriniarius:AccountStatement`).foreach(part -> {
		    $part.set(`scriniarius:AccountStatement#lines`, $part.get(`scriniarius:AccountStatement#lines`).filter(l -> $l.get(`scriniarius:StatementLine#undecided`) == true));
		    [`scriniarius:AccountStatement#accountName`, `scriniarius:AccountStatement#periodStated`, `scriniarius:AccountStatement#completeTo`, `scriniarius:AccountStatement#openingDay`,
		      `scriniarius:AccountStatement#openingBalance`, `scriniarius:AccountStatement#closingDay`, `scriniarius:AccountStatement#closingBalance`].foreach(a -> $part.set($a, null));
		  });
		  $lines.filter(l -> $l.get(`scriniarius:StatementLine#undecided`) != true).foreach(l -> $l.delete());
		  all(`scriniarius:StatementLine`).foreach(l -> {
		    $l.set(`scriniarius:StatementLine#undecided`, null);
		    $l.set(`scriniarius:StatementLine#number`, null);
		    $l.set(`scriniarius:StatementLine#valueDate`, null);
		    $l.set(`scriniarius:StatementLine#bookingText`, null);
		  });
		  all(`scriniarius:SecuritiesDocument`).foreach(part -> {
		    settlements = $part.get(`scriniarius:SecuritiesDocument#settlements`);
		    $part.set(`scriniarius:SecuritiesDocument#settlements`, []);
		    $settlements.foreach(s -> $s.delete());
		  });
		  all(`scriniarius:PortfolioStatement`).foreach(part -> $part.set(`scriniarius:PortfolioStatement#totalValue`, null));
		  all(`scriniarius:BankDocument`).foreach(part -> $part.set(`scriniarius:BankDocument#formState`, null));
		}""";

	private static void read() throws Exception {
		startReading();
		try {
			long end = System.currentTimeMillis() + 60_000;
			while (pending() > 0) {
				assertTrue("The forms are read.", System.currentTimeMillis() < end);
				Thread.sleep(20);
				HistoryUtils.updateSessionRevision();
			}
		} finally {
			stopReading();
		}
		HistoryUtils.updateSessionRevision();
	}

	private static int pending() {
		return ((Number) eval(root(), "all(`scriniarius:BankDocument`).filter(p -> $p.get(`scriniarius:BankDocument#formState`) == `scriniarius:BankFormState#pending`).size()")).intValue();
	}

	private static List<?> formStates(List<?> documents) {
		return (List<?>) eval(root(), "list -> $list.map(d -> $d.get(`scriniarius:Document#bankDocument`).get(`scriniarius:BankDocument#formState`).get(`tl.model:TLClassifier#name`))", documents);
	}

	private static List<String> forms(List<?> documents) {
		return documents.stream().map(document -> FormMapping.form((TLObject) document)).toList();
	}

	/** When the documents of banks, their lines and the postings were changed last. */
	private static Object lastChange() {
		return eval(root(), """
			[`scriniarius:BankDocument`, `scriniarius:DocumentLine`, `scriniarius:SettledUnits`, `scriniarius:StatedPosition`, `scriniarius:Posting`, `scriniarius:PostingSource`]
			  .map(t -> all($t).map(x -> toString($x, " ", $x.modifiedRevision())).toList().sort())""");
	}

	private static TLObject undecided() {
		return (TLObject) eval(root(), "all(`scriniarius:StatementLine`).filter(l -> !$l.get(`scriniarius:StatementLine#candidates`).isEmpty()).singleElement()");
	}

	/**
	 * Documents of all kinds: a statement with a question, one whose payment is assigned by hand, holdings, a purchase, a statement without account, and one
	 * whose file is not one of a bank any more.
	 */
	private static void household() {
		Person anna = account("bank-test-anna");
		TLObject area = area("Home of Anna", anna);
		TLObject current = dossier(anna, area, "Current account", IBAN);
		TLObject repairs = dossier(anna, area, "Repairs", null);
		change(anna, "a -> n -> { d = new(`scriniarius:Dossier`); $d.set(`scriniarius:Dossier#area`, $a); $d.set(`scriniarius:Dossier#name`, 'Portfolio'); scriniariusSetPortfolio($d, $n); }",
			area, PortfolioSamples.NUMBER);
		for (String day : List.of("2031-01-19", "2031-01-21")) {
			change(anna, """
				from -> to -> day -> scriniariusAddPayment(from: $from, to: $to, amount: 700, date: dateFormat("yyyy-MM-dd").parse($day), payee: $day, purpose: 'Flat')""",
				current, repairs, day);
		}
		add(anna, area, statement("01.01.", "31.01.", "1000", line("05.01.", "Example Works Ltd.", "Salary", "2000"), line("20.01.", "Erika Beispiel", "Rent", "-700")));
		add(anna, area, statement("01.02.", "28.02.", "2300", line("10.02.", "Stadtwerke Musterstadt", "Power", "-60.50")));
		change(anna, "p -> to -> scriniariusAssignPayment($p, $to)", payment("Stadtwerke Musterstadt"), repairs);
		add(anna, area, PortfolioSamples.holdings("31.03.2031", PortfolioSamples.position(PortfolioSamples.ETF, "3", "110")));
		add(anna, area, PortfolioSamples.purchase(PortfolioSamples.ETF, "3", "100", "01.03.2031", "03.03.2031", "4.90"));
		add(anna, area, pdf("2233445577", "01.01.", "31.01.", "0", "5", line("03.01.", "Bank", "Interest", "5")));
		TLObject unreadable = document(area, BinaryDataFactory.createBinaryData(new byte[] { 1 }, "application/octet-stream", "lines.dat"));
		change(anna, "d -> other -> scriniariusImportBankDocument($d, scriniariusReadBankDocument($other))", unreadable,
			document(area, statement("01.03.", "31.03.", "2239.50", line("15.03.", "Library Beispielstadt", "Fee", "-10"))));
		change(anna, "all(`scriniarius:Document`).filter(d -> $d.get(`scriniarius:Document#bankDocument`) == null).foreach(d -> $d.delete())");
	}

	private static TLObject dossier(Person person, TLObject area, String name, String iban) {
		dossiers(area, List.of(name));
		return (TLObject) change(person, """
			n -> iban -> scriniariusAddAccount(all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $n).singleElement())
			  ..set(`scriniarius:Account#iban`, $iban)""", name, iban);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestBankFormsMigration.class, ReadingService.Module.INSTANCE);
	}

}
