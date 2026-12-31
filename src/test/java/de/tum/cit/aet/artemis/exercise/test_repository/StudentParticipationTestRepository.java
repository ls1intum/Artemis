package de.tum.cit.aet.artemis.exercise.test_repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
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
}
