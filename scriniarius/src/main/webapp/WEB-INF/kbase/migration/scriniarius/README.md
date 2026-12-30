# Migrations of this module

Each `*.migration.xml` in this folder is one version of the migration module named like this folder.
The migrations form a chain: each one names in its `dependencies` the latest version of every module it
builds on, its own predecessor in this folder included. A migration runs once, at the first start of an
application version that contains it.

## Creating a migration

Create a new migration with `com.top_logic.knowledge.service.migration.CreateMigrationScriptTemplate
--name <name>`, e.g. with the launch configuration *Create migration template* in `bin/launch`. It
writes the file with the current dependencies (and `dropped-dependencies` / `added-dependencies` where
needed). Do not copy dependency lists by hand.

## A migration refers only to what a migration has created

An installation can be updated from **1.6.0** on, also over several versions at once. All pending migrations
then run one after the other, and only after the last one the automatic upgrade of the model creates what the
model has and the database lacks. So a migration must not refer to a type or an attribute that only this
upgrade creates: it works for whoever starts every version, and fails for all others.

 * A new type or attribute gets a migration that creates it, even if the automatic upgrade would do so.
 * A migration refers only to what 1.6.0 has or what a migration before it creates.

`TestUpdate` proves it: it starts the application on a database of 1.6.0, which lacks everything that came later.
The older migrations `Office_files` and `Deleted_documents` break the rule for databases from before 1.6.0; they
stay as they are, and `doc/debian.md` tells how such an installation is updated. `CheckedMigrationService` refuses
such a database before the first step, since a migration that fails in the middle leaves one on which no version starts.

## Migrations must be idempotent

A migration must leave the database in the same state, whether it finds its result already there or
not. It meets a database that already has part or all of its result:

 * when the automatic model upgrade has already created the model elements it creates,
 * when an application lists the module in `minimum-modules` and its migrations run from the start,
 * when a step of an interrupted migration is repeated at the next start.

The model processors (`create-*`, `add-class-generalizations`, `add-annotations`,
`remove-annotations`, `delete-*`, `update-*`) skip what already exists or is already missing. Processors
that change data (e.g. `create-object`, `sql`) are not idempotent by themselves: guard them, e.g. with
`if-tables-undeclared`, or write the SQL so that a repetition changes nothing.

## Startup actions work on the newest model

A startup action (`startup-actions`) runs after the start, on the model of the newest version and not on
that of its own migration, and each one is committed in a transaction of its own. A database that skips
versions therefore fails to start, every time, if the action of an older migration changes an object to
which only a later migration gives what the newest model requires of it.

So when a new version requires something of existing objects (a mandatory attribute, a constraint) that a
startup action has to provide, that action also does what the actions of the older migrations do to the
same objects, before or together with its own work, and the older migrations lose these actions. It has to
be idempotent, since a database may have done the older part already. Example: the action of `Areas`
includes that of `Persons_are_contacts`.

`TestAreasMigration.testAllStartupActions` runs all startup actions of the module in order on objects of a
former version. A new requirement extends the objects it starts from.

## When migrations do not run

A database without a stored version of this module treats the module as new and skips its migrations.
An application whose database already holds data of the module, but no version of it (e.g. because the
module became a migration module later), lists the module in `minimum-modules` of the
`MigrationService`.

## Further reading

The developer articles `persistency/migrations` and `persistency/type-systems` (`read_doc` of the
`tl-mcp` tools, or the *Documentation* window of a running application).
