---
name: liquibase-migration
description: Add, change, or debug an Artemis Liquibase schema migration.
---

# Write a Liquibase migration

Migrations must work on PostgreSQL and MySQL and preserve the required schema invariants.

## Add a changelog

1. Trace the affected column through the entity, repositories, imports and deletion paths. Identify
   the existing rows to migrate and how to roll back. Check the
   [review requirements](../../documentation/docs/developer/guidelines/database.mdx#approval-process).
2. Run `date '+%Y%m%d%H%M%S'`. Create `src/main/resources/config/liquibase/changelog/<timestamp>_changelog.xml`.
   Use IDs such as `<timestamp>-01-add-result-index` and your username as author.
3. Include the file at the end of `src/main/resources/config/liquibase/master.xml` in chronological order.
   Check its prerequisites, including when picking a migration from a release branch.

Use `changelog/` even when the timestamp predates the baseline. Keep seed data and context-specific
changesets in `data/`. A fresh installation can record everything in `history/` without executing it.

**Leave the baseline and history alone for an ordinary migration.** Never regenerate a baseline
that any installation has recorded, including a Helios test server. Even the baseline tool's `--dry-run`
writes a file. For a separate consolidation task, follow
[migration consolidation](../../documentation/docs/developer/guidelines/database-migration-consolidation.mdx).

Keep merged changeset identities, forward changes and `modifySql` intact. Diagnose a mismatch against the
applied version. Never clear checksums to hide a difference. Add a new changeset to correct a forward change.
Comments and `<rollback>` bodies are outside that checksum. Check rollback corrections against actual data
because Liquibase reads the rollback from the file at rollback time.

Read [migration patterns](reference/migration-patterns.md) for worked examples.

## Which pattern do you need?

**Adding a nullable column, a table, or an index.** Straightforward. Write the changeset, add a
`<rollback>` if Liquibase cannot infer one.

**Adding a NOT NULL constraint to an existing column.** Review the data and the application
invariant first. If the constraint is required, backfill or remove invalid rows, verify that no
`NULL` values remain, and fail the migration if verification fails. Use the guarded `CONTINUE`
pattern only when the application remains correct with a nullable column and the changeset
explains that decision. Read `reference/migration-patterns.md` before writing it.

**Dropping or renaming a column that code still references.** Use expand and contract across two
releases, so that rolling the application back to the previous version still finds a schema it can
read and write. Reading is not the only way to depend on a column: one that the previous version never
selects can still appear in the `INSERT` and `UPDATE` statements it issues, and those fail just as
hard once the column is gone or renamed.

**Anything involving a trigger or a stored routine.** Do not. This repository removed its last
trigger when it moved to PostgreSQL and has rejected proposals to add new ones. Express the
behaviour in the entity design or in application code instead.

## How migrations are deployed

Artemis is **not** deployed as a rolling update. Every instance is stopped, the first instance is
started alone and applies the migrations, and the remaining instances start only once it is up. See
`documentation/docs/admin/production-setup/multiple-artemis-instances.mdx` (Deploying a New Version).

So a changelog never has to be compatible with two versions of the application at once. Do not phase
a migration across releases to keep old nodes working, do not add a column as nullable purely to
make it NOT NULL in the next release, and do not reason about an old node inserting a row without a
newly added column. Add the column, backfill it, and constrain it in one changeset.

The one thing that still argues for two releases is **rollback**, and it argues for more than
expand and contract. Reverting to the previous WAR does not revert the schema, so the invariant to
check is: does the new schema still accept everything the previous version reads and writes?

- Dropping or renaming a column that the previous version reads or writes breaks it outright. This is why
  expand and contract survives below.
- Adding a `NOT NULL` column without a default breaks every `INSERT` the previous version issues
  against that table, even though it never mentions the column.
- Tightening a constraint, a length or a uniqueness rule makes the previous version's writes fail
  whenever they were only valid under the old rule.

The last two are additions, so they look safe and are not. If your migration breaks the invariant,
say so in the pull request and name the way back: a backup taken immediately before the migration
and restored as part of the rollback, or a backward-compatible schema now and the tightening in a
later release. What is not acceptable is discovering at rollback time that there is no way back.

## Verify before pushing

Run the source checks from the root, then the full verifier with Docker. The second command covers
PostgreSQL and MySQL. Use `--base-port` if the default range starting at 15400 is busy.

```bash
python3 supporting_scripts/liquibase/verify_schema.py --check layout
python3 supporting_scripts/liquibase/verify_schema.py
```

- `--check layout` also checks new unbounded text declarations. Prefer a bounded `varchar(n)`.
  Investigate any SQL the scanner cannot interpret. The full run checks the resulting column types too.
- Prefer Liquibase change types. For database-specific SQL use `dbms` and test both engines.
  `.github/workflows/ci-liquibase.yml` checks schemas on both and selects populated-data tests by
  affected inputs. The default Gradle integration suite uses PostgreSQL.
- Exercise backfills, constraints and rollbacks on disposable databases with representative rows.
  Start from the old schema, verify the expected rows survive and inspect the startup log for skipped IDs.
  `supporting_scripts/liquibase/test_reset_key_migration.py` shows how to test a specific changelog on both engines.
- For an application upgrade test, confirm that `./gradlew bootRun -x webapp` targets the intended local
  test database before starting it. The production profile defaults to PostgreSQL. MySQL deployments
  must override `spring.jpa.database` as documented in `src/main/resources/config/application-prod.yml`.

Report the changed columns and changeset IDs, rollback compatibility, checks run on each engine,
before and after values for the test data, and any missing evidence.

## Related

Entity-side rules, including why adding a NOT NULL to a column held by a cascading collection
fails, are in `skills/server-arch-gates/SKILL.md`.
