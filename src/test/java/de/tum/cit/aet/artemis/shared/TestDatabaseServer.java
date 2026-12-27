package de.tum.cit.aet.artemis.shared;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.SystemUtils;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.github.dockerjava.api.model.ContainerNetwork;
import com.zaxxer.hikari.HikariDataSource;

import de.tum.cit.aet.artemis.core.config.liquibase.ArtemisSpringLiquibase;
import liquibase.exception.LiquibaseException;

/**
 * The database server that all Spring contexts of the test JVM share. Every context gets a database of its own.
 * <p>
 * Liquibase needs several seconds to create the schema. On PostgreSQL it therefore runs only once, in a template database that the server copies for each context.
 * {@link #start(Type)} lets the server start in the background, so it is usually ready when the first context asks for its database.
 */
public final class TestDatabaseServer {

    public enum Type {
        POSTGRES,
        // REMOVE_IN_ARTEMIS_11 (MySQL)
        MYSQL
    }

    /** Overrides the type that {@code application.yml} selects, see {@code gradle/test.gradle}. */
    public static final String TYPE_PROPERTY = "artemis.test.database.type";

    private static final String TEMPLATE_DATABASE = "artemis_template";

    private static final Map<Type, CompletableFuture<TestDatabaseServer>> SERVERS = new ConcurrentHashMap<>();

    private final AtomicInteger numberOfDatabases = new AtomicInteger();

    private final Type type;

    private final JdbcDatabaseContainer<?> container;

    /** The host and the port for the connections of the tests. */
    private final String address;

    private TestDatabaseServer(Type type) {
        this.type = type;
        this.container = switch (type) {
            case POSTGRES -> newPostgresContainer();
            case MYSQL -> newMySqlContainer();
        };
        container.start();
        this.address = findAddress();
        if (type == Type.POSTGRES) {
            execute("CREATE DATABASE " + TEMPLATE_DATABASE);
            createSchema(TEMPLATE_DATABASE);
        }
    }

    /**
     * Starts the server in the background, unless this happened before.
     *
     * @param type the database system
     * @return the server, once it accepts connections and the schema can be copied
     */
    public static CompletableFuture<TestDatabaseServer> start(Type type) {
        return SERVERS.computeIfAbsent(type,
                key -> CompletableFuture.supplyAsync(() -> new TestDatabaseServer(key), task -> Thread.ofPlatform().daemon().name("test-database-start").start(task)));
    }

    /**
     * Creates a database with the current schema and no data.
     *
     * @return a connection pool for the new database
     */
    public HikariDataSource createDatabase() {
        String database = "artemis_" + numberOfDatabases.incrementAndGet();
        switch (type) {
            case POSTGRES -> execute("CREATE DATABASE " + database + " TEMPLATE " + TEMPLATE_DATABASE);
            case MYSQL -> {
                execute("CREATE DATABASE " + database);
                createSchema(database);
            }
        }
        return newConnectionPool(database);
    }

    private HikariDataSource newConnectionPool(String database) {
        HikariDataSource pool = new HikariDataSource();
        pool.setPoolName(database);
        pool.setJdbcUrl(jdbcUrl(database));
        pool.setUsername(container.getUsername());
        pool.setPassword(container.getPassword());
        pool.setMaximumPoolSize(10);
        pool.setMinimumIdle(0);
        // The same setting as in production, where Hibernate manages the transactions itself.
        pool.setAutoCommit(false);
        if (type == Type.POSTGRES) {
            // Columns without a time zone would otherwise shift by the offset of the machine that runs the tests, because Hibernate does not apply its own setting everywhere.
            pool.setConnectionInitSql("SET TIME ZONE 'UTC'");
        }
        return pool;
    }

    private void createSchema(String database) {
        ArtemisSpringLiquibase liquibase = new ArtemisSpringLiquibase();
        liquibase.setDataSource(new DriverManagerDataSource(jdbcUrl(database), container.getUsername(), container.getPassword()));
        liquibase.setResourceLoader(new DefaultResourceLoader());
        liquibase.setChangeLog("classpath:config/liquibase/master.xml");
        liquibase.setContexts("tests");
        try {
            liquibase.afterPropertiesSet();
        }
        catch (LiquibaseException e) {
            throw new IllegalStateException("Could not create the schema of the test database", e);
        }
    }

    private void execute(String sql) {
        try (var connection = DriverManager.getConnection(container.getJdbcUrl(), container.getUsername(), container.getPassword()); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
        catch (SQLException e) {
            throw new IllegalStateException("Could not execute on the test database server: " + sql, e);
        }
    }

    private String jdbcUrl(String database) {
        return switch (type) {
            case POSTGRES -> "jdbc:postgresql://" + address + "/" + database;
            case MYSQL -> "jdbc:mysql://" + address + "/" + database + "?useSSL=false&allowPublicKeyRetrieval=true";
        };
    }

    /**
     * Prefers the address of the container over the port that Docker forwards to it. On the machines that run our tests, the forwarding takes about a third of the time of a simple
     * query, and an integration test sends several hundred of them. Only Linux can reach the address of a container directly.
     */
    private String findAddress() {
        int port = switch (type) {
            case POSTGRES -> PostgreSQLContainer.POSTGRESQL_PORT;
            case MYSQL -> MySQLContainer.MYSQL_PORT;
        };
        if (SystemUtils.IS_OS_LINUX) {
            for (ContainerNetwork network : container.getContainerInfo().getNetworkSettings().getNetworks().values()) {
                String host = network.getIpAddress();
                if (StringUtils.isNotBlank(host) && isReachable(host, port)) {
                    return host + ":" + port;
                }
            }
        }
        return container.getHost() + ":" + container.getMappedPort(port);
    }

    private static boolean isReachable(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 500);
            return true;
        }
        catch (IOException _) {
            return false;
        }
    }

    private static JdbcDatabaseContainer<?> newPostgresContainer() {
        DockerImageName image = DockerImageName.parse("docker.io/library/postgres:" + requiredVersion("postgres.version") + System.getProperty("postgres.image.variant", ""))
                .asCompatibleSubstituteFor("postgres");
        // The data only has to survive until the end of the run: it lives in memory, and nothing waits until it is written.
        return new PostgreSQLContainer(image).withTmpFs(Map.of("/var/lib/postgresql", "rw,noexec,nosuid")).withEnv("POSTGRES_INITDB_ARGS", "--nosync").withCommand("postgres", "-c",
                "fsync=off", "-c", "synchronous_commit=off", "-c", "full_page_writes=off", "-c", "max_connections=200", "-c", "shared_buffers=256MB", "-c", "max_wal_size=1GB",
                "-c", "random_page_cost=1.1", "-c", "jit=off");
    }

    private static JdbcDatabaseContainer<?> newMySqlContainer() {
        DockerImageName image = DockerImageName.parse("docker.io/library/mysql:" + requiredVersion("mysql.version")).asCompatibleSubstituteFor("mysql");
        return new MySQLContainer(image).withUsername("root").withTmpFs(Map.of("/var/lib/mysql", "rw")).withCommand("mysqld", "--innodb-flush-log-at-trx-commit=0",
                "--innodb-doublewrite=0", "--skip-log-bin", "--innodb-buffer-pool-size=512M", "--max-connections=200");
    }

    private static String requiredVersion(String property) {
        String version = System.getProperty(property);
        if (version == null || version.isBlank()) {
            throw new IllegalStateException("The system property '" + property + "' is missing. gradle/test.gradle derives it from .env, so run the tests through Gradle.");
        }
        return version;
    }
}
