package de.tum.cit.aet.artemis.atlas.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyLectureUnitMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyInfoDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeExerciseScoreDTO;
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
     * Fetches all information related to the calculation of the mastery for exercises in a competency.
     * The complex grouping by is necessary for postgres
     *
     * @param competencyId the id of the competency for which to fetch the exercise information
     * @param user         the user for which to fetch the exercise information
     * @return the exercise information for the calculation of the mastery in the competency
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO(
                e.id,
                e.maxPoints,
                e.difficulty,
                CASE WHEN TYPE(e) = ProgrammingExercise THEN TRUE ELSE FALSE END,
                el.weight,
                COALESCE(sS.lastScore, tS.lastScore),
                COALESCE(sS.lastPoints, tS.lastPoints),
                COALESCE(sS.lastModifiedDate, tS.lastModifiedDate),
                COUNT(s)
            )
            FROM CourseCompetency c
                LEFT JOIN c.exerciseLinks el
                LEFT JOIN el.exercise e
                LEFT JOIN e.studentParticipations sp ON sp.student = :user OR :user MEMBER OF sp.team.students
                LEFT JOIN sp.submissions s
                LEFT JOIN StudentScore sS ON sS.exercise = e AND sS.user = :user
                LEFT JOIN TeamScore tS ON tS.exercise = e AND :user MEMBER OF tS.team.students
            WHERE c.id = :competencyId
                AND e IS NOT NULL
            GROUP BY e.id, e.maxPoints, e.difficulty, TYPE(e), el.weight, sS.lastScore, tS.lastScore, sS.lastPoints, tS.lastPoints, sS.lastModifiedDate, tS.lastModifiedDate
            """)
    Set<CompetencyExerciseMasteryCalculationDTO> findAllExerciseInfoByCompetencyIdAndUser(@Param("competencyId") long competencyId, @Param("user") User user);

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
     * Fetches the latest score of a user in every exercise linked to a competency of a course, for practice question selection.
     * Only scores with a score, points and a modification date are returned, as in the confidence calculation of the competency progress.
     * The date of a score is the completion date of its latest result, because the modification date also changes when a score is only
     * recalculated.
     *
     * @param courseId the ID of the course
     * @param user     the user whose scores to fetch, alone or as a team member
     * @return one entry per competency and linked exercise the user has a score in
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.practice.PracticeExerciseScoreDTO(
                c.id,
                e.id,
                el.weight,
                COALESCE(sS.lastScore, tS.lastScore),
                COALESCE(sR.completionDate, tR.completionDate),
                COALESCE(sS.lastModifiedDate, tS.lastModifiedDate)
            )
            FROM CourseCompetency c
                JOIN c.exerciseLinks el
                JOIN el.exercise e
                LEFT JOIN StudentScore sS ON sS.exercise = e AND sS.user = :user
                LEFT JOIN sS.lastResult sR
                LEFT JOIN TeamScore tS ON tS.exercise = e AND :user MEMBER OF tS.team.students
                LEFT JOIN tS.lastResult tR
            WHERE c.course.id = :courseId
                AND COALESCE(sS.lastScore, tS.lastScore) IS NOT NULL
                AND COALESCE(sS.lastPoints, tS.lastPoints) IS NOT NULL
                AND COALESCE(sS.lastModifiedDate, tS.lastModifiedDate) IS NOT NULL
            """)
    List<PracticeExerciseScoreDTO> findAllPracticeExerciseScoresByCourseIdAndUser(@Param("courseId") long courseId, @Param("user") User user);

    /**
     * Fetches all information related to the calculation of the mastery for lecture units in a competency.
     * The complex grouping by is necessary for postgres
     *
     * @param competencyId the id of the competency for which to fetch the lecture unit information
     * @param user         the user for which to fetch the lecture unit information
     * @return the lecture unit information for the calculation of the mastery in the competency
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyLectureUnitMasteryCalculationDTO(
                lu.id,
                CASE WHEN u IS NOT NULL THEN TRUE ELSE FALSE END,
                lul.weight
            )
            FROM CourseCompetency c
                LEFT JOIN c.lectureUnitLinks lul
                LEFT JOIN lul.lectureUnit lu
                LEFT JOIN lu.completedUsers cu
                LEFT JOIN cu.user u ON u = :user
            WHERE c.id = :competencyId
                AND lu IS NOT NULL
            GROUP BY lu.id, u, lul.weight, u
            """)
    Set<CompetencyLectureUnitMasteryCalculationDTO> findAllLectureUnitInfoByCompetencyIdAndUser(@Param("competencyId") long competencyId, @Param("user") User user);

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
                LEFT JOIN c.lectureUnitLinks lul
                LEFT JOIN lul.lectureUnit lu
            WHERE :lectureUnit = lu
            """)
    Set<Long> findAllIdsByLectureUnit(@Param("lectureUnit") LectureUnit lectureUnit);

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

    record ExerciseAverage(long competencyId, double score) {
    }

    /**
     * One row per scored exercise and competency, independent of how many students attempted it.
     *
     * @param courseId the course to summarize
     * @return the exercise averages grouped by competency and exercise
     */
    @Query("""
            SELECT c.id, AVG(s.lastScore)
            FROM CourseCompetency c
                JOIN c.exerciseLinks link
                JOIN ParticipantScore s ON s.exercise.id = link.exercise.id
            WHERE c.course.id = :courseId AND s.lastScore IS NOT NULL
            GROUP BY c.id, link.exercise.id
            """)
    List<ExerciseAverage> findExerciseAverages(@Param("courseId") long courseId);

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
            case LectureUnit lectureUnit -> findAllIdsByLectureUnit(lectureUnit);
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
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.exerciseLinks el
            WHERE el.exercise.id = :exerciseId
            """)
    List<CourseCompetency> findAllByExerciseIdWithExerciseLinks(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN c.exerciseLinks el
            WHERE el.exercise.id = :exerciseId
            """)
    List<CourseCompetency> findAllByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT c
            FROM CourseCompetency c
                LEFT JOIN FETCH c.lectureUnitLinks lul
            WHERE lul.lectureUnit.id = :lectureUnitId
            """)
    List<CourseCompetency> findAllByLectureUnitIdWithLectureUnitLinks(@Param("lectureUnitId") long lectureUnitId);
}
