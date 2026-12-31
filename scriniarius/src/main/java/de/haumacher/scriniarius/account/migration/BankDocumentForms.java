/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account.migration;

import static com.top_logic.basic.db.sql.SQLFactory.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import com.top_logic.basic.Log;
import com.top_logic.basic.LongID;
import com.top_logic.basic.TLID;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.db.sql.SQLExpression;
import com.top_logic.basic.sql.DBType;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.basic.sql.SQLH;
import com.top_logic.dob.meta.BasicTypes;
import com.top_logic.dob.meta.MOClass;
import com.top_logic.dob.meta.MOReference;
import com.top_logic.dob.meta.MOReference.ReferencePart;
import com.top_logic.dob.meta.MOStructure;
import com.top_logic.knowledge.service.db2.DestinationReference;
import com.top_logic.knowledge.service.db2.PersistentObject;
import com.top_logic.knowledge.service.db2.SourceReference;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.layout.scripting.recorder.ref.ApplicationObjectUtil;
import com.top_logic.model.migration.Util;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.Module;
import com.top_logic.model.migration.data.Type;
import com.top_logic.model.migration.data.TypePart;

/**
 * Makes of what is stored about a document of a bank the form for its kind, with all it has: an object gets the type that follows
 * from its kind, and its links become those of the attributes this type has. Its values need nothing, they are stored by the names
 * of the attributes.
 *
 * <p>
 * The former attributes are deleted after that. Without them, there is nothing to do.
 * </p>
 */
public class BankDocumentForms extends AbstractConfiguredInstance<PolymorphicConfiguration<BankDocumentForms>> implements MigrationProcessor {

	private static final String TABLE = "GenericObject";

	private static final String CHILDREN = ApplicationObjectUtil.STRUCTURE_CHILD_ASSOCIATION;

	private static final String LINKS = ApplicationObjectUtil.WRAPPER_ATTRIBUTE_ASSOCIATION;

	private static final Set<String> OF_ACCOUNT = Set.of("accountStatement", "accountExport");

	private static final Set<String> OF_PORTFOLIO = Set.of("depotStatement", "depotValuation", "holding");

	/** One about an account has no portfolio, and nothing that could be lost. It gets the right form when it is read again. */
	private static final String COSTS = "costReport";

	/** How many objects are changed at once. */
	private static final int CHUNK = 500;

	/**
	 * Creates a {@link BankDocumentForms} from configuration.
	 */
	public BankDocumentForms(InstantiationContext context, PolymorphicConfiguration<BankDocumentForms> config) {
		super(context, config);
	}

	@Override
	public void doMigration(MigrationContext context, Log log, PooledConnection connection) {
		try {
			new Change(context, connection).perform(log);
		} catch (SQLException | MigrationException ex) {
			log.error("Creating the forms of the documents of banks failed.", ex);
		}
	}

	private static final class Change {

		private final MigrationContext _context;

		private final PooledConnection _connection;

		private final Util _util;

		private final Module _module;

		Change(MigrationContext context, PooledConnection connection) throws SQLException, MigrationException {
			_context = context;
			_connection = connection;
			_util = context.getSQLUtils();
			_module = _util.getTLModuleOrFail(connection, "scriniarius");
		}

		void perform(Log log) throws SQLException, MigrationException {
			Type former = type("BankDocument");
			TypePart undecided = part("BankDocument", "undecidedLines");
			TypePart account = part("BankDocument", "account");
			TypePart portfolio = part("BankDocument", "portfolio");
			TypePart positions = part("BankDocument", "positions");
			if (undecided != null && account != null && portfolio != null && positions != null) {
				Map<String, Set<TLID>> byType = byType(former, sources(LINKS, portfolio), sources(CHILDREN, positions));
				for (Map.Entry<String, Set<TLID>> objects : byType.entrySet()) {
					setType(objects.getValue(), former, type(objects.getKey()));
					log.info("Gave " + objects.getValue().size() + " documents the type '" + objects.getKey() + "'.");
				}
				Set<TLID> statements = byType.get("AccountStatement");
				Set<TLID> portfolios = byType.get("PortfolioStatement");
				Set<TLID> securities = new HashSet<>(byType.get("SecuritiesDocument"));
				securities.addAll(portfolios);

				setType(targets(CHILDREN, undecided, statements), type("UndecidedLine"), type("StatementLine"));
				moveLinks(CHILDREN, undecided, part("AccountStatement", "lines"), statements);
				moveLinks(CHILDREN, undecided, part("SecuritiesDocument", "undecidedLines"), securities);
				moveLinks(CHILDREN, positions, part("PortfolioStatement", "positions"), portfolios);
				moveLinks(LINKS, account, part("AccountStatement", "account"), statements);
				moveLinks(LINKS, portfolio, part("SecuritiesDocument", "portfolio"), securities);
			}
			TypePart candidates = part("UndecidedLine", "candidates");
			if (candidates != null) {
				moveLinks(LINKS, candidates, part("DocumentLine", "candidates"), null);
			}
			for (String table : List.of(TABLE, LINKS, CHILDREN)) {
				_context.invalidateXRef((MOStructure) _context.getSchemaRepository().getType(table));
			}
		}

		private Type type(String name) throws SQLException, MigrationException {
			return _util.getTLTypeOrFail(_connection, _module, name);
		}

		private TypePart part(String type, String name) throws SQLException, MigrationException {
			return _util.getTLTypePart(_connection, type(type), name);
		}

		/** All objects of the type that were ever there, by the name of the type they get. */
		private Map<String, Set<TLID>> byType(Type former, Set<TLID> withPortfolio, Set<TLID> withPositions) throws SQLException, MigrationException {
			Map<TLID, String> names = new HashMap<>();
			for (String kind : List.of("accountStatement", "accountExport", "depotStatement", "depotValuation", "holding", COSTS)) {
				TypePart constant = _util.getTLTypePart(_connection, type("BankDocumentKind"), kind);
				if (constant != null) {
					names.put(constant.getID(), kind);
				}
			}
			// The last one counts, if the file was replaced by one of another kind.
			Map<TLID, String> kinds = new HashMap<>();
			links(LINKS, part("BankDocument", "kind"), (part, kind) -> kinds.put(part, names.getOrDefault(kind, "")));

			Map<String, Set<TLID>> result = new LinkedHashMap<>();
			for (String type : List.of("AccountStatement", "SecuritiesDocument", "PortfolioStatement")) {
				result.put(type, new HashSet<>());
			}
			for (TLID object : objects(former)) {
				String kind = kinds.get(object);
				if (kind == null) {
					continue;
				}
				if (OF_ACCOUNT.contains(kind)) {
					result.get("AccountStatement").add(object);
				} else if (OF_PORTFOLIO.contains(kind) || withPositions.contains(object)) {
					result.get("PortfolioStatement").add(object);
				} else if (!kind.equals(COSTS) || withPortfolio.contains(object)) {
					result.get("SecuritiesDocument").add(object);
				}
			}
			return result;
		}

		private Set<TLID> objects(Type type) throws SQLException {
			Set<TLID> result = new HashSet<>();
			try (ResultSet rows = query(
				select(
					columns(columnDef(BasicTypes.IDENTIFIER_DB_NAME)),
					table(tableName()),
					eqSQL(column(typeColumn()), literal(DBType.ID, type.getID())))).toSql(_connection.getSQLDialect()).executeQuery(_connection)) {
				while (rows.next()) {
					result.add(LongID.valueOf(rows.getLong(1)));
				}
			}
			return result;
		}

		private Set<TLID> sources(String table, TypePart reference) throws SQLException {
			Set<TLID> result = new HashSet<>();
			links(table, reference, (source, target) -> result.add(source));
			return result;
		}

		private Set<TLID> targets(String table, TypePart reference, Set<TLID> sources) throws SQLException {
			Set<TLID> result = new HashSet<>();
			links(table, reference, (source, target) -> {
				if (sources.contains(source)) {
					result.add(target);
				}
			});
			return result;
		}

		/** All links the reference ever had, the present ones last. */
		private void links(String table, TypePart reference, BiConsumer<TLID, TLID> receiver) throws SQLException {
			try (ResultSet rows = query(
				select(
					columns(columnDef(source()), columnDef(Util.refID(DestinationReference.REFERENCE_DEST_NAME)), columnDef(BasicTypes.REV_MAX_DB_NAME)),
					table(SQLH.mangleDBName(table)),
					eqSQL(column(reference()), literal(DBType.ID, reference.getDefinition())),
					orders(order(false, column(BasicTypes.REV_MAX_DB_NAME))))).toSql(_connection.getSQLDialect()).executeQuery(_connection)) {
				while (rows.next()) {
					receiver.accept(LongID.valueOf(rows.getLong(1)), LongID.valueOf(rows.getLong(2)));
				}
			}
		}

		private void setType(Collection<TLID> objects, Type before, Type now) throws SQLException {
			for (List<TLID> some : chunks(objects)) {
				query(
					update(
						table(tableName()),
						and(
							eqSQL(column(typeColumn()), literal(DBType.ID, before.getID())),
							inSet(column(BasicTypes.IDENTIFIER_DB_NAME), some, DBType.ID)),
						columnNames(typeColumn()),
						expressions(literal(DBType.ID, now.getID())))).toSql(_connection.getSQLDialect()).executeUpdate(_connection);
			}
		}

		/** Makes the links of the objects those of the other reference, or if no objects are given, all links. */
		private void moveLinks(String table, TypePart before, TypePart now, Set<TLID> sources) throws SQLException {
			SQLExpression links = eqSQL(column(reference()), literal(DBType.ID, before.getDefinition()));
			if (sources == null) {
				moveLinks(table, links, now);
				return;
			}
			for (List<TLID> some : chunks(sources)) {
				moveLinks(table, and(links, inSet(column(source()), some, DBType.ID)), now);
			}
		}

		private void moveLinks(String table, SQLExpression links, TypePart now) throws SQLException {
			query(
				update(
					table(SQLH.mangleDBName(table)),
					links,
					columnNames(reference()),
					expressions(literal(DBType.ID, now.getDefinition())))).toSql(_connection.getSQLDialect()).executeUpdate(_connection);
		}

		private static List<List<TLID>> chunks(Collection<TLID> objects) {
			List<TLID> all = List.copyOf(objects);
			List<List<TLID>> result = new ArrayList<>();
			for (int n = 0; n < all.size(); n += CHUNK) {
				result.add(all.subList(n, Math.min(all.size(), n + CHUNK)));
			}
			return result;
		}

		private MOClass objectTable() {
			return (MOClass) _context.getSchemaRepository().getType(TABLE);
		}

		private String tableName() {
			return objectTable().getDBMapping().getDBName();
		}

		private String typeColumn() {
			return ((MOReference) objectTable().getAttribute(PersistentObject.T_TYPE_ATTR)).getColumn(ReferencePart.name).getDBName();
		}

		private static String reference() {
			return Util.refID(ApplicationObjectUtil.META_ATTRIBUTE_ATTR);
		}

		private static String source() {
			return Util.refID(SourceReference.REFERENCE_SOURCE_NAME);
		}

	}

}
