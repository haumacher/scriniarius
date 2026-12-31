package de.haumacher.scriniarius.webdav;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.base.accesscontrol.AuthorizationUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.xml.TagUtil;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.merge.MergeConflictException;
import com.top_logic.model.TLObject;
import com.top_logic.service.openapi.server.authentication.AuthenticationFailure;
import com.top_logic.service.openapi.server.authentication.EndpointAuthentication;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.webdav.Conditions.State;
import de.haumacher.scriniarius.webdav.Locks.Lock;
import de.haumacher.scriniarius.webdav.TemporaryFiles.Content;
import de.haumacher.scriniarius.webdav.TemporaryFiles.Entry;
import de.haumacher.scriniarius.webdav.WebDavService.Node;
import de.haumacher.scriniarius.webdav.WebDavService.Refusal;
import de.haumacher.scriniarius.webdav.WebDavService.Target;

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
 * Several devices can work on the same file. A change with a condition (<code>If-Match</code>,
 * <code>If-None-Match</code>, <code>If</code>) is made only if the condition holds, which no other
 * request can change in between, and <code>LOCK</code> holds a file against everybody who does not send
 * the token of the lock, other devices of the same account included. A lock belongs to the object, not
 * to its path, and ends after ten minutes unless it is renewed. It is one of the file access only: in
 * the application, the object can still be changed. Folders cannot be locked.
 * </p>
 *
 * <p>
 * Files that programs store and rename while they save are held without telling the application, see
 * the {@link WebDavService}. Files of the desktop are taken and dropped, also their locks.
 * <code>PROPPATCH</code> is answered with success, since Windows sets times on what it wrote, but no
 * property is stored: the times of an object are those of its changes.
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

	private static final int SC_MULTI_STATUS = 207;

	private static final int SC_LOCKED = 423;

	static final int SC_INSUFFICIENT_STORAGE = 507;

	/** How large the body of a request that is no file may be. */
	private static final int MAX_XML_SIZE = 1024 * 1024;

	/** How often a change is tried again that was overtaken by one within the application. */
	private static final int MAX_CONFLICTS = 5;

	/** After what time a client may try again what is not served in the maintenance window. */
	private static final int RETRY_SECONDS = 120;

	/** The day has two digits, which {@link DateTimeFormatter#RFC_1123_DATE_TIME} does not write. */
	private static final DateTimeFormatter HTTP_DATE =
		DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.ENGLISH).withZone(ZoneOffset.UTC);

	/** When this class was loaded: the time of a folder that is no object. */
	static final Instant STARTED = Instant.now();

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
			case "UNLOCK" -> change(req, resp, service -> unlock(service, req, resp));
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
		answerOptions(resp, service.isWritable(), service.isWritable() ? ALLOW_WRITING : ALLOW);
	}

	static void answerOptions(HttpServletResponse resp, boolean writable, String allow) {
		resp.setHeader("DAV", writable ? "1, 2" : "1");
		resp.setHeader("Allow", allow);
		// What the Windows client looks for before it treats the server as WebDAV.
		resp.setHeader("MS-Author-Via", "DAV");
		resp.setStatus(HttpServletResponse.SC_OK);
		resp.setContentLength(0);
	}

	private static void propfind(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		String depth = req.getHeader("Depth");
		if (isInfinite(depth)) {
			refuseInfinite(resp);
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
		String href = href(base, path, node.isFolder());
		appendResponse(service, out, href, node, path.isEmpty() ? req.getContextPath().replace("/", "") : node.getName());
		if (node.isFolder() && !"0".equals(depth)) {
			for (Node child : service.children(node)) {
				String childHref = href + encode(child.getName()) + (child.isFolder() ? "/" : "");
				appendResponse(service, out, childHref, child, child.getName());
			}
		}
		answerMultiStatus(resp, out);
	}

	/** Whether a <code>PROPFIND</code> with this depth asks for the whole tree. */
	static boolean isInfinite(String depth) {
		return depth == null || "infinity".equalsIgnoreCase(depth);
	}

	/** The whole tree in one answer is not given out. */
	static void refuseInfinite(HttpServletResponse resp) throws IOException {
		resp.setStatus(HttpServletResponse.SC_FORBIDDEN);
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
			+ "<D:error xmlns:D=\"DAV:\"><D:propfind-finite-depth/></D:error>");
	}

	/** Answers a <code>PROPFIND</code> with the given responses. */
	static void answerMultiStatus(HttpServletResponse resp, StringBuilder responses) throws IOException {
		resp.setStatus(SC_MULTI_STATUS);
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\">\n"
			+ responses + "</D:multistatus>\n");
	}

	private static void appendResponse(WebDavService service, StringBuilder out, String href, Node node,
			String displayName) {
		Date modified = node.getModified();
		beginResponse(out, href, displayName, modified == null ? STARTED : modified.toInstant());
		if (node.isFolder()) {
			appendFolderType(out);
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
		if (service.isWritable() && !node.isFolder()) {
			Lock lock = service.locks().get(node.getKey());
			out.append("    <D:lockdiscovery>").append(lock == null ? "" : activeLock(service, lock, href)).append("</D:lockdiscovery>\n");
			out.append("    <D:supportedlock><D:lockentry><D:lockscope><D:exclusive/></D:lockscope>"
				+ "<D:locktype><D:write/></D:locktype></D:lockentry></D:supportedlock>\n");
		}
		endResponse(out);
	}

	/** Begins the properties of a file or folder with those both have. */
	static void beginResponse(StringBuilder out, String href, String displayName, Instant time) {
		out.append(" <D:response>\n  <D:href>").append(xml(href)).append("</D:href>\n  <D:propstat>\n   <D:prop>\n");
		out.append("    <D:displayname>").append(xml(displayName)).append("</D:displayname>\n");
		out.append("    <D:getlastmodified>").append(HTTP_DATE.format(time)).append("</D:getlastmodified>\n");
		// Windows refuses a drive whose folder has a time with fractions of a second.
		out.append("    <D:creationdate>").append(DateTimeFormatter.ISO_INSTANT.format(time.truncatedTo(ChronoUnit.SECONDS))).append("</D:creationdate>\n");
	}

	static void appendFolderType(StringBuilder out) {
		out.append("    <D:resourcetype><D:collection/></D:resourcetype>\n");
	}

	static void endResponse(StringBuilder out) {
		out.append("   </D:prop>\n   <D:status>HTTP/1.1 200 OK</D:status>\n  </D:propstat>\n </D:response>\n");
	}

	// ---------------------------------------------------------------------------------------------
	// The methods that change something
	// ---------------------------------------------------------------------------------------------

	/** What a request does with what it names, while no other request changes that. */
	private interface Change {
		void apply(Target source, Target destination) throws IOException;
	}

	/**
	 * Applies a change to the newest state while the changes of all others to the same things wait.
	 *
	 * @param destination
	 *        The same as the path if the request names only one place.
	 */
	private static void exclusively(WebDavService service, List<String> path, List<String> destination, Change change)
			throws IOException {
		int conflicts = 0;
		while (true) {
			HistoryUtils.updateSessionRevision();
			List<String> keys = List.of(service.target(path).lockKey(), service.target(destination).lockKey());
			try (WebDavService.Hold hold = service.hold(keys)) {
				HistoryUtils.updateSessionRevision();
				Target source = service.target(path);
				Target target = path.equals(destination) ? source : service.target(destination);
				if (keys.equals(List.of(source.lockKey(), target.lockKey()))) {
					change.apply(source, target);
					return;
				}
				// Something else is there by now.
			} catch (RuntimeException ex) {
				if (!isConflict(ex) || ++conflicts > MAX_CONFLICTS) {
					throw ex;
				}
			}
		}
	}

	/** Whether the object was changed within the application at the same time. */
	private static boolean isConflict(Throwable problem) {
		for (Throwable ex = problem; ex != null; ex = ex.getCause()) {
			if (ex instanceof MergeConflictException) {
				return true;
			}
		}
		return false;
	}

	/** Refuses a change of something that somebody else has locked. */
	private static void checkLock(WebDavService service, Conditions conditions, Target target) {
		Lock lock = service.locks().get(target.lockKey());
		if (lock != null && !isHolder(conditions, target, lock)) {
			throw new Refusal(SC_LOCKED, I18NConstants.ERROR_LOCKED);
		}
	}

	private static boolean isHolder(Conditions conditions, Target target, Lock lock) {
		return isOwn(lock) && conditions.names(lock.token()) || isLeft(target, lock);
	}

	/**
	 * Whether the holder of the lock has renamed or deleted the file. By the protocol, that ends the
	 * lock; here it keeps others away until the new file is there.
	 */
	private static boolean isLeft(Target target, Lock lock) {
		return target.vacancy() != null && lock.token().equals(target.vacancy().lock());
	}

	/** Ends the lock of a file that is back in its place, if the program takes it for ended, see above. */
	private static void endLeftLock(WebDavService service, Conditions conditions, Target target) {
		endLeftLock(service, conditions, target, target.vacated());
	}

	private static void endLeftLock(WebDavService service, Conditions conditions, Target target, Node file) {
		Lock lock = service.locks().get(file.getKey());
		if (lock != null && isLeft(target, lock) && !conditions.names(lock.token())) {
			service.locks().release(file.getKey());
		}
	}

	/** Whether the current user holds the lock. */
	private static boolean isOwn(Lock lock) {
		return lock.account().equals(WebDavService.accountKey());
	}

	private static void checkConditions(WebDavService service, HttpServletRequest req, Conditions conditions, Target source,
			Target destination) {
		boolean hold = conditions.hold(state(service, source), state(service, destination), uri -> {
			List<String> path = path(req, uri);
			return path == null ? State.NOTHING : state(service, service.target(path));
		});
		if (!hold) {
			throw new Refusal(HttpServletResponse.SC_PRECONDITION_FAILED, I18NConstants.ERROR_CHANGED_MEANWHILE);
		}
	}

	private static State state(WebDavService service, Target target) {
		Node node = target.node();
		Lock lock = service.locks().get(target.lockKey());
		return new State(node != null, node != null && node.isPlaceholder(), node == null || node.isFolder() ? null : etag(node),
			lock != null && isOwn(lock) ? lock.token() : null);
	}

	private static Conditions conditions(HttpServletRequest req) {
		return new Conditions(header(req, "If-Match", ", "), header(req, "If-None-Match", ", "), header(req, "If", " "));
	}

	/** The value of a header, which can be spread over several lines. */
	private static String header(HttpServletRequest req, String name, String separator) {
		List<String> values = Collections.list(req.getHeaders(name));
		return values.isEmpty() ? null : String.join(separator, values);
	}

	/** Sees to it that a file the program has just deleted is not deleted while the new one is on its way. */
	private static void announce(WebDavService service, List<String> path) {
		if (service.files().hasVacancies(WebDavService.accountKey())) {
			Target target = service.target(path);
			if (target.vacancy() != null) {
				service.files().keep(target.vacancy());
			}
		}
	}

	private static void put(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		if (path.isEmpty()) {
			resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
			return;
		}
		String name = path.get(path.size() - 1);
		long max = service.getConfig().getMaxFileSize();
		if (WebDavService.isDropped(name)) {
			// What a file manager stores on its own account is taken and dropped.
			resp.setStatus(body(req, max) == null ? HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE
				: HttpServletResponse.SC_CREATED);
			return;
		}
		Conditions conditions = conditions(req);
		announce(service, path);

		// A slow client sends its file before anybody has to wait for it.
		if (isTemporary(service.target(path))) {
			try (Content content = receive(service, req, max)) {
				if (content == null) {
					resp.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
					return;
				}
				exclusively(service, path, path, (target, same) -> {
					if (isTemporary(target)) {
						hold(service, req, resp, conditions, target, content);
					} else {
						store(service, req, resp, conditions, target, Files.readAllBytes(content.file()));
					}
				});
			}
		} else {
			byte[] body = body(req, max);
			if (body == null) {
				resp.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
				return;
			}
			exclusively(service, path, path, (target, same) -> {
				if (isTemporary(target)) {
					hold(service, req, resp, conditions, target, body);
				} else {
					store(service, req, resp, conditions, target, body);
				}
			});
		}
	}

	/** Whether a file stored there is one the application is not told of. */
	private static boolean isTemporary(Target target) {
		return target.isPresent() ? target.temporary() != null
			: target.vacancy() == null && WebDavService.isTemporary(target.name());
	}

	private static Content receive(WebDavService service, HttpServletRequest req, long max) throws IOException {
		if (req.getContentLengthLong() > max) {
			return null;
		}
		try (InputStream in = req.getInputStream()) {
			Content result = service.files().receive(WebDavService.accountKey(), in, max);
			if (result != null) {
				try {
					checkComplete(req, result.size());
				} catch (Refusal ex) {
					result.close();
					throw ex;
				}
			}
			return result;
		}
	}

	private static void hold(WebDavService service, HttpServletRequest req, HttpServletResponse resp, Conditions conditions,
			Target target, byte[] body) throws IOException {
		try (Content content = service.files().receive(WebDavService.accountKey(), new ByteArrayInputStream(body), body.length)) {
			hold(service, req, resp, conditions, target, content);
		}
	}

	/** Holds a file as a temporary one. */
	private static void hold(WebDavService service, HttpServletRequest req, HttpServletResponse resp, Conditions conditions,
			Target target, Content content) {
		checkFolder(target);
		checkLock(service, conditions, target);
		checkConditions(service, req, conditions, target, target);
		answerStored(resp, !target.isPresent(), service.hold(target.folder(), target.name(), content, null));
	}

	/** Gives a file to the application. */
	private static void store(WebDavService service, HttpServletRequest req, HttpServletResponse resp, Conditions conditions,
			Target target, byte[] content) throws IOException {
		checkFolder(target);
		if (target.node() != null && target.node().isFolder()) {
			resp.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
			return;
		}
		checkLock(service, conditions, target);
		checkConditions(service, req, conditions, target, target);
		if (content.length == 0) {
			// An empty file is what a file manager creates before it sends the content: the
			// application is not told, and a file that is there keeps its content.
			boolean created = target.node() == null;
			if (created) {
				service.createPlaceholder(target.folder(), target.name());
			}
			answerStored(resp, created, created ? service.target(target.path()).node() : target.node());
			return;
		}
		String type = contentType(req, target.name());
		BinaryData data = BinaryDataFactory.createBinaryData(content, type, target.name());
		if (!target.isPresent() && target.vacancy() == null) {
			Node original = service.backedUp(target.folder(), target.name(), data);
			if (original != null) {
				answerStored(resp, true, service.backUp(original, target.folder(), target.name()));
				return;
			}
		}
		store(service, resp, conditions, target, data);
	}

	/**
	 * Makes the content that of the file that is there, or was there before the program renamed or
	 * deleted it, or else a new file. In a folder that keeps its files, it always is a new file.
	 */
	private static void store(WebDavService service, HttpServletResponse resp, Conditions conditions, Target target,
			BinaryData data) {
		if (target.folder().keepsFiles() && (target.isPresent() || target.vacancy() != null)) {
			Node before = target.isPresent() ? target.node() : target.vacated();
			Node stored = service.createBeside(target, data);
			endLeftLock(service, conditions, target, stored);
			answerStored(resp, !target.isPresent() || !stored.getKey().equals(before.getKey()), stored);
		} else if (target.isPresent()) {
			service.writeFile(target.node(), data);
			answerStored(resp, false, target.node());
		} else if (target.vacancy() != null) {
			String version = target.vacated().getVersion();
			if (!version.equals(target.vacancy().version())) {
				// Somebody else has saved it since the program put it aside, which it cannot know.
				service.files().forget(target.vacancy());
				throw new Refusal(HttpServletResponse.SC_PRECONDITION_FAILED, I18NConstants.ERROR_CHANGED_MEANWHILE);
			}
			service.fill(target, data);
			endLeftLock(service, conditions, target);
			answerStored(resp, true, target.vacated());
		} else {
			answerStored(resp, true, service.createFile(target.folder(), target.name(), data));
		}
	}

	private static void answerStored(HttpServletResponse resp, boolean created, Node file) {
		String etag = etag(file);
		if (etag != null) {
			resp.setHeader("ETag", etag);
		}
		resp.setStatus(created ? HttpServletResponse.SC_CREATED : HttpServletResponse.SC_NO_CONTENT);
	}

	private static void checkFolder(Target target) {
		if (target.folder() == null) {
			throw new Refusal(HttpServletResponse.SC_CONFLICT, I18NConstants.ERROR_NO_FOLDER);
		}
	}

	/** Refuses a file whose sending broke off, where the container does not notice it. */
	private static void checkComplete(HttpServletRequest req, long size) {
		if (size < req.getContentLengthLong()) {
			throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, I18NConstants.ERROR_INCOMPLETE);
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
			if (content.length > max) {
				return null;
			}
			checkComplete(req, content.length);
			return content;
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
			type = WebDavService.contentType(name);
		}
		return type;
	}

	private static void delete(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		if (path.isEmpty()) {
			forbidden(req, resp, "The top folder cannot be deleted.");
			return;
		}
		if (WebDavService.isDropped(path.get(path.size() - 1))) {
			resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
			return;
		}
		Conditions conditions = conditions(req);
		exclusively(service, path, path, (target, same) -> {
			if (target.node() == null) {
				notFound(resp);
				return;
			}
			checkLock(service, conditions, target);
			checkConditions(service, req, conditions, target, target);
			if (target.temporary() != null) {
				service.discard(target.temporary());
			} else {
				service.deleteOrVacate(target.node(), target.folder());
			}
			resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
		});
	}

	private static void mkcol(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		if (req.getContentLengthLong() > 0) {
			resp.sendError(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE);
			return;
		}
		if (path.isEmpty() || service.target(path).node() != null || service.target(path).vacancy() != null) {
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
		String header = req.getHeader("Destination");
		List<String> destination = header == null ? null : path(req, header);
		if (destination == null || destination.isEmpty()) {
			resp.sendError(HttpServletResponse.SC_BAD_REQUEST);
			return;
		}
		Conditions conditions = conditions(req);
		announce(service, destination);
		exclusively(service, path, destination, (source, target) -> {
			Node node = source.node();
			if (node == null) {
				notFound(resp);
				return;
			}
			if (path.isEmpty()) {
				forbidden(req, resp, "The top folder cannot be moved or copied.");
				return;
			}
			if (WebDavService.isDropped(target.name())) {
				forbidden(req, resp, RESERVED_NAME);
				return;
			}
			if (!move && node.isPlaceholder()) {
				forbidden(req, resp, "A file without content cannot be copied.");
				return;
			}
			checkFolder(target);
			if (move) {
				checkLock(service, conditions, source);
			}
			checkLock(service, conditions, target);
			checkConditions(service, req, conditions, source, target);
			boolean onto = target.isPresent() && !target.node().getKey().equals(node.getKey());
			if (onto && (target.node().isFolder() || "F".equalsIgnoreCase(req.getHeader("Overwrite")))) {
				throw new Refusal(HttpServletResponse.SC_PRECONDITION_FAILED, I18NConstants.ERROR_NAME_TAKEN);
			}
			if (source.temporary() != null) {
				transferTemporary(service, resp, conditions, source, target, move);
			} else {
				transferObject(service, req, resp, source, target, move);
			}
		});
	}

	/** Moves or copies a temporary file: what programs do to put it in the place of the old one. */
	private static void transferTemporary(WebDavService service, HttpServletResponse resp, Conditions conditions,
			Target source, Target target, boolean move) throws IOException {
		Entry entry = source.temporary();
		String name = target.name();
		if (target.node() != null && target.temporary() == entry) {
			// Onto itself.
			resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
			return;
		}
		if (target.vacancy() != null && entry.origin() != null && entry.origin().object().equals(target.vacancy().object())) {
			// The program takes its renaming back: the object has its content still, or a newer one.
			service.restore(target);
			endLeftLock(service, conditions, target);
			if (move) {
				service.discard(entry);
			}
			answerStored(resp, true, target.vacated());
			return;
		}
		if (isTemporary(target) || !target.isPresent() && target.vacancy() == null
			&& WebDavService.staysTemporary(entry, target.folder(), name)) {
			if (move) {
				service.rename(entry, target.folder(), name);
			} else {
				try (InputStream in = Files.newInputStream(entry.content().file());
						Content copy = service.files().receive(WebDavService.accountKey(), in, Long.MAX_VALUE)) {
					service.hold(target.folder(), name, copy, entry.origin());
				}
			}
			resp.setStatus(target.isPresent() ? HttpServletResponse.SC_NO_CONTENT : HttpServletResponse.SC_CREATED);
			return;
		}
		if (entry.content().size() > service.getConfig().getMaxFileSize()) {
			resp.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
			return;
		}
		// Not the file itself, which is deleted while the application may still use what it was given.
		store(service, resp, conditions, target, BinaryDataFactory.createBinaryData(Files.readAllBytes(entry.content().file()),
			WebDavService.contentType(name), name));
		if (move) {
			service.discard(entry);
		}
	}

	/** Moves, renames or copies an object of the application, or puts it aside, see {@link WebDavService}. */
	private static void transferObject(WebDavService service, HttpServletRequest req, HttpServletResponse resp,
			Target source, Target target, boolean move) throws IOException {
		Node node = source.node();
		String name = target.name();
		boolean backup = !node.isPlaceholder() && !node.isFolder() && node.getModel() instanceof TLObject
			&& source.folder().getKey().equals(target.folder().getKey()) && WebDavService.isBackupName(node, name);
		boolean other = target.vacancy() != null
			? !node.isPlaceholder() && !target.vacancy().object().equals(node.getKey())
			: target.isPresent() && !target.node().getKey().equals(node.getKey()) && !(backup && target.temporary() != null);
		if (other) {
			// Nothing is replaced by moving an object onto it: one of the two would be lost for a file
			// of the same name.
			throw new Refusal(HttpServletResponse.SC_PRECONDITION_FAILED, I18NConstants.ERROR_NAME_TAKEN);
		}
		if (backup) {
			if (move) {
				service.vacateByRenaming(node, target.folder(), name);
			} else {
				service.backUp(node, target.folder(), name);
			}
			resp.setStatus(target.isPresent() ? HttpServletResponse.SC_NO_CONTENT : HttpServletResponse.SC_CREATED);
			return;
		}
		if (WebDavService.isProbe(name) && !node.isPlaceholder()) {
			forbidden(req, resp, RESERVED_NAME);
			return;
		}
		if (move) {
			service.move(node, source.folder(), target.folder(), name);
		} else {
			service.copy(node, target.folder(), name);
		}
		resp.setStatus(HttpServletResponse.SC_CREATED);
	}

	/**
	 * The names in the path of an address a header contains, below the endpoint; <code>null</code> if
	 * it does not lead here.
	 */
	private static List<String> path(HttpServletRequest req, String address) {
		String raw;
		try {
			raw = URI.create(address.strip()).getRawPath();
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
	 * Locks a file, or renews the lock the request names. Locking a name that is not there creates an
	 * empty file, as the protocol asks.
	 */
	private static void lock(WebDavService service, HttpServletRequest req, HttpServletResponse resp)
			throws IOException {
		List<String> path = path(req);
		String href = href(req.getContextPath() + req.getServletPath(), path, false);
		if (!path.isEmpty() && WebDavService.isDropped(path.get(path.size() - 1))) {
			answerLocked(resp, false, new Lock("opaquelocktoken:" + UUID.randomUUID(), WebDavService.accountKey(),
				service.now() + Locks.DURATION), service, href);
			return;
		}
		Conditions conditions = conditions(req);
		if (isShared(req)) {
			throw new Refusal(HttpServletResponse.SC_FORBIDDEN, I18NConstants.ERROR_LOCK_KIND);
		}
		exclusively(service, path, path, (target, same) -> {
			Node node = target.node();
			if (node != null && node.isFolder()) {
				throw new Refusal(HttpServletResponse.SC_FORBIDDEN, I18NConstants.ERROR_LOCK_KIND);
			}
			checkFolder(target);
			checkLock(service, conditions, target);
			checkConditions(service, req, conditions, target, target);
			Lock lock = service.locks().get(target.lockKey());
			if (lock != null && conditions.names(lock.token())) {
				answerLocked(resp, false, service.locks().renew(target.lockKey(), lock), service, href);
				return;
			}
			if (!WebDavService.isChangeable(target.vacated() == null ? node : target.vacated())) {
				throw new Refusal(HttpServletResponse.SC_FORBIDDEN, I18NConstants.ERROR_NOT_CHANGEABLE);
			}
			Lock granted = service.locks().grant(target.lockKey(), WebDavService.accountKey());
			if (node == null) {
				service.createPlaceholder(target.folder(), target.name());
			}
			if (target.vacancy() != null) {
				service.files().keep(target.vacancy());
			}
			answerLocked(resp, node == null, granted, service, href);
		});
	}

	/** Whether the request asks for a lock that others can hold, too. */
	private static boolean isShared(HttpServletRequest req) throws IOException {
		byte[] body = body(req, MAX_XML_SIZE);
		if (body != null && body.length == 0) {
			return false;
		}
		return xml(body).getElementsByTagNameNS("DAV:", "shared").getLength() > 0;
	}

	private static void answerLocked(HttpServletResponse resp, boolean created, Lock lock, WebDavService service, String href)
			throws IOException {
		resp.setStatus(created ? HttpServletResponse.SC_CREATED : HttpServletResponse.SC_OK);
		resp.setHeader("Lock-Token", "<" + lock.token() + ">");
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:prop xmlns:D=\"DAV:\"><D:lockdiscovery>"
			+ activeLock(service, lock, href) + "</D:lockdiscovery></D:prop>\n");
	}

	/** Describes a lock, to other accounts without its token. */
	private static String activeLock(WebDavService service, Lock lock, String href) {
		return "<D:activelock><D:locktype><D:write/></D:locktype><D:lockscope><D:exclusive/></D:lockscope>"
			+ "<D:depth>0</D:depth><D:timeout>Second-" + Math.max(0, (lock.until() - service.now()) / 1000) + "</D:timeout>"
			+ (isOwn(lock) ? "<D:locktoken><D:href>" + xml(lock.token()) + "</D:href></D:locktoken>" : "")
			+ "<D:lockroot><D:href>" + xml(href) + "</D:href></D:lockroot></D:activelock>";
	}

	/**
	 * Ends a lock. One that has ended already, or whose file is gone, is no reason to complain.
	 */
	private static void unlock(WebDavService service, HttpServletRequest req, HttpServletResponse resp) throws IOException {
		String header = req.getHeader("Lock-Token");
		String token = header == null ? "" : header.strip();
		if (!token.startsWith("<") || !token.endsWith(">")) {
			throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, I18NConstants.ERROR_MALFORMED_CONDITION);
		}
		if (!service.locks().release(token.substring(1, token.length() - 1), WebDavService.accountKey())
			&& service.locks().get(service.target(path(req)).lockKey()) != null) {
			throw new Refusal(HttpServletResponse.SC_CONFLICT, I18NConstants.ERROR_LOCKED);
		}
		resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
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
		StringBuilder properties = new StringBuilder();
		org.w3c.dom.NodeList props = xml(body(req, MAX_XML_SIZE)).getElementsByTagNameNS("DAV:", "prop");
		for (int n = 0; n < props.getLength(); n++) {
			for (org.w3c.dom.Node child = props.item(n).getFirstChild(); child != null; child = child.getNextSibling()) {
				if (child instanceof Element property && property.getLocalName() != null) {
					String namespace = property.getNamespaceURI();
					properties.append("<x:").append(xml(property.getLocalName())).append(" xmlns:x=\"")
						.append(xml(namespace == null ? "" : namespace)).append("\"/>");
				}
			}
		}
		resp.setStatus(SC_MULTI_STATUS);
		resp.setContentType("application/xml");
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\"><D:response><D:href>"
			+ xml(href(req.getContextPath() + req.getServletPath(), path, node.isFolder()))
			+ "</D:href><D:propstat><D:prop>" + properties
			+ "</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>\n");
	}

	/** Parses the body of a request, <code>null</code> for one that is too large. */
	private static Document xml(byte[] body) {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			return factory.newDocumentBuilder().parse(new InputSource(new StringReader(new String(body, StandardCharsets.UTF_8))));
		} catch (Exception ex) {
			throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, I18NConstants.ERROR_MALFORMED_BODY);
		}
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
			if (isKnown(req, etag)) {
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

	/** Whether the client has the file with the given tag already. */
	private static boolean isKnown(HttpServletRequest req, String etag) {
		try {
			return new Conditions(null, header(req, "If-None-Match", ", "), null).isKnown(etag);
		} catch (Refusal ex) {
			// Better the whole file than none.
			return false;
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
		if (MaintenanceWindowManager.isMaintenanceActive()) {
			resp.setIntHeader("Retry-After", RETRY_SECONDS);
			resp.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, message(I18NConstants.ERROR_MAINTENANCE));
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
