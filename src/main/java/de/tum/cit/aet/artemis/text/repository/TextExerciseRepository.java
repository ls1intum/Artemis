package de.tum.cit.aet.artemis.text.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.exception.NoUniqueQueryException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.dto.CourseExerciseListRowDTO;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.dto.TextExerciseGradingRowDTO;

/**
 * Spring Data JPA repository for the TextExercise entity.
 */
@Conditional(TextEnabled.class)
@Lazy
@Repository
public interface TextExerciseRepository extends ArtemisJpaRepository<TextExercise, Long>, JpaSpecificationExecutor<TextExercise> {

    @Query("""
            SELECT e.id, e.title, e.shortName, e.releaseDate, e.dueDate, e.assessmentDueDate, e.maxPoints, e.bonusPoints,
                e.includedInOverallScore, e.presentationScoreEnabled, e.mode, c.id, c.title, c.shortName, c.color, NULL, category
            FROM TextExercise e
                JOIN e.course c
                LEFT JOIN e.categories category
            WHERE c.id = :courseId
            """)
    List<CourseExerciseListRowDTO> findCourseListRows(@Param("courseId") long courseId);

    @Query("""
            SELECT e.id, c.id, c.title, i.id, i.credits, i.gradingScale, i.instructionDescription, i.feedback, i.usageCount
            FROM TextExercise e
                JOIN e.gradingCriteria c
                LEFT JOIN c.structuredGradingInstructions i
            WHERE e.course.id = :courseId
            ORDER BY e.id, c.sortOrder, c.id, i.sortOrder, i.id
            """)
    List<TextExerciseGradingRowDTO> findCourseGradingRows(@Param("courseId") long courseId);

    @Query("""
            SELECT DISTINCT e
            FROM TextExercise e
                LEFT JOIN FETCH e.categories
            WHERE e.course.id = :courseId
            """)
    List<TextExercise> findByCourseIdWithCategories(@Param("courseId") long courseId);

    @EntityGraph(type = LOAD, attributePaths = { "competencyLinks.competency", "categories" })
    Optional<TextExercise> findWithEagerCompetenciesAndCategoriesById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "competencyLinks.competency", "categories", "gradingCriteria", "exampleParticipations.submissions" })
    Optional<TextExercise> findWithCompetenciesCategoriesAndGradingCriteriaById(long exerciseId);

    @NonNull
    default TextExercise findWithCompetenciesCategoriesAndGradingCriteriaByIdElseThrow(long exerciseId) {
        return getValueElseThrow(findWithCompetenciesCategoriesAndGradingCriteriaById(exerciseId), exerciseId);
    }

    @EntityGraph(type = LOAD, attributePaths = { "categories", "competencyLinks.competency", "exerciseVariantGroup" })
    Optional<TextExercise> findWithEagerCategoriesAndCompetenciesById(long exerciseId);

    @Query("""
            SELECT t
            FROM TextExercise t
                LEFT JOIN FETCH t.exampleParticipations e
                LEFT JOIN FETCH e.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
                LEFT JOIN FETCH s.blocks
                LEFT JOIN FETCH r.assessor
            WHERE t.id = :exerciseId
            """)
    Optional<TextExercise> findWithExampleSubmissionsAndResultsById(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT textExercise
            FROM TextExercise textExercise
                LEFT JOIN FETCH textExercise.exampleParticipations exampleParticipations
                LEFT JOIN FETCH exampleParticipations.submissions submission
                LEFT JOIN FETCH submission.results result
                LEFT JOIN FETCH result.feedbacks
                LEFT JOIN FETCH submission.blocks
                LEFT JOIN FETCH result.assessor
                LEFT JOIN FETCH textExercise.gradingCriteria
                LEFT JOIN FETCH textExercise.competencyLinks competencyLink
                LEFT JOIN FETCH competencyLink.competency
            WHERE textExercise.id = :exerciseId
            """)
    Optional<TextExercise> findWithExampleSubmissionsAndResultsAndGradingCriteriaById(@Param("exerciseId") long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "studentParticipations", "studentParticipations.submissions", "studentParticipations.submissions.results" })
    Optional<TextExercise> findWithStudentParticipationsAndSubmissionsById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "gradingCriteria" })
    Optional<TextExercise> findWithGradingCriteriaById(long exerciseId);

    @Query("""
            SELECT t
            FROM TextExercise t
                LEFT JOIN FETCH t.competencyLinks cl
                LEFT JOIN FETCH cl.competency
            WHERE t.title = :title
                AND t.course.id = :courseId
            """)
    Set<TextExercise> findAllWithCompetenciesByTitleAndCourseId(@Param("title") String title, @Param("courseId") long courseId);

    /**
     * Finds a TextExercise with minimal data necessary for exercise versioning.
     * Only includes core configuration data, NOT submissions, results, or example submissions.
     * Basic TextExercise fields (exampleSolution) are already included in the entity.
     *
     * @param exerciseId the id of the exercise to fetch
     * @return {@link TextExercise}
     */
    @EntityGraph(type = LOAD, attributePaths = { "competencyLinks", "categories", "gradingCriteria" })
    Optional<TextExercise> findForVersioningById(long exerciseId);

    /**
     * Finds a text exercise by its title and course id and throws a NoUniqueQueryException if multiple exercises are found.
     *
     * @param title    the title of the exercise
     * @param courseId the id of the course
     * @return the exercise with the given title and course id
     * @throws NoUniqueQueryException if multiple exercises are found with the same title
     */
    default Optional<TextExercise> findUniqueWithCompetenciesByTitleAndCourseId(String title, long courseId) throws NoUniqueQueryException {
        Set<TextExercise> allExercises = findAllWithCompetenciesByTitleAndCourseId(title, courseId);
        if (allExercises.size() > 1) {
            throw new NoUniqueQueryException("Found multiple exercises with title " + title + " in course with id " + courseId);
        }
        return allExercises.stream().findFirst();
    }

    @NonNull
    default TextExercise findWithGradingCriteriaByIdElseThrow(long exerciseId) {
        return getValueElseThrow(findWithGradingCriteriaById(exerciseId), exerciseId);
    }

    @NonNull
    default TextExercise findWithEagerCompetenciesAndCategoriesByIdElseThrow(long exerciseId) {
        return getValueElseThrow(findWithEagerCompetenciesAndCategoriesById(exerciseId), exerciseId);
    }

    @NonNull
    default TextExercise findByIdWithExampleSubmissionsAndResultsElseThrow(long exerciseId) {
        return getValueElseThrow(findWithExampleSubmissionsAndResultsById(exerciseId), exerciseId);
    }

    @NonNull
    default TextExercise findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(long exerciseId) {
        return getValueElseThrow(findWithExampleSubmissionsAndResultsAndGradingCriteriaById(exerciseId), exerciseId);
    }

    @NonNull
    default TextExercise findByIdWithStudentParticipationsAndSubmissionsElseThrow(long exerciseId) {
        return getValueElseThrow(findWithStudentParticipationsAndSubmissionsById(exerciseId), exerciseId);
    }

    @EntityGraph(type = LOAD, attributePaths = { "categories" })
    List<TextExercise> findAllWithCategoriesByCourseId(Long courseId);
}
