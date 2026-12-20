/**
 * The scan inbox: the endpoint <code>/scan</code> through which a scan client such as the app
 * <code>ScanMe</code> hands scanned pages to the application and fetches the scans the application asks for.
 *
 * <p>
 * The protocol is described in <code>PROTOCOL.md</code> of the module. {@link
 * de.haumacher.scriniarius.scan.inbox.ScanInboxServlet} speaks it, {@link
 * de.haumacher.scriniarius.scan.inbox.ScanInboxService} keeps the devices, the scans on their way and the
 * jobs, and hands a complete scan to the scripts the application configured.
 * </p>
 */
package de.haumacher.scriniarius.scan.inbox;
