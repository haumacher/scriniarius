package de.haumacher.scriniarius.webdav;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * The locks file managers hold, in memory only.
 *
 * <p>
 * A lock belongs to what {@link WebDavService.Target#lockKey()} names: an object, wherever it is
 * found and under whatever name, or a name in a folder as long as there is no object of it.
 * </p>
 */
final class Locks {

	/** How long a lock lasts unless it is renewed, in milliseconds. */
	static final long DURATION = 10 * 60 * 1000L;

	/** How many locks an account can hold at a time. */
	static final int MAX_LOCKS = 1000;

	/**
	 * A lock.
	 *
	 * @param token
	 *        What proves that a request comes from the holder.
	 * @param account
	 *        The account of the holder: the token is of no use to another one.
	 * @param until
	 *        When it ends.
	 */
	record Lock(String token, String account, long until) {
		// Pure data.
	}

	private final LongSupplier _now;

	private final Map<String, Lock> _locks = new HashMap<>();

	Locks(LongSupplier now) {
		_now = now;
	}

	/** The lock with the given key, <code>null</code> if there is none. */
	synchronized Lock get(String key) {
		Lock lock = _locks.get(key);
		if (lock != null && lock.until() <= _now.getAsLong()) {
			_locks.remove(key);
			return null;
		}
		return lock;
	}

	/** Creates a lock, in place of one that is there. */
	synchronized Lock grant(String key, String account) {
		expire();
		_locks.remove(key);
		if (_locks.values().stream().filter(lock -> lock.account().equals(account)).count() >= MAX_LOCKS) {
			throw new Refusal(WebDavServlet.SC_INSUFFICIENT_STORAGE, I18NConstants.ERROR_TOO_MANY);
		}
		return put(key, "opaquelocktoken:" + UUID.randomUUID(), account);
	}

	/** Lets the given lock last as long as a new one. */
	synchronized Lock renew(String key, Lock lock) {
		return put(key, lock.token(), lock.account());
	}

	private Lock put(String key, String token, String account) {
		Lock result = new Lock(token, account, _now.getAsLong() + DURATION);
		_locks.put(key, result);
		return result;
	}

	/** Hands a lock over to another key, unless that has one. */
	synchronized void transfer(String from, String to) {
		if (!from.equals(to)) {
			Lock lock = get(from);
			_locks.remove(from);
			if (lock != null && get(to) == null) {
				_locks.put(to, lock);
			}
		}
	}

	synchronized void release(String key) {
		_locks.remove(key);
	}

	/** Ends the lock with the given token, if the account holds it. */
	synchronized boolean release(String token, String account) {
		return _locks.values().removeIf(lock -> lock.token().equals(token) && lock.account().equals(account));
	}

	synchronized void expire() {
		long now = _now.getAsLong();
		_locks.values().removeIf(lock -> lock.until() <= now);
	}

}
