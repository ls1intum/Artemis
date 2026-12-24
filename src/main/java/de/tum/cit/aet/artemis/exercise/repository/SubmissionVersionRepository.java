package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionVersion;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionVersionDTO.VersionRowDTO;

/**
 * Spring Data repository for the SubmissionVersion entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SubmissionVersionRepository extends ArtemisJpaRepository<SubmissionVersion, Long> {

    @Query("""
            SELECT version
            FROM SubmissionVersion version
                LEFT JOIN version.submission submission
                LEFT JOIN submission.versions
            WHERE submission.id = :submissionId
                AND version.id = (SELECT max(v.id) FROM submission.versions v)
            """)
    Optional<SubmissionVersion> findLatestVersion(@Param("submissionId") long submissionId);

    @Query("""
            SELECT v.id, v.createdDate, v.content
            FROM SubmissionVersion v
            WHERE v.submission.id = :submissionId
            ORDER BY v.createdDate ASC, v.id ASC
            """)
    List<VersionRowDTO> findVersionRowsBySubmissionId(@Param("submissionId") long submissionId);

    /**
     * Insert the snapshot only while both parents still exist. Bulk inserts bypass auditing listeners.
     *
     * @param submissionId submission being versioned
     * @param authorId     author of this update
     * @param content      serialized content at the time of the request
     * @param now          creation and modification time
     * @return the number of inserted versions
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            INSERT INTO SubmissionVersion (submission, author, content, createdDate, lastModifiedDate)
            SELECT s, u, :content, :now, :now
            FROM Submission s, User u
            WHERE s.id = :submissionId
                AND u.id = :authorId
            """)
    int insertVersion(long submissionId, long authorId, String content, Instant now);
}
