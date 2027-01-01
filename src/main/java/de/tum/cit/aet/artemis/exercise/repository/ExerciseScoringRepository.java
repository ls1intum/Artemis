package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.DashboardExerciseRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePointsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoringDTO;

/** Reads exercise weights, assessment flags and dashboard fields for course statistics and score calculations. */
@Profile(PROFILE_CORE)
@Lazy
@org.springframework.stereotype.Repository
public interface ExerciseScoringRepository extends Repository<Exercise, Long> {

    /**
     * @param courseId course to score
     * @param now      cutoff for released course exercises
     * @return released exercises contributing regular or bonus points
     */
    @Query("""
            SELECT e.id, e.includedInOverallScore, e.maxPoints
            FROM Exercise e
            WHERE e.course.id = :courseId
                AND (e.releaseDate IS NULL OR e.releaseDate < :now)
                AND e.includedInOverallScore <> de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore.NOT_INCLUDED
            """)
    List<ExerciseScoringDTO> findScoredCourseExercises(@Param("courseId") long courseId, @Param("now") ZonedDateTime now);

    /**
     * @param examId exam to score
     * @return all regular and bonus exercises of the exam, independent of course release dates
     */
    @Query("""
            SELECT e.id, e.includedInOverallScore, e.maxPoints
            FROM Exercise e
            WHERE e.exerciseGroup.exam.id = :examId
                AND e.includedInOverallScore <> de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore.NOT_INCLUDED
            """)
    List<ExerciseScoringDTO> findScoredExamExercises(@Param("examId") long examId);

    /**
     * @param courseId course whose management statistics are displayed
     * @return points for every exercise, including unreleased ones, with the same manual assessment filter as
     *         {@link ExerciseRepository#findExerciseIdsWithManualAssessmentByCourseId}
     */
    @Query("""
            SELECT e.id, e.includedInOverallScore, e.maxPoints,
                CASE WHEN (TYPE(e) <> de.tum.cit.aet.artemis.quiz.domain.QuizExercise
                    AND (TYPE(e) <> de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise
                        OR e.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC))
                    THEN TRUE ELSE FALSE END
            FROM Exercise e
            WHERE e.course.id = :courseId
            """)
    List<ExercisePointsDTO> findExercisePointsByCourseId(@Param("courseId") long courseId);

    // Fetch all courses together. Do not select the problem statement, repository URLs or unreleased student solutions.
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.DashboardExerciseRowDTO(
                e.course.id,
                NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseForCourseOverviewDTO(
                    TYPE(e), e.id, e.title, e.maxPoints, e.bonusPoints, e.releaseDate, e.startDate, e.dueDate,
                    e.assessmentDueDate, e.assessmentType, e.difficulty, e.mode, e.includedInOverallScore,
                    e.presentationScoreEnabled, FALSE, p.allowOnlineEditor, p.allowOfflineIde, p.staticCodeAnalysisEnabled,
                    p.buildAndTestStudentSubmissionsAfterDueDate, g.id, g.title, g.maxPoints, g.releaseDate,
                    g.startDate, g.dueDate, g.assessmentDueDate, g.exampleSolutionPublicationDate),
                e.exampleSolutionPublicationDate,
                CASE WHEN e.course.id IN :staffCourseIds THEN e.gradingInstructions END,
                CASE WHEN e.course.id IN :staffCourseIds OR e.exampleSolutionPublicationDate < :now
                    THEN COALESCE(t.exampleSolution, f.exampleSolution) END,
                CASE WHEN e.course.id IN :staffCourseIds OR e.exampleSolutionPublicationDate < :now THEN m.exampleSolutionModel END,
                CASE WHEN e.course.id IN :staffCourseIds OR e.exampleSolutionPublicationDate < :now THEN m.exampleSolutionExplanation END,
                p.allowOnlineIde, p.programmingLanguage, p.showTestNamesToStudents, p.maxStaticCodeAnalysisPenalty)
            FROM Exercise e
                LEFT JOIN e.exerciseVariantGroup g
                LEFT JOIN ProgrammingExercise p ON p.id = e.id
                LEFT JOIN TextExercise t ON t.id = e.id
                LEFT JOIN FileUploadExercise f ON f.id = e.id
                LEFT JOIN ModelingExercise m ON m.id = e.id
            WHERE e.course.id IN :courseIds
                AND (e.course.id IN :staffCourseIds OR e.releaseDate IS NULL OR e.releaseDate <= :now)
            """)
    List<DashboardExerciseRowDTO> findDashboardExercises(Set<Long> courseIds, Set<Long> staffCourseIds, ZonedDateTime now);

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.DashboardExerciseRowDTO(
                COALESCE(e.course.id, exam.course.id),
                NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseForCourseOverviewDTO(
                    TYPE(e), e.id, e.title, e.maxPoints, e.bonusPoints, e.releaseDate, e.startDate, e.dueDate,
                    e.assessmentDueDate, e.assessmentType, e.difficulty, e.mode, e.includedInOverallScore,
                    e.presentationScoreEnabled, FALSE, p.allowOnlineEditor, p.allowOfflineIde, p.staticCodeAnalysisEnabled,
                    p.buildAndTestStudentSubmissionsAfterDueDate),
                p.allowOnlineIde, p.programmingLanguage, p.showTestNamesToStudents, p.maxStaticCodeAnalysisPenalty)
            FROM Exercise e
                LEFT JOIN e.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN ProgrammingExercise p ON p.id = e.id
            WHERE e.id = :exerciseId
            """)
    Optional<DashboardExerciseRowDTO> findLectureExercise(long exerciseId);
}
