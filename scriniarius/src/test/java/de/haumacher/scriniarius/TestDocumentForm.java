/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.layout.view.element.AttributeTableElement;
import com.top_logic.layout.view.element.FieldElement;
import com.top_logic.layout.view.element.FormElement;
import com.top_logic.model.TLObject;
import com.top_logic.model.annotate.DynamicVisibility;
import com.top_logic.model.form.definition.FormVisibility;
import com.top_logic.util.TLContextManager;

/**
 * Which fields the form of a document shows, depending on what is empty.
 */
public class TestDocumentForm extends BasicTestCase {

	/** Shown without a value, too: the gap says that something is missing. */
	private static final List<String> ALWAYS =
		List.of("name", "kind", "correspondent", "documentDate", "dossiers");

	/** Have a value in every document. */
	private static final List<String> FILLED = List.of("filingState", "added");

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("document-form-user");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
	}

	/** Without values, only the fields whose gap matters are shown; while editing, all but the original of a duplicate and an original file. */
	public void testEmptyDocument() throws Exception {
		TLObject document = document("");

		assertEquals(ALWAYS, without(shown(document, false), FILLED));
		assertEquals(without(fields(), List.of("duplicateOf", "original", "invoiceNote")), shown(document, true));
	}

	/** Each value brings its field, in the order of the form. */
	public void testFilledDocument() throws Exception {
		TLObject document = document("""
			original = new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, "Original");
			tag = new(`scriniarius:Tag`)..set(`scriniarius:Tag#area`, $area)..set(`scriniarius:Tag#name`, "Tag");
			$d.set(`scriniarius:Document#subject`, "Electricity");
			$d.set(`scriniarius:Document#period`, "2026");
			$d.set(`scriniarius:Document#recipient`, "Erika Example");
			$d.set(`scriniarius:Document#amount`, 12.5);
			$d.set(`scriniarius:Document#currency`, "EUR");
			$d.set(`scriniarius:Document#dueDate`, today());
			$d.set(`scriniarius:Document#values`, [new(`scriniarius:DocumentValue`)..set(`scriniarius:DocumentValue#definition`,
			  new(`scriniarius:KindValue`)..set(`scriniarius:KindValue#name`, "Balance"@en)..set(`scriniarius:KindValue#type`, `scriniarius:ValueType#money`))]);
			$d.set(`scriniarius:Document#tags`, [$tag]);
			$d.set(`scriniarius:Document#summary`, "Summary");
			$d.set(`scriniarius:Document#numbers`, [new(`scriniarius:DocumentNumber`)..set(`scriniarius:DocumentNumber#number`, "4711")]);
			$d.set(`scriniarius:Document#duplicateOf`, $original);
			""");

		assertEquals(List.of("name", "kind", "correspondent", "subject", "period", "recipient", "documentDate", "amount", "currency", "dueDate", "values", "dossiers",
			"tags", "summary", "numbers", "duplicateOf"), without(shown(document, false), FILLED, List.of("owner")));
		assertEquals(without(fields(), List.of("original", "invoiceNote")), shown(document, true));
	}

	/** Of a document made of an office file, only the original can be replaced; the PDF file is made of it. */
	public void testOriginal() throws Exception {
		String original = "$d.set(`scriniarius:Document#original`, binary(name: 'a.txt', data: 'A', contentType: 'text/plain', encoding: 'utf-8'));";
		TLObject waiting = document(original);
		assertTrue(shown(waiting, false).contains("original"));
		assertFalse(shown(waiting, false).contains("file"));
		assertTrue(shown(waiting, true).contains("original"));
		assertFalse(shown(waiting, true).contains("file"));

		TLObject converted = document(original
			+ "$d.set(`scriniarius:Document#file`, binary(name: 'a.pdf', data: 'A', contentType: 'application/pdf', encoding: 'utf-8'));");
		assertTrue(shown(converted, false).containsAll(List.of("file", "original")));
		assertEquals(FormVisibility.READ_ONLY, mode(converted, "file", true));
		assertEquals(FormVisibility.DEFAULT, mode(converted, "original", true));
	}

	private FormVisibility mode(TLObject document, String field, boolean editing) {
		return TLContextManager.inPersonContext(_user,
			() -> DynamicVisibility.mode(document, document.tType().getPartOrFail(field), editing));
	}

	/** A currency says nothing without an amount; an amount of zero is one. */
	public void testCurrency() throws Exception {
		TLObject noAmount = document("$d.set(`scriniarius:Document#currency`, \"EUR\");");
		assertFalse(shown(noAmount, false).contains("currency"));
		assertTrue(shown(noAmount, true).contains("currency"));

		TLObject zero = document("$d.set(`scriniarius:Document#amount`, 0.0); $d.set(`scriniarius:Document#currency`, \"EUR\");");
		assertTrue(shown(zero, false).containsAll(List.of("amount", "currency")));

		TLObject noCurrency = document("$d.set(`scriniarius:Document#amount`, 3.0);");
		assertTrue(shown(noCurrency, false).contains("amount"));
		assertFalse(shown(noCurrency, false).contains("currency"));
	}

	private TLObject document(String script) {
		TLObject result = (TLObject) FilingFixture.change(FilingFixture.root(), "area -> {"
			+ "d = new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#name`, \"Letter\")"
			+ "..set(`scriniarius:Document#owner`, null)..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);"
			+ script + " $d; }", FilingFixture.area());
		HistoryUtils.updateSessionRevision();
		return result;
	}

	/** The attributes the form shows of a document, in its order. */
	private List<String> shown(TLObject document, boolean editing) throws Exception {
		List<String> result = new ArrayList<>();
		for (String field : fields()) {
			FormVisibility mode = mode(document, field, editing);
			if (mode != FormVisibility.HIDDEN) {
				assertTrue(field + ": " + mode, mode == FormVisibility.DEFAULT);
				result.add(field);
			}
		}
		return result;
	}

	private static List<String> fields() throws Exception {
		List<FormElement.Config> forms = TestChatDock.find(
			ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + "scriniarius/document.view.xml"), FormElement.Config.class);
		assertEquals(1, forms.size());
		// The values are a table with a dialog of its own.
		return TestChatDock.find(forms.get(0), ConfigurationItem.class).stream()
			.map(element -> element instanceof FieldElement.Config field ? field.getAttribute()
				: element instanceof AttributeTableElement.Config table ? table.getAttribute() : null)
			.filter(Objects::nonNull).toList();
	}

	@SafeVarargs
	private static List<String> without(List<String> fields, List<String>... left) {
		List<String> result = new ArrayList<>(fields);
		for (List<String> names : left) {
			result.removeAll(names);
		}
		return result;
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestDocumentForm.class);
	}
}
