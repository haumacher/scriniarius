/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

/**
 * How to reach a mailbox: everything a password is given to.
 *
 * @param host
 *        The name of the server for IMAP.
 * @param port
 *        The number of its port.
 * @param encryption
 *        How the connection is protected.
 * @param login
 *        The name to sign in with.
 */
record MailServer(String host, int port, Encryption encryption, String login) {

	/**
	 * How the connection to a server is protected; the names are those of the classifiers of the type
	 * <code>mailbox:Encryption</code>.
	 */
	enum Encryption {

		/** Encrypted from the start. */
		TLS,

		/** Encrypted before the sign-in, or not used at all. */
		StartTLS,

		/** Readable for everybody on the way. */
		None;
	}

}
