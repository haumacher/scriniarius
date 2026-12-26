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
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * TL-Script functions of the SFTP inbox: what an administrator needs to set up a device.
 *
 * <p>
 * An access is created here and not by a script, so that its name is valid and unique and its
 * password is new. The functions check themselves that an administrator runs the script.
 * </p>
 */
@ScriptPrefix("sftp")
public class SftpFunctions extends TLScriptFunctions {

	/** Key of the name of the server in the result of {@link #connection()}. */
	public static final String HOST_KEY = "host";

	/** Key of the port in the result of {@link #connection()}. */
	public static final String PORT_KEY = "port";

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
	 * What is entered at a device that stores files over SFTP, besides the name of its access and the
	 * password or key.
	 *
	 * <p>
	 * Example: <code>sftpConnection()["port"]</code>
	 * </p>
	 *
	 * @return A dictionary with <code>host</code> (the name of the server, as the user opened the
	 *         application), <code>port</code> (the number of the port) and <code>keys</code> (the
	 *         public keys of the server in the format of <code>OpenSSH</code>, a dictionary of files
	 *         with the entries <code>rsa</code>, <code>ecdsa</code> and <code>ed25519</code>).
	 */
	@Label("Connection of a device over SFTP")
	@SideEffectFree
	public static Map<String, Object> connection() {
		SftpInboxService service = service();
		String host = URI.create(DiscoveryContext.current().url(WebDavService.ENDPOINT)).getHost();

		Map<String, Object> keys = new LinkedHashMap<>();
		for (Map.Entry<HostKeys.Type, KeyPair> entry : service.getKeys().entrySet()) {
			String key = PublicKeys.format(entry.getValue().getPublic()) + "\n";
			keys.put(entry.getKey().id(), BinaryDataFactory.createBinaryData(key.getBytes(StandardCharsets.US_ASCII),
				"text/plain", publicKeyFileName(host, entry.getKey())));
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put(HOST_KEY, host);
		result.put(PORT_KEY, Integer.valueOf(service.getPort()));
		result.put(KEYS_KEY, keys);
		return result;
	}

	/**
	 * The name a public key of the server is downloaded with. It tells which server the key belongs to,
	 * since the file is kept and entered at the device apart from the application.
	 *
	 * @param host
	 *        The name of the server, <code>null</code> if it is not known.
	 */
	static String publicKeyFileName(String host, HostKeys.Type type) {
		// An IPv6 address has characters that not every file system takes.
		String server = host == null ? "" : host.replaceAll("[\\[\\]]", "").replaceAll("[^A-Za-z0-9.-]", "-") + "-";
		return "scriniarius-" + server + type.id() + ".pub";
	}

	/**
	 * Creates an SFTP access with which one device stores files by signing in with a password. Only an
	 * administrator may do so.
	 *
	 * <p>
	 * Example: <code>sftpCreatePasswordAccess("Hall", $target)</code>
	 * </p>
	 *
	 * @param name
	 *        The name of the access, with which the device signs in: letters from A to Z, digits,
	 *        <code>.</code>, <code>_</code> and <code>-</code>. No other access may have it.
	 * @param target
	 *        What the files of the device go to; the application says which folder that is.
	 * @return The new password. Only its hash is stored, so show it once and do not keep it anywhere.
	 */
	@Label("Create SFTP access with a password")
	public static String createPasswordAccess(@Mandatory String name, @Mandatory TLObject target) {
		checkAdministrator();
		service();
		return SftpAccesses.createWithPassword(name, target);
	}

	/**
	 * Creates an SFTP access with which one device stores files by signing in with a key. Only an
	 * administrator may do so.
	 *
	 * <p>
	 * Example: <code>sftpCreateKeyAccess("Hall", "ssh-ed25519 AAAA...", $target)</code>
	 * </p>
	 *
	 * @param name
	 *        The name of the access, with which the device signs in: letters from A to Z, digits,
	 *        <code>.</code>, <code>_</code> and <code>-</code>. No other access may have it.
	 * @param publicKey
	 *        The public key of the device, in the format of <code>OpenSSH</code> or of RFC 4716.
	 * @param target
	 *        What the files of the device go to; the application says which folder that is.
	 * @return The new access.
	 */
	@Label("Create SFTP access with a key")
	public static TLObject createKeyAccess(@Mandatory String name, @Mandatory String publicKey, @Mandatory TLObject target) {
		checkAdministrator();
		service();
		return SftpAccesses.createWithKey(name, PublicKeys.parse(publicKey), target);
	}

	/**
	 * Deletes an SFTP access. The device cannot sign in any more, and a connection that is still open
	 * cannot store anything. Only an administrator may do so.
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
		checkAdministrator();
		if (!SftpAccesses.isAccess(access)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ACCESS);
		}
		SftpAccesses.delete(access);
	}

	private static void checkAdministrator() {
		if (!ThreadContext.isAdmin()) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ADMINISTRATOR);
		}
	}

	private static SftpInboxService service() {
		if (!enabled()) {
			throw new TopLogicException(I18NConstants.ERROR_OFF);
		}
		return SftpInboxService.Module.INSTANCE.getImplementationInstance();
	}

}
