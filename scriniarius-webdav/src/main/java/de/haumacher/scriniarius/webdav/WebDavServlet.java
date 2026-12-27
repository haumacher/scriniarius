package de.haumacher.scriniarius.webdav;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.net.URI;
import java.net.URLDecoder;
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
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import com.top_logic.base.accesscontrol.AuthorizationUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.mime.MimeTypesModule;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.xml.TagUtil;
import com.top_logic.service.openapi.server.authentication.AuthenticationFailure;
import com.top_logic.service.openapi.server.authentication.EndpointAuthentication;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import de.haumacher.scriniarius.webdav.WebDavService.Node;
import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * The WebDAV endpoint <code>/dav</code>: shows the tree of the {@link WebDavService} to a file
 * manager and hands what the file manager changes to that service.
 *
 * <p>
 * It answers what a client needs to look around and to open files - <code>OPTIONS</code>,
 * <code>PROPFIND</code> with the depths 0 and 1, <code>GET</code> and <code>HEAD</code>. Where
 * the application configured changes, it takes <code>PUT</code>, <code>DELETE</code>,
 * <code>MKCOL</code>, <code>MOVE</code> and <code>COPY</code> as well; otherwise it refuses
 * these with <code>403</code> and announces the compliance class 1 only, on which a file manager
 * shows the files as read-only.
 * </p>
 *
 * <p>
 * The file managers of Windows and macOS write only to a server that locks, and Windows sets
 * times on what it wrote. The servlet therefore announces the class 2 and answers
 * <code>LOCK</code>, <code>UNLOCK</code> and <code>PROPPATCH</code> with success, but it neither
 * holds a lock against anybody nor stores a property: an object of the application is not
 * locked by a file manager, and its times are those of its changes.
 * </p>
 *
 * <p>
 * Every request carries a login name and an access token as HTTP basic authentication. The
 * servlet resolves them with the authentications of the {@link WebDavService}, requires the
 * permission {@link WebDavService#READ_PERMISSION}, for a change
 * {@link WebDavService#WRITE_PERMISSION}, and serves the request as that account.
 * </p>
 *
 * <p>
 * A name that is not there is answered with <code>404</code> and not logged. A change refused with
 * <code>403</code> is logged as a warning, since many file managers do not show the reason. So is a
 * refused sign-in, with its reason, which the client is not told, and the login name sent. A request
 * without a credential is not logged: every client starts with one.
 * </p>
 */
public class WebDavServlet extends HttpServlet {

	private static final String ALLOW = "OPTIONS, PROPFIND, GET, HEAD";

	private static final String ALLOW_WRITING = ALLOW + ", PUT, DELETE, MKCOL, MOVE, COPY, PROPPATCH, LOCK, UNLOCK";

	private static final Set<String> WRITING =
		Set.of("PUT", "POST", "DELETE", "MKCOL", "MOVE", "COPY", "PROPPATCH", "LOCK", "UNLOCK", "PATCH");

	private static final String RESERVED_NAME = "The name is reserved for the file manager itself.";

	private static final Pattern LOCK_TOKEN = Pattern.compile("<(opaquelocktoken:[^>]+)>");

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
			case "OPTIONS" -> serve(req, resp, false, service -> options(service, resp));
			case "PROPFIND" -> serve(req, resp, false, service -> propfind(service, req, resp));
			case "GET" -> serve(req, resp, false, service -> get(service, req, resp, true));
			case "HEAD" -> serve(req, resp, false, service -> get(service, req, resp, false));
			case "PUT" -> change(req, resp, service -> put(service, req, resp));
			case "DELETE" -> change(req, resp, service -> delete(service, req, resp));
			case "MKCOL" -> change(req, resp, service -> mkcol(service, req, resp));
			case "MOVE" -> change(req, resp, service -> transfer(service, req, resp, true));
			case "COPY" -> change(req, resp, service -> transfer(service, req, resp, false));
			case "LOCK" -> change(req, resp, service -> lock(service, req, resp));
			case "UNLOCK" -> change(req, resp, service -> resp.setStatus(HttpServletResponse.SC_NO_CONTENT));
			case "PROPPATCH" -> change(req, resp, service -> proppatch(service, req, resp));
			default -> {
				if (WRITING.contains(method)) {
					forbidden(req, resp, "The method is not supported.");
				} else {
					resp.setHeader("Allow", ALLOW);
					resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
				}
			}
		}
	}

	/**
	 * Serves a request that changes something. Where the application configured no change, it is
	 * refused before the credential is asked for.
	 */
	private static void change(HttpServletRequest req, HttpServletResponse resp, Handler handler) throws IOException {
		WebDavService service = WebDavService.getInstance();
		if (service != null && !service.isWritable()) {
			forbidden(req, resp, "The application configures no changes.");
			return;
		}
		serve(req, resp, true, handler);
	}

	// ---------------------------------------------------------------------------------------------
	// The methods
	// ---------------------------------------------------------------------------------------------

	private static void options(WebDavService service, HttpServletResponse resp) {
		resp.setHeader("DAV", service.isWritable() ? "1, 2" : "1");
		resp.setHeader("Allow", service.isWritable() ? ALLOW_WRITING : ALLOW);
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
			notFound(resp);
			return;
		}

		String base = req.getContextPath() + req.getServletPath();
		StringBuilder out = new StringBuilder();
		out.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\">\n");
		String href = href(base, path, node.isFolder());
		boolean writable = service.isWritable();
		appendResponse(out, href, node, path.isEmpty() ? req.getContextPath().replace("/", "") : node.getName(),
			writable);
		if (node.isFolder() && !"0".equals(depth)) {
			for (Node child : service.children(node)) {
				String childHref = href + encode(child.getName()) + (child.isFolder() ? "/" : "");
				appendResponse(out, childHref, child, child.getName(), writable);
			}
		}
		out.append("</D:multistatus>\n");

		resp.setStatus(207);
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write(out.toString());
	}

	private static void appendResponse(StringBuilder out, String href, Node node, String displayName,
			boolean writable) {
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
		if (writable) {
			out.append("    <D:supportedlock><D:lockentry><D:lockscope><D:exclusive/></D:lockscope>"
				+ "<D:locktype><D:write/></D:locktype></D:lockentry></D:supportedlock>\n");
		}
		out.append("   </D:prop>\n   <D:status>HTTP/1.1 200 OK</D:status>\n  </D:propstat>\n </D:response>\n");
	}

	// ---------------------------------------------------------------------------------------------
	// The methods that change something
	// ---------------------------------------------------------------------------------------------

	private static void put(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		if (path.isEmpty()) {
			resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
			return;
		}
		String name = path.get(path.size() - 1);
		byte[] content = body(req, service.getConfig().getMaxFileSize());
		if (content == null) {
			resp.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
			return;
		}
		if (WebDavService.isProbe(name)) {
			// What a file manager stores on its own account is taken and dropped.
			resp.setStatus(HttpServletResponse.SC_CREATED);
			return;
		}
		Node folder = service.resolve(path.subList(0, path.size() - 1));
		if (folder == null || !folder.isFolder()) {
			resp.sendError(HttpServletResponse.SC_CONFLICT);
			return;
		}
		Node node = service.resolve(path);
		if (node != null && node.isFolder()) {
			resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
			return;
		}
		boolean present = node != null && !node.isPlaceholder();
		if (present && "*".equals(req.getHeader("If-None-Match"))) {
			resp.sendError(HttpServletResponse.SC_PRECONDITION_FAILED);
			return;
		}
		if (content.length == 0) {
			// An empty file is what a file manager creates before it sends the content: the
			// application is not told, and a file that is there keeps its content.
			if (node == null) {
				service.createPlaceholder(path);
			}
			resp.setStatus(node == null ? HttpServletResponse.SC_CREATED : HttpServletResponse.SC_NO_CONTENT);
			return;
		}
		BinaryData data = BinaryDataFactory.createBinaryData(content, contentType(req, name), name);
		if (present) {
			service.writeFile(node, data);
			resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
		} else {
			service.createFile(folder, name, data);
			resp.setStatus(HttpServletResponse.SC_CREATED);
		}
	}

	/**
	 * The body of the request, <code>null</code> if it is larger than the given size.
	 */
	private static byte[] body(HttpServletRequest req, long max) throws IOException {
		if (req.getContentLengthLong() > max) {
			return null;
		}
		try (InputStream in = req.getInputStream()) {
			byte[] content = in.readNBytes((int) Math.min(max + 1, Integer.MAX_VALUE - 8));
			return content.length > max ? null : content;
		}
	}

	/**
	 * The type of the content sent: what the file manager says, or what the name of the file
	 * tells if the file manager says nothing specific.
	 */
	private static String contentType(HttpServletRequest req, String name) {
		String type = req.getContentType();
		if (type != null && type.indexOf(';') >= 0) {
			type = type.substring(0, type.indexOf(';'));
		}
		type = type == null ? "" : type.strip().toLowerCase(Locale.ROOT);
		if (type.isEmpty() || type.equals("application/octet-stream") || type.equals("application/x-www-form-urlencoded")) {
			type = MimeTypesModule.getInstance().getMimeType(name);
		}
		return type == null || type.isEmpty() ? "application/octet-stream" : type;
	}

	private static void delete(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		if (!path.isEmpty() && WebDavService.isProbe(path.get(path.size() - 1))) {
			resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
			return;
		}
		Node node = service.resolve(path);
		if (node == null) {
			notFound(resp);
			return;
		}
		if (path.isEmpty()) {
			forbidden(req, resp, "The top folder cannot be deleted.");
			return;
		}
		service.delete(node, service.resolve(path.subList(0, path.size() - 1)));
		resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
	}

	private static void mkcol(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		if (req.getContentLengthLong() > 0) {
			resp.sendError(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE);
			return;
		}
		if (path.isEmpty() || service.resolve(path) != null) {
			resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
			return;
		}
		String name = path.get(path.size() - 1);
		Node folder = service.resolve(path.subList(0, path.size() - 1));
		if (folder == null || !folder.isFolder()) {
			resp.sendError(HttpServletResponse.SC_CONFLICT);
			return;
		}
		if (WebDavService.isProbe(name)) {
			forbidden(req, resp, RESERVED_NAME);
			return;
		}
		service.createFolder(folder, name);
		resp.setStatus(HttpServletResponse.SC_CREATED);
	}

	/**
	 * <code>MOVE</code> and <code>COPY</code>.
	 */
	private static void transfer(WebDavService service, HttpServletRequest req, HttpServletResponse resp,
			boolean move) throws IOException {
		List<String> path = path(req);
		List<String> destination = destination(req);
		if (destination == null || destination.isEmpty()) {
			resp.sendError(HttpServletResponse.SC_BAD_REQUEST);
			return;
		}
		Node node = service.resolve(path);
		if (node == null) {
			notFound(resp);
			return;
		}
		String name = destination.get(destination.size() - 1);
		if (path.isEmpty()) {
			forbidden(req, resp, "The top folder cannot be moved or copied.");
			return;
		}
		if (WebDavService.isProbe(name)) {
			forbidden(req, resp, RESERVED_NAME);
			return;
		}
		if (!move && node.isPlaceholder()) {
			forbidden(req, resp, "A file without content cannot be copied.");
			return;
		}
		Node target = service.resolve(destination.subList(0, destination.size() - 1));
		if (target == null || !target.isFolder()) {
			resp.sendError(HttpServletResponse.SC_CONFLICT);
			return;
		}
		Node present = service.resolve(destination);
		if (present != null && !present.isPlaceholder() && present.getModel() != node.getModel()) {
			// Nothing is replaced by moving something onto it: an object of the application would
			// be lost for a file of the same name.
			resp.sendError(HttpServletResponse.SC_PRECONDITION_FAILED);
			return;
		}
		if (move) {
			service.move(node, service.resolve(path.subList(0, path.size() - 1)), target, name);
		} else {
			service.copy(node, target, name);
		}
		resp.setStatus(HttpServletResponse.SC_CREATED);
	}

	/**
	 * The names in the path of the <code>Destination</code> header below the endpoint,
	 * <code>null</code> if it does not lead here.
	 */
	private static List<String> destination(HttpServletRequest req) {
		String header = req.getHeader("Destination");
		if (header == null) {
			return null;
		}
		String raw;
		try {
			raw = URI.create(header.strip()).getRawPath();
		} catch (IllegalArgumentException ex) {
			return null;
		}
		String base = req.getContextPath() + req.getServletPath();
		if (raw == null || !(raw.equals(base) || raw.startsWith(base + "/"))) {
			return null;
		}
		List<String> result = new ArrayList<>();
		for (String segment : raw.substring(base.length()).split("/")) {
			if (!segment.isEmpty()) {
				String name = URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8);
				if (name.equals(".") || name.equals("..") || name.indexOf('/') >= 0) {
					return null;
				}
				result.add(name);
			}
		}
		return result;
	}

	/**
	 * Answers a lock as granted without holding one, see the class comment. Locking a name that
	 * is not there creates an empty file, as the protocol asks.
	 */
	private static void lock(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		boolean created = false;
		if (!path.isEmpty() && !WebDavService.isProbe(path.get(path.size() - 1)) && service.resolve(path) == null) {
			Node folder = service.resolve(path.subList(0, path.size() - 1));
			if (folder == null || !folder.isFolder()) {
				resp.sendError(HttpServletResponse.SC_CONFLICT);
				return;
			}
			service.createPlaceholder(path);
			created = true;
		}
		// A lock that is renewed names its token.
		String condition = req.getHeader("If");
		Matcher named = condition == null ? null : LOCK_TOKEN.matcher(condition);
		String token = named != null && named.find() ? named.group(1) : "opaquelocktoken:" + UUID.randomUUID();

		resp.setStatus(created ? HttpServletResponse.SC_CREATED : HttpServletResponse.SC_OK);
		resp.setHeader("Lock-Token", "<" + token + ">");
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
			+ "<D:prop xmlns:D=\"DAV:\"><D:lockdiscovery><D:activelock>"
			+ "<D:locktype><D:write/></D:locktype><D:lockscope><D:exclusive/></D:lockscope>"
			+ "<D:depth>0</D:depth><D:timeout>Second-3600</D:timeout>"
			+ "<D:locktoken><D:href>" + xml(token) + "</D:href></D:locktoken>"
			+ "<D:lockroot><D:href>" + xml(href(req.getContextPath() + req.getServletPath(), path, false))
			+ "</D:href></D:lockroot>"
			+ "</D:activelock></D:lockdiscovery></D:prop>\n");
	}

	/**
	 * Answers that the properties were set without storing them, see the class comment.
	 */
	private static void proppatch(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		Node node = service.resolve(path);
		if (node == null) {
			notFound(resp);
			return;
		}
		byte[] body = body(req, 1024 * 1024);
		StringBuilder properties = new StringBuilder();
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			Document document = factory.newDocumentBuilder()
				.parse(new InputSource(new StringReader(new String(body, StandardCharsets.UTF_8))));
			org.w3c.dom.NodeList props = document.getElementsByTagNameNS("DAV:", "prop");
			for (int n = 0; n < props.getLength(); n++) {
				for (org.w3c.dom.Node child = props.item(n).getFirstChild(); child != null; child = child.getNextSibling()) {
					if (child instanceof Element property && property.getLocalName() != null) {
						String namespace = property.getNamespaceURI();
						properties.append("<x:").append(xml(property.getLocalName())).append(" xmlns:x=\"")
							.append(xml(namespace == null ? "" : namespace)).append("\"/>");
					}
				}
			}
		} catch (Exception ex) {
			resp.sendError(HttpServletResponse.SC_BAD_REQUEST);
			return;
		}
		resp.setStatus(207);
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\"><D:response><D:href>"
			+ xml(href(req.getContextPath() + req.getServletPath(), path, node.isFolder()))
			+ "</D:href><D:propstat><D:prop>" + properties
			+ "</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>\n");
	}

	private static void get(WebDavService service, HttpServletRequest req, HttpServletResponse resp, boolean body)
			throws IOException {
		List<String> path = path(req);
		Node node = service.resolve(path);
		if (node == null) {
			notFound(resp);
			return;
		}
		if (node.isFolder()) {
			index(service, req, resp, path, node, body);
			return;
		}

		BinaryData content = node.getContent();
		// A file can come from anybody, but its address is that of the application.
		resp.setHeader("X-Content-Type-Options", "nosniff");
		if (!isPdf(content.getContentType())) {
			resp.setHeader("Content-Security-Policy", "sandbox");
		}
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

	/** Whether the browser shows a PDF, which it may refuse to do in a sandbox. */
	private static boolean isPdf(String contentType) {
		return contentType != null && contentType.split(";", 2)[0].strip().equalsIgnoreCase("application/pdf");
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

	private static void serve(HttpServletRequest req, HttpServletResponse resp, boolean change, Handler handler)
			throws IOException {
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

		EndpointAuthentication.Caller caller;
		try {
			caller = EndpointAuthentication.resolve(service.getAuthenticator(), req, resp, WebDavServlet.class);
		} catch (AuthenticationFailure ex) {
			// The failure sets the challenge; the status is sent without the page of the container.
			StatusCollector collector = new StatusCollector(resp);
			ex.enhanceResponse(collector, req.getRequestURI());
			boolean signIn = AuthorizationUtil.authorizationSent(req);
			if (signIn) {
				Logger.warn(SignInRefusal.message(req, ex), WebDavServlet.class);
			}
			refuse(req, resp, change && !signIn, collector.status() == 0 ? HttpServletResponse.SC_UNAUTHORIZED : collector.status(),
				message(I18NConstants.ERROR_NO_CREDENTIALS));
			return;
		}
		if (caller == null) {
			// A credential without an account would act in system context; never here.
			String reason = message(I18NConstants.ERROR_NO_ACCOUNT);
			if (change) {
				logRefused(req, reason);
			}
			resp.sendError(HttpServletResponse.SC_FORBIDDEN, reason);
			return;
		}
		Set<String> granted = caller.scopes();
		if (granted != null) {
			boolean write = granted.contains(WebDavService.WRITE_PERMISSION);
			if (change ? !write : !write && !granted.contains(WebDavService.READ_PERMISSION)) {
				refuse(req, resp, change, HttpServletResponse.SC_FORBIDDEN,
					message(change ? I18NConstants.ERROR_WRITE_SCOPE_MISSING : I18NConstants.ERROR_SCOPE_MISSING));
				return;
			}
		}

		try {
			TLContextManager.<Void, IOException, RuntimeException> inPersonContext(caller.account(), () -> {
				handler.handle(service);
				return null;
			});
		} catch (Refusal ex) {
			if (!resp.isCommitted()) {
				refuse(req, resp, change, ex.getStatus(), message(ex.getReason()));
			}
		} catch (RuntimeException ex) {
			Logger.error("A WebDAV request failed: " + req.getMethod() + " " + req.getRequestURI(), ex,
				WebDavServlet.class);
			if (!resp.isCommitted()) {
				resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
			}
		}
	}

	/**
	 * Answers that there is nothing under the path, without the error page of the application, which
	 * would log an error: a client asks for a name before it stores a file under it.
	 */
	private static void notFound(HttpServletResponse resp) {
		resp.setStatus(HttpServletResponse.SC_NOT_FOUND);
		resp.setContentLength(0);
	}

	/**
	 * Refuses a change for a reason the client is not told, but the log is.
	 */
	private static void forbidden(HttpServletRequest req, HttpServletResponse resp, String reason) throws IOException {
		logRefused(req, reason);
		resp.sendError(HttpServletResponse.SC_FORBIDDEN);
	}

	/**
	 * Logs that a change was refused, in one line: the URI is still encoded, and a line break in the
	 * reason, which may contain a name the client sent, is replaced.
	 */
	private static void logRefused(HttpServletRequest req, String reason) {
		Logger.warn("Refused the WebDAV request " + req.getMethod() + " " + req.getRequestURI() + ": "
			+ SignInRefusal.oneLine(reason), WebDavServlet.class);
	}

	/**
	 * Refuses with a reason a person can read, without the page of the container. A forbidden change
	 * is logged.
	 */
	private static void refuse(HttpServletRequest req, HttpServletResponse resp, boolean change, int status,
			String reason) throws IOException {
		if (change && status == HttpServletResponse.SC_FORBIDDEN) {
			logRefused(req, reason);
		}
		resp.setStatus(status);
		resp.setContentType("text/plain");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write(reason);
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
