/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.webdav;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Shows the root of the application as a folder that contains the endpoint of the {@link WebDavServlet}.
 *
 * <p>
 * Windows takes the first name in the address of a network drive for the name of a share and asks for its
 * properties before it asks the user for a password. If the root of the application does not answer as a
 * WebDAV folder, Windows calls the address of the endpoint invalid.
 * </p>
 *
 * <p>
 * Only <code>OPTIONS</code> and <code>PROPFIND</code> for exactly this address are answered, without a
 * sign-in: the answer tells nothing but that there is an endpoint. This is no servlet, since one for the
 * root would take the start page from the application.
 * </p>
 */
public class WebDavParentFilter implements Filter {

	private static final String ALLOW = "OPTIONS, PROPFIND, GET, HEAD, POST";

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (request instanceof HttpServletRequest req && response instanceof HttpServletResponse resp && isRoot(req)
			&& WebDavService.getInstance() != null) {
			switch (req.getMethod()) {
				case "OPTIONS" -> {
					WebDavServlet.answerOptions(resp, false, ALLOW);
					return;
				}
				case "PROPFIND" -> {
					propfind(req, resp);
					return;
				}
				default -> {
					// For the application.
				}
			}
		}
		chain.doFilter(request, response);
	}

	/** Whether the request is for the root itself. The path of the container may name a welcome file instead. */
	private static boolean isRoot(HttpServletRequest req) {
		String uri = req.getRequestURI();
		String root = req.getContextPath();
		return uri.equals(root + "/") || uri.equals(root);
	}

	private static void propfind(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		String depth = req.getHeader("Depth");
		if (WebDavServlet.isInfinite(depth)) {
			WebDavServlet.refuseInfinite(resp);
			return;
		}
		String root = req.getContextPath();
		StringBuilder out = new StringBuilder();
		appendFolder(out, root + "/", root.replace("/", ""));
		if (!"0".equals(depth)) {
			appendFolder(out, root + WebDavService.ENDPOINT + "/", WebDavService.ENDPOINT.substring(1));
		}
		WebDavServlet.answerMultiStatus(resp, out);
	}

	private static void appendFolder(StringBuilder out, String href, String name) {
		WebDavServlet.beginResponse(out, href, name, WebDavServlet.STARTED);
		WebDavServlet.appendFolderType(out);
		WebDavServlet.endResponse(out);
	}

}
