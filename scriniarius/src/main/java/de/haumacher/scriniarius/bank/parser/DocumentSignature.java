/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * What the text of a document has to contain for its parser script to be tried: the cheap test that sorts
 * out everything that comes from no bank.
 *
 * <p>
 * It is a text file beside the script. Its first line is the format, <code>pdf</code> or <code>text</code>;
 * each further line is a text the document must contain, with alternatives separated by <code>|</code>.
 * Lines beginning with <code>#</code> and empty ones do not count. Texts are compared without white space
 * and case, since a PDF often has each word on its own.
 * </p>
 *
 * @param pdf
 *        Whether the script reads a PDF; otherwise a text file.
 * @param required
 *        What the document must contain, prepared by {@link #normalize(String)}: of each list one text.
 */
record DocumentSignature(boolean pdf, List<List<String>> required) {

	/**
	 * Reads the content of a signature file.
	 *
	 * @throws IllegalArgumentException
	 *         If it is none.
	 */
	static DocumentSignature parse(String content) {
		List<String> lines = content.lines().map(String::strip)
			.filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
		if (lines.size() < 2 || !lines.get(0).equals("pdf") && !lines.get(0).equals("text")) {
			throw new IllegalArgumentException(
				"A signature begins with the line 'pdf' or 'text', followed by at least one line with a text to find.");
		}
		List<List<String>> required = lines.stream().skip(1)
			.map(line -> Stream.of(line.split("\\|")).map(DocumentSignature::normalize).toList()).toList();
		if (required.stream().anyMatch(texts -> texts.contains(""))) {
			throw new IllegalArgumentException("A signature has an empty alternative.");
		}
		return new DocumentSignature(lines.get(0).equals("pdf"), required);
	}

	/**
	 * Whether a document may be of this type.
	 *
	 * @param normalizedText
	 *        The text of its beginning, prepared by {@link #normalize(String)}.
	 */
	boolean matches(boolean isPdf, String normalizedText) {
		return isPdf == pdf && required.stream().allMatch(texts -> texts.stream().anyMatch(normalizedText::contains));
	}

	/** A text without white space and case. */
	static String normalize(String text) {
		StringBuilder result = new StringBuilder(text.length());
		text.chars().filter(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c))
			.forEach(c -> result.append((char) c));
		return result.toString().toLowerCase(Locale.ROOT);
	}
}
