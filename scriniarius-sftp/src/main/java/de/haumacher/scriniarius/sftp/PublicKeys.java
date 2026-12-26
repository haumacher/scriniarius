/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.OpenSshCertificate;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.config.keys.PublicKeyEntryResolver;
import org.apache.sshd.common.util.buffer.ByteArrayBuffer;

import com.top_logic.util.error.TopLogicException;

/**
 * Reads the public keys users enter.
 */
final class PublicKeys {

	/** The fewest bits of an RSA key. */
	static final int MIN_RSA_BITS = 2048;

	/** The most bits of an RSA key: what the database column has room for. */
	static final int MAX_RSA_BITS = 7680;

	private static final String RSA = "ssh-rsa";

	/** The accepted types, by the names SSH gives them. */
	private static final Set<String> TYPES =
		Set.of(RSA, "ssh-ed25519", "ecdsa-sha2-nistp256", "ecdsa-sha2-nistp384", "ecdsa-sha2-nistp521");

	private static final Pattern TYPE_NAME = Pattern.compile("[a-z0-9@.-]{1,64}");

	private static final String RFC_4716_BEGIN = "---- BEGIN SSH2 PUBLIC KEY ----";

	private static final String RFC_4716_END = "---- END SSH2 PUBLIC KEY ----";

	private PublicKeys() {
		// No instances.
	}

	/**
	 * Reads a public key as a user pastes it.
	 *
	 * @param text
	 *        The key in the format of OpenSSH (<code>type base64 comment</code>) or of RFC 4716.
	 * @return The key as {@link #format(PublicKey)} writes it.
	 * @throws TopLogicException
	 *         If this is no key that is accepted, with a message for the user.
	 */
	static String parse(String text) {
		String input = text == null ? "" : text.strip();
		if (input.isEmpty()) {
			throw new TopLogicException(I18NConstants.ERROR_KEY_MISSING);
		}
		if (input.contains("PRIVATE KEY") || input.startsWith("PuTTY-User-Key-File")) {
			throw new TopLogicException(I18NConstants.ERROR_KEY_PRIVATE);
		}
		byte[] data;
		String type;
		try {
			data = Base64.getDecoder().decode(input.startsWith(RFC_4716_BEGIN) ? rfc4716(input) : openSsh(input));
			type = new ByteArrayBuffer(data).getString();
		} catch (RuntimeException ex) {
			throw new TopLogicException(I18NConstants.ERROR_KEY_NOT_READABLE, ex);
		}
		if (!TYPES.contains(type)) {
			throw new TopLogicException(TYPE_NAME.matcher(type).matches()
				? I18NConstants.ERROR_KEY_TYPE__TYPE.fill(type) : I18NConstants.ERROR_KEY_NOT_READABLE);
		}
		PublicKey key;
		try {
			key = new PublicKeyEntry(type, data).resolvePublicKey(null, Map.of(), PublicKeyEntryResolver.FAILING);
		} catch (IOException | GeneralSecurityException | RuntimeException ex) {
			throw new TopLogicException(I18NConstants.ERROR_KEY_NOT_READABLE, ex);
		}
		if (key instanceof RSAPublicKey rsa) {
			int bits = rsa.getModulus().bitLength();
			if (bits < MIN_RSA_BITS) {
				throw new TopLogicException(I18NConstants.ERROR_KEY_TOO_SHORT__BITS_MIN.fill(bits, MIN_RSA_BITS));
			}
			if (bits > MAX_RSA_BITS) {
				throw new TopLogicException(I18NConstants.ERROR_KEY_TOO_LONG__BITS_MAX.fill(bits, MAX_RSA_BITS));
			}
		}
		return format(key);
	}

	/** The key in one line, without a comment: the same key always has the same text. */
	static String format(PublicKey key) {
		return PublicKeyEntry.toString(key);
	}

	/** Whether a device may sign in with the given kind of key at all. */
	static boolean isAccepted(PublicKey key) {
		return key != null && !(key instanceof OpenSshCertificate) && TYPES.contains(KeyUtils.getKeyType(key));
	}

	private static String openSsh(String line) {
		String[] parts = line.split("\\s+", 3);
		if (parts.length < 2 || line.lines().count() > 1) {
			throw new IllegalArgumentException("Not a type and a key.");
		}
		return parts[1];
	}

	/**
	 * The Base64 text between the markers, without the headers: lines with a colon, continued on the
	 * next line by a backslash at the end.
	 */
	private static String rfc4716(String text) {
		StringBuilder result = new StringBuilder();
		boolean header = false;
		List<String> lines = text.lines().map(String::strip).toList();
		for (String line : lines.subList(1, lines.size())) {
			if (line.equals(RFC_4716_END)) {
				return result.toString();
			}
			if (header || line.indexOf(':') >= 0) {
				header = line.endsWith("\\");
			} else {
				result.append(line);
			}
		}
		throw new IllegalArgumentException("The end of the key is missing.");
	}

}
