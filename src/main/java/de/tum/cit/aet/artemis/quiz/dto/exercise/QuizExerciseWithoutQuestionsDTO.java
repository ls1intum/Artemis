package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.time.ZonedDateTime;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseWithoutQuestionsDTO(Long id, String title, String shortName, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
        ZonedDateTime assessmentDueDate, DifficultyLevel difficulty, boolean visibleToStudents, CourseForQuizExerciseDTO course, String type, Boolean randomizeQuestionOrder,
        QuizMode quizMode, Integer duration, Set<QuizBatchDTO> quizBatches, boolean quizStarted, boolean quizEnded, IncludedInOverallScore includedInOverallScore,
        ExerciseMode mode, Double maxPoints, Double bonusPoints, @Nullable ExerciseVariantGroupReferenceDTO exerciseVariantGroup) {

    /**
     * Creates a QuizExerciseWithoutQuestionsDTO object from a QuizExercise object.
     *
     * @param quizExercise the QuizExercise object
     * @return the created QuizExerciseWithoutQuestionsDTO object
     */
    public static QuizExerciseWithoutQuestionsDTO of(final QuizExercise quizExercise) {
        return of(quizExercise, quizExercise.isQuizEnded());
    }

    /**
     * Creates a QuizExerciseWithoutQuestionsDTO object from a QuizExercise object with a custom quizEnded value.
     * This is useful for exam exercises where the effective end date differs from the due date.
     *
     * @param quizExercise       the QuizExercise object
     * @param effectiveQuizEnded whether the quiz has effectively ended
     * @return the created QuizExerciseWithoutQuestionsDTO object
     */
    public static QuizExerciseWithoutQuestionsDTO of(final QuizExercise quizExercise, boolean effectiveQuizEnded) {
        Set<QuizBatch> quizBatches = quizExercise.getQuizBatches();
        Set<QuizBatchDTO> quizBatchesDTOs = Set.of();
        if (Hibernate.isInitialized(quizBatches) && quizBatches != null) {
            quizBatchesDTOs = quizBatches.stream().map(QuizBatchDTO::of).collect(Collectors.toSet());
        }
        return of(QuizExerciseHeaderDTO.of(quizExercise), quizBatchesDTOs, effectiveQuizEnded);
    }

    /**
     * @param header             the stored values of the quiz
     * @param quizBatches        the batches to include
     * @param effectiveQuizEnded whether the quiz has effectively ended
     * @return the quiz without its questions
     */
    public static QuizExerciseWithoutQuestionsDTO of(QuizExerciseHeaderDTO header, Set<QuizBatchDTO> quizBatches, boolean effectiveQuizEnded) {
        boolean visibleToStudents = header.isVisibleToStudents();
        // A quiz starts when it becomes visible.
        return new QuizExerciseWithoutQuestionsDTO(header.id(), header.title(), header.shortName(), header.releaseDate(), header.startDate(), header.dueDate(),
                header.assessmentDueDate(), header.difficulty(), visibleToStudents, header.course(), "quiz", header.randomizeQuestionOrder(), header.quizMode(), header.duration(),
                quizBatches, visibleToStudents, effectiveQuizEnded, header.includedInOverallScore(), header.mode(), header.maxPoints(), header.bonusPoints(),
                header.exerciseVariantGroup());
    }

    /**
     * Returns the same record without the course reference, for the course-management exercise list: the course is
     * the enclosing object there, so a per-exercise copy is a redundant back-reference. {@code @JsonIgnoreProperties}
     * on the containing collection does not reach this field because it arrives through {@code @JsonUnwrapped}.
     *
     * @return the same record with {@code course} set to {@code null}
     */
    public QuizExerciseWithoutQuestionsDTO withoutCourse() {
        return new QuizExerciseWithoutQuestionsDTO(id, title, shortName, releaseDate, startDate, dueDate, assessmentDueDate, difficulty, visibleToStudents, null, type,
                randomizeQuestionOrder, quizMode, duration, quizBatches, quizStarted, quizEnded, includedInOverallScore, mode, maxPoints, bonusPoints, exerciseVariantGroup);
    }
}
