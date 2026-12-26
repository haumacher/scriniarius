/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.area.migration;

import static com.top_logic.basic.db.sql.SQLFactory.*;

import java.sql.ResultSet;
import java.sql.SQLException;

import com.top_logic.basic.Log;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.db.sql.CompiledStatement;
import com.top_logic.basic.sql.DBType;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.sql.SQLH;
import com.top_logic.dob.meta.BasicTypes;
import com.top_logic.knowledge.service.Revision;
import com.top_logic.knowledge.service.db2.SourceReference;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.layout.scripting.recorder.ref.ApplicationObjectUtil;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.QualifiedPartName;
import com.top_logic.model.migration.data.TypePart;

/**
 * Warns when dossiers were left to their members: with the areas, a dossier has none, and its
 * documents are open to all users.
 *
 * <p>
 * The members are counted before the model loses them, so this runs in front of the deletion of the
 * reference.
 * </p>
 */
public class CountMembers extends AbstractConfiguredInstance<CountMembers.Config> implements MigrationProcessor {

	/**
	 * Configuration options for {@link CountMembers}.
	 */
	public interface Config extends PolymorphicConfiguration<CountMembers> {

		/**
		 * The reference of a dossier to its members.
		 */
		@Mandatory
		QualifiedPartName getReference();

	}

	/**
	 * Creates a {@link CountMembers} from configuration.
	 */
	public CountMembers(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public void doMigration(MigrationContext context, Log log, PooledConnection connection) {
		try {
			int count = count(context.getSQLUtils(), connection);
			if (count > 0) {
				log.info(count + " dossiers had members. These no longer decide who sees a dossier: the dossiers and "
					+ "their documents are now open to all users, in the area 'Archiv'. Give this area members, or "
					+ "move the documents to an area that has some.", Log.WARN);
			}
		} catch (SQLException | MigrationException ex) {
			log.error("Counting the dossiers with members failed.", ex);
		}
	}

	/** The number of objects that currently have a value in the reference. */
	public int count(Util util, PooledConnection connection) throws SQLException, MigrationException {
		TypePart members = util.getTLTypePartOrFail(connection, getConfig().getReference());
		CompiledStatement links = query(
			parameters(util.branchParamDef(), parameterDef(DBType.ID, "reference"), parameterDef(DBType.LONG, "current")),
			selectDistinct(
				columns(columnDef(util.refID(SourceReference.REFERENCE_SOURCE_NAME))),
				table(SQLH.mangleDBName(ApplicationObjectUtil.WRAPPER_ATTRIBUTE_ASSOCIATION)),
				and(
					util.eqBranch(),
					eqSQL(column(util.refID(ApplicationObjectUtil.META_ATTRIBUTE_ATTR)), parameter(DBType.ID, "reference")),
					eqSQL(column(BasicTypes.REV_MAX_DB_NAME), parameter(DBType.LONG, "current"))))).toSql(connection.getSQLDialect());
		int result = 0;
		try (ResultSet rows = links.executeQuery(connection, members.getBranch(), members.getID(), Revision.CURRENT_REV)) {
			while (rows.next()) {
				result++;
			}
		}
		return result;
	}

}
