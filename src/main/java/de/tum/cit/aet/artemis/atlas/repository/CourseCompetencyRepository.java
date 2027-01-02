package de.tum.cit.aet.artemis.atlas.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyContributionDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyGraphNodeDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyMasteryDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyTitleDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyOverviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathCompetencyRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryLectureUnitDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasterySubmissionCountDTO;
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
            SELECT c.id, c.course.id, c.masteryThreshold, c.course.accuracyOfScores, cp.progress, cp.confidence
            FROM CourseCompetency c
                LEFT JOIN CompetencyProgress cp ON cp.competency = c AND cp.user.id = :userId
            WHERE c.id = :competencyId
            """)
    Optional<CompetencyMasteryDTO> findMasteryOfUser(long competencyId, long userId);

    /**
     * Deletes a competency. Its links to exercises and lecture units and the progress of the students must be deleted first, because they reference it.
     *
     * @param competencyId the id of the competency
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CourseCompetency c
            WHERE c.id = :competencyId
            """)
    void deleteCompetency(@Param("competencyId") long competencyId);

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
            SELECT link.competency.id
            FROM CompetencyLectureUnitLink link
                JOIN UserCourseRole ucr ON ucr.course = link.competency.course AND ucr.user.id = :userId AND ucr.role = STUDENT
            WHERE link.lectureUnit.id = :unitId AND link.lectureUnit.lecture.course = link.competency.course
            """)
    Set<Long> findStudentVideoCompetencies(long unitId, long userId);

    @Query("""
            SELECT DISTINCT link.competency.id
            FROM CompetencyLectureUnitLink link
                JOIN AttachmentVideoUnit unit ON unit.id = link.lectureUnit.id
            WHERE link.competency.id IN :competencyIds AND unit.videoSource IS NOT NULL
            """)
    Set<Long> findCompetencyIdsWithRecording(Set<Long> competencyIds);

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
    @Query(value = """
            SELECT c.id, c.title, c.description, c.taxonomy, c.softDueDate, c.masteryThreshold, c.optional, c.generatedByAi,
                CASE WHEN TYPE(c) = Prerequisite THEN 'prerequisite' ELSE 'competency' END,
                linkedCompetency.id, linkedCourse.id, linkedCourse.title, linkedCourse.semester, c.linkedStandardizedCompetency.id,
                course.id, course.title, course.semester
            FROM CourseCompetency c
                JOIN c.course course
                LEFT JOIN c.linkedCourseCompetency linkedCompetency
                LEFT JOIN linkedCompetency.course linkedCourse
            WHERE (:isAdmin = TRUE OR EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user.id = :userId AND ucr.course.id = c.course.id AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR, de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR)))
                AND (:partialTitle IS NULL OR LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
                AND (:partialDescription IS NULL OR LOWER(c.description) LIKE CONCAT('%', LOWER(CAST(:partialDescription AS string)), '%'))
                AND (:partialCourseTitle IS NULL OR LOWER(c.course.title) LIKE CONCAT('%', LOWER(CAST(:partialCourseTitle AS string)), '%'))
                AND (:semester IS NULL OR c.course.semester = :semester)
            """, countQuery = """
            SELECT COUNT(c)
            FROM CourseCompetency c
            WHERE (:isAdmin = TRUE OR EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user.id = :userId AND ucr.course.id = c.course.id AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR, de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR)))
                AND (:partialTitle IS NULL OR LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
                AND (:partialDescription IS NULL OR LOWER(c.description) LIKE CONCAT('%', LOWER(CAST(:partialDescription AS string)), '%'))
                AND (:partialCourseTitle IS NULL OR LOWER(c.course.title) LIKE CONCAT('%', LOWER(CAST(:partialCourseTitle AS string)), '%'))
                AND (:semester IS NULL OR c.course.semester = :semester)
            """)
    Page<CourseCompetencyOverviewDTO> findForImportAndUserHasAccessToCourse(@Param("partialTitle") String partialTitle, @Param("partialDescription") String partialDescription,
            @Param("partialCourseTitle") String partialCourseTitle, @Param("semester") String semester, @Param("userId") long userId, @Param("isAdmin") boolean isAdmin,
            Pageable pageable);

    /**
     * @param competencyId the competency to read
     * @param types        the accepted kinds of course competencies
     * @param userId       the user whose progress is read
     * @return the competency with the progress of the user, if it exists and is of one of the given kinds
     */
    @Query("""
            SELECT c.id, c.title, c.description, c.taxonomy, c.softDueDate, c.masteryThreshold, c.optional, c.generatedByAi,
                CASE WHEN TYPE(c) = Prerequisite THEN 'prerequisite' ELSE 'competency' END,
                linkedCompetency.id, linkedCourse.id, linkedCourse.title, linkedCourse.semester, c.linkedStandardizedCompetency.id,
                course.id, course.title, course.semester, cp.user.id, cp.progress, cp.confidence, cp.confidenceReason
            FROM CourseCompetency c
                JOIN c.course course
                LEFT JOIN c.linkedCourseCompetency linkedCompetency
                LEFT JOIN linkedCompetency.course linkedCourse
                LEFT JOIN c.userProgress cp ON cp.user.id = :userId
            WHERE c.id = :competencyId
                AND TYPE(c) IN :types
            """)
    Optional<CourseCompetencyOverviewDTO> findOverviewWithProgress(long competencyId, Set<Class<? extends CourseCompetency>> types, long userId);

    /**
     * @param courseId   the course of the competencies
     * @param types      the kinds of course competencies to read
     * @param userId     the user whose progress is read
     * @param onlyLinked whether to leave out competencies without exercises and lecture units
     * @return the competencies with the progress of the user, ordered by id
     */
    @Query("""
            SELECT c.id, c.title, c.description, c.taxonomy, c.softDueDate, c.masteryThreshold, c.optional, c.generatedByAi,
                CASE WHEN TYPE(c) = Prerequisite THEN 'prerequisite' ELSE 'competency' END,
                linkedCompetency.id, linkedCourse.id, linkedCourse.title, linkedCourse.semester, c.linkedStandardizedCompetency.id,
                course.id, course.title, course.semester, cp.user.id, cp.progress, cp.confidence, cp.confidenceReason
            FROM CourseCompetency c
                JOIN c.course course
                LEFT JOIN c.linkedCourseCompetency linkedCompetency
                LEFT JOIN linkedCompetency.course linkedCourse
                LEFT JOIN c.userProgress cp ON cp.user.id = :userId
            WHERE c.course.id = :courseId
                AND TYPE(c) IN :types
                AND (:onlyLinked = FALSE OR c.lectureUnitLinks IS NOT EMPTY OR c.exerciseLinks IS NOT EMPTY)
            ORDER BY c.id
            """)
    List<CourseCompetencyOverviewDTO> findOverviewsWithProgress(long courseId, Set<Class<? extends CourseCompetency>> types, long userId, boolean onlyLinked);

    @Query("""
            SELECT c.id, c.title
            FROM CourseCompetency c
            WHERE c.course.id = :courseId
            ORDER BY c.id
            """)
    List<CompetencyTitleDTO> findTitlesByCourseId(long courseId);

    @Query("""
            SELECT c.masteryThreshold
            FROM CourseCompetency c
            WHERE c.id = :competencyId
            """)
    Optional<Integer> findMasteryThresholdById(long competencyId);

    @Query("""
            SELECT link.exercise.id
            FROM CompetencyExerciseLink link
            WHERE link.competency.id = :competencyId
            """)
    Set<Long> findExerciseIdsByCompetencyId(long competencyId);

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

    default CompetencyMasteryDTO findMasteryOfUserElseThrow(long competencyId, long userId) {
        return getArbitraryValueElseThrow(findMasteryOfUser(competencyId, userId), Long.toString(competencyId));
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

    /**
     * Finds the competencies and prerequisites that make up the learning path of a user, with the progress of the user.
     *
     * @param courseId the course of the learning path
     * @param userId   the owner of the learning path
     * @return the competencies without their learning objects
     */
    @Query("""
            SELECT c.id, c.title, c.softDueDate, CASE WHEN TYPE(c) = Prerequisite THEN TRUE ELSE FALSE END, course.id, c.masteryThreshold, course.accuracyOfScores,
                cp.progress, cp.confidence, cp.lastModifiedDate
            FROM CourseCompetency c
                JOIN c.course course
                LEFT JOIN CompetencyProgress cp ON cp.competency = c AND cp.user.id = :userId
            WHERE course.id = :courseId
            ORDER BY c.id
            """)
    List<LearningPathCompetencyRowDTO> findLearningPathCompetencies(@Param("courseId") long courseId, @Param("userId") long userId);
}
