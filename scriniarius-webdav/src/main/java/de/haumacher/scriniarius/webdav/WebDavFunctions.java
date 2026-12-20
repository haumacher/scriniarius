package de.haumacher.scriniarius.webdav;

import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.base.discovery.DiscoveryContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

/**
 * TL-Script functions of the file access: what a person needs to open the application in a file
 * manager.
 */
@ScriptPrefix("webdav")
public class WebDavFunctions extends TLScriptFunctions {

	/** Key of the address in the result of {@link #invitation(Boolean, Boolean)}. */
	public static final String ADDRESS_KEY = "address";

	/** Key of the address for file managers of Linux desktops in the result. */
	public static final String DAV_ADDRESS_KEY = "davAddress";

	/** Key of the login name in the result of {@link #invitation(Boolean, Boolean)}. */
	public static final String USER_KEY = "user";

	/** Key of the access token in the result of {@link #invitation(Boolean, Boolean)}. */
	public static final String TOKEN_KEY = "token";

	/** Key of whether the application lets a file manager change something. */
	public static final String WRITABLE_KEY = "writable";

	/** Key of whether the created token allows to change something. */
	public static final String WRITING_KEY = "writing";

	/**
	 * What the current user enters in a file manager to see the application as folders and files:
	 * the address, the login name and, as password, an access token.
	 *
	 * <p>
	 * With a token, the function creates a personal access token of the current user that allows
	 * to read files, or to read and change them. The token is shown this one time only; the user
	 * revokes it among the connected applications of the settings.
	 * </p>
	 *
	 * <p>
	 * Example: <code>webdavInvitation(false)["address"]</code>
	 * </p>
	 *
	 * @param withToken
	 *        Whether an access token is created.
	 * @param writing
	 *        Whether the token allows to change files as well. Without it, the token allows to
	 *        read only.
	 * @return A dictionary with <code>address</code> (the address, e.g.
	 *         <code>https://host/app/dav</code>), <code>davAddress</code> (the same for the file
	 *         managers of Linux desktops, e.g. <code>davs://host/app/dav</code>),
	 *         <code>user</code> (the login name), <code>token</code> (the created token, or
	 *         <code>null</code>), <code>writing</code> (whether that token allows to change
	 *         files) and <code>writable</code> (whether the application lets a file manager
	 *         change anything).
	 */
	@Label("Invitation for a file manager")
	public static Map<String, Object> invitation(Boolean withToken, Boolean writing) {
		Person account = TLContext.currentUser();
		if (account == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ACCOUNT);
		}
		WebDavService service = WebDavService.getInstance();
		if (service == null) {
			throw new TopLogicException(I18NConstants.ERROR_OFF);
		}
		boolean write = Boolean.TRUE.equals(writing) && service.isWritable();
		String address = DiscoveryContext.current().url(WebDavService.ENDPOINT);
		String token = null;
		if (Boolean.TRUE.equals(withToken)) {
			String date = DateFormat.getDateInstance(DateFormat.MEDIUM, TLContext.getLocale()).format(new Date());
			String name = Resources.getInstance()
				.getString((write ? I18NConstants.TOKEN_NAME_WRITE__DATE : I18NConstants.TOKEN_NAME__DATE).fill(date));
			token = AccessTokens.create(account, name, null,
				List.of(write ? WebDavService.WRITE_PERMISSION : WebDavService.READ_PERMISSION), null).plain();
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put(ADDRESS_KEY, address);
		result.put(DAV_ADDRESS_KEY, address.startsWith("https:") ? "davs:" + address.substring("https:".length())
			: address.startsWith("http:") ? "dav:" + address.substring("http:".length()) : address);
		result.put(USER_KEY, account.getName());
		result.put(TOKEN_KEY, token);
		result.put(WRITING_KEY, Boolean.valueOf(token != null && write));
		result.put(WRITABLE_KEY, Boolean.valueOf(service.isWritable()));
		return result;
	}

}
