/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import junit.framework.TestCase;

import com.top_logic.util.error.TopLogicException;

/**
 * Test for {@link FoundScanner}, {@link ScannerAddress} and {@link ScannerSearch}.
 */
public class TestScannerSearch extends TestCase {

	private static final String ESCL =
		"escl:https://192.168.1.83:443\tBrother\tADS-4300N [0A1B2C3D4E5F]\tadf scanner\t0\n";

	private static final String AIRSCAN =
		"airscan:e0:Brother ADS-4300N [0A1B2C3D4E5F]\teSCL\tBrother ADS-4300N [0A1B2C3D4E5F]\tip=192.168.1.83, 2001:db8::b077\t1\n";

	private Path _directory;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_directory = Files.createTempDirectory("scanner-search");
	}

	@Override
	protected void tearDown() throws Exception {
		for (File file : _directory.toFile().listFiles()) {
			Files.delete(file.toPath());
		}
		Files.delete(_directory);
		super.tearDown();
	}

	public void testSameScannerIsListedOnce() {
		List<FoundScanner> found = FoundScanner.parse(ESCL + AIRSCAN);

		assertEquals(1, found.size());
		assertEquals("airscan:e0:Brother ADS-4300N [0A1B2C3D4E5F]", found.get(0).device());
		assertEquals("Brother ADS-4300N", found.get(0).name());

		assertEquals("In IPv6, written in another way.", 1, FoundScanner.parse(AIRSCAN
			+ "escl:http://[2001:0DB8:0:0:0:0:0:b077]:80\tBrother\tADS-4300N\tadf scanner\t2\n").size());
	}

	public void testOtherScannersStay() {
		assertEquals("Two of the same model.",
			List.of("airscan:e0:Brother ADS-4300N [0A1B2C3D4E5F]", "airscan:e1:Brother ADS-4300N [0A1B2C3D4E60]"),
			devices(AIRSCAN
				+ "airscan:e1:Brother ADS-4300N [0A1B2C3D4E60]\teSCL\tBrother ADS-4300N [0A1B2C3D4E60]\tip=192.168.1.84\t2\n"));

		List<FoundScanner> escl = FoundScanner.parse(ESCL + AIRSCAN.replace("192.168.1.83", "192.168.1.84"));
		assertEquals("No airscan entry with its address.", 2, escl.size());
		assertEquals("Vendor and model.", "Brother ADS-4300N", escl.get(0).name());

		assertEquals(List.of("hpaio:/usb/X1"), devices("""
			v4l:/dev/video0\tNoname\tIntegrated Camera\tvirtual device\t0
			hpaio:/usb/X1\tExample\tAll-in-one X1\tflatbed scanner\t1
			"""));
		assertEquals(List.of(), devices(""));
	}

	private static List<String> devices(String listing) {
		return FoundScanner.parse(listing).stream().map(FoundScanner::device).toList();
	}

	public void testAlreadySetUp() {
		FoundScanner found = FoundScanner.parse(AIRSCAN.replace("airscan:e0:", "airscan:e1:")).get(0);

		assertTrue("The number changes.", found.isDevice("airscan:e0:Brother ADS-4300N [0A1B2C3D4E5F]"));
		assertTrue("By its address.", found.isDevice("airscan:escl:Scanner:https://192.168.1.83:443/eSCL/"));
		assertTrue(found.isDevice("airscan:escl:Scanner:http://[2001:db8:0::b077]:80/eSCL/"));
		assertFalse(found.isDevice("airscan:e0:Brother ADS-4300N [0A1B2C3D4E60]"));
		assertFalse(found.isDevice("airscan:escl:Scanner:https://192.168.1.84:443/eSCL/"));
		assertFalse(found.isDevice("airscan:escl:Scanner:https://scanner.example.org:443/eSCL/"));
	}

	public void testAddress() {
		assertEquals(List.of(
			"airscan:escl:Scanner:https://192.168.1.83:443/eSCL/",
			"airscan:escl:Scanner:http://192.168.1.83:80/eSCL/",
			"airscan:escl:Scanner:http://192.168.1.83:8080/eSCL/"), ScannerAddress.devices("192.168.1.83"));
		assertEquals("airscan:escl:Scanner:https://[2001:db8::b077]:443/eSCL/",
			ScannerAddress.devices("2001:db8::b077").get(0));
		for (String host : List.of("scanner", "BRN0A1B2C3D4E5F.local", "scan-1.example.org", "4300n", "::1")) {
			assertEquals(3, ScannerAddress.devices(host).size());
		}
	}

	public void testInvalidAddress() {
		for (String address : List.of("", " ", "https://192.168.1.83", "192.168.1.83:443", "scanner:80",
			"scanner/eSCL", "my scanner", " scanner", "scanner\n", "-scanner", "--help", "scanner-", "a..b",
			"192.168.1", "192.168.1.256", "1.2.3.4.5", "[2001:db8::1]", "2001:db8", "1:2:3:4:5:6:7:8:9",
			"2001:db8::1%eth0", "a@b", "$(id)", "a".repeat(64))) {
			try {
				ScannerAddress.devices(address);
			} catch (TopLogicException ex) {
				continue;
			}
			fail("Accepted: " + address);
		}
	}

	public void testCommands() {
		ScannerSearch search = new ScannerSearch("scanimage", 30);
		assertEquals(List.of("scanimage", "-f", "%d\t%v\t%m\t%t\t%i%n"), search.findCommand());
		assertEquals(List.of("scanimage", "--device-name=airscan:e0:Brother ADS-4300N", "--all-options"),
			search.optionsCommand("airscan:e0:Brother ADS-4300N"));
		assertEquals("The default device.", List.of("scanimage", "--all-options"), search.optionsCommand(null));
		assertEquals(
			List.of("scanimage", "--device-name=airscan:escl:Scanner:http://[2001:db8::1]:80/eSCL/", "--all-options"),
			search.optionsCommand(ScannerAddress.devices("2001:db8::1").get(1)));
	}

	public void testFind() throws IOException {
		assertEquals(1, search("printf '" + (ESCL + AIRSCAN).replace("\n", "\\n") + "'", 30).find().size());
		assertEquals("No scanner is no failure.", List.of(), search("exit 0", 30).find());
	}

	/** A device whose name is not in UTF-8 does not hide the others, nor does its error message. */
	public void testNameInOtherEncoding() throws IOException {
		List<FoundScanner> found =
			search("printf 'usb:1\\tB\\374ro\\tX1\\tflatbed scanner\\t0\\n" + AIRSCAN.replace("\n", "\\n") + "'", 30).find();
		assertEquals(2, found.size());
		assertEquals("usb:1", found.get(0).device());
		assertEquals("Brother ADS-4300N", found.get(1).name());

		assertFails(() -> search("printf 'B\\374ro' >&2; exit 1", 30).find(), I18NConstants.ERROR_SCAN_FAILED__MSG);
	}

	/** Port 443 is preferred, although it answers last. */
	public void testPreferredWay() throws IOException {
		ScannerSearch search = search("""
			case "$1" in
			  *:443/*) sleep 0.5; echo secure;;
			  *:80/*) echo plain;;
			  *) exit 1;;
			esac""", 30);
		ScannerSearch.Answer answer = search.at("scanner");
		assertEquals("airscan:escl:Scanner:https://scanner:443/eSCL/", answer.device());
		assertEquals("secure\n", answer.options());

		assertEquals("airscan:escl:Scanner:http://scanner:80/eSCL/",
			search("case \"$1\" in *:443/*) exit 1;; *) echo plain;; esac", 30).at("scanner").device());
	}

	public void testNobodyAtAddress() throws IOException {
		assertFails(() -> search("exit 1", 30).at("192.168.1.99"), I18NConstants.ERROR_NO_SCANNER_AT__ADDRESS);
	}

	/** A program that hangs is ended, together with what it started. All ways take one timeout. */
	public void testTimeout() throws Exception {
		ScannerSearch search = search("echo $$ >> " + _directory.resolve("pids") + "\nsleep 60", 1);

		assertFails(() -> search.find(), I18NConstants.ERROR_SCAN_TIMEOUT__SECONDS);
		long start = System.nanoTime();
		assertFails(() -> search.at("192.168.1.99"), I18NConstants.ERROR_NO_SCANNER_AT__ADDRESS);
		long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
		assertTrue("One timeout, not three: " + seconds, seconds < 3);

		List<String> pids = Files.readAllLines(_directory.resolve("pids"));
		assertEquals(4, pids.size());
		for (String pid : pids) {
			ProcessHandle process = ProcessHandle.of(Long.parseLong(pid)).orElse(null);
			if (process != null) {
				process.onExit().get(5, TimeUnit.SECONDS);
			}
		}
		assertEquals("Nothing it started is left.", 0,
			ProcessHandle.current().descendants().filter(ProcessHandle::isAlive).count());
	}

	public void testNoProgram() throws IOException {
		assertFails(() -> new ScannerSearch(_directory.resolve("missing").toString(), 30).at("scanner"),
			I18NConstants.ERROR_SCAN_NOT_STARTED__COMMAND_MSG);
	}

	/** The search with a program that does what the given shell script says. */
	private ScannerSearch search(String script, int timeoutSeconds) throws IOException {
		Path program = _directory.resolve("scanimage");
		Files.writeString(program, "#!/bin/sh\n" + script + "\n");
		assertTrue(program.toFile().setExecutable(true));
		return new ScannerSearch(program.toString(), timeoutSeconds);
	}

	private interface Operation {
		void run() throws IOException;
	}

	private static void assertFails(Operation operation, Object message) throws IOException {
		try {
			operation.run();
		} catch (TopLogicException ex) {
			assertEquals(message, ex.getErrorKey().plain());
			return;
		}
		fail("Expected: " + message);
	}

}
