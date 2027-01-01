/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;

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
			afterEnd();
			household.assertEnd(folder());
		}

		/** What <code>ablauf.md</code> offers after the end, which changes nothing the next phase begins with. */
		default void afterEnd() throws Exception {
			// Nothing.
		}
	}

	/** One case of a {@link Phase}. */
	interface Step {
		/** Does the case and checks what is to be seen. */
		void run() throws Exception;
	}

	/** A row "| dossier | amount |" of the table at the end of <code>ablauf.md</code>. Securities are not in it: they count units. */
	private static final Pattern BALANCE = Pattern.compile("^\\| ([^|]+) \\| (-?[0-9.]+,[0-9]{2}) \\|$", Pattern.MULTILINE);

	/** A row "| kind of open items | number of the family | number of the club |" there. */
	private static final Pattern NUMBER = Pattern.compile("^\\| ([^|]+) \\| ([0-9]+) \\| ([0-9]+) \\|$", Pattern.MULTILINE);

	/** A row "| day | contract | amount |" of the expected payments there. */
	private static final Pattern EXPECTED = Pattern.compile("^\\| ([0-9.]{10}) \\| ([^|]+) \\| ([0-9.]+,[0-9]{2}) \\|$", Pattern.MULTILINE);

	/** Days on which the end is looked at. What is expected then depends on the statements, not on the day. */
	private static final List<String> LATER = List.of("2026-07-01", "2036-12-31");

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

	/** What it answers when it is to write a parser. */
	volatile String _parser = "";

	/** An archive with the two areas and nothing in them, as step 1 to 3 of the first preparation leave it. */
	MusterHousehold() {
		ScriptedProvider.install((request, turn) -> Reply.text(request.messages().toString().contains("What is document 1?") ? "1: AccountStatement"
			: request.messages().toString().contains("Write the signature and the script for the new document.") ? _parser : request.tools().isEmpty() ? _description : "{\"tags\": [], \"persons\": []}"));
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
		describe(title, "invoice");
		TLObject document = drop(_family, dossier, path);
		FilingFixture.awaitRead();
		HistoryUtils.updateSessionRevision();
		TestCase.assertEquals("Read.", "filed", eval("d -> $d.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document));
		TestCase.assertEquals("Stays where it was uploaded.", dossier, dossiers(document));
		return document;
	}

	/** What the language model says of the documents that are read from now on. */
	void describe(String title, String kind) {
		_description = "{\"readable\": true, \"kind\": \"" + kind + "\", \"title\": \"" + title + "\", \"numbers\": []}";
	}

	/** <i>Upload</i> in the list of documents of a dossier, or in the inbox without one. The reading has only begun then. */
	TLObject drop(TLObject area, String dossier, String path) {
		Path file = MusterFiles.HOUSEHOLD.resolve(path);
		try {
			return (TLObject) change("area -> d -> file -> scriniariusUpload($area, $d, $file)", area, dossier == null ? null : dossier(dossier),
				BinaryDataFactory.createBinaryData(Files.readAllBytes(file), path.endsWith(".csv") ? "text/csv" : path.endsWith(".xml") ? "text/xml" : "application/pdf",
					file.getFileName().toString()));
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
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

	/** The names of the dossiers of a document, sorted. */
	String dossiers(TLObject document) {
		return (String) eval("d -> $d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).sort().join(', ')", document);
	}

	/** Evaluates as Anna, without a change. */
	Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(_anna, script, arguments);
	}

	/** As {@link #eval(String, Object...)}, with the texts Anna reads. */
	Object german(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return TLContextManager.inPersonContext(_anna, () -> {
			TLContext.getContext().setCurrentLocale(Locale.GERMAN);
			return FilingFixture.evalHere(script, arguments);
		});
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

	/**
	 * What "Dates" shows of the contracts of the family: day, dossier, amount, and whether it is expected or did not come.
	 *
	 * @param today
	 *        The day on which the page is opened.
	 */
	List<String> expectedPayments(String today) {
		return ((List<?>) german("""
			area -> today -> scriniariusExpectedPayments($area, dateFormat("yyyy-MM-dd").parse($today)).map(e -> dateFormat("dd.MM.yyyy").format($e["date"]) + " "
			  + $e["dossier"].get(`scriniarius:Dossier#name`) + " " + numberFormat("#,##0.00").format($e["amount"]) + " " + $e["text"]).toList()""", _family, today))
			.stream().map(String::valueOf).toList();
	}

	/** The open payments of the family. */
	List<?> openPayments() {
		return (List<?>) eval("area -> scriniariusOpenPayments($area).toList()", _family);
	}

	/** The number of open items of an area by their kind. */
	Map<String, Integer> openItems(TLObject area) {
		Map<String, Integer> result = new TreeMap<>();
		for (Object kind : (List<?>) eval("area -> scriniariusOpenItems($area).map(i -> $i['kind'])", area)) {
			result.merge((String) kind, Integer.valueOf(1), Integer::sum);
		}
		TestCase.assertEquals("The number in the sidebar.", result.values().stream().mapToInt(Integer::intValue).sum(),
			((Number) eval("area -> scriniariusOpenItemCount($area)", area)).intValue());
		return result;
	}

	/**
	 * Compares the accounts of the family and the club, their open items, their inboxes and the expected payments with the
	 * tables at the end of the steps. Without a table, nothing is open or expected.
	 */
	private void assertEnd(String folder) throws IOException {
		String steps = steps(folder);
		Map<String, Double> written = new TreeMap<>();
		Matcher row = BALANCE.matcher(steps);
		while (row.find()) {
			written.put(row.group(1), Double.valueOf(row.group(2).replace(".", "").replace(',', '.')));
		}
		Map<String, Double> actual = new TreeMap<>();
		for (Object name : (List<?>) eval("""
			areas -> all(`scriniarius:Dossier`).filter(d -> $areas.containsElement($d.get(`scriniarius:Dossier#area`)) && $d.get(`scriniarius:Dossier#account`) != null
			    && $d.get(`scriniarius:Dossier#account`).get(`scriniarius:Account#isin`) == null).map(d -> $d.get(`scriniarius:Dossier#name`)).toList()""", List.of(_family, _club))) {
			actual.put((String) name, balance((String) name));
		}
		TestCase.assertEquals("The end of " + folder, written, actual);

		String expected = EXPECTED.matcher(steps).results().map(match -> match.group(1) + " " + match.group(2) + " " + match.group(3) + " Zahlung erwartet")
			.collect(Collectors.joining("\n"));
		for (String day : LATER) {
			TestCase.assertEquals("Dates at the end of " + folder + " on " + day, expected, String.join("\n", expectedPayments(day)));
		}

		Map<String, List<Integer>> open = new TreeMap<>();
		Matcher number = NUMBER.matcher(steps);
		while (number.find()) {
			open.put(number.group(1), List.of(Integer.valueOf(number.group(2)), Integer.valueOf(number.group(3))));
		}
		Map<String, Integer> family = openItems(_family);
		Map<String, Integer> club = openItems(_club);
		if (open.isEmpty()) {
			TestCase.assertEquals("Open items.", Map.of(), family);
			TestCase.assertEquals("Open items.", Map.of(), club);
			return;
		}
		Map<String, List<Integer>> found = new TreeMap<>();
		Set<String> kinds = new TreeSet<>(family.keySet());
		kinds.addAll(club.keySet());
		for (String kind : kinds) {
			found.put((String) german("kind -> scriniariusOpenItemLabel($kind)", kind), List.of(family.getOrDefault(kind, 0), club.getOrDefault(kind, 0)));
		}
		found.put("Eingang", List.of(inInbox(_family), inInbox(_club)));
		TestCase.assertEquals("What is open at the end of " + folder, open, found);
	}

	private Integer inInbox(TLObject area) {
		return Integer.valueOf(((Number) eval("area -> scriniariusInbox($area).size()", area)).intValue());
	}

}
