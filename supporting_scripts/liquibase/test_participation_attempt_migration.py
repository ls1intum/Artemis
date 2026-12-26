"""Run with Docker and the same Liquibase drivers as verify_schema.py."""

import argparse
from pathlib import Path
import shutil
import tempfile
import unittest

from verify_schema import Database, ENGINES, LIQUIBASE_DIR, Liquibase, ensure_drivers, run

CHANGELOG = "20261224165325_changelog.xml"


class ParticipationAttemptMigrationTest(unittest.TestCase):
    databases = tuple(ENGINES)

    def test_preserves_attempts_and_rejects_state_only_duplicates(self):
        ensure_drivers()
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            shutil.copy2(LIQUIBASE_DIR / "changelog" / CHANGELOG, workspace)
            liquibase = Liquibase(workspace)
            for offset, name in enumerate(self.databases):
                engine = ENGINES[name]
                with self.subTest(database=engine.name), Database(engine, "participation-attempt", 18760 + offset) as database:
                    self.sql(database, """
                        CREATE TABLE participation (
                            id BIGINT PRIMARY KEY, student_id BIGINT, team_id BIGINT, exercise_id BIGINT,
                            initialization_state VARCHAR(32), attempt SMALLINT NOT NULL, test_run BOOLEAN
                        );
                        CREATE UNIQUE INDEX "UK6skuc03gvp2gw5lyji5lu0v0v"
                            ON participation(student_id, exercise_id, initialization_state, attempt);
                        CREATE UNIQUE INDEX UC_PARTICIPATION_TEAM_ID_EXERCISE_ID_INITIALIZATION_STATE_COLS
                            ON participation(team_id, exercise_id, initialization_state);
                        INSERT INTO participation VALUES
                            (1, 10, NULL, 11, 'FINISHED', 0, TRUE),
                            (2, 10, NULL, 11, 'INITIALIZED', 0, FALSE),
                            (3, 10, NULL, 11, 'INACTIVE', 0, FALSE),
                            (4, 10, NULL, 11, 'FINISHED', 3, FALSE),
                            (5, 10, NULL, 12, 'FINISHED', 0, FALSE),
                            (6, 10, NULL, 12, 'INITIALIZED', 1, TRUE),
                            (7, NULL, 20, 11, 'FINISHED', 0, FALSE),
                            (8, NULL, 20, 11, 'INITIALIZED', 0, FALSE),
                            (10, 10, NULL, 13, 'FINISHED', 0, FALSE),
                            (11, 10, NULL, 13, 'FINISHED', 2, FALSE),
                            (12, 10, NULL, 13, 'FINISHED', 255, TRUE),
                            (13, 10, NULL, 13, 'INITIALIZED', 255, FALSE),
                            (14, 11, NULL, 13, 'FINISHED', 254, FALSE),
                            (15, 11, NULL, 13, 'INITIALIZED', 254, TRUE),
                            (16, 11, NULL, 13, 'INACTIVE', 254, TRUE);
                    """.replace('"', '`' if engine.name == 'mysql' else '"'))
                    blocked = liquibase.command(database, CHANGELOG, "update")
                    self.assertNotEqual(blocked.returncode, 0)
                    self.assertIn("Resolve duplicate team participations", blocked.stdout + blocked.stderr)
                    self.sql(database, "DELETE FROM participation WHERE id = 8;")
                    # A student with 257 histories cannot be renumbered, even after reusing every gap.
                    full = ",".join(f"({1000 + n}, 12, NULL, 13, 'INITIALIZED', {n}, FALSE)" for n in range(256))
                    self.sql(database, f"INSERT INTO participation VALUES {full}, (1256, 12, NULL, 13, 'FINISHED', 255, TRUE);")
                    exhausted = liquibase.command(database, CHANGELOG, "update")
                    self.assertNotEqual(exhausted.returncode, 0)
                    self.assertIn("participation_renumber", exhausted.stdout + exhausted.stderr)
                    self.sql(database, "DELETE FROM participation WHERE student_id = 12;")
                    if engine.name == "mysql":
                        # Interrupt after each ADD UNIQUE and the first DROP. Each retry sees the previous DDL
                        # already committed, but its DATABASECHANGELOG entry missing.
                        for step in ("02", "03", "04"):
                            partial = liquibase.command(database, CHANGELOG, "update-count", command_args=("--count=2",))
                            self.assertEqual(partial.returncode, 0, partial.stderr)
                            self.sql(database, f"DELETE FROM DATABASECHANGELOG WHERE ID LIKE '20261224165325-{step}%';")
                    liquibase.apply(database, CHANGELOG)
                    if engine.name == "mysql":
                        self.assertEqual(self.sql(database, "SELECT COUNT(*) FROM DATABASECHANGELOG WHERE EXECTYPE = 'MARK_RAN';"), "3")
                    rows = "SELECT id, attempt FROM participation ORDER BY id;"
                    expected = "1\t4\n2\t0\n3\t5\n4\t3\n5\t0\n6\t1\n7\t0"
                    # At 255, reuse the first gap. At 254, fill 255 before wrapping to zero for the next collision.
                    expected += "\n10\t0\n11\t2\n12\t1\n13\t255\n14\t254\n15\t255\n16\t0"
                    self.assertEqual(self.sql(database, rows), expected)
                    self.sql(database, "INSERT INTO participation VALUES (8, NULL, 20, 11, 'INITIALIZED', 1, FALSE, NULL);", reject=True)
                    self.sql(database, "INSERT INTO participation VALUES (9, 10, NULL, 11, 'FINISHED', 0, FALSE, NULL);", reject=True)
                    self.sql(database, "UPDATE participation SET practice_student_exam_id = 42 WHERE id = 1;")
                    self.sql(database, "UPDATE participation SET practice_student_exam_id = 42 WHERE id = 2;", reject=True)
                    self.sql(database, "UPDATE participation SET practice_student_exam_id = 43 WHERE id = 2;")
                    old_indexes = """
                        SELECT COUNT(*) FROM information_schema.statistics
                        WHERE table_schema = DATABASE() AND table_name = 'participation' AND column_name = 'initialization_state';
                    """ if engine.name == "mysql" else """
                        SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'participation' AND indexdef LIKE '%initialization_state%';
                    """
                    self.assertEqual(self.sql(database, old_indexes), "0")
                    rollback = liquibase.command(database, CHANGELOG, "rollback-count", command_args=("--count=7",))
                    self.assertEqual(rollback.returncode, 0, rollback.stderr)
                    self.assertEqual(self.sql(database, old_indexes), "2")
                    self.assertEqual(self.sql(database, rows), expected)
                    liquibase.apply(database, CHANGELOG)
                    self.assertEqual(self.sql(database, rows), expected)

    def sql(self, database, query, reject=False):
        if database.engine.name == "postgres":
            client = ["psql", "-U", "artemis", "-d", "Artemis", "-t", "-A", "-F", "\t", "-v", "ON_ERROR_STOP=1"]
        else:
            client = ["mysql", "-u", "root", "-N", "-B", "--database", "Artemis"]
        result = run(["docker", "exec", "-i", database.container, *client], input=query)
        if reject:
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("duplicate", result.stderr.lower())
        else:
            self.assertEqual(result.returncode, 0, result.stderr)
        return result.stdout.strip()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(add_help=False)
    parser.add_argument("--database", choices=ENGINES)
    args, remaining = parser.parse_known_args()
    if args.database:
        ParticipationAttemptMigrationTest.databases = (args.database,)
    unittest.main(argv=[__file__, *remaining])
