package de.tum.cit.aet.artemis.atlas.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import jakarta.persistence.LockModeType;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.CompetencyProgressConfidenceReason;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.export.CompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.export.UserCompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryProgressDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface CompetencyProgressRepository extends ArtemisJpaRepository<CompetencyProgress, Long> {

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId
            """)
    void deleteAllByCompetencyId(@Param("competencyId") long competencyId);

    /**
     * Read only the user IDs from the composite key. Recalculation already reads each progress row before updating it.
     *
     * @param competencyId the competency whose existing progress is being recalculated
     * @return the IDs of users with a progress row for this competency, including those with zero progress
     */
    @Query("""
            SELECT cp.id.userId
            FROM CompetencyProgress cp
            WHERE cp.id.competencyId = :competencyId
            """)
    Set<Long> findUserIdsWithProgressByCompetencyId(long competencyId);

    @Query("""
            SELECT cp
            FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId
                AND cp.user.id = :userId
            """)
    Optional<CompetencyProgress> findByCompetencyIdAndUserId(@Param("competencyId") long competencyId, @Param("userId") long userId);

    /**
     * Serialize calculation and persistence of existing rows, including refreshes that leave the repetition date untouched.
     * A competing refresh must read its inputs after the previous writer commits. Inserts are reconciled separately.
     *
     * @param competencyId competency being refreshed
     * @param userIds      learners in this batch
     * @param refresh      calculate from current inputs and update locked rows
     * @param <T>          result type
     * @return the result of the refresh
     */
    @Transactional
    default <T> T withProgressForUpdate(long competencyId, Set<Long> userIds, Function<List<MasteryProgressDTO>, T> refresh) {
        return refresh.apply(findProgressForRefresh(competencyId, userIds));
    }

    @Transactional
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT cp.user.id, cp.progress, cp.confidence, cp.confidenceReason, cp.lastModifiedDate
            FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId AND cp.user.id IN :userIds
            ORDER BY cp.id.competencyId, cp.id.userId
            """)
    List<MasteryProgressDTO> findProgressForRefresh(@Param("competencyId") long competencyId, @Param("userIds") Set<Long> userIds);

    /**
     * Write one bounded batch without merging detached users. Check the version read before loading the
     * inputs so a late calculation cannot overwrite a concurrent refresh. Return the keys to recompute.
     *
     * @param competencyId competency being refreshed
     * @param previous     progress read before calculating this batch, keyed by learner id
     * @param calculated   new values keyed by learner id
     * @return learner ids whose progress changed concurrently
     */
    @Transactional
    default Set<Long> saveProgressBatch(long competencyId, Map<Long, MasteryProgressDTO> previous, Map<Long, CompetencyProgress> calculated) {
        Set<Long> conflicts = new HashSet<>();
        Set<Long> unchanged = new HashSet<>();
        Instant now = Instant.now();
        calculated.forEach((userId, value) -> {
            var before = previous.get(userId);
            // Repetition recommendations use this timestamp. Preserve it when recalculation changed nothing.
            if (before != null && value.getProgress().equals(before.progress()) && value.getConfidence().equals(before.confidence())
                    && value.getConfidenceReason() == before.confidenceReason()) {
                unchanged.add(userId);
                return;
            }
            int changed = before == null ? insertProgress(competencyId, userId, value.getProgress(), value.getConfidence(), value.getConfidenceReason(), now)
                    : updateProgressAndConfidence(competencyId, userId, value.getProgress(), value.getConfidence(), value.getConfidenceReason(), now, before.modified(),
                            before.progress(), before.confidence(), before.confidenceReason());
            if (changed == 0) {
                conflicts.add(userId);
            }
        });
        // A completion followed by an undo can look unchanged even though another refresh wrote in between.
        // Recheck all skipped rows in one read and reconcile any changed or missing snapshots.
        if (!unchanged.isEmpty()) {
            for (var current : findProgressForRefresh(competencyId, unchanged)) {
                if (current.equals(previous.get(current.userId()))) {
                    unchanged.remove(current.userId());
                }
            }
            conflicts.addAll(unchanged);
        }
        return conflicts;
    }

    @Modifying
    @Query("""
            INSERT INTO CompetencyProgress (competency, user, progress, confidence, confidenceReason, lastModifiedDate)
            SELECT c, student, :progress, :confidence, :reason, :now
            FROM CourseCompetency c, User student
            WHERE c.id = :competencyId AND student.id = :userId
                AND NOT EXISTS (SELECT 1 FROM CompetencyProgress cp WHERE cp.competency = c AND cp.user = student)
            """)
    int insertProgress(@Param("competencyId") long competencyId, @Param("userId") long userId, @Param("progress") Double progress, @Param("confidence") Double confidence,
            @Param("reason") CompetencyProgressConfidenceReason reason, @Param("now") Instant now);

    @Modifying
    @Query("""
            UPDATE CompetencyProgress cp
            SET cp.progress = :progress, cp.confidence = :confidence, cp.confidenceReason = :reason, cp.lastModifiedDate = :now
            WHERE cp.competency.id = :competencyId AND cp.user.id = :userId
                AND cp.lastModifiedDate IS NOT DISTINCT FROM :previousDate
                AND cp.progress IS NOT DISTINCT FROM :previousProgress
                AND cp.confidence IS NOT DISTINCT FROM :previousConfidence
                AND cp.confidenceReason = :previousReason
            """)
    int updateProgressAndConfidence(@Param("competencyId") long competencyId, @Param("userId") long userId, @Param("progress") Double progress,
            @Param("confidence") Double confidence, @Param("reason") CompetencyProgressConfidenceReason reason, @Param("now") Instant now,
            @Param("previousDate") @Nullable Instant previousDate, @Param("previousProgress") Double previousProgress, @Param("previousConfidence") Double previousConfidence,
            @Param("previousReason") CompetencyProgressConfidenceReason previousReason);

    @Query("""
            SELECT cp
            FROM CompetencyProgress cp
                LEFT JOIN cp.competency
            WHERE cp.competency IN :competencies
                AND cp.user.id = :userId
            """)
    Set<CompetencyProgress> findByCompetenciesAndUser(@Param("competencies") Collection<? extends CourseCompetency> competencies, @Param("userId") long userId);

    @Query("""
            SELECT cp
            FROM CompetencyProgress cp
                LEFT JOIN FETCH cp.user
                LEFT JOIN FETCH cp.competency
            WHERE cp.competency.id = :competencyId
                AND cp.user.id = :userId
            """)
    Optional<CompetencyProgress> findEagerByCompetencyIdAndUserId(@Param("competencyId") long competencyId, @Param("userId") long userId);

    @Query("""
            SELECT cp
            FROM CompetencyProgress cp
            WHERE cp.competency.id IN :competencyIds
                AND cp.user.id = :userId
            """)
    Set<CompetencyProgress> findAllByCompetencyIdsAndUserId(@Param("competencyIds") Set<Long> competencyIds, @Param("userId") long userId);

    @Query("""
            SELECT COUNT(cp)
            FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId
            """)
    long countByCompetency(@Param("competencyId") long competencyId);

    @Query("""
            SELECT COUNT(cp)
            FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId
                AND cp.progress * cp.confidence >= :masteryThreshold
            """)
    long countByCompetencyAndMastered(@Param("competencyId") long competencyId, @Param("masteryThreshold") int masteryThreshold);

    @Query("""
            SELECT cp
            FROM CourseCompetency c
                LEFT JOIN CompetencyRelation cr ON cr.tailCompetency = c
                LEFT JOIN CourseCompetency priorC ON priorC = cr.headCompetency
                LEFT JOIN FETCH CompetencyProgress cp ON cp.competency = priorC
            WHERE cr.type <> de.tum.cit.aet.artemis.atlas.domain.competency.RelationType.MATCHES
                AND cp.user = :user
                AND c = :competency
            """)
    Set<CompetencyProgress> findAllPriorByCompetencyId(@Param("competency") CourseCompetency competency, @Param("user") User userId);

    /**
     * Find all competency progress records for a course for export.
     *
     * @param courseId the id of the course
     * @return list of competency progress export DTOs
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.export.CompetencyProgressExportDTO(
                cp.competency.id, cp.competency.title, cp.user.login, cp.progress, cp.confidence, cp.lastModifiedDate)
            FROM CompetencyProgress cp
            WHERE cp.competency.course.id = :courseId
            """)
    List<CompetencyProgressExportDTO> findAllForExportByCourseId(@Param("courseId") long courseId);

    /**
     * Count the number of competency progress records for a course.
     *
     * @param courseId the id of the course
     * @return the count of progress records
     */
    @Query("""
            SELECT COUNT(cp)
            FROM CompetencyProgress cp
            WHERE cp.competency.course.id = :courseId
            """)
    long countByCourseId(@Param("courseId") long courseId);

    /**
     * Find all competency progress records for a user for GDPR data export.
     *
     * @param userId the id of the user
     * @return list of user competency progress export DTOs with course information
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.export.UserCompetencyProgressExportDTO(
                cp.competency.course.id, cp.competency.course.title, cp.competency.id, cp.competency.title,
                cp.progress, cp.confidence, cp.lastModifiedDate)
            FROM CompetencyProgress cp
            WHERE cp.user.id = :userId
            ORDER BY cp.competency.course.title, cp.competency.title
            """)
    List<UserCompetencyProgressExportDTO> findAllForExportByUserId(@Param("userId") long userId);
}
