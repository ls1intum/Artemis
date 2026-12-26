package de.tum.cit.aet.artemis.core.util;

/**
 * Empty databases of both supported systems for tests that run a single changeset against tables they create themselves.
 * <p>
 * All tests that use the same URL share one container, which keeps running until the test JVM ends ({@code TC_DAEMON}), because starting a container takes most of the time
 * of such a test. A test must therefore create only tables that no other migration test uses.
 */
public final class MigrationTestDatabases {

    public static final String POSTGRESQL = "jdbc:tc:postgresql:18.4-alpine:///migration?TC_DAEMON=true";

    // REMOVE_IN_ARTEMIS_11 (MySQL)
    // MySQL may perform many fsyncs when it first initializes its data directory, which can slow startup on a busy CI runner, so it lives in memory
    public static final String MYSQL = "jdbc:tc:mysql:8.4:///migration?TC_DAEMON=true&TC_TMPFS=/var/lib/mysql:rw";

    private MigrationTestDatabases() {
    }
}
