/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.top_logic.util.error.TopLogicException;

/**
 * What a scanner offers, as <code>scanimage --all-options</code> lists it.
 *
 * <p>
 * Scanners call their sources as they like, and not each of them knows each scan mode. What a scan
 * asks for is translated here to what the scanner at hand understands.
 * </p>
 */
class ScannerOptions {

	/** The scan mode in black and white. */
	static final String LINEART = "Lineart";

	/** The scan mode in shades of gray. */
	static final String GRAY = "Gray";

	/**
	 * A line describing an option, for example <code>--source ADF|ADF Duplex [ADF]</code>,
	 * <code>-x 0..215.9mm [215.9]</code> or <code>--preview[=(yes|no)] [no]</code>.
	 */
	private static final Pattern OPTION =
		Pattern.compile("^\\s+--?([\\w-]+)(?:\\[=\\(|\\s)(.+?)(?:\\)\\])?\\s+\\[([^\\]]*)\\].*$", Pattern.MULTILINE);

	/** How scanners call a document feeder: "ADF", "Automatic Document Feeder". */
	private static final Pattern FEEDER = Pattern.compile("adf|feeder", Pattern.CASE_INSENSITIVE);

	/** How scanners call a feeder scanning both sides of a sheet: "ADF Duplex". */
	private static final Pattern DUPLEX = Pattern.compile("duplex", Pattern.CASE_INSENSITIVE);

	private static final Pattern MAXIMUM = Pattern.compile("\\.\\.(\\d+(?:\\.\\d+)?)");

	private final Map<String, String> _values = new LinkedHashMap<>();

	private final Map<String, String> _defaults = new LinkedHashMap<>();

	/**
	 * Creates {@link ScannerOptions} from the output of <code>scanimage --all-options</code>.
	 */
	ScannerOptions(String listing) {
		Matcher line = OPTION.matcher(listing);
		while (line.find()) {
			// The scan program refuses to set an option listed as inactive.
			if (!line.group().stripTrailing().endsWith("[inactive]")) {
				_values.put(line.group(1), line.group(2));
				_defaults.put(line.group(1), line.group(3));
			}
		}
	}

	/** Whether the scanner has the option with the given name. */
	boolean has(String name) {
		return _values.containsKey(name);
	}

	/**
	 * How far from the left a sheet of the given width lies in the feeder, in millimeters.
	 *
	 * <p>
	 * A feeder may guide a sheet narrower than itself in the middle or on the right.
	 * </p>
	 */
	double feederOffset(double width) {
		Matcher maximum = MAXIMUM.matcher(_values.getOrDefault("x", ""));
		if (!has("l") || !maximum.find()) {
			return 0;
		}
		double room = Math.max(0, Double.parseDouble(maximum.group(1)) - width);
		return switch (_defaults.getOrDefault("adf-justification-x", "")) {
			case "center" -> room / 2;
			case "right" -> room;
			default -> 0;
		};
	}

	/** The words to choose from for the option with the given name. */
	List<String> choices(String name) {
		String values = _values.get(name);
		return values == null ? List.of() : List.of(values.split("\\|"));
	}

	/**
	 * The name of the source taking the paper from the feeder or from the glass.
	 *
	 * @return <code>null</code>, if the scanner has nothing to choose there.
	 */
	String source(boolean feeder, boolean duplex) {
		List<String> sources = new ArrayList<>(choices("source"));
		sources.removeIf(source -> FEEDER.matcher(source).find() != feeder);
		if (!feeder) {
			// A scanner without a name for its glass has only one.
			return sources.isEmpty() ? null : sources.get(0);
		}
		if (sources.isEmpty()) {
			throw new TopLogicException(I18NConstants.ERROR_NO_FEEDER);
		}
		for (String source : sources) {
			if (DUPLEX.matcher(source).find() == duplex) {
				return source;
			}
		}
		if (duplex) {
			// The front sides alone would be taken for the two sides of half as many sheets.
			throw new TopLogicException(I18NConstants.ERROR_NO_DUPLEX);
		}
		return sources.get(0);
	}

	/**
	 * The scan mode of the scanner for the given one: gray, where the scanner knows no black and
	 * white.
	 *
	 * @return <code>null</code>, if the scanner has no such mode, so that it uses its default.
	 */
	String mode(String wanted) {
		List<String> modes = choices("mode");
		for (String mode : modes) {
			if (mode.equalsIgnoreCase(wanted)) {
				return mode;
			}
		}
		return LINEART.equalsIgnoreCase(wanted) ? mode(GRAY) : null;
	}

}
