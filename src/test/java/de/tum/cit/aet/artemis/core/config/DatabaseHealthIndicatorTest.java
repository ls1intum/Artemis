package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

class DatabaseHealthIndicatorTest {

    @Test
    void reportsProductVersionAndUrlWithoutParameters() throws SQLException {
        var dataSource = mock(DataSource.class);
        var connection = mock(Connection.class);
        var metaData = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(connection.isValid(anyInt())).thenReturn(true);
        when(metaData.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(metaData.getDatabaseProductVersion()).thenReturn("17.2");
        when(metaData.getURL()).thenReturn("jdbc:postgresql://db.example.org:5432/artemis?user=artemis&password=secret");

        var health = new DatabaseHealthIndicator(dataSource).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.PRODUCT, "PostgreSQL").containsEntry(HealthDetails.VERSION, "17.2").containsEntry(HealthDetails.URL,
                "jdbc:postgresql://db.example.org:5432/artemis");
    }

    @Test
    void aDatabaseThatDoesNotTellItsVersionAndUrlIsStillUp() throws SQLException {
        var dataSource = mock(DataSource.class);
        var connection = mock(Connection.class);
        var metaData = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(connection.isValid(anyInt())).thenReturn(true);
        when(metaData.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(metaData.getDatabaseProductVersion()).thenReturn(null);
        when(metaData.getURL()).thenReturn(null);

        var health = new DatabaseHealthIndicator(dataSource).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.PRODUCT, "PostgreSQL").doesNotContainKeys(HealthDetails.VERSION, HealthDetails.URL);
    }

    @Test
    void theIdentityIsReadOnceAndNotWithEveryCheck() throws SQLException {
        var dataSource = mock(DataSource.class);
        var connection = mock(Connection.class);
        var metaData = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(connection.isValid(anyInt())).thenReturn(true);
        when(metaData.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(metaData.getURL()).thenReturn("jdbc:postgresql://db/artemis");
        var indicator = new DatabaseHealthIndicator(dataSource);

        indicator.health();
        indicator.health();

        // the address is read only by the identity, which the first check remembers
        verify(metaData, times(1)).getURL();
    }
}
