/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.ContractLetters.Answer;
import de.haumacher.scriniarius.account.ContractLetters.Contract;
import de.haumacher.scriniarius.account.ContractLetters.Letter;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;
import de.haumacher.scriniarius.account.PaymentPlan.Step;

/** What letters say about contracts ({@link ContractLetters}), without a database. */
public class TestContractLetters extends TestCase {

	private static final LocalDate TODAY = LocalDate.parse("2025-06-20");

	private static LocalDate day(String text) {
		return LocalDate.parse("20" + text);
	}

	/**
	 * A letter of the partner P as "a 25-06-10 #12 97 monthly from:25-07-01 end:25-12-31 in:X settled": what is missing is not stated.
	 * With "of:Q", it is of another partner.
	 */
	private static Letter<String> letter(String text) {
		String[] words = text.split(" ");
		String number = null;
		String partner = "P";
		Long cents = null;
		String currency = "EUR";
		Interval interval = null;
		LocalDate from = null;
		LocalDate end = null;
		List<String> dossiers = new ArrayList<>();
		Answer answer = Answer.NONE;
		for (String word : List.of(words).subList(2, words.length)) {
			String value = word.substring(word.indexOf(':') + 1);
			if (word.startsWith("#")) {
				number = word.substring(1);
			} else if (word.startsWith("of:")) {
				partner = value.isEmpty() ? null : value;
			} else if (word.startsWith("from:")) {
				from = day(value);
			} else if (word.startsWith("end:")) {
				end = day(value);
			} else if (word.startsWith("in:")) {
				dossiers.add(value);
			} else if (word.equals("CHF")) {
				currency = word;
			} else if (word.equals("settled") || word.equals("declined")) {
				answer = Answer.valueOf(word.toUpperCase());
			} else if (Character.isDigit(word.charAt(0))) {
				cents = Long.valueOf(Cents.of(Double.parseDouble(word)));
			} else {
				interval = Interval.named(word);
			}
		}
		return new Letter<>(words[0], day(words[1]), partner, number, cents, currency, interval, from, end, dossiers, answer);
	}

	/** A contract of the partner P as "X #12 25-01-03 95 monthly, 25-04-03 96 monthly end:25-12-31". */
	private static Contract<String> contract(String text) {
		List<Step> steps = new ArrayList<>();
		LocalDate end = null;
		String[] words = text.replace(",", "").split(" ");
		for (int n = 2; n < words.length; n++) {
			if (words[n].startsWith("end:")) {
				end = day(words[n].substring(4));
			} else {
				steps.add(new Step(day(words[n]), Cents.of(Double.parseDouble(words[n + 1])), Interval.named(words[n + 2])));
				n += 2;
			}
		}
		return new Contract<>(words[0], "P", words[1].equals("-") ? null : words[1].substring(1), "EUR", new PaymentPlan(steps, end));
	}

	private static List<String> split(String text) {
		return text.isEmpty() ? List.of() : List.of(text.split(" / "));
	}

	private static ContractLetters<String> compare(String letters, String contracts) {
		return new ContractLetters<>(split(letters).stream().map(TestContractLetters::letter).toList(), split(contracts).stream().map(TestContractLetters::contract).toList());
	}

	/** Expects contracts to be entered as "a,b #12 95 end:...": the letters, the values of the first. */
	private static void assertMissing(String expected, String letters, String contracts) {
		assertEquals(letters + " with " + contracts, expected, compare(letters, contracts).missing(TODAY).stream()
			.map(missing -> Stream.of(String.join(",", missing.letters()), missing.number() == null ? null : "#" + missing.number(), number(missing.letter().cents()),
				missing.end() == null ? null : "end:" + missing.end().toString().substring(2)).filter(Objects::nonNull).collect(Collectors.joining(" ")))
			.collect(Collectors.joining(" / ")));
	}

	/** Expects changes as "X 25-07-03 97 monthly not 95 end:25-12-31 by a,b". */
	private static void assertChange(String expected, String letters, String contracts) {
		assertEquals(letters + " with " + contracts, expected, compare(letters, contracts).changes().entrySet().stream()
			.map(entry -> Stream.of(entry.getKey(), entry.getValue().due() == null ? null
				: entry.getValue().due().day().toString().substring(2) + " " + number(entry.getValue().due().cents()) + " " + entry.getValue().due().interval().modelName() + " not "
					+ number(entry.getValue().planned().cents()),
				entry.getValue().end() == null ? null : "end:" + entry.getValue().end().toString().substring(2), "by " + String.join(",", entry.getValue().letters()))
				.filter(Objects::nonNull).collect(Collectors.joining(" ")))
			.collect(Collectors.joining(" / ")));
	}

	private static String number(long cents) {
		return cents % 100 == 0 ? String.valueOf(cents / 100) : String.valueOf(Cents.toAmount(cents));
	}

	private static final String CONTRACT = "X #12 25-01-03 95 monthly";

	public void testMissing() {
		assertMissing("a #12 95", "a 25-06-10 #12 95 monthly", "");
		assertMissing("a 95", "a 25-06-10 95 monthly", "");
		// Not enough to enter a contract.
		assertMissing("", "a 25-06-10 #12", "");
		assertMissing("", "a 25-06-10 #12 95", "");
		assertMissing("", "a 25-06-10 #12 95 monthly of:", "");
		// The number of another contract, also written differently.
		assertMissing("a #13 95", "a 25-06-10 #13 95 monthly", CONTRACT);
		assertMissing("", "a 25-06-10 #A-1.2/3 95 monthly", "X #a123 25-01-03 95 monthly");
		// The contract has no number: the letter is about it.
		assertMissing("", "a 25-06-10 #12 95 monthly", "X - 25-01-03 95 monthly");
		// Of two contracts, nobody knows which.
		assertMissing("", "a 25-06-10 95 monthly", CONTRACT + " / Y #13 25-01-03 60 monthly");
		assertMissing("", "a 25-06-10 95 monthly", CONTRACT);
		assertMissing("a #12 95", "a 25-06-10 #12 95 monthly of:Q", CONTRACT);
	}

	public void testSeveralLetters() {
		// The newest holds, whichever came first.
		assertMissing("b,a #12 97", "a 25-05-10 #12 95 monthly / b 25-06-10 #12 97 monthly", "");
		assertMissing("b,a #12 97", "b 25-06-10 #12 97 monthly / a 25-05-10 #12 95 monthly", "");
		// Of the same day, the last one.
		assertMissing("b,a #12 97", "b 25-06-10 #12 97 monthly / a 25-06-10 #12 95 monthly", "");
		// The newest says nothing about the amount.
		assertMissing("b,a #12 95", "a 25-05-10 #12 95 monthly / b 25-06-10 #12", "");
		// One without number is about the only one there is.
		assertMissing("b,a #12 97", "a 25-05-10 #12 95 monthly / b 25-06-10 97 monthly", "");
		assertMissing("b #13 60 / a #12 95", "a 25-05-10 #12 95 monthly / b 25-06-01 #13 60 monthly / c 25-06-10 97 monthly", "");
	}

	public void testNotWanted() {
		assertMissing("", "a 25-05-10 #12 95 monthly declined / b 25-06-10 #12 97 monthly", "");
		assertMissing("", "a 25-05-10 #12 95 monthly declined / b 25-06-10 97 monthly", "");
		assertMissing("b #13 97", "a 25-05-10 #12 95 monthly declined / b 25-06-10 #13 97 monthly", "");
		// It was entered, and removed again.
		assertMissing("", "a 25-05-10 #12 95 monthly settled", "");
	}

	public void testMissingThatEnds() {
		assertMissing("a #12 95 end:25-12-31", "a 25-06-10 #12 95 monthly end:25-12-31", "");
		assertMissing("", "a 25-06-10 #12 95 monthly end:25-06-19", "");
		// The notice confirms the end.
		assertMissing("", "a 25-01-10 #12 95 monthly / b 25-03-10 #12 end:25-04-30", "");
		assertMissing("b,a #12 95 end:25-09-30", "a 25-01-10 #12 95 monthly / b 25-03-10 #12 end:25-09-30", "");
		// What has ended does not take a new one.
		assertMissing("a 95", "a 25-06-10 95 monthly", "X #12 24-01-03 95 monthly end:24-12-31");
	}

	public void testNewAmount() {
		assertChange("X 25-07-03 97 monthly not 95 by a", "a 25-06-10 #12 97 monthly from:25-07-01", CONTRACT);
		assertChange("X 25-07-03 97 monthly not 95 by a", "a 25-06-10 #12 97 from:25-07-01", CONTRACT);
		// Without a day, from the next payment on.
		assertChange("X 25-07-03 97 monthly not 95 by a", "a 25-06-10 #12 97 monthly", CONTRACT);
		assertChange("X 25-06-03 97 monthly not 95 by a", "a 25-06-03 97 monthly", CONTRACT);
		// The same.
		assertChange("", "a 25-06-10 #12 95 monthly from:25-07-01", CONTRACT);
		assertChange("", "a 25-06-10 #12 1140 yearly from:25-07-01", CONTRACT);
		assertChange("", "a 25-06-10 #12 285 quarterly from:25-07-01", CONTRACT);
		// The same amount more rarely is something else.
		assertChange("X 25-07-03 95 quarterly not 95 by a", "a 25-06-10 #12 95 quarterly from:25-07-01", CONTRACT);
		// Another currency cannot be compared.
		assertChange("", "a 25-06-10 #12 97 monthly CHF from:25-07-01", CONTRACT);
		assertChange("X 25-10-01 620 yearly not 600 by a", "a 25-06-10 #12 620 yearly from:25-07-01", "X #12 24-10-01 600 yearly");
	}

	public void testOlderLetter() {
		assertChange("", "a 24-06-10 #12 90 monthly from:24-07-01", CONTRACT);
		assertChange("", "a 24-12-20 #12 90 monthly", CONTRACT);
		assertChange("", "a 25-03-10 #12 96 monthly", "X #12 25-01-03 95 monthly, 25-07-03 97 monthly");
		// "From 1 July" is what is debited on 3 July.
		assertChange("X 25-07-03 98 monthly not 97 by a", "a 25-06-10 #12 98 monthly from:25-07-01", "X #12 25-01-03 95 monthly, 25-07-03 97 monthly");
		assertChange("", "a 25-06-10 #12 97 monthly from:25-07-01", "X #12 25-01-03 95 monthly, 25-07-03 97 monthly");
	}

	public void testSeveralChanges() {
		// Two letters say the same.
		assertChange("X 25-07-03 97 monthly not 95 by b,a", "a 25-06-10 #12 97 monthly from:25-07-01 / b 25-06-12 #12 97 monthly from:25-07-01", CONTRACT);
		// A correction.
		assertChange("X 25-07-03 98 monthly not 95 by b", "a 25-06-10 #12 97 monthly from:25-07-01 / b 25-06-12 #12 98 monthly from:25-07-01", CONTRACT);
		assertChange("", "a 25-06-10 #12 97 monthly from:25-07-01 / b 25-06-12 #12 95 monthly from:25-07-01", CONTRACT);
		// One after the other.
		assertChange("X 25-03-03 96 monthly not 95 by a", "a 25-02-10 #12 96 monthly from:25-03-01 / b 25-06-12 #12 97 monthly from:25-07-01", CONTRACT);
		assertChange("X 25-07-03 97 monthly not 96 by b", "a 25-02-10 #12 96 monthly from:25-03-01 settled / b 25-06-12 #12 97 monthly from:25-07-01",
			"X #12 25-01-03 95 monthly, 25-03-03 96 monthly");
	}

	public void testAnswered() {
		assertChange("", "a 25-06-10 #12 97 monthly from:25-07-01 settled", CONTRACT);
		assertChange("", "a 25-06-10 #12 97 monthly from:25-07-01 settled / b 25-06-12 #12 97 monthly from:25-07-01", CONTRACT);
		assertChange("X 25-07-03 98 monthly not 95 by b", "a 25-06-10 #12 97 monthly from:25-07-01 settled / b 25-06-12 #12 98 monthly from:25-07-01", CONTRACT);
		assertChange("", "a 25-06-10 #12 end:25-12-31 settled / b 25-06-12 #12 end:25-12-31", CONTRACT);
	}

	public void testEnd() {
		assertChange("X end:25-12-31 by a", "a 25-06-10 #12 end:25-12-31", CONTRACT);
		assertChange("X end:25-12-31 by b,a", "a 25-06-10 #12 end:25-12-31 / b 25-06-12 #12 end:25-12-31", CONTRACT);
		assertChange("X end:25-12-31 by a", "a 25-06-10 #12 95 monthly end:25-12-31", CONTRACT);
		assertChange("", "a 25-06-10 #12 end:25-12-31", CONTRACT + " end:25-12-31");
		assertChange("X end:26-01-31 by a", "a 25-06-10 #12 end:26-01-31", CONTRACT + " end:25-12-31");
		// Both by one letter are one question.
		assertChange("X 25-07-03 97 monthly not 95 end:25-12-31 by a", "a 25-06-10 #12 97 monthly from:25-07-01 end:25-12-31", CONTRACT);
		// Older than what is entered.
		assertChange("", "a 24-06-10 #12 end:24-12-31", CONTRACT);
		// It goes on after all.
		assertChange("X 26-01-03 97 monthly not 95 by b", "a 25-06-10 #12 end:25-12-31 / b 25-06-12 #12 97 monthly from:26-01-01", CONTRACT);
	}

	public void testWhichContract() {
		String two = CONTRACT + " / Y #13 25-01-03 60 monthly";
		assertChange("Y 25-07-03 97 monthly not 60 by a", "a 25-06-10 #13 97 monthly from:25-07-01", two);
		assertChange("", "a 25-06-10 97 monthly from:25-07-01", two);
		// The letter lies in the dossier of one of them.
		assertChange("Y 25-07-03 97 monthly not 60 by a", "a 25-06-10 97 monthly from:25-07-01 in:Y", two);
		assertChange("Y 25-07-03 97 monthly not 60 by a", "a 25-06-10 #13 97 monthly from:25-07-01 in:X", two);
		// Another partner.
		assertChange("", "a 25-06-10 #12 97 monthly from:25-07-01 of:Q", two);
	}

}
