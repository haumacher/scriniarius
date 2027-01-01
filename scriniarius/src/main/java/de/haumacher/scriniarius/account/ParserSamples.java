/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.dob.attr.MOPrimitive;
import com.top_logic.knowledge.search.BranchParam;
import com.top_logic.knowledge.search.RangeParam;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.scriniarius.account.ParserRequests.Tried;
import de.haumacher.scriniarius.bank.parser.BankDocuments;
import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Failure;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Problem;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Sample;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Tries;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.deleted.Restoring;
import de.haumacher.scriniarius.filing.TypeQueries;

/**
 * Other documents a new parser is tried with, all of the area of the one it is written for.
 *
 * <p>
 * Some that look similar are found before it is written and shown to the language model. The parser it writes is run on others it fits,
 * and the model gets a few of those it does not read. What the finished one does with the rest is for the person who releases it.
 * </p>
 */
final class ParserSamples {

	/** How many further documents the language model gets. Each makes every round more expensive. */
	private static final int MAX_SIMILAR = 2;

	/** How many documents of the correspondent are looked at, the newest ones, by what is stored about them. */
	private static final int SIMILAR_LIMIT = 100;

	/** How many of them are opened, to compare their beginnings. Those shown are the ones of them that differ most from each other. */
	private static final int SIMILAR_FILES = 10;

	/** How many of the words of the one with fewer words have to be in the other, too. */
	private static final double SIMILAR_WORDS = 0.6;

	/** How many documents of the area are looked at for those the parser fits, the newest ones. */
	private static final int OTHER_LIMIT = 300;

	/** With how many of these it is run. */
	private static final int OTHER_FILES = 20;

	private static final String AREA = "area";

	private static final String CORRESPONDENT = "correspondent";

	private static final String KIND = "kind";

	private static final String FINGERPRINT = "fingerprint";

	private ParserSamples() {
		// Static utility.
	}

	/**
	 * Documents of the same correspondent and kind with similar words. Empty if nobody has said who has sent the document.
	 *
	 * <p>
	 * Of these, the ones are chosen that differ most: from two that are nearly the same, nobody learns which labels a bank prints in some
	 * documents only.
	 * </p>
	 *
	 * <p>
	 * One query for at most {@value #SIMILAR_LIMIT} documents, and at most {@value #SIMILAR_FILES} files that are opened.
	 * </p>
	 */
	static List<Sample> similar(TLObject document, BinaryData file) {
		TLObject correspondent = (TLObject) document.tValueByName(CORRESPONDENT);
		if (correspondent == null) {
			return List.of();
		}
		Set<String> words = beginning(file);
		Set<String> title = words(label(document));
		Set<Object> own = Parsers.typesFor(document);
		List<TLObject> candidates = newest(CORRESPONDENT, correspondent, SIMILAR_LIMIT).stream()
			.filter(other -> isOther(document, other) && other.tValueByName(KIND) == document.tValueByName(KIND))
			.filter(other -> isUnread(other, own))
			// The sort is stable: of those with the same words, the newest are the first.
			.sorted(Comparator.comparing(other -> Double.valueOf(-common(title, words(label(other)))))).toList();
		Map<TLObject, Set<String>> found = new LinkedHashMap<>();
		Map<TLObject, BinaryData> seen = new HashMap<>(Map.of(document, file));
		int opened = 0;
		for (TLObject other : candidates) {
			BinaryData content = BankImport.file(other);
			if (content == null || !Objects.equals(content.getContentType(), file.getContentType())
				|| seen.entrySet().stream().anyMatch(known -> isSame(known.getKey(), known.getValue(), other, content))) {
				continue;
			}
			seen.put(other, content);
			Set<String> beginning = beginning(content);
			if (common(words, beginning) >= SIMILAR_WORDS) {
				found.put(other, beginning);
			}
			if (++opened == SIMILAR_FILES) {
				break;
			}
		}
		List<Sample> result = new ArrayList<>();
		List<Set<String>> chosen = new ArrayList<>(List.of(words));
		while (result.size() < MAX_SIMILAR && !found.isEmpty()) {
			// The first one of those with the same words, which has the most similar title.
			TLObject next = Collections.min(found.keySet(), Comparator.comparingDouble(other -> chosen.stream().mapToDouble(known -> shared(known, found.get(other))).max().orElse(0)));
			chosen.add(found.remove(next));
			BinaryData loaded = ParserRequests.loaded(seen.get(next));
			if (loaded != null) {
				result.add(new Sample(next, label(next), loaded));
			}
		}
		return result;
	}

	/**
	 * Whether no other one than the parsers that are to be replaced has read the document: it is something else then, unless nobody has
	 * confirmed it for that one.
	 */
	private static boolean isUnread(TLObject document, Set<Object> own) {
		TLObject part = BankRecords.part(document);
		Object type = part == null ? null : part.tValueByName(Parsers.DOCUMENT_TYPE);
		return type == null || own.contains(type) || Parsers.unreleased(document) != null;
	}

	/**
	 * What the parser does with the documents it fits, the newest first, without those it was written with.
	 *
	 * <p>
	 * Of the newest {@value #OTHER_LIMIT} documents, the beginnings are compared with the signature. The parser is run on at most
	 * {@value #OTHER_FILES}.
	 * </p>
	 */
	static List<Tried> tryOthers(WrittenParser parser, TLObject document, Collection<Sample> shown, Runnable check) {
		List<Tried> result = new ArrayList<>();
		tryOthers(parser, document, shown, check, (other, file, problems) -> result.add(new Tried(other,
			BankProblems.stored(problems == null ? List.of(I18NConstants.NO_PARSER_UNREADABLE) : problems.stream().map(Problem::reason).distinct().toList()))));
		return result;
	}

	/** The same for the author of the parser, who gets one of those it does not read. */
	static Tries tries(WrittenParser parser, TLObject document, Collection<Sample> known, Runnable check) {
		List<Failure> failed = new ArrayList<>();
		int[] passed = new int[1];
		tryOthers(parser, document, known, check, (other, file, problems) -> {
			if (problems != null && problems.isEmpty()) {
				passed[0]++;
				return;
			}
			// One that cannot be read at all is nothing to learn from.
			BinaryData loaded = problems == null ? null : ParserRequests.loaded(file);
			failed.add(new Failure(new Sample(other, label(other), loaded == null ? file : loaded), loaded == null ? List.of() : problems));
		});
		return new Tries(passed[0], failed);
	}

	/** Takes what a parser does with a document. */
	private interface Trials {

		/**
		 * @param problems
		 *        <code>null</code> if the file cannot be read.
		 */
		void add(TLObject document, BinaryData file, List<Problem> problems);
	}

	private static void tryOthers(WrittenParser parser, TLObject document, Collection<Sample> shown, Runnable check, Trials trials) {
		fitting(parser, document, shown.stream().map(Sample::source).collect(Collectors.toSet()), () -> {
			check.run();
			return false;
		}, (other, file) -> {
			List<Problem> problems;
			try {
				problems = ParserDrafter.read(parser, file, FormChecks::ofParser).problems();
			} catch (DraftException ex) {
				problems = null;
			}
			trials.add(other, file, problems);
		});
	}

	/**
	 * The documents of the area with the signature of the parser.
	 *
	 * @param isOver
	 *        Asked before each file that is opened, whether that is enough.
	 */
	static void fitting(WrittenParser parser, TLObject document, Set<?> known, BooleanSupplier isOver, BiConsumer<TLObject, BinaryData> found) {
		BinaryData own = BankImport.file(document);
		int count = 0;
		for (TLObject other : newest(AREA, (TLObject) document.tValueByName(AREA), OTHER_LIMIT)) {
			if (isOver.getAsBoolean()) {
				break;
			}
			BinaryData file = isOther(document, other) && !known.contains(other) ? BankImport.file(other) : null;
			if (file == null || isSame(document, own, other, file) || !BankDocuments.isRecognized(file, parser)) {
				continue;
			}
			found.accept(other, file);
			if (++count == OTHER_FILES) {
				break;
			}
		}
	}

	private static boolean isOther(TLObject document, TLObject other) {
		return other.tValid() && other != document && other.tValueByName(AREA) == document.tValueByName(AREA);
	}

	/** Whether both have the same file. The fingerprint alone is that of many files a bank has made with the same program. */
	private static boolean isSame(TLObject document, BinaryData file, TLObject other, BinaryData content) {
		return file != null && Objects.equals(document.tValueByName(FINGERPRINT), other.tValueByName(FINGERPRINT)) && Restoring.sameContent(file, content);
	}

	/** The documents that refer to the object, those added last first. */
	private static List<TLObject> newest(String reference, TLObject target, int limit) {
		TLClass documents = (TLClass) TLModelUtil.findType("scriniarius:Document");
		return PersistencyLayer.getKnowledgeBase().search(queryResolved(BranchParam.single, RangeParam.head, NO_QUERY_PARAMETERS,
			intersection(TypeQueries.allOfType(documents), TypeQueries.sources(documents.getPartOrFail(reference), target)),
			orderDesc(flex(MOPrimitive.LONG, "addedBefore")), TLObject.class), revisionArgs().setStopRow(limit));
	}

	private static String label(TLObject document) {
		return MetaLabelProvider.INSTANCE.getLabel(document);
	}

	private static Set<String> beginning(BinaryData file) {
		try {
			String text = BankDocuments.beginning(file);
			return text == null ? Set.of() : words(text);
		} catch (IOException | RuntimeException ex) {
			// It cannot be opened: it is like no other.
			return Set.of();
		}
	}

	/** The words of the text without those with digits, which differ from one document to the next. */
	private static Set<String> words(String text) {
		return text == null ? Set.of() : Stream.of(text.toLowerCase(Locale.ROOT).split("[\\s,;:()/]+"))
			.filter(word -> word.length() > 2 && word.chars().noneMatch(Character::isDigit)).collect(Collectors.toSet());
	}

	/** The share of the words of both that each of them has. */
	private static double shared(Set<String> first, Set<String> second) {
		long both = first.stream().filter(second::contains).count();
		return both == 0 ? 0 : both / (double) (first.size() + second.size() - both);
	}

	/** The share of the smaller set that is in the other one, too. */
	private static double common(Set<String> first, Set<String> second) {
		int size = Math.min(first.size(), second.size());
		return size == 0 ? 0 : first.stream().filter(second::contains).count() / (double) size;
	}

}
