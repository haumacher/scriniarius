/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Names a device by what its browser tells of itself, so that its user recognizes it in a list.
 */
final class DeviceNames {

	/** The product names of browsers; the first one found counts, as most browsers also name others. */
	private static final Map<String, String> BROWSERS = new LinkedHashMap<>();

	/** The names of systems; the first one found counts, as Android also names Linux. */
	private static final Map<String, String> SYSTEMS = new LinkedHashMap<>();

	static {
		BROWSERS.put("Edg", "Edge");
		BROWSERS.put("OPR/", "Opera");
		BROWSERS.put("SamsungBrowser/", "Samsung Internet");
		BROWSERS.put("Firefox/", "Firefox");
		BROWSERS.put("FxiOS/", "Firefox");
		BROWSERS.put("CriOS/", "Chrome");
		BROWSERS.put("Chrome/", "Chrome");
		BROWSERS.put("Safari/", "Safari");

		SYSTEMS.put("Android", "Android");
		SYSTEMS.put("iPhone", "iPhone");
		SYSTEMS.put("iPad", "iPad");
		SYSTEMS.put("Windows", "Windows");
		SYSTEMS.put("Mac OS X", "macOS");
		SYSTEMS.put("CrOS", "ChromeOS");
		SYSTEMS.put("Linux", "Linux");
	}

	private DeviceNames() {
		// No instances.
	}

	/**
	 * The name of the device with the given header <code>User-Agent</code>, e.g. "Chrome, Android".
	 *
	 * @param userAgent
	 *        <code>null</code> if the browser sends none.
	 */
	static String of(String userAgent) {
		String browser = find(BROWSERS, userAgent);
		String system = find(SYSTEMS, userAgent);
		if (browser == null) {
			return system == null ? "Browser" : system;
		}
		return system == null ? browser : browser + ", " + system;
	}

	private static String find(Map<String, String> names, String userAgent) {
		if (userAgent != null) {
			for (Map.Entry<String, String> name : names.entrySet()) {
				if (userAgent.contains(name.getKey())) {
					return name.getValue();
				}
			}
		}
		return null;
	}
}
