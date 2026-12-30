/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.update;

import java.sql.SQLException;
import java.util.List;

import com.top_logic.basic.Protocol;
import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProgress;
import com.top_logic.knowledge.service.migration.MigrationService;
import com.top_logic.knowledge.service.migration.MigrationUtil;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.Type;
import com.top_logic.util.TLContext;

/**
 * A {@link MigrationService} that refuses a database from before 1.6.0 while it is still unchanged.
 *
 * <p>
 * The migrations cannot update such a database, see the README in <code>kbase/migration/scriniarius</code>. They would fail
 * in the middle, and as each step is committed, neither the new nor the old version would start on it afterwards.
 * </p>
 */
public class CheckedMigrationService extends MigrationService {

	private static final String MODULE = "scriniarius";

	/**
	 * What a database that can be updated has. The versions of the modules do not tell: the last migration is the same from
	 * 1.4.0 to 1.6.0. This attribute came in between, and without a migration.
	 */
	private static final String TYPE = "Archive";

	private static final String ATTRIBUTE = "readingProblem";

	/**
	 * Creates a {@link CheckedMigrationService} from configuration.
	 */
	public CheckedMigrationService(InstantiationContext context, Config config) {
		super(context, config);
	}

	/** Called before the first step of a migration. */
	@Override
	protected MigrationContext createMigrationContext(Protocol log, PooledConnection connection) {
		MigrationContext context = super.createMigrationContext(log, connection);
		boolean tooOld;
		try {
			tooOld = isTooOld(context.getSQLUtils(), connection);
		} catch (SQLException | MigrationException | ConfigurationException ex) {
			throw log.fatal("Cannot tell whether the database can be updated. It was not changed.", ex);
		}
		if (tooOld) {
			throw log.fatal("The database is from a version of Scriniarius before 1.6.0 and cannot be updated directly."
				+ " It was not changed. Start Scriniarius 1.6.0 on it once, then this version.");
		}
		return context;
	}

	private static boolean isTooOld(Util util, PooledConnection connection)
			throws SQLException, MigrationException, ConfigurationException {
		if (MigrationProgress.read(connection) != null) {
			// Changed already: 1.6.0 would not start on it, the interrupted migration has to be completed.
			return false;
		}
		if (MigrationUtil.readStoredVersions(connection, List.of(MODULE)).isEmpty()) {
			// No data of the application.
			return false;
		}
		if (util.getTLModule(connection, TLContext.TRUNK_ID, MODULE) == null) {
			// A new installation: the versions are stored already, the types are not.
			return false;
		}
		Type archive = util.getTLTypeOrNull(connection, TLContext.TRUNK_ID, MODULE, TYPE);
		return archive == null || util.getTLTypePart(connection, archive, ATTRIBUTE) == null;
	}

}
