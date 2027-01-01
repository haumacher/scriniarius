/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.event.CommitChecker;
import com.top_logic.knowledge.service.event.CommitVetoException;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.search.expr.config.SearchBuilder;
import com.top_logic.model.search.expr.query.Args;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.MusterHousehold.Phase;

/**
 * Calls every function <code>scriniarius...</code> of the application with the objects of an area the account has no access to: it tells nothing and changes nothing.
 * Pages, the assistant and the MCP endpoint use these functions only.
 *
 * <p>
 * The area is that of the Muster family at the end of all phases, so there is something of everything. What a function gets is found by the names of its parameters. A new
 * function takes part by itself; for a parameter with a new name, a value is to be added here.
 * </p>
 */
public class TestForeignArea extends BasicTestCase {

	/** Calls of a function with any objects, besides the one that is known to do something. */
	private static final int CALLS = 5;

	/** Until a function has said or done something for a member of the family. */
	private static final int TRIES = 1000;

	/** Calls of a function with objects of two areas. */
	private static final int MIXED = 100;

	/** They calculate with what they are given, whoever asks. */
	private static final Set<String> CALCULATE = names("""
		BankDescription ContractName Effect FileHash Fingerprint InvoicePdf IsAmount IsReadable ModelSees Money OpenedText OpeningNumber OwnText PagesOriginal PagesPictures Period SameWord
		SplitAdd SplitChange SplitProblem SplitRemove SplitRest StartOfYesterday SumOfAmounts""");

	/**
	 * They tell of the user or the application and not of the area. The parts of the context of a filing have headings only, and the exported file is an empty one. A question
	 * names the object it is given, as the function <code>label</code> of the engine does for everybody.
	 */
	private static final Set<String> OWN = names("""
		Area Areas DeleteQuestion ExportAll FileNamePattern FileNamePatternSet FilingBudget FilingContext HasModel InvoiceNumberLabel MaxOutputTokens Members NumberRules NumberSchema
		OpenItemLabel ScanMeInbox""");

	/** They say why something is not possible. */
	private static final Set<String> REFUSE = names("""
		AddAmountRefusal AmountAnswerRefusal AssignEffect AssignRefusal ContractChangeRefusal ContractRefusal DeleteAll DeleteEffect DocumentContractRefusal ExportEffect FirstRefusal LoanStatementRefusal
		MergeEffect MoveAll MoveEffect MovePaymentsRefusal NoContractRefusal ParserRefusal PayInCashRefusal ReadAgainAll ReadAgainEffect ReleasePaymentsRefusal RestoreEffect
		TagAll TagEffect TakeOutAll TakeOutEffect TakeOutMessage""");

	/** What does nothing here even for a member of the family, by the test that calls it, or why no test is needed. */
	private static final Map<String, Set<String>> ELSEWHERE = Map.ofEntries(
		Map.entry("TestContractPayments.testAreasAndRights", names("ContractDifference KeepAmount TakeNewAmount PaymentContracts")),
		Map.entry("TestLoans.testRights", names("LeaveLoanStatement TakeLoanStatement")),
		Map.entry("TestWrittenParsers.testAdministration", names("ShippedParser")),
		Map.entry("TestWrittenParsers.testInsteadOfShipped", names("ShippedAlternative")),
		Map.entry("TestWrittenParsers.testMembers", names("CanCorrectParser CorrectParser ParserChecks ParserEntries ParserReplacement KeptReason TryParser ParserProgress ParserReason ParserResult ParserTrials Parsers WithdrawParser")),
		Map.entry("TestFilledForms.testRights", names("ConfirmForm ConfirmQuestion CorrectForm DiscardForm FormFileReplaced FormToConfirm FurtherAmounts LeaveForm TakeBackForm TakeBackQuestion TextsElsewhere")),
		Map.entry("TestWrittenParsers.testReadDifferently", names("BookAgain BookAgainQuestion BookAsRead FollowReading LeaveAsBooked ReadDifferences")),
		Map.entry("TestWrittenParsers.testAllNewTexts", names("CanReleaseKind NewTexts ReleaseKind")),
		Map.entry("TestAccounts.testNoAccess", names("NewPosting")),
		Map.entry("They calculate with what they are given.", names("""
			AmountProblem CheckFile Chosen ContractAmountProblem DateInName DaysAfter DistinctNames Done FileNameOf FirstRefusal HasAmount HasNumber InvoicePayment IsEmptyFile IsOfficeFile
			IsShippedParser IsTooLarge LoanProblem MayBeOfBank Named NeedsPdf NumbersIn OfficeFile OriginalFile PagesAppend PagesArrange PagesChange PagesPage PagesSummary PagesTurnedPicture
			PayeeRefusal ReadingLine SplitApply SplitChange SplitRest Stated StatedContract StatedDate StatedNumbers StatedPayment StatedValues StillOpen TitleOf WithFingerprint WithFingerprints
			WithInvoice""")),
		Map.entry("For Anna, no refusal is nothing.", names("NextDate TextRecognitionProblem")),
		Map.entry("Of documents, older than accounts: TestAreas, TestDocumentQueries, TestFilingTools, TestDeletedDocuments, TestKindValues.", names("""
			Assign ChatInArea CheckInvoiceData ComposedTitle DatesAhead DocumentCount DossierCount Entries Existing FieldMode FileRead FilingArea InvoiceData InvoiceNote InvoiceValues IsQueued
			KindNamed KindUsers Move Numbers PagesAdd PagesCheck PagesSave ReadingStatus Restore StoreValues StoredFile Subjects ValueEntered ValueFieldMode ValueFields ValueNamed ValueText""")));

	private static final String CHANGED = "Changed.";

	private static final String REFUSED = "Refused: ";

	private static boolean _played;

	private static MusterHousehold _household;

	private final Map<String, List<?>> _values = new HashMap<>();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		if (!_played) {
			_household = new MusterHousehold();
			for (Phase phase : TestMusterHousehold.phases(_household)) {
				phase.play(_household);
			}
			questions();
			club();
			_played = true;
		}
		HistoryUtils.updateSessionRevision();
		values(_household._family, List.of("Reparaturen", "Garten", "Familienkonto", "Stadtwerke Musterstadt 4711", "Musterschutz PH 118", "Beispielbank Baufinanzierung 990088", "Depot", "World ETF",
			"ACME AG", "Ökostrom Musterwind 88120", "Haus", "Bargeld"), "Rechnung-E-2025-311|Neue|statement-|purchase", "Elektro Musterstrom|Ökostrom Musterwind|Musterverlag|Gärtnerei Muster");
	}

	/** Nothing is open in the household at its end. For each kind of question, something is added that asks it. */
	private static void questions() {
		TLObject area = _household._family;
		openPayment("Familienkonto", "Elektro Musterstrom", "Rechnung E-2025-311", 80);
		openPayment("Familienkonto", "Ökostrom Musterwind", "Abschlag 88120", 99);
		openPayment("Familienkonto", "Musterverlag", "Abo 5522", 12);

		// A line of a statement that may be one of two payments.
		_household.createDossier(area, null, "Zweitkonto", null, false, false);
		_household.change("d -> iban -> scriniariusAddAccount($d, 'EUR', true, [], $iban)", _household.dossier("Zweitkonto"), BankSamples.OTHER_IBAN);
		openPayment("Zweitkonto", "Hotel Muster", "Zimmer", 33);
		openPayment("Zweitkonto", "Kino Muster", "Karten", 33);
		TLObject undecided = BankSamples.add(_household._anna, area, BankSamples.pdf("2233445577", "01.08.2026", "31.08.2026", "100", "67", BankSamples.line("12.08.2026", "Muster", "Zahlung", "-33")));
		assertEquals("undecided", BankSamples.state(undecided));

		// An account and a portfolio nobody has entered.
		BankSamples.add(_household._anna, area, BankSamples.statement("01.08.2026", "31.08.2026", "100", BankSamples.line("03.08.2026", "Muster", "Miete", "-20")));
		BankSamples.add(_household._anna, area, PortfolioSamples.purchase(PortfolioSamples.ETF, "3", "100.00", "03.08.2026", "05.08.2026"));

		// Letters about a contract and about one that does not exist, and an invoice in a dossier without an account.
		letter(area, "Neuer Abschlag", "Ökostrom Musterwind 88120", "Ökostrom Musterwind GmbH", "88120", 97);
		letter(area, "Neue Zeitung", null, "Musterverlag", "5522", 12);
		TLObject invoice = letter(area, "Rechnung Rasen", "Garten", "Gärtnerei Muster", null, null);
		_household.change("d -> i -> scriniariusAddPayment(from: $d.get(`scriniarius:Dossier#account`), amount: 45, date: dateFormat('yyyy-MM-dd').parse('2026-08-12'), payee: 'Gärtnerei Muster', invoice: $i)",
			_household.dossier("Familienkonto"), invoice);
	}

	/** The club has an account of its bank only. */
	private static void club() {
		TLObject area = _household._club;
		_household.createDossier(area, null, "Vereinsfahrt", null, true, false);
		_household.change("""
			area -> scriniariusCreateContract(area: $area, name: "Vereinsvertrag", partner: "Musterschutz Versicherung AG", number: "VV 1", amount: 9, from: dateFormat("yyyy-MM-dd").parse("2026-01-10"))""",
			area);
		letter(area, "Fahrt", "Vereinsfahrt", "Reisebus Muster", null, null);
		openPayment("Vereinskonto", "Reisebus Muster", "Fahrt", 45);
	}

	private static void openPayment(String from, String payee, String purpose, double amount) {
		_household.change("""
			d -> payee -> purpose -> amount -> scriniariusAddPayment(from: $d.get(`scriniarius:Dossier#account`), amount: $amount, date: dateFormat("yyyy-MM-dd").parse("2026-08-12"),
			  payee: $payee, purpose: $purpose)""", _household.dossier(from), payee, purpose, Double.valueOf(amount));
	}

	private static TLObject letter(TLObject area, String title, String dossier, String sender, String number, Integer regular) {
		return (TLObject) FilingFixture.change(FilingFixture.root(), """
			area -> title -> dossier -> sender -> number -> regular -> {
			  known = all(`scriniarius:Correspondent`).filter(c -> $c.get(`scriniarius:Correspondent#name`) == $sender && $c.get(`scriniarius:Correspondent#area`) == $area).firstElement();
			  new(`scriniarius:Document`)
			    ..set(`scriniarius:Document#area`, $area)
			    ..set(`scriniarius:Document#name`, $title)
			    ..set(`scriniarius:Document#correspondent`, if($known != null, $known, new(`scriniarius:Correspondent`)..set(`scriniarius:Correspondent#area`, $area)..set(`scriniarius:Correspondent#name`, $sender)))
			    ..set(`scriniarius:Document#documentDate`, dateFormat("yyyy-MM-dd").parse("2026-08-10"))
			    ..set(`scriniarius:Document#currency`, "EUR")
			    ..set(`scriniarius:Document#contractNumber`, $number)
			    ..set(`scriniarius:Document#regularAmount`, $regular)
			    ..set(`scriniarius:Document#paymentInterval`, if($regular == null, null, `scriniarius:PaymentInterval#monthly`))
			    ..set(`scriniarius:Document#amount`, if($regular == null, 45, null))
			    ..set(`scriniarius:Document#dossiers`, if($dossier == null, [], [$dossier]).toSet())
			    ..set(`scriniarius:Document#filingState`, `scriniarius:FilingState#filed`);
			}""", area, title, dossier == null ? null : _household.dossier(dossier), sender, number, regular);
	}

	/** What the functions get, by the names of their parameters: the objects of the family, and something plausible for the rest. */
	private void values(TLObject area, List<String> names, String someDocument, String somePayment) {
		List<TLObject> dossiers = names.stream().map(_household::dossier).toList();
		List<?> accounts = dossiers.stream().map(dossier -> family("$x.get(`scriniarius:Dossier#account`)", dossier)).filter(account -> account != null).toList();
		List<?> documents = some(area, "Document", "$x.get(`scriniarius:Document#area`) == $area", 1000);
		List<?> payments = some(area, "Payment", "$x.get(`scriniarius:Payment#area`) == $area", 1000);
		List<?> correspondents = some(area, "Correspondent", "$x.get(`scriniarius:Correspondent#area`) == $area", 5);
		List<?> days = List.of(day("2025-04-22"), day("2026-09-15"));
		Object file = BinaryDataFactory.createBinaryData(FilingFixture.pdf("Some text"), "application/pdf", "New.pdf");

		put("area", area);
		put("dossier", dossiers);
		put("dossiers", lists(dossiers));
		put("parent", dossiers);
		put("into", correspondents);
		put("account", accounts);
		put("portfolio", dossiers);
		put("security", dossiers);
		put("row", dossiers);
		put("except", dossiers);
		documents = more(documents, "Document#name", someDocument);
		payments = more(payments, "Payment#payee", somePayment);
		put("document", documents);
		put("documents", lists(documents));
		put("invoice", documents);
		put("payment", payments);
		put("payments", lists(payments));
		put("selection", lists(payments), lists(documents));
		put("displayed", lists(documents));
		put("former", lists(payments));
		put("posting", some(area, "Posting", "$x.container().get(`scriniarius:Payment#area`) == $area", 1000));
		put("line", some(area, "DocumentLine", "!$x.get(`scriniarius:DocumentLine#candidates`).isEmpty()", 5));
		put("statement", some(area, "BankDocument", "true", 1000), documents.stream().map(document -> family("scriniariusReadBankDocument($x)", (TLObject) document)).filter(result -> result != null).limit(5).toList());
		put("correspondent", correspondents);
		put("from", accounts, dossiers, correspondents, days);
		put("to", accounts);
		put("leaving", null, null, dossiers, lists(dossiers));
		put("entering", lists(dossiers));
		put("object", dossiers, documents, correspondents);
		put("objects", lists(dossiers));
		put("parts", accounts.stream().map(account -> List.of(Map.of("account", account, "amount", Integer.valueOf(12)))).toList());
		put("rows", accounts.stream().map(account -> List.of(Map.of("id", Double.valueOf(1), "account", account, "amount", Integer.valueOf(12)))).toList());
		put("marks", some(area, "Mark", "true", 5).stream().map(List::of).toList());
		put("entries", "day: $doc.bankTextBeside(\"Datum\")");
		put("leaveOut", "iban");
		put("parser", some(area, "Parser", "true", 5));
		put("tried", some(area, "ParserRound", "true", 5), some(area, "ParserTrial", "true", 5));
		put("value", some(area, "DocumentValue", "true", 5), "5");
		put("withDeleted", List.of(true, false));

		put("file", file);
		put("original", file);
		put("before", file);
		put("picture", file);
		put("files", List.of(List.of(file)));
		put("pictures", List.of(List.of(file)));
		put("sheets", List.of(List.of(file)));
		for (String day : List.of("date", "day", "documentDate", "debtDay", "start", "now", "today", "since", "until")) {
			put(day, days);
		}
		put("end", day("2027-12-31"));
		for (String text : List.of("text", "title", "remark", "reason", "notes", "purpose", "notPurpose", "description", "message", "tooltip", "word", "other", "fingerprint", "refusal", "status", "wkn")) {
			put(text, "Muster");
		}
		put("name", "Muster", "Neu.pdf");
		put("payee", "Baumarkt Musterhof");
		put("mandate", "M-4711");
		put("partner", "Stadtwerke Musterstadt");
		put("isin", "DE000A0TGJ55");
		put("iban", null, "DE17999000020000000200");
		put("currency", "EUR");
		put("number", "4711");
		put("part", "expenses");
		put("kind", "purchase", "payment");
		put("interval", FilingFixture.eval(FilingFixture.root(), "`scriniarius:PaymentInterval#monthly`"));
		put("pattern", "{title}");
		put("list", "added", "read");
		put("key", "amount");
		put("attribute", "name");
		put("change", "turn");
		for (String number : List.of("amount", "debt", "total", "quantity", "limit", "count", "days", "id", "page", "rotation", "budget", "rate", "fees", "taxes", "maxTokens")) {
			put(number, Double.valueOf(5));
		}
		put("year", Integer.valueOf(2025));
		put("amounts", List.of(List.of(Double.valueOf(5))));
		for (String flag : List.of("hasBalance", "withAccount", "withSold", "assigned", "paid", "replaced", "received", "waive", "byUser", "lookForMissing", "separate", "sameSender", "undated", "orMonth",
			"moved", "editMode")) {
			put(flag, Boolean.TRUE, Boolean.FALSE);
		}
		put("arrangement", List.of(List.of()));
		for (String other : List.of("holders", "add", "remove", "messages", "tools", "numbers", "values", "fingerprints")) {
			put(other, List.of(List.of()));
		}
		for (String other : List.of("described", "reading", "result")) {
			put(other, Map.of());
		}
		put("opens", "Muster");
		put("model", "scripted-model");
		put("responseFormat", "{}");
	}

	/** The objects whose name begins with one of those given are chosen as often as all the others. */
	private static List<?> more(List<?> objects, String attribute, String names) {
		List<Object> result = new ArrayList<>(objects);
		List<?> found = objects.stream().filter(object -> {
			String name = String.valueOf(family("$x.get(`scriniarius:" + attribute + "`)", (TLObject) object));
			return Stream.of(names.split("\\|")).anyMatch(name::startsWith);
		}).toList();
		assertTrue(attribute + " " + found, found.size() >= names.split("\\|").length);
		for (int n = 0; n < objects.size(); n += found.size()) {
			result.addAll(found);
		}
		return result;
	}

	/** Lists are taken as the values to choose from. */
	private void put(String parameter, Object... values) {
		List<Object> all = new ArrayList<>();
		for (Object value : values) {
			if (value instanceof List<?> some) {
				all.addAll(some);
			} else {
				all.add(value);
			}
		}
		_values.put(parameter, all);
	}

	private static List<?> lists(List<?> objects) {
		return objects.stream().map(List::of).toList();
	}

	private static Object family(String script, TLObject dossier) {
		return FilingFixture.eval(FilingFixture.root(), "x -> " + script, dossier);
	}

	private static List<?> some(TLObject area, String type, String condition, int limit) {
		return ((List<?>) FilingFixture.eval(FilingFixture.root(), "area -> all(`scriniarius:" + type + "`).filter(x -> " + condition + ").toList()", area)).stream().limit(limit).toList();
	}

	private static Date day(String day) {
		return (Date) FilingFixture.eval(FilingFixture.root(), "day -> dateFormat('yyyy-MM-dd').parse($day)", day);
	}

	private static Set<String> names(String text) {
		return Stream.of(text.trim().split("\\s+")).map(name -> "scriniarius" + name).collect(Collectors.toSet());
	}

	/** Calls a function by the names of its parameters. */
	private final class Call {

		final String _function;

		private final List<String> _parameters;

		private final QueryExecutor _script;

		private final Random _random;

		Call(String function) {
			_function = function;
			_parameters = List.copyOf(SearchBuilder.getInstance().getBuilder(function).descriptor().getArgumentNames());
			for (String parameter : _parameters) {
				assertTrue("A value for the parameter '" + parameter + "' of " + function + " is missing here.", _values.containsKey(parameter));
			}
			_script = FilingFixture.compile(_parameters.stream().map(name -> name + " -> ").collect(Collectors.joining()) + function
				+ _parameters.stream().map(name -> name + ": $" + name).collect(Collectors.joining(", ", "(", ")")));
			_random = new Random(function.hashCode());
		}

		boolean hasParameters() {
			return !_parameters.isEmpty();
		}

		Object[] arguments() {
			return _parameters.stream().map(_values::get).map(values -> values.isEmpty() ? null : values.get(_random.nextInt(values.size()))).toArray();
		}

		String perform(Person account, Object[] arguments, CommitChecker checker) {
			return call(account, _script, arguments, checker);
		}
	}

	/** Petra is in the club and not of the family. She gets what Anna gets something for, and more. */
	public void testNothingIsToldOrChanged() throws Exception {
		List<String> problems = new ArrayList<>();
		for (String function : functions()) {
			Call call = new Call(function);
			List<Object[]> calls = new ArrayList<>();
			boolean isUseful = false;
			for (int n = 0; n < (call.hasParameters() ? TRIES : 1) && !isUseful; n++) {
				Object[] arguments = call.arguments();
				String result = call.perform(_household._anna, arguments, null);
				isUseful = !result.isEmpty() && !result.startsWith(REFUSED);
				if (isUseful || n < CALLS) {
					calls.add(arguments);
				}
			}
			if (!isUseful && ELSEWHERE.values().stream().noneMatch(names -> names.contains(function))) {
				problems.add(function + " does nothing for Anna. Name the test that calls it for a foreign area.");
			}
			for (Object[] arguments : calls) {
				String result = call.perform(_household._petra, arguments, null);
				if (result.startsWith(CHANGED) && !function.equals("scriniariusFileNamePatternSet")) {
					problems.add(function + " changes something.");
				} else if (REFUSE.contains(function) ? result.contains("Muster")
					: !result.isEmpty() && !result.startsWith(REFUSED) && !CALCULATE.contains(function) && !OWN.contains(function)) {
					problems.add(function + " tells " + result);
				}
			}
		}
		assertEquals("", problems.stream().distinct().collect(Collectors.joining("\n")));
		for (String test : ELSEWHERE.keySet()) {
			if (test.startsWith("Test") && test.contains(".")) {
				Class.forName(getClass().getPackageName() + "." + test.substring(0, test.indexOf('.'))).getMethod(test.substring(test.indexOf('.') + 1));
			}
		}
	}

	/** Anna is in both areas. Whatever she combines, nothing that is stored refers from one of them to the other. */
	public void testNothingBetweenAreas() {
		Map<String, List<?>> family = new HashMap<>(_values);
		values(_household._club, List.of("Vereinskonto", "Vereinsfahrt", "Vereinsvertrag"), "Fahrt", "Reisebus Muster");
		family.forEach((parameter, values) -> {
			List<Object> both = new ArrayList<>(_values.get(parameter));
			// As many of each, though the club has little.
			for (int n = 1; !both.isEmpty() && both.size() < values.size(); n++) {
				both.add(both.get(n % _values.get(parameter).size()));
			}
			both.addAll(values);
			_values.put(parameter, both);
		});
		List<String> problems = new ArrayList<>();
		int[] changes = new int[1];
		for (String function : functions()) {
			Call call = new Call(function);
			for (int n = 0; n < (call.hasParameters() ? MIXED : 1); n++) {
				call.perform(_household._anna, call.arguments(), event -> {
					changes[0]++;
					Stream.concat(event.getCreatedObjects().values().stream(), event.getUpdatedObjects().values().stream()).map(item -> item.getWrapper())
						.filter(changed -> changed instanceof TLObject object && object.tValid()).map(TLObject.class::cast)
						.flatMap(TestForeignArea::acrossAreas).forEach(problem -> problems.add(function + ": " + problem));
				});
			}
		}
		assertEquals("", problems.stream().distinct().collect(Collectors.joining("\n")));
		assertTrue("Too little was changed: " + changes[0], changes[0] > 300);
	}

	/** The references of the object that lead to another area. */
	private static Stream<String> acrossAreas(TLObject object) {
		TLObject area = areaOf(object);
		if (area == null || !(object.tType() instanceof TLClass type)) {
			return Stream.empty();
		}
		return type.getAllParts().stream().filter(part -> part instanceof TLReference && !part.isDerived()).flatMap(part -> {
			Object value = object.tValue(part);
			return (value instanceof Collection<?> all ? all.stream() : Stream.of(value)).filter(TLObject.class::isInstance).map(TLObject.class::cast)
				.filter(other -> areaOf(other) != null && areaOf(other) != area).map(other -> type.getName() + "#" + part.getName());
		});
	}

	private static TLObject areaOf(TLObject object) {
		if (!(object.tType() instanceof TLClass type) || !type.getModule().getName().equals("scriniarius")) {
			return null;
		}
		if (type.getPart("area") != null && !type.getPart("area").isDerived()) {
			return (TLObject) object.tValueByName("area");
		}
		return object.tContainer() == null ? null : areaOf(object.tContainer());
	}

	/** What a call says, empty for nothing, beginning with {@link #CHANGED} or {@link #REFUSED}. No change is kept. */
	private static String call(Person account, QueryExecutor call, Object[] arguments, CommitChecker further) {
		return TLContextManager.inPersonContext(account, () -> {
			KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
			List<String> changes = new ArrayList<>();
			CommitChecker checker = event -> {
				if (!event.getCreatedObjectKeys().isEmpty() || !event.getUpdatedObjectKeys().isEmpty() || !event.getDeletedObjectKeys().isEmpty()) {
					changes.add(CHANGED);
					if (further != null) {
						further.checkCommit(event);
					}
					throw new CommitVetoException("Not kept.", kb);
				}
			};
			kb.addCommitChecker(checker);
			try (Transaction transaction = kb.beginTransaction()) {
				String told = said(call.executeWith(call.context(), Args.some(arguments)), Arrays.asList(arguments));
				transaction.commit();
				return told;
			} catch (Exception | StackOverflowError ex) {
				return changes.isEmpty() ? REFUSED + ex.getMessage() : CHANGED;
			} finally {
				kb.removeCommitChecker(checker);
			}
		});
	}

	/** Everything in the result that is not nothing. The arguments themselves are nothing new. */
	private static String said(Object result, Collection<?> arguments) {
		if (result == null || result.equals("") || result.equals(Boolean.FALSE) || result instanceof Number number && number.doubleValue() == 0 || arguments.contains(result)) {
			return "";
		}
		if (result instanceof Map<?, ?> map) {
			return map.entrySet().stream().map(entry -> {
				String value = said(entry.getValue(), arguments);
				return value.isEmpty() ? "" : entry.getKey() + "=" + value;
			}).filter(text -> !text.isEmpty()).collect(Collectors.joining("; "));
		}
		if (result instanceof Collection<?> all) {
			return all.stream().map(each -> said(each, arguments)).filter(text -> !text.isEmpty()).collect(Collectors.joining(", "));
		}
		return result.getClass().getSimpleName() + " " + result;
	}

	private static List<String> functions() {
		return SearchBuilder.getInstance().getMethodNames().stream().filter(name -> name.startsWith("scriniarius")).sorted().toList();
	}

	/** The services of the filing, with the reading of the documents and what a tool of the assistant needs. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestForeignArea.class, AgentExecutionStore.Module.INSTANCE, ResourcesModule.Module.INSTANCE);
	}

}
