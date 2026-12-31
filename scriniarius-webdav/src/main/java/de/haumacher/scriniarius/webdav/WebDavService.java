package de.haumacher.scriniarius.webdav;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.InteractionContext;
import com.top_logic.basic.Logger;
import com.top_logic.basic.TLID;
import com.top_logic.basic.col.TypedAnnotatable;
import com.top_logic.basic.col.TypedAnnotatable.Property;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.LongDefault;
import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.basic.io.binary.AbstractBinaryData;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.mime.MimeTypesModule;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.search.expr.ScriptAbort;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.service.openapi.server.authentication.Authenticator;
import com.top_logic.service.openapi.server.authentication.EndpointAuthentication;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentication;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentications;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.error.TopLogicSecurityException;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.webdav.TemporaryFiles.Content;
import de.haumacher.scriniarius.webdav.TemporaryFiles.Entry;
import de.haumacher.scriniarius.webdav.TemporaryFiles.Origin;
import de.haumacher.scriniarius.webdav.TemporaryFiles.Place;
import de.haumacher.scriniarius.webdav.TemporaryFiles.Vacancy;

/**
 * The tree of folders and files the WebDAV endpoint shows, described by scripts of the
 * application.
 *
 * <p>
 * A node of the tree is an object of the application, or a dictionary with the entries
 * <code>name</code> and <code>children</code> standing for a folder that is no object. A node
 * with content is a file, every other node a folder. The scripts run as the person the file
 * manager signed in as, with the rights of that person: an object the person may not read does
 * not appear.
 * </p>
 *
 * <p>
 * The names the scripts give are made fit for a file system: characters a file system refuses
 * are replaced, a file gets the extension of its content, and of several nodes of the same name in
 * a folder the oldest keeps the name and the others are counted: "Letter.pdf", "Letter (2).pdf".
 * In a folder that keeps its files (see {@link Config#getRoots()}), the newest one has the name: what a
 * file manager has just stored is what it finds there.
 * </p>
 *
 * <p>
 * What a file manager may change is described by scripts as well: {@link Config#getCreateFile()
 * create-file}, {@link Config#getWriteFile() write-file}, {@link Config#getCreateFolder()
 * create-folder}, {@link Config#getMove() move}, {@link Config#getCopy() copy} and
 * {@link Config#getDelete() delete}. Each runs in a transaction of its own, as the person the
 * file manager signed in as; a change without its script is refused, and so is one the script or
 * the access rights refuse. Work that takes time on a new file is not done here: the file manager
 * waits for the end of the script.
 * </p>
 *
 * <p>
 * The name a file manager gives a file is not the name the file keeps: the application names its
 * objects itself. For a while after a change, the service therefore finds the object under the
 * name the file manager used as well, since a file manager looks at a file it just wrote. An
 * empty file - what some file managers create before they send the content - is remembered for a
 * while without telling the application.
 * </p>
 *
 * <p>
 * Programs save a file in several steps: they store a temporary file, rename or delete the old one,
 * and move the new one in its place. The application is told only of the last of these, as new content
 * for the object it has: a file with the name of a temporary one or of a backup is held for the account
 * that stored it, see <code>TemporaryFiles</code>, and an object renamed to such a name stays as it is.
 * An object deleted while the account has such files in the folder is deleted a minute later, unless
 * something is stored under its name. All of this is forgotten with a restart.
 * </p>
 *
 * <p>
 * While the application is in the maintenance window, nothing is served and nothing changed: the client is told to
 * try again.
 * </p>
 */
@ServiceDependencies({
	// Active as long as this service: when both are stopped in the maintenance window, nothing is stored in between.
	MaintenanceWindowManager.Module.class,
	ModelService.Module.class,
	PersistencyLayer.Module.class,
	AccessTokenPermissions.Module.class,
	MimeTypesModule.Module.class,
})
@Label("File access (WebDAV)")
public class WebDavService extends ConfiguredManagedClass<WebDavService.Config> {

	/** Context-relative path of the endpoint. */
	public static final String ENDPOINT = "/dav";

	/** Name of the access token permission that allows to read the files. */
	public static final String READ_PERMISSION = "webdav:read";

	/** Name of the access token permission that allows to change the files; it includes reading. */
	public static final String WRITE_PERMISSION = "webdav:write";

	/** How long an empty file a file manager created is remembered, in milliseconds. */
	private static final long PLACEHOLDER_TIME = 10 * 60 * 1000L;

	/** How long an object is found under the name a file manager gave it, in milliseconds. */
	private static final long ALIAS_TIME = 30 * 60 * 1000L;

	/** How many empty files are remembered for an account. */
	private static final int MAX_PLACEHOLDERS = 1000;

	/** How long the shutdown waits for a deletion that is running, in seconds. */
	private static final int SHUTDOWN_SECONDS = 60;

	private static final Property<Listings> LISTINGS = TypedAnnotatable.property(Listings.class, "webdavListings");

	/** What stands for an empty file the application does not know of. */
	private static final Object PLACEHOLDER = new Object();

	/**
	 * Names a file manager asks for on its own account in every folder. They are answered as not
	 * there without asking a script.
	 */
	private static final Set<String> PROBES = Set.of("desktop.ini", "thumbs.db", "folder.jpg", "folder.gif",
		"autorun.inf");

	/** The extension of a file name: up to 16 letters and digits after the last dot, which is not the first character. */
	private static final Pattern EXTENSION = Pattern.compile("(?<=.)\\.[A-Za-z0-9]{1,16}$");

	/** Names that stand for devices on Windows, with every extension. */
	private static final Pattern RESERVED =
		Pattern.compile("(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?", Pattern.CASE_INSENSITIVE);

	/** The messages with which a script stops at something the current user has no right to. */
	private static final Set<ResKey> ACCESS_DENIED = Set.of(
		com.top_logic.model.search.expr.I18NConstants.CREATE_PERMISSION_DENIED__TYPE.fill(null).plain(),
		com.top_logic.model.search.expr.I18NConstants.WRITE_PERMISSION_DENIED__OBJECT_ATTRIBUTE.fill(null, null).plain(),
		com.top_logic.model.security.I18NConstants.ERROR_TARGET_NOT_DISCOVERABLE__OBJECT_ATTRIBUTE.fill(null, null).plain());

	/**
	 * Configuration options for {@link WebDavService}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<WebDavService>, ServerAuthentications {

		/** @see #getRoots() */
		String ROOTS = "roots";

		/** @see #getChildren() */
		String CHILDREN = "children";

		/** @see #getNodeName() */
		String NODE_NAME = "node-name";

		/** @see #getContent() */
		String CONTENT = "content";

		/** @see #getModified() */
		String MODIFIED = "modified";

		/**
		 * The ways a file manager proves which account it acts for, by a name of its own each.
		 * Without an entry, the endpoint serves nobody.
		 */
		@Override
		Map<String, ServerAuthentication.Config<?>> getAuthentications();

		/**
		 * What the top folder contains: a TL-Script expression without parameters resulting in a
		 * list of nodes. A node is an object, or a dictionary
		 * <code>{"name": ..., "children": [...]}</code> for a folder that is no object. Without
		 * the entry <code>"children"</code>, {@link #getChildren()} is asked for them. Such a
		 * folder may have an <code>"id"</code>: it is found under that as well as under its name,
		 * so that an address with the id keeps working where the name is in the language of the
		 * user. With the entry <code>"hidden": true</code>, the folder is found under its address,
		 * but not shown in the folder it is in. With the entry <code>"keeps-files": true</code>, no file
		 * in the folder ever gets new content: whatever is stored under a name that is there goes to
		 * {@link #getCreateFile()} as another file, in whatever steps a program saves it. That is for a
		 * folder files are put into to be taken from there, where the same name says nothing. Without the
		 * expression, the top folder is empty.
		 */
		@Name(ROOTS)
		Expr getRoots();

		/**
		 * What a folder contains: a TL-Script function <code>node -&gt; ...</code> resulting in
		 * the list of nodes in the folder that is the given object or dictionary. Not asked for a
		 * dictionary that brings its children along, and not for a file.
		 */
		@Name(CHILDREN)
		Expr getChildren();

		/**
		 * How a node is called: a TL-Script function <code>node -&gt; ...</code> resulting in the
		 * name of the given object as a text. Without it, and for an object it has no name for,
		 * the label of the object is its name. The extension of a file need not be part of the
		 * name.
		 */
		@Name(NODE_NAME)
		Expr getNodeName();

		/**
		 * What a file contains: a TL-Script function <code>node -&gt; ...</code> resulting in the
		 * binary content of the given object, or <code>null</code> for an object that is a
		 * folder.
		 */
		@Name(CONTENT)
		Expr getContent();

		/**
		 * The version of the content of a file: a TL-Script function <code>node -&gt; ...</code>
		 * resulting in a text that is another one whenever the content is another one, and stays the
		 * same as long as the content does. By it, a program that saves a file notices that
		 * somebody else has saved it meanwhile. Without it, and for a node it results in
		 * <code>null</code> for, every change of the object counts as a change of the file.
		 */
		@Name("content-version")
		Expr getContentVersion();

		/**
		 * When the content of a file was last changed: a TL-Script function <code>node -&gt; ...</code>
		 * resulting in the time for the given object. A file manager compares it to find out
		 * whether a file has changed. Without it, the last change of the object is taken. That one moves
		 * whenever the history of the application is compacted, and all older files look changed.
		 */
		@Name(MODIFIED)
		Expr getModified();

		/**
		 * What becomes of a file put into a folder: a TL-Script function
		 * <code>folder -&gt; name -&gt; content -&gt; byUser -&gt; ...</code> getting the folder
		 * (an object, a dictionary of {@link #getRoots()}, or <code>null</code> for the top
		 * folder), the name the file manager gave the file, its binary content, and whether the
		 * current user puts it there: <code>false</code> for a file that something else than a user
		 * has delivered. It results in the object that now is the file. Without it, no file can be
		 * added.
		 */
		@Name("create-file")
		Expr getCreateFile();

		/**
		 * What becomes of new content for a file: a TL-Script function
		 * <code>node -&gt; content -&gt; ...</code>. Without it, no file can be overwritten.
		 */
		@Name("write-file")
		Expr getWriteFile();

		/**
		 * What becomes of a new folder: a TL-Script function
		 * <code>folder -&gt; name -&gt; ...</code> getting the folder it is created in and its
		 * name, resulting in the object that now is the folder. Without it, no folder can be
		 * created.
		 */
		@Name("create-folder")
		Expr getCreateFolder();

		/**
		 * What becomes of moving or renaming: a TL-Script function
		 * <code>node -&gt; source -&gt; target -&gt; name -&gt; ...</code> getting the object
		 * moved, the folder it is taken from, the folder it is put into (the same for a mere
		 * renaming) and its new name without extension, <code>null</code> if the name stays.
		 * Without it, nothing can be moved or renamed.
		 */
		@Name("move")
		Expr getMove();

		/**
		 * What becomes of copying: a TL-Script function
		 * <code>node -&gt; target -&gt; ...</code> getting the object copied and the folder the
		 * copy is put into. Without it, nothing can be copied.
		 */
		@Name("copy")
		Expr getCopy();

		/**
		 * What becomes of deleting: a TL-Script function <code>node -&gt; folder -&gt; ...</code>
		 * getting the object and the folder it is deleted in. Without it, nothing can be
		 * deleted.
		 */
		@Name("delete")
		Expr getDelete();

		/**
		 * The size in bytes up to which a file is taken.
		 */
		@Name("max-file-size")
		@LongDefault(100 * 1024 * 1024)
		long getMaxFileSize();

	}

	/**
	 * A change the endpoint refuses.
	 */
	public static final class Refusal extends RuntimeException {

		private final int _status;

		private final ResKey _reason;

		private final boolean _decision;

		/**
		 * Creates a {@link Refusal}.
		 *
		 * @param status
		 *        The HTTP status that tells the file manager.
		 * @param reason
		 *        The reason for a person.
		 */
		public Refusal(int status, ResKey reason) {
			this(status, reason, true, null);
		}

		Refusal(int status, ResKey reason, boolean decision, Throwable cause) {
			super(reason.toString(), cause);
			_status = status;
			_reason = reason;
			_decision = decision;
		}

		/**
		 * Whether the application or the access rights are known to have decided against the change,
		 * so that trying it again is of no use. Otherwise a failure may be behind it that passes.
		 */
		public boolean isDecision() {
			return _decision;
		}

		/** The HTTP status that tells the file manager. */
		public int getStatus() {
			return _status;
		}

		/** The reason for a person. */
		public ResKey getReason() {
			return _reason;
		}
	}

	/** What the scripts gave for the folders an interaction has looked into, by path and account, as of a revision. */
	private record Listings(long revision, Map<List<String>, List<Node>> nodes) {
		// Pure data.
	}

	private record Alias(TLID object, long since) {
		// Pure data.
	}

	/**
	 * What a request names: a name in a folder, and what is there for the current user.
	 *
	 * @param folder
	 *        The folder, <code>null</code> if there is none, and for the top folder itself.
	 * @param node
	 *        What is there, <code>null</code> if there is nothing.
	 * @param vacancy
	 *        Whether the user has renamed or deleted the file of this name, to put another one in its
	 *        place; <code>null</code> otherwise.
	 * @param vacated
	 *        That file.
	 * @param lockKey
	 *        What a lock belongs to.
	 */
	record Target(List<String> path, Node folder, Node node, Vacancy vacancy, Node vacated, String lockKey) {

		String name() {
			return path.isEmpty() ? "" : path.get(path.size() - 1);
		}

		/** Whether there is something else than an empty file the client has created itself. */
		boolean isPresent() {
			return node != null && !node.isPlaceholder();
		}

		/** The temporary file that is there, <code>null</code> if there is none. */
		Entry temporary() {
			return node == null ? null : node.temporary();
		}
	}

	/**
	 * A folder or file of the tree.
	 */
	public static final class Node {

		private final Object _model;

		private final String _name;

		private final BinaryData _content;

		private final Date _contentChanged;

		private final List<String> _path;

		private final String _key;

		private final Supplier<String> _contentVersion;

		Node(Object model, String name, BinaryData content, Date contentChanged, List<String> path, String key,
				Supplier<String> contentVersion) {
			_model = model;
			_name = name;
			_content = content;
			_contentChanged = contentChanged;
			_path = path;
			_key = key;
			_contentVersion = contentVersion;
		}

		/**
		 * What tells the node from others, whatever its name is: an object is the same in all folders
		 * and for all users.
		 */
		String getKey() {
			return _key;
		}

		/** The temporary file the node is, <code>null</code> if it is something else. */
		Entry temporary() {
			return _model instanceof Entry entry ? entry : null;
		}

		/** The names of the folders above the node and of the node itself; empty for the top folder. */
		public List<String> getPath() {
			return _path;
		}

		/** Whether the node is an empty file that a client has created and the application does not know of. */
		public boolean isPlaceholder() {
			return _model == PLACEHOLDER;
		}

		/** What the scripts get for the node: its object or dictionary, <code>null</code> for the top folder. */
		Object scriptValue() {
			return _model == PLACEHOLDER || _model instanceof Entry ? null : _model;
		}

		/** The object or dictionary the node stands for, <code>null</code> for the top folder. */
		public Object getModel() {
			return _model;
		}

		/** The name of the node in its folder; empty for the top folder. */
		public String getName() {
			return _name;
		}

		/** Whether the node is a folder. */
		public boolean isFolder() {
			return _content == null;
		}

		/** Whether no file in the folder ever gets new content, see {@link Config#getRoots()}. */
		boolean keepsFiles() {
			return _model instanceof Map<?, ?> dictionary && Boolean.TRUE.equals(dictionary.get("keeps-files"));
		}

		/** The content of a file, <code>null</code> for a folder. */
		public BinaryData getContent() {
			return _content;
		}

		/**
		 * When the content of the node was last changed as the application says, else when its object was,
		 * <code>null</code> if that is not known.
		 */
		public Date getModified() {
			if (_contentChanged != null) {
				return _contentChanged;
			}
			if (_model instanceof TLObject object && !object.tTransient()) {
				return new Date(HistoryUtils.getLastUpdate(object.tHandle()).getDate());
			}
			return _model instanceof Entry entry ? new Date(entry.stored()) : null;
		}

		/**
		 * A value that changes with the content of a file, see {@link Config#getContentVersion()};
		 * where that says nothing, whenever {@link #getModified()} changes. <code>null</code> if there
		 * is none.
		 */
		public String getVersion() {
			String version = _contentVersion.get();
			if (_model instanceof TLObject object && !object.tTransient()) {
				return IdentifierUtil.toExternalForm(object.tIdLocal()) + '-'
					+ (version != null ? version
						: String.valueOf(_contentChanged == null ? object.tHandle().getLastUpdate() : _contentChanged.getTime()));
			}
			return version;
		}
	}

	private Authenticator _authenticator;

	private volatile QueryExecutor _roots;

	private volatile QueryExecutor _children;

	private volatile QueryExecutor _name;

	private volatile QueryExecutor _content;

	private volatile QueryExecutor _contentVersion;

	private volatile QueryExecutor _modified;

	private final Map<String, QueryExecutor> _changes = new ConcurrentHashMap<>();

	/** The empty files file managers created, with the time of their creation. */
	private final Map<Place, Long> _placeholders = new ConcurrentHashMap<>();

	/** The objects found under a name a file manager gave them. */
	private final Map<Place, Alias> _aliases = new ConcurrentHashMap<>();

	private volatile InstantSource _clock = InstantSource.system();

	private final Locks _locks = new Locks(this::now);

	private TemporaryFiles _files;

	/**
	 * What keeps two requests from changing the same thing at the same time. Each key shares one of
	 * them with others, see {@link #hold(Collection)}.
	 */
	private final ReentrantLock[] _exclusive = Stream.generate(ReentrantLock::new).limit(64).toArray(ReentrantLock[]::new);

	private ScheduledExecutorService _cleaner;

	/**
	 * Creates a {@link WebDavService} from configuration.
	 */
	public WebDavService(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		_authenticator = EndpointAuthentication.build(ENDPOINT + "/*", getConfig().getAuthentications(), List.of());
		_files = new TemporaryFiles(this::now);
		_cleaner = Executors.newSingleThreadScheduledExecutor(task -> {
			Thread thread = new Thread(task, "webdav-cleaner");
			thread.setDaemon(true);
			return thread;
		});
		_cleaner.scheduleWithFixedDelay(this::expire, 1, 1, TimeUnit.SECONDS);
	}

	@Override
	protected void shutDown() {
		// Not interrupted: it may be deleting an object, and an interrupt closes the files an embedded
		// database has open.
		_cleaner.shutdown();
		try {
			if (!_cleaner.awaitTermination(SHUTDOWN_SECONDS, TimeUnit.SECONDS)) {
				Logger.warn("The file access is still deleting something.", WebDavService.class);
			}
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		_files.clear();
		_placeholders.clear();
		_aliases.clear();
		super.shutDown();
	}

	/** The time in milliseconds. */
	long now() {
		return _clock.millis();
	}

	/** Sets where the time comes from, for tests. */
	void setClock(InstantSource clock) {
		_clock = clock;
	}

	/**
	 * Whether the application configured anything a file manager may change.
	 */
	public boolean isWritable() {
		Config config = getConfig();
		return config.getCreateFile() != null || config.getWriteFile() != null || config.getCreateFolder() != null
			|| config.getMove() != null || config.getCopy() != null || config.getDelete() != null;
	}

	/**
	 * The running service, <code>null</code> if the file access is switched off.
	 */
	public static WebDavService getInstance() {
		Module module = Module.INSTANCE;
		return module.isActive() ? module.getImplementationInstance() : null;
	}

	/**
	 * Resolves the credential of a request to an account, see {@link Config#getAuthentications()}.
	 */
	public Authenticator getAuthenticator() {
		return _authenticator;
	}

	// ---------------------------------------------------------------------------------------------
	// The tree
	// ---------------------------------------------------------------------------------------------

	/**
	 * The top folder.
	 */
	public Node root() {
		return new Node(null, "", null, null, List.of(), "", () -> null);
	}

	/**
	 * The node at the given path below the top folder, <code>null</code> if there is none for the
	 * current user.
	 *
	 * @param path
	 *        The names of the folders to walk through and of the node itself.
	 */
	public Node resolve(List<String> path) {
		Node node = root();
		for (String name : path) {
			node = node.isFolder() ? child(node, name) : null;
			if (node == null) {
				return null;
			}
		}
		return node;
	}

	private Node child(Node folder, String name) {
		if (isDropped(name)) {
			return null;
		}
		Place place = place(folder, name);
		Entry entry = _files.use(place);
		if (entry != null) {
			return temporary(folder, entry);
		}
		if (isHiddenName(name)) {
			// Nothing of the application is called like this.
			return placeholder(folder, place);
		}

		List<Vacancy> vacancies = _files.vacancies(place.account(), folder.getKey());
		boolean vacant = vacancies.stream().anyMatch(vacancy -> vacancy.name().equals(name));
		List<Node> children = scriptChildren(folder);
		children.removeIf(child -> isVacated(vacancies, child));
		if (!vacant) {
			for (Node child : children) {
				if (child.getName().equals(name)) {
					return child;
				}
			}
		}
		Node placeholder = placeholder(folder, place);
		if (placeholder != null || vacant) {
			return placeholder;
		}

		// The name a file manager gave an object that the application calls differently.
		Alias alias = alias(place);
		if (alias != null) {
			for (Node child : children) {
				if (child.getModel() instanceof TLObject object && alias.object().equals(object.tIdLocal())) {
					return node(folder, object, name, child.getContent());
				}
			}
		}
		// A folder that is no object is found under its "id" as well, which stays the same where its
		// name is in the language of the user.
		for (Node child : children) {
			if (child.getModel() instanceof Map<?, ?> dictionary && name.equals(dictionary.get("id"))) {
				return node(folder, dictionary, name, null);
			}
		}
		return null;
	}

	private static boolean isVacated(List<Vacancy> vacancies, Node child) {
		return vacancies.stream().anyMatch(vacancy -> vacancy.object().equals(child.getKey()));
	}

	private Node node(Node folder, Object model, String name, BinaryData content) {
		String key = model instanceof TLObject object && !object.tTransient()
			? '#' + IdentifierUtil.toExternalForm(object.tIdLocal())
			: folder.getKey() + '/' + (model instanceof Map<?, ?> dictionary && dictionary.get("id") != null ? dictionary.get("id") : name);
		return new Node(model, name, content, content == null ? null : modified(model), append(folder.getPath(), name), key,
			() -> contentVersion(model));
	}

	private Node placeholder(Node folder, Place place) {
		Long created = _placeholders.get(place);
		if (created == null || now() - created.longValue() > PLACEHOLDER_TIME) {
			return null;
		}
		return new Node(PLACEHOLDER, place.name(),
			BinaryDataFactory.createBinaryData(new byte[0], "application/octet-stream", place.name()), null,
			append(folder.getPath(), place.name()), nameKey(place), () -> "empty-" + created);
	}

	private static Node temporary(Node folder, Entry entry) {
		String name = entry.place().name();
		return new Node(entry, name,
			BinaryDataFactory.createBinaryData(entry.content().file().toFile(), contentType(name), name), null,
			append(folder.getPath(), name), temporaryKey(entry.place()), entry::version);
	}

	/** The key of a name that is not there: the same for all users, except for a temporary file. */
	private static String nameKey(Place place) {
		return isTemporary(place.name()) ? temporaryKey(place) : place.folder() + '/' + place.name();
	}

	private static String temporaryKey(Place place) {
		return '~' + place.account() + '\n' + place.folder() + '/' + place.name();
	}

	/** The content type the name of a file tells. */
	static String contentType(String name) {
		String type = MimeTypesModule.getInstance().getMimeType(name);
		return type == null || type.isEmpty() ? "application/octet-stream" : type;
	}

	/** What a request with the given path is about. */
	Target target(List<String> path) {
		if (path.isEmpty()) {
			return new Target(path, null, root(), null, null, "");
		}
		Node folder = resolve(path.subList(0, path.size() - 1));
		String name = path.get(path.size() - 1);
		if (folder == null || !folder.isFolder()) {
			return new Target(path, null, null, null, null, "/" + String.join("/", path));
		}
		Place place = place(folder, name);
		Node node = child(folder, name);
		if (node == null || node.isPlaceholder()) {
			List<Vacancy> vacancies = _files.vacancies(place.account(), folder.getKey());
			if (!vacancies.isEmpty()) {
				List<Node> children = scriptChildren(folder);
				for (Vacancy vacancy : vacancies) {
					Node child = children.stream().filter(other -> other.getKey().equals(vacancy.object())).findFirst().orElse(null);
					if (child == null) {
						// The application has deleted it or put it elsewhere.
						_files.forget(vacancy);
					} else if (vacancy.name().equals(name) || child.getName().equals(name)) {
						return new Target(path, folder, node, vacancy, node(folder, child.getModel(), name, child.getContent()),
							child.getKey());
					}
				}
			}
		}
		return new Target(path, folder, node, null, null, node == null ? nameKey(place) : node.getKey());
	}

	/**
	 * The folder at the given path for the current user.
	 *
	 * @param path
	 *        The names or, better, the <code>"id"</code>s of the folders from the top folder down,
	 *        separated by <code>/</code>.
	 * @throws IllegalStateException
	 *         If there is no such folder for the user.
	 */
	public Node folder(String path) {
		Node result = resolve(Arrays.stream(path.split("/")).filter(name -> !name.isEmpty()).toList());
		if (result == null || !result.isFolder()) {
			throw new IllegalStateException("The file access has no folder '" + path + "' for the account.");
		}
		return result;
	}

	/**
	 * Whether a file manager asks for the name on its own account: a hidden file, a file of the
	 * desktop.
	 */
	public static boolean isProbe(String name) {
		return isHiddenName(name) || isDropped(name);
	}

	private static boolean isHiddenName(String name) {
		return name.startsWith(".") || name.startsWith("~");
	}

	/** Whether a file of the name is one of the desktop, which is taken and dropped. */
	static boolean isDropped(String name) {
		return name.startsWith("._") || name.equals(".DS_Store") || PROBES.contains(name.toLowerCase(Locale.ROOT));
	}

	/** Whether a file of the name is one a program only needs while it saves. */
	static boolean isTemporary(String name) {
		return !isDropped(name) && (isHiddenName(name) || name.toLowerCase(Locale.ROOT).endsWith(".tmp"));
	}

	/**
	 * Whether a folder can have exactly the given name on every system a file manager runs on.
	 */
	public static boolean isFolderName(String name) {
		return !isProbe(name) && !RESERVED.matcher(name).matches() && fileName(name, null).equals(name);
	}

	/**
	 * The nodes a file manager shows in the given folder, in the order the scripts give them.
	 */
	public List<Node> children(Node folder) {
		return allChildren(folder).stream().filter(node -> !isHidden(node)).toList();
	}

	private static boolean isHidden(Node node) {
		return node.getModel() instanceof Map<?, ?> dictionary && Boolean.TRUE.equals(dictionary.get("hidden"));
	}

	/** The nodes in the given folder for the current user, with those found under their address only. */
	private List<Node> allChildren(Node folder) {
		List<Node> result = scriptChildren(folder);
		String account = accountKey();
		List<Vacancy> vacancies = _files.vacancies(account, folder.getKey());
		result.removeIf(child -> isVacated(vacancies, child));
		List<Entry> entries = _files.list(account, folder.getKey());
		result.removeIf(child -> entries.stream().anyMatch(entry -> entry.place().name().equals(child.getName())));
		entries.forEach(entry -> result.add(temporary(folder, entry)));
		for (Place place : _placeholders.keySet()) {
			if (place.account().equals(account) && place.folder().equals(folder.getKey())
				&& result.stream().noneMatch(node -> node.getName().equals(place.name()))) {
				Node placeholder = placeholder(folder, place);
				if (placeholder != null) {
					result.add(placeholder);
				}
			}
		}
		return result;
	}

	/**
	 * The nodes the scripts of the application give for the given folder, as a list of its own for each caller.
	 *
	 * <p>
	 * One request looks into the same folder several times, and the scripts are asked for every file in it. Within an interaction,
	 * they are asked again only when something was committed since.
	 * </p>
	 */
	private List<Node> scriptChildren(Node folder) {
		InteractionContext interaction = ThreadContextManager.getInteraction();
		if (interaction == null) {
			return askChildren(folder);
		}
		long revision = HistoryUtils.getSessionRevision().getCommitNumber();
		Listings listings = interaction.get(LISTINGS);
		if (listings == null || listings.revision() != revision) {
			listings = new Listings(revision, new HashMap<>());
			interaction.set(LISTINGS, listings);
		}
		List<String> key = append(folder.getPath(), accountKey());
		List<Node> known = listings.nodes().get(key);
		if (known == null) {
			known = askChildren(folder);
			listings.nodes().put(key, known);
		}
		return new ArrayList<>(known);
	}

	private List<Node> askChildren(Node folder) {
		Object model = folder.getModel();
		Object value;
		if (model == null) {
			QueryExecutor script = rootsScript();
			value = script == null ? null : script.execute();
		} else if (model instanceof Map<?, ?> dictionary && dictionary.containsKey("children")) {
			value = dictionary.get("children");
		} else {
			QueryExecutor script = childrenScript();
			value = script == null ? null : script.execute(model);
		}

		List<Object> models = new ArrayList<>();
		if (value instanceof Collection<?> collection) {
			for (Object element : collection) {
				if (element != null) {
					models.add(element);
				}
			}
		} else if (value != null) {
			models.add(value);
		}

		List<String> names = new ArrayList<>(models.size());
		List<BinaryData> contents = new ArrayList<>(models.size());
		Map<String, Integer> uses = new HashMap<>();
		for (Object child : models) {
			BinaryData content = contentOf(child);
			String name = fileName(nameOf(child), content);
			names.add(name);
			contents.add(content);
			uses.merge(name.toLowerCase(Locale.ROOT), Integer.valueOf(1), Integer::sum);
		}

		// Of several nodes of the same name the oldest keeps it, the others are counted: "(2)",
		// "(3)". Names differing only in case are the same file to Windows and macOS. Where files are
		// kept, the newest has the name, and one more changes only the name of the newest before.
		Map<String, List<Integer>> sameName = new HashMap<>();
		for (int n = 0; n < models.size(); n++) {
			String key = names.get(n).toLowerCase(Locale.ROOT);
			if (uses.get(key).intValue() > 1) {
				sameName.computeIfAbsent(key, any -> new ArrayList<>()).add(Integer.valueOf(n));
			}
		}
		for (List<Integer> group : sameName.values()) {
			group.sort(Comparator.comparing((Integer n) -> age(models.get(n.intValue())),
				Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(Comparator.naturalOrder()));
			if (folder.keepsFiles()) {
				Collections.rotate(group, 1);
			}
			for (int position = 1; position < group.size(); position++) {
				int n = group.get(position).intValue();
				names.set(n, withSuffix(names.get(n), String.valueOf(position + 1), contents.get(n) != null));
			}
		}

		List<Node> result = new ArrayList<>(models.size());
		for (int n = 0; n < models.size(); n++) {
			result.add(node(folder, models.get(n), names.get(n), contents.get(n)));
		}
		return result;
	}

	private static List<String> append(List<String> path, String name) {
		List<String> result = new ArrayList<>(path.size() + 1);
		result.addAll(path);
		result.add(name);
		return result;
	}

	/** The current user, as part of a {@link Place}. */
	static String accountKey() {
		Person account = TLContext.currentUser();
		return account == null ? "" : IdentifierUtil.toExternalForm(account.tIdLocal());
	}

	static Place place(Node folder, String name) {
		return new Place(accountKey(), folder.getKey(), name);
	}

	private Alias alias(Place place) {
		Alias alias = _aliases.get(place);
		if (alias != null && now() - alias.since() > ALIAS_TIME) {
			_aliases.remove(place);
			return null;
		}
		return alias;
	}

	private void remember(Place place, Object object) {
		if (object instanceof TLObject node && !node.tTransient()) {
			_aliases.put(place, new Alias(node.tIdLocal(), now()));
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Changes
	// ---------------------------------------------------------------------------------------------

	/**
	 * Remembers an empty file in a folder, without telling the application.
	 */
	public void createPlaceholder(Node folder, String name) {
		Place place = place(folder, name);
		if (_placeholders.keySet().stream().filter(other -> other.account().equals(place.account())).count() >= MAX_PLACEHOLDERS) {
			throw new Refusal(WebDavServlet.SC_INSUFFICIENT_STORAGE, I18NConstants.ERROR_TOO_MANY);
		}
		_placeholders.put(place, Long.valueOf(now()));
	}

	/**
	 * Forgets the empty file in a folder, if there is one.
	 */
	public void removePlaceholder(Node folder, String name) {
		_placeholders.remove(place(folder, name));
	}

	/**
	 * Puts a file into a folder.
	 *
	 * @param folder
	 *        The folder.
	 * @param name
	 *        The name the file manager gave the file.
	 * @param content
	 *        The content of the file.
	 * @return The new file, or the one that was there with the same content if the application keeps
	 *         only one.
	 */
	public Node createFile(Node folder, String name, BinaryData content) {
		Object created = addFile(folder, name, content, true, I18NConstants.TX_CREATE_FILE__NAME.fill(name));
		Node result = node(folder, created, name, content);
		stored(folder, name, result);
		return result;
	}

	/**
	 * Puts a file into a folder that {@link Node#keepsFiles() keeps its files}, beside the one that has or
	 * had its name. That one stays, also if the program has put it aside.
	 *
	 * @return See {@link #createFile(Node, String, BinaryData)}.
	 */
	Node createBeside(Target target, BinaryData content) {
		Node result = createFile(target.folder(), target.name(), content);
		if (target.vacancy() != null) {
			_files.forget(target.vacancy());
		}
		// The program goes on with the file it has stored.
		_locks.transfer(target.lockKey(), result.getKey());
		return result;
	}

	/** Has an object found under the name a file was just stored under. */
	private void stored(Node folder, String name, Node file) {
		Place place = place(folder, name);
		_locks.transfer(nameKey(place), file.getKey());
		_placeholders.remove(place);
		_files.vacancies(place.account(), folder.getKey()).stream()
			.filter(vacancy -> vacancy.object().equals(file.getKey())).forEach(_files::forget);
		remember(place, file.getModel());
	}

	/**
	 * Puts a file that does not come from a file manager into a folder.
	 *
	 * <p>
	 * Other than after {@link #createFile(Node, String, BinaryData)}, the new object is not found
	 * under the given name: a file of the same name that a file manager stores next is another one
	 * and must not overwrite it.
	 * </p>
	 *
	 * @param folder
	 *        The folder.
	 * @param name
	 *        The name of the file.
	 * @param content
	 *        The content of the file.
	 * @param byUser
	 *        Whether the current user puts the file there, <code>false</code> for a file no user
	 *        stands behind.
	 * @param message
	 *        The commit message.
	 * @return What the application created for the file.
	 * @throws Refusal
	 *         If the file is refused, see {@link Refusal#isDecision()}.
	 */
	public Object addFile(Node folder, String name, BinaryData content, boolean byUser, ResKey message) {
		return change("create-file", getConfig().getCreateFile(), message, folder.scriptValue(), name, content,
			Boolean.valueOf(byUser));
	}

	/**
	 * Gives a file new content.
	 */
	public void writeFile(Node file, BinaryData content) {
		change("write-file", getConfig().getWriteFile(), I18NConstants.TX_WRITE_FILE__NAME.fill(file.getName()),
			file.scriptValue(), content);
	}

	/**
	 * Creates a folder in a folder.
	 */
	public void createFolder(Node folder, String name) {
		Object created = change("create-folder", getConfig().getCreateFolder(),
			I18NConstants.TX_CREATE_FOLDER__NAME.fill(name), folder.scriptValue(), name);
		remember(place(folder, name), created);
	}

	/**
	 * Moves a node into a folder, renames it, or both.
	 *
	 * @param node
	 *        The node.
	 * @param source
	 *        The folder the node is in.
	 * @param target
	 *        The folder the node is put into; the same folder for a mere renaming.
	 * @param name
	 *        The name the file manager gives the node in the target folder.
	 */
	public void move(Node node, Node source, Node target, String name) {
		if (node.isPlaceholder()) {
			_locks.release(node.getKey());
			removePlaceholder(source, node.getName());
			createPlaceholder(target, name);
			return;
		}
		move(node, source, target, name, false);
		stored(target, name, node);
	}

	private void move(Node node, Node source, Node target, String name, boolean tryOnly) {
		String bare = withoutExtension(name, node.getContent());
		boolean renamed = !bare.equals(withoutExtension(node.getName(), node.getContent()));
		run(tryOnly, "move", getConfig().getMove(), I18NConstants.TX_MOVE__NAME.fill(node.getName()),
			node.scriptValue(), source.scriptValue(), target.scriptValue(), renamed ? bare : null);
	}

	/**
	 * Copies a node into a folder.
	 */
	public void copy(Node node, Node target, String name) {
		change("copy", getConfig().getCopy(), I18NConstants.TX_COPY__NAME.fill(node.getName()), node.scriptValue(),
			target.scriptValue());
		stored(target, name, node);
	}

	/**
	 * Deletes a node in a folder.
	 */
	public void delete(Node node, Node folder) {
		if (node.isPlaceholder()) {
			_locks.release(node.getKey());
			removePlaceholder(folder, node.getName());
			return;
		}
		delete(node, folder, false);
	}

	private void delete(Node node, Node folder, boolean tryOnly) {
		run(tryOnly, "delete", getConfig().getDelete(), I18NConstants.TX_DELETE__NAME.fill(node.getName()),
			node.scriptValue(), folder.scriptValue());
	}

	private Object change(String name, Expr script, ResKey message, Object... arguments) {
		return run(false, name, script, message, arguments);
	}

	/**
	 * Runs a script in a transaction.
	 *
	 * @param tryOnly
	 *        Whether to take everything back, so that only a refusal is left.
	 */
	private Object run(boolean tryOnly, String name, Expr script, ResKey message, Object... arguments) {
		if (script == null || arguments[0] == null && !"create-file".equals(name) && !"create-folder".equals(name)) {
			throw new Refusal(HttpServletResponse.SC_FORBIDDEN, I18NConstants.ERROR_NOT_CHANGEABLE);
		}
		if (MaintenanceWindowManager.isMaintenanceActive()) {
			throw new Refusal(HttpServletResponse.SC_SERVICE_UNAVAILABLE, I18NConstants.ERROR_MAINTENANCE, false, null);
		}
		QueryExecutor executor = _changes.computeIfAbsent(name, any -> QueryExecutor.compile(script));
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction(message)) {
			Object result = executor.execute(arguments);
			if (!tryOnly) {
				tx.commit();
			}
			return result;
		} catch (TopLogicException ex) {
			// The evaluation of a script wraps whatever is thrown in it, also when the database or a
			// file cannot be read.
			if (hasTechnicalCause(ex)) {
				throw ex;
			}
			// What the script refuses, or what the person may not do.
			throw new Refusal(HttpServletResponse.SC_FORBIDDEN, ex.getErrorKey(), isDecision(ex), ex);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Files several devices work on
	// ---------------------------------------------------------------------------------------------

	Locks locks() {
		return _locks;
	}

	TemporaryFiles files() {
		return _files;
	}

	/** Has the changes of other requests to the things with the given keys wait until it is closed. */
	Hold hold(Collection<String> keys) {
		// In the same order for all, so that no two wait for each other.
		int[] places = keys.stream().mapToInt(key -> Math.floorMod(key.hashCode(), _exclusive.length)).sorted().distinct().toArray();
		for (int place : places) {
			_exclusive[place].lock();
		}
		return () -> {
			for (int place : places) {
				_exclusive[place].unlock();
			}
		};
	}

	/** See {@link WebDavService#hold(Collection)}. */
	interface Hold extends AutoCloseable {
		@Override
		void close();
	}

	/**
	 * Whether the current user may change what is there, as far as the access rights tell; the scripts
	 * can refuse it still.
	 */
	static boolean isChangeable(Node file) {
		return file == null || !(file.getModel() instanceof TLObject object)
			|| ModelAccessRights.getInstance().isAllowed(object, SimpleBoundCommandGroup.WRITE);
	}

	/**
	 * Whether a file of the application that gets the given name in its folder is not meant to be
	 * renamed, but to be kept while another one takes its place: the new name is that of a temporary
	 * file, or has not the extension of the file any more.
	 */
	static boolean isBackupName(Node file, String newName) {
		// The client may know the file under the extension of an original the application shows a PDF
		// file of.
		String extension = extension(file.getName());
		return isTemporary(newName) || !extension.isEmpty() && !hasExtension(newName, extension)
			&& !hasExtension(newName, extension(file.getContent().getName()));
	}

	/** Whether a temporary file that gets the given name stays one. */
	static boolean staysTemporary(Entry entry, Node folder, String newName) {
		Origin origin = entry.origin();
		return isTemporary(newName) || origin != null && entry.place().folder().equals(folder.getKey())
			&& !origin.extension().isEmpty() && !hasExtension(newName, origin.extension());
	}

	private static boolean hasExtension(String name, String extension) {
		return !extension.isEmpty() && name.length() > extension.length()
			&& name.toLowerCase(Locale.ROOT).endsWith(extension.toLowerCase(Locale.ROOT));
	}

	/**
	 * The file in the given folder of which a client stores the content again under the name of a
	 * backup, <code>null</code> if there is none: a client that cannot copy on the server copies like
	 * this. An application that keeps each content only once would take the backup for the file itself.
	 */
	Node backedUp(Node folder, String name, BinaryData content) {
		for (Node child : scriptChildren(folder)) {
			if (child.getModel() instanceof TLObject object && !child.isFolder() && isBackupName(child, name)
				&& namesOf(folder, child, object).anyMatch(former -> name.startsWith(withoutExtension(former, child.getContent())))
				&& AbstractBinaryData.equalsContent(child.getContent(), content)) {
				return child;
			}
		}
		return null;
	}

	/** The names under which the current user finds an object in a folder. */
	private Stream<String> namesOf(Node folder, Node file, TLObject object) {
		String account = accountKey();
		return Stream.concat(Stream.of(file.getName()), _aliases.entrySet().stream()
			.filter(entry -> entry.getKey().account().equals(account) && entry.getKey().folder().equals(folder.getKey())
				&& entry.getValue().object().equals(object.tIdLocal()))
			.map(entry -> entry.getKey().name()));
	}

	/** Holds the content of a file as a temporary one, in place of one that is there. */
	Node backUp(Node file, Node folder, String name) throws IOException {
		Place place = place(folder, name);
		try (InputStream in = file.getContent().getStream();
				Content content = _files.receive(place.account(), in, Long.MAX_VALUE)) {
			return hold(folder, name, content, origin(file));
		}
	}

	static Origin origin(Node file) {
		return new Origin(file.getKey(), extension(file.getName()));
	}

	/** Makes the content a temporary file, in place of one that is there. */
	Node hold(Node folder, String name, Content content, Origin origin) {
		Place place = place(folder, name);
		Node result = temporary(folder, _files.put(place, content, origin));
		_locks.transfer(nameKey(place), result.getKey());
		_placeholders.remove(place);
		return result;
	}

	/** Gives a temporary file another name, in place of one that is there. */
	void rename(Entry entry, Node folder, String name) {
		Place place = place(folder, name);
		_locks.release(temporaryKey(entry.place()));
		_files.move(entry, place);
		_locks.transfer(nameKey(place), temporaryKey(place));
		_placeholders.remove(place);
	}

	/** Deletes a temporary file. */
	void discard(Entry entry) {
		_locks.release(temporaryKey(entry.place()));
		_files.remove(entry);
	}

	/**
	 * Renames a file of the application to the name of a backup: the object stays as it is, and is not
	 * found under its name until something is stored there.
	 */
	Node vacateByRenaming(Node file, Node folder, String name) throws IOException {
		// Who may not rename it must not get the impression that saving it works.
		move(file, folder, folder, name, true);
		Node backup = backUp(file, folder, name);
		vacate(file, folder, false);
		return backup;
	}

	/**
	 * Deletes a file of the application, or lets it wait for new content if the user holds temporary
	 * files in the folder: a program may be about to put one in its place.
	 */
	void deleteOrVacate(Node file, Node folder) {
		if (file.getModel() instanceof TLObject && !file.isFolder()
			&& !_files.list(accountKey(), folder.getKey()).isEmpty()) {
			delete(file, folder, true);
			vacate(file, folder, true);
		} else {
			delete(file, folder);
		}
	}

	private void vacate(Node file, Node folder, boolean delete) {
		Locks.Lock lock = _locks.get(file.getKey());
		_files.vacate(new Vacancy(place(folder, file.getName()), TLContext.currentUser(), folder.getPath(), file.getKey(),
			file.getVersion(), values(file), lock == null ? null : lock.token(), delete));
	}

	/**
	 * What is stored of an object. The revision of its last change would not do: it stays the same when
	 * only a reference changes.
	 */
	private static Map<String, Object> values(Node file) {
		TLObject object = (TLObject) file.getModel();
		Map<String, Object> result = new HashMap<>();
		for (TLStructuredTypePart part : object.tType().getAllParts()) {
			if (!part.isDerived()) {
				Object value = object.tValue(part);
				result.put(part.getName(), value instanceof Collection<?> values ? new HashSet<>(values) : value);
			}
		}
		return result;
	}

	/** Gives the object of a vacant name new content, and its name back. */
	void fill(Target target, BinaryData content) {
		writeFile(target.vacated(), content);
		restore(target);
	}

	/** Has the object of a vacant name found under it again. */
	void restore(Target target) {
		stored(target.folder(), target.name(), target.vacated());
	}

	/** Removes what was held long enough, and deletes the objects nothing has taken the place of. */
	synchronized void expire() {
		if (MaintenanceWindowManager.isMaintenanceActive()) {
			// Nothing is deleted now. If the application is started anew meanwhile, what was put aside stays.
			return;
		}
		// Whatever is thrown: an exception leaving this method would end the timer for good.
		try {
			long now = now();
			_placeholders.values().removeIf(created -> now - created.longValue() > PLACEHOLDER_TIME);
			_aliases.values().removeIf(alias -> now - alias.since() > ALIAS_TIME);
			_locks.expire();
			_files.expire();
			for (Vacancy vacancy : _files.overdue()) {
				try {
					TLContextManager.inPersonContext(vacancy.person(), () -> deleteVacated(vacancy));
				} catch (Throwable ex) {
					Logger.error("'" + SignInRefusal.oneLine(vacancy.name()) + "' was deleted in a file manager, but is kept.",
						ex, WebDavService.class);
					_files.forget(vacancy);
				}
			}
		} catch (Throwable ex) {
			Logger.error("Cleaning up after the file managers failed.", ex, WebDavService.class);
		}
	}

	private void deleteVacated(Vacancy vacancy) {
		try (Hold hold = hold(List.of(vacancy.object()))) {
			if (!_files.startDeletion(vacancy)) {
				return;
			}
			HistoryUtils.updateSessionRevision();
			Node folder = resolve(vacancy.folderPath());
			Node file = folder == null || !folder.isFolder() || !folder.getKey().equals(vacancy.folder()) ? null
				: scriptChildren(folder).stream().filter(child -> child.getKey().equals(vacancy.object())).findFirst().orElse(null);
			Locks.Lock lock = _locks.get(vacancy.object());
			if (file != null && values(file).equals(vacancy.values())
				&& (lock == null || lock.token().equals(vacancy.lock()))) {
				delete(file, folder, false);
			} else {
				Logger.info("'" + SignInRefusal.oneLine(vacancy.name()) + "' was deleted in a file manager, but is kept: "
					+ "it was changed, moved or locked since.", WebDavService.class);
			}
			_files.forget(vacancy);
		}
	}

	/**
	 * Whether the script refused the change with <code>throw</code>, or the access rights did.
	 *
	 * <p>
	 * Only what is known to be a decision counts. The absence of a technical cause does not tell:
	 * some script functions report a file they cannot read without the original exception, e.g.
	 * <code>base64Encode</code>.
	 * </p>
	 */
	private static boolean isDecision(TopLogicException problem) {
		return problem instanceof ScriptAbort || problem instanceof TopLogicSecurityException
			|| ACCESS_DENIED.contains(problem.getErrorKey().plain());
	}

	/**
	 * Whether an exception that is no message for a person is among the causes.
	 */
	private static boolean hasTechnicalCause(TopLogicException problem) {
		for (Throwable ex = problem; ex != null; ex = ex.getCause()) {
			if (!(ex instanceof I18NFailure)) {
				return true;
			}
		}
		return false;
	}

	/** The given name of a file without the extension of its content; the name itself for a folder. */
	private static String withoutExtension(String name, BinaryData content) {
		if (content == null) {
			return name;
		}
		String extension = extension(content.getName());
		return hasExtension(name, extension) ? name.substring(0, name.length() - extension.length()) : name;
	}

	/**
	 * The identifier of an object, which is smaller the earlier the object was created; <code>null</code> for what is
	 * no object. The revision that created it does not tell: after a compaction of the history, all older objects have
	 * the same.
	 */
	private static TLID age(Object model) {
		return model instanceof TLObject object && !object.tTransient() ? object.tIdLocal() : null;
	}

	private Date modified(Object model) {
		QueryExecutor script = modifiedScript();
		return script != null && script.execute(model) instanceof Date time ? time : null;
	}

	private String nameOf(Object model) {
		Object name = null;
		if (model instanceof Map<?, ?> dictionary) {
			name = dictionary.get("name");
		} else {
			QueryExecutor script = nameScript();
			if (script != null) {
				name = script.execute(model);
			}
		}
		if (name == null || name.toString().isBlank()) {
			name = model instanceof Map<?, ?> ? "" : MetaLabelProvider.INSTANCE.getLabel(model);
		}
		return name == null ? "" : name.toString();
	}

	private BinaryData contentOf(Object model) {
		if (model instanceof Map<?, ?>) {
			return null;
		}
		QueryExecutor script = contentScript();
		return script != null && script.execute(model) instanceof BinaryData content ? content : null;
	}

	private String contentVersion(Object model) {
		QueryExecutor script = contentVersionScript();
		Object version = script == null || !(model instanceof TLObject) ? null : script.execute(model);
		// It becomes part of a header.
		return version == null ? null : URLEncoder.encode(version.toString(), StandardCharsets.UTF_8);
	}

	/**
	 * The given name made fit for a file system, for a file with the extension of its content.
	 */
	static String fileName(String name, BinaryData content) {
		StringBuilder result = new StringBuilder(name.length());
		for (int n = 0; n < name.length(); n++) {
			char c = name.charAt(n);
			result.append(c < ' ' || "/\\:*?\"<>|".indexOf(c) >= 0 ? '_' : c);
		}
		String clean = result.toString().strip();
		// Windows refuses a name ending in a dot, and a leading dot or tilde hides a file.
		while (clean.endsWith(".")) {
			clean = clean.substring(0, clean.length() - 1).stripTrailing();
		}
		if (clean.isEmpty() || clean.startsWith(".") || clean.startsWith("~")) {
			clean = "_" + clean;
		}
		if (content != null) {
			String extension = extension(content.getName());
			if (!extension.isEmpty() && !clean.toLowerCase(Locale.ROOT).endsWith(extension.toLowerCase(Locale.ROOT))) {
				clean += extension;
			}
		}
		return clean;
	}

	/** The extension with its dot, empty if there is none: what follows the last dot of a name can be text, too. */
	private static String extension(String name) {
		if (name == null) {
			return "";
		}
		Matcher matcher = EXTENSION.matcher(name);
		return matcher.find() ? matcher.group() : "";
	}

	/** The given name with a suffix in parentheses, for a file in front of its extension. */
	static String withSuffix(String name, String suffix, boolean file) {
		String extension = file ? extension(name) : "";
		return name.substring(0, name.length() - extension.length()) + " (" + suffix + ")" + extension;
	}

	// The scripts are compiled when they are first needed: the model they name must be loaded.

	private QueryExecutor rootsScript() {
		QueryExecutor result = _roots;
		if (result == null && getConfig().getRoots() != null) {
			_roots = result = QueryExecutor.compile(getConfig().getRoots());
		}
		return result;
	}

	private QueryExecutor childrenScript() {
		QueryExecutor result = _children;
		if (result == null && getConfig().getChildren() != null) {
			_children = result = QueryExecutor.compile(getConfig().getChildren());
		}
		return result;
	}

	private QueryExecutor nameScript() {
		QueryExecutor result = _name;
		if (result == null && getConfig().getNodeName() != null) {
			_name = result = QueryExecutor.compile(getConfig().getNodeName());
		}
		return result;
	}

	private QueryExecutor contentScript() {
		QueryExecutor result = _content;
		if (result == null && getConfig().getContent() != null) {
			_content = result = QueryExecutor.compile(getConfig().getContent());
		}
		return result;
	}

	private QueryExecutor contentVersionScript() {
		QueryExecutor result = _contentVersion;
		if (result == null && getConfig().getContentVersion() != null) {
			_contentVersion = result = QueryExecutor.compile(getConfig().getContentVersion());
		}
		return result;
	}

	private QueryExecutor modifiedScript() {
		QueryExecutor result = _modified;
		if (result == null && getConfig().getModified() != null) {
			_modified = result = QueryExecutor.compile(getConfig().getModified());
		}
		return result;
	}

	/**
	 * Module of the {@link WebDavService}.
	 */
	public static final class Module extends TypedRuntimeModule<WebDavService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<WebDavService> getImplementation() {
			return WebDavService.class;
		}
	}

}
