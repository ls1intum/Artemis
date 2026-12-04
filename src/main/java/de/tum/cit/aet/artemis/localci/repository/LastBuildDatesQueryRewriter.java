package de.tum.cit.aet.artemis.localci.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;

import javax.sql.DataSource;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.QueryRewriter;
import org.springframework.stereotype.Component;
import org.springframework.util.function.SingletonSupplier;

@Profile(PROFILE_CORE)
@Lazy
@Component
public class LastBuildDatesQueryRewriter implements QueryRewriter {

    private static final int INDEXED_IMAGE_LIMIT = 1024;

    // The MIN and MAX lookups use idx_build_job_docker_image_build_start_date. The terminal null
    // from MIN serves as the null-image group if those jobs exist. Ordering by both index columns
    // with LIMIT 1 makes that group a bounded lookup even when many jobs have a null image.
    // Probe once past the limit. A named image there selects the grouped fallback and skips the MAX lookups.
    private static final String POSTGRESQL_QUERY = String.format(Locale.ROOT, """
            WITH images AS (
                SELECT MIN(b.dockerImage) AS dockerImage, 1 AS imageNumber
                FROM BuildJob b
                UNION ALL
                SELECT (SELECT MIN(b.dockerImage) FROM BuildJob b WHERE b.dockerImage > i.dockerImage) AS dockerImage,
                    i.imageNumber + 1 AS imageNumber
                FROM images i
                WHERE i.dockerImage IS NOT NULL AND i.imageNumber <= %1$d
            ),
            overflow AS (
                SELECT i.imageNumber AS imageNumber
                FROM images i
                WHERE i.imageNumber > %1$d AND i.dockerImage IS NOT NULL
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
            WHERE NOT EXISTS (SELECT 1 FROM overflow)
                AND (i.dockerImage IS NOT NULL OR EXISTS (SELECT 1 FROM BuildJob b WHERE b.dockerImage IS NULL))
            UNION ALL
            SELECT new de.tum.cit.aet.artemis.buildagent.dto.DockerImageBuild(b.dockerImage, MAX(b.buildStartDate))
            FROM BuildJob b
            WHERE EXISTS (SELECT 1 FROM overflow)
            GROUP BY b.dockerImage
            """, INDEXED_IMAGE_LIMIT);

    private final SingletonSupplier<Boolean> postgreSql;

    public LastBuildDatesQueryRewriter(ObjectProvider<DataSource> dataSource) {
        this.postgreSql = SingletonSupplier.of(() -> isPostgreSql(dataSource.getObject()));
    }

    @Override
    public String rewrite(String query, Sort sort) {
        // MySQL can already use a loose index scan for the grouped MAX.
        return Boolean.TRUE.equals(postgreSql.obtain()) ? POSTGRESQL_QUERY : query;
    }

    private static boolean isPostgreSql(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            return "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName());
        }
        catch (SQLException e) {
            throw new DataAccessResourceFailureException("Cannot identify the database product", e);
        }
    }
}
