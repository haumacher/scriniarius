/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.kind.migration;

import static com.top_logic.basic.db.sql.SQLFactory.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;

import com.top_logic.basic.Log;
import com.top_logic.basic.LongID;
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
import com.top_logic.basic.config.annotation.Nullable;
import com.top_logic.basic.db.sql.CompiledStatement;
import com.top_logic.basic.db.sql.SQLExpression;
import com.top_logic.basic.sql.DBType;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.sql.SQLH;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey.LiteralKey;
import com.top_logic.dob.meta.BasicTypes;
import com.top_logic.dob.meta.MOClass;
import com.top_logic.dob.meta.MOReference;
import com.top_logic.dob.meta.MOReference.ReferencePart;
import com.top_logic.dob.meta.MOStructure;
import com.top_logic.element.model.i18n.I18NAttributeStorage;
import com.top_logic.element.model.migration.model.CreateTLObjectProcessor;
import com.top_logic.knowledge.service.Revision;
import com.top_logic.knowledge.service.db2.AbstractFlexDataManager;
import com.top_logic.knowledge.service.db2.DestinationReference;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.layout.scripting.recorder.ref.ApplicationObjectUtil;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.BranchIdType;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.QualifiedPartName;
import com.top_logic.model.migration.data.QualifiedTypeName;
import com.top_logic.model.migration.data.Type;
import com.top_logic.model.migration.data.TypePart;

/**
 * Creates an object for each constant of an enumeration, and refers to it wherever the constant was referred to.
 *
 * <p>
 * This happens in all revisions, since the enumeration is deleted afterwards: what is restored from the history comes
 * back with the object. A constant without an object leaves the reference empty.
 * </p>
 *
 * <p>
 * Without the enumeration this has been done before, and nothing changes. An object that is there already, known by its
 * English name, is not created again.
 * </p>
 */
public class ConstantsToKinds extends AbstractConfiguredInstance<ConstantsToKinds.Config> implements MigrationProcessor {

	static final String TABLE = "GenericObject";

	private static final Locale LANGUAGE = Locale.ENGLISH;

	/**
	 * Configuration options for {@link ConstantsToKinds}.
	 */
	public interface Config extends PolymorphicConfiguration<ConstantsToKinds> {

		/**
		 * The reference whose values are replaced.
		 */
		@Mandatory
		QualifiedPartName getReference();

		/**
		 * The enumeration that is replaced.
		 */
		@Mandatory
		QualifiedTypeName getEnumeration();

		/**
		 * The type of the objects, which has the attributes "name", "explanation" and "icon".
		 */
		@Mandatory
		QualifiedTypeName getType();

		/**
		 * The objects to create.
		 */
		@DefaultContainer
		@EntryTag("kind")
		List<KindConfig> getKinds();

	}

	/**
	 * An object to create.
	 */
	public interface KindConfig extends ConfigurationItem {

		/**
		 * The constant it replaces, none for a kind there was no constant for.
		 */
		@Nullable
		String getConstant();

		/**
		 * Its name.
		 */
		@Mandatory
		ResKey getName();

		/**
		 * What belongs to it.
		 */
		@Mandatory
		ResKey getExplanation();

		/**
		 * Its icon, encoded.
		 */
		@Mandatory
		String getIcon();

	}

	/**
	 * Creates a {@link ConstantsToKinds} from configuration.
	 */
	public ConstantsToKinds(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public void doMigration(MigrationContext context, Log log, PooledConnection connection) {
		try {
			Util util = context.getSQLUtils();
			Type enumeration = util.getTLTypeOrNull(connection, getConfig().getEnumeration());
			if (enumeration == null) {
				log.info("No enumeration '" + getConfig().getEnumeration().getName() + "', its values are replaced already.");
				return;
			}
			Map<String, TLID> kinds = createKinds(context, log, connection, getConfig().getType(), getConfig().getKinds());
			replaceLinks(context, log, connection, enumeration, kinds);
		} catch (SQLException | MigrationException ex) {
			log.error("Replacing the values of '" + getConfig().getReference().getName() + "' failed.", ex);
		}
	}

	/**
	 * Creates the objects that are not there yet.
	 *
	 * @return The objects by the constants they replace.
	 */
	static Map<String, TLID> createKinds(MigrationContext context, Log log, PooledConnection connection, QualifiedTypeName typeName,
			List<KindConfig> kinds) throws SQLException, MigrationException {
		Util util = context.getSQLUtils();
		Type type = util.getTLTypeOrFail(connection, typeName);
		TypePart name = util.getTLTypePart(connection, type, "name");
		TypePart explanation = util.getTLTypePart(connection, type, "explanation");
		MOClass texts = (MOClass) context.getSchemaRepository().getType(I18NAttributeStorage.I18N_STORAGE_KO_TYPE);

		CreateTLObjectProcessor.Config creation = TypedConfiguration.newConfigItem(CreateTLObjectProcessor.Config.class);
		creation.setTable(TABLE);
		creation.setType(typeName);
		CreateTLObjectProcessor creator =
			new CreateTLObjectProcessor(SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY, creation);

		Map<String, TLID> present = present(util, connection, texts, name);
		Map<String, TLID> result = new HashMap<>();
		int created = 0;
		for (KindConfig config : kinds) {
			TLID id = present.get(translations(config.getName()).get(LANGUAGE));
			if (id == null) {
				BranchIdType kind = creator.createObject(context, connection);
				insertTexts(util, connection, texts, kind, name, config.getName());
				insertTexts(util, connection, texts, kind, explanation, config.getExplanation());
				insertValue(util, connection, kind.getBranch(), kind.getID(), "icon", config.getIcon());
				id = kind.getID();
				created++;
			}
			if (config.getConstant() != null) {
				result.put(config.getConstant(), id);
			}
		}
		if (created > 0) {
			context.invalidateXRef(texts);
			context.invalidateXRef((MOStructure) context.getSchemaRepository().getType(TABLE));
		}
		log.info("Created " + created + " objects of type '" + typeName.getName() + "'.");
		return result;
	}

	/** The objects that are there, by their English names. */
	static Map<String, TLID> present(Util util, PooledConnection connection, MOClass texts, TypePart name)
			throws SQLException {
		CompiledStatement select = query(
			parameters(util.branchParamDef(), parameterDef(DBType.ID, "attribute"), parameterDef(DBType.STRING, "lang")),
			select(
				columns(
					columnDef(referenceColumn(texts, I18NAttributeStorage.OBJECT_ATTRIBUTE_NAME, ReferencePart.name)),
					columnDef(valueColumn(texts, I18NAttributeStorage.VALUE_ATTRIBUTE_NAME))),
				table(texts.getDBMapping().getDBName()),
				and(
					util.eqBranch(),
					Util.eqCurrent(),
					eqSQL(
						column(referenceColumn(texts, I18NAttributeStorage.META_ATTRIBUTE_ATTRIBUTE_NAME, ReferencePart.name)),
						parameter(DBType.ID, "attribute")),
					eqSQL(
						column(valueColumn(texts, I18NAttributeStorage.LANGUAGE_ATTRIBUTE_NAME)),
						parameter(DBType.STRING, "lang"))))).toSql(connection.getSQLDialect());
		Map<String, TLID> result = new HashMap<>();
		try (ResultSet rows =
			select.executeQuery(connection, name.getBranch(), name.getDefinition(), LANGUAGE.getLanguage())) {
			while (rows.next()) {
				result.put(rows.getString(2), LongID.valueOf(rows.getLong(1)));
			}
		}
		return result;
	}

	/** Stores the translations of an attribute the object has none of. */
	static void insertTexts(Util util, PooledConnection connection, MOClass texts, BranchIdType object, TypePart attribute,
			ResKey text) throws SQLException {
		long revision = util.getRevCreate(connection);
		CompiledStatement insert = query(
			parameters(
				util.branchParamDef(),
				parameterDef(DBType.ID, "id"),
				parameterDef(DBType.LONG, "revision"),
				parameterDef(DBType.STRING, "objectType"),
				parameterDef(DBType.ID, "object"),
				parameterDef(DBType.ID, "attribute"),
				parameterDef(DBType.STRING, "lang"),
				parameterDef(DBType.CLOB, "text")),
			insert(
				table(texts.getDBMapping().getDBName()),
				Util.listWithoutNull(columnNames(
					util.branchColumnOrNull(),
					BasicTypes.IDENTIFIER_DB_NAME,
					BasicTypes.REV_MIN_DB_NAME,
					BasicTypes.REV_MAX_DB_NAME,
					BasicTypes.REV_CREATE_DB_NAME,
					referenceColumn(texts, I18NAttributeStorage.OBJECT_ATTRIBUTE_NAME, ReferencePart.type),
					referenceColumn(texts, I18NAttributeStorage.OBJECT_ATTRIBUTE_NAME, ReferencePart.name),
					referenceColumn(texts, I18NAttributeStorage.META_ATTRIBUTE_ATTRIBUTE_NAME, ReferencePart.name),
					valueColumn(texts, I18NAttributeStorage.LANGUAGE_ATTRIBUTE_NAME),
					valueColumn(texts, I18NAttributeStorage.VALUE_ATTRIBUTE_NAME))),
				Util.listWithoutNull(expressions(
					util.branchParamOrNull(),
					parameter(DBType.ID, "id"),
					parameter(DBType.LONG, "revision"),
					literalLong(Revision.CURRENT_REV),
					parameter(DBType.LONG, "revision"),
					parameter(DBType.STRING, "objectType"),
					parameter(DBType.ID, "object"),
					parameter(DBType.ID, "attribute"),
					parameter(DBType.STRING, "lang"),
					parameter(DBType.CLOB, "text"))))).toSql(connection.getSQLDialect());
		for (Entry<Locale, String> translation : translations(text).entrySet()) {
			insert.executeUpdate(connection, object.getBranch(), util.newID(connection), revision, object.getTable(), object.getID(),
				attribute.getDefinition(), translation.getKey().getLanguage(), translation.getValue());
		}
	}

	/** Stores a short text as the value of an attribute the object has none of. */
	static void insertValue(Util util, PooledConnection connection, long branch, TLID object, String attribute, String value)
			throws SQLException {
		CompiledStatement insert = query(
			parameters(
				util.branchParamDef(),
				parameterDef(DBType.STRING, "type"),
				parameterDef(DBType.ID, "id"),
				parameterDef(DBType.LONG, "revision"),
				parameterDef(DBType.STRING, "attribute"),
				parameterDef(DBType.STRING, "value")),
			insert(
				table(AbstractFlexDataManager.FLEX_DATA_DB_NAME),
				Util.listWithoutNull(columnNames(
					util.branchColumnOrNull(),
					AbstractFlexDataManager.TYPE_DBNAME,
					AbstractFlexDataManager.IDENTIFIER_DBNAME,
					BasicTypes.REV_MIN_DB_NAME,
					BasicTypes.REV_MAX_DB_NAME,
					AbstractFlexDataManager.ATTRIBUTE_DBNAME,
					AbstractFlexDataManager.DATA_TYPE_DBNAME,
					AbstractFlexDataManager.VARCHAR_DATA_DBNAME)),
				Util.listWithoutNull(expressions(
					util.branchParamOrNull(),
					parameter(DBType.STRING, "type"),
					parameter(DBType.ID, "id"),
					parameter(DBType.LONG, "revision"),
					literalLong(Revision.CURRENT_REV),
					parameter(DBType.STRING, "attribute"),
					literal(DBType.INT, AbstractFlexDataManager.STRING_TYPE),
					parameter(DBType.STRING, "value"))))).toSql(connection.getSQLDialect());
		insert.executeUpdate(connection, branch, TABLE, object, util.getRevCreate(connection), attribute, value);
	}

	private void replaceLinks(MigrationContext context, Log log, PooledConnection connection, Type enumeration,
			Map<String, TLID> kinds) throws SQLException, MigrationException {
		Util util = context.getSQLUtils();
		TLID reference = util.getTLTypePartOrFail(connection, getConfig().getReference()).getDefinition();
		String table = SQLH.mangleDBName(ApplicationObjectUtil.WRAPPER_ATTRIBUTE_ASSOCIATION);
		String type = Util.refType(DestinationReference.REFERENCE_DEST_NAME);
		String id = Util.refID(DestinationReference.REFERENCE_DEST_NAME);
		SQLExpression ofReference =
			eqSQL(column(Util.refID(ApplicationObjectUtil.META_ATTRIBUTE_ATTR)), literal(DBType.ID, reference));

		int removed = 0;
		for (TypePart constant : util.getTLTypeParts(connection, enumeration)) {
			TLID kind = kinds.get(constant.getPartName());
			SQLExpression toConstant = and(
				ofReference,
				eqSQL(column(type), literalString(constant.getTable())),
				eqSQL(column(id), literal(DBType.ID, constant.getID())));
			if (kind == null) {
				removed += query(delete(table(table), toConstant)).toSql(connection.getSQLDialect()).executeUpdate(connection);
			} else {
				int replaced = query(update(
					table(table),
					toConstant,
					columnNames(type, id),
					expressions(literalString(TABLE), literal(DBType.ID, kind)))).toSql(connection.getSQLDialect())
						.executeUpdate(connection);
				log.info("Replaced '" + constant.getPartName() + "' in " + replaced + " values.");
			}
		}
		log.info("Removed " + removed + " values without a kind.");
		context.invalidateXRef(
			(MOStructure) context.getSchemaRepository().getType(ApplicationObjectUtil.WRAPPER_ATTRIBUTE_ASSOCIATION));
	}

	private static Map<Locale, String> translations(ResKey text) {
		return ((LiteralKey) text).getTranslations();
	}

	private static String referenceColumn(MOClass table, String attribute, ReferencePart part) {
		return ((MOReference) table.getAttribute(attribute)).getColumn(part).getDBName();
	}

	private static String valueColumn(MOClass table, String attribute) {
		return table.getAttribute(attribute).getDbMapping()[0].getDBName();
	}

}
