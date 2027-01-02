package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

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
            sql.execute("CREATE TABLE exercise (id BIGINT PRIMARY KEY)");
            sql.execute("CREATE TABLE participation (id BIGINT PRIMARY KEY, exercise_id BIGINT, discriminator VARCHAR(4))");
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
            sql.execute("INSERT INTO exercise VALUES (1), (2)");
            sql.execute("INSERT INTO participation VALUES (11, 1, 'SPEP'), (12, 1, 'TPEP'), (21, 2, 'SPEP'), (22, 2, 'TPEP')");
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
                assertThat(count(sql, "information_schema.columns WHERE table_name = 'result' AND column_name = 'checked_out_tests_commit_hash'")).isZero();
                assertThat(count(sql, "test_repository_push_build WHERE checked_out_tests_commit_hash IS NOT NULL")).isZero();
                // A later Git push returns to revision a. Its access log and live history have different timestamps.
                sql.execute("INSERT INTO vcs_staff_repository_access_log VALUES (1, 3, '2026-12-24 10:00:00', 'TESTS', 5, repeat('a',40))");
                sql.execute("""
                        INSERT INTO test_repository_push (id, exercise_id, actor_id, accepted_at, new_sha, origin) VALUES
                            (11, 1, 3, '2026-12-24 10:00:01', repeat('a',40), 'GIT'),
                            (12, 2, 3, '2026-12-24 10:00:02', repeat('a',40), 'EDITOR')
                        """);
                sql.execute("""
                        INSERT INTO build_job VALUES
                            (8, 1, 11, NULL, CURRENT_TIMESTAMP, 'SOLUTION', 'TESTS', repeat('a',40), 0, NULL, 'j8'),
                            (9, 2, 21, NULL, CURRENT_TIMESTAMP, 'SOLUTION', 'TESTS', repeat('a',40), 0, NULL, 'j9')
                        """);
                sql.execute("""
                        INSERT INTO test_repository_push_build (push_id, job_id, target, requested_at, requested_tests_commit_hash) VALUES
                            (11, 8, 'SOLUTION', CURRENT_TIMESTAMP, repeat('a',40)),
                            (12, 9, 'SOLUTION', CURRENT_TIMESTAMP, repeat('a',40))
                        """);
                connection.commit();
                var original = history(sql);
                assertThat(original).hasSize(8);
                liquibase.rollback(1, new Contexts(), new LabelExpression());
                assertThat(history(sql)).isEqualTo(original);
                liquibase.update(new Contexts(), new LabelExpression());
                assertThat(count(sql, "test_repository_push WHERE origin = 'HISTORICAL' AND new_sha = repeat('a',40)")).isOne();
                assertThat(count(sql, "test_repository_push WHERE origin = 'HISTORICAL' AND new_sha = repeat('b',40)")).isEqualTo(2);
                assertThat(history(sql)).isEqualTo(original);

                sql.execute("DELETE FROM jhi_user");
                sql.execute("DELETE FROM build_job");
                sql.execute("DELETE FROM submission");
                assertThat(count(sql, "test_repository_push WHERE actor_id IS NOT NULL")).isZero();
                assertThat(count(sql, "test_repository_push_build WHERE job_id IS NULL AND submission_id IS NULL")).isEqualTo(6);
                assertThat(count(sql, "test_repository_push_build WHERE requested_tests_commit_hash = repeat('a',40)")).isEqualTo(6);
                sql.execute("DELETE FROM exercise WHERE id = 1");
                assertThat(count(sql, "test_repository_push_build")).isEqualTo(2);
            }
        }
    }

    private record HistoryRow(long pushId, String origin, Long actorId, String acceptedAt, Long buildId, Long jobId) {
    }

    private static List<HistoryRow> history(Statement sql) throws SQLException {
        var rows = new ArrayList<HistoryRow>();
        try (var result = sql.executeQuery("""
                SELECT p.id, p.origin, p.actor_id, p.accepted_at, b.id, b.job_id
                FROM test_repository_push p LEFT JOIN test_repository_push_build b ON b.push_id = p.id
                ORDER BY p.id, b.id
                """)) {
            while (result.next()) {
                rows.add(new HistoryRow(result.getLong(1), result.getString(2), result.getObject(3, Long.class), result.getString(4), result.getObject(5, Long.class),
                        result.getObject(6, Long.class)));
            }
        }
        return rows;
    }

    private static int count(Statement sql, String from) throws SQLException {
        try (var result = sql.executeQuery("SELECT count(*) FROM " + from)) {
            result.next();
            return result.getInt(1);
        }
    }
}
