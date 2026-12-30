/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.Period;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot.Role;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;
import de.haumacher.scriniarius.xml.XmlElement;

/**
 * Reads the messages of a {@link CamtFile}.
 *
 * <p>
 * The format is a standard, therefore this is no script for one bank. What the elements mean is said by ISO 20022, and for
 * the banks in Germany by annex 3 of the agreement on remote data transmission (DFÜ-Abkommen), chapter 7. The versions
 * differ in a few places only, e.g. a party is one level deeper from version 8 on; both places are looked at.
 * </p>
 *
 * <p>
 * The messages of a file are taken together: a bank writes one for each day, or several for one day with many lines. What
 * they state has to fit together, which the balances tell.
 * </p>
 *
 * <ul>
 * <li>Only what is booked is a line. What is announced (<code>PDNG</code>) comes again when it is booked.</li>
 * <li>An entry is one line, also if it is a collection of several transactions: the account has moved once.</li>
 * <li>The payer and the payee are named as they were at first. If money comes back, the account is therefore on the other side
 * than its direction says.</li>
 * </ul>
 */
public final class CamtReader {

	/** Changes when a file is read differently than before. */
	private static final String VERSION = "camt:1";

	private static final String TYPE = "ISO20022:";

	/** All messages can be read. */
	public static final String READABLE = "messages readable";

	/** All messages are about the same account. */
	public static final String ONE_ACCOUNT = "one account";

	/** Each line has an amount with a direction, a state and a day. */
	public static final String LINES = "lines complete";

	/** No line is in two messages, as far as the balances do not tell. */
	public static final String REPEATED = "no line in two messages";

	/** The names scripts use, too. */
	private static final String CURRENCY = "amounts in EUR";

	private static final String IBAN = "IBAN check digits";

	private static final String SUM = "opening balance + bookings = closing balance";

	private static final String EUR = "EUR";

	/** What stands where there is no reference. */
	private static final Set<String> NO_REFERENCE = Set.of("NOTPROVIDED", "NONREF");

	/** What tells a line from the others in every message that has it, whatever the version. */
	private static final List<String> KEY =
		List.of("bookingDate", "valueDate", "counterparty", "counterpartyAccount", "purpose", "endToEndReference", "amount");

	private record Balance(String code, LocalDate day, BigDecimal amount) {
		// Pure data.
	}

	/** A message, or one of the reports in it. */
	private record Part(boolean isStatement, String account, String bank, String accountName, LocalDateTime created, int page,
			LocalDate from, LocalDate to, Balance opening, Balance closing, List<Line> lines) {

		LocalDate day() {
			return Stream.of(lines.stream().map(Line::day).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null), from,
				closing == null ? null : closing.day(), opening == null ? null : opening.day()).filter(Objects::nonNull).findFirst().orElse(null);
		}
	}

	/** An entry that is booked; what cannot be read of it is <code>null</code>. */
	private record Line(LocalDate day, BigDecimal amount, Map<String, Object> attributes) {

		boolean isComplete() {
			return day != null && amount != null;
		}
	}

	private final Set<String> _currencies = new LinkedHashSet<>();

	private int _incomplete;

	private int _pending;

	private CamtReader() {
		// See read().
	}

	/**
	 * What the messages in the file state.
	 *
	 * @param file
	 *        A file that {@link CamtFile#isCamt(BinaryData) is one with such messages}.
	 * @return With a failed check if nothing of it may be booked.
	 */
	static ParseResult read(BinaryData file) throws IOException {
		CamtReader reader = new CamtReader();
		List<Part> parts = CamtFile.read(file, reader::parts);
		return reader.result(parts == null ? List.of() : parts);
	}

	private ParseResult result(List<Part> all) {
		// The same message may be in the file twice.
		List<Part> parts = all.stream().distinct().sorted(Comparator.comparing(Part::day, Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Part::page)).toList();
		if (parts.isEmpty()) {
			return new ParseResult(TYPE + "camt", VERSION, DocumentKind.ACCOUNT_STATEMENT, null, new AccountRef.DocumentAccount(), null, null, null,
				Map.of(), List.of(), List.of(), List.of(new CheckResult(READABLE, false, "A message is damaged, empty, too large or something else.")));
		}
		Part first = parts.get(0);
		Part last = parts.get(parts.size() - 1);
		AccountRef account = ValueParsers.ibanValid(first.account()) ? new AccountRef.Iban(first.account()) : new AccountRef.DocumentAccount();
		boolean isStatement = parts.stream().allMatch(Part::isStatement);

		List<Line> lines = parts.stream().flatMap(part -> part.lines().stream()).filter(Line::isComplete).sorted(Comparator.comparing(Line::day)).toList();
		List<CheckResult> checks = new ArrayList<>();
		check(checks, ONE_ACCOUNT, parts.stream().map(Part::account).distinct().count() == 1);
		check(checks, LINES, _incomplete == 0);
		check(checks, CURRENCY, Set.of(EUR).containsAll(_currencies));
		if (first.account() != null && first.account().matches("[A-Z]{2}\\d{2}.*")) {
			check(checks, IBAN, account instanceof AccountRef.Iban);
		}
		if (first.opening() != null && last.closing() != null) {
			BigDecimal sum = lines.stream().map(Line::amount).reduce(first.opening().amount(), BigDecimal::add);
			check(checks, SUM, sum.compareTo(last.closing().amount()) == 0);
		} else if (parts.size() > 1) {
			check(checks, REPEATED, !hasRepeated(parts));
		}

		LocalDate firstLine = lines.isEmpty() ? null : lines.get(0).day();
		LocalDate lastLine = lines.isEmpty() ? null : lines.get(lines.size() - 1).day();
		LocalDateTime created = parts.stream().map(Part::created).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
		LocalDate end = last.to();
		if (end != null && created != null && created.toLocalDate().isBefore(end)) {
			// Nobody knows yet what is booked later.
			end = created.toLocalDate();
		}
		LocalDate to = latest(end, last.closing() == null ? null : last.closing().day(), lastLine);

		List<ProposedSnapshot> balances = new ArrayList<>();
		LocalDate from = earliest(first.from(), firstLine);
		if (first.opening() != null) {
			// A bank may give the day before the first one, or the first one itself. A balance is that of the end of its day.
			LocalDate day = first.opening().code().equals("OPBD") ? before(first.opening().day()) : first.opening().day();
			day = earliest(day, before(first.from()), before(firstLine), before(last.closing() == null ? null : last.closing().day()));
			balances.add(new ProposedSnapshot(account, day, first.opening().amount(), List.of(), Role.OPENING));
			from = first.from() == null ? day.plusDays(1) : from;
		}
		if (last.closing() != null) {
			balances.add(new ProposedSnapshot(account, latest(last.closing().day(), lastLine), last.closing().amount(), List.of(), Role.CLOSING));
		}
		Period period = to == null ? null : new Period(from, to, first.from() != null);

		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("exportedAt", created);
		fields.put("accountName", first.accountName());
		fields.put("rowCount", BigDecimal.valueOf(lines.size()));
		fields.put("pendingCount", BigDecimal.valueOf(_pending));
		return new ParseResult(TYPE + (isStatement ? "camt.053" : "camt.052"), VERSION,
			isStatement ? DocumentKind.ACCOUNT_STATEMENT : DocumentKind.ACCOUNT_EXPORT, first.bank(), account, null,
			to != null || created == null ? to : created.toLocalDate(), period, Collections.unmodifiableMap(fields), transactions(account, first.account(), lines),
			balances, checks);
	}

	private static void check(List<CheckResult> checks, String name, boolean passed) {
		// The values are in the document, and the reasons are given by the application.
		checks.add(new CheckResult(name, passed, passed ? "yes" : "no"));
	}

	private static List<ProposedTransaction> transactions(AccountRef account, String number, List<Line> lines) {
		List<String> keys = RowKeys.keys(number, lines.stream().map(CamtReader::row).toList(), KEY);
		List<ProposedTransaction> result = new ArrayList<>();
		for (int n = 0; n < lines.size(); n++) {
			Line line = lines.get(n);
			result.add(new ProposedTransaction(line.day(), null, null, List.of(new ProposedPosting(account, line.amount(), line.amount(), null,
				keys.get(n), Integer.valueOf(n + 1), line.attributes()))));
		}
		return result;
	}

	private static Map<String, Object> row(Line line) {
		Map<String, Object> result = new HashMap<>();
		KEY.forEach(column -> result.put(column, line.attributes().get(column)));
		result.put("amount", line.amount().stripTrailingZeros().toPlainString());
		return result;
	}

	private static boolean hasRepeated(List<Part> parts) {
		Set<Map<String, Object>> seen = new HashSet<>();
		for (Part part : parts) {
			Set<Map<String, Object>> rows = part.lines().stream().filter(Line::isComplete).map(CamtReader::row).collect(Collectors.toSet());
			if (!Collections.disjoint(seen, rows)) {
				return true;
			}
			seen.addAll(rows);
		}
		return false;
	}

	// The messages

	private List<Part> parts(XmlElement message) {
		XmlElement body = message.at("BkToCstmrStmt|BkToCstmrAcctRpt");
		String page = body.text("GrpHdr/MsgPgntn/PgNb");
		return body.all("Stmt|Rpt").stream().map(part -> part(part, message.at("BkToCstmrStmt").exists(), page)).toList();
	}

	private Part part(XmlElement part, boolean isStatement, String page) {
		String account = first(compact(part.text("Acct/Id/IBAN")), compact(part.text("Acct/Id/Othr/Id")));
		addCurrency(part.text("Acct/Ccy"));

		List<Line> lines = new ArrayList<>();
		for (XmlElement entry : part.all("Ntry")) {
			Line line = line(entry, account, part.text("Acct/Ownr/Nm"));
			if (line != null) {
				lines.add(line);
			}
		}
		List<LocalDate> days = lines.stream().map(Line::day).filter(Objects::nonNull).toList();
		if (!days.isEmpty() && days.get(0).isAfter(days.get(days.size() - 1))) {
			// The newest first.
			Collections.reverse(lines);
		}

		List<Balance> balances = part.all("Bal").stream().map(CamtReader::balance).filter(Objects::nonNull).toList();
		List<Balance> interim = balances.stream().filter(balance -> balance.code().equals("ITBD")).toList();
		// A statement in several messages goes on with an interim balance.
		Balance opening = first(find(balances, "OPBD"), find(balances, "PRCD"), interim.size() > 1 ? interim.get(0) : null);
		if (opening == null && interim.size() == 1 && find(balances, "CLBD") != null) {
			opening = interim.get(0);
		}
		Balance closing = first(find(balances, "CLBD"), interim.isEmpty() || interim.get(interim.size() - 1) == opening ? null : interim.get(interim.size() - 1));

		LocalDateTime end = time(part.text("FrToDt/ToDtTm"));
		LocalDateTime begin = time(part.text("FrToDt/FrDtTm"));
		boolean isMidnight = end != null && end.toLocalTime().equals(LocalTime.MIDNIGHT) && begin != null && end.isAfter(begin);
		return new Part(isStatement, account, part.text("Acct/Svcr/FinInstnId/Nm"), part.text("Acct/Nm"), time(part.text("CreDtTm")),
			page(first(part.text("StmtPgntn/PgNb"), part.text("RptPgntn/PgNb"), page)), begin == null ? null : begin.toLocalDate(),
			end == null ? null : isMidnight ? end.toLocalDate().minusDays(1) : end.toLocalDate(), opening, closing, lines);
	}

	private static Balance find(List<Balance> balances, String code) {
		return balances.stream().filter(balance -> balance.code().equals(code)).findFirst().orElse(null);
	}

	/** <code>null</code> for one that cannot be read, or that tells no day. */
	private static Balance balance(XmlElement balance) {
		String code = balance.text("Tp/CdOrPrtry/Cd");
		BigDecimal amount = signed(balance);
		LocalDate day = day(balance.at("Dt"));
		return code == null || amount == null || day == null ? null : new Balance(code, day, amount);
	}

	private void addCurrency(String currency) {
		if (currency != null) {
			_currencies.add(currency);
		}
	}

	// The lines

	/** <code>null</code> for an entry that moves nothing. */
	private Line line(XmlElement entry, String account, String owner) {
		String state = first(entry.text("Sts/Cd"), entry.text("Sts"));
		if (state != null && !state.equals("BOOK")) {
			_pending++;
			return null;
		}
		BigDecimal amount = signed(entry);
		LocalDate valueDate = day(entry.at("ValDt"));
		LocalDate bookingDate = day(entry.at("BookgDt"));
		if (state == null || amount == null || valueDate == null && bookingDate == null) {
			_incomplete++;
			return null;
		}
		String currency = entry.at("Amt").attribute("Ccy");
		addCurrency(currency);
		if (amount.signum() == 0) {
			return null;
		}

		List<XmlElement> transactions = entry.all("NtryDtls/TxDtls");
		boolean isCredit = amount.signum() > 0;
		List<Side> others = transactions.stream().map(transaction -> other(transaction, isCredit, account, owner)).toList();
		Map<String, Object> attributes = new HashMap<>();
		attributes.put("bookingDate", bookingDate);
		attributes.put("valueDate", valueDate);
		attributes.put("counterparty", same(others, Side::name));
		attributes.put("counterpartyAccount", same(others, Side::account));
		attributes.put("counterpartyBic", same(others, Side::bic));
		attributes.put("purpose", purpose(transactions, others));
		attributes.put("bookingText", entry.text("AddtlNtryInf"));
		attributes.put("reference", first(reference(entry.text("AcctSvcrRef")), reference(entry.text("NtryRef"))));
		attributes.put("endToEndReference", same(transactions, transaction -> reference(transaction.text("Refs/EndToEndId"))));
		attributes.put("invoiceNumber", same(transactions, transaction -> transaction.text("RmtInf/Strd/RfrdDocInf/Nb")));
		String mandate = same(transactions, transaction -> reference(transaction.text("Refs/MndtId")));
		attributes.put("mandateReference", mandate);
		attributes.put("creditorId", mandate == null ? null : same(transactions, transaction -> first(transaction.text("RltdPties/Cdtr/Pty/Id/PrvtId/Othr/Id"),
			transaction.text("RltdPties/Cdtr/Id/PrvtId/Othr/Id"))));
		if (transactions.size() == 1) {
			addOriginalAmount(attributes, transactions.get(0), amount, currency);
		}
		attributes.values().removeIf(Objects::isNull);
		return new Line(first(bookingDate, valueDate), amount, attributes);
	}

	/** What was paid in another currency. */
	private static void addOriginalAmount(Map<String, Object> attributes, XmlElement transaction, BigDecimal amount, String currency) {
		XmlElement stated = transaction.at("AmtDtls/InstdAmt/Amt");
		BigDecimal original = number(stated.text());
		String originalCurrency = stated.attribute("Ccy");
		if (original == null || original.signum() == 0 || originalCurrency == null || originalCurrency.equals(currency)) {
			return;
		}
		attributes.put("originalAmount", amount.signum() < 0 ? original.negate() : original);
		attributes.put("originalCurrency", originalCurrency);
		BigDecimal rate = number(transaction.text("AmtDtls/InstdAmt|TxAmt|CntrValAmt/CcyXchg/XchgRate"));
		if (rate != null && rate.signum() > 0) {
			// The rate may be the one of either currency; here it is how much of the other one is a unit of that of the account.
			BigDecimal quotient = original.divide(rate, MathContext.DECIMAL64).divide(amount.abs(), MathContext.DECIMAL64);
			if (quotient.subtract(BigDecimal.ONE).abs().compareTo(new BigDecimal("0.1")) < 0) {
				attributes.put("exchangeRate", rate);
			}
		}
	}

	/** Whom the money came from or went to. */
	private record Side(String name, String account, String bic) {

		static Side of(XmlElement transaction, String role) {
			XmlElement parties = transaction.at("RltdPties");
			return new Side(first(name(parties.at(role)), name(parties.at("Ultmt" + role))),
				first(compact(parties.text(role + "Acct/Id/IBAN")), compact(parties.text(role + "Acct/Id/Othr/Id"))),
				transaction.text("RltdAgts/" + role + "Agt/FinInstnId/BICFI|BIC"));
		}

		private static String name(XmlElement party) {
			return first(party.text("Pty/Nm"), party.text("Nm"), party.text("Agt/FinInstnId/Nm"));
		}
	}

	private static Side other(XmlElement transaction, boolean isCredit, String account, String owner) {
		Side debtor = Side.of(transaction, "Dbtr");
		Side creditor = Side.of(transaction, "Cdtr");
		boolean fromDebtor = isCredit;
		if (isOwn(debtor.account(), account) != isOwn(creditor.account(), account)) {
			fromDebtor = isOwn(creditor.account(), account);
		} else if (isOwn(debtor.name(), owner) != isOwn(creditor.name(), owner)) {
			fromDebtor = isOwn(creditor.name(), owner);
		} else if (transaction.at("RtrInf").exists()) {
			fromDebtor = !isCredit;
		}
		return fromDebtor ? debtor : creditor;
	}

	private static boolean isOwn(String stated, String own) {
		return stated != null && stated.equalsIgnoreCase(own);
	}

	private static String purpose(List<XmlElement> transactions, List<Side> others) {
		if (transactions.size() == 1) {
			return purpose(transactions.get(0));
		}
		// The parts of a collection, each with whom it is for.
		List<String> result = new ArrayList<>();
		boolean isSame = same(others, Side::name) != null;
		for (int n = 0; n < transactions.size(); n++) {
			XmlElement transaction = transactions.get(n);
			XmlElement amount = Stream.of(transaction.at("Amt"), transaction.at("AmtDtls/TxAmt/Amt")).filter(XmlElement::exists).findFirst().orElse(null);
			String text = Stream.of(isSame ? null : others.get(n).name(), purpose(transaction),
				amount == null ? null : join(Stream.of(amount.text(), amount.attribute("Ccy")), " ")).filter(Objects::nonNull).collect(Collectors.joining(", "));
			if (!text.isEmpty()) {
				result.add(text);
			}
		}
		return join(result.stream(), "\n");
	}

	private static String purpose(XmlElement transaction) {
		XmlElement remittance = transaction.at("RmtInf");
		Collection<String> texts = new LinkedHashSet<>(remittance.texts("Ustrd"));
		if (texts.isEmpty()) {
			texts.addAll(remittance.texts("Strd/CdtrRefInf/Ref"));
			texts.addAll(remittance.texts("Strd/RfrdDocInf/Nb"));
			texts.addAll(remittance.texts("Strd/AddtlRmtInf"));
		}
		if (texts.isEmpty()) {
			texts.addAll(transaction.texts("AddtlTxInf"));
		}
		// Why money came back.
		texts.addAll(transaction.texts("RtrInf/AddtlInf"));
		return join(texts.stream(), "\n");
	}

	// The values

	/** What all of them have, <code>null</code> if they differ. */
	private static <T> String same(List<T> all, Function<T, String> value) {
		Set<String> values = all.stream().map(value).collect(Collectors.toCollection(LinkedHashSet::new));
		return values.size() == 1 ? values.iterator().next() : null;
	}

	private static String join(Stream<String> texts, String separator) {
		String result = texts.filter(Objects::nonNull).collect(Collectors.joining(separator));
		return result.isEmpty() ? null : result;
	}

	private static String reference(String text) {
		return text == null || NO_REFERENCE.contains(text) ? null : text;
	}

	private static String compact(String number) {
		return number == null ? null : number.replaceAll("\\s", "");
	}

	private static BigDecimal signed(XmlElement element) {
		BigDecimal amount = number(element.text("Amt"));
		return switch (String.valueOf(element.text("CdtDbtInd"))) {
			case "CRDT" -> amount;
			case "DBIT" -> amount == null ? null : amount.negate();
			default -> null;
		};
	}

	private static BigDecimal number(String text) {
		// As the schema has it: no exponent, which could be of any size.
		return text != null && text.matches("[+-]?\\d{1,18}(\\.\\d{0,17})?") ? new BigDecimal(text) : null;
	}

	private static int page(String text) {
		return text != null && text.matches("\\d{1,9}") ? Integer.parseInt(text) : 0;
	}

	/** The day of an element with a date or a time. */
	private static LocalDate day(XmlElement element) {
		String text = first(element.text("Dt"), element.text("DtTm"), element.text());
		try {
			return text == null || text.length() < 10 ? null : LocalDate.parse(text.substring(0, 10));
		} catch (DateTimeException ex) {
			return null;
		}
	}

	/** A time as the bank has written it: its day is the one of the bank, not that of the server. */
	private static LocalDateTime time(String text) {
		if (text == null) {
			return null;
		}
		try {
			return OffsetDateTime.parse(text).toLocalDateTime();
		} catch (DateTimeException ex) {
			// It may have no time zone.
		}
		try {
			return LocalDateTime.parse(text);
		} catch (DateTimeException ex) {
			return null;
		}
	}

	private static LocalDate before(LocalDate day) {
		return day == null ? null : day.minusDays(1);
	}

	private static LocalDate earliest(LocalDate... days) {
		return Stream.of(days).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
	}

	private static LocalDate latest(LocalDate... days) {
		return Stream.of(days).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
	}

	@SafeVarargs
	private static <T> T first(T... values) {
		return Stream.of(values).filter(Objects::nonNull).findFirst().orElse(null);
	}

}
