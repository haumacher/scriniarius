/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import com.top_logic.base.security.util.Secret;
import com.top_logic.element.accesstoken.SecretTokens;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.model.ModelService;

/**
 * What devices sign in with: the objects of the type <code>sftp:Access</code>.
 *
 * <p>
 * No access rights are checked here, that is up to the caller.
 * </p>
 */
final class SftpAccesses {

	private static final String TYPE = "sftp:Access";

	private static final String NAME = "name";

	private static final String USER = "user";

	private static final String PUBLIC_KEY = "publicKey";

	private static final String PASSWORD_HASH = "passwordHash";

	private static final String CREATED_AT = "createdAt";

	private static final String LAST_USED = "lastUsed";

	/** The time of the last use is written at most this often. */
	private static final long LAST_USED_GRANULARITY = 60_000;

	/** The number of characters of a password. Some devices allow no more than about 30. */
	static final int PASSWORD_LENGTH = 24;

	/** Letters and digits without those easily taken for another one when typed from a screen. */
	static final String PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";

	private static final SecureRandom RANDOM = new SecureRandom();

	private SftpAccesses() {
		// No instances.
	}

	/**
	 * Creates an access with a key.
	 *
	 * @param key
	 *        The key as {@link PublicKeys#parse(String)} returns it.
	 */
	static TLObject createWithKey(Person user, String name, String key) {
		return create(user, name, PUBLIC_KEY, key);
	}

	/**
	 * Creates an access with a new password.
	 *
	 * @return The password, of which only the hash is stored.
	 */
	static String createWithPassword(Person user, String name) {
		StringBuilder password = new StringBuilder(PASSWORD_LENGTH);
		for (int n = 0; n < PASSWORD_LENGTH; n++) {
			password.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
		}
		create(user, name, PASSWORD_HASH, SecretTokens.hash(password.toString()));
		return password.toString();
	}

	private static TLObject create(Person user, String name, String secretAttribute, String secret) {
		if (name == null || name.isBlank()) {
			throw new TopLogicException(I18NConstants.ERROR_NAME_MISSING);
		}
		String label = name.strip();
		try (Transaction tx =
			PersistencyLayer.getKnowledgeBase().beginTransaction(I18NConstants.TX_CREATE_ACCESS__NAME.fill(label))) {
			TLObject access = ModelService.getInstance().getFactory().createObject(type());
			access.tUpdateByName(NAME, label);
			access.tUpdateByName(USER, user);
			access.tUpdateByName(secretAttribute, new Secret(secret));
			access.tUpdateByName(CREATED_AT, new Date());
			tx.commit();
			return access;
		}
	}

	static void delete(TLObject access) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase()
			.beginTransaction(I18NConstants.TX_DELETE_ACCESS__NAME.fill(name(access)))) {
			access.tDelete();
			tx.commit();
		}
	}

	/** Whether the given object is an access of the given account. */
	static boolean belongsTo(Object object, Person user) {
		return object instanceof TLObject access && access.tValid() && type().equals(access.tType())
			&& user.equals(access.tValueByName(USER));
	}

	/**
	 * The access the given password belongs to.
	 *
	 * @return <code>null</code> if there is none or its account may not sign in.
	 */
	static TLObject findByPassword(String login, String password) {
		return find(login, PASSWORD_HASH, SecretTokens.hash(password));
	}

	/**
	 * The access the given key belongs to.
	 *
	 * @param key
	 *        The key as {@link PublicKeys#format(java.security.PublicKey)} returns it.
	 * @return <code>null</code> if there is none or its account may not sign in.
	 */
	static TLObject findByKey(String login, String key) {
		return find(login, PUBLIC_KEY, key);
	}

	/**
	 * Compares with every access of the account, in constant time and without an early end, so that
	 * the time tells nothing about what is stored.
	 */
	private static TLObject find(String login, String attribute, String presented) {
		Person user = login.isEmpty() ? null : Person.byName(login);
		TLObject result = null;
		for (TLObject access : accesses(user)) {
			String expected = Secret.valueOf((Secret) access.tValueByName(attribute));
			if (SecretTokens.constantTimeEquals(expected, presented)) {
				result = access;
			}
		}
		return isUsable(result) ? result : null;
	}

	private static List<TLObject> accesses(Person user) {
		List<TLObject> result = new ArrayList<>();
		for (TLObject access : MetaElementUtil.getAllDirectInstancesOf(type(), TLObject.class)) {
			if (user != null && user.equals(access.tValueByName(USER))) {
				result.add(access);
			}
		}
		return result;
	}

	/** Whether files may be stored with the access: it exists, and its account may sign in. */
	static boolean isUsable(TLObject access) {
		if (access == null || !access.tValid()) {
			return false;
		}
		Person user = user(access);
		return user != null && user.isAlive() && !Boolean.TRUE.equals(user.isLocked());
	}

	/** The account the files of the access belong to. */
	static Person user(TLObject access) {
		return (Person) access.tValueByName(USER);
	}

	private static String name(TLObject access) {
		return (String) access.tValueByName(NAME);
	}

	/** Records the use of the access. */
	static void touch(TLObject access) {
		if (!access.tValid()) {
			return;
		}
		Date now = new Date();
		Date lastUsed = (Date) access.tValueByName(LAST_USED);
		if (lastUsed != null && now.getTime() - lastUsed.getTime() < LAST_USED_GRANULARITY) {
			return;
		}
		try (Transaction tx = PersistencyLayer.getKnowledgeBase()
			.beginTransaction(I18NConstants.TX_USE_ACCESS__NAME.fill(name(access)))) {
			access.tUpdateByName(LAST_USED, now);
			tx.commit();
		}
	}

	private static TLClass type() {
		return (TLClass) TLModelUtil.findType(TYPE);
	}

}
