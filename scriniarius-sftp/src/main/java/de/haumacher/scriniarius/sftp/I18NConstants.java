/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Messages of the SFTP server.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Received the file "{0}" over SFTP.
	 */
	public static ResKey1 TX_RECEIVE_FILE__NAME;

	/**
	 * @en Created the SFTP access "{0}".
	 */
	public static ResKey1 TX_CREATE_ACCESS__NAME;

	/**
	 * @en Deleted the SFTP access "{0}".
	 */
	public static ResKey1 TX_DELETE_ACCESS__NAME;

	/**
	 * @en Recorded the use of the SFTP access "{0}".
	 */
	public static ResKey1 TX_USE_ACCESS__NAME;

	/**
	 * @en Only an administrator may set up scan accesses.
	 */
	public static ResKey ERROR_NO_ADMINISTRATOR;

	/**
	 * @en The application receives no files over SFTP.
	 */
	public static ResKey ERROR_OFF;

	/**
	 * @en Enter a name for the access.
	 */
	public static ResKey ERROR_NAME_MISSING;

	/**
	 * @en A name has 1 to {0} characters: letters from A to Z, digits, ".", "_" and "-".
	 */
	public static ResKey1 ERROR_NAME_NOT_VALID__MAX;

	/**
	 * @en There is already an access with the name "{0}".
	 */
	public static ResKey1 ERROR_NAME_IN_USE__NAME;

	/**
	 * @en This is not an SFTP access.
	 */
	public static ResKey ERROR_NO_ACCESS;

	/**
	 * @en Paste the public key of the device.
	 */
	public static ResKey ERROR_KEY_MISSING;

	/**
	 * @en This is a private key. It must stay on the device; paste the public key.
	 */
	public static ResKey ERROR_KEY_PRIVATE;

	/**
	 * @en This is not a public key in the OpenSSH format or in the format of RFC 4716.
	 */
	public static ResKey ERROR_KEY_NOT_READABLE;

	/**
	 * @en Keys of the type "{0}" are not accepted, only RSA, ECDSA and Ed25519.
	 */
	public static ResKey1 ERROR_KEY_TYPE__TYPE;

	/**
	 * @en The RSA key has {0} bits, at least {1} are needed.
	 */
	public static ResKey2 ERROR_KEY_TOO_SHORT__BITS_MIN;

	/**
	 * @en The RSA key has {0} bits, at most {1} are supported.
	 */
	public static ResKey2 ERROR_KEY_TOO_LONG__BITS_MAX;

	/**
	 * @en The access was deleted.
	 */
	public static ResKey ERROR_ACCESS_GONE;

	/**
	 * @en The file is larger than {0} bytes.
	 */
	public static ResKey1 ERROR_FILE_TOO_LARGE__MAX;

	/**
	 * @en The file could not be stored.
	 */
	public static ResKey ERROR_NOT_STORED;

	static {
		initConstants(I18NConstants.class);
	}
}
