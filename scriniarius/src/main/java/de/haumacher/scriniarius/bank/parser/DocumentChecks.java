/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.haumacher.scriniarius.bank.parser.PageText.TextRun;
import de.haumacher.scriniarius.bank.parser.result.AccountRef;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshot;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * The checks the application makes of every result of a parser script, whatever the script checks on
 * its own.
 *
 * <p>
 * A script states its own checks, therefore a script that is wrong may state checks that are wrong,
 * too. These checks compare the result with the document without knowing its layout: a number that is
 * to be booked or compared must be printed in the document or follow from printed ones, identifiers
 * must have valid check digits, and what a snapshot and a balance per line state must add up.
 * </p>
 *
 * <p>
 * Only failures are reported. Pure functions, no access to the books.
 * </p>
 */
public final class DocumentChecks {

	/** Every number to book or to compare is printed or follows from printed ones. */
	public static final String NUMBERS = "application: numbers are printed in the document";

	/** The check digits of ISIN and IBAN, and the form of a depot number. */
	public static final String IDENTIFIERS = "application: identifiers are valid";

	/** A number, possibly printed in groups, without any other text of its line. */
	private static final Pattern DEPOT = Pattern.compile("\\p{L}{0,4}\\d+(?:[ /-]?\\d+)*");

	/** Quantity, price, value and total of a snapshot. */
	public static final String SNAPSHOTS = "application: positions add up";

	/** The balance per line follows from the amounts. */
	public static final String BALANCES = "application: balances follow from the amounts";

	private static final BigDecimal CENT = new BigDecimal("0.01");

	private static final BigDecimal HALF_CENT = new BigDecimal("0.005");

	/** A sequence of digits and separators that is no part of a word or a longer sequence. */
	private static final Pattern TOKEN = Pattern.compile("(?<![\\p{L}\\d.,])\\d[\\d.,]*");

	private static final Pattern GERMAN = Pattern.compile("(?:\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,\\d+)?");

	private static final Pattern ENGLISH = Pattern.compile("(?:\\d{1,3}(?:,\\d{3})+|\\d+)\\.\\d+");

	private DocumentChecks() {
		// Static functions only.
	}

	/**
	 * The checks the given result fails.
	 *
	 * @param document
	 *        The document the result was read from.
	 * @param result
	 *        The result of a parser script.
	 * @return One entry per failed check, empty if the result passes all.
	 */
	public static List<CheckResult> failures(DocumentText document, ParseResult result) {
		List<CheckResult> failures = new ArrayList<>();
		add(failures, NUMBERS, numbers(printed(document), result));
		add(failures, IDENTIFIERS, identifiers(result));
		failures.addAll(contradictions(result));
		return failures;
	}

	/**
	 * The checks that need no document, since they only compare what the result says with itself.
	 *
	 * @param result
	 *        What was read, whoever has read it.
	 * @return One entry per failed check, empty if the result passes all.
	 */
	public static List<CheckResult> contradictions(ParseResult result) {
		List<CheckResult> failures = new ArrayList<>();
		add(failures, SNAPSHOTS, snapshots(result));
		add(failures, BALANCES, balances(result));
		return failures;
	}

	/** What a value may differ from the product of a number of units and a price, which is printed with two decimals at least. */
	public static BigDecimal tolerance(BigDecimal quantity) {
		return CENT.add(quantity.abs().multiply(HALF_CENT));
	}

	private static void add(List<CheckResult> failures, String name, Set<String> problems) {
		if (!problems.isEmpty()) {
			failures.add(new CheckResult(name, false, String.join("; ", problems)));
		}
	}

	/**
	 * The absolute values of all numbers printed in the document.
	 */
	static Set<BigDecimal> printed(DocumentText document) {
		Set<BigDecimal> result = new HashSet<>();
		if (document.isPdf()) {
			for (PageText page : document.pages()) {
				for (TextRun run : page.runs()) {
					collect(result, run.text());
				}
			}
		} else {
			// Digits and separators are the same bytes in all charsets of text files.
			collect(result, document.findText("ISO-8859-1"));
		}
		return result;
	}

	private static void collect(Set<BigDecimal> result, String text) {
		Matcher matcher = TOKEN.matcher(text);
		while (matcher.find()) {
			String token = matcher.group().replaceAll("[.,]+$", "");
			if (GERMAN.matcher(token).matches()) {
				result.add(key(new BigDecimal(token.replace(".", "").replace(',', '.'))));
			} else if (ENGLISH.matcher(token).matches()) {
				result.add(key(new BigDecimal(token.replace(",", ""))));
			}
		}
	}

	private static BigDecimal key(BigDecimal number) {
		return number.signum() == 0 ? BigDecimal.ZERO : number.abs().stripTrailingZeros();
	}

	/** Whether the number is printed; none and zero state nothing. */
	private static boolean known(Set<BigDecimal> printed, BigDecimal number) {
		return number == null || number.signum() == 0 || printed.contains(key(number));
	}

	private static Set<String> numbers(Set<BigDecimal> printed, ParseResult result) {
		Set<String> problems = new LinkedHashSet<>();
		for (ProposedTransaction transaction : result.transactions()) {
			numbers(problems, printed, transaction);
		}
		for (ProposedSnapshot snapshot : result.snapshots()) {
			check(problems, printed, "total value", snapshot.totalValue());
			for (ProposedSnapshotPosition position : snapshot.positions()) {
				check(problems, printed, "quantity of " + position.isin(), position.quantity());
				check(problems, printed, "value of " + position.isin(), position.value());
				check(problems, printed, "cost of " + position.isin(), position.costValue());
				// A price converted to EUR is not printed, but it gives the value.
				if (position.value() == null) {
					check(problems, printed, "price of " + position.isin(), position.price());
				}
			}
		}
		return problems;
	}

	private static void check(Set<String> problems, Set<BigDecimal> printed, String what, BigDecimal number) {
		if (!known(printed, number)) {
			problems.add(what + " " + number.toPlainString() + " is not printed in the document");
		}
	}

	private static void numbers(Set<String> problems, Set<BigDecimal> printed, ProposedTransaction transaction) {
		Set<BigDecimal> known = new HashSet<>(printed);
		// What a printed exchange rate makes of a printed number.
		for (ProposedPosting posting : transaction.postings()) {
			if (posting.bankAttributes().get("exchangeRate") instanceof BigDecimal rate && rate.signum() != 0
				&& known(printed, rate)) {
				for (BigDecimal number : printed) {
					known.add(key(number.divide(rate.abs(), 2, RoundingMode.HALF_UP)));
				}
			}
		}

		List<ProposedPosting> derived = new ArrayList<>();
		for (ProposedPosting posting : transaction.postings()) {
			if (!known(known, posting.value())) {
				derived.add(posting);
			}
			if (posting.amount().compareTo(posting.value()) != 0) {
				check(problems, known, "amount", posting.amount());
			}
			check(problems, known, "stated balance", number(posting, "statedBalance"));
			check(problems, known, "stated gain", number(posting, "statedGain"));
			check(problems, known, "original amount", number(posting, "originalAmount"));
		}

		// One value may be what the printed ones leave over: it closes a balanced transaction, or it
		// is the part (a fee) between two printed numbers of an incomplete one.
		boolean follows = derived.size() == 1 && transaction.postings().size() > 1
			&& (transaction.balanced() || known(printed, transaction.valueSum()));
		if (!follows) {
			for (ProposedPosting posting : derived) {
				check(problems, known, "value", posting.value());
			}
		}
	}

	private static BigDecimal number(ProposedPosting posting, String attribute) {
		return (BigDecimal) posting.bankAttributes().get(attribute);
	}

	private static Set<String> identifiers(ParseResult result) {
		Set<String> problems = new LinkedHashSet<>();
		identifier(problems, result.account());
		for (ProposedTransaction transaction : result.transactions()) {
			for (ProposedPosting posting : transaction.postings()) {
				identifier(problems, posting.account());
				if (posting.instrument() != null) {
					isin(problems, posting.instrument().isin());
				}
			}
		}
		for (ProposedSnapshot snapshot : result.snapshots()) {
			identifier(problems, snapshot.account());
			for (ProposedSnapshotPosition position : snapshot.positions()) {
				isin(problems, position.isin());
			}
		}
		return problems;
	}

	private static void identifier(Set<String> problems, AccountRef account) {
		if (account instanceof AccountRef.Depot depot) {
			depot(problems, depot.depot());
		} else if (account instanceof AccountRef.DepotPosition position) {
			depot(problems, position.depot());
			isin(problems, position.isin());
		} else if (account instanceof AccountRef.Iban iban && !ValueParsers.ibanValid(iban.iban())) {
			problems.add("IBAN " + iban.iban() + " is not valid");
		}
	}

	private static void depot(Set<String> problems, String depot) {
		if (!DEPOT.matcher(depot.strip()).matches()) {
			problems.add("depot number '" + depot + "' is not a number");
		}
	}

	private static void isin(Set<String> problems, String isin) {
		if (isin != null && !ValueParsers.isinValid(isin)) {
			problems.add("ISIN " + isin + " is not valid");
		}
	}

	private static Set<String> snapshots(ParseResult result) {
		Set<String> problems = new LinkedHashSet<>();
		for (ProposedSnapshot snapshot : result.snapshots()) {
			BigDecimal sum = BigDecimal.ZERO;
			boolean complete = !snapshot.positions().isEmpty();
			for (ProposedSnapshotPosition position : snapshot.positions()) {
				if (position.value() == null) {
					complete = false;
					continue;
				}
				sum = sum.add(position.value());
				if (position.price() != null) {
					BigDecimal product = position.quantity().multiply(position.price());
					if (product.subtract(position.value()).abs().compareTo(tolerance(position.quantity())) > 0) {
						problems.add(position.isin() + ": quantity * price = " + text(product) + ", value = "
							+ text(position.value()));
					}
				}
			}
			if (complete && snapshot.totalValue() != null) {
				BigDecimal tolerance = CENT.add(HALF_CENT.multiply(BigDecimal.valueOf(snapshot.positions().size())));
				if (sum.subtract(snapshot.totalValue()).abs().compareTo(tolerance) > 0) {
					problems.add("sum of the positions = " + text(sum) + ", total value = " + text(snapshot.totalValue()));
				}
			}
		}
		return problems;
	}

	private static Set<String> balances(ParseResult result) {
		Map<AccountRef, List<ProposedPosting>> lines = new LinkedHashMap<>();
		for (ProposedTransaction transaction : result.transactions()) {
			for (ProposedPosting posting : transaction.postings()) {
				if (posting.sourceLine() != null && number(posting, "statedBalance") != null) {
					lines.computeIfAbsent(posting.account(), account -> new ArrayList<>()).add(posting);
				}
			}
		}
		Set<String> problems = new LinkedHashSet<>();
		for (List<ProposedPosting> postings : lines.values()) {
			postings.sort(Comparator.comparing(ProposedPosting::sourceLine));
			for (int n = 1; n < postings.size(); n++) {
				ProposedPosting before = postings.get(n - 1);
				ProposedPosting line = postings.get(n);
				// A line in between that is not booked may have changed the balance.
				if (line.sourceLine().intValue() != before.sourceLine().intValue() + 1) {
					continue;
				}
				BigDecimal expected = number(before, "statedBalance").add(line.amount());
				if (expected.subtract(number(line, "statedBalance")).abs().compareTo(HALF_CENT) > 0) {
					problems.add("line " + line.sourceLine() + ": balance " + text(number(line, "statedBalance"))
						+ ", expected " + text(expected));
				}
			}
		}
		return problems;
	}

	private static String text(BigDecimal number) {
		return number.setScale(2, RoundingMode.HALF_UP).toPlainString();
	}
}
