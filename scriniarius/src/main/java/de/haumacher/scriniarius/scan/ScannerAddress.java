/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.top_logic.util.error.TopLogicException;

/**
 * The address of a scanner in the network: an IP address or a host name.
 *
 * <p>
 * Nothing here asks the network, not even for the address of a host name.
 * </p>
 */
class ScannerAddress {

	private static final String OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";

	private static final Pattern IP_V4 = Pattern.compile(OCTET + "(?:\\." + OCTET + "){3}");

	/** What an IPv6 address is written with. A text like this is never looked up as a host name. */
	private static final Pattern IP_V6 = Pattern.compile("(?=.*:)[0-9a-fA-F:][0-9a-fA-F:.]*");

	private static final String LABEL = "[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?";

	/** A host name; one ending in a number would be a mistyped IP address. */
	private static final Pattern HOST_NAME =
		Pattern.compile("(?=.{1,253}$)(?:" + LABEL + "\\.)*(?!\\d+$)" + LABEL);

	/** The host in a URL that is part of a device name. */
	private static final Pattern URL_HOST = Pattern.compile("://(\\[[^\\]]+\\]|[^/:\\s]+)");

	private ScannerAddress() {
		// No instances.
	}

	/**
	 * The device names under which a scanner speaking eSCL may answer at the given address, the
	 * preferred one first.
	 *
	 * @throws TopLogicException
	 *         If the text is anything but an IP address or a host name.
	 */
	static List<String> devices(String address) {
		boolean v6 = IP_V6.matcher(address).matches() && ip(address) != null;
		if (!v6 && !IP_V4.matcher(address).matches() && !HOST_NAME.matcher(address).matches()) {
			throw new TopLogicException(I18NConstants.ERROR_INVALID_ADDRESS__ADDRESS.fill(address));
		}
		String host = v6 ? "[" + address + "]" : address;
		return List.of(
			device("https://" + host + ":443"),
			device("http://" + host + ":80"),
			device("http://" + host + ":8080"));
	}

	private static String device(String server) {
		return "airscan:escl:Scanner:" + server + "/eSCL/";
	}

	/**
	 * The IP address in the URL a device name contains.
	 *
	 * @return <code>null</code>, if there is no URL, or one with a host name.
	 */
	static InetAddress ipOfDevice(String device) {
		Matcher host = URL_HOST.matcher(device);
		return host.find() ? ip(host.group(1).replaceAll("[\\[\\]]", "")) : null;
	}

	/**
	 * Reads an IP address, so that the same address written in another way is equal.
	 *
	 * @return <code>null</code>, if the text is no IP address.
	 */
	static InetAddress ip(String text) {
		// The zone names the network interface of this machine, not the scanner.
		String address = text.strip().replaceFirst("%.*", "");
		if (!IP_V4.matcher(address).matches() && !IP_V6.matcher(address).matches()) {
			return null;
		}
		try {
			return InetAddress.getByName(address);
		} catch (UnknownHostException ex) {
			return null;
		}
	}

}
