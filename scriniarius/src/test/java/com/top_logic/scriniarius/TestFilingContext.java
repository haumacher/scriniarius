/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scriniarius;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

/**
 * What the filing tells the language model about the archive ({@code scriniariusFilingContext}): all
 * of a small archive, and of a large one the most recently used part that fits into the budget.
 */
public class TestFilingContext extends BasicTestCase {

	private static final Pattern EXCERPT = Pattern.compile("(\\w+) \\(excerpt, (\\d+) of (\\d+)\\):");

	private static final Pattern MARK = Pattern.compile(" \\(\\+ \\d+ (further )?sub-dossiers\\)$");

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/** An archive that fits into the budget is listed completely, and every list says so. */
	public void testSmallArchiveIsListedCompletely() {
		FilingFixture.dossiers(List.of("Home / Electricity", "Home / Insurance", "Taxes / 2026"));
		FilingFixture.correspondents(List.of("Sample Insurance Ltd.", "Municipal Utilities Example Town"));
		FilingFixture.tags(List.of("tax-relevant", "energy"));
		FilingFixture.documents(List.of(
			Map.of("title", "Electricity bill", "dossiers", List.of("Home / Electricity"),
				"correspondent", "Municipal Utilities Example Town", "tags", List.of("energy"))));

		assertEquals("""
			Dossiers (complete):
			Home
			Home / Electricity
			Home / Insurance
			Taxes
			Taxes / 2026

			Tags (complete):
			energy
			tax-relevant

			Correspondents (complete):
			Municipal Utilities Example Town
			Sample Insurance Ltd.""",
			FilingFixture.filingContext(FilingFixture.root(), 12000));
	}

	/** An archive without anything is three complete, empty lists. */
	public void testEmptyArchive() {
		assertEquals("Dossiers (complete):\n\nTags (complete):\n\nCorrespondents (complete):",
			FilingFixture.filingContext(FilingFixture.root(), 12000));
	}

	/**
	 * Of an archive larger than the budget, the areas are all listed, the most recently used dossiers
	 * with their sub-dossiers and the others with the number of them, and the most recently used tags
	 * and correspondents.
	 */
	public void testLargeArchiveIsAnExcerptWithinTheBudget() {
		int budget = 4000;
		largeArchive();

		String context = FilingFixture.filingContext(FilingFixture.root(), budget);

		String[] sections = context.split("\n\n");
		assertEquals(context, 3, sections.length);
		List<String> dossiers = lines(sections[0]);
		List<String> tags = lines(sections[1]);
		List<String> correspondents = lines(sections[2]);

		assertTrue("The whole text is within the budget: " + context.length(), context.length() <= budget);
		assertTrue("The dossiers have at most 60 % of the budget: " + sections[0].length(),
			sections[0].length() <= budget * 6 / 10);
		assertTrue("The tags have at most 10 % of the budget: " + sections[1].length(),
			sections[1].length() <= budget / 10);
		assertTrue("The correspondents use what dossiers and tags left: " + context.length(),
			context.length() > budget - "Sender 000 Ltd.\n".length());

		// All areas are there.
		for (int area = 1; area <= 12; area++) {
			String name = "Area " + two(area);
			assertTrue(name + " is listed: " + dossiers,
				dossiers.stream().anyMatch(line -> path(line).equals(name)));
		}

		// The area used last, through a document two levels below it, is listed with its
		// sub-dossiers, and so is its sub-dossier used last.
		assertTrue(dossiers.contains("Area 01"));
		assertTrue(dossiers.containsAll(List.of("Area 01 / Matter 1", "Area 01 / Matter 2", "Area 01 / Matter 3",
			"Area 01 / Matter 1 / Part 1", "Area 01 / Matter 1 / Part 2")));

		// More than 20 sub-dossiers that do not all fit: the 20 used last, and the number of the others.
		assertTrue(dossiers.toString(), dossiers.contains("Area 02 (+ 40 further sub-dossiers)"));
		List<String> ofSecondArea = dossiers.stream().filter(line -> line.startsWith("Area 02 / ")).toList();
		List<String> usedLast = new ArrayList<>();
		for (int matter = 41; matter <= 60; matter++) {
			usedLast.add("Area 02 / Matter " + matter + " of the second area");
		}
		assertEquals(usedLast, ofSecondArea);

		// Sub-dossiers that do not fit, 20 at most: none of them, and their number.
		assertTrue(dossiers.toString(), dossiers.contains("Area 03 (+ 18 sub-dossiers)"));
		assertFalse(dossiers.stream().anyMatch(line -> line.startsWith("Area 03 / ")));

		// An area used earlier whose sub-dossiers fit is still listed with them.
		assertTrue(dossiers.containsAll(List.of("Area 04", "Area 04 / Matter 1", "Area 04 / Matter 4")));

		// An area never used that does not fit.
		assertTrue(dossiers.toString(), dossiers.contains("Area 12 (+ 10 sub-dossiers)"));

		assertExcerpt("Dossiers", dossiers.size(), 179, sections[0]);
		assertEquals(sorted(dossiers.stream().map(TestFilingContext::path).toList()),
			dossiers.stream().map(TestFilingContext::path).toList());

		// The tags used last, then those never used by name.
		assertExcerpt("Tags", tags.size(), 50, sections[1]);
		assertTrue(tags.size() < 50);
		assertTrue(tags.toString(), tags.containsAll(List.of("keyword-number-46", "keyword-number-50",
			"keyword-number-01", "keyword-number-05", "keyword-number-06")));
		assertFalse(tags.toString(), tags.contains("keyword-number-45"));
		assertEquals(sorted(tags), tags);

		assertExcerpt("Correspondents", correspondents.size(), 310, sections[2]);
		assertTrue(correspondents.size() < 310);
		assertTrue(correspondents.toString(),
			correspondents.containsAll(List.of("Sender 301 Ltd.", "Sender 310 Ltd.", "Sender 001 Ltd.")));
		assertFalse(correspondents.toString(), correspondents.contains("Sender 300 Ltd."));
		assertEquals(sorted(correspondents), correspondents);

		assertEquals("The same archive gives the same text.", context,
			FilingFixture.filingContext(FilingFixture.root(), budget));
	}

	/**
	 * The areas are listed even where they alone are more than the budget; nothing else of the
	 * dossiers is.
	 */
	public void testAreasAreListedBeyondTheBudget() {
		largeArchive();

		String context = FilingFixture.filingContext(FilingFixture.root(), 300);

		List<String> dossiers = lines(context.split("\n\n")[0]);
		assertEquals(context, 12, dossiers.size());
		assertEquals("Area 01 (+ 3 sub-dossiers)", dossiers.get(0));
		assertExcerpt("Dossiers", 12, 179, context.split("\n\n")[0]);
	}

	/**
	 * 12 areas with 179 dossiers in all, 50 tags and 310 correspondents. Used in this order, the
	 * latest first: area 01 (through "Matter 1 / Part 1"), the sub-dossiers 41 to 60 of area 02,
	 * area 03, area 04. The areas 05 to 12 have no documents.
	 */
	private static void largeArchive() {
		List<String> paths = new ArrayList<>();
		paths.addAll(List.of("Area 01 / Matter 1 / Part 1", "Area 01 / Matter 1 / Part 2", "Area 01 / Matter 2",
			"Area 01 / Matter 3"));
		for (int matter = 1; matter <= 60; matter++) {
			paths.add("Area 02 / Matter " + two(matter) + " of the second area");
		}
		for (int matter = 1; matter <= 18; matter++) {
			paths.add("Area 03 / Matter " + two(matter) + " with a name that is as long as a name of a dossier gets");
		}
		for (int matter = 1; matter <= 4; matter++) {
			paths.add("Area 04 / Matter " + matter);
		}
		for (int area = 5; area <= 12; area++) {
			for (int matter = 1; matter <= 10; matter++) {
				paths.add("Area " + two(area) + " / Matter " + two(matter) + " with a name of quite some length for a dossier");
			}
		}
		FilingFixture.dossiers(paths);

		List<String> tags = new ArrayList<>();
		for (int tag = 1; tag <= 50; tag++) {
			tags.add("keyword-number-" + two(tag));
		}
		FilingFixture.tags(tags);

		List<String> correspondents = new ArrayList<>();
		for (int sender = 1; sender <= 310; sender++) {
			correspondents.add(sender(sender));
		}
		FilingFixture.correspondents(correspondents);

		FilingFixture.documents(List.of(
			Map.of("title", "Oldest", "dossiers", List.of("Area 04 / Matter 1"), "correspondent", sender(301),
				"tags", tags.subList(0, 5))));
		FilingFixture.documents(List.of(
			Map.of("title", "Older", "dossiers", List.of("Area 03 / " + paths.get(64).substring("Area 03 / ".length())),
				"correspondent", sender(302))));
		List<Map<String, Object>> ofSecondArea = new ArrayList<>();
		for (int matter = 41; matter <= 60; matter++) {
			ofSecondArea.add(Map.of("title", "Paper " + matter,
				"dossiers", List.of("Area 02 / Matter " + matter + " of the second area"),
				"correspondent", sender(303 + matter % 7)));
		}
		FilingFixture.documents(ofSecondArea);
		FilingFixture.documents(List.of(
			Map.of("title", "Latest", "dossiers", List.of("Area 01 / Matter 1 / Part 1"), "correspondent", sender(310),
				"tags", tags.subList(45, 50))));
	}

	private static String sender(int number) {
		return "Sender " + String.format("%03d", Integer.valueOf(number)) + " Ltd.";
	}

	private static String two(int number) {
		return String.format("%02d", Integer.valueOf(number));
	}

	/** The entries of a list, without its heading. */
	private static List<String> lines(String section) {
		List<String> lines = List.of(section.split("\n"));
		return lines.subList(1, lines.size());
	}

	/** The path of a listed dossier, without the number of its sub-dossiers. */
	private static String path(String line) {
		return MARK.matcher(line).replaceFirst("");
	}

	private static List<String> sorted(List<String> values) {
		return values.stream().sorted().toList();
	}

	private static void assertExcerpt(String title, int shown, int total, String section) {
		String heading = section.split("\n")[0];
		Matcher matcher = EXCERPT.matcher(heading);
		assertTrue("The list says that it is an excerpt: " + heading, matcher.matches());
		assertEquals(title, matcher.group(1));
		assertEquals("The heading tells how many entries are listed.", shown, Integer.parseInt(matcher.group(2)));
		assertEquals("The heading tells how many entries there are.", total, Integer.parseInt(matcher.group(3)));
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestFilingContext.class);
	}
}
