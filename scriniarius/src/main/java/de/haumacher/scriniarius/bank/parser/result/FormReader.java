/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.DocumentChecks;
import de.haumacher.scriniarius.bank.parser.FormReading;
import de.haumacher.scriniarius.bank.parser.FormReading.Entry;
import de.haumacher.scriniarius.bank.parser.RowKeys;
import de.haumacher.scriniarius.bank.parser.result.AccountRef.Category;
import de.haumacher.scriniarius.bank.parser.result.AccountRef.Depot;
import de.haumacher.scriniarius.bank.parser.result.AccountRef.DepotPosition;
import de.haumacher.scriniarius.bank.parser.result.AccountRef.DocumentAccount;
import de.haumacher.scriniarius.bank.parser.result.AccountRef.Iban;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting.Security;

/**
 * Makes the {@link ParseResult} of the form a written parser has filled in.
 *
 * <p>
 * Such a script gives what is printed for each entry, and somebody else says what kind of document it is. What this means
 * for the books is decided here: the signs, both sides of a booking, the order of the lines and what tells one from another. So nobody
 * who writes a script has to know that.
 * </p>
 *
 * <p>
 * A document always gives a result, also if some entries could not be read, so that somebody can complete it. For such an entry a check
 * named {@link #UNREAD} and the entry has failed, and one named {@link #MISSING} and the entry if the document has to state it and
 * there is nothing. What can be compared without these entries is compared nevertheless.
 * </p>
 */
public final class FormReader {

	/** The forms, each with its entries as <code>FORMS.md</code> explains them. */
	public enum Form {

		/** A trade, an income, a tax or a movement of units. */
		SETTLEMENT("bank", "portfolio", "isin", "wkn", "security", "day", QUANTITY, PRICE, PRICE_CURRENCY, GROSS, ORIGINAL_AMOUNT, ORIGINAL_CURRENCY,
			EXCHANGE_RATE, CHARGES, NET, "paymentDay", "iban", "label", REFERENCE, "executionTime", REINVESTED, "reinvestedPrice", MOVEMENT, "split", ABOUT, PARTS),

		/** The lines of an account. */
		STATEMENT("bank", "iban", "accountName", "from", TO, "openingDay", OPENING, CLOSING, "exportedAt", LINES),

		/** What a portfolio holds. */
		HOLDINGS("bank", "portfolio", "day", POSITIONS, TOTAL);

		private final List<String> _entries;

		Form(String... entries) {
			_entries = List.of(entries);
		}

		/** The names of the entries. */
		public List<String> entries() {
			return _entries;
		}

		/** The form of a document of the given kind, <code>null</code> if there is nothing to be booked from it. */
		public static Form of(DocumentKind kind) {
			return switch (kind) {
				case ACCOUNT_STATEMENT, ACCOUNT_EXPORT -> STATEMENT;
				case DEPOT_STATEMENT, DEPOT_VALUATION, HOLDING -> HOLDINGS;
				case PURCHASE, SALE, DIVIDEND, DISTRIBUTION, INTEREST, ADVANCE_TAX, HOLDING_CHANGE -> SETTLEMENT;
				case COST_REPORT, ORDER_CONFIRMATION, ORDER_CANCELLATION -> null;
			};
		}

	}

	/** What the name of the check begins with that fails if a mandatory entry is missing. */
	public static final String MISSING = "form: ";

	/** What the name of the check begins with that fails if there is something for an entry that is not what it should be. */
	public static final String UNREAD = "entry: ";

	/** What the entry of a security is called where either of its numbers is enough. */
	public static final String SECURITY = "isin or wkn";

	public static final String DAY = "day";

	public static final String QUANTITY = "quantity";

	public static final String GROSS = "gross";

	public static final String CHARGES = "charges";

	public static final String NET = "net";

	public static final String MOVEMENT = "movement";

	/** How many units the net amount of an income has bought. */
	public static final String REINVESTED = "reinvested";

	/** The security a document names besides those that are moved. */
	public static final String ABOUT = "about";

	/** The parts of a document that has several settlements. */
	public static final String PARTS = "parts";

	public static final String TO = "to";

	public static final String OPENING = "openingBalance";

	public static final String CLOSING = "closingBalance";

	public static final String LINES = "lines";

	public static final String POSITIONS = "positions";

	public static final String TOTAL = "total";

	private static final String PRICE = "price";

	private static final String PRICE_CURRENCY = "priceCurrency";

	public static final String ORIGINAL_AMOUNT = "originalAmount";

	public static final String ORIGINAL_CURRENCY = "originalCurrency";

	public static final String EXCHANGE_RATE = "exchangeRate";

	private static final String REFERENCE = "reference";

	private static final String REINVESTMENT = "Reinvestment";

	private static final String EUR = "EUR";

	/** What is said about an amount with a sign that is not the one of the kind. */
	public static final String WITH_MINUS = "printed with a minus";

	private static final String TAKEN_BACK = WITH_MINUS + ": this takes something back, which is not booked, or it is another number";

	private static final BigDecimal CENT = new BigDecimal("0.01");

	private static final BigDecimal HALF = new BigDecimal("0.5");

	/** The check of a gross amount in EUR that is not printed. */
	public static final String CONVERSION = "original amount / exchange rate = gross amount";

	private static final Map<DocumentKind, List<String>> MANDATORY = new EnumMap<>(Map.ofEntries(
		Map.entry(DocumentKind.ACCOUNT_STATEMENT, List.of(TO, OPENING, CLOSING, LINES)),
		Map.entry(DocumentKind.ACCOUNT_EXPORT, List.of(LINES)),
		Map.entry(DocumentKind.PURCHASE, List.of(SECURITY, DAY, QUANTITY, GROSS, NET)),
		Map.entry(DocumentKind.SALE, List.of(SECURITY, DAY, QUANTITY, GROSS, NET)),
		Map.entry(DocumentKind.DIVIDEND, List.of(SECURITY, DAY, GROSS, NET)),
		Map.entry(DocumentKind.DISTRIBUTION, List.of(SECURITY, DAY, GROSS, NET)),
		Map.entry(DocumentKind.INTEREST, List.of(SECURITY, DAY, GROSS, NET)),
		Map.entry(DocumentKind.ADVANCE_TAX, List.of(SECURITY, DAY, CHARGES, NET)),
		Map.entry(DocumentKind.HOLDING_CHANGE, List.of(SECURITY, DAY, QUANTITY, MOVEMENT)),
		Map.entry(DocumentKind.DEPOT_STATEMENT, List.of(DAY, POSITIONS, TOTAL)),
		Map.entry(DocumentKind.DEPOT_VALUATION, List.of(DAY, POSITIONS, TOTAL)),
		Map.entry(DocumentKind.HOLDING, List.of(DAY, POSITIONS))));

	/** The entries of a line besides its day and its amount, with what a posting calls them. */
	private static final Map<String, String> OF_LINE = Map.ofEntries(Map.entry("valueDay", "valueDate"), Map.entry("counterparty", "counterparty"),
		Map.entry("counterpartyAccount", "counterpartyAccount"), Map.entry("counterpartyBic", "counterpartyBic"), Map.entry("purpose", "purpose"),
		Map.entry("bookingText", "bookingText"), Map.entry("balance", "statedBalance"), Map.entry(REFERENCE, REFERENCE),
		Map.entry("endToEndReference", "endToEndReference"), Map.entry("mandateReference", "mandateReference"), Map.entry("creditorId", "creditorId"));

	/** What tells a line from the others of the account. A bank may print the other entries in one document and not in the next. */
	private static final List<String> IDENTITY = List.of(DAY, "amount", "counterparty", "purpose");

	/** The entries of a position. */
	private static final List<String> OF_POSITION = List.of("isin", "wkn", "name", QUANTITY, PRICE, "value", "cost");

	/** The entries that have rows with entries of their own. */
	public static final Set<String> LISTS = Set.of(LINES, POSITIONS);

	/** What a charge may be. */
	public static final Set<String> CHARGE_KINDS = Set.of("fee", "tax", "income");

	private final String _documentType;

	private final String _parserVersion;

	private final DocumentKind _kind;

	private final FormReading _form;

	private final Map<String, String> _errors;

	/** What the document states, as the script has read it. */
	private final Map<String, Object> _fields = new LinkedHashMap<>();

	private final List<CheckResult> _checks = new ArrayList<>();

	/** The entries of the settlement that is being read that are not the same for all. */
	private Map<String, Entry> _part = Map.of();

	/** The entries this settlement has to state and that are missing. */
	private final Set<String> _missing = new HashSet<>();

	private FormReader(String documentType, String parserVersion, FormReading form) {
		_documentType = documentType;
		_parserVersion = parserVersion;
		_kind = form.kind();
		_form = form;
		_errors = form.errors();
	}

	/** The entries a document of the kind has to state for being booked. */
	public static List<String> mandatoryEntries(DocumentKind kind) {
		return MANDATORY.getOrDefault(kind, List.of());
	}

	/** The names of the entries of a row of a list, with the most important ones first. */
	public static List<String> entriesOf(String list) {
		return list.equals(POSITIONS) ? OF_POSITION : list.equals(LINES) ? Stream.concat(Stream.of(DAY, "amount"), new TreeSet<>(OF_LINE.keySet()).stream()).toList()
			: List.of();
	}

	/** What a posting calls the entries of a line, by their names. Its day and its amount are not among them. */
	public static Map<String, String> attributesOfLine() {
		return OF_LINE;
	}

	/** The entries each row of a list must have. */
	public static List<String> mandatoryOf(String list) {
		return list.equals(POSITIONS) ? List.of(QUANTITY) : List.of(DAY, "amount");
	}

	/** The names of all entries of all forms, also of those in lists. */
	public static Set<String> names() {
		return Stream.of(Stream.of(Form.values()).flatMap(form -> form.entries().stream()), OF_LINE.keySet().stream(), OF_POSITION.stream(), CHARGE_KINDS.stream(),
			Stream.of("amount", "kind", "received", "in", "out")).flatMap(names -> names).collect(Collectors.toUnmodifiableSet());
	}

	/**
	 * Makes the result of what a script has read.
	 */
	public static ParseResult read(String documentType, String parserVersion, FormReading form) {
		return new FormReader(documentType, parserVersion, form).read();
	}

	private ParseResult read() {
		Form form = Form.of(_kind);
		_form.entries().forEach((name, entry) -> _fields.put(name, entry.value()));
		LISTS.forEach(list -> {
			if (_form.rows(list) != null) {
				_fields.put(list, _form.rows(list));
			}
		});
		_errors.forEach(this::unread);
		if (text("bank") == null) {
			missing("bank");
		}
		if (form == Form.SETTLEMENT) {
			return settlements();
		}
		mandatory();
		return form == Form.STATEMENT ? statement() : holdings();
	}

	private void mandatory() {
		for (String entry : mandatoryEntries(_kind)) {
			boolean isMissing = switch (entry) {
				case SECURITY -> text("isin") == null && text("wkn") == null && !isWrong("isin") && !isWrong("wkn");
				// No tax was due.
				case CHARGES -> value(CHARGES) == null && !isZero(amount(NET));
				case LINES -> _form.rows(LINES) == null && (_kind != DocumentKind.ACCOUNT_STATEMENT || !_form.entries().containsKey(LINES) || !isSame(amount(OPENING), amount(CLOSING)));
				case POSITIONS -> _form.rows(POSITIONS) == null;
				default -> value(entry) == null;
			};
			if (isMissing && !isWrong(entry)) {
				missing(entry);
			}
		}
	}

	private void missing(String entry) {
		_missing.add(entry);
		_checks.add(new CheckResult(MISSING + entry, false, "The entry '" + entry + "' is missing: a document of the kind " + _kind.scriptName()
			+ " has to state it." + (entry.equals(TO) ? " If no period is printed, it is the day beside the new balance." : "")));
	}

	private void unread(String entry, String problem) {
		_missing.add(entry);
		_checks.add(new CheckResult(UNREAD + entry, false, problem));
	}

	/** Whether none of the entries is missing or could not be read. */
	private boolean isRead(String... entries) {
		List<String> names = List.of(entries);
		return _checks.stream().filter(check -> !check.passed()).map(CheckResult::name)
			.noneMatch(check -> names.stream().anyMatch(name -> check.equals(MISSING + name) || check.startsWith(UNREAD + name)));
	}

	// Settlements

	/** The settlement of the document, or of each of its parts. */
	private ParseResult settlements() {
		List<Map<String, Entry>> parts = _form.lists().getOrDefault(PARTS, List.of(Map.of()));
		List<Map<String, Object>> fields = new ArrayList<>();
		List<ProposedTransaction> transactions = new ArrayList<>();
		Map<String, Object> ofDocument = Map.copyOf(withoutNull(_fields));
		String subject = null;
		LocalDate day = null;
		for (Map<String, Entry> part : parts) {
			_part = part;
			_missing.clear();
			part.forEach((name, entry) -> _fields.put(name, entry.value()));
			mandatory();
			ProposedTransaction transaction = settlement();
			if (transaction != null) {
				transactions.add(transaction);
				fields.add(new LinkedHashMap<>(_fields));
			}
			String security = Stream.of(text("security"), text("isin"), text("wkn")).filter(Objects::nonNull).findFirst().orElse(null);
			subject = parts.size() == 1 || security == null || security.equals(subject) ? security : subject == null ? security : subject + ", " + security;
			day = day == null || day(DAY) != null && day(DAY).isAfter(day) ? day(DAY) : day;
			if (parts.size() > 1) {
				_fields.clear();
				_fields.putAll(ofDocument);
			}
		}
		if (parts.size() > 1) {
			_fields.put(PARTS, fields);
		}
		String depot = Stream.concat(Stream.of(_form.value("portfolio")), parts.stream().map(part -> part.get("portfolio")).filter(Objects::nonNull).map(Entry::value))
			.filter(Objects::nonNull).map(String.class::cast).findFirst().orElse(null);
		return result(depot(depot), subject, day, null, transactions, List.of());
	}

	private static Map<String, Object> withoutNull(Map<String, Object> fields) {
		return fields.entrySet().stream().filter(field -> field.getValue() != null).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	/** Whether none of the entries of the settlement is missing or could not be read. */
	private boolean isComplete(String... entries) {
		return Stream.of(entries).noneMatch(name -> _missing.contains(name) || isWrong(name));
	}

	/** What is booked, <code>null</code> if it is nothing. */
	private ProposedTransaction settlement() {
		String depot = text("portfolio");
		String name = text("security");
		Security security = new Security(text("isin"), text("wkn"), name);
		LocalDate day = day(DAY);
		BigDecimal net = amount(NET);
		List<ProposedPosting> charges = charges(security);
		BigDecimal gross = gross(net, sum(charges));
		balance(charges, gross, net);
		quantity(gross);
		signs(net, sum(charges));

		BigDecimal reinvested = isIncome() ? amount(REINVESTED) : null;
		boolean isReinvested = reinvested != null && reinvested.signum() != 0;
		List<ProposedPosting> postings = new ArrayList<>();
		String transaction = switch (_kind) {
			case PURCHASE -> "Buy";
			case SALE -> "Sell";
			case HOLDING_CHANGE -> isTrue("split") ? "Split" : "Transfer";
			case ADVANCE_TAX -> "Tax";
			case INTEREST -> isReinvested ? REINVESTMENT : "Interest";
			case DIVIDEND -> isReinvested ? REINVESTMENT : "Dividend";
			default -> isReinvested ? REINVESTMENT : "Distribution";
		};
		String label = text("label");
		if (isOfUnits()) {
			boolean isOut = _kind == DocumentKind.SALE || "out".equals(movement());
			BigDecimal value = _kind == DocumentKind.HOLDING_CHANGE ? BigDecimal.ZERO : signed(gross, isOut);
			postings.add(new ProposedPosting(new DepotPosition(depot, security.isin(), security.wkn(), name), signed(amount(QUANTITY), isOut), value, null, null, null,
				ofUnits(label)));
		} else if (_kind != DocumentKind.ADVANCE_TAX) {
			BigDecimal value = signed(gross, true);
			String category = _kind.scriptName().toLowerCase(Locale.ROOT);
			postings.add(new ProposedPosting(new Category(category, label, "Income"), value, value, null, null, null, ofForeign(), security));
		}
		postings.addAll(charges);

		boolean isMoved = _kind != DocumentKind.HOLDING_CHANGE;
		boolean isPaid = _kind == DocumentKind.PURCHASE || _kind == DocumentKind.ADVANCE_TAX;
		if (!isComplete(GROSS, CHARGES, NET, QUANTITY, REINVESTED, "reinvestedPrice")) {
			net = signed(net, isPaid);
		} else if (isMoved) {
			BigDecimal expected = sum(postings).negate();
			// Whether the money comes or goes follows from what it is for. The amount itself is compared.
			net = signed(net, expected.signum() < 0 || expected.signum() == 0 && isPaid);
			if (amount(GROSS) == null && _kind != DocumentKind.ADVANCE_TAX) {
				// The gross amount was calculated from the others, so that they add up.
				_checks.add(conversion(gross, charges.size()));
			} else {
				CheckResult sum = near(isOfUnits() ? "gross value + adjustments = end amount" : "gross amount - deductions = end amount", "gross and charges give", expected, "net",
					net);
				_checks.add(sum.passed() ? sum : new CheckResult(sum.name(), false, sum.message() + advice(expected, net, sum(charges), charges.size())));
			}
		}
		if (isReinvested) {
			// The money goes into further units, and none reaches an account.
			Map<String, Object> attributes = new LinkedHashMap<>();
			attributes.put(PRICE, amount("reinvestedPrice"));
			attributes.put("bookingText", label);
			attributes.put(REFERENCE, text(REFERENCE));
			// The price that is stated is what a unit has brought.
			_fields.remove(PRICE_CURRENCY);
			postings.add(0, new ProposedPosting(new DepotPosition(depot, security.isin(), security.wkn(), name), reinvested.abs(), net == null ? null : net.abs(), null, null, null,
				attributes));
		} else if (isMoved && net != null) {
			LocalDate paid = day("paymentDay");
			String iban = text("iban");
			postings.add(new ProposedPosting(iban == null ? new DocumentAccount() : new Iban(iban), net, net, null, null, null,
				paid == null ? Map.of() : Map.of("valueDate", paid)));
		}
		// Of an advance tax that is covered by an allowance, nothing is booked.
		boolean isNothing = _kind == DocumentKind.ADVANCE_TAX && charges.isEmpty() && isZero(net);
		String description = Stream.of(label, name).filter(Objects::nonNull).collect(Collectors.joining(" "));
		return isNothing || postings.isEmpty() ? null
			: new ProposedTransaction(day, transaction, description.isEmpty() ? null : description, List.copyOf(postings), !isMoved);
	}

	/**
	 * Compares the printed signs with the kind, since the amounts are booked with those that follow from it: a minus says that something is
	 * taken back. One bank prints what a purchase costs with a minus, another one without.
	 */
	private void signs(BigDecimal net, BigDecimal charges) {
		boolean isPurchase = _kind == DocumentKind.PURCHASE;
		for (String entry : List.of(GROSS, ORIGINAL_AMOUNT)) {
			if (isNegative(entry) && (!isPurchase || net != null && net.signum() > 0)) {
				unread(entry, isPurchase ? WITH_MINUS + ", but net is not: this is a cancellation, or one of them is another amount" : TAKEN_BACK);
			}
		}
		BigDecimal gross = amount(GROSS);
		// What is kept back may be more than the income.
		boolean isOwed = gross != null && gross.abs().compareTo(charges) < 0;
		if ((isIncome() || _kind == DocumentKind.SALE) && isNegative(NET) && !isOwed) {
			unread(NET, TAKEN_BACK);
		}
		if (isNegative(QUANTITY) && (isPurchase || isIncome() || _kind == DocumentKind.HOLDING_CHANGE && "in".equals(movement()))) {
			unread(QUANTITY, isPurchase ? "the units of a purchase are " + WITH_MINUS + ": this is a cancellation, or not the number of units"
				: isIncome() ? TAKEN_BACK : WITH_MINUS + ", but the units come in");
		}
		for (String entry : List.of(PRICE, REINVESTED, "reinvestedPrice")) {
			if (isNegative(entry)) {
				unread(entry, TAKEN_BACK);
			}
		}
	}

	private boolean isNegative(String entry) {
		return amount(entry) != null && amount(entry).signum() < 0;
	}

	private boolean isIncome() {
		return _kind == DocumentKind.DIVIDEND || _kind == DocumentKind.DISTRIBUTION || _kind == DocumentKind.INTEREST;
	}

	private boolean isOfUnits() {
		return _kind == DocumentKind.PURCHASE || _kind == DocumentKind.SALE || _kind == DocumentKind.HOLDING_CHANGE;
	}

	private String movement() {
		return text(MOVEMENT);
	}

	/** Gives the number of units and their price the names a parser has for what is not booked. */
	private void quantity(BigDecimal gross) {
		// Interest is a share of a year of what the percentage says.
		BigDecimal price = _kind == DocumentKind.INTEREST ? null : amount(PRICE);
		String currency = text(PRICE_CURRENCY);
		if (price != null && currency == null) {
			currency = currency(amount(QUANTITY), price, gross);
		}
		if (price != null && currency == null) {
			if (!isWrong(PRICE_CURRENCY)) {
				unread(PRICE_CURRENCY, "missing: no currency is printed beside the price. Add the line priceCurrency: \"EUR\" to the script, or priceCurrency: \"%\" for a price in percent of the nominal value");
			}
			return;
		}
		if (price != null) {
			_fields.put(PRICE, price);
			_fields.put(PRICE_CURRENCY, currency = currency(currency));
		}
		if (!isOfUnits() && amount(QUANTITY) != null) {
			_fields.put(QUANTITY, amount(QUANTITY));
			_fields.put("quantityUnit", "Stück");
			_fields.put("incomePerUnit", price);
			_fields.put("incomePerUnitCurrency", currency);
		}
	}

	/** The currency of a price that gives the gross amount in EUR, <code>null</code> if it does not. */
	private static String currency(BigDecimal quantity, BigDecimal price, BigDecimal gross) {
		if (quantity == null || gross == null || quantity.signum() == 0 || gross.signum() == 0) {
			return null;
		}
		return DocumentChecks.isProduct(quantity, price, gross) ? EUR : DocumentChecks.isProduct(quantity.movePointLeft(2), price, gross) ? "%" : null;
	}

	private Map<String, Object> ofUnits(String label) {
		Map<String, Object> attributes = new LinkedHashMap<>(ofForeign());
		attributes.put("bookingText", label);
		attributes.put("executionTime", value("executionTime"));
		if (_kind != DocumentKind.HOLDING_CHANGE && EUR.equals(_fields.get(PRICE_CURRENCY))) {
			attributes.put(PRICE, amount(PRICE));
		}
		return attributes;
	}

	private Map<String, Object> ofForeign() {
		Map<String, Object> attributes = new LinkedHashMap<>();
		attributes.put(REFERENCE, text(REFERENCE));
		if (isForeign()) {
			attributes.put(ORIGINAL_AMOUNT, amount(ORIGINAL_AMOUNT));
			attributes.put(ORIGINAL_CURRENCY, currency(text(ORIGINAL_CURRENCY)));
			attributes.put(EXCHANGE_RATE, amount(EXCHANGE_RATE));
		}
		return attributes;
	}

	private boolean isForeign() {
		return amount(ORIGINAL_AMOUNT) != null && text(ORIGINAL_CURRENCY) != null && !EUR.equals(currency(text(ORIGINAL_CURRENCY)));
	}

	/**
	 * What the author of the script may have mixed up if the amounts do not add up: a charge that is received or not, or the gross amount
	 * with another one. Empty if none of it would make them right.
	 */
	private String advice(BigDecimal expected, BigDecimal net, BigDecimal charged, int count) {
		if (value(CHARGES) instanceof List<?> charges) {
			for (Object entry : charges) {
				Map<?, ?> charge = (Map<?, ?>) entry;
				boolean isReceived = Boolean.TRUE.equals(charge.get("received"));
				BigDecimal other = expected.add(signed((BigDecimal) charge.get("amount"), isReceived).multiply(new BigDecimal(2)));
				if (((BigDecimal) charge.get("amount")).signum() != 0 && other.abs().compareTo(net.abs()) == 0) {
					return ". It would be right if '" + charge.get("label") + "' were \"" + charge.get("kind") + (isReceived ? "\", not received" : " received\"")
						+ ". A minus printed beside a charge does not count";
				}
			}
		}
		if (isForeign() && !isZero(amount(EXCHANGE_RATE)) && amount(EXCHANGE_RATE) != null && conversion(calculated(net, charged), count).passed()) {
			return ". It would be right with another gross amount. If it is printed in another currency only, give that one as gross: a taxable amount is something else";
		}
		return "";
	}

	/** Whether the original amount and its exchange rate give the gross amount, as exactly as they are printed. */
	private CheckResult conversion(BigDecimal gross, int charges) {
		BigDecimal original = amount(ORIGINAL_AMOUNT).abs();
		BigDecimal rate = amount(EXCHANGE_RATE).abs();
		BigDecimal converted = original.divide(rate, 6, RoundingMode.HALF_UP);
		// Half of the last digit of the rate and of the original amount, and half a cent for the net amount and for each charge.
		BigDecimal tolerance = inexact(original, rate).add(inexactCharges()).add(HALF.movePointLeft(2).multiply(BigDecimal.valueOf(1 + charges)));
		BigDecimal rest = converted.subtract(gross.abs()).abs();
		boolean isRight = rest.compareTo(tolerance) <= 0;
		return new CheckResult(CONVERSION, isRight, original.toPlainString() + " / " + rate.toPlainString() + " = " + converted.setScale(2, RoundingMode.HALF_UP).toPlainString()
			+ (amount(GROSS) == null ? ", net and charges give " : ", gross is ") + gross.abs().toPlainString() + (isRight ? "" : ". A charge of " + rest.setScale(2, RoundingMode.HALF_UP).toPlainString()
				+ " may be missing, maybe one in the other currency; both amounts have to be those before all charges"));
	}

	/** How far the converted amount may be from the right one, since the amount and the rate are rounded themselves. */
	private static BigDecimal inexact(BigDecimal original, BigDecimal rate) {
		return original.divide(rate, 6, RoundingMode.HALF_UP).multiply(HALF.movePointLeft(rate.scale())).add(HALF.movePointLeft(original.scale())).divide(rate, 6, RoundingMode.HALF_UP);
	}

	/** The same for all charges that are printed in another currency only. */
	private BigDecimal inexactCharges() {
		return converted().stream().map(charge -> inexact(((BigDecimal) charge.get(ORIGINAL_AMOUNT)).abs(), amount(EXCHANGE_RATE).abs())).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private List<Map<?, ?>> converted() {
		return value(CHARGES) instanceof List<?> charges ? charges.stream().<Map<?, ?>> map(Map.class::cast).filter(charge -> charge.get(ORIGINAL_AMOUNT) != null).toList() : List.of();
	}

	/**
	 * Gives the last converted charge the cents that rounding leaves between a gross and a net amount that are printed in EUR. More than
	 * that is an error a check finds.
	 */
	private void balance(List<ProposedPosting> charges, BigDecimal gross, BigDecimal net) {
		List<Map<?, ?>> converted = converted();
		if (converted.isEmpty() || amount(GROSS) == null || net == null) {
			return;
		}
		BigDecimal rest = calculated(net, sum(charges)).subtract(gross.abs()).multiply(BigDecimal.valueOf(_kind == DocumentKind.PURCHASE ? 1 : -1));
		BigDecimal tolerance = inexactCharges().add(HALF.movePointLeft(2).multiply(BigDecimal.valueOf(converted.size()))).max(CENT);
		if (rest.signum() == 0 || rest.abs().compareTo(tolerance) > 0) {
			return;
		}
		Object label = converted.get(converted.size() - 1).get("label");
		for (int n = charges.size() - 1; n >= 0; n--) {
			ProposedPosting charge = charges.get(n);
			if (charge.account() instanceof Category category && Objects.equals(category.label(), label)) {
				BigDecimal value = charge.value().add(rest);
				charges.set(n, new ProposedPosting(category, value, value, null, null, null, Map.of(), charge.instrument()));
				return;
			}
		}
	}

	/** The gross amount the net amount and the charges leave. */
	private BigDecimal calculated(BigDecimal net, BigDecimal charges) {
		return _kind == DocumentKind.PURCHASE ? net.abs().subtract(charges) : net.abs().add(charges);
	}

	/**
	 * The gross amount in EUR. Of one that is printed in another currency only, the exchange rate gives it: to the cent, it is what the
	 * other amounts leave.
	 */
	private BigDecimal gross(BigDecimal net, BigDecimal charges) {
		BigDecimal gross = amount(GROSS);
		BigDecimal rate = amount(EXCHANGE_RATE);
		if (gross != null || isWrong(GROSS) || !isForeign() || rate == null || rate.signum() == 0) {
			return gross;
		}
		if (_missing.remove(GROSS)) {
			// Of this settlement, not of one before.
			_checks.remove(_checks.lastIndexOf(_checks.stream().filter(check -> check.name().equals(MISSING + GROSS)).findFirst().orElseThrow()));
		}
		return net == null ? amount(ORIGINAL_AMOUNT).divide(rate, 2, RoundingMode.HALF_UP) : calculated(net, charges);
	}

	private List<ProposedPosting> charges(Security security) {
		List<ProposedPosting> result = new ArrayList<>();
		if (value(CHARGES) instanceof List<?> charges) {
			for (Object entry : charges) {
				Map<?, ?> charge = (Map<?, ?>) entry;
				BigDecimal amount = (BigDecimal) charge.get("amount");
				if (amount.signum() != 0) {
					BigDecimal value = signed(amount, Boolean.TRUE.equals(charge.get("received")));
					result.add(new ProposedPosting(new Category((String) charge.get("kind"), (String) charge.get("label")), value, value, null, null, null, Map.of(), security));
				}
			}
		}
		return result;
	}

	private static BigDecimal sum(List<ProposedPosting> postings) {
		return postings.stream().map(ProposedPosting::value).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	// Statements

	private ParseResult statement() {
		String iban = text("iban");
		AccountRef account = iban == null ? new DocumentAccount() : new Iban(iban);
		List<Map<String, Object>> rows = _form.rows(LINES) == null ? List.of() : _form.rows(LINES);
		// A line without a day or an amount cannot be booked, and a check has failed for it.
		List<Map<String, Object>> lines = rows.stream().filter(row -> row.get(DAY) != null && row.get("amount") != null).map(FormReader::line)
			.collect(Collectors.toCollection(ArrayList::new));
		if (isNewestFirst(lines)) {
			Collections.reverse(lines);
		}
		List<String> keys = RowKeys.keys(iban, lines, IDENTITY);
		List<ProposedTransaction> transactions = new ArrayList<>();
		for (int n = 0; n < lines.size(); n++) {
			transactions.add(transaction(account, lines.get(n), keys.get(n), n + 1));
		}

		List<LocalDate> days = lines.stream().map(line -> (LocalDate) line.get(DAY)).sorted().toList();
		LocalDate last = days.isEmpty() ? null : days.get(days.size() - 1);
		LocalDate openingDay = day("openingDay");
		// One balance that is the first and the last one says that nothing was booked, but not since when.
		boolean isOneBalance = rows.isEmpty() && isRead(LINES) && openingDay != null && openingDay.equals(day(TO)) && isSame(amount(OPENING), amount(CLOSING));
		LocalDate from = day("from") != null ? day("from") : openingDay == null || isOneBalance ? null : openingDay.plusDays(1);
		LocalDate to = day(TO) != null ? day(TO) : _kind == DocumentKind.ACCOUNT_EXPORT && from != null ? last : null;
		if (from != null && to != null && from.isAfter(to)) {
			String entry = day("from") != null ? "from" : "openingDay";
			unread(entry, "the period ends on " + to + " before it begins on " + from + ". If the document has it so, leave out '" + entry + "'");
		} else if (from != null && to != null) {
			List<LocalDate> outside = days.stream().filter(day -> day.isBefore(from) || day.isAfter(to)).toList();
			_checks.add(new CheckResult("bookings within the period", outside.isEmpty(),
				outside.isEmpty() ? from + " to " + to : "The line of " + outside.get(0) + " is not within " + from + " to " + to + "."));
		}
		LocalDateTime exportedAt = value("exportedAt") instanceof LocalDateTime time ? time : null;

		List<ProposedSnapshot> balances = new ArrayList<>();
		BigDecimal opening = amount(OPENING);
		BigDecimal closing = amount(CLOSING);
		LocalDate end = to != null ? to : last;
		if (opening != null && end != null) {
			// The balance before all lines, whichever day the bank prints beside it.
			LocalDate first = Stream.of(from, days.isEmpty() ? null : days.get(0), end).filter(Objects::nonNull).min(LocalDate::compareTo).orElse(end);
			balances.add(new ProposedSnapshot(account, first.minusDays(1), opening, List.of(), ProposedSnapshot.Role.OPENING));
		}
		if (closing != null && end != null) {
			balances.add(new ProposedSnapshot(account, end, closing, List.of(), ProposedSnapshot.Role.CLOSING));
		}
		if (balances.size() == 2 && isRead(LINES)) {
			BigDecimal sum = lines.stream().map(line -> (BigDecimal) line.get("amount")).reduce(opening, BigDecimal::add);
			_checks.add(near("opening balance + bookings = closing balance", "opening balance + lines", sum, "closing balance", closing));
		}
		return result(account, null, exportedAt != null && to == null ? exportedAt.toLocalDate() : end, end == null ? null : new Period(from, end, from != null),
			transactions, balances);
	}

	private static Map<String, Object> line(Map<String, Object> row) {
		Map<String, Object> line = new LinkedHashMap<>();
		line.put(DAY, row.get(DAY));
		line.put("amount", ((BigDecimal) row.get("amount")).stripTrailingZeros());
		OF_LINE.keySet().forEach(name -> line.put(name, row.get(name)));
		return line;
	}

	private static ProposedTransaction transaction(AccountRef account, Map<String, Object> line, String key, int number) {
		LocalDate day = (LocalDate) line.get(DAY);
		BigDecimal amount = (BigDecimal) line.get("amount");
		Map<String, Object> attributes = new LinkedHashMap<>();
		attributes.put("bookingDate", day);
		OF_LINE.forEach((name, attribute) -> attributes.put(attribute, line.get(name)));
		return new ProposedTransaction(day, null, (String) line.get("counterparty"),
			List.of(new ProposedPosting(account, amount, amount, null, key, Integer.valueOf(number), attributes)), true);
	}

	/** Whether the lines are to be turned round, by their days or, within one day, by the balances beside them. */
	private static boolean isNewestFirst(List<Map<String, Object>> lines) {
		if (lines.size() < 2) {
			return false;
		}
		int order = ((LocalDate) lines.get(0).get(DAY)).compareTo((LocalDate) lines.get(lines.size() - 1).get(DAY));
		if (order != 0) {
			return order > 0;
		}
		return follows(lines.get(1), lines.get(0)) && !follows(lines.get(0), lines.get(1));
	}

	/** Whether the balance beside the second line follows from the one beside the first. */
	private static boolean follows(Map<String, Object> first, Map<String, Object> second) {
		return first.get("balance") instanceof BigDecimal before && second.get("balance") instanceof BigDecimal after
			&& before.add((BigDecimal) second.get("amount")).compareTo(after) == 0;
	}

	// Holdings

	private ParseResult holdings() {
		String depot = text("portfolio");
		LocalDate day = day(DAY);
		List<ProposedSnapshotPosition> positions = new ArrayList<>();
		List<Map<String, Object>> rows = _form.rows(POSITIONS) == null ? List.of() : _form.rows(POSITIONS);
		for (int n = 0; n < rows.size(); n++) {
			Map<String, Object> row = rows.get(n);
			boolean isNamed = row.get("isin") != null || row.get("wkn") != null;
			if (!isNamed && !_errors.containsKey(POSITIONS + ".isin") && isRead(POSITIONS + ".isin")) {
				unread(POSITIONS + ".isin", "row " + (n + 1) + " has neither an ISIN nor a WKN");
			}
			if (row.get(QUANTITY) instanceof BigDecimal quantity && quantity.signum() == 0 && row.get("value") instanceof BigDecimal value && value.signum() != 0) {
				unread(POSITIONS + "." + QUANTITY, "row " + (n + 1) + " has a value, but no units: this is another number");
			} else if (isNamed && row.get(QUANTITY) != null) {
				positions.add(new ProposedSnapshotPosition((String) row.get("isin"), (String) row.get("wkn"), (String) row.get("name"), (BigDecimal) row.get(QUANTITY),
					(BigDecimal) row.get(PRICE), (BigDecimal) row.get("value"), (BigDecimal) row.get("cost")));
			}
		}
		BigDecimal total = amount(TOTAL);
		ProposedSnapshotPosition single = _kind == DocumentKind.HOLDING && positions.size() == 1 ? positions.get(0) : null;
		if (_kind == DocumentKind.HOLDING && rows.size() != 1 && isRead(POSITIONS)) {
			unread(POSITIONS, "one position expected, found " + rows.size());
		}
		if (single != null) {
			total = single.value();
		} else if (total != null && isRead(POSITIONS) && positions.stream().allMatch(position -> position.value() != null)) {
			BigDecimal sum = positions.stream().map(ProposedSnapshotPosition::value).reduce(BigDecimal.ZERO, BigDecimal::add);
			// The bank rounds each position by itself.
			_checks.add(near("sum of position values = total value", "sum of the positions", sum, "total", total,
				CENT.add(new BigDecimal("0.005").multiply(BigDecimal.valueOf(positions.size())))));
		}
		AccountRef account = single == null ? depot(depot) : new DepotPosition(depot, single.isin(), single.wkn(), single.name());
		return result(depot(depot), single == null ? null : single.name(), day, null, List.of(),
			List.of(new ProposedSnapshot(account, day, total, List.copyOf(positions), null)));
	}

	// The values of the form

	private ParseResult result(AccountRef account, String subject, LocalDate day, Period period, List<ProposedTransaction> transactions, List<ProposedSnapshot> snapshots) {
		return new ParseResult(_documentType, _parserVersion, _kind, text("bank") == null ? _documentType.replaceFirst(":.*", "") : text("bank"), account, subject, day, period,
			Collections.unmodifiableMap(_fields), List.copyOf(transactions), List.copyOf(snapshots), List.copyOf(_checks));
	}

	private static AccountRef depot(String number) {
		return number == null ? new DocumentAccount() : new Depot(number);
	}

	private static CheckResult near(String name, String computed, BigDecimal value, String printed, BigDecimal stated) {
		return near(name, computed, value, printed, stated, BigDecimal.ZERO);
	}

	private static CheckResult near(String name, String computed, BigDecimal value, String printed, BigDecimal stated, BigDecimal tolerance) {
		return new CheckResult(name, value.subtract(stated).abs().compareTo(tolerance) <= 0,
			computed + " " + value.toPlainString() + ", " + printed + " " + stated.toPlainString());
	}

	private Entry entry(String name) {
		return _part.containsKey(name) ? _part.get(name) : _form.entries().get(name);
	}

	/** Whether something was found for the entry that is not what it should be. */
	private boolean isWrong(String name) {
		return entry(name) != null && entry(name).isError();
	}

	private Object value(String name) {
		Entry entry = entry(name);
		return entry == null ? null : entry.value();
	}

	private String text(String name) {
		return (String) value(name);
	}

	private BigDecimal amount(String name) {
		return (BigDecimal) value(name);
	}

	private LocalDate day(String name) {
		return (LocalDate) value(name);
	}

	private boolean isTrue(String name) {
		return Boolean.TRUE.equals(value(name));
	}

	private static boolean isSame(BigDecimal first, BigDecimal second) {
		return first != null && second != null && first.compareTo(second) == 0;
	}

	private static boolean isZero(BigDecimal number) {
		return number != null && number.signum() == 0;
	}

	private static String currency(String printed) {
		return "€".equals(printed) ? EUR : printed;
	}

	/** The amount with the sign it has for the account, whichever one is printed. */
	private static BigDecimal signed(BigDecimal amount, boolean isNegative) {
		return amount == null ? null : isNegative ? amount.abs().negate() : amount.abs();
	}

}
