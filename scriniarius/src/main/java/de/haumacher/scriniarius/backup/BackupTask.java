/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.ExceptionUtil;
import com.top_logic.basic.Logger;
import com.top_logic.basic.annotation.InApp;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.NamedConfigMandatory;
import com.top_logic.basic.config.annotation.Key;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.IntDefault;
import com.top_logic.basic.config.constraint.annotation.Constraint;
import com.top_logic.basic.config.constraint.impl.Positive;
import com.top_logic.basic.sql.ConnectionPool;
import com.top_logic.basic.sql.ConnectionPoolRegistry;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.version.Version;
import com.top_logic.layout.provider.label.FileSizeLabelProvider;
import com.top_logic.util.Resources;
import com.top_logic.util.sched.task.impl.StateHandlingTask;
import com.top_logic.util.sched.task.result.TaskResult.ResultType;

import de.haumacher.scriniarius.backup.Backup.Part;

/**
 * Writes an archive with a copy of the database and further files, while the application goes on
 * running, and keeps the newest ones.
 *
 * <p>
 * The files of the larger documents are not in the archive. They are never changed, so a copy of
 * their directory made after the archive was written has all files the database in it refers to.
 * </p>
 */
@InApp
@Label("Backup")
public class BackupTask<C extends BackupTask.Config<?>> extends StateHandlingTask<C> {

	/**
	 * Configuration options for {@link BackupTask}.
	 */
	public interface Config<I extends BackupTask<?>> extends StateHandlingTask.Config<I> {

		/** @see #getDirectory() */
		String DIRECTORY = "directory";

		/** @see #getKeep() */
		String KEEP = "keep";

		/** @see #getParts() */
		String PARTS = "parts";

		/**
		 * The directory the archives are written to. It is created when it is missing.
		 */
		@Name(DIRECTORY)
		@Mandatory
		String getDirectory();

		/**
		 * How many archives are kept. Older ones are deleted, but only after a further one was
		 * written completely.
		 */
		@Name(KEEP)
		@IntDefault(7)
		@Constraint(Positive.class)
		int getKeep();

		/**
		 * What belongs into the archive besides the database.
		 */
		@Name(PARTS)
		@Key(PartConfig.NAME_ATTRIBUTE)
		Map<String, PartConfig> getParts();

	}

	/**
	 * A file or directory that belongs into the archive.
	 */
	public interface PartConfig extends NamedConfigMandatory {

		/** @see #getPath() */
		String PATH = "path";

		/** @see #isOptional() */
		String OPTIONAL = "optional";

		/**
		 * The name of the file or directory in the archive.
		 */
		@Override
		String getName();

		/**
		 * Where the file or directory is.
		 */
		@Name(PATH)
		@Mandatory
		String getPath();

		/**
		 * Whether it may be missing. Otherwise, the backup fails without it.
		 */
		@Name(OPTIONAL)
		boolean isOptional();

	}

	/**
	 * Creates a {@link BackupTask} from configuration.
	 */
	public BackupTask(InstantiationContext context, C config) {
		super(context, config);
	}

	/**
	 * This task needs no cluster lock, since only one application can open the file of a H2 database.
	 *
	 * <p>
	 * It must not have one: every copy of the database is made while this task runs, and would contain
	 * the lock. An application that starts on another machine with such a copy takes the lock for that
	 * of another node, and would never run the task.
	 * </p>
	 */
	@Override
	public boolean isNodeLocal() {
		return true;
	}

	/** The results of the runs are still to be seen after a restart. */
	@Override
	public boolean isPersistent() {
		return true;
	}

	@Override
	protected void runHook() {
		C config = getConfig();
		List<Part> parts = config.getParts().values().stream()
			.map(part -> new Part(part.getName(), Path.of(part.getPath()), part.isOptional()))
			.toList();
		Backup backup = new Backup(Path.of(config.getDirectory()), Version.getApplicationVersion().getVersionString(),
			config.getKeep(), pool(), parts, this::getShouldStop);
		Path archive;
		ResKey message;
		try {
			archive = backup.write();
			if (archive == null) {
				// Told to stop, which the scheduler records.
				return;
			}
			String size = FileSizeLabelProvider.INSTANCE.getLabel(Long.valueOf(Files.size(archive)));
			Logger.info("Backup " + archive + " written (" + size + ").", BackupTask.class);
			message = I18NConstants.BACKUP_WRITTEN__FILE_SIZE.fill(archive.getFileName().toString(), size);
		} catch (IOException | SQLException | RuntimeException ex) {
			Logger.error("The backup failed.", ex, BackupTask.class);
			getLog().taskEnded(ResultType.FAILURE,
				I18NConstants.ERROR_BACKUP_FAILED__REASON.fill(ExceptionUtil.reasonKey(ex)), ex);
			return;
		}

		ResultType result = ResultType.SUCCESS;
		try {
			backup.deleteOld(archive);
		} catch (IOException ex) {
			Logger.error("An old backup cannot be deleted.", ex, BackupTask.class);
			logGuiWarning(Resources.getInstance().getString(I18NConstants.OLD_NOT_DELETED__REASON.fill(ex.toString())));
			result = ResultType.WARNING;
		}
		getLog().taskEnded(result, message);
	}

	/** The connections to the database that is backed up. */
	protected ConnectionPool pool() {
		return ConnectionPoolRegistry.getDefaultConnectionPool();
	}

}
