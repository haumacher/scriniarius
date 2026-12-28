/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing.migration;

import static com.top_logic.basic.db.sql.SQLFactory.*;

import java.sql.SQLException;

import com.top_logic.basic.Log;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.sql.DBType;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.dob.meta.BasicTypes;
import com.top_logic.dob.meta.MOClass;
import com.top_logic.dob.meta.MOReference;
import com.top_logic.dob.meta.MOReference.ReferencePart;
import com.top_logic.knowledge.service.db2.AbstractFlexDataManager;
import com.top_logic.knowledge.service.db2.PersistentObject;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.QualifiedPartName;
import com.top_logic.model.migration.data.Type;

/**
 * Makes the values of one property of a type those of another one, which has none yet.
 *
 * <p>
 * This happens in all revisions: what is restored from the history comes back with its value. Values are stored by the
 * name of their property, and the renaming of a property by the engine leaves them behind.
 * </p>
 *
 * <p>
 * Done again, there is nothing left to move, provided that nothing is stored for the former property any more.
 * </p>
 */
public class MoveValues extends AbstractConfiguredInstance<MoveValues.Config> implements MigrationProcessor {

	private static final String TABLE = "GenericObject";

	/**
	 * Configuration options for {@link MoveValues}.
	 */
	public interface Config extends PolymorphicConfiguration<MoveValues> {

		/**
		 * The property that has the values.
		 */
		@Mandatory
		QualifiedPartName getProperty();

		/**
		 * The name of the property of the same type that gets them.
		 */
		@Mandatory
		String getTo();

	}

	/**
	 * Creates a {@link MoveValues} from configuration.
	 */
	public MoveValues(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public void doMigration(MigrationContext context, Log log, PooledConnection connection) {
		QualifiedPartName property = getConfig().getProperty();
		try {
			Util util = context.getSQLUtils();
			Type type = util.getTLTypeOrFail(connection, property.getOwner());
			MOClass table = (MOClass) context.getPersistentRepository().getType(TABLE);
			String typeColumn =
				((MOReference) table.getAttribute(PersistentObject.T_TYPE_ATTR)).getColumn(ReferencePart.name).getDBName();

			int moved = query(
				parameters(util.branchParamDef()),
				update(
					table(AbstractFlexDataManager.FLEX_DATA_DB_NAME),
					and(
						util.eqBranch(),
						eqSQL(column(AbstractFlexDataManager.TYPE_DBNAME), literalString(TABLE)),
						eqSQL(column(AbstractFlexDataManager.ATTRIBUTE_DBNAME), literalString(property.getPartName())),
						inSetSelect(
							column(AbstractFlexDataManager.IDENTIFIER_DBNAME),
							selectDistinct(
								columns(columnDef(BasicTypes.IDENTIFIER_DB_NAME)),
								table(table.getDBMapping().getDBName()),
								eqSQL(column(typeColumn), literal(DBType.ID, type.getID()))))),
					columnNames(AbstractFlexDataManager.ATTRIBUTE_DBNAME),
					expressions(literalString(getConfig().getTo())))).toSql(connection.getSQLDialect())
						.executeUpdate(connection, type.getBranch());
			log.info("Moved " + moved + " values of '" + property.getName() + "' to '" + getConfig().getTo() + "'.");
		} catch (SQLException | MigrationException ex) {
			log.error("Moving the values of '" + property.getName() + "' failed.", ex);
		}
	}

}
