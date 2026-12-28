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
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.config.TypedConfiguration;
import com.top_logic.basic.config.annotation.DefaultContainer;
import com.top_logic.basic.config.annotation.EntryTag;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.sql.DBType;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.sql.SQLH;
import com.top_logic.basic.util.ResKey;
import com.top_logic.dob.meta.BasicTypes;
import com.top_logic.dob.meta.MOClass;
import com.top_logic.dob.meta.MOStructure;
import com.top_logic.element.model.i18n.I18NAttributeStorage;
import com.top_logic.element.model.migration.model.CreateTLObjectProcessor;
import com.top_logic.knowledge.service.Revision;
import com.top_logic.knowledge.service.db2.DestinationReference;
import com.top_logic.knowledge.service.db2.SourceReference;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.knowledge.util.OrderedLinkUtil;
import com.top_logic.layout.scripting.recorder.ref.ApplicationObjectUtil;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.BranchIdType;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.QualifiedPartName;
import com.top_logic.model.migration.data.QualifiedTypeName;
import com.top_logic.model.migration.data.Type;
import com.top_logic.model.migration.data.TypePart;

/**
 * Gives the kinds of documents the values their documents may state, those that still have the English name they came
 * with and no value yet.
 */
public class KindValues extends AbstractConfiguredInstance<KindValues.Config> implements MigrationProcessor {

	private static final String TABLE = ConstantsToKinds.TABLE;

	private static final String CHILDREN = ApplicationObjectUtil.STRUCTURE_CHILD_ASSOCIATION;

	private static final String LINKS = ApplicationObjectUtil.WRAPPER_ATTRIBUTE_ASSOCIATION;

	private static final String SORT_ORDER = "SORT_ORDER";

	/**
	 * Configuration options for {@link KindValues}.
	 */
	public interface Config extends PolymorphicConfiguration<KindValues> {

		/**
		 * The reference of a kind to its values.
		 */
		@Mandatory
		QualifiedPartName getReference();

		/**
		 * The type of the values, which has the attributes "name", "explanation" and "type".
		 */
		@Mandatory
		QualifiedTypeName getType();

		/**
		 * The enumeration of the types a value can have.
		 */
		@Mandatory
		QualifiedTypeName getValueTypes();

		/**
		 * The kinds with their values.
		 */
		@DefaultContainer
		@EntryTag("kind")
		List<KindConfig> getKinds();

	}

	/**
	 * The values of a kind.
	 */
	public interface KindConfig extends ConfigurationItem {

		/**
		 * The English name of the kind.
		 */
		@Mandatory
		String getName();

		/**
		 * Its values, in their order.
		 */
		@DefaultContainer
		@EntryTag("value")
		List<ValueConfig> getValues();

	}

	/**
	 * A value to create.
	 */
	public interface ValueConfig extends ConfigurationItem {

		/**
		 * Its name.
		 */
		@Mandatory
		ResKey getName();

		/**
		 * What it is.
		 */
		@Mandatory
		ResKey getExplanation();

		/**
		 * The name of the constant for its type.
		 */
		@Mandatory
		String getType();

	}

	/**
	 * Creates a {@link KindValues} from configuration.
	 */
	public KindValues(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public void doMigration(MigrationContext context, Log log, PooledConnection connection) {
		try {
			createValues(context, log, connection);
		} catch (SQLException | MigrationException ex) {
			log.error("Creating the values '" + getConfig().getReference().getName() + "' failed.", ex);
		}
	}

	private void createValues(MigrationContext context, Log log, PooledConnection connection) throws SQLException, MigrationException {
		Util util = context.getSQLUtils();
		TypePart reference = util.getTLTypePartOrFail(connection, getConfig().getReference());
		Type type = util.getTLTypeOrFail(connection, getConfig().getType());
		TypePart name = util.getTLTypePart(connection, type, "name");
		TypePart explanation = util.getTLTypePart(connection, type, "explanation");
		TypePart valueType = util.getTLTypePart(connection, type, "type");
		Type valueTypes = util.getTLTypeOrFail(connection, getConfig().getValueTypes());
		MOClass texts = (MOClass) context.getSchemaRepository().getType(I18NAttributeStorage.I18N_STORAGE_KO_TYPE);
		Map<String, TLID> kinds = ConstantsToKinds.present(util, connection, texts, util.getTLTypePart(connection,
			util.getTLTypeOrFail(connection, getConfig().getReference().getOwner()), "name"));

		CreateTLObjectProcessor.Config creation = TypedConfiguration.newConfigItem(CreateTLObjectProcessor.Config.class);
		creation.setTable(TABLE);
		creation.setType(getConfig().getType());
		CreateTLObjectProcessor creator =
			new CreateTLObjectProcessor(SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY, creation);

		boolean created = false;
		for (KindConfig config : getConfig().getKinds()) {
			TLID kind = kinds.get(config.getName());
			if (kind == null || hasValues(util, connection, reference, kind)) {
				continue;
			}
			int order = 0;
			for (ValueConfig valueConfig : config.getValues()) {
				BranchIdType value = creator.createObject(context, connection);
				ConstantsToKinds.insertTexts(util, connection, texts, value, name, valueConfig.getName());
				ConstantsToKinds.insertTexts(util, connection, texts, value, explanation, valueConfig.getExplanation());
				TypePart constant = util.getTLTypePart(connection, valueTypes, valueConfig.getType());
				insertLink(util, connection, LINKS, valueType, value.getID(), constant.getTable(), constant.getID(), null);
				order += OrderedLinkUtil.APPEND_INC;
				insertLink(util, connection, CHILDREN, reference, kind, TABLE, value.getID(), Integer.valueOf(order));
			}
			created = true;
			log.info("Gave the kind '" + config.getName() + "' " + config.getValues().size() + " values.");
		}
		if (created) {
			context.invalidateXRef(texts);
			for (String table : List.of(TABLE, LINKS, CHILDREN)) {
				context.invalidateXRef((MOStructure) context.getSchemaRepository().getType(table));
			}
		}
	}

	private static boolean hasValues(Util util, PooledConnection connection, TypePart reference, TLID kind) throws SQLException {
		try (ResultSet rows = query(
			parameters(util.branchParamDef()),
			select(
				columns(columnDef(BasicTypes.IDENTIFIER_DB_NAME)),
				table(SQLH.mangleDBName(CHILDREN)),
				and(
					util.eqBranch(),
					Util.eqCurrent(),
					eqSQL(column(Util.refID(ApplicationObjectUtil.META_ATTRIBUTE_ATTR)), literal(DBType.ID, reference.getDefinition())),
					eqSQL(column(Util.refID(SourceReference.REFERENCE_SOURCE_NAME)), literal(DBType.ID, kind)))))
						.toSql(connection.getSQLDialect()).executeQuery(connection, reference.getBranch())) {
			return rows.next();
		}
	}

	/** Makes an object of {@link ConstantsToKinds#TABLE} refer to another one. */
	private static void insertLink(Util util, PooledConnection connection, String table, TypePart reference, TLID source,
			String targetTable, TLID target, Integer order) throws SQLException {
		Long revision = Long.valueOf(util.getRevCreate(connection));
		query(
			parameters(
				util.branchParamDef(),
				parameterDef(DBType.ID, "id"),
				parameterDef(DBType.LONG, "revision"),
				parameterDef(DBType.ID, "source"),
				parameterDef(DBType.STRING, "targetTable"),
				parameterDef(DBType.ID, "target"),
				parameterDef(DBType.ID, "reference"),
				parameterDef(DBType.INT, "order")),
			insert(
				table(SQLH.mangleDBName(table)),
				Util.listWithoutNull(columnNames(
					util.branchColumnOrNull(),
					BasicTypes.IDENTIFIER_DB_NAME,
					BasicTypes.REV_MIN_DB_NAME,
					BasicTypes.REV_MAX_DB_NAME,
					BasicTypes.REV_CREATE_DB_NAME,
					Util.refType(SourceReference.REFERENCE_SOURCE_NAME),
					Util.refID(SourceReference.REFERENCE_SOURCE_NAME),
					Util.refType(DestinationReference.REFERENCE_DEST_NAME),
					Util.refID(DestinationReference.REFERENCE_DEST_NAME),
					Util.refID(ApplicationObjectUtil.META_ATTRIBUTE_ATTR),
					SORT_ORDER)),
				Util.listWithoutNull(expressions(
					util.branchParamOrNull(),
					parameter(DBType.ID, "id"),
					parameter(DBType.LONG, "revision"),
					literalLong(Revision.CURRENT_REV),
					parameter(DBType.LONG, "revision"),
					literalString(TABLE),
					parameter(DBType.ID, "source"),
					parameter(DBType.STRING, "targetTable"),
					parameter(DBType.ID, "target"),
					parameter(DBType.ID, "reference"),
					parameter(DBType.INT, "order"))))).toSql(connection.getSQLDialect())
						.executeUpdate(connection, reference.getBranch(), util.newID(connection), revision, source, targetTable,
							target, reference.getDefinition(), order);
	}

}
