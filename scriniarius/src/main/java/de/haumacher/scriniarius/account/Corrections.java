/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;

import de.haumacher.scriniarius.account.ParserRequests.Tried;
import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.ParserCorrection;
import de.haumacher.scriniarius.bank.parser.ParserCorrection.Effect;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Draft;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Trial;

/**
 * Corrects single entries of a written parser, for a person who has seen a wrong value in a document.
 *
 * <p>
 * The assistant does that with the tools of <code>scriniarius.parsers.config.xml</code>: it reads the parser, tries other expressions, and has the
 * result stored as a draft. That replaces the former parser when an administrator releases it, and passes the same checks as one the language model
 * has written. All answers are texts for the assistant.
 * </p>
 *
 * <p>
 * They only tell about documents the user may see: with a count of the others, somebody could find out step by step what those print. Whether one of them would not be read any
 * more is only said when a correction is saved that nothing else speaks against. The administrator who releases the parser gets the numbers ({@link ParserReplacement}).
 * </p>
 */
final class Corrections {

	/** With how many other documents a correction is tried. */
	private static final int MAX_OTHERS = 20;

	/** How long that may take, in milliseconds: somebody waits for the answer. */
	private static final long MAX_TIME = 20_000;

	/** Of how many documents the answer says what changes. */
	private static final int MAX_SHOWN = 3;

	/**
	 * What is corrected.
	 *
	 * @param parser
	 *        <code>null</code> if there is nothing that can be corrected.
	 * @param refusal
	 *        Why not.
	 */
	private record Base(TLObject parser, String refusal) {

		static Base refused(String reason) {
			return new Base(null, reason);
		}

		boolean isDraft() {
			return Parsers.isIn(parser, Parsers.DRAFT);
		}

		/** The released parser that the corrected one replaces. */
		TLObject replaced() {
			return isDraft() ? Parsers.replaced(parser) : parser;
		}
	}

	/** A correction with what it does to the document and to others. */
	private record Attempt(Base base, ParserCorrection correction, Effect own, Others others) {
		// Pure data.
	}

	private Corrections() {
		// Static utility.
	}

	// What there is

	private static Base base(TLObject document) {
		if (BankImport.file(document) == null) {
			return Base.refused("The document has no file.");
		}
		Object filing = document.tValueByName("filingState");
		if (filing == Parsers.filingState("pending") || filing == Parsers.filingState("reading")) {
			return Base.refused("The document is being read. Try it again when that is done.");
		}
		if (ParserRequests.isRunning(ParserRequests.of(document))) {
			return Base.refused("The language model is writing a parser for this document. Nothing can be corrected until it is done.");
		}
		TLObject parser = Parsers.draftOf(document);
		if (parser == null) {
			Object type = typeOf(document);
			if (type == null) {
				return Base.refused("No parser has read this document, and none waits for its release. " + instead(document));
			}
			parser = Parsers.active().stream().filter(active -> Parsers.types(active).contains(type)).findFirst().orElse(null);
			if (parser == null) {
				return Base.refused("The document was read by the parser '" + type + "', which belongs to the application or is not in use any more. That one cannot be changed here. " + instead(document));
			}
		}
		return parser.tValueByName(Parsers.KIND) == null
			? Base.refused("The parser '" + parser.tValueByName(Parsers.DOCUMENT_TYPE) + "' was written by a former version, and its entries cannot be changed one by one. "
				+ "An administrator can have it written again on the page of the parsers.")
			: new Base(parser, null);
	}

	private static Object typeOf(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part == null ? null : part.tValueByName(Parsers.DOCUMENT_TYPE);
	}

	/** What the user can do if there is no parser to correct. */
	private static String instead(TLObject document) {
		ResKey refusal = ParserRequests.refusal(document);
		return refusal == null ? "On the page of the document, the user can have the language model write one."
			: "This user cannot have one written for it either: " + Resources.getInstance(Locale.ENGLISH).getString(refusal);
	}

	static boolean isPossible(TLObject document) {
		return base(document).parser() != null;
	}

	/** What the parser of the document reads, and how. */
	static String describe(TLObject document) {
		Base base = base(document);
		if (base.parser() == null) {
			return base.refusal();
		}
		TLObject parser = base.parser();
		String leftOut = (String) parser.tValueByName(Parsers.LEFT_OUT);
		try {
			return "Parser '" + parser.tValueByName(Parsers.DOCUMENT_TYPE) + "', " + (base.isDraft() ? "waits for its release, not in use" : "released, in use") + "\nKind: "
				+ BankForms.documentKind(parser).scriptName() + "\nLeft out, since nothing was found for them: " + (leftOut == null ? "nothing" : leftOut.replace("\n", ", "))
				+ "\n\n" + ParserCorrection.describe(Parsers.toParser(parser), BankImport.file(document), Parsers.names(document), FormChecks::ofParser);
		} catch (DraftException ex) {
			return "The file of the document cannot be read.";
		}
	}

	// Trying

	/** What a correction would change. Nothing is stored. */
	static String tryOut(TLObject document, String entries, String leaveOut) {
		Base base = base(document);
		if (base.parser() == null) {
			return base.refusal();
		}
		try {
			Attempt attempt = attempt(document, base, entries, leaveOut);
			if (attempt.own() == null) {
				return "Nothing was tried:\n" + list(attempt.correction().mistakes());
			}
			List<String> refusals = refusals(document, attempt);
			return text(attempt) + "\n\n## Saving\n\n" + (refusals.isEmpty() ? "It can be saved, unless a document the user has no access to would not be read any more." : "It would be refused:\n" + list(refusals));
		} catch (DraftException ex) {
			return "The file of the document cannot be read.";
		}
	}

	/**
	 * Stores a correction as a draft, unless something speaks against it.
	 *
	 * @return <code>saved</code> and a <code>text</code>. What is wrong is no exception: its message would be logged, and it may quote the document.
	 */
	static Map<String, Object> save(TLObject document, String entries, String leaveOut) {
		Base base = base(document);
		if (base.parser() == null) {
			return answer(false, base.refusal());
		}
		try {
			Attempt attempt = attempt(document, base, entries, leaveOut);
			if (attempt.own() == null) {
				return answer(false, "Nothing was saved:\n" + list(attempt.correction().mistakes()));
			}
			List<String> refusals = refusals(document, attempt);
			if (!refusals.isEmpty()) {
				return answer(false, "Nothing was saved:\n" + list(refusals) + "\n\n" + text(attempt));
			}
			if (attempt.others().breaksHidden(attempt.correction())) {
				return answer(false, "Nothing was saved:\n- At least one document the user has no access to would not be read any more.\n\n" + text(attempt));
			}
			TLObject parser = store(document, attempt);
			return answer(true, "Saved as the parser '" + parser.tValueByName(Parsers.DOCUMENT_TYPE) + "'. It waits for its release on the page of the parsers in the administration, "
				+ (Parsers.isKeeper() ? "which this user can do there" : "which only an administrator can do")
				+ ". Until then, documents are read as before, and nothing that is booked changes.\n\n" + text(attempt));
		} catch (DraftException ex) {
			return answer(false, "Nothing was saved: the file of the document cannot be read.");
		}
	}

	private static Map<String, Object> answer(boolean saved, String text) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("saved", Boolean.valueOf(saved));
		result.put("text", text);
		return result;
	}

	private static TLObject store(TLObject document, Attempt attempt) {
		ParserCorrection correction = attempt.correction();
		String former = (String) attempt.base().parser().tValueByName(Parsers.LEFT_OUT);
		Set<String> leftOut = new LinkedHashSet<>(former == null ? List.of() : former.lines().toList());
		leftOut.addAll(correction.leftOut());
		leftOut.removeAll(correction.entries());
		return ParserRequests.store(document, new Draft(correction.parser(), leftOut, List.of(), List.of()), attempt.base().replaced(), attempt.own().trial().result(),
			attempt.others()._tried);
	}

	private static Attempt attempt(TLObject document, Base base, String entries, String leaveOut) {
		String type = (String) base.parser().tValueByName(Parsers.DOCUMENT_TYPE);
		ParserCorrection correction = new ParserCorrection(Parsers.toParser(base.parser()),
			base.isDraft() ? type : ParserDrafter.unused(type.replaceFirst("-\\d+$", ""), Parsers.usedTypes()), entries,
			leaveOut == null ? List.of() : Stream.of(leaveOut.split("[,;\\s]+")).filter(name -> !name.isEmpty()).toList());
		if (!correction.mistakes().isEmpty()) {
			return new Attempt(base, correction, null, null);
		}
		Effect own = correction.tryOn(BankImport.file(document), Parsers.names(document), FormChecks::ofParser);
		return new Attempt(base, correction, own, new Others(document, base, correction));
	}

	/** Why the correction is not stored. */
	private static List<String> refusals(TLObject document, Attempt attempt) {
		List<String> result = new ArrayList<>(attempt.own().problems());
		result.addAll(attempt.own().unrelated());
		Others others = attempt.others();
		if (others._broken > 0) {
			result.add("Documents that were read before would not be read any more: " + others._broken);
		}
		attempt.correction().entries().stream().filter(name -> !attempt.own().values().contains(name) && !others._values.contains(name) && isShown(attempt, name))
			.forEach(name -> result.add("'" + name + "' finds nothing, neither in this document nor in another one the user has access to."));
		TLObject replaced = attempt.base().replaced();
		if (result.isEmpty()) {
			// This opens further files.
			String other = Parsers.fitsOther(attempt.correction().parser(), document, replaced, Corrections::isVisible);
			if (other != null) {
				result.add("It would also book documents of the parser '" + other + "'.");
			}
		}
		if (replaced != null && Parsers.all().stream()
			.anyMatch(parser -> Parsers.isIn(parser, Parsers.DRAFT) && Parsers.replaced(parser) == replaced && parser.tValueByName(Parsers.SAMPLE) != document)) {
			result.add("Another correction of this parser, made with another document, waits for its release. An administrator has to release or delete it first.");
		}
		return result;
	}

	/** Whether the name is that of an entry. Any other value is there for the entries that use it. */
	private static boolean isShown(Attempt attempt, String name) {
		return ParserCorrection.differences(Parsers.toParser(attempt.base().parser()), attempt.correction().parser()).contains(name);
	}

	private static String text(Attempt attempt) {
		Effect own = attempt.own();
		List<String> problems = Stream.concat(own.problems().stream(), own.unrelated().stream()).toList();
		return "## This document, before -> after\n\n" + (own.changes().isEmpty() ? "No value changes." : list(own.changes())) + "\n\n## Problems\n\n"
			+ (problems.isEmpty() ? "None" : list(problems)) + "\n\n## Other documents of this parser\n\n" + attempt.others().text();
	}

	private static String list(Collection<String> lines) {
		return lines.stream().map(line -> "- " + line).collect(Collectors.joining("\n"));
	}

	private static boolean isVisible(TLObject document) {
		Person user = TLContext.currentUser();
		return user == null || ModelAccessRights.getInstance().isAllowed(user, document, SimpleBoundCommandGroup.READ);
	}

	/** What a correction does to the other documents of the parser the user may see. */
	private static final class Others {

		private final List<Tried> _tried = new ArrayList<>();

		/** The corrected entries that have a value in one of them. */
		private final Set<String> _values = new LinkedHashSet<>();

		private final List<String> _shown = new ArrayList<>();

		private int _count;

		private int _broken;

		private int _changed;

		/** Those the user may not see. */
		private final List<TLObject> _hidden;

		private final int _left;

		Others(TLObject document, Base base, ParserCorrection correction) {
			long end = System.currentTimeMillis() + MAX_TIME;
			Set<TLObject> all = documents(document, base);
			Set<TLObject> documents = all.stream().filter(Corrections::isVisible).collect(Collectors.toCollection(LinkedHashSet::new));
			_hidden = all.stream().filter(other -> !documents.contains(other)).toList();
			for (TLObject other : documents) {
				if (_count == MAX_OTHERS || System.currentTimeMillis() > end) {
					break;
				}
				tryOn(other, BankImport.file(other), correction);
			}
			_left = documents.size() - _count;
			if (base.isDraft() && _left == 0) {
				// Nothing was read with it yet.
				ParserSamples.fitting(correction.parser(), document, all, () -> _count == MAX_OTHERS || System.currentTimeMillis() > end,
					(other, file) -> tryOn(other, file, correction));
			}
		}

		/** Whether a document the user may not see is not read any more. It tries as many of them as of the others. */
		boolean breaksHidden(ParserCorrection correction) {
			long end = System.currentTimeMillis() + MAX_TIME;
			for (TLObject other : _hidden.subList(0, Math.min(_hidden.size(), MAX_OTHERS))) {
				if (System.currentTimeMillis() > end) {
					break;
				}
				try {
					if (correction.tryOnOther(BankImport.file(other), FormChecks::ofParser).isBroken()) {
						return true;
					}
				} catch (DraftException ex) {
					// The former one did not read it either.
				}
			}
			return false;
		}

		/** Those somebody has confirmed come first, then those of the same area. */
		private static Set<TLObject> documents(TLObject document, Base base) {
			List<TLObject> parsers = Parsers.chain(base.parser());
			Set<TLObject> result = new LinkedHashSet<>();
			for (TLObject parser : parsers) {
				if (parser.tValueByName(Parsers.SAMPLE) instanceof TLObject sample) {
					result.add(sample);
				}
				result.addAll(Parsers.confirmed(parser));
			}
			List<TLObject> read = BankRecords.readBy(Parsers.types(base.parser())).stream().map(TLObject::tContainer).filter(other -> other != null).toList();
			Object area = document.tValueByName("area");
			read.stream().filter(other -> other.tValueByName("area") == area).forEach(result::add);
			result.addAll(read);
			result.remove(document);
			result.removeIf(other -> BankImport.file(other) == null);
			return result;
		}

		private void tryOn(TLObject other, BinaryData file, ParserCorrection correction) {
			_count++;
			Effect effect;
			try {
				effect = correction.tryOnOther(file, FormChecks::ofParser);
			} catch (DraftException ex) {
				// The former one did not read it either.
				_tried.add(new Tried(other, BankProblems.stored(List.of(I18NConstants.NO_PARSER_UNREADABLE))));
				return;
			}
			Trial trial = effect.trial();
			_tried.add(new Tried(other, BankProblems.stored(trial.reasons())));
			_values.addAll(effect.values());
			if (!effect.isBroken() && effect.changes().isEmpty()) {
				return;
			}
			if (effect.isBroken()) {
				_broken++;
			} else {
				_changed++;
			}
			if (_shown.size() < MAX_SHOWN) {
				_shown.add("'" + MetaLabelProvider.INSTANCE.getLabel(other) + "' " + (effect.isBroken() ? "is not read any more:\n" + list(effect.problems()) : "changes:\n" + list(effect.changes())));
			}
		}

		String text() {
			StringBuilder result = new StringBuilder("Tried: " + _count + ", with other values: " + _changed + ", not read any more: " + _broken);
			if (_left > 0) {
				result.append("\nNot tried: ").append(_left);
			}
			result.append("\nOnly documents the user has access to are counted. There may be others the user has no access to. They are tried when the correction is saved.");
			_shown.forEach(shown -> result.append("\n\n").append(shown));
			int further = _changed + _broken - _shown.size();
			if (further > 0) {
				result.append("\n\nand ").append(further).append(" more");
			}
			return result.toString();
		}
	}

}
