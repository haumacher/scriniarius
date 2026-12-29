/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Block reading label/value pairs from the text of a region.
 */
public final class FieldExtractor {

	private FieldExtractor() {
		// Static functions only.
	}

	/**
	 * The non-empty lines of the given text without leading and trailing white space.
	 */
	public static List<String> lines(String text) {
		List<String> result = new ArrayList<>();
		if (text == null) {
			return result;
		}
		for (String line : text.split("\\r?\\n")) {
			String stripped = line.strip();
			if (!stripped.isEmpty()) {
				result.add(stripped);
			}
		}
		return result;
	}

	/**
	 * Reads the fields of a text in which each field is a line starting with its label, followed by
	 * its value.
	 *
	 * <p>
	 * A line starting with one of the given labels starts a field; if several labels match, the
	 * longest one wins (<code>Kurswert</code> before <code>Kurs</code>). A line starting with no label
	 * continues the field before it, if that field is one of the multi-line ones (the lines of a
	 * value are separated by a newline); otherwise the line is ignored.
	 * </p>
	 *
	 * @param text
	 *        The text, e.g. of a region.
	 * @param labels
	 *        All labels that may occur in the text.
	 * @param multilineLabels
	 *        The labels of the fields whose value may span several lines.
	 * @return The values of the fields found in the text by their label, in the order of the text. A
	 *         label that does not occur has no entry; a label without text after it has the empty
	 *         string as value.
	 */
	public static Map<String, String> fields(String text, Collection<String> labels,
			Collection<String> multilineLabels) {
		List<String> byLength = new ArrayList<>(labels);
		byLength.sort(Comparator.comparingInt(String::length).reversed());

		Map<String, String> fields = new LinkedHashMap<>();
		String current = null;
		for (String line : lines(text)) {
			String label = null;
			for (String candidate : byLength) {
				if (line.startsWith(candidate)) {
					label = candidate;
					break;
				}
			}
			if (label != null) {
				fields.put(label, line.substring(label.length()).strip());
				current = label;
			} else if (current != null && multilineLabels.contains(current)) {
				String before = fields.get(current);
				fields.put(current, before.isEmpty() ? line : before + "\n" + line);
			}
		}
		return fields;
	}
}
