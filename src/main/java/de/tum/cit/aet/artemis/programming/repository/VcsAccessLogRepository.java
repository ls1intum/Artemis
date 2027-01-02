package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALVC;

import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.VcsAccessLog;
import de.tum.cit.aet.artemis.programming.dto.VcsAccessLogEntryDTO;

/**
 * Spring Data JPA repository for the User entity.<br>
 * <br>
 * <p>
 * <b>Note</b>: Please keep in mind that the User entities are soft-deleted when adding new queries to this repository.
 * If you don't need deleted user entities, add `WHERE user.deleted = FALSE` to your query.
 * </p>
 */
@Profile(PROFILE_LOCALVC)
@Lazy
@Repository
public interface VcsAccessLogRepository extends ArtemisJpaRepository<VcsAccessLog, Long> {

    /**
     * Retrieves the access log entries of the specified participation, ordered by their id in ascending order.
     *
     * @param participationId the ID of the participation to filter the access logs by.
     * @return the entries for the given participation ID, sorted by log ID in ascending order.
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.VcsAccessLogEntryDTO(vcsAccessLog.id, vcsAccessLog.user.id, vcsAccessLog.name, vcsAccessLog.email, vcsAccessLog.repositoryActionType,
                vcsAccessLog.authenticationMechanism, vcsAccessLog.commitHash, vcsAccessLog.ipAddress, vcsAccessLog.timestamp)
            FROM VcsAccessLog vcsAccessLog
            WHERE vcsAccessLog.participation.id = :participationId
            ORDER BY vcsAccessLog.id ASC
            """)
    List<VcsAccessLogEntryDTO> findAllByParticipationId(@Param("participationId") long participationId);

    /**
     * Deletes the entries older than a date, for the cleanup.
     *
     * @param date the date before which the entries are outdated
     * @return the number of deleted entries
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM VcsAccessLog vcsAccessLog
            WHERE vcsAccessLog.timestamp < :date
            """)
    int deleteAllBeforeDate(@Param("date") ZonedDateTime date);
}
