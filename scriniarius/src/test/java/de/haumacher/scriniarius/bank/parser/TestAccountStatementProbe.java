/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Review probe for the parser script <code>ING:Umsatzanzeige</code>: the same statement written
 * differently (line ends, padding, quoting, order of the lines) must yield the same bookings with the
 * same row keys, because the keys decide whether a line is booked a second time. All values are
 * invented.
 *
 * <p>
 * Starts the knowledge base and the model service to evaluate TL-Script, which takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestAccountStatementProbe extends BasicTestCase {

	private static final String TYPE = "ING:Umsatzanzeige";

	private static ParseResult parse(String text) throws DocumentParseException {
		return FormMapping.kept(DocumentParser.getInstance().parse(TYPE, text.getBytes(ArtificialAccountCsv.CHARSET), "export.csv"));
	}

	private static List<String> keys(ParseResult result) {
		return result.transactions().stream().map(t -> t.postings().get(0).sourceLineHash()).sorted().toList();
	}

	private static BigDecimal sum(ParseResult result) {
		return result.transactions().stream().map(ProposedTransaction::valueSum).reduce(BigDecimal.ZERO,
			BigDecimal::add);
	}

	public void testSameStatementWrittenDifferently() throws DocumentParseException {
		String original = ArtificialAccountCsv.EXPORT.text();
		ParseResult expected = parse(original);
		assertFalse(expected.transactions().isEmpty());
		assertEquals(expected.transactions().size(), keys(expected).stream().distinct().count());

		// Unix line ends, no padding at the end of the cells.
		String compact = original.replace("\r\n", "\n").replaceAll(" +\"(;|\n)", "\"$1");
		ParseResult actual = parse(compact);
		assertEquals(keys(expected), keys(actual));
		assertEquals(0, sum(expected).compareTo(sum(actual)));

		// The lines of the table in the opposite order (oldest first).
		String[] lines = original.split("\r\n");
		int header = -1;
		for (int n = 0; n < lines.length; n++) {
			if (lines[n].startsWith("\"Buchung\"")) {
				header = n;
			}
		}
		assertTrue(header > 0);
		StringBuilder reversed = new StringBuilder();
		for (int n = 0; n <= header; n++) {
			reversed.append(lines[n]).append("\r\n");
		}
		for (int n = lines.length - 1; n > header; n--) {
			reversed.append(lines[n]).append("\r\n");
		}
		ParseResult turned = parse(reversed.toString());
		assertEquals(keys(expected), keys(turned));
		assertEquals(0, sum(expected).compareTo(sum(turned)));
	}

	/** Each line is one-sided: exactly one posting, amount and value equal. */
	public void testOneSided() throws DocumentParseException {
		for (ProposedTransaction tx : parse(ArtificialAccountCsv.EXPORT.text()).transactions()) {
			assertEquals(1, tx.postings().size());
			assertEquals(0, tx.postings().get(0).amount().compareTo(tx.postings().get(0).value()));
			assertNotNull(tx.postings().get(0).sourceLineHash());
		}
	}

	/**
	 * The layout with the IBAN, saved by a spreadsheet as separated values again: Windows line ends
	 * and every line padded to the full number of cells. The same bookings as the export in the
	 * other layout, so the row keys are those of that export.
	 */
	public void testIbanLayoutPaddedBySpreadsheet() throws DocumentParseException {
		String original = ArtificialIbanAccountCsv.EXPORT.text();
		StringBuilder padded = new StringBuilder();
		for (String line : original.split("\\r?\\n", -1)) {
			int cells = line.isEmpty() ? 1 : line.split(";", -1).length;
			// Only lines without a quoted separator are padded by counting.
			boolean countable = !line.contains("\"");
			padded.append(line);
			if (countable) {
				padded.append(";".repeat(Math.max(0, 10 - cells)));
			}
			padded.append("\r\n");
		}
		ParseResult expected = parse(original);
		ParseResult actual = parse(padded.toString());

		assertEquals(actual.failedChecks().toString(), List.of(), actual.failedChecks());
		assertEquals(keys(expected), keys(actual));
		assertEquals(0, sum(expected).compareTo(sum(actual)));
		assertEquals(keys(parse(ArtificialAccountCsv.EXPORT.text())), keys(actual));
	}

	public static Test suite() {
		return ParserTests.suite(TestAccountStatementProbe.class);
	}
}
