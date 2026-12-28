/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.webdav;

import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import de.haumacher.scriniarius.webdav.Conditions.State;
import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * The conditions a request can make in its headers.
 */
public class TestConditions extends TestCase {

	private static final State FILE = new State(true, false, "\"1-a\"", "opaquelocktoken:x");

	private static final State OTHER = new State(true, false, "\"2-b\"", null);

	/** The headers with entity tags. */
	public void testTags() {
		assertTrue(match("\"1-a\"", FILE));
		assertTrue(match("\"0\" , \"1-a\"", FILE));
		assertTrue(match("*", FILE));
		assertFalse(match("*", State.NOTHING));
		assertFalse(match("\"1-b\"", FILE));
		assertFalse("A weak tag does not promise the same bytes.", match("W/\"1-a\"", FILE));

		assertFalse(noneMatch("*", FILE));
		assertTrue(noneMatch("*", State.NOTHING));
		assertTrue("The client has created it itself.", noneMatch("*", new State(true, true, "\"e\"", null)));
		assertFalse(noneMatch("\"0\", W/\"1-a\"", FILE));
		assertTrue(noneMatch("\"0\"", FILE));
	}

	/** The header with lists of tokens and tags. */
	public void testLists() {
		assertTrue(lists("(<opaquelocktoken:x>)"));
		assertFalse(lists("(<opaquelocktoken:y>)"));
		assertTrue(lists("(<opaquelocktoken:x> [\"1-a\"])"));
		assertFalse(lists("(<opaquelocktoken:x> [\"1-b\"])"));
		assertFalse(lists("([W/\"1-a\"])"));
		assertTrue("One of them is enough.", lists("(<opaquelocktoken:y>) ([\"1-a\"])"));
		assertTrue(lists("(Not <DAV:no-lock>)"));
		assertFalse(lists("(not [\"1-a\"])"));
		assertTrue(lists("  ( Not<opaquelocktoken:y>[\"1-a\"] ) "));

		assertTrue(lists("</other> ([\"2-b\"])"));
		assertFalse("A named resource, not that of the request.", lists("</other> ([\"1-a\"])"));
		assertTrue(lists("</other> ([\"9\"]) ([\"2-b\"])"));
		assertTrue(lists("</other> ([\"9\"]) </file> (<opaquelocktoken:x>)"));
		assertFalse(lists("<http://elsewhere/> (<opaquelocktoken:x>)"));
		assertTrue("A token is named, even in a list that does not hold.",
			new Conditions(null, null, "([\"9\"] <opaquelocktoken:x>)").names("opaquelocktoken:x"));
		assertFalse(new Conditions(null, null, "([\"opaquelocktoken:x\"])").names("opaquelocktoken:x"));
	}

	/** Whatever cannot be read is refused, not ignored. */
	public void testMalformed() {
		for (String header : List.of("", " ", "(", "()", "(<a>", "(<a)", "<a>", "<a", "[\"a\"]", "([\"a\"", "([a])", "(Not)", "(Not Not <a>)",
			"(<a>) x", "(\"a\")", "([\"a)])", "(" + "<a>".repeat(10_000) + ")")) {
			assertMalformed(null, header);
		}
		for (String header : List.of("", "a", "\"a", "\"a\" \"b\"", "\"a\",", ",", "*, \"a\"", "w/\"a\"", "W/")) {
			assertMalformed(header, null);
		}
	}

	private static void assertMalformed(String match, String condition) {
		try {
			new Conditions(match, null, condition);
			fail("Not refused: " + match + " " + condition);
		} catch (Refusal ex) {
			assertEquals(400, ex.getStatus());
		}
	}

	private static boolean match(String header, State state) {
		return new Conditions(header, null, null).hold(state, state, uri -> State.NOTHING);
	}

	private static boolean noneMatch(String header, State state) {
		return new Conditions(null, header, null).hold(state, state, uri -> State.NOTHING);
	}

	private static boolean lists(String header) {
		return new Conditions(null, null, header).hold(FILE, FILE,
			uri -> Map.of("/other", OTHER, "/file", FILE).getOrDefault(uri, State.NOTHING));
	}

}
