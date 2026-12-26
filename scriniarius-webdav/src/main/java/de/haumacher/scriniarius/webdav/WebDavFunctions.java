package de.haumacher.scriniarius.webdav;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import com.top_logic.base.discovery.DiscoveryContext;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

/**
 * TL-Script functions of the file access: what a person needs to open the application in a file
 * manager, and what connects an app to one of its folders.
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

	/** Key of the connect link in the result of {@link #connection(String, String)}. */
	public static final String LINK_KEY = "link";

	/** Key of the connect link as QR code in the result of {@link #connection(String, String)}. */
	public static final String QR_KEY = "qr";

	private static final int QR_SIZE = 320;

	/**
	 * What connects an app on a device of the current user to a folder of the file access, so that
	 * the app puts files into that folder: a link holding the address of the folder, the login
	 * name and a fresh access token, also as QR code.
	 *
	 * <p>
	 * The link has the form <code>davs://name:token@host/app/dav/folder/#label</code>, which is
	 * the address of the folder as the file managers of Linux desktops write it (<code>dav</code>
	 * for plain HTTP), with the login name and the password in front of the host. An app that
	 * sends files over WebDAV reads all its settings from it, e.g. <code>ScanMe</code> when it
	 * scans the QR code.
	 * </p>
	 *
	 * <p>
	 * The function creates a personal access token of the current user that allows to read and
	 * change files. Only its hash is stored, so the link is shown this one time; the user revokes
	 * the token among the connected applications of the settings.
	 * </p>
	 *
	 * <p>
	 * Example: <code>webdavConnection("inbox", "My documents")["link"]</code>
	 * </p>
	 *
	 * @param folder
	 *        The folder the app sends to: the names from the top folder down, separated by
	 *        <code>/</code>. Empty or <code>null</code> for the top. A folder that is no object
	 *        is best named by its <code>"id"</code>: its name may be in the language of the
	 *        user, and the link must stay right when the user changes the language.
	 * @param label
	 *        What the app calls the connection, e.g. the name of the application. May be
	 *        <code>null</code>.
	 * @return A dictionary with <code>link</code> (the connect link), <code>qr</code> (the link
	 *         as QR code, a PNG picture), <code>address</code> (the address of the folder),
	 *         <code>user</code> (the login name) and <code>token</code> (the created token).
	 */
	@Label("Connection of an app to a folder")
	public static Map<String, Object> connection(String folder, String label) {
		Person account = TLContext.currentUser();
		if (account == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ACCOUNT);
		}
		WebDavService service = WebDavService.getInstance();
		if (service == null) {
			throw new TopLogicException(I18NConstants.ERROR_OFF);
		}
		if (!service.isWritable()) {
			throw new TopLogicException(I18NConstants.ERROR_NOT_WRITABLE);
		}
		StringBuilder path = new StringBuilder();
		if (folder != null) {
			for (String segment : folder.split("/")) {
				if (!segment.isEmpty()) {
					path.append('/').append(encode(segment));
				}
			}
		}
		path.append('/');
		URI endpoint = URI.create(DiscoveryContext.current().url(WebDavService.ENDPOINT));
		String address = endpoint + path.toString();

		String date = DateFormat.getDateInstance(DateFormat.MEDIUM, TLContext.getLocale()).format(new Date());
		String name = Resources.getInstance().getString(I18NConstants.TOKEN_NAME_APP__DATE.fill(date));
		String token =
			AccessTokens.create(account, name, null, List.of(WebDavService.WRITE_PERMISSION), null).plain();

		StringBuilder link = new StringBuilder("https".equals(endpoint.getScheme()) ? "davs" : "dav");
		link.append("://").append(encode(account.getName())).append(':').append(encode(token)).append('@');
		link.append(endpoint.getRawAuthority());
		link.append(endpoint.getRawPath() == null ? "" : endpoint.getRawPath()).append(path);
		if (label != null && !label.isBlank()) {
			link.append('#').append(encode(label.strip()));
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put(LINK_KEY, link.toString());
		result.put(QR_KEY, qrCode(link.toString()));
		result.put(ADDRESS_KEY, address);
		result.put(USER_KEY, account.getName());
		result.put(TOKEN_KEY, token);
		return result;
	}

	/**
	 * Lets the application do the work on an object that it does on a file a file manager added, e.g.
	 * read it.
	 *
	 * <p>
	 * The work takes time. It starts in the background once the current transaction is committed, and
	 * not at all if that is rolled back. The function does not wait for it.
	 * </p>
	 *
	 * <p>
	 * Example: <code>webdavProcess($document)</code>
	 * </p>
	 *
	 * @param object
	 *        The object to work on.
	 * @return The given object.
	 */
	@Label("Process an object in the background")
	public static TLObject process(@Mandatory TLObject object) {
		WebDavService service = WebDavService.getInstance();
		if (service == null) {
			throw new TopLogicException(I18NConstants.ERROR_OFF);
		}
		service.processAfterCommit(object);
		return object;
	}

	/**
	 * Writes a part of an address so that nothing in it has a meaning in an address.
	 */
	private static String encode(String part) {
		return URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static BinaryData qrCode(String text) {
		try {
			BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE,
				Map.of(EncodeHintType.MARGIN, Integer.valueOf(2)));
			ByteArrayOutputStream buffer = new ByteArrayOutputStream();
			MatrixToImageWriter.writeToStream(matrix, "PNG", buffer);
			return BinaryDataFactory.createBinaryData(buffer.toByteArray(), "image/png", "connect.png");
		} catch (WriterException | IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_QR_CODE, ex);
		}
	}

}
