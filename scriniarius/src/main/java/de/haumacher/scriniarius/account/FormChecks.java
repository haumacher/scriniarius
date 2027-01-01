/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;

import de.haumacher.scriniarius.account.BankForm.Settlement;
import de.haumacher.scriniarius.account.BankForm.SettlementKind;
import de.haumacher.scriniarius.account.BankForm.Units;
import de.haumacher.scriniarius.bank.parser.DocumentChecks;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Problem;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * What has to be right about the form of a document of a bank before anything is booked from it, whoever has filled it in.
 *
 * <p>
 * A form that is not complete or contradicts itself is wrong, and nobody can say where. The checks compare only what the document
 * states with itself: they know nothing of the file and nothing of the model.
 * </p>
 */
final class FormChecks {

	/** What a value converted from a currency without cents may differ. */
	private static final BigDecimal HALF = new BigDecimal("0.5");

	private static final BigDecimal HUNDRED = new BigDecimal(100);

	private FormChecks() {
		// Static utility.
	}

	/** Why the form is not booked, empty if nothing is wrong with it. */
	static List<ResKey> problems(BankForm form) {
		List<ResKey> result = new ArrayList<>();
		form.settlements().forEach(settlement -> complete(result, settlement, form.kind() == DocumentKind.ADVANCE_TAX));
		if (form.lines().stream().anyMatch(line -> line.day() == null)) {
			result.add(missing(I18NConstants.FIELD_DAY));
		}
		if (!result.isEmpty()) {
			// The numbers cannot be compared.
			return result.stream().distinct().toList();
		}
		if (form.coverage() != null) {
			balances(result, form);
		}
		DocumentChecks.contradictions(form.result()).stream().map(BankProblems::text).forEach(result::add);
		form.settlements().forEach(settlement -> sums(result, settlement));
		return BankProblems.together(result, List.of());
	}

	/**
	 * What speaks against using a parser that reads this, whether it fills in a form or returns a whole result: there is nothing that
	 * could be booked, or something is missing or wrong.
	 *
	 * <p>
	 * A person may leave out the net amount, since it follows from the others. A parser must not: it is what the others are compared
	 * with.
	 * </p>
	 */
	static List<Problem> ofParser(ParseResult document) {
		BankForm form = BankForm.of(document);
		if (document.failedChecks().stream().map(CheckResult::name).anyMatch(name -> name.startsWith(FormReader.MISSING) || name.startsWith(FormReader.UNREAD))) {
			// What can be compared nevertheless.
			List<ResKey> known = new ArrayList<>();
			form.settlements().forEach(settlement -> gross(known, settlement));
			DocumentChecks.contradictions(form.result()).stream().map(BankProblems::text).forEach(known::add);
			return BankProblems.problems(document, known);
		}
		List<ResKey> problems = unproven(form);
		if (isNothing(form, document)) {
			problems.add(I18NConstants.CHECK_NOTHING);
		}
		return BankProblems.problems(document, BankProblems.together(problems(form), problems));
	}

	/** Why a form a person has completed cannot be booked that no parser has filled in, empty if it can. Nothing but its amounts proves it, so none may be missing. */
	static List<ResKey> ofPerson(BankForm form) {
		List<ResKey> problems = unproven(form);
		if (form.isEmpty() && form.kind() != DocumentKind.ADVANCE_TAX && form.type() != BankForm.Type.ACCOUNT) {
			problems.add(I18NConstants.CHECK_NOTHING);
		}
		// All that is missing, also if something else is.
		return BankProblems.together(Stream.concat(problems(form).stream(), problems.stream()).toList(), List.of());
	}

	/** Why the balances do not prove the lines of an account, empty if they do. */
	static List<ResKey> balances(BankForm form) {
		List<ResKey> result = new ArrayList<>();
		balances(result, form);
		return result;
	}

	/** The amounts that are missing and that the others are compared with. */
	private static List<ResKey> unproven(BankForm form) {
		List<ResKey> problems = new ArrayList<>();
		if (form.settlements().stream().anyMatch(settlement -> settlement.net() == null && settlement.kind() != SettlementKind.SPLIT
			&& settlement.kind() != SettlementKind.TRANSFER && !settlement.isReinvestment())) {
			problems.add(missing(I18NConstants.FIELD_NET));
		}
		if (form.kind() == DocumentKind.ACCOUNT_STATEMENT) {
			if (form.coverage().opening() == null) {
				problems.add(missing(I18NConstants.FIELD_OPENING));
			}
			if (form.coverage().closing() == null) {
				problems.add(missing(I18NConstants.FIELD_CLOSING));
			}
		}
		return problems;
	}

	/** Whether the document says less than one of its kind may say. */
	private static boolean isNothing(BankForm form, ParseResult document) {
		if (!form.isEmpty()) {
			return false;
		}
		// An account may have no lines in a month, and a tax may be covered by an allowance.
		return !(form.coverage() != null && form.coverage().opening() != null && form.coverage().closing() != null)
			&& !(form.kind() == DocumentKind.ADVANCE_TAX && document.fields().get(FormReader.NET) instanceof BigDecimal net && net.signum() == 0);
	}

	private static ResKey missing(ResKey field) {
		return I18NConstants.CHECK_MISSING__FIELD.fill(field);
	}

	private static void complete(List<ResKey> problems, Settlement settlement, boolean isTax) {
		if (settlement.units().security() == null) {
			problems.add(I18NConstants.NOT_BOOKED_NO_SECURITY);
		}
		if (settlement.day() == null) {
			problems.add(missing(I18NConstants.FIELD_DAY));
		}
		for (Units units : units(settlement)) {
			if (settlement.kind().isOfUnits() && units.quantity() == null) {
				problems.add(missing(I18NConstants.FIELD_QUANTITY));
			}
			if (settlement.kind() != SettlementKind.TAX && units.gross() == null) {
				problems.add(missing(I18NConstants.FIELD_GROSS));
			}
		}
		if (settlement.charges().stream().anyMatch(charge -> charge.amount() == null)) {
			problems.add(missing(I18NConstants.FIELD_CHARGE));
		}
		if (settlement.kind() == SettlementKind.TAX && settlement.charges().isEmpty()) {
			// Only the money is known, and not what it is for.
			problems.add(missing(isTax ? I18NConstants.FIELD_TAXES : I18NConstants.FIELD_GROSS));
		}
	}

	private static List<Units> units(Settlement settlement) {
		return Stream.concat(Stream.of(settlement.units()), settlement.executions().stream()).toList();
	}

	/** The balance before the first line and the lines give the one after the last. */
	private static void balances(List<ResKey> problems, BankForm form) {
		Coverage coverage = form.coverage();
		if (coverage.opening() == null || coverage.closing() == null) {
			return;
		}
		// The balance of an export is that of the last complete day, see Coverage.
		LocalDate end = form.kind() == DocumentKind.ACCOUNT_EXPORT ? coverage.closing().day() : LocalDate.MAX;
		long lines = form.lines().stream().filter(line -> !line.day().isAfter(end)).mapToLong(BankLine::amount).sum();
		if (coverage.opening().cents() + lines != coverage.closing().cents()) {
			problems.add(BankProblems.sum(coverage.opening().cents(), lines, coverage.closing().cents()));
		}
	}

	private static void sums(List<ResKey> problems, Settlement settlement) {
		gross(problems, settlement);
		if (settlement.net() != null && settlement.net().compareTo(settlement.expectedNet()) != 0) {
			BigDecimal gross = units(settlement).stream().map(Units::gross).filter(amount -> amount != null).reduce(BigDecimal.ZERO, BigDecimal::add);
			problems.add(I18NConstants.CHECK_NET__GROSS_CHARGES_EXPECTED_NET.fill(money(gross), money(settlement.charged()), money(settlement.expectedNet()),
				money(settlement.net())));
		}
	}

	private static void gross(List<ResKey> problems, Settlement settlement) {
		if (settlement.kind() != SettlementKind.SPLIT && settlement.kind() != SettlementKind.TRANSFER) {
			// Units that come or go without a trade have no value.
			units(settlement).forEach(units -> gross(problems, units));
		}
	}

	/** The units and their price give the gross amount, in the currency of the price. If the document does not state it in this one, there is nothing to compare. */
	private static void gross(List<ResKey> problems, Units units) {
		if (units.quantity() == null || units.price() == null || units.priceCurrency() == null || units.gross() == null) {
			return;
		}
		String traded = units.stated().get("originalCurrency") instanceof String other ? other : BankForm.CURRENCY;
		BigDecimal gross = units.stated().get("originalAmount") instanceof BigDecimal amount ? amount : units.gross();
		BigDecimal quantity = units.quantity();
		if (units.priceCurrency().equals(Units.PERCENT)) {
			quantity = quantity.divide(HUNDRED);
		} else if (units.priceCurrency().equals(BankForm.CURRENCY)) {
			gross = units.gross();
			traded = BankForm.CURRENCY;
		} else if (!units.priceCurrency().equals(traded)) {
			return;
		}
		BigDecimal product = quantity.multiply(units.price());
		BigDecimal tolerance = DocumentChecks.tolerance(quantity, units.price()).add(hasCents(traded) ? BigDecimal.ZERO : HALF);
		if (gross.abs().subtract(product.abs()).abs().compareTo(tolerance) > 0) {
			problems.add(I18NConstants.CHECK_GROSS__QUANTITY_PRICE_PRODUCT_GROSS.fill(number(units.quantity()), number(units.price()), money(product.abs()),
				money(gross.abs())));
		}
	}

	private static boolean hasCents(String currency) {
		try {
			return Currency.getInstance(currency).getDefaultFractionDigits() > 0;
		} catch (IllegalArgumentException ex) {
			// No currency anybody knows: no reason to be stricter than for the others.
			return true;
		}
	}

	private static ResKey money(BigDecimal amount) {
		return BankProblems.money(Cents.round(amount.doubleValue()));
	}

	private static ResKey number(BigDecimal number) {
		ResKey.Builder result = ResKey.builder();
		ResourcesModule.getInstance().getSupportedLocales().forEach(locale -> {
			NumberFormat format = NumberFormat.getInstance(locale);
			format.setMaximumFractionDigits(6);
			result.add(locale, format.format(number));
		});
		return result.build();
	}

}
