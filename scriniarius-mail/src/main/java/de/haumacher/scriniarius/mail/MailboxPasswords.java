/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;

import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.credential.SecretPhase;
import com.top_logic.basic.credential.SecretStoreService;
import com.top_logic.basic.encryption.AuthenticatedEncryption;
import com.top_logic.basic.encryption.InvalidCipherTextException;
import com.top_logic.basic.exception.I18NRuntimeException;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.secret.EncryptionKeySecret;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps the passwords of the mailboxes in the database, encrypted with a key that is not there.
 *
 * <p>
 * The key is a secret of the installation, see {@link MailboxService.Config#getKeySecret()}. It is made
 * when the first password is stored. Each password is bound to its mailbox, the server and the login
 * name: whoever changes one of these in the database, or with a script, cannot have the password sent
 * to another server.
 * </p>
 *
 * <p>
 * The <code>keySecret</code> of the methods is the name of this secret. No access rights are checked
 * here, that is up to the caller. No error and no entry of the log has a password.
 * </p>
 */
final class MailboxPasswords {

	private static final String TABLE = "MailboxPassword";

	private static final String MAILBOX = "mailbox";

	private static final String CIPHER_TEXT = "cipherText";

	/** So that nothing else that is encrypted with the same key is taken for a password. */
	private static final String PURPOSE = "de.haumacher.scriniarius.mail";

	private static final int KEY_BYTES = 32;

	private MailboxPasswords() {
		// No instances.
	}

	/**
	 * Makes the key if there is none. Outside of a transaction, since the key is no part of the
	 * database.
	 *
	 * @throws TopLogicException
	 *         If there is no usable key and none can be stored.
	 */
	static synchronized void ensureKey(String name) {
		try {
			if (SecretStoreService.lookupSecret(name, SecretPhase.STARTUP) == null) {
				byte[] key = new byte[KEY_BYTES];
				new SecureRandom().nextBytes(key);
				SecretStoreService.storeSecret(name, Base64.getEncoder().encodeToString(key), SecretPhase.STARTUP);
				Arrays.fill(key, (byte) 0);
				Logger.info("Made the key '" + name + "' for the passwords of the mailboxes.", MailboxPasswords.class);
			}
			encryption(name);
		} catch (I18NRuntimeException ex) {
			throw new TopLogicException(I18NConstants.ERROR_NO_KEY__REASON.fill(ex.getErrorKey()));
		}
	}

	/** Stores the password of the mailbox, in the transaction of the caller. */
	static void write(TLObject mailbox, MailServer server, String password, String keySecret) {
		byte[] plain = password.getBytes(StandardCharsets.UTF_8);
		String cipherText =
			Base64.getEncoder().encodeToString(encryption(keySecret).encrypt(plain, associatedData(mailbox, server)));
		Arrays.fill(plain, (byte) 0);

		KnowledgeItem row = row(mailbox);
		if (row == null) {
			kb().createKnowledgeItem(TABLE,
				Map.<String, Object> of(MAILBOX, mailbox.tHandle(), CIPHER_TEXT, cipherText).entrySet(),
				KnowledgeItem.class);
		} else {
			row.setAttributeValue(CIPHER_TEXT, cipherText);
		}
	}

	/**
	 * The password of the mailbox.
	 *
	 * @throws MailProblem
	 *         If it cannot be read: it has to be entered again.
	 */
	static String read(TLObject mailbox, MailServer server, String keySecret) throws MailProblem {
		KnowledgeItem row = row(mailbox);
		if (row == null) {
			throw unreadable();
		}
		try {
			byte[] cipherText = Base64.getDecoder().decode((String) row.getAttributeValue(CIPHER_TEXT));
			return new String(encryption(keySecret).decrypt(cipherText, associatedData(mailbox, server)), StandardCharsets.UTF_8);
		} catch (InvalidCipherTextException | IllegalArgumentException | I18NRuntimeException ex) {
			// Encrypted for another server, with another key, or without a key.
			throw unreadable();
		}
	}

	private static MailProblem unreadable() {
		ResKey reason = I18NConstants.PROBLEM_PASSWORD_UNREADABLE;
		return new MailProblem(reason);
	}

	private static KnowledgeItem row(TLObject mailbox) {
		return (KnowledgeItem) kb().getObjectByAttribute(TABLE, MAILBOX, mailbox.tHandle());
	}

	private static AuthenticatedEncryption encryption(String keySecret) {
		return EncryptionKeySecret.encryption(keySecret);
	}

	private static byte[] associatedData(TLObject mailbox, MailServer server) {
		// Each on a line of its own, which none of them contains.
		String data = String.join("\n", PURPOSE, IdentifierUtil.toExternalForm(mailbox.tIdLocal()), server.host(),
			Integer.toString(server.port()), server.encryption().name(), server.login());
		return data.getBytes(StandardCharsets.UTF_8);
	}

	private static KnowledgeBase kb() {
		return PersistencyLayer.getKnowledgeBase();
	}

}
