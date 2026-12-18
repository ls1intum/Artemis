package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * Runs the changeset that removes the point deduction of plagiarism cases whose verdict is not a point deduction against both supported databases.
 * <p>
 * Earlier versions kept the percentage of a point deduction when an instructor changed the verdict to another one, and the score calculations
 * deducted it regardless of the verdict.
 */
class PlagiarismCasePointDeductionMigrationTest {

    // MySQL may perform many fsyncs when it first initializes its data directory, which can slow startup on a busy CI runner, so it lives in memory
    @ParameterizedTest
    @ValueSource(strings = { "jdbc:tc:postgresql:18.4-alpine:///plagiarism_deduction_upgrade", "jdbc:tc:mysql:8.4:///plagiarism_deduction_upgrade?TC_TMPFS=/var/lib/mysql:rw" })
    void removesThePointDeductionOfOtherVerdictsAndKeepsTheRest(String url) throws Exception {
        try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE plagiarism_case (id BIGINT PRIMARY KEY, verdict VARCHAR(255), verdict_point_deduction INT, verdict_message VARCHAR(255))");

            insert(statement, 1, "POINT_DEDUCTION", 30, null);
            insert(statement, 2, "WARNING", 30, "'Be careful'");
            insert(statement, 3, "NO_PLAGIARISM", 50, null);
            insert(statement, 4, "PLAGIARISM", 100, null);
            insert(statement, 5, null, 20, null);
            insert(statement, 6, "WARNING", 0, "'Be careful'");
            insert(statement, 7, "POINT_DEDUCTION", 0, null);
            insert(statement, 8, null, null, null);

            var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            try (var liquibase = new Liquibase("config/liquibase/changelog/20261218064742_changelog.xml", new ClassLoaderResourceAccessor(), database)) {
                liquibase.update(new Contexts(), new LabelExpression());
                // reading has to stay inside: closing Liquibase closes the connection
                Map<Long, Integer> deductions = readDeductions(statement);
                assertThat(deductions.get(1L)).as("a point deduction keeps its percentage").isEqualTo(30);
                assertThat(deductions.get(2L)).as("a warning deducts no points").isZero();
                assertThat(deductions.get(3L)).as("no plagiarism deducts no points").isZero();
                assertThat(deductions.get(4L)).as("a plagiarism verdict keeps no percentage").isZero();
                assertThat(deductions.get(5L)).as("a case without a verdict deducts no points").isZero();
                assertThat(deductions.get(6L)).as("a warning without a deduction is untouched").isZero();
                assertThat(deductions.get(7L)).as("a point deduction of 0 is untouched").isZero();
                assertThat(deductions.get(8L)).as("a case without a deduction keeps none").isNull();
                assertThat(readMessage(statement, 2)).as("the other fields are untouched").isEqualTo("Be careful");
            }
        }
    }

    private static void insert(Statement statement, long id, String verdict, Integer pointDeduction, String message) throws Exception {
        String verdictValue = verdict == null ? "NULL" : "'" + verdict + "'";
        statement.execute("INSERT INTO plagiarism_case (id, verdict, verdict_point_deduction, verdict_message) VALUES (" + id + ", " + verdictValue + ", " + pointDeduction + ", "
                + message + ")");
    }

    private static Map<Long, Integer> readDeductions(Statement statement) throws Exception {
        Map<Long, Integer> deductions = new HashMap<>();
        try (var resultSet = statement.executeQuery("SELECT id, verdict_point_deduction FROM plagiarism_case")) {
            while (resultSet.next()) {
                Object deduction = resultSet.getObject("verdict_point_deduction");
                deductions.put(resultSet.getLong("id"), deduction == null ? null : resultSet.getInt("verdict_point_deduction"));
            }
        }
        return deductions;
    }

    private static String readMessage(Statement statement, long id) throws Exception {
        try (var resultSet = statement.executeQuery("SELECT verdict_message FROM plagiarism_case WHERE id = " + id)) {
            resultSet.next();
            return resultSet.getString("verdict_message");
        }
    }
}
