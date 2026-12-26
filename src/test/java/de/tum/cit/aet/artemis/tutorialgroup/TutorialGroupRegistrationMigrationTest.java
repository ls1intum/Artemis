package de.tum.cit.aet.artemis.tutorialgroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

class TutorialGroupRegistrationMigrationTest {

    @ParameterizedTest
    @ValueSource(strings = { "jdbc:tc:postgresql:18.4-alpine:///tutorial_registration_upgrade",
            "jdbc:tc:mysql:8.4:///tutorial_registration_upgrade?TC_TMPFS=/var/lib/mysql:rw" })
    void keepsTheOldestInstructorRegistrationWhenPresentAndDeduplicatesOnlyWithinEachPair(String url) throws Exception {
        try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE tutorial_group_registration (
                        id BIGINT PRIMARY KEY,
                        tutorial_group_id BIGINT NOT NULL,
                        student_id BIGINT NOT NULL,
                        type VARCHAR(25)
                    )
                    """);
            // Mixed types for one pair, then self registrations in a different group and a different student in the original group.
            statement.execute("""
                    INSERT INTO tutorial_group_registration (id, tutorial_group_id, student_id, type) VALUES
                        (1, 10, 100, 'SELF_REGISTRATION'),
                        (2, 10, 100, 'INSTRUCTOR_REGISTRATION'),
                        (3, 10, 100, 'INSTRUCTOR_REGISTRATION'),
                        (4, 11, 100, 'SELF_REGISTRATION'),
                        (5, 11, 100, 'SELF_REGISTRATION'),
                        (6, 10, 101, 'SELF_REGISTRATION')
                    """);

            var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            try (var liquibase = new Liquibase("config/liquibase/changelog/20261221133000_changelog.xml", new ClassLoaderResourceAccessor(), database)) {
                liquibase.update(new Contexts(), new LabelExpression());

                var remainingIds = new ArrayList<Long>();
                try (var result = statement.executeQuery("SELECT id FROM tutorial_group_registration ORDER BY id")) {
                    while (result.next()) {
                        remainingIds.add(result.getLong("id"));
                    }
                }
                assertThat(remainingIds).containsExactly(2L, 4L, 6L);

                assertThatExceptionOfType(SQLException.class)
                        .isThrownBy(() -> statement.executeUpdate("""
                                INSERT INTO tutorial_group_registration (id, tutorial_group_id, student_id, type)
                                VALUES (7, 10, 100, 'SELF_REGISTRATION')
                                """))
                        .satisfies(error -> assertThat(error.getSQLState()).startsWith("23"));
            }
        }
    }
}
