/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.util.ArrayList;
import java.util.Comparator;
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

	/** What stands in place of the words, if there is nothing to choose from. */
	private static final String NO_CHOICE = "{no_stringlist}";

	/** A source or resolution the scanner chooses itself. */
	private static final String AUTO = "auto";

	/** The paper lying on the scanner, the classifier of the setting. */
	static final String GLASS = "Glass";

	/** The paper lying in the feeder, the classifier of the setting. */
	static final String FEEDER_FRONT = "Feeder";

	/** The feeder scanning both sides of a sheet, the classifier of the setting. */
	static final String FEEDER_BOTH_SIDES = "FeederBothSides";

	/** The paper sources, the best one first. */
	static final List<String> PAPER_SOURCES = List.of(FEEDER_BOTH_SIDES, FEEDER_FRONT, GLASS);

	/** The scan modes, the best one first. */
	static final List<String> SCAN_MODES = List.of("Color", GRAY, LINEART);

	/** The resolutions to choose from, if the scanner knows any within a range. */
	private static final List<Integer> USUAL_RESOLUTIONS = List.of(75, 100, 150, 200, 300, 400, 600, 1200);

	/** The resolution a new scanner is set to, if possible. */
	private static final int USUAL_RESOLUTION = 300;

	/** A range of resolutions: <code>75..1200dpi (in steps of 1)</code>. */
	private static final Pattern RANGE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\.\\.(\\d+(?:\\.\\d+)?)");

	private static final Pattern RESOLUTION = Pattern.compile("(\\d+)(?:dpi)?");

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
		return values == null || values.equals(NO_CHOICE) ? List.of() : List.of(values.split("\\|"));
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

	/**
	 * The {@link #PAPER_SOURCES} the scanner offers.
	 *
	 * <p>
	 * A scanner that states no sources has only its glass.
	 * </p>
	 */
	List<String> paperSources() {
		boolean glass = false;
		boolean front = false;
		boolean both = false;
		for (String source : choices("source")) {
			if (!FEEDER.matcher(source).find()) {
				glass |= !source.isEmpty() && !AUTO.equalsIgnoreCase(source);
			} else if (DUPLEX.matcher(source).find()) {
				both = true;
			} else {
				front = true;
			}
		}
		List<String> result = new ArrayList<>(PAPER_SOURCES);
		if (!both) {
			result.remove(FEEDER_BOTH_SIDES);
		}
		if (!front) {
			result.remove(FEEDER_FRONT);
		}
		if (!glass && (front || both)) {
			result.remove(GLASS);
		}
		return result;
	}

	/**
	 * The {@link #SCAN_MODES} the scanner offers; all of them, if it states none of them.
	 */
	List<String> scanModes() {
		List<String> result = SCAN_MODES.stream()
			.filter(mode -> choices("mode").stream().anyMatch(mode::equalsIgnoreCase))
			.toList();
		return result.isEmpty() ? SCAN_MODES : result;
	}

	/**
	 * The resolutions to choose from, in dots per inch.
	 *
	 * @return An empty list, if the scanner states none, so that any number may be entered.
	 */
	List<Integer> resolutions() {
		String values = _values.getOrDefault("resolution", "");
		Matcher range = RANGE.matcher(values);
		if (range.find()) {
			double min = Double.parseDouble(range.group(1));
			double max = Double.parseDouble(range.group(2));
			return USUAL_RESOLUTIONS.stream().filter(dpi -> min <= dpi && dpi <= max).toList();
		}
		return choices("resolution").stream()
			.map(RESOLUTION::matcher)
			.filter(Matcher::matches)
			.map(dpi -> Integer.valueOf(dpi.group(1)))
			.toList();
	}

	/** The given paper source, if the scanner offers it, else the best one it offers. */
	String paperSource(String wanted) {
		return offered(wanted, paperSources());
	}

	/** The given scan mode, if the scanner offers it, else the best one it offers. */
	String scanMode(String wanted) {
		return offered(wanted, scanModes());
	}

	private static String offered(String wanted, List<String> offered) {
		return wanted != null && offered.contains(wanted) ? wanted : offered.get(0);
	}

	/**
	 * The given resolution, if the scanner offers it, else 300 or the offered one next to it.
	 *
	 * @param wanted
	 *        May be <code>null</code>.
	 */
	int resolution(Integer wanted) {
		List<Integer> offered = resolutions();
		if (wanted != null && (offered.isEmpty() || offered.contains(wanted))) {
			return wanted;
		}
		return offered.stream()
			.min(Comparator.comparingInt(dpi -> Math.abs(dpi - USUAL_RESOLUTION)))
			.orElse(USUAL_RESOLUTION);
	}

}
