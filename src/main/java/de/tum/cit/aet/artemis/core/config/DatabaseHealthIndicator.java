package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.jdbc.health.DataSourceHealthIndicator;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

/**
 * The health indicator of the database, which is the one of Spring Boot plus the exact product, its version and where it runs.
 * <p>
 * The bean name {@code dbHealthIndicator} makes Spring Boot not register its own indicator, so the component keeps the name {@code db}.
 * The product and the version do not change while the server runs, so they are read from the database once.
 */
@Lazy
@Profile(PROFILE_CORE)
@Component("dbHealthIndicator")
public class DatabaseHealthIndicator extends DataSourceHealthIndicator {

    private final DataSource dataSource;

    private final AtomicReference<DatabaseIdentity> identity = new AtomicReference<>();

    public DatabaseHealthIndicator(DataSource dataSource) {
        super(dataSource, null);
        this.dataSource = dataSource;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws Exception {
        try {
            super.doHealthCheck(builder);
        }
        finally {
            // also while the database is down, because that is when an administrator needs to know which one it is
            addIdentity(builder);
        }
    }

    private void addIdentity(Health.Builder builder) {
        DatabaseIdentity known = identity.get();
        if (known == null) {
            known = readIdentity();
            identity.set(known);
        }
        if (known != null) {
            builder.withDetail(HealthDetails.PRODUCT, known.product());
            known.version().ifPresent(version -> builder.withDetail(HealthDetails.VERSION, version));
            known.url().ifPresent(url -> builder.withDetail(HealthDetails.URL, url));
        }
    }

    /** The identity is nice to have. A database that cannot tell it is still reported by the check above. */
    private DatabaseIdentity readIdentity() {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();
            return new DatabaseIdentity(metaData.getDatabaseProductName(), HealthDetails.sanitizeVersion(metaData.getDatabaseProductVersion()),
                    Optional.ofNullable(HealthDetails.displayUrl(metaData.getURL())));
        }
        catch (SQLException _) {
            return null;
        }
    }

    private record DatabaseIdentity(String product, Optional<String> version, Optional<String> url) {
    }
}
