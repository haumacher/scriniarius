/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scan;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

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
		File listing = File.createTempFile("scan", ".txt");
		try {
			List<String> command = new ArrayList<>(program(device));
			command.add("--all-options");
			run(command, TIMEOUT_SECONDS, ProcessBuilder.Redirect.to(listing), () -> listing.length() > 0);
			return new ScannerOptions(Files.readString(listing.toPath(), StandardCharsets.UTF_8));
		} finally {
			Files.deleteIfExists(listing.toPath());
		}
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
		File errors = File.createTempFile("scan", ".log");
		try {
			Process process = start(command, output, errors);
			if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				throw new TopLogicException(I18NConstants.ERROR_SCAN_TIMEOUT__SECONDS.fill(timeoutSeconds));
			}
			if (process.exitValue() != 0 || !delivered.getAsBoolean()) {
				String message = Files.readString(errors.toPath(), StandardCharsets.UTF_8).trim();
				throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(message));
			}
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		} finally {
			Files.deleteIfExists(errors.toPath());
		}
	}

	private static BinaryData page(File file) throws IOException {
		return BinaryDataFactory.createBinaryData(Files.readAllBytes(file.toPath()), PAGE_CONTENT_TYPE, PAGE_NAME);
	}

	private static Process start(List<String> command, ProcessBuilder.Redirect output, File errors) {
		try {
			return new ProcessBuilder(command)
				.redirectOutput(output)
				.redirectError(errors)
				.start();
		} catch (IOException ex) {
			throw new TopLogicException(
				I18NConstants.ERROR_SCAN_NOT_STARTED__COMMAND_MSG.fill(SCAN_COMMAND, ex.getMessage()), ex);
		}
	}

	private static String plain(String value) {
		if (!PLAIN_VALUE.matcher(value).matches()) {
			throw new TopLogicException(I18NConstants.ERROR_INVALID_SCAN_OPTION__VALUE.fill(value));
		}
		return value;
	}

}
