package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/** Runs the actual changesets against retained evidence from before checkout tracking. */
class TestRepositoryPushMigrationTest {

    @ParameterizedTest
    @ValueSource(strings = { "jdbc:tc:postgresql:18.7-alpine:///push_history", "jdbc:tc:mysql:8.4:///push_history?TC_TMPFS=/var/lib/mysql:rw" })
    void importsOnlyTestsEvidenceAndKeepsAmbiguousJobsUnlinked(String url) throws Exception {
        try (var connection = DriverManager.getConnection(url); var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE exercise (id BIGINT PRIMARY KEY, solution_participation_id BIGINT, template_participation_id BIGINT)");
            sql.execute("CREATE TABLE jhi_user (id BIGINT PRIMARY KEY)");
            sql.execute("CREATE TABLE submission (id BIGINT PRIMARY KEY)");
            sql.execute("CREATE TABLE result (id BIGINT PRIMARY KEY, submission_id BIGINT)");
            sql.execute("""
                    CREATE TABLE vcs_staff_repository_access_log (exercise_id BIGINT, user_id BIGINT, timestamp TIMESTAMP,
                        repository_type VARCHAR(20), repository_action_type INTEGER, commit_hash VARCHAR(40))
                    """);
            sql.execute("""
                    CREATE TABLE build_job (id BIGINT PRIMARY KEY, exercise_id BIGINT, participation_id BIGINT, result_id BIGINT, build_submission_date TIMESTAMP,
                        repository_type VARCHAR(10), triggered_by_push_to VARCHAR(10), commit_hash VARCHAR(40), retry_count INTEGER,
                        build_group_id VARCHAR(255), build_job_id VARCHAR(255))
                    """);
            sql.execute("INSERT INTO exercise VALUES (1, 11, 12), (2, 21, 22)");
            sql.execute("INSERT INTO jhi_user VALUES (3)");
            sql.execute("INSERT INTO submission VALUES (4)");
            sql.execute("INSERT INTO result VALUES (5, 4)");
            assertThat(RepositoryActionType.PUSH.ordinal()).isEqualTo(5);
            sql.execute("""
                    INSERT INTO vcs_staff_repository_access_log VALUES
                        (1, 3, CURRENT_TIMESTAMP, 'TESTS', 5, repeat('a',40)),
                        (1, 3, CURRENT_TIMESTAMP, 'TESTS', 5, repeat('b',40)),
                        (1, 3, CURRENT_TIMESTAMP, 'TESTS', 5, repeat('b',40)),
                        (1, 3, CURRENT_TIMESTAMP, 'TESTS', 8, repeat('c',40)),
                        (1, 3, CURRENT_TIMESTAMP, 'AUXILIARY', 5, repeat('d',40))
                    """);
            sql.execute("""
                    INSERT INTO build_job VALUES
                        (1, 1, 11, 5, CURRENT_TIMESTAMP, 'SOLUTION', 'TESTS', repeat('a',40), 0, 'g', 'j1'),
                        (2, 1, 11, 5, CURRENT_TIMESTAMP, 'SOLUTION', 'TESTS', repeat('a',40), 0, 'g', 'j2'),
                        (3, 1, 12, NULL, CURRENT_TIMESTAMP, 'TEMPLATE', 'TESTS', repeat('a',40), 0, NULL, 'j3'),
                        (4, 1, 11, NULL, CURRENT_TIMESTAMP, 'SOLUTION', 'TESTS', repeat('b',40), 0, NULL, 'j4'),
                        (5, 1, 11, NULL, CURRENT_TIMESTAMP, 'SOLUTION', 'AUXILIARY', repeat('c',40), 0, NULL, 'j5'),
                        (6, 2, 21, NULL, CURRENT_TIMESTAMP, 'SOLUTION', 'TESTS', repeat('a',40), 0, NULL, 'j6'),
                        (7, 2, 21, NULL, CURRENT_TIMESTAMP, 'SOLUTION', 'TESTS', repeat('a',40), 1, NULL, 'j7')
                    """);

            var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            try (var liquibase = new Liquibase("config/liquibase/changelog/20261223092453_changelog.xml", new ClassLoaderResourceAccessor(), database)) {
                liquibase.update(new Contexts(), new LabelExpression());
                assertThat(count(sql, "test_repository_push")).isEqualTo(4);
                assertThat(count(sql, "test_repository_push WHERE origin = 'HISTORICAL' AND actor_id = 3")).isEqualTo(3);
                assertThat(count(sql, "test_repository_push WHERE origin = 'INFERRED' AND exercise_id = 2 AND actor_id IS NULL")).isOne();
                assertThat(count(sql, "test_repository_push_build")).isEqualTo(4);
                assertThat(count(sql, "test_repository_push_build WHERE job_id IN (1, 2, 3, 6)")).isEqualTo(4);
                assertThat(count(sql, "test_repository_push_build WHERE submission_id = 4")).isEqualTo(2);
                assertThat(count(sql, "result WHERE checked_out_tests_commit_hash IS NOT NULL")).isZero();
                // Roll back just the backfill with a live editor push and a live Git push already linked to their jobs.
                sql.execute("UPDATE test_repository_push SET origin = 'EDITOR' WHERE origin = 'INFERRED'");
                sql.execute("UPDATE test_repository_push SET origin = 'GIT' WHERE exercise_id = 1 AND new_sha = repeat('a',40)");
                connection.commit();
                liquibase.rollback(1, new Contexts(), new LabelExpression());
                assertThat(count(sql, "test_repository_push")).isEqualTo(2);
                liquibase.update(new Contexts(), new LabelExpression());
                assertThat(count(sql, "test_repository_push")).isEqualTo(4);
                assertThat(count(sql, "test_repository_push_build")).isEqualTo(4);
                assertThat(count(sql, "test_repository_push WHERE origin = 'HISTORICAL' AND new_sha = repeat('b',40)")).isEqualTo(2);

                sql.execute("DELETE FROM jhi_user");
                sql.execute("DELETE FROM build_job");
                sql.execute("DELETE FROM submission");
                assertThat(count(sql, "test_repository_push WHERE actor_id IS NOT NULL")).isZero();
                assertThat(count(sql, "test_repository_push_build WHERE job_id IS NULL AND submission_id IS NULL")).isEqualTo(4);
                assertThat(count(sql, "test_repository_push_build WHERE requested_tests_commit_hash = repeat('a',40)")).isEqualTo(4);
                sql.execute("DELETE FROM exercise WHERE id = 1");
                assertThat(count(sql, "test_repository_push_build")).isOne();
            }
        }
    }

    private static int count(Statement sql, String from) throws SQLException {
        try (var result = sql.executeQuery("SELECT count(*) FROM " + from)) {
            result.next();
            return result.getInt(1);
        }
    }
}
