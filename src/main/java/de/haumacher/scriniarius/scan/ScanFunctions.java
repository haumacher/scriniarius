package de.haumacher.scriniarius.scan;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.top_logic.basic.StringServices;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.error.TopLogicException;

/**
 * TL-Script functions scanning paper with a scanner connected to the machine the application runs
 * on.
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

	/** The time in seconds after which a scan is given up. */
	public static final int TIMEOUT_SECONDS = 180;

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

		try {
			File page = File.createTempFile("scan", ".jpg");
			File errors = File.createTempFile("scan", ".log");
			try {
				command.add("--output-file=" + page.getAbsolutePath());
				Process process = start(command, errors);
				if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
					process.destroyForcibly();
					throw new TopLogicException(I18NConstants.ERROR_SCAN_TIMEOUT__SECONDS.fill(TIMEOUT_SECONDS));
				}
				if (process.exitValue() != 0 || page.length() == 0) {
					String message = Files.readString(errors.toPath(), StandardCharsets.UTF_8).trim();
					throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(message));
				}
				return BinaryDataFactory.createBinaryData(Files.readAllBytes(page.toPath()), PAGE_CONTENT_TYPE,
					PAGE_NAME);
			} finally {
				Files.deleteIfExists(page.toPath());
				Files.deleteIfExists(errors.toPath());
			}
		} catch (IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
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
