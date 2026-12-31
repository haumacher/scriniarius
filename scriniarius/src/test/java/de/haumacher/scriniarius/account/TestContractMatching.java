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

/** How a payment is split over the contracts it is for ({@link ContractMatching}), without a database. */
public class TestContractMatching extends TestCase {

	/** A contract as "A 100 05-12": 100 due on May 12, or "A -" without a day. */
	private static Contract<String> contract(String text) {
		String[] words = text.split(" ");
		return new Contract<>(words[0],
			words[1].equals("-") ? null : new Due(LocalDate.parse("2025-" + words[2]), Cents.of(Double.parseDouble(words[1])), Interval.MONTHLY));
	}

	private static void assertDecided(String expected, String payment, String contracts) {
		String[] words = payment.split(" ");
		Decision<String> decision = ContractMatching.decide(LocalDate.parse("2025-" + words[1]), Cents.of(Double.parseDouble(words[0])),
			Stream.of(contracts.split(", ")).map(TestContractMatching::contract).toList());
		assertEquals(payment + " with " + contracts, expected,
			Stream.concat(Stream.of(decision.fits() ? "FITS" : decision.isQuestion() ? "DIFFERS" : "NONE"), decision.contracts().stream().map(Contract::object))
				.collect(Collectors.joining(" ")));
	}

	/** Exactly what those that are due expect together. */
	public void testFits() {
		assertDecided("FITS A B", "160 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("FITS A B C", "185 01-10", "A 100 01-10, B 60 01-10, C 25 01-10");
		// The annual one is named each time, but it is paid already, or its day is over.
		assertDecided("FITS A B", "160 02-10", "A 100 02-10, B 60 02-10, C -");
		assertDecided("FITS A B", "160 02-10", "A 100 02-10, B 60 02-10, C 25 01-10");
		// Not all days are the same, and the debit is before the first of the month.
		assertDecided("FITS A B", "160 02-10", "A 100 02-01, B 60 02-15");
		assertDecided("FITS A B", "160 01-28", "A 100 02-01, B 60 02-01");
		// Only one of them is due.
		assertDecided("FITS A", "100 02-10", "A 100 02-10, B -");
		// Cents add up.
		assertDecided("FITS A B C", "0.60 02-10", "A 0.10 02-10, B 0.20 02-10, C 0.30 02-10");
	}

	/** Any other amount: a person splits it, also if it is just what some of them expect. */
	public void testDiffers() {
		assertDecided("DIFFERS A B C", "190 01-10", "A 100 01-10, B 60 01-10, C 25 01-10");
		assertDecided("DIFFERS A B", "150 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("DIFFERS A B", "1000 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("DIFFERS A B", "100 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("DIFFERS A B", "185 02-10", "A 100 02-10, B 60 02-10, C 25 01-10");
		assertDecided("DIFFERS A", "15 02-10", "A 10 02-10, B -");
		// 160 less 12.50 that is given back.
		assertDecided("DIFFERS A B", "147.50 02-10", "A 100 02-10, B 60 02-10");
	}

	/** None of them is due, or money came in. */
	public void testNothingDue() {
		assertDecided("NONE", "160 02-10", "A -, B -");
		assertDecided("NONE", "160 02-10", "A 100 01-10, B 60 01-10");
		assertDecided("NONE", "-160 02-10", "A 100 02-10, B 60 02-10");
		assertDecided("NONE", "0 02-10", "A 100 02-10, B 60 02-10");
	}

}
