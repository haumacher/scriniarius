/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.base.accesscontrol.Login;
import com.top_logic.base.accesscontrol.Login.InMaintenanceModeException;
import com.top_logic.base.accesscontrol.Login.LoginDeniedException;
import com.top_logic.base.accesscontrol.SessionService;
import com.top_logic.basic.Logger;
import com.top_logic.basic.thread.ThreadContext;

import de.haumacher.scriniarius.remember.RememberedDevices.Match;

/**
 * Signs in the user of a remembered device before a page is served, and forgets the device when the
 * user logs out.
 *
 * <p>
 * The logout of the view UI happens while the page is served that follows the command: a request
 * that comes with a user and ends without one is the logout. A session that has expired or was ended
 * by an administrator comes without a user already, so it is no logout.
 * </p>
 */
public class RememberedDeviceFilter implements Filter {

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (request instanceof HttpServletRequest httpRequest && response instanceof HttpServletResponse httpResponse
			&& SessionService.Module.INSTANCE.isActive()) {
			String key = DeviceCookie.read(httpRequest);
			if (key != null) {
				doFilter(httpRequest, httpResponse, chain, key);
				return;
			}
		}
		chain.doFilter(request, response);
	}

	private void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain, String key)
			throws IOException, ServletException {
		if (!isLoggedIn(request)) {
			signIn(request, response, key);
			chain.doFilter(request, response);
			return;
		}

		chain.doFilter(request, response);
		if (SessionService.Module.INSTANCE.isActive() && !isLoggedIn(request)) {
			// The answer is already sent; the browser loses the cookie with the next page.
			ThreadContext.inSystemContext(RememberedDeviceFilter.class, () -> RememberedDevices.forget(key));
		}
	}

	private static boolean isLoggedIn(HttpServletRequest request) {
		return ThreadContext.inSystemContext(RememberedDeviceFilter.class,
			() -> Boolean.valueOf(SessionService.getInstance().getLoggedInUser(request) != null)).booleanValue();
	}

	/** Signs in the user of the device with the given key; if that fails, the login page is shown. */
	private static void signIn(HttpServletRequest request, HttpServletResponse response, String key) {
		try {
			ThreadContext.inSystemContext(RememberedDeviceFilter.class, () -> {
				Match match = RememberedDevices.find(key);
				if (match == null || !RememberedDevices.isValid(match.device())) {
					DeviceCookie.clear(request, response);
					return null;
				}
				Login.getInstance().loginFromExternalAuth(request, response, match.account());
				RememberedDevices.touch(match.device());
				DeviceCookie.write(request, response, key, RememberedDevices.unusedDays());
				return null;
			});
		} catch (InMaintenanceModeException | LoginDeniedException ex) {
			// Not for ever, so the device stays remembered.
			Logger.info("A remembered device was not signed in: " + ex.getMessage(), RememberedDeviceFilter.class);
		} catch (Exception ex) {
			Logger.error("Failed to sign in a remembered device.", ex, RememberedDeviceFilter.class);
		}
	}

}
