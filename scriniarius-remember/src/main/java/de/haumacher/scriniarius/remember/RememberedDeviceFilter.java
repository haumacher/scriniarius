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
import com.top_logic.base.context.TLSessionContext;
import com.top_logic.base.context.TLSubSessionContext;
import com.top_logic.basic.Logger;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.view.ViewServlet;

import de.haumacher.scriniarius.remember.RememberedDevices.Match;

/**
 * Signs in the user of a remembered device before a page is served, and forgets the device when the
 * user logs out.
 *
 * <p>
 * A login on the login page counts for the browser window it happens in only: another window that
 * shows the login page at that moment stays anonymous in a session that has a user. Such a window is
 * signed in when its page is loaded again. A window in which somebody else has signed in is not
 * changed.
 * </p>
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

		signInWindow(request, key);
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
		trySignIn(() -> {
			Match match = RememberedDevices.find(key);
			if (match == null || !RememberedDevices.isValid(match.device())) {
				DeviceCookie.clear(request, response);
				return;
			}
			Login.getInstance().loginFromExternalAuth(request, response, match.account());
			RememberedDevices.touch(match.device());
			DeviceCookie.write(request, response, key, RememberedDevices.unusedDays());
		});
	}

	/**
	 * Signs in the user of the session in the window the request loads, if the window is still
	 * anonymous and the device with the given key is one of this user. The view UI builds the page of a
	 * window anew when its user has changed.
	 */
	private static void signInWindow(HttpServletRequest request, String key) {
		trySignIn(() -> {
			String name = ViewServlet.windowName(request.getParameter(ViewServlet.WINDOW_PARAM));
			if (name == null) {
				return;
			}
			TLSessionContext session = SessionService.getInstance().getSession(request.getSession(false));
			TLSubSessionContext window = session.getSubSession(name);
			if (window == null || !PersonManager.getManager().isAnonymous(window.getPerson())) {
				return;
			}
			Match match = RememberedDevices.find(key);
			if (match == null || !RememberedDevices.isValid(match.device())
				|| !match.account().equals(session.getOriginalUser())) {
				return;
			}
			Login.getInstance().checkMayLogIn(match.account());
			HistoryUtils.moveToCurrentRevision(window);
			window.setPerson(match.account());
			RememberedDevices.touch(match.device());
		});
	}

	private static void trySignIn(SignIn signIn) {
		try {
			ThreadContext.inSystemContext(RememberedDeviceFilter.class, () -> {
				signIn.run();
				return null;
			});
		} catch (InMaintenanceModeException | LoginDeniedException ex) {
			// Not for ever, so the device stays remembered.
			Logger.info("A remembered device was not signed in: " + ex.getMessage(), RememberedDeviceFilter.class);
		} catch (Exception ex) {
			Logger.error("Failed to sign in a remembered device.", ex, RememberedDeviceFilter.class);
		}
	}

	/** Something that signs in a user and may be refused. */
	private interface SignIn {
		void run() throws Exception;
	}

}
