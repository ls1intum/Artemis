package de.tum.cit.aet.artemis.shared.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;

import de.tum.cit.aet.artemis.shared.TestDatabaseServer;

/**
 * Gives every Spring test context a database of its own on the server that all contexts share.
 */
@Profile(PROFILE_CORE)
@Configuration
@Lazy
public class TestDataSourceConfig {

    @Bean
    DataSource dataSource(@Value("${" + TestDatabaseServer.TYPE_PROPERTY + "}") TestDatabaseServer.Type type) {
        return TestDatabaseServer.start(type).join().createDatabase();
    }
}
