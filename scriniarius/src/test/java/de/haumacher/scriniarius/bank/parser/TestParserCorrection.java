/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.List;
import java.util.Set;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.bank.parser.ParserCorrection.Effect;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;

/**
 * Single entries of a parser found in another way.
 */
@SuppressWarnings("javadoc")
public class TestParserCorrection extends BasicTestCase {

	private static final WrittenParser STATEMENT = new WrittenParser(ArtificialBank.TYPE, DocumentKind.ACCOUNT_STATEMENT, ArtificialBank.SIGNATURE, ArtificialBank.SCRIPT);

	private static final WrittenParser PURCHASE = new WrittenParser("Nordlicht:Kauf", DocumentKind.PURCHASE, ArtificialBank.PURCHASE_SIGNATURE, ArtificialBank.PURCHASE_SCRIPT);

	private static ParserCorrection correction(WrittenParser parser, String entries, String... leftOut) {
		return new ParserCorrection(parser, parser.documentType() + "-2", entries, List.of(leftOut));
	}

	private static Effect effect(ParserCorrection correction, String... lines) {
		assertEquals(List.of(), correction.mistakes());
		return correction.tryOn(ArtificialBank.statement("03", "1.100,00 1.270,50", lines), List.of(), ParserRequests::problems);
	}

	/** An entry keeps its place among the others, and a new one is added at the end. */
	public void testScript() {
		String script = """
			  // A comment.
			  bank: "Testbank"
			  day: $doc
			    .bankTextBeside("Tag")
			  // Another one.
			  net: $doc.bankLineAmount("Summe")""";
		FormScript former = FormScript.of(script);
		assertEquals("""
			  bank: "Testbank"
			  day: $doc.bankTextBelow("Tag")
			  net: $doc.bankLineAmount("Summe")
			  label: "Abrechnung\"""", former.with(FormScript.of("label: \"Abrechnung\"\nday: $doc.bankTextBelow(\"Tag\")")));
		assertEquals(former.expressions(), FormScript.of(former.with(FormScript.of(""))).expressions());
	}

	public void testChanges() {
		String[] lines = { "02.|Beispiel Werke|250,50", "05.|Laden Beispiel|80,00-" };
		ParserCorrection correction = correction(STATEMENT, "```\nlines.counterparty: $row[\"Art\"]\naccountName: $doc.bankTextBeside(\"Inhaber\")\n```");
		Effect effect = effect(correction, lines);
		assertEquals(List.of("accountName: empty -> Erika Mustermann", "lines.counterparty, row 1: Beispiel Werke -> Eingang", "lines.counterparty, row 2: Laden Beispiel -> Ausgang"), effect.changes());
		assertEquals(List.of(), effect.problems());
		assertEquals(Set.of("lines.counterparty", "accountName"), effect.values());
		assertEquals(Set.of("lines.counterparty", "accountName"), ParserCorrection.differences(STATEMENT, correction.parser()));
		assertEquals(STATEMENT.signature(), correction.parser().signature());

		// Of many rows, some are named.
		effect = effect(correction(STATEMENT, "lines.counterparty: $row[\"Art\"]"), "01.|A Werke|50,50", "02.|B Werke|50,00", "03.|C Werke|50,00", "04.|D Werke|50,00", "05.|E Werke|50,00", "06.|F|80,00-");
		assertEquals(4, effect.changes().size());
		assertEquals("and 3 more of these", effect.changes().get(3));
	}

	/** An entry is left out only if nothing needs it. */
	public void testLeaveOut() {
		String[] lines = { "02.|Beispiel Werke|250,50", "05.|Laden Beispiel|80,00-" };
		assertEquals(List.of(), effect(correction(STATEMENT, null, "lines.bookingText"), lines).problems());
		assertFalse(effect(correction(STATEMENT, null, "openingBalance"), lines).problems().isEmpty());
		assertFalse(effect(correction(STATEMENT, null, "lines.amount"), lines).problems().isEmpty());
	}

	/** What cannot be tried is said without a document. */
	public void testMistakes() {
		assertEquals(1, correction(PURCHASE, "").mistakes().size());
		assertEquals(List.of("The form has no entry 'lines.day', and no other entry uses this value."), correction(PURCHASE, "lines.day: $doc.bankTextBeside(\"Tag\")").mistakes());
		assertEquals(List.of("The parser has no entry 'reference' that could be left out."), correction(PURCHASE, null, "reference").mistakes());
		assertEquals(List.of("'net' cannot be changed and left out."), correction(PURCHASE, "net: $doc.bankLineAmount(\"Summe\")", "net").mistakes());
		assertFalse(correction(PURCHASE, "Please take the other day.").mistakes().isEmpty());
		// A value of its own is allowed if an entry uses it.
		assertEquals(List.of(), correction(PURCHASE, "block: $doc.bankTextBeside(\"Wertstellung\")\npaymentDay: $block").mistakes());
		assertEquals("The spaces make no other expression.", 1, correction(PURCHASE, "day:   $doc.bankTextBeside( \"Handelstag\" )").mistakes().size());
	}

	public static Test suite() {
		return ParserTests.suite(TestParserCorrection.class);
	}

}
