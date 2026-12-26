/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.LinkedHashMap;
import java.util.Map;

import com.top_logic.base.discovery.DiscoveryContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * TL-Script functions of the SFTP inbox: what a person needs to set up a device.
 *
 * <p>
 * They act for the account that runs the script and check that here: nobody needs the right to
 * create or change an access, with which a script could make one for somebody else.
 * </p>
 */
@ScriptPrefix("sftp")
public class SftpFunctions extends TLScriptFunctions {

	/** Key of the name of the server in the result of {@link #connection()}. */
	public static final String HOST_KEY = "host";

	/** Key of the port in the result of {@link #connection()}. */
	public static final String PORT_KEY = "port";

	/** Key of the login name in the result of {@link #connection()}. */
	public static final String USER_KEY = "user";

	/** Key of the public keys of the server in the result of {@link #connection()}. */
	public static final String KEYS_KEY = "keys";

	/**
	 * Whether the application receives files over SFTP, that is, whether the port is open.
	 *
	 * <p>
	 * Example: <code>sftpEnabled()</code>
	 * </p>
	 *
	 * @return <code>false</code> as well if a port is configured but could not be opened.
	 */
	@Label("Files are received over SFTP")
	@SideEffectFree
	public static boolean enabled() {
		return SftpInboxService.Module.INSTANCE.isActive()
			&& SftpInboxService.Module.INSTANCE.getImplementationInstance().isOpen();
	}

	/**
	 * What the current user enters at a device that stores files over SFTP.
	 *
	 * <p>
	 * Example: <code>sftpConnection()["port"]</code>
	 * </p>
	 *
	 * @return A dictionary with <code>host</code> (the name of the server, as the user opened the
	 *         application), <code>port</code> (the number of the port), <code>user</code> (the login
	 *         name) and <code>keys</code> (the public keys of the server in the format of <code>OpenSSH</code>,
	 *         a dictionary of files with the entries <code>rsa</code>, <code>ecdsa</code> and
	 *         <code>ed25519</code>).
	 */
	@Label("Connection of a device over SFTP")
	@SideEffectFree
	public static Map<String, Object> connection() {
		Person account = account();
		SftpInboxService service = service();

		Map<String, Object> keys = new LinkedHashMap<>();
		for (Map.Entry<HostKeys.Type, KeyPair> entry : service.getKeys().entrySet()) {
			String key = PublicKeys.format(entry.getValue().getPublic()) + "\n";
			keys.put(entry.getKey().id(), BinaryDataFactory.createBinaryData(key.getBytes(StandardCharsets.US_ASCII),
				"text/plain", entry.getKey().fileName() + ".pub"));
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put(HOST_KEY, URI.create(DiscoveryContext.current().url(WebDavService.ENDPOINT)).getHost());
		result.put(PORT_KEY, Integer.valueOf(service.getPort()));
		result.put(USER_KEY, account.getName());
		result.put(KEYS_KEY, keys);
		return result;
	}

	/**
	 * Creates an SFTP access of the current user, with which one device stores files for this user
	 * by signing in with a password.
	 *
	 * <p>
	 * Example: <code>sftpCreatePasswordAccess("Scanner in the hall")</code>
	 * </p>
	 *
	 * @param name
	 *        What the user calls the device.
	 * @return The new password. Only its hash is stored, so show it to the user once and do not keep
	 *         it anywhere.
	 */
	@Label("Create SFTP access with a password")
	public static String createPasswordAccess(String name) {
		Person account = account();
		service();
		return SftpAccesses.createWithPassword(account, name);
	}

	/**
	 * Creates an SFTP access of the current user, with which one device stores files for this user
	 * by signing in with a key.
	 *
	 * <p>
	 * Example: <code>sftpCreateKeyAccess("Scanner in the hall", "ssh-ed25519 AAAA...")</code>
	 * </p>
	 *
	 * @param name
	 *        What the user calls the device.
	 * @param publicKey
	 *        The public key of the device, in the format of <code>OpenSSH</code> or of RFC 4716.
	 */
	@Label("Create SFTP access with a key")
	public static void createKeyAccess(String name, String publicKey) {
		Person account = account();
		service();
		SftpAccesses.createWithKey(account, name, PublicKeys.parse(publicKey));
	}

	/**
	 * Deletes an SFTP access of the current user. The device cannot sign in any more, and a
	 * connection that is still open cannot store anything.
	 *
	 * <p>
	 * Example: <code>sftpDeleteAccess($access)</code>
	 * </p>
	 *
	 * @param access
	 *        The access.
	 */
	@Label("Delete SFTP access")
	public static void deleteAccess(TLObject access) {
		if (!SftpAccesses.belongsTo(access, account())) {
			throw new TopLogicException(I18NConstants.ERROR_NOT_YOUR_ACCESS);
		}
		SftpAccesses.delete(access);
	}

	private static Person account() {
		Person account = TLContext.currentUser();
		if (account == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ACCOUNT);
		}
		return account;
	}

	private static SftpInboxService service() {
		if (!enabled()) {
			throw new TopLogicException(I18NConstants.ERROR_OFF);
		}
		return SftpInboxService.Module.INSTANCE.getImplementationInstance();
	}

}
