/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.top_logic.base.security.util.Secret;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.dob.DataObject;
import com.top_logic.element.accesstoken.SecretTokens;
import com.top_logic.knowledge.objects.LifecycleAttributes;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

/**
 * The devices on which users stay signed in: the objects of the type <code>remember:Device</code>.
 *
 * <p>
 * A device proves itself with a <i>key</i>: the login name of its user, by which the device is found
 * without looking at those of others, and a random secret, of which only the hash is stored.
 * </p>
 *
 * <p>
 * No access rights are checked here, that is up to the caller.
 * </p>
 */
final class RememberedDevices {

	private static final String TYPE = "remember:Device";

	/** The devices of an account, an attribute of <code>tl.accounts:Person</code>. */
	private static final String DEVICES = "rememberedDevices";

	private static final String NAME = "name";

	private static final String SECRET_HASH = "secretHash";

	private static final String CREATED_AT = "createdAt";

	private static final String LAST_USED = "lastUsed";

	/** The time of the last use is written at most this often. */
	private static final long LAST_USED_GRANULARITY = 60_000;

	/** What every secret starts with, see {@link SecretTokens}. */
	private static final String PREFIX = "device_";

	/** Between the encoded login name and the secret in a key; it occurs in neither. */
	private static final char SEPARATOR = '.';

	/** The table in which the engine keeps the passwords, with one row for each account that has one. */
	private static final String PASSWORD_TABLE = "Password";

	private static final String PASSWORD_ACCOUNT = "account";

	private RememberedDevices() {
		// No instances.
	}

	/** A device and the user it signs in. */
	record Match(Person account, TLObject device) {
		// Pure value.
	}

	/** The number of days after which an unused device is forgotten. */
	static int unusedDays() {
		return ApplicationConfig.getInstance().getConfig(RememberConfig.class).getUnusedDays();
	}

	/**
	 * Remembers a device, and deletes those of the account that are no longer valid.
	 *
	 * @param name
	 *        What the user recognizes the device by.
	 * @return The key of the device, which is not stored.
	 */
	static String remember(Person account, String name) {
		HistoryUtils.updateSessionRevision();
		String secret = SecretTokens.newToken(PREFIX);
		Date now = new Date();
		try (Transaction tx = kb().beginTransaction(I18NConstants.TX_REMEMBER_DEVICE__NAME.fill(name))) {
			for (TLObject device : devices(account)) {
				if (!isValid(account, device, now)) {
					device.tDelete();
				}
			}
			TLObject device = ModelService.getInstance().getFactory().createObject(type());
			device.tUpdateByName(NAME, name);
			device.tUpdateByName(SECRET_HASH, new Secret(SecretTokens.hash(secret)));
			device.tUpdateByName(CREATED_AT, now);
			device.tUpdateByName(LAST_USED, now);
			account.tAddByName(DEVICES, device);
			tx.commit();
		}
		return Base64.getUrlEncoder().withoutPadding().encodeToString(account.getName().getBytes(StandardCharsets.UTF_8))
			+ SEPARATOR + secret;
	}

	/**
	 * The device with the given key, whether it is still valid or not.
	 *
	 * @param key
	 *        What a browser sent.
	 * @return <code>null</code> if there is none.
	 */
	static Match find(String key) {
		int separator = key.indexOf(SEPARATOR);
		if (separator < 0) {
			return null;
		}
		String secret = key.substring(separator + 1);
		if (!SecretTokens.hasFormat(PREFIX, secret)) {
			return null;
		}
		String name;
		try {
			name = new String(Base64.getUrlDecoder().decode(key.substring(0, separator)), StandardCharsets.UTF_8);
		} catch (IllegalArgumentException ex) {
			// Not made here.
			return null;
		}
		HistoryUtils.updateSessionRevision();
		Person account = Person.byName(name);
		if (account == null) {
			return null;
		}
		String presented = SecretTokens.hash(secret);
		for (TLObject device : devices(account)) {
			if (SecretTokens.constantTimeEquals(Secret.valueOf((Secret) device.tValueByName(SECRET_HASH)), presented)) {
				return new Match(account, device);
			}
		}
		return null;
	}

	/** Whether the given device signs in its user now. */
	static boolean isValid(TLObject device) {
		return device.tContainer() instanceof Person account && isValid(account, device, new Date());
	}

	/**
	 * Whether the given device of the given account signs in at the given time: it was used not too
	 * long ago, and the password has neither been changed nor declared expired since the device was
	 * remembered.
	 */
	static boolean isValid(Person account, TLObject device, Date now) {
		Date lastUsed = (Date) device.tValueByName(LAST_USED);
		if (now.getTime() - lastUsed.getTime() >= TimeUnit.DAYS.toMillis(unusedDays())) {
			return false;
		}
		DataObject password = kb().getObjectByAttribute(PASSWORD_TABLE, PASSWORD_ACCOUNT, account.tHandle());
		if (password == null) {
			// The password is kept elsewhere, or there is none.
			return true;
		}
		long changed = ((Number) password.getAttributeValue(LifecycleAttributes.MODIFIED)).longValue();
		return changed <= ((Date) device.tValueByName(CREATED_AT)).getTime();
	}

	/** Records that the given device has signed in its user. */
	static void touch(TLObject device) {
		Date now = new Date();
		if (now.getTime() - ((Date) device.tValueByName(LAST_USED)).getTime() < LAST_USED_GRANULARITY) {
			return;
		}
		try (Transaction tx = kb().beginTransaction(I18NConstants.TX_USE_DEVICE__NAME.fill(name(device)))) {
			device.tUpdateByName(LAST_USED, now);
			tx.commit();
		}
	}

	/** Deletes the device with the given key, if there is one. */
	static void forget(String key) {
		Match match = find(key);
		if (match == null) {
			return;
		}
		TLObject device = match.device();
		try (Transaction tx = kb().beginTransaction(I18NConstants.TX_FORGET_DEVICE__NAME.fill(name(device)))) {
			device.tDelete();
			tx.commit();
		}
	}

	private static String name(TLObject device) {
		return (String) device.tValueByName(NAME);
	}

	@SuppressWarnings("unchecked")
	private static List<TLObject> devices(Person account) {
		return List.copyOf((Collection<TLObject>) account.tValueByName(DEVICES));
	}

	private static TLClass type() {
		return (TLClass) TLModelUtil.findType(TYPE);
	}

	private static KnowledgeBase kb() {
		return PersistencyLayer.getKnowledgeBase();
	}
}
