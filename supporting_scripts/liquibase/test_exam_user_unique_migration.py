"""Exercise the exam registration migration against populated PostgreSQL and MySQL databases.

Run with Docker available: python3 supporting_scripts/liquibase/test_exam_user_unique_migration.py
Uses the same pinned Liquibase image and JDBC drivers as verify_schema.py.
"""

import argparse
from pathlib import Path
import shutil
import tempfile
import unittest

from verify_schema import Database, ENGINES, LIQUIBASE_DIR, Liquibase, ensure_drivers, run

CHANGELOG = "20261204145202_changelog.xml"

ROW = ("INSERT INTO exam_user (id, exam_id, student_id, planned_room, planned_seat, actual_room, actual_seat, did_check_image, did_check_name, did_check_login, "
       "did_check_registration_number, signing_image_path, student_image_path) VALUES ")


class ExamUserUniqueMigrationTest(unittest.TestCase):
    databases = tuple(ENGINES)

    def test_keeps_one_registration_per_student_and_exam_with_the_most_attendance_data(self):
        ensure_drivers()
        with tempfile.TemporaryDirectory(prefix="exam-user-unique-migration-") as directory:
            workspace = Path(directory)
            shutil.copy2(LIQUIBASE_DIR / "changelog" / CHANGELOG, workspace / CHANGELOG)
            for offset, name in enumerate(self.databases):
                engine = ENGINES[name]
                with self.subTest(database=engine.name), Database(engine, "exam-user-unique-data", 16400 + offset) as database:
                    self.sql(database, """
                        CREATE TABLE exam_user (
                            id BIGINT PRIMARY KEY,
                            exam_id BIGINT NOT NULL,
                            student_id BIGINT,
                            planned_room VARCHAR(255), planned_seat VARCHAR(255), actual_room VARCHAR(255), actual_seat VARCHAR(255),
                            did_check_image BOOLEAN NOT NULL, did_check_name BOOLEAN NOT NULL, did_check_login BOOLEAN NOT NULL,
                            did_check_registration_number BOOLEAN NOT NULL,
                            signing_image_path VARCHAR(255), student_image_path VARCHAR(255)
                        );
                    """ + ROW + ", ".join([
                        # student 10: two blank rows with different seats, as a seat distribution leaves them: the oldest stays
                        "(1, 1, 10, 'R1', 'A1', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        "(2, 1, 10, 'R1', 'A2', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        # student 11: an older row with only a pre-uploaded photo and a newer row with all four checks: the checked row stays
                        "(3, 1, 11, 'R1', 'A3', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, 'photo.png')",
                        "(4, 1, 11, 'R1', 'A4', NULL, NULL, TRUE, TRUE, TRUE, TRUE, NULL, NULL)",
                        # student 12: an older row with one check and a newer signed row: the signed row stays
                        "(5, 1, 12, 'R1', 'A5', NULL, NULL, FALSE, TRUE, FALSE, FALSE, NULL, NULL)",
                        "(6, 1, 12, 'R1', 'A6', NULL, NULL, FALSE, FALSE, FALSE, FALSE, 'signature.png', NULL)",
                        # student 13: an older row with an actual seat and a newer row with only a photo: the row with the seat stays
                        "(7, 1, 13, 'R1', 'A7', 'R1', 'A7', FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        "(8, 1, 13, 'R1', 'A8', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, 'photo.png')",
                        # student 14: an older row without a planned seat and a newer row with one: the row with the seat stays
                        "(9, 1, 14, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        "(10, 1, 14, 'R1', 'A9', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        # student 15: three blank rows: the oldest stays
                        "(11, 1, 15, 'R2', 'B1', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        "(12, 1, 15, 'R2', 'B2', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        "(13, 1, 15, 'R2', 'B3', NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        # the same student in another exam is no duplicate
                        "(14, 2, 10, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        # rows without a student are no duplicates of each other
                        "(15, 3, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                        "(16, 3, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL)",
                    ]) + ";")

                    Liquibase(workspace).apply(database, CHANGELOG)

                    self.assertEqual(self.sql(database, "SELECT id FROM exam_user ORDER BY id;"), "\n".join(["1", "4", "6", "7", "10", "11", "14", "15", "16"]))
                    # a student can no longer be registered twice for an exam
                    result = self.sql(database, ROW + "(99, 1, 10, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, FALSE, NULL, NULL);", check=False)
                    self.assertNotEqual(result.returncode, 0)
                    self.assertEqual(self.sql(database, "SELECT COUNT(*) FROM exam_user;"), "9")

    def sql(self, database, query, check=True):
        if database.engine.name == "postgres":
            client = ["psql", "-U", "artemis", "-d", "Artemis", "-t", "-A", "-F", "\t", "-v", "ON_ERROR_STOP=1"]
        else:
            client = ["mysql", "--default-character-set=utf8mb4", "-u", "root", "-N", "-B", "--database", "Artemis"]
        result = run(["docker", "exec", "-i", database.container, *client], input=query)
        if not check:
            return result
        self.assertEqual(result.returncode, 0, result.stderr)
        return result.stdout.strip()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(add_help=False)
    parser.add_argument("--database", choices=ENGINES)
    arguments, unittest_arguments = parser.parse_known_args()
    if arguments.database:
        ExamUserUniqueMigrationTest.databases = (arguments.database,)
    unittest.main(argv=[__file__, *unittest_arguments], verbosity=2)
