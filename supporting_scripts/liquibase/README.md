# Liquibase schema tooling

Two tools. `cut_baseline.py` folds the changelogs into a new baseline; `verify_schema.py` is what
establishes that the result is correct. Neither is a substitute for the other, and the second is not
optional after the first.

The layout they operate on, and the reasoning behind it, is documented in
[database-migration-consolidation.mdx](../../documentation/docs/developer/guidelines/database-migration-consolidation.mdx).
This file covers only how to run them.

## Verifying

```bash
python3 verify_schema.py                                   # source checks and both databases
python3 verify_schema.py --check layout                    # source only, no Docker
python3 verify_schema.py --check converge --database postgres
```

Needs Docker. The JDBC drivers come from `./gradlew exportLiquibaseDrivers`, which the script runs
for you if `build/liquibase-drivers` is missing, so that the checks connect with the driver versions
the application uses rather than whatever is newest.

Containers bind ports from 15400 upwards. Use `--base-port` or `LIQUIBASE_VERIFY_BASE_PORT` if
something else already has them. Each check starts and removes its own containers.

If a check reports a difference, read the final report. It also lists startup failures. For a database
that never becomes ready, check `docker system df` and inspect the failing `lbverify-` container with
`docker logs` during the next run. The verifier removes the container after the timeout. Its anonymous
data volume can remain. Use `docker inspect` while the container exists to identify its volume before
considering cleanup. Only remove volumes you traced to your own disposable databases.

To repeat just the MySQL comparison of a fresh installation and an upgrade, run
`python3 verify_schema.py --check fresh-vs-upgrade --database mysql`.

The Memiris contract migration also has a populated-data regression test:

```bash
python3 test_memiris_cleanup_migration.py
python3 test_memiris_cleanup_migration.py --database postgres
```

It uses disposable containers on ports 16280 and 16281. It checks that legacy memory columns and preference rows without
a decision are removed and that the decision column now refuses a row without one, while AI consent decisions and
timestamps, users, and chat messages and contents survive.
It also verifies that a rollback stops with the backup recovery instructions.
The Liquibase workflow runs it on both supported databases.

The course authorities migration has a populated-data regression test as well:

```bash
python3 test_course_authorities_migration.py
```

It uses disposable containers on ports 16380 and 16381. It verifies that removing teaching
authorities preserves ordinary user access, administrator authorities, and course roles, including
accounts without an explicit `ROLE_USER`. The Liquibase workflow runs it on both supported databases.

The copy of the Atlas chat history to the Spring AI session tables has a populated-data regression test too:

```bash
python3 test_spring_ai_session_migration.py
```

It uses disposable containers on ports 15900 and 15901. It verifies that every conversation of a user and the assistant becomes
one session, that the messages keep the order of the old sequence and their text, that system and tool rows are left behind and that
the old table is not touched. The Liquibase workflow runs it on both supported databases.

Run the exam registration and student exam migrations against populated databases with Docker and Node.js available.

```bash
python3 test_exam_user_unique_migration.py
node --test review-duplicate-student-exams.test.mjs
```

It uses disposable containers on ports 16400 and 16401. It verifies that, of the duplicate registrations of a student, the one with the
most attendance data survives (a signed or fully checked one before one with some checks or an actual seat, before one with only a
photo, before one with a planned seat, and otherwise the oldest), that other students, other exams and registrations without a student are untouched,
and that a new duplicate is refused. For student exams, it checks that existing duplicates stop the migration before any schema change,
that the recovery script refuses ambiguous pairs, that each attempt gets the mode of its exam, and that practice attempts and instructor test runs can still repeat. The Liquibase workflow
runs it on both supported databases.

For an upgrade blocked by duplicate real attempts, see the [upgrade guide](../../documentation/docs/admin/upgrade-guide.mdx#1010-check-for-duplicate-student-exams-before-upgrading).
Running `node review-duplicate-student-exams.mjs` prints a read-only query. It never connects to a database.

The migration that limits a quiz participation to one open submission has a populated-data regression test as well. The migration is
PostgreSQL only, so the test is too. It is written in JavaScript and needs Node and Docker:

```bash
node quiz-open-submission-unique-migration.test.mjs
```

It uses disposable containers on ports 16500 and 16510. It verifies that, of the open quiz submissions of a participation,
the oldest stays and the empty duplicates are deleted, that a duplicate that holds an answer, a result or a version is kept and marked
as submitted so that no data is lost, that submitted attempts, other submission types, submissions without a participation and
participations that are not duplicated are untouched, that a second open submission is refused afterwards, and that an index that cannot be
created undoes the cleanup as well. The Liquibase workflow runs it on both entries of its matrix, and on MySQL it does nothing.

## Cutting a baseline

```bash
python3 cut_baseline.py --generation v11
python3 verify_schema.py
```

Use a new generation name. Even `--dry-run` writes the baseline file, so preview it in a disposable copy.
After moving files, review any stale text entries reported by `--check layout` as described in
[Cutting a baseline](../../documentation/docs/developer/guidelines/database-migration-consolidation.mdx#cutting-a-baseline).
Run the full verifier after resolving them.

The script stops and changes nothing if it meets a change it cannot fold, listing each one. Two
reasons are common:

- **A changeset gated by a context.** Move it to `config/liquibase/data/`, pinning `logicalFilePath`
  to the file it came from so the changeset keeps the identity every database recorded it under.
- **A change element with no rule for it.** Add one to `schema_state.py`. Refusing is deliberate:
  ignoring a change silently produces a baseline that is wrong in a way the converge check can only
  report as a mystery, and stopping names the changeset instead.

## Files

| File | Role |
|------|------|
| `cut_baseline.py` | Folds changelogs into a baseline, files them under `history/`, rewrites `master.xml` |
| `schema_state.py` | The schema model the fold replays change elements onto |
| `verify_schema.py` | Source and schema checks with disposable databases |
| `db_schema.py` | Reads a live schema into a canonical form two databases can be compared in |
