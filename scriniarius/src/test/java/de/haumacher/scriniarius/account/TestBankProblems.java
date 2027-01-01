/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import junit.framework.TestCase;

import de.haumacher.scriniarius.bank.parser.BankDocuments;
import de.haumacher.scriniarius.bank.parser.DocumentChecks;
import de.haumacher.scriniarius.bank.parser.result.FormReader;

/**
 * Every check of the shipped parsers has a text for the user.
 */
public class TestBankProblems extends TestCase {

	private static final Pattern CHECK = Pattern.compile("bankCheck(?:Near)?\\(\\s*\"([^\"]+)\"");

	public void testTexts() throws Exception {
		Set<String> names = new TreeSet<>();
		for (String script : List.of("ING/Kontoauszug", "ING/Umsatzanzeige", "PayPal/Aktivitaeten", "ING/Wertpapierabrechnung", "ING/Ertragsabrechnung", "ING/Bestandsveraenderung",
			"ING/Jahresdepotauszug", "ING/Depotbewertung", "ING/Bestandsdetails", "ING/Kostenaufstellung", "ING/Orderstreichung")) {
			Matcher matcher = CHECK.matcher(Files.readString(Path.of("src/main/webapp/WEB-INF/parsers/" + script + ".tlscript")));
			while (matcher.find()) {
				names.add(matcher.group(1));
			}
		}
		assertTrue(names.toString(), names.size() > 10);
		names.removeAll(BankProblems.CHECKS.keySet());
		assertEquals("Checks without a text.", Set.of(), names);
	}

	/** Each check a parser may name has a text for having passed, too, unless it can only fail. */
	public void testPassedChecks() {
		for (String name : BankProblems.CHECKS.keySet()) {
			if (name.startsWith(FormReader.MISSING) || name.startsWith(FormReader.UNREAD) || Set.of(DocumentChecks.COMPLETE, DocumentChecks.ONE_ACCOUNT, BankDocuments.UNKNOWN_TEXTS).contains(name)) {
				// Is stated only if something is missing or wrong.
				continue;
			}
			assertEquals(name, name.equals(Parsers.KIND_CHECK), BankProblems.passedCheck(name) == null);
		}
		assertNull("What a parser calls its own check stays.", BankProblems.passedCheck("sum of the tips"));
		assertEquals("sum of the tips\nand another", BankProblems.passed("sum of the tips\nand another"));
		assertNull(BankProblems.passed(null));
	}

}
