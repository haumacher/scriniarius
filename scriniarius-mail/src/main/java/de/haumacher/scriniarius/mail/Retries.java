/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Remembers the mails of a folder that could not be done for a reason that may pass. Such a mail is
 * tried again, but after the others and less often each time, so that it holds up no other one.
 *
 * @implNote Used by the thread of the check, and cleared by others.
 */
final class Retries {

	private static final long FIRST_PAUSE = TimeUnit.MINUTES.toMillis(5);

	private static final long LONGEST_PAUSE = TimeUnit.HOURS.toMillis(1);

	private record Failure(int count, long next) {
		// Only data.
	}

	private final Map<String, Failure> _failures = new HashMap<>();

	/**
	 * Before a mail is tried: if this ends the whole check, or the application, the next check knows with
	 * which mail that happened.
	 */
	synchronized void begin(String mail) {
		int count = failures(mail) + 1;
		long pause = Math.min(LONGEST_PAUSE, FIRST_PAUSE << Math.min(count - 1, 10));
		_failures.put(mail, new Failure(count, System.currentTimeMillis() + pause));
	}

	/** The mail is done. */
	synchronized void done(String mail) {
		_failures.remove(mail);
	}

	/** How often the mail has failed. */
	synchronized int failures(String mail) {
		Failure failure = _failures.get(mail);
		return failure == null ? 0 : failure.count();
	}

	/** Whether it is too early to try the mail again. */
	synchronized boolean isWaiting(String mail) {
		Failure failure = _failures.get(mail);
		return failure != null && System.currentTimeMillis() < failure.next();
	}

	synchronized void clear() {
		_failures.clear();
	}

}
