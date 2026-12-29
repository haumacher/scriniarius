/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.DossierYears.Entry;
import de.haumacher.scriniarius.account.DossierYears.Link;
import de.haumacher.scriniarius.account.DossierYears.Part;

/**
 * Tests of {@link DossierYears}: what counts, where, and only once.
 *
 * <p>
 * The dossiers are paths such as "House/Repairs/Roof"; "House" is the evaluated one.
 * </p>
 */
public class TestDossierYears extends TestCase {

	private static final String TOP = "House";

	private static final String EUR = "EUR";

	private final List<Entry<String, String, String>> _booked = new ArrayList<>();

	private final List<Link<String, String>> _links = new ArrayList<>();

	private final Set<String> _settled = new HashSet<>();

	private static String row(String dossier) {
		String[] names = dossier.split("/");
		return names.length < 2 ? TOP : names[0] + "/" + names[1];
	}

	private void booked(String dossier, String payment, int year, long cents) {
		_booked.add(Entry.booked(dossier, EUR, payment, LocalDate.of(year, 5, 1), cents));
	}

	private void link(String dossier, String payment, boolean isDirect, int year, long cents) {
		_links.add(new Link<>(dossier, EUR, payment, isDirect, dossier.split("/").length - 1, LocalDate.of(year, 5, 1), cents));
	}

	private DossierYears<String, String, String> years() {
		return new DossierYears<>(_booked, _links, _settled, TestDossierYears::row);
	}

	/** All rows of all parts with the amount of a year, and the sums. */
	private String shown(int year) {
		DossierYears<String, String, String> years = years();
		StringBuilder result = new StringBuilder();
		for (Part part : Part.values()) {
			for (String row : years.rows(part, EUR).stream().sorted().toList()) {
				result.append(row).append(" ").append(years.amount(part, EUR, row, year)).append(", ");
			}
			result.append(part).append(" ").append(years.amount(part, EUR, null, year)).append("; ");
		}
		return result.toString();
	}

	/** Each part where it is booked. One booked elsewhere does not count. */
	public void testSplit() {
		booked("House/Repairs", "store", 2031, 5000);
		booked("House/Garden", "store", 2031, 3000);
		link("House/Plans", "store", true, 2031, 9000);
		assertEquals("House/Garden 3000, House/Repairs 5000, EXPENSES 8000; INCOME null; ", shown(2031));
	}

	/** What moves from one account to another is nothing together. */
	public void testTransfer() {
		booked("House/Cash", "withdrawal", 2031, 20000);
		booked("House/Cash", "sweep", 2031, -4500);
		booked("House/Heating", "sweep", 2031, 4500);
		link("House/Garden", "sweep", false, 2031, 4500);
		assertEquals("House/Cash 15500, House/Heating 4500, EXPENSES 20000; INCOME null; ", shown(2031));
	}

	/** It reduces the cost, also in a year with nothing else. */
	public void testRefund() {
		booked("House/Power", "a", 2031, 9500);
		booked("House/Power", "b", 2031, -2400);
		booked("House/Power", "c", 2032, -500);
		assertEquals("House/Power 7100, EXPENSES 7100; INCOME null; ", shown(2031));
		assertEquals("House/Power -500, EXPENSES -500; INCOME null; ", shown(2032));
	}

	/** The rent is an income, and a row with both sorts is in both parts. */
	public void testIncome() {
		booked("House/Flat/Rent", "a", 2031, -60000);
		booked("House/Flat/Repairs", "b", 2031, 10000);
		assertEquals("House/Flat 10000, EXPENSES 10000; House/Flat 60000, INCOME 60000; ", shown(2031));
	}

	/** The payment itself before its invoice, then the lower dossier, then the first. */
	public void testLinkedTwice() {
		link("House/Plans", "a", false, 2031, 100);
		link("House/Garden", "a", true, 2031, 100);
		link("House/Attic", "b", false, 2031, 200);
		link("House/Garden/Trees", "b", false, 2031, 200);
		link("House/Plans", "c", true, 2031, 400);
		link("House/Attic", "c", true, 2031, 400);
		link(TOP, "c", true, 2031, 400);
		assertEquals("House/Garden 300, House/Plans 400, EXPENSES 700; INCOME null; ", shown(2031));
	}

	/** What is assigned to an account with a balance is not spent. */
	public void testSettled() {
		link("House/Garden", "lent", true, 2031, 50000);
		_settled.add("lent");
		assertEquals("EXPENSES null; INCOME null; ", shown(2031));
	}

	public void testCalculated() {
		booked("House/Interest", "a", 2031, 700);
		_booked.add(Entry.calculated("House/Interest", EUR, "April", LocalDate.of(2031, 4, 30), 300));
		assertEquals(Long.valueOf(1000), years().amount(Part.EXPENSES, EUR, null, 2031));
		assertEquals(300, years().calculated(Part.EXPENSES, EUR, "House/Interest", 2031));
	}

	/** Several currencies are never added. */
	public void testCurrencies() {
		booked("House/Repairs", "a", 2031, 100);
		_booked.add(Entry.booked("House/Repairs", "USD", "b", LocalDate.of(2031, 1, 1), 7));
		assertEquals("House/Repairs 100, EXPENSES 100; INCOME null; ", shown(2031));
		assertEquals(Long.valueOf(7), years().amount(Part.EXPENSES, "USD", null, 2031));
	}

	/**
	 * Whatever is booked and linked: a number is the sum of what is behind it, a sum that of its rows, everything booked counts exactly once, and a payment linked anywhere does if
	 * nothing else tells what it is.
	 */
	public void testRandom() {
		List<String> dossiers = List.of(TOP, "House/A", "House/A/B", "House/A/B/C", "House/D", "House/E", "House/E/F");
		for (int seed = 0; seed < 500; seed++) {
			Random random = new Random(seed);
			_booked.clear();
			_links.clear();
			_settled.clear();
			Map<String, Long> linked = new HashMap<>();
			for (int n = 0; n < 40; n++) {
				String payment = "p" + n;
				int year = 2030 + random.nextInt(4);
				for (int part = random.nextInt(4); part > 0; part--) {
					booked(dossiers.get(random.nextInt(dossiers.size())), payment, year, random.nextInt(20000) - 6000);
				}
				long whole = random.nextInt(20000) - 6000;
				for (int link = random.nextInt(4); link > 0; link--) {
					link(dossiers.get(random.nextInt(dossiers.size())), payment, random.nextBoolean(), year, whole);
					linked.put(payment, Long.valueOf(whole));
				}
				if (random.nextInt(10) == 0) {
					_settled.add(payment);
				}
			}
			DossierYears<String, String, String> years = years();
			String message = "Seed " + seed;
			List<Entry<String, String, String>> behind = new ArrayList<>();
			long all = 0;
			for (int year = 2030; year < 2034; year++) {
				for (Part part : Part.values()) {
					long rows = 0;
					for (String row : years.rows(part, EUR)) {
						List<Entry<String, String, String>> entries = years.entries(part, EUR, row, Integer.valueOf(year));
						assertTrue(message, entries.stream().allMatch(entry -> row(entry.dossier()).equals(row)));
						Long amount = years.amount(part, EUR, row, year);
						assertEquals(message, entries.isEmpty() ? null : Long.valueOf(part.shown(entries.stream().mapToLong(Entry::cents).sum())), amount);
						rows += amount == null ? 0 : amount.longValue();
						behind.addAll(entries);
					}
					Long sum = years.amount(part, EUR, null, year);
					assertEquals(message, rows, sum == null ? 0 : sum.longValue());
					all += part.shown(rows);
				}
			}
			Set<String> payments = _booked.stream().map(Entry::payment).collect(Collectors.toSet());
			List<Entry<String, String, String>> booked = behind.stream().filter(entry -> payments.contains(entry.payment())).toList();
			assertEquals(message + ": all that is booked, and nothing twice.", sorted(_booked), sorted(booked));
			List<Entry<String, String, String>> others = behind.stream().filter(entry -> !payments.contains(entry.payment())).toList();
			Set<String> expected = linked.keySet().stream().filter(payment -> !payments.contains(payment) && !_settled.contains(payment)).collect(Collectors.toSet());
			assertEquals(message, expected, others.stream().map(Entry::payment).collect(Collectors.toSet()));
			assertEquals(message + ": each once.", expected.size(), others.size());
			assertEquals(message, _booked.stream().mapToLong(Entry::cents).sum() + expected.stream().mapToLong(payment -> linked.get(payment).longValue()).sum(), all);
		}
	}

	private static List<String> sorted(List<Entry<String, String, String>> entries) {
		return entries.stream().map(Entry::toString).sorted().toList();
	}

}
