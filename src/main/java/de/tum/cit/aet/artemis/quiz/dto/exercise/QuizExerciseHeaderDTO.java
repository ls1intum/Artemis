package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;
import de.tum.cit.aet.artemis.exercise.domain.BaseExercise;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;

/**
 * The stored values of a quiz without its questions and batches.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseHeaderDTO(Long id, String title, String shortName, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
        ZonedDateTime assessmentDueDate, DifficultyLevel difficulty, boolean examExercise, @Nullable CourseForQuizExerciseDTO course, Boolean randomizeQuestionOrder,
        QuizMode quizMode, Integer duration, IncludedInOverallScore includedInOverallScore, ExerciseMode mode, Double maxPoints, Double bonusPoints,
        @Nullable ExerciseVariantGroupReferenceDTO exerciseVariantGroup) {

    public QuizExerciseHeaderDTO {
        // A query creates the reference also for a quiz without a group.
        if (exerciseVariantGroup != null && exerciseVariantGroup.id() == null) {
            exerciseVariantGroup = null;
        }
    }

    static QuizExerciseHeaderDTO of(QuizExercise quizExercise) {
        return new QuizExerciseHeaderDTO(quizExercise.getId(), quizExercise.getTitle(), quizExercise.getShortName(), quizExercise.getReleaseDate(), quizExercise.getStartDate(),
                quizExercise.getDueDate(), quizExercise.getAssessmentDueDate(), quizExercise.getDifficulty(), quizExercise.isExamExercise(),
                CourseForQuizExerciseDTO.of(quizExercise.getCourseViaExerciseGroupOrCourseMember()), quizExercise.isRandomizeQuestionOrder(), quizExercise.getQuizMode(),
                quizExercise.getDuration(), quizExercise.getIncludedInOverallScore(), quizExercise.getMode(), quizExercise.getMaxPoints(), quizExercise.getBonusPoints(),
                ExerciseVariantGroupReferenceDTO.ofNullable(quizExercise.getExerciseVariantGroup()));
    }

    /**
     * @return true if students can see the quiz in the course, never for an exam quiz
     */
    public boolean isVisibleToStudents() {
        return !examExercise && BaseExercise.isReleased(releaseDate);
    }

    /**
     * @return true if the due date of the quiz has passed
     */
    public boolean isQuizEnded() {
        return QuizExercise.isQuizEnded(dueDate);
    }
}
