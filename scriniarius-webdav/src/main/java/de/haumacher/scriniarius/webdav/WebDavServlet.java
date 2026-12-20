package de.haumacher.scriniarius.webdav;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import com.top_logic.base.accesscontrol.Login;
import com.top_logic.base.accesscontrol.Login.AccountLockedException;
import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.xml.TagUtil;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.service.openapi.server.authentication.AuthenticationFailure;
import com.top_logic.service.openapi.server.authentication.GrantedScopes;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import de.haumacher.scriniarius.webdav.WebDavService.Node;

/**
 * The read-only WebDAV endpoint <code>/dav</code>: shows the tree of the {@link WebDavService}
 * to a file manager.
 *
 * <p>
 * It answers what a client needs to look around and to open files - <code>OPTIONS</code>,
 * <code>PROPFIND</code> with the depths 0 and 1, <code>GET</code> and <code>HEAD</code> - and
 * refuses everything that would change something with <code>403</code>. It announces the
 * compliance class 1 only, without locking, on which a file manager shows the files as
 * read-only.
 * </p>
 *
 * <p>
 * Every request carries a login name and an access token as HTTP basic authentication. The
 * servlet resolves them with the authentications of the {@link WebDavService}, requires the
 * permission {@link WebDavService#READ_PERMISSION} and serves the request as that account.
 * </p>
 */
public class WebDavServlet extends HttpServlet {

	private static final String ALLOW = "OPTIONS, PROPFIND, GET, HEAD";

	private static final Set<String> WRITING =
		Set.of("PUT", "POST", "DELETE", "MKCOL", "MOVE", "COPY", "PROPPATCH", "LOCK", "UNLOCK", "PATCH");

	private static final DateTimeFormatter HTTP_DATE =
		DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC).withLocale(Locale.ENGLISH);

	/** When this class was loaded: the time of a folder that is no object. */
	private static final Instant STARTED = Instant.now();

	/**
	 * A request the servlet serves as an account.
	 */
	private interface Handler {
		void handle(WebDavService service) throws IOException;
	}

	@Override
	protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		String method = req.getMethod();
		switch (method) {
			case "OPTIONS" -> serve(req, resp, service -> options(resp));
			case "PROPFIND" -> serve(req, resp, service -> propfind(service, req, resp));
			case "GET" -> serve(req, resp, service -> get(service, req, resp, true));
			case "HEAD" -> serve(req, resp, service -> get(service, req, resp, false));
			default -> {
				if (WRITING.contains(method)) {
					// Refused before the credential is asked for: nothing is ever written here.
					resp.sendError(HttpServletResponse.SC_FORBIDDEN);
				} else {
					resp.setHeader("Allow", ALLOW);
					resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
				}
			}
		}
	}

	// ---------------------------------------------------------------------------------------------
	// The methods
	// ---------------------------------------------------------------------------------------------

	private static void options(HttpServletResponse resp) {
		resp.setHeader("DAV", "1");
		resp.setHeader("Allow", ALLOW);
		// What the Windows client looks for before it treats the server as WebDAV.
		resp.setHeader("MS-Author-Via", "DAV");
		resp.setStatus(HttpServletResponse.SC_OK);
		resp.setContentLength(0);
	}

	private static void propfind(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		String depth = req.getHeader("Depth");
		if (depth == null || "infinity".equalsIgnoreCase(depth)) {
			// The whole tree in one answer is not given out.
			resp.setStatus(HttpServletResponse.SC_FORBIDDEN);
			resp.setContentType("application/xml");
			resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
			resp.getWriter().write("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
				+ "<D:error xmlns:D=\"DAV:\"><D:propfind-finite-depth/></D:error>");
			return;
		}
		// The body, which names the properties asked for, is not read: all properties are sent.
		List<String> path = path(req);
		Node node = service.resolve(path);
		if (node == null) {
			resp.sendError(HttpServletResponse.SC_NOT_FOUND);
			return;
		}

		String base = req.getContextPath() + req.getServletPath();
		StringBuilder out = new StringBuilder();
		out.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\">\n");
		String href = href(base, path, node.isFolder());
		appendResponse(out, href, node, path.isEmpty() ? req.getContextPath().replace("/", "") : node.getName());
		if (node.isFolder() && !"0".equals(depth)) {
			for (Node child : service.children(node)) {
				String childHref = href + encode(child.getName()) + (child.isFolder() ? "/" : "");
				appendResponse(out, childHref, child, child.getName());
			}
		}
		out.append("</D:multistatus>\n");

		resp.setStatus(207);
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write(out.toString());
	}

	private static void appendResponse(StringBuilder out, String href, Node node, String displayName) {
		Date modified = node.getModified();
		Instant time = modified == null ? STARTED : modified.toInstant();
		out.append(" <D:response>\n  <D:href>").append(xml(href)).append("</D:href>\n  <D:propstat>\n   <D:prop>\n");
		out.append("    <D:displayname>").append(xml(displayName)).append("</D:displayname>\n");
		out.append("    <D:getlastmodified>").append(HTTP_DATE.format(time)).append("</D:getlastmodified>\n");
		out.append("    <D:creationdate>").append(DateTimeFormatter.ISO_INSTANT.format(time)).append("</D:creationdate>\n");
		if (node.isFolder()) {
			out.append("    <D:resourcetype><D:collection/></D:resourcetype>\n");
		} else {
			BinaryData content = node.getContent();
			out.append("    <D:resourcetype/>\n");
			out.append("    <D:getcontentlength>").append(content.getSize()).append("</D:getcontentlength>\n");
			out.append("    <D:getcontenttype>").append(xml(content.getContentType())).append("</D:getcontenttype>\n");
			String etag = etag(node);
			if (etag != null) {
				out.append("    <D:getetag>").append(xml(etag)).append("</D:getetag>\n");
			}
		}
		out.append("   </D:prop>\n   <D:status>HTTP/1.1 200 OK</D:status>\n  </D:propstat>\n </D:response>\n");
	}

	private static void get(WebDavService service, HttpServletRequest req, HttpServletResponse resp, boolean body)
			throws IOException {
		List<String> path = path(req);
		Node node = service.resolve(path);
		if (node == null) {
			resp.sendError(HttpServletResponse.SC_NOT_FOUND);
			return;
		}
		if (node.isFolder()) {
			index(service, req, resp, path, node, body);
			return;
		}

		BinaryData content = node.getContent();
		String etag = etag(node);
		Date modified = node.getModified();
		if (etag != null) {
			resp.setHeader("ETag", etag);
			if (etag.equals(req.getHeader("If-None-Match"))) {
				resp.setStatus(HttpServletResponse.SC_NOT_MODIFIED);
				return;
			}
		}
		if (modified != null) {
			resp.setDateHeader("Last-Modified", modified.getTime());
		}
		resp.setHeader("Accept-Ranges", "bytes");
		resp.setContentType(content.getContentType());

		long size = content.getSize();
		long from = 0;
		long to = size - 1;
		long[] range = range(req.getHeader("Range"), size);
		if (range != null) {
			if (range.length == 0) {
				resp.setHeader("Content-Range", "bytes */" + size);
				resp.sendError(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
				return;
			}
			from = range[0];
			to = range[1];
			resp.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
			resp.setHeader("Content-Range", "bytes " + from + "-" + to + "/" + size);
		}
		resp.setContentLengthLong(to - from + 1);
		if (!body) {
			return;
		}
		try (InputStream in = content.getStream()) {
			in.skipNBytes(from);
			OutputStream out = resp.getOutputStream();
			byte[] buffer = new byte[64 * 1024];
			long left = to - from + 1;
			while (left > 0) {
				int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
				if (read < 0) {
					break;
				}
				out.write(buffer, 0, read);
				left -= read;
			}
		}
	}

	/**
	 * The one range of bytes asked for: its first and last byte, an empty array for a range that
	 * cannot be served, <code>null</code> for no range or one this servlet answers with the
	 * whole file.
	 */
	static long[] range(String header, long size) {
		if (header == null || !header.startsWith("bytes=") || header.indexOf(',') >= 0) {
			return null;
		}
		String spec = header.substring("bytes=".length()).strip();
		int dash = spec.indexOf('-');
		if (dash < 0) {
			return null;
		}
		try {
			String first = spec.substring(0, dash).strip();
			String last = spec.substring(dash + 1).strip();
			long from;
			long to;
			if (first.isEmpty()) {
				// The last bytes of the file.
				long count = Long.parseLong(last);
				from = Math.max(0, size - count);
				to = size - 1;
			} else {
				from = Long.parseLong(first);
				to = last.isEmpty() ? size - 1 : Math.min(Long.parseLong(last), size - 1);
			}
			return from > to || from >= size ? new long[0] : new long[] { from, to };
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	/**
	 * What a browser shows of a folder: its content as a list of links.
	 */
	private static void index(WebDavService service, HttpServletRequest req, HttpServletResponse resp,
			List<String> path, Node folder, boolean body) throws IOException {
		String uri = req.getRequestURI();
		if (!uri.endsWith("/")) {
			// Relative links need the folder to end with a slash.
			resp.sendRedirect(href(req.getContextPath() + req.getServletPath(), path, true));
			return;
		}
		resp.setContentType("text/html");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		if (!body) {
			return;
		}
		PrintWriter out = resp.getWriter();
		String title = path.isEmpty() ? "/" : folder.getName();
		out.write("<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"><title>" + xml(title) + "</title></head><body>\n");
		out.write("<h1>" + xml(title) + "</h1>\n<ul>\n");
		if (!path.isEmpty()) {
			out.write("<li><a href=\"../\">..</a></li>\n");
		}
		for (Node child : service.children(folder)) {
			String name = child.getName() + (child.isFolder() ? "/" : "");
			out.write("<li><a href=\"" + xml(encode(child.getName()) + (child.isFolder() ? "/" : "")) + "\">" + xml(name)
				+ "</a></li>\n");
		}
		out.write("</ul>\n</body></html>\n");
	}

	private static String etag(Node node) {
		String version = node.getVersion();
		return version == null ? null : '"' + version + '"';
	}

	// ---------------------------------------------------------------------------------------------
	// Paths
	// ---------------------------------------------------------------------------------------------

	/**
	 * The names in the path below the endpoint.
	 */
	private static List<String> path(HttpServletRequest req) {
		String pathInfo = req.getPathInfo();
		List<String> result = new ArrayList<>();
		if (pathInfo != null) {
			for (String segment : pathInfo.split("/")) {
				if (!segment.isEmpty()) {
					result.add(segment);
				}
			}
		}
		return result;
	}

	private static String href(String base, List<String> path, boolean folder) {
		StringBuilder result = new StringBuilder(base);
		for (String name : path) {
			result.append('/').append(encode(name));
		}
		if (folder) {
			result.append('/');
		}
		return result.toString();
	}

	private static String encode(String name) {
		return URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static String xml(String text) {
		return TagUtil.encodeXML(text);
	}

	// ---------------------------------------------------------------------------------------------
	// Serving a request as an account
	// ---------------------------------------------------------------------------------------------

	private static void serve(HttpServletRequest req, HttpServletResponse resp, Handler handler) throws IOException {
		WebDavService service = WebDavService.getInstance();
		if (service == null) {
			resp.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, message(I18NConstants.ERROR_OFF));
			return;
		}
		if (ThreadContextManager.getInteraction() != null) {
			// The request would run in a session that belongs to somebody else.
			Logger.error("An interaction is already bound to the thread of a WebDAV request.", WebDavServlet.class);
			resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
			return;
		}

		Person account;
		try {
			GrantedScopes.clear(req);
			account = ThreadContext.<Person, AuthenticationFailure, RuntimeException> inSystemContext(
				WebDavServlet.class, () -> {
					Person resolved = service.getAuthenticator().authenticate(req, resp);
					if (resolved != null) {
						try {
							Login.checkNotLocked(resolved);
						} catch (AccountLockedException ex) {
							throw new AuthenticationFailure(ex.getReason(), ex);
						}
					}
					return resolved;
				});
		} catch (AuthenticationFailure ex) {
			// The failure sets the challenge; the status is sent without the page of the container.
			StatusCollector collector = new StatusCollector(resp);
			ex.enhanceResponse(collector, req.getRequestURI());
			resp.setStatus(collector.status() == 0 ? HttpServletResponse.SC_UNAUTHORIZED : collector.status());
			resp.setContentType("text/plain");
			resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
			resp.getWriter().write(message(I18NConstants.ERROR_NO_CREDENTIALS));
			return;
		}
		if (account == null) {
			// A credential without an account would act in system context; never here.
			resp.sendError(HttpServletResponse.SC_FORBIDDEN, message(I18NConstants.ERROR_NO_ACCOUNT));
			return;
		}
		Set<String> scopes = GrantedScopes.reported(req);
		if (scopes != null
			&& !AccessTokenPermissions.getInstance().withImplied(scopes).contains(WebDavService.READ_PERMISSION)) {
			resp.sendError(HttpServletResponse.SC_FORBIDDEN, message(I18NConstants.ERROR_SCOPE_MISSING));
			return;
		}

		try {
			TLContextManager.<Void, IOException, RuntimeException> inPersonContext(account, () -> {
				handler.handle(service);
				return null;
			});
		} catch (RuntimeException ex) {
			Logger.error("A WebDAV request failed: " + req.getMethod() + " " + req.getRequestURI(), ex,
				WebDavServlet.class);
			if (!resp.isCommitted()) {
				resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
			}
		}
	}

	/**
	 * Takes the status and the headers of a refusal, but not its body.
	 */
	private static final class StatusCollector extends HttpServletResponseWrapper {

		private int _status;

		StatusCollector(HttpServletResponse response) {
			super(response);
		}

		int status() {
			return _status;
		}

		@Override
		public void sendError(int sc, String msg) {
			_status = sc;
		}

		@Override
		public void sendError(int sc) {
			_status = sc;
		}

		@Override
		public void setStatus(int sc) {
			_status = sc;
		}
	}

	private static String message(ResKey key) {
		return Resources.getSystemInstance().getString(key);
	}

}
