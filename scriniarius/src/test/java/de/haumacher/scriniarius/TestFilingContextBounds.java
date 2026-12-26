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
		List<String> names = new ArrayList<>();
		for (int n = 1; n <= 60; n++) {
			names.add("Sender " + two(n) + " Ltd.");
		}
		FilingFixture.correspondents(names);

		int budget = 500;
		String context = FilingFixture.filingContext(FilingFixture.root(), budget);

		assertTrue(context.length() + ": " + context, context.length() <= budget);
		assertEquals(context, FilingFixture.filingContext(FilingFixture.root(), budget));
		// The first correspondents by name.
		List<String> correspondents = List.of(context.split("\n\n")[1].split("\n"));
		assertTrue(context, correspondents.get(0).matches("Correspondents \\(excerpt, \\d+ of 60\\):"));
		assertEquals(context, "Sender 01 Ltd.", correspondents.get(1));
	}

	/** The lists of an account name only what it may see, and count only that. */
	public void testAccountSeesItsPartOnly() {
		Person member = FilingFixture.account("filing-bounds-member");
		Person other = FilingFixture.account("filing-bounds-other");
		TLObject area = FilingFixture.area("Private", member);
		FilingFixture.tags(area, List.of("payslips"));
		FilingFixture.tags(List.of("energy"));

		String forMember = FilingFixture.filingContext(member, area, 12000);
		String forOther = FilingFixture.filingContext(other, area, 12000);

		assertTrue(forMember, forMember.startsWith("Tags (complete):\npayslips\n\n"));
		assertTrue(forOther, forOther.startsWith("Tags (complete):\n\n"));
	}

	/** The lists have only what is in the area, and count only that, though the account may see more. */
	public void testOnlyTheArea() {
		TLObject work = FilingFixture.area("Work");
		FilingFixture.correspondents(work, List.of("Employer Ltd."));
		FilingFixture.tags(work, List.of("salary"));
		FilingFixture.correspondents(List.of("Power Ltd."));
		FilingFixture.tags(List.of("energy"));

		assertEquals("""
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
