/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import junit.framework.TestCase;

import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting.Security;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Compares what is booked from what a parser has read with what is booked from the form it was written into. Every sample of a
 * shipped parser the tests read goes through here.
 */
public final class FormMapping {

	private FormMapping() {
		// Static utility.
	}

	/** The settlements of the form: what each is, its security, the units and the net amount. */
	public static List<String> settlements(ParseResult read) {
		return BankForm.of(read).settlements().stream()
			.map(settlement -> settlement.kind() + " " + settlement.units().security().isin() + " " + settlement.units().quantity() + " " + settlement.net()).toList();
	}

	/** The form as the page of a parser shows it, whatever is missing in it. */
	public static String shown(ParseResult read) {
		return BankForms.read(BankForms.preview(BankForm.of(read))).toString();
	}

	/** Makes the form of a result and a result of the form again. */
	public static ParseResult again(ParseResult read) {
		return BankForm.of(read).result();
	}

	/** The form of the document as the application reads it, for a comparison. */
	public static String form(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part == null ? null : BankForms.read(part).toString();
	}

	/** The result of a parser, after {@link #assertKept(ParseResult)}. */
	public static ParseResult kept(ParseResult read) {
		if (read != null) {
			assertKept(read);
		}
		return read;
	}

	/** Asserts that nothing the import uses gets lost, and that the form of a sample without a contradiction has none. */
	public static void assertKept(ParseResult read) {
		BankForm form = BankForm.of(read);
		if (form.type() == BankForm.Type.PLAIN) {
			TestCase.assertTrue(read.transactions().isEmpty() && read.snapshots().isEmpty());
			return;
		}
		ParseResult again = form.result();
		TestCase.assertEquals(read.kind(), again.kind());
		if (form.type() == BankForm.Type.ACCOUNT) {
			TestCase.assertEquals(lines(read), lines(again));
			TestCase.assertEquals(Coverage.of(read), form.coverage());
		} else {
			TestCase.assertEquals(BankImport.stated(read.account()), form.account());
			TestCase.assertEquals(transactions(read), transactions(again));
			TestCase.assertEquals(read.snapshots().stream().flatMap(snapshot -> snapshot.positions().stream()).toList(), form.positions());
		}
		TestCase.assertEquals("The form of the form is the same.", form.lines(), BankForm.of(again).lines());
		if (read.failedChecks().isEmpty()) {
			TestCase.assertEquals(read.documentType(), List.of(), FormChecks.problems(form));
		}
	}

	private static List<List<Object>> lines(ParseResult document) {
		return BankLine.of(document).stream().map(line -> list(line.key(), line.number(), line.day(), Long.valueOf(line.amount()), number(line.fee()),
			new TreeMap<>(stated(line.posting())))).toList();
	}

	private static List<List<Object>> transactions(ParseResult document) {
		List<List<Object>> result = new ArrayList<>();
		int index = 0;
		for (ProposedTransaction transaction : document.transactions()) {
			result.add(transaction(transaction, index++));
		}
		return result;
	}

	/** Everything SecurityImport takes from it. */
	private static List<Object> transaction(ProposedTransaction transaction, int index) {
		Security about = transaction.postings().stream().map(FormMapping::security).filter(Objects::nonNull).findFirst().orElse(null);
		Map<String, Object> parts = new LinkedHashMap<>();
		Map<String, Integer> numbers = new HashMap<>();
		BigDecimal money = null;
		LocalDate day = null;
		String iban = null;
		for (ProposedPosting posting : transaction.postings()) {
			if (posting.account() instanceof AccountRef.DepotPosition || posting.account() instanceof AccountRef.Category) {
				String role = posting.account() instanceof AccountRef.Category category ? BankForm.ChargeKind.of(category).name() : "SECURITY";
				boolean isPosition = role.equals("SECURITY");
				Security security = security(posting) == null ? about : security(posting);
				String key = posting.sourceLineHash() != null ? posting.sourceLineHash() : index + "/" + role + "/" + numbers.merge(role, Integer.valueOf(1), Integer::sum);
				boolean isMovement = isPosition && ("Split".equals(transaction.kind()) || "Transfer".equals(transaction.kind()) || posting.value().signum() == 0);
				parts.put(key, list(role, security, Cents.round(posting.value().doubleValue()), isPosition ? number(posting.amount()) : null,
					isMovement ? "Split".equals(transaction.kind()) ? "split" : "transfer" : null, posting.account() instanceof AccountRef.Category category ? category.label() : null,
					new TreeMap<>(stated(posting))));
			} else {
				money = money == null ? posting.value() : money.add(posting.value());
				day = posting.valueDate() == null ? posting.bookingDate() : posting.valueDate();
				iban = iban == null && posting.account() instanceof AccountRef.Iban account ? account.iban() : iban;
			}
		}
		return list(transaction.executedAt(), transaction.description(), transaction.postings().get(0).bankAttributes().get("bookingText"), money == null ? null : number(money), day, iban,
			new TreeMap<>(parts));
	}

	private static Security security(ProposedPosting posting) {
		return posting.account() instanceof AccountRef.DepotPosition position ? new Security(position.isin(), position.wkn(), position.name()) : posting.instrument();
	}

	private static Map<String, Object> stated(ProposedPosting posting) {
		Map<String, Object> result = new HashMap<>();
		posting.bankAttributes().forEach((name, value) -> {
			if (value != null) {
				result.put(name, value instanceof BigDecimal number ? number(number) : value);
			}
		});
		return result;
	}

	private static Double number(BigDecimal number) {
		return number == null ? null : Double.valueOf(number.doubleValue());
	}

	private static List<Object> list(Object... values) {
		return Arrays.asList(values);
	}

}
