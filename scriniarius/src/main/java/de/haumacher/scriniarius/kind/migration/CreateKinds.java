/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.kind.migration;

import java.sql.SQLException;
import java.util.List;

import com.top_logic.basic.Log;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.DefaultContainer;
import com.top_logic.basic.config.annotation.EntryTag;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.sql.PooledConnection;
import com.top_logic.knowledge.service.migration.MigrationContext;
import com.top_logic.knowledge.service.migration.MigrationProcessor;
import com.top_logic.model.migration.data.MigrationException;
import com.top_logic.model.migration.data.QualifiedTypeName;

/**
 * Creates kinds of documents a new version brings along.
 *
 * <p>
 * One that is there already, known by its English name, is not created again.
 * </p>
 */
public class CreateKinds extends AbstractConfiguredInstance<CreateKinds.Config> implements MigrationProcessor {

	/**
	 * Configuration options for {@link CreateKinds}.
	 */
	public interface Config extends PolymorphicConfiguration<CreateKinds> {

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
		List<ConstantsToKinds.KindConfig> getKinds();

	}

	/**
	 * Creates a {@link CreateKinds} from configuration.
	 */
	public CreateKinds(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public void doMigration(MigrationContext context, Log log, PooledConnection connection) {
		try {
			ConstantsToKinds.createKinds(context, log, connection, getConfig().getType(), getConfig().getKinds());
		} catch (SQLException | MigrationException ex) {
			log.error("Creating objects of the type '" + getConfig().getType().getName() + "' failed.", ex);
		}
	}

}
