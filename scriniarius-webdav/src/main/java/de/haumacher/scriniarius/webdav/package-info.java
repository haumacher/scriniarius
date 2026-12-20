/**
 * A read-only <i>WebDAV</i> endpoint: <code>/dav</code> shows objects of the application as
 * folders and files, so that a file manager on a desktop opens the application like a network
 * drive.
 *
 * <p>
 * {@link de.haumacher.scriniarius.webdav.WebDavService} knows the tree, which the application describes with
 * scripts; {@link de.haumacher.scriniarius.webdav.WebDavServlet} answers the requests of the file manager.
 * </p>
 */
package de.haumacher.scriniarius.webdav;
