/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.security.SecureRandom;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;

import com.top_logic.base.security.util.Secret;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.SecretTokens;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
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

	private static final String TARGET = "target";

	private static final String PUBLIC_KEY = "publicKey";

	private static final String PASSWORD_HASH = "passwordHash";

	private static final String SIGN_IN = "signIn";

	/** The classifier of the type <code>sftp:SignIn</code>. */
	private static final String PUBLIC_KEY_SIGN_IN = "PublicKey";

	private static final String CREATED_AT = "createdAt";

	private static final String LAST_USED = "lastUsed";

	/** The time of the last use is written at most this often. */
	private static final long LAST_USED_GRANULARITY = 60_000;

	/** The number of characters of a password. Some devices allow no more than about 30. */
	static final int PASSWORD_LENGTH = 24;

	/** Letters and digits without those easily taken for another one when typed from a screen. */
	static final String PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";

	/** The most characters of a name. */
	static final int MAX_NAME_LENGTH = 64;

	/** The name is the login name of the device, so it has only what every device can enter. */
	private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9._-]{1," + MAX_NAME_LENGTH + "}");

	/** Held while an access is created, so that no name is given twice. */
	private static final Object CREATION = new Object();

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
	static TLObject createWithKey(String name, String key, TLObject target) {
		return create(name, target, PUBLIC_KEY, key);
	}

	/**
	 * Creates an access with a new password.
	 *
	 * @return The password, of which only the hash is stored.
	 */
	static String createWithPassword(String name, TLObject target) {
		StringBuilder password = new StringBuilder(PASSWORD_LENGTH);
		for (int n = 0; n < PASSWORD_LENGTH; n++) {
			password.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
		}
		create(name, target, PASSWORD_HASH, SecretTokens.hash(password.toString()));
		return password.toString();
	}

	private static TLObject create(String name, TLObject target, String secretAttribute, String secret) {
		synchronized (CREATION) {
			// To see an access that was created since the session looked last.
			HistoryUtils.updateSessionRevision();
			ResKey problem = checkName(null, name);
			if (problem != null) {
				throw new TopLogicException(problem);
			}
			try (Transaction tx = PersistencyLayer.getKnowledgeBase()
				.beginTransaction(I18NConstants.TX_CREATE_ACCESS__NAME.fill(name))) {
				TLObject access = ModelService.getInstance().getFactory().createObject(type());
				access.tUpdateByName(NAME, name);
				access.tUpdateByName(TARGET, target);
				access.tUpdateByName(secretAttribute, new Secret(secret));
				access.tUpdateByName(CREATED_AT, new Date());
				tx.commit();
				return access;
			}
		}
	}

	/**
	 * Why an access cannot have the given name.
	 *
	 * @param self
	 *        The access, <code>null</code> for a new one.
	 * @return <code>null</code> if it can.
	 */
	static ResKey checkName(TLObject self, String name) {
		if (name == null || name.isEmpty()) {
			return I18NConstants.ERROR_NAME_MISSING;
		}
		if (!VALID_NAME.matcher(name).matches()) {
			return I18NConstants.ERROR_NAME_NOT_VALID__MAX.fill(Integer.valueOf(MAX_NAME_LENGTH));
		}
		for (TLObject access : accesses()) {
			if (access != self && name.equals(name(access))) {
				return I18NConstants.ERROR_NAME_IN_USE__NAME.fill(name);
			}
		}
		return null;
	}

	static void delete(TLObject access) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase()
			.beginTransaction(I18NConstants.TX_DELETE_ACCESS__NAME.fill(name(access)))) {
			access.tDelete();
			tx.commit();
		}
	}

	/** Whether the given object is an access that exists. */
	static boolean isAccess(Object object) {
		return object instanceof TLObject access && access.tValid() && type().equals(access.tType());
	}

	/**
	 * The access with the given name and password.
	 *
	 * @return <code>null</code> if there is none.
	 */
	static TLObject findByPassword(String login, String password) {
		return find(login, PASSWORD_HASH, SecretTokens.hash(password));
	}

	/**
	 * The access with the given name and key.
	 *
	 * @param key
	 *        The key as {@link PublicKeys#format(java.security.PublicKey)} returns it.
	 * @return <code>null</code> if there is none.
	 */
	static TLObject findByKey(String login, String key) {
		return find(login, PUBLIC_KEY, key);
	}

	/**
	 * Compares with every access, in constant time and without an early end, so that the time tells
	 * nothing about what is stored, not even whether there is an access with that name.
	 */
	private static TLObject find(String login, String attribute, String presented) {
		TLObject result = null;
		for (TLObject access : accesses()) {
			String expected = Secret.valueOf((Secret) access.tValueByName(attribute));
			boolean sameName = SecretTokens.constantTimeEquals(name(access), login);
			boolean sameSecret = SecretTokens.constantTimeEquals(expected, presented);
			if (sameName & sameSecret) {
				result = access;
			}
		}
		return result;
	}

	private static List<TLObject> accesses() {
		return MetaElementUtil.getAllDirectInstancesOf(type(), TLObject.class);
	}

	/** What the files of the access go to. */
	static TLObject target(TLObject access) {
		return (TLObject) access.tValueByName(TARGET);
	}

	/** Whether the device of the given access, or of the given request for one, signs in with a key. */
	static boolean signsInWithKey(TLObject object) {
		return object.tValueByName(SIGN_IN) instanceof TLClassifier signIn && PUBLIC_KEY_SIGN_IN.equals(signIn.getName());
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
