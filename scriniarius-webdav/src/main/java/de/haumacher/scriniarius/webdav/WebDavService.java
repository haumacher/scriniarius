package de.haumacher.scriniarius.webdav;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.TLID;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.LongDefault;
import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.mime.MimeTypesModule;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.ScriptAbort;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.service.openapi.server.authentication.Authenticator;
import com.top_logic.service.openapi.server.authentication.EndpointAuthentication;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentication;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentications;
import com.top_logic.util.TLContext;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.error.TopLogicSecurityException;
import com.top_logic.util.model.ModelService;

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
 * </p>
 *
 * <p>
 * What a file manager may change is described by scripts as well: {@link Config#getCreateFile()
 * create-file}, {@link Config#getWriteFile() write-file}, {@link Config#getCreateFolder()
 * create-folder}, {@link Config#getMove() move}, {@link Config#getCopy() copy} and
 * {@link Config#getDelete() delete}. Each runs in a transaction of its own, as the person the
 * file manager signed in as; a change without its script is refused, and so is one the script or
 * the access rights refuse. Work that takes time on a new file is done by {@link Config#getProcess() process} and
 * {@link Config#getOnProcessed() on-processed} after the file manager got its answer. Work that a stop of
 * the application has cut off is done after the next start, see {@link Config#getUnprocessed() unprocessed}.
 * </p>
 *
 * <p>
 * The name a file manager gives a file is not the name the file keeps: the application names its
 * objects itself. For a while after a change, the service therefore finds the object under the
 * name the file manager used as well, since a file manager looks at a file it just wrote. An
 * empty file - what some file managers create before they send the content - is remembered for a
 * while without telling the application.
 * </p>
 */
@ServiceDependencies({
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

	/** What stands for an empty file the application does not know of. */
	private static final Object PLACEHOLDER = new Object();

	/**
	 * Names a file manager asks for on its own account in every folder. They are answered as not
	 * there without asking a script.
	 */
	private static final Set<String> PROBES = Set.of("desktop.ini", "thumbs.db", "folder.jpg", "folder.gif",
		"autorun.inf");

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
		 * user. Without the expression, the top folder is empty.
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
		 * renaming) and its new name without extension, <code>null</code> if the name stays. An
		 * object it results in is handed to {@link #getProcess()}. Without it, nothing can be
		 * moved or renamed.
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
		 * Work on a new file that takes time: a TL-Script function <code>node -&gt; ...</code>
		 * called for each object {@link #getCreateFile()} and {@link #getMove()} resulted in. It
		 * runs after the file manager got its answer, outside a transaction; its result is
		 * handed to {@link #getOnProcessed()}.
		 */
		@Name("process")
		Expr getProcess();

		/**
		 * Stores the result of {@link #getProcess()}: a TL-Script function
		 * <code>node -&gt; result -&gt; ...</code>, run in a transaction. It is not called for an
		 * object that was deleted meanwhile.
		 */
		@Name("on-processed")
		Expr getOnProcessed();

		/**
		 * The objects still waiting for {@link #getProcess()}: a TL-Script expression without
		 * parameters resulting in a list of objects, in the order they are to be processed. It is
		 * asked once after each start, as the root user, since a stop of the application cuts off
		 * the work that was waiting or running. That may be work somebody else than this service was
		 * doing. Without the expression, such work is not taken up again.
		 */
		@Name("unprocessed")
		Expr getUnprocessed();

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

	private record Alias(TLID object, long since) {
		// Pure data.
	}

	/**
	 * A folder or file of the tree.
	 */
	public static final class Node {

		private final Object _model;

		private final String _name;

		private final BinaryData _content;

		private final List<String> _path;

		Node(Object model, String name, BinaryData content, List<String> path) {
			_model = model;
			_name = name;
			_content = content;
			_path = path;
		}

		/** The names of the folders above the node and of the node itself; empty for the top folder. */
		public List<String> getPath() {
			return _path;
		}

		/** Whether the node is an empty file the application does not know of. */
		public boolean isPlaceholder() {
			return _model == PLACEHOLDER;
		}

		/** What the scripts get for the node: its object or dictionary, <code>null</code> for the top folder. */
		Object scriptValue() {
			return _model == PLACEHOLDER ? null : _model;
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

		/** The content of a file, <code>null</code> for a folder. */
		public BinaryData getContent() {
			return _content;
		}

		/**
		 * When the object of the node was last changed, <code>null</code> if that is not known.
		 */
		public Date getModified() {
			if (_model instanceof TLObject object && !object.tTransient()) {
				return new Date(HistoryUtils.getLastUpdate(object.tHandle()).getDate());
			}
			return null;
		}

		/**
		 * A value that changes whenever the object of the node changes, <code>null</code> if there
		 * is none.
		 */
		public String getVersion() {
			if (_model instanceof TLObject object && !object.tTransient()) {
				return IdentifierUtil.toExternalForm(object.tIdLocal()) + '-' + object.tHandle().getLastUpdate();
			}
			return null;
		}
	}

	private Authenticator _authenticator;

	private volatile QueryExecutor _roots;

	private volatile QueryExecutor _children;

	private volatile QueryExecutor _name;

	private volatile QueryExecutor _content;

	private final Map<String, QueryExecutor> _changes = new ConcurrentHashMap<>();

	/** The empty files file managers created, by account and path, with the time of their creation. */
	private final Map<String, Long> _placeholders = new ConcurrentHashMap<>();

	/** The objects found under a name a file manager gave them, by account and path. */
	private final Map<String, Alias> _aliases = new ConcurrentHashMap<>();

	private volatile ExecutorService _executor;

	private final Runnable _resume = this::resume;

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
		_executor = Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, "webdav-process");
			thread.setDaemon(true);
			return thread;
		});
		if (getConfig().getUnprocessed() != null) {
			// The work may need services that start after this one.
			ModuleUtil.INSTANCE.whenRunning(_resume);
		}
	}

	@Override
	protected void shutDown() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_resume);
		ExecutorService executor = _executor;
		if (executor != null) {
			_executor = null;
			executor.shutdownNow();
		}
		_placeholders.clear();
		_aliases.clear();
		super.shutDown();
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
		return new Node(null, "", null, List.of());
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
			if (!node.isFolder() || isProbe(name)) {
				return null;
			}
			List<Node> children = children(node);
			Node found = null;
			for (Node child : children) {
				if (child.getName().equals(name)) {
					found = child;
					break;
				}
			}
			if (found == null) {
				// The name a file manager gave an object that the application calls differently.
				Alias alias = alias(append(node.getPath(), name));
				if (alias != null) {
					for (Node child : children) {
						if (child.getModel() instanceof TLObject object && alias.object().equals(object.tIdLocal())) {
							found = new Node(object, name, child.getContent(), append(node.getPath(), name));
							break;
						}
					}
				}
			}
			if (found == null) {
				// A folder that is no object is found under its "id" as well, which stays the same
				// where its name is in the language of the user.
				for (Node child : children) {
					if (child.getModel() instanceof Map<?, ?> dictionary && name.equals(dictionary.get("id"))) {
						found = new Node(dictionary, name, null, append(node.getPath(), name));
						break;
					}
				}
			}
			if (found == null) {
				return null;
			}
			node = found;
		}
		return node;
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
		return name.startsWith(".") || name.startsWith("~") || PROBES.contains(name.toLowerCase(Locale.ROOT));
	}

	/**
	 * Whether a folder can have exactly the given name on every system a file manager runs on.
	 */
	public static boolean isFolderName(String name) {
		return !isProbe(name) && !RESERVED.matcher(name).matches() && fileName(name, null).equals(name);
	}

	/**
	 * The nodes in the given folder, in the order the scripts give them.
	 */
	public List<Node> children(Node folder) {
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
		// "(3)". Names differing only in case are the same file to Windows and macOS.
		Map<String, List<Integer>> sameName = new HashMap<>();
		for (int n = 0; n < models.size(); n++) {
			String key = names.get(n).toLowerCase(Locale.ROOT);
			if (uses.get(key).intValue() > 1) {
				sameName.computeIfAbsent(key, any -> new ArrayList<>()).add(Integer.valueOf(n));
			}
		}
		for (List<Integer> group : sameName.values()) {
			group.sort(Comparator.comparingLong((Integer n) -> age(models.get(n.intValue())))
				.thenComparing(Comparator.naturalOrder()));
			for (int position = 1; position < group.size(); position++) {
				int n = group.get(position).intValue();
				names.set(n, withSuffix(names.get(n), String.valueOf(position + 1), contents.get(n) != null));
			}
		}

		List<Node> result = new ArrayList<>(models.size());
		for (int n = 0; n < models.size(); n++) {
			result.add(new Node(models.get(n), names.get(n), contents.get(n), append(folder.getPath(), names.get(n))));
		}

		// The empty files the current user's file manager created in this folder.
		String prefix = key(folder.getPath()) + (folder.getPath().isEmpty() ? "" : "/");
		long now = System.currentTimeMillis();
		for (Map.Entry<String, Long> entry : _placeholders.entrySet()) {
			String key = entry.getKey();
			if (now - entry.getValue().longValue() > PLACEHOLDER_TIME) {
				_placeholders.remove(key);
			} else if (key.startsWith(prefix) && key.indexOf('/', prefix.length()) < 0 && key.length() > prefix.length()) {
				String name = key.substring(prefix.length());
				if (result.stream().noneMatch(node -> node.getName().equals(name))) {
					result.add(new Node(PLACEHOLDER, name,
						BinaryDataFactory.createBinaryData(new byte[0], "application/octet-stream", name),
						append(folder.getPath(), name)));
				}
			}
		}
		return result;
	}

	private static List<String> append(List<String> path, String name) {
		List<String> result = new ArrayList<>(path.size() + 1);
		result.addAll(path);
		result.add(name);
		return result;
	}

	/** The given path for the current user, as key of {@link #_placeholders} and {@link #_aliases}. */
	private static String key(List<String> path) {
		Person account = TLContext.currentUser();
		String owner = account == null ? "" : IdentifierUtil.toExternalForm(account.tIdLocal());
		return owner + '\n' + String.join("/", path);
	}

	private Alias alias(List<String> path) {
		String key = key(path);
		Alias alias = _aliases.get(key);
		if (alias != null && System.currentTimeMillis() - alias.since() > ALIAS_TIME) {
			_aliases.remove(key);
			return null;
		}
		return alias;
	}

	private void remember(List<String> path, Object object) {
		if (object instanceof TLObject node && !node.tTransient()) {
			long now = System.currentTimeMillis();
			_aliases.values().removeIf(alias -> now - alias.since() > ALIAS_TIME);
			_aliases.put(key(path), new Alias(node.tIdLocal(), now));
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Changes
	// ---------------------------------------------------------------------------------------------

	/**
	 * Remembers an empty file at the given path, without telling the application.
	 */
	public void createPlaceholder(List<String> path) {
		_placeholders.put(key(path), Long.valueOf(System.currentTimeMillis()));
	}

	/**
	 * Forgets the empty file at the given path, if there is one.
	 */
	public void removePlaceholder(List<String> path) {
		_placeholders.remove(key(path));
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
	 */
	public void createFile(Node folder, String name, BinaryData content) {
		Object created = addFile(folder, name, content, true, I18NConstants.TX_CREATE_FILE__NAME.fill(name));
		List<String> path = append(folder.getPath(), name);
		removePlaceholder(path);
		remember(path, created);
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
		Object created = change("create-file", getConfig().getCreateFile(), message, folder.scriptValue(), name, content,
			Boolean.valueOf(byUser));
		processLater(created);
		return created;
	}

	/**
	 * Does the {@link Config#getProcess() work that takes time} on an object that was not added through
	 * the file access, as on a new file.
	 *
	 * <p>
	 * The work starts after the current transaction has been committed, since the object is not there
	 * for others before. If the transaction is rolled back, nothing is done.
	 * </p>
	 */
	public void processAfterCommit(TLObject object) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction(I18NConstants.TX_PROCESS)) {
			tx.afterCommit(event -> processLater(object));
			tx.commit();
		}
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
		remember(append(folder.getPath(), name), created);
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
		List<String> path = append(target.getPath(), name);
		if (node.isPlaceholder()) {
			removePlaceholder(node.getPath());
			createPlaceholder(path);
			return;
		}
		String bare = withoutExtension(name, node.getContent());
		boolean renamed = !bare.equals(withoutExtension(node.getName(), node.getContent()));
		Object result = change("move", getConfig().getMove(), I18NConstants.TX_MOVE__NAME.fill(node.getName()),
			node.scriptValue(), source.scriptValue(), target.scriptValue(), renamed ? bare : null);
		removePlaceholder(path);
		remember(path, node.getModel());
		processLater(result);
	}

	/**
	 * Copies a node into a folder.
	 */
	public void copy(Node node, Node target, String name) {
		change("copy", getConfig().getCopy(), I18NConstants.TX_COPY__NAME.fill(node.getName()), node.scriptValue(),
			target.scriptValue());
		List<String> path = append(target.getPath(), name);
		removePlaceholder(path);
		remember(path, node.getModel());
	}

	/**
	 * Deletes a node in a folder.
	 */
	public void delete(Node node, Node folder) {
		if (node.isPlaceholder()) {
			removePlaceholder(node.getPath());
			return;
		}
		change("delete", getConfig().getDelete(), I18NConstants.TX_DELETE__NAME.fill(node.getName()),
			node.scriptValue(), folder.scriptValue());
	}

	private Object change(String name, Expr script, ResKey message, Object... arguments) {
		if (script == null || arguments[0] == null && !"create-file".equals(name) && !"create-folder".equals(name)) {
			throw new Refusal(HttpServletResponse.SC_FORBIDDEN, I18NConstants.ERROR_NOT_CHANGEABLE);
		}
		QueryExecutor executor = _changes.computeIfAbsent(name, any -> QueryExecutor.compile(script));
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction(message)) {
			Object result = executor.execute(arguments);
			tx.commit();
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

	/**
	 * Takes up the work again that the last stop of the application has cut off.
	 */
	private void resume() {
		ExecutorService executor = _executor;
		if (executor == null) {
			return;
		}
		executor.execute(() -> {
			try {
				Person root =
					ThreadContext.inSystemContext(WebDavService.class, () -> PersonManager.getManager().getRoot());
				TLContextManager.inPersonContext(root, () -> {
					Object unprocessed = QueryExecutor.compile(getConfig().getUnprocessed()).execute();
					if (unprocessed instanceof Collection<?> objects && !objects.isEmpty()) {
						Logger.info("Taking up the processing of " + objects.size() + " objects again.",
							WebDavService.class);
					}
					processLater(unprocessed);
				});
			} catch (Throwable ex) {
				Logger.error("Taking up the processing again failed.", ex, WebDavService.class);
			}
		});
	}

	/**
	 * Does the work on new files that takes time, after the file manager got its answer.
	 */
	private void processLater(Object result) {
		Config config = getConfig();
		if (config.getProcess() == null && config.getOnProcessed() == null) {
			return;
		}
		List<TLObject> nodes = new ArrayList<>();
		if (result instanceof Collection<?> collection) {
			for (Object element : collection) {
				if (element instanceof TLObject object) {
					nodes.add(object);
				}
			}
		} else if (result instanceof TLObject object) {
			nodes.add(object);
		}
		ExecutorService executor = _executor;
		Person account = TLContext.currentUser();
		if (nodes.isEmpty() || executor == null || account == null) {
			return;
		}
		for (TLObject node : nodes) {
			executor.execute(() -> {
				try {
					Object[] value = new Object[1];
					TLContextManager.inPersonContext(account, () -> {
						value[0] = read(node);
					});
					if (executor.isShutdown()) {
						// The stop has cut off the work: what came out of it is no result.
						return;
					}
					// Stored in a session of its own, which sees what a person changed in the
					// object while it was read. A change in the very moment of storing fails;
					// then again.
					for (int attempt = 1;; attempt++) {
						try {
							TLContextManager.inPersonContext(account, () -> store(node, value[0]));
							break;
						} catch (RuntimeException ex) {
							if (attempt == 3) {
								throw ex;
							}
						}
					}
				} catch (Throwable ex) {
					if (executor.isShutdown()) {
						Logger.info("The stop has cut off the processing of an object.", WebDavService.class);
						return;
					}
					Logger.error("Processing a file a file manager added failed.", ex, WebDavService.class);
				}
			});
		}
	}

	private Object read(TLObject node) {
		Config config = getConfig();
		if (config.getProcess() == null || !node.tValid()) {
			return null;
		}
		return _changes.computeIfAbsent("process", any -> QueryExecutor.compile(config.getProcess())).execute(node);
	}

	private void store(TLObject node, Object value) {
		Config config = getConfig();
		// A file deleted while it was read has nothing to store.
		if (config.getOnProcessed() == null || !node.tValid()) {
			return;
		}
		QueryExecutor onProcessed =
			_changes.computeIfAbsent("on-processed", any -> QueryExecutor.compile(config.getOnProcessed()));
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction(I18NConstants.TX_PROCESS)) {
			onProcessed.execute(node, value);
			tx.commit();
		}
	}

	/** The given name of a file without the extension of its content; the name itself for a folder. */
	private static String withoutExtension(String name, BinaryData content) {
		if (content == null) {
			return name;
		}
		String extension = extension(content.getName());
		return !extension.isEmpty() && name.length() > extension.length()
			&& name.toLowerCase(Locale.ROOT).endsWith(extension.toLowerCase(Locale.ROOT))
				? name.substring(0, name.length() - extension.length()) : name;
	}

	/** A number that is smaller the earlier the object was created; 0 for what is no object. */
	private static long age(Object model) {
		return model instanceof TLObject object && !object.tTransient() ? object.tHandle().getCreateCommitNumber() : 0;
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

	private static String extension(String name) {
		if (name == null) {
			return "";
		}
		int dot = name.lastIndexOf('.');
		return dot <= 0 || name.length() - dot > 8 ? "" : name.substring(dot);
	}

	/** The given name with a suffix in parentheses, for a file in front of its extension. */
	static String withSuffix(String name, String suffix, boolean file) {
		int dot = file ? name.lastIndexOf('.') : -1;
		return dot <= 0 ? name + " (" + suffix + ")" : name.substring(0, dot) + " (" + suffix + ")" + name.substring(dot);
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
