package de.haumacher.scriniarius.webdav;

import java.util.List;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Derived;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.func.misc.AlwaysFalse;
import com.top_logic.service.openapi.common.authentication.SecretConfiguration;
import com.top_logic.service.openapi.common.document.SecuritySchemeObject;
import com.top_logic.service.openapi.common.util.OpenAPIConfigs;
import com.top_logic.service.openapi.server.authentication.Authenticator;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentication;

/**
 * Authenticates a file manager by HTTP basic authentication with the login name of an account
 * and a personal access token of that account as password.
 *
 * <p>
 * A file manager can send nothing but a name and a password, and it stores them. So the password
 * is not the one of the account but a token the person creates for the purpose, with the
 * permission {@link WebDavService#READ_PERMISSION}: it can be revoked alone, reads only, and
 * works for an account that logs in with a second factor.
 * </p>
 */
@Label("Login name and personal access token of a file manager")
public class WebDavTokenAuthentication extends AbstractConfiguredInstance<WebDavTokenAuthentication.Config<?>>
		implements ServerAuthentication<WebDavTokenAuthentication.Config<?>> {

	/**
	 * Configuration options for {@link WebDavTokenAuthentication}.
	 */
	@TagName("webdav-token-authentication")
	public interface Config<I extends WebDavTokenAuthentication> extends ServerAuthentication.Config<I> {

		/**
		 * Never: the tokens are created by the persons they belong to, not configured.
		 */
		@Override
		@Derived(fun = AlwaysFalse.class, args = {})
		boolean isSeparateSecretNeeded();

	}

	/**
	 * Creates a {@link WebDavTokenAuthentication} from configuration.
	 */
	@CalledByReflection
	public WebDavTokenAuthentication(InstantiationContext context, Config<?> config) {
		super(context, config);
	}

	@Override
	public SecuritySchemeObject createSchemaObject(String schemaName) {
		SecuritySchemeObject securityScheme = OpenAPIConfigs.newHTTPAuthentication(schemaName);
		securityScheme.setScheme("Basic");
		securityScheme.setUserContext(true, null);
		return securityScheme;
	}

	@Override
	public Authenticator createAuthenticator(List<? extends SecretConfiguration> availableSecrets) {
		return new WebDavTokenAuthenticator();
	}

}
