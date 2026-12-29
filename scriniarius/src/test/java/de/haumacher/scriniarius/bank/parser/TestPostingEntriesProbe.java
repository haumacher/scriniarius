/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.HashMap;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Review probe for the position of a line in its document: the same statement sorted the other way
 * round must number its lines alike (1 = the oldest), because the number orders the lines of a day.
 * All values are invented.
 *
 * <p>
 * Starts the knowledge base and the model service to evaluate TL-Script, which takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestPostingEntriesProbe extends BasicTestCase {

	private static Map<String, Integer> linesByKey(ArtificialIbanAccountCsv fixture) throws DocumentParseException {
		ParseResult result =
			DocumentParser.getInstance().parse("ING:Umsatzanzeige", fixture.toBytes(), "export.csv");
		assertEquals(result.failedChecks().toString(), 0, result.failedChecks().size());
		Map<String, Integer> lines = new HashMap<>();
		for (ProposedTransaction transaction : result.transactions()) {
			assertEquals(1, transaction.postings().size());
			ProposedPosting posting = transaction.postings().get(0);
			assertNotNull(posting.sourceLineHash());
			assertNotNull(posting.sourceLine());
			assertNull(lines.put(posting.sourceLineHash(), posting.sourceLine()));
		}
		return lines;
	}

	public void testLineNumbersDoNotDependOnTheSorting() throws DocumentParseException {
		Map<String, Integer> descending = linesByKey(ArtificialIbanAccountCsv.EXPORT);
		Map<String, Integer> ascending = linesByKey(ArtificialIbanAccountCsv.EXPORT.ascending());

		assertEquals(descending, ascending);
		// The numbers are 1..n without gaps.
		for (int n = 1; n <= descending.size(); n++) {
			assertTrue("Line " + n, descending.containsValue(n));
		}
	}

	public static Test suite() {
		return ParserTests.suite(TestPostingEntriesProbe.class);
	}
}
