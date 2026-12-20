package de.haumacher.scriniarius.scan.inbox;

import java.util.List;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Derived;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.func.misc.AlwaysFalse;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.service.openapi.common.authentication.SecretConfiguration;
import com.top_logic.service.openapi.common.document.SecuritySchemeObject;
import com.top_logic.service.openapi.common.util.OpenAPIConfigs;
import com.top_logic.service.openapi.server.authentication.Authenticator;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentication;

/**
 * Authenticates a scan client by a personal access token in the header
 * <code>Authorization: Bearer</code>.
 *
 * <p>
 * The tokens are not configured: each person creates their own in the application, with the
 * permission {@link ScanInboxService#SUBMIT_PERMISSION}, and the request acts as that person. See
 * {@link AccessTokens} for the format and the storage of the tokens.
 * </p>
 */
@Label("Personal access token of a scan client")
public class ScanTokenAuthentication extends AbstractConfiguredInstance<ScanTokenAuthentication.Config<?>>
		implements ServerAuthentication<ScanTokenAuthentication.Config<?>> {

	/** The HTTP authentication scheme a token is sent with. */
	public static final String BEARER_SCHEME = "Bearer";

	/**
	 * Configuration options for {@link ScanTokenAuthentication}.
	 */
	@TagName("scan-token-authentication")
	public interface Config<I extends ScanTokenAuthentication> extends ServerAuthentication.Config<I> {

		/**
		 * Never: the tokens are created by the persons they belong to, not configured.
		 */
		@Override
		@Derived(fun = AlwaysFalse.class, args = {})
		boolean isSeparateSecretNeeded();

	}

	/**
	 * Creates a {@link ScanTokenAuthentication} from configuration.
	 */
	@CalledByReflection
	public ScanTokenAuthentication(InstantiationContext context, Config<?> config) {
		super(context, config);
	}

	@Override
	public SecuritySchemeObject createSchemaObject(String schemaName) {
		SecuritySchemeObject securityScheme = OpenAPIConfigs.newHTTPAuthentication(schemaName);
		securityScheme.setScheme(BEARER_SCHEME);
		securityScheme.setUserContext(true, null);
		return securityScheme;
	}

	@Override
	public Authenticator createAuthenticator(List<? extends SecretConfiguration> availableSecrets) {
		return new ScanTokenAuthenticator();
	}

}
