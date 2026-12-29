/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * The invented Muster household of <code>src/test/musterhaushalt</code> in the archive of a test: its people, its areas,
 * and what a person does on the pages, done with the functions these pages call.
 *
 * <p>
 * Each {@link Phase} goes on where the one before has ended.
 * </p>
 */
final class MusterHousehold {

	/** A folder of the household, played as its <code>ablauf.md</code> describes it. */
	interface Phase {

		/** The name of the folder. */
		String folder();

		/** What is there before the first case. */
		void prepare() throws Exception;

		/** The cases by their number, in the order of <code>ablauf.md</code>. */
		Map<String, Step> cases();

		/** Plays the whole phase and compares its end with the table in <code>ablauf.md</code>. */
		default void play(MusterHousehold household) throws Exception {
			prepare();
			for (Entry<String, Step> step : cases().entrySet()) {
				try {
					step.getValue().run();
				} catch (Exception | AssertionError ex) {
					throw new AssertionError("Case " + step.getKey() + " of " + folder() + ": " + ex.getMessage(), ex);
				}
			}
			household.assertEnd(folder());
		}
	}

	/** One case of a {@link Phase}. */
	interface Step {
		/** Does the case and checks what is to be seen. */
		void run() throws Exception;
	}

	/** A row "| dossier | amount |" of the table at the end of <code>ablauf.md</code>. */
	private static final Pattern BALANCE = Pattern.compile("^\\| (\\S+) \\| (-?[0-9.]+,[0-9]{2}) \\|$", Pattern.MULTILINE);

	/** The member of the family who keeps the accounts, and is in the club, too. */
	final Person _anna = FilingFixture.account("muster-anna");

	/** The treasurer of the club, who is not of the family. */
	final Person _petra = FilingFixture.account("muster-petra");

	/** The area of the family. */
	final TLObject _family;

	/** The area of the club. */
	final TLObject _club;

	/** What the language model says of the document that is read next. */
	private volatile String _description = "";

	/** An archive with the two areas and nothing in them, as step 1 to 3 of the first preparation leave it. */
	MusterHousehold() {
		ScriptedProvider.install((request, turn) -> Reply.text(request.tools().isEmpty() ? _description : "{\"tags\": [], \"persons\": []}"));
		FilingFixture.clearArchive();
		FilingFixture.kinds();
		_family = FilingFixture.area();
		FilingFixture.change(FilingFixture.root(), """
			area -> anna -> $area
			  ..set(`scriniarius:Area#name`, "Familie Muster")
			  ..set(`scriniarius:Area#members`, [$anna])""", _family, _anna);
		_club = FilingFixture.area("Verein Muster", _anna, _petra);
	}

	/** The text of the steps in the given folder. */
	static String steps(String folder) throws IOException {
		return Files.readString(MusterFiles.HOUSEHOLD.resolve(folder).resolve("ablauf.md"));
	}

	/** <i>New dossier</i>, below the one with the given name or at the top. */
	void createDossier(TLObject area, String parent, String name, String description, boolean withAccount, boolean hasBalance) {
		change("""
			area -> parent -> name -> description -> withAccount -> hasBalance -> {
			  dossier = new(`scriniarius:Dossier`)
			    ..set(`scriniarius:Dossier#area`, $area)
			    ..set(`scriniarius:Dossier#parent`, $parent)
			    ..set(`scriniarius:Dossier#name`, $name)
			    ..set(`scriniarius:Dossier#description`, $description);
			  scriniariusSetAccount($dossier, $withAccount, "EUR", $hasBalance, []);
			}""", area, parent == null ? null : dossier(parent), name, description, withAccount, hasBalance);
	}

	/** <i>With account</i> in the dialog of a dossier. */
	void setAccount(String dossier, boolean withAccount) {
		change("d -> with -> scriniariusSetAccount($d, $with, 'EUR', false, [])", dossier(dossier), withAccount);
	}

	/**
	 * <i>Upload</i> in the list of documents of a dossier of the family, and the reading of the file.
	 *
	 * @param path
	 *        The file below {@link MusterFiles#HOUSEHOLD}.
	 * @param title
	 *        What the language model calls it.
	 */
	TLObject upload(String path, String dossier, String title) throws Exception {
		_description = "{\"readable\": true, \"kind\": \"invoice\", \"title\": \"" + title + "\", \"numbers\": [], \"pictureText\": \"\"}";
		Path file = MusterFiles.HOUSEHOLD.resolve(path);
		TLObject document = (TLObject) change("area -> d -> file -> scriniariusUpload($area, $d, $file)", _family, dossier(dossier),
			BinaryDataFactory.createBinaryData(Files.readAllBytes(file), "application/pdf", file.getFileName().toString()));
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals("Read.", "filed", eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document));
		TestCase.assertEquals("Stays where it was uploaded.", dossier, dossiers(document));
		return document;
	}

	/**
	 * <i>Enter payment</i>.
	 *
	 * @param amount
	 *        Below zero for money received.
	 */
	TLObject pay(String from, String to, double amount, String date, String payee, String purpose, TLObject invoice) {
		return (TLObject) change("""
			from -> to -> amount -> date -> payee -> purpose -> invoice -> scriniariusAddPayment(
			  from: $from.get(`scriniarius:Dossier#account`), to: $to.get(`scriniarius:Dossier#account`), amount: $amount,
			  date: dateFormat("yyyy-MM-dd").parse($date), payee: $payee, purpose: $purpose, invoice: $invoice)""",
			dossier(from), dossier(to), amount, date, payee, purpose, invoice);
	}

	/** The dossier with the given name, in any area. */
	TLObject dossier(String name) {
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement()", name);
	}

	/** The names of the dossiers of a document. */
	String dossiers(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).join(', ')", document);
	}

	/** Evaluates as Anna, without a change. */
	Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(_anna, script, arguments);
	}

	/** Changes something as Anna. */
	Object change(String script, Object... arguments) {
		Object result = FilingFixture.change(_anna, script, arguments);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	/**
	 * Checks the list of payments of a dossier, the last one first: date, payee, amount, "of" the whole of a split one,
	 * balance after it, the other accounts by name, and "open".
	 */
	void assertLines(String dossier, String... expected) {
		TestCase.assertEquals("Payments of " + dossier, String.join("\n", expected), ((List<?>) eval("""
			d -> scriniariusPaymentLines($d).map(l -> [dateFormat("yyyy-MM-dd").format($l["date"]),
			  $l["payment"].get(`scriniarius:Payment#payee`), $l["amount"], $l["whole"], $l["balance"],
			  $l["accounts"].map(a -> label($a)), $l["open"]])""", dossier(dossier))).stream().map(line -> {
				List<?> values = (List<?>) line;
				String whole = values.get(2).equals(values.get(3)) ? "" : String.format(Locale.ROOT, " of %.2f", values.get(3));
				String accounts = ((List<?>) values.get(5)).stream().map(String::valueOf).sorted().collect(Collectors.joining(", "));
				return String.format(Locale.ROOT, "%s %s %.2f%s = %.2f [%s]%s", values.get(0), values.get(1), values.get(2), whole, values.get(4),
					accounts, Boolean.TRUE.equals(values.get(6)) ? " open" : "");
			}).collect(Collectors.joining("\n")));
	}

	/** Checks what the title of the list says: the balance or the sum of the account. */
	void assertBalance(String dossier, double expected) {
		TestCase.assertEquals("Balance of " + dossier, expected, balance(dossier), 0.0);
	}

	private double balance(String dossier) {
		return ((Number) eval("d -> scriniariusAccountBalance($d.get(`scriniarius:Dossier#account`))", dossier(dossier))).doubleValue();
	}

	/** The open payments of the family. */
	List<?> openPayments() {
		return (List<?>) eval("area -> scriniariusOpenPayments($area).toList()", _family);
	}

	/** Compares all accounts with the table at the end of the steps, and checks that nothing is open. */
	private void assertEnd(String folder) throws IOException {
		Map<String, Double> written = new TreeMap<>();
		Matcher row = BALANCE.matcher(steps(folder));
		while (row.find()) {
			written.put(row.group(1), Double.valueOf(row.group(2).replace(".", "").replace(',', '.')));
		}
		Map<String, Double> actual = new TreeMap<>();
		for (Object name : (List<?>) eval("""
			all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#account`) != null)
			  .map(d -> $d.get(`scriniarius:Dossier#name`)).toList()""")) {
			actual.put((String) name, balance((String) name));
		}
		TestCase.assertEquals("The end of " + folder, written, actual);
		TestCase.assertEquals("Open payments.", List.of(), openPayments());
	}

}
