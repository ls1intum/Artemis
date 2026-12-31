package de.tum.cit.aet.artemis.atlas.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyContributionDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyGraphNodeDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryLectureUnitDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasterySubmissionCountDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyInfoDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Spring Data JPA repository for the {@link CourseCompetency} entity.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface CourseCompetencyRepository extends ArtemisJpaRepository<CourseCompetency, Long> {

    @Query("""
            SELECT c.title
            FROM CourseCompetency c
            WHERE c.course.id = :courseId
            """)
    List<String> findAllTitlesByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT c.title
            FROM CourseCompetency c
            WHERE c.course.id = :courseId
                AND (:excludeCompetencyId IS NULL OR c.id <> :excludeCompetencyId)
            """)
    List<String> findAllTitlesByCourseIdExcludingCompetencyId(@Param("courseId") long courseId, @Param("excludeCompetencyId") Long excludeCompetencyId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
            WHERE c.course.id = :courseId
            """)
    Set<CourseCompetency> findAllForCourse(@Param("courseId") long courseId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.exerciseLinks el
                LEFT JOIN FETCH el.exercise
                LEFT JOIN FETCH c.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit lu
                LEFT JOIN FETCH lu.lecture l
            WHERE c.course.id = :courseId
            """)
    Set<CourseCompetency> findAllForCourseWithExercisesAndLectureUnitsAndLecturesAndAttachments(@Param("courseId") long courseId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.exerciseLinks el
                LEFT JOIN FETCH el.exercise
                LEFT JOIN FETCH c.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit lu
                LEFT JOIN FETCH lu.lecture l
                LEFT JOIN FETCH l.lectureUnits
            WHERE c.id = :id
            """)
    Optional<CourseCompetency> findByIdWithExercisesAndLectureUnitsAndLectures(@Param("id") long id);

    default CourseCompetency findByIdWithExercisesAndLectureUnitsAndLecturesElseThrow(long id) {
        return getValueElseThrow(findByIdWithExercisesAndLectureUnitsAndLectures(id), id);
    }

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.exerciseLinks e
                LEFT JOIN FETCH e.exercise
                LEFT JOIN FETCH c.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit lu
                LEFT JOIN FETCH lu.lecture l
            WHERE c.id IN :ids
            """)
    Set<CourseCompetency> findAllByIdWithExercisesAndLectureUnitsAndLecturesAndAttachments(@Param("ids") Set<Long> ids);

    /**
     * Load the shared fields of {@link CompetencyExerciseMasteryCalculationDTO} once for the batch.
     * Even exercises without attempts contribute to the maximum achievable points.
     *
     * @param competencyIds competencies being refreshed
     * @return linked exercises with the course precision and link weights
     */
    @Query("""
            SELECT c.id, e.id, e.maxPoints, e.difficulty, CASE WHEN TYPE(e) = ProgrammingExercise THEN TRUE ELSE FALSE END, link.weight, c.course.accuracyOfScores
            FROM CourseCompetency c
                JOIN c.exerciseLinks link
                JOIN link.exercise e
            WHERE c.id IN :competencyIds
            """)
    List<MasteryExerciseDTO> findMasteryExercises(@Param("competencyIds") Set<Long> competencyIds);

    /**
     * Fetches what practice question selection needs to know about each competency of a course, in one query.
     *
     * @param courseId the ID of the course
     * @return one entry per competency of the course, with the release information of its linked lecture units
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyInfoDTO(
                c.id,
                c.masteryThreshold,
                c.softDueDate,
                MIN(COALESCE(lu.releaseDate, a.releaseDate)),
                SUM(CASE WHEN lu.id IS NOT NULL AND COALESCE(lu.releaseDate, a.releaseDate) IS NULL THEN 1 ELSE 0 END)
            )
            FROM CourseCompetency c
                LEFT JOIN c.lectureUnitLinks lul
                LEFT JOIN lul.lectureUnit lu
                LEFT JOIN Attachment a ON a.attachmentVideoUnit.id = lu.id
            WHERE c.course.id = :courseId
            GROUP BY c.id, c.masteryThreshold, c.softDueDate
            """)
    List<PracticeCompetencyInfoDTO> findAllPracticeCompetencyInfoByCourseId(@Param("courseId") long courseId);

    /**
     * Rank released results, including unrated work. Recency follows the selected result itself.
     *
     * @param exerciseIds exercises linked to the competency
     * @param userIds     learners in this batch
     * @return latest eligible result per learner, exercise and team
     */
    @Query("""
            SELECT ranked.userId, ranked.exerciseId, ranked.score, ranked.modified, ranked.completed
            FROM (
                SELECT owned.userId AS userId, e.id AS exerciseId, r.score AS score, r.lastModifiedDate AS modified, r.completionDate AS completed,
                    CAST(ROW_NUMBER() OVER (PARTITION BY owned.userId, e.id, owned.teamId ORDER BY owned.participationId DESC, s.id DESC, r.id DESC) AS long) AS positionInHistory
                FROM (
                    SELECT p.student.id AS userId, p.id AS participationId, p.exercise.id AS exerciseId, p.team.id AS teamId
                    FROM StudentParticipation p
                    WHERE p.student.id IN :userIds AND p.exercise.id IN :exerciseIds AND p.exercise.mode <> TEAM
                    UNION ALL
                    SELECT student.id AS userId, p.id AS participationId, p.exercise.id AS exerciseId, p.team.id AS teamId
                    FROM StudentParticipation p
                        JOIN p.team.students student
                    WHERE student.id IN :userIds AND p.exercise.id IN :exerciseIds AND p.exercise.mode = TEAM
                ) owned
                    JOIN Exercise e ON e.id = owned.exerciseId
                    JOIN Submission s ON s.participation.id = owned.participationId
                    JOIN s.results r
                WHERE r.score IS NOT NULL AND r.completionDate IS NOT NULL
                    AND (r.assessmentType IN (AUTOMATIC, AUTOMATIC_ATHENA) OR e.assessmentDueDate IS NULL OR e.assessmentDueDate < CURRENT_TIMESTAMP)
                    AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
            ) ranked
            WHERE ranked.positionInHistory = 1
            """)
    List<MasteryResultDTO> findMasteryResults(@Param("exerciseIds") Set<Long> exerciseIds, @Param("userIds") Set<Long> userIds);

    /**
     * Quick-solve counts submissions, including attempts with no result and those with several correction rounds.
     *
     * @param exerciseIds exercises linked to the competency
     * @param userIds     learners in this batch
     * @return submission counts per learner and exercise for learners with attempts
     */
    @Query("""
            SELECT owned.userId, owned.exerciseId, COUNT(s)
            FROM (
                SELECT p.student.id AS userId, p.exercise.id AS exerciseId, p.id AS participationId
                FROM StudentParticipation p
                WHERE p.student.id IN :userIds AND p.exercise.id IN :exerciseIds AND p.exercise.mode <> TEAM
                UNION ALL
                SELECT student.id AS userId, p.exercise.id AS exerciseId, p.id AS participationId
                FROM StudentParticipation p
                    JOIN p.team.students student
                WHERE student.id IN :userIds AND p.exercise.id IN :exerciseIds AND p.exercise.mode = TEAM
            ) owned
                JOIN Submission s ON s.participation.id = owned.participationId
            GROUP BY owned.userId, owned.exerciseId
            """)
    List<MasterySubmissionCountDTO> findMasterySubmissionCounts(@Param("exerciseIds") Set<Long> exerciseIds, @Param("userIds") Set<Long> userIds);

    /**
     * Count each linked lecture unit once per learner, independently of other learners' completions.
     *
     * @param competencyIds competencies being refreshed
     * @param userIds       learners in this batch
     * @return the completion state and link weight for each learner and lecture unit
     */
    @Query("""
            SELECT link.competency.id, student.id, link.lectureUnit.id, link.weight, CASE WHEN own.user.id IS NOT NULL THEN TRUE ELSE FALSE END
            FROM User student
                JOIN CompetencyLectureUnitLink link ON link.competency.id IN :competencyIds
                LEFT JOIN LectureUnitCompletion own ON own.lectureUnit = link.lectureUnit AND own.user = student
            WHERE student.id IN :userIds
            """)
    List<MasteryLectureUnitDTO> findMasteryLectureUnits(@Param("competencyIds") Set<Long> competencyIds, @Param("userIds") Set<Long> userIds);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit
                LEFT JOIN FETCH c.exerciseLinks e
                LEFT JOIN FETCH e.exercise
            WHERE c.id = :competencyId
            """)
    Optional<CourseCompetency> findByIdWithExercisesAndLectureUnits(@Param("competencyId") long competencyId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.exerciseLinks el
                LEFT JOIN FETCH el.exercise e
                LEFT JOIN FETCH e.competencyLinks ecl
                LEFT JOIN FETCH ecl.competency
                LEFT JOIN FETCH c.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit lu
                LEFT JOIN FETCH lu.competencyLinks lucl
                LEFT JOIN FETCH lucl.competency
            WHERE c.id = :competencyId
            """)
    Optional<CourseCompetency> findByIdWithExercisesAndLectureUnitsBidirectional(@Param("competencyId") long competencyId);

    @Query("""
            SELECT c.id
            FROM CourseCompetency c
                LEFT JOIN c.exerciseLinks el
                LEFT JOIN el.exercise e
            WHERE :exercise = e
            """)
    Set<Long> findAllIdsByExercise(@Param("exercise") Exercise exercise);

    @Query("""
            SELECT c.id
            FROM CourseCompetency c
                JOIN c.lectureUnitLinks link
            WHERE link.lectureUnit.id = :lectureUnitId
            """)
    Set<Long> findAllIdsByLectureUnitId(long lectureUnitId);

    @Query("""
            SELECT EXISTS (
                SELECT 1 FROM CourseCompetency c JOIN c.lectureUnitLinks link
                WHERE c.id = :competencyId AND c.course.id = :courseId AND link.lectureUnit.id = :lectureUnitId
            )
            """)
    boolean isLinkedToLectureUnit(long competencyId, long courseId, long lectureUnitId);

    /**
     * Returns the title of the course competency with the given id.
     *
     * @param competencyId the id of the course competency
     * @return the name/title of the course competency or null if the competency does not exist
     */
    @Query("""
            SELECT c.title
            FROM CourseCompetency c
            WHERE c.id = :competencyId
            """)
    String getCompetencyTitle(@Param("competencyId") long competencyId);

    @Query("""
            SELECT c.course.id
            FROM CourseCompetency c
            WHERE c.id = :competencyId
            """)
    Optional<Long> findCourseIdById(@Param("competencyId") long competencyId);

    /**
     * Query which fetches all course competencies for which the user has access to and match the search criteria.
     * The user has access to all competencies where they are an editor or instructor of the course or to all of they are an admin.
     *
     * @param partialTitle       course competency title search term
     * @param partialDescription course competency description search term
     * @param partialCourseTitle course title search term
     * @param semester           semester search term
     * @param userId             id of the user
     * @param isAdmin            if the user is an admin
     * @param pageable           Pageable
     * @return Page with search results
     */
    @Query("""
            SELECT c
            FROM CourseCompetency c
            WHERE (:isAdmin = TRUE OR EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user.id = :userId AND ucr.course.id = c.course.id AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR, de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR)))
                AND (:partialTitle IS NULL OR LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
                AND (:partialDescription IS NULL OR LOWER(c.description) LIKE CONCAT('%', LOWER(CAST(:partialDescription AS string)), '%'))
                AND (:partialCourseTitle IS NULL OR LOWER(c.course.title) LIKE CONCAT('%', LOWER(CAST(:partialCourseTitle AS string)), '%'))
                AND (:semester IS NULL OR c.course.semester = :semester)
            """)
    Page<CourseCompetency> findForImportAndUserHasAccessToCourse(@Param("partialTitle") String partialTitle, @Param("partialDescription") String partialDescription,
            @Param("partialCourseTitle") String partialCourseTitle, @Param("semester") String semester, @Param("userId") long userId, @Param("isAdmin") boolean isAdmin,
            Pageable pageable);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.exerciseLinks el
                LEFT JOIN FETCH el.exercise
            WHERE c.id = :competencyId
            """)
    Optional<CourseCompetency> findByIdWithExercises(@Param("competencyId") long competencyId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit
                LEFT JOIN FETCH c.exerciseLinks el
                LEFT JOIN FETCH el.exercise
            WHERE c.id = :competencyId
            """)
    Optional<CourseCompetency> findByIdWithLectureUnitsAndExercises(@Param("competencyId") long competencyId);

    record ProgressCounts(long competencyId, long students, long mastered) {
    }

    /**
     * Keep competencies without progress and apply each competency's own mastery threshold.
     *
     * @param courseId the course to summarize
     * @return the student and mastery counts per competency
     */
    @Query("""
            SELECT c.id, COUNT(cp.id.userId), SUM(CASE WHEN cp.progress * cp.confidence >= c.masteryThreshold THEN 1 ELSE 0 END)
            FROM CourseCompetency c
                LEFT JOIN c.userProgress cp
            WHERE c.course.id = :courseId
            GROUP BY c.id
            """)
    List<ProgressCounts> findProgressCounts(@Param("courseId") long courseId);

    record ExerciseLink(long competencyId, long exerciseId) {
    }

    @Query("""
            SELECT c.id, link.exercise.id
            FROM CourseCompetency c
                JOIN c.exerciseLinks link
            WHERE c.course.id = :courseId
            """)
    List<ExerciseLink> findExerciseLinksForCourse(@Param("courseId") long courseId);

    default CourseCompetency findByIdWithExercisesAndLectureUnitsElseThrow(long competencyId) {
        return getValueElseThrow(findByIdWithExercisesAndLectureUnits(competencyId), competencyId);
    }

    default CourseCompetency findByIdWithExercisesAndLectureUnitsBidirectionalElseThrow(long competencyId) {
        return getValueElseThrow(findByIdWithExercisesAndLectureUnitsBidirectional(competencyId), competencyId);
    }

    /**
     * Finds the set of ids of course competencies that are linked to a given learning object
     *
     * @param learningObject the learning object to find the course competencies for
     * @return the set of ids of course competencies linked to the learning object
     */
    default Set<Long> findAllIdsByLearningObject(LearningObject learningObject) {
        return switch (learningObject) {
            case LectureUnit lectureUnit -> findAllIdsByLectureUnitId(lectureUnit.getId());
            case Exercise exercise -> findAllIdsByExercise(exercise);
            default -> throw new IllegalArgumentException("Unknown LearningObject type: " + learningObject.getClass());
        };
    }

    default CourseCompetency findByIdWithExercisesElseThrow(long competencyId) {
        return getValueElseThrow(findByIdWithExercises(competencyId), competencyId);
    }

    default CourseCompetency findByIdWithLectureUnitsAndExercisesElseThrow(long competencyId) {
        return getValueElseThrow(findByIdWithLectureUnitsAndExercises(competencyId), competencyId);
    }

    List<CourseCompetency> findByCourseIdOrderById(long courseId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
            WHERE c.course.id = :courseId
                AND (SIZE(c.lectureUnitLinks) > 0 OR SIZE(c.exerciseLinks) > 0)
            ORDER BY c.id
            """)
    List<CourseCompetency> findByCourseIdAndLinkedToLearningObjectOrderById(@Param("courseId") long courseId);

    boolean existsByIdAndCourseId(long competencyId, long courseId);

    boolean existsByCourseId(long courseId);

    @Query("""
            SELECT c.id, c.title, c.softDueDate, c.masteryThreshold, cp.progress, cp.confidence
            FROM CourseCompetency c
                LEFT JOIN c.userProgress cp ON cp.user.id = :userId
            WHERE c.course.id = :courseId
            """)
    Set<CompetencyGraphNodeDTO> findStudentGraphNodes(@Param("courseId") long courseId, @Param("userId") long userId);

    // Keep the filters on the join so competencies without qualifying progress remain in the graph.
    @Query("""
            SELECT c.id, c.title, c.softDueDate, GREATEST(0.0, LEAST(1.0, COALESCE(AVG(cp.progress * cp.confidence / c.masteryThreshold), 0.0)))
            FROM CourseCompetency c
                LEFT JOIN c.userProgress cp ON cp.progress > 0 AND cp.user.id IN (
                    SELECT r.user.id
                    FROM UserCourseRole r
                    WHERE r.course.id = :courseId AND r.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                )
            WHERE c.course.id = :courseId
            GROUP BY c.id, c.title, c.softDueDate
            """)
    Set<CompetencyGraphNodeDTO> findInstructorGraphNodes(@Param("courseId") long courseId);

    @Query("""
            SELECT c.id, c.title, link.weight, cp.progress, cp.confidence
            FROM CompetencyExerciseLink link
                JOIN link.competency c
                LEFT JOIN c.userProgress cp ON cp.user.id = (SELECT u.id FROM User u WHERE u.login = :login)
            WHERE link.exercise.id = :exerciseId
            """)
    List<CompetencyContributionDTO> findExerciseContributions(@Param("exerciseId") long exerciseId, @Param("login") String login);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN c.exerciseLinks el
            WHERE el.exercise.id = :exerciseId
            """)
    List<CourseCompetency> findAllByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT c.id, c.title, link.weight, cp.progress, cp.confidence
            FROM CompetencyLectureUnitLink link
                JOIN link.competency c
                LEFT JOIN c.userProgress cp ON cp.user.id = (SELECT u.id FROM User u WHERE u.login = :login)
            WHERE link.lectureUnit.id = :lectureUnitId
            """)
    List<CompetencyContributionDTO> findLectureUnitContributions(@Param("lectureUnitId") long lectureUnitId, @Param("login") String login);

    @EntityGraph(attributePaths = { "exerciseLinks.exercise.id" })
    List<CourseCompetency> findLearningPathCompetenciesByCourseId(long courseId);

}
