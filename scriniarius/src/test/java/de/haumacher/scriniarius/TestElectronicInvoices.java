/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ProviderRequest;
import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.filing.ReadingService;
import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.office.OfficeSamples;
import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Electronic invoices as documents: PDF files with the data of an invoice, and XRechnungen in XML.
 *
 * <p>
 * The scripted language model reads other values than the data has, so that it shows where a value comes
 * from. The server has no LibreOffice, which these files do not need.
 * </p>
 */
public class TestElectronicInvoices extends BasicTestCase {

	private Person _user;

	/** What the model reads, as JSON by name. */
	private final Map<String, String> _model = new HashMap<>();

	/** Whether the model finds no correspondent, whatever sender it is told. */
	private boolean _noCorrespondent;

	/** What the model finds in the second step beside correspondent, tags and persons. */
	private String _found;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.stopReading();
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		problem(null);
		_user = FilingFixture.account("invoice-test-user");
		HistoryUtils.updateSessionRevision();
		OfficeSamples.configure("/not/there/soffice", 60_000);

		_noCorrespondent = false;
		_found = "";
		_model.clear();
		_model.putAll(Map.of("title", "\"Read by the model\"", "kind", "\"invoice\"", "sender", "\"Model Ltd.\"",
			"senderAddress", "\"Model Street 1\\n99999 Modeltown\"", "documentDate", "\"2001-01-01\"", "amount", "1.11",
			"currency", "\"USD\"", "dueDate", "\"2001-02-02\"", "summary", "\"Summary\"", "pictureText", "\"Meter 204711\""));
		_model.put("numbers", "[{\"label\": \"Meter\", \"number\": \"204711\"}]");
		_model.put("keepUntil", "\"2031-12-31\"");
		_model.put("periodFrom", "\"2020-10-01\"");
		_model.put("periodUntil", "\"2020-10-31\"");
		_model.put("recipient", "\"Model Recipient\"");
		ScriptedProvider.install((request, turn) -> Reply.text(answer(request)));
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.stopReading();
		OfficeSamples.configureDefault();
		problem(null);
		super.tearDown();
	}

	/** What the data of a ZUGFeRD PDF says wins, the rest is that of the model, and the document says so. */
	public void testZugferd() throws Exception {
		byte[] content = InvoiceSamples.content(InvoiceSamples.ZUGFERD);
		TLObject document = read(InvoiceSamples.pdf(content, "bill.pdf"));

		assertValues(document, "2020-11-21", 571.04, "EUR", "2020-12-12");
		assertEquals(List.of("Rechnungsnummer: RE-20201121/508", "Kundennummer: 2", "Meter: 204711"), numbers(document));
		assertEquals("Bei Spiel GmbH", correspondent(document, "name"));
		assertEquals("Ecke 12\n12345 Stadthausen", correspondent(document, "address"));
		assertEquals("Read by the model", get(document, "name"));
		assertEquals("10/2020", get(document, "period"));
		assertEquals("Summary", get(document, "summary"));
		assertEquals("2031-12-31", day(document, "keepUntil"));
		assertEquals("Aus den Daten der Rechnung von Bei Spiel GmbH übernommen: "
			+ "Datum, Betrag, Währung, Fällig, Zahlungsart, Rechnungsnummer, Kundennummer.", note(document));
		assertNull(original(document));
		assertTrue("The file is as it was.", Arrays.equals(content, bytes(file(document))));

		TLContextManager.inPersonContext(_user, () -> {
			try {
				executeInLocale(Locale.ENGLISH, () -> assertEquals("Taken from the data of the invoice by Bei Spiel GmbH: "
					+ "Date, Amount, Currency, Due, Payment by, Invoice number, Customer number.",
					FilingFixture.evalHere("d -> scriniariusInvoiceNote($d)", document)));
			} catch (Exception ex) {
				throw new AssertionError(ex);
			}
			return null;
		});
	}

	/** What the data does not say, or not legibly, comes from the model. */
	public void testMissingValues() throws Exception {
		TLObject document = read(pdf(InvoiceSamples.text(InvoiceSamples.MINIMUM).replace("20261103", "20261199")));

		assertValues(document, "2001-01-01", 119.0, "EUR", "2001-02-02");
		assertEquals("Tischlerei Beispiel GmbH", correspondent(document, "name"));
		assertEquals("Model Street 1\n99999 Modeltown", correspondent(document, "address"));
		assertEquals("Aus den Daten der Rechnung von Tischlerei Beispiel GmbH übernommen: Betrag, Währung, Rechnungsnummer.",
			note(document));
	}

	/** Of an invoice that is paid already, the amount is its total. The country of a foreign sender belongs to the address. */
	public void testPaid() throws Exception {
		TLObject document = read(pdf(InvoiceSamples.text(InvoiceSamples.PAID)));

		assertValues(document, "2026-11-10", 238.0, "EUR", "2001-02-02");
		assertEquals("alreadyPaid", get(document, "paymentMethod") == null ? null : ((TLObject) document.tValueByName("paymentMethod")).tValueByName("name"));
		assertEquals("Musterring 5\nHalle 2\n1010 Wien\nÖsterreich", correspondent(document, "address"));
	}

	/** Data that is damaged does not keep a PDF file from being read. */
	public void testDamagedDataInPdf() throws Exception {
		String data = InvoiceSamples.text(InvoiceSamples.MINIMUM);
		TLObject document = read(pdf(data.substring(0, data.length() / 2)));

		assertValues(document, "2001-01-01", 1.11, "USD", "2001-02-02");
		assertEquals("Model Ltd.", correspondent(document, "name"));
		assertEquals(List.of("Meter: 204711"), numbers(document));
		assertNull(note(document));
		assertNull(get(document, "filingMessage"));
	}

	/** An XRechnung gets a readable PDF file and stays itself as the original, unchanged. */
	public void testXRechnung() throws Exception {
		for (String name : List.of(InvoiceSamples.UBL, InvoiceSamples.CII)) {
			FilingFixture.stopReading();
			FilingFixture.clearArchive();
			byte[] content = InvoiceSamples.content(name);
			TLObject document = read(InvoiceSamples.sent(content, "bill.xml"));

			assertValues(document, "2016-04-04", 336.9, "EUR", "2001-02-02");
			assertEquals("[Seller name]", correspondent(document, "name"));
			assertEquals("[Seller address line 1]\n12345 [Seller city]", correspondent(document, "address"));
			assertTrue(Arrays.equals(content, bytes(original(document))));
			assertEquals("application/xml", original(document).getContentType());
			assertEquals("bill.xml", original(document).getName());
			assertEquals("application/pdf", file(document).getContentType());
			assertEquals("bill.pdf", file(document).getName());
			String text = OfficeSamples.text(file(document));
			assertTrue(text, text.contains("123456XX"));
			assertTrue(text, text.contains("336,90"));
			assertTrue(text, text.contains("Zeitschrift [...]"));
			assertTrue(note(document), note(document).contains("Rechnungsnummer"));
			assertEquals("The same file is known.", document, add(InvoiceSamples.sent(content, "copy")));
		}
	}

	/** A credit note: its amount is positive, as the model reads it as well, and markup in a text is text. */
	public void testCreditNote() throws Exception {
		_model.put("numbers", "[{\"label\": \"Gutschrift-Nr.\", \"number\": \"GS 2026 004\"}, "
			+ "{\"label\": \"Rechnungsnummer\", \"number\": \"RE-2026-771\"}, {\"label\": \"Kunden-Nr.\", \"number\": \"4401\"}]");
		_model.put("pictureText", "\"GS 2026 004 RE-2026-771 4401\"");
		TLObject document = read(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.CREDIT_NOTE), "credit.xml"));

		assertValues(document, "2026-11-20", 47.6, "EUR", "2001-02-02");
		assertEquals("The label of the model is kept, a customer number it misread is not.",
			List.of("Gutschrift-Nr.: GS-2026-004", "Kundennummer: LB-4400", "Rechnungsnummer: RE-2026-771"), numbers(document));
		String text = OfficeSamples.text(file(document));
		assertTrue(text, text.contains("<b>einer</b>"));
		assertTrue(text, text.contains("Łódź"));
		assertTrue(text, text.contains("<img src="));
	}

	/** A number only the data has is stored, and the marks of the dossiers find it. */
	public void testMarks() throws Exception {
		FilingFixture.dossiers(List.of("Light"));
		FilingFixture.mark("Light", "LB 4400", null);
		TLObject document = add(pdf(InvoiceSamples.text(InvoiceSamples.CREDIT_NOTE)));
		FilingFixture.startReading();
		awaitState(document, "filed");

		assertEquals(List.of("Light"), eval("d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.label()).toList()", document));
	}

	/** Damaged XML has failed with the reason, and is there to be downloaded. */
	public void testDamagedXml() throws Exception {
		String text = InvoiceSamples.text(InvoiceSamples.UBL);
		String half = text.substring(0, text.length() / 2);
		TLObject damaged = add(InvoiceSamples.sent(half, "half.xml"));
		int root = text.indexOf("<ubl:Invoice");
		TLObject entity = add(InvoiceSamples.sent(text.substring(0, root)
			+ "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/hostname\">]>" + text.substring(root).replace("123456XX", "&e;"), "entity.xml"));
		FilingFixture.startReading();
		awaitState(damaged, "failed");
		awaitState(entity, "failed");

		assertEquals("Die elektronische Rechnung ist beschädigt und konnte nicht gelesen werden.", get(damaged, "filingMessage"));
		assertTrue(get(entity, "filingMessage").toString(), get(entity, "filingMessage").toString().contains("DTD"));
		assertNull(file(damaged));
		assertEquals(half, new String(bytes(original(damaged)), StandardCharsets.UTF_8));
		assertEquals("The model was not asked.", 0, ScriptedProvider.requests().size());

		// Read again, nothing is different.
		change("d -> scriniariusReadAgain($d)", damaged);
		awaitState(damaged, "failed");
	}

	/** Other XML files are stored as they are and not read. */
	public void testOtherXml() throws Exception {
		for (String text : List.of("<note/>", "<Invoice/>", "<html xmlns=\"http://www.w3.org/1999/xhtml\"/>",
			InvoiceSamples.text(InvoiceSamples.ZUGFERD_1))) {
			TLObject document = add(InvoiceSamples.sent(text, "xrechnung.xml"));
			assertEquals("unmatched", state(document));
			assertNull(original(document));
			assertEquals(text, new String(bytes(file(document)), StandardCharsets.UTF_8));
		}
		assertEquals(4, count());
		assertEquals("The model was not asked.", 0, ScriptedProvider.requests().size());
	}

	/** While office files wait for LibreOffice, electronic invoices are read, and the others go on waiting. */
	public void testWithoutLibreOffice() throws Exception {
		OfficeSamples.configureDefault();
		var property = config().descriptor().getProperty(ReadingService.Config.RETRY_INTERVAL);
		config().update(property, Long.valueOf(60_000));
		var directory = Files.createTempDirectory("test-invoices");
		try {
			OfficeSamples.configure(OfficeSamples.program(directory, FilingFixture.pdf("x")).toString(), 60_000);
			TLObject office = add(OfficeSamples.sent(OfficeSamples.file("odt", "Zebra"), "letter.odt"));
			OfficeSamples.configure("/not/there/soffice", 60_000);
			FilingFixture.startReading();
			await(() -> eval("`scriniarius#ROOT`.get(`scriniarius:Archive#conversionProblem`)") != null);

			TLObject invoice = add(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.UBL), "bill.xml"));
			awaitState(invoice, "unmatched");
			assertEquals("pending", state(office));
			assertNotNull(eval("`scriniarius#ROOT`.get(`scriniarius:Archive#conversionProblem`)"));
		} finally {
			config().reset(property);
			FileUtilities.deleteR(directory.toFile());
		}
	}

	/** The document claims only what still is as in the data. */
	public void testNoteAfterChanges() throws Exception {
		TLObject document = read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf"));
		change("""
			d -> {
			  $d.set(`scriniarius:Document#amount`, 5.0);
			  $d.set(`scriniarius:Document#dueDate`, null);
			  $d.get(`scriniarius:Document#numbers`).firstElement().set(`scriniarius:DocumentNumber#number`, "0815");
			}""", document);
		assertEquals("Aus den Daten der Rechnung von Bei Spiel GmbH übernommen: Datum, Währung, Zahlungsart, Kundennummer.", note(document));

		// Filed again, the values of the person stay.
		change("d -> scriniariusPlace($d)", document);
		assertEquals("Aus den Daten der Rechnung von Bei Spiel GmbH übernommen: Datum, Währung, Zahlungsart, Kundennummer.", note(document));

		// Read again, all are those of the data.
		change("d -> scriniariusReadAgain($d)", document);
		awaitState(document, "unmatched");
		assertValues(document, "2020-11-21", 571.04, "EUR", "2020-12-12");
		assertTrue(note(document), note(document).contains("Betrag"));

		// Nothing is left of it.
		change("""
			d -> {
			  $d.set(`scriniarius:Document#documentDate`, null);
			  $d.set(`scriniarius:Document#amount`, null);
			  $d.set(`scriniarius:Document#currency`, null);
			  $d.set(`scriniarius:Document#dueDate`, null);
			  $d.set(`scriniarius:Document#paymentMethod`, null);
			  $d.set(`scriniarius:Document#numbers`, []);
			}""", document);
		assertNull(note(document));
	}

	/** A document from before the data was read takes its values when it is read again. */
	public void testReadBefore() throws Exception {
		TLObject document = read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf"));
		change("""
			d -> {
			  $d.set(`scriniarius:Document#invoiceData`, null);
			  $d.set(`scriniarius:Document#amount`, 1.11);
			}""", document);
		assertNull(note(document));

		change("d -> scriniariusReadAgain($d)", document);
		awaitState(document, "unmatched");
		assertEquals(571.04, get(document, "amount"));
		assertNotNull(note(document));
	}

	/** Another file without data takes the statement away, also before it is read. */
	public void testReplaced() throws Exception {
		TLObject document = read(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.UBL), "bill.xml"));
		assertNotNull(note(document));
		FilingFixture.stopReading();

		change("d -> file -> $d.set(`scriniarius:Document#original`, $file)", document,
			InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.CREDIT_NOTE), "credit.xml"));
		assertEquals("pending", state(document));
		assertNull(file(document));
		assertNull("Nothing was taken from the new data yet, though the currency is the same.", note(document));
		FilingFixture.startReading();
		awaitState(document, "unmatched");
		assertNotNull(note(document));
		FilingFixture.stopReading();

		change("d -> file -> scriniariusReplaceFile($d, $file)", document,
			InvoiceSamples.pdf(FilingFixture.pdf("A letter"), "letter.pdf"));
		assertNull(original(document));
		assertNull(note(document));
	}

	/** Moved to another area, the document knows its sender from the data and keeps what it says. */
	public void testMoved() throws Exception {
		TLObject document = read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf"));
		String before = note(document);
		TLObject other = FilingFixture.area("Other");
		change("d -> area -> scriniariusMove($d, $area)", document, other);
		awaitState(document, "unmatched");

		assertEquals("Bei Spiel GmbH", correspondent(document, "name"));
		assertEquals(before, note(document));
	}

	/** Several at once: one that was read, one that has no PDF file yet, and one the other area has already. */
	public void testSeveral() throws Exception {
		TLObject read = read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf"));
		String before = note(read);
		FilingFixture.stopReading();
		TLObject waiting = add(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.UBL), "bill.xml"));
		TLObject known = add(InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.CII), "known.xml"));
		TLObject other = FilingFixture.area("Other");
		change("area -> file -> scriniariusAddFile($area, null, 'There', $file, true)", other,
			InvoiceSamples.sent(InvoiceSamples.content(InvoiceSamples.CII), "there.xml"));
		FilingFixture.dossiers(List.of("House"));
		FilingFixture.tags(FilingFixture.area(), List.of("bill", "invoice"));
		List<TLObject> all = List.of(read, waiting, known);

		String tag = "all(`scriniarius:Tag`).filter(t -> $t.get(`scriniarius:Tag#name`) == '%s').singleElement()";
		assertEquals(3.0, change("ds -> scriniariusTagAll($ds, [" + tag.formatted("bill") + "], [])['number']", all));
		change("scriniariusMerge(" + tag.formatted("bill") + ", " + tag.formatted("invoice") + ")");
		assertEquals(3.0, change("ds -> scriniariusAssignAll($ds, all(`scriniarius:Dossier`).singleElement(), [])['number']", all));
		FilingFixture.startReading();
		FilingFixture.awaitRead();
		for (TLObject document : all) {
			assertEquals("filed", state(document));
			assertEquals(List.of("House"), eval("d -> $d.get(`scriniarius:Document#dossiers`).map(x -> label($x)).toList()", document));
			assertEquals(List.of("invoice"), eval("d -> $d.get(`scriniarius:Document#tags`).map(x -> label($x)).toList()", document));
			assertNotNull(note(document));
		}

		assertEquals(2.0, change("ds -> area -> scriniariusMoveAll($ds, $area)['number']", all, other));
		FilingFixture.awaitRead();
		assertEquals("The other area has it already.", "filed", state(known));
		assertEquals("unmatched", state(waiting));
		assertEquals("Bei Spiel GmbH", correspondent(read, "name"));
		assertEquals(before, note(read));
		assertEquals("[Seller name]", correspondent(waiting, "name"));

		// While the language model is asked about the first one, and the others wait.
		CountDownLatch asked = new CountDownLatch(1);
		CountDownLatch deleted = new CountDownLatch(1);
		ScriptedProvider.install((request, turn) -> {
			asked.countDown();
			try {
				deleted.await();
			} catch (InterruptedException ex) {
				throw new IllegalStateException("The connection was closed.", ex);
			}
			return Reply.text(answer(request));
		});
		try {
			change("ds -> $ds.foreach(d -> scriniariusReadAgain($d))", all);
			assertTrue("The language model is asked.", asked.await(20, TimeUnit.SECONDS));
			HistoryUtils.updateSessionRevision();
			assertEquals(3.0, change("ds -> scriniariusDeleteAll($ds)['number']", all));
		} finally {
			deleted.countDown();
		}
		FilingFixture.awaitRead();
		assertEquals(1, count());
	}

	/** "Edit pages": turned pages keep the data in the file, a part that is split off has none. */
	public void testEditPages() throws Exception {
		TLObject document = read(InvoiceSamples.pdf(
			InvoiceSamples.pdfWith(3, InvoiceSamples.content(InvoiceSamples.PAID)), "bill.pdf"));
		change("""
			d -> scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesOriginal(3), 1, "turn"))""", document);
		assertNotNull(eval("d -> invoiceRead($d.get(`scriniarius:Document#file`))", document));
		assertNotNull(note(document));

		change("""
			d -> scriniariusPagesSave($d, $d.get(`scriniarius:Document#file`),
			  scriniariusPagesChange(scriniariusPagesOriginal(3), 2, "split"))""", document);
		FilingFixture.awaitRead();
		assertEquals(2, count());
		assertNotNull(note(document));
		TLObject part = (TLObject) eval("d -> all(`scriniarius:Document`).filter(x -> $x != $d).singleElement()", document);
		assertNull(eval("d -> invoiceRead($d.get(`scriniarius:Document#file`))", part));
		assertNull(note(part));
		assertValues(part, "2001-01-01", 1.11, "USD", "2001-02-02");
	}

	/** A date the model wrote illegibly is not reported if the data has it. */
	public void testUnreadDates() throws Exception {
		_model.put("dueDate", "\"soon\"");
		_model.put("documentDate", "\"05/06/2026\"");
		TLObject document = read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf"));
		assertNull(get(document, "filingMessage"));

		TLObject minimum = read(pdf(InvoiceSamples.text(InvoiceSamples.MINIMUM)));
		String hint = (String) get(minimum, "filingMessage");
		assertTrue(hint, hint.contains("soon"));
		assertFalse(hint, hint.contains("05/06/2026"));
	}

	/** What the data states is not looked for in the text, only what neither it nor the model has. */
	public void testMissingInTheData() throws Exception {
		_model.put("documentDate", "null");
		_model.put("amount", "null");
		_model.put("currency", "null");
		_found = ", \"documentDate\": \"2002-03-04\", \"amount\": 2.22, \"currency\": \"USD\"";
		assertValues(read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf")),
			"2020-11-21", 571.04, "EUR", "2020-12-12");
		assertEquals("[]", lookedFor());

		TLObject undated = read(pdf(InvoiceSamples.text(InvoiceSamples.MINIMUM).replace("20261103", "20261199")));
		assertValues(undated, "2002-03-04", 119.0, "EUR", "2001-02-02");
		assertEquals("[documentDate]", lookedFor());
		assertFalse(note(undated), note(undated).contains("Datum"));
	}

	/** The due date of the data is the date if there is no other. */
	public void testDueDateOfTheData() throws Exception {
		_model.put("documentDate", "null");
		TLObject document = read(pdf(InvoiceSamples.text(InvoiceSamples.ZUGFERD_1).replace("20150305", "20150399")));
		assertValues(document, "2015-04-04", 59.5, "EUR", "2015-04-04");
	}

	/** What the last request of the second step asks for beside correspondent, subject, tags and persons. */
	private static String lookedFor() {
		List<ProviderRequest> requests = ScriptedProvider.requests();
		Map<?, ?> schema = requests.get(requests.size() - 1).responseFormat().schema();
		return ((Map<?, ?>) schema.get("properties")).keySet().stream()
			.filter(name -> !List.of("correspondent", "subject", "tags", "persons").contains(name)).toList().toString();
	}

	/** The sender in the data is the correspondent, also if the model decides that there is none. */
	public void testModelNamesNoCorrespondent() throws Exception {
		_noCorrespondent = true;
		TLObject document = read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf"));
		assertEquals("Bei Spiel GmbH", correspondent(document, "name"));

		change("d -> area -> scriniariusMove($d, $area)", document, FilingFixture.area("Other"));
		awaitState(document, "unmatched");
		assertEquals("Bei Spiel GmbH", correspondent(document, "name"));
	}

	/** A sender who was merged into another one is that one, also if the model decides that there is none. */
	public void testMergedSender() throws Exception {
		TLObject document = read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf"));
		String before = note(document);
		FilingFixture.correspondents(FilingFixture.area(), List.of("Spiel AG"));
		change("""
			d -> scriniariusMerge($d.get(`scriniarius:Document#correspondent`),
			  all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == "Spiel AG").singleElement())""", document);
		assertEquals("Spiel AG", correspondent(document, "name"));
		assertEquals("Ecke 12\n12345 Stadthausen", correspondent(document, "address"));
		assertEquals(before, note(document));

		for (boolean none : new boolean[] { false, true }) {
			_noCorrespondent = none;
			change("d -> scriniariusReadAgain($d)", document);
			awaitState(document, "unmatched");
			assertEquals("Spiel AG", correspondent(document, "name"));
			assertEquals(1.0, eval("all(`scriniarius:Correspondent`).size()"));
		}
	}

	/** An invoice the buyer has issued comes from the buyer, whose number for the seller is none of a customer. */
	public void testSelfBilled() throws Exception {
		TLObject document = read(InvoiceSamples.sent(
			InvoiceSamples.text(InvoiceSamples.CII).replace(">380<", ">389<"), "bill.xml"));
		assertEquals("[Buyer name]", correspondent(document, "name"));
		assertEquals(List.of("Rechnungsnummer: 123456XX", "Meter: 204711"), numbers(document));
	}

	/** The recipient is the buyer of the data, or the seller if the buyer has issued the invoice; without a name in the data, it is the one read. */
	public void testRecipient() throws Exception {
		assertEquals("Theodor Est",
			get(read(InvoiceSamples.pdf(InvoiceSamples.content(InvoiceSamples.ZUGFERD), "bill.pdf")), "recipient"));
		assertEquals("[Seller name]", get(read(InvoiceSamples.sent(
			InvoiceSamples.text(InvoiceSamples.CII).replace(">380<", ">389<"), "bill.xml")), "recipient"));

		String buyer = "<ram:Name>Erika Muster</ram:Name>";
		String data = InvoiceSamples.text(InvoiceSamples.MINIMUM);
		assertTrue(data.contains(buyer));
		assertEquals("Model Recipient", get(read(pdf(data.replace(buyer, ""))), "recipient"));
		assertEquals("Model Recipient",
			get(read(pdf(data.replace(buyer, "<ram:Name>" + "x".repeat(201) + "</ram:Name>"))), "recipient"));
		assertEquals("Muster Handel", get(read(pdf(data.replace(buyer, "<ram:SpecifiedLegalOrganization>"
			+ "<ram:TradingBusinessName>Muster Handel</ram:TradingBusinessName></ram:SpecifiedLegalOrganization>"))), "recipient"));
	}

	private static BinaryData pdf(String data) throws IOException {
		return InvoiceSamples.pdf(InvoiceSamples.pdfWith(1, data.getBytes(StandardCharsets.UTF_8)), "bill.pdf");
	}

	/** Adds the file and has it read. */
	private TLObject read(BinaryData file) throws Exception {
		TLObject document = add(file);
		FilingFixture.startReading();
		awaitState(document, "unmatched");
		return document;
	}

	private TLObject add(BinaryData file) {
		HistoryUtils.updateSessionRevision();
		TLObject result = (TLObject) FilingFixture.change(_user,
			"area -> name -> file -> scriniariusAddFile($area, null, $name, $file, true)",
			FilingFixture.area(), file.getName(), file);
		HistoryUtils.updateSessionRevision();
		FilingFixture.pause();
		return result;
	}

	private void assertRefused(String reason, BinaryData file) {
		try {
			add(file);
		} catch (RuntimeException ex) {
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				if (cause instanceof TopLogicException && String.valueOf(cause.getMessage()).contains(reason)) {
					return;
				}
			}
			throw new AssertionError("Another reason", ex);
		}
		fail("This file is not taken: " + file.getName());
	}

	private static void assertValues(TLObject document, String date, double amount, String currency, String dueDate) {
		assertEquals(date, day(document, "documentDate"));
		assertEquals(Double.valueOf(amount), get(document, "amount"));
		assertEquals(currency, get(document, "currency"));
		assertEquals(dueDate, day(document, "dueDate"));
	}

	private static Object day(TLObject document, String attribute) {
		return eval("d -> dateFormat('yyyy-MM-dd').format($d.get(`scriniarius:Document#" + attribute + "`))", document);
	}

	private static Object numbers(TLObject document) {
		return eval("""
			d -> $d.get(`scriniarius:Document#numbers`)
			  .map(n -> $n.get(`scriniarius:DocumentNumber#label`) + ": " + $n.get(`scriniarius:DocumentNumber#number`)).toList()""", document);
	}

	private static Object correspondent(TLObject document, String attribute) {
		return eval("d -> $d.get(`scriniarius:Document#correspondent`).get(`scriniarius:Correspondent#" + attribute + "`)", document);
	}

	/** What the document says of its values. */
	private static String note(TLObject document) {
		return (String) get(document, "invoiceNote");
	}

	private static BinaryData file(TLObject document) {
		return (BinaryData) get(document, "file");
	}

	private static BinaryData original(TLObject document) {
		return (BinaryData) get(document, "original");
	}

	private static Object get(TLObject document, String attribute) {
		return eval("d -> $d.get(`scriniarius:Document#" + attribute + "`)", document);
	}

	private static String state(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private static int count() {
		return ((Number) eval("all(`scriniarius:Document`).size()")).intValue();
	}

	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	private static Object change(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		Object result = FilingFixture.change(FilingFixture.root(), script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private static byte[] bytes(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		}
	}

	private static void problem(String value) {
		change("value -> `scriniarius#ROOT`.set(`scriniarius:Archive#conversionProblem`, $value)", value);
	}

	private static ReadingService.Config config() throws Exception {
		return (ReadingService.Config) ApplicationConfig.getInstance().getServiceConfiguration(ReadingService.class);
	}

	private static void awaitState(TLObject document, String expected) throws InterruptedException {
		await(() -> expected.equals(state(document)));
	}

	private static void await(BooleanSupplier condition) throws InterruptedException {
		long end = System.currentTimeMillis() + 20_000;
		while (!condition.getAsBoolean()) {
			assertTrue("The documents are read: " + eval("""
				all(`scriniarius:Document`).map(d -> $d.get(`scriniarius:Document#filingState`).label() + ": "
				  + $d.get(`scriniarius:Document#filingMessage`)).toList()"""), System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	/** Describes each document in the same way, and assigns the sender it is told. */
	private String answer(ProviderRequest request) {
		String messages = request.messages().toString();
		if (!request.tools().isEmpty()) {
			String sender = messages.replaceFirst("(?s).*\\nSender: ([^\\n]*)\\n.*", "$1");
			return "{\"correspondent\": " + (_noCorrespondent ? "null" : "\"" + sender + "\"") + ", \"tags\": [], \"persons\": []" + _found + "}";
		}
		int assigned = messages.indexOf("{\"correspondent\": ");
		if (assigned >= 0) {
			return messages.substring(assigned, messages.indexOf('}', assigned) + 1);
		}
		return _model.entrySet().stream().map(entry -> "\"" + entry.getKey() + "\": " + entry.getValue())
			.collect(Collectors.joining(", ", "{", "}"));
	}

	/** The tests on the services of the filing, with the reading. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestElectronicInvoices.class, WebDavService.Module.INSTANCE);
	}
}
