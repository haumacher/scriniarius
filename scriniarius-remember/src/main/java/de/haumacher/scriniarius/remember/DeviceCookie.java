/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The cookie by which a remembered device is recognized.
 */
final class DeviceCookie {

	static final String NAME = "remembered-device";

	private DeviceCookie() {
		// No instances.
	}

	/** The value of the cookie, <code>null</code> if the browser sends none. */
	static String read(HttpServletRequest request) {
		Cookie[] cookies = request.getCookies();
		if (cookies != null) {
			for (Cookie cookie : cookies) {
				if (NAME.equals(cookie.getName()) && !cookie.getValue().isEmpty()) {
					return cookie.getValue();
				}
			}
		}
		return null;
	}

	/** Has the browser keep the given value. */
	static void write(HttpServletRequest request, HttpServletResponse response, String value, int days) {
		send(request, response, value, Math.toIntExact(Math.min(Integer.MAX_VALUE, days * 86_400L)));
	}

	/** Has the browser delete the cookie. */
	static void clear(HttpServletRequest request, HttpServletResponse response) {
		send(request, response, "", 0);
	}

	private static void send(HttpServletRequest request, HttpServletResponse response, String value, int maxAge) {
		Cookie cookie = new Cookie(NAME, value);
		String contextPath = request.getContextPath();
		cookie.setPath(contextPath.isEmpty() ? "/" : contextPath);
		cookie.setMaxAge(maxAge);
		cookie.setHttpOnly(true);
		// As the engine decides it for the cookie of the session.
		cookie.setSecure(request.isSecure() || request.getServletContext().getSessionCookieConfig().isSecure());
		// A link in a mail opens the application signed in, a request of another site does not.
		cookie.setAttribute("SameSite", "Lax");
		response.addCookie(cookie);
	}
}
