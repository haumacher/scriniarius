/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.kind.migration;

import static com.top_logic.basic.db.sql.SQLFactory.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.Log;
import com.top_logic.basic.TLID;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.DefaultContainer;
import com.top_logic.basic.config.annotation.EntryTag;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.sql.DBType;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.dob.meta.MOClass;
import com.top_logic.element.model.i18n.I18NAttributeStorage;
import com.top_logic.knowledge.service.db2.AbstractFlexDataManager;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.QualifiedPartName;
import com.top_logic.model.migration.data.TypePart;

/**
 * Gives the kinds of documents a pattern for the titles, those that still have the English name they came with and no
 * pattern yet.
 */
public class TitlePatterns extends AbstractConfiguredInstance<TitlePatterns.Config> implements MigrationProcessor {

	/**
	 * Configuration options for {@link TitlePatterns}.
	 */
	public interface Config extends PolymorphicConfiguration<TitlePatterns> {

		/**
		 * The property for the pattern.
		 */
		@Mandatory
		QualifiedPartName getProperty();

		/**
		 * The patterns.
		 */
		@DefaultContainer
		@EntryTag("kind")
		List<PatternConfig> getPatterns();

	}

	/**
	 * The pattern of a kind.
	 */
	public interface PatternConfig extends ConfigurationItem {

		/**
		 * The English name of the kind.
		 */
		@Mandatory
		String getName();

		/**
		 * Its pattern.
		 */
		@Mandatory
		String getPattern();

	}

	/**
	 * Creates a {@link TitlePatterns} from configuration.
	 */
	public TitlePatterns(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public void doMigration(MigrationContext context, Log log, PooledConnection connection) {
		QualifiedPartName property = getConfig().getProperty();
		try {
			Util util = context.getSQLUtils();
			TypePart name = util.getTLTypePart(connection, util.getTLTypeOrFail(connection, property.getOwner()), "name");
			MOClass texts = (MOClass) context.getSchemaRepository().getType(I18NAttributeStorage.I18N_STORAGE_KO_TYPE);
			Map<String, TLID> kinds = ConstantsToKinds.present(util, connection, texts, name);
			for (PatternConfig config : getConfig().getPatterns()) {
				TLID kind = kinds.get(config.getName());
				if (kind != null && !hasValue(util, connection, name.getBranch(), kind, property.getPartName())) {
					ConstantsToKinds.insertValue(util, connection, name.getBranch(), kind, property.getPartName(), config.getPattern());
					log.info("Gave the kind '" + config.getName() + "' a pattern for the titles.");
				}
			}
		} catch (SQLException | MigrationException ex) {
			log.error("Setting '" + property.getName() + "' failed.", ex);
		}
	}

	private static boolean hasValue(Util util, PooledConnection connection, long branch, TLID object, String attribute)
			throws SQLException {
		try (ResultSet rows = query(
			parameters(util.branchParamDef()),
			select(
				columns(columnDef(AbstractFlexDataManager.IDENTIFIER_DBNAME)),
				table(AbstractFlexDataManager.FLEX_DATA_DB_NAME),
				and(
					util.eqBranch(),
					Util.eqCurrent(),
					eqSQL(column(AbstractFlexDataManager.TYPE_DBNAME), literalString(ConstantsToKinds.TABLE)),
					eqSQL(column(AbstractFlexDataManager.IDENTIFIER_DBNAME), literal(DBType.ID, object)),
					eqSQL(column(AbstractFlexDataManager.ATTRIBUTE_DBNAME), literalString(attribute)))))
						.toSql(connection.getSQLDialect()).executeQuery(connection, branch)) {
			return rows.next();
		}
	}

}
