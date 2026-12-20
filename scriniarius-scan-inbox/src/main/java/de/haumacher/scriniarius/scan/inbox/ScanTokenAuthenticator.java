package de.haumacher.scriniarius.scan.inbox;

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
 * Resolves <code>Authorization: Bearer &lt;token&gt;</code> to the person who created the personal
 * access token.
 *
 * <p>
 * Only a token with the permission {@link ScanInboxService#SUBMIT_PERMISSION} is accepted. A token
 * created for other endpoints only is refused exactly like an unknown one, so a client learns
 * nothing about tokens it may not use here. Every refusal is a <code>401</code> with a
 * <code>WWW-Authenticate: Bearer</code> challenge, and neither the answer nor the log contains the
 * presented token. A bearer value that does not have the format of a personal access token is
 * refused without a database lookup, so that the sign-in through OAuth can be configured beside
 * this scheme.
 * </p>
 *
 * <p>
 * Runs in the system interaction the endpoint opens for resolving a credential, so the lookup sees
 * every token and the last-used stamp can be committed.
 * </p>
 */
public class ScanTokenAuthenticator implements Authenticator {

	private static final String BEARER = ScanTokenAuthentication.BEARER_SCHEME + ' ';

	@Override
	public Person authenticate(HttpServletRequest req, HttpServletResponse resp) throws AuthenticationFailure {
		String header = AuthorizationUtil.getAuthorizationHeader(req);
		if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			throw failure(I18NConstants.ERROR_NO_TOKEN, null);
		}
		String presented = header.substring(BEARER.length()).strip();
		if (!AccessTokens.hasFormat(presented)) {
			throw failure(I18NConstants.ERROR_TOKEN_NOT_ACCEPTED, "invalid_token");
		}
		AccessToken token = AccessTokens.find(presented);
		if (token == null || !AccessTokens.hasPermission(token, ScanInboxService.SUBMIT_PERMISSION)) {
			throw failure(I18NConstants.ERROR_TOKEN_NOT_ACCEPTED, "invalid_token");
		}
		Instant now = Instant.now();
		if (AccessTokens.isExpired(token, now)) {
			throw failure(I18NConstants.ERROR_TOKEN_EXPIRED, "invalid_token");
		}
		try {
			AccessTokens.touch(token, now);
		} catch (RuntimeException ex) {
			// A last-used stamp that could not be written - two requests racing on one token, say -
			// is no reason to refuse a valid credential.
			Logger.warn("Could not record the use of personal access token '" + token.getName() + "' of '"
				+ token.getOwner().getName() + "'.", ex, ScanTokenAuthenticator.class);
		}
		GrantedScopes.report(req, AccessTokens.permissions(token));
		return token.getOwner();
	}

	/**
	 * A refusal with a bearer challenge.
	 *
	 * @param error
	 *        The RFC 6750 error code, or <code>null</code> for a request that carried no token.
	 */
	private static AuthenticationFailure failure(ResKey message, String error) {
		AuthenticationFailure result = new AuthenticationFailure(message);
		result.setResponseEnhancer((response, failure, path) -> {
			Logger.info("Refused a personal access token for '" + path + "': " + failure.getMessage(),
				ScanTokenAuthenticator.class);
			AuthorizationUtil.setBearerAuthenticationRequestHeader(response, error, null);
			response.sendError(HttpServletResponse.SC_UNAUTHORIZED, failure.getMessage());
		});
		return result;
	}

}
