package de.tum.cit.aet.artemis.programming.test_repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;

@Lazy
@Repository
@Primary
public interface ProgrammingExerciseTestRepository extends ProgrammingExerciseRepository {

    @Query("""
            SELECT p
            FROM ProgrammingExercise p
                LEFT JOIN FETCH p.studentParticipations
                LEFT JOIN FETCH p.categories
                LEFT JOIN FETCH p.templateParticipations
                LEFT JOIN FETCH p.solutionParticipations
                LEFT JOIN FETCH p.exampleParticipations
                LEFT JOIN FETCH p.tutorParticipations
                LEFT JOIN FETCH p.testCases
                LEFT JOIN FETCH p.staticCodeAnalysisCategories
                LEFT JOIN FETCH p.auxiliaryRepositories
                LEFT JOIN FETCH p.tasks t
                LEFT JOIN FETCH t.testCases
                LEFT JOIN FETCH p.gradingCriteria
            WHERE p.id = :exerciseId
            """)
    ProgrammingExercise findOneWithEagerEverything(@Param("exerciseId") long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "studentParticipations", "studentParticipations.team", "studentParticipations.team.students" })
    Optional<ProgrammingExercise> findWithEagerStudentParticipationsById(long exerciseId);

    @Query("""
            SELECT DISTINCT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.templateParticipations
                LEFT JOIN FETCH pe.solutionParticipations
            """)
    List<ProgrammingExercise> findAllWithEagerTemplateAndSolutionParticipations();

    // Note: we should use left join here to avoid issues in the where clause
    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam ex
            WHERE pe.course = :course
                OR ex.course = :course
            """)
    List<ProgrammingExercise> findAllProgrammingExercisesInCourseOrInExamsOfCourse(@Param("course") Course course);

    /**
     * Returns the programming exercises that have a buildAndTestStudentSubmissionsAfterDueDate higher than the provided date.
     * This can't be done as a standard query as the property contains the word 'And'.
     *
     * @param dateTime ZonedDatetime object.
     * @return List<ProgrammingExercise> (can be empty)
     */
    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
            WHERE pe.buildAndTestStudentSubmissionsAfterDueDate > :dateTime
            """)
    List<ProgrammingExercise> findAllByBuildAndTestStudentSubmissionsAfterDueDateAfterDate(@Param("dateTime") ZonedDateTime dateTime);

    /**
     * Returns the list of programming exercises with a buildAndTestStudentSubmissionsAfterDueDate in the future.
     *
     * @return List<ProgrammingExercise>
     */
    default List<ProgrammingExercise> findAllWithBuildAndTestAfterDueDateInFuture() {
        return findAllByBuildAndTestStudentSubmissionsAfterDueDateAfterDate(ZonedDateTime.now());
    }

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations" })
    List<ProgrammingExercise> findAllWithTemplateAndSolutionParticipationByIdIn(Set<Long> exerciseIds);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations", "studentParticipations.team.students" })
    Optional<ProgrammingExercise> findWithAllParticipationsById(long exerciseId);

    @Query("""
            SELECT DISTINCT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.templateParticipations
                LEFT JOIN FETCH pe.solutionParticipations
            WHERE pe.id = :exerciseId
            """)
    Optional<ProgrammingExercise> findWithEagerTemplateAndSolutionParticipationsById(@Param("exerciseId") long exerciseId);

    List<ProgrammingExercise> findAllByCourseId(long courseId);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations" })
    Optional<ProgrammingExercise> findWithTemplateParticipationById(long exerciseId);

    /**
     * Find a programming exercise by its id, with eagerly loaded template participation.
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     */
    default ProgrammingExercise findByIdWithTemplateParticipationElseThrow(long programmingExerciseId) {
        return getValueElseThrow(findWithTemplateParticipationById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Get a programmingExercise with template participation and the latest submission
     *
     * @param exerciseId the id of the exercise that should be fetched.
     * @return the exercise with the given ID, if found.
     */
    @Query("""
            SELECT DISTINCT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.templateParticipations tp
                LEFT JOIN FETCH tp.submissions s
            WHERE pe.id = :exerciseId
                AND (
                    s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation.id = tp.id
                    )
                    OR s.id IS NULL
                )
            """)
    Optional<ProgrammingExercise> findWithTemplateParticipationAndLatestSubmissionById(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT sp
            FROM SolutionProgrammingExerciseParticipation sp
                LEFT JOIN FETCH sp.submissions s
            WHERE sp.exercise.id = :exerciseId
                AND (
                    s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation.id = sp.id
                 )
                    OR s.id IS NULL
               )
            """)
    Optional<SolutionProgrammingExerciseParticipation> findSolutionParticipationWithLatestSubmissionByExerciseId(@Param("exerciseId") long exerciseId);
}
