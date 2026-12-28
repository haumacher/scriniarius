/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.update;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.servlet.ServletContext;

import com.top_logic.basic.LogProtocol;
import com.top_logic.basic.XMain;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.module.ModuleUtil.StartupPhase;
import com.top_logic.basic.module.services.ServletContextService;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.ConnectionPoolRegistry;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.migration.MigrationService;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.knowledge.service.migration.Version;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.StartupHooks;

/**
 * Starts the services of the application as a start of the application does, but without a web server, and writes what it
 * found and what is there afterwards.
 *
 * <p>
 * The arguments are the file to write to and the file with the TL-Script expression to evaluate, followed by those of
 * {@link XMain}. The first line written names the modules whose data is not of the newest version, the others are the
 * elements of the list the expression results in.
 * </p>
 */
public class StartedApplication extends XMain {

	private final Path _output;

	private final Path _script;

	private StartedApplication(Path output, Path script) {
		super(false);
		_output = output;
		_script = script;
	}

	@Override
	protected void doActualPerformance() throws Exception {
		ModuleUtil.INSTANCE.startUp(ThreadContextManager.Module.INSTANCE);
		ThreadContext.inSystemContext(StartedApplication.class, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(Locale.ENGLISH);
			List<String> lines = new ArrayList<>();
			start();
			lines.add("Outdated: " + outdated());
			Object result = QueryExecutor.compile(ExprFormat.INSTANCE.getValue("script", Files.readString(_script))).execute();
			for (Object line : (Collection<?>) result) {
				lines.add(line.toString());
			}
			Files.write(_output, lines);
			return null;
		});
	}

	/** The modules whose data is not of the newest version, with the version it has. */
	private static String outdated() throws Exception {
		LogProtocol log = new LogProtocol(StartedApplication.class);
		Collection<Version> newest = MigrationUtil.maximalVersions(log);
		log.checkErrors();
		ConnectionPool pool = ConnectionPoolRegistry.getDefaultConnectionPool();
		PooledConnection connection = pool.borrowReadConnection();
		try {
			Map<String, Version> stored = MigrationUtil.readStoredVersions(connection, MigrationUtil.getMigrationModules());
			return newest.stream()
				.filter(version -> !stored.containsKey(version.getModule()) || !stored.get(version.getModule()).getName().equals(version.getName()))
				.map(version -> version.getModule() + " " + (stored.containsKey(version.getModule()) ? stored.get(version.getModule()).getName() : "-"))
				.sorted().collect(Collectors.joining(", ", "[", "]"));
		} finally {
			pool.releaseReadConnection(connection);
		}
	}

	/** The order of {@link com.top_logic.util.AbstractStartStopListener}. */
	private static void start() throws Exception {
		ServletContextService.startUpServletContextService(servletContext());
		try (StartupPhase startup = ModuleUtil.INSTANCE.beginStartup()) {
			ModuleUtil.INSTANCE.startUp(PersistencyLayer.Module.INSTANCE);
			try (Transaction transaction = PersistencyLayer.getKnowledgeBase().beginTransaction(ResKey.text("Start"))) {
				ModuleUtil.INSTANCE.startConfiguredModules();
				transaction.commit();
			}
			MigrationService.Module.INSTANCE.getImplementationInstance().applicationStarted();
			StartupHooks.Module.INSTANCE.getImplementationInstance().runHooks();
		}
	}

	/** What the services ask the web server for: its version, a directory of the application, and attributes. */
	private static ServletContext servletContext() {
		Map<Object, Object> attributes = new HashMap<>();
		return (ServletContext) Proxy.newProxyInstance(StartedApplication.class.getClassLoader(), new Class<?>[] { ServletContext.class },
			(proxy, method, arguments) -> switch (method.getName()) {
				case "getMajorVersion" -> Integer.valueOf(6);
				case "getMinorVersion" -> Integer.valueOf(0);
				case "getContextPath" -> "/scriniarius";
				case "getServerInfo" -> "None";
				case "getRealPath" -> Path.of("webapp").toAbsolutePath() + (String) arguments[0];
				case "getAttribute" -> attributes.get(arguments[0]);
				case "setAttribute" -> attributes.put(arguments[0], arguments[1]);
				default -> null;
			});
	}

	/** Starts the application. The threads of its services do not keep the program from ending. */
	public static void main(String[] args) {
		int status = 1;
		try {
			List<String> arguments = List.of(args);
			new StartedApplication(Path.of(args[0]), Path.of(args[1]))
				.runMain(arguments.subList(2, arguments.size()).toArray(String[]::new));
			status = 0;
		} catch (Throwable ex) {
			ex.printStackTrace();
		} finally {
			System.exit(status);
		}
	}

}
