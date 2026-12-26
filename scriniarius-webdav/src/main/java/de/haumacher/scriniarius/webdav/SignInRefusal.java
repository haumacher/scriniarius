package de.haumacher.scriniarius.webdav;

import java.time.Instant;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import com.top_logic.base.accesscontrol.AuthorizationUtil;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.AccessToken;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.service.openapi.server.authentication.AuthenticationFailure;
import com.top_logic.service.openapi.server.authentication.accesstoken.I18NConstants;
import com.top_logic.util.Resources;

/**
 * Words the log line about a refused sign-in of a WebDAV client.
 *
 * <p>
 * The engine tells neither the client nor the log why it refuses a login name with an access token, so
 * that nobody learns anything about the tokens of others. The log is read by administrators only. This
 * class goes through the checks of the engine again to name the reason. It decides nothing: the
 * request is refused already.
 * </p>
 */
final class SignInRefusal {

	/** What the names of the permissions for the file access start with. */
	private static final String PERMISSION_PREFIX = "webdav:";

	private static final int MAX_NAME_LENGTH = 100;

	private static final Pattern LINE_BREAKING = Pattern.compile("[\\p{Cntrl}\\x{85}\\x{2028}\\x{2029}]+");

	private SignInRefusal() {
		// No instances.
	}

	/**
	 * The log line. It contains the login name as sent, but nothing of the password.
	 *
	 * @param req
	 *        A request with an <code>Authorization</code> header.
	 * @param failure
	 *        Why the engine has refused it.
	 */
	static String message(HttpServletRequest req, AuthenticationFailure failure) {
		String request = " for " + req.getMethod() + " " + req.getRequestURI() + ": ";
		String header = AuthorizationUtil.getAuthorizationHeader(req);
		if (!AuthorizationUtil.isBasicAuthentiation(header)) {
			return "Refused a WebDAV sign-in" + request + "The client does not use basic authentication.";
		}
		return AuthorizationUtil.retrieveBasicAuthCredentials(header,
			(login, password) -> "Refused the WebDAV sign-in of '" + oneLine(shortened(login)) + "'" + request
				+ oneLine(reason(login, new String(password), failure)));
	}

	private static String reason(String login, String password, AuthenticationFailure failure) {
		ResKey key = failure.getErrorKey();
		String reason = I18NConstants.ERROR_ACCESS_TOKEN_BASIC_REFUSED.equals(key) ? tokenReason(login, password) : null;
		return reason != null ? reason : Resources.getSystemInstance().getString(key);
	}

	/** The first check of the engine the token does not pass, <code>null</code> if it passes all by now. */
	private static String tokenReason(String login, String password) {
		if (!AccessTokens.hasFormat(password)) {
			return "The password is not an access token.";
		}
		return ThreadContext.inSystemContext(SignInRefusal.class, () -> {
			AccessToken token = AccessTokens.find(password);
			if (token == null) {
				return "The access token is unknown.";
			}
			if (AccessTokenPermissions.getInstance().withImplied(AccessTokens.permissions(token)).stream()
				.noneMatch(permission -> permission.startsWith(PERMISSION_PREFIX))) {
				return "The access token has no permission for the file access.";
			}
			if (!login.equalsIgnoreCase(token.getOwner().getName())) {
				return "The login name is not the one of the owner of the access token.";
			}
			if (AccessTokens.isExpired(token, Instant.now())) {
				return "The access token has expired.";
			}
			return null;
		});
	}

	private static String shortened(String login) {
		return login.codePointCount(0, login.length()) <= MAX_NAME_LENGTH ? login
			: login.substring(0, login.offsetByCodePoints(0, MAX_NAME_LENGTH)) + "…";
	}

	/** The text without what would break the line of the log. */
	static String oneLine(String text) {
		return LINE_BREAKING.matcher(text).replaceAll(" ");
	}

}
