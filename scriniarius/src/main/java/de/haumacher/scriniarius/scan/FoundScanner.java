/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A scanner SANE has found.
 *
 * @param device
 *        The name SANE calls the scanner by.
 * @param name
 *        The vendor and the model.
 * @param addresses
 *        The IP addresses of a network scanner, as far as SANE tells them.
 */
record FoundScanner(String device, String name, Set<InetAddress> addresses) {

	/** The format of <code>scanimage -f</code> that {@link #parse(String)} reads. */
	static final String FORMAT = "%d\t%v\t%m\t%t\t%i%n";

	private static final String AIRSCAN = "airscan:";

	private static final String ESCL = "escl:";

	/** The backend of webcams. */
	private static final String VIDEO = "v4l:";

	private static final String IP = "ip=";

	/** The identifier network scanners append to their model: " [0A1B2C3D4E5F]". */
	private static final Pattern IDENTIFIER = Pattern.compile("\\s*\\[[^\\]]*\\]\\s*$");

	/** The number of a scanner in the order of finding, which may be another one the next time. */
	private static final Pattern NUMBER = Pattern.compile("^(airscan:[ew])\\d+:");

	/**
	 * Reads the output of <code>scanimage</code> in the {@link #FORMAT}.
	 *
	 * <p>
	 * A scanner found through <code>airscan</code> and <code>escl</code> is the same if the address
	 * is, and listed only as <code>airscan</code>. Webcams are left out.
	 * </p>
	 */
	static List<FoundScanner> parse(String listing) {
		List<FoundScanner> scanners = new ArrayList<>();
		listing.lines()
			.map(line -> line.split("\t", -1))
			.filter(fields -> fields.length >= 4 && !fields[0].startsWith(VIDEO))
			.map(fields -> scanner(fields[0], fields[1].strip(), fields[2].strip(), fields[3].strip()))
			.forEach(scanners::add);
		Set<InetAddress> airscan = scanners.stream()
			.filter(scanner -> scanner.device().startsWith(AIRSCAN))
			.flatMap(scanner -> scanner.addresses().stream())
			.collect(Collectors.toSet());
		scanners.removeIf(scanner -> scanner.device().startsWith(ESCL)
			&& scanner.addresses().stream().anyMatch(airscan::contains));
		return scanners;
	}

	private static FoundScanner scanner(String device, String vendor, String model, String type) {
		boolean airscan = device.startsWith(AIRSCAN);
		String modelName = IDENTIFIER.matcher(model).replaceFirst("");
		// With airscan, the vendor is the protocol, and the model starts with the vendor.
		boolean complete =
			airscan || modelName.toLowerCase(Locale.ROOT).startsWith(vendor.toLowerCase(Locale.ROOT));
		String name = (complete ? modelName : vendor + " " + modelName).strip();

		Stream<InetAddress> addresses = airscan && type.startsWith(IP)
			? Stream.of(type.substring(IP.length()).split(",")).map(ScannerAddress::ip)
			: Stream.of(device).map(ScannerAddress::ipOfDevice);
		return new FoundScanner(device, name.isEmpty() ? device : name,
			addresses.filter(Objects::nonNull).collect(Collectors.toSet()));
	}

	/**
	 * Whether the given device name, which may be from an earlier search or contain the address of
	 * the scanner, stands for this scanner.
	 */
	boolean isDevice(String other) {
		if (withoutNumber(other).equals(withoutNumber(device))) {
			return true;
		}
		InetAddress address = ScannerAddress.ipOfDevice(other);
		return address != null && addresses.contains(address);
	}

	private static String withoutNumber(String device) {
		return NUMBER.matcher(device).replaceFirst("$1:");
	}

}
