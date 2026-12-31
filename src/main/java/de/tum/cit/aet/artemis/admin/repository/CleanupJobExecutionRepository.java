package de.tum.cit.aet.artemis.admin.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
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
     * Finds the last execution of every cleanup job type that was executed at least once.
     *
     * @return one row per job type, in no particular order
     */
    @Query("""
            SELECT execution.cleanupJobType, MAX(execution.deletionTimestamp)
            FROM CleanupJobExecution execution
            GROUP BY execution.cleanupJobType
            """)
    List<LastExecutionRow> findLastExecutions();
}
