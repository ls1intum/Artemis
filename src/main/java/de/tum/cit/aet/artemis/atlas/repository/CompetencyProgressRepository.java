package de.tum.cit.aet.artemis.atlas.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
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
import de.tum.cit.aet.artemis.atlas.dto.CompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.export.CompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.export.UserCompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyProgressDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface CompetencyProgressRepository extends ArtemisJpaRepository<CompetencyProgress, Long> {

    /**
     * Clear both published values together while retaining course content and path membership.
     *
     * @param courseId course whose student data is being reset
     */
    @Transactional
    default void resetProgressByCourseId(long courseId) {
        deleteProgressByCourseId(courseId);
        clearPathProgressByCourseId(courseId);
    }

    @Modifying
    @Query("""
            DELETE FROM CompetencyProgress cp
            WHERE cp.competency.id IN (SELECT c.id FROM CourseCompetency c WHERE c.course.id = :courseId)
            """)
    void deleteProgressByCourseId(@Param("courseId") long courseId);

    @Modifying
    @Query("""
            UPDATE LearningPath lp
            SET lp.progress = 0
            WHERE lp.course.id = :courseId AND lp.progress <> 0
            """)
    void clearPathProgressByCourseId(@Param("courseId") long courseId);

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

    /**
     * Fetches the progress of a user in each competency of a course, for practice question selection.
     * Uses a constructor projection, so the eagerly fetched competency of each progress is not loaded.
     *
     * @param courseId the ID of the course
     * @param userId   the ID of the user
     * @return one entry per competency of the course in which the user has a progress
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyProgressDTO(c.id, cp.progress, cp.confidence)
            FROM CompetencyProgress cp
                JOIN cp.competency c
            WHERE c.course.id = :courseId
                AND cp.user.id = :userId
            """)
    List<PracticeCompetencyProgressDTO> findAllPracticeProgressByCourseIdAndUserId(@Param("courseId") long courseId, @Param("userId") long userId);

    @Query("""
            SELECT cp
            FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId
                AND cp.user.id = :userId
            """)
    Optional<CompetencyProgress> findByCompetencyIdAndUserId(@Param("competencyId") long competencyId, @Param("userId") long userId);

    /**
     * Run a refresh against a plain snapshot. Conditional updates reject stale values, and a failure
     * rolls back all existing-row writes in this batch. Inserts are reconciled separately.
     *
     * @param competencyIds competencies being refreshed
     * @param userIds       learners in this batch
     * @param refresh       calculate from current inputs and update existing rows
     * @param <T>           result type
     * @return the result of the refresh
     */
    @Transactional
    default <T> T withProgressSnapshot(Set<Long> competencyIds, Set<Long> userIds, Function<List<MasteryProgressDTO>, T> refresh) {
        return refresh.apply(findProgressForRefresh(competencyIds, userIds));
    }

    @Query("""
            SELECT cp.competency.id, cp.user.id, cp.progress, cp.confidence, cp.confidenceReason, cp.lastModifiedDate
            FROM CompetencyProgress cp
            WHERE cp.competency.id IN :competencyIds AND cp.user.id IN :userIds
            ORDER BY cp.id.competencyId, cp.id.userId
            """)
    List<MasteryProgressDTO> findProgressForRefresh(@Param("competencyIds") Set<Long> competencyIds, @Param("userIds") Set<Long> userIds);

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
        // Many learners share the same rounded progress, especially on the first exercise. Write
        // them together only when both the new value and every optimistic check are identical.
        record Value(Double progress, Double confidence, CompetencyProgressConfidenceReason reason) {
        }
        record Write(Value value, @Nullable Value previousValue, @Nullable Instant modified) {
        }
        Map<Write, Set<Long>> writes = new LinkedHashMap<>();
        calculated.forEach((userId, value) -> {
            var before = previous.get(userId);
            // Repetition recommendations use this timestamp. Preserve it when recalculation changed nothing.
            if (before != null && before.matches(value)) {
                unchanged.add(userId);
                return;
            }
            var next = new Value(value.getProgress(), value.getConfidence(), value.getConfidenceReason());
            var prior = before == null ? null : new Value(before.progress(), before.confidence(), before.confidenceReason());
            var write = new Write(next, prior, before == null ? null : before.modified());
            writes.computeIfAbsent(write, ignored -> new HashSet<>()).add(userId);
        });
        Instant now = Instant.now();
        writes.forEach((write, ids) -> {
            var value = write.value();
            var before = write.previousValue();
            int changed = before == null ? insertProgress(competencyId, ids, value.progress(), value.confidence(), value.reason(), now)
                    : updateProgressAndConfidence(competencyId, ids, value.progress(), value.confidence(), value.reason(), now, write.modified(), before.progress(),
                            before.confidence(), before.reason());
            // The row count cannot identify a conflicting key. Re-read the group on the bounded retry.
            if (changed != ids.size()) {
                conflicts.addAll(ids);
            }
        });
        // A completion followed by an undo can look unchanged even though another refresh wrote in between.
        // Recheck all skipped rows in one read and reconcile any changed or missing snapshots.
        if (!unchanged.isEmpty()) {
            for (var current : findProgressForRefresh(Set.of(competencyId), unchanged)) {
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
            WHERE c.id = :competencyId AND student.id IN :userIds
                AND NOT EXISTS (SELECT 1 FROM CompetencyProgress cp WHERE cp.competency = c AND cp.user = student)
            """)
    int insertProgress(@Param("competencyId") long competencyId, @Param("userIds") Set<Long> userIds, @Param("progress") Double progress, @Param("confidence") Double confidence,
            @Param("reason") CompetencyProgressConfidenceReason reason, @Param("now") Instant now);

    @Modifying
    @Query("""
            UPDATE CompetencyProgress cp
            SET cp.progress = :progress, cp.confidence = :confidence, cp.confidenceReason = :reason, cp.lastModifiedDate = :now
            WHERE cp.competency.id = :competencyId AND cp.user.id IN :userIds
                AND cp.lastModifiedDate IS NOT DISTINCT FROM :previousDate
                AND cp.progress IS NOT DISTINCT FROM :previousProgress
                AND cp.confidence IS NOT DISTINCT FROM :previousConfidence
                AND cp.confidenceReason = :previousReason
            """)
    int updateProgressAndConfidence(@Param("competencyId") long competencyId, @Param("userIds") Set<Long> userIds, @Param("progress") Double progress,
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
            SELECT cp.progress, cp.confidence, cp.confidenceReason
            FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId AND cp.user.id = :userId
            """)
    Optional<CompetencyProgressDTO> findStudentProgress(long competencyId, long userId);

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

    /**
     * Mark affected learners while the result and its membership are still visible. Commit the marker
     * and deletion together so the scheduler cannot consume it while the old grade still exists.
     *
     * @param resultId result being removed
     * @param delete   database operation removing the result
     */
    @Transactional
    default void withResultRemoval(long resultId, Runnable delete) {
        markForRefresh(resultId, UUID.randomUUID().toString());
        delete.run();
    }

    @Modifying
    @Query("""
            UPDATE CompetencyProgress cp
            SET cp.refreshToken = :token
            WHERE EXISTS (
                SELECT 1 FROM Result r
                    JOIN r.submission s
                    JOIN StudentParticipation p ON p.id = s.participation.id
                    JOIN CompetencyExerciseLink link ON link.exercise.id = p.exercise.id
                    LEFT JOIN p.team team
                    LEFT JOIN team.students teammate
                WHERE r.id = :resultId AND link.competency = cp.competency
                    AND (p.student = cp.user OR teammate = cp.user)
            )
            """)
    void markForRefresh(@Param("resultId") long resultId, @Param("token") String token);

    record PendingRefresh(long competencyId, long userId, String token) {
    }

    @Query("""
            SELECT cp.competency.id, cp.user.id, cp.refreshToken
            FROM CompetencyProgress cp
            WHERE cp.refreshToken IS NOT NULL
            ORDER BY cp.refreshToken, cp.id.competencyId, cp.id.userId
            """)
    List<PendingRefresh> findPendingRefreshes(Pageable page);

    // Never clear a newer deletion, even if it affected the same learner in the same millisecond.
    @Transactional
    default void acknowledgeRefreshes(List<PendingRefresh> rows) {
        for (var row : rows) {
            clearRefresh(row.competencyId(), row.userId(), row.token());
        }
    }

    @Modifying
    @Query("""
            UPDATE CompetencyProgress cp
            SET cp.refreshToken = NULL
            WHERE cp.competency.id = :competencyId AND cp.user.id = :userId AND cp.refreshToken = :token
            """)
    void clearRefresh(@Param("competencyId") long competencyId, @Param("userId") long userId, @Param("token") String token);

    @EntityGraph(attributePaths = { "id" })
    Set<CompetencyProgress> findForDisplayByCompetencyIdInAndUserId(Set<Long> competencyIds, long userId);
}
