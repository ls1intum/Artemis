package de.tum.cit.aet.artemis.atlas.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.LearningPath;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyProgressForLearningPathDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathInformationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathOwnerDTO;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathRepositoryService;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the {@link LearningPath} entity.
 * Important: For fetching a learning path with its competencies, use the {@link LearningPathRepositoryService} instead of this repository.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface LearningPathRepository extends ArtemisJpaRepository<LearningPath, Long> {

    @Query("""
            SELECT lp.user.id
            FROM LearningPath lp
            WHERE lp.course.id = :courseId
            """)
    Set<Long> findPathUserIds(long courseId);

    /**
     * Count both competencies and prerequisites. An unattempted competency still contributes to the denominator.
     *
     * @param courseId course containing the affected competencies
     * @param userIds  learners whose paths need updating
     */
    @Transactional
    @Modifying
    @Query("""
            UPDATE LearningPath lp
            SET lp.progress = CAST(COALESCE(ROUND(100.0 * (
                SELECT COUNT(cp)
                FROM CompetencyProgress cp
                    JOIN cp.competency c
                WHERE cp.user = lp.user AND c.course.id = :courseId
                    AND cp.progress * cp.confidence >= c.masteryThreshold
            ) / NULLIF((SELECT COUNT(c) FROM CourseCompetency c WHERE c.course.id = :courseId), 0)), 0) AS integer)
            WHERE lp.course.id = :courseId AND lp.user.id IN :userIds
            """)
    void refreshProgress(@Param("courseId") long courseId, @Param("userIds") Set<Long> userIds);

    /**
     * Read the last published progress, including unattempted competencies and prerequisites.
     *
     * @param courseId course containing the learning path
     * @param userId   owner of the learning path
     * @return progress and confidence for each competency in the course
     */
    @Query("""
            SELECT c.id, CAST(c.masteryThreshold AS double),
                COALESCE(cp.progress, CASE WHEN c.exerciseLinks IS EMPTY AND c.lectureUnitLinks IS EMPTY THEN 100.0 ELSE 0.0 END),
                COALESCE(cp.confidence, 1.0)
            FROM CourseCompetency c
                LEFT JOIN CompetencyProgress cp ON cp.competency = c AND cp.user.id = :userId
            WHERE c.course.id = :courseId
            """)
    Set<CompetencyProgressForLearningPathDTO> findPublishedProgress(@Param("courseId") long courseId, @Param("userId") long userId);

    Optional<LearningPath> findByCourseIdAndUserId(long courseId, long userId);

    default LearningPath findByCourseIdAndUserIdElseThrow(long courseId, long userId) {
        return getValueElseThrow(findByCourseIdAndUserId(courseId, userId));
    }

    @EntityGraph(type = LOAD, attributePaths = { "user" })
    Optional<LearningPath> findWithEagerUserById(long learningPathId);

    default LearningPath findWithEagerUserByIdElseThrow(long learningPathId) {
        return getValueElseThrow(findWithEagerUserById(learningPathId), learningPathId);
    }

    @Query("""
            SELECT lp.id, lp.progress, lp.course.id, u.id, u.login
            FROM LearningPath lp
                JOIN lp.user u
            WHERE lp.id = :learningPathId
            """)
    Optional<LearningPathOwnerDTO> findOwnerById(@Param("learningPathId") long learningPathId);

    default LearningPathOwnerDTO findOwnerByIdElseThrow(long learningPathId) {
        return getArbitraryValueElseThrow(findOwnerById(learningPathId), Long.toString(learningPathId));
    }

    /**
     * A progress refresh must not overwrite a concurrent decision to start the path.
     *
     * @param pathId   learning path to refresh
     * @param progress percentage of mastered competencies
     */
    @Transactional
    @Modifying
    @Query("""
            UPDATE LearningPath lp
            SET lp.progress = :progress
            WHERE lp.id = :pathId
            """)
    void updateProgress(@Param("pathId") long pathId, @Param("progress") int progress);

    /**
     * Start the path once without writing an earlier progress snapshot back to the database.
     *
     * @param pathId path to start
     * @param userId owner starting the path
     * @return one if the owner started the path, zero if no row matched
     */
    @Transactional
    @Modifying
    @Query("""
            UPDATE LearningPath lp
            SET lp.startedByStudent = TRUE
            WHERE lp.id = :pathId AND lp.user.id = :userId AND lp.startedByStudent = FALSE
            """)
    int startForUser(@Param("pathId") long pathId, @Param("userId") long userId);

    @Query("""
            SELECT lp.id, lp.user.login, lp.user.firstName, lp.user.lastName, lp.progress
            FROM LearningPath lp
                JOIN lp.user
            WHERE (lp.course.id = :courseId)
                AND (
                    LOWER(lp.user.login) LIKE CONCAT('%', LOWER(CAST(:searchTerm AS string)), '%')
                    OR LOWER(CONCAT(lp.user.firstName, ' ', lp.user.lastName)) LIKE CONCAT('%', LOWER(CAST(:searchTerm AS string)), '%')
                )
            """)
    Page<LearningPathInformationDTO> findInformationByLoginOrNameInCourse(@Param("searchTerm") String searchTerm, @Param("courseId") long courseId, Pageable pageable);

    @Query("""
            SELECT COUNT (learningPath)
            FROM LearningPath learningPath
            WHERE learningPath.course.id = :courseId
                AND learningPath.user.deleted = FALSE
                AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = learningPath.user AND ucr.course.id = learningPath.course.id AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT)
            """)
    long countLearningPathsOfEnrolledStudentsInCourse(@Param("courseId") long courseId);

    /** Sum and count keep the previous rounding rule and also cover an empty course. */
    record ProgressTotals(long totalProgress, long totalStudents) {
    }

    @Query("""
            SELECT COALESCE(SUM(lp.progress), 0L), COUNT(lp)
            FROM LearningPath lp
            WHERE lp.course.id = :courseId
                AND lp.user.deleted = FALSE
                AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = lp.user AND ucr.course.id = lp.course.id AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT)
            """)
    ProgressTotals findProgressTotalsForEnrolledStudents(@Param("courseId") long courseId);
}
