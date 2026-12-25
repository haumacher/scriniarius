/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import com.top_logic.util.error.TopLogicException;

/**
 * Test for {@link ScannerOptions} and the call of the scan program {@link ScanFunctions} makes of
 * them.
 */
public class TestScannerOptions extends TestCase {

	/** What <code>scanimage --all-options</code> prints for a scanner with nothing but a feeder. */
	private static final String FEEDER_SCANNER = """

		All options specific to device `airscan:e0:Brother ADS-4300N':
		  Standard:
		    --resolution 75|150|200|240|300|400|500|600dpi [300]
		        Sets the resolution of the scanned image.
		    --mode Color|Gray [Color]
		        Selects the scan mode (e.g., lineart, monochrome, or color).
		    --source ADF|ADF Duplex [ADF]
		        Selects the scan source (such as a document-feeder).
		  Geometry:
		    -l 0..215.9mm [0]
		        Top-left x position of scan area.
		    -x 0..215.9mm [215.9]
		        Width of scan-area.
		    -y 0..3098.8mm [3098.8]
		        Height of scan-area.
		  Enhancement:
		    --negative[=(yes|no)] [no]
		        Swap black and white
		    --adf-justification-x <string> [center] [read-only]
		        ADF width justification (left/right/center)
		""";

	private static final String FLATBED_SCANNER = """
		All options specific to device `snapscan:libusb:001:020':
		  Scan Mode:
		    --resolution auto||50|75|100|150|200|300|450|600dpi [300]
		        Sets the resolution of the scanned image.
		    --mode auto|Color|Halftone|Gray|Lineart [Color]
		        Selects the scan mode.
		    --source Flatbed|Transparency Adapter [inactive]
		        Selects the scan source.
		""";

	public void testReadsOptions() {
		ScannerOptions options = new ScannerOptions(FEEDER_SCANNER);

		assertEquals(List.of("ADF", "ADF Duplex"), options.choices("source"));
		assertEquals(List.of("yes", "no"), options.choices("negative"));
		assertTrue(options.has("x"));
		assertFalse(options.has("z"));
		assertFalse("An inactive option cannot be set.", new ScannerOptions(FLATBED_SCANNER).has("source"));
	}

	public void testSource() {
		ScannerOptions scanner = new ScannerOptions(FEEDER_SCANNER);
		assertEquals("ADF", scanner.source(true, false));
		assertEquals("ADF Duplex", scanner.source(true, true));
		assertNull("Nothing names the glass.", scanner.source(false, false));

		ScannerOptions office = new ScannerOptions("    --source Flatbed|Automatic Document Feeder [Flatbed]\n");
		assertEquals("Flatbed", office.source(false, false));
		assertEquals("Automatic Document Feeder", office.source(true, false));
		assertFails("Front sides must not pass for both sides.", () -> office.source(true, true));
		assertFails("No feeder.", () -> new ScannerOptions(FLATBED_SCANNER).source(true, false));
	}

	public void testMode() {
		ScannerOptions scanner = new ScannerOptions(FEEDER_SCANNER);
		assertEquals("Color", scanner.mode("Color"));
		assertEquals("Gray, where there is no black and white.", "Gray", scanner.mode("Lineart"));
		assertEquals("Lineart", new ScannerOptions(FLATBED_SCANNER).mode("Lineart"));
		assertNull(new ScannerOptions("").mode("Lineart"));
	}

	public void testCommand() {
		assertEquals(
			List.of("scanimage", "--device-name=airscan:e0:Brother ADS-4300N", "--format=jpeg", "--source=ADF Duplex",
				"--resolution=200", "--mode=Gray", "-l", "2.95", "-x", "210.0", "-y", "297.0", "-y", "100"),
			ScanFunctions.command("airscan:e0:Brother ADS-4300N", new ScannerOptions(FEEDER_SCANNER), 200.0, "Lineart",
				true, true, 210.0, 297.0, "-y 100"));

		assertEquals("Only what the scanner offers.",
			List.of("scanimage", "--format=jpeg", "--resolution=300", "--mode=Color"),
			ScanFunctions.command(null, new ScannerOptions(FLATBED_SCANNER), null, "Color", false, false, 210.0, 297.0,
				null));
	}

	public void testOffered() {
		ScannerOptions feeder = new ScannerOptions(FEEDER_SCANNER);
		assertEquals(List.of("FeederBothSides", "Feeder"), feeder.paperSources());
		assertEquals(List.of("Color", "Gray"), feeder.scanModes());
		assertEquals(List.of(75, 150, 200, 240, 300, 400, 500, 600), feeder.resolutions());

		ScannerOptions flatbed = new ScannerOptions(FLATBED_SCANNER);
		assertEquals("The source cannot be chosen.", List.of("Glass"), flatbed.paperSources());
		assertEquals(List.of("Color", "Gray", "Lineart"), flatbed.scanModes());
		assertEquals(List.of(50, 75, 100, 150, 200, 300, 450, 600), flatbed.resolutions());

		assertEquals(List.of("Feeder", "Glass"),
			new ScannerOptions("    --source Flatbed|Automatic Document Feeder [Flatbed]\n").paperSources());
		assertEquals("Not one side with a feeder that always scans both.", List.of("FeederBothSides"),
			new ScannerOptions("    --source auto|ADF Duplex [auto]\n").paperSources());
	}

	public void testOfferedResolutionsOfRange() {
		assertEquals(List.of(100, 150, 200, 300),
			new ScannerOptions("    --resolution 80..300dpi (in steps of 1) [80]\n").resolutions());
	}

	public void testNothingToChoose() {
		ScannerOptions scanner = new ScannerOptions("""
			    --resolution {no_stringlist} [300]
			    --mode {no_stringlist} [Color]
			    --source {no_stringlist} [ADF]
			""");
		assertEquals(List.of(), scanner.choices("source"));
		assertNull(scanner.source(false, false));
		assertEquals(List.of("Glass"), scanner.paperSources());
		assertEquals(List.of("Color", "Gray", "Lineart"), scanner.scanModes());
		assertEquals(List.of(), scanner.resolutions());
	}

	/** Without a wanted setting, the best the scanner offers. */
	public void testDefaultSettings() {
		assertEquals(Map.of("source", "FeederBothSides", "mode", "Color", "resolution", 300),
			ScanFunctions.settings(FEEDER_SCANNER, null, null, null));
		assertEquals(Map.of("source", "Glass", "mode", "Color", "resolution", 300),
			ScanFunctions.settings(FLATBED_SCANNER, null, null, null));
		assertEquals("A device that states nothing.", Map.of("source", "Glass", "mode", "Color", "resolution", 300),
			ScanFunctions.settings("All options specific to device `x':\n", null, null, null));
		assertEquals("The nearest resolution.", Map.of("source", "Glass", "mode", "Gray", "resolution", 240),
			ScanFunctions.settings("    --resolution 100|240|600dpi [100]\n    --mode Gray|Lineart [Gray]\n", null,
				null, null));
	}

	/** Only what is not offered is replaced. */
	public void testWantedSettings() {
		assertEquals(Map.of("source", "Feeder", "mode", "Gray", "resolution", 200),
			ScanFunctions.settings(FEEDER_SCANNER, "Feeder", "Gray", 200));
		assertEquals(Map.of("source", "FeederBothSides", "mode", "Color", "resolution", 300),
			ScanFunctions.settings(FEEDER_SCANNER, "Glass", "Lineart", 137));
		assertEquals("Any resolution, if none is stated.", 137,
			ScanFunctions.settings("x", "Glass", "Lineart", 137).get("resolution"));
	}

	/** A scanner set up without the search offers everything. */
	public void testNothingKnown() {
		assertEquals(3, ScanFunctions.sources(null).size());
		assertEquals(3, ScanFunctions.modes("").size());
		assertEquals(List.of(), ScanFunctions.resolutions(null));
	}

	private static void assertFails(String message, Runnable operation) {
		try {
			operation.run();
		} catch (TopLogicException ex) {
			return;
		}
		fail(message);
	}

}
