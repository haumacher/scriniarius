/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.impl.TransientObjectFactory;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.BankForm.Charge;
import de.haumacher.scriniarius.account.BankForm.ChargeKind;
import de.haumacher.scriniarius.account.BankForm.Settlement;
import de.haumacher.scriniarius.account.BankForm.SettlementKind;
import de.haumacher.scriniarius.account.BankForm.Type;
import de.haumacher.scriniarius.account.BankForm.Units;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting.Security;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;

/**
 * Stores the {@link BankForm} of a document as its part {@link BankRecords#BANK_DOCUMENT}, and reads it from there.
 *
 * <p>
 * What stands in the form besides that - whether it is booked, the account, what a person has to decide - belongs to the import and
 * stays when the form is filled in again.
 * </p>
 */
final class BankForms {

	static final String LINES = "lines";

	static final String SETTLEMENTS = "settlements";

	/** Whether several bookings fit a line and nobody has said which one it is. */
	static final String UNDECIDED = "undecided";

	static final String FORM_STATE = "formState";

	static final String PENDING = "pending";

	static final String FILLED = "filled";

	static final String MISSING = "missing";

	private static final String TO = "to";

	private static final String KIND = "kind";

	private static final String NUMBER = "number";

	private static final String LABEL = "label";

	private static final String TOTAL_VALUE = "totalValue";

	private static final String CHARGES = "charges";

	private static final String EXECUTIONS = "executions";

	private static final String VALUE = "value";

	private static final String COST = "cost";

	private BankForms() {
		// Static utility.
	}

	static TLObject state(String name) {
		return constant("BankFormState", name);
	}

	/** Whether what the document says is stored. */
	static boolean isFilled(TLObject part) {
		// By its name: the form of a deleted document has the constant of that time.
		return FILLED.equals(nameOf(part.tValueByName(FORM_STATE)));
	}

	/** Which form the part is. */
	static Type type(TLObject part) {
		String name = part.tType().getName();
		return Stream.of(Type.values()).filter(type -> type.typeName().equals(name)).findFirst().orElseThrow();
	}

	/** The part of the document for a form of the given type. One of another type is replaced: the document was taken for something else before. */
	static TLObject part(TLObject document, Type type) {
		TLObject present = BankRecords.part(document);
		if (present != null && type(present) == type) {
			return present;
		}
		TLObject part = BankRecords.create(type.typeName(), document);
		if (present != null && type(present).isOfSecurities() && type.isOfSecurities()) {
			part.tUpdateByName(Portfolios.PORTFOLIO, present.tValueByName(Portfolios.PORTFOLIO));
		}
		document.tUpdateByName(BankRecords.BANK_DOCUMENT, part);
		if (present != null) {
			present.tDelete();
		}
		return part;
	}

	/** A further form for the document, beside what is booked from it ({@link FilledForms}). */
	static TLObject newPart(TLObject document, Type type) {
		FilledForms.removeNew(document);
		TLObject part = BankRecords.create(type.typeName(), document);
		document.tUpdateByName(FilledForms.NEW_FORM, part);
		return part;
	}

	/** The form as an object that is not stored, to be shown before anything is booked from it. */
	static TLObject preview(BankForm form) {
		TLObject part = TransientObjectFactory.INSTANCE.createObject((TLClass) TLModelUtil.findType("scriniarius:" + form.type().typeName()));
		write(part, form);
		return part;
	}

	/** Fills in the part, which is of the type of the form. */
	static void write(TLObject part, BankForm form) {
		BankRecords.update(part, KIND, constant(form.kind()));
		BankRecords.update(part, "documentType", form.documentType());
		BankRecords.update(part, "parserVersion", form.parserVersion());
		BankRecords.update(part, "bank", form.bank());
		BankRecords.update(part, BankRecords.STATED_ACCOUNT, form.account());
		BankRecords.update(part, TO, Days.stored(form.day()));
		if (form.type() == Type.ACCOUNT) {
			BankRecords.update(part, "accountName", form.accountName());
			cover(part, form.coverage());
			writeLines(part, form.lines());
		}
		if (form.type().isOfSecurities()) {
			BankRecords.update(part, Settlements.ACCOUNT, form.settlementAccount());
			rewrite(part, SETTLEMENTS, "Settlement", form.settlements(), BankForms::write);
		}
		if (form.type() == Type.PORTFOLIO) {
			BankRecords.update(part, TOTAL_VALUE, number(form.totalValue()));
			rewrite(part, SecurityImport.POSITIONS, "StatedPosition", form.positions(), BankForms::write);
		}
		BankRecords.update(part, FORM_STATE, state(FILLED));
	}

	private static void cover(TLObject part, Coverage coverage) {
		BankRecords.update(part, "from", Days.stored(coverage.from()));
		BankRecords.update(part, "periodStated", Boolean.valueOf(coverage.stated()));
		BankRecords.update(part, "completeTo", Days.stored(coverage.completeTo()));
		balance(part, "opening", coverage.opening());
		balance(part, "closing", coverage.closing());
	}

	private static void balance(TLObject part, String name, Coverage.Balance balance) {
		BankRecords.update(part, name + "Day", balance == null ? null : Days.stored(balance.day()));
		BankRecords.update(part, name + "Balance", balance == null ? null : Double.valueOf(Cents.toAmount(balance.cents())));
	}

	/** A line that is there already stays, with what is to be decided about it. */
	private static void writeLines(TLObject part, List<BankLine> lines) {
		List<TLObject> before = Payments.objects(part.tValueByName(LINES));
		Map<String, Deque<TLObject>> present = new HashMap<>();
		before.forEach(line -> present.computeIfAbsent(BankRecords.key(line), key -> new ArrayDeque<>()).add(line));
		List<TLObject> result = new ArrayList<>();
		for (BankLine line : lines) {
			Deque<TLObject> same = present.get(line.key());
			TLObject stored = same == null ? null : same.poll();
			if (stored == null) {
				stored = BankRecords.create("StatementLine", part);
				stored.tUpdateByName(BankRecords.ROW_KEY, line.key());
				stored.tUpdateByName(UNDECIDED, Boolean.FALSE);
			}
			BankRecords.update(stored, NUMBER, line.number());
			BankRecords.update(stored, Payments.DATE, Days.stored(line.day()));
			BankRecords.update(stored, Payments.AMOUNT, Double.valueOf(Cents.toAmount(line.amount())));
			BankRecords.update(stored, BankRecords.FEE, number(line.fee()));
			writeStated(stored, ProposedPosting.BANK_ATTRIBUTES.keySet(), line.posting().bankAttributes());
			result.add(stored);
		}
		replace(part, LINES, before, result);
	}

	private static void writeStated(TLObject object, Collection<String> names, Map<String, Object> stated) {
		names.forEach(name -> BankRecords.update(object, name, BankValues.stored(stated.get(name))));
	}

	/** Gives the parts of a list the values, one after the other, and makes or deletes some if there are more or less of them. */
	private static <T> void rewrite(TLObject owner, String reference, String type, List<T> values, BiConsumer<TLObject, T> write) {
		List<TLObject> before = Payments.objects(owner.tValueByName(reference));
		List<TLObject> result = new ArrayList<>();
		for (int n = 0; n < values.size(); n++) {
			TLObject stored = n < before.size() ? before.get(n) : BankRecords.create(type, owner);
			write.accept(stored, values.get(n));
			result.add(stored);
		}
		replace(owner, reference, before, result);
	}

	private static void replace(TLObject owner, String reference, List<TLObject> before, List<TLObject> now) {
		if (!before.equals(now)) {
			owner.tUpdateByName(reference, now);
			before.stream().filter(part -> !now.contains(part)).forEach(TLObject::tDelete);
		}
	}

	private static void write(TLObject stored, Settlement settlement) {
		BankRecords.update(stored, KIND, settlement.kind() == null ? null : constant("SettlementKind", name(settlement.kind())));
		BankRecords.update(stored, LABEL, settlement.label());
		BankRecords.update(stored, "description", settlement.description());
		BankRecords.update(stored, Payments.DATE, Days.stored(settlement.day()));
		BankRecords.update(stored, "net", number(settlement.net()));
		BankRecords.update(stored, "paymentDate", Days.stored(settlement.paymentDay()));
		write(stored, settlement.units());
		rewrite(stored, EXECUTIONS, "SettlementExecution", settlement.executions(), BankForms::write);
		rewrite(stored, CHARGES, "SettlementCharge", settlement.charges(), BankForms::write);
	}

	private static void write(TLObject stored, Units units) {
		Security security = units.security();
		BankRecords.update(stored, Portfolios.ISIN, security == null ? null : security.isin());
		BankRecords.update(stored, Portfolios.WKN, security == null ? null : security.wkn());
		BankRecords.update(stored, Portfolios.NAME, security == null ? null : security.name());
		BankRecords.update(stored, Portfolios.QUANTITY, number(units.quantity()));
		BankRecords.update(stored, Portfolios.PRICE, number(units.price()));
		BankRecords.update(stored, "priceCurrency", units.priceCurrency());
		BankRecords.update(stored, "gross", number(units.gross()));
		BankRecords.update(stored, BankRecords.ROW_KEY, units.key());
		writeStated(stored, Units.STATED, units.stated());
	}

	private static void write(TLObject stored, Charge charge) {
		BankRecords.update(stored, KIND, charge.kind() == null ? null : constant("ChargeKind", name(charge.kind())));
		BankRecords.update(stored, LABEL, charge.label());
		BankRecords.update(stored, Payments.AMOUNT, number(charge.amount()));
		BankRecords.update(stored, BankRecords.ROW_KEY, charge.key());
	}

	private static void write(TLObject stored, ProposedSnapshotPosition position) {
		if (!Objects.equals(position.isin(), stored.tValueByName(Portfolios.ISIN)) || !Objects.equals(position.wkn(), stored.tValueByName(Portfolios.WKN))) {
			// It is about another security now, which the import looks for.
			BankRecords.update(stored, Portfolios.SECURITY, null);
		}
		BankRecords.update(stored, Portfolios.NAME, position.name() == null ? position.isin() : position.name());
		BankRecords.update(stored, Portfolios.ISIN, position.isin());
		BankRecords.update(stored, Portfolios.WKN, position.wkn());
		BankRecords.update(stored, Portfolios.QUANTITY, number(position.quantity()));
		BankRecords.update(stored, Portfolios.PRICE, number(position.price()));
		BankRecords.update(stored, VALUE, number(position.value()));
		BankRecords.update(stored, COST, number(position.costValue()));
	}

	/** The form that was filled in, also of a document as it was before it was deleted. */
	static BankForm read(TLObject part) {
		Type type = type(part);
		boolean isOfAccount = type == Type.ACCOUNT;
		boolean isOfSecurities = type.isOfSecurities();
		boolean isOfPortfolio = type == Type.PORTFOLIO;
		return new BankForm(type, documentKind(part), text(part, "documentType"), text(part, "parserVersion"), text(part, "bank"),
			text(part, BankRecords.STATED_ACCOUNT), day(part, TO), isOfAccount ? text(part, "accountName") : null, isOfAccount ? coverage(part) : null,
			isOfAccount ? lines(part) : List.of(), isOfSecurities ? text(part, Settlements.ACCOUNT) : null,
			isOfSecurities ? Payments.objects(part.tValueByName(SETTLEMENTS)).stream().map(BankForms::settlement).toList() : List.of(),
			isOfPortfolio ? Payments.objects(part.tValueByName(SecurityImport.POSITIONS)).stream().map(BankForms::position).toList() : List.of(),
			isOfPortfolio ? number(part, TOTAL_VALUE) : null);
	}

	/** The kind in the model. */
	static TLObject constant(DocumentKind kind) {
		return constant("BankDocumentKind", firstLow(kind.scriptName()));
	}

	/** What the document is, also of a parser: that of its documents. */
	static DocumentKind documentKind(TLObject part) {
		String name = nameOf(part.tValueByName(KIND));
		return name == null ? null : Stream.of(DocumentKind.values()).filter(kind -> firstLow(kind.scriptName()).equals(name)).findFirst().orElse(null);
	}

	private static Coverage coverage(TLObject part) {
		return new Coverage(day(part, "from"), day(part, TO), Boolean.TRUE.equals(part.tValueByName("periodStated")), day(part, "completeTo"),
			balance(part, "opening"), balance(part, "closing"));
	}

	private static Coverage.Balance balance(TLObject part, String name) {
		BigDecimal amount = number(part, name + "Balance");
		return amount == null ? null : new Coverage.Balance(day(part, name + "Day"), Cents.round(amount.doubleValue()));
	}

	/** The lines of a statement as they are stored, and in the same order. */
	static List<BankLine> lines(TLObject part) {
		List<TLObject> lines = Payments.objects(part.tValueByName(LINES));
		try (PreloadContext context = new PreloadContext()) {
			// All values that are no references are loaded with the first of them.
			MetaElementUtil.preloadAttribute(context, lines, BankRecords.ROW_KEY);
			return lines.stream().map(BankForms::line).toList();
		}
	}

	private static BankLine line(TLObject stored) {
		BigDecimal amount = number(stored, Payments.AMOUNT);
		return new BankLine(new ProposedPosting(new AccountRef.DocumentAccount(), amount, amount, null, BankRecords.key(stored), (Integer) stored.tValueByName(NUMBER),
			stated(stored, ProposedPosting.BANK_ATTRIBUTES.keySet())), day(stored, Payments.DATE), number(stored, BankRecords.FEE));
	}

	private static Map<String, Object> stated(TLObject object, Collection<String> names) {
		Map<String, Object> result = new LinkedHashMap<>();
		for (String name : names) {
			Object value = object.tValueByName(name);
			if (value != null) {
				Class<?> type = ProposedPosting.BANK_ATTRIBUTES.get(name);
				result.put(name, type == LocalDate.class ? day(object, name)
					: type == LocalDateTime.class ? Days.timeOf(value)
						: type == BigDecimal.class ? number(object, name) : value);
			}
		}
		return result;
	}

	private static Settlement settlement(TLObject stored) {
		return new Settlement(kind(SettlementKind.class, stored), text(stored, LABEL), text(stored, "description"), day(stored, Payments.DATE), units(stored),
			Payments.objects(stored.tValueByName(EXECUTIONS)).stream().map(BankForms::units).toList(),
			Payments.objects(stored.tValueByName(CHARGES)).stream().map(BankForms::charge).toList(), number(stored, "net"), day(stored, "paymentDate"));
	}

	private static Units units(TLObject stored) {
		String isin = text(stored, Portfolios.ISIN);
		String wkn = text(stored, Portfolios.WKN);
		return new Units(isin == null && wkn == null ? null : new Security(isin, wkn, text(stored, Portfolios.NAME)), number(stored, Portfolios.QUANTITY),
			number(stored, Portfolios.PRICE), text(stored, "priceCurrency"), number(stored, "gross"), BankRecords.key(stored), stated(stored, Units.STATED));
	}

	private static Charge charge(TLObject stored) {
		return new Charge(kind(ChargeKind.class, stored), text(stored, LABEL), number(stored, Payments.AMOUNT), BankRecords.key(stored));
	}

	private static ProposedSnapshotPosition position(TLObject stored) {
		String isin = text(stored, Portfolios.ISIN);
		String name = text(stored, Portfolios.NAME);
		return new ProposedSnapshotPosition(isin, text(stored, Portfolios.WKN), Objects.equals(name, isin) ? null : name, number(stored, Portfolios.QUANTITY),
			number(stored, Portfolios.PRICE), number(stored, VALUE), number(stored, COST));
	}

	/** Missing only while a person fills in a form, see {@link FilledForms}. */
	private static <E extends Enum<E>> E kind(Class<E> type, TLObject stored) {
		String name = nameOf(stored.tValueByName(KIND));
		return name == null ? null : Enum.valueOf(type, name.toUpperCase(Locale.ROOT));
	}

	private static String nameOf(Object constant) {
		return constant instanceof TLClassifier classifier ? classifier.getName() : null;
	}

	private static String name(Enum<?> kind) {
		return kind.name().toLowerCase(Locale.ROOT);
	}

	private static TLObject constant(String type, String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:" + type + "#" + name);
	}

	private static String firstLow(String name) {
		return Character.toLowerCase(name.charAt(0)) + name.substring(1);
	}

	private static String text(TLObject object, String attribute) {
		return (String) object.tValueByName(attribute);
	}

	private static LocalDate day(TLObject object, String attribute) {
		return Days.of(object.tValueByName(attribute));
	}

	private static BigDecimal number(TLObject object, String attribute) {
		return object.tValueByName(attribute) instanceof Number number ? BigDecimal.valueOf(number.doubleValue()) : null;
	}

	private static Double number(BigDecimal value) {
		return value == null ? null : Double.valueOf(value.doubleValue());
	}

}
