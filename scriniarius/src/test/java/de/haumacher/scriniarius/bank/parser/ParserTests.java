/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.List;

import junit.framework.Test;
import junit.framework.TestCase;

import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;

import com.top_logic.model.search.expr.config.SearchBuilder;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.account.FormMapping;
import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * What the tests of the parser scripts share: the setup to evaluate TL-Script and the assertions on
 * a {@link ParseResult}.
 */
final class ParserTests {

	/** The mandatory entries of a result about the document itself, for a script that is about something else. */
	static final String HEAD = "\"kind\": \"AccountExport\", \"bank\": \"Test\", \"account\": {\"document\": true}, ";

	private ParserTests() {
		// Static functions only.
	}

	/**
	 * The suite of a test that evaluates TL-Script: it needs the knowledge base and the model
	 * service.
	 */
	static Test suite(Class<? extends TestCase> test) {
		return KBSetup.getSingleKBTest(test, ServiceTestSetup.createStarterFactoryForModules(
			SearchBuilder.Module.INSTANCE, ModelService.Module.INSTANCE));
	}

	static BigDecimal num(String value) {
		return new BigDecimal(value);
	}

	static void assertNumber(String expected, Object actual) {
		TestCase.assertTrue("Expected " + expected + ", found " + actual,
			actual instanceof BigDecimal && num(expected).compareTo((BigDecimal) actual) == 0);
	}

	/** Asserts that the result has exactly the given checks and all of them passed. */
	static void assertPassed(ParseResult result, String... checkNames) {
		TestCase.assertEquals(List.of(checkNames), result.checks().stream().map(CheckResult::name).toList());
		TestCase.assertEquals(List.of(), result.failedChecks());
		TestCase.assertTrue(result.allChecksPassed());
	}

	/** Asserts that exactly the given check failed and returns it. */
	static CheckResult assertFailed(ParseResult result, String checkName) {
		TestCase.assertEquals(List.of(checkName), result.failedChecks().stream().map(CheckResult::name).toList());
		return result.check(checkName);
	}

	/** Asserts that parsing fails with the given reason. */
	static DocumentParseException assertFails(Reason reason, String type, byte[] content, String fileName) {
		try {
			ParseResult result = DocumentParser.getInstance().parse(type, content, fileName);
			TestCase.fail("Expected failure " + reason + ", got " + result);
			return null;
		} catch (DocumentParseException ex) {
			TestCase.assertEquals(ex.getMessage(), reason, ex.getReason());
			TestCase.assertEquals(type, ex.getDocumentType());
			return ex;
		}
	}

	/** Asserts that parsing the same content twice gives equal results, and returns the result. */
	static ParseResult assertDeterministic(String type, byte[] content, String fileName)
			throws DocumentParseException {
		ParseResult first = DocumentParser.getInstance().parse(type, content, fileName);
		ParseResult second = DocumentParser.getInstance().parse(type, content.clone(), fileName);
		TestCase.assertEquals(first, second);
		TestCase.assertEquals(first.toString(), second.toString());
		TestCase.assertEquals(first.hashCode(), second.hashCode());
		FormMapping.assertKept(first);
		return first;
	}
}
