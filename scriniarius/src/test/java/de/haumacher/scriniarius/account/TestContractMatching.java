/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.ContractMatching.Contract;
import de.haumacher.scriniarius.account.ContractMatching.Decision;
import de.haumacher.scriniarius.account.PaymentPlan.Due;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;

/** Which contracts a payment is for ({@link ContractMatching}), without a database. */
public class TestContractMatching extends TestCase {

	/** A contract as "A! 100 05-12": named, with 100 due on May 12, or "A -" without a day. */
	private static Contract<String> contract(String text) {
		String[] words = text.split(" ");
		String name = words[0].replace("!", "");
		return new Contract<>(name, words[0].endsWith("!"),
			words[1].equals("-") ? null : new Due(LocalDate.parse("2025-" + words[2]), Cents.of(Double.parseDouble(words[1])), Interval.MONTHLY));
	}

	private static void assertDecided(String expected, String payment, String contracts) {
		String[] words = payment.split(" ");
		Decision<String> decision = ContractMatching.decide(LocalDate.parse("2025-" + words[1]), Cents.of(Double.parseDouble(words[0])),
			contracts.isEmpty() ? List.of() : Stream.of(contracts.split(", ")).map(TestContractMatching::contract).toList());
		assertEquals(payment + " with " + contracts, expected,
			Stream.concat(Stream.of(decision.kind().name()), decision.contracts().stream().map(Contract::object).sorted()).collect(Collectors.joining(" ")));
	}

	/** Several are named. */
	public void testNamed() {
		assertDecided("FITS A B", "160 02-10", "A! 100 02-10, B! 60 02-10");
		assertDecided("FITS A B", "160 02-10", "A! 100 02-10, B! 60 02-10, C 25 01-10");
		assertDecided("FITS A B C", "185 01-10", "A! 100 01-10, B! 60 01-10, C! 25 01-10");
		// The annual one is named each time, but it is paid already, or its day is over.
		assertDecided("FITS A B", "160 02-10", "A! 100 02-10, B! 60 02-10, C! -");
		assertDecided("FITS A B", "160 02-10", "A! 100 02-10, B! 60 02-10, C! 25 01-10");
		// A month late, it is paid with them.
		assertDecided("FITS A B C", "185 02-10", "A! 100 02-10, B! 60 02-10, C! 25 01-10");
		// Not all days are the same, and the debit is before the first of the month.
		assertDecided("FITS A B", "160 02-10", "A! 100 02-01, B! 60 02-15");
		assertDecided("FITS A B", "160 01-28", "A! 100 02-01, B! 60 02-01");
		// Only one of those that are named is due.
		assertDecided("FITS A", "100 02-10", "A! 100 02-10, B! -");
		// Other amounts.
		assertDecided("DIFFERS A B C", "190 01-10", "A! 100 01-10, B! 60 01-10, C! 25 01-10");
		assertDecided("DIFFERS A B", "150 02-10", "A! 100 02-10, B! 60 02-10");
		assertDecided("DIFFERS A B", "1000 02-10", "A! 100 02-10, B! 60 02-10");
		// One of them is what was paid. The other one is named, too, so it is asked for.
		assertDecided("DIFFERS A B", "100 02-10", "A! 100 02-10, B! 60 02-10");
		// None of them is due.
		assertDecided("NONE", "160 02-10", "A! -, B! -");
	}

	/** One that is due is not named. */
	public void testUnnamed() {
		assertDecided("UNNAMED A B C", "185 01-10", "A! 100 01-10, B! 60 01-10, C 25 01-10");
		assertDecided("UNNAMED A B", "160 02-10", "A! 100 02-10, B 60 02-10");
		// With one of two others, nobody knows which.
		assertDecided("SEVERAL A B", "185 01-10", "A! 100 01-10, B! 60 01-10, C 25 01-10, D 25 01-10");
		assertDecided("DIFFERS A B", "187 01-10", "A! 100 01-10, B! 60 01-10, C 25 01-10");
	}

	/** One is named: it gets the payment by its mark, whatever the amount. */
	public void testOneNamed() {
		assertDecided("FITS A", "100 02-10", "A! 100 02-10, B 60 02-10");
		assertDecided("FITS A", "100 02-10", "A! 100 02-10, B 100 02-10");
		assertDecided("NONE", "102 02-10", "A! 100 02-10, B 60 02-10");
		assertDecided("NONE", "60 02-10", "A! 100 02-10, B 60 02-10");
		assertDecided("NONE", "60 02-10", "A! -, B 60 02-10");
	}

	/** None is named. */
	public void testNoneNamed() {
		assertDecided("FITS A B", "160 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("FITS B", "60 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("FITS A", "100 02-10", "A 100 02-10");
		// The annual one does not count unless the amount says so.
		assertDecided("FITS A B", "160 02-10", "A 100 02-10, B 60 02-10, C 25 01-10");
		assertDecided("FITS A B C", "185 02-10", "A 100 02-10, B 60 02-10, C 25 01-10");
		assertDecided("FITS C", "25 02-10", "A 100 02-10, B 60 02-10, C 25 01-10");
		// The same amount twice.
		assertDecided("ONE_OF A B", "100 02-10", "A 100 02-10, B 100 02-10");
		assertDecided("FITS A B", "200 02-10", "A 100 02-10, B 100 02-10");
		// All with one of two annual ones.
		assertDecided("SEVERAL A B", "185 02-10", "A 100 02-10, B 60 02-10, C 25 01-10, D 25 01-10");
		assertDecided("DIFFERS A B", "165 02-10", "A 100 02-10, B 60 02-10");
		// Something else.
		assertDecided("NONE", "19.90 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("NONE", "500 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("NONE", "102 02-10", "A 100 02-10");
		assertDecided("NONE", "160 02-10", "A -, B -");
		assertDecided("NONE", "160 02-10", "");
	}

	/** Money that came in, also with a payment that contains a refund. */
	public void testRefund() {
		assertDecided("NONE", "-160 02-10", "A! 100 02-10, B! 60 02-10");
		assertDecided("NONE", "0 02-10", "A! 100 02-10, B! 60 02-10");
		// 160 less 12.50 that is given back.
		assertDecided("DIFFERS A B", "147.50 02-10", "A! 100 02-10, B! 60 02-10");
	}

	/** Cents add up, and many contracts do not take forever. */
	public void testSums() {
		assertDecided("FITS A B C", "0.60 02-10", "A! 0.10 02-10, B! 0.20 02-10, C! 0.30 02-10");
		assertDecided("DIFFERS A", "15 02-10", "A! 10 02-10, B! -");
		String many = Stream.iterate(1, i -> i + 1).limit(40).map(i -> "C" + i + " 10 01-10").collect(Collectors.joining(", "));
		assertDecided("DIFFERS A B", "210 02-10", "A! 100 02-10, B! 60 02-10, " + many);
	}

}
