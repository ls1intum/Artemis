package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.dto.GradeStepDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradedPresentationConfigDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingScaleRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingScaleSettingsDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA for the GradingScale entity
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface GradingScaleRepository extends ArtemisJpaRepository<GradingScale, Long> {

    /**
     * Find a grading scale for course by id
     *
     * @param courseId the courses id
     * @return an Optional with the grading scale if such scale exists and an empty Optional otherwise
     */
    @Query("""
            SELECT gradingScale
            FROM GradingScale gradingScale
            WHERE gradingScale.course.id = :courseId
            """)
    Optional<GradingScale> findByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT g.presentationsWeight
            FROM GradingScale g
            WHERE g.course.id = :courseId AND g.presentationsNumber IS NOT NULL AND g.presentationsWeight IS NOT NULL
            """)
    Optional<Double> findPresentationWeightForCourseStatistics(@Param("courseId") long courseId);

    /**
     * Projects only the graded-presentation settings needed by the course score calculator.
     *
     * @param courseId the course whose grading scale is queried
     * @return the presentation configuration, or empty if the course has no grading scale
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.assessment.dto.GradedPresentationConfigDTO(
                COALESCE(gradingScale.presentationsNumber, 0),
                COALESCE(gradingScale.presentationsWeight, 0.0))
            FROM GradingScale gradingScale
            WHERE gradingScale.course.id = :courseId
            ORDER BY gradingScale.id ASC
            """)
    List<GradedPresentationConfigDTO> findPresentationConfigsByCourseId(@Param("courseId") long courseId);

    /**
     * The graded-presentation settings of the course's grading scale.
     * <p>
     * A course is meant to have at most one grading scale, but a concurrent creation can briefly leave two behind — see
     * {@link #findByCourseIdOrElseThrow}, which repairs that. A read on the course overview must not fail on it and must
     * not repair data either, so it takes the oldest scale, which is the one that repair keeps.
     *
     * @param courseId the course whose grading scale is queried
     * @return the presentation configuration, or empty if the course has no grading scale
     */
    default Optional<GradedPresentationConfigDTO> findPresentationConfigByCourseId(long courseId) {
        return findPresentationConfigsByCourseId(courseId).stream().findFirst();
    }

    /**
     * Find a grading scale for exam by id
     *
     * @param examId the courses id
     * @return an Optional with the grading scale if such scale exists and an empty Optional otherwise
     */
    @Query("""
            SELECT gradingScale
            FROM GradingScale gradingScale
            WHERE gradingScale.exam.id = :examId
            """)
    Optional<GradingScale> findByExamId(@Param("examId") long examId);

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.assessment.dto.GradingScaleSettingsDTO(gradingScale.id, gradingScale.gradeType, gradingScale.plagiarismGrade,
                gradingScale.noParticipationGrade, gradingScale.presentationsNumber, gradingScale.presentationsWeight)
            FROM GradingScale gradingScale
            WHERE gradingScale.course.id = :courseId
            ORDER BY gradingScale.id ASC
            """)
    List<GradingScaleSettingsDTO> findAllSettingsByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.assessment.dto.GradingScaleSettingsDTO(gradingScale.id, gradingScale.gradeType, gradingScale.plagiarismGrade,
                gradingScale.noParticipationGrade, gradingScale.presentationsNumber, gradingScale.presentationsWeight)
            FROM GradingScale gradingScale
            WHERE gradingScale.exam.id = :examId
            ORDER BY gradingScale.id ASC
            """)
    List<GradingScaleSettingsDTO> findAllSettingsByExamId(@Param("examId") long examId);

    /**
     * The settings of the grading scale of a course, for reads. A course is meant to have at most one grading scale, but a concurrent creation can
     * leave several behind. A read must not repair that, so it takes the oldest scale, which {@link #findByCourseIdOrElseThrow} keeps.
     *
     * @param courseId the id of the course
     * @return the settings of the oldest grading scale, or empty if the course has none
     */
    default Optional<GradingScaleSettingsDTO> findSettingsByCourseId(long courseId) {
        return findAllSettingsByCourseId(courseId).stream().findFirst();
    }

    /**
     * The settings of the grading scale of an exam, for reads. As in {@link #findSettingsByCourseId}, this is the oldest scale, which
     * {@link #findByExamIdOrElseThrow} keeps.
     *
     * @param examId the id of the exam
     * @return the settings of the oldest grading scale, or empty if the exam has none
     */
    default Optional<GradingScaleSettingsDTO> findSettingsByExamId(long examId) {
        return findAllSettingsByExamId(examId).stream().findFirst();
    }

    /**
     * Find the grade steps of a grading scale
     *
     * @param gradingScaleId the id of the grading scale
     * @return the grade steps in no particular order
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.assessment.dto.GradeStepDTO(gradeStep.id, gradeStep.lowerBoundPercentage, gradeStep.lowerBoundInclusive,
                gradeStep.upperBoundPercentage, gradeStep.upperBoundInclusive, gradeStep.gradeName, gradeStep.isPassingGrade)
            FROM GradeStep gradeStep
            WHERE gradeStep.gradingScale.id = :gradingScaleId
            """)
    Set<GradeStepDTO> findGradeStepsByGradingScaleId(@Param("gradingScaleId") long gradingScaleId);

    /**
     * Find a grading scale for exam by id with applied bonus
     *
     * @param examId the exam id
     * @return an Optional with the grading scale if such scale exists and an empty Optional otherwise
     */
    @Query("""
            SELECT gradingScale
            FROM GradingScale gradingScale
                LEFT JOIN FETCH gradingScale.bonusFrom
            WHERE gradingScale.exam.id = :examId
            """)
    Optional<GradingScale> findByExamIdWithBonusFrom(@Param("examId") long examId);

    /**
     * Finds a grading scale for course by id or throws an exception if no such grading scale exists.
     * If there is more the one grading scale for the course, all but the first one saved will get deleted
     * and the first one saved will be returned. This is necessary to avoid potential concurrency issues
     * since only one grading scale can exist for a course at a time.
     * Because it deletes, only the endpoints that change the grading scale may call it.
     *
     * @param courseId the course to which the grading scale belongs
     * @return the found grading scale
     */
    @NonNull
    default GradingScale findByCourseIdOrElseThrow(long courseId) {
        try {
            return getValueElseThrow(findByCourseId(courseId));
        }
        catch (IncorrectResultSizeDataAccessException exception) {
            return deleteExcessiveGradingScales(courseId, false);
        }
    }

    /**
     * Find all grading scales for a course, oldest first
     *
     * @param courseId the id of the course
     * @return a list of grading scales for the course
     */
    List<GradingScale> findAllByCourseIdOrderByIdAsc(long courseId);

    /**
     * Finds a grading scale for exam by id or throws an exception if no such grading scale exists.
     * If there is more the one grading scale for the exam, all but the first one saved will get deleted
     * and the first one saved will be returned. This is necessary to avoid potential concurrency issues
     * since only one grading scale can exist for an exam at a time.
     * Because it deletes, only the endpoints that change the grading scale may call it.
     *
     * @param examId the exam to which the grading scale belongs
     * @return the found grading scale
     */
    @NonNull
    default GradingScale findByExamIdOrElseThrow(long examId) {
        try {
            return getValueElseThrow(findByExamId(examId));
        }
        catch (IncorrectResultSizeDataAccessException exception) {
            return deleteExcessiveGradingScales(examId, true);
        }
    }

    /**
     * Find all grading scales for an exam, oldest first
     *
     * @param examId the id of the exam
     * @return a list of grading scales for the exam
     */
    List<GradingScale> findAllByExamIdOrderByIdAsc(long examId);

    /**
     * Query which fetches all the grading scales with BONUS grade type for which the user is instructor in the course and matching the search criteria.
     *
     * @param partialTitle course or exam title search term
     * @param userId       id of the user
     * @param pageable     Pageable
     * @return Page with search results
     */
    @Query("""
            SELECT gs.id, gs.gradeType, gs.bonusStrategy, gs.plagiarismGrade, gs.noParticipationGrade, gs.presentationsNumber, gs.presentationsWeight,
                gs.course.id, gs.course.title, gs.course.maxPoints, gs.exam.title, gs.exam.examMaxPoints
            FROM GradingScale gs
                LEFT JOIN gs.course
                LEFT JOIN gs.exam
                LEFT JOIN gs.exam.course
            WHERE gs.gradeType = de.tum.cit.aet.artemis.assessment.domain.GradeType.BONUS
                AND (
                    (gs.course IS NOT NULL
                        AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user.id = :userId AND ucr.course.id = gs.course.id AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                        AND LOWER(gs.course.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
                    OR (gs.exam IS NOT NULL
                        AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user.id = :userId AND ucr.course.id = gs.exam.course.id AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                        AND LOWER(gs.exam.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
                )
            """)
    // Note: Removing "LEFT JOIN gs.exam.course" part from the query above would cause the query to exclude GradingScales for Courses and just return the
    // GradingScales for Exams. (It will do so by generating a CROSS JOIN and a WHERE clause which checks for exam.course_id = course.id)
    Page<GradingScaleRowDTO> findWithBonusGradeTypeByTitleInCourseOrExamAndUserHasAccessToCourse(@Param("partialTitle") String partialTitle, @Param("userId") long userId,
            Pageable pageable);

    /**
     * Same as the linked method except instructor role check is skipped for ADMINs to allow them access to all eligible
     * grading scales.
     *
     * @param partialTitle course or exam title search term
     * @param pageable     Pageable
     * @return Page with search results
     * @see #findWithBonusGradeTypeByTitleInCourseOrExamAndUserHasAccessToCourse(String, Set, Pageable)
     */
    @Query("""
            SELECT gs.id, gs.gradeType, gs.bonusStrategy, gs.plagiarismGrade, gs.noParticipationGrade, gs.presentationsNumber, gs.presentationsWeight,
                gs.course.id, gs.course.title, gs.course.maxPoints, gs.exam.title, gs.exam.examMaxPoints
            FROM GradingScale gs
                LEFT JOIN gs.course
                LEFT JOIN gs.exam
            WHERE gs.gradeType = de.tum.cit.aet.artemis.assessment.domain.GradeType.BONUS
                AND (LOWER(gs.course.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%') OR LOWER(gs.exam.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
            """)
    Page<GradingScaleRowDTO> findWithBonusGradeTypeByTitleInCourseOrExamForAdmin(@Param("partialTitle") String partialTitle, Pageable pageable);

    /** One grade step together with the id of its grading scale. */
    record StepOfScale(long gradingScaleId, GradeStepDTO gradeStep) {
    }

    /**
     * Reads the grade steps of several grading scales.
     *
     * @param gradingScaleIds the ids of the grading scales
     * @return the grade steps
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository$StepOfScale(step.gradingScale.id,
                new de.tum.cit.aet.artemis.assessment.dto.GradeStepDTO(step.id, step.lowerBoundPercentage, step.lowerBoundInclusive, step.upperBoundPercentage,
                    step.upperBoundInclusive, step.gradeName, step.isPassingGrade))
            FROM GradeStep step
            WHERE step.gradingScale.id IN :gradingScaleIds
            """)
    List<StepOfScale> findGradeStepsByGradingScaleIds(@Param("gradingScaleIds") Collection<Long> gradingScaleIds);

    @EntityGraph(type = LOAD, attributePaths = "bonusFrom")
    Optional<GradingScale> findWithEagerBonusFromByBonusFromId(long bonusId);

    @EntityGraph(type = LOAD, attributePaths = "bonusFrom")
    Optional<GradingScale> findWithEagerBonusFromByExamId(long examId);

    /**
     * Deletes the grading scale of a course together with its grade steps and the bonuses that apply to it.
     *
     * @param courseId the id of the course
     */
    @Transactional // ok because of delete
    default void deleteByCourseId(long courseId) {
        deleteWithGradeStepsAndBonuses(findAllSettingsByCourseId(courseId));
    }

    /**
     * Deletes the grading scale of an exam together with its grade steps and the bonuses that apply to it.
     *
     * @param examId the id of the exam
     */
    @Transactional // ok because of delete
    default void deleteByExamId(long examId) {
        deleteWithGradeStepsAndBonuses(findAllSettingsByExamId(examId));
    }

    private void deleteWithGradeStepsAndBonuses(List<GradingScaleSettingsDTO> gradingScales) {
        if (gradingScales.isEmpty()) {
            return;
        }
        List<Long> gradingScaleIds = gradingScales.stream().map(GradingScaleSettingsDTO::id).toList();
        // The database refuses to delete a grading scale that still has grade steps or bonuses.
        // Bonuses that use the scale as their source are not deleted here and still block the delete.
        deleteBonusesByGradingScaleIds(gradingScaleIds);
        deleteGradeStepsByGradingScaleIds(gradingScaleIds);
        deleteAllByIdInBatch(gradingScaleIds);
    }

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM Bonus bonus
            WHERE bonus.bonusToGradingScale.id IN :gradingScaleIds
            """)
    void deleteBonusesByGradingScaleIds(@Param("gradingScaleIds") Collection<Long> gradingScaleIds);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM GradeStep gradeStep
            WHERE gradeStep.gradingScale.id IN :gradingScaleIds
            """)
    void deleteGradeStepsByGradingScaleIds(@Param("gradingScaleIds") Collection<Long> gradingScaleIds);

    /**
     * Maps a grade percentage to a valid grade step within the grading scale or throws an exception if no match was found
     *
     * @param percentage   the grade percentage to be mapped
     * @param gradingScale the grading scale containing the grade steps
     * @return grade step corresponding to the given percentage
     */

    default GradeStep matchPercentageToGradeStep(double percentage, GradingScale gradingScale) {
        Set<GradeStep> gradeSteps = gradingScale.getGradeSteps();
        return this.matchPercentageToGradeStep(percentage, gradeSteps);
    }

    /**
     * @param percentage the grade percentage to be mapped
     * @param gradeSteps the grade steps of a grading scale
     * @return grade step corresponding to the given percentage
     * @see #matchPercentageToGradeStep(double, GradingScale)
     */
    private GradeStep matchPercentageToGradeStep(double percentage, Set<GradeStep> gradeSteps) {
        if (percentage < 0) {
            throw new BadRequestAlertException("Grade percentages must be greater than 0", "gradeStep", "invalidGradePercentage");
        }
        Optional<GradeStep> matchingGradeStep = gradeSteps.stream().filter(gradeStep -> gradeStep.matchingGradePercentage(percentage)).findFirst();
        if (matchingGradeStep.isPresent()) {
            return matchingGradeStep.get();
        }
        if (percentage > 100) {
            // return the highest grade step for percentages > 100 (bonus points)
            return getArbitraryValueElseThrow(gradeSteps.stream().max(Comparator.comparing(GradeStep::getUpperBoundPercentage)));
        }
        throw new EntityNotFoundException("No grade step in selected grading scale matches given percentage");
    }

    /**
     * Deletes all excessive grading scales but the first saved for a course/exam
     *
     * @param entityId the id of the course/exam
     * @param isExam   determines if the method is handling a grading scale for course or exam
     * @return the only remaining grading scale for the course/exam
     */
    default GradingScale deleteExcessiveGradingScales(long entityId, boolean isExam) {
        List<GradingScale> gradingScales;
        if (isExam) {
            gradingScales = findAllByExamIdOrderByIdAsc(entityId);
        }
        else {
            gradingScales = findAllByCourseIdOrderByIdAsc(entityId);
        }
        for (int i = 1; i < gradingScales.size(); i++) {
            deleteById(gradingScales.get(i).getId());
        }
        return gradingScales.getFirst();
    }
}
