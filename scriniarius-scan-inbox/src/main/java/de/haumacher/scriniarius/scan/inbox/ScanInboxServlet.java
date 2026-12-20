package de.haumacher.scriniarius.scan.inbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import com.top_logic.base.accesscontrol.Login;
import com.top_logic.base.accesscontrol.Login.AccountLockedException;
import com.top_logic.base.discovery.DiscoveryContext;
import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.json.JSON;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import de.haumacher.scriniarius.scan.inbox.ScanInboxService.ScannerInfo;
import de.haumacher.scriniarius.scan.inbox.Submission.Result;
import de.haumacher.scriniarius.scan.inbox.Submission.State;
import com.top_logic.service.openapi.server.authentication.AuthenticationFailure;
import com.top_logic.service.openapi.server.authentication.GrantedScopes;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;

/**
 * The endpoint <code>/scan</code> of the scan inbox, speaking the protocol described in
 * <code>PROTOCOL.md</code> of the module.
 *
 * <p>
 * Every request but the description of the endpoint carries a token. The servlet resolves it to an
 * account with the authentications of the {@link ScanInboxService}, requires the scope
 * {@link ScanInboxService#SUBMIT_PERMISSION} and serves the request as that account. A device, a
 * scan or a job of another account is answered as if it did not exist.
 * </p>
 */
public class ScanInboxServlet extends HttpServlet {

	/** The content type of the messages. */
	public static final String JSON_MEDIA_TYPE = "application/json";

	/** The number of bytes a message other than a page may have. */
	public static final int MAX_MESSAGE_SIZE = 256 * 1024;

	/** The longest time in seconds a request for jobs waits. */
	public static final int MAX_WAIT_SECONDS = 55;

	private static final Pattern DEVICE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

	private static final String DEVICES = "devices";

	private static final String SUBMISSIONS = "submissions";

	private static final String JOBS = "jobs";

	private static final String TARGETS = "targets";

	private static final String PAGES = "pages";

	private static final String COMPLETE = "complete";

	private static final String FAIL = "fail";

	/**
	 * A request the servlet serves as an account.
	 */
	private interface Handler {
		void handle(ScanInboxService service, Person account) throws ScanInboxException, IOException;
	}

	@Override
	protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		List<String> path = path(req);
		if (path.isEmpty()) {
			describe(req, resp);
		} else if (matches(path, TARGETS)) {
			serve(req, resp, (service, account) -> writeJson(resp, HttpServletResponse.SC_OK,
				Map.of(TARGETS, targets(service))));
		} else if (matches(path, SUBMISSIONS, null)) {
			serve(req, resp, (service, account) -> writeJson(resp, HttpServletResponse.SC_OK,
				submissionJson(service.submission(account, path.get(1)))));
		} else if (matches(path, DEVICES, null, JOBS)) {
			fetchJobs(req, resp, path.get(1));
		} else {
			notFound(resp);
		}
	}

	@Override
	protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		List<String> path = path(req);
		if (matches(path, DEVICES, null)) {
			serve(req, resp, (service, account) -> register(service, account, path.get(1), req, resp));
		} else if (matches(path, SUBMISSIONS, null, PAGES, null)) {
			serve(req, resp, (service, account) -> putPage(service, account, path.get(1), path.get(3), req, resp));
		} else {
			notFound(resp);
		}
	}

	@Override
	protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		List<String> path = path(req);
		if (matches(path, SUBMISSIONS)) {
			serve(req, resp, (service, account) -> open(service, account, req, resp));
		} else if (matches(path, SUBMISSIONS, null, COMPLETE)) {
			serve(req, resp, (service, account) -> {
				Submission submission = service.submission(account, path.get(1));
				submission.touch();
				service.complete(account, submission);
				writeJson(resp, HttpServletResponse.SC_OK, submissionJson(submission));
			});
		} else if (matches(path, JOBS, null, FAIL)) {
			serve(req, resp, (service, account) -> {
				Map<?, ?> message = readObject(req, true);
				service.failJob(account, path.get(1), optionalString(message, "message"));
				resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
			});
		} else {
			notFound(resp);
		}
	}

	@Override
	protected void doDelete(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		List<String> path = path(req);
		if (matches(path, DEVICES, null)) {
			serve(req, resp, (service, account) -> {
				service.removeDevice(device(service, account, path.get(1)));
				resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
			});
		} else if (matches(path, SUBMISSIONS, null)) {
			serve(req, resp, (service, account) -> {
				service.cancel(service.submission(account, path.get(1)));
				resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
			});
		} else {
			notFound(resp);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// The requests
	// ---------------------------------------------------------------------------------------------

	/**
	 * Tells what the endpoint is, without a credential.
	 */
	private static void describe(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		ScanInboxService service = ScanInboxService.getInstance();
		if (service == null) {
			writeError(resp, HttpServletResponse.SC_SERVICE_UNAVAILABLE, ScanInboxException.FAILED,
				message(I18NConstants.ERROR_INBOX_OFF));
			return;
		}
		DiscoveryContext context = DiscoveryContext.fromRequest(req);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("protocol", ScanInboxService.PROTOCOL);
		result.put("version", Integer.valueOf(ScanInboxService.PROTOCOL_VERSION));
		result.put("application", service.getApplicationName());
		result.put("resource", context.url(ScanInboxService.ENDPOINT));
		String metadata = service.resourceMetadataUrl(context);
		if (metadata != null) {
			result.put("resourceMetadata", metadata);
		}
		writeJson(resp, HttpServletResponse.SC_OK, result);
	}

	private static void register(ScanInboxService service, Person account, String deviceId, HttpServletRequest req,
			HttpServletResponse resp) throws ScanInboxException, IOException {
		if (!DEVICE_ID.matcher(deviceId).matches()) {
			throw ScanInboxException.invalid(I18NConstants.ERROR_VALUE_INVALID__NAME_VALUE.fill("deviceId", deviceId));
		}
		Map<?, ?> message = readObject(req, false);
		String name = mandatoryString(message, "name");
		List<ScannerInfo> scanners = null;
		Object reported = message.get("scanners");
		if (reported != null) {
			if (!(reported instanceof Collection<?> list)) {
				throw ScanInboxException.invalid(I18NConstants.ERROR_VALUE_INVALID__NAME_VALUE.fill("scanners", reported));
			}
			scanners = new ArrayList<>();
			for (Object entry : list) {
				if (!(entry instanceof Map<?, ?> scanner)) {
					throw ScanInboxException.invalid(I18NConstants.ERROR_VALUE_INVALID__NAME_VALUE.fill("scanners", entry));
				}
				String id = mandatoryString(scanner, "id");
				String scannerName = optionalString(scanner, "name");
				scanners.add(new ScannerInfo(id, scannerName == null ? id : scannerName, optionalString(scanner, "kind"),
					Boolean.TRUE.equals(scanner.get("feeder")), Boolean.TRUE.equals(scanner.get("duplex"))));
			}
		}
		TLObject device = service.registerDevice(account, deviceId, name, optionalString(message, "platform"),
			optionalString(message, "appVersion"), scanners);

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("device", Map.of("id", deviceId, "name", device.tValueByName("name")));
		result.put("user", Map.of("name", account.getName(), "label", ScanInboxService.label(account)));
		result.put("application", service.getApplicationName());
		result.put(TARGETS, targets(service));
		ScanInboxService.Config config = service.getConfig();
		Map<String, Object> limits = new LinkedHashMap<>();
		limits.put("maxPageBytes", Long.valueOf(config.getMaxPageSize()));
		limits.put("maxPages", Integer.valueOf(config.getMaxPages()));
		limits.put("contentTypes", ScanInboxService.CONTENT_TYPES);
		result.put("limits", limits);
		writeJson(resp, HttpServletResponse.SC_OK, result);
	}

	private static List<Object> targets(ScanInboxService service) {
		List<Object> result = new ArrayList<>();
		for (TLObject target : service.targets()) {
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("id", ScanInboxService.externalId(target));
			entry.put("label", ScanInboxService.label(target));
			result.add(entry);
		}
		return result;
	}

	private static void open(ScanInboxService service, Person account, HttpServletRequest req,
			HttpServletResponse resp) throws ScanInboxException, IOException {
		Map<?, ?> message = readObject(req, false);
		TLObject device = device(service, account, mandatoryString(message, "device"));
		Submission submission = service.open(account, device, optionalString(message, "target"),
			optionalString(message, "title"), optionalString(message, "job"));
		writeJson(resp, HttpServletResponse.SC_CREATED, submissionJson(submission));
	}

	private static void putPage(ScanInboxService service, Person account, String id, String indexText,
			HttpServletRequest req, HttpServletResponse resp) throws ScanInboxException, IOException {
		Submission submission = service.submission(account, id);
		int index = number("index", indexText);
		String sheetText = req.getParameter("sheet");
		Integer sheet = sheetText == null || sheetText.isEmpty() ? null : Integer.valueOf(number("sheet", sheetText));

		String contentType = req.getContentType();
		if (contentType != null && contentType.indexOf(';') >= 0) {
			contentType = contentType.substring(0, contentType.indexOf(';'));
		}
		contentType = contentType == null ? "" : contentType.strip().toLowerCase();
		long limit = service.getConfig().getMaxPageSize();
		byte[] content = read(req, limit);
		if (content == null) {
			throw ScanInboxException.tooLarge(I18NConstants.ERROR_PAGE_TOO_LARGE__MAX.fill(limit));
		}
		BinaryData page = BinaryDataFactory.createBinaryData(content, contentType, pageName(index, contentType));
		service.putPage(submission, index, page, sheet);
		resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
	}

	private static String pageName(int index, String contentType) {
		String extension = switch (contentType) {
			case ScanInboxService.PNG -> ".png";
			case ScanInboxService.PDF -> ".pdf";
			default -> ".jpg";
		};
		return "scan-" + (index + 1) + extension;
	}

	/**
	 * Hands the waiting jobs to a device, waiting for one if the device asks for that.
	 *
	 * <p>
	 * The wait happens outside of any interaction of the application: only the check of the device
	 * runs as the account.
	 * </p>
	 */
	private void fetchJobs(HttpServletRequest req, HttpServletResponse resp, String deviceId) throws IOException {
		Person[] caller = new Person[1];
		boolean accepted = serve(req, resp, (service, account) -> {
			device(service, account, deviceId);
			caller[0] = account;
		});
		ScanInboxService service = ScanInboxService.getInstance();
		if (!accepted || caller[0] == null || service == null) {
			return;
		}
		Person account = caller[0];
		String owner = ThreadContext.inSystemContext(ScanInboxServlet.class, () -> account.getName());
		long wait;
		try {
			String waitText = req.getParameter("wait");
			wait = waitText == null || waitText.isEmpty() ? 0 : Long.parseLong(waitText);
		} catch (NumberFormatException ex) {
			wait = 0;
		}
		wait = Math.max(0, Math.min(wait, MAX_WAIT_SECONDS));

		List<ScanJob> jobs;
		try {
			jobs = service.fetchJobs(owner, deviceId, wait * 1000);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			jobs = List.of();
		}
		service.seen(account, deviceId);

		List<Object> result = new ArrayList<>();
		for (ScanJob job : jobs) {
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("id", job.getId());
			entry.put("scanner", job.getScannerId());
			entry.put("source", job.getSource());
			entry.put("duplex", Boolean.valueOf(job.isDuplex()));
			entry.put("resolution", Integer.valueOf(job.getResolution()));
			entry.put("mode", job.getMode());
			result.add(entry);
		}
		writeJson(resp, HttpServletResponse.SC_OK, Map.of(JOBS, result));
	}

	private static Map<String, Object> submissionJson(Submission submission) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", submission.getId());
		State state = submission.getState();
		result.put("state", state.getExternalName());
		result.put("pages", Integer.valueOf(submission.getPageCount()));
		if (state == State.COMPLETED) {
			List<Object> results = new ArrayList<>();
			for (Result made : submission.getResults()) {
				Map<String, Object> entry = new LinkedHashMap<>();
				entry.put("id", made.id());
				entry.put("label", made.label());
				results.add(entry);
			}
			result.put("results", results);
		}
		if (submission.getMessage() != null) {
			result.put("message", submission.getMessage());
		}
		return result;
	}

	private static TLObject device(ScanInboxService service, Person account, String deviceId)
			throws ScanInboxException {
		TLObject device = service.findDevice(account, deviceId);
		if (device == null) {
			throw ScanInboxException.unknownDevice(I18NConstants.ERROR_NO_SUCH_DEVICE);
		}
		return device;
	}

	// ---------------------------------------------------------------------------------------------
	// Serving a request as an account
	// ---------------------------------------------------------------------------------------------

	/**
	 * Resolves the credential of the request and runs the handler as the account it names.
	 *
	 * @return Whether the handler ran without refusing the request.
	 */
	private static boolean serve(HttpServletRequest req, HttpServletResponse resp, Handler handler)
			throws IOException {
		resp.setHeader("Cache-Control", "no-store");
		ScanInboxService service = ScanInboxService.getInstance();
		if (service == null) {
			writeError(resp, HttpServletResponse.SC_SERVICE_UNAVAILABLE, ScanInboxException.FAILED,
				message(I18NConstants.ERROR_INBOX_OFF));
			return false;
		}
		if (ThreadContextManager.getInteraction() != null) {
			// The request would run in a session that belongs to somebody else.
			Logger.error("An interaction is already bound to the thread of a scan inbox request.",
				ScanInboxServlet.class);
			writeError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, ScanInboxException.FAILED, null);
			return false;
		}

		Person account;
		try {
			GrantedScopes.clear(req);
			account = ThreadContext.<Person, AuthenticationFailure, RuntimeException> inSystemContext(
				ScanInboxServlet.class, () -> {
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
			// The failure carries the challenge and the status of the scheme; the body is ours.
			ErrorCollector collector = new ErrorCollector(resp);
			ex.enhanceResponse(collector, req.getRequestURI());
			int status = collector.status() == 0 ? HttpServletResponse.SC_UNAUTHORIZED : collector.status();
			if (status == HttpServletResponse.SC_UNAUTHORIZED) {
				// One sentence for the person, whatever the schemes say each: the details are logged.
				boolean presented = req.getHeader("Authorization") != null;
				writeError(resp, status, "invalid_token",
					message(presented ? I18NConstants.ERROR_TOKEN_NOT_ACCEPTED : I18NConstants.ERROR_NO_TOKEN));
			} else {
				writeError(resp, status, ScanInboxException.FAILED, message(ex.getErrorKey()));
			}
			return false;
		}
		if (account == null) {
			// A credential without an account would act in system context; never here.
			writeError(resp, HttpServletResponse.SC_FORBIDDEN, ScanInboxException.INSUFFICIENT_SCOPE,
				message(I18NConstants.ERROR_NO_ACCOUNT));
			return false;
		}
		Set<String> scopes = GrantedScopes.reported(req);
		if (scopes != null
			&& !AccessTokenPermissions.getInstance().withImplied(scopes).contains(ScanInboxService.SUBMIT_PERMISSION)) {
			resp.setHeader("WWW-Authenticate",
				"Bearer error=\"insufficient_scope\", scope=\"" + ScanInboxService.SUBMIT_PERMISSION + "\"");
			writeError(resp, HttpServletResponse.SC_FORBIDDEN, ScanInboxException.INSUFFICIENT_SCOPE,
				message(I18NConstants.ERROR_SCOPE_MISSING));
			return false;
		}

		try {
			return TLContextManager.<Boolean, IOException, RuntimeException> inPersonContext(account, () -> {
				try {
					handler.handle(service, account);
					return Boolean.TRUE;
				} catch (ScanInboxException ex) {
					writeError(resp, ex.getStatus(), ex.getCode(), Resources.getInstance().getString(ex.getErrorKey()));
					return Boolean.FALSE;
				}
			}).booleanValue();
		} catch (RuntimeException ex) {
			Logger.error("A request to the scan inbox failed: " + req.getMethod() + " " + req.getRequestURI(), ex,
				ScanInboxServlet.class);
			if (!resp.isCommitted()) {
				writeError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, ScanInboxException.FAILED,
					ex.getMessage());
			}
			return false;
		}
	}

	/**
	 * Takes the status and the headers of a refusal, but not its body.
	 */
	private static final class ErrorCollector extends HttpServletResponseWrapper {

		private int _status;

		ErrorCollector(HttpServletResponse response) {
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

	// ---------------------------------------------------------------------------------------------
	// Reading and writing
	// ---------------------------------------------------------------------------------------------

	/**
	 * The segments of the path below the endpoint.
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

	/**
	 * Whether the path has the given segments; <code>null</code> stands for any segment.
	 */
	private static boolean matches(List<String> path, String... pattern) {
		if (path.size() != pattern.length) {
			return false;
		}
		for (int n = 0; n < pattern.length; n++) {
			if (pattern[n] != null && !pattern[n].equals(path.get(n))) {
				return false;
			}
		}
		return true;
	}

	private static int number(String name, String text) throws ScanInboxException {
		try {
			int result = Integer.parseInt(text);
			if (result >= 0) {
				return result;
			}
		} catch (NumberFormatException ex) {
			// Reported below.
		}
		throw ScanInboxException.invalid(I18NConstants.ERROR_VALUE_INVALID__NAME_VALUE.fill(name, text));
	}

	private static Map<?, ?> readObject(HttpServletRequest req, boolean optional)
			throws ScanInboxException, IOException {
		byte[] content = read(req, MAX_MESSAGE_SIZE);
		if (content == null) {
			throw ScanInboxException.tooLarge(I18NConstants.ERROR_PAGE_TOO_LARGE__MAX.fill(MAX_MESSAGE_SIZE));
		}
		String text = new String(content, StandardCharsets.UTF_8).strip();
		if (text.isEmpty() && optional) {
			return Map.of();
		}
		try {
			if (JSON.fromString(text) instanceof Map<?, ?> object) {
				return object;
			}
		} catch (JSON.ParseException ex) {
			throw ScanInboxException.invalid(I18NConstants.ERROR_MESSAGE_UNREADABLE__MSG.fill(ex.getMessage()));
		}
		throw ScanInboxException.invalid(I18NConstants.ERROR_MESSAGE_UNREADABLE__MSG.fill("JSON object expected"));
	}

	/**
	 * The body of the request, <code>null</code> if it has more than the given number of bytes.
	 */
	private static byte[] read(HttpServletRequest req, long limit) throws IOException {
		if (req.getContentLengthLong() > limit) {
			return null;
		}
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		byte[] chunk = new byte[64 * 1024];
		try (InputStream in = req.getInputStream()) {
			for (int read; (read = in.read(chunk)) >= 0;) {
				if (buffer.size() + read > limit) {
					return null;
				}
				buffer.write(chunk, 0, read);
			}
		}
		return buffer.toByteArray();
	}

	private static String mandatoryString(Map<?, ?> message, String name) throws ScanInboxException {
		String result = optionalString(message, name);
		if (result == null) {
			throw ScanInboxException.invalid(I18NConstants.ERROR_VALUE_MISSING__NAME.fill(name));
		}
		return result;
	}

	private static String optionalString(Map<?, ?> message, String name) throws ScanInboxException {
		Object value = message.get(name);
		if (value == null) {
			return null;
		}
		if (!(value instanceof String text)) {
			throw ScanInboxException.invalid(I18NConstants.ERROR_VALUE_INVALID__NAME_VALUE.fill(name, value));
		}
		String result = text.strip();
		return result.isEmpty() ? null : result;
	}

	private static void notFound(HttpServletResponse resp) throws IOException {
		writeError(resp, HttpServletResponse.SC_NOT_FOUND, ScanInboxException.NOT_FOUND,
			message(I18NConstants.ERROR_NO_SUCH_PATH));
	}

	/**
	 * The given message in the language of the application; there is no session to take a
	 * language from.
	 */
	private static String message(ResKey key) {
		return Resources.getSystemInstance().getString(key);
	}

	private static void writeError(HttpServletResponse resp, int status, String code, String message)
			throws IOException {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("error", code);
		if (message != null) {
			result.put("message", message);
		}
		writeJson(resp, status, result);
	}

	private static void writeJson(HttpServletResponse resp, int status, Object value) throws IOException {
		resp.setStatus(status);
		resp.setContentType(JSON_MEDIA_TYPE);
		resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
		resp.getWriter().write(JSON.toString(value));
	}

}
