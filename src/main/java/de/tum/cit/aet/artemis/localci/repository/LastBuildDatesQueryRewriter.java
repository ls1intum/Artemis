package de.tum.cit.aet.artemis.localci.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.QueryRewriter;
import org.springframework.stereotype.Component;

@Profile(PROFILE_CORE)
@Lazy
@Component
public class LastBuildDatesQueryRewriter implements QueryRewriter {

    // The MIN and MAX lookups use idx_build_job_docker_image_build_start_date. The terminal null
    // from MIN serves as the null-image group if those jobs exist. Ordering by both index columns
    // with LIMIT 1 makes that group a bounded lookup even when many jobs have a null image.
    private static final String POSTGRESQL_QUERY = """
            WITH images AS (
                SELECT MIN(b.dockerImage) AS dockerImage
                FROM BuildJob b
                UNION ALL
                SELECT (SELECT MIN(b.dockerImage) FROM BuildJob b WHERE b.dockerImage > i.dockerImage) AS dockerImage
                FROM images i
                WHERE i.dockerImage IS NOT NULL
            )
            SELECT new de.tum.cit.aet.artemis.buildagent.dto.DockerImageBuild(
                i.dockerImage,
                CASE WHEN i.dockerImage IS NULL
                    THEN (SELECT b.buildStartDate FROM BuildJob b
                          WHERE b.dockerImage IS NULL AND b.buildStartDate IS NOT NULL
                          ORDER BY b.dockerImage DESC, b.buildStartDate DESC
                          LIMIT 1)
                    ELSE (SELECT MAX(b.buildStartDate) FROM BuildJob b WHERE b.dockerImage = i.dockerImage)
                END
            )
            FROM images i
            WHERE i.dockerImage IS NOT NULL OR EXISTS (SELECT 1 FROM BuildJob b WHERE b.dockerImage IS NULL)
            """;

    private final boolean postgresql;

    public LastBuildDatesQueryRewriter(EntityManagerFactory entityManagerFactory) {
        // Read the resolved Hibernate dialect once. Spring Data executes the resulting HQL.
        postgresql = entityManagerFactory.unwrap(SessionFactoryImplementor.class).getJdbcServices().getDialect() instanceof PostgreSQLDialect;
    }

    @Override
    public String rewrite(String query, Sort sort) {
        // MySQL can already use a loose index scan for the grouped MAX.
        return postgresql ? POSTGRESQL_QUERY : query;
    }
}
