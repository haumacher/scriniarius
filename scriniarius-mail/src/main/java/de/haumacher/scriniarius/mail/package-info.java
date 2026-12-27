/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
/**
 * Collects the attachments of mails: what is in a folder of a mailbox is added to a folder of the file
 * access, see {@link de.haumacher.scriniarius.webdav.WebDavService}, and the mail is moved to a subfolder.
 *
 * <p>
 * {@link de.haumacher.scriniarius.mail.MailboxService} decides when a mailbox is checked and stores
 * the attachments, {@link de.haumacher.scriniarius.mail.MailboxCheck} does the work of one check,
 * {@link de.haumacher.scriniarius.mail.ImapConnection} speaks with the mail server,
 * {@link de.haumacher.scriniarius.mail.MailAttachments} finds the attachments of a mail,
 * {@link de.haumacher.scriniarius.mail.Mailboxes} and
 * {@link de.haumacher.scriniarius.mail.MailboxPasswords} keep what an administrator has set up.
 * </p>
 */
package de.haumacher.scriniarius.mail;
