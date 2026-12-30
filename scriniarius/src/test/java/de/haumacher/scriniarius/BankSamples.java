/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.FilingFixture.*;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.bank.parser.ArtificialAccountCsv;
import de.haumacher.scriniarius.bank.parser.ArtificialCamt;
import de.haumacher.scriniarius.bank.parser.ArtificialIbanAccountCsv;
import de.haumacher.scriniarius.bank.parser.ArtificialStatementLayout;

/**
 * Artificial statements and exports of one invented account, and what the tests of their bookings ask for.
 *
 * <p>
 * The bank code 90000017 does not exist. Days are written as "12.01." and are in the year 2031, if none is given.
 * </p>
 */
final class BankSamples {

	/** The account 2233445566 at the invented bank. */
	static final String IBAN = "DE73900000172233445566";

	/** Another account there. */
	static final String OTHER_IBAN = "DE67900000172233445577";

	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

	/** A line both kinds of documents write in their way: the export in capitals and cut. */
	record Line(String day, String payee, String purpose, String amount) {
		// Pure data.
	}

	private BankSamples() {
		// Static utility.
	}

	static Line line(String day, String payee, String purpose, String amount) {
		return new Line(day, payee, purpose, amount);
	}

	private static String day(String day) {
		return day.length() > 6 ? day : day + "2031";
	}

	private static String german(BigDecimal amount) {
		return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(amount);
	}

	private static BigDecimal sum(List<Line> lines) {
		return lines.stream().map(line -> new BigDecimal(line.amount())).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	/** A statement in PDF with the balance before its first line. */
	static BinaryData statement(String from, String to, String opening, Line... lines) {
		return pdf("2233445566", from, to, opening, new BigDecimal(opening).add(sum(List.of(lines))).toPlainString(), lines);
	}

	/** A statement whose balances may contradict its lines. Without a first day, it does not print the time it covers. */
	static BinaryData pdf(String account, String from, String to, String opening, String closing, Line... lines) {
		String end = german(new BigDecimal(closing));
		ArtificialStatementLayout layout = new ArtificialStatementLayout().accountLine("Extra-Konto Nummer " + account).date(day(to)).bookingDates();
		if (from != null) {
			layout.period("Zeitraum: " + day(from) + " bis " + day(to));
		}
		byte[] content = layout.balances(german(new BigDecimal(opening)) + " Euro", end + " Euro").tableBalance(end)
			.page("1 von 1", Arrays.stream(lines).map(line -> ArtificialStatementLayout.dated(day(line.day()), day(line.day()),
				german(new BigDecimal(line.amount())), List.of("Lastschrift", line.payee()), line.purpose())).toArray(ArtificialStatementLayout.Line[]::new))
			.toPdf();
		return BinaryDataFactory.createBinaryData(content, "application/pdf", "statement-" + to + ".pdf");
	}

	/** An export with a balance for each line. */
	static BinaryData export(String madeAt, String from, String to, String closing, Line... oldestFirst) {
		List<Line> lines = new ArrayList<>(List.of(oldestFirst));
		Collections.reverse(lines);
		byte[] content = ArtificialIbanAccountCsv.descending(day(madeAt) + " 12:00", day(from) + " - " + day(to), german(new BigDecimal(closing)),
			lines.stream().map(line -> new ArtificialAccountCsv.Row(day(line.day()), day(line.day()), cut(line.payee()), "Lastschrift", cut(line.purpose()),
				german(new BigDecimal(line.amount())))).toList())
			.withIban(IBAN).toBytes();
		return BinaryDataFactory.createBinaryData(content, "text/csv", "export-" + to + ".csv");
	}

	/** A report or statement of any bank in the format CAMT with the balances before and after its lines, the oldest line first. */
	static ArtificialCamt camt(String type, String opening, Line... lines) {
		String last = parse(lines[lines.length - 1].day()).toString();
		return ArtificialCamt.message(type, 8, last + "T20:00:00")
			.withBalance("PRCD", parse(lines[0].day()).minusDays(1).toString(), opening)
			.withBalance("CLBD", last, new BigDecimal(opening).add(sum(List.of(lines))).toPlainString())
			.with(Arrays.stream(lines).map(line -> ArtificialCamt.payment(line.amount(), parse(line.day()).toString(), "LASTSCHRIFT", line.payee(), line.purpose())).toList());
	}

	static BinaryData xml(ArtificialCamt message) {
		return BinaryDataFactory.createBinaryData(message.toBytes(), "text/xml", "camt.xml");
	}

	static BinaryData zip(ArtificialCamt... messages) {
		return BinaryDataFactory.createBinaryData(ArtificialCamt.zip(messages), "application/zip", "camt.zip");
	}

	private static String cut(String text) {
		return text.substring(0, Math.min(20, text.length())).toUpperCase(Locale.ROOT);
	}

	/** Adds the file to the area without booking it. */
	static TLObject document(TLObject area, BinaryData file, TLObject... dossiers) {
		return (TLObject) change(root(), """
			area -> file -> dossiers -> isPdf -> {
			  document = new(`scriniarius:Document`)..set(`scriniarius:Document#area`, $area)..set(`scriniarius:Document#writtenTitle`, $file.label());
			  $document.set(if($isPdf, `scriniarius:Document#file`, `scriniarius:Document#original`), $file);
			  $document.set(`scriniarius:Document#dossiers`, $dossiers);
			  $document;
			}""", area, file, List.of(dossiers), file.getContentType().equals("application/pdf"));
	}

	/** Adds the file and books it. */
	static TLObject add(Person person, TLObject area, BinaryData file, TLObject... dossiers) {
		TLObject document = document(area, file, dossiers);
		book(person, document);
		return document;
	}

	static void book(Person person, TLObject document) {
		change(person, "d -> scriniariusImportBankDocument($d)", document);
	}

	/** The state of what is stored about the document, with the reason. */
	static String state(TLObject document) {
		List<?> state = (List<?>) english(root(), """
			d -> { p = $d.get(`scriniarius:Document#bankDocument`);
			  if($p == null, ["none", null], [$p.get(`scriniarius:BankDocument#state`).get(`tl.model:TLClassifier#name`), $p.get(`scriniarius:BankDocument#reason`)]); }""", document);
		return state.get(1) == null ? (String) state.get(0) : state.get(0) + ": " + state.get(1);
	}

	/** The lines of the account: day, what, amount, balance. */
	static String lines(TLObject account) {
		return ((List<?>) english(root(), """
			a -> scriniariusAccountLines($a).map(l -> [dateFormat("yyyy-MM-dd").format($l["date"]),
			  if($l["computed"] == null, $l["payment"].get(`scriniarius:Payment#payee`), $l["text"]), $l["amount"], $l["balance"]])""", account)).stream()
			.map(row -> String.format(Locale.ROOT, "%s %s %.2f = %.2f", ((List<?>) row).toArray())).collect(Collectors.joining("\n"));
	}

	/** Everything that is booked, to see that something changes nothing: each payment with its postings and their sources. */
	static String books() {
		return ((List<?>) eval(root(), """
			all(`scriniarius:Payment`).map(p -> [$p.get(`scriniarius:Payment#date`), $p.get(`scriniarius:Payment#payee`), $p.get(`scriniarius:Payment#purpose`),
			  $p.get(`scriniarius:Payment#state`).label(), $p.get(`scriniarius:Payment#postings`).map(x -> [$x.get(`scriniarius:Posting#account`).label(), $x.get(`scriniarius:Posting#amount`),
			    $x.get(`scriniarius:Posting#counterparty`), $x.get(`scriniarius:Posting#purpose`), $x.get(`scriniarius:Posting#statedBalance`),
			    $x.get(`scriniarius:Posting#sources`).map(s -> [$s.get(`scriniarius:PostingSource#document`).label(), $s.get(`scriniarius:PostingSource#line`), $s.get(`scriniarius:PostingSource#rowKey`)])])]).toList()"""))
			.stream().map(String::valueOf).sorted().collect(Collectors.joining("\n"));
	}

	/** A statement of a month with one payment, as the bytes of its file. */
	static byte[] someStatement() throws IOException {
		try (InputStream in = statement("01.01.", "31.01.", "100.00", line("03.01.", "Example Housing", "Rent January", "-800.00")).getStream()) {
			return in.readAllBytes();
		}
	}

	/** That {@link #someStatement()}, the only document, has come by some way and a parser has read it, not the language model. */
	static void assertStatementRead() throws InterruptedException {
		awaitRead();
		TLObject document = (TLObject) eval(root(), "all(`scriniarius:Document`).singleElement()");
		TestCase.assertTrue(state(document), state(document).startsWith("noAccount"));
		TestCase.assertEquals("Kontoauszug Januar 2031", document.tValueByName("name"));
		TestCase.assertEquals("The language model is not asked.", 0, ScriptedProvider.requests().size());
	}

	static int count(String type) {
		return ((Number) eval(root(), "all(`scriniarius:" + type + "`).size()")).intValue();
	}

	/** The payment to the payee. */
	static TLObject payment(String payee) {
		return (TLObject) eval(root(), "name -> all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#payee`) == $name).singleElement()", payee);
	}

	static Object english(Person person, String script, Object... arguments) {
		return in(Locale.ENGLISH, person, script, arguments);
	}

	static Object german(Person person, String script, Object... arguments) {
		return in(Locale.GERMAN, person, script, arguments);
	}

	private static Object in(Locale language, Person person, String script, Object... arguments) {
		return TLContextManager.inPersonContext(person, () -> {
			TLContext.getContext().setCurrentLocale(language);
			return evalHere(script, arguments);
		});
	}

	static LocalDate parse(String day) {
		return LocalDate.parse(day(day), DAY);
	}

	static Map<?, ?> map(Object value) {
		return (Map<?, ?>) value;
	}

}
