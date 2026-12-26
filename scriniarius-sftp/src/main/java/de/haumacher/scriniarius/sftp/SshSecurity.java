/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.security.Provider;
import java.util.concurrent.ExecutorService;

import org.apache.sshd.common.session.helpers.AbstractSession;
import org.apache.sshd.common.session.helpers.KeyExchangeMessageHandler;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.apache.sshd.common.util.security.bouncycastle.BouncyCastleSecurityProviderRegistrar;
import org.apache.sshd.common.util.threads.ThreadUtils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;

/**
 * Keeps what the SSH library does for the whole Java process within the application. Other
 * applications run in the same process, and this one is stopped and replaced without ending it.
 */
final class SshSecurity {

	/**
	 * Hands the provider of the algorithms to the library, which would otherwise register one for
	 * the whole process or use the one another application has registered.
	 */
	private static final class OwnProvider extends BouncyCastleSecurityProviderRegistrar {

		private final Provider _provider = new BouncyCastleProvider();

		OwnProvider() {
			super();
		}

		@Override
		public boolean isNamedProviderUsed() {
			return false;
		}

		@Override
		public Provider getSecurityProvider() {
			return _provider;
		}
	}

	/** Only here to reach the threads of its base class. */
	private static final class Flusher extends KeyExchangeMessageHandler {

		private Flusher(AbstractSession session, Logger log) {
			super(session, log);
		}

		/** The library keeps these threads for a minute after their last use. */
		static void endThreads() {
			ExecutorService threads = flushRunner;
			// The next start needs new ones. A pool without a task has no thread.
			flushRunner = ThreadUtils.newCachedThreadPool("kex-flusher");
			threads.shutdown();
		}
	}

	private SshSecurity() {
		// No instances.
	}

	/** To be called before anything else of the library is used. */
	static synchronized void setUp() {
		if (SecurityUtils.getRegisteredProvider(SecurityUtils.BOUNCY_CASTLE) == null) {
			OwnProvider provider = new OwnProvider();
			SecurityUtils.registerSecurityProvider(provider);
			SecurityUtils.setDefaultProviderChoice(provider);
		}
	}

	/** Ends the threads the library shares between all servers. */
	static void endThreads() {
		Flusher.endThreads();
	}

}
