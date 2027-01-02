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
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.VcsStaffRepositoryAccessLog;
import de.tum.cit.aet.artemis.programming.dto.VcsAccessLogEntryDTO;

/**
 * Spring Data JPA repository for the access log of the tests and auxiliary repositories of programming exercises, see {@link VcsStaffRepositoryAccessLog}.
 */
@Profile(PROFILE_LOCALVC)
@Lazy
@Repository
public interface VcsStaffRepositoryAccessLogRepository extends ArtemisJpaRepository<VcsStaffRepositoryAccessLog, Long> {

    /**
     * The entries of a repository of an exercise that has no participation, oldest first.
     *
     * @param exerciseId     the exercise the repository belongs to
     * @param repositoryType the tests or the auxiliary repositories
     * @return the entries, ordered by id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.VcsAccessLogEntryDTO(entry.id, entry.user.id, entry.name, entry.email, entry.repositoryActionType,
                entry.authenticationMechanism, entry.commitHash, entry.ipAddress, entry.timestamp)
            FROM VcsStaffRepositoryAccessLog entry
            WHERE entry.exercise.id = :exerciseId
                AND entry.repositoryType = :repositoryType
            ORDER BY entry.id ASC
            """)
    List<VcsAccessLogEntryDTO> findAllByExerciseIdAndRepositoryType(@Param("exerciseId") long exerciseId, @Param("repositoryType") RepositoryType repositoryType);

    /**
     * The entries of an auxiliary repository, oldest first.
     *
     * @param auxiliaryRepositoryId the auxiliary repository
     * @return the entries, ordered by id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.VcsAccessLogEntryDTO(entry.id, entry.user.id, entry.name, entry.email, entry.repositoryActionType,
                entry.authenticationMechanism, entry.commitHash, entry.ipAddress, entry.timestamp)
            FROM VcsStaffRepositoryAccessLog entry
            WHERE entry.auxiliaryRepository.id = :auxiliaryRepositoryId
            ORDER BY entry.id ASC
            """)
    List<VcsAccessLogEntryDTO> findAllByAuxiliaryRepositoryId(@Param("auxiliaryRepositoryId") long auxiliaryRepositoryId);

    /**
     * Deletes the entries older than a date, for the cleanup.
     *
     * @param date the date before which the entries are outdated
     * @return the number of deleted entries
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM VcsStaffRepositoryAccessLog entry
            WHERE entry.timestamp < :date
            """)
    int deleteAllBeforeDate(@Param("date") ZonedDateTime date);
}
