/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * The edges of what the filing tells the language model about the archive
 * ({@code scriniariusFilingContext}): an archive nobody used yet, a dossier at the limit of 20
 * sub-dossiers, dossiers three levels deep, and an account that does not see everything.
 */
public class TestFilingContextBounds extends BasicTestCase {

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/** Without any document nothing was used: the excerpt is chosen by name, and is the same every time. */
	public void testArchiveWithoutDocuments() {
		List<String> paths = new ArrayList<>();
		List<String> names = new ArrayList<>();
		for (int n = 1; n <= 30; n++) {
			paths.add("Area " + two(n) + " / Matter of area " + two(n));
		}
		for (int n = 1; n <= 60; n++) {
			names.add("Sender " + two(n) + " Ltd.");
		}
		FilingFixture.dossiers(paths);
		FilingFixture.correspondents(names);

		int budget = 1500;
		String context = FilingFixture.filingContext(FilingFixture.root(), budget);

		assertTrue(context.length() + ": " + context, context.length() <= budget);
		assertEquals(context, FilingFixture.filingContext(FilingFixture.root(), budget));
		String[] sections = context.split("\n\n");
		List<String> dossiers = List.of(sections[0].split("\n"));
		for (int n = 1; n <= 30; n++) {
			String area = "Area " + two(n);
			assertTrue(area + ": " + dossiers, dossiers.stream().anyMatch(line -> line.startsWith(area)));
		}
		// The first areas by name are expanded, the others carry the number of their sub-dossiers.
		assertTrue(context, dossiers.contains("Area 01"));
		assertTrue(context, dossiers.contains("Area 01 / Matter of area 01"));
		assertTrue(context, dossiers.contains("Area 30 (+ 1 sub-dossiers)"));
		assertTrue(context, sections[0].startsWith("Dossiers (excerpt, "));
		// The first correspondents by name.
		List<String> correspondents = List.of(sections[2].split("\n"));
		assertTrue(context, correspondents.get(0).matches("Correspondents \\(excerpt, \\d+ of 60\\):"));
		assertEquals(context, "Sender 01 Ltd.", correspondents.get(1));
	}

	/** 20 sub-dossiers that do not fit are not listed in part, 21 are: the 20 used last. */
	public void testTwentyAndTwentyOneSubDossiers() {
		List<String> paths = new ArrayList<>();
		for (int n = 1; n <= 20; n++) {
			paths.add("Twenty / A sub-dossier with a rather long name, number " + two(n));
		}
		for (int n = 1; n <= 21; n++) {
			paths.add("Twenty-one / A sub-dossier with a rather long name, number " + two(n));
		}
		FilingFixture.dossiers(paths);
		FilingFixture.documents(List.of(Map.of("title", "Note", "dossiers",
			List.of("Twenty-one / A sub-dossier with a rather long name, number 21"))));

		// Room for 20 sub-dossiers of one dossier, but not for 21 or for those of both dossiers.
		int budget = 2250;
		String dossiers = FilingFixture.filingContext(FilingFixture.root(), budget).split("\n\n")[0];

		assertTrue(dossiers.length() + ": " + dossiers, dossiers.length() <= budget * 6 / 10);
		assertTrue(dossiers, dossiers.contains("\nTwenty (+ 20 sub-dossiers)\n"));
		assertTrue(dossiers, dossiers.contains("\nTwenty-one (+ 1 further sub-dossiers)\n"));
		// The one used last and, of those never used, the first by name: number 20 is the one left out.
		assertFalse(dossiers, dossiers.contains("Twenty-one / A sub-dossier with a rather long name, number 20"));
		assertTrue(dossiers, dossiers.contains("Twenty-one / A sub-dossier with a rather long name, number 21"));
		assertTrue(dossiers, dossiers.startsWith("Dossiers (excerpt, 22 of 43):"));
	}

	/** A dossier is listed only below a listed one: the third level opens where the second is shown. */
	public void testThirdLevelNeedsItsSecond() {
		List<String> paths = new ArrayList<>();
		for (int n = 1; n <= 8; n++) {
			paths.add("Old / Matter " + n + " / Part of a matter with a long name " + n);
			paths.add("New / Matter " + n + " / Part of a matter with a long name " + n);
		}
		FilingFixture.dossiers(paths);
		FilingFixture.documents(List.of(Map.of("title", "Note", "dossiers",
			List.of("New / Matter 3 / Part of a matter with a long name 3"))));

		String dossiers = FilingFixture.filingContext(FilingFixture.root(), 700).split("\n\n")[0];

		assertTrue(dossiers.length() + ": " + dossiers, dossiers.length() <= 420);
		List<String> lines = List.of(dossiers.split("\n"));
		assertTrue(dossiers, lines.contains("New"));
		assertTrue(dossiers, lines.contains("New / Matter 3"));
		assertTrue(dossiers, lines.contains("New / Matter 3 / Part of a matter with a long name 3"));
		for (String line : lines.subList(1, lines.size())) {
			String path = line.replaceAll(" \\(\\+ \\d+ (further )?sub-dossiers\\)$", "");
			int cut = path.lastIndexOf(" / ");
			if (cut > 0) {
				String parent = path.substring(0, cut);
				assertTrue("The dossier above " + path + " is listed without a number: " + dossiers, lines.contains(parent));
			}
		}
		// Sorted by path.
		List<String> sorted = new ArrayList<>(lines.subList(1, lines.size()));
		sorted.sort(null);
		assertEquals(sorted, lines.subList(1, lines.size()));
	}

	/** The lists of an account name only what it may see, and count only that. */
	public void testAccountSeesItsPartOnly() {
		Person member = FilingFixture.account("filing-bounds-member");
		Person other = FilingFixture.account("filing-bounds-other");
		TLObject area = FilingFixture.area("Private", member);
		FilingFixture.dossiers(area, List.of("Work / Payslips"));
		FilingFixture.dossiers(List.of("Home / Electricity"));

		String forMember = FilingFixture.filingContext(member, area, 12000);
		String forOther = FilingFixture.filingContext(other, area, 12000);

		assertTrue(forMember, forMember.startsWith("Dossiers (complete):\nWork\nWork / Payslips\n\n"));
		assertFalse(forOther, forOther.contains("Payslips"));
		assertTrue(forOther, forOther.startsWith("Dossiers (complete):\n\n"));
	}

	/** The lists have only what is in the area, and count only that, though the account may see more. */
	public void testOnlyTheArea() {
		TLObject work = FilingFixture.area("Work");
		FilingFixture.dossiers(work, List.of("Salary / Payslips"));
		FilingFixture.correspondents(work, List.of("Employer Ltd."));
		FilingFixture.tags(work, List.of("salary"));
		FilingFixture.dossiers(List.of("Home / Electricity"));
		FilingFixture.correspondents(List.of("Power Ltd."));
		FilingFixture.tags(List.of("energy"));

		assertEquals("""
			Dossiers (complete):
			Salary
			Salary / Payslips

			Tags (complete):
			salary

			Correspondents (complete):
			Employer Ltd.""", FilingFixture.filingContext(FilingFixture.root(), work, 12000));
	}

	private static String two(int number) {
		return number < 10 ? "0" + number : String.valueOf(number);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestFilingContextBounds.class);
	}

}
