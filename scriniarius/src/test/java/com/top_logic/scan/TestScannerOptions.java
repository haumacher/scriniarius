/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scan;

import java.util.List;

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

	private static void assertFails(String message, Runnable operation) {
		try {
			operation.run();
		} catch (TopLogicException ex) {
			return;
		}
		fail(message);
	}

}
