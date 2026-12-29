/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.element.meta.AttributeOperations;
import com.top_logic.element.meta.SimpleEditContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.annotate.DynamicVisibility;
import com.top_logic.model.form.definition.FormVisibility;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.filing.AmountFunctions;

/**
 * The values of a kind of document: what the filing asks for and stores, and who keeps and corrects them.
 */
public class TestKindValues extends BasicTestCase {

	private static final String STATEMENT = "Insurance statement";

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("kind-values-user");
		FilingFixture.clearArchive();
		FilingFixture.kinds();
	}

	/** The request names the values of each kind, one that was added with the next document, in the language of the user. */
	public void testAsked() {
		read(document(), Locale.ENGLISH, STATEMENT, "");
		String asked = describe().systemPrompt();
		assertTrue(asked, asked.contains("\n  - Insurance statement: Notice on the state of a life or pension insurance or another pension plan, also on its costs."
			+ "\n    - Contract value (money): The present value of the contract, e.g. of its fund units."
			+ "\n    - Surrender value (money): "));
		assertTrue(asked, asked.contains("\n    - End of contract (date): "));
		assertTrue(asked, asked.contains("\n    - Sum insured (money): "));
		assertTrue(asked, asked.contains("\n- values: "));
		assertTrue("In the part that is the same for all documents: " + asked, asked.indexOf("- Costs (money)") < asked.indexOf("Today is "));
		assertTrue(asked, asked.contains("A balance, contributions paid so far, a sum insured or costs already deducted are no amount."));
		assertEquals(16, offered().size());
		assertTrue(((List<?>) describe().responseFormat().schema().get("required")).contains("values"));
		assertEquals("In one request, as before.", 1,
			ScriptedProvider.requests().stream().filter(request -> request.systemPrompt().startsWith("Read the attached document")).count());

		addValue("Statement", "#('Zinssatz'@de, 'Interest rate'@en)", "percentage", "#('Der Zins\nim Jahr.'@de, 'The interest\nof a year.'@en)");
		read(document(), Locale.GERMAN, STATEMENT, "");
		asked = describe().systemPrompt();
		assertTrue("In one line: " + asked, asked.contains("\n    - Zinssatz (percentage): Der Zins im Jahr.\n"));
		assertFalse(asked, asked.contains("Interest rate"));
		assertTrue(offered().toString(), offered().contains("Zinssatz"));
	}

	/** Without any value of any kind, the model is not asked for one. */
	public void testNoValuesAtAll() {
		change("all(`scriniarius:KindValue`).delete()");
		TLObject document = document();

		read(document, Locale.ENGLISH, "Invoice", value("Invoice total", "312.50", "EUR"));

		String asked = describe().systemPrompt();
		assertFalse(asked, asked.contains("- values"));
		assertTrue(asked, asked.contains("null if none fits.\n  - Certificate"));
		assertFalse(properties().containsKey("values"));
		assertFalse(((List<?>) describe().responseFormat().schema().get("required")).contains("values"));
		assertEquals("[]", shown(document));
	}

	/** A value of each type is stored and shown in the format of the user. */
	public void testStored() {
		premium();
		addValue("Insurance policy", "#('Dynamik'@de, 'Increase'@en)", "percentage", null);
		addValue("Insurance policy", "#('Fläche'@de, 'Area'@en)", "number", null);
		TLObject document = document("Beitrag 1.069,00 EUR vierteljährlich, Dynamik 2,5 %, 1.250 m²");

		read(document, Locale.ENGLISH, "Insurance policy", value("Premium", "1069", "EUR"), value("Payment interval", " viertel- \n jährlich ", null),
			value("Start", "2026-07-01", null), value("End", "30.06.2041", "null"), value("Increase", "2.5%", null), value("Area", "1250", "m²"));

		assertEquals("[Premium=1,069.00 EUR, Payment interval=viertel- jährlich, Start=Jul 1, 2026, End=Jun 30, 2041, Increase=2.5 %, Area=1,250 m²]",
			shown(document));
		assertEquals("[Beitrag=1.069,00 EUR, Zahlungsweise=viertel- jährlich, Beginn=01.07.2026, Ende=30.06.2041, Dynamik=2,5 %, Fläche=1.250 m²]",
			shown(document, Locale.GERMAN));
		assertEquals("Read", document.tValueByName("readTitle"));
		assertNull(document.tValueByName("filingMessage"));
	}

	/** Values an administrator has added. */
	private static void premium() {
		addValue("Insurance policy", "#('Beitrag'@de, 'Premium'@en)", "money", null);
		addValue("Insurance policy", "#('Zahlungsweise'@de, 'Payment interval'@en)", "text", null);
	}

	/** The model may write a number as such, however large: a schema that wants a text makes some write anything instead. */
	public void testNumbersAsSuch() {
		premium();
		TLObject document = document("Beitrag 68,40 EUR, Versicherungssumme 50.000.000 EUR, 3 Raten");

		read(document, Locale.ENGLISH, "Insurance policy", number("Premium", "68.4"), number("Sum insured", "50000000"), number("Payment interval", "3"));
		assertEquals("[Premium=68.40 EUR, Sum insured=50,000,000.00 EUR, Payment interval=3]", shown(document));

		read(document, Locale.ENGLISH, "Insurance policy", number("Premium", "68.40"), number("Sum insured", "50000000.00"), number("End", "null"));
		assertEquals("[Premium=68.40 EUR, Sum insured=50,000,000.00 EUR]", shown(document));
	}

	/** A value in the answer of the model that is not written as a text. */
	private static String number(String name, String number) {
		return "{ \"name\": \"" + name + "\", \"value\": " + number + ", \"unit\": \"EUR\" }";
	}

	/** What is of another kind, cannot be read or is not in the text is left out without a word; the first of a name counts. */
	public void testDropped() {
		TLObject document = document("Rückkaufswert 312,50 EUR, Beiträge 4.000,00 EUR, Kosten 12,00 EUR");

		read(document, Locale.ENGLISH, STATEMENT, value("Balance", "312.50", "EUR"), value("Nonsense", "312.50", "EUR"),
			value("Contract value", "about 312.50", "EUR"), value("Contract value", "1.312,50", "EUR"), value("Contract value", "2", "EUR"),
			value("End of contract", "in autumn", null), value("End of contract", "2040-13-01", null), value("Death benefit", "null", null),
			value("Costs", "50", "EUR"), value("Costs", "12", "EUR"), value("Costs", "4000", "EUR"),
			value(" surrender VALUE", "312.5", "EUR"), value("Gezahlte Beiträge", "4000.00", "EUR"));

		assertEquals("[Costs=12.00 EUR, Surrender value=312.50 EUR, Contributions paid=4,000.00 EUR]", shown(document));
		assertNull(document.tValueByName("filingMessage"));
	}

	/** Whether a text states a number does not depend on the notation, but the number has to stand alone. */
	public void testAmounts() {
		assertStated(2698.75, "2.698,75", "2698,75", "2,698.75", "2 698,75", "2\u00a0698,75", "2'698.75", "EUR 2698.75.", "-2.698,75", "2.698,75-", "(2,698.750)");
		assertNotStated(2698.75, "12.698,75", "2.698,7", "2.698,751", "2.698", "2,698,75", "2.698.75", "2.698,75.1", "2\u00a01\u00a02698.75\u00a01");
		assertStated(69, "69,00", "69,-", "69.–", "69", "69 %", "69,0", "EUR69,--", "1 69,00", "Total: 69.", "-69");
		assertNotStated(69, "169,00", "69,50", "690", "1.69", "1.069,00", "6 9", "");
		assertNotStated(12, "312,50", "12,50", "1.212", "12.05.2026", "3,12");
		assertStated(1234, "1.234", "1,234", "1234", "1.234,00", "1,234.00", "1.234,- EUR");
		assertStated(1.234, "1.234", "1,234");
		assertNotStated(1234, "1.234.000", "1.234,56", "11.234", "1,234,000");
		assertStated(1234567.8, "1.234.567,80", "1,234,567.8", "1234567.8", "1 234 567,8");
		assertNotStated(1234567.8, "1.234,567.8", "1.234.567.8");
		assertStated(-150.2, "Guthaben 150,20", "- 150,20 EUR");
		assertStated(0.5, "0,50 %", "0.5");
		assertStated(1000000, "1.000.000", "1000000,00");
		assertStated(0, "0,00");
		assertFalse(AmountFunctions.hasAmount(null, Double.valueOf(1)));
		assertFalse(AmountFunctions.hasAmount("1", null));
	}

	private static void assertStated(double amount, String... texts) {
		for (String text : texts) {
			assertTrue(amount + " in " + text, AmountFunctions.hasAmount(text, Double.valueOf(amount)));
		}
	}

	private static void assertNotStated(double amount, String... texts) {
		for (String text : texts) {
			assertFalse(amount + " in " + text, AmountFunctions.hasAmount(text, Double.valueOf(amount)));
		}
	}

	/** Two kinds may have a value of the same name: the one of the chosen kind counts, and the name is offered once. */
	public void testSameNameInTwoKinds() {
		addValue("Letter", "'Guthaben'@de", "text", null);
		TLObject document = document("Saldo 5,00");

		read(document, Locale.GERMAN, "Brief", value("Guthaben", "5.00", "EUR"));
		assertEquals("[Guthaben=5.00]", shown(document));
		assertEquals(offered().toString(), 1, offered().stream().filter("Guthaben"::equals).count());

		read(document, Locale.GERMAN, "Auszug", value("Guthaben", "5.00", "EUR"));
		assertEquals("[Balance=5.00 EUR]", shown(document));
	}

	/** A kind and a value with a name in one language only are offered and found by it in the other one, too. */
	public void testNameInOneLanguage() {
		change("new(`scriniarius:Kind`)..set(`scriniarius:Kind#name`, 'Bauplan'@de)");
		addValue("Bauplan", "'Maßstab'@de", "text", null);
		addValue("Bauplan", "'Floors'@en", "number", null);
		for (Locale language : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			TLObject document = document("Drei Geschosse (3)");
			read(document, language, "Bauplan", value("Maßstab", "1:100", null), value("Floors", "3", null));
			assertTrue(offered().toString(), offered().containsAll(List.of("Maßstab", "Floors")));
			assertEquals("[Maßstab=1:100, Floors=3]", shown(document));
		}
	}

	/** Each reading replaces the values, also by none; assigning from the stored text and moving leave them alone. */
	public void testReadAgain() {
		TLObject document = document("5,00 und 6,00");
		read(document, Locale.ENGLISH, "Statement", value("Balance", "5", "EUR"));
		correct(document, "`scriniarius:DocumentValue#number`, 7.0");

		file(document, Locale.ENGLISH, "scriniariusReadStored", "null", "");
		assertEquals("[Balance=7.00 EUR]", shown(document));
		FilingFixture.change(_user, "document -> area -> scriniariusMove($document, $area)", document, FilingFixture.area("Other"));
		file(document, Locale.ENGLISH, "scriniariusReadStored", "null", "");
		assertEquals("[Balance=7.00 EUR]", shown(document));
		change("document -> $document.set(`scriniarius:Document#kind`, scriniariusKindNamed('Letter'))", document);
		assertEquals("Until it is read again.", "[Balance=7.00 EUR]", shown(document));

		read(document, Locale.ENGLISH, "Statement", value("Balance", "6", "EUR"));
		assertEquals("[Balance=6.00 EUR]", shown(document));
		read(document, Locale.ENGLISH, null, value("Balance", "6", "EUR"));
		assertEquals("[]", shown(document));
		assertEquals(0.0, eval("all(`scriniarius:DocumentValue`).size()"));
	}

	/** A value that was deleted or renamed between reading and filing is left out, the others are stored. */
	public void testChangedMeanwhile() {
		TLObject document = document("1,00 2,00 3,00");
		Object reading = reading(document, Locale.ENGLISH, "scriniariusRead", "\"Payslip\"",
			String.join(",", value("Gross", "1", "EUR"), value("Net", "2", "EUR"), value("Paid out", "3", "EUR")));
		change("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Gross').delete()");
		change("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Net').set(`scriniarius:KindValue#name`, 'Netto'@de)");
		store(document, reading);
		assertEquals("[Paid out=3.00 EUR]", shown(document));
	}

	/** Renaming a value renames it at the documents; deleting it, or its kind, deletes what they have of it, in every area. */
	public void testRenamedAndDeleted() {
		TLObject document = document("1,00 2,00");
		read(document, Locale.ENGLISH, "Payslip", value("Gross", "1", "EUR"), value("Net", "2", "EUR"));
		TLObject foreign = document("1,00", FilingFixture.area("Private", FilingFixture.account("kind-values-other")));
		read(foreign, FilingFixture.root(), Locale.ENGLISH, "Payslip", value("Gross", "1", "EUR"));
		TLObject notice = document("5,00");
		read(notice, Locale.ENGLISH, "Official notice", value("Amount assessed", "5", "EUR"));

		change("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Gross').set(`scriniarius:KindValue#name`, 'Gross pay'@en)");
		assertEquals("[Gross pay=1.00 EUR, Net=2.00 EUR]", shown(document));

		assertEquals("Delete the value \"Gross pay\"?\nDocuments that lose it: 2", question("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Gross pay')"));
		assertEquals("Delete the value \"Paid out\"?", question("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Paid out')"));
		assertEquals("Delete the kind \"Payslip\"?\nDocuments that lose it: 2\nDocuments whose values are deleted with it: 2", question("scriniariusKindNamed('Payslip')"));
		assertEquals("Only who may delete it is told.", "Delete the kind \"Payslip\"?",
			run(_user, Locale.ENGLISH, "scriniariusDeleteQuestion(scriniariusKindNamed('Payslip'))"));

		change("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Gross pay').delete()");
		assertEquals("[Net=2.00 EUR]", shown(document));
		assertEquals("[]", shown(foreign));

		change("scriniariusKindNamed('Payslip').set(`scriniarius:Kind#values`, [])");
		assertEquals("Taken out of the kind, it belongs to none and is deleted as well.", "[]", shown(document));
		assertEquals(0.0, eval("all(`scriniarius:KindValue`).filter(v -> $v.container() == null).size()"));

		change("scriniariusKindNamed('Official notice').delete()");
		assertTrue(notice.tValid());
		assertNull(notice.tValueByName("kind"));
		assertEquals("[]", shown(notice));
		assertEquals(0.0, eval("all(`scriniarius:DocumentValue`).size()"));
	}

	/** After a change of the type, a value is shown as before, until it is corrected or read again. */
	public void testTypeChanged() {
		premium();
		TLObject corrected = document("monatlich 5,00");
		read(corrected, Locale.ENGLISH, "Insurance policy", value("Payment interval", "monatlich", null), value("Premium", "5", "EUR"));
		TLObject again = document("monatlich 5,00");
		read(again, Locale.ENGLISH, "Insurance policy", value("Payment interval", "monatlich", null));

		type("Insurance policy", "Payment interval", "money");
		type("Insurance policy", "Premium", "percentage");
		assertEquals("[Payment interval=monatlich, Premium=5.00 EUR]", shown(corrected));
		assertEquals("The value that is there is only shown, the ones of the type can be entered.",
			"{number=DEFAULT, unit=DEFAULT, date=HIDDEN, text=READ_ONLY}", modes(value(corrected, 0), true));
		assertEquals("{number=HIDDEN, unit=HIDDEN, date=HIDDEN, text=DEFAULT}", modes(value(corrected, 0), false).replace("text=READ_ONLY", "text=DEFAULT"));

		correct(corrected, "`scriniarius:DocumentValue#number`, 5.0");
		assertEquals("The first value is a number now.", "[Payment interval=5, Premium=5.00 EUR]", shown(corrected));
		change("value -> $value.set(`scriniarius:DocumentValue#number`, 6.0)", value(corrected, 1));
		assertEquals("[Payment interval=5, Premium=6 %]", shown(corrected));

		read(again, Locale.ENGLISH, "Insurance policy", value("Payment interval", "5", "EUR"));
		assertEquals("[Payment interval=5.00 EUR]", shown(again));

		type("Insurance policy", "Payment interval", "date");
		assertEquals("[Payment interval=5.00 EUR]", shown(again));
		correct(again, "`scriniarius:DocumentValue#date`, toDate(0)");
		assertEquals("[Payment interval=Jan 1, 1970]", shown(again));
	}

	/** The row for a new value offers those of the kind of the document in their order, and none without a kind. */
	public void testChoice() {
		TLObject document = document("5,00");
		read(document, Locale.ENGLISH, "Payslip", value("Net", "5", "EUR"));
		assertEquals(List.of("Gross", "Net", "Paid out"), options(value(document, 0)));

		change("document -> $document.set(`scriniarius:Document#kind`, null)", document);
		assertEquals(List.of(), options(value(document, 0)));
		assertEquals("{number=HIDDEN, unit=HIDDEN, date=HIDDEN, text=HIDDEN}",
			modes((TLObject) change("document -> new(`scriniarius:DocumentValue`, transient: true)", document), true));
	}

	private List<String> options(TLObject value) {
		return TLContextManager.inPersonContext(_user, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(Locale.ENGLISH);
			List<String> result = new ArrayList<>();
			AttributeOperations.allOptions(SimpleEditContext.createContext(value, value.tType().getPart("definition"))).iterator()
				.forEachRemaining(option -> result.add(MetaLabelProvider.INSTANCE.getLabel(option)));
			return result;
		});
	}

	/** Every user corrects the values of a document, only administrators keep those of a kind. */
	public void testRights() {
		TLObject document = document("5,00");
		read(document, Locale.ENGLISH, "Payslip", value("Net", "5", "EUR"));
		correct(document, "`scriniarius:DocumentValue#number`, 6.0");
		assertEquals("[Net=6.00 EUR]", shown(document));
		FilingFixture.change(_user, """
			document -> $document.add(`scriniarius:Document#values`, new(`scriniarius:DocumentValue`, $document)
			  ..set(`scriniarius:DocumentValue#definition`, scriniariusValueNamed(scriniariusKindNamed("Payslip"), "Gross"))
			  ..set(`scriniarius:DocumentValue#number`, 9.0)..set(`scriniarius:DocumentValue#unit`, "EUR"))""", document);
		assertEquals("[Net=6.00 EUR, Gross=9.00 EUR]", shown(document));
		FilingFixture.change(_user, "document -> $document.get(`scriniarius:Document#values`)[0].delete()", document);
		assertEquals("[Gross=9.00 EUR]", shown(document));

		assertNotNull(FilingFixture.eval(_user, "scriniariusKindNamed('Payslip').get(`scriniarius:Kind#values`)[0].get(`scriniarius:KindValue#explanation`)"));
		String net = "scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Net')";
		for (String script : List.of(net + ".set(`scriniarius:KindValue#name`, 'Mine'@en)", net + ".set(`scriniarius:KindValue#explanation`, 'Mine'@en)",
			net + ".set(`scriniarius:KindValue#type`, `scriniarius:ValueType#text`)", net + ".delete()", newValue("Payslip", "'Mine'@en", "text", null),
			"new(`scriniarius:KindValue`, scriniariusKindNamed('Payslip'))",
			"{ k = scriniariusKindNamed('Payslip'); $k.set(`scriniarius:Kind#values`, $k.get(`scriniarius:Kind#values`).reverse()); }")) {
			assertRefused(null, _user, script);
		}
		assertEquals("Gross, Net, Paid out", eval("scriniariusKindNamed('Payslip').get(`scriniarius:Kind#values`).map(v -> $v.get(`scriniarius:KindValue#name`).localize('en')).join(', ')"));
	}

	/** What the documents of an area state is hidden from who may not access it, and cannot be changed by them. */
	public void testForeignArea() {
		Person other = FilingFixture.account("kind-values-other");
		TLObject document = document("5,00", FilingFixture.area("Private", other));
		read(document, other, Locale.ENGLISH, "Payslip", value("Net", "5", "EUR"));
		String net = "scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Net')";

		assertEquals(1.0, FilingFixture.eval(other, "all(`scriniarius:DocumentValue`).size()"));
		assertEquals(0.0, FilingFixture.eval(_user, "all(`scriniarius:DocumentValue`).size()"));
		assertEquals(0.0, FilingFixture.eval(_user, net + ".referers(`scriniarius:DocumentValue#definition`).size()"));
		TLObject value = value(document, 0);
		for (String script : List.of("value -> $value.set(`scriniarius:DocumentValue#number`, 6.0)", "value -> $value.delete()")) {
			try {
				FilingFixture.change(_user, script, value);
			} catch (RuntimeException ex) {
				continue;
			}
			fail("Refused: " + script);
		}
		assertEquals("[Net=5.00 EUR]", shown(document));
	}

	/** An administrator adds a value by a script, and none with a name the kind has already, in whatever language and case. */
	public void testNames() {
		addValue("Payslip", "#('Überstunden'@de, 'Overtime'@en)", "number", null);
		for (String name : List.of("'Overtime'@en", "' OVERTIME'@de", "'überstunden'@en", "#('Neu'@de, 'gross'@en)", "'Netto'@en")) {
			assertRefused("This kind already has a value named", FilingFixture.root(), newValue("Payslip", name, "text", null));
			assertRefused("This kind already has a value named", FilingFixture.root(),
				"scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Paid out').set(`scriniarius:KindValue#name`, " + name + ")");
		}
		assertRefused("This kind already has a value named", FilingFixture.root(),
			"{ " + newValue("Payslip", "'Twice'@en", "text", null) + "; " + newValue("Payslip", "'Twice'@de", "text", null) + "; }");
		assertRefused(null, FilingFixture.root(), newValue("Payslip", "null", "text", null));
		assertRefused(null, FilingFixture.root(), "new(`scriniarius:KindValue`, scriniariusKindNamed('Payslip'))..set(`scriniarius:KindValue#name`, 'No type'@en)");

		// Another kind may have it, and its own names are not taken.
		addValue("Letter", "'Overtime'@en", "text", null);
		change("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Overtime').set(`scriniarius:KindValue#name`, 'überstunden'@en)");
	}

	/** The assistant does the same with its tool, which checks the rules before the change is saved. */
	public void testByAssistant() {
		String script = newValue("Payslip", "#('Überstunden'@de, 'Overtime'@en)", "number", "#('Die Stunden.'@de, 'The hours.'@en)");
		String answer = changeByTool(script);
		assertTrue(answer, answer.contains("Done"));
		assertEquals(4.0, eval("scriniariusKindNamed('Payslip').get(`scriniarius:Kind#values`).size()"));

		answer = changeByTool(script);
		assertTrue(answer, answer.contains("This kind already has a value named"));

		TLObject document = document("5,00");
		read(document, Locale.ENGLISH, "Payslip", value("Net", "5", "EUR"));
		answer = changeByTool("scriniariusValueNamed(scriniariusKindNamed('Payslip'), 'Net').delete()");
		assertEquals(answer, "[]", shown(document));
	}

	/** The examples the descriptions of the tools give an assistant (scriniarius.mcp.config.xml). */
	public void testExamples() {
		change("""
			{k = scriniariusKindNamed("Statement"); $k.add(`scriniarius:Kind#values`, new(`scriniarius:KindValue`, $k)\
			..set(`scriniarius:KindValue#name`, #("Interest rate"@en, "Zinssatz"@de))..set(`scriniarius:KindValue#type`, `scriniarius:ValueType#percentage`)\
			..set(`scriniarius:KindValue#explanation`, #("The interest rate per year."@en, "Der Zinssatz im Jahr."@de)));}""");
		assertEquals("Zinssatz", eval("scriniariusKindNamed('Statement').get(`scriniarius:Kind#values`).lastElement().get(`scriniarius:KindValue#name`).localize('de')"));

		FilingFixture.dossiers(List.of("Pension"));
		Object dossier = eval("all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == 'Pension').singleElement()");
		for (int year : new int[] { 2026, 2024, 2025 }) {
			TLObject document = document("Rückkaufswert " + year);
			read(document, Locale.ENGLISH, STATEMENT, value("Surrender value", String.valueOf(year), "EUR"), value("Costs", String.valueOf(year), "EUR"));
			change("document -> dossier -> year -> { $document.set(`scriniarius:Document#dossiers`, [$dossier]);"
				+ " $document.set(`scriniarius:Document#documentDate`, dateFormat('yyyy').parse($year)); }", document, dossier, String.valueOf(year));
		}
		assertEquals("2024 EUR, 2025 EUR, 2026 EUR", eval("""
			dossier -> $dossier.get(`scriniarius:Dossier#documents`).sort((d -> $d.get(`scriniarius:Document#documentDate`)).comparator())\
			.flatMap(d -> $d.get(`scriniarius:Document#values`).filter(v -> $v.get(`scriniarius:DocumentValue#definition`).get(`scriniarius:KindValue#name`).localize("en") == "Surrender value")\
			.map(v -> [$d.get(`scriniarius:Document#documentDate`), $v.get(`scriniarius:DocumentValue#number`), $v.get(`scriniarius:DocumentValue#unit`)]))\
			.map(row -> numberFormat("0").format($row[1]) + " " + $row[2]).join(", ")""", dossier));
	}

	private static String changeByTool(String script) {
		HistoryUtils.updateSessionRevision();
		String answer;
		try {
			answer = (String) run(FilingFixture.root(), Locale.ENGLISH, "tool -> arguments -> aiCallTool($tool, $arguments)",
				"script-exec.changeData", new HashMap<>(Map.of("script", script)));
		} catch (RuntimeException ex) {
			answer = ex.toString();
		}
		HistoryUtils.updateSessionRevision();
		return answer;
	}

	/** The values are no text the search looks into. */
	public void testNotInTheSearch() {
		premium();
		TLObject document = document("Quarzkieselgur");
		read(document, Locale.ENGLISH, "Insurance policy", value("Payment interval", "Xylophonkasten", null));
		FilingFixture.awaitIndex();
		assertEquals("[Payment interval=Xylophonkasten]", shown(document));
		String words = "area -> text -> scriniariusSearch($area, $text, 10).filter(d -> $d.get(`scriniarius:Document#fullText`) == $text).size()";
		assertEquals(1.0, eval(words, FilingFixture.area(), "Quarzkieselgur"));
		assertEquals(0.0, eval("area -> scriniariusSearch($area, 'Xylophonkasten', 10).size()", FilingFixture.area()));
	}

	private TLObject document() {
		return document("Some text");
	}

	private TLObject document(String text) {
		return document(text, FilingFixture.area());
	}

	private static TLObject document(String text, TLObject area) {
		return (TLObject) change("""
			area -> text -> new(`scriniarius:Document`)
			  ..set(`scriniarius:Document#area`, $area)
			  ..set(`scriniarius:Document#name`, "Scan")
			  ..set(`scriniarius:Document#file`, binary(name: "scan.txt", data: $text, contentType: "text/plain", encoding: "utf-8"))
			  ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#pending`)""", area, text);
	}

	private static String newValue(String kind, String name, String type, String explanation) {
		return "{ k = scriniariusKindNamed('" + kind + "'); $k.add(`scriniarius:Kind#values`, new(`scriniarius:KindValue`, $k)"
			+ "..set(`scriniarius:KindValue#name`, " + name + ")..set(`scriniarius:KindValue#type`, `scriniarius:ValueType#" + type + "`)"
			+ "..set(`scriniarius:KindValue#explanation`, " + (explanation == null ? null : explanation.replace("\n", "\\n")) + ")); }";
	}

	private static void addValue(String kind, String name, String type, String explanation) {
		change(newValue(kind, name, type, explanation));
	}

	private static void type(String kind, String name, String type) {
		change("scriniariusValueNamed(scriniariusKindNamed('" + kind + "'), '" + name + "').set(`scriniarius:KindValue#type`, `scriniarius:ValueType#" + type + "`)");
	}

	/** Enters something in the first value of the document, as a user does. */
	private void correct(TLObject document, String entry) {
		FilingFixture.change(_user, "document -> $document.get(`scriniarius:Document#values`)[0].set(" + entry + ")", document);
		HistoryUtils.updateSessionRevision();
	}

	private static TLObject value(TLObject document, int index) {
		HistoryUtils.updateSessionRevision();
		return (TLObject) List.copyOf((Collection<?>) document.tValueByName("values")).get(index);
	}

	private String modes(TLObject value, boolean editing) {
		return TLContextManager.inPersonContext(_user, () -> {
			List<String> result = new ArrayList<>();
			for (String name : List.of("number", "unit", "date", "text")) {
				FormVisibility mode = DynamicVisibility.mode(value, value.tType().getPartOrFail(name), editing);
				result.add(name + "=" + (mode == FormVisibility.EDITABLE ? FormVisibility.DEFAULT : mode).name());
			}
			return "{" + String.join(", ", result) + "}";
		});
	}

	/** A value in the answer of the model, as JSON. */
	private static String value(String name, String value, String unit) {
		return "{\"name\": \"" + name + "\", \"value\": \"" + value.replace("\n", "\\n") + "\", \"unit\": " + (unit == null ? null : "\"" + unit + "\"") + "}";
	}

	private void read(TLObject document, Locale language, String kind, String... values) {
		read(document, _user, language, kind, values);
	}

	private void read(TLObject document, Person account, Locale language, String kind, String... values) {
		store(document, reading(document, account, language, "scriniariusRead", kind == null ? "null" : "\"" + kind + "\"", String.join(",", values)));
	}

	private void file(TLObject document, Locale language, String read, String kind, String values) {
		store(document, reading(document, language, read, kind, values));
	}

	private Object reading(TLObject document, Locale language, String read, String kind, String values) {
		return reading(document, _user, language, read, kind, values);
	}

	private static Object reading(TLObject document, Person account, Locale language, String read, String kind, String values) {
		String text = text((BinaryData) document.tValueByName("file"));
		ScriptedProvider.install((request, turn) -> {
			if (!request.tools().isEmpty()) {
				return Reply.text("Nobody sent it.");
			}
			return Reply.text(request.messages().toString().contains("Nobody sent it.")
				? "{\"correspondent\": null, \"tags\": [], \"persons\": []}"
				: "{\"readable\": true, \"title\": \"Read\", \"kind\": " + kind + ", \"values\": [" + values + "], \"numbers\": [], \"text\": \"" + text + "\"}");
		});
		HistoryUtils.updateSessionRevision();
		return run(account, language, "document -> " + read + "($document)", document);
	}

	private static String text(BinaryData file) {
		try (InputStream in = file.getStream()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private static void store(TLObject document, Object reading) {
		assertNull(String.valueOf(((Map<?, ?>) reading).get("error")), ((Map<?, ?>) reading).get("error"));
		change("document -> reading -> scriniariusFile($document, $reading)", document, reading);
	}

	/** The values as the table of the document shows them. */
	private static String shown(TLObject document) {
		return shown(document, Locale.ENGLISH);
	}

	private static String shown(TLObject document, Locale language) {
		HistoryUtils.updateSessionRevision();
		return run(FilingFixture.root(), language, """
			document -> "[" + $document.get(`scriniarius:Document#values`)
			  .map(v -> label($v.get(`scriniarius:DocumentValue#definition`)) + "=" + $v.get(`scriniarius:DocumentValue#value`)).join(", ") + "]" """,
			document).toString();
	}

	private static Object question(String object) {
		HistoryUtils.updateSessionRevision();
		return run(FilingFixture.root(), Locale.ENGLISH, "scriniariusDeleteQuestion(" + object + ")");
	}

	private static Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	private static Object run(Person account, Locale language, String script, Object... arguments) {
		return TLContextManager.inPersonContext(account, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(language);
			return FilingFixture.runHere(script, arguments);
		});
	}

	/** The request to describe a document. */
	private static ProviderRequest describe() {
		return ScriptedProvider.requests().get(0);
	}

	private static Map<?, ?> properties() {
		return (Map<?, ?>) describe().responseFormat().schema().get("properties");
	}

	/** The names of values the model may answer. */
	private static List<?> offered() {
		Map<?, ?> entry = (Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) properties().get("values")).get("items")).get("properties");
		return (List<?>) ((Map<?, ?>) entry.get("name")).get("enum");
	}

	private static void assertRefused(String reason, Person account, String script) {
		HistoryUtils.updateSessionRevision();
		try {
			FilingFixture.change(account, script);
		} catch (RuntimeException ex) {
			StringBuilder messages = new StringBuilder();
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				messages.append(cause.getMessage()).append('\n');
			}
			assertTrue(messages.toString(), reason == null || messages.toString().contains(reason));
			return;
		}
		fail("Refused: " + script);
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestKindValues.class, AgentExecutionStore.Module.INSTANCE, ResourcesModule.Module.INSTANCE);
	}
}
