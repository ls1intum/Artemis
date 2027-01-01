package de.tum.cit.aet.artemis.exercise.test_repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;

@Lazy
@Repository
@Primary
public interface StudentParticipationTestRepository extends StudentParticipationRepository {

    default List<StudentParticipation> findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(long studentId, List<Exercise> exercises) {
        return findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(studentId, (Collection<Long>) exercises.stream().map(Exercise::getId).toList());
    }

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.assessor
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = :testRun
            """)
    List<StudentParticipation> findByExerciseIdAndTestRunWithEagerSubmissionsResultAssessor(@Param("exerciseId") long exerciseId, @Param("testRun") boolean testRun);

    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.assessor
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findWithEagerSubmissionsAndResultsAssessorsById(@Param("participationId") long participationId);

    @Query("""
            SELECT p
            FROM Participation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findWithEagerResultsAndFeedbackById(@Param("participationId") long participationId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN p.team.students ts
            WHERE p.exercise.course.id = :courseId
                AND (p.student.id = :studentId
                    OR ts.id = :studentId)
                AND (r.rated IS NULL
                    OR r.rated = TRUE)
            """)
    List<StudentParticipation> findByCourseIdAndStudentIdWithEagerRatedResults(@Param("courseId") long courseId, @Param("studentId") long studentId);

    /**
     * Finds participations for a specific exercise and student with all data needed for data export.
     * Includes submissions, results, and feedbacks.
     * <p>
     * This method is only used in tests and should not be in production code.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @return participations with submissions, results, and feedbacks
     */
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
            """)
    List<StudentParticipation> findByExerciseIdAndStudentIdWithEagerSubmissionsResultsAndFeedbacks(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    // The exercise is already loaded. Keep the student and full history, without the exercise/course or masked assessors.
    @EntityGraph(attributePaths = { "student", "submissions.results.id" })
    List<StudentParticipation> findWithSubmissionsAndResultsByExerciseIdAndStudentId(long exerciseId, long studentId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students s
                LEFT JOIN FETCH p.submissions sub
                LEFT JOIN FETCH sub.results r
            WHERE p.exercise.id = :exerciseId
                AND s.id = :studentId
            """)
    List<StudentParticipation> findAllWithTeamStudentsByExerciseIdAndTeamStudentIdWithSubmissionsAndResults(@Param("exerciseId") long exerciseId,
            @Param("studentId") long studentId);

    // Independent entity-based reference for the exercise details wire contract.
    default List<StudentParticipation> findByExerciseAndStudentIdWithSubmissionsAndResults(Exercise exercise, Long studentId) {
        if (exercise.isTeamMode()) {
            // the team's graded participation, plus the practice participation the student owns on their own: it is keyed by the student, not by the team
            List<StudentParticipation> participations = new ArrayList<>(findAllWithTeamStudentsByExerciseIdAndTeamStudentIdWithSubmissionsAndResults(exercise.getId(), studentId));
            participations.addAll(findWithSubmissionsAndResultsByExerciseIdAndStudentId(exercise.getId(), studentId).stream().distinct().toList());
            return participations;
        }
        // the collection joins repeat a participation once per fetched row; distinct on the identity Hibernate already
        // shares, rather than a SELECT DISTINCT that sorts the whole row in the database
        return findWithSubmissionsAndResultsByExerciseIdAndStudentId(exercise.getId(), studentId).stream().distinct().toList();
    }

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = { "submissions", "submissions.results", "submissions.results.assessor" })
    List<StudentParticipation> findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(long exerciseId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.assessor a
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
            """)
    Set<StudentParticipation> findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseIdIgnoreTestRuns(@Param("exerciseId") long exerciseId);

    /**
     * Gets all the participations of the user in the given exercises
     *
     * @param user            the user to get the participations for
     * @param exercises       the exercise to get the participations for
     * @param includeTestRuns flag that indicates whether test run participations should be included
     * @return an unmodifiable list of participations of the user in the exercises
     */
    default Set<StudentParticipation> getAllParticipationsOfUserInExercises(User user, Set<Exercise> exercises, boolean includeTestRuns) {
        Map<ExerciseMode, List<Exercise>> exercisesGroupedByExerciseMode = exercises.stream().collect(Collectors.groupingBy(Exercise::getMode));

        Set<Exercise> individualExercises = exercisesGroupedByExerciseMode.getOrDefault(ExerciseMode.INDIVIDUAL, List.of()).stream().filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Exercise> teamExercises = exercisesGroupedByExerciseMode.getOrDefault(ExerciseMode.TEAM, List.of()).stream().filter(Objects::nonNull).collect(Collectors.toSet());

        // Note: we need two database calls here, because of performance reasons: the entity structure for team is significantly different and a combined database call
        // would lead to a SQL statement that cannot be optimized. However, we only call the database if needed, i.e. if the exercise set is not empty

        // 1st: fetch participations, submissions and results for individual exercises
        Set<StudentParticipation> individualParticipations = individualExercises.isEmpty() ? Set.of()
                : findByStudentIdAndIndividualExercisesWithLatestSubmissionLatestResult(user.getId(), individualExercises, includeTestRuns);

        // 2nd: fetch participations, submissions and results for team exercises
        Set<StudentParticipation> teamParticipations = teamExercises.isEmpty() ? Set.of()
                : findByStudentIdAndTeamExercisesWithLatestSubmissionsLatestResult(user.getId(), teamExercises);

        // 3rd: merge both into one set for further processing
        return Stream.concat(individualParticipations.stream(), teamParticipations.stream()).collect(Collectors.toSet());
    }

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise ex
            WHERE p.student.id = :studentId
                AND p.exercise IN :exercises
                AND (p.testRun = FALSE OR :includeTestRuns = TRUE)
                AND (s.submissionDate IS NULL OR s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p))
                AND (r.completionDate IS NULL OR r.completionDate = COALESCE((
                    SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (TYPE(ex) <> ProgrammingExercise AND r2.successful = TRUE))
                ), r.completionDate))
            """)
    Set<StudentParticipation> findByStudentIdAndIndividualExercisesWithLatestSubmissionLatestResult(@Param("studentId") long studentId,
            @Param("exercises") Collection<Exercise> exercises, @Param("includeTestRuns") boolean includeTestRuns);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise ex
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students teamStudent
            WHERE teamStudent.id = :studentId
                AND p.exercise IN :exercises
                AND (s.submissionDate IS NULL OR s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p))
                AND (r.completionDate IS NULL OR r.completionDate = COALESCE((
                    SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (TYPE(ex) <> ProgrammingExercise AND r2.successful = TRUE))
                ), r.completionDate))
            """)
    Set<StudentParticipation> findByStudentIdAndTeamExercisesWithLatestSubmissionsLatestResult(@Param("studentId") long studentId,
            @Param("exercises") Collection<Exercise> exercises);

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "submissions.results")
    Optional<StudentParticipation> findWithEagerResultsByExerciseIdAndStudentIdAndTestRun(long exerciseId, long studentId, boolean testRun);

    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "submissions.results")
    Optional<StudentParticipation> findWithEagerResultsByExerciseIdAndTeamId(long exerciseId, long teamId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
                AND p.testRun = :testRun
                AND (
                    r.id = (
                        SELECT MAX(r2.id)
                        FROM Submission s2 JOIN s2.results r2
                        WHERE s2.participation = p
                    )
                    OR r.id IS NULL
                )
            """)
    Optional<StudentParticipation> findByExerciseIdAndStudentIdAndTestRunWithLatestResult(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId,
            @Param("testRun") boolean testRun);

    @Query("""
            SELECT p
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
            """)
    List<StudentParticipation> findByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results sr
                LEFT JOIN FETCH sr.feedbacks
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findWithEagerSubmissionsResultsFeedbacksById(@Param("participationId") long participationId);

    @NonNull
    default StudentParticipation findByIdWithLatestSubmissionsResultsFeedbackElseThrow(long participationId) {
        return getValueElseThrow(findWithEagerSubmissionsResultsFeedbacksById(participationId), participationId);
    }
}
