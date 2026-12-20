package de.haumacher.scriniarius.webdav;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.misc.TypedConfigUtil;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.element.accesstoken.AccessTokenPermissions;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.service.openapi.server.authentication.Authenticator;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentication;
import com.top_logic.service.openapi.server.authentication.conf.ServerAuthentications;
import com.top_logic.service.openapi.server.authentication.impl.NeverAuthenticated;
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
 */
@ServiceDependencies({
	ModelService.Module.class,
	PersistencyLayer.Module.class,
	AccessTokenPermissions.Module.class,
})
@Label("File access (WebDAV)")
public class WebDavService extends ConfiguredManagedClass<WebDavService.Config> {

	/** Context-relative path of the endpoint. */
	public static final String ENDPOINT = "/dav";

	/** Name of the access token permission that allows to read the files. */
	public static final String READ_PERMISSION = "webdav:read";

	/**
	 * Names a file manager asks for on its own account in every folder. They are answered as not
	 * there without asking a script.
	 */
	private static final Set<String> PROBES = Set.of("desktop.ini", "thumbs.db", "folder.jpg", "folder.gif",
		"autorun.inf");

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
		 * it, the top folder is empty.
		 */
		@Name(ROOTS)
		Expr getRoots();

		/**
		 * What a folder contains: a TL-Script function <code>node -&gt; ...</code> resulting in
		 * the list of nodes in the folder that is the given object. Not asked for a dictionary,
		 * which brings its children along, and not for a file.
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

	}

	/**
	 * A folder or file of the tree.
	 */
	public static final class Node {

		private final Object _model;

		private final String _name;

		private final BinaryData _content;

		Node(Object model, String name, BinaryData content) {
			_model = model;
			_name = name;
			_content = content;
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

	/**
	 * Creates a {@link WebDavService} from configuration.
	 */
	public WebDavService(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		_authenticator = buildAuthenticator();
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
					+ "' of the file access; it will authenticate nobody.", ex, WebDavService.class);
				next = new NeverAuthenticated(HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
					I18NConstants.ERROR_AUTHENTICATION_UNAVAILABLE__NAME.fill(entry.getKey()));
			}
			result = result == null ? next : result.or(next);
		}
		return result;
	}

	// ---------------------------------------------------------------------------------------------
	// The tree
	// ---------------------------------------------------------------------------------------------

	/**
	 * The top folder.
	 */
	public Node root() {
		return new Node(null, "", null);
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
			Node found = null;
			for (Node child : children(node)) {
				if (child.getName().equals(name)) {
					found = child;
					break;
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
	 * Whether a file manager asks for the name on its own account: a hidden file, a file of the
	 * desktop.
	 */
	public static boolean isProbe(String name) {
		return name.startsWith(".") || name.startsWith("~") || PROBES.contains(name.toLowerCase(Locale.ROOT));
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
		} else if (model instanceof Map<?, ?> dictionary) {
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
			result.add(new Node(models.get(n), names.get(n), contents.get(n)));
		}
		return result;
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

	private static String withSuffix(String name, String suffix, boolean file) {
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
