/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;

/**
 * Test for the TL-Script functions giving a scanner its device and offering its settings, called by
 * a user of the archive.
 */
public class TestScannerSetUp extends BasicTestCase {

	private static final String FEEDER = """
		    --resolution 75|150|200|300|600dpi [300]
		    --mode Color|Gray [Color]
		    --source ADF|ADF Duplex [ADF]
		""";

	private static final String FLATBED = """
		    --resolution 100..400dpi (in steps of 1) [100]
		    --mode Gray|Lineart [Gray]
		""";

	private static final String SETTINGS = """
		s -> [$s.get(`scan:ScannerProfile#name`), $s.get(`scan:ScannerProfile#device`),
		  $s.get(`scan:ScannerProfile#source`).get(`tl.model:TLClassifier#name`),
		  $s.get(`scan:ScannerProfile#mode`).get(`tl.model:TLClassifier#name`),
		  toString($s.get(`scan:ScannerProfile#resolution`)),
		  $s.get(`scan:ScannerProfile#paperSize`).get(`tl.model:TLClassifier#name`),
		  $s.get(`scan:ScannerProfile#skipBlankPages`),
		  $s.get(`scan:ScannerProfile#separateSheets`),
		  $s.get(`scan:ScannerProfile#options`)]""";

	private static final String OFFERED = """
		s -> [scanOfferedSources($s).map(c -> $c.get(`tl.model:TLClassifier#name`)).join(","),
		  scanOfferedModes($s).map(c -> $c.get(`tl.model:TLClassifier#name`)).join(","),
		  scanOfferedResolutions($s).map(r -> toString($r)).join(",")]""";

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("scanner-test-user");
	}

	/** A draft gets the name and the best settings of the device, and is stored with them. A stack is one document. */
	public void testSetUp() {
		TLObject scanner = (TLObject) FilingFixture.change(_user, """
			options -> new(`scan:ScannerProfile`, transient: true)
			  .scanSetUp("Brother ADS-4300N", "airscan:e0:Brother", $options)
			  .copy(transient: false)""", FEEDER);

		assertEquals(Arrays.asList("Brother ADS-4300N", "airscan:e0:Brother", "FeederBothSides", "Color", "300", "A4",
			true, false, null), FilingFixture.eval(_user, SETTINGS, scanner));
		assertEquals(List.of("Feeder,FeederBothSides", "Color,Gray", "75,150,200,300,600"),
			FilingFixture.eval(_user, OFFERED, scanner));
	}

	/** The name, the other settings and what the new device offers, too, stay. */
	public void testChangeDevice() {
		TLObject scanner = scanner("scan:PaperSource#Glass", "scan:ScanMode#Gray", "200");

		FilingFixture.change(_user, "s -> options -> $s.scanChangeDevice(\"airscan:e1:Other\", $options)", scanner,
			FEEDER);
		assertEquals(Arrays.asList("Hall", "airscan:e1:Other", "FeederBothSides", "Gray", "200", "A5", false, true, "-y 100"),
			FilingFixture.eval(_user, SETTINGS, scanner));

		FilingFixture.change(_user, "s -> options -> $s.scanChangeDevice(\"usb:1\", $options)", scanner, FLATBED);
		assertEquals(Arrays.asList("Hall", "usb:1", "Glass", "Gray", "200", "A5", false, true, "-y 100"),
			FilingFixture.eval(_user, SETTINGS, scanner));
		assertEquals(List.of("Glass", "Gray,Lineart", "100,150,200,300,400"),
			FilingFixture.eval(_user, OFFERED, scanner));
	}

	/** An empty mode or resolution is the default of the scanner and stays so. */
	public void testChangeDeviceKeepsEmptySettings() {
		TLObject scanner = scanner("scan:PaperSource#Glass", null, null);

		FilingFixture.change(_user, "s -> options -> $s.scanChangeDevice(\"usb:1\", $options)", scanner, FLATBED);
		assertEquals(true, FilingFixture.eval(_user,
			"s -> $s.get(`scan:ScannerProfile#mode`) == null and $s.get(`scan:ScannerProfile#resolution`) == null",
			scanner));
	}

	/** The draft of a copy has the device and all settings; stored, the two are independent. */
	public void testDuplicate() {
		TLObject scanner = scanner("scan:PaperSource#Feeder", "scan:ScanMode#Gray", "200");
		FilingFixture.change(_user, "s -> options -> $s..set(`scan:ScannerProfile#deviceOptions`, $options)"
			+ "..set(`scan:ScannerProfile#device`, \"airscan:e0:Brother\")", scanner, FEEDER);
		Object settings = FilingFixture.eval(_user, SETTINGS, scanner);
		Object offered = FilingFixture.eval(_user, OFFERED, scanner);
		assertEquals(Arrays.asList("Hall", "airscan:e0:Brother", "Feeder", "Gray", "200", "A5", false, true, "-y 100"),
			settings);

		int before = scanners();
		assertEquals("Hall (Kopie)", nameOfCopy(Locale.GERMAN, scanner));
		assertEquals("Hall (copy)", nameOfCopy(Locale.ENGLISH, scanner));
		TLObject draft = (TLObject) FilingFixture.eval(_user, "s -> scanDuplicate($s)", scanner);
		assertTrue(draft.tTransient());
		assertEquals(before, scanners());
		assertEquals(offered, FilingFixture.eval(_user, OFFERED, draft));

		TLObject copy = (TLObject) FilingFixture.change(_user, "d -> $d.copy(transient: false)", draft);
		assertEquals(before + 1, scanners());
		List<Object> expected = new ArrayList<>((List<?>) settings);
		expected.set(0, draft.tValueByName("name"));
		assertEquals(expected, FilingFixture.eval(_user, SETTINGS, copy));
		assertEquals(offered, FilingFixture.eval(_user, OFFERED, copy));

		FilingFixture.change(_user, "s -> options -> { $s.set(`scan:ScannerProfile#paperSize`, `scan:PaperSize#A4`); "
			+ "$s.scanChangeDevice(\"usb:1\", $options); }", copy, FLATBED);
		assertEquals(settings, FilingFixture.eval(_user, SETTINGS, scanner));
		assertEquals(offered, FilingFixture.eval(_user, OFFERED, scanner));
	}

	private Object nameOfCopy(Locale language, TLObject scanner) {
		return TLContextManager.inPersonContext(_user, () -> {
			TLContext.getContext().setCurrentLocale(language);
			return FilingFixture.evalHere("s -> scanDuplicate($s).get(`scan:ScannerProfile#name`)", scanner);
		});
	}

	private int scanners() {
		return ((Number) FilingFixture.eval(_user, "all(`scan:ScannerProfile`).size()")).intValue();
	}

	/** A scanner set up without the search offers everything, and any scanner the value it has. */
	public void testOffered() {
		TLObject scanner = scanner("scan:PaperSource#Glass", "scan:ScanMode#Lineart", "137");
		assertEquals(List.of("Glass,Feeder,FeederBothSides", "Color,Gray,Lineart", "137"),
			FilingFixture.eval(_user, OFFERED, scanner));

		FilingFixture.change(_user, "s -> options -> $s.set(`scan:ScannerProfile#deviceOptions`, $options)", scanner,
			FEEDER);
		assertEquals(List.of("Glass,Feeder,FeederBothSides", "Color,Gray,Lineart", "75,137,150,200,300,600"),
			FilingFixture.eval(_user, OFFERED, scanner));
	}

	/** Several kilobytes fit into the attribute. */
	public void testLongOptions() {
		String options = FEEDER + "        A long description of an option.\n".repeat(500);
		TLObject scanner = scanner("scan:PaperSource#Glass", null, null);

		FilingFixture.change(_user, "s -> options -> $s.scanChangeDevice(\"usb:1\", $options)", scanner, options);
		assertEquals(options, FilingFixture.eval(_user, "s -> $s.get(`scan:ScannerProfile#deviceOptions`)", scanner));
	}

	private TLObject scanner(String source, String mode, String resolution) {
		return (TLObject) FilingFixture.change(_user, """
			new(`scan:ScannerProfile`)
			  ..set(`scan:ScannerProfile#name`, "Hall")
			  ..set(`scan:ScannerProfile#paperSize`, `scan:PaperSize#A5`)
			  ..set(`scan:ScannerProfile#skipBlankPages`, false)
			  ..set(`scan:ScannerProfile#separateSheets`, true)
			  ..set(`scan:ScannerProfile#options`, "-y 100")
			  ..set(`scan:ScannerProfile#source`, `%s`)
			  ..set(`scan:ScannerProfile#mode`, %s)
			  ..set(`scan:ScannerProfile#resolution`, %s)
			""".formatted(source, mode == null ? "null" : "`" + mode + "`", resolution));
	}

	/**
	 * The tests on the services of the filing.
	 */
	public static Test suite() {
		return FilingFixture.suite(TestScannerSetUp.class);
	}

}
