package de.tum.cit.aet.artemis.admin.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.admin.domain.CleanupJobExecution;
import de.tum.cit.aet.artemis.admin.domain.CleanupJobType;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the CleanupJobExecution entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CleanupJobExecutionRepository extends ArtemisJpaRepository<CleanupJobExecution, Long> {

    /**
     * The last execution of one cleanup job type.
     *
     * @param jobType       the type of the job
     * @param executionDate when a job of this type was executed last
     */
    record LastExecutionRow(CleanupJobType jobType, ZonedDateTime executionDate) {
    }

    /**
     * Finds the last execution of each of the given cleanup job types that was executed at least once.
     * Without the filter, a stored type that this version does not know (after going back from a later version) could not be read.
     *
     * @param jobTypes the job types to look for
     * @return one row per job type, in no particular order
     */
    @Query("""
            SELECT execution.cleanupJobType, MAX(execution.deletionTimestamp)
            FROM CleanupJobExecution execution
            WHERE execution.cleanupJobType IN :jobTypes
            GROUP BY execution.cleanupJobType
            """)
    List<LastExecutionRow> findLastExecutions(@Param("jobTypes") Collection<CleanupJobType> jobTypes);
}
