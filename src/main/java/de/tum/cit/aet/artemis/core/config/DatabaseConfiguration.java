package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.util.function.SingletonSupplier;

import de.tum.cit.aet.artemis.core.repository.base.RepositoryImpl;

@Profile(PROFILE_CORE)
@Configuration
@Lazy
@EnableJpaRepositories(basePackages = { "de.tum.cit.aet.artemis.account.repository", "de.tum.cit.aet.artemis.admin.repository", "de.tum.cit.aet.artemis.assessment.repository",
        "de.tum.cit.aet.artemis.atlas.repository", "de.tum.cit.aet.artemis.communication.repository", "de.tum.cit.aet.artemis.core.repository",
        "de.tum.cit.aet.artemis.course.repository", "de.tum.cit.aet.artemis.deimos.repository", "de.tum.cit.aet.artemis.exam.repository",
        "de.tum.cit.aet.artemis.exercise.repository", "de.tum.cit.aet.artemis.fileupload.repository", "de.tum.cit.aet.artemis.globalsearch.repository",
        "de.tum.cit.aet.artemis.hyperion.repository", "de.tum.cit.aet.artemis.iris.repository", "de.tum.cit.aet.artemis.lecture.repository",
        "de.tum.cit.aet.artemis.localci.repository", "de.tum.cit.aet.artemis.lti.repository", "de.tum.cit.aet.artemis.modeling.repository",
        "de.tum.cit.aet.artemis.notification.repository", "de.tum.cit.aet.artemis.plagiarism.repository", "de.tum.cit.aet.artemis.programming.repository",
        "de.tum.cit.aet.artemis.quiz.repository", "de.tum.cit.aet.artemis.text.repository", "de.tum.cit.aet.artemis.tutorialgroup.repository",
        "de.tum.cit.aet.artemis.videosource.repository" }, repositoryBaseClass = RepositoryImpl.class, queryEnhancerSelector = StaticQueryEnhancerSelector.class)
@EnableJpaAuditing(auditorAwareRef = "springSecurityAuditorAware")
@EnableTransactionManagement
public class DatabaseConfiguration {

    private final SingletonSupplier<String> databaseProduct;

    public DatabaseConfiguration(ObjectProvider<DataSource> dataSource) {
        this.databaseProduct = SingletonSupplier.of(() -> identifyDatabase(dataSource.getObject()));
    }

    /** @return whether the first connection identified PostgreSQL as the database product */
    public boolean isPostgreSql() {
        return "PostgreSQL".equals(databaseProduct.obtain());
    }

    private static String identifyDatabase(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            return connection.getMetaData().getDatabaseProductName();
        }
        catch (SQLException e) {
            throw new DataAccessResourceFailureException("Cannot identify the database product", e);
        }
    }

    /** Spring Data looks up this concrete type when creating each repository factory. */
    @Bean
    StaticQueryEnhancerSelector staticQueryEnhancerSelector() {
        return new StaticQueryEnhancerSelector();
    }
}
