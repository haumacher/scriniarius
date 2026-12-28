/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.webdav;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import com.top_logic.basic.Settings;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.util.TLContextManager;

/**
 * Lets time pass for the running {@link WebDavService}, fills it, and looks at what it has on the disk.
 */
public final class WebDavTime {

	private static volatile Duration _passed = Duration.ZERO;

	private WebDavTime() {
		// No instances.
	}

	/** Gives the service the real time, also after its start. */
	public static void reset() {
		_passed = Duration.ZERO;
		WebDavService.getInstance().setClock(() -> Instant.now().plus(_passed));
	}

	/** Lets time pass, without the service noticing that something is to be done. */
	public static void pass(Duration duration) {
		_passed = _passed.plus(duration);
	}

	/** Lets time pass, and has the service do what is due. */
	public static void passAndClean(Duration duration) {
		pass(duration);
		clean();
	}

	/** Has the service do what is due. */
	public static void clean() {
		WebDavService.getInstance().expire();
	}

	/** Locks many names that are not there, as the given account. */
	public static void lockNames(Person account, String folder, int count) {
		TLContextManager.inPersonContext(account, () -> {
			WebDavService service = WebDavService.getInstance();
			for (int n = 0; n < count; n++) {
				service.locks().grant(folder + "/" + n, WebDavService.accountKey());
				service.createPlaceholder(service.folder(folder), "name-" + n);
			}
			return null;
		});
	}

	/** Has a temporary file count as if it was so large that only the given room is left for the account. */
	public static void fill(Person account, String folder, String name, long left) {
		TLContextManager.inPersonContext(account, () -> {
			WebDavService service = WebDavService.getInstance();
			TemporaryFiles.Content content = service.files().use(WebDavService.place(service.folder(folder), name)).content();
			service.files().reserve(content, TemporaryFiles.QUOTA - content.size() - left);
			return null;
		});
	}

	/** The temporary files on the disk. */
	public static List<Path> files() throws IOException {
		Path directory = directory();
		if (!Files.exists(directory)) {
			return List.of();
		}
		try (Stream<Path> files = Files.list(directory)) {
			return files.toList();
		}
	}

	/** Where they are. */
	public static Path directory() {
		return Settings.getInstance().getTempDir().toPath().resolve(TemporaryFiles.DIRECTORY + ProcessHandle.current().pid());
	}

}
