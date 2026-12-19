package de.haumacher.scriniarius.scan;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import com.top_logic.basic.StringServices;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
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

	private static final int DEFAULT_RESOLUTION = 300;

	/** A value passed to the scan program: no option of its own, no control character. */
	private static final Pattern PLAIN_VALUE = Pattern.compile("[^-\\p{Cntrl}][^\\p{Cntrl}]*");

	/**
	 * Scans the page lying on the scanner.
	 *
	 * <p>
	 * Example: <code>scanPage("airscan:w1:EPSON ET-2710 Series", 300, "Color")</code>
	 * </p>
	 *
	 * @param device
	 *        The name of the scanner as <code>scanimage -L</code> lists it. Without a name, the
	 *        default scanner is used.
	 * @param resolution
	 *        The resolution in dots per inch. Without a value, 300.
	 * @param mode
	 *        The scan mode of the scanner, usually <code>Color</code>, <code>Gray</code> or
	 *        <code>Lineart</code>. Without a value, the default of the scanner.
	 * @param options
	 *        Further options of <code>scanimage</code>, separated by spaces, for example
	 *        <code>-x 210 -y 297</code>.
	 * @return The scanned page as a JPEG picture.
	 */
	@Label("Scan a page")
	public static BinaryData page(String device, Double resolution, String mode, String options) {
		List<String> command = command(device, resolution, mode, options);
		try {
			File page = File.createTempFile("scan", ".jpg");
			try {
				command.add("--output-file=" + page.getAbsolutePath());
				run(command, TIMEOUT_SECONDS, () -> page.length() > 0);
				return page(page);
			} finally {
				Files.deleteIfExists(page.toPath());
			}
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
	}

	/**
	 * Scans all sheets lying in the document feeder of the scanner.
	 *
	 * <p>
	 * Example: <code>scanStack("airscan:e0:Brother ADS-4300N", 300, "Color", "ADF Duplex")</code>
	 * </p>
	 *
	 * @param device
	 *        The name of the scanner as <code>scanimage -L</code> lists it. Without a name, the
	 *        default scanner is used.
	 * @param resolution
	 *        The resolution in dots per inch. Without a value, 300.
	 * @param mode
	 *        The scan mode of the scanner, usually <code>Color</code>, <code>Gray</code> or
	 *        <code>Lineart</code>. Without a value, the default of the scanner.
	 * @param source
	 *        The name of the document feeder among the sources of the scanner, as
	 *        <code>scanimage --help</code> lists them for the device, for example <code>ADF</code>
	 *        or <code>ADF Duplex</code>.
	 * @param options
	 *        Further options of <code>scanimage</code>, separated by spaces.
	 * @return The scanned pages as JPEG pictures, in the order of the stack.
	 */
	@Label("Scan a stack of sheets")
	public static List<BinaryData> stack(String device, Double resolution, String mode, @Mandatory String source,
			String options) {
		List<String> command = command(device, resolution, mode, options);
		command.add("--source=" + plain(source));
		try {
			Path directory = Files.createTempDirectory("scan");
			try {
				command.add("--batch=" + directory.resolve("%06d.jpg"));
				run(command, STACK_TIMEOUT_SECONDS, () -> directory.toFile().list().length > 0);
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
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
	}

	private static List<String> command(String device, Double resolution, String mode, String options) {
		List<String> command = new ArrayList<>();
		command.add(SCAN_COMMAND);
		if (!StringServices.isEmpty(device)) {
			command.add("--device-name=" + plain(device));
		}
		int dpi = resolution == null ? DEFAULT_RESOLUTION : resolution.intValue();
		command.add("--resolution=" + dpi);
		if (!StringServices.isEmpty(mode)) {
			command.add("--mode=" + plain(mode));
		}
		command.add("--format=jpeg");
		if (!StringServices.isEmpty(options)) {
			for (String option : options.trim().split("\\s+")) {
				command.add(option);
			}
		}
		return command;
	}

	/**
	 * Runs the scan program and fails with what it reported, if it failed or delivered nothing.
	 */
	private static void run(List<String> command, int timeoutSeconds, BooleanSupplier delivered) throws IOException {
		File errors = File.createTempFile("scan", ".log");
		try {
			Process process = start(command, errors);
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

	private static Process start(List<String> command, File errors) {
		try {
			return new ProcessBuilder(command)
				.redirectOutput(ProcessBuilder.Redirect.DISCARD)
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
