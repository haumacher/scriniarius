/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
/**
 * An SFTP server for devices that store files, such as scanners: what a device sends is added to a
 * folder of the file access, see {@link de.haumacher.scriniarius.webdav.WebDavService}, as the account the
 * device signs in for.
 *
 * <p>
 * {@link de.haumacher.scriniarius.sftp.SftpInboxService} runs the server and stores the files,
 * {@link de.haumacher.scriniarius.sftp.SftpInboxSubsystem} speaks SFTP with a device,
 * {@link de.haumacher.scriniarius.sftp.SftpAccesses} knows what a device signs in with, and
 * {@link de.haumacher.scriniarius.sftp.SftpFunctions} is the interface to the user interface.
 * </p>
 */
package de.haumacher.scriniarius.sftp;
