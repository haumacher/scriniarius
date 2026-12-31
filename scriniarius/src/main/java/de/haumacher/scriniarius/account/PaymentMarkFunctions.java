/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.model.search.expr.config.operations.UsesSecurity;
import com.top_logic.model.util.TLModelUtil;

/**
 * Functions for TL-Script about the marks by which payments find their account ({@link PaymentMarks}), and about learning
 * one when a person assigns a payment.
 */
@ScriptPrefix("scriniarius")
public class PaymentMarkFunctions extends TLScriptFunctions {

	/**
	 * The dossiers whose account a payment belongs to by their marks, in the order of their paths.
	 *
	 * <p>
	 * The payee is compared with the correspondents of the marks, the purpose and the references of the bank with their
	 * numbers, and the purpose with what it has to contain or must not contain. As with documents, one mark of each dossier above has to fit, too, and the lowest dossier wins. An account of
	 * the same area whose IBAN the bank states as the other side needs no mark. If there is exactly one, a new payment is
	 * assigned there by itself; of several, a person chooses.
	 * </p>
	 *
	 * @param payment
	 *        The payment, whatever it is assigned to.
	 */
	@Label("Dossiers a payment belongs to")
	@SideEffectFree
	public static List<TLObject> paymentDossiers(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(payment, usesSecurity)) {
			return List.of();
		}
		return sorted(PaymentMarks.of(area(payment)).match(payment));
	}

	static List<TLObject> sorted(PaymentMarks.Match match) {
		return byPath(match.dossiers().keySet());
	}

	static List<TLObject> byPath(Collection<TLObject> dossiers) {
		return dossiers.stream().sorted((a, b) -> path(a).compareTo(path(b))).toList();
	}

	private static String path(TLObject dossier) {
		return String.valueOf(dossier.tValueByName("path"));
	}

	/**
	 * That the application has assigned a payment by itself, to which account and because of what. Nothing if a person has
	 * assigned it or if it is not assigned.
	 *
	 * @param payment
	 *        The payment.
	 */
	@Label("Why a payment was assigned by itself")
	@SideEffectFree
	public static ResKey assignedBecause(@Mandatory TLObject payment, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(payment, usesSecurity) || payment.tValueByName(AutomaticAssignment.BECAUSE) == null) {
			return null;
		}
		String accounts =
			Payments.assigned(payment).stream().map(posting -> MetaLabelProvider.INSTANCE.getLabel(Payments.account(posting))).collect(Collectors.joining(", "));
		TLObject invoice = (TLObject) payment.tValueByName(Payments.INVOICE);
		if (accounts.isEmpty()) {
			return null;
		}
		Object because = payment.tValueByName(AutomaticAssignment.BECAUSE);
		if (invoice == null && Payments.assigned(payment).size() > 1) {
			return I18NConstants.ASSIGNED_SPLIT__ACCOUNTS_REASON.fill(accounts, because);
		}
		if (invoice == null && because.equals(expectedReason(Payments.assigned(payment).get(0)))) {
			return I18NConstants.ASSIGNED_AS_EXPECTED__ACCOUNT_REASON.fill(accounts, because);
		}
		return Boolean.TRUE.equals(payment.tValueByName(AutomaticAssignment.BY_INVOICE)) && invoice != null
			? I18NConstants.ASSIGNED_BY_INVOICE__ACCOUNT_INVOICE_REASON.fill(accounts, MetaLabelProvider.INSTANCE.getLabel(invoice),
				payment.tValueByName(AutomaticAssignment.BECAUSE))
			: I18NConstants.ASSIGNED_BY_ITSELF__ACCOUNT_REASON.fill(accounts, payment.tValueByName(AutomaticAssignment.BECAUSE));
	}

	/** The reason of a payment that does not name the number of its contract: only the partner, and the amount. */
	private static Object expectedReason(TLObject posting) {
		TLObject contract = Contracts.contract(Payments.account(posting).tContainer());
		return contract == null || contract.tValueByName(Contracts.NUMBER) == null || Contracts.partner(contract) == null ? null
			: Contracts.partner(contract).tValueByName("name");
	}

	/**
	 * What a person who assigns payments to the account of a dossier is asked: whether such payments always go there.
	 *
	 * <p>
	 * The answer is a dictionary with what such payments can be known by: the proposed name of the payee as <code>text</code>, and
	 * the number of the <code>mandate</code> all of them were debited with. <code>recurring</code> tells whether further
	 * payments have this mandate: a shop gives each payment with a card a mandate of its own. If a dossier above keeps such
	 * payments away, there is only a <code>message</code> that says so. There is no answer where the question makes no sense: the
	 * payments have different payees and mandates or none, the dossier has no account or one of money somebody has, a mark of it
	 * fits already, or a payment is split. If the user agrees, call <code>scriniariusLearnMandate</code> or
	 * <code>scriniariusLearnPayee</code>.
	 * </p>
	 *
	 * @param payments
	 *        The payments, before they are assigned.
	 * @param dossier
	 *        The dossier with the account.
	 */
	@Label("Question whether such payments always belong to an account")
	@SideEffectFree
	public static Map<String, Object> payeeQuestion(@Mandatory Collection<TLObject> payments, @Mandatory TLObject dossier, @UsesSecurity boolean usesSecurity) {
		if (payments == null || payments.isEmpty() || BankFunctions.isHidden(dossier, usesSecurity)
			|| payments.stream().anyMatch(payment -> BankFunctions.isHidden(payment, usesSecurity))) {
			return null;
		}
		TLObject account = Payments.accountOf(dossier);
		if (account == null || account.tValueByName(BankRecords.IBAN) != null || Boolean.TRUE.equals(account.tValueByName("hasBalance"))) {
			return null;
		}
		TLObject area = area(dossier);
		if (payments.stream().anyMatch(payment -> area(payment) != area || isSplit(payment))) {
			return null;
		}
		String text = proposed(payments, area);
		List<Set<String>> mandates = payments.stream().map(PaymentInvoices::mandates).distinct().toList();
		String mandate = mandates.size() == 1 && mandates.get(0).size() == 1 ? mandates.get(0).iterator().next() : null;
		if (text == null && mandate == null) {
			return null;
		}
		PaymentMarks marks = PaymentMarks.of(area);
		if (payments.stream().allMatch(payment -> marks.isKnown(payment, dossier))) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		List<TLObject> blocking = marks.blocking(payments.iterator().next(), dossier);
		boolean isFree = blocking.isEmpty();
		result.put("text", isFree ? text : null);
		result.put("mandate", isFree ? mandate : null);
		result.put("recurring", Boolean.valueOf(isFree && mandate != null && isRecurring(mandate, payments)));
		result.put("message", isFree ? null : I18NConstants.PAYEE_BLOCKED__DOSSIER.fill(blocking.get(0).tValueByName("name")));
		return result;
	}

	/** The name all payees have in common, <code>null</code> if they differ or one has none. */
	private static String proposed(Collection<TLObject> payments, TLObject area) {
		Collection<List<String>> known = correspondents(area).values();
		String text = null;
		for (String payee : payments.stream().map(PaymentMarkFunctions::payee).collect(Collectors.toCollection(LinkedHashSet::new))) {
			String proposed = payee == null ? null : PayeeNames.propose(payee, known);
			if (proposed == null || text != null && !PayeeNames.isSame(text, proposed)) {
				return null;
			}
			text = text == null ? proposed : text;
		}
		return text;
	}

	/** Whether more than one payment of the accounts these come from was debited with the mandate. */
	private static boolean isRecurring(String mandate, Collection<TLObject> payments) {
		return payments.size() > 1 || PaymentInvoices.mandatesOfAccounts(payments.iterator().next()).stream().filter(mandate::equals).count() > 1;
	}

	/** Whether the payment is on more than one account besides, or would be if its open part was assigned. */
	private static boolean isSplit(TLObject payment) {
		int parts = Payments.assigned(payment).size();
		return parts > 1 || parts == 1 && Payments.open(payment) != 0;
	}

	/**
	 * What <code>scriniariusLearnPayee</code> would do, without changing anything.
	 *
	 * <p>
	 * A dictionary: <code>number</code>, how many other open payments would be assigned to the account of the dossier,
	 * <code>message</code>, that number in words, and <code>refusal</code>, why the name is not possible.
	 * </p>
	 *
	 * @param payments
	 *        The payments that are being assigned by hand. They are not counted, and the name has to fit them.
	 * @param dossier
	 *        The dossier with the account.
	 * @param text
	 *        The name of the payee.
	 * @param purpose
	 *        What the purpose has to contain, a text or a regular expression. Nothing for any purpose.
	 * @param notPurpose
	 *        What the purpose must not contain, a text or a regular expression.
	 */
	@Label("Effect of learning a payee")
	@SideEffectFree
	public static Map<String, Object> payeeEffect(@Mandatory Collection<TLObject> payments, @Mandatory TLObject dossier, @Mandatory String text,
		String purpose, String notPurpose, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity)) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("number", Double.valueOf(0));
		result.put("message", null);
		result.put("refusal", null);
		TLObject area = area(dossier);
		ResKey refusal = Stream.of(refusal(text), PurposeRule.problem(purpose), PurposeRule.problem(notPurpose)).filter(Objects::nonNull).findFirst().orElse(null);
		if (refusal != null) {
			result.put("refusal", refusal);
			return result;
		}
		TLObject correspondent = named(area, text);
		List<String> names = correspondent == null ? List.of(text) : PaymentMarks.names(correspondent);
		List<TLObject> chosen = payments == null ? List.of() : List.copyOf(payments);
		PurposeRule contains = PurposeRule.of(purpose);
		PurposeRule containsNot = PurposeRule.of(notPurpose);
		for (TLObject payment : chosen) {
			String payee = payee(payment);
			if (names.stream().noneMatch(name -> PayeeNames.occurs(name, payee))) {
				result.put("refusal", I18NConstants.ERROR_NOT_IN_PAYEE__TEXT_PAYEE.fill(text, payee));
				return result;
			}
			ResKey unfit = purposeRefusal(payment, contains, containsNot);
			if (unfit != null) {
				result.put("refusal", unfit);
				return result;
			}
		}
		return effect(result, PaymentMarks.of(area).with(dossier, null, names, contains, containsNot), chosen, dossier, contains, containsNot);
	}

	/**
	 * What <code>scriniariusLearnMandate</code> would do, without changing anything. The answer is that of
	 * <code>scriniariusPayeeEffect</code>.
	 *
	 * @param payments
	 *        The payments that are being assigned by hand. They are not counted.
	 * @param dossier
	 *        The dossier with the account.
	 * @param mandate
	 *        The number of the mandate, as the bank states it.
	 * @param purpose
	 *        What the purpose has to contain, a text or a regular expression. Nothing for any purpose.
	 * @param notPurpose
	 *        What the purpose must not contain, a text or a regular expression.
	 */
	@Label("Effect of learning a mandate")
	@SideEffectFree
	public static Map<String, Object> mandateEffect(@Mandatory Collection<TLObject> payments, @Mandatory TLObject dossier, @Mandatory String mandate,
		String purpose, String notPurpose, @UsesSecurity boolean usesSecurity) {
		if (BankFunctions.isHidden(dossier, usesSecurity) || mandate == null) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("number", Double.valueOf(0));
		result.put("message", null);
		result.put("refusal", null);
		PurposeRule contains = PurposeRule.of(purpose);
		PurposeRule containsNot = PurposeRule.of(notPurpose);
		List<TLObject> chosen = payments == null ? List.of() : List.copyOf(payments);
		ResKey refusal = Stream.concat(Stream.of(PurposeRule.problem(purpose), PurposeRule.problem(notPurpose)),
			chosen.stream().map(payment -> purposeRefusal(payment, contains, containsNot))).filter(Objects::nonNull).findFirst().orElse(null);
		if (refusal != null) {
			result.put("refusal", refusal);
			return result;
		}
		return effect(result, PaymentMarks.of(area(dossier)).with(dossier, mandate, null, contains, containsNot), chosen, dossier, contains, containsNot);
	}

	/** Why the payment itself has not the purpose the mark asks for. */
	private static ResKey purposeRefusal(TLObject payment, PurposeRule contains, PurposeRule containsNot) {
		String stated = Objects.requireNonNullElse((String) payment.tValueByName(BankRecords.PURPOSE), "");
		if (contains != null && !contains.isIn(stated) && !contains.isTooSlow()) {
			return I18NConstants.ERROR_NOT_IN_PURPOSE__TEXT_PURPOSE.fill(contains.toString(), stated);
		}
		return containsNot != null && !containsNot.isNotIn(stated) && !containsNot.isTooSlow()
			? I18NConstants.ERROR_IN_PURPOSE__TEXT_PURPOSE.fill(containsNot.toString(), stated) : null;
	}

	/** Counts the open payments the marks would assign to the dossier, besides those that are chosen. */
	private static Map<String, Object> effect(Map<String, Object> result, PaymentMarks marks, List<TLObject> chosen, TLObject dossier, PurposeRule contains,
		PurposeRule containsNot) {
		TLObject area = area(dossier);
		int number = 0;
		int unclear = 0;
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> open = Payments.allOpen();
			MetaElementUtil.preloadAttribute(context, open, Payments.AREA);
			open = open.stream().filter(payment -> area(payment) == area && !chosen.contains(payment)).toList();
			PaymentMarks.preload(context, open);
			for (TLObject payment : open) {
				if (AutomaticAssignment.isWaiting(payment)) {
					PaymentMarks.Match match = marks.match(payment);
					if (match.dossier() == dossier) {
						number++;
					} else if (match.dossiers().containsKey(dossier)) {
						unclear++;
					}
				}
			}
		}
		for (PurposeRule rule : Arrays.asList(contains, containsNot)) {
			if (rule != null && rule.isTooSlow()) {
				result.put("refusal", I18NConstants.ERROR_EXPRESSION_TOO_SLOW__TEXT.fill(rule.toString()));
				return result;
			}
		}
		result.put("number", Double.valueOf(number));
		result.put("message", unclear == 0 ? fitting(number) : I18NConstants.PAYEE_UNCLEAR__FITTING_NUMBER.fill(fitting(number), Integer.valueOf(unclear)));
		return result;
	}

	private static ResKey fitting(int number) {
		return switch (number) {
			case 0 -> I18NConstants.PAYEE_FITS_NONE;
			case 1 -> I18NConstants.PAYEE_FITS_ONE;
			default -> I18NConstants.PAYEE_FITS__NUMBER.fill(Integer.valueOf(number));
		};
	}

	/**
	 * Why a text cannot be the name of a payee, or nothing.
	 *
	 * @param text
	 *        The name.
	 */
	@Label("Why a name of a payee is not possible")
	@SideEffectFree
	public static ResKey payeeRefusal(@Mandatory String text) {
		return refusal(text);
	}

	private static ResKey refusal(String text) {
		return text == null || PayeeNames.letters(text) < PayeeNames.MIN_LETTERS ? I18NConstants.ERROR_PAYEE_TOO_SHORT : null;
	}

	/**
	 * The correspondent of an area with this name or further name. The legal form, case, accents and punctuation do not
	 * matter. Nothing if there is none.
	 *
	 * @param area
	 *        The area.
	 * @param name
	 *        The name.
	 */
	@Label("Correspondent a payee is")
	@SideEffectFree
	public static TLObject payeeCorrespondent(@Mandatory TLObject area, @Mandatory String name, @UsesSecurity boolean usesSecurity) {
		return BankFunctions.isHidden(area, usesSecurity) || name == null ? null : named(area, name);
	}

	private static TLObject named(TLObject area, String name) {
		Map<TLObject, List<String>> correspondents = correspondents(area);
		TLObject result = first(correspondents, other -> other.strip().equalsIgnoreCase(name.strip()));
		return result == null ? first(correspondents, other -> PayeeNames.isSame(other, name)) : result;
	}

	private static TLObject first(Map<TLObject, List<String>> correspondents, Predicate<String> isNamed) {
		return correspondents.entrySet().stream().filter(entry -> entry.getValue().stream().anyMatch(isNamed)).map(Map.Entry::getKey).findFirst().orElse(null);
	}

	/** The correspondents of the area with their names. */
	static Map<TLObject, List<String>> correspondents(TLObject area) {
		List<TLObject> correspondents = Payments.objects(area.tReferers((TLReference) TLModelUtil.resolveQualifiedName("scriniarius:Correspondent#area")));
		Map<TLObject, List<String>> result = new LinkedHashMap<>();
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, correspondents, "otherNames");
			correspondents.forEach(correspondent -> result.put(correspondent, PaymentMarks.names(correspondent)));
		}
		return result;
	}

	private static TLObject area(TLObject object) {
		return (TLObject) object.tValueByName(Payments.AREA);
	}

	private static String payee(TLObject payment) {
		return (String) payment.tValueByName(BankRecords.PAYEE);
	}

}
