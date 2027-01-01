/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting.Security;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * What a document of a bank states, in the form its kind has: what a person would write down of it, and nothing about how it is
 * booked.
 *
 * <p>
 * {@link #of(ParseResult)} fills it in with what a parser has read, {@link #result()} gives the import the transactions back that follow
 * from it. Both know nothing of the model, {@link BankForms} stores the form at the document.
 * </p>
 *
 * @param account
 *        The IBAN or the number of the portfolio as stated, <code>null</code> if the document names no account.
 * @param day
 *        The day it is of.
 * @param accountName
 *        What the bank calls the account.
 * @param coverage
 *        The time and the balances of a statement of an account, <code>null</code> for any other document.
 * @param lines
 *        The lines of an account, the oldest first.
 * @param settlementAccount
 *        The IBAN of the account the money of the settlements goes through.
 * @param totalValue
 *        The value of all positions as stated.
 */
record BankForm(Type type, DocumentKind kind, String documentType, String parserVersion, String bank, String account, LocalDate day,
		String accountName, Coverage coverage, List<BankLine> lines, String settlementAccount, List<Settlement> settlements,
		List<ProposedSnapshotPosition> positions, BigDecimal totalValue) {

	/** The forms, with the name of their type in the model. */
	enum Type {

		/** Something about an account that is not booked, e.g. its fees in a year. */
		PLAIN("BankDocument"),

		ACCOUNT("AccountStatement"),

		SECURITIES("SecuritiesDocument"),

		PORTFOLIO("PortfolioStatement");

		private final String _typeName;

		Type(String typeName) {
			_typeName = typeName;
		}

		String typeName() {
			return _typeName;
		}

		boolean isOfSecurities() {
			return this == SECURITIES || this == PORTFOLIO;
		}

	}

	/** What a settlement is about, by the names of the model in lower case. */
	enum SettlementKind {

		PURCHASE("Buy"), SALE("Sell"), INCOME("Dividend"), TAX("Tax"), SPLIT("Split"), TRANSFER("Transfer");

		private final String _transaction;

		SettlementKind(String transaction) {
			_transaction = transaction;
		}

		/** Whether units come or go. */
		boolean isOfUnits() {
			return this != INCOME && this != TAX;
		}

		private static SettlementKind of(ProposedTransaction transaction, List<ProposedPosting> units, List<ProposedPosting> incomes) {
			if (units.isEmpty()) {
				return incomes.isEmpty() ? TAX : INCOME;
			}
			if (SPLIT._transaction.equals(transaction.kind())) {
				return SPLIT;
			}
			if (TRANSFER._transaction.equals(transaction.kind()) || units.stream().allMatch(posting -> posting.value() != null && posting.value().signum() == 0)) {
				return TRANSFER;
			}
			BigDecimal quantity = units.get(0).amount();
			return (quantity == null ? SALE._transaction.equals(transaction.kind()) : quantity.signum() < 0) ? SALE : PURCHASE;
		}

	}

	/** What is added to a value or kept back from it. */
	enum ChargeKind {

		FEE, TAX, INCOME;

		/** What a parser calls a category of something it does not know is a fee, unless it says that it is an income. */
		static ChargeKind of(AccountRef.Category category) {
			return switch (category.category()) {
				case "fee", "expense" -> FEE;
				case "tax" -> TAX;
				case "interest", "dividend", "distribution", "income" -> INCOME;
				default -> "Income".equals(category.accountType()) ? INCOME : FEE;
			};
		}

		private String category() {
			return name().toLowerCase(Locale.ROOT);
		}

	}

	/**
	 * A trade, an income, a tax or a movement of units.
	 *
	 * @param label
	 *        What the bank calls the income.
	 * @param description
	 *        What the bank calls the whole.
	 * @param units
	 *        What it is about. Of a tax, only the security is known.
	 * @param executions
	 *        Further parts of the same trade.
	 * @param net
	 *        What the account of the money gets, negative for what it pays. <code>null</code> if no money moves.
	 */
	record Settlement(SettlementKind kind, String label, String description, LocalDate day, Units units, List<Units> executions,
			List<Charge> charges, BigDecimal net, LocalDate paymentDay) {

		/** What the net amount has to be so that nothing is left over. */
		BigDecimal expectedNet() {
			BigDecimal sum = Stream.concat(Stream.of(units), executions.stream()).map(part -> part.value(kind)).reduce(BigDecimal.ZERO, BigDecimal::add);
			return sum.add(charged()).negate();
		}

		/** Whether an income pays the units, so that no money moves. */
		boolean isReinvestment() {
			return kind == SettlementKind.PURCHASE && charges.stream().anyMatch(charge -> charge.kind() == ChargeKind.INCOME) && expectedNet().signum() == 0;
		}

		/** Whether both are about the same security with the same amounts and units. */
		boolean hasSameFigures(Settlement other) {
			return figures().equals(other.figures());
		}

		private List<Object> figures() {
			return Arrays.asList(kind, units.figures(), executions.stream().map(Units::figures).toList(),
				charges.stream().map(charge -> Arrays.asList(charge.kind(), figure(charge.amount()))).toList(), figure(net));
		}

		/** The sum of the charges. */
		BigDecimal charged() {
			return charges.stream().map(Charge::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
		}

		private static Settlement of(ProposedTransaction transaction, Map<String, Object> fields) {
			List<ProposedPosting> postings = transaction.postings();
			List<ProposedPosting> units = postings.stream().filter(posting -> posting.account() instanceof AccountRef.DepotPosition).toList();
			List<ProposedPosting> incomes = postings.stream()
				.filter(posting -> posting.account() instanceof AccountRef.Category category && ChargeKind.of(category) == ChargeKind.INCOME).toList();
			SettlementKind kind = SettlementKind.of(transaction, units, incomes);
			ProposedPosting main = Stream.concat(units.stream(), incomes.stream()).findFirst().orElse(null);
			Security about = postings.stream().map(Settlement::security).filter(Objects::nonNull).findFirst().orElse(null);
			List<ProposedPosting> money = postings.stream().filter(BankForm::isMoney).toList();
			ProposedPosting last = money.isEmpty() ? null : money.get(money.size() - 1);
			return new Settlement(kind, main != null && main.account() instanceof AccountRef.Category category ? category.label() : null, transaction.description(),
				transaction.executedAt(), Units.of(kind, main, about, fields),
				units.stream().skip(1).map(posting -> Units.of(kind, posting, about, Map.of())).toList(),
				postings.stream().filter(posting -> posting != main && posting.account() instanceof AccountRef.Category).map(Charge::of).toList(),
				last == null ? null : money.stream().map(ProposedPosting::value).reduce(BigDecimal.ZERO, BigDecimal::add),
				last == null ? null : last.valueDate() == null ? last.bookingDate() : last.valueDate());
		}

		private static Security security(ProposedPosting posting) {
			Security security = posting.account() instanceof AccountRef.DepotPosition position ? new Security(position.isin(), position.wkn(), position.name())
				: posting.instrument();
			// By its name alone, nobody can tell which one it is.
			return security == null || security.isin() == null && security.wkn() == null ? null : security;
		}

		private ProposedTransaction transaction(String depot, String settlementAccount) {
			List<ProposedPosting> postings = new ArrayList<>();
			if (kind != SettlementKind.TAX) {
				postings.add(units.posting(kind, depot, label));
			}
			executions.forEach(execution -> postings.add(execution.posting(kind, depot, null)));
			charges.forEach(charge -> postings.add(charge.posting(units.security())));
			if (net != null) {
				Map<String, Object> stated = paymentDay == null ? Map.of() : Map.of(BankRecords.VALUE_DATE, paymentDay);
				AccountRef account = settlementAccount == null ? new AccountRef.DocumentAccount() : new AccountRef.Iban(settlementAccount);
				postings.add(new ProposedPosting(account, net, net, null, null, null, stated));
			}
			return new ProposedTransaction(day, kind._transaction, description, postings, net == null);
		}

	}

	/**
	 * Units with their value, or the income for them.
	 *
	 * @param security
	 *        <code>null</code> if the document does not name it.
	 * @param quantity
	 *        As printed. Of a transfer or a split, it is negative if the units go.
	 * @param price
	 *        Of a unit, or what a unit brings.
	 * @param priceCurrency
	 *        Its currency, {@link #PERCENT} for a price in percent of the nominal value.
	 * @param gross
	 *        The value or the income in EUR, as printed. <code>null</code> for a tax.
	 * @param key
	 *        What tells it from all others, if the document has something like that.
	 * @param stated
	 *        What else the bank states, by the names {@link #STATED}.
	 */
	record Units(Security security, BigDecimal quantity, BigDecimal price, String priceCurrency, BigDecimal gross, String key, Map<String, Object> stated) {

		static final String PERCENT = "%";

		/** What the bank may state besides the numbers. */
		static final List<String> STATED = List.of("originalAmount", "originalCurrency", "exchangeRate", "executionTime", "tradingVenue", "reference",
			"valueDate", "bookingDate", "bookingText", "purpose", "statedGain");

		/** What the parsers call the unit of a number of units. */
		private static final Set<String> PIECES = Set.of("Stück", "St.", "Anteile");

		private static Units of(SettlementKind kind, ProposedPosting posting, Security about, Map<String, Object> fields) {
			boolean isOfUnits = kind.isOfUnits();
			BigDecimal quantity = isOfUnits ? signed(kind, posting.amount()) : null;
			BigDecimal price = posting == null ? null : posting.price();
			String currency = price == null ? null : CURRENCY;
			if (isOfUnits && price == null && fields.get("price") instanceof BigDecimal stated && fields.get("priceCurrency") instanceof String unit
				&& !unit.equals(CURRENCY)) {
				price = stated;
				currency = unit;
			} else if (!isOfUnits && fields.get("quantity") instanceof BigDecimal held && fields.get("quantityUnit") instanceof String unit && PIECES.contains(unit)) {
				quantity = held;
				Object perUnit = fields.getOrDefault("incomePerUnit", fields.get("lumpSumPerUnit"));
				price = perUnit instanceof BigDecimal number ? number : null;
				currency = price != null && fields.get("incomePerUnitCurrency") instanceof String printed ? printed : null;
			}
			Map<String, Object> stated = new LinkedHashMap<>();
			if (posting != null) {
				STATED.stream().filter(posting.bankAttributes()::containsKey).forEach(name -> stated.put(name, posting.bankAttributes().get(name)));
			}
			Security named = posting == null ? null : Settlement.security(posting);
			return new Units(named == null ? about : named, quantity, price, currency,
				posting == null || posting.value() == null ? null : isOfUnits ? signed(kind, posting.value()) : posting.value().negate(),
				posting == null ? null : posting.sourceLineHash(), stated);
		}

		/** What is sold is printed without a sign. */
		private static BigDecimal signed(SettlementKind kind, BigDecimal number) {
			return number != null && kind == SettlementKind.SALE ? number.negate() : number;
		}

		private List<Object> figures() {
			return Arrays.asList(security == null ? null : SecurityImport.nameOf(security), figure(quantity), figure(price), priceCurrency, figure(gross), BankForm.figures(stated));
		}

		/** What it changes in the portfolio: an income is what somebody else has paid. */
		private BigDecimal value(SettlementKind kind) {
			return gross == null ? BigDecimal.ZERO : kind == SettlementKind.INCOME ? gross.negate() : signed(kind, gross);
		}

		private ProposedPosting posting(SettlementKind kind, String depot, String label) {
			Map<String, Object> attributes = new LinkedHashMap<>(stated);
			if (!kind.isOfUnits()) {
				return new ProposedPosting(new AccountRef.Category(ChargeKind.INCOME.category(), label), value(kind), value(kind), null, key, null, attributes, security);
			}
			if (price != null && CURRENCY.equals(priceCurrency)) {
				attributes.put("price", price);
			}
			AccountRef account = security == null ? new AccountRef.DepotPosition(depot, null, null, null)
				: new AccountRef.DepotPosition(depot, security.isin(), security.wkn(), security.name());
			return new ProposedPosting(account, signed(kind, quantity), value(kind), null, key, null, attributes);
		}

	}

	/**
	 * A fee, a tax or a further income.
	 *
	 * @param amount
	 *        In EUR, negative for what is received.
	 */
	record Charge(ChargeKind kind, String label, BigDecimal amount, String key) {

		private static Charge of(ProposedPosting posting) {
			AccountRef.Category category = (AccountRef.Category) posting.account();
			return new Charge(ChargeKind.of(category), category.label(), posting.value(), posting.sourceLineHash());
		}

		private ProposedPosting posting(Security security) {
			return new ProposedPosting(new AccountRef.Category(kind.category(), label), amount, amount, null, key, null, Map.of(), security);
		}

	}

	/** The currency everything is booked in. */
	static final String CURRENCY = "EUR";

	private static boolean isMoney(ProposedPosting posting) {
		return !(posting.account() instanceof AccountRef.DepotPosition) && !(posting.account() instanceof AccountRef.Category);
	}

	/** The form of what a parser has read. */
	static BankForm of(ParseResult document) {
		Type type = type(document);
		boolean isOfAccount = type == Type.ACCOUNT;
		boolean isOfSecurities = type.isOfSecurities();
		Coverage coverage = isOfAccount ? Coverage.of(document) : null;
		List<ProposedTransaction> transactions = isOfSecurities ? document.transactions() : List.of();
		List<Map<String, Object>> fields = fields(document, transactions.size());
		List<ProposedSnapshotPosition> positions = isOfSecurities ? document.snapshots().stream().flatMap(snapshot -> snapshot.positions().stream()).toList() : List.of();
		return new BankForm(type, document.kind(), document.documentType(), document.parserVersion(), document.bank(), account(type, document.account()),
			isOfAccount ? coverage.to() : day(document), isOfAccount ? BankDescription.accountType(document) : null, coverage,
			isOfAccount ? BankLine.of(document) : List.of(),
			transactions.stream().flatMap(transaction -> transaction.postings().stream()).map(ProposedPosting::account).filter(AccountRef.Iban.class::isInstance)
				.map(account -> ((AccountRef.Iban) account).iban()).findFirst().orElse(null),
			IntStream.range(0, transactions.size()).mapToObj(n -> Settlement.of(transactions.get(n), fields.get(n))).toList(), positions, isOfSecurities ? total(document.snapshots()) : null);
	}

	/** What the document states besides its postings, for each transaction. */
	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> fields(ParseResult document, int transactions) {
		if (document.fields().get(FormReader.PARTS) instanceof List<?> parts && parts.size() == transactions) {
			return (List<Map<String, Object>>) parts;
		}
		// If there are no parts, the fields are those of the whole document.
		return transactions == 1 ? List.of(document.fields()) : Collections.nCopies(transactions, Map.of());
	}

	private static Type type(ParseResult document) {
		if (BankDescription.isAccount(document.kind())) {
			return Type.ACCOUNT;
		}
		if (!document.snapshots().isEmpty()) {
			return Type.PORTFOLIO;
		}
		if (!document.transactions().isEmpty() || !(document.account() instanceof AccountRef.Iban)) {
			return switch (document.kind()) {
				case DEPOT_STATEMENT, DEPOT_VALUATION, HOLDING -> Type.PORTFOLIO;
				default -> Type.SECURITIES;
			};
		}
		return Type.PLAIN;
	}

	/** The account as stated. That of a statement is an IBAN, or none that anybody could look for. */
	private static String account(Type type, AccountRef account) {
		return type == Type.ACCOUNT && !(account instanceof AccountRef.Iban) ? null : BankImport.stated(account);
	}

	private static LocalDate day(ParseResult document) {
		return document.snapshots().stream().map(ProposedSnapshot::snapshotDate).filter(Objects::nonNull).max(Comparator.naturalOrder())
			.orElseGet(() -> document.transactions().stream().map(ProposedTransaction::executedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(document.date()));
	}

	private static BigDecimal total(Collection<ProposedSnapshot> snapshots) {
		return snapshots.stream().map(ProposedSnapshot::totalValue).filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null);
	}

	/** Whether both say the same, whatever parser has read it. */
	boolean isSame(BankForm other) {
		return new BankForm(type, kind, other.documentType, other.parserVersion, bank, account, day, accountName, coverage, lines, settlementAccount, settlements, positions, totalValue)
			.equals(other);
	}

	/** Whether the other one was read in the same file, as far as that can be told: both have the same numbers, days and lines. */
	boolean isReadAs(BankForm other) {
		return hasSameFigures(other) && Objects.equals(day, other.day) && lines.stream().map(BankLine::key).toList().equals(other.lines.stream().map(BankLine::key).toList())
			&& settlements.stream().map(Settlement::day).toList().equals(other.settlements.stream().map(Settlement::day).toList());
	}

	/** Whether both are about the same account or portfolio with the same balances, securities, amounts and units. The lines of an account are not compared. */
	boolean hasSameFigures(BankForm other) {
		return type == other.type && Objects.equals(account, other.account) && Objects.equals(settlementAccount, other.settlementAccount) && figures().equals(other.figures());
	}

	private List<Object> figures() {
		List<Object> result = new ArrayList<>();
		if (coverage != null) {
			Stream.of(coverage.opening(), coverage.closing()).forEach(balance -> result.add(balance == null ? null : Long.valueOf(balance.cents())));
		}
		settlements.forEach(settlement -> result.add(settlement.figures()));
		positions.forEach(position -> result.add(Arrays.asList(position.isin(), position.wkn(), figure(position.quantity()), figure(position.price()), figure(position.value()),
			figure(position.costValue()))));
		result.add(figure(totalValue));
		return result;
	}

	/** The number as it is stored: 1.50 is the same as 1.5. */
	static Double figure(BigDecimal number) {
		return number == null ? null : Double.valueOf(number.doubleValue());
	}

	/** The numbers among what the bank states besides. */
	static Map<String, Double> figures(Map<String, Object> stated) {
		Map<String, Double> result = new HashMap<>();
		stated.forEach((name, value) -> {
			if (value instanceof BigDecimal number) {
				result.put(name, figure(number));
			}
		});
		return result;
	}

	/** Whether there is something to be booked or recorded. */
	boolean isEmpty() {
		return lines.isEmpty() && settlements.isEmpty() && positions.isEmpty() && totalValue == null;
	}

	/** The transactions and the holdings that follow from the form, as the import takes them. */
	ParseResult result() {
		AccountRef about = type.isOfSecurities() ? account == null ? new AccountRef.DocumentAccount() : new AccountRef.Depot(account)
			: account == null ? new AccountRef.DocumentAccount() : new AccountRef.Iban(account);
		List<ProposedTransaction> transactions = new ArrayList<>(lines.stream().map(BankLine::transaction).toList());
		settlements.forEach(settlement -> transactions.add(settlement.transaction(account, settlementAccount)));
		List<ProposedSnapshot> snapshots = positions.isEmpty() && totalValue == null ? List.of() : List.of(new ProposedSnapshot(about, day, totalValue, positions));
		return new ParseResult(documentType, parserVersion, kind, bank, about, null, day, null, Map.of(), transactions, snapshots, List.of());
	}

}
