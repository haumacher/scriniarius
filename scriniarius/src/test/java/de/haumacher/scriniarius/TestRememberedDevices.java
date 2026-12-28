/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletContext;
import jakarta.servlet.SessionCookieConfig;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.base.accesscontrol.SessionService;
import com.top_logic.base.context.TLSessionContext;
import com.top_logic.base.context.TLSubSessionContext;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.react.window.WindowName;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.layout.view.ViewServlet;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.remember.RememberDeviceStep;
import de.haumacher.scriniarius.remember.RememberedDeviceFilter;

/**
 * Staying signed in on a device: when a page signs in the user without a login, and who sees and
 * changes the remembered devices.
 */
@SuppressWarnings("javadoc")
public class TestRememberedDevices extends BasicTestCase {

	private static final String COOKIE = "remembered-device";

	private static final String PHONE =
		"Mozilla/5.0 (Linux; Android 16; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36";

	private static final String DESKTOP = "Mozilla/5.0 (X11; Linux x86_64; rv:146.0) Gecko/20100101 Firefox/146.0";

	private static final String NAMES =
		"account -> $account.get(`tl.accounts:Person#rememberedDevices`).map(d -> $d.get(`remember:Device#name`))";

	private static int _passwords;

	private Person _anna;

	private Person _ben;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("remember-test-anna");
		_ben = FilingFixture.account("remember-test-ben");
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "all(`remember:Device`).delete()");
		newPassword();
	}

	/** A remembered device signs in its user, again and again. */
	public void testStaysSignedIn() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		assertEquals(List.of("Chrome, Android"), devices(_anna));
		for (int n = 0; n < 3; n++) {
			phone.loseSession();
			assertEquals(_anna, phone.open());
			assertEquals("The session goes on.", _anna, phone.open());
		}
		assertEquals(1, devices(_anna).size());
	}

	/** Also a browser that already shows the login page is signed in. */
	public void testAnonymousSession() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		phone.loseSession();
		String key = phone._cookies.remove(COOKIE);
		assertNull(phone.open());
		phone._cookies.put(COOKIE, key);
		assertEquals(_anna, phone.open());
	}

	/**
	 * A tab that shows the login page while the user signs in on another one is signed in when it is
	 * reloaded: the login counts for the tab it happens in only.
	 */
	public void testOtherTabWithLoginPage() throws Exception {
		Browser desktop = new Browser(DESKTOP);
		String first = WindowName.create();
		String second = WindowName.create();
		assertAnonymous(desktop.openTab(first));
		assertAnonymous(desktop.openTab(second));

		desktop.loginInTab(first, _anna, true);
		assertEquals(_anna, desktop.openTab(first));
		assertEquals(_anna, desktop.openTab(second));
		assertEquals("A new tab.", _anna, desktop.openTab(WindowName.create()));
		assertEquals(1, devices(_anna).size());
	}

	/** Only a remembered device signs in the other tab. */
	public void testOtherTabNotRemembered() throws Exception {
		Browser desktop = new Browser(DESKTOP);
		String first = WindowName.create();
		String second = WindowName.create();
		desktop.openTab(first);
		desktop.openTab(second);

		desktop.loginInTab(first, _anna, false);
		assertAnonymous(desktop.openTab(second));
	}

	/** A tab in which somebody else has signed in stays theirs. */
	public void testOtherTabOfAnotherUser() throws Exception {
		Browser desktop = new Browser(DESKTOP);
		String first = WindowName.create();
		String second = WindowName.create();
		desktop.openTab(first);
		desktop.openTab(second);

		desktop.loginInTab(first, _ben, false);
		desktop.loginInTab(second, _anna, true);
		assertEquals(_ben, desktop.openTab(first));
		assertEquals(_anna, desktop.openTab(second));
	}

	/** An invalid device and a locked account do not sign in the other tab either. */
	public void testOtherTabRefused() throws Exception {
		Browser desktop = new Browser(DESKTOP);
		String first = WindowName.create();
		String second = WindowName.create();
		desktop.openTab(first);
		desktop.openTab(second);
		desktop.loginInTab(first, _anna, true);

		change(() -> _anna.setLocked(true));
		try {
			desktop.awaitEndOfSession();
			assertAnonymous(desktop.openTab(second));
		} finally {
			change(() -> _anna.setLocked(false));
		}

		Thread.sleep(5);
		newPassword();
		assertAnonymous(desktop.openTab(second));
	}

	private static void assertAnonymous(Person user) {
		assertTrue("Signed in: " + user, PersonManager.getManager().isAnonymous(user));
	}

	/** Without the choice, nothing is remembered. */
	public void testNotChosen() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, false);
		assertNull(phone._cookies.get(COOKIE));
		assertEquals(List.of(), devices(_anna));
		phone.loseSession();
		assertNull(phone.open());
	}

	/** The secret is neither for scripts nor for other sites, and it is not stored. */
	public void testCookie() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		Cookie cookie = phone._lastCookie;
		assertTrue(cookie.isHttpOnly());
		assertTrue(cookie.getSecure());
		assertEquals("Lax", cookie.getAttribute("SameSite"));
		assertEquals("/scriniarius", cookie.getPath());
		assertEquals(90 * 24 * 60 * 60, cookie.getMaxAge());

		String secret = cookie.getValue().substring(cookie.getValue().indexOf('.') + 1);
		assertEquals(Boolean.FALSE, eval(FilingFixture.root(),
			"secret -> all(`remember:Device`).filter(d -> toString($d.get(`remember:Device#secretHash`)).stringContains($secret)).size() > 0", secret));
	}

	/** The logout forgets the device it happens on and no other. */
	public void testLogoutForgetsThisDeviceOnly() throws Exception {
		Browser phone = new Browser(PHONE);
		Browser desktop = new Browser(DESKTOP);
		phone.login(_anna, true);
		desktop.login(_anna, true);
		String key = phone._cookies.get(COOKIE);

		phone.logout();
		assertEquals(List.of("Firefox, Linux"), devices(_anna));
		assertNull(phone.open());
		assertNull("The browser has lost the cookie.", phone._cookies.get(COOKIE));
		phone._cookies.put(COOKIE, key);
		assertNull("A copy of the cookie is of no use.", phone.open());

		desktop.loseSession();
		assertEquals(_anna, desktop.open());
	}

	/** Who signs in on a remembered device takes it over. */
	public void testAnotherUser() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		phone.loseSession();
		phone.login(_ben, false);
		assertEquals(List.of(), devices(_anna));
		phone.loseSession();
		assertNull(phone.open());

		phone.login(_anna, true);
		phone.login(_ben, true);
		assertEquals(List.of(), devices(_anna));
		phone.loseSession();
		assertEquals(_ben, phone.open());
	}

	/** Signing in anew on the same device leaves one entry. */
	public void testSameUserAgain() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		phone.login(_anna, true);
		assertEquals(1, devices(_anna).size());
	}

	/** A new password forgets all devices. */
	public void testNewPassword() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		Thread.sleep(5);
		newPassword();
		phone.loseSession();
		assertNull(phone.open());

		phone.login(_anna, true);
		assertEquals("Those of the former password are deleted.", 1, devices(_anna).size());
		phone.loseSession();
		assertEquals(_anna, phone.open());
	}

	/** An administrator who has a user choose a new password is not evaded. */
	public void testExpiredPassword() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		Thread.sleep(5);
		change(() -> _anna.getAuthenticationDevice().expirePassword(_anna));
		phone.loseSession();
		assertNull(phone.open());
	}

	/** A device that is not used is forgotten, each use begins the time anew. */
	public void testUnusedDevice() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		for (int n = 0; n < 2; n++) {
			unusedSince(89);
			phone.loseSession();
			assertEquals(_anna, phone.open());
		}
		unusedSince(91);
		phone.loseSession();
		assertNull(phone.open());
	}

	/** A locked account is not signed in, but the device is remembered for when it is unlocked. */
	public void testLockedAccount() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		phone.loseSession();
		change(() -> _anna.setLocked(true));
		try {
			assertNull(phone.open());
		} finally {
			change(() -> _anna.setLocked(false));
		}
		assertEquals(_anna, phone.open());
	}

	/** What no login has made signs in nobody, whatever it looks like. */
	public void testForgedCookie() throws Exception {
		Browser phone = new Browser(PHONE);
		phone.login(_anna, true);
		String key = phone._cookies.get(COOKIE);
		String name = key.substring(0, key.indexOf('.'));
		String secret = key.substring(key.indexOf('.') + 1);
		phone.login(_ben, true);
		String nameOfBen = phone._cookies.get(COOKIE).substring(0, phone._cookies.get(COOKIE).indexOf('.'));
		phone.login(_anna, true);
		key = phone._cookies.get(COOKIE);

		for (String forged : List.of("x", ".", name + ".", name + "." + secret, "." + secret, "%%." + secret,
			nameOfBen + key.substring(key.indexOf('.')), key + "a", key.substring(0, key.length() - 1))) {
			Browser other = new Browser(DESKTOP);
			other._cookies.put(COOKIE, forged);
			assertNull(forged, other.open());
			assertNull(forged, other._cookies.get(COOKIE));
		}
		assertEquals("The device itself is still remembered.", 1, devices(_anna).size());
	}

	/** Only the user and administrators see a device and remove it, and nobody makes or changes one. */
	public void testAccess() throws Exception {
		new Browser(PHONE).login(_anna, true);
		TLObject device = (TLObject) eval(FilingFixture.root(), "all(`remember:Device`).firstElement()");

		assertEquals(List.of("Chrome, Android"), eval(_anna, NAMES, _anna));
		assertEquals(List.of(), eval(_ben, NAMES, _anna));
		assertEquals(List.of(), eval(_ben, "all(`remember:Device`)"));

		assertRefused(() -> FilingFixture.change(_ben, "d -> $d.delete()", device));
		String plant = "account -> d -> $account.add(`tl.accounts:Person#rememberedDevices`, $d.copy())";
		for (Person account : List.of(_anna, _ben)) {
			assertRefused(() -> FilingFixture.change(account, "d -> $d.set(`remember:Device#name`, 'Mine')", device));
			assertRefused(() -> FilingFixture.change(account, plant, _anna, device));
		}
		assertEquals(List.of("Chrome, Android"), devices(_anna));

		FilingFixture.change(_anna, "d -> $d.delete()", device);
		assertEquals(List.of(), devices(_anna));

		// An administrator may, so the script itself is right.
		new Browser(PHONE).login(_anna, true);
		FilingFixture.change(FilingFixture.root(), plant, _anna, eval(FilingFixture.root(), "all(`remember:Device`).firstElement()"));
		assertEquals(2, devices(_anna).size());
	}

	/** A view with an error in one of its scripts would show a placeholder only. */
	public void testViews() throws Exception {
		for (String view : List.of("settings-tabs", "remembered-device-item", "login-form")) {
			assertNotNull(ViewLoader.loadView(ViewLoader.VIEW_BASE_PATH + view + ".view.xml"));
		}
	}

	/** No password may be used twice. */
	private void newPassword() {
		String password = "Correct-Horse-" + ++_passwords;
		change(() -> _anna.getAuthenticationDevice().setPassword(_anna, password.toCharArray()));
	}

	private void unusedSince(int days) {
		FilingFixture.change(FilingFixture.root(),
			"days -> all(`remember:Device`).map(d -> $d.set(`remember:Device#lastUsed`, toDate(now().toMillis() - $days * 86400000)))",
			Integer.valueOf(days));
	}

	private static void change(Runnable change) {
		HistoryUtils.updateSessionRevision();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			change.run();
			tx.commit();
		}
		HistoryUtils.updateSessionRevision();
	}

	private static List<?> devices(Person account) {
		return (List<?>) eval(FilingFixture.root(), NAMES, account);
	}

	private static Object eval(Person account, String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(account, script, arguments);
	}

	private static void assertRefused(Runnable action) {
		try {
			action.run();
		} catch (RuntimeException ex) {
			// Expected.
			return;
		}
		fail("Not refused.");
	}

	/** A browser with its cookies and the session the server keeps for it. */
	private static class Browser {

		private static int _ids;

		private final String _userAgent;

		final Map<String, String> _cookies = new HashMap<>();

		Cookie _lastCookie;

		/** Also ended by the thread that signs out a locked account. */
		private volatile HttpSession _session;

		private String _sessionId;

		/** The tab the current request loads, <code>null</code> if it names none. */
		private String _window;

		private final Map<String, List<String>> _headers = new HashMap<>();

		Browser(String userAgent) {
			_userAgent = userAgent;
		}

		/** Opens a page and tells who is signed in then. */
		Person open() throws Exception {
			return request((request, response) -> {
				if (SessionService.getInstance().getSession((HttpServletRequest) request) == null) {
					anonymous((HttpServletRequest) request, (HttpServletResponse) response);
				}
			});
		}

		/** Loads the page of a tab, as the view UI serves it, and tells who the user of the tab is then. */
		Person openTab(String window) throws Exception {
			Person[] user = new Person[1];
			_window = window;
			try {
				request((request, response) -> {
					if (SessionService.getInstance().getSession((HttpServletRequest) request) == null) {
						anonymous((HttpServletRequest) request, (HttpServletResponse) response);
					}
					user[0] = ThreadContext.inSystemContext(Browser.class, () -> tab(window).getPerson());
				});
			} finally {
				_window = null;
			}
			return user[0];
		}

		/** What the last step of the login does, and the login, which counts for the given tab only. */
		void loginInTab(String window, Person account, boolean remember) throws Exception {
			inThread(() -> {
				RememberDeviceStep.update(request(), response(), account, remember);
				ThreadContext.inSystemContext(Browser.class, () -> {
					ThreadContextManager.getInteraction().installSubSessionContext(tab(window));
					return SessionService.getInstance().loginUserInWindow(request(), response(), account);
				});
			});
			HistoryUtils.updateSessionRevision();
		}

		/** The context of a tab, which is created with the user of the session and kept from then on. */
		private TLSubSessionContext tab(String window) {
			TLSessionContext session = SessionService.getInstance().getSession(_session);
			TLSubSessionContext result = session.getSubSession(window);
			if (result == null) {
				result = (TLSubSessionContext) ThreadContextManager.getManager().newSubSessionContext();
				result.setSessionContext(session);
				result = session.setIfAbsent(window, result);
				result.setPerson(session.getOriginalUser());
				HistoryUtils.moveToCurrentRevision(result);
			}
			return result;
		}

		/** The page after the command "Logout", as the view UI serves it. */
		void logout() throws Exception {
			assertNull(request((request, response) -> {
				SessionService.getInstance().invalidateSession(_session);
				anonymous((HttpServletRequest) request, (HttpServletResponse) response);
			}));
		}

		/** What the last step of the login does, and the login. */
		void login(Person account, boolean remember) throws Exception {
			inThread(() -> {
				RememberDeviceStep.update(request(), response(), account, remember);
				ThreadContext.inSystemContext(Browser.class,
					() -> SessionService.getInstance().loginUser(request(), response(), account));
			});
			HistoryUtils.updateSessionRevision();
		}

		/** After locking an account, its sessions are ended in the background, which must not happen in the middle of a request. */
		void awaitEndOfSession() throws Exception {
			long end = System.currentTimeMillis() + 10_000;
			while (_session != null) {
				assertTrue("The session of the locked account goes on.", System.currentTimeMillis() < end);
				Thread.sleep(5);
			}
		}

		/** The session has expired. */
		void loseSession() throws Exception {
			inThread(() -> ThreadContext.inSystemContext(Browser.class,
				() -> SessionService.getInstance().invalidateSession(_session)));
			_session = null;
		}

		private static void anonymous(HttpServletRequest request, HttpServletResponse response) {
			ThreadContext.inSystemContext(Browser.class, () -> SessionService.getInstance().loginUser(request, response,
				PersonManager.getManager().getAnonymous()));
		}

		private Person request(FilterChain page) throws Exception {
			Person[] user = new Person[1];
			inThread(() -> {
				HttpServletRequest request = request();
				new RememberedDeviceFilter().doFilter(request, response(), page);
				assertNull("The page has a context of its own.", ThreadContextManager.getInteraction());
				user[0] = ThreadContext.inSystemContext(Browser.class,
					() -> SessionService.getInstance().getLoggedInUser(request));
			});
			HistoryUtils.updateSessionRevision();
			return user[0];
		}

		/** The server handles a request in a thread that has no context. */
		private static void inThread(Action action) throws Exception {
			Throwable[] failure = new Throwable[1];
			Thread thread = new Thread(() -> {
				try {
					action.run();
				} catch (Throwable ex) {
					failure[0] = ex;
				}
			}, "browser-request");
			thread.start();
			thread.join();
			if (failure[0] != null) {
				throw new AssertionError("The request failed.", failure[0]);
			}
		}

		private HttpServletRequest request() {
			SessionCookieConfig cookieConfig = stub(SessionCookieConfig.class, (proxy, called, args) -> switch (called.getName()) {
				case "isSecure" -> Boolean.FALSE;
				case "getMaxAge" -> Integer.valueOf(-1);
				case "getAttributes" -> Map.of();
				default -> null;
			});
			ServletContext context = stub(ServletContext.class, (proxy, called, args) -> switch (called.getName()) {
				case "getSessionCookieConfig" -> cookieConfig;
				default -> throw new UnsupportedOperationException(called.toString());
			});
			return stub(HttpServletRequest.class, (proxy, called, args) -> switch (called.getName()) {
				case "getCookies" -> _cookies.entrySet().stream().map(e -> new Cookie(e.getKey(), e.getValue())).toArray(Cookie[]::new);
				case "getHeader" -> "User-Agent".equalsIgnoreCase((String) args[0]) ? _userAgent : null;
				case "getHeaders" -> Collections.emptyEnumeration();
				case "getLocale" -> java.util.Locale.ENGLISH;
				case "getLocales" -> Collections.enumeration(List.of(java.util.Locale.ENGLISH));
				case "getContextPath" -> "/scriniarius";
				case "getScheme" -> "https";
				case "isSecure" -> Boolean.TRUE;
				case "getServletContext" -> context;
				case "getRemoteAddr", "getRemoteHost" -> "127.0.0.1";
				case "getSession" -> {
					if (_session == null && (args == null || Boolean.TRUE.equals(args[0]))) {
						_session = session();
					}
					yield _session;
				}
				case "changeSessionId" -> _sessionId = "session-" + ++_ids;
				case "getAttribute", "setAttribute", "removeAttribute" -> null;
				case "getParameter" -> ViewServlet.WINDOW_PARAM.equals(args[0]) ? _window : null;
				default -> throw new UnsupportedOperationException(called.toString());
			});
		}

		private HttpSession session() {
			_sessionId = "session-" + ++_ids;
			boolean[] invalid = new boolean[1];
			Map<String, Object> attributes = new HashMap<>();
			return stub(HttpSession.class, (proxy, called, args) -> {
				if (called.getName().equals("getId")) {
					return _sessionId;
				}
				if (invalid[0]) {
					throw new IllegalStateException("The session is invalidated.");
				}
				return switch (called.getName()) {
					case "invalidate" -> {
						invalid[0] = true;
						_session = null;
						yield null;
					}
					case "getAttribute" -> attributes.get(args[0]);
					case "setAttribute" -> attributes.put((String) args[0], args[1]);
					case "removeAttribute" -> attributes.remove(args[0]);
					case "getAttributeNames" -> Collections.enumeration(new ArrayList<>(attributes.keySet()));
					case "getCreationTime", "getLastAccessedTime" -> Long.valueOf(System.currentTimeMillis());
					case "getMaxInactiveInterval" -> Integer.valueOf(1800);
					default -> throw new UnsupportedOperationException(called.toString());
				};
			});
		}

		private HttpServletResponse response() {
			_headers.clear();
			return stub(HttpServletResponse.class, (proxy, called, args) -> switch (called.getName()) {
				case "addCookie" -> {
					_lastCookie = (Cookie) args[0];
					if (_lastCookie.getMaxAge() == 0) {
						_cookies.remove(_lastCookie.getName());
					} else {
						_cookies.put(_lastCookie.getName(), _lastCookie.getValue());
					}
					yield null;
				}
				case "getHeaders" -> _headers.getOrDefault(args[0], List.of());
				case "setHeader", "addHeader" -> null;
				case "isCommitted" -> Boolean.FALSE;
				default -> throw new UnsupportedOperationException(called.toString());
			});
		}

		private static <T> T stub(Class<T> type, InvocationHandler handler) {
			return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, called, args) -> {
				if (called.getDeclaringClass() == Object.class) {
					return switch (called.getName()) {
						case "hashCode" -> Integer.valueOf(System.identityHashCode(proxy));
						case "equals" -> Boolean.valueOf(proxy == args[0]);
						default -> type.getSimpleName();
					};
				}
				return handler.invoke(proxy, called, args);
			}));
		}

		private interface Action {
			void run() throws Exception;
		}
	}

	public static Test suite() {
		return FilingFixture.suite(TestRememberedDevices.class, SessionService.Module.INSTANCE);
	}
}
