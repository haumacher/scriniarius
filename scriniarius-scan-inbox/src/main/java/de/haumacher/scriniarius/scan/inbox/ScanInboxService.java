package de.haumacher.scriniarius.scan.inbox;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.base.discovery.DiscoveryContext;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Format;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.Nullable;
import com.top_logic.basic.config.annotation.defaults.IntDefault;
import com.top_logic.basic.config.annotation.defaults.LongDefault;
import com.top_logic.basic.config.format.MillisFormat;
import com.top_logic.basic.config.misc.TypedConfigUtil;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.version.Version;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.oauth.server.OAuthAccessTokenAuthentication;
import com.top_logic.oauth.server.OAuthAuthorizationServer;
import com.top_logic.oauth.server.ProtectedResources;
import de.haumacher.scriniarius.scan.inbox.ScanJob.ScanJobFailure;
import de.haumacher.scriniarius.scan.inbox.Submission.Result;
import de.haumacher.scriniarius.scan.inbox.Submission.State;
import com.top_logic.service.openapi.server.authentication.Authenticator;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentication;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentications;
import com.top_logic.service.openapi.server.authentication.impl.NeverAuthenticated;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.model.ModelService;

/**
 * The scan inbox of the application: the devices that hand scans in, the scans on their way, and
 * the scans the application asks a device for.
 *
 * <p>
 * The protocol a device speaks is described in <code>PROTOCOL.md</code> of the module;
 * {@link ScanInboxServlet} translates it into calls of this service. The service knows nothing of
 * the types of the application. What becomes of a scan is said by the scripts of its
 * configuration:
 * </p>
 *
 * <ul>
 * <li>{@link Config#getTargets() targets} lists the places a person can put a scan.</li>
 * <li>{@link Config#getOnComplete() on-complete} stores a complete scan, within one transaction,
 * as the person the device is connected with.</li>
 * <li>{@link Config#getProcess() process} and {@link Config#getOnProcessed() on-processed} do the
 * work that takes time - reading the document, say - after the device got its answer.</li>
 * </ul>
 *
 * <p>
 * A scan on its way and a job are kept in memory only: a restart of the application drops them,
 * and in a cluster a device must reach the same node for all requests of one scan.
 * </p>
 */
@ServiceDependencies({
	ModelService.Module.class,
	PersistencyLayer.Module.class,
	AccessTokenPermissions.Module.class,
})
@Label("Scan inbox")
public class ScanInboxService extends ConfiguredManagedClass<ScanInboxService.Config> {

	/** Context-relative path of the endpoint. */
	public static final String ENDPOINT = "/scan";

	/** Name of the protocol, as the endpoint reports it. */
	public static final String PROTOCOL = "scan-inbox";

	/** Version of the protocol. */
	public static final int PROTOCOL_VERSION = 1;

	/**
	 * Name of the access token permission, and of the OAuth scope, that allows to hand in scans.
	 */
	public static final String SUBMIT_PERMISSION = "scan-inbox:submit";

	/** The scheme of the link that connects the app <code>ScanMe</code>. */
	public static final String CONNECT_LINK_PREFIX = "scanme://connect";

	/** Content type of a page that is a JPEG picture. */
	public static final String JPEG = "image/jpeg";

	/** Content type of a page that is a PNG picture. */
	public static final String PNG = "image/png";

	/** Content type of a scan handed in as a finished PDF file. */
	public static final String PDF = "application/pdf";

	/** The content types of the pages the inbox accepts. */
	public static final List<String> CONTENT_TYPES = List.of(JPEG, PNG, PDF);

	/** Qualified name of the type of a device. */
	public static final String DEVICE_TYPE = "tl.scan.inbox:Device";

	/** Qualified name of the type of a scanner of a device. */
	public static final String SCANNER_TYPE = "tl.scan.inbox:DeviceScanner";

	/** How often at most the time a device was last seen is stored. */
	public static final Duration LAST_SEEN_GRANULARITY = Duration.ofMinutes(10);

	/** How long after its last request for jobs a device counts as being there. */
	public static final Duration PRESENCE = Duration.ofSeconds(75);

	/**
	 * Configuration options for {@link ScanInboxService}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<ScanInboxService>, ServerAuthentications {

		/** @see #getApplicationName() */
		String APPLICATION_NAME = "application-name";

		/** @see #getTargets() */
		String TARGETS = "targets";

		/** @see #getOnComplete() */
		String ON_COMPLETE = "on-complete";

		/** @see #getProcess() */
		String PROCESS = "process";

		/** @see #getOnProcessed() */
		String ON_PROCESSED = "on-processed";

		/** @see #getMaxPageSize() */
		String MAX_PAGE_SIZE = "max-page-size";

		/** @see #getMaxPages() */
		String MAX_PAGES = "max-pages";

		/** @see #getMaxScanSize() */
		String MAX_SCAN_SIZE = "max-scan-size";

		/** @see #getSubmissionLifetime() */
		String SUBMISSION_LIFETIME = "submission-lifetime";

		/** @see #getJobFetchTimeout() */
		String JOB_FETCH_TIMEOUT = "job-fetch-timeout";

		/** @see #getJobTimeout() */
		String JOB_TIMEOUT = "job-timeout";

		/**
		 * The ways a device proves which account it acts for, by a name of its own each.
		 *
		 * <p>
		 * A device may present any one of them. Without an entry, the endpoint serves nobody.
		 * </p>
		 */
		@Override
		Map<String, ServerAuthentication.Config<?>> getAuthentications();

		/**
		 * How the application is called on a device, e.g. in the list of the applications it is
		 * connected with. Without a value, the name of the application as its version states it.
		 */
		@Name(APPLICATION_NAME)
		@Nullable
		String getApplicationName();

		/**
		 * The places the current user can put a scan: a TL-Script expression without parameters
		 * resulting in a list of objects, in the order to offer them. A device shows them by their
		 * labels.
		 *
		 * <p>
		 * Empty if a scan has no place to choose.
		 * </p>
		 */
		@Name(TARGETS)
		Expr getTargets();

		/**
		 * Stores a complete scan: a TL-Script function
		 * <code>sheets -&gt; target -&gt; title -&gt; device -&gt; ...</code>, called within a
		 * transaction as the person the device is connected with.
		 *
		 * <ul>
		 * <li><code>sheets</code>: one entry for each sheet of paper, the list of its pages as
		 * binary values, two for a sheet scanned on both sides. A scan handed in as a PDF file is
		 * one sheet with that file as its page.</li>
		 * <li><code>target</code>: the chosen one of the {@link #getTargets() targets}, or
		 * <code>null</code>.</li>
		 * <li><code>title</code>: the title the device proposes, or <code>null</code>.</li>
		 * <li><code>device</code>: the <code>tl.scan.inbox:Device</code> that handed the scan
		 * in.</li>
		 * </ul>
		 *
		 * <p>
		 * The result - an object or a list of objects - is what the scan became; the device shows
		 * it by its label. Without this function, the endpoint refuses scans a device starts.
		 * </p>
		 */
		@Name(ON_COMPLETE)
		Expr getOnComplete();

		/**
		 * Work on a stored scan that takes time: a TL-Script function <code>results -&gt; ...</code>
		 * over the list of objects {@link #getOnComplete()} resulted in. It is called after the
		 * device got its answer, as the same person, without a transaction, so it must not change
		 * data. Its result is passed to {@link #getOnProcessed()}.
		 */
		@Name(PROCESS)
		Expr getProcess();

		/**
		 * Stores what {@link #getProcess()} found: a TL-Script function
		 * <code>results -&gt; value -&gt; ...</code>, called within a transaction. Without
		 * {@link #getProcess()}, <code>value</code> is <code>null</code>.
		 */
		@Name(ON_PROCESSED)
		Expr getOnProcessed();

		/**
		 * The number of bytes a page may have at most.
		 */
		@Name(MAX_PAGE_SIZE)
		@LongDefault(32L * 1024 * 1024)
		long getMaxPageSize();

		/**
		 * The number of pages a scan may have at most.
		 */
		@Name(MAX_PAGES)
		@IntDefault(500)
		int getMaxPages();

		/**
		 * The number of bytes all pages of a scan together may have at most. The pages of a scan
		 * on its way are kept in memory.
		 */
		@Name(MAX_SCAN_SIZE)
		@LongDefault(512L * 1024 * 1024)
		long getMaxScanSize();

		/**
		 * How long a scan a device sent nothing for is kept.
		 */
		@Name(SUBMISSION_LIFETIME)
		@Format(MillisFormat.class)
		@LongDefault(60L * 60 * 1000)
		long getSubmissionLifetime();

		/**
		 * How long a scan the application asked for waits for the device to fetch it.
		 */
		@Name(JOB_FETCH_TIMEOUT)
		@Format(MillisFormat.class)
		@LongDefault(30L * 1000)
		long getJobFetchTimeout();

		/**
		 * How long a device has to deliver a scan after it fetched the job.
		 */
		@Name(JOB_TIMEOUT)
		@Format(MillisFormat.class)
		@LongDefault(30L * 60 * 1000)
		long getJobTimeout();

	}

	/**
	 * The jobs waiting for one device, and when the device last asked for them.
	 */
	private static final class DeviceChannel {

		final Deque<ScanJob> _waiting = new ArrayDeque<>();

		Instant _lastPoll;

		int _polling;

		DeviceChannel() {
			// Nothing to initialize.
		}
	}

	private final Map<String, Submission> _submissions = new ConcurrentHashMap<>();

	private final Map<String, ScanJob> _jobs = new ConcurrentHashMap<>();

	private final Map<String, DeviceChannel> _channels = new ConcurrentHashMap<>();

	private Authenticator _authenticator;

	private ScheduledExecutorService _executor;

	private volatile QueryExecutor _targets;

	private volatile QueryExecutor _onComplete;

	private volatile QueryExecutor _process;

	private volatile QueryExecutor _onProcessed;

	/**
	 * Creates a {@link ScanInboxService} from configuration.
	 */
	public ScanInboxService(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		_authenticator = buildAuthenticator();
		_executor = Executors.newScheduledThreadPool(2, task -> {
			Thread thread = new Thread(task, "scan-inbox");
			thread.setDaemon(true);
			return thread;
		});
		_executor.scheduleWithFixedDelay(this::cleanUp, 1, 1, TimeUnit.MINUTES);
	}

	@Override
	protected void shutDown() {
		if (_executor != null) {
			_executor.shutdownNow();
			_executor = null;
		}
		for (ScanJob job : _jobs.values()) {
			job.fail(I18NConstants.ERROR_INBOX_OFF);
		}
		_jobs.clear();
		_submissions.clear();
		_channels.clear();
		super.shutDown();
	}

	/**
	 * The running service, <code>null</code> if the scan inbox is switched off.
	 */
	public static ScanInboxService getInstance() {
		Module module = Module.INSTANCE;
		return module.isActive() ? module.getImplementationInstance() : null;
	}

	/**
	 * How the application is called on a device, see {@link Config#getApplicationName()}.
	 */
	public String getApplicationName() {
		String configured = getConfig().getApplicationName();
		return configured == null ? Version.getApplicationName() : configured;
	}

	// ---------------------------------------------------------------------------------------------
	// Credentials
	// ---------------------------------------------------------------------------------------------

	/**
	 * Resolves the credential of a request to an account, see {@link Config#getAuthentications()}.
	 */
	public Authenticator getAuthenticator() {
		return _authenticator;
	}

	private Authenticator buildAuthenticator() {
		Map<String, ServerAuthentication.Config<?>> authentications = getConfig().getAuthentications();
		if (authentications.isEmpty()) {
			return new NeverAuthenticated(HttpServletResponse.SC_SERVICE_UNAVAILABLE,
				I18NConstants.ERROR_NO_AUTHENTICATION);
		}
		Authenticator result = null;
		for (Map.Entry<String, ServerAuthentication.Config<?>> entry : authentications.entrySet()) {
			Authenticator next;
			try {
				next = TypedConfigUtil.createInstance(entry.getValue()).createAuthenticator(List.of());
			} catch (RuntimeException ex) {
				// Not skipped: a skipped entry would leave the endpoint open to whatever the
				// remaining entries accept, which is not what was configured.
				Logger.error("Cannot create the authentication '" + entry.getKey()
					+ "' of the scan inbox; it will authenticate nobody.", ex, ScanInboxService.class);
				next = new NeverAuthenticated(HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
					I18NConstants.ERROR_AUTHENTICATION_UNAVAILABLE__NAME.fill(entry.getKey()));
			}
			result = result == null ? next : result.or(next);
		}
		return result;
	}

	/**
	 * The address of the protected resource metadata through which a client finds the OAuth server
	 * of the application, <code>null</code> if a client cannot sign in through OAuth.
	 */
	public String resourceMetadataUrl(DiscoveryContext context) {
		if (OAuthAuthorizationServer.getInstance() == null) {
			return null;
		}
		for (ServerAuthentication.Config<?> authentication : getConfig().getAuthentications().values()) {
			if (authentication instanceof OAuthAccessTokenAuthentication.Config<?> oauth) {
				return context.url(ProtectedResources.metadataPath(oauth.getResource()));
			}
		}
		return null;
	}

	// ---------------------------------------------------------------------------------------------
	// Devices
	// ---------------------------------------------------------------------------------------------

	/**
	 * What a device says about one of its scanners.
	 *
	 * @param id
	 *        The identifier the device gave the scanner.
	 * @param name
	 *        How the scanner is called.
	 * @param kind
	 *        The way the device reaches the scanner, may be <code>null</code>.
	 * @param feeder
	 *        Whether the scanner has a document feeder.
	 * @param duplex
	 *        Whether the feeder scans both sides of a sheet.
	 */
	public record ScannerInfo(String id, String name, String kind, boolean feeder, boolean duplex) {
		// Pure value.
	}

	/**
	 * The device of the given account with the given identifier, <code>null</code> if the account
	 * has none.
	 */
	public TLObject findDevice(Person account, String deviceId) {
		for (TLObject device : MetaElementUtil.getAllInstancesOf(deviceType(), TLObject.class)) {
			if (deviceId.equals(device.tValueByName("deviceId")) && account.equals(device.tValueByName("owner"))) {
				return device;
			}
		}
		return null;
	}

	/**
	 * Creates the device of the given account or updates it.
	 *
	 * @param name
	 *        How the device is called.
	 * @param platform
	 *        The system the client runs on, <code>null</code> to keep what is known.
	 * @param appVersion
	 *        The version of the client, <code>null</code> to keep what is known.
	 * @param scanners
	 *        The scanners the device reaches now, <code>null</code> to keep what is known. A
	 *        scanner known so far that is not among them is kept and marked as not available: the
	 *        application may refer to it, and a network scanner is not found every time.
	 * @return The device.
	 */
	public TLObject registerDevice(Person account, String deviceId, String name, String platform, String appVersion,
			List<ScannerInfo> scanners) {
		try (Transaction tx = kb().beginTransaction(I18NConstants.TX_REGISTER_DEVICE__NAME.fill(name))) {
			Date now = new Date();
			TLObject device = findDevice(account, deviceId);
			if (device == null) {
				device = ModelService.getInstance().getFactory().createObject(deviceType());
				device.tUpdateByName("owner", account);
				device.tUpdateByName("deviceId", deviceId);
				device.tUpdateByName("registered", now);
			}
			update(device, "name", name);
			if (platform != null) {
				update(device, "platform", platform);
			}
			if (appVersion != null) {
				update(device, "appVersion", appVersion);
			}
			if (scanners != null) {
				updateScanners(device, scanners);
			}
			if (isStale(device, now.toInstant())) {
				device.tUpdateByName("lastSeen", now);
			}
			tx.commit();
			return device;
		}
	}

	private static void updateScanners(TLObject device, List<ScannerInfo> reported) {
		Map<String, TLObject> known = new LinkedHashMap<>();
		for (Object scanner : (Collection<?>) device.tValueByName("scanners")) {
			known.put((String) ((TLObject) scanner).tValueByName("scannerId"), (TLObject) scanner);
		}
		TLClass scannerType = (TLClass) TLModelUtil.findType(SCANNER_TYPE);
		for (ScannerInfo info : reported) {
			TLObject scanner = known.remove(info.id());
			if (scanner == null) {
				scanner = ModelService.getInstance().getFactory().createObject(scannerType);
				scanner.tUpdateByName("scannerId", info.id());
				device.tAddByName("scanners", scanner);
			}
			update(scanner, "name", info.name());
			update(scanner, "kind", info.kind());
			update(scanner, "feeder", Boolean.valueOf(info.feeder()));
			update(scanner, "duplex", Boolean.valueOf(info.duplex()));
			update(scanner, "available", Boolean.TRUE);
		}
		for (TLObject gone : known.values()) {
			update(gone, "available", Boolean.FALSE);
		}
	}

	/** Writes a value only if it differs, so that an unchanged registration stores nothing. */
	private static void update(TLObject object, String attribute, Object value) {
		Object current = object.tValueByName(attribute);
		if (value == null ? current != null : !value.equals(current)) {
			object.tUpdateByName(attribute, value);
		}
	}

	private static boolean isStale(TLObject device, Instant now) {
		Date lastSeen = (Date) device.tValueByName("lastSeen");
		return lastSeen == null
			|| Duration.between(lastSeen.toInstant(), now).compareTo(LAST_SEEN_GRANULARITY) >= 0;
	}

	/**
	 * Removes the device with everything that is on its way from it.
	 */
	public void removeDevice(TLObject device) {
		String key = key(owner(device), (String) device.tValueByName("deviceId"));
		try (Transaction tx =
			kb().beginTransaction(I18NConstants.TX_REMOVE_DEVICE__NAME.fill(device.tValueByName("name")))) {
			device.tDelete();
			tx.commit();
		}
		_channels.remove(key);
	}

	/**
	 * Whether the device asks for jobs at the moment: the client is open on it.
	 */
	public boolean isPresent(TLObject device) {
		DeviceChannel channel = _channels.get(key(owner(device), (String) device.tValueByName("deviceId")));
		if (channel == null) {
			return false;
		}
		synchronized (channel) {
			return channel._polling > 0
				|| (channel._lastPoll != null
					&& Duration.between(channel._lastPoll, Instant.now()).compareTo(PRESENCE) < 0);
		}
	}

	private static String owner(TLObject device) {
		return ((Person) device.tValueByName("owner")).getName();
	}

	private static String key(String owner, String deviceId) {
		return owner + '/' + deviceId;
	}

	private static TLClass deviceType() {
		return (TLClass) TLModelUtil.findType(DEVICE_TYPE);
	}

	private static KnowledgeBase kb() {
		return PersistencyLayer.getKnowledgeBase();
	}

	// ---------------------------------------------------------------------------------------------
	// Targets
	// ---------------------------------------------------------------------------------------------

	/**
	 * The places the current user can put a scan, see {@link Config#getTargets()}.
	 */
	public List<TLObject> targets() {
		QueryExecutor script = targetsScript();
		if (script == null) {
			return List.of();
		}
		return objects(script.execute());
	}

	/**
	 * The identifier a device names the given object by.
	 */
	public static String externalId(TLObject object) {
		return TLModelUtil.qualifiedName(object.tType()) + ':' + IdentifierUtil.toExternalForm(object.tIdLocal());
	}

	/**
	 * The name a device shows the given object by.
	 */
	public static String label(Object object) {
		return MetaLabelProvider.INSTANCE.getLabel(object);
	}

	private static List<TLObject> objects(Object value) {
		List<TLObject> result = new ArrayList<>();
		if (value instanceof Collection<?> collection) {
			for (Object element : collection) {
				if (element instanceof TLObject object) {
					result.add(object);
				}
			}
		} else if (value instanceof TLObject object) {
			result.add(object);
		}
		return result;
	}

	// ---------------------------------------------------------------------------------------------
	// Submissions
	// ---------------------------------------------------------------------------------------------

	/**
	 * Opens a scan the given device hands in.
	 *
	 * @param target
	 *        The identifier of one of the {@link #targets()}, or <code>null</code>.
	 * @param title
	 *        The proposed title, or <code>null</code>.
	 * @param jobId
	 *        The identifier of the job the scan answers, or <code>null</code>.
	 */
	public Submission open(Person account, TLObject device, String target, String title, String jobId)
			throws ScanInboxException {
		String deviceId = (String) device.tValueByName("deviceId");
		if (jobId != null) {
			ScanJob job = job(account, jobId);
			if (!job.getDeviceId().equals(deviceId)) {
				throw ScanInboxException.notFound(I18NConstants.ERROR_NO_SUCH_JOB);
			}
			if (!job.isOpen()) {
				throw ScanInboxException.conflict(I18NConstants.ERROR_JOB_NOT_OPEN);
			}
		} else {
			if (getConfig().getOnComplete() == null) {
				throw ScanInboxException.failed(I18NConstants.ERROR_NO_HANDLER);
			}
			if (target != null) {
				target(target);
			}
		}
		Submission submission = new Submission("s-" + UUID.randomUUID(), account.getName(), deviceId,
			(String) device.tValueByName("name"), target, title, jobId);
		_submissions.put(submission.getId(), submission);
		return submission;
	}

	/**
	 * The scan of the given account with the given identifier.
	 */
	public Submission submission(Person account, String id) throws ScanInboxException {
		Submission submission = _submissions.get(id);
		if (submission == null || !submission.getOwner().equals(account.getName())) {
			throw ScanInboxException.notFound(I18NConstants.ERROR_NO_SUCH_SUBMISSION);
		}
		return submission;
	}

	/**
	 * Takes a page of a scan.
	 *
	 * @param index
	 *        The position of the page in the document, from 0.
	 * @param sheet
	 *        The number of the sheet of paper the page is on, or <code>null</code>.
	 */
	public void putPage(Submission submission, int index, BinaryData page, Integer sheet) throws ScanInboxException {
		Config config = getConfig();
		if (!CONTENT_TYPES.contains(page.getContentType())) {
			throw new ScanInboxException(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE,
				ScanInboxException.UNSUPPORTED_TYPE, I18NConstants.ERROR_PAGE_TYPE__TYPE.fill(page.getContentType()));
		}
		if (page.getSize() > config.getMaxPageSize()) {
			throw ScanInboxException.tooLarge(I18NConstants.ERROR_PAGE_TOO_LARGE__MAX.fill(config.getMaxPageSize()));
		}
		if (index >= config.getMaxPages() || submission.getSize() + page.getSize() > config.getMaxScanSize()) {
			throw ScanInboxException.tooLarge(
				I18NConstants.ERROR_SCAN_TOO_LARGE__PAGES_BYTES.fill(config.getMaxPages(), config.getMaxScanSize()));
		}
		if (!submission.putPage(index, page, sheet)) {
			throw ScanInboxException.conflict(I18NConstants.ERROR_SUBMISSION_NOT_OPEN);
		}
	}

	/**
	 * Hands a complete scan to the application, or to whoever waits for the job it answers.
	 *
	 * <p>
	 * Must be called as the account the scan belongs to. Completing a completed scan again changes
	 * nothing.
	 * </p>
	 */
	public void complete(Person account, Submission submission) throws ScanInboxException {
		// One completion at a time: a second request waits and finds the scan completed.
		synchronized (submission) {
			if (submission.getState() == State.COMPLETED) {
				return;
			}
			if (submission.getState() != State.OPEN) {
				throw ScanInboxException.conflict(I18NConstants.ERROR_SUBMISSION_NOT_OPEN);
			}
			if (submission.getPageCount() == 0) {
				throw ScanInboxException.conflict(I18NConstants.ERROR_NO_PAGES);
			}
			int gap = submission.firstGap();
			if (gap >= 0) {
				throw ScanInboxException.conflict(I18NConstants.ERROR_PAGE_MISSING__NUMBER.fill(gap + 1));
			}
			boolean pdf = submission.hasPageOfType(PDF);
			if (pdf && (submission.getPageCount() > 1 || submission.getJob() != null)) {
				throw ScanInboxException.invalid(I18NConstants.ERROR_PDF_NOT_ALONE);
			}

			List<List<BinaryData>> sheets = submission.sheets();
			if (submission.getJob() != null) {
				ScanJob job = _jobs.get(submission.getJob());
				if (job == null || !job.deliver(sheets)) {
					submission.close(State.CANCELLED, null, null);
					throw ScanInboxException.conflict(I18NConstants.ERROR_JOB_NOT_OPEN);
				}
				submission.close(State.COMPLETED, null, null);
				return;
			}

			TLObject device = findDevice(account, submission.getDeviceId());
			if (device == null) {
				throw ScanInboxException.unknownDevice(I18NConstants.ERROR_NO_SUCH_DEVICE);
			}
			TLObject target = submission.getTarget() == null ? null : target(submission.getTarget());
			List<TLObject> stored;
			try {
				stored = store(sheets, target, submission.getTitle(), device);
			} catch (RuntimeException ex) {
				Logger.error("Storing the scan " + submission.getId() + " of '" + account.getName() + "' failed.",
					ex, ScanInboxService.class);
				String message = Resources.getInstance()
					.getString(I18NConstants.ERROR_STORING_FAILED__MSG.fill(messageOf(ex)));
				submission.close(State.FAILED, null, message);
				throw ScanInboxException.failed(I18NConstants.ERROR_STORING_FAILED__MSG.fill(messageOf(ex)));
			}
			List<Result> results = new ArrayList<>();
			for (TLObject object : stored) {
				results.add(new Result(externalId(object), label(object)));
			}
			submission.close(State.COMPLETED, results, null);
			processLater(account, stored, submission.getDeviceName());
		}
	}

	private List<TLObject> store(List<List<BinaryData>> sheets, TLObject target, String title, TLObject device) {
		QueryExecutor script = onCompleteScript();
		ResKey message = I18NConstants.TX_STORE_SCAN__DEVICE.fill(device.tValueByName("name"));
		try (Transaction tx = kb().beginTransaction(message)) {
			List<TLObject> result = objects(script.execute(sheets, target, title, device));
			tx.commit();
			return result;
		}
	}

	/**
	 * Does the work on a stored scan that takes time, after the device got its answer.
	 */
	private void processLater(Person account, List<TLObject> stored, String deviceName) {
		Config config = getConfig();
		if (config.getProcess() == null && config.getOnProcessed() == null) {
			return;
		}
		ScheduledExecutorService executor = _executor;
		if (executor == null) {
			return;
		}
		executor.execute(() -> {
			try {
				Object[] value = new Object[1];
				TLContextManager.inPersonContext(account, () -> {
					QueryExecutor process = processScript();
					value[0] = process == null ? null : process.execute(present(stored));
				});
				// Stored in a session of its own, which sees what a person changed in the object
				// while it was processed. A change in the very moment of storing fails; then again.
				for (int attempt = 1;; attempt++) {
					try {
						TLContextManager.inPersonContext(account, () -> storeProcessed(stored, value[0], deviceName));
						break;
					} catch (RuntimeException ex) {
						if (attempt == 3) {
							throw ex;
						}
					}
				}
			} catch (Throwable ex) {
				Logger.error("Processing a scan handed in by '" + deviceName + "' failed.", ex,
					ScanInboxService.class);
			}
		});
	}

	private void storeProcessed(List<TLObject> stored, Object value, String deviceName) {
		QueryExecutor onProcessed = onProcessedScript();
		if (onProcessed == null) {
			return;
		}
		try (Transaction tx = kb().beginTransaction(I18NConstants.TX_PROCESS_SCAN__DEVICE.fill(deviceName))) {
			onProcessed.execute(present(stored), value);
			tx.commit();
		}
	}

	/** Those of the given objects that were not deleted meanwhile. */
	private static List<TLObject> present(List<TLObject> objects) {
		List<TLObject> result = new ArrayList<>(objects.size());
		for (TLObject object : objects) {
			if (object.tValid()) {
				result.add(object);
			}
		}
		return result;
	}

	/**
	 * Drops an open scan. A job it answers fails as cancelled.
	 */
	public void cancel(Submission submission) {
		if (!submission.close(State.CANCELLED, null, null)) {
			return;
		}
		if (submission.getJob() != null) {
			ScanJob job = _jobs.get(submission.getJob());
			if (job != null) {
				job.fail(I18NConstants.ERROR_DEVICE_CANCELLED__NAME.fill(job.getDeviceName()));
			}
		}
	}

	private TLObject target(String id) throws ScanInboxException {
		for (TLObject target : targets()) {
			if (id.equals(externalId(target))) {
				return target;
			}
		}
		throw ScanInboxException.notFound(I18NConstants.ERROR_NO_SUCH_TARGET);
	}

	private static String messageOf(Throwable ex) {
		if (ex instanceof TopLogicException problem) {
			return Resources.getInstance().getString(problem.getErrorKey());
		}
		String message = ex.getMessage();
		return message == null ? ex.getClass().getSimpleName() : message;
	}

	// ---------------------------------------------------------------------------------------------
	// Jobs
	// ---------------------------------------------------------------------------------------------

	/**
	 * Asks a scanner of a device of the current user to scan, and waits for the pages.
	 *
	 * @param scanner
	 *        The <code>tl.scan.inbox:DeviceScanner</code> to scan with.
	 * @param feeder
	 *        Whether all sheets in the document feeder are scanned instead of the page on the glass
	 *        plate.
	 * @param duplex
	 *        Whether both sides of a sheet are scanned.
	 * @param resolution
	 *        The resolution in dots per inch.
	 * @param mode
	 *        <code>color</code>, <code>gray</code> or <code>lineart</code>.
	 * @return One entry for each sheet: the list of its pages.
	 * @throws TopLogicException
	 *         If the device does not fetch the job, cannot scan or takes too long.
	 */
	public List<List<BinaryData>> scan(Person account, TLObject scanner, boolean feeder, boolean duplex,
			int resolution, String mode) {
		Object scannerName = scanner.tValueByName("name");
		TLObject device = (TLObject) scanner.tValueByName("device");
		if (device == null) {
			throw new TopLogicException(I18NConstants.ERROR_SCANNER_WITHOUT_DEVICE__NAME.fill(scannerName));
		}
		if (!account.equals(device.tValueByName("owner"))) {
			throw new TopLogicException(I18NConstants.ERROR_SCANNER_OF_OTHER_ACCOUNT__NAME.fill(scannerName));
		}
		String deviceId = (String) device.tValueByName("deviceId");
		String deviceName = (String) device.tValueByName("name");
		Config config = getConfig();

		ScanJob job = new ScanJob("j-" + UUID.randomUUID(), account.getName(), deviceId, deviceName,
			(String) scanner.tValueByName("scannerId"), feeder ? ScanJob.SOURCE_FEEDER : ScanJob.SOURCE_PLATEN,
			duplex, resolution, mode);
		_jobs.put(job.getId(), job);
		DeviceChannel channel = channel(key(account.getName(), deviceId));
		synchronized (channel) {
			channel._waiting.add(job);
			channel.notifyAll();
		}
		try {
			if (!job.fetched().await(config.getJobFetchTimeout(), TimeUnit.MILLISECONDS)) {
				synchronized (channel) {
					channel._waiting.remove(job);
				}
				// The device may have fetched the job just now; then it goes on.
				if (job.getFetchedAt() == null) {
					throw new TopLogicException(I18NConstants.ERROR_DEVICE_NOT_THERE__NAME.fill(deviceName));
				}
			}
			return job.result().get(config.getJobTimeout(), TimeUnit.MILLISECONDS);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new TopLogicException(I18NConstants.ERROR_SCAN_INTERRUPTED, ex);
		} catch (TimeoutException ex) {
			throw new TopLogicException(I18NConstants.ERROR_DEVICE_TOO_SLOW__NAME_MINUTES.fill(deviceName,
				TimeUnit.MILLISECONDS.toMinutes(config.getJobTimeout())), ex);
		} catch (ExecutionException ex) {
			if (ex.getCause() instanceof ScanJobFailure failure) {
				throw new TopLogicException(failure.getReason(), ex);
			}
			throw new TopLogicException(I18NConstants.ERROR_DEVICE_FAILED__NAME_MSG.fill(deviceName, messageOf(ex)),
				ex);
		} finally {
			// Whatever ended the wait: nobody takes pages for this job any more.
			job.fail(I18NConstants.ERROR_SCAN_INTERRUPTED);
			_jobs.remove(job.getId());
		}
	}

	/**
	 * The jobs waiting for a device; they are the device's from now on.
	 *
	 * <p>
	 * Waits up to the given time for a job. Must not be called within an interaction of the
	 * application: the wait would hold it.
	 * </p>
	 *
	 * @param owner
	 *        The login name of the account the device belongs to.
	 * @param waitMillis
	 *        How long to wait for a job if none waits.
	 */
	public List<ScanJob> fetchJobs(String owner, String deviceId, long waitMillis) throws InterruptedException {
		DeviceChannel channel = channel(key(owner, deviceId));
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMillis);
		synchronized (channel) {
			channel._polling++;
			channel._lastPoll = Instant.now();
			try {
				while (true) {
					List<ScanJob> jobs = new ArrayList<>();
					for (ScanJob job; (job = channel._waiting.poll()) != null;) {
						if (job.fetch()) {
							jobs.add(job);
						}
					}
					long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
					if (!jobs.isEmpty() || remaining <= 0) {
						return jobs;
					}
					channel.wait(remaining);
				}
			} finally {
				channel._polling--;
				channel._lastPoll = Instant.now();
			}
		}
	}

	/**
	 * Notes that the device with the given identifier talked to the application.
	 *
	 * <p>
	 * Called without an interaction; stores the time at most every
	 * {@link #LAST_SEEN_GRANULARITY}.
	 * </p>
	 */
	public void seen(Person account, String deviceId) {
		ThreadContext.inSystemContext(ScanInboxService.class, () -> {
			TLObject device = findDevice(account, deviceId);
			Date now = new Date();
			if (device == null || !isStale(device, now.toInstant())) {
				return;
			}
			try (Transaction tx = kb().beginTransaction(I18NConstants.TX_DEVICE_SEEN)) {
				device.tUpdateByName("lastSeen", now);
				tx.commit();
			} catch (RuntimeException ex) {
				// Two requests of one device racing on the stamp: one of them wrote it.
				Logger.info("Could not record that the scan device '" + deviceId + "' was seen: " + ex.getMessage(),
					ScanInboxService.class);
			}
		});
	}

	/**
	 * Ends a job the device cannot do.
	 *
	 * @param message
	 *        What the device says about it, may be <code>null</code>.
	 */
	public void failJob(Person account, String jobId, String message) throws ScanInboxException {
		ScanJob job = job(account, jobId);
		ResKey reason = message == null || message.isBlank()
			? I18NConstants.ERROR_DEVICE_CANCELLED__NAME.fill(job.getDeviceName())
			: I18NConstants.ERROR_DEVICE_FAILED__NAME_MSG.fill(job.getDeviceName(), message.strip());
		// A job that failed already keeps its first reason; saying so again is no error.
		if (!job.fail(reason) && !job.isFailed()) {
			throw ScanInboxException.conflict(I18NConstants.ERROR_JOB_NOT_OPEN);
		}
		// Nobody takes the pages sent for the job so far.
		for (Submission submission : _submissions.values()) {
			if (jobId.equals(submission.getJob())) {
				submission.close(State.CANCELLED, null, null);
			}
		}
	}

	private ScanJob job(Person account, String jobId) throws ScanInboxException {
		ScanJob job = _jobs.get(jobId);
		if (job == null || !job.getOwner().equals(account.getName())) {
			throw ScanInboxException.notFound(I18NConstants.ERROR_NO_SUCH_JOB);
		}
		return job;
	}

	private DeviceChannel channel(String key) {
		return _channels.computeIfAbsent(key, any -> new DeviceChannel());
	}

	// ---------------------------------------------------------------------------------------------
	// Housekeeping
	// ---------------------------------------------------------------------------------------------

	/**
	 * Forgets the scans no device sent anything for within {@link Config#getSubmissionLifetime()}.
	 */
	void cleanUp() {
		try {
			Instant limit = Instant.now().minusMillis(getConfig().getSubmissionLifetime());
			for (Iterator<Submission> it = _submissions.values().iterator(); it.hasNext();) {
				Submission submission = it.next();
				if (submission.getTouched().isBefore(limit)) {
					cancel(submission);
					it.remove();
				}
			}
		} catch (RuntimeException ex) {
			Logger.error("Cleaning up the scan inbox failed.", ex, ScanInboxService.class);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Scripts
	// ---------------------------------------------------------------------------------------------

	// The scripts are compiled when they are first needed: the model they name must be loaded.

	private QueryExecutor targetsScript() {
		QueryExecutor result = _targets;
		if (result == null && getConfig().getTargets() != null) {
			_targets = result = QueryExecutor.compile(getConfig().getTargets());
		}
		return result;
	}

	private QueryExecutor onCompleteScript() {
		QueryExecutor result = _onComplete;
		if (result == null && getConfig().getOnComplete() != null) {
			_onComplete = result = QueryExecutor.compile(getConfig().getOnComplete());
		}
		return result;
	}

	private QueryExecutor processScript() {
		QueryExecutor result = _process;
		if (result == null && getConfig().getProcess() != null) {
			_process = result = QueryExecutor.compile(getConfig().getProcess());
		}
		return result;
	}

	private QueryExecutor onProcessedScript() {
		QueryExecutor result = _onProcessed;
		if (result == null && getConfig().getOnProcessed() != null) {
			_onProcessed = result = QueryExecutor.compile(getConfig().getOnProcessed());
		}
		return result;
	}

	/**
	 * Module of the {@link ScanInboxService}.
	 */
	public static final class Module extends TypedRuntimeModule<ScanInboxService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<ScanInboxService> getImplementation() {
			return ScanInboxService.class;
		}
	}

}
