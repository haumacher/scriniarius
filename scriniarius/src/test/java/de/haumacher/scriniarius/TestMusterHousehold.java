/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.execution.AgentExecutionStore;
import com.top_logic.basic.util.ResourcesModule;

import de.haumacher.scriniarius.MusterHousehold.Phase;

/**
 * Plays the steps of the invented Muster household in <code>src/test/musterhaushalt</code>, all phases one after the
 * other in the same archive, and checks that the steps, their files and this test still belong together.
 */
public class TestMusterHousehold extends BasicTestCase {

	private static final Pattern CASE = Pattern.compile("^## ([0-9]+\\.[0-9]+) ", Pattern.MULTILINE);

	private static final Pattern DOCUMENT = Pattern.compile("[\\w-]+\\.(?:pdf|csv|xml)");

	private static final Pattern IBAN = Pattern.compile("DE[0-9]{2}(?: [0-9]{4}){4} [0-9]{2}");

	/** The phases in their order. A new one is added here. */
	static List<Phase> phases(MusterHousehold household) {
		return List.of(new MusterAccounts(household), new MusterBankDocuments(household), new MusterAssignment(household),
			new MusterContracts(household), new MusterPortfolio(household), new MusterEvaluations(household));
	}

	@Override
	protected void tearDown() throws Exception {
		FilingFixture.awaitRead();
		super.tearDown();
	}

	/** The whole household from the empty archive to the end of the last phase. */
	public void testHousehold() throws Exception {
		MusterHousehold household = new MusterHousehold();
		for (Phase phase : phases(household)) {
			assertEquals("The cases in the steps of " + phase.folder(), found(CASE, 1, MusterHousehold.steps(phase.folder())),
				List.copyOf(phase.cases().keySet()));
			phase.play(household);
		}
	}

	/** The committed documents are those {@link MusterFiles} makes, and the steps name each of them and no other. */
	public void testDocuments() throws IOException {
		Map<String, byte[]> made = MusterFiles.all();
		Set<String> committed = new TreeSet<>();
		try (Stream<Path> files = Files.walk(MusterFiles.HOUSEHOLD)) {
			files.filter(file -> DOCUMENT.matcher(file.getFileName().toString()).matches())
				.forEach(file -> committed.add(MusterFiles.HOUSEHOLD.relativize(file).toString().replace('\\', '/')));
		}
		assertEquals(made.keySet(), committed);

		Set<String> named = new TreeSet<>();
		try (Stream<Path> folders = Files.list(MusterFiles.HOUSEHOLD)) {
			for (Path folder : folders.filter(Files::isDirectory).toList()) {
				String name = folder.getFileName().toString();
				found(DOCUMENT, 0, MusterHousehold.steps(name)).forEach(file -> named.add(name + "/" + file));
			}
		}
		assertEquals(made.keySet(), named);

		for (Map.Entry<String, byte[]> file : made.entrySet()) {
			assertTrue("Start MusterFiles again: " + file.getKey(),
				Arrays.equals(file.getValue(), Files.readAllBytes(MusterFiles.HOUSEHOLD.resolve(file.getKey()))));
		}
	}

	/** The account numbers have valid check digits and a bank code that is invented. */
	public void testAccountNumbers() throws IOException {
		List<String> numbers = new ArrayList<>(found(IBAN, 0, Files.readString(MusterFiles.HOUSEHOLD.resolve("README.md"))));
		assertFalse(numbers.isEmpty());
		assertEquals("Each is used once.", numbers.size(), Set.copyOf(numbers).size());
		for (String number : numbers) {
			String digits = number.replace(" ", "");
			assertTrue(number, digits.startsWith("9990", 4));
			// The letters DE count as 13 and 14, behind the rest.
			assertEquals(number, 1, new BigInteger(digits.substring(4) + "1314" + digits.substring(2, 4)).mod(BigInteger.valueOf(97)).intValue());
		}
		for (Phase phase : phases(null)) {
			assertTrue(numbers.containsAll(found(IBAN, 0, MusterHousehold.steps(phase.folder()))));
		}
	}

	private static List<String> found(Pattern pattern, int group, String text) {
		return pattern.matcher(text).results().map(match -> match.group(group)).collect(Collectors.toList());
	}

	/** The services of the filing, with the reading of the documents and what a tool of the assistant needs. */
	public static Test suite() {
		return FilingFixture.readingSuite(TestMusterHousehold.class, AgentExecutionStore.Module.INSTANCE, ResourcesModule.Module.INSTANCE);
	}

}
