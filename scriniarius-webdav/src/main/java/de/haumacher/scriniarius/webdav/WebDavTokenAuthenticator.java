package de.haumacher.scriniarius.webdav;

import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.base.accesscontrol.AuthorizationUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.AccessToken;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.service.openapi.server.authentication.AuthenticationFailure;
import com.top_logic.service.openapi.server.authentication.Authenticator;
import com.top_logic.service.openapi.server.authentication.GrantedScopes;

/**
 * Resolves <code>Authorization: Basic</code> with a login name and a personal access token as
 * password to the person who created the token.
 *
 * <p>
 * The token must have the permission {@link WebDavService#READ_PERMISSION} and belong to the
 * account of the login name. Every refusal is the same <code>401</code> with a
 * <code>WWW-Authenticate: Basic</code> challenge, whatever was wrong, and neither the answer nor
 * the log contains the password.
 * </p>
 *
 * <p>
 * Runs in the system interaction the endpoint opens for resolving a credential.
 * </p>
 */
public class WebDavTokenAuthenticator implements Authenticator {

	@Override
	public Person authenticate(HttpServletRequest req, HttpServletResponse resp) throws AuthenticationFailure {
		String header = AuthorizationUtil.getAuthorizationHeader(req);
		if (header == null || !AuthorizationUtil.isBasicAuthentiation(header)) {
			throw failure(I18NConstants.ERROR_NO_CREDENTIALS);
		}
		String[] credentials;
		try {
			credentials = AuthorizationUtil.retrieveBasicAuthCredentials(header,
				(user, password) -> new String[] { user, new String(password) });
		} catch (RuntimeException ex) {
			throw failure(I18NConstants.ERROR_NO_CREDENTIALS);
		}
		String user = credentials[0] == null ? "" : credentials[0].strip();
		String presented = credentials[1].strip();
		if (!AccessTokens.hasFormat(presented)) {
			throw failure(I18NConstants.ERROR_NOT_ACCEPTED);
		}
		AccessToken token = AccessTokens.find(presented);
		Instant now = Instant.now();
		if (token == null || !AccessTokens.hasPermission(token, WebDavService.READ_PERMISSION)
			|| AccessTokens.isExpired(token, now) || !token.getOwner().getName().equalsIgnoreCase(user)) {
			throw failure(I18NConstants.ERROR_NOT_ACCEPTED);
		}
		try {
			AccessTokens.touch(token, now);
		} catch (RuntimeException ex) {
			// A last-used stamp that could not be written is no reason to refuse a valid credential.
			Logger.warn("Could not record the use of personal access token '" + token.getName() + "' of '"
				+ token.getOwner().getName() + "'.", ex, WebDavTokenAuthenticator.class);
		}
		GrantedScopes.report(req, AccessTokens.permissions(token));
		return token.getOwner();
	}

	private static AuthenticationFailure failure(ResKey message) {
		AuthenticationFailure result = new AuthenticationFailure(message);
		result.setResponseEnhancer((response, failure, path) -> {
			AuthorizationUtil.setBasicAuthAuthenticationRequestHeader(response);
			response.sendError(HttpServletResponse.SC_UNAUTHORIZED, failure.getMessage());
		});
		return result;
	}

}
