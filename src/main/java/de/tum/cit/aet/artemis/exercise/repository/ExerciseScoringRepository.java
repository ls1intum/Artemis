package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePointsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoringDTO;

/** Reads exercise weights and assessment flags for course statistics and score calculations. */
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
            SELECT e.id, e.mode, e.includedInOverallScore, e.maxPoints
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
            SELECT e.id, e.mode, e.includedInOverallScore, e.maxPoints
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
}
