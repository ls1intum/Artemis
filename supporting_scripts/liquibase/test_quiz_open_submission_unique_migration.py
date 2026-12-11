"""Exercise the quiz open submission migration against a populated PostgreSQL database. The migration is PostgreSQL only, see its changelog.

Run with Docker available: python3 supporting_scripts/liquibase/test_quiz_open_submission_unique_migration.py
Uses the same pinned Liquibase image and JDBC drivers as verify_schema.py.
"""

import argparse
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

from verify_schema import Database, ENGINES, LIQUIBASE_DIR, Liquibase, ensure_drivers, run

CHANGELOG = "20261207123719_changelog.xml"

ROW = "INSERT INTO submission (id, discriminator, submitted, participation_id) VALUES "


class QuizOpenSubmissionUniqueMigrationTest(unittest.TestCase):
    databases = ("postgres",)

    def test_resolves_duplicate_open_submissions_and_refuses_new_ones(self):
        ensure_drivers()
        with tempfile.TemporaryDirectory(prefix="quiz-open-submission-migration-") as directory:
            workspace = Path(directory)
            shutil.copy2(LIQUIBASE_DIR / "changelog" / CHANGELOG, workspace / CHANGELOG)
            for offset, name in enumerate(self.databases):
                engine = ENGINES[name]
                with self.subTest(database=engine.name), Database(engine, "quiz-open-submission-data", 16500 + offset) as database:
                    self.sql(database, """
                        CREATE TABLE submission (id BIGINT PRIMARY KEY, discriminator VARCHAR(31) NOT NULL, submitted BOOLEAN, participation_id BIGINT);
                        CREATE TABLE submitted_answer (id BIGINT PRIMARY KEY, submission_id BIGINT NOT NULL);
                        CREATE TABLE result (id BIGINT PRIMARY KEY, submission_id BIGINT);
                        CREATE TABLE submission_version (id BIGINT PRIMARY KEY, submission_id BIGINT NOT NULL);
                    """ + ROW + ", ".join([
                        # participation 1: three empty open submissions, as parallel starts leave them: the oldest stays
                        "(1, 'Q', NULL, 1)", "(2, 'Q', NULL, 1)", "(3, 'Q', FALSE, 1)",
                        # participation 2: the oldest is submitted, as the end of the quiz leaves a duplicate of a student who never saved: nothing to resolve
                        "(4, 'Q', TRUE, 2)", "(5, 'Q', NULL, 2)",
                        # participation 3: the newer duplicate holds an answer: it stays, but as a submitted one
                        "(6, 'Q', NULL, 3)", "(7, 'Q', NULL, 3)",
                        # participation 4: the newer duplicate holds a result
                        "(8, 'Q', NULL, 4)", "(9, 'Q', NULL, 4)",
                        # participation 5: the newer duplicate holds a version, and a third one is empty
                        "(10, 'Q', NULL, 5)", "(11, 'Q', NULL, 5)", "(12, 'Q', NULL, 5)",
                        # participation 6: attempts in practice mode are submitted, and any number of them is allowed
                        "(13, 'Q', TRUE, 6)", "(14, 'Q', TRUE, 6)", "(15, 'Q', TRUE, 6)",
                        # participation 7: other submissions are not limited to one open submission
                        "(16, 'T', NULL, 7)", "(17, 'T', NULL, 7)", "(18, 'M', FALSE, 7)",
                        # submissions without a participation are no duplicates of each other
                        "(19, 'Q', NULL, NULL)", "(20, 'Q', NULL, NULL)",
                        # participation 8: one open submission, the normal case
                        "(21, 'Q', NULL, 8)",
                    ]) + """;
                        INSERT INTO submitted_answer (id, submission_id) VALUES (1, 7);
                        INSERT INTO result (id, submission_id) VALUES (1, 9);
                        INSERT INTO submission_version (id, submission_id) VALUES (1, 11);
                    """)

                    Liquibase(workspace).apply(database, CHANGELOG)

                    # 2, 3 and 12 were empty duplicates and are gone. 7, 9 and 11 hold data, so they stay and are submitted now.
                    self.assertEqual(
                        self.sql(database, "SELECT id FROM submission ORDER BY id;"),
                        "\n".join(str(i) for i in [1, 4, 5, 6, 7, 8, 9, 10, 11, 13, 14, 15, 16, 17, 18, 19, 20, 21]))
                    self.assertEqual(
                        self.sql(database, "SELECT id FROM submission WHERE discriminator = 'Q' AND participation_id IS NOT NULL AND (submitted IS NULL OR submitted = FALSE) ORDER BY id;"),
                        "\n".join(str(i) for i in [1, 5, 6, 8, 10, 21]))
                    self.assertEqual(self.sql(database, "SELECT COUNT(*) FROM submission WHERE id IN (7, 9, 11) AND submitted;"), "3")
                    # nothing that held data was lost
                    self.assertEqual(self.sql(database, "SELECT (SELECT COUNT(*) FROM submitted_answer) + (SELECT COUNT(*) FROM result) + (SELECT COUNT(*) FROM submission_version);"), "3")

                    # a participation can no longer get a second open quiz submission
                    for row in ("(100, 'Q', NULL, 1)", "(101, 'Q', FALSE, 8)"):
                        refused = self.sql(database, ROW + row + ";", check=False)
                        self.assertNotEqual(refused.returncode, 0)
                        self.assertIn("uq_submission_open_quiz_participation", refused.stderr)
                    # but a submitted one, a submission of another type and the first open one of another participation are accepted
                    self.sql(database, ROW + "(102, 'Q', TRUE, 1), (103, 'T', NULL, 1), (104, 'Q', NULL, 9);")
                    # and the open one can be submitted, after which the next attempt may be open again
                    self.sql(database, "UPDATE submission SET submitted = TRUE WHERE id = 21;" + ROW + "(105, 'Q', NULL, 8);")

    def test_failing_index_undoes_the_cleanup(self):
        ensure_drivers()
        with tempfile.TemporaryDirectory(prefix="quiz-open-submission-migration-") as directory:
            workspace = Path(directory)
            shutil.copy2(LIQUIBASE_DIR / "changelog" / CHANGELOG, workspace / CHANGELOG)
            for offset, name in enumerate(self.databases):
                engine = ENGINES[name]
                with self.subTest(database=engine.name), Database(engine, "quiz-open-submission-atomic", 16510 + offset) as database:
                    # Something else already uses the name of the index, so that creating it fails after the cleanup has run
                    self.sql(database, """
                        CREATE TABLE submission (id BIGINT PRIMARY KEY, discriminator VARCHAR(31) NOT NULL, submitted BOOLEAN, participation_id BIGINT);
                        CREATE TABLE submitted_answer (id BIGINT PRIMARY KEY, submission_id BIGINT NOT NULL);
                        CREATE TABLE result (id BIGINT PRIMARY KEY, submission_id BIGINT);
                        CREATE TABLE submission_version (id BIGINT PRIMARY KEY, submission_id BIGINT NOT NULL);
                        CREATE INDEX uq_submission_open_quiz_participation ON submission (id);
                    """ + ROW + "(1, 'Q', NULL, 1), (2, 'Q', NULL, 1), (3, 'Q', NULL, 1);")
                    with self.assertRaises(RuntimeError) as failure:
                        Liquibase(workspace).apply(database, CHANGELOG)
                    self.assertIn("uq_submission_open_quiz_participation", str(failure.exception))
                    # The empty duplicates were deleted before the index failed, and they are back, so that the next start resolves them again
                    self.assertEqual(self.sql(database, "SELECT id FROM submission ORDER BY id;"), "\n".join(["1", "2", "3"]))
                    self.assertEqual(self.sql(database, "SELECT COUNT(*) FROM databasechangelog;"), "0")

    def sql(self, database, query, check=True):
        client = ["psql", "-U", "artemis", "-d", "Artemis", "-t", "-A", "-F", "\t", "-v", "ON_ERROR_STOP=1"]
        result = run(["docker", "exec", "-i", database.container, *client], input=query)
        if not check:
            return result
        self.assertEqual(result.returncode, 0, result.stderr)
        return result.stdout.strip()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(add_help=False)
    parser.add_argument("--database", choices=ENGINES)
    arguments, unittest_arguments = parser.parse_known_args()
    if arguments.database == "mysql":
        # The Liquibase workflow runs every migration test on both entries of its matrix, and this migration changes nothing on MySQL.
        print("The quiz open submission migration is PostgreSQL only, nothing to test on MySQL.")
        sys.exit(0)
    unittest.main(argv=[__file__, *unittest_arguments], verbosity=2)
