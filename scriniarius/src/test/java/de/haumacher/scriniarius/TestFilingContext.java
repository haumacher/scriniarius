/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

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

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/** An archive that fits into the budget is listed completely, and every list says so. The dossiers are not told. */
	public void testSmallArchiveIsListedCompletely() {
		FilingFixture.dossiers(List.of("Home / Electricity"));
		FilingFixture.correspondents(List.of("Sample Insurance Ltd.", "Municipal Utilities Example Town"));
		FilingFixture.tags(List.of("tax-relevant", "energy"));

		assertEquals("""
			Tags (complete):
			energy
			tax-relevant

			Correspondents (complete):
			Municipal Utilities Example Town
			Sample Insurance Ltd.""",
			FilingFixture.filingContext(FilingFixture.root(), 12000));
	}

	/** An archive without anything is two complete, empty lists. */
	public void testEmptyArchive() {
		assertEquals("Tags (complete):\n\nCorrespondents (complete):",
			FilingFixture.filingContext(FilingFixture.root(), 12000));
	}

	/** Of an archive larger than the budget, the most recently used tags and correspondents are listed. */
	public void testLargeArchiveIsAnExcerptWithinTheBudget() {
		int budget = 4000;
		largeArchive();

		String context = FilingFixture.filingContext(FilingFixture.root(), budget);

		String[] sections = context.split("\n\n");
		assertEquals(context, 2, sections.length);
		List<String> tags = lines(sections[0]);
		List<String> correspondents = lines(sections[1]);

		assertTrue("The whole text is within the budget: " + context.length(), context.length() <= budget);
		assertTrue("The tags have at most 10 % of the budget: " + sections[0].length(),
			sections[0].length() <= budget / 10);
		assertTrue("The correspondents use what the tags left: " + context.length(),
			context.length() > budget - 2 * "Sender 000 Ltd.\n".length());

		// The tags used last, then those never used by name.
		assertExcerpt("Tags", tags.size(), 50, sections[0]);
		assertTrue(tags.size() < 50);
		assertTrue(tags.toString(), tags.containsAll(List.of("keyword-number-46", "keyword-number-50",
			"keyword-number-01", "keyword-number-05", "keyword-number-06")));
		assertFalse(tags.toString(), tags.contains("keyword-number-45"));
		assertEquals(sorted(tags), tags);

		assertExcerpt("Correspondents", correspondents.size(), 310, sections[1]);
		assertTrue(correspondents.size() < 310);
		assertTrue(correspondents.toString(),
			correspondents.containsAll(List.of("Sender 301 Ltd.", "Sender 310 Ltd.", "Sender 001 Ltd.")));
		assertFalse(correspondents.toString(), correspondents.contains("Sender 300 Ltd."));
		assertEquals(sorted(correspondents), correspondents);

		assertEquals("The same archive gives the same text.", context,
			FilingFixture.filingContext(FilingFixture.root(), budget));
	}

	/**
	 * 50 tags and 310 correspondents. The correspondents 301 to 310 have documents, the tags 46 to 50
	 * were used last, 1 to 5 before.
	 */
	private static void largeArchive() {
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
			Map.of("title", "Oldest", "correspondent", sender(301), "tags", tags.subList(0, 5))));
		List<Map<String, Object>> later = new ArrayList<>();
		for (int sender = 302; sender <= 309; sender++) {
			later.add(Map.of("title", "Paper " + sender, "correspondent", sender(sender)));
		}
		FilingFixture.documents(later);
		FilingFixture.documents(List.of(
			Map.of("title", "Latest", "correspondent", sender(310), "tags", tags.subList(45, 50))));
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
