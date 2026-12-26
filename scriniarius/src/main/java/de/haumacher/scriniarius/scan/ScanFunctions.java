/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import com.top_logic.basic.CollectionUtil;
import com.top_logic.basic.StringServices;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.error.TopLogicException;

/**
 * TL-Script functions scanning paper with a scanner connected to the machine the application runs
 * on: a single page, or the stack of sheets in the document feeder.
 *
 * <p>
 * The scanner is called through the program <code>scanimage</code> of SANE, which must be installed
 * on that machine.
 * </p>
 */
@ScriptPrefix("scan")
public class ScanFunctions extends TLScriptFunctions {

	/** The program scanning a page. */
	public static final String SCAN_COMMAND = "scanimage";

	/** The content type of a scanned page. */
	public static final String PAGE_CONTENT_TYPE = "image/jpeg";

	/** The file name of a scanned page. */
	public static final String PAGE_NAME = "scan.jpg";

	/** The time in seconds after which the scan of a page is given up. */
	public static final int TIMEOUT_SECONDS = 180;

	/** The time in seconds after which the scan of a stack of sheets is given up. */
	public static final int STACK_TIMEOUT_SECONDS = 1800;

	/** The time in seconds after which the search for scanners or the question to one is given up. */
	public static final int SEARCH_TIMEOUT_SECONDS = 30;

	/** The share of dark points from which on a page is not blank, if none is given. */
	public static final double DEFAULT_BLANK_SHARE = 0.0002;

	private static final int DEFAULT_RESOLUTION = 300;

	/** The share of the width and height of a page left out at each edge when looking for writing. */
	private static final double BLANK_MARGIN = 0.08;

	/** Every how many points in each direction a page is looked at when looking for writing. */
	private static final int BLANK_STEP = 3;

	/** The brightness, of 255, below which a point is dark. */
	private static final int DARK_BRIGHTNESS = 128;

	/** An option among the further options: a word, in which double quotes enclose parts with spaces. */
	private static final Pattern OPTION = Pattern.compile("(?:[^\\s\"]|\"[^\"]*\")+");

	/** A value passed to the scan program: no option of its own, no control character. */
	private static final Pattern PLAIN_VALUE = Pattern.compile("[^-\\p{Cntrl}][^\\p{Cntrl}]*");

	/**
	 * Scans the page lying on the scanner, or all sheets lying in its document feeder.
	 *
	 * <p>
	 * Example: <code>scanPages("airscan:e0:Brother ADS-4300N", 300, "Color", true, true, 210, 297)</code>
	 * </p>
	 *
	 * @param device
	 *        The name of the scanner as <code>scanimage -L</code> lists it. Without a name, the
	 *        default scanner is used.
	 * @param resolution
	 *        The resolution in dots per inch. Without a value, 300.
	 * @param mode
	 *        The scan mode: <code>Color</code>, <code>Gray</code> or <code>Lineart</code>. Without a
	 *        value, the default of the scanner. A scanner that knows no black and white scans in
	 *        gray.
	 * @param feeder
	 *        Whether the paper is taken from the document feeder, and not from the glass.
	 * @param duplex
	 *        Whether the feeder scans both sides of each sheet: two pages of the result are one
	 *        sheet.
	 * @param width
	 *        The width of the paper in millimeters. Without a value, all the scanner can take.
	 * @param height
	 *        The height of the paper in millimeters. Without a value, all the scanner can take.
	 * @param options
	 *        Further options of <code>scanimage</code>, separated by spaces, for example
	 *        <code>--brightness 10</code>. A value with spaces is written in double quotes. They
	 *        take precedence over the other settings.
	 * @return The scanned pages as JPEG pictures, in the order of the stack.
	 */
	@Label("Scan pages")
	public static List<BinaryData> pages(String device, Double resolution, String mode, Boolean feeder, Boolean duplex,
			Double width, Double height, String options) {
		boolean fromFeeder = Boolean.TRUE.equals(feeder);
		try {
			List<String> command = command(device, scannerOptions(device), resolution, mode, fromFeeder,
				Boolean.TRUE.equals(duplex), width, height, options);
			return fromFeeder ? stack(command) : List.of(single(command));
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
	}

	private static BinaryData single(List<String> command) throws IOException {
		File page = File.createTempFile("scan", ".jpg");
		try {
			command.add("--output-file=" + page.getAbsolutePath());
			run(command, TIMEOUT_SECONDS, ProcessBuilder.Redirect.DISCARD, () -> page.length() > 0);
			return page(page);
		} finally {
			Files.deleteIfExists(page.toPath());
		}
	}

	private static List<BinaryData> stack(List<String> command) throws IOException {
		Path directory = Files.createTempDirectory("scan");
		try {
			command.add("--batch=" + directory.resolve("%06d.jpg"));
			run(command, STACK_TIMEOUT_SECONDS, ProcessBuilder.Redirect.DISCARD,
				() -> directory.toFile().list().length > 0);
			File[] files = directory.toFile().listFiles();
			Arrays.sort(files);
			List<BinaryData> pages = new ArrayList<>();
			for (File file : files) {
				pages.add(page(file));
			}
			return pages;
		} finally {
			for (File file : directory.toFile().listFiles()) {
				Files.deleteIfExists(file.toPath());
			}
			Files.deleteIfExists(directory);
		}
	}

	/** Asks the scanner what it offers. */
	private static ScannerOptions scannerOptions(String device) throws IOException {
		return new ScannerOptions(new ScannerSearch(SCAN_COMMAND, TIMEOUT_SECONDS).options(device));
	}

	/**
	 * Searches the network and the ports of the machine for scanners, which takes some seconds.
	 *
	 * @param known
	 *        The device names of the scanners already set up.
	 * @return For each scanner found a map with its <code>name</code>, its <code>device</code> name
	 *         and <code>known</code>, whether it is already set up.
	 */
	@Label("Find scanners")
	public static List<Map<String, Object>> find(List<String> known) {
		List<String> devices = CollectionUtil.nonNull(known).stream()
			.filter(device -> !StringServices.isEmpty(device))
			.toList();
		try {
			List<Map<String, Object>> result = new ArrayList<>();
			for (FoundScanner scanner : search().find()) {
				result.add(Map.of(
					"name", scanner.name(),
					"device", scanner.device(),
					"known", devices.stream().anyMatch(scanner::isDevice)));
			}
			return result;
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
	}

	/**
	 * Asks a scanner what it offers.
	 *
	 * @param device
	 *        The device name of the scanner.
	 * @return The answer, to be read with <code>scanSources</code>, <code>scanModes</code>,
	 *         <code>scanResolutions</code> and <code>scanSettings</code>.
	 */
	@Label("Options of a scanner")
	public static String options(@Mandatory String device) {
		try {
			return search().options(device);
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
	}

	/**
	 * Looks for a network scanner speaking eSCL at the given address. Fails if none answers there.
	 *
	 * <p>
	 * Example: <code>scanAt("192.168.1.83")</code>
	 * </p>
	 *
	 * @param address
	 *        An IP address or a host name, without scheme, port and path.
	 * @return A map with the <code>device</code> name of the scanner and its <code>options</code> as
	 *         <code>scanOptions</code> delivers them.
	 */
	@Label("Scanner at an address")
	public static Map<String, String> at(@Mandatory String address) {
		try {
			ScannerSearch.Answer answer = search().at(address);
			return Map.of("device", answer.device(), "options", answer.options());
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
	}

	private static ScannerSearch search() {
		return new ScannerSearch(SCAN_COMMAND, SEARCH_TIMEOUT_SECONDS);
	}

	/**
	 * The paper sources a scanner offers: <code>Glass</code>, <code>Feeder</code> and
	 * <code>FeederBothSides</code>.
	 *
	 * @param options
	 *        What <code>scanOptions</code> delivered. Without a value, all sources.
	 */
	@SideEffectFree
	@Label("Paper sources of a scanner")
	public static List<String> sources(String options) {
		return StringServices.isEmpty(options) ? ScannerOptions.PAPER_SOURCES
			: new ScannerOptions(options).paperSources();
	}

	/**
	 * The scan modes a scanner offers: <code>Color</code>, <code>Gray</code> and
	 * <code>Lineart</code>.
	 *
	 * @param options
	 *        What <code>scanOptions</code> delivered. Without a value, all modes.
	 */
	@SideEffectFree
	@Label("Scan modes of a scanner")
	public static List<String> modes(String options) {
		return StringServices.isEmpty(options) ? ScannerOptions.SCAN_MODES : new ScannerOptions(options).scanModes();
	}

	/**
	 * The resolutions a scanner offers, in dots per inch.
	 *
	 * @param options
	 *        What <code>scanOptions</code> delivered.
	 * @return An empty list, if nothing is known about the resolutions, so that any may be used.
	 */
	@SideEffectFree
	@Label("Resolutions of a scanner")
	public static List<Integer> resolutions(String options) {
		return StringServices.isEmpty(options) ? List.of() : new ScannerOptions(options).resolutions();
	}

	/**
	 * The settings to use a scanner with: the given ones, as far as the scanner offers them, else
	 * the best it offers.
	 *
	 * @param options
	 *        What <code>scanOptions</code> delivered.
	 * @param source
	 *        The wanted paper source, one of <code>scanSources</code>.
	 * @param mode
	 *        The wanted scan mode, one of <code>scanModes</code>.
	 * @param resolution
	 *        The wanted resolution in dots per inch.
	 * @return A map with the <code>source</code>, the <code>mode</code> and the
	 *         <code>resolution</code>.
	 */
	@SideEffectFree
	@Label("Settings for a scanner")
	public static Map<String, Object> settings(@Mandatory String options, String source, String mode,
			Integer resolution) {
		ScannerOptions scanner = new ScannerOptions(options);
		return Map.of(
			"source", scanner.paperSource(source),
			"mode", scanner.scanMode(mode),
			"resolution", scanner.resolution(resolution));
	}

	/**
	 * Whether a scanned page is blank: practically nothing is written on it.
	 *
	 * <p>
	 * The page counts as blank, if less than the given share of its points is dark. A margin of the
	 * page is not looked at, so that punch holes and the shadow of the paper edge do not count.
	 * </p>
	 *
	 * <p>
	 * Example: <code>$pages.filter(page -> !scanBlank($page))</code>
	 * </p>
	 *
	 * @param page
	 *        The page as a picture.
	 * @param share
	 *        The share of dark points from which on a page is not blank. Without a value, 0.0002: a
	 *        single written word is enough.
	 * @return Whether the page is blank.
	 */
	@SideEffectFree
	@Label("Whether a scanned page is blank")
	public static boolean blank(@Mandatory BinaryData page, Double share) {
		BufferedImage image;
		try (InputStream in = page.getStream()) {
			image = ImageIO.read(in);
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
		if (image == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_PICTURE__NAME.fill(page.getName()));
		}
		int marginX = (int) (image.getWidth() * BLANK_MARGIN);
		int marginY = (int) (image.getHeight() * BLANK_MARGIN);
		long points = 0;
		long dark = 0;
		for (int y = marginY; y < image.getHeight() - marginY; y += BLANK_STEP) {
			for (int x = marginX; x < image.getWidth() - marginX; x += BLANK_STEP) {
				int rgb = image.getRGB(x, y);
				int brightness = (((rgb >> 16) & 0xFF) * 299 + ((rgb >> 8) & 0xFF) * 587 + (rgb & 0xFF) * 114) / 1000;
				points++;
				if (brightness < DARK_BRIGHTNESS) {
					dark++;
				}
			}
		}
		double limit = share == null ? DEFAULT_BLANK_SHARE : share.doubleValue();
		return points == 0 || ((double) dark) / points < limit;
	}

	private static List<String> program(String device) {
		List<String> command = new ArrayList<>();
		command.add(SCAN_COMMAND);
		if (!StringServices.isEmpty(device)) {
			command.add("--device-name=" + plain(device));
		}
		return command;
	}

	/**
	 * The call of the scan program for the given settings, without the place the pages go to.
	 *
	 * @param scanner
	 *        What the scanner offers.
	 */
	static List<String> command(String device, ScannerOptions scanner, Double resolution, String mode, boolean feeder,
			boolean duplex, Double width, Double height, String options) {
		List<String> command = program(device);
		command.add("--format=jpeg");
		// The source comes first: the scanner may offer another size and other resolutions for it.
		String source = scanner.source(feeder, duplex);
		if (source != null) {
			command.add("--source=" + plain(source));
		}
		int dpi = resolution == null ? DEFAULT_RESOLUTION : resolution.intValue();
		command.add("--resolution=" + dpi);
		String scanMode = StringServices.isEmpty(mode) ? null : scanner.mode(mode);
		if (scanMode != null) {
			command.add("--mode=" + plain(scanMode));
		}
		if (feeder && width != null) {
			double offset = scanner.feederOffset(width);
			if (offset > 0) {
				addSize(command, scanner, "l", Math.round(offset * 100) / 100.0);
			}
		}
		addSize(command, scanner, "x", width);
		addSize(command, scanner, "y", height);
		if (!StringServices.isEmpty(options)) {
			Matcher option = OPTION.matcher(options);
			while (option.find()) {
				command.add(option.group().replace("\"", ""));
			}
		}
		return command;
	}

	private static void addSize(List<String> command, ScannerOptions scanner, String option, Double millimeters) {
		if (millimeters != null && scanner.has(option)) {
			command.add("-" + option);
			command.add(millimeters.toString());
		}
	}

	/**
	 * Runs the scan program and fails with what it reported, if it failed or delivered nothing.
	 */
	private static void run(List<String> command, int timeoutSeconds, ProcessBuilder.Redirect output,
			BooleanSupplier delivered) throws IOException {
		try (ScanCall call = new ScanCall(command, output)) {
			call.await(TimeUnit.SECONDS.toMillis(timeoutSeconds), timeoutSeconds, delivered);
		}
	}

	private static BinaryData page(File file) throws IOException {
		return BinaryDataFactory.createBinaryData(Files.readAllBytes(file.toPath()), PAGE_CONTENT_TYPE, PAGE_NAME);
	}

	/**
	 * Checks that the value can be passed to the scan program as part of an argument.
	 */
	static String plain(String value) {
		if (!PLAIN_VALUE.matcher(value).matches()) {
			throw new TopLogicException(I18NConstants.ERROR_INVALID_SCAN_OPTION__VALUE.fill(value));
		}
		return value;
	}

}
