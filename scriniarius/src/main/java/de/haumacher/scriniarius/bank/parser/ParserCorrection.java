/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.util.Resources;

import de.haumacher.scriniarius.bank.parser.FormReading.Difference;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Checks;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Problem;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.FormReader.Form;

/**
 * Another way to find some entries of a {@link WrittenParser}, asked for by a person who has seen a wrong value.
 *
 * <p>
 * Only single entries are changed, added or left out; the signature and all others stay. {@link #tryOn} and {@link #tryOnOther} compare what both
 * parsers read in a document. A correction has to pass the same checks as a new parser.
 * </p>
 *
 * <p>
 * All texts are for the assistant that makes the correction. They may quote the document.
 * </p>
 */
public final class ParserCorrection {

	/** What the assistant is told about a parser that would not be released any more as it is. */
	private static final String NOT_BECAUSE = "This is not because of a change, the parser does not pass as it is: ";

	/** Behind a problem another expression may solve, but that this one has not caused. */
	private static final String AS_BEFORE = " (The parser without the change has this problem, too.)";

	/** How much of a document is described. */
	private static final int MAX_DOCUMENT = 9_000;

	/**
	 * What a correction changes in a document.
	 *
	 * @param changes
	 *        A line for each entry that has another value now.
	 * @param before
	 *        What speaks against booking what the former parser reads.
	 * @param problems
	 *        The same for the corrected one.
	 * @param unrelated
	 *        What speaks against the corrected parser whatever is changed: the signature, or an expression nobody has changed. Only for the document the
	 *        correction is made for.
	 * @param values
	 *        The corrected entries that have a value in the document.
	 * @param trial
	 *        What the corrected parser does with the document.
	 */
	public record Effect(List<String> changes, List<String> before, List<String> problems, List<String> unrelated, Set<String> values, Trial trial) {

		/** Whether the document is not read any more. */
		public boolean isBroken() {
			return before.isEmpty() && !problems.isEmpty();
		}
	}

	private final WrittenParser _former;

	private final WrittenParser _parser;

	/** The entries with another expression. */
	private final Set<String> _entries;

	private final Set<String> _leftOut;

	private final List<String> _mistakes;

	/**
	 * Creates a {@link ParserCorrection}.
	 *
	 * @param former
	 *        The parser to correct. It has a {@link WrittenParser#kind()}.
	 * @param documentType
	 *        That of the corrected one.
	 * @param entries
	 *        The changed and added entries, in the form of a script.
	 * @param leftOut
	 *        The names of those the parser is to do without.
	 */
	public ParserCorrection(WrittenParser former, String documentType, String entries, Collection<String> leftOut) {
		_former = former;
		_leftOut = new LinkedHashSet<>(leftOut);
		_mistakes = new ArrayList<>();
		FormScript before = FormScript.of(former.script());
		FormScript changes = FormScript.of(entries == null ? "" : entries.lines().filter(line -> !line.strip().startsWith("```")).collect(Collectors.joining("\n")));
		_entries = new LinkedHashSet<>(changes.expressions().keySet());
		if (!_entries.isEmpty() || _leftOut.isEmpty()) {
			_mistakes.addAll(changes.mistakes());
		}
		_leftOut.stream().filter(name -> !before.expressions().containsKey(name)).forEach(name -> _mistakes.add("The parser has no entry '" + name + "' that could be left out."));
		_leftOut.stream().filter(_entries::contains).forEach(name -> _mistakes.add("'" + name + "' cannot be changed and left out."));
		String script = before.with(changes);
		if (!_leftOut.isEmpty()) {
			script = FormScript.of(script).without(_leftOut, former.kind());
		}
		FormScript corrected = FormScript.of(script);
		Set<String> used = corrected.used();
		_entries.stream().filter(name -> !isEntry(name, former.kind()) && !used.contains(name))
			.forEach(name -> _mistakes.add("The form has no entry '" + name + "', and no other entry uses this value."));
		_leftOut.stream().filter(used::contains).forEach(name -> _mistakes.add("'" + name + "' cannot be left out: another entry uses it."));
		if (_mistakes.isEmpty() && corrected.expressions().keySet().equals(before.expressions().keySet())
			&& corrected.expressions().keySet().stream().allMatch(name -> corrected.normalized(name).equals(before.normalized(name)))) {
			_mistakes.add("Nothing is changed: the parser has these expressions already.");
		}
		_parser = new WrittenParser(documentType, former.kind(), former.signature(), script);
	}

	private static boolean isEntry(String name, DocumentKind kind) {
		List<String> entries = Form.of(kind).entries();
		int dot = name.indexOf('.');
		return dot < 0 ? entries.contains(name)
			: entries.contains(name.substring(0, dot)) && FormReader.LISTS.contains(name.substring(0, dot)) && FormReader.entriesOf(name.substring(0, dot)).contains(name.substring(dot + 1));
	}

	/** The parser with the changed entries. */
	public WrittenParser parser() {
		return _parser;
	}

	/** The entries with another expression, or a new one. */
	public Set<String> entries() {
		return _entries;
	}

	/** The entries the parser does without now. */
	public Set<String> leftOut() {
		return _leftOut;
	}

	/** Why there is nothing to try. */
	public List<String> mistakes() {
		return _mistakes;
	}

	/**
	 * Runs both parsers on the document the correction is made for.
	 *
	 * @param names
	 *        Names of persons that must not be in the parser.
	 * @throws DraftException
	 *         If the file cannot be read.
	 */
	public Effect tryOn(BinaryData file, Collection<String> names, Checks checks) {
		DocumentText document = ParserDrafter.open(file);
		Effect effect = tryOn(document, checks);
		List<String> problems = new ArrayList<>(effect.problems().stream().map(problem -> effect.before().contains(problem) ? problem + AS_BEFORE : problem).toList());
		Set<String> former = new HashSet<>(texts(ParserDrafter.script(_former, document, ParserDrafter.read(_former, file, checks), names)));
		List<String> unrelated = new ArrayList<>(ofSignature(_parser, file, document));
		for (String problem : texts(ParserDrafter.script(_parser, document, effect.trial(), names))) {
			if (former.contains(problem)) {
				unrelated.add(ofExpression(problem));
			} else {
				problems.add(problem);
			}
		}
		for (String name : _leftOut) {
			if (ParserDrafter.isNeeded(_parser, document, name, checks)) {
				problems.add("'" + name + "' cannot be left out: a check compares something with it, or it is booked.");
			}
		}
		return new Effect(effect.changes(), effect.before(), problems, unrelated, effect.values(), effect.trial());
	}

	/** What is wrong with the signature. No correction changes it: the rules were others when the parser was released. */
	private static List<String> ofSignature(WrittenParser parser, BinaryData file, DocumentText document) {
		return texts(ParserDrafter.signature(parser, file, document)).stream()
			.map(problem -> NOT_BECAUSE + problem + " No other expression helps. An administrator can have the parser written again on the page of the parsers.").toList();
	}

	private static String ofExpression(String problem) {
		return NOT_BECAUSE + problem + " Correct this expression as well. If that does not help: An administrator can have the parser written again on the page of the parsers.";
	}

	/** Runs both parsers on another document. */
	public Effect tryOnOther(BinaryData file, Checks checks) {
		return tryOn(ParserDrafter.open(file), checks);
	}

	private Effect tryOn(DocumentText document, Checks checks) {
		FormReading before = read(_former, document);
		FormReading after = read(_parser, document);
		Trial trial = ParserDrafter.trial(_parser, document, after, checks);
		return new Effect(FormReading.changes(before, after), texts(ParserDrafter.trial(_former, document, before, checks).problems()), texts(trial.problems()), List.of(),
			_entries.stream().filter(after::hasValue).collect(Collectors.toSet()), trial);
	}

	private static FormReading read(WrittenParser parser, DocumentText document) {
		return FormScript.of(parser.script()).read(document, parser.kind());
	}

	/**
	 * The values that the second parser reads otherwise in the document than the first one. None if they fill in different forms, or if one of them is of a former version.
	 *
	 * @throws DraftException
	 *         If the file cannot be read.
	 */
	public static List<Difference> compare(WrittenParser first, WrittenParser second, BinaryData file) {
		if (first.kind() == null || first.kind() != second.kind()) {
			return List.of();
		}
		DocumentText document = ParserDrafter.open(file);
		return FormReading.differences(read(first, document), read(second, document));
	}

	/** The names of the entries two parsers find in different ways, also of those only one of them has. */
	public static Set<String> differences(WrittenParser first, WrittenParser second) {
		FormScript before = FormScript.of(first.script());
		FormScript after = FormScript.of(second.script());
		Set<String> names = new LinkedHashSet<>(before.expressions().keySet());
		names.addAll(after.expressions().keySet());
		return names.stream().filter(name -> isEntry(name, second.kind()) && !before.normalized(name).equals(after.normalized(name))).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** The expressions of a parser with what each of them reads in a document, the document as they see it, and how an expression is written. */
	public static String describe(WrittenParser parser, BinaryData file, Collection<String> names, Checks checks) {
		DocumentText document = ParserDrafter.open(file);
		FormReading reading = read(parser, document);
		Trial trial = ParserDrafter.trial(parser, document, reading, checks);
		List<String> problems = new ArrayList<>(texts(trial.problems()));
		problems.addAll(ofSignature(parser, file, document));
		texts(ParserDrafter.script(parser, document, trial, names)).forEach(problem -> problems.add(ofExpression(problem)));
		return "## Entries\n\n" + parser.script().strip() + "\n\n## What they read in this document\n\n" + FormReading.table(List.of(reading))
			+ "\n\n## Problems\n\n" + (problems.isEmpty() ? "None" : "- " + String.join("\n- ", problems)) + "\n\n## The document\n\n" + ParserDrafter.shorten(ParserDrafter.text(document), MAX_DOCUMENT).strip()
			+ "\n\n## Entries of this form\n\n" + ParserDrafter.guide(parser.kind(), document.isPdf());
	}

	/** What the values say already has only a text for the user. */
	private static List<String> texts(List<Problem> problems) {
		Resources english = Resources.getInstance(Locale.ENGLISH);
		return problems.stream().map(problem -> problem.message() == null ? english.getString(problem.reason()) : problem.message()).distinct().toList();
	}

}
